package dev.opencoach.mobile.state

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.EstimateItem
import dev.opencoach.mobile.api.FoodEntry
import dev.opencoach.mobile.api.FoodEntryInput
import dev.opencoach.mobile.api.FoodPortion
import dev.opencoach.mobile.api.FoodProduct
import dev.opencoach.mobile.api.FoodRecipe
import dev.opencoach.mobile.api.FoodSource
import dev.opencoach.mobile.api.FoodUnit
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.MacroEstimate
import dev.opencoach.mobile.api.MealSlot
import dev.opencoach.mobile.api.OwnProductInput
import dev.opencoach.mobile.api.Per100
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.text.FoodField
import dev.opencoach.mobile.text.FoodText
import dev.opencoach.mobile.text.Micros
import dev.opencoach.mobile.text.Nova
import dev.opencoach.mobile.text.Portions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// The forms of the food flow (ADR 0022 section 7, food.md 4.5-4.8, 5, 6): each is one object that holds what was typed,
// checks S1 before it sends, runs one request at a time, and maps the server's answer to word keys (never words: the
// screens look the keys up in FoodDict). Nothing is saved before the person commits; an estimate item is its own POST.

/** What every food form needs: the scope, the API, the app language (for decimal commas) and the clock. */
class FoodEnv(
    val scope: CoroutineScope,
    val api: OpenCoachApi,
    val lang: () -> Lang,
    /** Minutes since local midnight, for the slot default of today. */
    val minuteOfDay: () -> Int,
    val today: () -> String,
    /** The clock the stores' soft reads ([Loader.reloadIfStale]) use: epoch milliseconds and the day of an instant; tests pass their own. */
    val nowMs: () -> Long = Freshness::nowMs,
    val dayOf: (Long) -> Long = Freshness::dayOf,
) {
    /** ADR 0030: the portion words (the endpoint's list, the local copy until it answers). */
    val portions: PortionCatalog = PortionCatalog(scope, api)
}

/** What the native bar needs to word the commit verb: `food.amount.add` or `estimate.addShort` with a count. */
interface CommitLabel {
    val commitKey: StateFlow<String>
    val commitCount: StateFlow<Int>
}

/** The text fields of a name + amount + nutrition form; the screens bind to the flows. */
class NutritionFields(
    name: String = "",
    amount: String = "",
    unit: FoodUnit = FoodUnit.SERVING,
    kcal: String = "",
    protein: String = "",
    carbs: String = "",
    fat: String = "",
    alcohol: String = "",
) {
    val name = MutableStateFlow(name)
    val amount = MutableStateFlow(amount)
    val unit = MutableStateFlow(unit)
    val kcal = MutableStateFlow(kcal)
    val protein = MutableStateFlow(protein)
    val carbs = MutableStateFlow(carbs)
    val fat = MutableStateFlow(fat)
    val alcohol = MutableStateFlow(alcohol)

    /**
     * ADR 0022 F27.6: the alcohol field is offered only when the item being edited has alcohol above 0 when the editor opens (a new Snel
     * entry has none); it stays while the person edits it, even down to 0 or empty.
     */
    private val _alcoholShown = MutableStateFlow((FoodText.parseDecimal(alcohol) ?: 0.0) > 0)
    /** Observable: the macro row collects it, so the alcohol field appears when the coach supplies alcohol (F32). */
    val alcoholShownFlow: StateFlow<Boolean> = _alcoholShown.asStateFlow()
    val alcoholShown: Boolean get() = _alcoholShown.value

    /** ADR 0022 F32: the coach supplied alcohol for this entry, so its field shows from now on. */
    fun showAlcohol() { _alcoholShown.value = true }

    fun amountValue(): Double? = FoodText.parseDecimal(amount.value)
    fun kcalValue(): Double? = FoodText.parseDecimal(kcal.value)
    fun proteinValue(): Double? = FoodText.parseDecimal(protein.value)
    fun carbsValue(): Double? = FoodText.parseDecimal(carbs.value)
    fun fatValue(): Double? = FoodText.parseDecimal(fat.value)
    /** Null when empty (none); an unreadable text is NaN so the check names the field. */
    fun alcoholValue(): Double? = if (alcohol.value.isBlank()) null else FoodText.parseDecimal(alcohol.value) ?: Double.NaN

    /** S1 on the typed values; an unreadable number is an invalid field. [amountFixed] replaces the amount of a form with none (Snel). */
    fun check(amountFixed: Double? = null): Map<FoodField, String> =
        FoodText.validationLines(
            FoodText.validate(name.value.trim(), amountFixed ?: amountValue(), unit.value, kcalValue(), proteinValue(), carbsValue(), fatValue(), alcoholValue()),
            unit.value,
        )

    fun snapshot(): List<String> = listOf(name.value, amount.value, unit.value.code, kcal.value, protein.value, carbs.value, fat.value, alcohol.value)

    companion object {
        fun of(name: String?, amount: Double, unit: FoodUnit, kcal: Double?, protein: Double?, carbs: Double?, fat: Double?, lang: Lang, alcohol: Double? = null) = NutritionFields(
            name.orEmpty(), FoodText.field(amount, lang), unit, FoodText.field(kcal, lang), FoodText.field(protein, lang), FoodText.field(carbs, lang), FoodText.field(fat, lang),
            FoodText.field(alcohol, lang),
        )
    }
}

/**
 * Issue 26 (as the fixed-meal editor, ADR 0022 F28.7b): in a form where the person types the amount AND the nutrition (an estimated item, an own
 * entry), a changed amount scales kcal, protein, carbs, fat and alcohol linearly from a base: the values the item opened with, or the nutrition the
 * person (or the coach) typed last, at the amount typed then. Always from the base, so no edit compounds; an unknown value stays as it is, and a
 * different unit than the base's scales nothing (grams do not convert to servings).
 */
class AmountScale private constructor(private val enabled: Boolean, private var base: Base?) {
    private class Base(val amount: Double, val unit: FoodUnit, val kcal: Double?, val protein: Double?, val carbs: Double?, val fat: Double?, val alcohol: Double?)

    /**
     * The nutrition in [fields] is the person's own from now on: later amount changes scale it. A field whose text still reads as the scaled base
     * keeps that unrounded value (fat 0,6 g at 150 g shows 0 at 7 g; a kcal typed there must not turn it into 0 at 150 g again).
     */
    fun rebase(fields: NutritionFields, lang: Lang) {
        if (enabled) base = of(fields, base, lang)
    }

    /**
     * The amount text changed: the nutrition fields follow it (nothing happens while the amount is not a number above 0).
     * The fields it wrote, with MACROS when there is any (their lines and the macro balance line no longer describe what is shown).
     */
    fun follow(fields: NutritionFields, lang: Lang): Set<FoodField> {
        val b = base ?: return emptySet()
        if (fields.unit.value != b.unit) return emptySet()
        val amount = fields.amountValue()?.takeIf { it.isFinite() && it > 0 } ?: return emptySet()
        val f = amount / b.amount
        val wrote = mutableSetOf<FoodField>()
        fun put(v: Double?, flow: MutableStateFlow<String>, field: FoodField) { if (v != null) { flow.value = FoodText.field(v * f, lang); wrote += field } }
        put(b.kcal, fields.kcal, FoodField.KCAL)
        put(b.protein, fields.protein, FoodField.PROTEIN)
        put(b.carbs, fields.carbs, FoodField.CARBS)
        put(b.fat, fields.fat, FoodField.FAT)
        put(b.alcohol, fields.alcohol, FoodField.ALCOHOL)
        if (wrote.isNotEmpty()) wrote += FoodField.MACROS
        return wrote
    }

