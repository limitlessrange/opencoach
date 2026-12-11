package dev.garmincoach.stub

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/** Garmin's HRV baseline band, constant for the whole synthetic history. */
internal object HrvBand {
    const val LOW_UPPER = 45
    const val BALANCED_LOW = 52
    const val BALANCED_UPPER = 75
}

/** One synthetic calendar day, with FULL-day totals. Today's partial totals are scaled by the responses. */
internal class Day(
    val date: LocalDate,
    val rel: Long,
    val sleepScore: Int,
    val sleepSeconds: Int,
    val deepSeconds: Int,
    val remSeconds: Int,
    val awakeSeconds: Int,
    val sleepStart: Instant,
    val sleepEnd: Instant,
    val hrv: Int,
    /** False while Garmin has not established the HRV baseline band (ADR 0004: HRV is then BASELINE_NOT_READY). */
    val hrvBaseline: Boolean,
    val restingHr: Int?,
    val steps: Int,
    val stressAverage: Int,
    val stressMax: Int,
    val stressRestSeconds: Int,
    val stressLowSeconds: Int,
    val stressMediumSeconds: Int,
    val stressHighSeconds: Int,
    val bodyBatteryWake: Int,
    val bodyBatteryMin: Int,
    val bodyBatteryEndOfDay: Int,
    val bodyBatteryCharged: Int,
    val bodyBatteryDrained: Int,
    val baseModerateMinutes: Int,
    val restingCalories: Int,
    val baseActiveCalories: Int,
    val activities: List<ActivityPlan>,
    /** Garmin's sleep need of the night before [date], in minutes. */
    val sleepNeedMinutes: Int = Scenarios.SLEEP_NEED_MINUTES,
) {
    val lightSeconds: Int get() = sleepSeconds - deepSeconds - remSeconds
}

/**
 * The synthetic history: a pure function of (seed, date) and of "today" (the scenarios are relative to it). Values use
 * round, textbook ranges (sleep score 60-90, HRV 40-80 ms, resting HR 48-60) and are never derived from real data.
 */
internal class Days(private val seed: Long, private val zone: ZoneId, val today: LocalDate, private val scenario: StubScenario = StubScenario.DEFAULT) {
    private val noise = Noise(seed)

    fun rel(date: LocalDate): Long = ChronoUnit.DAYS.between(today, date)

    /** ADR 0020: the Sunday that ends the judged week. */
    private val judgedSunday: LocalDate = Scenarios.judgedSunday(today)

    /** F1: how fast VO2 max rises per day. */
    val vo2PerDay: Double = if (scenario == StubScenario.FITTER) Scenarios.FITTER_VO2_PER_DAY else Scenarios.DEFAULT_VO2_PER_DAY

    /** True for the 4 weeks up to the judged Sunday (the "then" window ends 28 days before it). */
    private fun inLastFourWeeks(date: LocalDate) = date.isAfter(judgedSunday.minusDays(28))

    /** F1: -1 / +1 for resting HR and +2 / -2 for HRV around the step 28 days before the judged Sunday. */
    private fun fitterShift(date: LocalDate, shift: Int) =
        if (scenario != StubScenario.FITTER) 0 else if (inLastFourWeeks(date)) shift else -shift

    /** F3: the judged week's poor nights, so that at most 2 of its 7 mornings recover. */
    private fun watchBad(date: LocalDate) =
        (scenario == StubScenario.WATCH && ChronoUnit.DAYS.between(date, judgedSunday) in Scenarios.watchBadDaysBack) || earlyBad(date)

    /**
     * F4 (ADR 0020 W15: WATCH needs a body sign): every day of the current week before today is a poor night, so that fewer than
     * half of the 7 mornings up to today recover. The settled week and today itself (a good day) are untouched.
     */
    private fun earlyBad(date: LocalDate) = scenario == StubScenario.EARLY_WATCH && date.isAfter(judgedSunday) && rel(date) < 0L

    /** F3: resting HR is up for the 4 weeks up to today. */
    private fun watchRise(date: LocalDate) = if (scenario == StubScenario.WATCH && inLastFourWeeks(date)) Scenarios.WATCH_RESTING_HR_RISE else 0

