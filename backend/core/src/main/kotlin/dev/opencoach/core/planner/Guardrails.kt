package dev.opencoach.core.planner

import dev.opencoach.core.bodycoach.OpenSpot
import dev.opencoach.core.bodycoach.SuggestionMode
import dev.opencoach.core.call.CallLevel
import dev.opencoach.core.dashboard.ReadinessModel
import dev.opencoach.core.fitness.WeekVerdict
import dev.opencoach.core.food.FixedMeals
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.PlanContent
import dev.opencoach.core.plan.PlanWorkout
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.plan.PlannedMinutes
import dev.opencoach.core.plan.port.MealieRecipe
import dev.opencoach.core.profile.CoachProfile
import java.time.LocalDate
import java.time.LocalTime

/** A busy block inside one local day, [end] exclusive. [sport] is the kind of training a device event named (ADR 0023 section 9). */
data class LocalSpan(val start: LocalTime, val end: LocalTime, val sport: PlannedKind? = null)

/** [allDay] blocks the whole day (an explicit `TRANSP:OPAQUE` all-day event, ADR 0021 section 6.2). */
data class DayBusy(val spans: List<LocalSpan>, val allDay: Boolean) {
    companion object {
        val FREE = DayBusy(emptyList(), false)
    }
}

/** Everything the guardrails of ADR 0021 section 3.2 read, for one planned week. */
class GuardrailInput(
    val weekStart: LocalDate,
    val today: LocalDate,
    val nowLocal: LocalTime,
    /** ADR 0009 today's call level (G1), null without one. */
    val callLevel: CallLevel?,
    /** ADR 0020 effective verdict is WATCH (G2). */
    val weekWatch: Boolean,
    val spots: List<OpenSpot>,
    /** ADR 0004 acute:chronic ratio (G5). */
    val loadRatio: Double?,
    val profile: CoachProfile,
    val busy: Map<LocalDate, DayBusy>,
    val recipes: Map<String, MealieRecipe>,
    /** ADR 0025 A17 e: the (date, start) of fixed sessions the person skipped for that day; [expectedFixed] leaves them out. */
    val skippedFixed: Set<Pair<LocalDate, LocalTime>> = emptySet(),
) {
    val days: List<LocalDate> = (0L..6L).map { weekStart.plusDays(it) }
    val weekEnd: LocalDate = weekStart.plusDays(6)

    fun busyOn(date: LocalDate): DayBusy = busy[date] ?: DayBusy.FREE

    fun isPast(date: LocalDate, start: LocalTime): Boolean = date < today || (date == today && start < nowLocal)

    /** The profile's fixed sessions of this week as workouts (G8); sessions already in the past, and ones skipped for their day, are not planned. */
    fun expectedFixed(): List<PlanWorkout> = PlanSessions.fixedOccurrences(profile, weekStart).filterNot { isPast(it.date, it.start) || (it.date to it.start) in skippedFixed }
}

data class Violation(val id: String, val message: String, val workout: Int? = null, val meal: Int? = null)

/** ADR 0021 section 3.2: the guardrails G1-G9 and M1-M2 as pure checks over a plan. */
object Guardrails {
    const val MAX_PER_DAY = 2
    const val MAX_HARD_DAYS = 3
    const val MAX_HARD_DAYS_HIGH_LOAD = 1
    const val MOBILITY_FREE_MINUTES = 20
    const val MAX_SAME_RECIPE = 2
    const val MIN_SERVINGS = 1
    const val MAX_SERVINGS = 12
    const val SLOT_STEP = 15

    /** Weight prescriptions and weight increases (G4). */
    private val WEIGHT_TEXT = Regex("""\d+([.,]\d+)?\s*(kg|kilo|kilogram|lbs?|pond)\b|\b(add|increase|more|extra|meer|zwaarder)\s+(weight|gewicht)|\b(weight|gewicht)\s+(increase|up|erbij|omhoog)""", RegexOption.IGNORE_CASE)

