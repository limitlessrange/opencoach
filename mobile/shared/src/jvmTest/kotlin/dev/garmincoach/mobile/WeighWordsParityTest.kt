package dev.garmincoach.mobile

import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.weigh
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * `docs/design/v4/weigh-days.md` section 6 (design D80, ADR 0022 F25) is the source of the weigh words: every row of its table must equal the
 * dictionary character for character, in NL and EN, and the dictionary has no key the table lacks. The R-1 rewrites of T2's words are rows of notifications.md
 * section 6.1 and are checked by NotifyWordsParityTest. Fails (never skips) when the
 * file, the section, the table or a row's three cells are missing.
 */
class WeighWordsParityTest {
    private fun lines(): List<String> {
        val path = System.getProperty("gc.weigh") ?: fail("system property gc.weigh is not set")
        val file = File(path)
        if (!file.exists()) fail("docs/design/v4/weigh-days.md not found at $path")
        return file.readLines()
    }

    private fun section6(lines: List<String>): List<String> {
        val from = lines.indexOfFirst { it.startsWith("## 6. Words") }
        assertTrue(from >= 0, "section 6 not found")
        val next = lines.drop(from + 1).indexOfFirst { it.startsWith("## ") }
        return lines.drop(from + 1).let { if (next >= 0) it.take(next) else it }
    }

    private fun rows(): Map<String, Pair<String, String>> {
        val table = section6(lines()).dropWhile { !it.startsWith("|") }.takeWhile { it.startsWith("|") }
        assertTrue(table.size > 2, "the table of section 6 is missing or empty")
        val rows = linkedMapOf<String, Pair<String, String>>()
        for (line in table.filter { !it.startsWith("|---") }) {
            val cells = line.removePrefix("| ").removeSuffix(" |").split(" | ")
            if (cells.size != 3) fail("table row with ${cells.size} cells: $line")
            if (cells[0] == "key" && cells[1] == "NL" && cells[2] == "EN") continue
            rows[cells[0]] = cells[1] to cells[2]
        }
        return rows
    }

    @Test
    fun `the word table of section 6 is found with its first and last rows`() {
        val rows = rows()
        assertEquals(12, rows.size, "rows read: ${rows.keys}")
        assertTrue(rows.containsKey("profile.weighDays") && rows.containsKey("notify.weigh.planNote"), "first and last row")
    }

    @Test
    fun `every row of the table equals the dictionaries in NL and EN`() {
        val rows = rows()
        assertEquals(rows.keys, Lang.NL.weigh.keys, "NL keys equal the table's")
        assertEquals(rows.keys, Lang.EN.weigh.keys, "EN keys equal the table's")
        rows.forEach { (key, cells) ->
            assertEquals(cells.first, Lang.NL.weigh[key], "NL $key")
            assertEquals(cells.second, Lang.EN.weigh[key], "EN $key")
        }
    }
}
