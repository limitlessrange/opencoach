package dev.opencoach.mobile.ui.screens.energy

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.opencoach.mobile.text.MEASURED_SQUARES
import dev.opencoach.mobile.text.MeasuredShown
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.CardStrength
import dev.opencoach.mobile.api.EnergyItem
import dev.opencoach.mobile.api.EnergyMetric
import dev.opencoach.mobile.api.EnergyPatterns
import dev.opencoach.mobile.api.ItemKind
import dev.opencoach.mobile.api.PatternsState
import dev.opencoach.mobile.api.Valence
import dev.opencoach.mobile.i18n.batteries
import dev.opencoach.mobile.i18n.energy
import dev.opencoach.mobile.text.BatteryShown
import dev.opencoach.mobile.state.DayStatus
import dev.opencoach.mobile.state.EnergyPatternsStore
import dev.opencoach.mobile.state.EnergyStore
import dev.opencoach.mobile.text.EnergyChart
import dev.opencoach.mobile.text.EnergyShown
import dev.opencoach.mobile.text.PROGRESS_CAP
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.Page
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.SkeletonPanels
import dev.opencoach.mobile.ui.components.spokenOnce
import dev.opencoach.mobile.ui.theme.ET
import dev.opencoach.mobile.ui.theme.Gc

internal object PatternsTags {
    const val ROOT = "energy-patterns"
    const val NOTE = "energy-patterns-note"
    const val CARD = "energy-patterns-card"
    const val EFFECT = "energy-patterns-effect"
    const val PROGRESS = "energy-patterns-progress"
    const val SINCE = "energy-patterns-since"
    const val EMPTY = "energy-patterns-empty"
    const val UNCLEAR = "energy-patterns-unclear"
    const val HOW = "energy-patterns-how"
    const val RETRY = "energy-patterns-retry"
    const val CONSENT = "energy-patterns-consent"
    const val MEASURED_TITLE = "energy-patterns-measured-title"
    const val MEASURED_INTRO = "energy-patterns-measured-intro"
    const val MEASURED_ZERO = "energy-patterns-measured-zero"
    const val MEASURED_COUNT = "energy-patterns-measured-count"
    const val MEASURED_SQUARES = "energy-patterns-measured-squares"
    const val MEASURED_FILLED = "energy-patterns-measured-filled"
    const val MEASURED_CARD = "energy-patterns-measured-card"
    const val MEASURED_NONE = "energy-patterns-measured-none"
    const val MEASURED_EXCLUDED = "energy-patterns-measured-excluded"
    const val MEASURED_WAIT = "energy-patterns-measured-wait"
    const val MEASURED_NONE_LONG = "energy-patterns-measured-none-long"
    const val MEASURED_USUAL = "energy-patterns-measured-usual"
}

/** `energy-patterns`: "Wat je ziet in je gegevens" (ADR 0034 section 10, design 9.3). The note comes first and is never folded away. */
@Composable
fun EnergyPatternsScreen(store: EnergyPatternsStore, energy: EnergyStore, open: (String) -> Unit) {
    val words = LocalLang.current.energy
    val data by store.data.collectAsState()
    val status by store.status.collectAsState()
    LaunchedEffect(Unit) { if (store.data.value == null) store.load() }
    // a consent given again: read once more
    val flow by energy.flow.collectAsState()
    var wasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(flow) { if (flow != null) wasOpen = true else if (wasOpen) { wasOpen = false; store.retry() } }
    val shown = data
    Box(Modifier.fillMaxSize().testTag(PatternsTags.ROOT)) {
        when {
            shown != null -> PatternsBody(shown, energy, open)
            status == DayStatus.ERROR -> Page(maxWidth = 640.dp) {
                Text(words["energy.error"], style = ET.text, color = Gc.colors.ink, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive })
                GcButton(words["energy.retry"], { store.retry() }, Modifier.heightIn(min = 56.dp).testTag(PatternsTags.RETRY), kind = ActionKind.Secondary)
            }
            else -> Page(maxWidth = 640.dp) { SkeletonPanels(words["energy.patterns.title"]) }
        }
    }
}