    companion object {
        /** The base from the unrounded values an item opened with; none for an amount that is not above 0. */
        fun opened(amount: Double, unit: FoodUnit, kcal: Double?, protein: Double?, carbs: Double?, fat: Double?, alcohol: Double?): AmountScale =
            AmountScale(true, Base(amount, unit, kcal, protein, carbs, fat, alcohol).takeIf { amount.isFinite() && amount > 0 })

        /** A form that never scales (a counted portion, a QUICK entry): [rebase] does nothing either. */
        fun none(): AmountScale = AmountScale(false, null)

        private fun of(fields: NutritionFields, prev: Base?, lang: Lang): Base? {
            val amount = fields.amountValue()?.takeIf { it.isFinite() && it > 0 } ?: return null
            val f = prev?.takeIf { it.unit == fields.unit.value }?.let { amount / it.amount }
            fun pick(text: String, typed: Double?, old: Double?): Double? {
                if (f != null && old != null && text == FoodText.field(old * f, lang)) return old * f
                return typed?.takeIf { it.isFinite() && it >= 0 }
            }
            return Base(
                amount, fields.unit.value,
                pick(fields.kcal.value, fields.kcalValue(), prev?.kcal), pick(fields.protein.value, fields.proteinValue(), prev?.protein),
                pick(fields.carbs.value, fields.carbsValue(), prev?.carbs), pick(fields.fat.value, fields.fatValue(), prev?.fat),
                pick(fields.alcohol.value, fields.alcoholValue(), prev?.alcohol),
            )
        }
    }
}

/** One commit step: one request at a time, the S1 check first, the server's answer as word keys. */
abstract class FoodForm(protected val env: FoodEnv, initialSlot: MealSlot?) : SaveForm, CommitLabel {
    protected val scope: CoroutineScope get() = env.scope
    /** ADR 0030: the portion words, for the rows and pickers of a form. */
    val portions: PortionCatalog get() = env.portions
    val slot = MutableStateFlow(initialSlot)

    private val _saving = MutableStateFlow(false)
    override val saving: StateFlow<Boolean> = _saving.asStateFlow()
    override val canSave: StateFlow<Boolean> = MutableStateFlow(true).asStateFlow()
    protected val dirtyFlow = MutableStateFlow(false)
    override val dirty: StateFlow<Boolean> = dirtyFlow.asStateFlow()

    private val _fieldErrors = MutableStateFlow<Map<FoodField, String>>(emptyMap())
    /** Word keys of the lines under the fields. */
    val fieldErrors: StateFlow<Map<FoodField, String>> = _fieldErrors.asStateFlow()
    private val _general = MutableStateFlow<String?>(null)
    /** The word key of the line above the commit (INVALID_SOURCE, an unknown field, "Niet opgeslagen"). */
    val general: StateFlow<String?> = _general.asStateFlow()
    private val _slotMissing = MutableStateFlow(false)
    /** `food.slot.missing` shows under the picker. */
    val slotMissing: StateFlow<Boolean> = _slotMissing.asStateFlow()
    private val _gone = MutableStateFlow(false)
    /** ENTRY_NOT_FOUND: the editor closes and the day is read again. */
    val gone: StateFlow<Boolean> = _gone.asStateFlow()

    override val commitKey: StateFlow<String> get() = DEFAULT_KEY
    override val commitCount: StateFlow<Int> get() = DEFAULT_COUNT

    /** The unit the amount error line is worded for. */
    protected abstract fun unitNow(): FoodUnit
    /** S1 before the POST: the lines to show; empty = go on. */
    protected abstract fun check(): Map<FoodField, String>
    /** The request; throws [ApiException]. */
    protected abstract suspend fun send(slot: MealSlot)

    fun edited(field: FoodField) {
        if (field in _fieldErrors.value) _fieldErrors.value -= field
        _general.value = null
    }

    open fun slotChosen(value: MealSlot) {
        slot.value = value
        _slotMissing.value = false
    }

    protected fun setSaving(value: Boolean) { _saving.value = value }
    protected fun markSlotMissing(value: Boolean) { _slotMissing.value = value }

    protected open fun fail(e: ApiException) {
        val issue = FoodText.writeIssue(e, unitNow())
        _fieldErrors.value = issue.fields
        _general.value = issue.general
        if (issue.gone) _gone.value = true
    }

    override fun save(onDone: () -> Unit) {
        if (_saving.value) return
        _general.value = null
        val errors = check()
        val chosen = slot.value
        _fieldErrors.value = errors
        _slotMissing.value = chosen == null
        if (errors.isNotEmpty() || chosen == null) return
        _saving.value = true
        scope.launch {
            var ok = false
            try {
                send(chosen)
                ok = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                fail(e)
            } finally {
                _saving.value = false
            }
            if (ok) onDone()
        }
    }

    private companion object {
        val DEFAULT_KEY: StateFlow<String> = MutableStateFlow("food.amount.add").asStateFlow()
        val DEFAULT_COUNT: StateFlow<Int> = MutableStateFlow(1).asStateFlow()
    }
}

/** Snel (food.md 4.7): name optional, kcal required, macros optional; amount 1 serving (F1.4). */
class QuickForm(
    env: FoodEnv,
    private val date: String,
    initialSlot: MealSlot?,
    val fields: NutritionFields = NutritionFields(),
    private val onSaved: (name: String?, slot: MealSlot) -> Unit,
) : FoodForm(env, initialSlot) {
    override fun unitNow(): FoodUnit = FoodUnit.SERVING
    override fun check(): Map<FoodField, String> = fields.check(amountFixed = 1.0)

    override suspend fun send(slot: MealSlot) {
        val name = fields.name.value.trim()
        env.api.addFoodEntry(
            FoodEntryInput(
                date = date, slot = slot, source = FoodSource.QUICK, name = name, amount = 1.0, unit = FoodUnit.SERVING,
                kcal = fields.kcalValue(), proteinG = fields.proteinValue(), carbsG = fields.carbsValue(), fatG = fields.fatValue(), alcoholG = fields.alcoholValue(),
            ),
        )
        onSaved(name.ifEmpty { null }, slot)
    }
}

