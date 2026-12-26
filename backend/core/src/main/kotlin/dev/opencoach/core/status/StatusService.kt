package dev.opencoach.core.status

import dev.opencoach.core.body.HealingRules
import dev.opencoach.core.model.Availability
import dev.opencoach.core.model.AvailabilityStatus
import dev.opencoach.core.model.AvailabilityUnit
import dev.opencoach.core.model.UserId
import dev.opencoach.core.body.BodyService
import dev.opencoach.core.call.CallAssembler
import dev.opencoach.core.call.CallBasis
import dev.opencoach.core.call.CallReason
import dev.opencoach.core.checkin.CheckinService
import dev.opencoach.core.dashboard.Dashboard
import dev.opencoach.core.dashboard.DashboardInputs
import dev.opencoach.core.dashboard.FactorKey
import dev.opencoach.core.dashboard.Mornings
import dev.opencoach.core.dashboard.Rounding
import dev.opencoach.core.dashboard.TrendDirection
import dev.opencoach.core.fitness.WeekInputs
import dev.opencoach.core.fitness.WeekVerdictService
import dev.opencoach.core.fitness.WeekVerdicts
import dev.opencoach.core.insights.InsightsService
import dev.opencoach.core.model.DateRange
import dev.opencoach.core.model.Vo2MaxSport
import dev.opencoach.core.body.port.BodyLogQueries
import dev.opencoach.core.fitness.port.FitnessAgePoint
import dev.opencoach.core.recovery.RecoveryRules
import dev.opencoach.core.workout.Intensity
import dev.opencoach.core.workout.TrainingEffect
import dev.opencoach.core.workout.port.ManualWorkoutQueries
import dev.opencoach.core.status.port.StatusQueries
import dev.opencoach.core.status.port.StatusSession
import dev.opencoach.core.workout.WorkoutResponseService
import java.math.BigDecimal
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * ADR 0014 `GET /api/status`: orchestration only, with ONE clock read (ADR 0009 B19). Every number comes from the
 * existing services (dashboards in one batch, the ADR 0009 call via [CallAssembler], ADR 0008 cards, ADR 0011 ranges)
 * and the pure rule objects of this package.
 */
