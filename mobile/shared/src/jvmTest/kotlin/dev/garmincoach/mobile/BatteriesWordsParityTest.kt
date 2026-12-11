package dev.garmincoach.mobile

import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.batteries
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * ADR 0035 section 7 is the source of the words of the daily check of three parts: every row of its tables (NL and EN) must equal the
 * dictionary character for character, and the dictionary has no key the tables lack. The test fails (never skips) when the ADR file or
 * its section 7 is missing or when a row does not have exactly three cells.
 */
class BatteriesWordsParityTest {
    private fun adrRows(): Map<String, Pair<String, String>> {
        val path = System.getProperty("gc.adr35") ?: fail("system property gc.adr35 is not set")
        val file = File(path)
        if (!file.exists()) fail("ADR 0035 not found at $path")
        val lines = file.readLines()
        val from = lines.indexOfFirst { it.startsWith("### 7. Words") }
        val to = lines.indexOfFirst { it.startsWith("### 8. ") }
        assertTrue(from in 0 until to, "section 7 not found in $path")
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
    fun `the words tables of ADR 0035 section 7 are found and have rows`() {
        val rows = adrRows()
        assertTrue(rows.size >= 90, "only ${rows.size} rows read")
        assertTrue(rows.containsKey("battery.name.BODY") && rows.containsKey("battery.step.saved"), "the first and the last row must be read")
    }

    @Test
    fun `every row of ADR 0035 section 7 equals the dictionaries in NL and EN`() {
        val rows = adrRows()
        assertEquals(emptySet(), rows.keys - Lang.NL.batteries.keys, "rows without an NL word")
        assertEquals(emptySet(), Lang.NL.batteries.keys - rows.keys, "NL words without a row")
        assertEquals(Lang.NL.batteries.keys, Lang.EN.batteries.keys, "NL and EN have the same keys")
        rows.forEach { (key, cells) ->
            assertEquals(cells.first, Lang.NL.batteries[key], "NL $key")
            assertEquals(cells.second, Lang.EN.batteries[key], "EN $key")
        }
    }
}
