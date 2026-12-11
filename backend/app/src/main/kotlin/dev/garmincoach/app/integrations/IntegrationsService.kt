package dev.garmincoach.app.integrations

import dev.garmincoach.app.calendar.IcsParser
import dev.garmincoach.app.calendar.NotIcsException
import dev.garmincoach.app.calendar.TooManyIntervalsException
import dev.garmincoach.app.mealie.MealieCheck
import dev.garmincoach.app.mealie.MealieClient
import dev.garmincoach.app.mealie.RecipesResult
import dev.garmincoach.app.persistence.AddFeedResult
import dev.garmincoach.app.persistence.JdbcIntegrationRepository
import dev.garmincoach.app.persistence.PushDeviceResult
import dev.garmincoach.app.persistence.UserScope
import dev.garmincoach.core.calendar.DevicePush
import dev.garmincoach.core.calendar.InvalidIntervalsException
import dev.garmincoach.core.calendar.RawInterval
import dev.garmincoach.core.model.UserId
import org.slf4j.LoggerFactory
import java.net.URI
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.RejectedExecutionException

/** The errors of the `/api/integrations*` endpoints (ADR 0021 section 9). The text is fixed, never request data. */
enum class IntegrationError(val message: String) {
    SECRETS_KEY_MISSING("Connections are off: the server has no usable secrets key"),
    INVALID_URL("This is not a valid address"),
    INVALID_FORMAT("The request is missing a required value"),
    TOO_MANY_FEEDS("The maximum number of calendars is linked"),
    TOO_MANY_DEVICES("The maximum number of devices is using calendars"),
    DEVICE_REMOVED("This device was removed"),
    MEALIE_TOKEN_REJECTED("Mealie does not recognise this token"),
    MEALIE_UNREACHABLE("Mealie cannot be reached at this address"),
    FEED_NOT_FOUND("No such calendar"),

    // The language model connection and the admin's Mealie address (ADR 0021 R15.3, R16.3).
    COACH_KEY_REJECTED("The language model does not accept this key"),
    COACH_UNREACHABLE("The language model cannot be reached at this address"),
    ENV_MANAGED("This is set in the server configuration"),
}

class IntegrationException(val error: IntegrationError) : RuntimeException(error.message)

/** What `GET /api/integrations` reports about the secrets key, the feeds and Mealie (before the coach block is added). */
data class IntegrationsOverview(
    val secretsReady: Boolean,
    val secretsReason: SecretsReason?,
    val feeds: List<FeedRow>,
    val mealie: MealieRow?,
    /** The server's default Mealie address (`OPENCOACH_MEALIE_URL`), or null. */
    val mealieDefaultUrl: String?,
    /** The injected clock's instant, so that a DEVICE source can be reported stale (ADR 0023 section 5). */
    val now: Instant,
)

/**
 * Calendar feeds and the Mealie connection of one user (ADR 0021 section 6). Writes need the secrets key; the secret
 * values (ICS URLs, the Mealie token) are sealed on the way in and opened only here, for the call that needs them.
 * Fetches run on [executor] (never in a request thread), inside the user's scope. Nothing here logs or returns a URL
 * or a token: failures are logged with ids and fixed codes only.
 */
