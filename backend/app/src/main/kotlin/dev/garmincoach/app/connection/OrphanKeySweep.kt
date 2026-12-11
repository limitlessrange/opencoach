package dev.garmincoach.app.connection

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.SmartInitializingSingleton

/**
 * ADR 0019 U19.3: at every start, the key directories of users that no longer exist are removed through
 * [UserKeyStore.sweepOrphans] (ids only in the log); the owner's key file is never touched.
 *
 * Runs once all singletons exist (Flyway has migrated) and BEFORE the web server starts, so no request can create a
 * user (after a database restore, an id may be handed out again) that would then find an orphan's key in its
 * directory. A failing sweep is logged and never stops the start: a left-over directory stays unused until the next.
 */
class OrphanKeySweep(
    private val keys: UserKeyStore,
    /** Whether an `app_user` row with this id exists. */
    private val userExists: (Long) -> Boolean,
) : SmartInitializingSingleton {

    override fun afterSingletonsInstantiated() {
        run()
    }

    /** One sweep; returns the ids whose directory was removed (empty after a failure). */
    fun run(): List<Long> = try {
        keys.sweepOrphans(userExists)
    } catch (e: Exception) {
        log.error("Could not sweep the key directories of deleted users: {}", e.javaClass.simpleName)
        emptyList()
    }

    private companion object {
        val log = LoggerFactory.getLogger(OrphanKeySweep::class.java)
    }
}