    fun check(content: PlanContent, g: GuardrailInput): List<Violation> =
        g1g2g3(content, g) + g4(content) + g5(content, g) + g6(content, g) + g7(content, g) + g8(content, g) + g9(content, g) + meals(content, g)

    fun mentionsWeights(w: PlanWorkout): Boolean = mentionsWeights(w.title) || w.why?.let { mentionsWeights(it) } == true

    fun mentionsWeights(text: String): Boolean = WEIGHT_TEXT.containsMatchIn(text)

    /** The highest intensity [w] may have, with the guardrail ids that bind below its current intensity. */
    fun cap(w: PlanWorkout, g: GuardrailInput): Pair<Intensity, List<String>> {
        var cap = Intensity.HARD
        val ids = mutableListOf<String>()
        fun limit(to: Intensity, id: String) {
            if (to < w.intensity) ids += id
            if (to < cap) cap = to
        }
        if (w.date == g.today && g.callLevel != null) limit(g.callLevel.toIntensity(), "G1")
        if (g.weekWatch) limit(Intensity.NORMAL, "G2")
        for (spot in g.spots) {
            when (spot.mode) {
                SuggestionMode.REST -> if (w.kind != PlannedKind.MOBILITY) limit(Intensity.EASY, "G3")
                SuggestionMode.GENTLE -> limit(Intensity.NORMAL, "G3")
                SuggestionMode.STRETCH -> Unit
            }
        }
        return cap to ids.distinct()
    }

    /** One violation per guardrail that binds below the item's intensity (a proposal must not hide one behind another). */
    private fun g1g2g3(c: PlanContent, g: GuardrailInput): List<Violation> = c.workouts.withIndex().flatMap { (i, w) ->
        val (cap, ids) = cap(w, g)
        if (w.intensity <= cap) emptyList()
        else ids.map { id -> Violation(id, "${w.date} ${w.kind} is ${w.intensity}, at most $cap is allowed ($id)", workout = i) }
    }

    private fun g4(c: PlanContent) = c.workouts.withIndex().filter { mentionsWeights(it.value) }
        .map { Violation("G4", "${it.value.date} ${it.value.kind}: do not prescribe weights or weight increases; the Strength page owns them", workout = it.index) }

    private fun hardDays(c: PlanContent): List<LocalDate> =
        c.workouts.filter { it.intensity == Intensity.HARD }.map { it.date }.distinct().sorted()

    fun maxHardDays(g: GuardrailInput): Int =
        if (g.loadRatio != null && g.loadRatio >= ReadinessModel.SAFE_LOAD_MAX) MAX_HARD_DAYS_HIGH_LOAD else MAX_HARD_DAYS

    private fun g5(c: PlanContent, g: GuardrailInput): List<Violation> {
        val hard = hardDays(c)
        val out = mutableListOf<Violation>()
        hard.filter { it.minusDays(1) in hard }.forEach { d ->
            c.workouts.indexOfFirst { it.date == d && it.intensity == Intensity.HARD }.let {
                out += Violation("G5", "$d is HARD and so is the day before", workout = it)
            }
        }
        val max = maxHardDays(g)
        if (hard.size > max) out += Violation("G5", "${hard.size} HARD days, at most $max are allowed this week")
        return out
    }

    fun isFreeDay(workouts: List<PlanWorkout>, date: LocalDate): Boolean =
        workouts.filter { it.date == date }.all { it.intensity == Intensity.REST || (it.kind == PlannedKind.MOBILITY && it.minutes <= MOBILITY_FREE_MINUTES) }

    private fun g6(c: PlanContent, g: GuardrailInput): List<Violation> =
        if (g.days.any { isFreeDay(c.workouts, it) }) emptyList() else listOf(Violation("G6", "every day has a workout: at least one day must have none"))

    private fun minutesOfDay(t: LocalTime) = t.toSecondOfDay() / 60

