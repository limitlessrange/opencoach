package dev.opencoach.core.food

import dev.opencoach.core.OTHER_USER
import dev.opencoach.core.TEST_USER
import dev.opencoach.core.food.port.SavedMealRepository
import dev.opencoach.core.model.UserId
import dev.opencoach.core.planner.FakeProfiles
import dev.opencoach.core.planner.FakeRecipes
import dev.opencoach.core.planner.clockAt
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** In-memory [SavedMealRepository]: per-user meals, unique names ignoring case, one id sequence for meals and one for items, like V60. */
class FakeSavedMeals : SavedMealRepository {
    private class Row(val id: Long, var name: String, var items: List<SavedMealItem>, var lastUsedAt: Instant)

    private val rows = mutableMapOf<Pair<UserId, Long>, Row>()
    private var nextMeal = 1L
    private var nextItem = 1L

    /** The users whose lock was taken, in order. */
    val locks = mutableListOf<UserId>()

    private fun Row.meal() = SavedMeal(id, name, items, lastUsedAt)

    private fun stamp(items: List<SavedMealItem>) = items.map { it.copy(id = nextItem++) }

    private fun nameTaken(userId: UserId, name: String, except: Long?) =
        rows.filterKeys { it.first == userId }.values.any { it.id != except && it.name.equals(name, ignoreCase = true) }

    override fun list(userId: UserId) =
        rows.filterKeys { it.first == userId }.values.sortedWith(compareByDescending<Row> { it.lastUsedAt }.thenByDescending { it.id }).map { it.meal() }

    override fun find(userId: UserId, id: Long, forUpdate: Boolean) = rows[userId to id]?.meal()

    override fun byName(userId: UserId, name: String) = rows.filterKeys { it.first == userId }.values.firstOrNull { it.name.equals(name, ignoreCase = true) }?.meal()

    override fun count(userId: UserId) = rows.keys.count { it.first == userId }

    override fun lock(userId: UserId) {
        locks += userId
    }

    override fun insert(userId: UserId, name: String, items: List<SavedMealItem>, now: Instant): SavedMeal {
        if (nameTaken(userId, name, null)) throw SavedMealNameTakenException()
        val row = Row(nextMeal++, name, stamp(items), now)
        rows[userId to row.id] = row
        return row.meal()
    }

    override fun replaceItems(userId: UserId, id: Long, name: String, items: List<SavedMealItem>, now: Instant): SavedMeal? {
        val row = rows[userId to id] ?: return null
        row.name = name
        row.items = stamp(items)
        row.lastUsedAt = now
        return row.meal()
    }

    override fun update(userId: UserId, id: Long, name: String, items: List<SavedMealItem>, now: Instant): SavedMeal? {
        val row = rows[userId to id] ?: return null
        if (nameTaken(userId, name, id)) throw SavedMealNameTakenException()
        row.name = name
        row.items = items // the rows keep their ids
        return row.meal()
    }

    override fun delete(userId: UserId, id: Long) = rows.remove(userId to id) != null

    override fun markUsed(userId: UserId, id: Long, now: Instant) {
        rows[userId to id]?.lastUsedAt = now
    }
}

/** ADR 0022 F36 (issue 10): "Mijn maaltijden", the rules of saving, resizing and logging a meal. */
class SavedMealsTest {
    private val today = LocalDate.parse("2026-12-16")
    private val yesterday = today.minusDays(1)
    private val clock = clockAt(today)
    private val entries = FakeFoodRepository()
    private val savedRepo = FakeSavedMeals()
    private val portionMemory = FakePortionMemory()
    private val food = FoodService(
        entries, FakePlannedMeals(), FakeRecipes(emptyList()), FoodProductService(entries, FakeProductSource(), clock), clock, ZoneOffset.UTC, FakeProfiles(),
        FoodPortions(portionMemory),
    )
    private val service = SavedMealService(savedRepo, entries, food, clock)
    private var nextId = 100L

    private fun seed(
        source: FoodSource, name: String = "Item", user: UserId = TEST_USER, date: LocalDate = yesterday, slot: FoodSlot = FoodSlot.BREAKFAST,
        build: FoodEntry.() -> FoodEntry = { this },
    ): FoodEntry =
        FoodEntry(nextId++, date, slot, source, name, 100.0, FoodUnit.GRAM, 214.0, 10.0, 30.0, 6.0, null, null, null, false, false).build().also { entries.seed(user, it) }

    private fun save(name: String, vararg e: FoodEntry, replace: Boolean = false, user: UserId = TEST_USER) =
        service.save(user, name, e.map { it.id }, replace)

    private fun log(mealId: Long, portions: Double = 1.0, date: LocalDate = today, slot: FoodSlot = FoodSlot.LUNCH) = service.log(TEST_USER, date, slot, mealId, portions)

    /** Not called `micros`: inside a `copy { }` of an entry that name is the entry's own. */
    private val sample = Micros(mapOf(Micro.FIBRE to 4.0, Micro.CALCIUM to 240.0))
    private val snapshot = OwnSnapshot(FoodUnit.GRAM, "Huismerk", Per100(400.0, 10.0, 60.0, 14.0, null))

