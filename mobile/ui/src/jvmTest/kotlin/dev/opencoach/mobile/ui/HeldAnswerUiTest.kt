package dev.opencoach.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.BodyAnswer
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.TrackState
import dev.opencoach.mobile.ui.CheckinHarness.edit
import dev.opencoach.mobile.ui.CheckinHarness.read
import dev.opencoach.mobile.ui.CheckinHarness.ready
import dev.opencoach.mobile.ui.CheckinHarness.selectedNode
import dev.opencoach.mobile.ui.CheckinHarness.spotWord
import dev.opencoach.mobile.ui.CheckinHarness.tagged
import dev.opencoach.mobile.ui.CheckinHarness.tap
import dev.opencoach.mobile.ui.CheckinHarness.textOf
import dev.opencoach.mobile.ui.screens.journal.BodyPage
import dev.opencoach.mobile.ui.screens.journal.BodyTags
import dev.opencoach.mobile.ui.screens.journal.SpotPage
import dev.opencoach.mobile.ui.screens.journal.SpotTags
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.GcTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A page of the app on its own, with the stores of a host (the spot page, the body page); shared with the snapshot of the failed line. */
@Composable
internal fun PageHost(
    routes: MutableMap<String, String>, writes: MutableList<String>, gates: Map<String, CompletableDeferred<Unit>>,
    onHost: (AppHost) -> Unit, lang: Lang = Lang.NL, dark: Boolean = false, a11y: dev.opencoach.mobile.ui.theme.PlatformA11y? = null,
    page: @Composable (AppHost) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val host = remember {
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to lang.name.lowercase())))
        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, writes = writes, gates = gates))
        AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 }).also(onHost)
    }
    GcTheme(regular = false, darkOverride = dark, a11yOverride = a11y) {
        CompositionLocalProvider(LocalLang provides lang, LocalNativeNav provides NativeNav({ _, _ -> }, {})) {
            LaunchedEffect(host) { host.stores.today.status.reload() }
            // The page's own ground (as the app's shell gives it): light cards and dark heads are judged against it, not against the harness' white.
            Box(Modifier.fillMaxSize().background(Gc.colors.bg)) { page(host) }
        }
    }
}

/**
 * Design v5 section 13.5 "A held answer is always on screen" (BL-233): an answer about a sore spot whose save runs, waits or failed is on
 * screen on the Vandaag card, the spot page and the body page, also after leaving and coming back. The pure decisions are
 * `CheckinCardTest`'s (shared); these prove the screens draw what they say. Every mocked answer is one the server can give after the one
 * before it.
 */
@OptIn(ExperimentalTestApi::class)
class HeldAnswerUiTest {
    private val ankle = "gastrocnemius-right"
    private val knee = "knee-left"
    private val kneePut = "PUT /api/body/today/$knee/follow-up"
    private val anklePut = "PUT /api/body/today/$ankle/follow-up"
    private val kneePath = "/api/body/today/$knee/follow-up"
    private val failed = """500 {"code":"INTERNAL"}"""

    private fun stored(part: String, answer: String) = """{"date":"2026-11-22","partId":"$part","answer":"$answer","updatedAt":"2026-11-22T07:00:00Z"}"""

    private fun List<String>.count(prefix: String) = synchronized(this) { count { it.startsWith(prefix) } }

    /** The status fixture with [spots] listed as open (those in [answered] answered today) and the check-in as the server holds it. */
    private fun status(spots: List<String>, answered: Map<String, String> = emptyMap(), energy: Int? = null, done: Boolean = false): String =
        CheckinHarness.statusWith(spots, answered, energy, done)

    private fun SemanticsNodeInteractionsProvider.knee(word: String) = onAllNodes(spotWord(knee, word) and selectedNode).fetchSemanticsNodes()

    private fun SemanticsNodeInteractionsProvider.seen(text: String) =
        onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    // ---- The card ----

