package dev.garmincoach.mobile

import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.cost
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * ADR 0043 section 6 is the source of the cost words: every row of its table (NL and EN, the table after the line starting `- Words (both clients`)
 * must equal the dictionary character for character, and the dictionary has no key the table lacks. Fails (never skips) when the ADR or its table
 * is missing or a row does not have exactly three cells.
 */
class CostWordsParityTest {
    private fun adrRows(): Map<String, Pair<String, String>> {
        val path = System.getProperty("gc.adr43") ?: fail("system property gc.adr43 is not set")
        val file = File(path)
        if (!file.exists()) fail("ADR 0043 not found at $path")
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
    fun `the words table of ADR 0043 section 6 is found and has its 21 rows`() {
        val rows = adrRows()
        assertEquals(21, rows.size, "rows read: ${rows.keys}")
        assertTrue(rows.containsKey("model.cost.title") && rows.containsKey("model.price.invalid"), "the first and the last row must be read")
    }

    @Test
    fun `every row of ADR 0043 equals the dictionaries in NL and EN`() {
        val rows = adrRows()
        assertEquals(emptySet(), rows.keys - Lang.NL.cost.keys, "rows without an NL word")
        assertEquals(emptySet(), Lang.NL.cost.keys - rows.keys, "NL words without a row")
        assertEquals(Lang.NL.cost.keys, Lang.EN.cost.keys, "NL and EN have the same keys")
        rows.forEach { (key, cells) ->
            assertEquals(cells.first, Lang.NL.cost[key], "NL $key")
            assertEquals(cells.second, Lang.EN.cost[key], "EN $key")
        }
    }
}
