package dev.opencoach.core.food

import dev.opencoach.core.OTHER_USER
import dev.opencoach.core.TEST_USER
import dev.opencoach.core.planner.FakeProfiles
import dev.opencoach.core.planner.FakeRecipes
import dev.opencoach.core.planner.PlanMeal
import dev.opencoach.core.planner.clockAt
import dev.opencoach.core.port.MealSlot
import dev.opencoach.core.port.MealieRecipe
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneOffset

/** ADR 0022 sections 1, 2 (S1) and 7 and rulings F1.5, F1.6 through the food service, with in-memory fakes. */
class FoodServiceTest {
    private val day = LocalDate.parse("2026-11-30")
    private val clock = clockAt(LocalDate.parse("2026-11-30"))
    private val repository = FakeFoodRepository()
    private val planned = FakePlannedMeals()
    private val source = FakeProductSource()
    private val soup = MealieRecipe("r-soup", "soup", "Linzensoep", emptyList(), 420.0, 22.0, 55.0, 10.0)
    private val recipes = FakeRecipes(listOf(soup, MealieRecipe("r-curry", "curry", "Curry", emptyList(), null)))
    private val profiles = FakeProfiles()
    private val service = FoodService(repository, planned, recipes, FoodProductService(repository, source, clock), clock, ZoneOffset.UTC, profiles)

    private fun meal(id: Long = 40, recipeId: String = "r-soup", kcal: Double? = 420.0) =
        PlanMeal(id, day, MealSlot.DINNER, recipeId, "Linzensoep", kcal, 2)

    private fun quick(kcal: Double?, protein: Double? = null, carbs: Double? = null, fat: Double? = null, name: String? = "Snack") =
        EntryCommand(date = day, slot = FoodSlot.SNACK, source = FoodSource.QUICK, name = name, amount = 5.0, unit = FoodUnit.GRAM, kcal = kcal, proteinG = protein, carbsG = carbs, fatG = fat)

    private fun add(command: EntryCommand) = service.add(TEST_USER, command)

    private fun field(block: () -> Unit): NutritionField {
        val thrown = runCatching(block).exceptionOrNull()
        assertThat(thrown).isInstanceOf(InvalidNutritionException::class.java)
        return (thrown as InvalidNutritionException).field
    }

    // ----------------------------------------------------------------------------------------------- recipes and plan

    @Test
    fun `a planned meal is logged from the recipe times the servings and the client's numbers are ignored`() {
        planned.meals[TEST_USER] = mutableListOf(meal())

        val entry = add(EntryCommand(date = day, slot = FoodSlot.DINNER, source = FoodSource.PLANNED, plannedMealId = 40, servings = 1.5, kcal = 1.0, proteinG = 999.0, name = "hack"))

        assertThat(entry.source).isEqualTo(FoodSource.PLANNED)
        assertThat(entry.name).isEqualTo("Linzensoep")
        assertThat(entry.amount).isEqualTo(1.5)
        assertThat(entry.unit).isEqualTo(FoodUnit.SERVING)
        assertThat(entry.kcal).isEqualTo(630.0)
        assertThat(entry.proteinG).isEqualTo(33.0)
        assertThat(entry.carbsG).isEqualTo(82.5)
        assertThat(entry.fatG).isEqualTo(15.0)
        assertThat(entry.plannedMealId).isEqualTo(40)
        assertThat(entry.recipeId).isEqualTo("r-soup")
    }

    @Test
    fun `POST of PLANNED or MEALIE takes the servings from amount when servings is absent, and a conflict is 400 amount (ADR 0022 F6)`() {
        planned.meals[TEST_USER] = mutableListOf(meal())

        val onlyAmount = add(EntryCommand(date = day, source = FoodSource.PLANNED, plannedMealId = 40, amount = 2.0, unit = FoodUnit.SERVING))
        val mealie = add(EntryCommand(date = day, slot = FoodSlot.LUNCH, source = FoodSource.MEALIE, recipeId = "r-soup", amount = 2.0))

        assertThat(onlyAmount.amount).isEqualTo(2.0)
        assertThat(onlyAmount.kcal).isEqualTo(840.0)
        assertThat(mealie.amount).isEqualTo(2.0)
        assertThat(add(EntryCommand(date = day, source = FoodSource.PLANNED, plannedMealId = 40, amount = 2.0, servings = 2.0)).amount).isEqualTo(2.0)
        assertThat(field { add(EntryCommand(date = day, source = FoodSource.PLANNED, plannedMealId = 40, amount = 2.0, servings = 1.0)) }).isEqualTo(NutritionField.AMOUNT)
        assertThat(field { add(EntryCommand(date = day, slot = FoodSlot.LUNCH, source = FoodSource.MEALIE, recipeId = "r-soup", amount = 3.0, servings = 1.0)) }).isEqualTo(NutritionField.AMOUNT)
    }

