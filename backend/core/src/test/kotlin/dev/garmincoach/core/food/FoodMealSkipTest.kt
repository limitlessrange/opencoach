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
import dev.garmincoach.core.port.MealieRecipe
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneOffset

/** ADR 0022 F35 (rules 1 and 3): "Niet gegeten" through the food service, with in-memory fakes. */
class FoodMealSkipTest {
    private val day = LocalDate.parse("2026-11-30") // a Monday
    private val clock = clockAt(day)
    private val repository = FakeFoodRepository()
    private val planned = FakePlannedMeals()
    private val profiles = FakeProfiles()
    private val soup = MealieRecipe("r-soup", "soup", "Linzensoep", emptyList(), 420.0, 22.0, 55.0, 10.0)
    private val service = FoodService(
        repository, planned, FakeRecipes(listOf(soup)), FoodProductService(repository, FakeProductSource(), clock), clock, ZoneOffset.UTC, profiles,
    )

    private fun meal(id: Long = 40, slot: MealSlot = MealSlot.DINNER) = PlanMeal(id, day, slot, "r-soup", "Linzensoep", 420.0, 2)

    private fun fixedBreakfast() = FixedMeal("fm-1", MealSlot.BREAKFAST, "Boterham", listOf(DayOfWeek.MONDAY), emptyList())

    private fun skippedOf(userId: dev.garmincoach.core.model.UserId = TEST_USER) = service.day(userId, day).plannedMeals.map { (it.plannedMealId ?: it.fixedMealId) to it.skipped }

    @Test
    fun `a skipped plan meal reads skipped and not logged, and putting it back removes the skip`() {
        planned.meals[TEST_USER] = mutableListOf(meal())

        service.setSkipped(TEST_USER, day, MealRef.Planned(40), true)
        val skipped = service.day(TEST_USER, day).plannedMeals.single()
        assertThat(skipped.skipped).isTrue()
        assertThat(skipped.logged).isFalse()

        service.setSkipped(TEST_USER, day, MealRef.Planned(40), false)
        assertThat(service.day(TEST_USER, day).plannedMeals.single().skipped).isFalse()
    }

    @Test
    fun `skipping twice keeps one skip and putting back without a skip is fine`() {
        planned.meals[TEST_USER] = mutableListOf(meal())

        service.setSkipped(TEST_USER, day, MealRef.Planned(40), false)
        service.setSkipped(TEST_USER, day, MealRef.Planned(40), true)
        service.setSkipped(TEST_USER, day, MealRef.Planned(40), true)
        assertThat(repository.mealSkips(TEST_USER, day).plannedMealIds).containsExactly(40L)

        service.setSkipped(TEST_USER, day, MealRef.Planned(40), false)
        assertThat(skippedOf()).containsExactly(40L to false)
    }

    @Test
    fun `a logged meal is never skipped even with a stored skip`() {
        planned.meals[TEST_USER] = mutableListOf(meal())
        service.setSkipped(TEST_USER, day, MealRef.Planned(40), true)

        service.add(TEST_USER, EntryCommand(date = day, source = FoodSource.PLANNED, plannedMealId = 40))

        val view = service.day(TEST_USER, day).plannedMeals.single()
        assertThat(view.logged).isTrue()
        assertThat(view.skipped).isFalse()
        assertThat(repository.mealSkips(TEST_USER, day).plannedMealIds).describedAs("the stored skip stays").containsExactly(40L)
    }

    @Test
    fun `a meal that is not on that day of this user is MEAL_NOT_FOUND and nothing is written`() {
        planned.meals[TEST_USER] = mutableListOf(meal())
        planned.meals[OTHER_USER] = mutableListOf(meal(id = 99))

        assertThatThrownBy { service.setSkipped(TEST_USER, day, MealRef.Planned(41), true) }.isInstanceOf(MealNotFoundException::class.java)
        assertThatThrownBy { service.setSkipped(TEST_USER, day, MealRef.Planned(99), true) }.isInstanceOf(MealNotFoundException::class.java)
        assertThatThrownBy { service.setSkipped(TEST_USER, day.plusDays(1), MealRef.Planned(40), true) }.isInstanceOf(MealNotFoundException::class.java)
        assertThatThrownBy { service.setSkipped(TEST_USER, day, MealRef.Fixed("nope"), true) }.isInstanceOf(MealNotFoundException::class.java)
        assertThat(repository.mealSkips(TEST_USER, day)).isEqualTo(MealSkips())
        assertThat(repository.mealSkips(OTHER_USER, day)).isEqualTo(MealSkips())
    }

    @Test
    fun `a skip is the user's own`() {
        planned.meals[TEST_USER] = mutableListOf(meal())
        planned.meals[OTHER_USER] = mutableListOf(meal())

        service.setSkipped(TEST_USER, day, MealRef.Planned(40), true)

        assertThat(skippedOf(OTHER_USER)).containsExactly(40L to false)
    }

    @Test
    fun `a fixed meal is skipped by its fixedMealId`() {
        profiles.rows[TEST_USER] = CoachProfile(fixedMeals = listOf(fixedBreakfast()))

        service.setSkipped(TEST_USER, day, MealRef.Fixed("fm-1"), true)
        assertThat(service.day(TEST_USER, day).plannedMeals.single().skipped).isTrue()

        service.setSkipped(TEST_USER, day, MealRef.Fixed("fm-1"), false)
        assertThat(service.day(TEST_USER, day).plannedMeals.single().skipped).isFalse()
    }
}
