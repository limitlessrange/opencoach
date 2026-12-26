package dev.opencoach.app.integrations

import dev.opencoach.core.model.UserId
import dev.opencoach.core.planner.port.BusyInterval
import java.time.Instant
import java.util.UUID

/** Result of [IntegrationRepository.addFeed]. */
sealed interface AddFeedResult {
    data class Added(val id: Long) : AddFeedResult
    data object TooMany : AddFeedResult
}

/** Result of [IntegrationRepository.pushDevice]. */
sealed interface PushDeviceResult {
    data class Pushed(val feed: FeedRow) : PushDeviceResult
    data object TooMany : PushDeviceResult
    data object Removed : PushDeviceResult
}

/** Reads a sealed secret of one user by its reference; opening it is for the caller, with the secrets key. */
fun interface StoredSecrets {
    fun secret(userId: UserId, ref: String): SealedSecret?
}

/** What [IntegrationsService] stores: the calendar sources, the Mealie connection and their sealed secrets (ADR 0021 sections 6 and 8). */
interface IntegrationRepository : StoredSecrets {
    fun feeds(userId: UserId): List<FeedRow>
    fun feed(userId: UserId, id: Long): FeedRow?

    /**
     * ADR 0023 section 5, in one transaction: creates or updates the DEVICE source [installId] (at most [maxDevices] per
     * user, serialised per user), replaces its intervals overlapping `[rangeStart, rangeEnd)` by [intervals] and records
     * the push (status OK, no error, `last_fetched_at` = [now]). Any failure rolls all of it back.
     */
    fun pushDevice(
        userId: UserId, installId: UUID, label: String, rangeStart: Instant, rangeEnd: Instant,
        intervals: List<BusyInterval>, maxDevices: Int, now: Instant,
    ): PushDeviceResult

    /** True when the user removed the device source with this install id (ADR 0023 R1). */
    fun isDeviceRemoved(userId: UserId, installId: UUID): Boolean

    /** The secret and the feed in one transaction; at most [maxFeeds] feeds per user (serialised per user). */
    fun addFeed(userId: UserId, label: String, ref: String, sealed: SealedSecret, maxFeeds: Int, now: Instant): AddFeedResult

    /** Deletes the feed, its busy intervals (cascade) and its secret. False when the user has no such feed. */
    fun deleteFeed(userId: UserId, id: Long, now: Instant): Boolean

    /** A good fetch: the feed's intervals are replaced by [intervals] (title-free), status OK. False when the feed is gone. */
    fun replaceBusy(userId: UserId, feedId: Long, intervals: List<BusyInterval>, fetchedAt: Instant): Boolean

    /** A failed fetch keeps the last good intervals and the last good fetch time; only status and code change. */
    fun markFeedFailed(userId: UserId, feedId: Long, errorCode: String)

    /**
     * ADR 0023 R5: a push the server refused marks the live device source [installId] FAILED / [errorCode], in its own transaction;
     * `last_fetched_at` and the intervals stay. An unknown or removed install id changes nothing (no row is created).
     */
    fun markDeviceRejected(userId: UserId, installId: UUID, errorCode: String)

    fun mealie(userId: UserId): MealieRow?

    /** The new token and address replace the old ones (and the old secret); status PENDING until the recipes are fetched. */
    fun saveMealie(userId: UserId, baseUrl: String, ref: String, sealed: SealedSecret, now: Instant)

    /** Unlinks Mealie: the connection, the token and the recipe cache. Nothing in Mealie itself is touched. */
    fun deleteMealie(userId: UserId)

    /** A good fetch: the cache is replaced by [recipes]. False (nothing written) when the connection is gone. */
    fun replaceRecipes(userId: UserId, recipes: List<RecipeRow>, fetchedAt: Instant): Boolean

    /** A failed fetch keeps the cached recipes; only status and code change. */
    fun markMealieFailed(userId: UserId, errorCode: String)
}
