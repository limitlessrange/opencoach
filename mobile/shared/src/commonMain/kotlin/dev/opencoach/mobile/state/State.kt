package dev.opencoach.mobile.state

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.i18n.Lang
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What a screen shows: loading, the data, or an error (with the data it still had, if any). */
sealed interface LoadState<out T> {
    data object Loading : LoadState<Nothing>
    data class Data<T>(val value: T, val refreshing: Boolean = false) : LoadState<T>
    data class Error(val error: ApiException) : LoadState<Nothing>
}

/** One user-facing sentence for a failed call (frontend/lib/api.ts + errors.ts wording). */
fun ApiException.message(lang: Lang): String {
    val api = lang.dict.day.api
    return when (kind) {
        ApiException.Kind.NETWORK -> lang.dict.day.unreachable
        ApiException.Kind.INVALID_RESPONSE -> api.invalidResponse
        ApiException.Kind.HTTP -> if (code == "ORIGIN_NOT_ALLOWED" || code == "UNSUPPORTED_MEDIA_TYPE") api.blocked else api.requestFailed(status ?: 0)
    }
}

/**
 * Loads one resource and keeps it in a StateFlow. `reload()` keeps showing the old data while it refreshes;
 * a newer load cancels an older one, so a slow answer never overwrites a fresh one.
 */
class Loader<T>(
    private val scope: CoroutineScope,
    /** Wall-clock epoch milliseconds, for [reloadIfStale]; tests pass their own. */
    private val nowMs: () -> Long = Freshness::nowMs,
    /** The calendar day an instant falls on (device zone); data answered on another day is stale. Tests pass their own. */
    private val dayOf: (Long) -> Long = Freshness::dayOf,
    /** The number a read takes BEFORE its request leaves (a counter, never the served data); see [startedAt]. */
    private val stamp: () -> Long = { 0L },
    private val fetch: suspend () -> T,
) {
    private val _state = MutableStateFlow<LoadState<T>>(LoadState.Loading)
    val state: StateFlow<LoadState<T>> = _state.asStateFlow()
    private var job: Job? = null

    /** The [stamp] taken when the read of the data on show began (0 = nothing answered yet); [set] takes one at the moment it is called. */
    var startedAt: Long = 0L
        private set

    /** When the data on show was answered ([nowMs]); null = nothing answered yet. */
    private var answeredAtMs: Long? = null

    /**
     * A read that keeps the old data ([reload]'s keepOnError) was sent and no read has landed since: it failed, or [set] cancelled it. What is shown may
     * be behind the server, however young it is. Only a landed read ends it: [set] often patches the old list with one answer (#285).
     */
    private var behind: Boolean = false

    /** How many reads have landed (an answer, never a failure that kept the old data): a caller tells "my read landed" from "my read failed" by this number. */
    var landings: Int = 0
        private set

    /** Called right after a read landed, in the same step as the state; a cancelled or failed read never calls it. */
    var onLanded: ((T) -> Unit)? = null

    /**
     * The hard read: after a write, on pull to refresh, on Retry. A newer load cancels an older one. [keepOnError]: a read that fails keeps the data on
     * show. [sameDay] narrows that to data answered on this local day (the weeks only, ADR 0051 section 8.3); without it the data stays, however old.
     */
    fun reload(keepOnError: Boolean = false, sameDay: Boolean = false) {
        job?.cancel()
        val current = _state.value
        _state.value = if (current is LoadState.Data) current.copy(refreshing = true) else LoadState.Loading
        val started = stamp()
        if (keepOnError) behind = true
        job = scope.launch {
            var landed: T? = null
            _state.value = try {
                LoadState.Data(fetch().also { landed = it }).also { answeredAtMs = nowMs(); startedAt = started; landings++; behind = false }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                // [keepOnError]: a read behind a write (the data on show is right, only its refresh failed) keeps what it had.
                // [sameDay]: another day's week is behind the server, so its error shows; a day of Eten or a list the person works in stays over midnight.
                if (keepOnError && current is LoadState.Data && (!sameDay || answeredToday())) current.copy(refreshing = false) else LoadState.Error(e)
            }
            landed?.let { onLanded?.invoke(it) }
        }
    }

    /**
     * [reload], then wait for it: true when the data on show is a landed read (not an error). A read that another read replaced counts as
     * landed (v5 section 13.5): the newer one is waited for too, because it reads the same verdict again. The check-in's "Meegenomen"
     * waits for it, because it may only stand when the verdict it names has been read again.
     */
    suspend fun reloadAndAwait(): Boolean {
        reload()
        return awaitRead()
    }

    /** Waits for the read under way (and any that replaces it): true when the data on show is a landed read, not an error. */
    suspend fun awaitRead(): Boolean {
        while (true) {
            val running = job ?: return false
            running.join()
            if (job === running) break
        }
        val now = _state.value
        return now is LoadState.Data && !now.refreshing
    }

    /**
     * The soft read, for a tab appearing or the app coming back to the foreground: nothing when a read is already running (its
     * answer is the one this call wanted) or when the data on show is younger than [maxAgeMs]; else a [reload]. Young data whose refresh never
     * landed ([behind]) is read again too (#285: a write that failed, then its read: the list missed what the server may have stored), and kept if that fails.
     */
    fun reloadIfStale(maxAgeMs: Long = Freshness.TAB_MS, keepOnError: Boolean = false, sameDay: Boolean = false) {
        if (job?.isActive == true) return
        if (isStale(maxAgeMs)) reload(keepOnError, sameDay) else if (behind) reload(keepOnError = true, sameDay)
    }

    /**
     * True when the data on show is not fresh (none answered yet, older than [maxAgeMs], from another calendar day, or a clock that went
     * backwards): a screen that must not draw a verdict of yesterday for a moment checks this before it draws the data.
     */
    fun isStale(maxAgeMs: Long = Freshness.TAB_MS): Boolean {
        val answeredAt = answeredAtMs
        if (_state.value !is LoadState.Data || answeredAt == null) return true
        val now = nowMs()
        val age = now - answeredAt
        // A clock that went backwards (age < 0), a long gap (a night with the device locked) and a new calendar day are all stale.
        return !(age in 0 until maxAgeMs && dayOf(now) == dayOf(answeredAt))
    }

    /** True while a read is under way. */
    val reading: Boolean get() = job?.isActive == true

    /** True when the data on show was answered on the device's local day of now (the rule of [isStale] without its age). */
    private fun answeredToday(): Boolean {
        val at = answeredAtMs ?: return false
        return dayOf(nowMs()) == dayOf(at)
    }

    /** A mutation answered with the new value (e.g. the Journal after a PUT): show it without another GET. */
    fun set(value: T) {
        job?.cancel()
        startedAt = stamp()
        _state.value = LoadState.Data(value)
        answeredAtMs = nowMs()
    }
}

/** How long a screen's data counts as fresh when it only reappears (a tab, the foreground); writes and pulls always read again. */
object Freshness {
    const val TAB_MS = 30_000L

    /**
     * Wall-clock epoch milliseconds. A monotonic clock may stand still while the device sleeps (iOS), which would keep
     * yesterday's data "fresh" after a night; the wall clock does not, and a backwards jump counts as stale.
     */
    fun nowMs(): Long = kotlin.time.Clock.System.now().toEpochMilliseconds()

    /** The device-local calendar day of an instant (days since 1970-01-01). */
    fun dayOf(epochMs: Long): Long {
        val seconds = epochMs.floorDiv(1000L)
        return (seconds + dev.opencoach.mobile.format.deviceUtcOffsetSeconds(seconds)).floorDiv(86400L)
    }
}
