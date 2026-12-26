package dev.opencoach.app.persistence

import dev.opencoach.app.config.UserScopeConfiguration
import dev.opencoach.app.scope.UserScope
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.core.food.FoodSlot
import dev.opencoach.core.food.FoodSource
import dev.opencoach.core.food.FoodUnit
import dev.opencoach.core.food.NewFoodEntry
import dev.opencoach.core.food.PortionNutrition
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
import java.time.Instant
import java.time.LocalDate

/**
 * V33 (ADR 0030) on a real Postgres: `food_entry.portion_name` and `portion_count` (both or neither) and `food_portion_memory` under
 * the ADR 0019 rules (row-level security, user cascade), and the round trips of [JdbcFoodPortionMemory] and the entry columns.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(PostgresTestContainer::class, UserScopeConfiguration::class, JdbcFoodRepository::class, JdbcFoodPortionMemory::class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class FoodPortionTablesTest @Autowired constructor(
    private val jdbc: JdbcTemplate,
    private val food: JdbcFoodRepository,
    private val memory: JdbcFoodPortionMemory,
    private val postgres: TestDatabase,
) {
    private val now = Instant.parse("2026-12-01T09:00:00Z")
    private val day = LocalDate.parse("2026-12-01")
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
        a = user("portion-a")
        b = user("portion-b")
    }

    @AfterEach
    fun clean() {
        listOf("food_portion_memory", "food_entry").forEach { postgres.owner.update("DELETE FROM $it") }
    }

    private fun ownerCount(table: String, user: Long): Long =
        checkNotNull(postgres.owner.queryForObject("SELECT count(*) FROM $table WHERE user_id = ?", Long::class.java, user))

    private fun counted(portionName: String? = "plakje", portionCount: Double? = 4.0) = NewFoodEntry(
        day, FoodSlot.LUNCH, FoodSource.ESTIMATE, "Kalkoenfilet", 40.0, FoodUnit.GRAM, 44.0, 8.8, 0.4, 0.8, null, null, null,
        portionName = portionName, portionCount = portionCount,
    )

    @Test
    fun `an entry with a portion round-trips its name and count and an entry without one has neither`() {
        UserScope.run(a) {
            val withPortion = food.insert(UserId(a), counted(), now)
            val plain = food.insert(UserId(a), counted(null, null), now)

            assertThat(food.entry(UserId(a), withPortion.id)).matches { it != null && it.portionName == "plakje" && it.portionCount == 4.0 && it.amount == 40.0 }
            assertThat(food.entry(UserId(a), withPortion.id)?.portion?.grams).isEqualTo(10.0)
            assertThat(food.entry(UserId(a), plain.id)).matches { it != null && it.portionName == null && it.portionCount == null && it.portion == null }

            val replaced = food.replace(UserId(a), withPortion.id, counted("plakje", 6.0).copy(amount = 60.0), now)
            assertThat(replaced?.portionCount).isEqualTo(6.0)
            assertThat(food.replace(UserId(a), withPortion.id, counted(null, null), now)?.portionName).isNull()
        }
    }

    @Test
    fun `a portion name without a count, a count without a name and a count of zero are refused by the database`() {
        UserScope.run(a) {
            assertThatThrownBy { food.insert(UserId(a), counted("plakje", null), now) }.isInstanceOf(DataAccessException::class.java).hasStackTraceContaining("food_entry_portion_both")
            assertThatThrownBy { food.insert(UserId(a), counted(null, 4.0), now) }.isInstanceOf(DataAccessException::class.java).hasStackTraceContaining("food_entry_portion_both")
            assertThatThrownBy { food.insert(UserId(a), counted("plakje", 0.0), now) }.isInstanceOf(DataAccessException::class.java).hasStackTraceContaining("food_entry_portion_count_bounds")
        }
    }

    @Test
    fun `remembering a portion upserts the last confirmed grams and recall returns the newest first`() {
        UserScope.run(a) {
            memory.remember(UserId(a), "kalkoenfilet", "plakje", 10.0, FoodUnit.GRAM, now)
            memory.remember(UserId(a), "kalkoenfilet", "plakje", 12.5, FoodUnit.GRAM, now.plusSeconds(60))
            memory.remember(UserId(a), "8710000000123", "plakje", 14.0, FoodUnit.GRAM, now.plusSeconds(120))

            assertThat(ownerCount("food_portion_memory", a)).isEqualTo(2L)
            assertThat(memory.recall(UserId(a), listOf("kalkoenfilet", "8710000000123", "onbekend")).map { Triple(it.foodKey, it.portionName, it.amount) })
                .containsExactly(Triple("8710000000123", "plakje", 14.0), Triple("kalkoenfilet", "plakje", 12.5))
            assertThat(memory.recall(UserId(a), emptyList())).isEmpty()
        }
    }

    @Test
    fun `without a scope no memory row is visible and no write gets through, with a scope only the own rows are`() {
        postgres.owner.update("INSERT INTO food_portion_memory (user_id, food_key, portion_name, size, unit, updated_at) VALUES (?, 'kaas', 'plakje', 20, 'g', now())", a)
        postgres.owner.update("INSERT INTO food_portion_memory (user_id, food_key, portion_name, size, unit, updated_at) VALUES (?, 'kaas', 'plakje', 25, 'g', now())", b)

        assertThat(jdbc.queryForObject("SELECT count(*) FROM food_portion_memory", Long::class.java)).describedAs("without a scope").isZero()
        assertThat(jdbc.update("DELETE FROM food_portion_memory")).isZero()
        assertThatThrownBy { memory.remember(UserId(a), "kaas", "stuk", 30.0, FoodUnit.GRAM, now) }.isInstanceOf(DataAccessException::class.java)

        UserScope.run(b) {
            assertThat(memory.recall(UserId(b), listOf("kaas")).map { it.amount }).containsExactly(25.0)
            assertThat(memory.recall(UserId(a), listOf("kaas"))).describedAs("another user's id in a scope still sees nothing of theirs").isEmpty()
        }
    }

    @Test
    fun `a scope cannot write a memory row for another user, and deleting a user removes only their memory`() {
        UserScope.run(b) {
            assertThatThrownBy { memory.remember(UserId(a), "kaas", "plakje", 20.0, FoodUnit.GRAM, now) }.isInstanceOf(DataAccessException::class.java).hasStackTraceContaining("row-level security")
        }
        assertThat(ownerCount("food_portion_memory", a)).isZero()
        postgres.owner.update("INSERT INTO food_portion_memory (user_id, food_key, portion_name, size, unit, updated_at) VALUES (?, 'kaas', 'plakje', 20, 'g', now())", a)
        postgres.owner.update("INSERT INTO food_portion_memory (user_id, food_key, portion_name, size, unit, updated_at) VALUES (?, 'kaas', 'plakje', 25, 'g', now())", b)

        postgres.owner.update("DELETE FROM app_user WHERE id = ?", a)

        assertThat(ownerCount("food_portion_memory", a)).isZero()
        assertThat(ownerCount("food_portion_memory", b)).isEqualTo(1L)
    }

    @Test
    fun `a memory row needs a size above 0 and at most 1000 and a unit of g or ml`() {
        fun insert(size: String, unit: String) =
            postgres.owner.update("INSERT INTO food_portion_memory (user_id, food_key, portion_name, size, unit, updated_at) VALUES (?, 'kaas', 'plakje', $size, '$unit', now())", a)

        assertThatThrownBy { insert("0", "g") }.isInstanceOf(DataAccessException::class.java)
        assertThatThrownBy { insert("1000.5", "g") }.isInstanceOf(DataAccessException::class.java)
        assertThatThrownBy { insert("10", "serving") }.isInstanceOf(DataAccessException::class.java)
        assertThat(insert("1000", "ml")).isEqualTo(1)
    }

    @Test
    fun `the per-portion nutrition round-trips unrounded and needs a portion, and a count above 100 is refused`() {
        UserScope.run(a) {
            val entry = food.insert(UserId(a), counted().copy(portionNutrition = PortionNutrition(44.0 / 3, 8.8 / 3, null, 0.8 / 3)), now)

            assertThat(food.entry(UserId(a), entry.id)?.portionNutrition).isEqualTo(PortionNutrition(44.0 / 3, 8.8 / 3, null, 0.8 / 3))
            assertThatThrownBy { food.insert(UserId(a), counted(null, null).copy(portionNutrition = PortionNutrition(1.0, null, null, null)), now) }
                .isInstanceOf(DataAccessException::class.java).hasStackTraceContaining("food_entry_portion_nutrition_needs_portion")
            assertThatThrownBy { food.insert(UserId(a), counted("plakje", 101.0), now) }.isInstanceOf(DataAccessException::class.java).hasStackTraceContaining("food_entry_portion_count_bounds")
        }
    }
}