/** The amount step of an Open Food Facts product (food.md 4.5). */
class AmountForm(
    env: FoodEnv,
    private val date: String,
    initialSlot: MealSlot?,
    val product: FoodProduct,
    presetAmount: Double? = null,
    presetUnit: FoodUnit? = null,
    /** ADR 0022 F28.6c: the polite line above the amount ("{name} staat nu bij je eigen producten.") after the own-product form saved. */
    val notice: String? = null,
    private val onSaved: (name: String?, slot: MealSlot) -> Unit,
) : FoodForm(env, initialSlot) {
    /** The units on offer: g or ml, and portie only when the product has a serving size. */
    val units: List<FoodUnit> = listOfNotNull(if (product.unit == FoodUnit.ML) FoodUnit.ML else FoodUnit.G, FoodUnit.SERVING.takeIf { product.servingG != null })
    val fields: NutritionFields

    /** ADR 0030: the portion this product usually comes in; null when it carries none (then the amount is grams, ml or servings only). */
    val portion: FoodPortion? = product.portion?.takeIf { it.size != null && (product.count ?: 0.0) > 0 }
    private val portionCount: Double = product.count ?: 1.0
    /** The amount is a count of [portion] (the default when the product carries one); false = grams (the switch). */
    val asPortion = MutableStateFlow(portion != null)
    /** The count text; also the stepper's. */
    val count = MutableStateFlow(Portions.field(portionCount, env.lang()))

    init {
        val (amount, unit) = if (presetAmount != null && presetUnit != null && presetUnit in units) presetAmount to presetUnit else FoodText.defaultAmount(product.servingG, product.unit)
        fields = NutritionFields(name = product.name, amount = FoodText.field(amount, env.lang()), unit = unit)
    }

    /** The count as a number; null while the text is not one above 0. */
    private fun countValue(): Double? = Portions.countOf(count.value)

    private fun portionMode(): Boolean = portion != null && asPortion.value

    /** The amount the nutrition and the request use: count x grams in portion mode, else the typed amount. */
    private fun effectiveAmount(): Double? = if (portionMode()) countValue()?.let { it * (portion?.size ?: 0.0) } else fields.amountValue()

    private fun effectiveUnit(): FoodUnit = if (portionMode()) portion?.unit ?: fields.unit.value else fields.unit.value

    fun setCount(text: String) { count.value = text }

    fun step(dir: Int) { count.value = Portions.stepped(count.value, dir, portion?.size ?: 1.0, env.lang()) }

    /** The switch between "4 plakjes" and grams: grams start from what the count weighs, the count from the product's own. */
    fun setAsPortion(on: Boolean) {
        val p = portion ?: return
        if (on == asPortion.value) return
        if (on) count.value = Portions.field(portionCount, env.lang())
        else {
            effectiveAmount()?.let { fields.amount.value = Portions.field(it, env.lang()) }
            fields.unit.value = p.unit
        }
        asPortion.value = on
        edited(FoodField.AMOUNT)
    }

    override fun unitNow(): FoodUnit = effectiveUnit()

    /** The unit track: switching converts the amount so the food stays the same (food.md 4.5, F6 review). */
    fun setUnit(to: FoodUnit) {
        val from = fields.unit.value
        val a = fields.amountValue()?.takeIf { it.isFinite() }
        if (a != null) fields.amount.value = FoodText.field(FoodText.convertAmount(a, from, to, product.servingG), env.lang())
        fields.unit.value = to
    }

    override fun check(): Map<FoodField, String> {
        val n = nutrition()
        val kcal = n?.kcal
        // The 4/4/9 rule is for what a person types; a converted product only fails on the other rules (F6.2).
        val bad = FoodText.validate(product.name, effectiveAmount(), effectiveUnit(), kcal, n?.protein, n?.carbs, n?.fat, n?.alcohol) - FoodField.MACROS - FoodField.ALCOHOL
        val countBad = if (portionMode() && !Portions.countOk(countValue())) setOf(FoodField.AMOUNT) else emptySet()
        return FoodText.validationLines(bad + countBad, effectiveUnit())
    }

    /** The nutrition of the typed amount or count (per100 x amount / 100); null while it is unreadable. */
    fun nutrition(): FoodText.Nutrition? {
        val amount = effectiveAmount()?.takeIf { it.isFinite() && it > 0 } ?: return null
        return FoodText.productNutrition(product.per100, amount, effectiveUnit(), product.servingG)
    }

    override suspend fun send(slot: MealSlot) {
        val n = nutrition()
        val kcal = n?.kcal?.roundToInt()?.toDouble()
        fun r1(v: Double?) = v?.let { (it * 10).roundToInt() / 10.0 }
        val counted = portion.takeIf { portionMode() }
        env.api.addFoodEntry(
            FoodEntryInput(
                date = date, slot = slot, source = if (product.own) FoodSource.OWN else FoodSource.OFF, name = product.name, amount = effectiveAmount()?.let { (it * 100).roundToInt() / 100.0 }, unit = effectiveUnit(),
                kcal = kcal, proteinG = r1(n?.protein), carbsG = r1(n?.carbs), fatG = r1(n?.fat), alcoholG = r1(n?.alcohol),
                // ADR 0022 F28.3: an own product is logged by its id (its code is a client key, never sent); the server computes the nutrition.
                productCode = product.code.takeUnless { product.own }, ownProductId = product.ownProductId.takeIf { product.own },
                // ADR 0030: a count of the product's portion; the server computes amount = count x grams.
                portion = counted, count = if (counted != null) countValue() else null,
            ),
        )
        onSaved(product.name, slot)
    }
}

/** A Mealie recipe from the search or the recent list: servings and a slot; the server computes the nutrition (F1.5, F6.1). */
class RecipeForm(
    env: FoodEnv,
    private val date: String,
    initialSlot: MealSlot?,
    val recipe: FoodRecipe,
    presetServings: Double = 1.0,
    private val onSaved: (name: String?, slot: MealSlot) -> Unit,
) : FoodForm(env, initialSlot) {
    val servings = MutableStateFlow(FoodText.field(presetServings, env.lang()))

    /** The nutrition of the typed servings (what the server will compute); null while the number is unreadable. */
    fun nutrition(): FoodText.Nutrition? {
        val s = FoodText.parseDecimal(servings.value)?.takeIf { it.isFinite() && it > 0 } ?: return null
        return FoodText.Nutrition(recipe.kcalPerServing?.times(s), recipe.proteinPerServingG?.times(s), recipe.carbsPerServingG?.times(s), recipe.fatPerServingG?.times(s))
    }

    override fun unitNow(): FoodUnit = FoodUnit.SERVING
    override fun check(): Map<FoodField, String> =
        FoodText.validationLines(FoodText.validate("", FoodText.parseDecimal(servings.value), FoodUnit.SERVING, 0.0, null, null, null), FoodUnit.SERVING).filterKeys { it == FoodField.AMOUNT }

    override suspend fun send(slot: MealSlot) {
        val s = FoodText.parseDecimal(servings.value)
        val factor = s ?: 1.0
        env.api.addFoodEntry(
            FoodEntryInput(
                date = date, slot = slot, source = FoodSource.MEALIE, name = recipe.name, amount = s, unit = FoodUnit.SERVING,
                kcal = recipe.kcalPerServing?.let { it * factor }, proteinG = recipe.proteinPerServingG?.let { it * factor },
                carbsG = recipe.carbsPerServingG?.let { it * factor }, fatG = recipe.fatPerServingG?.let { it * factor },
                recipeId = recipe.recipeId, servings = s,
            ),
        )
        onSaved(recipe.name, slot)
    }
}

/**
 * One estimated item as an editable draft (food.md 5): read mode until "Aanpassen" opens its fields in place. [picked] is the estimate it stands
 * for as the server sent it, with the options to choose from (ADR 0029 P6); [item] differs from it only when a changed amount was carried over.
 */
class EstimateDraft(val key: Int, item: EstimateItem, private val lang: Lang, val picked: EstimateItem = item) {
    val fields = NutritionFields.of(item.name, item.amount, item.unit, item.kcal, item.proteinG, item.carbsG, item.fatG, lang, item.alcoholG)
    val editing = MutableStateFlow(false)
    val errors = MutableStateFlow<Map<FoodField, String>>(emptyMap())
    val general = MutableStateFlow<String?>(null)
    /** ADR 0029: the Open Food Facts product the item came from (read mode says so); null for the model's own estimate. */
    val product = item.product

    /** ADR 0029 P6: the list of products to choose from is open. */
    val choosing = MutableStateFlow(false)

    /** ADR 0029 P6: the person answered which product it is (any tap in the list), so a doubt is settled. */
    val chosen = MutableStateFlow(false)

    /** A tap in the list closed it: the screen moves the focus to the item's verb once ([takeRefocus]). */
    private var refocus = false

    /** [chosen] is set, the list is closed and the focus has a place to go. */
    fun answered(): EstimateDraft {
        chosen.value = true
        choosing.value = false
        refocus = true
        return this
    }

    /** True once after each [answered]. */
    fun takeRefocus(): Boolean = refocus.also { refocus = false }

    /**
     * ADR 0029 P6: the draft as another product, or as the coach's own estimate, for the amount the person set: a changed count, portion or amount
     * (in the same unit) stays and the nutrition scales with it. A typed name, kcal or macro was about the other product and is replaced.
     */
    fun withOption(option: EstimateItem): EstimateDraft {
        val next = option.copy(options = picked.options)
        val mine = counted
        val typed = fields.amountValue()?.takeIf { it.isFinite() && it > 0 }
        val carries = mine == null && option.portion == null && typed != null && option.amount > 0 && fields.unit.value == option.unit && fields.amount.value != FoodText.field(picked.amount, lang)
        val draft = if (carries) EstimateDraft(key, next.times(typed / option.amount, typed), lang, next) else EstimateDraft(key, next, lang)
        val theirs = draft.counted
        if (mine != null && theirs != null && mine.unit.value == theirs.unit.value) {
            if (sizeTouched) {
                draft.setPortionName(mine.name.value)
                draft.setSize(mine.size.value)
            }
            if (mine.count.value != theirs.count.value) draft.setCount(mine.count.value)
        }
        draft.editing.value = editing.value
        return draft.answered()
    }

    private fun EstimateItem.times(by: Double, amount: Double): EstimateItem = copy(
        amount = amount, kcal = kcal?.times(by), proteinG = proteinG?.times(by), carbsG = carbsG?.times(by), fatG = fatG?.times(by), alcoholG = alcoholG?.times(by),
        micros = micros?.mapValues { it.value * by },
    )

