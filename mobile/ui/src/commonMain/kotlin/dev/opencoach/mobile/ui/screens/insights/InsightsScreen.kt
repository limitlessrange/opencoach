package dev.opencoach.mobile.ui.screens.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import dev.opencoach.mobile.ui.components.DisclosureArrow
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.stateDescription
import dev.opencoach.mobile.ui.i18n.redesign
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.WhatWorksDict
import dev.opencoach.mobile.i18n.whatWorks
import dev.opencoach.mobile.settings.platformStore
import dev.opencoach.mobile.state.InsightsStore
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.TodayStore
import dev.opencoach.mobile.text.EffectFilter
import dev.opencoach.mobile.text.EffectModel
import dev.opencoach.mobile.text.WhatWorksModel
import dev.opencoach.mobile.text.WhatWorksText
import dev.opencoach.mobile.ui.Loaded
import dev.opencoach.mobile.ui.LocalInitialDetail
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.LocalRegular
import dev.opencoach.mobile.ui.Page
import dev.opencoach.mobile.ui.components.Chip
import dev.opencoach.mobile.ui.components.ChipFlow
import dev.opencoach.mobile.ui.components.EmptyState
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.components.RootTitle
import dev.opencoach.mobile.ui.components.Panel
import dev.opencoach.mobile.ui.components.RoundIconButton
import dev.opencoach.mobile.ui.components.SectionHeader
import dev.opencoach.mobile.ui.components.TwoColumns
import dev.opencoach.mobile.ui.components.atFirstLine
import androidx.compose.ui.platform.testTag
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.icons.GcIcons
import dev.opencoach.mobile.ui.theme.Gc

/** Device flag: "Zo lees je een kaart" was shown once; afterwards it starts collapsed (§7 HowToRead). */
private const val HOW_TO_READ_SEEN = "whatWorks.howToReadSeen"

/**
 * Wat werkt in design v2 (system.md §3, mock `whatworks`). iPhone: filter chips → Zo lees je een kaart (open the first
 * time) → clear effect cards with strips → klein → nog niet genoeg → je lichaamslog; a card pushes its evidence.
 * iPad: left = ranking with compact gauges, progress, body log; right = the selected card's evidence and a collapsed
 * Zo lees je. Data: GET /api/insights (ADR 0008, 0010) and the painPatterns of GET /api/home (ADR 0009).
 */
@Composable
fun InsightsScreen(
    store: InsightsStore, today: TodayStore, onSettings: () -> Unit,
    /** The id of the open evidence, held by a host that draws the bar with the title and the back link (14f): the screen then draws neither. */
    opened: androidx.compose.runtime.MutableState<String?>? = null,
) {
    val lang = LocalLang.current
    val d = lang.dict
    val w = lang.whatWorks
    val state by store.insights.state.collectAsState()
    val homeState by today.home.state.collectAsState()
    LaunchedEffect(store) { store.insights.reload() }
    LaunchedEffect(today) { if (today.home.state.value !is LoadState.Data) today.home.reload() }

    val deviceStore = remember { platformStore() }
    val firstVisit = remember { deviceStore.get(HOW_TO_READ_SEEN) == null }
    LaunchedEffect(Unit) { deviceStore.set(HOW_TO_READ_SEEN, "1") }

    var filter by rememberSaveable { mutableStateOf(0) }
    val native = dev.opencoach.mobile.ui.LocalNativeNav.current
    val initialDetail = LocalInitialDetail.current
    val ownOpenId = rememberSaveable { mutableStateOf(initialDetail) }
    var openId by opened ?: ownOpenId
    var selectedId by rememberSaveable { mutableStateOf(initialDetail) }

    Loaded(state, d.v2.loading, d.v2.errorTitle, onRetry = store.insights::reload) { insights ->
        val regular = LocalRegular.current
        val pain = (homeState as? LoadState.Data)?.value?.painPatterns
        val all = remember(insights, pain, lang) { WhatWorksText.build(insights, pain, lang) }
        val model = all.filtered(EffectFilter.entries[filter])

        BoxWithConstraints {
            val wide = regular && maxWidth >= 860.dp
            val pushed = if (wide) null else openId?.let { id -> all.ranked.firstOrNull { it.id == id } }
            if (pushed != null) {
                Page {
                    if (opened == null) dev.opencoach.mobile.ui.components.BackText(
                        "‹ ${w.back}",
                        modifier = Modifier.heightIn(min = Gc.spacing.target).padding(top = 10.dp).gcClickable(role = Role.Button) { openId = null },
                    )
                    SectionHeader(w.evidenceHeading(pushed.name))
                    Panel { EffectDetail(pushed, lang, d.v2.watZieJe) }
                }
            } else {
                Page {
                    // Redesign R3: a pushed page under the SwiftUI shell; its bar has the title and the back (no settings circle).
                    // Design pass S10: no settings circle in the Compose chrome either (it is only the snapshot host).
                    if (opened == null) RootTitle(w.title, w.subtitle)
                    else Text(w.subtitle, style = Gc.type.subheadRegular, color = Gc.colors.ink2)
                    ChipFlow(Modifier.padding(top = Gc.spacing.s4, bottom = Gc.spacing.s4)) {
                        w.chips.forEachIndexed { i, label -> Chip(label, selected = i == filter, role = Role.RadioButton) { filter = i } }
                    }
                    when {
                        all.isEmpty -> EmptyState(w.emptyTitle, w.emptySentence(all.min))
                        wide -> Wide(model, w, lang, selectedId ?: model.ranked.firstOrNull()?.id) { selectedId = it }
                        // Redesign R7: the evidence is a native push (`insight:<id>`) under the SwiftUI shell, an in-screen page under the Compose chrome.
                        else -> Narrow(model, w, lang, firstVisit) { id -> if (native != null) native.navigate("insight", id) else openId = id }
                    }
                }
            }
        }
    }
}

