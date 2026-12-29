package dev.opencoach.mobile.ui.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import dev.opencoach.mobile.ui.platform.withGcIme
import dev.opencoach.mobile.ui.textFocus
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.text.FoodText
import dev.opencoach.mobile.ui.icons.GcIcons
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.GcColors
import kotlinx.coroutines.flow.StateFlow

// Text input (redesign R19): Material 3's outlined decoration (border, container, supporting text) over our own BasicTextField, so
// the editing behaviour is exactly today's. The label is ABOVE the field (a floating label is Android's idiom and Dutch labels are long).

/**
 * What a secret field holds. [Password] and [NewPassword] are real passwords (secure entry, and the matching AutoFill content type so
 * the keychain offers or saves them); [ApiKey] is secure entry with NO content type (it must never reach the keychain) and is never prefilled.
 */
enum class Secret { None, Password, NewPassword, ApiKey }

/**
 * The M3 colours of a v4 field: `surface2` fill, `edge` border (3:1), a heavier `ink2` border while [focused] (WCAG 2.4.7, visible
 * without colour for a hardware keyboard), the heaviest ink one for an error. Focus is tracked by the field itself (`onFocusChanged`)
 * and passed in, so the border never depends on how the interaction source is wired.
 */
@Composable
internal fun gcFieldColors(focused: Boolean = false, fill: androidx.compose.ui.graphics.Color = Gc.colors.surface2): TextFieldColors {
    val c: GcColors = Gc.colors
    val border = if (focused) c.ink2 else c.edge
    return OutlinedTextFieldDefaults.colors(
        focusedTextColor = c.ink, unfocusedTextColor = c.ink, disabledTextColor = c.ink3, errorTextColor = c.ink,
        focusedContainerColor = fill, unfocusedContainerColor = fill, disabledContainerColor = fill, errorContainerColor = fill,
        cursorColor = c.ink, errorCursorColor = c.ink,
        focusedBorderColor = border, unfocusedBorderColor = border, disabledBorderColor = c.hair, errorBorderColor = c.ink,
        focusedPlaceholderColor = c.ink3, unfocusedPlaceholderColor = c.ink3, disabledPlaceholderColor = c.ink3, errorPlaceholderColor = c.ink3,
        focusedPrefixColor = c.ink3, unfocusedPrefixColor = c.ink3, disabledPrefixColor = c.ink3, errorPrefixColor = c.ink3,
        focusedSuffixColor = c.ink2, unfocusedSuffixColor = c.ink2, disabledSuffixColor = c.ink3, errorSuffixColor = c.ink2,
        focusedLeadingIconColor = c.ink, unfocusedLeadingIconColor = c.ink, disabledLeadingIconColor = c.ink3, errorLeadingIconColor = c.ink,
        focusedTrailingIconColor = c.ink, unfocusedTrailingIconColor = c.ink, disabledTrailingIconColor = c.ink3, errorTrailingIconColor = c.ink,
    )
}

/**
 * The look of a labelled field. [Standard]: grey fill, the label 16 in and 4 above the field (forms and settings). [Form]: the login's own `Field`
 * (design S9): `surface` fill, the label at the field's edge and 6 above it, so the code step looks like the first step one tap earlier.
 */
enum class FieldLook(val labelStart: Dp, val labelGap: Dp, val surfaceFill: Boolean) {
    Standard(16.dp, 4.dp, false),
    Form(0.dp, 6.dp, true),
}

