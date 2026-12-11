package dev.garmincoach.core.energy

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

/** ADR 0034 section 8 EB7 and section 12.6: the words of the insights say "samenhang", never a cause. Parses the word tables of the ADR itself. */
class EnergyInsightWordsTest {
    private data class Row(val key: String, val nl: String, val en: String)

    private fun tableRows(adr: String, prefix: String): List<Row> = Files.readAllLines(Path.of("../../docs/adr/$adr"))
        .filter { it.startsWith(prefix) }
        .map { line -> line.trim().trim('|').split(" | ").map { it.trim() } }
        .filter { it.size == 3 }
        .map { Row(it[0], it[1], it[2]) }

    private val rows: List<Row> = tableRows("0034-energy-balance.md", "| energy.")

    /** ADR 0035 section 7.7: the pattern sentences of the part scores and the empty line. */
    private val batteryRows: List<Row> = tableRows("0035-three-batteries.md", "| energy.patterns.") + tableRows("0035-three-batteries.md", "| battery.patterns.")

    /** Whole words and phrases, lower case; "door" is a Dutch cause word and must not match inside other words. */
    private val causeWords = listOf("omdat", "doordat", "door", "zorgt", "veroorzaakt", "because", "due to", "causes")

    private fun isInsightRow(key: String) =
        (key.startsWith("energy.patterns.") || key.startsWith("energy.effect.") || key.startsWith("energy.outlook.likeToday")) && key != NOTE

    private fun causeIn(text: String): String? =
        causeWords.firstOrNull { Regex("(^|[^\\p{L}])" + Regex.escape(it) + "($|[^\\p{L}])").containsMatchIn(text.lowercase()) }

    @Test
    fun `no insight word of section 12_6 contains a word of cause`() {
        val insight = rows.filter { isInsightRow(it.key) }

        assertThat(insight.map { it.key }).describedAs("the table was parsed: patterns, effect and likeToday rows").hasSizeGreaterThan(25)
        assertThat(insight.map { it.key }).contains("energy.outlook.likeToday", "energy.effect.item.more", "energy.patterns.FATIGUE_NEXT.WORSE", "energy.patterns.how")
        for (row in insight) {
            assertThat(causeIn(row.nl)).describedAs("${row.key} (nl): ${row.nl}").isNull()
            assertThat(causeIn(row.en)).describedAs("${row.key} (en): ${row.en}").isNull()
        }
    }

    @Test
    fun `no insight word of ADR 0035 section 7_7 contains a word of cause`() {
        assertThat(batteryRows.map { it.key }).describedAs("the table was parsed: 12 sentences and the empty line")
            .contains("energy.patterns.BODY_NEXT.WORSE", "energy.patterns.MIND_SAME.BETTER", "battery.patterns.empty").hasSize(13)
        for (row in batteryRows) {
            assertThat(causeIn(row.nl)).describedAs("${row.key} (nl): ${row.nl}").isNull()
            assertThat(causeIn(row.en)).describedAs("${row.key} (en): ${row.en}").isNull()
        }
    }

    @Test
    fun `the note says there are no causes, is the one exempt row and stays`() {
        val note = rows.singleOrNull { it.key == NOTE }

        assertThat(note).describedAs("the page always shows the samenhang note").isNotNull
        assertThat(note?.nl).contains("geen oorzaken")
        assertThat(note?.en).contains("not causes")
        assertThat(isInsightRow(NOTE)).isFalse()
    }

    @Test
    fun `the cause-word check catches a cause in a row`() {
        assertThat(causeIn("De dag na bezoek was je moe door het bezoek.")).isEqualTo("door")
        assertThat(causeIn("Your energy dropped because of the visit.")).isEqualTo("because")
        assertThat(causeIn("Het bezoek veroorzaakt moeheid.")).isEqualTo("veroorzaakt")
        assertThat(causeIn("Dit is een doorgaans rustige dag.")).describedAs("not a word of cause").isNull()
    }

    private companion object {
        const val NOTE = "energy.patterns.note"
    }
}
