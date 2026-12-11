package dev.garmincoach.garmin.fit

import com.garmin.fit.BenchPressExerciseName
import com.garmin.fit.DateTime
import com.garmin.fit.ExerciseCategory
import com.garmin.fit.FileEncoder
import com.garmin.fit.FileIdMesg
import com.garmin.fit.Fit
import com.garmin.fit.Manufacturer
import com.garmin.fit.SetMesg
import com.garmin.fit.SetType
import com.garmin.fit.SquatExerciseName
import com.garmin.fit.WktStepDuration
import com.garmin.fit.WorkoutMesg
import com.garmin.fit.WorkoutStepMesg
import dev.garmincoach.garmin.GarminApiException
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant

class FitStrengthDecoderTest {
    @TempDir
    lateinit var dir: Path

    private val t0 = Instant.parse("2026-11-14T07:00:00Z")

    private fun encode(vararg messages: com.garmin.fit.Mesg): ByteArray {
        val file = Files.createTempFile(dir, "strength", ".fit")
        val encoder = FileEncoder(file.toFile(), Fit.ProtocolVersion.V2_0)
        encoder.write(
            FileIdMesg().apply {
                type = com.garmin.fit.File.ACTIVITY
                manufacturer = Manufacturer.GARMIN
                product = 1
                timeCreated = DateTime(java.util.Date.from(t0))
            },
        )
        messages.forEach(encoder::write)
        encoder.close()
        return Files.readAllBytes(file)
    }

    private fun set(
        type: Short = SetType.ACTIVE,
        category: Int? = ExerciseCategory.BENCH_PRESS,
        subtype: Int? = BenchPressExerciseName.DUMBBELL_BENCH_PRESS,
        reps: Int? = 12,
        weight: Float? = 18f,
        step: Int? = null,
        at: Long = 0,
    ) = SetMesg().apply {
        timestamp = DateTime(java.util.Date.from(t0.plusSeconds(at)))
        startTime = DateTime(java.util.Date.from(t0.plusSeconds(at)))
        setType = type
        duration = 30f
        category?.let { setCategory(0, it) }
        subtype?.let { setCategorySubtype(0, it) }
        reps?.let { repetitions = it }
        weight?.let { this.weight = it }
        step?.let { wktStepIndex = it }
    }

    private fun repsStep(index: Int, category: Int, name: Int, reps: Long, kg: Float) = WorkoutStepMesg().apply {
        messageIndex = index
        durationType = WktStepDuration.REPS
        durationReps = reps
        exerciseCategory = category
        exerciseName = name
        exerciseWeight = kg
    }

    private fun repeatStep(index: Int, from: Int, times: Long) = WorkoutStepMesg().apply {
        messageIndex = index
        durationType = WktStepDuration.REPEAT_UNTIL_STEPS_CMPLT
        durationStep = from.toLong()
        repeatSteps = times
    }

    @Test
    fun `only ACTIVE sets are returned, in file order, with category, name, reps, kg, duration and start time`() {
        val fit = encode(
            set(reps = 12, weight = 18f, at = 0),
            set(type = SetType.REST, reps = null, weight = null, category = null, subtype = null, at = 30),
            set(reps = 11, weight = 20.5f, category = ExerciseCategory.SQUAT, subtype = SquatExerciseName.GOBLET_SQUAT, at = 60),
        )

        val result = FitStrengthDecoder.decode(fit)

        assertThat(result.sets).containsExactly(
            FitSet(0, t0, "BENCH_PRESS", "DUMBBELL_BENCH_PRESS", 12, 18.0, 30.0, null),
            FitSet(1, t0.plusSeconds(60), "SQUAT", "GOBLET_SQUAT", 11, 20.5, 30.0, null),
        )
        assertThat(result.steps).isEmpty()
        assertThat(result.workoutName).isNull()
    }

