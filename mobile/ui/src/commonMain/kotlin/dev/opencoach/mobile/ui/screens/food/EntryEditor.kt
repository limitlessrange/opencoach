package dev.opencoach.mobile.ui.screens.food

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.FoodSource
import dev.opencoach.mobile.api.FoodUnit
import dev.opencoach.mobile.i18n.food
import dev.opencoach.mobile.i18n.settingsWords
import dev.opencoach.mobile.state.EditForm
import dev.opencoach.mobile.state.FoodStore
import dev.opencoach.mobile.text.FoodField
import dev.opencoach.mobile.text.FoodText
import dev.opencoach.mobile.text.Portions
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.LocalNativeNav
import dev.opencoach.mobile.ui.Page
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.components.Segmented
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.components.stepper
import dev.opencoach.mobile.ui.screens.settings.ConfirmCard
import dev.opencoach.mobile.ui.screens.settings.FormBar
import dev.opencoach.mobile.ui.screens.settings.rememberConfirmer
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.i18n.v4

/** The entry editor as a page of its own (the phone sheet, and the Compose chrome): Annuleren and Opslaan are the bar's. */
@Composable
fun EntryEditorScreen(food: FoodStore, id: Long, onClose: () -> Unit) {
    val lang = LocalLang.current
    val native = LocalNativeNav.current
    val dayState by food.day.state.collectAsState()
    LaunchedEffect(id, dayState) { food.openEditor(id) }
    val form by food.editor.collectAsState()
    val loadError by food.editorError.collectAsState()
    val current = form ?: run {
        // F12.2: the product of an OFF entry in servings could not be loaded: that error's line, no guessed unit.
        // While it loads the sheet shows a spinner and no active Opslaan (the bar's commit is disabled: no form is registered).
        Page(maxWidth = 580.dp) {
            loadError?.let { Polite(FoodText.searchProblem(it, lang)) } ?: Box(Modifier.padding(top = 24.dp)) { dev.opencoach.mobile.ui.components.Spinner() }
        }
        return
    }
    val gone by current.gone.collectAsState()
    LaunchedEffect(gone) { if (gone) onClose() }
    val saving by current.saving.collectAsState()
    DisposableEffect(current, native) {
        native?.forms?.register(current)
        onDispose { native?.forms?.unregister(current) }
    }
    Column(Modifier.fillMaxSize()) {
        if (native == null) FormBar(lang.food["food.edit.title"], lang.settingsWords.serverSave, onCancel = { food.closeEditor(); onClose() }, enabled = true, saving = saving) {
            current.save { food.closeEditor(); onClose() }
        }
        Page(maxWidth = 580.dp) { EntryEditorContent(current, inline = false, onClose = { food.closeEditor(); onClose() }) }
    }
}

