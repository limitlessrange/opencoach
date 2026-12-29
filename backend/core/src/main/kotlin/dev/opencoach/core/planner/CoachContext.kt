package dev.opencoach.core.planner

import dev.opencoach.core.builder.Focus
import dev.opencoach.core.notify.Feel
import dev.opencoach.core.dashboard.ReadinessModel
import dev.opencoach.core.food.FuelAdvice
import dev.opencoach.core.food.NutritionFacts
import dev.opencoach.core.garmin.GarminMode
import dev.opencoach.core.json.MiniJson
import dev.opencoach.core.onboarding.ActiveFunctions
import dev.opencoach.core.onboarding.FunctionName
import dev.opencoach.core.plan.DayWords
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.IsoWeeks
import dev.opencoach.core.plan.PlanWorkout
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.plan.port.MealieRecipe
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.weight.Composition
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** One finished activity of the last 14 days, as the model sees it. */
data class HistoryActivity(
    val date: LocalDate, val typeKey: String?, val minutes: Int?, val trainingLoad: Double?,
    /** ADR 0021 R42: the person's own label (never the note); null = none stored, and the key is then absent. */
    val feel: Feel? = null,
    /** ADR 0033 section 5.5: `MANUAL` for a workout the person entered by hand (then [intensity] is set and there is no load); null for a Garmin activity. */
    val source: String? = null,
    val intensity: Intensity? = null,
)

/** What the user usually does in a week over the last 8 weeks (ADR 0021 section 2, 3.3 fallback). */
data class UsualKind(val kind: PlannedKind, val perWeek: Double, val medianMinutes: Int, val typicalStart: LocalTime?)

/** The weight facts of the context (ADR 0021 section 7). */
data class WeightFacts(
    val latestKg: Double?,
    val avg7Kg: Double?,
    val changePerWeekKg: Double?,
    val goalKg: Double?,
    /** ADR 0036 section 6: where the 28-day change sits; null = the key is absent. */
    val composition: Composition? = null,
) {
    /** The `weight` object of the context and of `get_weight_trend`; `composition` only when there is one (ADR 0036 section 6). */
    fun toMap(): Map<String, Any?> = linkedMapOf<String, Any?>(
        "latestKg" to latestKg, "avg7Kg" to avg7Kg, "changePerWeekKg" to changePerWeekKg, "goalKg" to goalKg,
    ).also { m -> composition?.let { m["composition"] = compositionMap(it) } }

    private fun compositionMap(c: Composition): Map<String, Any?> = linkedMapOf(
        "latestDate" to c.latestDate.toString(),
        "fatKg" to round2(c.fatKg),
        "fatPct" to round2(c.fatPct),
        "muscleKg" to round2(c.muscleKg),
        "fatChangePerWeekKg" to c.fatChangePerWeekKg?.let(::round2),
        "leanChangePerWeekKg" to c.leanChangePerWeekKg?.let(::round2),
        "muscleChangePerWeekKg" to c.muscleChangePerWeekKg?.let(::round2),
        "verdict" to c.verdict.name,
        "course" to c.course?.name,
    )

    private fun round2(x: Double): Double = Math.round(x * ROUND_FACTOR) / ROUND_FACTOR

    private companion object {
        const val ROUND_FACTOR = 100.0
    }
}

/**
 * ADR 0021 section 2: what the model sees, built in core from ports. [toJson] is the only form that leaves the server.
 * It holds computed words, numbers and dates, the user's profile text, recipe names and free/busy intervals without
 * titles: no raw Garmin JSON, no key, token or URL, no calendar title, no user name or e-mail (section 0).
 */
