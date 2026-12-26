package dev.opencoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.push.PushPermission
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.ui.screens.settings.AccountPage
import dev.opencoach.mobile.ui.screens.settings.NotificationDevicePage
import dev.opencoach.mobile.ui.screens.settings.NotificationsPage
import dev.opencoach.mobile.ui.screens.settings.NotifyTags
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * ADR 0050 A2 and design 2026-12-23 in the app: the block "In deze app" in every state (words and button), the order on the page, one tap
 * and one attempt, the button and the rows under it staying where they are across off, busy and failed (default size and AX5), the list
 * (this phone first, Uit while iOS refuses, the "twice" note), this phone's page and the note on Account. Synthetic fixtures; the rows of
 * this phone are shaped like the contract's own device rows (`notify-devices.json`).
 */
@OptIn(ExperimentalTestApi::class)
class AppPushUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val settings = read("notify-settings")
    private val devices = read("notify-devices")

    private fun appRow(enabled: Boolean = true) =
        """{"id":"13","label":"iPhone · app","enabled":$enabled,"createdAt":"2026-12-02T12:05:00Z","lastSuccessAt":null,"lastFailureAt":null}"""
    private fun withApp(enabled: Boolean = true) = devices.trimEnd().dropLast(1) + "," + appRow(enabled) + "]"
    private fun onlyApp(enabled: Boolean = true) = "[" + appRow(enabled) + "]"

    private val relay = "/api/notifications/app-push" to """{"relay":"https://push.opencoach.nl"}"""
    private val accepted = mapOf(
        "POST /api/notifications/devices" to "201 ${appRow()}",
        "POST /api/notifications/devices/13/test" to """{"ok":true,"status":201,"reason":null}""",
    )
    private val onHere = mapOf("push.on" to "1", "push.deviceId" to "13", "push.token" to "aa11", "push.wasOn" to "1")

    @Composable
    private fun Host(
        routes: Map<String, String>, phone: FakeDevicePush?, writes: MutableList<String> = mutableListOf(), prefs: Map<String, String> = emptyMap(),
        a11y: PlatformA11y? = null, seen: MutableList<String>? = null, content: @Composable (AppHost) -> Unit,
    ) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val s = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl") + prefs))
            val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = mapOf(relay) + routes, writes = writes, seen = seen))
            AppHost(s, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 }).also { h -> phone?.let { h.devicePush.target = it } }
        }
        GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
            CompositionLocalProvider(LocalLang provides Lang.NL) { content(host) }
        }
    }

    private fun SemanticsNodeInteractionsProvider.present(tag: String) = onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    private fun SemanticsNodeInteractionsProvider.top(tag: String) = onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.top
    private fun SemanticsNodeInteractionsProvider.sentence() =
        onNodeWithTag(NotifyTags.APP_SENTENCE).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty()
    private fun SemanticsNodeInteractionsProvider.has(text: String) = onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun SemanticsNodeInteractionsProvider.description(tag: String) =
        onNodeWithTag(tag).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(", ").orEmpty()

    private fun androidx.compose.ui.test.ComposeUiTest.page(
        routes: Map<String, String>, phone: FakeDevicePush?, writes: MutableList<String> = mutableListOf(), prefs: Map<String, String> = emptyMap(),
        a11y: PlatformA11y? = null, seen: MutableList<String>? = null,
    ) {
        setContent { Host(routes, phone, writes, prefs, a11y, seen) { h -> NotificationsPage(h.stores.notifications, { _, _ -> }, {}, null, h.stores.push) } }
    }

    private val intro = "Hooguit 2 per dag en nooit in je stille uren. Welke je krijgt, kies je hieronder bij Soorten."

    // ---- the states, by words and button ----

    @Test
    fun `off and never on says the intro and has the button`() = runDesktopComposeUiTest(393, 3200) {
        page(emptyMap(), FakeDevicePush())
        waitUntil(timeoutMillis = 10_000) { present(NotifyTags.APP_SENTENCE) }
        assertEquals(intro, sentence())
        assertTrue(present(NotifyTags.APP_BUTTON), "the button")
        assertTrue(has("Meldingen aanzetten"))
    }

    @Test
    fun `a tap turns it on and the block says on with the test sentence and no button`() = runDesktopComposeUiTest(393, 3200) {
        val writes = mutableListOf<String>()
        val phone = FakeDevicePush()
        page(accepted + ("/api/notifications/devices" to withApp()), phone, writes)
        waitUntil(timeoutMillis = 10_000) { present(NotifyTags.APP_BUTTON) }
        onNodeWithTag(NotifyTags.APP_BUTTON).performClick()
        waitUntil(timeoutMillis = 10_000) { present(NotifyTags.APP_SENTENCE) && sentence().startsWith("Meldingen staan aan in deze app.") }
        assertEquals("Meldingen staan aan in deze app. Er is een testmelding verstuurd. Zie je na een minuut niets? Kijk dan of Niet storen aanstaat.", sentence())
        assertFalse(present(NotifyTags.APP_BUTTON), "no button once on")
        assertEquals(1, synchronized(writes) { writes.count { it.startsWith("POST /api/notifications/devices ") } })
        assertEquals(1, phone.asks)
    }

    @Test
    fun `on here says on without the test sentence and this phone comes first`() = runDesktopComposeUiTest(393, 3200) {
        page(mapOf("/api/notifications/devices" to withApp()), FakeDevicePush(permission = PushPermission.ALLOWED), prefs = onHere)
        waitUntil(timeoutMillis = 10_000) { present(NotifyTags.APP_SENTENCE) }
        assertEquals("Meldingen staan aan in deze app.", sentence())
        assertFalse(present(NotifyTags.APP_BUTTON))
        assertTrue(top(NotifyTags.DEVICE_PREFIX + "13") < top(NotifyTags.DEVICE_PREFIX + "11"), "this phone's row first")
        val row = description(NotifyTags.DEVICE_PREFIX + "13")
        assertTrue("iPhone · app" in row && "Aan" in row && "Dit apparaat" in row, row)
    }

    @Test
    fun `twice on one phone adds the note above the devices note`() = runDesktopComposeUiTest(393, 3200) {
        page(mapOf("/api/notifications/devices" to withApp()), FakeDevicePush(permission = PushPermission.ALLOWED), prefs = onHere)
        waitUntil(timeoutMillis = 10_000) { present(NotifyTags.APP_TWICE) }
        assertTrue(has("Staat OpenCoach ook op het beginscherm van deze iPhone? Dan komt elke melding twee keer."))
    }

    @Test
    fun `no twice note for a Mac or without a second row`() = runDesktopComposeUiTest(393, 3200) {
        page(mapOf("/api/notifications/devices" to onlyApp()), FakeDevicePush(permission = PushPermission.ALLOWED), prefs = onHere)
        waitUntil(timeoutMillis = 10_000) { present(NotifyTags.APP_SENTENCE) }
        assertFalse(present(NotifyTags.APP_TWICE), "the Mac Safari row is off and there is none other")
    }

    @Test
    fun `refused says why with the Secondary button and counts no phone`() = runDesktopComposeUiTest(393, 3200) {
        val phone = FakeDevicePush(permission = PushPermission.REFUSED)
        page(mapOf("/api/notifications/devices" to onlyApp()), phone, prefs = onHere)
        waitUntil(timeoutMillis = 10_000) { present(NotifyTags.APP_SENTENCE) }
        assertEquals("Je iPhone houdt meldingen van deze app tegen. Zet ‘Sta meldingen toe’ aan en kom hier terug.", sentence())
        assertTrue(has("Open de iPhone-instellingen"))
        assertTrue("Uit" in description(NotifyTags.DEVICE_PREFIX + "13"), description(NotifyTags.DEVICE_PREFIX + "13"))
        assertFalse(has("Aan op 1 apparaat"), "the status line does not count a phone that iOS blocks")
        onNodeWithTag(NotifyTags.APP_BUTTON).performClick()
        assertEquals(1, phone.settingsOpened)
        assertEquals(0, phone.asks)
    }

    @Test
    fun `leaving the page forgets that the person went to the iOS settings`() = runDesktopComposeUiTest(393, 3200) {
        val writes = mutableListOf<String>()
        val phone = FakeDevicePush(permission = PushPermission.REFUSED)
        var shown by mutableStateOf(true)
        var store: dev.opencoach.mobile.state.AppPushStore? = null
        setContent {
            Host(accepted + ("/api/notifications/devices" to withApp()), phone, writes) { h ->
                store = h.stores.push
                if (shown) NotificationsPage(h.stores.notifications, { _, _ -> }, {}, null, h.stores.push)
            }
        }
        waitUntil(timeoutMillis = 10_000) { present(NotifyTags.APP_BUTTON) }
        onNodeWithTag(NotifyTags.APP_BUTTON).performClick()
        assertEquals(1, phone.settingsOpened)
        shown = false
        waitForIdle()
        phone.permission = PushPermission.ALLOWED
        store?.onForeground()
        waitForIdle()
        Thread.sleep(500)
        waitForIdle()
        assertEquals(0, synchronized(writes) { writes.count { it.startsWith("POST /api/notifications/devices ") } }, "no turn-on from a visit that ended")
    }

    @Test
    fun `no twice note while iOS refuses this phone`() = runDesktopComposeUiTest(393, 3200) {
        page(mapOf("/api/notifications/devices" to withApp()), FakeDevicePush(permission = PushPermission.REFUSED), prefs = onHere)
        waitUntil(timeoutMillis = 10_000) { present(NotifyTags.APP_SENTENCE) && sentence().startsWith("Je iPhone houdt") }
        waitForIdle()
        assertFalse(present(NotifyTags.APP_TWICE), "this phone is Uit, so nothing comes twice")
    }

    @Test
    fun `in the list but off says off and keeps the button`() = runDesktopComposeUiTest(393, 3200) {
        page(mapOf("/api/notifications/devices" to onlyApp(enabled = false)), FakeDevicePush(permission = PushPermission.ALLOWED), prefs = onHere)
        waitUntil(timeoutMillis = 10_000) { present(NotifyTags.APP_SENTENCE) }
        assertEquals("Meldingen staan uit in deze app.", sentence())
        assertTrue(present(NotifyTags.APP_BUTTON))
    }

    @Test
    fun `ended after a logout says ended and keeps the button`() = runDesktopComposeUiTest(393, 3200) {
        page(emptyMap(), FakeDevicePush(permission = PushPermission.ALLOWED), prefs = mapOf("push.wasOn" to "1"))
        waitUntil(timeoutMillis = 10_000) { present(NotifyTags.APP_SENTENCE) }
        assertEquals("Meldingen staan uit in deze app. Dat gebeurt als je uitlogt of als dit apparaat uit de lijst is gehaald.", sentence())
        assertTrue(present(NotifyTags.APP_BUTTON))
    }

    @Test
    fun `a build without push says so and asks the server nothing`() = runDesktopComposeUiTest(393, 3200) {
        val seen = mutableListOf<String>()
        page(emptyMap(), FakeDevicePush(supported = false), seen = seen)
        waitUntil(timeoutMillis = 10_000) { present(NotifyTags.APP_SENTENCE) }
        assertEquals("Deze versie van de app is gemaakt zonder meldingen.", sentence())
        assertFalse(present(NotifyTags.APP_BUTTON))
        assertFalse(synchronized(seen) { seen.any { it == "/api/notifications/app-push" } }, "no request for a state that cannot change")
    }

    @Test
    fun `a server that cannot says so without a button`() = runDesktopComposeUiTest(393, 3200) {
        page(mapOf("/api/notifications/app-push" to """{"relay":null}"""), FakeDevicePush())
        waitUntil(timeoutMillis = 10_000) { present(NotifyTags.APP_SENTENCE) }
        assertTrue(sentence().startsWith("Op deze server werken meldingen in de app niet."))
        assertFalse(present(NotifyTags.APP_BUTTON))
    }

    @Test
    fun `an older server with a 404 says the same`() = runDesktopComposeUiTest(393, 3200) {
        page(mapOf("/api/notifications/app-push" to "404 {\"code\":\"NOT_FOUND\"}"), FakeDevicePush())
        waitUntil(timeoutMillis = 10_000) { present(NotifyTags.APP_SENTENCE) }
        assertTrue(sentence().startsWith("Op deze server werken meldingen in de app niet."))
    }

    @Test
    fun `a failed attempt says so and keeps the button`() = runDesktopComposeUiTest(393, 3200) {
        page(accepted, FakeDevicePush(token = null))
        waitUntil(timeoutMillis = 10_000) { present(NotifyTags.APP_BUTTON) }
        onNodeWithTag(NotifyTags.APP_BUTTON).performClick()
        waitUntil(timeoutMillis = 10_000) { sentence() == "Aanzetten lukte niet. Probeer het opnieuw." }
        assertTrue(present(NotifyTags.APP_BUTTON))
    }

    @Test
    fun `everything off draws no block`() = runDesktopComposeUiTest(393, 3200) {
        page(mapOf("/api/notifications/settings" to settings.replace("\"enabled\": true", "\"enabled\": false")), FakeDevicePush())
        waitUntil(timeoutMillis = 10_000) { present(NotifyTags.ALL_OFF) }
        waitForIdle()
        assertFalse(present(NotifyTags.APP_BLOCK))
        assertFalse(present(NotifyTags.APP_SENTENCE))
    }

    @Test
    fun `a device list that cannot be read draws no block`() = runDesktopComposeUiTest(393, 3200) {
        page(mapOf("/api/notifications/devices" to "500 {\"code\":\"BOOM\"}"), FakeDevicePush())
        waitUntil(timeoutMillis = 10_000) { has("Apparaten") }
        waitForIdle()
        assertFalse(present(NotifyTags.APP_BLOCK))
    }

    // ---- busy, one tap ----

    @Test
    fun `a second tap while busy changes nothing`() = runDesktopComposeUiTest(393, 3200) {
        val phone = FakeDevicePush(holdAsk = true)
        val writes = mutableListOf<String>()
        page(accepted + ("/api/notifications/devices" to withApp()), phone, writes)
        waitUntil(timeoutMillis = 10_000) { present(NotifyTags.APP_BUTTON) }
        onNodeWithTag(NotifyTags.APP_BUTTON).performClick()
        waitUntil(timeoutMillis = 10_000) { sentence() == "Meldingen worden aangezet. Dat kan 15${Char(0xA0)}seconden duren." }
        onNodeWithTag(NotifyTags.APP_BUTTON).performClick()
        waitForIdle()
        assertEquals(1, phone.asks)
        assertTrue(synchronized(writes) { writes.none { it.startsWith("POST /api/notifications/devices ") } })
        phone.answerAsk()
        waitUntil(timeoutMillis = 10_000) { sentence().startsWith("Meldingen staan aan in deze app.") }
    }

    @Test
    fun `an attempt goes on when the page is left`() = runDesktopComposeUiTest(393, 3200) {
        val phone = FakeDevicePush(holdAsk = true)
        var shown by androidx.compose.runtime.mutableStateOf(true)
        var host: AppHost? = null
        setContent {
            Host(accepted + ("/api/notifications/devices" to withApp()), phone) { h ->
                host = h
                if (shown) NotificationsPage(h.stores.notifications, { _, _ -> }, {}, null, h.stores.push)
            }
        }
        waitUntil(timeoutMillis = 10_000) { present(NotifyTags.APP_BUTTON) }
        onNodeWithTag(NotifyTags.APP_BUTTON).performClick()
        waitUntil(timeoutMillis = 10_000) { sentence().startsWith("Meldingen worden aangezet") }
        shown = false
        waitForIdle()
        phone.answerAsk()
        waitUntil(timeoutMillis = 10_000) { host?.stores?.push?.state?.value?.on == true }
        shown = true
        waitUntil(timeoutMillis = 10_000) { present(NotifyTags.APP_SENTENCE) }
        assertTrue(sentence().startsWith("Meldingen staan aan in deze app."), sentence())
    }

    // ---- one spoken line per change ----

    private fun SemanticsNodeInteractionsProvider.live(tag: String) = onNodeWithTag(tag).fetchSemanticsNode().config.getOrNull(SemanticsProperties.LiveRegion)

    @Test
    fun `the status line is quiet from the tap until the list is read again and speaks again after`() = runDesktopComposeUiTest(393, 3200) {
        val routes = (mapOf(relay) + accepted).toMutableMap()
        val phone = FakeDevicePush(holdAsk = true)
        var host: AppHost? = null
        setContent {
            val scope = rememberCoroutineScope()
            val h = remember {
                val s = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
                val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes))
                AppHost(s, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 }).also { it.devicePush.target = phone; host = it }
            }
            GcTheme(regular = false, darkOverride = false) {
                CompositionLocalProvider(LocalLang provides Lang.NL) { NotificationsPage(h.stores.notifications, { _, _ -> }, {}, null, h.stores.push) }
            }
        }
        waitUntil(timeoutMillis = 10_000) { present(NotifyTags.APP_BUTTON) && present(NotifyTags.STATUS) }
        assertEquals(LiveRegionMode.Polite, live(NotifyTags.STATUS), "a status line nobody is changing is spoken when it changes")
        onNodeWithTag(NotifyTags.APP_BUTTON).performClick()
        waitUntil(timeoutMillis = 10_000) { sentence().startsWith("Meldingen worden aangezet") }
        assertEquals(null, live(NotifyTags.STATUS), "busy: the block speaks")
        routes["/api/notifications/devices"] = "HANG"
        phone.answerAsk()
        waitUntil(timeoutMillis = 10_000) { sentence().startsWith("Meldingen staan aan in deze app.") }
        waitForIdle()
        assertEquals(null, live(NotifyTags.STATUS), "on, and the list is not read again yet: still only the block speaks")
        routes["/api/notifications/devices"] = withApp()
        host?.stores?.notifications?.devices?.reload()
        waitUntil(timeoutMillis = 10_000) { live(NotifyTags.STATUS) == LiveRegionMode.Polite }
    }

    // ---- nothing moves ----

    private fun stays(a11y: PlatformA11y?, height: Int, devices: String = withApp(), prefs: Map<String, String> = emptyMap()) = runDesktopComposeUiTest(393, height) {
        val phone = FakeDevicePush(holdAsk = true, token = null)
        page(accepted + ("/api/notifications/devices" to devices), phone, prefs = prefs, a11y = a11y)
        waitUntil(timeoutMillis = 10_000) { present(NotifyTags.APP_BUTTON) }
        val device = NotifyTags.DEVICE_PREFIX + "11"
        val off = top(NotifyTags.APP_BUTTON) to top(device)
        onNodeWithTag(NotifyTags.APP_BUTTON).performClick()
        waitUntil(timeoutMillis = 10_000) { sentence().startsWith("Meldingen worden aangezet") }
        waitForIdle()
        val busy = top(NotifyTags.APP_BUTTON) to top(device)
        phone.answerAsk()
        waitUntil(timeoutMillis = 10_000) { sentence() == "Aanzetten lukte niet. Probeer het opnieuw." }
        waitForIdle()
        val failed = top(NotifyTags.APP_BUTTON) to top(device)
        assertEquals(off, busy, "off to busy: the button and the rows under it stay")
        assertEquals(off, failed, "off to failed: the button and the rows under it stay")
    }

    @Test
    fun `the button and the rows stay in place across off busy and failed at the default size`() = stays(null, 3200)

    @Test
    fun `the button and the rows stay in place across off busy and failed at AX5`() = stays(PlatformA11y.Ax5, 9500)

    @Test
    fun `the button and the rows stay in place from in the list but off too`() = stays(null, 3200, withApp(enabled = false), onHere)

    // ---- the order of the page ----

    @Test
    fun `the block stands under the status line and above the devices`() = runDesktopComposeUiTest(393, 3200) {
        page(emptyMap(), FakeDevicePush())
        waitUntil(timeoutMillis = 10_000) { present(NotifyTags.APP_BLOCK) }
        assertTrue(top(NotifyTags.STATUS) < top(NotifyTags.APP_BLOCK), "status line first")
        assertTrue(top(NotifyTags.APP_BLOCK) < top(NotifyTags.APP_BUTTON), "the heading above the button")
        assertTrue(top(NotifyTags.APP_BUTTON) < top(NotifyTags.DEVICE_PREFIX + "11"), "the block above the list")
    }

    @Test
    fun `the page waits for the block so it does not appear late`() = runDesktopComposeUiTest(393, 3200) {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember {
                val s = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
                val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = mapOf(relay), gates = mapOf("/api/notifications/app-push" to gate)))
                AppHost(s, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 }).also { h -> h.devicePush.target = FakeDevicePush() }
            }
            GcTheme(regular = false, darkOverride = false) {
                CompositionLocalProvider(LocalLang provides Lang.NL) { NotificationsPage(host.stores.notifications, { _, _ -> }, {}, null, host.stores.push) }
            }
        }
        waitForIdle()
        Thread.sleep(500)
        waitForIdle()
        assertFalse(present(NotifyTags.STATUS), "no page until app-push answered")
        gate.complete(Unit)
        waitUntil(timeoutMillis = 10_000) { present(NotifyTags.APP_BLOCK) && present(NotifyTags.STATUS) }
    }

    // ---- this phone's page ----

    @Test
    fun `this phone's page has no test button while iOS refuses and says why`() = runDesktopComposeUiTest(393, 1800) {
        val phone = FakeDevicePush(permission = PushPermission.REFUSED)
        val writes = mutableListOf<String>()
        var store: dev.opencoach.mobile.state.AppPushStore? = null
        setContent {
            Host(accepted + mapOf("/api/notifications/devices" to onlyApp(enabled = false)), phone, writes, onHere) { h ->
                store = h.stores.push
                NotificationDevicePage(h.stores.notifications, "13", {}, h.stores.push)
            }
        }
        waitUntil(timeoutMillis = 10_000) { present(NotifyTags.APP_BLOCKED) }
        assertFalse(present(NotifyTags.TEST))
        assertTrue(has("Je iPhone houdt meldingen van deze app tegen."))
        // The switch can't help here and is not live; the button leads to the iOS settings.
        onNodeWithTag(NotifyTags.RECEIVE).performClick()
        waitForIdle()
        assertTrue(synchronized(writes) { writes.none { it.startsWith("PATCH") } }, "the switch saves nothing while iOS refuses")
        onNodeWithTag(NotifyTags.APP_BUTTON).performClick()
        assertEquals(1, phone.settingsOpened)
        // Coming back does not start an attempt that would replace the row this page shows.
        phone.permission = PushPermission.ALLOWED
        store?.onForeground()
        waitForIdle()
        Thread.sleep(500)
        waitForIdle()
        assertTrue(synchronized(writes) { writes.none { it.startsWith("POST /api/notifications/devices ") } }, "no attempt from this page")
    }

    @Test
    fun `this phone's page has the test button while it works`() = runDesktopComposeUiTest(393, 1800) {
        setContent {
            Host(mapOf("/api/notifications/devices" to onlyApp()), FakeDevicePush(permission = PushPermission.ALLOWED), prefs = onHere) { h ->
                NotificationDevicePage(h.stores.notifications, "13", {}, h.stores.push)
            }
        }
        waitUntil(timeoutMillis = 10_000) { present(NotifyTags.TEST) }
        assertFalse(present(NotifyTags.APP_BLOCKED))
    }

    @Test
    fun `removing this phone says what stops and forgets the keys after the delete`() = runDesktopComposeUiTest(393, 1800) {
        val phone = FakeDevicePush(permission = PushPermission.ALLOWED)
        val writes = mutableListOf<String>()
        var back = 0
        setContent {
            Host(mapOf("/api/notifications/devices" to onlyApp(), "DELETE /api/notifications/devices/13" to "204 "), phone, writes, onHere) { h ->
                NotificationDevicePage(h.stores.notifications, "13", { back++ }, h.stores.push)
            }
        }
        waitUntil(timeoutMillis = 10_000) { present(NotifyTags.REMOVE) }
        onNodeWithText("Verwijderen", useUnmergedTree = true).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { has("Deze app krijgt geen meldingen meer.") }
        assertEquals(0, phone.forgets, "nothing is forgotten before the confirm")
        onNodeWithTag("confirm-verb").performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { back == 1 }
        assertEquals(1, phone.forgets, "the keys go after the DELETE answered")
        assertTrue(synchronized(writes) { writes.any { it.startsWith("DELETE /api/notifications/devices/13") } })
    }

    // ---- Account ----

    @Test
    fun `Account says the notifications turn off at logout only while they are on here`() = runDesktopComposeUiTest(393, 1800) {
        val sessionOn = """{"authEnabled":true,"authenticated":true,"user":{"username":"alex","role":"ADMIN"}}"""
        var on by androidx.compose.runtime.mutableStateOf(true)
        setContent {
            Host(mapOf("/api/auth/session" to sessionOn), FakeDevicePush(permission = PushPermission.ALLOWED), prefs = onHere) { h ->
                androidx.compose.runtime.LaunchedEffect(h) { h.auth.start() }
                AccountPage(h.auth, h.settings, h.stores.sync, { _, _ -> }, {}, null, if (on) h.stores.push else null)
            }
        }
        waitUntil(timeoutMillis = 10_000) { present(NotifyTags.APP_LOGOUT_NOTE) }
        assertTrue(has("Meldingen in deze app gaan uit als je uitlogt."))
        on = false
        waitForIdle()
        assertFalse(present(NotifyTags.APP_LOGOUT_NOTE))
    }

    // ---- Energie ----

    private val functionsOn = read("adr33-functions-all-on")
        .replace("\"energy\" : {\n    \"on\" : false,\n    \"why\" : null,\n    \"consent\" : \"NONE\"\n  }", "\"energy\" : {\n    \"on\" : true,\n    \"why\" : null,\n    \"consent\" : \"CURRENT\"\n  }")

    private fun androidx.compose.ui.test.ComposeUiTest.energy(phone: FakeDevicePush, prefs: Map<String, String>, routes: Map<String, String>, opened: MutableList<String>) {
        setContent {
            Host(
                mapOf(
                    "/api/functions" to functionsOn, "/api/energy/consent" to read("adr35-energy-consent-current"),
                    "/api/energy/settings" to """{"heartRateMedication":null,"threshold":25}""",
                ) + routes,
                phone, prefs = prefs,
            ) { h ->
                androidx.compose.runtime.LaunchedEffect(h) { h.stores.functions.onForeground() }
                CompositionLocalProvider(
                    LocalNativeNav provides null,
                    LocalNoGarmin provides remember(h) { NoGarminEnv(h.stores.functions, h.stores.manual) { _, _ -> } },
                ) { dev.opencoach.mobile.ui.screens.settings.EnergySettingsPage(h.stores, { page, _ -> opened += page }, {}) }
            }
        }
    }

    @Test
    fun `the Energie door stands under the switch while notifications are off here and opens Meldingen`() = runDesktopComposeUiTest(393, 1800) {
        val opened = mutableListOf<String>()
        energy(FakeDevicePush(permission = PushPermission.ALLOWED), emptyMap(), emptyMap(), opened)
        waitUntil(timeoutMillis = 10_000) { present(NotifyTags.ENERGY_DOOR) }
        assertTrue(has("Meldingen aanzetten op dit apparaat"))
        onNodeWithTag(NotifyTags.ENERGY_DOOR).performClick()
        assertEquals(listOf("notifications"), opened)
    }

    @Test
    fun `the Energie door is gone while notifications are on here`() = runDesktopComposeUiTest(393, 1800) {
        energy(FakeDevicePush(permission = PushPermission.ALLOWED), onHere, mapOf("/api/notifications/devices" to withApp()), mutableListOf())
        waitUntil(timeoutMillis = 10_000) { present(dev.opencoach.mobile.ui.screens.settings.EnergyTags.PUSH) }
        waitForIdle()
        Thread.sleep(500)
        waitForIdle()
        assertFalse(present(NotifyTags.ENERGY_DOOR))
    }

    @Test
    fun `Account without notifications on here has no note`() = runDesktopComposeUiTest(393, 1800) {
        val sessionOn = """{"authEnabled":true,"authenticated":true,"user":{"username":"alex","role":"ADMIN"}}"""
        setContent {
            Host(mapOf("/api/auth/session" to sessionOn), FakeDevicePush(permission = PushPermission.ALLOWED)) { h ->
                androidx.compose.runtime.LaunchedEffect(h) { h.auth.start() }
                AccountPage(h.auth, h.settings, h.stores.sync, { _, _ -> }, {}, null, h.stores.push)
            }
        }
        waitUntil(timeoutMillis = 10_000) { has("Uitloggen") }
        waitForIdle()
        assertFalse(present(NotifyTags.APP_LOGOUT_NOTE))
    }
}