    @Test
    fun `a saved meal keeps what each kind of entry holds`() {
        val nova = Nova(3, NovaSource.USER)
        val portionNutrition = PortionNutrition(107.0, 5.0, 15.0, 3.0, null, Micros(mapOf(Micro.CALCIUM to 120.0)))
        val off = seed(FoodSource.OFF, "Kaas") {
            copy(productCode = "8712345678901", portionName = "plakje", portionCount = 2.0, portionNutrition = portionNutrition, micros = sample, nova = Nova(2, NovaSource.OFF), alcoholG = null)
        }
        val own = seed(FoodSource.OWN, "Granola") { copy(ownProductId = 7, ownSnapshot = snapshot, micros = sample, nova = nova) }
        val estimate = seed(FoodSource.ESTIMATE, "Pils") { copy(unit = FoodUnit.MILLILITRE, alcoholG = 19.7, kcal = 215.0, micros = sample, nova = nova) }
        val quick = seed(FoodSource.QUICK, "Koffie") { copy(amount = 1.0, unit = FoodUnit.SERVING, kcal = 12.0, proteinG = null, carbsG = null, fatG = null) }
        val mealie = seed(FoodSource.MEALIE, "Soep") { copy(amount = 1.5, unit = FoodUnit.SERVING, recipeId = "r-soup", micros = sample, nova = nova) }
        val planned = seed(FoodSource.PLANNED, "Curry") { copy(amount = 2.0, unit = FoodUnit.SERVING, recipeId = "r-curry", plannedMealId = 77L, micros = sample, nova = nova) }

        val meal = save("Alles", off, own, estimate, quick, mealie, planned)

        assertThat(meal.items.map { it.source }).containsExactly(FoodSource.OFF, FoodSource.OWN, FoodSource.ESTIMATE, FoodSource.QUICK, FoodSource.MEALIE, FoodSource.MEALIE)
        assertThat(meal.items[0]).matches {
            it.name == "Kaas" && it.productCode == "8712345678901" && it.amount == 100.0 && it.unit == FoodUnit.GRAM && it.kcal == 214.0 && it.proteinG == 10.0 &&
                it.portionName == "plakje" && it.portionCount == 2.0 && it.portionNutrition == portionNutrition && it.micros == sample && it.nova == Nova(2, NovaSource.OFF)
        }
        assertThat(meal.items[1]).matches { it.ownProductId == 7L && it.ownSnapshot == snapshot && it.micros == sample && it.nova == nova && it.brand == "Huismerk" }
        assertThat(meal.items[2]).matches { it.alcoholG == 19.7 && it.unit == FoodUnit.MILLILITRE && it.kcal == 215.0 && it.micros == sample && it.nova == nova }
        assertThat(meal.items[3]).matches { it.amount == 1.0 && it.unit == FoodUnit.SERVING && it.kcal == 12.0 && it.proteinG == null }
        assertThat(meal.items[4]).matches { it.recipeId == "r-soup" && it.amount == 1.5 && it.micros == sample }
        assertThat(meal.items[5]).describedAs("a planned entry with a recipe is MEALIE").matches {
            it.source == FoodSource.MEALIE && it.recipeId == "r-curry" && it.amount == 2.0 && it.micros == sample && it.nova == nova
        }
        assertThat(service.list(TEST_USER).single().items).isEqualTo(meal.items)
    }

    @Test
    fun `a fixed meal's item is saved with its amount`() {
        val fixed = seed(FoodSource.PLANNED, "Boterham met kaas") { copy(fixedMealId = "fm-1", amount = 80.0, unit = FoodUnit.GRAM, kcal = 214.0, micros = sample, nova = Nova(3, NovaSource.ESTIMATE)) }
        val noRecipe = seed(FoodSource.PLANNED, "Restjes") { copy(recipeId = null, plannedMealId = 77L, amount = 2.0, unit = FoodUnit.SERVING) }

        val items = save("Ontbijt", fixed, noRecipe).items

        assertThat(items[0]).matches {
            it.source == FoodSource.ESTIMATE && it.name == "Boterham met kaas" && it.amount == 80.0 && it.unit == FoodUnit.GRAM && it.kcal == 214.0 && it.proteinG == 10.0 &&
                it.carbsG == 30.0 && it.fatG == 6.0 && it.micros == sample && it.nova == Nova(3, NovaSource.ESTIMATE) && it.recipeId == null && it.productCode == null
        }
        assertThat(items[1]).matches { it.source == FoodSource.ESTIMATE && it.name == "Restjes" && it.amount == 2.0 && it.unit == FoodUnit.SERVING }
        // The meal logs as it was saved, still as an ESTIMATE of the same amount (F20.2 would have made it a 1-serving QUICK).
        assertThat(log(1).first()).matches { it.source == FoodSource.ESTIMATE && it.amount == 80.0 && it.unit == FoodUnit.GRAM }
    }

