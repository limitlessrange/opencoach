package dev.opencoach.core.planner

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.chat.CoachChatService
import dev.opencoach.core.chat.DailyNoteService
import dev.opencoach.core.chat.FakeChatTurnStore
import dev.opencoach.core.chat.FakeCoachMessages
import dev.opencoach.core.chat.FakeDailyNotes
import dev.opencoach.core.chat.QueuedWork
import dev.opencoach.core.coach.FakeLanguageModel
import dev.opencoach.core.garmin.GarminMode
import dev.opencoach.core.json.MiniJson
import dev.opencoach.core.onboarding.ActiveFunctions
import dev.opencoach.core.onboarding.ActiveFunctionsReader
import dev.opencoach.core.onboarding.DefaultsFrom
import dev.opencoach.core.onboarding.FakeFunctionEvidence
import dev.opencoach.core.onboarding.FakeFunctionsRepository
import dev.opencoach.core.onboarding.FakeGarminModes
import dev.opencoach.core.onboarding.FunctionDefaults
import dev.opencoach.core.onboarding.StoredFunctions
import dev.opencoach.core.plan.port.MealieRecipe
import dev.opencoach.core.shared.ModelMessage
import dev.opencoach.core.shared.ModelReply
import dev.opencoach.core.shared.ModelRequest
import dev.opencoach.core.shared.ModelStatus
import dev.opencoach.core.shared.ModelStop
import dev.opencoach.core.shared.ToolCall
import dev.opencoach.core.weight.WeightService
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory

/**
 * A [PlannerContexts] of [this] world that reads the user's functions and mode like the app does. The user always has an explicit
 * `user_functions` row with [active] (a fixed state, never the live defaults of ruling E17); [mode] null leaves the context without a mode
 * reader (the functions' defaults then see CONNECTED, but with the row they are never read).
 */
internal fun PlannerWorld.scopedContexts(active: ActiveFunctions, mode: GarminMode?): PlannerContexts {
    val repo = FakeFunctionsRepository()
    repo.rows[user] = StoredFunctions(active, false, false, false, DefaultsFrom.PLAIN, clock.now, clock.now)
    val modes = FakeGarminModes(mode ?: GarminMode.CONNECTED)
    val defaults = FunctionDefaults(modes, FakeFunctionEvidence(), clock, ZONE)
    return PlannerContexts(
        sig, calendar, recipes, WeightService(FakeWeightQueries(), clock, ZONE), workouts, clock, ZONE, sessions = sessions, overrides = overrides,
        functions = ActiveFunctionsReader(repo, defaults), modes = mode?.let { modes },
    )
}

/**
 * ADR 0033 invariant I4: what leaves the server follows the switches. For each of the 8 subsets of Weekplan, Eten, Gewicht and each of
 * the 3 Garmin modes, the serialized model request of the chat, the week planner and the daily note holds none of section 3.3's keys of an
 * off function and none of the load keys without a Garmin, the chat offers no tool of an off function and answers a call to one with
 * `TOOL_OFF`. The key lists below are the oracle: written here from the ADR table, not read from the code under test.
 */
class CoachContextFunctionsTest {
    private val monday = day(0)

    private enum class Kind { CHAT, PLANNER, NOTE }

    // ---------------------------------------------------------------------------------------------- the oracle (ADR 0033 section 3.3)

    private val weekTop = listOf("sessionsThisWeek", "calendar", "rules")
    private val weekHistory = listOf("usualPerWeekOver8Weeks")
    private val weekProfile = listOf("sessionsPerWeek", "fixedSessions", "earliest", "latestEnd", "bufferMinutes")
    private val foodTop = listOf("nutrition", "recipes")
    private val foodProfile = listOf("mealSlots", "dislikes", "fixedMeals")
    private val weightTop = listOf("weight")
    private val weightProfile = listOf("weightGoalKg", "weightGoalDate", "weighDays")
    private val weekTools = listOf("get_week", "get_day", "get_free_slots", "propose_change", "set_workout_status", "request_week_draft", "schedule_workout")
    private val foodTools = listOf("get_food_day", "log_food", "edit_food", "delete_food", "search_food_products", "search_recipes", "set_fixed_meal")
    private val weightTools = listOf("get_weight_trend")

