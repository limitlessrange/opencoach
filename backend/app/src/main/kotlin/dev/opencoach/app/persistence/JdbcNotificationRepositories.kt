package dev.opencoach.app.persistence

import dev.opencoach.core.model.UserId
import dev.opencoach.core.notify.ActivityFeel
import dev.opencoach.core.notify.Feel
import dev.opencoach.core.notify.GarminHealth
import dev.opencoach.core.notify.NotifyActivity
import dev.opencoach.core.notify.PushDevice
import dev.opencoach.core.notify.PushType
import dev.opencoach.core.notify.SentPush
import dev.opencoach.core.notify.StoredNotificationSettings
import dev.opencoach.core.notify.WeighCadence
import dev.opencoach.core.port.ActivityFeelRepository
import dev.opencoach.core.port.NotificationLedger
import dev.opencoach.core.port.NotificationReads
import dev.opencoach.core.port.NotificationSettingsRepository
import dev.opencoach.core.port.PushDeviceRepository
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import java.sql.ResultSet
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** V36 `notification_settings` (ADR 0031 section 3). Every statement names `user_id` itself (ADR 0019). */
class JdbcNotificationSettingsRepository(private val jdbc: NamedParameterJdbcTemplate) : NotificationSettingsRepository {

    override fun find(userId: UserId): StoredNotificationSettings? = jdbc.query(
        """
        SELECT enabled, type_workout, type_body_check, type_garmin, type_week, weigh_cadence,
               quiet_from, quiet_to, daily_cap, details, paused_until, language, type_energy_low
        FROM notification_settings WHERE user_id = :userId
        """.trimIndent(),
        mapOf("userId" to userId.value),
    ) { rs, _ ->
        StoredNotificationSettings(
            enabled = rs.booleanOrNull("enabled"),
            workout = rs.booleanOrNull("type_workout"),
            bodyCheck = rs.booleanOrNull("type_body_check"),
            garmin = rs.booleanOrNull("type_garmin"),
            week = rs.booleanOrNull("type_week"),
            weighCadence = rs.getString("weigh_cadence")?.let(WeighCadence::valueOf),
            quietFrom = rs.getObject("quiet_from", LocalTime::class.java),
            quietTo = rs.getObject("quiet_to", LocalTime::class.java),
            dailyCap = rs.intOrNull("daily_cap"),
            details = rs.booleanOrNull("details"),
            pausedUntil = rs.instantOrNull("paused_until"),
            language = rs.getString("language"),
            energyLow = rs.booleanOrNull("type_energy_low"),
        )
    }.firstOrNull()

    override fun save(userId: UserId, settings: StoredNotificationSettings, now: Instant) {
        jdbc.update(
            """
            INSERT INTO notification_settings (user_id, enabled, type_workout, type_body_check, type_garmin, type_week,
                                               weigh_cadence, quiet_from, quiet_to, daily_cap, details, language, type_energy_low, updated_at)
            VALUES (:userId, :enabled, :workout, :bodyCheck, :garmin, :week, :cadence, :quietFrom, :quietTo,
                    :cap, :details, :language, :energyLow, :now)
            ON CONFLICT (user_id) DO UPDATE SET enabled = EXCLUDED.enabled, type_workout = EXCLUDED.type_workout,
                type_body_check = EXCLUDED.type_body_check, type_garmin = EXCLUDED.type_garmin,
                type_week = EXCLUDED.type_week, type_energy_low = EXCLUDED.type_energy_low, weigh_cadence = EXCLUDED.weigh_cadence,
                quiet_from = EXCLUDED.quiet_from, quiet_to = EXCLUDED.quiet_to, daily_cap = EXCLUDED.daily_cap, details = EXCLUDED.details,
                language = EXCLUDED.language, updated_at = EXCLUDED.updated_at
            """.trimIndent(),
            MapSqlParameterSource()
                .addValue("userId", userId.value).addValue("enabled", settings.enabled).addValue("workout", settings.workout)
                .addValue("bodyCheck", settings.bodyCheck).addValue("garmin", settings.garmin)
                .addValue("week", settings.week).addValue("energyLow", settings.energyLow).addValue("cadence", settings.weighCadence?.name)
                .addValue("quietFrom", settings.quietFrom).addValue("quietTo", settings.quietTo).addValue("cap", settings.dailyCap)
                .addValue("details", settings.details).addValue("language", settings.language).addValue("now", now.toUtc()),
        )
    }