    @Test
    fun `an entry that cannot be saved, an unknown id and another user's entry are MEAL_STALE and write nothing`() {
        val ok = seed(FoodSource.QUICK, "Goed")
        val garmin = seed(FoodSource.GARMIN, "Garmin")
        val hidden = seed(FoodSource.QUICK, "Verborgen") { copy(hidden = true) }
        val invalid = seed(FoodSource.QUICK, "Ongeldig") { copy(invalid = true) }
        val noKcal = seed(FoodSource.QUICK, "Zonder") { copy(kcal = null) }
        val foreign = seed(FoodSource.QUICK, "Van een ander", user = OTHER_USER)

        listOf(garmin, hidden, invalid, noKcal, foreign).forEach {
            assertThatThrownBy { save("Mijn", ok, it) }.describedAs(it.name).isInstanceOf(SavedMealStaleException::class.java)
        }
        assertThatThrownBy { service.save(TEST_USER, "Mijn", listOf(ok.id, 424242L), false) }.isInstanceOf(SavedMealStaleException::class.java)

        assertThat(service.list(TEST_USER)).isEmpty()
        assertThat(service.list(OTHER_USER)).isEmpty()
    }

    @Test
    fun `changing the day later does not change the saved meal`() {
        val e = seed(FoodSource.QUICK, "Havermout") { copy(amount = 1.0, unit = FoodUnit.SERVING) }
        val meal = save("Havermout", e)

        food.update(TEST_USER, e.id, EntryCommand(kcal = 900.0, name = "Iets anders"))
        food.delete(TEST_USER, e.id)

        assertThat(service.list(TEST_USER).single()).isEqualTo(meal)
        assertThat(log(meal.id).single()).matches { it.name == "Havermout" && it.kcal == 214.0 }
    }

    @Test
    fun `deleting or changing a saved meal never touches a logged entry`() {
        val e = seed(FoodSource.QUICK, "Havermout")
        val meal = save("Havermout", e)
        val logged = log(meal.id).single()

        service.update(TEST_USER, meal.id, "Anders", listOf(SavedMealItemEdit(meal.items.single().id)))
        service.delete(TEST_USER, meal.id)

        assertThat(entries.entry(TEST_USER, logged.id)).isEqualTo(logged)
        assertThat(entries.entry(TEST_USER, e.id)).isEqualTo(e)
    }

    @Test
    fun `half a portion halves everything but the nutrition of one portion`() {
        val portionNutrition = PortionNutrition(107.0, 5.0, 15.0, 3.0, 1.0, Micros(mapOf(Micro.CALCIUM to 120.0)))
        val e = seed(FoodSource.OFF, "Kaas") {
            copy(
                productCode = "8712345678901", alcoholG = 2.0, portionName = "plakje", portionCount = 2.0, portionNutrition = portionNutrition, micros = sample,
                nova = Nova(2, NovaSource.OFF),
            )
        }
        val meal = save("Kaas", e)

        val logged = log(meal.id, portions = 0.5).single()

        assertThat(logged).matches {
            it.amount == 50.0 && it.portionCount == 1.0 && it.kcal == 107.0 && it.proteinG == 5.0 && it.carbsG == 15.0 && it.fatG == 3.0 && it.alcoholG == 1.0 &&
                it.micros == Micros(mapOf(Micro.FIBRE to 2.0, Micro.CALCIUM to 120.0)) && it.portionNutrition == portionNutrition && it.nova == Nova(2, NovaSource.OFF) &&
                it.portionName == "plakje" && it.productCode == "8712345678901" && it.date == today && it.slot == FoodSlot.LUNCH
        }
        assertThat(logged.portion).describedAs("one plakje still weighs what it did").isEqualTo(PortionSize.of("plakje", 50.0, FoodUnit.GRAM))
        assertThat(entries.entry(TEST_USER, logged.id)).describedAs("stored").matches { it?.amount == 50.0 && it.kcal == 107.0 }
    }

    @Test
    fun `a QUICK item keeps its one serving and only its nutrition is multiplied`() {
        val e = seed(FoodSource.QUICK, "Koffie") { copy(amount = 1.0, unit = FoodUnit.SERVING, kcal = 12.0, proteinG = null, carbsG = null, fatG = null) }

        val logged = log(save("Koffie", e).id, portions = 3.0).single()

        assertThat(logged).matches { it.amount == 1.0 && it.unit == FoodUnit.SERVING && it.kcal == 36.0 && it.proteinG == null }
    }

    @Test
    fun `two portions and back does not drift`() {
        val e = seed(FoodSource.OFF, "Kaas") { copy(amount = 33.3, kcal = 107.1, proteinG = 5.3, carbsG = 15.1, fatG = 2.7, micros = Micros(mapOf(Micro.CALCIUM to 123.457))) }
        val meal = save("Kaas", e)

        val first = log(meal.id, portions = 1.0).single()
        log(meal.id, portions = 2.0)
        log(meal.id, portions = 7.0)
        val again = log(meal.id, portions = 1.0).single()

        assertThat(service.list(TEST_USER).single().items).describedAs("logging never changes the meal").isEqualTo(meal.items)
        assertThat(again).isEqualTo(first.copy(id = again.id))
        assertThat(first).matches { it.amount == 33.3 && it.kcal == 107.1 && it.proteinG == 5.3 && it.micros == Micros(mapOf(Micro.CALCIUM to 123.457)) }
    }