    /** Every tool the chat of the fixture offers with all on (no builder, no product search). */
    private val allOfferedTools = listOf(
        "get_week", "get_day", "get_free_slots", "search_recipes", "get_weight_trend", "propose_change", "update_profile",
        "get_food_day", "get_checkin", "get_status", "get_activities", "get_journal", "get_body", "log_food", "set_fixed_meal", "fill_checkin", "log_spot", "show_link",
        // set_feel (ADR 0025 A24) belongs to no function (ADR 0033 section 3.3 lists none for it): it is offered in every subset.
        "log_journal", "set_workout_status", "edit_food", "delete_food", "request_week_draft", "set_feel",
    )

    private val subsets = (0..7).map { ActiveFunctions(week = it and 1 != 0, food = it and 2 != 0, weight = it and 4 != 0) }
    private val modes = GarminMode.entries

    private fun name(f: ActiveFunctions, m: GarminMode) = "week=${f.week} food=${f.food} weight=${f.weight} mode=$m"

    // ---------------------------------------------------------------------------------------------- the three requests

    private fun world(model: FakeLanguageModel): PlannerWorld = PlannerWorld(model = model).also {
        it.clock.now = instantAt(monday, "08:00")
        it.sig.current = signals(today = monday)
        it.enable()
    }

    private fun captured(f: ActiveFunctions, m: GarminMode, kind: Kind, recipes: List<MealieRecipe>? = null): ModelRequest {
        val model = FakeLanguageModel(ModelStatus.AVAILABLE) { _, _ -> ModelReply(if (kind == Kind.PLANNER) "{}" else "ok", emptyList(), ModelStop.END) }
        val w = world(model)
        recipes?.let { w.recipes.recipes = it }
        val contexts = w.scopedContexts(f, m)
        when (kind) {
            Kind.CHAT -> {
                val messages = FakeCoachMessages()
                val actions = FakeCoachActions()
                CoachChatService(
                    w.plans, w.profiles, messages, FakeChatTurnStore(w.plans, w.profiles, messages, actions), actions, contexts, w.sig, FakeReads(), w.models, w.clock, ZONE, 40,
                    CoachChatService.DEFAULT_TURN_DEADLINE,
                ).send(TEST_USER, "Hoi", null)
            }
            Kind.PLANNER -> WeekPlannerService(w.plans, w.profiles.changes, contexts, w.models, w.writer, w.clock, ZONE).draft(TEST_USER, monday)
            Kind.NOTE -> {
                val work = QueuedWork()
                DailyNoteService(w.profiles, FakeDailyNotes(), FakeCoachMessages(), w.workouts, contexts, w.sig, w.models, work, w.clock, ZONE).current(TEST_USER)
                work.runAll()
            }
        }
        return model.requests.first()
    }

    /** The context JSON of [request]: it follows the marker in the system prompt (chat, note) or in the user message (planner). */
    @Suppress("UNCHECKED_CAST")
    private fun contextOf(request: ModelRequest, kind: Kind): Map<String, Any?> {
        val marker = "The context follows as JSON.\n"
        val text = if (kind == Kind.PLANNER) (request.messages.first() as ModelMessage.User).text else request.system
        val json = text.substringAfter(marker).lineSequence().first()
        return MiniJson.parse(json) as Map<String, Any?>
    }

    @Suppress("UNCHECKED_CAST")
    private fun sub(map: Map<String, Any?>, key: String) = map[key] as Map<String, Any?>

    private fun serialized(request: ModelRequest) =
        request.system + request.messages.joinToString("\n") { (it as? ModelMessage.User)?.text ?: it.toString() } + request.tools.joinToString("\n") { it.name + it.parametersSchema }

    // ---------------------------------------------------------------------------------------------- the tests

    @TestFactory
    fun `the serialized request of the chat, the planner and the note holds no key of an off function and no load key without a Garmin`(): List<DynamicTest> =
        subsets.flatMap { f -> modes.flatMap { m -> Kind.entries.map { kind -> DynamicTest.dynamicTest("$kind ${name(f, m)}") { checkContext(f, m, kind) } } } }

