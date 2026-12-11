package dev.garmincoach.core.food

import dev.garmincoach.core.planner.Intensity
import dev.garmincoach.core.planner.PlanWorkout
import dev.garmincoach.core.planner.PlannedKind
import dev.garmincoach.core.planner.WorkoutStatus
import dev.garmincoach.core.workout.WorkoutActivity
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate
import kotlin.random.Random
import dev.garmincoach.core.planner.workout as plannedWorkout
import dev.garmincoach.core.workout.workout as activity

/** The training day (ADR 0022 F22, proposal B5 section 2): the class boundaries and the monotone property. */
class TrainingDayTest {
    private val date = LocalDate.of(2026, 12, 2)

    private fun item(
        kind: PlannedKind = PlannedKind.RUN, intensity: Intensity = Intensity.NORMAL, minutes: Int = 60, status: WorkoutStatus = WorkoutStatus.PLANNED,
    ): PlanWorkout = plannedWorkout(date, kind = kind, intensity = intensity, minutes = minutes, status = status)

    /** A finished activity of [minutes]; [aerobic] null = Garmin gave no training effect. */
    private fun done(id: Long, typeKey: String, minutes: Int, aerobic: Double? = 2.5, anaerobic: Double? = 0.5): WorkoutActivity =
        activity(id, "${date}T08:00:00Z", typeKey = typeKey, durationSeconds = minutes * 60.0).copy(aerobicTrainingEffect = aerobic, anaerobicTrainingEffect = anaerobic)

    private fun classOf(vararg items: PlanWorkout, activities: List<WorkoutActivity> = emptyList()) = TrainingDay.classify(items.toList(), activities).dayClass

    @Test
    fun `no session is a rest day with no strongest intensity`() {
        assertThat(TrainingDay.classify(emptyList(), emptyList())).isEqualTo(TrainingDayResult.REST)
    }

    @Test
    fun `the weighted minutes decide the class at 30 and 75`() {
        // EASY counts half: 59 min = 29.5 w LIGHT, 60 min = 30 w MODERATE. NORMAL: 74 min MODERATE, 75 min HARD.
        assertThat(classOf(item(intensity = Intensity.EASY, minutes = 59))).isEqualTo(DayClass.LIGHT)
        assertThat(classOf(item(intensity = Intensity.EASY, minutes = 60))).isEqualTo(DayClass.MODERATE)
        assertThat(classOf(item(minutes = 74))).isEqualTo(DayClass.MODERATE)
        assertThat(classOf(item(minutes = 75))).isEqualTo(DayClass.HARD)
    }

    @Test
    fun `the examples of the proposal 40 min easy run light, 60 min normal run moderate, 60 min hard or two 60 min sessions hard`() {
        assertThat(classOf(item(intensity = Intensity.EASY, minutes = 40))).isEqualTo(DayClass.LIGHT)
        assertThat(classOf(item(minutes = 60))).isEqualTo(DayClass.MODERATE)
        assertThat(classOf(item(intensity = Intensity.HARD, minutes = 60))).isEqualTo(DayClass.HARD)
        assertThat(classOf(item(kind = PlannedKind.STRENGTH, minutes = 60), item(kind = PlannedKind.WALK, minutes = 60))).isEqualTo(DayClass.HARD)
    }

    @Test
    fun `a run, ride or swim of 90 minutes is a long day, 89 minutes is not, other kinds never are`() {
        assertThat(classOf(item(kind = PlannedKind.RUN, minutes = 89))).isEqualTo(DayClass.HARD)
        assertThat(classOf(item(kind = PlannedKind.RUN, minutes = 90))).isEqualTo(DayClass.LONG)
        assertThat(classOf(item(kind = PlannedKind.CYCLING, minutes = 90))).isEqualTo(DayClass.LONG)
        assertThat(classOf(item(kind = PlannedKind.SWIM, minutes = 90))).isEqualTo(DayClass.LONG)
        assertThat(classOf(item(kind = PlannedKind.WALK, minutes = 200))).isEqualTo(DayClass.HARD)
        assertThat(classOf(item(kind = PlannedKind.STRENGTH, minutes = 120))).isEqualTo(DayClass.HARD)
        assertThat(TrainingDay.classify(listOf(item(kind = PlannedKind.CYCLING, minutes = 210)), emptyList()).longestLongMinutes).isEqualTo(210)
    }