    @Test
    fun `a saved recipe or own product that is gone still logs`() {
        val recipe = seed(FoodSource.MEALIE, "Soep") { copy(recipeId = "r-gone", amount = 1.5, unit = FoodUnit.SERVING, kcal = 214.0) }
        val own = seed(FoodSource.OWN, "Granola") { copy(ownProductId = null, ownSnapshot = snapshot) } // the foreign key already cleared the link
        val meal = save("Rest", recipe, own)

        val logged = log(meal.id, portions = 2.0)

        assertThat(logged[0]).matches { it.source == FoodSource.MEALIE && it.recipeId == "r-gone" && it.amount == 3.0 && it.kcal == 428.0 }
        assertThat(logged[1]).matches { it.source == FoodSource.OWN && it.ownProductId == null && it.ownSnapshot == snapshot && it.amount == 200.0 }
    }

    @Test
    fun `one item over the limit logs nothing`() {
        val small = seed(FoodSource.QUICK, "Klein")
        val big = seed(FoodSource.OFF, "Groot") { copy(amount = 2000.0, kcal = 1000.0, proteinG = null, carbsG = null, fatG = null) }
        val meal = save("Beide", small, big)
        val before = entries.entries(TEST_USER, today)

        assertThatThrownBy { log(meal.id, portions = 2.0) }.isInstanceOf(InvalidNutritionException::class.java).matches { (it as InvalidNutritionException).field == NutritionField.AMOUNT }

        assertThat(entries.entries(TEST_USER, today)).isEqualTo(before).isEmpty()
        assertThat(service.list(TEST_USER).single().lastUsedAt).describedAs("not used").isEqualTo(meal.lastUsedAt)
    }

    @Test
    fun `a count above the bound of a portion logs nothing`() {
        val e = seed(FoodSource.ESTIMATE, "Plakjes") { copy(amount = 60.0, portionName = "plakje", portionCount = 60.0, portionNutrition = PortionNutrition(3.5, 0.2, 0.5, 0.1)) }
        val meal = save("Plakjes", e)

        assertThatThrownBy { log(meal.id, portions = 2.0) }.isInstanceOf(InvalidNutritionException::class.java).matches { (it as InvalidNutritionException).field == NutritionField.AMOUNT }
        assertThat(entries.entries(TEST_USER, today)).isEmpty()
    }

    @Test
    fun `portions are more than 0, at most 20 and have at most 2 decimals`() {
        val meal = save("Een", seed(FoodSource.QUICK) { copy(kcal = 100.0, proteinG = null, carbsG = null, fatG = null) })
        listOf(0.0, -1.0, 20.01, 21.0, 1.005, 0.333, Double.NaN, Double.POSITIVE_INFINITY).forEach {
            assertThatThrownBy { log(meal.id, portions = it) }.describedAs("$it").isInstanceOf(InvalidSavedMealRequestException::class.java)
        }
        listOf(0.01, 0.25, 1.5, 20.0).forEach { assertThat(log(meal.id, portions = it)).describedAs("$it").hasSize(1) }
        assertThatThrownBy { service.log(TEST_USER, today, FoodSlot.LUNCH, 999L, 0.0) }.describedAs("portions are checked before the meal").isInstanceOf(InvalidSavedMealRequestException::class.java)
        assertThatThrownBy { service.log(TEST_USER, today, FoodSlot.LUNCH, 999L, 1.0) }.isInstanceOf(SavedMealNotFoundException::class.java)
    }

    @Test
    fun `logging puts the entries on the day in item order, in a slot that may hold entries, and marks the meal used`() {
        seed(FoodSource.QUICK, "Al daar", date = today, slot = FoodSlot.LUNCH)
        val a = seed(FoodSource.QUICK, "Eerst")
        val b = seed(FoodSource.QUICK, "Tweede")
        val meal = save("Twee", b, a)
        val other = save("Andere", a)
        assertThat(service.list(TEST_USER).map { it.name }).describedAs("saving counts as using, newest first").containsExactly("Andere", "Twee")
        clock.now = clock.now.plusSeconds(3600)

        val logged = log(meal.id)

        assertThat(logged.map { it.name }).containsExactly("Tweede", "Eerst")
        assertThat(entries.entries(TEST_USER, today).map { it.name }).containsExactly("Al daar", "Tweede", "Eerst")
        assertThat(service.list(TEST_USER).map { it.id }).containsExactly(meal.id, other.id)
        assertThat(service.list(TEST_USER).first().lastUsedAt).isEqualTo(clock.instant())
    }

    @Test
    fun `logging teaches no portion`() {
        val e = seed(FoodSource.ESTIMATE, "Boterham") { copy(amount = 70.0, portionName = "plak", portionCount = 2.0, portionNutrition = PortionNutrition(107.0, 5.0, 15.0, 3.0)) }
        val meal = save("Boterham", e)

        log(meal.id, portions = 2.0)

        assertThat(portionMemory.amountOf(TEST_USER, "Boterham", "plak")).isNull()
        assertThat(portionMemory.recall(TEST_USER, listOf("Boterham", "boterham"))).isEmpty()
    }

