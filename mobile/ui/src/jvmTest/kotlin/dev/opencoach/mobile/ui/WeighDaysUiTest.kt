package dev.opencoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.text.WeighText
import dev.opencoach.mobile.ui.components.GcDayToggles
import dev.opencoach.mobile.ui.components.WORD_TICK_TAG
import dev.opencoach.mobile.ui.components.dayToggleTag
import dev.opencoach.mobile.ui.screens.plan.PlanNav
import dev.opencoach.mobile.ui.screens.plan.PlanScreen
import dev.opencoach.mobile.ui.screens.plan.WEIGH_LINE_TAG
import dev.opencoach.mobile.ui.screens.settings.CoachSettingsPage
import dev.opencoach.mobile.ui.screens.settings.PROFILE_FOCUS_WEIGH
import dev.opencoach.mobile.ui.screens.settings.PROFILE_WEIGH_TAG
import dev.opencoach.mobile.ui.screens.settings.ProfileFormRoute
import dev.opencoach.mobile.ui.screens.today.WeightPage
import dev.opencoach.mobile.ui.screens.today.WeightTags
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * ADR 0022 F25 / design D80 in the drawn screens: the picker (seven toggles, 4 + 3 grid, AX rows), the form and its deep link, the doors, the
 * Week line in every state and the bare view. Synthetic fixtures of :shared (`plan-week-weigh`, `plan-profile-weigh`). Part of `jvmTest`.
 */
@OptIn(ExperimentalTestApi::class)
class WeighDaysUiTest {
    /** The Week line's planned and done text, with their no-break spaces by code (N24). */
    private val planned = "Wegen${Char(0xA0)}· 's ochtends"
    private val done = "Wegen${Char(0xA0)}· ✓${Char(0xA0)}gewogen"
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()

    private class Shell {
        val pushed = mutableListOf<Pair<String, String>>()
        val nav = NativeNav({ key, arg -> pushed += key to arg }, {})
        val open: (String) -> Unit = { token -> nav.navigate(token.substringBefore(':'), token.substringAfter(':', "")) }
    }