    @Test
    fun `a Mealie recipe whose macros do not match its calories is logged with its kcal and unknown macros, a QUICK entry with the same numbers is rejected (ADR 0022 F6)`() {
        val wine = MealieRecipe("r-wine", "wine", "Glühwein", emptyList(), 300.0, 1.0, 30.0, 0.0)
        val withWine = FoodService(repository, planned, FakeRecipes(listOf(wine)), FoodProductService(repository, source, clock), clock, ZoneOffset.UTC, profiles)

        val entry = withWine.add(TEST_USER, EntryCommand(date = day, slot = FoodSlot.DINNER, source = FoodSource.MEALIE, recipeId = "r-wine"))

        assertThat(entry.kcal).isEqualTo(300.0)
        assertThat(listOf(entry.proteinG, entry.carbsG, entry.fatG)).containsOnlyNulls()
        assertThat(field { add(quick(300.0, 1.0, 30.0, 0.0)) }).isEqualTo(NutritionField.MACROS)
    }

    @Test
    fun `a planned meal defaults to one serving and the slot of the meal`() {
        planned.meals[TEST_USER] = mutableListOf(meal())

        val entry = add(EntryCommand(date = day, source = FoodSource.PLANNED, plannedMealId = 40))

        assertThat(entry.amount).isEqualTo(1.0)
        assertThat(entry.slot).isEqualTo(FoodSlot.DINNER)
        assertThat(entry.kcal).isEqualTo(420.0)
    }

    @Test
    fun `a planned meal whose recipe has no calories cannot be logged as PLANNED, and neither can a kcal-less recipe as MEALIE`() {
        planned.meals[TEST_USER] = mutableListOf(meal(id = 41, recipeId = "r-curry", kcal = null))

        assertThatThrownBy { add(EntryCommand(date = day, source = FoodSource.PLANNED, plannedMealId = 41)) }.isInstanceOf(InvalidFoodSourceException::class.java)
        assertThatThrownBy { add(EntryCommand(date = day, slot = FoodSlot.LUNCH, source = FoodSource.MEALIE, recipeId = "r-curry")) }.isInstanceOf(InvalidFoodSourceException::class.java)
        assertThat(repository.entries(TEST_USER, day)).isEmpty()
    }

    @Test
    fun `a planned meal of another user or another day is not found as a source`() {
        planned.meals[OTHER_USER] = mutableListOf(meal(id = 77))
        planned.meals[TEST_USER] = mutableListOf(meal(id = 40).copy(date = day.plusDays(1)))

        assertThatThrownBy { add(EntryCommand(date = day, source = FoodSource.PLANNED, plannedMealId = 77)) }.isInstanceOf(InvalidFoodSourceException::class.java)
        assertThatThrownBy { add(EntryCommand(date = day, source = FoodSource.PLANNED, plannedMealId = 40)) }.isInstanceOf(InvalidFoodSourceException::class.java)
    }

    @Test
    fun `a Mealie recipe is logged from the cache, an unknown recipe is not a source`() {
        val entry = add(EntryCommand(date = day, slot = FoodSlot.LUNCH, source = FoodSource.MEALIE, recipeId = "r-soup", servings = 2.0))

        assertThat(entry.kcal).isEqualTo(840.0)
        assertThat(entry.recipeId).isEqualTo("r-soup")
        assertThatThrownBy { add(EntryCommand(date = day, slot = FoodSlot.LUNCH, source = FoodSource.MEALIE, recipeId = "nope")) }.isInstanceOf(InvalidFoodSourceException::class.java)
    }

    @Test
    fun `servings above 20 are rejected by S1 as amount`() {
        assertThat(field { add(EntryCommand(date = day, slot = FoodSlot.LUNCH, source = FoodSource.MEALIE, recipeId = "r-soup", servings = 21.0)) })
            .isEqualTo(NutritionField.AMOUNT)
    }

    // ----------------------------------------------------------------------------------------------- Open Food Facts

    @Test
    fun `an OFF entry is computed from the cached product per 100 g and carries per100`() {
        repository.saveProducts(listOf(product()), clock.instant())

        val entry = add(EntryCommand(date = day, slot = FoodSlot.LUNCH, source = FoodSource.OFF, productCode = "8710400000000", amount = 70.0, unit = FoodUnit.GRAM, kcal = 5.0))

        assertThat(entry.kcal).isEqualTo(175.0)
        assertThat(entry.proteinG).isEqualTo(7.0)
        assertThat(entry.carbsG).isEqualTo(28.0)
        assertThat(entry.fatG).isEqualTo(2.8)
        assertThat(entry.name).isEqualTo("Volkoren brood")
        assertThat(entry.per100).isEqualTo(Per100(250.0, 10.0, 40.0, 4.0))
    }

    @Test
    fun `an OFF amount in servings uses the serving size of the product`() {
        repository.saveProducts(listOf(product()), clock.instant())

        val entry = add(EntryCommand(date = day, slot = FoodSlot.LUNCH, source = FoodSource.OFF, productCode = "8710400000000", amount = 2.0, unit = FoodUnit.SERVING))

        assertThat(entry.kcal).isEqualTo(175.0) // 2 x 35 g
        assertThat(entry.unit).isEqualTo(FoodUnit.SERVING)
    }

