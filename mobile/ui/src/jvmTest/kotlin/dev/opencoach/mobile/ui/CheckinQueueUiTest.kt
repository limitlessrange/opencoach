package dev.opencoach.mobile.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.BodyAnswer
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.ui.CheckinHarness.energy
import dev.opencoach.mobile.ui.CheckinHarness.energyWord
import dev.opencoach.mobile.ui.CheckinHarness.noSpots
import dev.opencoach.mobile.ui.CheckinHarness.read
import dev.opencoach.mobile.ui.CheckinHarness.ready
import dev.opencoach.mobile.ui.CheckinHarness.selectedNode
import dev.opencoach.mobile.ui.CheckinHarness.spotWord
import dev.opencoach.mobile.ui.CheckinHarness.tagged
import dev.opencoach.mobile.ui.CheckinHarness.tap
import dev.opencoach.mobile.ui.CheckinHarness.textOf
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Design v5 section 13.5, the queue of the check-in belongs to the day and the account, not to the card (BL-206 fix round): what the card
 * shows when it comes back, and what is sent while it is away. The order of saving is `CheckinSaverTest`'s (shared).
 */
@OptIn(ExperimentalTestApi::class)
class CheckinQueueUiTest {
    private val put = "PUT /api/checkin/today"
    private val followUp = "PUT /api/body/today/gastrocnemius-right/follow-up"
    private val spotA = "gastrocnemius-right"
    private val checkinOk = """{"date":"2026-11-22","energy":4,"updatedAt":"2026-11-22T07:00:00Z"}"""
    private val followOk = """{"date":"2026-11-22","partId":"gastrocnemius-right","answer":"WORSE","updatedAt":"2026-11-22T07:00:00Z"}"""

    private fun List<String>.count(prefix: String) = synchronized(this) { count { it.startsWith(prefix) } }

