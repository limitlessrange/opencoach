package dev.opencoach.core.food

import dev.opencoach.core.model.UserId
import dev.opencoach.core.planner.FixedMeal
import dev.opencoach.core.planner.PlanMeal
import dev.opencoach.core.port.CoachProfileRepository
import dev.opencoach.core.port.FoodRepository
import dev.opencoach.core.port.MealSlot
import dev.opencoach.core.port.MealieRecipe
import dev.opencoach.core.port.MealieRecipeQueries
import dev.opencoach.core.port.OwnProductRepository
import dev.opencoach.core.port.PlannedMealQueries
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToLong

/**
 * The food log use cases of ADR 0022 section 7 (F2). Every stored entry goes through S1 ([NutritionValidator]); the
 * nutrition of PLANNED, MEALIE and OFF entries is computed here from the recipe or product (client values are ignored,
 * ruling F1.5); GARMIN entries are only ever hidden. Unknown ids, also another user's, are [FoodEntryNotFoundException].
 */
@Suppress("TooManyFunctions")
class FoodService(
    private val repository: FoodRepository,
    private val planned: PlannedMealQueries,
    private val recipes: MealieRecipeQueries,
    private val products: FoodProductService,
    private val clock: Clock,
    private val zone: ZoneId,
    /** The fixed meals of ADR 0022 F15 live on the coach profile. */
    private val profiles: CoachProfileRepository,
    /** ADR 0030: the person's memory of their portions; an entry that counts a portion teaches it. */
    private val portions: FoodPortions = FoodPortions(),
    /** ADR 0022 F28: the person's own products, behind source OWN; null = none can exist (an OWN entry is then an invalid source). */
    private val ownProducts: OwnProductRepository? = null,
) {
    fun today(): LocalDate = LocalDate.now(clock.withZone(zone))

    private val copier = FoodCopy(repository, profiles, clock)

    /**
     * ADR 0022 F20: the counted entries of [from]'s [slot] copied to [date]'s slot (the caller's transaction makes it all or nothing).
     * @throws InvalidCopyDateException @throws CopyStaleException
     */
    fun copySlot(userId: UserId, date: LocalDate, from: LocalDate, slot: FoodSlot): List<FoodEntry> =
        withProducts(copier.copy(userId, today(), date, from, slot))

    /** True when [date] already holds a counted (not hidden, not invalid) entry in [slot]: what `madeFrom` of ADR 0022 F15.4 asks. */
    fun holdsEntries(userId: UserId, date: LocalDate, slot: MealSlot): Boolean =
        repository.entries(userId, date).any { it.slot.name == slot.name && !it.hidden && !it.invalid }

    private val microsFill = MicrosFill(repository, clock)

    /** ADR 0041 V18: whether [fillMicros] would change anything now. */
    fun canFillMicros(userId: UserId, date: LocalDate, slot: MealSlot, items: List<EstimatedItem>): Boolean =
        microsFill.possible(userId, date, slot.toFood(), items)

    /** ADR 0041 V18: gives what is logged of these [items] on [date] in [slot] their micros, when it has none; returns how many entries changed. */
    fun fillMicros(userId: UserId, date: LocalDate, slot: MealSlot, items: List<EstimatedItem>): Int =
        microsFill.fill(userId, date, slot.toFood(), items)

    fun day(userId: UserId, date: LocalDate): FoodDay {
        val entries = withProducts(repository.entries(userId, date))
        val intake = DayIntakeRule.of(entries.map { it.asIntake() }, repository.garminTotals(userId, date))
        val logged = repository.loggedPlannedMealIds(userId, date)
        val skips = repository.mealSkips(userId, date)
        // F15.4: the fixed meals of this weekday are listed; a plan meal in the same slot is not (the fixed meal wins).
        // F15.9: only from the day the meal was made; the past keeps its plan meals.
        val fixed = fixedMeals(userId).filter { it.appliesOn(date) }
        val fixedLogged = entries.mapNotNull { it.fixedMealId }.toSet()
        val fixedOfDay = fixed.map { meal ->
            val fixedIsLogged = meal.id in fixedLogged || (meal.madeFrom == date && entries.any { it.slot.name == meal.slot.name && !it.hidden && !it.invalid })
            PlannedMealOfDay(
                plannedMealId = null, slot = meal.slot.toFood(), recipeId = null, recipeName = meal.name, kcalPerServing = meal.kcal,
                proteinPerServingG = meal.proteinG, carbsPerServingG = meal.carbsG, fatPerServingG = meal.fatG,
                logged = fixedIsLogged, fixedMealId = meal.id, skipped = !fixedIsLogged && meal.id in skips.fixedMealIds,
            )
        }
        val fixedSlots = fixed.map { it.slot }.toSet()
        val plannedMeals = planned.mealsOn(userId, date).filter { it.slot !in fixedSlots }
        val shown = plannedMeals.map { it.recipeId }.distinct() // only the recipes this day shows, and none when it shows no meal
        val cache = if (shown.isEmpty()) emptyMap() else recipes.recipes(userId, shown).associateBy { it.id }
        val meals = (plannedMeals.map { meal ->
            val recipe = cache[meal.recipeId]
            PlannedMealOfDay(
                plannedMealId = meal.id,
                slot = meal.slot.toFood(),
                recipeId = meal.recipeId,
                recipeName = meal.recipeName,
                kcalPerServing = recipe?.kcalPerServing ?: meal.kcalPerServing,
                proteinPerServingG = recipe?.proteinPerServingG,
                carbsPerServingG = recipe?.carbsPerServingG,
                fatPerServingG = recipe?.fatPerServingG,
                logged = meal.id in logged,
                skipped = meal.id !in logged && meal.id in skips.plannedMealIds,
            )
        } + fixedOfDay).sortedBy { it.slot }
        return FoodDay(date, intake, repository.isIncomplete(userId, date), entries, meals, entries.any { it.source == FoodSource.OFF })
    }

    /** POST. @throws InvalidNutritionException @throws InvalidFoodSourceException */
    fun add(userId: UserId, command: EntryCommand): FoodEntry = addAll(userId, command).first()

    /**
     * POST: the entries a command creates, in order. ADR 0022 F21.1: a fixed meal creates one entry per item, every other source one.
     * Everything is checked before the first insert; the caller's transaction makes the inserts all or nothing.
     */
    fun addAll(userId: UserId, command: EntryCommand): List<FoodEntry> {
        val source = command.source ?: throw InvalidFoodSourceException()
        if (source == FoodSource.GARMIN) throw InvalidFoodSourceException()
        val date = command.date ?: throw InvalidFoodSourceException()
        if (source in NO_PORTIONS && (command.portion != null || command.count != null)) throw InvalidNutritionException(NutritionField.AMOUNT)
        val resolved = when (source) {
            FoodSource.PLANNED -> command.fixedMealId?.let { return insertAll(userId, fixedEntries(userId, date, it, command)) } ?: plannedEntry(userId, date, command)
            FoodSource.MEALIE -> recipeEntry(userId, date, command)
            FoodSource.OFF -> productEntry(date, command)
            FoodSource.OWN -> ownEntry(userId, date, command)
            FoodSource.QUICK -> quickEntry(date, command)
            FoodSource.ESTIMATE -> estimateEntry(date, command)
            FoodSource.GARMIN -> throw InvalidFoodSourceException()
        }
        return insertAll(userId, listOf(resolved))
    }

    private fun insertAll(userId: UserId, entries: List<NewFoodEntry>): List<FoodEntry> {
        val checked = entries.map(::validated) // all of them first: one refused item writes nothing
        val now = clock.instant()
        return checked.map { withProduct(repository.insert(userId, it, now)).also { saved -> portions.remember(userId, saved, now) } }
    }

    /**
     * PATCH: a null field is unchanged, except for QUICK/ESTIMATE nutrition: a body with `kcal` replaces all four values
     * (ADR 0022 F12.3). A GARMIN entry takes only `hidden`. @throws FoodEntryNotFoundException
     */
    fun update(userId: UserId, id: Long, command: EntryCommand): FoodEntry {
        val existing = repository.entry(userId, id) ?: throw FoodEntryNotFoundException()
        if (existing.source == FoodSource.GARMIN) {
            val hidden = command.hidden ?: return withProduct(existing)
            return withProduct(repository.setHidden(userId, id, hidden, clock.instant()) ?: throw FoodEntryNotFoundException())
        }
        val now = clock.instant()
        val saved = repository.replace(userId, id, patched(userId, existing, command), now) ?: throw FoodEntryNotFoundException()
        // A portion the person just confirmed or changed is what they mean next time; an untouched one stays as learned.
        if (command.portion != null || command.count != null) portions.remember(userId, saved, now)
        return withProduct(saved)
    }

    /** The user's own entry [id], or null (unknown, or another user's: ADR 0022 section 7). */
    fun entry(userId: UserId, id: Long, forUpdate: Boolean = false): FoodEntry? = repository.entry(userId, id, forUpdate)?.let(::withProduct)

    /**
     * What [update] would store for [command], without storing it (S1 included): the coach shows it on a card before the person taps
     * (ADR 0025 A11). @throws FoodEntryNotFoundException @throws InvalidNutritionException @throws InvalidFoodSourceException
     */
    fun previewUpdate(userId: UserId, id: Long, command: EntryCommand): FoodEntry {
        val existing = repository.entry(userId, id) ?: throw FoodEntryNotFoundException()
        if (existing.source == FoodSource.GARMIN) throw InvalidFoodSourceException()
        val next = patched(userId, existing, command)
        return existing.copy(
            date = next.date, slot = next.slot, name = next.name, amount = next.amount, unit = next.unit,
            kcal = next.kcal, proteinG = next.proteinG, carbsG = next.carbsG, fatG = next.fatG, alcoholG = next.alcoholG,
            portionName = next.portionName, portionCount = next.portionCount, micros = next.micros, nova = next.nova,
        )
    }

    /** The PATCH of a non-GARMIN entry: the replacement row, S1-checked. */
    private fun patched(userId: UserId, existing: FoodEntry, command: EntryCommand): NewFoodEntry {
        val date = command.date ?: existing.date
        val slot = command.slot ?: existing.slot
        if (existing.source in NO_PORTIONS && (command.portion != null || command.count != null)) throw InvalidNutritionException(NutritionField.AMOUNT)
        val next = when (existing.source) {
            FoodSource.PLANNED, FoodSource.MEALIE -> recomputedRecipe(userId, existing, date, slot, command)
            FoodSource.OFF -> recomputedProduct(existing, date, slot, command)
            FoodSource.OWN -> recomputedOwn(existing, date, slot, command)
            FoodSource.QUICK -> editedFree(existing, date, slot, command, quick = true)
            FoodSource.ESTIMATE -> editedFree(existing, date, slot, command, quick = false)
            FoodSource.GARMIN -> throw FoodEntryNotFoundException()
        }
        // ADR 0042 N7: whatever the source recomputed, the stored NOVA is kept (never re-derived from the product); only the person's explicit edit changes it.
        val edit = command.novaEdit
        val nova = if (edit == null) existing.nova else edit.group?.let { Nova(it, NovaSource.USER) }
        return validated(next.copy(nova = nova))
    }

    /** DELETE of the user's own entry. A GARMIN entry is only hidden, never deleted: [InvalidFoodSourceException]. */
    fun delete(userId: UserId, id: Long) {
        val existing = repository.entry(userId, id) ?: throw FoodEntryNotFoundException()
        if (existing.source == FoodSource.GARMIN) throw InvalidFoodSourceException()
        if (!repository.delete(userId, id)) throw FoodEntryNotFoundException()
    }

    fun setIncomplete(userId: UserId, date: LocalDate, incomplete: Boolean) = repository.setIncomplete(userId, date, incomplete, clock.instant())

    /** ADR 0022 F38.2: "everything is logged"; wins over the guess, and a later change of the day's food leaves it as it is. */
    fun setComplete(userId: UserId, date: LocalDate, complete: Boolean) = repository.setComplete(userId, date, complete, clock.instant())

    /**
     * ADR 0022 F35: marks the meal [ref] of [date] "Niet gegeten" or puts it back; idempotent. The meal must be among that date's
     * planned meals of this user (also when it is logged: the stored skip is then ignored). @throws MealNotFoundException
     */
    fun setSkipped(userId: UserId, date: LocalDate, ref: MealRef, skipped: Boolean) {
        val known = day(userId, date).plannedMeals.any {
            when (ref) {
                is MealRef.Planned -> it.plannedMealId == ref.plannedMealId
                is MealRef.Fixed -> it.fixedMealId == ref.fixedMealId
            }
        }
        if (!known) throw MealNotFoundException()
        repository.setMealSkipped(userId, date, ref, skipped, clock.instant())
    }

    /**
     * Distinct by (source, product | recipe | name), newest first; no external call. ADR 0022 F29: each item also carries the meals it
     * was logged in. Once [limit] distinct items are kept no new item is added, but the scan of the newest [RECENT_SCAN] entries goes
     * on to complete the meals of the kept items (the items, their order and their values stay those of their newest entry).
     */
    fun recent(userId: UserId, limit: Int): List<RecentItem> {
        val entries = withProducts(repository.recentEntries(userId, RECENT_SCAN))
        // F28.3: an OWN item is listed only while its product exists, with the product as it is now (read once, only when an OWN entry shows up).
        val liveOwn by lazy { ownProducts?.list(userId).orEmpty().associateBy { it.id } }
        val seen = LinkedHashMap<String, RecentItem>()
        val slots = HashMap<String, MutableSet<FoodSlot>>()
        for (e in entries) {
            if (e.fixedMealId != null) continue // already one tap on the day page; a recipe-less PLANNED entry has no key here
            val source = if (e.source == FoodSource.PLANNED) FoodSource.MEALIE else e.source
            val key: String
            val item: () -> RecentItem
            if (source == FoodSource.OWN) {
                val live = e.ownProductId?.let { liveOwn[it] } ?: continue
                if (live.unit != e.unit) continue // the product's unit changed since: the entry's amount no longer fits it, so it is not offered
                key = "OWN|${live.id}"
                item = {
                    RecentItem(
                        live.name, live.brand, source, null, null, e.amount, e.unit, e.kcal, e.proteinG, e.carbsG, e.fatG, live.per100, e.portion, e.portionCount, e.alcoholG,
                        ownProductId = live.id, micros = e.micros, nova = e.nova,
                    )
                }
            } else {
                key = when (source) {
                    FoodSource.OFF -> "OFF|${e.productCode}"
                    FoodSource.MEALIE -> "MEALIE|${e.recipeId}"
                    else -> "$source|${e.name}"
                }
                item = { RecentItem(e.name, e.brand, source, e.productCode, e.recipeId, e.amount, e.unit, e.kcal, e.proteinG, e.carbsG, e.fatG, e.per100, e.portion, e.portionCount, e.alcoholG, micros = e.micros, nova = e.nova) }
            }
            if (key !in seen) {
                if (seen.size >= limit) continue // F29: no new item after the limit; the entry could only have completed a kept item's meals
                seen[key] = item()
            }
            slots.getOrPut(key) { java.util.EnumSet.noneOf(FoodSlot::class.java) } += e.slot
        }
        return seen.map { (key, item) -> item.copy(slots = slots[key].orEmpty().toSortedSet()) }
    }

    /** The user's Mealie cache filtered by [query] (a part of the name, any case; blank = all), at most 20. No external call. */
    fun recipes(userId: UserId, query: String): List<MealieRecipe> {
        val text = query.trim()
        return recipes.recipes(userId).filter { text.isEmpty() || it.name.contains(text, ignoreCase = true) }.take(MAX_RECIPES)
    }

    // ------------------------------------------------------------------------------------------------- sources

    private fun fixedMeals(userId: UserId): List<FixedMeal> = profiles.find(userId)?.fixedMeals.orEmpty()

    /**
     * ADR 0022 F21.1: one entry per item of a fixed meal, in the meal's item order: the item's name, amount, unit, kcal and macros
     * (unknown stays null), source PLANNED; whatever nutrition the client sent is ignored. An id the profile does not hold (also
     * another user's) or a meal without items is [InvalidFoodSourceException].
     */
    private fun fixedEntries(userId: UserId, date: LocalDate, fixedMealId: String, c: EntryCommand): List<NewFoodEntry> {
        val meal = fixedMeals(userId).firstOrNull { it.id == fixedMealId } ?: throw InvalidFoodSourceException()
        if (meal.items.isEmpty()) throw InvalidFoodSourceException()
        return meal.items.map { item ->
            NewFoodEntry(
                date, c.slot ?: meal.slot.toFood(), FoodSource.PLANNED, clip(item.name), item.amount, item.unit,
                round1(item.kcal), item.proteinG?.let(::round1), item.carbsG?.let(::round1), item.fatG?.let(::round1),
                null, null, null, fixedMealId, alcoholG = item.alcoholG?.let(::round1),
                // ADR 0041 V15: the item's micros are for its amount, which is the logged amount: copied (bounded again), not recomputed.
                micros = MicroBounds.limit(item.micros)?.rounded(),
                nova = item.nova?.let { Nova.of(it.group, it.source) }, // ADR 0042 row 8: the item's group, as is (cleaned again)
            )
        }
    }

    private fun plannedEntry(userId: UserId, date: LocalDate, c: EntryCommand): NewFoodEntry {
        val meal = c.plannedMealId?.let { planned.meal(userId, it) }?.takeIf { it.date == date } ?: throw InvalidFoodSourceException()
        val servings = postedServings(c)
        val perServing = perServing(recipesById(userId)[meal.recipeId], meal)
        return fromRecipe(date, c.slot ?: meal.slot.toFood(), FoodSource.PLANNED, meal.recipeName, meal.recipeId, meal.id, servings, perServing)
    }

    private fun recipeEntry(userId: UserId, date: LocalDate, c: EntryCommand): NewFoodEntry {
        val recipe = c.recipeId?.let { recipesById(userId)[it] } ?: throw InvalidFoodSourceException()
        return fromRecipe(
            date, c.slot ?: throw InvalidFoodSourceException(), FoodSource.MEALIE, recipe.name, recipe.id, null,
            postedServings(c), perServing(recipe, null),
        )
    }

    /** POST servings (ruling F6.1): `servings ?: amount` (a serving amount); both given and different is [InvalidNutritionException] `amount`. */
    private fun postedServings(c: EntryCommand): Double {
        val amount = c.amount?.takeIf { c.unit == null || c.unit == FoodUnit.SERVING }
        if (c.servings != null && amount != null && c.servings != amount) throw InvalidNutritionException(NutritionField.AMOUNT)
        return c.servings ?: amount ?: DEFAULT_SERVINGS
    }

    private fun productEntry(date: LocalDate, c: EntryCommand): NewFoodEntry {
        val code = c.productCode ?: throw InvalidFoodSourceException()
        val product = repository.products(listOf(code))[code]?.product ?: throw InvalidFoodSourceException()
        val counted = counted(c, null)
        val entry = fromProduct(date, c.slot ?: throw InvalidFoodSourceException(), product, counted?.amount ?: c.amount, counted?.unit ?: c.unit)
        return if (counted == null) entry else entry.copy(portionName = counted.name, portionCount = counted.count)
    }

    /**
     * ADR 0022 F28.3: an entry of the person's own product. The server computes the nutrition from the product's per 100 times the amount (client
     * nutrition and name are ignored, like OFF); an unknown or another user's product is [InvalidFoodSourceException].
     */
    private fun ownEntry(userId: UserId, date: LocalDate, c: EntryCommand): NewFoodEntry {
        val product = c.ownProductId?.let { ownProducts?.find(userId, it) } ?: throw InvalidFoodSourceException()
        val counted = counted(c, null)
        val entry = fromOwn(date, c.slot ?: throw InvalidFoodSourceException(), product.name, product.snapshot(), product.id, counted?.amount ?: c.amount, counted?.unit ?: c.unit)
        return if (counted == null) entry else entry.copy(portionName = counted.name, portionCount = counted.count)
    }

    private fun quickEntry(date: LocalDate, c: EntryCommand): NewFoodEntry {
        if (c.portion != null || c.count != null) throw InvalidNutritionException(NutritionField.AMOUNT) // ADR 0030: only OFF and ESTIMATE entries count portions
        return NewFoodEntry(
            date, c.slot ?: throw InvalidFoodSourceException(), FoodSource.QUICK, c.name.orEmpty().trim(), QUICK_AMOUNT, FoodUnit.SERVING,
            c.kcal ?: throw InvalidNutritionException(NutritionField.KCAL), c.proteinG, c.carbsG, c.fatG, null, null, null,
            alcoholG = c.alcoholG, nova = c.nova?.let { Nova.of(it.group, it.source) }, // ADR 0042 row 5: only a recent re-add sends one
        )
    }

    private fun estimateEntry(date: LocalDate, c: EntryCommand): NewFoodEntry {
        val counted = counted(c, null)
        val kcal = c.kcal ?: throw InvalidNutritionException(NutritionField.KCAL)
        val micros = MicroBounds.limit(c.micros)?.rounded() // ADR 0041 V8: the client's micros of an estimate, kept as far as they are plausible
        return NewFoodEntry(
            date, c.slot ?: throw InvalidFoodSourceException(), FoodSource.ESTIMATE, c.name.orEmpty().trim(),
            counted?.amount ?: c.amount ?: throw InvalidNutritionException(NutritionField.AMOUNT),
            counted?.unit ?: c.unit ?: throw InvalidNutritionException(NutritionField.AMOUNT),
            kcal, c.proteinG, c.carbsG, c.fatG, null, null, null,
            portionName = counted?.name, portionCount = counted?.count,
            portionNutrition = counted?.let { PortionNutrition.of(kcal, c.proteinG, c.carbsG, c.fatG, it.count, c.alcoholG, micros) },
            alcoholG = c.alcoholG, micros = micros,
            nova = c.nova?.let { Nova.of(it.group, it.source) }, // ADR 0042 row 4: the client's group and source, cleaned
        )
    }

    /** What a command that counts a portion says: the portion, how many, and the amount the server computes from them (ADR 0030 section 5). */
    private class Counted(val name: String, val count: Double, val amount: Double, val unit: FoodUnit, val perPortionSize: Double)

    /**
     * Null when the command counts no portion. [existing] (a PATCH) lets a body with only `count` reuse the grams the entry already has.
     * A portion without a count, an unknown portion or a non-positive number is [InvalidNutritionException] `amount`.
     */
    private fun counted(c: EntryCommand, existing: FoodEntry?): Counted? {
        if (c.portion == null && c.count == null) return null
        val size = c.portion ?: existing?.portion ?: throw InvalidNutritionException(NutritionField.AMOUNT)
        val count = c.count ?: throw InvalidNutritionException(NutritionField.AMOUNT)
        val portion = Portion.parse(size.name) ?: throw InvalidNutritionException(NutritionField.AMOUNT)
        if (!PortionBounds.countOk(count)) throw InvalidNutritionException(NutritionField.AMOUNT) // the size is within PortionBounds by construction
        return Counted(portion.wire, count, portionAmount(count, size), size.unit, size.perPortion)
    }

    /**
     * The portion an edited entry keeps: a new count wins; a new amount in the same unit becomes the matching count of the grams it has;
     * a different unit drops the portion (the amount is then no longer a count of it); anything else leaves it as it was.
     */
    private fun keptPortion(e: FoodEntry, counted: Counted?, amount: Double, unit: FoodUnit): Pair<String?, Double?> {
        if (counted != null) return counted.name to counted.count
        val size = e.portion ?: return null to null
        if (unit != size.unit) return null to null
        if (amount == e.amount) return e.portionName to e.portionCount
        return size.name to (amount / size.perPortion * COUNT_ROUND).roundToLong() / COUNT_ROUND
    }

    private fun recomputedRecipe(userId: UserId, e: FoodEntry, date: LocalDate, slot: FoodSlot, c: EntryCommand): NewFoodEntry {
        if (e.fixedMealId != null && e.unit != FoodUnit.SERVING) {
            // ADR 0022 F21.1: a line of a fixed meal is one item in its own unit; a new amount in that unit scales what it holds.
            val amount = c.amount?.takeIf { c.unit == null || c.unit == e.unit } ?: e.amount
            val per = perServingOf(e)
            return NewFoodEntry(
                date, slot, e.source, e.name, amount, e.unit, round1(per.kcal * amount), per.proteinG?.let { round1(it * amount) },
                per.carbsG?.let { round1(it * amount) }, per.fatG?.let { round1(it * amount) }, null, null, null, e.fixedMealId,
                alcoholG = per.alcoholG?.let { round1(it * amount) },
                micros = e.micros.scaledBy(amount / e.amount)?.rounded(), // V15 + V8: the stored micros scale with the amount (per.* above guarantees e.amount > 0)
            )
        }
        val servings = c.servings ?: c.amount?.takeIf { c.unit == null || c.unit == FoodUnit.SERVING } ?: e.amount
        if (e.fixedMealId != null) {
            // A fixed-meal entry has no recipe: what it holds per serving stands (a slot or date move, or a different number of servings).
            return fromRecipe(date, slot, e.source, e.name, "", null, servings, perServingOf(e)).copy(fixedMealId = e.fixedMealId, micros = e.micros.scaledBy(servings / e.amount)?.rounded())
        }
        val recipe = e.recipeId?.let { recipesById(userId)[it] }
        // The recipe is gone from Mealie (or has no calories any more): what the entry itself holds per serving still stands.
        val perServing = if (recipe != null && recipe.kcalPerServing != null) perServing(recipe, null) else perServingOf(e)
        return fromRecipe(date, slot, e.source, e.name, e.recipeId.orEmpty(), e.plannedMealId, servings, perServing)
    }

    private fun recomputedProduct(e: FoodEntry, date: LocalDate, slot: FoodSlot, c: EntryCommand): NewFoodEntry {
        val product = e.productCode?.let { repository.products(listOf(it))[it]?.product } ?: throw InvalidFoodSourceException()
        val counted = counted(c, e)
        val amount = counted?.amount ?: c.amount ?: e.amount
        val unit = counted?.unit ?: c.unit ?: e.unit
        val (portionName, portionCount) = keptPortion(e, counted, amount, unit)
        return fromProduct(date, slot, product, amount, unit).copy(portionName = portionName, portionCount = portionCount)
    }

    /** ADR 0022 F28.3: an OWN entry recomputes from the snapshot it carries, never from the live product; the name stays. */
    private fun recomputedOwn(e: FoodEntry, date: LocalDate, slot: FoodSlot, c: EntryCommand): NewFoodEntry {
        val snapshot = e.ownSnapshot ?: throw InvalidFoodSourceException()
        val counted = counted(c, e)
        val amount = counted?.amount ?: c.amount ?: e.amount
        val unit = counted?.unit ?: c.unit ?: e.unit
        val (portionName, portionCount) = keptPortion(e, counted, amount, unit)
        return fromOwn(date, slot, e.name, snapshot, e.ownProductId, amount, unit).copy(portionName = portionName, portionCount = portionCount)
    }

    private fun editedFree(e: FoodEntry, date: LocalDate, slot: FoodSlot, c: EntryCommand, quick: Boolean): NewFoodEntry {
        val counted = counted(c, e)
        if (quick && counted != null) throw InvalidNutritionException(NutritionField.AMOUNT)
        val amount = if (quick) QUICK_AMOUNT else counted?.amount ?: c.amount ?: e.amount
        val unit = if (quick) FoodUnit.SERVING else counted?.unit ?: c.unit ?: e.unit
        val (portionName, portionCount) = if (quick) null to null else keptPortion(e, counted, amount, unit)
        val oldKcal = e.kcal ?: throw InvalidNutritionException(NutritionField.KCAL)
        // A count edit with no nutrition in the body multiplies the nutrition of ONE portion (stored unrounded, so 3 -> 7 -> 3 does not drift)
        // and rounds only the result. An entry that has none yet (stored before, or without a portion) is derived from what it holds.
        val perPortion = if (counted != null && c.kcal == null && portionCount != null) {
            // ADR 0041 V8: the micros of ONE portion come from portion_nutrition like the macros (derived from the entry when it has none).
            val own = e.portionNutrition ?: e.portionCount?.takeIf { it > 0.0 }?.let { PortionNutrition.of(oldKcal, e.proteinG, e.carbsG, e.fatG, it, e.alcoholG, e.micros) }
            val oldSize = e.portion?.takeIf { it.unit == unit }
            val sizeRatio = oldSize?.let { counted.perPortionSize / it.perPortion } ?: 1.0
            own?.scaled(sizeRatio) ?: PortionNutrition.of(oldKcal, e.proteinG, e.carbsG, e.fatG, 1.0, e.alcoholG, e.micros).scaled(if (e.amount > 0.0) amount / e.amount / portionCount else 1.0)
        } else {
            null
        }
        val totals = perPortion?.times(portionCount ?: 1.0) ?: PortionNutrition(
            c.kcal ?: oldKcal,
            // ADR 0022 F12.3 (amended by F27.5): a body with kcal replaces all five values (null = unknown or none); without kcal nutrition stays.
            if (c.kcal != null) c.proteinG else e.proteinG, if (c.kcal != null) c.carbsG else e.carbsG, if (c.kcal != null) c.fatG else e.fatG,
            if (c.kcal != null) c.alcoholG else e.alcoholG,
            // ADR 0041 V8: the client's micros are ignored; micros follow the kcal: they scale with the amount only when the body carries new
            // nutrition (the count path above recomputes its own); an amount edit that keeps the stored kcal keeps the stored micros. A new unit clears them.
            if (quick || unit != e.unit) null else if (amount == e.amount || c.kcal == null) e.micros else e.micros.scaledBy(if (e.amount > 0.0) amount / e.amount else Double.NaN)?.rounded(),
        )
        val storedPerPortion = when {
            portionName == null || portionCount == null -> null
            perPortion != null -> perPortion
            c.kcal == null && portionCount == e.portionCount && e.portionNutrition != null -> e.portionNutrition // a move or rename keeps the learned numbers
            else -> PortionNutrition.of(totals.kcal, totals.proteinG, totals.carbsG, totals.fatG, portionCount, totals.alcoholG, totals.micros)
        }
        return NewFoodEntry(
            date, slot, e.source, (c.name ?: e.name).trim(), amount, unit, totals.kcal, totals.proteinG, totals.carbsG, totals.fatG, null, null, null,
            portionName = portionName, portionCount = portionCount, portionNutrition = storedPerPortion, alcoholG = totals.alcoholG, micros = totals.micros,
        )
    }

    // ------------------------------------------------------------------------------------------------- computing

    private class PerServing(val kcal: Double, val proteinG: Double?, val carbsG: Double?, val fatG: Double?, val alcoholG: Double? = null)

    /** A recipe (or, without it, the planned meal's snapshot) per serving; no calories means it cannot be logged as that source (ruling F1.6). */
    private fun perServing(recipe: MealieRecipe?, meal: PlanMeal?): PerServing {
        val kcal = recipe?.kcalPerServing ?: meal?.kcalPerServing ?: throw InvalidFoodSourceException()
        return PerServing(kcal, recipe?.proteinPerServingG, recipe?.carbsPerServingG, recipe?.fatPerServingG)
    }

    private fun perServingOf(e: FoodEntry): PerServing {
        val kcal = e.kcal ?: throw InvalidFoodSourceException()
        if (e.amount <= 0.0) throw InvalidFoodSourceException()
        return PerServing(kcal / e.amount, e.proteinG?.div(e.amount), e.carbsG?.div(e.amount), e.fatG?.div(e.amount), e.alcoholG?.div(e.amount))
    }

    @Suppress("LongParameterList")
    private fun fromRecipe(
        date: LocalDate, slot: FoodSlot, source: FoodSource, name: String, recipeId: String, plannedMealId: Long?, servings: Double, per: PerServing,
    ) = NewFoodEntry(
        date, slot, source, clip(name), servings, FoodUnit.SERVING,
        round1(per.kcal * servings), per.proteinG?.let { round1(it * servings) }, per.carbsG?.let { round1(it * servings) }, per.fatG?.let { round1(it * servings) },
        null, recipeId.takeIf { it.isNotEmpty() }, plannedMealId,
        alcoholG = per.alcoholG?.let { round1(it * servings) },
    )

    private fun fromProduct(date: LocalDate, slot: FoodSlot, product: FoodProduct, amount: Double?, unit: FoodUnit?): NewFoodEntry {
        val kcalPer100 = product.per100.kcal ?: throw InvalidFoodSourceException()
        val chosenUnit = unit ?: product.unit
        val chosenAmount = amount ?: throw InvalidNutritionException(NutritionField.AMOUNT)
        // Amount in the product's own unit, or in servings of servingG; a g amount for a ml product (or the reverse) is a client bug.
        val base = when (chosenUnit) {
            product.unit -> chosenAmount
            FoodUnit.SERVING -> chosenAmount * (product.servingG ?: throw InvalidNutritionException(NutritionField.AMOUNT))
            else -> throw InvalidNutritionException(NutritionField.AMOUNT)
        }
        val factor = base / PER_100
        val kcal = round1(kcalPer100 * factor)
        // F27.2 (lead ruling): Open Food Facts data whose alcohol fails its own check loses the alcohol, not the product.
        val alcohol = product.per100.alcoholG?.let { round1(it * factor) }?.takeIf { NutritionValidator.alcoholFits(it, kcal) }
        return NewFoodEntry(
            date, slot, FoodSource.OFF, clip(product.name), chosenAmount, chosenUnit,
            kcal, product.per100.proteinG?.let { round1(it * factor) }, product.per100.carbsG?.let { round1(it * factor) },
            product.per100.fatG?.let { round1(it * factor) }, product.code, null, null,
            alcoholG = alcohol,
            // ADR 0041 section 3: the SERVER computes the micros from the cached product; whatever a client sent is not read.
            micros = MicroBounds.limit(product.per100.micros.scaledBy(factor))?.rounded(),
            // ADR 0042 section 2: the SERVER reads the group from the cached product (source OFF); a client value is never read. None = unknown.
            nova = product.novaGroup?.let { Nova.of(it, NovaSource.OFF) },
        )
    }

    /**
     * The nutrition of [amount] of an own product as the [snapshot] holds it. The unit must be the product's: `serving` or the other of g and ml
     * is [InvalidNutritionException] `amount` (an own product has no serving size).
     */
    private fun fromOwn(date: LocalDate, slot: FoodSlot, name: String, snapshot: OwnSnapshot, productId: Long?, amount: Double?, unit: FoodUnit?): NewFoodEntry {
        val kcalPer100 = snapshot.per100.kcal ?: throw InvalidFoodSourceException()
        val chosenUnit = unit ?: snapshot.unit
        if (chosenUnit != snapshot.unit) throw InvalidNutritionException(NutritionField.AMOUNT)
        val chosenAmount = amount ?: throw InvalidNutritionException(NutritionField.AMOUNT)
        val factor = chosenAmount / PER_100
        val per = snapshot.per100
        return NewFoodEntry(
            date, slot, FoodSource.OWN, clip(name), chosenAmount, chosenUnit,
            round1(kcalPer100 * factor), per.proteinG?.let { round1(it * factor) }, per.carbsG?.let { round1(it * factor) }, per.fatG?.let { round1(it * factor) },
            null, null, null,
            alcoholG = per.alcoholG?.let { round1(it * factor) }, ownProductId = productId, ownSnapshot = snapshot,
        )
    }

    /** S1, the one predicate; [InvalidNutritionException] carries the field. */
    private fun validated(e: NewFoodEntry): NewFoodEntry {
        val converted = e.source == FoodSource.OFF || e.source == FoodSource.MEALIE || e.source == FoodSource.PLANNED || e.source == FoodSource.OWN
        val origin = if (converted) NutritionOrigin.CONVERTED else NutritionOrigin.ENTERED
        return checkedForStorage(e, origin)
    }

    // ------------------------------------------------------------------------------------------------- helpers

    private fun recipesById(userId: UserId): Map<String, MealieRecipe> = recipes.recipes(userId).associateBy { it.id }

    internal fun withProducts(entries: List<FoodEntry>): List<FoodEntry> {
        val codes = entries.mapNotNull { it.productCode }.distinct()
        val stored = if (codes.isEmpty()) emptyMap() else repository.products(codes)
        return entries.map { e ->
            val snapshot = e.ownSnapshot
            when {
                // ADR 0022 F28.3: an OWN entry shows the product as it was when it was made; it has no productCode, so no OFF product is attached to it.
                e.source == FoodSource.OWN && snapshot != null -> e.copy(per100 = snapshot.per100, brand = snapshot.brand)
                else -> e.productCode?.let { stored[it] }?.let { e.copy(per100 = it.product.per100, brand = it.product.brand, servingG = it.product.servingG, servingLabel = it.product.servingLabel) } ?: e
            }
        }
    }

    private fun withProduct(entry: FoodEntry): FoodEntry = withProducts(listOf(entry)).single()

    private fun clip(text: String): String {
        val trimmed = text.trim()
        return if (trimmed.codePointCount(0, trimmed.length) <= NutritionValidator.MAX_NAME_CODE_POINTS) trimmed
        else trimmed.substring(0, trimmed.offsetByCodePoints(0, NutritionValidator.MAX_NAME_CODE_POINTS))
    }

    private fun round1(value: Double) = (value * 10.0).roundToLong() / 10.0

    private fun MealSlot.toFood() = FoodSlot.valueOf(name)

    private companion object {
        const val DEFAULT_SERVINGS = 1.0
        const val QUICK_AMOUNT = 1.0
        const val PER_100 = 100.0
        const val COUNT_ROUND = 100.0

        /** ADR 0030: recipes and planned meals count servings, a quick entry is one thing; only OFF and ESTIMATE entries count a portion. */
        val NO_PORTIONS = setOf(FoodSource.PLANNED, FoodSource.MEALIE, FoodSource.QUICK)
        const val RECENT_SCAN = 300
        const val MAX_RECIPES = 20
    }
}
