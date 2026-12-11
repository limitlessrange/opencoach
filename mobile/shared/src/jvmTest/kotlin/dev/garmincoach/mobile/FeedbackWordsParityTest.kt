package dev.garmincoach.mobile

import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.feedback
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * ADR 0032 section 8.1 is the source of the feedback words: every row of its table (NL and EN) must equal the dictionary character for
 * character, and the dictionary has no key the table lacks. Fails (never skips) when the ADR or its table is missing.
 */
class FeedbackWordsParityTest {
    private fun adrRows(): Map<String, Pair<String, String>> {
        val path = System.getProperty("gc.adr32") ?: fail("system property gc.adr32 is not set")
        val file = File(path)
        if (!file.exists()) fail("ADR 0032 not found at $path")
        val lines = file.readLines()
        val header = lines.indexOfFirst { it.startsWith("| key | NL | EN |") }
        assertTrue(header >= 0, "the words table not found in $path")
        val rows = linkedMapOf<String, Pair<String, String>>()
        for (line in lines.drop(header + 1).takeWhile { it.startsWith("|") }.filter { !it.startsWith("|---") }) {
            val cells = line.removePrefix("| ").removeSuffix(" |").split(" | ")
            if (cells.size != 3) fail("table row with ${cells.size} cells: $line")
            rows[cells[0]] = cells[1] to cells[2]
        }
        return rows
    }

    @Test
    fun `the words table of ADR 0032 is found and has its twenty rows`() {
        val rows = adrRows()
        assertEquals(20, rows.size, "rows read: ${rows.keys}")
        assertEquals("feedback.group", rows.keys.first(), "the first row must be read")
        assertEquals("feedback.error.PHOTO_INVALID", rows.keys.last(), "the last row must be read")
    }

    @Test
    fun `every row of ADR 0032 equals the dictionaries in NL and EN`() {
        val rows = adrRows()
        assertEquals(emptySet(), rows.keys - Lang.NL.feedback.keys, "rows without an NL word")
        assertEquals(emptySet(), Lang.NL.feedback.keys - rows.keys, "NL words without a row")
        assertEquals(Lang.NL.feedback.keys, Lang.EN.feedback.keys, "NL and EN have the same keys")
        rows.forEach { (key, cells) ->
            assertEquals(cells.first, Lang.NL.feedback[key], "NL $key")
            assertEquals(cells.second, Lang.EN.feedback[key], "EN $key")
        }
    }
}
