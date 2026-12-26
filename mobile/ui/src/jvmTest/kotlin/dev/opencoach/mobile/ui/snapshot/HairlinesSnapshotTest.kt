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
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.text.HealLine
import dev.opencoach.mobile.text.HealingLineModel
import dev.opencoach.mobile.text.Mark
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.components.Panel
import dev.opencoach.mobile.ui.screens.today.SpotRows
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.GcTheme
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Design v5 section 13.2 (p1-app-rulings #80): the lines between the rows of a card, inset by the padding on both sides. Je lijf with two
 * spots and "more" (light and dark), the doors card of Vandaag and the Instellingen root at 393 (their lists draw the line to the inset).
 * A snapshot proves only that the state renders (`RowHairlinesUiTest` measures the lines).
 * Run with `./gradlew :mobile-ui:snapshots --tests '*HairlinesSnapshotTest'`; PNGs in ui/build/snapshots/hairlines/.
 */
@OptIn(ExperimentalTestApi::class)
class HairlinesSnapshotTest {
    private fun line(part: String, name: String) = HealLine(part, Mark.MILD, name, "PAIN", "dag 2", null, null, emptyList(), name)

    private fun spots(name: String, dark: Boolean) = runDesktopComposeUiTest(393, 360) {
        setContent {
            GcTheme(darkOverride = dark) {
                CompositionLocalProvider(LocalLang provides Lang.NL) {
                    Box(Modifier.fillMaxSize().background(Gc.colors.bg).padding(16.dp)) {
                        Panel(padding = false) { SpotRows(HealingLineModel(listOf(line("a", "Linkerknie"), line("b", "Rechterenkel")), "En nog 1 plek", "c"), {}, rule = false) }
                    }
                }
            }
        }
        waitForIdle()
        val png = Image.makeFromBitmap(onRoot().captureToImage().asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)?.bytes
        val file = File(File(System.getProperty("gc.out") ?: "build/snapshots"), "hairlines/$name.png")
        if (png != null) file.apply { parentFile.mkdirs(); writeBytes(png) }
        assertTrue(file.exists() && file.length() > 1_000, "$name rendered")
    }

    @Test
    fun `Je lijf with two spots and more renders light`() = spots("spots-light", dark = false)

    @Test
    fun `Je lijf with two spots and more renders dark`() = spots("spots-dark", dark = true)

    private val phone = listOf(Variant("iphone-light", 393, 1900), Variant("iphone-dark", 393, 1900, dark = true))

    @Test
    fun `Vandaag and the Instellingen root render with their lines`() {
        val files = Snapshots.render("hairlines/vandaag", "today", phone) + Snapshots.render("hairlines/settings", "settings", phone)
        assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }
}
