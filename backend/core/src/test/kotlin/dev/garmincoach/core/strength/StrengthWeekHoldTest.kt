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
import dev.garmincoach.core.fitness.WeekVerdict
import dev.garmincoach.core.status.HealingRules
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset

/** ADR 0020 section 5: while the effective weekly verdict is WATCH, every weight increase becomes HOLD (WEEK_CAREFUL). */
class StrengthWeekHoldTest {
    private val today = LocalDate.of(2026, 11, 23)
    private val queries = FakeStrengthQueries()
    private val states = FakeAdviceStates()
    private val bodyLog = FakeBodyLogRepository()
    private var week: WeekVerdict? = null
    private val service = StrengthService(
        queries, FakeStrengthSettings(), states, bodyLog, BodyCoach(libraryOf(), TEST_MAPPINGS),
        Clock.fixed(Instant.parse("2026-11-23T10:00:00Z"), ZoneOffset.UTC), ZoneOffset.UTC, FakeStrengthPins(),
    ) { _, _ -> week }

    private val deadlift = "DEADLIFT.ROMANIAN_DEADLIFT"
    private val bench = "BENCH_PRESS.DUMBBELL_BENCH_PRESS"

    /** A session [daysAgo] with 3 x 12 at [kg] (the default target): it advises ADD_WEIGHT. */
    private fun session(id: Long, daysAgo: Long, category: String, name: String, kg: Double) {
        val date = today.minusDays(daysAgo)
        queries.stored += StrengthActivity(
            id, LocalDateTime.of(date, LocalTime.of(18, 0)), date.atTime(18, 0).toInstant(ZoneOffset.UTC),
            StrengthSession(null, emptyList(), (0..2).map { StrengthSet(it, null, category, name, 12, kg, 30.0, null) }),
        )
    }

    @Test
    fun `WATCH turns ADD_WEIGHT into a HOLD with WEEK_CAREFUL, no part and its own HOLD_WEEK id`() {
        session(101, 2, "DEADLIFT", "ROMANIAN_DEADLIFT", 30.0)
        week = WeekVerdict.WATCH

        val overview = service.overview(TEST_USER)
        val a = overview.advice.single()

        assertThat(a.id).isEqualTo("HOLD_WEEK:$deadlift:101")
        assertThat(a.kind).isEqualTo(AdviceKind.HOLD)
        assertThat(a.reason).isEqualTo(AdviceReason.WEEK_CAREFUL)
        assertThat(a.part).isNull()
        assertThat(a.fromKg).isEqualTo(30.0)
        assertThat(a.toKg).isEqualTo(30.0)
        assertThat(overview.exercises.single().nextKg).isEqualTo(30.0)
    }

    @Test
    fun `WATCH turns UPDATE_WORKOUT into a HOLD at the top weight too`() {
        val date = today.minusDays(2)
        queries.stored += StrengthActivity(
            101, LocalDateTime.of(date, LocalTime.of(18, 0)), date.atTime(18, 0).toInstant(ZoneOffset.UTC),
            StrengthSession(
                "Kracht", listOf(StrengthStep(0, "REPS", 12, "DEADLIFT", "ROMANIAN_DEADLIFT", 30.0, 3)),
                (0..2).map { StrengthSet(it, null, "DEADLIFT", "ROMANIAN_DEADLIFT", 12, 30.0, 30.0, 0) },
            ),
        )
        assertThat(service.overview(TEST_USER).advice.single().kind).isEqualTo(AdviceKind.UPDATE_WORKOUT)

        week = WeekVerdict.WATCH
        val a = service.overview(TEST_USER).advice.single()

        assertThat(a.kind).isEqualTo(AdviceKind.HOLD)
        assertThat(a.reason).isEqualTo(AdviceReason.WEEK_CAREFUL)
        assertThat(a.toKg).isEqualTo(30.0)
    }

    @Test
    fun `a pain or sore hold wins over WEEK_CAREFUL and keeps its reason and part`() {
        session(101, 2, "DEADLIFT", "ROMANIAN_DEADLIFT", 30.0)
        session(102, 3, "BENCH_PRESS", "DUMBBELL_BENCH_PRESS", 18.0)
        bodyLog.upsert(TEST_USER, rating("2026-11-22", BodyPart.LOWER_BACK, BodyKind.SORE, BodySeverity.MODERATE))
        week = WeekVerdict.WATCH

        val byKey = service.overview(TEST_USER).advice.associateBy { it.exerciseKey }

        assertThat(byKey.getValue(deadlift).reason).isEqualTo(AdviceReason.PART_SORE)
        assertThat(byKey.getValue(deadlift).part).isEqualTo(BodyPart.LOWER_BACK)
        assertThat(byKey.getValue(bench).reason).isEqualTo(AdviceReason.WEEK_CAREFUL)
        assertThat(byKey.getValue(bench).part).isNull()
    }

