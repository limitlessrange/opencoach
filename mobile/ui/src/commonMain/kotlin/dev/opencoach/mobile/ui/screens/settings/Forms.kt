package dev.opencoach.mobile.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.format.CalendarDate
import dev.opencoach.mobile.format.deviceToday
import dev.opencoach.mobile.format.formatDayShort
import dev.opencoach.mobile.i18n.forms
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.i18n.settingsWords
import dev.opencoach.mobile.i18n.v4
import dev.opencoach.mobile.state.BaseForm
import dev.opencoach.mobile.state.FormError
import dev.opencoach.mobile.state.Slot
import dev.opencoach.mobile.text.FormText
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.LocalNativeNav
import dev.opencoach.mobile.ui.NativeNav
import dev.opencoach.mobile.ui.Page
import dev.opencoach.mobile.ui.components.GcTextField
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.components.Secret
import dev.opencoach.mobile.ui.components.Spinner
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.components.stepper
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.inShape
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.flow.StateFlow

// ADR 0021 R32 / design v4 D52 / week-coach.md section 16: the one form grammar of every settings page that takes input.
// A form page is pushed in the settings sheet: Annuleren (cancellationAction) and Opslaan (confirmationAction) are the
// bar's, drawn by SwiftUI under the native shell and by FormBar under the Compose chrome. The page itself has no button.

/** What an error line needs to be worded: the secrets sentence differs for an admin (R24.8). */
@Stable
class ErrorWords(val admin: Boolean = false, val secretsReason: String? = null)

/**
 * A pushed form page. [form] is registered with the shell's bar while the page is on screen. The first error of the
 * `TOP` slot is the one line at the top of the form; field errors are drawn by [FormTextField] itself.
 */
@Composable
internal fun FormPage(
    title: String,
    form: BaseForm,
    onBack: () -> Unit,
    words: ErrorWords = ErrorWords(),
    confirm: String? = null,
    /** The bar's cancel word when it is not Annuleren (the first-login form: "Uitloggen"). */
    cancel: String? = null,
    /** After a save that popped; defaults to [onBack]. */
    onDone: () -> Unit = onBack,
    /** Drawn behind the content, tied to the content area's corners (below the bar), clipped to it; it does not scroll (the first-login ghost mark). */
    behind: (@Composable BoxScope.() -> Unit)? = null,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    val lang = LocalLang.current
    val native = LocalNativeNav.current
    DisposableEffect(form, native) {
        native?.forms?.register(form)
        onDispose { native?.forms?.unregister(form) }
    }
    val saving by form.saving.collectAsState()
    val canSave by form.canSave.collectAsState()
    val errors by form.errors.collectAsState()
    Column(Modifier.fillMaxSize().imePadding()) {
        if (native == null) FormBar(title, confirm ?: lang.settingsWords.serverSave, onBack, enabled = canSave && !saving, saving = saving, cancel = cancel) { form.save(onDone) }
        val body: @Composable () -> Unit = {
            Page(maxWidth = 580.dp) {
                errors.firstOrNull { it.slot == Slot.TOP }?.let { dev.opencoach.mobile.ui.components.ResultLine(FormText.message(it, lang, words.admin, words.secretsReason), Modifier.padding(horizontal = 16.dp), rule = false) }
                content()
            }
        }
        if (behind == null) body()
        else Box(Modifier.fillMaxSize().clipToBounds()) { behind(); body() }
    }
}

/** A form page whose data could not be read: `settings.loadError` and "Opnieuw", no form and so no Opslaan. */
@Composable
internal fun LoadFailedPage(title: String, onBack: () -> Unit, onRetry: () -> Unit) {
    val lang = LocalLang.current
    Column(Modifier.fillMaxSize()) {
        SubBar(title, onBack)
        Page(maxWidth = 580.dp) {
            Text(lang.plan["settings.loadError"], style = Gc.type.subhead, color = Gc.colors.ink, modifier = Modifier.padding(horizontal = 16.dp).semantics { liveRegion = LiveRegionMode.Assertive })
            dev.opencoach.mobile.ui.components.GcButton(lang.v4.retry, onRetry, kind = dev.opencoach.mobile.ui.components.ActionKind.Secondary)
        }
    }
}

