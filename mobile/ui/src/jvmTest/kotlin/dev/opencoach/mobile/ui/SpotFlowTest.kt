package dev.opencoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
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
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.FormRegistry
import dev.opencoach.mobile.ui.screens.journal.SpotAddPage
import dev.opencoach.mobile.ui.screens.journal.SpotAddTags
import dev.opencoach.mobile.ui.screens.journal.SpotPage
import dev.opencoach.mobile.ui.screens.journal.SpotTags
import dev.opencoach.mobile.ui.screens.today.TodayScreen
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * D81 B17 (docs/design/v4/polish-b1.md §3) under the native shell: the spot page's question is the Vandaag track (a tap saves through
 * the follow-up PUT, no Opslaan; a failure reverts the segment and says "Niet opgeslagen · Opnieuw"; today's answer stays selected),
 * and the check-in card's row "Er doet iets pijn" opens the body editor sheet at the region picker, whose Opslaan saves the rating.
 * Synthetic fixtures of :shared only. Part of `jvmTest`.
 */
@OptIn(ExperimentalTestApi::class)
class SpotFlowTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val part = "gastrocnemius-right"
    private val followUp = "PUT /api/body/today/$part/follow-up"

    private class Shell {
        val pushed = mutableListOf<Pair<String, String>>()
        val forms = FormRegistry()
        val nav = NativeNav({ key, arg -> pushed += key to arg }, {}, forms = forms)
        val open: (String) -> Unit = { token -> nav.navigate(token.substringBefore(':'), token.substringAfter(':', "")) }
    }

    @Composable
    private fun Native(shell: Shell, status: String, routes: Map<String, String>, writes: MutableList<String>, content: @Composable (AppHost) -> Unit) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient(status, routes = routes, writes = writes))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 })
        }
        GcTheme(regular = false, darkOverride = false) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides shell.nav) { content(host) }
        }
    }

    @Composable
    private fun Spot(shell: Shell, writes: MutableList<String>, status: String = "adr-t4-morning-healing", routes: Map<String, String> = emptyMap()) =
        Native(shell, status, routes, writes) { h ->
            LaunchedEffect(h) { h.stores.today.status.reload() }
            SpotPage(h.stores.today, part, {})
        }

    /** A segment of the spot page's track, by its word. */
    private fun segment(word: String) = hasText(word) and hasAnyAncestor(hasTestTag(SpotTags.QUESTION)) and hasClickAction()
    private val selected = SemanticsMatcher.expectValue(SemanticsProperties.Selected, true)

    private fun SemanticsNodeInteractionsProvider.seen(text: String) =
        onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `a tap on the spot page track saves at once and there is no Opslaan`() = runDesktopComposeUiTest(393, 2400) {
        val writes = mutableListOf<String>()
        setContent { Spot(Shell(), writes) }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(SpotTags.QUESTION, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasText("Opslaan") and hasAnyAncestor(hasTestTag(SpotTags.QUESTION))).fetchSemanticsNodes().isEmpty(), "no Opslaan under the question")
        assertTrue(seen("Je antwoord geldt ook op Vandaag."), "the closing sentence says the answer is shared")
        assertTrue(!seen("Tik een ander om het te wijzigen."), "no answer is selected yet: the second sentence is not there")
        onAllNodes(segment("Beter")).onFirst().performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { synchronized(writes) { writes.any { it.startsWith(followUp) } } }
        assertTrue(synchronized(writes) { writes.first { it.startsWith(followUp) } }.contains("BETTER"), "the tap's answer went out: $writes")
        assertEquals(1, onAllNodes(segment("Beter") and selected).fetchSemanticsNodes().size, "the tapped answer is selected")
        // Another tap changes it, through the same PUT.
        onAllNodes(segment("Slechter")).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { synchronized(writes) { writes.count { it.startsWith(followUp) } == 2 } }
        assertTrue(synchronized(writes) { writes.last { it.startsWith(followUp) } }.contains("WORSE"), "the change went out: $writes")
    }

    @Test
    fun `a failed save on the spot page reverts the segment and offers Opnieuw`() = runDesktopComposeUiTest(393, 2400) {
        val writes = mutableListOf<String>()
        setContent { Spot(Shell(), writes, routes = mapOf(followUp to """500 {"code":"INTERNAL"}""")) }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(SpotTags.QUESTION, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(segment("Beter")).onFirst().performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { seen("niet opgeslagen") }
        assertTrue(seen("Opnieuw"), "the retry verb is there")
        assertTrue(onAllNodes(selected and hasAnyAncestor(hasTestTag(SpotTags.QUESTION))).fetchSemanticsNodes().isEmpty(), "the segment went back to no answer")
    }

    /** The status fixture with the check-in changed: [energy] stored, [answer] stored for [part] (when not null), not done. */
    private fun statusWith(name: String, energy: Int?, answer: String?, spot: String = part): String {
        val status = Json.parseToJsonElement(read(name)).jsonObject
        val verdict = status.getValue("verdict").jsonObject
        val answers = if (answer == null) emptyList() else listOf(JsonObject(mapOf("part" to JsonPrimitive(spot), "answer" to JsonPrimitive(answer))))
        val checkin = JsonObject(mapOf("done" to JsonPrimitive(false), "energy" to (energy?.let { JsonPrimitive(it) } ?: kotlinx.serialization.json.JsonNull), "spotAnswers" to JsonArray(answers)))
        return JsonObject(status + ("verdict" to JsonObject(verdict + ("checkin" to checkin)))).toString()
    }

    private val opnieuw = hasText("Opnieuw") and hasClickAction()

    @Test
    fun `Opnieuw on the spot page resends the answer that failed and not the stored one`() = runDesktopComposeUiTest(393, 2400) {
        val writes = mutableListOf<String>()
        val routes = mutableMapOf("/api/status" to statusWith("adr-t4-morning-healing", 3, "SAME"), followUp to """500 {"code":"INTERNAL"}""")
        setContent { Spot(Shell(), writes, routes = routes) }
        waitUntil(timeoutMillis = 10_000) { onAllNodes(segment("Zelfde") and selected).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(segment("Slechter")).onFirst().performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { seen("niet opgeslagen") }
        routes.remove(followUp)
        onAllNodes(opnieuw).onFirst().performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { synchronized(writes) { writes.count { it.startsWith(followUp) } == 2 } }
        val puts = synchronized(writes) { writes.filter { it.startsWith(followUp) } }
        assertTrue(puts.all { it.contains("WORSE") }, "both the tap and the retry carry the tapped answer, never the stored SAME: $puts")
        waitUntil(timeoutMillis = 10_000) { !seen("niet opgeslagen") }
    }

    @Test
    fun `Opnieuw on Vandaag's spot track resends the answer that failed`() = runDesktopComposeUiTest(393, 3000) {
        val writes = mutableListOf<String>()
        val routes = mutableMapOf("/api/status" to statusWith("status", null, "SAME", "gastrocnemius-right"), followUp to """500 {"code":"INTERNAL"}""")
        val shell = Shell()
        setContent {
            Native(shell, "status", routes, writes) { h ->
                val s = h.stores
                TodayScreen(s.today, h.settings.jargon, {}, shell.open, regular = false, strength = s.strength, body = s.body, plan = s.plan, food = s.food, foodAdd = s.foodAdd, garmin = s.garmin, coach = s.coach)
            }
        }
        // v5 §13.5: the five words stand open; the due spot opens with the link "Nog 1 plek ›".
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(TodayTags.CHECK_SPOTS, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        onAllNodesWithTag(TodayTags.CHECK_SPOTS, useUnmergedTree = true).onFirst().performClick()
        val worse = hasText("Slechter") and hasClickAction()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(worse).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(worse).onFirst().performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { seen("‘Slechter’ is niet opgeslagen") }
        routes.remove(followUp)
        onAllNodes(opnieuw).onFirst().performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { synchronized(writes) { writes.count { it.startsWith(followUp) } == 2 } }
        val puts = synchronized(writes) { writes.filter { it.startsWith(followUp) } }
        assertTrue(puts.all { it.contains("WORSE") }, "the retry carries the tapped answer, never the stored SAME: $puts")
    }

    @Test
    fun `Opnieuw on Vandaag's energy track resends the energy that failed`() = runDesktopComposeUiTest(393, 3000) {
        val writes = mutableListOf<String>()
        val put = "PUT /api/checkin/today"
        val routes = mutableMapOf("/api/status" to statusWith("status", 3, null), put to """500 {"code":"INTERNAL"}""")
        val shell = Shell()
        setContent {
            Native(shell, "status", routes, writes) { h ->
                val s = h.stores
                TodayScreen(s.today, h.settings.jargon, {}, shell.open, regular = false, strength = s.strength, body = s.body, plan = s.plan, food = s.food, foodAdd = s.foodAdd, garmin = s.garmin, coach = s.coach)
            }
        }
        val tired = hasText("Moe") and hasAnyAncestor(hasTestTag(TodayTags.ENERGY)) and hasClickAction()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(tired).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(tired).onFirst().performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { seen("‘Moe’ is niet opgeslagen") }
        routes[put] = read("checkin")
        onAllNodes(opnieuw).onFirst().performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { synchronized(writes) { writes.count { it.startsWith(put) } == 2 } }
        val puts = synchronized(writes) { writes.filter { it.startsWith(put) } }
        assertTrue(puts.all { it.contains("\"energy\":2") }, "the retry carries the tapped energy 2, never the stored 3: $puts")
    }

    @Test
    fun `the check-in has no second add-spot entry`() = runDesktopComposeUiTest(393, 3000) {
        val shell = Shell()
        setContent {
            Native(shell, "status", emptyMap(), mutableListOf()) { h ->
                val s = h.stores
                TodayScreen(s.today, h.settings.jargon, {}, shell.open, regular = false, strength = s.strength, body = s.body, plan = s.plan, food = s.food, foodAdd = s.foodAdd, garmin = s.garmin, coach = s.coach)
            }
        }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(TodayTags.ENERGY, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(!seen("Plek toevoegen"), "one entry for a new spot: the row of the check-in card")
        assertTrue(!seen("+1 plek"), "no \"+1 plek\" any more (v5 section 13.5)")
        assertTrue(onAllNodesWithTag(TodayTags.SPOT_NEW, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(), "the pain row of the check-in card is there")
    }

    @Test
    fun `a failed sheet save keeps the choices says Niet opgeslagen and leaves Lichaam clean and a retry closes it`() = runDesktopComposeUiTest(393, 2400) {
        val shell = Shell()
        val writes = mutableListOf<String>()
        val knee = "PUT /api/body/today/knee-left"
        val routes = mutableMapOf(knee to """500 {"code":"INTERNAL"}""")
        var bodyStore: dev.opencoach.mobile.state.BodyStore? = null
        var closed = false
        setContent { Native(shell, "adr-t4-morning-healing", routes, writes) { h -> bodyStore = h.stores.bodyLog; SpotAddPage(h.stores.bodyLog, { closed = true }) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(SpotAddTags.REGIONS, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasText("Knieën") and hasClickAction()).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(SpotAddTags.ZOOM, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasText("Linkerknie") and hasClickAction()).onFirst().performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(SpotAddTags.EDITOR, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasText("Pijn") and hasAnyAncestor(hasTestTag(SpotAddTags.EDITOR)) and hasClickAction()).onFirst().performScrollTo().performClick()
        onAllNodes(hasText("Matig") and hasAnyAncestor(hasTestTag(SpotAddTags.EDITOR)) and hasClickAction()).onFirst().performScrollTo().performClick()
        waitForIdle()
        val form = assertNotNull(shell.forms.active.value)
        var done = false
        runOnIdle { form.save { done = true } }
        waitUntil(timeoutMillis = 10_000) { seen("Niet opgeslagen") }
        assertTrue(!done && !closed, "the sheet stays open")
        assertTrue(form.canSave.value, "the choices are kept: Opslaan stays enabled")
        assertEquals(1, onAllNodes(hasText("Matig") and selected and hasAnyAncestor(hasTestTag(SpotAddTags.EDITOR))).fetchSemanticsNodes().size, "the severity is still chosen")
        assertEquals(null, assertNotNull(bodyStore).action.error.value, "Lichaam's own status carries no sheet error")
        routes.remove(knee)
        runOnIdle { form.save { done = true } }
        waitUntil(timeoutMillis = 10_000) { done }
        assertEquals(2, synchronized(writes) { writes.count { it.startsWith(knee) } }, "the retry went out again")
    }

    @Test
    fun `the spot page selects today's answer from Vandaag's record`() = runDesktopComposeUiTest(393, 2400) {
        val status = Json.parseToJsonElement(read("adr-t4-morning-healing")).jsonObject
        val verdict = status.getValue("verdict").jsonObject
        val checkin = JsonObject(mapOf("done" to JsonPrimitive(true), "energy" to JsonPrimitive(1),
            "spotAnswers" to JsonArray(listOf(JsonObject(mapOf("part" to JsonPrimitive(part), "answer" to JsonPrimitive("WORSE")))))))
        val answered = JsonObject(status + ("verdict" to JsonObject(verdict + ("checkin" to checkin)))).toString()
        val writes = mutableListOf<String>()
        setContent { Spot(Shell(), writes, routes = mapOf("/api/status" to answered)) }
        waitUntil(timeoutMillis = 10_000) { onAllNodes(segment("Slechter") and selected).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(segment("Slechter") and selected).fetchSemanticsNodes().size == 1, "today's answer is selected")
        assertTrue(synchronized(writes) { writes.none { it.startsWith(followUp) } }, "nothing was saved by opening the page")
    }

    @Test
    fun `Er doet iets pijn is a row of the check-in card and opens the body editor sheet`() = runDesktopComposeUiTest(393, 3000) {
        val shell = Shell()
        setContent {
            Native(shell, "adr-t4-morning-healing", emptyMap(), mutableListOf()) { h ->
                val s = h.stores
                TodayScreen(s.today, h.settings.jargon, {}, shell.open, regular = false, strength = s.strength, body = s.body, plan = s.plan, food = s.food, foodAdd = s.foodAdd, garmin = s.garmin, coach = s.coach)
            }
        }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(TodayTags.SPOT_NEW, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        val card = onAllNodesWithTag(TodayTags.CHECKIN_CARD, useUnmergedTree = true).onFirst().fetchSemanticsNode().boundsInRoot
        val row = onAllNodesWithTag(TodayTags.SPOT_NEW, useUnmergedTree = true).onFirst().fetchSemanticsNode()
        assertTrue(row.boundsInRoot.bottom <= card.bottom + 1f && row.boundsInRoot.top > card.top, "the row sits inside the check-in card")
        assertTrue(row.boundsInRoot.height >= 44f, "a 44 pt target: ${row.boundsInRoot}")
        // The fixture has a spot on day 1 (it began today): the line under the label says so, with its name (P5).
        val name = dev.opencoach.mobile.text.BodyParts.phrase("gastrocnemius-left", Lang.NL)
        assertEquals(
            "Er doet iets pijn. Vandaag gemeld: $name. Morgen vragen we hoe het gaat.",
            row.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(""),
        )
        onAllNodesWithTag(TodayTags.SPOT_NEW).onFirst().performScrollTo().performClick()
        assertEquals("spot-add" to "", shell.pushed.last())
    }

    @Test
    fun `without a spot there is no Je lijf card and Er doet iets pijn is still in the check-in card`() = runDesktopComposeUiTest(393, 3000) {
        val status = Json.parseToJsonElement(read("adr-t4-morning-healing")).jsonObject
        val recovery = status.getValue("recovery").jsonObject
        val none = JsonObject(status + ("recovery" to JsonObject(recovery + ("spots" to JsonArray(emptyList()))))).toString()
        val shell = Shell()
        setContent {
            Native(shell, "adr-t4-morning-healing", mapOf("/api/status" to none), mutableListOf()) { h ->
                val s = h.stores
                TodayScreen(s.today, h.settings.jargon, {}, shell.open, regular = false, strength = s.strength, body = s.body, plan = s.plan, food = s.food, foodAdd = s.foodAdd, garmin = s.garmin, coach = s.coach)
            }
        }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(TodayTags.SPOT_NEW, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        // BL-265 (v5 §13.1 row 8): without an open spot the Je lijf card is not drawn at all; the one entry is the check-in card's row.
        assertTrue(onAllNodesWithTag(TodayTags.SPOTS, useUnmergedTree = true).fetchSemanticsNodes().isEmpty(), "no Je lijf card without a spot")
        val prompt = onAllNodesWithTag(TodayTags.CHECKIN_CARD, useUnmergedTree = true).onFirst().fetchSemanticsNode().boundsInRoot
        val row = onAllNodesWithTag(TodayTags.SPOT_NEW, useUnmergedTree = true).onFirst().fetchSemanticsNode().boundsInRoot
        assertTrue(row.top > prompt.top && row.bottom <= prompt.bottom + 1f, "the row stands in the check-in card")
        assertEquals("Een nieuwe plek, ook stijf of met spierpijn", onAllNodesWithTag(TodayTags.SPOT_NEW_SUB, useUnmergedTree = true).onFirst().fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text })
    }

    @Test
    fun `the body editor sheet starts at the region picker and its Opslaan saves the rating`() = runDesktopComposeUiTest(393, 2400) {
        val shell = Shell()
        val writes = mutableListOf<String>()
        setContent { Native(shell, "adr-t4-morning-healing", emptyMap(), writes) { h -> SpotAddPage(h.stores.bodyLog, {}) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(SpotAddTags.REGIONS, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodesWithTag(SpotAddTags.ZOOM, useUnmergedTree = true).fetchSemanticsNodes().isEmpty(), "no region is zoomed yet")
        val form = shell.forms.active.value
        assertTrue(form != null && !form.canSave.value, "the sheet's form is registered and Opslaan waits for a part")
        onAllNodes(hasText("Knieën") and hasClickAction()).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(SpotAddTags.ZOOM, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasText("Linkerknie") and hasClickAction()).onFirst().performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(SpotAddTags.EDITOR, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasText("Pijn") and hasAnyAncestor(hasTestTag(SpotAddTags.EDITOR)) and hasClickAction()).onFirst().performScrollTo().performClick()
        onAllNodes(hasText("Matig") and hasAnyAncestor(hasTestTag(SpotAddTags.EDITOR)) and hasClickAction()).onFirst().performScrollTo().performClick()
        waitForIdle()
        val ready = assertNotNull(shell.forms.active.value)
        assertTrue(ready.canSave.value, "Opslaan is enabled once part, kind and severity are picked")
        var done = false
        runOnIdle { ready.save { done = true } }
        waitUntil(timeoutMillis = 10_000) { done }
        val put = synchronized(writes) { writes.firstOrNull { it.startsWith("PUT /api/body/today/knee-left ") } }
        assertTrue(put != null && put.contains("PAIN") && put.contains("MODERATE"), "the rating went out: $writes")
    }
}
