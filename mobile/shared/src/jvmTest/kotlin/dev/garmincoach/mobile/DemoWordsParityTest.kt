package dev.garmincoach.mobile

import dev.garmincoach.mobile.i18n.EnAuth
import dev.garmincoach.mobile.i18n.EnForms
import dev.garmincoach.mobile.i18n.NlAuth
import dev.garmincoach.mobile.i18n.NlForms
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * ADR 0044 section 5.2 is the source of the demo words: every row (NL and EN) the app uses must equal the dictionary character for
 * character. `demo.note` is web-only and is not in the app. Fails (never skips) when the ADR file, the section or a row's three cells are missing.
 */
class DemoWordsParityTest {
    private fun adrRows(): Map<String, Pair<String, String>> {
        val path = System.getProperty("gc.adr44") ?: fail("system property gc.adr44 is not set")
        val file = File(path)
        if (!file.exists()) fail("ADR 0044 not found at $path")
        val lines = file.readLines()
        val section = lines.indexOfFirst { it.startsWith("#### 5.2 Words (demo)") }
        assertTrue(section >= 0, "section 5.2 not found in $path")
        val rows = linkedMapOf<String, Pair<String, String>>()
        val table = lines.drop(section + 1).dropWhile { !it.startsWith("|") }.takeWhile { it.startsWith("|") }
        for (line in table.filter { !it.startsWith("|---") }) {
            val cells = line.removePrefix("| ").removeSuffix(" |").split(" | ")
            if (cells.size != 3) fail("table row with ${cells.size} cells: $line")
            if (cells[0] == "key") continue
            rows[cells[0]] = cells[1] to cells[2]
        }
        return rows
    }

    @Test
    fun `the words table of ADR 0044 section 5 2 is found and read to its first and its last row`() {
        val rows = adrRows()
        assertTrue(rows.containsKey("demo.try") && rows.containsKey("demo.note"), "the first rows must be read: ${rows.keys}")
        assertTrue(rows.size >= 7, "rows read: ${rows.keys}")
    }

    @Test
    fun `every demo word the app uses equals the table of ADR 0044 in NL and EN`() {
        val rows = adrRows()
        val nl = mapOf(
            "demo.try" to NlAuth.demoTry, "demo.sub" to NlAuth.demoSub, "demo.unreachable" to NlAuth.demoUnreachable,
            "server.placeholder" to NlAuth.serverPlaceholder, "demo.readOnly" to NlAuth.demoReadOnly, "server.empty" to NlAuth.serverEmpty,
        )
        val en = mapOf(
            "demo.try" to EnAuth.demoTry, "demo.sub" to EnAuth.demoSub, "demo.unreachable" to EnAuth.demoUnreachable,
            "server.placeholder" to EnAuth.serverPlaceholder, "demo.readOnly" to EnAuth.demoReadOnly, "server.empty" to EnAuth.serverEmpty,
        )
        val table = rows.keys - "demo.note"
        assertEquals(emptySet(), table - nl.keys, "table rows the app does not have (NL)")
        assertEquals(emptySet(), nl.keys - table, "app words the table does not have (NL)")
        assertEquals(nl.keys, en.keys)
        nl.forEach { (key, word) -> assertEquals(rows.getValue(key).first, word, "NL $key") }
        en.forEach { (key, word) -> assertEquals(rows.getValue(key).second, word, "EN $key") }
    }

    @Test
    fun `the refusal word of the form dictionary is demo readOnly in both languages`() {
        val rows = adrRows()
        assertEquals(rows.getValue("demo.readOnly").first, NlForms["err.DEMO_READ_ONLY"])
        assertEquals(rows.getValue("demo.readOnly").second, EnForms["err.DEMO_READ_ONLY"])
    }
}
