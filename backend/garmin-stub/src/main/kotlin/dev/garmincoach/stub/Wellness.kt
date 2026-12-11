package dev.garmincoach.stub

import dev.garmincoach.garmin.model.ActivitySummaryDTO
import dev.garmincoach.garmin.model.ActivityTypeDTO
import dev.garmincoach.garmin.model.BaselineScoreDTO
import dev.garmincoach.garmin.model.BodyBatteryActivityEventDTO
import dev.garmincoach.garmin.model.BodyBatteryDailyReportDTO
import dev.garmincoach.garmin.model.BodyBatteryV2DTO
import dev.garmincoach.garmin.model.BodyBatteryValueDescriptorDTO
import dev.garmincoach.garmin.model.CaloriesV2DTO
import dev.garmincoach.garmin.model.ConnectUuid
import dev.garmincoach.garmin.model.DailyHeartRateDTO
import dev.garmincoach.garmin.model.DailySleepDTO
import dev.garmincoach.garmin.model.EventTypeDTO
import dev.garmincoach.garmin.model.FitnessAgeComponent
import dev.garmincoach.garmin.model.FitnessAgeDTO
import dev.garmincoach.garmin.model.HeartRateV2DTO
import dev.garmincoach.garmin.model.HeartRateValueDescriptorDTO
import dev.garmincoach.garmin.model.HeartRateZonesDTO
import dev.garmincoach.garmin.model.HrvSummaryDTO
import dev.garmincoach.garmin.model.IntensityMinutesV2DTO
import dev.garmincoach.garmin.model.MaxMetDTO
import dev.garmincoach.garmin.model.MovementV2DTO
import dev.garmincoach.garmin.model.MovementValueV2DTO
import dev.garmincoach.garmin.model.MultiValueWellnessChartItemDTO
import dev.garmincoach.garmin.model.SleepNeedDTO
import dev.garmincoach.garmin.model.SleepScoreItem
import dev.garmincoach.garmin.model.StressV2DTO
import dev.garmincoach.garmin.model.SummarizedActivityDTO
import dev.garmincoach.garmin.model.SummaryDTO
import dev.garmincoach.garmin.model.UserDailySummaryV2DTO
import dev.garmincoach.garmin.model.VO2MaxDTO
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Builds the response bodies of one moment ([now]) from the generated Garmin models. The cumulative fields of today
 * (steps, intensity minutes, stress durations, Body Battery charged/drained, calories) scale with the local
 * time-of-day fraction; every other day is complete.
 */
internal class Wellness(private val days: Days, private val zone: ZoneId, private val now: Instant) {

    private val todayFraction = now.atZone(zone).toLocalTime().toSecondOfDay() / SECONDS_PER_DAY

    private fun fraction(date: LocalDate) = if (date == days.today) todayFraction else 1.0

    private fun part(full: Int, date: LocalDate) = (full * fraction(date)).roundToInt()

    /** Activities that have ended; an activity still running or not yet started is not in Garmin yet. */
    fun completedActivities(day: Day): List<ActivityPlan> = day.activities.filter { !it.end.isAfter(now) }

