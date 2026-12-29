package dev.opencoach.core.journal

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant

/** ADR 0034 section 20.6: a diary moment is the same moment as a question when at least half of it, by its own times, lies inside the question. */
class SameMomentTest {
    private fun t(hhmm: String): Instant = Instant.parse("2026-12-27T${hhmm}:00Z")

    private fun same(diary: Pair<String, String>, question: Pair<String, String>) = SameMoment.of(t(diary.first), t(diary.second), t(question.first), t(question.second))

    @Test
    fun `exactly half of the diary moment inside the question is the same moment`() {
        assertThat(same("13:30" to "14:30", "14:00" to "14:45")).isTrue()
    }

    @Test
    fun `less than half inside is not the same moment`() {
        assertThat(same("13:29" to "14:29", "14:00" to "14:45")).isFalse()
    }

    @Test
    fun `a short diary moment wholly inside a long question is the same moment`() {
        assertThat(same("14:10" to "14:20", "13:00" to "16:30")).isTrue()
    }

    @Test
    fun `a long diary moment around a short question is not, whatever the question holds`() {
        assertThat(same("13:00" to "16:30", "14:00" to "14:45")).isFalse()
    }

    @Test
    fun `the question 13 00 to 16 30 leaves the stress moment 16 20 to 17 05 open`() {
        // EB13 named case: 10 of 45 minutes inside
        assertThat(same("16:20" to "17:05", "13:00" to "16:30")).isFalse()
    }

    @Test
    fun `moments that only touch or lie apart are not the same moment`() {
        assertThat(same("14:45" to "15:30", "14:00" to "14:45")).describedAs("they touch").isFalse()
        assertThat(same("10:00" to "10:40", "14:00" to "14:45")).describedAs("apart").isFalse()
    }

    @Test
    fun `a diary moment without a length is inside when its instant is inside`() {
        assertThat(SameMoment.of(t("14:10"), t("14:10"), t("14:00"), t("14:45"))).isTrue()
        assertThat(SameMoment.of(t("13:59"), t("13:59"), t("14:00"), t("14:45"))).isFalse()
    }
}
