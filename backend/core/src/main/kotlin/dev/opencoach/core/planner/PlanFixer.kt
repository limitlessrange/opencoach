package dev.opencoach.core.planner

import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.PlanContent
import dev.opencoach.core.plan.PlanWorkout
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.plan.PlannedMinutes
import dev.opencoach.core.plan.Words
import java.time.LocalDate
import java.time.LocalTime

/**
 * ADR 0021 section 3.3 step 4: whatever still violates a guardrail is fixed deterministically. G1/G2/G3/G5 lower the
 * intensity (HARD, NORMAL, EASY; below EASY the workout becomes a rest day and goes), G7 moves a workout to the nearest
 * free slot that day or drops it, G9/M1/M2 drop the item, G6 drops the lowest-priority workouts of one day. Each changed
 * workout lists the ids in `adjustedBy`. The result always passes [Guardrails.check].
 */
object PlanFixer {

    fun fix(content: PlanContent, g: GuardrailInput): PlanContent {
        var ws = content.workouts
        ws = restoreFixedSessions(ws, g)
        ws = dropInvalid(ws, g, content)
        ws = cleanWeightTalk(ws, g)
        ws = capIntensity(ws, g)
        ws = spreadHardDays(ws, g)
        ws = fitCalendar(ws, g)
        ws = freeOneDay(ws, g)
        val sorted = ws.sortedWith(compareBy({ it.date }, { it.start }))
        val withMeals = content.copy(workouts = sorted)
        val bad = Guardrails.meals(withMeals, g).mapNotNull { it.meal }.toSet()
        return withMeals.copy(meals = content.meals.filterIndexed { i, _ -> i !in bad })
    }

    /** Higher is kept longer: fixed sessions, then effort, then the kinds that train most. */
    fun priority(w: PlanWorkout): Int {
        val kindWeight = when (w.kind) {
            PlannedKind.STRENGTH, PlannedKind.RUN, PlannedKind.BASKETBALL, PlannedKind.CYCLING, PlannedKind.SWIM -> 5
            PlannedKind.YOGA -> 3
            PlannedKind.WALK -> 2
            PlannedKind.MOBILITY -> 1
            PlannedKind.OTHER -> 0
        }
        return (if (w.fixed) FIXED_PRIORITY else 0) + w.intensity.ordinal * 10 + kindWeight
    }

    private fun restoreFixedSessions(workouts: List<PlanWorkout>, g: GuardrailInput): List<PlanWorkout> {
        val out = workouts.toMutableList()
        for (f in g.expectedFixed()) {
            val i = out.indexOfFirst { it.date == f.date && it.start == f.start && it.kind == f.kind }
            if (i < 0) {
                out += f
            } else {
                val w = out[i]
                out[i] = w.copy(fixed = true, minutes = f.minutes, intensity = minOf(w.intensity, f.intensity), title = f.title, workoutId = f.workoutId)
            }
        }
        return out
    }

    private fun dropInvalid(workouts: List<PlanWorkout>, g: GuardrailInput, base: PlanContent): List<PlanWorkout> {
        val out = workouts.filter { w ->
            w.date in g.days && !g.isPast(w.date, w.start) && w.minutes in PlannedMinutes.MIN..Guardrails.maxMinutesOf(w)
        }.toMutableList()
        for (date in out.map { it.date }.distinct()) {
            while (out.count { it.date == date } > Guardrails.MAX_PER_DAY) {
                val lowest = out.filter { it.date == date }.minBy { priority(it) }
                out.remove(lowest)
            }
        }
        check(Guardrails.g9(base.copy(workouts = out), g).isEmpty())
        return out
    }

    private fun cleanWeightTalk(workouts: List<PlanWorkout>, g: GuardrailInput): List<PlanWorkout> = workouts.map {
        if (Guardrails.mentionsWeights(it)) {
            it.copy(title = Words.kind(it.kind, g.profile.language), why = null, adjustedBy = it.adjustedBy + "G4")
        } else {
            it
        }
    }

    private fun capIntensity(workouts: List<PlanWorkout>, g: GuardrailInput): List<PlanWorkout> = workouts.mapNotNull { w ->
        val (cap, ids) = Guardrails.cap(w, g)
        when {
            w.intensity <= cap -> w
            cap == Intensity.REST -> null
            else -> w.copy(intensity = cap, adjustedBy = (w.adjustedBy + ids).distinct())
        }
    }

