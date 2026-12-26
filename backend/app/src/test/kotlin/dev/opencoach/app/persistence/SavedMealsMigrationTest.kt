package dev.opencoach.app.persistence

import dev.opencoach.app.config.UserScopeConfiguration
import dev.opencoach.app.scope.UserScope
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.core.food.FoodSlot
import dev.opencoach.core.food.FoodSource
import dev.opencoach.core.food.FoodUnit
import dev.opencoach.core.food.Micro
import dev.opencoach.core.food.Micros
import dev.opencoach.core.food.NewFoodEntry
import dev.opencoach.core.food.Nova
import dev.opencoach.core.food.NovaSource
import dev.opencoach.core.food.OwnProductDraft
import dev.opencoach.core.food.OwnSnapshot
import dev.opencoach.core.food.Per100
import dev.opencoach.core.food.PortionNutrition
import dev.opencoach.core.food.SavedMealItem
import dev.opencoach.core.food.SavedMealNameTakenException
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
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.time.LocalDate

/**
 * V60 (ADR 0022 F36.4) on a real Postgres: `food_saved_meal` and `food_saved_meal_item` under the ADR 0019 rules (row-level security, user
 * cascade, no default on `user_id`), the name that is unique per user ignoring case, the cascade from a meal to its items, the own product link
 * that is cleared when its product goes, the checks that mirror `food_entry`, and the round trips of [JdbcSavedMealRepository].
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(PostgresTestContainer::class, UserScopeConfiguration::class, JdbcFoodRepository::class, JdbcOwnProductRepository::class, JdbcSavedMealRepository::class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class SavedMealsMigrationTest @Autowired constructor(
    private val jdbc: JdbcTemplate,
    private val food: JdbcFoodRepository,
    private val own: JdbcOwnProductRepository,
    private val meals: JdbcSavedMealRepository,
    private val postgres: TestDatabase,
    private val transactions: PlatformTransactionManager,
) {
    private val now = Instant.parse("2026-12-16T09:00:00Z")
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
        a = user("meals-a")
        b = user("meals-b")
    }

    @AfterEach
    fun clean() {
        listOf("food_saved_meal", "food_entry", "food_own_product").forEach { postgres.owner.update("DELETE FROM $it") }
    }

    private fun ownerCount(table: String, user: Long): Long =
        checkNotNull(postgres.owner.queryForObject("SELECT count(*) FROM $table WHERE user_id = ?", Long::class.java, user))

    private fun item(name: String = "Kaas", source: FoodSource = FoodSource.QUICK) =
        SavedMealItem(source = source, name = name, amount = 1.0, unit = FoodUnit.SERVING, kcal = 100.0, proteinG = null, carbsG = null, fatG = null, alcoholG = null, productCode = null, recipeId = null)

    private fun insertMeal(user: Long, name: String): Long = checkNotNull(
        postgres.owner.queryForObject(
            "INSERT INTO food_saved_meal (user_id, name, created_at, updated_at, last_used_at) VALUES (?, ?, now(), now(), now()) RETURNING id", Long::class.java, user, name,
        ),
    )

    private fun insertItem(user: Long, meal: Long, columns: String = "", values: String = "", source: String = "QUICK", unit: String = "serving", position: Int = 0) =
        postgres.owner.update(
            "INSERT INTO food_saved_meal_item (user_id, meal_id, position, source, name, amount, unit, kcal$columns) VALUES (?, ?, ?, ?, 'x', 1, ?, 10$values)",
            user, meal, position, source, unit,
        )

    @Test
    fun `a meal round-trips with every column an item keeps, in order`() {
        val snapshot = OwnSnapshot(FoodUnit.GRAM, "Huismerk", Per100(400.0, 10.0, 60.0, 14.0, null))
        val rich = SavedMealItem(
            source = FoodSource.OWN, name = "Granola", amount = 50.0, unit = FoodUnit.GRAM, kcal = 200.0, proteinG = 5.0, carbsG = 30.0, fatG = 7.0, alcoholG = 0.5, productCode = null,
            recipeId = null, portionName = "schep", portionCount = 2.0, portionNutrition = PortionNutrition(100.0, 2.5, 15.0, 3.5, 0.25, Micros(mapOf(Micro.FIBRE to 1.5))),
            ownProductId = null, ownSnapshot = snapshot, micros = Micros(mapOf(Micro.FIBRE to 3.0, Micro.CALCIUM to 40.123)), nova = Nova(3, NovaSource.USER),
        )

        UserScope.run(a) {
            val saved = meals.insert(UserId(a), "Ontbijt", listOf(item("Eerst"), rich, item("Laatst", FoodSource.ESTIMATE)), now)

            assertThat(saved.items.map { it.name }).containsExactly("Eerst", "Granola", "Laatst")
            assertThat(saved.items[1]).isEqualTo(rich.copy(id = saved.items[1].id))
            assertThat(meals.find(UserId(a), saved.id)).isEqualTo(saved)
            assertThat(meals.byName(UserId(a), "ONTBIJT")).isEqualTo(saved)
            assertThat(meals.count(UserId(a))).isEqualTo(1)
            assertThat(meals.list(UserId(a))).containsExactly(saved)
        }
    }

    @Test
    fun `the list is last used first, then id descending`() {
        UserScope.run(a) {
            val one = meals.insert(UserId(a), "Een", listOf(item()), now)
            val two = meals.insert(UserId(a), "Twee", listOf(item()), now)
            val three = meals.insert(UserId(a), "Drie", listOf(item()), now.minusSeconds(60))

            assertThat(meals.list(UserId(a)).map { it.id }).containsExactly(two.id, one.id, three.id)
            meals.markUsed(UserId(a), three.id, now.plusSeconds(5))
            assertThat(meals.list(UserId(a)).map { it.id }).containsExactly(three.id, two.id, one.id)
        }
    }

    @Test
    fun `the list leaves out a meal without items, a lookup by name or id does not`() {
        val empty = insertMeal(a, "Leeg")

        UserScope.run(a) {
            assertThat(meals.list(UserId(a))).describedAs("a meal whose items went between the two statements of the list").isEmpty()
            assertThat(meals.byName(UserId(a), "LEEG")?.id).isEqualTo(empty)
            assertThat(meals.find(UserId(a), empty)?.id).isEqualTo(empty)
            assertThat(meals.count(UserId(a))).isEqualTo(1)
        }
    }

    @Test
    fun `a name is unique per user ignoring case and the database says so`() {
        UserScope.run(a) {
            val first = meals.insert(UserId(a), "Havermout", listOf(item()), now)
            assertThatThrownBy { meals.insert(UserId(a), "HAVERMOUT", listOf(item()), now) }.isInstanceOf(SavedMealNameTakenException::class.java)
            val other = meals.insert(UserId(a), "Ander", listOf(item()), now)
            assertThatThrownBy { meals.update(UserId(a), other.id, "havermout", other.items, now) }.isInstanceOf(SavedMealNameTakenException::class.java)
            assertThatThrownBy { meals.replaceItems(UserId(a), other.id, "Havermout", listOf(item()), now) }.isInstanceOf(SavedMealNameTakenException::class.java)
            assertThat(meals.update(UserId(a), first.id, "HAVERMOUT", first.items, now)?.name).describedAs("its own name in another case").isEqualTo("HAVERMOUT")
        }
        UserScope.run(b) { assertThat(meals.insert(UserId(b), "Havermout", listOf(item()), now).name).isEqualTo("Havermout") }
        assertThatThrownBy { insertMeal(a, "ANDER") }.isInstanceOf(DataAccessException::class.java).hasStackTraceContaining("food_saved_meal_name_idx")
    }

    @Test
    fun `replace keeps the id and puts new items, an edit keeps the item ids and drops the left out`() {
        UserScope.run(a) {
            val meal = meals.insert(UserId(a), "Eerst", listOf(item("A"), item("B"), item("C")), now)

            // In one transaction, as the service runs it: the position index is checked at commit (deferred), so the reorder cannot trip over itself.
            val edited = TransactionTemplate(transactions).execute {
                meals.update(UserId(a), meal.id, "Eerst", listOf(meal.items[2], meal.items[0].copy(kcal = 50.0)), now.plusSeconds(1))
            }

            assertThat(edited?.items?.map { it.id }).containsExactly(meal.items[2].id, meal.items[0].id)
            assertThat(edited?.items?.map { it.kcal }).containsExactly(100.0, 50.0)
            assertThat(ownerCount("food_saved_meal_item", a)).isEqualTo(2L)

            val replaced = meals.replaceItems(UserId(a), meal.id, "Nieuw", listOf(item("D")), now.plusSeconds(2))
            assertThat(replaced).matches { it?.id == meal.id && it.name == "Nieuw" && it.items.map { i -> i.name } == listOf("D") && it.lastUsedAt == now.plusSeconds(2) }
            assertThat(meals.update(UserId(a), 424242, "x", listOf(item()), now)).isNull()
            assertThat(meals.replaceItems(UserId(a), 424242, "x", listOf(item()), now)).isNull()
        }
    }

    @Test
    fun `deleting a meal deletes its items and leaves every logged entry alone`() {
        UserScope.run(a) {
            val logged = food.insert(UserId(a), NewFoodEntry(LocalDate.parse("2026-12-16"), FoodSlot.LUNCH, FoodSource.QUICK, "Gelogd", 1.0, FoodUnit.SERVING, 100.0, null, null, null, null, null, null), now)
            val meal = meals.insert(UserId(a), "Weg", listOf(item(), item("Ook")), now)

            assertThat(meals.delete(UserId(a), meal.id)).isTrue()
            assertThat(meals.delete(UserId(a), meal.id)).isFalse()

            assertThat(food.entry(UserId(a), logged.id)).isEqualTo(logged)
        }
        assertThat(ownerCount("food_saved_meal_item", a)).isZero()
    }

    @Test
    fun `deleting an own product keeps the item and clears its link`() {
        UserScope.run(a) {
            val product = own.insert(UserId(a), OwnProductDraft("Granola", null, null, FoodUnit.GRAM, Per100(400.0, 10.0, 60.0, 14.0)), now)
            val snapshot = OwnSnapshot(FoodUnit.GRAM, null, Per100(400.0, 10.0, 60.0, 14.0))
            val meal = meals.insert(UserId(a), "Met product", listOf(item("Granola", FoodSource.OWN).copy(ownProductId = product.id, ownSnapshot = snapshot), item("Los")), now)
            assertThat(meal.items[0].ownProductId).isEqualTo(product.id)

            assertThat(own.delete(UserId(a), product.id)).isTrue()

            assertThat(meals.find(UserId(a), meal.id)?.items?.map { it.ownProductId to it.ownSnapshot }).containsExactly(null to snapshot, null to null)
        }
        assertThat(ownerCount("food_saved_meal_item", a)).describedAs("user_id stayed: only the product column was cleared").isEqualTo(2L)
    }

    @Test
    fun `an item cannot point at another user's own product or meal`() {
        val theirs = UserScope.run(b) { own.insert(UserId(b), OwnProductDraft("Van b", null, null, FoodUnit.GRAM, Per100(100.0, null, null, null)), now) }
        val theirMeal = insertMeal(b, "Van b")
        val mine = insertMeal(a, "Van a")

        assertThatThrownBy { insertItem(a, mine, ", own_product_id, own_snapshot", ", ${theirs.id}, '{}'::jsonb", source = "OWN") }
            .isInstanceOf(DataAccessException::class.java).hasStackTraceContaining("food_saved_meal_item_own_product_fk")
        assertThatThrownBy { insertItem(a, theirMeal) }.isInstanceOf(DataAccessException::class.java).hasStackTraceContaining("food_saved_meal_item_meal_fk")
    }

    @Test
    fun `the checks of the item table mirror food_entry`() {
        val meal = insertMeal(a, "Checks")
        assertThat(insertItem(a, meal)).isEqualTo(1)
        assertThat(insertItem(a, meal, ", own_product_id, own_snapshot", ", null, '{}'::jsonb", source = "OWN", position = 1)).describedAs("an OWN item with a snapshot").isEqualTo(1)
        assertThat(insertItem(a, meal, ", portion_name, portion_count, portion_nutrition", ", 'plak', 2, '{}'::jsonb", position = 2)).isEqualTo(1)

        listOf(
            "source" to { insertItem(a, meal, source = "PLANNED", position = 10) },
            "source GARMIN" to { insertItem(a, meal, source = "GARMIN", position = 11) },
            "OWN without a snapshot" to { insertItem(a, meal, source = "OWN", position = 12) },
            "unit" to { insertItem(a, meal, unit = "kg", position = 13) },
            "portion without a count" to { insertItem(a, meal, ", portion_name", ", 'plak'", position = 14) },
            "portion count above 100" to { insertItem(a, meal, ", portion_name, portion_count", ", 'plak', 101", position = 15) },
            "portion count 0" to { insertItem(a, meal, ", portion_name, portion_count", ", 'plak', 0", position = 16) },
            "portion nutrition without a portion" to { insertItem(a, meal, ", portion_nutrition", ", '{}'::jsonb", position = 17) },
            "micros not an object" to { insertItem(a, meal, ", micros", ", '[1]'::jsonb", position = 18) },
            "nova group 5" to { insertItem(a, meal, ", nova_group, nova_source", ", 5, 'USER'", position = 19) },
            "nova group without a source" to { insertItem(a, meal, ", nova_group", ", 3", position = 20) },
            "nova source unknown" to { insertItem(a, meal, ", nova_group, nova_source", ", 3, 'X'", position = 21) },
            "negative alcohol" to { insertItem(a, meal, ", alcohol_g", ", -1", position = 22) },
            "amount 0" to { postgres.owner.update("INSERT INTO food_saved_meal_item (user_id, meal_id, position, source, name, amount, unit, kcal) VALUES (?, ?, 23, 'QUICK', 'x', 0, 'g', 1)", a, meal) },
            "position taken" to { insertItem(a, meal, position = 0) },
            "name of 121 characters" to { postgres.owner.update("INSERT INTO food_saved_meal_item (user_id, meal_id, position, source, name, amount, unit, kcal) VALUES (?, ?, 24, 'QUICK', ?, 1, 'g', 1)", a, meal, "x".repeat(121)) },
        ).forEach { (what, insert) -> assertThatThrownBy { insert() }.describedAs(what).isInstanceOf(DataAccessException::class.java) }
        assertThatThrownBy { postgres.owner.update("INSERT INTO food_saved_meal (user_id, name, created_at, updated_at, last_used_at) VALUES (?, '', now(), now(), now())", a) }
            .describedAs("an empty meal name").isInstanceOf(DataAccessException::class.java)
        assertThatThrownBy { postgres.owner.update("INSERT INTO food_saved_meal (name, created_at, updated_at, last_used_at) VALUES ('x', now(), now(), now())") }
            .describedAs("no default on user_id (ADR 0019 U19)").isInstanceOf(DataAccessException::class.java)
        assertThatThrownBy { postgres.owner.update("INSERT INTO food_saved_meal_item (meal_id, position, source, name, amount, unit, kcal) VALUES (?, 30, 'QUICK', 'x', 1, 'g', 1)", meal) }
            .describedAs("no default on user_id on the item").isInstanceOf(DataAccessException::class.java)
    }

    @Test
    fun `without a scope no meal is visible and no write gets through, with a scope only the own rows are`() {
        val mineA = insertMeal(a, "van a")
        val mineB = insertMeal(b, "van b")
        insertItem(a, mineA)
        insertItem(b, mineB)

        assertThat(jdbc.queryForObject("SELECT count(*) FROM food_saved_meal", Long::class.java)).describedAs("without a scope").isZero()
        assertThat(jdbc.queryForObject("SELECT count(*) FROM food_saved_meal_item", Long::class.java)).describedAs("without a scope").isZero()
        assertThat(jdbc.update("DELETE FROM food_saved_meal")).isZero()
        assertThatThrownBy { meals.insert(UserId(a), "x", listOf(item()), now) }.isInstanceOf(DataAccessException::class.java)

        UserScope.run(b) {
            assertThat(meals.list(UserId(b)).map { it.name }).containsExactly("van b")
            assertThat(meals.list(UserId(a))).describedAs("another user's id in a scope still sees nothing of theirs").isEmpty()
            assertThat(meals.find(UserId(a), mineA)).isNull()
            assertThat(meals.delete(UserId(a), mineA)).describedAs("A's meal id under A's name is nobody's in B's scope").isFalse()
            val usedBefore = postgres.owner.queryForObject("SELECT last_used_at FROM food_saved_meal WHERE id = ?", java.sql.Timestamp::class.java, mineA)
            meals.markUsed(UserId(a), mineA, now)
            assertThat(postgres.owner.queryForObject("SELECT last_used_at FROM food_saved_meal WHERE id = ?", java.sql.Timestamp::class.java, mineA)).describedAs("not used from B's scope").isEqualTo(usedBefore)
            assertThatThrownBy { meals.insert(UserId(a), "voor a", listOf(item()), now) }.isInstanceOf(DataAccessException::class.java).hasStackTraceContaining("row-level security")
        }
        assertThat(ownerCount("food_saved_meal", a)).isEqualTo(1L)
        assertThat(ownerCount("food_saved_meal_item", a)).isEqualTo(1L)
    }

    @Test
    fun `the meals and items of a deleted user are gone and the other user's stay`() {
        val mealA = insertMeal(a, "van a")
        insertItem(a, mealA)
        val mealB = insertMeal(b, "van b")
        insertItem(b, mealB)

        postgres.owner.update("DELETE FROM app_user WHERE id = ?", a)

        assertThat(ownerCount("food_saved_meal", a)).isZero()
        assertThat(ownerCount("food_saved_meal_item", a)).isZero()
        assertThat(ownerCount("food_saved_meal", b)).isEqualTo(1L)
        assertThat(ownerCount("food_saved_meal_item", b)).isEqualTo(1L)
    }

    @Test
    fun `the app role may use the rows and nothing more`() {
        listOf("food_saved_meal", "food_saved_meal_item").forEach { table ->
            val privileges = postgres.owner.queryForList(
                "SELECT privilege_type FROM information_schema.role_table_grants WHERE grantee = 'garmincoach_app' AND table_name = ?", String::class.java, table,
            )
            assertThat(privileges).describedAs(table).containsExactlyInAnyOrder("SELECT", "INSERT", "UPDATE", "DELETE")
            assertThat(
                postgres.owner.queryForObject("SELECT relrowsecurity FROM pg_class WHERE relname = ?", Boolean::class.javaObjectType, table),
            ).describedAs("$table has row-level security").isTrue()
        }
    }
}