    /** True when Garmin has any data for [date]: inside the window, not in the gap, not in the future. */
    fun hasData(date: LocalDate): Boolean = rel(date).let {
        Scenarios.inWindow(it) && !Scenarios.gap(it) && (scenario != StubScenario.NEW || Scenarios.newUserDay(it))
    }

    /** ADR 0014 T3: the whole `new` history is in the onboarding shape. */
    private fun onboarding(rel: Long) = Scenarios.onboarding(rel) || scenario == StubScenario.NEW

    /**
     * ADR 0014 T1: today in `good-day`; ADR 0020: also in `fitter`, `watch` and `early-watch`, so that the call is GO before the
     * week caps it and the fixtures carry WEEK_FITTER / WEEK_CAREFUL instead of two worse signs crowding them out.
     */
    private fun goodToday(rel: Long) = rel == 0L && scenario in GOOD_TODAY

    /** The rounded means of the seven days before [date] that have data: a day "just like your week" (T1). */
    private class Usual(val score: Int, val hrv: Int, val restingHr: Int?, val bodyBatteryWake: Int)

    /** F4: today stays "just like your week" of the default history, the poor nights of [earlyBad] do not drag it down. */
    private val usualSource: Days? by lazy { if (scenario == StubScenario.EARLY_WATCH) Days(seed, zone, today) else null }

    private fun usualBefore(date: LocalDate): Usual {
        val week = (1L..7L).mapNotNull { (usualSource ?: this).day(date.minusDays(it)) }
        return Usual(
            score = week.map { it.sleepScore }.average().roundToInt(),
            hrv = week.map { it.hrv }.average().roundToInt(),
            restingHr = week.mapNotNull { it.restingHr }.takeIf { it.isNotEmpty() }?.average()?.roundToInt(),
            bodyBatteryWake = week.map { it.bodyBatteryWake }.average().roundToInt(),
        )
    }

    fun day(date: LocalDate): Day? = if (hasData(date)) build(date, rel(date)) else null

    /** The HRV of the night before [date], or null when there is no data that day. */
    fun hrv(date: LocalDate): Int? = if (hasData(date)) hrvOf(date, rel(date)) else null

    /** Mean of the last seven nights ending at [date] that have a value, rounded. */
    fun hrvWeeklyAverage(date: LocalDate): Int? =
        (0L..6L).mapNotNull { hrv(date.minusDays(it)) }.takeIf { it.isNotEmpty() }?.average()?.roundToInt()

    /** Mean resting HR of the last seven days ending at [date] that have a value, rounded. */
    fun restingHrWeeklyAverage(date: LocalDate): Int? =
        (0L..6L).mapNotNull { day(date.minusDays(it))?.restingHr }.takeIf { it.isNotEmpty() }?.average()?.roundToInt()

    /** 0 on the first day of the basketball streak, 6 on the last. */
    private fun streakDay(rel: Long): Int = (rel - STREAK_START).toInt()

    /** ADR 0011 section 3 (REST_PAID_OFF scenario): yesterday and today are fixed, whatever the weekday. */
    private fun restPaid(rel: Long) = scenario == StubScenario.REST_PAID_OFF && (rel == -1L || rel == 0L)

    private fun sleepScoreOf(date: LocalDate, rel: Long): Int {
        val s = noise.signed(date, "sleep")
        return when {
            restPaid(rel) -> if (rel == -1L) 45 else 82
            watchBad(date) -> 61 + (3 * noise.unit(date, "sleep-bad")).roundToInt()
            Scenarios.yogaWeek(rel) -> 87 + (2 * s).roundToInt()
            Scenarios.basketballStreak(rel) -> 66 - streakDay(rel) // 66 down to 60
            isBadDay(date) -> 61 + (3 * noise.unit(date, "sleep-bad")).roundToInt()
            else -> 70 + (10 * s).roundToInt()
        } - if (!restPaid(rel) && afterTuesdayStrength(date, rel)) Scenarios.STRENGTH_SLEEP_DIP else 0
    }

