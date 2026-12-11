package dev.garmincoach.mobile.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.union
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * ADR 0024 §4.1 (step-B review must-fix): the bottom clearance of a native screen never includes the keyboard, because the
 * screen root's `imePadding` already shrinks the viewport by it. Insets as iOS reports them on an iPhone 17: the tab bar and home
 * indicator 83 pt, the keyboard 336 pt from the screen's foot (`safeDrawing` = their union, the larger per side). Part of `jvmTest`.
 */
class KeyboardClearanceTest {
    private val density = Density(3f)
    private val bars = WindowInsets(bottom = 83.dp)

    @Test
    fun `without a keyboard the clearance is the tab bar and 16`() {
        assertEquals(99f, bottomClearance(bars.union(WindowInsets(bottom = 0.dp)), WindowInsets(bottom = 0.dp), density).value, 0.5f)
    }

    @Test
    fun `with the keyboard up the clearance leaves the keyboard out`() {
        val ime = WindowInsets(bottom = 336.dp)
        assertEquals(16f, bottomClearance(bars.union(ime), ime, density).value, 0.5f)
    }

    @Test
    fun `a small overlap of a centred iPad sheet leaves only what the keyboard does not cover`() {
        // A form sheet whose foot the keyboard overlaps by 20 pt, above a 34 pt home indicator area: 14 pt stay, plus 16.
        val ime = WindowInsets(bottom = 20.dp)
        assertEquals(30f, bottomClearance(WindowInsets(bottom = 34.dp).union(ime), ime, density).value, 0.5f)
    }
}