    @Test
    fun `skipped and rest items count for nothing`() {
        assertThat(classOf(item(minutes = 120, status = WorkoutStatus.SKIPPED))).isEqualTo(DayClass.REST)
        assertThat(classOf(item(minutes = 120, intensity = Intensity.REST))).isEqualTo(DayClass.REST)
        assertThat(TrainingDay.classify(listOf(item(minutes = 120, status = WorkoutStatus.SKIPPED)), emptyList()).strongest).isNull()
    }

    @Test
    fun `mobility counts no minutes and never raises the class, yet an unskipped one keeps the old training add`() {
        val result = TrainingDay.classify(listOf(item(kind = PlannedKind.MOBILITY, intensity = Intensity.EASY, minutes = 90)), emptyList())

        assertThat(result.dayClass).isEqualTo(DayClass.REST)
        assertThat(result.minutes).isZero()
        assertThat(result.strongest).isEqualTo(Intensity.EASY)
    }

    @Test
    fun `a done session counts the minutes of its activity, not the planned ones`() {
        val planned = item(kind = PlannedKind.RUN, minutes = 60).copy(status = WorkoutStatus.DONE, activityId = 7)

        val result = TrainingDay.classify(listOf(planned), listOf(done(7, "running", 100)))

        assertThat(result.dayClass).isEqualTo(DayClass.LONG)
        assertThat(result.minutes).isEqualTo(100) // the activity is counted once, through its session
    }

    @Test
    fun `a session marked done by hand and its own activity count once, with the minutes of the activity`() {
        val manual = item(kind = PlannedKind.RUN, minutes = 60, intensity = Intensity.HARD).copy(status = WorkoutStatus.DONE, statusManual = true)

        val result = TrainingDay.classify(listOf(manual), listOf(done(7, "running", 100)))

        assertThat(result.minutes).isEqualTo(100)
        assertThat(result.dayClass).isEqualTo(DayClass.LONG)
        assertThat(result.weightedMinutes).isEqualTo(150.0) // 100 x 1.5, not plus the activity again
        assertThat(result.strongest).isEqualTo(Intensity.HARD)
    }

    @Test
    fun `a planned session and an unrelated activity of another kind both count`() {
        val planned = item(kind = PlannedKind.STRENGTH, minutes = 30)
        val manualRun = item(kind = PlannedKind.RUN, minutes = 20).copy(status = WorkoutStatus.DONE, statusManual = true)

        val result = TrainingDay.classify(listOf(planned, manualRun), listOf(done(7, "cycling", 50)))

        assertThat(result.minutes).isEqualTo(30 + 20 + 50)
    }

    @Test
    fun `two manual done sessions each take one activity of their kind, a third activity stays its own session`() {
        val a = item(kind = PlannedKind.RUN, minutes = 10).copy(status = WorkoutStatus.DONE, statusManual = true)
        val b = item(kind = PlannedKind.RUN, minutes = 10).copy(status = WorkoutStatus.DONE, statusManual = true)

        val result = TrainingDay.classify(listOf(a, b), listOf(done(1, "running", 30), done(2, "running", 40), done(3, "running", 50)))

        assertThat(result.minutes).isEqualTo(120)
    }

