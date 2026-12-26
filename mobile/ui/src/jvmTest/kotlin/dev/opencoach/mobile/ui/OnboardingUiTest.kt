package dev.opencoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.OnboardingStep
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.forms
import dev.opencoach.mobile.i18n.noGarmin
import dev.opencoach.mobile.i18n.onboarding
import dev.opencoach.mobile.i18n.settingsWords
import androidx.compose.ui.test.performTextInput
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.ui.screens.onboarding.OnboardingStepScreen
import dev.opencoach.mobile.ui.screens.onboarding.OnboardingTags
import dev.opencoach.mobile.ui.screens.onboarding.StripTags
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.onChildAt
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * ADR 0033 O5 (design D94): the steps of the first-run flow as the shell hosts them. What each button writes, the one failure line and that the
 * person stays, the resume at every step, every exit (`LATER`, `DONE`), the three paths of step 1, and the reading order of step 3. The ADR's
 * contract fixtures, copied verbatim; the stores are the real ones over the fixture server.
 */
@OptIn(ExperimentalTestApi::class)
class OnboardingUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val nl = Lang.NL
    private val w = nl.onboarding

    private val allOn = read("adr33-functions-all-on")
    private val coachOff = read("adr33-functions-all-on-coach-off")
    private val unanswered = read("adr33-functions-pending-unanswered")
    private val pending = read("adr33-functions-pending")

    private fun at(step: String) = read(
        when (step) {
            "WELCOME" -> "adr33-onboarding-new"
            "GARMIN" -> "adr33-onboarding-step-garmin"
            "FUNCTIONS" -> "adr33-onboarding-functions"
            else -> "adr33-onboarding-step-coach"
        },
    )

    private fun SemanticsNodeInteractionsProvider.tagged(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun SemanticsNodeInteractionsProvider.has(text: String) = onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    /** The flow as the shell hosts it: the store's own step on screen, the store read once (the shell's start read). */
    private fun ComposeUiTest.flow(routes: Map<String, String>, writes: MutableList<String>, shown: (Boolean, OnboardingStep) -> Unit = { _, _ -> }) {
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, writes = writes))
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember { AppHost(settings, { api }, scope, todayDate = { "2026-12-05" }, minuteOfDay = { 12 * 60 }) }
            val stores = host.stores
            LaunchedEffect(stores) { stores.onboarding.read() }
            val step by stores.onboarding.step.collectAsState()
            val show by stores.onboarding.show.collectAsState()
            shown(show, step)
            GcTheme(regular = false, darkOverride = false) {
                CompositionLocalProvider(LocalLang provides nl, LocalNativeNav provides NativeNav({ _, _ -> }, {})) {
                    if (show) OnboardingStepScreen(stores, step)
                }
            }
        }
    }

    private fun ComposeUiTest.headingIs(step: OnboardingStep) {
        waitUntil(timeoutMillis = 5_000) { has(dev.opencoach.mobile.text.OnboardingText.title(step, nl)) }
    }

    private fun puts(writes: List<String>) = synchronized(writes) { writes.filter { it.startsWith("PUT /api/onboarding") } }
    private fun posts(writes: List<String>) = synchronized(writes) { writes.filter { it.startsWith("POST /api/onboarding/finish") } }

    // ---- writes and the failure line ----

    @Test
    fun `Beginnen writes step GARMIN first and then shows step 1`() = runDesktopComposeUiTest {
        val writes = mutableListOf<String>()
        flow(mapOf("/api/onboarding" to at("WELCOME"), "/api/functions" to unanswered, "PUT /api/onboarding" to at("GARMIN")), writes)
        headingIs(OnboardingStep.WELCOME)
        onNodeWithText(w["welcome.start"]).performClick()
        headingIs(OnboardingStep.GARMIN)
        assertEquals(1, puts(writes).size)
        assertTrue(puts(writes).single().contains("GARMIN"), "the written step: ${puts(writes)}")
    }

    @Test
    fun `A failed write keeps the person on Welkom with the one failure line`() = runDesktopComposeUiTest {
        val writes = mutableListOf<String>()
        flow(mapOf("/api/onboarding" to at("WELCOME"), "/api/functions" to unanswered, "PUT /api/onboarding" to "500 {\"code\":\"BOOM\"}"), writes)
        headingIs(OnboardingStep.WELCOME)
        onNodeWithText(w["welcome.start"]).performClick()
        waitUntil(timeoutMillis = 5_000) { tagged(OnboardingTags.FAILED) }
        assertTrue(has(w["fn.saveFailed"]))
        assertTrue(has(w["fn.retry"]))
        assertTrue(has(OnboardingStepTitles.welcome), "still on Welkom")
    }

    @Test
    fun `Later koppelen writes step FUNCTIONS`() = runDesktopComposeUiTest {
        val writes = mutableListOf<String>()
        flow(mapOf("/api/onboarding" to at("GARMIN"), "/api/functions" to pending, "PUT /api/onboarding" to at("FUNCTIONS")), writes)
        headingIs(OnboardingStep.GARMIN)
        waitUntil(timeoutMillis = 5_000) { has(w["garmin.later"]) }
        onNodeWithText(w["garmin.later"]).performClick()
        headingIs(OnboardingStep.FUNCTIONS)
        assertTrue(puts(writes).single().contains("FUNCTIONS"), "${puts(writes)}")
    }

    // ---- resume at every step ----

    @Test
    fun `A resume opens the flow at the stored step`() {
        for ((step, expected) in listOf("WELCOME" to OnboardingStep.WELCOME, "GARMIN" to OnboardingStep.GARMIN, "FUNCTIONS" to OnboardingStep.FUNCTIONS, "COACH" to OnboardingStep.COACH)) {
            runDesktopComposeUiTest {
                flow(mapOf("/api/onboarding" to at(step), "/api/functions" to allOn), mutableListOf())
                headingIs(expected)
            }
        }
    }

    // ---- finish from each exit ----

    @Test
    fun `Later on Welkom finishes with LATER and closes the flow`() = runDesktopComposeUiTest {
        val writes = mutableListOf<String>()
        var open = true
        flow(mapOf("/api/onboarding" to at("WELCOME"), "/api/functions" to unanswered, "POST /api/onboarding/finish" to read("adr33-onboarding-done")), writes) { show, _ -> open = show }
        headingIs(OnboardingStep.WELCOME)
        onNodeWithText(w["welcome.later"]).performClick()
        waitUntil(timeoutMillis = 5_000) { !open }
        assertTrue(posts(writes).single().contains("LATER"), "${posts(writes)}")
    }

    @Test
    fun `Zonder coach verder finishes with DONE and closes the flow`() = runDesktopComposeUiTest {
        val writes = mutableListOf<String>()
        var open = true
        val integrations = File(fixtures, "plan-integrations.json").readText().replace("\"enabled\": true }", "\"enabled\": false }")
        flow(
            mapOf("/api/onboarding" to at("COACH"), "/api/functions" to coachOff, "/api/integrations" to integrations, "POST /api/onboarding/finish" to read("adr33-onboarding-done")),
            writes,
        ) { show, _ -> open = show }
        headingIs(OnboardingStep.COACH)
        waitUntil(timeoutMillis = 5_000) { has(w["coach.without"]) }
        onNodeWithText(w["coach.without"]).performClick()
        waitUntil(timeoutMillis = 5_000) { !open }
        assertTrue(posts(writes).single().contains("DONE"), "${posts(writes)}")
    }

    @Test
    fun `A finish that answers show false after a resume with the coach on closes the flow`() = runDesktopComposeUiTest {
        val writes = mutableListOf<String>()
        var open = true
        flow(mapOf("/api/onboarding" to at("COACH"), "/api/functions" to allOn, "POST /api/onboarding/finish" to read("adr33-onboarding-done")), writes) { show, _ -> open = show }
        headingIs(OnboardingStep.COACH)
        waitUntil(timeoutMillis = 5_000) { has(w["coach.toToday"]) }
        onNodeWithText(w["coach.toToday"]).performClick()
        waitUntil(timeoutMillis = 5_000) { !open }
        assertTrue(posts(writes).single().contains("DONE"))
    }

    // ---- step 3 ----

    @Test
    fun `Step 3 after a resume with the coach on shows the done line and Kennismaken and no consent card`() = runDesktopComposeUiTest {
        flow(mapOf("/api/onboarding" to at("COACH"), "/api/functions" to allOn), mutableListOf())
        headingIs(OnboardingStep.COACH)
        waitUntil(timeoutMillis = 5_000) { has(w["coach.meet"]) }
        assertTrue(has(nl.plan["coach.onDone"]), "the done line")
        assertFalse(has(w["coach.without"]), "no consent card, no Zonder coach verder")
    }

    @Test
    fun `Step 3 reads the Primary before the quiet button`() = runDesktopComposeUiTest {
        val integrations = File(fixtures, "plan-integrations.json").readText().replace("\"enabled\": true }", "\"enabled\": false }")
        flow(mapOf("/api/onboarding" to at("COACH"), "/api/functions" to coachOff, "/api/integrations" to integrations), mutableListOf())
        headingIs(OnboardingStep.COACH)
        waitUntil(timeoutMillis = 5_000) { tagged(OnboardingTags.PRIMARY) && tagged(OnboardingTags.QUIET) }
        val primary = onNodeWithTag(OnboardingTags.PRIMARY, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
        val quiet = onNodeWithTag(OnboardingTags.QUIET, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
        assertTrue(primary < quiet, "the Primary ($primary) comes before the quiet button ($quiet)")
    }

    // ---- the three paths of step 1 ----

    @Test
    fun `Ja leads to the key form and Later koppelen goes on without a key`() = runDesktopComposeUiTest {
        val writes = mutableListOf<String>()
        flow(
            mapOf(
                "/api/onboarding" to at("GARMIN"), "/api/functions" to unanswered, "PUT /api/functions/garmin" to pending,
                "PUT /api/onboarding" to at("FUNCTIONS"),
            ),
            writes,
        )
        headingIs(OnboardingStep.GARMIN)
        waitUntil(timeoutMillis = 5_000) { tagged(OnboardingTags.ANSWER) }
        onNodeWithText(w["garmin.yes"]).performClick()
        waitUntil(timeoutMillis = 5_000) { has(w["garmin.connect"]) }
        assertTrue(writes.any { it.startsWith("PUT /api/functions/garmin") && it.contains("YES") }, "$writes")
        onNodeWithText(w["garmin.later"]).performClick()
        headingIs(OnboardingStep.FUNCTIONS)
    }

    @Test
    fun `Nee shows the no Garmin facts and Verder goes to step 2`() = runDesktopComposeUiTest {
        val writes = mutableListOf<String>()
        flow(
            mapOf(
                "/api/onboarding" to at("GARMIN"), "/api/functions" to unanswered, "PUT /api/functions/garmin" to read("adr33-functions-none"),
                "PUT /api/onboarding" to at("FUNCTIONS"),
            ),
            writes,
        )
        headingIs(OnboardingStep.GARMIN)
        waitUntil(timeoutMillis = 5_000) { tagged(OnboardingTags.ANSWER) }
        onNodeWithText(w["garmin.no"]).performClick()
        waitUntil(timeoutMillis = 5_000) { has(w["nogarmin.next"]) }
        assertTrue(writes.any { it.startsWith("PUT /api/functions/garmin") && it.contains("NO") }, "$writes")
        onNodeWithText(w["nogarmin.next"]).performClick()
        headingIs(OnboardingStep.FUNCTIONS)
    }

    // ---- the strip (E62) and Vandaag during the first sync ----

    private fun ComposeUiTest.stripNode() = onNodeWithTag(StripTags.STRIP, useUnmergedTree = true).onChildAt(0).fetchSemanticsNode()

    /** What assistive tech reads of the strip: line and sub (the Text nodes themselves are hidden from the tree). */
    private fun ComposeUiTest.spokenStrip() = stripNode().config[SemanticsProperties.ContentDescription].joinToString(" ")

    @Test
    fun `The strip announces its state sentence once and never the day count`() = runDesktopComposeUiTest {
        flow(mapOf("/api/onboarding" to at("FUNCTIONS"), "/api/functions" to allOn, "/api/sync/status" to read("adr33-sync-status-backfill-progress-known")), mutableListOf())
        headingIs(OnboardingStep.FUNCTIONS)
        waitUntil(timeoutMillis = 5_000) { tagged(StripTags.STRIP) }
        val node = stripNode()
        assertTrue(node.config.contains(SemanticsProperties.LiveRegion), "the known state is a live region")
        val spoken = node.config[SemanticsProperties.ContentDescription].joinToString(" ")
        assertFalse(spoken.any { it.isDigit() }, "the count is never announced: $spoken")
    }

    @Test
    fun `The strip while learning is not a live region`() = runDesktopComposeUiTest {
        flow(mapOf("/api/onboarding" to at("FUNCTIONS"), "/api/functions" to allOn, "/api/sync/status" to read("adr33-sync-status-backfill-progress-learning")), mutableListOf())
        headingIs(OnboardingStep.FUNCTIONS)
        waitUntil(timeoutMillis = 5_000) { tagged(StripTags.STRIP) }
        assertFalse(stripNode().config.contains(SemanticsProperties.LiveRegion), "the growing count does not announce")
    }

    @Test
    fun `A failed first sync offers the retry and shows the existing sync failure words and not the server error`() = runDesktopComposeUiTest {
        flow(mapOf("/api/onboarding" to at("FUNCTIONS"), "/api/functions" to allOn, "/api/sync/status" to read("adr33-sync-status-backfill-failed")), mutableListOf())
        headingIs(OnboardingStep.FUNCTIONS)
        waitUntil(timeoutMillis = 5_000) { tagged(StripTags.RETRY) }
        assertFalse(has("Garmin rejected the key (401)"), "lastRun.error is never shown")
        assertTrue(spokenStrip().contains(nl.settingsWords.syncFailed), "the existing sync failure words: ${spokenStrip()}")
        assertFalse(tagged(StripTags.CONNECT), "a failure without a key problem has the retry only")
    }

    @Test
    fun `A failed first sync with a rejected key says so and offers Koppelen and no retry`() = runDesktopComposeUiTest {
        val invalid = read("garmin-connection").replace("\"CONNECTED\"", "\"INVALID\"")
        flow(
            mapOf("/api/onboarding" to at("FUNCTIONS"), "/api/functions" to allOn, "/api/sync/status" to read("adr33-sync-status-backfill-failed"), "/api/garmin/connection" to invalid),
            mutableListOf(),
        )
        headingIs(OnboardingStep.FUNCTIONS)
        waitUntil(timeoutMillis = 5_000) { tagged(StripTags.CONNECT) }
        assertTrue(spokenStrip().contains(nl.forms["garmin.invalidKey"]), "the key's own words: ${spokenStrip()}")
        assertFalse(tagged(StripTags.RETRY), "retrying cannot help a rejected key")
    }

    @Test
    fun `The strip comes before the heading in steps 2 and 3`() {
        for (step in listOf("FUNCTIONS", "COACH")) {
            runDesktopComposeUiTest {
                flow(mapOf("/api/onboarding" to at(step), "/api/functions" to allOn, "/api/sync/status" to read("adr33-sync-status-backfill-progress-learning")), mutableListOf())
                waitUntil(timeoutMillis = 5_000) { tagged(StripTags.STRIP) && tagged(OnboardingTags.HEADING) }
                val strip = onNodeWithTag(StripTags.STRIP, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
                val heading = onNodeWithTag(OnboardingTags.HEADING, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
                assertTrue(strip < heading, "$step: the strip ($strip) sits above the heading ($heading)")
            }
        }
    }

    // ---- A1 / A2 / A3 / A6 / A8 ----

    @Test
    fun `The Ja Nee track stays after Nee and Ja writes YES again`() = runDesktopComposeUiTest {
        val writes = mutableListOf<String>()
        flow(mapOf("/api/onboarding" to at("GARMIN"), "/api/functions" to unanswered, "PUT /api/functions/garmin" to read("adr33-functions-none")), writes)
        headingIs(OnboardingStep.GARMIN)
        waitUntil(timeoutMillis = 5_000) { tagged(OnboardingTags.ANSWER) }
        onNodeWithText(w["garmin.no"]).performClick()
        waitUntil(timeoutMillis = 5_000) { has(w["nogarmin.next"]) }
        assertTrue(tagged(OnboardingTags.ANSWER), "the track is still there under Nee")
        onNodeWithText(w["garmin.yes"]).performClick()
        waitUntil(timeoutMillis = 5_000) { writes.count { it.startsWith("PUT /api/functions/garmin") } == 2 }
        assertTrue(writes.last { it.startsWith("PUT /api/functions/garmin") }.contains("YES"), "$writes")
    }

    @Test
    fun `The heading is the lede size`() = runDesktopComposeUiTest {
        flow(mapOf("/api/onboarding" to at("WELCOME"), "/api/functions" to unanswered), mutableListOf())
        headingIs(OnboardingStep.WELCOME)
        val h = onNodeWithTag(OnboardingTags.HEADING, useUnmergedTree = true).fetchSemanticsNode().size.height
        assertTrue(h >= 30, "the h1 is the lede size, not the body size: $h")
    }

    @Test
    fun `The Welkom list has no numerals`() = runDesktopComposeUiTest {
        flow(mapOf("/api/onboarding" to at("WELCOME"), "/api/functions" to unanswered), mutableListOf())
        headingIs(OnboardingStep.WELCOME)
        assertTrue(tagged(OnboardingTags.WELCOME_LIST))
        for (n in listOf("1", "2", "3")) assertTrue(onAllNodesWithText(n, useUnmergedTree = true).fetchSemanticsNodes().isEmpty(), "no numeral node $n")
    }

    @Test
    fun `A typed key is sent once and one sync follows and the field is empty afterwards`() = runDesktopComposeUiTest {
        val writes = mutableListOf<String>()
        flow(
            mapOf(
                "/api/onboarding" to at("GARMIN"), "/api/functions" to pending, "PUT /api/garmin/key" to read("garmin-connection"),
                "POST /api/sync" to "{\"result\":\"STARTED\"}", "/api/sync/status" to read("adr33-sync-status-backfill"),
            ),
            writes,
        )
        headingIs(OnboardingStep.GARMIN)
        waitUntil(timeoutMillis = 5_000) { has(w["garmin.connect"]) }
        onNode(androidx.compose.ui.test.hasSetTextAction()).performTextInput("synthetic-key-0000")
        onNodeWithText(w["garmin.connect"]).performClick()
        waitUntil(timeoutMillis = 5_000) { has(w["garmin.ok"]) }
        assertEquals(1, writes.count { it.startsWith("PUT /api/garmin/key") }, "$writes")
        waitUntil(timeoutMillis = 5_000) { writes.any { it.startsWith("POST /api/sync") } }
        assertEquals(1, writes.count { it.startsWith("POST /api/sync") }, "$writes")
        assertTrue(has(OnboardingStepTitles.garmin), "the heading is still step 1")
        assertFalse(has("synthetic-key-0000"), "the typed key is gone from the screen")
    }

    @Test
    fun `Step 2 says what is always on and the wide preview of a person without Garmin asks how they feel`() = runDesktopComposeUiTest(1200, 900) {
        flow(mapOf("/api/onboarding" to at("FUNCTIONS"), "/api/functions" to read("adr33-functions-none")), mutableListOf())
        headingIs(OnboardingStep.FUNCTIONS)
        waitUntil(timeoutMillis = 5_000) { tagged(OnboardingTags.ALWAYS) && tagged(OnboardingTags.ASK) }
        assertTrue(has(w["fn.always"]))
        assertTrue(has(nl.noGarmin["nog.ask.s1"]))
    }

    @Test
    fun `Vandaag during the first sync says the first advice is coming and the coach is reading`() = runDesktopComposeUiTest(393, 1400) {
        dev.opencoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
        val routes = mapOf(
            "/api/onboarding" to read("adr33-onboarding-done"), "/api/functions" to allOn, "/api/sync/status" to read("adr33-sync-status-backfill"),
            "/api/home" to read("adr33-home-first-sync"),
        )
        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr33-status-first-sync", routes = routes))
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember { AppHost(settings, { api }, scope, initialAuth = dev.opencoach.mobile.state.AuthState.Ready, todayDate = { "2026-12-05" }, minuteOfDay = { 12 * 60 }) }
            App(settings, apiFor = { api }, host = host, darkOverride = false, todayDate = { "2026-12-05" })
        }
        waitUntil(timeoutMillis = 10_000) { has(w["today.first"]) }
        assertTrue(has(w["today.waitDeck"]) || has(w["today.firstDeck"]) || has(w["today.coachReading"]), "the deck or the coach line")
        waitUntil(timeoutMillis = 10_000) { tagged(StripTags.STRIP) }
        assertFalse(has(w["strip.retry"]), "nothing to fetch while the first sync runs: no Nu ophalen")
        assertFalse(has(nl.forms["garmin.hintLink"]), "no Garmin Connect hint during the first sync")
    }

    /** The wide flow's preview (ADR 0048 R21) with NOTHING having read the week: the answer of `/api/week` is [week] (null = the plan fixture). */
    private fun ComposeUiTest.widePreview(week: String?, seen: MutableList<String>) {
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
        val routes = mapOf("/api/onboarding" to at("FUNCTIONS"), "/api/functions" to allOn) + (week?.let { mapOf("/api/week" to it) } ?: emptyMap())
        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, seen = seen))
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember { AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 }) }
            val stores = host.stores
            LaunchedEffect(stores) { stores.onboarding.read() }
            val step by stores.onboarding.step.collectAsState()
            val show by stores.onboarding.show.collectAsState()
            GcTheme(regular = true, darkOverride = false) {
                CompositionLocalProvider(LocalLang provides nl, LocalNativeNav provides NativeNav({ _, _ -> }, {})) {
                    if (show) OnboardingStepScreen(stores, step)
                }
            }
        }
    }

    @Test
    fun `The wide preview reads the unread week once and draws the served plan row of today`() = runDesktopComposeUiTest(1200, 900) {
        val seen = mutableListOf<String>()
        widePreview(week = null, seen = seen)
        waitUntil(timeoutMillis = 5_000) { tagged(OnboardingTags.PLANNED) }
        assertFalse(tagged(OnboardingTags.EXAMPLE), "a real row replaces the example")
        waitForIdle()
        assertEquals(1, synchronized(seen) { seen.count { it == "/api/week" } }, "one read of the week: $seen")
    }

    @Test
    fun `The wide preview whose week read fails keeps the example`() = runDesktopComposeUiTest(1200, 900) {
        val seen = mutableListOf<String>()
        widePreview(week = "500 {\"code\":\"BOOM\"}", seen = seen)
        waitUntil(timeoutMillis = 5_000) { synchronized(seen) { seen.any { it == "/api/week" } } }
        waitForIdle()
        assertTrue(tagged(OnboardingTags.EXAMPLE), "no plan read: the named example")
        assertFalse(tagged(OnboardingTags.PLANNED))
    }

    /** Vandaag on the first-sync status, the sync answering [sync] (ADR 0048 R22). [lastSyncedAt] replaces the status's null. */
    private fun ComposeUiTest.firstFetch(sync: String, lastSyncedAt: String? = null) {
        dev.opencoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
        val routes = mapOf(
            "/api/onboarding" to read("adr33-onboarding-done"), "/api/functions" to allOn, "/api/sync/status" to sync,
            "/api/home" to read("adr33-home-first-sync"),
        )
        val status = lastSyncedAt?.let { read("adr33-status-first-sync").replace("\"lastSyncedAt\" : null", "\"lastSyncedAt\" : \"$it\"") }
        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr33-status-first-sync", routes = routes + (status?.let { mapOf("/api/status" to it) } ?: emptyMap())))
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember { AppHost(settings, { api }, scope, initialAuth = dev.opencoach.mobile.state.AuthState.Ready, todayDate = { "2026-12-05" }, minuteOfDay = { 12 * 60 }) }
            App(settings, apiFor = { api }, host = host, darkOverride = false, todayDate = { "2026-12-05" })
        }
    }

    private val idleSync get() = read("adr33-sync-status-backfill-progress-start").replace("\"active\" : true", "\"active\" : false")

    @Test
    fun `Vandaag before the first fetch with the sync not running shows the waiting strip with Nu ophalen and no pending block`() = runDesktopComposeUiTest(393, 1400) {
        firstFetch(idleSync)
        waitUntil(timeoutMillis = 10_000) { tagged(StripTags.STRIP) }
        waitUntil(timeoutMillis = 5_000) { tagged(StripTags.RETRY) }
        assertTrue(spokenStripOf().contains(w["strip.waiting"]), "the waiting sentence: ${spokenStripOf()}")
        assertFalse(tagged(StripTags.TICKS), "no day count before anything is fetched")
        assertFalse(tagged(dev.opencoach.mobile.ui.screens.today.TodayTags.NIGHT_PENDING), "the verdict does not offer a second Nu ophalen")
        assertEquals(1, onAllNodesWithText(w["strip.retry"], useUnmergedTree = true).fetchSemanticsNodes().size, "one Nu ophalen on the page: the strip's")
    }

    // ADR 0048 R22: also with the strip in its failed form (a first run that failed) the page holds one fetch button.
    @Test
    fun `Vandaag before the first fetch with a failed first run has one Nu ophalen`() = runDesktopComposeUiTest(393, 1400) {
        firstFetch(read("adr33-sync-status-backfill-failed").replace("\"active\" : true", "\"active\" : false"))
        waitUntil(timeoutMillis = 10_000) { tagged(StripTags.RETRY) }
        waitForIdle()
        assertFalse(tagged(dev.opencoach.mobile.ui.screens.today.TodayTags.NIGHT_PENDING), "the verdict does not offer a second Nu ophalen")
        assertEquals(1, onAllNodesWithText(w["strip.retry"], useUnmergedTree = true).fetchSemanticsNodes().size, "one Nu ophalen on the page: the strip's")
    }

    @Test
    fun `Vandaag with a fetched status shows no waiting strip`() = runDesktopComposeUiTest(393, 1400) {
        firstFetch(idleSync, lastSyncedAt = "2026-12-05T08:00:00Z")
        waitUntil(timeoutMillis = 10_000) { has(w["today.first"]) || tagged(dev.opencoach.mobile.ui.screens.today.TodayTags.CHECK_STATUS) || tagged(dev.opencoach.mobile.ui.screens.today.TodayTags.ENERGY) }
        waitForIdle()
        assertFalse(spokenStripOrEmpty().contains(w["strip.waiting"]), "a status that was fetched never waits")
    }

    private fun ComposeUiTest.spokenStripOf() = onNodeWithTag(StripTags.STRIP, useUnmergedTree = true).onChildAt(0).fetchSemanticsNode().config[SemanticsProperties.ContentDescription].joinToString(" ")

    private fun ComposeUiTest.spokenStripOrEmpty() = if (tagged(StripTags.STRIP)) spokenStripOf() else ""

    /** Words the tests compare against. */
    private object OnboardingStepTitles {
        val welcome = dev.opencoach.mobile.text.OnboardingText.title(OnboardingStep.WELCOME, Lang.NL)
        val garmin = dev.opencoach.mobile.text.OnboardingText.title(OnboardingStep.GARMIN, Lang.NL)
    }
}
