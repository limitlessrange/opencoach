package dev.garmincoach.mobile

import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.deviceCalendar
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * ADR 0023 section 8 is the source of the phone-calendar words: every row (NL and EN) must equal the dictionary character for character,
 * and the dictionary has no key the table lacks. Fails (never skips) when the ADR file, the section or a row's three cells are missing.
 */
class DeviceCalendarWordsParityTest {
    private fun adrRows(): Map<String, Pair<String, String>> {
        val path = System.getProperty("gc.adr23") ?: fail("system property gc.adr23 is not set")
        val file = File(path)
        if (!file.exists()) fail("ADR 0023 not found at $path")
        val lines = file.readLines()
        val section = lines.indexOfFirst { it.startsWith("### 8. Words") }
        assertTrue(section >= 0, "section 8 not found in $path")
        val rows = linkedMapOf<String, Pair<String, String>>()
        val table = lines.drop(section + 1).dropWhile { !it.startsWith("|") }.takeWhile { it.startsWith("|") }
        for (line in table.filter { !it.startsWith("|---") }) {
            val cells = line.removePrefix("| ").removeSuffix(" |").split(" | ")
            if (cells.size != 3) fail("table row with ${cells.size} cells: $line")
            if (cells[0] == "Key") continue
            rows[cells[0]] = cells[1] to cells[2]
        }
        return rows
    }

    @Test
    fun `the words table of ADR 0023 section 8 is found and has its 20 rows`() {
        val rows = adrRows()
        assertEquals(20, rows.size, "rows read: ${rows.keys}")
        assertTrue(rows.containsKey("calendar.device.title") && rows.containsKey("err.TOO_MANY_DEVICES"), "the first and the last row must be read")
    }

    @Test
    fun `every row of ADR 0023 section 8 equals the dictionaries in NL and EN`() {
        val rows = adrRows()
        assertEquals(rows.keys, Lang.NL.deviceCalendar.keys, "NL keys equal the table's")
        assertEquals(rows.keys, Lang.EN.deviceCalendar.keys, "EN keys equal the table's")
        rows.forEach { (key, cells) ->
            assertEquals(cells.first, Lang.NL.deviceCalendar[key], "NL $key")
            assertEquals(cells.second, Lang.EN.deviceCalendar[key], "EN $key")
        }
    }
}
