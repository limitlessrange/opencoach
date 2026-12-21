package dev.opencoach.core.food

import dev.opencoach.core.garmin.GarminMode
import dev.opencoach.core.garmin.GarminModes
import dev.opencoach.core.model.UserId
import dev.opencoach.core.onboarding.ActiveFunctionsReader
import dev.opencoach.core.planner.CoachProfile
import dev.opencoach.core.planner.IsoWeeks
import dev.opencoach.core.planner.PlanWorkout
import dev.opencoach.core.planner.PlannedKind
import dev.opencoach.core.planner.WeekSessions
import dev.opencoach.core.port.BodyProfiles
import dev.opencoach.core.port.CoachProfileRepository
import dev.opencoach.core.port.DayBurn
import dev.opencoach.core.port.StoredTarget
import dev.opencoach.core.port.TargetQueries
import dev.opencoach.core.port.WorkoutQueries
import dev.opencoach.core.weight.WeightDirection
import dev.opencoach.core.weight.WeightService
import dev.opencoach.core.weight.WeightSlope
import dev.opencoach.core.weight.WeightTrend
import dev.opencoach.core.weight.port.WeightQueries
import dev.opencoach.core.workout.WorkoutActivity
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToLong

/**
 * The target of one day as the API shows it ([target].kcal null = no expenditure, source NONE). [weight] (ADR 0022 F24.5) is the
 * weight slope of the 28 days before [date] and its grip, from the weigh-ins as they are now. [needs] (ADR 0033 sections 5.4.5 and 9) says
 * what today's missing calorie start needs; null for every other day and whenever there is an `E_a` or `E_g`.
 */
data class DayTarget(val date: LocalDate, val target: Target, val weight: WeightSlope, val needs: TargetNeeds? = null)

/**
 * ADR 0031 A5: what T2's extra mode reads about the target's learning, over the 28 days before today: the complete log days
 * (ADR 0022 section 3) and the weight slope with its grip (F24.2).
 */
data class TargetLearning(val completeDays: Int, val weight: WeightSlope)

/** Where the notification planner gets [TargetLearning] from. Stores nothing. */
fun interface TargetLearningSource {
    fun learning(userId: UserId): TargetLearning
}

/** One row of `GET /api/food/target/history`. */
data class TargetHistoryDay(
    val date: LocalDate,
    val intakeKcal: Double?,
    val complete: Boolean,
    val weightAvg7Kg: Double?,
    val expenditureKcal: Double?,
    val source: ExpenditureSource,
    val targetKcal: Int?,
    /** ADR 0022 F22: the carb target of that day as it was stored (null = none). */
    val carbTargetG: Int? = null,
    /** ADR 0022 F37: what Garmin says the day burned (whole kcal), resting and active (add up to it), and eaten minus burned; null = none (mode other than CONNECTED too). */
    val burnedKcal: Int? = null,
    val burnedRestingKcal: Int? = null,
    val burnedActiveKcal: Int? = null,
    val balanceKcal: Int? = null,
    /** ADR 0022 F38.5: why the day does or does not count as complete; null without an intake. Every mode. */
    val logStatus: LogStatus? = null,
)

/** `GET /api/food/target/history`: the days, oldest first, and the ISO weeks whose Monday is among them (ADR 0022 F37.3). */
data class TargetHistory(val days: List<TargetHistoryDay>, val weeks: List<BalanceWeek>)


/**
 * The numbers the coach sees about eating (ADR 0022 section 5). Never a food name. [avg7IntakeKcal] is the mean intake of
 * the complete days among the last 7 days before today, [avg7TargetKcal] the mean stored target of those 7 days.
 * F22: [carbGuide] is the person's switch; the carb fields are null while it is off ([dayClass], [carbTargetG] and the rest
 * also when the day has no number); [trainingMinutesToday] is always given.
 */
