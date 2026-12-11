package dev.garmincoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.api.MealSlot
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.ui.screens.food.AddHooks
import dev.garmincoach.mobile.ui.screens.food.FoodDayScreen
import dev.garmincoach.mobile.ui.screens.food.FoodNav
import dev.garmincoach.mobile.ui.screens.food.fixedMealMakeTag
import dev.garmincoach.mobile.ui.screens.settings.CoachSettingsPage
import dev.garmincoach.mobile.ui.screens.settings.FixedMealPage
import dev.garmincoach.mobile.ui.screens.settings.FixedMealTags
import dev.garmincoach.mobile.ui.screens.today.TodayScreen
import dev.garmincoach.mobile.ui.snapshot.Snapshots
import dev.garmincoach.mobile.ui.theme.GcTheme
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * ADR 0022 F15 in the app: the Settings > Coach group "Vaste maaltijden" and its editor, "Maak dit je vaste ..." under an Eten slot,
 * and a fixed meal as one tap on Eten and Vandaag. Synthetic fixtures (`fixed-meals-*.json`, the F15 shapes). Part of `jvmTest`.
 */
@OptIn(ExperimentalTestApi::class)
class FixedMealsUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val profile = read("fixed-meals-profile")
    private val day = read("fixed-meals-food-day")
    private val breakfastId = "6f1c2d3e-0000-4000-8000-000000000001"
    private val lunchId = "6f1c2d3e-0000-4000-8000-000000000002"

    private class Shell {
        val pushed = mutableListOf<Pair<String, String>>()
        val nav = NativeNav({ key, arg -> pushed += key to arg }, {})
    }

    @Composable
    private fun Host(native: Shell?, routes: Map<String, String>, writes: MutableList<String>, content: @Composable (AppHost) -> Unit) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, writes = writes))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 })
        }
        GcTheme(regular = false, darkOverride = false) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides native?.nav) { content(host) }
        }
    }

    private fun SemanticsNodeInteractionsProvider.has(text: String) = onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun putBody(writes: MutableList<String>): kotlinx.serialization.json.JsonObject =
        Json.parseToJsonElement(synchronized(writes) { writes.last { it.startsWith("PUT /api/coach/profile ") } }.substringAfter("PUT /api/coach/profile ")).jsonObject

    @Test
    fun `Settings Coach lists the fixed meals as rows and the empty line without any`() = runDesktopComposeUiTest(393, 1800) {
        val shell = Shell()
        val writes = mutableListOf<String>()
        setContent { Host(shell, mapOf("/api/coach/profile" to profile), writes) { h -> CoachSettingsPage(h.stores.coach, h.stores.plan, { _, _ -> }, onBack = {}) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(FixedMealTags.ROW_PREFIX + breakfastId).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag(FixedMealTags.ROW_PREFIX + breakfastId).performScrollTo()
        assertTrue(has("Vaste maaltijden"), "the group title")
        assertTrue(has("Havermout met melk") && has("elke dag"), "the breakfast line: name and every day")
        assertTrue(has("Volkoren brood met kaas") && has("ma, wo, vr"), "the lunch line: name and its days")
        assertTrue(onAllNodesWithTag(FixedMealTags.EMPTY).fetchSemanticsNodes().isEmpty(), "no empty line while there are meals")
    }

    @Test
    fun `Settings Coach says the empty line when there is no fixed meal`() = runDesktopComposeUiTest(393, 1800) {
        val writes = mutableListOf<String>()
        setContent { Host(Shell(), mapOf("/api/coach/profile" to read("plan-profile")), writes) { h -> CoachSettingsPage(h.stores.coach, h.stores.plan, { _, _ -> }, onBack = {}) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(FixedMealTags.EMPTY).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(has("Eet je iets elke dag hetzelfde?"), "fixedMeal.empty")
    }

    @Test
    fun `tapping a fixed meal row opens its editor page with the meal id`() = runDesktopComposeUiTest(393, 1800) {
        val opened = mutableListOf<Pair<String, String>>()
        setContent { Host(Shell(), mapOf("/api/coach/profile" to profile), mutableListOf()) { h -> CoachSettingsPage(h.stores.coach, h.stores.plan, { p, a -> opened += p to a }, onBack = {}) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(FixedMealTags.ROW_PREFIX + lunchId).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag(FixedMealTags.ROW_PREFIX + lunchId).performScrollTo().performClick()
        assertEquals(listOf("fixed-meal" to lunchId), opened)
    }

    @Test
    fun `the editor saves the new name through the profile put and keeps everything else`() = runDesktopComposeUiTest(393, 1400) {
        val writes = mutableListOf<String>()
        var left = 0
        setContent { Host(null, mapOf("/api/coach/profile" to profile, "PUT /api/coach/profile" to profile), writes) { h ->
            androidx.compose.runtime.LaunchedEffect(h) { h.stores.coach.profile.reload() }
            FixedMealPage(h.stores.coach, lunchId, onBack = { left++ })
        } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(FixedMealTags.NAME).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(androidx.compose.ui.test.hasSetTextAction()).onFirst().performTextReplacement("Brood met hagelslag")
        onAllNodes(hasText("Opslaan") and hasClickAction()).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { left > 0 }
        val body = putBody(writes)
        val meals = body.getValue("fixedMeals").jsonArray.map { it.jsonObject }
        assertEquals(listOf(breakfastId, lunchId), meals.map { it.getValue("id").jsonPrimitive.content })
        assertEquals("Brood met hagelslag", meals[1].getValue("name").jsonPrimitive.content)
        assertEquals(2, meals[1].getValue("items").jsonArray.size, "the items are kept")
        assertEquals("Fitter worden en 4 kilo kwijt", body.getValue("goalText").jsonPrimitive.content, "the rest of the profile is kept")
    }

    @Test
    fun `the editor removes the meal after the question`() = runDesktopComposeUiTest(393, 1400) {
        val writes = mutableListOf<String>()
        var left = 0
        setContent { Host(null, mapOf("/api/coach/profile" to profile, "PUT /api/coach/profile" to profile), writes) { h ->
            androidx.compose.runtime.LaunchedEffect(h) { h.stores.coach.profile.reload() }
            FixedMealPage(h.stores.coach, breakfastId, onBack = { left++ })
        } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(FixedMealTags.REMOVE).fetchSemanticsNodes().isNotEmpty() }
        val verb = hasText("Vaste maaltijd verwijderen") and hasClickAction()
        onAllNodes(verb).onFirst().performScrollTo().performClick()
        // The Compose chrome draws the question with the verb a second time.
        waitUntil(timeoutMillis = 5_000) { onAllNodes(verb).fetchSemanticsNodes().size >= 2 }
        assertTrue(synchronized(writes) { writes.none { it.startsWith("PUT") } }, "nothing is removed before the answer")
        // The question is drawn above the page's own verb: it is the first of the two.
        onAllNodes(verb).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { synchronized(writes) { writes.any { it.startsWith("PUT /api/coach/profile") } } }
        assertEquals(listOf(lunchId), putBody(writes).getValue("fixedMeals").jsonArray.map { it.jsonObject.getValue("id").jsonPrimitive.content })
        assertEquals(1, left)
    }

    @Test
    fun `under a slot with entries Maak dit je vaste tussendoor puts the profile and says it is made`() = runDesktopComposeUiTest(393, 1800) {
        val writes = mutableListOf<String>()
        setContent { Host(Shell(), mapOf("/api/food" to day, "/api/coach/profile" to profile, "PUT /api/coach/profile" to profile), writes) { h ->
            FoodDayScreen(h.stores.food, h.stores.foodAdd, FoodNav({}, {}, {}, {}, AddHooks({}, {})), null, coach = h.stores.coach)
        } }
        val make = fixedMealMakeTag(MealSlot.SNACK)
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(make).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(has("Maak dit je vaste tussendoor"), "fixedMeal.makeFromSlot with the lower-cased slot")
        assertTrue(onAllNodesWithTag(fixedMealMakeTag(MealSlot.BREAKFAST)).fetchSemanticsNodes().isEmpty(), "hidden under a slot holding a fixed meal entry")
        onNodeWithTag(make).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { has("Tussendoor staat nu als vaste maaltijd in je plan.") }
        val body = putBody(writes)
        val meals = body.getValue("fixedMeals").jsonArray.map { it.jsonObject }
        assertEquals(listOf("BREAKFAST", "LUNCH", "SNACK"), meals.map { it.getValue("slot").jsonPrimitive.content })
        assertEquals("Griekse yoghurt 10%", meals.last().getValue("name").jsonPrimitive.content)
        assertEquals(7, meals.last().getValue("weekdays").jsonArray.size)
        assertTrue(meals.none { "since" in it || "madeFrom" in it }, "the read-only fields are never sent")
        assertEquals("Fitter worden en 4 kilo kwijt", body.getValue("goalText").jsonPrimitive.content)
    }

    @Test
    fun `the editor says which meal it replaces on the days it shares before saving`() = runDesktopComposeUiTest(393, 1400) {
        val withSoup = Json.parseToJsonElement(profile).jsonObject.let { p ->
            val soup = Json.parseToJsonElement("""{"id":"soup","slot":"LUNCH","name":"Soep","weekdays":["TUESDAY","THURSDAY"],"items":[{"name":"Soep","amount":1,"unit":"serving","kcal":200}]}""")
            kotlinx.serialization.json.JsonObject(p + ("fixedMeals" to kotlinx.serialization.json.JsonArray(p.getValue("fixedMeals").jsonArray + soup))).toString()
        }
        setContent { Host(null, mapOf("/api/coach/profile" to withSoup), mutableListOf()) { h ->
            androidx.compose.runtime.LaunchedEffect(h) { h.stores.coach.profile.reload() }
            FixedMealPage(h.stores.coach, lunchId, onBack = {})
        } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(FixedMealTags.NAME).fetchSemanticsNodes().isNotEmpty() }
        assertFalse(has("vervangt dit"), "no shared day yet")
        onNodeWithTag(dev.garmincoach.mobile.ui.components.dayToggleTag(2)).performScrollTo().performClick()
        waitUntil(timeoutMillis = 5_000) { has("Op di vervangt dit Soep.") }
    }

    /** N8 (D81 §5, D80 R-3): Dagen is the weigh-day grid: seven equal cells, 4 + 3 on a phone, a tap toggles that day for the PUT. */
    @Test
    fun `the Dagen picker is the weigh-day grid and a tap toggles that day`() = runDesktopComposeUiTest(393, 1400) {
        val writes = mutableListOf<String>()
        var left = 0
        setContent { Host(null, mapOf("/api/coach/profile" to profile, "PUT /api/coach/profile" to profile), writes) { h ->
            androidx.compose.runtime.LaunchedEffect(h) { h.stores.coach.profile.reload() }
            FixedMealPage(h.stores.coach, lunchId, onBack = { left++ })
        } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(FixedMealTags.DAYS).fetchSemanticsNodes().isNotEmpty() }
        val cells = (1..7).map { onNodeWithTag(dev.garmincoach.mobile.ui.components.dayToggleTag(it)).fetchSemanticsNode() }
        assertEquals(listOf("maandag", "dinsdag", "woensdag", "donderdag", "vrijdag", "zaterdag", "zondag"), cells.map { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription)?.single() })
        val widths = cells.map { it.boundsInRoot.width }
        assertTrue(widths.all { kotlin.math.abs(it - widths[0]) <= 1.5f }, "equal cells (to a pixel of rounding): $widths")
        val tops = cells.map { it.boundsInRoot.top }
        assertTrue(tops.take(4).all { it == tops[0] } && tops.drop(4).all { it == tops[4] } && tops[4] > tops[0], "four then three: $tops")
        val before = cells.map { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ToggleableState) }
        val sunday = if (before[6] == androidx.compose.ui.state.ToggleableState.On) "SUNDAY" else null
        onNodeWithTag(dev.garmincoach.mobile.ui.components.dayToggleTag(7)).performScrollTo().performClick()
        onAllNodes(hasText("Opslaan") and hasClickAction()).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { left > 0 }
        val days = putBody(writes).getValue("fixedMeals").jsonArray.map { it.jsonObject }.first { it.getValue("id").jsonPrimitive.content == lunchId }
            .getValue("weekdays").jsonArray.map { it.jsonPrimitive.content }
        if (sunday != null) assertFalse("SUNDAY" in days, "Sunday was on and is off: $days") else assertTrue("SUNDAY" in days, "Sunday was off and is on: $days")
    }

    @Test
    fun `Eten shows a fixed meal like a planned one and its logged entry says vaste maaltijd`() = runDesktopComposeUiTest(393, 1800) {
        val writes = mutableListOf<String>()
        setContent { Host(Shell(), mapOf("/api/food" to day, "/api/coach/profile" to profile, "POST /api/food/entries" to """{"id":40,"slot":"LUNCH","source":"PLANNED","name":"x","amount":1,"unit":"serving","kcal":315,"fixedMealId":"$lunchId"}"""), writes) { h ->
            FoodDayScreen(h.stores.food, h.stores.foodAdd, FoodNav({}, {}, {}, {}, AddHooks({}, {})), null, coach = h.stores.coach)
        } }
        val eat = hasContentDescription("Gegeten: Volkoren brood met kaas") and hasClickAction()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(eat).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(has("vaste maaltijd"), "the logged breakfast entry says vaste maaltijd")
        onAllNodes(eat).onFirst().performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { synchronized(writes) { writes.any { it.startsWith("POST /api/food/entries") } } }
        val body = Json.parseToJsonElement(synchronized(writes) { writes.first { it.startsWith("POST /api/food/entries") } }.substringAfter("POST /api/food/entries ")).jsonObject
        assertEquals(lunchId, body.getValue("fixedMealId").jsonPrimitive.content)
        assertEquals("PLANNED", body.getValue("source").jsonPrimitive.content)
    }

    @Test
    fun `Vandaag offers a fixed meal of the current slot with one tap`() = runDesktopComposeUiTest(393, 1400) {
        val writes = mutableListOf<String>()
        setContent { Host(Shell(), mapOf("/api/food" to day, "/api/coach/profile" to profile, "POST /api/food/entries" to """{"id":40,"slot":"LUNCH","source":"PLANNED","name":"x","amount":1,"unit":"serving","kcal":315,"fixedMealId":"$lunchId"}"""), writes) { h ->
            val s = h.stores
            TodayScreen(s.today, h.settings.jargon, {}, { }, regular = false, strength = s.strength, body = s.body, plan = s.plan, food = s.food, foodAdd = s.foodAdd, garmin = s.garmin, coach = s.coach)
        } }
        val eat = hasContentDescription("Gegeten: Volkoren brood met kaas") and hasClickAction()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(eat).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(eat).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { has("Volkoren brood met kaas toegevoegd bij lunch.") }
        val body = Json.parseToJsonElement(synchronized(writes) { writes.first { it.startsWith("POST /api/food/entries") } }.substringAfter("POST /api/food/entries ")).jsonObject
        assertEquals(lunchId, body.getValue("fixedMealId").jsonPrimitive.content)
    }

    // ---- ADR 0022 F34.6: the gap editor (fixtures fixed-meals-profile-gap and adr22-item-macro-estimate) ----

    private val gapId = "6f1c0a52-0000-4000-8000-0000000000a1"
    private val gapProfile = read("fixed-meals-profile-gap")
    private val bananaLink = FixedMealTags.ITEM_LINK_PREFIX + 2

    @Test
    fun `the gap editor shows the marker and the link and a tap fills the item and Opslaan saves it`() = runDesktopComposeUiTest(393, 2200) {
        val writes = mutableListOf<String>()
        val routes = mapOf(
            "/api/coach/profile" to gapProfile, "PUT /api/coach/profile" to gapProfile,
            "POST /api/food/estimate-macros" to read("adr22-item-macro-estimate"),
        )
        var left = 0
        setContent { Host(null, routes, writes) { h ->
            androidx.compose.runtime.LaunchedEffect(h) { h.stores.coach.profile.reload() }
            FixedMealPage(h.stores.coach, gapId, onBack = { left++ })
        } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(bananaLink).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(has("alleen calorieën"), "the marker joins Banaan's line")
        assertTrue(onAllNodesWithTag(FixedMealTags.ITEM_LINK_PREFIX + 0).fetchSemanticsNodes().isEmpty(), "Havermout knows all three: no link")
        onNodeWithTag(bananaLink).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(FixedMealTags.ITEM_ESTIMATED_PREFIX + 2).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(has("De coach vulde aan wat ontbrak"), "the estimated line")
        assertTrue(onAllNodesWithTag(bananaLink).fetchSemanticsNodes().isEmpty(), "the link goes after a fill")
        assertFalse(has("alleen calorieën"), "the marker goes")
        assertTrue(synchronized(writes) { writes.none { it.startsWith("PUT") } }, "nothing is stored before Opslaan")
        onAllNodes(hasText("Opslaan") and hasClickAction()).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { left > 0 }
        val items = putBody(writes).getValue("fixedMeals").jsonArray.single().jsonObject.getValue("items").jsonArray.map { it.jsonObject }
        assertEquals("1.2", items[2].getValue("proteinG").jsonPrimitive.content)
        assertEquals("24.3", items[2].getValue("carbsG").jsonPrimitive.content)
    }

    @Test
    fun `the gap editor says the coach could not estimate and takes the link away`() = runDesktopComposeUiTest(393, 2200) {
        val writes = mutableListOf<String>()
        val routes = mapOf("/api/coach/profile" to gapProfile, "POST /api/food/estimate-macros" to """422 {"code":"MACROS_NOT_ESTIMATED"}""")
        setContent { Host(null, routes, writes) { h ->
            androidx.compose.runtime.LaunchedEffect(h) { h.stores.coach.profile.reload() }
            FixedMealPage(h.stores.coach, gapId, onBack = {})
        } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(bananaLink).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag(bananaLink).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(FixedMealTags.ITEM_PROBLEM_PREFIX + 2).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(has("De coach kon dit niet goed schatten."))
        assertTrue(onAllNodesWithTag(bananaLink).fetchSemanticsNodes().isEmpty())
        assertTrue(has("alleen calorieën"), "the marker stays")
    }
}
