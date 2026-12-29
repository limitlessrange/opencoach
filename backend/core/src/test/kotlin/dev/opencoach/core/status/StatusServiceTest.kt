package dev.opencoach.core.status

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.body.BodyAnswer
import dev.opencoach.core.body.HealingState
import dev.opencoach.core.body.Usual
import dev.opencoach.core.model.Availability
import dev.opencoach.core.model.AvailabilityStatus
import dev.opencoach.core.model.AvailabilityUnit
import dev.opencoach.core.owner.*
import dev.opencoach.core.body.BodyActivity
import dev.opencoach.core.body.BodyKind
import dev.opencoach.core.model.BodyPart
import dev.opencoach.core.body.BodyService
import dev.opencoach.core.body.BodySeverity
import dev.opencoach.core.body.FakeBodyLogRepository
import dev.opencoach.core.body.answer
import dev.opencoach.core.body.bodyRow
import dev.opencoach.core.body.rating
import dev.opencoach.core.call.CallLevel
import dev.opencoach.core.call.CallReason
import dev.opencoach.core.call.ReasonCode
import dev.opencoach.core.fitness.WeekPush
import dev.opencoach.core.fitness.WeekSignal
import dev.opencoach.core.fitness.WeekVerdict
import dev.opencoach.core.call.ReasonEffect
import dev.opencoach.core.call.CallStatus
import dev.opencoach.core.recovery.RecoveryState
import dev.opencoach.core.recovery.SignVerdict
import dev.opencoach.core.checkin.CheckIn
import dev.opencoach.core.checkin.CheckinService
import dev.opencoach.core.checkin.FakeCheckinRepository
import dev.opencoach.core.dashboard.DashboardService
import dev.opencoach.core.dashboard.FakeDashboardInputs
import dev.opencoach.core.dashboard.emptyDay
import dev.opencoach.core.home.HomeService
import dev.opencoach.core.dashboard.EffectMetric
import dev.opencoach.core.insights.FakeInsightsQueries
import dev.opencoach.core.journal.FakeClosedQuestions
import dev.opencoach.core.journal.FakeJournalQueries
import dev.opencoach.core.journal.FakeJournalRepository
import dev.opencoach.core.journal.JournalService
import dev.opencoach.core.model.BodyBatterySample
import dev.opencoach.core.effect.port.InsightSession
import dev.opencoach.core.status.port.ProgressPoint
import dev.opencoach.core.fitness.port.Vo2Point
import dev.opencoach.core.fitness.WeekVerdictService
import dev.opencoach.core.insights.InsightsService
import dev.opencoach.core.insights.effectDays
import dev.opencoach.core.model.Vo2MaxSport
import dev.opencoach.core.workout.FakeWorkoutQueries
import dev.opencoach.core.workout.Intensity
import dev.opencoach.core.workout.WorkoutActivity
import dev.opencoach.core.workout.WorkoutResponseService
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

/** A clock that counts its reads: the status must read it exactly once (ADR 0009 B19). */
private class CountingClock(private val instant: Instant) : Clock() {
    var reads = 0
    override fun instant(): Instant = instant.also { reads++ }
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId): Clock = this
}

/** A stable synthetic history of 120 days ending on Sunday 2026-11-22, UTC, all ports in memory. */
private class StatusWorld {
    val today: LocalDate = LocalDate.of(2026, 11, 22)
    val zone: ZoneId = ZoneOffset.UTC
    val inputs = FakeDashboardInputs()
    val bodyRepo = FakeBodyLogRepository()
    val checkinRepo = FakeCheckinRepository()
    val workouts = FakeWorkoutQueries()
    val insightsQueries = FakeInsightsQueries()
    val status = FakeStatusQueries()
    val journal = FakeJournalRepository()

