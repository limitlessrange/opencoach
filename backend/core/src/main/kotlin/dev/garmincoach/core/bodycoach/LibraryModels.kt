package dev.garmincoach.core.bodycoach

/**
 * ADR 0016 section 1: the role of a curated exercise. PLYOMETRIC (ADR 0026 section 2) is only used by the workout builder:
 * the pain-aware suggestions never pick it.
 */
enum class ExerciseRole { STRETCH, MOBILITY, STRENGTH, PLYOMETRIC }

/** One curated exercise (`docs/adr/0016-exercise-set.json`). Names and steps are DATA, not copy. */
data class LibraryExercise(
    val id: String,
    val name: String,
    val role: ExerciseRole,
    val gentle: Boolean,
    val rank: Int,
    val level: String,
    val equipment: String?,
    val force: String?,
    val mechanic: String?,
    val primaryMuscles: List<String>,
    val secondaryMuscles: List<String>,
    val instructionsEn: List<String>,
    val instructionsNl: List<String>,
    val photos: Int,
    /** `CATEGORY.NAME` of the matching Garmin FIT exercise, only when the match is exact in meaning. */
    val garmin: String?,
    /** ADR 0009 base ids (no side suffix) this exercise is never suggested for. */
    val avoidParts: List<String>,
)

data class LibrarySource(val library: String, val commit: String)

/** The curated set, in file order. Immutable data loaded once at startup. */
class ExerciseLibrary(val source: LibrarySource, val exercises: List<LibraryExercise>) {
    private val byId = exercises.associateBy { it.id }

    fun find(id: String): LibraryExercise? = byId[id]
}

/** `docs/adr/0016-mappings.json`: curated tables. Part keys are ADR 0009 base ids. */
data class Mappings(
    val partMuscles: Map<String, List<String>>,
    val jointParts: Set<String>,
    val garminCategoryMuscles: Map<String, List<String>>,
    val garminNameMuscles: Map<String, List<String>>,
)
