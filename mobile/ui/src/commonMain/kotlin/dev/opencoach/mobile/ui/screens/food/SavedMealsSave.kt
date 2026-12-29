package dev.opencoach.mobile.ui.screens.food

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.MealSlot
import dev.opencoach.mobile.i18n.food
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.i18n.settingsWords
import dev.opencoach.mobile.i18n.v4
import dev.opencoach.mobile.state.CoachStore
import dev.opencoach.mobile.state.FoodStore
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.MealSaveForm
import dev.opencoach.mobile.state.SaveFocusTarget
import dev.opencoach.mobile.text.FixedMealText
import dev.opencoach.mobile.text.FoodText
import dev.opencoach.mobile.text.SavedMealText
import dev.opencoach.mobile.text.SlotGroup
import dev.opencoach.mobile.text.TickRow
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.LocalNativeNav
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.ClickFocus
import dev.opencoach.mobile.ui.components.clickFocus
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.GcTextField
import dev.opencoach.mobile.ui.components.gcFocusRing
import dev.opencoach.mobile.ui.theme.Gc

// "Bewaar maaltijd" on the day page (D97 2): the verb row under a slot, the result line under the slot head and the save form. Which verbs show, the ticks, the
// total and the lines are `SavedMealText` / `MealSaveForm` in :shared; these composables draw them. The form is one composable (`SavedMealSaveForm`) that the
// docked day page draws in place of the verb row and a native sheet hosts (with the bar's Annuleren, title and Opslaan).

object SaveTags {
    fun verb(slot: MealSlot) = "food.meals.save.$slot"
    fun notice(slot: MealSlot) = "food.meals.saved.$slot"
    const val VERBS = "food.meals.verbs"
    const val FORM = "food.meals.saveForm"
    const val TITLE = "food.meals.saveForm.title"
    const val NAME = "food.meals.saveForm.name"
    const val ITEMS = "food.meals.saveForm.items"
    const val ITEMS_ERROR = "food.meals.saveForm.itemsError"
    const val TOTAL = "food.meals.saveForm.total"
    const val LEFT_OUT = "food.meals.saveForm.leftOut"
    const val QUESTION = "food.meals.saveForm.question"
    const val REPLACE = "food.meals.saveForm.replace"
    const val STALE = "food.meals.saveForm.stale"
    const val GENERAL = "food.meals.saveForm.general"
    const val SAVE = "food.meals.saveForm.save"
    const val CANCEL = "food.meals.saveForm.cancel"
    fun row(id: Long) = "food.meals.saveForm.row.$id"
    fun box(id: Long) = "food.meals.saveForm.box.$id"
    fun rowName(id: Long) = "food.meals.saveForm.rowName.$id"
}

/** Where the Compose day page draws the save form itself: wide (docked) and the Compose chrome; under the SwiftUI shell on a phone the sheet is native. */
@Composable
internal fun saveFormInPlace(wide: Boolean): Boolean = wide || LocalNativeNav.current == null

/**
 * The native save sheet's page (`food-meal-save`): the form the store holds, drawn without its own heading and buttons (the sheet's bar has the title, Annuleren
 * and Opslaan). Nothing while the store holds no form (the sheet is going away).
 */
@Composable
fun MealSaveRoute(food: FoodStore) {
    val form by food.meals.saveForm.collectAsState()
    form?.let { dev.opencoach.mobile.ui.Page(maxWidth = 580.dp) { SavedMealSaveForm(food, it, inline = false) } }
}

/**
 * D97 2: under a slot's entries the two quiet verbs on ONE row that wraps (the fixed meal's first, "Bewaar maaltijd" after it), so a full day grows nothing
 * where both fit. With the save form open for this slot and [inPlace], the form takes the row's place.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SlotVerbs(food: FoodStore, coach: CoachStore?, g: SlotGroup, inPlace: Boolean) {
    val lang = LocalLang.current
    // Read here so a late answer of the list (the first read, or a 404) draws or removes the verb.
    val meals by food.meals.state.collectAsState()
    val open by food.meals.saveForm.collectAsState()
    val fixedCoach = coach?.takeIf { FixedMealText.makeable(g.entries, g.planned) != null }
    val fixed = fixedCoach != null
    val save = SavedMealText.verbShown(meals, g.entries)
    val form = open?.takeIf { it.slot == g.slot }
    Column(Modifier.fillMaxWidth()) {
        if (form != null && inPlace) SavedMealSaveForm(food, form, inline = true)
        else if (fixed || save) FlowRow(
            Modifier.fillMaxWidth().testTag(SaveTags.VERBS), horizontalArrangement = Arrangement.spacedBy(20.dp),
            maxItemsInEachRow = if (Gc.a11y.accessibilitySize) 1 else Int.MAX_VALUE,
        ) {
            fixedCoach?.let { FixedMealVerb(it, g, food) }
            if (save) GcButton(
                lang.food["food.meals.save"], { food.meals.openSave(g.slot) }, Modifier.testTag(SaveTags.verb(g.slot)), kind = ActionKind.Plain,
                spoken = SavedMealText.saveSpoken(g.slot, lang), flush = true,
            )
        }
        if (coach != null) FixedMealMade(coach, g)
    }
}

/** The result line under a slot's head after the form closed: `food.meals.saved`, or `error.MEAL_STALE` when nothing was left to save. It takes focus when it is new. */
@Composable
internal fun SlotSaveNotice(food: FoodStore, slot: MealSlot) {
    val lang = LocalLang.current
    val notice by food.meals.notice.collectAsState()
    val n = notice?.takeIf { it.slot == slot } ?: return
    val focus = remember { FocusRequester() }
    LaunchedEffect(n.seq) { runCatching { focus.requestFocus() } }
    val text = if (n.error) lang.food[n.key] else "✓ " + FoodText.w(lang, n.key, "name" to (n.name ?: ""))
    Polite(text, Modifier.padding(bottom = 4.dp).testTag(SaveTags.notice(slot)).focusRequester(focus).focusable())
}