    @Test
    fun `an activity that no session holds is a session of its own, its intensity from the training effect`() {
        fun classOfActivity(aerobic: Double?, anaerobic: Double? = 0.5, type: String = "running") = classOf(activities = listOf(done(1, type, 60, aerobic, anaerobic)))

        assertThat(classOfActivity(1.5)).isEqualTo(DayClass.MODERATE) // LIGHT = EASY: 30 w
        assertThat(classOfActivity(2.5)).isEqualTo(DayClass.MODERATE) // MODERATE = NORMAL: 60 w
        assertThat(classOfActivity(3.5)).isEqualTo(DayClass.HARD) // HARD: 90 w
        assertThat(classOfActivity(null)).isEqualTo(DayClass.MODERATE) // unknown run: NORMAL
        assertThat(classOfActivity(null, type = "walking")).isEqualTo(DayClass.MODERATE) // unknown walk: EASY, 60 min = 30 w
        assertThat(TrainingDay.classify(emptyList(), listOf(done(1, "walking", 59, null, null))).dayClass).isEqualTo(DayClass.LIGHT) // 29.5 w
    }

    @Test
    fun `an activity of an unknown type counts as OTHER and a long ride activity makes a long day`() {
        assertThat(TrainingDay.classify(emptyList(), listOf(done(1, "kite_surfing", 60))).dayClass).isEqualTo(DayClass.MODERATE)
        assertThat(TrainingDay.classify(emptyList(), listOf(done(1, "road_biking", 180))).dayClass).isEqualTo(DayClass.LONG)
    }

    @Test
    fun `the long-day add is 5 kcal for each minute over an hour, at most 1000, nothing off a long day`() {
        fun add(minutes: Int, kind: PlannedKind = PlannedKind.CYCLING) = TrainingDay.longKcal(TrainingDay.classify(listOf(item(kind = kind, minutes = minutes)), emptyList()))

        assertThat(add(90)).isEqualTo(150)
        assertThat(add(120)).isEqualTo(300)
        assertThat(add(210)).isEqualTo(750)
        assertThat(add(300)).isEqualTo(1000) // 5 x 240 = 1200, capped
        assertThat(add(89)).isZero()
        assertThat(add(150, PlannedKind.WALK)).isZero()
    }

    @Test
    fun `property - adding a session or raising minutes or intensity never lowers the class, skipped rest and mobility never raise it`() {
        val r = Random(1202)
        val kinds = PlannedKind.entries
        val intensities = Intensity.entries
        repeat(5_000) {
            val items = (0 until r.nextInt(4)).map {
                item(kinds[r.nextInt(kinds.size)], intensities[r.nextInt(intensities.size)], 10 + r.nextInt(250), if (r.nextInt(6) == 0) WorkoutStatus.SKIPPED else WorkoutStatus.PLANNED)
            }
            val before = TrainingDay.classify(items, emptyList()).dayClass
            val extra = item(kinds[r.nextInt(kinds.size)], intensities[r.nextInt(intensities.size)], 10 + r.nextInt(250))
            assertThat(TrainingDay.classify(items + extra, emptyList()).dayClass.ordinal).`as`("adding $extra to $items").isGreaterThanOrEqualTo(before.ordinal)

            if (items.isNotEmpty()) {
                val bumped = items.toMutableList().also { it[0] = it[0].copy(minutes = it[0].minutes + 1 + r.nextInt(60), intensity = maxOf(it[0].intensity, intensities[r.nextInt(intensities.size)])) }
                assertThat(TrainingDay.classify(bumped, emptyList()).dayClass.ordinal).`as`("raising the first of $items").isGreaterThanOrEqualTo(before.ordinal)
            }
            val noise = listOf(
                item(minutes = 10 + r.nextInt(250), status = WorkoutStatus.SKIPPED),
                item(minutes = 10 + r.nextInt(250), intensity = Intensity.REST),
                item(kind = PlannedKind.MOBILITY, minutes = 10 + r.nextInt(250)),
            )
            assertThat(TrainingDay.classify(items + noise, emptyList()).dayClass).`as`("noise on $items").isEqualTo(before)
        }
    }
}