    fun dailySummary(day: Day): UserDailySummaryV2DTO {
        val done = completedActivities(day)
        val isToday = day.date == days.today
        val steps = part(day.steps, day.date)
        val activityKcal = done.sumOf { it.calories }
        val active = part(day.baseActiveCalories, day.date) + activityKcal
        val resting = part(day.restingCalories, day.date)
        val rhr = day.restingHr
        return UserDailySummaryV2DTO(
            uuid = UUID.nameUUIDFromBytes("stub-daily-summary-${day.date}".toByteArray()),
            userProfilePk = USER_PROFILE,
            calendarDate = day.date,
            source = UserDailySummaryV2DTO.Source.garmin,
            includesWellnessData = true,
            includesActivityData = done.isNotEmpty(),
            movement = MovementV2DTO(steps = MovementValueV2DTO(goal = STEP_GOAL, value = steps, distanceInMeters = steps * 0.75)),
            calories = CaloriesV2DTO(burnedResting = resting, burnedActive = active, burnedTotal = resting + active),
            heartRate = HeartRateV2DTO(
                minValue = (rhr ?: 55) - 5,
                maxValue = maxOf(done.maxOfOrNull { it.maxHr } ?: 0, 125),
                restingValue = rhr,
            ),
            intensityMinutes = IntensityMinutesV2DTO(
                goal = WEEKLY_INTENSITY_GOAL,
                moderate = part(day.baseModerateMinutes, day.date) + done.sumOf { it.moderateMinutes },
                vigorous = done.sumOf { it.vigorousMinutes },
            ),
            stress = StressV2DTO(
                avgLevel = day.stressAverage,
                maxLevel = day.stressMax,
                qualifier = if (day.stressAverage < 25) StressV2DTO.Qualifier.calm else StressV2DTO.Qualifier.balanced,
                totalDurationInMillis = part(MILLIS_PER_DAY, day.date),
                restDurationInMillis = part(day.stressRestSeconds, day.date) * 1000,
                lowStressDurationInMillis = part(day.stressLowSeconds, day.date) * 1000,
                mediumStressDurationInMillis = part(day.stressMediumSeconds, day.date) * 1000,
                highStressDurationInMillis = part(day.stressHighSeconds, day.date) * 1000,
            ),
            bodyBattery = BodyBatteryV2DTO(
                minValue = day.bodyBatteryMin,
                maxValue = day.bodyBatteryWake,
                // The spec has a minimum of 5 for both; shortly after midnight the scaled value would be 0.
                chargedValue = part(day.bodyBatteryCharged, day.date).coerceAtLeast(MIN_BODY_BATTERY_DELTA),
                drainedValue = part(day.bodyBatteryDrained, day.date).coerceAtLeast(MIN_BODY_BATTERY_DELTA),
                // Today's latest value is the last point of the curve the report serves (ADR 0034 section 3.7).
                latestValue = if (isToday) bodyBatteryCurve(day)(curveEnd(day)) else day.bodyBatteryEndOfDay,
                endOfDayValue = if (isToday) null else day.bodyBatteryEndOfDay,
            ),
        )
    }

    fun sleep(day: Day): DailySleepDTO {
        val offsetMillis = zone.rules.getOffset(day.sleepStart).totalSeconds * 1000L
        val score = day.sleepScore
        return DailySleepDTO(
            id = day.sleepEnd.toEpochMilli(),
            userProfilePK = USER_PROFILE,
            calendarDate = day.date.toString(),
            sleepTimeSeconds = day.sleepSeconds,
            napTimeSeconds = 0,
            sleepWindowConfirmed = true,
            // D2: epoch milliseconds, and the "local" ones are shifted by the zone offset, as Garmin sends them.
            sleepStartTimestampGMT = day.sleepStart.toEpochMilli(),
            sleepEndTimestampGMT = day.sleepEnd.toEpochMilli(),
            sleepStartTimestampLocal = day.sleepStart.toEpochMilli() + offsetMillis,
            sleepEndTimestampLocal = day.sleepEnd.toEpochMilli() + offsetMillis,
            deepSleepSeconds = day.deepSeconds,
            lightSleepSeconds = day.lightSeconds,
            remSleepSeconds = day.remSeconds,
            awakeSleepSeconds = day.awakeSeconds,
            averageSpO2Value = 95.0,
            averageRespirationValue = 14.0,
            awakeCount = 1 + score % 3,
            avgSleepStress = 15.0 + (day.stressAverage - 20) / 2.0,
            avgHeartRate = (day.restingHr ?: 55) - 3.0,
            sleepScores = mapOf(
                "overall" to SleepScoreItem(value = score, qualifierKey = qualifier(score)),
                "totalDuration" to SleepScoreItem(
                    value = (score - 2).coerceIn(0, 100),
                    qualifierKey = qualifier(score - 2),
                    optimalStart = 25_200.0,
                    optimalEnd = 28_800.0,
                ),
                "stress" to SleepScoreItem(value = (100 - day.stressAverage).coerceIn(0, 100), qualifierKey = qualifier(100 - day.stressAverage)),
            ),
            sleepNeed = SleepNeedDTO(baseline = Scenarios.SLEEP_NEED_MINUTES, actual = day.sleepNeedMinutes),
            sleepVersion = 2,
            sleepScoreFeedback = feedbackOf(day),
            sleepScoreInsight = insightOf(day),
        )
    }

