package dev.opencoach.mobile.ui.screens.food

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import dev.opencoach.mobile.ui.components.Text
import dev.opencoach.mobile.ui.components.atFirstLine
import dev.opencoach.mobile.ui.components.gcIconSize
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import dev.opencoach.mobile.ui.i18n.redesign
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.testTag
import dev.opencoach.mobile.ui.components.ClickFocus
import dev.opencoach.mobile.ui.components.clickFocus
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.platform.withGcIme
import dev.opencoach.mobile.ui.components.spokenAs
import dev.opencoach.mobile.ui.components.spokenWithoutTick
import dev.opencoach.mobile.ui.components.GcLede
import dev.opencoach.mobile.ui.components.GcSearchField
import dev.opencoach.mobile.ui.components.GcToggleRow
import dev.opencoach.mobile.ui.components.ToggleKind
import dev.opencoach.mobile.ui.components.Segmented
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.MealSlot
import dev.opencoach.mobile.i18n.food
import dev.opencoach.mobile.text.FoodField
import dev.opencoach.mobile.text.FoodText
import dev.opencoach.mobile.text.Lede
import dev.opencoach.mobile.text.Meter
import dev.opencoach.mobile.text.Nova
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.textFocus
import dev.opencoach.mobile.ui.components.Spinner
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.components.pressScale
import dev.opencoach.mobile.ui.screens.settings.FormTextField
import dev.opencoach.mobile.ui.icons.GcIcons
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.SecondaryEdgeWidth
import dev.opencoach.mobile.ui.theme.inShape
import dev.opencoach.mobile.ui.theme.secondaryEdge
import dev.opencoach.mobile.ui.theme.primaryFill
import kotlinx.coroutines.flow.StateFlow

// The parts the food screens share (docs/design/v4/food.md). No colour beyond the ink ramp, `surface`/`surface2`/`bg`, `hair`,
// `band` and `edge`: food is not one of the five metrics (D53-D65). Every word is looked up in FoodDict by key.

/** One food word, filled and bound, in the app's language. */
@Composable
internal fun fw(key: String, vararg vars: Pair<String, String?>): String = FoodText.w(LocalLang.current, key, *vars)

/** A static `band` block at its final position (a loading state, no shimmer). */
@Composable
internal fun Band(width: androidx.compose.ui.unit.Dp?, height: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    Box((if (width != null) modifier.width(width) else modifier.fillMaxWidth()).height(height).clip(Gc.shapes.control).background(Gc.colors.surface2))
}

/** Fields side by side where the column is wide enough, one under the other where not (a label never breaks inside a word). */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun AmountRow(content: @Composable androidx.compose.foundation.layout.FlowRowScope.() -> Unit) {
    // One field per row at accessibility sizes: a label never breaks inside a word (F6 review M3).
    androidx.compose.foundation.layout.FlowRow(
        Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
        maxItemsInEachRow = if (Gc.a11y.accessibilitySize) 1 else Int.MAX_VALUE, content = content,
    )
}

/** Text verbs side by side where they fit, wrapping onto the next line where not (three verbs do not fit one row at an accessibility size). */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun FlowVerbs(content: @Composable androidx.compose.foundation.layout.FlowRowScope.() -> Unit) {
    androidx.compose.foundation.layout.FlowRow(
        Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp),
        maxItemsInEachRow = if (Gc.a11y.accessibilitySize) 1 else Int.MAX_VALUE, content = content,
    )
}

/** A foot line: 13 pt, ink2 or ink3. */
@Composable
internal fun Foot(text: String, modifier: Modifier = Modifier, soft: Boolean = false) {
    // D81 §4: a long word breaks only at its curated point at an accessibility size (ADR 0041 A1 M3: "Gezondheidsraad"); read as the words themselves.
    dev.opencoach.mobile.ui.components.BreakText(text, modifier, Gc.type.footnote, if (soft) Gc.colors.ink3 else Gc.colors.ink2)
}

