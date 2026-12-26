package dev.opencoach.core.food

import dev.opencoach.core.model.RawJson
import dev.opencoach.core.model.UserId
import dev.opencoach.core.plan.PlanMeal
import dev.opencoach.core.food.port.FoodPortionMemory
import dev.opencoach.core.food.port.RememberedPortion
import dev.opencoach.core.food.port.FoodProductSource
import dev.opencoach.core.food.port.FoodRepository
import dev.opencoach.core.food.port.OwnProductRepository
import dev.opencoach.core.food.port.PlannedMealQueries
import java.time.Instant
import java.time.LocalDate

/** In-memory [FoodRepository]: per-user entries with the ids of V21 (one sequence), global products. */
class FakeFoodRepository : FoodRepository {
    private val rows = mutableMapOf<Pair<UserId, Long>, FoodEntry>()
    private val garmin = mutableMapOf<Pair<UserId, LocalDate>, GarminTotals>()
    private val incomplete = mutableMapOf<Pair<UserId, LocalDate>, Boolean>()
    val stored = mutableMapOf<String, StoredProduct>()
    var saves = 0
    private var nextId = 1L

    fun seed(userId: UserId, entry: FoodEntry) {
        rows[userId to entry.id] = entry
        nextId = maxOf(nextId, entry.id + 1)
    }

    fun seedGarminTotals(userId: UserId, date: LocalDate, totals: GarminTotals) {
        garmin[userId to date] = totals
    }

    override fun entries(userId: UserId, date: LocalDate) = rows.filterKeys { it.first == userId }.values.filter { it.date == date }.sortedBy { it.id }

    /** The ids read with the row lock, in order. */
    val lockedReads = mutableListOf<Long>()

    override fun entry(userId: UserId, id: Long, forUpdate: Boolean): FoodEntry? {
        if (forUpdate) lockedReads += id
        return rows[userId to id]
    }

    private fun FoodEntry.with(e: NewFoodEntry) = copy(
        date = e.date, slot = e.slot, name = e.name, amount = e.amount, unit = e.unit, kcal = e.kcal, proteinG = e.proteinG, carbsG = e.carbsG,
        fatG = e.fatG, productCode = e.productCode, recipeId = e.recipeId, plannedMealId = e.plannedMealId,
        fixedMealId = e.fixedMealId, portionName = e.portionName, portionCount = e.portionCount, portionNutrition = e.portionNutrition,
        alcoholG = e.alcoholG, micros = e.micros, nova = e.nova,
    )

    override fun insert(userId: UserId, entry: NewFoodEntry, now: Instant): FoodEntry {
        val id = nextId++
        val stored = FoodEntry(id, entry.date, entry.slot, entry.source, "", 1.0, FoodUnit.SERVING, null, null, null, null, null, null, null, false, false).with(entry)
            .copy(ownProductId = entry.ownProductId, ownSnapshot = entry.ownSnapshot) // written on insert only, like the adapter
        rows[userId to id] = stored
        return stored
    }

    /** The users whose copy lock was taken, in order. */
    val copyLocks = mutableListOf<UserId>()

    override fun lockCopies(userId: UserId) {
        copyLocks += userId
    }

    override fun replace(userId: UserId, id: Long, entry: NewFoodEntry, now: Instant): FoodEntry? {
        val old = rows[userId to id]?.takeIf { it.source != FoodSource.GARMIN && it.source == entry.source } ?: return null
        return old.with(entry).also { rows[userId to id] = it }
    }

    override fun setHidden(userId: UserId, id: Long, hidden: Boolean, now: Instant): FoodEntry? {
        val old = rows[userId to id]?.takeIf { it.source == FoodSource.GARMIN } ?: return null
        return old.copy(hidden = hidden).also { rows[userId to id] = it }
    }

    override fun delete(userId: UserId, id: Long) = rows[userId to id]?.takeIf { it.source != FoodSource.GARMIN }?.let { rows.remove(userId to id) } != null

    override fun garminTotals(userId: UserId, date: LocalDate) = garmin[userId to date]

    override fun isIncomplete(userId: UserId, date: LocalDate) = incomplete[userId to date] ?: false

    override fun setIncomplete(userId: UserId, date: LocalDate, incomplete: Boolean, now: Instant) {
        this.incomplete[userId to date] = incomplete
        if (incomplete) complete[userId to date] = false
    }

    private val complete = mutableMapOf<Pair<UserId, LocalDate>, Boolean>()

    fun isComplete(userId: UserId, date: LocalDate) = complete[userId to date] ?: false

    override fun setComplete(userId: UserId, date: LocalDate, complete: Boolean, now: Instant) {
        this.complete[userId to date] = complete
        if (complete) incomplete[userId to date] = false
    }

    override fun loggedPlannedMealIds(userId: UserId, date: LocalDate) =
        entries(userId, date).mapNotNull { it.plannedMealId }.toSet()

    /** (user, date) -> skipped meals; a set per kind, so skipping twice keeps one. */
    private val skipRows = mutableMapOf<Pair<UserId, LocalDate>, MealSkips>()

    override fun mealSkips(userId: UserId, date: LocalDate) = skipRows[userId to date] ?: MealSkips()

