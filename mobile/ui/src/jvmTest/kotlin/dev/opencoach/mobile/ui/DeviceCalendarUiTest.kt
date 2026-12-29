package dev.opencoach.mobile.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.calendar.CalendarAccess
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.ui.snapshot.Snapshots
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** ADR 0023 section 7: the section "Agenda's op deze iPhone" and its checklist, through the Compose chrome with a fake EventKit bridge. */
@OptIn(ExperimentalTestApi::class)
class DeviceCalendarUiTest {
    private val own = "11111111-1111-4111-8111-111111111111"
    private val phoneFeed = """{"id":9,"label":"iPhone","status":"OK","errorCode":null,"lastFetchedAt":"2026-12-01T07:12:00Z","kind":"DEVICE","stale":false,"installId":"$own"}"""
    private val ipadFeed = """{"id":8,"label":"iPad","status":"OK","errorCode":null,"lastFetchedAt":"2026-11-25T08:10:00Z","kind":"DEVICE","stale":true,"installId":"33333333-3333-4333-8333-333333333333"}"""
    private fun integrations(vararg feeds: String) =
        """{"secretsReady":true,"calendar":{"feeds":[${feeds.joinToString(",")}]},"mealie":{"configured":false,"baseUrl":null,"status":null,"errorCode":null,"recipeCount":null,"lastFetchedAt":null},"coach":{"provider":"none","providerName":null,"available":false,"enabled":false}}"""
    // Kept per server AND user: this host starts Ready without a session read, a server without logins ("open").
    private val onPrefs = mapOf("deviceCal.http://fixtures|open.installId" to own, "deviceCal.http://fixtures|open.unticked" to "holidays")

    /** A row is one merged node whose words are its content description (the list rows speak "headline, value"): match either. */
    private fun hasText(text: String) = androidx.compose.ui.test.hasText(text) or hasContentDescription(text, substring = true)

