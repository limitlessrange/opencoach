package dev.opencoach.mobile.ui

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.onboarding
import dev.opencoach.mobile.i18n.planning
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.ui.screens.onboarding.OnboardingStepScreen
import dev.opencoach.mobile.ui.screens.onboarding.OnboardingTags
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0051 step 1, the design review's four points for the app: (1) two answers under each other stand at the same width, side by side they hug their
 * words; (2) after "Wijzig" the stored answer is marked until a new tap; (3) a failed save in the setup is ink and heavier than the help text; (4) with Eten
 * or Gewicht on, the weight question is a new group under the planning question and "Mag later." is one size and colour in both.
 */
@OptIn(ExperimentalTestApi::class)
class PlanningDesignRound2UiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()

    private val ask = read("adr51-functions-planning-ask")
    private val yes = read("adr51-functions-planning-yes")
    private val no = read("adr51-functions-planning-no")

    /** The ask fixture with Eten on: a state the server gives (the weight question then stands in the setup). */
    private val askFoodOn = ask.replace("\"food\" : {\n    \"on\" : false", "\"food\" : {\n    \"on\" : true")

    private fun SemanticsNodeInteractionsProvider.tagged(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun puts(writes: List<String>, prefix: String) = synchronized(writes) { writes.filter { it.startsWith(prefix) } }
    private fun ComposeUiTest.node(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
    private fun ComposeUiTest.selected(tag: String): Boolean? = node(tag).config.getOrNull(SemanticsProperties.Selected)

    private class Run(val routes: MutableMap<String, String>, val writes: MutableList<String>)

    private fun ComposeUiTest.card(routes: MutableMap<String, String>, lang: String = "nl", a11y: PlatformA11y? = null): Run {
        dev.opencoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val writes = mutableListOf<String>()
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to lang)))
        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, writes = writes))
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember { AppHost(settings, { api }, scope, initialAuth = AuthState.Ready, todayDate = { "2026-12-05" }, minuteOfDay = { 12 * 60 }) }
            App(settings, apiFor = { api }, host = host, darkOverride = false, a11yOverride = a11y, todayDate = { "2026-12-05" })
        }
        return Run(routes, writes)
    }

    private fun ComposeUiTest.question() = waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.PLANNING_YES) }
    private fun ComposeUiTest.click(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).performClick()

    // ---- 1: the same width when stacked ----

    /** Side by side: one row, each at the width of its words. Stacked: the same width, and the full width of the card's inside. */
    private fun ComposeUiTest.widthRule(label: String) {
        question(); waitForIdle()
        // Own size and unclipped position: a part the page scrolls out of sight has clipped bounds of no size.
        val y = node(TodayTags.PLANNING_YES); val n = node(TodayTags.PLANNING_NO)
        val yy = y.positionInRoot.y; val ny = n.positionInRoot.y
        if (ny < yy + y.size.height - 1f) {
            assertEquals(yy, ny, 1f, "$label: one row")
            assertNotEquals(y.size.width, n.size.width, "$label: side by side each hugs its words, so the two differ")
        } else {
            assertEquals(y.size.width.toFloat(), n.size.width.toFloat(), 1f, "$label: under each other at the same width")
            assertEquals(y.positionInRoot.x, n.positionInRoot.x, 1f, "$label: and in one column")
            val panel = node(TodayTags.PLANNING).size.width
            assertTrue(y.size.width > panel * 0.6f, "$label: the full width of the card's inside ${y.size.width} of $panel")
        }
    }

    private fun ComposeUiTest.stacked() =
        node(TodayTags.PLANNING_NO).positionInRoot.y >= node(TodayTags.PLANNING_YES).positionInRoot.y + node(TodayTags.PLANNING_YES).size.height - 1f

    @Test
    fun `at 393 the two answers stand side by side and hug their words`() = runDesktopComposeUiTest(393, 2600) {
        card(mutableMapOf("/api/functions" to ask))
        widthRule("393 nl")
        assertFalse(stacked(), "one row at 393")
    }

    @Test
    fun `on a narrow phone the two answers stand under each other at the same width`() = runDesktopComposeUiTest(300, 2600) {
        card(mutableMapOf("/api/functions" to ask))
        widthRule("300 nl")
        assertTrue(stacked(), "stacked at 300")
    }

    @Test
    fun `in English at 393 the two answers stand side by side and hug their words`() = runDesktopComposeUiTest(393, 2600) {
        card(mutableMapOf("/api/functions" to ask), lang = "en")
        widthRule("393 en")
        assertFalse(stacked(), "English at 393: Yes, please and No, I plan myself fit in one row (300 of 321 wide)")
    }

    @Test
    fun `at the largest size the answers stand under each other at the same width`() = runDesktopComposeUiTest(375, 4200) {
        card(mutableMapOf("/api/functions" to ask), a11y = PlatformA11y.Ax5)
        widthRule("375 ax5")
        assertTrue(stacked(), "stacked at AX5")
    }

    // ---- 2: after "Wijzig" the stored answer is marked ----

    @Test
    fun `after Wijzig the stored no is marked selected and Wijzig itself saves nothing`() = runDesktopComposeUiTest(393, 2600) {
        val run = card(mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to no))
        question()
        click(TodayTags.PLANNING_NO)
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.PLANNING_LINE) }
        waitForIdle(); mainClock.advanceTimeBy(800); waitForIdle()
        assertEquals(1, puts(run.writes, "PUT /api/functions/planning ").size, "the no was saved")
        click(TodayTags.PLANNING_CHANGE)
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.PLANNING_YES) }
        waitForIdle()
        assertEquals(true, selected(TodayTags.PLANNING_NO), "the stored no is marked")
        assertEquals(false, selected(TodayTags.PLANNING_YES), "the yes is not")
        assertEquals(1, puts(run.writes, "PUT /api/functions/planning ").size, "Wijzig saved nothing")
    }

    @Test
    fun `after a yes then Toch niet then Wijzig the no is the marked one`() = runDesktopComposeUiTest(393, 2600) {
        val run = card(mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to yes))
        question()
        click(TodayTags.PLANNING_YES)
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.PLANNING_LINE) }
        waitForIdle(); mainClock.advanceTimeBy(800); waitForIdle()
        run.routes["PUT /api/functions/planning"] = no
        click(TodayTags.PLANNING_CHANGE) // "Toch niet" after a yes: saves the no
        waitUntil(timeoutMillis = 10_000) { puts(run.writes, "PUT /api/functions/planning ").size == 2 }
        waitForIdle(); mainClock.advanceTimeBy(800); waitForIdle()
        click(TodayTags.PLANNING_CHANGE) // now "Wijzig"
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.PLANNING_YES) }
        waitForIdle()
        assertEquals(true, selected(TodayTags.PLANNING_NO), "no is stored, so no is marked")
        assertEquals(false, selected(TodayTags.PLANNING_YES))
        assertEquals(2, puts(run.writes, "PUT /api/functions/planning ").size, "Wijzig saved nothing")
    }

    @Test
    fun `a new tap after Wijzig moves the mark to the tapped answer while it is saved`() = runDesktopComposeUiTest(393, 2600) {
        val run = card(mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to no))
        question()
        click(TodayTags.PLANNING_NO)
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.PLANNING_LINE) }
        waitForIdle(); mainClock.advanceTimeBy(800); waitForIdle()
        click(TodayTags.PLANNING_CHANGE)
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.PLANNING_YES) }
        waitForIdle(); mainClock.advanceTimeBy(800); waitForIdle()
        run.routes["PUT /api/functions/planning"] = "HANG"
        click(TodayTags.PLANNING_YES)
        waitUntil(timeoutMillis = 10_000) { puts(run.writes, "PUT /api/functions/planning ").size == 2 }
        waitForIdle()
        assertEquals(true, selected(TodayTags.PLANNING_YES), "the tapped yes is marked while it is saved")
        assertEquals(false, selected(TodayTags.PLANNING_NO))
    }

    @Test
    fun `with no answer stored and none tapped neither button is marked`() = runDesktopComposeUiTest(393, 2600) {
        card(mutableMapOf("/api/functions" to ask))
        question(); waitForIdle()
        assertNull(selected(TodayTags.PLANNING_YES))
        assertNull(selected(TodayTags.PLANNING_NO))
    }

    // ---- 3: a failed save in the setup is ink and heavier than the help text ----

    private fun SemanticsNode.styleOf(contains: String): TextStyle? {
        val t = config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }
        if (t != null && t.contains(contains)) {
            val out = mutableListOf<TextLayoutResult>()
            config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
            return out.firstOrNull()?.layoutInput?.style
        }
        return children.firstNotNullOfOrNull { it.styleOf(contains) }
    }

    private fun ComposeUiTest.setup(routes: MutableMap<String, String>, writes: MutableList<String> = mutableListOf(), a11y: PlatformA11y? = null) {
        routes["/api/onboarding"] = read("adr33-onboarding-functions")
        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, writes = writes))
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember { AppHost(AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl"))), { api }, scope, todayDate = { "2026-12-05" }, minuteOfDay = { 12 * 60 }) }
            val stores = host.stores
            androidx.compose.runtime.LaunchedEffect(stores) { stores.onboarding.read() }
            val step by stores.onboarding.step.collectAsState()
            val show by stores.onboarding.show.collectAsState()
            GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
                androidx.compose.runtime.CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides NativeNav({ _, _ -> }, {})) {
                    if (show) OnboardingStepScreen(stores, step)
                }
            }
        }
    }

    @Test
    fun `Niet opgeslagen in the setup is ink and heavier than the help text it replaced`() = runDesktopComposeUiTest(393, 2400) {
        val routes = mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to "500 {\"code\":\"BOOM\"}")
        setup(routes)
        waitUntil(timeoutMillis = 10_000) { tagged(OnboardingTags.PLANNING) }
        val help = checkNotNull(node(OnboardingTags.PLANNING_LINE).styleOf("")) { "the help line has a style" }
        onNodeWithText(Lang.NL.planning["planning.yes"], useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(OnboardingTags.PLANNING_FAILED) }
        waitForIdle()
        val failed = checkNotNull(node(OnboardingTags.PLANNING_FAILED).styleOf(Lang.NL.onboarding["fn.saveFailed"].take(4))) { "the failed text has a style" }
        val helpWeight = help.fontWeight?.weight ?: 400
        val failedWeight = failed.fontWeight?.weight ?: 400
        assertTrue(failedWeight > helpWeight, "heavier than the help text: $failedWeight against $helpWeight")
        assertTrue(failed.color.luminance() < help.color.luminance(), "darker than the help text: ink against ink2")
    }

    // ---- 4: the weight question is a new group, "Mag later." is one size and colour ----

    @Test
    fun `with Eten on the weight question stands 24 under the planning answer line and further than that line from its own choice`() = runDesktopComposeUiTest(393, 2800) {
        setup(mutableMapOf("/api/functions" to askFoodOn))
        waitUntil(timeoutMillis = 10_000) { tagged(OnboardingTags.DIRECTION_GROUP) }
        waitForIdle()
        val own = node(OnboardingTags.PLANNING_LINE).boundsInRoot.top - node(OnboardingTags.PLANNING_ANSWER).boundsInRoot.bottom
        val toNext = node(OnboardingTags.DIRECTION_GROUP).boundsInRoot.top - node(OnboardingTags.PLANNING_LINE).boundsInRoot.bottom
        assertTrue(toNext >= 24f, "24 above the weight question, was $toNext")
        assertTrue(toNext >= own + 16f, "clearly further than the line from its own choice: $toNext against $own")
    }

    @Test
    fun `Mag later has one size and colour under both questions`() = runDesktopComposeUiTest(393, 2800) {
        setup(mutableMapOf("/api/functions" to askFoodOn))
        waitUntil(timeoutMillis = 10_000) { tagged(OnboardingTags.DIRECTION_LATER) }
        waitForIdle()
        val a = checkNotNull(node(OnboardingTags.PLANNING_LINE).styleOf("")) { "planning line style" }
        val b = checkNotNull(node(OnboardingTags.DIRECTION_LATER).styleOf("")) { "direction line style" }
        assertEquals(Lang.NL.onboarding["fn.dir.later"], node(OnboardingTags.PLANNING_LINE).config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text })
        assertEquals(a.fontSize, b.fontSize, "one size")
        assertEquals(a.color, b.color, "one colour")
        assertEquals(a.fontWeight, b.fontWeight, "one weight")
    }

    @Test
    fun `without Eten or Gewicht on there is no weight question and no gap to keep`() = runDesktopComposeUiTest(393, 2400) {
        setup(mutableMapOf("/api/functions" to ask))
        waitUntil(timeoutMillis = 10_000) { tagged(OnboardingTags.PLANNING) }
        waitForIdle()
        assertFalse(tagged(OnboardingTags.DIRECTION_GROUP))
    }
}