/**
 * A labelled text field on a value the caller owns. Label above (spoken as the field's name, never twice), [placeholder] never spoken
 * as a value, [suffix] for a unit (kg, kcal, min), [error] (a polite live region and `error()` semantics; shown as words with a 2 pt ink
 * border, never red) above [help] (both show). A [lines] range above one line makes a growing text area (96 pt high when it starts at three lines or
 * more); [maxLength] caps the input by code points and shows a `n / max` counter once [counterFrom] characters are typed. 48 pt high,
 * grows with the text size.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun GcTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    error: String? = null,
    help: String? = null,
    placeholder: String? = null,
    suffix: String? = null,
    keyboard: KeyboardType = KeyboardType.Text,
    secret: Secret = Secret.None,
    contentType: ContentType? = null,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.None,
    lines: IntRange = 1..1,
    maxLength: Int? = null,
    counterFrom: Int? = null,
    ime: ImeAction = ImeAction.Next,
    onDone: () -> Unit = {},
    enabled: Boolean = true,
    focusOnStart: Boolean = false,
    /** False: no visible label (the field sits under its own head); [label] stays its spoken name unless [a11yLabel] names it. */
    showLabel: Boolean = true,
    a11yLabel: String? = null,
    /** What a screen reader says as the value ("60 g": the typed number with its unit); null leaves the text and [help]. */
    valueDescription: String? = null,
    /** A value above 0 moves focus into the field when it changes (a screen's answer to an action, ADR 0022 F34.6e); 0 = never. */
    focusKey: Int = 0,
    look: FieldLook = FieldLook.Standard,
    /** A test tag for the visible label (the label is not in the semantics tree); null = none. */
    labelTag: String? = null,
    /** The label's text style; null = `subhead`. An Energie sheet passes its own role (`ET.smallStrong`), as it uses no other text role (#327). */
    labelStyle: androidx.compose.ui.text.TextStyle? = null,
    /** The style of the help, the error and the counter under the field; null = `footnote`. With [labelStyle] an Energie sheet keeps the whole field in its own roles. */
    supportStyle: androidx.compose.ui.text.TextStyle? = null,
    /** The style of the typed value and its placeholder; null = `body`. An Energie sheet passes `ET.text` at the accessibility sizes (C12). */
    valueStyle: androidx.compose.ui.text.TextStyle? = null,
    /** The label's start padding; null = the [look]'s (16). The label stands at the field's edge where a caller says 0 (C12). */
    labelIndent: Dp? = null,
    /** A unit before the value ("$"), muted, not part of the value and never spoken: the field's name has to say the unit. */
    prefix: String? = null,
) {
    val c = Gc.colors
    val focus = LocalFocusManager.current
    val requester = remember { FocusRequester() }
    val interaction = remember { MutableInteractionSource() }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (focusOnStart) requester.requestFocus() }
    LaunchedEffect(focusKey) { if (focusKey > 0) requester.requestFocus() }
    val multi = lines.last > 1
    val secure = secret != Secret.None
    val type = fieldContentType(secret, contentType)
    val colors = gcFieldColors(focused, if (look.surfaceFill) c.surface else c.surface2)
    Column(modifier.fillMaxWidth()) {
        if (showLabel) Text(
            label, style = labelStyle ?: Gc.type.subhead, color = c.ink2,
            modifier = Modifier.padding(start = labelIndent ?: look.labelStart, bottom = look.labelGap).clearAndSetSemantics { if (labelTag != null) testTag = labelTag },
        )
        BasicTextField(
            value = value,
            onValueChange = { v -> onValueChange(if (maxLength != null) FoodText.capCodePoints(v, maxLength) else v) },
            enabled = enabled,
            singleLine = !multi,
            minLines = lines.first,
            maxLines = lines.last,
            textStyle = (valueStyle ?: Gc.type.body).copy(color = if (enabled) c.ink else c.ink3),
            cursorBrush = SolidColor(c.ink),
            visualTransformation = if (secure) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = fieldKeyboard(secret, keyboard, capitalization, ime, multi).withGcIme(),
            keyboardActions = KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Next) }, onDone = { onDone() }),
            interactionSource = interaction,
            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = if (lines.first > 1) 96.dp else 48.dp).focusRequester(requester).onFocusChanged { focused = it.isFocused }.textFocus().semantics {
                contentDescription = a11yLabel ?: label
                if (error != null) error(error)
                // The help under the field is the field's own description for a screen reader (profile.notesHint under "Verder nog").
                if (valueDescription != null) stateDescription = valueDescription else if (help != null) stateDescription = help
                if (type != null) this.contentType = type
            },
            decorationBox = { inner ->
                OutlinedTextFieldDefaults.DecorationBox(
                    value = value, innerTextField = inner, enabled = enabled, singleLine = !multi,
                    visualTransformation = if (secure) PasswordVisualTransformation() else VisualTransformation.None,
                    interactionSource = interaction, isError = error != null,
                    // A placeholder is never spoken as the field's value.
                    placeholder = placeholder?.let { { Text(it, style = valueStyle ?: Gc.type.body, modifier = Modifier.testTag(placeholderTag(it)).clearAndSetSemantics { }) } },
                    prefix = prefix?.let { { Text(it, style = valueStyle ?: Gc.type.body, modifier = Modifier.testTag(prefixTag(it)).clearAndSetSemantics { }) } },
                    suffix = suffix?.let { { Text(it, style = Gc.type.body) } },
                    supportingText = supporting(error, help, fieldCounter(value, maxLength, counterFrom), supportStyle ?: Gc.type.footnote, flush = labelIndent == 0.dp),
                    colors = colors,
                    contentPadding = OutlinedTextFieldDefaults.contentPadding(start = 14.dp, top = 12.dp, end = 14.dp, bottom = 12.dp),
                    container = {
                        val thickness = if (error != null) 2.dp else if (focused) 1.5.dp else 1.dp
                        OutlinedTextFieldDefaults.Container(
                            enabled = enabled, isError = error != null, interactionSource = interaction, colors = colors, shape = Gc.shapes.control,
                            focusedBorderThickness = thickness, unfocusedBorderThickness = thickness,
                        )
                    },
                )
            },
        )
    }
}

