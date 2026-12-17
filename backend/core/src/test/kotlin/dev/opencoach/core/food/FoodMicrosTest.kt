package dev.opencoach.core.food

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.planner.CoachProfile
import dev.opencoach.core.planner.FakeProfiles
import dev.opencoach.core.planner.FakeRecipes
import dev.opencoach.core.planner.FixedMeal
import dev.opencoach.core.planner.clockAt
import dev.opencoach.core.port.MealSlot
import dev.opencoach.core.port.MealieRecipe
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneOffset

/** ADR 0041 sections 3 and 6 and rulings V8, V15 through the food service: where an entry's micros come from, and how an edit or a copy treats them. */
class FoodMicrosTest {
    private val day = LocalDate.parse("2026-11-30") // a Monday
    private val clock = clockAt(day)
    private val repository = FakeFoodRepository()
    private val profiles = FakeProfiles()
    private val memory = FakePortionMemory()
    private val recipes = FakeRecipes(listOf(MealieRecipe("r-soup", "soup", "Linzensoep", emptyList(), 420.0, 22.0, 55.0, 10.0)))
    private val service = FoodService(
        repository, FakePlannedMeals(), recipes, FoodProductService(repository, FakeProductSource(), clock), clock, ZoneOffset.UTC, profiles, FoodPortions(memory),
    )

    private fun micros(vararg pairs: Pair<Micro, Double>) = Micros(mapOf(*pairs))

    private val vitaminC = micros(Micro.VITAMIN_C to 40.0, Micro.IRON to 2.0)

    private fun estimate(micros: Micros? = vitaminC, amount: Double = 100.0, unit: FoodUnit = FoodUnit.GRAM, extra: EntryCommand.() -> EntryCommand = { this }) =
        service.add(
            TEST_USER,
            EntryCommand(
                date = day, slot = FoodSlot.LUNCH, source = FoodSource.ESTIMATE, name = "Appel", amount = amount, unit = unit, kcal = 52.0, proteinG = 0.3, carbsG = 14.0, fatG = 0.2,
                micros = micros,
            ).extra(),
        )

    // ------------------------------------------------------------------------------------------------ where micros come from

    @Test
    fun `an ESTIMATE entry keeps the client's micros and drops the values that are not plausible`() {
        val entry = estimate(micros(Micro.VITAMIN_C to 40.0, Micro.IRON to 5000.0, Micro.SALT to 0.0))

        assertThat(entry.micros).isEqualTo(micros(Micro.VITAMIN_C to 40.0, Micro.SALT to 0.0))
        assertThat(service.day(TEST_USER, day).entries.single().micros).isEqualTo(entry.micros)
    }

    @Test
    fun `an ESTIMATE entry whose micros are all implausible stores none`() {
        assertThat(estimate(micros(Micro.IRON to 5000.0)).micros).isNull()
    }

    @Test
    fun `QUICK and MEALIE entries have no micros even when the client sends some`() {
        val quick = service.add(TEST_USER, EntryCommand(date = day, slot = FoodSlot.SNACK, source = FoodSource.QUICK, name = "Snack", kcal = 100.0, micros = vitaminC))
        val mealie = service.add(TEST_USER, EntryCommand(date = day, slot = FoodSlot.DINNER, source = FoodSource.MEALIE, recipeId = "r-soup", micros = vitaminC))

        assertThat(quick.micros).isNull()
        assertThat(mealie.micros).isNull()
    }

    @Test
    fun `an OFF entry gets the server-computed micros of the cached product, never the client's`() {
        val label = micros(Micro.CALCIUM to 120.0, Micro.SALT to 0.4)
        repository.saveProducts(listOf(product().let { it.copy(per100 = it.per100.copy(micros = label)) }), clock.instant())

        val entry = service.add(
            TEST_USER,
            EntryCommand(date = day, slot = FoodSlot.LUNCH, source = FoodSource.OFF, productCode = "8710400000000", amount = 150.0, unit = FoodUnit.GRAM, micros = micros(Micro.IRON to 9.0)),
        )

        assertThat(entry.micros).isEqualTo(micros(Micro.CALCIUM to 180.0, Micro.SALT to 0.6))
    }

