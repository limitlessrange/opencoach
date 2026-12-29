package dev.opencoach.mobile

import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.onboarding
import dev.opencoach.mobile.i18n.planning
import dev.opencoach.mobile.i18n.weekMessage
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * ADR 0051 `### 9.1. Words of step 1` is the source of the help-with-planning words: every row (NL and EN) equals the dictionary character for
 * character, and the dictionary has no key the table lacks. Fails (never skips) when the ADR, its section or a row is missing or malformed.
 * `fn.week.on` is held to ADR 0033 section 12 by `OnboardingWordsParityTest`; the two cells of the look (M3) are pinned once more here.
 */
class PlanningWordsParityTest {
    private fun adrRows(start: String = "### 9.1.", end: String = "### 9.2."): Map<String, Pair<String, String>> {
        val path = System.getProperty("gc.adr51") ?: fail("system property gc.adr51 is not set")
        val file = File(path)
        if (!file.exists()) fail("ADR 0051 not found at $path")
        val lines = file.readLines()
        val from = lines.indexOfFirst { it.startsWith(start) }
        val to = lines.indexOfFirst { it.startsWith(end) }
        assertTrue(from in 0 until to, "section $start not found in $path")
        val rows = linkedMapOf<String, Pair<String, String>>()
        for (line in lines.subList(from, to).filter { it.startsWith("|") && !it.startsWith("|---") }) {
            val cells = line.removePrefix("| ").removeSuffix(" |").split(" | ")
            if (cells.size != 3) fail("table row with ${cells.size} cells: $line")
            if (cells[0] == "key" && cells[1] == "NL" && cells[2] == "EN") continue
            rows[cells[0]] = decodeAdrCell(cells[1]) to decodeAdrCell(cells[2])
        }
        return rows
    }

    @Test
    fun `the table of section 9-1 is found and has its 21 rows`() {
        val rows = adrRows()
        assertEquals(21, rows.size, "rows read: ${rows.keys}")
        assertTrue(rows.containsKey("planning.question") && rows.containsKey("planning.done.off"), "the first and the last row must be read")
    }

    @Test
    fun `every row of section 9-1 equals the dictionaries in NL and EN, and they hold no other key`() {
        val rows = adrRows()
        assertEquals(emptySet(), rows.keys - Lang.NL.planning.keys, "rows without an NL word")
        assertEquals(emptySet(), Lang.NL.planning.keys - rows.keys, "NL words without a row")
        assertEquals(Lang.NL.planning.keys, Lang.EN.planning.keys, "NL and EN have the same keys")
        rows.forEach { (key, cells) ->
            assertEquals(cells.first, Lang.NL.planning[key], "NL $key")
            assertEquals(cells.second, Lang.EN.planning[key], "EN $key")
        }
    }

    private fun stepTwoRows() = adrRows("### 9.2.", "## 10.")

    @Test
    fun `the table of section 9-2 is found and has its 34 rows`() {
        val rows = stepTwoRows()
        assertEquals(34, rows.size, "rows read: ${rows.keys}")
        assertTrue(rows.containsKey("week.msg.from.coach") && rows.containsKey("planning.resumed"), "the first and the last row must be read")
    }

    @Test
    fun `every row of section 9-2 equals the dictionaries in NL and EN, and they hold no other key`() {
        val rows = stepTwoRows()
        assertEquals(emptySet(), rows.keys - Lang.NL.weekMessage.keys, "rows without an NL word")
        assertEquals(emptySet(), Lang.NL.weekMessage.keys - rows.keys, "NL words without a row")
        assertEquals(Lang.NL.weekMessage.keys, Lang.EN.weekMessage.keys, "NL and EN have the same keys")
        rows.forEach { (key, cells) ->
            assertEquals(cells.first, Lang.NL.weekMessage[key], "NL $key")
            assertEquals(cells.second, Lang.EN.weekMessage[key], "EN $key")
        }
    }

    @Test
    fun `the two sections hold no key twice`() {
        assertEquals(emptySet(), adrRows().keys.intersect(stepTwoRows().keys))
    }

    @Test
    fun `fn-week-on is the one text of the look in both languages`() {
        assertEquals("Je week met je vaste trainingen, op Vandaag en in de tab Week.", Lang.NL.onboarding["fn.week.on"])
        assertEquals("Your week with your fixed sessions, on Today and in the Week tab.", Lang.EN.onboarding["fn.week.on"])
    }
}
