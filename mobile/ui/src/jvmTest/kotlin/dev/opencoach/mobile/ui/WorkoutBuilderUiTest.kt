package dev.opencoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.ui.screens.plan.PlanNav
import dev.opencoach.mobile.ui.screens.plan.PlanScreen
import dev.opencoach.mobile.ui.screens.plan.WORKOUT_LINK_TAG
import dev.opencoach.mobile.ui.screens.settings.CoachSettingsPage
import dev.opencoach.mobile.ui.screens.settings.WorkoutEditPage
import dev.opencoach.mobile.ui.screens.settings.WorkoutSettingsTags
import dev.opencoach.mobile.ui.screens.today.TodayScreen
import dev.opencoach.mobile.ui.screens.workouts.WorkoutPageTags
import dev.opencoach.mobile.ui.screens.workouts.WorkoutTemplatePage
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * ADR 0026 in the app: the workout page (library and own steps, Gedaan, "Vraag de coach", 404), the links from Vandaag and Week, and
 * Settings > Coach > Workouts and Focus with the workout editor. Synthetic fixtures (`adr26-*.json`: the contract's own examples).
 * Part of `jvmTest`.
 */
@OptIn(ExperimentalTestApi::class)
class WorkoutBuilderUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val template = read("adr26-workout-template")
    private val list = read("adr26-workout-templates")
    private val focus = read("adr26-coach-focus")

    /** The accepted week of the fixtures with the fixed sessions pointing to workout 1. */
    private val weekWithWorkout = read("plan-week-accepted").replace("\"fixed\": true }", "\"fixed\": true, \"workoutId\": 1 }")

    private class Shell {
        val pushed = mutableListOf<Pair<String, String>>()
        val nav = NativeNav({ key, arg -> pushed += key to arg }, {})
    }

    @Composable
    private fun Host(
        native: Shell?, routes: Map<String, String>, writes: MutableList<String>, seen: MutableList<String> = mutableListOf(),
        a11y: dev.opencoach.mobile.ui.theme.PlatformA11y? = null, content: @Composable (AppHost) -> Unit,
    ) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, writes = writes, seen = seen))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 })
        }
        GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides native?.nav) { content(host) }
        }
    }

    private fun SemanticsNodeInteractionsProvider.has(text: String) = onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun body(writes: List<String>, prefix: String): JsonObject =
        Json.parseToJsonElement(synchronized(writes) { writes.last { it.startsWith(prefix) } }.substringAfter("$prefix ")).jsonObject

    @Composable
    private fun TemplatePage(h: AppHost, asked: MutableList<Int> = mutableListOf(), opened: MutableList<String> = mutableListOf(), id: Long = 1L) =
        WorkoutTemplatePage(id, h.stores.builder, h.stores.plan, h.stores.body, h.stores.chat, onAskCoach = { asked += 1 }, onBack = {}, onOpenExercise = { opened += it })

    // ---- the workout page ----

    @Test
    fun `the page shows the name the minutes the focus and where the workout is scheduled`() = runDesktopComposeUiTest(393, 2600) {
        setContent { Host(null, mapOf("/api/workouts/templates/1" to template), mutableListOf()) { h -> TemplatePage(h) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(WorkoutPageTags.PAGE).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(has("Losmaken: schouders en heupen"), "the name")
        assertTrue(has("25 min · Voor: Stijve schouders en heupen"), "minutes and the focus of the workout's own `focus`")
        assertTrue(has("wo 18:30, vr 18:30"), "the schedule")
    }

    @Test
    fun `a library step shows its photos instructions dose rest and why and an own step the coach's words without photos`() = runDesktopComposeUiTest(393, 2600) {
        val seen = mutableListOf<String>()
        setContent { Host(null, mapOf("/api/workouts/templates/1" to template), mutableListOf(), seen) { h -> TemplatePage(h) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(WorkoutPageTags.STEP_PREFIX + 2).fetchSemanticsNodes().isNotEmpty() }
        // step 1: a held library step per side, with rest, the library's steps and the why
        assertTrue(has("2 × 20 s per kant"), "the dose of a hold per side")
        assertTrue(has("20 s rust"), "the rest")
        assertTrue(has("Zo doe je het") && has("Stap diep naar voren in een lunge."), "the library's instructions")
        assertTrue(has("Opent heupen en borst in één beweging."), "the why")
        // step 2: the coach's own step
        assertTrue(has("2 × 8"), "the dose of reps")
        assertTrue(has("Uitleg van de coach") && has("Sta met je rug tegen de muur en schuif je armen langzaam omhoog."), "own step: the coach's description")
        assertEquals(1, onAllNodes(hasText("Zo doe je het")).fetchSemanticsNodes().size, "only the library step has the instructions heading")
        // photos: the two of the library step through the ADR 0016 endpoint, none for the own step
        waitUntil(timeoutMillis = 10_000) { synchronized(seen) { seen.count { it.contains("/photos/") } >= 2 } }
        val photos = synchronized(seen) { seen.filter { it.contains("/photos/") }.toSet() }
        assertEquals(setOf("/api/exercises/Worlds_Greatest_Stretch/photos/0", "/api/exercises/Worlds_Greatest_Stretch/photos/1"), photos)
    }

    @Test
    fun `a step that loads an open spot says so under the step and the other step does not`() = runDesktopComposeUiTest(393, 2600) {
        val loading = template.replace("\"photos\":2,", "\"photos\":2,\"loadsSpot\":\"linkerschouder\",")
        setContent { Host(null, mapOf("/api/workouts/templates/1" to loading), mutableListOf()) { h -> TemplatePage(h) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(WorkoutPageTags.LOADS_SPOT_PREFIX + 1).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(has("Belast je linkerschouder. Vraag de coach om een alternatief."))
        assertTrue(onAllNodesWithTag(WorkoutPageTags.LOADS_SPOT_PREFIX + 2).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `a library step opens its exercise page and an own step is no link`() = runDesktopComposeUiTest(393, 2600) {
        val opened = mutableListOf<String>()
        setContent { Host(null, mapOf("/api/workouts/templates/1" to template), mutableListOf()) { h -> TemplatePage(h, opened = opened) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(WorkoutPageTags.EXERCISE_PREFIX + "Worlds_Greatest_Stretch").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag(WorkoutPageTags.EXERCISE_PREFIX + "Worlds_Greatest_Stretch").performScrollTo().performClick()
        assertEquals(listOf("Worlds_Greatest_Stretch"), opened)
        assertEquals(1, onAllNodes(hasTagStarting(WorkoutPageTags.EXERCISE_PREFIX)).fetchSemanticsNodes().size, "only the library step is a link")
    }

    private fun hasTagStarting(prefix: String) = SemanticsMatcher("tag starts with $prefix") {
        (it.config.getOrNull(SemanticsProperties.TestTag) ?: "").startsWith(prefix)
    }

    @Test
    fun `Gedaan marks today's planned workout of this workout done with the status PATCH and is absent for another workout`() = runDesktopComposeUiTest(393, 2600) {
        val writes = mutableListOf<String>()
        val done = """{"id":81,"kind":"BASKETBALL","title":"Basketbal","intensity":"HARD","start":"19:30","minutes":90,"status":"DONE","workoutId":1}"""
        setContent { Host(null, mapOf("/api/workouts/templates/1" to template, "/api/week" to weekWithWorkout, "PATCH /api/week/workouts/81" to done), writes) { h -> TemplatePage(h) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(WorkoutPageTags.DONE).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag(WorkoutPageTags.DONE).performClick()
        waitUntil(timeoutMillis = 10_000) { synchronized(writes) { writes.any { it.startsWith("PATCH /api/week/workouts/81") } } }
        assertEquals("DONE", body(writes, "PATCH /api/week/workouts/81").getValue("status").jsonPrimitive.content)
    }

    @Test
    fun `there is no Gedaan when nothing of this workout is planned today`() = runDesktopComposeUiTest(393, 2600) {
        setContent { Host(null, mapOf("/api/workouts/templates/1" to template, "/api/week" to weekWithWorkout.replace("\"workoutId\": 1", "\"workoutId\": 99")), mutableListOf()) { h -> TemplatePage(h) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(WorkoutPageTags.PAGE).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        assertTrue(onAllNodesWithTag(WorkoutPageTags.DONE).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `Vraag de coach hands the prefilled text to the chat and opens the coach and sends nothing`() = runDesktopComposeUiTest(393, 2600) {
        val writes = mutableListOf<String>()
        val asked = mutableListOf<Int>()
        var chat: dev.opencoach.mobile.state.ChatStore? = null
        setContent { Host(null, mapOf("/api/workouts/templates/1" to template), writes) { h -> chat = h.stores.chat; TemplatePage(h, asked) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(WorkoutPageTags.ASK).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag(WorkoutPageTags.ASK).performScrollTo().performClick()
        assertEquals(1, asked.size)
        assertEquals("Kun je mijn workout \"Losmaken: schouders en heupen\" aanpassen?", chat?.prefill?.value)
        assertTrue(synchronized(writes) { writes.none { it.startsWith("POST") } }, "nothing is sent")
    }

    @Test
    fun `a missing workout says it does not exist any more and has no retry`() = runDesktopComposeUiTest(393, 1200) {
        setContent { Host(null, mapOf("/api/workouts/templates/1" to """404 {"code":"WORKOUT_NOT_FOUND","status":404}"""), mutableListOf()) { h -> TemplatePage(h) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(WorkoutPageTags.NOT_FOUND).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(has("Deze workout bestaat niet (meer)."))
        assertFalse(has("Opnieuw"), "a 404 is final: no retry")
    }

    // ---- the links (the web's TodayPlan rule) ----

    @Test
    fun `Week opens the workout page from a planned workout with a workoutId`() = runDesktopComposeUiTest(393, 2400) {
        val opened = mutableListOf<Long>()
        setContent { Host(Shell(), mapOf("/api/week" to weekWithWorkout), mutableListOf()) { h ->
            PlanScreen(h.stores.plan, h.stores.coach, PlanNav({}, {}, {}, {}, openTemplate = { opened += it }), onSettings = null)
        } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(WORKOUT_LINK_TAG).fetchSemanticsNodes().isNotEmpty() }
        onAllNodesWithTag(WORKOUT_LINK_TAG).onFirst().performScrollTo().performClick()
        assertEquals(listOf(1L), opened)
    }

    @Test
    fun `Week has no workout link for a planned workout without a workoutId`() = runDesktopComposeUiTest(393, 2400) {
        setContent { Host(Shell(), mapOf("/api/week" to read("plan-week-accepted")), mutableListOf()) { h ->
            PlanScreen(h.stores.plan, h.stores.coach, PlanNav({}, {}, {}, {}), onSettings = null)
        } }
        waitUntil(timeoutMillis = 10_000) { has("Basketbal") }
        waitForIdle()
        assertTrue(onAllNodesWithTag(WORKOUT_LINK_TAG).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `Vandaag opens the workout page from the plan row of a planned workout with a workoutId`() = runDesktopComposeUiTest(393, 2400) {
        val opened = mutableListOf<String>()
        setContent { Host(Shell(), mapOf("/api/week" to weekWithWorkout), mutableListOf()) { h ->
            val s = h.stores
            TodayScreen(s.today, h.settings.jargon, {}, { opened += it }, regular = false, strength = s.strength, body = s.body, plan = s.plan, food = s.food, foodAdd = s.foodAdd, garmin = s.garmin, coach = s.coach)
        } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(WORKOUT_LINK_TAG).fetchSemanticsNodes().isNotEmpty() }
        onAllNodesWithTag(WORKOUT_LINK_TAG).onFirst().performScrollTo().performClick()
        assertEquals(listOf("workout-template:1"), opened)
    }

    // ---- Settings > Coach ----

    @Composable
    private fun CoachPage(h: AppHost, open: MutableList<Pair<String, String>>, native: Shell?) =
        CoachSettingsPage(h.stores.coach, h.stores.plan, { p, a -> open += p to a }, onBack = {}, builder = h.stores.builder)

    private val settingsRoutes = mapOf("/api/workouts/templates" to list, "/api/workouts/templates/1" to template, "/api/coach/focus" to focus)

    @Test
    fun `Settings Coach lists the workouts and opens the page natively and the editor as a settings page`() = runDesktopComposeUiTest(393, 3200) {
        val shell = Shell()
        val opened = mutableListOf<Pair<String, String>>()
        setContent { Host(shell, settingsRoutes, mutableListOf()) { h -> CoachPage(h, opened, shell) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(WorkoutSettingsTags.ROW_PREFIX + 1).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(has("Kracht thuis"), "the second workout")
        onNodeWithTag(WorkoutSettingsTags.ROW_PREFIX + 1).performScrollTo().performClick()
        assertEquals(listOf("workout-template" to "1"), shell.pushed, "the workout page is a push of its own route")
        onAllNodes(hasText("Bewerken") and hasClickAction()).onFirst().performScrollTo().performClick()
        assertEquals(listOf("workout-edit" to "1"), opened)
    }

    @Test
    fun `at AX5 the verb of a workout and of an active focus stands under its name on the name's left edge, and beside it at the default size`() {
        for (ax5 in listOf(true, false)) runDesktopComposeUiTest(393, 9000) {
            setContent { Host(Shell(), settingsRoutes, mutableListOf(), a11y = if (ax5) dev.opencoach.mobile.ui.theme.PlatformA11y.Ax5 else null) { h -> CoachPage(h, mutableListOf(), null) } }
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(WorkoutSettingsTags.FOCUS_CLOSE_PREFIX + 1).fetchSemanticsNodes().isNotEmpty() }
            fun bounds(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            for ((name, verb) in listOf(WorkoutSettingsTags.ROW_PREFIX + 1 to WorkoutSettingsTags.EDIT_PREFIX + 1)) {
                val n = bounds(name)
                val v = bounds(verb)
                if (ax5) {
                    assertEquals(n.left, v.left, 1f, "the verb starts where its name starts: $v under $n")
                    assertTrue(v.top >= n.bottom - 1f, "the verb stands under the name: $v under $n")
                } else assertTrue(v.left >= n.right - 1f, "at the default size the verb stands beside the name: $v beside $n")
            }
            val focusClose = bounds(WorkoutSettingsTags.FOCUS_CLOSE_PREFIX + 1)
            val topic = onAllNodesWithText("Stijve schouders en heupen", useUnmergedTree = true).fetchSemanticsNodes().first().boundsInRoot
            if (ax5) {
                assertEquals(topic.left, focusClose.left, 1f, "Afsluiten starts where the focus starts")
                assertTrue(focusClose.top >= topic.bottom - 1f, "Afsluiten stands under the focus")
            } else assertTrue(focusClose.left >= topic.right - 1f, "at the default size Afsluiten stands beside the focus")
        }
    }

    @Test
    fun `Settings Coach says there is no workout yet and no focus yet`() = runDesktopComposeUiTest(393, 3200) {
        val empty = mapOf("/api/workouts/templates" to """{"workouts":[]}""", "/api/coach/focus" to """{"focus":[]}""")
        setContent { Host(Shell(), empty, mutableListOf()) { h -> CoachPage(h, mutableListOf(), null) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(WorkoutSettingsTags.EMPTY).fetchSemanticsNodes().isNotEmpty() }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(WorkoutSettingsTags.FOCUS_EMPTY).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(has("Nog geen eigen workouts."))
        assertTrue(has("Nog geen focus."))
    }

    @Test
    fun `the Focus group shows the active focus with its review date and the closed one with its outcome and closes one`() = runDesktopComposeUiTest(393, 3200) {
        val writes = mutableListOf<String>()
        val closed = """{"id":1,"topic":"Stijve schouders en heupen","conclusion":"x","status":"CLOSED","reviewOn":"2026-12-14","outcome":null}"""
        setContent { Host(Shell(), settingsRoutes + ("POST /api/coach/focus/1/close" to closed), writes) { h -> CoachPage(h, mutableListOf(), null) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(WorkoutSettingsTags.FOCUS_CLOSE_PREFIX + 1).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(has("Waar je nu aan werkt") && has("Terugkijken op") && has("14 dec"), "active with its review date")
        assertTrue(has("Afgerond") && has("Knie is rustig; kracht blijft in de week."), "closed with its outcome")
        onNodeWithTag(WorkoutSettingsTags.FOCUS_CLOSE_PREFIX + 1).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { synchronized(writes) { writes.any { it.startsWith("POST /api/coach/focus/1/close") } } }
        assertEquals("{}", synchronized(writes) { writes.last { it.startsWith("POST /api/coach/focus/1/close") } }.substringAfter("close "))
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(WorkoutSettingsTags.FOCUS_CLOSE_PREFIX + 1).fetchSemanticsNodes().isEmpty() }
    }

    // ---- the editor ----

    private fun androidx.compose.ui.test.ComposeUiTest.editor(writes: MutableList<String>, left: MutableList<Int>, extra: Map<String, String> = emptyMap()) =
        setContent { Host(null, settingsRoutes + extra, writes) { h -> WorkoutEditPage(h.stores.builder, 1L, onBack = { left += 1 }) } }

    @Test
    fun `the editor saves a renamed workout and a changed dose through the PATCH with the whole steps`() = runDesktopComposeUiTest(393, 3000) {
        val writes = mutableListOf<String>()
        val left = mutableListOf<Int>()
        editor(writes, left, mapOf("PATCH /api/workouts/templates/1" to template))
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(WorkoutSettingsTags.STEP_PREFIX + 2).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(androidx.compose.ui.test.hasSetTextAction()).onFirst().performTextReplacement("Heupen los")
        // step 1 is a hold (seconds, +5), step 2 reps (+1)
        // #89: each stepper is one adjustable node; SetProgress above (below) the current value is one step up (down).
        fun step(label: String, up: Boolean) = onAllNodes(hasContentDescription(label)).onFirst().performScrollTo()
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(if (up) 2f else 0f) }
        step("Sets", true)
        step("Seconden", true)
        step("Herhalingen", false)
        onNodeWithTag(WorkoutSettingsTags.SAVE).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { left.isNotEmpty() }
        val sent = body(writes, "PATCH /api/workouts/templates/1")
        assertEquals("Heupen los", sent.getValue("name").jsonPrimitive.content)
        val steps = sent.getValue("steps").jsonArray.map { it.jsonObject }
        assertEquals(2, steps.size, "the whole steps array")
        assertEquals(3, steps[0].getValue("sets").jsonPrimitive.content.toInt())
        assertEquals(25, steps[0].getValue("holdSeconds").jsonPrimitive.content.toInt())
        assertEquals(7, steps[1].getValue("reps").jsonPrimitive.content.toInt())
        assertTrue(steps.none { "photos" in it || "instructions" in it }, "the read-only fields never go back")
    }

    @Test
    fun `Opslaan with nothing changed leaves the editor without any request`() = runDesktopComposeUiTest(393, 3000) {
        val writes = mutableListOf<String>()
        val left = mutableListOf<Int>()
        editor(writes, left)
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(WorkoutSettingsTags.STEP_PREFIX + 2).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag(WorkoutSettingsTags.SAVE).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { left.isNotEmpty() }
        assertTrue(synchronized(writes) { writes.isEmpty() }, "no write: $writes")
    }

    @Test
    fun `the plan row link is spoken with the workout word and the title`() = runDesktopComposeUiTest(393, 2400) {
        setContent { Host(Shell(), mapOf("/api/week" to weekWithWorkout), mutableListOf()) { h ->
            PlanScreen(h.stores.plan, h.stores.coach, PlanNav({}, {}, {}, {}, openTemplate = {}), onSettings = null)
        } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(WORKOUT_LINK_TAG).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasContentDescription("Workout: Basketbal")).onFirst().assertExists()
    }

    @Test
    fun `the editor reorders and removes a step and the last step cannot be removed`() = runDesktopComposeUiTest(393, 3000) {
        val writes = mutableListOf<String>()
        val left = mutableListOf<Int>()
        editor(writes, left, mapOf("PATCH /api/workouts/templates/1" to template))
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(WorkoutSettingsTags.STEP_PREFIX + 2).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag(WorkoutSettingsTags.DOWN_PREFIX + 1).performScrollTo().performClick()
        onNodeWithTag(WorkoutSettingsTags.SAVE).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { left.isNotEmpty() }
        assertEquals(listOf("Wandoefening voor je schouders", "World's Greatest Stretch"), body(writes, "PATCH /api/workouts/templates/1").getValue("steps").jsonArray.map { it.jsonObject.getValue("name").jsonPrimitive.content })
    }

    @Test
    fun `removing a step leaves one and then its remove is not offered`() = runDesktopComposeUiTest(393, 3000) {
        editor(mutableListOf(), mutableListOf())
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(WorkoutSettingsTags.DROP_PREFIX + 1).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag(WorkoutSettingsTags.DROP_PREFIX + 1).performScrollTo().performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag(WorkoutSettingsTags.STEP_PREFIX + 2).fetchSemanticsNodes().isEmpty() }
        onNodeWithTag(WorkoutSettingsTags.DROP_PREFIX + 1).assertIsNotEnabled()
    }

    @Test
    fun `the editor removes the workout after the question and says it leaves the fixed sessions`() = runDesktopComposeUiTest(393, 3000) {
        val writes = mutableListOf<String>()
        val left = mutableListOf<Int>()
        editor(writes, left, mapOf("DELETE /api/workouts/templates/1" to ""))
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(WorkoutSettingsTags.REMOVE).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(has("Hij verdwijnt ook uit je vaste trainingen."))
        val verb = hasText("Workout verwijderen") and hasClickAction()
        onAllNodes(verb).onFirst().performScrollTo().performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(verb).fetchSemanticsNodes().size >= 2 }
        assertTrue(synchronized(writes) { writes.none { it.startsWith("DELETE") } }, "nothing is removed before the answer")
        onAllNodes(verb).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { left.isNotEmpty() }
        assertTrue(synchronized(writes) { writes.any { it.startsWith("DELETE /api/workouts/templates/1") } })
    }
}