    /** True when [w] lies in the allowed window and clear of the calendar (with the buffer), ignoring other workouts. */
    fun fitsCalendar(w: PlanWorkout, g: GuardrailInput): Boolean {
        val start = minutesOfDay(w.start)
        val end = start + w.minutes
        if (start < minutesOfDay(g.profile.earliest) || end > minutesOfDay(g.profile.latestEnd)) return false
        return !clashesBusy(w, g)
    }

    /** True when [w] overlaps a busy interval of its day, with the buffer (or the day is busy all day). */
    fun clashesBusy(w: PlanWorkout, g: GuardrailInput): Boolean {
        val day = g.busyOn(w.date)
        if (day.allDay) return true
        val start = minutesOfDay(w.start)
        val end = start + w.minutes
        val buffer = g.profile.bufferMinutes
        return day.spans.any { start < minutesOfDay(it.end) + buffer && end > minutesOfDay(it.start) - buffer }
    }

    fun overlaps(a: PlanWorkout, b: PlanWorkout): Boolean {
        if (a.date != b.date) return false
        val aStart = minutesOfDay(a.start)
        val bStart = minutesOfDay(b.start)
        return aStart < bStart + b.minutes && bStart < aStart + a.minutes
    }

    private fun g7(c: PlanContent, g: GuardrailInput): List<Violation> {
        // A REST item is a rest day, nobody trains: it takes no slot (ADR 0021 R26.3).
        val order = c.workouts.indices.filter { c.workouts[it].intensity != Intensity.REST }.sortedWith(compareBy({ c.workouts[it].date }, { c.workouts[it].start }, { it }))
        // Every violation of an item is reported: one that does not fit AND overlaps another item is two (nothing hides behind another).
        return order.flatMapIndexed { pos, i ->
            val w = c.workouts[i]
            listOfNotNull(
                Violation("G7", "${w.date} ${w.start} ${w.kind} does not fit a free slot (calendar, buffer or allowed hours)", workout = i).takeIf { !fitsCalendar(w, g) },
                Violation("G7", "${w.date} ${w.start} ${w.kind} overlaps another workout", workout = i).takeIf { order.take(pos).any { o -> overlaps(c.workouts[o], w) } },
            )
        }
    }

    /**
     * A fixed session is planned as given, or (after the fixes) moved by G7 within its day, lowered by G1-G3/G5; one
     * that cannot be planned at all (rest-day call, no free slot that day) is exempt: the rules above win.
     */
    private fun g8(c: PlanContent, g: GuardrailInput): List<Violation> = placeableFixed(g).let { placeable -> g.expectedFixed().mapNotNull { f ->
        val match = c.workouts.any {
            it.date == f.date && it.kind == f.kind && it.minutes == f.minutes && it.intensity <= f.intensity &&
                (it.start == f.start || (it.fixed && "G7" in it.adjustedBy))
        }
        if (match || f !in placeable) null
        else Violation("G8", "fixed session ${f.date} ${f.start} ${f.kind} (${f.minutes} min) must be planned as given")
    } }

    /**
     * The fixed sessions the fixer can place: it places the fixed sessions of a day first (in the order of
     * [PlanFixer.placementOrder]) on the nearest free slot; one with no slot, or capped at REST, is exempt from G8.
     */
    fun placeableFixed(g: GuardrailInput): Set<PlanWorkout> {
        val placeable = mutableSetOf<PlanWorkout>()
        val placed = mutableListOf<PlanWorkout>()
        for (f in g.expectedFixed().sortedWith(PlanFixer.placementOrder)) {
            if (cap(f, g).first == Intensity.REST) continue
            val others = placed.filter { it.date == f.date }
            val spot = if (fitsCalendar(f, g) && others.none { overlaps(it, f) }) f else PlanFixer.nearestSlot(f, others, g)?.let { f.copy(start = it) }
            if (spot != null) {
                placed += spot
                placeable += f
            }
        }
        return placeable
    }

