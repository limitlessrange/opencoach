package dev.garmincoach.app.connection

import dev.garmincoach.core.model.UserId
import org.springframework.jdbc.core.ResultSetExtractor
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset

/** Non-secret metadata about the Garmin key (table `garmin_connection`). Never holds any part of the key. */
data class ConnectionMetadata(
    val keySetAt: Instant? = null,
    val expiresOn: LocalDate? = null,
    val rejectedAt: Instant? = null,
    val rejectedReason: String? = null,
)

/** One row per user: the metadata of THAT user's key (ADR 0019 section 3). */
interface GarminConnectionRepository {
    fun find(userId: UserId): ConnectionMetadata

    /** A new key was saved: records when and the optional expiry, and clears any rejection. */
    fun markKeySet(userId: UserId, at: Instant, expiresOn: LocalDate?)

    /**
     * Garmin refused the key that a call used. [callStartedAt] is when that call began: when a newer key was saved
     * after that moment (`key_set_at > callStartedAt`) the rejection is about the old key and is dropped.
     */
    fun markRejected(userId: UserId, at: Instant, reason: String, callStartedAt: Instant)

    /** A call that began at [callStartedAt] succeeded: clears a rejection recorded at or before that moment. */
    fun markAccepted(userId: UserId, callStartedAt: Instant)

    /** The key was deleted: forgets everything. */
    fun clear(userId: UserId)
}

/** Keyed by `user_id` (V13); every statement names it explicitly. */
@Repository
class JdbcGarminConnectionRepository(private val jdbc: NamedParameterJdbcTemplate) : GarminConnectionRepository {

    override fun find(userId: UserId): ConnectionMetadata =
        jdbc.query(
            "SELECT key_set_at, expires_on, rejected_at, rejected_reason FROM garmin_connection WHERE user_id = :userId",
            MapSqlParameterSource("userId", userId.value),
            ResultSetExtractor { rs -> if (rs.next()) rs.toMetadata() else ConnectionMetadata() },
        )

    override fun markKeySet(userId: UserId, at: Instant, expiresOn: LocalDate?) {
        jdbc.update(
            """
            INSERT INTO garmin_connection (user_id, key_set_at, expires_on, rejected_at, rejected_reason)
            VALUES (:userId, :at, :expiresOn, NULL, NULL)
            ON CONFLICT (user_id) DO UPDATE
            SET key_set_at = :at, expires_on = :expiresOn, rejected_at = NULL, rejected_reason = NULL
            """.trimIndent(),
            MapSqlParameterSource("userId", userId.value).addValue("at", at.utc()).addValue("expiresOn", expiresOn),
        )
    }

    override fun markRejected(userId: UserId, at: Instant, reason: String, callStartedAt: Instant) {
        jdbc.update(
            """
            INSERT INTO garmin_connection (user_id, rejected_at, rejected_reason)
            VALUES (:userId, :at, :reason)
            ON CONFLICT (user_id) DO UPDATE SET rejected_at = :at, rejected_reason = :reason
            WHERE garmin_connection.key_set_at IS NULL OR garmin_connection.key_set_at <= :startedAt
            """.trimIndent(),
            MapSqlParameterSource("userId", userId.value)
                .addValue("at", at.utc())
                .addValue("reason", reason)
                .addValue("startedAt", callStartedAt.utc()),
        )
    }

    override fun markAccepted(userId: UserId, callStartedAt: Instant) {
        jdbc.update(
            """
            UPDATE garmin_connection SET rejected_at = NULL, rejected_reason = NULL
            WHERE user_id = :userId AND rejected_at IS NOT NULL AND rejected_at <= :startedAt
            """.trimIndent(),
            MapSqlParameterSource("userId", userId.value).addValue("startedAt", callStartedAt.utc()),
        )
    }

    override fun clear(userId: UserId) {
        jdbc.update("DELETE FROM garmin_connection WHERE user_id = :userId", MapSqlParameterSource("userId", userId.value))
    }

    private fun Instant.utc(): OffsetDateTime = OffsetDateTime.ofInstant(this, ZoneOffset.UTC)

    private fun ResultSet.toMetadata() = ConnectionMetadata(
        keySetAt = getObject("key_set_at", OffsetDateTime::class.java)?.toInstant(),
        expiresOn = getObject("expires_on", LocalDate::class.java),
        rejectedAt = getObject("rejected_at", OffsetDateTime::class.java)?.toInstant(),
        rejectedReason = getString("rejected_reason"),
    )
}
