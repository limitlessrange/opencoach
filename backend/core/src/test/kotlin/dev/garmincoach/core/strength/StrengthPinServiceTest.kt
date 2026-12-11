package dev.garmincoach.core.strength

import dev.garmincoach.core.OTHER_USER
import dev.garmincoach.core.TEST_USER
import dev.garmincoach.core.body.FakeBodyLogRepository
import dev.garmincoach.core.bodycoach.BodyCoach
import dev.garmincoach.core.bodycoach.TEST_MAPPINGS
import dev.garmincoach.core.bodycoach.libraryOf
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset

/** ADR 0015 K15: at most five pins per user, the key needs a session, and pin / unpin are idempotent. */
class StrengthPinServiceTest {
    private val today = LocalDate.of(2026, 11, 23)
    private val now = Instant.parse("2026-11-23T10:00:00Z")
    private val queries = FakeStrengthQueries()
    private val pins = FakeStrengthPins()
    private val service = StrengthService(
        queries, FakeStrengthSettings(), FakeAdviceStates(), FakeBodyLogRepository(), BodyCoach(libraryOf(), TEST_MAPPINGS),
        Clock.fixed(now, ZoneOffset.UTC), ZoneOffset.UTC, pins,
    )

    private val names = listOf("A", "B", "C", "D", "E", "F")

    private fun key(n: String) = "SQUAT.$n"

    /** One session per name, for [TEST_USER] unless [user] says otherwise. */
    private fun sessions(user: dev.garmincoach.core.model.UserId = TEST_USER) {
        names.forEachIndexed { i, n ->
            val date = today.minusDays(i + 1L)
            queries.storedOf(user) += StrengthActivity(
                i + 1L, LocalDateTime.of(date, LocalTime.of(18, 0)), date.atTime(18, 0).toInstant(ZoneOffset.UTC),
                StrengthSession(null, emptyList(), listOf(StrengthSet(0, null, "SQUAT", n, 8, 40.0, 30.0, null))),
            )
        }
    }

    @Test
    fun `the sixth pin is refused`() {
        sessions()
        names.take(5).forEach { service.pin(TEST_USER, key(it), 182) }

        assertThatThrownBy { service.pin(TEST_USER, key("F"), 182) }.isInstanceOf(PinLimitException::class.java)

        assertThat(pins.pins(TEST_USER).map { it.exerciseKey }).containsExactly(key("A"), key("B"), key("C"), key("D"), key("E"))
    }

    @Test
    fun `a pin of one user does not count for another`() {
        sessions()
        sessions(OTHER_USER)
        names.take(5).forEach { service.pin(OTHER_USER, key(it), 182) }

        assertThat(service.pin(TEST_USER, key("F"), 182).pinned).isTrue()
        assertThat(pins.pins(TEST_USER).map { it.exerciseKey }).containsExactly(key("F"))
        assertThat(service.overview(TEST_USER).exercises.filter { it.pinned }.map { it.exerciseKey }).containsExactly(key("F"))
    }

    @Test
    fun `pinning twice and unpinning an unpinned exercise are fine`() {
        sessions()
        names.take(5).forEach { service.pin(TEST_USER, key(it), 182) }
        val first = pins.pins(TEST_USER).first { it.exerciseKey == key("A") }

        assertThat(service.pin(TEST_USER, key("A"), 182).pinned).describedAs("a pinned key at the limit is still fine").isTrue()
        assertThat(pins.pins(TEST_USER).first { it.exerciseKey == key("A") }).describedAs("keeps its place").isEqualTo(first)
        assertThat(pins.count(TEST_USER)).isEqualTo(5)

        assertThat(service.unpin(TEST_USER, key("F"), 182).pinned).isFalse()
        assertThat(service.unpin(TEST_USER, key("A"), 182).pinned).isFalse()
        assertThat(service.unpin(TEST_USER, key("A"), 182).pinned).isFalse()
        assertThat(pins.count(TEST_USER)).isEqualTo(4)
        assertThat(service.pin(TEST_USER, key("F"), 182).pinned).describedAs("a freed place can be used").isTrue()
    }

    @Test
    fun `a pin without sessions does not take a place and can be removed`() {
        sessions()
        pins.pin(TEST_USER, "SQUAT.GONE", Instant.parse("2026-11-01T00:00:00Z")) // kept but hidden: no session any more
        names.take(4).forEach { service.pin(TEST_USER, key(it), 182) }
        assertThat(pins.count(TEST_USER)).isEqualTo(5)

        assertThat(service.pin(TEST_USER, key("E"), 182).pinned).describedAs("four visible pins: a fifth fits").isTrue()
        assertThatThrownBy { service.pin(TEST_USER, key("F"), 182) }.isInstanceOf(PinLimitException::class.java)

        assertThat(service.unpin(TEST_USER, "SQUAT.GONE", 182).pinned).isFalse()
        assertThat(pins.pins(TEST_USER).map { it.exerciseKey }).doesNotContain("SQUAT.GONE").hasSize(5)
    }

    @Test
    fun `an exercise without sessions cannot be pinned`() {
        sessions()
        assertThatThrownBy { service.pin(TEST_USER, "SQUAT.NOPE", 182) }.isInstanceOf(UnknownExerciseException::class.java)
        assertThatThrownBy { service.unpin(TEST_USER, "SQUAT.NOPE", 182) }.isInstanceOf(UnknownExerciseException::class.java)
        assertThat(pins.count(TEST_USER)).isZero()
    }

    @Test
    fun `the exercise page says whether it is pinned`() {
        sessions()
        assertThat(service.exercise(TEST_USER, key("A"), 182).pinned).isFalse()
        service.pin(TEST_USER, key("A"), 182)
        assertThat(service.exercise(TEST_USER, key("A"), 182).pinned).isTrue()
        assertThat(service.exercise(TEST_USER, key("B"), 182).pinned).isFalse()
    }
}
