package dev.opencoach.mobile

import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.NOTIFY_WEB_ONLY
import dev.opencoach.mobile.i18n.notify
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * `docs/design/v4/notifications.md` sections 6.1 (settings) and 6.2 (feel block) are the source of the Meldingen words (frozen by ADR 0031
 * section 10): every row the app shows must equal the dictionary character for character, in NL and EN, and the dictionary has no key the
 * tables lack. The rows the app leaves out are the web-only ones, listed in [NOTIFY_WEB_ONLY] and pinned here, so a new row in the document
 * fails this test until someone decides. Fails (never skips) when the file, a section or a row's three cells are missing.
 */
class NotifyWordsParityTest {
    private val sections = listOf("### 6.1 " to "section 6.1", "### 6.2 " to "section 6.2")

    private fun table(property: String, heading: String, name: String, rows: MutableMap<String, Pair<String, String>>) {
        val path = System.getProperty(property) ?: fail("system property $property is not set")
        val file = File(path)
        if (!file.exists()) fail("$name: file not found at $path")
        val lines = file.readLines()
        val from = lines.indexOfFirst { it.startsWith(heading) }
        assertTrue(from >= 0, "$name not found in $path")
        val table = lines.drop(from + 1).dropWhile { !it.startsWith("|") }.takeWhile { it.startsWith("|") }
        assertTrue(table.size > 2, "the table of $name is missing or empty")
        for (line in table.filter { !it.startsWith("|---") }) {
            val cells = line.removePrefix("| ").removeSuffix(" |").split(" | ")
            if (cells.size != 3) fail("table row with ${cells.size} cells: $line")
            if (cells[0] == "key" && cells[1] == "NL" && cells[2] == "EN") continue
            rows[cells[0]] = cells[1] to cells[2]
        }
    }

    /** Sections 6.1 and 6.2 of the web's table, then the app's own words (ADR 0050 A2): section 8 of the app-notifications design. */
    private fun rows(): Map<String, Pair<String, String>> {
        val rows = linkedMapOf<String, Pair<String, String>>()
        for ((heading, name) in sections) table("gc.notify", heading, name, rows)
        table("gc.notifyApp", "## 8. Words", "section 8 of the app-notifications design", rows)
        return rows
    }

    @Test
    fun `the app words of section 8 are in the table with the second privacy paragraph`() {
        val rows = rows()
        assertEquals(true, rows.containsKey("notify.app.title") && rows.containsKey("notify.privacy.app"), "first and last row of the app table")
        assertEquals(false, rows.containsKey("notify.app.hint"), "the hint line is gone from the table")
        assertEquals(false, "notify.app.hint" in Lang.NL.notify.keys || "notify.app.hint" in Lang.EN.notify.keys, "and from the dictionaries")
    }

    @Test
    fun `the word tables of sections 6-1 and 6-2 are found with their first and last rows`() {
        val rows = rows()
        assertEquals(true, rows.containsKey("notify.title") && rows.containsKey("notify.loadError"), "first and last row of section 6.1")
        assertEquals(true, rows.containsKey("feel.title") && rows.containsKey("feel.deleteConfirm"), "first and last row of section 6.2")
        assertEquals(true, rows.size > 90, "rows read: ${rows.size}")
    }

    @Test
    fun `every row the app shows equals the dictionaries in NL and EN`() {
        val rows = rows()
        val shown = rows.filterKeys { it !in NOTIFY_WEB_ONLY }
        assertEquals(shown.keys, Lang.NL.notify.keys, "NL keys equal the table's")
        assertEquals(shown.keys, Lang.EN.notify.keys, "EN keys equal the table's")
        shown.forEach { (key, cells) ->
            assertEquals(cells.first, Lang.NL.notify[key], "NL $key")
            assertEquals(cells.second, Lang.EN.notify[key], "EN $key")
        }
    }

    @Test
    fun `the rows left out are exactly the web-only ones`() {
        val rows = rows()
        assertEquals(NOTIFY_WEB_ONLY, rows.keys.filter { it in NOTIFY_WEB_ONLY }.toSet(), "every web-only key is a row of the table")
        val leftOut = rows.keys - Lang.NL.notify.keys
        assertEquals(NOTIFY_WEB_ONLY, leftOut, "a row of the document that the app neither shows nor lists as web-only")
    }

    @Test
    fun `the placeholders of every word are filled by the helpers`() {
        val w = Lang.NL.notify
        assertEquals("Stil tot morgen 07:00", w.w("notify.root.paused", "when" to "morgen 07:00"))
        assertEquals("Elke week", w.w("notify.weigh.value", "cadence" to "Elke week"))
        assertEquals("37 van 200", w.w("feel.count", "n" to "37"))
        assertEquals("Opgeslagen: Zwaar", w.w("feel.saved", "feel" to "Zwaar"))
    }
}
