package dev.opencoach.app.persistence

import dev.opencoach.app.config.UserScopeConfiguration
import dev.opencoach.app.scope.UserScope
import dev.opencoach.app.support.FixedClockConfig
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.core.food.FoodSlot
import dev.opencoach.core.food.GarminFoodDay
import dev.opencoach.core.food.GarminFoodItem
import dev.opencoach.core.food.ValidatedGarminFood
import dev.opencoach.core.model.RawJson
import dev.opencoach.core.model.UserId
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest
import org.springframework.context.annotation.Import
import org.springframework.dao.DataAccessException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDate

/**
 * V21 (ADR 0022): `food_entry` and `garmin_food_day` under the ADR 0019 rules: row-level security on the app's DataSource,
 * the explicit `user_id` of every statement on the owner connection, the user-delete cascade, the natural key of the Garmin
 * import per user, and the table's own invariants (hidden is the user's, invalid is S1's, only an invalid entry may lack kcal).
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(PostgresTestContainer::class, UserScopeConfiguration::class, FixedClockConfig::class, JdbcWellnessRepository::class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class FoodTablesTest @Autowired constructor(
    private val jdbc: JdbcTemplate,
    private val wellness: JdbcWellnessRepository,
    private val postgres: TestDatabase,
) {
    private val day = LocalDate.parse("2026-03-10")
    private val otherDay = LocalDate.parse("2026-03-11")
    private var a = 0L
    private var b = 0L

    private fun user(name: String): Long = checkNotNull(
        postgres.owner.queryForObject(
            "INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, 'h', 'USER', now()) " +
                "ON CONFLICT (username) DO UPDATE SET username = EXCLUDED.username RETURNING id",
            Long::class.java,
            name,
        ),
    )

    private fun item(logId: String, kcal: Double? = 200.0, slot: FoodSlot = FoodSlot.LUNCH) =
        GarminFoodItem(logId, slot, "Item $logId", 1.0, kcal, null, null, null, RawJson("""{"logId":"$logId"}"""))

    private fun valid(logId: String, kcal: Double = 200.0) = ValidatedGarminFood(item(logId, kcal), invalid = false)

    private fun dayTotals(date: LocalDate, kcal: Double) = GarminFoodDay(date, kcal, null, null, null, RawJson("{}"))

    @BeforeEach
    fun seed() {
        clean()
        a = user("food-a")
        b = user("food-b")
        for ((user, kcal) in listOf(a to 1800, b to 2900)) {
            postgres.owner.update(
                "INSERT INTO food_entry (user_id, calendar_date, slot, source, external_id, name, kcal, created_at, updated_at) " +
                    "VALUES (?, ?, 'LUNCH', 'GARMIN', 'shared-log', 'garmin food', ?, now(), now())",
                user, day, kcal,
            )
            postgres.owner.update(
                "INSERT INTO food_entry (user_id, calendar_date, slot, source, name, kcal, created_at, updated_at) VALUES (?, ?, 'SNACK', 'QUICK', 'quick', ?, now(), now())",
                user, day, kcal / 4,
            )
            postgres.owner.update("INSERT INTO garmin_food_day (user_id, calendar_date, kcal, raw, synced_at) VALUES (?, ?, ?, '{}', now())", user, day, kcal)
        }
    }

    /** DELETE, not TRUNCATE: see [UserScopeTest]. */
    @AfterEach
    fun clean() {
        postgres.owner.update("DELETE FROM food_entry")
        postgres.owner.update("DELETE FROM garmin_food_day")
    }

    private fun ownerEntries() = postgres.owner.queryForList(
        "SELECT user_id || ':' || coalesce(external_id, source) || ':' || calendar_date || ':' || kcal::float8 FROM food_entry",
        String::class.java,
    ).filterNotNull()

    private fun ownerTotals() =
        postgres.owner.queryForList("SELECT user_id || ':' || kcal::float8 FROM garmin_food_day", String::class.java).filterNotNull()

    private fun appView() = jdbc.queryForList("SELECT kcal FROM food_entry ORDER BY 1", Double::class.java).filterNotNull()

    @Test
    fun `without a scope no food row is visible and no write gets through, with a scope only the own rows are`() {
        assertThat(appView()).isEmpty()
        assertThat(jdbc.queryForList("SELECT kcal FROM garmin_food_day", Double::class.java)).isEmpty()
        assertThatThrownBy { wellness.replaceFoodLog(UserId(a), day, null, listOf(valid("late"))) }.isInstanceOf(DataAccessException::class.java)
        assertThat(jdbc.update("DELETE FROM food_entry")).isZero()
        assertThat(jdbc.update("DELETE FROM garmin_food_day")).isZero()

        assertThat(UserScope.run(a) { appView() }).containsExactly(450.0, 1800.0)
        assertThat(UserScope.run(b) { appView() }).containsExactly(725.0, 2900.0)
        assertThat(UserScope.run(b) { jdbc.queryForList("SELECT kcal FROM garmin_food_day", Double::class.java) }).containsExactly(2900.0)
    }

    @Test
    fun `latestGarminFoodDate reads both tables, only the asking user's`() {
        val c = user("food-c") // no rows at all
        // A: the later date is in the day totals; its newer QUICK entry is not Garmin food. B: the later date is a GARMIN entry.
        postgres.owner.update("INSERT INTO garmin_food_day (user_id, calendar_date, kcal, raw, synced_at) VALUES (?, ?, 1, '{}', now())", a, LocalDate.parse("2026-03-20"))
        postgres.owner.update(
            "INSERT INTO food_entry (user_id, calendar_date, slot, source, name, kcal, created_at, updated_at) VALUES (?, ?, 'SNACK', 'QUICK', 'q', 1, now(), now())",
            a, LocalDate.parse("2026-04-01"),
        )
        postgres.owner.update(
            "INSERT INTO food_entry (user_id, calendar_date, slot, source, external_id, name, kcal, created_at, updated_at) " +
                "VALUES (?, ?, 'LUNCH', 'GARMIN', 'later-log', 'g', 1, now(), now())",
            b, LocalDate.parse("2026-03-25"),
        )

        assertThat(UserScope.run(a) { wellness.latestGarminFoodDate(UserId(a)) }).isEqualTo(LocalDate.parse("2026-03-20"))
        assertThat(UserScope.run(b) { wellness.latestGarminFoodDate(UserId(b)) }).isEqualTo(LocalDate.parse("2026-03-25"))
        assertThat(UserScope.run(c) { wellness.latestGarminFoodDate(UserId(c)) }).isNull()
        // Another user's scope never reveals a date, whatever id is asked for (row-level security).
        assertThat(UserScope.run(c) { wellness.latestGarminFoodDate(UserId(a)) }).isNull()
    }

    @Test
    fun `a scope cannot write a food row for another user, on both tables`() {
        UserScope.run(b) {
            assertThatThrownBy {
                jdbc.update("INSERT INTO food_entry (user_id, calendar_date, slot, source, name, kcal, created_at, updated_at) VALUES (?, ?, 'LUNCH', 'QUICK', 'x', 1, now(), now())", a, day)
            }.isInstanceOf(DataAccessException::class.java).hasStackTraceContaining("row-level security")
            assertThatThrownBy {
                jdbc.update("UPDATE garmin_food_day SET user_id = ?", a)
            }.isInstanceOf(DataAccessException::class.java).hasStackTraceContaining("row-level security")
        }

        assertThat(ownerEntries()).hasSize(4)
        assertThat(ownerTotals()).containsExactlyInAnyOrder("$a:1800", "$b:2900")
    }

    @Test
    fun `the same Garmin logId of two users is two rows, a replace as one user never touches the other's`() {
        UserScope.run(b) { wellness.replaceFoodLog(UserId(b), day, dayTotals(day, 100.0), listOf(valid("shared-log", 100.0))) }

        assertThat(ownerEntries()).containsExactlyInAnyOrder("$a:QUICK:2026-03-10:450", "$a:shared-log:2026-03-10:1800", "$b:QUICK:2026-03-10:725", "$b:shared-log:2026-03-10:100")
        assertThat(ownerTotals()).containsExactlyInAnyOrder("$a:1800", "$b:100")
    }

    @Test
    fun `replacing a Garmin day deletes only that user's GARMIN rows of that day, not their own entries, other days or another user`() {
        postgres.owner.update(
            "INSERT INTO food_entry (user_id, calendar_date, slot, source, external_id, name, kcal, created_at, updated_at) VALUES (?, ?, 'LUNCH', 'GARMIN', 'other-day', 'x', 50, now(), now())",
            a, otherDay,
        )

        UserScope.run(a) { wellness.replaceFoodLog(UserId(a), day, null, emptyList()) }

        assertThat(ownerEntries()).containsExactlyInAnyOrder("$a:QUICK:2026-03-10:450", "$a:other-day:2026-03-11:50", "$b:QUICK:2026-03-10:725", "$b:shared-log:2026-03-10:2900")
        assertThat(ownerTotals()).describedAs("no totals from Garmin deletes the day's row").containsExactly("$b:2900")
    }

    @Test
    fun `an item that moved to another day moves its row and is not deleted by either day`() {
        UserScope.run(a) { wellness.replaceFoodLog(UserId(a), otherDay, dayTotals(otherDay, 1800.0), listOf(valid("shared-log", 1800.0))) }
        UserScope.run(a) { wellness.replaceFoodLog(UserId(a), day, null, emptyList()) }

        assertThat(ownerEntries().filter { it.startsWith("$a:") }).containsExactlyInAnyOrder("$a:QUICK:2026-03-10:450", "$a:shared-log:2026-03-11:1800")
    }

    @Test
    fun `an invalid item is stored invalid and not hidden, a null kcal is only allowed for it, and the table refuses the rest`() {
        UserScope.run(a) {
            wellness.replaceFoodLog(
                UserId(a), otherDay, null,
                listOf(ValidatedGarminFood(item("bad", 9000.0), invalid = true), ValidatedGarminFood(item("no-kcal", null), invalid = true)),
            )
        }
        val flags = postgres.owner.queryForList("SELECT external_id || ':' || hidden || ':' || invalid || ':' || coalesce(kcal::text, '-') FROM food_entry WHERE calendar_date = '$otherDay' ORDER BY 1", String::class.java)
        assertThat(flags).describedAs("invalid is not hidden: hidden is the user's choice only").containsExactly("bad:false:true:9000", "no-kcal:false:true:-")

        // The user hides the invalid one; a replace keeps it hidden, and a corrected item stays hidden too.
        postgres.owner.update("UPDATE food_entry SET hidden = true WHERE external_id = 'bad'")
        UserScope.run(a) { wellness.replaceFoodLog(UserId(a), otherDay, null, listOf(valid("bad", 100.0), ValidatedGarminFood(item("no-kcal", null), invalid = true))) }
        assertThat(postgres.owner.queryForList("SELECT external_id || ':' || hidden || ':' || invalid FROM food_entry WHERE calendar_date = '$otherDay' ORDER BY 1", String::class.java))
            .containsExactly("bad:true:false", "no-kcal:false:true")

        assertThatThrownBy {
            postgres.owner.update("INSERT INTO food_entry (user_id, calendar_date, slot, source, name, created_at, updated_at) VALUES (?, ?, 'LUNCH', 'QUICK', 'x', now(), now())", a, day)
        }.hasStackTraceContaining("food_entry_kcal_known")
        assertThatThrownBy {
            postgres.owner.update("INSERT INTO food_entry (user_id, calendar_date, slot, source, name, kcal, created_at, updated_at) VALUES (?, ?, 'LUNCH', 'GARMIN', 'x', 1, now(), now())", a, day)
        }.hasStackTraceContaining("food_entry_garmin_key")
        assertThatThrownBy {
            postgres.owner.update("INSERT INTO food_entry (user_id, calendar_date, slot, source, name, kcal, created_at, updated_at) VALUES (?, ?, 'BRUNCH', 'QUICK', 'x', 1, now(), now())", a, day)
        }.isInstanceOf(DataAccessException::class.java)
        assertThatThrownBy {
            postgres.owner.update("INSERT INTO food_entry (user_id, calendar_date, slot, source, unit, name, kcal, created_at, updated_at) VALUES (?, ?, 'LUNCH', 'QUICK', 'cup', 'x', 1, now(), now())", a, day)
        }.isInstanceOf(DataAccessException::class.java)
    }

    @Test
    fun `deleting a user removes their food rows and nobody else's`() {
        val doomed = user("food-doomed")
        postgres.owner.update(
            "INSERT INTO food_entry (user_id, calendar_date, slot, source, name, kcal, created_at, updated_at) VALUES (?, ?, 'LUNCH', 'QUICK', 'x', 70, now(), now())", doomed, day,
        )
        postgres.owner.update("INSERT INTO garmin_food_day (user_id, calendar_date, kcal, raw, synced_at) VALUES (?, ?, 65, '{}', now())", doomed, day)

        postgres.owner.update("DELETE FROM app_user WHERE id = ?", doomed)

        assertThat(ownerEntries()).hasSize(4)
        assertThat(ownerTotals()).containsExactlyInAnyOrder("$a:1800", "$b:2900")
    }
}
