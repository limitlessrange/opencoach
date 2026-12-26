package dev.opencoach.app.persistence

import dev.opencoach.app.config.UserScopeConfiguration
import dev.opencoach.app.integrations.PushDeviceResult
import dev.opencoach.app.scope.UserScope
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.core.model.UserId
import dev.opencoach.core.planner.port.BusyInterval
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest
import org.springframework.context.annotation.Import
import org.springframework.dao.DataAccessException
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.util.UUID

/** V24 (ADR 0023 section 6) on a real Postgres: the kind/secret CHECK, the install id's uniqueness per user, and the atomic replace. */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(PostgresTestContainer::class, UserScopeConfiguration::class, JdbcIntegrationRepository::class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class DeviceCalendarTablesTest @Autowired constructor(
    private val integrations: JdbcIntegrationRepository,
    private val postgres: TestDatabase,
) {
    private val now = Instant.parse("2026-11-29T10:00:00Z")
    private val install = UUID.fromString("0b5e8f0e-1111-4222-8333-444455556666")
    private var a = 0L
    private var b = 0L

    private fun user(name: String): Long = checkNotNull(
        postgres.owner.queryForObject(
            "INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, 'h', 'USER', now()) " +
                "ON CONFLICT (username) DO UPDATE SET username = EXCLUDED.username RETURNING id",
            Long::class.java, name,
        ),
    )

    @BeforeEach
    fun setUp() {
        clean()
        a = user("device-a")
        b = user("device-b")
    }

    @AfterEach
    fun clean() {
        listOf("calendar_busy", "calendar_feed", "calendar_device_removed", "integration_secret").forEach { postgres.owner.update("DELETE FROM $it") }
    }

    private fun insertFeed(user: Long, kind: String, secretRef: String?, installId: UUID?) = postgres.owner.update(
        "INSERT INTO calendar_feed (user_id, label, secret_ref, kind, install_id, status, created_at) VALUES (?, 'x', ?, ?, ?, 'OK', now())",
        user, secretRef, kind, installId,
    )

    private fun busy(startHour: Int, endHour: Int) =
        BusyInterval(Instant.parse("2026-12-01T00:00:00Z").plusSeconds(startHour * 3600L), Instant.parse("2026-12-01T00:00:00Z").plusSeconds(endHour * 3600L), false)

    private fun push(user: Long, intervals: List<BusyInterval>, id: UUID = install) = UserScope.run(user) {
        integrations.pushDevice(
            UserId(user), id, "iPhone", Instant.parse("2026-11-29T00:00:00Z"), Instant.parse("2026-12-20T00:00:00Z"), intervals, 3, now,
        )
    }

    @Test
    fun `an ICS row needs a secret and a DEVICE row must not have one`() {
        postgres.owner.update("INSERT INTO integration_secret (user_id, ref, kind, nonce, ciphertext, created_at) VALUES (?, 's', 'CALENDAR_FEED', ?, ?, now())", a, ByteArray(12), ByteArray(4))

        assertThat(insertFeed(a, "DEVICE", null, install)).isEqualTo(1)
        assertThat(insertFeed(a, "ICS", "s", null)).isEqualTo(1)
        assertThatThrownBy { insertFeed(a, "ICS", null, null) }.isInstanceOf(DataAccessException::class.java).hasStackTraceContaining("calendar_feed_kind_secret")
        assertThatThrownBy { insertFeed(a, "DEVICE", "s", UUID.randomUUID()) }.isInstanceOf(DataAccessException::class.java).hasStackTraceContaining("calendar_feed_kind_secret")
        assertThatThrownBy { insertFeed(a, "OTHER", null, null) }.isInstanceOf(DataAccessException::class.java).hasStackTraceContaining("kind")
    }

    @Test
    fun `an install id is unique per user, and the same id under another user is another source`() {
        insertFeed(a, "DEVICE", null, install)

        assertThatThrownBy { insertFeed(a, "DEVICE", null, install) }.isInstanceOf(DataAccessException::class.java).hasStackTraceContaining("calendar_feed_install_idx")
        assertThat(insertFeed(b, "DEVICE", null, install)).isEqualTo(1)
    }

    @Test
    fun `deleting a device source remembers its install id for that user only, and a push with it is refused`() {
        val id = (push(a, listOf(busy(9, 10))) as PushDeviceResult.Pushed).feed.id
        UserScope.run(a) { assertThat(integrations.deleteFeed(UserId(a), id, now)).isTrue() }

        UserScope.run(a) { assertThat(integrations.isDeviceRemoved(UserId(a), install)).isTrue() }
        UserScope.run(b) { assertThat(integrations.isDeviceRemoved(UserId(b), install)).isFalse() }
        assertThat(push(a, listOf(busy(9, 10)))).isEqualTo(PushDeviceResult.Removed)
        assertThat(push(b, listOf(busy(9, 10)))).isInstanceOf(PushDeviceResult.Pushed::class.java)
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM calendar_busy WHERE user_id = ?", Long::class.java, a)).isZero()
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM calendar_feed WHERE user_id = ?", Long::class.java, a)).isZero()
    }

    @Test
    fun `the sport column takes the nine kinds and nothing else`() {
        push(a, listOf(busy(9, 10)))
        for (kind in listOf("YOGA", "MOBILITY", "RUN", "STRENGTH", "CYCLING", "SWIM", "WALK", "BASKETBALL", "OTHER")) {
            assertThat(postgres.owner.update("UPDATE calendar_busy SET sport = ? WHERE user_id = ?", kind, a)).isEqualTo(1)
        }
        assertThatThrownBy { postgres.owner.update("UPDATE calendar_busy SET sport = 'yoga' WHERE user_id = ?", a) }.isInstanceOf(DataAccessException::class.java)
        assertThatThrownBy { postgres.owner.update("UPDATE calendar_busy SET sport = 'CURLING' WHERE user_id = ?", a) }.isInstanceOf(DataAccessException::class.java)
    }

    @Test
    fun `a push that fails half way leaves the old intervals and creates nothing`() {
        push(a, listOf(busy(9, 10)))
        val before = postgres.owner.queryForList("SELECT starts_at::text FROM calendar_busy WHERE user_id = ?", String::class.java, a)
        assertThat(before).hasSize(1)

        // The second interval breaks the table's CHECK (ends_at > starts_at) after the old rows were deleted and the first new one was inserted.
        assertThatThrownBy { push(a, listOf(busy(12, 13), busy(15, 14))) }.isInstanceOf(DataAccessException::class.java)
        assertThatThrownBy { push(a, listOf(busy(15, 14)), id = UUID.randomUUID()) }.isInstanceOf(DataAccessException::class.java)

        assertThat(postgres.owner.queryForList("SELECT starts_at::text FROM calendar_busy WHERE user_id = ?", String::class.java, a)).isEqualTo(before)
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM calendar_feed WHERE user_id = ?", Long::class.java, a)).isEqualTo(1L)
    }
}
