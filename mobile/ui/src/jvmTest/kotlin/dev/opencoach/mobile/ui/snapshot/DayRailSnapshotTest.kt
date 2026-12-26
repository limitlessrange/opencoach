package dev.opencoach.mobile.ui.snapshot

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.BodySeverity
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.text.HealCell
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.screens.today.DayRail
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Design v5 section 13.2 (p1-app-rulings #91): the day rail with the bracket, a spot on day 3, usual 4 to 6, and usual 5 to 5; light and dark.
 * A snapshot proves only that the state renders (`DayRailUiTest` measures it).
 * Run with `./gradlew :mobile-ui:snapshots --tests '*DayRailSnapshotTest'`; PNGs in ui/build/snapshots/day-rail/.
 */
@OptIn(ExperimentalTestApi::class)
class DayRailSnapshotTest {
    private fun cells(lo: Int, hi: Int) = (1..6).map { d ->
        HealCell(if (d < 3) BodySeverity.MILD else null, d == 3, d == 3, "dag $d", d in lo..hi)
    }

    private fun rail(name: String, lo: Int, hi: Int, dark: Boolean, ax5: Boolean = false) = runDesktopComposeUiTest(393, if (ax5) 160 else 100) {
        setContent {
            GcTheme(darkOverride = dark, a11yOverride = if (ax5) PlatformA11y.Ax5 else null) {
                CompositionLocalProvider(LocalLang provides Lang.NL) {
                    Box(Modifier.fillMaxSize().background(Gc.colors.bg).padding(start = 28.dp, top = 12.dp)) { DayRail(cells(lo, hi), "meestal weg") }
                }
            }
        }
        waitForIdle()
        val png = Image.makeFromBitmap(onRoot().captureToImage().asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)?.bytes
        val file = File(File(System.getProperty("gc.out") ?: "build/snapshots"), "day-rail/$name.png")
        if (png != null) file.apply { parentFile.mkdirs(); writeBytes(png) }
        assertTrue(file.exists() && file.length() > 500, "$name rendered")
    }

    @Test
    fun `the rail with usual 4 to 6 renders light`() = rail("usual-4-6-light", 4, 6, dark = false)

    @Test
    fun `the rail with usual 4 to 6 renders dark`() = rail("usual-4-6-dark", 4, 6, dark = true)

    @Test
    fun `the rail with usual 5 to 5 renders light`() = rail("usual-5-5-light", 5, 5, dark = false)

    @Test
    fun `the rail with usual 5 to 5 renders dark`() = rail("usual-5-5-dark", 5, 5, dark = true)

    @Test
    fun `the rail with usual 4 to 6 renders at the largest text size`() = rail("usual-4-6-ax5", 4, 6, dark = false, ax5 = true)
}