    init {
        for (back in 119L downTo 0L) {
            val d = today.minusDays(back)
            inputs.put(
                emptyDay(d).copy(
                    sleepScore = 80, sleepSeconds = 27000, sleepNeedMinutes = 450, sleepEnd = d.atTime(6, 30).toInstant(ZoneOffset.UTC),
                    awakeSleepSeconds = 1200, hrvLastNight = 60 + (back % 3).toInt(), hrvLowUpper = 45, hrvBalancedLow = 52, hrvBalancedUpper = 75,
                    restingHeartRate = 50, stressAvg = 30, intensityMinutesModerate = 20, intensityMinutesVigorous = 10,
                    intensityMinutesGoal = 150,
                ),
            )
            inputs.samples += BodyBatterySample(d.atTime(6, 35).toInstant(ZoneOffset.UTC), 70)
            inputs.samples += BodyBatterySample(d.atTime(21, 0).toInstant(ZoneOffset.UTC), 30)
            if (d.dayOfWeek.value in setOf(1, 3, 5) && back > 0) activity(100_000 + back, d.atTime(18, 0), "running", 100.0, 3.2, 1.0)
            status.arrivals[d] = d.atTime(7, 30).toInstant(ZoneOffset.UTC)
        }
        inputs.lastSynced = today.atTime(6, 31).toInstant(ZoneOffset.UTC)
    }

    fun activity(id: Long, local: LocalDateTime, type: String, load: Double?, aerobic: Double?, anaerobic: Double?, minutes: Int = 60) {
        val start = local.toInstant(ZoneOffset.UTC)
        inputs.loads.merge(local.toLocalDate(), load ?: 0.0, Double::plus)
        status.sessions += session(id, local.toString(), type, load, aerobic, anaerobic, minutes)
        workouts.activities += WorkoutActivity(
            id, "A$id", type, start, local, minutes * 60.0, null, null, null, null, aerobic, anaerobic, "TEMPO", load, null, null, null, false,
        )
        insightsQueries.all += InsightSession(id, type, start, local, minutes * 60.0, null)
        bodyRepo.activities += BodyActivity(id, type, "A$id", start, local)
    }

    fun edit(d: LocalDate, f: (dev.opencoach.core.dashboard.DayInputs) -> dev.opencoach.core.dashboard.DayInputs) = inputs.put(f(inputs.days.getValue(d)))

    fun statusService(at: LocalTime = LocalTime.of(10, 0), override: Phase? = null, clock: Clock = Clock.fixed(today.atTime(at).toInstant(ZoneOffset.UTC), zone)): StatusService {
        val dashboards = DashboardService(inputs)
        val body = BodyService(bodyRepo, clock, zone, journal)
        return StatusService(
            inputs, body, bodyRepo, CheckinService(checkinRepo, clock, zone, dashboards),
            WorkoutResponseService(workouts, dashboards, clock, zone), InsightsService(insightsQueries, inputs.effectDays(), inputs, clock, zone), status,
            WeekVerdictService(dashboards, inputs, status), clock, zone, override,
        )
    }

    fun homeService(at: LocalTime = LocalTime.of(10, 0)): HomeService {
        val clock = Clock.fixed(today.atTime(at).toInstant(ZoneOffset.UTC), zone)
        val dashboards = DashboardService(inputs)
        return HomeService(
            BodyService(bodyRepo, clock, zone, journal), dashboards, WorkoutResponseService(workouts, dashboards, clock, zone),
            CheckinService(checkinRepo, clock, zone, dashboards),
            JournalService(journal, FakeJournalQueries(), insightsQueries, FakeClosedQuestions(), clock, zone), WeekVerdictService(dashboards, inputs, status), clock, zone,
        )
    }
}

class StatusServiceTest {
    private val w = StatusWorld()

    private fun Status.leadAgrees() {
        val lead = verdict.lead
        when (lead.domain) {
            LeadDomain.RECOVERY -> assertThat(lead.state).isEqualTo(recovery.state)
            LeadDomain.SLEEP_STRESS -> assertThat(lead.state).isEqualTo(sleepStress.state)
            LeadDomain.PERFORMING -> assertThat(lead.state).isEqualTo(performing.state)
            LeadDomain.BODY -> assertThat(lead.state).isEqualTo(recovery.spots.first { it.part == lead.part }.healingState)
            LeadDomain.FEEL -> assertThat(lead.state).isEqualTo(FeelState.LOW)
            else -> assertThat(lead.state).isNull()
        }
        val signs = verdict.call.signs.associate { it.metric to it.verdict }
        if (recovery.state == RecoveryState.RECOVERED) {
            assertThat(listOf(EffectMetric.HRV, EffectMetric.RESTING_HR, EffectMetric.BODY_BATTERY_AT_WAKE).map { signs[it] }).doesNotContain(SignVerdict.WORSE)
        }
        if (sleepStress.state == SleepStressState.GOOD) {
            assertThat(listOf(EffectMetric.SLEEP_SCORE, EffectMetric.SLEEP_DURATION).map { signs[it] }).doesNotContain(SignVerdict.WORSE)
        }
    }

