package dev.opencoach.core.food

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.garmin.GarminMode
import dev.opencoach.core.manual.FakeBodyProfiles
import dev.opencoach.core.model.UserId
import dev.opencoach.core.onboarding.ActiveFunctions
import dev.opencoach.core.onboarding.ActiveFunctionsReader
import dev.opencoach.core.onboarding.DefaultsFrom
import dev.opencoach.core.onboarding.FakeFunctionEvidence
import dev.opencoach.core.onboarding.FakeFunctionsRepository
import dev.opencoach.core.onboarding.FakeGarminModes
import dev.opencoach.core.onboarding.FunctionDefaults
import dev.opencoach.core.onboarding.StoredFunctions
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.planner.FakePlanOverrides
import dev.opencoach.core.planner.FakeProfiles
import dev.opencoach.core.planner.FakeWeekPlans
import dev.opencoach.core.profile.FixedSession
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.planner.TargetProfiles
import dev.opencoach.core.planner.WeekSessions
import dev.opencoach.core.workout.FakeWorkoutQueries
import dev.opencoach.core.planner.MutableTestClock
import dev.opencoach.core.planner.clockAt
import dev.opencoach.core.planner.content
import dev.opencoach.core.planner.instantAt
import dev.opencoach.core.planner.workout
import dev.opencoach.core.food.port.DayBurn
import dev.opencoach.core.food.port.StoredTarget
import dev.opencoach.core.food.port.TargetQueries
import dev.opencoach.core.weight.WeightDirection
import dev.opencoach.core.weight.WeightGrip
import dev.opencoach.core.weight.WeightService
import dev.opencoach.core.weight.port.WeightQueries
import dev.opencoach.core.weight.port.WeightReading
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

private class FakeTargetQueries : TargetQueries {
    val entries = mutableListOf<Pair<UserId, FoodEntry>>()
    val totals = mutableMapOf<Pair<UserId, LocalDate>, GarminTotals>()
    val incomplete = mutableSetOf<Pair<UserId, LocalDate>>()
    val complete = mutableSetOf<Pair<UserId, LocalDate>>()
    val burned = mutableMapOf<Pair<UserId, LocalDate>, DayBurn>()
    val stored = mutableMapOf<Pair<UserId, LocalDate>, StoredTarget>()
    var saves = 0

    override fun entriesBetween(userId: UserId, from: LocalDate, to: LocalDate) =
        entries.filter { it.first == userId && it.second.date in from..to }.map { it.second }

    override fun garminTotalsBetween(userId: UserId, from: LocalDate, to: LocalDate) =
        totals.filterKeys { it.first == userId && it.second in from..to }.mapKeys { it.key.second }

    override fun dayStatements(userId: UserId, from: LocalDate, to: LocalDate): Map<LocalDate, DayStatement> =
        (incomplete.filter { it.first == userId && it.second in from..to }.associate { it.second to DayStatement.INCOMPLETE } +
            complete.filter { it.first == userId && it.second in from..to }.associate { it.second to DayStatement.COMPLETE })

    /** Every range asked of [burnedBetween], in order. */
    val burnedReads = mutableListOf<Pair<LocalDate, LocalDate>>()

    override fun burnedBetween(userId: UserId, from: LocalDate, to: LocalDate): Map<LocalDate, DayBurn> {
        burnedReads += from to to
        return burned.filterKeys { it.first == userId && it.second in from..to }.mapKeys { it.key.second }
    }

    override fun storedBetween(userId: UserId, from: LocalDate, to: LocalDate) =
        stored.filterKeys { it.first == userId && it.second in from..to }.values.sortedBy { it.date }

    override fun save(userId: UserId, target: StoredTarget, now: Instant) {
        saves++
        stored[userId to target.date] = target
    }
}

private class FakeWeights : WeightQueries {
    val rows = mutableListOf<WeightReading>()
    override fun readings(userId: UserId, from: LocalDate, to: LocalDate) = rows.filter { it.date in from..to }.sortedBy { it.timestamp }
    override fun latest(userId: UserId, upTo: LocalDate) = rows.filter { it.date <= upTo }.maxByOrNull { it.timestamp }
    var garminGoalGrams: Double? = null
    override fun garminGoalGrams(userId: UserId): Double? = garminGoalGrams
}

/** The orchestration of ADR 0022 F3 with fakes: what is stored, what an earlier day shows, the history and the coach numbers. */
class TargetServiceTest {
    private val monday = LocalDate.of(2026, 11, 30)
    private val clock: MutableTestClock = clockAt(monday, "09:00")
    private val queries = FakeTargetQueries()
    private val weightRows = FakeWeights()
    private val plans = FakeWeekPlans()
    private val profiles = FakeProfiles()
    private val activities = FakeWorkoutQueries()
    private val sessions = WeekSessions(plans, FakePlanOverrides(), activities, ZoneOffset.UTC) { monday }
    private val service = TargetService(queries, weightRows, WeightService(weightRows, clock, ZoneOffset.UTC), TargetProfiles(profiles, sessions), activities, clock, ZoneOffset.UTC)

    private fun fixed(day: DayOfWeek, minutes: Int, kind: PlannedKind = PlannedKind.RUN, intensity: Intensity = Intensity.NORMAL, start: String = "18:00") =
        FixedSession(day, LocalTime.parse(start), minutes, kind, intensity, "")

    private fun weighIn(kg: Double) {
        weightRows.rows += (0..6).map { WeightReading(instantAt(monday.minusDays(it.toLong()), "07:00"), monday.minusDays(it.toLong()), kg) }
    }

    /** A finished activity [daysAgo] days before [monday], 08:00 local, with the training effect that makes it NORMAL. */
    private fun done(id: Long, daysAgo: Long, minutes: Int, typeKey: String = "running") {
        activities.activities += dev.opencoach.core.workout.workout(
            id, "${monday.minusDays(daysAgo)}T08:00:00Z", typeKey = typeKey, durationSeconds = minutes * 60.0,
        ).copy(aerobicTrainingEffect = 2.5, anaerobicTrainingEffect = 0.5)
    }

    private fun garminDays(count: Int, total: Double = 2600.0, bmr: Double = 1700.0) {
        (1..count).forEach { queries.burned[TEST_USER to monday.minusDays(it.toLong())] = DayBurn(total, bmr) }
    }

    private fun quickEntry(date: LocalDate, kcal: Double, name: String = "Boterham met kaas", protein: Double? = 20.0) {
        queries.entries += TEST_USER to FoodEntry(
            queries.entries.size + 1L, date, FoodSlot.LUNCH, FoodSource.QUICK, name, 1.0, FoodUnit.SERVING, kcal, protein, null, null, null, null, null,
            hidden = false, invalid = false,
        )
    }

    private fun acceptedPlan(intensity: Intensity) {
        val id = checkNotNull(plans.createGenerating(TEST_USER, monday, clock.now))
        plans.complete(TEST_USER, id, content(workout(monday, intensity = intensity)), clock.now)
        plans.accept(TEST_USER, id, clock.now)
    }

    @Test
    fun `without any Garmin calories there is no target`() {
        assertThat(service.targetOf(TEST_USER, monday)?.target?.kcal).isNull()
        assertThat(service.targetOf(TEST_USER, monday)?.target?.source).isEqualTo(ExpenditureSource.NONE)
    }

