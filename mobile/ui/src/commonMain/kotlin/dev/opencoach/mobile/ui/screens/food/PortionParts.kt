package dev.opencoach.mobile.ui.screens.food

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import dev.opencoach.mobile.ui.components.DisclosureArrowAtFirstLine
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.layout.onPlaced
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.stateDescription
import dev.opencoach.mobile.api.PortionWord
import dev.opencoach.mobile.ui.i18n.redesign
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.FoodPortion
import dev.opencoach.mobile.api.FoodUnit
import dev.opencoach.mobile.api.PortionWords
import dev.opencoach.mobile.i18n.food
import dev.opencoach.mobile.i18n.portion
import dev.opencoach.mobile.state.EstimateDraft
import dev.opencoach.mobile.text.FoodField
import dev.opencoach.mobile.text.FoodText
import dev.opencoach.mobile.text.Portions
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.textFocus
import dev.opencoach.mobile.ui.components.Segmented
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.components.stepper
import dev.opencoach.mobile.ui.platform.withGcIme
import dev.opencoach.mobile.ui.theme.Gc
import kotlinx.coroutines.flow.StateFlow

// Natural portions on the food screens (ADR 0030): a count with - / + (44 pt round edge outline, D71), the portion picker and the size of
// one portion in "Aanpassen". The maths is `text/Portions.kt`; the web twin is components/food/CountStepper.tsx and PortionFields.tsx.

/**
 * `[ − ] [4] [ + ] plakjes`: the count is editable text, the buttons step by 0.5 up to 1 and by 1 above it. [word] is the portion word that
 * follows the number; [label] names the count for assistive tech ("plakjes kalkoenfilet"). The word wraps under the stepper at an
 * accessibility size (one item a row), so it never breaks inside itself.
 */
@Composable
internal fun CountStepper(label: String, count: StateFlow<String>, word: String, enabled: Boolean, onText: (String) -> Unit, onStep: (Int) -> Unit, modifier: Modifier = Modifier) {
    val text by count.collectAsState()
    CountStepper(label, text, word, enabled, onText, onStep, modifier)
}

/**
 * The stepper on a text the caller holds. [invalid] (null = the shared count rule) draws the field in its error state; [error] is the line under the
 * stepper, INSIDE its one accessible node and part of its spoken value (an error on a stepper is spoken with that stepper); [focusKey] above 0 moves
 * focus into the field whenever it changes (a Toevoegen that found the text bad).
 */
@Composable
internal fun CountStepper(
    label: String, text: String, word: String, enabled: Boolean, onText: (String) -> Unit, onStep: (Int) -> Unit, modifier: Modifier = Modifier,
    invalid: Boolean? = null, error: String? = null, focusKey: Int = 0,
) {
    val c = Gc.colors
    val words = LocalLang.current.redesign
    val bad = invalid ?: !Portions.countOk(Portions.countOf(text))
    val decrease = words.w("stepper.decrease", "label" to label)
    val increase = words.w("stepper.increase", "label" to label)
    val field = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(focusKey) { if (focusKey > 0) runCatching { field.requestFocus() } }
    // The field is as wide as its text needs: measured, plus the box's 12 dp padding each side and 8 dp of slack. `IntrinsicSize.Min` left no slack, and
    // with the real font at an accessibility size "1,5" was wider than the field and scrolled out of sight (an empty box between - and +).
    val numStyle = Gc.type.num.copy(color = c.ink, textAlign = TextAlign.Center)
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val textWidth = with(density) { measurer.measure(text.ifEmpty { "0" }, numStyle, maxLines = 1, softWrap = false).size.width.toDp() }
    val fieldWidth = maxOf(72.dp, textWidth + 32.dp)
    // PO2: one accessible control. Its value is spoken as "4 plakjes"; increase and decrease are its actions, the buttons and the field are not stops of their own.
    Column(
        // #89: adjustable (swipe up or down = one step); the field and buttons merge into the node, and typing stays possible (double tap).
        modifier.stepper(
            label, "$text $word" + (error?.let { ". $it" } ?: ""), (Portions.countOf(text) ?: 1.0).toFloat(),
            Portions.MIN_COUNT.toFloat()..Portions.MAX_COUNT.toFloat(), Portions.MIN_COUNT.toFloat(), onStep, enabled,
            // #89 review: ONE stop, no − / + / field node of its own; the double tap puts the cursor in the field (typing, finger taps on the buttons and focusKey stay).
            onActivate = { runCatching { field.requestFocus() } },
            activateLabel = LocalLang.current.portion["portion.typeCount"],
        ),
    ) {
        AmountRow {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                StepButton(dev.opencoach.mobile.ui.icons.GcIcons.Minus, decrease, enabled) { onStep(-1) }
                BasicTextField(
                    value = text,
                    onValueChange = onText,
                    enabled = enabled,
                    singleLine = true,
                    textStyle = numStyle,
                    cursorBrush = SolidColor(c.ink),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done).withGcIme(),
                    modifier = Modifier.width(fieldWidth).focusRequester(field).textFocus(),
                    decorationBox = { inner ->
                        Box(
                            Modifier.width(fieldWidth).heightIn(min = 44.dp).clip(Gc.shapes.control).background(c.surface2)
                                .border(if (bad) 2.dp else 1.dp, if (bad) c.ink else c.edge, Gc.shapes.control).padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) { inner() }
                    },
                )
                StepButton(dev.opencoach.mobile.ui.icons.GcIcons.Plus, increase, enabled) { onStep(1) }
            }
            // Centred on the row's line (FlowRow): without it the word sat about 4 dp high beside the 44 dp field (D97 S3).
            Text(word, style = Gc.type.subheadRegular, color = c.ink, modifier = Modifier.align(Alignment.CenterVertically).padding(vertical = 10.dp))
        }
        if (error != null) Text(error, style = Gc.type.footnote, color = c.ink, modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
    }
}

