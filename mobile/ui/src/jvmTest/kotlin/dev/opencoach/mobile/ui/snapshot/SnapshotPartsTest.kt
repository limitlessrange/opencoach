package dev.opencoach.mobile.ui.snapshot

import org.jetbrains.skia.Paint
import org.jetbrains.skia.Surface
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** #234: how a tall picture is cut into parts one screen high. */
class SnapshotPartsTest {
    @Test
    fun `up to two screens there are no parts`() {
        assertEquals(emptyList(), SnapshotParts.tops(1704, 852, 80))
    }

    @Test
    fun `each part shares the overlap with the one before and the last ends at the foot`() {
        val tops = SnapshotParts.tops(3000, 852, 80)
        assertEquals(listOf(0, 772, 1544, 2148), tops)
        tops.zipWithNext().forEach { (a, b) -> assertTrue(a + 852 - b >= 80, "$a and $b share at least the overlap") }
        assertEquals(3000, tops.last() + 852, "the last part ends at the foot")
    }

    @Test
    fun `the parts are one screen high and stale parts of an earlier drawing go`() {
        val dir = Files.createTempDirectory("parts").toFile()
        try {
            File(dir, "shot-part-9.png").writeText("stale")
            File(dir, "shot.png").writeText("the whole one stays")
            val surface = Surface.makeRasterN32Premul(10, 250)
            surface.canvas.clear(-1)
            surface.canvas.drawRect(org.jetbrains.skia.Rect.makeXYWH(0f, 240f, 10f, 10f), Paint().apply { color = -16777216 })
            val written = SnapshotParts.write(dir, "shot", surface.makeImageSnapshot(), 100, 20)
            assertEquals(listOf("shot-part-1.png", "shot-part-2.png", "shot-part-3.png"), written.map { it.name })
            assertEquals(setOf("shot.png", "shot-part-1.png", "shot-part-2.png", "shot-part-3.png"), dir.list()?.toSet())
            val last = org.jetbrains.skia.Image.makeFromEncoded(written.last().readBytes())
            assertEquals(100, last.height)
        } finally {
            dir.deleteRecursively()
        }
    }
}