    /**
     * G5. The day that gives way is the one with the lowest priority: a day without a fixed session before one with, then
     * the lower effort, then the later date (the user's fixed sessions are kept HARD as long as anything else can give way).
     */
    private fun spreadHardDays(workouts: List<PlanWorkout>, g: GuardrailInput): List<PlanWorkout> {
        var ws = workouts
        fun hardDays() = ws.filter { it.intensity == Intensity.HARD }.map { it.date }.distinct().sorted()
        fun rank(day: LocalDate): Int = ws.filter { it.date == day && it.intensity == Intensity.HARD }.maxOf { priority(it) }
        fun lower(date: LocalDate) {
            ws = ws.map { if (it.date == date && it.intensity == Intensity.HARD) it.copy(intensity = Intensity.NORMAL, adjustedBy = (it.adjustedBy + "G5").distinct()) else it }
        }
        fun weakest(days: List<LocalDate>): LocalDate = days.minWith(compareBy<LocalDate> { rank(it) }.thenByDescending { it })
        val max = Guardrails.maxHardDays(g)
        while (hardDays().size > max) lower(weakest(hardDays()))
        while (true) {
            val days = hardDays()
            val pair = days.firstOrNull { it.minusDays(1) in days } ?: break
            lower(weakest(listOf(pair.minusDays(1), pair)))
        }
        return ws
    }

    private fun fitCalendar(workouts: List<PlanWorkout>, g: GuardrailInput): List<PlanWorkout> {
        val placed = mutableListOf<PlanWorkout>()
        for (w in workouts.sortedWith(placementOrder)) {
            val others = placed.filter { it.date == w.date }
            if (Guardrails.fitsCalendar(w, g) && others.none { Guardrails.overlaps(it, w) }) {
                placed += w
            } else {
                nearestSlot(w, others, g)?.let { placed += w.copy(start = it, adjustedBy = (w.adjustedBy + "G7").distinct()) }
            }
        }
        return placed
    }

    /** The free start nearest to [w]'s own (ties: the earlier one) on its day, in 15-minute steps; null when the day has none. */
    fun nearestSlot(w: PlanWorkout, others: List<PlanWorkout>, g: GuardrailInput): LocalTime? {
        val earliest = g.profile.earliest.toSecondOfDay() / SECONDS_PER_MINUTE
        val latest = g.profile.latestEnd.toSecondOfDay() / SECONDS_PER_MINUTE - w.minutes
        val wanted = w.start.toSecondOfDay() / SECONDS_PER_MINUTE
        val first = (earliest + Guardrails.SLOT_STEP - 1) / Guardrails.SLOT_STEP * Guardrails.SLOT_STEP
        return (first..latest step Guardrails.SLOT_STEP)
            .map { LocalTime.of(it / MINUTES_PER_HOUR, it % MINUTES_PER_HOUR) }
            .filter { start ->
                val candidate = w.copy(start = start)
                !g.isPast(candidate.date, start) && Guardrails.fitsCalendar(candidate, g) && others.none { Guardrails.overlaps(it, candidate) }
            }
            .minWithOrNull(compareBy({ Math.abs(it.toSecondOfDay() / SECONDS_PER_MINUTE - wanted) }, { it }))
    }

    private fun freeOneDay(workouts: List<PlanWorkout>, g: GuardrailInput): List<PlanWorkout> {
        var ws = workouts
        while (g.days.none { Guardrails.isFreeDay(ws, it) }) {
            val day = g.days.minBy { d -> ws.filter { it.date == d }.sumOf { priority(it) } }
            ws = ws.filter { it.date != day }
        }
        return ws
    }

    /**
     * The order the calendar fit places workouts in: the fixed sessions first, by day and time (their order must not
     * depend on intensity, which G1-G5 may have lowered; [Guardrails.placeableFixed] repeats it), then by priority.
     */
    val placementOrder: Comparator<PlanWorkout> = compareByDescending<PlanWorkout> { it.fixed }
        .thenBy { if (it.fixed) it.date else LocalDate.MIN }
        .thenBy { if (it.fixed) it.start else LocalTime.MIN }
        .thenByDescending { priority(it) }
        .thenBy { it.date }
        .thenBy { it.start }

    private const val FIXED_PRIORITY = 1000
    private const val SECONDS_PER_MINUTE = 60
    private const val MINUTES_PER_HOUR = 60
}
