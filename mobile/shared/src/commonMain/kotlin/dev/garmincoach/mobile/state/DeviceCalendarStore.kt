package dev.garmincoach.mobile.state

import dev.garmincoach.mobile.api.ApiException
import dev.garmincoach.mobile.api.CalendarFeed
import dev.garmincoach.mobile.api.FeedKind
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.api.IntegrationsResponse
import dev.garmincoach.mobile.calendar.BusyRules
import dev.garmincoach.mobile.calendar.CalendarAccess
import dev.garmincoach.mobile.calendar.DeviceCalendarInfo
import dev.garmincoach.mobile.calendar.DeviceCalendars
import dev.garmincoach.mobile.settings.KeyValueStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** What the section "Agenda's op deze iPhone" needs (ADR 0023 section 7). [installId] null = OFF: this install has no source. */
data class DeviceCalendarState(
    val installId: String? = null,
    val access: CalendarAccess = CalendarAccess.NOT_DETERMINED,
    /** The device's calendars (only while access is FULL); the Birthdays calendar is never in it. */
    val calendars: List<DeviceCalendarInfo> = emptyList(),
    /** The calendars the person unticked (ruling R1): a calendar added later counts unless it is a subscription. */
    val unticked: Set<String> = emptySet(),
)

/**
 * The phone's calendars as a calendar source (ADR 0023): which calendars count, the silent push of busy intervals, and turning it off. The
 * platform part is [DeviceCalendars]; what counts and what is sent is [BusyRules]. The selection is stored as the UNTICKED set (R1), the
 * install id once per install (a new one after "Niet meer gebruiken"); neither is a secret and neither is ever sent but the id (as the path).
 * A push never shows anything: a failed one is tried again at the next trigger (launch, foreground, a store change, a selection change),
 * at most once per 60 s after a success (section 4).
 */
