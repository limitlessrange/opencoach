package dev.garmincoach.mobile.ui.snapshot

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import dev.garmincoach.mobile.ui.screens.gallery.ComponentGallery
import dev.garmincoach.mobile.ui.theme.Gc
import dev.garmincoach.mobile.ui.theme.GcTheme
import dev.garmincoach.mobile.ui.theme.PlatformA11y
import org.jetbrains.skia.EncodedImageFormat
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
        val files = looks.map { v ->
            val scene = ImageComposeScene(v.width * 2, v.height * 2, Density(2f)) {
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
}