/** A polite one-sentence line (a result, an error): announced, never a toast, never a tinted box. */
@Composable
internal fun Polite(text: String, modifier: Modifier = Modifier, style: androidx.compose.ui.text.TextStyle = Gc.type.subheadRegular, color: androidx.compose.ui.graphics.Color = Gc.colors.ink) {
    // A done line starts with a drawn "✓ ": the announcement says the words without it (#293), once here for every caller.
    Text(text, style = style, color = color, modifier = modifier.spokenWithoutTick(text) { liveRegion = LiveRegionMode.Polite })
}

private const val BACK_ARROW = "‹"

/** The tag of the chevron of a [Verb] that opens a block (a position test finds it by it). */
internal const val VERB_CHEVRON_TAG = "verb-chevron"

/** A text verb, `accent-text` 600 (#220; a destructive one passes `ink`), at least 44 pt high. [expanded] (null = it opens nothing in place) draws the disclosure chevron after the words. */
@Composable
internal fun Verb(
    text: String, modifier: Modifier = Modifier, enabled: Boolean = true, spoken: String? = null, expanded: Boolean? = null,
    color: androidx.compose.ui.graphics.Color = dev.opencoach.mobile.ui.components.verbColor(),
    /** The plain verb of a pair with a control in a shape ("Niet gegeten" above "Gegeten"): at an accessibility size no larger than the words in that shape (system.md 15.2). */
    inShape: Boolean = false,
    onClick: () -> Unit,
) {
    val state = expanded?.let { LocalLang.current.redesign[if (it) "disclosure.expanded" else "disclosure.collapsed"] }
    val row = modifier.heightIn(min = 44.dp).gcClickable(role = Role.Button, enabled = enabled, onClick = onClick)
        .then(if (spoken != null) Modifier.clearAndSetSemantics { contentDescription = spoken; role = Role.Button; if (state != null) stateDescription = state } else Modifier)
        .then(if (state != null && spoken == null) Modifier.semantics { stateDescription = state } else Modifier)
    val style = Gc.type.subhead.let { if (inShape) it.inShape() else it }.copy(fontWeight = FontWeight(600))
    val content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
        // A back verb "‹ Beschrijven" is the one back part of the app ([BackText]): arrow and word are one text once text is larger, so the arrow never
        // stands alone above its word.
        if (text.startsWith(BACK_ARROW + " ")) dev.opencoach.mobile.ui.components.BackText(text, Modifier.weight(1f, fill = false), style, color)
        else Text(text, style = style, color = color, modifier = Modifier.weight(1f, fill = false))
        // The chevron stands at the FIRST line of words that wrap at an accessibility size (#323, review 5).
        if (expanded != null) Icon(
            if (expanded) GcIcons.ChevronUp else GcIcons.ChevronDown, contentDescription = null, tint = color, modifier = Modifier.padding(start = 4.dp).atFirstLine(style, gcIconSize(18.dp)).size(gcIconSize(18.dp)).testTag(VERB_CHEVRON_TAG),
        )
    }
    // A verb with a chevron is a disclosure row: at an accessibility size the pair stands in the middle of the row's height, the chevron at the first line.
    if (expanded != null) dev.opencoach.mobile.ui.components.DisclosureRow(row, content) else Row(row, verticalAlignment = Alignment.CenterVertically, content = content)
}

/** The shared [Lede] of a day or a target on [GcLede]: its tail arrives without its leading space. */
@Composable
internal fun FoodLede(lede: Lede, modifier: Modifier = Modifier) = GcLede(lede.head, lede.tail?.let { " $it" }.orEmpty(), modifier)

/** food.md 3.1 meter: 8 pt, ink = eaten, `band` = the rest, a 1.5 pt ink tick = the target; the caption sits at both ends. */
@Composable
internal fun MeterBar(meter: Meter, eaten: String, target: String, spoken: String, modifier: Modifier = Modifier) {
    val c = Gc.colors
    Column(modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = spoken }) {
        Canvas(Modifier.fillMaxWidth().height(18.dp).clearAndSetSemantics { }) {
            val h = 8.dp.toPx()
            val top = (size.height - h) / 2
            drawRoundRect(c.surface2, Offset(0f, top), Size(size.width, h), CornerRadius(h / 2))
            if (meter.fill > 0f) drawRoundRect(c.ink, Offset(0f, top), Size(size.width * meter.fill, h), CornerRadius(h / 2))
            val x = (size.width * meter.tick).coerceIn(0.75.dp.toPx(), size.width - 0.75.dp.toPx())
            drawLine(c.ink, Offset(x, 0f), Offset(x, size.height), 1.5.dp.toPx())
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp).clearAndSetSemantics { }) {
            Text(eaten, style = Gc.type.caption, color = c.ink3, modifier = Modifier.weight(1f))
            Text(target, style = Gc.type.caption, color = c.ink3, textAlign = TextAlign.End)
        }
    }
}