class DeviceCalendarStore(
    private val scope: CoroutineScope,
    private val api: GarminCoachApi,
    private val bridge: DeviceCalendars,
    private val prefs: KeyValueStore,
    /**
     * What the install id, the selection and the on/off state belong to: the server address AND the logged-in user on it (a source is the
     * user's own, ADR 0019). Null while nobody is known (login screen, session not read yet): then the section is OFF and nothing is pushed.
     * Read on every operation, so a user change (logout, login as someone else) switches what the store holds.
     */
    private val scopeKey: () -> String?,
    private val today: () -> String,
    private val nowEpoch: () -> Long,
    /** A push or a removal changed what the server says: the integrations are read again. */
    private val onChanged: () -> Unit = {},
    @OptIn(ExperimentalUuidApi::class)
    private val newInstallId: () -> String = { Uuid.random().toString().lowercase() },
) {
    private fun idKey(k: String) = "deviceCal.$k.installId"
    private fun untickedKey(k: String) = "deviceCal.$k.unticked"
    /** When the selection under this key was last saved or adopted (`nowEpoch`): which old key's selection an adoption copies (R4.3). */
    private fun savedAtKey(k: String) = "deviceCal.$k.savedAt"

    val supported: Boolean get() = bridge.supported
    val label: String get() = bridge.deviceLabel

    private val _state = MutableStateFlow(DeviceCalendarState())
    val state: StateFlow<DeviceCalendarState> = _state.asStateFlow()

    private var lastPushAt: Long? = null
    private var pushing = false
    /** The keys whose integrations read for adoption happened in this process (R4.2: at most once per process and key). */
    private val lookedUp = mutableSetOf<String>()
    /** The keys with a read in flight (two triggers never start two reads). */
    private val reading = mutableSetOf<String>()
    /** The scope the held state was read for; [NOBODY] = not read yet. */
    private var seenKey: String? = NOBODY

    init { sync() }

    private fun readUnticked(k: String): Set<String> = prefs.get(untickedKey(k)).orEmpty().split('\n').filter { it.isNotEmpty() }.toSet()

    /**
     * Holds what belongs to the user that is logged in now: another user (or none) starts from their own preferences, never from the previous
     * user's source, and the debounce of the previous user's pushes does not carry over.
     */
    private fun sync(): String? {
        val k = scopeKey()
        if (k != seenKey) {
            seenKey = k
            lastPushAt = null
            _state.value = _state.value.copy(
                installId = k?.let { prefs.get(idKey(it)) }?.takeIf { it.isNotEmpty() },
                unticked = k?.let(::readUnticked) ?: emptySet(),
            )
        }
        return k
    }

    /** Re-reads the permission and the calendar list (the section appears, the app returns from iOS Settings). */
    fun refresh() {
        sync()
        if (!bridge.supported) return
        val access = bridge.access()
        _state.value = _state.value.copy(access = access, calendars = if (access == CalendarAccess.FULL) bridge.calendars() else emptyList())
    }

    /**
     * "Agenda's gebruiken" (D68): asks for access when it was never asked (the iOS alert, no screen of ours before it), then [onReady] when
     * access is full. Denied stays denied (the card says so); no second ask.
     */
    fun turnOn(onReady: () -> Unit) {
        when (bridge.access()) {
            CalendarAccess.FULL -> { refresh(); onReady() }
            CalendarAccess.DENIED -> refresh()
            CalendarAccess.NOT_DETERMINED -> bridge.requestAccess { granted ->
                refresh()
                if (granted) onReady()
            }
        }
    }

    fun openSettings() = bridge.openSettings()

    /** Which calendar ids count right now: every calendar of the device except the unticked ones. */
    fun tickedIds(unticked: Set<String> = _state.value.unticked): Set<String> = _state.value.calendars.map { it.id }.filterNot { it in unticked }.toSet()

    /** The default of a first use: everything except subscriptions (R1). */
    fun defaultUnticked(): Set<String> = _state.value.calendars.filter { it.subscription }.map { it.id }.toSet()

    /** This install's source in the server's list, by install id; null while the list is unknown or the source is gone. */
    fun ownFeed(i: IntegrationsResponse?, installId: String? = _state.value.installId): CalendarFeed? {
        val id = installId ?: return null
        return i?.calendar?.feeds?.firstOrNull { it.kind == FeedKind.DEVICE && it.installId == id }
    }

    /** The checklist's form (Welke agenda's tellen mee?). */
    fun form(): DeviceCalendarForm = DeviceCalendarForm(scope, this)

    private fun payload(ticked: Set<String>) = BusyRules.window(today())?.let { w ->
        w to BusyRules.intervals(bridge.events(ticked.toList(), w.from, w.to), w)
    }

    /**
     * The checklist's Opslaan: the PUT with the new selection waits (D52); on success the selection and (first use) the install id are
     * kept. 409 TOO_MANY_DEVICES and any other failure leave everything as it was.
     */
    internal suspend fun save(ticked: Set<String>): SaveResult {
        // Nobody known: nothing to attach a source to.
        val k = sync() ?: return SaveResult.FAILED
        val id = _state.value.installId ?: newInstallId()
        val (window, intervals) = payload(ticked) ?: return SaveResult.FAILED
        return try {
            api.putCalendarDevice(id, bridge.deviceLabel, window.from, window.to, intervals)
            // The server now holds this source for the user who asked, so it is kept under their key (else it would be an orphan that a next
            // Opslaan duplicates). The held state only changes if they are still the user: a new user gets nothing from it.
            val unticked = _state.value.calendars.map { it.id }.filterNot { it in ticked }.toSet()
            prefs.set(idKey(k), id)
            prefs.set(untickedKey(k), unticked.joinToString("\n"))
            prefs.set(savedAtKey(k), nowEpoch().toString())
            if (scopeKey() != k) return SaveResult.FAILED
            _state.value = _state.value.copy(installId = id, unticked = unticked)
            lastPushAt = nowEpoch()
            onChanged()
            SaveResult.SAVED
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            when {
                e.status == 410 || e.code == "DEVICE_REMOVED" -> { forget(k); onChanged(); SaveResult.REMOVED }
                e.status == 409 || e.code == "TOO_MANY_DEVICES" -> SaveResult.TOO_MANY
                e.isDemoReadOnly -> SaveResult.DEMO_READ_ONLY
                else -> SaveResult.FAILED
            }
        }
    }

    internal enum class SaveResult { SAVED, TOO_MANY, REMOVED, FAILED, DEMO_READ_ONLY }

    /** The silent push of section 4: launch, foreground, a store change; [force] after a selection change. Never shows anything. */
    fun push(force: Boolean = false) {
        // Only for the user logged in now and only with their own source: never the previous user's.
        val k = sync() ?: return
        val id = _state.value.installId ?: run { lookForOwnSource(k); return }
        if (!bridge.supported || pushing || bridge.access() != CalendarAccess.FULL) return
        val last = lastPushAt
        if (!force && last != null && nowEpoch() - last < DEBOUNCE_SECONDS) return
        refresh()
        val (window, intervals) = payload(tickedIds()) ?: return
        pushing = true
        scope.launch {
            try {
                api.putCalendarDevice(id, bridge.deviceLabel, window.from, window.to, intervals)
                // A user switch meanwhile: the new user's debounce starts fresh and nothing refreshes for them.
                if (scopeKey() == k) {
                    lastPushAt = nowEpoch()
                    onChanged()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                // 410: removed from the web or another device; the section turns itself off (R1). Anything else is tried again at the next trigger.
                if (e.status == 410 || e.code == "DEVICE_REMOVED") { forget(k); onChanged() }
                // ADR 0044 D12: a demo server refuses a phone's calendar. Silent: no error state, and the debounce starts so the next trigger does not ask again at once.
                else if (e.isDemoReadOnly) lastPushAt = nowEpoch()
            } finally {
                pushing = false
            }
        }
    }

    /**
     * The install ids this phone stored under any OTHER key (another server address or user), id to the key it came from (ADR 0023 R4.1).
     * Only candidates: none is used before the server lists it for the logged-in user.
     */
    private fun candidates(k: String): Map<String, String> {
        val best = mutableMapOf<String, Pair<String, Long>>()
        for (key in prefs.keys().sorted()) {
            if (!key.startsWith(ID_PREFIX) || !key.endsWith(ID_SUFFIX)) continue
            val from = key.removePrefix(ID_PREFIX).removeSuffix(ID_SUFFIX)
            val id = prefs.get(key).orEmpty()
            if (from == k || id.isEmpty()) continue
            // Several keys can hold one id (after an adoption): the selection comes from the one saved most recently (R4.3); no savedAt = oldest.
            val saved = prefs.get(savedAtKey(from))?.toLongOrNull() ?: -1L
            val known = best[id]
            if (known == null || saved > known.second) best[id] = from to saved
        }
        return best.mapValues { it.value.first }
    }

    /**
     * R4.2: this key holds no install id. With at least one candidate, reads the integrations once per process and key and adopts a candidate
     * the server lists (R4.3). Without a candidate nothing happens, not even a read. The GET carries no id.
     */
    private fun lookForOwnSource(k: String) {
        if (k in lookedUp || k in reading || candidates(k).isEmpty()) return
        reading += k
        scope.launch {
            try {
                val list = api.integrations()
                // Counts as looked up only after a successful read: a failed one (offline, a server error) is tried again at the next trigger.
                lookedUp += k
                // The list is the answer for the user who asked: after a user switch it is not the new user's (adoptFrom checks the key).
                adoptFrom(list, forKey = k)
            } catch (e: CancellationException) {
                throw e
            } catch (_: ApiException) {
                // Silent as every push.
            } finally {
                reading -= k
            }
        }
    }

    /**
     * R4.3: [i] is the server's list for the logged-in user (RLS). A DEVICE source in it whose install id is one of this phone's candidates is
     * this install's own: its id is kept under the current key with the unticked set of the key it came from, the section is ON and a push
     * follows at once. The Koppelingen page calls this with the list it loaded anyway (no second GET). Nothing else is ever adopted.
     */
    fun adoptFrom(i: IntegrationsResponse, forKey: String? = scopeKey()) {
        val k = sync() ?: return
        // [forKey] is the key the list was read for: after a user change it is not the current key and the list is dropped (ADR 0023 R4.4).
        if (forKey != k) return
        if (_state.value.installId != null) return
        val found = candidates(k)
        val match = i.calendar.feeds.firstOrNull { it.kind == FeedKind.DEVICE && it.installId != null && it.installId in found } ?: return
        val id = match.installId ?: return
        val unticked = found[id]?.let(::readUnticked).orEmpty()
        prefs.set(idKey(k), id)
        prefs.set(untickedKey(k), unticked.joinToString("\n"))
        prefs.set(savedAtKey(k), nowEpoch().toString())
        _state.value = _state.value.copy(installId = id, unticked = unticked)
        push(force = true)
    }

    /** The app opened or came back to the foreground. */
    fun onForeground() {
        refresh()
        push()
    }

    /** `EKEventStoreChanged` while running. */
    fun onStoreChanged() = push()

    /** "Niet meer gebruiken": DELETE this install's source, then forget the selection and the install id. [onDone] gets whether it worked. */
    fun turnOff(feedId: Long, onDone: (Boolean) -> Unit) {
        val k = sync()
        scope.launch {
            val ok = try {
                api.removeCalendarFeed(feedId)
                true
            } catch (e: CancellationException) {
                throw e
            } catch (_: ApiException) {
                false
            }
            if (ok && k != null) { forget(k); onChanged() }
            onDone(ok)
        }
    }

    /** Off locally for [k]: selection and install id forgotten (a new id is made when it is turned on again). Held state changes only if [k] is still the user. */
    private fun forget(k: String) {
        prefs.set(idKey(k), "")
        prefs.set(untickedKey(k), "")
        if (scopeKey() == k) {
            lastPushAt = null
            _state.value = _state.value.copy(installId = null, unticked = emptySet())
        }
    }

    companion object {
        const val DEBOUNCE_SECONDS = 60L
        private const val ID_PREFIX = "deviceCal."
        private const val ID_SUFFIX = ".installId"
        /** A key no user has: the state was not read for anybody yet. */
        private const val NOBODY = "\u0000"
    }
}

/**
 * The checklist form (`settings-links-device`): the ticked set, Opslaan with the PUT. First use starts from the defaults (everything but
 * subscriptions); later edits from what is stored.
 */
class DeviceCalendarForm internal constructor(scope: CoroutineScope, private val store: DeviceCalendarStore) : BaseForm(scope) {
    private val first = store.state.value.installId == null
    private val opening: Set<String> = store.tickedIds(if (first) store.defaultUnticked() else store.state.value.unticked)
    private val _ticked = MutableStateFlow(opening)
    val ticked: StateFlow<Set<String>> get() = _ticked

    init { refresh() }

    private fun refresh() = publish(canSave = true, dirty = _ticked.value != opening)

    fun toggle(id: String) {
        _ticked.value = if (id in _ticked.value) _ticked.value - id else _ticked.value + id
        edited(Slot.TOP)
        refresh()
    }

    /** None ticked: Opslaan stays enabled and says so (D52); nothing is sent. */
    override fun preflight(): List<FormError>? = if (_ticked.value.isEmpty()) listOf(FormError(Slot.TOP, Msg.NONE_PICKED)) else null

    override suspend fun attempt(): FormOutcome = when (store.save(_ticked.value)) {
        DeviceCalendarStore.SaveResult.SAVED -> FormOutcome.SAVED
        DeviceCalendarStore.SaveResult.REMOVED -> FormOutcome.LEAVE
        DeviceCalendarStore.SaveResult.TOO_MANY -> { fail(FormError(Slot.TOP, Msg.TOO_MANY_DEVICES)); FormOutcome.STAY }
        DeviceCalendarStore.SaveResult.FAILED -> { fail(FormError(Slot.TOP, Msg.NOT_SAVED)); FormOutcome.STAY }
        DeviceCalendarStore.SaveResult.DEMO_READ_ONLY -> { fail(FormError(Slot.TOP, Msg.DEMO_READ_ONLY)); FormOutcome.STAY }
    }

    override fun clearSecrets() {}
}
