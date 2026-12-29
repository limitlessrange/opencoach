package dev.opencoach.mobile.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.BatteryScores
import dev.opencoach.mobile.api.EnergyWeek
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.state.AppStores
import dev.opencoach.mobile.ui.screens.energy.EnergyWeekScreen
import dev.opencoach.mobile.ui.screens.energy.WeekTags
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlinx.coroutines.CompletableDeferred
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * "Terugkijken" (#241, ADR 0034 section 23, design docs/design/ux/2026-12-28-energy-week.md 8 and 9): what each state draws, one stop per day with its
 * sentence and no text of its own, the steps (a second tap sends nothing, the period said once or focused when the tapped button is gone), and the
 * places that stay. The answers are the ADR contract fixtures.
 */
@OptIn(ExperimentalTestApi::class)
class EnergyWeekUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "adr34-energy-week-$name.json").readText()
    private fun json(w: EnergyWeek) = ApiJson.encodeToString(EnergyWeek.serializer(), w)
    private val ok = read("ok")
    private val earlier = read("earlier")

    private fun SemanticsNodeInteractionsProvider.count(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size
    private fun SemanticsNodeInteractionsProvider.bounds(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true)[0].fetchSemanticsNode().boundsInRoot
    private fun SemanticsNodeInteractionsProvider.text(tag: String, merged: Boolean = false) =
        onNodeWithTag(tag, useUnmergedTree = !merged).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty()
    private fun SemanticsNodeInteractionsProvider.said(tag: String) =
        onNodeWithTag(tag).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()

    private fun ComposeUiTest.screen(
        routes: Map<String, String>, width: Int = 393, a11y: PlatformA11y? = null, seen: MutableList<String>? = null,
        gates: Map<String, CompletableDeferred<Unit>> = emptyMap(), waitFor: String = WeekTags.PERIOD, onShow: Boolean = true,
    ) {
        dev.opencoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, seen = seen, gates = gates))
        setContent {
            val scope = rememberCoroutineScope()
            val stores = remember { AppStores(scope, api, { "2026-12-16" }, { "nl" }).also { held = it } }
            GcTheme(regular = width >= 700, darkOverride = false, a11yOverride = a11y) {
                CompositionLocalProvider(LocalLang provides Lang.NL) { EnergyWeekScreen(stores.energyWeek, stores.energy, {}, onShow = onShow) }
            }
        }
        waitUntil(timeoutMillis = 10_000) { count(waitFor) > 0 }
    }

    private val weekPath = "/api/energy/week"
    private var held: AppStores? = null

    @Test
    fun `an ordinary week draws the period and the steps the chart with seven stops the own days Wat is dit and the pictures`() = runDesktopComposeUiTest(393, 4000) {
        screen(mapOf(weekPath to ok))
        assertEquals("9 t/m 15 december", text(WeekTags.PERIOD))
        assertEquals(1, count(WeekTags.EARLIER))
        assertEquals(0, count(WeekTags.LATER))
        assertEquals(1, count(WeekTags.CHART))
        assertEquals(7, count(WeekTags.DAY + "0") + (1..6).sumOf { count(WeekTags.DAY + it) })
        assertEquals(1, count(WeekTags.KEY))
        assertEquals(1, count(WeekTags.LIMIT))
        assertEquals(1, count(WeekTags.NONE_LIST))
        assertEquals(1, count(WeekTags.OWN))
        assertEquals(1, count(WeekTags.EXPLAIN))
        assertEquals(1, count(WeekTags.WEEKS))
        // what the picture is and what the thick line is: one paragraph
        assertEquals(1, count(WeekTags.HOW))
        assertTrue(text(WeekTags.HOW).contains("De streep is het gemiddelde van 4 weken"), text(WeekTags.HOW))
        // two panels: the seven days and the twelve weeks
        assertEquals(1, count(WeekTags.SEVEN))
        assertEquals(1, count(WeekTags.TWELVE))
        assertEquals(0, count(WeekTags.NOTHING))
        // a dot and its number for each of the six measured days
        assertEquals(6, (0..6).sumOf { count(WeekTags.NUMBER + it) })
    }

    @Test
    fun `each day is one stop with its sentence and no text of its own`() = runDesktopComposeUiTest(393, 4000) {
        screen(mapOf(weekPath to ok))
        assertTrue(said(WeekTags.DAY + "0").startsWith("Woensdag: laagste punt "), said(WeekTags.DAY + "0"))
        assertEquals("Vrijdag: niet gemeten.", said(WeekTags.DAY + "2"))
        for (i in 0..6) assertEquals("", text(WeekTags.DAY + i, merged = true), "day $i has no text of its own")
        // the drawing, its numbers and the weekdays are hidden: the chart node has no text either
        assertEquals("", text(WeekTags.CHART, merged = true))
    }

    @Test
    fun `a day filled in is one stop with every fact it draws and no text of its own`() = runDesktopComposeUiTest(393, 4000) {
        screen(mapOf(weekPath to ok))
        val said = said(WeekTags.OWN_DAY + "0")
        assertTrue(said.startsWith("Woensdag 9. "), said)
        assertTrue(said.contains("Over je grens: nee"), said)
        assertEquals("", text(WeekTags.OWN_DAY + "0", merged = true))
    }

    @Test
    fun `a score that was not given leaves no hole and the next one stands first`() = runDesktopComposeUiTest(393, 4000) {
        val week = ApiJson.decodeFromString<EnergyWeek>(ok)
        val day = week.days.first().copy(scores = BatteryScores(feeling = 55))
        screen(mapOf(weekPath to json(week.copy(days = listOf(day) + week.days.drop(1).map { it.copy(scores = null) }))), waitFor = WeekTags.OWN_DAY + "0")
        assertEquals(0, count(WeekTags.SCORE + "BODY"))
        assertEquals(1, count(WeekTags.SCORE + "FEELING"))
        assertEquals(bounds(WeekTags.OWN_DAY + "0").left, bounds(WeekTags.SCORE + "FEELING").left, 1f)
        assertEquals(0, count(WeekTags.SCORE + "MIND"))
    }

    @Test
    fun `a step asks the offered date and a second tap meanwhile sends nothing then the period is said once`() = runDesktopComposeUiTest(393, 4000) {
        val gate = CompletableDeferred<Unit>()
        val seen = mutableListOf<String>()
        screen(mapOf(weekPath to ok, "$weekPath?end=2026-12-08" to earlier), seen = seen, gates = mapOf("$weekPath?end=2026-12-08" to gate))
        onNodeWithTag(WeekTags.EARLIER, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { held?.energyWeek?.busy?.value != null }
        onNodeWithTag(WeekTags.EARLIER, useUnmergedTree = true).performClick()
        waitForIdle()
        assertEquals("9 t/m 15 december", text(WeekTags.PERIOD), "the old page stays whole")
        gate.complete(Unit)
        waitUntil(timeoutMillis = 5_000) { text(WeekTags.PERIOD) == "2 t/m 8 december" }
        waitForIdle()
        // the first read and the one step: a second tap while the step was under way sent nothing
        assertEquals(2, seen.size, "a second tap while a step is under way sends nothing")
        assertEquals(1, count(WeekTags.ANNOUNCE))
        assertEquals("2 t/m 8 december", said(WeekTags.ANNOUNCE))
        assertEquals(1, count(WeekTags.LATER))
    }

    @Test
    fun `when the tapped button is gone after the step the focus is on the period and nothing is announced`() = runDesktopComposeUiTest(393, 4000) {
        screen(mapOf(weekPath to earlier, "$weekPath?end=2026-12-15" to ok))
        onNodeWithTag(WeekTags.LATER, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { text(WeekTags.PERIOD) == "9 t/m 15 december" }
        waitForIdle()
        assertEquals(0, count(WeekTags.LATER))
        assertEquals(0, count(WeekTags.ANNOUNCE))
        onNodeWithTag(WeekTags.PERIOD, useUnmergedTree = true).assertIsFocused()
    }

    @Test
    fun `when Eerder was tapped and the oldest page has no earlier the focus is on the period and nothing is announced`() = runDesktopComposeUiTest(393, 4000) {
        val oldest = ApiJson.decodeFromString<EnergyWeek>(earlier).copy(earlier = null)
        screen(mapOf(weekPath to ok, "$weekPath?end=2026-12-08" to json(oldest)))
        onNodeWithTag(WeekTags.EARLIER, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { text(WeekTags.PERIOD) == "2 t/m 8 december" }
        waitForIdle()
        assertEquals(0, count(WeekTags.EARLIER))
        assertEquals(0, count(WeekTags.ANNOUNCE))
        onNodeWithTag(WeekTags.PERIOD, useUnmergedTree = true).assertIsFocused()
    }

    @Test
    fun `a step that lands while the page is not on show moves no focus and announces nothing`() = runDesktopComposeUiTest(393, 4000) {
        screen(mapOf(weekPath to ok, "$weekPath?end=2026-12-08" to earlier), onShow = false)
        onNodeWithTag(WeekTags.EARLIER, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { text(WeekTags.PERIOD) == "2 t/m 8 december" }
        waitForIdle()
        assertEquals(0, count(WeekTags.ANNOUNCE))
        assertTrue(onAllNodesWithTag(WeekTags.PERIOD, useUnmergedTree = true)[0].fetchSemanticsNode().config.getOrNull(SemanticsProperties.Focused) != true)
    }

    @Test
    fun `an unknown icon of an own activity draws the star`() {
        assertEquals(
            dev.opencoach.mobile.ui.screens.energy.EnergyPaths.of(dev.opencoach.mobile.api.EnergyIcon.STAR),
            dev.opencoach.mobile.ui.screens.energy.EnergyPaths.of(dev.opencoach.mobile.api.EnergyIcon.UNKNOWN),
        )
    }

    @Test
    fun `a step that fails keeps the old page and says so with Opnieuw`() = runDesktopComposeUiTest(393, 4000) {
        screen(mapOf(weekPath to ok, "$weekPath?end=2026-12-08" to "500 {}"))
        onNodeWithTag(WeekTags.EARLIER, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { count(WeekTags.STEP_ERROR) > 0 }
        assertEquals("9 t/m 15 december", text(WeekTags.PERIOD))
        assertEquals(1, count(WeekTags.STEP_RETRY))
        assertEquals(0, count(WeekTags.ANNOUNCE))
    }

    @Test
    fun `an old server shows its sentence and no button`() = runDesktopComposeUiTest(393, 1200) {
        screen(mapOf(weekPath to "404 {}"), waitFor = WeekTags.OLD)
        assertEquals("Terugkijken werkt op deze server pas na een update.", text(WeekTags.OLD))
        assertEquals(0, count(WeekTags.RETRY))
    }

    @Test
    fun `a first read that fails shows the error and its button`() = runDesktopComposeUiTest(393, 1200) {
        screen(mapOf(weekPath to "500 {}"), waitFor = WeekTags.RETRY)
        assertEquals(0, count(WeekTags.PERIOD))
    }

    @Test
    fun `consent missing shows the consent block and nothing of the page`() = runDesktopComposeUiTest(393, 1200) {
        screen(mapOf(weekPath to read("consent-missing")), waitFor = WeekTags.CONSENT)
        assertEquals(0, count(WeekTags.PERIOD))
        assertEquals(0, count(WeekTags.CHART))
    }

    @Test
    fun `nothing at all has one sentence and no part for the twelve weeks and no Wat is dit`() = runDesktopComposeUiTest(393, 1200) {
        screen(mapOf(weekPath to read("empty")), waitFor = WeekTags.NOTHING)
        assertEquals("Van deze 7 dagen is er niets om te laten zien.", text(WeekTags.NOTHING))
        assertEquals(0, count(WeekTags.CHART))
        assertEquals(0, count(WeekTags.EXPLAIN))
        assertEquals(0, count(WeekTags.WEEKS))
    }

    @Test
    fun `no watch draws no chart heading or key and nothing says not measured`() = runDesktopComposeUiTest(393, 4000) {
        screen(mapOf(weekPath to read("no-garmin")))
        assertEquals(0, count(WeekTags.CHART))
        assertEquals(0, count(WeekTags.MEASURED))
        assertEquals(0, count(WeekTags.KEY))
        assertEquals(0, count(WeekTags.NONE_LIST))
        assertEquals(1, count(WeekTags.OWN))
    }

    @Test
    fun `Wat is dit stays open over a step`() = runDesktopComposeUiTest(393, 4000) {
        screen(mapOf(weekPath to ok, "$weekPath?end=2026-12-08" to earlier))
        onNodeWithText("Wat is dit?").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag(WeekTags.EXPLAIN, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() && hasText("Energie is je Body Battery, die je Garmin-horloge meet. 100 is vol, 0 is leeg.") }
        onNodeWithTag(WeekTags.EARLIER, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { text(WeekTags.PERIOD) == "2 t/m 8 december" }
        assertTrue(hasText("Energie is je Body Battery, die je Garmin-horloge meet. 100 is vol, 0 is leeg."))
    }

    private fun SemanticsNodeInteractionsProvider.hasText(s: String) = onAllNodes(androidx.compose.ui.test.hasText(s), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `a small picture is one stop with its name and its sentence and no text of its own`() = runDesktopComposeUiTest(393, 6000) {
        screen(mapOf(weekPath to ok))
        val said = said(WeekTags.PICTURE + "BODY")
        assertTrue(said.startsWith("Lichaam. Gemiddelde van 4 weken. Vanaf "), said)
        assertEquals("", text(WeekTags.PICTURE + "BODY", merged = true))
    }

    @Test
    fun `at the largest text the seven sentences stand visible and no time stands under a day`() = runDesktopComposeUiTest(393, 9000) {
        screen(mapOf(weekPath to ok), a11y = PlatformA11y.Ax5)
        assertEquals(0, (0..6).sumOf { count(WeekTags.TIME + it) })
        assertEquals("Vrijdag: niet gemeten.", said(WeekTags.DAY + "2"), "drawn with no-break spaces, spoken with plain ones")
        assertTrue(said(WeekTags.DAY + "0").startsWith("Woensdag: laagste punt "))
        assertEquals(0, count(WeekTags.NONE_LIST), "the two small sentences go")
    }

    @Test
    fun `wide the table hangs under the chart and each day is one stop`() = runDesktopComposeUiTest(1180, 3000) {
        screen(mapOf(weekPath to ok), width = 1180)
        assertEquals(1, count(WeekTags.TABLE))
        assertEquals(1, count(WeekTags.CHART))
        assertTrue(bounds(WeekTags.TABLE).top >= bounds(WeekTags.CHART).bottom - 1f, "the table is under the chart")
        assertTrue(said(WeekTags.OWN_DAY + "0").startsWith("Woensdag 9. "))
        assertEquals(0, count(WeekTags.SCORE + "BODY"), "no phone list beside the table")
        // the words stand in the column: no small sentence under the chart in the wide form
        assertEquals(0, count(WeekTags.NONE_LIST))
        assertEquals(0, count(WeekTags.PART_LIST))
        // five rows, a hair line (1 dp) above each, and the days start where the row names end (88 dp)
        // 8 dp of air, the 1 dp line, 8 dp of air
        for (r in 0..3) assertEquals(17f, bounds(WeekTags.ROW + (r + 1)).top - bounds(WeekTags.ROW + r).bottom, 0.8f, "the line between row $r and the next")
        assertEquals(88f, bounds(WeekTags.OWN_DAY + "0").left - bounds(WeekTags.ROW + 0).left, 2f)
        // a day is a heading for VoiceOver here as in the phone list
        assertTrue(onNodeWithTag(WeekTags.OWN_DAY + "0").fetchSemanticsNode().config.contains(SemanticsProperties.Heading), "a day in the table is a heading")
    }

    @Test
    fun `the labels of a small picture stand on their lines at 100 and at 0 at the ordinary size and at the largest`() {
        for (a11y in listOf(null, PlatformA11y.Ax5)) runDesktopComposeUiTest(393, 14000) {
            screen(mapOf(weekPath to ok), a11y = a11y)
            for (k in listOf("BODY", "FEELING", "MIND", "LOWEST")) {
                if (count(WeekTags.PIC_PLOT + k) == 0) continue
                val plot = bounds(WeekTags.PIC_PLOT + k)
                val top = bounds(WeekTags.PIC_TOP + k)
                val zero = bounds(WeekTags.PIC_ZERO + k)
                assertEquals(plot.top, top.center.y, 2.5f, "$k: 100 on the top line (ax5 ${a11y != null}, label $top, plot $plot)")
                assertEquals(plot.bottom, zero.center.y, 2.5f, "$k: 0 on the base line ($a11y)")
                assertTrue(top.right <= plot.left + 0.5f, "$k: the labels stand left of the plot")
                assertTrue(bounds(WeekTags.NAME + k).bottom <= top.top + 1f, "$k: the name stands above the label of 100")
                // the numbers stand under the plot, 6 dp below it
                assertEquals(plot.bottom + 6f, bounds(WeekTags.PIC_AVG + k + "0").top, 2f, "$k: the average 6 dp under the plot")
            }
        }
    }

    @Test
    fun `a time never breaks at the largest ordinary size`() = runDesktopComposeUiTest(393, 8000) {
        screen(mapOf(weekPath to ok), a11y = dev.opencoach.mobile.ui.snapshot.XxxLarge)
        val clockTime = Regex("^\\d\\d:\\d\\d$")
        val times = onAllNodes(androidx.compose.ui.test.isRoot(), useUnmergedTree = true).fetchSemanticsNodes().flatMap { allNodes(it) }
            .filter { n -> n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }?.matches(clockTime) == true }
        assertTrue(times.isNotEmpty(), "the page draws times")
        for (n in times) {
            val results = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            n.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
            assertEquals(1, results.first().lineCount, "${n.config.getOrNull(SemanticsProperties.Text)} on one line")
        }
    }

    private fun allNodes(n: androidx.compose.ui.semantics.SemanticsNode): List<androidx.compose.ui.semantics.SemanticsNode> =
        listOf(n) + n.children.flatMap { allNodes(it) }

    @Test
    fun `the scores stand in three places by position with the first wider and the rest empty at the end`() = runDesktopComposeUiTest(393, 4000) {
        val week = ApiJson.decodeFromString<EnergyWeek>(ok)
        val day = week.days.first().copy(scores = BatteryScores(feeling = 55, mind = 61))
        screen(mapOf(weekPath to json(week.copy(days = listOf(day) + week.days.drop(1).map { it.copy(scores = null) }))), waitFor = WeekTags.OWN_DAY + "0")
        val total = bounds(WeekTags.OWN_DAY + "0").width
        assertEquals(bounds(WeekTags.OWN_DAY + "0").left, bounds(WeekTags.SCORE + "FEELING").left, 1f, "the first score stands in the first place")
        assertEquals(total * 1.15f / 3.15f, bounds(WeekTags.SCORE + "MIND").left - bounds(WeekTags.SCORE + "FEELING").left, 1.5f, "the second place begins after the wider first one")
    }

    @Test
    fun `at the largest size the scores stand under each other with their numbers in one column`() = runDesktopComposeUiTest(393, 14000) {
        val week = ApiJson.decodeFromString<EnergyWeek>(ok)
        val day = week.days.first().copy(scores = BatteryScores(body = 42, feeling = 5, mind = 100))
        screen(mapOf(weekPath to json(week.copy(days = listOf(day) + week.days.drop(1).map { it.copy(scores = null) }))), a11y = PlatformA11y.Ax5, waitFor = WeekTags.OWN_DAY + "0")
        val rows = listOf("BODY", "FEELING", "MIND").map { bounds(WeekTags.SCORE + it) }
        assertTrue(rows[0].bottom <= rows[1].top + 0.5f && rows[1].bottom <= rows[2].top + 0.5f, "under each other")
        assertEquals(rows[0].right, rows[2].right, 0.5f)
    }

    @Test
    fun `wide the steps stand beside the period 24 dp from it and Later keeps its place when Eerder goes`() {
        val week = ApiJson.decodeFromString<EnergyWeek>(earlier)
        val later = mutableListOf<Float>()
        for (w in listOf(week, week.copy(earlier = null))) runDesktopComposeUiTest(1180, 3000) {
            screen(mapOf(weekPath to json(w)), width = 1180, waitFor = WeekTags.LATER)
            later += bounds(WeekTags.LATER).left
            assertTrue(bounds(WeekTags.LATER).top < bounds(WeekTags.PERIOD).bottom, "on one row with the period")
        }
        assertEquals(later[0], later[1], 0.5f, "Later does not jump into the place of Eerder")
    }

    // ---- a return read, Opnieuw and the page's own focus ----

    private var weekStore: dev.opencoach.mobile.state.EnergyWeekStore? = null

    private fun ComposeUiTest.screenWithClock(
        routes: MutableMap<String, String>, clock: LongArray, waitFor: String = WeekTags.PERIOD,
        onShow: androidx.compose.runtime.State<Boolean>? = null, gates: Map<String, CompletableDeferred<Unit>> = emptyMap(),
    ) {
        dev.opencoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, gates = gates))
        setContent {
            val scope = rememberCoroutineScope()
            val stores = remember { AppStores(scope, api, { "2026-12-16" }, { "nl" }) }
            val store = remember { dev.opencoach.mobile.state.EnergyWeekStore(scope, api, nowMs = { clock[0] }).also { weekStore = it } }
            GcTheme(regular = false, darkOverride = false, a11yOverride = null) {
                CompositionLocalProvider(LocalLang provides Lang.NL) { EnergyWeekScreen(store, stores.energy, {}, onShow = onShow?.value ?: true) }
            }
        }
        waitUntil(timeoutMillis = 10_000) { count(waitFor) > 0 }
    }

    @Test
    fun `a return read that takes the focused button away gives the focus to the period and the page does not scroll`() = runDesktopComposeUiTest(393, 1200) {
        val clock = longArrayOf(1_000_000L)
        val routes = mutableMapOf(weekPath to ok, "$weekPath?end=2026-12-08" to earlier)
        screenWithClock(routes, clock)
        onNodeWithTag(WeekTags.EARLIER, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { text(WeekTags.PERIOD) == "2 t/m 8 december" }
        waitForIdle()
        // the polite message has gone from the page before the place is measured
        mainClock.advanceTimeBy(dev.opencoach.mobile.ui.screens.energy.ANNOUNCE_MS + 500)
        waitForIdle()
        onNodeWithTag(WeekTags.WEEKS, useUnmergedTree = true).performScrollTo()
        waitForIdle()
        val before = bounds(WeekTags.WEEKS).top
        // the oldest page: no Eerder; the tapped button goes in the read that comes back
        routes["$weekPath?end=2026-12-08"] = json(ApiJson.decodeFromString<EnergyWeek>(earlier).copy(earlier = null))
        clock[0] += 31_000
        runOnIdle { weekStore?.cameToFront() }
        waitUntil(timeoutMillis = 5_000) { count(WeekTags.EARLIER) == 0 }
        waitForIdle()
        onNodeWithTag(WeekTags.PERIOD, useUnmergedTree = true).assertIsFocused()
        assertEquals(before, bounds(WeekTags.WEEKS).top, 1f, "the page stayed where it was (period at ${bounds(WeekTags.PERIOD)}, weeks at ${bounds(WeekTags.WEEKS)})")
    }

    @Test
    fun `Opnieuw on the error page puts the focus on the period when the read lands`() = runDesktopComposeUiTest(393, 4000) {
        val routes = mutableMapOf(weekPath to "500 {}")
        screenWithClock(routes, longArrayOf(1_000_000L), waitFor = WeekTags.RETRY)
        routes[weekPath] = ok
        onNodeWithTag(WeekTags.RETRY, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { count(WeekTags.PERIOD) > 0 }
        waitForIdle()
        onNodeWithTag(WeekTags.PERIOD, useUnmergedTree = true).assertIsFocused()
    }

    @Test
    fun `the message of the new period goes from the page after a moment`() = runDesktopComposeUiTest(393, 4000) {
        screen(mapOf(weekPath to ok, "$weekPath?end=2026-12-08" to earlier))
        onNodeWithTag(WeekTags.EARLIER, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { count(WeekTags.ANNOUNCE) == 1 }
        mainClock.advanceTimeBy(dev.opencoach.mobile.ui.screens.energy.ANNOUNCE_MS + 500)
        waitForIdle()
        assertEquals(0, count(WeekTags.ANNOUNCE), "no second stop that repeats the heading above it")
    }

    @Test
    fun `the message of the new period takes no room so the heading under the steps keeps its place before during and after it`() = runDesktopComposeUiTest(393, 4000) {
        screen(mapOf(weekPath to ok, "$weekPath?end=2026-12-08" to earlier))
        val before = bounds(WeekTags.SEVEN).top
        onNodeWithTag(WeekTags.EARLIER, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { count(WeekTags.ANNOUNCE) == 1 }
        val during = bounds(WeekTags.SEVEN).top
        mainClock.advanceTimeBy(dev.opencoach.mobile.ui.screens.energy.ANNOUNCE_MS + 500)
        waitForIdle()
        assertEquals(0, count(WeekTags.ANNOUNCE))
        assertEquals(before, during, 0.5f, "while the message is on the page")
        assertEquals(before, bounds(WeekTags.SEVEN).top, 0.5f, "after it is gone")
    }

    @Test
    fun `where the platform announces by itself the period is posted once and no node is drawn`() {
        dev.opencoach.mobile.ui.platform.Announce.forceNative = true
        dev.opencoach.mobile.ui.platform.Announce.posted.clear()
        try {
            runDesktopComposeUiTest(393, 4000) {
                screen(mapOf(weekPath to ok, "$weekPath?end=2026-12-08" to earlier))
                val before = bounds(WeekTags.SEVEN).top
                onNodeWithTag(WeekTags.EARLIER, useUnmergedTree = true).performClick()
                waitUntil(timeoutMillis = 5_000) { text(WeekTags.PERIOD) == "2 t/m 8 december" }
                waitForIdle()
                assertEquals(listOf("2 t/m 8 december"), dev.opencoach.mobile.ui.platform.Announce.posted)
                assertEquals(0, count(WeekTags.ANNOUNCE))
                assertEquals(before, bounds(WeekTags.SEVEN).top, 0.5f)
            }
        } finally {
            dev.opencoach.mobile.ui.platform.Announce.forceNative = false
        }
    }

    @Test
    fun `Wat is dit that goes while the page is not on show moves no focus and keeps nothing for later`() = runDesktopComposeUiTest(393, 1200) {
        val clock = longArrayOf(1_000_000L)
        val routes = mutableMapOf(weekPath to ok)
        val show = androidx.compose.runtime.mutableStateOf(true)
        val gates = mutableMapOf<String, CompletableDeferred<Unit>>()
        screenWithClock(routes, clock, onShow = show, gates = gates)
        onNodeWithTag(WeekTags.EXPLAIN, useUnmergedTree = true).performScrollTo()
        onNodeWithText("Wat is dit?").performSemanticsAction(SemanticsActions.RequestFocus)
        waitForIdle()
        // a return read is under way (its answer is held), the page goes off show, the answer lands: the explanation goes
        val gate = CompletableDeferred<Unit>()
        gates[weekPath] = gate
        routes[weekPath] = read("empty")
        clock[0] += 31_000
        runOnIdle { weekStore?.cameToFront() }
        waitForIdle()
        show.value = false
        waitForIdle()
        gate.complete(Unit)
        waitUntil(timeoutMillis = 5_000) { count(WeekTags.EXPLAIN) == 0 }
        waitForIdle()
        show.value = true
        waitForIdle()
        onNodeWithTag(WeekTags.PERIOD, useUnmergedTree = true).assertIsNotFocused()
    }

    @Test
    fun `Wat is dit that goes while it has the focus gives the focus to the period and the page does not scroll`() = runDesktopComposeUiTest(393, 1200) {
        val clock = longArrayOf(1_000_000L)
        val routes = mutableMapOf(weekPath to ok)
        screenWithClock(routes, clock)
        onNodeWithTag(WeekTags.EXPLAIN, useUnmergedTree = true).performScrollTo()
        waitForIdle()
        onNodeWithText("Wat is dit?").performSemanticsAction(SemanticsActions.RequestFocus)
        waitForIdle()
        val before = scrollValue()
        assertTrue(before > 0, "the page is scrolled to the explanation")
        // the page it reads now has nothing to explain
        routes[weekPath] = read("empty")
        clock[0] += 31_000
        runOnIdle { weekStore?.cameToFront() }
        waitUntil(timeoutMillis = 5_000) { count(WeekTags.EXPLAIN) == 0 }
        waitForIdle()
        onNodeWithTag(WeekTags.PERIOD, useUnmergedTree = true).assertIsFocused()
        // the place the page was at, or the end of the shorter page when that is less: the focus did not bring the heading into view
        assertEquals(minOf(before, scrollMax()), scrollValue(), "the page stayed where it was")
    }

    private fun SemanticsNodeInteractionsProvider.scrollRange() =
        onAllNodes(androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange), useUnmergedTree = true)[0]
            .fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
    private fun SemanticsNodeInteractionsProvider.scrollValue() = scrollRange().value().toInt()
    private fun SemanticsNodeInteractionsProvider.scrollMax() = scrollRange().maxValue().toInt()

    @Test
    fun `Eerder and the period stay where they are when Later comes and Later stays when Eerder goes`() {
        val left = mutableListOf<Float>()
        val top = mutableListOf<Float>()
        for (body in listOf(ok, earlier)) runDesktopComposeUiTest(393, 4000) {
            screen(mapOf(weekPath to body))
            left += bounds(WeekTags.EARLIER).left
            top += bounds(WeekTags.PERIOD).top
        }
        assertEquals(left[0], left[1], 0.5f, "Eerder keeps its place")
        assertEquals(top[0], top[1], 0.5f, "the period keeps its place")
        val right = mutableListOf<Float>()
        val week = ApiJson.decodeFromString<EnergyWeek>(earlier)
        for (w in listOf(week, week.copy(earlier = null))) runDesktopComposeUiTest(393, 4000) {
            screen(mapOf(weekPath to json(w)), waitFor = WeekTags.LATER)
            right += bounds(WeekTags.LATER).right
        }
        assertEquals(right[0], right[1], 0.5f, "Later does not move into the place of Eerder")
    }
}
