package dev.opencoach.mobile.ui.screens.food

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.MealSlot
import dev.opencoach.mobile.i18n.food
import dev.opencoach.mobile.state.UndoLine
import dev.opencoach.mobile.text.CopyRow
import dev.opencoach.mobile.text.FoodText
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.ClickFocus
import dev.opencoach.mobile.ui.components.clickFocus
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.components.Spinner
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.components.gcIconSize
import dev.opencoach.mobile.ui.icons.GcIcons
import dev.opencoach.mobile.ui.components.FailedRetry
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.inShape

// D75 (docs/design/v4/food-same.md): "Gisteren ... Ook vandaag" in an empty slot, the undo of a result line and the one-tap "+" of
// "Eerder toegevoegd". Words are `food.same.*`, `food.undo*`, `food.recent.add`, `error.COPY_STALE`; no new colour or token.

/** Test tags: the capsule of a slot's copy row, the undo verb, the "+" of recent row [position], the meal menu and its items. */
fun copyEatTag(slot: MealSlot) = "food.same.eat.$slot"
fun copyRowTag(slot: MealSlot) = "food.same.row.$slot"
const val FOOD_UNDO = "food.undo"
fun recentAddTag(position: Int) = "food.recent.add.$position"
const val RECENT_SLOT_MENU = "food.recent.slot"
fun recentSlotItemTag(slot: MealSlot) = "food.recent.slot.$slot"

/** The row in an empty slot of today: label and yesterday's names, kcal under them, the outline capsule "Ook vandaag" (stacked at AX sizes). */
@Composable
internal fun CopyRowView(row: CopyRow, busy: Boolean, failed: Boolean, focusNow: Boolean = false, onFocused: () -> Unit = {}, onEat: () -> Unit) {
    val lang = LocalLang.current
    // D75 section 3: after the undo of a copy, focus returns to this slot's capsule.
    val eatFocus = remember { ClickFocus() }
    LaunchedEffect(focusNow) { if (focusNow) { runCatching { eatFocus.request() }; onFocused() } }
    val c = Gc.colors
    val names = remember(row, lang) { FoodText.copyNames(row.entries, lang) }
    val kcal = FoodText.kcalText(row.kcal, lang)
    val label = lang.food["food.same.label"]
    val spoken = FoodText.plain("$label: $names, $kcal")
    val slotWord = FoodText.lowerFirst(FoodText.slotName(row.slot, lang))
    val stacked = Gc.a11y.accessibilitySize
    val kcalStyle = Gc.type.footnote.copy(fontFeatureSettings = "tnum, lnum")
    val eat: @Composable () -> Unit = {
        Box(Modifier.widthIn(min = 96.dp), contentAlignment = if (stacked) Alignment.CenterStart else Alignment.CenterEnd) {
            GcButton(
                lang.food["food.same.eat"], onEat, Modifier.clickFocus(eatFocus).testTag(copyEatTag(row.slot)), kind = ActionKind.Secondary, busy = busy,
                spoken = FoodText.w(lang, "food.same.spoken", "slot" to slotWord),
            )
        }
    }
    Column(Modifier.fillMaxWidth().testTag(copyRowTag(row.slot))) {
        // At an accessibility size the capsule goes under the text, left aligned: beside it the names would become a letter column.
        if (stacked) Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Column(Modifier.clearAndSetSemantics { contentDescription = spoken }) {
                Text(label, style = Gc.type.subhead, color = c.ink2)
                dev.opencoach.mobile.ui.components.BreakText(names, style = Gc.type.subheadRegular.hyphenated(), color = c.ink)
                Text(kcal, style = kcalStyle, color = c.ink2)
            }
            eat()
        } else Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 8.dp).clearAndSetSemantics { contentDescription = spoken }) {
                Row {
                    Text(label, style = Gc.type.subhead, color = c.ink2, modifier = Modifier.padding(end = 8.dp))
                    Text(names, style = Gc.type.subheadRegular.hyphenated(), color = c.ink, modifier = Modifier.weight(1f))
                }
                Text(kcal, style = kcalStyle, color = c.ink2)
            }
            eat()
        }
        if (failed) FailedRetry(lang.food["food.saveFailed"]) { Verb(lang.food["food.saveRetry"], onClick = onEat) }
        Hairline()
    }
}

/** "Ongedaan maken" under a result line (an ink 600 verb, 44 pt); a spinner while it runs; `food.saveFailed` · `food.saveRetry` when it failed. */
@Composable
internal fun UndoVerb(undo: UndoLine, onUndo: () -> Unit) {
    val lang = LocalLang.current
    if (undo.busy) {
        Box(Modifier.heightIn(min = 44.dp), contentAlignment = Alignment.CenterStart) { Spinner() }
        return
    }
    if (undo.failed) {
        FailedRetry(lang.food["food.saveFailed"]) { Verb(lang.food["food.saveRetry"], Modifier.testTag(FOOD_UNDO), onClick = onUndo) }
        return
    }
    val name = undo.line.name ?: lang.food["food.entry.unnamed"]
    val spoken = FoodText.w(lang, "food.undo.spoken", "name" to name)
    Box(
        Modifier.heightIn(min = 44.dp).gcClickable(role = Role.Button, onClick = onUndo).clearAndSetSemantics { contentDescription = spoken; role = Role.Button; testTag = FOOD_UNDO },
        contentAlignment = Alignment.CenterStart,
    ) { Text(lang.food["food.undo"], style = Gc.type.subhead.copy(fontWeight = FontWeight(600)), color = Gc.colors.ink) }
}