    @Test
    fun `sets link to workout steps and the workout name and the planned weight and target reps are decoded`() {
        val fit = encode(
            WorkoutMesg().apply { wktName = "Kracht Blok 1 - Dag B" },
            repsStep(0, ExerciseCategory.BENCH_PRESS, BenchPressExerciseName.DUMBBELL_BENCH_PRESS, 12, 18f),
            set(step = 0),
        )

        val result = FitStrengthDecoder.decode(fit)

        assertThat(result.workoutName).isEqualTo("Kracht Blok 1 - Dag B")
        assertThat(result.steps).containsExactly(
            FitWorkoutStep(0, "REPS", 12, "BENCH_PRESS", "DUMBBELL_BENCH_PRESS", 18.0, 1),
        )
        assertThat(result.sets.single().stepIndex).isEqualTo(0)
    }

    @Test
    fun `the rounds of a repeat step apply to the steps it loops over and not to the others`() {
        val fit = encode(
            repsStep(0, ExerciseCategory.SQUAT, SquatExerciseName.GOBLET_SQUAT, 10, 16f),
            repsStep(1, ExerciseCategory.BENCH_PRESS, BenchPressExerciseName.DUMBBELL_BENCH_PRESS, 12, 18f),
            repsStep(2, ExerciseCategory.BENCH_PRESS, BenchPressExerciseName.DUMBBELL_BENCH_PRESS, 8, 18f),
            repeatStep(3, from = 1, times = 3),
            set(),
        )

        val steps = FitStrengthDecoder.decode(fit).steps

        assertThat(steps.map { it.index to it.rounds }).containsExactly(0 to 1, 1 to 3, 2 to 3, 3 to 1)
        assertThat(steps[3].durationType).isEqualTo("REPEAT_UNTIL_STEPS_CMPLT")
        assertThat(steps[3].targetReps).isNull()
    }

    @Test
    fun `category 65534 is unknown and gives a null category and name, as does a missing subtype`() {
        val fit = encode(
            set(category = 65534, subtype = 65535, reps = 8, weight = null),
            set(category = ExerciseCategory.PLANK, subtype = null, reps = null, weight = null),
            set(category = 200, subtype = 3, reps = 5, weight = null),
            set(category = ExerciseCategory.BENCH_PRESS, subtype = 500, reps = 5, weight = null),
        )

        val sets = FitStrengthDecoder.decode(fit).sets

        assertThat(sets[0].category).isNull()
        assertThat(sets[0].exerciseName).isNull()
        assertThat(sets[0].reps).isEqualTo(8)
        assertThat(sets[0].weightKg).isNull()
        assertThat(sets[1].category).isEqualTo("PLANK")
        assertThat(sets[1].exerciseName).isNull()
        assertThat(sets[1].reps).isNull()
        assertThat(sets[2].category).describedAs("a value the SDK has no name for").isNull()
        assertThat(sets[3].category).isEqualTo("BENCH_PRESS")
        assertThat(sets[3].exerciseName).describedAs("a name the category class does not know").isNull()
    }

    @Test
    fun `a repeated workout step index keeps the first step only`() {
        val fit = encode(
            repsStep(0, ExerciseCategory.BENCH_PRESS, BenchPressExerciseName.DUMBBELL_BENCH_PRESS, 12, 18f),
            repsStep(0, ExerciseCategory.SQUAT, SquatExerciseName.GOBLET_SQUAT, 10, 16f),
            set(step = 0),
        )

        val steps = FitStrengthDecoder.decode(fit).steps

        assertThat(steps.map { it.index }).containsExactly(0)
        assertThat(steps.single().category).isEqualTo("BENCH_PRESS")
    }

    @Test
    fun `a file without sets decodes to empty lists`() {
        val result = FitStrengthDecoder.decode(encode())

        assertThat(result).isEqualTo(FitStrength(null, emptyList(), emptyList()))
    }

    @Test
    fun `a corrupt file throws an invalid response`() {
        assertThatThrownBy { FitStrengthDecoder.decode("not a fit file".toByteArray()) }
            .isInstanceOf(GarminApiException.InvalidResponse::class.java)
        val truncated = encode(set()).let { it.copyOf(it.size - 4) }
        assertThatThrownBy { FitStrengthDecoder.decode(truncated) }.isInstanceOf(GarminApiException.InvalidResponse::class.java)
    }
}
