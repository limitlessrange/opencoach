package dev.opencoach.app.persistence

import dev.opencoach.app.config.UserScopeConfiguration
import dev.opencoach.app.scope.UserScope
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.core.model.UserId
import dev.opencoach.core.chat.PartOfDay
import dev.opencoach.core.chat.port.DailyNote
import dev.opencoach.core.chat.port.NoteStatus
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
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.time.LocalDate

/**
 * V31 (ADR 0027 section 4) on a real Postgres: row-level security of `coach_daily_note` on the app's DataSource, the user-first
 * key, the READY/text and part-of-day checks, "insert only if absent", the 14-day retention and the user-delete cascade.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(PostgresTestContainer::class, UserScopeConfiguration::class, JdbcDailyNoteRepository::class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class CoachDailyNoteTableTest @Autowired constructor(
    private val jdbc: JdbcTemplate,
    private val notes: JdbcDailyNoteRepository,
    private val postgres: TestDatabase,
) {
    private val day = LocalDate.parse("2026-11-30")
    private val now = Instant.parse("2026-11-30T09:00:00Z")
    private var a = 0L
    private var b = 0L

    private fun user(name: String): Long = checkNotNull(
        postgres.owner.queryForObject(
            "INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, 'h', 'USER', now()) ON CONFLICT (username) DO UPDATE SET username = EXCLUDED.username RETURNING id",
            Long::class.java, name,
        ),
    )

    @BeforeEach
    fun setUp() {
        clean()
        a = user("note-a")
        b = user("note-b")
    }

    @AfterEach
    fun clean() {
        postgres.owner.update("DELETE FROM coach_daily_note")
    }

    private fun ready(date: LocalDate = day, part: PartOfDay = PartOfDay.MORNING, text: String = "Rustig aan.", at: Instant = now) =
        DailyNote(date, part, NoteStatus.READY, text, at)

    private fun count(user: Long): Long = checkNotNull(postgres.owner.queryForObject("SELECT count(*) FROM coach_daily_note WHERE user_id = ?", Long::class.java, user))

    @Test
    fun `without a scope no note is visible and no write gets through, with a scope only the own notes are`() {
        UserScope.run(a) { notes.writeIfAbsent(UserId(a), ready(text = "van a"), day.minusDays(14)) }
        UserScope.run(b) { notes.writeIfAbsent(UserId(b), ready(text = "van b"), day.minusDays(14)) }

        assertThat(jdbc.queryForObject("SELECT count(*) FROM coach_daily_note", Long::class.java)).isZero()
        assertThat(jdbc.update("DELETE FROM coach_daily_note")).isZero()
        UserScope.run(a) {
            assertThat(notes.find(UserId(a), day, PartOfDay.MORNING)?.text).isEqualTo("van a")
            assertThat(notes.find(UserId(b), day, PartOfDay.MORNING)).describedAs("naming B does not show B's note").isNull()
            assertThat(notes.latestReady(UserId(b), day)).isNull()
            assertThatThrownBy {
                jdbc.update("INSERT INTO coach_daily_note (user_id, note_date, part_of_day, status, text, written_at) VALUES (?, '2026-11-30', 'EVENING', 'READY', 'x', now())", b)
            }.isInstanceOf(DataAccessException::class.java)
        }
        assertThat(count(b)).isEqualTo(1)
    }

    @Test
    fun `a note is stored once per user, date and part of day, the first one wins, and the same key can exist for two users`() {
        assertThat(UserScope.run(a) { notes.writeIfAbsent(UserId(a), ready(text = "eerste"), day.minusDays(14)) }).isTrue()
        assertThat(UserScope.run(a) { notes.writeIfAbsent(UserId(a), DailyNote(day, PartOfDay.MORNING, NoteStatus.FAILED, null, now), day.minusDays(14)) }).isFalse()
        assertThat(UserScope.run(b) { notes.writeIfAbsent(UserId(b), ready(text = "van b"), day.minusDays(14)) }).isTrue()

        assertThat(UserScope.run(a) { notes.find(UserId(a), day, PartOfDay.MORNING) }).matches { it?.status == NoteStatus.READY && it.text == "eerste" }
    }

    @Test
    fun `JdbcDailyNoteRepository stores and reads the asked activity, lists the asked ids of other notes and whether another row of the date asked, only the user's`() {
        val keep = day.minusDays(14)
        UserScope.run(a) {
            notes.writeIfAbsent(UserId(a), DailyNote(day, PartOfDay.MORNING, NoteStatus.READY, "Hoe ging het hardlopen?", now, feelAskActivityId = 7101), keep)
            notes.writeIfAbsent(UserId(a), DailyNote(day.minusDays(1), PartOfDay.EVENING, NoteStatus.READY, "Gisteren.", now, feelAskActivityId = 7090), keep)
            notes.writeIfAbsent(UserId(a), ready(part = PartOfDay.AFTERNOON, text = "Zonder vraag."), keep)
        }
        UserScope.run(b) { notes.writeIfAbsent(UserId(b), DailyNote(day, PartOfDay.MORNING, NoteStatus.READY, "Van b.", now, feelAskActivityId = 9999), keep) }

        UserScope.run(a) {
            assertThat(notes.find(UserId(a), day, PartOfDay.MORNING)?.feelAskActivityId).isEqualTo(7101L)
            assertThat(notes.find(UserId(a), day, PartOfDay.AFTERNOON)?.feelAskActivityId).describedAs("a note that asked nothing reads back null").isNull()
            assertThat(notes.askedFeelIds(UserId(a), day, PartOfDay.AFTERNOON)).describedAs("other notes' asks, never B's 9999").containsExactlyInAnyOrder(7101L, 7090L)
            assertThat(notes.askedFeelIds(UserId(a), day, PartOfDay.MORNING)).describedAs("the note being written is excluded").containsExactly(7090L)
            assertThat(notes.askedFeelIds(UserId(b), day, PartOfDay.EVENING)).describedAs("naming B under A's scope shows nothing").isEmpty()
            assertThat(notes.askedOnDate(UserId(a), day, PartOfDay.AFTERNOON)).describedAs("the morning row of that date asked").isTrue()
            assertThat(notes.askedOnDate(UserId(a), day, PartOfDay.MORNING)).describedAs("only the row itself and a row that asked nothing: the date has not asked elsewhere").isFalse()
            assertThat(notes.askedOnDate(UserId(a), day.minusDays(1), PartOfDay.EVENING)).describedAs("its own row does not count").isFalse()
            assertThat(notes.askedOnDate(UserId(a), day.minusDays(1), PartOfDay.MORNING)).describedAs("another date's ask counts for that date only: the evening row asked").isTrue()
            assertThat(notes.askedOnDate(UserId(a), day.plusDays(1), PartOfDay.MORNING)).isFalse()
            assertThat(notes.askedOnDate(UserId(b), day, PartOfDay.AFTERNOON)).describedAs("naming B under A's scope shows nothing").isFalse()
        }
        UserScope.run(b) {
            assertThat(notes.askedFeelIds(UserId(b), day, PartOfDay.EVENING)).containsExactly(9999L)
            assertThat(notes.askedOnDate(UserId(b), day, PartOfDay.AFTERNOON)).isTrue()
        }

        // A rewrite stores the new record (or none), as the row is replaced.
        UserScope.run(a) {
            assertThat(notes.replace(UserId(a), DailyNote(day, PartOfDay.MORNING, NoteStatus.READY, "Nieuw.", now.plusSeconds(1800)), now, keep)).isTrue()
            assertThat(notes.find(UserId(a), day, PartOfDay.MORNING)?.feelAskActivityId).isNull()
        }
    }

    @Test
    fun `replace stores the carried asked id`() {
        val keep = day.minusDays(14)
        UserScope.run(a) { notes.writeIfAbsent(UserId(a), DailyNote(day, PartOfDay.MORNING, NoteStatus.READY, "Hoe ging het?", now, feelAskActivityId = 7101), keep) }

        UserScope.run(a) {
            assertThat(notes.replace(UserId(a), DailyNote(day, PartOfDay.MORNING, NoteStatus.FAILED, null, now.plusSeconds(1800), feelAskActivityId = 7101), now, keep)).isTrue()
            assertThat(notes.find(UserId(a), day, PartOfDay.MORNING)).matches { it?.status == NoteStatus.FAILED && it.feelAskActivityId == 7101L }
            assertThat(notes.askedFeelIds(UserId(a), day, PartOfDay.AFTERNOON)).describedAs("the carried id still counts as asked").containsExactly(7101L)
        }
    }

    @Test
    fun `the schema refuses a READY note without text, a FAILED note with text and the night`() {
        fun insert(part: String, status: String, text: String?) =
            postgres.owner.update("INSERT INTO coach_daily_note (user_id, note_date, part_of_day, status, text, written_at) VALUES (?, '2026-11-30', ?, ?, ?, now())", a, part, status, text)

        assertThatThrownBy { insert("MORNING", "READY", null) }.isInstanceOf(DataAccessException::class.java)
        assertThatThrownBy { insert("MORNING", "FAILED", "x") }.isInstanceOf(DataAccessException::class.java)
        assertThatThrownBy { insert("NIGHT", "FAILED", null) }.isInstanceOf(DataAccessException::class.java)
        assertThat(insert("MORNING", "FAILED", null)).isEqualTo(1)
    }

    @Test
    fun `writing a note deletes the notes older than 14 days of that user only`() {
        listOf(a, b).forEach { u ->
            postgres.owner.update(
                "INSERT INTO coach_daily_note (user_id, note_date, part_of_day, status, text, written_at) VALUES (?, ?, 'EVENING', 'READY', 'oud', now()), (?, ?, 'EVENING', 'READY', 'net goed', now())",
                u, day.minusDays(15), u, day.minusDays(14),
            )
        }

        UserScope.run(a) { notes.writeIfAbsent(UserId(a), ready(), day.minusDays(14)) }

        assertThat(postgres.owner.queryForList("SELECT note_date FROM coach_daily_note WHERE user_id = ? ORDER BY note_date", LocalDate::class.java, a))
            .containsExactly(day.minusDays(14), day)
        assertThat(count(b)).describedAs("B's old note stays until B writes").isEqualTo(2)
    }

    @Test
    fun `the latest READY note of the day is the newest one, and a FAILED one is never returned`() {
        UserScope.run(a) {
            notes.writeIfAbsent(UserId(a), ready(part = PartOfDay.MORNING, text = "ochtend", at = now), day.minusDays(14))
            notes.writeIfAbsent(UserId(a), ready(part = PartOfDay.AFTERNOON, text = "middag", at = now.plusSeconds(3 * 3600)), day.minusDays(14))
            notes.writeIfAbsent(UserId(a), DailyNote(day, PartOfDay.EVENING, NoteStatus.FAILED, null, now.plusSeconds(9 * 3600)), day.minusDays(14))
        }

        assertThat(UserScope.run(a) { notes.latestReady(UserId(a), day) }?.text).isEqualTo("middag")
        assertThat(UserScope.run(a) { notes.latestReady(UserId(a), day.plusDays(1)) }).isNull()
    }

    @Test
    fun `a rewrite replaces the row only while its written_at is the one the rewrite started from, and is isolated per user`() {
        UserScope.run(a) { notes.writeIfAbsent(UserId(a), ready(text = "oud", at = now), day.minusDays(14)) }
        UserScope.run(b) { notes.writeIfAbsent(UserId(b), ready(text = "van b", at = now), day.minusDays(14)) }
        val later = now.plusSeconds(3600)

        val replaced = UserScope.run(a) { notes.replace(UserId(a), ready(text = "nieuw", at = later), now, day.minusDays(14)) }
        val stale = UserScope.run(a) { notes.replace(UserId(a), DailyNote(day, PartOfDay.MORNING, NoteStatus.FAILED, null, later.plusSeconds(60)), now, day.minusDays(14)) }

        assertThat(replaced).isTrue()
        assertThat(stale).describedAs("a rewrite that started from an older row never overwrites the newer one").isFalse()
        assertThat(UserScope.run(a) { notes.find(UserId(a), day, PartOfDay.MORNING) }).isEqualTo(ready(text = "nieuw", at = later))
        assertThat(UserScope.run(b) { notes.find(UserId(b), day, PartOfDay.MORNING)?.text }).isEqualTo("van b")
        assertThat(count(a)).isEqualTo(1)
        assertThat(UserScope.run(a) { notes.replace(UserId(a), DailyNote(day, PartOfDay.MORNING, NoteStatus.FAILED, null, later.plusSeconds(120)), later, day.minusDays(14)) }).isTrue()
        assertThat(UserScope.run(a) { notes.find(UserId(a), day, PartOfDay.MORNING) }).matches { it?.status == NoteStatus.FAILED && it.text == null }
    }

    @Test
    fun `deleting a user removes their notes only`() {
        UserScope.run(a) { notes.writeIfAbsent(UserId(a), ready(), day.minusDays(14)) }
        UserScope.run(b) { notes.writeIfAbsent(UserId(b), ready(), day.minusDays(14)) }

        postgres.owner.update("DELETE FROM app_user WHERE id = ?", a)

        assertThat(count(a)).isZero()
        assertThat(count(b)).isEqualTo(1)
    }
}
