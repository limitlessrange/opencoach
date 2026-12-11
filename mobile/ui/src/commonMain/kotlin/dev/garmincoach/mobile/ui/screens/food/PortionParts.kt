package dev.garmincoach.mobile.ui.screens.food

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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.stateDescription
import dev.garmincoach.mobile.api.PortionWord
import dev.garmincoach.mobile.ui.i18n.redesign
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.api.FoodPortion
import dev.garmincoach.mobile.api.FoodUnit
import dev.garmincoach.mobile.api.PortionWords
import dev.garmincoach.mobile.i18n.food
import dev.garmincoach.mobile.i18n.portion
import dev.garmincoach.mobile.state.EstimateDraft
import dev.garmincoach.mobile.text.FoodField
import dev.garmincoach.mobile.text.FoodText
import dev.garmincoach.mobile.text.Portions
import dev.garmincoach.mobile.ui.LocalLang
import dev.garmincoach.mobile.ui.components.Segmented
import dev.garmincoach.mobile.ui.components.gcClickable
import dev.garmincoach.mobile.ui.platform.withGcIme
import dev.garmincoach.mobile.ui.theme.Gc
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
    val c = Gc.colors
    val words = LocalLang.current.redesign
    val text by count.collectAsState()
    val invalid = !Portions.countOk(Portions.countOf(text))
    val decrease = words.w("stepper.decrease", "label" to label)
    val increase = words.w("stepper.increase", "label" to label)
    // PO2: one accessible control. Its value is spoken as "4 plakjes"; increase and decrease are its actions, the buttons and the field are not stops of their own.
    Box(
        modifier.semantics(mergeDescendants = true) {
            contentDescription = label
            stateDescription = "$text $word"
            customActions = listOf(
                CustomAccessibilityAction(decrease) { if (enabled) onStep(-1); true },
                CustomAccessibilityAction(increase) { if (enabled) onStep(1); true },
            )
        },
    ) {
        AmountRow {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                StepButton("−", decrease, enabled) { onStep(-1) }
                BasicTextField(
                    value = text,
                    onValueChange = onText,
                    enabled = enabled,
                    singleLine = true,
                    textStyle = Gc.type.num.copy(color = c.ink, textAlign = TextAlign.Center),
                    cursorBrush = SolidColor(c.ink),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done).withGcIme(),
                    // At least 72 pt, then as wide as the text ("12,5", "100" at AX5): a fixed width clipped it.
                    modifier = Modifier.widthIn(min = 72.dp).width(IntrinsicSize.Min),
                    decorationBox = { inner ->
                        Box(
                            Modifier.widthIn(min = 72.dp).heightIn(min = 44.dp).clip(Gc.shapes.control).background(c.surface2)
                                .border(if (invalid) 2.dp else 1.dp, if (invalid) c.ink else c.edge, Gc.shapes.control).padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) { inner() }
                    },
                )
                StepButton("+", increase, enabled) { onStep(1) }
            }
            Text(word, style = Gc.type.subheadRegular, color = c.ink, modifier = Modifier.padding(vertical = 10.dp))
        }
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
private fun PortionPicker(label: String, options: List<PortionWords>, selected: String, enabled: Boolean, onPick: (String) -> Unit) {
    val lang = LocalLang.current
    val c = Gc.colors
    var open by remember { mutableStateOf(false) }
    val chosen = Portions.singular(options, selected, lang)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = Gc.type.subhead, color = c.ink2, modifier = Modifier.padding(start = 16.dp).clearAndSetSemantics { })
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(Gc.shapes.control).background(c.surface2).border(1.dp, c.edge, Gc.shapes.control)
                .gcClickable(enabled = enabled) { open = !open }.padding(horizontal = 14.dp)
                .semantics { contentDescription = "$label: $chosen"; role = Role.DropdownList },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(chosen, style = Gc.type.body, color = c.ink, modifier = Modifier.weight(1f))
            Text(if (open) "⌃" else "⌄", style = Gc.type.takeaway, color = c.ink3, modifier = Modifier.clearAndSetSemantics { })
        }
        if (open) Column(Modifier.fillMaxWidth().clip(Gc.shapes.control).background(c.surface2).border(1.dp, c.hair, Gc.shapes.control)) {
            options.forEach { p ->
                val on = p.name == selected
                val word = Portions.singular(options, p.name, lang)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 44.dp).gcClickable { onPick(p.name); open = false }.padding(horizontal = 14.dp)
                        .semantics { this.selected = on; role = Role.RadioButton; contentDescription = word },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(word, style = Gc.type.subheadRegular.copy(fontWeight = if (on) FontWeight(600) else FontWeight.Normal), color = c.ink, modifier = Modifier.weight(1f).clearAndSetSemantics { })
                    if (on) Text("✓", style = Gc.type.subhead, color = c.ink, modifier = Modifier.clearAndSetSemantics { })
                }
            }
        }
    }
}