    @Test
    fun `the same name asks before it replaces`() {
        val a = seed(FoodSource.QUICK, "A")
        val b = seed(FoodSource.QUICK, "B")
        save("Havermout", a)

        assertThatThrownBy { save("Havermout", b) }.isInstanceOf(SavedMealNameTakenException::class.java)
        assertThatThrownBy { save("  havermout ", b) }.describedAs("case-insensitive and trimmed").isInstanceOf(SavedMealNameTakenException::class.java)

        assertThat(service.list(TEST_USER).single().items.map { it.name }).containsExactly("A")
        assertThat(save("Havermout", seed(FoodSource.QUICK, "C", user = OTHER_USER), user = OTHER_USER).name).describedAs("another user's name is free").isEqualTo("Havermout")
    }

    @Test
    fun `replacing keeps the id`() {
        val a = seed(FoodSource.QUICK, "A")
        val b = seed(FoodSource.QUICK, "B")
        val c = seed(FoodSource.QUICK, "C")
        val first = save("Havermout", a)
        repeat(SavedMeals.MAX_MEALS - 1) { save("Meal $it", a) }

        val replaced = save("HAVERMOUT", b, c, replace = true)

        assertThat(replaced.id).isEqualTo(first.id)
        assertThat(replaced.name).describedAs("the new spelling").isEqualTo("HAVERMOUT")
        assertThat(replaced.items.map { it.name }).containsExactly("B", "C")
        assertThat(service.list(TEST_USER)).describedAs("no limit check on a replace").hasSize(SavedMeals.MAX_MEALS)
    }

    @Test
    fun `replace without a meal of that name creates one, and the hundred-and-first is the limit`() {
        val a = seed(FoodSource.QUICK, "A")

        assertThat(save("Nieuw", a, replace = true).name).isEqualTo("Nieuw")
        repeat(SavedMeals.MAX_MEALS - 1) { save("Meal $it", a) }

        assertThatThrownBy { save("Een te veel", a) }.isInstanceOf(SavedMealLimitException::class.java)
        assertThatThrownBy { save("Een te veel", a, replace = true) }.isInstanceOf(SavedMealLimitException::class.java)
        assertThat(service.list(TEST_USER)).hasSize(SavedMeals.MAX_MEALS)
        assertThat(save("Een te veel", seed(FoodSource.QUICK, "C", user = OTHER_USER), user = OTHER_USER).id).describedAs("the limit is per user").isNotNull()
    }

    @Test
    fun `a save takes the user's saved-meal lock first`() {
        save("Een", seed(FoodSource.QUICK))
        service.update(TEST_USER, 1, "Twee", listOf(SavedMealItemEdit(1)))
        service.delete(TEST_USER, 1)

        assertThat(savedRepo.locks).describedAs("save, update and delete each lock first, so a replace never loses its meal to a delete").containsExactly(TEST_USER, TEST_USER, TEST_USER)
    }

    @Test
    fun `one portion keeps its size when a quarter count is logged at half a portion`() {
        val e = seed(FoodSource.ESTIMATE, "Stukken") { copy(amount = 50.0, portionName = "stuk", portionCount = 0.25, portionNutrition = PortionNutrition(214.0, 10.0, 30.0, 6.0)) }
        val meal = save("Kwart", e)

        val logged = log(meal.id, 0.5).single()

        assertThat(logged.portionCount).isEqualTo(0.125)
        assertThat(logged.amount).isEqualTo(25.0)
        assertThat(logged.portion).describedAs("200 g a stuk, not 192.31").isEqualTo(meal.items.single().portion)
    }

    @Test
    fun `a size and back through the PUT loses no nutrition and no macro`() {
        val cheese = seed(FoodSource.OFF, "Kruid") { copy(amount = 15.0, kcal = 6.3, proteinG = 0.3, carbsG = 1.1, fatG = 0.1) }
        val ham = seed(FoodSource.ESTIMATE, "Plakjes") {
            copy(amount = 30.0, kcal = 71.3, proteinG = 4.0, carbsG = 9.0, fatG = 0.4, portionName = "plakje", portionCount = 3.0, portionNutrition = PortionNutrition(23.8, 1.3, 3.0, 0.1))
        }
        val meal = save("Klein", cheese, ham)
        val (c, h) = meal.items.map { it.id }

        val small = service.update(TEST_USER, meal.id, "Klein", listOf(SavedMealItemEdit(c, amount = 1.0), SavedMealItemEdit(h, portionCount = 0.5)))
        assertThat(small.items[0].kcal).isCloseTo(0.42, within(1e-9))
        val back = service.update(TEST_USER, meal.id, "Klein", listOf(SavedMealItemEdit(c, amount = 15.0), SavedMealItemEdit(h, portionCount = 3.0)))

        assertThat(back.items[0]).matches { it.kcal.isNear(6.3) && it.proteinG?.isNear(0.3) == true && it.carbsG?.isNear(1.1) == true && it.fatG?.isNear(0.1) == true }
        assertThat(back.items[1]).matches { it.kcal.isNear(71.3) && it.proteinG?.isNear(4.0) == true && it.fatG?.isNear(0.4) == true && it.amount.isNear(30.0) && it.portionCount?.isNear(3.0) == true }
    }