    @Test
    fun `today's target comes from Garmin calories, the profile pace and the weight`() {
        garminDays(7)
        weightRows.rows += (0..6).map { WeightReading(instantAt(monday.minusDays(it.toLong()), "07:00"), monday.minusDays(it.toLong()), 90.0) }
        profiles.rows[TEST_USER] = CoachProfile(weightDirection = WeightDirection.LOSE, weightPaceKgPerWeek = 0.5)

        val target = checkNotNull(service.targetOf(TEST_USER, monday)).target

        // LOSE 0.5 kg a week = 550 kcal; no plan = no training
        assertThat(target.kcal).isEqualTo(2050)
        assertThat(target.source).isEqualTo(ExpenditureSource.GARMIN)
        assertThat(target.proteinG).isEqualTo(162)
    }

    @Test
    fun `with both goals the profile goal sets protein and the goal-reached energy row (ADR 0037 S2)`() {
        garminDays(7)
        weighIn(92.0)
        weightRows.garminGoalGrams = 93000.0
        profiles.rows[TEST_USER] = CoachProfile(weightDirection = WeightDirection.LOSE, weightPaceKgPerWeek = 0.5, weightGoalKg = 90.0)
        val bothGoals = TargetService(
            queries, weightRows, WeightService(weightRows, clock, ZoneOffset.UTC, profileGoalKg = { profiles.find(it)?.weightGoalKg }),
            TargetProfiles(profiles, sessions), activities, clock, ZoneOffset.UTC,
        )

        val target = checkNotNull(bothGoals.targetOf(TEST_USER, monday)).target

        // Garmin's 93 would read "reached" (avg7 92 <= 93: deficit 0, protein 167); the profile's 90 is not reached: the 550 kcal pace stands
        assertThat(target.deficitKcal).isEqualTo(550.0)
        assertThat(target.kcal).isEqualTo(2050)
        assertThat(target.proteinG).isEqualTo(162)
    }

    @Test
    fun `with only a Garmin goal it still sets protein and the goal-reached row`() {
        garminDays(7)
        weighIn(92.0)
        weightRows.garminGoalGrams = 93000.0
        profiles.rows[TEST_USER] = CoachProfile(weightDirection = WeightDirection.LOSE, weightPaceKgPerWeek = 0.5)

        val target = checkNotNull(service.targetOf(TEST_USER, monday)).target

        assertThat(target.deficitKcal).isEqualTo(0.0)
        assertThat(target.proteinG).isEqualTo(167)
    }

    @Test
    fun `the strongest unskipped workout of today's accepted plan sets the training adjustment, a draft does not`() {
        garminDays(7)
        profiles.rows[TEST_USER] = CoachProfile(weightPaceKgPerWeek = 0.0)
        assertThat(checkNotNull(service.targetOf(TEST_USER, monday)).target.trainingAdjustKcal).isEqualTo(0)

        acceptedPlan(Intensity.HARD)

        val target = checkNotNull(service.targetOf(TEST_USER, monday)).target
        assertThat(target.trainingAdjustKcal).isEqualTo(300)
        assertThat(target.kcal).isEqualTo(2900)
    }

    @Test
    fun `reading today stores the day once, a second read replaces the row`() {
        garminDays(7)

        service.targetOf(TEST_USER, monday)
        service.targetOf(TEST_USER, monday)

        assertThat(queries.stored).hasSize(1)
        assertThat(queries.stored.getValue(TEST_USER to monday).source).isEqualTo(ExpenditureSource.GARMIN)
    }

    @Test
    fun `an earlier day shows what was stored for it, a day without a row and a later day have no target`() {
        queries.stored[TEST_USER to monday.minusDays(1)] = StoredTarget(monday.minusDays(1), 2600.0, null, 2600.0, 2250, 144, 550.0, 200, false, ExpenditureSource.GARMIN)

        val past = checkNotNull(service.targetOf(TEST_USER, monday.minusDays(1))).target

        assertThat(past).isEqualTo(Target(2250, 144, ExpenditureSource.GARMIN, 2600.0, 550.0, 200, false, floorBasis = FloorBasis.GARMIN))
        assertThat(service.targetOf(TEST_USER, monday.minusDays(2))).isNull()
        assertThat(service.targetOf(TEST_USER, monday.plusDays(1))).isNull()
        assertThat(queries.saves).isZero()
    }

    @Test
    fun `smoothing uses the latest stored adaptive estimate of the 14 days before today`() {
        garminDays(28)
        (1..28).forEach { quickEntry(monday.minusDays(it.toLong()), 2800.0) }
        weightRows.rows += listOf(28L, 29L, 30L, 1L, 2L, 3L).map { WeightReading(instantAt(monday.minusDays(it), "07:00"), monday.minusDays(it), 80.0) }
        queries.stored[TEST_USER to monday.minusDays(3)] = StoredTarget(monday.minusDays(3), 2600.0, 2000.0, 2000.0, 1800, 144, 0.0, 0, false, ExpenditureSource.ADAPTIVE)

        val target = checkNotNull(service.targetOf(TEST_USER, monday)).target

        assertThat(target.source).isEqualTo(ExpenditureSource.ADAPTIVE)
        assertThat(target.expenditureKcal).isEqualTo(0.8 * 2000.0 + 0.2 * 2800.0)
    }

    @Test
    fun `A5 the learning is the complete log days and the weight grip of the 28 days before today, and stores nothing`() {
        garminDays(7)
        (1..9).forEach { quickEntry(monday.minusDays(it.toLong()), 2600.0) }
        quickEntry(monday, 2600.0) // today is not over: not counted
        quickEntry(monday.minusDays(29), 2600.0) // outside the window
        // scatter: days 1, 3, ... 19 alternating 82.25 / 77.75 kg
        weightRows.rows += (0 until 10).map { i ->
            val d = monday.minusDays(1L + 2 * i)
            WeightReading(instantAt(d, "07:00"), d, if (i % 2 == 0) 82.25 else 77.75)
        }

        val learning = service.learning(TEST_USER)

        assertThat(learning.completeDays).isEqualTo(9)
        assertThat(learning.weight.grip).isEqualTo(WeightGrip.NOISY)
        assertThat(learning.weight.weighIns).isEqualTo(10)
        assertThat(queries.saves).isZero()
    }

    @Test
    fun `F24 5 today's target and an earlier day's both carry the weight grip of their own 28 days`() {
        garminDays(7)
        weightRows.rows += listOf(1L, 10L, 19L, 27L).map { WeightReading(instantAt(monday.minusDays(it), "07:00"), monday.minusDays(it), 80.0) }
        queries.stored[TEST_USER to monday.minusDays(1)] = StoredTarget(monday.minusDays(1), 2600.0, null, 2600.0, 2050, 144, 550.0, 0, false, ExpenditureSource.GARMIN)

        assertThat(service.targetOf(TEST_USER, monday)?.weight).matches { it?.grip == WeightGrip.OK && it.weighIns == 4 }
        assertThat(service.targetOf(TEST_USER, monday.minusDays(1))?.weight).describedAs("yesterday's window ends the day before: three weigh-ins")
            .matches { it?.grip == WeightGrip.SPARSE && it.weighIns == 3 }
    }

    @Test
    fun `F24 8 2 a stored adaptive estimate is kept while the grip is SPARSE, until 28 days after the last OK day`() {
        garminDays(28)
        (1..28).forEach { quickEntry(monday.minusDays(it.toLong()), 2800.0) }
        queries.stored[TEST_USER to monday.minusDays(1)] = StoredTarget(monday.minusDays(1), 2600.0, 2300.0, 2300.0, 1750, 144, 550.0, 0, false, ExpenditureSource.ADAPTIVE)
        // weighed weekly on days 35, 42, 49 and 56 before today: the last OK window was 28 days ago (needs readings 56 days back)
        weightRows.rows += listOf(35L, 42L, 49L, 56L).map { WeightReading(instantAt(monday.minusDays(it), "07:00"), monday.minusDays(it), 80.0) }

        val kept = checkNotNull(service.targetOf(TEST_USER, monday))
        assertThat(kept.target.source).isEqualTo(ExpenditureSource.ADAPTIVE)
        assertThat(kept.target.expenditureKcal).isEqualTo(2300.0)
        assertThat(kept.weight.grip).describedAs("kept: ADAPTIVE with a grip that is not OK").isEqualTo(WeightGrip.SPARSE)

        clock.now = instantAt(monday.plusDays(1), "09:00")
        val expired = checkNotNull(service.targetOf(TEST_USER, monday.plusDays(1)))
        assertThat(expired.target.source).describedAs("29 days after the last OK day").isEqualTo(ExpenditureSource.GARMIN)
    }

