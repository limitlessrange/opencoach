package dev.opencoach.mobile.ui.screens.days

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
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.HistoryRange
import dev.opencoach.mobile.i18n.days
import dev.opencoach.mobile.state.DaysBrowser
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.message
import dev.opencoach.mobile.text.DayRow
import dev.opencoach.mobile.text.DaysText
import dev.opencoach.mobile.ui.LocalBottomClearance
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.LocalRegular
import dev.opencoach.mobile.ui.components.EmptyState
import dev.opencoach.mobile.ui.components.ErrorState
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.components.LargeTitle
import dev.opencoach.mobile.ui.components.Panel
import dev.opencoach.mobile.ui.components.SkeletonPanels
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.theme.Gc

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
                    Rows(rows, selected, twoPane = true, onOpen)
                    if (range == HistoryRange.FOUR_WEEKS) Box(Modifier.padding(horizontal = 16.dp)) { dev.opencoach.mobile.ui.components.GcListItem(d.showMoreDays(HistoryRange.THREE_MONTHS.days), onClick = browser::showMore) }
                } else {
                    Panel(inset, padding = false) {
                        Rows(rows, null, twoPane = false, onOpen)
                        if (range == HistoryRange.FOUR_WEEKS) {
                            Hairline()
                            Box(Modifier.padding(horizontal = Gc.spacing.panel)) { dev.opencoach.mobile.ui.components.GcListItem(d.showMoreDays(HistoryRange.THREE_MONTHS.days), onClick = browser::showMore) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.Rows(rows: List<DayRow>, selected: String?, twoPane: Boolean, onOpen: (String) -> Unit) {
    rows.forEachIndexed { i, row ->
        if (i > 0) Hairline()
        // One pane: a row opens a page and says nothing of being selected; two panes: it also marks the open page.
        DayListRow(row, if (twoPane) row.date == selected else null) { onOpen(row.date) }
    }
}

/** A button that opens the day; [marked] (two panes only) says whether it is the open page, null = no such mark. */
@Composable
internal fun DayListRow(row: DayRow, marked: Boolean?, onClick: () -> Unit) {
    val on = marked == true
    val c = Gc.colors
    val d = LocalLang.current.days
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min).heightIn(min = 62.dp).background(if (on) c.surface2 else c.surface)
            .gcClickable(role = Role.Button, onClick = onClick)
            // One label for the row: its children (date, figures) are not read again (A11).
            .clearAndSetSemantics { marked?.let { selected = it }; contentDescription = row.a11y; role = Role.Button },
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
