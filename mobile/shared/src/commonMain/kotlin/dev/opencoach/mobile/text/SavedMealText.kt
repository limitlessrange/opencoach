package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.FoodDay
import dev.opencoach.mobile.api.FoodEntry
import dev.opencoach.mobile.api.FoodSource
import dev.opencoach.mobile.api.MealSlot
import dev.opencoach.mobile.api.PortionWords
import dev.opencoach.mobile.api.SavedMeal
import dev.opencoach.mobile.api.SavedMealItem
import dev.opencoach.mobile.api.SavedMealItemPut
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.food
import dev.opencoach.mobile.i18n.plan
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

// "Mijn maaltijden" (ADR 0022 F36, docs/design/v4/saved-meals.md D97): every decision a screen makes about saved meals is a pure function
// here (which entries can be saved, the ticks, the half steps of the portions, the filter, the row line, the change page's body, the
// words of each error). The stores in `state/SavedMeals*.kt` only run requests and keep state; the screens only draw what these return.

/** What the app knows of the list (D97 3, the `savedMeals` table). */
sealed interface MealsState {
    /** The first read has not answered: no door, no verb. */
    data object Unknown : MealsState
    /** 404 on the list with no list read before: an older server, no door, no verb, no group in Zoeken. */
    data object Unsupported : MealsState
    data class Loaded(val meals: List<SavedMeal>) : MealsState
    /** A read failed: [earlier] is the last list that was read (null = none ever). */
    data class Failed(val earlier: List<SavedMeal>?) : MealsState
}

/** The meals the app can show now: the list, or the earlier list of a failed read; null = none known. */
val MealsState.known: List<SavedMeal>? get() = when (this) {
    is MealsState.Loaded -> meals
    is MealsState.Failed -> earlier
    MealsState.Unknown, MealsState.Unsupported -> null
}

/** The door "Mijn maaltijden  4 ›" on the root of the add flow. */
sealed interface DoorView {
    data object None : DoorView
    data class Count(val n: Int) : DoorView
    /** FAILED with nothing known: the label and `food.row.unavailable`. */
    data object Unavailable : DoorView
}

/** One row of the save form: a saveable entry of the slot and whether it is ticked. */
data class TickRow(val entry: FoodEntry, val ticked: Boolean)

/** The words of one tick row of the save form. [amount] is null for a QUICK entry. */
data class TickLine(val name: String, val amount: String?, val kcal: String, val spoken: String)

/** An item of the log step as it will land (times the portions). [amount] is null for a QUICK item. */
data class LoggedItem(val id: Long, val name: String, val amount: String?, val kcal: String, val spoken: String)

/** The list page as it is drawn: [rows] in the order on screen after the filter. */
data class MealListView(val rows: List<SavedMeal>, val total: Int, val filterShown: Boolean, val noMatch: Boolean)

/** How the size of an item of the change page is edited. */
enum class ItemKind { QUICK, COUNT, AMOUNT }

/** A row of the change page: the stored item, the size text as typed, and the text it opened with (an untouched text IS the stored size). */
data class EditRow(val item: SavedMealItem, val text: String, val opened: String)

/** Where a failed save lands (D97 6). */
sealed interface SaveIssue {
    /** Under the name field; focus there. */
    data class NameLine(val key: String) : SaveIssue
    /** 409 SAVED_MEAL_NAME_TAKEN: the replace question. */
    data object Taken : SaveIssue
    /** 409 MEAL_STALE. */
    data object Stale : SaveIssue
    /** Above the buttons. */
    data class General(val key: String) : SaveIssue
}

/** Where a failed log ("+" or Toevoegen) or change lands (D97 6). */
sealed interface MealIssue {
    /** 404 SAVED_MEAL_NOT_FOUND: the meal is gone. */
    data object Gone : MealIssue
    /** 400 INVALID_NUTRITION: `food.meals.tooMuch` under Porties (a "+" says `food.saveFailed`). */
    data object TooMuch : MealIssue
    /** 400 INVALID_PARAMETER on a PUT: the list changed under the page. */
    data object Stale : MealIssue
    /** Under the name of the change page. */
    data class NameLine(val key: String) : MealIssue
    /** Above the buttons. */
    data class General(val key: String) : MealIssue
}

