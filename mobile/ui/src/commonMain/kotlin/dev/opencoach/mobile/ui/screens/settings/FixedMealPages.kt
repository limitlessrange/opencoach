package dev.opencoach.mobile.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import dev.opencoach.mobile.i18n.food
import dev.opencoach.mobile.text.FixedMealItems
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.CoachProfile
import dev.opencoach.mobile.i18n.fixedMeal
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.state.CoachStore
import dev.opencoach.mobile.state.FixedMealForm
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.Slot
import dev.opencoach.mobile.text.FixedMealText
import dev.opencoach.mobile.text.FoodText
import dev.opencoach.mobile.text.PlanText
import dev.opencoach.mobile.text.WeighText
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.components.GcDayToggles
import dev.opencoach.mobile.ui.components.GcListItem
import dev.opencoach.mobile.ui.components.GcSegmented
import dev.opencoach.mobile.ui.components.GcTextField
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.components.Panel
import dev.opencoach.mobile.ui.components.SetApartAction
import dev.opencoach.mobile.ui.theme.Gc

/** Test tags of the fixed meals group and its editor. */
object FixedMealTags {
    const val GROUP = "fixedMeal.group"
    const val EMPTY = "fixedMeal.empty"
    const val ROW_PREFIX = "fixedMeal.row."
    const val NAME = "fixedMeal.name"
    const val REMOVE = "fixedMeal.remove"
    /** N8: the Dagen picker (the weigh-day grid; each day's toggle is `dayToggleTag(iso)`). */
    const val DAYS = "fixedMeal.days"
    /** F28.7: the items section, each item's amount field and "weghalen" verb (by the item's key), and the total line. */
    const val ITEMS = "fixedMeal.items"
    const val ITEM_AMOUNT_PREFIX = "fixedMeal.item.amount."
    const val ITEM_REMOVE_PREFIX = "fixedMeal.item.remove."
    const val ITEMS_TOTAL = "fixedMeal.items.total"
    /** ADR 0022 F34.6: under an item, "Laat de coach schatten", the line `food.entry.estimated` after a fill and the refusal's line (by the item's key). */
    const val ITEM_LINK_PREFIX = "fixedMeal.item.estimate."
    /** The line with an item's calories and macros, beside or under its amount field. */
    const val ITEM_PARTS_PREFIX = "fixedMeal.item.parts."
    const val ITEM_ESTIMATED_PREFIX = "fixedMeal.item.estimated."
    const val ITEM_PROBLEM_PREFIX = "fixedMeal.item.problem."
}

/** Settings > Coach > "Vaste maaltijden" (ADR 0022 F15.7c): a row per fixed meal (`fixedMeal.line`), `fixedMeal.empty` when there is none. */
@Composable
internal fun ColumnScope.FixedMealsGroup(profile: CoachProfile, open: (String, String) -> Unit) {
    val lang = LocalLang.current
    val shownMeals = profile.fixedMeals.map { FocusKeys.meal(it.id) }
    Group(lang.fixedMeal["fixedMeal.title"], Modifier.savedFocus(FocusKeys.MEALS, present = shownMeals, own = true)) {
        Panel(Modifier.testTag(FixedMealTags.GROUP), padding = false) {
            if (profile.fixedMeals.isEmpty()) {
                Text(
                    lang.fixedMeal["fixedMeal.empty"], style = Gc.type.footnote, color = Gc.colors.ink2,
                    modifier = Modifier.padding(horizontal = Gc.spacing.panel, vertical = Gc.spacing.s12).testTag(FixedMealTags.EMPTY),
                )
            }
            profile.fixedMeals.forEachIndexed { i, m ->
                if (i > 0) Hairline(Modifier.padding(horizontal = Gc.spacing.panel))
                val line = FixedMealText.line(m, lang)
                GcListItem(
                    line, Modifier.savedFocus(FocusKeys.meal(m.id)).padding(horizontal = Gc.spacing.panel).testTag(FixedMealTags.ROW_PREFIX + m.id),
                    onClick = { m.id?.let { open("fixed-meal", it) } }, spoken = line,
                )
            }
        }
    }
}

/**
 * `settings-fixed-meal:<id>` (ADR 0022 F15.7c): Naam, the slot, the days and "Vaste maaltijd verwijderen". Items are not editable here
 * (the documented limit). Opslaan is the form bar's; it PUTs the whole profile with the meal changed.
 */
