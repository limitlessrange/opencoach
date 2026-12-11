package dev.garmincoach.mobile.ui.snapshot

import dev.garmincoach.mobile.state.AuthState
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0022 F22 / design D76 (backlog B5), the app's shot list: Vandaag's Eten readout with the carb line (on, nothing logged, over the
 * target), Eten's day line, Dagdoel in every carb state (capped long day, on, no weight, no room, the offer door), Week with the long ride
 * expanded (its fuel block) and Settings > Coach (the read row and the form's switch). At the default size and at AX5, light and dark.
 * Synthetic fixtures only (`food-carbs-*.json`, `plan-week-long.json`, `plan-profile-carb.json`). Run with
 * `./gradlew :mobile-ui:snapshots --tests '*CarbSnapshot*'`; PNGs in ui/build/snapshots/carbs/<state>/.
 */
class CarbSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String): String = File(fixtures, "$name.json").readText()

    private fun sizes(height: Int, axHeight: Int) = listOf(
        Variant("iphone-light", 393, height),
        Variant("iphone-dark", 393, height, dark = true),
        Variant("iphone-ax5-light", 393, axHeight, ax5 = true),
        Variant("iphone-ax5-dark", 393, axHeight, dark = true, ax5 = true),
    )
    private val fold = sizes(852, 2600)
    private val page = sizes(1500, 4800)

    private fun shoot(name: String, tab: String, detail: String?, routes: Map<String, String>, vs: List<Variant>, lang: String = "nl", auth: AuthState? = null) {
        val files = Snapshots.render("carbs/$name", tab, vs, detail = detail, routes = routes, lang = lang, auth = auth)
        assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }

    private fun food(name: String) = mapOf("/api/food" to fx(name))

    @Test
    fun `Vandaag Eten readout with the carb line`() {
        shoot("today-on", "today", null, food("food-carbs-on"), fold)
        shoot("today-empty", "today", null, food("food-carbs-empty"), fold)
        shoot("today-over", "today", null, food("food-carbs-over"), fold)
        shoot("today-off", "today", null, food("food-day"), fold.take(2))
        shoot("today-on-en", "today", null, food("food-carbs-on"), fold.take(1), lang = "en")
    }

    @Test
    fun `Eten day line with the carb target`() {
        shoot("day-on", "food", null, food("food-carbs-on"), page)
        shoot("day-empty", "food", null, food("food-carbs-empty"), page.take(2))
        shoot("day-long", "food", null, food("food-carbs-long"), page.take(2))
    }

    @Test
    fun `Dagdoel in every carb state`() {
        shoot("target-long", "today", "food-target", food("food-carbs-long"), page)
        shoot("target-on", "today", "food-target", food("food-carbs-on"), page.take(2))
        shoot("target-noweight", "today", "food-target", food("food-carbs-noweight"), page.take(2))
        shoot("target-noroom", "today", "food-target", food("food-carbs-noroom"), page.take(2))
        shoot("target-offer", "today", "food-target", food("food-carbs-offer"), page)
        shoot("target-long-en", "today", "food-target", food("food-carbs-long"), page.take(1), lang = "en")
    }

    @Test
    fun `Week with the long ride expanded`() {
        shoot("week-long", "week", null, mapOf("/api/week" to fx("plan-week-long")), sizes(1700, 6200))
        shoot("week-long-en", "week", null, mapOf("/api/week" to fx("plan-week-long")), sizes(1700, 6200).take(1), lang = "en")
    }

    @Test
    fun `Settings Coach with the carb row and the form switch`() {
        shoot("settings-read-on", "settings", "coach", mapOf("/api/coach/profile" to fx("plan-profile-carb")), sizes(1700, 6200), auth = AuthState.Ready)
        shoot("settings-form-off", "settings", "coach-edit", mapOf("/api/coach/profile" to fx("plan-profile")), sizes(1500, 6200), auth = AuthState.Ready)
        shoot("settings-form-on", "settings", "coach-edit", mapOf("/api/coach/profile" to fx("plan-profile-carb")), sizes(1500, 6200).take(2), auth = AuthState.Ready)
        // From the Dagdoel offer door: the form opens scrolled to the switch.
        shoot("settings-form-focus", "settings", "coach-edit:carb", mapOf("/api/coach/profile" to fx("plan-profile")), fold.take(2), auth = AuthState.Ready)
    }
}
