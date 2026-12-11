package dev.garmincoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.food
import dev.garmincoach.mobile.i18n.plan
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.ui.screens.days.VerloopScreen
import dev.garmincoach.mobile.ui.screens.days.VerloopTags
import dev.garmincoach.mobile.ui.screens.food.TargetNav
import dev.garmincoach.mobile.ui.screens.food.TargetScreen
import dev.garmincoach.mobile.ui.screens.food.TargetTags
import dev.garmincoach.mobile.ui.screens.settings.ProfileFormRoute
import dev.garmincoach.mobile.ui.screens.today.WeightPage
import dev.garmincoach.mobile.ui.screens.today.WeightTags
import dev.garmincoach.mobile.ui.snapshot.Snapshots
import dev.garmincoach.mobile.ui.theme.GcTheme
import dev.garmincoach.mobile.ui.theme.PlatformA11y
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The app part of the persona user test (docs/user-tests/2026-12-02-persona-test-decisions.md): UX2 the notes hint and `target.medical`
 * (only with a deficit), UX4 the Gewicht footnote with and without data, UX7 Verloop at accessibility sizes. Synthetic fixtures of :shared.
 */
@OptIn(ExperimentalTestApi::class)
class PersonaUxTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()

    @Composable
    private fun Host(routes: Map<String, String>, a11y: PlatformA11y? = null, content: @Composable (AppHost, GarminCoachApi) -> Unit) {
        val scope = rememberCoroutineScope()
        val pair = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 }) to api
        }
        GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides NativeNav({ _, _ -> }, {})) { content(pair.first, pair.second) }
        }
    }

    private fun SemanticsNodeInteractionsProvider.has(text: String) = onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun SemanticsNodeInteractionsProvider.tagged(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes()

    private fun targetDay(deficit: Int) = read("food-day").replace("\"deficitKcal\": 550", "\"deficitKcal\": $deficit")

    @Test
    fun `Dagdoel shows the medical line under the pace row when the target has a deficit`() = runDesktopComposeUiTest(393, 2400) {
        setContent { Host(mapOf("/api/food" to targetDay(550))) { h, _ -> TargetScreen(h.stores.food, h.stores.coach, h.stores.plan, TargetNav({}, {})) } }
        waitUntil(timeoutMillis = 10_000) { has(Lang.NL.food["target.how"]) }
        waitForIdle()
        assertEquals(1, tagged(TargetTags.MEDICAL).size, "the medical line is shown")
        assertTrue(has(Lang.NL.food["target.medical"]))
    }

    @Test
    fun `Dagdoel hides the medical line when the target has no deficit`() = runDesktopComposeUiTest(393, 2400) {
        setContent { Host(mapOf("/api/food" to targetDay(0))) { h, _ -> TargetScreen(h.stores.food, h.stores.coach, h.stores.plan, TargetNav({}, {})) } }
        // A LOSE target with no deficit is a reached goal (F23): its how-line is the HOLD one.
        waitUntil(timeoutMillis = 10_000) { has(Lang.NL.food["target.how.HOLD"]) }
        waitForIdle()
        assertTrue(has(Lang.NL.food["target.paceLink"]), "the page is drawn")
        assertEquals(0, tagged(TargetTags.MEDICAL).size, "no medical line without a deficit")
        assertFalse(has(Lang.NL.food["target.medical"]))
    }

    @Test
    fun `the profile form says under Verder nog what the field is for`() = runDesktopComposeUiTest(393, 1400) {
        setContent {
            Host(emptyMap()) { h, _ ->
                androidx.compose.runtime.LaunchedEffect(h) { h.stores.coach.profile.reload() }
                ProfileFormRoute(h.stores.coach, h.stores.plan, onClose = {}, focus = null)
            }
        }
        waitUntil(timeoutMillis = 10_000) { has(Lang.NL.plan["profile.notesHint"]) }
        assertTrue(has(Lang.NL.plan["profile.notesHint"]), "the hint under the field")
        // The hint is the description of the "Verder nog" field itself (not only a loose text beside it).
        val field = onAllNodes(hasContentDescription(Lang.NL.plan["profile.notes"]), useUnmergedTree = true).fetchSemanticsNodes().single()
        assertEquals(Lang.NL.plan["profile.notesHint"], field.config.getOrNull(SemanticsProperties.StateDescription))
    }

    @Test
    fun `the Gewicht page footnote says where the weight comes from with data`() = runDesktopComposeUiTest(393, 2400) {
        setContent { Host(emptyMap()) { h, _ -> WeightPage(h.stores.plan, h.stores.food, h.stores.coach, {}) } }
        waitUntil(timeoutMillis = 10_000) { has("Je gewicht daalt") }
        assertEquals(1, tagged(WeightTags.SOURCE).size)
        assertTrue(has(Lang.NL.plan["weight.source"]))
        assertFalse(has(Lang.NL.plan["weight.none"]))
    }

    @Test
    fun `the Gewicht page footnote is there without weigh-ins and the empty line names Garmin Connect`() = runDesktopComposeUiTest(393, 2400) {
        setContent { Host(mapOf("/api/weight" to """{"points":[]}""")) { h, _ -> WeightPage(h.stores.plan, h.stores.food, h.stores.coach, {}) } }
        waitUntil(timeoutMillis = 10_000) { has(Lang.NL.plan["weight.none"]) }
        assertEquals("Nog geen weegmomenten in Garmin Connect.", Lang.NL.plan["weight.none"])
        assertEquals(1, tagged(WeightTags.SOURCE).size, "the footnote stays without data")
        assertTrue(has(Lang.NL.plan["weight.source"]))
    }

    // ---- UX7: Verloop at accessibility sizes ----

    private fun lines(r: TextLayoutResult) = (0 until r.lineCount).map { i -> r.layoutInput.text.text.substring(r.getLineStart(i), r.getLineEnd(i)) }

    private fun verloop(a11y: PlatformA11y, check: androidx.compose.ui.test.ComposeUiTest.() -> Unit) = runDesktopComposeUiTest(393, 6000) {
        setContent {
            Host(emptyMap(), a11y) { h, api -> VerloopScreen(h.stores.today, api, regular = false, onSettings = {}, onOpenDay = {}) }
        }
        waitUntil(timeoutMillis = 10_000) { tagged(VerloopTags.THEN).isNotEmpty() }
        waitForIdle()
        check()
    }

    private fun androidx.compose.ui.test.ComposeUiTest.layouts(tag: String): List<TextLayoutResult> = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().mapNotNull { n ->
        val out = mutableListOf<TextLayoutResult>()
        n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
        out.firstOrNull()
    }

    private fun valuesStayOnOneLine(a11y: PlatformA11y) = verloop(a11y) {
        val values = layouts(VerloopTags.THEN) + layouts(VerloopTags.NOW)
        assertTrue(values.size >= 2, "then and now values were laid out")
        values.forEach { r -> assertEquals(1, r.lineCount, "a then/now value is one line at $a11y: ${lines(r)}") }
        // The week verdict word sits under its title (not squeezed at the right end): it starts at the row's left edge.
        val verdict = tagged(VerloopTags.WEEK_VERDICT)
        assertTrue(verdict.isNotEmpty(), "the fixture shows a week verdict word at $a11y")
        assertTrue(verdict.all { it.boundsInRoot.left / density.density < 80f }, "the verdict word is under the title at $a11y")
    }

    @Test
    fun `Verloop then and now values stay on one line at AX3`() = valuesStayOnOneLine(PlatformA11y.Ax3)

    @Test
    fun `Verloop then and now values stay on one line at AX5`() = valuesStayOnOneLine(PlatformA11y.Ax5)

    @Test
    fun `Verloop at the default size keeps the values beside the track`() = runDesktopComposeUiTest(393, 2400) {
        setContent { Host(emptyMap()) { h, api -> VerloopScreen(h.stores.today, api, regular = false, onSettings = {}, onOpenDay = {}) } }
        waitUntil(timeoutMillis = 10_000) { tagged(VerloopTags.THEN).isNotEmpty() }
        waitForIdle()
        val then = tagged(VerloopTags.THEN).first()
        val now = tagged(VerloopTags.NOW).first()
        assertEquals(then.boundsInRoot.center.y.toInt() / 4, now.boundsInRoot.center.y.toInt() / 4, "then and now share a line at the default size")
        assertTrue(now.boundsInRoot.left > then.boundsInRoot.right + 40f, "the track sits between them")
    }
}