    private fun SemanticsNodeInteractionsProvider.has(text: String) = onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    /** Renders Agenda's under the Compose chrome with [device] as the phone's calendars (null = none) and returns the writes. */
    private fun androidx.compose.ui.test.ComposeUiTest.page(
        device: FakeDeviceCalendars?, feeds: String, prefs: Map<String, String> = emptyMap(), detail: String = "calendars", routes: Map<String, String> = emptyMap(),
        a11y: dev.opencoach.mobile.ui.theme.PlatformA11y? = null,
        /** Told each probed line with its layout ([dev.opencoach.mobile.ui.components.LocalTextLayoutProbe]). */
        probe: ((String, androidx.compose.ui.text.TextLayoutResult) -> Unit)? = null,
    ): MutableList<String> {
        dev.opencoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val writes = mutableListOf<String>()
        val settings = AppSettings(
            InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl", AppSettings.INITIAL_TAB to "settings", AppSettings.INITIAL_DETAIL to detail) + prefs),
        )
        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = mapOf("/api/integrations" to feeds) + routes, writes = writes))
        setContent {
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            val host = androidx.compose.runtime.remember {
                AppHost(settings, { api }, scope, initialAuth = dev.opencoach.mobile.state.AuthState.Ready, todayDate = { "2026-12-01" }).also { h -> device?.let { h.deviceCalendars.target = it } }
            }
            androidx.compose.runtime.CompositionLocalProvider(dev.opencoach.mobile.ui.components.LocalTextLayoutProbe provides probe) {
                App(settings, apiFor = { api }, host = host, darkOverride = false, a11yOverride = a11y, todayDate = { "2026-12-01" })
            }
        }
        return writes
    }

    @Test
    fun `turning on asks the system and opens the checklist with the defaults ticked`() = runDesktopComposeUiTest(393, 1200) {
        val device = FakeDeviceCalendars(CalendarAccess.NOT_DETERMINED)
        page(device, integrations())
        waitUntil(timeoutMillis = 10_000) { has("Agenda's gebruiken") }
        assertTrue(has("Alleen je bezette tijden gaan naar de server"), "the intro is in every state")
        onAllNodes(hasText("Agenda's gebruiken") and hasClickAction()).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { has("Welke agenda's tellen mee?") && has("Feestdagen in Nederland") }
        assertEquals(CalendarAccess.FULL, device.access)
        assertTrue(has("Een afspraak van een hele dag telt alleen mee"))
    }

    @Test
    fun `a refused permission shows the denied line and Toegang geven opens the settings`() = runDesktopComposeUiTest(393, 1200) {
        val device = FakeDeviceCalendars(CalendarAccess.NOT_DETERMINED, grant = false)
        page(device, integrations())
        waitUntil(timeoutMillis = 10_000) { has("Agenda's gebruiken") }
        onAllNodes(hasText("Agenda's gebruiken") and hasClickAction()).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { has("OpenCoach mag je agenda's niet lezen") }
        assertTrue(!has("Welke agenda's tellen mee?"), "no checklist after a refusal")
        onAllNodes(hasText("Toegang geven") and hasClickAction()).onFirst().performClick()
        assertEquals(1, device.settingsOpened)
    }

    @Test
    fun `without EventKit the section is not drawn`() = runDesktopComposeUiTest(393, 1200) {
        page(null, integrations())
        waitUntil(timeoutMillis = 10_000) { has("Agenda toevoegen") }
        assertTrue(!has("Agenda's op deze iPhone") && !has("Agenda's gebruiken"))
    }

    @Test
    fun `Niet meer gebruiken asks first and then deletes the own source`() = runDesktopComposeUiTest(393, 1200) {
        val writes = page(FakeDeviceCalendars(), integrations(phoneFeed, ipadFeed), onPrefs, routes = mapOf("DELETE /api/integrations/calendar/feeds/9" to "{}"))
        waitUntil(timeoutMillis = 10_000) { has("Niet meer gebruiken") }
        onAllNodes(hasText("Niet meer gebruiken") and hasClickAction()).onFirst().performScrollTo().performClick()
        waitUntil(timeoutMillis = 5_000) { has("Agenda's op je iPhone niet meer gebruiken?") && has("Er verdwijnt niets uit je agenda.") }
        assertTrue(synchronized(writes) { writes.none { it.startsWith("DELETE") } }, "nothing is deleted before the question is answered")
        // The confirm card's destructive verb (the row of the section is the first match, the card's outline control the last).
        onAllNodes(hasText("Niet meer gebruiken") and hasClickAction()).fetchSemanticsNodes().size.let { assertTrue(it >= 2, "the verb is on the card") }
        onAllNodes(hasText("Niet meer gebruiken") and hasClickAction()).let { all -> all[all.fetchSemanticsNodes().size - 1].performClick() }
        waitUntil(timeoutMillis = 10_000) { synchronized(writes) { writes.any { it.startsWith("DELETE /api/integrations/calendar/feeds/9") } } }
    }

    @Test
    fun `another device lives in the list with its own words and its removal says nothing is deleted`() = runDesktopComposeUiTest(393, 1200) {
        val writes = page(FakeDeviceCalendars(), integrations(phoneFeed, ipadFeed), onPrefs, routes = mapOf("DELETE /api/integrations/calendar/feeds/8" to "{}"))
        waitUntil(timeoutMillis = 10_000) { has("Agenda's op je iPad") }
        assertTrue(has("open de app op je iPad"), "stale: the other device's words")
        assertTrue(has("Andere agenda's"))
        onAllNodes(hasText("Verwijderen") and hasClickAction()).onFirst().performScrollTo().performClick()
        waitUntil(timeoutMillis = 5_000) { has("Je zet ze weer aan in de app op je iPad.") }
        assertTrue(synchronized(writes) { writes.none { it.startsWith("DELETE") } })
    }

    @Test
    fun `a FAILED and stale device source shows only the feed error line, an OK and stale one shows the stale tail`() {
        val lang = dev.opencoach.mobile.i18n.Lang.NL
        fun feed(status: dev.opencoach.mobile.api.FeedStatus, errorCode: String? = null) = dev.opencoach.mobile.api.CalendarFeed(
            id = 9, label = "iPhone", status = status, errorCode = errorCode, lastFetchedAt = "2026-11-25T21:21:00Z",
            kind = dev.opencoach.mobile.api.FeedKind.DEVICE, stale = true, installId = own,
        )
        val failed = feed(dev.opencoach.mobile.api.FeedStatus.FAILED, "PUSH_REJECTED")
        for (here in listOf(true, false)) {
            val line = dev.opencoach.mobile.ui.screens.settings.deviceStatusLine(failed, "2026-12-01", lang, here)
            assertEquals("bijwerken mislukt · we gebruiken de laatst opgehaalde tijden", line, "FAILED: the plain feed line, here=$here")
        }
        val ok = feed(dev.opencoach.mobile.api.FeedStatus.OK)
        assertTrue(dev.opencoach.mobile.ui.screens.settings.deviceStatusLine(ok, "2026-12-01", lang, here = true).endsWith(" · bijwerken lukt nu niet"))
        assertTrue(dev.opencoach.mobile.ui.screens.settings.deviceStatusLine(ok, "2026-12-01", lang, here = false).endsWith(" · open de app op je iPhone"))
    }

    @Test
    fun `a feed error line on a 320 pt phone keeps each dot with the word before it`() = runDesktopComposeUiTest(320, 2400) {
        val failed = """{"id":3,"label":"Werk","status":"FAILED","errorCode":"UNREACHABLE","lastFetchedAt":null,"kind":"ICS","stale":false,"installId":null}"""
        var drawn: String? = null
        page(FakeDeviceCalendars(), integrations(failed), onPrefs, probe = { line, layout -> if (line.startsWith("niet bereikbaar")) drawn = layout.layoutInput.text.text })
        waitUntil(timeoutMillis = 10_000) { drawn != null }
        val nbsp = Char(0xA0)
        assertEquals("niet bereikbaar$nbsp· we gebruiken de laatst opgehaalde tijden", drawn)
    }

    @Test
    fun `after adoption the section shows the source with its time and the old row leaves Andere agenda's`() = runDesktopComposeUiTest(393, 1200) {
        val stale = phoneFeed.replace("\"stale\":false", "\"stale\":true").replace("2026-12-01T07:12:00Z", "2026-11-25T21:21:00Z")
        // The id sits under the old server address; the server lists it for this user.
        val writes = page(
            FakeDeviceCalendars(), integrations(stale),
            mapOf("deviceCal.http://old.local:8080|open.installId" to own, "deviceCal.http://old.local:8080|open.unticked" to "holidays"),
            routes = mapOf("PUT /api/integrations/calendar/devices/$own" to stale),
        )
        waitUntil(timeoutMillis = 10_000) { has("Niet meer gebruiken") }
        assertTrue(has("bijgewerkt"), "the section's status row shows the source with its time")
        assertTrue(has("bijwerken lukt nu niet"), "the section's own words (here), not the other device's")
        assertTrue(!has("Agenda's op je iPhone") && !has("open de app op je iPhone"), "the old row left Andere agenda's")
        waitUntil(timeoutMillis = 10_000) { synchronized(writes) { writes.any { it.startsWith("PUT /api/integrations/calendar/devices/$own") } } }
    }

    @Test
    fun `at AX5 a calendar feed has its state and its Verwijderen under its name on the name's left edge`() = runDesktopComposeUiTest(393, 4000) {
        val werk = """{"id":3,"label":"Werk","status":"OK","errorCode":null,"lastFetchedAt":"2026-12-01T09:30:00Z","kind":"ICS","stale":false,"installId":null}"""
        page(FakeDeviceCalendars(), integrations(werk), onPrefs, a11y = dev.opencoach.mobile.ui.theme.PlatformA11y.Ax5)
        // The verb's own words are cleared (the row speaks them): its button is found by its description, the name by its text.
        val verbNode = hasContentDescription("Verwijderen: Werk")
        waitUntil(timeoutMillis = 10_000) { onAllNodes(verbNode, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        val title = onAllNodesWithText("Werk", useUnmergedTree = true).fetchSemanticsNodes().map { it.boundsInRoot }.first()
        val verb = onAllNodes(verbNode, useUnmergedTree = true).fetchSemanticsNodes().first().boundsInRoot
        assertEquals(title.left, verb.left, 1f, "the verb starts where the name starts")
        assertTrue(verb.top >= title.bottom, "the verb stands under the name: $verb under $title")
    }

    @Test
    fun `saving the checklist pushes the busy times of the ticked calendars only`() = runDesktopComposeUiTest(393, 1200) {
        val writes = page(
            FakeDeviceCalendars(), integrations(phoneFeed), onPrefs, detail = "links-device",
            routes = mapOf("PUT /api/integrations/calendar/devices/$own" to phoneFeed),
        )
        waitUntil(timeoutMillis = 10_000) { has("Welke agenda's tellen mee?") && has("Thuis") }
        onAllNodes(hasText("Werk") and hasClickAction()).onFirst().performClick()
        onAllNodes(hasText("Opslaan") and hasClickAction()).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { synchronized(writes) { writes.any { it.startsWith("PUT /api/integrations/calendar/devices/$own") } } }
        val body = synchronized(writes) { writes.first { it.startsWith("PUT /api/integrations/calendar/devices/") } }.substringAfter("{")
        assertTrue(body.contains("\"label\":\"iPhone\"") && body.contains("\"intervals\""), body)
        assertTrue(!body.contains("title") && !body.contains("Thuis"), "no titles or names leave the phone: $body")
    }
}
