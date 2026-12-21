package dev.opencoach.mobile.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.BodyAnswer
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.ui.CheckinHarness.edit
import dev.opencoach.mobile.ui.CheckinHarness.read
import dev.opencoach.mobile.ui.CheckinHarness.selectedNode
import dev.opencoach.mobile.ui.CheckinHarness.tagged
import dev.opencoach.mobile.ui.CheckinHarness.textOf
import dev.opencoach.mobile.ui.CheckinHarness.ready
import dev.opencoach.mobile.ui.CheckinHarness.rowHeight
import dev.opencoach.mobile.ui.CheckinHarness.top
import dev.opencoach.mobile.state.TrackState
import dev.opencoach.mobile.ui.screens.today.TodayTags
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.requestFocus
import dev.opencoach.mobile.ui.screens.journal.BodyPage
import dev.opencoach.mobile.ui.screens.journal.BodyTags
import dev.opencoach.mobile.ui.screens.journal.SpotPage
import dev.opencoach.mobile.ui.screens.journal.SpotTags
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Design v5 section 13.5, the action table "Action, for one spot", at the level of the screens (the spot page and the body page; the queue's own
 * cells are `CheckinTableTest`'s): the word selected, the line under the track, "Opnieuw", the question that stays, and nothing moving when a
 * line appears. Every mocked answer is one the server can give after the one before it.
 */
@OptIn(ExperimentalTestApi::class)
class AskedTableUiTest {
    private val ankle = "gastrocnemius-right"
    private val knee = "knee-left"
    private val anklePut = "PUT /api/body/today/$ankle/follow-up"
    private val kneePut = "PUT /api/body/today/$knee/follow-up"
    private val refusedBody = "409 {\"code\":\"NO_FOLLOW_UP\"}"

    private fun stored(part: String, answer: String) = """{"date":"2026-11-22","partId":"$part","answer":"$answer","updatedAt":"2026-11-22T07:00:00Z"}"""

    private fun spotWord(word: String) = hasText(word) and hasAnyAncestor(hasTestTag(SpotTags.QUESTION)) and hasClickAction()
    private fun bodyWord(word: String) = hasText(word) and hasAnyAncestor(hasTestTag(BodyTags.FOLLOW + knee)) and hasClickAction()

    private fun ComposeUiTest.openSpot(
        routes: MutableMap<String, String>, writes: MutableList<String>, onHost: (AppHost) -> Unit = {},
        gates: Map<String, CompletableDeferred<Unit>> = emptyMap(), a11y: PlatformA11y? = null, shown: () -> Boolean = { true },
    ) {
        setContent { PageHost(routes, writes, gates, onHost, a11y = a11y) { h -> if (shown()) SpotPage(h.stores.today, ankle, {}) } }
        waitUntil(timeoutMillis = 10_000) { tagged(SpotTags.QUESTION).isNotEmpty() || !shown() }
    }

    private fun ComposeUiTest.tapSpot(word: String) { onAllNodes(spotWord(word)).onFirst().performScrollTo().performClick() }
    private fun ComposeUiTest.selectedSpot(word: String) = onAllNodes(spotWord(word) and selectedNode).fetchSemanticsNodes().size == 1
    private fun ComposeUiTest.line() = textOf(SpotTags.LINE) ?: ""
    private fun ComposeUiTest.retryShown() = tagged(SpotTags.LINE + ".retry").isNotEmpty()

    private val followUps = JsonArray(listOf(Json.parseToJsonElement("""{"part":"$knee","last":{"date":"2026-11-21","kind":"SORE","severity":"MILD"},"since":"2026-11-21"}""")))
    private fun bodyHome() = edit(read("home"), listOf("body", "followUps"), followUps)

    private fun ComposeUiTest.openBody(routes: MutableMap<String, String>, writes: MutableList<String>, onHost: (AppHost) -> Unit = {}, a11y: PlatformA11y? = null) {
        setContent { PageHost(routes, writes, emptyMap(), onHost, a11y = a11y) { h -> BodyPage(h.stores.bodyLog, {}, {}) } }
        waitUntil(timeoutMillis = 10_000) { tagged(BodyTags.FOLLOW + knee).isNotEmpty() }
    }

    private fun ComposeUiTest.tapBody(word: String) { onAllNodes(bodyWord(word)).onFirst().performScrollTo().performClick() }
    private fun ComposeUiTest.bodyLine() = textOf(BodyTags.FOLLOW_LINE + knee) ?: ""

    // ---- the spot page ----

    @Test
    fun `spot page the answer lands the word is selected with the saved line and Weg too`() = runDesktopComposeUiTest(393, 3000) {
        val writes = mutableListOf<String>()
        val routes = mutableMapOf(anklePut to stored(ankle, "WORSE"))
        openSpot(routes, writes)
        tapSpot("Slechter")
        waitUntil(timeoutMillis = 10_000) { line().contains("Opgeslagen") }
        assertTrue(selectedSpot("Slechter"))
        routes[anklePut] = stored(ankle, "GONE")
        tapSpot("Weg")
        waitUntil(timeoutMillis = 10_000) { writes.count { it.startsWith(anklePut) } == 2 }
        waitUntil(timeoutMillis = 10_000) { selectedSpot("Weg") && line().contains("Opgeslagen") }
    }

    @Test
    fun `spot page after the page read again the question the word and the saved line stay`() = runDesktopComposeUiTest(393, 3000) {
        val writes = mutableListOf<String>()
        var host: AppHost? = null
        val routes = mutableMapOf(anklePut to stored(ankle, "WORSE"))
        openSpot(routes, writes, { host = it })
        tapSpot("Slechter")
        waitUntil(timeoutMillis = 10_000) { line().contains("Opgeslagen") }
        routes["/api/status"] = CheckinHarness.statusWith(listOf(ankle), mapOf(ankle to "WORSE"), energy = 3)
        host?.stores?.today?.status?.reload()
        waitUntil(timeoutMillis = 10_000) { (host?.stores?.today?.status?.state?.value as? LoadState.Data)?.value?.verdict?.checkin?.spotAnswers?.isNotEmpty() == true }
        waitForIdle()
        assertEquals(1, tagged(SpotTags.QUESTION).size)
        assertTrue(selectedSpot("Slechter"))
        assertTrue(line().contains("Opgeslagen"), "the line stays: ${line()}")
    }

    @Test
    fun `spot page after the page read again a failed answer keeps the failed line with Opnieuw`() = runDesktopComposeUiTest(393, 3000) {
        val writes = mutableListOf<String>()
        var host: AppHost? = null
        val routes = mutableMapOf(anklePut to "500 {\"code\":\"BOOM\"}")
        openSpot(routes, writes, { host = it })
        tapSpot("Slechter")
        waitUntil(timeoutMillis = 10_000) { line().contains("niet opgeslagen") }
        host?.stores?.today?.status?.reload()
        waitForIdle()
        assertTrue(line().contains("niet opgeslagen"))
        assertTrue(retryShown())
    }

    @Test
    fun `spot page it fails goes back to no word with the failed line and Opnieuw`() = runDesktopComposeUiTest(393, 3000) {
        val routes = mutableMapOf(anklePut to "500 {\"code\":\"BOOM\"}")
        openSpot(routes, mutableListOf())
        tapSpot("Slechter")
        waitUntil(timeoutMillis = 10_000) { line().contains("niet opgeslagen") }
        assertFalse(selectedSpot("Slechter"))
        assertTrue(retryShown())
    }

    @Test
    fun `spot page a 409 with another code is a failure with Opnieuw`() = runDesktopComposeUiTest(393, 3000) {
        val routes = mutableMapOf(anklePut to "409 {\"code\":\"SOMETHING_ELSE\"}")
        openSpot(routes, mutableListOf())
        tapSpot("Slechter")
        waitUntil(timeoutMillis = 10_000) { line().contains("niet opgeslagen") }
        assertTrue(retryShown())
    }

    @Test
    fun `spot page no connection is a failure with Opnieuw`() = runDesktopComposeUiTest(393, 3000) {
        val routes = mutableMapOf(anklePut to "NETWORK")
        openSpot(routes, mutableListOf())
        tapSpot("Slechter")
        waitUntil(timeoutMillis = 10_000) { line().contains("niet opgeslagen") }
        assertTrue(retryShown())
    }

    @Test
    fun `spot page it is refused for good says so without Opnieuw`() = runDesktopComposeUiTest(393, 3000) {
        val routes = mutableMapOf(anklePut to refusedBody)
        openSpot(routes, mutableListOf())
        tapSpot("Slechter")
        waitUntil(timeoutMillis = 10_000) { line().contains("niet meer open") }
        assertEquals("Deze plek staat niet meer open, je antwoord is niet opgeslagen.", line())
        assertFalse(retryShown(), "no Opnieuw on a refusal")
        assertFalse(selectedSpot("Slechter"))
    }

    @Test
    fun `spot page Opnieuw sends the same answer again and it lands`() = runDesktopComposeUiTest(393, 3000) {
        val writes = mutableListOf<String>()
        val routes = mutableMapOf(anklePut to "500 {\"code\":\"BOOM\"}")
        openSpot(routes, writes)
        tapSpot("Slechter")
        waitUntil(timeoutMillis = 10_000) { retryShown() }
        routes[anklePut] = stored(ankle, "WORSE")
        onAllNodesWithTag(SpotTags.LINE + ".retry", useUnmergedTree = true).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { line().contains("Opgeslagen") }
        assertTrue(selectedSpot("Slechter"))
        assertEquals(2, writes.count { it.startsWith(anklePut) })
    }

    @Test
    fun `spot page away and back finds the tapped word selected while the save runs`() = runDesktopComposeUiTest(393, 3000) {
        val gate = CompletableDeferred<Unit>()
        val routes = mutableMapOf(anklePut to stored(ankle, "WORSE"))
        var shown by mutableStateOf(true)
        openSpot(routes, mutableListOf(), gates = mapOf(anklePut to gate), shown = { shown })
        tapSpot("Slechter")
        waitForIdle()
        shown = false
        waitForIdle()
        shown = true
        waitUntil(timeoutMillis = 10_000) { tagged(SpotTags.QUESTION).isNotEmpty() }
        assertTrue(selectedSpot("Slechter"), "the tapped word stands selected")
        gate.complete(Unit)
        waitUntil(timeoutMillis = 10_000) { line().contains("Opgeslagen") }
    }

    @Test
    fun `spot page another screen answering through the store shows its word with the saved line`() = runDesktopComposeUiTest(393, 3000) {
        var host: AppHost? = null
        val routes = mutableMapOf(anklePut to stored(ankle, "BETTER"))
        openSpot(routes, mutableListOf(), { host = it })
        host?.stores?.today?.answerSpot(ankle, BodyAnswer.BETTER)
        waitUntil(timeoutMillis = 10_000) { selectedSpot("Beter") && line().contains("Opgeslagen") }
    }

    @Test
    fun `spot page a status read that started later with another answer selects that answer`() = runDesktopComposeUiTest(393, 3000) {
        var host: AppHost? = null
        val routes = mutableMapOf<String, String>()
        openSpot(routes, mutableListOf(), { host = it })
        routes["/api/status"] = CheckinHarness.statusWith(listOf(ankle), mapOf(ankle to "SAME"), energy = 3)
        host?.stores?.today?.status?.reload()
        waitUntil(timeoutMillis = 10_000) { selectedSpot("Zelfde") }
    }

    @Test
    fun `spot page after the app was closed a stored Weg is asked again with its word and the saved line`() = runDesktopComposeUiTest(393, 3000) {
        val routes = mutableMapOf(
            "/api/status" to CheckinHarness.statusWith(emptyList(), mapOf(ankle to "GONE"), energy = 3),
            "/api/healing/$ankle" to read("adr-healing-no-episode").replace("knee-right", ankle),
        )
        openSpot(routes, mutableListOf())
        waitUntil(timeoutMillis = 10_000) { selectedSpot("Weg") }
        waitUntil(timeoutMillis = 10_000) { line().contains("Opgeslagen") }
    }

    @Test
    fun `spot page the closing sentence goes on with Tik een ander only while an answer is selected`() = runDesktopComposeUiTest(393, 3000) {
        val routes = mutableMapOf(anklePut to stored(ankle, "WORSE"))
        openSpot(routes, mutableListOf())
        assertEquals("Je antwoord geldt ook op Vandaag.", textOf(SpotTags.CLOSING))
        tapSpot("Slechter")
        waitUntil(timeoutMillis = 10_000) { textOf(SpotTags.CLOSING)?.contains("Tik een ander") == true }
    }

    @Test
    fun `spot page the caption is the card's own Vergeleken met gisteren`() = runDesktopComposeUiTest(393, 3000) {
        openSpot(mutableMapOf(), mutableListOf())
        assertEquals("Vergeleken met gisteren?", textOf(SpotTags.CAPTION))
    }

    @Test
    fun `spot page the line is a polite live region`() = runDesktopComposeUiTest(393, 3000) {
        openSpot(mutableMapOf(), mutableListOf())
        val node = tagged(SpotTags.LINE).first()
        assertNotNull(node.config.getOrNull(SemanticsProperties.LiveRegion), "the line is announced by itself")
    }

    // ---- nothing moves when a line appears ----

    private fun nothingMoves(a11y: PlatformA11y?) = runDesktopComposeUiTest(393, 3000) {
        val routes = mutableMapOf(anklePut to stored(ankle, "WORSE"))
        openSpot(routes, mutableListOf(), a11y = a11y)
        // Scrolling to the tapped word moves the page: positions count from the question's own top.
        val answers = top(SpotTags.ANSWERS) - top(SpotTags.QUESTION)
        val closing = top(SpotTags.CLOSING) - top(SpotTags.QUESTION)
        tapSpot("Slechter")
        waitUntil(timeoutMillis = 10_000) { line().contains("Opgeslagen") }
        waitForIdle()
        assertEquals(answers, top(SpotTags.ANSWERS) - top(SpotTags.QUESTION), "the answers stay")
        // the closing sentence's own second part may add a line below it, never move its top
        // The row reserves the room of the stored line (one 44 pt line at the default size, the wrapped invisible copy at an accessibility size,
        // v5 section 13.5, lead 2026-12-18), so the sentence below stays at every size.
        assertEquals(closing, top(SpotTags.CLOSING) - top(SpotTags.QUESTION), "the closing sentence stays")
    }

    @Test
    fun `spot page nothing moves when the saved line appears at the default size`() = nothingMoves(null)

    @Test
    fun `spot page nothing moves when the saved line appears at the largest text size`() = nothingMoves(PlatformA11y.Ax5)

    private fun nothingMovesWhenItFails(a11y: PlatformA11y?) = runDesktopComposeUiTest(393, 3000) {
        val routes = mutableMapOf(anklePut to "500 {\"code\":\"BOOM\"}")
        openSpot(routes, mutableListOf(), a11y = a11y)
        val closing = top(SpotTags.CLOSING) - top(SpotTags.QUESTION)
        tapSpot("Slechter")
        waitUntil(timeoutMillis = 10_000) { line().contains("niet opgeslagen") }
        waitForIdle()
        val after = top(SpotTags.CLOSING) - top(SpotTags.QUESTION)
        if (a11y == null) assertEquals(closing, after, "a failed line takes no room of its own") else assertTrue(after >= closing, "the closing sentence only goes down")
    }

    @Test
    fun `spot page nothing moves when the failed line appears at the default size`() = nothingMovesWhenItFails(null)

    @Test
    fun `spot page nothing moves when the failed line appears at the largest text size`() = nothingMovesWhenItFails(PlatformA11y.Ax5)

    // ---- the body page ----

    @Test
    fun `body page asks under the title Vergeleken met gisteren`() = runDesktopComposeUiTest(393, 3000) {
        openBody(mutableMapOf("/api/home" to bodyHome()), mutableListOf())
        onAllNodes(hasText("Vergeleken met gisteren"), useUnmergedTree = true).onFirst().assertExistsCompat()
    }

    @Test
    fun `body page the answer lands with the saved line and the word`() = runDesktopComposeUiTest(393, 3000) {
        val routes = mutableMapOf("/api/home" to bodyHome(), kneePut to stored(knee, "SAME"))
        openBody(routes, mutableListOf())
        tapBody("Zelfde")
        waitUntil(timeoutMillis = 10_000) { bodyLine().contains("Opgeslagen") }
        assertEquals(1, onAllNodes(bodyWord("Zelfde") and selectedNode).fetchSemanticsNodes().size)
    }

    @Test
    fun `body page it fails shows the failed line with Opnieuw`() = runDesktopComposeUiTest(393, 3000) {
        val routes = mutableMapOf("/api/home" to bodyHome(), kneePut to "500 {\"code\":\"BOOM\"}")
        openBody(routes, mutableListOf())
        tapBody("Zelfde")
        waitUntil(timeoutMillis = 10_000) { bodyLine().contains("niet opgeslagen") }
        assertTrue(tagged(BodyTags.FOLLOW_LINE + knee + ".retry").isNotEmpty())
    }

    @Test
    fun `body page it is refused for good says so without Opnieuw`() = runDesktopComposeUiTest(393, 3000) {
        val routes = mutableMapOf("/api/home" to bodyHome(), kneePut to refusedBody)
        openBody(routes, mutableListOf())
        tapBody("Zelfde")
        waitUntil(timeoutMillis = 10_000) { bodyLine().contains("niet meer open") }
        assertTrue(tagged(BodyTags.FOLLOW_LINE + knee + ".retry").isEmpty())
    }

    @Test
    fun `body page another screen answering through the store keeps the row with its word`() = runDesktopComposeUiTest(393, 3000) {
        var host: AppHost? = null
        val routes = mutableMapOf("/api/home" to bodyHome(), kneePut to stored(knee, "BETTER"))
        openBody(routes, mutableListOf(), { host = it })
        host?.stores?.today?.answerSpot(knee, BodyAnswer.BETTER)
        waitUntil(timeoutMillis = 10_000) { onAllNodes(bodyWord("Beter") and selectedNode).fetchSemanticsNodes().size == 1 }
    }

    private fun bodyNothingMoves(a11y: PlatformA11y?) = runDesktopComposeUiTest(393, 3000) {
        val routes = mutableMapOf("/api/home" to bodyHome(), kneePut to stored(knee, "SAME"))
        openBody(routes, mutableListOf(), a11y = a11y)
        val answers = top(BodyTags.ANSWERS + knee)
        val row = top(BodyTags.FOLLOW_LINE + knee + ".row")
        tapBody("Zelfde")
        waitUntil(timeoutMillis = 10_000) { bodyLine().contains("Opgeslagen") }
        assertEquals(answers, top(BodyTags.ANSWERS + knee))
        assertEquals(row, top(BodyTags.FOLLOW_LINE + knee + ".row"), "the line's room is there from the start")
    }

    @Test
    fun `body page nothing moves when the saved line appears at the default size`() = bodyNothingMoves(null)

    @Test
    fun `body page nothing moves when the saved line appears at the largest text size`() = bodyNothingMoves(PlatformA11y.Ax5)

    // ---- review round 1 (the lead's rulings of 2026-12-18, v5 section 13.5) ----

    private fun ComposeUiTest.openBodyShown(routes: MutableMap<String, String>, writes: MutableList<String>, shown: () -> Boolean, onHost: (AppHost) -> Unit = {}) {
        setContent { PageHost(routes, writes, emptyMap(), onHost) { h -> if (shown()) BodyPage(h.stores.bodyLog, {}, {}) } }
        waitUntil(timeoutMillis = 10_000) { tagged(BodyTags.FOLLOW + knee).isNotEmpty() }
    }

    @Test
    fun `spot page a refusal is gone at the next visit of the page`() = runDesktopComposeUiTest(393, 3000) {
        val routes = mutableMapOf(anklePut to refusedBody)
        var shown by mutableStateOf(true)
        openSpot(routes, mutableListOf(), shown = { shown })
        tapSpot("Slechter")
        waitUntil(timeoutMillis = 10_000) { line().contains("niet meer open") }
        shown = false
        waitForIdle()
        shown = true
        waitUntil(timeoutMillis = 10_000) { tagged(SpotTags.QUESTION).isNotEmpty() }
        waitForIdle()
        assertEquals("", line(), "the next visit is without the refusal")
    }

    @Test
    fun `body page the first frame of the next visit does not draw the old refusal`() = runDesktopComposeUiTest(393, 3000) {
        val routes = mutableMapOf("/api/home" to bodyHome(), kneePut to refusedBody)
        var shown by mutableStateOf(true)
        openBodyShown(routes, mutableListOf(), { shown })
        tapBody("Zelfde")
        waitUntil(timeoutMillis = 10_000) { bodyLine().contains("niet meer open") }
        shown = false
        waitForIdle()
        mainClock.autoAdvance = false
        shown = true
        var frames = 0
        while (tagged(BodyTags.FOLLOW_LINE + knee).isEmpty() && frames++ < 200) mainClock.advanceTimeByFrame()
        assertTrue(tagged(BodyTags.FOLLOW_LINE + knee).isNotEmpty(), "the row's line is composed")
        assertEquals("", bodyLine(), "the very first frame of the visit is without the old refusal")
    }

    @Test
    fun `body page a refusal is gone at the next visit of the page`() = runDesktopComposeUiTest(393, 3000) {
        val routes = mutableMapOf("/api/home" to bodyHome(), kneePut to refusedBody)
        var shown by mutableStateOf(true)
        openBodyShown(routes, mutableListOf(), { shown })
        tapBody("Zelfde")
        waitUntil(timeoutMillis = 10_000) { bodyLine().contains("niet meer open") }
        shown = false
        waitForIdle()
        shown = true
        waitUntil(timeoutMillis = 10_000) { tagged(BodyTags.FOLLOW + knee).isNotEmpty() }
        waitForIdle()
        assertEquals("", bodyLine(), "the next visit is without the refusal")
    }

    @Test
    fun `spot page after a refusal there is no closing sentence and before it there is`() = runDesktopComposeUiTest(393, 3000) {
        val routes = mutableMapOf(anklePut to refusedBody)
        openSpot(routes, mutableListOf())
        assertEquals("Je antwoord geldt ook op Vandaag.", textOf(SpotTags.CLOSING))
        tapSpot("Slechter")
        waitUntil(timeoutMillis = 10_000) { line().contains("niet meer open") }
        waitForIdle()
        assertTrue(tagged(SpotTags.CLOSING).isEmpty(), "the refused sentence stands alone")
    }

    @Test
    fun `spot page a closed spot says Op dit moment niet open once and points to earlier times only when there are any`() {
        val past = edit(
            read("adr-healing-no-episode").replace("knee-right", ankle), listOf("past"),
            JsonArray(listOf(Json.parseToJsonElement("""{"since":"2026-11-19","until":"2026-11-22","days":4,"kind":"STIFF","closedBy":"GONE"}"""))),
        )
        for ((healing, expected) in listOf(
            past to "Op dit moment niet open. Eerdere keren zie je hieronder.",
            read("adr-healing-no-episode").replace("knee-right", ankle) to "Op dit moment niet open.",
        )) runDesktopComposeUiTest(393, 3000) {
            val routes = mutableMapOf("/api/status" to CheckinHarness.statusWith(emptyList(), mapOf(ankle to "GONE"), energy = 3), "/api/healing/$ankle" to healing)
            openSpot(routes, mutableListOf())
            waitUntil(timeoutMillis = 10_000) { selectedSpot("Weg") }
            val head = onAllNodes(hasText("Op dit moment niet open", substring = true)).fetchSemanticsNodes()
            assertEquals(1, head.size, "the head is there once")
            assertEquals(expected, head.first().config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text })
        }
    }

    // The room of the stored line (v5 section 13.5, "No jump while answering"): at the largest text size what is below the line stays where it is
    // when the stored line appears, on all three screens (the spot page: `nothingMoves` above at the largest size); a failed or a refused line may
    // grow below that room.

    @Test
    fun `body page at the largest text size the line row keeps its height when the stored line appears`() = runDesktopComposeUiTest(393, 7000) {
        val routes = mutableMapOf("/api/home" to bodyHome(), kneePut to stored(knee, "SAME"))
        openBody(routes, mutableListOf(), a11y = PlatformA11y.Ax5)
        val before = rowHeight(BodyTags.FOLLOW_LINE + knee + ".row")
        tapBody("Zelfde")
        waitUntil(timeoutMillis = 10_000) { bodyLine().contains("Opgeslagen") }
        waitForIdle()
        assertEquals(before, rowHeight(BodyTags.FOLLOW_LINE + knee + ".row"), "the room of the stored line is there from the start")
    }

    @Test
    fun `card at the largest text size the next spot does not move when the stored line of the first appears`() = runDesktopComposeUiTest(393, 6000) {
        val routes = mutableMapOf(anklePut to stored(ankle, "BETTER"))
        setContent { CheckinHarness.Today(CheckinHarness.statusWith(listOf(ankle, knee), energy = 3), routes, mutableListOf(), a11y = PlatformA11y.Ax5) }
        ready()
        onAllNodesWithTag(TodayTags.CHECK_SPOTS, useUnmergedTree = true).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_SPOT + knee).isNotEmpty() }
        waitForIdle()
        val gap = top(TodayTags.CHECK_SPOT + knee) - top(TodayTags.CHECK_SPOT + ankle)
        onAllNodes(CheckinHarness.spotWord(ankle, "Beter")).onFirst().performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_SPOT_LINE + ankle)?.contains("Opgeslagen") == true }
        waitForIdle()
        assertEquals(gap, top(TodayTags.CHECK_SPOT + knee) - top(TodayTags.CHECK_SPOT + ankle), "the next track stays")
    }

    @Test
    fun `spot page at the largest text size a refused line may grow below the room and never moves the track`() = runDesktopComposeUiTest(393, 6000) {
        val routes = mutableMapOf(anklePut to refusedBody)
        openSpot(routes, mutableListOf(), a11y = PlatformA11y.Ax5)
        val answers = top(SpotTags.ANSWERS) - top(SpotTags.QUESTION)
        tapSpot("Slechter")
        waitUntil(timeoutMillis = 10_000) { line().contains("niet meer open") }
        waitForIdle()
        assertEquals(answers, top(SpotTags.ANSWERS) - top(SpotTags.QUESTION), "the track above never moves")
    }

    // The tick stands centred on the first line of its words, also when they wrap (v5 section 13.5 "Tick").
    @Test
    fun `spot page at the largest text size the tick is centred on the first line of the stored line`() = runDesktopComposeUiTest(393, 6000) {
        val routes = mutableMapOf(anklePut to stored(ankle, "WORSE"))
        openSpot(routes, mutableListOf(), a11y = PlatformA11y.Ax5)
        tapSpot("Slechter")
        waitUntil(timeoutMillis = 10_000) { line().contains("Opgeslagen") }
        waitForIdle()
        val tick = tagged(SpotTags.LINE + ".tick").first().boundsInRoot
        val text = tagged(SpotTags.LINE).first()
        val layout = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        text.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult)?.action?.invoke(layout)
        val first = layout.first()
        val centre = text.boundsInRoot.top + (first.getLineTop(0) + first.getLineBottom(0)) / 2
        assertTrue(kotlin.math.abs((tick.top + tick.bottom) / 2 - centre) < 1f, "tick centre ${(tick.top + tick.bottom) / 2} against the first line's $centre (tick $tick, text ${text.boundsInRoot}, line ${first.getLineTop(0)}..${first.getLineBottom(0)})")
    }

    // The focus after Opnieuw (v5 section 13.5 "Spoken"): stored = the selected word of that track when it was on Opnieuw; failed again = it stays on Opnieuw.

    @Test
    fun `spot page failed again keeps the focus on Opnieuw and stored moves it to the selected word`() = runDesktopComposeUiTest(393, 3000) {
        val writes = mutableListOf<String>()
        var host: AppHost? = null
        val routes = mutableMapOf(anklePut to "500 {\"code\":\"BOOM\"}")
        openSpot(routes, writes, { host = it })
        tapSpot("Slechter")
        waitUntil(timeoutMillis = 10_000) { retryShown() }
        val retry = onNodeWithTag(SpotTags.LINE + ".retry", useUnmergedTree = true)
        retry.requestFocus()
        waitForIdle()
        retry.performClick() // fails again
        waitUntil(timeoutMillis = 10_000) { writes.count { it.startsWith(anklePut) } == 2 && (host?.stores?.today?.checkinView?.value?.tracks?.get(ankle) as? TrackState.Failed)?.retrying == false }
        waitForIdle()
        retry.assertIsFocused()
        routes[anklePut] = stored(ankle, "WORSE")
        retry.performClick()
        waitUntil(timeoutMillis = 10_000) { line().contains("Opgeslagen") }
        waitForIdle()
        onAllNodes(spotWord("Slechter") and selectedNode).onFirst().assertIsFocused()
    }

    @Test
    fun `body page failed again keeps the focus on Opnieuw and stored moves it to the selected word`() = runDesktopComposeUiTest(393, 3000) {
        val writes = mutableListOf<String>()
        var host: AppHost? = null
        val routes = mutableMapOf("/api/home" to bodyHome(), kneePut to "500 {\"code\":\"BOOM\"}")
        openBody(routes, writes, { host = it })
        tapBody("Zelfde")
        waitUntil(timeoutMillis = 10_000) { tagged(BodyTags.FOLLOW_LINE + knee + ".retry").isNotEmpty() }
        val retry = onNodeWithTag(BodyTags.FOLLOW_LINE + knee + ".retry", useUnmergedTree = true)
        retry.requestFocus()
        waitForIdle()
        retry.performClick() // fails again
        waitUntil(timeoutMillis = 10_000) { writes.count { it.startsWith(kneePut) } == 2 && (host?.stores?.today?.checkinView?.value?.tracks?.get(knee) as? TrackState.Failed)?.retrying == false }
        waitForIdle()
        retry.assertIsFocused()
        routes[kneePut] = stored(knee, "SAME")
        retry.performClick()
        waitUntil(timeoutMillis = 10_000) { bodyLine().contains("Opgeslagen") }
        waitForIdle()
        onAllNodes(bodyWord("Zelfde") and selectedNode).onFirst().assertIsFocused()
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertExistsCompat() { fetchSemanticsNode() }
}
