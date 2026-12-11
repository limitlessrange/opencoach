package dev.garmincoach.mobile.ui.screens.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.api.ConnectionState
import dev.garmincoach.mobile.api.FoodDay
import dev.garmincoach.mobile.api.FoodRemaining
import dev.garmincoach.mobile.api.FoodTarget
import dev.garmincoach.mobile.api.FoodTotals
import dev.garmincoach.mobile.api.GoalSource
import dev.garmincoach.mobile.api.IntakeSource
import dev.garmincoach.mobile.api.TargetSource
import dev.garmincoach.mobile.api.WeightPoint
import dev.garmincoach.mobile.api.WeightResponse
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.food
import dev.garmincoach.mobile.i18n.plan
import dev.garmincoach.mobile.state.LoadState
import dev.garmincoach.mobile.state.Loader
import dev.garmincoach.mobile.text.PlanText
import dev.garmincoach.mobile.ui.components.ActionKind
import dev.garmincoach.mobile.ui.components.GcButton
import dev.garmincoach.mobile.ui.components.GcListItem
import dev.garmincoach.mobile.ui.components.GcListSection
import dev.garmincoach.mobile.ui.components.Looks
import dev.garmincoach.mobile.ui.components.PromptCard
import dev.garmincoach.mobile.ui.components.ResultLine
import dev.garmincoach.mobile.ui.screens.plan.WeightRow

// Design-time previews of Vandaag's new parts and the Gewicht page (redesign R21; step C1), light, dark and AX5 each. The whole screens
// need live stores, so they are reviewed through the JVM snapshots (`TodayRedesignSnapshotTest`); these show each prompt-slot state, the
// readouts, the plan block's meal row before and after "Gegeten", and the Gewicht page's parts, on synthetic data in the app's words.

private val nl = Lang.NL

private val sampleDay = FoodDay(
    date = "2026-12-01", target = FoodTarget(2250.0, 144.0, TargetSource.GARMIN), totals = FoodTotals(1430.0, 54.5),
    remaining = FoodRemaining(820.0, 89.5), intakeSource = IntakeSource.GARMINCOACH,
)

private val sampleWeight = WeightResponse(
    latestKg = 84.2, latestDate = "2026-11-28", avg7Kg = 84.5, changePerWeekKg = -0.4, goalKg = 80.0, goalSource = GoalSource.GARMIN,
    points = listOf(87.6, 87.2, 86.9, 86.4, 86.0, 85.5, 85.1, 84.8, 84.2).mapIndexed { i, kg -> WeightPoint("2026-${if (i < 4) "10" else "11"}-${(i % 4 * 7 + 3).toString().padStart(2, '0')}", kg, kg + 0.2) },
)

@Preview(name = "Vandaag · blocked key (missing, expired)", widthDp = 393)
@Composable
internal fun TodayBlockedKeyPreview() = Looks {
    BlockedKeyCard(ConnectionState.NOT_CONNECTED, null, {})
    BlockedKeyCard(ConnectionState.EXPIRED, null, {})
}

@Preview(name = "Vandaag · prompt slot: Sunday draft and Aan de slag", widthDp = 393)
@Composable
internal fun TodayPromptCardsPreview() = Looks {
    PromptCard(nl.plan["today.draftDoor"], PlanText.w(nl, "draft.banner", "range" to "7 – 13 dec"), nl.plan["week.title"], {})
    PromptCard(
        nl.plan["setup.title"], nl.plan["setup.lede"], nl.plan["setup.open"], {}, secondary = nl.plan["setup.dismiss"], onSecondary = {},
        progress = PlanText.w(nl, "setup.progress", "done" to "3", "total" to "5"),
    )
}

@Preview(name = "Vandaag · Eten | Gewicht", widthDp = 393)
@Composable
internal fun TodayReadoutsPreview() = Looks {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        FoodReadout(LoadState.Data(sampleDay), {}, Modifier.weight(1f), charts = true)
        WeightReadout(LoadState.Data(sampleWeight), {}, Modifier.weight(1f), charts = true)
    }
    // A section that could not be read, and the loading band.
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        FoodReadout(LoadState.Error(dev.garmincoach.mobile.api.ApiException(dev.garmincoach.mobile.api.ApiException.Kind.NETWORK)), {}, Modifier.weight(1f), charts = true)
        WeightReadout(LoadState.Loading, {}, Modifier.weight(1f), charts = true)
    }
}

@Preview(name = "Vandaag · planned meal, before and after Gegeten", widthDp = 393)
@Composable
internal fun TodayMealPreview() = Looks {
    GcListSection(header = nl.plan["today.planned"], aside = nl.plan["week.title"], onAside = {}) {
        GcListItem("Lunch · Pompoensoep", supporting = "1 portie · 205 kcal", trailing = { GcButton(nl.food["food.planned.eat"], {}, kind = ActionKind.Secondary) })
    }
    GcListSection(header = nl.plan["today.planned"], aside = nl.plan["week.title"], onAside = {}) {
        ResultLine("Pompoensoep toegevoegd bij lunch.", action = nl.food["food.edit.title"], onAction = {})
    }
}

@Preview(name = "Gewicht · weight row, goal and pace", widthDp = 393)
@Composable
internal fun WeightPagePreview() = Looks {
    val scope = rememberCoroutineScope()
    val loader = remember { Loader(scope) { sampleWeight }.also { it.set(sampleWeight) } }
    WeightRow(loader, card = false, wide = true)
    GcListSection {
        GcListItem(nl.plan["profile.weightGoal"], value = "80,0 kg vóór 1 mei", onClick = {})
        GcListItem(nl.food["profile.pace"], value = "Afvallen, 0,5 kg per week", onClick = {})
    }
    GcListSection { GcListItem(nl.food["food.targetRow"], supporting = nl.food["food.targetRow.GARMIN"], onClick = {}) }
}
