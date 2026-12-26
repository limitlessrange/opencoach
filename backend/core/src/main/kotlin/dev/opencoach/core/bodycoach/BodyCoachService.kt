package dev.opencoach.core.bodycoach

import dev.opencoach.core.model.UserId
import dev.opencoach.core.body.BodyKind
import dev.opencoach.core.model.BodyPart
import dev.opencoach.core.body.BodySeverity
import dev.opencoach.core.journal.JournalEntry
import dev.opencoach.core.journal.StretchingJournal
import dev.opencoach.core.body.port.BodyLogQueries
import dev.opencoach.core.bodycoach.port.ExerciseDone
import dev.opencoach.core.bodycoach.port.ExerciseDoneRepository
import dev.opencoach.core.bodycoach.port.ExerciseLibrarySource
import dev.opencoach.core.shared.TransactionRunner
import dev.opencoach.core.body.HealingRules
import dev.opencoach.core.status.InvalidPartException
import dev.opencoach.core.strength.Advice
import dev.opencoach.core.strength.StrengthService
import dev.opencoach.core.strength.UnknownExerciseException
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
    private val bodyLog: BodyLogQueries,
    private val source: ExerciseLibrarySource,
    private val coach: BodyCoach,
    private val done: ExerciseDoneRepository,
    private val journal: StretchingJournal,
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
            // ADR 0048 R15: the person's journal lock is the FIRST statement (also before `done.find`), so a mark and an undo
            // never wait for each other in opposite order. A STRENGTH exercise never touches the journal.
            if (exercise.role.writesJournal()) journal.findForUpdate(userId, today)
            val existing = done.find(userId, today, exercise.id, part.id)
            val createdNow = exercise.role.writesJournal() && journal.add(userId, today, part, now)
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
            // ADR 0048 R15: lock first (see [markDone]); the entry is read under that lock, before any done row is touched.
            val writes = exercise.role.writesJournal()
            val entry = if (writes) journal.findForUpdate(userId, today) else null
            val removed = done.find(userId, today, exercise.id, part.id)
            if (removed != null && done.delete(userId, today, exercise.id, part.id) && writes) {
                removeFromJournal(userId, today, part, removed, entry, now)
            }
        }
        return of(userId, part, today)
    }

    private fun part(partId: String?): BodyPart = partId?.let { BodyPart.fromId(it) } ?: throw InvalidPartException()

    private fun ExerciseRole.writesJournal() = this == ExerciseRole.STRETCH || this == ExerciseRole.MOBILITY

    /**
     * ADR 0016 section 4 and P10: the part leaves today's entry when no other STRETCH/MOBILITY done row for it remains.
     * An entry whose parts become empty is deleted only when it is the very entry a done mark created (the mark's
     * `created_at` is the entry's `created_at`); an entry the user made by hand, also one re-made after ours was
     * deleted, stays. When the creator mark is removed while the entry stays, its identity moves to a remaining mark.
     */
    private fun removeFromJournal(userId: UserId, today: LocalDate, part: BodyPart, removed: ExerciseDone, locked: JournalEntry?, now: Instant) {
        val entry = locked ?: return
        val remaining = done.on(userId, today).filter { library.find(it.exerciseId)?.role?.writesJournal() == true }
        val parts = if (remaining.any { it.part == part.id }) entry.parts else entry.parts.filter { it != part }
        fun ExerciseDone.createdThis() = createdJournal && createdAt == entry.createdAt
        if (parts.isEmpty() && (removed.createdThis() || remaining.any { it.createdThis() })) {
            journal.delete(userId, today, now)
            return
        }
        journal.keep(userId, entry, parts, now)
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