    private fun checkContext(f: ActiveFunctions, m: GarminMode, kind: Kind) {
        val request = captured(f, m, kind)
        val ctx = contextOf(request, kind)
        val top = ctx.keys
        val profile = sub(ctx, "profile").keys
        val history = sub(ctx, "history").keys
        val body = sub(ctx, "body").keys
        // Off: the keys are absent (not null), also anywhere else in the request as a JSON key.
        val absentTop = (if (f.week) emptyList() else weekTop) + (if (f.food) emptyList() else foodTop) + (if (f.weight) emptyList() else weightTop)
        val absentProfile = (if (f.week) emptyList() else weekProfile) + (if (f.food) emptyList() else foodProfile) + (if (f.weight) emptyList() else weightProfile)
        absentTop.forEach { assertThat(top).describedAs("top-level $it").doesNotContain(it) }
        absentProfile.forEach { assertThat(profile).describedAs("profile.$it").doesNotContain(it) }
        if (!f.week) weekHistory.forEach { assertThat(history).describedAs("history.$it").doesNotContain(it) }
        absentTop.forEach { assertThat(serialized(request)).describedAs("\"$it\": anywhere in the request").doesNotContain("\"$it\":") }
        // On: untouched (liveness). The planner never lists the week's sessions (its own context), the chat and the note do.
        val presentTop = (if (f.week) listOf("calendar", "rules") + (if (kind == Kind.PLANNER) emptyList() else listOf("sessionsThisWeek")) else emptyList()) +
            (if (f.food) foodTop else emptyList()) + (if (f.weight) weightTop else emptyList())
        assertThat(top).containsAll(presentTop)
        assertThat(profile).containsAll(
            (if (f.week) weekProfile else emptyList()) + (if (f.food) foodProfile else emptyList()) + (if (f.weight) weightProfile else emptyList()),
        )
        if (f.week) assertThat(history).containsAll(weekHistory)
        // Always there: the person's goal text and notes, the body's call and the history.
        assertThat(top).contains("today", "week", "profile", "body", "history")
        assertThat(profile).contains("goal", "notes")
        // functionsOff: fixed order, absent when empty.
        val off = listOfNotNull("WEEK".takeIf { !f.week }, "FOOD".takeIf { !f.food }, "WEIGHT".takeIf { !f.weight })
        if (off.isEmpty()) assertThat(top).doesNotContain("functionsOff") else assertThat(ctx["functionsOff"]).isEqualTo(off)
        // The mode keys.
        if (m == GarminMode.CONNECTED) {
            assertThat(body).contains("loadRatio", "weekVerdict")
            assertThat(top).doesNotContain("garmin")
        } else {
            assertThat(body).doesNotContain("loadRatio", "weekVerdict")
            assertThat(ctx["garmin"]).isEqualTo("NONE")
            assertThat(serialized(request)).doesNotContain("\"loadRatio\":", "\"weekVerdict\":", "\"acute7d\":", "\"chronic28dWeekly\":")
        }
        // E24: the direction is in the profile while Eten or Gewicht is on (nutrition carries it only with Eten on); without both it is gone
        // from every place.
        if (f.food || f.weight) assertThat(profile).describedAs("profile.weightDirection").contains("weightDirection")
        if (f.food) assertThat(sub(ctx, "nutrition").keys).describedAs("nutrition.weightDirection").contains("weightDirection")
        if (!f.food && !f.weight) assertThat(serialized(request)).doesNotContain("\"weightDirection\":")
        // The prompt rules: one for the off functions, one for no Garmin, none otherwise.
        assertThat(request.system.contains(PlannerPrompts.FUNCTIONS_OFF_RULE)).describedAs("functions-off rule").isEqualTo(off.isNotEmpty())
        assertThat(request.system.contains(PlannerPrompts.NO_GARMIN_RULE)).describedAs("no-Garmin rule").isEqualTo(m != GarminMode.CONNECTED)
    }

    @Test
    fun `of 150 recipes the chat and the note send 20 and say how many are left out, the planner sends them all`() {
        val many = (1..150).map { MealieRecipe("3f2b8c1e-0000-4000-8000-${"%012d".format(it)}", "r-$it", "Pasta met geroosterde groente $it", listOf("diner", "vegetarisch"), 540.0) }
        fun sent(kind: Kind) = contextOf(captured(ActiveFunctions.ALL_ON, GarminMode.CONNECTED, kind, many), kind)
        fun count(context: Map<String, Any?>) = (context["recipes"] as List<*>).size

        for (kind in listOf(Kind.CHAT, Kind.NOTE)) {
            assertThat(count(sent(kind))).describedAs("$kind").isEqualTo(20)
            assertThat((sent(kind)["recipesNotListed"] as Number).toInt()).describedAs("$kind").isEqualTo(130)
            // The list is in name order: the 20 are spread over it, not the ones that start with an A.
            val places = (sent(kind)["recipes"] as List<*>).map { ((it as Map<*, *>)["name"] as String).substringAfterLast(' ').toInt() }
            assertThat(places.zipWithNext { a, b -> b - a }).describedAs("$kind: steps").allMatch { it in 7..8 }
            assertThat(places.last()).describedAs("$kind: the last one").isGreaterThan(140)
        }
        assertThat(count(sent(Kind.PLANNER))).isEqualTo(150)
        assertThat(sent(Kind.PLANNER)).doesNotContainKey("recipesNotListed")
        // Issue 226: the measure. Input tokens are about a quarter of the characters.
        val saved = MiniJson.write(sent(Kind.PLANNER)["recipes"]).length - MiniJson.write(sent(Kind.CHAT)["recipes"]).length
        assertThat(saved).isGreaterThan(17_000)
        // 20 or fewer: all of them and no word about others; with Eten off neither key.
        assertThat(contextOf(captured(ActiveFunctions.ALL_ON, GarminMode.CONNECTED, Kind.CHAT, many.take(20)), Kind.CHAT)).doesNotContainKey("recipesNotListed")
        assertThat(contextOf(captured(ActiveFunctions(week = true, food = false, weight = true), GarminMode.CONNECTED, Kind.CHAT, many), Kind.CHAT)).doesNotContainKeys("recipes", "recipesNotListed")
    }

