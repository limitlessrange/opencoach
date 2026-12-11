package dev.garmincoach.core.body

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/** ADR 0009 section 2 "Episodes". */
class BodyEpisodesTest {
    private val today = day("2026-11-20")

    private fun of(vararg rows: BodyLogRow) = BodyEpisodes.of(rows.toList(), today)

    @Test
    fun `no rows means nothing is open`() {
        val e = of()
        assertThat(e.openToday).isNull()
        assertThat(e.followUpDue).isFalse()
    }

    @Test
    fun `a rating opens an episode with since, kind and severity`() {
        val ep = of(rating("2026-11-19", kind = BodyKind.PAIN, severity = BodySeverity.MILD)).openToday.orFail()
        assertThat(ep.since).isEqualTo(day("2026-11-19"))
        assertThat(ep.kind).isEqualTo(BodyKind.PAIN)
        assertThat(ep.severity).isEqualTo(BodySeverity.MILD)
        assertThat(ep.trend).isNull()
        assertThat(ep.lastEntryDate).isEqualTo(day("2026-11-19"))
    }

    @Test
    fun `a later rating updates kind and severity but not since`() {
        val ep = of(rating("2026-11-17"), rating("2026-11-19", kind = BodyKind.PAIN, severity = BodySeverity.BAD)).openToday.orFail()
        assertThat(ep.since).isEqualTo(day("2026-11-17"))
        assertThat(ep.kind).isEqualTo(BodyKind.PAIN)
        assertThat(ep.severity).isEqualTo(BodySeverity.BAD)
        assertThat(ep.lastEntryDate).isEqualTo(day("2026-11-19"))
    }

    @Test
    fun `trend is the latest answer`() {
        val ep = of(rating("2026-11-17"), answer("2026-11-18", BodyAnswer.BETTER), answer("2026-11-19", BodyAnswer.SAME)).openToday.orFail()
        assertThat(ep.trend).isEqualTo(BodyAnswer.SAME)
    }

    @Test
    fun `an episode is still open 14 days after its last entry and lapsed after 15`() {
        assertThat(of(rating("2026-11-06")).openToday).isNotNull()
        assertThat(of(rating("2026-11-05")).openToday).isNull()
    }

    @Test
    fun `a rating after a lapse is a new onset`() {
        val ep = of(rating("2026-10-01"), rating("2026-10-16"), rating("2026-11-19")).openToday.orFail()
        assertThat(ep.since).isEqualTo(day("2026-11-19"))
    }

    @Test
    fun `a gap of exactly 14 days between rows does not lapse the episode`() {
        val ep = of(rating("2026-11-01"), rating("2026-11-15")).openToday.orFail()
        assertThat(ep.since).isEqualTo(day("2026-11-01"))
    }

    @Test
    fun `a gap of 15 days between rows lapses the episode`() {
        val ep = of(rating("2026-10-31"), rating("2026-11-15")).openToday.orFail()
        assertThat(ep.since).isEqualTo(day("2026-11-15"))
    }

    @Test
    fun `answer GONE closes and the next rating is a new onset`() {
        val closed = of(rating("2026-11-15"), answer("2026-11-17", BodyAnswer.GONE))
        assertThat(closed.openToday).isNull()
        val ep = of(rating("2026-11-15"), answer("2026-11-17", BodyAnswer.GONE), rating("2026-11-19")).openToday.orFail()
        assertThat(ep.since).isEqualTo(day("2026-11-19"))
        assertThat(ep.trend).isNull()
    }

    @Test
    fun `within one row the answer is applied before the rating`() {
        val ep = of(rating("2026-11-17"), bodyRow("2026-11-19", kind = BodyKind.STIFF, severity = BodySeverity.MILD, answer = BodyAnswer.GONE)).openToday.orFail()
        assertThat(ep.since).isEqualTo(day("2026-11-19"))
        assertThat(ep.kind).isEqualTo(BodyKind.STIFF)
    }

    @Test
    fun `answer and rating in one row of an open episode keep it open with both applied`() {
        val ep = of(rating("2026-11-17"), bodyRow("2026-11-19", kind = BodyKind.PAIN, severity = BodySeverity.BAD, answer = BodyAnswer.WORSE)).openToday.orFail()
        assertThat(ep.since).isEqualTo(day("2026-11-17"))
        assertThat(ep.trend).isEqualTo(BodyAnswer.WORSE)
        assertThat(ep.severity).isEqualTo(BodySeverity.BAD)
    }

    @Test
    fun `an answer while closed is ignored and opens nothing`() {
        assertThat(of(answer("2026-11-19", BodyAnswer.WORSE)).openToday).isNull()
        assertThat(of(answer("2026-11-19", BodyAnswer.WORSE)).observations).isEmpty()
    }

    @Test
    fun `a closed-state answer in a row with a rating is ignored and the rating is the onset`() {
        val e = of(bodyRow("2026-11-19", kind = BodyKind.SORE, severity = BodySeverity.MILD, answer = BodyAnswer.BETTER))
        assertThat(e.openToday.orFail().trend).isNull()
        assertThat(e.observations).hasSize(1)
        assertThat(e.observations[0].outcome).isEqualTo(BodyAnswer.WORSE)
    }

