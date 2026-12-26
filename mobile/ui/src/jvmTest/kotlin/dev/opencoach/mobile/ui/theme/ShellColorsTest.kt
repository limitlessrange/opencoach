package dev.opencoach.mobile.ui.theme

import androidx.compose.ui.graphics.toArgb
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * #92 (p1-app-rulings): the shell (bars, first frame, native lists, tint) takes its colours from the same four palettes as the page, so
 * dark, Increase Contrast and "Grote letters en veel contrast" give no seam between bar and page. The table is the ruling's.
 */
class ShellColorsTest {
    private fun argb(c: androidx.compose.ui.graphics.Color) = c.toArgb().toLong() and 0xFFFFFFFFL

    private val combos = listOf(false to false, true to false, false to true, true to true)

    @Test
    fun `the shell canvas is the bg of the four palettes`() {
        combos.forEach { (dark, ic) -> assertEquals(argb(GcColors.of(dark, ic).bg), shellBgArgb(dark, ic), "dark=$dark highContrast=$ic") }
    }

    @Test
    fun `the shell canvas has the four values of the ruling`() {
        assertEquals(0xFFF2F5F8L, shellBgArgb(dark = false, highContrast = false))
        assertEquals(0xFF0B0E14L, shellBgArgb(dark = true, highContrast = false))
        assertEquals(0xFFEBEFF4L, shellBgArgb(dark = false, highContrast = true))
        assertEquals(0xFF000000L, shellBgArgb(dark = true, highContrast = true))
    }

    @Test
    fun `the shell panel is the surface of the four palettes`() {
        combos.forEach { (dark, ic) -> assertEquals(argb(GcColors.of(dark, ic).surface), shellSurfaceArgb(dark, ic), "dark=$dark highContrast=$ic") }
        assertEquals(0xFFFFFFFFL, shellSurfaceArgb(dark = false, highContrast = false))
        assertEquals(0xFF131822L, shellSurfaceArgb(dark = true, highContrast = false))
        assertEquals(0xFFFFFFFFL, shellSurfaceArgb(dark = false, highContrast = true))
        assertEquals(0xFF0E1219L, shellSurfaceArgb(dark = true, highContrast = true))
    }

    @Test
    fun `no shell colour has its hex in Swift and the shell tint never reads the asset`() {
        val swift = java.io.File("../iosApp/OpenCoach").walkTopDown().filter { it.extension == "swift" }.toList()
        assertTrue(swift.size > 3, "the Swift sources were found: ${swift.size}")
        swift.forEach { f ->
            val text = f.readText()
            assertFalse(Regex("""UIColor\(red: 0x""").containsMatchIn(text), "${f.name} holds a hex colour: the values live in Colors.kt")
            assertFalse(text.contains("stoneBg"), "${f.name} still uses stoneBg: shellBg(largeText:) follows the app's large-text switch")
            assertFalse(text.contains("Color(\"AccentColor\")"), "${f.name} tints from the asset, which does not know the app's own switch: bus.tint")
        }
    }

    @Test
    fun `the Volt tint has the four values of the ruling`() {
        assertEquals(0xFF3D5C00L, accentTextArgb(AccentTheme.Volt, dark = false, highContrast = false))
        assertEquals(0xFFCBFF33L, accentTextArgb(AccentTheme.Volt, dark = true, highContrast = false))
        assertEquals(0xFF273A00L, accentTextArgb(AccentTheme.Volt, dark = false, highContrast = true))
        assertEquals(0xFFD6FF5CL, accentTextArgb(AccentTheme.Volt, dark = true, highContrast = true))
    }
}
