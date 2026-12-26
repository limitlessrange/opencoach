package dev.opencoach.core.planner

import dev.opencoach.core.OTHER_USER
import dev.opencoach.core.TEST_USER
import dev.opencoach.core.body.BodyService
import dev.opencoach.core.body.FakeBodyLogRepository
import dev.opencoach.core.chat.CoachReads
import dev.opencoach.core.chat.ServiceCoachReads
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
import dev.opencoach.core.json.MiniJson
import dev.opencoach.core.manual.FakeManualWorkouts
import dev.opencoach.core.notify.FakeWeighIns
import dev.opencoach.core.food.port.TargetQueries
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.weight.port.WeightQueries
import dev.opencoach.core.weight.port.WeightReading
import dev.opencoach.core.model.UserId
import dev.opencoach.core.status.FakeStatusQueries
import dev.opencoach.core.status.StatusService
import dev.opencoach.core.weight.WeightService
import dev.opencoach.core.workout.FakeWorkoutQueries
import dev.opencoach.core.workout.WorkoutResponseService
import dev.opencoach.core.workout.ManualWorkoutDraft
import dev.opencoach.core.workout.workout
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.lang.reflect.Proxy
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * ADR 0033 section 5.5: where the person's own workouts reach the coach. The history and `get_activities` carry them as `source: MANUAL` rows with
 * no id, no load and never the title; the usual week counts them by kind; another user's never appear.
 */
class ManualWorkoutCoachFeedsTest {
    private val today = day(2) // 2026-12-02
    private val manual = FakeManualWorkouts()
    private val secretTitle = "my own title that stays mine"

    private class NoWeights : WeightQueries {
        override fun readings(userId: UserId, from: LocalDate, to: LocalDate): List<WeightReading> = emptyList()
        override fun latest(userId: UserId, upTo: LocalDate): WeightReading? = null
        override fun garminGoalGrams(userId: UserId): Double? = null
    }

    private fun add(user: UserId, date: LocalDate, kind: PlannedKind, minutes: Int = 40, intensity: Intensity = Intensity.HARD, km: Double? = null, title: String? = secretTitle) =
        manual.insert(user, ManualWorkoutDraft(date, kind, title, minutes, intensity, km, null), java.time.Instant.EPOCH)

    @Suppress("UNCHECKED_CAST")
    private fun history(world: PlannerWorld): List<Map<String, Any?>> {
        val contexts = PlannerContexts(world.sig, world.calendar, world.recipes, WeightService(NoWeights(), world.clock, ZONE), world.workouts, world.clock, ZONE, manual = manual)
        val json = contexts.context(TEST_USER, WEEK, world.profiles.rows.getValue(TEST_USER)).toJson()
        assertThat(json).describedAs("the title never reaches the model").doesNotContain(secretTitle)
        return (MiniJson.parse(json) as Map<String, Any?>).let { (it["history"] as Map<String, Any?>)["last14Days"] as List<Map<String, Any?>> }
    }

    private fun world(): PlannerWorld = PlannerWorld().apply {
        enable()
        clock.now = instantAt(today, "12:00")
        sig.current = signals(today = today)
    }

    @Test
    fun `history last14Days lists a manual workout as source MANUAL with the mapped type, minutes and intensity, and no load or id`() {
        val world = world()
        add(TEST_USER, today, PlannedKind.RUN, minutes = 35, intensity = Intensity.NORMAL, km = 5.2)
        add(TEST_USER, today.minusDays(3), PlannedKind.MOBILITY, minutes = 20, intensity = Intensity.EASY)
        add(TEST_USER, today.minusDays(20), PlannedKind.RUN) // outside the 14 days
        world.workouts.activities += workout(1, "${today.minusDays(1)}T08:00:00Z", "cycling")

        val rows = history(world)

        val run = rows.single { it["type"] == "running" }
        assertThat(run).containsEntry("source", "MANUAL").containsEntry("intensity", "NORMAL").containsEntry("relative", "today")
        assertThat((run["minutes"] as Number).toInt()).isEqualTo(35)
        assertThat(run.keys).doesNotContain("load", "id", "title", "distanceKm")
        assertThat(rows.single { it["type"] == "yoga" }).containsEntry("source", "MANUAL").containsEntry("intensity", "EASY")
        assertThat(rows.single { it["type"] == "cycling" }.keys).describedAs("a Garmin row is unchanged: load, no source").contains("load").doesNotContain("source", "intensity")
        assertThat(rows).hasSize(3)
    }

    @Test
    fun `another user's manual workouts are not in the history`() {
        val world = world()
        add(OTHER_USER, today, PlannedKind.SWIM)

        assertThat(history(world)).isEmpty()
    }

    @Test
    fun `the usual week counts manual workouts by kind next to activities`() {
        val world = world()
        // 8 weeks of history: 8 manual runs of 30 minutes = 1 per week, plus 8 Garmin rides
        for (i in 0 until 8) {
            add(TEST_USER, today.minusDays(i * 7L), PlannedKind.RUN, minutes = 30)
            world.workouts.activities += workout(100L + i, "${today.minusDays(i * 7L + 1)}T08:00:00Z", "cycling")
        }
        val contexts = PlannerContexts(world.sig, world.calendar, world.recipes, WeightService(NoWeights(), world.clock, ZONE), world.workouts, world.clock, ZONE, manual = manual)

        val usual = contexts.context(TEST_USER, WEEK, world.profiles.rows.getValue(TEST_USER)).usual

        val run = usual.single { it.kind == PlannedKind.RUN }
        assertThat(run.perWeek).isEqualTo(1.0)
        assertThat(run.medianMinutes).isEqualTo(30)
        assertThat(usual.single { it.kind == PlannedKind.CYCLING }.perWeek).isEqualTo(1.0)
    }

