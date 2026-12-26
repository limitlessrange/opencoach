package dev.opencoach.mobile.ui.screens.energy

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import dev.opencoach.mobile.ui.i18n.redesign
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.Batteries
import dev.opencoach.mobile.api.EnergyDay
import dev.opencoach.mobile.i18n.batteries
import dev.opencoach.mobile.i18n.energy
import dev.opencoach.mobile.state.CheckFlow
import dev.opencoach.mobile.state.EnergyDayStore
import dev.opencoach.mobile.text.AnswerLook
import dev.opencoach.mobile.text.BatteryCardPlan
import dev.opencoach.mobile.text.BatteryScreen
import dev.opencoach.mobile.text.BatteryShown
import dev.opencoach.mobile.text.CardVerb
import dev.opencoach.mobile.text.OldLine
import dev.opencoach.mobile.text.ScoreRow
import dev.opencoach.mobile.text.StepSlot
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.components.gcIconSize
import dev.opencoach.mobile.ui.theme.ET
import dev.opencoach.mobile.ui.theme.Gc

/** Test tags of the daily check of three parts (ADR 0035 section 3; design batteries.md). */
internal object BatteryTags {
    const val CARD = "battery-card"
    const val HEADING = "battery-heading"
    const val VERB = "battery-verb"
    const val ROWS = "battery-rows"
    const val ALERT = "battery-alert"
    const val OLD = "battery-old"
    const val EXPLAIN = "battery-explain"
    const val FLOW = "battery-flow"
    const val PROGRESS = "battery-progress"
    const val CLOSE = "battery-close"
    const val BACK = "battery-back"
    const val NEXT = "battery-next"
    const val FAIL = "battery-fail"
    const val RETRY = "battery-retry"
    const val TALLY = "battery-tally"
    const val HINT = "battery-hint"
    fun answer(i: Int) = "battery-answer-$i"
    fun row(part: String) = "battery-row-$part"
}

/**
 * Block 4 of the day (ADR 0035 sections 2.5 and 3; port of `BatteryCard.tsx`). [BatteryShown.card] decides what shows; this draws it. The heading is
 * the focus target after the flow closes ([EnergyDayStore.headingFocus]).
 */
@Composable
internal fun BatteryCard(store: EnergyDayStore, day: EnergyDay, yesterday: Boolean) {
    val lang = LocalLang.current
    val w = lang.batteries
    val c = Gc.colors
    val dateError by store.dateError.collectAsState()
    val focusTick by store.headingFocus.collectAsState()
    val heading = remember { FocusRequester() }
    // one-shot: a card made later (the Energie tab again, back from another page, a rotation) starts at the tick it finds and never moves focus
    val seen = remember { store.headingFocus.value }
    LaunchedEffect(focusTick) { if (focusTick > seen) runCatching { heading.requestFocus() } }
    val plan = BatteryShown.card(day.batteries, day.check, yesterday, dateError) ?: return
    val b = day.batteries

    Column(Modifier.fillMaxWidth().clip(Gc.shapes.panel).background(c.surface).padding(Gc.spacing.panel).testTag(BatteryTags.CARD), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
        if (plan.heading) Text(w["battery.title"], style = ET.textStrong, color = c.ink, modifier = Modifier.focusRequester(heading).focusable().testTag(BatteryTags.HEADING).semantics { heading() })
        if (plan.alert) RuledText(w["battery.error.date"], Modifier.testTag(BatteryTags.ALERT).semantics { liveRegion = LiveRegionMode.Assertive }, strong = true)
        if (b != null) {
            if (plan.intro) Text(w[if (yesterday) "battery.card.introYesterday" else "battery.card.intro"], style = ET.text, color = c.ink)
            if (plan.progress) {
                // the count and the tally stack: side by side the tenth square is squeezed on a phone
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
                    Text(BatteryShown.count(lang, b), style = ET.text, color = c.ink)
                    Tally(BatteryShown.tally(b), here = 0)
                }
                Text(w["battery.card.kept"], style = ET.text, color = c.ink)
            }
            if (plan.rows) ScoreRows(BatteryShown.rows(lang, b))
            plan.overLimit?.let { OverLine(it) }
        }
        plan.old?.let { old ->
            BatteryShown.oldLine(lang, old.level)?.let { OldBlock(it, plan, w["battery.old.note"]) }
        }
        plan.verb?.let { verb ->
            GcButton(
                w[if (verb == CardVerb.START) "battery.card.start" else if (verb == CardVerb.RESUME) "battery.card.resume" else "battery.card.change"],
                { store.openFlow(plan.verbStart) },
                // "Aanpassen" is a text verb at the content edge (N1); the two heavy buttons span the card
                Modifier.then(if (verb == CardVerb.CHANGE) Modifier else Modifier.fillMaxWidth()).heightIn(min = 56.dp).testTag(BatteryTags.VERB),
                // "Beginnen" and "Verder" are the heavy outline button (ruling B1); "Aanpassen" a plain text action
                kind = if (verb == CardVerb.CHANGE) ActionKind.Plain else ActionKind.Secondary,
                fill = verb != CardVerb.CHANGE,
            )
        }
        if (plan.explain) BatteryExplain()
    }
}

