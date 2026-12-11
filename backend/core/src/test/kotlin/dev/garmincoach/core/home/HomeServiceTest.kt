package dev.garmincoach.core.home

import dev.garmincoach.core.TEST_USER
import dev.garmincoach.core.body.BodyAnswer
import dev.garmincoach.core.owner.*
import dev.garmincoach.core.body.BodyKind
import dev.garmincoach.core.body.BodyPart
import dev.garmincoach.core.body.BodySeverity
import dev.garmincoach.core.body.BodyService
import dev.garmincoach.core.body.FakeBodyLogRepository
import dev.garmincoach.core.body.answer
import dev.garmincoach.core.body.rating
import dev.garmincoach.core.call.CallLevel
import dev.garmincoach.core.call.CallReason
import dev.garmincoach.core.call.CallStatus
import dev.garmincoach.core.call.ReasonCode
import dev.garmincoach.core.checkin.CheckIn
import dev.garmincoach.core.checkin.CheckinService
import dev.garmincoach.core.checkin.FakeCheckinRepository
import dev.garmincoach.core.dashboard.DashboardService
import dev.garmincoach.core.dashboard.FakeDashboardInputs
import dev.garmincoach.core.dashboard.emptyDay
import dev.garmincoach.core.dashboard.wakeOf
import dev.garmincoach.core.model.BodyBatterySample
import dev.garmincoach.core.workout.FakeWorkoutQueries
import dev.garmincoach.core.workout.WorkoutResponseService
import dev.garmincoach.core.fitness.WeekVerdictService
import dev.garmincoach.core.status.FakeStatusQueries
import dev.garmincoach.core.workout.at
import dev.garmincoach.core.workout.workout
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class HomeServiceTest {
    private val bodyRepo = FakeBodyLogRepository()
    private val checkinRepo = FakeCheckinRepository()
    private val queries = FakeWorkoutQueries()
    private val inputs = FakeDashboardInputs()
    private val journalRepo = dev.garmincoach.core.journal.FakeJournalRepository()

    private fun journalService(clock: Clock, zone: ZoneId) = dev.garmincoach.core.journal.JournalService(
        journalRepo, dev.garmincoach.core.journal.FakeJournalQueries(), dev.garmincoach.core.insights.FakeInsightsQueries(), clock, zone,
    )

    private fun service(now: String = "2026-11-20T10:00:00Z", zone: ZoneId = ZoneOffset.UTC): HomeService {
        val clock = Clock.fixed(Instant.parse(now), ZoneOffset.UTC)
        val dashboards = DashboardService(inputs)
        return HomeService(
            BodyService(bodyRepo, clock, zone, journalRepo), dashboards, WorkoutResponseService(queries, dashboards, clock, zone),
            CheckinService(checkinRepo, clock, zone, dashboards), journalService(clock, zone),
            WeekVerdictService(dashboards, inputs, FakeStatusQueries()), clock, zone,
        )
    }

    /** 29 stable days up to 2026-11-20 (READY); today's sleep is [todaySleepSeconds]. */
    private fun fullStore(todaySleepSeconds: Int = 27000) {
        val today = LocalDate.of(2026, 11, 20)
        for (back in 28L downTo 0L) {
            val date = today.minusDays(back)
            inputs.put(
                emptyDay(date).copy(
                    sleepScore = 85, sleepSeconds = if (back == 0L) todaySleepSeconds else 27000, sleepEnd = wakeOf(date),
                    hrvLastNight = 60, hrvLowUpper = 45, hrvBalancedLow = 52, hrvBalancedUpper = 71,
                    restingHeartRate = 50, stressAvg = 30, steps = 8000,
                    intensityMinutesModerate = 20, intensityMinutesVigorous = 10,
                ),
            )
            inputs.samples += BodyBatterySample(wakeOf(date), 73)
            inputs.loads[date] = 100.0
        }
    }

    // CheckIn still carries soreness/areas until the checkin rewire merges; only energy/date/updatedAt matter here.
    private fun checkin(date: String, energy: Int) =
        CheckIn(LocalDate.parse(date), energy, at("2026-11-20T06:41:00Z"))

    @Test
    fun `home on an empty world has no workout, patterns, check-in or sync time and an insufficient call`() {
        val home = service().home(TEST_USER)

        assertThat(home.date).isEqualTo(LocalDate.of(2026, 11, 20))
        assertThat(home.lastSyncedAt).isNull()
        assertThat(home.checkin).isNull()
        assertThat(home.lastWorkout).isNull()
        assertThat(home.painPatterns.parts).isEmpty()
        assertThat(home.body.open).isEmpty()
        assertThat(home.call.status).isEqualTo(CallStatus.INSUFFICIENT_DATA)
        assertThat(home.call.level).isNull()
    }

    @Test
    fun `the dashboards of today and yesterday come from one read of the inputs and equal the single date ones`() {
        fullStore()
        val s = service()
        s.home(TEST_USER)
        val readsOfHome = inputs.sampleQueries.size
        inputs.sampleQueries.clear()
        DashboardService(inputs).dashboards(TEST_USER, listOf(LocalDate.of(2026, 11, 20), LocalDate.of(2026, 11, 19)))

        assertThat(inputs.sampleQueries).hasSize(1) // the batch itself: one wake-sample read for both days
        assertThat(readsOfHome).describedAs("home: one batched read for today+yesterday (+ the week verdict's own), was 3").isEqualTo(2)
    }

    @Test
    fun `lastSyncedAt and the check-in of today are passed through`() {
        inputs.lastSynced = at("2026-11-20T06:30:12Z")
        val c = checkin("2026-11-20", 4)
        checkinRepo.upsert(TEST_USER, c)
        checkinRepo.upsert(TEST_USER, checkin("2026-11-19", 1))

        val home = service().home(TEST_USER)

        assertThat(home.lastSyncedAt).isEqualTo(at("2026-11-20T06:30:12Z"))
        assertThat(home.checkin).isEqualTo(c)
    }

    @Test
    fun `finding the last workout does not run the type counts of the workout list`() {
        queries.activities += workout(1, "2026-11-20T07:00:00Z", durationSeconds = 3600.0)

        assertThat(service().home(TEST_USER).lastWorkout).isNotNull()
        assertThat(queries.typeCountCalls).isZero()
    }

    @Test
    fun `an activity still in progress is skipped in favour of the previous one`() {
        queries.activities += workout(1, "2026-11-20T07:00:00Z", durationSeconds = 3600.0) // ended 08:00
        queries.activities += workout(2, "2026-11-20T09:30:00Z", durationSeconds = 3600.0) // ends 10:30 > now

        val last = service().home(TEST_USER).lastWorkout

        assertThat(last?.detail?.workout?.id).isEqualTo(1L)
    }

    @Test
    fun `the latest ended activity wins and the last workout carries its response and route`() {
        queries.activities += workout(1, "2026-11-19T07:00:00Z")
        queries.activities += workout(2, "2026-11-20T07:00:00Z")

        val last = checkNotNull(service().home(TEST_USER).lastWorkout)

        assertThat(last.detail.workout.id).isEqualTo(2L)
        assertThat(last.response).isSameAs(last.detail.response)
        assertThat(last.route).isNull()
    }

    @Test
    fun `the last workout with the shared dashboards equals its standalone detail`() {
        fullStore()
        queries.activities += workout(1, "2026-11-18T18:00:00Z")
        queries.activities += workout(2, "2026-11-19T18:00:00Z", durationSeconds = null)
        queries.samples[2] = listOf(dev.garmincoach.core.model.HeartRateSample(at("2026-11-19T19:10:00Z"), 120))
        queries.activities += workout(3, "2026-11-20T09:30:00Z", durationSeconds = 3600.0) // in progress

        val last = checkNotNull(service().home(TEST_USER).lastWorkout)
        val clock = Clock.fixed(Instant.parse("2026-11-20T10:00:00Z"), ZoneOffset.UTC)
        val standalone = WorkoutResponseService(queries, DashboardService(inputs), clock, ZoneOffset.UTC).detail(2)

        assertThat(last.detail).isEqualTo(standalone)
    }

    @Test
    fun `only an in-progress activity means no last workout`() {
        queries.activities += workout(2, "2026-11-20T09:30:00Z", durationSeconds = 3600.0)

        assertThat(service().home(TEST_USER).lastWorkout).isNull()
    }

    @Test
    fun `sore parts with a short sleep and ready readiness are never GO and say why`() {
        fullStore(todaySleepSeconds = 18000)
        bodyRepo.upsert(TEST_USER, rating("2026-11-19", BodyPart.LOWER_BACK))

        val call = service().home(TEST_USER).call

        assertThat(call.status).isEqualTo(CallStatus.OK)
        assertThat(call.level).isNotEqualTo(CallLevel.GO)
        assertThat(call.reasons.map { it.code }).contains(ReasonCode.SIGN_WORSE, ReasonCode.COMPLAINT)
    }

    @Test
    fun `a part answered worse today is wired into the call and lowers the cap`() {
        fullStore()
        bodyRepo.upsert(TEST_USER, rating("2026-11-19", BodyPart.KNEE_LEFT, BodyKind.SORE, BodySeverity.MILD))
        val before = service().home(TEST_USER).call.level
        bodyRepo.upsert(TEST_USER, answer("2026-11-20", BodyAnswer.WORSE, BodyPart.KNEE_LEFT))

        val after = service().home(TEST_USER).call.level

        assertThat(before).isEqualTo(CallLevel.GO)
        assertThat(after).isEqualTo(CallLevel.EASY)
    }

    @Test
    fun `a hard session yesterday gives HARD_YESTERDAY from the activities of the local day before`() {
        fullStore()
        queries.activities += workout(7, "2026-11-19T17:00:00Z", typeKey = "running") // aerobic TE 3.0, anaerobic 1.0
        queries.activities += workout(8, "2026-11-18T17:00:00Z", typeKey = "running")

        val reasons = service().home(TEST_USER).call.reasons

        assertThat(reasons.map { it.code }).doesNotContain(ReasonCode.HARD_YESTERDAY) // TE 3.0 is not hard

        queries.activities.clear()
        queries.activities += workout(7, "2026-11-19T17:00:00Z", typeKey = "running").copy(aerobicTrainingEffect = 4.2)
        val hard = service().home(TEST_USER).call

        assertThat(hard.reasons.map { it.code }).contains(ReasonCode.HARD_YESTERDAY)
        assertThat(hard.level).isNotEqualTo(CallLevel.GO)
    }

    @Test
    fun `HARD_YESTERDAY cites the newest qualifying activity of yesterday`() {
        fullStore()
        queries.activities += workout(7, "2026-11-19T08:00:00Z", typeKey = "running").copy(aerobicTrainingEffect = 4.5)
        queries.activities += workout(8, "2026-11-19T17:00:00Z", typeKey = "cycling").copy(aerobicTrainingEffect = 4.1)

        val reason = service().home(TEST_USER).call.reasons.filterIsInstance<CallReason.HardYesterday>().single()

        assertThat(reason.activityId).isEqualTo(8)
    }

    @Test
    fun `check-in energy 1 gives ENERGY_LOW`() {
        fullStore()
        checkinRepo.upsert(TEST_USER, checkin("2026-11-20", 1))

        val call = service().home(TEST_USER).call

        assertThat(call.reasons.map { it.code }).contains(ReasonCode.ENERGY_LOW)
        assertThat(call.level).isNotEqualTo(CallLevel.GO)
    }

    @Test
    fun `one clock and zone decide today everywhere, 23-30 UTC is already tomorrow in Amsterdam`() {
        val now = "2026-11-20T23:30:00Z"
        checkinRepo.upsert(TEST_USER, checkin("2026-11-21", 2))
        queries.activities += workout(5, "2026-11-20T20:00:00Z", durationSeconds = 600.0)
        bodyRepo.upsert(TEST_USER, rating("2026-11-20", BodyPart.LOWER_BACK))

        val ams = service(now, ZoneId.of("Europe/Amsterdam")).home(TEST_USER)
        val utc = service(now, ZoneOffset.UTC).home(TEST_USER)

        assertThat(ams.date).isEqualTo(LocalDate.of(2026, 11, 21))
        assertThat(ams.checkin?.energy).isEqualTo(2)
        assertThat(ams.body.followUps.map { it.part }).containsExactly(BodyPart.LOWER_BACK)
        assertThat(utc.date).isEqualTo(LocalDate.of(2026, 11, 20))
        assertThat(utc.checkin).isNull()
        assertThat(utc.body.followUps).isEmpty()
        assertThat(utc.body.open.map { it.part }).containsExactly(BodyPart.LOWER_BACK)
    }

    @Test
    fun `a request spanning local midnight uses the one today for the body, patterns and tag options`() {
        // Every clock read advances one second, starting 1s before midnight: a second read would already be 11-21.
        val ticking = object : Clock() {
            private var next = Instant.parse("2026-11-20T23:59:59Z")
            override fun getZone() = ZoneOffset.UTC
            override fun withZone(zone: ZoneId?): Clock = this
            override fun instant(): Instant = next.also { next = next.plusSeconds(1) }
        }
        val dashboards = DashboardService(inputs)
        val home = HomeService(
            BodyService(bodyRepo, ticking, ZoneOffset.UTC, journalRepo), dashboards,
            WorkoutResponseService(queries, dashboards, ticking, ZoneOffset.UTC),
            CheckinService(checkinRepo, ticking, ZoneOffset.UTC, dashboards), journalService(ticking, ZoneOffset.UTC),
            WeekVerdictService(dashboards, inputs, FakeStatusQueries()), ticking, ZoneOffset.UTC,
        )
        bodyRepo.upsert(TEST_USER, rating("2026-11-20", BodyPart.LOWER_BACK))

        val result = home.home(TEST_USER)

        assertThat(result.date).isEqualTo(LocalDate.of(2026, 11, 20))
        assertThat(result.body.today.map { it.part }).containsExactly(BodyPart.LOWER_BACK)
        assertThat(result.body.followUps).isEmpty()
        assertThat(result.painPatterns.parts.map { it.part }).containsExactly(BodyPart.LOWER_BACK)
        assertThat(result.painPatterns.parts.single().open).isTrue()
        assertThat(result.journal.today.date).isEqualTo(LocalDate.of(2026, 11, 20))
        assertThat(result.journal.yesterday.date).isEqualTo(LocalDate.of(2026, 11, 19))
    }
}
