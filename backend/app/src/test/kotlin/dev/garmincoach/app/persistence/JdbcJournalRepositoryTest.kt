package dev.garmincoach.app.persistence

import dev.garmincoach.app.support.testUser
import dev.garmincoach.app.support.PersistenceTest
import dev.garmincoach.core.body.BodyPart
import dev.garmincoach.core.journal.DismissReason
import dev.garmincoach.core.journal.EntrySource
import dev.garmincoach.core.journal.JournalEntry
import dev.garmincoach.core.journal.JournalItem
import dev.garmincoach.core.journal.MomentState
import dev.garmincoach.core.journal.MomentStatus
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/** ADR 0010 section 2 and the KDoc of `JournalRepository`: every documented semantic of the adapter. */
@PersistenceTest
class JdbcJournalRepositoryTest @Autowired constructor(
    private val repository: JdbcJournalRepository,
    private val jdbc: JdbcTemplate,
) {
    private val day = LocalDate.of(2026, 11, 21)
    private val t1 = Instant.parse("2026-11-21T09:00:00Z")
    private val t2 = Instant.parse("2026-11-21T18:30:00Z")
    private val t3 = Instant.parse("2026-11-22T07:00:00Z")

    private fun entry(
        date: LocalDate = day,
        item: JournalItem = JournalItem.SAUNA,
        time: LocalTime? = null,
        parts: List<BodyPart> = emptyList(),
        source: EntrySource = EntrySource.USER,
        momentId: String? = null,
        createdAt: Instant = t1,
        updatedAt: Instant = t1,
    ) = JournalEntry(date, item, time, parts, source, momentId, createdAt, updatedAt)

    private fun labelled(id: String = "m1", item: JournalItem = JournalItem.SAUNA, at: Instant = t1) =
        MomentState(id, day, MomentStatus.LABELLED, item, null, at, at)

    private fun dismissed(id: String = "m1", reason: DismissReason? = DismissReason.NAP, at: Instant = t1) =
        MomentState(id, day, MomentStatus.DISMISSED, null, reason, at, at)

    @Test
    fun `an entry round-trips including a null time, parts in catalogue order and the minute-precision time`() {
        val withoutTime = entry(item = JournalItem.SAUNA)
        // Given out of catalogue order: stored and returned in catalogue order (LOWER_BACK comes after NECK_BACK).
        val massage = entry(
            item = JournalItem.SPORTS_MASSAGE, time = LocalTime.of(15, 10),
            parts = listOf(BodyPart.LOWER_BACK, BodyPart.NECK_BACK), createdAt = t1, updatedAt = t2,
        )

        repository.upsert(testUser(), withoutTime)
        repository.upsert(testUser(), massage)

        assertThat(repository.find(testUser(), day, JournalItem.SAUNA)).isEqualTo(withoutTime)
        assertThat(repository.find(testUser(), day, JournalItem.SPORTS_MASSAGE))
            .isEqualTo(massage.copy(parts = listOf(BodyPart.NECK_BACK, BodyPart.LOWER_BACK)))
        assertThat(repository.find(testUser(), day, JournalItem.ILL)).isNull()
    }

    @Test
    fun `an upsert on an existing entry replaces time, parts and updated_at but keeps source, moment_id and created_at`() {
        repository.upsert(testUser(), entry(item = JournalItem.PHYSIO, time = LocalTime.of(9, 0), parts = listOf(BodyPart.KNEE_LEFT), source = EntrySource.AUTO_CONFIRMED, momentId = "m1"))

        repository.upsert(testUser(), 
            entry(item = JournalItem.PHYSIO, time = null, parts = listOf(BodyPart.LOWER_BACK), source = EntrySource.USER, momentId = null, createdAt = t3, updatedAt = t2),
        )

        assertThat(repository.find(testUser(), day, JournalItem.PHYSIO)).isEqualTo(
            entry(item = JournalItem.PHYSIO, time = null, parts = listOf(BodyPart.LOWER_BACK), source = EntrySource.AUTO_CONFIRMED, momentId = "m1", createdAt = t1, updatedAt = t2),
        )
    }

    @Test
    fun `all and entriesIn are oldest first then catalogue order, and entriesIn is inclusive`() {
        val before = day.minusDays(1)
        val after = day.plusDays(1)
        repository.upsert(testUser(), entry(date = after, item = JournalItem.SAUNA))
        repository.upsert(testUser(), entry(date = day, item = JournalItem.ALCOHOL))
        repository.upsert(testUser(), entry(date = day, item = JournalItem.SPORTS_MASSAGE))
        repository.upsert(testUser(), entry(date = before, item = JournalItem.ILL))

        assertThat(repository.all(testUser()).map { it.date to it.item }).containsExactly(
            before to JournalItem.ILL, day to JournalItem.SPORTS_MASSAGE, day to JournalItem.ALCOHOL, after to JournalItem.SAUNA,
        )
        assertThat(repository.entriesIn(testUser(), day, after).map { it.date to it.item }).containsExactly(
            day to JournalItem.SPORTS_MASSAGE, day to JournalItem.ALCOHOL, after to JournalItem.SAUNA,
        )
        assertThat(repository.entriesIn(testUser(), before, before).map { it.item }).containsExactly(JournalItem.ILL)
    }

    @Test
    fun `delete removes the entry and reports false when there was none`() {
        repository.upsert(testUser(), entry(item = JournalItem.SAUNA))

        assertThat(repository.delete(testUser(), day, JournalItem.SAUNA, t2)).isTrue()
        assertThat(repository.find(testUser(), day, JournalItem.SAUNA)).isNull()
        assertThat(repository.delete(testUser(), day, JournalItem.SAUNA, t2)).isFalse()
        assertThat(repository.momentStates(testUser(), day)).isEmpty()
    }

    @Test
    fun `deleting an entry that came from a moment dismisses that moment with a null reason and the clock time`() {
        repository.label(testUser(), entry(item = JournalItem.SAUNA, source = EntrySource.AUTO_CONFIRMED, momentId = "m1"), labelled("m1", JournalItem.SAUNA, t1))

        assertThat(repository.delete(testUser(), day, JournalItem.SAUNA, t3)).isTrue()

        assertThat(repository.find(testUser(), day, JournalItem.SAUNA)).isNull()
        assertThat(repository.momentStates(testUser(), day)).containsExactly(
            MomentState("m1", day, MomentStatus.DISMISSED, item = null, reason = null, createdAt = t1, updatedAt = t3),
        )
    }

    @Test
    fun `deleting an entry without a moment leaves other moments alone`() {
        repository.dismiss(testUser(), dismissed("m9"))
        repository.upsert(testUser(), entry(item = JournalItem.SAUNA))

        repository.delete(testUser(), day, JournalItem.SAUNA, t3)

        assertThat(repository.momentStates(testUser(), day)).containsExactly(dismissed("m9"))
    }

    @Test
    fun `label inserts the entry and the LABELLED state together`() {
        val e = entry(item = JournalItem.SAUNA, source = EntrySource.AUTO_CONFIRMED, momentId = "m1")

        repository.label(testUser(), e, labelled("m1", JournalItem.SAUNA))

        assertThat(repository.find(testUser(), day, JournalItem.SAUNA)).isEqualTo(e)
        assertThat(repository.momentStates(testUser(), day)).containsExactly(labelled("m1", JournalItem.SAUNA))
    }

    @Test
    fun `label keeps an entry that already exists for the day and item unchanged, and still records the moment`() {
        val existing = entry(item = JournalItem.SAUNA, time = LocalTime.of(20, 0), source = EntrySource.USER, momentId = null)
        repository.upsert(testUser(), existing)

        repository.label(testUser(), 
            entry(item = JournalItem.SAUNA, time = null, source = EntrySource.AUTO_CONFIRMED, momentId = "m1", createdAt = t3, updatedAt = t3),
            labelled("m1", JournalItem.SAUNA, t3),
        )

        assertThat(repository.find(testUser(), day, JournalItem.SAUNA)).isEqualTo(existing)
        assertThat(repository.momentStates(testUser(), day)).containsExactly(labelled("m1", JournalItem.SAUNA, t3))
    }

    @Test
    fun `dismiss stores the reason and keeps the first created_at on a repeated dismissal`() {
        repository.dismiss(testUser(), dismissed("m1", DismissReason.NAP, t1))
        repository.dismiss(testUser(), dismissed("m1", DismissReason.OTHER, t3))
        repository.dismiss(testUser(), dismissed("m2", null, t2))

        assertThat(repository.momentStates(testUser(), day)).containsExactly(
            MomentState("m1", day, MomentStatus.DISMISSED, null, DismissReason.OTHER, createdAt = t1, updatedAt = t3),
            MomentState("m2", day, MomentStatus.DISMISSED, null, null, createdAt = t2, updatedAt = t2),
        )
    }

    @Test
    fun `momentStates returns only moments from the given date on, oldest first`() {
        repository.dismiss(testUser(), MomentState("old", day.minusDays(3), MomentStatus.DISMISSED, null, null, t1, t1))
        repository.dismiss(testUser(), MomentState("mid", day, MomentStatus.DISMISSED, null, null, t1, t1))
        repository.dismiss(testUser(), MomentState("new", day.plusDays(1), MomentStatus.DISMISSED, null, null, t1, t1))

        assertThat(repository.momentStates(testUser(), day).map { it.id }).containsExactly("mid", "new")
        assertThat(repository.momentStates(testUser(), day.plusDays(2))).isEmpty()
    }

    @Test
    fun `no timestamp comes from the database clock`() {
        repository.upsert(testUser(), entry(createdAt = t1, updatedAt = t2))

        assertThat(jdbc.queryForObject("SELECT count(*) FROM journal_entry WHERE created_at <> ?::timestamptz OR updated_at <> ?::timestamptz", Int::class.java, t1.toString(), t2.toString())).isZero()
        // ... while the entry itself is visible (ADR 0019 U4: the zero is not row-level security hiding it).
        assertThat(jdbc.queryForObject("SELECT count(*) FROM journal_entry", Int::class.java)).isEqualTo(1)
    }
}
