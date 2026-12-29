package dev.opencoach.core.planner

import dev.opencoach.core.plan.FallbackReason
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.PlanContent
import dev.opencoach.core.plan.PlanSource
import dev.opencoach.core.plan.PlanWorkout
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.plan.PlannedMinutes
import dev.opencoach.core.plan.Words
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * ADR 0021 section 3.3, FALLBACK: the fixed sessions (G8), then the user's usual kinds over 8 weeks spread over free
 * slots at NORMAL, no meals. Run through [PlanFixer] last, so the plan is always guardrail-valid.
 */
object FallbackPlanner {
    private const val MAX_SESSIONS = 6
    private const val MIN_USUAL_PER_WEEK = 0.5
    private val DEFAULT_START: LocalTime = LocalTime.of(18, 0)

    /** What the rules plan places: the usual kinds the person does often enough. Also what decides whether there is anything to plan with (ADR 0051 H17.6). */
    fun usualSports(usual: List<UsualKind>): List<UsualKind> = usual.filter { it.kind != PlannedKind.OTHER && it.perWeek >= MIN_USUAL_PER_WEEK }

    fun plan(ctx: CoachContext, reason: FallbackReason): PlanContent {
        val g = ctx.rules
        val language = g.profile.language
        val base = PlanFixer.fix(PlanContent(PlanSource.FALLBACK, reason, "", g.expectedFixed(), emptyList()), g).workouts
        val usual = usualSports(ctx.usual).sortedByDescending { it.perWeek }
        // What the user does every week is in their history too: a fixed session replaces one usual session of its kind.
        val fixedKinds = g.profile.fixedSessions.groupingBy { it.kind }.eachCount()
        val sessions = usual.flatMap { u -> List((u.perWeek.roundToInt().coerceAtLeast(1) - (fixedKinds[u.kind] ?: 0)).coerceAtLeast(0)) { u } }
        val remaining = g.profile.sessionsPerWeek?.let { (it - g.profile.fixedSessions.size).coerceAtLeast(0) } ?: sessions.size
        val toPlace = sessions.take(remaining.coerceAtMost(MAX_SESSIONS))

        val placed = base.toMutableList()
        val candidates = g.days.filter { it >= g.today }
        for (u in toPlace) {
            val free = candidates.filter { Guardrails.isFreeDay(placed, it) }
            if (free.size <= 1 && free.isNotEmpty() && placed.none { it.date == free.single() }) break // keep one day without a workout
            for (day in order(candidates, placed)) {
                val w = PlanWorkout(
                    date = day, kind = u.kind, title = Words.kind(u.kind, language), intensity = Intensity.NORMAL,
                    start = u.typicalStart ?: DEFAULT_START, minutes = u.medianMinutes.coerceIn(PlannedMinutes.MIN, PlannedMinutes.MAX), why = null,
                )
                val others = placed.filter { it.date == day }
                val slot = if (Guardrails.fitsCalendar(w, g) && !g.isPast(day, w.start) && others.none { Guardrails.overlaps(it, w) }) w.start
                else PlanFixer.nearestSlot(w, others, g)
                if (slot != null && others.size < Guardrails.MAX_PER_DAY) {
                    placed += w.copy(start = slot)
                    break
                }
            }
        }
        return PlanFixer.fix(PlanContent(PlanSource.FALLBACK, reason, Words.fallbackFocus(language), placed, emptyList()), g)
    }

    /** Days with the fewest workouts first, then the day farthest from any day that has one, then the earlier day. */
    private fun order(days: List<LocalDate>, placed: List<PlanWorkout>): List<LocalDate> {
        val busyDays = placed.map { it.date }.distinct()
        return days.sortedWith(
            compareBy<LocalDate> { d -> placed.count { it.date == d } }
                .thenByDescending { d -> busyDays.minOfOrNull { abs(ChronoUnit.DAYS.between(it, d)) } ?: Long.MAX_VALUE }
                .thenBy { it },
        )
    }
}
