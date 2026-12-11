package dev.garmincoach.mobile

import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.fixedMeal
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * ADR 0022 ruling F15.8 (fixed meals) is the source of the fixed meal words: every row of its table (NL and EN) must equal the
 * dictionary character for character, and the dictionary has no key the table lacks. The test fails (never skips) when the ADR
 * file, the F15 ruling or its table is missing or when a row does not have exactly three cells.
 */
class FixedMealWordsParityTest {
    private fun adrRows(): Map<String, Pair<String, String>> {
        val path = System.getProperty("gc.adr22") ?: fail("system property gc.adr22 is not set")
        val file = File(path)
        if (!file.exists()) fail("ADR 0022 not found at $path")
        val lines = file.readLines()
        val ruling = lines.indexOfFirst { it.startsWith("- **F15 ") }
        assertTrue(ruling >= 0, "ruling F15 not found in $path")
        val header = lines.withIndex().indexOfFirst { (i, l) -> i > ruling && l.startsWith("| Key | NL | EN |") }
        assertTrue(header >= 0, "the F15.8 words table not found in $path")
        val rows = linkedMapOf<String, Pair<String, String>>()
        for (line in lines.drop(header + 1).takeWhile { it.startsWith("|") }.filter { !it.startsWith("|---") }) {
            val cells = line.removePrefix("| ").removeSuffix(" |").split(" | ")
            if (cells.size != 3) fail("table row with ${cells.size} cells: $line")
            rows[cells[0]] = cells[1] to cells[2]
        }
        return rows
    }

    @Test
    fun `the F15 words table of ADR 0022 is found and has its twelve rows`() {
        val rows = adrRows()
        assertEquals(12, rows.size, "rows read: ${rows.keys}")
        assertTrue(rows.containsKey("fixedMeal.title") && rows.containsKey("food.entry.note.FIXED"), "the first and the last row must be read")
    }

    @Test
    fun `every row of the F15 words table equals the dictionaries in NL and EN`() {
        val rows = adrRows()
        assertEquals(rows.keys, Lang.NL.fixedMeal.keys, "NL keys equal the table's")
        assertEquals(rows.keys, Lang.EN.fixedMeal.keys, "EN keys equal the table's")
        rows.forEach { (key, cells) ->
            assertEquals(cells.first, Lang.NL.fixedMeal[key], "NL $key")
            assertEquals(cells.second, Lang.EN.fixedMeal[key], "EN $key")
        }
    }
}
