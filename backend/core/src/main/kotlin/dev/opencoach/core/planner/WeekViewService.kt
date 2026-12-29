package dev.opencoach.core.planner

import dev.opencoach.core.call.CallLevel
import dev.opencoach.core.food.FuelAdvice
import dev.opencoach.core.plan.IsoWeeks
import dev.opencoach.core.plan.PlanMeal
import dev.opencoach.core.plan.PlanStatus
import dev.opencoach.core.plan.PlanWorkout
import dev.opencoach.core.plan.Proposal
import dev.opencoach.core.plan.ProposalStatus
import dev.opencoach.core.plan.WeekPlan
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.weight.WeighDays
import dev.opencoach.core.weight.WeighInState
import dev.opencoach.core.weight.WeightService
import dev.opencoach.core.weight.port.WeightQueries
import dev.opencoach.core.model.DateRange
import dev.opencoach.core.model.UserId
import dev.opencoach.core.checkin.port.CheckinQueries
import dev.opencoach.core.profile.port.CoachProfileQueries
import dev.opencoach.core.planner.port.CoachStatusQueries
import dev.opencoach.core.plan.MealSlot
import dev.opencoach.core.planner.port.PlanOverrideRepository
import dev.opencoach.core.planner.port.WeekPlanRepository
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

enum class WeekViewKind { DRAFT, ACCEPTED, NONE }

data class DayView(
    val date: LocalDate,
    val busy: List<LocalSpan>,
    val allDayBusy: Boolean,
    val workouts: List<PlanWorkout>,
    val meals: List<PlanMeal>,
    val checkinEnergy: Int?,
    /** Only on today. */
    val callLevel: CallLevel?,
    /** ADR 0022 F15.5: the person's fixed meals of this weekday; [meals] no longer holds a plan meal of those slots. */
    val fixedMeals: List<FixedMealOfDay> = emptyList(),
    /** ADR 0022 F25.2: PLANNED or DONE on a day of the current weigh plan, null on any other day. */
    val weighIn: WeighInState? = null,
)

/** One fixed meal on a day of the week view (ADR 0022 F15.5). */
data class FixedMealOfDay(val fixedMealId: String, val slot: MealSlot, val name: String, val kcal: Double)

/** An OPEN proposal with the workout as it is now (R6). */
data class ProposalView(val proposal: Proposal, val workout: PlanWorkout)

data class WeekView(
    val weekStart: LocalDate,
    val view: WeekViewKind,
    val accepted: WeekPlan?,
    val draft: WeekPlan?,
    val days: List<DayView>,
    val proposals: List<ProposalView>,
    /** R6: the accepted plan's workouts of today, also while a draft is open. */
    val acceptedToday: List<PlanWorkout>,
    val coachEnabled: Boolean,
    val coachAvailable: Boolean,
    val providerName: String?,
    /** ADR 0022 F22: the fuelling advice of a long session by item id (`PlanWorkout.id`, negative for an item that is not a plan row); empty with the guide off. */
    val fuel: Map<Long, FuelAdvice> = emptyMap(),
    /** ADR 0051 section 6.3: the Sunday message, only on this week on a Monday and next week on a Sunday; null = none. */
    val message: WeekMessage? = null,
    /** The plan the Sunday job made for this week, whether its message counts or not (`sunday` of `accepted` and `draft`). */
    val sundayPlanId: Long? = null,
) {
    val weekEnd: LocalDate get() = weekStart.plusDays(6)
}

