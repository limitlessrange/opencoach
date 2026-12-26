package dev.opencoach.core.strength

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.body.FakeBodyLogRepository
import dev.opencoach.core.owner.*
import dev.opencoach.core.bodycoach.BodyCoach
import dev.opencoach.core.bodycoach.TEST_MAPPINGS
import dev.opencoach.core.bodycoach.libraryOf
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

/** ADR 0015 section 4, rule by rule. Today = 2026-11-23 (UTC), fixed clock, in-memory fakes. */
class StrengthCoachTest {
    private val today = LocalDate.of(2026, 11, 23)
    private val queries = FakeStrengthQueries()
    private val settings = FakeStrengthSettings()
    private val states = FakeAdviceStates()
    private val bodyLog = FakeBodyLogRepository()
    private val bodyCoach = BodyCoach(libraryOf(), TEST_MAPPINGS)
    private val pins = FakeStrengthPins()
    private val service = StrengthService(queries, settings, states, bodyLog, bodyCoach, Clock.fixed(Instant.parse("2026-11-23T10:00:00Z"), ZoneOffset.UTC), ZoneOffset.UTC, pins)

    private val bench = "BENCH_PRESS.DUMBBELL_BENCH_PRESS"
    private var nextSeq = 0

    private fun set(reps: Int?, kg: Double?, step: Int? = null, category: String? = "BENCH_PRESS", name: String? = "DUMBBELL_BENCH_PRESS") =
        StrengthSet(nextSeq++, null, category, name, reps, kg, 30.0, step)

    private fun step(index: Int, kg: Double?, reps: Int? = 12, rounds: Int = 3, category: String? = "BENCH_PRESS", name: String? = "DUMBBELL_BENCH_PRESS") =
        StrengthStep(index, "REPS", reps, category, name, kg, rounds)

    /** Adds an activity [daysAgo] days before today. */
    private fun activity(id: Long, daysAgo: Long, workout: String?, steps: List<StrengthStep>, vararg sets: StrengthSet) {
        val date = today.minusDays(daysAgo)
        queries.stored += StrengthActivity(
            id, LocalDateTime.of(date, java.time.LocalTime.of(18, 0)), date.atTime(18, 0).toInstant(ZoneOffset.UTC),
            StrengthSession(workout, steps, sets.toList()),
        )
    }

    private fun reps(kg: Double, vararg reps: Int, step: Int? = null) = reps.map { set(it, kg, step) }.toTypedArray()

    private fun workoutBench(id: Long, daysAgo: Long, plannedKg: Double, liftedKg: Double, vararg reps: Int, targetReps: Int = 12) =
        activity(id, daysAgo, "Kracht Blok 1 - Dag B", listOf(step(0, plannedKg, reps = targetReps)), *reps(liftedKg, *reps, step = 0))

    private fun advice() = service.overview(TEST_USER).advice

    @Test
    fun `a workout session that reached its target at the planned weight advises UPDATE_WORKOUT with TARGET_REACHED`() {
        workoutBench(24801123073, 2, 18.0, 18.0, 12, 12, 12)

        val a = advice().single()

        assertThat(a.id).isEqualTo("UPDATE_WORKOUT:$bench:24801123073")
        assertThat(a.kind).isEqualTo(AdviceKind.UPDATE_WORKOUT)
        assertThat(a.reason).isEqualTo(AdviceReason.TARGET_REACHED)
        assertThat(a.workoutName).isEqualTo("Kracht Blok 1 - Dag B")
        assertThat(a.sessionDate).isEqualTo(today.minusDays(2))
        assertThat(a.fromKg).isEqualTo(18.0)
        assertThat(a.toKg).isEqualTo(20.0)
        assertThat(a.evidence).isEqualTo(AdviceEvidence(3, listOf(12, 12, 12), 18.0, 12))
    }

    @Test
    fun `lifting more than the plan without reaching the target advises UPDATE_WORKOUT with LIFTED_HEAVIER to the lifted weight`() {
        workoutBench(1, 2, 18.0, 20.0, 10, 10, 9)

        val a = advice().single()

        assertThat(a.kind).isEqualTo(AdviceKind.UPDATE_WORKOUT)
        assertThat(a.reason).isEqualTo(AdviceReason.LIFTED_HEAVIER)
        assertThat(a.fromKg).isEqualTo(18.0)
        assertThat(a.toKg).isEqualTo(20.0)
    }

