package dev.opencoach.mobile.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.onboarding
import dev.opencoach.mobile.i18n.planning
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.screens.onboarding.OnboardingStepScreen
import dev.opencoach.mobile.ui.screens.onboarding.OnboardingTags
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlinx.coroutines.CompletableDeferred
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * ADR 0051 step 1, the design review of the app: (A1) the result line is a drawn tick beside 17/560 words, (A2) the chosen answer's edge belongs to the button
 * and the keyboard ring shows inside it, (A3) at accessibility sizes the setup keeps two lines of air and no hidden control, (A4, B1 to B4) places. The tests run at
 * density 1, so a dp is a pixel.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
class PlanningRound4UiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val ask = read("adr51-functions-planning-ask")
    private val yes = read("adr51-functions-planning-yes")
    private val no = read("adr51-functions-planning-no")
    private val boom = "500 {\"code\":\"BOOM\"}"
    private val o = Lang.NL.onboarding

    private fun ComposeUiTest.tagged(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun ComposeUiTest.node(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
    private fun ComposeUiTest.click(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).performClick()
    private fun ComposeUiTest.quiet(ms: Long = 1500) { waitForIdle(); mainClock.advanceTimeBy(ms); waitForIdle() }
    private val SemanticsNode.right get() = positionInRoot.x + size.width
    private val SemanticsNode.bottom get() = positionInRoot.y + size.height
    private val SemanticsNode.left get() = positionInRoot.x
    private val SemanticsNode.top get() = positionInRoot.y
    private fun SemanticsNode.words() = config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text } ?: ""
    private fun SemanticsNode.layout(): TextLayoutResult? {
        val out = mutableListOf<TextLayoutResult>()
        config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
        return out.firstOrNull()
    }

    // ---- A2: the chosen answer's edge is the button's own; the keyboard ring stands inside it ----

    private class FixedInput(override val inputMode: InputMode) : InputModeManager {
        override fun requestInputMode(inputMode: InputMode): Boolean = false
    }

    private var ink = 0
    private var accent = 0

    private fun ComposeUiTest.scene(chosen: Boolean) {
        setContent {
            GcTheme(regular = false, darkOverride = false) {
                ink = Gc.colors.ink.toArgb(); accent = Gc.colors.accentText.toArgb()
                CompositionLocalProvider(LocalInputModeManager provides FixedInput(InputMode.Keyboard)) {
                    Column(Modifier.padding(8.dp)) {
                        GcButton("Nee, ik plan zelf", {}, Modifier.width(200.dp).testTag("b"), kind = ActionKind.Secondary, chosen = chosen)
                    }
                }
            }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.pix(x: Int) = onNodeWithTag("b").captureToImage().toPixelMap().let { it[x, it.height / 2].toArgb() }

    @Test
    fun `a chosen button has its own ink edge and the keyboard ring stands 2 dp inside it so both show`() = runDesktopComposeUiTest(300, 200) {
        scene(chosen = true)
        assertEquals(ink, pix(1), "the chosen edge, before any focus")
        assertNotEquals(accent, pix(3), "no ring before the focus")
        onNodeWithTag("b").requestFocus()
        waitForIdle()
        assertEquals(ink, pix(1), "the ink edge stays visible under the keyboard focus")
        assertEquals(accent, pix(3), "and the ring stands just inside it")
    }

    @Test
    fun `an answer that is not chosen keeps its plain edge and its ring on the edge`() = runDesktopComposeUiTest(300, 200) {
        scene(chosen = false)
        assertNotEquals(ink, pix(1), "no ink edge")
        onNodeWithTag("b").requestFocus()
        waitForIdle()
        assertEquals(accent, pix(1), "the usual ring on the edge")
    }

    @Test
    fun `a chosen button is as large as the same button not chosen`() {
        var chosenSize: Pair<Int, Int>? = null
        runDesktopComposeUiTest(300, 200) { scene(true); node("b").let { chosenSize = it.size.width to it.size.height } }
        runDesktopComposeUiTest(300, 200) { scene(false); node("b").let { assertEquals(chosenSize, it.size.width to it.size.height) } }
    }

    // ---- the app with the card on Vandaag ----

    private class Owner : LifecycleOwner {
        val registry: LifecycleRegistry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle get() = registry
    }

    private fun ComposeUiTest.card(
        routes: MutableMap<String, String>, lang: String = "nl", ax: Boolean = false, gates: MutableMap<String, CompletableDeferred<Unit>> = mutableMapOf(),
    ) {
        dev.opencoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to lang)))
        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, gates = gates))
        val owner = Owner().also { it.registry.currentState = Lifecycle.State.RESUMED }
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember { AppHost(settings, { api }, scope, initialAuth = AuthState.Ready, todayDate = { "2026-12-05" }, minuteOfDay = { 12 * 60 }) }
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                App(settings, apiFor = { api }, host = host, darkOverride = false, a11yOverride = if (ax) PlatformA11y.Ax5 else null, todayDate = { "2026-12-05" })
            }
        }
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.PLANNING_YES) }
        waitForIdle()
    }

    private fun ComposeUiTest.answer(tag: String, line: Boolean = true) {
        click(tag)
        if (line) waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.PLANNING_LINE) }
        quiet(800)
    }

    // ---- A1: the result line ----

    private fun lineRule(ax: Boolean) = runDesktopComposeUiTest(if (ax) 393 else 375, if (ax) 5200 else 2600) {
        card(mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to yes), ax = ax)
        answer(TodayTags.PLANNING_YES)
        val text = node(TodayTags.PLANNING_LINE)
        val tick = node(TodayTags.PLANNING_LINE + ".tick")
        assertFalse(text.words().contains("\u2713"), "the tick is drawn, never typed in the words: '${text.words()}'")
        assertTrue(text.words().isNotBlank())
        assertTrue(tick.right + 4f <= text.left, "the words hang beside the tick with a gap: tick ends ${tick.right}, words start ${text.left}")
        val layout = checkNotNull(text.layout()) { "the line has a layout" }
        if (ax) assertTrue(layout.lineCount > 1, "at the largest size the sentence wraps, the second line hangs under the first word, not the tick")
        val tickMid = tick.top + tick.size.height / 2f
        assertTrue(tickMid >= text.top && tickMid <= text.top + layout.getLineBottom(0), "the tick stands beside the FIRST line: mid $tickMid, first line ${text.top}..${text.top + layout.getLineBottom(0)}")
        val style = layout.layoutInput.style
        // body: 17 at the usual size, 53 at AX5 (its cap); the links under it are the 15 of the subhead
        assertEquals(if (ax) 53f else 17f, style.fontSize.value, 0.5f, "body (53 at AX5), not the smaller links under it and not shrunk to fit a glued phrase")
        assertEquals(560, style.fontWeight?.weight, "weight 560")
        assertEquals(LiveRegionMode.Polite, text.config.getOrNull(SemanticsProperties.LiveRegion), "the line is still announced")
        assertEquals(true, text.config.getOrNull(SemanticsProperties.Focused), "and still takes the focus")
    }

    @Test
    fun `the result line is a drawn tick beside the words at 17 and 560 and stays spoken and focused`() = lineRule(false)

    @Test
    fun `at the largest size the result line hangs its second line beside the tick`() = lineRule(true)

    // ---- A4, B1, B2, B3: the places in the card ----

    @Test
    fun `after a yes Toch niet ends at the text edge and the card is tighter under its links`() = runDesktopComposeUiTest(375, 2600) {
        card(mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to yes))
        answer(TodayTags.PLANNING_YES)
        val panel = node(TodayTags.PLANNING)
        val change = node(TodayTags.PLANNING_CHANGE)
        assertEquals(panel.right - 16f, change.right - 10f, 1f, "the word ends 16 from the card's edge, as the text starts 16 from it")
        assertEquals(4f, panel.bottom - change.bottom, 1f, "4 under the links (their own 8 stand there as well)")
    }

    @Test
    fun `after a no Wijzig starts on the card's text edge`() = runDesktopComposeUiTest(375, 2600) {
        card(mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to no))
        answer(TodayTags.PLANNING_NO)
        val panel = node(TodayTags.PLANNING)
        val change = node(TodayTags.PLANNING_CHANGE)
        assertEquals(panel.left + 16f, change.left + 10f, 1f, "its word starts where the lines above start")
    }

    @Test
    fun `the foot stands straight under a failed line and 8 under the answers otherwise`() = runDesktopComposeUiTest(375, 2600) {
        val routes = mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to boom)
        card(routes)
        val panel = node(TodayTags.PLANNING)
        assertEquals(8f, node(TodayTags.PLANNING_FOOT).top - node(TodayTags.PLANNING_NO).bottom, 1f, "without an error: 8 under the answers")
        assertEquals(16f, panel.bottom - node(TodayTags.PLANNING_FOOT).bottom, 1f, "the question keeps its 16 below")
        click(TodayTags.PLANNING_YES)
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.PLANNING_FAILED) }
        quiet(300)
        assertEquals(0f, node(TodayTags.PLANNING_FOOT).top - node(TodayTags.PLANNING_FAILED).bottom, 1f, "after a failed save: straight under the error")
    }

    // ---- A3, B4: the setup ----

    private fun ComposeUiTest.setup(routes: MutableMap<String, String>, ax: Boolean, gates: MutableMap<String, CompletableDeferred<Unit>> = mutableMapOf()) {
        routes["/api/onboarding"] = read("adr33-onboarding-functions")
        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, gates = gates))
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember { AppHost(AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl"))), { api }, scope, todayDate = { "2026-12-05" }, minuteOfDay = { 12 * 60 }) }
            val stores = host.stores
            androidx.compose.runtime.LaunchedEffect(stores) { stores.onboarding.read() }
            val step by stores.onboarding.step.collectAsState()
            val show by stores.onboarding.show.collectAsState()
            GcTheme(regular = false, darkOverride = false, a11yOverride = if (ax) PlatformA11y.Ax5 else null) {
                CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides NativeNav({ _, _ -> }, {})) {
                    if (show) OnboardingStepScreen(stores, step)
                }
            }
        }
        waitUntil(timeoutMillis = 10_000) { tagged(OnboardingTags.PLANNING) }
        waitForIdle()
    }

    private fun ComposeUiTest.retries() = onAllNodesWithText(o["fn.retry"], useUnmergedTree = true).fetchSemanticsNodes().size
    private fun ComposeUiTest.segment(label: String) = onNodeWithText(label, useUnmergedTree = true)

    private fun hiddenRule(ax: Boolean) = runDesktopComposeUiTest(393, 6000) {
        val gate = CompletableDeferred<Unit>()
        val routes = mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to boom)
        setup(routes, ax, gates = mutableMapOf("/api/functions/planning" to gate))
        assertEquals(0, retries(), "open: no Opnieuw anywhere, not even a hidden one")
        segment(Lang.NL.planning["planning.yes"]).performClick()
        waitForIdle()
        assertEquals(0, retries(), "saving: still none")
        gate.complete(Unit)
        waitUntil(timeoutMillis = 10_000) { tagged(OnboardingTags.PLANNING_FAILED) }
        waitForIdle()
        assertEquals(1, retries(), "failed: the one that can be tapped")
    }

    @Test
    fun `no hidden Opnieuw stands in the setup outside the failed state at the usual size`() = hiddenRule(false)

    @Test
    fun `no hidden Opnieuw stands in the setup outside the failed state at the largest size`() = hiddenRule(true)

    @Test
    fun `at the largest size nothing but the two lines of the answer stands under the choice`() = runDesktopComposeUiTest(393, 6000) {
        val gate = CompletableDeferred<Unit>()
        val routes = mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to yes)
        setup(routes, true, gates = mutableMapOf("/api/functions/planning" to gate))
        assertEquals(node(OnboardingTags.PLANNING_LINE).bottom, node(OnboardingTags.PLANNING).bottom, 1f, "open: no hole under Mag later.")
        val open = node(OnboardingTags.PLANNING).size.height
        segment(Lang.NL.planning["planning.yes"]).performClick()
        waitForIdle()
        assertEquals(open, node(OnboardingTags.PLANNING).size.height, "while the answer is on its way the two lines keep their place")
        gate.complete(Unit)
        waitUntil(timeoutMillis = 10_000) { tagged(OnboardingTags.PLANNING_LINE) }
        waitForIdle()
        assertEquals(node(OnboardingTags.PLANNING_LINE).bottom, node(OnboardingTags.PLANNING).bottom, 1f, "answered: the line is the last thing in the question")
    }

    @Test
    fun `both questions of the setup have the same air above them`() = runDesktopComposeUiTest(393, 2400) {
        val food = ask.replace("\"food\" : {\n    \"on\" : false", "\"food\" : {\n    \"on\" : true")
        setup(mutableMapOf("/api/functions" to food), false)
        waitUntil(timeoutMillis = 10_000) { tagged(OnboardingTags.DIRECTION_GROUP) }
        // the last switch's row stands 4 inside its panel; the planning question's own column is 8 more than the page's 16 (as the weight question's)
        val above = node(OnboardingTags.PLANNING).top - (node(OnboardingTags.SWITCH_PREFIX + "energy").bottom + 4f)
        val second = node(OnboardingTags.DIRECTION_GROUP).top - node(OnboardingTags.PLANNING).bottom
        assertEquals(second, above, 1f, "the first question stands as far under the switches as the weight question under the first")
    }
}
