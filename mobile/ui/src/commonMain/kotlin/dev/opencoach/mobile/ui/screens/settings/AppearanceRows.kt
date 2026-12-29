package dev.opencoach.mobile.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import dev.opencoach.mobile.api.AccentChoice
import dev.opencoach.mobile.ui.components.KnobShape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.DisplayView
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.appearance
import dev.opencoach.mobile.state.DisplayStore
import dev.opencoach.mobile.text.AppearanceText
import dev.opencoach.mobile.ui.components.BreakText
import dev.opencoach.mobile.ui.components.GcSegmented
import dev.opencoach.mobile.ui.components.gcFocusRing
import dev.opencoach.mobile.ui.platform.Haptics
import dev.opencoach.mobile.ui.theme.ET
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.accentsFor
import dev.opencoach.mobile.ui.theme.theme

/** Test tags of the two colour rows of Weergave. */
object AppearanceTags {
    const val MODE = "display-mode"
    const val ACCENT = "display-accent"
    fun accent(name: String) = "display-accent-$name"
}

/**
 * #176.1: "Kleur" in the web's form, one `surface2` track with the three choices in it: each dot above its name, the chosen one the
 * `surface` knob with the `accent-text` ring. When the three do not fit beside each other they stand one under the other, the dot
 * left of the name, inside the same track.
 */
@Composable
private fun AccentTrack(lang: Lang, chosen: Int?, onChoose: (AccentChoice) -> Unit) {
    val c = Gc.colors
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val names = AppearanceText.accents.map { AppearanceText.accentLabel(it, lang) }
    val style = ET.smallStrong
    // The widest name at the chosen weight, or the dot, and the choice's side padding.
    val need = remember(names, style, density) {
        names.maxOf { n -> with(density) { measurer.measure(n, style.copy(fontWeight = FontWeight(640)), softWrap = false).size.width.toDp() } }.let { maxOf(it, SWATCH) } + 16.dp
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked = need * names.size + CHOICE_GAP * (names.size - 1) + TRACK_PAD * 2 > maxWidth
        val track = Modifier.fillMaxWidth().clip(Gc.shapes.control).background(c.surface2).border(1.dp, c.hair, Gc.shapes.control).padding(TRACK_PAD)
            .selectableGroup().testTag(AppearanceTags.ACCENT)
        val choice: @Composable (Int, Modifier) -> Unit = { i, m ->
            val accent = AppearanceText.accents[i]
            // Each swatch is the theme's hue (V5-3 §2.5): the dark accent, the light label (the light accent is ink).
            val hue = c.accentsFor(accent.theme()).let { if (c.isDark) it.accent else it.onAccent }
            val on = i == chosen
            val part = m.heightIn(min = 64.dp)
                .gcFocusRing(shape = KnobShape, ring = if (on) c.ink else c.ink2)
                .clip(KnobShape)
                .then(if (on) Modifier.background(c.surface).border(1.5.dp, c.accentText, KnobShape) else Modifier)
                .selectable(selected = on, role = Role.RadioButton, onClick = { Haptics.selection(); onChoose(accent) })
                .testTag(AppearanceTags.accent(accent.name.lowercase()))
                .padding(horizontal = 8.dp, vertical = 12.dp)
            val dot: @Composable () -> Unit = { Box(Modifier.size(SWATCH).clip(CircleShape).background(hue).border(1.5.dp, c.ink, CircleShape)) }
            val name: @Composable () -> Unit = { Text(names[i], style = style.copy(fontWeight = FontWeight(if (on) 640 else 500)), color = if (on) c.ink else c.ink2) }
            if (stacked) Row(part, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { dot(); name() }
            else Column(part, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) { dot(); name() }
        }
        if (stacked) Column(track, verticalArrangement = Arrangement.spacedBy(CHOICE_GAP)) { names.indices.forEach { choice(it, Modifier.fillMaxWidth()) } }
        else Row(track, horizontalArrangement = Arrangement.spacedBy(CHOICE_GAP)) { names.indices.forEach { choice(it, Modifier.weight(1f)) } }
    }
}

private val SWATCH = 28.dp
private val CHOICE_GAP = 8.dp
private val TRACK_PAD = 3.dp

/**
 * Instellingen › Weergave: "Licht of donker" (Automatisch, Donker, Licht) and "Kleur" (Volt, Flare, Pulse), each with its sub text (ADR 0034
 * section 17, design v5 §3). A tap writes ONLY its own key (`PUT /api/display`), the page and every screen draw it at once, and a failed
 * write puts the previous value back ([DisplayStore]); the page shows the usual `display.failed` line.
 */
@Composable
internal fun AppearanceRows(lang: Lang, store: DisplayStore, view: DisplayView) {
    val words = lang.appearance
    Column(Modifier.padding(horizontal = 16.dp, vertical = Gc.spacing.s16), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
        GcSegmented(
            AppearanceText.modes.map { AppearanceText.modeLabel(it, lang) }, AppearanceText.modeIndex(view),
            { i -> Haptics.selection(); store.setColourMode(AppearanceText.modes[i]) },
            Modifier.testTag(AppearanceTags.MODE), question = words["display.mode"], headingLook = true,
        )
        BreakText(words["display.mode.sub"], style = ET.small, color = Gc.colors.ink2)
    }
    Column(Modifier.padding(horizontal = 16.dp, vertical = Gc.spacing.s16), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
        Text(words["display.accent"], style = ET.smallStrong, color = Gc.colors.ink, modifier = Modifier.semantics { heading() })
        val chosen = AppearanceText.accentIndex(view)
        AccentTrack(lang, chosen) { store.setAccent(it) }
        BreakText(words["display.accent.sub"], style = ET.small, color = Gc.colors.ink2)
    }
}