/** Open Food Facts attribution (ODbL, D60): "Productgegevens: Open Food Facts (ODbL)" with both parts as links. */
@Composable
internal fun Attribution(code: String?, modifier: Modifier = Modifier) {
    val lang = LocalLang.current
    val uri = LocalUriHandler.current
    val link = SpanStyle(color = Gc.colors.ink2, textDecoration = TextDecoration.Underline)
    val styles = TextLinkStyles(link)
    val template = lang.food["off.attribution"]
    // D81 §4: "Productgegevens" may break at its curated point at an accessibility size; it is read as the words themselves.
    val lead = dev.opencoach.mobile.ui.components.rememberAxBreaks(template.substringBefore("{source}"), Gc.type.footnote)
    val text = buildAnnotatedString {
        val before = lead.shown
        val between = template.substringAfter("{source}").substringBefore("{license}")
        val after = template.substringAfter("{license}")
        append(before)
        withLink(LinkAnnotation.Clickable("off-source", styles) { uri.openUri(FoodText.productUrl(code)) }) { append(lang.food["off.source"]) }
        append(between)
        withLink(LinkAnnotation.Clickable("off-license", styles) { uri.openUri(FoodText.LICENSE_URL) }) { append(lang.food["off.licenseName"]) }
        append(after)
    }
    Text(text, style = Gc.type.footnote, color = Gc.colors.ink3, modifier = modifier.then(lead.measure).spokenAs(dev.opencoach.mobile.text.SoftHyphens.strip(text.text), text.text))
}

/** The slot picker: the four slots as chips, `food.slot.pick` while none is chosen, `food.slot.missing` after a commit without one. */
@Composable
internal fun SlotPicker(selected: MealSlot?, missing: Boolean, onPick: (MealSlot) -> Unit, modifier: Modifier = Modifier) {
    val lang = LocalLang.current
    val c = Gc.colors
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(lang.food["food.slot.label"], style = Gc.type.subhead, color = c.ink2, modifier = Modifier.padding(start = 16.dp).semantics { heading() })
        // F6 review (food.md 4.2): the four slots in the segmented control's own selected state (surface + outline, never an ink fill: the
        // commit capsule is the pane's one black fill), in one row where they fit and two by two where not, so no chip sits alone.
        androidx.compose.foundation.layout.BoxWithConstraints {
            Segmented(
                FoodText.SLOTS.map { FoodText.slotName(it, lang) }, FoodText.SLOTS.indexOf(selected).takeIf { it >= 0 }, { onPick(FoodText.SLOTS[it]) },
                wrapAt = 2, a11yLabel = lang.food["food.slot.label"], compact = true, forceWrap = maxWidth < 340.dp,
            )
        }
        if (selected == null) Text(lang.food["food.slot.pick"], style = Gc.type.footnote, color = c.ink3, modifier = Modifier.padding(horizontal = 16.dp))
        if (missing) Polite(lang.food["food.slot.missing"], Modifier.padding(horizontal = 16.dp), Gc.type.footnote)
    }
}

/**
 * The entry's kcal at weight 400, tabular: the numeral family ships 600/640/650/700 only, so a 400 request would render at 600
 * (F6 review M1); the text family has the 400 instance and the tnum feature.
 */
@Composable
internal fun entryNum(): androidx.compose.ui.text.TextStyle = Gc.type.subheadRegular.copy(fontFeatureSettings = "tnum, lnum")

/** True while the docked panel's commit must be the outline style: an inline editor holds the page's one ink button (food.md 6). */
internal val LocalCommitOutline = androidx.compose.runtime.compositionLocalOf { false }

