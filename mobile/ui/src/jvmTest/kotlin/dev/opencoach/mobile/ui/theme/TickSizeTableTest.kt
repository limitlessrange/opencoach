package dev.opencoach.mobile.ui.theme

import androidx.compose.ui.text.font.FontFamily
import dev.opencoach.mobile.text.TickSize
import kotlin.test.Test
import kotlin.test.assertEquals

/** #81: the ruling's table, from the real type roles: the tick beside a footnote and a subheadline at AX1, AX3 and AX5 (AX2 and AX4 lie between). */
class TickSizeTableTest {
    private fun type(a11y: PlatformA11y) = gcType(FontFamily.SansSerif, FontFamily.Monospace, a11y, false, FontFamily.Serif to FontFamily.Cursive)

    @Test
    fun `the tick beside a footnote is 21 30 and 40 at AX1 AX3 and AX5`() {
        val sizes = listOf(PlatformA11y.Ax1, PlatformA11y.Ax3, PlatformA11y.Ax5).map { TickSize.points(type(it).footnote.fontSize.value, true) }
        assertEquals(listOf(21, 30, 40), sizes)
    }

    @Test
    fun `the tick beside a subheadline is 23 33 and 44 at AX1 AX3 and AX5`() {
        val sizes = listOf(PlatformA11y.Ax1, PlatformA11y.Ax3, PlatformA11y.Ax5).map { TickSize.points(type(it).subheadRegular.fontSize.value, true) }
        assertEquals(listOf(23, 33, 44), sizes)
    }

    @Test
    fun `at the normal size the tick is 12 beside any role`() {
        val t = type(PlatformA11y())
        assertEquals(12, TickSize.points(t.footnote.fontSize.value, false))
        assertEquals(12, TickSize.points(t.subheadRegular.fontSize.value, false))
    }
}
