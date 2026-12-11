package dev.garmincoach.mobile.ui.snapshot

import dev.garmincoach.mobile.state.AuthState
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0031 / design D79 in the app: Instellingen › Meldingen (root row, page, a device, T2's picker, the load error, a failed save, a pause,
 * English) and the feel block on the workout detail (A asks, B saved with a note, C change, read-only after day 7). iPhone light and dark,
 * long, AX3 and AX5. The JVM renders the Compose chrome; synthetic data only.
 * Run with `./gradlew :mobile-ui:snapshots --tests '*NotifySnapshot*'`; PNGs in ui/build/snapshots/notify/<state>/.
 */
class NotifySnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val settings = read("notify-settings")
    private val feel = read("workout-detail-feel")
    private val noFeel = read("workout-detail")
    private val walk = "99002077900"

    private val phone = listOf(
        Variant("iphone-light", 393, 852),
        Variant("iphone-dark", 393, 852, dark = true),
        Variant("iphone-long-light", 393, 3000),
        Variant("iphone-long-dark", 393, 3000, dark = true),
        Variant("iphone-long-ax3", 393, 6500, ax3 = true),
        Variant("iphone-long-ax5", 393, 9500, ax5 = true),
    )
    private val short = listOf(Variant("iphone-light", 393, 852), Variant("iphone-dark", 393, 852, dark = true), Variant("iphone-ax5", 393, 3200, ax5 = true))

    private fun check(files: List<File>) = assertTrue(files.all { it.length() > 10_000 }, files.map { "${it.parentFile.name}/${it.name}=${it.length()}" }.toString())

    private fun page(state: String, detail: String, v: List<Variant>, routes: Map<String, String> = emptyMap(), lang: String = "nl") =
        check(Snapshots.render("notify/$state", "settings", v, detail = detail, auth = AuthState.Ready, routes = routes, lang = lang))

    @Test fun `the Instellingen root with the Meldingen row`() = check(Snapshots.render("notify/root", "settings", short, auth = AuthState.Ready))
    @Test fun `the page`() = page("page", "notifications", phone)
    @Test fun `the page in English`() = page("page-en", "notifications", listOf(Variant("iphone-long-light", 393, 3000)), lang = "en")
    // ADR 0033 E52 (fix round A12): the rows a function hides, the paragraph under Soorten and the Details line composed from what is left.
    @Test fun `the page with Weekplan off and no weigh row`() = page("page-hidden", "notifications", listOf(Variant("iphone-long-light", 393, 3000), Variant("iphone-long-ax5", 393, 9500, ax5 = true)), mapOf("/api/notifications/settings" to read("adr33-notifications-hidden"), "/api/functions" to read("adr33-functions-off")))
    @Test fun `the page without a Garmin key`() = page("page-hidden-none", "notifications", listOf(Variant("iphone-long-light", 393, 3000)), mapOf("/api/notifications/settings" to read("adr33-notifications-hidden-none")))
    @Test fun `the page with both detail kinds hidden`() = page("page-hidden-both", "notifications", listOf(Variant("iphone-long-light", 393, 3000)), mapOf("/api/notifications/settings" to read("adr33-notifications-hidden").replace("\"hidden\" : [ \"weighIn\", \"week\", \"energyLow\" ]", "\"hidden\" : [ \"workout\", \"week\", \"garmin\", \"energyLow\" ]")))
    @Test fun `the page with everything off`() = page("page-off", "notifications", listOf(Variant("iphone-long-light", 393, 3000)), mapOf("/api/notifications/settings" to settings.replace("\"enabled\": true", "\"enabled\": false")))
    @Test fun `the page in a pause`() = page("page-paused", "notifications", listOf(Variant("iphone-long-light", 393, 3000)), mapOf("/api/notifications/settings" to settings.replace("\"pausedUntil\": null", "\"pausedUntil\": \"2099-12-09T06:00:00Z\"")))
    @Test fun `the page without devices`() = page("page-nodevices", "notifications", listOf(Variant("iphone-long-light", 393, 3000)), mapOf("/api/notifications/devices" to "[]"))
    @Test fun `the page after a failed save`() = page("page-notsaved", "notifications!notsaved", listOf(Variant("iphone-long-light", 393, 3000)))
    @Test fun `the page when the read failed`() = page("page-error", "notifications", short, mapOf("/api/notifications/settings" to "500 {\"code\":\"BOOM\"}"))
    @Test fun `a device that is on`() = page("device-on", "notifications-device:11", short)
    @Test fun `a device that is off and failing`() = page("device-off", "notifications-device:12", short)
    @Test fun `the weigh picker`() = page("weigh", "notifications-weigh", short)

    /** The t4 status with every open spot answered today: no due spot, so the feel states below show the block alone (D82 has its own shots). */
    private val noDueSpot = read("adr-t4-morning-healing").replace("\"answeredToday\" : false", "\"answeredToday\" : true")

    private fun workout(state: String, today: String, detail: String, v: List<Variant>, lang: String = "nl", dueSpot: Boolean = false) =
        check(
            Snapshots.render(
                "notify/feel-$state", "workouts", v, detail = walk, lang = lang, today = today,
                routes = mapOf("/api/workouts/$walk" to detail) + if (dueSpot) emptyMap() else mapOf("/api/status" to noDueSpot),
            ),
        )

    private val feelNoNote = feel.replace("\"note\":\"Zware benen na de rust.\"", "\"note\":null")

    @Test fun `the feel block asks`() = workout("ask", "2026-11-24", noFeel, short)
    @Test fun `the feel block asks in English`() = workout("ask-en", "2026-11-24", noFeel, listOf(Variant("iphone-light", 393, 852)), "en")
    @Test fun `the feel block shows a saved answer with its note`() = workout("saved", "2026-11-24", feel, short)
    @Test fun `the feel block shows a saved answer without a note`() = workout("saved-nonote", "2026-11-24", feelNoNote, listOf(Variant("iphone-light", 393, 852)))
    @Test fun `the feel block is read only after day 7`() = workout("readonly", "2026-11-30", feel, listOf(Variant("iphone-light", 393, 852)))
    @Test fun `no block after day 7 without an answer`() = workout("none", "2026-11-30", noFeel, listOf(Variant("iphone-light", 393, 852)))

    // D82 (notifications.md 3.1): the lower back (since 2026-11-21) is due on the walk of the status date 2026-11-22.
    private val spotShots = listOf(Variant("iphone-light", 393, 852), Variant("iphone-ax5", 393, 3600, ax5 = true))
    @Test fun `the feel block asks with a due spot under it`() = workout("ask-spot", "2026-11-22", noFeel, spotShots, dueSpot = true)
    @Test fun `the feel block shows a saved answer with a due spot under it`() = workout("saved-spot", "2026-11-22", feel, spotShots, dueSpot = true)
}