@Composable
private fun OverLine(over: Boolean) {
    val words = LocalLang.current.energy
    Text(words[if (over) "energy.check.answer.overYes" else "energy.check.answer.overNo"], style = ET.text, color = Gc.colors.ink)
}

/** "Moeheid: **Erg moe**", its own over-limit line when the day's batteries have none, and the note (an old day keeps its old answer). */
@Composable
private fun OldBlock(line: OldLine, plan: BatteryCardPlan, note: String) {
    val c = Gc.colors
    Column(Modifier.testTag(BatteryTags.OLD), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s4)) {
        Text(
            buildAnnotatedString { append(line.before); withStyle(SpanStyle(fontWeight = FontWeight(640))) { append(line.feeling) }; append(line.after) },
            style = ET.text, color = c.ink,
        )
        plan.oldOverLimit?.let { OverLine(it) }
        Text(note, style = ET.small, color = c.ink2)
    }
}

/** The three rows: name, a 12 pt track with an ink bar, the number. "Te weinig antwoorden" has no bar. The row is one spoken line (design 3). */
@Composable
private fun ScoreRows(rows: List<ScoreRow>) {
    val w = LocalLang.current.batteries
    val c = Gc.colors
    // the columns are measured, not guessed (design review S4): the number column holds "100" so every track has the same ends, and the name
    // column holds the widest of the three names, at any text size
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val numberStyle = ET.textStrong.copy(fontFeatureSettings = "tnum")
    val numberWidth = with(density) { measurer.measure("100", numberStyle, maxLines = 1).size.width.toDp() }
    val nameStyle = ET.text
    val nameWidth = with(density) { rows.maxOf { measurer.measure(it.name, nameStyle, maxLines = 1).size.width }.toDp() }
    val ring = if (c.highContrast) 2.dp else 1.dp
    Column(Modifier.testTag(BatteryTags.ROWS), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s4)) {
        rows.forEach { r ->
            val stacked = Gc.a11y.accessibilitySize
            Column(
                Modifier.fillMaxWidth().heightIn(min = 44.dp).testTag(BatteryTags.row(r.part.name)).semantics(mergeDescendants = true) { contentDescription = r.spoken },
                verticalArrangement = Arrangement.Center,
            ) {
                Box(Modifier.clearAndSetSemantics { }) {
                    val bar: @Composable (Modifier) -> Unit = { m ->
                        val n = r.score
                        if (n == null) Text(w["battery.score.none"], style = ET.small, color = c.ink2, modifier = m)
                        else Row(m, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
                            // the track is the scale: a `surface2` fill inside an `edge` ring (a `hair` track is 1.4 : 1 on the panel and shows no end)
                            Box(Modifier.weight(1f).height(12.dp).clip(Gc.shapes.panel).background(c.surface2).border(ring, c.edge, Gc.shapes.panel)) {
                                Box(Modifier.fillMaxHeight().fillMaxWidth(n.coerceIn(0, 100) / 100f).background(c.ink))
                            }
                            Text(n.toString(), style = numberStyle, color = c.ink, textAlign = TextAlign.End, modifier = Modifier.width(numberWidth))
                        }
                    }
                    if (stacked) Column(verticalArrangement = Arrangement.spacedBy(Gc.spacing.s4)) {
                        Text(r.name, style = ET.text, color = c.ink)
                        bar(Modifier.fillMaxWidth())
                    } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
                        Text(r.name, style = ET.text, color = c.ink, modifier = Modifier.width(nameWidth))
                        bar(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/** "Wat is dit?": the three explaining lines of the card, folded in place (ruling B2: not a sheet). */
@Composable
internal fun BatteryExplain() {
    val lang = LocalLang.current
    val c = Gc.colors
    var open by remember { mutableStateOf(false) }
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).gcClickable(role = Role.Button) { open = !open }.semantics { stateDescription = lang.redesign[if (open) "disclosure.expanded" else "disclosure.collapsed"] }.testTag(BatteryTags.EXPLAIN),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(lang.energy["energy.explain"], style = ET.smallStrong, color = c.ink2, modifier = Modifier.weight(1f))
            EnergyPathIcon(if (open) "M6 14.5l6-6 6 6" else "M6 9.5l6 6 6-6", c.ink2, gcIconSize(20.dp))
        }
        if (open) Column(verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
            (1..3).forEach { Text(lang.batteries["battery.explain.$it"], style = ET.small, color = c.ink2) }
        }
    }
}

/** The saved tally: one square per screen in groups of three (3 3 3 1); filled = stored, the bar under a square = the screen you are on. Decoration. */
@Composable
internal fun Tally(stored: List<Boolean>, here: Int) {
    val c = Gc.colors
    Row(Modifier.testTag(BatteryTags.TALLY).clearAndSetSemantics { }, horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
        stored.chunked(3).forEachIndexed { g, group ->
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                group.forEachIndexed { k, on ->
                    val index = g * 3 + k
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(12.dp).then(if (on) Modifier.background(c.ink) else Modifier.border(1.5.dp, c.ink2)))
                        Box(Modifier.padding(top = 2.dp).width(12.dp).height(2.5.dp).then(if (here == index + 1) Modifier.background(c.ink) else Modifier))
                    }
                }
            }
        }
    }
}

