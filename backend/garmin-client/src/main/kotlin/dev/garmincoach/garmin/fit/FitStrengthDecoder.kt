package dev.garmincoach.garmin.fit

import com.garmin.fit.BandedExercisesExerciseName
import com.garmin.fit.BattleRopeExerciseName
import com.garmin.fit.BenchPressExerciseName
import com.garmin.fit.BikeExerciseName
import com.garmin.fit.BikeOutdoorExerciseName
import com.garmin.fit.CalfRaiseExerciseName
import com.garmin.fit.CardioExerciseName
import com.garmin.fit.CarryExerciseName
import com.garmin.fit.ChopExerciseName
import com.garmin.fit.CoreExerciseName
import com.garmin.fit.CrunchExerciseName
import com.garmin.fit.CurlExerciseName
import com.garmin.fit.DeadliftExerciseName
import com.garmin.fit.Decode
import com.garmin.fit.EllipticalExerciseName
import com.garmin.fit.ExerciseCategory
import com.garmin.fit.FitRuntimeException
import com.garmin.fit.FloorClimbExerciseName
import com.garmin.fit.FlyeExerciseName
import com.garmin.fit.HipRaiseExerciseName
import com.garmin.fit.HipStabilityExerciseName
import com.garmin.fit.HipSwingExerciseName
import com.garmin.fit.HyperextensionExerciseName
import com.garmin.fit.IndoorBikeExerciseName
import com.garmin.fit.IndoorRowExerciseName
import com.garmin.fit.LadderExerciseName
import com.garmin.fit.LateralRaiseExerciseName
import com.garmin.fit.LegCurlExerciseName
import com.garmin.fit.LegRaiseExerciseName
import com.garmin.fit.LungeExerciseName
import com.garmin.fit.MesgBroadcaster
import com.garmin.fit.MoveExerciseName
import com.garmin.fit.OlympicLiftExerciseName
import com.garmin.fit.PlankExerciseName
import com.garmin.fit.PlyoExerciseName
import com.garmin.fit.PoseExerciseName
import com.garmin.fit.PullUpExerciseName
import com.garmin.fit.PushUpExerciseName
import com.garmin.fit.RowExerciseName
import com.garmin.fit.RunExerciseName
import com.garmin.fit.RunIndoorExerciseName
import com.garmin.fit.SandbagExerciseName
import com.garmin.fit.SetMesgListener
import com.garmin.fit.SetType
import com.garmin.fit.ShoulderPressExerciseName
import com.garmin.fit.ShoulderStabilityExerciseName
import com.garmin.fit.ShrugExerciseName
import com.garmin.fit.SitUpExerciseName
import com.garmin.fit.SledExerciseName
import com.garmin.fit.SledgeHammerExerciseName
import com.garmin.fit.SquatExerciseName
import com.garmin.fit.StairStepperExerciseName
import com.garmin.fit.SuspensionExerciseName
import com.garmin.fit.TireExerciseName
import com.garmin.fit.TotalBodyExerciseName
import com.garmin.fit.TricepsExtensionExerciseName
import com.garmin.fit.WarmUpExerciseName
import com.garmin.fit.WktStepDuration
import com.garmin.fit.WorkoutMesgListener
import com.garmin.fit.WorkoutStepMesgListener
import dev.garmincoach.garmin.GarminApiException
import java.io.ByteArrayInputStream
import java.time.Instant

/** One `workout_step` of the Garmin workout that was run. [category] and [exerciseName] are SDK enum names. */
data class FitWorkoutStep(
    val index: Int,
    val durationType: String?,
    val targetReps: Int?,
    val category: String?,
    val exerciseName: String?,
    val weightKg: Double?,
    /** Repeat count of the enclosing `REPEAT_UNTIL_STEPS_CMPLT` step(s); 1 when not inside a repeat. */
    val rounds: Int,
)

/** One ACTIVE `set` message. [seq] counts the ACTIVE sets of the file from 0. */
data class FitSet(
    val seq: Int,
    val startTime: Instant?,
    val category: String?,
    val exerciseName: String?,
    val reps: Int?,
    val weightKg: Double?,
    val durationSeconds: Double?,
    val stepIndex: Int?,
)

data class FitStrength(val workoutName: String?, val steps: List<FitWorkoutStep>, val sets: List<FitSet>)

/** ADR 0015 section 1: the per-set data and the Garmin workout of a stored FIT file. */
object FitStrengthDecoder {
    private const val UNKNOWN_CATEGORY = 65534
    private const val INVALID_UINT16 = 65535