/** The fields of one entry by source (food.md 6). [inline]: the wide layouts expand the row in place with Annuleren | Opslaan at the bottom. */
@Composable
fun EntryEditorContent(form: EditForm, inline: Boolean, onClose: () -> Unit) {
    val lang = LocalLang.current
    val native = LocalNativeNav.current
    val confirmer = rememberConfirmer()
    val errors by form.fieldErrors.collectAsState()
    val saving by form.saving.collectAsState()
    val deleting by form.deleting.collectAsState()
    val slot by form.slot.collectAsState()
    val missing by form.slotMissing.collectAsState()
    val general by form.general.collectAsState()
    val unit by form.fields.unit.collectAsState()
    val amount by form.fields.amount.collectAsState()
    val servings by form.servings.collectAsState()
    val busy = saving || deleting
    val macroFocus by form.macroFocus.collectAsState()
    val entry = form.entry
    // Snapshots (`food-edit:<id>!confirm`): the question of Verwijderen is already asked (the harness has no touch).
    val debug = dev.opencoach.mobile.ui.LocalInitialDetail.current
    LaunchedEffect(form) {
        if (debug?.endsWith("!confirm") == true && native == null) {
            confirmer.ask(FoodText.w(lang, "food.edit.deleteConfirm", "name" to FoodText.entryName(entry, lang)), lang.food["food.edit.delete"], lang.food["food.edit.deleteNote"]) {}
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(FoodText.entryName(entry, lang), style = Gc.type.takeaway, color = Gc.colors.ink, modifier = Modifier.semantics { heading() })
        when (form.kind) {
            EditForm.Kind.RECIPE -> {
                Stepper(lang.food["food.edit.servings"], servings, enabled = !busy,
                    onMinus = { form.servings.value = stepServings(servings, -0.5, lang); form.edited(FoodField.AMOUNT); form.touched() },
                    onPlus = { form.servings.value = stepServings(servings, 0.5, lang); form.edited(FoodField.AMOUNT); form.touched() })
                errors[FoodField.AMOUNT]?.let { Polite(lang.food[it], Modifier.padding(horizontal = 16.dp), Gc.type.footnote) }
                // F19.2: the recipe's nutrition scaled by the stepper, the product editor's line; the server's numbers show after Opslaan.
                FoodText.recipePreview(entry, FoodText.parseDecimal(servings)?.takeIf { it.isFinite() }, lang)
                    ?.let { p -> Text(p, style = Gc.type.num, color = Gc.colors.ink, modifier = Modifier.testTag(RECIPE_PREVIEW).semantics { contentDescription = FoodText.plain(p) }) }
                Foot(lang.food["food.edit.recipeNote"])
            }
            EditForm.Kind.COUNT -> {
                // ADR 0030: the entry counts a portion: the count is edited (the PATCH sends the count only), the size of one portion is not.
                val words by form.portions.list.collectAsState()
                val countText by form.count.collectAsState()
                val kcalText by form.fields.kcal.collectAsState()
                val portion = entry.portion
                val own = entry.source == FoodSource.ESTIMATE
                if (own) FoodInput(lang.food["food.quick.name"], form.fields.name, { form.fields.name.value = it; form.edited(FoodField.NAME); form.touched() }, FoodField.NAME, errors, placeholder = lang.food["food.quick.nameHint"], enabled = !busy)
                if (portion != null) {
                    val word = Portions.word(words, portion.name, Portions.countOf(countText) ?: 2.0, lang)
                    CountStepper("$word ${FoodText.entryName(entry, lang)}", form.count, word, enabled = !busy, onText = { form.setCount(it) }, onStep = { form.step(it) })
                    Portions.perText(words, portion, lang)?.let { Foot(it, Modifier.padding(horizontal = 16.dp), soft = true) }
                }
                errors[FoodField.AMOUNT]?.let { Polite(lang.food[it], Modifier.padding(horizontal = 16.dp), Gc.type.footnote) }
                if (own) {
                    FoodInput(lang.food["food.quick.kcal"], form.fields.kcal, { form.fields.kcal.value = it; form.edited(FoodField.KCAL); form.typedNutrition(); form.touched() }, FoodField.KCAL, errors, KeyboardType.Decimal, enabled = !busy)
                    MacroRow(form.fields, errors, busy, focus = macroFocus) { form.edited(it); form.typedNutrition(); form.touched() }
                    MacroEstimate(form)
                } else {
                    val preview = remember(kcalText, countText) { FoodText.preview(whole(form.fields.kcalValue()), whole(form.fields.proteinValue()), whole(form.fields.carbsValue()), whole(form.fields.fatValue()), lang, form.fields.alcoholValue()?.takeIf { it.isFinite() }) }
                    preview?.let { p -> Text(p, style = Gc.type.num, color = Gc.colors.ink, modifier = Modifier.semantics { contentDescription = FoodText.plain(p) }) }
                    if (entry.source != FoodSource.OWN) Attribution(entry.productCode)
                }
            }
            EditForm.Kind.OFF -> {
                AmountRow {
                    FoodInput(lang.food["food.amount.title"], form.fields.amount, { form.fields.amount.value = it; form.edited(FoodField.AMOUNT); form.touched() }, FoodField.AMOUNT, errors, KeyboardType.Decimal, enabled = !busy, modifier = Modifier.widthIn(min = 140.dp).weight(1f))
                    if (form.units.size > 1) Box(unitsPlace(150.dp)) {
                        Segmented(form.units.map { FoodText.unitWord(it, lang) }, form.units.indexOf(unit).coerceAtLeast(0), { form.setUnit(form.units[it]); form.edited(FoodField.AMOUNT); form.touched() }, minHeight = 44.dp, a11yLabel = lang.food["food.amount.title"])
                    } else Text(FoodText.unitWord(form.units.first(), lang), style = Gc.type.subheadRegular, color = Gc.colors.ink2, modifier = Modifier.padding(top = 38.dp))
                }
                val n = remember(amount, unit) { form.preview() }
                n?.let { FoodText.preview(whole(it.kcal), whole(it.protein), whole(it.carbs), whole(it.fat), lang, it.alcohol) }
                    ?.let { p -> Text(p, style = Gc.type.num, color = Gc.colors.ink, modifier = Modifier.semantics { contentDescription = FoodText.plain(p) }) }
                // F28.5, F28.6e: an own entry has no Open Food Facts attribution and no verb to change the product.
                if (entry.source != FoodSource.OWN) Attribution(entry.productCode)
            }
            EditForm.Kind.FREE -> {
                FoodInput(lang.food["food.quick.name"], form.fields.name, { form.fields.name.value = it; form.edited(FoodField.NAME); form.touched() }, FoodField.NAME, errors, placeholder = lang.food["food.quick.nameHint"], enabled = !busy)
                // F12.3: a QUICK entry has no amount (1 serving is a placeholder).
                if (!form.quick) AmountRow {
                    // Issue 26: kcal and macros follow the typed amount.
                    FoodInput(lang.food["food.amount.title"], form.fields.amount, { form.setAmount(it) }, FoodField.AMOUNT, errors, KeyboardType.Decimal, enabled = !busy, modifier = Modifier.widthIn(min = 140.dp).weight(1f))
                    val units = listOf(FoodUnit.G, FoodUnit.ML, FoodUnit.SERVING)
                    Box(unitsPlace(170.dp)) {
                        Segmented(units.map { FoodText.unitWord(it, lang) }, units.indexOf(unit).coerceAtLeast(0), { form.fields.unit.value = units[it]; form.edited(FoodField.AMOUNT); form.touched() }, minHeight = 44.dp, a11yLabel = lang.food["food.amount.title"])
                    }
                }
                FoodInput(lang.food["food.quick.kcal"], form.fields.kcal, { form.fields.kcal.value = it; form.edited(FoodField.KCAL); form.typedNutrition(); form.touched() }, FoodField.KCAL, errors, KeyboardType.Decimal, enabled = !busy)
                MacroRow(form.fields, errors, busy, focus = macroFocus) { form.edited(it); form.typedNutrition(); form.touched() }
                MacroEstimate(form)
            }
        }
        SlotPicker(slot, missing, { form.slotChosen(it); form.touched() })
        // ADR 0042 section 8 + N21: the NOVA group after the nutrition fields AND the slot picker (the slot is edited often, NOVA rarely), before the micros
        // block; none for a GARMIN entry. A pick is sent only when it differs from the stored group.
        if (form.novaShown) {
            val novaChoice by form.novaChoice.collectAsState()
            NovaControl("entry.${entry.id}", novaChoice, entry.nova, enabled = !busy, onPick = { form.setNova(it) })
        }
        // ADR 0041 section 8 (design review A1 S7): the entry's vitamins and minerals come after every editable control, read-only (never typed by hand).
        // Hidden while the amount, unit or kcal differ from the entry (the stored values no longer describe what is typed; the server scales on save).
        val amountText by form.fields.amount.collectAsState()
        val kcalTyped by form.fields.kcal.collectAsState()
        val unitTyped by form.fields.unit.collectAsState()
        if (remember(amountText, kcalTyped, unitTyped) { form.microsShown() }) MicrosItemBlock(entry.micros, "entry.${entry.id}")
        general?.let { Polite(lang.food[it]) }
        // B6: at an accessibility size "Annuleren" and "Opslaan" stand one under the other (Opslaan first): half a row broke or shrank a word.
        if (inline) dev.opencoach.mobile.ui.components.GcWeightPair(
            start = { m -> dev.opencoach.mobile.ui.components.GcButton(lang.v4.cancel, { onClose() }, m, kind = dev.opencoach.mobile.ui.components.ActionKind.Secondary, enabled = !busy) },
            end = { m -> Box(m) { CommitCapsule(lang.settingsWords.serverSave, busy = saving, onClick = { form.save(onClose) }) } },
            endLeadsStack = true,
        )
        // Verwijderen is last: a hairline and a gap above it (D12), then a native action sheet (the Compose chrome draws a card).
        Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
            Hairline()
            ConfirmCard(confirmer)
            Box(Modifier.padding(top = 12.dp).heightIn(min = 44.dp).gcClickable(role = Role.Button, enabled = !busy) {
                val name = FoodText.entryName(entry, lang)
                val title = FoodText.w(lang, "food.edit.deleteConfirm", "name" to name)
                val run = { form.delete(onClose) }
                val nativeConfirm = native?.confirm
                if (nativeConfirm != null) nativeConfirm(title, lang.food["food.edit.delete"], lang.food["food.edit.deleteNote"], run)
                else confirmer.ask(title, lang.food["food.edit.delete"], lang.food["food.edit.deleteNote"], run = run)
            }, contentAlignment = Alignment.CenterStart) {
                // The request runs: the spinner takes the verb's place.
                if (deleting) dev.opencoach.mobile.ui.components.Spinner()
                else Text(lang.food["food.edit.delete"], style = Gc.type.subhead.copy(fontWeight = FontWeight(600)), color = Gc.colors.ink)
            }
        }
    }
}

