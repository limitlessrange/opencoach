package dev.opencoach.mobile

import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.security
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * ADR 0046 `### Words` (section 5) is the source of the Veiligheid words: every row of its table (NL and EN) must equal the
 * dictionary character for character, and the dictionary has no key the table lacks. Fails (never skips) when the ADR or its
 * table is missing, has no rows, or a row does not have exactly three cells.
 */
class SecurityWordsParityTest {
    private fun adrRows(): Map<String, Pair<String, String>> {
        val path = System.getProperty("gc.adr46") ?: fail("system property gc.adr46 is not set")
        val file = File(path)
        if (!file.exists()) fail("ADR 0046 not found at $path")
        val lines = file.readLines()
        val heading = lines.indexOfFirst { it.startsWith("### Words") }
        assertTrue(heading >= 0, "the heading '### Words' not found in $path")
        val header = lines.drop(heading + 1).indexOfFirst { it.startsWith("| Key | NL | EN |") }.let { if (it < 0) -1 else it + heading + 1 }
        assertTrue(header >= 0, "the words table not found after '### Words' in $path")
        val rows = linkedMapOf<String, Pair<String, String>>()
        for (line in lines.drop(header + 1).takeWhile { it.startsWith("|") }.filter { !it.startsWith("|---") }) {
            val cells = line.removePrefix("| ").removeSuffix(" |").split(" | ")
            if (cells.size != 3) fail("table row with ${cells.size} cells: $line")
            rows[cells[0]] = decodeAdrCell(cells[1]) to decodeAdrCell(cells[2])
        }
        return rows
    }

    @Test
    fun `the words table of ADR 0046 is found and has its 32 rows`() {
        val rows = adrRows()
        assertEquals(32, rows.size, "rows read: ${rows.keys}")
        assertTrue(rows.containsKey("security.title") && rows.containsKey("security.version.text"), "the first and the last row must be read")
    }

    @Test
    fun `every row of ADR 0046 equals the dictionaries in NL and EN`() {
        val rows = adrRows()
        assertTrue(rows.isNotEmpty(), "no rows read from the ADR words table")
        assertEquals(emptySet(), rows.keys - Lang.NL.security.keys, "rows without an NL word")
        assertEquals(emptySet(), Lang.NL.security.keys - rows.keys, "NL words without a row")
        assertEquals(Lang.NL.security.keys, Lang.EN.security.keys, "NL and EN have the same keys")
        rows.forEach { (key, cells) ->
            assertEquals(cells.first, Lang.NL.security[key], "NL $key")
            assertEquals(cells.second, Lang.EN.security[key], "EN $key")
        }
    }
}
