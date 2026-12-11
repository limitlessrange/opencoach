package dev.garmincoach.app.persistence

import dev.garmincoach.app.config.UserScopeConfiguration
import dev.garmincoach.app.support.FixedClockConfig
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.TEST_NOW
import dev.garmincoach.app.support.TestDatabase
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.body.BodyKind
import dev.garmincoach.core.body.BodyLogRow
import dev.garmincoach.core.body.BodyPart
import dev.garmincoach.core.body.BodySeverity
import dev.garmincoach.core.body.BodySource
import dev.garmincoach.core.checkin.CheckIn
import dev.garmincoach.core.journal.EntrySource
import dev.garmincoach.core.journal.JournalEntry
import dev.garmincoach.core.journal.JournalItem
import dev.garmincoach.core.journal.MomentState
import dev.garmincoach.core.journal.MomentStatus
import dev.garmincoach.core.model.DateRange
import dev.garmincoach.core.model.ProgressSnapshot
import dev.garmincoach.core.port.ExerciseDone
import dev.garmincoach.core.strength.AdviceDecision
import dev.garmincoach.core.strength.ExerciseSettingValues
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * ADR 0019 section 2, U4, U10: every user-entered table is per user. The repositories here run on the OWNER
 * connection, which row-level security does not apply to, so only the explicit `user_id` in each statement keeps
 * the two users apart (and an INSERT that forgot it would land on the decoy user, whose id the owner connection
 * defaults to). Both users get the SAME natural keys: date, part, moment id, exercise key, advice id, activity id.
 * Each test pairs "A's call changed A's rows" with "B's rows are byte-identical" over the same table.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(PostgresTestContainer::class, UserScopeConfiguration::class, FixedClockConfig::class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class UserDataIsolationTest @Autowired constructor(private val postgres: TestDatabase) {
    private val owner = postgres.owner
    private val named = NamedParameterJdbcTemplate(owner)
    private val bodyLog = JdbcBodyLogRepository(JdbcClient.create(owner))
    private val checkins = JdbcCheckinRepository(JdbcClient.create(owner))
    private val journal = JdbcJournalRepository(JdbcClient.create(owner))
    private val journalQueries = JdbcJournalQueries(JdbcClient.create(owner))
    private val done = JdbcExerciseDoneRepository(JdbcClient.create(owner))
    private val settings = JdbcStrengthSettingsRepository(JdbcClient.create(owner))
    private val advice = JdbcStrengthAdviceStateRepository(JdbcClient.create(owner))
    private val strength = JdbcStrengthRepository(named)
    private val progress = JdbcProgressSnapshotRepository(named)

    private val day = LocalDate.of(2026, 11, 20)
    private val t = Instant.parse("2026-11-20T06:41:00Z")
    private var a = UserId(1)
    private var b = UserId(1)

    private fun user(name: String): UserId = UserId(
        checkNotNull(
            owner.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, 'h', 'USER', now()) RETURNING id",
                Long::class.java,
                name,
            ),
        ),
    )

    @BeforeEach
    fun users() {
        user("mu-decoy") // the lowest id: where an INSERT without user_id would land
        a = user("mu-a")
        b = user("mu-b")
    }

    /** Cascades through every data table. */
    @AfterEach
    fun clean() {
        owner.update("DELETE FROM app_user WHERE username LIKE 'mu-%'")
    }

    /** Every row of [table] of [user] as JSON text: "byte-identical" compares these. */
    private fun rows(table: String, user: UserId): List<String> =
        owner.queryForList("SELECT row_to_json(t)::text FROM $table t WHERE user_id = ? ORDER BY 1", String::class.java, user.value)
            .filterNotNull()

    private fun count(table: String): Int = checkNotNull(owner.queryForObject("SELECT count(*) FROM $table", Int::class.java))

    private fun activity(user: UserId, id: Long, typeKey: String? = "running", local: String = "2026-11-19T18:00:00", strengthStatus: String = "NONE") {
        owner.update(
            """
            INSERT INTO activity (user_id, activity_id, name, type_key, start_time_local, start_time, summary_raw, summary_synced_at, strength_status)
            VALUES (?, ?, ?, ?, ?::timestamp, ?::timestamptz, '{}'::jsonb, now(), ?)
            """.trimIndent(),
            user.value, id, "Act of ${user.value}", typeKey, local, "${local}Z", strengthStatus,
        )
    }

    // --- body log ---------------------------------------------------------------------------------------------------

    private fun bodyRow(kind: BodyKind, severity: BodySeverity, tag: Long? = null) =
        BodyLogRow(day, BodyPart.LOWER_BACK, kind, severity, null, tag, null, BodySource.USER, t, t)

    @Test
    fun `body log rows with the same date and part are per user, and A's upsert and delete never touch B's row`() {
        activity(a, 7)
        activity(b, 7, "cycling", "2026-11-19T07:00:00")
        bodyLog.upsert(a, bodyRow(BodyKind.PAIN, BodySeverity.BAD, tag = 7))
        bodyLog.upsert(b, bodyRow(BodyKind.STIFF, BodySeverity.MILD, tag = 7))
        val bBefore = rows("body_log", b)

        bodyLog.upsert(a, bodyRow(BodyKind.SORE, BodySeverity.MODERATE))
        assertThat(bodyLog.all(a).map { it.severity }).containsExactly(BodySeverity.MODERATE)
        assertThat(bodyLog.find(a, day, BodyPart.LOWER_BACK)?.ratingTagActivityId).isNull()
        assertThat(rows("body_log", b)).isEqualTo(bBefore)

        bodyLog.delete(a, day, BodyPart.LOWER_BACK)
        assertThat(bodyLog.all(a)).isEmpty()
        assertThat(rows("body_log", b)).isEqualTo(bBefore)
        assertThat(bodyLog.all(b).map { it.kind }).containsExactly(BodyKind.STIFF) // the positive pair of A's empty list
    }

    @Test
    fun `body log activity reads see only the callers activities, also for the same activity id`() {
        activity(a, 7, "running", "2026-11-19T18:00:00")
        activity(b, 7, "cycling", "2026-11-19T07:00:00")
        activity(b, 8, "swimming", "2026-11-19T09:00:00")

        assertThat(bodyLog.activity(a, 7)?.typeKey).isEqualTo("running")
        assertThat(bodyLog.activity(b, 7)?.typeKey).isEqualTo("cycling")
        assertThat(bodyLog.activity(a, 8)).isNull()
        assertThat(bodyLog.activitiesByLocalDate(a, day.minusDays(1), day).map { it.typeKey }).containsExactly("running")
        assertThat(bodyLog.activitiesByLocalDate(b, day.minusDays(1), day).map { it.typeKey }).containsExactly("swimming", "cycling")
    }

    // --- check-in ---------------------------------------------------------------------------------------------------

    @Test
    fun `check-ins of the same day are per user, and A's update leaves B's row byte-identical`() {
        checkins.upsert(a, CheckIn(day, 2, t))
        checkins.upsert(b, CheckIn(day, 5, t))
        val bBefore = rows("morning_checkin", b)

        checkins.upsert(a, CheckIn(day, 3, t.plusSeconds(60)))

        assertThat(checkins.find(a, day)?.energy).isEqualTo(3)
        assertThat(checkins.range(a, DateRange(day, day)).map { it.energy }).containsExactly(3)
        assertThat(rows("morning_checkin", b)).isEqualTo(bBefore)
        assertThat(checkins.find(b, day)?.energy).isEqualTo(5)
        assertThat(checkins.range(b, DateRange(day.minusDays(1), day)).map { it.energy }).containsExactly(5)
    }

    // --- exercise done ----------------------------------------------------------------------------------------------

    @Test
    fun `done marks of the same exercise and part are per user, and A's delete never removes B's mark`() {
        checkNotNullDone(a, 1)
        checkNotNullDone(b, 2)
        val bBefore = rows("exercise_done", b)

        assertThat(done.delete(a, day, "back_stretch", "lower-back")).isTrue()
        assertThat(done.delete(a, day, "back_stretch", "lower-back")).isFalse() // B's mark is not A's to delete

        assertThat(done.on(a, day)).isEmpty()
        assertThat(rows("exercise_done", b)).isEqualTo(bBefore)
        assertThat(done.find(b, day, "back_stretch", "lower-back")?.createdAt).isEqualTo(t.plusSeconds(2))
        assertThat(done.on(b, day)).hasSize(1)
    }

    private fun checkNotNullDone(user: UserId, seconds: Long) =
        done.upsert(user, ExerciseDone(day, "back_stretch", "lower-back", false, t.plusSeconds(seconds)))

    // --- journal ----------------------------------------------------------------------------------------------------

    private fun entry(source: EntrySource = EntrySource.USER, parts: List<BodyPart> = emptyList(), momentId: String? = null) =
        JournalEntry(day, JournalItem.SAUNA, LocalTime.of(20, 0), parts, source, momentId, t, t)

    @Test
    fun `journal entries with the same date and item are per user, and A's upsert and delete never touch B's entry`() {
        journal.upsert(a, entry())
        journal.upsert(b, entry(parts = listOf(BodyPart.KNEE_LEFT)).copy(item = JournalItem.SAUNA))
        val bBefore = rows("journal_entry", b)

        journal.upsert(a, entry().copy(time = LocalTime.of(21, 30), updatedAt = t.plusSeconds(60)))
        assertThat(journal.find(a, day, JournalItem.SAUNA)?.time).isEqualTo(LocalTime.of(21, 30))
        assertThat(journal.entriesIn(a, day, day).map { it.parts }).containsExactly(emptyList())
        assertThat(journal.findForUpdate(a, day, JournalItem.SAUNA)).isNotNull()
        assertThat(rows("journal_entry", b)).isEqualTo(bBefore)

        assertThat(journal.delete(a, day, JournalItem.SAUNA, t)).isTrue()
        assertThat(journal.all(a)).isEmpty()
        assertThat(rows("journal_entry", b)).isEqualTo(bBefore)
        assertThat(journal.all(b).map { it.parts }).containsExactly(listOf(BodyPart.KNEE_LEFT))
        assertThat(journal.delete(a, day, JournalItem.SAUNA, t)).isFalse()
    }

    @Test
    fun `the same moment id is a separate moment per user, and A's label, dismiss and delete never touch B's moment`() {
        val id = "RECOVERY-1763651420"
        journal.dismiss(b, MomentState(id, day, MomentStatus.DISMISSED, null, null, t, t))
        val bBefore = rows("journal_moment", b)

        journal.label(a, entry(EntrySource.AUTO_CONFIRMED, momentId = id), MomentState(id, day, MomentStatus.LABELLED, JournalItem.SAUNA, null, t, t))
        assertThat(journal.momentStates(a, day).map { it.status }).containsExactly(MomentStatus.LABELLED)
        assertThat(rows("journal_moment", b)).isEqualTo(bBefore)

        journal.dismiss(a, MomentState(id, day, MomentStatus.DISMISSED, null, null, t, t.plusSeconds(5)))
        assertThat(journal.momentStates(a, day).map { it.status }).containsExactly(MomentStatus.DISMISSED)
        assertThat(rows("journal_moment", b)).isEqualTo(bBefore)

        // Deleting A's entry dismisses A's moment (same id), not B's.
        journal.label(a, entry(EntrySource.AUTO_CONFIRMED, momentId = id), MomentState(id, day, MomentStatus.LABELLED, JournalItem.SAUNA, null, t, t))
        assertThat(journal.delete(a, day, JournalItem.SAUNA, t.plusSeconds(9))).isTrue()
        assertThat(rows("journal_moment", b)).isEqualTo(bBefore)
        assertThat(journal.momentStates(b, day).map { it.status }).containsExactly(MomentStatus.DISMISSED)
        assertThat(journal.momentStates(a, day.plusDays(1))).isEmpty()
    }

    // --- journal queries (Garmin-side reads) ------------------------------------------------------------------------

    @Test
    fun `body battery events and days and heart-rate samples of a user are not read for another user`() {
        val at = Instant.parse("2026-11-20T01:00:00Z")
        for ((user, impact, hr) in listOf(Triple(a, 12, 61), Triple(b, 99, 150))) {
            owner.update("INSERT INTO body_battery (user_id, calendar_date, raw, synced_at) VALUES (?, ?, '{}', now())", user.value, day)
            owner.update(
                "INSERT INTO body_battery_event (user_id, calendar_date, event_type, start_utc, impact) VALUES (?, ?, 'RECOVERY', ?::timestamptz, ?)",
                user.value, day, "2026-11-20T01:00:00Z", impact,
            )
            owner.update(
                "INSERT INTO daily_heart_rate (user_id, calendar_date, raw, synced_at) VALUES (?, ?, ?::jsonb, now())",
                user.value, day, """{"heartRateValues":[[${at.toEpochMilli()},$hr]]}""",
            )
        }

        assertThat(journalQueries.bodyBatteryEvents(a, day, day).map { it.impact }).containsExactly(12)
        assertThat(journalQueries.bodyBatteryEvents(b, day, day).map { it.impact }).containsExactly(99)
        assertThat(journalQueries.bodyBatteryDays(a, day, day)).containsExactly(day)
        assertThat(journalQueries.heartRateSamples(a, at, at.plusSeconds(1)).map { it.bpm }).containsExactly(61)
        assertThat(journalQueries.heartRateSamples(b, at, at.plusSeconds(1)).map { it.bpm }).containsExactly(150)
        assertThat(journalQueries.bodyBatteryDays(user("mu-c"), day, day)).isEmpty()
    }

    // --- strength ---------------------------------------------------------------------------------------------------

    @Test
    fun `strength settings of the same exercise key are per user, and A's save and delete never touch B's setting`() {
        settings.save(a, "BENCH_PRESS.X", ExerciseSettingValues(8, 12, 3, 2.0), TEST_NOW)
        settings.save(b, "BENCH_PRESS.X", ExerciseSettingValues(5, 6, 5, 5.0), TEST_NOW)
        val bBefore = rows("strength_exercise_setting", b)

        settings.save(a, "BENCH_PRESS.X", ExerciseSettingValues(6, 10, 4, 0.25), TEST_NOW.plusSeconds(60))
        assertThat(settings.all(a)).containsExactlyEntriesOf(mapOf("BENCH_PRESS.X" to ExerciseSettingValues(6, 10, 4, 0.25)))
        assertThat(rows("strength_exercise_setting", b)).isEqualTo(bBefore)

        settings.delete(a, "BENCH_PRESS.X")
        assertThat(settings.all(a)).isEmpty()
        assertThat(rows("strength_exercise_setting", b)).isEqualTo(bBefore)
        assertThat(settings.all(b).values.single().repLow).isEqualTo(5)
    }

    @Test
    fun `advice decisions with the same advice id are per user, and A's change and undo never touch B's decision`() {
        val id = "ADD_WEIGHT:BENCH_PRESS.X:101"
        advice.save(a, id, AdviceDecision.DONE, TEST_NOW)
        advice.save(b, id, AdviceDecision.DISMISSED, TEST_NOW)
        val bBefore = rows("strength_advice_state", b)

        advice.save(a, id, AdviceDecision.DISMISSED, TEST_NOW.plusSeconds(5))
        assertThat(advice.all(a)).containsExactlyEntriesOf(mapOf(id to AdviceDecision.DISMISSED))
        assertThat(rows("strength_advice_state", b)).isEqualTo(bBefore)

        advice.delete(a, id)
        assertThat(advice.all(a)).isEmpty()
        assertThat(rows("strength_advice_state", b)).isEqualTo(bBefore)
        assertThat(advice.all(b)).containsExactlyEntriesOf(mapOf(id to AdviceDecision.DISMISSED))
    }

    @Test
    fun `the strength sessions of a user are read with that users sets only, also for the same activity id`() {
        for ((user, reps) in listOf(a to 10, b to 3)) {
            activity(user, 1, "strength_training", strengthStatus = "DONE")
            owner.update(
                "INSERT INTO strength_set (user_id, activity_id, seq, category, exercise_name, reps, weight_kg, step_index) VALUES (?, 1, 0, 'DEADLIFT', 'X', ?, 50, 0)",
                user.value, reps,
            )
            owner.update(
                "INSERT INTO strength_workout_step (user_id, activity_id, step_index, workout_name, duration_type, category, exercise_name, rounds) " +
                    "VALUES (?, 1, 0, ?, 'REPS', 'DEADLIFT', 'X', 3)",
                user.value, "Workout of ${user.value}",
            )
        }

        val forA = strength.activities(a).single()
        val forB = strength.activities(b).single()

        assertThat(forA.session.sets.map { it.reps }).containsExactly(10)
        assertThat(forA.session.steps).hasSize(1)
        assertThat(forA.session.workoutName).isEqualTo("Workout of ${a.value}")
        assertThat(forB.session.sets.map { it.reps }).containsExactly(3)
        assertThat(forB.session.workoutName).isEqualTo("Workout of ${b.value}")
        assertThat(strength.activities(user("mu-c"))).isEmpty()
        assertThat(LocalDateTime.parse("2026-11-19T18:00:00")).isEqualTo(forA.startTimeLocal)
    }

    // --- progress snapshots -----------------------------------------------------------------------------------------

    private fun snapshot(steps: Int, at: Instant = t) = ProgressSnapshot(day, at, steps, 1, 0, 24, 5, 5)

    @Test
    fun `progress snapshots with the same date and instant are per user, and an insert for A never conflicts with B's row`() {
        assertThat(progress.insert(b, snapshot(2000))).isTrue()
        val bBefore = rows("daily_progress", b)

        assertThat(progress.insert(a, snapshot(1000))).isTrue() // same (date, observed_at) as B's: a different row
        assertThat(progress.insert(a, snapshot(1500))).isFalse() // the key exists for A: untouched
        assertThat(progress.latest(a, day)?.steps).isEqualTo(1000)
        assertThat(rows("daily_progress", b)).isEqualTo(bBefore)
        assertThat(progress.latest(b, day)?.steps).isEqualTo(2000)
        assertThat(count("daily_progress")).isEqualTo(2)
    }
}