    @Test
    fun `when both hold TARGET_REACHED wins over LIFTED_HEAVIER and the next weight is a step above what was lifted`() {
        workoutBench(1, 2, 16.0, 18.0, 12, 12, 12)

        val a = advice().single()

        assertThat(a.reason).isEqualTo(AdviceReason.TARGET_REACHED)
        assertThat(a.fromKg).isEqualTo(16.0)
        assertThat(a.toKg).isEqualTo(20.0)
    }

    @Test
    fun `a free session that reached the default target advises ADD_WEIGHT without a workout name`() {
        activity(24781100000, 5, null, emptyList(), *reps(16.0, 12, 12, 13).map { it.copy(category = "SQUAT", exerciseName = "GOBLET_SQUAT") }.toTypedArray())

        val a = advice().single()

        assertThat(a.id).isEqualTo("ADD_WEIGHT:SQUAT.GOBLET_SQUAT:24781100000")
        assertThat(a.kind).isEqualTo(AdviceKind.ADD_WEIGHT)
        assertThat(a.reason).isEqualTo(AdviceReason.TARGET_REACHED)
        assertThat(a.workoutName).isNull()
        assertThat(a.fromKg).isEqualTo(16.0)
        assertThat(a.toKg).isEqualTo(18.0)
    }

    @Test
    fun `a free session that missed the target, or has too few working sets, gives no advice`() {
        activity(1, 2, null, emptyList(), *reps(16.0, 12, 12, 11))
        activity(2, 3, null, emptyList(), *reps(16.0, 12, 12).map { it.copy(category = "SQUAT", exerciseName = null) }.toTypedArray())

        assertThat(advice()).isEmpty()
    }

    @Test
    fun `no advice when the planned weight is already the next weight or higher`() {
        workoutBench(1, 2, 20.0, 18.0, 12, 12, 12) // next 20 = planned
        workoutBench(2, 1, 24.0, 18.0, 12, 12, 12) // planned heavier than next: not advised in v1

        assertThat(advice()).isEmpty()
        assertThat(service.overview(TEST_USER).exercises.single().plannedKg).isEqualTo(24.0)
    }

    @Test
    fun `only the latest session of an exercise decides, and a done workout edit resolves the advice by itself`() {
        workoutBench(1, 9, 18.0, 18.0, 12, 12, 12)
        assertThat(advice()).hasSize(1)

        workoutBench(2, 2, 18.0, 18.0, 12, 11, 10)
        assertThat(advice()).describedAs("the newer session did not reach it").isEmpty()

        workoutBench(3, 1, 20.0, 20.0, 12, 12, 11)
        assertThat(advice()).describedAs("planned 20 equals next 20").isEmpty()
    }

    @Test
    fun `settings precedence is the saved setting, then the Garmin workout, then the default`() {
        // Three sets of 10 at 16 kg linked to a step with 10 reps x 3 rounds.
        workoutBench(1, 2, 16.0, 16.0, 10, 10, 10, targetReps = 10)
        assertThat(service.exercise(TEST_USER, bench, 182).settings).isEqualTo(ExerciseSettings(8, 10, 3, 2.0, SettingsSource.WORKOUT))

        settings.saved[bench] = ExerciseSettingValues(6, 14, 4, 2.5)
        assertThat(service.exercise(TEST_USER, bench, 182).settings).isEqualTo(ExerciseSettings(6, 14, 4, 2.5, SettingsSource.SAVED))
        assertThat(advice()).describedAs("saved says 4 sets of 14").isEmpty()

        settings.saved.clear()
        queries.stored.clear()
        activity(2, 2, null, emptyList(), *reps(16.0, 10, 10, 10))
        assertThat(service.exercise(TEST_USER, bench, 182).settings).isEqualTo(ExerciseSettings(8, 12, 3, 2.0, SettingsSource.DEFAULT))
        assertThat(advice()).describedAs("default needs 12 reps").isEmpty()
    }

    @Test
    fun `the saved step and rep high change the advice, and the next weight is rounded half up to a quarter kilo`() {
        activity(1, 2, null, emptyList(), *reps(17.63, 12, 12, 12))
        assertThat(advice().single().toKg).describedAs("17.63 + 2.0 = 19.63").isEqualTo(19.75)

        settings.saved[bench] = ExerciseSettingValues(8, 12, 3, 0.25)
        assertThat(advice().single().toKg).describedAs("17.63 + 0.25 = 17.88").isEqualTo(18.0)
    }

