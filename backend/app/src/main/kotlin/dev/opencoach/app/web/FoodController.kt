package dev.opencoach.app.web

import dev.opencoach.app.food.FoodAddTransactions
import dev.opencoach.app.food.FoodCopyTransactions
import dev.opencoach.app.food.SavedMealTransactions
import dev.opencoach.core.food.EntryCommand
import dev.opencoach.core.food.FoodEstimateService
import dev.opencoach.core.food.FoodMacroEstimate
import dev.opencoach.core.food.FoodPortions
import dev.opencoach.core.food.FoodProductService
import dev.opencoach.core.food.FoodService
import dev.opencoach.core.food.FoodSlot
import dev.opencoach.core.food.FoodSource
import dev.opencoach.core.food.FoodUnit
import dev.opencoach.core.food.InvalidFoodSourceException
import dev.opencoach.core.food.InvalidNutritionException
import dev.opencoach.core.food.FoundProduct
import dev.opencoach.core.food.MealRef
import dev.opencoach.core.food.Nova
import dev.opencoach.core.food.NovaEdit
import dev.opencoach.core.food.NutritionCandidate
import dev.opencoach.core.food.NutritionField
import dev.opencoach.core.food.OwnProductDraft
import dev.opencoach.core.food.OwnProductService
import dev.opencoach.core.food.Per100
import dev.opencoach.core.food.Portion
import dev.opencoach.core.food.PortionSize
import dev.opencoach.core.food.SavedMealItemEdit
import dev.opencoach.core.food.TargetService
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.DateTimeException
import java.time.LocalDate

/** `POST`/`PATCH /api/food/entries` (ADR 0022 section 7). Enums travel as text so a bad value is a 400, not a parser error. */
data class FoodEntryBody(
    val date: String? = null,
    val slot: String? = null,
    val source: String? = null,
    val name: String? = null,
    val amount: Double? = null,
    val unit: String? = null,
    val kcal: Double? = null,
    val proteinG: Double? = null,
    val carbsG: Double? = null,
    val fatG: Double? = null,
    val productCode: String? = null,
    val recipeId: String? = null,
    val plannedMealId: Long? = null,
    val servings: Double? = null,
    val hidden: Boolean? = null,
    /** ADR 0022 F15.6: with source PLANNED, logs the fixed meal of the profile. */
    val fixedMealId: String? = null,
    /** ADR 0030: with source ESTIMATE or OFF, `portion` (what ONE weighs or holds) and `count` come together and `amount` becomes count x grams on the server. */
    val portion: PortionBody? = null,
    val count: Double? = null,
    /** ADR 0022 F27.5: grams of alcohol for QUICK and ESTIMATE (ignored for computed sources); a PATCH with `kcal` and no `alcoholG` clears it. */
    val alcoholG: Double? = null,
    /** ADR 0022 F28.3: with source OWN, the product of the user; the server computes name and nutrition from it. */
    val ownProductId: Long? = null,
    /**
     * ADR 0041 V8: `{id: number}` of the known micronutrients of exactly this amount. Read for a POST with source ESTIMATE only (cleaned: an unknown
     * id or an out-of-bound value is dropped, never a 400); OFF is computed by the server, every other source and every PATCH ignores it.
     */
    val micros: Any? = null,
    /**
     * ADR 0042 section 6: POST `{group, source}` is read for ESTIMATE and QUICK only (cleaned; unreadable = stored null, never a 400); a PATCH
     * `{group: 1..4}` sets it with source USER (any `source` is ignored), `{group: null}` clears it, absent or null = unchanged.
     */
    val nova: Any? = null,
)

/** `{name, grams|null, ml|null}` of ADR 0030 section 5; exactly one of grams and ml. */
data class PortionBody(val name: String? = null, val grams: Double? = null, val ml: Double? = null)

/** [photo] (ADR 0029): the text may then be empty. */
data class FoodEstimateBody(val text: String? = null, val language: String? = null, val photo: PhotoBody? = null)

/** `POST /api/food/entries/{id}/estimate-macros` (ADR 0022 F32.2). */
data class MacroEstimateBody(val language: String? = null)

/** `POST /api/food/estimate-macros` (ADR 0022 F34.2): an item of a fixed meal as the editor shows it; the numbers and the unit travel loosely. */
data class ItemMacroEstimateBody(val language: String? = null, val item: FixedMealItemBody? = null)

