package dev.garmincoach.core.food

import dev.garmincoach.core.TEST_USER
import dev.garmincoach.core.planner.CoachProfile
import dev.garmincoach.core.planner.FakeProfiles
import dev.garmincoach.core.planner.FakeRecipes
import dev.garmincoach.core.planner.FixedMeal
import dev.garmincoach.core.planner.clockAt
import dev.garmincoach.core.port.MealSlot
import dev.garmincoach.core.port.MealieRecipe
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * ADR 0042 section 5 (rows 4 to 13) and ruling N7 through the food service: where an entry's NOVA group comes from at create, and that the
 * invariant holds on every edit: NOVA describes the food, never the quantity; only the person's explicit PATCH changes it.
 */
class FoodNovaTest {
    private val day = LocalDate.parse("2026-12-14") // a Monday
    private val clock = clockAt(day)
    private val repository = FakeFoodRepository()
    private val profiles = FakeProfiles()
    private val own = FakeOwnProducts()
    private val recipes = FakeRecipes(listOf(MealieRecipe("r-soup", "soup", "Linzensoep", emptyList(), 420.0, 22.0, 55.0, 10.0)))
    private val service = FoodService(
        repository, FakePlannedMeals(), recipes, FoodProductService(repository, FakeProductSource(), clock, own), clock, ZoneOffset.UTC, profiles, FoodPortions(FakePortionMemory()), own,
    )

    private val estimated = Nova(4, NovaSource.ESTIMATE)
    private val chosen = Nova(2, NovaSource.USER)

    private fun estimate(nova: Nova? = estimated, name: String = "Cola", amount: Double = 330.0, unit: FoodUnit = FoodUnit.MILLILITRE, extra: EntryCommand.() -> EntryCommand = { this }) =
        service.add(
            TEST_USER,
            EntryCommand(date = day, slot = FoodSlot.LUNCH, source = FoodSource.ESTIMATE, name = name, amount = amount, unit = unit, kcal = 139.0, proteinG = 0.0, carbsG = 35.0, fatG = 0.0, nova = nova).extra(),
        )

    private fun cola(novaGroup: Int?) = product(code = "8710400000042", name = "Cola", kcal = 42.0, protein = 0.0, carbs = 10.6, fat = 0.0, servingG = 330.0, unit = FoodUnit.MILLILITRE, novaGroup = novaGroup)

    private fun scan(code: String = "8710400000042", client: Nova? = null, amount: Double = 330.0) =
        service.add(TEST_USER, EntryCommand(date = day, slot = FoodSlot.LUNCH, source = FoodSource.OFF, productCode = code, amount = amount, unit = FoodUnit.MILLILITRE, nova = client))

    private fun seeded(entry: FoodEntry) = entry.also { repository.seed(TEST_USER, it) }

    private fun row(id: Long, source: FoodSource, nova: Nova?, build: FoodEntry.() -> FoodEntry = { this }) =
        FoodEntry(id, day, FoodSlot.LUNCH, source, "Item", 1.0, FoodUnit.SERVING, 200.0, 10.0, 20.0, 5.0, null, null, null, false, false, nova = nova).build().let(::seeded)

    // ------------------------------------------------------------------------------------------------ create: rows 4 to 8

    @Test
    fun `row 4 - an ESTIMATE entry stores the client's group and source and the day lists it`() {
        val entry = estimate()

        assertThat(entry.nova).isEqualTo(estimated)
        assertThat(service.day(TEST_USER, day).entries.single().nova).isEqualTo(estimated)
        assertThat(estimate(nova = null, name = "Onbekend").nova).isNull()
    }

    @Test
    fun `row 5 - a QUICK entry stores the client's group and source, none stays unknown`() {
        val quick = service.add(TEST_USER, EntryCommand(date = day, slot = FoodSlot.SNACK, source = FoodSource.QUICK, name = "Koek", kcal = 80.0, nova = Nova(4, NovaSource.ESTIMATE)))
        val none = service.add(TEST_USER, EntryCommand(date = day, slot = FoodSlot.SNACK, source = FoodSource.QUICK, name = "Iets", kcal = 80.0))

        assertThat(quick.nova).isEqualTo(Nova(4, NovaSource.ESTIMATE))
        assertThat(none.nova).isNull()
    }