    @Test
    fun `two spots due Slechter on the knee on a slow line another tab and back then it fails keeps the knee open with Opnieuw`() = runDesktopComposeUiTest(393, 3000) {
        val writes = mutableListOf<String>()
        val gate = CompletableDeferred<Unit>()
        val routes = mutableMapOf(kneePut to stored(knee, "WORSE"))
        var shown by mutableStateOf(true)
        setContent { CheckinHarness.Today(status(listOf(ankle, knee)), routes, writes, gates = mapOf(kneePath to gate), shown = { shown }) }
        ready()
        onNodeWithTag(TodayTags.CHECK_SPOTS, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_SPOT + knee).isNotEmpty() }
        tap(spotWord(knee, "Slechter")) // slow
        waitForIdle()
        shown = false
        waitForIdle()
        shown = true // a new visit
        ready()
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_SPOT + knee).isNotEmpty() }
        assertTrue(tagged(TodayTags.CHECK_SPOTS).isEmpty(), "the spots stand open, no link")
        assertEquals(1, knee("Slechter").size, "the tapped word is selected while it is under way")
        routes[kneePut] = failed
        gate.complete(Unit)
        waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_SPOT_LINE + knee)?.contains("niet opgeslagen") == true }
        assertEquals(1, tagged(TodayTags.CHECK_SPOT_LINE + knee + ".retry").size, "Opnieuw is there")
        assertTrue(onAllNodes(selectedNode and hasAnyAncestor(hasTestTag(TodayTags.CHECK_SPOT + knee))).fetchSemanticsNodes().isEmpty(), "nothing stored: no word selected")
        routes[kneePut] = stored(knee, "WORSE")
        tap(hasTestTag(TodayTags.CHECK_SPOT_LINE + knee + ".retry"))
        waitUntil(timeoutMillis = 10_000) { writes.count(kneePut) == 2 }
        assertTrue(synchronized(writes) { writes.filter { it.startsWith(kneePut) } }.all { it.contains("WORSE") }, "the same answer again: $writes")
    }

    @Test
    fun `a stored knee answer changed on a slow line then another tab and back and it fails keeps the line and Meegenomen waits for the knee`() = runDesktopComposeUiTest(393, 3600) {
        val writes = mutableListOf<String>()
        val gate = CompletableDeferred<Unit>()
        var host: AppHost? = null
        val routes = mutableMapOf(kneePut to stored(knee, "WORSE"), anklePut to stored(ankle, "BETTER"))
        var shown by mutableStateOf(true)
        // Knee "Zelfde" is stored and read again, the ankle is still due.
        setContent { CheckinHarness.Today(status(listOf(ankle, knee), mapOf(knee to "SAME"), energy = 3), routes, writes, gates = mapOf(kneePath to gate), shown = { shown }, onHost = { host = it }) }
        ready()
        assertTrue(tagged(TodayTags.CHECK_SPOT + knee).isEmpty(), "the knee is not asked at the plain start")
        shown = false
        waitForIdle()
        host?.stores?.today?.answerSpot(knee, BodyAnswer.WORSE) // the spot page, slow
        waitUntil(timeoutMillis = 10_000) { host?.stores?.today?.checkinView?.value?.tracks?.get(knee) == TrackState.Pending } // under way, held at the gate
        shown = true // a new visit
        ready()
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_SPOT + knee).isNotEmpty() }
        assertEquals(1, knee("Slechter").size, "the knee is back among the questions with the tapped word")
        routes[kneePut] = failed
        gate.complete(Unit)
        waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_SPOT_LINE + knee)?.contains("niet opgeslagen") == true }
        assertEquals(1, knee("Zelfde").size, "the stored word is back")
        tap(spotWord(ankle, "Beter"))
        waitUntil(timeoutMillis = 10_000) { writes.count(anklePut) == 1 }
        Thread.sleep(2600)
        waitForIdle()
        assertTrue(textOf(TodayTags.CHECK_STATUS)?.contains("Meegenomen") != true, "no Meegenomen until the knee is stored: ${textOf(TodayTags.CHECK_STATUS)}")
        // The server now holds both answers (what it can give after the two saves).
        routes["/api/status"] = status(listOf(ankle, knee), mapOf(knee to "WORSE", ankle to "BETTER"), energy = 3)
        routes[kneePut] = stored(knee, "WORSE")
        tap(hasTestTag(TodayTags.CHECK_SPOT_LINE + knee + ".retry"))
        waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_STATUS)?.contains("Meegenomen") == true }
    }

    @Test
    fun `Weg stored then a change fails and the next visit has the name only row with its line and after Opnieuw the next visit is collapsed`() = runDesktopComposeUiTest(393, 3000) {
        val writes = mutableListOf<String>()
        var host: AppHost? = null
        val routes = mutableMapOf(kneePut to failed)
        var shown by mutableStateOf(true)
        // The server dropped the knee from the open spots when "Weg" was stored, but keeps the answer and takes a new one.
        setContent { CheckinHarness.Today(status(emptyList(), mapOf(knee to "GONE"), energy = 3, done = true), routes, writes, shown = { shown }, onHost = { host = it }) }
        val wijzig = hasText("Wijzig") and hasClickAction()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(wijzig).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(wijzig).onFirst().performClick()
        ready()
        // Acceptance: "Wijzig" shows the spot answered Weg today, with Weg selected.
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_SPOT_NAME + knee).isNotEmpty() }
        assertEquals(1, knee("Weg").size, "Weg is selected")
        tap(spotWord(knee, "Slechter"))
        waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.CHECK_SPOT_LINE + knee)?.contains("niet opgeslagen") == true }
        shown = false
        waitForIdle()
        shown = true // the next visit
        ready()
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_SPOT_NAME + knee).isNotEmpty() }
        assertTrue(textOf(TodayTags.CHECK_SPOT_LINE + knee)?.contains("niet opgeslagen") == true, "the line is there: ${textOf(TodayTags.CHECK_SPOT_LINE + knee)}")
        assertEquals(1, knee("Weg").size, "the stored word is selected")
        routes[kneePut] = stored(knee, "WORSE")
        routes["/api/status"] = status(emptyList(), mapOf(knee to "WORSE"), energy = 3, done = true)
        tap(hasTestTag(TodayTags.CHECK_SPOT_LINE + knee + ".retry"))
        waitUntil(timeoutMillis = 10_000) { writes.count(kneePut) == 2 && host?.stores?.today?.checkinView?.value?.heldKeys?.isEmpty() == true }
        shown = false
        waitForIdle()
        shown = true
        waitUntil(timeoutMillis = 10_000) { onAllNodes(wijzig).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(tagged(TodayTags.ENERGY).isEmpty(), "collapsed as normal")
    }

    @Test
    fun `the name only row starts at the same x as the other names and has no kind or day`() = runDesktopComposeUiTest(393, 3000) {
        val writes = mutableListOf<String>()
        // Wijzig: the ankle is listed, the knee was answered Weg.
        setContent { CheckinHarness.Today(status(listOf(ankle), mapOf(ankle to "SAME", knee to "GONE"), energy = 3, done = true), mutableMapOf(), writes) }
        val wijzig = hasText("Wijzig") and hasClickAction()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(wijzig).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(wijzig).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_SPOT_NAME + knee).isNotEmpty() && tagged(TodayTags.CHECK_SPOT_NAME + ankle).isNotEmpty() }
        waitForIdle()
        val x = { tag: String -> onAllNodesWithTag(tag, useUnmergedTree = true).onFirst().fetchSemanticsNode().positionInRoot.x }
        assertEquals(x(TodayTags.CHECK_SPOT_NAME + ankle), x(TodayTags.CHECK_SPOT_NAME + knee), "the mark's column stays empty")
        assertTrue(seen("Linkerknie"), "the name is there")
    }

    @Test
    fun `a spot held later in the same visit is added with its track open and the link goes`() = runDesktopComposeUiTest(393, 3000) {
        val writes = mutableListOf<String>()
        val gate = CompletableDeferred<Unit>()
        var host: AppHost? = null
        val routes = mutableMapOf(kneePut to stored(knee, "WORSE"))
        setContent { CheckinHarness.Today(status(listOf(ankle, knee), mapOf(knee to "SAME"), energy = 3), routes, writes, gates = mapOf(kneePath to gate), onHost = { host = it }) }
        ready()
        assertEquals(1, tagged(TodayTags.CHECK_SPOTS).size, "the plain start: the link")
        assertTrue(tagged(TodayTags.CHECK_SPOT + knee).isEmpty() && tagged(TodayTags.CHECK_SPOT + ankle).isEmpty())
        host?.stores?.today?.answerSpot(knee, BodyAnswer.WORSE) // the pushed spot page answers; Vandaag stays composed under it
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_SPOT + knee).isNotEmpty() }
        assertTrue(tagged(TodayTags.CHECK_SPOTS).isEmpty(), "the spots are open")
        assertTrue(tagged(TodayTags.CHECK_SPOT + ankle).isNotEmpty(), "the due spot is open too")
        assertEquals(1, knee("Slechter").size, "the tapped word is selected")
        gate.complete(Unit)
        waitUntil(timeoutMillis = 10_000) { writes.count(kneePut) == 1 }
    }

    @Test
    fun `a visit that starts with the energy answer held opens the spots as Wijzig does`() = runDesktopComposeUiTest(393, 3600) {
        val writes = mutableListOf<String>()
        val gate = CompletableDeferred<Unit>()
        var host: AppHost? = null
        val routes = mutableMapOf("PUT /api/checkin/today" to """{"date":"2026-11-22","energy":4,"updatedAt":"2026-11-22T07:00:00Z"}""")
        var shown by mutableStateOf(true)
        setContent { CheckinHarness.Today(status(listOf(ankle, knee), mapOf(knee to "SAME"), energy = 3), routes, writes, gates = mapOf("/api/checkin/today" to gate), shown = { shown }, onHost = { host = it }) }
        ready()
        assertEquals(1, tagged(TodayTags.CHECK_SPOTS).size, "the plain start has the link")
        tap(CheckinHarness.energyWord("Fris")) // slow: another word than the stored Oké
        waitForIdle()
        shown = false
        waitForIdle()
        shown = true // a new visit that starts with the energy answer held
        ready()
        assertEquals(setOf("energy"), host?.stores?.today?.checkinView?.value?.heldKeys, "the energy answer is held")
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_SPOT + knee).isNotEmpty() }
        assertTrue(tagged(TodayTags.CHECK_SPOTS).isEmpty(), "no link: the spots stand open")
        assertTrue(tagged(TodayTags.CHECK_SPOT + ankle).isNotEmpty(), "the due spot too")
        gate.complete(Unit)
        waitUntil(timeoutMillis = 10_000) { host?.stores?.today?.checkinView?.value?.heldKeys?.isEmpty() == true }
        assertEquals(1, writes.count("PUT /api/checkin/today"), "the energy answer was sent once: $writes")
    }

    @Test
    fun `nothing held keeps the normal start with the link and no spot track`() = runDesktopComposeUiTest(393, 3000) {
        setContent { CheckinHarness.Today(status(listOf(ankle, knee)), mutableMapOf(), mutableListOf()) }
        ready()
        assertEquals(1, tagged(TodayTags.CHECK_SPOTS).size)
        assertTrue(seen("Nog 2 zere plekken"), "Nog 2 zere plekken")
        assertTrue(tagged(TodayTags.CHECK_SPOT + knee).isEmpty() && tagged(TodayTags.CHECK_SPOT + ankle).isEmpty())
    }

    // ---- The pages ----

    private fun segment(word: String) = hasText(word) and hasAnyAncestor(hasTestTag(SpotTags.QUESTION)) and hasClickAction()

    @Test
    fun `a tap given elsewhere is selected on the spot page and its failure shows there with Opnieuw`() = runDesktopComposeUiTest(393, 2400) {
        val writes = mutableListOf<String>()
        val gate = CompletableDeferred<Unit>()
        var host: AppHost? = null
        val followUp = "PUT /api/body/today/$ankle/follow-up"
        val routes = mutableMapOf(followUp to stored(ankle, "WORSE"))
        var open by mutableStateOf(false)
        setContent { PageHost(routes, writes, mapOf("/api/body/today/$ankle/follow-up" to gate), { host = it }) { h -> if (open) SpotPage(h.stores.today, ankle, {}) } }
        waitUntil(timeoutMillis = 10_000) { host?.stores?.today?.status?.state?.value is dev.opencoach.mobile.state.LoadState.Data }
        host?.stores?.today?.answerSpot(ankle, BodyAnswer.WORSE) // the card's tap, slow
        waitUntil(timeoutMillis = 10_000) { host?.stores?.today?.checkinView?.value?.tracks?.get(ankle) == TrackState.Pending } // under way, held at the gate
        open = true
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(SpotTags.QUESTION, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1, onAllNodes(segment("Slechter") and selectedNode).fetchSemanticsNodes().size, "the tapped word is selected on the page")
        routes[followUp] = failed
        gate.complete(Unit)
        waitUntil(timeoutMillis = 10_000) { seen("niet opgeslagen") }
        assertTrue(seen("Opnieuw"), "Opnieuw under the track")
        assertTrue(host?.stores?.today?.checkinView?.value?.tracks?.get(ankle) is TrackState.Failed, "and the card's queue holds the failure")
        assertTrue(onAllNodes(selectedNode and hasAnyAncestor(hasTestTag(SpotTags.QUESTION))).fetchSemanticsNodes().isEmpty(), "back to no stored answer")
        routes[followUp] = stored(ankle, "WORSE")
        onAllNodes(hasText("Opnieuw") and hasClickAction()).onFirst().performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { writes.count(followUp) == 2 }
        waitUntil(timeoutMillis = 10_000) { !seen("niet opgeslagen") }
        assertEquals(1, onAllNodes(segment("Slechter") and selectedNode).fetchSemanticsNodes().size, "the answer that was sent again is selected")
    }

    @Test
    fun `the body page shows a tap at once and a failure with Opnieuw that sends the same answer again`() = runDesktopComposeUiTest(393, 3000) {
        val writes = mutableListOf<String>()
        val gate = CompletableDeferred<Unit>()
        var host: AppHost? = null
        val followUp = "PUT /api/body/today/$knee/follow-up"
        val followUps = JsonArray(listOf(Json.parseToJsonElement("""{"part":"$knee","last":{"date":"2026-11-21","kind":"SORE","severity":"MILD"},"since":"2026-11-21"}""")))
        val home = edit(read("home"), listOf("body", "followUps"), followUps)
        val routes = mutableMapOf("/api/home" to home, followUp to stored(knee, "WORSE"))
        setContent { PageHost(routes, writes, mapOf("/api/body/today/$knee/follow-up" to gate), { host = it }) { h -> BodyPage(h.stores.bodyLog, {}, {}) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(BodyTags.FOLLOW + knee, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        val word = { w: String -> hasText(w) and hasAnyAncestor(hasTestTag(BodyTags.FOLLOW + knee)) and hasClickAction() }
        val picked = { onAllNodes(selectedNode and hasAnyAncestor(hasTestTag(BodyTags.FOLLOW + knee))).fetchSemanticsNodes().size }
        waitUntil(timeoutMillis = 10_000) { host?.stores?.today?.status?.state?.value is dev.opencoach.mobile.state.LoadState.Data }
        onAllNodes(word("Slechter")).onFirst().performScrollTo().performClick()
        waitForIdle()
        assertEquals(1, picked(), "a tap shows at once, before it is stored")
        assertEquals(1, onAllNodes(selectedNode and hasText("Slechter") and hasAnyAncestor(hasTestTag(BodyTags.FOLLOW + knee))).fetchSemanticsNodes().size)
        routes[followUp] = failed
        gate.complete(Unit)
        waitUntil(timeoutMillis = 10_000) { textOf(BodyTags.FOLLOW_LINE + knee)?.contains("niet opgeslagen") == true }
        assertTrue(seen("Opnieuw"), "Opnieuw under that question")
        assertEquals(0, picked(), "back to the stored answer: none")
        routes[followUp] = stored(knee, "WORSE")
        onAllNodes(hasText("Opnieuw") and hasClickAction()).onFirst().performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { writes.count(followUp) == 2 }
        assertTrue(synchronized(writes) { writes.filter { it.startsWith(followUp) } }.all { it.contains("WORSE") }, "the same answer again: $writes")
        waitUntil(timeoutMillis = 10_000) { textOf(BodyTags.FOLLOW_LINE + knee)?.contains("niet opgeslagen") != true }
    }
}