data class NutritionFacts(
    val targetKcal: Int?,
    val proteinTargetG: Int?,
    val todayIntakeKcal: Double,
    val todayProteinG: Double?,
    val avg7IntakeKcal: Double?,
    val avg7TargetKcal: Double?,
    val completeDays7: Int,
    val source: ExpenditureSource,
    val carbGuide: Boolean = false,
    val carbTargetG: Int? = null,
    val carbGPerKg: Int? = null,
    val carbCapped: Boolean? = null,
    val dayClass: DayClass? = null,
    val todayCarbsG: Double? = null,
    val trainingMinutesToday: Int = 0,
    /** ADR 0022 F23: what the person wants the weight to do (null = not chosen), the pace and today's surplus; numbers and names only. */
    val weightDirection: WeightDirection? = null,
    val paceKgPerWeek: Double = 0.0,
    val surplusKcal: Int = 0,
) {
    companion object {
        val NONE = NutritionFacts(null, null, 0.0, null, null, null, 0, ExpenditureSource.NONE)
    }
}

/** Where the coach context gets [NutritionFacts] from (the planner depends on this, not on the service). */
fun interface NutritionFactsSource {
    fun nutrition(userId: UserId): NutritionFacts
}

/**
 * ADR 0022 sections 2, 3, 5 and 7 (F3): the expenditure estimate and the daily target, the one place that feeds
 * [ExpenditureEstimator] and [TargetCalculator].
 *
 * Persistence (decided in F3): TODAY's estimate and target are computed on read and stored in `food_target_day` (one row
 * per user and day, replaced on every read, so reads are idempotent). Earlier days are read from their stored row, which
 * is what the user was shown; a day nobody opened has no row (no target, no expenditure in the history). Besides reads,
 * the post-sync hook (ADR 0022 F7.4) stores today's row after every completed sync run, so the history does not depend on
 * opening the app; there is no other job. The smoothing of `E_a` uses the latest stored `E_a` of the 14 days before
 * today, and none yet means the measured value as it is. Days after today have no target.
 */
