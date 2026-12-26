package dev.opencoach.core.planner

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.food.EstimatedItem
import dev.opencoach.core.food.FakeFoodRepository
import dev.opencoach.core.food.FakePlannedMeals
import dev.opencoach.core.food.FakeProductSource
import dev.opencoach.core.food.FixedMeal
import dev.opencoach.core.food.FixedMeals
import dev.opencoach.core.food.FoodProductService
import dev.opencoach.core.food.FoodService
import dev.opencoach.core.food.FoodSlot
import dev.opencoach.core.food.FoodSource
import dev.opencoach.core.food.FoodUnit
import dev.opencoach.core.food.NewFoodEntry
import dev.opencoach.core.plan.FallbackReason
import dev.opencoach.core.plan.MealSlot
import dev.opencoach.core.plan.PlanMeal
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.profile.CoachProfileService
import dev.opencoach.core.profile.InvalidProfileException
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.DayOfWeek

/** ADR 0022 F15 (fixed meals) in core: the profile rules, planner guardrail M1, the fallback and the week view. */
class FixedMealsTest {
    private val bread = EstimatedItem("Brood met kaas", 2.0, FoodUnit.SERVING, 320.0, 16.0, 38.0, 10.0)
    private val milk = EstimatedItem("Melk", 200.0, FoodUnit.MILLILITRE, 92.0, 6.0, 9.0, 3.0)
    private val everyDay = DayOfWeek.entries.toList()

    private fun meal(
        slot: MealSlot = MealSlot.BREAKFAST,
        days: List<DayOfWeek> = everyDay,
        id: String = "m-$slot-${days.firstOrNull()}",
        items: List<EstimatedItem> = listOf(bread, milk),
        name: String = "Ontbijt",
    ) = FixedMeal(id, slot, name, days, items)

    private fun invalid(profile: CoachProfile) {
        assertThatThrownBy { profile.validated() }.isInstanceOf(InvalidProfileException::class.java).matches { (it as InvalidProfileException).field == "fixedMeals" }
    }

    // ----------------------------------------------------------------------------------------------- the profile rules (F15.1, F15.2)

    @Test
    fun `a profile with valid fixed meals passes and the meal sums its items, protein unknown when any item does not know it`() {
        val m = meal()
        assertThat(CoachProfile(fixedMeals = listOf(m)).validated().fixedMeals).containsExactly(m)
        assertThat(m).matches { it.kcal == 412.0 && it.proteinG == 22.0 && it.carbsG == 47.0 && it.fatG == 13.0 }
        val coffee = EstimatedItem("Koffie", 200.0, FoodUnit.MILLILITRE, 2.0, null, null, null)
        assertThat(meal(items = listOf(bread, coffee))).matches { it.kcal == 322.0 && it.proteinG == null }
    }

