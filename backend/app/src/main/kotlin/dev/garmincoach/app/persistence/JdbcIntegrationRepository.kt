package dev.garmincoach.app.persistence

import dev.garmincoach.app.integrations.FeedKind
import dev.garmincoach.app.integrations.FeedRow
import dev.garmincoach.app.integrations.LinkStatus
import dev.garmincoach.app.integrations.MealieRow
import dev.garmincoach.app.integrations.RecipeRow
import dev.garmincoach.app.integrations.SealedSecret
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.planner.PlannedKind
import dev.garmincoach.core.port.BusyInterval
import dev.garmincoach.core.port.CalendarBusyQueries
import dev.garmincoach.core.port.MealieRecipe
import dev.garmincoach.core.port.MealieRecipeQueries
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.sql.ResultSet
import java.time.Instant
import java.util.UUID

/** Result of [JdbcIntegrationRepository.addFeed]. */
sealed interface AddFeedResult {
    data class Added(val id: Long) : AddFeedResult
    data object TooMany : AddFeedResult
}

/** Result of [JdbcIntegrationRepository.pushDevice]. */
sealed interface PushDeviceResult {
    data class Pushed(val feed: FeedRow) : PushDeviceResult
    data object TooMany : PushDeviceResult
    data object Removed : PushDeviceResult
}

/**
 * The integration tables of V15 (ADR 0021 sections 6 and 8). Every statement names `user_id` itself (ADR 0019); the
 * ciphertext is stored and returned as bytes, a plaintext secret never passes through here.
 */
@Repository
class JdbcIntegrationRepository(private val jdbc: NamedParameterJdbcTemplate) : CalendarBusyQueries, MealieRecipeQueries {

    // ---------------------------------------------------------------------------------------------------- secrets

    fun secret(userId: UserId, ref: String): SealedSecret? = jdbc.query(
        "SELECT nonce, ciphertext FROM integration_secret WHERE user_id = :userId AND ref = :ref",
        mapOf("userId" to userId.value, "ref" to ref),
    ) { rs, _ -> SealedSecret(rs.getBytes("nonce"), rs.getBytes("ciphertext")) }.firstOrNull()

    private fun insertSecret(userId: UserId, ref: String, kind: String, sealed: SealedSecret, now: Instant) {
        jdbc.update(
            "INSERT INTO integration_secret (user_id, ref, kind, nonce, ciphertext, created_at) VALUES (:userId, :ref, :kind, :nonce, :ciphertext, :now)",
            mapOf(
                "userId" to userId.value, "ref" to ref, "kind" to kind, "nonce" to sealed.nonce,
                "ciphertext" to sealed.ciphertext, "now" to now.toUtc(),
            ),
        )
    }

    // ------------------------------------------------------------------------------------------------------ feeds

    fun feeds(userId: UserId): List<FeedRow> = jdbc.query(
        "SELECT id, label, secret_ref, status, error_code, last_fetched_at, kind, install_id FROM calendar_feed WHERE user_id = :userId ORDER BY id",
        mapOf("userId" to userId.value),
    ) { rs, _ -> feed(rs) }

    fun feed(userId: UserId, id: Long): FeedRow? = jdbc.query(
        "SELECT id, label, secret_ref, status, error_code, last_fetched_at, kind, install_id FROM calendar_feed WHERE user_id = :userId AND id = :id",
        mapOf("userId" to userId.value, "id" to id),
    ) { rs, _ -> feed(rs) }.firstOrNull()

    private fun feed(rs: ResultSet) = FeedRow(
        id = rs.getLong("id"),
        label = rs.getString("label"),
        secretRef = rs.getString("secret_ref"),
        status = LinkStatus.valueOf(rs.getString("status")),
        errorCode = rs.getString("error_code"),
        lastFetchedAt = rs.instantOrNull("last_fetched_at"),
        kind = FeedKind.valueOf(rs.getString("kind")),
        installId = rs.getObject("install_id", UUID::class.java),
    )

