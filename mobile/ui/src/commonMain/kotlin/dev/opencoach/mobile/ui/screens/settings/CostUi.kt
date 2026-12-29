package dev.opencoach.mobile.ui.screens.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.CoachConnection
import dev.opencoach.mobile.i18n.cost
import dev.opencoach.mobile.state.ModelForm
import dev.opencoach.mobile.state.Slot
import dev.opencoach.mobile.text.CostText
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.components.GcListNote
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.components.LocalListInset
import dev.opencoach.mobile.ui.components.ResultLine
import dev.opencoach.mobile.ui.theme.Gc

/** Test tags of the coach cost lines (ADR 0043 section 7). */
object CostTags {
    /** The summary row (label, amount), merged; its notes are [NOTE] plus their index. */
    const val ROW = "model-cost-row"
    const val NOTE = "model-cost-note-"
    /** The form's live region; its lines are [ESTIMATE_TITLE], [ESTIMATE_AMOUNT] and [ESTIMATE_NOTE] plus an index. */
    const val ESTIMATE = "model-cost-estimate"
    const val ESTIMATE_TITLE = "model-cost-estimate-title"
    const val ESTIMATE_AMOUNT = "model-cost-estimate-amount"
    const val ESTIMATE_NOTE = "model-cost-estimate-note-"
    const val PRICE_TITLE = "model-price-title"
    const val PRICE_IN = "model-price-in"
    const val PRICE_OUT = "model-price-out"
    const val PRICE_HINT = "model-price-hint"
    const val PRICE_ERROR = "model-price-error"
}

/**
 * The Kosten row of Taalmodel (ADR 0043 section 7), after Reservemodel; linked and ENV alike (read-only). The amount is spoken as
 * `model.cost.spoken`; the notes sit under the row at its text edge. Nothing for an unlinked connection or a state this app does not know.
 */
@Composable
internal fun ColumnScope.CostSummaryRow(conn: CoachConnection) {
    val lang = LocalLang.current
    val view = conn.cost?.let { CostText.view(it, lang, hint = conn.managedBy == "UI") } ?: return
    Hairline(Modifier.padding(horizontal = Gc.spacing.panel))
    LabelValue(lang.cost["model.cost.title"], view.amount, spoken = view.spoken, tag = CostTags.ROW)
    // Under a row inside a panel (not a GcListSection): the rows' own text edge, not a fixed 16 dp.
    CompositionLocalProvider(LocalListInset provides Gc.spacing.panel) {
        view.notes.forEachIndexed { i, note -> GcListNote(note, testTag = CostTags.NOTE + i) }
    }
}

/**
 * The price group of the form (ADR 0043 section 7): a title styled as Soort's, the two decimal fields (the built-in price of the model
 * being picked as their placeholder), the hint, and the price error. [onDone] runs from the keyboard's Done on the last field.
 */
@Composable
internal fun PriceGroup(form: ModelForm, opening: CoachConnection?, saving: Boolean, words: ErrorWords, onDone: () -> Unit) {
    val lang = LocalLang.current
    val inPrice by form.inPrice.collectAsState()
    val outPrice by form.outPrice.collectAsState()
    val live by form.liveCost.collectAsState()
    val model by form.model.collectAsState()
    val table = CostText.placeholderCost(live, opening, model)
    val error = form.errorText(Slot.PRICE, words)
    Column(Modifier.padding(top = Gc.spacing.s8)) {
        Text(
            lang.cost["model.price.title"], style = Gc.type.subhead, color = Gc.colors.ink,
            modifier = Modifier.padding(bottom = Gc.spacing.s8).testTag(CostTags.PRICE_TITLE).semantics { heading() },
        )
        Tagged(CostTags.PRICE_IN) {
            FormTextField(
                lang.cost["model.price.input"], form.inPrice, form::setInPrice, enabled = !saving, keyboard = KeyboardType.Decimal,
                placeholder = table?.inputUsdPerMillion?.let { CostText.priceText(it, lang) },
                prefix = "$", a11yLabel = lang.cost["model.price.input.spoken"],
            )
        }
        // The form's own 12 dp gap between two fields (Page's spacedBy does not reach into this Column).
        Tagged(CostTags.PRICE_OUT, Modifier.padding(top = Gc.spacing.s12)) {
            FormTextField(
                lang.cost["model.price.output"], form.outPrice, form::setOutPrice, enabled = !saving, keyboard = KeyboardType.Decimal,
                placeholder = table?.outputUsdPerMillion?.let { CostText.priceText(it, lang) },
                ime = ImeAction.Done, onDone = onDone, prefix = "$", a11yLabel = lang.cost["model.price.output.spoken"],
            )
        }
        Column(Modifier.padding(top = 4.dp).testTag(CostTags.PRICE_HINT)) { FieldHelp(lang.cost["model.price.hint"]) }
        if (error != null) ResultLine(error, Modifier.padding(start = 16.dp, end = 16.dp).testTag(CostTags.PRICE_ERROR), rule = false)
    }
}

@Composable
private fun Tagged(tag: String, outer: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(outer.testTag(tag)) { content() }
}

/**
 * The live estimate of the model being picked (ADR 0043 section 7, C18): a polite live region that is always there, so an answer is
 * announced without moving focus. Its lines are `model.cost.title` and the summary's lines without the unknown hint, at the hint inset
 * (FieldHelp's 16 dp), under the price group. Empty while there is no answer for what is typed.
 */
@Composable
internal fun CostEstimate(form: ModelForm) {
    val lang = LocalLang.current
    val live by form.liveCost.collectAsState()
    val view = live?.let { CostText.view(it, lang, hint = false) }
    Column {
        // Only the title and the amount are the live region (merged: "Kosten, Ongeveer ..."); the notes after it are plain text.
        Column(Modifier.testTag(CostTags.ESTIMATE).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
            if (view != null) {
                Text(
                    lang.cost["model.cost.title"], style = Gc.type.subhead, color = Gc.colors.ink2,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = Gc.spacing.s8).testTag(CostTags.ESTIMATE_TITLE),
                )
                // The wrapper carries the spoken amount and clears the Text under it (a screen reader never reads the approximately sign).
                val spoken = view.spoken
                Column(Modifier.then(if (spoken != null) Modifier.clearAndSetSemantics { contentDescription = spoken } else Modifier)) {
                    Text(view.amount, style = Gc.type.body, color = Gc.colors.ink, modifier = Modifier.padding(horizontal = 16.dp).testTag(CostTags.ESTIMATE_AMOUNT))
                }
            }
        }
        view?.notes?.forEachIndexed { i, note -> Column(Modifier.padding(top = 4.dp).testTag(CostTags.ESTIMATE_NOTE + i)) { FieldHelp(note) } }
    }
}