    /**
     * ADR 0030: the item counts a natural portion. [count] and [size] are what the person sees and types; the amount of [fields] is always
     * count x size, and kcal and macros follow from the nutrition of ONE portion (the base [per], at [perSize]), so no edit compounds.
     */
    class Counted(val name: MutableStateFlow<String>, val unit: MutableStateFlow<FoodUnit>, val size: MutableStateFlow<String>, val count: MutableStateFlow<String>) {
        var per: Portions.Per = Portions.Per(null, null, null, null, null)
        var perSize: Double = 1.0
    }

    /** Null for a plain item. */
    val counted: Counted? = run {
        val p = item.portion
        val size = p?.size
        val count = item.count
        if (p == null || size == null || count == null || count <= 0) null
        else Counted(MutableStateFlow(p.name), MutableStateFlow(p.unit), MutableStateFlow(Portions.field(size, lang)), MutableStateFlow(Portions.field(count, lang))).also {
            it.per = Portions.perOf(item.kcal, item.proteinG, item.carbsG, item.fatG, count, item.alcoholG)
            it.perSize = size
        }
    }

    /** Issue 26: a plain item's nutrition follows its typed amount; a counted item follows its count and size instead ([render]). */
    private val scale: AmountScale =
        if (counted == null) AmountScale.opened(item.amount, item.unit, item.kcal, item.proteinG, item.carbsG, item.fatG, item.alcoholG) else AmountScale.none()

    /** The amount of a plain item was typed: kcal and macros follow it (from the opened or last typed nutrition, so no edit compounds). */
    fun setAmount(text: String) {
        fields.amount.value = text
        errors.value -= FoodField.AMOUNT
        errors.value -= scale.follow(fields, lang)
    }

    /** The count text was typed or a - / + was pressed: amount, kcal and macros follow proportionally (the server recomputes on save). */
    fun setCount(text: String) {
        val c = counted ?: return
        c.count.value = text
        render()
    }

    fun step(dir: Int) {
        val c = counted ?: return
        setCount(Portions.stepped(c.count.value, dir, Portions.countOf(c.size.value) ?: 1.0, lang))
    }

    /** Grams (or ml) per portion: the nutrition follows the weight of one portion, from the base per portion (no compounding). */
    fun setSize(text: String) {
        val c = counted ?: return
        c.size.value = text
        sizeEdited()
        render()
    }

    fun setPortionName(name: String) { counted?.name?.value = name; sizeEdited() }

    fun setPortionUnit(unit: FoodUnit) {
        val c = counted ?: return
        c.unit.value = unit
        fields.unit.value = unit
        sizeEdited()
    }

    /** The size of one portion is out of range (PO1 c): `portion.sizeRange` shows under the size field. */
    val sizeBad = MutableStateFlow(false)
    private var sizeTouched = false

    private fun sizeEdited() { sizeTouched = true; sizeBad.value = false; errors.value -= FoodField.AMOUNT }

    /**
     * Local check of the count (above 0, at most 100) and the size (above 0, at most 500 or 1000 for a bord and a portie); true = something is bad,
     * its line is set. Plain items have nothing to check.
     */
    fun portionBad(): Boolean {
        val c = counted ?: return false
        val unit = c.unit.value
        var bad = false
        if (!Portions.countOk(Portions.countOf(c.count.value))) { errors.value += FoodField.AMOUNT to FoodText.fieldErrorKey(FoodField.AMOUNT, unit); bad = true }
        val sizeOk = Portions.sizeOk(c.name.value, Portions.countOf(c.size.value))
        sizeBad.value = !sizeOk
        if (!sizeOk) { errors.value -= FoodField.AMOUNT; bad = true }
        return bad
    }

    /** The server's lines for this item: a 400 `amount` while the size is the edited field is the size line, not the count's. */
    fun serverLines(lines: Map<FoodField, String>) {
        if (counted != null && sizeTouched && FoodField.AMOUNT in lines) {
            sizeBad.value = true
            errors.value = lines - FoodField.AMOUNT
        } else errors.value = lines
    }

    /**
     * The person typed kcal or a macro in "Aanpassen": that is the new nutrition per portion at the current count, or (a plain item) the new
     * nutrition at the typed amount that a later amount change scales.
     */
    fun typedNutrition() {
        val c = counted ?: return scale.rebase(fields, lang)
        val count = Portions.countOf(c.count.value)
        val size = Portions.countOf(c.size.value)
        if (count == null || size == null) return
        c.per = Portions.perOf(fields.kcalValue()?.takeIf { it.isFinite() }, fields.proteinValue()?.takeIf { it.isFinite() }, fields.carbsValue()?.takeIf { it.isFinite() }, fields.fatValue()?.takeIf { it.isFinite() }, count, fields.alcoholValue()?.takeIf { it.isFinite() })
        c.perSize = size
    }

    private fun render() {
        val c = counted ?: return
        val count = Portions.countOf(c.count.value)
        val size = Portions.countOf(c.size.value)
        if (count == null || size == null) { fields.amount.value = ""; return }
        val n = c.per.forSize(c.perSize, size).times(count)
        fields.amount.value = Portions.field(count * size, lang)
        fields.kcal.value = FoodText.field(n.kcal, lang)
        fields.protein.value = FoodText.field(n.protein, lang)
        fields.carbs.value = FoodText.field(n.carbs, lang)
        fields.fat.value = FoodText.field(n.fat, lang)
        fields.alcohol.value = FoodText.field(n.alcohol, lang)
    }

    /** The portion the item counts as the fields say; null for a plain item or a size that is not a number. */
    fun currentPortion(): FoodPortion? {
        val c = counted ?: return null
        val size = Portions.countOf(c.size.value) ?: return null
        return if (c.unit.value == FoodUnit.ML) FoodPortion(c.name.value, ml = size) else FoodPortion(c.name.value, grams = size)
    }

    // ADR 0041 section 8, V8: the item's micros as the estimate gave them, with the kcal, amount and unit it had. "Aanpassen" makes them FOLLOW THE KCAL (one
    // helper, `Micros.followKcal`, from these opening values, so no edit compounds): an amount edit that leaves the kcal alone leaves them alone;
    // a unit change drops them. Never typed by hand.
    private val openMicros = item.micros
    private val openNova = item.nova
    private val openAmount = item.amount
    private val openUnit = item.unit
    private val openKcal = item.kcal
    private val openAmountText = fields.amount.value
    private val openKcalText = fields.kcal.value

    /**
     * The micros of the item at the kcal the fields say now (what the read mode shows and the POST sends, next to that kcal and the macros); null when
     * the item knows none, the unit changed or the typed kcal is not above 0. A text left as it opened is the opening value (the text is rounded to one
     * decimal: 0.33 reads 0,3 and must not scale the item).
     */
    fun micros(): Map<String, Double>? {
        val amount = if (fields.amount.value == openAmountText) openAmount else fields.amountValue()
        val kcal = if (fields.kcal.value == openKcalText) openKcal else fields.kcalValue()
        return Micros.followKcal(openMicros, openKcal, kcal, openAmount, openUnit, amount, fields.unit.value)
    }

    /** The item as the current fields say (what the read mode shows and what is POSTed). */
    fun current(): EstimateItem = EstimateItem(
        name = fields.name.value.trim(), amount = fields.amountValue()?.takeIf { it.isFinite() } ?: 0.0, unit = fields.unit.value,
        kcal = fields.kcalValue()?.takeIf { it.isFinite() }, proteinG = fields.proteinValue()?.takeIf { it.isFinite() },
        carbsG = fields.carbsValue()?.takeIf { it.isFinite() }, fatG = fields.fatValue()?.takeIf { it.isFinite() },
        alcoholG = fields.alcoholValue()?.takeIf { it.isFinite() },
        product = product, portion = currentPortion(), count = counted?.let { Portions.countOf(it.count.value) },
        micros = micros(),
        // ADR 0042 row 19 (N7): the group describes the food, never the amount: "Aanpassen" keeps it as the estimate gave it.
        nova = openNova,
    )
}