/** Help under a field: footnote ink2. */
@Composable
internal fun FieldHelp(text: String) {
    Text(text, style = Gc.type.footnote, color = Gc.colors.ink2, modifier = Modifier.padding(horizontal = 16.dp))
}

/**
 * A labelled text field bound to a form's flow. Its value is held in `remember` (never `rememberSaveable`) and follows the
 * form when the form sets it ("" after an attempt, a preset). [secret] fields use secure entry (`KeyboardType.Password`
 * turns on iOS secure text entry: bullets, no keyboard learning, no predictive bar) and paste is allowed; [contentType]
 * is only for the real password fields (login, Wachtwoord wijzigen), never for an API key.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun FormTextField(
    label: String,
    flow: StateFlow<String>,
    onChange: (String) -> Unit,
    enabled: Boolean = true,
    error: String? = null,
    keyboard: KeyboardType = KeyboardType.Text,
    secret: Boolean = false,
    contentType: ContentType? = null,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.None,
    ime: ImeAction = ImeAction.Next,
    onDone: () -> Unit = {},
    focusOnStart: Boolean = false,
    placeholder: String? = null,
    help: String? = null,
    suffix: String? = null,
    lines: IntRange = 1..1,
    prefix: String? = null,
    /** The field's spoken name where it has to say more than the visible [label]; null = the label. */
    a11yLabel: String? = null,
) {
    // The shared field (R19): Material's outlined decoration over the same BasicTextField, so editing is unchanged. A secret is secure
    // entry; the AutoFill content type is only what the caller names (login, Wachtwoord wijzigen), never for an API key.
    GcTextField(
        label, flow, onChange, error = error, help = help, placeholder = placeholder, suffix = suffix, keyboard = keyboard,
        secret = if (secret) Secret.ApiKey else Secret.None, contentType = contentType, capitalization = capitalization, lines = lines,
        ime = ime, onDone = onDone, enabled = enabled, focusOnStart = focusOnStart, prefix = prefix, a11yLabel = a11yLabel,
    )
}

/** The error of one slot of [form], worded. */
@Composable
internal fun BaseForm.errorText(slot: Slot, words: ErrorWords = ErrorWords()): String? {
    val lang = LocalLang.current
    val all by errors.collectAsState()
    return all.firstOrNull { it.slot == slot }?.let { e: FormError -> FormText.message(e, lang, words.admin, words.secretsReason) }
}

/** A footnote under a group (ink2). */
@Composable
internal fun GroupNote(text: String, polite: Boolean = false, modifier: Modifier = Modifier) {
    dev.opencoach.mobile.ui.components.BreakText(
        text, style = Gc.type.footnote, color = Gc.colors.ink2,
        modifier = modifier.padding(horizontal = dev.opencoach.mobile.ui.components.underGroupInset()).padding(top = 8.dp).then(if (polite) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier),
    )
}

// ---- Native confirmation (D52): title = the consequence sentence, destructive button = the verb, Annuleren ----

/** A pending question of [Confirmer]. */
class Ask(val title: String, val verb: String, val message: String?, val run: () -> Unit, val cancel: String? = null)

/**
 * Asks before a destructive action. Under the SwiftUI shell this is a native `confirmationDialog`; under the Compose
 * chrome (JVM snapshots, `-composeChrome`) the page draws [ConfirmCard] where it called [ask].
 */
class Confirmer(private val native: NativeNav?) {
    var pending by mutableStateOf<Ask?>(null)

    /** [message] names the consequence when the [title] names the item ("Werk verwijderen?"). */
    fun ask(title: String, verb: String, message: String? = null, cancel: String? = null, run: () -> Unit) {
        val nativeConfirm = native?.confirm
        // [cancel] names the stay-here button of the Compose card (the native dialog has its own word for it); null = Annuleren.
        if (nativeConfirm != null) nativeConfirm(title, verb, message, run) else pending = Ask(title, verb, message, run, cancel)
    }
}

@Composable
internal fun rememberConfirmer(): Confirmer {
    val native = LocalNativeNav.current
    return remember(native) { Confirmer(native) }
}

internal const val CONFIRM_CANCEL_TAG = "confirm-cancel"
internal const val CONFIRM_VERB_TAG = "confirm-verb"