    private fun adaptiveSetup(storedAt: Long) {
        garminDays(28)
        (1..28).forEach { quickEntry(monday.minusDays(it.toLong()), 2800.0) }
        weightRows.rows += listOf(28L, 29L, 30L, 1L, 2L, 3L).map { WeightReading(instantAt(monday.minusDays(it), "07:00"), monday.minusDays(it), 80.0) }
        queries.stored[TEST_USER to monday.minusDays(storedAt)] = StoredTarget(monday.minusDays(storedAt), 2600.0, 2000.0, 2000.0, 1800, 144, 0.0, 0, false, ExpenditureSource.ADAPTIVE)
    }

    @Test
    fun `two reads of today give the same adaptive expenditure, today's own row is never smoothed again`() {
        adaptiveSetup(storedAt = 3)

        val first = checkNotNull(service.targetOf(TEST_USER, monday)).target.expenditureKcal
        val second = checkNotNull(service.targetOf(TEST_USER, monday)).target.expenditureKcal

        assertThat(first).isEqualTo(0.8 * 2000.0 + 0.2 * 2800.0)
        assertThat(second).isEqualTo(first)
    }

    @Test
    fun `an adaptive estimate stored 15 days ago is too old to smooth with, the Garmin mean is the seed`() {
        adaptiveSetup(storedAt = 15)

        val target = checkNotNull(service.targetOf(TEST_USER, monday)).target

        assertThat(target.source).isEqualTo(ExpenditureSource.ADAPTIVE)
        assertThat(target.expenditureKcal).isEqualTo(0.8 * 2600.0 + 0.2 * 2800.0)
    }

    @Test
    fun `the history has one row per day, today last, with intake, completeness and the stored target`() {
        garminDays(7)
        quickEntry(monday.minusDays(1), 2600.0)
        quickEntry(monday.minusDays(2), 900.0)
        queries.incomplete += TEST_USER to monday.minusDays(3)
        quickEntry(monday.minusDays(3), 2600.0)

        val days = service.historyWithWeeks(TEST_USER, 1).days

        assertThat(days.map { it.date }).containsExactlyElementsOf((6 downTo 0).map { monday.minusDays(it.toLong()) })
        val byDate = days.associateBy { it.date }
        assertThat(byDate.getValue(monday.minusDays(1))).matches { it.intakeKcal == 2600.0 && it.complete }
        assertThat(byDate.getValue(monday.minusDays(2))).matches { it.intakeKcal == 900.0 && !it.complete }
        assertThat(byDate.getValue(monday.minusDays(3))).matches { it.intakeKcal == 2600.0 && !it.complete }
        assertThat(byDate.getValue(monday.minusDays(4))).matches { it.intakeKcal == null && !it.complete && it.source == ExpenditureSource.NONE && it.targetKcal == null }
        assertThat(byDate.getValue(monday)).matches { it.source == ExpenditureSource.GARMIN && it.targetKcal != null && it.expenditureKcal == 2600.0 }
    }

    private fun burnedHistoryService(mode: GarminMode?) =
        TargetService(
            queries, weightRows, WeightService(weightRows, clock, ZoneOffset.UTC), TargetProfiles(profiles, sessions), activities, clock, ZoneOffset.UTC,
            modes = mode?.let { FakeGarminModes(it) },
        )

    /** Garmin days 1..13 before Monday, complete intake on 8 of them (the week of Monday 23 Nov gets 6, the earlier days of 17-22 Nov the rest). */
    private fun burnedAndEatenDays() {
        garminDays(13)
        (1..7).forEach { quickEntry(monday.minusDays(it.toLong()), 2400.0) } // Mon 23 .. Sun 29: every day eats 200 under what it burns
        quickEntry(monday, 700.0) // today, still running
        queries.burned[TEST_USER to monday] = DayBurn(null, null, heartRateMeasured = true) // the watch uploaded after midnight: yesterday is settled
    }

    @Test
    fun `yesterday waits for the watch in the history, also when today has no Garmin row at all`() {
        burnedAndEatenDays()
        val yesterday = monday.minusDays(1)
        fun balanceOf(day: LocalDate) = service.historyWithWeeks(TEST_USER, 2).days.single { it.date == day }.balanceKcal

        assertThat(balanceOf(yesterday)).isEqualTo(-200)

        queries.burned[TEST_USER to monday] = DayBurn(null, null, heartRateMeasured = false)
        assertThat(balanceOf(yesterday)).isNull()
        assertThat(balanceOf(yesterday.minusDays(1))).isEqualTo(-200)
        assertThat(service.historyWithWeeks(TEST_USER, 2).weeks.first().countedDays).isEqualTo(6)

        queries.burned.remove(TEST_USER to monday)
        assertThat(balanceOf(yesterday)).isNull()
    }

    @Test
    fun `the history sends burned, resting, active and the difference of each day and a mean per week`() {
        burnedAndEatenDays()

        val history = service.historyWithWeeks(TEST_USER, 2)
        val byDate = history.days.associateBy { it.date }

        val yesterday = byDate.getValue(monday.minusDays(1))
        assertThat(listOf(yesterday.burnedKcal, yesterday.burnedRestingKcal, yesterday.burnedActiveKcal, yesterday.balanceKcal)).containsExactly(2600, 1700, 900, -200)
        val todayRow = byDate.getValue(monday)
        assertThat(listOf(todayRow.burnedKcal, todayRow.balanceKcal)).containsExactly(null, null) // today has no Garmin row in this fixture
        assertThat(byDate.getValue(monday.minusDays(9)).balanceKcal).isNull() // burned, nothing eaten
        assertThat(byDate.getValue(monday.minusDays(9)).burnedKcal).isEqualTo(2600)
        assertThat(history.weeks).containsExactly(BalanceWeek(monday.minusDays(7), 7, -200), BalanceWeek(monday, 0, null))
    }

    @Test
    fun `without a Garmin nothing burned is sent`() {
        burnedAndEatenDays()
        val connected = service.historyWithWeeks(TEST_USER, 2)

        val none = burnedHistoryService(GarminMode.NONE).historyWithWeeks(TEST_USER, 2)
        val pending = burnedHistoryService(GarminMode.PENDING).historyWithWeeks(TEST_USER, 2)

        assertThat(connected.weeks).isNotEmpty()
        listOf(none, pending).forEach { history ->
            assertThat(history.weeks).isEmpty()
            assertThat(history.days).allMatch { it.burnedKcal == null && it.burnedRestingKcal == null && it.burnedActiveKcal == null && it.balanceKcal == null }
            // Everything else of the row is what a connected user gets.
            assertThat(history.days.map { it.copy(burnedKcal = null, burnedRestingKcal = null, burnedActiveKcal = null, balanceKcal = null) })
                .isEqualTo(connected.days.map { it.copy(burnedKcal = null, burnedRestingKcal = null, burnedActiveKcal = null, balanceKcal = null) })
        }
        assertThat(burnedHistoryService(GarminMode.CONNECTED).historyWithWeeks(TEST_USER, 2)).isEqualTo(connected)
        assertThat(burnedHistoryService(null).historyWithWeeks(TEST_USER, 2)).isEqualTo(connected)
    }