    /** A file without `set` messages decodes to empty lists; a corrupt file throws [GarminApiException.InvalidResponse]. */
    fun decode(fit: ByteArray): FitStrength {
        var workoutName: String? = null
        val rawSteps = ArrayList<RawStep>()
        val sets = ArrayList<FitSet>()
        try {
            // Decode keeps state between calls, so each check and the read get their own instance.
            if (!Decode().isFileFit(ByteArrayInputStream(fit)) || !Decode().checkFileIntegrity(ByteArrayInputStream(fit))) {
                throw GarminApiException.InvalidResponse("FIT file failed the integrity check")
            }
            val decode = Decode()
            val broadcaster = MesgBroadcaster(decode)
            broadcaster.addListener(WorkoutMesgListener { if (workoutName == null) workoutName = it.wktName?.takeIf(String::isNotBlank) })
            broadcaster.addListener(
                WorkoutStepMesgListener { step ->
                    val type = step.durationType
                    val index = step.messageIndex ?: rawSteps.size
                    // A repeated message index would make two steps one: the first wins.
                    if (rawSteps.any { it.index == index }) return@WorkoutStepMesgListener
                    rawSteps += RawStep(
                        index = index,
                        durationType = type?.name,
                        targetReps = if (type == WktStepDuration.REPS) step.durationReps?.toInt() else null,
                        category = categoryName(step.exerciseCategory),
                        exerciseName = exerciseName(step.exerciseCategory, step.exerciseName),
                        weightKg = step.exerciseWeight?.let(::kg),
                        repeatFrom = if (type == WktStepDuration.REPEAT_UNTIL_STEPS_CMPLT) step.durationStep?.toInt() else null,
                        repeatCount = if (type == WktStepDuration.REPEAT_UNTIL_STEPS_CMPLT) step.repeatSteps?.toInt() else null,
                    )
                },
            )
            broadcaster.addListener(
                SetMesgListener { set ->
                    if (set.setType != SetType.ACTIVE) return@SetMesgListener
                    val category = set.getCategory(0)
                    sets += FitSet(
                        seq = sets.size,
                        startTime = (set.startTime ?: set.timestamp)?.date?.toInstant(),
                        category = categoryName(category),
                        exerciseName = exerciseName(category, set.getCategorySubtype(0)),
                        reps = set.repetitions,
                        weightKg = set.weight?.let(::kg),
                        durationSeconds = set.duration?.toDouble(),
                        stepIndex = set.wktStepIndex,
                    )
                },
            )
            decode.read(ByteArrayInputStream(fit), broadcaster, broadcaster)
        } catch (e: FitRuntimeException) {
            throw GarminApiException.InvalidResponse("FIT file cannot be decoded", e)
        }
        return FitStrength(workoutName, withRounds(rawSteps), sets)
    }

    private class RawStep(
        val index: Int,
        val durationType: String?,
        val targetReps: Int?,
        val category: String?,
        val exerciseName: String?,
        val weightKg: Double?,
        val repeatFrom: Int?,
        val repeatCount: Int?,
    )

    /** A step is inside a repeat when its index is in [repeatFrom, repeat step index); nested repeats multiply. */
    private fun withRounds(steps: List<RawStep>): List<FitWorkoutStep> {
        val repeats = steps.filter { it.repeatFrom != null }
        return steps.map { step ->
            val rounds = repeats
                .filter { r -> r.index > step.index && step.index >= checkNotNull(r.repeatFrom) }
                .fold(1) { acc, r -> acc * (r.repeatCount ?: 1).coerceAtLeast(1) }
            FitWorkoutStep(step.index, step.durationType, step.targetReps, step.category, step.exerciseName, step.weightKg, rounds)
        }
    }

    /** FIT weights are kg (SDK-scaled) as floats; two decimals remove the float noise (0.1f). */
    private fun kg(value: Float): Double = Math.round(value.toDouble() * 100.0) / 100.0

    private fun known(value: Int?): Int? = value?.takeIf { it != UNKNOWN_CATEGORY && it != INVALID_UINT16 && it >= 0 }

    private fun categoryName(value: Int?): String? =
        known(value)?.let { ExerciseCategory.getStringFromValue(it) }?.takeIf { it.isNotBlank() && it != "UNKNOWN" && it != "INVALID" }

