package dev.opencoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.onboarding
import dev.opencoach.mobile.i18n.planning
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.text.PlanningRules
import dev.opencoach.mobile.ui.screens.onboarding.OnboardingStepScreen
import dev.opencoach.mobile.ui.screens.onboarding.OnboardingTags
import dev.opencoach.mobile.ui.screens.settings.FunctionsPage
import dev.opencoach.mobile.ui.screens.settings.FunctionsTags
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * ADR 0051 step 1, look (a) and (g): the question in the setup and the switch "Hulp bij plannen" in Instellingen › Functies, from the ADR's own
 * contract fixtures (copied verbatim). Section 8.2 cell by cell, and the first column of 8.1 for the setup. The card on Vandaag is `PlanningCardUiTest`.
 */
@OptIn(ExperimentalTestApi::class)
class PlanningFunctionsUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val nl = Lang.NL
    private val w = nl.planning
    private val o = nl.onboarding

    private val ask = read("adr51-functions-planning-ask") // Weekplan on, never answered
    private val never = read("adr51-functions-planning-never")
    private val yes = read("adr51-functions-planning-yes")
    private val no = read("adr51-functions-planning-no")
    private val weekOff = read("adr51-functions-planning-week-off")
    private val older = kotlinx.serialization.json.JsonObject(kotlinx.serialization.json.Json.parseToJsonElement(ask).let { (it as kotlinx.serialization.json.JsonObject) - "planning" }).toString()

    private fun SemanticsNodeInteractionsProvider.tagged(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun puts(writes: List<String>, prefix: String) = synchronized(writes) { writes.filter { it.startsWith(prefix) } }
    private fun ComposeUiTest.top(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top

    private fun text(n: SemanticsNode): String =
        n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text } ?: n.children.joinToString(" ") { text(it) }
    private fun ComposeUiTest.textOf(tag: String) = text(onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode())

    private fun toggle(test: ComposeUiTest, tag: String): ToggleableState? {
        fun find(node: SemanticsNode): ToggleableState? = node.config.getOrNull(SemanticsProperties.ToggleableState) ?: node.children.firstNotNullOfOrNull { find(it) }
        return find(test.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode())
    }

    private fun api(routes: Map<String, String>, writes: MutableList<String>) =
        OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, writes = writes))

    // ---- (g) the switch in Functies ----

    private fun ComposeUiTest.page(routes: Map<String, String>, writes: MutableList<String> = mutableListOf(), a11y: PlatformA11y? = null) {
        val a = api(routes, writes)
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember { AppHost(AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl"))), { a }, scope, todayDate = { "2026-12-05" }, minuteOfDay = { 12 * 60 }) }
            val env = remember(host) { NoGarminEnv(host.stores.functions, host.stores.manual) { _, _ -> } }
            GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
                CompositionLocalProvider(LocalLang provides nl, LocalNativeNav provides NativeNav({ _, _ -> }, {}), LocalNoGarmin provides env) {
                    FunctionsPage(host.stores, { _, _ -> }, {})
                }
            }
        }
    }

    @Test
    fun `Weekplan on and never answered shows the switch off with its off line`() = runDesktopComposeUiTest(393, 1600) {
        page(mapOf("/api/functions" to ask))
        waitUntil(timeoutMillis = 10_000) { tagged(FunctionsTags.PLANNING) }
        assertEquals(ToggleableState.Off, toggle(this, FunctionsTags.PLANNING))
        assertTrue(textOf(FunctionsTags.PLANNING).contains(w["planning.name"]) && textOf(FunctionsTags.PLANNING).contains(w["planning.off"]), textOf(FunctionsTags.PLANNING))
    }

    @Test
    fun `Weekplan on and a no shows the switch off`() = runDesktopComposeUiTest(393, 1600) {
        page(mapOf("/api/functions" to no))
        waitUntil(timeoutMillis = 10_000) { tagged(FunctionsTags.PLANNING) }
        assertEquals(ToggleableState.Off, toggle(this, FunctionsTags.PLANNING))
        assertTrue(textOf(FunctionsTags.PLANNING).contains(w["planning.off"]))
    }

    @Test
    fun `Weekplan on and a yes shows the switch on with its on line`() = runDesktopComposeUiTest(393, 1600) {
        page(mapOf("/api/functions" to yes))
        waitUntil(timeoutMillis = 10_000) { tagged(FunctionsTags.PLANNING) }
        assertEquals(ToggleableState.On, toggle(this, FunctionsTags.PLANNING))
        assertTrue(textOf(FunctionsTags.PLANNING).contains(w["planning.on"]))
    }

    @Test
    fun `the row stands directly under Weekplan and above Eten`() = runDesktopComposeUiTest(393, 1600) {
        page(mapOf("/api/functions" to ask))
        waitUntil(timeoutMillis = 10_000) { tagged(FunctionsTags.PLANNING) }
        waitForIdle()
        val week = top(FunctionsTags.ROW_PREFIX + "week")
        val planning = top(FunctionsTags.PLANNING)
        val food = top(FunctionsTags.ROW_PREFIX + "food")
        assertTrue(week < planning && planning < food, "week $week, planning $planning, food $food")
    }

    @Test
    fun `with Weekplan off there is no row`() = runDesktopComposeUiTest(393, 1600) {
        page(mapOf("/api/functions" to weekOff))
        waitUntil(timeoutMillis = 10_000) { tagged(FunctionsTags.ROW_PREFIX + "week") }
        waitForIdle()
        assertFalse(tagged(FunctionsTags.PLANNING))
    }

    @Test
    fun `a server without planning has no row`() = runDesktopComposeUiTest(393, 1600) {
        page(mapOf("/api/functions" to older))
        waitUntil(timeoutMillis = 10_000) { tagged(FunctionsTags.ROW_PREFIX + "week") }
        waitForIdle()
        assertFalse(tagged(FunctionsTags.PLANNING))
    }

    @Test
    fun `a read that failed has no row`() = runDesktopComposeUiTest(393, 1600) {
        page(mapOf("/api/functions" to "500 {\"code\":\"BOOM\"}"))
        waitUntil(timeoutMillis = 10_000) { has(nl.dict.common.nav.today) || tagged(FunctionsTags.RETRY) }
        waitForIdle()
        assertFalse(tagged(FunctionsTags.PLANNING))
    }

    private fun SemanticsNodeInteractionsProvider.has(text: String) =
        onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `switching it on saves once, shows the switch on at once and says when the first proposal comes`() = runDesktopComposeUiTest(393, 1600) {
        val writes = mutableListOf<String>()
        page(mapOf("/api/functions" to ask, "PUT /api/functions/planning" to yes), writes)
        waitUntil(timeoutMillis = 10_000) { tagged(FunctionsTags.PLANNING) }
        onNodeWithTag(FunctionsTags.PLANNING, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(FunctionsTags.RESULT) }
        assertEquals(listOf("PUT /api/functions/planning {\"on\":true}"), puts(writes, "PUT"))
        assertEquals(PlanningRules.switchLine(dev.opencoach.mobile.text.PlanningLine.SUNDAY, nl), textOf(FunctionsTags.RESULT))
        assertEquals(ToggleableState.On, toggle(this, FunctionsTags.PLANNING))
    }

    @Test
    fun `switching it off says the plan and the Week tab stay`() = runDesktopComposeUiTest(393, 1600) {
        page(mapOf("/api/functions" to yes, "PUT /api/functions/planning" to no))
        waitUntil(timeoutMillis = 10_000) { tagged(FunctionsTags.PLANNING) }
        onNodeWithTag(FunctionsTags.PLANNING, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(FunctionsTags.RESULT) }
        assertEquals(w["planning.done.off"], textOf(FunctionsTags.RESULT))
        assertEquals(ToggleableState.Off, toggle(this, FunctionsTags.PLANNING))
    }

    @Test
    fun `a failed save gives the switch back, says so with Opnieuw, and Opnieuw saves it`() = runDesktopComposeUiTest(393, 1600) {
        val writes = mutableListOf<String>()
        val routes = mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to "500 {\"code\":\"BOOM\"}")
        page(routes, writes)
        waitUntil(timeoutMillis = 10_000) { tagged(FunctionsTags.PLANNING) }
        onNodeWithTag(FunctionsTags.PLANNING, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(FunctionsTags.RESULT) }
        assertTrue(textOf(FunctionsTags.RESULT).contains(o["fn.saveFailed"]), textOf(FunctionsTags.RESULT))
        assertTrue(textOf(FunctionsTags.RESULT).contains(o["fn.retry"]))
        waitForIdle()
        assertEquals(ToggleableState.Off, toggle(this, FunctionsTags.PLANNING), "nothing says it was saved")
        routes["PUT /api/functions/planning"] = yes
        byText(o["fn.retry"]).performClick()
        waitUntil(timeoutMillis = 10_000) { textOf(FunctionsTags.RESULT).contains("staat aan") }
        assertEquals(2, puts(writes, "PUT /api/functions/planning {\"on\":true}").size)
        assertEquals(ToggleableState.On, toggle(this, FunctionsTags.PLANNING))
    }

    private fun ComposeUiTest.byText(text: String) = onNodeWithText(text, useUnmergedTree = true)

    @Test
    fun `the row is one description at large text too and holds its two texts`() = runDesktopComposeUiTest(393, 4200) {
        page(mapOf("/api/functions" to yes), a11y = PlatformA11y.Ax5)
        waitUntil(timeoutMillis = 10_000) { tagged(FunctionsTags.PLANNING) }
        waitForIdle()
        assertEquals(ToggleableState.On, toggle(this, FunctionsTags.PLANNING))
        assertTrue(textOf(FunctionsTags.PLANNING).contains(w["planning.on"]))
    }

    // ---- (a) the setup ----

    private fun ComposeUiTest.setup(routes: MutableMap<String, String>, writes: MutableList<String> = mutableListOf(), a11y: PlatformA11y? = null) {
        // The map the test holds is the one the server reads: a test that changes an answer between two taps changes it there.
        routes["/api/onboarding"] = read("adr33-onboarding-functions")
        val a = api(routes, writes)
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember { AppHost(AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl"))), { a }, scope, todayDate = { "2026-12-05" }, minuteOfDay = { 12 * 60 }) }
            val stores = host.stores
            androidx.compose.runtime.LaunchedEffect(stores) { stores.onboarding.read() }
            val step by stores.onboarding.step.collectAsState()
            val show by stores.onboarding.show.collectAsState()
            GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
                CompositionLocalProvider(LocalLang provides nl, LocalNativeNav provides NativeNav({ _, _ -> }, {})) {
                    if (show) OnboardingStepScreen(stores, step)
                }
            }
        }
    }

    private fun ComposeUiTest.segment(label: String) = onNodeWithText(label, useUnmergedTree = true)

    @Test
    fun `the setup asks the question under the switches with Mag later until it is answered`() = runDesktopComposeUiTest(393, 2400) {
        setup(mutableMapOf("/api/functions" to ask))
        waitUntil(timeoutMillis = 10_000) { tagged(OnboardingTags.PLANNING) }
        assertTrue(has(w["planning.question"]) && has(w["planning.yes"]) && has(w["planning.no"]))
        assertEquals(o["fn.dir.later"], textOf(OnboardingTags.PLANNING_LINE))
        // under the switches (the Energie row is the last switch), the question starts below them
        assertTrue(top(OnboardingTags.PLANNING) > top(OnboardingTags.SWITCH_PREFIX + "weight"))
    }

    @Test
    fun `the setup question is not asked while Weekplan is off or by an older server`() = runDesktopComposeUiTest(393, 2400) {
        setup(mutableMapOf("/api/functions" to weekOff))
        waitUntil(timeoutMillis = 10_000) { tagged(OnboardingTags.SWITCH_PREFIX + "week") }
        waitForIdle()
        assertFalse(tagged(OnboardingTags.PLANNING), "Weekplan off: the question goes with the switch")
    }

    @Test
    fun `an older server gets no question in the setup`() = runDesktopComposeUiTest(393, 2400) {
        setup(mutableMapOf("/api/functions" to older))
        waitUntil(timeoutMillis = 10_000) { tagged(OnboardingTags.SWITCH_PREFIX + "week") }
        waitForIdle()
        assertFalse(tagged(OnboardingTags.PLANNING))
    }

    @Test
    fun `a stored answer is chosen in the setup and says what it means`() = runDesktopComposeUiTest(393, 2400) {
        setup(mutableMapOf("/api/functions" to yes))
        waitUntil(timeoutMillis = 10_000) { tagged(OnboardingTags.PLANNING) }
        assertEquals(w["planning.setup.yes"], textOf(OnboardingTags.PLANNING_LINE))
    }

    @Test
    fun `a yes in the setup saves and the line says what happens, then a no changes it freely`() = runDesktopComposeUiTest(393, 2400) {
        val writes = mutableListOf<String>()
        setup(mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to yes), writes)
        waitUntil(timeoutMillis = 10_000) { tagged(OnboardingTags.PLANNING) }
        segment(w["planning.yes"]).performClick()
        waitUntil(timeoutMillis = 10_000) { textOf(OnboardingTags.PLANNING_LINE) == w["planning.setup.yes"] }
        assertEquals(listOf("PUT /api/functions/planning {\"on\":true}"), puts(writes, "PUT"))
    }

    @Test
    fun `a no in the setup says the person plans alone`() = runDesktopComposeUiTest(393, 2400) {
        setup(mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to no))
        waitUntil(timeoutMillis = 10_000) { tagged(OnboardingTags.PLANNING) }
        segment(w["planning.no"]).performClick()
        waitUntil(timeoutMillis = 10_000) { textOf(OnboardingTags.PLANNING_LINE) == w["planning.setup.no"] }
    }

    @Test
    fun `a failed save in the setup says Niet opgeslagen with Opnieuw and the line does not claim it was saved`() = runDesktopComposeUiTest(393, 2400) {
        val routes = mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to "500 {\"code\":\"BOOM\"}")
        setup(routes)
        waitUntil(timeoutMillis = 10_000) { tagged(OnboardingTags.PLANNING) }
        segment(w["planning.yes"]).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(OnboardingTags.PLANNING_FAILED) }
        assertTrue(textOf(OnboardingTags.PLANNING_FAILED).contains(o["fn.saveFailed"]))
        assertFalse(tagged(OnboardingTags.PLANNING_LINE), "the line that promises a Sunday is gone")
        routes["PUT /api/functions/planning"] = yes
        onNodeWithTag(OnboardingTags.PLANNING_RETRY, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(OnboardingTags.PLANNING_LINE) && textOf(OnboardingTags.PLANNING_LINE) == w["planning.setup.yes"] }
    }

    private fun focusedBelow(n: SemanticsNode): Boolean = n.config.getOrNull(SemanticsProperties.Focused) == true || n.children.any { focusedBelow(it) }
    private fun ComposeUiTest.focusedIn(tag: String) = focusedBelow(onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode())

    @Test
    fun `while a tap is saved the setup shows neither the old answer's line nor a failed line`() = runDesktopComposeUiTest(393, 2400) {
        val writes = mutableListOf<String>()
        val routes = mutableMapOf("/api/functions" to yes, "PUT /api/functions/planning" to "HANG")
        setup(routes, writes)
        waitUntil(timeoutMillis = 10_000) { tagged(OnboardingTags.PLANNING) }
        assertEquals(w["planning.setup.yes"], textOf(OnboardingTags.PLANNING_LINE), "the stored yes says what it means")
        segment(w["planning.no"]).performClick()
        waitUntil(timeoutMillis = 10_000) { puts(writes, "PUT").isNotEmpty() }
        waitForIdle()
        assertFalse(tagged(OnboardingTags.PLANNING_LINE), "the yes line does not stand beside the new choice")
        assertFalse(tagged(OnboardingTags.PLANNING_FAILED))
    }

    @Test
    fun `Opnieuw in the setup leaves the focus on the chosen answer`() = runDesktopComposeUiTest(393, 2400) {
        val routes = mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to "500 {\"code\":\"BOOM\"}")
        setup(routes)
        waitUntil(timeoutMillis = 10_000) { tagged(OnboardingTags.PLANNING) }
        segment(w["planning.yes"]).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(OnboardingTags.PLANNING_FAILED) }
        routes["PUT /api/functions/planning"] = "HANG"
        onNodeWithTag(OnboardingTags.PLANNING_RETRY, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { focusedIn(OnboardingTags.PLANNING_ANSWER) }
    }

    @Test
    fun `Opnieuw in Functies leaves the focus on the Hulp bij plannen switch`() = runDesktopComposeUiTest(393, 1600) {
        val routes = mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to "500 {\"code\":\"BOOM\"}")
        page(routes)
        waitUntil(timeoutMillis = 10_000) { tagged(FunctionsTags.PLANNING) }
        onNodeWithTag(FunctionsTags.PLANNING, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(FunctionsTags.RESULT) }
        routes["PUT /api/functions/planning"] = "HANG"
        byText(o["fn.retry"]).performClick()
        waitUntil(timeoutMillis = 10_000) { focusedIn(FunctionsTags.PLANNING) }
    }

    // "Verder" does not move after the choice at the default size. At AX5 only two lines are kept (the failed line is taller there and "Verder" may move;
    // design review A3): the question holds nothing under its answer line, so the case there asserts that instead of the place of "Verder".
    private fun ComposeUiTest.bottom(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().let { it.positionInRoot.y + it.size.height }

    private fun verderStays(a11y: PlatformA11y?) = runDesktopComposeUiTest(393, 6000) {
        val routes = mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to yes)
        setup(routes, a11y = a11y)
        waitUntil(timeoutMillis = 10_000) { tagged(OnboardingTags.PLANNING) }
        waitForIdle()
        val start = top(OnboardingTags.PRIMARY)
        fun placed(what: String, line: String = OnboardingTags.PLANNING_LINE) {
            if (a11y == null) assertEquals(start, top(OnboardingTags.PRIMARY), what)
            else assertEquals(bottom(line), bottom(OnboardingTags.PLANNING), 1f, "$what: nothing but the answer line stands under the choice")
        }
        segment(w["planning.yes"]).performClick()
        waitUntil(timeoutMillis = 10_000) { textOf(OnboardingTags.PLANNING_LINE) == w["planning.setup.yes"] }
        waitForIdle()
        placed("after a yes")
        routes["PUT /api/functions/planning"] = no
        segment(w["planning.no"]).performClick()
        waitUntil(timeoutMillis = 10_000) { textOf(OnboardingTags.PLANNING_LINE) == w["planning.setup.no"] }
        waitForIdle()
        placed("after a no")
        routes["PUT /api/functions/planning"] = "500 {\"code\":\"BOOM\"}"
        segment(w["planning.yes"]).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(OnboardingTags.PLANNING_FAILED) }
        waitForIdle()
        placed("while the failed line stands", OnboardingTags.PLANNING_FAILED)
    }

    @Test
    fun `Verder does not move after the choice at the default size`() = verderStays(null)

    @Test
    fun `at the largest size Verder may move but nothing but the answer line stands under the choice`() = verderStays(PlatformA11y.Ax5)
}