    @Test
    fun `the target and the learning stay the same`() {
        burnedAndEatenDays()
        val connected = checkNotNull(service.targetOf(TEST_USER, monday))
        val none = checkNotNull(burnedHistoryService(GarminMode.NONE).targetOf(TEST_USER, monday))

        // The mode decides what is shown of the burned calories, not the target or the learning that steer the day.
        assertThat(none.target).isEqualTo(connected.target)
        assertThat(service.learning(TEST_USER)).isEqualTo(burnedHistoryService(GarminMode.NONE).learning(TEST_USER))
        assertThat(service.historyWithWeeks(TEST_USER, 2).days.map { listOf(it.expenditureKcal, it.targetKcal, it.complete, it.source) })
            .isEqualTo(burnedHistoryService(GarminMode.NONE).historyWithWeeks(TEST_USER, 2).days.map { listOf(it.expenditureKcal, it.targetKcal, it.complete, it.source) })
    }

    @Test
    fun `the coach numbers hold totals and averages and no food name`() {
        garminDays(7)
        quickEntry(monday, 700.0, name = "Geheime lunch", protein = 30.0)
        quickEntry(monday.minusDays(1), 2600.0, name = "Geheim diner")
        quickEntry(monday.minusDays(2), 2400.0, name = "Geheim ontbijt")
        quickEntry(monday.minusDays(3), 500.0, name = "Geheime snack")
        queries.stored[TEST_USER to monday.minusDays(1)] = StoredTarget(monday.minusDays(1), 2600.0, null, 2600.0, 2000, 144, 550.0, 0, false, ExpenditureSource.GARMIN)
        queries.stored[TEST_USER to monday.minusDays(2)] = StoredTarget(monday.minusDays(2), 2600.0, null, 2600.0, 2100, 144, 550.0, 0, false, ExpenditureSource.GARMIN)

        val facts = service.nutrition(TEST_USER)

        assertThat(facts.todayIntakeKcal).isEqualTo(700.0)
        assertThat(facts.todayProteinG).isEqualTo(30.0)
        assertThat(facts.completeDays7).isEqualTo(2) // 2600 and 2400 pass half of 2600; 500 does not
        assertThat(facts.avg7IntakeKcal).isEqualTo(2500.0)
        assertThat(facts.avg7TargetKcal).isEqualTo(2050.0)
        assertThat(facts.source).isEqualTo(ExpenditureSource.GARMIN)
        assertThat(facts.toString()).doesNotContain("Geheim")
        assertThat(facts.carbGuide).isFalse()
        assertThat(facts.carbTargetG).isNull()
    }

    // ------------------------------------------------------------------------------------------------- ADR 0033 section 5.4: the calorie start

    private val bodyRows = FakeBodyProfiles()
    private val modes = FakeGarminModes(GarminMode.PENDING)
    private val bodyService = TargetService(
        queries, weightRows, WeightService(weightRows, clock, ZoneOffset.UTC), TargetProfiles(profiles, sessions), activities, clock, ZoneOffset.UTC,
        bodyProfiles = bodyRows, modes = modes,
    )

    /** 175 cm, 40 years in 2026, UNSAID, SITTING: with 75 kg RMR = 750 + 1093.75 - 200 - 78 = 1565.75 and E_b = 1.3 * RMR = 2035.475. */
    private fun body() {
        bodyRows.rows[TEST_USER] = BodyProfile(175, 1986, BodySex.UNSAID, BodyActivity.SITTING, clock.now)
    }

    private fun weighInDaysAgo(daysAgo: Long, kg: Double = 75.0) {
        weightRows.rows += WeightReading(instantAt(monday.minusDays(daysAgo), "07:00"), monday.minusDays(daysAgo), kg)
    }

    private fun bodyTarget() = checkNotNull(bodyService.targetOf(TEST_USER, monday))

    @Test
    fun `without body data and without a Garmin the target needs BODY, and nothing is guessed`() {
        val day = bodyTarget()

        assertThat(day.target.kcal).isNull()
        assertThat(day.target.source).isEqualTo(ExpenditureSource.NONE)
        assertThat(day.needs).isEqualTo(TargetNeeds.BODY)
    }

    @Test
    fun `a connected user without body data and without E_g is not asked for body data`() {
        modes.default = GarminMode.CONNECTED

        assertThat(bodyTarget().needs).isNull()
    }

    @Test
    fun `body data without a weigh-in of the last 30 days needs WEIGHT, with one it is a BODY target`() {
        body()
        assertThat(bodyTarget().needs).isEqualTo(TargetNeeds.WEIGHT)

        weighInDaysAgo(31)
        assertThat(bodyTarget().needs).isEqualTo(TargetNeeds.WEIGHT)
        assertThat(bodyTarget().target.kcal).isNull()

        weighInDaysAgo(30)
        val day = bodyTarget()
        assertThat(day.needs).isNull()
        assertThat(day.target.source).isEqualTo(ExpenditureSource.BODY)
        assertThat(day.target.expenditureKcal).isCloseTo(2035.475, org.assertj.core.data.Offset.offset(1e-9))
        assertThat(day.target.kcal).isEqualTo(2040)
        assertThat(queries.stored.getValue(TEST_USER to monday).source).isEqualTo(ExpenditureSource.BODY)
    }

    @Test
    fun `with body data the floor is the resting expenditure, and the coach sees the source BODY`() {
        body()
        weighInDaysAgo(0)
        profiles.rows[TEST_USER] = CoachProfile(weightDirection = WeightDirection.LOSE, weightPaceKgPerWeek = 0.75)

        val day = bodyTarget()

        // 2035.475 - 825 (0.75 kg a week, also 1 % of 75 kg) = 1210.475 -> 1210, under the RMR floor of ceil(1565.75) = 1566
        assertThat(day.target.kcal).isEqualTo(1566)
        assertThat(day.target.floorApplied).isTrue()
        assertThat(bodyService.nutrition(TEST_USER).source).isEqualTo(ExpenditureSource.BODY)
        assertThat(bodyService.nutrition(TEST_USER).targetKcal).isEqualTo(1566)
    }

    @Test
    fun `a Garmin with 4 of 7 days takes over from body data`() {
        body()
        weighInDaysAgo(0)
        garminDays(4, total = 2600.0, bmr = 1500.0)

        val day = bodyTarget()

        assertThat(day.target.source).isEqualTo(ExpenditureSource.GARMIN)
        assertThat(day.target.kcal).isEqualTo(2600)
        assertThat(day.needs).isNull()
    }

    @Test
    fun `an earlier day never says what it needs`() {
        assertThat(bodyService.targetOf(TEST_USER, monday)?.needs).isEqualTo(TargetNeeds.BODY)
        clock.now = clock.now.plus(java.time.Duration.ofDays(1))

        assertThat(bodyService.targetOf(TEST_USER, monday)?.needs).isNull()
    }

    // ------------------------------------------------------------------------------------------------- ADR 0022 F22

    private fun target() = checkNotNull(service.targetOf(TEST_USER, monday)).target

    /** ADR 0033 section 3.3: the same world as the test above, read through the functions of the user (an explicit stored row with [active]). */
    private fun targetWith(active: ActiveFunctions): Target {
        val repo = FakeFunctionsRepository()
        repo.rows[TEST_USER] = StoredFunctions(active, false, false, false, DefaultsFrom.PLAIN, clock.now, clock.now)
        val defaults = FunctionDefaults(FakeGarminModes(GarminMode.CONNECTED), FakeFunctionEvidence(), clock, ZoneOffset.UTC)
        val svc = TargetService(
            queries, weightRows, WeightService(weightRows, clock, ZoneOffset.UTC), TargetProfiles(profiles, sessions), activities, clock, ZoneOffset.UTC,
            ActiveFunctionsReader(repo, defaults),
        )
        return checkNotNull(svc.targetOf(TEST_USER, monday)).target
    }

