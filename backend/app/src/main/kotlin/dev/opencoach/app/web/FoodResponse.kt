package dev.opencoach.app.web

import com.fasterxml.jackson.annotation.JsonInclude
import dev.opencoach.core.food.DayTarget
import dev.opencoach.core.food.EstimatedItem
import dev.opencoach.core.food.FoodDay
import dev.opencoach.core.food.FoodEntry
import dev.opencoach.core.food.FoodEstimate
import dev.opencoach.core.food.FoodProduct
import dev.opencoach.core.food.IntakeSource
import dev.opencoach.core.food.LogStatus
import dev.opencoach.core.food.MacroFilled
import dev.opencoach.core.food.OwnProduct
import dev.opencoach.core.food.Per100
import dev.opencoach.core.food.Portion
import dev.opencoach.core.food.PortionSize
import dev.opencoach.core.food.ProductPortion
import dev.opencoach.core.food.PlannedMealOfDay
import dev.opencoach.core.food.RecentItem
import dev.opencoach.core.food.Target
import dev.opencoach.core.food.TargetHistory
import dev.opencoach.core.food.TargetHistoryDay
import dev.opencoach.core.food.WeekBalance
import dev.opencoach.core.plan.port.MealieRecipe
import dev.opencoach.core.weight.NoTrend
import dev.opencoach.core.weight.WeightGrip
import dev.opencoach.core.weight.WeightSlope
import java.time.LocalDate

/** ADR 0022 section 7. Field names and nullability are the contract; the web layer never exposes core types. */
data class Per100Response(val kcal: Double?, val proteinG: Double?, val carbsG: Double?, val fatG: Double?, val alcoholG: Double? = null,
    /** ADR 0041: fibre, vitamins and minerals per 100 g or ml, `{id: number}` of known values; null = none known. */
    val micros: Map<String, Double>? = null,
)

/** ADR 0030 section 5: what ONE portion ([name] of the fixed list) weighs ([grams]) or holds ([ml]); exactly one of the two is set. */
data class PortionResponse(val name: String, val grams: Double?, val ml: Double?)

internal fun PortionSize.toResponse() = PortionResponse(name, grams, ml)

/** One word of the fixed list in both languages (ADR 0030 sections 1 and 5). */
data class PortionWordsResponse(val nl: String, val en: String)

data class PortionListItemResponse(val name: String, val singular: PortionWordsResponse, val plural: PortionWordsResponse)

/** `GET /api/food/portions`: the fixed list. */
data class PortionsResponse(val portions: List<PortionListItemResponse>)

internal fun portionsResponse() = PortionsResponse(
    Portion.entries.map { PortionListItemResponse(it.wire, PortionWordsResponse(it.nlOne, it.enOne), PortionWordsResponse(it.nlMany, it.enMany)) },
)

/**
 * `target` of `GET /api/food`; the whole object is null when there is no target (source NONE). [proteinG] is null only when
 * neither a goal weight nor a weigh-in exists to base it on (S2).
 */
data class FoodTargetResponse(
    val kcal: Int,
    val proteinG: Int?,
    val source: String,
    val expenditureKcal: Int,
    val deficitKcal: Int,
    val trainingAdjustKcal: Int,
    val floorApplied: Boolean,
    /** ADR 0022 F22 (all additive). [trainingAdjustKcal] is now t + tLong; [longSpreadKcal] is what the week spread takes off the cut (0 without the guide). */
    val trainingMinutes: Int = 0,
    val longSpreadKcal: Int = 0,
    /** `OFF`, `OFFER` (off, but this week holds a run, ride or swim) or `ON`. */
    val carbGuide: String = "OFF",
    /** Null unless [carbGuide] is `ON` and the day has a number; then [carbsNone] says why not (`NO_WEIGHT`, `NO_ROOM`) or is null. */
    val carbs: FoodCarbsResponse? = null,
    val carbsNone: String? = null,
    /**
     * ADR 0022 F23 (additive): what the day was computed with. [direction] is `LOSE`, `HOLD`, `GAIN` or null (not chosen, computed as HOLD);
     * [paceKgPerWeek] is a magnitude; [surplusKcal] is >= 0 and [deficitKcal] keeps its meaning (>= 0), at most one of them is non-zero;
     * [paceCap] is `WEIGHT` or `KCAL` when a cap made the energy row smaller than the pace asked, else null.
     */
    val direction: String? = null,
    val paceKgPerWeek: Double = 0.0,
    val surplusKcal: Int = 0,
    val paceCap: String? = null,
    /** ADR 0022 F24.5 (additive): the weight grip of the 28 days before the day; always set when there is a target. */
    val weightGrip: WeightGripResponse,
    /** ADR 0033 E35 / ADR 0022 F30.7 (additive): what set the floor, `GARMIN`, `BODY` or `NONE` (only the 1200 minimum); always set with a target. */
    val floorBasis: String,
)

