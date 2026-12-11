package dev.garmincoach.core.bodycoach

import dev.garmincoach.core.body.BodyEpisodes
import dev.garmincoach.core.body.BodyFlag
import dev.garmincoach.core.body.BodyKind
import dev.garmincoach.core.body.BodyLogRow
import dev.garmincoach.core.body.BodyPart
import dev.garmincoach.core.body.BodySeverity
import dev.garmincoach.core.status.Spot
import dev.garmincoach.core.strength.HoldRule
import java.time.LocalDate
import java.time.temporal.ChronoUnit

enum class SuggestionMode { STRETCH, GENTLE, REST }

data class SuggestedExercise(val exercise: LibraryExercise, val doneToday: Boolean)

/** One open spot with what helps (ADR 0016 section 5). [exercises] is empty for REST. */
data class SpotSuggestion(
    val part: BodyPart,
    val kind: BodyKind,
    val severity: BodySeverity,
    val since: LocalDate,
    val mode: SuggestionMode,
    val physio: Boolean,
    val recurring: Boolean,
    val exercises: List<SuggestedExercise>,
)

/** ADR 0016 section 2, pure: no clock, no I/O. The caller passes today's date and the done marks. */
class BodyCoach(val library: ExerciseLibrary, private val mappings: Mappings) : HoldRule {

    /** The ADR 0009 base id: the part id without its side suffix. */
    fun baseOf(part: BodyPart): String = part.id.removeSuffix("-left").removeSuffix("-right")

    private fun musclesOf(part: BodyPart): List<String> = mappings.partMuscles[baseOf(part)].orEmpty()

    /** PAIN of any severity, or SORE MODERATE / BAD: no extra weight and no loaded exercise for this spot. */
    fun holdsWeight(spot: Spot): Boolean =
        spot.kind == BodyKind.PAIN || (spot.kind == BodyKind.SORE && spot.severity != BodySeverity.MILD)

    /**
     * The worst weight-holding spot that [key] loads (P9): PAIN before SORE, then the worse severity, then the order of
     * [spots] (ADR 0014 S13). Null when none.
     */
    override fun holdFor(key: String, category: String, spots: List<Spot>): Spot? {
        val muscles = mappings.garminNameMuscles[key] ?: mappings.garminCategoryMuscles[category].orEmpty()
        return spots.filter { holdsWeight(it) && musclesOf(it.part).any { m -> m in muscles } }
            .sortedWith(compareByDescending<Spot> { it.kind == BodyKind.PAIN }.thenByDescending { it.severity.ordinal })
            .firstOrNull()
    }

    fun modeOf(spot: Spot): SuggestionMode = when {
        spot.kind != BodyKind.PAIN -> SuggestionMode.STRETCH
        spot.severity == BodySeverity.MILD -> SuggestionMode.GENTLE
        else -> SuggestionMode.REST
    }

    fun physio(spot: Spot, mode: SuggestionMode, today: LocalDate): Boolean {
        if (mode == SuggestionMode.REST) return true
        if (spot.kind != BodyKind.PAIN) return false
        val flagged = spot.flags.any { it == BodyFlag.BAD_PAIN || it == BodyFlag.PERSISTENT || it == BodyFlag.WORSENING }
        return flagged || ChronoUnit.DAYS.between(spot.since, today) >= PHYSIO_DAYS || baseOf(spot.part) in mappings.jointParts
    }

    /**
     * Per base part, both sides together: at least 2 episodes (open and closed) that start in the last 42 days, or
     * at least 7 distinct entry days in the last 42 days. [rows] are ALL body-log rows (episodes need their history).
     */
    fun recurring(part: BodyPart, rows: List<BodyLogRow>, today: LocalDate): Boolean {
        val base = baseOf(part)
        val from = today.minusDays(WINDOW_DAYS)
        val ofBase = rows.filter { baseOf(it.part) == base && !it.date.isAfter(today) }
        val episodes = ofBase.groupBy { it.part }.values.sumOf { partRows ->
            val e = BodyEpisodes.of(partRows.sortedBy { it.date }, today)
            e.closed.count { !it.since.isBefore(from) } + listOfNotNull(e.openToday).count { !it.since.isBefore(from) }
        }
        val days = ofBase.map { it.date }.filter { !it.isBefore(from) }.distinct().size
        return episodes >= RECURRING_EPISODES || days >= RECURRING_DAYS
    }

