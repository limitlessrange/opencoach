package dev.garmincoach.core.bodycoach

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.body.BodyKind
import dev.garmincoach.core.body.BodyPart
import dev.garmincoach.core.body.BodySeverity
import dev.garmincoach.core.journal.EntrySource
import dev.garmincoach.core.journal.JournalEntry
import dev.garmincoach.core.journal.JournalItem
import dev.garmincoach.core.port.BodyLogRepository
import dev.garmincoach.core.port.ExerciseDone
import dev.garmincoach.core.port.ExerciseDoneRepository
import dev.garmincoach.core.port.ExerciseLibrarySource
import dev.garmincoach.core.port.JournalRepository
import dev.garmincoach.core.port.TransactionRunner
import dev.garmincoach.core.status.HealingRules
import dev.garmincoach.core.status.InvalidPartException
import dev.garmincoach.core.strength.Advice
import dev.garmincoach.core.strength.StrengthService
import dev.garmincoach.core.strength.UnknownExerciseException
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** A strength advice held back by a hurting spot (ADR 0016 section 5 `held`). */
data class HeldAdvice(
    val adviceId: String,
    val exerciseKey: String,
    val part: BodyPart,
    val kind: BodyKind,
    val severity: BodySeverity,
    val stayKg: Double,
)

/** `GET /api/body/suggestions`. */
data class Suggestions(val date: LocalDate, val spots: List<SpotSuggestion>, val held: List<HeldAdvice>)

/** `GET /api/body/suggestions/{part}`: [spot] is null (and [open] false) when the part has no open spot. */
data class PartSuggestions(val part: BodyPart, val spot: SpotSuggestion?, val held: List<HeldAdvice>) {
    val open: Boolean get() = spot != null
}