    @Test
    fun `row 6 - an OFF entry gets the cached product's group with source OFF and never the client's`() {
        repository.saveProducts(listOf(cola(novaGroup = 4)), clock.instant())

        assertThat(scan(client = Nova(1, NovaSource.USER)).nova).isEqualTo(Nova(4, NovaSource.OFF))
        assertThat(scan().nova).isEqualTo(Nova(4, NovaSource.OFF))
    }

    @Test
    fun `row 6 - an OFF product without a group gives an entry with none, whatever the client sent`() {
        repository.saveProducts(listOf(cola(novaGroup = null)), clock.instant())

        assertThat(scan(client = Nova(4, NovaSource.ESTIMATE)).nova).isNull()
    }

    @Test
    fun `row 7 - MEALIE and OWN entries have no group even when the client sends one`() {
        val granola = OwnProductService(own, clock).create(TEST_USER, OwnProductDraft("Granola", null, null, FoodUnit.GRAM, Per100(400.0, 10.0, 60.0, 14.0)))

        val mealie = service.add(TEST_USER, EntryCommand(date = day, slot = FoodSlot.DINNER, source = FoodSource.MEALIE, recipeId = "r-soup", nova = estimated))
        val ownEntry = service.add(TEST_USER, EntryCommand(date = day, slot = FoodSlot.DINNER, source = FoodSource.OWN, ownProductId = granola.id, amount = 50.0, unit = FoodUnit.GRAM, nova = estimated))

        assertThat(mealie.nova).isNull()
        assertThat(ownEntry.nova).isNull()
    }

    private val yoghurt = EstimatedItem("Yoghurt", 200.0, FoodUnit.GRAM, 120.0, 8.0, 10.0, 5.0, nova = Nova(1, NovaSource.USER))
    private val chips = EstimatedItem("Chips", 30.0, FoodUnit.GRAM, 160.0, 2.0, 15.0, 10.0, nova = estimated)
    private val bread = EstimatedItem("Brood", 70.0, FoodUnit.GRAM, 170.0, 7.0, 30.0, 2.0)
    private val meal = FixedMeal("fm-1", MealSlot.BREAKFAST, "Ontbijt", listOf(DayOfWeek.MONDAY), listOf(yoghurt, chips, bread))

    @Test
    fun `row 8 - logging a fixed meal copies each item's group and source as it is, whatever the client sends`() {
        profiles.rows[TEST_USER] = CoachProfile(fixedMeals = listOf(meal))

        val entries = service.addAll(TEST_USER, EntryCommand(date = day, source = FoodSource.PLANNED, fixedMealId = "fm-1", nova = Nova(3, NovaSource.USER)))

        assertThat(entries.map { it.name to it.nova }).containsExactly("Yoghurt" to Nova(1, NovaSource.USER), "Chips" to estimated, "Brood" to null)
    }

    // ------------------------------------------------------------------------------------------------ PATCH: rows 9 and 10

    @Test
    fun `row 9 - an ESTIMATE entry keeps group and source on an amount, count, unit, kcal, name, slot and date edit`() {
        val plak = PortionSize("plakje", 10.0, null)
        val entry = estimate(name = "Chips", amount = 40.0, unit = FoodUnit.GRAM, extra = { copy(portion = plak, count = 4.0, amount = null, unit = null) })
        val edits = listOf(
            EntryCommand(amount = 50.0), EntryCommand(count = 7.0), EntryCommand(amount = 1.0, unit = FoodUnit.SERVING, portion = null, count = null),
            EntryCommand(kcal = 214.0, proteinG = 1.0, carbsG = 30.0, fatG = 10.0), EntryCommand(name = "Paprikachips"), EntryCommand(slot = FoodSlot.DINNER),
            EntryCommand(date = day.minusDays(1)), EntryCommand(hidden = true),
        )

        for (edit in edits) assertThat(service.update(TEST_USER, entry.id, edit).nova).describedAs("$edit").isEqualTo(estimated)
    }

