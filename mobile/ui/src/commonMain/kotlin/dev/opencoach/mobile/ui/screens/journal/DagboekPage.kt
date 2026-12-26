package dev.opencoach.mobile.ui.screens.journal

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.BodyKind
import dev.opencoach.mobile.api.BodySeverity
import dev.opencoach.mobile.api.DismissReason
import dev.opencoach.mobile.api.Journal
import dev.opencoach.mobile.api.JournalDayKey
import dev.opencoach.mobile.api.JournalEntry
import dev.opencoach.mobile.api.JournalItem
import dev.opencoach.mobile.api.Moment
import dev.opencoach.mobile.body.BodyMap
import dev.opencoach.mobile.i18n.dagboek
import dev.opencoach.mobile.state.BodyStore
import dev.opencoach.mobile.state.DagboekStore
import dev.opencoach.mobile.state.JournalStore
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.message
import dev.opencoach.mobile.text.BodyParts
import dev.opencoach.mobile.text.DagboekText
import dev.opencoach.mobile.text.JournalText
import dev.opencoach.mobile.text.TodayText
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.LocalRegular
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.Chip
import dev.opencoach.mobile.ui.components.ChipFlow
import dev.opencoach.mobile.ui.components.FrequencyStrip
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.components.Panel
import dev.opencoach.mobile.ui.components.SectionHeader
import dev.opencoach.mobile.ui.components.Segmented
import dev.opencoach.mobile.ui.components.SkeletonPanels
import dev.opencoach.mobile.ui.components.TwoColumns
import dev.opencoach.mobile.ui.components.gcIconSize
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.icons.GcIcons
import dev.opencoach.mobile.ui.theme.Gc

/**
 * The journal (mock `journal`). iPhone: Vandaag/Gisteren → open moments → the 13 items in 3 groups → Hoe vaak →
 * Lichaam row → note. iPad: left = day, moments, groups; right = Hoe vaak, Lichaam, note. One tap saves (ADR 0010).
 */
@Composable
internal fun DagboekPage(
    store: JournalStore,
    extras: DagboekStore,
    body: BodyStore,
    header: @Composable ColumnScope.() -> Unit,
    onBody: () -> Unit,
    onOpen: (String) -> Unit,
) {
    val state by store.journal.state.collectAsState()
    LaunchedEffect(store) {
        store.journal.reload()
        extras.insights.reload()
        body.home.reload()
    }
    // Every journal write (toggle, label, dismiss, parts) answers with a new Journal: refresh "Hoe vaak" and the Lichaam
    // row then, so today's square and the count follow the tap. The first value after opening is not a write.
    val current = (state as? LoadState.Data)?.value
    var seen by remember(store) { mutableStateOf<Journal?>(null) }
    LaunchedEffect(current) {
        if (current == null) return@LaunchedEffect
        val previous = seen
        seen = current
        if (previous != null && previous != current) {
            extras.insights.reload()
            body.home.reload()
        }
    }
    ScopedPage(state, header, onRetry = store.journal::reload) { journal ->
        val regular = LocalRegular.current
        var day by rememberSaveable { mutableIntStateOf(0) }
        BoxWithConstraints {
            val wide = regular && maxWidth >= 720.dp
            TwoColumns(
                wide,
                left = {
                    DaySwitch(journal, day) { day = it }
                    journal.moments.forEach { m -> Block { MomentPanel(store, m, journal.today.date) } }
                    Groups(store, extras, journal, if (day == 0) JournalDayKey.TODAY else JournalDayKey.YESTERDAY)
                },
                right = {
                    Block { Frequency(extras, journal.today.date, onOpen) }
                    Block { BodyRow(body, onBody) }
                    Text(LocalLang.current.dagboek.footnote, style = Gc.type.footnote, color = Gc.colors.ink2, modifier = Modifier.padding(horizontal = 4.dp))
                },
            )
        }
    }
}

@Composable
private fun DaySwitch(journal: Journal, day: Int, onDay: (Int) -> Unit) {
    val lang = LocalLang.current
    Segmented(
        listOf(DagboekText.dayLabel(journal.today.date, false, lang), DagboekText.dayLabel(journal.yesterday.date, true, lang)),
        day,
        onDay,
        modifier = Modifier.padding(bottom = Gc.spacing.s16),
        wrapAt = 1,
        a11yLabel = lang.dagboek.dayA11y,
    )
}