    override fun saveLanguage(userId: UserId, language: String, now: Instant) {
        jdbc.update(
            """
            INSERT INTO notification_settings (user_id, language, updated_at) VALUES (:userId, :language, :now)
            ON CONFLICT (user_id) DO UPDATE SET language = EXCLUDED.language, updated_at = EXCLUDED.updated_at
            """.trimIndent(),
            mapOf("userId" to userId.value, "language" to language, "now" to now.toUtc()),
        )
    }

    override fun savePause(userId: UserId, pausedUntil: Instant?, now: Instant) {
        jdbc.update(
            """
            INSERT INTO notification_settings (user_id, paused_until, updated_at) VALUES (:userId, :pausedUntil, :now)
            ON CONFLICT (user_id) DO UPDATE SET paused_until = EXCLUDED.paused_until, updated_at = EXCLUDED.updated_at
            """.trimIndent(),
            MapSqlParameterSource("userId", userId.value).addValue("pausedUntil", pausedUntil?.toUtc()).addValue("now", now.toUtc()),
        )
    }
}

/** V36 `push_subscription`. The endpoint, p256dh and auth are read only to send; nothing here logs them. */
class JdbcPushDeviceRepository(private val jdbc: NamedParameterJdbcTemplate) : PushDeviceRepository {

    private val columns = "id, endpoint, p256dh, auth, label, origin, enabled, created_at, last_success_at, last_failure_at"

    private fun device(rs: ResultSet) = PushDevice(
        id = rs.getLong("id"),
        endpoint = rs.getString("endpoint"),
        p256dh = rs.getString("p256dh"),
        auth = rs.getString("auth"),
        label = rs.getString("label"),
        origin = rs.getString("origin"),
        enabled = rs.getBoolean("enabled"),
        createdAt = checkNotNull(rs.instantOrNull("created_at")),
        lastSuccessAt = rs.instantOrNull("last_success_at"),
        lastFailureAt = rs.instantOrNull("last_failure_at"),
    )

    override fun all(userId: UserId): List<PushDevice> =
        jdbc.query("SELECT $columns FROM push_subscription WHERE user_id = :userId ORDER BY id", mapOf("userId" to userId.value)) { rs, _ -> device(rs) }

    override fun find(userId: UserId, id: Long): PushDevice? =
        jdbc.query("SELECT $columns FROM push_subscription WHERE user_id = :userId AND id = :id", mapOf("userId" to userId.value, "id" to id)) { rs, _ -> device(rs) }
            .firstOrNull()

    override fun upsert(userId: UserId, endpoint: String, p256dh: String, auth: String, label: String, origin: String?, now: Instant): PushDevice =
        checkNotNull(
            jdbc.query(
                """
                INSERT INTO push_subscription (user_id, endpoint, p256dh, auth, label, origin, enabled, created_at)
                VALUES (:userId, :endpoint, :p256dh, :auth, :label, :origin, true, :now)
                ON CONFLICT (user_id, endpoint) DO UPDATE SET p256dh = EXCLUDED.p256dh, auth = EXCLUDED.auth, label = EXCLUDED.label,
                    origin = EXCLUDED.origin, enabled = true,
                    last_failure_at = CASE WHEN push_subscription.enabled THEN push_subscription.last_failure_at ELSE NULL END
                RETURNING $columns
                """.trimIndent(),
                MapSqlParameterSource("userId", userId.value).addValue("endpoint", endpoint).addValue("p256dh", p256dh).addValue("auth", auth)
                    .addValue("label", label).addValue("origin", origin).addValue("now", now.toUtc()),
            ) { rs, _ -> device(rs) }.firstOrNull(),
        )

    override fun update(userId: UserId, id: Long, enabled: Boolean?, label: String?): PushDevice? = jdbc.query(
        """
        UPDATE push_subscription SET enabled = COALESCE(:enabled, enabled), label = COALESCE(:label, label),
            last_failure_at = CASE WHEN CAST(:enabled AS boolean) AND NOT enabled THEN NULL ELSE last_failure_at END
        WHERE user_id = :userId AND id = :id RETURNING $columns
        """.trimIndent(),
        MapSqlParameterSource("userId", userId.value).addValue("id", id).addValue("enabled", enabled, java.sql.Types.BOOLEAN).addValue("label", label),
    ) { rs, _ -> device(rs) }.firstOrNull()