    private fun Double.isNear(other: Double) = kotlin.math.abs(this - other) < 1e-9

    @Test
    fun `a size change never drops a macro, but logging leaves out one that S1 does not believe`() {
        val e = seed(FoodSource.ESTIMATE, "Stuk") {
            copy(amount = 40.0, kcal = 40.0, proteinG = 4.0, carbsG = 8.0, fatG = 1.0, portionName = "stuk", portionCount = 1.0, portionNutrition = PortionNutrition(40.0, 4.0, 8.0, 1.0))
        }
        val meal = save("Macro", e)
        val id = meal.items.single().id

        val two = service.update(TEST_USER, meal.id, "Macro", listOf(SavedMealItemEdit(id, portionCount = 2.0))).items.single()
        assertThat(two).matches { it.kcal.isNear(80.0) && it.proteinG?.isNear(8.0) == true && it.carbsG?.isNear(16.0) == true && it.fatG?.isNear(2.0) == true }
        val back = service.update(TEST_USER, meal.id, "Macro", listOf(SavedMealItemEdit(id, portionCount = 1.0)))

        assertThat(back.items.single()).matches { it.proteinG?.isNear(4.0) == true && it.carbsG?.isNear(8.0) == true && it.fatG?.isNear(1.0) == true }
        assertThat(back.proteinG).describedAs("the meal's totals still know the macros").isNotNull()
        assertThat(log(meal.id, 2.0).single()).describedAs("logged at 2 portions S1 leaves the macros out").matches { it.kcal == 80.0 && it.proteinG == null && it.carbsG == null && it.fatG == null }
        assertThat(log(meal.id, 1.0).single()).describedAs("at one portion they stay").matches { it.proteinG == 4.0 }
    }

    @Test
    fun `logged micros are held to their bounds as an OFF entry's are`() {
        val e = seed(FoodSource.QUICK, "Vezel") { copy(kcal = 10.0, proteinG = null, carbsG = null, fatG = null, micros = Micros(mapOf(Micro.FIBRE to 8.0, Micro.CALCIUM to 10.0))) }
        val meal = save("Vezelrijk", e)

        val logged = log(meal.id, 20.0).single()

        assertThat(logged.micros?.values).describedAs("fibre 160 g is over its bound of 100 and is unknown, calcium stays").isEqualTo(mapOf(Micro.CALCIUM to 200.0))
    }

    @Test
    fun `an edit checks the parameters of all items before any size, and the name and the 404 before the parameters`() {
        val meal = save("Een", seed(FoodSource.OFF, "A"), seed(FoodSource.OFF, "B"))
        val (a, b) = meal.items.map { it.id }

        // a bad size on the first item and a bad parameter on the second: the parameter wins
        assertThatThrownBy { service.update(TEST_USER, meal.id, "Een", listOf(SavedMealItemEdit(a, amount = 0.0), SavedMealItemEdit(424242))) }
            .describedAs("a size of 0 and an id of another meal").isInstanceOf(InvalidSavedMealRequestException::class.java)
        assertThatThrownBy { service.update(TEST_USER, meal.id, "Een", listOf(SavedMealItemEdit(a, amount = 0.0), SavedMealItemEdit(null))) }
            .describedAs("a size of 0 and an absent id").isInstanceOf(InvalidSavedMealRequestException::class.java)
        assertThatThrownBy { service.update(TEST_USER, meal.id, "Een", listOf(SavedMealItemEdit(a, amount = 0.0), SavedMealItemEdit(b, amount = 1.0, portionCount = 1.0))) }
            .describedAs("a size of 0 and both sizes").isInstanceOf(InvalidSavedMealRequestException::class.java)
        // an absent id comes after the name and the 404
        assertThatThrownBy { service.update(TEST_USER, meal.id, "", listOf(SavedMealItemEdit(null))) }.isInstanceOf(InvalidNutritionException::class.java)
        assertThatThrownBy { service.update(TEST_USER, 999, "Een", listOf(SavedMealItemEdit(null))) }.isInstanceOf(SavedMealNotFoundException::class.java)
        assertThat(service.list(TEST_USER).single().items.map { it.amount }).describedAs("nothing was written").containsExactly(100.0, 100.0)
    }

