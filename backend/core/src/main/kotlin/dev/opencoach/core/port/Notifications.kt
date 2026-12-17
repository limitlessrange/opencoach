package dev.opencoach.core.port

import dev.opencoach.core.model.UserId
import dev.opencoach.core.notify.ActivityFeel
import dev.opencoach.core.notify.Feel
import dev.opencoach.core.notify.GarminHealth
import dev.opencoach.core.notify.NotifyActivity
import dev.opencoach.core.notify.PushDevice
import dev.opencoach.core.notify.PushPayload
import dev.opencoach.core.notify.SentPush
import dev.opencoach.core.notify.StoredNotificationSettings
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/** V36 `notification_settings` (ADR 0031 section 3). No row = every value is its default. Every call is for one user (ADR 0019). */
interface NotificationSettingsRepository {
    fun find(userId: UserId): StoredNotificationSettings?

    /**
     * Replaces every value of the row (creating it), a save from a client, except the pause: A4.3, `paused_until` is never
     * written here ([settings]' `pausedUntil` is ignored), only by [savePause], so a save cannot race a pause.
     */
    fun save(userId: UserId, settings: StoredNotificationSettings, now: Instant)

    /** Only the language (a subscribe writes the client's language); the other values stay as they are, or default. */
    fun saveLanguage(userId: UserId, language: String, now: Instant)

    /** Only the pause; null ends it. */
    fun savePause(userId: UserId, pausedUntil: Instant?, now: Instant)
}

/** V36 `push_subscription`: one row per (user, endpoint). The endpoint is a capability URL: an adapter never logs it. */
interface PushDeviceRepository {
    /** Every device of the user, oldest first. */
    fun all(userId: UserId): List<PushDevice>

    fun find(userId: UserId, id: Long): PushDevice?

    /**
     * A new endpoint is a new device; the same endpoint again updates its keys, label and origin and enables it (idempotent).
     * A4.2: re-subscribing a device the server turned off also clears its `lastFailureAt`, like turning it on in the list.
     */
    fun upsert(userId: UserId, endpoint: String, p256dh: String, auth: String, label: String, origin: String?, now: Instant): PushDevice

    /**
     * Null when the user has no device [id]. Turning a device that is off on again ([enabled] true) clears its
     * `lastFailureAt`, so the next evaluation tries it at once (A3.3).
     */
    fun update(userId: UserId, id: Long, enabled: Boolean?, label: String?): PushDevice?

    /** A3.3: a permanent failure turns the device off and records the failure. */
    fun disable(userId: UserId, id: Long, at: Instant)

    fun delete(userId: UserId, id: Long): Boolean

    fun markSuccess(userId: UserId, id: Long, at: Instant)

    fun markFailure(userId: UserId, id: Long, at: Instant)
}

/** V36 `notification_sent`, the ledger (rulings L2): UNIQUE (user, type, subject). */
interface NotificationLedger {
    /**
     * Takes the user's notification lock (advisory-lock namespace 29e9) for the rest of the CALLER'S transaction, so the
     * evaluation at the end of a sync run and the 5-minute tick never claim the same push. Only meaningful inside a transaction.
     */
    fun lock(userId: UserId)

    /** Every row of the user (a few a day; small). */
    fun all(userId: UserId): List<SentPush>

    /** Claims a push before it is sent (ADR 0031 A13): inserts [rows]; a row that exists already stays as it is. */
    fun record(userId: UserId, rows: List<SentPush>)

    /** Gives a claim back because no device accepted the push (A13): deletes the rows with the type and subject of [rows]. */
    fun release(userId: UserId, rows: List<SentPush>)
}

/** V36 `activity_feel` (rulings L5): one per (user, activity), idempotent upsert. */
interface ActivityFeelRepository {
    fun find(userId: UserId, activityId: Long): ActivityFeel?

    fun save(userId: UserId, activityId: Long, feel: Feel, note: String?, now: Instant): ActivityFeel

    fun delete(userId: UserId, activityId: Long): Boolean

