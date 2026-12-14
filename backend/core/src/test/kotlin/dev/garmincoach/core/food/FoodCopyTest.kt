package dev.garmincoach.core.food

import dev.garmincoach.core.OTHER_USER
import dev.garmincoach.core.TEST_USER
import dev.garmincoach.core.planner.CoachProfile
import dev.garmincoach.core.planner.FakeProfiles
import dev.garmincoach.core.planner.FakeRecipes
import dev.garmincoach.core.planner.FixedMeal
import dev.garmincoach.core.planner.clockAt
import dev.garmincoach.core.port.MealSlot
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneOffset

/** ADR 0022 F20.1 and F20.2: "Ook vandaag", the copy rule of one slot. */
class FoodCopyTest {
    private val today = LocalDate.parse("2026-11-30")
    private val yesterday = today.minusDays(1)
    private val clock = clockAt(today)
    private val repository = FakeFoodRepository()
    private val profiles = FakeProfiles()
    private val portionMemory = FakePortionMemory()
    private val service = FoodService(
        repository, FakePlannedMeals(), FakeRecipes(emptyList()), FoodProductService(repository, FakeProductSource(), clock), clock, ZoneOffset.UTC, profiles,
        FoodPortions(portionMemory),
    )
    private var nextId = 100L

    private fun seed(
        source: FoodSource, name: String = "Item", date: LocalDate = yesterday, slot: FoodSlot = FoodSlot.BREAKFAST, user: dev.garmincoach.core.model.UserId = TEST_USER,
        build: FoodEntry.() -> FoodEntry = { this },
    ): FoodEntry =
        FoodEntry(nextId++, date, slot, source, name, 1.0, FoodUnit.SERVING, 210.5, 12.3, null, 4.4, null, null, null, false, false).build().also { repository.seed(user, it) }

    private fun copy(date: LocalDate = today, from: LocalDate = yesterday, slot: FoodSlot = FoodSlot.BREAKFAST) = service.copySlot(TEST_USER, date, from, slot)

    @Test
    fun `an OFF entry keeps its product, amount, portion and the stored numbers exactly`() {
        seed(FoodSource.OFF) { copy(amount = 120.0, unit = FoodUnit.GRAM, productCode = "8712345678901", kcal = 333.3, portionName = "plakje", portionCount = 4.0, portionNutrition = PortionNutrition(83.3, 3.0, null, 1.1)) }

        val created = copy().single()

        assertThat(created).matches {
            it.source == FoodSource.OFF && it.date == today && it.slot == FoodSlot.BREAKFAST && it.productCode == "8712345678901" &&
                it.amount == 120.0 && it.unit == FoodUnit.GRAM && it.kcal == 333.3 && it.proteinG == 12.3 && it.carbsG == null && it.fatG == 4.4 &&
                it.portionName == "plakje" && it.portionCount == 4.0 && it.portionNutrition == PortionNutrition(83.3, 3.0, null, 1.1) && it.plannedMealId == null
        }
    }

    @Test
    fun `an ESTIMATE entry and a QUICK entry keep name, amount, unit, portion and count`() {
        seed(FoodSource.ESTIMATE, "Boterham") { copy(amount = 70.0, unit = FoodUnit.GRAM, portionName = "plak", portionCount = 2.0, portionNutrition = PortionNutrition(105.2, null, null, null)) }
        seed(FoodSource.QUICK, "Koffie") { copy(amount = 1.0, kcal = 12.0, portionName = "kop", portionCount = 3.0) }

        val created = copy()

        assertThat(created.map { it.source }).containsExactly(FoodSource.ESTIMATE, FoodSource.QUICK)
        assertThat(created.map { it.name }).containsExactly("Boterham", "Koffie")
        assertThat(created[0]).matches { it.amount == 70.0 && it.unit == FoodUnit.GRAM && it.portionName == "plak" && it.portionCount == 2.0 && it.kcal == 210.5 }
        assertThat(created[1]).matches { it.portionName == "kop" && it.portionCount == 3.0 && it.kcal == 12.0 }
    }

