package dev.garmincoach.mobile

import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.photo
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * ADR 0029 section 6 is the source of the photo words: every row of its table (NL and EN) must equal the dictionary character
 * for character, and the dictionary has no key the table lacks. Fails (never skips) when the ADR or its table is missing.
 */
class PhotoWordsParityTest {
    private fun adrRows(): Map<String, Pair<String, String>> {
        val path = System.getProperty("gc.adr29") ?: fail("system property gc.adr29 is not set")
        val file = File(path)
        if (!file.exists()) fail("ADR 0029 not found at $path")
        val lines = file.readLines()
        val header = lines.indexOfFirst { it.startsWith("| key | NL | EN |") }
        assertTrue(header >= 0, "the words table not found in $path")
        val rows = linkedMapOf<String, Pair<String, String>>()
        for (line in lines.drop(header + 1).takeWhile { it.startsWith("|") }.filter { !it.startsWith("|---") }) {
            val cells = line.removePrefix("| ").removeSuffix(" |").split(" | ")
            if (cells.size != 3) fail("table row with ${cells.size} cells: $line")
            rows[cells[0]] = cells[1] to cells[2]
        }
        return rows
    }

    @Test
    fun `the words table of ADR 0029 is found and has its ten rows`() {
        val rows = adrRows()
        assertEquals(10, rows.size, "rows read: ${rows.keys}")
        assertTrue(rows.containsKey("photo.add") && rows.containsKey("estimate.fromProduct"), "the first and the last row must be read")
    }

    @Test
    fun `every row of ADR 0029 equals the dictionaries in NL and EN`() {
        val rows = adrRows()
        assertEquals(emptySet(), rows.keys - Lang.NL.photo.keys, "rows without an NL word")
        assertEquals(emptySet(), Lang.NL.photo.keys - rows.keys, "NL words without a row")
        assertEquals(Lang.NL.photo.keys, Lang.EN.photo.keys, "NL and EN have the same keys")
        rows.forEach { (key, cells) ->
            assertEquals(cells.first, Lang.NL.photo[key], "NL $key")
            assertEquals(cells.second, Lang.EN.photo[key], "EN $key")
        }
    }
}