    @Test
    fun `workout rounds are summed over linked steps, so left and right steps of one exercise need both sides`() {
        val steps = listOf(step(8, 12.0, reps = 10, rounds = 3), step(9, 12.0, reps = 10, rounds = 3))
        val both = reps(12.0, 10, 10, 10, step = 8) + reps(12.0, 10, 10, 10, step = 9)
        activity(1, 2, "Lower", steps, *both)

        assertThat(service.exercise(TEST_USER, bench, 182).settings).isEqualTo(ExerciseSettings(8, 10, 6, 2.0, SettingsSource.WORKOUT))
        assertThat(advice().single().evidence.sets).isEqualTo(6)

        queries.stored.clear()
        activity(2, 2, "Lower", steps, *(reps(12.0, 10, 10, 10, step = 8) + reps(12.0, 10, 10, step = 9)))
        assertThat(advice()).describedAs("5 of 6 sets").isEmpty()
    }

    @Test
    fun `advice is made up to 42 days after the session and not later`() {
        workoutBench(1, 42, 18.0, 18.0, 12, 12, 12)
        assertThat(advice()).hasSize(1)

        queries.stored.clear()
        workoutBench(2, 43, 18.0, 18.0, 12, 12, 12)
        assertThat(advice()).isEmpty()
        assertThat(service.overview(TEST_USER).exercises.single().nextKg).describedAs("still listed, with its next weight").isEqualTo(20.0)
    }

    @Test
    fun `a bodyweight exercise has no advice and no kilos but counts sessions and reps`() {
        listOf(3L, 10L).forEachIndexed { i, ago ->
            activity(i + 1L, ago, null, emptyList(), set(30, null, category = "PLANK", name = null), set(30, 0.0, category = "PLANK", name = null))
        }

        val summary = service.overview(TEST_USER).exercises.single()

        assertThat(service.overview(TEST_USER).advice).isEmpty()
        assertThat(summary).isEqualTo(
            ExerciseSummary("PLANK", "PLANK", null, 2, today.minusDays(3), null, null, null, Trend.NOT_ENOUGH, false),
        )
        val session = service.exercise(TEST_USER, "PLANK", 182).sessions.last()
        assertThat(session.topKg).isNull()
        assertThat(session.reps).isEqualTo(60)
        assertThat(session.sets).isEqualTo(2)
        assertThat(session.volumeKg).isZero()
        assertThat(session.targetReached).isFalse()
    }

    @Test
    fun `sets without a category are ignored`() {
        activity(1, 2, null, emptyList(), set(12, 10.0, category = null, name = null), set(12, 10.0, category = null, name = null))

        assertThat(service.overview(TEST_USER).exercises).isEmpty()
        assertThatThrownBy { service.exercise(TEST_USER, "UNKNOWN", 182) }.isInstanceOf(UnknownExerciseException::class.java)
    }

    @Test
    fun `done and dismissed advice is not returned as open, undo brings it back`() {
        workoutBench(1, 2, 18.0, 18.0, 12, 12, 12)
        val id = advice().single().id

        assertThat(service.decide(TEST_USER, id, AdviceDecision.DONE).advice).isEmpty()
        assertThat(service.overview(TEST_USER).exercises.single().openAdvice).isFalse()
        assertThat(service.exercise(TEST_USER, bench, 182).advice).isEmpty()
        assertThat(states.decided).containsEntry(id, AdviceDecision.DONE)

        assertThat(service.decide(TEST_USER, id, AdviceDecision.DONE).advice).describedAs("idempotent").isEmpty()
        service.decide(TEST_USER, id, AdviceDecision.DISMISSED)
        assertThat(states.decided).describedAs("the latest call wins").containsEntry(id, AdviceDecision.DISMISSED)

        assertThat(service.undo(TEST_USER, id).advice.map { it.id }).containsExactly(id)
        assertThat(service.overview(TEST_USER).exercises.single().openAdvice).isTrue()
        assertThat(service.undo(TEST_USER, id).advice).describedAs("no state is still fine").hasSize(1)
    }

    @Test
    fun `an id that is not advice is NoAdvice, and a newer session makes a new id`() {
        workoutBench(1, 9, 18.0, 18.0, 12, 12, 12)
        val old = advice().single().id
        assertThatThrownBy { service.decide(TEST_USER, "UPDATE_WORKOUT:$bench:999", AdviceDecision.DONE) }.isInstanceOf(NoAdviceException::class.java)

        service.decide(TEST_USER, old, AdviceDecision.DONE)
        workoutBench(2, 2, 18.0, 18.0, 12, 12, 12) // the user did not edit the workout: advice comes back

        assertThat(advice().map { it.id }).containsExactly("UPDATE_WORKOUT:$bench:2")
    }