object SavedMealText {
    const val NAME_MAX = 120
    const val ITEMS_MAX = 30
    /** The filter box shows with more than this many meals. */
    const val FILTER_OVER = 8
    /** Zoeken lists matching meals from this many characters, at most [SEARCH_MAX]. */
    const val SEARCH_MIN = 2
    const val SEARCH_MAX = 5
    const val PORTIONS_MIN = 0.5
    const val PORTIONS_MAX = 20.0

    // ---- the door and the verb ----

    fun door(state: MealsState): DoorView = when (state) {
        MealsState.Unknown, MealsState.Unsupported -> DoorView.None
        is MealsState.Loaded -> if (state.meals.isEmpty()) DoorView.None else DoorView.Count(state.meals.size)
        is MealsState.Failed -> when {
            state.earlier == null -> DoorView.Unavailable
            state.earlier.isEmpty() -> DoorView.None
            else -> DoorView.Count(state.earlier.size)
        }
    }

    /** "Mijn maaltijden, 4" (the spoken door). */
    fun doorSpoken(view: DoorView, lang: Lang): String? = when (view) {
        DoorView.None -> null
        is DoorView.Count -> "${lang.food["food.meals.title"]}, ${view.n}"
        DoorView.Unavailable -> "${lang.food["food.meals.title"]}, ${lang.food["food.row.unavailable"]}"
    }

    // ---- save (day page) ----

    /** F36.2: an entry can be saved when it is not GARMIN, not hidden, not invalid and its kcal are known. */
    fun saveable(e: FoodEntry): Boolean = e.source != FoodSource.GARMIN && !e.hidden && !e.invalid && e.kcal != null

    /** The entries of the slot that count and are the person's own but have no kcal: "Zonder calorieën, dus niet mee te bewaren". */
    fun leftOut(entries: List<FoodEntry>): List<FoodEntry> = entries.filter { it.source != FoodSource.GARMIN && !it.hidden && !it.invalid && it.kcal == null }

    fun saveableOf(entries: List<FoodEntry>): List<FoodEntry> = entries.filter(::saveable)

    fun slotEntries(day: FoodDay?, slot: MealSlot): List<FoodEntry> = day?.entries?.filter { it.slot == slot }.orEmpty()

    /**
     * "Bewaar maaltijd" shows when the slot has at least one saveable entry and the list is neither unknown (the first read runs) nor unsupported
     * (an older server); a failed read still shows it (D97 2, 3).
     */
    fun verbShown(state: MealsState, entries: List<FoodEntry>): Boolean =
        state !is MealsState.Unknown && state !is MealsState.Unsupported && saveableOf(entries).isNotEmpty()

    /**
     * The ticks follow the entries by id: a tick the person set is kept, an entry that is gone drops out, a new one comes in ticked (the stale
     * answer, D97 2). [set] holds only ticks the person set.
     */
    fun ticksFor(entries: List<FoodEntry>, set: Map<Long, Boolean>): List<TickRow> = saveableOf(entries).map { TickRow(it, set[it.id] ?: true) }

    /** The ids sent: the ticked ones, in row order. */
    fun tickedIds(rows: List<TickRow>): List<Long> = rows.filter { it.ticked }.map { it.entry.id }

    fun nutritionOf(e: FoodEntry): FoodText.Nutrition = FoodText.Nutrition(e.kcal, e.proteinG, e.carbsG, e.fatG, e.alcoholG)

    /** The words of one tick row: the name, the amount (none for a QUICK entry), the kcal, and the whole row as it is spoken ("Havermout, 60 g, 225 kcal"; the tick state is the control's own). */
    fun tickLine(e: FoodEntry, lang: Lang, portions: List<PortionWords> = Portions.FALLBACK): TickLine {
        val row = FoodText.entryRow(e, lang, portions)
        return TickLine(row.name, row.amount, row.kcal, FoodText.plain(listOfNotNull(row.name, row.amount, row.kcal).joinToString(", ")))
    }

    /** "Samen: 330 kcal · eiwit 10 g · …" of the ticked rows; null with no tick. */
    fun saveTotalLine(rows: List<TickRow>, lang: Lang): String? =
        FixedMealItems.totalLine(rows.filter { it.ticked }.map { nutritionOf(it.entry) }, lang)