class IntegrationsService(
    private val repository: JdbcIntegrationRepository,
    private val secrets: SecretsKeyProvider,
    private val urls: UrlPolicy,
    private val http: OutboundHttp,
    private val mealie: MealieClient,
    private val clock: Clock,
    private val zone: ZoneId,
    /** The effective server default (ADR 0021 R16.3: env first, then the admin's `server_setting`), read at call time so a change needs no restart. */
    private val mealieDefaultUrl: () -> String?,
    private val executor: ExecutorService,
    private val horizon: Duration = Duration.ofDays(HORIZON_DAYS),
    /** Called after the fetch that follows adding a feed (ADR 0021 R23: the coach's calendar trigger); must not throw or block. */
    private val onFeedFetched: (UserId) -> Unit = {},
) {
    private val parser = IcsParser(zone)

    /** The server's default Mealie address, checked and normalised (the check resolves the host). */
    private fun defaultMealie(): URI? {
        val raw = mealieDefaultUrl() ?: return null
        // Resolved once per configured value: an admin PUT changes the value, which is the invalidation (no DNS on every read).
        val hit = defaultCache
        if (hit != null && hit.first == raw) return hit.second
        return urls.mealieBase(raw).also { defaultCache = raw to it }
    }

    @Volatile private var defaultCache: Pair<String, URI?>? = null

    // ------------------------------------------------------------------------------------------------ reading

    fun overview(userId: UserId): IntegrationsOverview {
        val state = secrets.state()
        return IntegrationsOverview(
            secretsReady = state is SecretsState.Ready,
            secretsReason = (state as? SecretsState.Unavailable)?.reason,
            feeds = repository.feeds(userId),
            mealie = repository.mealie(userId),
            mealieDefaultUrl = defaultMealie()?.toString(),
            now = clock.instant(),
        )
    }

    // ------------------------------------------------------------------------------------------- device calendars

    /**
     * ADR 0023 section 5: validates the push (core), then replaces the device source's intervals in the window in one
     * transaction. Needs no secrets key: a device source has no secret.
     */
    fun pushDevice(userId: UserId, installId: UUID, label: String?, from: LocalDate?, to: LocalDate?, intervals: List<RawInterval>?): FeedRow {
        // R1: the removed check comes before the body is looked at (installId -> removed -> label -> ...).
        if (repository.isDeviceRemoved(userId, installId)) throw IntegrationException(IntegrationError.DEVICE_REMOVED)
        val push = try {
            DevicePush.validate(label, from, to, intervals, zone)
        } catch (e: InvalidIntervalsException) {
            // R5: a refused push leaves a trace on a live source (status and code only; nothing is created for an unknown install id).
            // The line names the field only: never the body, an interval, a date, the label or the install id.
            log.warn("Device calendar push of user {} refused: {}", userId.value, e.field.wire)
            repository.markDeviceRejected(userId, installId, PUSH_REJECTED)
            throw e
        }
        val result = repository.pushDevice(
            userId, installId, push.label, push.rangeStart(zone), push.rangeEnd(zone), push.intervals, MAX_DEVICES, clock.instant(),
        )
        return when (result) {
            is PushDeviceResult.Pushed -> result.feed.also { calendarChanged(userId) }
            PushDeviceResult.TooMany -> throw IntegrationException(IntegrationError.TOO_MANY_DEVICES)
            PushDeviceResult.Removed -> throw IntegrationException(IntegrationError.DEVICE_REMOVED)
        }
    }

    /** The coach's calendar trigger (ADR 0023 R2); the hook hands the work to the coach executor, and a failure never reaches the request. */
    private fun calendarChanged(userId: UserId) {
        try {
            onFeedFetched(userId)
        } catch (e: Exception) {
            log.warn("Coach calendar trigger of user {} failed ({})", userId.value, e.javaClass.simpleName)
        }
    }

    // ------------------------------------------------------------------------------------------------ calendar

    fun addFeed(userId: UserId, label: String?, url: String?): FeedRow {
        val cipher = cipher()
        val cleanLabel = label?.trim()?.takeIf { it.isNotEmpty() && it.length <= MAX_LABEL_LENGTH && it.none(Char::isISOControl) }
            ?: throw IntegrationException(IntegrationError.INVALID_FORMAT)
        val uri = urls.feed(url) ?: throw IntegrationException(IntegrationError.INVALID_URL)
        val ref = newRef()
        val result = repository.addFeed(userId, cleanLabel, ref, cipher.seal(uri.toString(), userId.value, ref), MAX_FEEDS, clock.instant())
        val id = when (result) {
            is AddFeedResult.Added -> result.id
            AddFeedResult.TooMany -> throw IntegrationException(IntegrationError.TOO_MANY_FEEDS)
        }
        val pending = checkNotNull(repository.feed(userId, id)) // read before the fetch can change it: PENDING
        later(userId) {
            refreshFeed(userId, id)
            onFeedFetched(userId)
        }
        return pending
    }

    fun deleteFeed(userId: UserId, id: Long) {
        if (!repository.deleteFeed(userId, id, clock.instant())) throw IntegrationException(IntegrationError.FEED_NOT_FOUND)
    }

    /** Fetches every feed of [userId]; one failing feed does not stop the others. Runs in the user's scope. */
    fun refreshAllFeeds(userId: UserId) {
        for (feed in repository.feeds(userId)) {
            if (feed.kind != FeedKind.ICS) continue // a device pushes its own intervals (ADR 0023)
            if (Thread.currentThread().isInterrupted) return // shutting down: the remaining feeds stay as they are
            refreshFeed(userId, feed.id)
        }
    }

    /**
     * Fetches one feed. A success replaces its intervals; a failure keeps the last good ones and records only a code
     * (`UNREACHABLE | NOT_ICS | TOO_LARGE | HTTP_<status>`). Without a usable secrets key the feed is left alone.
     */
    fun refreshFeed(userId: UserId, feedId: Long) {
        val feed = repository.feed(userId, feedId) ?: return
        val secretRef = feed.secretRef ?: return // a DEVICE source has no link to fetch (ADR 0023)
        if (feed.kind != FeedKind.ICS) return
        val cipher = (secrets.state() as? SecretsState.Ready)?.cipher ?: return
        val link = repository.secret(userId, secretRef)?.let { cipher.open(it, userId.value, secretRef) }
        if (link == null) {
            // The key changed or the secret is gone: the host was never contacted, the user has to enter the link again (R22).
            log.warn("Calendar feed {} of user {} cannot be read: its secret does not open", feed.id, userId.value)
            repository.markFeedFailed(userId, feed.id, RELINK)
            return
        }
        val uri = urls.feed(link)
        if (uri == null) {
            log.warn("Calendar feed {} of user {} cannot be read: its link is not usable", feed.id, userId.value)
            repository.markFeedFailed(userId, feed.id, "UNREACHABLE")
            return
        }
        val code = try {
            val reply = http.get(uri, mapOf("Accept" to "text/calendar, */*;q=0.1"), urls::feedScheme)
            if (reply.status !in 200..299) {
                "HTTP_${reply.status}"
            } else {
                val from = LocalDate.now(clock.withZone(zone)).atStartOfDay(zone).toInstant()
                repository.replaceBusy(userId, feed.id, parser.busy(reply.body, from, from.plus(horizon)), clock.instant())
                null
            }
        } catch (e: OutboundException) {
            when (e.kind) {
                OutboundException.Kind.INTERRUPTED -> return // shutdown is not a failure of the feed: record nothing
                OutboundException.Kind.TOO_LARGE -> "TOO_LARGE"
                else -> "UNREACHABLE"
            }
        } catch (_: NotIcsException) {
            "NOT_ICS"
        } catch (_: TooManyIntervalsException) {
            "TOO_LARGE"
        }
        if (code != null) {
            log.info("Calendar feed {} of user {} failed: {}", feed.id, userId.value, code)
            repository.markFeedFailed(userId, feed.id, code)
        }
    }

    // --------------------------------------------------------------------------------------------------- Mealie

    /** Validates the token against Mealie, stores it sealed and starts the recipe fetch. */
    fun saveMealie(userId: UserId, baseUrl: String?, token: String?): MealieRow {
        val cipher = cipher()
        val base = (if (baseUrl != null) urls.mealieBase(baseUrl) else defaultMealie()) ?:throw IntegrationException(IntegrationError.INVALID_URL)
        val cleanToken = token?.trim()?.takeIf { it.isNotEmpty() && it.length <= MAX_TOKEN_LENGTH && it.none(Char::isISOControl) }
            ?: throw IntegrationException(IntegrationError.INVALID_FORMAT)
        when (mealie.validate(base, cleanToken)) {
            MealieCheck.OK -> Unit
            MealieCheck.TOKEN_REJECTED -> throw IntegrationException(IntegrationError.MEALIE_TOKEN_REJECTED)
            MealieCheck.UNREACHABLE -> throw IntegrationException(IntegrationError.MEALIE_UNREACHABLE)
        }
        val ref = newRef()
        repository.saveMealie(userId, base.toString(), ref, cipher.seal(cleanToken, userId.value, ref), clock.instant())
        val pending = checkNotNull(repository.mealie(userId)) // read before the fetch can change it: PENDING
        later(userId) { refreshRecipes(userId) }
        return pending
    }

    fun deleteMealie(userId: UserId) = repository.deleteMealie(userId)

    /** Fetches the recipes into the cache; a failure keeps the cached ones and records only a code. */
    fun refreshRecipes(userId: UserId) {
        val connection = repository.mealie(userId) ?: return
        val cipher = (secrets.state() as? SecretsState.Ready)?.cipher ?: return
        val token = repository.secret(userId, connection.secretRef)?.let { cipher.open(it, userId.value, connection.secretRef) }
        if (token == null) {
            log.warn("Mealie of user {} cannot be read: its token does not open", userId.value)
            repository.markMealieFailed(userId, RELINK)
            return
        }
        val base = urls.mealieBase(connection.baseUrl)
        if (base == null) {
            log.warn("Mealie of user {} cannot be read: its stored address is not usable", userId.value)
            repository.markMealieFailed(userId, "UNREACHABLE")
            return
        }
        when (val result = mealie.recipes(base, token)) {
            is RecipesResult.Fetched -> repository.replaceRecipes(userId, result.recipes, clock.instant())
            is RecipesResult.Failed -> {
                if (result.errorCode == MealieClient.INTERRUPTED) return // shutdown: record nothing
                log.info("Mealie recipes of user {} failed: {}", userId.value, result.errorCode)
                repository.markMealieFailed(userId, result.errorCode)
            }
        }
    }

    /** The user's Mealie address and token for one call, or null when Mealie is not linked or the token cannot be opened. */
    internal fun mealieCredentials(userId: UserId): Pair<URI, String>? {
        val connection = repository.mealie(userId) ?: return null
        val cipher = (secrets.state() as? SecretsState.Ready)?.cipher ?: return null
        val token = repository.secret(userId, connection.secretRef)?.let { cipher.open(it, userId.value, connection.secretRef) } ?: return null
        return urls.mealieBase(connection.baseUrl)?.let { it to token }
    }

    // --------------------------------------------------------------------------------------------------- helpers

    private fun cipher(): SecretCipher =
        (secrets.state() as? SecretsState.Ready)?.cipher ?: throw IntegrationException(IntegrationError.SECRETS_KEY_MISSING)

    private fun newRef() = UUID.randomUUID().toString()

    private fun later(userId: UserId, work: () -> Unit) {
        try {
            executor.execute {
                try {
                    UserScope.run(userId.value, work)
                } catch (e: Exception) {
                    log.warn("Integration refresh of user {} failed unexpectedly ({})", userId.value, e.javaClass.simpleName)
                }
            }
        } catch (_: RejectedExecutionException) {
            log.warn("Integration refresh of user {} rejected: the application is shutting down", userId.value)
        }
    }

    companion object {
        const val MAX_FEEDS = 5
        const val MAX_DEVICES = 3

        /** A DEVICE source whose last push is older than this is reported `stale` (ADR 0023 section 5). */
        val DEVICE_STALE_AFTER: Duration = Duration.ofHours(72)
        const val HORIZON_DAYS = 21L

        /** `errorCode` of a feed or Mealie whose stored secret no longer opens (ADR 0021 R22): the user links it again. */
        const val RELINK = "RELINK"

        /** `errorCode` of a device source whose last push the server refused (ADR 0023 R5). */
        const val PUSH_REJECTED = "PUSH_REJECTED"
        private const val MAX_LABEL_LENGTH = 60
        private const val MAX_TOKEN_LENGTH = 4096
        private val log = LoggerFactory.getLogger(IntegrationsService::class.java)
    }
}
