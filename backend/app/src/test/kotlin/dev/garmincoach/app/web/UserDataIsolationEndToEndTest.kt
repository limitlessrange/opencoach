package dev.garmincoach.app.web

import dev.garmincoach.app.persistence.UserScope
import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.strength.StrengthService
import dev.garmincoach.app.support.NoOwnerScope
import dev.garmincoach.app.support.OwnerScopeExtension
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.TestDatabase
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.put
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

private val NOW: Instant = Instant.parse("2026-11-17T08:00:00Z")

/**
 * ADR 0019 U10: another user's id in a path behaves exactly like an unknown id (404, never 403), and nothing of the
 * other user changes. Auth is off, so every request acts as the owner; user B's rows are written over the owner
 * connection with ids that COLLIDE with the owner's (same moment id, activity id, exercise key, advice id, date).
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.enabled=false",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
    ],
)
@AutoConfigureMockMvc
@ExtendWith(OwnerScopeExtension::class)
@NoOwnerScope
@Import(PostgresTestContainer::class, UserDataIsolationEndToEndTest.TestConfig::class)
class UserDataIsolationEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestConfig {
        @Bean
        @Primary
        fun fixedClock(): Clock = Clock.fixed(NOW, ZoneOffset.UTC)
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase
    @Autowired lateinit var strength: StrengthService

    private val db get() = postgres.owner
    private var me = 0L
    private var other = 0L

    private val momentId = "RECOVERY-${Instant.parse("2026-11-16T15:10:00Z").epochSecond}"
    private val deadlift = "DEADLIFT.ROMANIAN_DEADLIFT"
    private val bench = "BENCH_PRESS.DUMBBELL_BENCH_PRESS"

    @BeforeEach
    fun seed() {
        me = postgres.ownerId()
        other = checkNotNull(
            db.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('mu-other', 'h', 'USER', now()) RETURNING id",
                Long::class.java,
            ),
        )
        // The same recovery moment (same id) for both users, on yesterday 2026-11-16.
        for (user in listOf(me, other)) {
            db.update("INSERT INTO body_battery (user_id, calendar_date, raw, synced_at) VALUES (?, '2026-11-16', '{}', now())", user)
            db.update(
                "INSERT INTO body_battery_event (user_id, calendar_date, event_type, start_utc, duration_s, impact) " +
                    "VALUES (?, '2026-11-16', 'RECOVERY', '2026-11-16T15:10:00Z', 3000, 12)",
                user,
            )
        }
        // Strength: BOTH users trained the bench with the same activity id 101 (so the same advice id); only the other user
        // trained the deadlift (activity 102) and has a setting for it.
        for ((user, activityId, exercise) in listOf(
            Triple(me, 101L, "BENCH_PRESS" to "DUMBBELL_BENCH_PRESS"),
            Triple(other, 101L, "BENCH_PRESS" to "DUMBBELL_BENCH_PRESS"),
            Triple(other, 102L, "DEADLIFT" to "ROMANIAN_DEADLIFT"),
        )) {
            db.update(
                "INSERT INTO activity (user_id, activity_id, start_time_local, start_time, summary_raw, summary_synced_at, strength_status) " +
                    "VALUES (?, ?, '2026-11-15T18:00:00', '2026-11-15T18:00:00Z', '{}', now(), 'DONE')",
                user, activityId,
            )
            // The other user's deadlift setting asks for 5 sets: they did all 5, so the deadlift has advice of theirs.
            val sets = if (activityId == 102L) 0..4 else 0..2
            for (seq in sets) {
                db.update(
                    "INSERT INTO strength_set (user_id, activity_id, seq, category, exercise_name, reps, weight_kg, duration_seconds, step_index) " +
                        "VALUES (?, ?, ?, ?, ?, 12, 30, 30, NULL)",
                    user, activityId, seq, exercise.first, exercise.second,
                )
            }
        }
        db.update(
            "INSERT INTO strength_exercise_setting (user_id, exercise_key, rep_low, rep_high, sets, step_kg, updated_at) VALUES (?, ?, 5, 6, 5, 5.0, now())",
            other, deadlift,
        )
        db.update("INSERT INTO morning_checkin (user_id, calendar_date, energy, created_at, updated_at) VALUES (?, '2026-11-17', 5, now(), now())", other)
        db.update(
            "INSERT INTO body_log (user_id, calendar_date, part, kind, severity, source, created_at, updated_at) " +
                "VALUES (?, '2026-11-17', 'lower-back', 'PAIN', 'BAD', 'USER', now(), now())",
            other,
        )
    }

    @AfterEach
    fun clean() {
        db.update("DELETE FROM app_user WHERE username = 'mu-other'")
        for (table in listOf(
            "body_battery", "activity", "strength_exercise_setting", "strength_advice_state", "morning_checkin", "body_log",
            "journal_entry", "journal_moment",
        )) {
            db.update("DELETE FROM $table")
        }
    }

    private fun rows(table: String, user: Long): List<String> =
        db.queryForList("SELECT row_to_json(t)::text FROM $table t WHERE user_id = ? ORDER BY 1", String::class.java, user).filterNotNull()

    private fun write(path: String, body: String? = null) = mvc.put(path) {
        contentType = MediaType.APPLICATION_JSON
        if (body != null) content = body
        header("Origin", ALLOWED_ORIGIN)
    }

    @Test
    fun `the other user's moment id is not found, the same id of the own moment is, and the other users moment state is untouched`() {
        val otherBefore = rows("journal_moment", other)
        assertThat(otherBefore).isEmpty()
        // Positive: the owner sees exactly one open moment, with the shared id.
        mvc.get("/api/journal").andExpect {
            status { isOk() }
            jsonPath("$.moments.length()") { value(1) }
            jsonPath("$.moments[0].id") { value(momentId) }
        }
        // The other user acts on THEIR copy of the moment id; the owner's stays open.
        db.update(
            "INSERT INTO journal_moment (user_id, moment_id, calendar_date, status, reason, created_at, updated_at) " +
                "VALUES (?, ?, '2026-11-16', 'DISMISSED', NULL, now(), now())",
            other, momentId,
        )
        val otherActed = rows("journal_moment", other)
        mvc.get("/api/journal").andExpect { jsonPath("$.moments.length()") { value(1) } }

        write("/api/journal/moments/RECOVERY-1/label", """{"item":"SAUNA"}""").andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("NO_MOMENT") }
        }
        write("/api/journal/moments/$momentId/label", """{"item":"SAUNA"}""").andExpect { status { isOk() } }

        assertThat(rows("journal_moment", other)).isEqualTo(otherActed)
        assertThat(rows("journal_moment", me).single()).contains("LABELLED")
        assertThat(rows("journal_entry", other)).isEmpty()
        assertThat(rows("journal_entry", me)).hasSize(1)
    }

    @Test
    fun `a moment only the other user has is 404 NO_MOMENT exactly like an unknown id, and the other user's journal rows stay byte-identical`() {
        // The other user's own moment: the same shape as the shared recovery moment (which the owner sees open), at a
        // time only they have.
        val otherOnlyStart = Instant.parse("2026-11-16T10:00:00Z")
        db.update(
            "INSERT INTO body_battery_event (user_id, calendar_date, event_type, start_utc, duration_s, impact) " +
                "VALUES (?, '2026-11-16', 'RECOVERY', ?, 3000, 12)",
            other, java.sql.Timestamp.from(otherOnlyStart),
        )
        val otherOnly = "RECOVERY-${otherOnlyStart.epochSecond}"
        val unknown = "RECOVERY-1"
        // Rows of the other user that a leak could change: a decision on the shared id and a journal entry.
        db.update(
            "INSERT INTO journal_moment (user_id, moment_id, calendar_date, status, reason, created_at, updated_at) " +
                "VALUES (?, ?, '2026-11-16', 'DISMISSED', NULL, now(), now())",
            other, momentId,
        )
        db.update(
            "INSERT INTO journal_entry (user_id, calendar_date, item, created_at, updated_at) VALUES (?, '2026-11-16', 'SAUNA', now(), now())",
            other,
        )
        val otherMoments = rows("journal_moment", other)
        val otherEntries = rows("journal_entry", other)
        assertThat(otherMoments).hasSize(1)
        assertThat(otherEntries).hasSize(1)

        // The owner sees only their own open moment, never the other user's.
        mvc.get("/api/journal").andExpect {
            status { isOk() }
            jsonPath("$.moments.length()") { value(1) }
            jsonPath("$.moments[0].id") { value(momentId) }
        }

        for (action in listOf("label" to """{"item":"SAUNA"}""", "dismiss" to null)) {
            fun answer(id: String) = write("/api/journal/moments/$id/${action.first}", action.second).andExpect {
                status { isNotFound() }
                jsonPath("$.code") { value("NO_MOMENT") }
            }.andReturn().response.contentAsString
            assertThat(answer(otherOnly).replace(otherOnly, "<id>")).describedAs(action.first).isEqualTo(answer(unknown).replace(unknown, "<id>"))
        }

        assertThat(rows("journal_moment", other)).isEqualTo(otherMoments)
        assertThat(rows("journal_entry", other)).isEqualTo(otherEntries)
        assertThat(rows("journal_moment", me)).isEmpty()
        mvc.get("/api/journal").andExpect { jsonPath("$.moments[0].id") { value(momentId) } } // the owner's moment still open
    }

    @Test
    fun `another user's exercise key and advice id are 404 for the owner, and that user's settings and decisions are untouched`() {
        val otherSettings = rows("strength_exercise_setting", other)
        val settingsBody = """{"repLow":6,"repHigh":10,"sets":4,"stepKg":2.5}"""

        // The advice id both users have: the owner decides on it, and the other user's copy of it stays undecided.
        val sharedAdvice = "ADD_WEIGHT:$bench:101"
        mvc.get("/api/strength").andExpect {
            status { isOk() }
            jsonPath("$.advice.length()") { value(1) }
            jsonPath("$.advice[0].id") { value(sharedAdvice) }
        }
        write("/api/strength/advice/$sharedAdvice/done").andExpect { status { isOk() } }
        mvc.get("/api/strength/exercises/$bench").andExpect { status { isOk() } }
        write("/api/strength/exercises/$bench/settings", settingsBody).andExpect { status { isOk() } }

        // What only the other user has: not found, exactly like an unknown id. The advice id is read from the other
        // user's own overview (their lower-back pain makes it a HOLD), so the 404 is for another user's real advice.
        val otherAdvice = UserScope.run(other) { strength.overview(UserId(other)) }.advice.map { it.id }
        val otherOnlyAdvice = otherAdvice.single { it.contains(deadlift) }
        assertThat(otherOnlyAdvice).isEqualTo("HOLD:$deadlift:102")
        mvc.get("/api/strength/exercises/$deadlift").andExpect { status { isNotFound() } }
        write("/api/strength/exercises/$deadlift/settings", settingsBody).andExpect { status { isNotFound() } }
        mvc.delete("/api/strength/exercises/$deadlift/settings") { header("Origin", ALLOWED_ORIGIN) }.andExpect { status { isNotFound() } }
        write("/api/strength/advice/$otherOnlyAdvice/done").andExpect { status { isNotFound() } }
        write("/api/strength/advice/$otherOnlyAdvice/dismiss").andExpect { status { isNotFound() } }

        assertThat(rows("strength_exercise_setting", other)).isEqualTo(otherSettings)
        assertThat(rows("strength_exercise_setting", me)).hasSize(1)
        assertThat(rows("strength_advice_state", other)).isEmpty()
        assertThat(rows("strength_advice_state", me)).hasSize(1)
    }

    @Test
    fun `the owner's check-in and body log do not show or change another user's rows of the same day and part`() {
        val otherCheckin = rows("morning_checkin", other)
        val otherBody = rows("body_log", other)

        mvc.get("/api/checkin/today").andExpect {
            status { isOk() }
            jsonPath("$.checkin") { value(null) }
        }
        mvc.delete("/api/body/today/lower-back") { header("Origin", ALLOWED_ORIGIN) }.andExpect { status { isNotFound() } }
        write("/api/checkin/today", """{"energy":2}""").andExpect { status { isOk() } }
        write("/api/body/today/lower-back", """{"kind":"SORE","severity":"MILD"}""").andExpect { status { isOk() } }

        assertThat(rows("morning_checkin", other)).isEqualTo(otherCheckin)
        assertThat(rows("body_log", other)).isEqualTo(otherBody)
        assertThat(rows("morning_checkin", me)).hasSize(1)
        assertThat(rows("body_log", me).single()).contains("SORE")
        mvc.get("/api/checkin/today").andExpect { jsonPath("$.checkin.energy") { value(2) } }
    }
}