    /** S3: a Wednesday on the rhythm whose Tuesday evening strength session took place. */
    private fun afterTuesdayStrength(date: LocalDate, rel: Long) =
        date.dayOfWeek == DayOfWeek.WEDNESDAY && Scenarios.rhythmDay(rel) && Scenarios.rhythmDay(rel - 1)

    /** S2: a Sunday on the rhythm whose Saturday run took place. */
    private fun afterSaturdayRun(date: LocalDate, rel: Long) =
        date.dayOfWeek == DayOfWeek.SUNDAY && Scenarios.rhythmDay(rel) && Scenarios.rhythmDay(rel - 1)

    /**
     * A scattered poor night (about 12% of normal days), so the readiness history is not flat. Never on the S2/S3 dip days:
     * a dip on top of a poor night would read as a different scenario (a TAKE_IT_EASY day outside the streak).
     */
    private fun isBadDay(date: LocalDate) = watchBad(date) || isScatteredBadDay(date)

    private fun isScatteredBadDay(date: LocalDate) =
        noise.unit(date, "bad-day") < 0.12 && !(date.dayOfWeek == DayOfWeek.SUNDAY && afterSaturdayRun(date, rel(date))) &&
            !afterTuesdayStrength(date, rel(date))

    private fun hrvOf(date: LocalDate, rel: Long): Int {
        val s = noise.signed(date, "hrv")
        return when {
            restPaid(rel) -> if (rel == -1L) 40 else 62
            watchBad(date) -> 48 + (2 * s).roundToInt()
            Scenarios.yogaWeek(rel) -> 72 + (2 * s).roundToInt()
            Scenarios.basketballStreak(rel) -> (STREAK_HRV[streakDay(rel)] + 0.5 * s).roundToInt()
            isBadDay(date) -> 48 + (2 * s).roundToInt()
            else -> 56 + (8 * s).roundToInt()
        } - (if (!restPaid(rel) && afterSaturdayRun(date, rel)) Scenarios.RUN_DIP_HRV else 0) +
            fitterShift(date, Scenarios.FITTER_HRV_SHIFT)
    }

    private fun restingHrOf(date: LocalDate, rel: Long): Int? {
        val s = noise.signed(date, "rhr")
        return when {
            onboarding(rel) -> null
            restPaid(rel) -> if (rel == -1L) 62 else 50
            watchBad(date) -> 57 + s.roundToInt()
            Scenarios.yogaWeek(rel) -> 49 + s.roundToInt()
            Scenarios.basketballStreak(rel) -> STREAK_RESTING_HR[streakDay(rel)]
            isBadDay(date) -> 57 + s.roundToInt()
            else -> 53 + (2 * s).roundToInt()
        }?.let {
            it + (if (!restPaid(rel) && afterSaturdayRun(date, rel)) Scenarios.RUN_DIP_RESTING_HR else 0) +
                watchRise(date) - fitterShift(date, Scenarios.FITTER_RESTING_HR_SHIFT)
        }
    }