    @Test
    fun `an OWN entry is copied with its snapshot`() {
        val snapshot = OwnSnapshot(FoodUnit.GRAM, "Huismerk", Per100(400.0, 10.0, 60.0, 14.0, null))
        seed(FoodSource.OWN, "Mijn granola") { copy(amount = 50.0, unit = FoodUnit.GRAM, kcal = 200.0, proteinG = 5.0, carbsG = 30.0, fatG = 7.0, ownProductId = 7, ownSnapshot = snapshot) }
        seed(FoodSource.OWN, "Van een weggegooid product") { copy(amount = 30.0, unit = FoodUnit.GRAM, kcal = 120.0, ownProductId = null, ownSnapshot = snapshot) }

        val created = copy()

        // Stored nutrition, snapshot and link as stored (possibly null), no recompute.
        assertThat(created.map { it.source }).containsOnly(FoodSource.OWN)
        assertThat(created.map { it.ownProductId }).containsExactly(7L, null)
        assertThat(created.map { it.ownSnapshot }).containsOnly(snapshot)
        assertThat(created[0]).matches { it.name == "Mijn granola" && it.kcal == 200.0 && it.proteinG == 5.0 && it.carbsG == 30.0 && it.fatG == 7.0 && it.amount == 50.0 && it.date == today }
        assertThat(created[1].kcal).isEqualTo(120.0)
        assertThat(repository.entries(TEST_USER, today).map { it.ownSnapshot }).containsOnly(snapshot)
    }

    @Test
    fun `a copy keeps alcohol`() {
        seed(FoodSource.ESTIMATE, "Pils") { copy(amount = 500.0, unit = FoodUnit.MILLILITRE, kcal = 215.0, proteinG = 2.5, carbsG = 18.0, fatG = 0.0, alcoholG = 19.7, portionName = "glas", portionCount = 2.0, portionNutrition = PortionNutrition(107.5, 1.25, 9.0, 0.0, 9.85)) }

        val created = copy().single()

        assertThat(created.alcoholG).isEqualTo(19.7)
        assertThat(created.portionNutrition?.alcoholG).isEqualTo(9.85)
        assertThat(repository.entries(TEST_USER, today).single().alcoholG).isEqualTo(19.7)
    }

    @Test
    fun `a MEALIE entry keeps its recipe and servings`() {
        seed(FoodSource.MEALIE, "Linzensoep") { copy(amount = 1.5, recipeId = "r-soup", kcal = 630.0) }

        assertThat(copy().single()).matches { it.source == FoodSource.MEALIE && it.recipeId == "r-soup" && it.amount == 1.5 && it.kcal == 630.0 && it.fixedMealId == null }
    }

    @Test
    fun `a PLANNED entry becomes MEALIE with the same recipe and servings, linked to no plan`() {
        seed(FoodSource.PLANNED, "Curry") { copy(amount = 2.0, recipeId = "r-curry", plannedMealId = 77L, kcal = 800.0) }

        assertThat(copy().single()).matches { it.source == FoodSource.MEALIE && it.recipeId == "r-curry" && it.amount == 2.0 && it.plannedMealId == null && it.kcal == 800.0 }
    }

    @Test
    fun `a fixed-meal entry keeps its fixed meal while it exists`() {
        profiles.rows[TEST_USER] = CoachProfile(fixedMeals = listOf(FixedMeal("fm-1", MealSlot.BREAKFAST, "Boterham met kaas", listOf(DayOfWeek.MONDAY), emptyList())))
        seed(FoodSource.PLANNED, "Boterham met kaas") { copy(fixedMealId = "fm-1", kcal = 412.0) }

        assertThat(copy().single()).matches { it.source == FoodSource.PLANNED && it.fixedMealId == "fm-1" && it.kcal == 412.0 && it.recipeId == null }
    }

    @Test
    fun `a fixed-meal entry whose fixed meal is gone becomes QUICK with its name and nutrition`() {
        profiles.rows[TEST_USER] = CoachProfile(fixedMeals = emptyList())
        seed(FoodSource.PLANNED, "Boterham met kaas") { copy(fixedMealId = "fm-gone", kcal = 412.0, carbsG = 40.0) }

        assertThat(copy().single()).matches {
            it.source == FoodSource.QUICK && it.fixedMealId == null && it.name == "Boterham met kaas" && it.kcal == 412.0 && it.carbsG == 40.0 && it.amount == 1.0 && it.unit == FoodUnit.SERVING
        }
    }