    @Test
    fun `a stable morning is GO-ish, recovered, slept well, and reads the clock once`() {
        val clock = CountingClock(w.today.atTime(10, 0).toInstant(ZoneOffset.UTC))
        val s = w.statusService(clock = clock).status(TEST_USER)
        assertThat(clock.reads).isEqualTo(1)
        assertThat(s.date).isEqualTo(w.today)
        assertThat(s.phase).isEqualTo(Phase.MORNING)
        assertThat(s.night).isEqualTo(Night(NightStatus.IN, LocalTime.of(7, 30), 14))
        assertThat(s.recovery.state).describedAs(s.recovery.metrics.toString()).isEqualTo(RecoveryState.RECOVERED)
        assertThat(s.sleepStress.state).isEqualTo(SleepStressState.GOOD)
        assertThat(s.sleepStress.night).isEqualTo(SleepNight(450, 450, 100, 20, 80, s.sleepStress.night?.scoreRange ?: error("night")))
        assertThat(s.sleepStress.usualWake).isEqualTo(LocalTime.of(6, 30))
        assertThat(s.sleepStress.bedtimeAround).isNull()
        assertThat(s.performing.state).isNotNull()
        assertThat(s.performing.days).hasSize(56)
        assertThat(s.performing.weeks).hasSize(9)
        assertThat(s.performing.intensityMinutes7d).isEqualTo(IntensityMinutes7d(280, 150))
        assertThat(s.recovery.metrics).hasSize(3)
        assertThat(s.thenVsNow.map { it.metric }).containsExactlyElementsOf(ThenVsNowMetric.entries)
        assertThat(s.weeks).hasSize(8)
        assertThat(s.weeks.last().from).isEqualTo(LocalDate.of(2026, 11, 16))
        assertThat(s.learning).isEqualTo(Learning(false, 120, 28))
        assertThat(s.yesterday?.bodyBatteryEnd).isEqualTo(30)
        assertThat(s.verdict.provisional).isFalse()
        s.leadAgrees()
    }

    @Test
    fun `home and status decide the identical call from the same facts`() {
        w.bodyRepo.upsert(TEST_USER, rating("2026-11-21", BodyPart.LOWER_BACK, BodyKind.PAIN, BodySeverity.MODERATE))
        w.bodyRepo.upsert(TEST_USER, answer("2026-11-22", BodyAnswer.WORSE))
        w.checkinRepo.upsert(TEST_USER, CheckIn(w.today, 2, Instant.parse("2026-11-22T07:00:00Z")))
        w.activity(9, w.today.minusDays(1).atTime(19, 0), "basketball", 200.0, 4.5, 2.5)
        w.edit(w.today) { it.copy(hrvLastNight = 40, sleepSeconds = 20000) }
        val home = w.homeService().home(TEST_USER)
        val status = w.statusService().status(TEST_USER)
        assertThat(status.verdict.call).isEqualTo(home.call)
        assertThat(status.verdict.because).isEqualTo(home.call.reasons.filter { it.effect == ReasonEffect.LIMITS && it !is CallReason.Readiness }.take(2))
        status.leadAgrees()
        assertThat(status.verdict.checkin).isEqualTo(VerdictCheckin(true, 2, listOf(SpotAnswer(BodyPart.LOWER_BACK, BodyAnswer.WORSE))))
    }

