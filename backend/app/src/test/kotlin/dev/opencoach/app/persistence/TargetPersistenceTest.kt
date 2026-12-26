package dev.opencoach.app.persistence

import dev.opencoach.app.config.UserScopeConfiguration
import dev.opencoach.app.scope.UserScope
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.core.food.DayClass
import dev.opencoach.core.food.DayStatement
import dev.opencoach.core.food.ExpenditureSource
import dev.opencoach.core.food.FoodSlot
import dev.opencoach.core.food.FoodSource
import dev.opencoach.core.food.FoodUnit
import dev.opencoach.core.food.GarminTotals
import dev.opencoach.core.food.NewFoodEntry
import dev.opencoach.core.food.RefWeight
import dev.opencoach.core.model.UserId
import dev.opencoach.core.food.PaceCap
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.food.port.DayBurn
import dev.opencoach.core.food.port.StoredTarget
import dev.opencoach.core.weight.WeightDirection
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest
import org.springframework.context.annotation.Import
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.time.LocalDate

/**
 * V23 and [JdbcTargetQueries] (ADR 0022 F3) on a real Postgres: the range reads, the idempotent daily write of
 * `food_target_day` (including the V23 columns), the per-user scoping, and the patch of the pace by the chat's whitelist.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(PostgresTestContainer::class, UserScopeConfiguration::class, JdbcTargetQueries::class, JdbcFoodRepository::class, JdbcCoachProfileRepository::class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class TargetPersistenceTest @Autowired constructor(
    private val queries: JdbcTargetQueries,
    private val food: JdbcFoodRepository,
    private val profiles: JdbcCoachProfileRepository,
    private val postgres: TestDatabase,
) {
    private val now = Instant.parse("2026-11-30T09:00:00Z")
    private val day = LocalDate.parse("2026-11-30")
    private var a = 0L
    private var b = 0L

    private fun user(name: String): Long = checkNotNull(
        postgres.owner.queryForObject(
            "INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, 'h', 'USER', now()) " +
                "ON CONFLICT (username) DO UPDATE SET username = EXCLUDED.username RETURNING id",
            Long::class.java, name,
        ),
    )

    @BeforeEach
    fun setUp() {
        clean()
        a = user("target-a")
        b = user("target-b")
    }

    @AfterEach
    fun clean() {
        listOf("food_entry", "garmin_food_day", "food_day", "food_target_day", "daily_summary", "coach_profile").forEach { postgres.owner.update("DELETE FROM $it") }
    }

    private fun stored(date: LocalDate, target: Int?, source: ExpenditureSource = ExpenditureSource.GARMIN) =
        StoredTarget(date, 2600.0, null, 2600.0, target, 144, 550.0, 200, false, source)

    @Test
    fun `a stored target round trips with every column and a second save of the day replaces it`() {
        UserScope.run(a) {
            queries.save(UserId(a), StoredTarget(day, 2600.0, 2500.5, 2510.2, 2250, 144, 550.0, 200, true, ExpenditureSource.ADAPTIVE), now)
            queries.save(UserId(a), StoredTarget(day, 2600.0, 2500.5, 2510.2, 2260, 144, 540.0, 300, false, ExpenditureSource.ADAPTIVE), now.plusSeconds(60))

            assertThat(queries.storedBetween(UserId(a), day, day)).containsExactly(
                StoredTarget(day, 2600.0, 2500.5, 2510.2, 2260, 144, 540.0, 300, false, ExpenditureSource.ADAPTIVE),
            )
        }
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM food_target_day WHERE user_id = ?", Long::class.java, a)).isEqualTo(1L)
    }

    @Test
    fun `a day without a target is stored as NONE with nulls and read back`() {
        UserScope.run(a) {
            queries.save(UserId(a), StoredTarget(day, null, null, null, null, null, 0.0, 0, false, ExpenditureSource.NONE), now)

            val row = queries.storedBetween(UserId(a), day, day).single()
            assertThat(row.targetKcal).isNull()
            assertThat(row.expenditureKcal).isNull()
            assertThat(row.source).isEqualTo(ExpenditureSource.NONE)
        }
    }

    @Test
    fun `the range reads return only the own user's rows inside the range`() {
        UserScope.run(a) {
            queries.save(UserId(a), stored(day.minusDays(1), 2000), now)
            queries.save(UserId(a), stored(day.minusDays(40), 1999), now)
            food.insert(UserId(a), NewFoodEntry(day, FoodSlot.SNACK, FoodSource.QUICK, "Reep", 1.0, FoodUnit.SERVING, 200.0, null, null, null, null, null, null), now)
            food.setIncomplete(UserId(a), day, true, now)
        }
        UserScope.run(b) {
            queries.save(UserId(b), stored(day.minusDays(1), 3000), now)
            food.insert(UserId(b), NewFoodEntry(day, FoodSlot.SNACK, FoodSource.QUICK, "Ander", 1.0, FoodUnit.SERVING, 900.0, null, null, null, null, null, null), now)
        }
        postgres.owner.update("INSERT INTO garmin_food_day (user_id, calendar_date, kcal, raw, synced_at) VALUES (?, ?, 1800, '{}', now())", a, day)
        postgres.owner.update(
            "INSERT INTO daily_summary (user_id, calendar_date, raw, synced_at, total_kcal, bmr_kcal) VALUES (?, ?, '{}', now(), 2650.5, 1710)", a, day.minusDays(1),
        )
        postgres.owner.update("INSERT INTO daily_summary (user_id, calendar_date, raw, synced_at) VALUES (?, ?, '{}', now())", a, day.minusDays(2))
        // ADR 0022 F37.2: only a row with a min_heart_rate has the watch's upload of that day; b's row of the same day never leaks in
        postgres.owner.update("INSERT INTO daily_summary (user_id, calendar_date, raw, synced_at, min_heart_rate) VALUES (?, ?, '{}', now(), 44)", a, day.minusDays(3))
        postgres.owner.update("INSERT INTO daily_summary (user_id, calendar_date, raw, synced_at, min_heart_rate) VALUES (?, ?, '{}', now(), 44)", b, day.minusDays(1))

        UserScope.run(a) {
            val from = day.minusDays(28)
            assertThat(queries.storedBetween(UserId(a), from, day).map { it.targetKcal }).containsExactly(2000)
            assertThat(queries.entriesBetween(UserId(a), from, day).map { it.kcal }).containsExactly(200.0)
            assertThat(queries.dayStatements(UserId(a), from, day)).containsExactlyEntriesOf(mapOf(day to DayStatement.INCOMPLETE))
            food.setComplete(UserId(a), day.minusDays(5), true, now)
            food.setIncomplete(UserId(a), day.minusDays(6), false, now)
            assertThat(queries.dayStatements(UserId(a), from, day)).describedAs("a row that says neither is no statement")
                .containsExactlyInAnyOrderEntriesOf(mapOf(day to DayStatement.INCOMPLETE, day.minusDays(5) to DayStatement.COMPLETE))
            assertThat(queries.dayStatements(UserId(a), day.minusDays(2), day)).containsOnlyKeys(day)
            assertThat(queries.garminTotalsBetween(UserId(a), from, day)).containsExactlyEntriesOf(mapOf(day to GarminTotals(1800.0, null, null, null)))
            assertThat(queries.burnedBetween(UserId(a), from, day)).containsExactlyInAnyOrderEntriesOf(
                mapOf(
                    day.minusDays(1) to DayBurn(2650.5, 1710.0, heartRateMeasured = false),
                    day.minusDays(2) to DayBurn(null, null, heartRateMeasured = false),
                    day.minusDays(3) to DayBurn(null, null, heartRateMeasured = true),
                ),
            )
            assertThat(queries.entriesBetween(UserId(a), day.plusDays(1), day.plusDays(5))).isEmpty()
        }
    }

    @Test
    fun `a scope cannot save a target for another user`() {
        UserScope.run(b) {
            assertThatThrownBy { queries.save(UserId(a), stored(day, 2000), now) }
                .hasStackTraceContaining("row-level security")
        }
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM food_target_day", Long::class.java)).isZero()
    }

    @Test
    fun `patching weightPaceKgPerWeek writes only the pace`() {
        UserScope.run(a) {
            profiles.save(UserId(a), CoachProfile(goalText = "10 km", weightDirection = WeightDirection.LOSE, weightPaceKgPerWeek = 0.5), now)

            profiles.patch(UserId(a), CoachProfile(goalText = "ignored", weightDirection = WeightDirection.LOSE, weightPaceKgPerWeek = 0.25), setOf("weightPaceKgPerWeek"), now)

            val profile = checkNotNull(profiles.find(UserId(a)))
            assertThat(profile.weightPaceKgPerWeek).isEqualTo(0.25)
            assertThat(profile.weightDirection).isEqualTo(WeightDirection.LOSE)
            assertThat(profile.goalText).isEqualTo("10 km")
        }
    }

    // ------------------------------------------------------------------------------------------------- V35 (ADR 0022 F23)

    @Test
    fun `V35 patching weightDirection writes the direction and its pace together, even when the pace field is not named`() {
        UserScope.run(a) {
            profiles.save(UserId(a), CoachProfile(goalText = "10 km", weightDirection = WeightDirection.LOSE, weightPaceKgPerWeek = 0.75), now)

            // GAIN does not allow 0.75: the profile after the chat card has the direction's default pace, and both are written
            profiles.patch(UserId(a), CoachProfile(goalText = "ignored", weightDirection = WeightDirection.GAIN, weightPaceKgPerWeek = 0.25), setOf("weightDirection"), now)

            assertThat(checkNotNull(profiles.find(UserId(a)))).matches { it.weightDirection == WeightDirection.GAIN && it.weightPaceKgPerWeek == 0.25 && it.goalText == "10 km" }

            // both fields in one card: one assignment of the pace, no SQL error
            profiles.patch(UserId(a), CoachProfile(weightDirection = WeightDirection.LOSE, weightPaceKgPerWeek = 0.75), setOf("weightDirection", "weightPaceKgPerWeek"), now)

            assertThat(checkNotNull(profiles.find(UserId(a)))).matches { it.weightDirection == WeightDirection.LOSE && it.weightPaceKgPerWeek == 0.75 }
        }
    }

    @Test
    fun `V35 a stored target round trips direction, pace, surplus and cap, and a row without them reads as none`() {
        val row = StoredTarget(
            day, 2600.0, null, 2600.0, 3040, 144, 0.0, 0, false, ExpenditureSource.GARMIN,
            direction = WeightDirection.GAIN, paceKgPerWeek = 0.5, surplusKcal = 440, paceCap = PaceCap.WEIGHT,
        )
        UserScope.run(a) {
            queries.save(UserId(a), row, now)
            queries.save(UserId(a), stored(day.minusDays(1), 2000), now)

            assertThat(queries.storedBetween(UserId(a), day, day).single()).isEqualTo(row)
            assertThat(queries.storedBetween(UserId(a), day.minusDays(1), day.minusDays(1)).single())
                .matches { it.direction == null && it.paceKgPerWeek == null && it.surplusKcal == null && it.paceCap == null }
        }
    }

    // ------------------------------------------------------------------------------------------------- V34 (ADR 0022 F22)

    @Test
    fun `V34 a stored target round trips the carb columns and the training of the day`() {
        val row = StoredTarget(
            day, 2600.0, null, 2600.0, 3100, 126, 0.0, 500, false, ExpenditureSource.GARMIN,
            carbTargetG = 490, carbGPerKg = 7, carbGuideG = 490, carbCapped = false, carbRefKg = RefWeight.GOAL, carbDayClass = DayClass.LONG, trainingMinutes = 120, longSpreadKcal = 43,
        )
        UserScope.run(a) {
            queries.save(UserId(a), row, now)

            assertThat(queries.storedBetween(UserId(a), day, day).single()).isEqualTo(row)

            // A second save without carbs replaces the row, the carb columns go back to NULL.
            queries.save(UserId(a), stored(day, 2900), now)
            assertThat(queries.storedBetween(UserId(a), day, day).single()).isEqualTo(stored(day, 2900))
        }
    }

    @Test
    fun `V34 the day class and the weight reference only take the known values`() {
        UserScope.run(a) { queries.save(UserId(a), stored(day, 2250), now) }

        assertThatThrownBy { postgres.owner.update("UPDATE food_target_day SET carb_day_class = 'EXTREME'") }.hasStackTraceContaining("check constraint")
        assertThatThrownBy { postgres.owner.update("UPDATE food_target_day SET carb_ref_kg = 'BMI'") }.hasStackTraceContaining("check constraint")
    }

    @Test
    fun `V34 the carb guide is off for a profile that never chose, and saving and patching it round trips`() {
        UserScope.run(a) {
            profiles.save(UserId(a), CoachProfile(goalText = "10 km"), now)
            assertThat(checkNotNull(profiles.find(UserId(a))).carbGuide).isFalse()

            profiles.patch(UserId(a), CoachProfile(goalText = "ignored", carbGuide = true), setOf("carbGuide"), now)
            val on = checkNotNull(profiles.find(UserId(a)))
            assertThat(on.carbGuide).isTrue()
            assertThat(on.goalText).describedAs("only the switch is written").isEqualTo("10 km")

            profiles.save(UserId(a), on.copy(carbGuide = false), now)
            assertThat(checkNotNull(profiles.find(UserId(a))).carbGuide).isFalse()
        }
        assertThat(postgres.owner.queryForObject("SELECT carb_guide FROM coach_profile WHERE user_id = ?", Boolean::class.java, a)).isFalse()
    }
}