    @Test
    fun `a copy that falls back to QUICK drops the micros, QUICK has none (ADR 0041 V8)`() {
        val micros = Micros(mapOf(Micro.CALCIUM to 240.0))
        profiles.rows[TEST_USER] = CoachProfile(fixedMeals = emptyList())
        seed(FoodSource.PLANNED, "Boterham met kaas") { copy(fixedMealId = "fm-gone", kcal = 412.0, micros = micros) }
        seed(FoodSource.PLANNED, "Restjes", slot = FoodSlot.LUNCH) { copy(recipeId = null, fixedMealId = null, plannedMealId = 77L, kcal = 530.0, micros = micros) }

        assertThat(copy().single()).matches { it.source == FoodSource.QUICK && it.micros == null }
        assertThat(copy(slot = FoodSlot.LUNCH).single()).matches { it.source == FoodSource.QUICK && it.micros == null }
    }

    @Test
    fun `row 12 - a copy keeps the stored NOVA group and source for every source, also an unknown one`() {
        val nova = Nova(4, NovaSource.USER)
        seed(FoodSource.OFF, "Cola", slot = FoodSlot.LUNCH) { copy(productCode = "8710400000000", nova = Nova(4, NovaSource.OFF)) }
        seed(FoodSource.ESTIMATE, "Chips", slot = FoodSlot.LUNCH) { copy(nova = nova) }
        seed(FoodSource.QUICK, "Koek", slot = FoodSlot.LUNCH) { copy(nova = Nova(2, NovaSource.ESTIMATE)) }
        seed(FoodSource.MEALIE, "Soep", slot = FoodSlot.LUNCH) { copy(recipeId = "r-soup", nova = Nova(1, NovaSource.USER)) }
        seed(FoodSource.OWN, "Eigen", slot = FoodSlot.LUNCH) { copy(ownProductId = 7, ownSnapshot = OwnSnapshot(FoodUnit.GRAM, null, Per100(400.0, 10.0, 60.0, 14.0, null)), nova = nova) }
        seed(FoodSource.ESTIMATE, "Onbekend", slot = FoodSlot.LUNCH)

        val created = copy(slot = FoodSlot.LUNCH)

        assertThat(created.map { it.name to it.nova }).containsExactly(
            "Cola" to Nova(4, NovaSource.OFF), "Chips" to nova, "Koek" to Nova(2, NovaSource.ESTIMATE), "Soep" to Nova(1, NovaSource.USER), "Eigen" to nova, "Onbekend" to null,
        )
        assertThat(repository.entries(TEST_USER, today).map { it.nova }).containsExactlyElementsOf(created.map { it.nova })
    }

    @Test
    fun `row 12 - the QUICK fallback of a gone fixed meal and of a recipe-less planned entry keeps the NOVA group`() {
        profiles.rows[TEST_USER] = CoachProfile(fixedMeals = emptyList())
        seed(FoodSource.PLANNED, "Boterham met kaas") { copy(fixedMealId = "fm-gone", kcal = 412.0, nova = Nova(3, NovaSource.ESTIMATE)) }
        seed(FoodSource.PLANNED, "Restjes", slot = FoodSlot.LUNCH) { copy(recipeId = null, fixedMealId = null, plannedMealId = 77L, kcal = 530.0, nova = Nova(1, NovaSource.USER)) }

        assertThat(copy().single()).matches { it.source == FoodSource.QUICK && it.nova == Nova(3, NovaSource.ESTIMATE) }
        assertThat(copy(slot = FoodSlot.LUNCH).single()).matches { it.source == FoodSource.QUICK && it.nova == Nova(1, NovaSource.USER) }
    }

    @Test
    fun `a PLANNED entry without a recipe becomes QUICK with its name and nutrition`() {
        seed(FoodSource.PLANNED, "Restjes") { copy(amount = 2.0, recipeId = null, fixedMealId = null, plannedMealId = 77L, kcal = 530.0, proteinG = 31.0) }

        assertThat(copy().single()).matches {
            it.source == FoodSource.QUICK && it.name == "Restjes" && it.kcal == 530.0 && it.proteinG == 31.0 && it.recipeId == null &&
                it.fixedMealId == null && it.plannedMealId == null && it.amount == 1.0 && it.unit == FoodUnit.SERVING
        }
    }