    /** ADR 0011 section 4: a few of the Garmin codes, by score band; the 70-74 nights have none (NONE), so "no line" is shown too. */
    private fun feedbackOf(day: Day) = when {
        day.sleepScore >= 85 -> DailySleepDTO.SleepScoreFeedback.POSITIVE_HIGHLY_RECOVERING
        day.sleepScore >= 75 -> DailySleepDTO.SleepScoreFeedback.POSITIVE_OPTIMAL_STRUCTURE
        day.sleepScore >= 70 -> DailySleepDTO.SleepScoreFeedback.NONE
        day.sleepScore >= 60 -> DailySleepDTO.SleepScoreFeedback.NEGATIVE_LIGHT
        else -> DailySleepDTO.SleepScoreFeedback.NEGATIVE_SHORT_AND_NONRECOVERING
    }

    /** The morning after the late ride says so; otherwise by the previous day's stress; calm middle days have none. */
    private fun insightOf(day: Day) = when {
        Scenarios.lateNightRide(day.rel - 1) -> DailySleepDTO.SleepScoreInsight.NEGATIVE_LATE_EXERCISE
        day.stressAverage >= 33 -> DailySleepDTO.SleepScoreInsight.NEGATIVE_STRESSFUL_DAY
        day.stressAverage <= 23 -> DailySleepDTO.SleepScoreInsight.POSITIVE_RESTFUL_DAY
        else -> DailySleepDTO.SleepScoreInsight.NONE
    }

    /** Garmin's bands: 90+ excellent, 80-89 good, 60-79 fair, below poor. */
    private fun qualifier(score: Int) = when {
        score >= 90 -> "EXCELLENT"
        score >= 80 -> "GOOD"
        score >= 60 -> "FAIR"
        else -> "POOR"
    }

    fun hrv(day: Day): HrvSummaryDTO {
        val status = when {
            !day.hrvBaseline -> HrvSummaryDTO.Status.NONE
            day.hrv >= HrvBand.BALANCED_LOW -> HrvSummaryDTO.Status.BALANCED
            day.hrv >= HrvBand.LOW_UPPER -> HrvSummaryDTO.Status.UNBALANCED
            else -> HrvSummaryDTO.Status.LOW
        }
        val phrase = when (status) {
            HrvSummaryDTO.Status.BALANCED -> HrvSummaryDTO.FeedbackPhrase.HRV_BALANCED_1
            HrvSummaryDTO.Status.UNBALANCED -> HrvSummaryDTO.FeedbackPhrase.HRV_UNBALANCED_1
            HrvSummaryDTO.Status.LOW -> HrvSummaryDTO.FeedbackPhrase.HRV_LOW_1
            else -> HrvSummaryDTO.FeedbackPhrase.ONBOARDING_1
        }
        return HrvSummaryDTO(
            createTimeStamp = LocalDateTime.ofInstant(day.sleepEnd.plusSeconds(300), zone).format(CREATE_TIME),
            calendarDate = day.date.toString(),
            weeklyAvg = days.hrvWeeklyAverage(day.date),
            lastNightAvg = day.hrv,
            lastNight5MinHigh = day.hrv + 28,
            baseline = if (day.hrvBaseline) {
                BaselineScoreDTO(HrvBand.LOW_UPPER, HrvBand.BALANCED_LOW, HrvBand.BALANCED_UPPER, markerValue = day.hrv / 100f)
            } else {
                null
            },
            status = status,
            feedbackPhrase = phrase,
        )
    }