/**
 * `insight:<id>` (redesign R7): one card's evidence as a native push from Wat werkt (it was an in-screen swap with a drawn
 * "‹"). The bar's title is the card's name; the same content as the Compose chrome's pushed evidence.
 */
@Composable
fun InsightEvidencePage(store: InsightsStore, today: TodayStore, id: String) {
    val lang = LocalLang.current
    val d = lang.dict
    val w = lang.whatWorks
    val state by store.insights.state.collectAsState()
    val homeState by today.home.state.collectAsState()
    LaunchedEffect(store) { if (store.insights.state.value !is LoadState.Data) store.insights.reload() }
    Loaded(state, d.v2.loading, d.v2.errorTitle, onRetry = store.insights::reload) { insights ->
        val pain = (homeState as? LoadState.Data)?.value?.painPatterns
        val all = remember(insights, pain, lang) { WhatWorksText.build(insights, pain, lang) }
        val card = all.ranked.firstOrNull { it.id == id }
        dev.opencoach.mobile.ui.NativeTitle(card?.name)
        Page {
            if (card == null) EmptyState(w.emptyTitle, w.emptySentence(all.min))
            else {
                SectionHeader(w.evidenceHeading(card.name))
                Panel { EffectDetail(card, lang, d.v2.watZieJe) }
            }
        }
    }
}

@Composable
private fun ColumnScope.Block(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.padding(bottom = Gc.spacing.s8), content = content)
}

/** iPhone (and iPad in one column): the cards in the order of the mock; a card pushes its evidence. */
@Composable
private fun ColumnScope.Narrow(model: WhatWorksModel, w: WhatWorksDict, lang: Lang, firstVisit: Boolean, onOpen: (String) -> Unit) {
    Block { HowToRead(w, startOpen = firstVisit) }
    if (model.clear.isEmpty() && model.notClear.isEmpty() && model.waiting.isEmpty() && model.body?.rows.isNullOrEmpty()) {
        Text(w.filterEmpty, style = Gc.type.subheadRegular, color = Gc.colors.ink2)
    }
    if (model.clear.isNotEmpty()) Block {
        SectionHeader(w.clearHeading(model.clear.size))
        CardList(model.clear, lang, onOpen)
    }
    if (model.notClear.isNotEmpty()) Block {
        SectionHeader(w.notClearHeading)
        CardList(model.notClear, lang, onOpen)
    }
    Waiting(model, w)
    BodyLog(model, w)
}

@Composable
private fun CardList(cards: List<EffectModel>, lang: Lang, onOpen: (String) -> Unit) {
    Panel(padding = false) {
        cards.forEachIndexed { i, e ->
            if (i > 0) Hairline()
            EffectCard(e, lang) { onOpen(e.id) }
        }
    }
}

@Composable
private fun ColumnScope.Waiting(model: WhatWorksModel, w: WhatWorksDict) {
    if (model.waiting.isEmpty()) return
    Block {
        SectionHeader(w.waitingHeading)
        Panel(padding = false) {
            model.waiting.forEachIndexed { i, p ->
                if (i > 0) Hairline()
                ProgressRow(p)
            }
        }
    }
}

/** Je lichaamslog (ADR 0009 §4): rows with a direction, the quiet count, what still waits, and the footer. */
@Composable
private fun ColumnScope.BodyLog(model: WhatWorksModel, w: WhatWorksDict) {
    val body = model.body ?: return
    if (body.empty || (body.rows.isEmpty() && body.waiting.isEmpty())) return
    Block {
        SectionHeader(w.bodyTitle)
        Panel(padding = false) {
            body.rows.forEachIndexed { i, r ->
                if (i > 0) Hairline()
                BodyRow(r)
            }
            if (body.rows.isEmpty()) Note(w.bodyNoClear, top = true)
            if (body.quiet > 0) Note(w.bodyQuiet(body.quiet), top = false)
            body.waiting.forEach { p ->
                Hairline()
                ProgressRow(p)
            }
            Hairline()
            Note(w.bodyFooter, top = true)
        }
    }
}

