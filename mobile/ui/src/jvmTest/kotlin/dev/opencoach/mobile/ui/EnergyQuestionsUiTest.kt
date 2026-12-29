package dev.opencoach.mobile.ui

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.EnergyCategory
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.energy
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.state.LogTarget
import dev.opencoach.mobile.text.EnergyChart
import dev.opencoach.mobile.text.EnergyQuestions
import dev.opencoach.mobile.ui.components.TabBarClearance
import dev.opencoach.mobile.ui.screens.energy.DayTags
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.util.TimeZone
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * ADR 0034 section 20.14 in Compose, part 1 of brief 339-E: the dot in the chart, the question rows and their line, the status region, focus, scroll and
 * `energy.explain.4`. The day is the contract fixture `adr34-energy-day-questions.json` (two questions, one answered moment), the zone is pinned to Amsterdam
 * (10:00 and 12:00 for the questions, 13:30 for the moment). Test names hold no colon or comma (illegal on iOS).
 */
@OptIn(ExperimentalTestApi::class)
class EnergyQuestionsUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private val nl = Lang.NL
    private val allOn = File(fixtures, "adr33-functions-all-on.json").readText()
    private val energyOff = "\"energy\" : {\n    \"on\" : false,\n    \"why\" : null,\n    \"consent\" : \"NONE\"\n  }"
    private val energyOn = "\"energy\" : {\n    \"on\" : true,\n    \"why\" : null,\n    \"consent\" : \"CURRENT\"\n  }"
    private val withEnergy = allOn.replace(energyOff, energyOn)
    private val q1 = "0b7e4c1a-6f52-4d38-8a90-1c3e5d7f9b01" // NAP 09:00-09:40Z = 10:00 in Amsterdam
    private val q2 = "0b7e4c1a-6f52-4d38-8a90-1c3e5d7f9b02" // DOWN 11:00-11:45Z = 12:00, 52 to 43
    private val tags = DayTags
    private var zone: TimeZone? = null

    @BeforeTest fun pinZone() { zone = TimeZone.getDefault(); TimeZone.setDefault(TimeZone.getTimeZone("Europe/Amsterdam")) }
    @AfterTest fun restore() { zone?.let { TimeZone.setDefault(it) } }

    /** The fixture's day with the questions named (null = leave the list as it is, absent = no key at all), its moments, and extra moments at 12:00Z. */
    private fun dayJson(vararg keep: String, moments: Boolean = true, extra: Int = 0, noQuestionsKey: Boolean = false): String {
        val o = ApiJson.parseToJsonElement(File(fixtures, "adr34-energy-day-questions.json").readText()).jsonObject
        val qs = o.getValue("questions").jsonArray.filter { it.jsonObject.getValue("id").jsonPrimitive.content in keep }
        val own = if (moments) o.getValue("moments").jsonArray else JsonArray(emptyList())
        val more = (1..extra).map { n ->
            ApiJson.parseToJsonElement("""{"id":"8f0c5a2e-3d41-4b7a-9c10-5d2e7a6b1f${(10 + n)}","category":"NAP","ownCategory":null,"at":"2026-12-07T0${(n % 9) + 1}:00:00Z","minutes":20,"effect":null,"asked":false}""")
        }
        val base = o + ("moments" to JsonArray(own + more))
        return JsonObject(if (noQuestionsKey) base - "questions" else base + ("questions" to JsonArray(qs))).toString()
    }

    /** The server after a tile: the day without the answered question and with the moment the app made (its id comes from the PUT's path). */
    private fun dayWithMoment(id: String, vararg keep: String): String {
        val o = ApiJson.parseToJsonElement(dayJson(*keep)).jsonObject
        val made = ApiJson.parseToJsonElement("""{"id":"$id","category":"VISIT","ownCategory":null,"at":"2026-12-07T09:00:00Z","minutes":40,"effect":null,"asked":true}""")
        return JsonObject(o + ("moments" to JsonArray(listOf(made) + o.getValue("moments").jsonArray))).toString()
    }

    private class Rig {
        var dayAfterTile: ((String) -> String)? = null
        private var made: String? = null
        val routes = object : HashMap<String, String>() {
            override fun get(key: String): String? {
                val after = dayAfterTile
                val id = made
                if (key == "/api/energy/day" && after != null && id != null) return after(id)
                return super.get(key) ?: if (key.startsWith("PUT /api/energy/moments/")) {
                    val new = key.substringAfterLast('/')
                    made = new
                    """{"id":"$new","category":"VISIT","ownCategory":null,"at":"2026-12-07T09:00:00Z","minutes":40,"date":"2026-12-07","asked":true}"""
                } else if (key.startsWith("DELETE /api/energy/moments/")) "204 " else null
            }
        }
        val writes = mutableListOf<String>()
        val gates = mutableMapOf<String, CompletableDeferred<Unit>>()
        var host: AppHost? = null
    }

    private fun ComposeUiTest.open(day: String, a11y: PlatformA11y? = null, setup: Rig.() -> Unit = {}): Rig {
        val rig = Rig()
        rig.routes += mapOf(
            "/api/functions" to withEnergy, "/api/energy/day" to day, "/api/energy/categories" to File(fixtures, "adr34-energy-categories.json").readText(),
            "PUT /api/energy/questions/$q1/nothing" to "204 ", "PUT /api/energy/questions/$q2/nothing" to "204 ",
            "DELETE /api/energy/questions/$q1/nothing" to "204 ", "DELETE /api/energy/questions/$q2/nothing" to "204 ",
        )
        rig.setup()
        dev.opencoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl", AppSettings.INITIAL_TAB to "energy")))
        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = rig.routes, writes = rig.writes, gates = rig.gates))
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember { AppHost(settings, { api }, scope, initialAuth = AuthState.Ready, todayDate = { "2026-12-07" }, minuteOfDay = { 12 * 60 }).also { rig.host = it } }
            App(settings, apiFor = { api }, host = host, darkOverride = false, a11yOverride = a11y, todayDate = { "2026-12-07" })
        }
        waitUntil(timeoutMillis = 10_000) { tagged(tags.NUMBER) }
        waitForIdle()
        return rig
    }

    private fun SemanticsNodeInteractionsProvider.tagged(tag: String, merged: Boolean = false) = onAllNodesWithTag(tag, useUnmergedTree = !merged).fetchSemanticsNodes().isNotEmpty()
    private fun SemanticsNodeInteractionsProvider.count(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size
    private fun SemanticsNodeInteractionsProvider.nodes(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes()
    private fun SemanticsNodeInteractionsProvider.describe(tag: String, i: Int = 0) = nodes(tag)[i].config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()
    private fun SemanticsNodeInteractionsProvider.top(tag: String, i: Int = 0) = nodes(tag)[i].boundsInRoot.top
    private fun Rig.store() = checkNotNull(host).stores.energyDay
    private fun question(id: String) = ApiJson.decodeFromString<dev.opencoach.mobile.api.EnergyDay>(File(fixtures, "adr34-energy-day-questions.json").readText()).questions.orEmpty().first { it.id == id }

    // ---- point 1: the dot in the chart ----

    @Test
    fun `a dot stands in the chart for each question with its question read aloud`() = runDesktopComposeUiTest(393, 1800) {
        open(dayJson(q1, q2))
        waitUntil(timeoutMillis = 10_000) { count(tags.DOT) == 2 }
        assertEquals(EnergyQuestions.aloud(nl, question(q1)), describe(tags.DOT, 0))
        assertEquals(EnergyQuestions.aloud(nl, question(q2)), describe(tags.DOT, 1))
        assertTrue(describe(tags.DOT, 1).orEmpty().contains("12:00") && describe(tags.DOT, 1).orEmpty().contains("52") && describe(tags.DOT, 1).orEmpty().contains("43"), describe(tags.DOT, 1))
    }

    @Test
    fun `the dot's hit area is 56 by 56`() = runDesktopComposeUiTest(393, 1800) {
        open(dayJson(q1, q2))
        waitUntil(timeoutMillis = 10_000) { count(tags.DOT) == 2 }
        for (n in nodes(tags.DOT)) {
            assertEquals(56f, n.boundsInRoot.width, 0.6f)
            assertEquals(56f, n.boundsInRoot.height, 0.6f)
        }
    }

    @Test
    fun `markers and dots are read in the order of their time`() = runDesktopComposeUiTest(393, 1800) {
        open(dayJson(q1, q2))
        waitUntil(timeoutMillis = 10_000) { count(tags.DOT) == 2 }
        // the answered moment (13:30) is composed after the dots (10:00, 12:00): the tree's order is the time's order, which a screen reader follows
        val order = onAllNodesWithTag(tags.CHART, useUnmergedTree = true).fetchSemanticsNodes().first().children
            .filter { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag) in setOf(tags.DOT, tags.MARKER) }
        assertEquals(listOf(tags.DOT, tags.DOT, tags.MARKER), order.map { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag) })
        assertEquals(order.map { it.boundsInRoot.left }.sorted(), order.map { it.boundsInRoot.left }, "left to right = early to late")
    }

    @Test
    fun `the chart's description names the times of the questions`() = runDesktopComposeUiTest(393, 1800) {
        open(dayJson(q1, q2))
        waitUntil(timeoutMillis = 10_000) { count(tags.DOT) == 2 }
        assertTrue(describe(tags.CHART).orEmpty().contains(nl.energy.fill("energy.chart.alt.questions", "list" to "10:00, 12:00")), describe(tags.CHART))
    }

    @Test
    fun `a tap on a dot and a tap on a row open the question's sheet`() = runDesktopComposeUiTest(393, 1800) {
        open(dayJson(q1, q2))
        waitUntil(timeoutMillis = 10_000) { count(tags.DOT) == 2 }
        onAllNodesWithTag(tags.DOT, useUnmergedTree = true)[1].performClick()
        waitUntil(timeoutMillis = 5_000) { tagged(tags.Q_SHEET) }
        assertTrue(tagged(dev.opencoach.mobile.ui.screens.energy.QUESTION_PROMISE_TAG))
        onNodeWithTag(tags.SHEET_CLOSE).performClick()
        waitUntil(timeoutMillis = 5_000) { !tagged(tags.Q_SHEET) }
        onAllNodesWithTag(tags.Q_ROW, useUnmergedTree = true)[0].performClick()
        waitUntil(timeoutMillis = 5_000) { tagged(tags.Q_SHEET) }
        // a sentence stands in its row and, for the question that is open, in the sheet too
        assertEquals(1, onAllNodesWithText(nl.energy.fill("energy.question.DOWN", "before" to "52", "after" to "43"), useUnmergedTree = true).fetchSemanticsNodes().size, "the 12:00 question is only in its row")
        assertEquals(2, onAllNodesWithText(nl.energy["energy.question.NAP"], useUnmergedTree = true).fetchSemanticsNodes().size, "the first row is the 10:00 one: row and sheet")
        assertFalse(tagged(tags.NUMBER, merged = true), "the page behind the sheet is hidden from accessibility")
    }

    // ---- point 2: the rows and their line ----

    @Test
    fun `question rows stand between the moments by their start and say their question aloud`() = runDesktopComposeUiTest(393, 1800)  {
        open(dayJson(q1, q2))
        waitUntil(timeoutMillis = 10_000) { count(tags.Q_ROW) == 2 }
        assertEquals(EnergyQuestions.aloud(nl, question(q1)), describe(tags.Q_ROW, 0))
        assertEquals(EnergyQuestions.aloud(nl, question(q2)), describe(tags.Q_ROW, 1))
        assertTrue(top(tags.Q_ROW, 0) < top(tags.Q_ROW, 1))
        assertTrue(top(tags.Q_ROW, 1) < top(tags.MOMENT_ROW), "the answered moment of 13:30 comes after both questions")
        // one spoken node: nothing of the row is read as a text of its own
        assertTrue(onAllNodesWithText(nl.energy["energy.question.ask"]).fetchSemanticsNodes().isEmpty(), "the merged tree holds no text of the row")
    }

    @Test
    fun `at large text the question's sign stands beside the first line of its row and at the usual size in the middle`() {
        for ((a11y, atTop) in listOf<Pair<PlatformA11y?, Boolean>>(null to false, PlatformA11y.Ax5 to true)) runDesktopComposeUiTest(393, 3000) {
            open(dayJson(q1, q2), a11y)
            waitUntil(timeoutMillis = 10_000) { count(tags.Q_ROW) == 2 }
            val row = nodes(tags.Q_ROW).first().boundsInRoot
            val sign = nodes(tags.Q_SIGN).first().boundsInRoot
            val fromTop = sign.top - row.top
            val fromBottom = row.bottom - sign.bottom
            if (atTop) assertTrue(fromTop < 16f && fromBottom > 100f, "the sign is at the top of a tall row: $fromTop from the top, $fromBottom from the bottom")
            else assertTrue(kotlin.math.abs(fromTop - fromBottom) < 4f, "the sign is in the middle: $fromTop and $fromBottom")
        }
    }

    @Test
    fun `no Nog niets vastgelegd with a question and none when there is nothing to ask`() = runDesktopComposeUiTest(393, 1800) {
        open(dayJson(q1, moments = false))
        waitUntil(timeoutMillis = 10_000) { count(tags.Q_ROW) == 1 }
        assertTrue(onAllNodesWithText(nl.energy["energy.moments.none"], useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `with an empty list of questions the screen draws no dot no row no status region and no fourth explaining line`() = runDesktopComposeUiTest(393, 1800) {
        noQuestionsAtAll(dayJson())
    }

    @Test
    fun `with no questions key at all as an old server sends the screen draws no dot no row no status region and no fourth explaining line`() = runDesktopComposeUiTest(393, 1800) {
        noQuestionsAtAll(dayJson(noQuestionsKey = true))
    }

    private fun ComposeUiTest.noQuestionsAtAll(day: String) {
        open(day)
        waitForIdle()
        assertEquals(0, count(tags.DOT))
        assertEquals(0, count(tags.Q_ROW))
        assertEquals(0, count(tags.STATUS))
        onNodeWithTag(tags.EXPLAIN).performClick()
        waitForIdle()
        assertEquals(0, count(tags.EXPLAIN4))
    }

    @Test
    fun `an answer of Niets bijzonders puts its line in the place of the row with Ongedaan maken that keeps its room after ten seconds`() {
        for (a11y in listOf<PlatformA11y?>(null, PlatformA11y.Ax5)) runDesktopComposeUiTest(393, 3000) {
            val rig = open(dayJson(q1, q2), a11y)
            waitUntil(timeoutMillis = 10_000) { count(tags.Q_ROW) == 2 }
            rig.routes["/api/energy/day"] = dayJson(q2)
            onAllNodesWithTag(tags.Q_ROW, useUnmergedTree = true)[0].performClick()
            waitUntil(timeoutMillis = 5_000) { tagged(tags.Q_NOTHING) }
            onNodeWithTag(tags.Q_NOTHING).performClick()
            waitUntil(timeoutMillis = 5_000) { tagged(tags.Q_LINE) }
            waitForIdle()
            assertEquals(1, count(tags.Q_ROW), "the question's row is gone")
            assertEquals(1, count(tags.DOT), "and so is its dot")
            assertTrue(tagged(tags.Q_LINE_UNDO), "the verb is there")
            val line = top(tags.Q_LINE)
            val below = top(tags.Q_ROW)
            assertTrue(line < below, "the line stands where the row was: above the other question")
            waitUntil(timeoutMillis = 20_000) { !tagged(tags.Q_LINE_UNDO) }
            waitForIdle()
            assertTrue(tagged(tags.Q_LINE), "the line stays")
            assertTrue(tagged(tags.Q_LINE_ROOM), "the room of the verb stays")
            assertEquals(line, top(tags.Q_LINE), 0.5f, "the line did not move")
            assertEquals(below, top(tags.Q_ROW), 0.5f, "nor did the row under it")
        }
    }

    @Test
    fun `a failed Niets bijzonders puts dot and row back with the failure in the row`() = runDesktopComposeUiTest(393, 1800) {
        val rig = open(dayJson(q1, q2))
        waitUntil(timeoutMillis = 10_000) { count(tags.Q_ROW) == 2 }
        rig.routes["PUT /api/energy/questions/$q1/nothing"] = "500 {}"
        onAllNodesWithTag(tags.DOT, useUnmergedTree = true)[0].performClick()
        waitUntil(timeoutMillis = 5_000) { tagged(tags.Q_NOTHING) }
        onNodeWithTag(tags.Q_NOTHING).performClick()
        waitUntil(timeoutMillis = 5_000) { tagged(tags.Q_FAIL) }
        waitForIdle()
        assertEquals(2, count(tags.Q_ROW))
        assertEquals(2, count(tags.DOT))
        assertEquals(1, count(tags.Q_FAIL))
        assertEquals(0, count(tags.Q_LINE), "the failure is not the page's one line")
        assertTrue(top(tags.Q_FAIL) > top(tags.Q_ROW, 0) && top(tags.Q_FAIL) < top(tags.Q_ROW, 1), "in the row of the question that failed")
        assertTrue(onAllNodesWithText(nl.energy["energy.saveFailed"], useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun `Nog n counts the moments only and a question row is never behind it`() = runDesktopComposeUiTest(393, 2400) {
        open(dayJson(q1, q2, extra = 9))
        waitUntil(timeoutMillis = 10_000) { count(tags.Q_ROW) == 2 }
        // ten moments (the answered one and nine): eight are drawn, two are behind "Nog 2"
        assertEquals(nl.energy.fill("energy.moments.more", "n" to "2"), onAllNodesWithTag(tags.MORE, useUnmergedTree = true).fetchSemanticsNodes().first().let { n ->
            onAllNodesWithText(nl.energy.fill("energy.moments.more", "n" to "2"), useUnmergedTree = true).fetchSemanticsNodes().first().config.getOrNull(SemanticsProperties.Text)?.first()?.text.also { checkNotNull(n) }
        })
    }

    // ---- point 3: one status region, focus, scroll, the fourth line ----

    @Test
    fun `the status region says a question's line once and the visible line is hidden from it while the verb is not`() = runDesktopComposeUiTest(393, 1800) {
        val rig = open(dayJson(q1, q2))
        waitUntil(timeoutMillis = 10_000) { count(tags.Q_ROW) == 2 }
        assertEquals("", describe(tags.STATUS), "nothing is said for the new dots")
        rig.routes["/api/energy/day"] = dayJson(q2)
        onAllNodesWithTag(tags.DOT, useUnmergedTree = true)[0].performClick()
        waitUntil(timeoutMillis = 5_000) { tagged(tags.Q_NOTHING) }
        onNodeWithTag(tags.Q_NOTHING).performClick()
        waitUntil(timeoutMillis = 5_000) { tagged(tags.Q_LINE) }
        waitForIdle()
        assertEquals(nl.energy["energy.question.gone"], describe(tags.STATUS))
        assertTrue(onAllNodesWithText(nl.energy["energy.question.gone"]).fetchSemanticsNodes().isEmpty(), "the visible line is not in the tree an accessibility service reads")
        assertTrue(tagged(tags.Q_LINE_UNDO, merged = true), "the verb is")
    }

    @Test
    fun `after Niets bijzonders focus stands on the list's heading`() = runDesktopComposeUiTest(393, 1800) {
        val rig = open(dayJson(q1, q2))
        waitUntil(timeoutMillis = 10_000) { count(tags.Q_ROW) == 2 }
        rig.routes["/api/energy/day"] = dayJson(q2)
        onAllNodesWithTag(tags.DOT, useUnmergedTree = true)[0].performClick()
        waitUntil(timeoutMillis = 5_000) { tagged(tags.Q_NOTHING) }
        onNodeWithTag(tags.Q_NOTHING).performClick()
        waitUntil(timeoutMillis = 5_000) { tagged(tags.Q_LINE) }
        waitForIdle()
        onNodeWithTag(tags.LIST_HEADING, useUnmergedTree = true).assertIsFocused()
    }

    @Test
    fun `a failed answer moves focus to its row when nothing else holds it`()= runDesktopComposeUiTest(393, 1800) {
        val rig = open(dayJson(q1, q2))
        waitUntil(timeoutMillis = 10_000) { count(tags.Q_ROW) == 2 }
        rig.routes["PUT /api/energy/questions/$q1/nothing"] = "500 {}"
        rig.store().answerNothing(question(q1))
        waitUntil(timeoutMillis = 5_000) { tagged(tags.Q_FAIL) }
        waitForIdle()
        onAllNodesWithTag(tags.Q_ROW, useUnmergedTree = true)[0].assertIsFocused()
    }

    @Test
    fun `a failed answer leaves focus on another control that holds it`() = runDesktopComposeUiTest(393, 1800) {
        val rig = open(dayJson(q1, q2))
        waitUntil(timeoutMillis = 10_000) { count(tags.Q_ROW) == 2 }
        val gate = CompletableDeferred<Unit>()
        rig.gates["PUT /api/energy/questions/$q1/nothing"] = gate
        rig.routes["PUT /api/energy/questions/$q1/nothing"] = "500 {}"
        rig.store().answerNothing(question(q1))
        waitForIdle()
        onNodeWithTag(tags.LOG).requestFocus()
        waitForIdle()
        onNodeWithTag(tags.LOG).assertIsFocused()
        gate.complete(Unit)
        waitUntil(timeoutMillis = 5_000) { tagged(tags.Q_FAIL) }
        waitForIdle()
        onNodeWithTag(tags.LOG).assertIsFocused()
    }

    @Test
    fun `a failed answer leaves focus alone while a sheet is open`() = runDesktopComposeUiTest(393, 1800) {
        val rig = open(dayJson(q1, q2))
        waitUntil(timeoutMillis = 10_000) { count(tags.Q_ROW) == 2 }
        val gate = CompletableDeferred<Unit>()
        rig.gates["PUT /api/energy/questions/$q1/nothing"] = gate
        rig.routes["PUT /api/energy/questions/$q1/nothing"] = "500 {}"
        rig.store().answerNothing(question(q1))
        waitForIdle()
        onAllNodesWithTag(tags.DOT, useUnmergedTree = true)[0].performClick()
        waitUntil(timeoutMillis = 5_000) { tagged(tags.Q_SHEET) }
        waitForIdle()
        gate.complete(Unit)
        waitUntil(timeoutMillis = 5_000) { rig.store().failures.value.isNotEmpty() }
        waitForIdle()
        assertTrue(tagged(tags.Q_SHEET), "the sheet is still open")
        onNodeWithTag(dev.opencoach.mobile.ui.screens.energy.SHEET_TITLE_TAG, useUnmergedTree = true).assertIsFocused()
    }

    @Test
    fun `after a tile focus stands on the new row and its line is under it`() = runDesktopComposeUiTest(393, 1800) {
        val rig = open(dayJson(q1, q2)) { dayAfterTile = { id -> dayWithMoment(id, q2) } }
        waitUntil(timeoutMillis = 10_000) { count(tags.Q_ROW) == 2 }
        rig.store().answerQuestion(question(q1), LogTarget(EnergyCategory.VISIT, null))
        waitUntil(timeoutMillis = 5_000) { tagged(tags.Q_LINE) }
        waitForIdle()
        assertEquals(1, count(tags.Q_ROW), "the question's row went, the moment's came")
        assertEquals(2, count(tags.MOMENT_ROW))
        assertTrue(top(tags.Q_LINE) > top(tags.MOMENT_ROW, 0) && top(tags.Q_LINE) < top(tags.Q_ROW, 0), "the line stands under the new row, above the next question")
        onAllNodesWithTag(tags.MOMENT_ROW, useUnmergedTree = true)[0].assertIsFocused()
        assertEquals(nl.energy.fill("energy.log.done", "category" to nl.energy["energy.cat.VISIT"], "time" to EnergyChart.hhmm(question(q1).start)), describe(tags.STATUS))
    }

    @Test
    fun `the page scrolls just far enough that the line stands above the tab bar`() {
        for (a11y in listOf<PlatformA11y?>(null, PlatformA11y.Ax5)) runDesktopComposeUiTest(393, 520) {
            val rig = open(dayJson(q1, q2, extra = 6), a11y)
            waitUntil(timeoutMillis = 10_000) { count(tags.Q_ROW) == 2 }
            val tabBar = 520f - TabBarClearance.value
            // the question stands below what the window shows above the tab bar: without a scroll the line would be out of sight
            // (positionInRoot: boundsInRoot is cut at the scroll area's edge and says 0 for a node outside it)
            assertTrue(nodes(tags.Q_ROW).first().positionInRoot.y > tabBar, "the row is out of view at the start: ${nodes(tags.Q_ROW).first().positionInRoot.y}")
            rig.routes["/api/energy/day"] = dayJson(q2, extra = 6)
            rig.store().answerNothing(question(q1))
            waitUntil(timeoutMillis = 5_000) { tagged(tags.Q_LINE) }
            waitForIdle()
            val node = nodes(tags.Q_LINE).first()
            val bottom = node.positionInRoot.y + node.size.height
            assertTrue(bottom <= tabBar + 1f, "the line ends at $bottom, the tab bar starts at $tabBar")
            assertTrue(node.positionInRoot.y >= 0f, "and has not left at the top: ${node.positionInRoot.y}")
        }
    }

    // ---- brief 339-H: the fixes after the reviews ----

    private fun SemanticsNodeInteractionsProvider.focused(tag: String, i: Int = 0) = nodes(tag)[i].config.getOrNull(SemanticsProperties.Focused) == true

    @Test
    fun `a focused row that a read takes away hands its focus to the list's heading`() = runDesktopComposeUiTest(393, 1800) {
        val rig = open(dayJson(q1, q2))
        waitUntil(timeoutMillis = 10_000) { count(tags.Q_ROW) == 2 }
        onAllNodesWithTag(tags.Q_ROW, useUnmergedTree = true)[0].requestFocus()
        waitForIdle()
        assertTrue(focused(tags.Q_ROW, 0))
        rig.routes["/api/energy/day"] = dayJson(q2) // another device answered the first
        rig.store().read()
        waitUntil(timeoutMillis = 5_000) { count(tags.Q_ROW) == 1 }
        waitForIdle()
        onNodeWithTag(tags.LIST_HEADING, useUnmergedTree = true).assertIsFocused()
    }

    @Test
    fun `a row that a read leaves in place keeps its focus and another control that holds focus keeps it`() = runDesktopComposeUiTest(393, 1800) {
        val rig = open(dayJson(q1, q2))
        waitUntil(timeoutMillis = 10_000) { count(tags.Q_ROW) == 2 }
        onAllNodesWithTag(tags.Q_ROW, useUnmergedTree = true)[1].requestFocus()
        waitForIdle()
        rig.routes["/api/energy/day"] = dayJson(q2) // the first goes, the focused second stays
        rig.store().read()
        waitUntil(timeoutMillis = 5_000) { count(tags.Q_ROW) == 1 }
        waitForIdle()
        assertTrue(focused(tags.Q_ROW, 0), "the row that is still there keeps its focus")
        // focus on a row, then on another control; the row goes: the other control keeps it
        rig.routes["/api/energy/day"] = dayJson(q1, q2)
        rig.store().owe()
        rig.store().read()
        waitUntil(timeoutMillis = 5_000) { count(tags.Q_ROW) == 2 }
        onAllNodesWithTag(tags.Q_ROW, useUnmergedTree = true)[0].requestFocus()
        waitForIdle()
        onNodeWithTag(tags.LOG).requestFocus()
        waitForIdle()
        rig.routes["/api/energy/day"] = dayJson(q2)
        rig.store().read()
        waitUntil(timeoutMillis = 5_000) { count(tags.Q_ROW) == 1 }
        waitForIdle()
        onNodeWithTag(tags.LOG).assertIsFocused()
    }

    @Test
    fun `a failed answer leaves focus alone while the check's flow is open`() = runDesktopComposeUiTest(393, 1800) {
        val rig = open(dayJson(q1, q2))
        waitUntil(timeoutMillis = 10_000) { count(tags.Q_ROW) == 2 }
        val gate = CompletableDeferred<Unit>()
        rig.gates["PUT /api/energy/questions/$q1/nothing"] = gate
        rig.routes["PUT /api/energy/questions/$q1/nothing"] = "500 {}"
        rig.store().answerNothing(question(q1))
        waitForIdle()
        rig.store().openFlow(0)
        waitUntil(timeoutMillis = 5_000) { tagged(dev.opencoach.mobile.ui.screens.energy.BatteryTags.FLOW) }
        gate.complete(Unit)
        waitUntil(timeoutMillis = 5_000) { rig.store().failures.value.isNotEmpty() }
        waitForIdle()
        assertTrue(nodes(tags.Q_ROW).none { it.config.getOrNull(SemanticsProperties.Focused) == true }, "no row behind the flow took the focus")
    }

    @Test
    fun `a read that adds an earlier moment leaves the focus on the same moment`() = runDesktopComposeUiTest(393, 1800) {
        val rig = open(dayJson(q1, moments = true))
        waitUntil(timeoutMillis = 10_000) { count(tags.MOMENT_ROW) == 1 }
        val name = describe(tags.MOMENT_ROW, 0)
        onAllNodesWithTag(tags.MOMENT_ROW, useUnmergedTree = true)[0].requestFocus()
        waitForIdle()
        rig.routes["/api/energy/day"] = dayJson(q1, extra = 1) // a moment of 02:00 in the morning comes in above it
        rig.store().read()
        waitUntil(timeoutMillis = 5_000) { count(tags.MOMENT_ROW) == 2 }
        waitForIdle()
        assertEquals(name, describe(tags.MOMENT_ROW, 1), "the old moment is now the second row")
        assertTrue(focused(tags.MOMENT_ROW, 1) && !focused(tags.MOMENT_ROW, 0), "and it still holds the focus")
    }

    @Test
    fun `the same words twice are announced twice and where the platform announces the region carries no live region`() {
        dev.opencoach.mobile.ui.platform.Announce.forceNative = true
        dev.opencoach.mobile.ui.platform.Announce.posted.clear()
        try {
            runDesktopComposeUiTest(393, 1800) {
                val rig = open(dayJson(q1, q2))
                waitUntil(timeoutMillis = 10_000) { count(tags.Q_ROW) == 2 }
                rig.routes["PUT /api/energy/questions/$q1/nothing"] = "500 {}"
                rig.routes["PUT /api/energy/questions/$q2/nothing"] = "500 {}"
                rig.store().answerNothing(question(q1))
                waitUntil(timeoutMillis = 10_000) { dev.opencoach.mobile.ui.platform.Announce.posted.size == 1 }
                rig.store().answerNothing(question(q2))
                waitUntil(timeoutMillis = 10_000) { dev.opencoach.mobile.ui.platform.Announce.posted.size == 2 }
                val said = dev.opencoach.mobile.ui.platform.Announce.posted
                assertEquals(said[0], said[1], "equal failures in a row are both said")
                assertEquals(nl.energy["energy.saveFailed"], said[0])
                assertEquals(null, nodes(tags.STATUS).single().config.getOrNull(SemanticsProperties.LiveRegion), "no live region where it is announced natively: never said twice")
            }
        } finally {
            dev.opencoach.mobile.ui.platform.Announce.forceNative = false
        }
    }

    @Test
    fun `on the JVM the region stays a live region and nothing is posted`() = runDesktopComposeUiTest(393, 1800) {
        dev.opencoach.mobile.ui.platform.Announce.posted.clear()
        val rig = open(dayJson(q1, q2))
        waitUntil(timeoutMillis = 10_000) { count(tags.Q_ROW) == 2 }
        rig.routes["PUT /api/energy/questions/$q1/nothing"] = "500 {}"
        rig.store().answerNothing(question(q1))
        waitUntil(timeoutMillis = 5_000) { tagged(tags.Q_FAIL) }
        waitForIdle()
        assertTrue(nodes(tags.STATUS).single().config.getOrNull(SemanticsProperties.LiveRegion) != null)
        assertEquals(emptyList(), dev.opencoach.mobile.ui.platform.Announce.posted)
    }

    @Test
    fun `the chart is a traversal group and its spots are read in the order of their time`() = runDesktopComposeUiTest(393, 1800) {
        open(dayJson(q1, q2))
        waitUntil(timeoutMillis = 10_000) { count(tags.DOT) == 2 }
        val chart = nodes(tags.CHART).single()
        assertEquals(true, chart.config.getOrNull(SemanticsProperties.IsTraversalGroup))
        val spots = chart.children.filter { it.config.getOrNull(SemanticsProperties.TestTag) in setOf(tags.DOT, tags.MARKER) }
        val index = spots.map { it.config.getOrNull(SemanticsProperties.TraversalIndex) }
        assertEquals(listOf(0f, 1f, 2f), index)
    }

    @Test
    fun `energy explain 4 is the fourth explaining line once a question was on the page`()= runDesktopComposeUiTest(393, 1800) {
        open(dayJson(q1, q2))
        waitUntil(timeoutMillis = 10_000) { count(tags.Q_ROW) == 2 }
        onNodeWithTag(tags.EXPLAIN).performClick()
        waitForIdle()
        assertEquals(nl.energy["energy.explain.4"], onAllNodesWithTag(tags.EXPLAIN4, useUnmergedTree = true).fetchSemanticsNodes().single().config.getOrNull(SemanticsProperties.Text)?.first()?.text)
    }
}
