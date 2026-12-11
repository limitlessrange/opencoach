package dev.garmincoach.mobile.ui.screens.days

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.api.HistoryRange
import dev.garmincoach.mobile.i18n.days
import dev.garmincoach.mobile.state.DaysBrowser
import dev.garmincoach.mobile.state.LoadState
import dev.garmincoach.mobile.state.message
import dev.garmincoach.mobile.text.DayRow
import dev.garmincoach.mobile.text.DaysText
import dev.garmincoach.mobile.ui.LocalBottomClearance
import dev.garmincoach.mobile.ui.LocalLang
import dev.garmincoach.mobile.ui.LocalRegular
import dev.garmincoach.mobile.ui.components.EmptyState
import dev.garmincoach.mobile.ui.components.ErrorState
import dev.garmincoach.mobile.ui.components.Hairline
import dev.garmincoach.mobile.ui.components.LargeTitle
import dev.garmincoach.mobile.ui.components.Panel
import dev.garmincoach.mobile.ui.components.SkeletonPanels
import dev.garmincoach.mobile.ui.components.gcClickable
import dev.garmincoach.mobile.ui.theme.Gc

/**
 * The day list (§2 list + detail): newest first, each day with its readiness number and band word. On iPad it is the
 * 320 pt surface column next to the details (the shown day marked with an ink rule); on iPhone a page of its own.
 */
@Composable
fun DayList(browser: DaysBrowser, modifier: Modifier, onOpen: (String) -> Unit) {
    val lang = LocalLang.current
    val d = lang.days
    val regular = LocalRegular.current
    val state by browser.list.state.collectAsState()
    val selected by browser.selected.collectAsState()
    val range by browser.listRange.collectAsState()
    val c = Gc.colors
    Column(
        modifier.background(if (regular) c.surface else c.bg).verticalScroll(rememberScrollState())
            .padding(bottom = Gc.spacing.s24 + LocalBottomClearance.current),
    ) {
        Box(Modifier.padding(start = Gc.spacing.gutter.coerceAtMost(16.dp), end = Gc.spacing.gutter.coerceAtMost(16.dp), top = if (regular) 24.dp else Gc.spacing.s12, bottom = Gc.spacing.s12)) {
            LargeTitle(lang.dict.common.nav.days, d.listSubtitle)
        }
        val inset = if (regular) Modifier else Modifier.padding(horizontal = Gc.spacing.gutter)
        when (val s = state) {
            is LoadState.Loading -> Box(inset) { SkeletonPanels(lang.dict.v2.loading, listOf(64, 64, 64, 64, 64)) }
            is LoadState.Error -> Box(inset) { ErrorState(lang.dict.v2.errorTitle, s.error.message(lang), lang.dict.v2.retry, browser.list::reload, null, null) }
            is LoadState.Data -> {
                val rows = DaysText.listRows(s.value, lang)
                if (rows.isEmpty()) {
                    Box(inset) { EmptyState(d.listEmpty, d.listEmptySentence) }
                } else if (regular) {
                    Hairline()
                    Rows(rows, selected, onOpen)
                    if (range == HistoryRange.FOUR_WEEKS) Box(Modifier.padding(horizontal = 16.dp)) { dev.garmincoach.mobile.ui.components.GcListItem(d.showMoreDays(HistoryRange.THREE_MONTHS.days), onClick = browser::showMore) }
                } else {
                    Panel(inset, padding = false) {
                        Rows(rows, null, onOpen)
                        if (range == HistoryRange.FOUR_WEEKS) {
                            Hairline()
                            Box(Modifier.padding(horizontal = Gc.spacing.panel)) { dev.garmincoach.mobile.ui.components.GcListItem(d.showMoreDays(HistoryRange.THREE_MONTHS.days), onClick = browser::showMore) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.Rows(rows: List<DayRow>, selected: String?, onOpen: (String) -> Unit) {
    rows.forEachIndexed { i, row ->
        if (i > 0) Hairline()
        DayListRow(row, row.date == selected) { onOpen(row.date) }
    }
}

@Composable
private fun DayListRow(row: DayRow, on: Boolean, onClick: () -> Unit) {
    val c = Gc.colors
    val d = LocalLang.current.days
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min).heightIn(min = 62.dp).background(if (on) c.surface2 else c.surface)
            .gcClickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { selected = on; contentDescription = row.a11y },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(if (on) c.ink else c.surface))
        Column(Modifier.weight(1f).padding(start = 13.dp, top = 10.dp, bottom = 10.dp)) {
            Text(row.label, style = Gc.type.subhead, color = c.ink)
            Text(row.band ?: d.noScore, style = Gc.type.footnote, color = c.ink2)
        }
        Text(
            row.score ?: "—",
            style = numeralStyle(Gc.type.title3),
            color = if (row.score == null) c.ink3 else c.ink,
            modifier = Modifier.padding(start = 8.dp, end = 16.dp),
        )
    }
}