    @Test
    fun `with Weekplan off a long run done today still makes a LONG day with the same adjustment as with no plan and Weekplan on`() {
        // ADR 0033 E21: with Weekplan off only the plan items drop out; the Garmin activities done today still classify the day.
        garminDays(7)
        profiles.rows[TEST_USER] = CoachProfile(weightPaceKgPerWeek = 0.0, carbGuide = true)
        weighIn(80.0)
        done(41, 0, 100)
        val allOn = ActiveFunctions.ALL_ON

        val on = targetWith(allOn)
        val off = targetWith(allOn.copy(week = false))

        assertThat(on.dayClass).isEqualTo(DayClass.LONG)
        assertThat(on.trainingAdjustKcal).isGreaterThan(0)
        assertThat(off.dayClass).isEqualTo(DayClass.LONG)
        assertThat(off.trainingAdjustKcal).isEqualTo(on.trainingAdjustKcal)
        assertThat(off.trainingMinutes).isEqualTo(100)
        assertThat(off.kcal).isEqualTo(on.kcal)
        assertThat(off.carbs).isEqualTo(on.carbs)
    }

    @Test
    fun `with Weekplan off the long-day spread of the days before is unchanged`() {
        // E21: priorLong reads done activities only, so it is computed as with Weekplan on.
        garminDays(7)
        profiles.rows[TEST_USER] = CoachProfile(weightPaceKgPerWeek = 0.0, carbGuide = true)
        weighIn(80.0)
        done(42, 1, 150)
        val allOn = ActiveFunctions.ALL_ON

        val on = targetWith(allOn)
        val off = targetWith(allOn.copy(week = false))

        assertThat(on.longSpreadKcal).isGreaterThan(0)
        assertThat(off.longSpreadKcal).isEqualTo(on.longSpreadKcal)
        assertThat(off.kcal).isEqualTo(on.kcal)
    }

    @Test
    fun `with Weekplan off today's plan gives no training adjustment, with it on the same world does`() {
        garminDays(7)
        profiles.rows[TEST_USER] = CoachProfile(weightPaceKgPerWeek = 0.0, fixedSessions = listOf(fixed(DayOfWeek.MONDAY, 45, PlannedKind.STRENGTH, Intensity.HARD)))
        val allOn = dev.opencoach.core.onboarding.ActiveFunctions.ALL_ON

        assertThat(targetWith(allOn).trainingAdjustKcal).isEqualTo(300)
        val off = targetWith(allOn.copy(week = false))

        assertThat(off.trainingAdjustKcal).isEqualTo(0)
        assertThat(off.trainingMinutes).isEqualTo(0)
        assertThat(off.longSpreadKcal).isEqualTo(0)
        assertThat(off.kcal).isEqualTo(targetWith(allOn).kcal?.minus(300))
        // Gewicht and Eten off leave the target alone: it keeps using the weigh-ins and shows nothing of the plan.
        assertThat(targetWith(allOn.copy(food = false, weight = false)).trainingAdjustKcal).isEqualTo(300)
    }

    @Test
    fun `a fixed session counts in the training add when there is no accepted plan`() {
        garminDays(7)
        profiles.rows[TEST_USER] = CoachProfile(weightPaceKgPerWeek = 0.0, fixedSessions = listOf(fixed(DayOfWeek.MONDAY, 45, PlannedKind.STRENGTH, Intensity.HARD)))

        val target = target()

        assertThat(target.trainingAdjustKcal).isEqualTo(300)
        assertThat(target.kcal).isEqualTo(2900)
    }

    @Test
    fun `a fixed session skipped for the day adds nothing`() {
        garminDays(7)
        profiles.rows[TEST_USER] = CoachProfile(weightPaceKgPerWeek = 0.0, fixedSessions = listOf(fixed(DayOfWeek.MONDAY, 45, PlannedKind.STRENGTH, Intensity.HARD)))
        // The skip is a stored override; the session list the target reads is the one Vandaag shows, so the same fake is used.
        val overrides = FakePlanOverrides().also { it.markFixed(TEST_USER, monday, LocalTime.parse("18:00"), dev.opencoach.core.plan.WorkoutStatus.SKIPPED, clock.now, monday) }
        val skippingService = TargetService(
            queries, weightRows, WeightService(weightRows, clock, ZoneOffset.UTC), TargetProfiles(profiles, WeekSessions(plans, overrides, activities, ZoneOffset.UTC) { monday }), activities, clock, ZoneOffset.UTC,
        )

        assertThat(checkNotNull(skippingService.targetOf(TEST_USER, monday)).target.trainingAdjustKcal).isEqualTo(0)
    }

    @Test
    fun `a Garmin activity done today that no session holds counts as a session of its own`() {
        garminDays(7)
        profiles.rows[TEST_USER] = CoachProfile(weightPaceKgPerWeek = 0.0)
        done(1, 0, 40)

        val target = target()

        assertThat(target.trainingMinutes).isEqualTo(40)
        assertThat(target.dayClass).isEqualTo(DayClass.MODERATE)
        assertThat(target.trainingAdjustKcal).isEqualTo(200)
    }

    @Test
    fun `a fixed session marked done by hand and its own activity count once, guide off or on`() {
        garminDays(7)
        weighIn(70.0)
        val overrides = FakePlanOverrides().also { it.markFixed(TEST_USER, monday, LocalTime.parse("18:00"), dev.opencoach.core.plan.WorkoutStatus.DONE, clock.now, monday) }
        val svc = TargetService(
            queries, weightRows, WeightService(weightRows, clock, ZoneOffset.UTC), TargetProfiles(profiles, WeekSessions(plans, overrides, activities, ZoneOffset.UTC) { monday }), activities, clock, ZoneOffset.UTC,
        )
        done(1, 0, 100) // its own run, 100 minutes
        profiles.rows[TEST_USER] = CoachProfile(weightPaceKgPerWeek = 0.0, fixedSessions = listOf(fixed(DayOfWeek.MONDAY, 45)))

        val off = checkNotNull(svc.targetOf(TEST_USER, monday)).target

        assertThat(off.trainingMinutes).isEqualTo(100)
        assertThat(off.trainingAdjustKcal).isEqualTo(200) // one NORMAL session, not the strongest of two
        assertThat(off.kcal).isEqualTo(2800)

        profiles.rows[TEST_USER] = CoachProfile(weightPaceKgPerWeek = 0.0, carbGuide = true, fixedSessions = listOf(fixed(DayOfWeek.MONDAY, 45)))
        val on = checkNotNull(svc.targetOf(TEST_USER, monday)).target

        assertThat(on.trainingMinutes).isEqualTo(100)
        assertThat(on.dayClass).isEqualTo(DayClass.LONG)
    }

    @Test
    fun `a not yet tracked fixed session and an unrelated activity of another kind both count`() {
        garminDays(7)
        profiles.rows[TEST_USER] = CoachProfile(weightPaceKgPerWeek = 0.0, fixedSessions = listOf(fixed(DayOfWeek.MONDAY, 45, PlannedKind.STRENGTH, Intensity.EASY)))
        done(1, 0, 40) // a run

        val target = target()

        assertThat(target.trainingMinutes).isEqualTo(85)
        assertThat(target.trainingAdjustKcal).isEqualTo(200) // the strongest: the NORMAL run
    }