    @Test
    fun `an OFF product without a serving size cannot be logged in servings, and a g amount for a ml product is amount`() {
        repository.saveProducts(listOf(product(servingG = null), product(code = "8710400000001", unit = FoodUnit.MILLILITRE)), clock.instant())

        assertThat(field { add(EntryCommand(date = day, slot = FoodSlot.LUNCH, source = FoodSource.OFF, productCode = "8710400000000", amount = 1.0, unit = FoodUnit.SERVING)) }).isEqualTo(NutritionField.AMOUNT)
        assertThat(field { add(EntryCommand(date = day, slot = FoodSlot.LUNCH, source = FoodSource.OFF, productCode = "8710400000001", amount = 100.0, unit = FoodUnit.GRAM)) }).isEqualTo(NutritionField.AMOUNT)
    }

    @Test
    fun `an OFF product without calories, or one that was never fetched, is an invalid source`() {
        repository.saveProducts(listOf(product(kcal = null)), clock.instant())

        assertThatThrownBy { add(EntryCommand(date = day, slot = FoodSlot.LUNCH, source = FoodSource.OFF, productCode = "8710400000000", amount = 50.0, unit = FoodUnit.GRAM)) }
            .isInstanceOf(InvalidFoodSourceException::class.java)
        assertThatThrownBy { add(EntryCommand(date = day, slot = FoodSlot.LUNCH, source = FoodSource.OFF, productCode = "5000000000000", amount = 50.0, unit = FoodUnit.GRAM)) }
            .isInstanceOf(InvalidFoodSourceException::class.java)
        assertThat(source.calls).describedAs("a POST never calls Open Food Facts").isEmpty()
    }

    // ----------------------------------------------------------------------------------------------- QUICK, ESTIMATE, S1

    @Test
    fun `a quick entry is always one serving, the name may be empty`() {
        val entry = add(quick(kcal = 300.0, name = null))

        assertThat(entry.amount).isEqualTo(1.0)
        assertThat(entry.unit).isEqualTo(FoodUnit.SERVING)
        assertThat(entry.name).isEmpty()
        assertThat(entry.kcal).isEqualTo(300.0)
        assertThat(entry.proteinG).isNull()
    }

    @Test
    fun `every entry goes through S1 and names the field`() {
        assertThat(field { add(quick(kcal = 3001.0)) }).isEqualTo(NutritionField.KCAL)
        assertThat(field { add(quick(kcal = null)) }).isEqualTo(NutritionField.KCAL)
        assertThat(field { add(quick(kcal = 100.0, protein = -1.0)) }).isEqualTo(NutritionField.PROTEIN)
        assertThat(field { add(quick(kcal = 100.0, protein = 50.0, carbs = 50.0, fat = 50.0)) }).isEqualTo(NutritionField.MACROS)
        assertThat(field { add(quick(kcal = 100.0, name = "x".repeat(121))) }).isEqualTo(NutritionField.NAME)
        assertThat(field { add(EntryCommand(date = day, slot = FoodSlot.SNACK, source = FoodSource.ESTIMATE, name = "e", amount = 0.0, unit = FoodUnit.GRAM, kcal = 10.0)) })
            .isEqualTo(NutritionField.AMOUNT)
        assertThat(repository.entries(TEST_USER, day)).isEmpty()
    }

    @Test
    fun `an estimate item keeps the client's amount and values after S1`() {
        val entry = add(EntryCommand(date = day, slot = FoodSlot.LUNCH, source = FoodSource.ESTIMATE, name = "Appel", amount = 150.0, unit = FoodUnit.GRAM, kcal = 78.0, proteinG = 0.4, carbsG = 18.0, fatG = 0.3))

        assertThat(entry.source).isEqualTo(FoodSource.ESTIMATE)
        assertThat(entry.amount).isEqualTo(150.0)
        assertThat(entry.kcal).isEqualTo(78.0)
    }

    @Test
    fun `GARMIN can never be posted`() {
        assertThatThrownBy { add(quick(100.0).copy(source = FoodSource.GARMIN)) }.isInstanceOf(InvalidFoodSourceException::class.java)
    }

    // ----------------------------------------------------------------------------------------------- PATCH, DELETE

    private fun garminItem(id: Long = 5, hidden: Boolean = false) {
        repository.seed(TEST_USER, FoodEntry(id, day, FoodSlot.LUNCH, FoodSource.GARMIN, "Pasta", 1.0, FoodUnit.SERVING, 500.0, null, null, null, null, null, null, hidden, false))
    }

    @Test
    fun `a GARMIN entry takes only hidden, everything else of the patch is ignored`() {
        garminItem()

        val hidden = service.update(TEST_USER, 5, EntryCommand(hidden = true, kcal = 1.0, name = "x", slot = FoodSlot.DINNER))

        assertThat(hidden.hidden).isTrue()
        assertThat(hidden.kcal).isEqualTo(500.0)
        assertThat(hidden.name).isEqualTo("Pasta")
        assertThat(hidden.slot).isEqualTo(FoodSlot.LUNCH)
        assertThat(service.update(TEST_USER, 5, EntryCommand(hidden = false)).hidden).isFalse()
    }

