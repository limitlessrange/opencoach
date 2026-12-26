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
import dev.opencoach.core.food.FoodEntry
import dev.opencoach.core.food.FoodProductService
import dev.opencoach.core.food.FoodService
import dev.opencoach.core.food.FoodSlot
import dev.opencoach.core.food.FoodSource
import dev.opencoach.core.food.FoodUnit
import dev.opencoach.core.food.Nova
import dev.opencoach.core.food.NovaSource
import dev.opencoach.core.food.TargetService
import dev.opencoach.core.insights.FakeInsightsQueries
import dev.opencoach.core.insights.InsightsService
import dev.opencoach.core.insights.effectDays
import dev.opencoach.core.journal.FakeJournalRepository
import dev.opencoach.core.notify.FakeWeighIns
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

/** ADR 0042 section 9 (ruling N10): NOVA never enters coach input; `get_food_day` has exactly the keys named here (carbs and fat since ADR 0041 V17). */
class CoachReadsNovaTest {
    private val today = LocalDate.of(2026, 12, 14)
    private val day = today.minusDays(1)
    private val clock = clockAt(today, "20:00")
    private val zone = ZoneOffset.UTC
    private val foodRepo = FakeFoodRepository()

    /** A past day reads its stored target: none stored. Everything else fails loudly. */
    private fun noStoredTargets(): TargetQueries =
        Proxy.newProxyInstance(TargetQueries::class.java.classLoader, arrayOf(TargetQueries::class.java)) { _, method, _ ->
            if (method.name.startsWith("storedBetween")) emptyList<Any>() else throw AssertionError("TargetQueries.${method.name} must not be called by get_food_day")
        } as TargetQueries

    private fun reads(): ServiceCoachReads {
        val profiles = FakeProfiles()
        val inputs = FakeDashboardInputs()
        val dashboards = DashboardService(inputs)
        val journal = FakeJournalRepository()
        val body = BodyService(FakeBodyLogRepository(), clock, zone, journal)
        val checkins = CheckinService(FakeCheckinRepository(), clock, zone, dashboards)
        val statusQueries = FakeStatusQueries()
        val workouts = FakeWorkoutQueries()
        val sessions = WeekSessions(FakeWeekPlans(), FakePlanOverrides(), workouts, zone) { today }
        return ServiceCoachReads(
            food = FoodService(foodRepo, FakePlannedMeals(), FakeRecipes(emptyList()), FoodProductService(foodRepo, FakeProductSource(), clock), clock, zone, profiles),
            targets = TargetService(noStoredTargets(), FakeWeighIns(), WeightService(FakeWeighIns(), clock, zone), TargetProfiles(profiles, sessions), workouts, clock, zone),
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

    @Test
    fun `get_food_day keeps its keys and carries no NOVA group, source or share, however the entries are classified`() {
        foodRepo.seed(TEST_USER, FoodEntry(1, day, FoodSlot.LUNCH, FoodSource.ESTIMATE, "Cola", 330.0, FoodUnit.MILLILITRE, 139.0, 0.0, 35.0, 0.0, null, null, null, false, false, nova = Nova(4, NovaSource.ESTIMATE)))
        foodRepo.seed(TEST_USER, FoodEntry(2, day, FoodSlot.DINNER, FoodSource.OFF, "Melk", 200.0, FoodUnit.MILLILITRE, 92.0, 6.8, 9.6, 3.0, "8710400000002", null, null, false, false, nova = Nova(1, NovaSource.OFF)))

        val result = reads().foodDay(TEST_USER, day)

        assertThat(result.keys).containsExactly("date", "entries", "totals", "incomplete", "target", "plannedMeals")
        val entries = result["entries"] as List<*>
        assertThat(entries).hasSize(2)
        // ADR 0041 V17 added carbs and fat; micros and alcohol stay out (V11, ADR 0022 F27.7).
        for (entry in entries) assertThat((entry as Map<*, *>).keys).containsExactly("id", "slot", "name", "amount", "unit", "kcal", "proteinG", "carbsG", "fatG")
        assertThat((entries.first() as Map<*, *>)["carbsG"]).isEqualTo(35.0)
        assertThat((result["totals"] as Map<*, *>).keys).containsExactly("source", "kcal", "proteinG")
        assertThat(result.toString().lowercase()).doesNotContain("nova").doesNotContain("upf")
    }
}