    @Test
    fun `the checks of a save come in order - name, ids, stale, name taken, limit`() {
        val ok = seed(FoodSource.QUICK)
        val garmin = seed(FoodSource.GARMIN)
        save("Genomen", ok)

        // name first: a bad name beats bad ids
        assertThatThrownBy { service.save(TEST_USER, "   ", emptyList(), false) }.isInstanceOf(InvalidNutritionException::class.java).matches { (it as InvalidNutritionException).field == NutritionField.NAME }
        assertThatThrownBy { service.save(TEST_USER, "x".repeat(121), listOf(ok.id), false) }.isInstanceOf(InvalidNutritionException::class.java)
        assertThatThrownBy { service.save(TEST_USER, null, listOf(ok.id), false) }.isInstanceOf(InvalidNutritionException::class.java)
        // ids beat stale: no ids, 31 ids, an id twice
        assertThatThrownBy { service.save(TEST_USER, "Genomen", emptyList(), false) }.isInstanceOf(InvalidSavedMealRequestException::class.java)
        assertThatThrownBy { service.save(TEST_USER, "Genomen", null, false) }.isInstanceOf(InvalidSavedMealRequestException::class.java)
        assertThatThrownBy { service.save(TEST_USER, "Genomen", List(31) { 1000L + it }, false) }.isInstanceOf(InvalidSavedMealRequestException::class.java)
        assertThatThrownBy { service.save(TEST_USER, "Genomen", listOf(ok.id, ok.id), false) }.isInstanceOf(InvalidSavedMealRequestException::class.java)
        // stale beats the name that is taken
        assertThatThrownBy { service.save(TEST_USER, "Genomen", listOf(garmin.id), false) }.isInstanceOf(SavedMealStaleException::class.java)
        // 30 ids are fine
        val many = List(SavedMeals.MAX_ITEMS) { seed(FoodSource.QUICK, "n$it").id }
        assertThat(service.save(TEST_USER, "Dertig", many, false).items).hasSize(30)
    }

    @Test
    fun `a name is cleaned as an own product's name is`() {
        val e = seed(FoodSource.QUICK)

        assertThat(save("  Havermout\u0000met\tbanaan  ", e).name).isEqualTo("Havermout met banaan")
        assertThat(save("🍌".repeat(120), e).name.codePointCount(0, "🍌".repeat(120).length)).describedAs("120 code points, not 120 chars").isEqualTo(120)
        assertThatThrownBy { save("🍌".repeat(121), e) }.isInstanceOf(InvalidNutritionException::class.java)
    }

    @Test
    fun `the totals are the sums of one portion and a macro is null when any item does not know it`() {
        val a = seed(FoodSource.QUICK, "A") { copy(kcal = 100.5, proteinG = 5.0, carbsG = 10.0, fatG = null) }
        val b = seed(FoodSource.QUICK, "B") { copy(kcal = 200.4, proteinG = 7.0, carbsG = 20.0, fatG = 3.0) }

        val meal = save("Totaal", a, b)

        assertThat(meal).matches { it.kcal == 300.9 && it.proteinG == 12.0 && it.carbsG == 30.0 && it.fatG == null }
    }

    @Test
    fun `a resized item scales from its stored values`() {
        val grams = seed(FoodSource.OFF, "Kaas") { copy(amount = 120.0, kcal = 300.0, proteinG = 30.0, carbsG = 15.0, fatG = 13.0, micros = Micros(mapOf(Micro.CALCIUM to 600.0))) }
        val plakjes = seed(FoodSource.ESTIMATE, "Ham") {
            copy(amount = 40.0, kcal = 100.0, proteinG = 20.0, carbsG = 2.0, fatG = 2.0, portionName = "plakje", portionCount = 4.0, portionNutrition = PortionNutrition(25.0, 5.0, 0.5, 0.5))
        }
        val quick = seed(FoodSource.QUICK, "Koffie") { copy(amount = 1.0, unit = FoodUnit.SERVING) }
        val meal = save("Broodje", grams, plakjes, quick)
        val ids = meal.items.map { it.id }

        val changed = service.update(TEST_USER, meal.id, "Broodje", listOf(SavedMealItemEdit(ids[0], amount = 60.0), SavedMealItemEdit(ids[1], portionCount = 6.0), SavedMealItemEdit(ids[2])))

        assertThat(changed.items[0]).matches { it.amount == 60.0 && it.kcal == 150.0 && it.proteinG == 15.0 && it.carbsG == 7.5 && it.fatG == 6.5 && it.micros == Micros(mapOf(Micro.CALCIUM to 300.0)) }
        assertThat(changed.items[1]).matches { it.amount == 60.0 && it.portionCount == 6.0 && it.kcal == 150.0 && it.portionNutrition == PortionNutrition(25.0, 5.0, 0.5, 0.5) }
        assertThat(changed.items[2]).isEqualTo(meal.items[2])
        // Back to the saved size: from the stored 60 g the ratio 2 gives the first numbers again.
        val back = service.update(TEST_USER, meal.id, "Broodje", changed.items.map { SavedMealItemEdit(it.id, amount = if (it.id == ids[0]) 120.0 else null) })
        assertThat(back.items[0]).isEqualTo(meal.items[0])
    }

    @Test
    fun `an edit keeps the order given, drops the items left out and keeps the ids`() {
        val meal = save("Drie", seed(FoodSource.QUICK, "A"), seed(FoodSource.QUICK, "B"), seed(FoodSource.QUICK, "C"))
        val (a, b, c) = meal.items.map { it.id }

        val edited = service.update(TEST_USER, meal.id, "Drie en weg", listOf(SavedMealItemEdit(c), SavedMealItemEdit(a)))

        assertThat(edited.items.map { it.id }).containsExactly(c, a)
        assertThat(edited.name).isEqualTo("Drie en weg")
        assertThat(b).isNotIn(edited.items.map { it.id })
    }

