package dev.opencoach.app.persistence

import dev.opencoach.app.scheduling.GarminRetentionPlan
import dev.opencoach.app.scheduling.GarminRetentionResult
import dev.opencoach.app.scheduling.GarminRetentionStore
import dev.opencoach.core.model.UserId
import dev.opencoach.core.sync.port.RouteDecoder
import org.slf4j.LoggerFactory
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant

/**
 * ADR 0046 section 2.1 and 2.2: clears the raw JSON (to NULL, never `{}`) of old rows and deletes the FIT files whose decoders are finished. Every
 * statement names `user_id` itself (ADR 0019); the table and column names come from the two private lists below, never from a request. A batch is one
 * transaction (200 rows), so a long history never holds one long lock; one person loses at most `plan.maxRows` rows a night. A statement only touches
 * `raw IS NOT NULL` rows, so a second run finds nothing. Nothing here logs a row.
 *
 * A file goes only when its activity is `file_status = 'DONE'` and neither decoder is `PENDING` (so a file that is waiting for, or being decoded by,
 * `RouteBackfill` or `StrengthBackfill` stays), and every status of the activity stays as it is. A file also stays while its route is `DONE` and
 * not yet cut (`route_trimmed`): the night cuts the route from the file first, and the file may go after that (ADR 0046 section 2.4).
 */