    /**
     * ADR 0023 section 5, in one transaction: creates or updates the DEVICE source [installId] (at most [maxDevices] per
     * user, serialised per user), replaces its intervals overlapping `[rangeStart, rangeEnd)` by [intervals] and records
     * the push (status OK, no error, `last_fetched_at` = [now]). Any failure rolls all of it back.
     */
    @Transactional
    fun pushDevice(
        userId: UserId, installId: UUID, label: String, rangeStart: Instant, rangeEnd: Instant,
        intervals: List<BusyInterval>, maxDevices: Int, now: Instant,
    ): PushDeviceResult {
        lockDevices(userId)
        if (isDeviceRemoved(userId, installId)) return PushDeviceResult.Removed
        val known = jdbc.queryForList(
            "SELECT id FROM calendar_feed WHERE user_id = :userId AND install_id = :installId",
            mapOf("userId" to userId.value, "installId" to installId), Long::class.java,
        ).firstOrNull()
        val feedId = if (known != null) {
            jdbc.update(
                "UPDATE calendar_feed SET label = :label, status = 'OK', error_code = NULL, last_fetched_at = :now WHERE user_id = :userId AND id = :id",
                mapOf("userId" to userId.value, "id" to known, "label" to label, "now" to now.toUtc()),
            )
            known
        } else {
            val count = jdbc.queryForObject(
                "SELECT count(*) FROM calendar_feed WHERE user_id = :userId AND kind = 'DEVICE'", mapOf("userId" to userId.value), Int::class.java,
            ) ?: 0
            if (count >= maxDevices) return PushDeviceResult.TooMany
            checkNotNull(
                jdbc.queryForObject(
                    """
                    INSERT INTO calendar_feed (user_id, label, secret_ref, kind, install_id, status, last_fetched_at, created_at)
                    VALUES (:userId, :label, NULL, 'DEVICE', :installId, 'OK', :now, :now) RETURNING id
                    """.trimIndent(),
                    mapOf("userId" to userId.value, "label" to label, "installId" to installId, "now" to now.toUtc()),
                    Long::class.java,
                ),
            )
        }
        jdbc.update(
            // the window's overlap is replaced; ADR 0023 R3: intervals that ended 14+ days before the window are pruned
            "DELETE FROM calendar_busy WHERE user_id = :userId AND feed_id = :id " +
                "AND ((starts_at < :to AND ends_at > :from) OR ends_at <= :prune)",
            mapOf(
                "userId" to userId.value, "id" to feedId, "from" to rangeStart.toUtc(), "to" to rangeEnd.toUtc(),
                "prune" to rangeStart.minus(java.time.Duration.ofDays(DEVICE_KEEP_DAYS)).toUtc(),
            ),
        )
        insertBusy(userId, feedId, intervals)
        return PushDeviceResult.Pushed(checkNotNull(feed(userId, feedId)))
    }

    /** Serialises pushes and removals of a user's device sources (the limit, and "removed stays removed"). */
    private fun lockDevices(userId: UserId) {
        jdbc.queryForList("SELECT pg_advisory_xact_lock(:lock)", mapOf("lock" to LOCK_DEVICES_BASE + userId.value))
    }

    /** True when the user removed the device source with this install id (ADR 0023 R1). */
    fun isDeviceRemoved(userId: UserId, installId: UUID): Boolean = jdbc.queryForObject(
        "SELECT EXISTS (SELECT 1 FROM calendar_device_removed WHERE user_id = :userId AND install_id = :installId)",
        mapOf("userId" to userId.value, "installId" to installId), Boolean::class.java,
    ) ?: false

    private fun insertBusy(userId: UserId, feedId: Long, intervals: List<BusyInterval>) {
        if (intervals.isEmpty()) return
        jdbc.batchUpdate(
            "INSERT INTO calendar_busy (user_id, feed_id, starts_at, ends_at, all_day, sport) VALUES (:userId, :feedId, :start, :end, :allDay, :sport) " +
                "ON CONFLICT (user_id, feed_id, starts_at, ends_at) DO UPDATE SET sport = COALESCE(EXCLUDED.sport, calendar_busy.sport)",
            intervals.map {
                MapSqlParameterSource()
                    .addValue("userId", userId.value).addValue("feedId", feedId)
                    .addValue("start", it.start.toUtc()).addValue("end", it.end.toUtc()).addValue("allDay", it.allDay).addValue("sport", it.sport?.name)
            }.toTypedArray(),
        )
    }

