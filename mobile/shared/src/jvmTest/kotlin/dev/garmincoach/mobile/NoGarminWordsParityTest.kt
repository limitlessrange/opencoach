package dev.garmincoach.mobile

import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.noGarmin
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * ADR 0033 section 13 is the source of the no-Garmin words: every row of its tables (NL and EN) must equal the dictionary
 * character for character, and the dictionary has no key the tables lack. The test fails (never skips) when the ADR file
 * or its section 13 is missing or when a row does not have exactly three cells.
 */
class NoGarminWordsParityTest {
    private fun adrRows(): Map<String, Pair<String, String>> {
        val path = System.getProperty("gc.adr33") ?: fail("system property gc.adr33 is not set")
        val file = File(path)
        if (!file.exists()) fail("ADR 0033 not found at $path")
        val lines = file.readLines()
        val from = lines.indexOfFirst { it.startsWith("### 13.") }
        val to = lines.indexOfFirst { it.startsWith("### 14.") }
        assertTrue(from in 0 until to, "section 13 not found in $path")
        val rows = linkedMapOf<String, Pair<String, String>>()
        for (line in lines.subList(from, to).filter { it.startsWith("|") && !it.startsWith("|---") }) {
            val cells = line.removePrefix("| ").removeSuffix(" |").split(" | ")
            if (cells.size != 3) fail("table row with ${cells.size} cells: $line")
            if (cells[0] == "key" && cells[1] == "NL" && cells[2] == "EN") continue
            rows[cells[0]] = decodeAdrCell(cells[1]) to decodeAdrCell(cells[2])
        }
        return rows
    }

    @Test
    fun `the words tables of ADR 0033 section 13 are found and have rows`() {
        val rows = adrRows()
        assertTrue(rows.size > 60, "only ${rows.size} rows read")
        assertTrue(rows.containsKey("nog.top") && rows.containsKey("nog.target.none"), "the first and the last row must be read")
    }

    @Test
    fun `every row of ADR 0033 section 13 equals the dictionaries in NL and EN`() {
        val rows = adrRows()
        assertEquals(emptySet(), rows.keys - Lang.NL.noGarmin.keys, "rows without an NL word")
        assertEquals(emptySet(), Lang.NL.noGarmin.keys - rows.keys, "NL words without a row")
        assertEquals(Lang.NL.noGarmin.keys, Lang.EN.noGarmin.keys, "NL and EN have the same keys")
        rows.forEach { (key, cells) ->
            assertEquals(cells.first, Lang.NL.noGarmin[key], "NL $key")
            assertEquals(cells.second, Lang.EN.noGarmin[key], "EN $key")
        }
    }
}
