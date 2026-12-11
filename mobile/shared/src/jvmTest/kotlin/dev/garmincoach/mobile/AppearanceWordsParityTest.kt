package dev.garmincoach.mobile

import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.appearance
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * ADR 0034 section 17 (V5-2) is the source of the colour-mode and accent words: every row of its table (NL and EN) must equal the
 * dictionary character for character, and the dictionary has no key the table lacks. Fails (never skips) when the ADR, the section or a
 * row's three cells are missing.
 */
class AppearanceWordsParityTest {
    private fun adrRows(): Map<String, Pair<String, String>> {
        val path = System.getProperty("gc.adr34") ?: fail("system property gc.adr34 is not set")
        val file = File(path)
        if (!file.exists()) fail("ADR 0034 not found at $path")
        val lines = file.readLines()
        val from = lines.indexOfFirst { it.startsWith("### 17.") }
        assertTrue(from >= 0, "section 17 not found in $path")
        val to = lines.withIndex().firstOrNull { (i, l) -> i > from && l.startsWith("#") }?.index ?: lines.size
        val rows = linkedMapOf<String, Pair<String, String>>()
        for (line in lines.subList(from, to).filter { it.startsWith("| display.") }) {
            val cells = line.removePrefix("| ").removeSuffix(" |").split(" | ")
            if (cells.size != 3) fail("table row with ${cells.size} cells: $line")
            rows[cells[0]] = decodeAdrCell(cells[1]) to decodeAdrCell(cells[2])
        }
        return rows
    }

    @Test
    fun `the words table of ADR 0034 section 17 is found and has its ten rows`() {
        val rows = adrRows()
        assertEquals(10, rows.size, "rows read: ${rows.keys}")
        assertTrue(rows.containsKey("display.mode") && rows.containsKey("display.accent.pulse"), "the first and the last row must be read")
    }

    @Test
    fun `every row of ADR 0034 section 17 equals the dictionaries in NL and EN`() {
        val rows = adrRows()
        assertEquals(rows.keys, Lang.NL.appearance.keys, "NL keys equal the table's")
        assertEquals(rows.keys, Lang.EN.appearance.keys, "EN keys equal the table's")
        rows.forEach { (key, cells) ->
            assertEquals(cells.first, Lang.NL.appearance[key], "NL $key")
            assertEquals(cells.second, Lang.EN.appearance[key], "EN $key")
        }
    }
}