    /** `food.meals.leftOut` with the names (D75 §2); null when no such entry is in the slot. */
    fun leftOutLine(entries: List<FoodEntry>, lang: Lang): String? {
        val out = leftOut(entries)
        if (out.isEmpty()) return null
        return FoodText.w(lang, "food.meals.leftOut", "names" to namesLine(out.map { FoodText.entryName(it, lang) }, lang))
    }

    /** `food.meals.save.spoken`: "Bewaar maaltijd: ontbijt". */
    fun saveSpoken(slot: MealSlot, lang: Lang): String = FoodText.w(lang, "food.meals.save.spoken", "slot" to FoodText.slotName(slot, lang).lowercase())

    /** The name as it is sent: capped at 120 code points while typing. */
    fun capName(s: String): String = FoodText.capCodePoints(s, NAME_MAX)

    /** What a failed save says and where (D97 6). */
    fun saveIssue(e: ApiException, name: String): SaveIssue = when {
        e.status == 400 && e.code == "INVALID_NUTRITION" && FoodText.fieldOf(e.field) == FoodField.NAME ->
            SaveIssue.NameLine(if (name.isBlank()) "food.meals.nameMissing" else "error.INVALID_NUTRITION.name")
        e.status == 409 && e.code == "SAVED_MEAL_NAME_TAKEN" -> SaveIssue.Taken
        e.status == 409 && e.code == "MEAL_STALE" -> SaveIssue.Stale
        e.status == 409 && e.code == "SAVED_MEAL_LIMIT" -> SaveIssue.General("error.SAVED_MEAL_LIMIT")
        else -> SaveIssue.General("food.saveFailed")
    }

    /** What a failed log of a saved meal says (D97 6): only a 404 WITH the code `SAVED_MEAL_NOT_FOUND` is a gone meal (a proxy's bare 404 is a failure). */
    fun logIssue(e: ApiException): MealIssue = when {
        e.status == 404 && e.code == "SAVED_MEAL_NOT_FOUND" -> MealIssue.Gone
        e.status == 400 && e.code == "INVALID_NUTRITION" -> MealIssue.TooMuch
        else -> MealIssue.General("food.saveFailed")
    }

    /** What a failed PUT or DELETE of the change page says (D97 6). */
    fun changeIssue(e: ApiException, name: String): MealIssue = when {
        e.status == 404 && e.code == "SAVED_MEAL_NOT_FOUND" -> MealIssue.Gone
        e.status == 409 && e.code == "SAVED_MEAL_NAME_TAKEN" -> MealIssue.NameLine("error.SAVED_MEAL_NAME_TAKEN")
        e.status == 400 && e.code == "INVALID_NUTRITION" ->
            if (FoodText.fieldOf(e.field) == FoodField.NAME) MealIssue.NameLine(if (name.isBlank()) "food.meals.nameMissing" else "error.INVALID_NUTRITION.name")
            else MealIssue.General("error.INVALID_NUTRITION")
        e.status == 400 && e.code == "INVALID_PARAMETER" -> MealIssue.Stale
        else -> MealIssue.General("food.saveFailed")
    }

    // ---- portions (the log step) ----

    private fun round2(n: Double): Double = round(n * 100) / 100

    /** The portions text as typed or stepped: locale decimal separator, no grouping, at most 2 decimals. */
    fun portionsText(n: Double, lang: Lang): String = Portions.field(n, lang)

    /** The portions in a typed text: more than 0 up to 20, rounded to 2 decimals; anything else is null (the preview keeps its last good value). */
    fun parsePortions(text: String): Double? {
        val n = FoodText.parseDecimal(text) ?: return null
        if (n.isNaN() || !(n > 0) || n > PORTIONS_MAX) return null
        val r = round2(n)
        return if (r > 0) r else null
    }

    /**
     * D97 4: the buttons go to the next half (0,5 · 1 · 1,5 · 2 ...), from 0,5 to 20; − at 0,5 and + at 20 do nothing. Off the grid a press lands on the grid
     * first. The shared [Portions.step] goes by whole ones above 1, so the log step has this rule of its own.
     */
    fun stepPortions(current: Double, dir: Int): Double {
        val c = if (current.isFinite() && current > 0) current else 1.0
        return if (dir > 0) {
            if (c >= PORTIONS_MAX) PORTIONS_MAX else min(PORTIONS_MAX, round2(floor(c * 2) / 2 + 0.5))
        } else {
            if (c <= PORTIONS_MIN) PORTIONS_MIN else max(PORTIONS_MIN, round2(ceil(c * 2) / 2 - 0.5))
        }
    }

