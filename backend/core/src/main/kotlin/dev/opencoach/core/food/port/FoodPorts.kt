package dev.opencoach.core.food.port

import dev.opencoach.core.food.FoodEntry
import dev.opencoach.core.food.FoodProduct
import dev.opencoach.core.food.FoodUnit
import dev.opencoach.core.food.GarminTotals
import dev.opencoach.core.food.MealRef
import dev.opencoach.core.food.MealSkips
import dev.opencoach.core.food.NewFoodEntry
import dev.opencoach.core.food.OwnProduct
import dev.opencoach.core.food.OwnProductDraft
import dev.opencoach.core.food.StoredProduct
import dev.opencoach.core.model.UserId
import dev.opencoach.core.plan.PlanMeal
import java.time.Instant
import java.time.LocalDate

/**
 * The food log tables (ADR 0022 V21, V22). SQL only in the adapter; every call names the user (ADR 0019). A user's id of
 * another user answers like an id nobody has: null / false. `food_product` is global and takes no user.
 */
@Suppress("TooManyFunctions")
interface FoodRepository {
    /** Every entry of [date] (all sources, hidden and invalid ones too), oldest first. */
    fun entries(userId: UserId, date: LocalDate): List<FoodEntry>

    /** The entry, or null. [forUpdate] locks the row until the transaction ends (ADR 0025 A13 b: a coach card's tap re-checks, then changes it). */
    fun entry(userId: UserId, id: Long, forUpdate: Boolean = false): FoodEntry?

    fun insert(userId: UserId, entry: NewFoodEntry, now: Instant): FoodEntry

    /**
     * ADR 0022 F20.1: takes the user's copy lock until the surrounding transaction ends, so two copies of one user run one after
     * the other and the second sees the first. Only meaningful inside a transaction (the caller's).
     */
    fun lockCopies(userId: UserId)

    /** Replaces the user-editable fields of a non-GARMIN entry; null when it does not exist. The source never changes. */
    fun replace(userId: UserId, id: Long, entry: NewFoodEntry, now: Instant): FoodEntry?

    /** The user's choice to hide a Garmin item; null when it does not exist. */
    fun setHidden(userId: UserId, id: Long, hidden: Boolean, now: Instant): FoodEntry?

    fun delete(userId: UserId, id: Long): Boolean

    /** Garmin's own totals of the day, or null when Garmin reported none. */
    fun garminTotals(userId: UserId, date: LocalDate): GarminTotals?

    fun isIncomplete(userId: UserId, date: LocalDate): Boolean

    /** One upsert: true also clears "complete", false clears only "incomplete" (ADR 0022 F38.5). */
    fun setIncomplete(userId: UserId, date: LocalDate, incomplete: Boolean, now: Instant)

    /** One upsert: true also clears "incomplete", false clears only "complete" (ADR 0022 F38.5). */
    fun setComplete(userId: UserId, date: LocalDate, complete: Boolean, now: Instant)

    /** The planned meals of the user that an entry of [date] points at. */
    fun loggedPlannedMealIds(userId: UserId, date: LocalDate): Set<Long>

    /** ADR 0022 F35: the meals of [date] the user marked "Niet gegeten". */
    fun mealSkips(userId: UserId, date: LocalDate): MealSkips

    /** Idempotent: [skipped] true stores one row for (user, date, meal), false removes it (no row = nothing to do). */
    fun setMealSkipped(userId: UserId, date: LocalDate, meal: MealRef, skipped: Boolean, now: Instant)

    /** The user's newest non-GARMIN entries, at most [limit]. */
    fun recentEntries(userId: UserId, limit: Int): List<FoodEntry>

    /** The cached products of [codes] (global table). */
    fun products(codes: Collection<String>): Map<String, StoredProduct>

    fun saveProducts(products: List<FoodProduct>, fetchedAt: Instant)
}

/**
 * `food_own_product` (V41, ADR 0022 F28.1): the person's own products. SQL only in the adapter; every call names the user (ADR 0019),
 * another user's id answers like an unknown one (null / false). A barcode another product of the user carries is
 * [dev.opencoach.core.food.BarcodeTakenException] (the unique index is the last word under a race).
 */
interface OwnProductRepository {
    /** All of the user's products by name (case-insensitive), then id. */
    fun list(userId: UserId): List<OwnProduct>

    fun find(userId: UserId, id: Long): OwnProduct?

    fun byBarcode(userId: UserId, barcode: String): OwnProduct?

    fun count(userId: UserId): Int

    fun insert(userId: UserId, product: OwnProductDraft, now: Instant): OwnProduct

    /** Full replace; null when the product does not exist. */
    fun update(userId: UserId, id: Long, product: OwnProductDraft, now: Instant): OwnProduct?

    /** True when a product was deleted. Entries that point at it keep their copy and lose the link (a foreign key `ON DELETE SET NULL`). */
    fun delete(userId: UserId, id: Long): Boolean
}

/** Planned meals of the accepted plan (ADR 0021) on one day. */
interface PlannedMealQueries {
    fun mealsOn(userId: UserId, date: LocalDate): List<PlanMeal>

    /** One planned meal of the accepted plan, or null (also another user's id). */
    fun meal(userId: UserId, id: Long): PlanMeal?
}

/** One row of `food_portion_memory` (V33, ADR 0030 section 4): what one [portionName] of the food [foodKey] weighs or holds ([amount] in [unit], g or ml). */
data class RememberedPortion(val foodKey: String, val portionName: String, val amount: Double, val unit: FoodUnit, val updatedAt: Instant)

/** The person's own memory of their portions (ADR 0030 section 2.1). Every call names the user (ADR 0019). */
interface FoodPortionMemory {
    /** Every remembered portion of the foods [foodKeys], newest first. */
    fun recall(userId: UserId, foodKeys: Collection<String>): List<RememberedPortion>

    /** Upserts the last confirmed [amount] (in [unit], g or ml) for (food, portion). */
    fun remember(userId: UserId, foodKey: String, portionName: String, amount: Double, unit: FoodUnit, now: Instant)
}

/** Outbound port: Open Food Facts (ADR 0022 section 4). Throws [dev.opencoach.core.food.FoodSourceException]. Sends nothing but the barcode or the search text. */
interface FoodProductSource {
    fun product(code: String): FoodProduct

    /** At most 20 products. */
    fun search(query: String): List<FoodProduct>
}
