package dev.garmincoach.mobile.ui.theme

import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/**
 * V5-3 Step 3 (docs/design/v5/v5-3-floodlight-cobalt.md §2.4, §4.4): the data tones of each of the four sets, pinned by value, and the
 * metric to tone mapping (sleep, body battery, weight = cobalt; HRV = cyan; resting HR, load, food = lime). The expected hex values are read from
 * `python3 -I tools/palette/check.py --kotlin`, never from Colors.kt.
 */
class V53DataColorsTest {
    private fun c(rgb: Int) = Color(0xFF000000.toInt() or rgb)

    private fun GcColors.lines() = listOf(sleep, hrv, rhr, bb, load, food, weight)
    private fun GcColors.tints() = listOf(sleepTint, hrvTint, rhrTint, bbTint, loadTint, foodTint, weightTint)

    private fun check(set: GcColors, lines: List<Int>, tints: List<Int>) {
        assertEquals(lines.map(::c), set.lines())
        assertEquals(tints.map(::c), set.tints())
    }

    // order: sleep, hrv, rhr, bb, load, food, weight
    @Test
    fun `dark data tones are cobalt cyan and lime`() = check(
        GcColors.Dark,
        listOf(0x7099FF, 0x23D4D4, 0x96DC2C, 0x7099FF, 0x96DC2C, 0x96DC2C, 0x7099FF),
        listOf(0x1D263B, 0x172F35, 0x223121, 0x1D263B, 0x223121, 0x223121, 0x1D263B),
    )

    @Test
    fun `light data tones are cobalt cyan and lime`() = check(
        GcColors.Light,
        listOf(0x194BCE, 0x077A87, 0x4C7C00, 0x194BCE, 0x4C7C00, 0x4C7C00, 0x194BCE),
        listOf(0xEEF3FD, 0xF0F5F6, 0xF2F6EF, 0xEEF3FD, 0xF2F6EF, 0xF2F6EF, 0xEEF3FD),
    )

    @Test
    fun `dark IC data tones are cobalt cyan and lime`() = check(
        GcColors.DarkIc,
        listOf(0x87B1FD, 0x2AC3BB, 0x96DC2C, 0x87B1FD, 0x96DC2C, 0x96DC2C, 0x87B1FD),
        listOf(0x1C2533, 0x16272C, 0x1E2A22, 0x1C2533, 0x1E2A22, 0x1E2A22, 0x1C2533),
    )

    @Test
    fun `light IC data tones are cobalt cyan and lime`() = check(
        GcColors.LightIc,
        listOf(0x0D37AB, 0x005E66, 0x2C5C0A, 0x0D37AB, 0x2C5C0A, 0x2C5C0A, 0x0D37AB),
        listOf(0xF4F7FC, 0xF5F8F8, 0xF6F8F5, 0xF4F7FC, 0xF6F8F5, 0xF6F8F5, 0xF4F7FC),
    )

    @Test
    fun `sleep body battery and weight share one tone and resting HR load and food share another`() {
        listOf(GcColors.Dark, GcColors.Light, GcColors.DarkIc, GcColors.LightIc).forEach {
            assertEquals(it.sleep, it.bb)
            assertEquals(it.sleep, it.weight)
            assertEquals(it.sleepTint, it.bbTint)
            assertEquals(it.sleepTint, it.weightTint)
            assertEquals(it.rhr, it.load)
            assertEquals(it.rhr, it.food)
            assertEquals(it.rhrTint, it.loadTint)
            assertEquals(it.rhrTint, it.foodTint)
            assertNotEquals(it.hrv, it.sleep)
            assertNotEquals(it.hrv, it.rhr)
            assertNotEquals(it.sleep, it.rhr)
            assertNotEquals(it.hrvTint, it.sleepTint)
            assertNotEquals(it.hrvTint, it.rhrTint)
        }
    }
}