/** The estimate confirm step (food.md 5, D57): every item is shown, nothing is pre-saved; each item that stays is its own POST, in order. */
class EstimateConfirmForm(
    env: FoodEnv,
    private val date: String,
    initialSlot: MealSlot?,
    items: List<EstimateItem>,
    dropped: Int,
    /** ADR 0029 section 5: the model's one clause about what it assumed ("ongeveer 1 bord, ~450 g"); null when it said none. */
    val assumption: String?,
    /** ADR 0022 F17.1: the names of the dropped items (at most 10); empty when the server named none. */
    droppedNames: List<String> = emptyList(),
    /** After a run that saved something: the items saved so far, the slot, and whether none is left to retry. */
    private val onSaved: (count: Int, slot: MealSlot, complete: Boolean) -> Unit,
) : FoodForm(env, initialSlot) {
    /** What the dropped line shows: how many items were left out and which of them the server named. */
    data class Dropped(val count: Int, val names: List<String>) {
        /** F17.6: items the server left out without naming them (`dropped` minus the names): their own line follows the named one. */
        val unnamed: Int get() = (count - names.size).coerceAtLeast(0)
    }

    private val _dropped = MutableStateFlow(Dropped(dropped, droppedNames))
    val droppedState: StateFlow<Dropped> = _dropped.asStateFlow()
    val dropped: Int get() = _dropped.value.count
    val droppedNames: List<String> get() = _dropped.value.names

    /** F17.6: "{name} zelf invullen" was added in Snel (null: the unnamed one): that item is no longer dropped. */
    fun ownAdded(name: String?) {
        val d = _dropped.value
        val names = if (name != null && name in d.names) d.names - name else d.names
        _dropped.value = Dropped((d.count - 1).coerceAtLeast(names.size), names)
    }

    private val _drafts = MutableStateFlow(items.mapIndexed { i, it -> EstimateDraft(i, it, env.lang()) })
    val drafts: StateFlow<List<EstimateDraft>> = _drafts.asStateFlow()

    private val count = MutableStateFlow(items.size)
    override val commitKey: StateFlow<String> = MutableStateFlow("estimate.addShort").asStateFlow()
    override val commitCount: StateFlow<Int> = count.asStateFlow()

    private val _partial = MutableStateFlow<Pair<Int, Int>?>(null)
    /** (saved, total) after a failure part-way: `estimate.partial` shows above the list. */
    val partial: StateFlow<Pair<Int, Int>?> = _partial.asStateFlow()

    /** After a partial save the slot is locked: the cumulative "n items added to {slot}" line must name the slot they went to. */
    override fun slotChosen(value: MealSlot) {
        if (savedBefore == 0) super.slotChosen(value)
    }

    val slotLocked: Boolean get() = savedBefore > 0

    /** "Weglaten": the item leaves the list (no confirm). */
    fun leaveOut(key: Int) {
        _drafts.value = _drafts.value.filter { it.key != key }
        count.value = _drafts.value.size
    }

    /** ADR 0029 P6: the item becomes [option]; a tap on the current one only settles the doubt and closes the list, so typed values stay. Nothing while the items are being saved. */
    fun choose(key: Int, option: EstimateItem) {
        if (saving.value) return
        _drafts.value = _drafts.value.map { d ->
            if (d.key != key) d
            else if (d.picked.product?.code == option.product?.code) d.answered()
            else d.withOption(option)
        }
    }

    override fun unitNow(): FoodUnit = FoodUnit.G
    override fun check(): Map<FoodField, String> = emptyMap()
    override suspend fun send(slot: MealSlot) = Unit

    override fun save(onDone: () -> Unit) {
        if (saving.value) return
        val list = _drafts.value
        val chosen = slot.value
        markSlotMissing(chosen == null)
        if (list.isEmpty() || chosen == null) return
        // S1 on every item first; an item that fails stays open with its lines and nothing is sent.
        var bad = false
        list.forEach { d ->
            val lines = d.fields.check()
            d.errors.value = lines
            d.general.value = null
            val portionBad = d.portionBad()
            if (lines.isNotEmpty() || portionBad) { d.editing.value = true; bad = true }
        }
        if (bad) return
        setSaving(true)
        _partial.value = null
        scope.launch {
            var saved = 0
            var failed = false
            try {
                for (d in list) {
                    val item = d.current()
                    try {
                        env.api.addFoodEntry(
                            FoodEntryInput(
                                date = date, slot = chosen, source = FoodSource.ESTIMATE, name = item.name, amount = item.amount, unit = item.unit,
                                kcal = item.kcal, proteinG = item.proteinG, carbsG = item.carbsG, fatG = item.fatG, alcoholG = item.alcoholG,
                                // ADR 0030: a counted item sends the portion and the count; the server computes amount = count x grams.
                                portion = item.portion, count = item.count.takeIf { item.portion != null },
                                // ADR 0041 V8: the micros of the amount sent here (scaled with it, dropped on a unit change); the server cleans them.
                                micros = item.micros,
                                // ADR 0042 row 19: `{group, source}` as the estimate gave it (UNKNOWN is never sent).
                                nova = Nova.sent(item.nova),
                            ),
                        )
                        saved++
                        _drafts.value = _drafts.value.filter { x -> x.key != d.key }
                        count.value = _drafts.value.size
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: ApiException) {
                        val issue = FoodText.writeIssue(e, item.unit)
                        d.serverLines(issue.fields)
                        d.general.value = issue.general
                        d.editing.value = true
                        // F11: the run goes on past a failed item; the ones that saved leave the list, the failed ones stay open.
                        failed = true
                    }
                }
            } finally {
                setSaving(false)
            }
            savedBefore += saved
            if (saved > 0) onSaved(savedBefore, chosen, !failed)
            if (failed) _partial.value = savedBefore to (savedBefore + _drafts.value.size) else if (saved > 0) onDone()
        }
    }

    /** Items saved by earlier attempts of this step (a retry sends only what is left, never a saved item again). */
    private var savedBefore = 0
}

/**
 * Whether describing is available (coach on and a model linked, as F18's link reads it), and the flows the screen collects so it redraws when
 * the coach profile or the model arrive. [FoodAddStore] sets it on its [FoodStore] in its `init`; a [FoodStore] built without a [FoodAddStore]
 * keeps the default probe, so its editors silently offer no coach estimate.
 */
class DescribeProbe(val available: () -> Boolean = { false }, val watch: List<StateFlow<Any?>> = emptyList(), /** Reads the coach profile and the model (the add flow's own read). */ val warm: () -> Unit = {})

/**
 * The entry editor (food.md 6, D58): the fields by source. OFF with its per-100 values recomputes from the amount, a
 * recipe entry takes servings only, everything else edits name, amount, kcal and macros. A GARMIN item has no editor.
 */