    override fun disable(userId: UserId, id: Long, at: Instant) {
        jdbc.update(
            "UPDATE push_subscription SET enabled = false, last_failure_at = :at WHERE user_id = :userId AND id = :id",
            mapOf("userId" to userId.value, "id" to id, "at" to at.toUtc()),
        )
    }

    override fun delete(userId: UserId, id: Long): Boolean =
        jdbc.update("DELETE FROM push_subscription WHERE user_id = :userId AND id = :id", mapOf("userId" to userId.value, "id" to id)) > 0

    override fun markSuccess(userId: UserId, id: Long, at: Instant) {
        jdbc.update(
            "UPDATE push_subscription SET last_success_at = :at WHERE user_id = :userId AND id = :id",
            mapOf("userId" to userId.value, "id" to id, "at" to at.toUtc()),
        )
    }

    override fun markFailure(userId: UserId, id: Long, at: Instant) {
        jdbc.update(
            "UPDATE push_subscription SET last_failure_at = :at WHERE user_id = :userId AND id = :id",
            mapOf("userId" to userId.value, "id" to id, "at" to at.toUtc()),
        )
    }
}

/**
 * V36 `notification_sent`, the ledger. [lock] is `pg_advisory_xact_lock(29e9 + userId)`: the notification namespace (the others:
 * 21e9 calendar feeds, 22e9 Mealie, 23e9 model connection, 24e9 phone calendars, 25e9 coach opening, 27e9 daily note, 28e9 food copy).
 */
class JdbcNotificationLedger(private val jdbc: NamedParameterJdbcTemplate) : NotificationLedger {

    override fun lock(userId: UserId) {
        jdbc.queryForList("SELECT pg_advisory_xact_lock(:lock)", mapOf("lock" to LOCK_BASE + userId.value))
    }

    override fun all(userId: UserId): List<SentPush> = jdbc.query(
        "SELECT type, subject, sent_at, local_date FROM notification_sent WHERE user_id = :userId ORDER BY sent_at, type, subject",
        mapOf("userId" to userId.value),
    ) { rs, _ -> SentPush(PushType.valueOf(rs.getString("type")), rs.getString("subject"), checkNotNull(rs.instantOrNull("sent_at")), checkNotNull(rs.localDateOrNull("local_date"))) }

    override fun record(userId: UserId, rows: List<SentPush>) {
        if (rows.isEmpty()) return
        jdbc.batchUpdate(
            """
            INSERT INTO notification_sent (user_id, type, subject, sent_at, local_date) VALUES (:userId, :type, :subject, :sentAt, :localDate)
            ON CONFLICT (user_id, type, subject) DO NOTHING
            """.trimIndent(),
            rows.map {
                MapSqlParameterSource("userId", userId.value).addValue("type", it.type.name).addValue("subject", it.subject)
                    .addValue("sentAt", it.sentAt.toUtc()).addValue("localDate", it.localDate)
            }.toTypedArray(),
        )
    }

    override fun release(userId: UserId, rows: List<SentPush>) {
        if (rows.isEmpty()) return
        jdbc.batchUpdate(
            "DELETE FROM notification_sent WHERE user_id = :userId AND type = :type AND subject = :subject",
            rows.map { MapSqlParameterSource("userId", userId.value).addValue("type", it.type.name).addValue("subject", it.subject) }.toTypedArray(),
        )
    }

    companion object {
        /** Advisory-lock namespace of the notification evaluation (ADR 0031 section 2). */
        const val LOCK_BASE = 29_000_000_000L
    }
}

/** V36 `activity_feel` (rulings L5). */
class JdbcActivityFeelRepository(private val jdbc: NamedParameterJdbcTemplate) : ActivityFeelRepository {

    override fun find(userId: UserId, activityId: Long): ActivityFeel? = jdbc.query(
        "SELECT feel, note, updated_at FROM activity_feel WHERE user_id = :userId AND activity_id = :activityId",
        mapOf("userId" to userId.value, "activityId" to activityId),
    ) { rs, _ -> ActivityFeel(Feel.valueOf(rs.getString("feel")), rs.getString("note"), checkNotNull(rs.instantOrNull("updated_at"))) }.firstOrNull()