    /** Null when Garmin has no Body Battery report for the day (the scenario's "no reports" days). */
    fun bodyBattery(day: Day, chunks: Int = 0): BodyBatteryDailyReportDTO? {
        if (Scenarios.noBodyBatteryReport(day.rel)) return null
        val dayStart = day.date.atStartOfDay(zone)
        val dayEnd = day.date.plusDays(1).atStartOfDay(zone)
        val wake = day.sleepEnd.plusSeconds(WAKE_SAMPLE_DELAY_SECONDS)
        val declineEnd = day.date.atTime(LocalTime.of(23, 50)).atZone(zone).toInstant()
        val afternoon = listOf(LocalTime.of(10, 0), LocalTime.of(13, 30), LocalTime.of(17, 0), LocalTime.of(21, 0), LocalTime.of(23, 50))
            .map { day.date.atTime(it).atZone(zone).toInstant() }
        val declining = afternoon.map { at ->
            val progress = (at.epochSecond - wake.epochSecond).toDouble() / (declineEnd.epochSecond - wake.epochSecond)
            at to day.bodyBatteryWake - ((day.bodyBatteryWake - day.bodyBatteryEndOfDay) * progress).roundToInt()
        }
        // Sleep, and Body Battery at wake, are complete on today (ADR 0006 section 2); only the daytime decline grows.
        val points = if (chunks > 0) {
            chunkedPoints(day, chunks)
        } else {
            listOf(day.sleepStart to day.bodyBatteryMin + 12, wake to day.bodyBatteryWake) +
                declining.filter { (at, _) -> !at.isAfter(now) }
        }
        return BodyBatteryDailyReportDTO(
            date = day.date,
            charged = part(day.bodyBatteryCharged, day.date),
            drained = part(day.bodyBatteryDrained, day.date),
            startTimestampGMT = utc(dayStart.toInstant()),
            endTimestampGMT = utc(dayEnd.toInstant()),
            startTimestampLocal = dayStart.toLocalDateTime(),
            endTimestampLocal = dayEnd.toLocalDateTime(),
            bodyBatteryValuesArray = points.map { (at, level) -> listOf(at.toEpochMilli(), level) },
            bodyBatteryValueDescriptorDTOList = listOf(
                BodyBatteryValueDescriptorDTO(0, "timestamp"),
                BodyBatteryValueDescriptorDTO(1, "bodyBatteryLevel"),
            ),
            bodyBatteryActivityEvent = bodyBatteryEvents(day),
        )
    }

    /** The last moment the curve of [day] reaches: now on today (but never before the wake sample), the day's end otherwise. */
    private fun curveEnd(day: Day): Instant =
        if (day.date == days.today) maxOf(now, day.sleepEnd.plusSeconds(WAKE_SAMPLE_DELAY_SECONDS))
        else day.date.plusDays(1).atStartOfDay(zone).toInstant()

    /**
     * A deterministic smooth Body Battery curve of [day] (ADR 0034 section 3.7): the night charges from the sleep floor to
     * the wake value at the wake sample, the day declines to the end-of-day value at 23:50, every activity after wake
     * drains its `bodyBatteryDifference` while it runs and gives it back over the next hour, and on some days a nap
     * adds a bump. Never below the day's minimum, never above 100.
     */
    private fun bodyBatteryCurve(day: Day): (Instant) -> Int {
        val wake = day.sleepEnd.plusSeconds(WAKE_SAMPLE_DELAY_SECONDS)
        val declineEnd = day.date.atTime(LocalTime.of(23, 50)).atZone(zone).toInstant()
        val night = day.bodyBatteryMin + SLEEP_FLOOR_OFFSET
        val dips = day.activities.filter { !it.start.isBefore(wake) }
        val hasNap = (days.noise(day.date, "bb-nap-day") + 1) / 2 < NAP_DAY_SHARE
        val napStart = day.date.atTime(NAP_START).atZone(zone).toInstant()
            .plusSeconds(((days.noise(day.date, "bb-nap-start") + 1) / 2 * NAP_START_SPREAD_MINUTES).toLong() * 60)
        val napEnd = napStart.plusSeconds(NAP_MINUTES * 60)
        fun fraction(from: Instant, to: Instant, at: Instant) =
            ((at.epochSecond - from.epochSecond).toDouble() / (to.epochSecond - from.epochSecond).coerceAtLeast(1)).coerceIn(0.0, 1.0)
        return { at ->
            // Body Battery peaks around waking: it reaches the wake value when the sleep ends (the instant the app's nearest-point
            // rule of ADR 0004 aims at) and holds it until the wake sample, so the nearest point always carries that value.
            val base = if (at < day.sleepEnd) {
                val floor = minOf(night, day.bodyBatteryWake)
                floor + (day.bodyBatteryWake - floor) * fraction(day.sleepStart, day.sleepEnd, at)
            } else if (at < wake) {
                day.bodyBatteryWake.toDouble()
            } else {
                day.bodyBatteryWake - (day.bodyBatteryWake - day.bodyBatteryEndOfDay) * fraction(wake, declineEnd, at)
            }
            val drained = dips.sumOf {
                -it.bodyBatteryDifference * fraction(it.start, it.end, at) * (1 - fraction(it.end, it.end.plusSeconds(DIP_RECOVERY_SECONDS), at))
            }
            val napped = if (hasNap) NAP_GAIN * fraction(napStart, napEnd, at) * (1 - fraction(napEnd, napEnd.plusSeconds(NAP_FADE_SECONDS), at)) else 0.0
            // The floor never lifts the wake value above what it is (a day may wake below its own minimum).
            (base - drained + napped).roundToInt().coerceIn(minOf(day.bodyBatteryMin, day.bodyBatteryWake), MAX_BODY_BATTERY)
        }
    }

