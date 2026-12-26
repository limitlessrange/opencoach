package dev.opencoach.core.bodycoach

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.bodycoach.port.ExerciseDone
import dev.opencoach.core.bodycoach.port.ExerciseDoneRepository
import dev.opencoach.core.bodycoach.port.ExerciseLibrarySource
import dev.opencoach.core.model.UserId
import dev.opencoach.core.shared.TransactionRunner
import java.time.LocalDate

/** In-memory [ExerciseDoneRepository] with the adapter semantics of the port's KDoc. */
class FakeExerciseDone : ExerciseDoneRepository {
    private val byUser = mutableMapOf<UserId, LinkedHashMap<Triple<LocalDate, String, String>, ExerciseDone>>()

    fun rowsOf(userId: UserId) = byUser.getOrPut(userId) { linkedMapOf() }

    /** The marks of [TEST_USER]. */
    val rows: LinkedHashMap<Triple<LocalDate, String, String>, ExerciseDone> get() = rowsOf(TEST_USER)

    override fun on(userId: UserId, date: LocalDate) = rowsOf(userId).values.filter { it.date == date }.sortedBy { it.createdAt }

    override fun find(userId: UserId, date: LocalDate, exerciseId: String, part: String) = rowsOf(userId)[Triple(date, exerciseId, part)]

    override fun upsert(userId: UserId, done: ExerciseDone) {
        val key = Triple(done.date, done.exerciseId, done.part)
        val first = rowsOf(userId)[key]
        rowsOf(userId)[key] = if (first == null) done else first.copy(createdJournal = done.createdJournal, createdAt = done.createdAt)
    }

    override fun delete(userId: UserId, date: LocalDate, exerciseId: String, part: String) =
        rowsOf(userId).remove(Triple(date, exerciseId, part)) != null
}

/** Runs the block directly: the fakes have no transaction to share. */
object DirectTransactions : TransactionRunner {
    override fun <T> run(block: () -> T): T = block()
}

class FakeLibrarySource(
    private val library: ExerciseLibrary,
    private val mappings: Mappings,
    /** Photo bytes by (exercise id, number); anything else is a missing file. */
    val photos: MutableMap<Pair<String, Int>, ByteArray> = mutableMapOf(),
) : ExerciseLibrarySource {
    override fun library() = library

    override fun mappings() = mappings

    override fun photo(exerciseId: String, n: Int): ByteArray? = photos[exerciseId to n]
}

/** A small hand-written library (not the curated one) so that rule tests control every candidate. */
fun libraryOf(vararg exercises: LibraryExercise) = ExerciseLibrary(LibrarySource("test-library", "abc123"), exercises.toList())

@Suppress("LongParameterList")
fun exercise(
    id: String,
    role: ExerciseRole,
    primary: String,
    gentle: Boolean = false,
    rank: Int = 1,
    level: String = "beginner",
    secondary: List<String> = emptyList(),
    garmin: String? = null,
    avoid: List<String> = emptyList(),
    name: String = id.replace('_', ' '),
) = LibraryExercise(
    id = id, name = name, role = role, gentle = gentle, rank = rank, level = level, equipment = null, force = null, mechanic = null,
    primaryMuscles = listOf(primary), secondaryMuscles = secondary, instructionsEn = listOf("en $id"), instructionsNl = listOf("nl $id"),
    photos = 2, garmin = garmin, avoidParts = avoid,
)

/** The real curated tables, cut down to the parts and keys the core tests use. */
val TEST_MAPPINGS = Mappings(
    partMuscles = mapOf(
        "lower-back" to listOf("lower back", "glutes"),
        "hamstring-inner" to listOf("hamstrings"),
        "knee" to listOf("quadriceps", "hamstrings"),
        "gastrocnemius" to listOf("calves"),
        "middle-trapezius" to listOf("middle back", "traps"),
        "biceps" to listOf("biceps"),
        "achilles" to listOf("calves"),
        "pec" to listOf("chest"),
    ),
    jointParts = setOf("achilles", "knee", "lower-back"),
    garminCategoryMuscles = mapOf(
        "DEADLIFT" to listOf("hamstrings", "glutes", "lower back"),
        "BENCH_PRESS" to listOf("chest", "triceps", "shoulders"),
        "SQUAT" to listOf("quadriceps", "glutes", "lower back"),
        "CURL" to listOf("biceps", "forearms"),
        "WARM_UP" to emptyList(),
    ),
    garminNameMuscles = mapOf(
        "SQUAT.GOBLET_SQUAT" to listOf("quadriceps", "glutes"),
        "BENCH_PRESS.CLOSE_GRIP" to listOf("triceps"),
        "ROW.SEATED_CABLE_ROW" to listOf("middle back", "lats"),
    ),
)