/** `POST /api/food/days/{date}/copy` (ADR 0022 F20.1): `from` is the earlier day, `slot` one of the four meals. */
data class FoodCopyBody(val from: String? = null, val slot: String? = null)

data class FoodCopyResponse(val entries: List<FoodEntryResponse>)

/** `PUT /api/food/days/{date}/skips` (ADR 0022 F35.3): exactly one of the two ids, and `skipped`. */
data class FoodSkipBody(val plannedMealId: Long? = null, val fixedMealId: String? = null, val skipped: Boolean? = null)

/** `PUT /api/food/days/{date}` (ADR 0022 F38.5): exactly one of the two statements. */
data class FoodDayBody(val incomplete: Boolean? = null, val complete: Boolean? = null)

/** ADR 0022 section 7 and rulings F1 to F3: the food log, the product lookups and the user's recent items and recipes. */
@RestController
@RequestMapping("/api/food")
class FoodController(
    private val food: FoodService,
    private val products: FoodProductService,
    private val targets: TargetService,
    private val estimates: FoodEstimateService,
    private val portions: FoodPortions,
    private val copies: FoodCopyTransactions,
    private val adds: FoodAddTransactions,
    private val ownProducts: OwnProductService,
    private val macroEstimates: FoodMacroEstimate,
    private val savedMeals: SavedMealTransactions,
) {

    /** ADR 0030 section 5: the fixed list of portions in both languages. Global, no user data. */
    @GetMapping("/portions")
    fun portionList(): PortionsResponse = portionsResponse()

    /**
     * Stores nothing: the client confirms items one by one with `POST /entries` (source ESTIMATE). Only the text, the language and
     * the photo (ADR 0029, checked first: 400 PHOTO_INVALID) go to the model, and the photo is not kept.
     */
    @PostMapping("/estimate")
    fun estimate(@RequestBody body: FoodEstimateBody, http: HttpServletRequest): FoodEstimateResponse =
        estimates.estimate(http.userId(), body.text.orEmpty(), body.language, Photos.check(body.photo)).toResponse()

    @GetMapping
    fun day(@RequestParam(required = false) date: String?, http: HttpServletRequest): FoodDayResponse {
        val userId = http.userId()
        val day = date?.let(::parseDate) ?: food.today()
        val target = targets.targetOf(userId, day)
        // F23: the server decides the 7-day line; it reads the stored targets, so it comes after targetOf (which stores today's).
        return food.day(userId, day).toResponse(target, target?.target?.kcal?.let { targets.weekBalance(userId, day) }, targets.logStatusOf(userId, day))
    }

    @GetMapping("/target/history")
    fun targetHistory(@RequestParam(defaultValue = "8") weeks: String, http: HttpServletRequest): TargetHistoryResponse {
        val count = weeks.toIntOrNull()?.takeIf { it in 1..MAX_HISTORY_WEEKS } ?: throw InvalidParameterException("weeks must be 1 to $MAX_HISTORY_WEEKS")
        return targets.historyWithWeeks(http.userId(), count).toResponse()
    }

    @PostMapping("/entries")
    fun add(@RequestBody body: FoodEntryBody, http: HttpServletRequest): ResponseEntity<FoodEntryResponse> {
        val command = body.toCommand(patch = false)
        if (command.date == null) throw InvalidParameterException("date is required")
        return ResponseEntity.status(HttpStatus.CREATED).body(adds.add(http.userId(), command).first().toResponse())
    }

    @PatchMapping("/entries/{id}")
    fun update(@PathVariable id: Long, @RequestBody body: FoodEntryBody, http: HttpServletRequest): FoodEntryResponse =
        food.update(http.userId(), id, body.toCommand(patch = true)).toResponse()

    /** ADR 0022 F32: the coach splits the known kcal of a QUICK or ESTIMATE entry over its empty macros. Stores nothing: the client saves with PATCH. */
    @PostMapping("/entries/{id}/estimate-macros")
    fun estimateMacros(@PathVariable id: Long, @RequestBody body: MacroEstimateBody, http: HttpServletRequest): MacroEstimateResponse =
        macroEstimates.estimate(http.userId(), id, body.language).toResponse()

    /**
     * ADR 0022 F34.2: the same for an item of a fixed meal, as the editor holds it. Stateless: nothing is stored and nothing of the
     * person is read but what `/estimate` reads; the client saves with the profile PUT.
     */
    @PostMapping("/estimate-macros")
    fun estimateItemMacros(@RequestBody body: ItemMacroEstimateBody, http: HttpServletRequest): MacroEstimateResponse {
        val item = body.item ?: throw InvalidParameterException("item is required")
        val candidate = NutritionCandidate(
            name = item.name,
            // An absent amount or unit, or an unknown unit, is INVALID_NUTRITION field amount as F3; an absent kcal is kcal.
            amount = item.amount ?: throw InvalidNutritionException(NutritionField.AMOUNT),
            unit = item.unit?.let(FoodUnit::ofWire) ?: throw InvalidNutritionException(NutritionField.AMOUNT),
            kcal = item.kcal ?: throw InvalidNutritionException(NutritionField.KCAL),
            proteinG = item.proteinG,
            carbsG = item.carbsG,
            fatG = item.fatG,
            alcoholG = item.alcoholG,
        )
        return macroEstimates.estimateItem(http.userId(), candidate, body.language).toResponse()
    }

    @DeleteMapping("/entries/{id}")
    fun delete(@PathVariable id: Long, http: HttpServletRequest): ResponseEntity<Void> {
        food.delete(http.userId(), id)
        return ResponseEntity.noContent().build()
    }

    @PutMapping("/days/{date}")
    fun setDayStatement(@PathVariable date: String, @RequestBody body: FoodDayBody, http: HttpServletRequest): ResponseEntity<Void> {
        val day = parseDate(date)
        val incomplete = body.incomplete
        val complete = body.complete
        when {
            incomplete != null && complete == null -> food.setIncomplete(http.userId(), day, incomplete)
            complete != null && incomplete == null -> food.setComplete(http.userId(), day, complete)
            else -> throw InvalidParameterException("exactly one of incomplete and complete is required")
        }
        return ResponseEntity.noContent().build()
    }

    /** ADR 0022 F35.3: "Niet gegeten" for one planned or fixed meal of this day, or put back; 204, idempotent. Checks in order: date, body, meal. */
    @PutMapping("/days/{date}/skips")
    fun skip(@PathVariable date: String, @RequestBody body: FoodSkipBody, http: HttpServletRequest): ResponseEntity<Void> {
        val day = dayOf(date)
        val skipped = body.skipped ?: throw InvalidParameterException("skipped is required")
        val ref = when {
            body.plannedMealId != null && body.fixedMealId == null -> MealRef.Planned(body.plannedMealId)
            body.fixedMealId != null && body.plannedMealId == null -> MealRef.Fixed(body.fixedMealId)
            else -> throw InvalidParameterException("exactly one of plannedMealId and fixedMealId is required")
        }
        food.setSkipped(http.userId(), day, ref, skipped)
        return ResponseEntity.noContent().build()
    }

    /** ADR 0022 F20.1: copies the counted entries of `from`'s slot to this day's slot in one transaction; 201 with the created entries. */
    @PostMapping("/days/{date}/copy")
    fun copy(@PathVariable date: String, @RequestBody body: FoodCopyBody, http: HttpServletRequest): ResponseEntity<FoodCopyResponse> {
        val target = dayOf(date)
        val from = dayOf(body.from.orEmpty())
        val slot = FoodSlot.entries.firstOrNull { it.name == body.slot } ?: throw InvalidParameterException("slot is not one of the meals")
        val created = copies.copy(http.userId(), target, from, slot)
        return ResponseEntity.status(HttpStatus.CREATED).body(FoodCopyResponse(created.map { it.toResponse() }))
    }

    // ------------------------------------------------------------------------------------------------- saved meals (ADR 0022 F36.5)

    @GetMapping("/meals")
    fun mealList(http: HttpServletRequest): SavedMealsResponse = SavedMealsResponse(savedMeals.list(http.userId()).map { it.toResponse() })

    /** Checks in order: name, ids, MEAL_STALE, name taken (unless `replace`), limit. 201 with the meal. */
    @PostMapping("/meals")
    fun mealSave(@RequestBody body: SavedMealBody, http: HttpServletRequest): ResponseEntity<SavedMealResponse> {
        val ids = body.entryIds?.takeIf { list -> list.none { it == null } }?.filterNotNull()
        val meal = savedMeals.save(http.userId(), body.name, ids, body.replace == true)
        return ResponseEntity.status(HttpStatus.CREATED).body(meal.toResponse())
    }

    @PutMapping("/meals/{id}")
    fun mealUpdate(@PathVariable id: Long, @RequestBody body: SavedMealPutBody, http: HttpServletRequest): SavedMealResponse {
        val edits = body.items?.map { SavedMealItemEdit(it?.id, it?.amount, it?.count) } // an absent id is core's INVALID_PARAMETER, after the name and the 404
        return savedMeals.update(http.userId(), id, body.name, edits).toResponse()
    }

    @DeleteMapping("/meals/{id}")
    fun mealDelete(@PathVariable id: Long, http: HttpServletRequest): ResponseEntity<Void> {
        savedMeals.delete(http.userId(), id)
        return ResponseEntity.noContent().build()
    }

    /** Logs a saved meal on a day in a number of portions, in ONE transaction; 201 with the created entries (undo deletes their ids). Checks in order: date, body, meal, S1. */
    @PostMapping("/days/{date}/meals")
    fun mealLog(@PathVariable date: String, @RequestBody body: SavedMealLogBody, http: HttpServletRequest): ResponseEntity<FoodCopyResponse> {
        val day = dayOf(date)
        val slot = FoodSlot.entries.firstOrNull { it.name == body.slot } ?: throw InvalidParameterException("slot is not one of the meals")
        val portions = body.portions ?: throw InvalidParameterException("portions is required")
        val mealId = body.mealId ?: throw InvalidParameterException("mealId is required")
        val created = savedMeals.log(http.userId(), day, slot, mealId, portions)
        return ResponseEntity.status(HttpStatus.CREATED).body(FoodCopyResponse(created.map { it.toResponse() }))
    }

    private fun dayOf(text: String): LocalDate = try {
        LocalDate.parse(text)
    } catch (_: DateTimeException) {
        throw InvalidDateException()
    }

    /** ADR 0022 F28.3: the user's own product with that barcode first (no Open Food Facts call, nothing cached), then the cache and Open Food Facts. */
    @GetMapping("/products/barcode/{code}")
    fun barcode(@PathVariable code: String, http: HttpServletRequest): FoodProductResponse {
        val userId = http.userId()
        return when (val found = products.barcode(userId, code)) {
            is FoundProduct.Own -> found.product.toResponse(portions.forOwn(userId, listOf(found.product))[found.product.id])
            is FoundProduct.Off -> found.product.toResponse(portions.forProducts(userId, listOf(found.product))[found.product.code])
        }
    }

    // ------------------------------------------------------------------------------------------------- own products (ADR 0022 F28.3)

    @GetMapping("/own-products")
    fun ownProductList(http: HttpServletRequest): FoodProductsResponse {
        val userId = http.userId()
        val all = ownProducts.list(userId)
        val usual = portions.forOwn(userId, all)
        return FoodProductsResponse(all.map { it.toResponse(usual[it.id]) })
    }

    @PostMapping("/own-products")
    fun ownProductCreate(@RequestBody body: OwnProductBody, http: HttpServletRequest): ResponseEntity<FoodProductResponse> =
        ResponseEntity.status(HttpStatus.CREATED).body(ownProducts.create(http.userId(), body.toDraft()).toResponse())

    @PutMapping("/own-products/{id}")
    fun ownProductReplace(@PathVariable id: Long, @RequestBody body: OwnProductBody, http: HttpServletRequest): FoodProductResponse {
        val userId = http.userId()
        val product = ownProducts.replace(userId, id, body.toDraft())
        return product.toResponse(portions.forOwn(userId, listOf(product))[product.id])
    }

    @DeleteMapping("/own-products/{id}")
    fun ownProductDelete(@PathVariable id: Long, http: HttpServletRequest): ResponseEntity<Void> {
        ownProducts.delete(http.userId(), id)
        return ResponseEntity.noContent().build()
    }

    @GetMapping("/products")
    fun search(@RequestParam(required = false) q: String?, http: HttpServletRequest): FoodProductsResponse {
        val found = products.search(q.orEmpty())
        val usual = portions.forProducts(http.userId(), found)
        return FoodProductsResponse(found.map { it.toResponse(usual[it.code]) })
    }

    @GetMapping("/recent")
    fun recent(@RequestParam(defaultValue = "20") limit: Int, http: HttpServletRequest): RecentResponse {
        if (limit !in 1..MAX_RECENT) throw InvalidParameterException("limit must be 1 to $MAX_RECENT")
        return RecentResponse(food.recent(http.userId(), limit).map { it.toResponse() })
    }

    @GetMapping("/recipes")
    fun recipes(@RequestParam(required = false) q: String?, http: HttpServletRequest): FoodRecipesResponse {
        // The same rule as /products (ruling F5.2): code points after trimming.
        val text = q.orEmpty().trim()
        if (text.codePointCount(0, text.length) > FoodProductService.MAX_QUERY) {
            throw InvalidParameterException("q must be at most ${FoodProductService.MAX_QUERY} characters")
        }
        return FoodRecipesResponse(food.recipes(http.userId(), q.orEmpty()).map { it.toFoodResponse() })
    }

    private fun parseDate(text: String): LocalDate = try {
        LocalDate.parse(text)
    } catch (_: DateTimeException) {
        throw InvalidParameterException("date must be an ISO date (YYYY-MM-DD)")
    }

    /**
     * ADR 0042 N12: a PATCH `nova` is `{group: 1..4}` (set, source USER), `{group: null}` (clear) or absent/null (unchanged); a group that is
     * not an integer 1..4, or a `nova` that is not an object, is `400 INVALID_PARAMETER` here, before a [NovaEdit] exists. A POST never
     * answers 400 for it: only ESTIMATE and QUICK read `nova` (cleaned, unreadable = null) and the service ignores it for the other sources.
     */
    private fun novaEditOf(raw: Any?): NovaEdit? {
        if (raw == null) return null
        val map = raw as? Map<*, *> ?: throw InvalidParameterException("nova must be an object with a group")
        if (!map.containsKey("group")) return null
        val group = map["group"] ?: return NovaEdit(null)
        // A JSON number only: the string "3" is not an integer group.
        val valid = (group as? Number)?.let { Nova.groupOf(it) } ?: throw InvalidParameterException("nova.group must be an integer 1 to 4")
        return NovaEdit(valid)
    }

    private fun FoodEntryBody.toCommand(patch: Boolean) = EntryCommand(
        date = date?.let(::parseDate),
        slot = slot?.let { text -> FoodSlot.entries.firstOrNull { it.name == text } ?: throw InvalidParameterException("slot is not one of the meals") },
        source = source?.let { text -> FoodSource.entries.firstOrNull { it.name == text } ?: throw InvalidFoodSourceException() },
        name = name,
        amount = amount,
        // An unknown unit is rejected before S1 as INVALID_NUTRITION field amount (ruling F3).
        unit = unit?.let { FoodUnit.ofWire(it) ?: throw InvalidNutritionException(NutritionField.AMOUNT) },
        kcal = kcal,
        proteinG = proteinG,
        carbsG = carbsG,
        fatG = fatG,
        productCode = productCode,
        recipeId = recipeId,
        plannedMealId = plannedMealId,
        servings = servings,
        hidden = hidden,
        fixedMealId = fixedMealId,
        portion = portion?.let(::portionSize),
        count = count,
        alcoholG = alcoholG,
        ownProductId = ownProductId,
        micros = microsOf(micros),
        nova = if (patch) null else novaOf(nova),
        novaEdit = if (patch) novaEditOf(nova) else null,
    )

    /** An own-product body: a missing name or unit and an unknown unit are `400 INVALID_NUTRITION` (name, amount), a missing kcal is `kcal` (ADR 0022 F28.3). */
    private fun OwnProductBody.toDraft() = OwnProductDraft(
        name = name ?: throw InvalidNutritionException(NutritionField.NAME),
        brand = brand,
        barcode = barcode,
        unit = unit?.let(FoodUnit::ofWire)?.takeIf { it != FoodUnit.SERVING } ?: throw InvalidNutritionException(NutritionField.AMOUNT),
        per100 = (per100 ?: throw InvalidNutritionException(NutritionField.KCAL)).let { Per100(it.kcal, it.proteinG, it.carbsG, it.fatG, it.alcoholG) },
    )

    /** A body portion that is not a name of the fixed list with one positive number of grams or ml is INVALID_NUTRITION field amount, like an unknown unit. */
    private fun portionSize(body: PortionBody): PortionSize {
        val name = Portion.parse(body.name)?.wire ?: throw InvalidNutritionException(NutritionField.AMOUNT)
        // Out of PortionBounds (0 < size <= 500, bord and portie 1000), or grams and ml both or neither, is 400 amount.
        return PortionSize.orNull(name, body.grams, body.ml) ?: throw InvalidNutritionException(NutritionField.AMOUNT)
    }

    private companion object {
        const val MAX_RECENT = 50
        const val MAX_HISTORY_WEEKS = 26
    }
}
