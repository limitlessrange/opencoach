package dev.opencoach.mobile.ui.snapshot

import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.ui.CheckinHarness.tagged
import dev.opencoach.mobile.ui.PageHost
import dev.opencoach.mobile.ui.screens.journal.SpotPage
import dev.opencoach.mobile.ui.screens.journal.SpotTags
import dev.opencoach.mobile.ui.sixDayHealing
import dev.opencoach.mobile.ui.theme.PlatformA11y
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Design v5 p1-app-rulings #78: the spot page's healing curve with six days and a usual range of 4 to 6: a day's sign stands over its number, the
 * band is whole cells. 393 default and AX5, iPad 834. A snapshot proves only that the state renders (`SpotHealCurveUiTest` measures the places).
 * Run with `./gradlew :mobile-ui:snapshots --tests '*HealCurveSnapshotTest'`; PNGs in ui/build/snapshots/heal-curve/<state>/.
 */
@OptIn(ExperimentalTestApi::class)
class HealCurveSnapshotTest {
    private val ankle = "gastrocnemius-right"

    private fun shoot(name: String, width: Int, height: Int, ax5: Boolean) = runDesktopComposeUiTest(width, height) {
        setContent {
            PageHost(mutableMapOf("/api/healing/$ankle" to sixDayHealing()), mutableListOf(), emptyMap(), {}, a11y = if (ax5) PlatformA11y.Ax5 else null) { h -> SpotPage(h.stores.today, ankle, {}) }
        }
        waitUntil(timeoutMillis = 10_000) { tagged(SpotTags.PLOT).isNotEmpty() && tagged(SpotTags.DAY + 1).isNotEmpty() }
        waitForIdle()
        save(name)
    }

    private fun ComposeUiTest.save(name: String) {
        val png = Image.makeFromBitmap(onRoot().captureToImage().asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)?.bytes
        val file = File(File(System.getProperty("gc.out") ?: "build/snapshots"), "heal-curve/$name.png")
        if (png != null) file.apply { parentFile.mkdirs(); writeBytes(png) }
        assertTrue(file.exists() && file.length() > 2_000, "$name rendered")
    }

    @Test
    fun `the healing curve of six days at the default size`() = shoot("iphone-393", 393, 1400, ax5 = false)

    @Test
    fun `the healing curve of six days at AX5`() = shoot("iphone-393-ax5", 393, 6000, ax5 = true)

    @Test
    fun `the healing curve of six days on an iPad`() = shoot("ipad-834", 834, 1400, ax5 = false)
}
