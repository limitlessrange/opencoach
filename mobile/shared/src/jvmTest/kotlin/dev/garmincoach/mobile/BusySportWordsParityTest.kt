package dev.garmincoach.mobile

import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.busySportWords
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * ADR 0023 section 9 is the source of the sport words of a busy span (second table, rows `busy.*`): each row (NL and EN) must equal the
 * dictionary character for character, and the dictionary has no key the table lacks. Fails (never skips) when the ADR or its section is missing.
 */
class BusySportWordsParityTest {
    private fun adrRows(): Map<String, Pair<String, String>> {
        val path = System.getProperty("gc.adr23") ?: fail("system property gc.adr23 is not set")
        val file = File(path)
        if (!file.exists()) fail("ADR 0023 not found at $path")
        val lines = file.readLines()
        val section = lines.indexOfFirst { it.startsWith("### 9. Sport in the calendar") }
        assertTrue(section >= 0, "section 9 not found in $path")
        val end = lines.drop(section + 1).indexOfFirst { it.startsWith("## ") }.let { if (it < 0) lines.size else section + 1 + it }
        val rows = linkedMapOf<String, Pair<String, String>>()
        // The section's first table is the classification (not words); only the rows whose key starts with `busy.` are words.
        for (line in lines.subList(section + 1, end).filter { it.startsWith("| busy.") }) {
            val cells = line.trim().removePrefix("| ").removeSuffix(" |").split(" | ")
            if (cells.size != 3) fail("table row with ${cells.size} cells: $line")
            rows[cells[0]] = cells[1] to cells[2]
        }
        return rows
    }

    @Test
    fun `the words table of ADR 0023 section 9 is found and has its 2 rows`() {
        val rows = adrRows()
        assertEquals(setOf("busy.sport.OTHER", "busy.sportSpoken"), rows.keys)
    }

    @Test
    fun `every row of ADR 0023 section 9 equals the dictionaries in NL and EN`() {
        val rows = adrRows()
        assertEquals(rows.keys, Lang.NL.busySportWords.keys, "NL keys equal the table's")
        assertEquals(rows.keys, Lang.EN.busySportWords.keys, "EN keys equal the table's")
        rows.forEach { (key, cells) ->
            assertEquals(cells.first, Lang.NL.busySportWords[key], "NL $key")
            assertEquals(cells.second, Lang.EN.busySportWords[key], "EN $key")
        }
    }
}