/** The Compose chrome's stand-in for the native dialog: the sentence, Annuleren first, the verb as an outline control. */
@Composable
internal fun ConfirmCard(confirmer: Confirmer) {
    val ask = confirmer.pending ?: return
    val c = Gc.colors
    Column(Modifier.fillMaxWidth().clip(Gc.shapes.panel).background(c.surface).padding(Gc.spacing.panel), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(ask.title, style = Gc.type.subhead, color = c.ink, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        ask.message?.let { Text(it, style = Gc.type.footnote, color = c.ink2) }
        ConfirmActions(ask.verb, onCancel = { confirmer.pending = null }, onVerb = { confirmer.pending = null; ask.run() }, cancelLabel = ask.cancel)
    }
}

/** A card's controls look off while [enabled] is false: labels `ink3`, the verb's border `hair`; [on] otherwise. */
internal fun <T> confirmLabelColor(enabled: Boolean, on: T, off: T): T = if (enabled) on else off

/**
 * Annuleren first, then the verb as an outline control. At accessibility sizes the two stand under each other at full width (a Row squeezed the
 * verb to one letter). [enabled] = false (a save runs) makes both do nothing and look off.
 */
@Composable
internal fun ConfirmActions(verb: String, onCancel: () -> Unit, onVerb: () -> Unit, enabled: Boolean = true, cancelLabel: String? = null) {
    val c = Gc.colors
    val stacked = Gc.a11y.accessibilitySize
    val cancel: @Composable (Modifier) -> Unit = { m ->
        Box(m.heightIn(min = 44.dp).gcClickable(role = Role.Button, enabled = enabled, onClick = onCancel).testTag(CONFIRM_CANCEL_TAG), contentAlignment = Alignment.CenterStart) {
            // The plain word of the pair is no larger than the verb in its shape beside or under it ("Annuleren" at 53 above "Verwijderen" at 40).
            Text(cancelLabel ?: LocalLang.current.v4.cancel, style = Gc.type.body.inShape(), color = confirmLabelColor(enabled, c.ink, c.ink3))
        }
    }
    val verbBox: @Composable (Modifier) -> Unit = { m ->
        dev.opencoach.mobile.ui.components.GcButton(verb, onVerb, m.testTag(CONFIRM_VERB_TAG), kind = dev.opencoach.mobile.ui.components.ActionKind.Secondary, enabled = enabled)
    }
    if (stacked) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        cancel(Modifier.fillMaxWidth())
        verbBox(Modifier.fillMaxWidth())
    } else Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        cancel(Modifier)
        verbBox(Modifier)
    }
}

// ---- The date row (Verloopdatum): the native UIDatePicker under the SwiftUI shell, a plain stepper elsewhere ----

/** The days a date picker offers, both ends included (ISO dates); null on [DatePicker] = no bounds. */
data class DateBounds(val min: String, val max: String) {
    companion object {
        /** A manual entry's date (ADR 0033 §5.3, §5.5, A10): today and the 31 days before. */
        fun manual(today: String): DateBounds? = CalendarDate.parse(today)?.let { DateBounds(it.plusDays(-31).toString(), today) }
    }
}

/** Draws the picker of one ISO date `(value, onChange, label, bounds)`. */
typealias DatePicker = @Composable (String, (String) -> Unit, String, DateBounds?) -> Unit

/** The iOS shell provides UIDatePicker through UIKit interop; elsewhere a plain stepper. */
val LocalDatePicker = compositionLocalOf<DatePicker> { { v, change, label, bounds -> StepperDate(v, change, label, bounds) } }

/** Draws the picker of one time of day "HH:mm" `(value, onChange, label)` (ADR 0034 section 18). */
typealias TimePicker = @Composable (String, (String) -> Unit, String) -> Unit

/** The iOS shell provides UIDatePicker in time mode; null = off iOS, where the typed field stays. */
val LocalTimePicker = compositionLocalOf<TimePicker?> { null }

/** Whether a native picker's value stands at the end of its room (beside a row's label) or, as under a label, at the start. */
internal val LocalPickerAtEnd = compositionLocalOf { false }