class EditForm(
    env: FoodEnv,
    val entry: FoodEntry,
    private val onSaved: (FoodEntry) -> Unit,
    private val onDeleted: (name: String, slot: MealSlot) -> Unit,
    /** ENTRY_NOT_FOUND: the day is read again and the editor closes. */
    private val onGone: () -> Unit = {},
    /** The unit of an Open Food Facts product (g or ml); the server rejects a mismatch (F12.2). */
    private val productUnit: FoodUnit = if (entry.unit == FoodUnit.ML) FoodUnit.ML else FoodUnit.G,
    /** F32.5: whether describing is available; the link "Laat de coach schatten" shows only then. */
    val describing: DescribeProbe = DescribeProbe(),
) : FoodForm(env, entry.slot) {
    /** QUICK ignores amount and unit (F1.4, F12.3): its editor has no amount field and sends 1 serving. */
    val quick: Boolean = entry.source == FoodSource.QUICK
    override fun fail(e: ApiException) {
        super.fail(e)
        if (gone.value) onGone()
    }

    /** COUNT (ADR 0030): an ESTIMATE or OFF entry that counts a portion shows and edits the count; the size of one portion is not edited here. */
    enum class Kind { OFF, RECIPE, FREE, COUNT }

    private val entryPortionSize: Double? = entry.portion?.size
    private val entryCount: Double? = entry.count?.takeIf { it > 0 }
    val kind: Kind = when {
        entryPortionSize != null && entryCount != null && (entry.source == FoodSource.ESTIMATE || entry.source == FoodSource.OFF || entry.source == FoodSource.OWN) -> Kind.COUNT
        // F28.6e: an OWN entry's editor is the product editor, like OFF (amount from its own snapshot, never a verb to change the product).
        (entry.source == FoodSource.OFF || entry.source == FoodSource.OWN) && entry.per100 != null -> Kind.OFF
        entry.source == FoodSource.PLANNED || entry.source == FoodSource.MEALIE -> Kind.RECIPE
        else -> Kind.FREE
    }
    /** The amount shows with at most 2 decimals (33,75 g stays 33,75; F36 D97 ruling), like a count and servings. */
    val fields = NutritionFields.of(entry.name, entry.amount, entry.unit, entry.kcal, entry.proteinG, entry.carbsG, entry.fatG, env.lang(), entry.alcoholG)
        .also { it.amount.value = Portions.field(entry.amount, env.lang()) }
    /** Servings show with at most 2 decimals like a count; an untouched text sends the stored number (0,75 stays 0,75, never 0,8; F36 D97). */
    val servings = MutableStateFlow(Portions.field(entry.amount, env.lang()))
    private val openingServings = servings.value
    private fun servingsNow(): Double? = if (servings.value == openingServings) entry.amount else FoodText.parseDecimal(servings.value)
    private val opening = fields.snapshot() + entry.slot.name
    private val openAmountText = fields.amount.value
    private val openKcalText = fields.kcal.value
    private val openUnitValue = fields.unit.value

    /** Issue 26: a FREE entry with an amount (not QUICK) scales its nutrition with the typed amount, from the stored or the last typed values. */
    private val scale: AmountScale =
        if (kind == Kind.FREE && !quick) AmountScale.opened(entry.amount, entry.unit, entry.kcal, entry.proteinG, entry.carbsG, entry.fatG, entry.alcoholG) else AmountScale.none()

    /** The amount was typed: a FREE entry's kcal and macros follow it; an OFF entry's preview follows by itself ([preview]). */
    fun setAmount(text: String) {
        fields.amount.value = text
        scale.follow(fields, env.lang()).forEach { edited(it) }
        edited(FoodField.AMOUNT)
        touched()
    }

    /**
     * ADR 0041 section 8: the editor's read-only micros block shows only while the amount, the unit and the kcal are as the entry opened (as typed text,
     * so a rounded field never counts as an edit). Typed away, the stored values no longer describe what is typed (the server scales on save, V8): the
     * block is hidden. It never sends anything: a PATCH has no micros.
     */
    fun microsShown(): Boolean = fields.amount.value == openAmountText && fields.kcal.value == openKcalText && fields.unit.value == openUnitValue

    /** ADR 0042 section 8: the NOVA option chosen in the editor (1..4, null = Onbekend); it opens as the entry's stored group. */
    val novaChoice = MutableStateFlow(Nova.selected(entry.nova))

    /** The control exists for every entry but a GARMIN one. */
    val novaShown: Boolean = Nova.editable(entry.source)

    fun setNova(group: Int?) { novaChoice.value = group; touched() }

    /** The count of a COUNT entry, as typed. */
    val count = MutableStateFlow(Portions.field(entryCount ?: 1.0, env.lang()))
    private val openingCount = count.value
    /** The count the entry would have: an untouched text is the stored count (0,125 shows as 0,13 and is still sent as 0,125). */
    private fun countNow(): Double? = if (count.value == openingCount) entryCount else Portions.countOf(count.value)
    /** Nutrition of ONE portion, from what the entry holds; a count change multiplies it (the server does the same from its unrounded copy). */
    private val per: Portions.Per = Portions.perOf(entry.kcal, entry.proteinG, entry.carbsG, entry.fatG, entryCount ?: 1.0, entry.alcoholG)
    private var perOverride: Portions.Per? = null
    private var nutritionTyped = false

    /**
     * The person (or the coach, F32) typed kcal or a macro. COUNT (ESTIMATE only): the new nutrition per portion at the current count, sent with the
     * count. FREE: the new nutrition at the typed amount, which a later amount change scales (issue 26).
     */
    fun typedNutrition() {
        if (kind == Kind.FREE) return scale.rebase(fields, env.lang())
        val c = countNow() ?: return
        nutritionTyped = true
        perOverride = Portions.perOf(fields.kcalValue()?.takeIf { it.isFinite() }, fields.proteinValue()?.takeIf { it.isFinite() }, fields.carbsValue()?.takeIf { it.isFinite() }, fields.fatValue()?.takeIf { it.isFinite() }, c, fields.alcoholValue()?.takeIf { it.isFinite() })
    }

    fun setCount(text: String) {
        count.value = text
        // The text the editor opened with stands for the STORED count (0,13 is 0,125): what the lines show is what [countNow] sends (review N4).
        val c = (if (text == openingCount) entryCount else Portions.countOf(text)) ?: return
        val n = (perOverride ?: per).times(c)
        fields.amount.value = Portions.field(c * (entryPortionSize ?: 1.0), env.lang())
        fields.kcal.value = FoodText.field(n.kcal, env.lang())
        fields.protein.value = FoodText.field(n.protein, env.lang())
        fields.carbs.value = FoodText.field(n.carbs, env.lang())
        fields.fat.value = FoodText.field(n.fat, env.lang())
        fields.alcohol.value = FoodText.field(n.alcohol, env.lang())
        edited(FoodField.AMOUNT)
        touched()
    }

    fun step(dir: Int) = setCount(Portions.stepped(count.value, dir, entryPortionSize ?: 1.0, env.lang()))

    // ---- ADR 0022 F32: "Laat de coach schatten" for an item with unknown macros ----

    /**
     * F32.1: a counted QUICK or ESTIMATE entry (not Garmin, not hidden, not invalid) with protein, carbs or fat unknown; a QUICK entry needs its name
     * (the model gets it). The link also needs describing to be available ([describing]) and is gone once the coach answered or refused for good.
     */
    val estimable: Boolean = (entry.source == FoodSource.QUICK || entry.source == FoodSource.ESTIMATE) && !entry.hidden && !entry.invalid &&
        (entry.proteinG == null || entry.carbsG == null || entry.fatG == null) && !entry.name.isNullOrBlank()

    private val _macroLink = MutableStateFlow(estimable)
    /** The link is still on offer in this editor session (an error that keeps it, or none yet). */
    val macroLink: StateFlow<Boolean> = _macroLink.asStateFlow()
    private val _macroBusy = MutableStateFlow(false)
    /** The request runs: the link shows `estimate.working` and is not tappable. */
    val macroBusy: StateFlow<Boolean> = _macroBusy.asStateFlow()
    private val _macroFilled = MutableStateFlow(false)
    /** The coach filled at least one field: the line `food.entry.estimated` shows under the fields. */
    val macroFilled: StateFlow<Boolean> = _macroFilled.asStateFlow()
    private val _macroProblem = MutableStateFlow<ApiException?>(null)
    /** The last refusal; [FoodText.macroEstimateProblem] words it (null there = nothing to say). */
    val macroProblem: StateFlow<ApiException?> = _macroProblem.asStateFlow()

    /** What the fields held when the editor opened: a field the person changed since is theirs and is never overwritten (F32.6). */
    private val openProtein = fields.protein.value
    private val openCarbs = fields.carbs.value
    private val openFat = fields.fat.value
    private val openAlcohol = fields.alcohol.value

    /** The link to show now: eligible, describing available, on offer. */
    fun macroLinkShown(): Boolean = estimable && _macroLink.value && describing.available()

    private var macroJob: kotlinx.coroutines.Job? = null

    private val _macroFocus = MutableStateFlow<FoodField?>(null)
    /** F33.1 (b): after a fill, the first field the coach filled (protein, carbs, fat, alcohol): the screen moves focus there. */
    val macroFocus: StateFlow<FoodField?> = _macroFocus.asStateFlow()

    /** The editor closed or another opened: a request still running is dropped (F32). */
    fun cancelEstimate() { macroJob?.cancel(); macroJob = null; _macroBusy.value = false }

    /** One POST; nothing is stored. A tap while it runs or after the link is gone does nothing (the link keeps its node while busy, F33.1). */
    fun estimateMacros() {
        if (!macroLinkShown() || _macroBusy.value) return
        _macroBusy.value = true
        _macroProblem.value = null
        _macroFocus.value = null
        macroJob = scope.launch {
            try {
                val answer = env.api.estimateMacros(entry.id, env.lang().code)
                fill(answer)
                _macroLink.value = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (e.code == "ENTRY_NOT_FOUND") {
                    // F32.5 (d): the editor's own gone path (the entry vanished): it closes and the day is read again.
                    _macroLink.value = false
                    fail(e)
                } else {
                    _macroProblem.value = e
                    if (!FoodText.macroEstimateKeepsLink(e)) _macroLink.value = false
                }
            } finally {
                _macroBusy.value = false
            }
        }
    }

    /** F32.5-6: only the fields named in `filled`, and only those still as the editor opened them. */
    private fun fill(answer: MacroEstimate) {
        var filled = false
        var firstFilled: FoodField? = null
        fun put(name: String, value: Double?, flow: MutableStateFlow<String>, opened: String, field: FoodField) {
            if (name !in answer.filled || value == null || flow.value != opened) return
            flow.value = FoodText.field(value, env.lang())
            edited(field)
            filled = true
            if (firstFilled == null) firstFilled = field
        }
        put("proteinG", answer.proteinG, fields.protein, openProtein, FoodField.PROTEIN)
        put("carbsG", answer.carbsG, fields.carbs, openCarbs, FoodField.CARBS)
        put("fatG", answer.fatG, fields.fat, openFat, FoodField.FAT)
        put("alcoholG", answer.alcoholG, fields.alcohol, openAlcohol, FoodField.ALCOHOL)
        if (!filled) return
        if (fields.alcohol.value != openAlcohol) fields.showAlcohol()
        edited(FoodField.MACROS)
        // An ESTIMATE entry that counts a portion sends its nutrition only when typed (F12.3): a fill is nutrition the person saves.
        // A FREE entry: the filled values join the base a later amount change scales (issue 26, as F28.7d for a fixed-meal item).
        if (kind == Kind.COUNT || kind == Kind.FREE) typedNutrition()
        touched()
        _macroFilled.value = true
        _macroFocus.value = firstFilled
    }

    private val _deleting = MutableStateFlow(false)
    val deleting: StateFlow<Boolean> = _deleting.asStateFlow()

    /** The units of an OFF entry: g or ml, and portie when the entry knows a serving size. */
    val units: List<FoodUnit> = listOfNotNull(productUnit, FoodUnit.SERVING.takeIf { entry.servingG != null })

    /** Marks the form dirty when something differs from its opening value; the screens call it after each edit. */
    fun touched() {
        dirtyFlow.value = (fields.snapshot() + slot.value?.name.orEmpty()) != opening || (kind == Kind.RECIPE && servings.value != openingServings) ||
            (kind == Kind.COUNT && count.value != openingCount) || (novaShown && Nova.patch(entry.nova, novaChoice.value) != null)
    }

    override fun unitNow(): FoodUnit = when (kind) {
        Kind.RECIPE -> FoodUnit.SERVING
        Kind.COUNT -> entry.portion?.unit ?: fields.unit.value
        else -> fields.unit.value
    }

    /** The amount a COUNT entry would have: count x grams of one portion; null while the count is not a number above 0. */
    private fun countedAmount(): Double? = countNow()?.let { it * (entryPortionSize ?: 1.0) }


    /** The unit track of an Open Food Facts entry converts the amount through the serving size (food.md 4.5). */
    fun setUnit(to: FoodUnit) {
        val a = fields.amountValue()?.takeIf { it.isFinite() }
        if (a != null && kind == Kind.OFF) fields.amount.value = FoodText.field(FoodText.convertAmount(a, fields.unit.value, to, entry.servingG), env.lang())
        fields.unit.value = to
    }

    override fun check(): Map<FoodField, String> = when (kind) {
        Kind.RECIPE -> FoodText.validationLines(FoodText.validate("", servingsNow(), FoodUnit.SERVING, 0.0, null, null, null), FoodUnit.SERVING).filterKeys { it == FoodField.AMOUNT }
        Kind.OFF -> {
            val n = offNutrition()
            FoodText.validationLines(FoodText.validate(entry.name.orEmpty(), amountNow(), fields.unit.value, n?.kcal, n?.protein, n?.carbs, n?.fat, n?.alcohol) - FoodField.MACROS - FoodField.ALCOHOL, fields.unit.value)
        }
        Kind.FREE -> fields.check(amountFixed = if (quick) 1.0 else amountNow())
        Kind.COUNT -> {
            val unit = unitNow()
            val amountBad = FoodText.validate("", countedAmount(), unit, 0.0, null, null, null).filter { it == FoodField.AMOUNT }.toSet() +
                (if (Portions.countOk(countNow())) emptySet() else setOf(FoodField.AMOUNT))
            val own = when {
                entry.source != FoodSource.ESTIMATE -> emptyMap()
                nutritionTyped -> FoodText.validationLines(FoodText.validate(fields.name.value.trim(), countedAmount() ?: 1.0, unit, fields.kcalValue(), fields.proteinValue(), fields.carbsValue(), fields.fatValue(), fields.alcoholValue()) - FoodField.AMOUNT, unit)
                else -> FoodText.validationLines(FoodText.validate(fields.name.value.trim(), 1.0, unit, 0.0, null, null, null) - FoodField.AMOUNT, unit)
            }
            FoodText.validationLines(amountBad, unit) + own
        }
    }

    /** The amount the entry would have: an untouched text (and unit) is the stored number, so 33,75 is never sent as 33,8. */
    private fun amountNow(): Double? =
        if (fields.amount.value == openAmountText && fields.unit.value == openUnitValue) entry.amount else fields.amountValue()

    private fun offNutrition(): FoodText.Nutrition? {
        val amount = amountNow()?.takeIf { it.isFinite() && it > 0 } ?: return null
        val per = entry.per100 ?: return null
        return FoodText.productNutrition(per, amount, fields.unit.value, entry.servingG)
    }

    /** The preview of an OFF entry's new amount; null for the other kinds or an unreadable amount. */
    fun preview(): FoodText.Nutrition? = if (kind == Kind.OFF) offNutrition() else null

    override suspend fun send(slot: MealSlot) {
        fun r1(v: Double?) = v?.let { (it * 10).roundToInt() / 10.0 }
        val input = when (kind) {
            Kind.RECIPE -> {
                val s = servingsNow()
                FoodEntryInput(date = entry.date, slot = slot, source = entry.source, name = entry.name, amount = s, unit = FoodUnit.SERVING, servings = s, recipeId = entry.recipeId, plannedMealId = entry.plannedMealId)
            }
            Kind.OFF -> {
                val n = offNutrition()
                FoodEntryInput(
                    date = entry.date, slot = slot, source = entry.source, name = entry.name, amount = amountNow(), unit = fields.unit.value,
                    kcal = n?.kcal?.roundToInt()?.toDouble(), proteinG = r1(n?.protein), carbsG = r1(n?.carbs), fatG = r1(n?.fat), alcoholG = r1(n?.alcohol), productCode = entry.productCode,
                    ownProductId = entry.ownProductId.takeIf { entry.source == FoodSource.OWN },
                )
            }
            // ADR 0030: a count-only PATCH; the server reuses the grams per portion and multiplies the unrounded per-portion nutrition.
            // A rename alone sends name + count (never the rounded nutrition, so the stored per-portion values stay unrounded, PO2); the four
            // nutrition fields go only when the person typed nutrition (F12.3: all four together).
            Kind.COUNT -> {
                val renamed = entry.source == FoodSource.ESTIMATE && fields.name.value.trim() != entry.name.orEmpty().trim()
                val typed = entry.source == FoodSource.ESTIMATE && nutritionTyped
                FoodEntryInput(
                    slot = slot, name = if (renamed || typed) fields.name.value.trim() else null, count = countNow(),
                    kcal = if (typed) fields.kcalValue() else null, proteinG = if (typed) fields.proteinValue() else null,
                    carbsG = if (typed) fields.carbsValue() else null, fatG = if (typed) fields.fatValue() else null,
                    alcoholG = if (typed) fields.alcoholValue() else null,
                )
            }
            Kind.FREE -> FoodEntryInput(
                date = entry.date, slot = slot, source = entry.source, name = fields.name.value.trim(), amount = if (quick) 1.0 else amountNow(), unit = if (quick) FoodUnit.SERVING else fields.unit.value,
                // F12.3 as amended by F27.5: the five nutrition values go together (null = unknown or none); the server then replaces all five.
                kcal = fields.kcalValue(), proteinG = fields.proteinValue(), carbsG = fields.carbsValue(), fatG = fields.fatValue(), alcoholG = fields.alcoholValue(),
            )
        }
        // ADR 0042 row 10: `nova` only when the choice differs from the stored group (`{group: n}`, or `{group: null}` for Onbekend); any other edit leaves it out.
        val nova = if (novaShown) Nova.patch(entry.nova, novaChoice.value) else null
        onSaved(env.api.patchFoodEntry(entry.id, input.copy(nova = nova)))
    }

    /** "Verwijderen" after its confirmation: DELETE, then [onDone]; 404 closes like a save would. */
    fun delete(onDone: () -> Unit) {
        if (saving.value || _deleting.value) return
        _deleting.value = true
        scope.launch {
            var ok = false
            try {
                env.api.deleteFoodEntry(entry.id)
                ok = true
                onDeleted(FoodText.entryName(entry, env.lang()), entry.slot)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                fail(e)
            } finally {
                _deleting.value = false
            }
            if (ok || gone.value) onDone()
        }
    }
}