/** A labelled text field of the food forms, bound to a flow; an error word key becomes its line under the field. */
@Composable
internal fun FoodInput(
    label: String,
    flow: StateFlow<String>,
    onChange: (String) -> Unit,
    field: FoodField? = null,
    errors: Map<FoodField, String> = emptyMap(),
    keyboard: KeyboardType = KeyboardType.Text,
    ime: ImeAction = ImeAction.Next,
    onDone: () -> Unit = {},
    placeholder: String? = null,
    help: String? = null,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    suffix: String? = null,
    lines: IntRange = 1..1,
) {
    val lang = LocalLang.current
    Box(modifier) {
        FormTextField(
            label, flow, onChange, enabled = enabled, error = field?.let { errors[it] }?.let { lang.food[it] },
            keyboard = keyboard, ime = ime, onDone = onDone, placeholder = placeholder, help = help, suffix = suffix, lines = lines,
        )
    }
}

/** The describe field: several lines (grows to 6), a counter from 450 characters on. */
@Composable
internal fun FoodTextArea(label: String, flow: StateFlow<String>, onChange: (String) -> Unit, placeholder: String, enabled: Boolean, error: String?) {
    val c = Gc.colors
    var text by remember { mutableStateOf(flow.value) }
    var focused by remember { mutableStateOf(false) }
    val seen by flow.collectAsState()
    LaunchedEffect(seen) { if (flow.value != text) text = flow.value }
    Column(Modifier.fillMaxWidth()) {
        Text(label, style = Gc.type.subhead, color = c.ink2, modifier = Modifier.padding(start = 16.dp, bottom = 4.dp).clearAndSetSemantics { })
        BasicTextField(
            value = text,
            // What is shown is what is sent: the visible text is capped at 500 characters here, not only in the store.
            onValueChange = { v -> val capped = FoodText.capCodePoints(v, FoodText.MAX_ESTIMATE_TEXT); text = capped; onChange(capped) },
            enabled = enabled,
            minLines = 3,
            maxLines = 6,
            textStyle = Gc.type.body.copy(color = c.ink),
            cursorBrush = SolidColor(c.ink),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Default).withGcIme(),
            modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }.textFocus().semantics { contentDescription = label },
            decorationBox = { inner ->
                Box(
                    Modifier.fillMaxWidth().heightIn(min = 96.dp).clip(Gc.shapes.control).background(c.surface2)
                        .border(if (error != null) 2.dp else if (focused) 1.5.dp else 1.dp, if (error != null) c.ink else if (focused) c.ink2 else c.edge, Gc.shapes.control)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    // At an accessibility size the example is set smaller: its longest word ("boterhammen") must fit the box unbroken.
                    if (text.isEmpty()) Text(placeholder, style = if (Gc.a11y.accessibilitySize) Gc.type.footnote else Gc.type.body, color = c.ink3, modifier = Modifier.clearAndSetSemantics { })
                    inner()
                }
            },
        )
    }
}

/** The search field with its "Zoek" text button inside; search runs on the keyboard's search key or the button, never as you type. */
@Composable
internal fun SearchField(
    flow: StateFlow<String>,
    onChange: (String) -> Unit,
    placeholder: String,
    submitLabel: String,
    loading: Boolean,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
    focusKey: Int = 0,
    /** False when the scan button sits beside the field: the keyboard's search key submits (food.md 4.4, F6 review). */
    showSubmit: Boolean = true,
    /** What a screen reader calls the field, when the hint on the screen is a shorter one. */
    spokenName: String = placeholder,
) {
    // The shared search field (R19); the "Zoek" verb is its trailing slot, and a submit dismisses the keyboard so results are not half under it.
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val submit = { focus.clearFocus(); onSubmit() }
    GcSearchField(
        flow, onChange, onSubmit, placeholder, modifier, loading = loading, focusKey = focusKey, glyph = false,
        trailing = if (showSubmit) { { GcButton(submitLabel, submit, enabled = !loading, flush = false) } } else null, spokenName = spokenName,
    )
}

/** A 44 x 44 outline icon button (the scan button, food.md 4.4). */
@Composable
internal fun OutlineIconButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(Gc.shapes.control).border(1.dp, Gc.colors.edge, Gc.shapes.control).gcClickable(role = Role.Button, shape = Gc.shapes.control, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = null, tint = Gc.colors.ink, modifier = Modifier.size(22.dp)) }
}