/** `GET /api/week` (ADR 0021 section 9, R4, R6). */
class WeekViewService(
    private val plans: WeekPlanRepository,
    private val profiles: CoachProfileQueries,
    private val checkins: CheckinQueries,
    private val contexts: PlannerContexts,
    private val signals: PlannerSignalSource,
    private val coach: CoachStatusQueries,
    private val clock: Clock,
    private val zone: ZoneId,
    private val staleAfter: java.time.Duration = WeekPlannerService.DEFAULT_STALE_AFTER,
    /** ADR 0025 A15: the one-day overrides (a skipped fixed session, a one-off session); null = none are read. */
    private val overrides: PlanOverrideRepository? = null,
    /** ADR 0025 A19 a: matches the occurrence items to activities (the one place, shared with the coach); null = not matched. */
    private val sessions: WeekSessions? = null,
    /** ADR 0022 F22: the weight the fuelling advice is based on (goal weight, else current); null = no advice is given. */
    private val weights: WeightService? = null,
    /** ADR 0022 F25.2: the dates of the week that have a Garmin weigh-in (DONE); null = no weigh-in is read (a planned day is PLANNED). */
    private val weighIns: WeightQueries? = null,
    /** ADR 0051 step 2: the Sunday message; null = none is served. */
    private val messages: WeekMessageService? = null,
) {
    fun currentWeek(): LocalDate = IsoWeeks.mondayOf(LocalDate.now(clock.withZone(zone)))

    fun week(userId: UserId, weekStart: LocalDate): WeekView {
        val today = LocalDate.now(clock.withZone(zone))
        val cutoff = clock.instant().minus(staleAfter)
        var ofWeek = plans.plansOfWeek(userId, weekStart)
        // R25.5: started_at is never before created_at, so a GENERATING plan created after the cut-off cannot be stale: the
        // UPDATE only runs when this week holds one that might be (a read of the week's plans no longer writes).
        if (ofWeek.any { it.status == PlanStatus.GENERATING && it.createdAt < cutoff }) {
            plans.failStale(userId, cutoff, clock.instant())
            ofWeek = plans.plansOfWeek(userId, weekStart)
        }
        val accepted = ofWeek.lastOrNull { it.status == PlanStatus.ACCEPTED }
        val draft = ofWeek.lastOrNull { it.status == PlanStatus.GENERATING || it.status == PlanStatus.DRAFT || it.status == PlanStatus.FAILED }
        val shown = draft ?: accepted
        val view = when {
            draft != null -> WeekViewKind.DRAFT
            accepted != null -> WeekViewKind.ACCEPTED
            else -> WeekViewKind.NONE
        }
        val workouts = shown?.let { plans.workouts(userId, it.id) }.orEmpty()
        val meals = shown?.let { plans.meals(userId, it.id) }.orEmpty()
        val profile = profiles.find(userId) ?: CoachProfile()
        val sig = signals.signals(userId)
        val g = contexts.guardrails(userId, weekStart, profile, sig)
        val energies = checkins.range(userId, DateRange(weekStart, weekStart.plusDays(6))).associate { it.date to it.energy }
        val acceptedWorkouts = if (accepted != null && accepted.id == shown?.id) workouts else accepted?.let { plans.workouts(userId, it.id) }.orEmpty()
        // ADR 0025 A15: the items Vandaag and the coach read: the accepted plan's, or the fixed sessions of the profile without one, with the one-day overrides.
        val rows = overrides?.inRange(userId, weekStart, weekStart.plusDays(6)).orEmpty()
        val unmatched = PlanSessions.effective(profile, weekStart, accepted?.let { acceptedWorkouts }, rows, today)
        // A19 a: an occurrence item that is still planned and matches an activity reads DONE (nothing is stored); one activity read.
        val effective = sessions?.matched(userId, weekStart, unmatched) ?: unmatched
        val matchedByOccurrence = effective.filter { it.occurrenceId != null }.associateBy { it.occurrenceId }
        // A draft with items is shown as it is (plus the one-offs); a GENERATING or FAILED one with no accepted plan has none, so the derived items show (A17 d).
        val draftItems = if (draft != null && (draft.status == PlanStatus.DRAFT || accepted != null)) {
            workouts + PlanSessions.extras(weekStart, rows).map { matchedByOccurrence[it.occurrenceId] ?: it }
        } else null
        // F25.2: every view reads the CURRENT plan (no history); the weigh-ins are read only when there is a plan.
        val weighed = if (profile.weighDays.isEmpty()) emptySet() else weighIns?.readings(userId, weekStart, weekStart.plusDays(6))?.map { it.date }?.toSet().orEmpty()
        val days = g.days.map { d ->
            val b = g.busyOn(d)
            val fixed = profile.fixedMeals.filter { it.appliesOn(d) }
            DayView(
                d, b.spans, b.allDay, (draftItems ?: effective).filter { it.date == d }.sortedBy { it.start },
                meals.filter { m -> m.date == d && fixed.none { it.slot == m.slot } }.sortedBy { it.slot },
                energies[d], sig.callLevel.takeIf { d == today },
                fixedMeals = fixed.map { FixedMealOfDay(it.id, it.slot, it.name, it.kcal) }.sortedBy { it.slot },
                weighIn = WeighDays.state(d, profile.weighDays, weighed),
            )
        }
        val proposals = accepted?.let { a ->
            // A chat proposal lasts one local day (R28.1, R29.4): an earlier day's is hidden here, judged on the read path.
            plans.proposals(userId, a.id, ProposalStatus.OPEN)
                .filterNot { it.trigger.lastsItsDay && it.createdAt.atZone(zone).toLocalDate() != today }
                .mapNotNull { p -> acceptedWorkouts.firstOrNull { it.id == p.workoutId }?.let { ProposalView(p, it) } }
                .filterNot { tooLate(it, LocalDateTime.now(clock.withZone(zone))) }
        }.orEmpty()
        val status = coach.status(userId)
        val refKg = if (profile.carbGuide) weights?.trend(userId)?.let { it.goalKg ?: it.avg7Kg ?: it.latestKg } else null
        val shownItems = days.flatMap { it.workouts } + effective.filter { it.date == today }
        val fuel = shownItems.mapNotNull { w -> FuelAdvice.of(w, profile.carbGuide, refKg)?.let { w.id to it } }.toMap()
        val sunday = messages?.of(userId, weekStart, ofWeek) { days.flatMap { it.workouts } }
        return WeekView(
            weekStart, view, accepted, draft, days, proposals,
            acceptedToday = effective.filter { it.date == today }.sortedBy { it.start },
            coachEnabled = profile.enabled, coachAvailable = status.available, providerName = status.providerName,
            fuel = fuel, message = sunday?.message, sundayPlanId = sunday?.sundayPlanId,
        )
    }

    /** ADR 0048 R37: the clock already refuses this proposal: a session that has started changes only to rest (R26.2), one that is over not at all. */
    private fun tooLate(view: ProposalView, now: LocalDateTime): Boolean {
        val start = view.workout.date.atTime(view.workout.start)
        val until = if (view.proposal.change.rest) start.plusMinutes(view.workout.minutes.toLong()) else start
        return view.workout.date < now.toLocalDate() || until <= now
    }
}
