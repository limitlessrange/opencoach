package dev.opencoach.mobile.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.ui.screens.settings.NotificationDevicePage
import dev.opencoach.mobile.ui.screens.settings.NotificationWeighPage
import dev.opencoach.mobile.ui.screens.settings.NotificationsGroup
import dev.opencoach.mobile.ui.screens.settings.NotificationsPage
import dev.opencoach.mobile.ui.screens.settings.NotifyTags
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Instellingen › Meldingen in the app (ADR 0031, design D79): the root row, the page with its status, hint, devices, types, quiet hours,
 * pauses, cap, details and Alles uit; every control saves on its own and a failed save says "Niet opgeslagen." and puts the control back;
 * the device page tests, switches and removes; the weigh picker. Synthetic fixtures (`notify-*.json`). Part of `jvmTest`.
 */
@OptIn(ExperimentalTestApi::class)
class NotificationsUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val settings = read("notify-settings")
    private val devices = read("notify-devices")
    private fun failing(status: Int) = """$status {"code":"BOOM"}"""

    @Composable
    private fun Host(routes: Map<String, String>, writes: MutableList<String>, lang: Lang = Lang.NL, content: @Composable (AppHost) -> Unit) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val s = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to lang.code)))
            val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, writes = writes))
            AppHost(s, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 })
        }
        GcTheme(regular = false, darkOverride = false) {
            CompositionLocalProvider(LocalLang provides lang) { content(host) }
        }
    }

    /** #293: the words of every radio row that is selected (never a typed check mark in them), read from the semantics tree. */
    private fun SemanticsNodeInteractionsProvider.chosenRows(): List<String> =
        onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton) and SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
            .fetchSemanticsNodes().map { it.config[SemanticsProperties.ContentDescription].joinToString(", ") }

    private fun SemanticsNodeInteractionsProvider.has(text: String) = onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun synced(writes: List<String>, prefix: String) = synchronized(writes) { writes.filter { it.startsWith(prefix) } }

    private fun toggleState(node: androidx.compose.ui.test.SemanticsNodeInteraction) = node.fetchSemanticsNode().config.getOrNull(SemanticsProperties.ToggleableState)

    private val weekRow = "Je week. Zondagavond, als je die week getraind hebt."

    // ---- the root row ----

    @Test
    fun `the Instellingen root row says Aan while a device is on and opens the page`() = runDesktopComposeUiTest(393, 852) {
        val opened = mutableListOf<Pair<String, String>>()
        setContent { Host(emptyMap(), mutableListOf()) { h -> Column { NotificationsGroup(h.stores.notifications) { page, arg -> opened += page to arg } } } }
        waitUntil(timeoutMillis = 10_000) { has("Aan") }
        onNodeWithContentDescription("Meldingen, Aan").performClick()
        assertEquals(listOf("notifications" to ""), opened)
    }

    @Test
    fun `the root row says Alles uit as Uit when the master switch is off`() = runDesktopComposeUiTest(393, 852) {
        setContent { Host(mapOf("/api/notifications/settings" to settings.replace("\"enabled\": true", "\"enabled\": false")), mutableListOf()) { h -> Column { NotificationsGroup(h.stores.notifications) { _, _ -> } } } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithContentDescription("Meldingen, Uit").fetchSemanticsNodes().isNotEmpty() }
    }

    // ---- the page ----

    @Test
    fun `the page shows the status the one hint line the devices and the types`() = runDesktopComposeUiTest(393, 3200) {
        setContent { Host(emptyMap(), mutableListOf()) { h -> NotificationsPage(h.stores.notifications, { _, _ -> }, {}) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(NotifyTags.STATUS).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(has("Aan op 1 apparaat."), "the status line")
        assertFalse(has("Deze app kan nog geen meldingen ontvangen."), "the hint line is gone (ADR 0050 A1)")
        assertFalse(has("Meldingen aanzetten"), "no block without the push store")
        assertTrue(has("Naar deze app gaan ze eerst langs OpenCoach en Cloudflare"), "the second privacy paragraph")
        assertTrue(has("iPhone · beginscherm") && has("Mac · Safari"), "both devices")
        assertTrue(has("Toegevoegd 1 dec"), "the added date")
        assertTrue(has("De laatste melding kwam niet aan"), "the failing device says so")
        assertTrue(has("Elke week") && !has("Elke week ·"), "T2's value is the cadence alone without a plan (R-1: no weigh day)")
        assertTrue(has("Een herinnering als je een tijd niet gewogen bent."), "T2's sub line without a plan")
        assertTrue(has("Nooit in een melding:"), "the never line, always shown")
        assertTrue(has("Meldingen gaan versleuteld"), "the privacy line")
    }

    @Test
    fun `the page is in English when the app is`() = runDesktopComposeUiTest(393, 3200) {
        setContent { Host(emptyMap(), mutableListOf(), Lang.EN) { h -> NotificationsPage(h.stores.notifications, { _, _ -> }, {}) } }
        waitUntil(timeoutMillis = 10_000) { has("On for 1 device.") }
        assertTrue(has("Every week") && !has("Every week ·") && has("Turn everything off"))
    }

    @Test
    fun `a failed read shows the load error and Probeer opnieuw reads again`() = runDesktopComposeUiTest(393, 852) {
        val seen = mutableListOf<String>()
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember {
                val s = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
                val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = mapOf("/api/notifications/settings" to failing(500)), seen = seen))
                AppHost(s, { api }, scope, todayDate = { "2026-12-01" })
            }
            GcTheme(regular = false, darkOverride = false) { CompositionLocalProvider(LocalLang provides Lang.NL) { NotificationsPage(host.stores.notifications, { _, _ -> }, {}) } }
        }
        waitUntil(timeoutMillis = 10_000) { has("Je meldingen konden niet geladen worden.") }
        val before = synchronized(seen) { seen.count { it == "/api/notifications/settings" } }
        onNodeWithTag(NotifyTags.RETRY).performClick()
        waitUntil(timeoutMillis = 10_000) { synchronized(seen) { seen.count { it == "/api/notifications/settings" } } > before }
    }

    @Test
    fun `a type toggle saves on its own`() = runDesktopComposeUiTest(393, 3200) {
        val writes = mutableListOf<String>()
        val answer = settings.replace("\"week\": false", "\"week\": true")
        setContent { Host(mapOf("PUT /api/notifications/settings" to answer), writes) { h -> NotificationsPage(h.stores.notifications, { _, _ -> }, {}) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(NotifyTags.TYPE_PREFIX + "T5").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(ToggleableState.Off, toggleState(onNodeWithContentDescription(weekRow)))
        onNodeWithTag(NotifyTags.TYPE_PREFIX + "T5").performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { synced(writes, "PUT /api/notifications/settings").isNotEmpty() }
        assertTrue(synced(writes, "PUT /api/notifications/settings").single().contains("\"week\":true"))
        assertEquals(ToggleableState.On, toggleState(onNodeWithContentDescription(weekRow)))
    }

    @Test
    fun `a failed save puts the control back and says Niet opgeslagen`() = runDesktopComposeUiTest(393, 3200) {
        val writes = mutableListOf<String>()
        setContent { Host(mapOf("PUT /api/notifications/settings" to failing(500)), writes) { h -> NotificationsPage(h.stores.notifications, { _, _ -> }, {}) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(NotifyTags.TYPE_PREFIX + "T5").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag(NotifyTags.TYPE_PREFIX + "T5").performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { has("Niet opgeslagen.") }
        assertEquals(ToggleableState.Off, toggleState(onNodeWithContentDescription(weekRow)), "back to what it was")
    }

    @Test
    fun `Alles uit sends enabled false and then reads Alles weer aan`() = runDesktopComposeUiTest(393, 3200) {
        val writes = mutableListOf<String>()
        setContent { Host(mapOf("PUT /api/notifications/settings" to settings.replace("\"enabled\": true", "\"enabled\": false")), writes) { h -> NotificationsPage(h.stores.notifications, { _, _ -> }, {}) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(NotifyTags.ALL_OFF).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag(NotifyTags.ALL_OFF).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { synced(writes, "PUT /api/notifications/settings").isNotEmpty() }
        assertTrue(synced(writes, "PUT /api/notifications/settings").single().contains("\"enabled\":false"))
        waitUntil(timeoutMillis = 10_000) { has("Alles staat uit.") }
        assertTrue(has("Alles weer aan"), "the same button undoes it")
    }

    @Test
    fun `the quiet hours stepper saves the new time after the last tap`() = runDesktopComposeUiTest(393, 3200) {
        val writes = mutableListOf<String>()
        setContent { Host(mapOf("PUT /api/notifications/settings" to settings.replace("21:30", "21:45")), writes) { h -> NotificationsPage(h.stores.notifications, { _, _ -> }, {}) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithContentDescription("Van").fetchSemanticsNodes().isNotEmpty() }
        // #89: the stepper is one adjustable node; a swipe up (SetProgress above the current value) is one step.
        onNodeWithContentDescription("Van").performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(2f) }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithContentDescription("Van").fetchSemanticsNodes().firstOrNull()?.config?.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.StateDescription) == "21 uur 45" } // the screen follows the step at once
        waitUntil(timeoutMillis = 10_000) { synced(writes, "PUT /api/notifications/settings").isNotEmpty() }
        assertTrue(synced(writes, "PUT /api/notifications/settings").single().contains("\"quietFrom\":\"21:45\""))
    }

    @Test
    fun `the pause rows name the exact end and a tap posts the choice`() = runDesktopComposeUiTest(393, 3200) {
        val writes = mutableListOf<String>()
        val until = "2099-12-09T06:00:00Z"
        setContent {
            Host(mapOf("POST /api/notifications/pause" to settings.replace("\"pausedUntil\": null", "\"pausedUntil\": \"$until\"")), writes) { h ->
                NotificationsPage(h.stores.notifications, { _, _ -> }, {})
            }
        }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(NotifyTags.PAUSE_WEEK).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(has("Stil tot morgenochtend") && has("Pauze 7 dagen"))
        assertTrue(has("Tot "), "each row names its end")
        onNodeWithTag(NotifyTags.PAUSE_WEEK).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { synced(writes, "POST /api/notifications/pause").isNotEmpty() }
        assertTrue(synced(writes, "POST /api/notifications/pause").single().endsWith("{\"until\":\"7d\"}"))
        waitUntil(timeoutMillis = 10_000) { has("Hervatten") }
        assertFalse(has("Pauze 7 dagen"), "during a pause the two rows give way to Hervatten")
    }

    @Test
    fun `the daily cap saves from the segmented control`() = runDesktopComposeUiTest(393, 3200) {
        val writes = mutableListOf<String>()
        setContent { Host(mapOf("PUT /api/notifications/settings" to settings.replace("\"dailyCap\": 2", "\"dailyCap\": 3")), writes) { h -> NotificationsPage(h.stores.notifications, { _, _ -> }, {}) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(NotifyTags.CAP_PREFIX + "group").fetchSemanticsNodes().isNotEmpty() }
        onNode(hasText("3") and hasAnyAncestor(hasTestTag(NotifyTags.CAP_PREFIX + "group")), useUnmergedTree = true).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { synced(writes, "PUT /api/notifications/settings").isNotEmpty() }
        assertTrue(synced(writes, "PUT /api/notifications/settings").single().contains("\"dailyCap\":3"))
    }

    @Test
    fun `the details switch saves on its own`() = runDesktopComposeUiTest(393, 3200) {
        val writes = mutableListOf<String>()
        setContent { Host(mapOf("PUT /api/notifications/settings" to settings.replace("\"details\": false", "\"details\": true")), writes) { h -> NotificationsPage(h.stores.notifications, { _, _ -> }, {}) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(NotifyTags.DETAILS).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag(NotifyTags.DETAILS).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { synced(writes, "PUT /api/notifications/settings").isNotEmpty() }
        assertTrue(synced(writes, "PUT /api/notifications/settings").single().contains("\"details\":true"))
    }

    // ---- a device ----

    @Test
    fun `a device row opens its page`() = runDesktopComposeUiTest(393, 3200) {
        val opened = mutableListOf<Pair<String, String>>()
        setContent { Host(emptyMap(), mutableListOf()) { h -> NotificationsPage(h.stores.notifications, { p, a -> opened += p to a }, {}) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(NotifyTags.DEVICE_PREFIX + "12").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag(NotifyTags.DEVICE_PREFIX + "12").performScrollTo().performClick()
        assertEquals(listOf("notifications-device" to "12"), opened)
    }

    @Test
    fun `the device page sends a test and says what happened`() = runDesktopComposeUiTest(393, 1400) {
        val writes = mutableListOf<String>()
        setContent { Host(mapOf("POST /api/notifications/devices/11/test" to """{"ok":true,"status":201,"reason":null}"""), writes) { h -> NotificationDevicePage(h.stores.notifications, "11", {}) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(NotifyTags.TEST).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag(NotifyTags.TEST).performClick()
        waitUntil(timeoutMillis = 10_000) { has("Verstuurd. Niets gezien na een minuut?") }
        assertEquals(1, synced(writes, "POST /api/notifications/devices/11/test").size)
    }

    @Test
    fun `a refused test shows the push service's status and reason`() = runDesktopComposeUiTest(393, 1400) {
        setContent { Host(mapOf("POST /api/notifications/devices/11/test" to """{"ok":false,"status":403,"reason":"BadJwtToken"}"""), mutableListOf()) { h -> NotificationDevicePage(h.stores.notifications, "11", {}) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(NotifyTags.TEST).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag(NotifyTags.TEST).performClick()
        waitUntil(timeoutMillis = 10_000) { has("De meldingendienst weigerde de melding (403): BadJwtToken") }
    }

    @Test
    fun `a device that is off has no test button`() = runDesktopComposeUiTest(393, 1400) {
        setContent { Host(emptyMap(), mutableListOf()) { h -> NotificationDevicePage(h.stores.notifications, "12", {}) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(NotifyTags.RECEIVE).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodesWithTag(NotifyTags.TEST).fetchSemanticsNodes().isEmpty())
        assertTrue(has("Toegevoegd 2 dec"))
        assertTrue(has("De laatste melding kwam niet aan"), "a device the server turned off says why (ADR 0031 A3.3)")
    }

    @Test
    fun `a device that works says nothing about a failure`() = runDesktopComposeUiTest(393, 1400) {
        setContent { Host(emptyMap(), mutableListOf()) { h -> NotificationDevicePage(h.stores.notifications, "11", {}) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(NotifyTags.RECEIVE).fetchSemanticsNodes().isNotEmpty() }
        assertFalse(has("De laatste melding kwam niet aan"))
    }

    @Test
    fun `the weigh picker lists the suggested cadence first`() = runDesktopComposeUiTest(393, 1800) {
        setContent { Host(mapOf("/api/notifications/settings" to settings.replace("\"suggestedWeighCadence\": \"WEEKLY\"", "\"suggestedWeighCadence\": \"BIWEEKLY\"")), mutableListOf()) { h -> NotificationWeighPage(h.stores.notifications, { _, _ -> }, {}) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(NotifyTags.CADENCE_PREFIX + "BIWEEKLY").fetchSemanticsNodes().isNotEmpty() }
        val biweekly = onNodeWithTag(NotifyTags.CADENCE_PREFIX + "BIWEEKLY").fetchSemanticsNode().boundsInRoot.top
        val weekly = onNodeWithTag(NotifyTags.CADENCE_PREFIX + "WEEKLY").fetchSemanticsNode().boundsInRoot.top
        assertTrue(biweekly < weekly, "BIWEEKLY above WEEKLY: $biweekly vs $weekly")
    }

    @Test
    fun `the device switch sends PATCH enabled`() = runDesktopComposeUiTest(393, 1400) {
        val writes = mutableListOf<String>()
        setContent { Host(mapOf("PATCH /api/notifications/devices/12" to "{}"), writes) { h -> NotificationDevicePage(h.stores.notifications, "12", {}) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(NotifyTags.RECEIVE).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag(NotifyTags.RECEIVE).performClick()
        waitUntil(timeoutMillis = 10_000) { synced(writes, "PATCH /api/notifications/devices/12").isNotEmpty() }
        assertTrue(synced(writes, "PATCH /api/notifications/devices/12").single().endsWith("{\"enabled\":true}"))
    }

    @Test
    fun `removing a device asks first and then deletes it and goes back`() = runDesktopComposeUiTest(393, 1400) {
        val writes = mutableListOf<String>()
        var back = 0
        setContent { Host(mapOf("DELETE /api/notifications/devices/11" to "204 "), writes) { h -> NotificationDevicePage(h.stores.notifications, "11", { back++ }) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(NotifyTags.REMOVE).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Verwijderen", useUnmergedTree = true).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { has("iPhone · beginscherm verwijderen?") }
        assertTrue(synced(writes, "DELETE").isEmpty(), "nothing is deleted before the confirm")
        assertTrue(has("Dit apparaat krijgt geen meldingen meer."), "the consequence is named")
        // The card sits above the set-apart verb, so its verb is the first "Verwijderen" on the page.
        onAllNodesWithText("Verwijderen", useUnmergedTree = true)[0].performClick()
        waitUntil(timeoutMillis = 10_000) { synced(writes, "DELETE /api/notifications/devices/11").isNotEmpty() }
        waitUntil(timeoutMillis = 10_000) { back > 0 }
    }

    // ---- T2's picker ----

    @Test
    fun `without weigh days the picker lists the cadences and a Weegdagen door and saves a choice`() = runDesktopComposeUiTest(393, 1800) {
        val writes = mutableListOf<String>()
        val opened = mutableListOf<Pair<String, String>>()
        setContent { Host(mapOf("PUT /api/notifications/settings" to settings.replace("\"WEEKLY\"", "\"BIWEEKLY\"")), writes) { h -> NotificationWeighPage(h.stores.notifications, { p, a -> opened += p to a }, {}) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(NotifyTags.CADENCE_PREFIX + "BIWEEKLY").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(has("Elke week") && has("Elke 2 weken"))
        assertFalse(has("maandag") || has("Geen vaste dag."), "the weigh day list is retired (R-1)")
        assertTrue(has("Je gewicht staat nooit in een melding."))
        assertEquals(listOf("Elke week"), chosenRows(), "the chosen cadence is the one selected radio row, spoken without a typed check")
        // The Weegdagen door: "Geen vaste dagen" until days are set, and it opens the profile form at the picker (D80 section 1).
        onNodeWithTag(NotifyTags.WEIGH_DAYS).performClick()
        assertEquals(listOf("coach-edit" to "weighDays"), opened)
        assertTrue(has("Weegdagen") && has("Geen vaste dagen"))
        onNodeWithTag(NotifyTags.CADENCE_PREFIX + "BIWEEKLY").performClick()
        waitUntil(timeoutMillis = 10_000) { synced(writes, "PUT /api/notifications/settings").isNotEmpty() }
        assertTrue(synced(writes, "PUT /api/notifications/settings").single().contains("\"weighCadence\":\"BIWEEKLY\""))
    }

    @Test
    fun `without weigh days Uit still lists the cadences`() = runDesktopComposeUiTest(393, 1800) {
        setContent { Host(mapOf("/api/notifications/settings" to settings.replace("\"WEEKLY\"", "\"OFF\"")), mutableListOf()) { h -> NotificationWeighPage(h.stores.notifications, { _, _ -> }, {}) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(NotifyTags.CADENCE_PREFIX + "OFF").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(listOf("Uit"), chosenRows())
    }

    @Test
    fun `with weigh days the page is one list Op je weegdagen and Uit plus the Weegdagen door`() = runDesktopComposeUiTest(393, 1800) {
        val writes = mutableListOf<String>()
        val opened = mutableListOf<Pair<String, String>>()
        val off = read("notify-settings-plan").replace("\"weighCadence\": \"WEEKLY\"", "\"weighCadence\": \"OFF\"")
        setContent { Host(mapOf("/api/notifications/settings" to read("notify-settings-plan"), "PUT /api/notifications/settings" to off), writes) { h -> NotificationWeighPage(h.stores.notifications, { p, a -> opened += p to a }, {}) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(NotifyTags.PLAN).fetchSemanticsNodes().isNotEmpty() }
        assertFalse(has("Elke week") || has("Elke 2 weken"), "the cadence list is gone while days are set")
        assertEquals(listOf("Op je weegdagen"), chosenRows(), "the plan row is chosen while T2 is on")
        assertTrue(has("Ma, wo, vr"), "the door's value")
        assertTrue(has("Je weegdagen staan ook in je week. Je gewicht staat nooit in een melding."))
        onNodeWithTag(NotifyTags.WEIGH_DAYS).performClick()
        assertEquals(listOf("coach-edit" to "weighDays"), opened)
        onNodeWithTag(NotifyTags.PLAN_OFF).performClick()
        waitUntil(timeoutMillis = 10_000) { synced(writes, "PUT /api/notifications/settings").isNotEmpty() }
        val sent = synced(writes, "PUT /api/notifications/settings").single()
        assertTrue(sent.contains("\"weighCadence\":\"OFF\"") && !sent.contains("weighDays"), sent)
    }

    @Test
    fun `with weigh days and T2 off Uit is the chosen row`() = runDesktopComposeUiTest(393, 1800) {
        val off = read("notify-settings-plan").replace("\"weighCadence\": \"WEEKLY\"", "\"weighCadence\": \"OFF\"")
        setContent { Host(mapOf("/api/notifications/settings" to off), mutableListOf()) { h -> NotificationWeighPage(h.stores.notifications, { _, _ -> }, {}) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(NotifyTags.PLAN).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(listOf("Uit"), chosenRows(), "Uit is chosen and the plan row is not")
    }

    @Test
    fun `the Meldingen row reads Op je weegdagen with the days and its plan sub line`() = runDesktopComposeUiTest(393, 3200) {
        setContent { Host(mapOf("/api/notifications/settings" to read("notify-settings-plan")), mutableListOf()) { h -> NotificationsPage(h.stores.notifications, { _, _ -> }, {}) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(NotifyTags.WEIGH_ROW).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(has("Op je weegdagen${Char(0xA0)}· Ma, wo, vr"), "T2's value")
        assertTrue(has("Op je weegdagen 's ochtends, als je die dag nog niet gewogen bent."), "T2's plan sub line")
        assertFalse(has("Een herinnering als je een tijd niet gewogen bent."))
    }
}
