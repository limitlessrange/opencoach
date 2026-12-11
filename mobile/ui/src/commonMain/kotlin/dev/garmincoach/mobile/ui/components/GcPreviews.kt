package dev.garmincoach.mobile.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.ui.theme.Gc
import dev.garmincoach.mobile.ui.theme.GcTheme
import dev.garmincoach.mobile.ui.theme.PlatformA11y
import kotlinx.coroutines.flow.MutableStateFlow

// Design-time previews of the shared components (redesign R21), in the three looks that matter: light, dark and AX5 (the largest
// Dynamic Type). Each preview is one component in its states. The annotation is the stable `ui-tooling-preview` of Compose
// Multiplatform 1.12 (same version as Compose, not alpha): it is read by the IDE only and has no effect at run time. The same
// components are also rendered by `ComponentGallerySnapshotTest`, which is how they are reviewed without an IDE.

/** [content] once in light, once in dark, once at AX5, each on its own `bg`. */
@Composable
internal fun Looks(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(Triple(false, null, "light"), Triple(true, null, "dark"), Triple(false, PlatformA11y.Ax5, "AX5")).forEach { (dark, a11y, _) ->
            GcTheme(darkOverride = dark, a11yOverride = a11y) {
                Box(Modifier.fillMaxWidth().background(Gc.colors.bg).padding(16.dp)) { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { content() } }
            }
        }
    }
}

@Preview(name = "GcButton", widthDp = 393)
@Composable
internal fun GcButtonPreview() = Looks {
    GcButton("Eten toevoegen", {}, kind = ActionKind.Primary, fill = true)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GcButton("Gegeten", {}, kind = ActionKind.Secondary)
        GcButton("Bespreek", {}, chevron = true)
    }
    GcButton("Bezig", {}, kind = ActionKind.Primary, busy = true)
}

@Preview(name = "GcButtonRow and SetApartAction", widthDp = 393)
@Composable
internal fun GcButtonRowPreview() = Looks {
    GcButtonRow(primary = { m -> GcButton("Neem dit plan", {}, m, kind = ActionKind.Primary) }, secondary = { m -> GcButton("Gooi weg", {}, m) }, primaryTrailing = true)
    SetApartAction("Sleutel verwijderen", "Je gegevens blijven staan.", {})
}

@Preview(name = "GcSegmented", widthDp = 393)
@Composable
internal fun GcSegmentedPreview() = Looks {
    GcSegmented(listOf("Leeg", "Moe", "Oké", "Fris", "Top"), 2, {}, question = "Hoe voel je je?", style = SegmentStyle.Answer, height = 56.dp)
    GcSegmented(listOf("Nederlands", "English"), 0, {}, a11yLabel = "Taal")
}

@Preview(name = "GcListItem and GcListSection", widthDp = 393)
@Composable
internal fun GcListPreview() = Looks {
    GcListSection(header = "Koppelingen", footer = "Gegevens blijven op je eigen server.") {
        GcListItem("Garmin-sleutel", value = "ingesteld", onClick = {})
        GcListItem("Havermout", supporting = "Huismerk", value = "225 kcal", valueNumeric = true, onClick = {})
        GcListItem("Ook in Garmin Connect", disclosure = false, onClick = {})
    }
}

@Preview(name = "GcTextField and GcSearchField", widthDp = 393)
@Composable
internal fun GcFieldsPreview() = Looks {
    GcTextField("Naam", MutableStateFlow("Havermout"), {}, placeholder = "Wat at je?")
    GcTextField("Gewicht", MutableStateFlow("abc"), {}, suffix = "kg", error = "Vul een getal in.")
    GcSearchField(MutableStateFlow(""), {}, {}, "Zoek een product")
}

@Preview(name = "GcToggleRow", widthDp = 393)
@Composable
internal fun GcToggleRowPreview() = Looks {
    GcToggleRow("Coach", true, {}, supporting = "De coach mag meedenken met je week.")
    GcToggleRow("Niet alles ingevuld", false, {}, supporting = "Dan telt deze dag niet mee.", kind = ToggleKind.Checkbox)
}

@Preview(name = "GcFilterChips", widthDp = 393)
@Composable
internal fun GcFilterChipsPreview() = Looks { GcFilterChips(listOf("Kracht", "Hardlopen", "Basketbal", "Yoga"), setOf(1), {}, "Soort training") }

@Preview(name = "GcStepper and GcDayPager", widthDp = 393)
@Composable
internal fun GcStepperPreview() = Looks {
    GcStepper("Minuten", "120", {}, null)
    GcDayPager("vandaag · di 1 dec", {}, null, "Vorige dag", "Volgende dag")
}

@Preview(name = "GcLede and ResultLine", widthDp = 393)
@Composable
internal fun GcLedePreview() = Looks {
    GcLede("Nog 820 kcal voor vandaag.", " Eiwit loopt achter.")
    ResultLine("Dit is niet opgeslagen.", action = "Opnieuw", onAction = {})
}

@Preview(name = "Readout and PromptCard", widthDp = 393)
@Composable
internal fun ReadoutPreview() = Looks {
    Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        Readout("Eten", "820", "kcal", "nog te eten", {}, Modifier.weight(1f))
        Readout("Gewicht", "84,2", "kg", "-0,4 kg per week", {}, Modifier.weight(1f))
    }
    PromptCard("Je Garmin-sleutel ontbreekt", "Zonder sleutel haalt de app geen gegevens op.", "Instellen", {}, secondary = "Later", onSecondary = {})
}