/** Test tags of the coach estimate in the editor (ADR 0022 F32.5): the link, and the line after a fill. */
const val MACRO_ESTIMATE = "food.entry.estimate"
const val MACRO_ESTIMATED = "food.entry.estimated"
const val MACRO_PROBLEM = "food.entry.estimateProblem"

/**
 * ADR 0022 F32.5 (D96), under the macro fields: the quiet link "Laat de coach schatten" (busy: `estimate.working`, not tappable), the line
 * `food.entry.estimated` after a fill (ink2 footnote, polite live region) and the refusal's words in the error line.
 */
@Composable
private fun MacroEstimate(form: EditForm) {
    val lang = LocalLang.current
    // The coach profile and the model may arrive after the editor opened: reading them through the form redraws the link when they do.
    form.describing.watch.forEach { it.collectAsState().value }
    val link by form.macroLink.collectAsState()
    val busy by form.macroBusy.collectAsState()
    val filled by form.macroFilled.collectAsState()
    val problem by form.macroProblem.collectAsState()
    // An editor opened before the coach profile was read (a deep link, the Vandaag row) reads it once, like the add flow does when it opens.
    LaunchedEffect(form) { if (form.estimable && !form.describing.available()) form.describing.warm() }
    // Snapshots (`food-edit:<id>!fill`): the link is already tapped (the harness has no touch).
    val debug = dev.opencoach.mobile.ui.LocalInitialDetail.current
    val available = form.macroLinkShown()
    LaunchedEffect(form, available) { if (available && debug?.endsWith("!fill") == true) form.estimateMacros() }
    // F33.1 (d): an error that removes the link takes focus to the error line (focusable for this); one that keeps the link leaves focus on the link.
    val errorFocus = remember { FocusRequester() }
    val problemWords = problem?.let { FoodText.macroEstimateProblem(it, lang) }
    LaunchedEffect(problem, link) { if (problem != null && !link && problemWords != null) errorFocus.requestFocus() }
    Column(Modifier.fillMaxWidth()) {
        if (link && form.macroLinkShown()) {
            // F33.1 (a): the link keeps its node and focus while busy (the tap is ignored by the form, no `enabled = false`); the busy label is a polite live region.
            Verb(
                lang.food[if (busy) "estimate.working" else "food.search.estimate"],
                Modifier.testTag(MACRO_ESTIMATE).semantics { if (busy) liveRegion = LiveRegionMode.Polite },
            ) { form.estimateMacros() }
        }
        if (filled) Text(
            lang.food["food.entry.estimated"], style = Gc.type.footnote, color = Gc.colors.ink2,
            modifier = Modifier.padding(horizontal = 16.dp).testTag(MACRO_ESTIMATED).semantics { liveRegion = LiveRegionMode.Polite },
        )
        problemWords?.let { words ->
            Polite(words, Modifier.padding(horizontal = 16.dp).testTag(MACRO_PROBLEM).focusRequester(errorFocus).focusable())
        }
    }
}

