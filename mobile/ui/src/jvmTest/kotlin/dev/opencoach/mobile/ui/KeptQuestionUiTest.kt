package dev.opencoach.mobile.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.ui.CheckinHarness.edit
import dev.opencoach.mobile.ui.CheckinHarness.read
import dev.opencoach.mobile.ui.CheckinHarness.ready
import dev.opencoach.mobile.ui.CheckinHarness.selectedNode
import dev.opencoach.mobile.ui.CheckinHarness.tagged
import dev.opencoach.mobile.ui.screens.journal.BodyPage
import dev.opencoach.mobile.ui.screens.journal.BodyTags
import dev.opencoach.mobile.ui.screens.journal.SpotPage
import dev.opencoach.mobile.ui.screens.journal.SpotTags
import dev.opencoach.mobile.ui.screens.today.TodayTags
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Design v5 section 13.5 "A held answer is always on screen" (BL-263, BL-295), the three faults first seen on the phone: the question leaves the
 * spot page after "Weg", a spot reported for the first time today is asked on the card, an answered row leaves the body page within the visit.
 * The mocked answers are those the server can give after the one before it.
 */
@OptIn(ExperimentalTestApi::class)
class KeptQuestionUiTest {
    private val ankle = "gastrocnemius-right"
    private val knee = "knee-left"
    private val anklePut = "PUT /api/body/today/$ankle/follow-up"
    private val kneePut = "PUT /api/body/today/$knee/follow-up"

    private fun stored(part: String, answer: String) = """{"date":"2026-11-22","partId":"$part","answer":"$answer","updatedAt":"2026-11-22T07:00:00Z"}"""

    private fun SemanticsNodeInteractionsProvider.seen(text: String) =
        onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun segment(word: String) = hasText(word) and hasAnyAncestor(hasTestTag(SpotTags.QUESTION)) and hasClickAction()

    @Test
    fun `Weg on the spot page then the page reads again keeps the question with Weg selected`() = runDesktopComposeUiTest(393, 3000) {
        val writes = mutableListOf<String>()
        var host: AppHost? = null
        val routes = mutableMapOf(anklePut to stored(ankle, "GONE"))
        setContent { PageHost(routes, writes, emptyMap(), { host = it }) { h -> SpotPage(h.stores.today, ankle, {}) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(SpotTags.QUESTION, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(segment("Weg")).onFirst().performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { writes.count { it.startsWith(anklePut) } == 1 }
        // What the server holds after "Weg": the spot is no longer open, the answer is stored.
        routes["/api/status"] = CheckinHarness.statusWith(emptyList(), mapOf(ankle to "GONE"), energy = 3)
        routes["/api/healing/$ankle"] = read("adr-healing-no-episode").replace("knee-right", ankle)
        waitUntil(timeoutMillis = 10_000) { (host?.stores?.today?.healing(ankle)?.state?.value as? LoadState.Data)?.value?.open == null }
        waitForIdle()
        assertEquals(1, onAllNodesWithTag(SpotTags.QUESTION, useUnmergedTree = true).fetchSemanticsNodes().size, "the question stays after Weg")
        assertEquals(1, onAllNodes(segment("Weg") and selectedNode).fetchSemanticsNodes().size, "Weg stays selected")
    }

    @Test
    fun `a spot of day 1 is not in the link on the card`() = runDesktopComposeUiTest(393, 3000) {
        // The ADR fixture of the morning: the left calf began today (day 1), the lower back yesterday, the right calf on the 19th.
        setContent { CheckinHarness.Today(read("adr-t4-morning-healing"), mutableMapOf(), mutableListOf()) }
        ready()
        assertTrue(seen("Nog 2 zere plekken"), "two spots are asked, the one of day 1 is not")
    }

    @Test
    fun `an answered row of the body page stays within the visit`() = runDesktopComposeUiTest(393, 3000) {
        val writes = mutableListOf<String>()
        var host: AppHost? = null
        val followUps = JsonArray(listOf(Json.parseToJsonElement("""{"part":"$knee","last":{"date":"2026-11-21","kind":"SORE","severity":"MILD"},"since":"2026-11-21"}""")))
        val home = edit(read("home"), listOf("body", "followUps"), followUps)
        val routes = mutableMapOf("/api/home" to home, kneePut to stored(knee, "SAME"))
        setContent { PageHost(routes, writes, emptyMap(), { host = it }) { h -> BodyPage(h.stores.bodyLog, {}, {}) } }
        waitUntil(timeoutMillis = 10_000) { tagged(BodyTags.FOLLOW + knee).isNotEmpty() }
        waitUntil(timeoutMillis = 10_000) { host?.stores?.today?.status?.state?.value is LoadState.Data }
        // What the server answers once the PUT is in: no follow-up for the knee, it is answered.
        routes["/api/home"] = edit(home, listOf("body", "followUps"), JsonArray(emptyList()))
        onAllNodes(hasText("Zelfde") and hasAnyAncestor(hasTestTag(BodyTags.FOLLOW + knee)) and hasClickAction()).onFirst().performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { writes.count { it.startsWith(kneePut) } == 1 }
        waitUntil(timeoutMillis = 10_000) { (host?.stores?.bodyLog?.home?.state?.value as? LoadState.Data)?.value?.body?.followUps?.isEmpty() == true }
        waitForIdle()
        assertEquals(1, tagged(BodyTags.FOLLOW + knee).size, "the answered row stays until the person leaves the page")
        assertEquals(1, onAllNodes(selectedNode and hasText("Zelfde") and hasAnyAncestor(hasTestTag(BodyTags.FOLLOW + knee))).fetchSemanticsNodes().size, "with its word")
    }
}
