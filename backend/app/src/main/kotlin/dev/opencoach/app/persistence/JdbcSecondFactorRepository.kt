package dev.opencoach.app.persistence

import dev.opencoach.app.auth.SecondFactorRepository
import dev.opencoach.app.auth.SecondFactorRow
import dev.opencoach.app.auth.SealedValue
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset

/**
 * Tables `second_factor` and `recovery_code` (V63): login data like `auth_session`, no row-level security. Every "used once" rule is a single
 * conditional UPDATE, so one changed row is the whole judge between two parallel requests.
 */
@Repository
class JdbcSecondFactorRepository(private val jdbc: JdbcClient) : SecondFactorRepository {

    override fun find(userId: Long): SecondFactorRow? =
        jdbc.sql("SELECT user_id, secret_nonce, secret_ciphertext, created_at, confirmed_at, last_used_step FROM second_factor WHERE user_id = :id")
            .param("id", userId)
            .query { rs, _ ->
                SecondFactorRow(
                    userId = rs.getLong("user_id"),
                    secret = SealedValue(rs.getBytes("secret_nonce"), rs.getBytes("secret_ciphertext")),
                    createdAt = rs.getObject("created_at", OffsetDateTime::class.java).toInstant(),
                    confirmedAt = rs.getObject("confirmed_at", OffsetDateTime::class.java)?.toInstant(),
                    lastUsedStep = rs.getLong("last_used_step").takeUnless { rs.wasNull() },
                )
            }.optional().orElse(null)

    override fun recoveryCodesLeft(userId: Long): Int =
        jdbc.sql("SELECT count(*) FROM recovery_code WHERE user_id = :id AND used_at IS NULL").param("id", userId).query(Int::class.java).single()

    override fun usersWithSecondFactor(userIds: Collection<Long>): Set<Long> {
        if (userIds.isEmpty()) return emptySet()
        return jdbc.sql("SELECT user_id FROM second_factor WHERE confirmed_at IS NOT NULL AND user_id IN (:ids)")
            .param("ids", userIds.toList()).query(Long::class.java).list().filterNotNull().toSet()
    }

    override fun start(userId: Long, secret: SealedValue, at: Instant): Boolean =
        jdbc.sql(
            """
            INSERT INTO second_factor (user_id, secret_nonce, secret_ciphertext, created_at)
            VALUES (:id, :nonce, :ciphertext, :at)
            ON CONFLICT (user_id) DO UPDATE
               SET secret_nonce = EXCLUDED.secret_nonce, secret_ciphertext = EXCLUDED.secret_ciphertext, created_at = EXCLUDED.created_at, last_used_step = NULL
             WHERE second_factor.confirmed_at IS NULL
            """.trimIndent(),
        ).param("id", userId).param("nonce", secret.nonce).param("ciphertext", secret.ciphertext).param("at", at.utc()).update() > 0

    @Transactional
    override fun confirm(userId: Long, step: Long, at: Instant, startedNotBefore: Instant, checkedNonce: ByteArray, recoveryCodeHashes: List<String>): Boolean {
        // secret_nonce: the code was proved against the secret with this nonce; a setup that replaced it in between turns nothing on.
        val turnedOn = jdbc.sql(
            """
            UPDATE second_factor SET confirmed_at = :at, last_used_step = :step
             WHERE user_id = :id AND confirmed_at IS NULL AND created_at >= :notBefore AND secret_nonce = :nonce AND (last_used_step IS NULL OR last_used_step < :step)
            """.trimIndent(),
        ).param("at", at.utc()).param("step", step).param("id", userId).param("notBefore", startedNotBefore.utc()).param("nonce", checkedNonce).update()
        if (turnedOn == 0) return false
        replaceRecoveryCodes(userId, recoveryCodeHashes)
        return true
    }

    override fun useStep(userId: Long, step: Long): Boolean =
        jdbc.sql(
            """
            UPDATE second_factor SET last_used_step = :step
             WHERE user_id = :id AND confirmed_at IS NOT NULL AND (last_used_step IS NULL OR last_used_step < :step)
            """.trimIndent(),
        ).param("step", step).param("id", userId).update() > 0

    override fun useRecoveryCode(userId: Long, hash: String, at: Instant): Boolean =
        jdbc.sql("UPDATE recovery_code SET used_at = :at WHERE user_id = :id AND code_sha256 = :hash AND used_at IS NULL")
            .param("at", at.utc()).param("id", userId).param("hash", hash).update() > 0

    @Transactional
    override fun replaceRecoveryCodes(userId: Long, hashes: List<String>) {
        // The row lock makes two parallel replacements one after the other: the second DELETE sees the first one's new rows (never 20 live codes).
        jdbc.sql("SELECT user_id FROM second_factor WHERE user_id = :id FOR UPDATE").param("id", userId).query(Long::class.java).list()
        jdbc.sql("DELETE FROM recovery_code WHERE user_id = :id").param("id", userId).update()
        for (hash in hashes) {
            jdbc.sql("INSERT INTO recovery_code (user_id, code_sha256) VALUES (:id, :hash)").param("id", userId).param("hash", hash).update()
        }
    }

    @Transactional
    override fun clear(userId: Long) {
        // Same lock order everywhere: second_factor first (replaceRecoveryCodes locks that row first), then recovery_code.
        jdbc.sql("DELETE FROM second_factor WHERE user_id = :id").param("id", userId).update()
        jdbc.sql("DELETE FROM recovery_code WHERE user_id = :id").param("id", userId).update()
    }

    private fun Instant.utc(): OffsetDateTime = OffsetDateTime.ofInstant(this, ZoneOffset.UTC)
}