    private fun history(vararg topKgs: Double) = topKgs.forEachIndexed { i, kg ->
        activity(100L + i, (topKgs.size - i) * 7L, null, emptyList(), *reps(kg, 5, 5, 5)) // never reaches the default target
    }

    private fun trend() = service.overview(TEST_USER).exercises.single().trend

    @Test
    fun `trend compares the latest top weight with the median of the four sessions before it`() {
        history(16.0, 16.0, 16.0, 16.0, 18.0)
        assertThat(trend()).isEqualTo(Trend.UP)

        queries.stored.clear()
        history(18.0, 18.0, 18.0, 18.0, 18.0)
        assertThat(trend()).isEqualTo(Trend.FLAT)

        queries.stored.clear()
        history(10.0, 20.0, 20.0, 20.0, 20.0, 18.0) // the first session is outside the window of four
        assertThat(trend()).isEqualTo(Trend.DOWN)

        queries.stored.clear()
        history(14.0, 18.0, 16.0) // median of 14 and 18 is 16
        assertThat(trend()).isEqualTo(Trend.FLAT)
    }

    @Test
    fun `fewer than three sessions is NOT_ENOUGH`() {
        history(16.0, 18.0)
        assertThat(trend()).isEqualTo(Trend.NOT_ENOUGH)
    }

    @Test
    fun `exercises are sorted by last date then key, advice by session date then key`() {
        activity(1, 5, null, emptyList(), *reps(16.0, 12, 12, 12).map { it.copy(category = "SQUAT", exerciseName = "GOBLET_SQUAT") }.toTypedArray())
        activity(2, 2, null, emptyList(), *reps(16.0, 12, 12, 12) + reps(20.0, 12, 12, 12).map { it.copy(category = "ROW", exerciseName = "DUMBBELL_ROW") })

        val overview = service.overview(TEST_USER)

        assertThat(overview.exercises.map { it.exerciseKey }).containsExactly(bench, "ROW.DUMBBELL_ROW", "SQUAT.GOBLET_SQUAT")
        assertThat(overview.advice.map { it.exerciseKey }).containsExactly(bench, "ROW.DUMBBELL_ROW", "SQUAT.GOBLET_SQUAT")
    }

    @Test
    fun `the exercise detail lists sessions oldest first inside the range with volume, reps and target flags`() {
        activity(1, 200, null, emptyList(), *reps(14.0, 12, 12, 12))
        activity(2, 20, null, emptyList(), *reps(16.0, 10, 9, 8))
        activity(3, 10, null, emptyList(), *reps(16.0, 12, 12, 12))

        val detail = service.exercise(TEST_USER, bench, 90)

        assertThat(detail.from).isEqualTo(today.minusDays(89))
        assertThat(detail.to).isEqualTo(today)
        assertThat(detail.sessions.map { it.activityId }).containsExactly(2L, 3L)
        assertThat(detail.sessions[0]).isEqualTo(ExerciseSession(today.minusDays(20), 2, null, 16.0, null, 432.0, 3, 27, listOf(10, 9, 8), false, e1rmKg = 21.5)) // 16 x 10 reps, Epley 21.33 to half a kilo (ADR 0015 K14)
        assertThat(detail.sessions[1].targetReached).isTrue()
        assertThat(service.exercise(TEST_USER, bench, 365).sessions).hasSize(3)
    }