    @Test
    fun `a copy takes the user's copy lock before it looks at the target slot`() {
        seed(FoodSource.QUICK, "Yesterday")

        copy()

        assertThat(repository.copyLocks).containsExactly(TEST_USER)
    }

    @Test
    fun `GARMIN, hidden and invalid entries are never copied and only the asked slot is`() {
        seed(FoodSource.GARMIN, "Garmin item")
        seed(FoodSource.QUICK, "Hidden") { copy(hidden = true) }
        seed(FoodSource.QUICK, "Invalid") { copy(invalid = true) }
        seed(FoodSource.QUICK, "Lunch item", slot = FoodSlot.LUNCH)
        seed(FoodSource.QUICK, "Day before", date = yesterday.minusDays(1))
        seed(FoodSource.QUICK, "Kept")

        assertThat(copy().map { it.name }).containsExactly("Kept")
    }

    @Test
    fun `a copy does not teach the portion memory and the copies are listed on the target day`() {
        seed(FoodSource.ESTIMATE, "Boterham") { copy(amount = 70.0, unit = FoodUnit.GRAM, portionName = "plak", portionCount = 2.0) }

        copy()

        assertThat(portionMemory.amountOf(TEST_USER, "boterham", "plak")).isNull()
        assertThat(service.day(TEST_USER, today).entries.map { it.name }).containsExactly("Boterham")
    }

    @Test
    fun `a counted entry in the target slot is COPY_STALE and nothing is written`() {
        seed(FoodSource.QUICK, "Yesterday")
        seed(FoodSource.QUICK, "Already", date = today)

        assertThatThrownBy { copy() }.isInstanceOf(CopyStaleException::class.java)
        assertThat(repository.entries(TEST_USER, today).map { it.name }).containsExactly("Already")
    }

    @Test
    fun `a hidden or invalid entry in the target slot does not block the copy, another slot neither`() {
        seed(FoodSource.QUICK, "Yesterday")
        seed(FoodSource.GARMIN, "Hidden garmin", date = today) { copy(hidden = true) }
        seed(FoodSource.QUICK, "Lunch", date = today, slot = FoodSlot.LUNCH)

        assertThat(copy().map { it.name }).containsExactly("Yesterday")
    }

    @Test
    fun `a source slot with nothing to copy is COPY_STALE`() {
        seed(FoodSource.GARMIN, "Garmin only")
        seed(FoodSource.QUICK, "Hidden") { copy(hidden = true) }

        assertThatThrownBy { copy() }.isInstanceOf(CopyStaleException::class.java)
        assertThatThrownBy { copy(slot = FoodSlot.DINNER) }.isInstanceOf(CopyStaleException::class.java)
    }

    @Test
    fun `a future target day is an invalid date`() {
        seed(FoodSource.QUICK, "Yesterday")

        assertThatThrownBy { copy(date = today.plusDays(1), from = today) }.isInstanceOf(InvalidCopyDateException::class.java)
        assertThat(repository.entries(TEST_USER, today.plusDays(1))).isEmpty()
    }

    @Test
    fun `a source day that is not before the target is an invalid date`() {
        seed(FoodSource.QUICK, "Today", date = today)

        assertThatThrownBy { copy(from = today) }.isInstanceOf(InvalidCopyDateException::class.java)
        assertThatThrownBy { copy(from = today.plusDays(1)) }.isInstanceOf(InvalidCopyDateException::class.java)
    }

    @Test
    fun `an earlier past day can be filled from the day before it`() {
        val older = yesterday.minusDays(1)
        seed(FoodSource.QUICK, "Older", date = older.minusDays(1))

        assertThat(copy(date = older, from = older.minusDays(1)).single()).matches { it.date == older && it.name == "Older" }
    }

    @Test
    fun `another user's entries are never a source and their day never blocks the copy`() {
        seed(FoodSource.QUICK, "Theirs", user = OTHER_USER)
        seed(FoodSource.QUICK, "Mine")
        seed(FoodSource.QUICK, "Theirs today", date = today, user = OTHER_USER)

        assertThat(copy().map { it.name }).containsExactly("Mine")
        assertThat(repository.entries(OTHER_USER, today).map { it.name }).containsExactly("Theirs today")
    }
}