/** The stepper never steps past [bounds] (A10): its ‹ or › goes quiet (ink3, no action) at an end. */
@Composable
internal fun StepperDate(value: String, onChange: (String) -> Unit, label: String, bounds: DateBounds? = null) {
    val c = Gc.colors
    val lang = LocalLang.current
    val date = CalendarDate.parse(value)
    val back = date?.plusDays(-1)?.toString()?.takeIf { bounds == null || it >= bounds.min }
    val on = date?.plusDays(1)?.toString()?.takeIf { bounds == null || it <= bounds.max }
    // #89: one adjustable control for VoiceOver (a day back or on; the bounds are the ends of the range); ‹ and › stay tap targets.
    val current = if (back == null) 0f else if (on == null) 2f else 1f
    val oneControl = Modifier.stepper(label, dateWords(value, lang), current, 0f..2f, 1f, { direction -> if (direction < 0) back?.let(onChange) else on?.let(onChange) })
    Row(oneControl, verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size44().gcClickable(role = Role.Button, enabled = back != null, shape = Gc.shapes.control) { back?.let(onChange) }.semantics { contentDescription = "$label −" }.testTag(DATE_BACK_TAG),
            contentAlignment = Alignment.Center,
        ) { Text("‹", style = Gc.type.title3, color = if (back != null) c.ink else c.ink3) }
        // The date takes only the room the two steps leave: beside a date that wraps the › fell off at 320 (14f).
        Text(dateWords(value, lang), style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.weight(1f, fill = false).padding(horizontal = 4.dp))
        Box(
            Modifier.size44().gcClickable(role = Role.Button, enabled = on != null, shape = Gc.shapes.control) { on?.let(onChange) }.semantics { contentDescription = "$label +" }.testTag(DATE_ON_TAG),
            contentAlignment = Alignment.Center,
        ) { Text("›", style = Gc.type.title3, color = if (on != null) c.ink else c.ink3) }
    }
}

/** Test tags of the stepper's two steps. */
internal const val DATE_BACK_TAG = "date.back"
internal const val DATE_ON_TAG = "date.on"

private fun Modifier.size44(): Modifier = this.size(44.dp)

/** "12 feb 2027". */
internal fun dateWords(iso: String, lang: dev.opencoach.mobile.i18n.Lang): String = "${formatDayShort(iso, lang)} ${iso.take(4)}"

/**
 * "Verloopdatum  —": a row that sets a date when tapped (90 days on) and then shows the date picker and "Verwijderen".
 * [value] is an ISO date or null. Inside a Panel.
 */
@Composable
internal fun DateRow(label: String, value: String?, enabled: Boolean, onChange: (String?) -> Unit) {
    val lang = LocalLang.current
    val picker = LocalDatePicker.current
    val rowModifier = Modifier.fillMaxWidth().heightIn(min = Gc.spacing.row).then(
        if (value == null && enabled) Modifier.gcClickable(role = Role.Button) { onChange(CalendarDate.parse(deviceToday())?.plusDays(90)?.toString()) } else Modifier,
    ).padding(horizontal = Gc.spacing.panel)
    val trailing: @Composable () -> Unit = {
        if (value == null) Text("—", style = Gc.type.subheadRegular, color = Gc.colors.ink2) else picker(value, { onChange(it) }, label, null)
    }
    if (Gc.a11y.accessibilitySize) {
        // A12: at an accessibility size the label keeps the whole width (never broken mid-word) and the value sits under it.
        Column(rowModifier.padding(vertical = Gc.spacing.s8)) {
            Text(label, style = Gc.type.subhead, color = Gc.colors.ink)
            trailing()
        }
    } else {
        Row(rowModifier, verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = Gc.type.body, color = Gc.colors.ink, modifier = Modifier.weight(1f))
            androidx.compose.runtime.CompositionLocalProvider(LocalPickerAtEnd provides true) { trailing() }
        }
    }
    if (value != null) {
        Hairline(Modifier.padding(horizontal = Gc.spacing.panel))
        // The verb is flush (design pass S6): its label lines up with the row label above at the panel's inset.
        Box(Modifier.padding(horizontal = Gc.spacing.panel)) { dev.opencoach.mobile.ui.components.GcButton(lang.plan["feed.remove"], { onChange(null) }, enabled = enabled, destructive = true) }
    }
}

/** The word on a form's confirming bar item while saving is not needed in Compose: [FormBar] draws a spinner. */
internal val SAVING_KEY = "form.saving"
internal fun savingWord(lang: dev.opencoach.mobile.i18n.Lang) = lang.forms[SAVING_KEY]