/** The tag of a field's placeholder text: its words are not in the semantics (never spoken), so a test finds the drawn placeholder by this tag. */
internal fun placeholderTag(text: String) = "field.placeholder.$text"

/** The tag of a field's prefix: like the placeholder it is not in the semantics. */
internal fun prefixTag(text: String) = "field.prefix.$text"

/**
 * The AutoFill content type this field asks for: the caller's, else the one of a real password. An API key asks for none. Note: Compose
 * itself also infers `ContentType.Password` from the password keyboard of every secure field (CoreTextField semantics, Compose 1.12), so
 * an API key field still carries that inferred type in the tree; this function only guarantees we never ADD one (see the step C1
 * hand-back: the platform inference is an open risk for the "never in the Keychain" rule).
 */
internal fun fieldContentType(secret: Secret, contentType: ContentType?): ContentType? = contentType ?: when (secret) {
    Secret.Password -> ContentType.Password
    Secret.NewPassword -> ContentType.NewPassword
    Secret.ApiKey, Secret.None -> null
}

/**
 * The keyboard of a field: secure entry always gets the password keyboard (no suggestions, no learning), whatever [keyboard] says;
 * autocorrect is off everywhere (names, codes, addresses); a multi-line field keeps the return key for new lines instead of "Next".
 */
internal fun fieldKeyboard(secret: Secret, keyboard: KeyboardType, capitalization: KeyboardCapitalization, ime: ImeAction, multi: Boolean): KeyboardOptions =
    KeyboardOptions(
        capitalization = capitalization,
        autoCorrectEnabled = false,
        keyboardType = if (secret != Secret.None) KeyboardType.Password else keyboard,
        imeAction = if (multi && ime == ImeAction.Next) ImeAction.Default else ime,
    )

/** The "n / max" counter once [counterFrom] characters are typed, counted in code points like the cap (an emoji is one, not two). */
internal fun fieldCounter(value: String, maxLength: Int?, counterFrom: Int?): String? {
    if (maxLength == null || counterFrom == null) return null
    val n = FoodText.codePoints(value)
    return if (n >= counterFrom) "$n / $maxLength" else null
}

/**
 * The text under a field: the error (polite, in ink) AND the help (ink2) under it, as the old FormTextField showed them (the account
 * hint stays readable while a password error is shown), and the counter at the end; null when there is none of them.
 */
@Composable
private fun supporting(error: String?, help: String?, counter: String?, style: androidx.compose.ui.text.TextStyle, flush: Boolean = false): (@Composable () -> Unit)? {
    if (error == null && help == null && counter == null) return null
    return {
        // [flush]: a label at the field's edge (labelIndent 0) has its help there too; Material pads the supporting text 16 in (D6, "Hooguit 24 tekens" stood 16 right of "Naam").
        Row(Modifier.fillMaxWidth().then(if (flush) Modifier.layout { m, c ->
            val shift = 16.dp.roundToPx()
            val p = m.measure(c.copy(maxWidth = c.maxWidth + shift, minWidth = c.maxWidth + shift))
            layout(c.maxWidth, p.height) { p.place(-shift, 0) }
        } else Modifier), horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f)) {
                if (error != null) Text(error, style = style, color = Gc.colors.ink, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                if (help != null) Text(help, style = style, color = Gc.colors.ink2)
            }
            if (counter != null) Text(counter, style = style, color = Gc.colors.ink2, modifier = Modifier.padding(start = Gc.spacing.s8).clearAndSetSemantics { })
        }
    }
}

/**
 * A text field bound to a form's flow. The value is held in `remember` (never `rememberSaveable`) and follows the flow when the form
 * sets it ("" after an attempt, a preset); the flow's own value is read, so a keystroke in flight is never overwritten by a stale emission.
 */
@Composable
fun GcTextField(
    label: String,
    flow: StateFlow<String>,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    error: String? = null,
    help: String? = null,
    placeholder: String? = null,
    suffix: String? = null,
    keyboard: KeyboardType = KeyboardType.Text,
    secret: Secret = Secret.None,
    contentType: ContentType? = null,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.None,
    lines: IntRange = 1..1,
    maxLength: Int? = null,
    counterFrom: Int? = null,
    ime: ImeAction = ImeAction.Next,
    onDone: () -> Unit = {},
    enabled: Boolean = true,
    focusOnStart: Boolean = false,
    showLabel: Boolean = true,
    a11yLabel: String? = null,
    valueDescription: String? = null,
    prefix: String? = null,
) {
    var text by remember { mutableStateOf(flow.value) }
    val seen by flow.collectAsState()
    LaunchedEffect(seen) { if (flow.value != text) text = flow.value }
    GcTextField(
        label, text, { text = it; onChange(it) }, modifier, error, help, placeholder, suffix, keyboard, secret, contentType, capitalization,
        lines, maxLength, counterFrom, ime, onDone, enabled, focusOnStart, showLabel, a11yLabel, valueDescription, prefix = prefix,
    )
}

