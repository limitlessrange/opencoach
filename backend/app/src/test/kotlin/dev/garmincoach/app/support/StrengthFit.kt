package dev.garmincoach.app.support

import com.garmin.fit.BenchPressExerciseName
import com.garmin.fit.DateTime
import com.garmin.fit.ExerciseCategory
import com.garmin.fit.FileEncoder
import com.garmin.fit.FileIdMesg
import com.garmin.fit.Fit
import com.garmin.fit.Manufacturer
import com.garmin.fit.RecordMesg
import com.garmin.fit.SetMesg
import com.garmin.fit.SetType
import com.garmin.fit.WktStepDuration
import com.garmin.fit.WorkoutMesg
import com.garmin.fit.WorkoutStepMesg
import java.nio.file.Files
import java.time.Instant

/**
 * A FIT file written with the official SDK encoder: the Garmin workout "Kracht Blok 1 - Dag B" (dumbbell bench press,
 * 12 reps, [plannedKg], repeated 3 times) and three ACTIVE sets of [reps] at [liftedKg] linked to that step, each followed
 * by a REST set.
 */
fun strengthFitFile(
    start: Instant = FIT_START,
    plannedKg: Float = 18f,
    liftedKg: Float = 18f,
    reps: List<Int> = listOf(12, 12, 12),
): ByteArray {
    val file = Files.createTempFile("strength", ".fit")
    try {
        val encoder = FileEncoder(file.toFile(), Fit.ProtocolVersion.V2_0)
        encoder.write(
            FileIdMesg().apply {
                type = com.garmin.fit.File.ACTIVITY
                manufacturer = Manufacturer.GARMIN
                product = 1
                timeCreated = DateTime(java.util.Date.from(start))
            },
        )
        encoder.write(WorkoutMesg().apply { wktName = "Kracht Blok 1 - Dag B"; numValidSteps = 2 })
        encoder.write(
            WorkoutStepMesg().apply {
                messageIndex = 0
                durationType = WktStepDuration.REPS
                durationReps = 12
                exerciseCategory = ExerciseCategory.BENCH_PRESS
                exerciseName = BenchPressExerciseName.DUMBBELL_BENCH_PRESS
                exerciseWeight = plannedKg
            },
        )
        encoder.write(
            WorkoutStepMesg().apply {
                messageIndex = 1
                durationType = WktStepDuration.REPEAT_UNTIL_STEPS_CMPLT
                durationStep = 0
                repeatSteps = 3
            },
        )
        encoder.write(RecordMesg().apply { timestamp = DateTime(java.util.Date.from(start)); heartRate = 100 })
        reps.forEachIndexed { i, r ->
            val at = DateTime(java.util.Date.from(start.plusSeconds(100L * i)))
            encoder.write(
                SetMesg().apply {
                    timestamp = at
                    startTime = at
                    setType = SetType.ACTIVE
                    duration = 40f
                    repetitions = r
                    weight = liftedKg
                    setCategory(0, ExerciseCategory.BENCH_PRESS)
                    setCategorySubtype(0, BenchPressExerciseName.DUMBBELL_BENCH_PRESS)
                    wktStepIndex = 0
                },
            )
            encoder.write(
                SetMesg().apply {
                    timestamp = at
                    startTime = at
                    setType = SetType.REST
                    duration = 60f
                },
            )
        }
        encoder.close()
        return Files.readAllBytes(file)
    } finally {
        Files.deleteIfExists(file)
    }
}
