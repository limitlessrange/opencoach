package dev.garmincoach.mobile

import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.builder
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * ADR 0026 section 6, the SECOND table ("Client words", 29 rows), is the source of the builder words: every row (NL and EN) must equal
 * the dictionary character for character, and the dictionary has no key the table lacks. Fails (never skips) when the ADR file, the
 * "Client words" table or a row's three cells are missing.
 */
class BuilderWordsParityTest {
    private fun adrRows(): Map<String, Pair<String, String>> {
        val path = System.getProperty("gc.adr26") ?: fail("system property gc.adr26 is not set")
        val file = File(path)
        if (!file.exists()) fail("ADR 0026 not found at $path (pass -Pgc.adr26=<path> until it is on this branch)")
        val lines = file.readLines()
        val client = lines.indexOfFirst { it.startsWith("Client words") }
        assertTrue(client >= 0, "the \"Client words\" paragraph not found in $path")
        val header = lines.withIndex().indexOfFirst { (i, l) -> i > client && l.startsWith("| Key | NL | EN |") }
        assertTrue(header >= 0, "the client words table not found in $path")
        val rows = linkedMapOf<String, Pair<String, String>>()
        for (line in lines.drop(header + 1).takeWhile { it.startsWith("|") }.filter { !it.startsWith("|---") }) {
            val cells = line.removePrefix("| ").removeSuffix(" |").split(" | ")
            if (cells.size != 3) fail("table row with ${cells.size} cells: $line")
            rows[cells[0]] = cells[1] to cells[2]
        }
        return rows
    }

    @Test
    fun `the client words table of ADR 0026 is found and has its 29 rows`() {
        val rows = adrRows()
        assertEquals(29, rows.size, "rows read: ${rows.keys}")
        assertTrue(rows.containsKey("workout.title") && rows.containsKey("focus.empty"), "the first and the last row must be read")
    }

    @Test
    fun `every row of the client words table equals the dictionaries in NL and EN`() {
        val rows = adrRows()
        assertEquals(rows.keys, Lang.NL.builder.keys, "NL keys equal the table's")
        assertEquals(rows.keys, Lang.EN.builder.keys, "EN keys equal the table's")
        rows.forEach { (key, cells) ->
            assertEquals(cells.first, Lang.NL.builder[key], "NL $key")
            assertEquals(cells.second, Lang.EN.builder[key], "EN $key")
        }
    }
}