    /**
     * The report of [chunks] intervals: per interval up to [curveEnd] its low and its high, each with its own timestamp
     * (one point when both fall on the same moment). The wake sample is usually the high of its interval and is always
     * added when it is before the end. The interval that contains the end gives the curve's last point and the older
     * point farthest from it, so the last point's level is today's `latestValue`.
     */
    private fun chunkedPoints(day: Day, chunks: Int): List<Pair<Instant, Int>> {
        val curve = bodyBatteryCurve(day)
        val dayStart = day.date.atStartOfDay(zone).toInstant()
        val dayMillis = day.date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - dayStart.toEpochMilli()
        val limit = curveEnd(day)
        val wake = day.sleepEnd.plusSeconds(WAKE_SAMPLE_DELAY_SECONDS)
        val points = mutableListOf<Pair<Instant, Int>>()
        for (i in 0 until chunks) {
            val from = dayStart.plusMillis(dayMillis * i / chunks)
            val to = dayStart.plusMillis(dayMillis * (i + 1) / chunks)
            if (from.isAfter(limit)) break
            val isLast = limit.isBefore(to)
            val upper = if (isLast) limit else to
            val span = upper.toEpochMilli() - from.toEpochMilli()
            val candidates = (0 until CHUNK_SAMPLES).map { from.plusMillis(span * it / CHUNK_SAMPLES) }
                .let { if (wake >= from && wake < upper) listOf(wake) + it else it }
                .map { it to curve(it) }
            if (isLast) {
                val latest = limit to curve(limit)
                val farthest = candidates.maxByOrNull { abs(it.second - latest.second) }
                if (farthest != null && farthest.second != latest.second) points += farthest
                points += latest
            } else {
                // Ties: the low is the earliest, the high the wake sample if it ties, else the latest, so a flat stretch still
                // gives two points per interval.
                val low = candidates.minWith(compareBy<Pair<Instant, Int>>({ it.second }, { it.first }))
                val high = candidates.maxWith(compareBy<Pair<Instant, Int>>({ it.second }, { it.first == wake }, { it.first }))
                points += if (low.first == high.first) listOf(low) else listOf(low, high)
            }
        }
        // The wake sample is always there when it is before the curve's end (ADR 0034 3.7: Body Battery at wake stays what it is),
        // also when the end falls in its interval.
        if (wake <= limit && wake >= dayStart) points += wake to curve(wake)
        // The end of sleep too: the app's nearest-point rule (ADR 0004) aims at it, so a point sits exactly there.
        if (day.sleepEnd <= limit && day.sleepEnd >= dayStart) points += day.sleepEnd to curve(day.sleepEnd)
        return points.distinctBy { it.first }.sortedBy { it.first }
    }