    @Test
    fun `an OFF product without label micros gives an entry with none, and a serving is converted to grams first`() {
        repository.saveProducts(listOf(product(code = "8710400000001")), clock.instant())
        repository.saveProducts(listOf(product().let { it.copy(per100 = it.per100.copy(micros = micros(Micro.FIBRE to 6.0))) }), clock.instant())

        val plain = service.add(TEST_USER, EntryCommand(date = day, slot = FoodSlot.LUNCH, source = FoodSource.OFF, productCode = "8710400000001", amount = 100.0, unit = FoodUnit.GRAM, micros = vitaminC))
        val serving = service.add(TEST_USER, EntryCommand(date = day, slot = FoodSlot.LUNCH, source = FoodSource.OFF, productCode = "8710400000000", amount = 2.0, unit = FoodUnit.SERVING))

        assertThat(plain.micros).isNull()
        assertThat(serving.micros).describedAs("2 servings of 35 g = 70 g of 6 g fibre per 100 g").isEqualTo(micros(Micro.FIBRE to 4.2))
    }

    // ------------------------------------------------------------------------------------------------ filling in what is logged (V18)

    private val apple = EstimatedItem("appél", 100.0, FoodUnit.GRAM, 52.0, 0.3, 14.0, 0.2, micros = vitaminC)

    private fun fill(vararg items: EstimatedItem, date: LocalDate = day) = service.fillMicros(TEST_USER, date, MealSlot.LUNCH, items.toList())

    private fun stored(id: Long) = service.day(TEST_USER, day).entries.single { it.id == id }

    @Test
    fun `filling gives a logged item the micros of its amount and changes nothing else`() {
        val entry = estimate(micros = null, amount = 150.0)
        assertThat(service.canFillMicros(TEST_USER, day, MealSlot.LUNCH, listOf(apple))).isTrue()

        assertThat(fill(apple)).isEqualTo(1)

        assertThat(stored(entry.id)).isEqualTo(entry.copy(micros = micros(Micro.VITAMIN_C to 60.0, Micro.IRON to 3.0)))
        assertThat(repository.lockedReads).contains(entry.id)
        assertThat(service.canFillMicros(TEST_USER, day, MealSlot.LUNCH, listOf(apple))).describedAs("nothing is left to fill in").isFalse()
        assertThat(fill(apple)).isZero()
    }

    @Test
    fun `filling reaches the entries of a fixed meal that was logged before it had micros`() {
        profiles.rows[TEST_USER] = CoachProfile(fixedMeals = listOf(FixedMeal("m1", MealSlot.LUNCH, "Lunch", DayOfWeek.entries, listOf(apple.copy(micros = null)))))
        val entry = service.add(TEST_USER, EntryCommand(date = day, slot = FoodSlot.LUNCH, source = FoodSource.PLANNED, fixedMealId = "m1"))

        assertThat(fill(apple)).isEqualTo(1)

        assertThat(stored(entry.id)).isEqualTo(entry.copy(micros = vitaminC))
    }

    @Test
    fun `filling leaves known micros, another slot, name, unit or day, and entries of another source alone`() {
        estimate(micros(Micro.ZINC to 1.0))
        estimate(null) { copy(slot = FoodSlot.DINNER) }
        estimate(null) { copy(name = "Appeltaart") }
        estimate(null, amount = 1.0, unit = FoodUnit.SERVING)
        estimate(null) { copy(date = day.minusDays(1)) }
        service.add(TEST_USER, EntryCommand(date = day, slot = FoodSlot.LUNCH, source = FoodSource.QUICK, name = "Appel", kcal = 52.0))
        repository.saveProducts(listOf(product().copy(name = "Appel")), clock.instant())
        service.add(TEST_USER, EntryCommand(date = day, slot = FoodSlot.LUNCH, source = FoodSource.OFF, productCode = "8710400000000", amount = 100.0, unit = FoodUnit.GRAM))
        val before = service.day(TEST_USER, day).entries + service.day(TEST_USER, day.minusDays(1)).entries

        assertThat(service.canFillMicros(TEST_USER, day, MealSlot.LUNCH, listOf(apple))).isFalse()
        assertThat(fill(apple)).isZero()

        assertThat(service.day(TEST_USER, day).entries + service.day(TEST_USER, day.minusDays(1)).entries).isEqualTo(before)
    }

    @Test
    fun `an item without micros fills nothing in`() {
        estimate(null)

        assertThat(service.canFillMicros(TEST_USER, day, MealSlot.LUNCH, listOf(apple.copy(micros = null)))).isFalse()
        assertThat(fill(apple.copy(micros = null))).isZero()
    }

    @Test
    fun `a counted portion keeps the filled micros when the count changes later`() {
        val entry = estimate(null, amount = 100.0) { copy(portion = PortionSize.of("stuk", 50.0, FoodUnit.GRAM), count = 2.0) }
        fill(apple)

        val changed = service.update(TEST_USER, entry.id, EntryCommand(count = 3.0))

        assertThat(changed.micros).isEqualTo(micros(Micro.VITAMIN_C to 60.0, Micro.IRON to 3.0))
    }