@Composable
private fun MomentPanel(store: JournalStore, m: Moment, today: String) {
    val lang = LocalLang.current
    val v2 = lang.dict.v2
    SectionHeader(v2.momentHeader(m.date != today))
    Panel {
        Text(TodayText.momentQuestion(m, lang), style = Gc.type.subheadRegular, color = Gc.colors.ink, modifier = Modifier.padding(bottom = Gc.spacing.s12))
        ChipFlow {
            m.labelOptions.filter { it != JournalItem.UNKNOWN }.forEach { item ->
                JournalText.itemName(item, lang)?.let { name -> Chip(shortName(item, name)) { store.label(m.id, item) } }
            }
            Chip(v2.nap, dashed = true) { store.dismiss(m.id, DismissReason.NAP) }
            Chip(v2.other, dashed = true) { store.dismiss(m.id, DismissReason.OTHER) }
        }
        Text(v2.momentFoot, style = Gc.type.footnote, color = Gc.colors.ink2, modifier = Modifier.padding(top = Gc.spacing.s12))
    }
}

/** The chips use the short name (mock: "Stretchen", "Koude douche"), the rows the full one. */
@Composable
private fun shortName(item: JournalItem, name: String): String = LocalLang.current.dagboek.short[item] ?: name

@Composable
private fun ColumnScope.Groups(store: JournalStore, extras: DagboekStore, journal: Journal, key: JournalDayKey) {
    val lang = LocalLang.current
    val day = if (key == JournalDayKey.TODAY) journal.today else journal.yesterday
    val logged = day.entries.associateBy { it.item }
    val error by store.action.error.collectAsState()
    var editing by remember(key) { mutableStateOf<JournalItem?>(null) }
    error?.let { Text(it.message(lang), style = Gc.type.footnote, color = Gc.colors.ink2) }
    DagboekText.groups.forEach { group ->
        Block {
            SectionHeader(lang.dict.journal.groups[group.key] ?: group.key)
            Panel(padding = false) {
                group.items.forEachIndexed { i, item ->
                    if (i > 0) Hairline()
                    val entry = logged[item]
                    JournalRow(
                        item = item,
                        entry = entry,
                        onToggle = { store.toggle(key, item, entry != null) },
                        onParts = if (item in DagboekText.withParts) ({ editing = if (editing == item) null else item }) else null,
                    )
                    if (editing == item) {
                        PartsEditor(item, entry?.parts.orEmpty(), onCancel = { editing = null }) { parts ->
                            extras.saveParts(key, item, entry?.time, parts)
                            editing = null
                        }
                    }
                }
            }
        }
    }
}

/** JournalRow (§7): 52 pt; check circle (ink + ✓ when logged), name, "gelogd 08:10 · kuiten"; › for part items. */
@Composable
private fun JournalRow(item: JournalItem, entry: JournalEntry?, onToggle: () -> Unit, onParts: (() -> Unit)?) {
    val lang = LocalLang.current
    val t = lang.dagboek
    val c = Gc.colors
    val name = lang.dict.journal.items[item]?.name ?: return
    // At accessibility sizes the margins shrink so a one-word name ("Sportmassage") still fits on its line.
    val ax = Gc.a11y.accessibilitySize
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).heightIn(min = 52.dp).gcClickable(role = Role.Checkbox, onClick = onToggle)
                .semantics(mergeDescendants = true) { stateDescription = if (entry != null) t.loggedState else t.notLoggedState }
                .padding(start = if (ax) 12.dp else Gc.spacing.panel, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CheckCircle(entry != null)
            Column(Modifier.padding(start = if (ax) 10.dp else 14.dp)) {
                Text(name, style = Gc.type.body, color = c.ink)
                if (entry != null) Text(DagboekText.loggedLine(entry, lang), style = Gc.type.footnote, color = c.ink2)
            }
        }
        if (onParts != null) {
            Box(
                Modifier.size(width = if (ax) 36.dp else 48.dp, height = 48.dp).gcClickable(role = Role.Button, shape = Gc.shapes.control, onClick = onParts).semantics { contentDescription = t.partsTitle(name) },
                contentAlignment = Alignment.Center,
            ) { Icon(GcIcons.ChevronRight, contentDescription = null, tint = c.ink2, modifier = Modifier.size(gcIconSize(18.dp))) }
        } else {
            Box(Modifier.size(width = Gc.spacing.panel, height = 1.dp))
        }
    }
}

@Composable
private fun CheckCircle(on: Boolean) {
    val c = Gc.colors
    Canvas(Modifier.size(24.dp).clearAndSetSemantics { }) {
        val r = size.minDimension / 2
        if (on) {
            drawCircle(c.ink, r)
            val s = size.minDimension
            val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
            drawLine(c.surface, Offset(s * 0.3f, s * 0.52f), Offset(s * 0.44f, s * 0.66f), stroke.width, StrokeCap.Round)
            drawLine(c.surface, Offset(s * 0.44f, s * 0.66f), Offset(s * 0.71f, s * 0.36f), stroke.width, StrokeCap.Round)
        } else {
            drawCircle(c.ink3, r - 0.75.dp.toPx(), style = Stroke(1.5.dp.toPx()))
        }
    }
}