    /** ADR 0021 R42: the labels only (never the note) of the user's activities among [activityIds]; none stored = absent. */
    fun feels(userId: UserId, activityIds: Collection<Long>): Map<Long, Feel>
}

/** The planner's data reads that no other port has (ADR 0031 section 2). */
interface NotificationReads {
    /** The user's activities with a local start date on or after [from], oldest first. */
    fun activitiesSince(userId: UserId, from: LocalDate): List<NotifyActivity>

    /** T4's inputs: the key's rejection mark and the latest runs. */
    fun garminHealth(userId: UserId): GarminHealth

    /** The local start date of the user's activity [activityId], or null when the user has no such activity. */
    fun activityDate(userId: UserId, activityId: Long): LocalDate?
}

/** One push to one device: the payload and its TTL. No `Topic` (A3.1): the type stays inside the encrypted payload. */
data class PushMessage(val payload: PushPayload, val ttl: Duration)

/**
 * Why a push was not accepted. Fixed codes: never a body, an endpoint or a key. [permanent] (A3.3): 400/401/403/413 from the
 * push service, or a subscription this server cannot send to (host not allowed, keys not valid), turns the device off;
 * the others skip the device for 30 minutes after its failure. [deviceFault] is false for a server-side problem (no VAPID
 * key), which is never recorded on a device.
 */
enum class PushFailure(val permanent: Boolean, val deviceFault: Boolean = true) {
    /** 401, 403. */
    BAD_AUTH(true),

    /** 413. */
    TOO_LARGE(true),

    /** 400. */
    REJECTED(true),

    /** The keys of the stored subscription are not a P-256 point and a 16-byte secret. */
    INVALID_KEYS(true),

    /** The endpoint is not https on an allowed push-service host (A3.2). */
    INVALID_SUBSCRIPTION(true),

    /** 429. */
    RATE_LIMITED(false),

    /** 5xx. */
    SERVICE_ERROR(false),

    /** Another status the push protocol does not name (a 405, a 3xx). */
    UNEXPECTED(false),

    /** Network, DNS, timeout. */
    UNREACHABLE(false),

    /** The server has no usable VAPID key: nothing the device did. */
    NO_VAPID_KEY(false, deviceFault = false),

    /** Our own payload is over 3 KB (never sent): nothing the device did. */
    PAYLOAD_TOO_LARGE(false, deviceFault = false),
}

/** ADR 0031 section 4 and A3.3: accepted (2xx), gone (404/410: the subscription is deleted) or failed (see [PushFailure]). */
sealed interface PushResult {
    val status: Int?

    data class Accepted(override val status: Int) : PushResult
    data class Gone(override val status: Int) : PushResult
    data class Failed(override val status: Int?, val reason: PushFailure) : PushResult
}

/** Web Push (RFC 8030/8291/8292) in the app; a fake in core tests. Native APNs would be one more implementation (ADR 0031 section 1). */
interface PushSender {
    /** Whether a push could be sent to this endpoint with these keys (scheme, host policy, key format); checked at subscribe. */
    fun accepts(endpoint: String, p256dh: String, auth: String): Boolean

    fun send(device: PushDevice, message: PushMessage): PushResult
}

/** The outcome of [WeighInRefresher.refreshToday]. */
enum class WeighInRefresh {
    /** Garmin answered and today's weigh-ins are stored as Garmin has them now. */
    REFRESHED,

    /** Not now (another sync holds the Garmin lock, or the thread was interrupted): the push waits for a later evaluation. */
    HELD,

    /** Garmin could not be asked or did not answer (no key, rejected key, 403, 429, 5xx, stall): the stored weigh-ins decide. */
    FAILED,
}

/**
 * ADR 0031 A6: right before a planned T2 goes out, one user's Garmin weigh-ins of today are fetched again (one weight call,
 * under the sync's process-wide Garmin lock, so within the rate budget) and stored, so a weigh-in of this morning that the last
 * sync did not see yet suppresses the push. In the app: the sync service with that user's own key. Never throws.
 */
fun interface WeighInRefresher {
    fun refreshToday(userId: UserId): WeighInRefresh
}