    // ------------------------------------------------------------------------------------------------ PATCH

    @Test
    fun `a PATCH ignores the micros in the body`() {
        val entry = estimate()

        val patched = service.update(TEST_USER, entry.id, EntryCommand(slot = FoodSlot.DINNER, micros = micros(Micro.ZINC to 9.0)))

        assertThat(patched.micros).isEqualTo(vitaminC)
    }

    @Test
    fun `a new amount with new nutrition in the same unit scales the micros by new over old`() {
        val entry = estimate()

        val patched = service.update(TEST_USER, entry.id, EntryCommand(amount = 150.0, kcal = 78.0, proteinG = 0.5, carbsG = 21.0, fatG = 0.3))

        assertThat(patched.amount).isEqualTo(150.0)
        assertThat(patched.micros).isEqualTo(micros(Micro.VITAMIN_C to 60.0, Micro.IRON to 3.0))
    }

    @Test
    fun `a new amount that keeps the stored kcal keeps the stored micros, micros follow the kcal (V8)`() {
        val entry = estimate()

        val patched = service.update(TEST_USER, entry.id, EntryCommand(amount = 150.0))

        assertThat(patched.amount).isEqualTo(150.0)
        assertThat(patched.kcal).isEqualTo(52.0)
        assertThat(patched.micros).isEqualTo(entry.micros)
    }

    @Test
    fun `a unit change clears the micros`() {
        val entry = estimate()

        val patched = service.update(TEST_USER, entry.id, EntryCommand(amount = 1.0, unit = FoodUnit.SERVING))

        assertThat(patched.unit).isEqualTo(FoodUnit.SERVING)
        assertThat(patched.micros).isNull()
    }

    @Test
    fun `a body with nutrition but no new amount keeps the stored micros`() {
        val entry = estimate()

        val patched = service.update(TEST_USER, entry.id, EntryCommand(kcal = 60.0, proteinG = 0.4, carbsG = 14.0, fatG = 0.2))

        assertThat(patched.kcal).isEqualTo(60.0)
        assertThat(patched.micros).isEqualTo(vitaminC)
    }

    @Test
    fun `a count edit scales the micros from the portion and returns to the original when the count comes back`() {
        val plak = PortionSize("plakje", 10.0, null)
        val entry = estimate(micros = micros(Micro.VITAMIN_B3 to 2.0), amount = 40.0, extra = { copy(kcal = 44.0, proteinG = 8.8, carbsG = 0.4, fatG = 0.8, portion = plak, count = 4.0, amount = null, unit = null) })
        assertThat(entry.micros).isEqualTo(micros(Micro.VITAMIN_B3 to 2.0))
        assertThat(entry.portionNutrition?.micros).describedAs("ONE portion").isEqualTo(micros(Micro.VITAMIN_B3 to 0.5))

        val more = service.update(TEST_USER, entry.id, EntryCommand(count = 7.0))
        assertThat(more.amount).isEqualTo(70.0)
        assertThat(more.micros).isEqualTo(micros(Micro.VITAMIN_B3 to 3.5))

        val back = service.update(TEST_USER, entry.id, EntryCommand(count = 4.0))
        assertThat(back.micros).isEqualTo(micros(Micro.VITAMIN_B3 to 2.0))
        assertThat(back.portionNutrition?.micros).isEqualTo(micros(Micro.VITAMIN_B3 to 0.5))
    }

    @Test
    fun `a PATCH of an OFF entry recomputes the micros from the product for the new amount`() {
        repository.saveProducts(listOf(product().let { it.copy(per100 = it.per100.copy(micros = micros(Micro.CALCIUM to 120.0))) }), clock.instant())
        val entry = service.add(TEST_USER, EntryCommand(date = day, slot = FoodSlot.LUNCH, source = FoodSource.OFF, productCode = "8710400000000", amount = 100.0, unit = FoodUnit.GRAM))

        val patched = service.update(TEST_USER, entry.id, EntryCommand(amount = 50.0, micros = micros(Micro.IRON to 9.0)))

        assertThat(patched.micros).isEqualTo(micros(Micro.CALCIUM to 60.0))
    }

    @Test
    fun `previewing an edit shows the scaled micros without storing them`() {
        val entry = estimate()

        val preview = service.previewUpdate(TEST_USER, entry.id, EntryCommand(amount = 200.0, kcal = 104.0, proteinG = 0.6, carbsG = 28.0, fatG = 0.4))

        assertThat(preview.micros).isEqualTo(micros(Micro.VITAMIN_C to 80.0, Micro.IRON to 4.0))
        assertThat(service.entry(TEST_USER, entry.id)?.micros).isEqualTo(vitaminC)
    }