@Composable
private fun Note(text: String, top: Boolean) {
    Text(
        text,
        style = Gc.type.footnote,
        color = Gc.colors.ink2,
        modifier = Modifier.padding(start = Gc.spacing.panel, end = Gc.spacing.panel, top = if (top) 12.dp else 0.dp, bottom = 12.dp),
    )
}

@Composable
private fun RankRows(rows: List<EffectModel>, selectedId: String?, onSelect: (String) -> Unit) {
    Panel(padding = false) {
        rows.forEachIndexed { i, e ->
            if (i > 0) Hairline()
            EffectRow(e, selected = e.id == selectedId) { onSelect(e.id) }
        }
    }
}

/** iPad: ranking + progress + body log left; the selected card's evidence and Zo lees je (collapsed) right. */
@Composable
private fun Wide(model: WhatWorksModel, w: WhatWorksDict, lang: Lang, selectedId: String?, onSelect: (String) -> Unit) {
    val selected = model.ranked.firstOrNull { it.id == selectedId } ?: model.ranked.firstOrNull()
    TwoColumns(
        true,
        left = {
            // as on the iPhone: the clear cards under the ranking heading, the not clear ones in a block of their own under "Niet duidelijk"
            if (model.clear.isNotEmpty()) Block {
                SectionHeader(w.rankingHeading)
                RankRows(model.clear, selected?.id, onSelect)
            }
            if (model.notClear.isNotEmpty()) Block {
                SectionHeader(w.notClearHeading)
                RankRows(model.notClear, selected?.id, onSelect)
            }
            if (model.ranked.isEmpty()) Block { Text(w.filterEmpty, style = Gc.type.subheadRegular, color = Gc.colors.ink2) }
            Waiting(model, w)
            BodyLog(model, w)
        },
        right = {
            if (selected != null) Block {
                SectionHeader(w.evidenceHeading(selected.name))
                Panel { EffectDetail(selected, lang, lang.dict.v2.watZieJe) }
            }
            Block { HowToRead(w, startOpen = false) }
        },
    )
}

/** The signs of the legend in "Zo lees je een kaart", for the position test: the tag plus the name of the [LegendGlyph]. */
internal const val HOW_SIGN_TAG = "insights.how.sign."

/** "Zo lees je een kaart" (§7 HowToRead): the legend and the guardrail; open on the first visit, collapsible. */
@Composable
internal fun HowToRead(w: WhatWorksDict, startOpen: Boolean) {
    var open by rememberSaveable { mutableStateOf(startOpen) }
    val c = Gc.colors
    val expanded = dev.opencoach.mobile.ui.LocalLang.current.redesign["disclosure.expanded"]
    val collapsed = dev.opencoach.mobile.ui.LocalLang.current.redesign["disclosure.collapsed"]
    if (!open) {
        Panel(padding = false) {
            dev.opencoach.mobile.ui.components.GcListItem(w.howTitle, Modifier.padding(horizontal = Gc.spacing.panel), onClick = { open = true }, stateDescription = collapsed)
        }
        return
    }
    Panel {
        val collapse: @Composable () -> Unit = {
            Row(
                Modifier.heightIn(min = Gc.spacing.target).gcClickable(role = Role.Button) { open = false }.semantics(mergeDescendants = true) { stateDescription = expanded },
                horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(w.collapse, style = Gc.type.footnoteStrong, color = c.accentText)
                DisclosureArrow(open = true, tint = c.accentText)
            }
        }
        if (Gc.a11y.accessibilitySize) {
            // At accessibility sizes the link drops under the title instead of squeezing it.
            Text(w.howTitle, style = Gc.type.subhead, color = c.ink, modifier = Modifier.semantics { heading() })
            collapse()
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(w.howTitle, style = Gc.type.subhead, color = c.ink, modifier = Modifier.weight(1f).padding(end = Gc.spacing.s8).semantics { heading() })
                collapse()
            }
        }
        listOf(LegendGlyph.MEAN to w.howMean, LegendGlyph.BAND to w.howBand, LegendGlyph.COUNT to w.howCount).forEach { (glyph, text) ->
            Row(Modifier.padding(top = Gc.spacing.s8), verticalAlignment = Alignment.Top) {
                // The sign (24 x 18) stands at the FIRST line of its sentence at an accessibility size (#323); at the usual size it keeps its 2 pt.
                val top = if (Gc.a11y.accessibilitySize) Modifier.atFirstLine(Gc.type.subheadRegular, 18.dp) else Modifier.padding(top = 2.dp)
                Legend(glyph, top.padding(end = Gc.spacing.s12).testTag(HOW_SIGN_TAG + glyph.name))
                Text(text, style = Gc.type.subheadRegular, color = c.ink)
            }
        }
        Hairline(Modifier.padding(top = Gc.spacing.s12))
        Text(w.guardrail, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = Gc.spacing.s12))
    }
}
