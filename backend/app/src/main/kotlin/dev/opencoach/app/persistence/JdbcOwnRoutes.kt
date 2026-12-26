package dev.opencoach.app.persistence

import dev.opencoach.app.account.OwnRoutesStore
import dev.opencoach.app.account.RoutesPut
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant

/**
 * V65 `route_settings` (ADR 0046 section 2.3). Every statement names `user_id` itself (ADR 0019). The change is one transaction that first takes the
 * person's settings row `FOR UPDATE`: a route being stored at the same moment ([JdbcActivityRepository.saveRoute] reads the row `FOR SHARE`) either
 * finishes before the switch-off deletes the points, or waits and then finds routes off. Nothing here logs a row.
 */
@Repository
class JdbcOwnRoutes(
    private val jdbc: NamedParameterJdbcTemplate,
    manager: PlatformTransactionManager,
) : OwnRoutesStore {

    private val tx = TransactionTemplate(manager)

    override fun read(userId: Long): Boolean = jdbc.queryForList(
        "SELECT routes FROM route_settings WHERE user_id = :userId", mapOf("userId" to userId), Boolean::class.javaObjectType,
    ).firstOrNull() == true

    override fun put(userId: Long, on: Boolean, confirmed: Boolean, now: Instant): RoutesPut = checkNotNull(
        tx.execute {
            val current = jdbc.queryForList(
                "SELECT routes FROM route_settings WHERE user_id = :userId FOR UPDATE", mapOf("userId" to userId), Boolean::class.javaObjectType,
            ).firstOrNull() == true
            when {
                on == current -> RoutesPut.Saved(current)
                !on && !confirmed -> RoutesPut.ConfirmRequired
                else -> {
                    jdbc.update(
                        """
                        INSERT INTO route_settings (user_id, routes, updated_at) VALUES (:userId, :on, :now)
                        ON CONFLICT (user_id) DO UPDATE SET routes = EXCLUDED.routes, updated_at = EXCLUDED.updated_at
                        """.trimIndent(),
                        mapOf("userId" to userId, "on" to on, "now" to now.toUtc()),
                    )
                    if (on) turnOn(userId) else turnOff(userId)
                    RoutesPut.Saved(on)
                }
            }
        },
    )

    override fun startOn(userId: Long, now: Instant) {
        jdbc.update(
            "INSERT INTO route_settings (user_id, routes, updated_at) VALUES (:userId, true, :now) ON CONFLICT (user_id) DO NOTHING",
            mapOf("userId" to userId, "now" to now.toUtc()),
        )
    }

    private fun turnOff(userId: Long) {
        val params = mapOf("userId" to userId)
        jdbc.update("DELETE FROM activity_route_point WHERE user_id = :userId", params)
        jdbc.update(
            "UPDATE activity SET route_status = 'OFF', route_trimmed = false " +
                "WHERE user_id = :userId AND route_status IN ('DONE', 'PENDING', 'FAILED')",
            params,
        )
    }

    /**
     * `OFF` to `PENDING` where the file is still stored. The rows are locked in a statement of their own first: the nightly delete of a file of an `OFF`
     * activity takes the same lock, and the update below then looks again (a new statement, a new snapshot) at whether the file is still there.
     */
    private fun turnOn(userId: Long) {
        val params = mapOf("userId" to userId)
        jdbc.queryForList(
            "SELECT a.activity_id FROM activity a WHERE a.user_id = :userId AND a.route_status = 'OFF' " +
                "AND EXISTS (SELECT 1 FROM activity_file f WHERE f.user_id = :userId AND f.activity_id = a.activity_id) FOR UPDATE OF a",
            params,
            Long::class.javaObjectType,
        )
        jdbc.update(
            "UPDATE activity SET route_status = 'PENDING' WHERE user_id = :userId AND route_status = 'OFF' " +
                "AND EXISTS (SELECT 1 FROM activity_file f WHERE f.user_id = :userId AND f.activity_id = activity.activity_id)",
            params,
        )
    }
}
