package dev.opencoach.core.feedback.port

import dev.opencoach.core.feedback.FeedbackScreenshot
import dev.opencoach.core.model.UserId
import java.time.Instant
import java.util.UUID

/** The outcome of creating one issue (ADR 0032 section 4). [Failed.status] is null when no reply came (timeout, network). */
sealed interface IssueResult {
    data class Created(val number: Int) : IssueResult
    data class Failed(val status: Int?) : IssueResult
}

/** The outbound side of feedback: one issue per call, ONE attempt (a POST that timed out may have created the issue). GitHub's JSON stays in the adapter. */
fun interface IssueTracker {
    fun create(title: String, body: String, labels: List<String>): IssueResult
}

/** V45 `feedback` (ADR 0032 section 7). SQL only in the adapter; every call names the user (ADR 0019). The text is never stored. */
interface FeedbackRepository {
    /** Takes the user's feedback lock until the surrounding transaction ends, then counts the user's rows with `created_at >= since`. */
    fun lockAndCountSince(userId: UserId, since: Instant): Int

    fun insert(userId: UserId, id: UUID, createdAt: Instant, screenshot: FeedbackScreenshot?)

    fun setIssueNumber(userId: UserId, id: UUID, number: Int)

    fun delete(userId: UserId, id: UUID)

    /** The stored screenshot of the user's row, or null (no such row, no screenshot). */
    fun screenshot(userId: UserId, id: UUID): FeedbackScreenshot?

    /** Deletes the user's rows created before [cutoff]; returns how many. */
    fun deleteOlderThan(userId: UserId, cutoff: Instant): Int
}
