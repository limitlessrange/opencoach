package dev.opencoach.mobile.ui

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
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
import dev.opencoach.mobile.ui.screens.energy.DayTags
import dev.opencoach.mobile.ui.screens.energy.EnergyStart
import dev.opencoach.mobile.ui.screens.energy.QUESTION_GRID_TAG
import dev.opencoach.mobile.ui.screens.energy.QUESTION_PROMISE_TAG
import dev.opencoach.mobile.ui.screens.energy.SHEET_FOOTER_TAG
import dev.opencoach.mobile.ui.screens.energy.SHEET_TITLE_TAG
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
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
 * ADR 0034 section 20.14 in Compose, part 2 of brief 339-E: the question's sheet (point 5), the own-activity sheet from it (point 6), and the rest of
 * point 9 (a tap on "Ongedaan maken", the verb going while it holds focus, a late moment, Gisteren's `visible`). The day is the contract fixture
 * `adr34-energy-day-questions.json`; the zone is pinned to Amsterdam. Test names hold no colon or comma (illegal on iOS).
 */
@OptIn(ExperimentalTestApi::class)
class EnergyQuestionSheetUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private val nl = Lang.NL
    private val allOn = File(fixtures, "adr33-functions-all-on.json").readText()
    private val energyOff = "\"energy\" : {\n    \"on\" : false,\n    \"why\" : null,\n    \"consent\" : \"NONE\"\n  }"
    private val energyOn = "\"energy\" : {\n    \"on\" : true,\n    \"why\" : null,\n    \"consent\" : \"CURRENT\"\n  }"
    private val withEnergy = allOn.replace(energyOff, energyOn)
    private val q1 = "0b7e4c1a-6f52-4d38-8a90-1c3e5d7f9b01"
    private val q2 = "0b7e4c1a-6f52-4d38-8a90-1c3e5d7f9b02"
    private val tags = DayTags
    private var zone: TimeZone? = null

    @BeforeTest fun pinZone() { zone = TimeZone.getDefault(); TimeZone.setDefault(TimeZone.getTimeZone("Europe/Amsterdam")) }
    @AfterTest fun restore() { zone?.let { TimeZone.setDefault(it) } }

    private fun dayJson(vararg keep: String, date: String? = null): String {
        val o = ApiJson.parseToJsonElement(File(fixtures, "adr34-energy-day-questions.json").readText()).jsonObject
        val qs = o.getValue("questions").jsonArray.filter { it.jsonObject.getValue("id").jsonPrimitive.content in keep }
        val base = o + ("questions" to JsonArray(qs))
        return JsonObject(if (date != null) base + ("date" to JsonPrimitive(date)) else base).toString()
    }

    /** The server after a tile: the day without the answered question and with the moment the app made (its id comes from the PUT's path). */
    private fun dayWithMoment(id: String, vararg keep: String): String {
        val o = ApiJson.parseToJsonElement(dayJson(*keep)).jsonObject
        val made = ApiJson.parseToJsonElement("""{"id":"$id","category":"VISIT","ownCategory":null,"at":"2026-12-07T09:00:00Z","minutes":40,"effect":null,"asked":true}""")
        return JsonObject(o + ("moments" to JsonArray(listOf(made) + o.getValue("moments").jsonArray))).toString()
    }

    private fun fixtureDay(name: String) = File(fixtures, "adr34-energy-day-$name.json").readText()

    private fun cats(own: Int) = """{"fixed":["VISIT","GROCERIES","THERAPY","NAP","REST","SCREEN"],"own":[${(1..own).joinToString(",") { """{"id":$it,"name":"Activiteit $it","icon":"STAR"}""" }}],"ownMax":5}"""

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

    private fun ComposeUiTest.open(day: String, a11y: PlatformA11y? = null, own: Int = 1, detail: String? = null, setup: Rig.() -> Unit = {}): Rig {
        val rig = Rig()
        rig.routes += mapOf(
            "/api/functions" to withEnergy, "/api/energy/day" to day, "/api/energy/categories" to cats(own),
            "PUT /api/energy/questions/$q1/nothing" to "204 ", "PUT /api/energy/questions/$q2/nothing" to "204 ",
            "DELETE /api/energy/questions/$q1/nothing" to "204 ", "DELETE /api/energy/questions/$q2/nothing" to "204 ",
        )
        rig.setup()
        dev.opencoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val start = mutableMapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl", AppSettings.INITIAL_TAB to "energy")
        if (detail != null) start[AppSettings.INITIAL_DETAIL] = detail
        val settings = AppSettings(InMemoryStore(start))
        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = rig.routes, writes = rig.writes, gates = rig.gates))
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember { AppHost(settings, { api }, scope, initialAuth = AuthState.Ready, todayDate = { "2026-12-07" }, minuteOfDay = { 12 * 60 }).also { rig.host = it } }
            App(settings, apiFor = { api }, host = host, darkOverride = false, a11yOverride = a11y, todayDate = { "2026-12-07" })
        }
        waitUntil(timeoutMillis = 10_000) { tagged(if (detail != null) tags.ROOT else tags.NUMBER) }
        waitForIdle()
        return rig
    }

    private fun SemanticsNodeInteractionsProvider.tagged(tag: String, merged: Boolean = false) = onAllNodesWithTag(tag, useUnmergedTree = !merged).fetchSemanticsNodes().isNotEmpty()
    private fun SemanticsNodeInteractionsProvider.count(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size
    private fun SemanticsNodeInteractionsProvider.nodes(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes()
    private fun SemanticsNodeInteractionsProvider.textNodes(text: String) = onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes()
    private fun Rig.store() = checkNotNull(host).stores.energyDay
    private fun Rig.writesTo(prefix: String) = synchronized(writes) { writes.filter { it.startsWith(prefix) } }
    private fun question(id: String) = ApiJson.decodeFromString<dev.opencoach.mobile.api.EnergyDay>(File(fixtures, "adr34-energy-day-questions.json").readText()).questions.orEmpty().first { it.id == id }

    private fun ComposeUiTest.openSheetByDot(i: Int = 0) {
        waitUntil(timeoutMillis = 10_000) { count(tags.DOT) >= i + 1 }
        onAllNodesWithTag(tags.DOT, useUnmergedTree = true)[i].performScrollTo().performClick()
        waitUntil(timeoutMillis = 5_000) { tagged(tags.Q_SHEET) }
        waitForIdle()
    }

    /** A tile's name is its contentDescription (its Text is cleared: one spoken node). */
    private fun SemanticsNodeInteractionsProvider.tileNodes(name: String) = onAllNodesWithContentDescription(name, useUnmergedTree = true).fetchSemanticsNodes()
    private fun ComposeUiTest.tile(key: String) = onAllNodesWithContentDescription(nl.energy[key], useUnmergedTree = true).onFirst()

    // ---- point 5: the question's sheet ----

    @Test
    fun `the sheet holds the heading the sentence the two private lines and the grid with its add tile`() = runDesktopComposeUiTest(393, 1800) {
        open(dayJson(q1, q2))
        openSheetByDot(0)
        assertEquals(nl.energy["energy.question.ask"], nodes(SHEET_TITLE_TAG).single().config.getOrNull(SemanticsProperties.Text)?.first()?.text, "Wat deed je hier?")
        // one paragraph, under the grid: the last of what scrolls (339-H part 2)
        val promise = nodes(QUESTION_PROMISE_TAG).single()
        assertEquals(nl.energy["energy.question.private"] + " " + nl.energy["energy.question.after"], promise.config.getOrNull(SemanticsProperties.Text)?.first()?.text)
        assertTrue(promise.boundsInRoot.top >= nodes(QUESTION_GRID_TAG).single().boundsInRoot.bottom - 0.5f, "the promise stands under the grid")
        assertEquals(1, count(QUESTION_GRID_TAG))
        for (c in EnergyCategory.entries.filter { it != EnergyCategory.UNKNOWN }) assertEquals(1, tileNodes(nl.energy["energy.cat.${c.name}"]).size, c.name)
        assertEquals(1, tileNodes("Activiteit 1").size)
        assertEquals(1, count(tags.ADD_OWN), "room for one more: the add tile")
        assertTrue(textNodes(nl.energy["energy.log.limit"]).isEmpty())
        assertEquals(1, count(tags.Q_NOTHING))
        assertFalse(tagged(tags.NUMBER, merged = true), "the page behind the sheet is hidden from accessibility")
    }

    @Test
    fun `with five own activities the sheet has no add tile and no limit line`() = runDesktopComposeUiTest(393, 1800) {
        open(dayJson(q1, q2), own = 5)
        openSheetByDot(0)
        assertEquals(1, tileNodes("Activiteit 5").size)
        assertEquals(0, count(tags.ADD_OWN))
        assertTrue(textNodes(nl.energy["energy.log.limit"]).isEmpty(), "neither helps to answer")
        assertEquals(0, count(tags.GRID_DOOR))
    }

    @Test
    fun `Niets bijzonders stays at the bottom of the sheet however long the grid is at the usual size and at the largest text`() {
        for (a11y in listOf<PlatformA11y?>(null, PlatformA11y.Ax5)) {
            val tops = mutableListOf<Float>()
            for (own in listOf(1, 5)) runDesktopComposeUiTest(393, 520) {
                // a window this low cannot reach the dot or the row by a tap: the shots' seam opens the sheet at start
                EnergyStart.sheet = "question:$q1"
                try { open(dayJson(q1, q2), a11y, own = own) } finally { EnergyStart.sheet = null }
                waitUntil(timeoutMillis = 10_000) { tagged(tags.Q_SHEET) }
                waitUntil(timeoutMillis = 10_000) { tileNodes(if (own == 1) "Activiteit 1" else "Activiteit 5").isNotEmpty() }
                waitForIdle()
                val footer = nodes(SHEET_FOOTER_TAG).single().boundsInRoot
                assertTrue(footer.bottom <= 520.5f && footer.top >= 0f, "the footer is on screen: $footer ($a11y, $own)")
                assertTrue(nodes(tags.Q_NOTHING).single().boundsInRoot.let { it.top >= footer.top - 0.5f && it.bottom <= footer.bottom + 0.5f }, "the button is in the footer")
                assertTrue(nodes(tags.Q_NOTHING).single().boundsInRoot.height >= 55f, "the whole button shows, not a sliver: ${nodes(tags.Q_NOTHING).single().boundsInRoot}")
                tops += footer.top
            }
            assertEquals(tops[0], tops[1], 0.5f, "the footer did not move with the grid ($a11y)")
        }
    }

    @Test
    fun `a touch in the footer's padding above or below the button leaves the sheet open and sends nothing 339H part 2 M1`() = runDesktopComposeUiTest(393, 1800) {
        val rig = open(dayJson(q1, q2))
        openSheetByDot(0)
        val footer = nodes(SHEET_FOOTER_TAG).single().boundsInRoot
        val button = nodes(tags.Q_NOTHING).single().boundsInRoot
        val root = onNodeWithTag(tags.Q_SHEET, useUnmergedTree = true)
        for (y in listOf((footer.top + button.top) / 2f, (button.bottom + footer.bottom) / 2f)) {
            assertTrue(y > footer.top && y < footer.bottom && (y < button.top || y > button.bottom), "the touch is in the padding: $y in $footer, button $button")
            root.performTouchInput { click(androidx.compose.ui.geometry.Offset(button.center.x, y)) }
            waitForIdle()
            assertTrue(tagged(tags.Q_SHEET), "the sheet is still open after a touch at $y")
        }
        assertEquals(emptyList(), rig.writesTo("PUT /api/energy/questions"), "nothing was sent")
    }

    @Test
    fun `the grid is one column at the largest text and two at the usual size`() {
        for ((a11y, one) in listOf<Pair<PlatformA11y?, Boolean>>(null to false, PlatformA11y.Ax5 to true)) runDesktopComposeUiTest(393, 3000) {
            open(dayJson(q1, q2), a11y)
            openSheetByDot(0)
            val a = tileNodes(nl.energy["energy.cat.VISIT"]).single().positionInRoot
            val b = tileNodes(nl.energy["energy.cat.GROCERIES"]).single().positionInRoot
            if (one) assertEquals(a.x, b.x, 1f, "one column: $a and $b") else assertTrue(b.x > a.x + 20f && kotlin.math.abs(a.y - b.y) < 4f, "two a row: $a and $b")
        }
    }

    @Test
    fun `Sluiten gives focus back to the dot or the row that opened the sheet`() = runDesktopComposeUiTest(393, 1800) {
        open(dayJson(q1, q2))
        openSheetByDot(1)
        onNodeWithTag(tags.SHEET_CLOSE).performClick()
        waitUntil(timeoutMillis = 5_000) { !tagged(tags.Q_SHEET) }
        waitForIdle()
        onAllNodesWithTag(tags.DOT, useUnmergedTree = true)[1].assertIsFocused()
        onAllNodesWithTag(tags.Q_ROW, useUnmergedTree = true)[0].performClick()
        waitUntil(timeoutMillis = 5_000) { tagged(tags.Q_SHEET) }
        onNodeWithTag(tags.SHEET_CLOSE).performClick()
        waitUntil(timeoutMillis = 5_000) { !tagged(tags.Q_SHEET) }
        waitForIdle()
        onAllNodesWithTag(tags.Q_ROW, useUnmergedTree = true)[0].assertIsFocused()
    }

    @Test
    fun `Sluiten puts focus on the list's heading when what opened the sheet is gone`() = runDesktopComposeUiTest(393, 1800) {
        val rig = open(dayJson(q1, q2))
        openSheetByDot(0)
        rig.routes["/api/energy/day"] = dayJson(q2)
        rig.store().answerNothing(question(q1))
        waitForIdle()
        assertTrue(tagged(tags.Q_SHEET), "the sheet is its own copy and stays")
        onNodeWithTag(tags.SHEET_CLOSE).performClick()
        waitUntil(timeoutMillis = 5_000) { !tagged(tags.Q_SHEET) }
        waitForIdle()
        onNodeWithTag(tags.LIST_HEADING, useUnmergedTree = true).assertIsFocused()
    }

    @Test
    fun `a tile answers the question with the moment and the question's id`() = runDesktopComposeUiTest(393, 1800) {
        val rig = open(dayJson(q1, q2)) { dayAfterTile = { id -> dayWithMoment(id, q2) } }
        openSheetByDot(0)
        tile("energy.cat.VISIT").performClick()
        waitUntil(timeoutMillis = 5_000) { rig.writesTo("PUT /api/energy/moments/").isNotEmpty() }
        waitForIdle()
        val put = rig.writesTo("PUT /api/energy/moments/").single()
        assertTrue(put.contains("\"category\":\"VISIT\"") && put.contains("\"question\":\"$q1\""), put)
        assertFalse(tagged(tags.Q_SHEET), "the sheet closed with the tap")
    }

    // ---- point 6: the own-activity sheet from the question ----

    private fun ComposeUiTest.toOwnSheet() {
        onNodeWithTag(tags.ADD_OWN, useUnmergedTree = true).performScrollTo().performClick()
        waitUntil(timeoutMillis = 5_000) { tagged(tags.OWN) }
        waitForIdle()
    }

    private fun ComposeUiTest.fillOwn() {
        onAllNodes(hasSetTextAction()).onFirst().performTextReplacement("Tuinieren")
        waitForIdle()
        onNodeWithTag(tags.ICON_PREFIX + "PLANT", useUnmergedTree = true).performScrollTo().performClick()
        waitForIdle()
    }

    private val garden = """201 {"id":9,"name":"Tuinieren","icon":"PLANT"}"""

    @Test
    fun `Annuleren on the own sheet goes back to the question's sheet and answers nothing`() = runDesktopComposeUiTest(393, 1800) {
        val rig = open(dayJson(q1, q2))
        openSheetByDot(0)
        toOwnSheet()
        assertFalse(tagged(tags.Q_SHEET), "one sheet at a time")
        assertFalse(tagged(tags.NUMBER, merged = true), "the page behind the own sheet is hidden from accessibility")
        onNodeWithTag(tags.SHEET_CLOSE).performClick()
        waitUntil(timeoutMillis = 5_000) { tagged(tags.Q_SHEET) }
        assertFalse(tagged(tags.OWN))
        assertTrue(rig.writesTo("PUT /api/energy/moments/").isEmpty())
        assertTrue(rig.writesTo("POST /api/energy/categories").isEmpty())
    }

    @Test
    fun `an own activity made from the question is saved and answers it`() = runDesktopComposeUiTest(393, 1800) {
        val rig = open(dayJson(q1, q2)) { routes["POST /api/energy/categories"] = garden }
        openSheetByDot(0)
        toOwnSheet()
        fillOwn()
        onNodeWithTag(tags.OWN_SAVE).performScrollTo().performClick()
        waitUntil(timeoutMillis = 5_000) { rig.writesTo("PUT /api/energy/moments/").isNotEmpty() }
        val put = rig.writesTo("PUT /api/energy/moments/").single()
        assertTrue(put.contains("\"ownCategory\":9") && put.contains("\"question\":\"$q1\""), put)
        waitForIdle()
        assertFalse(tagged(tags.OWN))
        assertFalse(tagged(tags.Q_SHEET))
    }

    @Test
    fun `an own sheet cancelled while its category is being made never answers the question`() = runDesktopComposeUiTest(393, 1800) {
        val gate = CompletableDeferred<Unit>()
        val rig = open(dayJson(q1, q2)) { routes["POST /api/energy/categories"] = garden; gates["POST /api/energy/categories"] = gate }
        openSheetByDot(0)
        toOwnSheet()
        fillOwn()
        onNodeWithTag(tags.OWN_SAVE).performScrollTo().performClick()
        waitUntil(timeoutMillis = 5_000) { rig.writesTo("POST /api/energy/categories").isNotEmpty() }
        onNodeWithTag(tags.SHEET_CLOSE).performClick()
        waitUntil(timeoutMillis = 5_000) { tagged(tags.Q_SHEET) }
        gate.complete(Unit)
        waitForIdle()
        Thread.sleep(300)
        waitForIdle()
        assertTrue(rig.writesTo("PUT /api/energy/moments/").isEmpty(), "a cancelled one never answers: ${rig.writes}")
        assertTrue(tagged(tags.Q_SHEET), "the question's sheet is still there")
        assertTrue(rig.store().categories.value?.own?.any { it.name == "Tuinieren" } == true, "the category itself was made and is kept")
    }

    // ---- M4: consent or Garmin gone, another day ----

    @Test
    fun `consent gone or Garmin gone closes the question's sheet and the own sheet and they do not return`() {
        for (gone in listOf("consent-missing", "no-garmin")) for (own in listOf(false, true)) runDesktopComposeUiTest(393, 1800) {
            val rig = open(dayJson(q1, q2))
            openSheetByDot(0)
            if (own) toOwnSheet()
            rig.routes["/api/energy/day"] = fixtureDay(gone)
            rig.store().retry()
            waitUntil(timeoutMillis = 10_000) { !tagged(tags.NUMBER) }
            waitForIdle()
            rig.routes["/api/energy/day"] = dayJson(q1, q2)
            rig.store().retry()
            waitUntil(timeoutMillis = 10_000) { tagged(tags.NUMBER) && count(tags.DOT) == 2 }
            waitForIdle()
            assertFalse(tagged(tags.Q_SHEET), "$gone own=$own: the question's sheet did not come back")
            assertFalse(tagged(tags.OWN), "$gone own=$own: nor the own sheet")
        }
    }

    @Test
    fun `a read of another date closes the question's sheet`() = runDesktopComposeUiTest(393, 1800) {
        val rig = open(dayJson(q1, q2))
        openSheetByDot(0)
        rig.routes["/api/energy/day"] = dayJson(q1, q2, date = "2026-12-08")
        rig.store().retry()
        waitUntil(timeoutMillis = 10_000) { !tagged(tags.Q_SHEET) }
    }

    // ---- point 9 ----

    @Test
    fun `a tap on Ongedaan maken after a tile takes the moment back and puts the question back`() = runDesktopComposeUiTest(393, 1800) {
        val rig = open(dayJson(q1, q2)) { dayAfterTile = { id -> dayWithMoment(id, q2) } }
        waitUntil(timeoutMillis = 10_000) { count(tags.Q_ROW) == 2 }
        rig.store().answerQuestion(question(q1), LogTarget(EnergyCategory.VISIT, null))
        waitUntil(timeoutMillis = 5_000) { tagged(tags.Q_LINE_UNDO) }
        waitForIdle()
        rig.dayAfterTile = null
        rig.routes["/api/energy/day"] = dayJson(q1, q2)
        onNodeWithTag(tags.Q_LINE_UNDO, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { rig.writesTo("DELETE /api/energy/moments/").isNotEmpty() }
        waitUntil(timeoutMillis = 5_000) { count(tags.Q_ROW) == 2 }
        assertEquals(1, count(tags.MOMENT_ROW), "the answered moment of the fixture stays, the new one is gone")
        waitForIdle()
        onAllNodesWithTag(tags.Q_ROW, useUnmergedTree = true)[0].assertIsFocused()
    }

    @Test
    fun `a tap on Ongedaan maken after Niets bijzonders puts the question back`() = runDesktopComposeUiTest(393, 1800) {
        val rig = open(dayJson(q1, q2))
        waitUntil(timeoutMillis = 10_000) { count(tags.Q_ROW) == 2 }
        rig.routes["/api/energy/day"] = dayJson(q2)
        rig.store().answerNothing(question(q1))
        waitUntil(timeoutMillis = 5_000) { tagged(tags.Q_LINE_UNDO) }
        waitForIdle()
        rig.routes["/api/energy/day"] = dayJson(q1, q2)
        onNodeWithTag(tags.Q_LINE_UNDO, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { rig.writesTo("DELETE /api/energy/questions/$q1/nothing").isNotEmpty() }
        waitUntil(timeoutMillis = 5_000) { count(tags.Q_ROW) == 2 }
        waitForIdle()
        onAllNodesWithTag(tags.Q_ROW, useUnmergedTree = true)[0].assertIsFocused()
    }

    @Test
    fun `when the verb goes after Niets bijzonders while it holds focus focus moves to the list's heading`() = runDesktopComposeUiTest(393, 1800) {
        val rig = open(dayJson(q1, q2))
        waitUntil(timeoutMillis = 10_000) { count(tags.Q_ROW) == 2 }
        rig.routes["/api/energy/day"] = dayJson(q2)
        rig.store().answerNothing(question(q1))
        waitUntil(timeoutMillis = 5_000) { tagged(tags.Q_LINE_UNDO) }
        waitForIdle()
        onNodeWithTag(tags.Q_LINE_UNDO, useUnmergedTree = true).requestFocus()
        waitForIdle()
        onNodeWithTag(tags.Q_LINE_UNDO, useUnmergedTree = true).assertIsFocused()
        waitUntil(timeoutMillis = 20_000) { !tagged(tags.Q_LINE_UNDO) }
        waitForIdle()
        onNodeWithTag(tags.LIST_HEADING, useUnmergedTree = true).assertIsFocused()
    }

    @Test
    fun `when the verb goes after a tile while it holds focus focus moves to the new row`() = runDesktopComposeUiTest(393, 1800) {
        val rig = open(dayJson(q1, q2)) { dayAfterTile = { id -> dayWithMoment(id, q2) } }
        waitUntil(timeoutMillis = 10_000) { count(tags.Q_ROW) == 2 }
        rig.store().answerQuestion(question(q1), LogTarget(EnergyCategory.VISIT, null))
        waitUntil(timeoutMillis = 5_000) { tagged(tags.Q_LINE_UNDO) }
        waitForIdle()
        onNodeWithTag(tags.Q_LINE_UNDO, useUnmergedTree = true).requestFocus()
        waitForIdle()
        waitUntil(timeoutMillis = 20_000) { !tagged(tags.Q_LINE_UNDO) }
        waitForIdle()
        val moment = rig.store().result.value
        assertTrue(moment is dev.opencoach.mobile.state.LogResult.Answered)
        onAllNodesWithTag(tags.MOMENT_ROW, useUnmergedTree = true)[0].assertIsFocused()
    }

    @Test
    fun `the new row takes focus although the day's read is still on its way`() = runDesktopComposeUiTest(393, 1800) {
        val gate = CompletableDeferred<Unit>()
        val rig = open(dayJson(q1, q2)) { dayAfterTile = { id -> dayWithMoment(id, q2) } }
        waitUntil(timeoutMillis = 10_000) { count(tags.Q_ROW) == 2 }
        rig.gates["/api/energy/day"] = gate
        rig.store().answerQuestion(question(q1), LogTarget(EnergyCategory.VISIT, null))
        waitUntil(timeoutMillis = 5_000) { tagged(tags.Q_LINE) }
        waitForIdle()
        assertEquals(1, count(tags.Q_ROW), "the question's row is gone at once")
        onAllNodesWithTag(tags.MOMENT_ROW, useUnmergedTree = true)[0].assertIsFocused()
        gate.complete(Unit)
        waitForIdle()
    }

    @Test
    fun `Gisteren drops a question's line when its caller says it is off show`() = runDesktopComposeUiTest(393, 1800) {
        // The Compose chrome replaces the page under Instellingen (nothing to see there) and the SwiftUI shell hands over the flag (a sheet, the app away),
        // so the screen is driven here as the shell drives it: the caller's `visible`.
        val rig = Rig()
        rig.routes += mapOf("/api/functions" to withEnergy, "/api/energy/day" to dayJson(q1, q2), "/api/energy/categories" to cats(1), "PUT /api/energy/questions/$q1/nothing" to "204 ")
        val shown = androidx.compose.runtime.mutableStateOf(true)
        setContent {
            val scope = rememberCoroutineScope()
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = rig.routes, writes = rig.writes, gates = rig.gates))
            val h = remember { AppHost(settings, { api }, scope, todayDate = { "2026-12-07" }, minuteOfDay = { 12 * 60 }) }
            val store = remember(h) { h.stores.energyDayOf("2026-12-06") }
            androidx.compose.runtime.LaunchedEffect(h) { h.stores.functions.onForeground() }
            dev.opencoach.mobile.ui.theme.GcTheme(regular = false, darkOverride = false) {
                androidx.compose.runtime.CompositionLocalProvider(
                    LocalLang provides nl, LocalNativeNav provides null,
                    LocalNoGarmin provides remember(h) { NoGarminEnv(h.stores.functions, h.stores.manual) { _, _ -> } },
                ) { dev.opencoach.mobile.ui.screens.energy.EnergyDayScreen(store, h.stores.energy, shown.value, {}, yesterday = true) }
            }
        }
        waitUntil(timeoutMillis = 10_000) { count(tags.Q_ROW) == 2 }
        rig.routes["/api/energy/day"] = dayJson(q2)
        openSheetByDot(0)
        onNodeWithTag(tags.Q_NOTHING).performClick()
        waitUntil(timeoutMillis = 5_000) { tagged(tags.Q_LINE) }
        shown.value = false
        waitUntil(timeoutMillis = 5_000) { !tagged(tags.Q_LINE) }
        assertFalse(tagged(tags.Q_LINE_UNDO), "its undo goes with it")
    }
}
