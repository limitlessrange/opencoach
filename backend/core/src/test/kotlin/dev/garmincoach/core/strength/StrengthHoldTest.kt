package dev.garmincoach.core.strength

import dev.garmincoach.core.TEST_USER
import dev.garmincoach.core.body.BodyKind
import dev.garmincoach.core.owner.*
import dev.garmincoach.core.body.BodyPart
import dev.garmincoach.core.body.BodySeverity
import dev.garmincoach.core.body.FakeBodyLogRepository
import dev.garmincoach.core.body.rating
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

/** ADR 0016 section 2 "Hold back": strength advice for an exercise that loads a hurting spot becomes HOLD. */
class StrengthHoldTest {
    private val today = LocalDate.of(2026, 11, 23)
    private val queries = FakeStrengthQueries()
    private val states = FakeAdviceStates()
    private val bodyLog = FakeBodyLogRepository()
    private val service = StrengthService(
        queries, FakeStrengthSettings(), states, bodyLog, BodyCoach(libraryOf(), TEST_MAPPINGS),
        Clock.fixed(Instant.parse("2026-11-23T10:00:00Z"), ZoneOffset.UTC), ZoneOffset.UTC, FakeStrengthPins(),
    )

    private val deadlift = "DEADLIFT.ROMANIAN_DEADLIFT"
    private val bench = "BENCH_PRESS.DUMBBELL_BENCH_PRESS"

    /** A free session [daysAgo] with 3 x 12 at [kg] (the default target), so that it advises ADD_WEIGHT. */
    private fun session(id: Long, daysAgo: Long, category: String, name: String, kg: Double) {
        val date = today.minusDays(daysAgo)
        queries.stored += StrengthActivity(
            id, LocalDateTime.of(date, LocalTime.of(18, 0)), date.atTime(18, 0).toInstant(ZoneOffset.UTC),
            StrengthSession(null, emptyList(), (0..2).map { StrengthSet(it, null, category, name, 12, kg, 30.0, null) }),
        )
    }

    private fun sore(part: BodyPart, severity: BodySeverity = BodySeverity.MODERATE, kind: BodyKind = BodyKind.SORE) =
        bodyLog.upsert(TEST_USER, rating("2026-11-22", part, kind, severity))

    @Test
    fun `without a hurting spot the advice stays ADD_WEIGHT with no part`() {
        session(101, 2, "DEADLIFT", "ROMANIAN_DEADLIFT", 30.0)

        val a = service.overview(TEST_USER).advice.single()

        assertThat(a.kind).isEqualTo(AdviceKind.ADD_WEIGHT)
        assertThat(a.part).isNull()
    }

    @Test
    fun `an advice for an exercise that loads a SORE MODERATE spot becomes HOLD at the top weight`() {
        session(101, 2, "DEADLIFT", "ROMANIAN_DEADLIFT", 30.0)
        sore(BodyPart.LOWER_BACK)

        val overview = service.overview(TEST_USER)
        val a = overview.advice.single()

        assertThat(a.id).isEqualTo("HOLD:$deadlift:101")
        assertThat(a.kind).isEqualTo(AdviceKind.HOLD)
        assertThat(a.reason).isEqualTo(AdviceReason.PART_SORE)
        assertThat(a.part).isEqualTo(BodyPart.LOWER_BACK)
        assertThat(a.fromKg).isEqualTo(30.0)
        assertThat(a.toKg).isEqualTo(30.0)
        val row = overview.exercises.single()
        assertThat(row.nextKg).isEqualTo(30.0)
        assertThat(row.openAdvice).isTrue()
    }

    @Test
    fun `PAIN gives the reason PART_PAIN, at any severity`() {
        session(101, 2, "DEADLIFT", "ROMANIAN_DEADLIFT", 30.0)
        sore(BodyPart.LOWER_BACK, BodySeverity.MILD, BodyKind.PAIN)

        assertThat(service.overview(TEST_USER).advice.single().reason).isEqualTo(AdviceReason.PART_PAIN)
    }