    /** The name is looked up in the SDK name class of its category; an unknown category or value is null. */
    private fun exerciseName(category: Int?, value: Int?): String? {
        val cat = known(category) ?: return null
        val name = known(value) ?: return null
        val text = when (cat) {
            ExerciseCategory.BENCH_PRESS -> BenchPressExerciseName.getStringFromValue(name)
            ExerciseCategory.CALF_RAISE -> CalfRaiseExerciseName.getStringFromValue(name)
            ExerciseCategory.CARDIO -> CardioExerciseName.getStringFromValue(name)
            ExerciseCategory.CARRY -> CarryExerciseName.getStringFromValue(name)
            ExerciseCategory.CHOP -> ChopExerciseName.getStringFromValue(name)
            ExerciseCategory.CORE -> CoreExerciseName.getStringFromValue(name)
            ExerciseCategory.CRUNCH -> CrunchExerciseName.getStringFromValue(name)
            ExerciseCategory.CURL -> CurlExerciseName.getStringFromValue(name)
            ExerciseCategory.DEADLIFT -> DeadliftExerciseName.getStringFromValue(name)
            ExerciseCategory.FLYE -> FlyeExerciseName.getStringFromValue(name)
            ExerciseCategory.HIP_RAISE -> HipRaiseExerciseName.getStringFromValue(name)
            ExerciseCategory.HIP_STABILITY -> HipStabilityExerciseName.getStringFromValue(name)
            ExerciseCategory.HIP_SWING -> HipSwingExerciseName.getStringFromValue(name)
            ExerciseCategory.HYPEREXTENSION -> HyperextensionExerciseName.getStringFromValue(name)
            ExerciseCategory.LATERAL_RAISE -> LateralRaiseExerciseName.getStringFromValue(name)
            ExerciseCategory.LEG_CURL -> LegCurlExerciseName.getStringFromValue(name)
            ExerciseCategory.LEG_RAISE -> LegRaiseExerciseName.getStringFromValue(name)
            ExerciseCategory.LUNGE -> LungeExerciseName.getStringFromValue(name)
            ExerciseCategory.OLYMPIC_LIFT -> OlympicLiftExerciseName.getStringFromValue(name)
            ExerciseCategory.PLANK -> PlankExerciseName.getStringFromValue(name)
            ExerciseCategory.PLYO -> PlyoExerciseName.getStringFromValue(name)
            ExerciseCategory.PULL_UP -> PullUpExerciseName.getStringFromValue(name)
            ExerciseCategory.PUSH_UP -> PushUpExerciseName.getStringFromValue(name)
            ExerciseCategory.ROW -> RowExerciseName.getStringFromValue(name)
            ExerciseCategory.SHOULDER_PRESS -> ShoulderPressExerciseName.getStringFromValue(name)
            ExerciseCategory.SHOULDER_STABILITY -> ShoulderStabilityExerciseName.getStringFromValue(name)
            ExerciseCategory.SHRUG -> ShrugExerciseName.getStringFromValue(name)
            ExerciseCategory.SIT_UP -> SitUpExerciseName.getStringFromValue(name)
            ExerciseCategory.SQUAT -> SquatExerciseName.getStringFromValue(name)
            ExerciseCategory.TOTAL_BODY -> TotalBodyExerciseName.getStringFromValue(name)
            ExerciseCategory.TRICEPS_EXTENSION -> TricepsExtensionExerciseName.getStringFromValue(name)
            ExerciseCategory.WARM_UP -> WarmUpExerciseName.getStringFromValue(name)
            ExerciseCategory.RUN -> RunExerciseName.getStringFromValue(name)
            ExerciseCategory.BIKE -> BikeExerciseName.getStringFromValue(name)
            ExerciseCategory.MOVE -> MoveExerciseName.getStringFromValue(name)
            ExerciseCategory.POSE -> PoseExerciseName.getStringFromValue(name)
            ExerciseCategory.BANDED_EXERCISES -> BandedExercisesExerciseName.getStringFromValue(name)
            ExerciseCategory.BATTLE_ROPE -> BattleRopeExerciseName.getStringFromValue(name)
            ExerciseCategory.ELLIPTICAL -> EllipticalExerciseName.getStringFromValue(name)
            ExerciseCategory.FLOOR_CLIMB -> FloorClimbExerciseName.getStringFromValue(name)
            ExerciseCategory.INDOOR_BIKE -> IndoorBikeExerciseName.getStringFromValue(name)
            ExerciseCategory.INDOOR_ROW -> IndoorRowExerciseName.getStringFromValue(name)
            ExerciseCategory.LADDER -> LadderExerciseName.getStringFromValue(name)
            ExerciseCategory.SANDBAG -> SandbagExerciseName.getStringFromValue(name)
            ExerciseCategory.SLED -> SledExerciseName.getStringFromValue(name)
            ExerciseCategory.SLEDGE_HAMMER -> SledgeHammerExerciseName.getStringFromValue(name)
            ExerciseCategory.STAIR_STEPPER -> StairStepperExerciseName.getStringFromValue(name)
            ExerciseCategory.SUSPENSION -> SuspensionExerciseName.getStringFromValue(name)
            ExerciseCategory.TIRE -> TireExerciseName.getStringFromValue(name)
            ExerciseCategory.RUN_INDOOR -> RunIndoorExerciseName.getStringFromValue(name)
            ExerciseCategory.BIKE_OUTDOOR -> BikeOutdoorExerciseName.getStringFromValue(name)
            else -> null
        }
        return text?.takeIf { it.isNotBlank() && it != "UNKNOWN" && it != "INVALID" }
    }
}
