package dev.garmincoach.mobile.state

import dev.garmincoach.mobile.api.DashboardDay
import dev.garmincoach.mobile.api.FactorKey
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.api.History
import dev.garmincoach.mobile.api.HistoryRange
import dev.garmincoach.mobile.format.CalendarDate
import dev.garmincoach.mobile.text.DaysText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Dagen (design v2 `day`): the day list (GET /api/history?days=28, or 90 after "Toon 90 dagen"), one day's details
 * (GET /api/dashboard?date=) and the series behind its charts (GET /api/history, a window ending at the selected day:
 * the series always ends at today, ADR 0013, so an older day asks for a longer fixed range and is sliced).
 */
class DaysBrowser(scope: CoroutineScope, private val api: GarminCoachApi) {
    private val _listRange = MutableStateFlow(HistoryRange.FOUR_WEEKS)
    val listRange: StateFlow<HistoryRange> = _listRange.asStateFlow()
    val list: Loader<History> = Loader(scope) { api.history(_listRange.value) }

    private val _selected = MutableStateFlow<String?>(null)
    /** The shown day; null until the first answer (= today). */
    val selected: StateFlow<String?> = _selected.asStateFlow()
    private val _today = MutableStateFlow<String?>(null)
    /** The newest day (the server's today): there is no "next" after it. */
    val today: StateFlow<String?> = _today.asStateFlow()

    val day: Loader<DashboardDay> = Loader(scope) {
        api.dashboard(_selected.value).also { d ->
            if (_selected.value == null) _today.value = d.date
            _selected.value = d.date
        }
    }

    private val _chartRange = MutableStateFlow(HistoryRange.FOUR_WEEKS)
    val chartRange: StateFlow<HistoryRange> = _chartRange.asStateFlow()
    private val _chartMetric = MutableStateFlow(FactorKey.HRV)
    /** The metric of the explained chart: HRV, or the one tapped in the small multiples. */
    val chartMetric: StateFlow<FactorKey> = _chartMetric.asStateFlow()

    /** The series for the chart and the 14 nights: at least 28 days, ending at (or after) the selected day. */
    val series: Loader<History> = Loader(scope) {
        val need = if (_chartRange.value.days < HistoryRange.FOUR_WEEKS.days) HistoryRange.FOUR_WEEKS else _chartRange.value
        api.history(DaysText.fetchRange(need, _today.value, _selected.value))
    }

    val canGoNext: Boolean get() = _selected.value != null && _selected.value != _today.value

    /** First load: the list, today, and the series. */
    fun start() {
        list.reload()
        day.reload()
        series.reload()
    }

    fun select(date: String) {
        if (date == _selected.value && day.state.value is LoadState.Data) return
        if (_today.value == null) _today.value = list.state.value.let { (it as? LoadState.Data)?.value?.to }
        _selected.value = date
        day.reload()
        series.reload()
    }

    fun previous() = shift(-1)
    fun next() { if (canGoNext) shift(1) }

    private fun shift(days: Long) {
        val current = CalendarDate.parse(_selected.value) ?: return
        select(current.plusDays(days).toString())
    }

    fun setChartRange(range: HistoryRange) {
        if (range == _chartRange.value) return
        _chartRange.value = range
        series.reload()
    }

    fun setChartMetric(metric: FactorKey) {
        if (metric in DaysText.CHART_METRICS) _chartMetric.value = metric
    }

    /** "Toon 90 dagen": the list grows to the 3-month range. */
    fun showMore() {
        if (_listRange.value != HistoryRange.FOUR_WEEKS) return
        _listRange.value = HistoryRange.THREE_MONTHS
        list.reload()
    }
}
