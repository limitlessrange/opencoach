package dev.garmincoach.app.persistence

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.planner.PartOfDay
import dev.garmincoach.core.port.DailyNote
import dev.garmincoach.core.port.DailyNoteRepository
import dev.garmincoach.core.port.NoteStatus
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.sql.ResultSet
import java.time.Instant
import java.time.LocalDate

/** `coach_daily_note` of V31 and V48 (ADR 0027 section 4, N6). Every statement names `user_id` itself (ADR 0019). */
@Repository
class JdbcDailyNoteRepository(private val jdbc: NamedParameterJdbcTemplate) : DailyNoteRepository {

    override fun find(userId: UserId, date: LocalDate, part: PartOfDay): DailyNote? = jdbc.query(
        "SELECT note_date, part_of_day, status, text, written_at, feel_ask_activity_id FROM coach_daily_note WHERE user_id = :userId AND note_date = :date AND part_of_day = :part",
        mapOf("userId" to userId.value, "date" to date, "part" to part.name),
    ) { rs, _ -> note(rs) }.firstOrNull()

    override fun latestReady(userId: UserId, date: LocalDate): DailyNote? = jdbc.query(
        """
        SELECT note_date, part_of_day, status, text, written_at, feel_ask_activity_id FROM coach_daily_note
        WHERE user_id = :userId AND note_date = :date AND status = 'READY'
        ORDER BY written_at DESC LIMIT 1
        """.trimIndent(),
        mapOf("userId" to userId.value, "date" to date),
    ) { rs, _ -> note(rs) }.firstOrNull()

    override fun askedFeelIds(userId: UserId, date: LocalDate, part: PartOfDay): Set<Long> = jdbc.query(
        """
        SELECT feel_ask_activity_id FROM coach_daily_note
        WHERE user_id = :userId AND feel_ask_activity_id IS NOT NULL AND NOT (note_date = :date AND part_of_day = :part)
        """.trimIndent(),
        mapOf("userId" to userId.value, "date" to date, "part" to part.name),
    ) { rs, _ -> rs.getLong("feel_ask_activity_id") }.toSet()

    override fun askedOnDate(userId: UserId, date: LocalDate, part: PartOfDay): Boolean = jdbc.queryForObject(
        """
        SELECT EXISTS (
            SELECT 1 FROM coach_daily_note
            WHERE user_id = :userId AND note_date = :date AND part_of_day <> :part AND feel_ask_activity_id IS NOT NULL
        )
        """.trimIndent(),
        mapOf("userId" to userId.value, "date" to date, "part" to part.name),
        Boolean::class.java,
    ) ?: false

    @Transactional
    override fun writeIfAbsent(userId: UserId, note: DailyNote, retainFrom: LocalDate): Boolean {
        jdbc.queryForList("SELECT pg_advisory_xact_lock(:lock)", mapOf("lock" to LOCK_BASE + userId.value))
        jdbc.update("DELETE FROM coach_daily_note WHERE user_id = :userId AND note_date < :retainFrom", mapOf("userId" to userId.value, "retainFrom" to retainFrom))
        return jdbc.update(
            """
            INSERT INTO coach_daily_note (user_id, note_date, part_of_day, status, text, written_at, feel_ask_activity_id)
            VALUES (:userId, :date, :part, :status, :text, :writtenAt, :askedActivity)
            ON CONFLICT (user_id, note_date, part_of_day) DO NOTHING
            """.trimIndent(),
            mapOf(
                "userId" to userId.value, "date" to note.date, "part" to note.part.name, "status" to note.status.name,
                "text" to note.text, "writtenAt" to note.writtenAt.toUtc(), "askedActivity" to note.feelAskActivityId,
            ),
        ) == 1
    }

    @Transactional
    override fun replace(userId: UserId, note: DailyNote, seenWrittenAt: Instant, retainFrom: LocalDate): Boolean {
        jdbc.queryForList("SELECT pg_advisory_xact_lock(:lock)", mapOf("lock" to LOCK_BASE + userId.value))
        jdbc.update("DELETE FROM coach_daily_note WHERE user_id = :userId AND note_date < :retainFrom", mapOf("userId" to userId.value, "retainFrom" to retainFrom))
        return jdbc.update(
            """
            INSERT INTO coach_daily_note (user_id, note_date, part_of_day, status, text, written_at, feel_ask_activity_id)
            VALUES (:userId, :date, :part, :status, :text, :writtenAt, :askedActivity)
            ON CONFLICT (user_id, note_date, part_of_day) DO UPDATE
            SET status = EXCLUDED.status, text = EXCLUDED.text, written_at = EXCLUDED.written_at, feel_ask_activity_id = EXCLUDED.feel_ask_activity_id
            WHERE coach_daily_note.written_at = :seen
            """.trimIndent(),
            mapOf(
                "userId" to userId.value, "date" to note.date, "part" to note.part.name, "status" to note.status.name,
                "text" to note.text, "writtenAt" to note.writtenAt.toUtc(), "askedActivity" to note.feelAskActivityId, "seen" to seenWrittenAt.toUtc(),
            ),
        ) == 1
    }

    private fun note(rs: ResultSet) = DailyNote(
        date = rs.getObject("note_date", LocalDate::class.java),
        part = PartOfDay.valueOf(rs.getString("part_of_day")),
        status = NoteStatus.valueOf(rs.getString("status")),
        text = rs.getString("text"),
        writtenAt = checkNotNull(rs.instantOrNull("written_at")),
        feelAskActivityId = rs.getLong("feel_ask_activity_id").takeUnless { rs.wasNull() },
    )

    private companion object {
        /** Advisory-lock namespace for the daily note's write (bases in use: 21e9 .. 25e9, 27e9 here). */
        const val LOCK_BASE = 27_000_000_000L
    }
}
