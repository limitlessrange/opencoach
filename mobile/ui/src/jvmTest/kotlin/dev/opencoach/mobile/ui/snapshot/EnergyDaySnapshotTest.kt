package dev.opencoach.mobile.ui.snapshot

import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.ui.screens.energy.BatteryTags
import dev.opencoach.mobile.ui.screens.energy.EnergyStart
import java.io.File
import java.util.TimeZone
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * ADR 0034 E11b in the app: the Energie tab (OK day, stale, no Garmin, learning, no data yet, consent missing, Gisteren), the log grid, the
 * moment sheet with its effect, the outlook detail and the patterns page. iPhone and iPad, normal and large text, light and dark. The JVM renders
 * the Compose chrome with the ADR 0034 contract fixtures (synthetic data only); the zone is pinned so the local times do not move with the machine.
 * Run with `./gradlew :mobile-ui:snapshots --tests '*EnergyDaySnapshot*'`; PNGs in ui/build/snapshots/energy-day/<state>/.
 */
class EnergyDaySnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()

    private val energyOff = "\"energy\" : {\n    \"on\" : false,\n    \"why\" : null,\n    \"consent\" : \"NONE\"\n  }"
    private val energyOn = "\"energy\" : {\n    \"on\" : true,\n    \"why\" : null,\n    \"consent\" : \"CURRENT\"\n  }"
    private val allOn = read("adr33-functions-all-on")
    private val functionsEnergyOn = allOn.replace(energyOff, energyOn).also { assertNotEquals(allOn, it, "the fixture has the Energie part switched on") }
    // the start screen is the tab the shot opens on: with TODAY here the first /api/display answer could pick Today over the Energie tab (the flake of the flow shots)
    private val display = """{"largeText":false,"startScreen":"ENERGY","storedStartScreen":"ENERGY"}"""
    private val categories = read("adr34-energy-categories")

    private val full = listOf(
        Variant("iphone-light", 393, 1700),
        Variant("iphone-dark", 393, 1700, dark = true),
        Variant("iphone-large-light", 393, 3600, large = true),
        Variant("iphone-large-dark", 393, 3600, dark = true, large = true),
        Variant("ipad-light", 1180, 1000),
        Variant("ipad-large-dark", 1180, 1500, dark = true, large = true),
    )
    private val few = listOf(Variant("iphone-light", 393, 1300), Variant("iphone-large-dark", 393, 3000, dark = true, large = true))
    private val sheet = listOf(Variant("iphone-light", 393, 852), Variant("iphone-large-dark", 393, 852, dark = true, large = true), Variant("ipad-light", 1180, 820))

    // AX5 (the largest system size), design review E11b S10: ok-mixed, the grid and the moment sheet
    private val ax5Long = full + Variant("iphone-ax5", 393, 6000, ax5 = true)
    private val ax5Sheet = sheet + Variant("iphone-ax5", 393, 852, ax5 = true) + Variant("320-ax5", 320, 852, ax5 = true)

    private var zone: TimeZone? = null
    @BeforeTest fun pinZone() { zone = TimeZone.getDefault(); TimeZone.setDefault(TimeZone.getTimeZone("Europe/Amsterdam")) }
    @AfterTest fun restore() { zone?.let { TimeZone.setDefault(it) }; EnergyStart.sheet = null; EnergyStart.explain = false; EnergyStart.flow = null; EnergyStart.flowSaved = false; EnergyStart.flowFailed = null; EnergyStart.flowBusy = null }

    private fun check(files: List<File>) = assertTrue(files.all { it.length() > 10_000 }, files.map { "${it.parentFile.name}/${it.name}=${it.length()}" }.toString())

    private fun day(state: String, fixture: String, v: List<Variant> = full, extra: Map<String, String> = emptyMap(), start: String? = null, detail: String? = null, lang: String = "nl", minute: Int = 12 * 60, flow: Int? = null, tag: String? = null, prepare: ((dev.opencoach.mobile.ui.AppHost) -> Unit)? = null) {
        EnergyStart.sheet = start
        EnergyStart.flow = flow
        check(
            Snapshots.render(
                "energy-day/$state", "energy", v, auth = AuthState.Ready, today = "2026-12-07", lang = lang, detail = detail, minute = minute,
                routes = mapOf("/api/functions" to functionsEnergyOn, "/api/display" to display, "/api/energy/day" to read(fixture), "/api/energy/categories" to categories) + extra, prepare = prepare,
                // a flow shot is only taken with the flow on screen: never the tab behind it (design re-review S7)
                onScreenTag = if (flow != null) BatteryTags.FLOW else tag,
            ),
        )
    }

    @Test fun `the OK day`() = day("ok", "adr34-energy-day-ok-fine")

    @Test fun `the OK day with moments and the outlook line`() = day("ok-mixed", "adr34-energy-day-ok-mixed", ax5Long)

    // #340 (ADR 0034 section 22): the sentence under the number, "within an hour", a waiting outlook without its row, the sheet without its like-today line, "Wat is dit?" open
    @Test fun `the OK day with the look-ahead sentence`() = day("ahead", "adr34-energy-day-ahead", ax5Long)

    @Test fun `the OK day with the look-ahead sentence within the hour`() = day("ahead-soon", "adr34-energy-day-ahead-soon", few)

    @Test fun `the OK day with the look-ahead sentence and a waiting outlook`() = day("ahead-waiting", "adr34-energy-day-ahead-waiting", few)

    @Test fun `the outlook detail while the look-ahead sentence is there`() =
        day("ahead-outlook", "adr34-energy-day-ahead", listOf(Variant("iphone-light", 393, 852)), start = "outlook", tag = dev.opencoach.mobile.ui.screens.energy.DayTags.OUTLOOK)

    @Test fun `the open explanation with the look-ahead line`() {
        EnergyStart.explain = true
        day("ahead-explain", "adr34-energy-day-ahead", listOf(Variant("iphone-light", 393, 1700)), tag = dev.opencoach.mobile.ui.screens.energy.DayTags.EXPLAIN_AHEAD)
    }

    // 17:00 on the device clock (pinned, not the real one): the unanswered check sits under the number.
    @Test fun `the OK day after 16 00 with the check under the number`() = day("ok-evening", "adr34-energy-day-ok-fine", few, minute = 17 * 60)

    @Test fun `the stale day`() = day("stale", "adr34-energy-day-stale", full)

    @Test fun `the day without Garmin`() = day("no-garmin", "adr34-energy-day-no-garmin")

    @Test fun `the day while the usual band is learning`() = day("learning", "adr34-energy-day-learning", few)

    @Test fun `the day before the first data`() = day("no-data-yet", "adr34-energy-day-no-data-yet", few)

    @Test fun `the day while the consent is missing`() = day("consent-missing", "adr34-energy-day-consent-missing", few)

    @Test fun `Gisteren`() = day("yesterday", "adr34-energy-day-yesterday", few, detail = "yesterday:2026-12-06")

    // ---- ADR 0035 (BT5): the card "Lichaam, gevoel en hoofd" in each state and the flow's screens (design batteries.md) ----
    private val card = listOf(Variant("iphone-light", 393, 1300), Variant("iphone-large-dark", 393, 3000, dark = true, large = true), Variant("iphone-ax5", 393, 3600, ax5 = true))
    private val screen = listOf(Variant("iphone-light", 393, 852), Variant("iphone-large-dark", 393, 1800, dark = true, large = true), Variant("iphone-ax5", 393, 2600, ax5 = true))

    @Test fun `the check card not started`() = day("battery-new", "adr35-battery-day-new", card)

    @Test fun `the check card half filled`() = day("battery-partial", "adr35-battery-day-partial", card)

    @Test fun `the check card complete`() = day("battery-complete", "adr35-battery-day-complete", card)

    @Test fun `the check card on a closed day`() = day("battery-past", "adr35-battery-day-past", card, detail = "yesterday:2026-12-03")

    @Test fun `the check card with the old answer`() = day("battery-old-check", "adr35-battery-day-old-check", card, detail = "yesterday:2026-12-06")

    @Test fun `the check card without Garmin`() = day("battery-no-garmin", "adr35-battery-day-no-garmin", card)

    @Test fun `the check card in English`() = day("battery-complete-en", "adr35-battery-day-complete", listOf(Variant("iphone-light", 393, 1300)), lang = "en")

    @Test fun `the check card after a refused date`() = day("battery-date-error", "adr35-battery-day-complete", card, prepare = { it.stores.energyDay.forSnapshotDateError() })

    @Test fun `the check card after 16 00 under the number`() = day("battery-evening", "adr35-battery-day-partial", card, minute = 17 * 60)

    @Test fun `the flow on its first screen`() = day("battery-flow-first", "adr35-battery-day-new", screen, flow = 0)

    @Test fun `the flow on a screen with a stored answer`() = day("battery-flow-stored", "adr35-battery-day-partial", screen, flow = 0)

    @Test fun `the flow on the first open screen`() = day("battery-flow-resume", "adr35-battery-day-partial", screen, flow = 2)

    @Test fun `the flow on the tenth screen`() = day("battery-flow-tenth", "adr35-battery-day-partial", screen, flow = 9)

    @Test fun `the flow in English`() = day("battery-flow-en", "adr35-battery-day-partial", listOf(Variant("iphone-light", 393, 852)), flow = 1, lang = "en")

    // design review S7: the saved cue, the failure line, an answer on its way, a 2-line and a 3-line statement, the card with both answers, a date error without batteries, an iPad width
    private val ipadFlow = listOf(Variant("ipad-light", 1180, 1000))

    @Test fun `the flow after a saved answer`() { EnergyStart.flowSaved = true; day("battery-flow-saved", "adr35-battery-day-partial", screen, flow = 1) }

    @Test fun `the flow after a failed save`() { EnergyStart.flowFailed = 3; day("battery-flow-failed", "adr35-battery-day-partial", screen, flow = 2) }

    @Test fun `the flow with an answer on its way`() { EnergyStart.flowBusy = 3; day("battery-flow-pending", "adr35-battery-day-partial", screen, flow = 1) }

    @Test fun `the flow on a statement of two lines and one of three`() {
        day("battery-flow-two-lines", "adr35-battery-day-partial", screen, flow = 1)
        day("battery-flow-three-lines", "adr35-battery-day-partial", screen, flow = 0)
    }

    @Test fun `the flow on an iPad`() = day("battery-flow-ipad", "adr35-battery-day-partial", ipadFlow, flow = 1)

    // the old and the new answers together: the complete fixture with the old-check fixture's `check` object (derived here, the fixtures stay as the ADR has them)
    @Test fun `the check card with new and old answers`() {
        val old = read("adr35-battery-day-old-check")
        val oldCheck = old.substring(old.indexOf("\"check\" : {"), old.indexOf("},", old.indexOf("\"check\" : {")) + 1)
        val both = read("adr35-battery-day-complete").replace("\"check\" : null", oldCheck).also { assertNotEquals(read("adr35-battery-day-complete"), it) }
        EnergyStart.sheet = null
        EnergyStart.flow = null
        check(Snapshots.render("energy-day/battery-new-and-old", "energy", card, auth = AuthState.Ready, today = "2026-12-07", routes = mapOf("/api/functions" to functionsEnergyOn, "/api/display" to display, "/api/energy/day" to both, "/api/energy/categories" to categories)))
    }

    // B8: the date was refused and the re-read day has no `batteries` (an old day)
    @Test fun `the check card after a refused date on an old day`() = day("battery-date-error-old", "adr35-battery-day-old-check", card, prepare = { it.stores.energyDay.forSnapshotDateError() })

    @Test fun `the OK day in English`() = day("ok-en", "adr34-energy-day-ok-mixed", listOf(Variant("iphone-light", 393, 1700)), lang = "en")

    @Test fun `the log grid`() = day("grid", "adr34-energy-day-ok-mixed", ax5Sheet, start = "grid")

    @Test fun `the moment sheet with an effect`() = day("moment-effect", "adr34-energy-day-ok-mixed", ax5Sheet, start = "moment:8f0c5a2e-3d41-4b7a-9c10-5d2e7a6b1f01")

    @Test fun `the moment sheet with too few readings`() = day("moment-none", "adr34-energy-day-ok-mixed", listOf(Variant("iphone-light", 393, 852)), start = "moment:8f0c5a2e-3d41-4b7a-9c10-5d2e7a6b1f02")

    @Test fun `the outlook detail`() = day("outlook", "adr34-energy-day-ok-mixed", sheet, start = "outlook")

    @Test fun `the patterns page`() =
        day("patterns", "adr34-energy-day-ok-mixed", full, extra = mapOf("/api/energy/patterns" to read("adr34-energy-patterns-ok")), detail = "patterns")

    @Test fun `the patterns page names what has no clear difference yet`() =
        day("patterns-unclear", "adr34-energy-day-ok-mixed", full, extra = mapOf("/api/energy/patterns" to read("adr34-energy-patterns-unclear")), detail = "patterns", tag = dev.opencoach.mobile.ui.screens.energy.PatternsTags.ROOT)

    /** What most people read after #336: no card, a line of names, nothing in progress. */
    @Test fun `the patterns page without cards`() {
        val fixture = dev.opencoach.mobile.api.ApiJson.decodeFromString<dev.opencoach.mobile.api.EnergyPatterns>(read("adr34-energy-patterns-unclear"))
        val body = dev.opencoach.mobile.api.ApiJson.encodeToString(dev.opencoach.mobile.api.EnergyPatterns.serializer(), fixture.copy(cards = emptyList(), progress = emptyList()))
        day("patterns-none", "adr34-energy-day-ok-mixed", full, extra = mapOf("/api/energy/patterns" to body), detail = "patterns", tag = dev.opencoach.mobile.ui.screens.energy.PatternsTags.ROOT)
    }

    // #353 "Je horloge en wat jij invulde": the links state (the ADR fixture), the count state and the no-link state with medicine; AX5 at 393 and at 320 wide
    private val measuredAx5 = listOf(Variant("iphone-ax5", 393, 5200, ax5 = true), Variant("320-ax5", 320, 6400, ax5 = true))

    @Test fun `the patterns page with the watch comparison`() =
        day("patterns-measured", "adr34-energy-day-ok-mixed", full + measuredAx5, extra = mapOf("/api/energy/patterns" to read("adr34-energy-patterns-measured")), detail = "patterns", tag = dev.opencoach.mobile.ui.screens.energy.PatternsTags.ROOT)

    @Test fun `the patterns page counting the days of the watch comparison`() =
        day("patterns-measured-count", "adr34-energy-day-ok-mixed", few + measuredAx5, extra = mapOf("/api/energy/patterns" to read("adr34-energy-patterns-measured-count")), detail = "patterns", tag = dev.opencoach.mobile.ui.screens.energy.PatternsTags.ROOT)

    @Test fun `the patterns page with no link in the watch comparison and medicine`() =
        day("patterns-measured-none", "adr34-energy-day-ok-mixed", few + measuredAx5, extra = mapOf("/api/energy/patterns" to read("adr34-energy-patterns-measured-none")), detail = "patterns", tag = dev.opencoach.mobile.ui.screens.energy.PatternsTags.ROOT)

    @Test fun `the patterns page while learning`() =
        day("patterns-learning", "adr34-energy-day-ok-mixed", few, extra = mapOf("/api/energy/patterns" to read("adr34-energy-patterns-learning")), detail = "patterns")

    @Test fun `the patterns page while the consent is missing`() =
        day("patterns-consent", "adr34-energy-day-ok-mixed", listOf(Variant("iphone-light", 393, 852)), extra = mapOf("/api/energy/patterns" to read("adr34-energy-patterns-consent-missing")), detail = "patterns")
}