    @Test
    fun `a GARMIN entry cannot be deleted, an own entry can, an unknown or foreign id is not found`() {
        garminItem()
        val own = add(quick(100.0))

        assertThatThrownBy { service.delete(TEST_USER, 5) }.isInstanceOf(InvalidFoodSourceException::class.java)
        service.delete(TEST_USER, own.id)
        assertThat(repository.entry(TEST_USER, own.id)).isNull()
        assertThatThrownBy { service.delete(TEST_USER, own.id) }.isInstanceOf(FoodEntryNotFoundException::class.java)
        assertThatThrownBy { service.delete(OTHER_USER, 5) }.isInstanceOf(FoodEntryNotFoundException::class.java)
        assertThatThrownBy { service.update(OTHER_USER, 5, EntryCommand(hidden = true)) }.isInstanceOf(FoodEntryNotFoundException::class.java)
    }

    @Test
    fun `patching an OFF entry's amount recomputes the nutrition server-side and ignores client values`() {
        repository.saveProducts(listOf(product()), clock.instant())
        val entry = add(EntryCommand(date = day, slot = FoodSlot.LUNCH, source = FoodSource.OFF, productCode = "8710400000000", amount = 100.0, unit = FoodUnit.GRAM))

        val patched = service.update(TEST_USER, entry.id, EntryCommand(amount = 40.0, kcal = 5.0, proteinG = 0.0))

        assertThat(patched.kcal).isEqualTo(100.0)
        assertThat(patched.proteinG).isEqualTo(4.0)
        assertThat(patched.amount).isEqualTo(40.0)
        assertThat(patched.per100?.kcal).isEqualTo(250.0)
    }

    @Test
    fun `patching a planned entry's servings recomputes from the recipe, and survives a recipe that left Mealie`() {
        planned.meals[TEST_USER] = mutableListOf(meal())
        val entry = add(EntryCommand(date = day, source = FoodSource.PLANNED, plannedMealId = 40))

        assertThat(service.update(TEST_USER, entry.id, EntryCommand(servings = 3.0, kcal = 1.0)).kcal).isEqualTo(1260.0)
        recipes.recipes = emptyList()
        val after = service.update(TEST_USER, entry.id, EntryCommand(servings = 1.0))
        assertThat(after.kcal).isEqualTo(420.0)
        assertThat(after.proteinG).isEqualTo(22.0)
    }

    @Test
    fun `patching a quick entry keeps one serving and validates the merged values`() {
        val entry = add(quick(kcal = 200.0, protein = 10.0))

        val patched = service.update(TEST_USER, entry.id, EntryCommand(kcal = 250.0, proteinG = 12.0, name = "Reep", amount = 9.0, unit = FoodUnit.GRAM))

        assertThat(patched.kcal).isEqualTo(250.0)
        assertThat(patched.proteinG).isEqualTo(12.0)
        assertThat(patched.name).isEqualTo("Reep")
        assertThat(patched.amount).isEqualTo(1.0)
        assertThat(field { service.update(TEST_USER, entry.id, EntryCommand(kcal = 3500.0)) }).isEqualTo(NutritionField.KCAL)
        assertThat(repository.entry(TEST_USER, entry.id)?.kcal).describedAs("a rejected patch changes nothing").isEqualTo(250.0)
    }

    @Test
    fun `a patch with kcal replaces every nutrition value so a macro can be cleared, a patch without kcal keeps them (ADR 0022 F12)`() {
        val entry = add(quick(kcal = 200.0, protein = 10.0, carbs = 25.0, fat = 5.0))

        val moved = service.update(TEST_USER, entry.id, EntryCommand(slot = FoodSlot.LUNCH))
        assertThat(moved.slot).isEqualTo(FoodSlot.LUNCH)
        assertThat(listOf(moved.kcal, moved.proteinG, moved.carbsG, moved.fatG)).containsExactly(200.0, 10.0, 25.0, 5.0)

        val cleared = service.update(TEST_USER, entry.id, EntryCommand(kcal = 210.0, proteinG = 10.0, carbsG = null, fatG = null))
        assertThat(listOf(cleared.kcal, cleared.proteinG, cleared.carbsG, cleared.fatG)).containsExactly(210.0, 10.0, null, null)
    }

    // ----------------------------------------------------------------------------------------------- alcohol (ADR 0022 F27)

    private val pils = EntryCommand(
        date = day, slot = FoodSlot.DINNER, source = FoodSource.ESTIMATE, name = "Pils", amount = 500.0, unit = FoodUnit.MILLILITRE,
        kcal = 215.0, proteinG = 2.5, carbsG = 18.0, fatG = 0.0, alcoholG = 19.7,
    )

