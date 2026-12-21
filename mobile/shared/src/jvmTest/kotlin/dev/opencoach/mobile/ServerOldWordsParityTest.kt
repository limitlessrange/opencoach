package dev.opencoach.mobile

import dev.opencoach.mobile.i18n.EnAuth
import dev.opencoach.mobile.i18n.NlAuth
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The `serverOld.*` words of ADR 0044 section 4 (BL-005 ruling) equal the dictionary character for character, NL and EN. The table's
 * `{version}` and `{minimum}` stand for the two values. Fails (never skips) when the ADR, the rows or a row's three cells are missing.
 */
class ServerOldWordsParityTest {
    private fun rows(): Map<String, Pair<String, String>> {
        val path = System.getProperty("gc.adr44") ?: fail("system property gc.adr44 is not set")
        val file = File(path)
        if (!file.exists()) fail("ADR 0044 not found at $path")
        val rows = linkedMapOf<String, Pair<String, String>>()
        for (line in file.readLines().filter { it.trim().startsWith("| `serverOld.") }) {
            val cells = line.trim().removePrefix("| ").removeSuffix(" |").split(" | ")
            if (cells.size != 3) fail("table row with ${cells.size} cells: $line")
            rows[cells[0].trim('`')] = cells[1] to cells[2]
        }
        return rows
    }

    @Test
    fun `the five serverOld rows are read from the ADR`() {
        assertEquals(setOf("serverOld.title", "serverOld.body", "serverOld.bodyUnknown", "serverOld.how", "serverOld.notYours"), rows().keys)
    }

    @Test
    fun `every serverOld word equals the table of ADR 0044 in NL and EN`() {
        val rows = rows()
        assertTrue(rows.isNotEmpty())
        fun check(index: Int, d: dev.opencoach.mobile.i18n.AuthDict) {
            fun cell(key: String) = rows.getValue(key).toList()[index]
            assertEquals(cell("serverOld.title"), d.serverOldTitle)
            assertEquals(cell("serverOld.body"), d.serverOldBody("{version}", "{minimum}"))
            assertEquals(cell("serverOld.bodyUnknown"), d.serverOldBodyUnknown("{minimum}"))
            assertEquals(cell("serverOld.how"), d.serverOldHow)
            assertEquals(cell("serverOld.notYours"), d.serverOldNotYours)
        }
        check(0, NlAuth)
        check(1, EnAuth)
    }
}