    @Test
    fun `settings are validated before the key is looked up, and each bound is rejected`() {
        workoutBench(1, 2, 18.0, 18.0, 12, 12, 12)
        fun invalid(v: ExerciseSettingValues) =
            assertThatThrownBy { service.saveSettings(TEST_USER, bench, v, 182) }.isInstanceOf(InvalidSettingsException::class.java)

        invalid(ExerciseSettingValues(0, 12, 3, 2.0))
        invalid(ExerciseSettingValues(13, 12, 3, 2.0))
        invalid(ExerciseSettingValues(8, 51, 3, 2.0))
        invalid(ExerciseSettingValues(8, 12, 0, 2.0))
        invalid(ExerciseSettingValues(8, 12, 11, 2.0))
        invalid(ExerciseSettingValues(8, 12, 3, 0.0))
        invalid(ExerciseSettingValues(8, 12, 3, 20.25))
        invalid(ExerciseSettingValues(8, 12, 3, 2.3))
        assertThatThrownBy { service.saveSettings(TEST_USER, "NOPE", ExerciseSettingValues(8, 12, 3, 2.0), 182) }
            .isInstanceOf(UnknownExerciseException::class.java)
        assertThat(settings.saved).isEmpty()

        service.saveSettings(TEST_USER, bench, ExerciseSettingValues(1, 50, 10, 20.0), 182)
        service.saveSettings(TEST_USER, bench, ExerciseSettingValues(8, 12, 3, 0.25), 182)
        assertThat(settings.saved.getValue(bench)).isEqualTo(ExerciseSettingValues(8, 12, 3, 0.25))
        assertThat(service.deleteSettings(TEST_USER, bench, 182).settings.source).isEqualTo(SettingsSource.WORKOUT)
        assertThatThrownBy { service.deleteSettings(TEST_USER, "NOPE", 182) }.isInstanceOf(UnknownExerciseException::class.java)
    }

    @Test
    fun `the date is the local start date and an activity without any start time is skipped`() {
        queries.stored += StrengthActivity(
            1, LocalDateTime.parse("2026-11-22T23:30:00"), Instant.parse("2026-11-22T22:30:00Z"),
            StrengthSession(null, emptyList(), reps(16.0, 12, 12, 12).toList()),
        )
        queries.stored += StrengthActivity(2, null, null, StrengthSession(null, emptyList(), reps(16.0, 12, 12, 12).toList()))

        assertThat(service.overview(TEST_USER).exercises.single().lastDate).isEqualTo(LocalDate.of(2026, 11, 22))
    }

    @Test
    fun `a lighter warm-up step of the same exercise does not count for the target reps and sets`() {
        val steps = listOf(step(0, 10.0, reps = 15, rounds = 1), step(1, 18.0, reps = 12, rounds = 3))
        val sets = reps(10.0, 15, step = 0) + reps(18.0, 12, 12, 12, step = 1)
        activity(1, 2, "Dag B", steps, *sets)

        assertThat(service.exercise(TEST_USER, bench, 182).settings).isEqualTo(ExerciseSettings(8, 12, 3, 2.0, SettingsSource.WORKOUT))
        val a = advice().single()
        assertThat(a.reason).isEqualTo(AdviceReason.TARGET_REACHED)
        assertThat(a.fromKg).isEqualTo(18.0)
        assertThat(a.toKg).isEqualTo(20.0)
    }

    @Test
    fun `a plan whose steps carry no weight gives ADD_WEIGHT with the workout settings`() {
        activity(1, 2, "Dag B", listOf(step(0, null, reps = 10, rounds = 3)), *reps(16.0, 10, 10, 10, step = 0))

        val a = advice().single()

        assertThat(a.kind).isEqualTo(AdviceKind.ADD_WEIGHT)
        assertThat(a.fromKg).isEqualTo(16.0)
        assertThat(service.exercise(TEST_USER, bench, 182).settings).isEqualTo(ExerciseSettings(8, 10, 3, 2.0, SettingsSource.WORKOUT))
    }

    @Test
    fun `a saved setting changes targetReached of the historic sessions`() {
        activity(1, 20, null, emptyList(), *reps(16.0, 10, 10, 10))
        activity(2, 10, null, emptyList(), *reps(16.0, 12, 12, 12))
        assertThat(service.exercise(TEST_USER, bench, 182).sessions.map { it.targetReached }).containsExactly(false, true)

        settings.saved[bench] = ExerciseSettingValues(6, 10, 3, 2.0)

        assertThat(service.exercise(TEST_USER, bench, 182).sessions.map { it.targetReached }).containsExactly(true, true)
    }

    @Test
    fun `trend is NOT_ENOUGH when none of the previous sessions has a weight and unweighted ones are skipped in the median`() {
        activity(1, 30, null, emptyList(), set(10, null), set(10, 0.0))
        activity(2, 20, null, emptyList(), set(10, null))
        activity(3, 10, null, emptyList(), *reps(16.0, 5, 5, 5))
        assertThat(trend()).isEqualTo(Trend.NOT_ENOUGH)

        queries.stored.clear()
        activity(1, 40, null, emptyList(), *reps(14.0, 5, 5, 5))
        activity(2, 30, null, emptyList(), set(10, null))
        activity(3, 20, null, emptyList(), *reps(18.0, 5, 5, 5))
        activity(4, 10, null, emptyList(), *reps(17.0, 5, 5, 5)) // median of 14 and 18 is 16
        assertThat(trend()).isEqualTo(Trend.UP)
    }

