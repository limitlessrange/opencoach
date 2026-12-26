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
import dev.opencoach.core.garmin.GarminMode
import dev.opencoach.core.insights.FakeInsightsQueries
import dev.opencoach.core.insights.InsightsService
import dev.opencoach.core.insights.effectDays
import dev.opencoach.core.journal.FakeJournalRepository
import dev.opencoach.core.notify.FakeWeighIns
import dev.opencoach.core.onboarding.FakeGarminModes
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
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.lang.reflect.Proxy
import java.time.LocalDate
import java.time.ZoneOffset

/** ADR 0033 E20: what `get_status` returns per Garmin mode. The key lists are the oracle, written from the ruling. */
class ServiceCoachReadsStatusTest {
    private val day = LocalDate.of(2026, 12, 2)
    private val clock = clockAt(day, "20:00")
    private val zone = ZoneOffset.UTC

    private val garminKeys = listOf("night", "provisional", "leadDomain", "leadState", "readinessScore", "readinessBand")

    @Suppress("UNCHECKED_CAST")
    private fun unusedTargets(): TargetQueries =
        Proxy.newProxyInstance(TargetQueries::class.java.classLoader, arrayOf(TargetQueries::class.java)) { _, method, _ ->
            throw AssertionError("TargetQueries.${method.name} must not be called by get_status")
        } as TargetQueries

    private fun reads(mode: GarminMode?): ServiceCoachReads {
        val profiles = FakeProfiles()
        val workouts = FakeWorkoutQueries()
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
            targets = TargetService(unusedTargets(), FakeWeighIns(), WeightService(FakeWeighIns(), clock, zone), TargetProfiles(profiles, sessions), workouts, clock, zone),
            checkins = checkins,
            status = StatusService(
                inputs, body, FakeBodyLogRepository(), checkins, WorkoutResponseService(workouts, dashboards, clock, zone),
                InsightsService(FakeInsightsQueries(), inputs.effectDays(), inputs, clock, zone), statusQueries, WeekVerdictService(dashboards, inputs, statusQueries), clock, zone,
                modes = mode?.let { FakeGarminModes(it) },
            ),
            workouts = workouts,
            journal = journal,
            body = body,
            clock = clock,
            zone = zone,
            modes = mode?.let { FakeGarminModes(it) },
        )
    }

    @Test
    fun `without a key get_status returns only the date, the call level, its basis and the movers`() {
        for (mode in listOf(GarminMode.NONE, GarminMode.PENDING)) {
            val status = reads(mode).status(TEST_USER)

            assertThat(status.keys).describedAs("$mode").containsExactly("date", "callLevel", "callBasis", "movers")
            assertThat(status["callBasis"]).describedAs("$mode").isEqualTo("CHECKIN")
            garminKeys.forEach { assertThat(status).describedAs("$mode $it").doesNotContainKey(it) }
        }
    }

    @Test
    fun `with a Garmin get_status keeps every key and gains the basis`() {
        val status = reads(GarminMode.CONNECTED).status(TEST_USER)

        assertThat(status.keys).containsExactly(
            "date", "night", "callLevel", "callBasis", "provisional", "leadDomain", "leadState", "readinessScore", "readinessBand", "movers",
        )
        assertThat(status["callBasis"]).isEqualTo("GARMIN")
        assertThat(reads(null).status(TEST_USER).keys).isEqualTo(status.keys)
    }
}
