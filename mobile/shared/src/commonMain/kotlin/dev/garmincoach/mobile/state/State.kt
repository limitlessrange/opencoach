package dev.garmincoach.mobile.state

import dev.garmincoach.mobile.api.ApiException
import dev.garmincoach.mobile.i18n.Lang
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
    private val fetch: suspend () -> T,
) {
    private val _state = MutableStateFlow<LoadState<T>>(LoadState.Loading)
    val state: StateFlow<LoadState<T>> = _state.asStateFlow()
    private var job: Job? = null

    /** When the data on show was answered ([nowMs]); null = nothing answered yet. */
    private var answeredAtMs: Long? = null

    /** The hard read: after a write, on pull to refresh, on Retry. A newer load cancels an older one. */
    fun reload() {
        job?.cancel()
        val current = _state.value
        _state.value = if (current is LoadState.Data) current.copy(refreshing = true) else LoadState.Loading
        job = scope.launch {
            _state.value = try {
                LoadState.Data(fetch()).also { answeredAtMs = nowMs() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                LoadState.Error(e)
            }
        }
    }

    /**
     * The soft read, for a tab appearing or the app coming back to the foreground: nothing when a read is already running (its
     * answer is the one this call wanted) or when the data on show is younger than [maxAgeMs]; else a [reload].
     */
    fun reloadIfStale(maxAgeMs: Long = Freshness.TAB_MS) {
        if (job?.isActive == true) return
        if (!isStale(maxAgeMs)) return
        reload()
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

    /** A mutation answered with the new value (e.g. the Journal after a PUT): show it without another GET. */
    fun set(value: T) {
        job?.cancel()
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
        return (seconds + dev.garmincoach.mobile.format.deviceUtcOffsetSeconds(seconds)).floorDiv(86400L)
    }
}
