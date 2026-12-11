package dev.garmincoach.mobile.ui.platform

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.PlatformImeOptions

/**
 * The platform part of every text field's keyboard options. iOS: Apple Intelligence Writing Tools off (its floating pen button took
 * the place of the keyboard on the owner's iPhone); every other trait (keyboard type, return key, capitalization) stays what the
 * field's own [KeyboardOptions] say, because the iOS options only override what is set explicitly. JVM: none.
 */
internal expect val GcImeOptions: PlatformImeOptions?

/** [this] with the app's platform IME options; the one place a field's keyboard options get them. */
internal fun KeyboardOptions.withGcIme(): KeyboardOptions = copy(platformImeOptions = GcImeOptions)