/** A line that takes focus when [key] changes. */
@Composable
private fun FocusedLine(text: String, key: Int, tag: String, modifier: Modifier = Modifier) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(key) { if (key > 0) runCatching { focus.requestFocus() } }
    Polite(text, modifier.testTag(tag).focusRequester(focus).focusable())
}

/**
 * The save form (D97 2). It keeps ONE width (at most 36 rem = 576 dp) and does not move when a tick changes or the question appears. [inline] draws the
 * heading and Annuleren | Opslaan; the native sheet has them in its bar (the form is registered there). Focus starts in the name field.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SavedMealSaveForm(food: FoodStore, form: MealSaveForm, inline: Boolean, onClose: () -> Unit = {}) {
    val lang = LocalLang.current
    val native = LocalNativeNav.current
    if (!inline) DisposableEffect(form, native) {
        native?.forms?.register(form)
        onDispose { native?.forms?.unregister(form) }
    }
    val st by form.state.collectAsState()
    val dayState by food.day.state.collectAsState()
    val day = (dayState as? LoadState.Data)?.value
    val view = remember(st, day) { form.view(day) }
    val words by food.env.portions.list.collectAsState()
    val confirmer = dev.opencoach.mobile.ui.screens.settings.rememberConfirmer()
    LaunchedEffect(st.discardAsk) {
        if (st.discardAsk) {
            confirmer.ask(lang.plan["form.discardTitle"], lang.plan["form.discard"]) { form.confirmDiscard() }
            form.keepEditing()
        }
    }
    val focus = st.focus
    val firstCheck = remember { ClickFocus() }
    LaunchedEffect(focus?.seq) { if (focus?.target == SaveFocusTarget.FIRST_CHECK) runCatching { firstCheck.request() } }
    val ticked = remember(view) { view.rows.count { it.ticked } }
    // Inline (the day page's own form) it has air above and below, so the name field does not touch the slot's entries or the page's edge (D97 S5).
    Column(
        Modifier.fillMaxWidth().widthIn(max = 576.dp).testTag(SaveTags.FORM).then(if (inline) Modifier.padding(top = 16.dp, bottom = 8.dp) else Modifier),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (inline) Text(lang.food["food.meals.save"], style = Gc.type.takeaway, color = Gc.colors.ink, modifier = Modifier.testTag(SaveTags.TITLE).semantics { heading() })
        GcTextField(
            lang.food["food.quick.name"], st.name, { form.setName(it.replace('\n', ' ')) }, Modifier.testTag(SaveTags.NAME),
            error = st.nameError?.let { lang.food[it] }, placeholder = lang.food["food.meals.nameHint"], capitalization = KeyboardCapitalization.Sentences,
            lines = if (Gc.a11y.accessibilitySize) 1..4 else 1..1, ime = androidx.compose.ui.text.input.ImeAction.Done,
            enabled = !st.saving, focusOnStart = true, focusKey = if (focus?.target == SaveFocusTarget.NAME) focus.seq else 0,
        )
        if (view.askShown) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FocusedLine(lang.food["food.meals.replaceAsk"], if (focus?.target == SaveFocusTarget.QUESTION) focus.seq else 0, SaveTags.QUESTION)
            GcButton(
                lang.food["food.meals.replace"], { form.replace(onClose) }, Modifier.testTag(SaveTags.REPLACE), kind = ActionKind.Secondary,
                busy = st.saving && st.replacing,
            )
        }
        Text(lang.food["food.fixedItems.title"], style = Gc.type.subhead, color = Gc.colors.ink2, modifier = Modifier.padding(top = 4.dp).testTag(SaveTags.ITEMS).semantics { heading() })
        Column {
            view.rows.forEachIndexed { i, row ->
                if (i > 0) dev.opencoach.mobile.ui.components.Hairline()
                TickRowView(row, words, enabled = !st.saving, modifier = if (i == 0) Modifier.clickFocus(firstCheck) else Modifier) { form.toggle(row.entry.id) }
            }
        }
        // Under the rows these lines start at the form's edge (0), like the "Onderdelen" head; only the field above has an inset of its own (D97 N3).
        if (st.itemsError) Polite(lang.food["food.meals.itemCount"], Modifier.testTag(SaveTags.ITEMS_ERROR))
        SavedMealText.saveTotalLine(view.rows, lang)?.let {
            PartsText(it, SavedMealText.saveTotalParts(view.rows, lang), dev.opencoach.mobile.text.FixedMealItems.totalHead(lang), Gc.type.subheadRegular, Gc.colors.ink, SaveTags.TOTAL, Modifier, live = true)
        }
        SavedMealText.leftOutLine(SavedMealText.slotEntries(day, form.slot), lang)?.let { Foot(it, Modifier.testTag(SaveTags.LEFT_OUT)) }
        if (st.stale) FocusedLine(lang.food["error.MEAL_STALE"], if (focus?.target == SaveFocusTarget.STALE_LINE) focus.seq else 0, SaveTags.STALE)
        st.general?.let { FocusedLine(lang.food[it], if (focus?.target == SaveFocusTarget.GENERAL) focus.seq else 0, SaveTags.GENERAL) }
        dev.opencoach.mobile.ui.screens.settings.ConfirmCard(confirmer)
        if (inline) MealButtons(
            { m -> GcButton(lang.v4.cancel, { if (form.requestCancel()) onClose() }, m.testTag(SaveTags.CANCEL), kind = ActionKind.Secondary, enabled = !st.saving) },
            { m -> Box(m.testTag(SaveTags.SAVE)) { CommitCapsule(lang.settingsWords.serverSave, busy = st.saving && !st.replacing, onClick = { form.save(onClose) }) } },
        )
    }
}

/**
 * One row of the save form: a native checkbox (22) and the whole row is its label, 44 high at least. Unticked: the name in ink2, no strike, no opacity. The
 * amount and the kcal sit at the row's end, under the name at an accessibility size. Spoken "Havermout, 60 g, 225 kcal" with the tick state as its own.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TickRowView(row: TickRow, words: List<dev.opencoach.mobile.api.PortionWords>, enabled: Boolean, modifier: Modifier, onToggle: () -> Unit) {
    val lang = LocalLang.current
    val c = Gc.colors
    val line = remember(row.entry, lang, words) { SavedMealText.tickLine(row.entry, lang, words) }
    val stacked = Gc.a11y.accessibilitySize
    Row(
        modifier.fillMaxWidth().heightIn(min = 44.dp).gcFocusRing(enabled)
            .toggleable(value = row.ticked, enabled = enabled, role = Role.Checkbox, onValueChange = { onToggle() })
            .clearAndSetSemantics {
                contentDescription = line.spoken
                role = Role.Checkbox
                toggleableState = if (row.ticked) ToggleableState.On else ToggleableState.Off
                testTag = SaveTags.row(row.entry.id)
            }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        // The box is one name line high, below the same 8 dp as the name: the tick sits on the name's first line, at any size. The row is the target.
        // The height is the first line AS LAID OUT (the declared line height is not always the one the font gives: the box sat 4 dp low on the device).
        var firstLine by remember { androidx.compose.runtime.mutableIntStateOf(0) }
        val oneLine = with(androidx.compose.ui.platform.LocalDensity.current) { if (firstLine > 0) firstLine.toDp() else Gc.type.subheadRegular.lineHeight.toDp() }
        Box(Modifier.padding(top = 8.dp).height(oneLine), contentAlignment = Alignment.Center) {
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalMinimumInteractiveComponentSize provides androidx.compose.ui.unit.Dp.Unspecified) {
                Checkbox(
                    checked = row.ticked, onCheckedChange = null, enabled = enabled, modifier = Modifier.requiredSize(24.dp).testTag(SaveTags.box(row.entry.id)),
                    colors = CheckboxDefaults.colors(checkedColor = c.ink, uncheckedColor = c.edge, checkmarkColor = c.surface, disabledCheckedColor = c.ink3, disabledUncheckedColor = c.hair),
                )
            }
        }
        Column(Modifier.weight(1f).padding(start = 10.dp, top = 8.dp, end = 8.dp)) {
            dev.opencoach.mobile.ui.components.BreakText(line.name, Modifier.testTag(SaveTags.rowName(row.entry.id)), style = Gc.type.subheadRegular.hyphenated(), color = if (row.ticked) c.ink else c.ink2,
                onTextLayout = { firstLine = (it.getLineBottom(0).coerceAtMost(it.size.height.toFloat()) - it.getLineTop(0).coerceAtLeast(0f)).toInt() })
            if (stacked) FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                line.amount?.let { Text(it, style = Gc.type.subheadRegular, color = c.ink2) }
                Text(line.kcal, style = entryNum(), color = c.ink)
            }
        }
        if (!stacked) {
            Text(line.amount.orEmpty(), style = Gc.type.subheadRegular, color = c.ink2, softWrap = false, textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.padding(top = 8.dp).widthIn(min = 72.dp))
            Text(line.kcal, style = entryNum(), color = c.ink, softWrap = false, textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.padding(top = 8.dp).widthIn(min = 72.dp))
        }
    }
}
