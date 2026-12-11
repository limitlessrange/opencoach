package dev.garmincoach.mobile.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.dagboek
import dev.garmincoach.mobile.i18n.food
import dev.garmincoach.mobile.i18n.forms
import dev.garmincoach.mobile.i18n.plan
import dev.garmincoach.mobile.i18n.settingsWords
import dev.garmincoach.mobile.i18n.strength
import dev.garmincoach.mobile.i18n.v4
import dev.garmincoach.mobile.i18n.workoutsScreen
import dev.garmincoach.mobile.ui.components.ActionKind
import dev.garmincoach.mobile.ui.components.GcButton
import dev.garmincoach.mobile.ui.components.GcButtonRow
import dev.garmincoach.mobile.ui.components.GcDayPager
import dev.garmincoach.mobile.ui.components.GcFilterChips
import dev.garmincoach.mobile.ui.components.GcLede
import dev.garmincoach.mobile.ui.components.GcListItem
import dev.garmincoach.mobile.ui.components.GcListSection
import dev.garmincoach.mobile.ui.components.GcSectionHeader
import dev.garmincoach.mobile.ui.components.GcSegmented
import dev.garmincoach.mobile.ui.components.GcToggleRow
import dev.garmincoach.mobile.ui.components.ListStyle
import dev.garmincoach.mobile.ui.components.Looks
import dev.garmincoach.mobile.ui.components.Metric
import dev.garmincoach.mobile.ui.components.MetricMark
import dev.garmincoach.mobile.ui.components.ResultLine
import dev.garmincoach.mobile.ui.components.SetApartAction
import dev.garmincoach.mobile.ui.components.ToggleKind
import dev.garmincoach.mobile.ui.icons.GcIcons
import dev.garmincoach.mobile.ui.screens.food.OutlineIconButton
import dev.garmincoach.mobile.ui.screens.plan.Doors
import dev.garmincoach.mobile.ui.screens.plan.PlanNav

// Design-time previews of the screens redesign step C2 changed (R21), light, dark and AX5 each: Eten, the add sheet's method row, Week,
// Trainingen, Verloop, Dagboek and the Settings pages. The screens themselves need live stores, so these show their key states with the
// same components and the app's own words on synthetic values; the whole pages are reviewed in the JVM snapshots
// (`FoodSnapshotTest`, `PlanSnapshotTest`, `WorkoutsSnapshotTest`, `RedesignShellSnapshotTest`, `SettingsFormsSnapshotTest`).

private val nl = Lang.NL

@Preview(name = "Eten root · pager, lede, Je dagdoel, Eten toevoegen, a result, incomplete", widthDp = 393)
@Composable
internal fun EtenRootPreview() = Looks {
    GcDayPager("di 1 dec", {}, null, nl.food["food.prevDay"], nl.food["food.nextDay"])
    GcLede("Nog 820 kcal", " voor vandaag.")
    GcListSection(style = ListStyle.Plain) { GcListItem(nl.food["food.targetRow"], value = "op basis van wat je verbrandt volgens Garmin", onClick = {}) }
    GcButton(nl.food["food.add"], {}, kind = ActionKind.Primary, fill = true)
    ResultLine("Havermout toegevoegd bij ontbijt.")
    GcToggleRow(nl.food["food.incomplete"], false, {}, supporting = nl.food["food.incompleteNote"], kind = ToggleKind.Checkbox)
}

@Preview(name = "Add sheet · method row with the scan button (every pane)", widthDp = 393)
@Composable
internal fun AddMethodRowPreview() = Looks {
    GcSegmented(
        listOf("PLANNED", "SEARCH", "DESCRIBE", "QUICK").map { nl.food["food.method.$it"] }, 1, {},
        a11yLabel = nl.food["food.add.title"], trailing = { OutlineIconButton(GcIcons.Scan, nl.food["food.scan"]) {} },
    )
}

@Preview(name = "Week · switch, no-calendar line, doors, draft bar", widthDp = 393)
@Composable
internal fun WeekPreview() = Looks {
    GcSegmented(listOf(nl.plan["week.this"], nl.plan["week.next"]), 0, {}, Modifier.widthIn(max = 280.dp), a11yLabel = nl.plan["nav.week"])
    ResultLine(nl.plan["week.noCalendar"], rule = false)
    GcButton(nl.plan["settings.calendar"], {}, chevron = true)
    Doors(null, null, PlanNav({}, {}, {}, {}))
    GcButtonRow(
        primary = { m -> GcButton(nl.plan["draft.accept"], {}, m, kind = ActionKind.Primary) },
        secondary = { m -> GcButton(nl.plan["draft.discard"], {}, m) },
        primaryTrailing = true,
    )
}

@Preview(name = "Trainingen · Kracht row, type filter, a week of workouts, more", widthDp = 393)
@Composable
internal fun WorkoutsPreview() = Looks {
    GcListSection { GcListItem(nl.strength.doorTitle, supporting = "2 voorstellen open", onClick = {}) }
    GcFilterChips(listOf(nl.workoutsScreen.onlyType("basketbal"), nl.workoutsScreen.showAllTypes), setOf(0), {}, nl.workoutsScreen.title)
    GcListSection(header = "Deze week") {
        GcListItem("Basketbal", supporting = "za 21 nov · 0:56", leading = { MetricMark(Metric.LOAD) }, onClick = {})
        GcListItem("Wandelen", supporting = "zo 22 nov · 0:20 · 1,7 km", leading = { MetricMark(Metric.LOAD) }, onClick = {})
    }
    GcButton(nl.workoutsScreen.loadMore, {}, kind = ActionKind.Secondary, fill = true)
}

@Preview(name = "Verloop · section header and the Wat werkt door", widthDp = 393)
@Composable
internal fun VerloopPreview() = Looks {
    GcSectionHeader("Per week", aside = "fitter of voorzichtig")
    GcListSection(style = ListStyle.Plain) { GcListItem(nl.v4.whatWorksDoor, supporting = nl.v4.whatWorksPreview, onClick = {}) }
}

@Preview(name = "Dagboek · scope switch", widthDp = 393)
@Composable
internal fun DagboekScopePreview() = Looks {
    GcSegmented(listOf(nl.dagboek.scopeJournal, nl.dagboek.scopeBody), 0, {}, Modifier.fillMaxWidth(), a11yLabel = nl.dagboek.scopeA11y)
    GcSegmented(listOf(nl.dagboek.scopeJournal, nl.dagboek.scopeBody), 1, {}, Modifier.fillMaxWidth(), a11yLabel = nl.dagboek.scopeA11y)
}

@Preview(name = "Instellingen · root groups, Account, Mealie remove", widthDp = 393)
@Composable
internal fun SettingsPreview() = Looks {
    GcListSection(header = "Account") { GcListItem("demo", supporting = "Ingelogd als", onClick = {}) }
    GcListSection(header = nl.plan["settings.links"]) {
        GcListItem(nl.v4.keyGroup, value = "ingesteld", onClick = {})
        GcListItem(nl.plan["settings.calendar"], value = "2 agenda's", onClick = {})
        GcListItem(nl.plan["settings.mealie"], value = nl.forms["users.garmin.linked"], onClick = {})
    }
    GcSectionHeader(nl.settingsWords.language)
    GcSegmented(listOf(nl.settingsWords.languageNl, nl.settingsWords.languageEn), 0, {}, Modifier.fillMaxWidth(), a11yLabel = nl.settingsWords.language)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { GcButton(nl.v4.fetchNow, {}) }
    SetApartAction(nl.plan["settings.mealieRemove"], nl.plan["settings.mealieRemoveNote"], {})
}