    /**
     * One suggestion per open spot, in the order of [spots]. [doneToday] holds (exerciseId, part id) done marks and
     * [strengthKeysToday] the Garmin `CATEGORY.NAME` keys of today's strength sets.
     */
    fun suggest(
        spots: List<Spot>,
        rows: List<BodyLogRow>,
        today: LocalDate,
        doneToday: Set<Pair<String, String>>,
        strengthKeysToday: Set<String>,
    ): List<SpotSuggestion> {
        val holding = spots.filter { holdsWeight(it) }
        val avoid = holding.map { baseOf(it.part) }.toSet()
        val loaded = holding.flatMap { musclesOf(it.part) }.toSet()
        return spots.map { spot ->
            val mode = modeOf(spot)
            val recurring = recurring(spot.part, rows, today)
            val picked = pick(spot, mode, recurring, avoid, loaded, spots.filter { it !== spot })
            SpotSuggestion(
                part = spot.part,
                kind = spot.kind,
                severity = spot.severity,
                since = spot.since,
                mode = mode,
                physio = physio(spot, mode, today),
                recurring = recurring,
                exercises = picked.map { e ->
                    val viaSet = e.role == ExerciseRole.STRENGTH && e.garmin != null && e.garmin in strengthKeysToday
                    SuggestedExercise(e, (e.id to spot.part.id) in doneToday || viaSet)
                },
            )
        }
    }

    private fun pick(
        spot: Spot,
        mode: SuggestionMode,
        recurring: Boolean,
        avoid: Set<String>,
        loaded: Set<String>,
        others: List<Spot>,
    ): List<LibraryExercise> {
        if (mode == SuggestionMode.REST) return emptyList()
        val muscles = musclesOf(spot.part)
        val base = baseOf(spot.part)
        val candidates = library.exercises
            .filter { e -> e.primaryMuscles.any { it in muscles } && base !in e.avoidParts && e.avoidParts.none { it in avoid } }
            .filter { e -> allowedByOthers(e, others) }
            .sortedWith(compareBy({ if (muscles.firstOrNull() in it.primaryMuscles) 0 else 1 }, { levelRank(it.level) }, { it.rank }, { it.id }))
        fun role(r: ExerciseRole, n: Int) = candidates.filter { it.role == r }.take(n)
        return when (mode) {
            SuggestionMode.STRETCH -> {
                val strength = if (recurring) {
                    candidates.filter { it.role == ExerciseRole.STRENGTH && (it.primaryMuscles + it.secondaryMuscles).none { m -> m in loaded } }.take(STRENGTH_ROWS)
                } else {
                    emptyList()
                }
                role(ExerciseRole.STRETCH, STRETCH_ROWS) + role(ExerciseRole.MOBILITY, MOBILITY_ROWS) + strength
            }
            else -> candidates.filter { it.gentle && it.role != ExerciseRole.STRENGTH }.take(GENTLE_ROWS)
        }.distinctBy { it.id }
    }

    /** P7: the strictest mode of the OTHER open spots that share a muscle with the candidate: REST drops it, GENTLE needs `gentle`. */
    private fun allowedByOthers(e: LibraryExercise, others: List<Spot>): Boolean {
        val touched = e.primaryMuscles + e.secondaryMuscles
        val modes = others.filter { o -> musclesOf(o.part).any { it in touched } }.map { modeOf(it) }
        return when {
            SuggestionMode.REST in modes -> false
            SuggestionMode.GENTLE in modes -> e.gentle
            else -> true
        }
    }

    private fun levelRank(level: String): Int = when (level) {
        "beginner" -> 0
        "intermediate" -> 1
        else -> 2
    }

    companion object {
        const val WINDOW_DAYS = 42L
        const val RECURRING_EPISODES = 2
        const val RECURRING_DAYS = 7
        const val PHYSIO_DAYS = 14L
        private const val STRETCH_ROWS = 2
        private const val MOBILITY_ROWS = 1
        private const val STRENGTH_ROWS = 2
        private const val GENTLE_ROWS = 2
    }
}
