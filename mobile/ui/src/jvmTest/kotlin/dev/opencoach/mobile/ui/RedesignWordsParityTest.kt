package dev.opencoach.mobile.ui

import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.ui.i18n.redesign
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * ADR 0024 section 6 is the source of the app-only redesign words: every row of its table (NL and EN) must equal the
 * dictionary character for character, and the dictionary has no key the table lacks. The test fails (never skips) when the
 * ADR file or its section 6 is missing or when a row does not have exactly three cells.
 */
class RedesignWordsParityTest {
    private fun adrRows(): Map<String, Pair<String, String>> {
        val path = System.getProperty("gc.adr24") ?: fail("system property gc.adr24 is not set")
        val file = File(path)
        if (!file.exists()) fail("ADR 0024 not found at $path")
        val lines = file.readLines()
        val rows = linkedMapOf<String, Pair<String, String>>()
        // Section 6 and, as the words live with their ruling, section 4.3 (the nine checkin.* words) and 4.5 (today.goal.*, today.more*).
        for ((start, name) in listOf("## 6." to "section 6", "### 4.3" to "section 4.3", "### 4.5" to "section 4.5")) {
            val from = lines.indexOfFirst { it.startsWith(start) }
            assertTrue(from >= 0, "$name not found in $path")
            val next = lines.drop(from + 1).indexOfFirst { it.startsWith("## ") || it.startsWith("### ") }
            val to = if (next < 0) lines.size else from + 1 + next
            for (line in lines.subList(from, to).filter { it.startsWith("|") && !it.startsWith("|---") }) {
                val cells = line.removePrefix("| ").removeSuffix(" |").split(" | ")
                if (cells.size != 3) fail("table row with ${cells.size} cells: $line")
                if (cells[0] == "Key" && cells[1] == "NL" && cells[2] == "EN") continue
                rows[cells[0]] = cells[1] to cells[2]
            }
        }
        return rows
    }

    @Test
    fun `the words tables of ADR 0024 sections 6 and 4-3 and 4-5 are found and have all their rows`() {
        val rows = adrRows()
        // 9 of section 6, 18 of section 4.3 (amended 2026-12-17: BL-263 and BL-264 added the all-spots, refused and hint words; 2026-12-24, #211: failedOffline), 4 of section 4.5.
        assertEquals(31, rows.size, "rows read: ${rows.keys}")
        assertTrue(rows.containsKey("settings.adminGroup") && rows.containsKey("disclosure.collapsed"), "the first and the last row of section 6 must be read")
        assertTrue(rows.containsKey("disclosure.expanded"), "both disclosure rows of section 6 must be read")
        assertTrue(
            rows.keys.containsAll(
                listOf(
                    "checkin.askCoach", "checkin.counts", "checkin.provisional", "checkin.saved", "checkin.savedProvisional", "checkin.savedShort", "checkin.moreSpot", "checkin.moreSpots",
                    "checkin.allSpots", "checkin.allOnce", "checkin.allSaved", "checkin.allFailedOne", "checkin.allFailed", "checkin.failed", "checkin.failedOffline", "checkin.refused", "checkin.alsoToday", "checkin.tapOther",
                ),
            ),
            "all eighteen rows of section 4.3 must be read",
        )
        assertFalse(rows.containsKey("checkin.self"), "the compact card and its word are gone")
        assertTrue(rows.keys.containsAll(listOf("today.goal.toGo", "today.goal.reached", "today.more", "today.more.sub")), "all four rows of section 4.5 must be read")
    }

    @Test
    fun `every row of ADR 0024 section 6 equals the dictionaries in NL and EN`() {
        val rows = adrRows()
        assertEquals(rows.keys, Lang.NL.redesign.keys, "NL keys equal the table's")
        assertEquals(rows.keys, Lang.EN.redesign.keys, "EN keys equal the table's")
        rows.forEach { (key, cells) ->
            assertEquals(cells.first, Lang.NL.redesign[key], "NL $key")
            assertEquals(cells.second, Lang.EN.redesign[key], "EN $key")
        }
    }

    @Test
    fun `the stepper label fills its placeholder`() {
        assertEquals("Minuten verlagen", Lang.NL.redesign.w("stepper.decrease", "label" to "Minuten"))
        assertEquals("Minutes, increase", Lang.EN.redesign.w("stepper.increase", "label" to "Minutes"))
    }
}