    @Test
    fun `rows after today are ignored`() {
        assertThat(of(rating("2026-11-21")).openToday).isNull()
    }

    @Test
    fun `today's row counts for open today`() {
        val ep = of(rating("2026-11-20")).openToday.orFail()
        assertThat(ep.since).isEqualTo(today)
    }

    // --- follow-up ---

    @Test
    fun `follow-up is due when open before today and today has no answer`() {
        val e = of(rating("2026-11-19"))
        assertThat(e.followUpDue).isTrue()
        assertThat(e.openBeforeToday.orFail().lastRatingDate).isEqualTo(day("2026-11-19"))
    }

    @Test
    fun `follow-up is still due when today only has a rating`() {
        assertThat(of(rating("2026-11-19"), rating("2026-11-20")).followUpDue).isTrue()
    }

    @Test
    fun `follow-up is not due once answered today, whatever the answer`() {
        for (a in BodyAnswer.entries) {
            assertThat(of(rating("2026-11-19"), answer("2026-11-20", a)).followUpDue).`as`(a.name).isFalse()
        }
    }

    @Test
    fun `follow-up is not due when the part first appeared today`() {
        val e = of(rating("2026-11-20"))
        assertThat(e.followUpDue).isFalse()
        assertThat(e.openBeforeToday).isNull()
    }

    @Test
    fun `follow-up is not due when the last row is older than 14 days or the episode was closed`() {
        assertThat(of(rating("2026-11-05")).followUpDue).isFalse()
        assertThat(of(rating("2026-11-17"), answer("2026-11-18", BodyAnswer.GONE)).followUpDue).isFalse()
    }

    // --- flags ---

    @Test
    fun `BAD_PAIN needs current kind PAIN and severity BAD`() {
        assertThat(of(rating("2026-11-19", kind = BodyKind.PAIN, severity = BodySeverity.BAD)).openToday.orFail().flags(today)).containsExactly(BodyFlag.BAD_PAIN)
        assertThat(of(rating("2026-11-19", kind = BodyKind.SORE, severity = BodySeverity.BAD)).openToday.orFail().flags(today)).isEmpty()
        assertThat(of(rating("2026-11-19", kind = BodyKind.PAIN, severity = BodySeverity.MODERATE)).openToday.orFail().flags(today)).isEmpty()
    }

    @Test
    fun `PERSISTENT needs 14 days since onset`() {
        val rows13 = (7..19).map { rating("2026-11-%02d".format(it)) }.toTypedArray()
        assertThat(of(*rows13).openToday.orFail().flags(today)).isEmpty()
        val rows14 = (6..19).map { rating("2026-11-%02d".format(it)) }.toTypedArray()
        assertThat(of(*rows14).openToday.orFail().flags(today)).containsExactly(BodyFlag.PERSISTENT)
    }

    @Test
    fun `WORSENING needs the last three answers all WORSE`() {
        val two = of(rating("2026-11-15"), answer("2026-11-16", BodyAnswer.WORSE), answer("2026-11-17", BodyAnswer.WORSE))
        assertThat(two.openToday.orFail().flags(today)).isEmpty()
        val three = of(rating("2026-11-14"), answer("2026-11-15", BodyAnswer.WORSE), answer("2026-11-16", BodyAnswer.WORSE), answer("2026-11-17", BodyAnswer.WORSE))
        assertThat(three.openToday.orFail().flags(today)).containsExactly(BodyFlag.WORSENING)
        val broken = of(rating("2026-11-14"), answer("2026-11-15", BodyAnswer.WORSE), answer("2026-11-16", BodyAnswer.SAME), answer("2026-11-17", BodyAnswer.WORSE))
        assertThat(broken.openToday.orFail().flags(today)).isEmpty()
        val recovered = of(rating("2026-11-14"), answer("2026-11-15", BodyAnswer.SAME), answer("2026-11-16", BodyAnswer.WORSE), answer("2026-11-17", BodyAnswer.WORSE), answer("2026-11-18", BodyAnswer.WORSE))
        assertThat(recovered.openToday.orFail().flags(today)).containsExactly(BodyFlag.WORSENING)
    }

    @Test
    fun `answers of an earlier episode do not count for WORSENING`() {
        val e = of(
            rating("2026-11-01"), answer("2026-11-02", BodyAnswer.WORSE), answer("2026-11-03", BodyAnswer.WORSE),
            answer("2026-11-04", BodyAnswer.GONE), rating("2026-11-10"), answer("2026-11-11", BodyAnswer.WORSE),
        )
        assertThat(e.openToday.orFail().flags(today)).isEmpty()
    }

    @Test
    fun `flags come in the order BAD_PAIN, PERSISTENT, WORSENING`() {
        val rows = (1..16).map { rating("2026-11-%02d".format(it), kind = BodyKind.PAIN, severity = BodySeverity.BAD) } +
            listOf("2026-11-17", "2026-11-18", "2026-11-19").map { answer(it, BodyAnswer.WORSE) }
        assertThat(BodyEpisodes.of(rows, today).openToday.orFail().flags(today))
            .containsExactly(BodyFlag.BAD_PAIN, BodyFlag.PERSISTENT, BodyFlag.WORSENING)
    }
}
