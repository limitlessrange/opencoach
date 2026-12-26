package dev.opencoach.mobile.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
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
        val options: @Composable (Modifier) -> Unit = { m ->
            AppearanceText.accents.forEachIndexed { i, accent ->
                // Each swatch is the theme's hue (V5-3 §2.5): the dark accent, the light label (the light accent is ink).
                val swatch = Gc.colors.accentsFor(accent.theme()).let { if (Gc.colors.isDark) it.accent else it.onAccent }
                val on = i == chosen
                Row(
                    m.heightIn(min = Gc.spacing.target).clip(Gc.shapes.control)
                        .border(if (on) 1.5.dp else 1.dp, if (on) Gc.colors.accentText else Gc.colors.hair, Gc.shapes.control)
                        // The chosen one has an accent edge: the ring is in the label's colour, clear of it.
                        .gcFocusRing(shape = Gc.shapes.control, ring = Gc.colors.ink)
                        .selectable(selected = on, role = Role.RadioButton, onClick = { Haptics.selection(); store.setAccent(accent) })
                        .testTag(AppearanceTags.accent(accent.name.lowercase()))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.size(24.dp).clip(CircleShape).background(swatch).border(1.dp, Gc.colors.edge, CircleShape))
                    Text(AppearanceText.accentLabel(accent, lang), style = if (on) ET.smallStrong else ET.small, color = Gc.colors.ink)
                }
            }
        }
        if (Gc.a11y.accessibilitySize) {
            Column(Modifier.fillMaxWidth().selectableGroup().testTag(AppearanceTags.ACCENT), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) { options(Modifier.fillMaxWidth()) }
        } else {
            Row(Modifier.fillMaxWidth().selectableGroup().testTag(AppearanceTags.ACCENT), horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
                options(Modifier.weight(1f))
            }
        }
        BreakText(words["display.accent.sub"], style = ET.small, color = Gc.colors.ink2)
    }
}