@Repository
class JdbcGarminRetention(
    private val jdbc: NamedParameterJdbcTemplate,
    manager: PlatformTransactionManager,
    private val activities: JdbcActivityRepository,
    private val decoder: RouteDecoder,
) : GarminRetentionStore {

    private val tx = TransactionTemplate(manager)

    /** What one run has done so far: the rows left of the night's budget, the counts, and the parts (a table, the files) that failed. */
    private class Tally(var left: Int) {
        var files = 0
        var raw = 0
        var failed = 0
    }

    /** What [cutFromFiles] did: the routes it cut, and the ids whose file did not decode (those are cut from their stored points instead, in the same night). */
    private class FileCuts {
        var cut = 0
        val undecodable = mutableSetOf<Long>()
    }

    override fun purge(userId: Long, plan: GarminRetentionPlan): GarminRetentionResult {
        val tally = Tally(plan.maxRows)

        // ADR 0046 section 2.4: the rewrites come BEFORE any file goes. A route is cut from its FIT file (the full track) while that is there, and only
        // after that may the file be deleted; a file that does not decode, or none, leaves the cut of the stored points. Each has a budget of its own
        // (the rows below are cleared, these are rewritten) and counts its failures with the rest.
        val rewrites = Tally(plan.maxRows)
        val stripped = stripLocations(userId, plan, rewrites)
        val fromFiles = cutFromFiles(userId, plan, rewrites)
        val trimmed = fromFiles.cut + trimRoutes(userId, plan, rewrites, fromFiles.undecodable)

        // ADR 0046 section 2.3: the file of a person whose routes are off goes the first night after its other decoder is done, whatever the settings say
        // and whatever the route status is (OFF, but also NONE and FAILED).
        tally.files += part(plan, tally) { limit -> deleteOffFiles(userId, limit) }
        plan.fitFileBefore?.let { before ->
            tally.files += part(plan, tally) { limit -> jdbc.update(DELETE_FINISHED_FILES, params(userId, limit).addBefore(before)) }
        }
        plan.failedFitFileBefore?.let { before ->
            tally.files += part(plan, tally) { limit -> jdbc.update(DELETE_FAILED_FILES, params(userId, limit).addBefore(before)) }
        }
        val dateBefore = plan.rawBeforeDate
        val instantBefore = plan.rawBefore
        if (dateBefore != null && instantBefore != null) {
            for (table in BY_CALENDAR_DATE) {
                tally.raw += part(plan, tally) { limit ->
                    jdbc.update(
                        "UPDATE $table SET raw = NULL WHERE user_id = :userId AND ctid IN " +
                            "(SELECT ctid FROM $table WHERE user_id = :userId AND raw IS NOT NULL AND calendar_date < :before LIMIT :limit)",
                        mapOf("userId" to userId, "before" to dateBefore, "limit" to limit),
                    )
                }
            }
            for (table in BY_SYNCED_AT) {
                tally.raw += part(plan, tally) { limit ->
                    jdbc.update(
                        "UPDATE $table SET raw = NULL WHERE user_id = :userId AND ctid IN " +
                            "(SELECT ctid FROM $table WHERE user_id = :userId AND raw IS NOT NULL AND synced_at < :before LIMIT :limit)",
                        mapOf("userId" to userId, "before" to instantBefore.toUtc(), "limit" to limit),
                    )
                }
            }
            tally.raw += part(plan, tally) { limit ->
                jdbc.update(CLEAR_ACTIVITY_RAW, mapOf("userId" to userId, "before" to instantBefore.toUtc(), "limit" to limit))
            }
        }
        return GarminRetentionResult(tally.raw, tally.files, tally.failed + rewrites.failed, stripped, trimmed)
    }

    /** The file delete of a person whose routes are off; the setting is read `FOR SHARE` first, so a switch-on in flight (it holds the row) finishes before the delete. */
    private fun deleteOffFiles(userId: Long, limit: Int): Int {
        val on = jdbc.queryForList(
            "SELECT routes FROM route_settings WHERE user_id = :userId FOR SHARE", mapOf("userId" to userId), Boolean::class.javaObjectType,
        ).firstOrNull() == true
        return if (on) 0 else jdbc.update(DELETE_OFF_FILES, params(userId, limit))
    }

    /**
     * ADR 0046 section 2.3: takes the location keys out of the stored JSON of activities that still have one, with the function the writer uses. The rows are
     * found by a key name in the text and walked by `activity_id` (a row that only looks like it has one is left as it is and not met again this night).
     * One activity is one transaction with its row locked, so a detail saved at the same moment is not overwritten with the old text, and one row that
     * fails is counted and the walk goes on with the next one (it is tried again the next night).
     */
    private fun stripLocations(userId: Long, plan: GarminRetentionPlan, tally: Tally): Int {
        var changed = 0
        var after = Long.MIN_VALUE
        while (tally.left > 0) {
            val limit = minOf(plan.batchSize, tally.left)
            val ids = try {
                jdbc.queryForList(
                    SELECT_LOCATION_IDS, mapOf("userId" to userId, "after" to after, "limit" to limit), Long::class.javaObjectType,
                ).map { checkNotNull(it) }
            } catch (e: RuntimeException) {
                tally.failed++
                log.warn("Garmin data retention: looking for locations failed ({})", e.javaClass.simpleName)
                break
            }
            for (id in ids) {
                try {
                    if (checkNotNull(tx.execute { stripOne(userId, id) })) {
                        changed++
                        tally.left--
                    }
                } catch (e: RuntimeException) {
                    tally.failed++
                    log.warn("Garmin data retention: taking the locations out of activity {} failed ({})", id, e.javaClass.simpleName)
                }
            }
            if (ids.size < limit) break
            after = ids.last()
        }
        return changed
    }

    private fun stripOne(userId: Long, id: Long): Boolean {
        val params = mapOf("userId" to userId, "id" to id)
        val row = jdbc.query(SELECT_ONE_LOCKED, params) { rs, _ -> rs.getString("summary_raw") to rs.getString("detail_raw") }.firstOrNull() ?: return false
        val summary = row.first?.let(LocationKeys::strip)
        val detail = row.second?.let(LocationKeys::strip)
        if (summary == row.first && detail == row.second) return false
        jdbc.update(
            "UPDATE activity SET summary_raw = CAST(:summary AS jsonb), detail_raw = CAST(:detail AS jsonb) WHERE user_id = :userId AND activity_id = :id",
            params + mapOf("summary" to summary, "detail" to detail),
        )
        return true
    }

    /**
     * ADR 0046 section 2.4: a stored route that was stored whole and whose FIT file is still there is cut FROM THE FILE: the file is read and decoded
     * outside any transaction (the decoder cuts the full track, then thins it as a new route), and [JdbcActivityRepository.storeRouteCutFromFile] stores it
     * under the locks (settings row, activity row), where `DONE` and not `route_trimmed` are checked again. This is the only way a wrong first fix on a
     * thinned route is found for sure. Decoding costs more than an update, so at most `plan.routeFileCuts` files a person a night; the rest wait (their
     * file is kept, see [FINISHED]). A file that does not decode is not failed here: its id goes to [FileCuts.undecodable] and [trimRoutes] cuts the stored
     * points. A person whose routes are off has no points to cut.
     */
    private fun cutFromFiles(userId: Long, plan: GarminRetentionPlan, tally: Tally): FileCuts {
        val result = FileCuts()
        if (!routesOn(userId)) return result
        var attempts = plan.routeFileCuts
        var after = Long.MIN_VALUE
        while (tally.left > 0 && attempts > 0 && !Thread.currentThread().isInterrupted) {
            val limit = minOf(plan.batchSize, tally.left, attempts)
            val ids = try {
                jdbc.queryForList(
                    SELECT_CUT_FROM_FILE_IDS, mapOf("userId" to userId, "after" to after, "limit" to limit), Long::class.javaObjectType,
                ).map { checkNotNull(it) }
            } catch (e: RuntimeException) {
                tally.failed++
                log.warn("Garmin data retention: looking for routes to cut from their file failed ({})", e.javaClass.simpleName)
                break
            }
            for (id in ids) {
                if (Thread.currentThread().isInterrupted) break
                attempts--
                try {
                    // The file went since the query: the route is cut from its points below (no file).
                    val fit = activities.fitBytes(UserId(userId), id) ?: continue
                    val points = try {
                        decoder.decode(fit)
                    } catch (e: InterruptedException) {
                        throw e
                    } catch (e: Exception) {
                        result.undecodable += id
                        log.warn("Garmin data retention: the file of activity {} does not decode ({}), its route is cut from the stored points", id, e::class.simpleName)
                        continue
                    }
                    if (checkNotNull(tx.execute { activities.storeRouteCutFromFile(UserId(userId), id, points) })) {
                        result.cut++
                        tally.left--
                    }
                } catch (e: RuntimeException) {
                    tally.failed++
                    log.warn("Garmin data retention: cutting the route of activity {} from its file failed ({})", id, e.javaClass.simpleName)
                }
            }
            if (ids.size < limit) break
            after = ids.last()
        }
        return result
    }

    private fun routesOn(userId: Long): Boolean = jdbc.queryForList(
        "SELECT routes FROM route_settings WHERE user_id = :userId", mapOf("userId" to userId), Boolean::class.javaObjectType,
    ).firstOrNull() == true

    /**
     * ADR 0046 section 2.4: cuts the stored points of the routes that were stored whole and have NO file (or whose file did not decode, [undecodable]), with
     * the first two and the last two points as the door; one activity to a transaction, walked by `activity_id`. A route whose file is still there is
     * left to [cutFromFiles] (when the night's cap of decodes ran out it waits for the next night, and its file stays). A route that fails is
     * counted and the walk goes on with the next one (it is tried again the next night), so one bad route never keeps the later ones uncut.
     */
    private fun trimRoutes(userId: Long, plan: GarminRetentionPlan, tally: Tally, undecodable: Set<Long>): Int {
        var trimmed = 0
        var after = Long.MIN_VALUE
        while (tally.left > 0) {
            val limit = minOf(plan.batchSize, tally.left)
            val ids = try {
                val named = mapOf("userId" to userId, "after" to after, "limit" to limit, "undecodable" to undecodable)
                jdbc.queryForList(
                    "SELECT activity_id FROM activity WHERE user_id = :userId AND route_status = 'DONE' AND NOT route_trimmed AND activity_id > :after " +
                        "AND (NOT EXISTS (SELECT 1 FROM activity_file f WHERE f.user_id = :userId AND f.activity_id = activity.activity_id)" +
                        (if (undecodable.isEmpty()) ")" else " OR activity_id IN (:undecodable))") +
                        " ORDER BY activity_id LIMIT :limit",
                    named,
                    Long::class.javaObjectType,
                ).map { checkNotNull(it) }
            } catch (e: RuntimeException) {
                tally.failed++
                log.warn("Garmin data retention: looking for routes to cut failed ({})", e.javaClass.simpleName)
                break
            }
            for (id in ids) {
                try {
                    if (checkNotNull(tx.execute { activities.trimStoredRoute(UserId(userId), id) })) {
                        trimmed++
                        tally.left--
                    }
                } catch (e: RuntimeException) {
                    tally.failed++
                    log.warn("Garmin data retention: cutting the route of activity {} failed ({})", id, e.javaClass.simpleName)
                }
            }
            if (ids.size < limit) break
            after = ids.last()
        }
        return trimmed
    }

    /**
     * Runs [statement] one transaction at a time, with at most `batchSize` rows each, until a batch is not full (nothing left) or the budget is used.
     * A batch that fails ends only this part: what earlier batches did is committed and counted, [Tally.failed] says one part failed (the next night
     * tries it again), and the other parts still run.
     */
    private fun part(plan: GarminRetentionPlan, tally: Tally, statement: (Int) -> Int): Int {
        var done = 0
        try {
            while (tally.left > 0) {
                val limit = minOf(plan.batchSize, tally.left)
                val n = checkNotNull(tx.execute { statement(limit) })
                done += n
                tally.left -= n
                if (n < limit) break
            }
        } catch (e: RuntimeException) {
            tally.failed++
            log.warn("Garmin data retention: one part failed ({})", e.javaClass.simpleName)
        }
        return done
    }

    private fun params(userId: Long, limit: Int) = MapSqlParameterSource()
        .addValue("userId", userId)
        .addValue("limit", limit)

    private fun MapSqlParameterSource.addBefore(before: Instant) = addValue("before", before.toUtc())

    private companion object {
        val log = LoggerFactory.getLogger(JdbcGarminRetention::class.java)

        /** The tables of ADR 0046 section 2.2 that are dated by `calendar_date`. */
        val BY_CALENDAR_DATE = listOf(
            "daily_summary", "sleep", "hrv", "body_battery", "stress", "vo2_max", "daily_heart_rate", "fitness_age",
            "weight_entry", "garmin_food_day", "food_entry",
        )

        /** `heart_rate_zones` and `weight_goal` have no day: `synced_at`. */
        val BY_SYNCED_AT = listOf("heart_rate_zones", "weight_goal")

        /**
         * A file goes only when no decoder waits for it and its route is not `DONE` and uncut: such a route is cut from this file first (ADR 0046 section
         * 2.4), whatever the age of the file, and a file the night's cap of decodes left over stays for the next night.
         */
        const val FINISHED =
            "a.file_status = 'DONE' AND a.route_status <> 'PENDING' AND a.strength_status <> 'PENDING' AND NOT (a.route_status = 'DONE' AND NOT a.route_trimmed)"

        /** The routes [cutFromFiles] walks: stored whole, with a file, oldest id first. */
        const val SELECT_CUT_FROM_FILE_IDS =
            "SELECT a.activity_id FROM activity a WHERE a.user_id = :userId AND a.route_status = 'DONE' AND NOT a.route_trimmed " +
                "AND a.activity_id > :after AND EXISTS (SELECT 1 FROM activity_file f WHERE f.user_id = :userId AND f.activity_id = a.activity_id) " +
                "ORDER BY a.activity_id LIMIT :limit"

        /**
         * `FOR UPDATE OF a` in the three file deletes: turning routes on sets `OFF` to `PENDING` ([JdbcOwnRoutes]) under the same row lock, so a file is
         * never deleted by a run that read `OFF` just before the person turned routes on (the lock waits, and the condition is checked again on the new row).
         */
        const val DELETE_FINISHED_FILES =
            "DELETE FROM activity_file WHERE user_id = :userId AND ctid IN (" +
                "SELECT f.ctid FROM activity_file f JOIN activity a ON a.user_id = f.user_id AND a.activity_id = f.activity_id " +
                "WHERE f.user_id = :userId AND a.user_id = :userId AND $FINISHED " +
                "AND a.route_status <> 'FAILED' AND a.strength_status <> 'FAILED' AND f.stored_at < :before LIMIT :limit FOR UPDATE OF a)"

        const val DELETE_FAILED_FILES =
            "DELETE FROM activity_file WHERE user_id = :userId AND ctid IN (" +
                "SELECT f.ctid FROM activity_file f JOIN activity a ON a.user_id = f.user_id AND a.activity_id = f.activity_id " +
                "WHERE f.user_id = :userId AND a.user_id = :userId AND $FINISHED " +
                "AND (a.route_status = 'FAILED' OR a.strength_status = 'FAILED') AND f.stored_at < :before LIMIT :limit FOR UPDATE OF a)"

        /**
         * Routes off ([deleteOffFiles] checks the person's setting first): the file goes whatever the route status is (OFF, NONE, FAILED), when the
         * strength decoder is not waiting for it, with no age (ADR 0046 section 2.3).
         */
        const val DELETE_OFF_FILES =
            "DELETE FROM activity_file WHERE user_id = :userId AND ctid IN (" +
                "SELECT f.ctid FROM activity_file f JOIN activity a ON a.user_id = f.user_id AND a.activity_id = f.activity_id " +
                "WHERE f.user_id = :userId AND a.user_id = :userId AND a.file_status = 'DONE' " +
                "AND a.strength_status <> 'PENDING' AND a.route_status <> 'PENDING' LIMIT :limit FOR UPDATE OF a)"

        const val SELECT_LOCATION_IDS =
            "SELECT activity_id FROM activity WHERE user_id = :userId AND activity_id > :after AND (" +
                "summary_raw::text ~* '\"[^\"]*(latitude|longitude)[^\"]*\"\\s*:|\"locationName\"\\s*:' " +
                "OR detail_raw::text ~* '\"[^\"]*(latitude|longitude)[^\"]*\"\\s*:|\"locationName\"\\s*:') " +
                "ORDER BY activity_id LIMIT :limit"

        /** One activity's two documents, locked: a detail saved at the same moment waits, and is not overwritten with the old text. */
        const val SELECT_ONE_LOCKED =
            "SELECT summary_raw::text AS summary_raw, detail_raw::text AS detail_raw FROM activity " +
                "WHERE user_id = :userId AND activity_id = :id FOR UPDATE"

        /** By `start_time`, else `first_synced_at`; a row with neither is not touched. The status columns stay. */
        const val CLEAR_ACTIVITY_RAW =
            "UPDATE activity SET summary_raw = NULL, detail_raw = NULL WHERE user_id = :userId AND ctid IN (" +
                "SELECT ctid FROM activity WHERE user_id = :userId AND (summary_raw IS NOT NULL OR detail_raw IS NOT NULL) " +
                "AND COALESCE(start_time, first_synced_at) < :before LIMIT :limit)"
    }
}
