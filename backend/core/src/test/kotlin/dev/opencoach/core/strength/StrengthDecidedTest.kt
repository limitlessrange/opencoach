package dev.opencoach.core.strength

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.body.FakeBodyLogRepository
import dev.opencoach.core.bodycoach.BodyCoach
import dev.opencoach.core.bodycoach.TEST_MAPPINGS
import dev.opencoach.core.bodycoach.libraryOf
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset

/** ADR 0015 (2026-12-26): `decided` holds the candidates that have a decision, so that one can be put back. */
class StrengthDecidedTest {
    private val today = LocalDate.of(2026, 11, 23)
    private val queries = FakeStrengthQueries()
    private val states = FakeAdviceStates()
    private val service = StrengthService(
        queries, FakeStrengthSettings(), states, FakeBodyLogRepository(), BodyCoach(libraryOf(), TEST_MAPPINGS),
        Clock.fixed(today.atTime(10, 0).toInstant(ZoneOffset.UTC), ZoneOffset.UTC), ZoneOffset.UTC, FakeStrengthPins(),
    )

    private var seq = 0L

    /** One session of exercise [name] with 3 x 12 reached, so it is a candidate; [daysAgo] sets its place in the order. */
    private fun reached(name: String, daysAgo: Long) {
        val date = today.minusDays(daysAgo)
        queries.stored += StrengthActivity(
            ++seq, LocalDateTime.of(date, LocalTime.of(18, 0)), date.atTime(18, 0).toInstant(ZoneOffset.UTC),
            StrengthSession(null, emptyList(), (0..2).map { StrengthSet(it, null, "SQUAT", name, 12, 20.0, 30.0, null) }),
        )
    }

    private fun ids() = service.overview(TEST_USER).advice.map { it.id }

    @Test
    fun `a dismissed candidate is in decided and not in advice, and after undo it is back`() {
        reached("A", 1)
        reached("B", 2)
        val (a, b) = ids()

        val dismissed = service.decide(TEST_USER, a, AdviceDecision.DISMISSED)

        assertThat(dismissed.advice.map { it.id }).containsExactly(b)
        assertThat(dismissed.decided.map { it.advice.id to it.decision }).containsExactly(a to AdviceDecision.DISMISSED)

        val undone = service.undo(TEST_USER, a)

        assertThat(undone.advice.map { it.id }).containsExactly(a, b)
        assertThat(undone.decided).isEmpty()
    }

    @Test
    fun `a decision whose suggestion is no longer a candidate is in neither list`() {
        reached("A", 8)
        val old = ids().single()
        service.decide(TEST_USER, old, AdviceDecision.DONE)
        reached("A", 1) // a newer session replaces the suggestion

        val overview = service.overview(TEST_USER)

        assertThat(overview.decided).isEmpty()
        assertThat(overview.advice.map { it.id }).hasSize(1).doesNotContain(old)
    }

    @Test
    fun `decided follows the order of the candidates, not of the decisions, and stops at 10`() {
        val names = ('A'..'L').map { it.toString() }
        names.forEachIndexed { i, name -> reached(name, i + 1L) }
        val ordered = ids()
        assertThat(ordered).hasSize(12)

        ordered.reversed().forEach { service.decide(TEST_USER, it, AdviceDecision.DONE) }

        assertThat(service.overview(TEST_USER).decided.map { it.advice.id }).containsExactlyElementsOf(ordered.take(10))
    }
}