    /** The text after a press; a blank or bad text steps from 1. */
    fun steppedPortionsText(text: String, dir: Int, lang: Lang): String {
        val n = FoodText.parseDecimal(text)
        return portionsText(stepPortions(if (n == null || n.isNaN()) 1.0 else n, dir), lang)
    }

    /** The word after the number of the Porties stepper: "portie" for 1, else "porties" (from `meal.servings.*`, without the number). */
    fun servingsWord(n: Double, lang: Lang): String =
        (if (n == 1.0) lang.plan["meal.servings.one"].removePrefix("1 ") else lang.plan["meal.servings.other"].removePrefix("{n} ")).trim()

    private fun times(v: Double?, p: Double): Double? = v?.times(p)

    /** What [p] portions hold, from the stored values (the live preview of the log step); an unknown macro stays unknown. */
    fun mealPreview(meal: SavedMeal, p: Double): FoodText.Nutrition = FoodText.Nutrition(
        kcal = meal.kcal * p, protein = times(meal.proteinG, p), carbs = times(meal.carbsG, p), fat = times(meal.fatG, p),
        alcohol = meal.items.sumOf { it.alcoholG ?: 0.0 } * p,
    )

    /** "412 kcal · eiwit 14 g · koolhydraten 62 g · vet 9 g": the preview line of the log step. */
    fun previewLine(meal: SavedMeal, p: Double, lang: Lang): String = FixedMealItems.preview(mealPreview(meal, p), lang)

    /** An item of the log step times the portions, as it will land; a QUICK item keeps no amount of its own. */
    fun loggedItem(item: SavedMealItem, p: Double, lang: Lang, portions: List<PortionWords> = Portions.FALLBACK): LoggedItem {
        val name = itemName(item, lang)
        val amount = if (item.source == FoodSource.QUICK) null
        else FoodText.amountOrCount(item.amount * p, item.unit, item.portion, item.count?.times(p), lang, portions)
        val kcal = FoodText.kcalText(round(item.kcal * p), lang)
        return LoggedItem(item.id, name, amount, kcal, FoodText.plain(listOfNotNull(name, amount, kcal).joinToString(", ")))
    }

    fun itemName(item: SavedMealItem, lang: Lang): String = item.name?.takeIf { it.isNotBlank() } ?: lang.food["food.entry.unnamed"]

    // ---- the list: filter, order and row line ----

    /** On the device, accents and case ignored: the meals whose name or an item's name contains the text; an empty text keeps all. */
    fun filterMeals(meals: List<SavedMeal>, q: String): List<SavedMeal> {
        val needle = FoodText.fold(q.trim())
        if (needle.isEmpty()) return meals
        return meals.filter { m -> FoodText.fold(m.name).contains(needle) || m.items.any { FoodText.fold(it.name.orEmpty()).contains(needle) } }
    }

    /** Zoeken: from 2 characters, at most 5, in the server's order; none from an unusable list. */
    fun searchMeals(meals: List<SavedMeal>, q: String): List<SavedMeal> {
        if (FoodText.codePoints(FoodText.fold(q.trim())) < SEARCH_MIN) return emptyList()
        return filterMeals(meals, q).take(SEARCH_MAX)
    }

    /** D97 3: an open list follows the store by id in the order on screen, with new meals at the end; a deleted meal drops out. */
    fun follow(order: List<Long>, meals: List<SavedMeal>): List<Long> {
        val ids = meals.map { it.id }.toSet()
        val kept = order.filter { it in ids }
        return kept + meals.map { it.id }.filter { it !in kept }
    }

    /** The list page: the rows in [order] (the store's meals otherwise), the filter (shown with more than 8 meals) and whether it matched nothing. */
    fun listView(meals: List<SavedMeal>, order: List<Long>, filter: String): MealListView {
        val byId = meals.associateBy { it.id }
        val ordered = follow(order, meals).mapNotNull { byId[it] }
        val shown = meals.size > FILTER_OVER
        val rows = if (shown) filterMeals(ordered, filter) else ordered
        return MealListView(rows, meals.size, shown, shown && filter.isNotBlank() && rows.isEmpty())
    }

