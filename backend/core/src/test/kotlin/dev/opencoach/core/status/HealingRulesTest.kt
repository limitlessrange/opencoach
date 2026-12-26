package dev.opencoach.core.status

import dev.opencoach.core.body.BodyAnswer
import dev.opencoach.core.body.BodyEpisodes
import dev.opencoach.core.body.BodyKind
import dev.opencoach.core.body.HealingRules
import dev.opencoach.core.body.HealingState
import dev.opencoach.core.body.SpotDay
import dev.opencoach.core.body.Usual
import dev.opencoach.core.model.BodyPart
import dev.opencoach.core.body.BodySeverity
import dev.opencoach.core.body.ClosedBy
import dev.opencoach.core.body.ClosedEpisode
import dev.opencoach.core.body.answer
import dev.opencoach.core.body.bodyRow
import dev.opencoach.core.body.day
import dev.opencoach.core.body.orFail
import dev.opencoach.core.body.rating
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class HealingRulesTest {
    private val calf = BodyPart.GASTROCNEMIUS_RIGHT
    private val today = day("2026-11-22")

    /** A STIFF episode of [calf] from [since] closed by GONE after [days] days. */
    private fun gone(since: String, days: Long) = listOf(
        rating(since, calf, BodyKind.STIFF, BodySeverity.MODERATE),
        answer(day(since).plusDays(days - 1).toString(), BodyAnswer.GONE, calf),
    )

    private val openEpisode = listOf(
        rating("2026-11-19", calf, BodyKind.STIFF, BodySeverity.MODERATE),
        bodyRow("2026-11-21", calf, BodyKind.STIFF, BodySeverity.MILD, BodyAnswer.BETTER),
    )

    @Test
    fun `the walk returns every closed episode with its end and how it closed`() {
        val rows = gone("2026-07-01", 5) + rating("2026-08-01", calf, BodyKind.SORE, BodySeverity.MILD) + openEpisode
        val closed = BodyEpisodes.of(rows.sortedBy { it.date }, today).closed
        assertThat(closed).containsExactly(
            ClosedEpisode(day("2026-07-01"), day("2026-07-05"), BodyKind.STIFF, ClosedBy.GONE),
            ClosedEpisode(day("2026-08-01"), day("2026-08-01"), BodyKind.SORE, ClosedBy.LAPSED),
        )
        assertThat(closed.first().days).isEqualTo(5)
    }

    @Test
    fun `an episode that lapses by today is closed LAPSED at its last entry`() {
        val closed = BodyEpisodes.of(listOf(rating("2026-10-01", calf, BodyKind.PAIN, BodySeverity.MILD)), today).closed
        assertThat(closed).containsExactly(ClosedEpisode(day("2026-10-01"), day("2026-10-01"), BodyKind.PAIN, ClosedBy.LAPSED))
    }

    @Test
    fun `T4 three GONE episodes of 5, 5 and 6 days give the usual and ON_TRACK on day 4`() {
        val rows = (gone("2026-07-01", 5) + gone("2026-08-01", 5) + gone("2026-09-01", 6) + openEpisode).sortedBy { it.date }
        val spot = HealingRules.spot(calf, rows, today).orFail()
        assertThat(spot.day).isEqualTo(4)
        assertThat(spot.usual).isEqualTo(Usual(5, 5, 6, 3))
        assertThat(spot.healingState).isEqualTo(HealingState.ON_TRACK)
        assertThat(spot.earlierEpisodes).isEqualTo(3)
        assertThat(spot.onsetSeverity).isEqualTo(BodySeverity.MODERATE)
        assertThat(spot.severity).isEqualTo(BodySeverity.MILD)
        assertThat(spot.answeredToday).isFalse()
        assertThat(spot.days).containsExactly(
            SpotDay(day("2026-11-19"), BodySeverity.MODERATE, null),
            SpotDay(day("2026-11-20"), null, null),
            SpotDay(day("2026-11-21"), BodySeverity.MILD, BodyAnswer.BETTER),
            SpotDay(day("2026-11-22"), null, null),
        )
    }

    @Test
    fun `two GONE episodes are no usual, and a LAPSED one counts as earlier but not as usual`() {
        val rows = (gone("2026-07-01", 5) + gone("2026-08-01", 5) + rating("2026-09-01", calf, BodyKind.STIFF, BodySeverity.MILD) + openEpisode).sortedBy { it.date }
        val spot = HealingRules.spot(calf, rows, today).orFail()
        assertThat(spot.usual).isNull()
        assertThat(spot.earlierEpisodes).isEqualTo(3)
        assertThat(spot.healingState).isEqualTo(HealingState.IMPROVING)
    }

    @Test
    fun `the usual only uses episodes of the same onset kind and at most the latest eight`() {
        val stiff = (0L..8L).flatMap { gone(day("2026-01-01").plusMonths(it).toString(), if (it == 0L) 30 else 4) }
        val other = (0L..2L).flatMap { k ->
            listOf(rating(day("2026-10-01").plusDays(k * 7).toString(), calf, BodyKind.PAIN, BodySeverity.MILD), answer(day("2026-10-01").plusDays(k * 7 + 1).toString(), BodyAnswer.GONE, calf))
        }
        val closed = BodyEpisodes.of((stiff + other).sortedBy { it.date }, today).closed
        assertThat(HealingRules.usual(closed, BodyKind.STIFF)).isEqualTo(Usual(4, 4, 4, 8))
        assertThat(HealingRules.usual(closed, BodyKind.PAIN)).isEqualTo(Usual(2, 2, 2, 3))
    }

    @Test
    fun `spots are ordered by latest entry, then severity, then catalogue`() {
        val rows = listOf(
            rating("2026-11-20", BodyPart.NECK_FRONT, BodyKind.SORE, BodySeverity.MILD),
            rating("2026-11-21", BodyPart.LOWER_BACK, BodyKind.SORE, BodySeverity.MILD),
            rating("2026-11-21", BodyPart.ABS, BodyKind.SORE, BodySeverity.BAD),
            rating("2026-11-21", BodyPart.KNEE_LEFT, BodyKind.SORE, BodySeverity.MILD),
        )
        assertThat(HealingRules.spots(rows, today).map { it.part })
            .containsExactly(BodyPart.ABS, BodyPart.LOWER_BACK, BodyPart.KNEE_LEFT, BodyPart.NECK_FRONT)
    }

    @Test
    fun `answered today is true when today's row has an answer`() {
        val rows = openEpisode + answer("2026-11-22", BodyAnswer.SAME, calf)
        val spot = HealingRules.spot(calf, rows, today).orFail()
        assertThat(spot.answeredToday).isTrue()
        assertThat(spot.healingState).isEqualTo(HealingState.UNCHANGED)
    }
}