@Composable
internal fun FixedMealPage(coach: CoachStore, id: String, onBack: () -> Unit, debug: String? = null) {
    val lang = LocalLang.current
    val state = coach.profile.state.collectAsState().value
    val meal = (state as? LoadState.Data)?.value?.fixedMeals?.firstOrNull { it.id == id }
    // Opened on its own (a deep start, a restored sheet): the profile is read first.
    androidx.compose.runtime.LaunchedEffect(id) { if (coach.profile.state.value !is LoadState.Data) coach.profile.reload() }
    if (meal == null) {
        // Not read, or gone (removed): a failed read says so with "Opnieuw".
        if (state is LoadState.Error) LoadFailedPage(lang.fixedMeal["fixedMeal.edit"], onBack) { coach.profile.reload() }
        return
    }
    val scope = rememberCoroutineScope()
    val form = remember(id) { FixedMealForm(scope, coach, meal, { lang }).apply { focusOnSaved { FocusKeys.meal(id) } } }
    val rows by form.items.collectAsState()
    // The editor closed (Annuleren, Opslaan, back): an estimate still running is dropped (F34.6d).
    androidx.compose.runtime.DisposableEffect(form) { onDispose { form.cancelEstimate() } }
    val confirmer = rememberConfirmer()
    val saving by form.saving.collectAsState()
    val slot by form.slot.collectAsState()
    val days by form.days.collectAsState()
    val slots = FoodText.SLOTS
    FormPage(lang.fixedMeal["fixedMeal.edit"], form, onBack) {
        GcTextField(
            lang.fixedMeal["fixedMeal.name"], form.name, form::setName, Modifier.testTag(FixedMealTags.NAME),
            error = form.errorText(Slot.TOP), capitalization = KeyboardCapitalization.Sentences, enabled = !saving,
        )
        GcSegmented(
            slots.map { PlanText.meal(it, lang) }, slots.indexOf(slot).takeIf { it >= 0 }, { form.setSlot(slots[it]) },
            a11yLabel = lang.plan["profile.mealSlots"], compact = true, enabled = !saving,
        )
        Text(lang.fixedMeal["fixedMeal.days"], style = Gc.type.subhead, color = Gc.colors.ink2, modifier = Modifier.padding(start = 16.dp, top = 4.dp))
        // N8 (D81 §5, D80 R-3): the weigh-day grid, seven equal cells (4 + 3), so a ✓ never moves the next day under the thumb.
        GcDayToggles(
            cells = (1..7).map { WeighText.cell(it, lang) }, spoken = (1..7).map { WeighText.longName(it, lang) },
            selected = days.toSet(), onToggle = { form.toggleDay(it) }, modifier = Modifier.testTag(FixedMealTags.DAYS),
        )
        // F15.9: saving takes the overlapping days from another meal of the slot; say so before it happens.
        val others = state.value.fixedMeals.filter { it.id != id }
        FixedMealText.overlapLines(others, slot, days, lang).forEach { FieldHelp(it) }
        FixedItemsSection(form, rows, saving, autoFill = debug == "fill")
        ConfirmCard(confirmer)
        SetApartAction(lang.fixedMeal["fixedMeal.remove"], null, {
            confirmer.ask(lang.fixedMeal["fixedMeal.remove"], lang.fixedMeal["fixedMeal.remove"]) {
                SavedFocus.wanted.value = FocusKeys.afterRemoval(state.value.fixedMeals, meal, { FocusKeys.meal(it.id) }, FocusKeys.MEALS)
                coach.removeFixedMeal(id)
                onBack()
            }
        }, Modifier.testTag(FixedMealTags.REMOVE))
    }
}

