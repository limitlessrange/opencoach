package dev.opencoach.core.food

import dev.opencoach.core.model.UserId

/** The two errors of `POST /api/food/entries/{id}/estimate-macros` that `/estimate` does not have (ADR 0022 F32.2). The code is the enum name. */
enum class MacroEstimateError(val message: String) {
    /** 409: the entry is not eligible (wrong source, GARMIN, hidden, no name, or nothing unknown). */
    MACROS_KNOWN("This entry or item has no macros the coach can fill"),

    /** 422: the coach answered but [MacroFill] refused the result. */
    MACROS_NOT_ESTIMATED("The coach could not estimate the macros of this item"),
}

class MacroEstimateException(val error: MacroEstimateError) : RuntimeException(error.message)

/**
 * ADR 0022 F32: "Laat de coach schatten" on a logged item with unknown macros. Order: entry (404), eligibility (409
 * MACROS_KNOWN), then [FoodEstimateService.estimate] (coach, daily limit, model; an answered estimate counts also
 * when the fill is refused), then [MacroFill]. NOTHING is stored: the client saves with the entry's PATCH.
 * Both ask the model only and never Open Food Facts (ADR 0029 P5.5): a product without macros would leave nothing to fill.
 */
class FoodMacroEstimate(private val food: FoodService, private val estimates: FoodEstimateService) {
    /** @throws FoodEntryNotFoundException @throws MacroEstimateException @throws EstimateException */
    fun estimate(userId: UserId, id: Long, language: String?): MacroFilled {
        val entry = food.entry(userId, id) ?: throw FoodEntryNotFoundException()
        if (!MacroFill.eligible(entry)) throw MacroEstimateException(MacroEstimateError.MACROS_KNOWN)
        val estimate = estimates.estimate(userId, MacroFill.describe(entry, language), language, lookUp = false)
        return MacroFill.fill(entry, estimate) ?: throw MacroEstimateException(MacroEstimateError.MACROS_NOT_ESTIMATED)
    }

    /**
     * ADR 0022 F34.3: the same for an item of a fixed meal, which has no id and is not stored. Order: S1 ENTERED, eligibility
     * (409 MACROS_KNOWN), then [FoodEstimateService.estimate], then [MacroFill.fill] (422 MACROS_NOT_ESTIMATED).
     * @throws InvalidNutritionException @throws MacroEstimateException @throws EstimateException
     */
    fun estimateItem(userId: UserId, item: NutritionCandidate, language: String?): MacroFilled {
        NutritionValidator.check(item, NutritionOrigin.ENTERED).violation?.let { throw InvalidNutritionException(it.field) }
        if (!MacroFill.eligible(item)) throw MacroEstimateException(MacroEstimateError.MACROS_KNOWN)
        val estimate = estimates.estimate(userId, MacroFill.describe(item, language), language, lookUp = false)
        return MacroFill.fill(item, estimate) ?: throw MacroEstimateException(MacroEstimateError.MACROS_NOT_ESTIMATED)
    }
}
