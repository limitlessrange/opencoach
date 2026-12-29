package dev.opencoach.mobile.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.onboarding
import dev.opencoach.mobile.i18n.planning
import dev.opencoach.mobile.i18n.weekMessage
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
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
 * ADR 0051 step 2, look (g): the pause row in Instellen > Functies under "Hulp bij plannen", from the ADR's own fixture
 * (`functions-planning-paused`): the pause line, "Weer sturen" (one `PUT planning {"on":true}`), its done and failed lines.
 */
@OptIn(ExperimentalTestApi::class)
class PausedRowUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val nl = Lang.NL
    private val m = nl.weekMessage
    private val paused = read("adr51-functions-planning-paused")
    private val yes = read("adr51-functions-planning-yes")
    private val pausedButWeekOff = paused.replaceFirst("\"on\" : true", "\"on\" : false")

    private fun SemanticsNodeInteractionsProvider.tagged(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun text(n: SemanticsNode): String =
        n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text } ?: n.children.joinToString(" ") { text(it) }
    private fun ComposeUiTest.textOf(tag: String) = text(onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode())
    private fun ComposeUiTest.top(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
    private fun puts(writes: List<String>) = synchronized(writes) { writes.filter { it.startsWith("PUT") } }

    private fun ComposeUiTest.page(routes: Map<String, String>, writes: MutableList<String> = mutableListOf(), a11y: PlatformA11y? = null) {
        val a = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, writes = writes))
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember { AppHost(AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl"))), { a }, scope, todayDate = { "2027-01-12" }, minuteOfDay = { 12 * 60 }) }
            val env = remember(host) { NoGarminEnv(host.stores.functions, host.stores.manual) { _, _ -> } }
            GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
                CompositionLocalProvider(LocalLang provides nl, LocalNativeNav provides NativeNav({ _, _ -> }, {}), LocalNoGarmin provides env) {
                    FunctionsPage(host.stores, { _, _ -> }, {})
                }
            }
        }
    }

    /** Everything the switch's node says: its own description, its text and its children's (a row with its own description clears them). */
    private fun spoken(n: SemanticsNode): String =
        listOfNotNull(
            n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" "),
            n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text },
        ).plus(n.children.map { spoken(it) }).joinToString(" ")
    private fun ComposeUiTest.switchSays() = spoken(onNodeWithTag(FunctionsTags.PLANNING, useUnmergedTree = true).fetchSemanticsNode())
    private val planningOn = nl.planning["planning.on"]

    @Test
    fun `a paused plan has only the pause line as the switch's own line and Weer sturen right under the switch`() = runDesktopComposeUiTest(393, 1800) {
        page(mapOf("/api/functions" to paused))
        waitUntil(timeoutMillis = 10_000) { tagged(FunctionsTags.RESUME) }
        waitForIdle()
        val says = switchSays()
        assertTrue(says.contains(m["planning.paused"]), "the switch's description is the pause line: $says")
        assertFalse(says.contains(planningOn), "planning.on does not stand above or beside it: $says")
        assertEquals(m["planning.resume"], textOf(FunctionsTags.RESUME).trim())
        assertEquals(1, onAllNodesWithText(m["planning.paused"], useUnmergedTree = true).fetchSemanticsNodes().size, "the pause line is drawn once: the switch carries it, no second line of its own")
        assertTrue(top(FunctionsTags.PLANNING) < top(FunctionsTags.RESUME), "Weer sturen is under the switch")
        assertTrue(top(FunctionsTags.RESUME) < top(FunctionsTags.ROW_PREFIX + "food"), "and above Eten")
    }

    @Test
    fun `a plan that is not paused has no pause row and says planning on`() = runDesktopComposeUiTest(393, 1800) {
        page(mapOf("/api/functions" to yes))
        waitUntil(timeoutMillis = 10_000) { tagged(FunctionsTags.PLANNING) }
        waitForIdle()
        assertFalse(tagged(FunctionsTags.RESUME))
        val says = switchSays()
        assertTrue(says.contains(planningOn) && !says.contains(m["planning.paused"]), says)
    }

    @Test
    fun `with Weekplan off the pause row is hidden too`() = runDesktopComposeUiTest(393, 1800) {
        page(mapOf("/api/functions" to pausedButWeekOff))
        waitUntil(timeoutMillis = 10_000) { tagged(FunctionsTags.ROW_PREFIX + "week") }
        waitForIdle()
        assertFalse(tagged(FunctionsTags.RESUME))
        assertFalse(tagged(FunctionsTags.PLANNING))
    }

    @Test
    fun `Weer sturen saves once with on true and says when it comes back`() = runDesktopComposeUiTest(393, 1800) {
        val writes = mutableListOf<String>()
        page(mapOf("/api/functions" to paused, "PUT /api/functions/planning" to yes), writes)
        waitUntil(timeoutMillis = 10_000) { tagged(FunctionsTags.RESUME) }
        onNodeWithTag(FunctionsTags.RESUME, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(FunctionsTags.RESULT) }
        assertEquals(listOf("PUT /api/functions/planning {\"on\":true}"), puts(writes))
        assertEquals(m["planning.resumed"], textOf(FunctionsTags.RESULT))
        waitForIdle()
        assertFalse(tagged(FunctionsTags.RESUME), "the server's next answer says it is no longer paused")
        val says = switchSays()
        assertTrue(says.contains(planningOn) && !says.contains(m["planning.paused"]), "planning.on is back, with the result line under it: $says")
    }

    @Test
    fun `a failed Weer sturen says so with Opnieuw and the pause line stays`() = runDesktopComposeUiTest(393, 1800) {
        val writes = mutableListOf<String>()
        val routes = mutableMapOf("/api/functions" to paused, "PUT /api/functions/planning" to "500 {\"code\":\"BOOM\"}")
        page(routes, writes)
        waitUntil(timeoutMillis = 10_000) { tagged(FunctionsTags.RESUME) }
        onNodeWithTag(FunctionsTags.RESUME, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(FunctionsTags.RESULT) }
        assertTrue(textOf(FunctionsTags.RESULT).contains(nl.onboarding["fn.saveFailed"]), textOf(FunctionsTags.RESULT))
        assertTrue(tagged(FunctionsTags.RESUME) && switchSays().contains(m["planning.paused"]), "nothing was saved: still paused")
        routes["PUT /api/functions/planning"] = yes
        onNodeWithText(nl.onboarding["fn.retry"], useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { textOf(FunctionsTags.RESULT) == m["planning.resumed"] }
        assertEquals(2, puts(writes).count { it == "PUT /api/functions/planning {\"on\":true}" }, "Opnieuw is Weer sturen again")
    }

    @Test
    fun `the result line keeps the plain space in rond 18 00 at the largest text and the glued one at the usual size`() {
        val ask = read("adr51-functions-planning-ask")
        val nbsp = "${Char(0xA0)}"
        for (ax in listOf(true, false)) {
            runDesktopComposeUiTest(393, 6000) {
                page(mapOf("/api/functions" to ask, "PUT /api/functions/planning" to yes), a11y = if (ax) PlatformA11y.Ax5 else null)
                waitUntil(timeoutMillis = 10_000) { tagged(FunctionsTags.PLANNING) }
                onNodeWithTag(FunctionsTags.PLANNING, useUnmergedTree = true).performClick()
                waitUntil(timeoutMillis = 10_000) { tagged(FunctionsTags.RESULT) }
                val line = textOf(FunctionsTags.RESULT)
                // 2027-01-12 is a Tuesday: the first proposal is "zondag rond 18:00".
                assertTrue(line.contains("rond"), line)
                assertEquals(!ax, line.contains(nbsp), "AX=$ax: the no-break space is for the usual size only: $line")
            }
        }
    }

    @Test
    fun `at the largest text Weer sturen stands under the switch that carries the pause line`() = runDesktopComposeUiTest(393, 6000) {
        page(mapOf("/api/functions" to paused), a11y = PlatformA11y.Ax5)
        waitUntil(timeoutMillis = 10_000) { tagged(FunctionsTags.RESUME) }
        waitForIdle()
        val switch = onNodeWithTag(FunctionsTags.PLANNING, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val button = onNodeWithTag(FunctionsTags.RESUME, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue(button.top >= switch.bottom, "AX5: the button is under the whole switch row, not inside it")
        assertTrue(switchSays().contains(m["planning.paused"]), "AX5: the switch's description is the pause line")
    }
}
