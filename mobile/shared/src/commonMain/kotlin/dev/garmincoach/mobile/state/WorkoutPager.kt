package dev.garmincoach.mobile.state

import dev.garmincoach.mobile.api.ApiException
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.api.WorkoutSummary
import dev.garmincoach.mobile.api.WorkoutTypeCount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The workouts loaded so far for one type filter (null = all), and how to get the next page. */
data class WorkoutPages(
    val type: String? = null,
    val items: List<WorkoutSummary> = emptyList(),
    /** The opaque cursor of ADR 0007 W3, passed back verbatim; null = everything is loaded. */
    val nextBefore: String? = null,
    val types: List<WorkoutTypeCount> = emptyList(),
    val loadingMore: Boolean = false,
    val moreError: ApiException? = null,
)

/**
 * Trainingen's list with paging (GET /api/workouts?type=&before=): [load] starts over (a new filter), [loadMore] appends
 * the page after `nextBefore`. A new [load] cancels whatever was still loading, so an old answer never lands in a new list.
 */
class WorkoutPager(private val scope: CoroutineScope, private val api: GarminCoachApi, private val pageSize: Int? = null) {
    private val _state = MutableStateFlow<LoadState<WorkoutPages>>(LoadState.Loading)
    val state: StateFlow<LoadState<WorkoutPages>> = _state.asStateFlow()
    private var job: Job? = null

    val loaded: Boolean get() = _state.value is LoadState.Data

    fun load(type: String? = null) {
        job?.cancel()
        val current = (_state.value as? LoadState.Data)?.value
        _state.value = if (current != null && current.type == type) LoadState.Data(current, refreshing = true) else LoadState.Loading
        job = scope.launch {
            _state.value = try {
                val page = api.workouts(type = type, limit = pageSize)
                LoadState.Data(WorkoutPages(type, page.workouts, page.nextBefore, page.types))
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                LoadState.Error(e)
            }
        }
    }

    fun loadMore() {
        val current = (_state.value as? LoadState.Data)?.value ?: return
        val cursor = current.nextBefore ?: return
        if (current.loadingMore) return
        _state.value = LoadState.Data(current.copy(loadingMore = true, moreError = null))
        job = scope.launch {
            _state.value = try {
                val page = api.workouts(type = current.type, before = cursor, limit = pageSize)
                // A row sharing the cursor's start time is never skipped by the backend; never show it twice either.
                val seen = current.items.map { it.id }.toSet()
                LoadState.Data(
                    current.copy(
                        items = current.items + page.workouts.filter { it.id !in seen },
                        nextBefore = page.nextBefore,
                        types = page.types.ifEmpty { current.types },
                        loadingMore = false,
                    ),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                LoadState.Data(current.copy(loadingMore = false, moreError = e))
            }
        }
    }
}
