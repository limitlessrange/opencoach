package dev.opencoach.core.journal.port

import dev.opencoach.core.model.UserId
import java.time.Instant
import java.time.LocalDate

/** The times of a question that was answered or put aside elsewhere. Health data: [toString] says nothing of it. */
data class ClosedSpan(val start: Instant, val end: Instant) {
    override fun toString(): String = "ClosedSpan(redacted)"
}

/**
 * ADR 0034 section 20.6: the diary asks nothing about a moment that Energie already has the answer to. Times and nothing else: the diary never learns what a
 * question was about or what the answer is. SQL only in the adapter; every call is for one user (ADR 0019).
 */
interface ClosedQuestionQueries {
    /** The questions with a local date in `[from, to]` that are answered or put aside, whether Energie is still on or not, by start. */
    fun closedSpans(userId: UserId, from: LocalDate, to: LocalDate): List<ClosedSpan>
}
