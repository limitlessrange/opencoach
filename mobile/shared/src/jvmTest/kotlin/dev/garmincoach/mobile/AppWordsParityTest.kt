package dev.garmincoach.mobile

import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.auth
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * ADR 0019 "Words" table is the source of the app's password-change words: every `app.*` row (NL and EN) must equal the
 * dictionary character for character. Fails (never skips) when the ADR is missing or a row has no mapping.
 */
class AppWordsParityTest {
    private fun appRows(): Map<String, Pair<String, String>> {
        val path = System.getProperty("gc.adr19") ?: fail("system property gc.adr19 is not set")
        val file = File(path)
        if (!file.exists()) fail("ADR 0019 not found at $path")
        val rows = linkedMapOf<String, Pair<String, String>>()
        for (line in file.readLines().filter { it.startsWith("| app.") }) {
            val cells = line.removePrefix("| ").removeSuffix(" |").split(" | ")
            if (cells.size != 3) fail("table row with ${cells.size} cells: $line")
            rows[cells[0]] = cells[1] to cells[2]
        }
        return rows
    }

    private val mapping: Map<String, (Lang) -> String> = mapOf(
        "app.mustChange.logout" to { l -> l.auth.mustChangeLogout },
    )

    @Test
    fun `every app row of the ADR 0019 words table equals the dictionary in NL and EN`() {
        val rows = appRows()
        assertTrue(rows.isNotEmpty(), "no app.* rows found")
        assertEquals(emptySet(), rows.keys - mapping.keys, "rows without a mapping")
        assertEquals(emptySet(), mapping.keys - rows.keys, "mappings without a row")
        rows.forEach { (key, cells) ->
            val f = mapping.getValue(key)
            assertEquals(cells.first, f(Lang.NL), "NL $key")
            assertEquals(cells.second, f(Lang.EN), "EN $key")
        }
    }
}