/**
 * [state] is `OK`, `SPARSE` or `NOISY` (F24.2); [weighIns] the days with a weigh-in in the 28 days before the day. [reason] (ADR 0048 R16, additive) is
 * the F24.10 value of `NoTrend` when [state] is `SPARSE`: `FEW` (too few weigh-ins) or `SHORT` (enough weigh-ins over too short a period); null in every
 * other state. The target's slope is `WeightSlopes.before` with the weight's own limits, the same that `NoTrend` judges by, so a SPARSE grip is never
 * NOISY by that name.
 */
data class WeightGripResponse(val state: String, val weighIns: Int, val reason: String? = null)

/** ADR 0022 F23 (design D77 section 4): [kcal] is signed (negative = under the targets of the days counted), [through] is the last day of the window. */
data class WeekBalanceResponse(val kcal: Int, val countedDays: Int, val through: LocalDate)

/** [dayClass] is `REST`, `LIGHT`, `MODERATE`, `HARD` or `LONG`; [refKg] is `GOAL` or `WEIGHT`; [capped] when [g] is less than [guideG] so it fits the kcal target. */
data class FoodCarbsResponse(val g: Int, val gPerKg: Int, val guideG: Int, val capped: Boolean, val dayClass: String, val refKg: String)

/** [alcoholG] (ADR 0022 F27.5): the sum of the counted entries' known values; null when none is known and for intake source GARMIN or NONE. */
data class FoodTotalsResponse(val kcal: Double, val proteinG: Double?, val carbsG: Double?, val fatG: Double?, val alcoholG: Double? = null)

/** [carbsG] only with a carb target (`target.carbs`), else null. */
data class FoodRemainingResponse(val kcal: Double, val proteinG: Double?, val carbsG: Double? = null)

/** ADR 0022 ruling F5.1. [hidden] is ONLY the user's flag, [invalid] is S1's; an entry counts when neither is set. */
data class FoodEntryResponse(
    val id: Long,
    val date: LocalDate,
    val slot: String,
    val source: String,
    val name: String,
    val brand: String?,
    val amount: Double,
    val unit: String,
    val kcal: Double?,
    val proteinG: Double?,
    val carbsG: Double?,
    val fatG: Double?,
    val productCode: String?,
    val recipeId: String?,
    val plannedMealId: Long?,
    /** ADR 0022 F15.6: the fixed meal this entry was logged from. */
    val fixedMealId: String?,
    val per100: Per100Response?,
    val servingG: Double?,
    val servingLabel: String?,
    val editable: Boolean,
    val hidden: Boolean,
    val invalid: Boolean,
    /** ADR 0030: the portion the entry counts and how many; `amount` and `unit` stay the grams or ml. Both null for an entry without one. */
    val portion: PortionResponse? = null,
    val count: Double? = null,
    /** ADR 0022 F27: grams of alcohol of exactly this amount; null = none known. */
    val alcoholG: Double? = null,
    /** ADR 0022 F28.3: the own product of an OWN entry; null for every other source and after the product was deleted. */
    val ownProductId: Long? = null,
    /** ADR 0041: fibre, vitamins and minerals of exactly this amount, `{id: number}` of known values; null = none known. */
    val micros: Map<String, Double>? = null,
    /** ADR 0042: the NOVA group of the food and where it comes from; null = unknown. */
    val nova: NovaResponse? = null,
)

