package dev.opencoach.app.auth

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.SmartInitializingSingleton
import java.time.Clock

/**
 * ADR 0018 section 1. With auth enabled: an empty user table gets an ADMIN from the environment (then the environment
 * values are ignored); `garmincoach.auth.reset=true` sets that user's password again. Fails startup with a fixed
 * message when the values are missing or invalid. Neither the password nor the username is ever logged.
 *
 * ADR 0019 U1: with auth disabled an empty user table gets the placeholder owner, whose data every request and sync
 * then uses. With auth enabled, a placeholder that is the only user is claimed: it gets the name and password from the
 * environment, and keeps its id and so its data.
 */
class AuthBootstrap(
    private val repository: AuthRepository,
    private val properties: AuthProperties,
    private val service: AuthService,
    private val clock: Clock,
    /**
     * ADR 0033 section 2.1: called with the id of every user this bootstrap creates or claims (the placeholder owner, the environment admin),
     * so they get a completed EXISTING onboarding row and all-on functions and never see the flow. Idempotent; the app acts as that user.
     */
    private val onUserReady: (Long) -> Unit = {},
) : SmartInitializingSingleton {

    override fun afterSingletonsInstantiated() {
        if (!properties.enabled) {
            if (properties.reset) log.warn("OPENCOACH_AUTH_RESET is set but authentication is not enabled: the flag is ignored.")
            repository.createPlaceholderOwnerIfEmpty(clock.instant())
            // Every start, not only at creation: a placeholder from before V46 that the migration did not recognise gets its rows here too.
            repository.findOwner()?.takeIf { it.isPlaceholder }?.let { onUserReady(it.id) }
            return
        }
        if (properties.reset) log.warn("OPENCOACH_AUTH_RESET is set: remove it after this start, it resets the password and takes the second step off on every start.")
        val users = repository.countUsers()
        val owner = repository.findOwner()
        // Every start: a server that stopped between making this user and readying it left the owner without its rows (issue 279).
        if (users > 0L) owner?.takeIf { !it.isPlaceholder && it.role == Role.ADMIN }?.let { onUserReady(it.id) }
        if (users == 0L) {
            val (username, password) = credentials("Authentication is enabled and there is no user yet")
            val id = repository.createFirstUserIfEmpty(username, service.hash(password), Role.ADMIN, clock.instant())
            if (id == null) {
                // ADR 0048 R14: another start (a second server on the same database) made the first user in the meantime, under
                // whatever name it had. Go on with that user; the winner readies it. No second admin, no value in the log.
                // A winner that is a placeholder owner (a server without logins that started at the same moment) is claimed now, in
                // this same start: it is the owner with the environment's name and password, not a user nobody can log in as.
                val winner = repository.findOwner()
                if (winner != null && winner.isPlaceholder) {
                    claim(winner.id, "Authentication is enabled and the owner has no password yet")
                } else {
                    log.info("Another start created the first user at the same moment. Going on with that user; the environment values are ignored.")
                }
                return
            }
            onUserReady(id)
            log.info("Created the admin user from the environment. The environment values are ignored from now on.")
        } else if (users == 1L && owner != null && owner.isPlaceholder) {
            claim(owner.id, "Authentication is enabled and the owner has no password yet")
        } else if (properties.reset) {
            val (username, password) = credentials("OPENCOACH_AUTH_RESET is set")
            val user = repository.findUser(username)
                ?: error("OPENCOACH_AUTH_RESET is set, but there is no user with the name in OPENCOACH_AUTH_USERNAME")
            repository.resetUser(user.id, service.hash(password))
            log.warn("Auth reset: the password of the configured user was reset, the user was re-enabled, their second step and recovery codes were removed and all their sessions ended.")
        }
    }

    private fun claim(ownerId: Long, context: String) {
        val (username, password) = credentials(context)
        repository.claimPlaceholder(ownerId, username, service.hash(password))
        onUserReady(ownerId)
        log.info("Gave the owner the admin name and password from the environment; it keeps its data. The environment values are ignored from now on.")
    }

    private fun credentials(context: String): Pair<String, String> {
        val username = normalizeUsername(properties.username)
            ?: error(
                "$context: set OPENCOACH_AUTH_USERNAME (3-40 characters of a-z, 0-9, '.', '_', '-') " +
                    "and OPENCOACH_AUTH_PASSWORD (at least $MIN_PASSWORD_LENGTH characters)",
            )
        val password = properties.password
        check(isValidBootstrapPassword(password)) {
            "$context: OPENCOACH_AUTH_PASSWORD must be at least $MIN_PASSWORD_LENGTH characters and at most $MAX_PASSWORD_BYTES bytes"
        }
        return username to checkNotNull(password)
    }

    private companion object {
        val log = LoggerFactory.getLogger(AuthBootstrap::class.java)
    }
}
