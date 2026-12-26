package dev.opencoach.mobile.state

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.NotificationDevice
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.SubscribeInput
import dev.opencoach.mobile.api.SubscribeKeys
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.push.DevicePush
import dev.opencoach.mobile.push.PushFailure
import dev.opencoach.mobile.push.PushInputs
import dev.opencoach.mobile.push.PushKeys
import dev.opencoach.mobile.push.PushLeaver
import dev.opencoach.mobile.push.PushMemory
import dev.opencoach.mobile.push.PushPermission
import dev.opencoach.mobile.push.PushPhase
import dev.opencoach.mobile.push.PushRules
import dev.opencoach.mobile.push.RelayState
import dev.opencoach.mobile.text.NotifyText
import dev.opencoach.mobile.text.TestOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** What the app-wide parts hand to [AppPushStore] (one set per process, like the calendars' slot): the phone, what it remembers, the way out and the session's demo flag. */
class PushEnv(
    val device: DevicePush,
    val memory: PushMemory,
    val leaver: PushLeaver,
    /** The session answer said `demo` (kept after login, ADR 0050 A2 state 3). */
    val demo: () -> Boolean = { false },
    /** The server address and the login of the moment: an attempt keeps the ones it began with and cleans up with them (ADR 0050 A4). */
    val server: () -> String = { "" },
    val token: () -> String? = { null },
    /** False while no session answer of this server has been read (the tap then reads it before iOS is asked). */
    val demoKnown: () -> Boolean = { true },
    /** Reads the session answer now: its demo flag, null = it could not be read. */
    val readDemo: suspend () -> Boolean? = { null },
)

/** What the block draws from, besides the device list ([PushRules.block]). */
data class PushState(
    val relay: RelayState = RelayState.UNKNOWN,
    val permission: PushPermission? = null,
    val phase: PushPhase = PushPhase.IDLE,
    val failure: PushFailure? = null,
    val justOn: Boolean = false,
    /** The demo said so (the session, or a write that came back `DEMO_READ_ONLY`). */
    val demo: Boolean = false,
    val on: Boolean = false,
    val wasOn: Boolean = false,
    val deviceId: String? = null,
    /** An attempt ended and the device list has not been read again yet: the status line stays quiet ([PushRules.statusSpoken]). */
    val listPending: Boolean = false,
)

/**
 * Turning notifications on for this phone and knowing whether they are on (ADR 0050 A2, A4, A5; design 2026-12-23). The work belongs to this store,
 * not to the page: leaving the page does not stop an attempt. One attempt at a time; it has [attemptMs] from the person's answer to iOS
 * (not from the tap), and what comes after changes nothing but deleting the row it made. An attempt, like the start check, keeps the server and
 * the login it began with and cleans up with them. The shared parts (phone, memory, way out) are [PushEnv].
 */
class AppPushStore(
    private val scope: CoroutineScope,
    private val api: OpenCoachApi,
    private val notifications: NotificationStore,
    private val env: PushEnv,
    private val language: () -> String = { "nl" },
    private val attemptMs: Long = ATTEMPT_MS,
    /** How long one cleanup DELETE may take, and how long a new attempt waits for the cleanup of the one before. */
    private val cleanupMs: Long = 5_000L,
    /** How long the tap's reads (the session's demo flag, `app-push`) may take before iOS is asked. */
    private val readMs: Long = READ_MS,
) {
    private val device get() = env.device
    private val memory get() = env.memory

    private val _state = MutableStateFlow(PushState())
    val state: StateFlow<PushState> = _state.asStateFlow()

    /**
     * One attempt or one start check, with the [server] and [token] it began with. [dead] = ended, expired or stopped: what it still does changes
     * nothing (but removing its own row).
     */
    private class Run(val server: String, val token: String?) {
        var dead = false
        var rowId: String? = null
        var timer: Job? = null
        var madeKeys = false
    }

    /** [a] is over: whatever it still does changes nothing; its clock stops and the next tap may start another. */
    private fun close(a: Run) {
        a.dead = true
        a.timer?.cancel()
        if (attempt === a) attempt = null
    }

    private var attempt: Run? = null
    private var checking: Run? = null
    /** The attempt that last wrote the row id to the memory: a late cleanup of an older one never deletes its row. */
    private var rowOwner: Run? = null
    /** The attempt that last made keys: a late cleanup of an older one never deletes them. */
    private var keysOwner: Run? = null
    private var wentToSettings = false
    private var checked = false

    /** The cleanups under way (a DELETE of a row, with what follows it): a new attempt waits for them, at most [cleanupMs]. */
    private val cleanups = mutableListOf<CompletableDeferred<Unit>>()

    init {
        env.leaver.stopAttempt = ::stop
        mirror()
    }

    private fun mirror() {
        _state.value = _state.value.copy(on = memory.on, wasOn = memory.wasOn, deviceId = memory.deviceId, demo = _state.value.demo || env.demo())
    }

    private fun update(change: (PushState) -> PushState) { _state.value = change(_state.value) }

    val supported: Boolean get() = device.supported
    val deviceLabel: String get() = device.deviceLabel

    /** True once the block can be drawn without it moving: nothing to read (not in this build) or the relay and the permission have each answered or failed. */
    fun known(s: PushState = _state.value): Boolean = !device.supported || (s.relay != RelayState.UNKNOWN && s.permission != null)

    /** The inputs of [PushRules.block] for the device list [devices] (null = not read). */
    fun inputs(devices: List<NotificationDevice>?, s: PushState = _state.value): PushInputs = PushInputs(
        supported = device.supported, demo = s.demo || env.demo(), relay = s.relay, permission = s.permission, phase = s.phase,
        failure = s.failure, on = s.on, wasOn = s.wasOn,
        thisRow = s.deviceId?.let { id -> devices?.firstOrNull { it.id == id } }, justOn = s.justOn,
    )

    // ---- the device list the page shows ----

    private fun rows(): List<NotificationDevice>? = (notifications.devices.state.value as? LoadState.Data)?.value

    /** The row the server just made is in the list before the state says "on": the old list does not have it (nothing in between, nothing that vanishes). */
    private fun listPut(row: NotificationDevice) {
        val now = rows() ?: return
        notifications.devices.set(now.filter { it.id != row.id } + row)
    }

    private fun listDrop(id: String) {
        val now = rows() ?: return
        if (now.any { it.id == id }) notifications.devices.set(now.filter { it.id != id })
    }

    /**
     * The list is read again after an attempt changed it. A failed read keeps the list on show (what [listPut] and [listDrop] made is right). Until
     * the read has landed the status line says nothing: the block's sentence is the one spoken line ([PushRules.statusSpoken]).
     */
    private fun settle() {
        update { it.copy(listPending = true) }
        notifications.devices.reload(keepOnError = true)
        scope.launch {
            notifications.devices.awaitRead()
            update { it.copy(listPending = false) }
        }
    }

    // ---- reading ----

    /** Reads what the page and the door on Energie need: the demo flag, the permission and (when this build can send) `app-push`. */
    fun refresh() {
        mirror()
        if (!device.supported) return
        scope.launch { readPermission() }
        scope.launch { readRelay() }
    }

    /** The page of Meldingen opens: [refresh], and the "test sent" sentence of an earlier visit goes. */
    fun pageOpened() {
        update { it.copy(justOn = false) }
        refresh()
    }

    /** The page is left: our button to the iOS settings no longer counts as "in this visit". */
    fun pageClosed() { wentToSettings = false }

    private suspend fun readPermission(): PushPermission {
        val p = permissionNow()
        update { it.copy(permission = p) }
        return p
    }

    private suspend fun readRelay(): RelayState {
        val answer = try {
            val info = api.appPush()
            if (info.relay.isNullOrBlank()) RelayState.NOT_SERVER to null else RelayState.AVAILABLE to info.relay
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            lastWasNetwork = e.kind == ApiException.Kind.NETWORK
            // 404 = an older server; anything else could not be read (the block draws what the rest says, the tap reads again).
            if (e.kind == ApiException.Kind.HTTP && e.status == 404) RelayState.NOT_SERVER to null else RelayState.UNREADABLE to null
        }
        relayUrl = answer.second
        update { it.copy(relay = answer.first) }
        return answer.first
    }

    private var relayUrl: String? = null

    private suspend fun permissionNow(): PushPermission = suspendCancellableCoroutine { c -> device.permission { if (c.isActive) c.resume(it) } }
    private suspend fun askNow(): Boolean = suspendCancellableCoroutine { c -> device.requestPermission { if (c.isActive) c.resume(it) } }
    private suspend fun tokenNow(): String? = suspendCancellableCoroutine { c -> device.token { if (c.isActive) c.resume(it) } }

    // ---- the tap ----

    /**
     * "Meldingen aanzetten": busy from the tap to the test's answer. A second tap while busy does nothing, and so does a tap from the start of
     * leaving until the next login (ADR 0050 A4). The tap first reads the session's demo flag (when this server's answer is not there yet) and
     * `app-push` (unless this visit has an answer), together within [readMs], so iOS is never asked on a server that cannot send; then asks iOS
     * (once in the life of an install); the 20 seconds count from that answer. Nothing already made is touched until this attempt has made keys.
     */
    fun turnOn() {
        if (env.leaver.leaving) return
        if (attempt != null) return
        // A start check still under way read the list before this tap: what it finds is old, and it would forget what this attempt makes.
        checking?.let { close(it) }
        val mine = Run(env.server(), env.token())
        attempt = mine
        lastWasNetwork = false
        mirror()
        update { it.copy(phase = PushPhase.BUSY, failure = null, justOn = false) }
        scope.launch { run(mine) }
    }

    private suspend fun waitForCleanups() {
        withTimeoutOrNull(cleanupMs) { cleanups.toList().forEach { it.await() } }
    }

    private suspend fun <T> tracked(block: suspend () -> T): T {
        val done = CompletableDeferred<Unit>()
        cleanups += done
        try {
            return block()
        } finally {
            cleanups -= done
            done.complete(Unit)
        }
    }

    /** True: the session's flag and `app-push` are known. False: the session could not be read (no iOS question for a server that may be a demo). */
    private suspend fun readBeforeAsking(): Boolean {
        if (!env.demoKnown()) {
            env.readDemo() ?: return false
            mirror()
            if (_state.value.demo) return true
        }
        val known = _state.value.relay
        if (known != RelayState.AVAILABLE && known != RelayState.NOT_SERVER) readRelay()
        return true
    }

    private suspend fun run(a: Run) {
        // 0. The cleanup of the attempt before this one (its row, its keys) is done first, at most cleanupMs.
        waitForCleanups()
        if (a.dead) return
        // 1. A demo or a server without app notifications: no question to iOS.
        mirror()
        if (_state.value.demo) return end(a)
        val read = withTimeoutOrNull(readMs) { readBeforeAsking() }
        if (a.dead) return
        if (read != true) return fail(a, PushFailure.UNREACHABLE)
        mirror()
        if (_state.value.demo) return end(a)
        when (_state.value.relay) {
            RelayState.NOT_SERVER -> return end(a)
            RelayState.AVAILABLE -> Unit
            else -> return fail(a, PushFailure.UNREACHABLE.takeIf { lastWasNetwork } ?: PushFailure.GENERIC)
        }
        val base = relayUrl ?: return fail(a, PushFailure.GENERIC)
        // 2. iOS: the question is asked once in the life of an install; no clock runs while the person reads it.
        var permission = readPermission()
        if (a.dead) return
        if (permission == PushPermission.NOT_ASKED) {
            permission = if (askNow()) PushPermission.ALLOWED else PushPermission.REFUSED
            update { it.copy(permission = permission) }
            if (a.dead) return
        }
        if (permission == PushPermission.REFUSED) return end(a)
        // 3. From the person's answer: the limit.
        a.timer = scope.launch {
            delay(attemptMs)
            expire(a)
        }
        val token = tokenNow()
        if (a.dead) return
        if (token.isNullOrEmpty()) return fail(a, PushFailure.GENERIC)
        val keys = device.newKeys() ?: return fail(a, PushFailure.GENERIC)
        // From here the keys of an earlier registration are gone: this attempt answers for them too.
        a.madeKeys = true
        keysOwner = a
        val created = try {
            api.subscribeDevice(subscribeInput(base, token, keys))
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            return fail(a, kindOf(e), e)
        }
        a.rowId = created.id
        if (a.dead) return drop(a)
        // The row this phone had before is not readable any more: one row for this phone, never two. "On" waits for the test.
        val old = memory.deviceId
        memory.deviceId = created.id
        memory.token = token
        memory.on = false
        rowOwner = a
        mirror()
        if (old != null && old != created.id) {
            if (deleteRow(a, old)) {
                listDrop(old)
                // This phone keeps its row in the list (nothing under it moves); it says "Uit" until the test was accepted.
                if (!a.dead) listPut(created.copy(enabled = false))
            }
            if (a.dead) return drop(a)
        }
        val outcome = try {
            NotifyText.testOutcome(api.testNotificationDevice(created.id))
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            if (a.dead) return drop(a)
            return fail(a, kindOf(e), e)
        }
        if (a.dead) return drop(a)
        if (outcome != TestOutcome.Sent) return fail(a, PushFailure.GENERIC)
        memory.on = true
        memory.markWasOn()
        close(a)
        // The old list does not have the new row: it goes in before the block says "on", and the read behind it can only confirm.
        listPut(created)
        mirror()
        update { it.copy(phase = PushPhase.IDLE, failure = null, justOn = true) }
        settle()
    }

    private fun subscribeInput(base: String, token: String, keys: PushKeys) =
        SubscribeInput(PushRules.endpoint(base, token), keys.body(), PushRules.label(device.deviceLabel, Lang.parse(language())), language())

    private var lastWasNetwork = false

    private fun kindOf(e: ApiException): PushFailure {
        lastWasNetwork = e.kind == ApiException.Kind.NETWORK
        return if (lastWasNetwork) PushFailure.UNREACHABLE else PushFailure.GENERIC
    }

    /** The attempt ends without "on" and without a failure to show (refused, no demo write, not on this server: the block's own state says why). */
    private fun end(a: Run) {
        if (a.dead) return
        close(a)
        update { it.copy(phase = PushPhase.IDLE, failure = null) }
    }

    /** A step failed: the page says so, and what this attempt made is undone ([giveUp]), so the list never says "Aan" for a phone that has no working notifications (design section 2). */
    private suspend fun fail(a: Run, kind: PushFailure, error: ApiException? = null) {
        if (a.dead) return drop(a)
        close(a)
        if (error != null && error.isDemoReadOnly) {
            update { it.copy(demo = true, phase = PushPhase.IDLE, failure = null) }
        } else {
            update { it.copy(phase = PushPhase.FAILED, failure = kind, justOn = false) }
        }
        giveUp(a)
    }

    /** The 20 seconds from the person's answer have passed: the page says it did not work; what comes later deletes its row and changes nothing else. */
    private fun expire(a: Run) {
        if (a.dead) return
        close(a)
        update { it.copy(phase = PushPhase.FAILED, failure = PushFailure.GENERIC, justOn = false) }
        // A row the POST already made goes now; one still on its way goes when its answer comes ([run] sees `dead`).
        scope.launch { giveUp(a) }
    }

    /**
     * [a] ends without "on" and was not stopped by a way out (that one cleaned up itself): its row goes. When it made keys, those replaced an earlier
     * registration's, so that row is no use any more and goes too, and the keys and the memory with it. An attempt that made no keys destroys
     * nothing: the id and the keys of an earlier registration stay (ADR 0050 A2). A row that could not be deleted (offline) keeps its id here, never
     * "on" and without keys: the next start check, the next attempt or leaving deletes it.
     */
    private suspend fun giveUp(a: Run) = tracked {
        val stuck = removeRow(a)
        if (a.madeKeys && keysOwner === a) {
            device.forget()
            val left = memory.deviceId
            val gone = left == null || (left != stuck && deleteRow(a, left))
            // Whoever made keys while that waited owns the memory now.
            if (keysOwner === a) {
                if (gone) {
                    left?.let(::listDrop)
                    memory.forget()
                } else {
                    memory.on = false
                }
                mirror()
            }
        }
    }

    /**
     * Deletes the row [a] made (bounded, with the server and login [a] began with), unless a newer attempt has taken that row over. The id when the
     * server still has it as far as we know: then it stays in the memory (or goes back in it, while the same login is open), so it is deleted later.
     */
    private suspend fun removeRow(a: Run): String? {
        val id = a.rowId ?: return null
        a.rowId = null
        val owner = rowOwner
        if (owner != null && owner !== a && memory.deviceId == id) return null
        val gone = deleteRow(a, id)
        if (gone) {
            if (owner === a && memory.deviceId == id && !memory.on) {
                memory.deviceId = null
                memory.token = null
            }
        } else if (memory.deviceId == null && !memory.on && !env.leaver.leaving && a.server == env.server() && a.token == env.token()) {
            memory.deviceId = id
        }
        listDrop(id)
        mirror()
        settle()
        return id.takeUnless { gone }
    }

    /** The end of an attempt that was already over: only its row goes. */
    private suspend fun drop(a: Run) { removeRow(a) }

    /** `DELETE /devices/{id}` at the server with the login [r] began with, not the app's own (those may be another by now), bounded by [cleanupMs]. */
    private suspend fun deleteRow(r: Run, id: String): Boolean = tracked {
        withTimeoutOrNull(cleanupMs) { env.leaver.deleteRow(id, r.server, r.token) } ?: false
    }

    /** An attempt or a check that is running ends without a trace (a way out, "Verwijderen", or stores replaced): no failure line, nothing "on". */
    fun stop() {
        checking?.let { close(it) }
        val a = attempt ?: return
        close(a)
        update { it.copy(phase = PushPhase.IDLE, failure = null, justOn = false) }
    }

    // ---- the iOS settings ----

    /**
     * This app's own notification page in iOS. From state 5's button ([goOn]) coming back with permission is the app's cue to go on by itself
     * ([onForeground]); from this phone's own page it is not: a new attempt would replace the row that page shows.
     */
    fun openSettings(goOn: Boolean = true) {
        wentToSettings = goOn
        device.openSettings()
    }

    /**
     * The app came to the front (every time): the permission is read again. Allowed now, was refused, and the person went to the iOS settings with
     * OUR button in this visit: it goes on by itself (they asked for it twice already and no question follows). Allowed in any other way: the
     * block shows its button. Still refused: nothing changes. This phone's row still in the list and on: nothing is sent.
     */
    fun onForeground() {
        if (!device.supported) return
        scope.launch {
            val before = _state.value.permission
            val now = readPermission()
            if (!(wentToSettings && before == PushPermission.REFUSED && now == PushPermission.ALLOWED)) return@launch
            wentToSettings = false
            val s = _state.value
            val here = s.deviceId?.let { id -> rows()?.firstOrNull { it.id == id } }
            if (s.on && here != null && here.enabled) return@launch
            turnOn()
        }
    }

    // ---- this phone's page ----

    /** True when [id] is the row of this phone. */
    fun isThisPhone(id: String): Boolean = PushRules.isThisPhone(id, memory.deviceId)

    /** This phone's row was removed from its own page (the DELETE answered): the keys go and iOS is told to stop. "It was on once" stays. */
    fun removedHere() {
        stop()
        memory.forget()
        device.forget()
        mirror()
    }

    // ---- A5: the start check ----

    /**
     * ADR 0050 A5, at each app start with a valid login (once per login, whoever calls) and "on" remembered: first read the device list, then ask iOS for the token.
     *  - this phone not in the list: it is off now (somebody removed it, or Apple said it was gone); the keys go.
     *  - its row is off: nothing. NEVER a `POST`: that would turn it on. The switch is read again just before a `POST` that would follow.
     *  - on, but no keys here (a phone restored from a backup): off; the server's row goes only when iOS gives the token remembered, else it may be another phone's.
     *  - on and the token changed: `POST` the new one, then delete the old row.
     *  - no token, or the list can't be read: nothing, next start again.
     *  - an attempt that was cut off halfway (an id, but never "on"): its row is deleted, then the keys and the memory go.
     * Like an attempt it is stopped by every way out and by "Verwijderen" ([stop]); a row it made after that is deleted with the login it began with.
     */
    fun startCheck(): Job? {
        if (checked || attempt != null) return null
        if (!memory.on && memory.deviceId == null) return null
        checked = true
        val mine = Run(env.server(), env.token())
        checking = mine
        return scope.launch { check(mine) }
    }

    private suspend fun check(c: Run) {
        if (!memory.on) {
            // Cut off between the POST and the test: the half-made row goes, then what is kept here. Not reached (offline): next start again.
            val id = memory.deviceId ?: return
            val gone = deleteRow(c, id)
            if (c.dead || !gone) return
            listDrop(id)
            forgetHere()
            return
        }
        val list = try {
            api.notificationDevices()
        } catch (e: CancellationException) {
            throw e
        } catch (_: ApiException) {
            return
        }
        if (c.dead) return
        notifications.devices.set(list)
        val id = memory.deviceId
        val row = id?.let { i -> list.firstOrNull { it.id == i } }
        if (row == null) {
            forgetHere()
            return
        }
        if (!row.enabled) return
        val keys = device.keys()
        val token = tokenNow()
        if (c.dead) return
        if (keys == null) {
            // "On" with no keys is "off". The row goes too only when iOS gives the token remembered: else it may be the old phone's, which still works.
            if (token != null && token == memory.token) {
                val gone = deleteRow(c, row.id)
                if (c.dead) return
                if (!gone) {
                    // Off here; the id stays, so the next start deletes the row.
                    memory.on = false
                    mirror()
                    return
                }
            }
            forgetHere()
            notifications.devices.reload(keepOnError = true)
            return
        }
        if (token == null || token == memory.token) return
        val base = try {
            api.appPush().relay
        } catch (e: CancellationException) {
            throw e
        } catch (_: ApiException) {
            null
        }
        if (c.dead) return
        if (base == null) return
        // The person may have switched the row off while this waited: a POST would turn it on again.
        if (rows()?.firstOrNull { it.id == row.id }?.enabled != true) return
        // Tracked: a tap that stops this check waits until the row of this POST is gone, so the cleanup never deletes the row of the tap.
        val created = tracked {
            val made = try {
                api.subscribeDevice(subscribeInput(base, token, keys))
            } catch (e: CancellationException) {
                throw e
            } catch (_: ApiException) {
                null
            }
            if (made != null && c.dead) {
                // Stopped while the POST was on its way: the row it made is nobody's.
                c.rowId = made.id
                removeRow(c)
                null
            } else {
                made
            }
        } ?: return
        memory.deviceId = created.id
        memory.token = token
        mirror()
        listPut(created)
        if (created.id != row.id) {
            if (deleteRow(c, row.id)) listDrop(row.id)
            if (c.dead) return
        }
        settle()
    }

    /** "On" ends here without a person's say: the memory (but "it was on once") and the keys go; the block shows its button. */
    private fun forgetHere() {
        memory.forget()
        device.forget()
        mirror()
    }

    private fun PushKeys.body() = SubscribeKeys(p256dh, auth)

    companion object {
        /** ADR 0050 A2: an attempt has 20 seconds from the person's answer to iOS. */
        const val ATTEMPT_MS = 20_000L

        /** The tap's reads before iOS is asked: the session's demo flag and `app-push`, together. */
        const val READ_MS = 10_000L
    }
}