class CoachContext(
    val zoneId: String,
    val signals: PlannerSignals,
    val rules: GuardrailInput,
    val history: List<HistoryActivity>,
    val usual: List<UsualKind>,
    val weight: WeightFacts,
    val recipes: List<MealieRecipe>,
    /** ADR 0022 section 5: numbers only, never what was eaten. */
    val nutrition: NutritionFacts = NutritionFacts.NONE,
    /** ADR 0026 section 3: the person's ACTIVE focuses; one whose review date has come is marked `due`. */
    val focuses: List<Focus> = emptyList(),
    /**
     * ADR 0025 A15: this week's sessions as Vandaag and Week show them (the accepted plan's, or the fixed sessions without a plan,
     * with the one-day overrides); null = not listed. Each has `id` (plan row) or `occurrenceId`, for set_workout_status.
     */
    val sessions: List<PlanWorkout>? = null,
    /** ADR 0033 section 3.3: the functions the person has on; what an off function owns is not in [toJson]. All on = today's context. */
    val functions: ActiveFunctions = ActiveFunctions.ALL_ON,
    /** ADR 0033 section 1: anything but CONNECTED drops the load keys and adds `"garmin": "NONE"`. */
    val mode: GarminMode = GarminMode.CONNECTED,
    /** ADR 0027 N6.2: the workout the DAILY_NOTE asks about, as `askFeel` (no id, name, distance or time); null = no key. Only the note's context has it. */
    val askFeel: FeelAsk? = null,
) {
    val profile: CoachProfile get() = rules.profile
    val weekStart: LocalDate get() = rules.weekStart

    /** The off functions in the fixed order WEEK, FOOD, WEIGHT. */
    val functionsOff: List<FunctionName> get() = FunctionName.COACH_SCOPED.filter { !functions.isOn(it) }

    /**
     * [maxRecipes]: a request that plans no meals sends only some and says how many it left out as `recipesNotListed` (issue 226: 150 recipes
     * are the largest part of a chat's input, and the chat has search_recipes). The list is in name order, so they are spread over it: not the
     * twenty that start with an A. The planner sends them all: it picks a recipe by its id.
     */
    fun toJson(maxRecipes: Int = Int.MAX_VALUE): String = MiniJson.write(toMap(maxRecipes))

    private fun toMap(maxRecipes: Int): Map<String, Any?> {
        val s = signals
        val map = linkedMapOf<String, Any?>(
            "today" to mapOf("date" to s.today.toString(), "weekday" to s.today.dayOfWeek.name, "relative" to "today"),
            "week" to mapOf("id" to IsoWeeks.id(weekStart), "from" to weekStart.toString(), "to" to rules.weekEnd.toString(), "zone" to zoneId),
            "profile" to profileMap(profile),
            "body" to linkedMapOf(
                "todaysCall" to mapOf("level" to s.callLevel?.name, "reasons" to s.callReasons, "worseSigns" to s.callWorseSigns, "basis" to s.callBasis.name),
                "weekVerdict" to s.weekVerdict?.name,
                "loadRatio" to mapOf("acute7d" to s.acute7d, "chronic28dWeekly" to s.chronic28dWeekly, "ratio" to s.loadRatio, "safeMax" to ReadinessModel.SAFE_LOAD_MAX),
                "lastCheckinEnergies" to s.energies.map { mapOf("date" to it.first.toString(), "energy" to it.second) },
                "openSpots" to s.spots.map { mapOf("part" to it.part, "kind" to it.kind.name, "severity" to it.severity.name, "mode" to it.mode.name) },
                "heldStrengthExercises" to s.heldExercises,
            ),
            "history" to linkedMapOf(
                "last14Days" to history.map { h ->
                    linkedMapOf<String, Any?>("date" to h.date.toString())
                        // ADR 0027 N4 (e), (g2): "today" or "yesterday" only; a later local date gets no relative
                        .also { m -> DayWords.relative(h.date, s.today)?.takeIf { it == "today" || it == "yesterday" }?.let { m["relative"] = it } }
                        .also { m -> m["type"] = h.typeKey; m["minutes"] = h.minutes }
                        // A manual workout has no load (it needs Garmin measurements, ADR 0033 section 5.5) and never its title.
                        .also { m -> if (h.source == null) m["load"] = h.trainingLoad }
                        .also { m -> h.feel?.let { m["feel"] = it.name } }
                        .also { m -> h.source?.let { m["intensity"] = h.intensity?.name; m["source"] = it } }
                },
                "usualPerWeekOver8Weeks" to usual.map { mapOf("kind" to it.kind.name, "perWeek" to it.perWeek) },
            ),
            "weight" to weight.toMap(),
            "nutrition" to linkedMapOf(
                "targetKcal" to nutrition.targetKcal,
                "proteinTargetG" to nutrition.proteinTargetG,
                "todayIntakeKcal" to nutrition.todayIntakeKcal,
                "todayProteinG" to nutrition.todayProteinG,
                "avg7IntakeKcal" to nutrition.avg7IntakeKcal,
                "avg7TargetKcal" to nutrition.avg7TargetKcal,
                "completeDays7" to nutrition.completeDays7,
                "source" to nutrition.source.name,
                "carbGuide" to nutrition.carbGuide,
                "trainingMinutesToday" to nutrition.trainingMinutesToday,
                // ADR 0022 F23: null = the person has not chosen lose, maintain or gain yet (computed as maintain).
                "weightDirection" to nutrition.weightDirection?.name,
                "paceKgPerWeek" to nutrition.paceKgPerWeek,
                "surplusKcal" to nutrition.surplusKcal,
            ).also { m ->
                // ADR 0022 F22: the carb numbers exist only while the person has the guide on.
                if (nutrition.carbGuide) {
                    m["carbTargetG"] = nutrition.carbTargetG
                    m["carbGPerKg"] = nutrition.carbGPerKg
                    m["carbCapped"] = nutrition.carbCapped
                    m["dayClass"] = nutrition.dayClass?.name
                    m["todayCarbsG"] = nutrition.todayCarbsG
                }
            },
            "calendar" to rules.days.map { d ->
                val b = rules.busyOn(d)
                DayWords.fields(d, s.today) + mapOf("allDayBusy" to b.allDay, "busy" to b.spans.map(::busySpan))
            },
            "recipes" to spread(recipes, maxRecipes).map { mapOf("id" to it.id, "name" to it.name, "tags" to it.tags, "kcalPerServing" to it.kcalPerServing) },
            "rules" to PlannerPrompts.rules(rules),
        )
        if (recipes.size > maxRecipes) map["recipesNotListed"] = recipes.size - maxRecipes
        val refKg = weight.goalKg ?: weight.avg7Kg ?: weight.latestKg
        sessions?.let {
            map["sessionsThisWeek"] = it.map { w ->
                sessionJson(w, s.today).also { m -> FuelAdvice.of(w, profile.carbGuide, refKg)?.let { f -> m["fuel"] = fuelJson(f) } } // ADR 0022 F22: numbers for a long session
            }
        }
        if (focuses.isNotEmpty()) {
            map["focus"] = focuses.take(MAX_FOCUS).map {
                linkedMapOf("id" to it.id, "topic" to it.topic, "conclusion" to it.conclusion, "reviewOn" to it.reviewOn.toString(), "due" to !it.reviewOn.isAfter(s.today))
            }
        }
        return withFunctions(map)
    }

    /** ADR 0033 section 3.3: the keys of an off function and the load keys of a person without a Garmin are absent, not null. */
    private fun withFunctions(map: LinkedHashMap<String, Any?>): Map<String, Any?> {
        val profile = section(map, "profile")
        if (!functions.week) {
            listOf("sessionsThisWeek", "calendar", "rules").forEach { map.remove(it) }
            section(map, "history")?.remove("usualPerWeekOver8Weeks")
            WEEK_PROFILE_KEYS.forEach { profile?.remove(it) }
        }
        if (!functions.food) {
            listOf("nutrition", "recipes", "recipesNotListed").forEach { map.remove(it) }
            FOOD_PROFILE_KEYS.forEach { profile?.remove(it) }
        }
        if (!functions.weight) {
            map.remove("weight")
            WEIGHT_PROFILE_KEYS.forEach { profile?.remove(it) }
        }
        if (!functions.food && !functions.weight) {
            profile?.remove("weightDirection")
            section(map, "nutrition")?.remove("weightDirection")
        }
        if (mode != GarminMode.CONNECTED) {
            section(map, "body")?.let { it.remove("loadRatio"); it.remove("weekVerdict") }
            map["garmin"] = "NONE"
        }
        functionsOff.takeIf { it.isNotEmpty() }?.let { map["functionsOff"] = it.map { f -> f.name } }
        askFeel?.let { map["askFeel"] = linkedMapOf("type" to it.typeKey, "relative" to it.relative, "minutes" to it.minutes) }
        return map
    }

    /** The nested map [key] of [map] (every one this class builds is a mutable `linkedMapOf`), or null. */
    @Suppress("UNCHECKED_CAST")
    private fun section(map: Map<String, Any?>, key: String): MutableMap<String, Any?>? = map[key] as? MutableMap<String, Any?>

    private fun profileMap(p: CoachProfile) = linkedMapOf(
        "goal" to p.goalText,
        "weightGoalKg" to p.weightGoalKg,
        "weightGoalDate" to p.weightGoalDate?.toString(),
        "sessionsPerWeek" to p.sessionsPerWeek,
        "fixedSessions" to p.fixedSessions.map {
            mapOf(
                "weekday" to it.weekday.name, "start" to it.start.format(HHMM), "minutes" to it.minutes, "kind" to it.kind.name, "intensity" to it.intensity.name,
                "title" to it.title, "workoutId" to it.workoutId,
            )
        },
        "earliest" to p.earliest.format(HHMM),
        "latestEnd" to p.latestEnd.format(HHMM),
        "bufferMinutes" to p.bufferMinutes,
        "mealSlots" to p.mealSlots.map { it.name },
        "dislikes" to p.dislikes,
        "notes" to p.notes,
        // ADR 0022 F15.3: the meals the person eats the same way, so that the model plans around them.
        "fixedMeals" to p.fixedMeals.map {
            mapOf("name" to it.name, "slot" to it.slot.name, "weekdays" to it.weekdays.map { d -> d.name }, "kcal" to it.kcal)
        },
        // ADR 0022 F25.4: the days the person plans to weigh, as a plain fact ([] = no plan).
        "weighDays" to p.weighDays.sorted().map { it.name },
        // ADR 0033 E24: the direction lives in the profile too (null = not chosen, computed as maintain), so the coach keeps it with Eten off
        // and Gewicht on; it leaves only when both are off ([withFunctions]).
        "weightDirection" to p.weightDirection?.name,
    )

    companion object {
        private const val MAX_FOCUS = 10

        /** [max] of [items] at even steps, in their order; all of them when there are no more. */
        private fun <T> spread(items: List<T>, max: Int): List<T> = if (items.size <= max) items else List(max) { items[it * items.size / max] }

        /** What the chat and the daily note send of the recipes, see [toJson]. */
        const val TALK_RECIPES = 20

        /** ADR 0033 section 3.3: the profile keys each function owns (`CoachContext.profileMap`). */
        val WEEK_PROFILE_KEYS = listOf("sessionsPerWeek", "fixedSessions", "earliest", "latestEnd", "bufferMinutes")
        val FOOD_PROFILE_KEYS = listOf("mealSlots", "dislikes", "fixedMeals")
        val WEIGHT_PROFILE_KEYS = listOf("weightGoalKg", "weightGoalDate", "weighDays")
        val HHMM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

        /** The fuelling numbers of a long session (ADR 0022 F22). */
        fun fuelJson(f: FuelAdvice): Map<String, Any?> = linkedMapOf(
            "beforeCarbsG" to f.beforeCarbsG, "duringMinGPerHour" to f.duringMinGPerHour, "duringMaxGPerHour" to f.duringMaxGPerHour,
            "afterCarbsG" to f.afterCarbsG, "afterProteinG" to f.afterProteinG,
        )

        /** One session as the model sees it: `id` (negative for an item that is not a plan row) and, for such an item, its `occurrenceId` (ADR 0025 A15, A17). */
        fun sessionJson(w: PlanWorkout, today: LocalDate? = null): MutableMap<String, Any?> = linkedMapOf<String, Any?>(
            "id" to w.id, "occurrenceId" to w.occurrenceId, "date" to w.date.toString(), "weekday" to w.date.dayOfWeek.name,
            "start" to w.start.format(HHMM), "title" to w.title, "kind" to w.kind.name, "minutes" to w.minutes, "status" to w.status.name, "fixed" to w.fixed,
        ).also { m -> today?.let { DayWords.relative(w.date, it) }?.let { m["relative"] = it } } // ADR 0025 A21.1

        /** One busy span as the model sees it; `sport` (the kind only, ADR 0023 section 9) appears only when set. */
        fun busySpan(span: LocalSpan): Map<String, Any?> {
            val m = linkedMapOf<String, Any?>("start" to span.start.format(HHMM), "end" to span.end.format(HHMM))
            span.sport?.let { m["sport"] = it.name }
            return m
        }
    }
}