    @Test
    fun `a kcal edit without alcohol clears it`() {
        val entry = add(pils)
        assertThat(entry.alcoholG).isEqualTo(19.7)

        // F27.5: a body WITH kcal replaces the five values as sent; here 17 g carbs and no alcohol balance on their own (4*2.5 + 4*17 = 78, kcal 80).
        val edited = service.update(TEST_USER, entry.id, EntryCommand(kcal = 80.0, proteinG = 2.5, carbsG = 17.0, fatG = 0.0))
        assertThat(edited.alcoholG).isNull()
        assertThat(service.update(TEST_USER, entry.id, EntryCommand(slot = FoodSlot.SNACK)).alcoholG).isNull()

        // A body without kcal keeps what is stored.
        val again = add(pils)
        assertThat(service.update(TEST_USER, again.id, EntryCommand(slot = FoodSlot.SNACK)).alcoholG).isEqualTo(19.7)
        // The edit that keeps the macros of a beer but drops its alcohol is the old client's: it fails the balance rather than store a beer without alcohol.
        assertThat(field { service.update(TEST_USER, again.id, EntryCommand(kcal = 215.0, proteinG = 2.5, carbsG = 18.0, fatG = 0.0)) }).isEqualTo(NutritionField.MACROS)
    }

    @Test
    fun `a count edit scales alcohol`() {
        val glas = PortionSize.of("glas", 250.0, FoodUnit.MILLILITRE)
        val entry = add(pils.copy(portion = glas, count = 2.0, amount = null, unit = null))
        assertThat(entry.alcoholG).isEqualTo(19.7)

        val four = service.update(TEST_USER, entry.id, EntryCommand(count = 4.0))

        assertThat(four.amount).isEqualTo(1000.0)
        assertThat(four.alcoholG).isEqualTo(39.4)
        assertThat(four.kcal).isEqualTo(430.0)
        assertThat(service.update(TEST_USER, entry.id, EntryCommand(count = 2.0)).alcoholG).isEqualTo(19.7) // 2 -> 4 -> 2 does not drift
    }

    @Test
    fun `an OFF entry takes its alcohol from the product per 100 times the amount`() {
        source.products["8710000000080"] = FoodProduct(
            "8710000000080", "Pilsener", "Brouwerij Stub", Per100(43.0, 0.5, 3.6, 0.0, alcoholG = 3.9), 300.0, "1 flesje (300 ml)", FoodUnit.MILLILITRE, dev.opencoach.core.model.RawJson("{}"),
        )
        FoodProductService(repository, source, clock).offBarcode(TEST_USER, "8710000000080")

        val entry = add(EntryCommand(date = day, slot = FoodSlot.DINNER, source = FoodSource.OFF, productCode = "8710000000080", amount = 300.0, unit = FoodUnit.MILLILITRE, alcoholG = 99.0))

        assertThat(entry.alcoholG).isEqualTo(11.7) // the client's 99 is ignored (F1.5)
        assertThat(entry.per100?.alcoholG).isEqualTo(3.9)
    }

    @Test
    fun `an OFF product with an impossible alcohol is logged without the alcohol while a quick entry with the same numbers is refused`() {
        // 40 g per 100 ml of a 100 kcal product: 7 * 40 = 280 kcal of alcohol (F27.2 lead ruling).
        source.products["8710000000099"] = FoodProduct(
            "8710000000099", "Rare drank", null, Per100(100.0, 0.0, 10.0, 0.0, alcoholG = 40.0), null, null, FoodUnit.MILLILITRE, dev.opencoach.core.model.RawJson("{}"),
        )
        FoodProductService(repository, source, clock).offBarcode(TEST_USER, "8710000000099")

        val entry = add(EntryCommand(date = day, slot = FoodSlot.DINNER, source = FoodSource.OFF, productCode = "8710000000099", amount = 100.0, unit = FoodUnit.MILLILITRE))

        assertThat(entry.alcoholG).isNull()
        assertThat(entry.kcal).isEqualTo(100.0)
        assertThat(field { add(quick(kcal = 100.0, protein = 0.0, carbs = 10.0, fat = 0.0).copy(alcoholG = 40.0)) }).isEqualTo(NutritionField.ALCOHOL)
    }

    @Test
    fun `a quick entry takes its optional alcohol and S1 checks it`() {
        assertThat(add(quick(kcal = 150.0, protein = 1.0, carbs = 5.0, fat = 0.0).copy(alcoholG = 18.0)).alcoholG).isEqualTo(18.0)
        assertThat(field { add(quick(kcal = 150.0).copy(alcoholG = -1.0)) }).isEqualTo(NutritionField.ALCOHOL)
        assertThat(field { add(quick(kcal = 100.0).copy(alcoholG = 40.0)) }).isEqualTo(NutritionField.ALCOHOL)
    }

    // ----------------------------------------------------------------------------------------------- the day