    @Test
    fun `an edit refuses what the contract refuses, in order`() {
        val grams = seed(FoodSource.OFF, "Kaas")
        val quick = seed(FoodSource.QUICK, "Koffie") { copy(amount = 1.0, unit = FoodUnit.SERVING) }
        val meal = save("Een", grams, quick)
        val other = save("Twee", seed(FoodSource.QUICK, "X"))
        val (g, q) = meal.items.map { it.id }
        fun put(vararg edits: SavedMealItemEdit, name: String = "Een", id: Long = meal.id) = service.update(TEST_USER, id, name, edits.toList())

        // name first, then 404, then parameters
        assertThatThrownBy { put(SavedMealItemEdit(g), name = "") }.isInstanceOf(InvalidNutritionException::class.java)
        assertThatThrownBy { put(SavedMealItemEdit(g), id = 999) }.isInstanceOf(SavedMealNotFoundException::class.java)
        assertThatThrownBy { put(SavedMealItemEdit(g), id = other.id + 99) }.isInstanceOf(SavedMealNotFoundException::class.java)
        assertThatThrownBy { service.update(TEST_USER, meal.id, "Een", emptyList()) }.isInstanceOf(InvalidSavedMealRequestException::class.java)
        assertThatThrownBy { service.update(TEST_USER, meal.id, "Een", null) }.isInstanceOf(InvalidSavedMealRequestException::class.java)
        assertThatThrownBy { put(SavedMealItemEdit(g), SavedMealItemEdit(g)) }.describedAs("an id twice").isInstanceOf(InvalidSavedMealRequestException::class.java)
        assertThatThrownBy { put(SavedMealItemEdit(other.items.single().id)) }.describedAs("an item of another meal").isInstanceOf(InvalidSavedMealRequestException::class.java)
        assertThatThrownBy { put(SavedMealItemEdit(g, amount = 5.0, portionCount = 2.0)) }.describedAs("both sizes").isInstanceOf(InvalidSavedMealRequestException::class.java)
        assertThatThrownBy { put(SavedMealItemEdit(q, amount = 2.0)) }.describedAs("a size on a QUICK item").isInstanceOf(InvalidSavedMealRequestException::class.java)
        assertThatThrownBy { put(SavedMealItemEdit(g, portionCount = 2.0)) }.describedAs("a count without a portion").isInstanceOf(InvalidSavedMealRequestException::class.java)
        // then S1 on the size, then the name
        assertThatThrownBy { put(SavedMealItemEdit(g, amount = 0.0)) }.isInstanceOf(InvalidNutritionException::class.java)
        assertThatThrownBy { put(SavedMealItemEdit(g, amount = -4.0)) }.isInstanceOf(InvalidNutritionException::class.java)
        assertThatThrownBy { put(SavedMealItemEdit(g, amount = 3001.0)) }.isInstanceOf(InvalidNutritionException::class.java)
        assertThatThrownBy { put(SavedMealItemEdit(g), name = "twee") }.describedAs("another meal has the name").isInstanceOf(SavedMealNameTakenException::class.java)
        assertThat(put(SavedMealItemEdit(g), name = "EEN").name).describedAs("the own name in another case is no clash").isEqualTo("EEN")
        assertThat(service.list(TEST_USER).first { it.id == meal.id }.items).describedAs("the last edit left the quick item out").hasSize(1)
    }

    @Test
    fun `a missing or another user's meal is not found`() {
        val meal = save("Mijn", seed(FoodSource.QUICK))

        assertThatThrownBy { service.delete(OTHER_USER, meal.id) }.isInstanceOf(SavedMealNotFoundException::class.java)
        assertThatThrownBy { service.update(OTHER_USER, meal.id, "Mijn", listOf(SavedMealItemEdit(meal.items.single().id))) }.isInstanceOf(SavedMealNotFoundException::class.java)
        assertThatThrownBy { service.log(OTHER_USER, today, FoodSlot.LUNCH, meal.id, 1.0) }.isInstanceOf(SavedMealNotFoundException::class.java)
        assertThat(service.list(OTHER_USER)).isEmpty()
        service.delete(TEST_USER, meal.id)
        assertThatThrownBy { service.delete(TEST_USER, meal.id) }.isInstanceOf(SavedMealNotFoundException::class.java)
    }

    @Test
    fun `an OFF item shows the brand of its cached product`() {
        entries.stored["8712345678901"] = StoredProduct(FoodProduct("8712345678901", "Kaas", "Beemster", Per100(400.0, 25.0, 0.0, 33.0), null, null, FoodUnit.GRAM, dev.opencoach.core.model.RawJson("{}")), Instant.EPOCH)
        val e = seed(FoodSource.OFF, "Kaas") { copy(productCode = "8712345678901") }

        assertThat(save("Kaas", e).items.single().brand).isEqualTo("Beemster")
    }
}
