package dev.garmincoach.stub

import com.garmin.fit.BenchPressExerciseName
import com.garmin.fit.DateTime
import com.garmin.fit.DeadliftExerciseName
import com.garmin.fit.ExerciseCategory
import com.garmin.fit.Mesg
import com.garmin.fit.RowExerciseName
import com.garmin.fit.SetMesg
import com.garmin.fit.SetType
import com.garmin.fit.ShoulderPressExerciseName
import com.garmin.fit.SquatExerciseName
import com.garmin.fit.WktStepDuration
import com.garmin.fit.WorkoutMesg
import com.garmin.fit.WorkoutStepMesg
import java.util.Date

/** One exercise of a strength session: what the Garmin workout plans and what was lifted. */
internal class LiftPlan(
    val category: Int,
    val name: Int,
    val targetReps: Int,
    /** The weight in the Garmin workout; null when the session ran without a workout. */
    val plannedKg: Double?,
    val liftedKg: Double,
    val reps: List<Int>,
)

/** A strength session of the stub: the Garmin workout name (null = free session) and its exercises. */
internal class StrengthSessionPlan(val workoutName: String?, val lifts: List<LiftPlan>)

/**
 * ADR 0015 section 7. The strength sessions of the window, newest first: the two newest run "Kracht Blok 1 - Dag B" and
 * hit 3 x 12 at 18 kg on the dumbbell bench press (UPDATE_WORKOUT 18 to 20); the third is a free session with a goblet
 * squat 3 x 12 at 16 kg (ADD_WEIGHT 16 to 18); the older ones are the same workout with lower numbers, so the progress
 * page has a history. The row and the shoulder press never reach their target (no advice). ADR 0016 section 8: the
 * newest session also has the Romanian deadlift 3 x 12 at 30 kg (planned 30 kg), so that a sore lower back has an advice
 * to HOLD (without a body log it is UPDATE_WORKOUT 30 to 32).
 */
internal object StrengthScenario {
    const val WORKOUT = "Kracht Blok 1 - Dag B"
    private const val SETS = 3
    private const val TARGET_REPS = 12

    fun planFor(rank: Int): StrengthSessionPlan = when {
        rank == 0 -> workout(18.0, listOf(12, 12, 12), deadlift = true)
        rank == 1 -> workout(18.0, listOf(12, 12, 12))
        rank == 2 -> StrengthSessionPlan(
            null,
            listOf(LiftPlan(ExerciseCategory.SQUAT, SquatExerciseName.GOBLET_SQUAT, TARGET_REPS, null, 16.0, List(SETS) { 12 })),
        )
        rank <= 5 -> workout(18.0, listOf(listOf(12, 12, 11), listOf(11, 10, 10), listOf(10, 10, 9))[rank - 3])
        else -> workout(16.0, listOf(10 + rank % 3, 10, 9))
    }

    private fun workout(benchKg: Double, benchReps: List<Int>, deadlift: Boolean = false) = StrengthSessionPlan(
        WORKOUT,
        listOfNotNull(
            LiftPlan(ExerciseCategory.BENCH_PRESS, BenchPressExerciseName.DUMBBELL_BENCH_PRESS, TARGET_REPS, benchKg, benchKg, benchReps),
            LiftPlan(ExerciseCategory.ROW, RowExerciseName.DUMBBELL_ROW, TARGET_REPS, 22.0, 22.0, listOf(12, 11, 10)),
            LiftPlan(ExerciseCategory.SHOULDER_PRESS, ShoulderPressExerciseName.DUMBBELL_SHOULDER_PRESS, 10, 12.0, 12.0, listOf(10, 9, 8)),
            LiftPlan(ExerciseCategory.DEADLIFT, DeadliftExerciseName.ROMANIAN_DEADLIFT, TARGET_REPS, 30.0, 30.0, List(SETS) { 12 })
                .takeIf { deadlift },
        ),
    )

    /**
     * The FIT messages: `workout` and one `workout_step` per exercise followed by its repeat step (when there is a
     * workout), and one ACTIVE `set` per rep block linked to its step, each followed by a REST set.
     */
    fun messages(activity: ActivityPlan, plan: StrengthSessionPlan): List<Mesg> {
        val out = ArrayList<Mesg>()
        if (plan.workoutName != null) {
            out += WorkoutMesg().apply { wktName = plan.workoutName; numValidSteps = plan.lifts.size * 2 }
            plan.lifts.forEachIndexed { i, lift ->
                out += WorkoutStepMesg().apply {
                    messageIndex = i * 2
                    durationType = WktStepDuration.REPS
                    durationReps = lift.targetReps.toLong()
                    exerciseCategory = lift.category
                    exerciseName = lift.name
                    lift.plannedKg?.let { exerciseWeight = it.toFloat() }
                }
                out += WorkoutStepMesg().apply {
                    messageIndex = i * 2 + 1
                    durationType = WktStepDuration.REPEAT_UNTIL_STEPS_CMPLT
                    durationStep = (i * 2).toLong()
                    repeatSteps = lift.reps.size.toLong()
                }
            }
        }
        var seconds = SET_START_SECONDS
        plan.lifts.forEachIndexed { i, lift ->
            lift.reps.forEach { reps ->
                out += set(activity, seconds, SetType.ACTIVE, SET_SECONDS) {
                    setCategory(0, lift.category)
                    setCategorySubtype(0, lift.name)
                    repetitions = reps
                    weight = lift.liftedKg.toFloat()
                    if (plan.workoutName != null) wktStepIndex = i * 2
                }
                seconds += SET_SECONDS
                out += set(activity, seconds, SetType.REST, REST_SECONDS) {}
                seconds += REST_SECONDS
            }
        }
        return out
    }

    private fun set(activity: ActivityPlan, offsetSeconds: Int, type: Short, length: Int, fill: SetMesg.() -> Unit) = SetMesg().apply {
        val at = DateTime(Date.from(activity.start.plusSeconds(offsetSeconds.toLong())))
        timestamp = at
        startTime = at
        setType = type
        duration = length.toFloat()
        fill()
    }

    private const val SET_START_SECONDS = 120
    private const val SET_SECONDS = 40
    private const val REST_SECONDS = 60
}