/**
 * ADR 0022 F28.7: under the days, `food.fixedItems.title` and the items in order: the name, its amount as an editable number in its own
 * unit, the line (amount, kcal, macros, alcohol) that follows the typed amount, `food.fixedItems.remove` (hidden while the meal has one item), and
 * under the list `food.fixedItems.total`. A changed amount scales that item from the values it had when the editor opened (F28.7b).
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.FixedItemsSection(form: FixedMealForm, rows: List<FixedMealForm.ItemRow>, saving: Boolean, autoFill: Boolean) {
    val lang = LocalLang.current
    if (rows.isEmpty()) return
    // F34.6: the coach profile and the model may arrive after the editor opened: reading them redraws the links when they do; the editor reads them once if unknown.
    form.describing.watch.forEach { it.collectAsState().value }
    androidx.compose.runtime.LaunchedEffect(form) { if (!form.describing.available()) form.describing.warm() }
    val busy by form.busy.collectAsState()
    val focus by form.focus.collectAsState()
    Text(
        lang.food["food.fixedItems.title"], style = Gc.type.subhead, color = Gc.colors.ink2,
        modifier = Modifier.padding(start = 16.dp, top = 8.dp).testTag(FixedMealTags.ITEMS).semantics { heading() },
    )
    // One shape per item (design review M2, S1): the name as its head, the amount field with its unit as suffix and the preview (from kcal,
    // the amount is not repeated) beside it when it fits and under it when not, "{name} weghalen" last; a hairline between items.
    val ax = Gc.a11y.accessibilitySize
    rows.forEachIndexed { index, r ->
        val unit = r.unit
        val bad = !r.ok
        if (index > 0) Hairline(Modifier.padding(vertical = 4.dp))
        Text(r.opened.name, style = Gc.type.subhead.copy(fontWeight = FontWeight(600)), color = Gc.colors.ink, modifier = Modifier.padding(start = 16.dp, top = 4.dp))
        val unitWord = FoodText.unitWord(unit, lang)
        androidx.compose.foundation.layout.FlowRow(
            Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp),
            maxItemsInEachRow = if (ax) 1 else Int.MAX_VALUE,
        ) {
            // The label is not drawn (the name above is the head); the screen reader says "{name}, Hoeveelheid" and the value with its unit.
            GcTextField(
                lang.food["food.amount.title"], r.text, { form.setAmount(r.key, it) },
                Modifier.then(if (ax) Modifier.fillMaxWidth() else Modifier.width(150.dp)).testTag(FixedMealTags.ITEM_AMOUNT_PREFIX + r.key),
                error = if (bad) lang.food[FoodText.fieldErrorKey(dev.opencoach.mobile.text.FoodField.AMOUNT, unit)] else null,
                suffix = unitWord,
                keyboard = androidx.compose.ui.text.input.KeyboardType.Decimal, enabled = !saving,
                showLabel = false, a11yLabel = "${r.opened.name}, ${lang.food["food.amount.title"]}",
                valueDescription = r.amount.takeIf { r.ok }?.let { FoodText.plain(FoodText.amountText(it, unit, lang)) } ?: unitWord,
                // F34.6e: a silent removal of the link moves focus here, so it never drops to the page.
                focusKey = focus?.takeIf { it.key == r.key && it.target == FixedMealForm.ItemFocus.Target.AMOUNT }?.seq ?: 0,
            )
            // F34.6a: the marker joins the item's line (never a line of its own); it shows whatever the coach's state.
            val parts = FixedMealItems.lineParts(FixedMealItems.previewParts(r.shown, lang), FixedMealItems.marker(r.opened, lang))
            // Its own 16 at the left, not a gap of the row: beside the field that is the gap, on a line under it the inset of the other lines (#190).
            if (parts.isNotEmpty()) PartsLines(parts, Modifier.align(Alignment.CenterVertically).padding(start = 16.dp, end = 4.dp).testTag(FixedMealTags.ITEM_PARTS_PREFIX + r.key))
        }
        ItemEstimate(form, r, busy, focus, autoFill)
        // ADR 0042 row 22: the same NOVA control per item; a pick sets `{group, USER}`, Onbekend none; an amount edit keeps it.
        dev.opencoach.mobile.ui.screens.food.NovaControl("fixed.${r.key}", r.nova, r.opened.nova, enabled = !saving, onPick = { form.setNova(r.key, it) }, disclosure = true)
        // ADR 0041 V15: the item's vitamins and minerals at the typed amount, collapsed and read-only (kept on save, scaled with the amount).
        dev.opencoach.mobile.ui.screens.food.MicrosItemBlock(FixedMealItems.microsAt(r.opened, r.amount.takeIf { r.ok }), "fixed.${r.key}", Modifier.padding(start = 16.dp))
        if (rows.size > 1) {
            val label = FixedMealItems.removeLabel(r.opened.name, lang)
            Box(Modifier.padding(start = 16.dp).heightIn(min = 44.dp).testTag(FixedMealTags.ITEM_REMOVE_PREFIX + r.key).gcClickable(role = Role.Button, enabled = !saving, onClick = { form.removeItem(r.key) }), contentAlignment = Alignment.CenterStart) {
                Text(label, style = Gc.type.subhead.copy(fontWeight = FontWeight(600)), color = Gc.colors.ink)
            }
        }
    }
    // N20: the explain disclosure once per page, after the item list (the rows above open the group, this says what the groups are).
    dev.opencoach.mobile.ui.screens.food.NovaExplain(
        dev.opencoach.mobile.text.Nova.explain(lang), dev.opencoach.mobile.ui.screens.food.novaEditToggleTag("fixed"),
        dev.opencoach.mobile.ui.screens.food.novaEditExplainTag("fixed"), Modifier.padding(horizontal = 16.dp),
    )
    val totalParts = FixedMealItems.totalParts(rows.map { it.shown }, lang)
    if (totalParts.isNotEmpty()) {
        Hairline(Modifier.padding(top = 4.dp))
        val total = Modifier.padding(start = 16.dp, top = 4.dp).testTag(FixedMealTags.ITEMS_TOTAL)
        val bold = Gc.type.subhead.copy(fontWeight = FontWeight(600))
        if (ax) androidx.compose.foundation.layout.Column(total) {
            Text(FixedMealItems.totalHead(lang), style = bold, color = Gc.colors.ink)
            totalParts.forEach { Text(FixedMealItems.stacked(it), style = bold, color = Gc.colors.ink) }
        } else Text(FixedMealItems.totalLine(rows.map { it.shown }, lang).orEmpty(), style = bold, color = Gc.colors.ink, modifier = total)
    }
}

/**
 * ADR 0022 F34.6b-f, under an item's line and amount error: the quiet link "Laat de coach schatten" (spoken `{name}, {link}`, busy `{name}, {estimate.working}`;
 * it keeps its node and focus while busy, the form ignores taps), then `food.entry.estimated` after a fill and the refusal's line. Focus (F33.1 adapted) moves
 * to the estimated line after a fill and to the error line after an error that removes the link.
 */