    /**
     * ADR 0010 section 9: a SLEEP event per night, an ACTIVITY event per completed activity, and RECOVERY events (the
     * J4 moments on yesterday, a random one on about three days in four elsewhere; today's only once it has ended).
     */
    private fun bodyBatteryEvents(day: Day): List<BodyBatteryActivityEventDTO> {
        val offsetMillis = zone.rules.getOffset(day.sleepStart).totalSeconds * 1000
        fun event(type: String, start: Instant, durationSeconds: Long, impact: Int, feedback: String? = null) = BodyBatteryActivityEventDTO(
            eventType = type,
            eventStartTimeGmt = utc(start),
            timezoneOffset = offsetMillis,
            durationInMilliseconds = durationSeconds * 1000,
            bodyBatteryImpact = impact,
            feedbackType = feedback,
        )
        val sleep = event(
            "SLEEP", day.sleepStart, day.sleepEnd.epochSecond - day.sleepStart.epochSecond,
            day.bodyBatteryWake - (day.bodyBatteryMin + SLEEP_FLOOR_OFFSET),
        )
        val activities = completedActivities(day).map {
            event("ACTIVITY", it.start, it.durationSeconds.toLong(), it.bodyBatteryDifference, "EXERCISE_TRAINING_EFFECT_${it.aerobicEffect.toInt()}")
        }
        val recoveries: List<BodyBatteryActivityEventDTO> = if (Scenarios.momentsDay(day.rel)) {
            Scenarios.momentEvents.map {
                event(it.type, day.date.atTime(it.startLocal).atZone(zone).toInstant(), it.minutes * 60L, it.impact)
            }
        } else if ((days.noise(day.date, "bb-recovery-day") + 1) / 2 < Scenarios.RECOVERY_DAY_SHARE) {
            val spread = (days.noise(day.date, "bb-recovery-start") + 1) / 2
            val start = day.date.atTime(LocalTime.of(13, 0)).plusMinutes((spread * RECOVERY_START_SPREAD_MINUTES / 5).toLong() * 5)
            val minutes = RECOVERY_MIN_MINUTES + ((days.noise(day.date, "bb-recovery-length") + 1) / 2 * RECOVERY_EXTRA_MINUTES).toInt()
            val impact = RECOVERY_MIN_IMPACT + ((days.noise(day.date, "bb-recovery-impact") + 1) / 2 * RECOVERY_IMPACT_SPREAD).toInt()
            listOf(event("RECOVERY", start.atZone(zone).toInstant(), minutes * 60L, impact))
        } else {
            emptyList()
        }
        fun ended(e: BodyBatteryActivityEventDTO) =
            e.eventStartTimeGmt?.toInstant(ZoneOffset.UTC)?.plusMillis(e.durationInMilliseconds ?: 0)?.isAfter(now) != true
        return (listOf(sleep) + activities + recoveries.filter(::ended))
            .sortedBy { it.eventStartTimeGmt }
    }

    fun stress(day: Day) = MultiValueWellnessChartItemDTO(
        calendarDate = day.date,
        propertyValues = mapOf(
            "overallStressLevel" to BigDecimal(day.stressAverage),
            "restStressDuration" to BigDecimal(part(day.stressRestSeconds, day.date)),
            "lowStressDuration" to BigDecimal(part(day.stressLowSeconds, day.date)),
            "mediumStressDuration" to BigDecimal(part(day.stressMediumSeconds, day.date)),
            "highStressDuration" to BigDecimal(part(day.stressHighSeconds, day.date)),
        ),
    )

    /** VO2 max changes with a run (generic) or a ride (cycling), so only those days have a row. */
    fun vo2Max(day: Day): MaxMetDTO? {
        val done = completedActivities(day)
        val precise = (50.0 + (day.rel + Scenarios.WINDOW_DAYS) * days.vo2PerDay).let { (it * 10).roundToInt() / 10.0 }
        fun block(value: Double) = VO2MaxDTO(calendarDate = day.date.toString(), vo2MaxPreciseValue = value, vo2MaxValue = value.roundToInt().toDouble())
        val generic = if (done.any { it.kind == ActivityKind.RUN }) block(precise) else null
        val cycling = if (done.any { it.kind == ActivityKind.RIDE }) block(precise - 2.0) else null
        return if (generic == null && cycling == null) null else MaxMetDTO(generic = generic, cycling = cycling)
    }

    fun dailyHeartRate(day: Day): DailyHeartRateDTO {
        val dayStart = day.date.atStartOfDay(zone).toInstant()
        val dayEnd = day.date.plusDays(1).atStartOfDay(zone).toInstant()
        val withNullCells = day.rel in Scenarios.nullHeartRateCellDays
        val done = completedActivities(day)
        val rows = generateSequence(dayStart) { it.plusSeconds(HEART_RATE_STEP_SECONDS) }
            .takeWhile { it < dayEnd && !it.isAfter(now) }
            .mapIndexed { i, at ->
                // D6: Garmin sends a null cell for a minute without a reading.
                listOf<Any?>(at.toEpochMilli(), if (withNullCells && i % NULL_CELL_EVERY == NULL_CELL_AT) null else heartRateAt(day, done, at, i))
            }
            .toList()
        val values = rows.mapNotNull { it[1] as Int? }
        return DailyHeartRateDTO(
            userProfilePK = USER_PROFILE,
            calendarDate = day.date,
            startTimestampGMT = utc(dayStart),
            endTimestampGMT = utc(dayEnd.minusSeconds(1)),
            startTimestampLocal = LocalDateTime.ofInstant(dayStart, zone),
            endTimestampLocal = LocalDateTime.ofInstant(dayEnd.minusSeconds(1), zone),
            maxHeartRate = values.maxOrNull(),
            minHeartRate = values.minOrNull(),
            restingHeartRate = day.restingHr,
            lastSevenDaysAvgRestingHeartRate = days.restingHrWeeklyAverage(day.date),
            heartRateValueDescriptors = listOf(HeartRateValueDescriptorDTO(0, "timestamp"), HeartRateValueDescriptorDTO(1, "heartRate")),
            heartRateValues = rows,
        )
    }