    @Test
    fun `with the guide on a long fixed run adds its kcal and gives the carb number of a long day`() {
        garminDays(7)
        weighIn(70.0)
        profiles.rows[TEST_USER] = CoachProfile(weightPaceKgPerWeek = 0.0, carbGuide = true, fixedSessions = listOf(fixed(DayOfWeek.MONDAY, 120)))

        val target = target()

        // t 200 + tLong 5 x (120 - 60) = 300 on E 2600; carbs 7 g/kg x 70 kg = 490 g, room (3100 - 4 x 126 - 9 x 69) / 4 = 493.75
        assertThat(target.kcal).isEqualTo(3100)
        assertThat(target.trainingAdjustKcal).isEqualTo(500)
        assertThat(target.trainingMinutes).isEqualTo(120)
        assertThat(target.carbGuide).isEqualTo(CarbGuideState.ON)
        assertThat(target.carbs).isEqualTo(CarbTarget(490, 7, 490, false, DayClass.LONG, RefWeight.WEIGHT))
        assertThat(target.carbsNone).isNull()
    }

    @Test
    fun `the long sessions of the last 7 days are spread over the week, taken off today's cut`() {
        garminDays(7)
        weighIn(70.0)
        profiles.rows[TEST_USER] = CoachProfile(weightPaceKgPerWeek = 0.0, carbGuide = true)
        done(1, 2, 150) // tLong 5 x 90 = 450; spread 450 / 7 = 64.3

        val target = target()

        assertThat(target.longSpreadKcal).isEqualTo(64)
        assertThat(target.kcal).isEqualTo(2540) // 2600 - 64.3 = 2535.7
    }

    @Test
    fun `with the guide off a long day changes nothing about the kcal and offers the guide when the week holds a run`() {
        garminDays(7)
        weighIn(70.0)
        profiles.rows[TEST_USER] = CoachProfile(weightPaceKgPerWeek = 0.0, fixedSessions = listOf(fixed(DayOfWeek.MONDAY, 120)))
        done(1, 2, 150)

        val target = target()

        assertThat(target.kcal).isEqualTo(2800) // E 2600 + t 200: the old formula
        assertThat(target.trainingAdjustKcal).isEqualTo(200)
        assertThat(target.longSpreadKcal).isZero()
        assertThat(target.carbs).isNull()
        assertThat(target.carbsNone).isNull()
        assertThat(target.carbGuide).isEqualTo(CarbGuideState.OFFER)
    }

    @Test
    fun `with the guide off and no run, ride or swim in the week the guide is not offered`() {
        garminDays(7)
        profiles.rows[TEST_USER] = CoachProfile(weightPaceKgPerWeek = 0.0, fixedSessions = listOf(fixed(DayOfWeek.MONDAY, 45, PlannedKind.WALK, Intensity.EASY)))

        assertThat(target().carbGuide).isEqualTo(CarbGuideState.OFF)
    }

    @Test
    fun `the guide on without any weight says so instead of a number`() {
        garminDays(7)
        profiles.rows[TEST_USER] = CoachProfile(carbGuide = true)

        val target = target()

        assertThat(target.carbs).isNull()
        assertThat(target.carbsNone).isEqualTo(CarbNone.NO_WEIGHT)
    }

    @Test
    fun `the guide on with too little room under the kcal target says so instead of a number`() {
        garminDays(7, total = 1800.0, bmr = 1700.0)
        weighIn(120.0)
        profiles.rows[TEST_USER] = CoachProfile(carbGuide = true, weightDirection = WeightDirection.LOSE, weightPaceKgPerWeek = 0.5)

        val target = target()

        assertThat(target.kcal).isEqualTo(1700) // the resting floor
        assertThat(target.carbs).isNull()
        assertThat(target.carbsNone).isEqualTo(CarbNone.NO_ROOM)
    }

    @Test
    fun `today's stored row carries the day class and the carb number`() {
        garminDays(7)
        weighIn(70.0)
        profiles.rows[TEST_USER] = CoachProfile(weightPaceKgPerWeek = 0.0, carbGuide = true, fixedSessions = listOf(fixed(DayOfWeek.MONDAY, 120)))

        target()

        val row = queries.stored.getValue(TEST_USER to monday)
        assertThat(row.carbTargetG).isEqualTo(490)
        assertThat(row.carbGPerKg).isEqualTo(7)
        assertThat(row.carbDayClass).isEqualTo(DayClass.LONG)
        assertThat(row.trainingMinutes).isEqualTo(120)
        assertThat(row.longSpreadKcal).isZero()
    }

    @Test
    fun `an earlier day shows its stored carb number only while the guide is on`() {
        val yesterday = monday.minusDays(1)
        queries.stored[TEST_USER to yesterday] = StoredTarget(
            yesterday, 2600.0, null, 2600.0, 3100, 126, 0.0, 500, false, ExpenditureSource.GARMIN,
            carbTargetG = 490, carbGPerKg = 7, carbGuideG = 490, carbCapped = false, carbRefKg = RefWeight.WEIGHT, carbDayClass = DayClass.LONG, trainingMinutes = 120, longSpreadKcal = 0,
        )

        profiles.rows[TEST_USER] = CoachProfile(carbGuide = true)
        val on = checkNotNull(service.targetOf(TEST_USER, yesterday)).target
        profiles.rows[TEST_USER] = CoachProfile(carbGuide = false)
        val off = checkNotNull(service.targetOf(TEST_USER, yesterday)).target

        assertThat(on.carbs).isEqualTo(CarbTarget(490, 7, 490, false, DayClass.LONG, RefWeight.WEIGHT))
        assertThat(on.carbGuide).isEqualTo(CarbGuideState.ON)
        assertThat(off.carbs).isNull()
        assertThat(off.carbGuide).isEqualTo(CarbGuideState.OFF)
    }

    @Test
    fun `the history names the stored carb target of each day`() {
        garminDays(7)
        queries.stored[TEST_USER to monday.minusDays(1)] = StoredTarget(
            monday.minusDays(1), 2600.0, null, 2600.0, 3100, 126, 0.0, 500, false, ExpenditureSource.GARMIN, carbTargetG = 490,
        )

        assertThat(service.historyWithWeeks(TEST_USER, 1).days.associateBy { it.date }.getValue(monday.minusDays(1)).carbTargetG).isNull() // guide off

        profiles.rows[TEST_USER] = CoachProfile(carbGuide = true)
        val days = service.historyWithWeeks(TEST_USER, 1).days.associateBy { it.date }

        assertThat(days.getValue(monday.minusDays(1)).carbTargetG).isEqualTo(490)
        assertThat(days.getValue(monday.minusDays(2)).carbTargetG).isNull()
    }

    @Test
    fun `the coach numbers hold the carb fields only while the guide is on`() {
        garminDays(7)
        weighIn(70.0)
        profiles.rows[TEST_USER] = CoachProfile(weightPaceKgPerWeek = 0.0, fixedSessions = listOf(fixed(DayOfWeek.MONDAY, 120)))
        val off = service.nutrition(TEST_USER)
        profiles.rows[TEST_USER] = CoachProfile(weightPaceKgPerWeek = 0.0, carbGuide = true, fixedSessions = listOf(fixed(DayOfWeek.MONDAY, 120)))
        val on = service.nutrition(TEST_USER)

        assertThat(off.carbGuide).isFalse()
        assertThat(off.carbTargetG).isNull()
        assertThat(off.dayClass).isNull()
        assertThat(off.trainingMinutesToday).isEqualTo(120)
        assertThat(on.carbGuide).isTrue()
        assertThat(on.carbTargetG).isEqualTo(490)
        assertThat(on.carbGPerKg).isEqualTo(7)
        assertThat(on.carbCapped).isFalse()
        assertThat(on.dayClass).isEqualTo(DayClass.LONG)
    }