/** The start padding of the search field's text: 4 pt beside the search glyph (it has its own box), else the field's 14 pt. */
internal fun searchStartPadding(glyph: Boolean): Dp = if (glyph) 4.dp else 14.dp

/**
 * The search field: the same field with a search glyph at the start and a [trailing] slot (a scan button, a "Zoek" verb). The query is
 * submitted on the keyboard's search key (never as you type); the keyboard is dismissed first so results are not half under it.
 * [loading] shows the spinner before the trailing slot; a non-zero [focusKey] asks for focus when it changes. [placeholder] names it, unless
 * the caller gives a [spokenName] (a hint that is shorter on the screen than the field's name).
 */
@Composable
fun GcSearchField(
    flow: StateFlow<String>,
    onChange: (String) -> Unit,
    onSubmit: () -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    loading: Boolean = false,
    focusKey: Int = 0,
    maxLength: Int = FoodText.MAX_QUERY,
    /** The search glyph at the start; off where a long placeholder needs the room (the food add pane). */
    glyph: Boolean = true,
    spokenName: String = placeholder,
) {
    val c = Gc.colors
    val focus = LocalFocusManager.current
    val submit = { focus.clearFocus(); onSubmit() }
    var text by remember { mutableStateOf(flow.value) }
    val seen by flow.collectAsState()
    LaunchedEffect(seen) { if (flow.value != text) text = flow.value }
    val requester = remember { FocusRequester() }
    LaunchedEffect(focusKey) { if (focusKey > 0) requester.requestFocus() }
    val interaction = remember { MutableInteractionSource() }
    var focused by remember { mutableStateOf(false) }
    BasicTextField(
        value = text,
        onValueChange = { v -> val capped = FoodText.capCodePoints(v, maxLength); text = capped; onChange(capped) },
        singleLine = true,
        textStyle = Gc.type.body.copy(color = c.ink),
        cursorBrush = SolidColor(c.ink),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Search, autoCorrectEnabled = false).withGcIme(),
        keyboardActions = KeyboardActions(onSearch = { submit() }),
        interactionSource = interaction,
        // A trailing 44 pt control needs a field of 52 pt around it (4 pt of border room each side).
        modifier = modifier.fillMaxWidth().defaultMinSize(minHeight = if (trailing != null) 52.dp else 44.dp).focusRequester(requester).onFocusChanged { focused = it.isFocused }.textFocus().semantics { contentDescription = spokenName },
        decorationBox = { inner ->
            OutlinedTextFieldDefaults.DecorationBox(
                value = text, innerTextField = inner, enabled = true, singleLine = true, visualTransformation = VisualTransformation.None,
                interactionSource = interaction,
                placeholder = { Text(placeholder, style = Gc.type.body, maxLines = if (Gc.a11y.accessibilitySize) 4 else 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag(placeholderTag(placeholder)).clearAndSetSemantics { }) },
                leadingIcon = if (glyph) { { Icon(GcIcons.Search, contentDescription = null, modifier = Modifier.size(gcIconSize(20.dp))) } } else null,
                trailingIcon = if (loading || trailing != null) {
                    {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (loading) Spinner(Modifier.padding(horizontal = Gc.spacing.s8))
                            trailing?.invoke(this)
                        }
                    }
                } else null,
                colors = gcFieldColors(focused),
                // The glyph has its own box, so 4 pt is enough beside it; without the glyph M3 puts the text at contentPadding.start,
                // which must then be the field's own 14 pt (step-A review: 4 pt left the placeholder against the border).
                contentPadding = OutlinedTextFieldDefaults.contentPadding(start = searchStartPadding(glyph), top = 8.dp, end = 4.dp, bottom = 8.dp),
                container = {
                    val thickness = if (focused) 1.5.dp else 1.dp
                    OutlinedTextFieldDefaults.Container(
                        enabled = true, isError = false, interactionSource = interaction, colors = gcFieldColors(focused), shape = Gc.shapes.control,
                        focusedBorderThickness = thickness, unfocusedBorderThickness = thickness,
                    )
                },
            )
        },
    )
}
