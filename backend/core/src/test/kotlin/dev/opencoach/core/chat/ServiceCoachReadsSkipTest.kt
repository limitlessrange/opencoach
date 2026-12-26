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
import dev.opencoach.core.notify.FakeWeighIns
import dev.opencoach.core.food.port.TargetQueries
import dev.opencoach.core.plan.PlanMeal
import dev.opencoach.core.planner.FakePlanOverrides
import dev.opencoach.core.planner.FakeProfiles
import dev.opencoach.core.planner.FakeRecipes
import dev.opencoach.core.planner.FakeWeekPlans
import dev.opencoach.core.planner.TargetProfiles
import dev.opencoach.core.planner.WeekSessions
import dev.opencoach.core.planner.clockAt
import dev.opencoach.core.status.FakeStatusQueries
import dev.opencoach.core.status.StatusService
import dev.opencoach.core.weight.WeightService
import dev.opencoach.core.workout.FakeWorkoutQueries
import dev.opencoach.core.workout.WorkoutResponseService
import dev.opencoach.core.food.MealRef
import dev.opencoach.core.plan.MealSlot
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.lang.reflect.Proxy
import java.time.LocalDate
import java.time.ZoneOffset

/** ADR 0022 F35.4: the coach's food read leaves a skipped planned meal out and has no new key. */
class ServiceCoachReadsSkipTest {
    private val today = LocalDate.of(2026, 12, 2)
    private val tomorrow = today.plusDays(1) // a future day needs no target data
    private val clock = clockAt(today, "20:00")
    private val zone = ZoneOffset.UTC
    private val workouts = FakeWorkoutQueries()
    private val planned = FakePlannedMeals()
    private val foodRepo = FakeFoodRepository()
    private val profiles = FakeProfiles()
    private val food = FoodService(foodRepo, planned, FakeRecipes(emptyList()), FoodProductService(foodRepo, FakeProductSource(), clock), clock, zone, profiles)

    private fun unusedTargets(): TargetQueries =
        Proxy.newProxyInstance(TargetQueries::class.java.classLoader, arrayOf(TargetQueries::class.java)) { _, method, _ ->
            throw AssertionError("TargetQueries.${method.name} must not be called for a future day")
        } as TargetQueries

    private fun reads(): ServiceCoachReads {
        val inputs = FakeDashboardInputs()
        val dashboards = DashboardService(inputs)
        val journal = FakeJournalRepository()
        val body = BodyService(FakeBodyLogRepository(), clock, zone, journal)
        val checkins = CheckinService(FakeCheckinRepository(), clock, zone, dashboards)
        val statusQueries = FakeStatusQueries()
        val sessions = WeekSessions(FakeWeekPlans(), FakePlanOverrides(), workouts, zone) { today }
        return ServiceCoachReads(
            food = food,
            targets = TargetService(unusedTargets(), FakeWeighIns(), WeightService(FakeWeighIns(), clock, zone), TargetProfiles(profiles, sessions), workouts, clock, zone),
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
        )
    }

    @Suppress("UNCHECKED_CAST")
    @Test
    fun `get_food_day leaves a skipped planned meal out and keeps the keys of the others`() {
        planned.meals[TEST_USER] = mutableListOf(
            PlanMeal(40, tomorrow, MealSlot.BREAKFAST, "r1", "Havermout", 300.0, 1),
            PlanMeal(41, tomorrow, MealSlot.DINNER, "r2", "Linzensoep", 420.0, 2),
        )
        food.setSkipped(TEST_USER, tomorrow, MealRef.Planned(40), true)

        val meals = reads().foodDay(TEST_USER, tomorrow)["plannedMeals"] as List<Map<String, Any?>>

        assertThat(meals).containsExactly(mapOf("slot" to "DINNER", "recipe" to "Linzensoep", "kcalPerServing" to 420.0, "logged" to false))
    }
}