    private fun build(date: LocalDate, rel: Long): Day {
        val usual = if (goodToday(rel)) usualBefore(date) else null
        val score = usual?.score ?: sleepScoreOf(date, rel)
        val sleepSeconds = if (usual != null) {
            Scenarios.GOOD_DAY_SLEEP_SECONDS
        } else {
            roundTo60(25_200 + (score - 74) * 240 + (900 * noise.signed(date, "sleep-length")).roundToInt())
        }
        val deep = roundTo60((sleepSeconds * 0.18).roundToInt())
        val rem = roundTo60((sleepSeconds * 0.22).roundToInt())
        val awake = roundTo60(1_200 + (600 * noise.signed(date, "awake")).roundToInt())
        val bedtime = date.minusDays(1).atTime(LocalTime.of(23, 0)).plusMinutes((30 * noise.signed(date, "bedtime")).roundToInt().toLong())
        val sleepStart = bedtime.atZone(zone).toInstant()
        val sleepEnd = sleepStart.plusSeconds((sleepSeconds + awake).toLong())

        val bbWake = usual?.bodyBatteryWake ?: when {
            restPaid(rel) -> if (rel == -1L) 25 else 70
            watchBad(date) -> 45 + (5 * noise.signed(date, "bb")).roundToInt()
            Scenarios.yogaWeek(rel) -> 92 + (3 * noise.signed(date, "bb")).roundToInt()
            Scenarios.basketballStreak(rel) -> (STREAK_BODY_BATTERY[streakDay(rel)] + 2 * noise.signed(date, "bb")).roundToInt()
            isBadDay(date) -> 45 + (5 * noise.signed(date, "bb")).roundToInt()
            else -> 30 + ((score - 60) * 1.6 + 3 * noise.signed(date, "bb")).roundToInt()
        }.coerceIn(5, 100)
        val bbMin = (if (Scenarios.basketballStreak(rel)) 8 else if (Scenarios.yogaWeek(rel)) 28 else 18) + (4 * noise.signed(date, "bb-min")).roundToInt()
        val bbEnd = bbMin + 6 + (3 * noise.unit(date, "bb-end")).roundToInt()
        val activities = activitiesOf(date, rel)

        val stressAvg = when {
            usual != null -> Scenarios.GOOD_DAY_STRESS
            Scenarios.basketballStreak(rel) -> 36 + (3 * noise.signed(date, "stress")).roundToInt()
            Scenarios.yogaWeek(rel) -> 20 + (2 * noise.signed(date, "stress")).roundToInt()
            else -> 28 + (5 * noise.signed(date, "stress")).roundToInt()
        }
        val high = 600 + (stressAvg - 20) * 120
        val medium = 7_200 + (stressAvg - 20) * 200
        val low = 21_600
        val stepBase = when {
            Scenarios.basketballStreak(rel) -> 11_000
            Scenarios.yogaWeek(rel) -> 7_000
            else -> 9_000
        }
        return Day(
            date = date,
            rel = rel,
            sleepScore = score,
            sleepSeconds = sleepSeconds,
            deepSeconds = deep,
            remSeconds = rem,
            awakeSeconds = awake,
            sleepStart = sleepStart,
            sleepEnd = sleepEnd,
            hrv = usual?.hrv ?: hrvOf(date, rel),
            hrvBaseline = !onboarding(rel),
            restingHr = if (usual != null) usual.restingHr else restingHrOf(date, rel),
            steps = roundTo10(stepBase + (activities.size * 800) + (2_000 * noise.signed(date, "steps")).roundToInt()),
            stressAverage = stressAvg,
            stressMax = (75 + 10 * noise.signed(date, "stress-max")).roundToInt(),
            stressRestSeconds = 86_400 - low - medium - high,
            stressLowSeconds = low,
            stressMediumSeconds = medium,
            stressHighSeconds = high,
            bodyBatteryWake = bbWake,
            bodyBatteryMin = bbMin,
            bodyBatteryEndOfDay = bbEnd,
            bodyBatteryCharged = bbWake - bbMin + 8,
            bodyBatteryDrained = bbWake - bbEnd + 8,
            baseModerateMinutes = 15 + (10 * noise.unit(date, "moderate")).roundToInt(),
            restingCalories = 1_750 + (100 * noise.signed(date, "kcal-rest")).roundToInt(),
            baseActiveCalories = 350 + (100 * noise.signed(date, "kcal-active")).roundToInt(),
            activities = activities,
            sleepNeedMinutes = when {
                usual != null -> Scenarios.GOOD_DAY_NEED_MINUTES
                Scenarios.basketballStreak(rel) -> Scenarios.SLEEP_NEED_MINUTES + Scenarios.STREAK_EXTRA_NEED_MINUTES
                else -> Scenarios.SLEEP_NEED_MINUTES
            },
        )
    }

    /**
     * ADR 0015 section 7: the strength session of [activity] (rank 0 = the newest strength activity of the window), or null
     * for any other activity. Computed from the same plans the days are built from.
     */
    fun strengthSession(activity: ActivityPlan): StrengthSessionPlan? {
        if (activity.kind != ActivityKind.STRENGTH) return null
        val rank = strengthIds.indexOf(activity.id)
        return if (rank < 0) null else StrengthScenario.planFor(rank)
    }

