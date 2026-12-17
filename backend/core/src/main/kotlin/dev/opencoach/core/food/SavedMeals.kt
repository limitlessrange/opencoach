package dev.opencoach.core.food

import dev.opencoach.core.food.port.SavedMealRepository
import dev.opencoach.core.model.UserId
import dev.opencoach.core.planner.PlanParser
import dev.opencoach.core.port.FoodRepository
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * One item of a saved meal (ADR 0022 F36.2, `food_saved_meal_item`): what a logged entry held, copied. The nutrition is that of ONE portion
 * of the meal (the amount as saved). [id] is 0 on an item that is not stored yet; [brand] is only read, never stored (an own product's from
 * its snapshot, an Open Food Facts product's from the cache).
 */
data class SavedMealItem(
    val id: Long = 0,
    val source: FoodSource,
    val name: String,
    val amount: Double,
    val unit: FoodUnit,
    val kcal: Double,
    val proteinG: Double?,
    val carbsG: Double?,
    val fatG: Double?,
    val alcoholG: Double?,
    val productCode: String?,
    val recipeId: String?,
    val portionName: String? = null,
    val portionCount: Double? = null,
    /** The nutrition of ONE counted portion (unrounded); null for an item without a portion. */
    val portionNutrition: PortionNutrition? = null,
    val ownProductId: Long? = null,
    val ownSnapshot: OwnSnapshot? = null,
    val micros: Micros? = null,
    val nova: Nova? = null,
    val brand: String? = null,
) {
    /** What ONE portion weighs or holds, in the shape of an entry's `portion` (F36.5). */
    val portion: PortionSize? get() = portionOf(portionName, portionCount, amount, unit)
}

/** A saved meal (F36.1): a name and 1 to [SavedMeals.MAX_ITEMS] items; the totals are those of ONE portion. */
data class SavedMeal(val id: Long, val name: String, val items: List<SavedMealItem>, val lastUsedAt: Instant? = null) {
    val kcal: Double get() = SavedMeals.round1(items.sumOf { it.kcal })
    val proteinG: Double? get() = total { it.proteinG }
    val carbsG: Double? get() = total { it.carbsG }
    val fatG: Double? get() = total { it.fatG }

    /** A macro is null when any item does not know it. */
    private fun total(of: (SavedMealItem) -> Double?): Double? {
        val values = items.map(of)
        return if (values.any { it == null }) null else SavedMeals.round1(values.sumOf { it ?: 0.0 })
    }
}

/** An id of `entryIds` is unknown, another user's or cannot be saved, or an entry of the day changed meanwhile (F36.5: 409 MEAL_STALE). */
class SavedMealStaleException : RuntimeException("An entry cannot be saved as it is")

/** A meal has the name (case-insensitive) and the request does not replace it (409 SAVED_MEAL_NAME_TAKEN). */
class SavedMealNameTakenException : RuntimeException("A saved meal already has this name")

/** The person has [SavedMeals.MAX_MEALS] saved meals (409 SAVED_MEAL_LIMIT). */
class SavedMealLimitException : RuntimeException("The limit of saved meals is reached")

/** Unknown meal, also another user's (404 SAVED_MEAL_NOT_FOUND). */
class SavedMealNotFoundException : RuntimeException("No such saved meal")

/** A request that is wrong in itself (400 INVALID_PARAMETER); the message is fixed text, never request data. */
class InvalidSavedMealRequestException(message: String) : RuntimeException(message)

/** The size an item of `PUT /api/food/meals/{id}` takes: [amount] or [portionCount], or neither (unchanged). A null [id] is a request without one. */
data class SavedMealItemEdit(val id: Long?, val amount: Double? = null, val portionCount: Double? = null)

/** The pure rules of F36: what an entry becomes as an item, how an item is scaled, and what logging it creates. */
object SavedMeals {
    const val MAX_ITEMS = 30
    const val MAX_MEALS = 100
    const val MAX_NAME_CODE_POINTS = 120
    const val MAX_PORTIONS = 20.0
    private const val PORTION_DECIMALS = 2
    private const val TENTH = 10.0
    private const val HUNDREDTH = 100.0
    private const val TEN_THOUSANDTH = 10_000.0

    /**
     * F36.2, the ONE copy rule: the item an entry becomes, or null when it cannot be saved (GARMIN, hidden, invalid, no kcal). A PLANNED entry
     * with a recipe becomes MEALIE; a PLANNED entry of a fixed meal or without a recipe becomes ESTIMATE with its name, amount, unit,
     * nutrition, micros and NOVA. Every other source keeps everything, also what F20.2 drops.
     */
    fun itemOf(e: FoodEntry): SavedMealItem? {
        if (e.source == FoodSource.GARMIN || e.hidden || e.invalid) return null
        val kcal = e.kcal ?: return null
        val item = SavedMealItem(
            source = e.source, name = e.name, amount = e.amount, unit = e.unit, kcal = kcal, proteinG = e.proteinG, carbsG = e.carbsG, fatG = e.fatG,
            alcoholG = e.alcoholG, productCode = e.productCode, recipeId = e.recipeId, portionName = e.portionName, portionCount = e.portionCount,
            portionNutrition = e.portionNutrition, ownProductId = e.ownProductId, ownSnapshot = e.ownSnapshot, micros = e.micros, nova = e.nova,
        )
        if (e.source != FoodSource.PLANNED) return item
        // The same test as F20.2: a fixed meal's entry, or one without a recipe, has no recipe to go back to.
        return if (!e.fixedMealId.isNullOrEmpty() || e.recipeId.isNullOrEmpty()) {
            item.copy(
                source = FoodSource.ESTIMATE, productCode = null, recipeId = null, portionName = null, portionCount = null, portionNutrition = null,
                ownProductId = null, ownSnapshot = null,
            )
        } else {
            item.copy(source = FoodSource.MEALIE)
        }
    }

    /**
     * F36.3, for LOGGING: [item] times [factor], from its stored values, rounding only the result: kcal, macros and alcohol to one decimal, the
     * amount to two and the portion count to four (one portion keeps its size), micros as every stored value and held to their bounds. The
     * nutrition of one portion and NOVA stay. A QUICK item keeps its one serving; only its nutrition is multiplied.
     */
    fun scaled(item: SavedMealItem, factor: Double): SavedMealItem = item.copy(
        amount = if (item.source == FoodSource.QUICK) item.amount else round2(item.amount * factor),
        portionCount = item.portionCount?.let { round4(it * factor) },
        kcal = round1(item.kcal * factor),
        proteinG = item.proteinG?.let { round1(it * factor) },
        carbsG = item.carbsG?.let { round1(it * factor) },
        fatG = item.fatG?.let { round1(it * factor) },
        alcoholG = item.alcoholG?.let { round1(it * factor) },
        micros = MicroBounds.limit(item.micros.scaledBy(factor)?.rounded()),
    )

    /** F36.3, for a size change in the PUT: everything times [factor], NOT rounded, so a size and back loses nothing. A QUICK item keeps its amount. */
    fun scaledExact(item: SavedMealItem, factor: Double): SavedMealItem = item.copy(
        amount = if (item.source == FoodSource.QUICK) item.amount else item.amount * factor,
        portionCount = item.portionCount?.let { it * factor },
        kcal = item.kcal * factor,
        proteinG = item.proteinG?.let { it * factor },
        carbsG = item.carbsG?.let { it * factor },
        fatG = item.fatG?.let { it * factor },
        alcoholG = item.alcoholG?.let { it * factor },
        micros = item.micros.scaledBy(factor),
    )

    /** S1 as CONVERTED may only REFUSE a stored item (the PUT never drops a macro); [item] comes back as it is. @throws InvalidNutritionException */
    fun refusing(item: SavedMealItem): SavedMealItem {
        checked(item)
        return item
    }

    /** More than 0, at most [MAX_PORTIONS], at most two decimals. */
    fun portionsOk(portions: Double): Boolean =
        portions.isFinite() && portions > 0.0 && portions <= MAX_PORTIONS && (portions * HUNDREDTH).let { abs(it - it.roundToLong()) < EPSILON }

    /** The entry [item] creates on [date] in [slot] (nutrition as the item holds it, S1 not yet checked). */
    fun entryOf(item: SavedMealItem, date: LocalDate, slot: FoodSlot) = NewFoodEntry(
        date, slot, item.source, item.name, item.amount, item.unit, item.kcal, item.proteinG, item.carbsG, item.fatG, item.productCode, item.recipeId, null,
        null, item.portionName, item.portionCount, item.portionNutrition, item.alcoholG, item.ownProductId, item.ownSnapshot, item.micros, item.nova,
    )

    /**
     * An item as it is stored after S1 passed as CONVERTED (a copy is no new input): all of it, so one refused item writes nothing. The count of
     * a portion keeps its bound (ADR 0030). @throws InvalidNutritionException
     */
    fun checked(item: SavedMealItem): SavedMealItem {
        if (item.portionCount != null && !PortionBounds.countOk(item.portionCount)) throw InvalidNutritionException(NutritionField.AMOUNT)
        val e = checkedForStorage(entryOf(item, LocalDate.EPOCH, FoodSlot.BREAKFAST), NutritionOrigin.CONVERTED)
        return item.copy(proteinG = e.proteinG, carbsG = e.carbsG, fatG = e.fatG, alcoholG = e.alcoholG)
    }

    /** The name as OwnProductService cleans it (PlanParser.clean, code points). @throws InvalidNutritionException field `name` */
    fun cleanName(name: String?): String {
        val clean = PlanParser.clean(name.orEmpty())
        if (clean.isEmpty() || clean.codePointCount(0, clean.length) > MAX_NAME_CODE_POINTS) throw InvalidNutritionException(NutritionField.NAME)
        return clean
    }

    internal fun round1(value: Double) = (value * TENTH).roundToLong() / TENTH

    private fun round2(value: Double) = (value * HUNDREDTH).roundToLong() / HUNDREDTH

    private fun round4(value: Double) = (value * TEN_THOUSANDTH).roundToLong() / TEN_THOUSANDTH

    private const val EPSILON = 1e-6
}

/**
 * ADR 0022 F36: "Mijn maaltijden". The writes belong in ONE transaction of the caller (as FoodCopy): the limit, the replace and the log write
 * all of it or none. Nothing here touches a logged entry except by inserting new ones, and nothing teaches the portion memory.
 */
class SavedMealService(
    private val meals: SavedMealRepository,
    private val entries: FoodRepository,
    private val food: FoodService,
    private val clock: Clock,
) {
    fun list(userId: UserId): List<SavedMeal> = withBrands(meals.list(userId))

    /**
     * POST: the entries [entryIds] become the items of a meal named [name]. The checks in order: name, ids, MEAL_STALE, name taken, limit.
     * @throws InvalidNutritionException @throws InvalidSavedMealRequestException @throws SavedMealStaleException
     * @throws SavedMealNameTakenException @throws SavedMealLimitException
     */
    fun save(userId: UserId, name: String?, entryIds: List<Long>?, replace: Boolean): SavedMeal {
        val clean = SavedMeals.cleanName(name)
        if (entryIds.isNullOrEmpty() || entryIds.size > SavedMeals.MAX_ITEMS || entryIds.toSet().size != entryIds.size) {
            throw InvalidSavedMealRequestException("entryIds must hold 1 to ${SavedMeals.MAX_ITEMS} different ids")
        }
        meals.lock(userId) // two saves of this user run one after the other: the limit and the name hold exactly
        val items = entryIds.map { id -> entries.entry(userId, id)?.let(SavedMeals::itemOf) ?: throw SavedMealStaleException() }
        val now = clock.instant()
        val existing = meals.byName(userId, clean)
        val stored = when {
            existing != null && !replace -> throw SavedMealNameTakenException()
            existing != null -> meals.replaceItems(userId, existing.id, clean, items, now) ?: throw SavedMealNotFoundException()
            meals.count(userId) >= SavedMeals.MAX_MEALS -> throw SavedMealLimitException()
            else -> meals.insert(userId, clean, items, now)
        }
        return withBrands(listOf(stored)).single()
    }

    /**
     * PUT: the full list in order, an item left out is removed. Checks in order: name, 404, parameters, S1, name taken.
     * @throws InvalidNutritionException @throws SavedMealNotFoundException @throws InvalidSavedMealRequestException @throws SavedMealNameTakenException
     */
    fun update(userId: UserId, id: Long, name: String?, edits: List<SavedMealItemEdit>?): SavedMeal {
        val clean = SavedMeals.cleanName(name)
        meals.lock(userId)
        val meal = meals.find(userId, id, forUpdate = true) ?: throw SavedMealNotFoundException()
        if (edits.isNullOrEmpty() || edits.size > SavedMeals.MAX_ITEMS || edits.map { it.id }.toSet().size != edits.size) {
            throw InvalidSavedMealRequestException("items must hold each item of the meal at most once, and at least one")
        }
        val byId = meal.items.associateBy { it.id }
        // The parameters of ALL items first (an absent id included), then the sizes, then S1.
        val pairs = edits.map { edit -> (edit.id?.let { byId[it] } ?: throw InvalidSavedMealRequestException("an item needs the id of an item of this meal")) to edit }
        pairs.forEach { (item, edit) -> parametersOk(item, edit) }
        val checked = pairs.map { (item, edit) -> resized(item, edit) }.map(SavedMeals::refusing) // all of them first
        meals.byName(userId, clean)?.takeIf { it.id != id }?.let { throw SavedMealNameTakenException() }
        val stored = meals.update(userId, id, clean, checked, clock.instant()) ?: throw SavedMealNotFoundException()
        return withBrands(listOf(stored)).single()
    }

    /** Never touches a logged entry. @throws SavedMealNotFoundException */
    fun delete(userId: UserId, id: Long) {
        meals.lock(userId) // as save: a replace that read this meal by name does not lose it between the read and the write
        if (!meals.delete(userId, id)) throw SavedMealNotFoundException()
    }

    /**
     * POST `/days/{date}/meals`: the entries of [mealId] times [portions] on [date] in [slot], in item order; `last_used_at` = now.
     * Nothing teaches the portion memory. @throws InvalidSavedMealRequestException @throws SavedMealNotFoundException @throws InvalidNutritionException
     */
    fun log(userId: UserId, date: LocalDate, slot: FoodSlot, mealId: Long, portions: Double): List<FoodEntry> {
        if (!SavedMeals.portionsOk(portions)) throw InvalidSavedMealRequestException("portions must be more than 0, at most ${SavedMeals.MAX_PORTIONS.toInt()}, with at most 2 decimals")
        val meal = meals.find(userId, mealId, forUpdate = true) ?: throw SavedMealNotFoundException()
        val checked = meal.items.map { SavedMeals.checked(SavedMeals.scaled(it, portions)) } // all of them before the first insert
        val now = clock.instant()
        val created = checked.map { entries.insert(userId, SavedMeals.entryOf(it, date, slot), now) }
        meals.markUsed(userId, mealId, now)
        return food.withProducts(created)
    }

    /** F36.5: what a request may not ask of [item], whatever the numbers. @throws InvalidSavedMealRequestException */
    private fun parametersOk(item: SavedMealItem, edit: SavedMealItemEdit) {
        if (edit.amount != null && edit.portionCount != null) throw InvalidSavedMealRequestException("an item gives amount or count, not both")
        if (edit.amount == null && edit.portionCount == null) return
        if (item.source == FoodSource.QUICK) throw InvalidSavedMealRequestException("a quick item has no size to change")
        if (edit.portionCount != null && item.portionName == null) throw InvalidSavedMealRequestException("this item has no portion to count")
    }

    /** The item with exactly the size [edit] asks, the rest multiplied from its stored values, NOT rounded (after [parametersOk]). @throws InvalidNutritionException */
    private fun resized(item: SavedMealItem, edit: SavedMealItemEdit): SavedMealItem {
        if (edit.amount == null && edit.portionCount == null) return item
        val (asked, stored) = if (edit.amount != null) edit.amount to item.amount else checkNotNull(edit.portionCount) to checkNotNull(item.portionCount)
        // An unusable size is S1's to refuse (field amount), not a division by zero.
        if (!asked.isFinite() || asked <= 0.0) throw InvalidNutritionException(NutritionField.AMOUNT)
        val scaled = SavedMeals.scaledExact(item, asked / stored)
        return if (edit.amount != null) scaled.copy(amount = asked) else scaled.copy(portionCount = asked)
    }

    /** Fills the brand of what has one: an own product's from its snapshot, an Open Food Facts product's from the cache. */
    private fun withBrands(all: List<SavedMeal>): List<SavedMeal> {
        val codes = all.flatMap { m -> m.items.mapNotNull { it.productCode } }.distinct()
        val cached = if (codes.isEmpty()) emptyMap() else entries.products(codes)
        return all.map { m ->
            m.copy(items = m.items.map { i -> i.copy(brand = i.ownSnapshot?.brand ?: i.productCode?.let { cached[it]?.product?.brand }) })
        }
    }
}