    @Test
    fun `the day sums OpenCoach entries, flags OFF attribution and marks logged planned meals`() {
        repository.saveProducts(listOf(product()), clock.instant())
        planned.meals[TEST_USER] = mutableListOf(meal(), meal(id = 41, recipeId = "r-curry", kcal = null).copy(recipeName = "Curry"))
        add(EntryCommand(date = day, source = FoodSource.PLANNED, plannedMealId = 40))
        add(EntryCommand(date = day, slot = FoodSlot.LUNCH, source = FoodSource.OFF, productCode = "8710400000000", amount = 100.0, unit = FoodUnit.GRAM))
        repository.seedGarminTotals(TEST_USER, day, GarminTotals(2000.0, 100.0, 200.0, 70.0))

        val view = service.day(TEST_USER, day)

        assertThat(view.intake.source).isEqualTo(IntakeSource.GARMINCOACH)
        assertThat(view.intake.kcal).isEqualTo(670.0)
        assertThat(view.offAttribution).isTrue()
        assertThat(view.plannedMeals.map { it.plannedMealId to it.logged }).containsExactly(40L to true, 41L to false)
        assertThat(view.plannedMeals.first().proteinPerServingG).isEqualTo(22.0)
        assertThat(view.plannedMeals.last().kcalPerServing).isNull()
    }

    @Test
    fun `the day loads only the recipes its planned meals reference, never the whole cache`() {
        planned.meals[TEST_USER] = mutableListOf(meal(), meal(id = 41, recipeId = "r-soup"))

        val view = service.day(TEST_USER, day)

        assertThat(recipes.idReads).containsExactly(listOf("r-soup")) // r-curry is not loaded; the id once, not per meal
        assertThat(recipes.reads).isZero()
        assertThat(view.plannedMeals.map { it.proteinPerServingG }).containsExactly(22.0, 22.0) // numbers as before
    }

    @Test
    fun `a day without planned meals asks for no recipes at all`() {
        service.day(TEST_USER, day)

        assertThat(recipes.idReads).isEmpty().also { assertThat(recipes.reads).isZero() }
    }

    @Test
    fun `a day without OpenCoach entries is Garmin's totals, and a day without anything is NONE`() {
        repository.seedGarminTotals(TEST_USER, day, GarminTotals(1800.0, 90.0, null, null))

        assertThat(service.day(TEST_USER, day).intake).isEqualTo(DayIntake(IntakeSource.GARMIN, 1800.0, 90.0, null, null))
        val empty = service.day(TEST_USER, day.minusDays(1))
        assertThat(empty.intake.source).isEqualTo(IntakeSource.NONE)
        assertThat(empty.offAttribution).isFalse()
    }

    @Test
    fun `the incomplete flag is per user and day`() {
        service.setIncomplete(TEST_USER, day, true)

        assertThat(service.day(TEST_USER, day).incomplete).isTrue()
        assertThat(service.day(TEST_USER, day.plusDays(1)).incomplete).isFalse()
        assertThat(service.day(OTHER_USER, day).incomplete).isFalse()
    }

    @Test
    fun `saying a day is complete clears incomplete and the other way round, per user and day (ADR 0022 F38)`() {
        service.setIncomplete(TEST_USER, day, true)
        service.setComplete(TEST_USER, day, true)

        assertThat(repository.isComplete(TEST_USER, day)).isTrue()
        assertThat(service.day(TEST_USER, day).incomplete).describedAs("complete clears incomplete").isFalse()

        service.setIncomplete(TEST_USER, day, true)

        assertThat(repository.isComplete(TEST_USER, day)).describedAs("incomplete clears complete").isFalse()
        assertThat(service.day(TEST_USER, day).incomplete).isTrue()

        service.setComplete(TEST_USER, day, false)

        assertThat(service.day(TEST_USER, day).incomplete).describedAs("a false clears only its own").isTrue()
        assertThat(repository.isComplete(OTHER_USER, day)).isFalse()
        assertThat(repository.isComplete(TEST_USER, day.plusDays(1))).isFalse()
    }

    @Test
    fun `today is judged in the sync zone`() {
        assertThat(service.today()).isEqualTo(day)
    }

    // ----------------------------------------------------------------------------------------------- recent and recipes

    @Test
    fun `recent items are distinct per product, recipe or name, newest first, and never GARMIN`() {
        repository.saveProducts(listOf(product()), clock.instant())
        garminItem()
        planned.meals[TEST_USER] = mutableListOf(meal())
        add(quick(100.0, name = "Reep"))
        add(EntryCommand(date = day, slot = FoodSlot.LUNCH, source = FoodSource.OFF, productCode = "8710400000000", amount = 50.0, unit = FoodUnit.GRAM))
        add(EntryCommand(date = day, source = FoodSource.PLANNED, plannedMealId = 40))
        add(EntryCommand(date = day, slot = FoodSlot.LUNCH, source = FoodSource.MEALIE, recipeId = "r-soup", servings = 2.0))
        add(EntryCommand(date = day, slot = FoodSlot.LUNCH, source = FoodSource.OFF, productCode = "8710400000000", amount = 80.0, unit = FoodUnit.GRAM))
        add(quick(150.0, name = "Reep"))

        val items = service.recent(TEST_USER, 20)

        assertThat(items.map { it.source to (it.name) }).containsExactly(
            FoodSource.QUICK to "Reep", FoodSource.OFF to "Volkoren brood", FoodSource.MEALIE to "Linzensoep",
        )
        assertThat(items[0].kcal).isEqualTo(150.0)
        assertThat(items[1].amount).isEqualTo(80.0)
        assertThat(items[1].per100?.kcal).isEqualTo(250.0)
        assertThat(items[1].brand).isEqualTo("Bakker")
        assertThat(items[2].recipeId).isEqualTo("r-soup")
        assertThat(service.recent(TEST_USER, 2)).hasSize(2)
        assertThat(service.recent(OTHER_USER, 20)).isEmpty()
    }