    /** D75 §2: the names in order, a repeated name once; more than 3 become the first 3 and `food.macros.namesMore`. */
    fun namesLine(names: List<String>, lang: Lang): String {
        val distinct = names.distinct()
        return if (distinct.size <= 3) FoodText.andList(distinct, lang)
        else FoodText.w(lang, "food.macros.namesMore", "names" to distinct.take(3).joinToString(", "), "n" to (distinct.size - 3).toString())
    }

    private val MORE_COUNT = Regex("""(\s(?:en|and)) (\d+) (\S+)$""")

    /** "412 kcal · Havermout, Banaan, Melk en 1 andere"; one item named as the meal: kcal only. "en 6 andere" never breaks inside the count. */
    fun rowLine(meal: SavedMeal, lang: Lang): String {
        val same = meal.items.size == 1 && FoodText.fold(itemName(meal.items[0], lang).trim()) == FoodText.fold(meal.name.trim())
        val names = if (same) "" else namesLine(meal.items.map { itemName(it, lang) }, lang)
        val line = PlanText.fill(lang.food["food.meals.rowLine"], mapOf("kcal" to FoodText.kcalText(meal.kcal, lang), "names" to names))
        return FoodText.nb(MORE_COUNT.replace(line) { "${it.groupValues[1]} ${it.groupValues[2]}${FoodText.NBSP}${it.groupValues[3]}" })
    }

    /** "Havermout met banaan, 412 kcal, Havermout, Banaan, Melk en 1 andere": the list row as it is spoken. */
    fun rowSpoken(meal: SavedMeal, lang: Lang): String = FoodText.plain(rowLine(meal, lang)).replace(" · ", ", ").let { "${meal.name}, $it" }

    /** `food.recent.add`'s {amount} for a "+": 1 portion (`meal.servings.one`). */
    fun plusSpoken(meal: SavedMeal, lang: Lang): String =
        FoodText.w(lang, "food.recent.add", "name" to meal.name, "amount" to FoodText.amountText(1.0, dev.opencoach.mobile.api.FoodUnit.SERVING, lang))

    // ---- change (the change page) ----

    /** A QUICK item shows its kcal line only; an item with a portion is changed by its count; any other by its amount. */
    fun itemKind(item: SavedMealItem): ItemKind = when {
        item.source == FoodSource.QUICK -> ItemKind.QUICK
        item.portion?.size != null && (item.count ?: 0.0) > 0 -> ItemKind.COUNT
        else -> ItemKind.AMOUNT
    }

    /** The size an item is changed by: its count or its amount; null for a QUICK item. */
    fun itemSize(item: SavedMealItem): Double? = when (itemKind(item)) {
        ItemKind.QUICK -> null
        ItemKind.COUNT -> item.count
        ItemKind.AMOUNT -> item.amount
    }

    /** The largest count of a portion item (the shared rule: the amount stays within 3.000 g or ml). */
    fun itemMaxCount(item: SavedMealItem): Double = item.portion?.size?.let { Portions.maxCount(it) } ?: Portions.MAX_COUNT

    /** The text a size field opens with: the item's count or amount, at most 2 decimals; a QUICK item has none. */
    fun sizeText(item: SavedMealItem, lang: Lang): String = itemSize(item)?.let { Portions.field(it, lang) }.orEmpty()

    /** The client check of a typed size (D97 5): an amount above 0 up to 3.000 g/ml or 20 servings; a count up to the portion's own maximum. */
    fun parseItemSize(item: SavedMealItem, text: String): Double? {
        val n = FoodText.parseDecimal(text)?.takeIf { it.isFinite() } ?: return null
        return when (itemKind(item)) {
            ItemKind.QUICK -> null
            ItemKind.COUNT -> n.takeIf { Portions.countOk(it) && it <= itemMaxCount(item) }
            ItemKind.AMOUNT -> n.takeIf { FixedMealItems.amountOk(it, item.unit) }
        }
    }

    /**
     * The size of a row: an UNTOUCHED text is the stored size (never the rounded text, never checked again: a stored count of 0.125 is not 0.13 and an
     * item above today's client maximum may still be renamed around); a changed text is the typed size, null when it fails the check.
     */
    fun rowSize(row: EditRow): Double? = if (row.text == row.opened) itemSize(row.item) else parseItemSize(row.item, row.text)

