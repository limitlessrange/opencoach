package dev.garmincoach.app.persistence

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.model.HeartRateSample
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import java.sql.ResultSet
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset

/** Null-safe column readers: `getInt`/`getDouble` return 0 for SQL NULL, these return null. */
internal fun ResultSet.intOrNull(column: String): Int? = getObject(column, Int::class.javaObjectType)

internal fun ResultSet.doubleOrNull(column: String): Double? = getObject(column, Double::class.javaObjectType)

internal fun ResultSet.longOrNull(column: String): Long? = getObject(column, Long::class.javaObjectType)

internal fun ResultSet.booleanOrNull(column: String): Boolean? = getObject(column, Boolean::class.javaObjectType)

/** `timestamptz` -> [Instant]. */
internal fun ResultSet.instantOrNull(column: String): Instant? = getObject(column, OffsetDateTime::class.java)?.toInstant()

/** `timestamp` (no zone) -> [LocalDateTime]. */
internal fun ResultSet.localDateTimeOrNull(column: String): LocalDateTime? = getObject(column, LocalDateTime::class.java)

internal fun ResultSet.localDateOrNull(column: String): LocalDate? = getObject(column, LocalDate::class.java)

/** [Instant] -> `timestamptz` bind value in UTC. */
internal fun Instant.toUtc(): OffsetDateTime = OffsetDateTime.ofInstant(this, ZoneOffset.UTC)

/** The stored HR samples of one activity, ascending by time (workout detail and the status page). */
internal fun activityHeartRateSamples(jdbc: NamedParameterJdbcTemplate, userId: UserId, activityId: Long): List<HeartRateSample> = jdbc.query(
    "SELECT ts, bpm FROM activity_heart_rate_sample WHERE user_id = :userId AND activity_id = :id ORDER BY ts",
    mapOf("userId" to userId.value, "id" to activityId),
) { rs, _ -> HeartRateSample(checkNotNull(rs.instantOrNull("ts")), rs.getInt("bpm")) }