    @Test
    fun `the lead always names a domain with the same word, for several perturbed days`() {
        val variants: List<(StatusWorld) -> Unit> = listOf(
            { it.edit(it.today) { d -> d.copy(hrvLastNight = 30) } },
            { it.edit(it.today) { d -> d.copy(sleepSeconds = 18000) } },
            { it.edit(it.today) { d -> d.copy(sleepScore = 50) } },
            { it.checkinRepo.upsert(TEST_USER, CheckIn(it.today, 1, Instant.parse("2026-11-22T07:00:00Z"))) },
            { it.bodyRepo.upsert(TEST_USER, rating("2026-11-22", BodyPart.KNEE_LEFT, BodyKind.PAIN, BodySeverity.BAD)) },
            { w2 -> (0L..6L).forEach { b -> w2.activity(500 + b, w2.today.minusDays(b).atTime(6, 0), "basketball", 300.0, 4.5, 2.5) } },
        )
        for (variant in variants) {
            val world = StatusWorld()
            variant(world)
            val s = world.statusService().status(TEST_USER)
            assertThat(s.verdict.call).isEqualTo(world.homeService().home(TEST_USER).call)
            s.leadAgrees()
        }
    }

    @Test
    fun `a night not in before noon is pending, provisional, and leads NIGHT_PENDING`() {
        w.edit(w.today) { it.copy(sleepSeconds = null, sleepScore = null, hrvLastNight = null) }
        val s = w.statusService(at = LocalTime.of(9, 0)).status(TEST_USER)
        assertThat(s.night).isEqualTo(Night(NightStatus.PENDING, LocalTime.of(7, 30), 14))
        assertThat(s.verdict.lead.domain).isEqualTo(LeadDomain.NIGHT_PENDING)
        assertThat(s.verdict.provisional).isTrue()
        assertThat(s.recovery.availability).isEqualTo(Availability.NOT_IN_YET)
        assertThat(s.recovery.state).isNull()
        assertThat(s.sleepStress.availability).isEqualTo(Availability.NOT_IN_YET)
        assertThat(s.sleepStress.night).isNull()
        assertThat(s.yesterday).isEqualTo(Yesterday(30, StressLevel.LOW, 30, w.today.minusDays(1).atTime(21, 0).toInstant(ZoneOffset.UTC)))
        val missing = w.statusService(at = LocalTime.of(12, 0)).status(TEST_USER)
        assertThat(missing.night.status).isEqualTo(NightStatus.MISSING)
        assertThat(missing.sleepStress.availability).isEqualTo(Availability.NO_DATA)
    }

    @Test
    fun `evening has a bedtime and BUSY when today's stress is above the usual at this time`() {
        for (back in 1L..14L) w.status.snapshots += ProgressPoint(w.today.minusDays(back), w.today.minusDays(back).atTime(19, 0).toInstant(ZoneOffset.UTC), 25 + (back % 3).toInt())
        w.status.snapshots += ProgressPoint(w.today, w.today.atTime(19, 5).toInstant(ZoneOffset.UTC), 60)
        val s = w.statusService(at = LocalTime.of(19, 30)).status(TEST_USER)
        assertThat(s.phase).isEqualTo(Phase.EVENING)
        assertThat(s.sleepStress.stress).isEqualTo(StressSoFar(60, StressLevel.MEDIUM, w.today.atTime(19, 5).toInstant(ZoneOffset.UTC), StressUsual.ABOVE, 14))
        assertThat(s.sleepStress.state).isEqualTo(SleepStressState.BUSY)
        assertThat(s.sleepStress.bedtimeAround).isEqualTo(LocalTime.of(23, 0)) // 06:30 - 7 h 30
        assertThat(s.sleepStress.bodyBattery?.today).hasSize(2)
    }

    @Test
    fun `the phase override replaces the clock's phase and an ended session today is AFTER_SESSION`() {
        assertThat(w.statusService(override = Phase.EVENING).status(TEST_USER).phase).isEqualTo(Phase.EVENING)
        w.activity(77, w.today.atTime(7, 0), "yoga", 20.0, 1.0, 0.0, minutes = 45)
        w.activity(78, w.today.atTime(9, 30), "walking", 10.0, 1.0, 0.0, minutes = 60) // still running at 10:00
        val s = w.statusService().status(TEST_USER)
        assertThat(s.phase).isEqualTo(Phase.AFTER_SESSION)
        assertThat(s.performing.todaySessions.map { it.activityId }).containsExactly(77L)
        assertThat(s.performing.todaySessions.single().intensity).isEqualTo(Intensity.LIGHT)
        assertThat(s.performing.todaySessions.single().durationMinutes).isEqualTo(45)
        assertThat(w.statusService(at = LocalTime.of(6, 0)).status(TEST_USER).phase).isEqualTo(Phase.MORNING)
    }

