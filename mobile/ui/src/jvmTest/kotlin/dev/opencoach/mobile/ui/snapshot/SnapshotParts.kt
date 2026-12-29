package dev.opencoach.mobile.ui.snapshot

import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Surface
import java.io.File

/** #234: a picture higher than two screens is also written in parts one screen high, which can be read. */
internal object SnapshotParts {
    /** The rows a part shares with the one before it, in points. */
    const val OVERLAP = 80

    /**
     * The top row of each part of a picture [height] high, in parts [screen] high that share [overlap] rows: none up to two screens. The
     * last part ends at the foot, so it shares more when the rest is short.
     */
    fun tops(height: Int, screen: Int, overlap: Int): List<Int> {
        if (height <= 2 * screen) return emptyList()
        val step = screen - overlap
        return generateSequence(0) { it + step }.takeWhile { it + screen < height }.toList() + (height - screen)
    }

    /**
     * Writes `<name>-part-1.png` and on beside `<name>.png` in [dir] (pixels: [screen] and [overlap]); parts that are there from an
     * earlier drawing of the same name go first, so fewer parts now leave none behind (#331).
     */
    fun write(dir: File, name: String, image: Image, screen: Int, overlap: Int): List<File> {
        val part = Regex("${Regex.escape(name)}-part-\\d+\\.png")
        dir.listFiles()?.filter { part.matches(it.name) }?.forEach { it.delete() }
        return tops(image.height, screen, overlap).mapIndexed { i, top ->
            val surface = Surface.makeRasterN32Premul(image.width, screen)
            surface.canvas.drawImage(image, 0f, -top.toFloat())
            val bytes = surface.makeImageSnapshot().encodeToData(EncodedImageFormat.PNG)?.bytes ?: error("PNG encoding failed for $name part ${i + 1}")
            File(dir, "$name-part-${i + 1}.png").apply { parentFile.mkdirs(); writeBytes(bytes) }
        }
    }
}
