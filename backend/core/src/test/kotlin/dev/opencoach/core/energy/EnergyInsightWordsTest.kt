package dev.opencoach.core.energy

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
    fun `no word about the watch and the answers (section 12_14) contains a word of cause`() {
        val measured = rows.filter { it.key.startsWith("energy.measured.") }

        assertThat(measured.map { it.key }).describedAs("the table was parsed").hasSize(32)
            .contains("energy.measured.SLEEP.LOWER", "energy.measured.STRESS.HIGHER", "energy.measured.none", "energy.measured.excluded")
        for (row in measured) {
            assertThat(causeIn(row.nl)).describedAs("${row.key} (nl): ${row.nl}").isNull()
            assertThat(causeIn(row.en)).describedAs("${row.key} (en): ${row.en}").isNull()
        }
    }

    /** Whole words, lower case. Advice tells somebody what to do; the sentence of looking ahead only says what is expected. */
    private val adviceWords = listOf("moet", "moeten", "probeer", "plan", "neem", "beter", "zou", "should", "must", "try", "better", "need", "take", "rest", "slow",
        "rust", "rusten", "pauze", "stop", "doe", "let op", "voorkom", "pause", "avoid", "careful")
    private val medicalWords = listOf("dokter", "arts", "huisarts", "ziek", "ziekte", "diagnose", "klacht", "klachten", "symptoom", "doctor", "medical", "symptom", "symptoms", "disease", "illness", "diagnosis")

    private fun wordIn(words: List<String>, text: String): String? =
        words.firstOrNull { Regex("(^|[^\\p{L}])" + Regex.escape(it) + "($|[^\\p{L}])").containsMatchIn(text.lowercase()) }

    @Test
    fun `the words of looking ahead (section 12_15) have no cause, no advice and no medical word`() {
        val ahead = rows.filter { it.key == "energy.ahead.at" || it.key == "energy.ahead.soon" || it.key == "energy.explain.ahead" }

        assertThat(ahead.map { it.key }).describedAs("the table was parsed").containsExactlyInAnyOrder("energy.ahead.at", "energy.ahead.soon", "energy.explain.ahead")
        for (row in ahead) {
            for ((language, text) in listOf("nl" to row.nl, "en" to row.en)) {
                assertThat(causeIn(text)).describedAs("${row.key} ($language) cause: $text").isNull()
                assertThat(wordIn(adviceWords, text)).describedAs("${row.key} ($language) advice: $text").isNull()
                assertThat(wordIn(medicalWords, text)).describedAs("${row.key} ($language) medical: $text").isNull()
            }
        }
        assertThat(ahead.single { it.key == "energy.ahead.at" }.nl).describedAs("the time stands in the sentence").contains("{time}")
    }

    /** ADR 0034 section 23.6: the page of looking back compares nothing and says nothing about up or down, so no word of comparison either. */
    private val comparisonWords = listOf("lager", "hoger", "beter", "slechter", "lower", "higher", "better", "worse")

    @Test
    fun `the words of looking back (section 12_16) have no cause, no advice, no medical word and no word of comparison`() {
        val week = rows.filter { it.key.startsWith("energy.week.") }

        assertThat(week).describedAs("the table of section 12.16 was parsed: it has energy.week.* rows").isNotEmpty()
        for (row in week) {
            for ((language, text) in listOf("nl" to row.nl, "en" to row.en)) {
                assertThat(causeIn(text)).describedAs("${row.key} ($language) cause: $text").isNull()
                assertThat(wordIn(adviceWords, text)).describedAs("${row.key} ($language) advice: $text").isNull()
                assertThat(wordIn(medicalWords, text)).describedAs("${row.key} ($language) medical: $text").isNull()
                assertThat(wordIn(comparisonWords, text)).describedAs("${row.key} ($language) comparison: $text").isNull()
            }
        }
    }

    @Test
    fun `the comparison word check catches a word`() {
        assertThat(wordIn(comparisonWords, "Je energie was lager dan vorige week.")).isEqualTo("lager")
        assertThat(wordIn(comparisonWords, "It was higher.")).isEqualTo("higher")
        assertThat(wordIn(comparisonWords, "Het laagste punt van de dag")).describedAs("not the same word").isNull()
    }

    @Test
    fun `the advice and medical word checks catch a word`() {
        assertThat(wordIn(adviceWords, "Neem vandaag rust.")).isEqualTo("neem")
        assertThat(wordIn(adviceWords, "You should rest.")).isEqualTo("should")
        assertThat(wordIn(medicalWords, "Praat met je huisarts.")).isEqualTo("huisarts")
        assertThat(wordIn(medicalWords, "Likely a symptom of illness.")).isEqualTo("symptom")
        assertThat(wordIn(adviceWords, "Als je dag gaat zoals gewoonlijk")).isNull()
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
