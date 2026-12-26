package dev.opencoach.mobile.ui.snapshot

import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.ui.CheckinHarness.tagged
import dev.opencoach.mobile.ui.PageHost
import dev.opencoach.mobile.ui.THREE_SPOTS
import dev.opencoach.mobile.ui.screens.journal.BodyPage
import dev.opencoach.mobile.ui.screens.journal.BodyTags
import dev.opencoach.mobile.ui.theme.PlatformA11y
import dev.opencoach.mobile.ui.threeSpotHome
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Design v5 p1-app-rulings #79: Lichaam with a licht, a matig and an ernstig spot: the map, the key and the list "Gemarkeerd" paint the same way.
 * 393 light and dark, default and AX5. A snapshot proves only that the state renders (`BodySwatchUiTest` measures the swatches).
 * Run with `./gradlew :mobile-ui:snapshots --tests '*BodySwatchSnapshotTest'`; PNGs in ui/build/snapshots/body-swatch/<state>/.
 */
@OptIn(ExperimentalTestApi::class)
class BodySwatchSnapshotTest {
    private fun shoot(name: String, dark: Boolean, ax5: Boolean) = runDesktopComposeUiTest(393, if (ax5) 9000 else 2600) {
        setContent {
            PageHost(mutableMapOf("/api/home" to threeSpotHome()), mutableListOf(), emptyMap(), {}, dark = dark, a11y = if (ax5) PlatformA11y.Ax5 else null) { h -> BodyPage(h.stores.bodyLog, {}, {}) }
        }
        waitUntil(timeoutMillis = 10_000) { tagged(BodyTags.SWATCH + "list." + THREE_SPOTS.last().first).isNotEmpty() }
        waitForIdle()
        save(name)
    }

    private fun ComposeUiTest.save(name: String) {
        val png = Image.makeFromBitmap(onRoot().captureToImage().asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)?.bytes
        val file = File(File(System.getProperty("gc.out") ?: "build/snapshots"), "body-swatch/$name.png")
        if (png != null) file.apply { parentFile.mkdirs(); writeBytes(png) }
        assertTrue(file.exists() && file.length() > 2_000, "$name rendered")
    }

    @Test
    fun `Lichaam with three spots light`() = shoot("iphone-light", dark = false, ax5 = false)

    @Test
    fun `Lichaam with three spots dark`() = shoot("iphone-dark", dark = true, ax5 = false)

    @Test
    fun `Lichaam with three spots at AX5 light`() = shoot("iphone-ax5-light", dark = false, ax5 = true)

    @Test
    fun `Lichaam with three spots at AX5 dark`() = shoot("iphone-ax5-dark", dark = true, ax5 = true)
}
