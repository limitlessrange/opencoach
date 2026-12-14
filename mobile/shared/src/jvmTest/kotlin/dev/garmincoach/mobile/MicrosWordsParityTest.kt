package dev.garmincoach.mobile

import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.micros
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * ADR 0041 section 8 is the source of the vitamins and minerals words: every row of its table (NL and EN, the table after the line starting
 * `- Words (both clients`) must equal the dictionary character for character, and the dictionary has no key the table lacks. Fails (never
 * skips) when the ADR or its table is missing or a row does not have exactly three cells.
 */
class MicrosWordsParityTest {
    private fun adrRows(): Map<String, Pair<String, String>> {
        val path = System.getProperty("gc.adr41") ?: fail("system property gc.adr41 is not set")
        val file = File(path)
        if (!file.exists()) fail("ADR 0041 not found at $path")
        val lines = file.readLines()
        val intro = lines.indexOfFirst { it.startsWith("- Words (both clients") }
        assertTrue(intro >= 0, "the line starting '- Words (both clients' not found in $path")
        val header = lines.drop(intro + 1).indexOfFirst { it.startsWith("| key | NL | EN |") }.let { if (it < 0) -1 else it + intro + 1 }
        assertTrue(header >= 0, "the words table not found after the intro line in $path")
        val rows = linkedMapOf<String, Pair<String, String>>()
        for (line in lines.drop(header + 1).takeWhile { it.startsWith("|") }.filter { !it.startsWith("|---") }) {
            val cells = line.removePrefix("| ").removeSuffix(" |").split(" | ")
            if (cells.size != 3) fail("table row with ${cells.size} cells: $line")
            rows[cells[0]] = decodeAdrCell(cells[1]) to decodeAdrCell(cells[2])
        }
        return rows
    }

    @Test
    fun `the words table of ADR 0041 section 8 is found and has its 38 rows`() {
        val rows = adrRows()
        assertEquals(38, rows.size, "rows read: ${rows.keys}")
        assertTrue(rows.containsKey("food.micros.title") && rows.containsKey("food.micro.salt"), "the first and the last row must be read")
    }

    @Test
    fun `every row of ADR 0041 equals the dictionaries in NL and EN`() {
        val rows = adrRows()
        assertEquals(emptySet(), rows.keys - Lang.NL.micros.keys, "rows without an NL word")
        assertEquals(emptySet(), Lang.NL.micros.keys - rows.keys, "NL words without a row")
        assertEquals(Lang.NL.micros.keys, Lang.EN.micros.keys, "NL and EN have the same keys")
        rows.forEach { (key, cells) ->
            assertEquals(cells.first, Lang.NL.micros[key], "NL $key")
            assertEquals(cells.second, Lang.EN.micros[key], "EN $key")
        }
    }
}
