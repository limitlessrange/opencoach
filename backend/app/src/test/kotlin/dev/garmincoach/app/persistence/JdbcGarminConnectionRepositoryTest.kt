package dev.garmincoach.app.persistence

import dev.garmincoach.app.support.testUser
import dev.garmincoach.app.connection.ConnectionMetadata
import dev.garmincoach.app.connection.JdbcGarminConnectionRepository
import dev.garmincoach.app.support.PersistenceTest
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Import
import org.springframework.dao.DuplicateKeyException
import org.springframework.jdbc.core.JdbcTemplate
import java.time.Instant
import java.time.LocalDate

/** Migration V3 and the `garmin_connection` repository (ADR 0002 section 1). */
@PersistenceTest
@Import(JdbcGarminConnectionRepository::class)
class JdbcGarminConnectionRepositoryTest {
    @Autowired lateinit var repository: JdbcGarminConnectionRepository
    @Autowired lateinit var jdbc: JdbcTemplate

    private val at = Instant.parse("2026-11-18T10:00:00Z")

    @Test
    fun `an empty table reads as empty metadata`() {
        assertThat(repository.find(testUser())).isEqualTo(ConnectionMetadata())
    }

    @Test
    fun `markKeySet stores the time and the expiry`() {
        repository.markKeySet(testUser(), at, LocalDate.parse("2027-01-31"))

        assertThat(repository.find(testUser())).isEqualTo(ConnectionMetadata(keySetAt = at, expiresOn = LocalDate.parse("2027-01-31")))
    }

    @Test
    fun `markRejected works without a row and markKeySet clears it again`() {
        repository.markRejected(testUser(), at, "Token endpoint was rejected with HTTP 401", at)
        assertThat(repository.find(testUser())).isEqualTo(ConnectionMetadata(rejectedAt = at, rejectedReason = "Token endpoint was rejected with HTTP 401"))

        repository.markKeySet(testUser(), at.plusSeconds(60), null)

        assertThat(repository.find(testUser())).isEqualTo(ConnectionMetadata(keySetAt = at.plusSeconds(60)))
    }

    @Test
    fun `markRejected keeps the key metadata`() {
        repository.markKeySet(testUser(), at, LocalDate.parse("2027-01-31"))

        repository.markRejected(testUser(), at.plusSeconds(5), "rejected", at.plusSeconds(5))

        assertThat(repository.find(testUser())).isEqualTo(
            ConnectionMetadata(keySetAt = at, expiresOn = LocalDate.parse("2027-01-31"), rejectedAt = at.plusSeconds(5), rejectedReason = "rejected"),
        )
    }

    @Test
    fun `a rejection from a call that began before the key was saved is dropped, one from a later call counts`() {
        repository.markKeySet(testUser(), at, null)

        // the 401 for the OLD key arrives after the PUT, but its call began before it
        repository.markRejected(testUser(), at.plusSeconds(1), "old key", callStartedAt = at.minusSeconds(2))

        assertThat(repository.find(testUser())).isEqualTo(ConnectionMetadata(keySetAt = at))

        repository.markRejected(testUser(), at.plusSeconds(3), "new key", callStartedAt = at)

        assertThat(repository.find(testUser())).isEqualTo(ConnectionMetadata(keySetAt = at, rejectedAt = at.plusSeconds(3), rejectedReason = "new key"))
    }

    @Test
    fun `markAccepted clears a rejection recorded at or before the successful call began, and nothing else`() {
        repository.markKeySet(testUser(), at, LocalDate.parse("2027-01-31"))
        repository.markRejected(testUser(), at.plusSeconds(10), "rejected", callStartedAt = at)

        repository.markAccepted(testUser(), callStartedAt = at.plusSeconds(5))
        assertThat(repository.find(testUser()).rejectedAt).describedAs("rejection newer than the call").isEqualTo(at.plusSeconds(10))

        repository.markAccepted(testUser(), callStartedAt = at.plusSeconds(10))

        assertThat(repository.find(testUser())).isEqualTo(ConnectionMetadata(keySetAt = at, expiresOn = LocalDate.parse("2027-01-31")))
    }

    @Test
    fun `markAccepted without a row does nothing`() {
        repository.markAccepted(testUser(), at)

        assertThat(jdbc.queryForObject("SELECT count(*) FROM garmin_connection", Int::class.java)).isZero()
        // The same count sees a row once there is one (the zero above is not row-level security hiding it).
        repository.markKeySet(testUser(), at, null)
        assertThat(jdbc.queryForObject("SELECT count(*) FROM garmin_connection", Int::class.java)).isEqualTo(1)
    }

    @Test
    fun `clear forgets everything`() {
        repository.markKeySet(testUser(), at, LocalDate.parse("2027-01-31"))
        assertThat(jdbc.queryForObject("SELECT count(*) FROM garmin_connection", Int::class.java)).isEqualTo(1)

        repository.clear(testUser())

        assertThat(repository.find(testUser())).isEqualTo(ConnectionMetadata())
        assertThat(jdbc.queryForObject("SELECT count(*) FROM garmin_connection", Int::class.java)).isZero()
    }

    @Test
    fun `the table holds a single row per user`() {
        repository.markKeySet(testUser(), at, null)
        assertThat(jdbc.queryForObject("SELECT count(*) FROM garmin_connection", Int::class.java)).isEqualTo(1)

        // The second row of the same user hits the primary key, not a NOT NULL or row-level-security check.
        assertThatThrownBy { jdbc.update("INSERT INTO garmin_connection (user_id, key_set_at) VALUES (?, now())", testUser().value) }
            .isInstanceOf(DuplicateKeyException::class.java)
            .hasMessageContaining("\"garmin_connection_pkey\"")
    }

    @Test
    fun `no column can hold a key`() {
        val columns = jdbc.queryForList(
            "SELECT column_name FROM information_schema.columns WHERE table_name = 'garmin_connection' ORDER BY column_name",
            String::class.java,
        )

        assertThat(columns).containsExactly("expires_on", "key_set_at", "rejected_at", "rejected_reason", "user_id")
    }
}
