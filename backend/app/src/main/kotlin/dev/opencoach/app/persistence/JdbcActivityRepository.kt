package dev.opencoach.app.persistence

import dev.opencoach.core.model.ActivityDetail
import dev.opencoach.core.model.ActivityFile
import dev.opencoach.core.model.ActivitySummary
import dev.opencoach.core.model.RoutePoint
import dev.opencoach.core.model.RouteStatus
import dev.opencoach.core.model.UserId
import dev.opencoach.core.sync.port.ActivityRepository
import dev.opencoach.core.sync.port.FailedRetryRule
import dev.opencoach.core.sync.port.PendingActivity
import dev.opencoach.core.route.RouteTrim
import dev.opencoach.core.sync.port.RouteBackfillRepository
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.OffsetDateTime

/** Every statement names `user_id` explicitly (ADR 0019): the user's own rows, never another user's. */
@Repository
class JdbcActivityRepository(
    private val jdbc: NamedParameterJdbcTemplate,
    private val clock: Clock,
) : ActivityRepository, RouteBackfillRepository {

    private fun now(): OffsetDateTime = clock.instant().toUtc()

    /**
     * New rows start with detail and file PENDING (column defaults). On conflict only the summary columns
     * are refreshed: detail_* and file_* (status, attempts, error) are deliberately absent from the DO UPDATE clause.
     */
    @Transactional
    override fun upsertSummaries(userId: UserId, records: List<ActivitySummary>): List<Long> {
        if (records.isEmpty()) return emptyList()
        val sql = """
            INSERT INTO activity (
                user_id, activity_id, name, type_key, start_time_local, start_time, duration_seconds, distance_meters,
                average_heart_rate, max_heart_rate, calories, aerobic_training_effect, anaerobic_training_effect,
                training_load, hr_time_in_zone_seconds, summary_raw, summary_synced_at, first_synced_at)
            VALUES (
                :userId, :activityId, :name, :typeKey, :startTimeLocal, :startTime, :durationSeconds, :distanceMeters,
                :averageHeartRate, :maxHeartRate, :calories, :aerobicTrainingEffect, :anaerobicTrainingEffect,
                :trainingLoad, CAST(:hrTimeInZone AS double precision[]), CAST(:raw AS jsonb), :syncedAt, :syncedAt)
            ON CONFLICT (user_id,activity_id) DO UPDATE SET
                name = EXCLUDED.name,
                type_key = EXCLUDED.type_key,
                start_time_local = EXCLUDED.start_time_local,
                start_time = EXCLUDED.start_time,
                duration_seconds = EXCLUDED.duration_seconds,
                distance_meters = EXCLUDED.distance_meters,
                average_heart_rate = EXCLUDED.average_heart_rate,
                max_heart_rate = EXCLUDED.max_heart_rate,
                calories = EXCLUDED.calories,
                aerobic_training_effect = EXCLUDED.aerobic_training_effect,
                anaerobic_training_effect = EXCLUDED.anaerobic_training_effect,
                training_load = EXCLUDED.training_load,
                hr_time_in_zone_seconds = EXCLUDED.hr_time_in_zone_seconds,
                summary_raw = EXCLUDED.summary_raw,
                summary_synced_at = EXCLUDED.summary_synced_at
            RETURNING activity_id, (xmax = 0) AS inserted
            """.trimIndent()
        val syncedAt = now()
        // One statement per record: a batch cannot return rows, and `xmax = 0` tells an INSERT from an UPDATE of a known row.
        return records.flatMap {
            val params = MapSqlParameterSource()
                    .addValue("userId", userId.value)
                    .addValue("activityId", it.activityId)
                    .addValue("name", it.name)
                    .addValue("typeKey", it.typeKey)
                    .addValue("startTimeLocal", it.startTimeLocal)
                    .addValue("startTime", it.startTime?.toUtc())
                    .addValue("durationSeconds", it.durationSeconds)
                    .addValue("distanceMeters", it.distanceMeters)
                    .addValue("averageHeartRate", it.averageHeartRate)
                    .addValue("maxHeartRate", it.maxHeartRate)
                    .addValue("calories", it.calories)
                    .addValue("aerobicTrainingEffect", it.aerobicTrainingEffect)
                    .addValue("anaerobicTrainingEffect", it.anaerobicTrainingEffect)
                    .addValue("trainingLoad", it.trainingLoad)
                    .addValue("hrTimeInZone", toPgArrayLiteral(it.hrTimeInZoneSeconds))
                    .addValue("raw", LocationKeys.strip(it.raw.json))
                    .addValue("syncedAt", syncedAt)
            jdbc.query(sql, params) { rs, _ -> rs.getLong("activity_id") to rs.getBoolean("inserted") }.filter { row -> row.second }.map { row -> row.first }
        }
    }

    override fun findPending(userId: UserId, limit: Int): List<PendingActivity> = jdbc.query(
        """
        SELECT activity_id,
               detail_status = 'PENDING' AS needs_detail,
               file_status = 'PENDING'   AS needs_file
        FROM activity
        WHERE user_id = :userId AND (detail_status = 'PENDING' OR file_status = 'PENDING')
        ORDER BY start_time DESC NULLS LAST, activity_id DESC
        LIMIT :limit
        """.trimIndent(),
        mapOf("userId" to userId.value, "limit" to limit),
    ) { rs, _ ->
        PendingActivity(
            activityId = rs.getLong("activity_id"),
            needsDetail = rs.getBoolean("needs_detail"),
            needsFile = rs.getBoolean("needs_file"),
        )
    }

    override fun findFailedDue(userId: UserId, rule: FailedRetryRule, limit: Int): List<PendingActivity> {
        fun due(part: String) =
            "(${part}_status = 'FAILED' AND (${part}_failed_at IS NULL OR " +
                "${part}_failed_at <= CASE WHEN ${part}_attempts >= :slowFrom THEN CAST(:slowBefore AS timestamptz) ELSE CAST(:before AS timestamptz) END))"
        return jdbc.query(
            """
            SELECT activity_id, needs_detail, needs_file FROM (
                SELECT activity_id, ${due("detail")} AS needs_detail, ${due("file")} AS needs_file, detail_failed_at, file_failed_at
                FROM activity
                WHERE user_id = :userId AND (detail_status = 'FAILED' OR file_status = 'FAILED')
            ) f
            WHERE needs_detail OR needs_file
            ORDER BY LEAST(CASE WHEN needs_detail THEN COALESCE(detail_failed_at, '-infinity') END,
                           CASE WHEN needs_file THEN COALESCE(file_failed_at, '-infinity') END), activity_id DESC
            LIMIT :limit
            """.trimIndent(),
            MapSqlParameterSource()
                .addValue("userId", userId.value)
                .addValue("slowFrom", rule.slowFromAttempts)
                .addValue("before", now().minus(rule.after))
                .addValue("slowBefore", now().minus(rule.slowAfter))
                .addValue("limit", limit),
        ) { rs, _ -> PendingActivity(rs.getLong("activity_id"), rs.getBoolean("needs_detail"), rs.getBoolean("needs_file")) }
    }

    override fun saveDetail(userId: UserId, detail: ActivityDetail) {
        jdbc.update(
            """
            UPDATE activity SET
                detail_raw = CAST(:raw AS jsonb),
                recovery_heart_rate = :recoveryHeartRate,
                training_effect_label = :trainingEffectLabel,
                body_battery_difference = :bodyBatteryDifference,
                detail_synced_at = :syncedAt,
                detail_status = 'DONE',
                detail_error = NULL
            WHERE user_id = :userId AND activity_id = :activityId
            """.trimIndent(),
            MapSqlParameterSource()
                .addValue("userId", userId.value)
                .addValue("activityId", detail.activityId)
                .addValue("raw", LocationKeys.strip(detail.raw.json))
                .addValue("recoveryHeartRate", detail.recoveryHeartRate)
                .addValue("trainingEffectLabel", detail.trainingEffectLabel)
                .addValue("bodyBatteryDifference", detail.bodyBatteryDifference)
                .addValue("syncedAt", now()),
        )
    }

    override fun markDetailUnavailable(userId: UserId, activityId: Long, reason: String) {
        jdbc.update(
            """
            UPDATE activity SET
                detail_status = 'UNAVAILABLE',
                detail_error = :reason
            WHERE user_id = :userId AND activity_id = :activityId
            """.trimIndent(),
            mapOf("userId" to userId.value, "activityId" to activityId, "reason" to reason),
        )
    }

    override fun recordDetailFailure(userId: UserId, activityId: Long, reason: String, maxAttempts: Int) {
        // In SET expressions the right-hand side sees the OLD row, so detail_attempts + 1 is the new count.
        jdbc.update(
            """
            UPDATE activity SET
                detail_attempts = detail_attempts + 1,
                detail_error = :reason,
                detail_failed_at = :failedAt,
                detail_status = CASE WHEN detail_attempts + 1 >= :maxAttempts THEN 'FAILED' ELSE 'PENDING' END
            WHERE user_id = :userId AND activity_id = :activityId
            """.trimIndent(),
            mapOf("userId" to userId.value, "activityId" to activityId, "reason" to reason, "maxAttempts" to maxAttempts, "failedAt" to now()),
        )
    }

    @Transactional
    override fun saveFile(userId: UserId, file: ActivityFile) {
        val syncedAt = now()
        val idParam = MapSqlParameterSource("activityId", file.activityId).addValue("userId", userId.value)

        jdbc.update(
            """
            INSERT INTO activity_file (user_id, activity_id, fit, stored_at)
            VALUES (:userId, :activityId, :fit, :storedAt)
            ON CONFLICT (user_id,activity_id) DO UPDATE SET
                fit = EXCLUDED.fit,
                stored_at = EXCLUDED.stored_at
            """.trimIndent(),
            MapSqlParameterSource().addValue("userId", userId.value).addValue("activityId", file.activityId)
                .addValue("fit", file.fitBytes)
                .addValue("storedAt", syncedAt),
        )

        jdbc.update("DELETE FROM activity_heart_rate_sample WHERE user_id = :userId AND activity_id = :activityId", idParam)

        if (file.heartRate.isNotEmpty()) {
            jdbc.batchUpdate(
                """
                INSERT INTO activity_heart_rate_sample (user_id, activity_id, ts, bpm)
                VALUES (:userId, :activityId, :ts, :bpm)
                ON CONFLICT (user_id,activity_id, ts) DO UPDATE SET bpm = EXCLUDED.bpm
                """.trimIndent(),
                file.heartRate.map {
                    MapSqlParameterSource()
                        .addValue("userId", userId.value)
                        .addValue("activityId", file.activityId)
                        .addValue("ts", it.timestamp.toUtc())
                        .addValue("bpm", it.bpm)
                }.toTypedArray(),
            )
        }

        storeRoute(userId, file.activityId, file.route)

        jdbc.update(
            """
            UPDATE activity SET
                -- A file that was given up on had its sets closed too (NONE); a retry that works opens them again (ADR 0048 R38).
                strength_status = CASE WHEN file_status = 'FAILED' THEN 'PENDING' ELSE strength_status END,
                file_status = 'DONE',
                file_synced_at = :syncedAt,
                file_error = NULL
            WHERE user_id = :userId AND activity_id = :activityId
            """.trimIndent(),
            MapSqlParameterSource().addValue("userId", userId.value).addValue("activityId", file.activityId).addValue("syncedAt", syncedAt),
        )
    }

    override fun pendingRouteIds(userId: UserId, limit: Int): List<Long> = jdbc.queryForList(
        """
        SELECT activity_id FROM activity
        WHERE user_id = :userId AND route_status = 'PENDING' AND file_status = 'DONE'
          AND EXISTS (SELECT 1 FROM activity_file f WHERE f.user_id = :userId AND f.activity_id = activity.activity_id)
        ORDER BY start_time DESC NULLS LAST, activity_id DESC
        LIMIT :limit
        """.trimIndent(),
        mapOf("userId" to userId.value, "limit" to limit),
        Long::class.javaObjectType,
    ).map { checkNotNull(it) }

    override fun fitBytes(userId: UserId, activityId: Long): ByteArray? = jdbc.query(
        "SELECT fit FROM activity_file WHERE user_id = :userId AND activity_id = :id",
        mapOf("userId" to userId.value, "id" to activityId),
    ) { rs, _ -> rs.getBytes("fit") }.firstOrNull()

    @Transactional
    override fun saveRoute(userId: UserId, activityId: Long, points: List<RoutePoint>) = storeRoute(userId, activityId, points)

    @Transactional
    override fun markRoute(userId: UserId, activityId: Long, status: RouteStatus) {
        require(status == RouteStatus.NONE || status == RouteStatus.FAILED) { "markRoute is for NONE and FAILED" }
        replaceRoute(userId, activityId, emptyList(), status)
    }

    /**
     * ADR 0046 section 2.4, the nightly pass: cuts the stored route of [activityId] once. Only a route that is `DONE` and not yet `route_trimmed` (read again
     * under the row's lock, so a route the backfill stored cut a moment ago is left alone). Returns whether it cut. Not on [RouteBackfillRepository]:
     * it is the retention job's, the sync never calls it.
     */
    @Transactional
    fun trimStoredRoute(userId: UserId, activityId: Long): Boolean {
        val params = mapOf("userId" to userId.value, "activityId" to activityId)
        // The settings row first and the activity second, the order of the switch-off ([JdbcOwnRoutes]): the two never wait on each other in a circle.
        // Routes off (or no row): the route is not ours to touch; the switch-off deletes its points.
        if (!routesOn(userId)) return false
        val due = jdbc.queryForList(
            "SELECT activity_id FROM activity WHERE user_id = :userId AND activity_id = :activityId " +
                "AND route_status = 'DONE' AND NOT route_trimmed FOR UPDATE",
            params,
            Long::class.javaObjectType,
        ).isNotEmpty()
        if (!due) return false
        val points = jdbc.query(
            "SELECT ts, lat, lon, bpm, speed_mps FROM activity_route_point WHERE user_id = :userId AND activity_id = :activityId ORDER BY seq",
            params,
        ) { rs, _ ->
            RoutePoint(
                checkNotNull(rs.instantOrNull("ts")), rs.getDouble("lat"), rs.getDouble("lon"), rs.intOrNull("bpm"),
                rs.getFloat("speed_mps").takeUnless { rs.wasNull() }?.toDouble(),
            )
        }
        // These points were thinned out (a hop of 20 s hides a wrong first fix): the first two and the last two all count as the door.
        replaceRoute(userId, activityId, RouteTrim.trim(points, doubtfulEnds = true), RouteStatus.NONE, trimmed = true)
        return true
    }

    /**
     * ADR 0046 section 2.4, the nightly pass for a stored route whose FIT file is still there: the retention job decoded that file OUTSIDE any transaction
     * (the decoder cuts the full track and thins it as a new route), and this stores [points] in place of the stored ones. The same lock order as
     * [trimStoredRoute]; the route must still be `DONE` and not `route_trimmed` under the row's lock (a backfill or an earlier night may have been faster),
     * and the person's routes must still be on. Returns whether it stored.
     */
    @Transactional
    fun storeRouteCutFromFile(userId: UserId, activityId: Long, points: List<RoutePoint>): Boolean {
        if (!routesOn(userId)) return false
        val due = jdbc.queryForList(
            "SELECT activity_id FROM activity WHERE user_id = :userId AND activity_id = :activityId " +
                "AND route_status = 'DONE' AND NOT route_trimmed FOR UPDATE",
            mapOf("userId" to userId.value, "activityId" to activityId),
            Long::class.javaObjectType,
        ).isNotEmpty()
        if (!due) return false
        replaceRoute(userId, activityId, points, RouteStatus.NONE, trimmed = true)
        return true
    }

    /** The person's switch, read `FOR SHARE`: a switch-off in flight holds the row until it commits. No row means off. */
    private fun routesOn(userId: UserId): Boolean = jdbc.queryForList(
        "SELECT routes FROM route_settings WHERE user_id = :userId FOR SHARE",
        mapOf("userId" to userId.value),
        Boolean::class.javaObjectType,
    ).firstOrNull() == true

    /**
     * ADR 0046 section 2.3: a person whose routes are off (no `route_settings` row, or `routes = false`) gets no points and status OFF, whatever was
     * decoded. The setting is read `FOR SHARE`: a switch-off that runs at the same moment holds the row until it commits, so a route is never stored
     * after the person turned them off (the switch-off deletes the points in its own transaction, after taking that row).
     */
    private fun storeRoute(userId: UserId, activityId: Long, points: List<RoutePoint>) {
        // [points] come from the route decoder, which has cut them (ADR 0046 section 2.4) before it thinned them: they are stored as they are, flagged cut.
        if (routesOn(userId)) replaceRoute(userId, activityId, points, RouteStatus.NONE, trimmed = true)
        else replaceRoute(userId, activityId, emptyList(), RouteStatus.OFF)
    }

    /**
     * Delete + insert of the points and the route status, called inside the caller's transaction. [trimmed] is what `activity.route_trimmed` becomes:
     * the points given are already cut (by the decoder, or by [trimStoredRoute]).
     */
    private fun replaceRoute(
        userId: UserId,
        activityId: Long,
        points: List<RoutePoint>,
        emptyStatus: RouteStatus = RouteStatus.NONE,
        trimmed: Boolean = false,
    ) {
        jdbc.update(
            "DELETE FROM activity_route_point WHERE user_id = :userId AND activity_id = :activityId",
            mapOf("userId" to userId.value, "activityId" to activityId),
        )
        val usable = points.size >= 2
        if (usable) {
            jdbc.batchUpdate(
                """
                INSERT INTO activity_route_point (user_id, activity_id, seq, ts, lat, lon, bpm, speed_mps)
                VALUES (:userId, :activityId, :seq, :ts, :lat, :lon, :bpm, :speed)
                """.trimIndent(),
                points.mapIndexed { i, p ->
                    MapSqlParameterSource()
                        .addValue("userId", userId.value)
                        .addValue("activityId", activityId)
                        .addValue("seq", i)
                        .addValue("ts", p.timestamp.toUtc())
                        .addValue("lat", p.lat)
                        .addValue("lon", p.lon)
                        .addValue("bpm", p.bpm)
                        .addValue("speed", p.speedMps)
                }.toTypedArray(),
            )
        }
        jdbc.update(
            "UPDATE activity SET route_status = :status, route_trimmed = :trimmed WHERE user_id = :userId AND activity_id = :activityId",
            mapOf(
                "userId" to userId.value, "activityId" to activityId, "status" to (if (usable) RouteStatus.DONE else emptyStatus).name,
                "trimmed" to trimmed,
            ),
        )
    }

    override fun markFileUnavailable(userId: UserId, activityId: Long, reason: String) {
        jdbc.update(
            """
            UPDATE activity SET
                file_status = 'UNAVAILABLE',
                route_status = 'NONE',
                strength_status = 'NONE',
                file_error = :reason,
                file_synced_at = :syncedAt
            WHERE user_id = :userId AND activity_id = :activityId
            """.trimIndent(),
            MapSqlParameterSource()
                .addValue("userId", userId.value)
                .addValue("activityId", activityId)
                .addValue("reason", reason)
                .addValue("syncedAt", now()),
        )
    }

    override fun recordFileFailure(userId: UserId, activityId: Long, reason: String, maxAttempts: Int) {
        // In SET expressions the right-hand side sees the OLD row, so file_attempts + 1 is the new count.
        jdbc.update(
            """
            UPDATE activity SET
                file_attempts = file_attempts + 1,
                file_error = :reason,
                file_failed_at = :failedAt,
                file_status = CASE WHEN file_attempts + 1 >= :maxAttempts THEN 'FAILED' ELSE 'PENDING' END,
                route_status = CASE WHEN file_attempts + 1 >= :maxAttempts THEN 'NONE' ELSE route_status END,
                strength_status = CASE WHEN file_attempts + 1 >= :maxAttempts THEN 'NONE' ELSE strength_status END
            WHERE user_id = :userId AND activity_id = :activityId
            """.trimIndent(),
            mapOf("userId" to userId.value, "activityId" to activityId, "reason" to reason, "maxAttempts" to maxAttempts, "failedAt" to now()),
        )
    }

    /** Postgres array literal, e.g. `{1.0,NULL,3.5}`; cast to `double precision[]` in SQL. */
    private fun toPgArrayLiteral(values: List<Double?>): String =
        values.joinToString(prefix = "{", postfix = "}", separator = ",") { it?.toString() ?: "NULL" }
}