    /** The secret and the feed in one transaction; at most [maxFeeds] feeds per user (serialised per user). */
    @Transactional
    fun addFeed(userId: UserId, label: String, ref: String, sealed: SealedSecret, maxFeeds: Int, now: Instant): AddFeedResult {
        jdbc.queryForList("SELECT pg_advisory_xact_lock(:lock)", mapOf("lock" to LOCK_FEEDS_BASE + userId.value))
        val count = jdbc.queryForObject("SELECT count(*) FROM calendar_feed WHERE user_id = :userId AND kind = 'ICS'", mapOf("userId" to userId.value), Int::class.java) ?: 0
        if (count >= maxFeeds) return AddFeedResult.TooMany
        insertSecret(userId, ref, "CALENDAR_FEED", sealed, now)
        val id = jdbc.queryForObject(
            "INSERT INTO calendar_feed (user_id, label, secret_ref, status, created_at) VALUES (:userId, :label, :ref, 'PENDING', :now) RETURNING id",
            mapOf("userId" to userId.value, "label" to label, "ref" to ref, "now" to now.toUtc()),
            Long::class.java,
        )
        return AddFeedResult.Added(checkNotNull(id))
    }

    /** Deletes the feed, its busy intervals (cascade) and its secret. False when the user has no such feed. */
    @Transactional
    fun deleteFeed(userId: UserId, id: Long, now: Instant): Boolean {
        lockDevices(userId)
        val feed = feed(userId, id) ?: return false
        jdbc.update("DELETE FROM calendar_feed WHERE user_id = :userId AND id = :id", mapOf("userId" to userId.value, "id" to id))
        // ADR 0023 R1: a removed device stays removed; a later push with this install id is refused.
        feed.installId?.let {
            jdbc.update(
                "INSERT INTO calendar_device_removed (user_id, install_id, removed_at) VALUES (:userId, :installId, :now) ON CONFLICT (user_id, install_id) DO NOTHING",
                mapOf("userId" to userId.value, "installId" to it, "now" to now.toUtc()),
            )
        }
        feed.secretRef?.let { ref ->
            jdbc.update("DELETE FROM integration_secret WHERE user_id = :userId AND ref = :ref", mapOf("userId" to userId.value, "ref" to ref))
        }
        return true
    }

    /** A good fetch: the feed's intervals are replaced by [intervals] (title-free), status OK. False when the feed is gone. */
    @Transactional
    fun replaceBusy(userId: UserId, feedId: Long, intervals: List<BusyInterval>, fetchedAt: Instant): Boolean {
        val updated = jdbc.update(
            "UPDATE calendar_feed SET status = 'OK', error_code = NULL, last_fetched_at = :now WHERE user_id = :userId AND id = :id",
            mapOf("userId" to userId.value, "id" to feedId, "now" to fetchedAt.toUtc()),
        )
        if (updated == 0) return false
        jdbc.update("DELETE FROM calendar_busy WHERE user_id = :userId AND feed_id = :id", mapOf("userId" to userId.value, "id" to feedId))
        insertBusy(userId, feedId, intervals)
        return true
    }

    /** A failed fetch keeps the last good intervals and the last good fetch time; only status and code change. */
    fun markFeedFailed(userId: UserId, feedId: Long, errorCode: String) {
        jdbc.update(
            "UPDATE calendar_feed SET status = 'FAILED', error_code = :code WHERE user_id = :userId AND id = :id",
            mapOf("userId" to userId.value, "id" to feedId, "code" to errorCode),
        )
    }

    /**
     * ADR 0023 R5: a push the server refused marks the live device source [installId] FAILED / [errorCode], in its own transaction;
     * `last_fetched_at` and the intervals stay. An unknown or removed install id changes nothing (no row is created).
     */
    @Transactional
    fun markDeviceRejected(userId: UserId, installId: UUID, errorCode: String) {
        jdbc.update(
            "UPDATE calendar_feed SET status = 'FAILED', error_code = :code WHERE user_id = :userId AND install_id = :installId AND kind = 'DEVICE'",
            mapOf("userId" to userId.value, "installId" to installId, "code" to errorCode),
        )
    }

