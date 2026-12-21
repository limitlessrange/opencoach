package dev.opencoach.core.insights.port

import dev.opencoach.core.model.UserId
import java.time.Instant
import java.time.LocalDateTime

/** One activity as the effect cards need it (ADR 0008 §1). [typeKey] may be null: such sessions only matter for overlap. */
data class InsightSession(
    val id: Long,
    val typeKey: String?,
    val startTime: Instant,
    val startTimeLocal: LocalDateTime?,
    val durationSeconds: Double?,
    /** Timestamp of the last stored heart-rate sample; only needed when [durationSeconds] is null. */
    val lastHeartRate: Instant?,
)

/** Read port for the effect cards (ADR 0008 §1, I9): one batched read. SQL only in the adapter. */
interface InsightsQueries {
    /** ALL activities with a `start_time`, ascending by start (then id). */
    fun sessions(userId: UserId): List<InsightSession>
}
