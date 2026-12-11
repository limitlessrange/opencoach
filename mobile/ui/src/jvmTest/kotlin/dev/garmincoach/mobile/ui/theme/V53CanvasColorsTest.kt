package dev.garmincoach.mobile.ui.theme

import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * V5-3 Step 1 (docs/design/v5/v5-3-floodlight-cobalt.md §4.1, §4.2): the canvas of each of the four sets, pinned by value. The expected hex
 * values are read from `python3 -I tools/palette/check.py --kotlin`, never from Colors.kt, so a typo in a neutral fails here.
 */
class V53CanvasColorsTest {
    private fun c(rgb: Int) = Color(0xFF000000.toInt() or rgb)

    private fun GcColors.canvas() = listOf(bg, surface, surface2, hair, edge, ink, ink2, ink3, accent, onAccent, accentText, accentTint)

    @Test
    fun `dark canvas is the cool slate ramp with volt`() = assertEquals(
        listOf(0x0B0E14, 0x131822, 0x1C2230, 0x252C3B, 0x6E7A90, 0xF2F5FA, 0xB8C1D1, 0x929CAE, 0xCBFF33, 0x0B0E14, 0xCBFF33, 0x262E0E).map(::c),
        GcColors.Dark.canvas(),
    )

    @Test
    fun `light canvas is the cool slate ramp with the 3D5C00 link`() = assertEquals(
        listOf(0xF2F5F8, 0xFFFFFF, 0xE6EBF1, 0xD5DCE5, 0x74808F, 0x0B0E14, 0x444C5C, 0x5A6374, 0x0B0E14, 0xCBFF33, 0x3D5C00, 0xEEF8D2).map(::c),
        GcColors.Light.canvas(),
    )

    @Test
    fun `dark IC canvas is the cool slate ramp`() = assertEquals(
        listOf(0x000000, 0x0E1219, 0x181E29, 0x66718A, 0xBFC8D6, 0xFFFFFF, 0xDCE2EC, 0xC5CCD8, 0xCBFF33, 0x000000, 0xD6FF5C, 0x2B350C).map(::c),
        GcColors.DarkIc.canvas(),
    )

    @Test
    fun `light IC canvas is the cool slate ramp with the 273A00 link`() = assertEquals(
        listOf(0xEBEFF4, 0xFFFFFF, 0xE0E6EE, 0x8A94A3, 0x454E5D, 0x000000, 0x2A303C, 0x3A4250, 0x000000, 0xCBFF33, 0x273A00, 0xE6F3C2).map(::c),
        GcColors.LightIc.canvas(),
    )
}
