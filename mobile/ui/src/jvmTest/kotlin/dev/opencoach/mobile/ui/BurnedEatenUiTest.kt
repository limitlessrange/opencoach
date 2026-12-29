package dev.opencoach.mobile.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.ui.screens.today.BurnedBarOpen
import dev.opencoach.mobile.ui.screens.today.BurnedFocusRing
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.TargetHistory
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.food
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.text.FoodText
import dev.opencoach.mobile.ui.i18n.redesign
import dev.opencoach.mobile.ui.screens.today.BurnedTags
import dev.opencoach.mobile.ui.screens.today.WeightPage
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import dev.opencoach.mobile.ui.snapshot.XxxLarge
import kotlinx.coroutines.CompletableDeferred
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import androidx.compose.ui.test.onNodeWithText
import dev.opencoach.mobile.state.LoadState

/**
 * "Gegeten en verbrand" on Gewicht (design D98 docs/design/v4/burned-eaten.md; ADR 0022 F37) in the drawn page: the section choice, the week and its
 * buttons, the rows and their shared columns, an open day, the state table (re-reads, failures, mode, day changed) and large text. The answers are the
 * ADR's contract fixtures (today is Wednesday 2026-12-09). Words are read from the dictionary the page uses, values from the node they sit in.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
class BurnedEatenUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val history = "/api/food/target/history"
    private val nl = Lang.NL.food
    private val NB = FoodText.NBSP
    private val none get() = read("adr33-functions-none")
    private val connected get() = read("adr33-functions-connected-evidence")
    private val down = "500 {\"code\":\"INTERNAL\"}"

    /** The contract answer with [change] applied to its parsed form (weeks, days); a test's own variant of the ADR fixture, never new data. */
    private fun variant(base: String = read("food-history-burned"), change: (TargetHistory) -> TargetHistory): String =
        ApiJson.encodeToString(TargetHistory.serializer(), change(ApiJson.decodeFromString(TargetHistory.serializer(), base)))

    private class Run(
        val routes: MutableMap<String, String>, val seen: MutableList<String> = mutableListOf(), var device: String = "2026-12-09",
        /** Every write as `METHOD path body` (the JSON the app sent). */
        val writes: MutableList<String> = mutableListOf(),
        val lang: androidx.compose.runtime.MutableState<Lang> = mutableStateOf(Lang.NL),
        /** The page is on screen; false = left (the stores live on: the next `true` is a new visit with the app still alive). */
        val show: androidx.compose.runtime.MutableState<Boolean> = mutableStateOf(true),
        /** The column's own width (a rotation or a window change); null = the window. */
        val width: androidx.compose.runtime.MutableState<androidx.compose.ui.unit.Dp?> = mutableStateOf(null),
        /** Input is by touch: no keyboard focus ring. */
        var touch: Boolean = false,
        /** What the page's `rememberSaveable` saves into and restores from; null = none (the system never drops the composition). */
        val registry: androidx.compose.runtime.MutableState<androidx.compose.runtime.saveable.SaveableStateRegistry?> = mutableStateOf(null),
        /** The text size of the page when it is not an accessibility one (the largest normal size). */
        var a11y: PlatformA11y? = null,
    ) {
        /** The doors the page asked for. */
        val opened: MutableList<String> = mutableListOf()
        lateinit var host: AppHost
    }

    private class FixedInput(override val inputMode: InputMode) : InputModeManager {
        override fun requestInputMode(inputMode: InputMode): Boolean = false
    }
    private val touchMode = FixedInput(InputMode.Touch)
    private val keyboardMode = FixedInput(InputMode.Keyboard)

    /** The page's lifecycle: RESUMED = in front; a cycle through STARTED is a return to the page. */
    private val lifeOwner = object : LifecycleOwner {
        val registry: LifecycleRegistry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle get() = registry
    }

    private fun newRun(routes: Map<String, String>) = Run(routes.toMutableMap())

    private fun ComposeUiTest.returnToPage() = runOnUiThread { lifeOwner.registry.currentState = Lifecycle.State.STARTED; lifeOwner.registry.currentState = Lifecycle.State.RESUMED }

    @Composable
    private fun Host(run: Run, a11y: PlatformA11y?, large: Boolean = false, gates: Map<String, CompletableDeferred<Unit>> = emptyMap()) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            // One client per set of stores: the host closes the old one with the old login.
            val api = { OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", seen = run.seen, routes = run.routes, writes = run.writes, gates = gates)) }
            AppHost(settings, { api() }, scope, todayDate = { run.device }, minuteOfDay = { 12 * 60 }).also { run.host = it }
        }
        // Another login or another server gives new stores: the page is drawn with those, in the same place.
        val address by host.settings.serverUrl.collectAsState()
        val stores = remember(address) { host.stores }
        val env = remember(stores) { NoGarminEnv(stores.functions, stores.manual) { _, _ -> } }
        val lang by run.lang
        val show by run.show
        val width by run.width
        val registry by run.registry
        GcTheme(regular = false, darkOverride = false, a11yOverride = a11y ?: run.a11y, largeText = large) {
            CompositionLocalProvider(
                LocalLang provides lang, LocalNativeNav provides NativeNav({ _, _ -> }, {}), LocalNoGarmin provides env,
                LocalLifecycleOwner provides lifeOwner, LocalInputModeManager provides (if (run.touch) touchMode else keyboardMode),
                androidx.compose.runtime.saveable.LocalSaveableStateRegistry provides registry,
            ) { if (show) Box(width?.let { Modifier.width(it) } ?: Modifier.fillMaxSize()) { WeightPage(stores.plan, stores.food, stores.coach) { run.opened += it } } }
        }
    }

    private fun ComposeUiTest.open(run: Run, a11y: PlatformA11y? = null, gates: Map<String, CompletableDeferred<Unit>> = emptyMap(), wait: String? = BurnedTags.LABEL) {
        lifeOwner.registry.currentState = Lifecycle.State.RESUMED
        setContent { Host(run, a11y, gates = gates) }
        if (wait != null) waitUntil(timeoutMillis = 10_000) { count(wait) == 1 }
        waitForIdle()
    }

    private fun ComposeUiTest.count(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size
    private fun ComposeUiTest.bounds(tag: String): Rect = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
    /** The node's own text, or (a block that merges its parts) the texts of its parts in order. */
    private fun ComposeUiTest.text(tag: String): String {
        fun own(n: androidx.compose.ui.semantics.SemanticsNode) = n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty()
        fun all(n: androidx.compose.ui.semantics.SemanticsNode): String = own(n).ifEmpty { n.children.joinToString("") { all(it) } }
        return all(onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode())
    }
    private fun ComposeUiTest.spoken(tag: String): String =
        onNodeWithTag(tag).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()
    private fun ComposeUiTest.clickable(tag: String) = onNodeWithTag(tag).fetchSemanticsNode().config.getOrNull(SemanticsActions.OnClick) != null
    private fun ComposeUiTest.row(date: String) = BurnedTags.row(date)
    private fun ComposeUiTest.waitFor(timeout: Long = 10_000, condition: () -> Boolean) = waitUntil(timeoutMillis = timeout, condition = condition)
    private fun Run.reads() = seen.count { it == history }
    /** A node whose text is exactly [text] (the chart's heading has no tag of ours). */
    private fun ComposeUiTest.hasText(text: String) = onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun ComposeUiTest.stateOf(tag: String) = onNodeWithTag(tag).fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription).orEmpty()

    /** The chart of Dagdoel is on the page and "Gegeten en verbrand" is not (design 1: never both). */
    private fun ComposeUiTest.assertChartNotSection() {
        waitFor { hasText(nl["target.history"]) }
        assertEquals(0, count(BurnedTags.HEADING))
        assertEquals(0, count(BurnedTags.LIST))
        assertEquals(0, count(BurnedTags.LABEL))
    }

    // ---- section choice (design 1, acceptance 1) ----

    @Test
    fun `Gewicht shows Gegeten en verbrand and not the chart`() = runDesktopComposeUiTest(393, 2800) {
        open(newRun(mapOf(history to read("food-history-burned"))))
        assertEquals(nl["burned.title"], text(BurnedTags.HEADING))
        assertEquals(1, count(BurnedTags.HEADING), "one section")
        assertFalse(hasText(nl["target.history"]), "the chart's heading is not on the page")
        assertEquals(0, count("food-target-key"), "the chart's key is not on the page")
    }

    @Test
    fun `an answer without a burned value shows the chart as before`() = runDesktopComposeUiTest(393, 2800) {
        open(newRun(emptyMap()), wait = null)
        assertChartNotSection()
    }

    @Test
    fun `an answer without weeks shows the chart`() = runDesktopComposeUiTest(393, 2800) {
        open(newRun(mapOf(history to variant { it.copy(weeks = emptyList()) })), wait = null)
        assertChartNotSection()
    }

    @Test
    fun `an answer without an eaten value shows the chart`() = runDesktopComposeUiTest(393, 2800) {
        open(newRun(mapOf(history to variant { h -> h.copy(days = h.days.map { it.copy(intakeKcal = null) }) })), wait = null)
        assertChartNotSection()
    }

    // ---- the door to Eten (ADR 0022 F40.3) ----

    @Test
    fun `a day with nothing written opens and its last line goes to that day in Eten`() = runDesktopComposeUiTest(393, 2800) {
        dev.opencoach.mobile.ui.screens.today.BurnedSeed.start = dev.opencoach.mobile.text.BurnedState(week = "2026-11-30", open = setOf("2026-12-05"))
        val run = newRun(mapOf(history to read("food-history-burned")))
        try {
            open(run)
            waitFor { count(BurnedTags.toFood("2026-12-05")) == 1 }
            assertEquals(nl["burned.day.toFood"], text(BurnedTags.toFood("2026-12-05")))
            onNodeWithTag(BurnedTags.toFood("2026-12-05")).performClick()
            waitForIdle()
            assertEquals(listOf("food-day:2026-12-05"), run.opened)
            assertEquals(1, count(BurnedTags.open("2026-12-05")), "the day stays open for the way back")
        } finally {
            dev.opencoach.mobile.ui.screens.today.BurnedSeed.start = dev.opencoach.mobile.text.BurnedState()
        }
    }

    // ---- the week (design 2, acceptance 3) ----

    @Test
    fun `it opens on the running week with its days up to today`() = runDesktopComposeUiTest(393, 2800) {
        open(newRun(mapOf(history to read("food-history-burned"))))
        assertEquals("Deze week${NB}· 7 – 13 dec", text(BurnedTags.LABEL))
        assertEquals(listOf(true, true, true), listOf("2026-12-07", "2026-12-08", "2026-12-09").map { count(BurnedTags.row(it)) == 1 })
        assertEquals(0, count(BurnedTags.row("2026-12-10")), "days still to come get no row")
        assertEquals(0, count(BurnedTags.row("2026-12-06")))
    }

    @Test
    fun `an answer that ends on a Monday opens on last week`() = runDesktopComposeUiTest(393, 2800) {
        val monday = variant { h -> h.copy(days = h.days.filter { it.date != "2026-12-08" && it.date != "2026-12-09" }) }
        open(newRun(mapOf(history to monday)))
        assertEquals("Vorige week${NB}· 30 nov – 6 dec", text(BurnedTags.LABEL))
        assertEquals(1, count(BurnedTags.row("2026-11-30")))
    }

    @Test
    fun `the week buttons move one week and the ends keep their width`() = runDesktopComposeUiTest(393, 2800) {
        open(newRun(mapOf(history to read("food-history-burned"))))
        val labelLeft = bounds(BurnedTags.LABEL).left
        assertEquals(0, count(BurnedTags.NEXT), "the newest week has no next button")
        assertEquals(1, count("${BurnedTags.NEXT}.gap"), "it keeps its width")
        onNodeWithTag(BurnedTags.PREV).performClick()
        waitForIdle()
        assertEquals("Vorige week${NB}· 30 nov – 6 dec", text(BurnedTags.LABEL))
        assertEquals(1, count(BurnedTags.NEXT))
        assertEquals(labelLeft, bounds(BurnedTags.LABEL).left, "the label does not shift when a button appears")
        repeat(6) { onNodeWithTag(BurnedTags.PREV).performClick(); waitForIdle() }
        assertEquals("19 – 25 okt", text(BurnedTags.LABEL))
        assertEquals(0, count(BurnedTags.PREV), "the oldest week has no previous button")
        assertEquals(1, count("${BurnedTags.PREV}.gap"))
        assertEquals(labelLeft, bounds(BurnedTags.LABEL).left)
    }

    @Test
    fun `at the end of the weeks the focus goes to the other button`() = runDesktopComposeUiTest(393, 2800) {
        open(newRun(mapOf(history to read("food-history-burned"))))
        repeat(7) { onNodeWithTag(BurnedTags.PREV).performClick(); waitForIdle() }
        assertEquals(0, count(BurnedTags.PREV))
        onNodeWithTag(BurnedTags.NEXT).assertIsFocused()
    }

    @Test
    fun `the buttons are named by their words`() = runDesktopComposeUiTest(393, 2800) {
        open(newRun(mapOf(history to read("food-history-burned"))))
        assertEquals(nl["burned.prevWeek"], spoken(BurnedTags.PREV))
        onNodeWithTag(BurnedTags.PREV).performClick()
        waitForIdle()
        assertEquals(nl["burned.nextWeek"], spoken(BurnedTags.NEXT))
        assertTrue(bounds(BurnedTags.PREV).width >= 44f && bounds(BurnedTags.PREV).height >= 44f, "targets are 44 or more")
    }

    // ---- the week in one sentence ----

    @Test
    fun `four counted days lead with the mean and the running week says only the few line`() = runDesktopComposeUiTest(393, 2800) {
        open(newRun(mapOf(history to read("food-history-burned"))))
        assertEquals("Nog geen gemiddelde. Dagen die meetellen: 2${NB}van${NB}de${NB}4 die nodig zijn.", text(BurnedTags.MEAN))
        onNodeWithTag(BurnedTags.PREV).performClick()
        waitForIdle()
        assertEquals("280${NB}kcal minder", text(BurnedTags.MEAN_LEAD))
        assertEquals("gegeten dan verbrand, gemiddeld per dag over de 4${NB}dagen die meetellen", text(BurnedTags.MEAN_TAIL))
    }

    /** R7: the lead (22/26) has its own line, the tail (15/21) starts on the next one; one speech stop. */
    private fun ComposeUiTest.assertMeanOnTwoLines() {
        val lead = bounds(BurnedTags.MEAN_LEAD)
        val tail = bounds(BurnedTags.MEAN_TAIL)
        assertTrue(lead.height < 40f, "the lead is one line: ${lead.height}")
        assertTrue(lead.bottom <= tail.top + 0.5f, "the tail starts under the lead: $lead $tail")
        assertEquals(4f * density.density, tail.top - lead.bottom, 0.5f, "a gap of 4 between the lead and the tail (N1)")
        assertEquals(26f / 22f, lineHeightRatio(BurnedTags.MEAN_LEAD) ?: 0f, 0.01f, "the lead is 22 over 26")
        assertEquals(21f / 15f, lineHeightRatio(BurnedTags.MEAN_TAIL) ?: 0f, 0.01f, "the tail is 15 over 21")
        assertEquals(0, onNodeWithTag(BurnedTags.MEAN).fetchSemanticsNode().children.size, "one speech stop, no parts")
        assertEquals("280 kcal minder gegeten dan verbrand, gemiddeld per dag over de 4 dagen die meetellen", spoken(BurnedTags.MEAN))
    }

    @Test
    fun `the lead of the mean has its own line and the tail starts on the next`() = runDesktopComposeUiTest(393, 2800) {
        lastWeek()
        assertMeanOnTwoLines()
    }

    @Test
    fun `the lead of the mean has its own line also on the iPad`() = runDesktopComposeUiTest(1180, 2800) {
        lastWeek()
        assertMeanOnTwoLines()
        assertTrue(bounds(BurnedTags.MEAN_TAIL).height <= 21f * 2 + 1f, "on the iPad the tail needs no third line")
    }

    // ---- the rows ----

    private fun ComposeUiTest.lastWeek(run: Run = newRun(mapOf(history to read("food-history-burned")))) {
        open(run)
        onNodeWithTag(BurnedTags.PREV).performClick()
        waitForIdle()
    }

    @Test
    fun `the days of last week speak as the design says`() = runDesktopComposeUiTest(393, 2800) {
        lastWeek()
        assertEquals("Maandag 30 november. Gegeten 2.150 kcal, verbrand 2.840 kcal. 690 kcal minder gegeten dan verbrand.", spoken(BurnedTags.row("2026-11-30")))
        assertEquals("Dinsdag 1 december. Gegeten 3.120 kcal, verbrand 2.480 kcal. 640 kcal meer gegeten dan verbrand.", spoken(BurnedTags.row("2026-12-01")))
        assertEquals("Donderdag 3 december. Gegeten 2.330 kcal, verbrand 2.710 kcal. Niet volledig.", spoken(BurnedTags.row("2026-12-03")))
        assertEquals("Vrijdag 4 december. Gegeten 2.290 kcal. Niets van Garmin.", spoken(BurnedTags.row("2026-12-04")))
        assertEquals("Zaterdag 5 december. Verbrand 2.530 kcal. Niets opgeschreven.", spoken(BurnedTags.row("2026-12-05")))
    }

    @Test
    fun `a day without burned is plain text and a day with burned is a button`() = runDesktopComposeUiTest(393, 2800) {
        lastWeek()
        assertFalse(clickable(BurnedTags.row("2026-12-04")), "nothing burned: no button")
        assertTrue(clickable(BurnedTags.row("2026-11-30")))
        assertTrue(clickable(BurnedTags.row("2026-12-05")), "nothing eaten but burned: a button")
        assertEquals(Lang.NL.redesign["disclosure.collapsed"], stateOf(BurnedTags.row("2026-11-30")))
    }

    @Test
    fun `the seven rows share one column of bars and one column of words`() = runDesktopComposeUiTest(393, 2800) {
        lastWeek()
        val week = (30..30).map { "2026-11-$it" } + (1..6).map { "2026-12-0$it" }
        val bars = week.map { bounds(BurnedTags.bars(it)) }
        assertEquals(1, bars.map { it.left }.distinct().size, "bars start on one line")
        assertEquals(1, bars.map { it.right }.distinct().size, "bars end on one line (the chevron keeps its width on a day that cannot open)")
        assertTrue(week.all { bounds(BurnedTags.row(it)).height >= 48f }, "rows are 48 high or more")
    }

    @Test
    fun `a bar is as long as its number against the highest number of the whole answer`() = runDesktopComposeUiTest(393, 2800) {
        lastWeek()
        // 2.840 burned and 2.150 eaten of 3.547 (the highest number of the 8 weeks): the same length in every week (design 2 Bars).
        val room = bounds(BurnedTags.bars("2026-11-30")).width - 50f
        assertTrue(room > 0f)
        assertEquals(room * 2840f / 3547f, bounds(BurnedTags.bar("2026-11-30", eaten = false)).width, 1f)
        assertEquals(room * 2150f / 3547f, bounds(BurnedTags.bar("2026-11-30", eaten = true)).width, 1f)
        assertTrue(bounds(BurnedTags.bar("2026-11-30", eaten = true)).bottom <= bounds(BurnedTags.bar("2026-11-30", eaten = false)).top, "eaten above burned")
        // The same number a week earlier is the same length (no per-week scale).
        repeat(2) { onNodeWithTag(BurnedTags.PREV).performClick(); waitForIdle() }
        assertEquals(room * 2976f / 3547f, bounds(BurnedTags.bar("2026-11-19", eaten = false)).width, 1f)
    }

    @Test
    fun `a null part has no bar`() = runDesktopComposeUiTest(393, 2800) {
        lastWeek()
        assertEquals(0, count(BurnedTags.bar("2026-12-05", eaten = true)), "nothing eaten: a dash and no bar")
        assertEquals(1, count(BurnedTags.bar("2026-12-05", eaten = false)))
        assertEquals(0, count(BurnedTags.bar("2026-12-04", eaten = false)), "nothing burned")
        assertEquals(1, count(BurnedTags.bar("2026-12-04", eaten = true)))
    }

    // ---- opening a day (design 2, acceptance 2 and 5) ----

    @Test
    fun `a tap opens the day under its row and a second tap closes it`() = runDesktopComposeUiTest(393, 2800) {
        lastWeek()
        assertEquals(0, count(BurnedTags.open("2026-11-30")))
        onNodeWithTag(BurnedTags.row("2026-11-30")).performClick()
        waitForIdle()
        assertEquals(1, count(BurnedTags.open("2026-11-30")))
        val block = text(BurnedTags.open("2026-11-30"))
        assertTrue(block.contains("690${NB}kcal minder gegeten dan verbrand."), block)
        assertTrue(block.contains(nl["burned.resting"]) && block.contains("1.712${NB}kcal"), block)
        assertTrue(block.contains(nl["burned.active"]) && block.contains("1.128${NB}kcal"), block)
        assertTrue(bounds(BurnedTags.open("2026-11-30")).top >= bounds(BurnedTags.row("2026-11-30")).bottom - 1f, "directly under its row")
        assertEquals(Lang.NL.redesign["disclosure.expanded"], stateOf(BurnedTags.row("2026-11-30")))
        onNodeWithTag(BurnedTags.row("2026-11-30")).performClick()
        waitForIdle()
        assertEquals(0, count(BurnedTags.open("2026-11-30")))
    }

    @Test
    fun `an open day starts at the left edge of the bars`() = runDesktopComposeUiTest(393, 2800) {
        lastWeek()
        onNodeWithTag(BurnedTags.row("2026-11-30")).performClick()
        waitForIdle()
        assertEquals(bounds(BurnedTags.bars("2026-11-30")).left, bounds(BurnedTags.open("2026-11-30")).left, 0.5f)
    }

    @Test
    fun `two days can be open together and the week buttons close both`() = runDesktopComposeUiTest(393, 2800) {
        lastWeek()
        onNodeWithTag(BurnedTags.row("2026-11-30")).performClick()
        onNodeWithTag(BurnedTags.row("2026-12-01")).performClick()
        waitForIdle()
        assertEquals(1 to 1, count(BurnedTags.open("2026-11-30")) to count(BurnedTags.open("2026-12-01")))
        onNodeWithTag(BurnedTags.PREV).performClick()
        waitForIdle()
        onNodeWithTag(BurnedTags.NEXT).performClick()
        waitForIdle()
        assertEquals(0 to 0, count(BurnedTags.open("2026-11-30")) to count(BurnedTags.open("2026-12-01")), "all closed")
    }

    @Test
    fun `opening a day moves nothing above it and the focus stays on its row`() = runDesktopComposeUiTest(393, 2800) {
        lastWeek()
        val before = listOf(BurnedTags.HEADING, BurnedTags.PREV, BurnedTags.LABEL, BurnedTags.row("2026-11-30"), BurnedTags.row("2026-12-01")).map { bounds(it).top }
        onNodeWithTag(BurnedTags.row("2026-12-01")).requestFocus()
        onNodeWithTag(BurnedTags.row("2026-12-01")).performClick()
        waitForIdle()
        val after = listOf(BurnedTags.HEADING, BurnedTags.PREV, BurnedTags.LABEL, BurnedTags.row("2026-11-30"), BurnedTags.row("2026-12-01")).map { bounds(it).top }
        assertEquals(before, after, "heading, buttons and the rows above and at the tapped day stay where they are")
        onNodeWithTag(BurnedTags.row("2026-12-01")).assertIsFocused()
    }

    @Test
    fun `a day without its parts says so instead of the two lines`() = runDesktopComposeUiTest(393, 2800) {
        val run = newRun(mapOf(history to read("food-history-burned")))
        open(run)
        repeat(3) { onNodeWithTag(BurnedTags.PREV).performClick(); waitForIdle() }
        onNodeWithTag(BurnedTags.row("2026-11-19")).performClick()
        waitForIdle()
        val block = text(BurnedTags.open("2026-11-19"))
        assertTrue(block.contains(nl["burned.day.noParts"]), block)
        assertFalse(block.contains(nl["burned.resting"]), block)
        assertTrue(block.contains("561${NB}kcal minder gegeten dan verbrand."), block)
    }

    @Test
    fun `a day with a difference of zero reads Evenveel when it opens`() = runDesktopComposeUiTest(393, 2800) {
        val zero = variant { h -> h.copy(days = h.days.map { if (it.date == "2026-12-02") it.copy(balanceKcal = 0.0) else it }) }
        lastWeek(newRun(mapOf(history to zero)))
        onNodeWithTag(BurnedTags.row("2026-12-02")).performClick()
        waitForIdle()
        assertTrue(text(BurnedTags.open("2026-12-02")).contains(nl["burned.day.equal"]))
    }

    @Test
    fun `the waiting day says it waits for Garmin and the burned bar is the open one`() = runDesktopComposeUiTest(393, 2800) {
        open(newRun(mapOf(history to read("food-history-waiting"))))
        assertEquals("Dinsdag 8 december. Gegeten 2.870 kcal, verbrand 2.640 kcal. Wacht op Garmin.", spoken(BurnedTags.row("2026-12-08")))
        // The bar itself: the burned one is the open one, the eaten one is full; today has both open (design 2 table, rows 1 and 8).
        assertEquals(false, barOpen("2026-12-08", eaten = true), "eaten is a full bar")
        assertEquals(true, barOpen("2026-12-08", eaten = false), "burned waits for the watch: the open bar")
        assertEquals(listOf(true, true), listOf(barOpen("2026-12-09", true), barOpen("2026-12-09", false)), "today: both bars open")
    }

    @Test
    fun `an incomplete day has its eaten bar open and a complete one none`() = runDesktopComposeUiTest(393, 2800) {
        lastWeek()
        assertEquals(true, barOpen("2026-12-03", eaten = true), "not complete: the eaten bar is open")
        assertEquals(false, barOpen("2026-12-03", eaten = false))
        assertEquals(listOf(false, false), listOf(barOpen("2026-11-30", true), barOpen("2026-11-30", false)))
    }

    private fun ComposeUiTest.barOpen(date: String, eaten: Boolean): Boolean? =
        onNodeWithTag(BurnedTags.bar(date, eaten), useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(BurnedBarOpen)

    // ---- the state table (design 4) ----

    @Test
    fun `a re-read that lands keeps the week the open days and the focus`() = runDesktopComposeUiTest(393, 2800) {
        val run = newRun(mapOf(history to read("food-history-burned")))
        lastWeek(run)
        onNodeWithTag(BurnedTags.row("2026-11-30")).requestFocus()
        onNodeWithTag(BurnedTags.row("2026-11-30")).performClick()
        waitForIdle()
        run.routes[history] = variant { h -> h.copy(days = h.days.map { if (it.date == "2026-11-30") it.copy(intakeKcal = 2222.0, balanceKcal = -618.0) else it }) }
        runOnUiThread { run.host.stores.food.history.reload(keepOnError = true) }
        waitFor { spoken(BurnedTags.row("2026-11-30")).contains("2.222") }
        assertEquals("Vorige week${NB}· 30 nov – 6 dec", text(BurnedTags.LABEL))
        assertTrue(text(BurnedTags.open("2026-11-30")).contains("618${NB}kcal minder"), "open and with the new number in place")
        onNodeWithTag(BurnedTags.row("2026-11-30")).assertIsFocused()
    }

    @Test
    fun `a re-read that fails after a pull changes nothing and adds no line`() = runDesktopComposeUiTest(393, 2800) {
        val run = newRun(mapOf(history to read("food-history-burned")))
        lastWeek(run)
        onNodeWithTag(BurnedTags.row("2026-11-30")).performClick()
        waitForIdle()
        val before = run.reads()
        run.routes[history] = down
        runOnUiThread { run.host.stores.food.history.reload(keepOnError = true) }
        waitFor { run.reads() == before + 1 }
        waitForIdle()
        assertEquals("Vorige week${NB}· 30 nov – 6 dec", text(BurnedTags.LABEL))
        assertEquals(1, count(BurnedTags.open("2026-11-30")))
        assertEquals(1, count(BurnedTags.LIST))
        assertEquals(0, count(BurnedTags.RETRY), "no failed section")
        assertEquals(0, count(BurnedTags.ERROR), "no line")
    }

    @Test
    fun `a re-read that takes burned from an open day closes it and moves the focus to the heading`() = runDesktopComposeUiTest(393, 2800) {
        val run = newRun(mapOf(history to read("food-history-burned")))
        open(run)
        onNodeWithTag(BurnedTags.row("2026-12-08")).performClick()
        onNodeWithTag(BurnedTags.row("2026-12-07")).performClick()
        onNodeWithTag(BurnedTags.row("2026-12-07")).requestFocus()
        waitForIdle()
        onNodeWithTag(BurnedTags.row("2026-12-07")).assertIsFocused()
        assertEquals(1, count(BurnedTags.open("2026-12-07")))
        run.routes[history] = variant { h -> h.copy(days = h.days.map { if (it.date == "2026-12-07") it.copy(burnedKcal = null, balanceKcal = null, burnedRestingKcal = null, burnedActiveKcal = null) else it }) }
        runOnUiThread { run.host.stores.food.history.reload(keepOnError = true) }
        waitFor { !clickable(BurnedTags.row("2026-12-07")) }
        waitForIdle()
        assertEquals(0, count(BurnedTags.open("2026-12-07")), "it closed")
        assertEquals(1, count(BurnedTags.open("2026-12-08")), "the other stays open")
        onNodeWithTag(BurnedTags.HEADING).assertIsFocused()
        // The value comes back: the day does not open again by itself.
        run.routes[history] = read("food-history-burned")
        runOnUiThread { run.host.stores.food.history.reload(keepOnError = true) }
        waitFor { clickable(BurnedTags.row("2026-12-07")) }
        waitForIdle()
        assertEquals(0, count(BurnedTags.open("2026-12-07")))
    }

    @Test
    fun `a week that left the answer gives the default week`() = runDesktopComposeUiTest(393, 2800) {
        val run = newRun(mapOf(history to read("food-history-burned")))
        lastWeek(run)
        run.routes[history] = variant { h -> h.copy(weeks = h.weeks.filter { it.from != "2026-11-30" }) }
        runOnUiThread { run.host.stores.food.history.reload(keepOnError = true) }
        waitFor { text(BurnedTags.LABEL).startsWith("Deze week") }
        assertEquals("Deze week${NB}· 7 – 13 dec", text(BurnedTags.LABEL))
    }

    @Test
    fun `the week stays when the answer of a new day lands`() = runDesktopComposeUiTest(393, 2800) {
        // Monday evening: the answer ends on Monday and opens on last week. Tuesday's answer would default to the running week; the picked week stays.
        val monday = variant { h -> h.copy(days = h.days.filter { it.date <= "2026-12-07" }) }
        val run = newRun(mapOf(history to monday))
        open(run)
        assertEquals("Vorige week${NB}· 30 nov – 6 dec", text(BurnedTags.LABEL))
        run.routes[history] = read("food-history-burned")
        runOnUiThread { run.host.stores.food.history.reload(keepOnError = true) }
        waitFor { count(BurnedTags.row("2026-12-09")) == 0 && spoken(BurnedTags.row("2026-11-30")).isNotEmpty() && run.reads() == 2 }
        waitForIdle()
        assertEquals("Vorige week${NB}· 30 nov – 6 dec", text(BurnedTags.LABEL), "the week stays")
    }

    @Test
    fun `an answer of yesterday keeps its vandaag loopt nog until the new one lands`() = runDesktopComposeUiTest(393, 2800) {
        // The server gives today (the last day) no difference yet.
        val yesterday = variant { h -> h.copy(days = h.days.filter { it.date <= "2026-12-08" }.map { if (it.date == "2026-12-08") it.copy(balanceKcal = null) else it }) }
        val run = newRun(mapOf(history to yesterday))
        open(run)
        assertTrue(spoken(BurnedTags.row("2026-12-08")).endsWith("Vandaag loopt nog."), spoken(BurnedTags.row("2026-12-08")))
        run.device = "2026-12-09"
        // The device is a day on: nothing changes until the re-read lands (today is the last day of the answer, not the clock).
        waitForIdle()
        assertTrue(spoken(BurnedTags.row("2026-12-08")).endsWith("Vandaag loopt nog."))
        run.routes[history] = read("food-history-burned")
        runOnUiThread { run.host.stores.food.history.reload(keepOnError = true) }
        waitFor { count(BurnedTags.row("2026-12-09")) == 1 }
        assertTrue(spoken(BurnedTags.row("2026-12-08")).endsWith("230 kcal meer gegeten dan verbrand."), spoken(BurnedTags.row("2026-12-08")))
    }

    // ---- FAILED and LOADING (design 4) ----

    @Test
    fun `nothing known and a failed read shows the error line and the verb`() = runDesktopComposeUiTest(393, 2800) {
        open(newRun(mapOf(history to down)), wait = BurnedTags.RETRY)
        assertEquals(nl["target.history"], text(BurnedTags.HEADING))
        assertEquals(nl["target.historyError"], text(BurnedTags.ERROR))
        assertTrue(text(BurnedTags.RETRY).contains(nl["food.retry"]), text(BurnedTags.RETRY))
        assertEquals(0, count(BurnedTags.LIST))
    }

    @Test
    fun `Probeer opnieuw reads again and a second tap while it reads does nothing`() = runDesktopComposeUiTest(393, 2800) {
        val run = newRun(mapOf(history to down))
        open(run, wait = BurnedTags.RETRY)
        val first = run.reads()
        // The read that Probeer opnieuw starts hangs: the verb is busy and the failed block stays (no skeleton, no heading change).
        run.routes[history] = "HANG"
        onNodeWithTag(BurnedTags.RETRY).performClick()
        waitFor { run.reads() == first + 1 }
        waitForIdle()
        onNodeWithTag(BurnedTags.RETRY).performClick()
        waitForIdle()
        assertEquals(first + 1, run.reads(), "a second tap while it reads does nothing")
        assertEquals(1, count(BurnedTags.RETRY))
        assertEquals(0, count(BurnedTags.LOADING_BLOCK))
        assertEquals(nl["target.history"], text(BurnedTags.HEADING))
    }

    @Test
    fun `the focus the verb had goes to the heading when the read lands`() = runDesktopComposeUiTest(393, 2800) {
        val run = newRun(mapOf(history to down))
        open(run, wait = BurnedTags.RETRY)
        onNodeWithTag(BurnedTags.RETRY).requestFocus()
        run.routes[history] = read("food-history-burned")
        onNodeWithTag(BurnedTags.RETRY).performClick()
        waitFor { count(BurnedTags.LABEL) == 1 }
        waitForIdle()
        onNodeWithTag(BurnedTags.HEADING).assertIsFocused()
    }

    @Test
    fun `the loading state is a block of 23 at 45 percent a gap of 12 and a block of 336 without a heading`() = runDesktopComposeUiTest(393, 2800) {
        val gate = CompletableDeferred<Unit>()
        open(newRun(mapOf(history to read("food-history-burned"))), gates = mapOf(history to gate), wait = BurnedTags.LOADING_BLOCK)
        assertEquals(0, count(BurnedTags.HEADING), "no heading yet: it could be either")
        val title = bounds(BurnedTags.LOADING_TITLE)
        val block = bounds(BurnedTags.LOADING_BLOCK)
        assertEquals(23f, title.height, 0.5f)
        assertEquals(0.45f, title.width / block.width, 0.01f)
        assertEquals(336f, block.bottom - title.bottom - 12f, 0.5f)
        gate.complete(Unit)
        waitFor { count(BurnedTags.LABEL) == 1 }
        assertEquals(0, count(BurnedTags.LOADING_BLOCK))
    }

    // ---- mode (design 4) ----

    @Test
    fun `a mode known without a Garmin shows the chart and a connected one the section`() = runDesktopComposeUiTest(393, 2800) {
        val run = newRun(mapOf(history to read("food-history-burned"), "/api/functions" to none))
        open(run, wait = null)
        assertChartNotSection()
    }

    @Test
    fun `the mode becomes no Garmin the chart shows at once also when the re-read fails and the week and open days are cleared`() = runDesktopComposeUiTest(393, 2800) {
        val run = newRun(mapOf(history to read("food-history-burned"), "/api/functions" to connected))
        lastWeek(run)
        onNodeWithTag(BurnedTags.row("2026-11-30")).performClick()
        waitForIdle()
        assertEquals(1, count(BurnedTags.open("2026-11-30")))
        run.routes[history] = down
        run.routes["/api/functions"] = none
        runOnUiThread { run.host.stores.functions.view.reload() }
        waitFor { count(BurnedTags.LIST) == 0 }
        waitFor { hasText(nl["target.history"]) }
        // The re-read fails: the chart stays (the data is kept).
        runOnUiThread { run.host.stores.food.history.reload(keepOnError = true) }
        waitFor { run.reads() >= 2 }
        waitForIdle()
        assertTrue(hasText(nl["target.history"]))
        assertEquals(0, count(BurnedTags.LIST))
        assertEquals(0, count(BurnedTags.RETRY))
        // The mode is connected again: a new visit, the default week, nothing open.
        run.routes[history] = read("food-history-burned")
        run.routes["/api/functions"] = connected
        runOnUiThread { run.host.stores.functions.view.reload(); run.host.stores.food.history.reload(keepOnError = true) }
        waitFor { count(BurnedTags.LABEL) == 1 }
        assertEquals("Deze week${NB}· 7 – 13 dec", text(BurnedTags.LABEL))
        assertEquals(0, count(BurnedTags.open("2026-11-30")))
    }

    // ---- language, size, another tab (design 4) ----

    @Test
    fun `a language change keeps the week and the open days and changes the words`() = runDesktopComposeUiTest(393, 2800) {
        val run = newRun(mapOf(history to read("food-history-burned")))
        lastWeek(run)
        onNodeWithTag(BurnedTags.row("2026-11-30")).performClick()
        waitForIdle()
        run.lang.value = Lang.EN
        waitFor { text(BurnedTags.HEADING) == Lang.EN.food["burned.title"] }
        assertEquals("Last week${NB}· 30 Nov – 6 Dec", text(BurnedTags.LABEL))
        assertEquals(1, count(BurnedTags.open("2026-11-30")))
        assertTrue(text(BurnedTags.open("2026-11-30")).contains("You ate 690${NB}kcal less than you burned."))
        assertEquals(
            "Monday 30 November. Eaten 2,150 kcal, burned 2,840 kcal. You ate 690 kcal less than you burned.", spoken(BurnedTags.row("2026-11-30")),
        )
    }

    // ---- day changed (design 4) ----

    @Test
    fun `a return on a later day reads again once per return and never on its own`() = runDesktopComposeUiTest(393, 2800) {
        val run = newRun(mapOf(history to read("food-history-burned")))
        open(run)
        waitForIdle()
        assertEquals(1, run.reads(), "the page reads once when it opens; the first resume is not a return")
        // Back to the front on the same day: nothing.
        returnToPage()
        waitForIdle()
        assertEquals(1, run.reads())
        // A later calendar day than the last day of the answer: one read per return.
        run.device = "2026-12-10"
        returnToPage()
        waitFor { run.reads() == 2 }
        waitForIdle()
        // The server still answers yesterday: no loop, no read until the next return.
        Thread.sleep(300)
        waitForIdle()
        assertEquals(2, run.reads())
        returnToPage()
        waitFor { run.reads() == 3 }
    }

    @Test
    fun `a return on a later day whose read fails keeps the section as it was`() = runDesktopComposeUiTest(393, 2800) {
        val run = newRun(mapOf(history to read("food-history-burned")))
        open(run)
        run.device = "2026-12-10"
        run.routes[history] = down
        returnToPage()
        waitFor { run.reads() == 2 }
        waitForIdle()
        assertEquals("Deze week${NB}· 7 – 13 dec", text(BurnedTags.LABEL))
        assertEquals(1, count(BurnedTags.LIST))
        assertEquals(0, count(BurnedTags.RETRY), "the data is kept: no failed section")
    }

    @Test
    fun `Gewicht still reads the history once when it opens`() = runDesktopComposeUiTest(393, 2800) {
        val run = newRun(mapOf(history to read("food-history-burned")))
        open(run)
        waitForIdle()
        assertEquals(1, run.reads())
    }

    // ---- large text and narrow (design 5, acceptance 8) ----

    @Test
    fun `at AX5 the rows are stacked without bars and the key and nothing is cut`() = runDesktopComposeUiTest(393, 9000) {
        lifeOwner.registry.currentState = Lifecycle.State.RESUMED
        val run = newRun(mapOf(history to read("food-history-burned")))
        setContent { Host(run, PlatformA11y.Ax5) }
        waitUntil(timeoutMillis = 10_000) { count(BurnedTags.LABEL) == 1 }
        waitForIdle()
        assertEquals(0, count(BurnedTags.KEY), "the key goes")
        assertEquals(0, count(BurnedTags.bars("2026-12-07")), "no bars")
        assertEquals("Deze week\n7 – 13 dec", text(BurnedTags.LABEL), "the range on a second line")
        assertEquals("Deze week · 7 – 13 dec", spoken(BurnedTags.LABEL).replace(NB, ' '))
        for (d in listOf("2026-12-07", "2026-12-08", "2026-12-09")) {
            val b = bounds(BurnedTags.row(d))
            assertTrue(b.left >= 0f && b.right <= 393f, "$d inside the width: $b")
            assertTrue(b.height >= 48f)
        }
    }

    @Test
    fun `at AX5 the heading the pager and the first row stay in place when a day opens and a week changes`() = runDesktopComposeUiTest(393, 9000) {
        lifeOwner.registry.currentState = Lifecycle.State.RESUMED
        val run = newRun(mapOf(history to read("food-history-burned")))
        setContent { Host(run, PlatformA11y.Ax5) }
        waitUntil(timeoutMillis = 10_000) { count(BurnedTags.LABEL) == 1 }
        waitForIdle()
        val tops = { listOf(BurnedTags.HEADING, BurnedTags.PREV, BurnedTags.LABEL, BurnedTags.MEAN).map { bounds(it).top } }
        val before = tops()
        onNodeWithTag(BurnedTags.row("2026-12-09")).performClick()
        waitForIdle()
        assertEquals(before, tops(), "opening a day moves nothing above it")
        assertEquals(1, count(BurnedTags.open("2026-12-09")))
        // An opened day's number is under its label (stacked).
        val block = text(BurnedTags.open("2026-12-09"))
        assertTrue(block.contains(nl["burned.resting"]), block)
    }

    @Test
    fun `at 320 wide nothing runs outside the screen`() = runDesktopComposeUiTest(320, 2800) {
        val run = newRun(mapOf(history to read("food-history-burned")))
        lastWeek(run)
        for (d in listOf("2026-11-30", "2026-12-01", "2026-12-02", "2026-12-03", "2026-12-04", "2026-12-05", "2026-12-06")) {
            val b = bounds(BurnedTags.row(d))
            assertTrue(b.left >= 0f && b.right <= 320f, "$d inside: $b")
            val bars = bounds(BurnedTags.bars(d))
            assertTrue(bars.width > 40f, "the bars keep room at 320: ${bars.width}")
        }
    }

    @Test
    fun `the heading the pager and the first row stay in place from one week to another`() = runDesktopComposeUiTest(393, 2800) {
        open(newRun(mapOf(history to read("food-history-burned"))))
        val tops = { listOf(BurnedTags.HEADING, BurnedTags.PREV, BurnedTags.LABEL).map { bounds(it).top } }
        val before = tops()
        onNodeWithTag(BurnedTags.PREV).performClick()
        waitForIdle()
        assertEquals(before, tops())
    }

    // ================= fix round 2 (design review R1 to R10, code review 1 to 10) =================

    private val ok get() = read("food-history-burned")
    private val weightPath = "/api/weight"
    private val chartAnswer get() = variant { it.copy(weeks = emptyList()) }
    private val mondayAnswer get() = variant { h -> h.copy(days = h.days.filter { it.date <= "2026-12-07" }) }
    private val weekLabelLast = "Vorige week${NB}· 30 nov – 6 dec"

    private fun ComposeUiTest.pull() = onRoot().performTouchInput { swipeDown(startY = 10f, endY = 1500f) }

    private fun ComposeUiTest.food(run: Run) = run.host.stores.food

    /** The answer that ends on [lastDay] is on show and no read is running. */
    private fun ComposeUiTest.landed(run: Run, lastDay: String): Boolean =
        (food(run).history.state.value as? LoadState.Data)?.let { !it.refreshing && it.value.days.lastOrNull()?.date == lastDay } == true

    // ---- code review 1: week, open days and the observer live above the weight error page ----

    @Test
    fun `a pull that fails on the weight and on the history and a retry bring the same week and open days back`() = runDesktopComposeUiTest(393, 2800) {
        val run = newRun(mapOf(history to ok))
        lastWeek(run)
        onNodeWithTag(BurnedTags.row("2026-11-30")).performClick()
        waitForIdle()
        val before = run.reads()
        run.routes[weightPath] = down
        run.routes[history] = down
        pull()
        waitFor { run.reads() > before }
        waitFor { count(BurnedTags.LIST) == 0 }
        // The error page replaced the column. A return on a later day still reads the history: the observer is not in the column.
        val afterPull = run.reads()
        run.device = "2026-12-10"
        returnToPage()
        waitFor { run.reads() > afterPull }
        run.routes.remove(weightPath)
        run.routes[history] = ok
        onNodeWithText(Lang.NL.dict.v2.retry).performClick()
        waitFor { count(BurnedTags.LABEL) == 1 }
        waitForIdle()
        assertEquals(weekLabelLast, text(BurnedTags.LABEL), "the same week")
        assertEquals(1, count(BurnedTags.open("2026-11-30")), "the same open day")
        assertEquals(0, count(BurnedTags.RETRY))
    }

    @Test
    fun `a pull where only the history fails leaves the section as it was`() = runDesktopComposeUiTest(393, 2800) {
        val run = newRun(mapOf(history to ok))
        lastWeek(run)
        onNodeWithTag(BurnedTags.row("2026-11-30")).performClick()
        waitForIdle()
        val before = run.reads()
        run.routes[history] = down
        pull()
        waitFor { run.reads() > before }
        waitForIdle()
        assertEquals(weekLabelLast, text(BurnedTags.LABEL))
        assertEquals(1, count(BurnedTags.open("2026-11-30")))
        assertEquals(0, count(BurnedTags.RETRY), "no failed section")
        assertEquals(0, count(BurnedTags.ERROR), "no line")
    }

    // ---- code review 2: another reader of the same loader (Dagdoel, the profile form) reloads it without keepOnError ----

    @Test
    fun `a plain reload of the history that fails leaves the week the open days and no verb`() = runDesktopComposeUiTest(393, 2800) {
        val run = newRun(mapOf(history to ok))
        lastWeek(run)
        onNodeWithTag(BurnedTags.row("2026-11-30")).performClick()
        waitForIdle()
        val before = run.reads()
        run.routes[history] = down
        runOnUiThread { food(run).history.reload() }
        waitFor { run.reads() == before + 1 }
        waitForIdle()
        assertIs<LoadState.Error>(food(run).history.state.value)
        assertEquals(weekLabelLast, text(BurnedTags.LABEL))
        assertEquals(1, count(BurnedTags.open("2026-11-30")))
        assertEquals(0, count(BurnedTags.RETRY))
        assertEquals(0, count(BurnedTags.ERROR))
        // Loading after the error (Dagdoel reads again): still the same section, no skeleton.
        run.routes[history] = "HANG"
        runOnUiThread { food(run).history.reload() }
        waitFor { run.reads() == before + 2 }
        waitForIdle()
        assertIs<LoadState.Loading>(food(run).history.state.value)
        assertEquals(weekLabelLast, text(BurnedTags.LABEL))
        assertEquals(0, count(BurnedTags.LOADING_BLOCK))
        assertEquals(0, count(BurnedTags.RETRY))
    }

    // ---- code review 5 and design decision 1: a new visit while the app stays alive ----

    private fun ComposeUiTest.secondVisit(run: Run, gates: MutableMap<String, CompletableDeferred<Unit>>): CompletableDeferred<Unit> {
        open(run, gates = gates)
        assertEquals(weekLabelLast, text(BurnedTags.LABEL), "Monday evening: the answer ends on Monday")
        run.show.value = false
        waitForIdle()
        assertEquals(0, count(BurnedTags.LABEL), "the page is left")
        val gate = CompletableDeferred<Unit>()
        gates[history] = gate
        run.routes[history] = ok
        run.device = "2026-12-09"
        run.show.value = true
        waitFor { count(BurnedTags.LABEL) == 1 }
        // The kept answer is on screen at once: no skeleton, its default week.
        assertEquals(0, count(BurnedTags.LOADING_BLOCK))
        assertEquals(weekLabelLast, text(BurnedTags.LABEL))
        return gate
    }

    @Test
    fun `a new visit draws the kept answer at once and the read it starts sets the week again`() = runDesktopComposeUiTest(393, 2800) {
        val gates = mutableMapOf<String, CompletableDeferred<Unit>>()
        val run = newRun(mapOf(history to mondayAnswer))
        val gate = secondVisit(run, gates)
        gate.complete(Unit)
        waitFor { text(BurnedTags.LABEL).startsWith("Deze week") }
        assertEquals("Deze week${NB}· 7 – 13 dec", text(BurnedTags.LABEL))
    }

    @Test
    fun `a new visit keeps the week after a tap on a week button before the read lands`() = runDesktopComposeUiTest(393, 2800) {
        val gates = mutableMapOf<String, CompletableDeferred<Unit>>()
        val run = newRun(mapOf(history to mondayAnswer))
        val gate = secondVisit(run, gates)
        onNodeWithTag(BurnedTags.PREV).performClick()
        waitForIdle()
        gate.complete(Unit)
        waitFor { landed(run, "2026-12-09") }
        waitForIdle()
        assertEquals("23 – 29 nov", text(BurnedTags.LABEL))
    }

    @Test
    fun `a new visit keeps the week after a tap on a day before the read lands`() = runDesktopComposeUiTest(393, 2800) {
        val gates = mutableMapOf<String, CompletableDeferred<Unit>>()
        val run = newRun(mapOf(history to mondayAnswer))
        val gate = secondVisit(run, gates)
        onNodeWithTag(BurnedTags.row("2026-11-30")).performClick()
        waitForIdle()
        gate.complete(Unit)
        waitFor { landed(run, "2026-12-09") }
        waitForIdle()
        assertEquals(weekLabelLast, text(BurnedTags.LABEL))
        assertEquals(1, count(BurnedTags.open("2026-11-30")))
    }

    @Test
    fun `a new visit keeps the week while keyboard focus is inside the section when the read lands`() = runDesktopComposeUiTest(393, 2800) {
        val gates = mutableMapOf<String, CompletableDeferred<Unit>>()
        val run = newRun(mapOf(history to mondayAnswer))
        val gate = secondVisit(run, gates)
        onNodeWithTag(BurnedTags.row("2026-11-30")).requestFocus()
        waitForIdle()
        gate.complete(Unit)
        waitFor { landed(run, "2026-12-09") }
        waitForIdle()
        assertEquals(weekLabelLast, text(BurnedTags.LABEL))
    }

    @Test
    fun `a new visit whose read fails keeps the week it showed`() = runDesktopComposeUiTest(393, 2800) {
        val gates = mutableMapOf<String, CompletableDeferred<Unit>>()
        val run = newRun(mapOf(history to mondayAnswer))
        val gate = secondVisit(run, gates)
        run.routes[history] = down
        gate.complete(Unit)
        waitFor { run.reads() == 2 }
        waitForIdle()
        assertEquals(weekLabelLast, text(BurnedTags.LABEL))
        assertEquals(0, count(BurnedTags.RETRY))
        assertEquals(0, count(BurnedTags.ERROR))
    }

    @Test
    fun `leaving the page and opening it again is a new visit with the default week and nothing open`() = runDesktopComposeUiTest(393, 2800) {
        val run = newRun(mapOf(history to ok))
        lastWeek(run)
        onNodeWithTag(BurnedTags.row("2026-11-30")).performClick()
        waitForIdle()
        assertEquals(1, count(BurnedTags.open("2026-11-30")))
        run.show.value = false
        waitForIdle()
        run.show.value = true
        waitFor { count(BurnedTags.LABEL) == 1 }
        waitFor { run.reads() == 2 }
        waitForIdle()
        assertEquals("Deze week${NB}· 7 – 13 dec", text(BurnedTags.LABEL))
        assertEquals(0, count(BurnedTags.open("2026-11-30")))
    }

    @Test
    fun `another login starts with the default week and nothing open`() = runDesktopComposeUiTest(393, 2800) {
        val run = newRun(mapOf(history to ok))
        lastWeek(run)
        onNodeWithTag(BurnedTags.row("2026-11-30")).performClick()
        waitForIdle()
        assertEquals(1, count(BurnedTags.open("2026-11-30")))
        val old = run.host.stores
        runOnUiThread { run.host.settings.setServerUrl("http://another") }
        waitFor { run.reads() == 2 && count(BurnedTags.LABEL) == 1 }
        waitForIdle()
        assertTrue(run.host.stores !== old, "new stores")
        assertEquals("Deze week${NB}· 7 – 13 dec", text(BurnedTags.LABEL))
        assertEquals(0, count(BurnedTags.open("2026-11-30")))
    }

    @Test
    fun `a week and an open day saved before the system dropped the composition come back and the opening read keeps them`() = runDesktopComposeUiTest(393, 2800) {
        val run = newRun(mapOf(history to ok))
        run.registry.value = androidx.compose.runtime.saveable.SaveableStateRegistry(null) { true }
        lastWeek(run)
        onNodeWithTag(BurnedTags.row("2026-11-30")).performClick()
        waitForIdle()
        val saved = run.registry.value?.performSave().orEmpty()
        assertTrue(saved.isNotEmpty(), "the page saved something")
        run.show.value = false
        waitForIdle()
        assertEquals(0, count(BurnedTags.LABEL), "the composition is gone")
        val before = (food(run).history.state.value as? LoadState.Data)?.value
        run.registry.value = androidx.compose.runtime.saveable.SaveableStateRegistry(saved) { true }
        run.show.value = true
        waitFor { count(BurnedTags.LABEL) == 1 }
        waitFor { run.reads() == 2 }
        // the opening read has landed with a new answer: this is the read that sets the default week in a new visit
        waitFor { (food(run).history.state.value as? LoadState.Data)?.let { !it.refreshing && it.value !== before } == true }
        waitForIdle()
        assertEquals(weekLabelLast, text(BurnedTags.LABEL), "the restored week, not the default one")
        assertEquals(1, count(BurnedTags.open("2026-11-30")), "the open day is still open")
    }

    @Test
    fun `a visit without saved state gets the default week when its opening read lands`() = runDesktopComposeUiTest(393, 2800) {
        val run = newRun(mapOf(history to ok))
        run.registry.value = androidx.compose.runtime.saveable.SaveableStateRegistry(null) { true }
        open(run)
        run.show.value = false
        waitForIdle()
        run.registry.value = androidx.compose.runtime.saveable.SaveableStateRegistry(null) { true }
        run.show.value = true
        waitFor { count(BurnedTags.LABEL) == 1 }
        waitFor { run.reads() == 2 }
        waitForIdle()
        assertEquals("Deze week${NB}· 7 – 13 dec", text(BurnedTags.LABEL))
    }

    @Test
    fun `a visit that starts on an old error shows the skeleton while its first read runs`() = runDesktopComposeUiTest(393, 2800) {
        val gates = mutableMapOf<String, CompletableDeferred<Unit>>()
        val run = newRun(mapOf(history to down))
        open(run, gates = gates, wait = BurnedTags.RETRY)
        run.show.value = false
        waitForIdle()
        val gate = CompletableDeferred<Unit>()
        gates[history] = gate
        run.routes[history] = ok
        run.show.value = true
        waitFor { food(run).history.state.value is LoadState.Loading }
        waitForIdle()
        assertEquals(1, count(BurnedTags.LOADING_BLOCK), "the skeleton, not the error line")
        assertEquals(0, count(BurnedTags.RETRY))
        assertEquals(0, count(BurnedTags.ERROR))
        gate.complete(Unit)
        waitFor { count(BurnedTags.LABEL) == 1 }
    }

    // ---- code review 4: FAILED reads again on a return on a later device day ----

    @Test
    fun `a failed section reads once on a return on a later day than its failed read`() = runDesktopComposeUiTest(393, 2800) {
        val run = newRun(mapOf(history to down))
        open(run, wait = BurnedTags.RETRY)
        waitForIdle()
        assertEquals(1, run.reads())
        returnToPage()
        waitForIdle()
        assertEquals(1, run.reads(), "the same day: nothing")
        run.device = "2026-12-10"
        run.routes[history] = ok
        returnToPage()
        waitFor { count(BurnedTags.LABEL) == 1 }
        assertEquals(2, run.reads(), "one read")
    }

    // ---- code review 3 and design M5: focus goes to the section heading ----

    @Test
    fun `focus on the verb goes to the heading of the chart when the read lands as the chart`() = runDesktopComposeUiTest(393, 2800) {
        val run = newRun(mapOf(history to down))
        open(run, wait = BurnedTags.RETRY)
        onNodeWithTag(BurnedTags.RETRY).requestFocus()
        run.routes[history] = chartAnswer
        onNodeWithTag(BurnedTags.RETRY).performClick()
        waitFor { hasText(nl["target.history"]) && count(BurnedTags.RETRY) == 0 }
        waitForIdle()
        onNodeWithText(nl["target.history"], useUnmergedTree = true).assertIsFocused()
    }

    @Test
    fun `focus on a row goes to the heading of the chart when the mode becomes no Garmin`() = runDesktopComposeUiTest(393, 2800) {
        val run = newRun(mapOf(history to ok, "/api/functions" to connected))
        lastWeek(run)
        onNodeWithTag(BurnedTags.row("2026-11-30")).requestFocus()
        waitForIdle()
        onNodeWithTag(BurnedTags.row("2026-11-30")).assertIsFocused()
        run.routes["/api/functions"] = none
        runOnUiThread { run.host.stores.functions.view.reload() }
        waitFor { count(BurnedTags.LIST) == 0 && hasText(nl["target.history"]) }
        waitForIdle()
        onNodeWithText(nl["target.history"], useUnmergedTree = true).assertIsFocused()
    }

    @Test
    fun `focus on a week button goes to the heading of the chart when the answer loses its burned values`() = runDesktopComposeUiTest(393, 2800) {
        val run = newRun(mapOf(history to ok))
        open(run)
        onNodeWithTag(BurnedTags.PREV).requestFocus()
        waitForIdle()
        run.routes[history] = chartAnswer
        runOnUiThread { food(run).history.reload(keepOnError = true) }
        waitFor { count(BurnedTags.LIST) == 0 && hasText(nl["target.history"]) }
        waitForIdle()
        onNodeWithText(nl["target.history"], useUnmergedTree = true).assertIsFocused()
    }

    // ---- code review 6: a row never inherits the open block of the row that stood there ----

    @Test
    fun `a week button closes every day at once and the new Monday does not show the open block of the old one`() = runDesktopComposeUiTest(393, 2800) {
        val run = newRun(mapOf(history to ok))
        lastWeek(run)
        onNodeWithTag(BurnedTags.row("2026-11-30")).performClick()
        waitForIdle()
        mainClock.autoAdvance = false
        onNodeWithTag(BurnedTags.PREV).performClick()
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()
        assertEquals(0, count(BurnedTags.open("2026-11-23")), "the Monday of the other week has no block, not even while one closes")
        mainClock.autoAdvance = true
        waitForIdle()
        assertEquals(0, count(BurnedTags.open("2026-11-23")))
    }

    // ---- design M4: the focus ring ----

    private fun ComposeUiTest.ring(tag: String): Boolean? = onNodeWithTag(tag).fetchSemanticsNode().config.getOrNull(BurnedFocusRing)

    @Test
    fun `keyboard focus on a week button and on a row draws the ring and no other control does`() = runDesktopComposeUiTest(393, 2800) {
        lastWeek()
        assertEquals(null, ring(BurnedTags.row("2026-11-30")), "nothing focused on the row")
        onNodeWithTag(BurnedTags.NEXT).requestFocus()
        waitForIdle()
        assertEquals(listOf(null, true, null), listOf(ring(BurnedTags.PREV), ring(BurnedTags.NEXT), ring(BurnedTags.row("2026-11-30"))))
        onNodeWithTag(BurnedTags.PREV).requestFocus()
        waitForIdle()
        assertEquals(listOf(true, null, null), listOf(ring(BurnedTags.PREV), ring(BurnedTags.NEXT), ring(BurnedTags.row("2026-11-30"))))
        onNodeWithTag(BurnedTags.row("2026-11-30")).requestFocus()
        waitForIdle()
        assertEquals(listOf(null, null, true), listOf(ring(BurnedTags.PREV), ring(BurnedTags.NEXT), ring(BurnedTags.row("2026-11-30"))))
    }

    private fun ComposeUiTest.sharedRing(tag: String): Boolean = onNodeWithTag(tag).fetchSemanticsNode().config.contains(dev.opencoach.mobile.ui.components.GcFocusRing)

    @Test
    fun `the shared ring of gcClickable stays off on the controls that draw their own`() = runDesktopComposeUiTest(393, 2800) {
        lastWeek()
        for (tag in listOf(BurnedTags.NEXT, BurnedTags.PREV, BurnedTags.row("2026-11-30"))) {
            onNodeWithTag(tag).requestFocus()
            waitForIdle()
            assertEquals(true, ring(tag), "the section's own ring shows on $tag")
            assertEquals(false, sharedRing(tag), "and the shared one does not, never two rings on $tag")
        }
    }

    @Test
    fun `the shared ring of gcClickable stays off on Probeer opnieuw`() = runDesktopComposeUiTest(393, 2800) {
        val run = newRun(mapOf(history to down))
        open(run, wait = BurnedTags.RETRY)
        onNodeWithTag(BurnedTags.RETRY).requestFocus()
        waitForIdle()
        assertEquals(true, ring(BurnedTags.RETRY))
        assertEquals(false, sharedRing(BurnedTags.RETRY), "never two rings")
    }

    @Test
    fun `focus by touch draws no ring`() = runDesktopComposeUiTest(393, 2800) {
        val run = newRun(mapOf(history to ok))
        run.touch = true
        lastWeek(run)
        onNodeWithTag(BurnedTags.NEXT).requestFocus()
        waitForIdle()
        onNodeWithTag(BurnedTags.NEXT).assertIsFocused()
        assertEquals(null, ring(BurnedTags.NEXT), "never after a tap")
        onNodeWithTag(BurnedTags.row("2026-11-30")).requestFocus()
        waitForIdle()
        assertEquals(null, ring(BurnedTags.row("2026-11-30")))
    }

    @Test
    fun `keyboard focus on Probeer opnieuw draws the ring and the heading draws none`() = runDesktopComposeUiTest(393, 2800) {
        val run = newRun(mapOf(history to down))
        open(run, wait = BurnedTags.RETRY)
        assertEquals(null, ring(BurnedTags.RETRY))
        onNodeWithTag(BurnedTags.RETRY).requestFocus()
        waitForIdle()
        assertEquals(true, ring(BurnedTags.RETRY))
        onNodeWithTag(BurnedTags.HEADING).requestFocus()
        waitForIdle()
        assertEquals(null, ring(BurnedTags.RETRY))
        assertEquals(null, onNodeWithTag(BurnedTags.HEADING).fetchSemanticsNode().config.getOrNull(BurnedFocusRing), "the heading is no control")
    }

    // ---- design decision 3: the busy verb ----

    @Test
    fun `the busy verb is disabled for speech keeps its focus and does nothing`() = runDesktopComposeUiTest(393, 2800) {
        val run = newRun(mapOf(history to down))
        open(run, wait = BurnedTags.RETRY)
        assertFalse(onNodeWithTag(BurnedTags.RETRY).fetchSemanticsNode().config.contains(SemanticsProperties.Disabled), "free: enabled")
        onNodeWithTag(BurnedTags.RETRY).requestFocus()
        val first = run.reads()
        run.routes[history] = "HANG"
        onNodeWithTag(BurnedTags.RETRY).performClick()
        waitFor { run.reads() == first + 1 }
        waitForIdle()
        assertTrue(onNodeWithTag(BurnedTags.RETRY).fetchSemanticsNode().config.contains(SemanticsProperties.Disabled), "busy: disabled")
        onNodeWithTag(BurnedTags.RETRY).assertIsFocused()
        onNodeWithTag(BurnedTags.RETRY).performClick()
        waitForIdle()
        assertEquals(first + 1, run.reads())
        onNodeWithTag(BurnedTags.RETRY).assertIsFocused()
    }

    // ---- design M1: one column width in every week ----

    private fun ComposeUiTest.toWeek(back: Int) = repeat(back) { onNodeWithTag(BurnedTags.PREV).performClick(); waitForIdle() }

    @Test
    fun `the bars column is as wide in every week and the word column is 96`() = runDesktopComposeUiTest(393, 2800) {
        open(newRun(mapOf(history to ok)))
        val running = bounds(BurnedTags.bars("2026-12-07")).let { it.left to it.right }
        assertEquals(96f, bounds(BurnedTags.word("2026-12-07")).width, 0.5f)
        toWeek(1)
        val last = bounds(BurnedTags.bars("2026-11-30")).let { it.left to it.right }
        assertEquals(96f, bounds(BurnedTags.word("2026-11-30")).width, 0.5f)
        toWeek(3)
        val nine = bounds(BurnedTags.bars("2026-11-09")).let { it.left to it.right }
        assertEquals(96f, bounds(BurnedTags.word("2026-11-09")).width, 0.5f, "also in a week of short words")
        assertEquals(running, last, "the running week has only one digit dates: its columns are still the widest date's")
        assertEquals(last, nine)
    }

    @Test
    fun `from a section width of 480 the word column is 144 and the bars column still does not move`() = runDesktopComposeUiTest(1180, 2800) {
        open(newRun(mapOf(history to ok)))
        val running = bounds(BurnedTags.bars("2026-12-07")).let { it.left to it.right }
        assertEquals(144f, bounds(BurnedTags.word("2026-12-07")).width, 0.5f)
        toWeek(4)
        assertEquals(running, bounds(BurnedTags.bars("2026-11-09")).let { it.left to it.right })
        assertEquals(144f, bounds(BurnedTags.word("2026-11-09")).width, 0.5f)
    }

    @Test
    fun `equal kcal is an equal bar length in two weeks`() = runDesktopComposeUiTest(393, 2800) {
        val answer = ApiJson.decodeFromString(TargetHistory.serializer(), ok)
        open(newRun(mapOf(history to ok)))
        toWeek(1)
        val room = bounds(BurnedTags.bars("2026-11-30")).width - 50f
        val perKcal = room / answer.days.maxOf { maxOf(it.intakeKcal ?: 0.0, it.burnedKcal ?: 0.0) }.toFloat()
        fun checkWeek(vararg dates: String) {
            for (date in dates) {
                val day = answer.days.first { it.date == date }
                day.burnedKcal?.let { assertEquals(it.toFloat() * perKcal, bounds(BurnedTags.bar(date, false)).width, 1f, "burned $date") }
                day.intakeKcal?.let { assertEquals(it.toFloat() * perKcal, bounds(BurnedTags.bar(date, true)).width, 1f, "eaten $date") }
            }
        }
        checkWeek("2026-11-30", "2026-12-01", "2026-12-02", "2026-12-03")
        toWeek(3)
        assertEquals(room, bounds(BurnedTags.bars("2026-11-09")).width - 50f, 0.5f, "the same room in the other week")
        checkWeek("2026-11-09", "2026-11-10", "2026-11-11", "2026-11-13")
    }

    @Test
    fun `a width change keeps the week and the open days and moves the word column`() = runDesktopComposeUiTest(700, 2800) {
        val run = newRun(mapOf(history to ok))
        run.width.value = 393.dp
        lastWeek(run)
        onNodeWithTag(BurnedTags.row("2026-11-30")).performClick()
        waitForIdle()
        assertEquals(96f, bounds(BurnedTags.word("2026-11-30")).width, 0.5f)
        run.width.value = 640.dp
        waitForIdle()
        assertEquals(144f, bounds(BurnedTags.word("2026-11-30")).width, 0.5f)
        assertEquals(weekLabelLast, text(BurnedTags.LABEL))
        assertEquals(1, count(BurnedTags.open("2026-11-30")))
        run.width.value = 393.dp
        waitForIdle()
        assertEquals(96f, bounds(BurnedTags.word("2026-11-30")).width, 0.5f)
        assertEquals(1, count(BurnedTags.open("2026-11-30")))
    }

    // ---- design M3: AX5 and the other large sizes group what belongs together ----

    private fun ComposeUiTest.lineHeightRatio(tag: String): Float? {
        val out = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
        return out.firstOrNull()?.layoutInput?.style?.let { it.lineHeight.value / it.fontSize.value }
    }

    private fun ComposeUiTest.fontWeightOf(tag: String): FontWeight? {
        val out = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
        return out.firstOrNull()?.layoutInput?.style?.fontWeight
    }

    private fun ComposeUiTest.openStackedLastWeek(a11y: PlatformA11y) {
        open(newRun(mapOf(history to ok)), a11y)
        onNodeWithTag(BurnedTags.PREV).performClick()
        waitForIdle()
        onNodeWithTag(BurnedTags.row("2026-11-30")).performClick()
        waitForIdle()
    }

    @Test
    fun `at AX5 a part is closer in itself than to the next part`() = runDesktopComposeUiTest(393, 12000) {
        openStackedLastWeek(PlatformA11y.Ax5)
        val d = density.density
        val eaten = bounds(BurnedTags.part("2026-11-30", true))
        val burned = bounds(BurnedTags.part("2026-11-30", false))
        assertEquals(16f * d, burned.top - eaten.bottom, 0.5f, "16 between the eaten and the burned part")
        assertEquals(1.15f, lineHeightRatio(BurnedTags.part("2026-11-30", true)) ?: 0f, 0.01f, "inside a part 1.15 times the size")
        val row = bounds(BurnedTags.row("2026-11-30"))
        val first = bounds(BurnedTags.first("2026-11-30"))
        assertEquals(12f * d, first.top - row.bottom, 0.5f, "12 above the first line of an open day")
        val label0 = bounds(BurnedTags.pair("2026-11-30", 0, true))
        val number0 = bounds(BurnedTags.pair("2026-11-30", 0, false))
        val label1 = bounds(BurnedTags.pair("2026-11-30", 1, true))
        assertEquals(label0.bottom, number0.top, 0.5f, "label and number: gap 0")
        assertEquals(16f * d, label1.top - number0.bottom, 0.5f, "16 between the pairs")
        assertEquals(1.15f, lineHeightRatio(BurnedTags.pair("2026-11-30", 0, true)) ?: 0f, 0.01f)
        assertEquals(1.15f, lineHeightRatio(BurnedTags.pair("2026-11-30", 0, false)) ?: 0f, 0.01f)
    }

    private fun ComposeUiTest.layout(tag: String): androidx.compose.ui.text.TextLayoutResult {
        val out = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
        return out.first()
    }

    /** A text that wraps: its baseline-to-baseline distance inside, and the baseline distance from its last line to the first line of [next]. */
    private fun ComposeUiTest.pitchAndNext(tag: String, next: String?): Pair<Float, Float?> {
        val l = layout(tag)
        assertTrue(l.lineCount >= 2, "$tag wraps in two lines or more at this size: ${l.lineCount}")
        val inside = l.getLineBaseline(1) - l.getLineBaseline(0)
        val toNext = next?.let { (bounds(it).top + layout(it).getLineBaseline(0)) - (bounds(tag).top + l.getLineBaseline(l.lineCount - 1)) }
        return inside to toNext
    }

    @Test
    fun `at AX5 the word of a day the first line and the no parts line have the tight line height too`() = runDesktopComposeUiTest(393, 14000) {
        openStackedLastWeek(PlatformA11y.Ax5)
        onNodeWithTag(BurnedTags.row("2026-12-02")).performClick()
        waitForIdle()
        val d = "2026-12-02"
        for (tag in listOf(BurnedTags.word(d), BurnedTags.first(d))) {
            assertEquals(1.15f, lineHeightRatio(tag) ?: 0f, 0.01f, "$tag is 1.15 times the size")
        }
        val (wordInside, wordToNext) = pitchAndNext(BurnedTags.word(d), BurnedTags.part(d, true))
        assertTrue(wordInside < (wordToNext ?: 0f) - 1f, "inside the word $wordInside, to the eaten part $wordToNext")
        val (firstInside, firstToNext) = pitchAndNext(BurnedTags.first(d), BurnedTags.pair(d, 0, true))
        assertTrue(firstInside < (firstToNext ?: 0f) - 1f, "inside the first line $firstInside, to the next pair $firstToNext")
        toWeek(2)
        onNodeWithTag(BurnedTags.row("2026-11-19")).performClick()
        waitForIdle()
        assertEquals(1.15f, lineHeightRatio(BurnedTags.noParts("2026-11-19")) ?: 0f, 0.01f, "the no parts line is 1.15 times the size")
        val (noPartsInside, _) = pitchAndNext(BurnedTags.noParts("2026-11-19"), null)
        assertTrue(noPartsInside < layout(BurnedTags.noParts("2026-11-19")).size.height.toFloat(), "the lines of the no parts line stand close: $noPartsInside")
    }

    @Test
    fun `at the default size and at AX3 the word of a day and the first line keep the style's own line height`() = runDesktopComposeUiTest(393, 12000) {
        openStackedLastWeek(PlatformA11y.Ax3)
        assertTrue((lineHeightRatio(BurnedTags.word("2026-11-30")) ?: 0f) > 1.3f, "the word at AX3")
        assertTrue((lineHeightRatio(BurnedTags.first("2026-11-30")) ?: 0f) > 1.3f, "the first line at AX3")
    }

    @Test
    fun `at AX5 the pager stands 8 under the heading and 8 above the lead`() = runDesktopComposeUiTest(393, 12000) {
        open(newRun(mapOf(history to ok)), PlatformA11y.Ax5)
        val d = density.density
        assertEquals(8f * d, bounds(BurnedTags.LABEL).top - bounds(BurnedTags.HEADING).bottom, 0.5f, "8 between the heading and the week label")
        onNodeWithTag(BurnedTags.PREV).performClick()
        waitForIdle()
        assertEquals(16f * d, bounds(BurnedTags.MEAN).top - bounds(BurnedTags.LABEL).bottom, 0.5f, "8 of the pager and 8 of the lead")
    }

    // ---- N3: the word column at the largest normal text size ----

    @Test
    fun `at the largest normal text size no row word breaks inside a word and the column is wider than 96`() = runDesktopComposeUiTest(393, 4000) {
        val run = newRun(mapOf(history to ok))
        run.a11y = XxxLarge
        lastWeek(run)
        val d = density.density
        val wordW = bounds(BurnedTags.word("2026-12-02")).width
        assertTrue(wordW > 96f * d + 1f, "the column grew with the text: $wordW")
        // every row word of the week: no line is wider than the column, so no word broke inside itself
        for (day in listOf("2026-11-30", "2026-12-01", "2026-12-02", "2026-12-03", "2026-12-04", "2026-12-05", "2026-12-06")) {
            val l = layout(BurnedTags.word(day))
            for (i in 0 until l.lineCount) assertTrue(l.getLineRight(i) - l.getLineLeft(i) <= wordW + 0.5f, "$day line $i fits")
            val text = l.layoutInput.text.text
            val lines = (0 until l.lineCount).map { text.substring(l.getLineStart(it), l.getLineEnd(it)).trim() }
            val words = text.split(' ').filter { it.isNotEmpty() }
            assertTrue(words.all { w -> lines.any { w in it } }, "$day: every word is whole on a line: $lines")
        }
        assertEquals("niets opgeschreven", layout(BurnedTags.word("2026-12-05")).layoutInput.text.text, "the widest word of the language is on screen")
        // the column does not come from the week on screen: the other weeks have the same width
        toWeek(1)
        assertEquals(wordW, bounds(BurnedTags.word("2026-11-23")).width, 0.5f, "the same column in another week")
    }

    // #303: it wrapped as "Vorige week · 30 nov – 6 / dec", right under the section's heading.
    @Test
    fun `at the largest normal text size the week label has its dates on a line of their own, clear of the heading`() = runDesktopComposeUiTest(393, 4000) {
        val run = newRun(mapOf(history to ok))
        run.a11y = XxxLarge
        lastWeek(run)
        assertEquals("Vorige week\n30 nov – 6 dec", text(BurnedTags.LABEL))
        assertEquals(2, layout(BurnedTags.LABEL).lineCount)
        assertTrue(bounds(BurnedTags.LABEL).top - bounds(BurnedTags.HEADING).bottom >= 6f * density.density - 0.5f, "air between the heading and the label")
    }

    @Test
    fun `at the default size the word column is still 96`() = runDesktopComposeUiTest(393, 2800) {
        lastWeek()
        assertEquals(96f, bounds(BurnedTags.word("2026-12-05")).width, 0.5f)
    }

    @Test
    fun `at the largest normal text size the two numbers of a bar pair do not touch`() = runDesktopComposeUiTest(393, 4000) {
        val run = newRun(mapOf(history to ok))
        run.a11y = XxxLarge
        lastWeek(run)
        val d = "2026-11-30"
        val eaten = bounds(BurnedTags.number(d, true))
        val burned = bounds(BurnedTags.number(d, false))
        val natural = layout(BurnedTags.number(d, true)).multiParagraph.height
        assertTrue(eaten.height >= natural - 0.5f, "the line grows with its number: ${eaten.height} against $natural")
        assertTrue(burned.top >= eaten.bottom - 0.5f, "the burned number starts under the eaten one: $eaten $burned")
    }

    @Test
    fun `at AX3 the parts of a row stand 4 apart and an open day 8 under its row with 12 between the pairs`() = runDesktopComposeUiTest(393, 12000) {
        openStackedLastWeek(PlatformA11y.Ax3)
        val d = density.density
        val eaten = bounds(BurnedTags.part("2026-11-30", true))
        val burned = bounds(BurnedTags.part("2026-11-30", false))
        assertEquals(4f * d, burned.top - eaten.bottom, 0.5f, "4 between wrapped parts")
        val row = bounds(BurnedTags.row("2026-11-30"))
        assertEquals(8f * d, bounds(BurnedTags.first("2026-11-30")).top - row.bottom, 0.5f)
        assertEquals(12f * d, bounds(BurnedTags.pair("2026-11-30", 1, true)).top - bounds(BurnedTags.pair("2026-11-30", 0, false)).bottom, 0.5f)
        assertEquals(bounds(BurnedTags.pair("2026-11-30", 0, true)).bottom, bounds(BurnedTags.pair("2026-11-30", 0, false)).top, 0.5f)
        assertTrue((lineHeightRatio(BurnedTags.part("2026-11-30", true)) ?: 0f) > 1.3f, "the style's own line height")
    }

    // ---- design S4 and S5: space ----

    @Test
    fun `the key stands 12 under the mean and the first line 12 under the key and an open day lines 8 apart`() = runDesktopComposeUiTest(393, 2800) {
        lastWeek()
        onNodeWithTag(BurnedTags.row("2026-11-30")).performClick()
        waitForIdle()
        val d = density.density
        assertEquals(12f * d, bounds(BurnedTags.KEY).top - bounds(BurnedTags.MEAN).bottom, 0.5f)
        assertEquals(12f * d, bounds(BurnedTags.row("2026-11-30")).top - bounds(BurnedTags.KEY).bottom - 1f * d, 0.5f, "12 to the first hairline of 1")
        val first = bounds(BurnedTags.first("2026-11-30"))
        val resting = bounds(BurnedTags.pair("2026-11-30", 0, true))
        assertEquals(8f * d, resting.top - first.bottom, 0.5f, "a gap of 8 between the lines of an open day")
    }

    // ---- code review 10: older server, mode not known and CONNECTED ----

    @Test
    fun `an answer without the new fields shows the chart when the mode is not known yet`() = runDesktopComposeUiTest(393, 2800) {
        open(newRun(mapOf(history to read("food-history"), "/api/functions" to "HANG")), wait = null)
        assertChartNotSection()
    }

    @Test
    fun `an answer without the new fields shows the chart when the mode is connected`() = runDesktopComposeUiTest(393, 2800) {
        open(newRun(mapOf(history to read("food-history"), "/api/functions" to connected)), wait = null)
        assertChartNotSection()
    }

    // ---- "Ik heb alles ingevuld" (design 8, ADR 0022 F38) ----

    private val d07 = "2026-12-07"
    private val d08 = "2026-12-08"
    private val put07 = "PUT /api/food/days/$d07"
    private val put07path = "/api/food/days/$d07"
    private fun said() = read("food-history-said")

    /** The answer after 12-07 was confirmed: the day complete with the server's difference, and the week's count one higher. */
    private fun confirmed07() = variant(said()) { h ->
        h.copy(
            days = h.days.map { if (it.date == d07) it.copy(complete = true, logStatus = dev.opencoach.mobile.api.LogStatus.CONFIRMED, balanceKcal = -2785.0) else it },
            weeks = h.weeks.map { if (it.from == "2026-12-07") it.copy(countedDays = 2) else it },
        )
    }

    private fun ComposeUiTest.btn(date: String) = BurnedTags.logButton(date)
    private fun ComposeUiTest.isDisabled(tag: String) = onNodeWithTag(tag).fetchSemanticsNode().config.contains(SemanticsProperties.Disabled)
    private fun ComposeUiTest.openDay(date: String) { onNodeWithTag(BurnedTags.row(date)).performClick(); waitForIdle() }
    private fun ComposeUiTest.saidRun(extra: Map<String, String> = emptyMap()) = newRun(mapOf(history to said(), put07 to "204 ") + extra)

    @Test
    fun `a low day with a burned value shows its figures then the reason then the button`() = runDesktopComposeUiTest(393, 2800) {
        open(saidRun())
        openDay(d07)
        assertEquals("Je schreef 1.300${NB}kcal op. Dat lijkt weinig voor een hele dag, dus deze dag telt niet mee.", text(BurnedTags.logLine(d07, 0)))
        assertEquals(nl["burned.log.confirm"], text(btn(d07)))
        val x = density.density
        val active = bounds(BurnedTags.pair(d07, 1, false))
        val log = bounds(BurnedTags.log(d07))
        val button = bounds(btn(d07))
        assertEquals(16f * x, log.top - active.bottom, 1f, "16 under the lines above: 8 of the block and 8 more")
        assertEquals(4f * x, button.top - log.bottom, 1f, "4 between the reason and the button")
        assertTrue(button.top >= log.bottom - 0.5f, "the button is last")
        assertTrue(button.height >= 44f * x, "44 high")
        assertEquals(bounds(BurnedTags.bars(d07)).left, button.left, 1f, "its left edge is the text's")
        assertTrue(bounds(BurnedTags.row(d08)).top >= button.bottom - 0.5f, "the next row stands under the block")
        assertEquals(1, count(btn(d07)))
    }

    @Test
    fun `a low day without a burned value opens and holds only the reason and the button`() = runDesktopComposeUiTest(393, 2800) {
        open(saidRun())
        onNodeWithTag(BurnedTags.PREV).performClick()
        waitForIdle()
        val d = "2026-12-04"
        assertTrue(clickable(BurnedTags.row(d)), "a button now")
        assertEquals(Lang.NL.redesign["disclosure.collapsed"], stateOf(BurnedTags.row(d)))
        openDay(d)
        assertEquals(Lang.NL.redesign["disclosure.expanded"], stateOf(BurnedTags.row(d)))
        assertEquals(0, count(BurnedTags.noParts(d)))
        assertEquals(0, count(BurnedTags.pair(d, 0, true)))
        assertEquals(0, count(BurnedTags.first(d)))
        assertEquals(1, count(btn(d)))
        assertTrue(text(BurnedTags.logLine(d, 0)).startsWith("Je schreef 1.100${NB}kcal op."))
        assertEquals(bounds(BurnedTags.row(d)).bottom, bounds(BurnedTags.log(d)).top, 1f, "the block starts under its row")
    }

    @Test
    fun `today has no reason and no button and a confirmed day offers to take it back`() = runDesktopComposeUiTest(393, 2800) {
        open(saidRun())
        openDay("2026-12-09")
        assertEquals(0, count(BurnedTags.log("2026-12-09")))
        assertEquals(0, count(btn("2026-12-09")))
        openDay(d08)
        assertEquals(nl["burned.log.confirmed"], text(BurnedTags.logLine(d08, 0)))
        assertEquals(nl["burned.log.missing"], text(btn(d08)))
    }

    @Test
    fun `an answer without logStatus gives the section of before this change`() = runDesktopComposeUiTest(393, 2800) {
        val old = variant(said()) { h -> h.copy(days = h.days.map { it.copy(logStatus = null) }) }
        open(newRun(mapOf(history to old)))
        openDay(d07)
        assertEquals(1, count(BurnedTags.open(d07)))
        assertEquals(0, count(BurnedTags.log(d07)))
        assertEquals(0, count(btn(d07)))
        onNodeWithTag(BurnedTags.PREV).performClick()
        waitForIdle()
        // F40.3: a day "niet volledig" still opens, for its door to Eten; no log line comes with it.
        openDay("2026-12-04")
        assertEquals(1, count(BurnedTags.toFood("2026-12-04")))
        assertEquals(0, count(BurnedTags.log("2026-12-04")))
    }

    /** Confirming 12-07: busy (same words, same place) while it saves and while it reads, then the server's numbers with focus still on the button. */
    private fun ComposeUiTest.confirmFlow(a11y: PlatformA11y?) {
        val gates = mutableMapOf<String, CompletableDeferred<Unit>>()
        val run = saidRun()
        open(run, a11y, gates = gates)
        if (a11y != null) onNodeWithTag(BurnedTags.row(d07)).performClick() else openDay(d07)
        waitForIdle()
        onNodeWithTag(btn(d07)).requestFocus()
        val top = bounds(btn(d07)).top
        val putGate = CompletableDeferred<Unit>()
        gates[put07path] = putGate
        onNodeWithTag(btn(d07)).performClick()
        waitForIdle()
        assertTrue(isDisabled(btn(d07)), "SAVING: busy")
        assertEquals(top, bounds(btn(d07)).top, 0.5f)
        assertEquals(nl["burned.log.confirm"], text(btn(d07)), "the same words")
        onNodeWithTag(btn(d07)).performClick()
        waitForIdle()
        run.routes[history] = confirmed07()
        val readGate = CompletableDeferred<Unit>()
        gates[history] = readGate
        putGate.complete(Unit)
        waitFor { run.writes.size == 1 }
        waitForIdle()
        assertTrue(isDisabled(btn(d07)), "READING: busy")
        assertEquals(top, bounds(btn(d07)).top, 0.5f, "READING: the same place")
        readGate.complete(Unit)
        waitFor { text(btn(d07)) == nl["burned.log.missing"] }
        waitForIdle()
        assertEquals(listOf("PUT $put07path {\"complete\":true}"), run.writes, "one PUT, one key")
        assertFalse(isDisabled(btn(d07)))
        assertEquals(1, count(btn(d07)))
        onNodeWithTag(btn(d07)).assertIsFocused()
        assertTrue(spoken(BurnedTags.row(d07)).contains("minder gegeten dan verbrand"), "the server's difference is on the row")
        assertTrue(text(BurnedTags.MEAN).contains("2${NB}van${NB}de${NB}4"), "the week's count follows the answer")
    }

    @Test
    fun `confirming a day keeps the button busy in one place and ends with the server numbers and focus on the button`() = runDesktopComposeUiTest(393, 2800) { confirmFlow(null) }

    @Test
    fun `confirming a day at AX5 keeps the button in one place too`() = runDesktopComposeUiTest(393, 12000) { confirmFlow(PlatformA11y.Ax5) }

    private fun ComposeUiTest.failedSave(failure: String) {
        val run = saidRun(mapOf(put07 to failure))
        open(run)
        openDay(d07)
        onNodeWithTag(btn(d07)).requestFocus()
        onNodeWithTag(btn(d07)).performClick()
        waitFor { count(BurnedTags.logLine(d07, 1)) == 1 }
        waitForIdle()
        assertEquals(nl["burned.log.saveFailed"], text(BurnedTags.logLine(d07, 1)))
        assertTrue(text(BurnedTags.logLine(d07, 0)).startsWith("Je schreef"), "the reason stays")
        assertEquals(8f * density.density, bounds(BurnedTags.logLine(d07, 1)).top - bounds(BurnedTags.logLine(d07, 0)).bottom, 1f, "a line of its own, the block's 8 under the reason")
        assertEquals(FontWeight(560), fontWeightOf(BurnedTags.logLine(d07, 1)), "the failure is 560")
        assertTrue(fontWeightOf(BurnedTags.logLine(d07, 0)) != FontWeight(560), "the reason keeps its own weight")
        assertEquals(1, count(BurnedTags.log(d07)), "both in the one live region")
        assertEquals(nl["food.saveRetry"], text(btn(d07)))
        assertEquals(1, run.reads(), "nothing was read again")
        assertEquals(1, count(btn(d07)))
        onNodeWithTag(btn(d07)).assertIsFocused()
        run.routes[put07] = "204 "
        run.routes[history] = confirmed07()
        onNodeWithTag(btn(d07)).performClick()
        waitFor { text(btn(d07)) == nl["burned.log.missing"] }
        assertEquals(2, run.writes.size)
        assertEquals(run.writes[0], run.writes[1], "the same PUT")
    }

    @Test
    fun `a save that fails on the network says so and Opnieuw sends the same PUT`() = runDesktopComposeUiTest(393, 2800) { failedSave("NETWORK") }

    @Test
    fun `a save that is refused with 400 says so and Opnieuw sends the same PUT`() = runDesktopComposeUiTest(393, 2800) { failedSave("400 {\"code\":\"INVALID_PARAMETER\"}") }

    @Test
    fun `a save that fails with 502 says so and Opnieuw sends the same PUT`() = runDesktopComposeUiTest(393, 2800) { failedSave("502 {\"code\":\"BAD_GATEWAY\"}") }

    @Test
    fun `a 204 with a failed read never says Niet opgeslagen and Opnieuw reads without a PUT`() = runDesktopComposeUiTest(393, 2800) {
        val run = saidRun()
        open(run)
        openDay(d07)
        run.routes[history] = down
        onNodeWithTag(btn(d07)).performClick()
        waitFor { count(BurnedTags.logLine(d07, 0)) == 1 && text(BurnedTags.logLine(d07, 0)) == nl["burned.log.readFailed"] }
        assertEquals(0, count(BurnedTags.logLine(d07, 1)))
        assertFalse(hasText(nl["burned.log.saveFailed"]))
        assertEquals(nl["food.saveRetry"], text(btn(d07)))
        run.routes[history] = confirmed07()
        onNodeWithTag(btn(d07)).performClick()
        waitFor { text(btn(d07)) == nl["burned.log.missing"] }
        assertEquals(1, run.writes.size, "no second PUT")
    }

    @Test
    fun `a failed read ends when a pull lands`() = runDesktopComposeUiTest(393, 2800) {
        val run = saidRun()
        open(run)
        openDay(d07)
        run.routes[history] = down
        onNodeWithTag(btn(d07)).performClick()
        waitFor { count(BurnedTags.logLine(d07, 0)) == 1 && text(BurnedTags.logLine(d07, 0)) == nl["burned.log.readFailed"] }
        run.routes[history] = confirmed07()
        runOnUiThread { run.host.stores.food.history.reload(keepOnError = true) }
        waitFor { text(btn(d07)) == nl["burned.log.missing"] }
        assertEquals(nl["burned.log.confirmed"], text(BurnedTags.logLine(d07, 0)))
    }

    @Test
    fun `while one day saves the button of a second open day is busy and does nothing`() = runDesktopComposeUiTest(393, 2800) {
        val gates = mutableMapOf<String, CompletableDeferred<Unit>>()
        val run = saidRun()
        open(run, gates = gates)
        openDay(d07)
        openDay(d08)
        val gate = CompletableDeferred<Unit>()
        gates[put07path] = gate
        onNodeWithTag(btn(d07)).performClick()
        waitForIdle()
        assertTrue(isDisabled(btn(d08)), "that button is busy too")
        onNodeWithTag(btn(d08)).performClick()
        waitForIdle()
        assertEquals(0, run.writes.size, "nothing was sent for the other day (the first PUT waits at the gate)")
        gate.complete(Unit)
        waitFor { run.writes.size == 1 }
        assertEquals(1, run.writes.size)
    }

    @Test
    fun `closing the day and changing the week while it saves goes on and shows the phase when opened again`() = runDesktopComposeUiTest(393, 2800) {
        val gates = mutableMapOf<String, CompletableDeferred<Unit>>()
        val run = saidRun()
        open(run, gates = gates)
        openDay(d07)
        val gate = CompletableDeferred<Unit>()
        gates[put07path] = gate
        onNodeWithTag(btn(d07)).performClick()
        waitForIdle()
        openDay(d07)
        assertEquals(0, count(btn(d07)), "closed")
        openDay(d07)
        assertTrue(isDisabled(btn(d07)), "opened again: still saving")
        onNodeWithTag(BurnedTags.PREV).performClick()
        waitForIdle()
        onNodeWithTag(BurnedTags.NEXT).performClick()
        waitForIdle()
        openDay(d07)
        assertTrue(isDisabled(btn(d07)), "after the week changed: still saving")
        gate.complete(Unit)
        waitFor { run.writes.size == 1 }
    }

    @Test
    fun `leaving the page while it saves shows nothing of it on the next visit`() = runDesktopComposeUiTest(393, 2800) {
        val gates = mutableMapOf<String, CompletableDeferred<Unit>>()
        val run = saidRun()
        open(run, gates = gates)
        openDay(d07)
        val gate = CompletableDeferred<Unit>()
        gates[put07path] = gate
        onNodeWithTag(btn(d07)).performClick()
        waitForIdle()
        run.show.value = false
        waitForIdle()
        run.routes[history] = confirmed07()
        gate.complete(Unit)
        waitFor { run.writes.size == 1 }
        run.show.value = true
        waitFor { count(BurnedTags.LABEL) == 1 }
        openDay(d07)
        waitFor { count(btn(d07)) == 1 && text(btn(d07)) == nl["burned.log.missing"] }
        assertFalse(isDisabled(btn(d07)))
    }

    @Test
    fun `the mode becomes no Garmin while saving and when it comes back the button works`() = runDesktopComposeUiTest(393, 2800) {
        val gates = mutableMapOf<String, CompletableDeferred<Unit>>()
        val run = saidRun(mapOf("/api/functions" to connected))
        open(run, gates = gates)
        openDay(d07)
        val gate = CompletableDeferred<Unit>()
        gates[put07path] = gate
        onNodeWithTag(btn(d07)).performClick()
        waitForIdle()
        run.routes["/api/functions"] = none
        runOnUiThread { run.host.stores.functions.view.reload() }
        waitFor { count(BurnedTags.LIST) == 0 }
        run.routes["/api/functions"] = connected
        gate.complete(Unit)
        waitFor { run.writes.size == 1 }
        runOnUiThread { run.host.stores.functions.view.reload() }
        waitFor { count(BurnedTags.LABEL) == 1 }
        openDay(d07)
        waitFor { count(btn(d07)) == 1 }
        assertFalse(isDisabled(btn(d07)), "IDLE: the button works")
    }

    @Test
    fun `focus on a button whose line a re-read took goes to its row and without a row to the heading`() = runDesktopComposeUiTest(393, 2800) {
        val run = saidRun()
        open(run)
        openDay(d07)
        onNodeWithTag(btn(d07)).requestFocus()
        run.routes[history] = variant(said()) { h -> h.copy(days = h.days.map { if (it.date == d07) it.copy(logStatus = dev.opencoach.mobile.api.LogStatus.ENOUGH, complete = true) else it }) }
        runOnUiThread { run.host.stores.food.history.reload(keepOnError = true) }
        waitFor { count(btn(d07)) == 0 }
        waitForIdle()
        onNodeWithTag(BurnedTags.row(d07)).assertIsFocused()
        // A day without a burned value has no row to go to: its block closes and focus goes to the heading.
        onNodeWithTag(BurnedTags.PREV).performClick()
        waitForIdle()
        openDay("2026-12-04")
        onNodeWithTag(btn("2026-12-04")).requestFocus()
        run.routes[history] = variant(said()) { h -> h.copy(days = h.days.map { if (it.date == "2026-12-04") it.copy(logStatus = dev.opencoach.mobile.api.LogStatus.ENOUGH, complete = true) else it }) }
        runOnUiThread { run.host.stores.food.history.reload(keepOnError = true) }
        waitFor { count(btn("2026-12-04")) == 0 }
        waitForIdle()
        onNodeWithTag(BurnedTags.HEADING).assertIsFocused()
    }

    @Test
    fun `the focus ring of the button shows for keyboard focus only`() = runDesktopComposeUiTest(393, 2800) {
        val run = saidRun()
        open(run)
        openDay(d07)
        onNodeWithTag(btn(d07)).requestFocus()
        waitForIdle()
        assertEquals(true, onNodeWithTag(btn(d07)).fetchSemanticsNode().config.getOrNull(BurnedFocusRing))
    }

    @Test
    fun `the shared ring of gcClickable stays off on the log button too and the own ring shows`() = runDesktopComposeUiTest(393, 2800) {
        val run = saidRun()
        open(run)
        openDay(d07)
        onNodeWithTag(btn(d07)).requestFocus()
        waitForIdle()
        assertEquals(true, ring(btn(d07)), "the own ring")
        assertEquals(false, sharedRing(btn(d07)), "never two rings")
    }

    /** #218: the ring lies 2 to 4 pt outside the button, and at large text the button starts at the block's left edge: nothing may cut it off there. */
    @Test
    fun `at AX5 the left side of the button's ring is drawn`() = runDesktopComposeUiTest(393, 12000) {
        open(saidRun(), PlatformA11y.Ax5)
        openDay(d07)
        val button = bounds(btn(d07))
        val x = density.density
        fun leftOf() = onRoot().captureToImage().toPixelMap().let { p -> p[(button.left - 3f * x).toInt(), button.center.y.toInt()] }
        val without = leftOf()
        onNodeWithTag(btn(d07)).requestFocus()
        waitForIdle()
        assertTrue(leftOf() != without, "the ring's left side")
    }

    @Test
    fun `at AX5 the reason and the button stand under each other and nothing is cut`() = runDesktopComposeUiTest(393, 12000) {
        val run = saidRun(mapOf(put07 to "500 {\"code\":\"INTERNAL\"}"))
        open(run, PlatformA11y.Ax5)
        onNodeWithTag(BurnedTags.row(d07)).performClick()
        waitForIdle()
        onNodeWithTag(btn(d07)).performClick()
        waitFor { count(BurnedTags.logLine(d07, 1)) == 1 }
        waitForIdle()
        val log = bounds(BurnedTags.log(d07))
        val button = bounds(btn(d07))
        assertTrue(button.top >= log.bottom - 0.5f)
        assertEquals(log.left, button.left, 1f)
        assertTrue(button.height >= 44f * density.density)
        assertTrue(button.right <= bounds(BurnedTags.LIST).right + 0.5f)
        assertTrue(bounds(BurnedTags.logLine(d07, 1)).top >= bounds(BurnedTags.logLine(d07, 0)).bottom - 0.5f)
        assertEquals(16f * density.density, bounds(BurnedTags.logLine(d07, 1)).top - bounds(BurnedTags.logLine(d07, 0)).bottom, 1f, "AX5: 16 between the reason and the failure")
    }

    // #215: "Opgeslagen," fits a phone of 320 by about 3 pt at AX5.
    @Test
    fun `at AX5 on 320 no word of an open day breaks inside itself`() = runDesktopComposeUiTest(320, 14000) {
        val run = saidRun()
        open(run, PlatformA11y.Ax5)
        onNodeWithTag(BurnedTags.row(d07)).performClick()
        waitForIdle()
        run.routes[history] = down
        onNodeWithTag(btn(d07)).performClick()
        waitFor { count(BurnedTags.logLine(d07, 0)) == 1 && text(BurnedTags.logLine(d07, 0)) == nl["burned.log.readFailed"] }
        waitForIdle()
        val drawn = onAllNodes(
            SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult) and hasAnyAncestor(hasTestTag(BurnedTags.open(d07))), useUnmergedTree = true,
        ).fetchSemanticsNodes().map { n ->
            val out = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            n.config[SemanticsActions.GetTextLayoutResult].action?.invoke(out)
            val l = out.first()
            (0 until l.lineCount).map { l.layoutInput.text.text.substring(l.getLineStart(it), l.getLineEnd(it)) }
        }
        assertTrue(drawn.any { l -> l.any { "Opgeslagen," in it } }, "the sentence of the day is among them: $drawn")
        for (lines in drawn) lines.zipWithNext().forEach { (a, b) ->
            assertTrue(!(a.last().isLetterOrDigit() && b.first().isLetterOrDigit()), "breaks inside a word: $lines")
        }
    }

    // ---- fix round: leaving the page and the mode, speech, a re-read that takes the line ----

    /**
     * [failure] = "SAVE" (the PUT fails), "READ" (the read after the 204 fails) or null (the PUT is held at a gate); then the page is left (or the mode
     * becomes "no Garmin") and comes back: no failure line, the normal button that works, and a held PUT does not keep it busy.
     */
    private fun ComposeUiTest.leaveAndBack(failure: String?, noGarmin: Boolean) {
        val gates = mutableMapOf<String, CompletableDeferred<Unit>>()
        val extra = buildMap {
            if (noGarmin) put("/api/functions", connected)
            if (failure == "SAVE") put(put07, "500 {\"code\":\"INTERNAL\"}")
        }
        val run = saidRun(extra)
        open(run, gates = gates)
        openDay(d07)
        val gate = CompletableDeferred<Unit>()
        if (failure == null) gates[put07path] = gate
        if (failure == "READ") run.routes[history] = down
        onNodeWithTag(btn(d07)).performClick()
        when (failure) {
            "SAVE" -> waitFor { count(BurnedTags.logLine(d07, 1)) == 1 }
            "READ" -> waitFor { count(BurnedTags.logLine(d07, 0)) == 1 && text(BurnedTags.logLine(d07, 0)) == nl["burned.log.readFailed"] }
            else -> { waitForIdle(); assertTrue(isDisabled(btn(d07)), "held: busy") }
        }
        run.routes[history] = said()
        if (noGarmin) {
            run.routes["/api/functions"] = none
            runOnUiThread { run.host.stores.functions.view.reload() }
            waitFor { count(BurnedTags.LIST) == 0 }
            run.routes["/api/functions"] = connected
            runOnUiThread { run.host.stores.functions.view.reload() }
        } else {
            run.show.value = false
            waitForIdle()
            run.show.value = true
        }
        waitFor { count(BurnedTags.LABEL) == 1 }
        openDay(d07)
        waitFor { count(btn(d07)) == 1 }
        assertEquals(0, count(BurnedTags.logLine(d07, 1)), "no failure line")
        assertTrue(text(BurnedTags.logLine(d07, 0)).startsWith("Je schreef"), "the reason, not the read failure")
        assertEquals(nl["burned.log.confirm"], text(btn(d07)), "the normal button")
        assertFalse(isDisabled(btn(d07)), "not busy")
        if (failure == null) {
            onNodeWithTag(btn(d07)).performClick()
            gate.complete(Unit)
            waitFor { run.writes.size == 2 }
        }
    }

    @Test
    fun `after a failed save leaving the page and coming back shows the normal button`() = runDesktopComposeUiTest(393, 2800) { leaveAndBack("SAVE", noGarmin = false) }

    @Test
    fun `after a failed read leaving the page and coming back shows the normal button`() = runDesktopComposeUiTest(393, 2800) { leaveAndBack("READ", noGarmin = false) }

    @Test
    fun `while the PUT is held leaving the page and coming back shows a button that works`() = runDesktopComposeUiTest(393, 2800) { leaveAndBack(null, noGarmin = false) }

    @Test
    fun `after a failed save no Garmin and back shows the normal button`() = runDesktopComposeUiTest(393, 2800) { leaveAndBack("SAVE", noGarmin = true) }

    @Test
    fun `after a failed read no Garmin and back shows the normal button`() = runDesktopComposeUiTest(393, 2800) { leaveAndBack("READ", noGarmin = true) }

    @Test
    fun `while the PUT is held no Garmin and back shows a button that works`() = runDesktopComposeUiTest(393, 2800) { leaveAndBack(null, noGarmin = true) }

    @Test
    fun `the reason is a polite live region and the button is a node of its own with its words and a click`() = runDesktopComposeUiTest(393, 2800) {
        open(saidRun())
        openDay(d07)
        val log = onNodeWithTag(BurnedTags.log(d07)).fetchSemanticsNode()
        assertEquals(LiveRegionMode.Polite, log.config.getOrNull(SemanticsProperties.LiveRegion), "polite")
        val spokenLog = log.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }.orEmpty()
        assertTrue(spokenLog.startsWith("Je schreef"), "the live region holds the reason: $spokenLog")
        assertFalse(spokenLog.contains(nl["burned.log.confirm"]), "and not the button")
        val button = onNodeWithTag(btn(d07)).fetchSemanticsNode()
        assertTrue(button.config.contains(SemanticsActions.OnClick), "a click action")
        assertEquals(nl["burned.log.confirm"], button.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }, "its words")
        assertTrue(button.config.getOrNull(SemanticsProperties.LiveRegion) == null, "not live")
        val block = onNodeWithTag(BurnedTags.open(d07)).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }.orEmpty()
        assertFalse(block.contains("Je schreef"), "the figures' node does not hold the reason: $block")
        assertFalse(block.contains(nl["burned.log.confirm"]), "nor the button")
    }

    @Test
    fun `a re-read that takes the line of an open day without a burned value closes it and it stays closed when the line comes back`() = runDesktopComposeUiTest(393, 2800) {
        val run = saidRun()
        open(run)
        onNodeWithTag(BurnedTags.PREV).performClick()
        waitForIdle()
        val d = "2026-12-04"
        openDay(d)
        assertEquals(1, count(btn(d)))
        run.routes[history] = variant(said()) { h -> h.copy(days = h.days.map { if (it.date == d) it.copy(logStatus = dev.opencoach.mobile.api.LogStatus.ENOUGH, complete = true) else it }) }
        runOnUiThread { run.host.stores.food.history.reload(keepOnError = true) }
        waitFor { count(btn(d)) == 0 }
        waitForIdle()
        assertEquals(0, count(BurnedTags.open(d)), "the block is gone")
        assertFalse(clickable(BurnedTags.row(d)), "no burned value and no line: plain text")
        run.routes[history] = said()
        runOnUiThread { run.host.stores.food.history.reload(keepOnError = true) }
        waitFor { clickable(BurnedTags.row(d)) }
        waitForIdle()
        assertEquals(0, count(BurnedTags.open(d)), "the day does not open by itself when its line comes back")
        assertEquals(0, count(btn(d)))
    }
}
