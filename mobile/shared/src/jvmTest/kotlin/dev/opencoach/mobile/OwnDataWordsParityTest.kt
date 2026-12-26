package dev.opencoach.mobile

import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.ownData
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * ADR 0049 `### 1.5 Words` is the source of the download and delete words: every row of its first table (NL and EN) equals the dictionary
 * character for character, and the dictionary has no key the table lacks. `export.started` is the web's line (the app's button is busy
 * instead), so it is the one row the app does not carry. Fails (never skips) when the ADR or its table is missing or a row is malformed.
 */
class OwnDataWordsParityTest {
    private val webOnly = setOf("export.started")

    private fun adrRows(): Map<String, Pair<String, String>> {
        val path = System.getProperty("gc.adr49") ?: fail("system property gc.adr49 is not set")
        val file = File(path)
        if (!file.exists()) fail("ADR 0049 not found at $path")
        val lines = file.readLines()
        val heading = lines.indexOfFirst { it.startsWith("### 1.5 Words") }
        assertTrue(heading >= 0, "the heading '### 1.5 Words' not found in $path")
        val header = lines.drop(heading + 1).indexOfFirst { it.startsWith("| Key | NL | EN |") }.let { if (it < 0) -1 else it + heading + 1 }
        assertTrue(header >= 0, "the words table not found after '### 1.5 Words' in $path")
        val rows = linkedMapOf<String, Pair<String, String>>()
        for (line in lines.drop(header + 1).takeWhile { it.startsWith("|") }.filter { !it.startsWith("|---") }) {
            val cells = line.removePrefix("| ").removeSuffix(" |").split(" | ")
            if (cells.size != 3) fail("table row with ${cells.size} cells: $line")
            rows[cells[0]] = decodeAdrCell(cells[1]) to decodeAdrCell(cells[2])
        }
        return rows
    }

    @Test
    fun `the words table of ADR 0049 section 1-5 is found and has its 28 rows`() {
        val rows = adrRows()
        assertEquals(28, rows.size, "rows read: ${rows.keys}")
        assertTrue(rows.containsKey("account.password") && rows.containsKey("delete.lastAdmin"), "the first and the last row must be read")
    }

    @Test
    fun `every row of ADR 0049 section 1-5 equals the dictionaries in NL and EN`() {
        val rows = adrRows()
        val app = rows.keys - webOnly
        assertEquals(emptySet(), app - Lang.NL.ownData.keys, "rows without an NL word")
        assertEquals(emptySet(), Lang.NL.ownData.keys - rows.keys, "NL words without a row")
        assertEquals(Lang.NL.ownData.keys, Lang.EN.ownData.keys, "NL and EN have the same keys")
        app.forEach { key ->
            val cells = rows.getValue(key)
            assertEquals(cells.first, Lang.NL.ownData[key], "NL $key")
            assertEquals(cells.second, Lang.EN.ownData[key], "EN $key")
        }
    }
}