    private fun off(slot: FoodSlot) =
        EntryCommand(date = day, slot = slot, source = FoodSource.OFF, productCode = "8710400000000", amount = 50.0, unit = FoodUnit.GRAM)

    @Test
    fun `recent items carry the meals they were logged in, in day order`() {
        repository.saveProducts(listOf(product()), clock.instant())
        add(off(FoodSlot.SNACK))
        add(off(FoodSlot.DINNER))
        add(off(FoodSlot.BREAKFAST))
        add(off(FoodSlot.DINNER))
        add(quick(100.0, name = "Reep"))

        val items = service.recent(TEST_USER, 20)

        assertThat(items.map { it.name }).containsExactly("Reep", "Volkoren brood")
        assertThat(items[0].slots.toList()).containsExactly(FoodSlot.SNACK)
        assertThat(items[1].slots.toList()).describedAs("distinct, BREAKFAST, LUNCH, DINNER, SNACK").containsExactly(FoodSlot.BREAKFAST, FoodSlot.DINNER, FoodSlot.SNACK)
    }

    /** Oldest first: Reep at LUNCH, Koek, Thee, then Reep at SNACK, so that with limit 2 the oldest Reep entry lies after the 2nd distinct item. */
    private fun reepKoekThee() {
        add(quick(100.0, name = "Reep").copy(slot = FoodSlot.LUNCH))
        add(quick(50.0, name = "Koek").copy(slot = FoodSlot.BREAKFAST))
        add(quick(20.0, name = "Thee"))
        add(quick(150.0, name = "Reep"))
    }

    @Test
    fun `an item's meals count every scanned entry of it, also after the limit-th item`() {
        reepKoekThee()

        val items = service.recent(TEST_USER, 2)

        assertThat(items.map { it.name }).containsExactly("Reep", "Thee")
        assertThat(items[0].slots.toList()).describedAs("the LUNCH entry lies beyond the 2nd item").containsExactly(FoodSlot.LUNCH, FoodSlot.SNACK)
        assertThat(items[1].slots.toList()).containsExactly(FoodSlot.SNACK)
    }

    @Test
    fun `the meals change neither which items are listed nor their order nor the limit`() {
        reepKoekThee()

        assertThat(service.recent(TEST_USER, 20).map { it.name }).containsExactly("Reep", "Thee", "Koek")
        assertThat(service.recent(TEST_USER, 2).map { it.name }).containsExactly("Reep", "Thee")
        assertThat(service.recent(TEST_USER, 1).map { it.name }).containsExactly("Reep")
        assertThat(service.recent(TEST_USER, 1).single().kcal).describedAs("the newest entry's values").isEqualTo(150.0)
        assertThat(service.recent(TEST_USER, 20).single { it.name == "Koek" }.slots.toList()).containsExactly(FoodSlot.BREAKFAST)
    }

    @Test
    fun `a planned entry gives its meal to its Mealie item and a fixed-meal entry gives none`() {
        planned.meals[TEST_USER] = mutableListOf(meal())
        profiles.rows[TEST_USER] = dev.opencoach.core.planner.CoachProfile(
            fixedMeals = listOf(
                dev.opencoach.core.planner.FixedMeal(
                    "fm1", MealSlot.LUNCH, "Boterham", java.time.DayOfWeek.entries,
                    listOf(dev.opencoach.core.food.EstimatedItem("Brood", 2.0, FoodUnit.SERVING, 200.0, 8.0, 30.0, 4.0)),
                ),
            ),
        )
        add(EntryCommand(date = day, source = FoodSource.PLANNED, fixedMealId = "fm1"))
        add(EntryCommand(date = day, slot = FoodSlot.BREAKFAST, source = FoodSource.MEALIE, recipeId = "r-soup", servings = 1.0))
        add(EntryCommand(date = day, source = FoodSource.PLANNED, plannedMealId = 40))
        add(EntryCommand(date = day, source = FoodSource.PLANNED, fixedMealId = "fm1"))

        val items = service.recent(TEST_USER, 20)

        assertThat(items.map { it.source }).containsExactly(FoodSource.MEALIE)
        assertThat(items.single().slots.toList()).describedAs("the planned DINNER and the MEALIE BREAKFAST, not the fixed LUNCH").containsExactly(FoodSlot.BREAKFAST, FoodSlot.DINNER)
    }