/** ADR 0016 sections 2, 4 and 5. One clock read per request; dates are in [zone]. */
class BodyCoachService(
    private val bodyLog: BodyLogRepository,
    private val source: ExerciseLibrarySource,
    private val coach: BodyCoach,
    private val done: ExerciseDoneRepository,
    private val journal: JournalRepository,
    private val strength: StrengthService,
    private val transactions: TransactionRunner,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    private val library = coach.library

    /** Where the curated set comes from (`source` of `GET /api/exercises/{id}`). */
    val librarySource: LibrarySource = library.source

    fun suggestions(userId: UserId): Suggestions = suggestions(userId, clock.instant().atZone(zone).toLocalDate())

    /** [partId] is a full ADR 0009 id. @throws InvalidPartException for an unknown id. */
    fun suggestion(userId: UserId, partId: String): PartSuggestions {
        val part = BodyPart.fromId(partId) ?: throw InvalidPartException()
        return of(userId, part, clock.instant().atZone(zone).toLocalDate())
    }

    /** @throws UnknownExerciseException when [id] is not in the curated set. */
    fun exercise(id: String): LibraryExercise = library.find(id) ?: throw UnknownExerciseException()

    /** The bytes of photo [n] of [id]. @throws UnknownExerciseException for an unknown exercise, number or missing file. */
    fun photo(id: String, n: Int): ByteArray {
        val exercise = exercise(id)
        if (n < 0 || n >= exercise.photos) throw UnknownExerciseException()
        return source.photo(exercise.id, n) ?: throw UnknownExerciseException()
    }

    /** Idempotent. Part is validated first (400), then the exercise (404). */
    fun markDone(userId: UserId, exerciseId: String, partId: String?): PartSuggestions {
        val part = part(partId)
        val exercise = exercise(exerciseId)
        val now = clock.instant()
        val today = LocalDate.ofInstant(now, zone)
        transactions.run {
            val existing = done.find(userId, today, exercise.id, part.id)
            val createdNow = exercise.role.writesJournal() && addToJournal(userId, today, part, now)
            // A creating mark carries the entry's created_at: that is how undo recognises its own entry (P10).
            done.upsert(
                userId,
                ExerciseDone(today, exercise.id, part.id, createdNow || existing?.createdJournal == true, if (createdNow) now else existing?.createdAt ?: now),
            )
        }
        return of(userId, part, today)
    }

    /** Nothing to delete is fine. A STRENGTH exercise never touches the journal. */
    fun undoDone(userId: UserId, exerciseId: String, partId: String?): PartSuggestions {
        val part = part(partId)
        val exercise = exercise(exerciseId)
        val now = clock.instant()
        val today = LocalDate.ofInstant(now, zone)
        transactions.run {
            val removed = done.find(userId, today, exercise.id, part.id)
            if (removed != null && done.delete(userId, today, exercise.id, part.id) && exercise.role.writesJournal()) {
                removeFromJournal(userId, today, part, removed, now)
            }
        }
        return of(userId, part, today)
    }

    private fun part(partId: String?): BodyPart = partId?.let { BodyPart.fromId(it) } ?: throw InvalidPartException()

    private fun ExerciseRole.writesJournal() = this == ExerciseRole.STRETCH || this == ExerciseRole.MOBILITY

    /** Adds [part] to today's STRETCHING entry, creating it when absent. True when this call created the entry. */
    private fun addToJournal(userId: UserId, today: LocalDate, part: BodyPart, now: Instant): Boolean {
        val entry = journal.findForUpdate(userId, today, JournalItem.STRETCHING)
        if (entry == null) {
            journal.upsert(userId, JournalEntry(today, JournalItem.STRETCHING, null, listOf(part), EntrySource.USER, null, now, now))
            return true
        }
        if (part !in entry.parts) {
            journal.upsert(userId, entry.copy(parts = (entry.parts + part).sortedBy { it.ordinal }, updatedAt = now))
        }
        return false
    }

    /**
     * ADR 0016 section 4 and P10: the part leaves today's entry when no other STRETCH/MOBILITY done row for it remains.
     * An entry whose parts become empty is deleted only when it is the very entry a done mark created (the mark's
     * `created_at` is the entry's `created_at`); an entry the user made by hand, also one re-made after ours was
     * deleted, stays. When the creator mark is removed while the entry stays, its identity moves to a remaining mark.
     */
    private fun removeFromJournal(userId: UserId, today: LocalDate, part: BodyPart, removed: ExerciseDone, now: Instant) {
        val entry = journal.findForUpdate(userId, today, JournalItem.STRETCHING) ?: return
        val remaining = done.on(userId, today).filter { library.find(it.exerciseId)?.role?.writesJournal() == true }
        val parts = if (remaining.any { it.part == part.id }) entry.parts else entry.parts.filter { it != part }
        fun ExerciseDone.createdThis() = createdJournal && createdAt == entry.createdAt
        if (parts.isEmpty() && (removed.createdThis() || remaining.any { it.createdThis() })) {
            journal.delete(userId, today, JournalItem.STRETCHING, now)
            return
        }
        if (parts != entry.parts) journal.upsert(userId, entry.copy(parts = parts, updatedAt = now))
        if (removed.createdThis() && remaining.isNotEmpty() && remaining.none { it.createdThis() }) {
            done.upsert(userId, remaining.minBy { it.createdAt }.copy(createdJournal = true, createdAt = entry.createdAt))
        }
    }

    private fun suggestions(userId: UserId, today: LocalDate): Suggestions {
        val rows = bodyLog.all(userId)
        val spots = HealingRules.spots(rows, today)
        val marks = done.on(userId, today)
        val input = strength.coachInput(userId, today, spots)
        val suggested = coach.suggest(spots, rows, today, marks.map { it.exerciseId to it.part }.toSet(), input.keysToday)
        return Suggestions(today, suggested, held(input.held, suggested))
    }

    private fun of(userId: UserId, part: BodyPart, today: LocalDate): PartSuggestions {
        val all = suggestions(userId, today)
        return PartSuggestions(part, all.spots.firstOrNull { it.part == part }, all.held.filter { it.part == part })
    }

    private fun held(advice: List<Advice>, spots: List<SpotSuggestion>): List<HeldAdvice> =
        advice.mapNotNull { a ->
            val spot = spots.firstOrNull { it.part == a.part } ?: return@mapNotNull null
            HeldAdvice(a.id, a.exerciseKey, spot.part, spot.kind, spot.severity, a.toKg)
        }
}