    @Test
    fun `a spot answered on its page is selected on the card when it comes back`() = runDesktopComposeUiTest(393, 3000) {
        val writes = mutableListOf<String>()
        var host: AppHost? = null
        var shown by mutableStateOf(true)
        setContent { CheckinHarness.Today(read("status"), mutableMapOf(followUp to followOk), writes, shown = { shown }, onHost = { host = it }) }
        ready()
        shown = false
        waitForIdle()
        host?.stores?.today?.answerSpot(spotA, BodyAnswer.WORSE)
        waitUntil(timeoutMillis = 10_000) { writes.count(followUp) == 1 }
        shown = true
        ready()
        onNodeWithTag(TodayTags.CHECK_SPOTS, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_SPOT + spotA).isNotEmpty() }
        waitUntil(timeoutMillis = 10_000) { onAllNodes(spotWord(spotA, "Slechter") and selectedNode).fetchSemanticsNodes().isNotEmpty() }
    }

    /** #164: "Meegenomen" asks about the questions on the card NOW, so a spot that joins during the visit (its save failed) holds it back. */
    @Test
    fun `Meegenomen waits for a spot added during the visit`() = runDesktopComposeUiTest(393, 3000) {
        val writes = mutableListOf<String>()
        val seen = mutableListOf<String>()
        val gate = CompletableDeferred<Unit>()
        var host: AppHost? = null
        val routes = mutableMapOf(put to checkinOk, followUp to """500 {"code":"INTERNAL"}""")
        setContent { CheckinHarness.Today(noSpots(read("status")), routes, writes, gates = mapOf("/api/checkin/today" to gate), seen = seen, onHost = { host = it }) }
        ready()
        val reads = seen.count("/api/status")
        tap(energyWord("Moe")) // slow
        host?.stores?.today?.answerSpot(spotA, BodyAnswer.WORSE) // from the spot page: fails, and stands on the card
        waitUntil(timeoutMillis = 10_000) { writes.count(followUp) == 1 }
        waitForIdle()
        gate.complete(Unit)
        waitUntil(timeoutMillis = 10_000) { seen.count("/api/status") > reads }
        Thread.sleep(1000)
        waitForIdle()
        assertTrue(textOf(TodayTags.CHECK_STATUS)?.startsWith("Meegenomen") == false, "not while the added spot is not stored: ${textOf(TodayTags.CHECK_STATUS)}")
        routes[followUp] = followOk
        host?.stores?.today?.answerSpot(spotA, BodyAnswer.WORSE)
        waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_STATUS)?.startsWith("Meegenomen") == true }
    }

    @Test
    fun `a check-in made elsewhere shows as stored when the status is read again`() = runDesktopComposeUiTest(393, 2400) {
        val writes = mutableListOf<String>()
        var host: AppHost? = null
        val routes = mutableMapOf("/api/status" to noSpots(read("status")))
        setContent { CheckinHarness.Today(noSpots(read("status")), routes, writes, onHost = { host = it }) }
        ready()
        assertTrue(onAllNodes(energyWord("Fris") and selectedNode).fetchSemanticsNodes().isEmpty(), "nothing stored yet")
        routes["/api/status"] = energy(noSpots(read("status")), 4)
        host?.stores?.today?.status?.reload()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(energyWord("Fris") and selectedNode).fetchSemanticsNodes().isNotEmpty() }
        assertEquals("Opgeslagen", textOf(TodayTags.CHECK_STATUS))
    }

    @Test
    fun `leaving the tab within a second after a tap still re-reads the status once`() = runDesktopComposeUiTest(393, 2400) {
        val writes = mutableListOf<String>()
        val seen = mutableListOf<String>()
        var shown by mutableStateOf(true)
        setContent { CheckinHarness.Today(noSpots(read("status")), mutableMapOf(put to checkinOk), writes, shown = { shown }, seen = seen) }
        ready()
        val before = seen.count("/api/status")
        tap(energyWord("Moe"))
        waitUntil(timeoutMillis = 10_000) { writes.count(put) == 1 }
        shown = false
        waitUntil(timeoutMillis = 10_000) { seen.count("/api/status") == before + 1 }
        Thread.sleep(2000)
        waitForIdle()
        assertEquals(before + 1, seen.count("/api/status"), "once, not twice: $seen")
    }

    @Test
    fun `a log-out with a tap waiting sends nothing more and no re-read`() = runDesktopComposeUiTest(393, 2400) {
        val writes = mutableListOf<String>()
        val seen = mutableListOf<String>()
        val gate = CompletableDeferred<Unit>()
        var host: AppHost? = null
        setContent { CheckinHarness.Today(noSpots(read("status")), mutableMapOf(put to checkinOk), writes, gates = mapOf("/api/checkin/today" to gate), seen = seen, onHost = { host = it }) }
        ready()
        val before = seen.count("/api/status")
        tap(energyWord("Moe"))
        tap(energyWord("Oké"))
        waitForIdle()
        // The session the stores were built for is gone (a log-out bumps the auth generation; here the server address, the same test). The
        // stores are NOT rebuilt: only the queue's own session test can stop the tap.
        host?.settings?.setServerUrl("http://other.example")
        gate.complete(Unit)
        Thread.sleep(2500)
        waitForIdle()
        assertEquals(1, writes.count(put), "only the tap that was under way: $writes")
        assertEquals(before, seen.count("/api/status"), "and the verdict is not read again for the account that is gone: $seen")
    }

    @Test
    fun `Moe stored and Oke slow then leave and come back and it fails so the card is open and names Oke`() = runDesktopComposeUiTest(393, 2400) {
        val writes = mutableListOf<String>()
        val gate = CompletableDeferred<Unit>()
        val routes = mutableMapOf(put to checkinOk)
        var shown by mutableStateOf(true)
        // Moe (2) is stored and nothing else is asked: the card is the collapsed "Meegenomen" line with "Wijzig".
        val answered = CheckinHarness.edit(energy(noSpots(read("status")), 2), listOf("verdict", "checkin", "done"), JsonPrimitive(true))
        setContent { CheckinHarness.Today(answered, routes, writes, gates = mapOf("/api/checkin/today" to gate), shown = { shown }) }
        val wijzig = hasText("Wijzig") and hasClickAction()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(wijzig).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(tagged(TodayTags.ENERGY).isEmpty(), "collapsed: no five words")
        onAllNodes(wijzig).onFirst().performClick()
        ready()
        tap(energyWord("Oké")) // slow
        waitForIdle()
        shown = false // another tab: the card is really gone
        waitForIdle()
        shown = true // a new visit: the status still says answered
        ready() // the five words stand open although the status says all is answered
        routes[put] = """500 {"code":"INTERNAL"}"""
        gate.complete(Unit)
        waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_STATUS)?.contains("niet opgeslagen") == true }
        assertTrue(textOf(TodayTags.CHECK_STATUS)?.contains("Oké") == true, "the line names Oké: ${textOf(TodayTags.CHECK_STATUS)}")
        assertTrue(onAllNodes(energyWord("Moe") and selectedNode).fetchSemanticsNodes().isNotEmpty(), "Moe, the stored answer, is selected")
    }

    @Test
    fun `Moe then Oke then leave and Moe lands and Oke is sent and leaving within 1_2 s re-reads once also when it came due without a card`() = runDesktopComposeUiTest(393, 2400) {
        val writes = mutableListOf<String>()
        val seen = mutableListOf<String>()
        val gate = CompletableDeferred<Unit>()
        var shown by mutableStateOf(true)
        setContent { CheckinHarness.Today(noSpots(read("status")), mutableMapOf(put to checkinOk), writes, gates = mapOf("/api/checkin/today" to gate), shown = { shown }, seen = seen) }
        ready()
        val before = seen.count("/api/status")
        tap(energyWord("Moe"))
        tap(energyWord("Oké"))
        waitForIdle()
        shown = false // the card leaves within 1.2 s of the last tap
        waitForIdle()
        Thread.sleep(1500) // the re-read comes due while Moe is still under way and no card is on screen
        gate.complete(Unit) // Moe lands
        waitUntil(timeoutMillis = 10_000) { writes.count(put) == 2 }
        assertTrue(synchronized(writes) { writes.last { it.startsWith(put) } }.contains("\"energy\":3"), "Oké is sent after Moe: $writes")
        waitUntil(timeoutMillis = 10_000) { seen.count("/api/status") == before + 1 }
        Thread.sleep(2000)
        waitForIdle()
        assertEquals(before + 1, seen.count("/api/status"), "one re-read: $seen")
        shown = true
        ready()
        assertTrue(onAllNodes(energyWord("Oké") and selectedNode).fetchSemanticsNodes().isNotEmpty(), "the card that comes back shows Oké, which the server stored")
    }

    @Test
    fun `another server or account ends the queue so a waiting tap is never sent`() = runDesktopComposeUiTest(393, 2400) {
        val writes = mutableListOf<String>()
        val gate = CompletableDeferred<Unit>()
        var host: AppHost? = null
        setContent { CheckinHarness.Today(noSpots(read("status")), mutableMapOf(put to checkinOk), writes, gates = mapOf("/api/checkin/today" to gate), onHost = { host = it }) }
        ready()
        tap(energyWord("Moe"))
        tap(energyWord("Oké"))
        waitForIdle()
        host?.settings?.setServerUrl("http://other.example")
        host?.stores
        gate.complete(Unit)
        Thread.sleep(2500)
        waitForIdle()
        assertEquals(1, writes.count(put), "only the tap that was under way: $writes")
    }

    @Test
    fun `leaving and coming back while a request runs and tapping again sends one request at a time`() = runDesktopComposeUiTest(393, 2400) {
        val writes = mutableListOf<String>()
        val gate = CompletableDeferred<Unit>()
        var shown by mutableStateOf(true)
        setContent { CheckinHarness.Today(noSpots(read("status")), mutableMapOf(put to checkinOk), writes, gates = mapOf("/api/checkin/today" to gate), shown = { shown }) }
        ready()
        tap(energyWord("Moe"))
        waitForIdle()
        shown = false
        waitForIdle()
        shown = true
        ready()
        tap(energyWord("Oké"))
        Thread.sleep(500)
        waitForIdle()
        assertTrue(writes.count(put) <= 1, "one request for the track while the first runs: $writes")
        gate.complete(Unit)
        waitUntil(timeoutMillis = 10_000) { writes.count(put) == 2 }
        assertTrue(synchronized(writes) { writes.last { it.startsWith(put) } }.contains("\"energy\":3"), "the later word is the one sent last: $writes")
    }

    @Test
    fun `the five energy words stand in one row at the default size in NL and EN at every phone width`() {
        for (lang in listOf(Lang.NL, Lang.EN)) for (width in listOf(375, 393, 402)) {
            runDesktopComposeUiTest(width, 2400) {
                val words = if (lang == Lang.NL) listOf("Leeg", "Moe", "Oké", "Fris", "Vol") else listOf("Empty", "Tired", "OK", "Fresh", "Full")
                setContent { CheckinHarness.Today(noSpots(read("status")), mutableMapOf(put to checkinOk), mutableListOf(), lang = lang) }
                ready()
                for (selected in words.indices) {
                    if (selected > 0) { tap(energyWord(words[selected])); waitForIdle() }
                    val tops = words.map { w -> onAllNodes(energyWord(w)).fetchSemanticsNodes().first().boundsInRoot.top }
                    assertEquals(1, tops.distinct().size, "$lang $width selected ${words[selected]}: one row $tops")
                    val boxes = words.map { w -> onAllNodes(energyWord(w)).fetchSemanticsNodes().first().boundsInRoot }
                    val track = onAllNodes(hasTestTag(TodayTags.ENERGY)).fetchSemanticsNodes().first().boundsInRoot
                    assertTrue(boxes.all { it.left >= track.left - 0.5f && it.right <= track.right + 0.5f }, "$lang $width: inside the track")
                }
            }
        }
    }

    @Test
    fun `after Opnieuw saves the focus goes to the selected word when it was on Opnieuw`() = runDesktopComposeUiTest(393, 2400) {
        val r = mutableMapOf(put to """500 {"code":"INTERNAL"}""")
        setContent { CheckinHarness.Today(noSpots(read("status")), r, mutableListOf()) }
        ready()
        tap(energyWord("Moe"))
        waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_STATUS)?.contains("niet opgeslagen") == true }
        val retry = onNodeWithTag(TodayTags.CHECK_STATUS + ".retry", useUnmergedTree = true)
        retry.requestFocus()
        waitForIdle()
        r[put] = checkinOk
        retry.performClick()
        waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_STATUS) == "Opgeslagen · telt mee in je advies" }
        waitForIdle()
        onAllNodes(energyWord("Moe") and selectedNode).onFirst().assertIsFocused()
    }

    @Test
    fun `after Opnieuw saves the focus stays where it was when it was not on Opnieuw`() = runDesktopComposeUiTest(393, 2400) {
        val r = mutableMapOf(put to """500 {"code":"INTERNAL"}""")
        setContent { CheckinHarness.Today(noSpots(read("status")), r, mutableListOf()) }
        ready()
        tap(energyWord("Moe"))
        waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_STATUS)?.contains("niet opgeslagen") == true }
        val ask = onNodeWithTag(TodayTags.CHECK_ASK, useUnmergedTree = true)
        ask.requestFocus()
        waitForIdle()
        ask.assertIsFocused()
        r[put] = checkinOk
        // The semantics action, not a pointer click: a click would move the focus onto Opnieuw first.
        onNodeWithTag(TodayTags.CHECK_STATUS + ".retry", useUnmergedTree = true).performSemanticsAction(SemanticsActions.OnClick)
        waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_STATUS) == "Opgeslagen · telt mee in je advies" }
        waitForIdle()
        ask.assertIsFocused()
    }

    @Test
    fun `no dot beside Opnieuw at any size, the words end on their own (F2)`() {
        for ((a11y, dot) in listOf(null to false, PlatformA11y.Ax5 to false)) {
            runDesktopComposeUiTest(393, 6000) {
                val r = mutableMapOf(put to """500 {"code":"INTERNAL"}""")
                setContent { CheckinHarness.Today(noSpots(read("status")), r, mutableListOf(), a11y = a11y) }
                ready()
                tap(energyWord("Moe"))
                waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_STATUS)?.contains("niet opgeslagen") == true }
                assertEquals(dot, textOf(TodayTags.CHECK_STATUS)?.endsWith("${Char(0xA0)}· "), "dot at ${a11y ?: "default"}")
            }
        }
    }
}
