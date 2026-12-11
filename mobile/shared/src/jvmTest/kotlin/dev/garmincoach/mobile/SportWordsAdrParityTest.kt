package dev.garmincoach.mobile

import dev.garmincoach.mobile.calendar.SportWords
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * ADR 0023 section 9 is the source of the on-phone sport recognition (its first table: sport | prefix | word). Every keyword of the table
 * must classify to its row's sport: a word keyword as a whole word, a prefix keyword alone and as the start of a Dutch compound. So the
 * code's table and the ADR cannot drift apart unnoticed. Fails (never skips) when the ADR or the table is missing.
 */
class SportWordsAdrParityTest {
    private class AdrRow(val sport: String, val prefixes: List<String>, val words: List<String>)

    private fun adrRows(): List<AdrRow> {
        val path = System.getProperty("gc.adr23") ?: fail("system property gc.adr23 is not set")
        val file = File(path)
        if (!file.exists()) fail("ADR 0023 not found at $path")
        val lines = file.readLines()
        val header = lines.indexOfFirst { it.startsWith("| sport (`PlannedKind`) | prefix | word |") }
        assertTrue(header >= 0, "the classification table of section 9 is not found in $path")
        return lines.drop(header + 2).takeWhile { it.startsWith("| ") }.map { line ->
            val cells = line.trim().removePrefix("|").removeSuffix("|").split("|").map { it.trim() }
            if (cells.size != 3) fail("table row with ${cells.size} cells: $line")
            fun list(cell: String) = cell.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            AdrRow(cells[0], list(cells[1]), list(cells[2]))
        }
    }

    @Test
    fun `the classification table of ADR 0023 section 9 has its nine sports in order`() {
        assertEquals(
            listOf("YOGA", "MOBILITY", "RUN", "STRENGTH", "CYCLING", "SWIM", "WALK", "BASKETBALL", "OTHER"),
            adrRows().map { it.sport },
        )
    }

    @Test
    fun `every keyword of the ADR table classifies to its row's sport`() {
        for (row in adrRows()) {
            for (w in row.words) assertEquals(row.sport, SportWords.classify("Vanavond $w"), "word keyword '$w'")
            for (p in row.prefixes) {
                assertEquals(row.sport, SportWords.classify(p), "prefix keyword '$p' alone")
                assertEquals(row.sport, SportWords.classify("${p}les met Sam"), "prefix keyword '$p' in a compound")
            }
        }
    }
}