data class PlannedMealResponse(
    /** Null on a fixed meal (ADR 0022 F15.4), which has [fixedMealId] instead. */
    val plannedMealId: Long?,
    val fixedMealId: String?,
    val slot: String,
    val recipeName: String,
    val kcalPerServing: Double?,
    val proteinPerServingG: Double?,
    val logged: Boolean,
    /** ADR 0022 F35: "Niet gegeten"; always present, true only while [logged] is false. */
    val skipped: Boolean,
)

data class FoodDayResponse(
    val date: LocalDate,
    val target: FoodTargetResponse?,
    val totals: FoodTotalsResponse,
    val remaining: FoodRemainingResponse?,
    val intakeSource: String,
    val incomplete: Boolean,
    val entries: List<FoodEntryResponse>,
    val plannedMeals: List<PlannedMealResponse>,
    val offAttribution: Boolean,
    /** ADR 0022 F23: non-null exactly when the client shows the 7-day line (the server decides; clients never compute it). */
    val weekBalance: WeekBalanceResponse? = null,
    /** ADR 0033 section 9 (additive): `BODY` or `WEIGHT` when today's calorie start misses body data or a weigh-in of the last 30 days, else null. */
    val targetNeeds: String? = null,
    /** ADR 0041: the day's fibre, vitamins and minerals; null when the intake source is GARMIN or NONE. */
    val micros: MicroDayResponse? = null,
    /** ADR 0042: the day's ultra-processed share; null when the intake source is GARMIN or NONE. */
    val nova: NovaDayResponse? = null,
    /** ADR 0022 F40: `CONFIRMED | MARKED | ENOUGH | LOW`, as in the target history; null without an intake and for today and later. */
    val logStatus: String? = null,
)

data class FoodProductResponse(
    val code: String,
    val name: String,
    val brand: String?,
    val per100: Per100Response,
    val servingG: Double?,
    val servingLabel: String?,
    val unit: String,
    /** ADR 0030: the portion this product usually comes in for the person (their memory, else its serving) and how many make the default serving. */
    val portion: PortionResponse? = null,
    val count: Double? = null,
    /** ADR 0022 F28.3: `OFF` or `OWN` (the person's own product, whose [ownProductId] is its id; [code] is then its barcode, else `own:<id>`). */
    val source: String = "OFF",
    val ownProductId: Long? = null,
    /** ADR 0042 (2026-12-26): the NOVA group of an Open Food Facts product, source `OFF`; null when OFF has none and for an own product. */
    val nova: NovaResponse? = null,
)

data class FoodProductsResponse(val products: List<FoodProductResponse>)

/** `POST`/`PUT /api/food/own-products` (ADR 0022 F28.3). Numbers and the unit travel loosely so that a bad one is `400 INVALID_NUTRITION` with its field. */
data class OwnProductBody(
    val name: String? = null,
    val brand: String? = null,
    val barcode: String? = null,
    val unit: String? = null,
    val per100: OwnPer100Body? = null,
)

data class OwnPer100Body(
    val kcal: Double? = null,
    val proteinG: Double? = null,
    val carbsG: Double? = null,
    val fatG: Double? = null,
    val alcoholG: Double? = null,
)

