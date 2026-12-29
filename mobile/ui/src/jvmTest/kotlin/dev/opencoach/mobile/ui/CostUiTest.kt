package dev.opencoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.cost
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.ui.components.placeholderTag
import dev.opencoach.mobile.ui.components.prefixTag
import dev.opencoach.mobile.ui.screens.settings.CoachSettingsPage
import dev.opencoach.mobile.ui.screens.settings.CostTags
import dev.opencoach.mobile.ui.screens.settings.ModelFormPage
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * ADR 0043 section 7 and C18 on the pages: the Kosten row of Taalmodel in each state (where it sits, what it says and what a screen reader
 * says), the price group and the live estimate of the form (where they sit, what they say, aligned with the hints, quiet on failure).
 * Part of `jvmTest`; never delete it.
 */
@OptIn(ExperimentalTestApi::class)
class CostUiTest {
    private val nl = Lang.NL
    private fun fixture(name: String) = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures", "adr43-$name.json").readText()
    private val estimatePost = "POST /api/coach/connection/estimate"

    @Composable
    private fun Host(routes: Map<String, String>, writes: MutableList<String>? = null, a11y: PlatformA11y? = null, content: @Composable (AppHost, OpenCoachApi) -> Unit) {
        val scope = rememberCoroutineScope()
        val pair = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, writes = writes))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-13" }, minuteOfDay = { 12 * 60 }) to api
        }
        GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
            CompositionLocalProvider(LocalLang provides nl, LocalNativeNav provides NativeNav({ _, _ -> }, {})) { content(pair.first, pair.second) }
        }
    }

    private fun SemanticsNodeInteractionsProvider.tagged(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun SemanticsNodeInteractionsProvider.node(tag: String): SemanticsNode = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
    private fun SemanticsNodeInteractionsProvider.textNode(text: String): SemanticsNode = onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().first()
    private fun SemanticsNode.texts() = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
    private fun SemanticsNode.spoken() = config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()

    // ---- the summary row ----

    private fun summary(json: String, a11y: PlatformA11y? = null, check: androidx.compose.ui.test.ComposeUiTest.() -> Unit) = runDesktopComposeUiTest(393, 3200) {
        setContent { Host(mapOf("/api/coach/connection" to json), a11y = a11y) { h, _ -> CoachSettingsPage(h.stores.coach, h.stores.plan, { _, _ -> }, onBack = {}) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText(nl.plan["model.fallback"], useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        check()
    }

    @Test
    fun `MEASURED over 18 days sits after Reservemodel and before Status and is spoken without the approximately sign`() = summary(fixture("connection-measured")) {
        val backup = textNode(nl.plan["model.fallback"]).boundsInRoot.top
        val row = node(CostTags.ROW)
        val status = textNode(nl.plan["model.status"]).boundsInRoot.top
        assertTrue(backup < row.boundsInRoot.top && row.boundsInRoot.top < status, "Kosten sits between Reservemodel ($backup) and Status ($status), was ${row.boundsInRoot.top}")
        assertEquals(listOf(nl.cost["model.cost.title"]), onNodeWithTag(CostTags.ROW).fetchSemanticsNode().texts(), "merged: the label only, the amount is spoken instead")
        assertEquals(listOf("Ongeveer 0,87 euro per maand"), onNodeWithTag(CostTags.ROW).fetchSemanticsNode().spoken())
        assertTrue(onAllNodesWithText("≈ € 0,87 per maand", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(), "the amount is on screen")
        assertEquals(listOf("Gemeten over 18 dagen van je gebruik, omgerekend naar een maand.", "Prijzen van 13 december 2026, 1 dollar = 0,92 euro."), (0..1).map { node(CostTags.NOTE + it).texts().single() })
        assertTrue(!tagged(CostTags.NOTE + 2), "no early note from 7 days on")
    }

    @Test
    fun `MEASURED over one day says one day and the early note`() = summary(fixture("connection-measured-first-day")) {
        assertEquals(nl.cost["model.cost.measuredNoteOne"], node(CostTags.NOTE + 0).texts().single())
        assertEquals(nl.cost["model.cost.measuredEarly"], node(CostTags.NOTE + 1).texts().single())
        assertTrue(onAllNodesWithText("≈ € 2,41 per maand", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun `an ESTIMATE with the user price says whose price it is`() = summary(fixture("connection-estimate")) {
        assertEquals(listOf(nl.cost["model.cost.estimateNote"], nl.cost["model.cost.userPrice"]), (0..1).map { node(CostTags.NOTE + it).texts().single() })
    }

    @Test
    fun `UNKNOWN_PRICE has no amount and points to Koppeling wijzigen on a UI link only`() {
        summary(fixture("connection-unknown-price")) {
            assertEquals(listOf(nl.cost["model.cost.unknown"]), onNodeWithTag(CostTags.ROW).fetchSemanticsNode().texts().drop(1))
            assertEquals(nl.cost["model.cost.unknownHint"], node(CostTags.NOTE + 0).texts().single())
        }
        summary(fixture("connection-unknown-price").replace("\"managedBy\": \"UI\"", "\"managedBy\": \"ENV\"")) {
            assertTrue(tagged(CostTags.ROW), "an ENV link shows the row too (read-only)")
            assertTrue(!tagged(CostTags.NOTE + 0), "no pointer to a form the owner cannot use")
        }
    }

    @Test
    fun `LOCAL is free says why and has no price line`() = summary(fixture("connection-local")) {
        assertTrue(onAllNodesWithText(nl.cost["model.cost.free"], useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        assertEquals(nl.cost["model.cost.local"], node(CostTags.NOTE + 0).texts().single())
        assertEquals(nl.cost.fill("model.cost.measuredNote", "days" to "10"), node(CostTags.NOTE + 1).texts().single())
        assertTrue(!tagged(CostTags.NOTE + 2), "no prices line for LOCAL")
    }

    @Test
    fun `an ENV link shows the amount with the server configuration price and no way to edit it`() = summary(
        fixture("connection-estimate").replace("\"managedBy\": \"UI\"", "\"managedBy\": \"ENV\"").replace("\"USER\"", "\"ENV\""),
    ) {
        assertEquals(nl.cost["model.cost.envPrice"], node(CostTags.NOTE + 1).texts().single())
        assertTrue(onAllNodesWithText(nl.plan["model.change"], useUnmergedTree = true).fetchSemanticsNodes().isEmpty(), "read-only: no Koppeling wijzigen")
    }

    @Test
    fun `an unlinked connection has no Kosten row`() = runDesktopComposeUiTest(393, 3200) {
        setContent { Host(mapOf("/api/coach/connection" to fixture("connection-unlinked"))) { h, _ -> CoachSettingsPage(h.stores.coach, h.stores.plan, { _, _ -> }, onBack = {}) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText(nl.plan["model.connect"], useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        assertTrue(!tagged(CostTags.ROW))
        assertTrue(onAllNodesWithText(nl.plan["model.fallback"], useUnmergedTree = true).fetchSemanticsNodes().isEmpty(), "nothing linked: no model rows at all")
    }

    @Test
    fun `the notes start at the label edge at the default size and at AX5`() {
        for (a11y in listOf<PlatformA11y?>(null, PlatformA11y.Ax5)) {
            summary(fixture("connection-measured"), a11y) {
                val label = textNode(nl.cost["model.cost.title"]).boundsInRoot.left
                assertEquals(label, node(CostTags.NOTE + 0).boundsInRoot.left, 1f, "note ${node(CostTags.NOTE + 0).boundsInRoot.left}, label $label (a11y $a11y)")
                val backup = textNode(nl.plan["model.fallback"]).boundsInRoot.top
                assertTrue(node(CostTags.ROW).boundsInRoot.top > backup, "the row stays after Reservemodel (a11y $a11y)")
            }
        }
    }

    // ---- the form ----

    private fun form(routes: Map<String, String>, debug: String? = null, writes: MutableList<String>? = null, a11y: PlatformA11y? = null, check: androidx.compose.ui.test.ComposeUiTest.(AppHost) -> Unit) =
        // 5000 high: at AX5 the form's bold labels now grow with their plain text (#327), so the notes fall below 3200.
        runDesktopComposeUiTest(393, 5000) {
            var host: AppHost? = null
            setContent { Host(routes, writes, a11y) { h, api -> host = h; ModelFormPage(h.stores.coach, api, false, {}, { _, _ -> }, debug) } }
            waitUntil(timeoutMillis = 10_000) { tagged(CostTags.PRICE_TITLE) }
            check(checkNotNull(host))
        }

    private val measured get() = fixture("connection-measured")
    private val answer get() = mapOf("/api/coach/connection" to measured, estimatePost to fixture("estimate-response"))

    @Test
    fun `the price group sits after Reservemodel and the live estimate under its hint aligned with it`() {
        for (a11y in listOf<PlatformA11y?>(null, PlatformA11y.Ax5)) {
            form(answer, a11y = a11y) {
                waitUntil(timeoutMillis = 10_000) { tagged(CostTags.ESTIMATE_AMOUNT) }
                // The picker box speaks as one node: "<label>, <value>" (ModelFallbackUiTest).
                val backup = onAllNodes(hasContentDescription("${nl.plan["model.fallback"]}, ", substring = true)).fetchSemanticsNodes().first().boundsInRoot.top
                val hintTop = textNode(nl.plan["model.fallbackHint"]).boundsInRoot.top
                val tops = listOf(CostTags.PRICE_TITLE, CostTags.PRICE_IN, CostTags.PRICE_OUT, CostTags.PRICE_HINT, CostTags.ESTIMATE_TITLE, CostTags.ESTIMATE_AMOUNT, CostTags.ESTIMATE_NOTE + 0)
                    .map { node(it).boundsInRoot.top }
                assertTrue(backup < hintTop && hintTop < tops.first(), "the price group sits after Reservemodel and its hint ($backup < $hintTop < ${tops.first()}, a11y $a11y)")
                assertEquals(tops.sorted(), tops, "title, two fields, hint, estimate in that order (a11y $a11y)")
                // The text edges, not the wrappers': the hint's words against the estimate's title, amount and first note.
                val hintLeft = textNode(nl.cost["model.price.hint"]).boundsInRoot.left
                assertEquals(hintLeft, node(CostTags.ESTIMATE_TITLE).boundsInRoot.left, 1f, "the estimate title is at the hint inset (a11y $a11y)")
                assertEquals(hintLeft, node(CostTags.ESTIMATE_AMOUNT).boundsInRoot.left, 1f, "its amount too (a11y $a11y)")
                assertEquals(hintLeft, textNode(nl.cost["model.cost.estimateNote"]).boundsInRoot.left, 1f, "its notes too (a11y $a11y)")
            }
        }
    }

    @Test
    fun `the two price fields are 12 dp apart and the hint sits 4 dp under the last one and each estimate note 4 dp under what is above it`() {
        for (a11y in listOf<PlatformA11y?>(null, PlatformA11y.Ax5)) {
            form(answer, a11y = a11y) {
                waitUntil(timeoutMillis = 10_000) { tagged(CostTags.ESTIMATE_AMOUNT) }
                val dp = density.density
                assertEquals(12 * dp, node(CostTags.PRICE_OUT).boundsInRoot.top - node(CostTags.PRICE_IN).boundsInRoot.bottom, 1f, "Invoer to Uitvoer (a11y $a11y)")
                assertEquals(4 * dp, node(CostTags.PRICE_HINT).boundsInRoot.top - node(CostTags.PRICE_OUT).boundsInRoot.bottom, 1f, "Uitvoer to the hint (a11y $a11y)")
                assertEquals(4 * dp, node(CostTags.ESTIMATE_NOTE + 0).boundsInRoot.top - node(CostTags.ESTIMATE).boundsInRoot.bottom, 1f, "first note under the amount (a11y $a11y)")
                assertEquals(4 * dp, node(CostTags.ESTIMATE_NOTE + 1).boundsInRoot.top - node(CostTags.ESTIMATE_NOTE + 0).boundsInRoot.bottom, 1f, "second note under the first (a11y $a11y)")
            }
        }
    }

    @Test
    fun `the live estimate is labelled Kosten shows the amount of the picked model and is spoken without the approximately sign`() = form(answer) {
        waitUntil(timeoutMillis = 10_000) { tagged(CostTags.ESTIMATE_AMOUNT) }
        assertEquals(nl.cost["model.cost.title"], node(CostTags.ESTIMATE_TITLE).texts().single())
        assertEquals("≈ € 0,94 per maand", node(CostTags.ESTIMATE_AMOUNT).texts().single(), "the unmerged tree lists the Text that is on screen")
        val region = onNodeWithTag(CostTags.ESTIMATE).fetchSemanticsNode()
        assertEquals(listOf("Ongeveer 0,94 euro per maand"), region.spoken(), "merged: the amount is spoken, not read")
        assertEquals(listOf(nl.cost["model.cost.title"]), region.texts(), "merged: the title and the spoken amount, nothing else (no notes, no approximately sign)")
        assertTrue(region.config.getOrNull(SemanticsProperties.LiveRegion) != null, "a live region")
        val note = onNodeWithTag(CostTags.ESTIMATE_NOTE + 0).fetchSemanticsNode()
        assertTrue(note.config.getOrNull(SemanticsProperties.LiveRegion) == null, "a note is plain text, not live")
        assertTrue(region.texts().none { it.contains(nl.cost["model.cost.estimateNote"]) }, "the notes are not part of the live region")
    }

    @Test
    fun `the live TABLE price is the placeholder of both price fields`() = form(answer) {
        waitUntil(timeoutMillis = 10_000) { tagged(CostTags.ESTIMATE_AMOUNT) }
        waitForIdle()
        // The placeholder is never spoken (no text in the tree): GcTextField tags the drawn text by its words. Bounds, not the tree below the field's tag:
        // the price note may repeat the numbers elsewhere. estimate-response is TABLE 0.25 / 1.50 (the saved link is 0.30 / 2.50).
        fun inside(tag: String, text: String): Boolean {
            val box = node(tag).boundsInRoot
            return onAllNodesWithTag(placeholderTag(text), useUnmergedTree = true).fetchSemanticsNodes().any { box.contains(it.boundsInRoot.center) }
        }
        assertTrue(inside(CostTags.PRICE_IN, "0,25"), "the input field shows the live TABLE input price")
        assertTrue(inside(CostTags.PRICE_OUT, "1,5"), "the output field shows the live TABLE output price")
    }

    @Test
    fun `the form's estimate of an unknown price has no pointer to the form`() = form(mapOf("/api/coach/connection" to measured, estimatePost to """{"cost":${checkNotNull(Regex("\"cost\":\\s*(\\{.*\\})\\s*\\}\\s*$", RegexOption.DOT_MATCHES_ALL).find(fixture("connection-unknown-price"))).groupValues[1]}}""")) {
        waitUntil(timeoutMillis = 10_000) { tagged(CostTags.ESTIMATE_AMOUNT) }
        assertEquals(nl.cost["model.cost.unknown"], node(CostTags.ESTIMATE_AMOUNT).texts().single())
        assertTrue(onAllNodesWithText(nl.cost["model.cost.unknownHint"], useUnmergedTree = true).fetchSemanticsNodes().isEmpty(), "the form's estimate never points at the form (C18)")
    }

    @Test
    fun `a failed estimate shows nothing and the form stays as it was`() {
        val writes = mutableListOf<String>()
        form(mapOf("/api/coach/connection" to measured, estimatePost to """500 {"code":"BOOM"}"""), writes = writes) {
            waitUntil(timeoutMillis = 10_000) { synchronized(writes) { writes.any { it.startsWith(estimatePost) } } }
            waitForIdle()
            assertTrue(!tagged(CostTags.ESTIMATE_TITLE), "no estimate lines")
            assertTrue(tagged(CostTags.PRICE_TITLE) && tagged(CostTags.ESTIMATE), "the price group and the (empty) live region are still there")
            assertTrue(!synchronized(writes) { writes.first { it.startsWith(estimatePost) } }.contains("apiKey"), "never the key")
        }
    }

    @Test
    fun `the price error shows under the hint on the price row`() = form(answer, debug = "priceerror") {
        waitUntil(timeoutMillis = 10_000) { tagged(CostTags.PRICE_ERROR) }
        assertTrue(textNode(nl.cost["model.price.both"]).boundsInRoot.top > node(CostTags.PRICE_HINT).boundsInRoot.top, "the error is under the hint")
    }

    @Test
    fun `typing a price reaches the form`() = form(answer) { host ->
        // The text inputs in page order: Adres, API-sleutel, then the two prices.
        val fields = onAllNodes(hasSetTextAction())
        val n = fields.fetchSemanticsNodes().size
        fields[n - 2].performTextInput("0,3")
        fields[n - 1].performTextInput("2")
        waitForIdle()
        assertEquals("0,3", host.stores.coach.modelForm.value?.inPrice?.value)
        assertEquals("2", host.stores.coach.modelForm.value?.outPrice?.value)
    }

    /** #173: a "$" stands before both prices, not part of the value; a screen reader hears the field's longer name. */
    @Test
    fun `a dollar sign stands before both prices and each field has its spoken name`() = form(answer) { host ->
        assertEquals(2, onAllNodesWithTag(prefixTag("\$"), useUnmergedTree = true).fetchSemanticsNodes().size)
        for (key in listOf("model.price.input.spoken", "model.price.output.spoken")) {
            assertEquals(1, onAllNodes(hasSetTextAction() and hasContentDescription(nl.cost[key])).fetchSemanticsNodes().size, key)
        }
        val fields = onAllNodes(hasSetTextAction())
        fields[fields.fetchSemanticsNodes().size - 1].performTextInput("2")
        waitForIdle()
        assertEquals("2", host.stores.coach.modelForm.value?.outPrice?.value)
    }
}