/**
 * The check, one statement a screen (ADR 0035 section 2; design batteries.md section 2; port of `BatteryFlow.tsx`). A full-screen overlay drawn by
 * Compose over the day; the page behind is hidden from VoiceOver by the caller. Focus goes to the progress line on every screen change: it reads
 * "Opgeslagen." (after a saved tap), the progress, the part and the statement. The store does the saving; this draws [CheckFlow].
 */
@Composable
internal fun BatteryFlow(store: EnergyDayStore, flow: CheckFlow, batteries: Batteries, yesterday: Boolean) {
    val lang = LocalLang.current
    val w = lang.batteries
    val words = lang.energy
    val c = Gc.colors
    val screen = BatteryShown.screen(lang, batteries, flow.step, yesterday)
    val busy = flow.busy != null
    val saved = flow.saved && !busy && flow.failed == null
    val progress = remember { FocusRequester() }
    LaunchedEffect(flow.id, flow.step) { runCatching { progress.requestFocus() } }
    // the overlay covers the tab bar: the shell hides the bar while one is up, as for a sheet
    val sheets = dev.opencoach.mobile.ui.LocalSheetCount.current
    DisposableEffect(sheets) {
        sheets?.let { it.value += 1 }
        onDispose { sheets?.let { it.value -= 1 } }
    }
    Box(Modifier.fillMaxSize().testTag(BatteryTags.FLOW).background(c.bg).semantics { isTraversalGroup = true; traversalIndex = -1f; paneTitle = w["battery.title"] }) {
        Column(
            Modifier.widthIn(max = 640.dp).fillMaxWidth().align(Alignment.TopCenter).verticalScroll(rememberScrollState())
                // the rhythm is tight on purpose (design review S1): the safe area already clears the status bar, so five answers stay above the fold at AX3+
                .padding(start = Gc.spacing.gutter, end = Gc.spacing.gutter, top = 4.dp, bottom = Gc.spacing.s16 + dev.opencoach.mobile.ui.LocalBottomClearance.current),
            verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8),
        ) {
            // one verb size for the three verbs (S6); while a request runs "Vorige" is announced as disabled, "Sluiten" is not (it does not cancel)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (flow.step > 0) {
                    Row(Modifier.heightIn(min = 56.dp).gcClickable(role = Role.Button) { store.back() }.semantics { if (busy) disabled() }.testTag(BatteryTags.BACK), verticalAlignment = Alignment.CenterVertically) {
                        EnergyPathIcon(EnergyPaths.CHEVRON_LEFT, c.ink, gcIconSize(20.dp))
                        Text(w["battery.step.back"], style = ET.textStrong, color = c.ink)
                    }
                }
                Box(Modifier.weight(1f))
                Box(Modifier.heightIn(min = 56.dp).gcClickable(role = Role.Button) { store.closeFlow() }.testTag(BatteryTags.CLOSE), contentAlignment = Alignment.Center) {
                    Text(words["energy.close"], style = ET.textStrong, color = c.ink)
                }
            }
            // "Vraag n van 10" has its fixed place on the left; "Opgeslagen." follows at the end (M3). Where the two cannot share a line (AX3+) the
            // cue has its own line, reserved on every screen, so a saved screen and an unsaved one are the same height.
            val stacked = BatteryShown.largestType(Gc.type.energyText.fontSize.value)
            val cue: @Composable () -> Unit = {
                Row(Modifier.clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
                    EnergyPathIcon(CHECK_PATH, c.ink, 20.dp)
                    Text(w["battery.step.saved"], style = ET.smallStrong, color = c.ink)
                }
            }
            Column(
                Modifier.fillMaxWidth().focusRequester(progress).focusable().testTag(BatteryTags.PROGRESS)
                    .semantics(mergeDescendants = true) { contentDescription = BatteryShown.spoken(lang, screen, saved) },
            ) {
                if (stacked) {
                    Text(BatteryShown.progress(lang, screen), style = ET.smallStrong, color = c.ink2, modifier = Modifier.clearAndSetSemantics { })
                    Box(Modifier.alpha(if (saved) 1f else 0f)) { cue() }
                } else Row(Modifier.fillMaxWidth().heightIn(min = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(BatteryShown.progress(lang, screen), style = ET.smallStrong, color = c.ink2, modifier = Modifier.weight(1f).clearAndSetSemantics { })
                    if (saved) cue()
                }
            }
            Tally(BatteryShown.tally(batteries), here = screen.number)
            // the statement reserves three LINES, not points: the answers stay where they are at every text size (M1)
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s4)) {
                screen.partName?.let { Text(it, style = ET.smallStrong, color = c.ink2, modifier = Modifier.clearAndSetSemantics { }) }
                screen.statement?.let { Text(it, style = ET.head, color = c.ink, minLines = 3, modifier = Modifier.clearAndSetSemantics { }) }
            }
            val slot = BatteryShown.slot(screen, flow.failed != null)
            // BOTH the hint and the failure block are laid out on every screen and the slot takes the taller one, so the answers sit at the same y
            // whether the screen is fresh or has failed (design re-review M1). The one not shown is alpha 0 and cleared from accessibility.
            // The failure block is stacked ("Niet opgeslagen." on its own line, "Opnieuw" under it) so no word is split at large text.
            val failed = slot == StepSlot.FAILURE
            // the hint sits at the bottom of the slot, next to the answers it explains (B11 design review S1); the failure block is the taller one
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.BottomStart) {
                if (!screen.tenth && screen.known) {
                    Text(screen.hint, style = ET.small, color = c.ink2, modifier = Modifier.testTag(BatteryTags.HINT).alpha(if (failed) 0f else 1f).then(if (failed) Modifier.clearAndSetSemantics { } else Modifier))
                }
                Column(
                    Modifier.fillMaxWidth().then(if (failed) Modifier.semantics { liveRegion = LiveRegionMode.Assertive }.testTag(BatteryTags.FAIL) else Modifier.alpha(0f).clearAndSetSemantics { }),
                ) {
                    RuledText(words["energy.saveFailed"], Modifier.fillMaxWidth(), strong = true, hidden = !failed)
                    val retry = Modifier.heightIn(min = 56.dp)
                    Box(if (failed) retry.gcClickable(role = Role.Button) { store.retryChoose() }.testTag(BatteryTags.RETRY) else retry, contentAlignment = Alignment.CenterStart) {
                        Text(words["energy.retry"], style = ET.textStrong.copy(textDecoration = TextDecoration.Underline), color = c.ink, modifier = if (failed) Modifier else Modifier.clearAndSetSemantics { })
                    }
                }
            }
            if (screen.known) {
                val answers = screen.answers
                val choose: @Composable (Int, Modifier) -> Unit = { i, m -> AnswerRow(answers[i], screen.stored == i, flow.busy == i, busy, m.testTag(BatteryTags.answer(i))) { store.choose(i) } }
                if (screen.tenth) Row(horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
                    answers.indices.forEach { i -> choose(i, Modifier.weight(1f)) }
                } else Column(verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
                    answers.indices.forEach { i -> choose(i, Modifier.fillMaxWidth()) }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Row(Modifier.heightIn(min = 56.dp).gcClickable(role = Role.Button) { store.next() }.semantics { if (busy) disabled() }.testTag(BatteryTags.NEXT), verticalAlignment = Alignment.CenterVertically) {
                    Text(w[if (screen.next) "battery.step.next" else "battery.step.skip"], style = ET.textStrong, color = c.ink)
                    EnergyPathIcon("M9.5 6l6 6-6 6", c.ink, gcIconSize(20.dp))
                }
            }
        }
    }
}

