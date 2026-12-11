package dev.garmincoach.mobile.ui.snapshot

import dev.garmincoach.mobile.state.AuthState
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0022 F23 / design D77 (backlog B7), the app's shot list: Settings > Coach with the direction control per direction (Afvallen, Houden,
 * Aankomen, not chosen, a reached goal), Dagdoel's ledger per direction (LOSE, capped LOSE, GAIN capped and uncapped, HOLD, not chosen, goal
 * reached), Eten with the 7-day line (under, over, even), Gewicht's door and the setup checklist's GOAL step. At the default size and at AX5,
 * light and dark. Synthetic fixtures only (`food-gain*.json`, `food-hold.json`, `food-unset.json`, `food-week-*.json`, `plan-profile-*.json`).
 * Run with `./gradlew :mobile-ui:snapshots --tests '*DirectionSnapshot*'`; PNGs in ui/build/snapshots/direction/<state>/.
 */
class DirectionSnapshotTest {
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
        val files = Snapshots.render("direction/$name", tab, vs, detail = detail, routes = routes, lang = lang, auth = auth)
        assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }

    private fun food(name: String) = mapOf("/api/food" to fx(name))

    private fun profile(name: String) = mapOf("/api/coach/profile" to fx(name))

    @Test
    fun `Settings Coach form with the direction control per direction`() {
        shoot("form-lose", "settings", "coach-edit:pace", profile("plan-profile"), fold, auth = AuthState.Ready)
        shoot("form-hold", "settings", "coach-edit:pace", profile("plan-profile-hold"), fold, auth = AuthState.Ready)
        shoot("form-gain", "settings", "coach-edit:pace", profile("plan-profile-gain"), fold, auth = AuthState.Ready)
        shoot("form-unset", "settings", "coach-edit:pace", profile("plan-profile-unset"), fold, auth = AuthState.Ready)
        // GAIN with a goal weight below the weight (84,2 in the fixture): the reached side, so `profile.goalReached` shows.
        shoot("form-gain-reached", "settings", "coach-edit:pace", profile("plan-profile-gain-reached"), fold, auth = AuthState.Ready)
        shoot("form-gain-en", "settings", "coach-edit:pace", profile("plan-profile-gain"), fold.take(1), lang = "en", auth = AuthState.Ready)
    }

    @Test
    fun `Settings Coach read page names the direction`() {
        shoot("read-gain", "settings", "coach", profile("plan-profile-gain"), sizes(1700, 6200), auth = AuthState.Ready)
        shoot("read-unset", "settings", "coach", profile("plan-profile-unset"), sizes(1700, 6200).take(2), auth = AuthState.Ready)
    }

    @Test
    fun `Dagdoel ledger per direction`() {
        shoot("target-lose", "today", "food-target", food("food-day"), page.take(2))
        shoot("target-lose-capped", "today", "food-target", food("food-lose-capped"), page)
        shoot("target-gain-capped", "today", "food-target", food("food-gain"), page)
        shoot("target-gain", "today", "food-target", food("food-gain-uncapped"), page.take(2))
        shoot("target-hold", "today", "food-target", food("food-hold"), page.take(2))
        shoot("target-unset", "today", "food-target", food("food-unset"), page)
        shoot("target-reached", "today", "food-target", food("food-gain-reached"), page.take(2))
        shoot("target-gain-en", "today", "food-target", food("food-gain"), page.take(1), lang = "en")
    }

    @Test
    fun `Eten with the 7-day line`() {
        shoot("week-under", "food", null, food("food-week-under"), page)
        shoot("week-over", "food", null, food("food-week-over"), page.take(2))
        shoot("week-even", "food", null, food("food-week-even"), page.take(2))
        shoot("week-under-en", "food", null, food("food-week-under"), page.take(1), lang = "en")
    }

    @Test
    fun `Gewicht with the one door and the setup checklist with the goal step`() {
        shoot("weight", "weight", null, profile("plan-profile-gain"), fold.take(2))
        val setup = """{"steps":[{"id":"GARMIN_KEY","done":true},{"id":"GOAL","done":false},{"id":"COACH_MODEL","done":false}],"show":true}"""
        shoot("setup-goal", "settings", "setup", mapOf("/api/setup" to setup), fold, auth = AuthState.Ready)
    }
}