    @Test
    fun `recipes are filtered by a part of the name, any case, at most 20, from the cache only`() {
        assertThat(service.recipes(TEST_USER, "").map { it.id }).containsExactly("r-soup", "r-curry")
        assertThat(service.recipes(TEST_USER, "LINZ").map { it.id }).containsExactly("r-soup")
        assertThat(service.recipes(TEST_USER, "zzz")).isEmpty()
        recipes.recipes = (1..30).map { MealieRecipe("r$it", null, "Soep $it", emptyList(), 100.0) }
        assertThat(service.recipes(TEST_USER, "soep")).hasSize(20)
        assertThat(source.calls).isEmpty()
    }

    // ----------------------------------------------------------------------------------------------- previewUpdate (ADR 0025 A11, A13)

    /** The preview of [command] equals what [update] then stores, field for field, and the preview itself stores nothing. */
    private fun assertPreviewEqualsUpdate(id: Long, command: EntryCommand) {
        val before = service.entry(TEST_USER, id)!!

        val preview = service.previewUpdate(TEST_USER, id, command)

        assertThat(service.entry(TEST_USER, id)).describedAs("the preview stores nothing").isEqualTo(before)
        val stored = service.update(TEST_USER, id, command)
        assertThat(listOf(preview.date, preview.slot, preview.name, preview.amount, preview.unit, preview.kcal, preview.proteinG, preview.carbsG, preview.fatG))
            .isEqualTo(listOf(stored.date, stored.slot, stored.name, stored.amount, stored.unit, stored.kcal, stored.proteinG, stored.carbsG, stored.fatG))
        assertThat(stored).describedAs("something changed").isNotEqualTo(before)
    }

    @Test
    fun `the preview of an edit equals the update that follows, for a MEALIE, a PLANNED, a fixed meal, an OFF, a QUICK and an ESTIMATE entry`() {
        planned.meals[TEST_USER] = mutableListOf(meal())
        repository.saveProducts(listOf(product()), clock.instant())
        profiles.rows[TEST_USER] = dev.opencoach.core.planner.CoachProfile(
            fixedMeals = listOf(
                dev.opencoach.core.planner.FixedMeal(
                    "fm1", MealSlot.LUNCH, "Boterham", java.time.DayOfWeek.entries,
                    listOf(dev.opencoach.core.food.EstimatedItem("Brood", 2.0, FoodUnit.SERVING, 200.0, 8.0, 30.0, 4.0)),
                ),
            ),
        )
        val mealie = add(EntryCommand(date = day, slot = FoodSlot.LUNCH, source = FoodSource.MEALIE, recipeId = "r-soup", servings = 1.0))
        val plannedEntry = add(EntryCommand(date = day, source = FoodSource.PLANNED, plannedMealId = 40))
        val fixed = add(EntryCommand(date = day, source = FoodSource.PLANNED, fixedMealId = "fm1"))
        val off = add(EntryCommand(date = day, slot = FoodSlot.LUNCH, source = FoodSource.OFF, productCode = "8710400000000", amount = 100.0, unit = FoodUnit.GRAM))
        val quick = add(quick(100.0, name = "Reep"))
        val estimate = add(EntryCommand(date = day, slot = FoodSlot.LUNCH, source = FoodSource.ESTIMATE, name = "Brood", amount = 2.0, unit = FoodUnit.SERVING, kcal = 320.0, proteinG = 16.0, carbsG = 38.0, fatG = 10.0))

        assertPreviewEqualsUpdate(mealie.id, EntryCommand(amount = 2.0, slot = FoodSlot.DINNER))
        assertPreviewEqualsUpdate(plannedEntry.id, EntryCommand(amount = 3.0))
        assertPreviewEqualsUpdate(fixed.id, EntryCommand(amount = 2.0, slot = FoodSlot.SNACK))
        assertPreviewEqualsUpdate(off.id, EntryCommand(amount = 40.0, kcal = 5.0))
        assertPreviewEqualsUpdate(quick.id, EntryCommand(kcal = 87.0, proteinG = 5.0, carbsG = 10.0, fatG = 3.0))
        assertPreviewEqualsUpdate(estimate.id, EntryCommand(amount = 1.0, kcal = 160.0, proteinG = 8.0, carbsG = 19.0, fatG = 5.0))
    }

    @Test
    fun `the preview refuses what the update refuses and stores nothing`() {
        val estimate = add(EntryCommand(date = day, slot = FoodSlot.LUNCH, source = FoodSource.ESTIMATE, name = "Brood", amount = 2.0, unit = FoodUnit.SERVING, kcal = 320.0))

        assertThatThrownBy { service.previewUpdate(TEST_USER, estimate.id, EntryCommand(kcal = 9000.0)) }.isInstanceOf(InvalidNutritionException::class.java)
        assertThatThrownBy { service.previewUpdate(OTHER_USER, estimate.id, EntryCommand(kcal = 10.0)) }.isInstanceOf(FoodEntryNotFoundException::class.java)
        assertThat(service.entry(TEST_USER, estimate.id)).isEqualTo(estimate)
    }
}
