package dev.opencoach.mobile.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType

/**
 * The one code field of the second step (ADR 0049 section 3.6, #47): the login step, the code under the password of Wachtwoord wijzigen, Je gegevens
 * downloaden and Account verwijderen, and Tweede stap. [value] is the raw text, kept by the caller in memory only; [SecondCode.normalize] is what is sent.
 *
 * A code of the phone ([recovery] false): number keyboard and the one-time-code AutoFill type, so iOS offers the code of the password app or a message.
 * A recovery code ([recovery] true): a text keyboard in capitals, no AutoFill. Never secure entry (a six-digit code cannot be read as a bullet row on a
 * small screen, and secure entry turns the one-time-code suggestion off), no correction, never learned by the keyboard.
 * [error] is the wrong-code line (polite); the caller empties [value] after every attempt, so the field is empty and focused again: pass [focusKey] up by one for that.
 */
@Composable
fun CodeField(
    value: String,
    onValue: (String) -> Unit,
    error: String?,
    label: String,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    recovery: Boolean = false,
    focusOnStart: Boolean = false,
    focusKey: Int = 0,
    ime: ImeAction = ImeAction.Done,
    onDone: () -> Unit = {},
    help: String? = null,
    look: FieldLook = FieldLook.Standard,
    labelTag: String? = null,
) {
    GcTextField(
        label, value, onValue, modifier, error = error, help = help, look = look, labelTag = labelTag,
        keyboard = if (recovery) KeyboardType.Text else KeyboardType.Number,
        contentType = if (recovery) null else ContentType.SmsOtpCode,
        capitalization = if (recovery) KeyboardCapitalization.Characters else KeyboardCapitalization.None,
        maxLength = if (recovery) RECOVERY_INPUT_MAX else PHONE_INPUT_MAX,
        ime = ime, onDone = onDone, enabled = enabled, focusOnStart = focusOnStart, focusKey = focusKey,
    )
}

/** Room for a code typed the way it is shown: `XXXX-XXXX-XXXX-XXXX` (19), and a phone code with a space in the middle (7); a little more for a paste. */
private const val RECOVERY_INPUT_MAX = 24
private const val PHONE_INPUT_MAX = 12