/** The part sheet of massage / fysio / foam rollen: pick a region, tap its parts; empty = the whole body. */
@Composable
private fun PartsEditor(item: JournalItem, initial: List<String>, onCancel: () -> Unit, onSave: (List<String>) -> Unit) {
    val lang = LocalLang.current
    val t = lang.dagboek
    val c = Gc.colors
    val chosen = remember(item) { mutableStateListOf<String>().apply { addAll(initial) } }
    var region by remember(item) { mutableStateOf(initial.firstOrNull()?.let { BodyMap.part(it)?.region } ?: BodyMap.regions.first()) }
    Column(Modifier.fillMaxWidth().padding(horizontal = Gc.spacing.panel).padding(bottom = Gc.spacing.panel)) {
        Hairline()
        Text(t.partsTitle(lang.dict.journal.items[item]?.name ?: ""), style = Gc.type.subhead, color = c.ink, modifier = Modifier.padding(top = Gc.spacing.s12))
        Text(t.partsHint, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = 2.dp, bottom = Gc.spacing.s12))
        ChipFlow {
            BodyMap.regions.forEach { r -> Chip(t.regions[r] ?: r, selected = r == region, role = Role.RadioButton) { region = r } }
        }
        Hairline(Modifier.padding(vertical = Gc.spacing.s12))
        ChipFlow {
            BodyMap.parts.filter { it.region == region }.forEach { p ->
                val on = p.id in chosen
                Chip(BodyParts.label(p.id, lang), selected = on, role = Role.Checkbox) { if (on) chosen.remove(p.id) else chosen.add(p.id) }
            }
        }
        DagboekText.partsText(chosen.toList(), lang)?.let {
            Text(it, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = Gc.spacing.s12))
        }
        GcButton(t.save, { onSave(chosen.toList()) }, Modifier.padding(top = Gc.spacing.s12), kind = ActionKind.Primary, fill = true)
        GcButton(t.cancel, onCancel, Modifier.padding(top = Gc.spacing.s8), kind = ActionKind.Secondary, fill = true)
    }
}

@Composable
private fun Frequency(extras: DagboekStore, today: String, onOpen: (String) -> Unit) {
    val lang = LocalLang.current
    val t = lang.dagboek
    val c = Gc.colors
    val state by extras.insights.state.collectAsState()
    SectionHeader(t.freqTitle)
    when (val s = state) {
        is LoadState.Loading -> SkeletonPanels(lang.dict.v2.loading, listOf(220))
        is LoadState.Error -> Panel { Text(s.error.message(lang), style = Gc.type.footnote, color = c.ink2) }
        is LoadState.Data -> {
            val journal = s.value.journal
            val rows = DagboekText.frequency(journal, today)
            Panel(padding = false) {
                if (rows.isEmpty()) {
                    Text(t.freqEmpty, style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(Gc.spacing.panel))
                }
                rows.forEachIndexed { i, row ->
                    if (i > 0) Hairline()
                    val name = JournalText.itemName(row.item, lang)?.let { shortName(row.item, it) } ?: return@forEachIndexed
                    Column(Modifier.fillMaxWidth().padding(horizontal = Gc.spacing.panel, vertical = 10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(name, style = Gc.type.subheadRegular, color = c.ink, modifier = Modifier.weight(1f))
                            val right = t.times(row.count) + if (row.ready) " · ${t.toInsights}" else " · ${t.counted(row.counted, journal.minDays)}"
                            Text(
                                right,
                                style = Gc.type.footnote,
                                color = c.ink2,
                                modifier = if (row.ready) Modifier.heightIn(min = 32.dp).gcClickable(role = Role.Button) { onOpen("insights") }.padding(top = 8.dp) else Modifier,
                            )
                        }
                        FrequencyStrip(row.days, Modifier.padding(top = 6.dp))
                    }
                }
                Hairline()
                Text(t.freqNote(journal.minDays), style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(Gc.spacing.panel))
            }
        }
    }
}

@Composable
private fun BodyRow(body: BodyStore, onBody: () -> Unit) {
    val lang = LocalLang.current
    val v2 = lang.dict.v2
    val c = Gc.colors
    val state by body.home.state.collectAsState()
    val open = (state as? LoadState.Data)?.value?.body?.open.orEmpty().filter { it.kind != BodyKind.UNKNOWN && it.severity != BodySeverity.UNKNOWN }
    SectionHeader(v2.body)
    Panel(Modifier.gcClickable(role = Role.Button, shape = Gc.shapes.panel, onClick = onBody).semantics(mergeDescendants = true) { contentDescription = lang.dagboek.openBody }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(v2.spotsMarked(open.size), style = Gc.type.body, color = c.ink)
                DagboekText.bodySummary(open, lang)?.let { Text(it, style = Gc.type.footnote, color = c.ink2) }
            }
            Icon(GcIcons.ChevronRight, contentDescription = null, tint = c.ink2, modifier = Modifier.size(gcIconSize(18.dp)))
        }
    }
}