    /** Ids of all strength activities in the window, newest first. */
    private val strengthIds: List<Long> by lazy {
        generateSequence(today) { it.minusDays(1) }
            .takeWhile { Scenarios.inWindow(rel(it)) }
            .filter(::hasData)
            .flatMap { date -> activitiesOf(date, rel(date)).filter { it.kind == ActivityKind.STRENGTH }.sortedByDescending { it.start } }
            .map { it.id }
            .toList()
    }

    /** One activity a day in the two scenario weeks, otherwise a fixed weekly rhythm, plus the scenario sessions. */
    private fun activitiesOf(date: LocalDate, rel: Long): List<ActivityPlan> {
        if (scenario == StubScenario.REST_PAID_OFF && rel == -1L) return emptyList() // a real rest day
        if ((scenario == StubScenario.GOOD_DAY || scenario == StubScenario.FITTER) && rel == -1L) return emptyList() // T1: nothing hard yesterday
        if (scenario == StubScenario.NO_TRAINING && Scenarios.noTrainingDay(rel)) return emptyList() // T7
        val walk = if (Scenarios.walkDay(rel)) walkOf(date) else null
        // The walk owns its time: a rhythm session that would overlap it is not planned on that day.
        val regular = regularActivities(date, rel).filter { walk == null || !it.end.isAfter(walk.start) || !it.start.isBefore(walk.end) }
        val extra = extraActivities(date, rel, firstIndex = regular.size)
        return regular + extra + listOfNotNull(walk?.let { walkOf(date, firstIndex = regular.size + extra.size) })
    }

    /** S6: 20 minutes exactly, 07:40 local (after the latest possible wake, 07:39). */
    private fun walkOf(date: LocalDate, firstIndex: Int = 0) =
        ActivityPlan.create(noise, date, firstIndex, ActivityKind.WALK, LocalTime.of(7, 40), 20, zone, durationJitterSeconds = 0)

    /** S5: the newest [Scenarios.HIKE_COUNT] Fridays that [Scenarios.hikeCandidate] allows. */
    private val hikeDays: Set<LocalDate> =
        generateSequence(today) { it.minusDays(1) }
            .takeWhile { Scenarios.inWindow(rel(it)) }
            .filter { it.dayOfWeek == DayOfWeek.FRIDAY && Scenarios.hikeCandidate(rel(it)) }
            .take(Scenarios.HIKE_COUNT)
            .toSet()

    /** The scenario sessions on top of the rhythm. Both record heart rate for 150 s after stop (ADR 0007 recovery drops). */
    private fun extraActivities(date: LocalDate, rel: Long, firstIndex: Int): List<ActivityPlan> = when {
        Scenarios.lateNightRide(rel) ->
            listOf(ActivityPlan.create(noise, date, firstIndex, ActivityKind.RIDE, LocalTime.of(21, 30), 160, zone, RECOVERY_SECONDS))
        Scenarios.eveningYesterday(rel) ->
            listOf(ActivityPlan.create(noise, date, firstIndex, ActivityKind.BASKETBALL, LocalTime.of(19, 0), 60, zone, RECOVERY_SECONDS))
        else -> emptyList()
    }.let { scenarioSessions -> scenarioSessions + loadWeek(date, firstIndex + scenarioSessions.size) }

    /** ADR 0020 F3 and F4: the extra sessions that make the judged week (F3) or the current week (F4) heavy. */
    private fun loadWeek(date: LocalDate, index: Int): List<ActivityPlan> {
        val back = ChronoUnit.DAYS.between(date, judgedSunday)
        return when {
            scenario == StubScenario.WATCH && back in 0L..6L ->
                listOf(ActivityPlan.create(noise, date, index, ActivityKind.RIDE, LocalTime.NOON, Scenarios.WATCH_EXTRA_RIDE_MINUTES, zone))
            scenario == StubScenario.EARLY_WATCH && back < 0L && !date.isAfter(today) -> {
                // the same load on every day after the judged Sunday; a Monday cannot carry it all (150 minutes at most)
                val daysAfter = ChronoUnit.DAYS.between(judgedSunday, today).toDouble()
                val minutes = (Scenarios.EARLY_WATCH_TOTAL_LOAD / daysAfter / ActivityKind.BASKETBALL.loadPerMinute).roundToInt()
                    .coerceIn(Scenarios.EARLY_WATCH_MIN_MINUTES, Scenarios.EARLY_WATCH_MAX_MINUTES)
                listOf(ActivityPlan.create(noise, date, index, ActivityKind.BASKETBALL, LocalTime.of(4, 0), minutes, zone))
            }
            else -> emptyList()
        }
    }