    @Test
    fun `a person who has not chosen a direction gets no deficit and the stored row says so (ADR 0022 F23)`() {
        garminDays(7)
        weighIn(90.0)

        val target = target()

        assertThat(target.kcal).isEqualTo(2600)
        assertThat(target.direction).isNull()
        assertThat(target.deficitKcal).isZero()
        assertThat(queries.stored.getValue(TEST_USER to monday)).matches { it.direction == null && it.paceKgPerWeek == 0.0 && it.surplusKcal == 0 }
    }

    @Test
    fun `a GAIN day stores its direction, pace, surplus and the cap that bound it, and an earlier day keeps them when the profile changes later`() {
        garminDays(7)
        weighIn(80.0)
        profiles.rows[TEST_USER] = CoachProfile(weightDirection = WeightDirection.GAIN, weightPaceKgPerWeek = 0.5)

        val today = target()

        assertThat(today).matches { it.kcal == 3040 && it.surplusKcal == 440.0 && it.deficitKcal == 0.0 && it.paceCap == PaceCap.WEIGHT && it.direction == WeightDirection.GAIN }
        val row = queries.stored.getValue(TEST_USER to monday)
        assertThat(row).matches { it.direction == WeightDirection.GAIN && it.paceKgPerWeek == 0.5 && it.surplusKcal == 440 && it.paceCap == PaceCap.WEIGHT }

        clock.now = clockAt(monday.plusDays(1), "09:00").now
        profiles.rows[TEST_USER] = CoachProfile(weightDirection = WeightDirection.HOLD)
        val past = checkNotNull(service.targetOf(TEST_USER, monday)).target

        assertThat(past).matches { it.direction == WeightDirection.GAIN && it.paceKgPerWeek == 0.5 && it.surplusKcal == 440.0 && it.paceCap == PaceCap.WEIGHT }
    }

    @Test
    fun `the coach numbers name the direction, the pace and the surplus`() {
        garminDays(7)
        weighIn(80.0)
        profiles.rows[TEST_USER] = CoachProfile(weightDirection = WeightDirection.GAIN, weightPaceKgPerWeek = 0.25)

        val facts = service.nutrition(TEST_USER)

        assertThat(facts).matches { it.weightDirection == WeightDirection.GAIN && it.paceKgPerWeek == 0.25 && it.surplusKcal == 275 }
        assertThat(NutritionFacts.NONE.weightDirection).isNull()
    }

    @Test
    fun `the week line shows after an over-target day with at least 4 complete days and never otherwise`() {
        garminDays(7)
        weighIn(90.0)
        profiles.rows[TEST_USER] = CoachProfile(weightDirection = WeightDirection.HOLD)
        // six earlier days, each 100 kcal under a 2600 target (stored, as the app stored them when opened), logged completely
        (1..6).forEach { back ->
            val day = monday.minusDays(back.toLong())
            queries.stored[TEST_USER to day] = StoredTarget(day, 2600.0, null, 2600.0, 2600, 162, 0.0, 0, false, ExpenditureSource.GARMIN)
            quickEntry(day, 2500.0)
        }
        service.targetOf(TEST_USER, monday)

        assertThat(service.weekBalance(TEST_USER, monday)).describedAs("today is not over").isNull()

        quickEntry(monday, 2900.0) // 300 over today
        service.targetOf(TEST_USER, monday)
        assertThat(service.weekBalance(TEST_USER, monday)).isEqualTo(WeekBalance(-300, 7, monday)) // -600 + 300
        assertThat(service.weekBalance(TEST_USER, monday.plusDays(1))).isNull()

        (3..6).forEach { back -> queries.incomplete += TEST_USER to monday.minusDays(back.toLong()) }
        assertThat(service.weekBalance(TEST_USER, monday)).describedAs("3 complete days: today, 1 and 2").isNull()
    }

    @Test
    fun `the morning after an over day the week line comes with yesterday as its last day`() {
        garminDays(7)
        weighIn(90.0)
        profiles.rows[TEST_USER] = CoachProfile(weightDirection = WeightDirection.HOLD)
        (1..6).forEach { back ->
            val day = monday.minusDays(back.toLong())
            queries.stored[TEST_USER to day] = StoredTarget(day, 2600.0, null, 2600.0, 2600, 162, 0.0, 0, false, ExpenditureSource.GARMIN)
            quickEntry(day, if (back == 1) 2800.0 else 2600.0)
        }
        service.targetOf(TEST_USER, monday)

        assertThat(service.weekBalance(TEST_USER, monday)).isEqualTo(WeekBalance(200, 6, monday.minusDays(1)))
    }

    // ------------------------------------------------------------------------------------------------- ADR 0022 F38

    /** Usual burn 2600 (40 Garmin days of 2600), every day of the ISO week Mon 23 to Sun 29 Nov eaten 2600, except [hardBack] days back: burned 4085, eaten 1760. */
    private fun hardTrainingWeek(hardBack: Int = 3) {
        garminDays(40)
        (1..7).forEach { quickEntry(monday.minusDays(it.toLong()), if (it == hardBack) 1760.0 else 2600.0) }
        queries.burned[TEST_USER to monday.minusDays(hardBack.toLong())] = DayBurn(4085.0, 1700.0)
        queries.burned[TEST_USER to monday] = DayBurn(null, null, heartRateMeasured = true) // yesterday is settled
    }

    @Test
    fun `a day of 4085 burned and 1760 eaten is complete, gets its difference and counts in the week's mean`() {
        hardTrainingWeek()
        val history = service.historyWithWeeks(TEST_USER, 2)
        val hard = history.days.single { it.date == monday.minusDays(3) }

        assertThat(hard.complete).isTrue()
        assertThat(hard.logStatus).isEqualTo(LogStatus.ENOUGH)
        assertThat(hard.burnedKcal).isEqualTo(4085)
        assertThat(hard.balanceKcal).isEqualTo(1760 - 4085)
        // six days of 0 and one of -2325: seven counted days, -332.1 rounded to ten
        assertThat(history.weeks.single { it.from == monday.minusDays(7) }).isEqualTo(BalanceWeek(monday.minusDays(7), 7, -330))
    }

    @Test
    fun `the day itself is not in its usual burn, and the usual burn reaches back exactly 28 days`() {
        val day = monday.minusDays(35)
        fun statusOfDay() = service.historyWithWeeks(TEST_USER, 8).days.single { it.date == day }.logStatus
        listOf(1L, 2L, 3L).forEach { queries.burned[TEST_USER to day.minusDays(it)] = DayBurn(2600.0, 1700.0) }
        queries.burned[TEST_USER to day] = DayBurn(4085.0, 1700.0)
        quickEntry(day, 1760.0)

        // 3 earlier totals are too few; the day's own 4085 must not count as a 4th (usual burn 2987, half 1493, would make 1760 ENOUGH)
        assertThat(statusOfDay()).describedAs("3 earlier totals").isEqualTo(LogStatus.LOW)

        queries.burned[TEST_USER to day.minusDays(29)] = DayBurn(2600.0, 1700.0)
        assertThat(statusOfDay()).describedAs("the 4th total lies 29 days before: out of the window").isEqualTo(LogStatus.LOW)

        queries.burned.remove(TEST_USER to day.minusDays(29))
        queries.burned[TEST_USER to day.minusDays(28)] = DayBurn(2600.0, 1700.0)
        assertThat(statusOfDay()).describedAs("the 4th total lies 28 days before: in the window").isEqualTo(LogStatus.ENOUGH)
    }

