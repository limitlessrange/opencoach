package dev.garmincoach.core.energy

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

/** ADR 0035 section 8 EB11: no word a user can see names the earlier method or says "battery". Parses the tables of ADR 0035 "### 7. Words". */
class BatteryWordsTest {
    private data class Row(val key: String, val nl: String, val en: String)

    private val rows: List<Row> = run {
        val lines = Files.readAllLines(Path.of("../../docs/adr/0035-three-batteries.md"))
        val from = lines.indexOfFirst { it.startsWith("### 7. Words") }
        assertThat(from).describedAs("ADR 0035 has the section \"### 7. Words\"").isGreaterThanOrEqualTo(0)
        val to = (from + 1 until lines.size).firstOrNull { lines[it].startsWith("### 8. ") } ?: lines.size
        lines.subList(from, to)
            .filter { it.startsWith("| ") && !it.startsWith("| key ") && !it.startsWith("|---") }
            .map { line -> line.trim().removePrefix("|").removeSuffix("|").split(" | ").map { it.trim() } }
            .onEach { assertThat(it).describedAs("exactly three cells: $it").hasSize(3) }
            .map { Row(it[0], it[1], it[2]) }
    }

    private val foreign = listOf("batterij", "battery", "mindboxing", "denkkracht", "gevoelskracht", "lichaamskracht")

    @Test
    fun `no word names the earlier method or a battery`() {
        // Section 7 has 89 rows without 7.8 (7.1: 8, 7.2: 21, 7.3: 21, 7.4: 14, 7.5: 9, 7.6: 3, 7.7: 13); the ADR was corrected afterwards.
        assertThat(rows).describedAs("the word tables of section 7 were parsed").hasSizeGreaterThanOrEqualTo(MIN_ROWS)
        assertThat(rows.map { it.key }).contains("battery.name.BODY", "battery.item.MIND_READ_TV.yesterday", "battery.consent.what", "energy.patterns.MIND_SAME.BETTER")
        for (row in rows) for (cell in listOf(row.nl, row.en)) {
            for (word in foreign) assertThat(cell.lowercase()).describedAs("${row.key}: $cell").doesNotContain(word)
        }
    }

    @Test
    fun `every statement has a today and a yesterday word in both languages`() {
        val keys = rows.map { it.key }.toSet()
        for (item in BatteryItem.entries) {
            assertThat(keys).describedAs(item.name).contains("battery.item.${item.name}", "battery.item.${item.name}.yesterday")
        }
        for (part in Battery.entries) assertThat(keys).contains("battery.name.${part.name}")
        for (answer in BatteryRules.ANSWER_MIN..BatteryRules.ANSWER_MAX) assertThat(keys).contains("battery.answer.$answer")
        assertThat(rows.filter { it.nl.isBlank() || it.en.isBlank() }).isEmpty()
    }

    private companion object {
        const val MIN_ROWS = 89
    }
}