/**
 * The portion kind as a field that opens a list of the fixed words (singular) and ends with g or ml for the size, then the size of ONE
 * portion and "{grams} g per {portion}". [errors] shows the amount line under the size.
 */
@Composable
internal fun PortionFields(d: EstimateDraft, list: List<PortionWords>, errors: Map<FoodField, String>, enabled: Boolean) {
    val lang = LocalLang.current
    val counted = d.counted ?: return
    val name by counted.name.collectAsState()
    val unit by counted.unit.collectAsState()
    val sizeText by counted.size.collectAsState()
    // A name the list does not know (an older app) stays selectable.
    val options = if (list.any { it.name == name }) list else list + PortionWords(name, PortionWord(name, name), PortionWord(name, name))
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PortionPicker(lang.portion["portion.kindLabel"], options, name, enabled, onPick = d::setPortionName)
        AmountRow {
            FoodInput(lang.portion["portion.sizeLabel"], counted.size, { d.setSize(it) }, null, errors, KeyboardType.Decimal, enabled = enabled, modifier = Modifier.widthIn(min = 140.dp).weight(1f))
            Box((if (Gc.a11y.accessibilitySize) Modifier.fillMaxWidth() else Modifier.width(120.dp)).padding(top = if (Gc.a11y.accessibilitySize) 0.dp else 24.dp)) {
                val units = listOf(FoodUnit.G, FoodUnit.ML)
                Segmented(units.map { FoodText.unitWord(it, lang) }, units.indexOf(unit).coerceAtLeast(0), { d.setPortionUnit(units[it]); d.errors.value -= FoodField.AMOUNT }, minHeight = 44.dp, wrapAt = 1, a11yLabel = lang.portion["portion.sizeLabel"])
            }
        }
        val sizeBad by d.sizeBad.collectAsState()
        // PO2: a size out of range (checked here, or the server's 400 on amount while the size was edited) says its own sentence.
        if (sizeBad) Polite(Portions.sizeRangeText(name, unit, lang), Modifier.padding(horizontal = 16.dp), Gc.type.footnote)
        val size = Portions.countOf(sizeText)
        if (size != null && !sizeBad) {
            val portion = if (unit == FoodUnit.ML) FoodPortion(name, ml = size) else FoodPortion(name, grams = size)
            Portions.perText(options, portion, lang)?.let { Foot(it, Modifier.padding(horizontal = 16.dp), soft = true) }
        }
    }
}

/** A field that shows the chosen word and expands in place into the list; one tap picks and closes. */
@Composable
internal fun PortionPicker(label: String, options: List<PortionWords>, selected: String, enabled: Boolean, onPick: (String) -> Unit) {
    val lang = LocalLang.current
    val c = Gc.colors
    var open by remember { mutableStateOf(false) }
    val chosen = Portions.singular(options, selected, lang)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = Gc.type.subhead, color = c.ink2, modifier = Modifier.padding(start = 16.dp).clearAndSetSemantics { })
        dev.opencoach.mobile.ui.components.DisclosureRow(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(Gc.shapes.control).background(c.surface2).border(1.dp, c.edge, Gc.shapes.control)
                .gcClickable(role = Role.Button, enabled = enabled, shape = Gc.shapes.control) { open = !open }.padding(horizontal = 14.dp)
                .clearAndSetSemantics { contentDescription = "$label: $chosen"; role = Role.Button; stateDescription = lang.redesign[if (open) "disclosure.expanded" else "disclosure.collapsed"] },
        ) {
            Text(chosen, style = Gc.type.body, color = c.ink, modifier = Modifier.weight(1f))
            DisclosureArrowAtFirstLine(open, Gc.type.body)
        }
        // The list clips itself: it is the panel of its rows, so a row's ring stays inside it (#217).
        val place = remember { dev.opencoach.mobile.ui.components.GcPanelBounds() }
        if (open) androidx.compose.runtime.CompositionLocalProvider(dev.opencoach.mobile.ui.components.LocalGcPanel provides place) { Column(Modifier.fillMaxWidth().onPlaced { place.coords = it }.clip(Gc.shapes.control).background(c.surface2).border(1.dp, c.hair, Gc.shapes.control)) {
            options.forEach { p ->
                val on = p.name == selected
                val word = Portions.singular(options, p.name, lang)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 44.dp).gcClickable(role = Role.RadioButton) { onPick(p.name); open = false }.padding(horizontal = 14.dp)
                        .semantics { this.selected = on; role = Role.RadioButton; contentDescription = word },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(word, style = if (on) Gc.type.subhead.copy(fontWeight = FontWeight(600)) else Gc.type.subheadRegular.copy(fontWeight = FontWeight.Normal), color = c.ink, modifier = Modifier.weight(1f).clearAndSetSemantics { })
                    dev.opencoach.mobile.ui.components.RowTick(on)
                }
            }
        } }
    }
}
