package dev.garmincoach.mobile.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable

/** iOS text styles the type roles follow (system.md §5); each scales with Dynamic Type on its own curve. */
enum class TextStyleKey { LargeTitle, Title1, Title2, Headline, Body, Subheadline, Footnote, Caption1, Caption2 }

/**
 * The platform's accessibility settings, read live: Dynamic Type (per text style, as UIFontMetrics scales it),
 * Reduce Motion, Increase Contrast. `accessibilitySize` = an AX1+ content size category (layouts reflow, §5).
 */
@Immutable
data class PlatformA11y(
    val reduceMotion: Boolean = false,
    val increaseContrast: Boolean = false,
    val accessibilitySize: Boolean = false,
    /** Bold Text (v4 §8): Archivo 400 → 600, 640 → 760. */
    val boldText: Boolean = false,
    /** Reduce Transparency (v4 §8): everything we draw is opaque already; observed so chrome can follow. */
    val reduceTransparency: Boolean = false,
    /** The multiplier for a text style at the current content size; 1 at the default "Large". */
    val scale: (TextStyleKey) -> Float = { 1f },
) {
    /**
     * "Grote letters en veel contrast" (ADR 0034 section 1.5): at least the AX1 Dynamic Type sizes (the system's own scale wins where it is
     * larger), the Increase Contrast colours whatever the system says, and the accessibility-size layout rules. Tokens only, never new layouts.
     */
    fun withLargeText(): PlatformA11y = copy(
        accessibilitySize = true,
        increaseContrast = true,
        scale = { key -> maxOf(scale(key), Ax1.scale(key)) },
    )

    companion object {
        /**
         * The accessibility size AX1 from Apple's table (body 17 → 28, largeTitle 34 → 44, title1 28 → 38, title2 22 → 34, subheadline 15 → 25,
         * footnote 13 → 23, caption1 12 → 22, caption2 11 → 20): the floor of "Grote letters en veel contrast".
         */
        val Ax1 = PlatformA11y(
            accessibilitySize = true,
            scale = { key ->
                when (key) {
                    TextStyleKey.LargeTitle -> 44f / 34f
                    TextStyleKey.Title1 -> 38f / 28f
                    TextStyleKey.Title2 -> 34f / 22f
                    TextStyleKey.Headline, TextStyleKey.Body -> 28f / 17f
                    TextStyleKey.Subheadline -> 25f / 15f
                    TextStyleKey.Footnote -> 23f / 13f
                    TextStyleKey.Caption1 -> 22f / 12f
                    TextStyleKey.Caption2 -> 20f / 11f
                }
            },
        )

        /**
         * The accessibility size AX3 as the design mock uses it (system.md §5 "@AX3" column: body 17 → 40,
         * largeTitle 32 → 46, title1 28 → 48 …), for snapshots off the device. On iOS the real values come from UIFontMetrics.
         */
        val Ax3 = PlatformA11y(
            accessibilitySize = true,
            scale = { key ->
                when (key) {
                    TextStyleKey.LargeTitle -> 46f / 32f
                    TextStyleKey.Title1 -> 48f / 28f
                    TextStyleKey.Title2 -> 40f / 22f
                    TextStyleKey.Headline, TextStyleKey.Body -> 40f / 17f
                    TextStyleKey.Subheadline -> 37f / 15f
                    TextStyleKey.Footnote -> 33f / 13f
                    TextStyleKey.Caption1, TextStyleKey.Caption2 -> 2.5f
                }
            },
        )

        /**
         * The accessibility size AX5 (the largest) from Apple's table (body 17 → 53, largeTitle 34 → 60, title1 28 → 58, title2 22 → 56,
         * subheadline 15 → 49, footnote 13 → 44, caption1 12 → 43, caption2 11 → 40), for snapshots and tests off the device.
         */
        val Ax5 = PlatformA11y(
            accessibilitySize = true,
            scale = { key ->
                when (key) {
                    TextStyleKey.LargeTitle -> 60f / 34f
                    TextStyleKey.Title1 -> 58f / 28f
                    TextStyleKey.Title2 -> 56f / 22f
                    TextStyleKey.Headline, TextStyleKey.Body -> 53f / 17f
                    TextStyleKey.Subheadline -> 49f / 15f
                    TextStyleKey.Footnote -> 44f / 13f
                    TextStyleKey.Caption1 -> 43f / 12f
                    TextStyleKey.Caption2 -> 40f / 11f
                }
            },
        )
    }
}

/** Live accessibility settings; recomposes when the user changes them while the app runs. */
@Composable
expect fun rememberPlatformA11y(): PlatformA11y
