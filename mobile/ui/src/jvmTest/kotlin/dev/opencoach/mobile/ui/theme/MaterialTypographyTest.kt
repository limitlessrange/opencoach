package dev.opencoach.mobile.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * R18: Material's type scale is built from the scaled [GcType] roles, so Dynamic Type reaches every Material component (`GcTheme` forces
 * `fontScale = 1`; a slot copied from Material's own sizes would ignore the text size). Fails when any of the 15 slots is not derived
 * from a GcType role at AX5 (e.g. a stock `Typography()` slot), or when a display slot keeps growing past AX3.
 */
class MaterialTypographyTest {
    private fun type(a11y: PlatformA11y, ipad: Boolean = false) =
        gcType(FontFamily.SansSerif, FontFamily.Monospace, a11y, ipad, FontFamily.Serif to FontFamily.Cursive)

    private fun slots(t: Typography): Map<String, TextStyle> = mapOf(
        "displayLarge" to t.displayLarge, "displayMedium" to t.displayMedium, "displaySmall" to t.displaySmall,
        "headlineLarge" to t.headlineLarge, "headlineMedium" to t.headlineMedium, "headlineSmall" to t.headlineSmall,
        "titleLarge" to t.titleLarge, "titleMedium" to t.titleMedium, "titleSmall" to t.titleSmall,
        "bodyLarge" to t.bodyLarge, "bodyMedium" to t.bodyMedium, "bodySmall" to t.bodySmall,
        "labelLarge" to t.labelLarge, "labelMedium" to t.labelMedium, "labelSmall" to t.labelSmall,
    )

    private fun expected(g: GcType): Map<String, TextStyle> = mapOf(
        "displayLarge" to g.verdict, "displayMedium" to g.verdict, "displaySmall" to g.verdict,
        "headlineLarge" to g.lede, "headlineMedium" to g.lede, "headlineSmall" to g.lede,
        "titleLarge" to g.takeaway, "titleMedium" to g.takeaway, "titleSmall" to g.subhead,
        "bodyLarge" to g.body, "bodyMedium" to g.subheadRegular, "bodySmall" to g.footnote,
        "labelLarge" to g.button, "labelMedium" to g.footnoteStrong, "labelSmall" to g.caption,
    )

    @Test
    fun `all fifteen Material slots are the scaled GcType roles at AX5`() {
        listOf(false, true).forEach { ipad ->
            val ax5 = type(PlatformA11y.Ax5, ipad)
            val actual = slots(gcMaterialTypography(ax5))
            assertEquals(15, actual.size)
            expected(ax5).forEach { (slot, style) -> assertEquals(style, actual.getValue(slot), "$slot (iPad=$ipad) is not derived from its GcType role") }
        }
    }

    @Test
    fun `no Material slot stays at its default size at AX5`() {
        val normal = slots(gcMaterialTypography(type(PlatformA11y())))
        val ax5 = slots(gcMaterialTypography(type(PlatformA11y.Ax5)))
        val stock = slots(Typography())
        ax5.forEach { (slot, style) ->
            assertTrue(style.fontSize.value > normal.getValue(slot).fontSize.value, "$slot is ${style.fontSize} at AX5 and ${normal.getValue(slot).fontSize} at the default size")
            // Display and headline slots are the verdict and lede, capped at AX3; the rest must clear Material's stock size.
            if (!slot.startsWith("display") && !slot.startsWith("headline")) {
                assertTrue(style.fontSize.value > stock.getValue(slot).fontSize.value, "$slot at AX5 (${style.fontSize}) is not above Material's stock ${stock.getValue(slot).fontSize}")
            }
        }
    }

    @Test
    fun `only the button and caption slots stop growing past AX3, the bold title and label slots grow as far as their plain twins`() {
        val ax3 = slots(gcMaterialTypography(type(PlatformA11y.Ax3)))
        val ax5 = slots(gcMaterialTypography(type(PlatformA11y.Ax5)))
        // #327 (before it: design pass S2, "the label slots stop at AX3"): `labelLarge` is `button` and `labelSmall` is `caption`, the named
        // exceptions; `titleSmall` is `subhead` and `labelMedium` is `footnoteStrong`, which grow with `subheadRegular` and `footnote`.
        listOf("labelLarge", "labelSmall").forEach {
            assertEquals(ax3.getValue(it).fontSize, ax5.getValue(it).fontSize, "$it must not grow from AX3 to AX5")
        }
        listOf("titleLarge", "titleMedium", "titleSmall", "bodyLarge", "bodyMedium", "bodySmall", "labelMedium").forEach {
            assertTrue(ax5.getValue(it).fontSize.value > ax3.getValue(it).fontSize.value, "$it keeps growing to AX5")
        }
        assertEquals(ax5.getValue("bodyMedium").fontSize, ax5.getValue("titleSmall").fontSize, "titleSmall is as large as its plain twin bodyMedium at AX5")
        assertEquals(ax5.getValue("bodySmall").fontSize, ax5.getValue("labelMedium").fontSize, "labelMedium is as large as its plain twin bodySmall at AX5")
    }