    private fun heartRateAt(day: Day, done: List<ActivityPlan>, at: Instant, index: Int): Int {
        val resting = day.restingHr ?: DEFAULT_RESTING_HR
        done.firstOrNull { !at.isBefore(it.start) && at.isBefore(it.end) }?.let { activity ->
            return activity.heartRate[((at.epochSecond - activity.start.epochSecond) / ActivityPlan.SAMPLE_SECONDS).toInt()]
        }
        val jitter = days.noise(day.date, "hr-cell-$index")
        if (!at.isBefore(day.sleepStart) && at.isBefore(day.sleepEnd)) return (resting - 3 + 2 * jitter).roundToInt()
        val hourOfDay = at.atZone(zone).toLocalTime().toSecondOfDay() / 3_600.0
        val usual = resting + 14 + 8 * sin(PI * (hourOfDay - 6) / 16).coerceAtLeast(0.0) + 4 * jitter
        return (usual - Scenarios.momentHeartRateDrop(day.rel, at.atZone(zone).toLocalTime())).roundToInt()
    }

    fun fitnessAge(day: Day): FitnessAgeDTO {
        fun ageOn(rel: Long) = ((FITNESS_AGE_TODAY - rel * 0.02) * 10).roundToInt() / 10.0
        return FitnessAgeDTO(
            chronologicalAge = CHRONOLOGICAL_AGE,
            fitnessAge = ageOn(day.rel),
            achievableFitnessAge = 30.0,
            previousFitnessAge = ageOn(day.rel - 1),
            components = mapOf(
                "vigorousDaysAvg" to FitnessAgeComponent(
                    value = BigDecimal("2.5"),
                    targetValue = BigDecimal("3.0"),
                    improvementValue = BigDecimal("0.5"),
                    potentialAge = BigDecimal("1.2"),
                    priority = BigDecimal(2),
                    stale = false,
                    lastMeasurementDate = day.date.minusDays(1).toString(),
                    numOfWeeksForIm = 4,
                ),
            ),
            lastUpdated = "${day.date}T07:00:00.000",
        )
    }

    fun heartRateZones(): List<HeartRateZonesDTO> {
        val floors = HeartRateZoneFloors.DEFAULT
        return listOf(
            HeartRateZonesDTO(
                trainingMethod = HeartRateZonesDTO.TrainingMethod.HR_MAX,
                restingHeartRateUsed = 52,
                lactateThresholdHeartRateUsed = 165,
                zone1Floor = floors[0], zone2Floor = floors[1], zone3Floor = floors[2], zone4Floor = floors[3], zone5Floor = floors[4],
                maxHeartRateUsed = ActivityPlan.HR_MAX,
                restingHrAutoUpdateUsed = true,
                sport = HeartRateZonesDTO.Sport.DEFAULT,
            ),
            HeartRateZonesDTO(
                trainingMethod = HeartRateZonesDTO.TrainingMethod.HR_MAX,
                restingHeartRateUsed = 52,
                zone1Floor = 100, zone2Floor = 115, zone3Floor = 129, zone4Floor = 143, zone5Floor = 158,
                maxHeartRateUsed = 175,
                restingHrAutoUpdateUsed = true,
                sport = HeartRateZonesDTO.Sport.CYCLING,
            ),
        )
    }