    @Test
    fun `a young history is learning in every domain that needs a baseline`() {
        val young = StatusWorld()
        young.inputs.days.keys.filter { it.isBefore(young.today.minusDays(4)) }.toList().forEach { young.inputs.days.remove(it) }
        young.status.sessions.removeIf { it.startTimeLocal.toLocalDate().isBefore(young.today.minusDays(4)) }
        val s = young.statusService().status(TEST_USER)
        assertThat(s.learning).isEqualTo(Learning(true, 5, 28))
        assertThat(s.performing.availability).isEqualTo(Availability(AvailabilityStatus.LEARNING, 5, 28, AvailabilityUnit.DAYS))
        assertThat(s.recovery.availability.status).isIn(AvailabilityStatus.LEARNING, AvailabilityStatus.OK)
        assertThat(s.sleepStress.availability).isEqualTo(Availability.OK) // Garmin's need works from night 1
    }

    @Test
    fun `fitness serves the GENERIC VO2 max with its 12-week change and weekly points`() {
        w.status.vo2 += Vo2Point(w.today.minusDays(90), Vo2MaxSport.GENERIC, 46.0, 46.04)
        w.status.vo2 += Vo2Point(w.today.minusDays(2), Vo2MaxSport.GENERIC, 47.0, 47.16)
        w.status.vo2 += Vo2Point(w.today.minusDays(1), Vo2MaxSport.CYCLING, 44.0, null)
        val vo2 = w.statusService().status(TEST_USER).performing.fitness.vo2max ?: error("vo2max")
        assertThat(vo2.value).isEqualTo(47.2)
        assertThat(vo2.sport).isEqualTo(Vo2MaxSport.GENERIC)
        assertThat(vo2.change12w).isEqualTo(1.2)
        assertThat(vo2.direction).isEqualTo(dev.opencoach.core.dashboard.TrendDirection.UP)
        assertThat(vo2.series).hasSize(13)
        assertThat(vo2.series.last()).isEqualTo(FitnessPoint(w.today, 47.2))
        assertThat(w.statusService().status(TEST_USER).performing.fitness.fitnessAge).isNull()
    }

    @Test
    fun `S16b the 12-week change needs a value within 28 days around D-84`() {
        w.status.vo2 += Vo2Point(w.today.minusDays(113), Vo2MaxSport.GENERIC, 45.0, 45.0) // 29 days before D-84
        w.status.vo2 += Vo2Point(w.today.minusDays(2), Vo2MaxSport.GENERIC, 47.0, 47.0)
        assertThat(w.statusService().status(TEST_USER).performing.fitness.vo2max?.change12w).isNull()
        w.status.vo2 += Vo2Point(w.today.minusDays(60), Vo2MaxSport.GENERIC, 46.5, 46.5) // 24 days after D-84: the newest in the window
        val vo2 = w.statusService().status(TEST_USER).performing.fitness.vo2max
        assertThat(vo2?.change12w).isEqualTo(0.5)
        assertThat(vo2?.direction).isEqualTo(dev.opencoach.core.dashboard.TrendDirection.STABLE)
    }