    // ------------------------------------------------------------------------------------------------ fixed meals (V15)

    private val yoghurt = EstimatedItem("Yoghurt", 200.0, FoodUnit.GRAM, 120.0, 8.0, 10.0, 5.0, micros = micros(Micro.CALCIUM to 240.0, Micro.VITAMIN_B12 to 0.8))
    private val bread = EstimatedItem("Brood", 70.0, FoodUnit.GRAM, 170.0, 7.0, 30.0, 2.0) // none known
    private val meal = FixedMeal("fm-1", MealSlot.BREAKFAST, "Ontbijt", listOf(DayOfWeek.MONDAY), listOf(yoghurt, bread))

    @Test
    fun `logging a fixed meal copies each item's micros into its entry and an item without has none`() {
        profiles.rows[TEST_USER] = CoachProfile(fixedMeals = listOf(meal))

        val entries = service.addAll(TEST_USER, EntryCommand(date = day, source = FoodSource.PLANNED, fixedMealId = "fm-1", micros = vitaminC))

        assertThat(entries.map { it.name to it.micros }).containsExactly("Yoghurt" to yoghurt.micros, "Brood" to null)
    }

    @Test
    fun `an out-of-bound micros value stored on a fixed meal item is dropped when it is logged`() {
        profiles.rows[TEST_USER] = CoachProfile(fixedMeals = listOf(meal.copy(items = listOf(yoghurt.copy(micros = micros(Micro.CALCIUM to 240.0, Micro.ZINC to 9999.0))))))

        val entry = service.addAll(TEST_USER, EntryCommand(date = day, source = FoodSource.PLANNED, fixedMealId = "fm-1")).single()

        assertThat(entry.micros).isEqualTo(micros(Micro.CALCIUM to 240.0))
    }

    @Test
    fun `a fixed meal item entry scales its micros when its amount is edited`() {
        profiles.rows[TEST_USER] = CoachProfile(fixedMeals = listOf(meal))
        val line = service.addAll(TEST_USER, EntryCommand(date = day, source = FoodSource.PLANNED, fixedMealId = "fm-1")).first()

        val half = service.update(TEST_USER, line.id, EntryCommand(amount = 100.0))

        assertThat(half.micros).isEqualTo(micros(Micro.CALCIUM to 120.0, Micro.VITAMIN_B12 to 0.4))
        assertThat(half.fixedMealId).isEqualTo("fm-1")
    }

    @Test
    fun `fixed meal micros are no part of its validity`() {
        val withBadMicros = meal.copy(items = listOf(yoghurt.copy(micros = micros(Micro.ZINC to 99999.0))))

        assertThat(dev.opencoach.core.planner.FixedMeals.validate(listOf(withBadMicros))).isTrue()
        assertThat(dev.opencoach.core.planner.FixedMeals.validate(listOf(meal))).isTrue()
    }

    // ------------------------------------------------------------------------------------------------ copy (V8) and recent

    @Test
    fun `a copy keeps the stored micros as they are`() {
        val yesterday = day.minusDays(1)
        val source = service.add(
            TEST_USER,
            EntryCommand(date = yesterday, slot = FoodSlot.LUNCH, source = FoodSource.ESTIMATE, name = "Appel", amount = 100.0, unit = FoodUnit.GRAM, kcal = 52.0, micros = vitaminC),
        )

        val copied = service.copySlot(TEST_USER, day, yesterday, FoodSlot.LUNCH).single()

        assertThat(copied.id).isNotEqualTo(source.id)
        assertThat(copied.micros).isEqualTo(vitaminC)
    }

    @Test
    fun `a recent item carries the micros of its amount`() {
        estimate()

        assertThat(service.recent(TEST_USER, 5).single().micros).isEqualTo(vitaminC)
    }

    // ------------------------------------------------------------------------------------------------ the day

    @Test
    fun `the day sums the micros of the counted entries and says how many know them`() {
        estimate(micros(Micro.VITAMIN_C to 40.0))
        estimate(micros(Micro.VITAMIN_C to 20.0, Micro.IRON to 1.0))
        estimate(null)

        val micros = service.day(TEST_USER, day).intake.micros

        assertThat(micros?.counted).isEqualTo(3)
        assertThat(micros?.withAny).isEqualTo(2)
        assertThat(micros.nutrient(Micro.VITAMIN_C)).matches { it.amount == 60.0 && it.known == 2 && it.percent == 75 }
        assertThat(micros.nutrient(Micro.IRON)).matches { it.amount == 1.0 && it.known == 1 }
    }
}
