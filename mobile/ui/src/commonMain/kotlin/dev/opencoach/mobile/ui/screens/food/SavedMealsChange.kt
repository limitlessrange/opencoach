package dev.opencoach.mobile.ui.screens.food

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import dev.opencoach.mobile.text.known
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.i18n.food
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.i18n.settingsWords
import dev.opencoach.mobile.i18n.v4
import dev.opencoach.mobile.state.ChangeFocusTarget
import dev.opencoach.mobile.state.FoodAddStore
import dev.opencoach.mobile.state.MealPage
import dev.opencoach.mobile.text.FoodText
import dev.opencoach.mobile.text.ItemKind
import dev.opencoach.mobile.text.Portions
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.LocalNativeNav
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.ClickFocus
import dev.opencoach.mobile.ui.components.clickFocus
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.GcTextField
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.components.Spinner
import dev.opencoach.mobile.ui.screens.settings.ConfirmCard
import dev.opencoach.mobile.ui.screens.settings.rememberConfirmer
import dev.opencoach.mobile.ui.theme.Gc

// The change page of a saved meal (D97 5): the name, the items with their sizes, "weghalen", the live total, the hint, Annuleren | Opslaan and, last, Verwijderen.
// Modelled on the fixed-meal editor (FixedMealPages.kt). A QUICK item has its line only. Nothing is stored before Opslaan.

object MealChangeTags {
    const val PAGE = "food.meals.change"
    const val HEADING = "food.meals.change.heading"
    const val NAME = "food.meals.change.name"
    const val ITEMS = "food.meals.change.items"
    const val TOTAL = "food.meals.change.total"
    const val HINT = "food.meals.change.hint"
    const val STALE = "food.meals.change.stale"
    const val GENERAL = "food.meals.change.general"
    const val SAVE = "food.meals.change.save"
    const val CANCEL = "food.meals.change.cancel"
    const val DELETE = "food.meals.change.delete"
    fun size(id: Long) = "food.meals.change.size.$id"
    fun line(id: Long) = "food.meals.change.line.$id"
    fun error(id: Long) = "food.meals.change.error.$id"
    fun remove(id: Long) = "food.meals.change.remove.$id"
}