    override fun setMealSkipped(userId: UserId, date: LocalDate, meal: MealRef, skipped: Boolean, now: Instant) {
        val old = mealSkips(userId, date)
        skipRows[userId to date] = when (meal) {
            is MealRef.Planned -> old.copy(plannedMealIds = if (skipped) old.plannedMealIds + meal.plannedMealId else old.plannedMealIds - meal.plannedMealId)
            is MealRef.Fixed -> old.copy(fixedMealIds = if (skipped) old.fixedMealIds + meal.fixedMealId else old.fixedMealIds - meal.fixedMealId)
        }
    }

    override fun recentEntries(userId: UserId, limit: Int) =
        rows.filterKeys { it.first == userId }.values.filter { it.source != FoodSource.GARMIN }.sortedByDescending { it.id }.take(limit)

    override fun products(codes: Collection<String>) = stored.filterKeys { it in codes }

    override fun saveProducts(products: List<FoodProduct>, fetchedAt: Instant) {
        saves++
        products.forEach { stored[it.code] = StoredProduct(it, fetchedAt) }
    }
}

/** In-memory [FoodPortionMemory]: (user, food key, portion) -> the last confirmed amount, with the instant it was written. */
class FakePortionMemory : FoodPortionMemory {
    private val rows = mutableMapOf<Triple<UserId, String, String>, RememberedPortion>()

    override fun recall(userId: UserId, foodKeys: Collection<String>) =
        rows.filterKeys { it.first == userId && it.second in foodKeys }.values.sortedByDescending { it.updatedAt }

    override fun remember(userId: UserId, foodKey: String, portionName: String, amount: Double, unit: FoodUnit, now: Instant) {
        rows[Triple(userId, foodKey, portionName)] = RememberedPortion(foodKey, portionName, amount, unit, now)
    }

    fun amountOf(userId: UserId, foodKey: String, portionName: String): Double? = rows[Triple(userId, foodKey, portionName)]?.amount
}

/** In-memory [OwnProductRepository]: per-user products with one identity sequence, like V41; a taken barcode is [BarcodeTakenException] as the unique index makes it. */
class FakeOwnProducts : OwnProductRepository {
    private val rows = mutableMapOf<Pair<UserId, Long>, OwnProduct>()
    private var nextId = 1L

    /** The barcodes asked for, in order (a product lookup that must not reach anything else can assert on this). */
    val barcodeLookups = mutableListOf<String>()

    private fun OwnProductDraft.toProduct(id: Long) = OwnProduct(id, name, brand, barcode, unit, per100)

    override fun list(userId: UserId) = rows.filterKeys { it.first == userId }.values.sortedWith(compareBy({ it.name.lowercase() }, { it.id }))

    override fun find(userId: UserId, id: Long) = rows[userId to id]

    override fun byBarcode(userId: UserId, barcode: String): OwnProduct? {
        barcodeLookups += barcode
        return rows.filterKeys { it.first == userId }.values.firstOrNull { it.barcode == barcode }
    }

    override fun count(userId: UserId) = rows.keys.count { it.first == userId }

    private fun taken(userId: UserId, barcode: String?, except: Long?) =
        barcode != null && rows.filterKeys { it.first == userId }.values.any { it.barcode == barcode && it.id != except }

    override fun insert(userId: UserId, product: OwnProductDraft, now: Instant): OwnProduct {
        if (taken(userId, product.barcode, null)) throw BarcodeTakenException()
        val id = nextId++
        return product.toProduct(id).also { rows[userId to id] = it }
    }

    override fun update(userId: UserId, id: Long, product: OwnProductDraft, now: Instant): OwnProduct? {
        if (rows[userId to id] == null) return null
        if (taken(userId, product.barcode, id)) throw BarcodeTakenException()
        return product.toProduct(id).also { rows[userId to id] = it }
    }

    override fun delete(userId: UserId, id: Long): Boolean = rows.remove(userId to id) != null
}

class FakePlannedMeals : PlannedMealQueries {
    val meals = mutableMapOf<UserId, MutableList<PlanMeal>>()
    override fun mealsOn(userId: UserId, date: LocalDate) = meals[userId].orEmpty().filter { it.date == date }
    override fun meal(userId: UserId, id: Long) = meals[userId].orEmpty().firstOrNull { it.id == id }
}

class FakeProductSource : FoodProductSource {
    val products = mutableMapOf<String, FoodProduct>()
    val calls = mutableListOf<String>()
    var failure: FoodSourceException? = null

    override fun product(code: String): FoodProduct {
        calls += "product:$code"
        failure?.let { throw it }
        return products[code] ?: throw FoodSourceException(FoodSourceException.Kind.NOT_FOUND)
    }

    override fun search(query: String): List<FoodProduct> {
        calls += "search:$query"
        failure?.let { throw it }
        return products.values.filter { it.name.contains(query, ignoreCase = true) }
    }
}

fun product(
    code: String = "8710400000000",
    name: String = "Volkoren brood",
    kcal: Double? = 250.0,
    protein: Double? = 10.0,
    carbs: Double? = 40.0,
    fat: Double? = 4.0,
    servingG: Double? = 35.0,
    unit: FoodUnit = FoodUnit.GRAM,
    novaGroup: Int? = null,
) = FoodProduct(code, name, "Bakker", Per100(kcal, protein, carbs, fat), servingG, servingG?.let { "1 stuk ($it g)" }, unit, RawJson("{}"), novaGroup)
