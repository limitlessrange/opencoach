package dev.garmincoach.core.port

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.bodycoach.ExerciseLibrary
import dev.garmincoach.core.bodycoach.Mappings
import java.time.Instant
import java.time.LocalDate

/** The bundled curated library and its mapping tables (ADR 0016 section 1). Immutable; the adapter reads the classpath. */
interface ExerciseLibrarySource {
    fun library(): ExerciseLibrary

    fun mappings(): Mappings

    /** The bytes of photo [n] (0-based) of [exerciseId], null when the file is missing. */
    fun photo(exerciseId: String, n: Int): ByteArray?
}

/** One `exercise_done` row (ADR 0016 section 3). [part] is a full ADR 0009 id. */
data class ExerciseDone(
    val date: LocalDate,
    val exerciseId: String,
    val part: String,
    /** This done mark created that day's STRETCHING journal entry. */
    val createdJournal: Boolean,
    val createdAt: Instant,
)

interface ExerciseDoneRepository {
    fun on(userId: UserId, date: LocalDate): List<ExerciseDone>

    fun find(userId: UserId, date: LocalDate, exerciseId: String, part: String): ExerciseDone?

    /**
     * Insert, or on the same (date, exercise, part) replace `created_journal` and `created_at`. For a mark with
     * `created_journal`, `created_at` is the `created_at` of the STRETCHING entry it created (P10: the entry's identity).
     */
    fun upsert(userId: UserId, done: ExerciseDone)

    /** False when there was no such row. */
    fun delete(userId: UserId, date: LocalDate, exerciseId: String, part: String): Boolean
}

/** Runs [block] in ONE transaction over every repository it touches (done mark + journal entry, ADR 0016 section 4). */
interface TransactionRunner {
    fun <T> run(block: () -> T): T
}
