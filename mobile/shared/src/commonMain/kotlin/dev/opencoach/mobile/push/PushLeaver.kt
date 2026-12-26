package dev.opencoach.mobile.push

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.OpenCoachApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** How long a way out waits for the server's DELETE (ADR 0050 A4: "a few seconds at most"). */
const val LEAVE_TIMEOUT_MS = 3_000L

/** What [dev.opencoach.mobile.state.AuthStore] calls on every way out (ADR 0050 A4). */
interface PushLeaving {
    /** Leaves and waits for the server's DELETE, at most [LEAVE_TIMEOUT_MS]; never throws. [delete] false: the session is gone (or was never accepted), so there is nothing to ask. */
    suspend fun leave(server: String, token: String?, delete: Boolean = true)

    /** The same for callers that cannot wait: what is local ends at once, the DELETE goes in the background. */
    fun leaveInBackground(server: String, token: String?, delete: Boolean = true): Job

    /** A login has begun (or a session that needs none is open): turning on is allowed again (ADR 0050 A4: "from its start until the next login nothing can be turned on"). */
    fun loggedIn()
}

/** Nothing on this phone (the JVM harness, tests of other things). */
object NoPushLeaving : PushLeaving {
    override suspend fun leave(server: String, token: String?, delete: Boolean) {}
    override fun leaveInBackground(server: String, token: String?, delete: Boolean): Job = Job().also { it.complete() }
    override fun loggedIn() {}
}

/**
 * ADR 0050 A4: leaving is ONE function, run by every way out (logout, logout everywhere, account deleted, a login the server no longer accepts,
 * a login that replaces a stored one, another server). What is local ends at once and in this order: a running attempt and start check stop, what
 * the app remembers is cleared (so the next person on this phone never inherits "on"), and the keys are deleted and iOS is told to stop
 * ([DevicePush.forget]): if the app is closed halfway, nothing can be read any more. Only then, with [delete], `DELETE /devices/{id}` goes to the
 * OLD server with the OLD login (a client of its own: the app's token store already belongs to whatever comes next), at most [timeoutMs]; a failure
 * does not hold the way out up. From the start of leaving until [loggedIn] nothing can be turned on ([leaving]).
 */
class PushLeaver(
    private val scope: CoroutineScope,
    private val device: DevicePush,
    private val memory: PushMemory,
    /** A client for [server] that sends exactly [token] (null: none); closed after the one call when [closeAfter]. */
    val apiWith: (server: String, token: String?) -> OpenCoachApi,
    private val timeoutMs: Long = LEAVE_TIMEOUT_MS,
    /** False when [apiWith] hands out a client somebody else owns (the JVM harness's one fake). */
    private val closeAfter: Boolean = true,
) : PushLeaving {
    /** The running attempt and start check of the current stores end (set by [dev.opencoach.mobile.state.AppPushStore]); the last one set is the current one. */
    internal var stopAttempt: () -> Unit = {}

    /** True from the start of leaving until [loggedIn]: turning on does nothing meanwhile. */
    var leaving: Boolean = false
        private set

    override fun loggedIn() { leaving = false }

    /** What is local: stop, forget in memory, forget the keys. Answers the row to delete at the server. */
    private fun begin(): String? {
        leaving = true
        stopAttempt()
        val id = memory.deviceId
        val worth = id != null || memory.on || memory.token != null || device.keys() != null
        memory.forget()
        if (worth) device.forget()
        return id
    }

    /**
     * `DELETE /devices/{id}` at [server] with exactly [token] (the server and login something began with, ADR 0050 A4). True when the row is gone
     * (deleted, or the server never had it); false when the server was not reached or refused. No time limit of its own: the caller bounds it.
     */
    suspend fun deleteRow(id: String, server: String, token: String?): Boolean {
        if (server.isEmpty()) return false
        val api = apiWith(server, token)
        return try {
            api.deleteNotificationDevice(id)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            // Offline or refused: the row stays until its session ends; what arrives can't be decrypted and shows the general line.
            e.kind == ApiException.Kind.HTTP && (e.status == 404 || e.status == 410)
        } finally {
            if (closeAfter) api.close()
        }
    }

    private suspend fun finish(rowId: String?, server: String, token: String?, delete: Boolean) {
        if (delete && rowId != null && server.isNotEmpty()) withTimeoutOrNull(timeoutMs) { deleteRow(rowId, server, token) }
    }

    override suspend fun leave(server: String, token: String?, delete: Boolean) = finish(begin(), server, token, delete)

    companion object {
        /** The real client for [server] that sends exactly [token] (never the app's own token store, which already belongs to whatever comes next). */
        fun apiWithLogin(server: String, token: String?): OpenCoachApi =
            OpenCoachApi(server, tokens = dev.opencoach.mobile.auth.InMemoryTokenStore().also { store -> store.useServer(server); token?.let { store.set(it) } })
    }

    override fun leaveInBackground(server: String, token: String?, delete: Boolean): Job {
        val id = begin()
        return scope.launch { finish(id, server, token, delete) }
    }
}