    override fun busy(userId: UserId, from: Instant, to: Instant): List<BusyInterval> = jdbc.query(
        """
        SELECT starts_at, ends_at, all_day, MAX(sport) AS sport FROM calendar_busy
        WHERE user_id = :userId AND starts_at < :to AND ends_at > :from
        GROUP BY starts_at, ends_at, all_day
        ORDER BY starts_at, ends_at
        """.trimIndent(),
        mapOf("userId" to userId.value, "from" to from.toUtc(), "to" to to.toUtc()),
    ) { rs, _ ->
        BusyInterval(checkNotNull(rs.instantOrNull("starts_at")), checkNotNull(rs.instantOrNull("ends_at")), rs.getBoolean("all_day"),
            rs.getString("sport")?.let { name -> PlannedKind.entries.firstOrNull { it.name == name } },
        )
    }

    // ----------------------------------------------------------------------------------------------------- Mealie

    fun mealie(userId: UserId): MealieRow? = jdbc.query(
        "SELECT base_url, secret_ref, status, recipe_count, last_fetched_at, error_code FROM mealie_connection WHERE user_id = :userId",
        mapOf("userId" to userId.value),
    ) { rs, _ ->
        MealieRow(
            baseUrl = rs.getString("base_url"),
            secretRef = rs.getString("secret_ref"),
            status = LinkStatus.valueOf(rs.getString("status")),
            recipeCount = rs.intOrNull("recipe_count"),
            lastFetchedAt = rs.instantOrNull("last_fetched_at"),
            errorCode = rs.getString("error_code"),
        )
    }.firstOrNull()

    /** The new token and address replace the old ones (and the old secret); status PENDING until the recipes are fetched. */
    @Transactional
    fun saveMealie(userId: UserId, baseUrl: String, ref: String, sealed: SealedSecret, now: Instant) {
        lockMealie(userId)
        insertSecret(userId, ref, "MEALIE_TOKEN", sealed, now)
        jdbc.update(
            """
            INSERT INTO mealie_connection (user_id, base_url, secret_ref, status, created_at)
            VALUES (:userId, :baseUrl, :ref, 'PENDING', :now)
            ON CONFLICT (user_id) DO UPDATE SET
                base_url = EXCLUDED.base_url, secret_ref = EXCLUDED.secret_ref, status = 'PENDING', error_code = NULL
            """.trimIndent(),
            mapOf("userId" to userId.value, "baseUrl" to baseUrl, "ref" to ref, "now" to now.toUtc()),
        )
        // The old token goes in the same transaction: every other token of this user is unreferenced now.
        jdbc.update(
            "DELETE FROM integration_secret WHERE user_id = :userId AND kind = 'MEALIE_TOKEN' AND ref <> :ref",
            mapOf("userId" to userId.value, "ref" to ref),
        )
    }

    /** Serialises replace and unlink per user, also while the connection row does not exist yet (the first save). */
    private fun lockMealie(userId: UserId) {
        jdbc.queryForList("SELECT pg_advisory_xact_lock(:lock)", mapOf("lock" to LOCK_MEALIE_BASE + userId.value))
        jdbc.queryForList("SELECT user_id FROM mealie_connection WHERE user_id = :userId FOR UPDATE", mapOf("userId" to userId.value), Long::class.java)
    }

    /** Unlinks Mealie: the connection, the token and the recipe cache. Nothing in Mealie itself is touched. */
    @Transactional
    fun deleteMealie(userId: UserId) {
        lockMealie(userId)
        jdbc.update("DELETE FROM mealie_recipe WHERE user_id = :userId", mapOf("userId" to userId.value))
        jdbc.update("DELETE FROM mealie_connection WHERE user_id = :userId", mapOf("userId" to userId.value))
        jdbc.update("DELETE FROM integration_secret WHERE user_id = :userId AND kind = 'MEALIE_TOKEN'", mapOf("userId" to userId.value))
    }