    @Test
    fun `T4 healing on the spot page and in the status`() {
        val calf = BodyPart.GASTROCNEMIUS_RIGHT
        listOf("2026-07-01" to 5L, "2026-08-01" to 5L, "2026-09-01" to 6L).forEach { (since, days) ->
            w.bodyRepo.upsert(TEST_USER, rating(since, calf, BodyKind.STIFF, BodySeverity.MODERATE))
            w.bodyRepo.upsert(TEST_USER, answer(LocalDate.parse(since).plusDays(days - 1).toString(), BodyAnswer.GONE, calf))
        }
        w.bodyRepo.upsert(TEST_USER, rating("2026-11-19", calf, BodyKind.STIFF, BodySeverity.MODERATE))
        w.bodyRepo.upsert(TEST_USER, bodyRow("2026-11-21", calf, BodyKind.STIFF, BodySeverity.MILD, BodyAnswer.BETTER))
        val spot = w.statusService().status(TEST_USER).recovery.spots.single()
        assertThat(spot.healingState).isEqualTo(HealingState.ON_TRACK)
        assertThat(spot.day).isEqualTo(4)

        val clock = Clock.fixed(w.today.atTime(10, 0).toInstant(ZoneOffset.UTC), w.zone)
        val healing = HealingService(w.bodyRepo, BodyService(w.bodyRepo, clock, w.zone, w.journal), clock, w.zone)
        val h = healing.healing(TEST_USER, "gastrocnemius-right")
        assertThat(h.open).isEqualTo(spot)
        assertThat(h.reports.map { it.date }).containsExactly(LocalDate.parse("2026-11-19"), LocalDate.parse("2026-11-21"))
        assertThat(h.past.map { it.since }).containsExactly(LocalDate.parse("2026-09-01"), LocalDate.parse("2026-08-01"), LocalDate.parse("2026-07-01"))
        assertThat(h.usual).isEqualTo(Usual(5, 5, 6, 3))

        val empty = healing.healing(TEST_USER, "knee-left")
        assertThat(empty.open).isNull()
        assertThat(empty.reports).isEmpty()
        assertThat(empty.past).isEmpty()
        assertThat(empty.usual).isNull()
        assertThat(empty.patterns).isNull()
        assertThatThrownBy { healing.healing(TEST_USER, "elbow") }.isInstanceOf(InvalidPartException::class.java)
    }

    @Test
    fun `a call without data has no level, step or base and empty fits`() {
        val empty = StatusWorld()
        empty.inputs.days.clear()
        empty.inputs.samples.clear()
        val s = empty.statusService().status(TEST_USER)
        assertThat(s.verdict.call.status).isEqualTo(CallStatus.INSUFFICIENT_DATA)
        assertThat(s.verdict.step).isNull()
        assertThat(s.verdict.baseLevel).isNull()
        assertThat(s.verdict.fits.ok).isEmpty()
        assertThat(s.verdict.fits.avoid).isEmpty()
        assertThat(s.verdict.disagreement).isNull()
        assertThat(s.verdict.checkin.done).isFalse()
    }

    // ---- ADR 0020: the weekly verdict ----------------------------------------------------------------------------

    private fun StatusWorld.load(from: LocalDate, to: LocalDate, perDay: Double) {
        var d = from
        while (!d.isAfter(to)) {
            inputs.loads.merge(d, perDay, Double::plus)
            d = d.plusDays(1)
        }
    }

    /** A body sign (W15: WATCH needs one): resting HR raised by [bpm] on every day of [from]..[to]. */
    private fun StatusWorld.restingHrUp(from: LocalDate, to: LocalDate, bpm: Int) {
        var d = from
        while (!d.isAfter(to)) {
            edit(d) { it.copy(restingHeartRate = 50 + bpm) }
            d = d.plusDays(1)
        }
    }

    @Test
    fun `a calm store gives a STABLE settled week of the last full Monday to Sunday and no early warning`() {
        val s = w.statusService().status(TEST_USER) // today is Sunday 2026-11-22: the judged week is 11-09 to 11-15

        val week = s.performing.week
        assertThat(week.verdict).isEqualTo(WeekVerdict.STABLE)
        assertThat(week.availability).isEqualTo(Availability.OK)
        assertThat(week.from).isEqualTo(LocalDate.of(2026, 11, 9))
        assertThat(week.to).isEqualTo(LocalDate.of(2026, 11, 15))
        assertThat(week.evidence).hasSize(6)
        assertThat(week.early).isNull()
        assertThat(s.weeks.map { it.fitness }).hasSize(8)
        assertThat(s.weeks.last().fitness).isNull()
        assertThat(s.weeks.dropLast(1).map { it.fitness }).containsOnly(WeekVerdict.STABLE) // 7 past Sundays, all with 55+ days of history
    }

