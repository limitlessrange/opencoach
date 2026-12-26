package dev.opencoach.app.food

import dev.opencoach.app.config.UserScopeConfiguration
import dev.opencoach.app.persistence.JdbcCoachProfileRepository
import dev.opencoach.app.persistence.JdbcFoodRepository
import dev.opencoach.app.persistence.JdbcIntegrationRepository
import dev.opencoach.app.persistence.JdbcPlannedMealQueries
import dev.opencoach.app.persistence.JdbcSavedMealRepository
import dev.opencoach.app.persistence.JdbcWeekPlanRepository
import dev.opencoach.app.scope.UserScope
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.core.food.FoodEntry
import dev.opencoach.core.food.FoodProduct
import dev.opencoach.core.food.FoodProductService
import dev.opencoach.core.food.FoodService
import dev.opencoach.core.food.FoodSlot
import dev.opencoach.core.food.FoodSource
import dev.opencoach.core.food.FoodUnit
import dev.opencoach.core.food.NewFoodEntry
import dev.opencoach.core.food.SavedMeal
import dev.opencoach.core.food.SavedMealItem
import dev.opencoach.core.food.SavedMealItemEdit
import dev.opencoach.core.food.SavedMealService
import dev.opencoach.core.food.port.SavedMealRepository
import dev.opencoach.core.model.UserId
import dev.opencoach.core.profile.ProfileReads
import dev.opencoach.core.profile.port.CoachProfileRepository
import dev.opencoach.core.food.port.FoodProductSource
import dev.opencoach.core.food.port.FoodRepository
import dev.opencoach.core.plan.port.MealieRecipeQueries
import dev.opencoach.core.food.port.PlannedMealQueries
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * ADR 0022 F36: the limit, the replace and the log are each ONE transaction ([SavedMealTransactions]). A repository that fails after it did
 * its work, or on the second insert, must leave the database as it was: the old items of a replaced meal, no new meal, no entry of the log
 * and an unchanged `last_used_at`.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(
    PostgresTestContainer::class, UserScopeConfiguration::class, JdbcFoodRepository::class, JdbcSavedMealRepository::class, JdbcPlannedMealQueries::class,
    JdbcWeekPlanRepository::class, JdbcIntegrationRepository::class, JdbcCoachProfileRepository::class, SavedMealsAtomicityTest.Wiring::class,
)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class SavedMealsAtomicityTest @Autowired constructor(
    private val meals: SavedMealTransactions,
    private val food: JdbcFoodRepository,
    private val saved: JdbcSavedMealRepository,
    private val faults: Faults,
    private val postgres: TestDatabase,
) {
    class Faults {
        @Volatile var inserts = 0
        @Volatile var failOnInsert = 0
        @Volatile var failAfterReplace = false
        @Volatile var failAfterInsertMeal = false
        @Volatile var failAfterUpdate = false

        fun reset() {
            inserts = 0
            failOnInsert = 0
            failAfterReplace = false
            failAfterInsertMeal = false
            failAfterUpdate = false
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    class Wiring {
        @Bean
        fun faults() = Faults()

        @Bean
        fun savedMealTransactions(
            realFood: JdbcFoodRepository,
            realSaved: JdbcSavedMealRepository,
            faults: Faults,
            planned: PlannedMealQueries,
            recipes: MealieRecipeQueries,
            profiles: CoachProfileRepository,
        ): SavedMealTransactions {
            val clock = Clock.fixed(Instant.parse("2026-12-16T09:00:00Z"), ZoneOffset.UTC)
            val foodRepository = object : FoodRepository by realFood {
                override fun insert(userId: UserId, entry: NewFoodEntry, now: Instant): FoodEntry {
                    if (faults.failOnInsert > 0 && ++faults.inserts == faults.failOnInsert) error("the insert fails")
                    return realFood.insert(userId, entry, now)
                }
            }
            val savedRepository = object : SavedMealRepository by realSaved {
                override fun insert(userId: UserId, name: String, items: List<SavedMealItem>, now: Instant): SavedMeal {
                    val meal = realSaved.insert(userId, name, items, now)
                    if (faults.failAfterInsertMeal) error("after the insert of the meal")
                    return meal
                }

                override fun replaceItems(userId: UserId, id: Long, name: String, items: List<SavedMealItem>, now: Instant): SavedMeal? {
                    val meal = realSaved.replaceItems(userId, id, name, items, now)
                    if (faults.failAfterReplace) error("after the replace")
                    return meal
                }

                override fun update(userId: UserId, id: Long, name: String, items: List<SavedMealItem>, now: Instant): SavedMeal? {
                    val meal = realSaved.update(userId, id, name, items, now)
                    if (faults.failAfterUpdate) error("after the update")
                    return meal
                }
            }
            val noProducts = object : FoodProductSource {
                override fun product(code: String): FoodProduct = error("not called")
                override fun search(query: String): List<FoodProduct> = error("not called")
            }
            val foodService = FoodService(foodRepository, planned, recipes, FoodProductService(realFood, noProducts, clock), clock, ZoneOffset.UTC, ProfileReads(profiles))
            return SavedMealTransactions(SavedMealService(savedRepository, foodRepository, foodService, clock))
        }
    }

    private val earlier = Instant.parse("2026-12-01T09:00:00Z")
    private val day = LocalDate.parse("2026-12-16")
    private var user = 0L

    @BeforeEach
    fun setUp() {
        faults.reset()
        user = checkNotNull(
            postgres.owner.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('saved-atomic', 'h', 'USER', now()) " +
                    "ON CONFLICT (username) DO UPDATE SET username = EXCLUDED.username RETURNING id",
                Long::class.java,
            ),
        )
        postgres.owner.update("DELETE FROM food_saved_meal WHERE user_id = ?", user)
        postgres.owner.update("DELETE FROM food_entry WHERE user_id = ?", user)
    }

    private fun quick(name: String) =
        NewFoodEntry(day.minusDays(1), FoodSlot.BREAKFAST, FoodSource.QUICK, name, 1.0, FoodUnit.SERVING, 100.0, null, null, null, null, null, null, null)

    private fun entries(vararg names: String): List<Long> = UserScope.run(user) { names.map { food.insert(UserId(user), quick(it), earlier).id } }

    private fun <T> asUser(block: () -> T): T = UserScope.run(user) { block() }

    private fun mealNames() = postgres.owner.queryForList("SELECT name FROM food_saved_meal WHERE user_id = ? ORDER BY id", String::class.java, user)

    private fun itemNames() = postgres.owner.queryForList("SELECT name FROM food_saved_meal_item WHERE user_id = ? ORDER BY position", String::class.java, user)

    @Test
    fun `a failure after a new meal was written leaves no meal and no item`() {
        val ids = entries("Brood", "Kaas")
        faults.failAfterInsertMeal = true

        assertThatThrownBy { asUser { meals.save(UserId(user), "Lunch", ids, false) } }.hasMessageContaining("after the insert of the meal")

        assertThat(mealNames()).isEmpty()
        assertThat(itemNames()).isEmpty()
        faults.reset()
        assertThat(asUser { meals.save(UserId(user), "Lunch", ids, false) }.items).describedAs("the name is free again").hasSize(2)
    }

    @Test
    fun `a failure after the replace keeps the old items and the old name`() {
        val old = entries("Oud 1", "Oud 2")
        val new = entries("Nieuw")
        val meal = asUser { meals.save(UserId(user), "Havermout", old, false) }
        faults.failAfterReplace = true

        assertThatThrownBy { asUser { meals.save(UserId(user), "HAVERMOUT", new, true) } }.hasMessageContaining("after the replace")

        assertThat(mealNames()).containsExactly("Havermout")
        assertThat(itemNames()).containsExactly("Oud 1", "Oud 2")
        assertThat(asUser { meals.list(UserId(user)) }.single().items.map { it.id }).isEqualTo(meal.items.map { it.id })
    }

    @Test
    fun `a failure after the edit keeps the items and their sizes`() {
        val meal = asUser { meals.save(UserId(user), "Twee", entries("A", "B"), false) }
        faults.failAfterUpdate = true

        assertThatThrownBy { asUser { meals.update(UserId(user), meal.id, "Anders", listOf(SavedMealItemEdit(meal.items[1].id))) } }.hasMessageContaining("after the update")

        assertThat(mealNames()).containsExactly("Twee")
        assertThat(itemNames()).containsExactly("A", "B")
    }

    @Test
    fun `a failure on the second insert of a log leaves the day empty and the meal unused`() {
        val meal = asUser { meals.save(UserId(user), "Twee", entries("A", "B"), false) }
        postgres.owner.update("UPDATE food_saved_meal SET last_used_at = ? WHERE user_id = ?", java.sql.Timestamp.from(earlier), user)
        faults.failOnInsert = 2

        assertThatThrownBy { asUser { meals.log(UserId(user), day, FoodSlot.LUNCH, meal.id, 1.0) } }.hasMessageContaining("the insert fails")

        assertThat(asUser { food.entries(UserId(user), day) }).describedAs("all or nothing").isEmpty()
        assertThat(postgres.owner.queryForObject("SELECT last_used_at FROM food_saved_meal WHERE user_id = ?", java.sql.Timestamp::class.java, user)?.toInstant()).isEqualTo(earlier)
        faults.reset()
        assertThat(asUser { meals.log(UserId(user), day, FoodSlot.LUNCH, meal.id, 1.0) }).hasSize(2)
    }
}
