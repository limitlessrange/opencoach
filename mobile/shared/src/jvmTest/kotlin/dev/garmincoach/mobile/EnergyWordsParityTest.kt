package dev.garmincoach.mobile

import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.energy
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * ADR 0034 section 12 is the source of the Energie words: every row of its tables (12.1 to 12.12, NL and EN) must equal the dictionary
 * character for character, and the dictionary has no key the tables lack. The test fails (never skips) when the ADR file or its section 12
 * is missing or when a row does not have exactly three cells.
 */
class EnergyWordsParityTest {
    private fun adrRows(): Map<String, Pair<String, String>> {
        val path = System.getProperty("gc.adr34") ?: fail("system property gc.adr34 is not set")
        val file = File(path)
        if (!file.exists()) fail("ADR 0034 not found at $path")
        val lines = file.readLines()
        val from = lines.indexOfFirst { it.startsWith("### 12.") }
        val to = lines.indexOfFirst { it.startsWith("### 13.") }
        assertTrue(from in 0 until to, "section 12 not found in $path")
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
    fun `the words tables of ADR 0034 section 12 are found and have rows`() {
        val rows = adrRows()
        assertTrue(rows.size > 200, "only ${rows.size} rows read")
        assertTrue(rows.containsKey("fn.energy") && rows.containsKey("energy.item.label.WORKOUT"), "the first and the last row must be read")
    }

    @Test
    fun `every row of ADR 0034 section 12 equals the dictionaries in NL and EN`() {
        val rows = adrRows()
        assertEquals(emptySet(), rows.keys - Lang.NL.energy.keys, "rows without an NL word")
        assertEquals(emptySet(), Lang.NL.energy.keys - rows.keys, "NL words without a row")
        assertEquals(Lang.NL.energy.keys, Lang.EN.energy.keys, "NL and EN have the same keys")
        rows.forEach { (key, cells) ->
            assertEquals(cells.first, Lang.NL.energy[key], "NL $key")
            assertEquals(cells.second, Lang.EN.energy[key], "EN $key")
        }
    }
}