@Suppress("TooManyFunctions", "LongParameterList")
class TargetService(
    private val queries: TargetQueries,
    private val weightQueries: WeightQueries,
    private val weights: WeightService,
    private val profiles: CoachProfileRepository,
    /** ADR 0022 F22.2: the same session list Vandaag and Week show (accepted plan, fixed sessions, one-offs, matched to activities). */
    private val sessions: WeekSessions,
    /** The Garmin activities of today (the training day) and of the 7 days before (the long-day spread). */
    private val workouts: WorkoutQueries,
    private val clock: Clock,
    private val zone: ZoneId,
    /** ADR 0033 section 3.3: with Weekplan off today's plan gives no training adjustment; null = Weekplan on. */
    private val functions: ActiveFunctionsReader? = null,
    /** ADR 0033 section 5.4: the body data behind `E_b` and the floor's RMR; null = nobody has body data (no BODY source). */
    private val bodyProfiles: BodyProfiles? = null,
    /** ADR 0033 section 9: `targetNeeds: BODY` only for a mode other than CONNECTED; null = every user counts as CONNECTED. */
    private val modes: GarminModes? = null,
) : NutritionFactsSource, TargetLearningSource {
    fun today(): LocalDate = LocalDate.now(clock.withZone(zone))

    /**
     * The target of [date]: computed and stored for today, the stored one for an earlier day, null for a later day or a day without one.
     * The weight grip of an earlier day is computed from the weigh-ins of its window (it is not stored).
     */
    fun targetOf(userId: UserId, date: LocalDate): DayTarget? {
        val today = today()
        if (date.isAfter(today)) return null
        if (date == today) return computeToday(userId, today).let { DayTarget(date, it.target, it.estimate.weight, it.needs) }
        val stored = queries.storedBetween(userId, date, date).firstOrNull() ?: return null
        val guideOn = (profiles.find(userId) ?: CoachProfile()).carbGuide
        return DayTarget(date, stored.toTarget(guideOn), weightSlope(userId, date))
    }

    /** ADR 0031 A5: the complete log days and the weight grip of the 28 days before today; computes nothing else and stores nothing. */
    override fun learning(userId: UserId): TargetLearning {
        val today = today()
        val facts = dayFacts(userId, today.minusDays(ExpenditureEstimator.WINDOW_DAYS.toLong()), today.minusDays(1))
        return TargetLearning(ExpenditureEstimator.completeDays(today, facts).size, weightSlope(userId, today))
    }

    /** F24: the slope of the 28 days before [date]. */
    private fun weightSlope(userId: UserId, date: LocalDate): WeightSlope =
        ExpenditureEstimator.weightSlope(date, weighIns(userId, date))

    /** One weight per day (the latest reading) of the 56 days before [date]: the window and the 28 days a kept `E_a` looks back (F24.8.2). */
    private fun weighIns(userId: UserId, date: LocalDate): Map<LocalDate, Double> =
        WeightTrend.dailyValues(weightQueries.readings(userId, date.minusDays(ExpenditureEstimator.WEIGH_IN_LOOKBACK_DAYS.toLong()), date.minusDays(1)))

    /** One row per day of the last [weeks] weeks, oldest first, ending today. */
    fun history(userId: UserId, weeks: Int): List<TargetHistoryDay> = historyWithWeeks(userId, weeks).days

    /** [history] plus the mean difference per ISO week (ADR 0022 F37); both stay empty of burned numbers unless the mode is CONNECTED. */
    fun historyWithWeeks(userId: UserId, weeks: Int): TargetHistory {
        val today = today()
        computeToday(userId, today) // today's row exists and is current
        val from = today.minusDays(weeks * DAYS_PER_WEEK - 1L)
        val read = factsRead(userId, from, today)
        val facts = read.facts
        val avg7 = WeightTrend.avg7Lookup(weightQueries.readings(userId, from.minusDays(WEIGHT_LOOKBACK), today))
        val stored = queries.storedBetween(userId, from, today).associateBy { it.date }
        val guideOn = (profiles.find(userId) ?: CoachProfile()).carbGuide
        val connected = (modes?.mode(userId) ?: GarminMode.CONNECTED) == GarminMode.CONNECTED
        val range = generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(today) }.toList()
        val burned = if (connected) BurnedAndEaten.days(range.map { facts.getValue(it) }, today, read.burned[today]?.heartRateMeasured == true).associateBy { it.date } else emptyMap()
        val days = range.map { day ->
            val f = facts.getValue(day)
            val row = stored[day]
            val b = burned[day]
            TargetHistoryDay(
                day, f.intakeKcal, ExpenditureEstimator.isComplete(f), avg7(day), row?.expenditureKcal, row?.source ?: ExpenditureSource.NONE, row?.targetKcal,
                row?.carbTargetG.takeIf { guideOn },
                logStatus = ExpenditureEstimator.logStatus(f),
                burnedKcal = b?.burned?.kcal, burnedRestingKcal = b?.burned?.restingKcal, burnedActiveKcal = b?.burned?.activeKcal, balanceKcal = b?.balanceKcal,
            )
        }
        return TargetHistory(days, if (connected) BurnedAndEaten.weeks(burned.values.toList()) else emptyList())
    }

    override fun nutrition(userId: UserId): NutritionFacts {
        val today = today()
        val computed = computeToday(userId, today)
        val last7 = (1..ExpenditureEstimator.GARMIN_DAYS).map { today.minusDays(it.toLong()) }
        val complete = last7.mapNotNull { computed.facts[it] }.filter { ExpenditureEstimator.isComplete(it) }
        val targets = queries.storedBetween(userId, last7.last(), last7.first()).mapNotNull { it.targetKcal }
        val todayIntake = computed.todayIntake
        return NutritionFacts(
            targetKcal = computed.target.kcal,
            proteinTargetG = computed.target.proteinG,
            todayIntakeKcal = todayIntake.kcal,
            todayProteinG = todayIntake.proteinG,
            avg7IntakeKcal = complete.mapNotNull { it.intakeKcal }.takeIf { it.isNotEmpty() }?.average(),
            avg7TargetKcal = targets.takeIf { it.isNotEmpty() }?.average(),
            completeDays7 = complete.size,
            source = computed.target.source,
            carbGuide = computed.target.carbGuide == CarbGuideState.ON,
            carbTargetG = computed.target.carbs?.g,
            carbGPerKg = computed.target.carbs?.gPerKg,
            carbCapped = computed.target.carbs?.capped,
            dayClass = computed.target.dayClass.takeIf { computed.target.carbGuide == CarbGuideState.ON },
            todayCarbsG = todayIntake.carbsG.takeIf { computed.target.carbGuide == CarbGuideState.ON },
            trainingMinutesToday = computed.target.trainingMinutes,
            weightDirection = computed.target.direction,
            paceKgPerWeek = computed.target.paceKgPerWeek,
            surplusKcal = computed.target.surplusKcal.roundToLong().toInt(),
        )
    }

    /**
     * ADR 0022 F23 (design D77 section 4): the 7-day line of [date] ([WeekBalance.of] decides when there is one). Every day in the window
     * reads its stored target; a day nobody opened has none and is not counted. Call it after [targetOf] of the same date: that read
     * stores today's row.
     */
    fun weekBalance(userId: UserId, date: LocalDate): WeekBalance? {
        val today = today()
        if (date.isAfter(today)) return null
        val from = date.minusDays(WeekBalance.WINDOW_DAYS.toLong())
        val facts = dayFacts(userId, from, date)
        val targets = queries.storedBetween(userId, from, date).associate { it.date to it.targetKcal }
        return WeekBalance.of(date, today, facts, targets)
    }

    // ------------------------------------------------------------------------------------------------- today

    private class Computed(
        val target: Target,
        val facts: Map<LocalDate, DayFacts>,
        val todayIntake: DayIntake,
        val estimate: ExpenditureEstimate,
        val needs: TargetNeeds?,
    )

    private fun computeToday(userId: UserId, today: LocalDate): Computed {
        val from = today.minusDays(ExpenditureEstimator.WINDOW_DAYS.toLong())
        val (facts, intakes) = dayFactsAndIntakes(userId, from, today)
        val previous = queries.storedBetween(userId, today.minusDays(SMOOTHING_LOOKBACK), today.minusDays(1)).lastOrNull { it.adaptiveKcal != null }?.adaptiveKcal
        val trend = weights.trend(userId)
        // ADR 0033 section 5.4: E_b and the floor's RMR from body data with S2's W, only with a weigh-in of the last 30 days.
        val body = bodyProfiles?.find(userId)
        val bodyEstimate = body?.let { BodyEstimate.of(it, trend.avg7Kg ?: trend.latestKg, trend.latestDate, today) }
        val estimate = ExpenditureEstimator.estimate(today, facts, weighIns(userId, today), previous, bodyEstimate?.expenditureKcal)

        val profile = profiles.find(userId) ?: CoachProfile()
        // F22.2: the training day reads the list Vandaag and Week show, with the Garmin activities done today.
        // ADR 0033 section 3.3 (E21): with Weekplan off only the plan items drop out; the Garmin activities done today still classify the
        // day, and the long-day spread (done activities only) is the same as with Weekplan on.
        val weekOn = functions?.read(userId)?.week != false
        val week = if (weekOn) sessions.week(userId, IsoWeeks.mondayOf(today), profile) else emptyList()
        // The 7 days before are read only for the spread, which only the guide uses.
        val activities = activitiesByDate(userId, if (profile.carbGuide) today.minusDays(ExpenditureEstimator.GARMIN_DAYS.toLong()) else today, today)
        val day = TrainingDay.classify(week.filter { it.date == today }, activities[today].orEmpty())
        val priorLong = if (!profile.carbGuide) 0 else (1..ExpenditureEstimator.GARMIN_DAYS).sumOf { TrainingDay.longKcal(TrainingDay.classify(emptyList(), activities[today.minusDays(it.toLong())].orEmpty())) }
        val calculated = TargetCalculator.calculate(
            TargetInput(
                expenditureKcal = estimate.expenditureKcal,
                source = estimate.source,
                paceKgPerWeek = profile.weightPaceKgPerWeek,
                direction = profile.weightDirection,
                weightKg = trend.avg7Kg ?: trend.latestKg,
                avg7Kg = trend.avg7Kg,
                goalKg = trend.goalKg,
                bmrKcal = estimate.bmrKcal,
                intensity = day.strongest,
                day = day,
                carbGuide = profile.carbGuide,
                priorLongKcal = priorLong,
                bodyRestingKcal = bodyEstimate?.restingKcal,
            ),
        )
        val target = if (profile.carbGuide || !holdsLongKind(week)) calculated else calculated.copy(carbGuide = CarbGuideState.OFFER)
        queries.save(
            userId,
            StoredTarget(
                today, estimate.garminKcal, estimate.adaptiveKcal, target.expenditureKcal, target.kcal, target.proteinG,
                target.deficitKcal, target.trainingAdjustKcal, target.floorApplied, target.source,
                carbTargetG = target.carbs?.g, carbGPerKg = target.carbs?.gPerKg, carbGuideG = target.carbs?.guideG, carbCapped = target.carbs?.capped,
                carbRefKg = target.carbs?.refKg, carbDayClass = target.dayClass, trainingMinutes = target.trainingMinutes, longSpreadKcal = target.longSpreadKcal,
                direction = target.direction, paceKgPerWeek = target.paceKgPerWeek, surplusKcal = target.surplusKcal.roundToLong().toInt(), paceCap = target.paceCap,
            ),
            clock.instant(),
        )
        return Computed(target, facts, intakes.getValue(today), estimate, needs(userId, estimate.source, body, trend.latestDate, today))
    }

    /**
     * ADR 0033 section 9 `targetNeeds`: nothing while `E_a` or `E_g` gives the target; BODY without a body row when the mode is not CONNECTED;
     * WEIGHT with a body row but no weigh-in in the last 30 days; else nothing (a BODY target, or no calorie start that body data could give).
     */
    private fun needs(userId: UserId, source: ExpenditureSource, body: BodyProfile?, latestWeighIn: LocalDate?, today: LocalDate): TargetNeeds? = when {
        source == ExpenditureSource.ADAPTIVE || source == ExpenditureSource.GARMIN -> null
        body == null -> TargetNeeds.BODY.takeIf { (modes?.mode(userId) ?: GarminMode.CONNECTED) != GarminMode.CONNECTED }
        !BodyEstimate.hasRecentWeighIn(latestWeighIn, today) -> TargetNeeds.WEIGHT
        else -> null
    }

    /** The offer of the guide (F22 D5): this ISO week holds a counted run, ride or swim. */
    private fun holdsLongKind(week: List<PlanWorkout>): Boolean = week.any { TrainingDay.isCounted(it) && it.kind in OFFER_KINDS }

    /** The activities from [from] to [to], by the local date of their start. */
    private fun activitiesByDate(userId: UserId, from: LocalDate, to: LocalDate): Map<LocalDate, List<WorkoutActivity>> =
        workouts.startingBetween(userId, from.atStartOfDay(zone).toInstant(), to.plusDays(1).atStartOfDay(zone).toInstant())
            .groupBy { it.startTimeLocal?.toLocalDate() ?: it.startTime.atZone(zone).toLocalDate() }

    // ------------------------------------------------------------------------------------------------- facts

    private fun dayFacts(userId: UserId, from: LocalDate, to: LocalDate): Map<LocalDate, DayFacts> = dayFactsAndIntakes(userId, from, to).first

    private fun dayFactsAndIntakes(userId: UserId, from: LocalDate, to: LocalDate): Pair<Map<LocalDate, DayFacts>, Map<LocalDate, DayIntake>> =
        factsRead(userId, from, to).let { it.facts to it.intakes }

    /** What one read of the days gives; [burned] keeps Garmin's rows as they came (the history reads the heart-rate flag of today from it, no extra query). */
    private class FactsRead(val facts: Map<LocalDate, DayFacts>, val intakes: Map<LocalDate, DayIntake>, val burned: Map<LocalDate, DayBurn>)

    private fun factsRead(userId: UserId, from: LocalDate, to: LocalDate): FactsRead {
        val entries = queries.entriesBetween(userId, from, to).groupBy { it.date }
        val totals = queries.garminTotalsBetween(userId, from, to)
        val statements = queries.dayStatements(userId, from, to)
        // ADR 0022 F38.3: the ONE range read of Garmin's totals starts 28 days early, for the usual burn of the first days; those days are not returned.
        val burnedWithLookback = queries.burnedBetween(userId, from.minusDays(ExpenditureEstimator.USUAL_BURN_DAYS.toLong()), to)
        val days = generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(to) }.toList()
        val intakes = days.associateWith { DayIntakeRule.of(entries[it].orEmpty().map { e -> e.asIntake() }, totals[it]) }
        val facts = days.associateWith { day ->
            val burn: DayBurn? = burnedWithLookback[day]
            val intake = intakes.getValue(day)
            val usual = ExpenditureEstimator.usualBurn((1..ExpenditureEstimator.USUAL_BURN_DAYS).map { burnedWithLookback[day.minusDays(it.toLong())]?.totalKcal })
            val statement = statements[day]
            DayFacts(
                day, burn?.totalKcal, burn?.bmrKcal, intake.kcal.takeIf { intake.source != IntakeSource.NONE },
                incomplete = statement == DayStatement.INCOMPLETE, complete = statement == DayStatement.COMPLETE, usualBurnKcal = usual,
            )
        }
        return FactsRead(facts, intakes, burnedWithLookback.filterKeys { it in facts })
    }

    /** An earlier day: what was stored; the carb number shows only while the person has the guide on (F22: stored always, shown only when on). */
    private fun StoredTarget.toTarget(guideOn: Boolean) = Target(
        kcal = targetKcal, proteinG = proteinTargetG, source = source, expenditureKcal = expenditureKcal,
        deficitKcal = deficitKcal ?: 0.0, trainingAdjustKcal = trainingAdjustKcal ?: 0, floorApplied = floorApplied,
        longSpreadKcal = longSpreadKcal ?: 0, trainingMinutes = trainingMinutes ?: 0, dayClass = carbDayClass,
        carbGuide = if (guideOn) CarbGuideState.ON else CarbGuideState.OFF,
        carbs = if (guideOn) carbTarget() else null,
        direction = direction, paceKgPerWeek = paceKgPerWeek ?: 0.0, surplusKcal = (surplusKcal ?: 0).toDouble(), paceCap = paceCap,
        // Not stored (a column needs a migration and a port change, the lead's): the source BODY says the floor came from the body data,
        // anything else keeps the pre-E35 wording of the Garmin floor note.
        floorBasis = if (source == ExpenditureSource.BODY) FloorBasis.BODY else FloorBasis.GARMIN,
    )

    private fun StoredTarget.carbTarget(): CarbTarget? {
        val g = carbTargetG ?: return null
        val perKg = carbGPerKg ?: return null
        val day = carbDayClass ?: return null
        return CarbTarget(g, perKg, carbGuideG ?: g, carbCapped ?: false, day, carbRefKg ?: RefWeight.WEIGHT)
    }

    private companion object {
        val OFFER_KINDS = setOf(PlannedKind.RUN, PlannedKind.CYCLING, PlannedKind.SWIM)
        const val DAYS_PER_WEEK = 7L
        const val WEIGHT_LOOKBACK = 6L
        const val SMOOTHING_LOOKBACK = 14L
    }
}