class StatusService(
    private val inputs: DashboardInputs,
    private val body: BodyService,
    private val bodyLog: BodyLogQueries,
    private val checkins: CheckinService,
    workouts: WorkoutResponseService,
    private val insights: InsightsService,
    private val queries: StatusQueries,
    private val weeks: WeekVerdictService,
    private val clock: Clock,
    private val zone: ZoneId,
    /** Dev-only (`garmincoach.status.phase-override`); null in production. */
    private val phaseOverride: Phase? = null,
    /** ADR 0033 section 5.2: the call is check-in only without a key; null = CONNECTED. */
    modes: dev.opencoach.core.garmin.GarminModes? = null,
    /** ADR 0033 section 5.5: the person's own workouts count in the Verloop weeks' `sports` only; null = none are read. */
    private val manual: ManualWorkoutQueries? = null,
) {
    private val callAssembler = CallAssembler(workouts, modes)

    fun status(userId: UserId): Status {
        val now = Instant.now(clock)
        val today = LocalDate.ofInstant(now, zone)
        val localTime = now.atZone(zone).toLocalTime()

        // ONE read of everything the weekly verdict (ADR 0020) and the cards need; the dashboards window covers the history.
        val weekInputs = weeks.read(userId, today, HISTORY_WEEKS)
        val dash = weekInputs.dashboards
        val verdicts = weeks.evaluate(today, weekInputs, HISTORY_WEEKS)
        val dToday = dash.getValue(today)
        val dYesterday = dash.getValue(today.minusDays(1))
        val bodyToday = body.body(userId, today, now)
        val checkin = checkins.find(userId, today)
        val assembled = callAssembler.assemble(userId, today, dToday, dYesterday, bodyToday, checkin, verdicts.call())
        val call = assembled.call

        val sessions = queries.sessions(userId, DateRange(today.minusDays(SESSION_DAYS), today))
        val manualSessions = manual?.list(userId, today.minusDays(SESSION_DAYS), today, MANUAL_LIMIT).orEmpty()
        val firstStoredDay = weekInputs.firstStoredDay
        val rawDays = inputs.days(userId, DateRange(today.minusDays(RAW_DAYS), today)).associateBy { it.date }
        val bodyRows = bodyLog.all(userId)

        // Night and phase
        val nightStatus = NightArrival.status(dToday.sleep.duration.value != null, localTime)
        val (expectedAround, basis) = NightArrival.expected(queries.sleepArrivals(userId, DateRange(today.minusDays(NightArrival.WINDOW_DAYS), today.minusDays(1))), today, zone)
        val night = Night(nightStatus, expectedAround, basis)
        val todayEnded = sessions.filter { it.startTimeLocal.toLocalDate() == today }.map { it to end(it) }.filter { !it.second.isAfter(now) }
        val phase = phaseOverride ?: PhaseRule.of(localTime, todayEnded.isNotEmpty())

        // Body Battery of yesterday and today (one read)
        val dayStart = today.atStartOfDay(zone).toInstant()
        val samples = inputs.bodyBatterySamples(userId, listOf(today.minusDays(1).atStartOfDay(zone).toInstant()..today.plusDays(1).atStartOfDay(zone).toInstant()))
        val yesterdaySamples = samples.filter { it.timestamp.isBefore(dayStart) }
        val todaySamples = samples.filter { !it.timestamp.isBefore(dayStart) && it.timestamp.isBefore(today.plusDays(1).atStartOfDay(zone).toInstant()) }
        val yesterday = rawDays[today.minusDays(1)]?.let { d ->
            val last = yesterdaySamples.lastOrNull()
            Yesterday(d.stressAvg, d.stressAvg?.let(SleepStressRules::stressLevel), last?.level, last?.timestamp)
        }

        val first = firstStoredDay
        val learningDay = first?.let { (ChronoUnit.DAYS.between(it, today) + 1).toInt() } ?: 0
        val learning = Learning(learningDay < LEARNING_FULL_AT, learningDay, LEARNING_FULL_AT)

        // Recovery
        val spots = HealingRules.spots(bodyRows, today)
        val rec = RecoveryRules.evaluate(dToday)
        val recoveryAvailability = when {
            nightStatus == NightStatus.PENDING -> Availability.NOT_IN_YET
            nightStatus == NightStatus.MISSING -> Availability.NO_DATA
            rec.state != null -> Availability.OK
            rec.nightsStillNeeded != null ->
                Availability.learning(RecoveryRules.LEARNING_NIGHTS - rec.nightsStillNeeded, RecoveryRules.LEARNING_NIGHTS, AvailabilityUnit.NIGHTS)
            else -> Availability.NO_DATA
        }
        val recoveryState = rec.state.takeIf { recoveryAvailability.status == AvailabilityStatus.OK }
        val recovery = RecoveryAnswer(recoveryState, recoveryAvailability, rec.keyMetric, rec.metrics, spots)

        // Sleep & stress
        val sleepStress = sleepStress(userId, today, now, phase, nightStatus, dToday, dash, rawDays, todaySamples)

        // Performing
        val perf = PerformingRules.evaluate(today, sessions, firstStoredDay)
        val vo2 = weekInputs.vo2Sport to weekInputs.vo2
        val performing = performing(today, now, dash, sessions, perf, dToday, todayEnded, vo2, weekInputs, verdicts)

        // Verdict
        val leadSession = sessions
            .filter { it.startTimeLocal.toLocalDate() in today.minusDays(2)..today.minusDays(1) }
            .filter { TrainingEffect.intensity(it.aerobicTrainingEffect, it.anaerobicTrainingEffect) == Intensity.HARD }
            .maxWithOrNull(compareBy({ it.startTime }, { it.id }))
            ?.let { LeadSession(it.id, it.typeKey, it.startTimeLocal.toLocalDate()) }
        val lead = VerdictLead.lead(
            nightStatus, call,
            VerdictLead.Domains(
                recoveryState, recoveryAvailability, sleepStress.state, performing.state, spots, leadSession,
                sleepStress.availability, performing.availability,
            ),
        )
        val patterns = body.painPatterns(userId, today)
        val fits = Fits.of(today, sessions, call, spots, patterns)
        val verdict = Verdict(
            call = call,
            baseLevel = assembled.baseLevel,
            step = VerdictLead.step(call.level),
            readiness = dToday.readiness,
            // ADR 0033 E26: a CHECKIN call waits for no night (none arrives without a key), so it is never provisional.
            provisional = call.basis == CallBasis.GARMIN && nightStatus != NightStatus.IN,
            lead = lead,
            // S9 (amended): LIMITS reasons only, READINESS excluded (its number is already in the eyebrow).
            because = Because.of(call),
            checkin = VerdictCheckin(
                done = checkin != null,
                energy = checkin?.energy,
                spotAnswers = bodyToday.today.mapNotNull { e -> e.answer?.let { SpotAnswer(e.part, it) } }.sortedBy { it.part.ordinal },
            ),
            disagreement = DisagreementRule.of(checkin?.energy, call),
            fits = fits,
        )

        val effect = EffectOfTheDayRule.pick(insights.evaluate(userId, today), fits.ok)
        val thenVsNow = ThenVsNow.rows(today, dash, vo2.second, bodyRows)
        val verloop = VerloopWeeks.weeks(today, dash, recoveryState, verdicts::at, verdicts.early != null, sessions, manualSessions) { d -> PerformingRules.evaluate(d, sessions, firstStoredDay).state }

        return Status(
            date = today,
            now = now,
            lastSyncedAt = dToday.lastSyncedAt,
            phase = phase,
            night = night,
            yesterday = yesterday,
            learning = learning,
            verdict = verdict,
            performing = performing,
            recovery = recovery,
            sleepStress = sleepStress,
            effectOfTheDay = effect,
            thenVsNow = thenVsNow,
            weeks = verloop,
        )
    }

    private fun end(s: StatusSession): Instant = Mornings.activityEnd(s.startTime, s.durationSeconds, s.lastHeartRate)

    private fun sleepStress(
        userId: UserId,
        today: LocalDate,
        now: Instant,
        phase: Phase,
        nightStatus: NightStatus,
        dToday: Dashboard,
        dash: Map<LocalDate, Dashboard>,
        rawDays: Map<LocalDate, dev.opencoach.core.dashboard.DayInputs>,
        todaySamples: List<dev.opencoach.core.model.BodyBatterySample>,
    ): SleepStressAnswer {
        val morning = SleepStressRules.morning(dToday)
        val availability = when {
            nightStatus == NightStatus.PENDING -> Availability.NOT_IN_YET
            nightStatus == NightStatus.MISSING -> Availability.NO_DATA
            morning.state != null -> Availability.OK
            morning.learningHave != null -> Availability.learning(morning.learningHave, SleepStressRules.LEARNING_NIGHTS, AvailabilityUnit.NIGHTS)
            else -> Availability.NO_DATA
        }
        val snapshots = queries.progressSnapshots(userId, DateRange(today.minusDays(SleepStressRules.USUAL_DAYS), today))
        val latest = snapshots.filter { it.date == today && !it.observedAt.isAfter(now) }.maxByOrNull { it.observedAt }
        val stress = latest?.let { s ->
            val at = s.observedAt.atZone(zone).toLocalTime()
            val usual = SleepStressRules.usual(
                s.stressAvg, at, today, zone,
                snapshots.filter { it.date.isBefore(today) }.map { it.observedAt to it.stressAvg },
            )
            StressSoFar(s.stressAvg, SleepStressRules.stressLevel(s.stressAvg), s.observedAt, usual.usual, usual.n)
        }
        val okState = morning.state.takeIf { availability.status == AvailabilityStatus.OK }
        val state = if (phase == Phase.EVENING && okState != null) SleepStressRules.evening(okState, stress?.usual) else okState

        val sleepSeconds = dToday.sleep.duration.value
        val need = dToday.sleep.needMinutes.actual
        val night = if (nightStatus == NightStatus.IN && sleepSeconds != null) {
            SleepNight(
                sleepMinutes = minutes(sleepSeconds),
                needMinutes = need,
                percentOfNeed = need?.takeIf { it > 0 }?.let { Rounding.roundToInt(BigDecimal(100L * sleepSeconds).divide(BigDecimal(it * 60L), 6, java.math.RoundingMode.HALF_UP)) },
                awakeMinutes = dToday.sleep.stages.awakeSeconds?.let(::minutes),
                score = dToday.sleep.score.value,
                scoreRange = RecoveryRules.rangeOf(dToday, FactorKey.SLEEP),
            )
        } else {
            null
        }
        val last7 = (6L downTo 0L).map { back ->
            val d = today.minusDays(back)
            val day = dash[d]
            SleepDay(d, day?.sleep?.duration?.value?.let(::minutes), day?.sleep?.needMinutes?.actual)
        }
        val needTonight = (0L until DAYS).firstNotNullOfOrNull { dash[today.minusDays(it)]?.sleep?.needMinutes?.actual }
        val usualWake = Bedtime.usualWake(rawDays.mapNotNull { (d, v) -> v.sleepEnd?.let { d to it } }.toMap(), today, zone)
        val bodyBattery = todaySamples.lastOrNull()?.let { last ->
            BodyBatteryToday(last.level, last.timestamp, todaySamples.map { BodyBatteryPoint(it.timestamp, it.level) })
        }
        return SleepStressAnswer(
            state = state,
            availability = availability,
            night = night,
            last7 = last7,
            debt7dMinutes = SleepStressRules.debt(last7),
            needTonightMinutes = needTonight,
            usualWake = usualWake,
            bedtimeAround = if (phase == Phase.EVENING) Bedtime.around(usualWake, needTonight) else null,
            stress = stress,
            bodyBattery = bodyBattery,
        )
    }

    private fun performing(
        today: LocalDate,
        now: Instant,
        dash: Map<LocalDate, Dashboard>,
        sessions: List<StatusSession>,
        perf: PerformingRules.Result,
        dToday: Dashboard,
        todayEnded: List<Pair<StatusSession, Instant>>,
        vo2: Pair<Vo2MaxSport, List<Pair<LocalDate, Double>>>,
        weekInputs: WeekInputs,
        verdicts: WeekVerdicts,
    ): PerformingAnswer {
        val byDate = sessions.groupBy { it.startTimeLocal.toLocalDate() }
        val days = (DAYS - 1 downTo 0L).map { back ->
            val d = today.minusDays(back)
            val onDay = byDate[d].orEmpty()
            val loadByType = onDay.filter { it.typeKey != null }.groupBy { checkNotNull(it.typeKey) }.mapValues { (_, l) -> l.sumOf { it.trainingLoad ?: 0.0 } }
            val load = dash[d]?.load
            PerformingDay(
                date = d,
                load = Rounding.round(onDay.sumOf { it.trainingLoad ?: 0.0 }, 1),
                sessions = onDay.size,
                typeKeys = loadByType.entries.sortedWith(compareByDescending<Map.Entry<String, Double>> { it.value }.thenBy { it.key }).map { it.key },
                acute7d = load?.acute7d ?: 0.0,
                chronic28dWeekly = load?.chronic28dWeekly ?: 0.0,
            )
        }
        val week = (6L downTo 0L).mapNotNull { dash[today.minusDays(it)] }
        val intensityValues = week.mapNotNull { it.activity.intensityMinutes.value }
        val goal = (0L until DAYS).firstNotNullOfOrNull { dash[today.minusDays(it)]?.activity?.intensityMinutesBreakdown?.goal }
        val todaySessions = todayEnded.map { (s, end) ->
            TodaySession(
                activityId = s.id,
                typeKey = s.typeKey,
                start = s.startTime,
                end = end,
                durationMinutes = Rounding.roundToInt(BigDecimal(Duration.between(s.startTime, end).seconds).divide(BigDecimal(60), 6, java.math.RoundingMode.HALF_UP)),
                load = s.trainingLoad,
                intensity = TrainingEffect.intensity(s.aerobicTrainingEffect, s.anaerobicTrainingEffect),
                label = s.trainingEffectLabel,
            )
        }
        val mixSessions = sessions.filter { it.startTimeLocal.toLocalDate() in today.minusDays(MIX_DAYS - 1)..today && !end(it).isAfter(now) }
        val mix = Mix28d(
            labels = mixSessions.mapNotNull { it.trainingEffectLabel }.groupingBy { it }.eachCount()
                .map { LabelCount(it.key, it.value) }.sortedWith(compareByDescending<LabelCount> { it.sessions }.thenBy { it.label }),
            unlabeled = mixSessions.count { it.trainingEffectLabel == null },
        )
        val current = perf.current
        return PerformingAnswer(
            state = perf.state,
            availability = perf.availability,
            load7d = current.load,
            sessions7d = current.sessions,
            sessionsWithoutLoad7d = current.sessionsWithoutLoad,
            loadWeekAvg28d = dToday.load.chronic28dWeekly,
            normalWeek = perf.normalWeek,
            weeks = perf.weeks.map { LoadWeek(it.end, it.load, it.sessions) },
            todaySessions = todaySessions,
            days = days,
            intensityMinutes7d = IntensityMinutes7d(if (intensityValues.isEmpty()) null else intensityValues.sum(), goal),
            fitness = Fitness(vo2Max(today, vo2), fitnessAge(today, weekInputs.fitnessAge)),
            week = verdicts.answer(),
            mix28d = mix,
        )
    }

    // --- fitness (S22) ---

    private fun vo2Max(today: LocalDate, chosen: Pair<Vo2MaxSport, List<Pair<LocalDate, Double>>>): Vo2MaxView? {
        val (sport, series) = chosen
        val latest = series.lastOrNull { !it.first.isAfter(today) } ?: return null
        val value = Rounding.round(latest.second, 1)
        // S16b: the newest value within 28 days around D-84; none there means no 12-week change. ADR 0020 W14: it must be
        // an earlier reading than the latest one (the same reading is no change).
        val anchor = today.minusDays(TWELVE_WEEKS)
        val before = series.lastOrNull { it.first.isBefore(latest.first) && abs(ChronoUnit.DAYS.between(anchor, it.first)) <= VO2_BASELINE_WINDOW_DAYS }
            ?.let { Rounding.round(it.second, 1) }
        val change = before?.let { Rounding.round(value - it, 1) }
        val direction = change?.let { if (abs(it) < ThenVsNow.VO2_THRESHOLD) TrendDirection.STABLE else if (it > 0) TrendDirection.UP else TrendDirection.DOWN }
        val points = (WEEKLY_POINTS - 1 downTo 0).map { i ->
            val d = today.minusWeeks(i.toLong())
            FitnessPoint(d, series.lastOrNull { !it.first.isAfter(d) && it.first.isAfter(d.minusDays(7)) }?.let { Rounding.round(it.second, 1) })
        }
        return Vo2MaxView(value, sport, latest.first, change, direction, points)
    }

    private fun fitnessAge(today: LocalDate, rows: List<FitnessAgePoint>): FitnessAgeView? {
        val latest = rows.lastOrNull { !it.date.isAfter(today) } ?: return null
        val before = rows.lastOrNull { !it.date.isAfter(today.minusDays(TWELVE_WEEKS)) && it.fitnessAge != null }
        val value = latest.fitnessAge?.let { Rounding.round(it, 1) }
        val change = value?.let { v -> before?.fitnessAge?.let { b -> Rounding.round(v - Rounding.round(b, 1), 1) } }
        return FitnessAgeView(value, latest.chronologicalAge, latest.achievableFitnessAge?.let { Rounding.round(it, 1) }, latest.date, change)
    }

    private fun minutes(seconds: Int): Int = (seconds + 30) / 60

    private companion object {
        /** The cards (Cijfers, Verloop, then-vs-now) look at the last 56 days; the dashboards window is wider (see HISTORY_WEEKS). */
        const val DAYS = 56L
        /** ADR 0020: the Verloop's 7 past Sundays (the judged week and 6 before it). */
        const val HISTORY_WEEKS = 7
        /** S3 over the Verloop's oldest Sunday reaches back 8 more weeks. */
        const val SESSION_DAYS = 120L
        private const val MANUAL_LIMIT = 1000
        const val RAW_DAYS = 14L
        const val LEARNING_FULL_AT = 28
        const val MIX_DAYS = 28L
        const val TWELVE_WEEKS = 84L
        const val VO2_BASELINE_WINDOW_DAYS = 28L
        const val WEEKLY_POINTS = 13
    }
}
