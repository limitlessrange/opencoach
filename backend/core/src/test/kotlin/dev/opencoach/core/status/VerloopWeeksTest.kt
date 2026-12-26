package dev.opencoach.core.status

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate

/** ADR 0014 S16c: km and load per sport type in the Verloop weeks. */
class VerloopWeeksTest {
    // Wednesday 2026-11-18; its ISO week is 16 to 22 Nov.
    private val today = LocalDate.of(2026, 11, 18)

    private fun weeks(vararg sessions: dev.opencoach.core.status.port.StatusSession) =
        VerloopWeeks.weeks(today, emptyMap(), null, sessions = sessions.toList()) { null }

    @Test
    fun `a week sums distance and load per sport type`() {
        val w = weeks(
            session(1, "2026-11-16T07:00:00", "running", load = 100.04, distance = 5000.4),
            session(2, "2026-11-17T07:00:00", "running", load = 50.0, distance = 7000.4),
            session(3, "2026-11-17T18:00:00", "walking", load = null, distance = 2600.0),
        ).last()
        assertThat(w.sports).containsExactly(
            VerloopSport("running", 2, 12001, 150.0),
            VerloopSport("walking", 1, 2600, null),
        )
    }

    @Test
    fun `a type without distance or load has nulls, not zeros`() {
        val w = weeks(
            session(1, "2026-11-16T07:00:00", "strength_training", load = null, distance = null),
            session(2, "2026-11-17T07:00:00", "strength_training", load = null, distance = 0.0),
        ).last()
        assertThat(w.sports).containsExactly(VerloopSport("strength_training", 2, null, null))
    }

    @Test
    fun `sports are ordered by sessions then distance`() {
        val w = weeks(
            session(1, "2026-11-16T07:00:00", "cycling", distance = 40000.0),
            session(2, "2026-11-16T08:00:00", "running", distance = 9000.0),
            session(3, "2026-11-17T08:00:00", "walking", distance = 1000.0),
            session(4, "2026-11-17T09:00:00", "walking", distance = 1000.0),
            session(5, "2026-11-17T10:00:00", "hiking", distance = null),
            session(6, "2026-11-17T11:00:00", "hiking", distance = null),
            session(7, "2026-11-17T12:00:00", null, distance = null),
        ).last()
        assertThat(w.sports.map { it.typeKey }).containsExactly("walking", "hiking", "cycling", "running", null)
    }

    @Test
    fun `the current week counts only up to today`() {
        val w = weeks(
            session(1, "2026-11-18T07:00:00", "running", distance = 5000.0),
            session(2, "2026-11-19T07:00:00", "running", distance = 5000.0),
        )
        assertThat(w.last().sports).containsExactly(VerloopSport("running", 1, 5000, 100.0))
    }

    @Test
    fun `a week without sessions has no sports`() {
        val w = weeks(session(1, "2026-11-10T07:00:00", "running", distance = 5000.0))
        assertThat(w.last().sports).isEmpty()
        assertThat(w[w.size - 2].sports).containsExactly(VerloopSport("running", 1, 5000, 100.0))
        assertThat(w.first().sports).isEmpty()
    }
}
