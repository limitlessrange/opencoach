package dev.garmincoach.core.strength

import dev.garmincoach.core.TEST_USER
import dev.garmincoach.core.body.FakeBodyLogRepository
import dev.garmincoach.core.bodycoach.BodyCoach
import dev.garmincoach.core.bodycoach.TEST_MAPPINGS
import dev.garmincoach.core.bodycoach.libraryOf
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset

/** ADR 0015 K14, K16: the estimated max of a set, a session's best set, `recent` and the pinned order. Information only: no advice rule reads it. */
class E1rmTest {
    private val today = LocalDate.of(2026, 11, 23)
    private val queries = FakeStrengthQueries()
    private val pins = FakeStrengthPins()
    private val service = StrengthService(
        queries, FakeStrengthSettings(), FakeAdviceStates(), FakeBodyLogRepository(), BodyCoach(libraryOf(), TEST_MAPPINGS),
        Clock.fixed(Instant.parse("2026-11-23T10:00:00Z"), ZoneOffset.UTC), ZoneOffset.UTC, pins,
    )

    private val bench = "BENCH_PRESS.BARBELL_BENCH_PRESS"
    private var seq = 0

    private fun set(reps: Int?, kg: Double?, category: String = "BENCH_PRESS", name: String? = "BARBELL_BENCH_PRESS") =
        StrengthSet(seq++, null, category, name, reps, kg, 30.0, null)

    private fun session(id: Long, daysAgo: Long, vararg sets: StrengthSet) {
        val date = today.minusDays(daysAgo)
        queries.stored += StrengthActivity(
            id, LocalDateTime.of(date, LocalTime.of(18, 0)), date.atTime(18, 0).toInstant(ZoneOffset.UTC), StrengthSession(null, emptyList(), sets.toList()),
        )
    }

    private fun summary(key: String = bench) = service.overview(TEST_USER).exercises.single { it.exerciseKey == key }

    @Test
    fun `the estimate is Epley rounded to half a kilo`() {
        assertThat(E1rm.of(set(5, 100.0))).isEqualTo(116.5) // 116.67
        assertThat(E1rm.of(set(8, 60.0))).isEqualTo(76.0) // 76.0 exactly
        assertThat(E1rm.of(set(10, 42.5))).isEqualTo(56.5) // 56.67
        assertThat(E1rm.of(set(12, 20.0))).isEqualTo(28.0)
        assertThat(E1rm.of(set(3, 82.5))).isEqualTo(91.0) // 90.75 is nearer to 91 than to 90.5
        assertThat(E1rm.of(set(3, 81.0))).isEqualTo(89.0) // 89.1 is nearer to 89 than to 89.5
    }

    @Test
    fun `a single rep is the weight itself`() {
        assertThat(E1rm.of(set(1, 140.0))).isEqualTo(140.0)
        assertThat(E1rm.of(set(1, 92.5))).isEqualTo(92.5)
    }

    @Test
    fun `a set above twelve reps or without weight has no estimate`() {
        assertThat(E1rm.of(set(13, 40.0))).isNull()
        assertThat(E1rm.of(set(20, 10.0))).isNull()
        assertThat(E1rm.of(set(10, null))).isNull()
        assertThat(E1rm.of(set(10, 0.0))).isNull()
        assertThat(E1rm.of(set(0, 50.0))).isNull()
        assertThat(E1rm.of(set(null, 50.0))).isNull()
    }

    @Test
    fun `a session's estimate is its best set`() {
        // The warm-up (40 x 10 = 53.5) is lighter than the working sets; the heaviest estimate is 80 x 5 = 93.5, not the top weight alone.
        session(1, 3, set(10, 40.0), set(5, 80.0), set(8, 70.0)) // 70 x 8 = 88.5
        val s = summary()
        assertThat(s.e1rmKg).isEqualTo(93.5)
        assertThat(service.exercise(TEST_USER, bench, 182).sessions.single().e1rmKg).isEqualTo(93.5)
    }

    @Test
    fun `a session without a qualifying set has no estimate`() {
        session(1, 3, set(15, 20.0), set(20, null, name = "BARBELL_BENCH_PRESS"))
        assertThat(summary().e1rmKg).isNull()
        assertThat(service.exercise(TEST_USER, bench, 182).sessions.single().e1rmKg).isNull()
    }