    @TestFactory
    fun `the chat offers no tool of an off function`(): List<DynamicTest> =
        subsets.map { f ->
            DynamicTest.dynamicTest(name(f, GarminMode.CONNECTED)) {
                val offered = captured(f, GarminMode.CONNECTED, Kind.CHAT).tools.map { it.name }
                val off = (if (f.week) emptyList() else weekTools) + (if (f.food) emptyList() else foodTools) + (if (f.weight) emptyList() else weightTools)
                assertThat(offered).containsExactlyElementsOf(allOfferedTools.filter { it !in off })
            }
        }

    @TestFactory
    fun `the dispatcher refuses a call to a tool of an off function with TOOL_OFF and runs the others`(): List<DynamicTest> =
        subsets.map { f ->
            DynamicTest.dynamicTest(name(f, GarminMode.CONNECTED)) {
                val off = (if (f.week) emptyList() else weekTools) + (if (f.food) emptyList() else foodTools) + (if (f.weight) emptyList() else weightTools)
                val results = toolResults(f, (weekTools + foodTools + weightTools).map { ToolCall("c-$it", it, "{}") }).mapKeys { it.value.name }
                for (tool in weekTools + foodTools + weightTools) {
                    val r = results.getValue(tool)
                    if (tool in off) {
                        assertThat(r.isError).describedAs(tool).isTrue()
                        assertThat(r.json).describedAs(tool).contains("\"TOOL_OFF\"")
                    } else {
                        assertThat(r.json).describedAs(tool).doesNotContain("TOOL_OFF")
                    }
                }
            }
        }

    /** One chat turn in which the model makes [calls] (at most 6 a round, as the chat allows); the results by call id. */
    private fun toolResults(f: ActiveFunctions, calls: List<ToolCall>): Map<String, ModelMessage.ToolResult> {
        val rounds = calls.chunked(6)
        val model = FakeLanguageModel(ModelStatus.AVAILABLE) { _, round ->
            if (round <= rounds.size) ModelReply(null, rounds[round - 1], ModelStop.TOOL_CALLS) else ModelReply("ok", emptyList(), ModelStop.END)
        }
        val w = world(model)
        val messages = FakeCoachMessages()
        val actions = FakeCoachActions()
        CoachChatService(
            w.plans, w.profiles, messages, FakeChatTurnStore(w.plans, w.profiles, messages, actions), actions, w.scopedContexts(f, GarminMode.CONNECTED), w.sig, FakeReads(),
            w.models, w.clock, ZONE, 40, CoachChatService.DEFAULT_TURN_DEADLINE,
        ).send(TEST_USER, "Hoi", null)
        return model.requests.last().messages.filterIsInstance<ModelMessage.ToolResult>().associateBy { it.callId }
    }