/**
 * [this] with automatic hyphenation in the app's language: a single long word ("Eiwitpannenkoek") that cannot fit a narrow line at an
 * accessibility size breaks at a syllable with a hyphen, not mid-word. Used for item names, which are food words of any length.
 */
@Composable
internal fun androidx.compose.ui.text.TextStyle.hyphenated(): androidx.compose.ui.text.TextStyle {
    val lang = LocalLang.current
    return copy(hyphens = androidx.compose.ui.text.style.Hyphens.Auto, lineBreak = androidx.compose.ui.text.style.LineBreak.Paragraph, localeList = androidx.compose.ui.text.intl.LocaleList(lang.code))
}

/** A row that is one tap target (a result, a recent item, a recipe): name, a second line, › at the end. */
@Composable
internal fun PickRow(title: String, second: String?, spoken: String, tag: String? = null, focus: ClickFocus? = null, chip: Nova.Chip? = null, onClick: () -> Unit) {
    val c = Gc.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).then(if (focus != null) Modifier.clickFocus(focus) else Modifier).gcClickable(role = Role.Button, onClick = onClick)
            .clearAndSetSemantics { contentDescription = spoken; role = Role.Button; if (tag != null) testTag = tag }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            dev.opencoach.mobile.ui.components.BreakText(title, style = Gc.type.subheadRegular.hyphenated(), color = c.ink)
            SecondLine(second, chip)
        }
        // At an accessibility size the › (decoration) goes: the name gets the whole width and no word of it breaks.
        if (!Gc.a11y.accessibilitySize) Text("›", style = Gc.type.takeaway, color = c.ink3, modifier = Modifier.padding(start = 12.dp).clearAndSetSemantics { })
    }
}

/** A pick row's second line; with a NOVA group (#238) the chip stands at its end and moves to its own line when it does not fit. */
@Composable
internal fun SecondLine(second: String?, chip: Nova.Chip?, style: androidx.compose.ui.text.TextStyle = Gc.type.footnote) {
    if (chip != null) EntryNoteLine(second, chip, 0L, chipTag = SEARCH_CHIP_TAG, noteColor = Gc.colors.ink2)
    else if (second != null) dev.opencoach.mobile.ui.components.BreakText(second, style = style, color = Gc.colors.ink2)
}

/** Test tag of the NOVA chip on a search row, a recent row and the amount step. */
internal const val SEARCH_CHIP_TAG = "food.search.nova"

/** The pane's one ink capsule (a spinner takes its place while the request runs). */
@Composable
internal fun CommitCapsule(text: String, busy: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val c = Gc.colors
    val outline = LocalCommitOutline.current
    val shape = dev.opencoach.mobile.ui.theme.lineCapsule(Gc.type.takeaway.inShape(), 10.dp, 52.dp)
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        if (busy) Box(Modifier.heightIn(min = 44.dp), contentAlignment = Alignment.Center) { Spinner() }
        else if (outline) {
            val source = remember { MutableInteractionSource() }
            Box(
                Modifier.fillMaxWidth().pressScale(source).heightIn(min = 48.dp).clip(shape).border(SecondaryEdgeWidth, c.secondaryEdge(enabled), shape)
                    .gcClickable(role = Role.Button, enabled = enabled, interactionSource = source, shape = shape, onClick = onClick).padding(horizontal = 18.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) { Text(text, style = Gc.type.takeaway.inShape(), color = c.ink, textAlign = TextAlign.Center) }
        } else {
            // V5-3 §2.5: no edge; the light Primary is a lighter ink while pressed (a disabled one: neither).
            val source = remember { MutableInteractionSource() }
            val pressed by source.collectIsPressedAsState()
            Box(
                Modifier.fillMaxWidth().pressScale(source).heightIn(min = 48.dp).clip(shape).background(if (enabled) c.primaryFill(pressed) else c.surface2)
                    .gcClickable(role = Role.Button, enabled = enabled, interactionSource = source, shape = shape, ring = c.onAccent, onClick = onClick).padding(horizontal = 18.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) { Text(text, style = Gc.type.takeaway.inShape(), color = if (enabled) c.onAccent else c.ink3, textAlign = TextAlign.Center) }
        }
    }
}
