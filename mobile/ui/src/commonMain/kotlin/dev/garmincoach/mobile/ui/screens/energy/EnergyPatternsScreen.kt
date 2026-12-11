package dev.garmincoach.mobile.ui.screens.energy

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Text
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
import dev.garmincoach.mobile.api.CardStrength
import dev.garmincoach.mobile.api.EnergyItem
import dev.garmincoach.mobile.api.EnergyMetric
import dev.garmincoach.mobile.api.EnergyPatterns
import dev.garmincoach.mobile.api.ItemKind
import dev.garmincoach.mobile.api.PatternsState
import dev.garmincoach.mobile.api.Valence
import dev.garmincoach.mobile.i18n.batteries
import dev.garmincoach.mobile.i18n.energy
import dev.garmincoach.mobile.text.BatteryShown
import dev.garmincoach.mobile.state.DayStatus
import dev.garmincoach.mobile.state.EnergyPatternsStore
import dev.garmincoach.mobile.state.EnergyStore
import dev.garmincoach.mobile.text.EnergyChart
import dev.garmincoach.mobile.text.EnergyShown
import dev.garmincoach.mobile.text.PROGRESS_CAP
import dev.garmincoach.mobile.ui.LocalLang
import dev.garmincoach.mobile.ui.Page
import dev.garmincoach.mobile.ui.components.ActionKind
import dev.garmincoach.mobile.ui.components.GcButton
import dev.garmincoach.mobile.ui.components.SkeletonPanels
import dev.garmincoach.mobile.ui.theme.ET
import dev.garmincoach.mobile.ui.theme.Gc

internal object PatternsTags {
    const val ROOT = "energy-patterns"
    const val NOTE = "energy-patterns-note"
    const val CARD = "energy-patterns-card"
    const val EFFECT = "energy-patterns-effect"
    const val PROGRESS = "energy-patterns-progress"
    const val RETRY = "energy-patterns-retry"
    const val CONSENT = "energy-patterns-consent"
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
        if (p.loggingDays > 0) Text(words.fill("energy.patterns.since", "n" to p.loggingDays.toString()), style = ET.small, color = c.ink2)
        Heading(words["energy.patterns.cards.title"])
        if (cards.isEmpty()) Text(lang.batteries["battery.patterns.empty"], style = ET.text, color = c.ink)
        cards.forEach { card ->
            val n = EnergyChart.itemNames(lang, card.item)
            val glyph = EnergyChart.itemIcon(card.item)
            val sentence = BatteryShown.patternSentence(lang, card.headline.metric, card.headline.valence, n.inline) ?: return@forEach
            val count = words.fill("energy.patterns.count", "with" to card.withDays.toString(), "without" to card.withoutDays.toString())
            Column(
                Modifier.fillMaxWidth().clip(Gc.shapes.panel).background(c.surface).padding(Gc.spacing.panel).testTag(PatternsTags.CARD).semantics(mergeDescendants = true) { contentDescription = "${n.label}. $sentence $count" },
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
            Text(words["energy.patterns.how"], style = ET.small, color = c.ink2)
        }
    }
}


@Composable
private fun Heading(text: String) {
    Text(text, style = ET.head, color = Gc.colors.ink, modifier = Modifier.padding(top = Gc.spacing.s8).semantics { heading() })
}
