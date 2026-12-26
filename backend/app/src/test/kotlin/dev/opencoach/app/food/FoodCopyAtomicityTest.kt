package dev.opencoach.app.food

import dev.opencoach.app.config.UserScopeConfiguration
import dev.opencoach.app.persistence.JdbcCoachProfileRepository
import dev.opencoach.app.persistence.JdbcFoodRepository
import dev.opencoach.app.persistence.JdbcIntegrationRepository
import dev.opencoach.app.persistence.JdbcPlannedMealQueries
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
import dev.opencoach.core.model.UserId
import dev.opencoach.core.profile.ProfileReads
import dev.opencoach.core.profile.port.CoachProfileRepository
import dev.opencoach.core.food.port.FoodProductSource
import dev.opencoach.core.food.port.FoodRepository
import dev.opencoach.core.plan.port.MealieRecipeQueries
import dev.opencoach.core.food.port.PlannedMealQueries
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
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
 * ADR 0022 F20.1: the copy is ONE transaction. A repository that fails on the second insert must leave the target day without
 * the first one: [FoodCopyTransactions] (its `@Transactional`) is what rolls it back.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(
    PostgresTestContainer::class, UserScopeConfiguration::class, JdbcFoodRepository::class, JdbcPlannedMealQueries::class,
    JdbcWeekPlanRepository::class, JdbcIntegrationRepository::class, JdbcCoachProfileRepository::class,
    FoodCopyAtomicityTest.Wiring::class,
)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class FoodCopyAtomicityTest @Autowired constructor(
    private val copies: FoodCopyTransactions,
    private val food: JdbcFoodRepository,
    private val postgres: TestDatabase,
) {
    private val now = Instant.parse("2026-11-30T09:00:00Z")
    private val today = LocalDate.parse("2026-11-30")
    private val yesterday = today.minusDays(1)

    @TestConfiguration(proxyBeanMethods = false)
    class Wiring {
        @Bean
        fun copyService(
            real: JdbcFoodRepository,
            planned: PlannedMealQueries,
            recipes: MealieRecipeQueries,
            profiles: CoachProfileRepository,
        ): FoodService {
            val clock = Clock.fixed(Instant.parse("2026-11-30T09:00:00Z"), ZoneOffset.UTC)
            val failsOnTheSecondInsert = object : FoodRepository by real {
                var inserts = 0
                override fun insert(userId: UserId, entry: NewFoodEntry, now: Instant): FoodEntry {
                    if (++inserts == 2) error("the second insert fails")
                    return real.insert(userId, entry, now)
                }
            }
            val noProducts = object : FoodProductSource {
                override fun product(code: String): FoodProduct = error("not called")
                override fun search(query: String): List<FoodProduct> = error("not called")
            }
            return FoodService(failsOnTheSecondInsert, planned, recipes, FoodProductService(real, noProducts, clock), clock, ZoneOffset.UTC, ProfileReads(profiles))
        }

        @Bean
        fun copyTransactions(food: FoodService) = FoodCopyTransactions(food)
    }

    private fun quick(name: String) = NewFoodEntry(yesterday, FoodSlot.BREAKFAST, FoodSource.QUICK, name, 1.0, FoodUnit.SERVING, 100.0, null, null, null, null, null, null, null)

    @Test
    fun `a failure after the first insert leaves no entry of the copy on the target day`() {
        val user = checkNotNull(
            postgres.owner.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('copy-atomic', 'h', 'USER', now()) " +
                    "ON CONFLICT (username) DO UPDATE SET username = EXCLUDED.username RETURNING id",
                Long::class.java,
            ),
        )
        postgres.owner.update("DELETE FROM food_entry WHERE user_id = ?", user)
        UserScope.run(user) {
            food.insert(UserId(user), quick("Brood"), now)
            food.insert(UserId(user), quick("Kaas"), now)
        }

        assertThatThrownBy { UserScope.run(user) { copies.copy(UserId(user), today, yesterday, FoodSlot.BREAKFAST) } }
            .hasMessageContaining("the second insert fails")

        assertThat(UserScope.run(user) { food.entries(UserId(user), today) }).describedAs("all or nothing").isEmpty()
        assertThat(UserScope.run(user) { food.entries(UserId(user), yesterday) }).hasSize(2)
    }
}
