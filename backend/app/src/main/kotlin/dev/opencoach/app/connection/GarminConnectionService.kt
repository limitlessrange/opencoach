package dev.opencoach.app.connection

import dev.opencoach.app.auth.AuthException
import dev.opencoach.app.outbound.OutsideCalls
import dev.opencoach.core.model.UserId
import dev.opencoach.garmin.GarminApiException
import dev.opencoach.garmin.KeySource
import org.slf4j.LoggerFactory
import org.springframework.dao.DataIntegrityViolationException
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit

enum class ConnectionState { NOT_CONNECTED, CONNECTED, INVALID, EXPIRED }

/** What the UI may know about the key. Never any part of the key itself. */
data class GarminConnection(
    val state: ConnectionState,
    val source: KeySource?,
    val managedByEnvironment: Boolean,
    val keySetAt: Instant?,
    val expiresOn: LocalDate?,
    val daysUntilExpiry: Long?,
    val rejectedAt: Instant?,
    val rejectedReason: String?,
)

/** Stable error codes of ADR 0002 section 5. */
enum class ConnectionErrorCode { INVALID_FORMAT, MANAGED_BY_ENVIRONMENT, KEY_REJECTED, GARMIN_UNREACHABLE }

/** The message is fixed text: it never echoes request data. */
class ConnectionException(val code: ConnectionErrorCode, message: String) : RuntimeException(message)

/**
 * Enters, validates, replaces and removes a user's Garmin key (ADR 0002, per user since ADR 0019). Every method acts on
 * the one user it is given: the web layer passes the current user. One writer at a time.
 */
class GarminConnectionService(
    private val keys: UserKeyStore,
    private val repository: GarminConnectionRepository,
    private val clock: Clock,
    private val zone: ZoneId,
    /** Whether the `app_user` row still exists, asked right before the key is written (ADR 0019 U18). */
    private val userExists: (UserId) -> Boolean,
) {
    /** Rejections recorded before this moment concern a previous process, so they say nothing about an environment key. */
    private val startedAt: Instant = clock.instant()

    fun connection(userId: UserId): GarminConnection {
        val source = keys.store(userId).source()
        val stored = repository.find(userId)
        // The environment wins over the key file: the file's metadata (and old rejections) describe another key.
        val metadata = if (source == KeySource.ENVIRONMENT) {
            ConnectionMetadata(
                rejectedAt = stored.rejectedAt?.takeUnless { it.isBefore(startedAt) },
                rejectedReason = stored.rejectedReason?.takeUnless { stored.rejectedAt?.isBefore(startedAt) != false },
            )
        } else {
            stored
        }
        val today = LocalDate.now(clock.withZone(zone))
        val expiresOn = metadata.expiresOn
        val state = when {
            source == null -> ConnectionState.NOT_CONNECTED
            expiresOn != null && expiresOn.isBefore(today) -> ConnectionState.EXPIRED
            metadata.rejectedAt != null -> ConnectionState.INVALID
            else -> ConnectionState.CONNECTED
        }
        return GarminConnection(
            state = state,
            source = source,
            managedByEnvironment = source == KeySource.ENVIRONMENT,
            keySetAt = metadata.keySetAt,
            expiresOn = expiresOn,
            daysUntilExpiry = expiresOn?.let { ChronoUnit.DAYS.between(today, it) },
            rejectedAt = metadata.rejectedAt,
            rejectedReason = metadata.rejectedReason,
        )
    }

    @Synchronized
    fun save(userId: UserId, apiKey: String?, expiresOn: String?): GarminConnection {
        requireNotEnvironmentManaged(userId)
        val key = validKey(apiKey)
        val expiry = validExpiry(expiresOn)
        OutsideCalls.refuseInsideTransaction("Garmin")
        try {
            keys.client(userId).verifyApiKey(key)
        } catch (_: GarminApiException.Unauthorized) {
            log.info("Garmin rejected the submitted key; nothing was saved")
            throw ConnectionException(ConnectionErrorCode.KEY_REJECTED, "Garmin rejected this key")
        } catch (e: GarminApiException) {
            log.warn("Could not validate the submitted key: {}", e.javaClass.simpleName)
            throw ConnectionException(ConnectionErrorCode.GARMIN_UNREACHABLE, "Garmin could not be reached, the key was not saved")
        }
        // The network check above runs outside the lock, so an admin's DELETE never waits on Garmin.
        if (!keys.storeKey(userId, key) { userExists(userId) }) {
            log.info("User {} was deleted while their key was being checked; nothing was saved", userId)
            throw AuthException.unauthenticated()
        }
        keys.keyChanged(userId)
        try {
            repository.markKeySet(userId, clock.instant(), expiry)
        } catch (e: DataIntegrityViolationException) {
            // U19.5: an admin DELETE committed between the write and here (the row's foreign key to app_user fails).
            // The same answer as a save refused before the write, and the key file goes with the user.
            if (userExists(userId)) throw e
            try {
                keys.removeUser(userId)
                log.info("User {} was deleted while their key was being saved; the key was removed again", userId)
            } catch (cleanup: Exception) {
                // Left for the startup sweep (U19.3). Without the message, which may name a path.
                log.error("User {} was deleted while their key was being saved; removing the key failed: {}", userId, cleanup.javaClass.simpleName)
            }
            throw AuthException.unauthenticated()
        }
        log.info("Garmin API key saved to the key file of user {}", userId)
        return connection(userId)
    }

    @Synchronized
    fun delete(userId: UserId) {
        requireNotEnvironmentManaged(userId)
        keys.store(userId).remove()
        keys.keyChanged(userId)
        repository.clear(userId)
        log.info("Garmin API key removed for user {}", userId)
    }

    /** Only the owner's key can come from the environment (U5); every other user's source has an empty environment. */
    private fun requireNotEnvironmentManaged(userId: UserId) {
        if (keys.store(userId).source() == KeySource.ENVIRONMENT) {
            throw ConnectionException(ConnectionErrorCode.MANAGED_BY_ENVIRONMENT, "The key is managed by the environment")
        }
    }

    private fun validKey(apiKey: String?): String {
        val key = apiKey?.trim()
        if (key.isNullOrEmpty() || key.length > MAX_KEY_LENGTH || key.any { it.code !in PRINTABLE_ASCII }) {
            throw ConnectionException(
                ConnectionErrorCode.INVALID_FORMAT,
                "The key must be 1 to $MAX_KEY_LENGTH printable ASCII characters without whitespace",
            )
        }
        return key
    }

    private fun validExpiry(expiresOn: String?): LocalDate? {
        if (expiresOn.isNullOrBlank()) return null
        return try {
            LocalDate.parse(expiresOn.trim())
        } catch (_: DateTimeParseException) {
            throw ConnectionException(ConnectionErrorCode.INVALID_FORMAT, "expiresOn must be a date like 2027-01-31")
        }
    }

    private companion object {
        const val MAX_KEY_LENGTH = 512

        /** Visible ASCII only: also keeps zero-width and other invisible characters out of the Authorization header. */
        val PRINTABLE_ASCII = 0x21..0x7E
        val log = LoggerFactory.getLogger(GarminConnectionService::class.java)
    }
}
