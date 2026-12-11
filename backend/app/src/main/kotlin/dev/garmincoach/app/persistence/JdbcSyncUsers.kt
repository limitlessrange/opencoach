package dev.garmincoach.app.persistence

import dev.garmincoach.app.scheduling.SyncUsers
import dev.garmincoach.core.model.UserId
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository

/** `app_user` is not a data table (no row-level security, ADR 0019 allow-list), so these reads need no user scope. */
@Repository
class JdbcSyncUsers(private val jdbc: JdbcClient) : SyncUsers {

    override fun enabledUserIds(): List<UserId> =
        jdbc.sql("SELECT id FROM app_user WHERE disabled_at IS NULL ORDER BY id").query(Long::class.java).list().map { UserId(checkNotNull(it)) }

    override fun allUserIds(): List<UserId> =
        jdbc.sql("SELECT id FROM app_user ORDER BY id").query(Long::class.java).list().map { UserId(checkNotNull(it)) }

    override fun isEnabled(userId: UserId): Boolean =
        jdbc.sql("SELECT count(*) FROM app_user WHERE id = :id AND disabled_at IS NULL")
            .param("id", userId.value)
            .query(Long::class.java)
            .single() > 0

    override fun ownerId(): UserId? =
        jdbc.sql("SELECT id FROM app_user ORDER BY id LIMIT 1").query(Long::class.java).optional().map(::UserId).orElse(null)
}
