package dev.garmincoach.mobile.ui.theme

import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * V5-3 Step 2 (docs/design/v5/v5-3-floodlight-cobalt.md §4.3): the day ladder (cool slate, cobalt, cyan, volt) of each of the four sets, pinned
 * by value as fill, ink, ink2, sig. The expected hex values are read from `python3 -I tools/palette/check.py --kotlin`, never from Colors.kt.
 */
class V53DayColorsTest {
    private fun c(rgb: Int) = Color(0xFF000000.toInt() or rgb)

    private fun GcColors.ladder() = listOf(day.rust, day.rustig, day.gewoon, day.goed).map { listOf(it.fill, it.ink, it.ink2, it.sig) }

    private fun expected(vararg rows: List<Int>) = rows.map { r -> r.map(::c) }

    @Test
    fun `dark day ladder runs slate cobalt cyan volt`() = assertEquals(
        expected(
            listOf(0x161B26, 0xF2F5FA, 0xADB1B9, 0x7E8BAE),
            listOf(0x112238, 0xF2F5FA, 0xACB4C0, 0x5CB8FF),
            listOf(0x0E2930, 0xF2F5FA, 0xACB7BC, 0xA6E6EE),
            listOf(0x1D2E08, 0xF2F5FA, 0xB0B9B0, 0xCBFF33),
        ),
        GcColors.Dark.ladder(),
    )

    @Test
    fun `light day ladder runs slate cobalt cyan volt`() = assertEquals(
        expected(
            listOf(0xE6EAF2, 0x0B0E14, 0x3F424A, 0x4C6294),
            listOf(0xDCEBFA, 0x0B0E14, 0x3D434B, 0x175D9B),
            listOf(0xD6F3F5, 0x0B0E14, 0x3B444A, 0x0E5C63),
            listOf(0xE4FAAD, 0x0B0E14, 0x3E463B, 0x355202),
        ),
        GcColors.Light.ladder(),
    )

    @Test
    fun `dark IC day ladder runs slate cobalt cyan volt`() = assertEquals(
        expected(
            listOf(0x10151F, 0xFFFFFF, 0xC9CACD, 0xAFBEDF),
            listOf(0x0B1B2F, 0xFFFFFF, 0xC8CCD2, 0x9CD4FC),
            listOf(0x07222A, 0xFFFFFF, 0xC8CED0, 0xABE6ED),
            listOf(0x182806, 0xFFFFFF, 0xCBD0C8, 0xCBFF33),
        ),
        GcColors.DarkIc.ladder(),
    )

    @Test
    fun `light IC day ladder runs slate cobalt cyan volt`() = assertEquals(
        expected(
            listOf(0xE6EAF2, 0x000000, 0x131314, 0x384A75),
            listOf(0xDCEBFA, 0x000000, 0x111315, 0x07447C),
            listOf(0xD6F3F5, 0x000000, 0x101415, 0x16434B),
            listOf(0xE4FAAD, 0x000000, 0x12150B, 0x273D03),
        ),
        GcColors.LightIc.ladder(),
    )

    @Test
    fun `the Goed day word is the volt accent in dark and dark IC`() {
        listOf(GcColors.Dark, GcColors.DarkIc).forEach { assertEquals(it.accent, it.day.goed.sig) }
    }
}