/**
 * One answer: 56 pt. The stored one has the check, the 2.5 ink ring and, up to "Grote letters", weight 680 (from AX3 up it keeps 400: 680 would wrap,
 * M2). The one on its way has the same ring, fill and weight but no check (S2); the check comes with the save. The check's slot is reserved on every
 * row, so choosing never changes the label's width, and 8 pt of padding keeps a label that ever wraps inside its ring. While a request runs the
 * answers are announced as disabled (B6) but stay in the tree, so focus stays.
 */
@Composable
private fun AnswerRow(label: String, on: Boolean, pending: Boolean, busy: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = Gc.colors
    val look = BatteryShown.look(on, pending)
    // the one on its way has the stored look (ring, fill, weight) without the check, which comes with the save (design re-review S2)
    val chosen = look != AnswerLook.PLAIN
    val bold = chosen && !BatteryShown.largestType(Gc.type.energyText.fontSize.value)
    val base = answerText(chosen)
    val style = if (chosen && !bold) base.copy(fontWeight = FontWeight(400)) else base
    Row(
        modifier.heightIn(min = 56.dp).answerLook(chosen, Gc.shapes.panel)
            .gcClickable(role = Role.RadioButton, shape = Gc.shapes.panel, onClick = onClick).padding(horizontal = Gc.spacing.s16, vertical = Gc.spacing.s8)
            .semantics { role = Role.RadioButton; selected = on; if (busy) disabled() },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s8),
    ) {
        Text(label, style = style, color = c.ink, modifier = Modifier.weight(1f))
        Box(Modifier.size(20.dp)) { if (BatteryShown.showsCheck(look)) EnergyPathIcon(CHECK_PATH, c.ink, 20.dp) }
    }
}
