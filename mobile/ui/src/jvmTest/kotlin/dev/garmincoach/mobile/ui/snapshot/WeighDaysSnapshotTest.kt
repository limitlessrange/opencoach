package dev.garmincoach.mobile.ui.snapshot

import dev.garmincoach.mobile.state.AuthState
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0022 F25 / design D80 in the app: Week with three weigh days (planned and missed in the past, done today, planned in the future; the
 * phone has the missed past day under "Eerder deze week", the iPad ledger shows every day), the bare view, the picker in the profile form
 * (default size and AX5), and Meldingen's T2 page with and without a plan. Light, dark, AX5 and iPad. Synthetic fixtures only
 * (`plan-week-weigh.json`, `plan-profile-weigh.json`, `notify-settings-plan.json`).
 * Run with `./gradlew :mobile-ui:snapshots --tests '*WeighDaysSnapshot*'`; PNGs in ui/build/snapshots/weigh/<state>/.
 */
class WeighDaysSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String): String = File(fixtures, "$name.json").readText()

    private val weekPhone = listOf(
        Variant("iphone-long-light", 393, 2600),
        Variant("iphone-long-dark", 393, 2600, dark = true),
        Variant("iphone-long-ax5", 393, 11000, ax5 = true),
    )
    private val weekPad = listOf(Variant("ipad-long-light", 1180, 1500), Variant("ipad-long-dark", 1180, 1500, dark = true))
    private val fold = listOf(Variant("iphone-light", 393, 852), Variant("iphone-dark", 393, 852, dark = true), Variant("iphone-ax5", 393, 3200, ax5 = true))

    private fun shoot(name: String, tab: String, detail: String?, routes: Map<String, String>, vs: List<Variant>, lang: String = "nl", auth: AuthState? = null) {
        val files = Snapshots.render("weigh/$name", tab, vs, detail = detail, routes = routes, lang = lang, auth = auth)
        assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }

    private val week = mapOf("/api/week" to fx("plan-week-weigh"), "/api/coach/profile" to fx("plan-profile-weigh"))

    @Test fun `Week with three weigh days on the phone`() = shoot("week", "week", null, week, weekPhone)
    @Test fun `Week with three weigh days on the iPad`() = shoot("week-ipad", "week", null, week, weekPad)
    @Test fun `Week with three weigh days in English`() = shoot("week-en", "week", null, week, weekPhone.take(1), lang = "en")

    private val bare = """{"week":"2026-W49","from":"2026-11-30","to":"2026-12-06","view":"NONE","accepted":null,"draft":null,
        "days":[{"date":"2026-11-30"},{"date":"2026-12-01","weighIn":"DONE"},{"date":"2026-12-02"},{"date":"2026-12-03","weighIn":"PLANNED"},{"date":"2026-12-04"},{"date":"2026-12-05"},{"date":"2026-12-06"}],
        "proposals":[],"acceptedToday":[],"coach":{"available":true,"enabled":true,"providerName":"Google Gemini"}}""".trimIndent()
    private val noCalendar = """{"secretsReady":true,"calendar":{"feeds":[]},"mealie":{"configured":false,"baseUrl":null,"status":"NONE","errorCode":null,"recipeCount":0,"lastFetchedAt":null},"coach":{"provider":"x","providerName":"x","available":true,"enabled":true}}"""

    @Test fun `Week without a plan and without a calendar draws only the weigh days`() =
        shoot("week-bare", "week", null, mapOf("/api/week" to bare, "/api/integrations" to noCalendar), weekPhone.take(2) + Variant("iphone-long-ax5", 393, 5200, ax5 = true))

    @Test fun `the picker in the profile form`() =
        shoot("picker", "settings", "coach-edit:weighDays", mapOf("/api/coach/profile" to fx("plan-profile-weigh")), fold, auth = AuthState.Ready)

    @Test fun `the picker in the profile form on the iPad`() =
        shoot("picker-ipad", "settings", "coach-edit:weighDays", mapOf("/api/coach/profile" to fx("plan-profile-weigh")), listOf(Variant("ipad-light", 1180, 820)), auth = AuthState.Ready)

    @Test fun `the picker in the profile form without days`() =
        shoot("picker-empty", "settings", "coach-edit:weighDays", mapOf("/api/coach/profile" to fx("plan-profile")), fold.take(1), auth = AuthState.Ready)

    @Test fun `Settings Coach reads Weegdagen after the pace`() =
        shoot("coach-read", "settings", "coach", mapOf("/api/coach/profile" to fx("plan-profile-weigh")), listOf(Variant("iphone-long-light", 393, 1700)), auth = AuthState.Ready)

    private val plan = mapOf("/api/notifications/settings" to fx("notify-settings-plan"))

    @Test fun `Meldingen T2 page with weigh days`() = shoot("t2-plan", "settings", "notifications-weigh", plan, fold, auth = AuthState.Ready)
    @Test fun `Meldingen T2 page with weigh days and T2 off`() =
        shoot("t2-plan-off", "settings", "notifications-weigh", mapOf("/api/notifications/settings" to fx("notify-settings-plan").replace("\"weighCadence\": \"WEEKLY\"", "\"weighCadence\": \"OFF\"")), fold.take(1), auth = AuthState.Ready)
    @Test fun `Meldingen T2 page without weigh days`() = shoot("t2-nodays", "settings", "notifications-weigh", emptyMap(), fold, auth = AuthState.Ready)
    @Test fun `Meldingen T2 page in English with weigh days`() = shoot("t2-plan-en", "settings", "notifications-weigh", plan, fold.take(1), lang = "en", auth = AuthState.Ready)
    @Test fun `Meldingen page with the T2 row of a plan`() =
        shoot("t2-row", "settings", "notifications", plan, listOf(Variant("iphone-long-light", 393, 3000)), auth = AuthState.Ready)
}