/** One line under a field that takes focus when [key] changes (an error or a stale note that moves focus to itself). */
@Composable
private fun FocusLine(text: String, key: Int, tag: String, modifier: Modifier = Modifier) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(key) { if (key > 0) runCatching { focus.requestFocus() } }
    Polite(text, modifier.testTag(tag).focusRequester(focus).focusable())
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SavedMealChangePage(add: FoodAddStore, page: MealPage.Change, inline: Boolean) {
    val lang = LocalLang.current
    val form = page.form
    val native = LocalNativeNav.current
    if (!inline) DisposableEffect(form, native) {
        native?.forms?.register(form)
        onDispose { native?.forms?.unregister(form) }
    }
    val st by form.state.collectAsState()
    val meals by add.meals.store.state.collectAsState()
    val words by add.portions.list.collectAsState()
    val view = remember(st, meals) { form.view() }
    val confirmer = rememberConfirmer()
    val ax = Gc.a11y.accessibilitySize
    // The unsaved-changes question: the app asks `form.discardTitle`; the state flag only carries the request, so it is reset at once.
    LaunchedEffect(st.discardAsk) {
        if (st.discardAsk) {
            confirmer.ask(lang.plan["form.discardTitle"], lang.plan["form.discard"]) { add.meals.discardChange() }
            form.keepEditing()
        }
    }
    val focus = st.focus
    val verbFocus = remember { ClickFocus() }
    val itemsFocus = remember { FocusRequester() }
    // Docked: the heading takes focus when the page opens (a native page has the bar; review S6).
    val headingFocus = remember { FocusRequester() }
    LaunchedEffect(form) { if (inline) runCatching { headingFocus.requestFocus() } }
    LaunchedEffect(focus?.seq) {
        when (focus?.target) {
            ChangeFocusTarget.DELETE_VERB -> runCatching { verbFocus.request() }
            ChangeFocusTarget.ITEMS_HEADING -> runCatching { itemsFocus.requestFocus() }
            else -> Unit
        }
    }
    Column(Modifier.fillMaxWidth().testTag(MealChangeTags.PAGE), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (inline) {
            val back = meals.known?.firstOrNull { it.id == form.mealId }?.name ?: lang.food["food.meals.title"]
            Verb("‹ $back", Modifier.testTag(MealTags.BACK), spoken = back) { add.meals.back() }
            Text(lang.food["food.meals.edit"], style = Gc.type.takeaway, color = Gc.colors.ink, modifier = Modifier.testTag(MealChangeTags.HEADING).focusRequester(headingFocus).focusable().semantics { heading() })
        }
        GcTextField(
            lang.food["food.quick.name"], st.name, { form.setName(it.replace('\n', ' ')) }, Modifier.testTag(MealChangeTags.NAME),
            error = st.nameError?.let { lang.food[it] }, capitalization = KeyboardCapitalization.Sentences, enabled = !st.busy,
            // At an accessibility size the name wraps over up to four lines instead of scrolling out of sight; the return key is Klaar.
            lines = if (ax) 1..4 else 1..1, ime = androidx.compose.ui.text.input.ImeAction.Done,
            focusKey = if (focus?.target == ChangeFocusTarget.NAME) focus.seq else 0,
        )
        Text(
            lang.food["food.fixedItems.title"], style = Gc.type.subhead, color = Gc.colors.ink2,
            modifier = Modifier.padding(start = 16.dp, top = 4.dp).testTag(MealChangeTags.ITEMS).focusRequester(itemsFocus).focusable().semantics { heading() },
        )
        view.rows.forEachIndexed { index, r ->
            if (index > 0) Hairline(Modifier.padding(vertical = 4.dp))
            val rowFocus = if (focus?.target == ChangeFocusTarget.ROW && focus.itemId == r.id) focus.seq else 0
            // The name is a label (400, ink), not a verb: "Havermout" above and "Havermout weghalen" below must not look alike (D97 5).
            dev.opencoach.mobile.ui.components.BreakText(
                r.name, style = Gc.type.subheadRegular.hyphenated(), color = Gc.colors.ink, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp),
            )
            // Every line under an item stands at the same 16 dp, below the field (never beside it): one left edge down the page.
            val line: @Composable () -> Unit = {
                PartsText(r.line, r.parts, null, Gc.type.footnote, Gc.colors.ink2, MealChangeTags.line(r.id), Modifier.padding(horizontal = 16.dp))
            }
            val error = r.error?.let { lang.food[it] }
            when (r.kind) {
                ItemKind.QUICK -> line()
                ItemKind.COUNT -> Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val portion = r.portion
                    val word = if (portion != null) Portions.word(words, portion.name, Portions.countOf(r.text) ?: 2.0, lang) else ""
                    CountStepper(
                        "$word ${r.name}", r.text, word, enabled = !st.busy, onText = { form.setSize(r.id, it) }, onStep = { form.step(r.id, it) },
                        modifier = Modifier.testTag(MealChangeTags.size(r.id)), invalid = r.error != null, error = error, focusKey = rowFocus,
                    )
                    line()
                }
                ItemKind.AMOUNT -> Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val unitWord = FoodText.unitWord(r.unit, lang)
                    // The label is not drawn (the name above is the head); a screen reader says "{name}, Hoeveelheid" as in the fixed-meal editor.
                    GcTextField(
                        lang.food["food.amount.title"], r.text, { form.setSize(r.id, it) },
                        Modifier.then(if (ax) Modifier.fillMaxWidth() else Modifier.width(150.dp)).testTag(MealChangeTags.size(r.id)),
                        error = error, suffix = unitWord, keyboard = KeyboardType.Decimal, enabled = !st.busy,
                        showLabel = false, a11yLabel = "${r.name}, ${lang.food["food.amount.title"]}", focusKey = rowFocus,
                    )
                    line()
                }
            }
            if (r.canRemove) {
                val removeFocus = remember(r.id) { ClickFocus() }
                // A QUICK item has no field: its verb is its first control and takes the focus after a neighbour was removed.
                LaunchedEffect(rowFocus) { if (rowFocus > 0 && r.kind == ItemKind.QUICK) runCatching { removeFocus.request() } }
                Verb(
                    FoodText.w(lang, "food.fixedItems.remove", "name" to r.name),
                    Modifier.padding(start = 16.dp).testTag(MealChangeTags.remove(r.id)).clickFocus(removeFocus), enabled = !st.busy, color = Gc.colors.ink,
                ) { form.remove(r.id) }
            }
        }
        Hairline(Modifier.padding(top = 4.dp))
        PartsText(
            view.totalLine, view.totalParts, dev.opencoach.mobile.text.FixedMealItems.totalHead(lang), Gc.type.subhead.copy(fontWeight = FontWeight(600)), Gc.colors.ink,
            MealChangeTags.TOTAL, Modifier.padding(start = 16.dp, top = 4.dp), live = true,
        )
        Foot(lang.food["food.meals.addHint"], Modifier.padding(horizontal = 16.dp).testTag(MealChangeTags.HINT), soft = true)
        // Above the buttons: the stale note (focus on it) and the general error line (focus on it).
        if (st.stale) FocusLine(lang.food["food.meals.stale"], if (focus?.target == ChangeFocusTarget.STALE_LINE) focus.seq else 0, MealChangeTags.STALE)
        st.general?.let { FocusLine(lang.food[it], if (focus?.target == ChangeFocusTarget.GENERAL) focus.seq else 0, MealChangeTags.GENERAL) }
        ConfirmCard(confirmer)
        if (inline) MealButtons(
            { m -> GcButton(lang.v4.cancel, { add.meals.back() }, m.testTag(MealChangeTags.CANCEL), kind = ActionKind.Secondary, enabled = !st.busy) },
            { m -> Box(m.testTag(MealChangeTags.SAVE)) { CommitCapsule(lang.settingsWords.serverSave, busy = st.busy && !st.confirming, onClick = { form.save {} }) } },
        )
        // Verwijderen is last, after a hairline (D12); the confirm is the native sheet (the Compose chrome draws a card).
        Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
            Hairline()
            // The verb stays while the delete runs (focus is kept) and the spinner stands beside it. The question is asked first and the form
            // learns of the delete only in the answer: a cancelled question leaves nothing in "confirming" (the native confirm has no cancel callback).
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Verb(lang.food["food.edit.delete"], Modifier.testTag(MealChangeTags.DELETE).clickFocus(verbFocus), enabled = !st.busy, color = Gc.colors.ink) {
                    val name = meals.known?.firstOrNull { it.id == form.mealId }?.name ?: st.openedName
                    confirmer.ask(FoodText.w(lang, "food.edit.deleteConfirm", "name" to name), lang.food["food.edit.delete"], lang.food["food.own.deleteNote"]) {
                        form.requestDelete()
                        form.confirmDelete()
                    }
                }
                if (st.busy && st.confirming) Spinner()
            }
        }
    }
}