    @Test
    fun `a SORE MILD or STIFF spot holds nothing back`() {
        session(101, 2, "DEADLIFT", "ROMANIAN_DEADLIFT", 30.0)
        sore(BodyPart.LOWER_BACK, BodySeverity.MILD)
        sore(BodyPart.HAMSTRING_INNER_LEFT, BodySeverity.BAD, BodyKind.STIFF)

        assertThat(service.overview(TEST_USER).advice.single().kind).isEqualTo(AdviceKind.ADD_WEIGHT)
    }

    @Test
    fun `only exercises that load the spot are held, the others keep their advice`() {
        session(101, 2, "DEADLIFT", "ROMANIAN_DEADLIFT", 30.0)
        session(102, 3, "BENCH_PRESS", "DUMBBELL_BENCH_PRESS", 18.0)
        sore(BodyPart.LOWER_BACK)

        val byKey = service.overview(TEST_USER).advice.associateBy { it.exerciseKey }

        assertThat(byKey.getValue(deadlift).kind).isEqualTo(AdviceKind.HOLD)
        assertThat(byKey.getValue(bench).kind).isEqualTo(AdviceKind.ADD_WEIGHT)
        assertThat(byKey.getValue(bench).part).isNull()
    }

    @Test
    fun `a name override decides the muscles, the category alone would have held it`() {
        // category BENCH_PRESS loads the chest; the override of BENCH_PRESS.CLOSE_GRIP lists triceps only
        session(101, 2, "BENCH_PRESS", "CLOSE_GRIP", 40.0)
        session(102, 3, "BENCH_PRESS", "DUMBBELL_BENCH_PRESS", 18.0)
        bodyLog.upsert(TEST_USER, rating("2026-11-22", BodyPart.PEC_LEFT, BodyKind.PAIN, BodySeverity.MILD))

        val byKey = service.overview(TEST_USER).advice.associateBy { it.exerciseKey }

        assertThat(byKey.getValue("BENCH_PRESS.CLOSE_GRIP").kind).isEqualTo(AdviceKind.ADD_WEIGHT)
        assertThat(byKey.getValue(bench).kind).isEqualTo(AdviceKind.HOLD)
    }

    @Test
    fun `a bodyweight exercise has no advice to hold`() {
        queries.stored += StrengthActivity(
            1, LocalDateTime.of(today, LocalTime.of(18, 0)), today.atTime(18, 0).toInstant(ZoneOffset.UTC),
            StrengthSession(null, emptyList(), (0..2).map { StrengthSet(it, null, "CORE", null, 12, null, 30.0, null) }),
        )
        sore(BodyPart.LOWER_BACK)

        assertThat(service.overview(TEST_USER).advice).isEmpty()
    }

    @Test
    fun `HOLD advice can be marked done and then leaves the open list`() {
        session(101, 2, "DEADLIFT", "ROMANIAN_DEADLIFT", 30.0)
        sore(BodyPart.LOWER_BACK)
        val id = service.overview(TEST_USER).advice.single().id

        val after = service.decide(TEST_USER, id, AdviceDecision.DONE)

        assertThat(after.advice).isEmpty()
        assertThat(after.exercises.single().openAdvice).isFalse()
    }

    @Test
    fun `the HOLD part is PAIN before SORE, whatever the order of the entries (P9)`() {
        session(101, 2, "DEADLIFT", "ROMANIAN_DEADLIFT", 30.0)
        bodyLog.upsert(TEST_USER, rating("2026-11-21", BodyPart.HAMSTRING_INNER_LEFT, BodyKind.PAIN, BodySeverity.MILD))
        sore(BodyPart.LOWER_BACK, BodySeverity.BAD)

        val a = service.overview(TEST_USER).advice.single()

        assertThat(a.part).isEqualTo(BodyPart.HAMSTRING_INNER_LEFT)
        assertThat(a.reason).isEqualTo(AdviceReason.PART_PAIN)
    }

