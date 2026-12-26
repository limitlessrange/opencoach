package dev.opencoach.mobile.ui.snapshot

import dev.opencoach.mobile.state.AuthState
import java.io.File
import java.util.TimeZone
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Bundle H of docs/design/v5/p1-app-rulings.md (large text and accessibility): the shots the rulings name. Run with
 * `./gradlew :mobile-ui:snapshots --tests '*P1HSnapshotTest*'`; PNGs in ui/build/snapshots/p1h/<ticket>/. A snapshot proves only that a state
 * renders: every decision of these rulings is a pure function or a UI test with its own revert check.
 */
class P1HSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private fun check(files: List<File>) = assertTrue(files.all { it.length() > 10_000 }, files.map { "${it.parentFile.name}/${it.name}=${it.length()}" }.toString())

    private var zone: TimeZone? = null
    @BeforeTest fun pinZone() { zone = TimeZone.getDefault(); TimeZone.setDefault(TimeZone.getTimeZone("Europe/Amsterdam")) }
    @AfterTest fun restore() { zone?.let { TimeZone.setDefault(it) } }

    // ---- #90: the in-page domain switcher (under the native shell's seam, the page draws the segmented alone above its first card) ----

    @Test fun `90 Herstel with the switcher in the page at 375 393 and 320`() = check(
        Snapshots.underShellSwitcher {
            Snapshots.render(
                "p1h/90-herstel", "today", listOf(Variant("375", 375, 3400), Variant("393", 393, 3400), Variant("320", 320, 3600)),
                detail = "herstel", onScreenTag = "domain.herstel.hrv",
            )
        },
    )

    @Test fun `90 Herstel with the switcher in the page at AX5 and in English at 375`() = check(
        Snapshots.underShellSwitcher {
            Snapshots.render("p1h/90-herstel-ax5", "today", listOf(Variant("ax5-393", 393, 5600, ax5 = true)), detail = "herstel", onScreenTag = "domain.herstel.hrv") +
                Snapshots.render("p1h/90-herstel-en", "today", listOf(Variant("en-375", 375, 3400)), detail = "herstel", lang = "en", onScreenTag = "domain.herstel.hrv")
        },
    )

    // ---- #89: a Coach stepper at AX5 stacks its label over its controls ----

    @Test fun `89 the Coach profile form with its steppers at AX5`() = check(
        Snapshots.render(
            "p1h/89-coach-stepper", "settings", listOf(Variant("ax5-375", 375, 7000, ax5 = true)), detail = "coach-edit",
            routes = mapOf("/api/coach/profile" to read("plan-profile")), auth = AuthState.Ready,
        ),
    )

    // ---- #82: a head is never smaller than the text under it ----

    @Test fun `82 Herstel at AX3 and AX5`() = check(
        Snapshots.render(
            "p1h/82-herstel", "today", listOf(Variant("ax3-393", 393, 3400, ax3 = true), Variant("ax5-393", 393, 5200, ax5 = true)),
            detail = "herstel", onScreenTag = "domain.herstel.hrv",
        ),
    )

    @Test fun `82 Vandaag at AX5 on iPhone and iPad`() = check(
        Snapshots.render("p1h/82-vandaag", "today", listOf(Variant("ax5-393", 393, 4200, ax5 = true), Variant("ax5-ipad-834", 834, 3000, ax5 = true))),
    )

    @Test fun `82 the Energie day at AX1 and AX5`() {
        val energyOff = "\"energy\" : {\n    \"on\" : false,\n    \"why\" : null,\n    \"consent\" : \"NONE\"\n  }"
        val energyOn = "\"energy\" : {\n    \"on\" : true,\n    \"why\" : null,\n    \"consent\" : \"CURRENT\"\n  }"
        val allOn = read("adr33-functions-all-on")
        val functionsEnergyOn = allOn.replace(energyOff, energyOn).also { assertNotEquals(allOn, it, "the fixture has the Energie part switched on") }
        val display = """{"largeText":false,"startScreen":"ENERGY","storedStartScreen":"ENERGY"}"""
        check(
            Snapshots.render(
                "p1h/82-energie", "energy", listOf(Variant("ax1-393", 393, 3600, large = true), Variant("ax5-393", 393, 6000, ax5 = true)),
                auth = AuthState.Ready, today = "2026-12-07", minute = 12 * 60,
                routes = mapOf(
                    "/api/functions" to functionsEnergyOn, "/api/display" to display, "/api/energy/day" to read("adr34-energy-day-ok-mixed"),
                    "/api/energy/categories" to read("adr34-energy-categories"),
                ),
            ),
        )
    }
}
