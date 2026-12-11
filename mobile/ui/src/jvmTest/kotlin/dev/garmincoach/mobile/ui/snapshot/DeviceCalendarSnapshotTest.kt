package dev.garmincoach.mobile.ui.snapshot

import dev.garmincoach.mobile.calendar.CalendarAccess
import dev.garmincoach.mobile.state.AuthState
import dev.garmincoach.mobile.ui.FakeDeviceCalendars
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0023 section 7 / week-coach.md 11.3.1: Koppelingen › Agenda's with the section "Agenda's op deze iPhone" in each state (OFF, DENIED,
 * ON, ON stale, access withdrawn, three devices already) and the checklist page (first use, nothing ticked, too many devices). Synthetic
 * data only. `./gradlew :mobile-ui:snapshots --tests '*DeviceCalendarSnapshot*'`; PNGs in ui/build/snapshots/device-calendars/<state>/.
 */
class DeviceCalendarSnapshotTest {
    private val phone = listOf(Variant("iphone-light", 393, 1100), Variant("iphone-dark", 393, 1100, dark = true))
    private val session = """{"authEnabled":true,"authenticated":true,"user":{"username":"demo","role":"USER","mustChangePassword":false}}"""
    private val own = "11111111-1111-4111-8111-111111111111"
    private val werk = """{"id":3,"label":"Werk","status":"OK","errorCode":null,"lastFetchedAt":"2026-12-01T09:30:00Z","kind":"ICS","stale":false,"installId":null}"""
    private val ipadStale = """{"id":8,"label":"iPad","status":"OK","errorCode":null,"lastFetchedAt":"2026-11-25T08:10:00Z","kind":"DEVICE","stale":true,"installId":"33333333-3333-4333-8333-333333333333"}"""
    private fun phoneFeed(stale: Boolean, at: String) = """{"id":9,"label":"iPhone","status":"OK","errorCode":null,"lastFetchedAt":"$at","kind":"DEVICE","stale":$stale,"installId":"$own"}"""
    private fun integrations(vararg feeds: String) =
        """{"secretsReady":true,"calendar":{"feeds":[${feeds.joinToString(",")}]},"mealie":{"configured":false,"baseUrl":null,"status":null,"errorCode":null,"recipeCount":null,"lastFetchedAt":null},"coach":{"provider":"openai-compatible","providerName":"Google Gemini","available":true,"enabled":true}}"""
    // Kept per server AND user (ADR 0019): the session of these shots is the user "demo".
    private val on = mapOf("deviceCal.http://fixtures|user:demo.installId" to own, "deviceCal.http://fixtures|user:demo.unticked" to "holidays")

    private fun shoot(
        name: String, detail: String, feeds: String, device: FakeDeviceCalendars, prefs: Map<String, String> = emptyMap(),
        vs: List<Variant> = phone, lang: String = "nl",
    ): List<File> = Snapshots.render(
        "device-calendars/$name", "settings", vs, detail = detail, lang = lang, auth = AuthState.Ready, session = true,
        routes = mapOf("/api/auth/session" to session, "/api/integrations" to feeds), deviceCalendars = device, prefs = prefs,
    )

    private fun check(files: List<File>) = assertTrue(files.all { it.length() > 5_000 }, "every snapshot has content: ${files.map { "${it.parentFile.name}/${it.name}=${it.length()}" }}")

    @Test
    fun `the section is off and invites to use the calendars`() {
        check(
            shoot("off", "calendars", integrations(werk), FakeDeviceCalendars(CalendarAccess.NOT_DETERMINED)) +
                shoot("off-en", "calendars", integrations(werk), FakeDeviceCalendars(CalendarAccess.NOT_DETERMINED), vs = phone.take(1), lang = "en") +
                shoot("off-ipad", "calendars", integrations(werk), FakeDeviceCalendars(CalendarAccess.NOT_DETERMINED, deviceLabel = "iPad"), vs = listOf(Variant("ipad-light", 820, 1000))),
        )
    }

    @Test
    fun `the section says access was denied and offers Toegang geven`() {
        check(shoot("denied", "calendars", integrations(werk), FakeDeviceCalendars(CalendarAccess.DENIED)))
    }

    @Test
    fun `the section is on with its status the pick row and the other devices below`() {
        check(
            shoot("on", "calendars", integrations(phoneFeed(false, "2026-12-01T07:12:00Z"), ipadStale, werk), FakeDeviceCalendars(), on) +
                shoot("on-en", "calendars", integrations(phoneFeed(false, "2026-12-01T07:12:00Z"), ipadStale, werk), FakeDeviceCalendars(), on, vs = phone.take(1), lang = "en") +
                shoot("on-ax5", "calendars", integrations(phoneFeed(false, "2026-12-01T07:12:00Z"), ipadStale, werk), FakeDeviceCalendars(), on, vs = listOf(Variant("iphone-ax5", 393, 3000, ax5 = true))),
        )
    }

    @Test
    fun `a stale own source says updating does not work now`() {
        check(shoot("on-stale", "calendars", integrations(phoneFeed(true, "2026-11-25T08:10:00Z"), werk), FakeDeviceCalendars(), on))
    }

    @Test
    fun `access withdrawn keeps the status the denied line and Niet meer gebruiken`() {
        check(shoot("withdrawn", "calendars", integrations(phoneFeed(false, "2026-12-01T07:12:00Z"), werk), FakeDeviceCalendars(CalendarAccess.DENIED), on))
    }

    @Test
    fun `three devices already hide the card and say why`() {
        val three = listOf(8, 10, 11).joinToString(",") { """{"id":$it,"label":"iPad","status":"OK","errorCode":null,"lastFetchedAt":"2026-12-01T07:12:00Z","kind":"DEVICE","stale":false,"installId":"4444444$it-4444-4444-8444-444444444444"}""" }
        check(shoot("three-devices", "calendars", integrations(three, werk), FakeDeviceCalendars()))
    }

    @Test
    fun `the checklist renders on first use with nothing ticked and with too many devices`() {
        val none = integrations(werk)
        check(
            shoot("checklist", "links-device", none, FakeDeviceCalendars()) +
                shoot("checklist-en", "links-device", none, FakeDeviceCalendars(), vs = phone.take(1), lang = "en") +
                shoot("checklist-none", "links-device!none", none, FakeDeviceCalendars(), vs = phone.take(1)) +
                shoot("checklist-too-many", "links-device!error", none, FakeDeviceCalendars(), vs = phone.take(1)) +
                shoot("checklist-saving", "links-device!saving", none, FakeDeviceCalendars(), vs = phone.take(1)) +
                shoot("checklist-edit", "links-device", integrations(phoneFeed(false, "2026-12-01T07:12:00Z")), FakeDeviceCalendars(), on, vs = phone.take(1)),
        )
    }
}