/** Test tag of the recipe editor's preview line (F19.2). */
const val RECIPE_PREVIEW = "food.recipePreview"

private fun whole(v: Double?): Double? = v?.let { kotlin.math.round(it) }

private fun stepServings(text: String, delta: Double, lang: dev.opencoach.mobile.i18n.Lang): String {
    val current = FoodText.parseDecimal(text)?.takeIf { it.isFinite() } ?: 1.0
    return FoodText.field((current + delta).coerceIn(0.5, 20.0), lang)
}

/** Where the units of an amount stand: beside the field, level with its box; on a line of their own at an accessibility size, as in the add flow (#323). */
@Composable
private fun unitsPlace(width: androidx.compose.ui.unit.Dp): Modifier =
    if (Gc.a11y.accessibilitySize) Modifier.fillMaxWidth() else Modifier.width(width).padding(top = 24.dp)

/** A label with − value + (0.5 steps), 44 pt buttons. */
@Composable
internal fun Stepper(label: String, value: String, enabled: Boolean, onMinus: () -> Unit, onPlus: () -> Unit) {
    val c = Gc.colors
    // #89: one adjustable control (0.5 to 20 portions, 0.5 a step) for VoiceOver; the − and + stay tap targets for the finger.
    val now = (FoodText.parseDecimal(value)?.takeIf { it.isFinite() } ?: 1.0).toFloat()
    val oneControl = Modifier.stepper(label, value, now, 0.5f..20f, 0.5f, { direction -> if (direction < 0) onMinus() else onPlus() }, enabled = enabled)
    dev.opencoach.mobile.ui.components.StepperLine(
        Modifier.fillMaxWidth().then(oneControl).heightIn(min = 52.dp).clip(Gc.shapes.control).background(c.surface2).padding(horizontal = 16.dp),
        label = { m -> Text(label, style = Gc.type.subheadRegular, color = c.ink, modifier = m.clearAndSetSemantics { }) },
    ) {
        StepButton(dev.opencoach.mobile.ui.icons.GcIcons.Minus, "$label −", enabled, onMinus)
        // At least 56, not exactly, at an accessibility size (#323): "1,5" is wider there and stood on two lines.
        val room = if (Gc.a11y.accessibilitySize) Modifier.widthIn(min = 56.dp).padding(horizontal = Gc.spacing.s8) else Modifier.width(56.dp)
        Text(value, style = Gc.type.num, color = c.ink, modifier = room.semantics { contentDescription = "$label: $value" }, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        StepButton(dev.opencoach.mobile.ui.icons.GcIcons.Plus, "$label +", enabled, onPlus)
    }
}

@Composable
internal fun StepButton(icon: androidx.compose.ui.graphics.vector.ImageVector, spoken: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(Gc.shapes.capsule).border(1.dp, Gc.colors.edge, Gc.shapes.capsule).gcClickable(role = Role.Button, enabled = enabled, shape = Gc.shapes.capsule, onClick = onClick).semantics { contentDescription = spoken },
        contentAlignment = Alignment.Center,
    ) {
        // A drawn glyph, centred in the circle at any text size (the text "−" / "+" sat low at AX5 with the font's own line box); as the list's "+".
        androidx.compose.material3.Icon(icon, contentDescription = null, tint = Gc.colors.ink, modifier = Modifier.size(dev.opencoach.mobile.ui.components.gcIconSize(22.dp)))
    }
}
