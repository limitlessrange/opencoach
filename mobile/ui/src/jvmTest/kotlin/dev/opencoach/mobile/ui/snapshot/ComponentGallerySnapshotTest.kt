package dev.opencoach.mobile.ui.snapshot

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.GcListItem
import dev.opencoach.mobile.ui.components.GcListSection
import dev.opencoach.mobile.ui.screens.gallery.ComponentGallery
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Surface
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The previews of R21: where the JVM has the stable `@Preview` annotation only for the IDE, this renders the whole component gallery
 * (every shared component of R19 in its states) in light, dark and AX5, on iPhone and iPad widths, to `build/snapshots/component-gallery/`.
 * `./gradlew :mobile-ui:snapshots --tests '*ComponentGallery*'`.
 */
class ComponentGallerySnapshotTest {
    private data class Look(val name: String, val width: Int, val height: Int, val dark: Boolean, val a11y: PlatformA11y?)

    private val looks = listOf(
        Look("iphone-light", 393, 3600, false, null),
        Look("iphone-dark", 393, 3600, true, null),
        Look("iphone-ax5", 393, 12000, false, PlatformA11y.Ax5),
        Look("iphone-ax5-dark", 393, 12000, true, PlatformA11y.Ax5),
        Look("ipad-light", 1180, 2600, false, null),
        Look("ipad-dark", 1180, 2600, true, null),
        Look("ipad-ax5", 1180, 6000, false, PlatformA11y.Ax5),
    )

    @Test
    fun `the component gallery renders in light dark and AX5 on iPhone and iPad`() {
        val out = File(System.getProperty("gc.out") ?: "build/snapshots")
        Snapshots.fresh(File(out, "component-gallery"))
        Snapshots.fresh(File(out, "component-gallery/slices"))
        val files = looks.map { v ->
            val scene = SnapshotScene(v.width * 2, v.height * 2, Density(2f)) {
                GcTheme(regular = v.width >= 700, darkOverride = v.dark, a11yOverride = v.a11y) {
                    Box(Modifier.fillMaxSize().background(Gc.colors.bg)) { ComponentGallery() }
                }
            }
            try {
                var t = 0L
                repeat(30) { scene.render(t); t += 50_000_000; Thread.sleep(50) }
                val image = scene.render(t)
                val png = image.encodeToData(EncodedImageFormat.PNG)?.bytes ?: error("PNG encoding failed for ${v.name}")
                // The whole page is one tall PNG; it is also cut into screen-high slices (an iPhone shows 852 pt) so each can be looked at.
                val slice = 852 * 2
                for (i in 0 until (image.height + slice - 1) / slice) {
                    val part = Surface.makeRasterN32Premul(image.width, slice)
                    part.canvas.drawImage(image, 0f, -(i * slice).toFloat())
                    val bytes = part.makeImageSnapshot().encodeToData(EncodedImageFormat.PNG)?.bytes ?: error("PNG encoding failed for ${v.name} slice $i")
                    File(out, "component-gallery/slices/${v.name}-${i + 1}.png").apply { parentFile.mkdirs(); writeBytes(bytes) }
                }
                File(out, "component-gallery/${v.name}.png").apply { parentFile.mkdirs(); writeBytes(png) }
            } finally {
                scene.close()
            }
        }
        assertTrue(files.all { it.length() > 10_000 }, "every look has content: ${files.map { "${it.name}=${it.length()}" }}")
    }

    /** #208: the pressed state with the finger down and not lifted, on a Primary, an outline button and a list row, at once, light and dark. */
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `a pressed Primary outline button and list row`() {
        val out = File(System.getProperty("gc.out") ?: "build/snapshots")
        Snapshots.fresh(File(out, "pressed"))
        for (dark in listOf(false, true)) runDesktopComposeUiTest(786, 560) {
            setContent {
                // A finger, not a keyboard: in the desktop test's keyboard mode the press drew the focus ring, which a phone does not.
                val touch = object : androidx.compose.ui.input.InputModeManager {
                    override val inputMode = androidx.compose.ui.input.InputMode.Touch
                    override fun requestInputMode(inputMode: androidx.compose.ui.input.InputMode): Boolean = false
                }
                CompositionLocalProvider(LocalDensity provides Density(2f), androidx.compose.ui.platform.LocalInputModeManager provides touch) {
                    GcTheme(regular = false, darkOverride = dark) {
                        Column(Modifier.fillMaxSize().background(Gc.colors.bg).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            GcButton("Nu ophalen", {}, Modifier.testTag("primary"), kind = ActionKind.Primary, fill = true)
                            GcButton("Instellen", {}, Modifier.testTag("outline"), kind = ActionKind.Secondary, fill = true)
                            GcListSection { GcListItem("Serveradres", Modifier.testTag("row"), onClick = {}) }
                        }
                    }
                }
            }
            waitForIdle()
            val tags = listOf("primary", "outline", "row")
            fun shot(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).captureToImage().toPixelMap().buffer.toList()
            val before = tags.map { shot(it) }
            val centres = tags.map { onNodeWithTag(it, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center }
            onRoot().performTouchInput { centres.forEachIndexed { i, at -> down(i, at) } }
            mainClock.advanceTimeBy(500)
            waitForIdle()
            // Only the Primary is asserted: an outline button and a list row have no pressed look of their own in this app (no ripple, `GcTheme`),
            // so their part of the picture is what a finger sees, not a promise. The light Primary changes its fill, the dark one only scales.
            println("pressed ${if (dark) "dark" else "light"}: " + tags.indices.joinToString { "${tags[it]} changes=${shot(tags[it]) != before[it]}" })
            if (!dark) assertTrue(shot("primary") != before[0], "the light Primary looks pressed")
            val png = Image.makeFromBitmap(onRoot().captureToImage().asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)?.bytes ?: error("PNG encoding failed")
            File(out, "pressed/${if (dark) "dark" else "light"}.png").apply { parentFile.mkdirs(); writeBytes(png) }
        }
    }
}