    @Test
    fun `row 9 - a QUICK entry keeps its group on a kcal and a name edit`() {
        val quick = service.add(TEST_USER, EntryCommand(date = day, slot = FoodSlot.SNACK, source = FoodSource.QUICK, name = "Koek", kcal = 80.0, nova = chosen))

        assertThat(service.update(TEST_USER, quick.id, EntryCommand(kcal = 160.0, name = "Twee koeken")).nova).isEqualTo(chosen)
    }

    @Test
    fun `row 9 - an OFF entry keeps its stored group on an amount edit and is never re-derived from the product`() {
        repository.saveProducts(listOf(cola(novaGroup = 4)), clock.instant())
        val entry = scan()
        repository.saveProducts(listOf(cola(novaGroup = 1)), clock.instant()) // OFF changed its mind since

        val patched = service.update(TEST_USER, entry.id, EntryCommand(amount = 500.0))

        assertThat(patched.amount).isEqualTo(500.0)
        assertThat(patched.nova).describedAs("stored, not the product's 1").isEqualTo(Nova(4, NovaSource.OFF))
    }

    @Test
    fun `row 9 - an OFF entry stored without a group stays unknown on an edit even when the product has one now`() {
        repository.saveProducts(listOf(cola(novaGroup = null)), clock.instant())
        val entry = scan()
        repository.saveProducts(listOf(cola(novaGroup = 4)), clock.instant())

        assertThat(service.update(TEST_USER, entry.id, EntryCommand(amount = 500.0)).nova).isNull()
    }

    @Test
    fun `row 9 - OWN, MEALIE, PLANNED and fixed-meal entries keep a group the person set when their amount is edited`() {
        val granola = OwnProductService(own, clock).create(TEST_USER, OwnProductDraft("Granola", null, null, FoodUnit.GRAM, Per100(400.0, 10.0, 60.0, 14.0)))
        val snapshot = OwnSnapshot(FoodUnit.GRAM, null, granola.per100)
        val ownEntry = row(1, FoodSource.OWN, chosen) { copy(name = "Granola", amount = 50.0, unit = FoodUnit.GRAM, ownProductId = granola.id, ownSnapshot = snapshot) }
        val mealie = row(2, FoodSource.MEALIE, chosen) { copy(name = "Linzensoep", recipeId = "r-soup", amount = 1.0) }
        val planned = row(3, FoodSource.PLANNED, chosen) { copy(name = "Restjes", amount = 1.0, kcal = 500.0) }
        profiles.rows[TEST_USER] = CoachProfile(fixedMeals = listOf(meal))
        val fixed = service.addAll(TEST_USER, EntryCommand(date = day, source = FoodSource.PLANNED, fixedMealId = "fm-1")).first()
        service.update(TEST_USER, fixed.id, EntryCommand(novaEdit = NovaEdit(3)))

        assertThat(service.update(TEST_USER, ownEntry.id, EntryCommand(amount = 80.0)).nova).isEqualTo(chosen)
        assertThat(service.update(TEST_USER, mealie.id, EntryCommand(servings = 2.0)).nova).isEqualTo(chosen)
        assertThat(service.update(TEST_USER, planned.id, EntryCommand(servings = 2.0, slot = FoodSlot.DINNER)).nova).isEqualTo(chosen)
        assertThat(service.update(TEST_USER, fixed.id, EntryCommand(amount = 100.0)).nova).isEqualTo(Nova(3, NovaSource.USER))
    }

