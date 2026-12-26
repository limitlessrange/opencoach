package dev.opencoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.GarminMode
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.food
import dev.opencoach.mobile.i18n.noGarmin
import dev.opencoach.mobile.i18n.onboarding
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.i18n.v3
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.text.NoGarminText
import dev.opencoach.mobile.text.PlanText
import dev.opencoach.mobile.ui.screens.days.VerloopScreen
import dev.opencoach.mobile.ui.screens.days.VerloopTags
import dev.opencoach.mobile.ui.screens.today.ManualWeightTags
import dev.opencoach.mobile.ui.screens.today.TodayScreen
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.screens.today.WeightPage
import dev.opencoach.mobile.ui.screens.today.WeightTags
import dev.opencoach.mobile.ui.screens.workouts.ManualWorkoutGroup
import dev.opencoach.mobile.ui.screens.workouts.ManualWorkoutPage
import dev.opencoach.mobile.ui.screens.workouts.ManualWorkoutTags
import dev.opencoach.mobile.ui.screens.workouts.WorkoutsScreen
import dev.opencoach.mobile.ui.snapshot.FlipRoutes
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** ADR 0033 O3 fix round 2 (docs/design/onboarding/o3-fixes-2.md): the app items A1-A10 and the app side of C1-C10. */
@OptIn(ExperimentalTestApi::class)
class NoGarminFix2UiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val nl = Lang.NL.noGarmin
    private val none get() = mapOf("/api/functions" to read("adr33-functions-none"))
    private val connected get() = mapOf("/api/functions" to read("adr33-functions-connected-evidence"))
    private val noGarminRows = """{"workouts":[],"nextBefore":null,"types":[]}"""

    @Composable
    private fun Host(
        routes: Map<String, String>, status: String = "adr33-status-checkin-none",
        gates: Map<String, CompletableDeferred<Unit>> = emptyMap(), a11y: PlatformA11y? = null,
        content: @Composable (AppHost, NoGarminEnv) -> Unit,
    ) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient(status, routes = routes, gates = gates))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-05" }, minuteOfDay = { 12 * 60 })
        }
        val env = remember(host) { NoGarminEnv(host.stores.functions, host.stores.manual) { _, _ -> } }
        GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides NativeNav({ _, _ -> }, {}), LocalNoGarmin provides env) { content(host, env) }
        }
    }

    private fun SemanticsNodeInteractionsProvider.seen(text: String) =
        onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun SemanticsNodeInteractionsProvider.tagged(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes()

    private fun SemanticsNodeInteractionsProvider.top(tag: String): Float = tagged(tag).first().boundsInRoot.top

    // ---- Vandaag: C1 (E43), A6 ----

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
    fun `an answered check-in on a CHECKIN call is only the door Check-in aanpassen`() = runDesktopComposeUiTest(393, 2400) {
        today("adr33-status-checkin-energy4", none)
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.STAIR).isNotEmpty() && tagged(TodayTags.CHECKIN_EDIT).isNotEmpty() }
        waitForIdle()
        assertTrue(seen(nl["nog.checkin.edit"]))
        // No "Meegenomen:" sentence and no "Je advies blijft …" in the card.
        assertFalse(seen(Lang.NL.v3.counted))
        assertFalse(seen("je advies blijft"))
    }

    @Test
    fun `under the verdict the honest line comes before the rest note`() = runDesktopComposeUiTest(393, 3000) {
        today("adr33-status-checkin-pain-bad", none)
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.HONEST).isNotEmpty() && tagged(TodayTags.NOTE_LINE).isNotEmpty() }
        assertTrue(top(TodayTags.HONEST) < top(TodayTags.NOTE_LINE), "because -> nog.honest -> rest note")
    }

    // ---- Verloop: A1, A9, C3 ----

    private val manualWeekStatus: String by lazy {
        val json = Json { ignoreUnknownKeys = true }
        val base = json.parseToJsonElement(read("adr33-status-checkin-none")) as kotlinx.serialization.json.JsonObject
        val weeks = base.getValue("weeks") as kotlinx.serialization.json.JsonArray
        val week = json.parseToJsonElement(read("adr33-verloop-week-manual-run"))
        kotlinx.serialization.json.JsonObject(base + ("weeks" to kotlinx.serialization.json.JsonArray(weeks.dropLast(1) + week))).toString()
    }

    @Composable
    private fun Verloop(h: AppHost) = VerloopScreen(h.stores.today, h.stores.api, regular = false, onSettings = {}, onOpenDay = {}, onOpenInsights = {})

    @Test
    fun `the NONE Verloop lede is an accessible heading with nog verloop`() = runDesktopComposeUiTest(393, 2400) {
        setContent { Host(none + ("/api/status" to manualWeekStatus)) { h, _ -> Verloop(h) } }
        waitUntil(timeoutMillis = 10_000) { tagged(VerloopTags.LEDE).isNotEmpty() && seen(nl["nog.verloop"]) }
        val lede = tagged(VerloopTags.LEDE).single()
        assertTrue(lede.config.getOrNull(SemanticsProperties.Heading) != null, "an accessible heading")
        assertEquals(listOf(nl["nog.verloop"]), lede.config.getOrNull(SemanticsProperties.Text)?.map { it.text })
    }

    @Test
    fun `a NONE week without a manual session says Geen trainingen ingevoerd`() = runDesktopComposeUiTest(393, 2400) {
        setContent { Host(none + ("/api/status" to manualWeekStatus)) { h, _ -> Verloop(h) } }
        waitUntil(timeoutMillis = 10_000) { tagged(VerloopTags.WEEK).size == 4 }
        val spoken = tagged(VerloopTags.WEEK).map { it.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString().orEmpty() }
        // The current week has its run; the three others are empty and say so (the row is one spoken node, its line in it).
        assertEquals(3, spoken.count { it.endsWith(nl["nog.week.empty"]) }, spoken.toString())
    }

    @Test
    fun `a GARMIN call draws Verloop while the mode is still read`() = runDesktopComposeUiTest(393, 2400) {
        val gate = CompletableDeferred<Unit>()
        setContent { Host(emptyMap(), status = "adr-t4-morning-healing", gates = mapOf("/api/functions" to gate)) { h, _ -> Verloop(h) } }
        waitUntil(timeoutMillis = 10_000) { tagged(VerloopTags.WEEK).isNotEmpty() }
        assertFalse(gate.isCompleted)
        gate.complete(Unit)
    }

    @Test
    fun `a CHECKIN call holds Verloop until the mode is read`() = runDesktopComposeUiTest(393, 2400) {
        val gate = CompletableDeferred<Unit>()
        var host: AppHost? = null
        setContent { Host(none + ("/api/status" to manualWeekStatus), gates = mapOf("/api/functions" to gate)) { h, _ -> host = h; Verloop(h) } }
        waitUntil(timeoutMillis = 10_000) { host?.stores?.today?.status?.state?.value is dev.opencoach.mobile.state.LoadState.Data }
        waitForIdle()
        assertTrue(tagged(VerloopTags.WEEK).isEmpty(), "no CONNECTED Verloop flashes before the mode is known")
        gate.complete(Unit)
        waitUntil(timeoutMillis = 10_000) { tagged(VerloopTags.WEEK).isNotEmpty() && seen(nl["nog.verloop"]) }
    }

    // ---- Gewicht: A7, C9, C2, C5 ----

    private val manualWeights get() = read("adr33-weight-manual-points").replace("\"source\" : \"GARMIN\"", "\"source\" : \"MANUAL\"")

    @Composable
    private fun Weight(h: AppHost) = WeightPage(h.stores.plan, h.stores.food, h.stores.coach) { }

    @Test
    fun `after a weigh-in 409 and the re-read the form is gone and the Garmin line shows`() = runDesktopComposeUiTest(393, 2400) {
        val put = "PUT /api/weight/manual/2026-12-05"
        val routes = FlipRoutes(
            before = none + ("/api/weight" to manualWeights) + (put to "409 {\"code\":\"GARMIN_CONNECTED\"}"),
            after = connected + ("/api/weight" to manualWeights.replace("\"canEnter\" : true", "\"canEnter\" : false")),
            trigger = put,
        )
        setContent { Host(routes) { h, _ -> Weight(h) } }
        waitUntil(timeoutMillis = 10_000) { tagged(ManualWeightTags.KG).isNotEmpty() }
        onAllNodes(hasSetTextAction() and hasAnyAncestor(hasTestTag(ManualWeightTags.KG)), useUnmergedTree = true).onFirst().performTextInput("81,4")
        onAllNodesWithTag(ManualWeightTags.SAVE, useUnmergedTree = true).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(ManualWeightTags.FORM).isEmpty() && tagged(ManualWeightTags.FROM_GARMIN).isNotEmpty() }
        assertTrue(seen(nl["nog.weight.fromGarmin"]))
        assertTrue(seen(Lang.NL.onboarding["fn.error.GARMIN_CONNECTED"]), "the 409 line stays until the person leaves")
    }

    @Test
    fun `while the weight loads the page names no source`() = runDesktopComposeUiTest(393, 2400) {
        val gate = CompletableDeferred<Unit>()
        setContent { Host(connected, gates = mapOf("/api/weight" to gate)) { h, _ -> Weight(h) } }
        waitUntil(timeoutMillis = 10_000) { seen(Lang.NL.food["profile.pace"]) }
        waitForIdle()
        assertTrue(tagged(WeightTags.SOURCE).isEmpty())
        assertFalse(seen(Lang.NL.plan["weight.source"]))
        gate.complete(Unit)
        waitUntil(timeoutMillis = 10_000) { tagged(WeightTags.SOURCE).isNotEmpty() }
    }

    private fun history(source: String, expenditure: (Int) -> Int, target: Int = 2140): String {
        val days = (22..34).map { i ->
            val date = if (i <= 30) "2026-11-$i" else "2026-12-0${i - 30}"
            """{"date":"$date","intakeKcal":${1900 + (i % 4) * 90},"complete":true,"weightAvg7Kg":${81.0 + (34 - i) * 0.05},"expenditureKcal":${expenditure(i)},"source":"$source","targetKcal":$target}"""
        }
        return """{"days":[${days.joinToString(",")}]}"""
    }

    private fun ComposeUiTest.chart(routes: Map<String, String>, world: Map<String, String> = none) {
        setContent { Host(world + ("/api/weight" to manualWeights) + routes) { h, _ -> Weight(h) } }
        waitUntil(timeoutMillis = 10_000) { seen(Lang.NL.food["target.history.keyTarget"]) }
        waitForIdle()
    }

    @Test
    fun `a BODY expenditure line is keyed as estimated`() = runDesktopComposeUiTest(393, 2400) {
        chart(mapOf("/api/food/target/history" to history("BODY", { 2300 })))
        assertTrue(seen(Lang.NL.food["target.history.keyExpenditure.BODY"]))
        assertTrue(seen(Lang.NL.food["target.history.expenditure.BODY"].substringBefore(" {")))
        assertFalse(seen(Lang.NL.food["target.expenditure.BODY"]), "never the long ledger sentence in the key")
    }

    @Test
    fun `a BODY expenditure line equal to the target is neither drawn nor keyed`() = runDesktopComposeUiTest(393, 2400) {
        chart(mapOf("/api/food/target/history" to history("BODY", { 2138 })))
        assertFalse(seen(Lang.NL.food["target.history.keyExpenditure.BODY"]))
        assertFalse(seen(Lang.NL.food["target.history.expenditure.BODY"].substringBefore(" {")))
    }

    @Test
    fun `with a Garmin a line equal to the target is still drawn`() = runDesktopComposeUiTest(393, 2400) {
        chart(mapOf("/api/food/target/history" to history("GARMIN", { 2138 })), world = connected)
        assertTrue(seen(Lang.NL.food["target.history.keyExpenditure"]))
    }

    @Test
    fun `without a Garmin a learned ADAPTIVE expenditure is still drawn`() = runDesktopComposeUiTest(393, 2400) {
        chart(mapOf("/api/food/target/history" to history("ADAPTIVE", { i -> 2500 + i })))
        assertTrue(seen(Lang.NL.food["target.history.keyExpenditure"]))
        assertTrue(seen(Lang.NL.food["target.history.expenditure"].substringBefore(" {")))
    }

    // ---- Trainingen: C10, A2, A10 ----

    @Test
    fun `the manual empty line waits for the Garmin list`() = runDesktopComposeUiTest(393, 2400) {
        val gate = CompletableDeferred<Unit>()
        setContent {
            Host(none + ("/api/workouts" to noGarminRows) + ("/api/workouts/manual" to "{\"workouts\":[]}"), gates = mapOf("/api/workouts" to gate)) { h, _ ->
                WorkoutsScreen(h.stores.workouts, h.stores.api, h.stores.strength)
            }
        }
        waitUntil(timeoutMillis = 10_000) { seen(nl["nog.workout.add"]) && seen(nl["nog.workouts.lede"]) }
        waitForIdle()
        assertTrue(tagged(ManualWorkoutTags.EMPTY).isEmpty(), "E39: kept Garmin rows may still follow")
        gate.complete(Unit)
        waitUntil(timeoutMillis = 10_000) { tagged(ManualWorkoutTags.EMPTY).isNotEmpty() }
    }

    private val list get() = none + ("/api/workouts/manual" to read("adr33-manual-workouts-list"))

    @Test
    fun `at an accessibility size a manual row stacks its parts one a line`() = runDesktopComposeUiTest(393, 4000) {
        // CONNECTED: the rows open nothing, so their text stays in the tree (a row that opens is one spoken Button node).
        setContent { Host(list, a11y = PlatformA11y.Ax5) { h, env -> h.stores.manual.workouts.reload(); ManualWorkoutGroup(env, GarminMode.CONNECTED) } }
        waitUntil(timeoutMillis = 10_000) { tagged(ManualWorkoutTags.ROW).isNotEmpty() }
        waitForIdle()
        val first = Json { ignoreUnknownKeys = true }.decodeFromString<dev.opencoach.mobile.api.ManualWorkoutList>(read("adr33-manual-workouts-list")).workouts.first()
        val row = NoGarminText.workoutRow(first, Lang.NL)
        assertTrue(onAllNodes(hasText(row.stacked), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(), "the parts one a line")
        assertTrue(onAllNodes(hasText(row.meta), useUnmergedTree = true).fetchSemanticsNodes().isEmpty(), "not the one-line meta")
    }

    @Test
    fun `a manual row uses the list's own chevron and no text glyph`() = runDesktopComposeUiTest(393, 2400) {
        setContent { Host(list) { h, env -> h.stores.manual.workouts.reload(); ManualWorkoutGroup(env, GarminMode.NONE) } }
        waitUntil(timeoutMillis = 10_000) { tagged(ManualWorkoutTags.ROW).isNotEmpty() }
        waitForIdle()
        assertTrue(onAllNodesWithText("›", useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        // One Button node per row, spoken as the row (GcListItem's grammar, as the Garmin rows).
        val node = tagged(ManualWorkoutTags.ROW).first()
        assertTrue(node.config.getOrNull(SemanticsProperties.ContentDescription)?.single().orEmpty().endsWith(nl["nog.workout.manual"]))
    }

    // ---- the workout sheet: A4, A3 ----

    private fun SemanticsNodeInteractionsProvider.segment(label: String) =
        onAllNodesWithText(label).fetchSemanticsNodes().first().boundsInRoot

    /** #320: one option a row (accessibility sizes), and both lists stand on the leading edge, as the form's other words do. */
    @Test
    fun `at an accessibility size the kinds and Hoe zwaar was het stand on the leading edge`() = runDesktopComposeUiTest(393, 4000) {
        setContent { Host(none, a11y = PlatformA11y.Ax5) { _, env -> ManualWorkoutPage(env, "new") {} } }
        waitUntil(timeoutMillis = 10_000) { tagged(ManualWorkoutTags.KIND).isNotEmpty() }
        waitForIdle()
        fun word(text: String) = onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().first()
        // each word is as wide as its row, so what counts is where its first letter stands
        fun ink(text: String): Float = word(text).let { node ->
            val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            node.config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
            node.positionInRoot.x + layouts.single().getLineLeft(0)
        }
        val left = ink("Kracht")
        for (text in listOf("Yoga", "Anders", "Rustig", "Zwaar")) assertEquals(left, ink(text), 1f, text)
        assertTrue(left < 60f, "on the leading edge: $left")
    }

    @Test
    fun `the nine kinds are two a row and Anders is as wide as the others`() = runDesktopComposeUiTest(393, 2400) {
        setContent { Host(none) { _, env -> ManualWorkoutPage(env, "new") {} } }
        waitUntil(timeoutMillis = 10_000) { tagged(ManualWorkoutTags.KIND).isNotEmpty() }
        waitForIdle()
        val words = NoGarminText.kinds.map { PlanText.kind(it, Lang.NL) }
        val boxes = words.map { segment(it) }
        // Contract order, two a row: 1+2, 3+4, 5+6, 7+8 share a row; each row below the one before.
        (0 until 8 step 2).forEach { i ->
            // A label that wraps in its knob ("Rekken en losmaken") makes that knob taller: a shared row is a shared middle.
            assertTrue(abs(boxes[i].center.y - boxes[i + 1].center.y) < 1f, "${words[i]} and ${words[i + 1]} share a row: ${boxes[i]} ${boxes[i + 1]}")
            assertTrue(boxes[i].left < boxes[i + 1].left)
            if (i > 0) assertTrue(boxes[i].top > boxes[i - 2].top)
        }
        val anders = boxes[8]
        assertTrue(anders.top > boxes[7].top, "Anders on its own last row")
        // #320 (owner, 2026-12-24): half the row, under the first column, never the whole row
        assertEquals(boxes[0].width, anders.width, 1f, "Anders is as wide as the others")
        assertEquals(boxes[0].left, anders.left, 1f, "Anders stands under the first column")
    }

    @Test
    fun `at an accessibility size the kinds are one a row`() = runDesktopComposeUiTest(393, 6000) {
        setContent { Host(none, a11y = PlatformA11y.Ax5) { _, env -> ManualWorkoutPage(env, "new") {} } }
        waitUntil(timeoutMillis = 10_000) { tagged(ManualWorkoutTags.KIND).isNotEmpty() }
        waitForIdle()
        val tops = NoGarminText.kinds.map { segment(PlanText.kind(it, Lang.NL)).top }
        assertEquals(tops.sorted(), tops)
        assertEquals(tops.size, tops.toSet().size, "one kind a row")
    }

    @Test
    fun `Hoe zwaar was het fits one row on a phone`() = runDesktopComposeUiTest(393, 2400) {
        setContent { Host(none) { _, env -> ManualWorkoutPage(env, "new") {} } }
        waitUntil(timeoutMillis = 10_000) { tagged(ManualWorkoutTags.KIND).isNotEmpty() }
        waitForIdle()
        val tops = NoGarminText.intensities.map { segment(PlanText.intensity(it, Lang.NL)).top }
        assertTrue(tops.all { abs(it - tops.first()) < 1f }, "three answers in one row: $tops")
    }
}