    // ------------------------------------------------------------------------------------------------ get_activities

    private fun reads(world: PlannerWorld): ServiceCoachReads {
        val profiles = FakeProfiles()
        val foodRepo = FakeFoodRepository()
        val inputs = FakeDashboardInputs()
        val dashboards = DashboardService(inputs)
        val journal = FakeJournalRepository()
        val body = BodyService(FakeBodyLogRepository(), world.clock, ZONE, journal)
        val checkins = CheckinService(FakeCheckinRepository(), world.clock, ZONE, dashboards)
        val statusQueries = FakeStatusQueries()
        val sessions = WeekSessions(FakeWeekPlans(), FakePlanOverrides(), world.workouts, ZONE) { today }
        return ServiceCoachReads(
            food = FoodService(foodRepo, FakePlannedMeals(), FakeRecipes(emptyList()), FoodProductService(foodRepo, FakeProductSource(), world.clock), world.clock, ZONE, profiles),
            targets = TargetService(unusedPort<TargetQueries>(), FakeWeighIns(), WeightService(FakeWeighIns(), world.clock, ZONE), TargetProfiles(profiles, sessions), world.workouts, world.clock, ZONE),
            checkins = checkins,
            status = StatusService(
                inputs, body, FakeBodyLogRepository(), checkins, WorkoutResponseService(world.workouts, dashboards, world.clock, ZONE),
                InsightsService(FakeInsightsQueries(), inputs.effectDays(), inputs, world.clock, ZONE), statusQueries, WeekVerdictService(dashboards, inputs, statusQueries), world.clock, ZONE,
            ),
            workouts = world.workouts,
            journal = journal,
            body = body,
            clock = world.clock,
            zone = ZoneOffset.UTC,
            manual = manual,
        )
    }

    @Test
    fun `get_activities returns manual rows with source MANUAL, in date order among the Garmin rows, without id, load or title`() {
        val world = world()
        world.workouts.activities += workout(7001, "${today}T08:00:00Z", "running")
        add(TEST_USER, today.minusDays(1), PlannedKind.CYCLING, minutes = 60, intensity = Intensity.EASY, km = 22.5)
        add(TEST_USER, today, PlannedKind.STRENGTH, minutes = 45, intensity = Intensity.HARD)
        add(OTHER_USER, today, PlannedKind.SWIM)

        val rows = reads(world).activities(TEST_USER, today.minusDays(3), today)

        assertThat(rows.map { it["date"] }).isSorted()
        assertThat(rows).hasSize(3)
        val ride = rows.single { it["kind"] == "cycling" }
        assertThat(ride).containsEntry("source", "MANUAL").containsEntry("minutes", 60).containsEntry("distanceKm", 22.5).containsEntry("intensity", "EASY")
        assertThat(ride.keys).doesNotContain("id", "load", "title")
        assertThat(rows.single { it["kind"] == "strength_training" }).containsEntry("source", "MANUAL")
        val garmin = rows.single { it["id"] == 7001L }
        assertThat(garmin.keys).describedAs("a Garmin row has no source key").doesNotContain("source")
        assertThat(rows.toString()).doesNotContain(secretTitle).doesNotContain("swimming")
    }

    @Test
    fun `a range with more rows than MAX_ROWS keeps the newest, so today's manual workouts are never cut off by older Garmin rows`() {
        val world = world()
        val old = today.minusDays(3)
        for (i in 0 until CoachReads.MAX_ROWS) {
            world.workouts.activities += workout(8000L + i, "${old}T%02d:%02d:00Z".format(i / 60, i % 60), "running")
        }
        add(TEST_USER, today, PlannedKind.STRENGTH)
        add(TEST_USER, today.minusDays(1), PlannedKind.WALK)
        add(TEST_USER, today, PlannedKind.YOGA)

        val rows = reads(world).activities(TEST_USER, today.minusDays(3), today)

        assertThat(rows).hasSize(CoachReads.MAX_ROWS)
        assertThat(rows.map { it["date"] }).isSorted()
        assertThat(rows.count { it["source"] == "MANUAL" }).describedAs("every manual row of the newest days").isEqualTo(3)
        assertThat(rows.last()["date"]).isEqualTo(today.toString())
        assertThat(rows.mapNotNull { it["id"] }).describedAs("the three oldest Garmin rows give way").doesNotContain(8000L, 8001L, 8002L).contains(8003L, 8099L)

        // The Garmin rows are cut the same way before the merge: with 101 of them today's newest one is kept, the oldest is not.
        world.workouts.activities += workout(8100L, "${today}T06:00:00Z", "running")
        val garminOnly = reads(world).activities(TEST_USER, today.minusDays(3), today).filter { it["source"] == null }
        assertThat(garminOnly.mapNotNull { it["id"] }).contains(8100L).doesNotContain(8000L)
    }

    @Test
    fun `get_activities honours the requested range for manual rows`() {
        val world = world()
        add(TEST_USER, today.minusDays(10), PlannedKind.RUN)

        assertThat(reads(world).activities(TEST_USER, today.minusDays(3), today)).isEmpty()
        assertThat(reads(world).activities(TEST_USER, today.minusDays(10), today.minusDays(10))).hasSize(1)
    }

    private inline fun <reified T : Any> unusedPort(): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
            throw AssertionError("${T::class.simpleName}.${method.name} must not be called by get_activities")
        } as T
}