    @Test
    fun `row 10 - a PATCH with a group sets it with source USER whatever it was`() {
        val entry = estimate()
        assertThat(service.update(TEST_USER, entry.id, EntryCommand(novaEdit = NovaEdit(1))).nova).isEqualTo(Nova(1, NovaSource.USER))
        assertThat(service.entry(TEST_USER, entry.id)?.nova).isEqualTo(Nova(1, NovaSource.USER))

        val unknown = estimate(nova = null, name = "Iets")
        assertThat(service.update(TEST_USER, unknown.id, EntryCommand(novaEdit = NovaEdit(3))).nova).isEqualTo(Nova(3, NovaSource.USER))

        repository.saveProducts(listOf(cola(novaGroup = 4)), clock.instant())
        val off = scan()
        assertThat(service.update(TEST_USER, off.id, EntryCommand(novaEdit = NovaEdit(2), amount = 500.0)).nova).describedAs("an OFF entry too, with its new amount").isEqualTo(Nova(2, NovaSource.USER))
    }

    @Test
    fun `row 10 - a PATCH with a null group clears it, an absent edit leaves it`() {
        val entry = estimate()

        assertThat(service.update(TEST_USER, entry.id, EntryCommand(name = "Cola Zero")).nova).describedAs("absent").isEqualTo(estimated)
        assertThat(service.update(TEST_USER, entry.id, EntryCommand(novaEdit = NovaEdit(null))).nova).describedAs("cleared").isNull()
        assertThat(service.entry(TEST_USER, entry.id)?.nova).isNull()
        assertThat(service.update(TEST_USER, entry.id, EntryCommand(slot = FoodSlot.DINNER)).nova).describedAs("stays cleared").isNull()
    }

    @Test
    fun `row 10 - a GARMIN entry ignores a NOVA edit, only hidden applies`() {
        val garmin = row(9, FoodSource.GARMIN, null)

        val patched = service.update(TEST_USER, garmin.id, EntryCommand(novaEdit = NovaEdit(4), hidden = true))

        assertThat(patched.nova).isNull()
        assertThat(patched.hidden).isTrue()
    }

    // ------------------------------------------------------------------------------------------------ preview, recent, day: rows 11 and 13

    @Test
    fun `row 11 - the coach edit card preview keeps the group, and shows an explicit edit without storing it`() {
        val entry = estimate()

        assertThat(service.previewUpdate(TEST_USER, entry.id, EntryCommand(amount = 500.0, kcal = 210.0, proteinG = 0.0, carbsG = 52.0, fatG = 0.0)).nova).isEqualTo(estimated)
        assertThat(service.previewUpdate(TEST_USER, entry.id, EntryCommand(novaEdit = NovaEdit(1))).nova).isEqualTo(Nova(1, NovaSource.USER))
        assertThat(service.entry(TEST_USER, entry.id)?.nova).isEqualTo(estimated)
    }

    @Test
    fun `row 13 - a recent item carries the group of its newest entry`() {
        row(1, FoodSource.ESTIMATE, Nova(1, NovaSource.ESTIMATE)) { copy(name = "Cola") }
        row(2, FoodSource.ESTIMATE, chosen) { copy(name = "Cola") }
        row(3, FoodSource.QUICK, null) { copy(name = "Iets") }

        val recent = service.recent(TEST_USER, 5).associateBy { it.name }

        assertThat(recent["Cola"]?.nova).isEqualTo(chosen)
        assertThat(recent["Iets"]?.nova).isNull()
    }

    @Test
    fun `the day block counts the stored groups of the counted entries`() {
        estimate(nova = estimated) // 139 kcal, group 4
        estimate(nova = Nova(1, NovaSource.OFF), name = "Appel", amount = 100.0, unit = FoodUnit.GRAM, extra = { copy(kcal = 56.0, carbsG = 14.0) })
        estimate(nova = null, name = "Onbekend", extra = { copy(kcal = 200.0, carbsG = 50.0) })

        val nova = service.day(TEST_USER, day).intake.nova

        assertThat(nova).isEqualTo(NovaDay(NovaDayState.PARTIAL, 3, 395.0, 195.0, 139.0, 35, 49))
    }
}
