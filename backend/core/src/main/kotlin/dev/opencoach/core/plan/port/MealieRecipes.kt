package dev.opencoach.core.plan.port

import dev.opencoach.core.model.UserId

/** A recipe of the user's Mealie (ADR 0021 section 6.3). [kcalPerServing] is null when Mealie holds no numeric value. */
data class MealieRecipe(
    val id: String,
    val slug: String?,
    val name: String,
    val tags: List<String>,
    val kcalPerServing: Double?,
    /** ADR 0022 section 4: Mealie's `proteinContent`, `carbohydrateContent`, `fatContent` per serving when numeric. */
    val proteinPerServingG: Double? = null,
    val carbsPerServingG: Double? = null,
    val fatPerServingG: Double? = null,
)

/** Outbound read port: the cached Mealie recipes of the user. Empty when Mealie is not linked. */
interface MealieRecipeQueries {
    fun recipes(userId: UserId): List<MealieRecipe>

    /** Only the recipes whose id is in [ids] (the ones a screen references); ids Mealie no longer holds are absent. */
    fun recipes(userId: UserId, ids: Collection<String>): List<MealieRecipe> =
        if (ids.isEmpty()) emptyList() else ids.toSet().let { wanted -> recipes(userId).filter { it.id in wanted } }
}