    @Test
    fun `a strong load week alone stays STABLE (W15)`() {
        w.load(LocalDate.of(2026, 11, 9), LocalDate.of(2026, 11, 15), 400.0)

        val week = w.statusService().status(TEST_USER).performing.week

        assertThat(week.evidence.single { it.signal == WeekSignal.LOAD }.strong).isTrue()
        assertThat(week.verdict).isEqualTo(WeekVerdict.STABLE)
        assertThat(week.signals).isEmpty()
    }

    @Test
    fun `a strong load week with a raised resting HR settles WATCH, it holds all week and home decides the same call as status`() {
        w.load(LocalDate.of(2026, 11, 9), LocalDate.of(2026, 11, 15), 400.0)
        w.restingHrUp(LocalDate.of(2026, 10, 19), LocalDate.of(2026, 11, 15), 8)

        val status = w.statusService().status(TEST_USER)
        val home = w.homeService().home(TEST_USER)

        assertThat(status.performing.week.verdict).isEqualTo(WeekVerdict.WATCH)
        assertThat(status.performing.week.signals).containsExactly(WeekSignal.LOAD, WeekSignal.RESTING_HR)
        assertThat(status.performing.week.early).isNull()
        assertThat(status.weeks[6].fitness).isEqualTo(WeekVerdict.WATCH) // the week of 11-09
        assertThat(status.weeks.last().fitness).isNull()
        val reason = status.verdict.call.reasons.filterIsInstance<CallReason.WeekCareful>().single()
        assertThat(reason.early).isFalse()
        assertThat(reason.cap).isEqualTo(CallLevel.NORMAL)
        assertThat(status.verdict.call).isEqualTo(home.call)
        assertThat(status.verdict.because.map { it.code }).contains(ReasonCode.WEEK_CAREFUL)
        assertThat(status.verdict.lead.domain).isNotEqualTo(LeadDomain.NONE)
    }

    @Test
    fun `a settled WATCH keeps the effective verdict even when the rolling week is calm`() {
        w.load(LocalDate.of(2026, 11, 9), LocalDate.of(2026, 11, 15), 400.0)
        w.restingHrUp(LocalDate.of(2026, 10, 19), LocalDate.of(2026, 11, 15), 8)
        // nothing in the current week: the rolling ratio drops

        val verdicts = WeekVerdictService(DashboardService(w.inputs), w.inputs, w.status).current(w.today)

        assertThat(verdicts.settled.verdict).isEqualTo(WeekVerdict.WATCH)
        assertThat(verdicts.early).isNull()
        assertThat(verdicts.effective).isEqualTo(WeekVerdict.WATCH)
    }

    @Test
    fun `an early warning is only for a settled week that is not WATCH already`() {
        w.load(LocalDate.of(2026, 11, 9), LocalDate.of(2026, 11, 15), 400.0)
        w.restingHrUp(LocalDate.of(2026, 10, 19), LocalDate.of(2026, 11, 15), 8)
        w.load(LocalDate.of(2026, 11, 19), LocalDate.of(2026, 11, 22), 600.0)

        val verdicts = WeekVerdictService(DashboardService(w.inputs), w.inputs, w.status).current(w.today)

        assertThat(verdicts.settled.verdict).isEqualTo(WeekVerdict.WATCH)
        assertThat(verdicts.early).isNull()
        assertThat(verdicts.answer().early).isNull()
        assertThat(verdicts.call().early).isFalse()
        assertThat(verdicts.effective).isEqualTo(WeekVerdict.WATCH)
    }