    private fun regularActivities(date: LocalDate, rel: Long): List<ActivityPlan> {
        if (scenario == StubScenario.LONG_DAY) {
            // N14: on every Sunday, whatever the scenario weeks do, the long ride (exact length, no jitter: the carb guide's LONG class
            // turns on the minutes), and the Monday after it is a REST day.
            when (date.dayOfWeek) {
                DayOfWeek.SUNDAY -> return listOf(
                    ActivityPlan.create(
                        noise, date, 0, ActivityKind.RIDE, Scenarios.longDayRideStart, Scenarios.LONG_DAY_RIDE_MINUTES, zone,
                        RECOVERY_SECONDS, durationJitterSeconds = 0,
                    ),
                )
                DayOfWeek.MONDAY -> return emptyList()
                else -> Unit
            }
        }
        val (kind, time, minutes) = when {
            Scenarios.basketballStreak(rel) -> Triple(ActivityKind.BASKETBALL, LocalTime.of(19, 0), 60)
            Scenarios.yogaWeek(rel) -> Triple(ActivityKind.YOGA, LocalTime.of(7, 30), 40)
            else -> when (date.dayOfWeek) {
                DayOfWeek.MONDAY -> Triple(ActivityKind.RUN, LocalTime.of(7, 0), 45)
                DayOfWeek.TUESDAY -> Triple(ActivityKind.STRENGTH, LocalTime.of(19, 30), 45)
                DayOfWeek.WEDNESDAY -> Triple(ActivityKind.RIDE, LocalTime.of(17, 30), 70)
                DayOfWeek.THURSDAY -> Triple(ActivityKind.STRENGTH, LocalTime.of(7, 0), 45)
                DayOfWeek.FRIDAY -> if (date in hikeDays) Triple(ActivityKind.HIKE, LocalTime.of(10, 0), 90) else return emptyList()
                DayOfWeek.SATURDAY -> Triple(ActivityKind.RUN, LocalTime.of(8, 0), 75)
                else -> return emptyList()
            }
        }
        return listOf(ActivityPlan.create(noise, date, 0, kind, time, minutes, zone))
    }

    /** The unit noise of [date] for [key]: the same stream the day was built from (used for per-minute heart rate). */
    fun noise(date: LocalDate, key: String, salt: Long = 0): Double = noise.signed(date, key, salt)

    private companion object {
        val GOOD_TODAY = setOf(StubScenario.GOOD_DAY, StubScenario.FITTER, StubScenario.WATCH, StubScenario.EARLY_WATCH)
        const val STREAK_START = -20L
        const val RECOVERY_SECONDS = 150

        // Fatigue builds up over the streak: the last days are the worst of the history (still inside the textbook ranges).
        // Resting HR starts below the usual 53 and sits at 55 on day -17, then spikes to 60 on -15/-14 against that low 7-day baseline
        // (RESTING_HR sub-score 100 - 10 * delta). Day -17 stays below READY (design direction cites it) and -15/-14 stay <= 44.
        val STREAK_HRV = listOf(56, 55, 53, 51, 46, 40, 40)
        val STREAK_RESTING_HR = listOf(49, 49, 50, 55, 52, 62, 62)
        val STREAK_BODY_BATTERY = listOf(55, 50, 45, 40, 33, 24, 20)
    }

    private fun roundTo60(seconds: Int) = (seconds / 60.0).roundToInt() * 60

    private fun roundTo10(value: Int) = (value / 10.0).roundToInt() * 10
}
