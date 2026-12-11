package dev.garmincoach.core.food

import dev.garmincoach.core.OTHER_USER
import dev.garmincoach.core.TEST_USER
import dev.garmincoach.core.planner.CoachProfile
import dev.garmincoach.core.planner.FakeProfiles
import dev.garmincoach.core.planner.FakeRecipes
import dev.garmincoach.core.planner.FixedMeal
import dev.garmincoach.core.planner.PlanMeal
import dev.garmincoach.core.planner.clockAt
import dev.garmincoach.core.port.MealSlot
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneOffset

/** ADR 0022 F15.4 and F15.6: a fixed meal on the food day and logged with one tap. 2026-11-30 is a Monday. */
class FixedMealFoodTest {
    private val monday = LocalDate.parse("2026-11-30")
    private val clock = clockAt(monday)
    private val repository = FakeFoodRepository()
    private val planned = FakePlannedMeals()
    private val profiles = FakeProfiles()
    private val service = FoodService(repository, planned, FakeRecipes(emptyList()), FoodProductService(repository, FakeProductSource(), clock), clock, ZoneOffset.UTC, profiles)

    private val bread = EstimatedItem("Brood met kaas", 2.0, FoodUnit.SERVING, 320.0, 16.0, 38.0, 10.0)
    private val milk = EstimatedItem("Melk", 200.0, FoodUnit.MILLILITRE, 92.0, 6.0, 9.0, 3.0)
    private val breakfast = FixedMeal("fm-1", MealSlot.BREAKFAST, "Boterham met kaas", listOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY), listOf(bread, milk))

    private fun store(vararg meals: FixedMeal, user: dev.garmincoach.core.model.UserId = TEST_USER) {
        profiles.rows[user] = CoachProfile(fixedMeals = meals.toList())
    }

    private fun log(id: String, date: LocalDate = monday, extra: EntryCommand.() -> EntryCommand = { this }) =
        service.add(TEST_USER, EntryCommand(date = date, source = FoodSource.PLANNED, fixedMealId = id).extra())

    @Test
    fun `a fixed meal item with alcohol logs its alcohol and a new amount scales it (ADR 0022 F27)`() {
        val pils = EstimatedItem("Pils", 500.0, FoodUnit.MILLILITRE, 215.0, 2.5, 18.0, 0.0, alcoholG = 19.7)
        store(breakfast.copy(items = listOf(bread, pils)))

        val entries = service.addAll(TEST_USER, EntryCommand(date = monday, source = FoodSource.PLANNED, fixedMealId = "fm-1"))

        assertThat(entries.map { it.alcoholG }).containsExactly(null, 19.7)
        // The line of a fixed meal is one item in its own unit: a new amount scales the alcohol with the rest.
        val fifth = service.update(TEST_USER, entries[1].id, EntryCommand(amount = 100.0, unit = FoodUnit.MILLILITRE))
        assertThat(fifth.alcoholG).isEqualTo(3.9) // 19.7 / 5 = 3.94, rounded to one decimal
        assertThat(fifth.kcal).isEqualTo(43.0)
    }

    @Test
    fun `the food day lists the fixed meal of its weekday with the summed numbers, not logged yet`() {
        store(breakfast)

        val meal = service.day(TEST_USER, monday).plannedMeals.single()

        assertThat(meal).matches {
            it.plannedMealId == null && it.fixedMealId == "fm-1" && it.slot == FoodSlot.BREAKFAST && it.recipeName == "Boterham met kaas" &&
                it.kcalPerServing == 412.0 && it.proteinPerServingG == 22.0 && !it.logged
        }
    }

    @Test
    fun `a meal made from today's entries is logged on its madeFrom day without an entry of its own, only while the slot still holds one`() {
        store(breakfast.copy(madeFrom = monday))
        val quick = repository.insert(
            TEST_USER, NewFoodEntry(monday, FoodSlot.BREAKFAST, FoodSource.QUICK, "Brood", 1.0, FoodUnit.SERVING, 200.0, null, null, null, null, null, null), clock.instant(),
        )

        assertThat(service.day(TEST_USER, monday).plannedMeals.single().logged).isTrue()
        assertThat(service.day(TEST_USER, monday.plusDays(1)).plannedMeals.single().logged).isFalse()

        service.delete(TEST_USER, quick.id)
        assertThat(service.day(TEST_USER, monday).plannedMeals.single().logged).describedAs("the entries are gone: Gegeten is back").isFalse()
    }

    @Test
    fun `a fixed meal applies only from its since date, before it the day shows the real plan meal and no fixed meal`() {
        store(breakfast.copy(slot = MealSlot.DINNER, weekdays = DayOfWeek.entries, since = monday))
        val lastWeek = monday.minusDays(7)
        planned.meals[TEST_USER] = mutableListOf(
            PlanMeal(40, lastWeek, MealSlot.DINNER, "r-soup", "Linzensoep", 420.0, 2), PlanMeal(41, monday, MealSlot.DINNER, "r-soup", "Linzensoep", 420.0, 2),
        )

        val past = service.day(TEST_USER, lastWeek).plannedMeals
        val onSince = service.day(TEST_USER, monday).plannedMeals

        assertThat(past.map { it.plannedMealId to it.fixedMealId }).containsExactly(40L to null)
        assertThat(onSince.map { it.plannedMealId to it.fixedMealId }).containsExactly(null to "fm-1")
    }

    @Test
    fun `a weekday the meal does not cover lists nothing`() {
        store(breakfast)

        assertThat(service.day(TEST_USER, monday.plusDays(2)).plannedMeals).isEmpty()
    }

    @Test
    fun `a plan meal in the slot of a fixed meal is hidden that day and stays on other days and slots`() {
        store(breakfast.copy(slot = MealSlot.DINNER))
        planned.meals[TEST_USER] = mutableListOf(
            PlanMeal(40, monday, MealSlot.DINNER, "r-soup", "Linzensoep", 420.0, 2),
            PlanMeal(41, monday, MealSlot.LUNCH, "r-curry", "Curry", 500.0, 1),
            PlanMeal(42, monday.plusDays(2), MealSlot.DINNER, "r-soup", "Linzensoep", 420.0, 2),
        )

        val onMonday = service.day(TEST_USER, monday).plannedMeals
        val onWednesday = service.day(TEST_USER, monday.plusDays(2)).plannedMeals

        assertThat(onMonday.map { it.plannedMealId to it.fixedMealId }).containsExactly(41L to null, null to "fm-1")
        assertThat(onWednesday.map { it.plannedMealId }).containsExactly(42L)
    }

    @Test
    fun `posting the fixed meal logs one entry per item in item order, the client's numbers are ignored, and the day then says logged`() {
        store(breakfast)

        val entry = log("fm-1") { copy(name = "hack", kcal = 1.0, proteinG = 999.0, amount = 7.0, unit = FoodUnit.GRAM) }

        val entries = service.day(TEST_USER, monday).entries
        assertThat(entries.map { it.name }).containsExactly("Brood met kaas", "Melk")
        assertThat(entry).describedAs("add answers with the first created entry").isEqualTo(entries.first())
        assertThat(entries[0]).matches {
            it.source == FoodSource.PLANNED && it.amount == 2.0 && it.unit == FoodUnit.SERVING && it.kcal == 320.0 && it.proteinG == 16.0 &&
                it.carbsG == 38.0 && it.fatG == 10.0 && it.fixedMealId == "fm-1" && it.slot == FoodSlot.BREAKFAST && it.plannedMealId == null && it.recipeId == null
        }
        assertThat(entries[1]).matches {
            it.source == FoodSource.PLANNED && it.amount == 200.0 && it.unit == FoodUnit.MILLILITRE && it.kcal == 92.0 && it.proteinG == 6.0 &&
                it.carbsG == 9.0 && it.fatG == 3.0 && it.fixedMealId == "fm-1"
        }
        assertThat(entries.sumOf { it.kcal ?: 0.0 }).describedAs("the day counts the meal's total once").isEqualTo(412.0)
        assertThat(service.day(TEST_USER, monday).plannedMeals.single().logged).isTrue()
        assertThat(service.day(TEST_USER, monday.plusDays(1)).plannedMeals.single().logged).describedAs("another day is not logged").isFalse()
    }

    @Test
    fun `a four item meal logs four lines and an item without macros logs that line with null macros`() {
        val items = listOf(
            EstimatedItem("Magere kwark", 300.0, FoodUnit.GRAM, 180.0, 30.0, 12.0, 1.0), EstimatedItem("Banaan", 1.0, FoodUnit.SERVING, 105.0, 1.0, 27.0, 0.4),
            EstimatedItem("Granola", 30.0, FoodUnit.GRAM, 135.0, 3.0, 20.0, 4.0), EstimatedItem("Koffie", 200.0, FoodUnit.MILLILITRE, 2.0, null, null, null),
        )
        store(breakfast.copy(items = items))

        val first = log("fm-1") { copy(slot = FoodSlot.SNACK) }

        val entries = service.day(TEST_USER, monday).entries
        assertThat(entries.map { it.name }).containsExactly("Magere kwark", "Banaan", "Granola", "Koffie")
        assertThat(entries.map { it.fixedMealId }.distinct()).containsExactly("fm-1")
        assertThat(entries.map { it.slot }.distinct()).describedAs("the slot of the post wins").containsExactly(FoodSlot.SNACK)
        assertThat(first.name).isEqualTo("Magere kwark")
        assertThat(entries[0]).matches { it.amount == 300.0 && it.unit == FoodUnit.GRAM && it.kcal == 180.0 && it.proteinG == 30.0 }
        assertThat(entries[3]).matches { it.kcal == 2.0 && it.proteinG == null && it.carbsG == null && it.fatG == null }
    }

    @Test
    fun `one item that S1 refuses writes none of the lines`() {
        store(breakfast.copy(items = listOf(bread, EstimatedItem("Kapot", 1.0, FoodUnit.SERVING, 9000.0, null, null, null))))

        assertThatThrownBy { log("fm-1") }.isInstanceOf(InvalidNutritionException::class.java)
        assertThat(repository.entries(TEST_USER, monday)).isEmpty()
    }

    @Test
    fun `a line of a fixed meal is edited in its own unit and keeps its link, scaled by the new amount`() {
        store(breakfast)
        log("fm-1")
        val milkLine = service.day(TEST_USER, monday).entries.single { it.name == "Melk" }

        val edited = service.update(TEST_USER, milkLine.id, EntryCommand(amount = 100.0))

        assertThat(edited).matches { it.amount == 100.0 && it.unit == FoodUnit.MILLILITRE && it.kcal == 46.0 && it.proteinG == 3.0 && it.fixedMealId == "fm-1" && it.name == "Melk" }
        service.delete(TEST_USER, milkLine.id)
        assertThat(service.day(TEST_USER, monday).entries.map { it.name }).containsExactly("Brood met kaas")
        assertThat(service.day(TEST_USER, monday).plannedMeals.single().logged).describedAs("one line left: still logged").isTrue()
    }

    @Test
    fun `an unknown fixed meal id is refused as an invalid source and logs nothing, also another user's`() {
        store(breakfast, user = OTHER_USER)
        store()

        assertThatThrownBy { log("fm-1") }.isInstanceOf(InvalidFoodSourceException::class.java)
        assertThatThrownBy { log("nope") }.isInstanceOf(InvalidFoodSourceException::class.java)
        assertThat(repository.entries(TEST_USER, monday)).isEmpty()
    }

    @Test
    fun `an entry logged before F21 as one serving moved to another slot or served twice keeps its per serving values and its link`() {
        store(breakfast)
        val entry = repository.insert(
            TEST_USER, NewFoodEntry(monday, FoodSlot.BREAKFAST, FoodSource.PLANNED, "Boterham met kaas", 1.0, FoodUnit.SERVING, 412.0, 22.0, 47.0, 13.0, null, null, null, "fm-1"),
            clock.instant(),
        )

        val moved = service.update(TEST_USER, entry.id, EntryCommand(slot = FoodSlot.LUNCH, servings = 2.0))

        assertThat(moved).matches { it.slot == FoodSlot.LUNCH && it.amount == 2.0 && it.kcal == 824.0 && it.fixedMealId == "fm-1" && it.source == FoodSource.PLANNED }
    }

    @Test
    fun `a fixed entry is not offered again in the recent list`() {
        store(breakfast)
        log("fm-1")

        assertThat(service.recent(TEST_USER, 20)).isEmpty()
    }
}