/**
 * The own-product form (ADR 0022 F28.6c, d): name, brand and barcode, g or ml, and the values per 100 (kcal required, the rest optional,
 * alcohol always offered here). [editing] null = a new product (POST); else the product being changed (PUT, and Verwijderen). Never prefilled from
 * Open Food Facts (F28.5): [name] is the person's own search words and [barcode] a code the lookup did not know. The server's answer maps to
 * word keys; a 404 on PUT or DELETE says `error.OWN_PRODUCT_NOT_FOUND` and has the list read again ([onGone]).
 */
class OwnProductForm(
    private val env: FoodEnv,
    val editing: FoodProduct?,
    name: String = "",
    barcode: String = "",
    private val onSaved: (FoodProduct) -> Unit,
    private val onDeleted: () -> Unit = {},
    private val onGone: () -> Unit = {},
) : SaveForm, CommitLabel {
    private val lang get() = env.lang()
    val name = MutableStateFlow(editing?.name ?: name)
    val brand = MutableStateFlow(editing?.brand.orEmpty())
    val barcode = MutableStateFlow(editing?.code?.takeIf { editing.ownProductId != null && !it.startsWith("own:") } ?: barcode)
    val unit = MutableStateFlow(if (editing?.unit == FoodUnit.ML) FoodUnit.ML else FoodUnit.G)
    val kcal = MutableStateFlow(FoodText.field(editing?.per100?.kcal, env.lang()))
    val protein = MutableStateFlow(FoodText.field(editing?.per100?.proteinG, env.lang()))
    val carbs = MutableStateFlow(FoodText.field(editing?.per100?.carbsG, env.lang()))
    val fat = MutableStateFlow(FoodText.field(editing?.per100?.fatG, env.lang()))
    val alcohol = MutableStateFlow(FoodText.field(editing?.per100?.alcoholG, env.lang()))

    private val opening = snapshot()
    private fun snapshot(): List<String> = listOf(name.value, brand.value, barcode.value, unit.value.code, kcal.value, protein.value, carbs.value, fat.value, alcohol.value)

    private val _saving = MutableStateFlow(false)
    override val saving: StateFlow<Boolean> = _saving.asStateFlow()
    /** False while the DELETE runs (the bar's Opslaan is off then). */
    private val _canSave = MutableStateFlow(true)
    override val canSave: StateFlow<Boolean> = _canSave.asStateFlow()
    private val _dirty = MutableStateFlow(false)
    override val dirty: StateFlow<Boolean> = _dirty.asStateFlow()
    private val _deleting = MutableStateFlow(false)
    val deleting: StateFlow<Boolean> = _deleting.asStateFlow()
    private val _fieldErrors = MutableStateFlow<Map<FoodField, String>>(emptyMap())
    val fieldErrors: StateFlow<Map<FoodField, String>> = _fieldErrors.asStateFlow()
    private val _general = MutableStateFlow<String?>(null)
    val general: StateFlow<String?> = _general.asStateFlow()

    override val commitKey: StateFlow<String> = MutableStateFlow("food.save").asStateFlow()
    override val commitCount: StateFlow<Int> = MutableStateFlow(1).asStateFlow()

    /** The unit word of `food.own.per100` ("Per 100 g"). */
    fun per100Title(): String = FoodText.w(lang, "food.own.per100", "unit" to FoodText.unitWord(unit.value, lang))

    /** A field was edited: its line goes, the dirty flag follows. */
    fun edited(field: FoodField) {
        if (field in _fieldErrors.value) _fieldErrors.value -= field
        if (field == FoodField.KCAL || field == FoodField.PROTEIN || field == FoodField.CARBS || field == FoodField.FAT || field == FoodField.ALCOHOL) _fieldErrors.value -= FoodField.MACROS
        _general.value = null
        _dirty.value = snapshot() != opening
    }

    fun setUnit(value: FoodUnit) {
        if (value != FoodUnit.G && value != FoodUnit.ML) return
        unit.value = value
        _dirty.value = snapshot() != opening
    }

    private fun input(): OwnProductInput = OwnProductInput(
        name = FoodText.stripControl(name.value), brand = FoodText.stripControl(brand.value).ifEmpty { null }, barcode = barcode.value.trim().ifEmpty { null }, unit = unit.value,
        per100 = Per100(FoodText.parseDecimal(kcal.value), FoodText.parseDecimal(protein.value), FoodText.parseDecimal(carbs.value), FoodText.parseDecimal(fat.value), FoodText.parseDecimal(alcohol.value)),
    )

    /** The local checks of F28.2 (an unreadable number is its field's problem). */
    private fun check(): Map<FoodField, String> {
        val bad = FoodText.validateOwn(
            name.value, brand.value, barcode.value, unit.value, FoodText.parseDecimal(kcal.value),
            FoodText.parseDecimal(protein.value), FoodText.parseDecimal(carbs.value), FoodText.parseDecimal(fat.value), FoodText.parseDecimal(alcohol.value),
        ).toMutableSet()
        return bad.associateWith { FoodText.ownFieldErrorKey(it) }
    }

    private fun fail(e: ApiException) {
        val issue = FoodText.ownWriteIssue(e)
        _fieldErrors.value = issue.fields
        _general.value = issue.general
        if (issue.gone) onGone()
    }

    override fun save(onDone: () -> Unit) {
        if (_saving.value || _deleting.value) return
        _general.value = null
        val errors = check()
        _fieldErrors.value = errors
        if (errors.isNotEmpty()) return
        _saving.value = true
        env.scope.launch {
            var saved: FoodProduct? = null
            try {
                val body = input()
                saved = if (editing?.ownProductId != null) env.api.updateOwnProduct(editing.ownProductId, body) else env.api.createOwnProduct(body)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                fail(e)
            } finally {
                _saving.value = false
            }
            saved?.let { onSaved(it); onDone() }
        }
    }

    /** "Verwijderen" after its confirmation (F28.6d): DELETE; the entries already logged stay as they are. */
    fun delete(onDone: () -> Unit) {
        val id = editing?.ownProductId ?: return
        if (_saving.value || _deleting.value) return
        _deleting.value = true
        _canSave.value = false
        env.scope.launch {
            var ok = false
            try {
                env.api.deleteOwnProduct(id)
                ok = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                fail(e)
            } finally {
                _deleting.value = false
                _canSave.value = true
            }
            if (ok) { onDeleted(); onDone() }
        }
    }
}