data class RecentItemResponse(
    val name: String,
    val brand: String?,
    val source: String,
    val productCode: String?,
    val recipeId: String?,
    val amount: Double,
    val unit: String,
    val kcal: Double?,
    val proteinG: Double?,
    val carbsG: Double?,
    val fatG: Double?,
    val per100: Per100Response?,
    val portion: PortionResponse? = null,
    val count: Double? = null,
    val alcoholG: Double? = null,
    val ownProductId: Long? = null,
    /** ADR 0022 F29: the meals the item was logged in, in the order BREAKFAST, LUNCH, DINNER, SNACK. */
    val slots: List<String> = emptyList(),
    /** ADR 0041: the micros of [amount], like [alcoholG]. */
    val micros: Map<String, Double>? = null,
    /** ADR 0042: the NOVA group of the newest entry of the item. */
    val nova: NovaResponse? = null,
)

data class RecentResponse(val items: List<RecentItemResponse>)

data class FoodRecipeResponse(
    val recipeId: String,
    val name: String,
    val kcalPerServing: Double?,
    val proteinPerServingG: Double?,
    val carbsPerServingG: Double?,
    val fatPerServingG: Double?,
)

data class FoodRecipesResponse(val recipes: List<FoodRecipeResponse>)

internal fun Per100.toResponse() = Per100Response(kcal, proteinG, carbsG, fatG, alcoholG, micros.toResponse())

internal fun FoodEntry.toResponse() = FoodEntryResponse(
    id, date, slot.name, source.name, name, brand, amount, unit.wire, kcal, proteinG, carbsG, fatG, productCode, recipeId, plannedMealId, fixedMealId,
    per100?.toResponse(), servingG, servingLabel, editable, hidden, invalid, portion?.toResponse(), portionCount?.takeIf { portion != null }, alcoholG, ownProductId,
    micros.toResponse(), nova.toResponse(),
)

internal fun PlannedMealOfDay.toResponse() = PlannedMealResponse(plannedMealId, fixedMealId, slot.name, recipeName, kcalPerServing, proteinPerServingG, logged, skipped)

internal fun FoodProduct.toResponse(portion: ProductPortion? = null) =
    FoodProductResponse(code, name, brand, per100.toResponse(), servingG, servingLabel, unit.wire, portion?.size?.toResponse(), portion?.count, nova = novaGroup?.let { NovaResponse(it, "OFF") })

/** ADR 0022 F28.3: an own product as the API shows it: `code` is its barcode, else `own:<id>` (a client key, never sent anywhere); no serving. */
internal fun OwnProduct.toResponse(portion: ProductPortion? = null) =
    FoodProductResponse(code, name, brand, per100.toResponse(), null, null, unit.wire, portion?.size?.toResponse(), portion?.count, "OWN", id)

internal fun RecentItem.toResponse() =
    RecentItemResponse(name, brand, source.name, productCode, recipeId, amount, unit.wire, kcal, proteinG, carbsG, fatG, per100?.toResponse(), portion?.toResponse(), count?.takeIf { portion != null }, alcoholG, ownProductId, slots.map { it.name }, micros.toResponse(), nova.toResponse())

internal fun MealieRecipe.toFoodResponse() = FoodRecipeResponse(id, name, kcalPerServing, proteinPerServingG, carbsPerServingG, fatPerServingG)

/** One row of `GET /api/food/target/history` (ADR 0022 section 7). */
data class TargetHistoryDayResponse(
    val date: LocalDate,
    val intakeKcal: Double?,
    val complete: Boolean,
    val weightAvg7Kg: Double?,
    val expenditureKcal: Double?,
    val source: String,
    val targetKcal: Int?,
    /** ADR 0022 F22: the carb target of that day as it was stored; null when it had none. */
    val carbTargetG: Int? = null,
    /** ADR 0022 F37: Garmin's burned calories of the day, resting and active (they add up), and eaten minus burned; null = none. */
    val burnedKcal: Int? = null,
    val burnedRestingKcal: Int? = null,
    val burnedActiveKcal: Int? = null,
    val balanceKcal: Int? = null,
    /** ADR 0022 F38.5: CONFIRMED, MARKED, ENOUGH or LOW; null without an intake. Sent for every mode. */
    val logStatus: String? = null,
)

