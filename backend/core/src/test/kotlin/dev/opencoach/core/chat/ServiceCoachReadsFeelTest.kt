package dev.opencoach.core.chat

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.body.BodyService
import dev.opencoach.core.body.FakeBodyLogRepository
import dev.opencoach.core.checkin.CheckinService
import dev.opencoach.core.checkin.FakeCheckinRepository
import dev.opencoach.core.dashboard.DashboardService
import dev.opencoach.core.dashboard.FakeDashboardInputs
import dev.opencoach.core.fitness.WeekVerdictService
import dev.opencoach.core.food.FakeFoodRepository
import dev.opencoach.core.food.FakePlannedMeals
import dev.opencoach.core.food.FakeProductSource
import dev.opencoach.core.food.FoodProductService
import dev.opencoach.core.food.FoodService
import dev.opencoach.core.food.TargetService
import dev.opencoach.core.insights.FakeInsightsQueries
import dev.opencoach.core.insights.InsightsService
import dev.opencoach.core.insights.effectDays
import dev.opencoach.core.journal.FakeJournalRepository
import dev.opencoach.core.notify.FakeFeels
import dev.opencoach.core.notify.FakeWeighIns
import dev.opencoach.core.notify.Feel
import dev.opencoach.core.food.port.TargetQueries
import dev.opencoach.core.planner.FakePlanOverrides
import dev.opencoach.core.planner.FakeProfiles
import dev.opencoach.core.planner.FakeRecipes
import dev.opencoach.core.planner.FakeWeekPlans
import dev.opencoach.core.planner.TargetProfiles
import dev.opencoach.core.planner.WeekSessions
import dev.opencoach.core.planner.clockAt
import dev.opencoach.core.planner.day
import dev.opencoach.core.status.FakeStatusQueries
import dev.opencoach.core.status.StatusService
import dev.opencoach.core.weight.WeightService
import dev.opencoach.core.workout.FakeWorkoutQueries
import dev.opencoach.core.workout.WorkoutResponseService
import dev.opencoach.core.workout.workout
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.lang.reflect.Proxy
import java.time.LocalDate
import java.time.ZoneOffset

/** A port the test never reaches: any call fails loudly (no mocking framework in core). */
private inline fun <reified T : Any> unusedPort(): T =
    Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
        throw AssertionError("${T::class.simpleName}.${method.name} must not be called by get_activities")
    } as T

/** ADR 0021 R42.7 (N5): what the coach's activity read carries of the feel, and never the note. */
class ServiceCoachReadsFeelTest {
    private val day = LocalDate.of(2026, 12, 2)
    private val clock = clockAt(day, "20:00")
    private val zone = ZoneOffset.UTC
    private val workouts = FakeWorkoutQueries()
    private val feels = FakeFeels()

    private fun reads(): ServiceCoachReads {
        val profiles = FakeProfiles()
        val foodRepo = FakeFoodRepository()
        val inputs = FakeDashboardInputs()
        val dashboards = DashboardService(inputs)
        val journal = FakeJournalRepository()
        val body = BodyService(FakeBodyLogRepository(), clock, zone, journal)
        val checkins = CheckinService(FakeCheckinRepository(), clock, zone, dashboards)
        val statusQueries = FakeStatusQueries()
        val sessions = WeekSessions(FakeWeekPlans(), FakePlanOverrides(), workouts, zone) { day }
        return ServiceCoachReads(
            food = FoodService(foodRepo, FakePlannedMeals(), FakeRecipes(emptyList()), FoodProductService(foodRepo, FakeProductSource(), clock), clock, zone, profiles),
            targets = TargetService(unusedPort<TargetQueries>(), FakeWeighIns(), WeightService(FakeWeighIns(), clock, zone), TargetProfiles(profiles, sessions), workouts, clock, zone),
            checkins = checkins,
            status = StatusService(
                inputs, body, FakeBodyLogRepository(), checkins, WorkoutResponseService(workouts, dashboards, clock, zone),
                InsightsService(FakeInsightsQueries(), inputs.effectDays(), inputs, clock, zone), statusQueries, WeekVerdictService(dashboards, inputs, statusQueries), clock, zone,
            ),
            workouts = workouts,
            journal = journal,
            body = body,
            clock = clock,
            zone = zone,
            feels = feels,
        )
    }

    @Test
    fun `get_activities rows carry the feel and never the note`() {
        workouts.activities += workout(7001, "2026-12-02T08:00:00Z", typeKey = "running")
        workouts.activities += workout(7002, "2026-12-02T12:00:00Z", typeKey = "cycling")
        val secret = "my knee felt strange on the descent"
        feels.save(TEST_USER, 7001, Feel.HARD, secret, clock.now)

        val rows = reads().activities(TEST_USER, day, day)

        val hard = rows.single { it["id"] == 7001L }
        val none = rows.single { it["id"] == 7002L }
        assertThat(hard["feel"]).isEqualTo("HARD")
        assertThat(none).describedAs("an activity without a feel has no key at all").doesNotContainKey("feel")
        assertThat(rows.toString()).describedAs("the note text is nowhere in what the coach reads").doesNotContain(secret).doesNotContain("note")
    }
}
