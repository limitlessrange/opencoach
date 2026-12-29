package dev.opencoach.mobile.ui.screens.gallery

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.ui.Page
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.GcButtonRow
import dev.opencoach.mobile.ui.components.GcDayPager
import dev.opencoach.mobile.ui.components.GcFilterChips
import dev.opencoach.mobile.ui.components.GcLede
import dev.opencoach.mobile.ui.components.GcListItem
import dev.opencoach.mobile.ui.components.GcListSection
import dev.opencoach.mobile.ui.components.GcSearchField
import dev.opencoach.mobile.ui.components.GcSectionHeader
import dev.opencoach.mobile.ui.components.GcSegmented
import dev.opencoach.mobile.ui.components.GcStepper
import dev.opencoach.mobile.ui.components.GcTextField
import dev.opencoach.mobile.ui.components.GcToggleRow
import dev.opencoach.mobile.ui.components.ListStyle
import dev.opencoach.mobile.ui.components.PromptCard
import dev.opencoach.mobile.ui.components.Readout
import dev.opencoach.mobile.ui.components.ResultLine
import dev.opencoach.mobile.ui.components.Secret
import dev.opencoach.mobile.ui.components.SegmentStyle
import dev.opencoach.mobile.ui.components.SetApartAction
import dev.opencoach.mobile.ui.components.ToggleKind
import dev.opencoach.mobile.ui.icons.GcIcons
import dev.opencoach.mobile.ui.screens.food.OutlineIconButton
import dev.opencoach.mobile.ui.theme.Gc
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Every shared component of the redesign (R19) on one page, in the states a screen needs: the JVM snapshot `ComponentGallerySnapshotTest`
 * renders it in light, dark and AX5 on iPhone and iPad widths, and `ComponentSemanticsTest` checks it. The texts are sample strings for
 * this page only (no product words live here; real screens read their words from `shared/i18n`).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ComponentGallery() {
    Page(maxWidth = 760.dp) {
        Group("Buttons")
        GcButton("Eten toevoegen", {}, kind = ActionKind.Primary, fill = true)
        // A group of buttons flows onto more lines at a large text size (a Row would squeeze the last one to nothing).
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            GcButton("Gegeten", {}, kind = ActionKind.Secondary)
            GcButton("Bespreek", {}, chevron = true)
            GcButton("Opslaan", {}, kind = ActionKind.Primary, enabled = false)
        }
        GcButton("Bezig met opslaan", {}, kind = ActionKind.Primary, busy = true)
        GcButtonRow(
            primary = { m -> GcButton("Pas het plan aan", {}, m, kind = ActionKind.Secondary) },
            secondary = { m -> GcButton("Hou het plan", {}, m) },
        )
        GcButtonRow(
            primary = { m -> GcButton("Neem dit plan", {}, m, kind = ActionKind.Primary) },
            secondary = { m -> GcButton("Gooi weg", {}, m) },
            primaryTrailing = true,
        )

        Group("Lede, result and prompt")
        GcLede("Nog 820 kcal voor vandaag.", " Eiwit loopt achter.")
        ResultLine("Opgeslagen.")
        ResultLine("Dit is niet opgeslagen.", action = "Opnieuw", onAction = {})
        PromptCard("Je Garmin-sleutel ontbreekt", "Zonder sleutel haalt de app geen gegevens op.", "Instellen", {}, secondary = "Later", onSecondary = {})

        Group("Readouts")
        // One per row at an accessibility size (14f): beside each other "Gewicht" broke inside the word.
        if (Gc.a11y.accessibilitySize) Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Readout("Eten", "820", "kcal", "nog te eten", {}, Modifier.fillMaxWidth())
            Readout("Gewicht", "84,2", "kg", "-0,4 kg per week", {}, Modifier.fillMaxWidth())
        } else Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Readout("Eten", "820", "kcal", "nog te eten", {}, Modifier.weight(1f))
            Readout("Gewicht", "84,2", "kg", "-0,4 kg per week", {}, Modifier.weight(1f))
        }

        Group("Lists")
        GcListSection(header = "Koppelingen", footer = "Gegevens blijven op je eigen server.") {
            GcListItem("Garmin-sleutel", value = "ingesteld", onClick = {})
            GcListItem("Agenda's", supporting = "Telefoon en ICS", value = "2 agenda's", onClick = {})
            GcListItem("Laatst opgehaald", value = "22 nov, 22:11", valueNumeric = true)
            GcListItem("Gepland: Linzensoep", supporting = "1 portie, 420 kcal", trailing = { GcButton("Gegeten", {}, kind = ActionKind.Secondary) })
        }
        GcListSection(style = ListStyle.Plain, header = "Ontbijt", aside = "422 kcal") {
            GcListItem("Havermout", supporting = "Huismerk", value = "225 kcal", valueNumeric = true, onClick = {})
            GcListItem("Ook in Garmin Connect", value = "2", disclosure = false, onClick = {})
            GcListItem("Geopend", disclosure = true, onClick = {})
        }
        GcSectionHeader("Alle cijfers", aside = "Methode", onAside = {})

        Group("Segmented")
        var mood by remember { mutableStateOf<Int?>(2) }
        GcSegmented(listOf("Leeg", "Moe", "Oké", "Fris", "Top"), mood, { mood = it }, question = "Hoe voel je je?", style = SegmentStyle.Answer, height = 56.dp)
        var lang by remember { mutableStateOf(0) }
        GcSegmented(listOf("Nederlands", "English"), lang, { lang = it }, a11yLabel = "Taal")
        var method by remember { mutableStateOf(1) }
        GcSegmented(
            listOf("Gepland", "Zoeken", "Beschrijven", "Snel"), method, { method = it }, a11yLabel = "Toevoegen", compact = true,
            trailing = { OutlineIconButton(GcIcons.Scan, "Scan") {} },
        )

        Group("Choices")
        var chips by remember { mutableStateOf(setOf(1)) }
        GcFilterChips(listOf("Kracht", "Hardlopen", "Basketbal", "Yoga"), chips, { chips = if (it in chips) chips - it else chips + it }, "Soort training")
        var on by remember { mutableStateOf(true) }
        GcToggleRow("Coach", on, { on = it }, supporting = "De coach mag meedenken met je week.")
        var partial by remember { mutableStateOf(false) }
        GcToggleRow("Niet alles ingevuld", partial, { partial = it }, supporting = "Dan telt deze dag niet mee bij het leren.", kind = ToggleKind.Checkbox)
        var minutes by remember { mutableStateOf(60) }
        GcStepper("Minuten", minutes.toString(), { minutes = (minutes - 5).coerceAtLeast(10) }, if (minutes >= 120) null else ({ minutes += 5 }))
        GcDayPager("vandaag · di 1 dec", {}, null, "Vorige dag", "Volgende dag")

        Group("Fields")
        val name = remember { MutableStateFlow("Havermout") }
        GcTextField("Naam", name, { name.value = it }, placeholder = "Wat at je?")
        val kcal = remember { MutableStateFlow("") }
        GcTextField("Energie", kcal, { kcal.value = it }, suffix = "kcal", keyboard = KeyboardType.Number, help = "Per portie.")
        val bad = remember { MutableStateFlow("abc") }
        GcTextField("Gewicht", bad, { bad.value = it }, suffix = "kg", error = "Vul een getal in.")
        val pass = remember { MutableStateFlow("") }
        GcTextField("Wachtwoord", pass, { pass.value = it }, secret = Secret.Password, ime = ImeAction.Done)
        val text = remember { MutableStateFlow("Havermout met een banaan en een lepel pindakaas") }
        GcTextField("Beschrijf wat je at", text, { text.value = it }, lines = 3..6, maxLength = 500, counterFrom = 10)
        val query = remember { MutableStateFlow("") }
        GcSearchField(
            query, { query.value = it }, {}, "Zoek een product",
            trailing = { OutlineIconButton(GcIcons.Scan, "Scan") {} },
        )

        Group("Set apart")
        SetApartAction("Sleutel verwijderen", "Je gegevens blijven staan, maar de app haalt niets meer op.", {})
    }
}

@Composable
private fun Group(title: String) {
    Text(title, style = Gc.type.takeaway, color = Gc.colors.ink, modifier = Modifier.fillMaxWidth().padding(top = Gc.spacing.s20))
}