    override fun save(userId: UserId, activityId: Long, feel: Feel, note: String?, now: Instant): ActivityFeel {
        jdbc.update(
            """
            INSERT INTO activity_feel (user_id, activity_id, feel, note, updated_at) VALUES (:userId, :activityId, :feel, :note, :now)
            ON CONFLICT (user_id, activity_id) DO UPDATE SET feel = EXCLUDED.feel, note = EXCLUDED.note, updated_at = EXCLUDED.updated_at
            """.trimIndent(),
            MapSqlParameterSource("userId", userId.value).addValue("activityId", activityId).addValue("feel", feel.name)
                .addValue("note", note).addValue("now", now.toUtc()),
        )
        return ActivityFeel(feel, note, now)
    }

    override fun delete(userId: UserId, activityId: Long): Boolean = jdbc.update(
        "DELETE FROM activity_feel WHERE user_id = :userId AND activity_id = :activityId",
        mapOf("userId" to userId.value, "activityId" to activityId),
    ) > 0

    override fun feels(userId: UserId, activityIds: Collection<Long>): Map<Long, Feel> {
        if (activityIds.isEmpty()) return emptyMap()
        return jdbc.query(
            "SELECT activity_id, feel FROM activity_feel WHERE user_id = :userId AND activity_id IN (:ids)",
            mapOf("userId" to userId.value, "ids" to activityIds.toList()),
        ) { rs, _ -> rs.getLong("activity_id") to Feel.valueOf(rs.getString("feel")) }.toMap()
    }
}

/** The planner's reads of `activity`, `garmin_connection` and `sync_run` (ADR 0031 section 2). [zone] is the sync zone. */
class JdbcNotificationReads(private val jdbc: NamedParameterJdbcTemplate, private val zone: ZoneId) : NotificationReads {

    /** The local date: Garmin's local start time, else the start instant in the sync zone. */
    private val localDate = "COALESCE(a.start_time_local::date, (a.start_time AT TIME ZONE :zone)::date)"

    override fun activitiesSince(userId: UserId, from: LocalDate): List<NotifyActivity> = jdbc.query(
        """
        SELECT a.activity_id, a.type_key, a.start_time, $localDate AS local_date, a.duration_seconds, a.distance_meters
        FROM activity a
        WHERE a.user_id = :userId AND $localDate >= :from
        ORDER BY a.start_time NULLS FIRST, a.activity_id
        """.trimIndent(),
        mapOf("userId" to userId.value, "from" to from, "zone" to zone.id),
    ) { rs, _ ->
        NotifyActivity(
            id = rs.getLong("activity_id"),
            typeKey = rs.getString("type_key"),
            startTime = rs.instantOrNull("start_time"),
            startDate = checkNotNull(rs.localDateOrNull("local_date")),
            durationSeconds = rs.doubleOrNull("duration_seconds"),
            distanceMeters = rs.doubleOrNull("distance_meters"),
        )
    }

    override fun garminHealth(userId: UserId): GarminHealth {
        val params = mapOf("userId" to userId.value)
        val rejectedAt = jdbc.query("SELECT rejected_at FROM garmin_connection WHERE user_id = :userId", params) { rs, _ -> rs.instantOrNull("rejected_at") }
            .firstOrNull()
        return jdbc.query(
            """
            SELECT max(finished_at) FILTER (WHERE status IN ('SUCCEEDED', 'PARTIAL')) AS last_success,
                   max(started_at) FILTER (WHERE status <> 'RUNNING') AS last_attempt
            FROM sync_run WHERE user_id = :userId
            """.trimIndent(),
            params,
        ) { rs, _ -> GarminHealth(rejectedAt, rs.instantOrNull("last_success"), rs.instantOrNull("last_attempt")) }.single()
    }

    override fun activityDate(userId: UserId, activityId: Long): LocalDate? = jdbc.query(
        "SELECT $localDate AS local_date FROM activity a WHERE a.user_id = :userId AND a.activity_id = :activityId",
        mapOf("userId" to userId.value, "activityId" to activityId, "zone" to zone.id),
    ) { rs, _ -> rs.localDateOrNull("local_date") }.firstOrNull()
}
