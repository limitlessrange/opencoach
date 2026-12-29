package dev.opencoach.mobile.state

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.NotificationDevice
import dev.opencoach.mobile.api.NotificationSettings
import dev.opencoach.mobile.api.WeighCadence
import dev.opencoach.mobile.text.NotifyText
import dev.opencoach.mobile.text.TestOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The section of Instellingen › Meldingen whose footer says `action.notSaved` after a failed save (design D79 section 2). */
enum class NotifySection { ALL, DEVICES, TYPES, QUIET, PAUSE, CAP, DETAILS }

/**
 * Instellingen › Meldingen (ADR 0031 section 6, design D79): the settings, the pause, and the devices (the ones the web registered and this
 * phone's own row, which [AppPushStore] makes, ADR 0050). This store never subscribes. Every control saves on its own: the screen changes at once, the whole settings object goes
 * out with the app's language, and a failed save puts the control back and names its section in [failed]. The quiet-hours stepper waits
 * [debounceMs] after the last tap. Saves go one at a time, so an older answer never overwrites a newer choice.
 */
class NotificationStore(
    private val scope: CoroutineScope,
    private val api: OpenCoachApi,
    /** The app language code, written with every save (design D79: "each save writes the UI language"). */
    private val language: () -> String = { "nl" },
    /** Epoch seconds; the pause and its words follow it. Tests pass their own. */
    private val now: () -> Long = { kotlin.time.Clock.System.now().epochSeconds },
    private val debounceMs: Long = 600L,
) {
    val settings: Loader<NotificationSettings> = Loader(scope) { api.notificationSettings() }
    val devices: Loader<List<NotificationDevice>> = Loader(scope) { api.notificationDevices() }

    private val _failed = MutableStateFlow<NotifySection?>(null)
    /** The section whose last save failed (it shows `action.notSaved` in its footer); cleared by the next edit. */
    val failed: StateFlow<NotifySection?> = _failed.asStateFlow()

    private val _testing = MutableStateFlow<Set<String>>(emptySet())
    /** The devices a test notification is being sent to (their button is busy). */
    val testing: StateFlow<Set<String>> = _testing.asStateFlow()

    private val _tests = MutableStateFlow<Map<String, TestOutcome>>(emptyMap())
    /** The result line under each device's test button. */
    val tests: StateFlow<Map<String, TestOutcome>> = _tests.asStateFlow()

    private val lock = Mutex()
    private var confirmed: NotificationSettings? = null
    private var debounce: Job? = null

    /**
     * What the settings say now (ADR 0035 section 11.12, point 16): called with the whole settings whenever they change under the page (an edit, a save's answer, a read,
     * a pause, the 200 of the question in the Energie card); not called while a server sends no `types.dayCheck`. The Energie day's line follows: the switch off or no device
     * that gets it ends it, another time changes it.
     */
    var onDayCheck: (NotificationSettings) -> Unit = {}

    init {
        settings.onLanded = { announce(it) }
    }

    private fun announce(s: NotificationSettings) {
        if (s.types.dayCheck != null) onDayCheck(s)
    }

    /**
     * True from the person's tap on "Vragen over je dag" here until a save that carried it is stored (ADR 0035 section 11.12, point 16): only then does a save send
     * `types.dayCheck`. Absent = unchanged on the server, so no save of something else can undo a yes given in the Energie card, in whatever order they land.
     */
    private var dayCheckMoved = false

    /** Counts the taps on that switch: a save clears [dayCheckMoved] only when no tap came after it was sent. */
    private var moveSeq = 0

    /** An answer of the question landed while a save was on its way or an edit was not saved: the settings are read once when that is over. */
    private var rereadDue = false

    private fun NotificationSettings.withAnswer(answer: NotificationSettings, keepSwitch: Boolean) =
        copy(types = if (keepSwitch) types else types.copy(dayCheck = answer.types.dayCheck), dayCheckAt = answer.dayCheckAt, reachesDevice = answer.reachesDevice)

    /** What the person edits here: the three fields the server owns (and the switch, when it is the person's own) are left out. */
    private fun NotificationSettings.own(withSwitch: Boolean) =
        copy(types = if (withSwitch) types else types.copy(dayCheck = null), dayCheckAt = null, reachesDevice = null)

    /**
     * The 200 of `PUT /api/notifications/day-check` (the question in the Energie card), also when that visit is over. With the settings loaded only `types.dayCheck`,
     * `dayCheckAt` and `reachesDevice` are taken over (the rest of what shows may be an edit that is not saved yet); the whole answer only when nothing was loaded.
     * A switch the person moved here and that is not stored yet keeps its own value. With a save running or an edit unsaved the settings are read when that is over;
     * otherwise now (the server has the last word on the time and the device).
     */
    fun adopt(answer: NotificationSettings) {
        val shown = current()
        if (shown == null) {
            confirmed = answer
            settings.set(answer)
            announce(answer)
            return
        }
        confirmed = confirmed?.withAnswer(answer, keepSwitch = false)
        val merged = shown.withAnswer(answer, keepSwitch = dayCheckMoved)
        settings.set(merged)
        announce(merged)
        // a pause on its way counts as running too: its answer was made before this one (#359)
        if (unsaved || lock.isLocked || pausing > 0) rereadDue = true else reread()
    }

    /** Pauses asked and not yet answered: from the tap, before the request takes the lock. */
    private var pausing = 0

    private fun reread() {
        rereadDue = false
        settings.reload(keepOnError = true)
    }

    fun nowEpoch(): Long = now()

    /** The JVM snapshots start a section in its failed state (`!notsaved`); nothing else calls it. */
    fun markFailed(section: NotifySection) { _failed.value = section }

    /** A visit to the page: both lists are read, softly (what is cached shows at once). */
    fun reloadIfStale() {
        reloadSettingsIfStale()
        devices.reloadIfStale()
    }

    fun reload() {
        reloadSettings()
        devices.reload()
    }

    /**
     * The one way to read the settings from outside (the profile, the functions, the Energie pages): no read while an edit is unsaved or a pause runs, since an older answer
     * would show and the next edit would write it back (#359). A read that would have started stays due and follows when that has ended, also when the edit failed alone.
     */
    fun reloadSettingsIfStale() {
        if (editing) { if (settings.isStale()) rereadDue = true } else settings.reloadIfStale()
    }

    fun reloadSettings() {
        if (editing) rereadDue = true else settings.reload()
    }

    /** An edit is unsaved or a pause is on its way: what the server says now may be older than what the person did. */
    private val editing: Boolean get() = unsaved || pausing > 0

    private fun current(): NotificationSettings? = (settings.state.value as? LoadState.Data)?.value

    // ---- the settings: every control saves on its own ----

    fun setEnabled(on: Boolean) = edit(NotifySection.ALL) { it.copy(enabled = on) }

    fun setWorkout(on: Boolean) = edit(NotifySection.TYPES) { it.copy(types = it.types.copy(workout = on)) }
    fun setBodyCheck(on: Boolean) = edit(NotifySection.TYPES) { it.copy(types = it.types.copy(bodyCheck = on)) }
    fun setGarmin(on: Boolean) = edit(NotifySection.TYPES) { it.copy(types = it.types.copy(garmin = on)) }
    fun setWeek(on: Boolean) = edit(NotifySection.TYPES) { it.copy(types = it.types.copy(week = on)) }

    /** T6, the low-energy notification (ADR 0034 section 7): the same stored value on Meldingen and on Instellingen › Energie. */
    fun setEnergyLow(on: Boolean) = edit(NotifySection.TYPES) { it.copy(types = it.types.copy(energyLow = on)) }

    /** T7, the evening reminder of the daily check (ADR 0035 section 11): the same stored value as the question in the Energie card. */
    fun setDayCheck(on: Boolean) {
        val before = current() ?: return
        onDayCheck(before.copy(types = before.types.copy(dayCheck = on)))
        dayCheckMoved = true
        moveSeq++
        edit(NotifySection.TYPES) { it.copy(types = it.types.copy(dayCheck = on)) }
    }

    /** T2's cadence; OFF turns the type off, any other turns it on (design D79 section 2.3). */
    fun setWeighCadence(c: WeighCadence) = edit(NotifySection.TYPES) { it.copy(weighCadence = c, types = it.types.copy(weighIn = c != WeighCadence.OFF)) }

    /**
     * The plan mode's one ✓ list (design D80 section 5): "Op je weegdagen" writes the stored cadence when it is not OFF, else the suggested
     * one ([dev.opencoach.mobile.text.NotifyText.planCadence]); "Uit" writes OFF. The days themselves are the profile's.
     */
    fun setWeighPlan(on: Boolean) = edit(NotifySection.TYPES) {
        val c = if (on) dev.opencoach.mobile.text.NotifyText.planCadence(it) else WeighCadence.OFF
        it.copy(weighCadence = c, types = it.types.copy(weighIn = c != WeighCadence.OFF))
    }

    /** The quiet hours' stepper: the screen follows every tap, the save goes [debounceMs] after the last one. */
    fun setQuiet(from: String, to: String) = edit(NotifySection.QUIET, debounced = true) { it.copy(quietFrom = from, quietTo = to) }

    fun setCap(n: Int) = edit(NotifySection.CAP) { it.copy(dailyCap = n.coerceIn(1, 3)) }
    fun setDetails(on: Boolean) = edit(NotifySection.DETAILS) { it.copy(details = on) }

    private fun edit(section: NotifySection, debounced: Boolean = false, change: (NotificationSettings) -> NotificationSettings) {
        val before = current() ?: return
        // The baseline a failed save goes back to: what the server last had, kept while edits are still unsaved.
        if (!unsaved) confirmed = before
        unsaved = true
        _failed.value = null
        // an edit counts as one for a read under way, as a pause does: setting the value cancels that read, so it is owed once, after the save
        if (settings.reading) rereadDue = true
        settings.set(change(before))
        if (debounced) {
            debounce?.cancel()
            debounce = scope.launch {
                delay(debounceMs)
                save(section)
            }
        } else {
            debounce?.cancel()
            scope.launch { save(section) }
        }
    }

    /** True from an edit until its save has answered (and no newer edit is waiting). */
    private var unsaved = false

    private suspend fun save(section: NotifySection) {
        lock.withLock {
            val shown = current() ?: return
            val sentSeq = moveSeq
            val sentMoved = dayCheckMoved
            // the switch goes only when the person moved it here (a null key is left out of the body)
            val sent = shown.copy(language = language(), types = if (sentMoved) shown.types else shown.types.copy(dayCheck = null))
            // nothing the person chose came after this save was sent (what the question's answer changed meanwhile, the server's three fields, is not a choice)
            fun nothingNewer() = moveSeq == sentSeq && current()?.own(sentMoved) == shown.own(sentMoved)
            try {
                val answer = api.putNotificationSettings(sent)
                confirmed = answer
                // The response is what shows. A newer choice made while this save ran stays on screen instead; its own save follows and renders its response.
                // What the question's answer changed meanwhile (the three fields of the server) is not a newer choice.
                if (nothingNewer()) {
                    unsaved = false
                    dayCheckMoved = false
                    if (rereadDue) {
                        // the answer of the question landed meanwhile: this answer may be older than it, the read is not
                        val now = current()
                        settings.set(if (now == null) answer else answer.withAnswer(now, keepSwitch = false))
                        reread()
                    } else {
                        settings.set(answer)
                        announce(answer)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: ApiException) {
                if (nothingNewer()) {
                    confirmed?.let { settings.set(it) }
                    unsaved = false
                    dayCheckMoved = false
                    if (rereadDue) reread()
                }
                _failed.value = section
            }
        }
    }

    /** `morning` (the next end of quiet hours) | `7d` | null (resume). The answer is the settings. */
    fun pause(until: String?) {
        _failed.value = null
        pausing++
        // a pause counts as an edit for a read under way: that read never lands over it, and one read follows the pause
        if (settings.reading) current()?.let { settings.set(it); rereadDue = true }
        scope.launch {
            try {
                lock.withLock {
                    try {
                        val answer = api.pauseNotifications(until)
                        val now = current()
                        if (unsaved) {
                            // a switch moved while the pause ran stays as it is (its own save is waiting); only the pause is taken over
                            confirmed = answer
                            val shown = now?.copy(pausedUntil = answer.pausedUntil) ?: answer
                            settings.set(shown)
                            announce(shown)
                        } else if (rereadDue && now != null) {
                            // the answer of the question landed meanwhile and is newer than this one: the three fields stay, the settings are read once
                            confirmed = confirmed?.let { answer.withAnswer(it, keepSwitch = false) } ?: answer.withAnswer(now, keepSwitch = false)
                            val shown = answer.withAnswer(now, keepSwitch = false)
                            settings.set(shown)
                            announce(shown)
                            reread()
                        } else {
                            confirmed = answer
                            settings.set(answer)
                            announce(answer)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: ApiException) {
                        _failed.value = NotifySection.PAUSE
                        if (rereadDue && !unsaved) reread()
                    }
                }
            } finally {
                pausing--
            }
        }
    }

    // ---- the devices ----

    fun setDeviceEnabled(id: String, enabled: Boolean) {
        val list = (devices.state.value as? LoadState.Data)?.value ?: return
        _failed.value = null
        val changed = list.map { if (it.id == id) it.copy(enabled = enabled) else it }
        devices.set(changed)
        scope.launch {
            try {
                api.patchNotificationDevice(id, enabled = enabled)
                devicesSaid(changed)
                devices.reload()
            } catch (e: CancellationException) {
                throw e
            } catch (_: ApiException) {
                devices.set(list)
                _failed.value = NotifySection.DEVICES
            }
        }
    }

    /** DELETE; the device leaves the list. [onDone] runs after the 204. A failure keeps the device and says `action.notSaved`. */
    fun removeDevice(id: String, onDone: () -> Unit = {}) {
        _failed.value = null
        scope.launch {
            try {
                api.deleteNotificationDevice(id)
                dropDevice(id)
                onDone()
            } catch (e: CancellationException) {
                throw e
            } catch (_: ApiException) {
                _failed.value = NotifySection.DEVICES
            }
        }
    }

    private fun dropDevice(id: String) {
        (devices.state.value as? LoadState.Data)?.value?.let { list ->
            val left = list.filter { it.id != id }
            devices.set(left)
            devicesSaid(left)
        }
    }

    /**
     * A device was turned off, removed or dropped for good (the PATCH or DELETE was stored, or 404/410): with the server's own rule (`enabled` and a device that is on)
     * the Energie line ends when none is left, with no request. One of two left, or a failed PATCH: the line stays.
     */
    private fun devicesSaid(list: List<NotificationDevice>) {
        val s = current() ?: return
        if (s.reachesDevice == null) return
        if (!(s.enabled && list.any { it.enabled })) announce(s.copy(reachesDevice = false))
    }

    /** A test notification to one device; the outcome lands in [tests]. 404/410 (the device is gone) also takes it out of the list. */
    fun test(id: String) {
        if (id in _testing.value) return
        _testing.value = _testing.value + id
        _tests.value = _tests.value - id
        scope.launch {
            val outcome = try {
                NotifyText.testOutcome(api.testNotificationDevice(id))
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                when {
                    e.kind == ApiException.Kind.HTTP && (e.status == 404 || e.status == 410) -> TestOutcome.Gone
                    e.isDemoReadOnly -> TestOutcome.DemoReadOnly
                    else -> TestOutcome.Failed
                }
            }
            if (outcome == TestOutcome.Gone) dropDevice(id)
            _tests.value = _tests.value + (id to outcome)
            _testing.value = _testing.value - id
        }
    }
}