    @Test
    fun `the start date is the local date, falling back to the start time in the zone`() {
        queries.stored += StrengthActivity(
            1, LocalDateTime.parse("2026-11-22T23:30:00"), Instant.parse("2026-11-23T00:30:00Z"),
            StrengthSession(null, emptyList(), reps(16.0, 12, 12, 12).toList()),
        )
        assertThat(service.overview(TEST_USER).exercises.single().lastDate).describedAs("local date wins over the UTC day").isEqualTo(LocalDate.of(2026, 11, 22))

        queries.stored.clear()
        queries.stored += StrengthActivity(
            2, null, Instant.parse("2026-11-20T10:00:00Z"),
            StrengthSession(null, emptyList(), reps(16.0, 12, 12, 12).toList()),
        )
        assertThat(service.overview(TEST_USER).exercises.single().lastDate).isEqualTo(LocalDate.of(2026, 11, 20))
    }

    @Test
    fun `decide builds its overview from the same clock read as its check`() {
        workoutBench(1, 2, 18.0, 18.0, 12, 12, 12)
        var reads = 0
        val counting = object : Clock() {
            override fun getZone() = ZoneOffset.UTC
            override fun withZone(zone: java.time.ZoneId) = this
            override fun instant(): Instant { reads++; return Instant.parse("2026-11-23T10:00:00Z") }
        }
        val counted = StrengthService(queries, settings, states, bodyLog, bodyCoach, counting, ZoneOffset.UTC, pins)

        counted.decide(TEST_USER, advice().single().id, AdviceDecision.DONE)

        assertThat(reads).isEqualTo(1)
    }

    @Test
    fun `lifting heavier than planned needs every working set at repLow, otherwise there is no advice and nextKg is the plan`() {
        workoutBench(1, 2, 17.5, 20.0, 10, 6, targetReps = 10) // repHigh 10 -> repLow 8; 6 < 8

        assertThat(advice()).isEmpty()
        assertThat(service.overview(TEST_USER).exercises.single().nextKg).isEqualTo(17.5)
    }

    @Test
    fun `CARDIO sets are in no overview, no exercise list, no advice and no coach key while the rest of the session is (ADR 0048 R10)`() {
        // Three heavy, "target reached" CARDIO sets would be ADD_WEIGHT advice if CARDIO were an exercise to progress in.
        val cardio = reps(30.0, 12, 12, 12).map { it.copy(category = "CARDIO", exerciseName = null) }
        val benchSets = reps(20.0, 12, 12, 12)
        activity(1, 0, null, emptyList(), *(cardio + benchSets).toTypedArray())

        val overview = service.overview(TEST_USER)

        assertThat(overview.exercises.map { it.exerciseKey }).containsExactly(bench)
        assertThat(overview.advice.map { it.exerciseKey }).containsExactly(bench)
        assertThatThrownBy { service.exercise(TEST_USER, "CARDIO", 182) }.isInstanceOf(UnknownExerciseException::class.java)
        assertThat(service.coachInput(TEST_USER, today, emptyList()).keysToday).containsExactly(bench)
    }

    @Test
    fun `a session that held only CARDIO work shows nothing on the strength screens`() {
        activity(1, 0, null, emptyList(), *reps(30.0, 12, 12, 12).map { it.copy(category = "CARDIO", exerciseName = "JUMPING_JACKS") }.toTypedArray())

        assertThat(service.overview(TEST_USER).exercises).isEmpty()
        assertThat(advice()).isEmpty()
        assertThat(service.coachInput(TEST_USER, today, emptyList()).keysToday).isEmpty()
    }

    @Test
    fun `lifting heavier than planned with every working set at repLow advises LIFTED_HEAVIER`() {
        workoutBench(1, 2, 17.5, 20.0, 10, 8, targetReps = 10)

        val a = advice().single()

        assertThat(a.reason).isEqualTo(AdviceReason.LIFTED_HEAVIER)
        assertThat(a.fromKg).isEqualTo(17.5)
        assertThat(a.toKg).isEqualTo(20.0)
        assertThat(service.overview(TEST_USER).exercises.single().nextKg).isEqualTo(20.0)
    }
}