    @Composable
    private fun Host(shell: Shell, routes: Map<String, String>, writes: MutableList<String>? = null, a11y: PlatformA11y? = null, regular: Boolean = false, content: @Composable (AppHost) -> Unit) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, writes = writes))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 })
        }
        GcTheme(regular = regular, darkOverride = false, a11yOverride = a11y) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides shell.nav) { content(host) }
        }
    }

    private fun SemanticsNodeInteractionsProvider.has(text: String) = onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun SemanticsNodeInteractionsProvider.count(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size
    private fun synced(writes: List<String>, prefix: String) = synchronized(writes) { writes.filter { it.startsWith(prefix) } }

    private fun SemanticsNodeInteractionsProvider.state(iso: Int) = onNodeWithTag(dayToggleTag(iso)).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ToggleableState)
    private fun SemanticsNodeInteractionsProvider.top(iso: Int) = onNodeWithTag(dayToggleTag(iso)).fetchSemanticsNode().boundsInRoot.top
    private fun SemanticsNodeInteractionsProvider.width(iso: Int) = onNodeWithTag(dayToggleTag(iso)).fetchSemanticsNode().boundsInRoot.width

    // ---- The picker in the profile form ----

    private fun ComposeUiTest.form(shell: Shell, profile: String = "plan-profile-weigh", writes: MutableList<String>? = null, a11y: PlatformA11y? = null, focus: String? = null, hostOut: ((AppHost) -> Unit)? = null) {
        setContent {
            Host(shell, mapOf("/api/coach/profile" to read(profile), "PUT /api/coach/profile" to read(profile)), writes, a11y) { h ->
                hostOut?.invoke(h)
                LaunchedEffect(h) { h.stores.coach.profile.reload(); h.stores.plan.weight.reload() }
                ProfileFormRoute(h.stores.coach, h.stores.plan, onClose = {}, focus = focus)
            }
        }
        waitUntil(timeoutMillis = 10_000) { count(PROFILE_WEIGH_TAG) > 0 }
    }

    @Test
    fun `the form shows seven toggles with the stored days ticked and the note`() = runDesktopComposeUiTest(393, 2800) {
        form(Shell())
        assertEquals(7, (1..7).count { count(dayToggleTag(it)) == 1 })
        assertEquals(listOf(1, 2, 5), (1..7).filter { state(it) == ToggleableState.On })
        assertTrue(has("Weegdagen"), "the legend")
        assertTrue(has("Op deze dagen staat Wegen in je week. Een weging telt zodra hij in Garmin Connect staat."), "the note")
        assertTrue(onAllNodes(hasContentDescription("maandag")).fetchSemanticsNodes().isNotEmpty(), "spoken with the long weekday")
        assertEquals(3, count(WORD_TICK_TAG), "each chosen cell carries the tick, never colour alone")
    }

    @Test
    fun `a profile from an older server shows no day ticked`() = runDesktopComposeUiTest(393, 2800) {
        form(Shell(), profile = "plan-profile")
        assertTrue((1..7).none { state(it) == ToggleableState.On })
    }

    @Test
    fun `the grid is four cells then three of one width and a tap moves nothing`() = runDesktopComposeUiTest(393, 2800) {
        form(Shell())
        waitForIdle()
        val tops = (1..7).map { top(it) }
        assertEquals(1, tops.take(4).toSet().size, "Ma to Do share a row: $tops")
        assertEquals(1, tops.drop(4).toSet().size, "Vr to Zo share the next row: $tops")
        assertTrue(tops[4] > tops[0], "the second row is below the first")
        val widths = (1..7).map { width(it) / density.density }
        // (393 - 2 x 20 gutter - 3 x 8 gap) / 4 = 82.25: D80 quotes 84 for a 16 pt gutter; the app's phone gutter is 20 (v4 section 4).
        assertTrue(widths.all { it in 81.5f..83.5f } && widths.max() - widths.min() <= 1.5f, "393 pt: four equal cells of about 82 pt: $widths")
        val lefts = (1..7).map { onNodeWithTag(dayToggleTag(it)).fetchSemanticsNode().boundsInRoot.left }
        // The last row keeps the cell grid: Vr under Ma, Za under Di.
        assertEquals(lefts[0], lefts[4], 0.5f)
        assertEquals(lefts[1], lefts[5], 0.5f)
        // Ticking a day widens its text, not its cell: no other cell moves.
        onNodeWithTag(dayToggleTag(3)).performScrollTo().performClick()
        waitForIdle()
        assertEquals(lefts, (1..7).map { onNodeWithTag(dayToggleTag(it)).fetchSemanticsNode().boundsInRoot.left })
        assertEquals(tops, (1..7).map { top(it) })
    }

    @Test
    fun `seven cells in one row from a field width of 600`() = runDesktopComposeUiTest(700, 400) {
        var days = listOf(1)
        setContent {
            Host(Shell(), emptyMap()) {
                GcDayToggles((1..7).map { WeighText.cell(it, Lang.NL) }, (1..7).map { WeighText.longName(it, Lang.NL) }, days.toSet(), { days = WeighText.toggle(days, it) })
            }
        }
        waitUntil(timeoutMillis = 10_000) { count(dayToggleTag(7)) > 0 }
        assertEquals(1, (1..7).map { top(it) }.toSet().size, "one row of seven")
    }

    @Test
    fun `at an accessibility size the days are seven checkbox rows with the long names`() = runDesktopComposeUiTest(393, 3200) {
        form(Shell(), a11y = PlatformA11y.Ax5)
        waitForIdle()
        val tops = (1..7).map { top(it) }
        assertEquals(tops.sorted(), tops, "stacked in week order: $tops")
        assertEquals(7, tops.toSet().size, "one row each")
        assertTrue(has("maandag") && has("zondag"), "the long names are the visible text")
        assertEquals(0, count(WORD_TICK_TAG), "no cells")
        assertEquals(listOf(1, 2, 5), (1..7).filter { state(it) == ToggleableState.On })
    }

    @Test
    fun `tapping a day and Opslaan sends the days sorted`() = runDesktopComposeUiTest(393, 2800) {
        val writes = mutableListOf<String>()
        var host: AppHost? = null
        form(Shell(), writes = writes, hostOut = { host = it })
        onNodeWithTag(dayToggleTag(3)).performScrollTo().performClick()
        waitForIdle()
        assertEquals(ToggleableState.On, state(3))
        var saved = false
        host?.stores?.coach?.saveDraft { saved = true }
        waitUntil(timeoutMillis = 10_000) { saved }
        val put = synced(writes, "PUT /api/coach/profile").single()
        assertTrue(put.contains("\"weighDays\":[1,2,3,5]"), put)
    }

    @Test
    fun `untoggling every day sends an empty list`() = runDesktopComposeUiTest(393, 2800) {
        val writes = mutableListOf<String>()
        var host: AppHost? = null
        form(Shell(), writes = writes, hostOut = { host = it })
        listOf(1, 2, 5).forEach { onNodeWithTag(dayToggleTag(it)).performScrollTo().performClick(); waitForIdle() }
        var saved = false
        host?.stores?.coach?.saveDraft { saved = true }
        waitUntil(timeoutMillis = 10_000) { saved }
        assertTrue(synced(writes, "PUT /api/coach/profile").single().contains("\"weighDays\":[]"))
    }

    @Test
    fun `the weigh days deep link opens the form with Weegdagen at the top`() {
        fun top(focus: String?): Float {
            var y = -1f
            runDesktopComposeUiTest(393, 700) {
                form(Shell(), focus = focus)
                waitForIdle()
                y = onAllNodesWithTag(PROFILE_WEIGH_TAG, useUnmergedTree = true).fetchSemanticsNodes().first().positionInRoot.y / density.density
            }
            return y
        }
        val plain = top(null)
        val focused = top(PROFILE_FOCUS_WEIGH)
        assertTrue(plain > 300f, "without a focus the form starts at Doel: $plain pt")
        assertTrue(focused in 4f..20f, "from a weigh door Weegdagen is at the top of the sheet: $focused pt")
    }

    // ---- Where it is read and the doors ----

    @Test
    fun `the coach page reads Weegdagen directly after Afvallen of aankomen`() = runDesktopComposeUiTest(393, 2400) {
        setContent {
            Host(Shell(), mapOf("/api/coach/profile" to read("plan-profile-weigh"))) { h ->
                LaunchedEffect(h) { h.stores.coach.profile.reload() }
                CoachSettingsPage(h.stores.coach, h.stores.plan, { _, _ -> }, onBack = {})
            }
        }
        waitUntil(timeoutMillis = 10_000) { has("Ma, di, vr") }
        fun y(text: String) = onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().first().positionInRoot.y
        val pace = y("Afvallen of aankomen")
        val weigh = y("Weegdagen")
        val carb = y(Lang.NL.plan["profile.sessionsPerWeek"])
        assertTrue(pace < weigh && weigh < carb, "pace $pace < weigh days $weigh < sessions $carb")
    }

    @Test
    fun `the Gewicht page has a Weegdagen door with the days that opens the form at the picker`() = runDesktopComposeUiTest(393, 2400) {
        val shell = Shell()
        setContent { Host(shell, mapOf("/api/coach/profile" to read("plan-profile-weigh"))) { h -> WeightPage(h.stores.plan, h.stores.food, h.stores.coach, shell.open) } }
        val door = hasTestTag(WeightTags.WEIGH) and hasClickAction()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(door).fetchSemanticsNodes().isNotEmpty() && has("Ma, di, vr") }
        val pace = onNodeWithTag(WeightTags.PACE).fetchSemanticsNode().boundsInRoot.top
        val weigh = onNodeWithTag(WeightTags.WEIGH).fetchSemanticsNode().boundsInRoot.top
        assertTrue(weigh > pace, "the door sits after the pace door")
        onAllNodes(door).onFirst().performScrollTo().performClick()
        assertEquals("settings" to "coach/coach-edit:weighDays", shell.pushed.last())
    }

    @Test
    fun `the Gewicht door says Geen vaste dagen when there is no plan`() = runDesktopComposeUiTest(393, 2400) {
        val shell = Shell()
        setContent { Host(shell, emptyMap()) { h -> WeightPage(h.stores.plan, h.stores.food, h.stores.coach, shell.open) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasTestTag(WeightTags.WEIGH)).fetchSemanticsNodes().isNotEmpty() && has("Geen vaste dagen") }
    }

    // ---- The Week line ----

    @Composable
    private fun Week(shell: Shell, routes: Map<String, String>, a11y: PlatformA11y? = null, regular: Boolean = false) = Host(shell, routes, null, a11y, regular) { h ->
        PlanScreen(h.stores.plan, h.stores.coach, PlanNav({}, {}, {}, {}), onSettings = null)
    }

    private fun SemanticsNodeInteractionsProvider.lines(): List<String> =
        onAllNodesWithTag(WEIGH_LINE_TAG, useUnmergedTree = true).fetchSemanticsNodes().map { n ->
            n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty()
        }

    @Test
    fun `the phone Week shows a done line today and a planned line on the future day and a missed past day only when expanded`() = runDesktopComposeUiTest(393, 3000) {
        setContent { Week(Shell(), mapOf("/api/week" to read("plan-week-weigh"))) }
        waitUntil(timeoutMillis = 10_000) { count(WEIGH_LINE_TAG) > 0 }
        waitForIdle()
        // Today (Tue) is DONE, Fri is PLANNED; Mon (missed, past) sits under "Eerder deze week" until it is opened.
        assertEquals(listOf(done, planned), lines())
        // The screen reader says "Wegen: gewogen" for the done line (no "vinkje") and "Wegen · 's ochtends" for the planned one.
        assertEquals(1, onAllNodes(hasContentDescription("Wegen: gewogen")).fetchSemanticsNodes().size)
        assertEquals(1, onAllNodes(hasContentDescription("Wegen · 's ochtends")).fetchSemanticsNodes().size)
        onAllNodes(hasContentDescription("Maandag", substring = true) and hasClickAction()).onFirst().performScrollTo().performClick()
        waitForIdle()
        assertEquals(
            listOf(planned, done, planned), lines(),
            "the missed past day reads exactly like a planned one: no status, no count",
        )
        assertFalse(lines().any { it.contains("kg") || it.contains("gemist", ignoreCase = true) }, "no weight and no miss word")
    }

    @Test
    fun `the wide ledger shows all three weigh days`() = runDesktopComposeUiTest(1180, 1700) {
        setContent { Week(Shell(), mapOf("/api/week" to read("plan-week-weigh")), regular = true) }
        waitUntil(timeoutMillis = 10_000) { count(WEIGH_LINE_TAG) > 0 }
        waitForIdle()
        assertEquals(listOf(planned, done, planned), lines())
    }

    @Test
    fun `a week from an older server has no weigh line`() = runDesktopComposeUiTest(393, 3000) {
        setContent { Week(Shell(), emptyMap()) }
        waitUntil(timeoutMillis = 10_000) { has("Wat de coach van je weet") }
        assertEquals(0, count(WEIGH_LINE_TAG))
    }

    @Test
    fun `the weigh line is the last line of the day after the meals`() = runDesktopComposeUiTest(393, 3000) {
        setContent { Week(Shell(), mapOf("/api/week" to read("plan-week-weigh"))) }
        waitUntil(timeoutMillis = 10_000) { count(WEIGH_LINE_TAG) > 0 }
        waitForIdle()
        // Today (Tue 1 dec): the workout, then Avondeten, then Wegen.
        val meal = onAllNodesWithText("Avondeten", substring = true, useUnmergedTree = true).fetchSemanticsNodes().minOf { it.positionInRoot.y }
        val first = onAllNodesWithTag(WEIGH_LINE_TAG, useUnmergedTree = true).fetchSemanticsNodes().minOf { it.positionInRoot.y }
        assertTrue(first > meal, "Wegen after the first day's meal: $first vs $meal")
    }

    private val bare = """{"week":"2026-W49","from":"2026-11-30","to":"2026-12-06","view":"NONE","accepted":null,"draft":null,
        "days":[{"date":"2026-11-30"},{"date":"2026-12-01","weighIn":"DONE"},{"date":"2026-12-02"},{"date":"2026-12-03","weighIn":"PLANNED"},{"date":"2026-12-04"},{"date":"2026-12-05"},{"date":"2026-12-06"}],
        "proposals":[],"acceptedToday":[],"coach":{"available":true,"enabled":true,"providerName":"Google Gemini"}}""".trimIndent()
    private val noCalendar = """{"secretsReady":true,"calendar":{"feeds":[]},"mealie":{"configured":true,"baseUrl":"http://mealie:9000","status":"OK","errorCode":null,"recipeCount":1,"lastFetchedAt":null},"coach":{"provider":"x","providerName":"x","available":true,"enabled":true}}"""

    @Test
    fun `with no plan and no calendar only the weigh days are drawn`() = runDesktopComposeUiTest(393, 2400) {
        setContent { Week(Shell(), mapOf("/api/week" to bare, "/api/integrations" to noCalendar)) }
        waitUntil(timeoutMillis = 10_000) { count(WEIGH_LINE_TAG) > 0 }
        waitForIdle()
        assertEquals(listOf(done, planned), lines())
        assertTrue(has("Koppel je agenda"), "the calendar offer is still there")
        assertFalse(has("Rust"), "no plan, no rest line")
        // Wed has no weigh day: its head is not drawn.
        assertFalse(has("wo 2 dec") || has("Wo 2 dec"))
    }

    @Test
    fun `with no plan and no calendar and no weigh days no day is drawn`() = runDesktopComposeUiTest(393, 2400) {
        val none = bare.replace("\"weighIn\":\"DONE\"", "\"weighIn\":null").replace("\"weighIn\":\"PLANNED\"", "\"weighIn\":null")
        setContent { Week(Shell(), mapOf("/api/week" to none, "/api/integrations" to noCalendar)) }
        waitUntil(timeoutMillis = 10_000) { has("Koppel je agenda") }
        assertEquals(0, count(WEIGH_LINE_TAG))
    }

    @Test
    fun `an unknown weigh code draws a planned line`() = runDesktopComposeUiTest(393, 2400) {
        setContent { Week(Shell(), mapOf("/api/week" to bare.replace("\"DONE\"", "\"SKIPPED\""), "/api/integrations" to noCalendar)) }
        waitUntil(timeoutMillis = 10_000) { count(WEIGH_LINE_TAG) > 0 }
        assertEquals(listOf(planned, planned), lines())
    }
}