    @Test
    fun `a day with a Garmin total missing keeps 1200 in the history`() {
        garminDays(40)
        queries.burned.remove(TEST_USER to monday.minusDays(2))
        quickEntry(monday.minusDays(2), 1200.0)
        quickEntry(monday.minusDays(3), 1199.0)
        queries.burned.remove(TEST_USER to monday.minusDays(3))

        val days = service.historyWithWeeks(TEST_USER, 1).days.associateBy { it.date }

        assertThat(days.getValue(monday.minusDays(2)).logStatus).isEqualTo(LogStatus.ENOUGH)
        assertThat(days.getValue(monday.minusDays(3)).logStatus).isEqualTo(LogStatus.LOW)
    }

    @Test
    fun `a day has the same answer for every range`() {
        hardTrainingWeek()
        val hard = monday.minusDays(3)

        val short = service.historyWithWeeks(TEST_USER, 1).days.single { it.date == hard }
        val long = service.historyWithWeeks(TEST_USER, 4).days.single { it.date == hard }

        assertThat(short.complete).isTrue()
        assertThat(short.logStatus).isEqualTo(long.logStatus)
        assertThat(short.complete).isEqualTo(long.complete)
        // and the learning, which reads another range, agrees
        assertThat(service.learning(TEST_USER).completeDays).isEqualTo(7)
    }

    @Test
    fun `facts ask Garmin's totals once, starting 28 days before the range, and days outside the range are not shown`() {
        hardTrainingWeek()
        queries.burnedReads.clear()

        val history = service.historyWithWeeks(TEST_USER, 1).days

        assertThat(history.map { it.date }).containsExactlyElementsOf((6 downTo 0).map { monday.minusDays(it.toLong()) })
        // today's row (28 days) and the history (7 days) are two reads of facts: each is ONE burned query, 28 days earlier than its range
        assertThat(queries.burnedReads).containsExactly(
            monday.minusDays(56) to monday,
            monday.minusDays(34) to monday,
        )
    }

    @Test
    fun `the heart-rate flag of today still tells yesterday is settled when the facts read the extra days`() {
        hardTrainingWeek()

        assertThat(service.historyWithWeeks(TEST_USER, 1).days.single { it.date == monday.minusDays(1) }.balanceKcal).isEqualTo(0)

        queries.burned[TEST_USER to monday] = DayBurn(null, null, heartRateMeasured = false)

        assertThat(service.historyWithWeeks(TEST_USER, 1).days.single { it.date == monday.minusDays(1) }.balanceKcal).isNull()
    }

    @Test
    fun `logStatus names the person's word or the guess for every day with an intake, in every mode`() {
        garminDays(40)
        quickEntry(monday.minusDays(1), 300.0)
        queries.complete += TEST_USER to monday.minusDays(1) // CONFIRMED
        quickEntry(monday.minusDays(2), 5000.0)
        queries.incomplete += TEST_USER to monday.minusDays(2) // MARKED
        quickEntry(monday.minusDays(3), 1300.0) // ENOUGH: half of 2600
        quickEntry(monday.minusDays(4), 1299.0) // LOW
        quickEntry(monday, 100.0) // today as computed: LOW

        listOf(null, GarminMode.CONNECTED, GarminMode.PENDING, GarminMode.NONE).forEach { mode ->
            val days = burnedHistoryService(mode).historyWithWeeks(TEST_USER, 1).days.associateBy { it.date }

            assertThat(days.getValue(monday.minusDays(1)).logStatus).describedAs("$mode").isEqualTo(LogStatus.CONFIRMED)
            assertThat(days.getValue(monday.minusDays(2)).logStatus).isEqualTo(LogStatus.MARKED)
            assertThat(days.getValue(monday.minusDays(3)).logStatus).isEqualTo(LogStatus.ENOUGH)
            assertThat(days.getValue(monday.minusDays(4)).logStatus).isEqualTo(LogStatus.LOW)
            assertThat(days.getValue(monday.minusDays(5)).logStatus).describedAs("no intake").isNull()
            assertThat(days.getValue(monday).logStatus).isEqualTo(LogStatus.LOW)
            assertThat(days.getValue(monday.minusDays(1)).complete).isTrue()
            assertThat(days.getValue(monday.minusDays(2)).complete).isFalse()
        }
    }

    @Test
    fun `the state of one day is the history's for every past day, and none for today and later (F40)`() {
        garminDays(40)
        quickEntry(monday.minusDays(1), 300.0)
        queries.complete += TEST_USER to monday.minusDays(1)
        quickEntry(monday.minusDays(2), 5000.0)
        queries.incomplete += TEST_USER to monday.minusDays(2)
        quickEntry(monday.minusDays(3), 1300.0)
        quickEntry(monday.minusDays(4), 1299.0)
        quickEntry(monday, 3000.0)
        quickEntry(monday.plusDays(1), 3000.0)

        val history = service.historyWithWeeks(TEST_USER, 1).days.filter { it.date < monday }

        assertThat(history.mapNotNull { it.logStatus }).containsExactlyInAnyOrder(*LogStatus.entries.toTypedArray())
        for (day in history) assertThat(service.logStatusOf(TEST_USER, day.date)).describedAs("${day.date}").isEqualTo(day.logStatus)
        assertThat(service.logStatusOf(TEST_USER, monday)).describedAs("today is not over").isNull()
        assertThat(service.logStatusOf(TEST_USER, monday.plusDays(1))).isNull()
    }

    @Test
    fun `a day nobody ate on is never complete even when the person said so`() {
        garminDays(40)
        queries.complete += TEST_USER to monday.minusDays(1)

        val day = service.historyWithWeeks(TEST_USER, 1).days.single { it.date == monday.minusDays(1) }

        assertThat(day.complete).isFalse()
        assertThat(day.logStatus).isNull()
    }

    @Test
    fun `the learning follows the person's statement`() {
        garminDays(40)
        (1..10).forEach { quickEntry(monday.minusDays(it.toLong()), 1000.0) } // under half of 2600: the guess says LOW
        assertThat(service.learning(TEST_USER).completeDays).isEqualTo(0)

        (1..5).forEach { queries.complete += TEST_USER to monday.minusDays(it.toLong()) }
        assertThat(service.learning(TEST_USER).completeDays).isEqualTo(5)

        (1..5).forEach { queries.incomplete += TEST_USER to monday.minusDays(it.toLong()) }
        queries.complete.clear()
        quickEntry(monday.minusDays(11), 2600.0)
        assertThat(service.learning(TEST_USER).completeDays).describedAs("said incomplete, and one day eaten enough").isEqualTo(1)
    }

    @Test
    fun `the week line follows the person's statement`() {
        garminDays(7)
        weighIn(90.0)
        profiles.rows[TEST_USER] = CoachProfile(weightDirection = WeightDirection.HOLD)
        (1..6).forEach { back ->
            val day = monday.minusDays(back.toLong())
            queries.stored[TEST_USER to day] = StoredTarget(day, 2600.0, null, 2600.0, 2600, 162, 0.0, 0, false, ExpenditureSource.GARMIN)
            quickEntry(day, if (back >= 3) 500.0 else 2500.0) // days 3 to 6 are logged too little to count
        }
        service.targetOf(TEST_USER, monday)
        quickEntry(monday, 2900.0)
        service.targetOf(TEST_USER, monday)

        assertThat(service.weekBalance(TEST_USER, monday)).describedAs("3 counted days").isNull()

        (3..6).forEach { queries.complete += TEST_USER to monday.minusDays(it.toLong()) }

        // 4 days at -2100, two at -100, today +300
        assertThat(service.weekBalance(TEST_USER, monday)).isEqualTo(WeekBalance(-8300, 7, monday))
    }
}