    @Test
    fun `STABLE, FITTER and no verdict leave the advice alone, and the original advice returns after WATCH`() {
        session(101, 2, "DEADLIFT", "ROMANIAN_DEADLIFT", 30.0)

        for (v in listOf(null, WeekVerdict.STABLE, WeekVerdict.FITTER)) {
            week = v
            val a = service.overview(TEST_USER).advice.single()
            assertThat(a.id).isEqualTo("ADD_WEIGHT:$deadlift:101")
            assertThat(a.reason).isEqualTo(AdviceReason.TARGET_REACHED)
        }
        week = WeekVerdict.WATCH
        assertThat(service.overview(TEST_USER).advice.single().reason).isEqualTo(AdviceReason.WEEK_CAREFUL)
        week = WeekVerdict.STABLE
        assertThat(service.overview(TEST_USER).advice.single().id).isEqualTo("ADD_WEIGHT:$deadlift:101")
    }

    @Test
    fun `a WEEK_CAREFUL hold can be marked done, undone and dismissed like other HOLD advice`() {
        session(101, 2, "DEADLIFT", "ROMANIAN_DEADLIFT", 30.0)
        week = WeekVerdict.WATCH
        val id = service.overview(TEST_USER).advice.single().id

        val done = service.decide(TEST_USER, id, AdviceDecision.DONE)
        assertThat(done.advice).isEmpty()
        assertThat(states.decided).containsEntry("HOLD_WEEK:$deadlift:101", AdviceDecision.DONE)

        assertThat(service.undo(TEST_USER, id).advice.single().reason).isEqualTo(AdviceReason.WEEK_CAREFUL)
        assertThat(service.decide(TEST_USER, id, AdviceDecision.DISMISSED).advice).isEmpty()
    }

    @Test
    fun `the done state of the hold does not carry over to the original advice once the week is not WATCH`() {
        session(101, 2, "DEADLIFT", "ROMANIAN_DEADLIFT", 30.0)
        week = WeekVerdict.WATCH
        service.decide(TEST_USER, "HOLD_WEEK:$deadlift:101", AdviceDecision.DONE)

        week = WeekVerdict.STABLE

        assertThat(service.overview(TEST_USER).advice.single().id).isEqualTo("ADD_WEIGHT:$deadlift:101")
    }

    @Test
    fun `W13 a dismissed week hold does not hide a PART_PAIN hold for the same exercise, which the pain-aware coach still sees`() {
        session(101, 2, "DEADLIFT", "ROMANIAN_DEADLIFT", 30.0)
        week = WeekVerdict.WATCH
        service.decide(TEST_USER, "HOLD_WEEK:$deadlift:101", AdviceDecision.DISMISSED)
        assertThat(service.overview(TEST_USER).advice).isEmpty()

        bodyLog.upsert(TEST_USER, rating("2026-11-22", BodyPart.LOWER_BACK, BodyKind.PAIN, BodySeverity.MODERATE))

        val a = service.overview(TEST_USER).advice.single()
        assertThat(a.id).isEqualTo("HOLD:$deadlift:101")
        assertThat(a.reason).isEqualTo(AdviceReason.PART_PAIN)
        val spots = HealingRules.spots(bodyLog.all(TEST_USER), today)
        assertThat(service.coachInput(TEST_USER, today, spots).held.map { it.id }).containsExactly("HOLD:$deadlift:101")
    }

    @Test
    fun `W13 a dismissed PART hold does not hide the week hold once the spot is gone, and the reverse stays separate`() {
        session(101, 2, "DEADLIFT", "ROMANIAN_DEADLIFT", 30.0)
        week = WeekVerdict.WATCH
        bodyLog.upsert(TEST_USER, rating("2026-11-22", BodyPart.LOWER_BACK, BodyKind.PAIN, BodySeverity.MODERATE))
        service.decide(TEST_USER, "HOLD:$deadlift:101", AdviceDecision.DISMISSED)
        assertThat(service.overview(TEST_USER).advice).isEmpty()

        bodyLog.rows.clear()

        val a = service.overview(TEST_USER).advice.single()
        assertThat(a.id).isEqualTo("HOLD_WEEK:$deadlift:101")
        assertThat(a.reason).isEqualTo(AdviceReason.WEEK_CAREFUL)
        assertThat(states.decided.keys).containsExactly("HOLD:$deadlift:101")
    }

    @Test
    fun `the pain-aware coach only sees spot holds, never the week hold`() {
        session(101, 2, "DEADLIFT", "ROMANIAN_DEADLIFT", 30.0)
        week = WeekVerdict.WATCH

        assertThat(service.coachInput(TEST_USER, today, emptyList()).held).isEmpty()
    }
}