    @Test
    fun `a calm settled week with a heavy current week gives an early WATCH that shows in the call and the Verloop`() {
        w.load(LocalDate.of(2026, 11, 19), LocalDate.of(2026, 11, 22), 600.0)
        w.restingHrUp(LocalDate.of(2026, 11, 16), LocalDate.of(2026, 11, 22), 12) // the body sign only the rolling window sees

        val status = w.statusService().status(TEST_USER)
        val home = w.homeService().home(TEST_USER)

        val week = status.performing.week
        assertThat(week.verdict).isEqualTo(WeekVerdict.STABLE)
        val early = checkNotNull(week.early)
        assertThat(early.asOf).isEqualTo(w.today)
        assertThat(early.evidence).hasSize(6)
        assertThat(early.signals).containsExactly(WeekSignal.LOAD, WeekSignal.RESTING_HR)
        assertThat(status.weeks.last().fitness).isEqualTo(WeekVerdict.WATCH)
        assertThat(status.weeks[6].fitness).isEqualTo(WeekVerdict.STABLE)
        assertThat(status.verdict.call.reasons.filterIsInstance<CallReason.WeekCareful>().single().early).isTrue()
        assertThat(status.verdict.call).isEqualTo(home.call)
    }

    @Test
    fun `a store younger than 56 days at the judged Sunday is LEARNING with the days so far`() {
        w.inputs.days.keys.filter { it.isBefore(w.today.minusDays(30)) }.forEach { w.inputs.days.remove(it) }

        val s = w.statusService().status(TEST_USER)

        assertThat(s.performing.week.verdict).isNull()
        assertThat(s.performing.week.availability).isEqualTo(Availability.learning(31 - 7, 56, AvailabilityUnit.DAYS))
        assertThat(s.performing.week.evidence).hasSize(6)
        assertThat(s.performing.week.signals).isEmpty()
        assertThat(s.verdict.call.reasons.map { it.code }).doesNotContain(ReasonCode.WEEK_CAREFUL, ReasonCode.WEEK_FITTER)
    }

    @Test
    fun `the rolling recovery of the early evaluation leaves today out while today's night is not in`() {
        val clockWorld = StatusWorld()
        val withNight = WeekVerdictService(DashboardService(clockWorld.inputs), clockWorld.inputs, clockWorld.status).current(clockWorld.today)
        val now = withNight.rolling.evidence.first { it.signal == WeekSignal.RECOVERY }
        assertThat(now.of).isEqualTo(7)

        val pending = StatusWorld()
        pending.edit(pending.today) { it.copy(sleepSeconds = null, sleepScore = null, hrvLastNight = null) }
        val without = WeekVerdictService(DashboardService(pending.inputs), pending.inputs, pending.status).current(pending.today)

        assertThat(without.rolling.evidence.first { it.signal == WeekSignal.RECOVERY }.of).isEqualTo(6)
        // the settled week is a week earlier and does not see today at all
        assertThat(without.settled.evidence.first { it.signal == WeekSignal.RECOVERY }.of).isEqualTo(7)
    }

    @Test
    fun `on a Monday the judged week ends yesterday and the rolling evaluation ends today`() {
        val monday = LocalDate.of(2026, 11, 23)

        val verdicts = WeekVerdictService(DashboardService(w.inputs), w.inputs, w.status).current(monday)

        assertThat(verdicts.settled.end).isEqualTo(LocalDate.of(2026, 11, 22))
        assertThat(verdicts.from).isEqualTo(LocalDate.of(2026, 11, 16))
        assertThat(verdicts.to).isEqualTo(LocalDate.of(2026, 11, 22))
        assertThat(verdicts.rolling.end).isEqualTo(monday)
        assertThat(verdicts.history.map { it.end }).containsExactly(LocalDate.of(2026, 11, 22))
    }

    @Test
    fun `the weekly verdict reuses the vo2 series of the fitness card`() {
        w.status.vo2 += Vo2Point(w.today.minusDays(90), Vo2MaxSport.GENERIC, 45.0, 45.2)
        w.status.vo2 += Vo2Point(w.today.minusDays(9), Vo2MaxSport.GENERIC, 47.0, 47.4)

        val s = w.statusService().status(TEST_USER)

        val row = s.performing.week.evidence.first { it.signal == WeekSignal.VO2_MAX }
        assertThat(row.now).isEqualTo(47.4) // the latest value on or before the judged Sunday, 11-15
        assertThat(row.then).isEqualTo(45.2)
        assertThat(row.push).isEqualTo(WeekPush.FITTER)
        assertThat(s.performing.fitness.vo2max?.value).isEqualTo(47.4)
    }
}
