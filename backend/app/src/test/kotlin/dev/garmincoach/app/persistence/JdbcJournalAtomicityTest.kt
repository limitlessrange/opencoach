package dev.garmincoach.app.persistence

import dev.garmincoach.app.support.testUser
import dev.garmincoach.app.support.PersistenceTest
import dev.garmincoach.app.support.TestDatabase
import dev.garmincoach.core.journal.EntrySource
import dev.garmincoach.core.journal.JournalEntry
import dev.garmincoach.core.journal.JournalItem
import dev.garmincoach.core.journal.MomentState
import dev.garmincoach.core.journal.MomentStatus
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.dao.DataAccessException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.time.LocalDate

/**
 * `delete` and `label` are each ONE transaction (KDoc of `JournalRepository`). Not transactional itself (the test must
 * not supply the transaction), so it cleans up its own rows and trigger.
 */
@PersistenceTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class JdbcJournalAtomicityTest @Autowired constructor(
    private val repository: JdbcJournalRepository,
    private val jdbc: JdbcTemplate,
    private val postgres: TestDatabase,
) {
    private val day = LocalDate.of(2026, 11, 21)
    private val t1 = Instant.parse("2026-11-21T09:00:00Z")
    private val t2 = Instant.parse("2026-11-22T07:00:00Z")

    /** DDL needs the owner: the app role (ADR 0019) may not create functions or triggers. */
    private val owner: JdbcTemplate get() = postgres.owner

    @AfterEach
    fun cleanUp() {
        owner.execute("DROP TRIGGER IF EXISTS fail_moment ON journal_moment")
        owner.execute("DROP FUNCTION IF EXISTS fail_moment()")
        jdbc.update("DELETE FROM journal_entry WHERE calendar_date = ?", day)
        jdbc.update("DELETE FROM journal_moment WHERE calendar_date = ?", day)
    }

    private fun entry(momentId: String?) = JournalEntry(day, JournalItem.SAUNA, null, emptyList(), EntrySource.AUTO_CONFIRMED, momentId, t1, t1)

    private fun count(table: String) = jdbc.queryForObject("SELECT count(*) FROM $table WHERE calendar_date = ?", Int::class.java, day)

    @Test
    fun `a label whose moment upsert fails leaves no entry behind`() {
        // LABELLED without an item violates the table CHECK, after the entry insert has already run.
        val invalid = MomentState("m1", day, MomentStatus.LABELLED, item = null, reason = null, createdAt = t1, updatedAt = t1)

        assertThatThrownBy { repository.label(testUser(), entry("m1"), invalid) }.isInstanceOf(DataAccessException::class.java)

        assertThat(count("journal_entry")).isZero()
        assertThat(count("journal_moment")).isZero()
        // The same counts see a label that succeeds (the zeros are not row-level security hiding rows, ADR 0019 U4).
        repository.label(testUser(), entry("m1"), invalid.copy(item = JournalItem.SAUNA))
        assertThat(count("journal_entry")).isEqualTo(1)
        assertThat(count("journal_moment")).isEqualTo(1)
    }

    @Test
    fun `a delete whose moment dismissal fails keeps the entry`() {
        repository.label(testUser(), entry("m1"), MomentState("m1", day, MomentStatus.LABELLED, JournalItem.SAUNA, null, t1, t1))
        owner.execute(
            "CREATE FUNCTION fail_moment() RETURNS trigger LANGUAGE plpgsql AS \$\$ BEGIN RAISE EXCEPTION 'blocked'; END \$\$",
        )
        owner.execute("CREATE TRIGGER fail_moment BEFORE UPDATE ON journal_moment FOR EACH ROW EXECUTE FUNCTION fail_moment()")

        assertThatThrownBy { repository.delete(testUser(), day, JournalItem.SAUNA, t2) }.isInstanceOf(DataAccessException::class.java)

        assertThat(count("journal_entry")).isEqualTo(1)
        assertThat(jdbc.queryForObject("SELECT status FROM journal_moment WHERE moment_id = 'm1'", String::class.java)).isEqualTo("LABELLED")
    }
}
