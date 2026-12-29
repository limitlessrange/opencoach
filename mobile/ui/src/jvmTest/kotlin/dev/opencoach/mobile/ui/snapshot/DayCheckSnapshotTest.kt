package dev.opencoach.mobile.ui.snapshot

import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.text.Remind
import dev.opencoach.mobile.ui.AppHost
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
 * ADR 0035 section 11 in the app: the check of nine statements and one question ("van 10"), the reminder question at the end of the card (not started
 * and complete, after "Ja, graag", after a failure), the check at its first and its last screen, and the row at Meldingen. iPhone, AX5, one dark, one iPad.
 * Run with `./gradlew :mobile-ui:snapshots --tests '*DayCheckSnapshot*'`; PNGs in ui/build/snapshots/day-check/<state>/ and notify/day-check-row/.
 */
class DayCheckSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()

    private val energyOff = "\"energy\" : {\n    \"on\" : false,\n    \"why\" : null,\n    \"consent\" : \"NONE\"\n  }"
    private val energyOn = "\"energy\" : {\n    \"on\" : true,\n    \"why\" : null,\n    \"consent\" : \"CURRENT\"\n  }"
    private val allOn = read("adr33-functions-all-on")
    private val functionsEnergyOn = allOn.replace(energyOff, energyOn).also { assertNotEquals(allOn, it, "the fixture has the Energie part switched on") }
    private val display = """{"largeText":false,"startScreen":"ENERGY","storedStartScreen":"ENERGY"}"""
    private val categories = read("adr34-energy-categories")
    private val putLine = "PUT /api/notifications/day-check"

    // 17:00 on the device clock: the unanswered card sits under the number, so the block is in the first screens at every size
    private val evening = 17 * 60
    private val phone = listOf(Variant("iphone-light", 393, 1500), Variant("iphone-ax5", 393, 4200, ax5 = true))
    private val withDarkAndIpad = phone + Variant("iphone-dark", 393, 1500, dark = true) + Variant("ipad-light", 1180, 1100)
    private val flow = listOf(Variant("iphone-light", 393, 852), Variant("iphone-ax5", 393, 2600, ax5 = true))

    private var zone: TimeZone? = null
    @BeforeTest fun pinZone() { zone = TimeZone.getDefault(); TimeZone.setDefault(TimeZone.getTimeZone("Europe/Amsterdam")) }
    @AfterTest fun restore() { zone?.let { TimeZone.setDefault(it) }; EnergyStart.flow = null }

    private fun check(files: List<File>) = assertTrue(files.all { it.length() > 10_000 }, files.map { "${it.parentFile.name}/${it.name}=${it.length()}" }.toString())

    private fun day(
        state: String, fixture: String, v: List<Variant>, startFlow: Int? = null, extra: Map<String, String> = emptyMap(), ready: ((AppHost) -> Boolean)? = null,
        lang: String = "nl",
    ) {
        EnergyStart.flow = startFlow
        check(
            Snapshots.render(
                "day-check/$state", "energy", v, auth = AuthState.Ready, today = "2026-12-28", minute = evening, lang = lang,
                routes = mapOf("/api/functions" to functionsEnergyOn, "/api/display" to display, "/api/energy/day" to read(fixture), "/api/energy/categories" to categories) + extra,
                ready = ready,
                // a flow shot is only taken with the flow on screen: never the tab behind it (retro 028 S7)
                onScreenTag = if (startFlow != null) BatteryTags.FLOW else BatteryTags.CARD,
            ),
        )
    }

    /** Taps "Ja, graag" or "Nee" once the day is there, and waits for the answer to show. */
    private fun answered(yes: Boolean, done: (Remind) -> Boolean): (AppHost) -> Boolean = { h ->
        val s = h.stores.energyDay
        if (s.remind.value == Remind.Open && s.day.value?.askReminderAt != null) s.answerReminder(yes)
        done(s.remind.value)
    }

    @Test fun `the check not started with the question`() = day("new", "adr35-battery-ask-new", withDarkAndIpad)

    @Test fun `the check half filled with the question`() = day("partial", "adr35-battery-ask-partial", phone)

    @Test fun `the check complete with the question`() = day("complete", "adr35-battery-ask-complete", phone)

    @Test fun `the card after Ja graag with the line`() =
        day("after-yes", "adr35-battery-ask-new", withDarkAndIpad, extra = mapOf(putLine to read("adr35-notifications-day-check-on")), ready = answered(true) { it is Remind.On })

    @Test fun `the card after a failed answer`() =
        day("failed", "adr35-battery-ask-new", phone, extra = mapOf(putLine to """500 {"code":"BOOM"}"""), ready = answered(true) { it is Remind.Failed })

    @Test fun `the card without the question on an older server`() = day("old-server", "adr35-battery-day-new", phone.take(1))

    @Test fun `the check at its first screen of ten`() = day("flow-1-of-10", "adr35-battery-ask-new", flow, startFlow = 0)

    @Test fun `the check at its last screen of ten`() = day("flow-10-of-10", "adr35-battery-ask-partial", flow, startFlow = 9)

    @Test fun `the card in English`() = day("new-en", "adr35-battery-ask-new", phone.take(1), lang = "en")

    // ---- the row at Meldingen ----

    private val page = listOf(Variant("iphone-light", 393, 3000), Variant("iphone-ax5", 393, 9500, ax5 = true), Variant("iphone-dark", 393, 3000, dark = true), Variant("ipad-light", 1180, 1500))

    @Test fun `the row at Meldingen under Lage energie`() =
        check(Snapshots.render("notify/day-check-row", "settings", page, detail = "notifications", auth = AuthState.Ready, routes = mapOf("/api/notifications/settings" to read("adr35-notifications-day-check-on"))))

    @Test fun `the row at Meldingen with the switch off`() =
        check(
            Snapshots.render(
                "notify/day-check-row-off", "settings", page.take(1), detail = "notifications", auth = AuthState.Ready,
                routes = mapOf("/api/notifications/settings" to read("adr35-notifications-day-check-on").replace("\"dayCheck\" : true", "\"dayCheck\" : false")),
            ),
        )
}
