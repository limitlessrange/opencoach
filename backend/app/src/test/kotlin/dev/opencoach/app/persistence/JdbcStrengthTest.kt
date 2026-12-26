package dev.opencoach.app.persistence

import dev.opencoach.app.support.testUser
import dev.opencoach.app.support.PersistenceTest
import dev.opencoach.app.support.TEST_NOW
import dev.opencoach.app.support.activityFile
import dev.opencoach.app.support.activitySummary
import dev.opencoach.core.strength.AdviceDecision
import dev.opencoach.core.strength.ExerciseSettingValues
import dev.opencoach.core.strength.StrengthSession
import dev.opencoach.core.strength.StrengthSet
import dev.opencoach.core.strength.StrengthStatus
import dev.opencoach.core.strength.StrengthStep
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import java.time.Instant

/** ADR 0015 section 2 on a real Postgres: REPLACE semantics, statuses, and the two user-state tables. */
@PersistenceTest
class JdbcStrengthTest @Autowired constructor(
    private val activities: JdbcActivityRepository,
    private val strength: JdbcStrengthRepository,
    private val settings: JdbcStrengthSettingsRepository,
    private val states: JdbcStrengthAdviceStateRepository,
    private val jdbc: JdbcTemplate,
) {
    private val t0 = Instant.parse("2026-03-10T08:00:00Z")
    private val step = StrengthStep(0, "REPS", 12, "BENCH_PRESS", "DUMBBELL_BENCH_PRESS", 18.0, 3)
    private val set = StrengthSet(0, t0, "BENCH_PRESS", "DUMBBELL_BENCH_PRESS", 12, 18.5, 31.5, 0)

    private fun status(id: Long) = jdbc.queryForObject("SELECT strength_status FROM activity WHERE activity_id = ?", String::class.java, id)
    private fun count(table: String, id: Long): Int = checkNotNull(jdbc.queryForObject("SELECT count(*) FROM $table WHERE activity_id = ?", Int::class.java, id))

    private fun stored(id: Long, start: Instant? = t0) {
        activities.upsertSummaries(testUser(), listOf(activitySummary(id, start)))
        activities.saveFile(testUser(), activityFile(id, 100))
    }

    @Test
    fun `new activities start PENDING and the backfill only sees those whose file is DONE, newest first, up to the limit`() {
        stored(1, Instant.parse("2026-03-01T08:00:00Z"))
        stored(2, Instant.parse("2026-03-03T08:00:00Z"))
        stored(3, Instant.parse("2026-03-02T08:00:00Z"))
        activities.upsertSummaries(testUser(), listOf(activitySummary(4))) // file still PENDING
        assertThat(status(4)).isEqualTo("PENDING")

        assertThat(strength.pendingStrengthIds(testUser(), 10)).containsExactly(2L, 3L, 1L)
        assertThat(strength.pendingStrengthIds(testUser(), 2)).containsExactly(2L, 3L)
        assertThat(strength.fitBytes(testUser(), 1)).containsExactly(1, 2, 3)
        assertThat(strength.fitBytes(testUser(), 4)).isNull()
    }

    @Test
    fun `a deleted file (ADR 0046) is no longer pending even when the status is PENDING again, and the stored session stays`() {
        stored(1)
        strength.saveStrength(testUser(), 1, StrengthSession("W", listOf(step), listOf(set)))
        jdbc.update("UPDATE activity SET strength_status = 'PENDING' WHERE activity_id = 1")
        assertThat(strength.pendingStrengthIds(testUser(), 10)).containsExactly(1L)

        jdbc.update("DELETE FROM activity_file WHERE activity_id = 1")

        assertThat(strength.pendingStrengthIds(testUser(), 10)).describedAs("no file, nothing to decode").isEmpty()
        assertThat(strength.fitBytes(testUser(), 1)).isNull()
        assertThat(count("strength_set", 1)).describedAs("the decoded sets stay").isEqualTo(1)
    }

    @Test
    fun `saving stores steps and sets, marks DONE and reads them back with the workout name`() {
        stored(1)

        strength.saveStrength(testUser(), 1, StrengthSession("Kracht Blok 1 - Dag B", listOf(step), listOf(set, set.copy(seq = 1, reps = null, weightKg = null, stepIndex = null, category = null, exerciseName = null))))

        assertThat(status(1)).isEqualTo("DONE")
        assertThat(strength.pendingStrengthIds(testUser(), 10)).isEmpty()
        val read = strength.activities(testUser()).single()
        assertThat(read.activityId).isEqualTo(1)
        assertThat(read.startTime).isEqualTo(t0)
        assertThat(read.startTimeLocal).isNotNull()
        assertThat(read.session.workoutName).isEqualTo("Kracht Blok 1 - Dag B")
        assertThat(read.session.steps).containsExactly(step)
        assertThat(read.session.sets).containsExactly(
            set,
            StrengthSet(1, t0, null, null, null, null, 31.5, null),
        )
    }

    @Test
    fun `a stored session with no set and no categorised step is left out of the read, rows stay (ADR 0048 R9)`() {
        stored(1)
        stored(2, Instant.parse("2026-03-11T08:00:00Z"))
        stored(3, Instant.parse("2026-03-12T08:00:00Z"))
        val interval = step.copy(category = null, exerciseName = null)
        // Rows stored before the rule: DONE with uncategorised steps only.
        strength.saveStrength(testUser(), 1, StrengthSession("Intervals", listOf(interval, interval.copy(index = 1)), emptyList()))
        strength.saveStrength(testUser(), 2, StrengthSession("W", listOf(step), emptyList()))
        strength.saveStrength(testUser(), 3, StrengthSession(null, listOf(interval), listOf(set)))

        assertThat(strength.activities(testUser()).map { it.activityId }).containsExactly(2L, 3L)
        assertThat(count("strength_workout_step", 1)).isEqualTo(2)
        assertThat(status(1)).isEqualTo("DONE")
    }

    @Test
    fun `saving again REPLACES the earlier steps and sets`() {
        stored(1)
        strength.saveStrength(testUser(), 1, StrengthSession("Old", listOf(step, step.copy(index = 1)), listOf(set, set.copy(seq = 1))))

        strength.saveStrength(testUser(), 1, StrengthSession("New", listOf(step.copy(weightKg = 20.0)), listOf(set.copy(reps = 10))))

        assertThat(count("strength_workout_step", 1)).isEqualTo(1)
        assertThat(count("strength_set", 1)).isEqualTo(1)
        val read = strength.activities(testUser()).single().session
        assertThat(read.workoutName).isEqualTo("New")
        assertThat(read.steps.single().weightKg).isEqualTo(20.0)
        assertThat(read.sets.single().reps).isEqualTo(10)
    }

    @Test
    fun `NONE and FAILED remove any rows and a file that can never arrive is NONE`() {
        stored(1)
        stored(2)
        strength.saveStrength(testUser(), 1, StrengthSession(null, listOf(step), listOf(set)))
        strength.saveStrength(testUser(), 2, StrengthSession(null, listOf(step), listOf(set)))
        // The same counts see the rows before they go (ADR 0019 U4).
        assertThat(count("strength_set", 1) + count("strength_workout_step", 2)).isEqualTo(2)

        strength.markStrength(testUser(), 1, StrengthStatus.NONE)
        strength.markStrength(testUser(), 2, StrengthStatus.FAILED)

        assertThat(status(1)).isEqualTo("NONE")
        assertThat(status(2)).isEqualTo("FAILED")
        assertThat(count("strength_set", 1) + count("strength_workout_step", 2)).isZero()
        assertThat(strength.activities(testUser())).isEmpty()

        activities.upsertSummaries(testUser(), listOf(activitySummary(3), activitySummary(4)))
        activities.markFileUnavailable(testUser(), 3, "gone")
        activities.recordFileFailure(testUser(), 4, "flaky", maxAttempts = 2)
        assertThat(status(4)).describedAs("retryable").isEqualTo("PENDING")
        activities.recordFileFailure(testUser(), 4, "flaky", maxAttempts = 2)
        assertThat(listOf(status(3), status(4))).containsExactly("NONE", "NONE")
    }

    @Test
    fun `deleting an activity removes its steps and sets`() {
        stored(1)
        strength.saveStrength(testUser(), 1, StrengthSession(null, listOf(step), listOf(set)))
        assertThat(count("strength_set", 1) + count("strength_workout_step", 1)).isEqualTo(2)

        jdbc.update("DELETE FROM activity WHERE activity_id = 1")

        assertThat(count("strength_set", 1) + count("strength_workout_step", 1)).isZero()
    }

    @Test
    fun `settings are upserted per exercise key and deleted`() {
        settings.save(testUser(), "A", ExerciseSettingValues(8, 12, 3, 2.0), TEST_NOW)
        settings.save(testUser(), "B", ExerciseSettingValues(5, 8, 5, 2.5), TEST_NOW)
        settings.save(testUser(), "A", ExerciseSettingValues(6, 10, 4, 0.25), TEST_NOW.plusSeconds(60))

        assertThat(settings.all(testUser())).containsExactlyInAnyOrderEntriesOf(
            mapOf("A" to ExerciseSettingValues(6, 10, 4, 0.25), "B" to ExerciseSettingValues(5, 8, 5, 2.5)),
        )
        assertThat(jdbc.queryForObject("SELECT updated_at FROM strength_exercise_setting WHERE exercise_key = 'A'", java.time.OffsetDateTime::class.java)?.toInstant())
            .isEqualTo(TEST_NOW.plusSeconds(60))

        settings.delete(testUser(), "A")
        settings.delete(testUser(), "A")
        assertThat(settings.all(testUser()).keys).containsExactly("B")
    }

    @Test
    fun `the ADR 0020 week hold id is stored like any other advice id`() {
        states.save(testUser(), "HOLD_WEEK:BENCH_PRESS.DUMBBELL_BENCH_PRESS:24801123073", AdviceDecision.DISMISSED, TEST_NOW)

        assertThat(states.all(testUser())).containsOnlyKeys("HOLD_WEEK:BENCH_PRESS.DUMBBELL_BENCH_PRESS:24801123073")
        states.delete(testUser(), "HOLD_WEEK:BENCH_PRESS.DUMBBELL_BENCH_PRESS:24801123073")
        assertThat(states.all(testUser())).isEmpty()
    }

    @Test
    fun `an advice decision is replaced by the latest one and delete is idempotent`() {
        states.save(testUser(), "X", AdviceDecision.DONE, TEST_NOW)
        states.save(testUser(), "Y", AdviceDecision.DISMISSED, TEST_NOW)
        states.save(testUser(), "X", AdviceDecision.DISMISSED, TEST_NOW.plusSeconds(5))

        assertThat(states.all(testUser())).containsExactlyInAnyOrderEntriesOf(mapOf("X" to AdviceDecision.DISMISSED, "Y" to AdviceDecision.DISMISSED))

        states.delete(testUser(), "X")
        states.delete(testUser(), "X")
        assertThat(states.all(testUser()).keys).containsExactly("Y")
    }
}