    @Test
    fun `more than 10 fixed meals, two in one slot and weekday, a bad item or name, no weekday or no item is invalid with field fixedMeals`() {
        val slots = MealSlot.entries
        val eleven = (0 until 11).map { meal(slot = slots[it % 4], days = listOf(DayOfWeek.entries[it % 7]), id = "id$it") }
        invalid(CoachProfile(fixedMeals = eleven.take(10) + eleven.last().copy(id = "x", slot = MealSlot.LUNCH, weekdays = listOf(DayOfWeek.SUNDAY))))
        invalid(CoachProfile(fixedMeals = listOf(meal(days = listOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY), id = "a"), meal(days = listOf(DayOfWeek.TUESDAY), id = "b"))))
        invalid(CoachProfile(fixedMeals = listOf(meal(items = listOf(bread.copy(kcal = 9000.0))))))
        invalid(CoachProfile(fixedMeals = listOf(meal(items = emptyList()))))
        invalid(CoachProfile(fixedMeals = listOf(meal(items = List(11) { bread }))))
        invalid(CoachProfile(fixedMeals = listOf(meal(days = emptyList()))))
        invalid(CoachProfile(fixedMeals = listOf(meal(days = listOf(DayOfWeek.MONDAY, DayOfWeek.MONDAY)))))
        invalid(CoachProfile(fixedMeals = listOf(meal(name = " "))))
        invalid(CoachProfile(fixedMeals = listOf(meal(name = "x".repeat(121)))))
        invalid(CoachProfile(fixedMeals = listOf(meal(id = "same"), meal(slot = MealSlot.LUNCH, id = "same"))))
    }

    @Test
    fun `ten fixed meals, one per slot and weekday, are valid and the same slot on other weekdays too`() {
        val ten = listOf(
            meal(MealSlot.BREAKFAST, listOf(DayOfWeek.MONDAY), "a"), meal(MealSlot.BREAKFAST, listOf(DayOfWeek.TUESDAY), "b"),
            meal(MealSlot.LUNCH, everyDay, "c"), meal(MealSlot.DINNER, listOf(DayOfWeek.FRIDAY), "d"), meal(MealSlot.SNACK, everyDay, "e"),
        ) + listOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.SATURDAY).map { meal(MealSlot.DINNER, listOf(it), "g$it") }
        assertThat(ten).hasSize(10)
        assertThat(CoachProfile(fixedMeals = ten).validated()).isNotNull()
    }

    @Test
    fun `saving a profile gives a meal sent without an id one, keeps a given id, and the list stays as saved`() {
        val w = PlannerWorld()
        val service = service(w, FakeFoodRepository())

        val saved = service.save(TEST_USER, CoachProfile(fixedMeals = listOf(meal(id = ""), meal(MealSlot.LUNCH, id = "keep-me"))))

        assertThat(saved.fixedMeals.map { it.id }).hasSize(2).doesNotContain("")
        assertThat(saved.fixedMeals[1].id).isEqualTo("keep-me")
        assertThat(saved.fixedMeals[0].id).isNotEqualTo(saved.fixedMeals[1].id)
        assertThat(w.profiles.rows.getValue(TEST_USER).fixedMeals).isEqualTo(saved.fixedMeals)
    }

    @Test
    fun `an invalid list is refused by the service and nothing is stored`() {
        val w = PlannerWorld()
        w.profiles.rows[TEST_USER] = CoachProfile(notes = "oud")

        assertThatThrownBy { service(w, FakeFoodRepository()).save(TEST_USER, CoachProfile(fixedMeals = listOf(meal(items = emptyList())))) }
            .isInstanceOf(InvalidProfileException::class.java)

        assertThat(w.profiles.rows.getValue(TEST_USER)).matches { it.notes == "oud" && it.fixedMeals.isEmpty() }
    }

    private fun service(w: PlannerWorld, food: FakeFoodRepository) = CoachProfileService(
        w.profiles, w.clock,
        FoodService(food, FakePlannedMeals(), FakeRecipes(emptyList()), FoodProductService(food, FakeProductSource(), w.clock), w.clock, ZONE, w.profiles),
        ZONE,
    )

    private fun breakfastEntry(food: FakeFoodRepository, date: java.time.LocalDate) = food.insert(
        TEST_USER, NewFoodEntry(date, FoodSlot.BREAKFAST, FoodSource.QUICK, "Brood", 1.0, FoodUnit.SERVING, 200.0, null, null, null, null, null, null), java.time.Instant.EPOCH,
    )

    // ----------------------------------------------------------------------------------------------- madeFrom (F15.4)

    @Test
    fun `a new fixed meal saved when today's slot already holds entries and today is a weekday of it gets madeFrom today, ignoring what the client sent`() {
        val w = PlannerWorld(clock = clockAt(day(0), "09:00")) // a Monday
        val food = FakeFoodRepository().also { breakfastEntry(it, day(0)) }

        val saved = service(w, food).save(TEST_USER, CoachProfile(fixedMeals = listOf(meal(days = listOf(DayOfWeek.MONDAY), id = "").copy(madeFrom = day(3)))))

        assertThat(saved.fixedMeals.single().madeFrom).isEqualTo(day(0))
        assertThat(saved.fixedMeals.single().since).isEqualTo(day(0))
    }

    @Test
    fun `since is the sync-zone today for a new meal and kept for an existing one, whatever the client sends`() {
        val w = PlannerWorld(clock = clockAt(day(0), "09:00"))
        val service = service(w, FakeFoodRepository())

        val first = service.save(TEST_USER, CoachProfile(fixedMeals = listOf(meal(id = "a").copy(since = day(-30)))))
        w.clock.now = instantAt(day(2), "09:00")
        val second = service.save(TEST_USER, CoachProfile(fixedMeals = first.fixedMeals.map { it.copy(since = day(2)) } + meal(MealSlot.LUNCH, id = "b")))

        assertThat(first.fixedMeals.single().since).isEqualTo(day(0))
        assertThat(second.fixedMeals.map { it.since }).containsExactly(day(0), day(2))
    }

    @Test
    fun `adding a meal takes only the overlapping days from another meal of the same slot and removes it when none are left`() {
        val old = meal(days = listOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY), id = "old")
        val other = meal(MealSlot.LUNCH, listOf(DayOfWeek.MONDAY), "lunch")

        val partly = FixedMeals.with(listOf(old, other), meal(days = listOf(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY), id = "new"))
        val fully = FixedMeals.with(listOf(old), meal(days = listOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY), id = "new"))

        assertThat(partly.map { it.id to it.weekdays }).containsExactly(
            "old" to listOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY), "lunch" to listOf(DayOfWeek.MONDAY), "new" to listOf(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY),
        )
        assertThat(fully.map { it.id }).containsExactly("new")
        assertThat(FixedMeals.validate(partly)).isTrue()
    }

    @Test
    fun `the week view shows the real plan meal and no fixed meal on days before since`() {
        val w = PlannerWorld(clock = clockAt(day(1), "08:00"))
        w.enable(CoachProfile(mealSlots = listOf(MealSlot.DINNER), fixedMeals = listOf(meal(MealSlot.DINNER, everyDay, "dinner").copy(since = day(3)))))
        val id = w.plans.createGenerating(TEST_USER, WEEK, w.clock.now)!!
        w.plans.complete(TEST_USER, id, content(meals = listOf(soupOnTuesdayDinner, soupOnTuesdayDinner.copy(date = day(4)))), w.clock.now)
        w.plans.accept(TEST_USER, id, w.clock.now)

        val v = w.view.week(TEST_USER, WEEK)

        assertThat(v.days[1].fixedMeals).isEmpty()
        assertThat(v.days[1].meals.map { it.date }).containsExactly(day(1))
        assertThat(v.days[4].fixedMeals.map { it.fixedMealId }).containsExactly("dinner")
        assertThat(v.days[4].meals).isEmpty()
    }

    @Test
    fun `no madeFrom without entries in the slot, on a day outside its weekdays, and an existing meal keeps the stored value whatever is sent`() {
        val w = PlannerWorld(clock = clockAt(day(0), "09:00"))
        val food = FakeFoodRepository()
        val service = service(w, food)

        val empty = service.save(TEST_USER, CoachProfile(fixedMeals = listOf(meal(MealSlot.LUNCH, id = "a"))))
        breakfastEntry(food, day(0))
        val otherDay = service.save(TEST_USER, CoachProfile(fixedMeals = listOf(meal(MealSlot.LUNCH, id = "a"), meal(MealSlot.BREAKFAST, listOf(DayOfWeek.WEDNESDAY), "b"))))
        val stamped = service.save(TEST_USER, CoachProfile(fixedMeals = otherDay.fixedMeals + meal(MealSlot.BREAKFAST, listOf(DayOfWeek.MONDAY), "c")))
        val kept = service.save(TEST_USER, CoachProfile(fixedMeals = stamped.fixedMeals.map { it.copy(madeFrom = day(5)) }))

        assertThat(empty.fixedMeals.single().madeFrom).isNull()
        assertThat(otherDay.fixedMeals.map { it.madeFrom }).describedAs("a is not new, b is new but not for Monday").containsExactly(null, null)
        assertThat(stamped.fixedMeals.map { it.madeFrom }).containsExactly(null, null, day(0))
        assertThat(kept.fixedMeals.map { it.madeFrom }).describedAs("sent values for existing ids are ignored").containsExactly(null, null, day(0))
    }

    // ----------------------------------------------------------------------------------------------- the planner (F15.3)

    private val soupOnTuesdayDinner = PlanMeal(date = day(1), slot = MealSlot.DINNER, recipeId = "r-soup", recipeName = "Linzensoep", kcalPerServing = 420.0, servings = 2)

    @Test
    fun `a recipe in a slot a fixed meal fills on that weekday breaks M1 and the fixer drops it, other weekdays and slots stay`() {
        val fixedDinner = meal(MealSlot.DINNER, listOf(DayOfWeek.TUESDAY), "dinner")
        val g = guard(profile = CoachProfile(mealSlots = listOf(MealSlot.DINNER, MealSlot.LUNCH), fixedMeals = listOf(fixedDinner)))
        val wednesday = soupOnTuesdayDinner.copy(date = day(2))
        val lunch = soupOnTuesdayDinner.copy(slot = MealSlot.LUNCH)
        val plan = content(meals = listOf(soupOnTuesdayDinner, wednesday, lunch))

        val violations = Guardrails.check(plan, g)

        assertThat(violations.map { it.id }).containsExactly("M1")
        assertThat(violations.single().message).contains(day(1).toString()).contains("fixed meal")
        val repaired = PlanFixer.fix(plan, g)
        assertThat(repaired.meals).containsExactly(wednesday, lunch)
        assertThat(Guardrails.check(repaired, g)).isEmpty()
    }

    @Test
    fun `without a fixed meal the same plan is valid`() {
        val g = guard(profile = CoachProfile(mealSlots = listOf(MealSlot.DINNER)))

        assertThat(Guardrails.check(content(meals = listOf(soupOnTuesdayDinner)), g)).isEmpty()
    }

    @Test
    fun `the fallback plans no meal at all, so none in a fixed slot, and the model sees the fixed meals and the rule`() {
        val profile = CoachProfile(mealSlots = listOf(MealSlot.DINNER), fixedMeals = listOf(meal(MealSlot.DINNER, everyDay, "d")))
        val g = guard(profile = profile)
        val ctx = CoachContext("UTC", signals(), g, emptyList(), emptyList(), WeightFacts(null, null, null, null), g.recipes.values.toList())

        assertThat(FallbackPlanner.plan(ctx, FallbackReason.OFF).meals).isEmpty()
        assertThat(ctx.toJson()).contains("\"fixedMeals\":[{\"name\":\"Ontbijt\",\"slot\":\"DINNER\"").contains("\"kcal\":412")
        assertThat(PlannerPrompts.rules(g).first { it.startsWith("M1") }).contains("fixedMeals")
    }

    // ----------------------------------------------------------------------------------------------- the week view (F15.5)

    @Test
    fun `the week view lists the fixed meals of each weekday and hides plan meals of those slots`() {
        val w = PlannerWorld(clock = clockAt(day(1), "08:00"))
        w.enable(CoachProfile(mealSlots = listOf(MealSlot.DINNER, MealSlot.LUNCH), fixedMeals = listOf(meal(MealSlot.DINNER, listOf(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY), "dinner"), meal(MealSlot.BREAKFAST, listOf(DayOfWeek.MONDAY), "bf"))))
        val id = w.plans.createGenerating(TEST_USER, WEEK, w.clock.now)!!
        val wednesday = soupOnTuesdayDinner.copy(date = day(2))
        val tuesdayLunch = soupOnTuesdayDinner.copy(slot = MealSlot.LUNCH)
        w.plans.complete(TEST_USER, id, content(meals = listOf(soupOnTuesdayDinner, wednesday, tuesdayLunch)), w.clock.now)
        w.plans.accept(TEST_USER, id, w.clock.now)

        val v = w.view.week(TEST_USER, WEEK)

        assertThat(v.days[0].fixedMeals.map { it.fixedMealId to it.slot }).containsExactly("bf" to MealSlot.BREAKFAST)
        assertThat(v.days[1].fixedMeals.map { it.fixedMealId }).containsExactly("dinner")
        assertThat(v.days[1].fixedMeals.single()).matches { it.name == "Ontbijt" && it.kcal == 412.0 }
        assertThat(v.days[1].meals.map { it.slot }).describedAs("the plan's Tuesday dinner is hidden, the lunch stays").containsExactly(MealSlot.LUNCH)
        assertThat(v.days[2].fixedMeals).isEmpty()
        assertThat(v.days[2].meals.map { it.date }).containsExactly(day(2))
        assertThat(v.days[3].fixedMeals.map { it.fixedMealId }).containsExactly("dinner")
    }
}