/** The meal above the recent list: a menu (never a second segmented control under the method switch). [selected] null shows `food.slot.pick`. */
@Composable
internal fun RecentSlotMenu(selected: MealSlot?, missing: Boolean, asks: Int, onPick: (MealSlot) -> Unit) {
    val lang = LocalLang.current
    val c = Gc.colors
    var open by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    // D75 section 3: every "+" without a meal moves focus here (also a repeated tap while the line already shows).
    LaunchedEffect(asks) { if (asks > 0 && missing) runCatching { focus.requestFocus() } }
    val stacked = Gc.a11y.accessibilitySize
    val shown = selected?.let { FoodText.slotName(it, lang) } ?: lang.food["food.slot.pick"]
    val label = lang.food["food.slot.label"]
    Column(Modifier.fillMaxWidth()) {
        val button: @Composable () -> Unit = {
            Box {
                Row(
                    // N16: the focus target before the click handler, so the row's one semantics node says Focused while it has the focus
                    // (after it, the click handler's own unfocused state overwrote it in the merged node).
                    Modifier.heightIn(min = 44.dp).clip(Gc.shapes.control).border(1.dp, c.edge, Gc.shapes.control)
                        .focusRequester(focus).focusable().gcClickable(role = Role.Button, shape = Gc.shapes.control) { open = true }.padding(horizontal = 12.dp)
                        .clearAndSetSemantics { contentDescription = "$label: $shown"; role = Role.Button; testTag = RECENT_SLOT_MENU },
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    // A word in a shape is at most `button` at an accessibility size (#327): the box does not grow with the word.
                    Text(shown, style = Gc.type.subhead.inShape(), color = c.ink)
                    Icon(GcIcons.ChevronDown, contentDescription = null, tint = c.ink2, modifier = Modifier.size(gcIconSize(18.dp)))
                }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.background(c.surface)) {
                    FoodText.SLOTS.forEach { slot ->
                        DropdownMenuItem(
                            text = { Text(FoodText.slotName(slot, lang), style = Gc.type.subheadRegular, color = c.ink) },
                            onClick = { open = false; onPick(slot) },
                            modifier = Modifier.heightIn(min = 48.dp).testTag(recentSlotItemTag(slot)),
                        )
                    }
                }
            }
        }
        if (stacked) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = Gc.type.subhead, color = c.ink2, modifier = Modifier.semantics { heading() }); button()
        } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(label, style = Gc.type.subhead, color = c.ink2, modifier = Modifier.semantics { heading() }); button()
        }
        if (missing) Polite(lang.food["food.slot.missing"], Modifier.padding(top = 4.dp), Gc.type.footnote)
    }
}

/** What the "+" of a recent row says and does. */
internal class RecentPlus(val spoken: String, val busy: Boolean, val failed: Boolean, val onAdd: () -> Unit, val tag: String)

/**
 * A recent row with its round 44 pt "+" at the trailing edge, top aligned: the body opens the amount step (as before), the "+" adds the
 * item with its last amount. The text column wraps; no › on a row that has the "+".
 */
@Composable
internal fun RecentRow(title: String, second: String?, spoken: String, plus: RecentPlus, bodyTag: String? = null, tabular: Boolean = false, focus: ClickFocus? = null, chip: dev.opencoach.mobile.text.Nova.Chip? = null, onOpen: () -> Unit) {
    val c = Gc.colors
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
            Column(
                // The requester sits above the click: it asks the row's own focus target (a second focusable under a clickable reads as unfocused).
                Modifier.weight(1f).heightIn(min = 52.dp).then(if (focus != null) Modifier.clickFocus(focus) else Modifier).gcClickable(role = Role.Button, onClick = onOpen)
                    .clearAndSetSemantics { contentDescription = spoken; role = Role.Button; if (bodyTag != null) testTag = bodyTag }.padding(vertical = 6.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                dev.opencoach.mobile.ui.components.BreakText(title, style = Gc.type.subheadRegular.hyphenated(), color = c.ink)
                // D97 3: the kcal come first on the second line, in the tabular style of the day's rows, so the numbers start on one edge.
                SecondLine(second, chip, if (tabular) Gc.type.footnote.copy(fontFeatureSettings = "tnum, lnum") else Gc.type.footnote)
            }
            Box(
                Modifier.padding(start = 8.dp, top = 4.dp).size(44.dp).clip(Gc.shapes.capsule).border(1.dp, c.edge, Gc.shapes.capsule)
                    .gcClickable(role = Role.Button, enabled = !plus.busy, shape = Gc.shapes.capsule, onClick = plus.onAdd)
                    .clearAndSetSemantics { contentDescription = plus.spoken; role = Role.Button; testTag = plus.tag },
                contentAlignment = Alignment.Center,
            ) {
                if (plus.busy) Spinner() else Icon(GcIcons.Plus, contentDescription = null, tint = c.ink, modifier = Modifier.size(22.dp))
            }
        }
        if (plus.failed) FailedRetry(LocalLang.current.food["food.saveFailed"]) { Verb(LocalLang.current.food["food.saveRetry"], onClick = plus.onAdd) }
        Hairline()
    }
}
