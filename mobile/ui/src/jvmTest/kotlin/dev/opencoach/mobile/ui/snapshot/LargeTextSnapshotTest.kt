package dev.opencoach.mobile.ui.snapshot

import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.ui.screens.energy.EnergyStart
import java.io.File
import java.util.TimeZone
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The pages of #283, #322 and #171 at the four text sizes that decide them: the usual one, the largest ordinary one (xxxLarge), and the largest
 * of all on a phone of 393 and of 320 points. Synthetic fixtures only.
 * Run with `./gradlew :mobile-ui:snapshots --tests '*LargeTextSnapshotTest'`; PNGs in ui/build/snapshots/large-text/<page>/.
 */
class LargeTextSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String): String = File(fixtures, "$name.json").readText()

    private fun sizes(usual: Int, largest: Int) = listOf(
        Variant("393", 393, usual),
        Variant("393-xxxl", 393, usual * 3 / 2, xxxl = true),
        Variant("393-ax5", 393, largest, ax5 = true),
        Variant("320-ax5", 320, largest, ax5 = true),
    )

    private fun shoot(name: String, tab: String, vs: List<Variant>, detail: String? = null, status: String = "adr-t4-morning-healing", routes: Map<String, String> = emptyMap(), auth: AuthState? = null, today: String = "2026-12-01") {
        val files = Snapshots.render("large-text/$name", tab, vs, status = status, detail = detail, routes = routes, auth = auth, today = today)
        assertTrue(files.all { it.length() > 10_000 }, files.map { "${it.name}=${it.length()}" }.toString())
    }

    @Test fun `Vandaag`() = shoot("today", "today", sizes(2600, 12000))
    @Test fun `Herstel`() = shoot("herstel", "today", sizes(2200, 9000), detail = "herstel")
    @Test fun `Slaap`() = shoot("slaap", "today", sizes(1800, 7000), detail = "slaap")
    @Test fun `Presteren`() = shoot("presteren", "today", sizes(2200, 9000), detail = "presteren")
    @Test fun `Week`() = shoot("week", "week", sizes(2600, 14000), auth = AuthState.Ready)
    @Test fun `Verloop`() = shoot("verloop", "days", sizes(2600, 14000))
    @Test fun `Instellingen`() = shoot("settings", "settings", sizes(2200, 8000), auth = AuthState.Ready)
    @Test fun `the Coach form`() = shoot("coach-edit", "settings", sizes(2400, 14000), detail = "coach-edit", routes = mapOf("/api/coach/profile" to fx("plan-profile")), auth = AuthState.Ready)
    @Test fun `Training invoeren`() = shoot(
        "training", "manual-workout", sizes(1300, 5000) + Variant("320", 320, 1300) + Variant("320-xxxl", 320, 2000, xxxl = true), detail = "new",
        routes = mapOf("/api/functions" to fx("adr33-functions-none"), "/api/workouts/manual" to fx("adr33-manual-workouts-list")), status = "adr33-status-checkin-none",
    )
    @Test fun `the server does not answer`() = shoot("unreachable", "today", sizes(852, 2600), auth = AuthState.Unreachable())

    @Test
    fun `Energie`() {
        val zone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Amsterdam"))
        EnergyStart.sheet = null
        EnergyStart.flow = null
        try {
            val on = fx("adr33-functions-all-on").replace("\"energy\" : {\n    \"on\" : false,\n    \"why\" : null,\n    \"consent\" : \"NONE\"\n  }", "\"energy\" : {\n    \"on\" : true,\n    \"why\" : null,\n    \"consent\" : \"CURRENT\"\n  }")
            shoot(
                "energy", "energy", sizes(1700, 7000), auth = AuthState.Ready, today = "2026-12-07",
                routes = mapOf(
                    "/api/functions" to on, "/api/display" to """{"largeText":false,"startScreen":"ENERGY","storedStartScreen":"ENERGY"}""",
                    "/api/energy/day" to fx("adr34-energy-day-ok-mixed"), "/api/energy/categories" to fx("adr34-energy-categories"),
                ),
            )
        } finally {
            TimeZone.setDefault(zone)
        }
    }
}
