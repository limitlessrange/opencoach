package dev.garmincoach.core.planner

import dev.garmincoach.core.builder.BuilderTools
import dev.garmincoach.core.onboarding.ActiveFunctions

/**
 * ADR 0033 section 3.3: what each function owns among the coach's tools, `show_link` routes and `update_profile` fields. The one
 * place of these lists; [ChatTools] offers no tool of an off function, refuses a call to one with `TOOL_OFF`, and refuses the
 * links and profile fields. The context keys of an off function are filtered in [CoachContext].
 */
internal object FunctionScope {
    val WEEK_TOOLS = setOf(
        ChatTools.GET_WEEK, ChatTools.GET_DAY, ChatTools.GET_FREE_SLOTS, ChatTools.PROPOSE_CHANGE,
        HubTools.SET_WORKOUT_STATUS, HubTools.REQUEST_WEEK_DRAFT, BuilderTools.SCHEDULE_WORKOUT,
    )
    val FOOD_TOOLS = setOf(
        ChatTools.GET_FOOD_DAY, ChatTools.LOG_FOOD, HubTools.EDIT_FOOD, HubTools.DELETE_FOOD, ChatTools.SEARCH_FOOD_PRODUCTS,
        ChatTools.SEARCH_RECIPES, ChatTools.SET_FIXED_MEAL,
    )
    val WEIGHT_TOOLS = setOf(ChatTools.GET_WEIGHT_TREND)

    private val WEEK_FIELDS = setOf("sessionsPerWeek", "fixedSessions", "earliest", "latestEnd", "bufferMinutes")
    private val FOOD_FIELDS = setOf("mealSlots", "dislikes", "fixedMeals", "carbGuide", "weightPaceKgPerWeek")
    private val WEIGHT_FIELDS = setOf("weightGoalKg", "weightGoalDate", "weighDays")

    fun offTools(f: ActiveFunctions): Set<String> =
        (if (f.week) emptySet() else WEEK_TOOLS) + (if (f.food) emptySet() else FOOD_TOOLS) + (if (f.weight) emptySet() else WEIGHT_TOOLS)

    /** The `update_profile` fields that [f] refuses; `weightDirection` goes only when Eten and Gewicht are both off. */
    fun offFields(f: ActiveFunctions): Set<String> =
        (if (f.week) emptySet() else WEEK_FIELDS) + (if (f.food) emptySet() else FOOD_FIELDS) + (if (f.weight) emptySet() else WEIGHT_FIELDS) +
            (if (f.food || f.weight) emptySet() else setOf("weightDirection"))

    /** True when [route] (`week`, `food`, `food:<date>`, `weight`) belongs to an off function. */
    fun offRoute(route: String, f: ActiveFunctions): Boolean = when {
        route == "week" -> !f.week
        route == "food" || route.startsWith("food:") -> !f.food
        route == "weight" -> !f.weight
        else -> false
    }
}
