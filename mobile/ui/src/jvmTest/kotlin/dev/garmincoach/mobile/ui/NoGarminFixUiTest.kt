package dev.garmincoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.api.GarminMode
import dev.garmincoach.mobile.api.PlanIntensity
import dev.garmincoach.mobile.api.PlannedKind
import dev.garmincoach.mobile.api.PlannedWorkout
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.food
import dev.garmincoach.mobile.i18n.noGarmin
import dev.garmincoach.mobile.i18n.onboarding
import dev.garmincoach.mobile.i18n.plan
import dev.garmincoach.mobile.i18n.strength
import dev.garmincoach.mobile.i18n.v3
import dev.garmincoach.mobile.i18n.v4
import dev.garmincoach.mobile.i18n.week
import dev.garmincoach.mobile.i18n.workoutsScreen
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.state.LoadState
import dev.garmincoach.mobile.state.ManualStore
import dev.garmincoach.mobile.state.ManualWorkoutDraft
import dev.garmincoach.mobile.text.NoGarminText
import dev.garmincoach.mobile.text.PlanText
import dev.garmincoach.mobile.ui.screens.days.VerloopScreen
import dev.garmincoach.mobile.ui.screens.days.VerloopTags
import dev.garmincoach.mobile.ui.screens.plan.WorkoutRow
import dev.garmincoach.mobile.ui.screens.settings.DATE_BACK_TAG
import dev.garmincoach.mobile.ui.screens.settings.DATE_ON_TAG
import dev.garmincoach.mobile.ui.screens.today.ManualWeightTags
import dev.garmincoach.mobile.ui.screens.today.TodayScreen
import dev.garmincoach.mobile.ui.screens.today.TodayTags
import dev.garmincoach.mobile.ui.screens.today.WeightPage
import dev.garmincoach.mobile.ui.screens.workouts.ManualWorkoutGroup
import dev.garmincoach.mobile.ui.screens.workouts.ManualWorkoutPage
import dev.garmincoach.mobile.ui.screens.workouts.ManualWorkoutTags
import dev.garmincoach.mobile.ui.screens.workouts.WorkoutsScreen
import dev.garmincoach.mobile.ui.snapshot.Snapshots
import dev.garmincoach.mobile.ui.theme.GcTheme
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** ADR 0033 O3 fix round (docs/design/onboarding/o3-fixes.md): the app items A1-A13 and the app side of B1-B15. */
@OptIn(ExperimentalTestApi::class)
class NoGarminFixUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val nl = Lang.NL.noGarmin
    private val none get() = mapOf("/api/functions" to read("adr33-functions-none"))
    private val pending get() = mapOf("/api/functions" to read("adr33-functions-pending"))
    private val connected get() = mapOf("/api/functions" to read("adr33-functions-connected-evidence"))
    private val noKey = """{"state":"NOT_CONNECTED","source":null,"managedByEnvironment":false,"keySetAt":null,"expiresOn":null,"daysUntilExpiry":null,"rejectedAt":null,"rejectedReason":null}"""
    private val noGarminRows = """{"workouts":[],"nextBefore":null,"types":[]}"""

    /** What the env's `open` was asked for, as `route:arg`. */
    private val opened = mutableListOf<String>()

    @Composable
    private fun Host(
        routes: Map<String, String>, status: String = "adr33-status-checkin-none", prepare: (AppHost) -> Unit = {},
        /** false = the Compose chrome (its own Opslaan bar), true = under the SwiftUI shell. */
        native: Boolean = true,
        content: @Composable (AppHost, NoGarminEnv) -> Unit,
    ) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient(status, routes = routes))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-05" }, minuteOfDay = { 12 * 60 }).also(prepare)
        }
        val env = remember(host) { NoGarminEnv(host.stores.functions, host.stores.manual) { r, a -> opened += "$r:$a" } }
        GcTheme(regular = false, darkOverride = false) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides (if (native) NativeNav({ _, _ -> }, {}) else null), LocalNoGarmin provides env) { content(host, env) }
        }
    }

    private fun SemanticsNodeInteractionsProvider.seen(text: String) =
        onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun SemanticsNodeInteractionsProvider.tagged(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes()

    private fun SemanticsNodeInteractionsProvider.top(tag: String): Float = tagged(tag).first().boundsInRoot.top

    private fun SemanticsNodeInteractionsProvider.textTop(text: String): Float =
        onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().first().boundsInRoot.top

    // ---- Vandaag (A1, A2, A3, B5, B15) ----

    private fun ComposeUiTest.today(status: String, routes: Map<String, String>) {
        setContent {
            Host(routes, status) { h, _ ->
                val s = h.stores
                TodayScreen(
                    s.today, h.settings.jargon, {}, {}, regular = false, strength = s.strength, body = s.body, plan = s.plan, food = s.food,
                    foodAdd = s.foodAdd, garmin = s.garmin, coach = s.coach, functions = s.functions,
                )
            }
        }
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.DATE).isNotEmpty() }
    }

    @Test
    fun `a PENDING person without a key sees the key banner above the verdict`() = runDesktopComposeUiTest(393, 2400) {
        today("adr33-status-checkin-energy4", pending + ("/api/garmin/connection" to noKey))
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.BLOCKED).isNotEmpty() && tagged(TodayTags.STAIR).isNotEmpty() }
        assertTrue(top(TodayTags.BLOCKED) < top(TodayTags.STAIR), "the banner sits above the verdict")
    }

    @Test
    fun `a CHECKIN call has no Gereedheid row`() = runDesktopComposeUiTest(393, 2400) {
        today("adr33-status-checkin-energy4", none)
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.STAIR).isNotEmpty() }
        waitForIdle()
        assertFalse(seen(Lang.NL.v3.readiness))
    }

    @Test
    fun `without a Garmin Vandaag has no week door`() = runDesktopComposeUiTest(393, 2400) {
        today("adr33-status-checkin-energy4", none)
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.STAIR).isNotEmpty() && seen(Lang.NL.dict.common.nav.journal) }
        assertFalse(seen(Lang.NL.week.pageTitle))
    }

    @Test
    fun `a PENDING person keeps the week door and gets no Garmin disclosure`() = runDesktopComposeUiTest(393, 2400) {
        today("adr33-status-checkin-energy4", pending)
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.STAIR).isNotEmpty() && seen(Lang.NL.dict.common.nav.journal) }
        assertTrue(seen(Lang.NL.week.pageTitle))
        assertTrue(tagged(TodayTags.MORE).isEmpty())
    }

    @Test
    fun `without a Garmin Aan de slag comes after the check-in`() = runDesktopComposeUiTest(393, 2600) {
        today("adr33-status-checkin-none", none)
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.ENERGY).isNotEmpty() && seen(Lang.NL.plan["setup.title"]) }
        assertTrue(top(TodayTags.ENERGY) < textTop(Lang.NL.plan["setup.title"]))
    }

    // ---- Verloop (B7, E42, E32) ----

    private val manualWeekStatus: String by lazy {
        val json = Json { ignoreUnknownKeys = true }
        val base = json.parseToJsonElement(read("adr33-status-checkin-none")).let { it as kotlinx.serialization.json.JsonObject }
        val weeks = base.getValue("weeks") as kotlinx.serialization.json.JsonArray
        val week = json.parseToJsonElement(read("adr33-verloop-week-manual-run"))
        kotlinx.serialization.json.JsonObject(base + ("weeks" to kotlinx.serialization.json.JsonArray(weeks.dropLast(1) + week))).toString()
    }

    private fun ComposeUiTest.verloop(routes: Map<String, String>) {
        setContent { Host(routes + ("/api/status" to manualWeekStatus)) { h, _ -> VerloopScreen(h.stores.today, h.stores.api, regular = false, onSettings = {}, onOpenDay = {}, onOpenInsights = {}) } }
        waitUntil(timeoutMillis = 10_000) { tagged(VerloopTags.WEEK).isNotEmpty() && tagged(VerloopTags.LEDE).isNotEmpty() }
    }

    @Test
    fun `Verloop without a Garmin is the lede and the weeks with sport lines only`() = runDesktopComposeUiTest(393, 2400) {
        verloop(none)
        waitUntil(timeoutMillis = 10_000) { seen(nl["nog.verloop"]) }
        assertTrue(seen("Hardlopen"))
        assertTrue(tagged(VerloopTags.WEEK_VERDICT).isEmpty())
        assertTrue(tagged(VerloopTags.THEN).isEmpty())
        assertFalse(seen(Lang.NL.v3.slopeTitle))
        assertFalse(seen(Lang.NL.v3.perDay))
        assertFalse(seen("ochtend"))
        assertFalse(seen(Lang.NL.v3.perWeekSub))
        assertFalse(seen(Lang.NL.v4.whatWorksDoor))
        // E32: no top line (no "Bijgewerkt", no date).
        assertFalse(seen("Bijgewerkt"))
    }

    @Test
    fun `Verloop with a Garmin keeps its slope and week words`() = runDesktopComposeUiTest(393, 2400) {
        verloop(connected)
        waitUntil(timeoutMillis = 10_000) { tagged(VerloopTags.WEEK_VERDICT).isNotEmpty() }
        assertTrue(seen(Lang.NL.v3.perDay))
        assertTrue(seen(Lang.NL.v4.whatWorksDoor))
        assertFalse(seen(nl["nog.verloop"]))
    }

    // ---- Trainingen (A6, B8, B12, B13, E39) ----

    private fun ComposeUiTest.workouts(routes: Map<String, String>) {
        setContent { Host(routes) { h, _ -> WorkoutsScreen(h.stores.workouts, h.stores.api, h.stores.strength) } }
        waitUntil(timeoutMillis = 10_000) { seen(nl["nog.workout.manual"]) }
        waitForIdle()
    }

    @Test
    fun `with a Garmin and an empty Garmin list the manual group still shows`() = runDesktopComposeUiTest(393, 2400) {
        workouts(connected + ("/api/workouts" to noGarminRows) + ("/api/workouts/manual" to read("adr33-manual-workouts-list")))
        assertTrue(seen("Hardlopen"))
        assertTrue(seen(Lang.NL.workoutsScreen.emptyTitle))
    }

    @Test
    fun `a PENDING Trainingen has the manual lede and no Garmin empty line`() = runDesktopComposeUiTest(393, 2400) {
        workouts(pending + ("/api/workouts" to noGarminRows) + ("/api/workouts/manual" to "{\"workouts\":[]}"))
        assertTrue(seen(nl["nog.workouts.lede"]))
        assertFalse(seen(Lang.NL.workoutsScreen.subtitle))
        // Exact: `nog.workout.empty` starts with the same words.
        assertTrue(onAllNodesWithText(Lang.NL.workoutsScreen.emptyTitle, useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        assertTrue(seen(nl["nog.workout.empty"]))
    }

    @Test
    fun `old Garmin rows without manual ones show the group without its empty line`() = runDesktopComposeUiTest(393, 2400) {
        workouts(none + ("/api/workouts/manual" to "{\"workouts\":[]}"))
        waitUntil(timeoutMillis = 10_000) { seen("Stub walk") || seen("Wandelen") }
        assertTrue(seen(nl["nog.workout.add"]))
        assertFalse(seen(nl["nog.workout.empty"]))
    }

    private fun ComposeUiTest.strengthDoor(routes: Map<String, String>): Boolean {
        var strength: dev.garmincoach.mobile.state.StrengthStore? = null
        setContent { Host(routes + ("/api/workouts/manual" to "{\"workouts\":[]}")) { h, _ -> strength = h.stores.strength; WorkoutsScreen(h.stores.workouts, h.stores.api, h.stores.strength) } }
        waitUntil(timeoutMillis = 10_000) { seen(nl["nog.workout.manual"]) && strength?.overview?.state?.value is LoadState.Data }
        waitForIdle()
        return onAllNodesWithText(Lang.NL.strength.doorTitle, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    fun `without a Garmin and without advice or exercises there is no Kracht door`() = runDesktopComposeUiTest(393, 2400) {
        assertFalse(strengthDoor(none + ("/api/strength" to "{\"advice\":[],\"exercises\":[]}")))
    }

    @Test
    fun `without a Garmin Kracht with advice keeps its door`() = runDesktopComposeUiTest(393, 2400) {
        assertTrue(strengthDoor(none))
    }

    private val manyManual: String by lazy {
        val rows = (1..25).joinToString(",") { i ->
            val day = (5 - (i % 5)).toString().padStart(2, '0')
            """{"id":$i,"date":"2026-12-$day","kind":"RUN","title":null,"minutes":${20 + i},"intensity":"NORMAL","distanceKm":null,"planItem":null,"createdAt":"2026-12-05T09:14:03Z"}"""
        }
        """{"workouts":[$rows]}"""
    }

    @Test
    fun `the manual list shows 20 and then Toon alle`() = runDesktopComposeUiTest(393, 6000) {
        setContent { Host(none + ("/api/workouts/manual" to manyManual)) { h, env -> h.stores.manual.workouts.reload(); ManualWorkoutGroup(env, GarminMode.NONE) } }
        waitUntil(timeoutMillis = 10_000) { tagged(ManualWorkoutTags.ROW).isNotEmpty() }
        waitForIdle()
        assertEquals(20, tagged(ManualWorkoutTags.ROW).size)
        assertTrue(seen(nl.fill("nog.workout.showAll", "n" to "25")))
        onAllNodesWithTag(ManualWorkoutTags.SHOW_ALL, useUnmergedTree = true).onFirst().performClick()
        waitForIdle()
        assertEquals(25, tagged(ManualWorkoutTags.ROW).size)
        assertTrue(tagged(ManualWorkoutTags.SHOW_ALL).isEmpty())
    }

    // ---- the workout sheet (A4, A10, B9, B11) ----

    private val planDraft = ManualWorkoutDraft(kind = PlannedKind.RUN, date = "2026-12-05", minutes = "45", intensity = PlanIntensity.EASY, title = "Duurloop")

    @Test
    fun `the kind is one radio group of the nine kinds`() = runDesktopComposeUiTest(393, 2400) {
        setContent { Host(none) { _, env -> ManualWorkoutPage(env, "new") {} } }
        waitUntil(timeoutMillis = 10_000) { tagged(ManualWorkoutTags.KIND).isNotEmpty() }
        assertEquals(1, tagged(ManualWorkoutTags.KIND).size)
        NoGarminText.kinds.forEach { assertTrue(seen(PlanText.kind(it, Lang.NL)), it.name) }
    }

    @Test
    fun `the date steps stop at today`() = runDesktopComposeUiTest(393, 2400) {
        setContent { Host(none) { _, env -> ManualWorkoutPage(env, "new") {} } }
        waitUntil(timeoutMillis = 10_000) { tagged(DATE_ON_TAG).isNotEmpty() }
        assertNotNull(tagged(DATE_ON_TAG).single().config.getOrNull(SemanticsProperties.Disabled))
        assertEquals(null, tagged(DATE_BACK_TAG).single().config.getOrNull(SemanticsProperties.Disabled))
    }

    @Test
    fun `a plan item 400 says so at the top of the sheet`() = runDesktopComposeUiTest(393, 2400) {
        setContent {
            Host(
                none + ("POST /api/workouts/manual" to "400 {\"code\":\"WORKOUT_INVALID\",\"field\":\"planItem\"}"),
                prepare = { h -> h.stores.manual.beginFromPlan(ManualStore.PlanEntry(7L, planDraft, "Duurloop") {}) }, native = false,
            ) { _, env -> ManualWorkoutPage(env, "plan") {} }
        }
        waitUntil(timeoutMillis = 10_000) { seen(nl["nog.workout.save"]) }
        onAllNodesWithText(nl["nog.workout.save"], useUnmergedTree = true).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(ManualWorkoutTags.PLAN_ERROR).isNotEmpty() }
        assertTrue(top(ManualWorkoutTags.PLAN_ERROR) < top(ManualWorkoutTags.KIND))
        assertTrue(seen(nl["nog.workout.error.planItem"]))
    }

    @Test
    fun `an edit of a workout that is gone goes back with the gone line`() = runDesktopComposeUiTest(393, 2400) {
        var back = false
        var manual: ManualStore? = null
        setContent { Host(none + ("/api/workouts/manual" to read("adr33-manual-workouts-list"))) { h, env -> manual = h.stores.manual; ManualWorkoutPage(env, "99") { back = true } } }
        waitUntil(timeoutMillis = 10_000) { back }
        assertEquals("nog.workout.error.MANUAL_WORKOUT_NOT_FOUND", manual?.workoutResult?.value)
    }

    // ---- Week: Gedaan from an occurrence (B10) ----

    @Test
    fun `Gedaan on an occurrence opens the workout sheet`() = runDesktopComposeUiTest(393, 1600) {
        val occurrence = Json { ignoreUnknownKeys = true }.decodeFromString<PlannedWorkout>(
            """{"id":-81,"kind":"BASKETBALL","title":"Basketbal","intensity":"HARD","start":"19:30","minutes":90,"why":null,"status":"PLANNED","adjustedBy":[],"activityId":null,"fixed":true}""",
        )
        var manual: ManualStore? = null
        var functions: dev.garmincoach.mobile.state.FunctionsStore? = null
        setContent {
            Host(none) { h, _ ->
                manual = h.stores.manual
                functions = h.stores.functions
                LaunchedEffect(Unit) { h.stores.functions.view.reload() }
                WorkoutRow(occurrence, expanded = true, onToggle = {}, why = null, track = true, plan = h.stores.plan, onOpenStrength = {}, onOpenWorkout = {}, date = "2026-12-05")
            }
        }
        waitUntil(timeoutMillis = 10_000) { functions?.view?.state?.value is LoadState.Data && seen(Lang.NL.plan["status.DONE"]) }
        assertEquals(GarminMode.NONE, functions?.mode())
        waitForIdle()
        onAllNodesWithText(Lang.NL.plan["status.DONE"], useUnmergedTree = true).onFirst().performClick()
        waitForIdle()
        assertEquals(listOf("manual-workout:plan"), opened)
        assertEquals(-81L, manual?.planEntry?.itemId)
    }

    // ---- Gewicht (B2, B14) ----

    private fun ComposeUiTest.weight(routes: Map<String, String>) {
        setContent { Host(none + ("/api/weight" to read("adr33-weight-manual-points")) + routes) { h, _ -> WeightPage(h.stores.plan, h.stores.food, h.stores.coach) { } } }
        waitUntil(timeoutMillis = 10_000) { tagged(ManualWeightTags.LIST).isNotEmpty() && tagged(ManualWeightTags.KG).isNotEmpty() }
        waitForIdle()
    }

    @Test
    fun `deleting a weigh-in asks with the row as the message`() = runDesktopComposeUiTest(393, 2400) {
        weight(emptyMap())
        onAllNodesWithTag(ManualWeightTags.DELETE, useUnmergedTree = true).onFirst().performClick()
        waitUntil(timeoutMillis = 5_000) { seen(nl["nog.weight.deleteConfirm"]) }
        // The verb is `nog.weight.delete` on the row and on the confirm: two of them now.
        assertTrue(onAllNodesWithText(nl["nog.weight.delete"], useUnmergedTree = true).fetchSemanticsNodes().size >= 2)
    }

    @Test
    fun `a weigh-in 409 leaves the connected line on the page`() = runDesktopComposeUiTest(393, 2400) {
        weight(mapOf("PUT /api/weight/manual/2026-12-05" to "409 {\"code\":\"GARMIN_CONNECTED\"}"))
        onAllNodes(hasSetTextAction() and hasAnyAncestor(hasTestTag(ManualWeightTags.KG)), useUnmergedTree = true).onFirst().performTextInput("81,4")
        onAllNodesWithTag(ManualWeightTags.SAVE, useUnmergedTree = true).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { seen(Lang.NL.onboarding["fn.error.GARMIN_CONNECTED"]) }
        waitForIdle()
        assertTrue(seen(Lang.NL.onboarding["fn.error.GARMIN_CONNECTED"]))
    }

    // ---- E42: the Gewicht chart without a Garmin ----

    private fun ComposeUiTest.weightChart(routes: Map<String, String>) {
        weight(routes)
        waitUntil(timeoutMillis = 10_000) { seen(Lang.NL.food["target.history.keyTarget"]) }
        waitForIdle()
    }

    @Test
    fun `without a Garmin the Gewicht chart names no burned calories`() = runDesktopComposeUiTest(393, 2400) {
        // The default history has Garmin's expenditure on every day: the page itself must read the mode to hide it (also when opened from Eten).
        weightChart(emptyMap())
        assertFalse(seen(Lang.NL.food["target.history.keyExpenditure"]))
        // The end label "gem. verbrand 2.578" (the default food fixture's own target row may still name its GARMIN source: that is not the chart).
        assertFalse(seen(Lang.NL.food["target.history.expenditure"].substringBefore(" {")))
    }

    @Test
    fun `with a Garmin the Gewicht chart keeps its burned calories`() = runDesktopComposeUiTest(393, 2400) {
        weightChart(mapOf("/api/functions" to read("adr33-functions-connected-evidence")))
        assertTrue(seen(Lang.NL.food["target.history.keyExpenditure"]))
        assertTrue(seen(Lang.NL.food["target.history.expenditure"].substringBefore(" {")))
    }
}