    /** ADR 0022 F22.4: a fixed session of the person (or a one-off) may last up to 300 minutes for RUN, CYCLING, SWIM and WALK; model-placed workouts stay at [PlannedMinutes.MAX]. */
    fun maxMinutesOf(w: PlanWorkout): Int = if (w.fixed || w.occurrenceId != null) CoachProfile.maxMinutes(w.kind) else PlannedMinutes.MAX

    fun g9(c: PlanContent, g: GuardrailInput): List<Violation> {
        val out = mutableListOf<Violation>()
        val expected = g.expectedFixed().map { Triple(it.date, it.start, it.kind) }.toSet()
        c.workouts.forEachIndexed { i, w ->
            if (w.intensity == Intensity.REST) return@forEachIndexed
            if (w.date !in g.days) out += Violation("G9", "${w.date} is outside the planned week", workout = i)
            if (g.isPast(w.date, w.start)) out += Violation("G9", "${w.date} ${w.start} is in the past", workout = i)
            // A model draft copying a fixed session has fixed = false (PlanParser); it still gets the fixed session's limit.
            val max = if (Triple(w.date, w.start, w.kind) in expected) CoachProfile.maxMinutes(w.kind) else maxMinutesOf(w)
            // The number is in the text: other minutes that are out of range too are another violation (ADR 0048 R8 compares the texts).
            if (w.minutes !in PlannedMinutes.MIN..max) out += Violation("G9", "${w.date} ${w.kind}: ${w.minutes} minutes, must be ${PlannedMinutes.MIN} to $max", workout = i)
        }
        c.workouts.withIndex().filter { it.value.intensity != Intensity.REST }.groupBy { it.value.date }.filter { it.value.size > MAX_PER_DAY }.forEach { (d, list) ->
            out += Violation("G9", "$d has ${list.size} workouts, at most $MAX_PER_DAY", workout = list.last().index)
        }
        return out
    }

    fun meals(c: PlanContent, g: GuardrailInput): List<Violation> {
        val out = mutableListOf<Violation>()
        val seenSlot = mutableSetOf<Pair<LocalDate, Any>>()
        val count = mutableMapOf<String, Int>()
        c.meals.withIndex().sortedBy { it.value.date }.forEach { (i, m) ->
            // All the problems of a meal are reported; it only takes a slot and counts for M2 when it has none of M1.
            val problems = listOfNotNull(
                "recipeId is not in the recipe list".takeIf { m.recipeId !in g.recipes },
                "this slot is not in the profile's meal slots".takeIf { m.slot !in g.profile.mealSlots },
                "the date is outside the planned week or in the past".takeIf { m.date !in g.days || m.date < g.today },
                "servings must be $MIN_SERVINGS to $MAX_SERVINGS".takeIf { m.servings !in MIN_SERVINGS..MAX_SERVINGS },
                "that slot already has a meal".takeIf { (m.date to m.slot) in seenSlot },
                // ADR 0022 F15.3: a slot the person fills with a fixed meal on that weekday is never given a recipe.
                "that slot is taken by a fixed meal on that weekday".takeIf { FixedMeals.of(g.profile.fixedMeals, m.slot, m.date) != null },
            )
            problems.forEach { out += Violation("M1", "meal ${m.date} ${m.slot}: $it", meal = i) }
            if (problems.isEmpty()) {
                seenSlot += m.date to m.slot
                val n = (count[m.recipeId] ?: 0) + 1
                count[m.recipeId] = n
                if (n > MAX_SAME_RECIPE) out += Violation("M2", "meal ${m.date} ${m.slot}: the same recipe at most $MAX_SAME_RECIPE times a week", meal = i)
            }
        }
        return out
    }

    /** G2's verdict test, kept here so callers do not import the fitness package for one comparison. */
    fun isWatch(verdict: WeekVerdict?): Boolean = verdict == WeekVerdict.WATCH
}