    /** #82: the head slots (the verdict and lede) grow on past AX3 to the size of `body`, and no further than it. */
    @Test
    fun `head slots grow on past AX3 to the size of body`() {
        val ax3 = slots(gcMaterialTypography(type(PlatformA11y.Ax3)))
        val ax5t = type(PlatformA11y.Ax5)
        val ax5 = slots(gcMaterialTypography(ax5t))
        listOf("displayLarge", "displayMedium", "displaySmall", "headlineLarge", "headlineMedium", "headlineSmall").forEach {
            assertTrue(ax5.getValue(it).fontSize.value > ax3.getValue(it).fontSize.value, "$it grows past AX3 to meet body")
            assertEquals(ax5t.body.fontSize.value, ax5.getValue(it).fontSize.value, 0.01f, "$it stops at the size of body at AX5")
        }
    }

    /** #82: every head role is at least `body`, `energyHead` at least `energyText`, at every size and on both devices. */
    @Test
    fun `a head is never smaller than body at any text size`() {
        val sizes = listOf("default" to PlatformA11y(), "AX1" to PlatformA11y.Ax1, "AX3" to PlatformA11y.Ax3, "AX5" to PlatformA11y.Ax5) +
            (1..10).map { i -> "t=${i / 10f}" to between(i / 10f) }
        listOf(false, true).forEach { ipad ->
            sizes.forEach { (name, a11y) ->
                val g = type(a11y, ipad)
                mapOf(
                    "verdict" to g.verdict, "verdictAct" to g.verdictAct, "lede" to g.lede, "ledeTail" to g.ledeTail, "ledeNarrow" to g.ledeNarrow,
                    "ledeNarrowTail" to g.ledeNarrowTail, "answerWord" to g.answerWord, "largeTitle" to g.largeTitle, "call" to g.call, "title3" to g.title3,
                ).forEach { (h, hs) ->
                    assertTrue(hs.fontSize.value >= g.body.fontSize.value - 0.01f, "$name (iPad=$ipad): $h ${hs.fontSize} is smaller than body ${g.body.fontSize}")
                }
                assertTrue(g.energyHead.fontSize.value >= g.energyText.fontSize.value, "$name (iPad=$ipad): energyHead ${g.energyHead.fontSize} is smaller than energyText ${g.energyText.fontSize}")
            }
        }
    }

    /** A content size between the default (t = 0) and AX5 (t = 1), each text style on its own curve. */
    private fun between(t: Float) = PlatformA11y(accessibilitySize = t > 0.4f, scale = { key -> 1f + t * (PlatformA11y.Ax5.scale(key) - 1f) })

    /**
     * Design pass S2 (lead ruling): at every text size the headline roles (the verdict, the lede, a readout's value) are at least as large
     * as every label role (the eyebrow / section header `subhead`, `footnoteStrong`, `caption`, the `button` of an aside link), on the
     * phone and on the iPad. Before the caps the AX5 eyebrow (49 pt) and the "Je week ›" aside (53 pt) outgrew the 47 pt headline.
     */
    @Test
    fun `the headline is never smaller than a label at any text size`() {
        val sizes = listOf("default" to PlatformA11y(), "AX3" to PlatformA11y.Ax3, "AX5" to PlatformA11y.Ax5) +
            (1..10).map { i -> "t=${i / 10f}" to between(i / 10f) }
        listOf(false, true).forEach { ipad ->
            sizes.forEach { (name, a11y) ->
                val g = type(a11y, ipad)
                val headlines = mapOf("verdict" to g.verdict, "lede" to g.lede, "stat" to g.stat)
                val labels = mapOf("subhead" to g.subhead, "footnoteStrong" to g.footnoteStrong, "caption" to g.caption, "button" to g.button)
                headlines.forEach { (h, hs) ->
                    labels.forEach { (l, ls) ->
                        assertTrue(hs.fontSize.value >= ls.fontSize.value, "$name (iPad=$ipad): $h ${hs.fontSize} is smaller than the label $l ${ls.fontSize}")
                    }
                }
            }
        }
    }
}