@Composable
private fun PatternsBody(p: EnergyPatterns, energy: EnergyStore, open: (String) -> Unit) {
    val lang = LocalLang.current
    val words = lang.energy
    val c = Gc.colors
    if (p.state == PatternsState.CONSENT_MISSING) {
        Page(maxWidth = 640.dp) {
            Text(words["energy.consentMissing"], style = ET.text, color = c.ink)
            GcButton(words["energy.consentMissing.read"], { readConsent(energy, open) }, Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag(PatternsTags.CONSENT), kind = ActionKind.Primary, fill = true)
            Text(words["energy.consentMissing.kept"], style = ET.small, color = c.ink2)
        }
        return
    }
    // CLEAR cards only (ADR 0034 D15): a card of any other strength has no WORSE/BETTER sentence and is not drawn; an own item with no name is dropped
    val cards = EnergyShown.visibleCards(p)
    val effects = EnergyShown.visibleEffects(p)
    val progress = EnergyShown.progressRows(p)
    Page(maxWidth = 640.dp) {
        Row(Modifier.height(IntrinsicSize.Min)) {
            Box(Modifier.width(3.dp).fillMaxHeight().background(c.ink))
            Text(words["energy.patterns.note"], style = ET.text, color = c.ink, modifier = Modifier.padding(start = Gc.spacing.s12).testTag(PatternsTags.NOTE))
        }
        val lookback = EnergyShown.lookback(p)
        if (lookback.loggingDays > 0) {
            Text(words.fill("energy.patterns.since", "weeks" to lookback.weeks.toString(), "n" to lookback.loggingDays.toString()), style = ET.small, color = c.ink2, modifier = Modifier.testTag(PatternsTags.SINCE))
        }
        Heading(words["energy.patterns.cards.title"])
        val unclear = EnergyShown.unclearText(lang, p)
        // somebody with items that show no clear link already logs: never "leg vast wat je doet" (ADR 0034 19.6)
        if (cards.isEmpty()) Text(if (unclear != null) words["energy.patterns.none"] else lang.batteries["battery.patterns.empty"], style = ET.text, color = c.ink, modifier = Modifier.testTag(PatternsTags.EMPTY))
        cards.forEach { card ->
            val n = EnergyChart.itemNames(lang, card.item)
            val glyph = EnergyChart.itemIcon(card.item)
            val sentence = BatteryShown.patternSentence(lang, card.headline.metric, card.headline.valence, n.inline) ?: return@forEach
            val count = words.fill("energy.patterns.count", "with" to card.withDays.toString(), "without" to card.withoutDays.toString())
            Column(
                Modifier.fillMaxWidth().clip(Gc.shapes.panel).background(c.surface).padding(Gc.spacing.panel).testTag(PatternsTags.CARD).spokenOnce("${n.label}. $sentence $count"),
                verticalArrangement = Arrangement.spacedBy(Gc.spacing.s4),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
                    if (glyph != null) EnergyGlyphIcon(glyph, c.ink, 20.dp)
                    Text(n.label, style = ET.textStrong, color = c.ink)
                }
                Text(sentence, style = ET.text, color = c.ink)
                Text(count, style = ET.small, color = c.ink2)
            }
        }
        MeasuredShown.view(lang, p)?.let { MeasuredPart(it) }
        if (effects.isNotEmpty()) {
            Heading(words["energy.patterns.effects.title"])
            // one ruled list in one panel, not a box per sentence (design review E11b S7)
            Column(Modifier.fillMaxWidth().clip(Gc.shapes.panel).background(c.surface).padding(horizontal = Gc.spacing.panel)) {
                effects.forEachIndexed { i, m ->
                    if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(c.hair))
                    Text(EnergyChart.momentEffectText(lang, EnergyChart.itemNames(lang, m.item).inline, m.extraMean, m.n), style = ET.text, color = c.ink, modifier = Modifier.fillMaxWidth().padding(vertical = Gc.spacing.s12).testTag(PatternsTags.EFFECT))
                }
            }
        }
        val how = EnergyShown.howUnder(lang, p)
        // "Nog geen duidelijke samenhang": one line of names, body size, no icons, no panel, no list (ADR 0034 19.6)
        if (unclear != null) {
            Heading(words["energy.patterns.unclear.title"])
            Text(unclear, style = ET.text, color = c.ink, modifier = Modifier.fillMaxWidth().testTag(PatternsTags.UNCLEAR))
            if (how == EnergyShown.HowUnder.UNCLEAR) HowLine()
        }
        if (progress.isNotEmpty()) {
            Heading(words["energy.patterns.progress.title"])
            // one ruled list like "Na je momenten" (B11 design review S3): rows are not targets, so 48 pt with 8 pt of padding, a hairline between them
            Column(Modifier.fillMaxWidth()) {
            progress.forEachIndexed { index, pr ->
                val names = EnergyChart.itemNames(lang, pr.item)
                val n = pr.sampleSize.coerceIn(0, PROGRESS_CAP)
                if (index > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(c.hair))
                // the visible row is hidden from VoiceOver; one sentence speaks it ("Nog niet genoeg dagen voor bezoek: 2 van 5.")
                Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = Gc.spacing.s8).testTag(PatternsTags.PROGRESS).semantics(mergeDescendants = true) { contentDescription = words.fill("energy.patterns.progress", "item" to names.inline, "n" to n.toString()) }) {
                    Row(Modifier.fillMaxWidth().clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s12)) {
                        Text(names.label, style = ET.text, color = c.ink, modifier = Modifier.weight(1f))
                        Row(horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s4)) {
                            (1..PROGRESS_CAP).forEach { k -> Box(Modifier.size(if (Gc.a11y.accessibilitySize) 14.dp else 10.dp).clip(CircleShape).then(if (k <= n) Modifier.background(c.ink) else Modifier.border(1.5.dp, c.edge, CircleShape))) }
                        }
                        Text(words.fill("energy.patterns.progress.row", "n" to n.toString()), style = ET.small, color = c.ink2)
                    }
                }
            }
            }
            if (how == EnergyShown.HowUnder.PROGRESS) HowLine()
        }
    }
}

