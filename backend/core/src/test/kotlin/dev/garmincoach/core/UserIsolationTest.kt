package dev.garmincoach.core

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.dashboard.DashboardService
import dev.garmincoach.core.dashboard.FakeDashboardInputs
import dev.garmincoach.core.dashboard.emptyDay
import dev.garmincoach.core.dashboard.wakeOf
import dev.garmincoach.core.history.HistoryService
import dev.garmincoach.core.insights.InsightsWorld
import dev.garmincoach.core.model.BodyBatterySample
import dev.garmincoach.core.workout.FakeWorkoutQueries
import dev.garmincoach.core.workout.WorkoutResponseService
import dev.garmincoach.core.workout.workout
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * ADR 0019 section 2: a read use case returns the rows of the user it is given and nothing of any other user. The
 * fakes are keyed by [UserId], so a service that forwards the wrong id (or none) fails here before any SQL runs.
 */
class UserIsolationTest {
    private val a = TEST_USER
    private val b = OTHER_USER
    private val today = LocalDate.of(2026, 11, 20)
    private val clock = Clock.fixed(Instant.parse("2026-11-20T10:00:00Z"), ZoneOffset.UTC)

    @Test
    fun `a dashboard shows the sleep score, load and last sync of the asked user only`() {
        val inputs = FakeDashboardInputs()
        val service = DashboardService(inputs)
        inputs.of(a).put(emptyDay(today).copy(sleepScore = 81, sleepEnd = wakeOf(today)))
        inputs.of(b).put(emptyDay(today).copy(sleepScore = 42, sleepEnd = wakeOf(today)))
        inputs.of(a).samples += BodyBatterySample(wakeOf(today), 70)
        inputs.of(b).samples += BodyBatterySample(wakeOf(today), 20)
        inputs.of(a).loads[today] = 100.0
        inputs.of(b).loads[today] = 900.0
        inputs.of(a).lastSynced = Instant.parse("2026-11-20T07:30:00Z")
        inputs.of(b).lastSynced = Instant.parse("2026-11-19T01:00:00Z")

        val ofA = service.dashboard(a, today)
        val ofB = service.dashboard(b, today)

        assertThat(ofA.sleep.score.value).isEqualTo(81)
        assertThat(ofB.sleep.score.value).isEqualTo(42)
        assertThat(ofA.bodyBattery.atWake.value).isEqualTo(70)
        assertThat(ofB.bodyBattery.atWake.value).isEqualTo(20)
        assertThat(ofA.load.acute7d).isEqualTo(100.0)
        assertThat(ofB.load.acute7d).isEqualTo(900.0)
        assertThat(ofA.lastSyncedAt).isEqualTo(Instant.parse("2026-11-20T07:30:00Z"))
        assertThat(ofB.lastSyncedAt).isEqualTo(Instant.parse("2026-11-19T01:00:00Z"))
    }

    @Test
    fun `a user without any data gets an empty dashboard, not another user's`() {
        val inputs = FakeDashboardInputs()
        inputs.of(a).put(emptyDay(today).copy(sleepScore = 81))

        val ofB = DashboardService(inputs).dashboard(b, today)

        assertThat(DashboardService(inputs).dashboard(a, today).sleep.score.value).isEqualTo(81) // the data exists
        assertThat(ofB.sleep.score.value).isNull()
        assertThat(ofB.lastSyncedAt).isNull()
    }

    @Test
    fun `workouts list, count and detail only the asked user's activities, and another user's id is unknown`() {
        val queries = FakeWorkoutQueries()
        val service = WorkoutResponseService(queries, DashboardService(FakeDashboardInputs()), clock, ZoneOffset.UTC)
        queries.of(a).activities += workout(1, "2026-11-19T18:00:00Z", typeKey = "running")
        queries.of(b).activities += workout(100, "2026-11-19T19:00:00Z", typeKey = "cycling")
        queries.of(b).activities += workout(101, "2026-11-18T19:00:00Z", typeKey = "cycling")

        val pageA = service.list(a, null, null, 10)
        val pageB = service.list(b, null, null, 10)

        assertThat(pageA.workouts.map { it.id }).containsExactly(1L)
        assertThat(pageA.types.map { it.typeKey }).containsExactly("running")
        assertThat(pageB.workouts.map { it.id }).containsExactly(100L, 101L)
        assertThat(pageB.types.map { it.typeKey }).containsExactly("cycling")
        assertThat(service.detail(a, 1)).isNotNull()
        assertThat(service.detail(a, 100)).isNull() // B's id behaves exactly like an unknown id
        assertThat(service.endTime(a, 100)).isNull()
        assertThat(service.detail(b, 1)).isNull()
        assertThat(service.onLocalDate(a, LocalDate.of(2026, 11, 19)).map { it.id }).containsExactly(1L)
        assertThat(service.onLocalDate(b, LocalDate.of(2026, 11, 19)).map { it.id }).containsExactly(100L)
    }

    @Test
    fun `a workout's comparison and overlaps never include another user's activities`() {
        val queries = FakeWorkoutQueries()
        val service = WorkoutResponseService(queries, DashboardService(FakeDashboardInputs()), clock, ZoneOffset.UTC)
        queries.of(a).activities += workout(1, "2026-11-19T18:00:00Z", typeKey = "running")
        queries.of(a).activities += workout(2, "2026-11-12T18:00:00Z", typeKey = "running")
        queries.of(b).activities += workout(100, "2026-11-13T18:00:00Z", typeKey = "running")
        queries.of(b).activities += workout(101, "2026-11-19T22:00:00Z", typeKey = "cycling") // inside A's response window

        val detail = checkNotNull(service.detail(a, 1))

        assertThat(detail.comparison.sessions.map { it.id }).containsExactly(2L, 1L) // A's earlier run, then this one
        assertThat(detail.response.mornings.flatMap { it.overlaps }.map { it.id }).isEmpty()

        // and the same the other way round: B's run has no earlier run of its own, A's run 2 is not its comparison
        val ofB = checkNotNull(service.detail(b, 100))
        assertThat(ofB.comparison.sessions.map { it.id }).containsExactly(100L)
    }

    @Test
    fun `a history shows each user's own readiness inputs`() {
        val inputs = FakeDashboardInputs()
        val history = HistoryService(DashboardService(inputs), clock, ZoneOffset.UTC)
        inputs.of(a).put(emptyDay(today).copy(sleepScore = 81, restingHeartRate = 48))
        inputs.of(b).put(emptyDay(today.minusDays(1)).copy(sleepScore = 42, restingHeartRate = 61))

        val ofA = history.history(a, 7).days.associateBy { it.date }
        val ofB = history.history(b, 7).days.associateBy { it.date }

        assertThat(ofA.getValue(today).sleepScore).isEqualTo(81)
        assertThat(ofA.getValue(today.minusDays(1)).sleepScore).isNull()
        assertThat(ofB.getValue(today.minusDays(1)).sleepScore).isEqualTo(42)
        assertThat(ofB.getValue(today).sleepScore).isNull()
        assertThat(ofB.getValue(today.minusDays(1)).restingHr).isEqualTo(61)
    }

    @Test
    fun `effect cards are built from the asked user's sessions only`() {
        val world = InsightsWorld()
        world.series("running", LocalDate.of(2025, 3, 1), count = 6, hrv = 15)
        val service = world.service()

        assertThat(service.insights(a).cards).isNotEmpty()
        assertThat(service.insights(b).cards).isEmpty()
    }
}
