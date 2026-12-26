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

    fun nowEpoch(): Long = now()

    /** The JVM snapshots start a section in its failed state (`!notsaved`); nothing else calls it. */
    fun markFailed(section: NotifySection) { _failed.value = section }

    /** A visit to the page: both lists are read, softly (what is cached shows at once). */
    fun reloadIfStale() {
        settings.reloadIfStale()
        devices.reloadIfStale()
    }

    fun reload() {
        settings.reload()
        devices.reload()
    }

    private fun current(): NotificationSettings? = (settings.state.value as? LoadState.Data)?.value

    // ---- the settings: every control saves on its own ----

    fun setEnabled(on: Boolean) = edit(NotifySection.ALL) { it.copy(enabled = on) }

    fun setWorkout(on: Boolean) = edit(NotifySection.TYPES) { it.copy(types = it.types.copy(workout = on)) }
    fun setBodyCheck(on: Boolean) = edit(NotifySection.TYPES) { it.copy(types = it.types.copy(bodyCheck = on)) }
    fun setGarmin(on: Boolean) = edit(NotifySection.TYPES) { it.copy(types = it.types.copy(garmin = on)) }
    fun setWeek(on: Boolean) = edit(NotifySection.TYPES) { it.copy(types = it.types.copy(week = on)) }

    /** T6, the low-energy notification (ADR 0034 section 7): the same stored value on Meldingen and on Instellingen › Energie. */
    fun setEnergyLow(on: Boolean) = edit(NotifySection.TYPES) { it.copy(types = it.types.copy(energyLow = on)) }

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
            try {
                val answer = api.putNotificationSettings(shown.copy(language = language()))
                confirmed = answer
                // The response is what the server holds (ADR 0031 A1) and is what shows. A newer choice made while this save ran stays on
                // screen instead; its own save follows and renders its response.
                if (current() == shown) {
                    settings.set(answer)
                    unsaved = false
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: ApiException) {
                if (current() == shown) {
                    confirmed?.let { settings.set(it) }
                    unsaved = false
                }
                _failed.value = section
            }
        }
    }

    /** `morning` (the next end of quiet hours) | `7d` | null (resume). The answer is the settings. */
    fun pause(until: String?) {
        _failed.value = null
        scope.launch {
            lock.withLock {
                try {
                    val answer = api.pauseNotifications(until)
                    confirmed = answer
                    unsaved = false
                    settings.set(answer)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: ApiException) {
                    _failed.value = NotifySection.PAUSE
                }
            }
        }
    }

    // ---- the devices ----

    fun setDeviceEnabled(id: String, enabled: Boolean) {
        val list = (devices.state.value as? LoadState.Data)?.value ?: return
        _failed.value = null
        devices.set(list.map { if (it.id == id) it.copy(enabled = enabled) else it })
        scope.launch {
            try {
                api.patchNotificationDevice(id, enabled = enabled)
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
        (devices.state.value as? LoadState.Data)?.value?.let { list -> devices.set(list.filter { it.id != id }) }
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