/**
 * "Je horloge en wat jij invulde" (ADR 0034 section 21.8): which lines stand here is decided by `MeasuredShown.view`; this only draws them. Nothing can be tapped.
 * A card is one stop for a screen reader; the count row and the squares are silent and one sentence says the number.
 */
@Composable
private fun ColumnScope.MeasuredPart(v: MeasuredShown.View) {
    val c = Gc.colors
    // the gaps do not grow with the text: at the large sizes the page's 12 dp is no more than the line spacing, and two lines would read as one paragraph
    val apart = Modifier.padding(top = if (Gc.a11y.accessibilitySize) Gc.spacing.s8 else 0.dp)
    Heading(v.title, PatternsTags.MEASURED_TITLE)
    v.intro?.let { Text(it, style = ET.text, color = c.ink, modifier = Modifier.fillMaxWidth().testTag(PatternsTags.MEASURED_INTRO)) }
    v.zero?.let { Text(it, style = ET.small, color = c.ink2, modifier = Modifier.fillMaxWidth().testTag(PatternsTags.MEASURED_ZERO)) }
    v.countRow?.let { row ->
        Column(Modifier.fillMaxWidth().then(apart).testTag(PatternsTags.MEASURED_COUNT).spokenOnce(row.spoken), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
            if (Gc.a11y.accessibilitySize) {
                // a column of one word is never drawn: at the largest sizes the count goes under its label
                Text(row.label, style = ET.text, color = c.ink, modifier = Modifier.fillMaxWidth())
                Text(row.count, style = ET.textStrong, color = c.ink, modifier = Modifier.fillMaxWidth())
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s12)) {
                    Text(row.label, style = ET.text, color = c.ink, modifier = Modifier.weight(1f))
                    Text(row.count, style = ET.textStrong, color = c.ink)
                }
            }
            // one row of 30 across the width, whatever the size: the squares share it, they never push the page sideways
            Row(Modifier.fillMaxWidth().testTag(PatternsTags.MEASURED_SQUARES), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                (1..MEASURED_SQUARES).forEach { k ->
                    Box(Modifier.weight(1f).height(14.dp).clip(RoundedCornerShape(2.dp)).then(if (k <= row.filled) Modifier.background(c.ink).testTag(PatternsTags.MEASURED_FILLED) else Modifier.border(1.5.dp, c.edge, RoundedCornerShape(2.dp))))
                }
            }
        }
    }
    v.cards.forEach { card ->
        Column(
            Modifier.fillMaxWidth().clip(Gc.shapes.panel).background(c.surface).padding(Gc.spacing.panel).testTag(PatternsTags.MEASURED_CARD).spokenOnce(card.spoken),
            verticalArrangement = Arrangement.spacedBy(Gc.spacing.s4),
        ) {
            Text(card.label, style = ET.textStrong, color = c.ink)
            Text(card.sentence, style = ET.text, color = c.ink)
            Text(card.count, style = ET.small, color = c.ink2)
        }
    }
    // "that can take months" is about the names, so it stands right under them; the medicine line is a thing of its own and stands apart
    if (v.none != null || v.noneLong != null) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s4)) {
            v.none?.let { Text(it, style = ET.text, color = c.ink, modifier = Modifier.fillMaxWidth().testTag(PatternsTags.MEASURED_NONE)) }
            v.noneLong?.let { Text(it, style = ET.small, color = c.ink2, modifier = Modifier.fillMaxWidth().testTag(PatternsTags.MEASURED_NONE_LONG)) }
        }
    }
    v.excluded?.let { Text(it, style = ET.small, color = c.ink2, modifier = Modifier.fillMaxWidth().then(apart).testTag(PatternsTags.MEASURED_EXCLUDED)) }
    v.wait?.let { Text(it, style = ET.small, color = c.ink2, modifier = Modifier.fillMaxWidth().testTag(PatternsTags.MEASURED_WAIT)) }
    v.usual?.let { Text(it, style = ET.small, color = c.ink2, modifier = Modifier.fillMaxWidth().then(apart).testTag(PatternsTags.MEASURED_USUAL)) }
}

@Composable
private fun HowLine() {
    Text(LocalLang.current.energy["energy.patterns.how"], style = ET.small, color = Gc.colors.ink2, modifier = Modifier.testTag(PatternsTags.HOW))
}


@Composable
private fun Heading(text: String, tag: String? = null) {
    Text(text, style = ET.head, color = Gc.colors.ink, modifier = Modifier.padding(top = Gc.spacing.s8).then(if (tag != null) Modifier.testTag(tag) else Modifier).semantics { heading() })
}
