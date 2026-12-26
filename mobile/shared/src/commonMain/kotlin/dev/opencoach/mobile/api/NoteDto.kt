package dev.opencoach.mobile.api

import kotlinx.serialization.Serializable

// ADR 0027 section 3: the daily coach note on Vandaag. The backend sends codes and the note's text; the words around it
// (title, reply) are in i18n/CoachNoteDict.kt.

/** `GET /api/coach/note` status; a code this app does not know counts as NONE (no card). */
@Serializable(with = NoteStatus.S::class)
enum class NoteStatus { READY, WRITING, NONE; object S : LenientEnumSerializer<NoteStatus>("NoteStatus", entries, NONE) }

/** The part of the day a note was written for (ADR 0025 A10.7); carried, not shown. */
@Serializable(with = NotePartOfDay.S::class)
enum class NotePartOfDay { MORNING, AFTERNOON, EVENING, NIGHT, UNKNOWN; object S : LenientEnumSerializer<NotePartOfDay>("NotePartOfDay", entries, UNKNOWN) }

/** `GET /api/coach/note`: READY has [text]; WRITING and NONE carry only what the server sent. */
@Serializable
data class CoachNote(
    val status: NoteStatus = NoteStatus.NONE,
    val date: String? = null,
    val partOfDay: NotePartOfDay? = null,
    val text: String? = null,
    val writtenAt: String? = null,
    val feelAsk: NoteFeelAsk? = null,
)

/** ADR 0027 N8: the note asks how this workout went and nobody has answered yet; the two answers stand under it. */
@Serializable
data class NoteFeelAsk(val activityId: Long)