    @Test
    fun `recent holds the best set of the last five sessions oldest first`() {
        for ((i, kg) in listOf(60.0, 62.5, 65.0, 67.5, 70.0, 72.5, 75.0).withIndex()) session(i + 1L, 40L - i * 5, set(10, kg - 20.0), set(5, kg))
        pins.pin(TEST_USER, bench, Instant.parse("2026-11-01T00:00:00Z"))

        val recent = summary().recent

        assertThat(recent.map { it.activityId }).containsExactly(3L, 4L, 5L, 6L, 7L)
        assertThat(recent.map { it.kg }).containsExactly(65.0, 67.5, 70.0, 72.5, 75.0)
        assertThat(recent.map { it.reps }).containsOnly(5)
        assertThat(recent.map { it.e1rmKg }).containsExactly(76.0, 79.0, 81.5, 84.5, 87.5)
        assertThat(recent.map { it.date }).isSorted()
    }

    @Test
    fun `recent ignores the day window`() {
        session(1, 400, set(5, 50.0))
        session(2, 300, set(5, 55.0))
        session(3, 2, set(5, 60.0))
        pins.pin(TEST_USER, bench, Instant.parse("2026-11-01T00:00:00Z"))

        assertThat(summary().recent.map { it.activityId }).containsExactly(1L, 2L, 3L)
        assertThat(service.exercise(TEST_USER, bench, 90).sessions.map { it.activityId }).describedAs("the window still applies to the sessions").containsExactly(3L)
    }

    @Test
    fun `recent is filled only for pinned exercises`() {
        session(1, 3, set(5, 80.0))
        assertThat(summary().recent).isEmpty()
        assertThat(summary().pinned).isFalse()
    }

    @Test
    fun `the best set without an estimate is the heaviest set, and bodyweight has no kilos`() {
        session(1, 9, set(15, 30.0), set(14, 20.0)) // above twelve reps: no estimate, the heaviest set
        session(2, 3, set(12, null, "PULL_UP", null), set(15, null, "PULL_UP", null))
        pins.pin(TEST_USER, bench, Instant.parse("2026-11-01T00:00:00Z"))
        pins.pin(TEST_USER, "PULL_UP", Instant.parse("2026-11-02T00:00:00Z"))

        val heavy = summary().recent.single()
        assertThat(heavy.kg).isEqualTo(30.0)
        assertThat(heavy.reps).isEqualTo(15)
        assertThat(heavy.e1rmKg).isNull()
        val body = summary("PULL_UP").recent.single()
        assertThat(body.kg).isNull()
        assertThat(body.reps).isEqualTo(15)
        assertThat(body.e1rmKg).isNull()
    }

    @Test
    fun `tied estimates pick the heavier set, then the earlier one`() {
        // 100 x 1 = 100 and 90 x 3 = 99 are not tied; 60 x 12 = 84 and 84 x 1 = 84 are: the heavier (84) wins.
        session(1, 3, set(12, 60.0), set(1, 84.0))
        pins.pin(TEST_USER, bench, Instant.parse("2026-11-01T00:00:00Z"))

        val best = summary().recent.single()
        assertThat(best.kg).isEqualTo(84.0)
        assertThat(best.reps).isEqualTo(1)
    }

    @Test
    fun `pinned exercises come first in pin order and are not repeated`() {
        session(1, 1, set(5, 80.0), ) // the newest, not pinned
        session(2, 5, set(8, 40.0, "SQUAT", "BARBELL_BACK_SQUAT"))
        session(3, 9, set(8, 30.0, "ROW", "SEATED_CABLE_ROW"))
        session(4, 20, set(8, 50.0, "DEADLIFT", "ROMANIAN_DEADLIFT"))
        pins.pin(TEST_USER, "DEADLIFT.ROMANIAN_DEADLIFT", Instant.parse("2026-11-01T00:00:00Z"))
        pins.pin(TEST_USER, "ROW.SEATED_CABLE_ROW", Instant.parse("2026-11-02T00:00:00Z"))
        pins.pin(TEST_USER, "GONE.WITHOUT_SESSIONS", Instant.parse("2026-11-03T00:00:00Z"))

        val keys = service.overview(TEST_USER).exercises.map { it.exerciseKey }

        assertThat(keys).containsExactly("DEADLIFT.ROMANIAN_DEADLIFT", "ROW.SEATED_CABLE_ROW", bench, "SQUAT.BARBELL_BACK_SQUAT")
        assertThat(keys).doesNotHaveDuplicates()
        assertThat(service.overview(TEST_USER).exercises.map { it.pinned }).containsExactly(true, true, false, false)
    }

    @Test
    fun `the estimate never changes an advice or the next weight`() {
        // Three working sets of 12 at 20 kg reach the default target: ADD_WEIGHT to 22, whatever the estimate says.
        session(1, 3, set(12, 20.0), set(12, 20.0), set(12, 20.0))
        val advice = service.overview(TEST_USER).advice.single()
        assertThat(advice.toKg).isEqualTo(22.0)
        assertThat(summary().nextKg).isEqualTo(22.0)
        assertThat(summary().e1rmKg).isEqualTo(28.0)
    }
}
