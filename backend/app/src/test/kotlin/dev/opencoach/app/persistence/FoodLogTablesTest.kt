package dev.opencoach.app.persistence

import dev.opencoach.app.config.UserScopeConfiguration
import dev.opencoach.app.integrations.RecipeRow
import dev.opencoach.app.integrations.SealedSecret
import dev.opencoach.app.scope.UserScope
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.core.food.FoodProduct
import dev.opencoach.core.food.FoodSlot
import dev.opencoach.core.food.FoodSource
import dev.opencoach.core.food.FoodUnit
import dev.opencoach.core.food.NewFoodEntry
import dev.opencoach.core.food.Per100
import dev.opencoach.core.model.RawJson
import dev.opencoach.core.model.UserId
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.PlanContent
import dev.opencoach.core.plan.PlanMeal
import dev.opencoach.core.plan.PlanSource
import dev.opencoach.core.plan.PlanWorkout
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.plan.MealSlot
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
import org.springframework.dao.DataAccessException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/**
 * V22 (ADR 0022 sections 4, 6, 7) on a real Postgres: `food_day` and `food_target_day` under the ADR 0019 rules (row-level
 * security, user cascade), `food_product` as the one global table WITHOUT any user data, the Mealie macro columns, the pace
 * column of the profile, and the round trips of [JdbcFoodRepository] and [JdbcPlannedMealQueries]. Rows are seeded over the
 * owner connection, requests run in a [UserScope].
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(
    PostgresTestContainer::class, UserScopeConfiguration::class, JdbcFoodRepository::class, JdbcPlannedMealQueries::class,
    JdbcWeekPlanRepository::class, JdbcIntegrationRepository::class, JdbcCoachProfileRepository::class, JdbcOwnProductRepository::class,
)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class FoodLogTablesTest @Autowired constructor(
    private val jdbc: JdbcTemplate,
    private val food: JdbcFoodRepository,
    private val ownProducts: JdbcOwnProductRepository,
    private val plannedMeals: JdbcPlannedMealQueries,
    private val plans: JdbcWeekPlanRepository,
    private val integrations: JdbcIntegrationRepository,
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

    private fun quick(kcal: Double = 200.0, name: String = "Reep", date: LocalDate = day) =
        NewFoodEntry(date, FoodSlot.SNACK, FoodSource.QUICK, name, 1.0, FoodUnit.SERVING, kcal, null, null, null, null, null, null)

    private fun product(code: String = "8710400000000", name: String = "Volkoren brood", kcal: Double? = 250.0) =
        FoodProduct(code, name, "Bakker", Per100(kcal, 10.0, 40.0, 4.0), 35.0, "1 stuk (35 g)", FoodUnit.GRAM, RawJson("""{"code":"$code"}"""))

    @BeforeEach
    fun setUp() {
        clean()
        a = user("foodlog-a")
        b = user("foodlog-b")
    }

    @AfterEach
    fun clean() {
        listOf("food_entry", "food_saved_meal", "food_own_product", "food_day", "food_target_day", "food_product", "planned_meal", "planned_workout", "week_plan", "mealie_recipe", "mealie_connection", "coach_profile")
            .forEach { postgres.owner.update("DELETE FROM $it") }
    }

    private fun ownerCount(table: String, user: Long): Long =
        checkNotNull(postgres.owner.queryForObject("SELECT count(*) FROM $table WHERE user_id = ?", Long::class.java, user))

    private fun seedDayRows(user: Long) {
        postgres.owner.update("INSERT INTO food_day (user_id, calendar_date, incomplete, updated_at) VALUES (?, ?, true, now())", user, day)
        postgres.owner.update(
            "INSERT INTO food_target_day (user_id, calendar_date, expenditure_garmin_kcal, expenditure_adaptive_kcal, target_kcal, source, computed_at) VALUES (?, ?, 2600, NULL, 2250, 'GARMIN', now())",
            user, day,
        )
    }

    // ------------------------------------------------------------------------------------------ RLS and cascade

    @Test
    fun `without a scope no V22 user row is visible and no write gets through, with a scope only the own rows are`() {
        seedDayRows(a)
        seedDayRows(b)

        listOf("food_day", "food_target_day").forEach {
            assertThat(jdbc.queryForObject("SELECT count(*) FROM $it", Long::class.java)).describedAs("$it without a scope").isZero()
            assertThat(jdbc.update("DELETE FROM $it")).describedAs(it).isZero()
        }
        assertThatThrownBy { food.setIncomplete(UserId(a), day.plusDays(1), true, now) }.isInstanceOf(DataAccessException::class.java)

        UserScope.run(b) {
            assertThat(food.isIncomplete(UserId(b), day)).isTrue()
            assertThat(jdbc.queryForObject("SELECT count(*) FROM food_target_day", Long::class.java)).isEqualTo(1L)
        }
    }

    @Test
    fun `a scope cannot write a V22 row for another user`() {
        UserScope.run(b) {
            assertThatThrownBy { jdbc.update("INSERT INTO food_day (user_id, calendar_date, incomplete, updated_at) VALUES (?, ?, true, now())", a, day) }
                .isInstanceOf(DataAccessException::class.java).hasStackTraceContaining("row-level security")
            assertThatThrownBy {
                jdbc.update("INSERT INTO food_target_day (user_id, calendar_date, source, computed_at) VALUES (?, ?, 'NONE', now())", a, day)
            }.isInstanceOf(DataAccessException::class.java).hasStackTraceContaining("row-level security")
        }

        assertThat(ownerCount("food_day", a)).isZero()
        assertThat(ownerCount("food_target_day", a)).isZero()
    }

    @Test
    fun `deleting a user removes their V22 rows and nobody else's`() {
        val doomed = user("foodlog-doomed")
        seedDayRows(doomed)
        seedDayRows(a)

        postgres.owner.update("DELETE FROM app_user WHERE id = ?", doomed)

        assertThat(ownerCount("food_day", doomed) + ownerCount("food_target_day", doomed)).isZero()
        assertThat(ownerCount("food_day", a) + ownerCount("food_target_day", a)).isEqualTo(2L)
    }

    @Test
    fun `the target source and the day keys are constrained`() {
        assertThatThrownBy {
            postgres.owner.update("INSERT INTO food_target_day (user_id, calendar_date, source, computed_at) VALUES (?, ?, 'GUESS', now())", a, day)
        }.isInstanceOf(DataAccessException::class.java)
        postgres.owner.update("INSERT INTO food_day (user_id, calendar_date, incomplete, updated_at) VALUES (?, ?, false, now())", a, day)
        assertThatThrownBy {
            postgres.owner.update("INSERT INTO food_day (user_id, calendar_date, incomplete, updated_at) VALUES (?, ?, true, now())", a, day)
        }.isInstanceOf(DataAccessException::class.java)
    }

    /** V61 (ADR 0022 F38.4): `complete` is NOT NULL DEFAULT false, so a row from before keeps what it was, and the two statements exclude each other. */
    @Test
    fun `V61 complete defaults to false, never both statements fit in a row, and the upserts keep them apart`() {
        val column = postgres.owner.queryForMap(
            "SELECT column_default, is_nullable FROM information_schema.columns WHERE table_name = 'food_day' AND column_name = 'complete'",
        )
        assertThat(column).containsEntry("column_default", "false").containsEntry("is_nullable", "NO")
        postgres.owner.update("INSERT INTO food_day (user_id, calendar_date, incomplete, updated_at) VALUES (?, ?, true, now())", a, day) // as V22 wrote it
        assertThat(postgres.owner.queryForMap("SELECT incomplete, complete FROM food_day WHERE user_id = ?", a)).containsEntry("incomplete", true).containsEntry("complete", false)
        assertThatThrownBy {
            postgres.owner.update("UPDATE food_day SET complete = true WHERE user_id = ? AND calendar_date = ?", a, day)
        }.isInstanceOf(DataAccessException::class.java).hasStackTraceContaining("food_day_statement_exclusive")
        assertThatThrownBy {
            postgres.owner.update("INSERT INTO food_day (user_id, calendar_date, incomplete, complete, updated_at) VALUES (?, ?, true, true, now())", a, day.plusDays(1))
        }.isInstanceOf(DataAccessException::class.java)

        UserScope.run(a) {
            food.setComplete(UserId(a), day, true, now)
            food.setComplete(UserId(a), day, true, now)
            assertThat(food.isIncomplete(UserId(a), day)).describedAs("complete clears incomplete").isFalse()
            food.setIncomplete(UserId(a), day, true, now)
            assertThat(postgres.owner.queryForObject("SELECT complete FROM food_day WHERE user_id = ?", Boolean::class.java, a)).describedAs("incomplete clears complete").isFalse()
            food.setComplete(UserId(a), day, false, now)
            assertThat(food.isIncomplete(UserId(a), day)).describedAs("a false clears only its own").isTrue()
        }
        UserScope.run(b) { assertThat(food.isIncomplete(UserId(b), day)).isFalse() }
    }

    // ------------------------------------------------------------------------------------------ food_product (global)

    @Test
    fun `food_product is global, holds Open Food Facts data only and has no column that could hold a user`() {
        val columns = postgres.owner.queryForList(
            "SELECT column_name FROM information_schema.columns WHERE table_schema = 'public' AND table_name = 'food_product'", String::class.java,
        )
        assertThat(columns).containsExactlyInAnyOrder(
            "code", "name", "brand", "kcal_per_100", "protein_per_100", "carbs_per_100", "fat_per_100", "alcohol_per_100", "serving_g", "serving_label", "unit", "fetched_at", "raw",
        )
        assertThat(columns.filterNotNull().filter { it.contains("user") }).isEmpty()
        assertThat(postgres.owner.queryForObject("SELECT relrowsecurity FROM pg_class WHERE relname = 'food_product'", Boolean::class.java)).isFalse()
        assertThat(
            postgres.owner.queryForList(
                "SELECT conname FROM pg_constraint WHERE conrelid = 'food_product'::regclass AND contype = 'f'", String::class.java,
            ),
        ).describedAs("no reference to app_user or any user table").isEmpty()
    }

    @Test
    fun `food_product never holds an own product`() {
        // ADR 0022 F28.1: the cache is Open Food Facts only (ODbL). An own product, its barcode and an entry made from it leave it empty.
        val before = postgres.owner.queryForObject("SELECT count(*) FROM food_product", Long::class.java)
        val entry = UserScope.run(a) {
            val product = ownProducts.insert(
                UserId(a), dev.opencoach.core.food.OwnProductDraft("Mijn granola", "Huismerk", "8710400000011", FoodUnit.GRAM, Per100(400.0, 10.0, 60.0, 14.0)), now,
            )
            food.insert(
                UserId(a),
                NewFoodEntry(
                    day, FoodSlot.BREAKFAST, FoodSource.OWN, "Mijn granola", 50.0, FoodUnit.GRAM, 200.0, 5.0, 30.0, 7.0, null, null, null,
                    ownProductId = product.id, ownSnapshot = product.snapshot(),
                ),
                now,
            )
        }

        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM food_product", Long::class.java)).isEqualTo(before)
        assertThat(food.products(listOf("8710400000011", "own:1"))).isEmpty()
        assertThat(entry.productCode).isNull()
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM food_product WHERE code LIKE 'own:%' OR name = 'Mijn granola'", Long::class.java)).isZero()
    }

    @Test
    fun `a product is saved and read without any user scope, and a second save replaces it`() {
        food.saveProducts(listOf(product(), product("8710400000001", "Melk", kcal = null)), now)
        food.saveProducts(listOf(product(name = "Volkoren brood (nieuw)")), now.plusSeconds(60))

        val stored = food.products(listOf("8710400000000", "8710400000001", "nope"))

        assertThat(stored.keys).containsExactlyInAnyOrder("8710400000000", "8710400000001")
        val first = stored.getValue("8710400000000")
        assertThat(first.product.name).isEqualTo("Volkoren brood (nieuw)")
        assertThat(first.product.per100).isEqualTo(Per100(250.0, 10.0, 40.0, 4.0))
        assertThat(first.product.servingG).isEqualTo(35.0)
        assertThat(first.product.servingLabel).isEqualTo("1 stuk (35 g)")
        assertThat(first.product.unit).isEqualTo(FoodUnit.GRAM)
        assertThat(first.product.raw.json).contains("8710400000000")
        assertThat(first.fetchedAt).isEqualTo(now.plusSeconds(60))
        assertThat(stored.getValue("8710400000001").product.per100.kcal).isNull()
        assertThat(food.products(emptyList())).isEmpty()
    }

    @Test
    fun `a brand that was cached as a search tag is read as a brand (ADR 0029 P5)`() {
        food.saveProducts(listOf(product().copy(brand = "xx:albert-heijn"), product("8710400000001").copy(brand = "xx:Calvé"), product("8710400000002").copy(brand = null)), now)

        val stored = food.products(listOf("8710400000000", "8710400000001", "8710400000002"))

        assertThat(stored.mapValues { it.value.product.brand }).isEqualTo(mapOf("8710400000000" to "Albert Heijn", "8710400000001" to "Calvé", "8710400000002" to null))
    }

    @Test
    fun `a product unit is g or ml only`() {
        assertThatThrownBy {
            postgres.owner.update(
                "INSERT INTO food_product (code, name, unit, fetched_at, raw) VALUES ('1', 'x', 'serving', now(), '{}')",
            )
        }.isInstanceOf(DataAccessException::class.java)
    }

    // ------------------------------------------------------------------------------------------ repository round trips

    @Test
    fun `an entry round trips, another user's id answers like an unknown id on every operation`() {
        val stored = UserScope.run(a) { food.insert(UserId(a), quick(321.5, name = "Reep"), now) }

        assertThat(stored.kcal).isEqualTo(321.5)
        assertThat(stored.source).isEqualTo(FoodSource.QUICK)
        assertThat(UserScope.run(a) { food.entries(UserId(a), day) }.map { it.id }).containsExactly(stored.id)
        UserScope.run(b) {
            assertThat(food.entry(UserId(b), stored.id)).isNull()
            assertThat(food.entries(UserId(b), day)).isEmpty()
            assertThat(food.replace(UserId(b), stored.id, quick(1.0), now)).isNull()
            assertThat(food.setHidden(UserId(b), stored.id, true, now)).isNull()
            assertThat(food.delete(UserId(b), stored.id)).isFalse()
            assertThat(food.recentEntries(UserId(b), 10)).isEmpty()
        }
        // Asked as B with A's user id in the call: row-level security still answers nothing.
        UserScope.run(b) { assertThat(food.entry(UserId(a), stored.id)).isNull() }

        val replaced = UserScope.run(a) { food.replace(UserId(a), stored.id, quick(100.0, "Appel"), now.plusSeconds(5)) }
        assertThat(replaced?.name).isEqualTo("Appel")
        assertThat(replaced?.kcal).isEqualTo(100.0)
        assertThat(UserScope.run(a) { food.delete(UserId(a), stored.id) }).isTrue()
        assertThat(ownerCount("food_entry", a)).isZero()
    }

    @Test
    fun `a GARMIN entry can be hidden but never replaced or deleted through the user's operations`() {
        postgres.owner.update(
            "INSERT INTO food_entry (user_id, calendar_date, slot, source, external_id, name, kcal, created_at, updated_at) VALUES (?, ?, 'LUNCH', 'GARMIN', 'g-1', 'Pasta', 500, now(), now())",
            a, day,
        )
        val id = checkNotNull(postgres.owner.queryForObject("SELECT id FROM food_entry WHERE user_id = ?", Long::class.java, a))

        UserScope.run(a) {
            assertThat(food.setHidden(UserId(a), id, true, now)?.hidden).isTrue()
            assertThat(food.replace(UserId(a), id, quick(1.0), now)).isNull()
            assertThat(food.delete(UserId(a), id)).isFalse()
            assertThat(food.recentEntries(UserId(a), 10)).describedAs("Garmin items are not recent items").isEmpty()
        }
        assertThat(postgres.owner.queryForObject("SELECT kcal FROM food_entry WHERE id = ?", Double::class.java, id)).isEqualTo(500.0)
        UserScope.run(a) {
            assertThat(food.setHidden(UserId(a), id, false, now)?.hidden).isFalse()
        }
    }

    @Test
    fun `an own entry cannot be hidden, and replace never changes its source`() {
        val stored = UserScope.run(a) { food.insert(UserId(a), quick(10.0), now) }

        UserScope.run(a) {
            assertThat(food.setHidden(UserId(a), stored.id, true, now)).isNull()
            assertThat(food.replace(UserId(a), stored.id, quick(10.0).copy(source = FoodSource.ESTIMATE), now)).describedAs("a different source matches nothing").isNull()
        }
    }

    @Test
    fun `recent entries are the newest of the user, the incomplete flag is an upsert and planned meals are found per entry`() {
        UserScope.run(a) {
            food.insert(UserId(a), quick(1.0, "eerste"), now)
            food.insert(UserId(a), quick(2.0, "tweede"), now.plusSeconds(1))
            food.insert(UserId(a), quick(3.0, "derde", day.minusDays(30)), now.plusSeconds(2))
            val linked = food.insert(UserId(a), quick(4.0, "gepland").copy(plannedMealId = 40, source = FoodSource.PLANNED, recipeId = "r1"), now.plusSeconds(3))

            assertThat(food.recentEntries(UserId(a), 3).map { it.name }).containsExactly("gepland", "derde", "tweede")
            assertThat(linked.plannedMealId).isEqualTo(40)
            assertThat(food.loggedPlannedMealIds(UserId(a), day)).containsExactly(40L)
            assertThat(food.loggedPlannedMealIds(UserId(a), day.plusDays(1))).isEmpty()

            assertThat(food.isIncomplete(UserId(a), day)).isFalse()
            food.setIncomplete(UserId(a), day, true, now)
            food.setIncomplete(UserId(a), day, true, now)
            assertThat(food.isIncomplete(UserId(a), day)).isTrue()
            food.setIncomplete(UserId(a), day, false, now)
            assertThat(food.isIncomplete(UserId(a), day)).isFalse()
        }
        assertThat(ownerCount("food_day", a)).isEqualTo(1L)
        UserScope.run(b) { assertThat(food.loggedPlannedMealIds(UserId(b), day)).isEmpty() }
    }

    @Test
    fun `only the meals of an ACCEPTED plan are offered, as the user's own, by day and by id`() {
        fun meal(date: LocalDate) = PlanMeal(date = date, slot = MealSlot.DINNER, recipeId = "r1", recipeName = "Linzensoep", kcalPerServing = 420.0, servings = 2)
        fun content(date: LocalDate) = PlanContent(
            PlanSource.MODEL, null, "x", listOf(PlanWorkout(date = date, kind = PlannedKind.RUN, title = "t", intensity = Intensity.NORMAL, start = LocalTime.of(18, 0), minutes = 45, why = null)), listOf(meal(date)),
        )
        val (draftId, acceptedId) = UserScope.run(a) {
            val accepted = checkNotNull(plans.createGenerating(UserId(a), day, now)).also { plans.complete(UserId(a), it, content(day), now) }
            plans.accept(UserId(a), accepted, now)
            val draft = checkNotNull(plans.createGenerating(UserId(a), day.plusDays(7), now)).also { plans.complete(UserId(a), it, content(day.plusDays(7)), now) }
            draft to accepted
        }
        UserScope.run(b) {
            val other = checkNotNull(plans.createGenerating(UserId(b), day, now)).also { plans.complete(UserId(b), it, content(day), now) }
            plans.accept(UserId(b), other, now)
        }

        UserScope.run(a) {
            val meals = plannedMeals.mealsOn(UserId(a), day)
            assertThat(meals).singleElement().satisfies({ assertThat(it.recipeName).isEqualTo("Linzensoep"); assertThat(it.kcalPerServing).isEqualTo(420.0); assertThat(it.slot).isEqualTo(MealSlot.DINNER) })
            assertThat(plannedMeals.meal(UserId(a), meals.single().id)?.recipeId).isEqualTo("r1")
            assertThat(plannedMeals.mealsOn(UserId(a), day.plusDays(7))).describedAs("a DRAFT offers nothing to eat").isEmpty()
            val draftMeal = plans.meals(UserId(a), draftId).single()
            assertThat(plannedMeals.meal(UserId(a), draftMeal.id)).isNull()
            val bMeal = postgres.owner.queryForObject("SELECT id FROM planned_meal WHERE user_id = ?", Long::class.java, b)
            assertThat(plannedMeals.meal(UserId(a), checkNotNull(bMeal))).describedAs("B's meal id, asked as A").isNull()
        }
        assertThat(acceptedId).isPositive()
    }

    // ------------------------------------------------------------------------------------------ Mealie macros and pace

    @Test
    fun `recipe macros per serving are stored and read back, null when Mealie holds none`() {
        UserScope.run(a) {
            integrations.saveMealie(UserId(a), "http://a.example", "ref", SealedSecret(ByteArray(12) { 1 }, "t".toByteArray()), now)
            val rows = listOf(
                RecipeRow("r1", "soep", "Linzensoep", emptyList(), 420.0, """{"id":"r1"}""", 22.0, 55.5, 10.0),
                RecipeRow("r2", null, "Hutspot", emptyList(), 300.0, """{"id":"r2"}"""),
            )
            assertThat(integrations.replaceRecipes(UserId(a), rows, now)).isTrue()

            val soup = integrations.recipes(UserId(a)).single { it.id == "r1" }
            assertThat(listOf(soup.kcalPerServing, soup.proteinPerServingG, soup.carbsPerServingG, soup.fatPerServingG)).containsExactly(420.0, 22.0, 55.5, 10.0)
            val stew = integrations.recipes(UserId(a)).single { it.id == "r2" }
            assertThat(listOf(stew.proteinPerServingG, stew.carbsPerServingG, stew.fatPerServingG)).containsOnlyNulls()
        }
    }

    @Test
    fun `a new profile row starts with the direction not chosen and pace 0, valid pairs round trip and the table refuses any other (ADR 0022 F23)`() {
        UserScope.run(a) {
            profiles.saveLanguage(UserId(a), "en", now)
            assertThat(checkNotNull(profiles.find(UserId(a)))).describedAs("a row created by a language save")
                .matches { it.weightPaceKgPerWeek == 0.0 && it.weightDirection == null }
            val pairs = listOf(
                WeightDirection.LOSE to 0.25, WeightDirection.LOSE to 0.5, WeightDirection.LOSE to 0.75, WeightDirection.HOLD to 0.0,
                WeightDirection.GAIN to 0.25, WeightDirection.GAIN to 0.5, null to 0.0,
            )
            for ((direction, pace) in pairs) {
                profiles.save(UserId(a), CoachProfile(weightDirection = direction, weightPaceKgPerWeek = pace), now)
                assertThat(checkNotNull(profiles.find(UserId(a)))).matches { it.weightPaceKgPerWeek == pace && it.weightDirection == direction }
            }
        }
        assertThatThrownBy { postgres.owner.update("UPDATE coach_profile SET weight_pace_kg_per_week = 0.3 WHERE user_id = ?", a) }
            .isInstanceOf(DataAccessException::class.java).hasStackTraceContaining("violates check constraint")
        for ((direction, pace) in listOf("GAIN" to 0.75, "HOLD" to 0.5, "LOSE" to 0.0, "BULK" to 0.5)) {
            assertThatThrownBy {
                postgres.owner.update("UPDATE coach_profile SET weight_direction = ?, weight_pace_kg_per_week = ? WHERE user_id = ?", direction, pace, a)
            }.describedAs("$direction $pace").isInstanceOf(DataAccessException::class.java)
        }
        assertThatThrownBy { postgres.owner.update("UPDATE coach_profile SET weight_direction = NULL, weight_pace_kg_per_week = 0.5 WHERE user_id = ?", a) }
            .describedAs("not chosen has no pace").isInstanceOf(DataAccessException::class.java).hasStackTraceContaining("coach_profile_direction_pace_check")
    }
}
