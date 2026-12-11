package dev.garmincoach.mobile.ui.platform

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.text.input.PlatformImeOptions
import platform.UIKit.UIWritingToolsBehaviorNone

/** `PlatformImeOptions { writingToolsBehavior(...) }` of Compose Multiplatform 1.12.2 (ui-text iosMain, PlatformImeOptions.ios.kt). */
@OptIn(ExperimentalComposeUiApi::class)
internal actual val GcImeOptions: PlatformImeOptions? = PlatformImeOptions {
    writingToolsBehavior(UIWritingToolsBehaviorNone)
}