    /** A good fetch: the cache is replaced by [recipes]. False (nothing written) when the connection is gone. */
    @Transactional
    fun replaceRecipes(userId: UserId, recipes: List<RecipeRow>, fetchedAt: Instant): Boolean {
        val updated = jdbc.update(
            "UPDATE mealie_connection SET status = 'OK', error_code = NULL, recipe_count = :count, last_fetched_at = :now WHERE user_id = :userId",
            mapOf("userId" to userId.value, "count" to recipes.size, "now" to fetchedAt.toUtc()),
        )
        if (updated == 0) return false
        jdbc.update("DELETE FROM mealie_recipe WHERE user_id = :userId", mapOf("userId" to userId.value))
        if (recipes.isNotEmpty()) {
            jdbc.batchUpdate(
                """
                INSERT INTO mealie_recipe (user_id, recipe_id, slug, name, tags, kcal_per_serving, protein_per_serving_g, carbs_per_serving_g, fat_per_serving_g, raw, synced_at)
                VALUES (:userId, :id, :slug, :name, :tags, :kcal, :protein, :carbs, :fat, CAST(:raw AS jsonb), :now)
                ON CONFLICT (user_id, recipe_id) DO UPDATE SET
                    slug = EXCLUDED.slug, name = EXCLUDED.name, tags = EXCLUDED.tags,
                    kcal_per_serving = EXCLUDED.kcal_per_serving, protein_per_serving_g = EXCLUDED.protein_per_serving_g,
                    carbs_per_serving_g = EXCLUDED.carbs_per_serving_g, fat_per_serving_g = EXCLUDED.fat_per_serving_g,
                    raw = EXCLUDED.raw, synced_at = EXCLUDED.synced_at
                """.trimIndent(),
                recipes.map {
                    MapSqlParameterSource()
                        .addValue("userId", userId.value).addValue("id", it.recipeId).addValue("slug", it.slug)
                        .addValue("name", it.name).addValue("tags", it.tags.toTypedArray()).addValue("kcal", it.kcalPerServing)
                        .addValue("protein", it.proteinPerServingG).addValue("carbs", it.carbsPerServingG).addValue("fat", it.fatPerServingG)
                        .addValue("raw", it.rawJson).addValue("now", fetchedAt.toUtc())
                }.toTypedArray(),
            )
        }
        return true
    }

    /** A failed fetch keeps the cached recipes; only status and code change. */
    fun markMealieFailed(userId: UserId, errorCode: String) {
        jdbc.update(
            "UPDATE mealie_connection SET status = 'FAILED', error_code = :code WHERE user_id = :userId",
            mapOf("userId" to userId.value, "code" to errorCode),
        )
    }

    override fun recipes(userId: UserId): List<MealieRecipe> = jdbc.query(
        """
        SELECT recipe_id, slug, name, tags, kcal_per_serving, protein_per_serving_g, carbs_per_serving_g, fat_per_serving_g
        FROM mealie_recipe WHERE user_id = :userId ORDER BY name, recipe_id
        """.trimIndent(),
        mapOf("userId" to userId.value),
    ) { rs, _ -> recipe(rs) }

    override fun recipes(userId: UserId, ids: Collection<String>): List<MealieRecipe> = if (ids.isEmpty()) emptyList() else jdbc.query(
        """
        SELECT recipe_id, slug, name, tags, kcal_per_serving, protein_per_serving_g, carbs_per_serving_g, fat_per_serving_g
        FROM mealie_recipe WHERE user_id = :userId AND recipe_id IN (:ids) ORDER BY name, recipe_id
        """.trimIndent(),
        mapOf("userId" to userId.value, "ids" to ids.toList()),
    ) { rs, _ -> recipe(rs) }

    private fun recipe(rs: java.sql.ResultSet) = MealieRecipe(
        id = rs.getString("recipe_id"),
        slug = rs.getString("slug"),
        name = rs.getString("name"),
        tags = (rs.getArray("tags")?.array as? Array<*>)?.filterIsInstance<String>().orEmpty(),
        kcalPerServing = rs.getBigDecimal("kcal_per_serving")?.toDouble(),
        proteinPerServingG = rs.getBigDecimal("protein_per_serving_g")?.toDouble(),
        carbsPerServingG = rs.getBigDecimal("carbs_per_serving_g")?.toDouble(),
        fatPerServingG = rs.getBigDecimal("fat_per_serving_g")?.toDouble(),
    )

    private companion object {
        /** Advisory-lock namespace for the per-user feed limit. */
        const val LOCK_FEEDS_BASE = 21_000_000_000L

        /** Advisory-lock namespace for replacing or unlinking the Mealie connection. */
        const val LOCK_MEALIE_BASE = 22_000_000_000L

        /** Advisory-lock namespace for the per-user limit of device calendar sources (23e9 is the coach connection's). */
        const val LOCK_DEVICES_BASE = 24_000_000_000L

        /** ADR 0023 R3: a device source keeps intervals that ended up to 14 days before its latest window. */
        const val DEVICE_KEEP_DAYS = 14L
    }
}
