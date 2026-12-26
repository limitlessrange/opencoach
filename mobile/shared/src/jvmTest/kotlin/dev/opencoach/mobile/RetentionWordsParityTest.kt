package dev.opencoach.mobile

import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.retention
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * ADR 0049 `### 2.7 Words (#46)` is the source of the retention words: every row of its table (NL and EN) equals the dictionary character for
 * character, and the dictionary has no key the table lacks. Fails (never skips) when the ADR or its table is missing or a row is malformed.
 */
class RetentionWordsParityTest {
    private fun adrRows(): Map<String, Pair<String, String>> {
        val path = System.getProperty("gc.adr49") ?: fail("system property gc.adr49 is not set")
        val file = File(path)
        if (!file.exists()) fail("ADR 0049 not found at $path")
        val lines = file.readLines()
        val heading = lines.indexOfFirst { it.startsWith("### 2.7 Words") }
        assertTrue(heading >= 0, "the heading '### 2.7 Words' not found in $path")
        val header = lines.drop(heading + 1).indexOfFirst { it.startsWith("| Key | NL | EN |") }.let { if (it < 0) -1 else it + heading + 1 }
        assertTrue(header >= 0, "the words table not found after '### 2.7 Words' in $path")
        val rows = linkedMapOf<String, Pair<String, String>>()
        for (line in lines.drop(header + 1).takeWhile { it.startsWith("|") }.filter { !it.startsWith("|---") }) {
            val cells = line.removePrefix("| ").removeSuffix(" |").split(" | ")
            if (cells.size != 3) fail("table row with ${cells.size} cells: $line")
            rows[cells[0]] = decodeAdrCell(cells[1]) to decodeAdrCell(cells[2])
        }
        return rows
    }

    @Test
    fun `the words table of ADR 0049 section 2-7 is found and has its 19 rows`() {
        val rows = adrRows()
        assertEquals(19, rows.size, "rows read: ${rows.keys}")
        assertTrue(rows.containsKey("keep.title") && rows.containsKey("keep.savedLonger"), "the first and the last row must be read")
    }

    @Test
    fun `every row of ADR 0049 section 2-7 equals the dictionaries in NL and EN`() {
        val rows = adrRows()
        assertEquals(emptySet(), rows.keys - Lang.NL.retention.keys, "rows without an NL word")
        assertEquals(emptySet(), Lang.NL.retention.keys - rows.keys, "NL words without a row")
        assertEquals(Lang.NL.retention.keys, Lang.EN.retention.keys, "NL and EN have the same keys")
        rows.forEach { (key, cells) ->
            assertEquals(cells.first, Lang.NL.retention[key], "NL $key")
            assertEquals(cells.second, Lang.EN.retention[key], "EN $key")
        }
    }
}