    fun activitySummary(activity: ActivityPlan) = SummarizedActivityDTO(
        activityId = activity.id,
        activityUUID = uuidOf(activity),
        activityName = activity.kind.label,
        startTimeLocal = activity.startLocal.format(SEARCH_TIME),
        startTimeGMT = utc(activity.start).format(SEARCH_TIME),
        activityType = ActivityTypeDTO(activity.kind.typeId, activity.kind.typeKey, activity.kind.parentTypeId),
        eventType = EventTypeDTO(EVENT_UNCATEGORIZED_ID, "uncategorized"),
        distance = activity.distanceMeters,
        duration = activity.durationSeconds.toDouble(),
        elapsedDuration = activity.durationSeconds.toDouble(),
        movingDuration = activity.durationSeconds.toDouble(),
        calories = activity.calories.toDouble(),
        averageHR = activity.averageHr,
        maxHR = activity.maxHr.toDouble(),
        aerobicTrainingEffect = activity.aerobicEffect,
        anaerobicTrainingEffect = activity.kind.anaerobicEffect,
        activityTrainingLoad = activity.trainingLoad,
        hrTimeInZone1 = activity.zoneSeconds[0],
        hrTimeInZone2 = activity.zoneSeconds[1],
        hrTimeInZone3 = activity.zoneSeconds[2],
        hrTimeInZone4 = activity.zoneSeconds[3],
        hrTimeInZone5 = activity.zoneSeconds[4],
    )

    /** The detail uses `activityUUID` as an object and `.0`-suffixed time strings, as the spec and Garmin do. */
    fun activityDetail(activity: ActivityPlan) = ActivitySummaryDTO(
        activityId = activity.id,
        activityUUID = ConnectUuid(uuid = uuidOf(activity).toString()),
        activityName = activity.kind.label,
        activityTypeDTO = ActivityTypeDTO(activity.kind.typeId, activity.kind.typeKey, activity.kind.parentTypeId),
        summaryDTO = SummaryDTO(
            startTimeLocal = activity.startLocal.format(DETAIL_TIME),
            startTimeGMT = utc(activity.start).format(DETAIL_TIME),
            distance = activity.distanceMeters,
            duration = activity.durationSeconds.toDouble(),
            averageHR = activity.averageHr,
            maxHR = activity.maxHr.toDouble(),
            trainingEffect = activity.aerobicEffect,
            anaerobicTrainingEffect = activity.kind.anaerobicEffect,
            trainingEffectLabel = activity.kind.effectLabel,
            activityTrainingLoad = activity.trainingLoad,
            recoveryHeartRate = activity.recoveryHeartRate,
            differenceBodyBattery = activity.bodyBatteryDifference,
        ),
    )

    private fun uuidOf(activity: ActivityPlan) = UUID.nameUUIDFromBytes("stub-activity-${activity.id}".toByteArray())

    private fun utc(instant: Instant): LocalDateTime = LocalDateTime.ofInstant(instant, ZoneOffset.UTC)

    private companion object {
        const val SECONDS_PER_DAY = 86_400.0
        const val MILLIS_PER_DAY = 86_400_000
        const val USER_PROFILE = 1L
        const val MIN_BODY_BATTERY_DELTA = 5
        const val SLEEP_FLOOR_OFFSET = 12
        const val MAX_BODY_BATTERY = 100
        const val CHUNK_SAMPLES = 15
        const val DIP_RECOVERY_SECONDS = 3_600L
        const val NAP_DAY_SHARE = 0.35
        const val NAP_START_SPREAD_MINUTES = 90
        const val NAP_MINUTES = 30L
        const val NAP_FADE_SECONDS = 5_400L
        const val NAP_GAIN = 8.0
        val NAP_START: LocalTime = LocalTime.of(14, 0)
        const val RECOVERY_START_SPREAD_MINUTES = 240
        const val RECOVERY_MIN_MINUTES = 20
        const val RECOVERY_EXTRA_MINUTES = 26
        const val RECOVERY_MIN_IMPACT = 5
        const val RECOVERY_IMPACT_SPREAD = 9
        const val STEP_GOAL = 10_000
        const val WEEKLY_INTENSITY_GOAL = 150
        const val WAKE_SAMPLE_DELAY_SECONDS = 600L
        const val HEART_RATE_STEP_SECONDS = 120L
        const val NULL_CELL_EVERY = 36
        const val NULL_CELL_AT = 5
        const val DEFAULT_RESTING_HR = 55
        const val CHRONOLOGICAL_AGE = 40
        const val FITNESS_AGE_TODAY = 34.0
        const val EVENT_UNCATEGORIZED_ID = 9L
        val CREATE_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS")
        val SEARCH_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        val DETAIL_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.S")
    }
}
