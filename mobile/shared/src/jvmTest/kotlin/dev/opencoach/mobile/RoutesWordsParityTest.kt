package dev.opencoach.mobile

import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.routes
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.fail

/**
 * ADR 0046 section 2.4: the rows `route.cut` and `routes.*` of its words table equal the dictionary character for character (NL and EN), and the
 * dictionary has no key the table lacks. Fails (never skips) when the ADR or a row is missing or malformed.
 */
class RoutesWordsParityTest {
    private val expectedKeys = setOf("route.cut", "routes.title", "routes.note", "routes.confirm", "routes.confirmVerb")

    private fun adrRows(): Map<String, Pair<String, String>> {
        val path = System.getProperty("gc.adr46") ?: fail("system property gc.adr46 is not set")
        val file = File(path)
        if (!file.exists()) fail("ADR 0046 not found at $path")
        val rows = linkedMapOf<String, Pair<String, String>>()
        for (raw in file.readLines()) {
            val line = raw.trim()
            if (!line.startsWith("| route.cut |") && !line.startsWith("| routes.")) continue
            val cells = line.removePrefix("| ").removeSuffix(" |").split(" | ")
            if (cells.size != 3) fail("table row with ${cells.size} cells: $line")
            rows[cells[0]] = decodeAdrCell(cells[1]) to decodeAdrCell(cells[2])
        }
        return rows
    }

    @Test
    fun `the routes rows of ADR 0046 section 2-4 are found and are the five keys`() {
        assertEquals(expectedKeys, adrRows().keys)
    }

    @Test
    fun `every routes row of ADR 0046 equals the dictionaries in NL and EN`() {
        val rows = adrRows()
        assertEquals(rows.keys, Lang.NL.routes.keys, "NL keys")
        assertEquals(rows.keys, Lang.EN.routes.keys, "EN keys")
        rows.forEach { (key, cells) ->
            assertEquals(cells.first, Lang.NL.routes[key], "NL $key")
            assertEquals(cells.second, Lang.EN.routes[key], "EN $key")
        }
    }
}
