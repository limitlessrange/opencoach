package dev.opencoach.mobile

import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.SecondDict
import dev.opencoach.mobile.i18n.second
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * ADR 0049 `### 3.7 Words (#47)` is the source of the Apparaten and Tweede stap words: every row of its table (NL and EN) equals the dictionary
 * character for character, and the dictionary has no key the table lacks except [SecondDict.APP_ONLY]. Fails (never skips) when the ADR or its
 * table is missing or a row is malformed.
 */
class SecondWordsParityTest {
    private fun adrRows(): Map<String, Pair<String, String>> {
        val path = System.getProperty("gc.adr49") ?: fail("system property gc.adr49 is not set")
        val file = File(path)
        if (!file.exists()) fail("ADR 0049 not found at $path")
        val lines = file.readLines()
        val heading = lines.indexOfFirst { it.startsWith("### 3.7 Words") }
        assertTrue(heading >= 0, "the heading '### 3.7 Words' not found in $path")
        val header = lines.drop(heading + 1).indexOfFirst { it.startsWith("| Key | NL | EN |") }.let { if (it < 0) -1 else it + heading + 1 }
        assertTrue(header >= 0, "the words table not found after '### 3.7 Words' in $path")
        val rows = linkedMapOf<String, Pair<String, String>>()
        for (line in lines.drop(header + 1).takeWhile { it.startsWith("|") }.filter { !it.startsWith("|---") }) {
            val cells = line.removePrefix("| ").removeSuffix(" |").split(" | ")
            if (cells.size != 3) fail("table row with ${cells.size} cells: $line")
            rows[cells[0]] = decodeAdrCell(cells[1]) to decodeAdrCell(cells[2])
        }
        return rows
    }

    @Test
    fun `the words table of ADR 0049 section 3-7 is found and has its 59 rows`() {
        val rows = adrRows()
        assertEquals(59, rows.size, "rows read: ${rows.keys}")
        assertTrue(rows.containsKey("second.title") && rows.containsKey("security.secondFactor.act"), "the first and the last row must be read")
    }

    @Test
    fun `every row of ADR 0049 section 3-7 equals the dictionaries in NL and EN`() {
        val rows = adrRows()
        assertEquals(emptySet(), rows.keys - Lang.NL.second.keys, "rows without an NL word")
        assertEquals(emptySet(), Lang.NL.second.keys - rows.keys - SecondDict.APP_ONLY, "NL words without a row")
        assertEquals(Lang.NL.second.keys, Lang.EN.second.keys, "NL and EN have the same keys")
        rows.forEach { (key, cells) ->
            assertEquals(cells.first, Lang.NL.second[key], "NL $key")
            assertEquals(cells.second, Lang.EN.second[key], "EN $key")
        }
    }

    @Test
    fun `the special sentences under the table are the ones of the ADR`() {
        assertEquals("Nog 1 herstelcode over. Maak nieuwe.", Lang.NL.second["second.codesOne"])
        assertEquals("1 recovery code left. Make new ones.", Lang.EN.second["second.codesOne"])
        assertEquals("Je hebt geen herstelcodes meer. Maak nieuwe.", Lang.NL.second["second.codesNone"])
        assertEquals("You have no recovery codes left. Make new ones.", Lang.EN.second["second.codesNone"])
    }
}