    @Test
    fun `the HOLD part is the worse severity of the same kind, then the S13 order`() {
        session(101, 2, "DEADLIFT", "ROMANIAN_DEADLIFT", 30.0)
        bodyLog.upsert(TEST_USER, rating("2026-11-21", BodyPart.HAMSTRING_INNER_LEFT, BodyKind.SORE, BodySeverity.BAD))
        sore(BodyPart.LOWER_BACK, BodySeverity.MODERATE)
        assertThat(service.overview(TEST_USER).advice.single().part).isEqualTo(BodyPart.HAMSTRING_INNER_LEFT)

        // same kind and severity: S13 order, the later entry first, then the catalogue order
        bodyLog.upsert(TEST_USER, rating("2026-11-23", BodyPart.HAMSTRING_INNER_LEFT, BodyKind.SORE, BodySeverity.MODERATE))
        assertThat(service.overview(TEST_USER).advice.single().part).isEqualTo(BodyPart.HAMSTRING_INNER_LEFT)
        bodyLog.upsert(TEST_USER, rating("2026-11-23", BodyPart.LOWER_BACK, BodyKind.SORE, BodySeverity.MODERATE))
        assertThat(service.overview(TEST_USER).advice.single().part).isEqualTo(BodyPart.LOWER_BACK)
    }

    @Test
    fun `a held exercise never shows a heavier next weight, also without an advice (P8)`() {
        // planned 35 kg, lifted 30 kg x 12 x 3: no advice (32 is below the plan), the plain nextKg is 32
        val date = today.minusDays(2)
        queries.stored += StrengthActivity(
            101, LocalDateTime.of(date, LocalTime.of(18, 0)), date.atTime(18, 0).toInstant(ZoneOffset.UTC),
            StrengthSession(
                "Kracht", listOf(StrengthStep(0, "REPS", 12, "DEADLIFT", "ROMANIAN_DEADLIFT", 35.0, 3)),
                (0..2).map { StrengthSet(it, null, "DEADLIFT", "ROMANIAN_DEADLIFT", 12, 30.0, 30.0, 0) },
            ),
        )
        assertThat(service.overview(TEST_USER).exercises.single().nextKg).isEqualTo(32.0)

        sore(BodyPart.LOWER_BACK)

        val overview = service.overview(TEST_USER)
        assertThat(overview.advice).isEmpty()
        assertThat(overview.exercises.single().nextKg).isEqualTo(30.0)
    }

    @Test
    fun `K7 the original advice id is not decidable while it is held, and neither is a HOLD id once the spot is gone or only SORE MILD`() {
        session(101, 2, "DEADLIFT", "ROMANIAN_DEADLIFT", 30.0)
        sore(BodyPart.LOWER_BACK)

        assertThatThrownBy { service.decide(TEST_USER, "ADD_WEIGHT:$deadlift:101", AdviceDecision.DONE) }.isInstanceOf(NoAdviceException::class.java)
        service.decide(TEST_USER, "HOLD:$deadlift:101", AdviceDecision.DONE)
        service.undo(TEST_USER, "HOLD:$deadlift:101")

        sore(BodyPart.LOWER_BACK, BodySeverity.MILD)
        assertThatThrownBy { service.decide(TEST_USER, "HOLD:$deadlift:101", AdviceDecision.DONE) }.isInstanceOf(NoAdviceException::class.java)
        bodyLog.rows.clear()
        assertThatThrownBy { service.decide(TEST_USER, "HOLD:$deadlift:101", AdviceDecision.DISMISSED) }.isInstanceOf(NoAdviceException::class.java)
        assertThat(states.decided).isEmpty()
        service.decide(TEST_USER, "ADD_WEIGHT:$deadlift:101", AdviceDecision.DONE)
    }
}
