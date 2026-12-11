package dev.garmincoach.mobile.i18n

/**
 * The words of the daily coach note on Vandaag: ADR 0027 section 8, copied verbatim. `CoachNoteWordsParityTest` parses the ADR table and
 * fails (never skips) when this file and the ADR differ by one character or one key.
 */
/** The note's words: the same key-to-template lookup as the calendar dictionaries, under its own name. */
typealias CoachNoteWords = DeviceCalendarDict

val Lang.coachNote: CoachNoteWords get() = if (this == Lang.NL) NlCoachNote else EnCoachNote

val NlCoachNote = CoachNoteWords(
    mapOf(
        "note.title" to "Van je coach",
        "note.reply" to "Reageer",
    ),
)

val EnCoachNote = CoachNoteWords(
    mapOf(
        "note.title" to "From your coach",
        "note.reply" to "Reply",
    ),
)