    /** The item at another size, scaled linearly from its stored values (kcal, macros, alcohol); exact, not rounded. */
    fun scaledItem(item: SavedMealItem, size: Double): SavedMealItem {
        val base = itemSize(item)
        val by = if (base != null && base > 0) size / base else 1.0
        val counted = itemKind(item) == ItemKind.COUNT
        return item.copy(
            amount = if (counted) item.amount * by else size,
            count = if (counted) size else item.count,
            kcal = item.kcal * by, proteinG = times(item.proteinG, by), carbsG = times(item.carbsG, by), fatG = times(item.fatG, by), alcoholG = times(item.alcoholG, by),
        )
    }

    /** The item of a row as it reads now (live line and total): the stored item when untouched, scaled when its size changed to a good number; else as stored. */
    fun rowItem(row: EditRow): SavedMealItem {
        if (itemKind(row.item) == ItemKind.QUICK || row.text == row.opened) return row.item
        val size = parseItemSize(row.item, row.text) ?: return row.item
        return scaledItem(row.item, size)
    }

    /** "Samen": the live total of the items as they read now; a macro only when every item knows it. */
    fun itemsSum(items: List<SavedMealItem>): FoodText.Nutrition {
        fun every(pick: (SavedMealItem) -> Double?): Double? = if (items.isEmpty() || items.any { pick(it) == null }) null else items.sumOf { pick(it) ?: 0.0 }
        return FoodText.Nutrition(items.sumOf { it.kcal }, every { it.proteinG }, every { it.carbsG }, every { it.fatG }, items.sumOf { it.alcoholG ?: 0.0 })
    }

    fun itemLine(item: SavedMealItem, lang: Lang): String = FixedMealItems.preview(FoodText.Nutrition(item.kcal, item.proteinG, item.carbsG, item.fatG, item.alcoholG), lang)

    /** The parts of [itemLine], one per line at an accessibility size (a number never breaks over two lines). */
    fun itemParts(item: SavedMealItem, lang: Lang): List<String> = FixedMealItems.previewParts(FoodText.Nutrition(item.kcal, item.proteinG, item.carbsG, item.fatG, item.alcoholG), lang)

    /** The parts of [itemsTotalLine] (without its "Samen:" head, which is [FixedMealItems.totalHead]). */
    fun itemsTotalParts(items: List<SavedMealItem>, lang: Lang): List<String> = FixedMealItems.previewParts(itemsSum(items), lang)

    /** The parts of [previewLine]. */
    fun previewParts(meal: SavedMeal, p: Double, lang: Lang): List<String> = FixedMealItems.previewParts(mealPreview(meal, p), lang)

    /** The parts of [saveTotalLine]; empty with no tick or no known kcal. */
    fun saveTotalParts(rows: List<TickRow>, lang: Lang): List<String> =
        FixedMealItems.totalParts(rows.filter { it.ticked }.map { nutritionOf(it.entry) }, lang)

    fun itemsTotalLine(items: List<SavedMealItem>, lang: Lang): String = FoodText.w(lang, "food.fixedItems.total", "preview" to FixedMealItems.preview(itemsSum(items), lang))

    /**
     * The PUT's items in order (D97 5): a size only for an item whose text changed (and is good), so an untouched item keeps its exact values; a QUICK
     * item never has one; a text that parses to the stored size sends none.
     */
    fun putItems(rows: List<EditRow>): List<SavedMealItemPut> = rows.map { row ->
        val kind = itemKind(row.item)
        val size = if (kind == ItemKind.QUICK || row.text == row.opened) null else parseItemSize(row.item, row.text)
        when {
            size == null || size == itemSize(row.item) -> SavedMealItemPut(row.item.id)
            kind == ItemKind.COUNT -> SavedMealItemPut(row.item.id, count = size)
            else -> SavedMealItemPut(row.item.id, amount = size)
        }
    }

    /** The ids of the items of a meal, in order: what a change page was opened on (it is not sent when the meal's ids are no longer these). */
    fun itemIds(meal: SavedMeal): List<Long> = meal.items.map { it.id }

    /**
     * After "Maaltijd aanpassen" removes an item: the item whose first control takes focus (D97 5), the next one's, else the previous one's;
     * null when none is left.
     */
    fun focusAfterRemove(ids: List<Long>, removed: Long): Long? {
        val at = ids.indexOf(removed)
        if (at < 0) return null
        return ids.getOrNull(at + 1) ?: ids.getOrNull(at - 1)
    }
}