/** ADR 0022 F37.3: one ISO week starting Monday [from]; [meanBalanceKcal] is null under 4 [countedDays]. */
data class TargetHistoryWeekResponse(val from: LocalDate, val countedDays: Int, val meanBalanceKcal: Int?)

data class TargetHistoryResponse(val days: List<TargetHistoryDayResponse>, val weeks: List<TargetHistoryWeekResponse> = emptyList())

internal fun TargetHistoryDay.toResponse() = TargetHistoryDayResponse(
    date, intakeKcal, complete, weightAvg7Kg, expenditureKcal, source.name, targetKcal, carbTargetG, burnedKcal, burnedRestingKcal, burnedActiveKcal, balanceKcal, logStatus?.name,
)

internal fun TargetHistory.toResponse() = TargetHistoryResponse(days.map { it.toResponse() }, weeks.map { TargetHistoryWeekResponse(it.from, it.countedDays, it.meanBalanceKcal) })

/**
 * ADR 0048 R16: `reason` only for SPARSE. `NoTrend.NOISY` cannot come with a SPARSE grip (a SPARSE grip with enough days over a long enough
 * period has no scatter, so its floor limit is the same limit: SHORT); should it ever, it maps to null, the old sentence.
 */
internal fun WeightSlope.toGripResponse() = WeightGripResponse(
    grip.name, weighIns,
    reason = if (grip == WeightGrip.SPARSE) noTrend()?.takeIf { it != NoTrend.NOISY }?.name else null,
)

/** `target` is null when the day has none (source NONE, a day nobody computed, a later day); `remaining` follows it. */
internal fun Target.toResponse(weight: WeightSlope): FoodTargetResponse? {
    val kcal = kcal ?: return null
    val expenditure = expenditureKcal ?: return null
    return FoodTargetResponse(
        kcal, proteinG, source.name, Math.round(expenditure).toInt(), Math.round(deficitKcal).toInt(), trainingAdjustKcal, floorApplied,
        trainingMinutes, longSpreadKcal, carbGuide.name,
        carbs?.let { FoodCarbsResponse(it.g, it.gPerKg, it.guideG, it.capped, it.dayClass.name, it.refKg.name) }, carbsNone?.name,
        direction?.name, paceKgPerWeek, Math.round(surplusKcal).toInt(), paceCap?.name,
        weight.toGripResponse(), floorBasis.name,
    )
}

/**
 * `remaining` = target minus what was eaten (negative when over). Protein (ADR 0022 F8): null when the day has intake but no
 * entry states protein; with partial protein it is the target minus the known protein; nothing eaten is 0 g eaten.
 */
internal fun FoodDay.toResponse(dayTarget: DayTarget?, weekBalance: WeekBalance? = null, logStatus: LogStatus? = null): FoodDayResponse {
    val target = dayTarget?.target
    val targetKcal = target?.kcal
    return toResponse(
        target = dayTarget?.let { it.target.toResponse(it.weight) },
        remaining = targetKcal?.let { FoodRemainingResponse(it - intake.kcal, remainingProtein(target.proteinG), remainingCarbs(target.carbs?.g)) },
        weekBalance = weekBalance?.let { WeekBalanceResponse(it.kcal, it.countedDays, it.through) },
        targetNeeds = dayTarget?.needs?.name,
        logStatus = logStatus?.name,
    )
}

private fun FoodDay.remainingProtein(targetProteinG: Int?): Double? {
    val target = targetProteinG ?: return null
    val eaten = intake.proteinG ?: if (intake.source == IntakeSource.NONE) 0.0 else return null
    return target - eaten
}

/** The same rule as protein (F8) for carbs (F22): only with a carb target; null when the day has intake but no entry states carbs. */
private fun FoodDay.remainingCarbs(targetCarbsG: Int?): Double? {
    val target = targetCarbsG ?: return null
    val eaten = intake.carbsG ?: if (intake.source == IntakeSource.NONE) 0.0 else return null
    return target - eaten
}