    @Test
    fun `update_profile refuses the fields of an off function and show_link its routes`() {
        fun toolResults(f: ActiveFunctions, vararg calls: ToolCall) = toolResults(f, calls.toList())
        fun refused(r: ModelMessage.ToolResult?, code: String) = r != null && r.isError && r.json.contains("\"$code\"")
        fun profile(field: String, value: String) = ToolCall("p-$field", "update_profile", """{"field":"$field","value":$value}""")
        fun link(route: String) = ToolCall("l-$route", "show_link", """{"route":"$route"}""")
        val fields = listOf(
            profile("sessionsPerWeek", "3"), profile("earliest", "\"07:00\""), profile("mealSlots", "[\"DINNER\"]"), profile("dislikes", "[\"kool\"]"),
            profile("carbGuide", "true"), profile("weightPaceKgPerWeek", "0.4"), profile("weightGoalKg", "70"), profile("weighDays", "[1]"),
            profile("weightDirection", "\"LOSE\""), profile("goalText", "\"fitter\""),
        )
        val links = listOf(link("week"), link("food"), link("food:2026-11-30"), link("weight"), link("today"))

        val allOff = toolResults(ActiveFunctions(week = false, food = false, weight = false), *fields.toTypedArray(), *links.take(3).toTypedArray())
        listOf(
            "p-sessionsPerWeek", "p-earliest", "p-mealSlots", "p-dislikes", "p-carbGuide", "p-weightPaceKgPerWeek", "p-weightGoalKg", "p-weighDays", "p-weightDirection",
        ).forEach { assertThat(refused(allOff[it], "FIELD_NOT_ALLOWED")).describedAs(it).isTrue() }
        listOf("l-week", "l-food", "l-food:2026-11-30").forEach { assertThat(refused(allOff[it], "UNKNOWN_ROUTE")).describedAs(it).isTrue() }
        assertThat(allOff.getValue("p-goalText").isError).describedAs("the goal text belongs to no function").isFalse()

        // Eten on, Gewicht off: the direction stays allowed (it leaves only with both off), the weight fields do not.
        val foodOnly = toolResults(ActiveFunctions(week = true, food = true, weight = false), profile("weightDirection", "\"LOSE\""), profile("weightGoalKg", "70"), link("weight"), link("food"))
        assertThat(foodOnly.getValue("p-weightDirection").isError).isFalse()
        assertThat(refused(foodOnly["p-weightGoalKg"], "FIELD_NOT_ALLOWED")).isTrue()
        assertThat(refused(foodOnly["l-weight"], "UNKNOWN_ROUTE")).isTrue()
        assertThat(foodOnly.getValue("l-food").isError).isFalse()

        val allOn = toolResults(ActiveFunctions.ALL_ON, profile("sessionsPerWeek", "3"), link("week"), link("weight"))
        assertThat(allOn.values).noneMatch { it.isError }
    }

    @Test
    fun `an unknown route refused with Eten off names no food route`() {
        // ADR 0033 E22: the general refusal lists only the routes of functions that are on.
        val foodOff = toolResults(
            ActiveFunctions(week = true, food = false, weight = true),
            listOf(ToolCall("l-nonsense", "show_link", """{"route":"nonsense"}"""), ToolCall("l-food", "show_link", """{"route":"food"}""")),
        )
        listOf("l-nonsense", "l-food").forEach { id ->
            val r = foodOff.getValue(id)
            assertThat(r.isError).describedAs(id).isTrue()
            assertThat(r.json).describedAs(id).contains("\"UNKNOWN_ROUTE\"").doesNotContain("food")
        }
        // With Eten on the dated food route is named.
        val allOn = toolResults(ActiveFunctions.ALL_ON, listOf(ToolCall("l-nonsense", "show_link", """{"route":"nonsense"}""")))
        assertThat(allOn.getValue("l-nonsense").json).contains("\"UNKNOWN_ROUTE\"", "food:<yyyy-mm-dd>", "workout:<activityId>")
    }

    @Test
    fun `a call to a tool of an off function is refused with TOOL_OFF even when its arguments are not JSON`() {
        val results = toolResults(ActiveFunctions(week = false, food = true, weight = true), listOf(ToolCall("c-week", "get_week", "not json")))
        assertThat(results.getValue("c-week").json).contains("\"TOOL_OFF\"").doesNotContain("INVALID_ARGUMENTS")
    }

    @Test
    fun `all on and CONNECTED gives the very context the unscoped build gives`() {
        val w = world(FakeLanguageModel(ModelStatus.AVAILABLE) { _, _ -> error("no model call") })
        val profile = w.profiles.rows.getValue(TEST_USER)
        val plain = w.contexts.context(TEST_USER, monday, profile, withSessions = true).toJson()
        val scoped = w.scopedContexts(ActiveFunctions.ALL_ON, GarminMode.CONNECTED).context(TEST_USER, monday, profile, withSessions = true).toJson()
        assertThat(scoped).isEqualTo(plain)
        assertThat(PlannerPrompts.scopeRules(w.contexts.context(TEST_USER, monday, profile))).isEmpty()
    }
}
