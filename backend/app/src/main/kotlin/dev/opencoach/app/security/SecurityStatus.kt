package dev.opencoach.app.security

import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.format.DateTimeParseException

/** One answer of the Veiligheid page (ADR 0046 section 5): good, needs action, or the server cannot tell. */
enum class CheckState { OK, ACT, UNKNOWN }

data class BackupStatus(val state: CheckState, val lastAt: Instant?)

data class SecurityStatus(
    val loginRole: CheckState,
    val backup: BackupStatus,
    /** Active (not disabled) admins. */
    val admins: Int,
    /** Active admins without the second step (ADR 0049 section 3.5). */
    val adminsWithoutSecondFactor: Int,
    val version: String,
)

/**
 * Ports of this package, implemented in persistence and config. This package depends on nothing else of the app, so
 * the page adds no package cycle.
 */
fun interface LoginRolePrivileges {
    /** Whether the app pool's login role may do more than read and write data; null when the database gives no answer. */
    fun isPowerful(): Boolean?
}

fun interface BackupNote {
    /** The raw value `backup.sh` noted under [SecurityStatusService.BACKUP_KEY], or null when there is none. */
    fun read(): String?
}

fun interface ActiveAdminCount {
    /** Admins that are not disabled. */
    fun count(): Int
}

fun interface AdminsWithoutSecondFactor {
    /** Active admins that have no second step on. */
    fun count(): Int
}

/**
 * What the server can see about its own safety (ADR 0046 section 1.5). Read only; holds no secret and returns none.
 * A check that fails is UNKNOWN with one WARN; only the admin count has no such state in the contract and fails the page.
 */
class SecurityStatusService(
    private val loginRole: LoginRoleCheck,
    private val backupNote: BackupNote,
    private val admins: ActiveAdminCount,
    private val adminsWithoutSecondFactor: AdminsWithoutSecondFactor,
    private val clock: Clock,
    private val version: () -> String,
) {

    fun status(): SecurityStatus = SecurityStatus(
        loginRole = loginRole.state(),
        backup = backup(),
        admins = admins.count(),
        adminsWithoutSecondFactor = adminsWithoutSecondFactor.count(),
        version = version(),
    )

    /**
     * `backup.sh` reports the time of its last encrypted backup under [BACKUP_KEY]. UNKNOWN (lastAt null) when there is
     * no note, it does not parse, it lies more than [MAX_AHEAD] ahead or reading it fails (one WARN, class name only).
     */
    private fun backup(): BackupStatus {
        val unknown = BackupStatus(CheckState.UNKNOWN, null)
        val raw = try {
            backupNote.read()
        } catch (e: Exception) {
            log.warn("The backup time could not be read: {}", e.javaClass.simpleName)
            return unknown
        } ?: return unknown
        val lastAt = try {
            Instant.parse(raw.trim())
        } catch (e: DateTimeParseException) {
            log.warn("The backup time is not an instant: {}", e.javaClass.simpleName)
            return unknown
        }
        val age = Duration.between(lastAt, clock.instant())
        if (age.negated() > MAX_AHEAD) return unknown
        return BackupStatus(if (age > MAX_BACKUP_AGE) CheckState.ACT else CheckState.OK, lastAt)
    }

    companion object {
        private val log = LoggerFactory.getLogger(SecurityStatusService::class.java)
        const val BACKUP_KEY = "backup.lastEncryptedAt"
        val MAX_BACKUP_AGE: Duration = Duration.ofHours(48)
        val MAX_AHEAD: Duration = Duration.ofMinutes(5)
    }
}

/**
 * Whether the app pool logs in as a role that is too powerful (ADR 0019 U19.1, ADR 0046 section 1.5): a superuser, one
 * that may create roles, the owner of this database or the owner of the Flyway history. Any failure is UNKNOWN.
 */
class LoginRoleCheck(private val privileges: LoginRolePrivileges) {

    fun state(): CheckState = try {
        when (privileges.isPowerful()) {
            true -> CheckState.ACT
            false -> CheckState.OK
            null -> CheckState.UNKNOWN
        }
    } catch (e: Exception) {
        // The class only: a message can carry the role's name or the connection details.
        log.warn("The database login role could not be checked: {}", e.javaClass.simpleName)
        CheckState.UNKNOWN
    }

    private companion object {
        val log = LoggerFactory.getLogger(LoginRoleCheck::class.java)
    }
}