private fun FoodDay.toResponse(
    target: FoodTargetResponse?, remaining: FoodRemainingResponse?, weekBalance: WeekBalanceResponse?, targetNeeds: String?, logStatus: String?,
) = FoodDayResponse(
    date = date,
    target = target,
    totals = FoodTotalsResponse(intake.kcal, intake.proteinG, intake.carbsG, intake.fatG, intake.alcoholG),
    remaining = remaining,
    intakeSource = intake.source.name,
    incomplete = incomplete,
    entries = entries.map { it.toResponse() },
    plannedMeals = plannedMeals.map { it.toResponse() },
    offAttribution = offAttribution,
    weekBalance = weekBalance,
    targetNeeds = targetNeeds,
    micros = intake.micros?.toResponse(),
    nova = intake.nova?.toResponse(),
    logStatus = logStatus,
)

/** `POST /api/food/estimate` (ADR 0022 section 7): items that passed S1 and the number that did not. Nothing of it is stored. */
data class FoodEstimateItemResponse(
    val name: String,
    val amount: Double,
    val unit: String,
    val kcal: Double,
    val proteinG: Double?,
    val carbsG: Double?,
    val fatG: Double?,
    /** ADR 0029: the Open Food Facts product the item was computed from; null = the model's own estimate. */
    val product: EstimateProductResponse? = null,
    /** ADR 0030: the natural portion of the item and how many; `amount` and `unit` are then count x grams (g or ml). */
    val portion: PortionResponse? = null,
    val count: Double? = null,
    val alcoholG: Double? = null,
    /** ADR 0041: `{id: number}` of the known values for exactly [amount]; null = none known. */
    val micros: Map<String, Double>? = null,
    /** ADR 0042: `{group, source: OFF|ESTIMATE}`; null = unknown. */
    val nova: NovaResponse? = null,
    /**
     * ADR 0029 P6: the products the person can choose instead, each a whole item for the same amount, then the model's own estimate (`product` null);
     * the item itself is one of them. `[]` when no product was found, and always `[]` inside an option.
     */
    val options: List<FoodEstimateItemResponse> = emptyList(),
    /** ADR 0029 P7: present (true) only when a product was named and Open Food Facts gave no answer; the item is then the model's own estimate. */
    @get:JsonInclude(JsonInclude.Include.NON_NULL) val lookupFailed: Boolean? = null,
)

data class EstimateProductResponse(val code: String, val name: String, val brand: String?)

/** [assumption] (ADR 0029): the model's one clause on what it assumed, at most 160 characters; null when it has none (always for a text estimate). */
data class FoodEstimateResponse(
    val items: List<FoodEstimateItemResponse>,
    val dropped: Int,
    val assumption: String? = null,
    /** ADR 0022 F17.1: the cleaned names of the dropped items that had a readable name (at most 10); `[]` when none. */
    val droppedNames: List<String> = emptyList(),
)

/** ADR 0022 F32.2: the entry's four macros after the fill; [filled] names what the coach supplied (proteinG, carbsG, fatG, alcoholG order). */
data class MacroEstimateResponse(val proteinG: Double?, val carbsG: Double?, val fatG: Double?, val alcoholG: Double?, val filled: List<String>)

fun MacroFilled.toResponse() = MacroEstimateResponse(proteinG, carbsG, fatG, alcoholG, filled.map { it.wire })

fun FoodEstimate.toResponse() = FoodEstimateResponse(
    items.map { it.toResponse() },
    dropped,
    assumption,
    droppedNames,
)

private fun EstimatedItem.toResponse(): FoodEstimateItemResponse = FoodEstimateItemResponse(
    name, amount, unit.wire, kcal, proteinG, carbsG, fatG, product?.let { EstimateProductResponse(it.code, it.name, it.brand) },
    portion?.toResponse(), count?.takeIf { portion != null }, alcoholG, micros.toResponse(), nova.toResponse(), options.map { it.toResponse() },
    lookupFailed = true.takeIf { lookupFailed },
)