@Composable
private fun ItemEstimate(form: FixedMealForm, r: FixedMealForm.ItemRow, busy: Int?, focus: FixedMealForm.ItemFocus?, autoFill: Boolean) {
    val lang = LocalLang.current
    // Collected here, where the availability is read: a parent that only collects them would not redraw this item.
    form.describing.watch.forEach { it.collectAsState().value }
    val shown = form.linkShown(r)
    val working = busy == r.key
    // Snapshots (`!fill`): the first item that has the link is tapped (the harness has no touch).
    androidx.compose.runtime.LaunchedEffect(shown, autoFill) { if (autoFill && shown && form.items.value.firstOrNull { form.linkShown(it) }?.key == r.key) form.estimate(r.key) }
    val estimatedFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    val problemFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(focus) {
        if (focus?.key == r.key) when (focus.target) {
            FixedMealForm.ItemFocus.Target.ESTIMATED -> estimatedFocus.requestFocus()
            FixedMealForm.ItemFocus.Target.PROBLEM -> problemFocus.requestFocus()
            FixedMealForm.ItemFocus.Target.AMOUNT -> Unit // the amount field's own `focusKey`
        }
    }
    if (shown) {
        val spoken = FixedMealItems.linkLabel(r.opened.name, working, lang)
        // One node with the spoken `{name}, {link}` (the visible words are not read a second time); the tap is its click action.
        dev.opencoach.mobile.ui.screens.food.Verb(
            lang.food[if (working) "estimate.working" else "food.search.estimate"],
            Modifier.padding(start = 16.dp, top = 4.dp).clearAndSetSemantics {
                testTag = FixedMealTags.ITEM_LINK_PREFIX + r.key
                contentDescription = spoken
                role = androidx.compose.ui.semantics.Role.Button
                if (working) liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite
                onClick { form.estimate(r.key); true }
            },
        ) { form.estimate(r.key) }
    }
    if (r.filled) Text(
        lang.food["food.entry.estimated"], style = Gc.type.footnote, color = Gc.colors.ink2,
        modifier = Modifier.padding(start = 16.dp, top = 4.dp).testTag(FixedMealTags.ITEM_ESTIMATED_PREFIX + r.key)
            .focusRequester(estimatedFocus).focusable(),
    )
    r.problem?.let { FixedMealItems.problemWords(it, lang) }?.let { words ->
        dev.opencoach.mobile.ui.screens.food.Polite(
            words, Modifier.padding(start = 16.dp, top = 4.dp).testTag(FixedMealTags.ITEM_PROBLEM_PREFIX + r.key).focusRequester(problemFocus).focusable(),
            Gc.type.footnote, Gc.colors.ink2,
        )
    }
}

/** The preview of an item: one line of parts where it fits (the separators bound to the part before them), one part per line at an accessibility size. */
@Composable
private fun PartsLines(parts: List<String>, modifier: Modifier = Modifier) {
    if (Gc.a11y.accessibilitySize) androidx.compose.foundation.layout.Column(modifier, verticalArrangement = dev.opencoach.mobile.ui.screens.food.PartGap) {
        parts.forEach { Text(FixedMealItems.stacked(it), style = dev.opencoach.mobile.ui.screens.food.partStyle(Gc.type.footnote), color = Gc.colors.ink2) }
    } else Text(FixedMealItems.joined(parts), style = Gc.type.footnote, color = Gc.colors.ink2, modifier = modifier)
}
