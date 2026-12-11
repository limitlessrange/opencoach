package dev.garmincoach.app.web

import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.app.support.MutableClock
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.NoOwnerScope
import dev.garmincoach.app.support.OwnerScopeExtension
import dev.garmincoach.app.support.TestDatabase
import org.junit.jupiter.api.extension.ExtendWith
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.put
import java.time.Clock
import java.time.Instant

/** ADR 0009 section 7 body endpoints on real Postgres (Spring wiring, V7 schema, `/api/dashboard` `body`). */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
    ],
)
@AutoConfigureMockMvc
@ExtendWith(OwnerScopeExtension::class)
@NoOwnerScope
@Import(PostgresTestContainer::class, BodyEndToEndTest.TestConfig::class)
class BodyEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestConfig {
        @Bean
        @Primary
        fun movingClock(): Clock = MutableClock(Instant.parse("2026-11-20T10:00:00Z"))
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase

    /** Setup and inspection as the database owner: sees every row, whatever the scope (ADR 0019 U4). */
    private val jdbc: JdbcTemplate get() = postgres.owner

    @Autowired lateinit var clock: Clock

    private val mutable get() = clock as MutableClock

    @BeforeEach
    fun reset() {
        mutable.now = Instant.parse("2026-11-20T10:00:00Z")
        jdbc.execute("TRUNCATE body_log, activity, morning_checkin CASCADE")
        jdbc.update(
            """
            INSERT INTO activity (user_id, activity_id, name, type_key, start_time_local, start_time, summary_raw, summary_synced_at)
            VALUES (?, 101, 'Basketball', 'basketball', '2026-11-19T19:05:00', '2026-11-19T19:05:00Z', '{}'::jsonb, now()),
                   (?, 102, NULL, 'running', '2026-11-20T07:00:00', '2026-11-20T07:00:00Z', '{}'::jsonb, now()),
                   (?, 103, 'No type', NULL, '2026-11-20T08:00:00', '2026-11-20T08:00:00Z', '{}'::jsonb, now())
            """.trimIndent(),
            postgres.ownerId(), postgres.ownerId(), postgres.ownerId(),
        )
    }

    private fun put(path: String, body: String): ResultActionsDsl = mvc.put(path) {
        contentType = MediaType.APPLICATION_JSON
        content = body
        header("Origin", ALLOWED_ORIGIN)
    }

    @Test
    fun `rate, follow-up across days, BETTER then GONE, with the rows in Postgres and the dashboard body`() {
        put("/api/body/today/lower-back", """{"kind": "SORE", "severity": "MODERATE", "tagActivityId": 101}""").andExpect {
            status { isOk() }
            jsonPath("$.open[0].part") { value("lower-back") }
            jsonPath("$.open[0].onsetAfter[0].source") { value("TAGGED") }
            jsonPath("$.open[0].onsetAfter[0].name") { value("Basketball") }
            jsonPath("$.tagOptions.length()") { value(2) } // 103 has no type_key
            jsonPath("$.tagOptions[0].activityId") { value(102) }
            jsonPath("$.tagOptions[0].name") { value(null) }
        }
        assertThat(jdbc.queryForObject("SELECT rating_tag_activity_id FROM body_log", Long::class.java)).isEqualTo(101L)
        mvc.get("/api/dashboard") .andExpect {
            jsonPath("$.body.length()") { value(1) }
            jsonPath("$.body[0].part") { value("lower-back") }
            jsonPath("$.body[0].ratingTagActivityId") { value(101) }
        }

        mutable.now = Instant.parse("2026-11-21T08:00:00Z")
        mvc.get("/api/dashboard?date=2026-11-21").andExpect { jsonPath("$.body.length()") { value(0) } }
        put("/api/body/today/neck-front", """{"kind": "STIFF", "severity": "MILD"}""").andExpect {
            jsonPath("$.followUps[0].part") { value("lower-back") }
            jsonPath("$.followUps[0].last.date") { value("2026-11-20") }
        }
        put("/api/body/today/lower-back/follow-up", """{"answer": "BETTER"}""").andExpect {
            status { isOk() }
            jsonPath("$.followUps.length()") { value(0) }
            jsonPath("$.open[1].part") { value("lower-back") }
            jsonPath("$.open[1].trend") { value("BETTER") }
        }
        put("/api/body/today/lower-back/follow-up", """{"answer": "GONE"}""").andExpect {
            jsonPath("$.open.length()") { value(1) }
            jsonPath("$.open[0].part") { value("neck-front") }
        }
        assertThat(jdbc.queryForObject("SELECT answer FROM body_log WHERE calendar_date = '2026-11-21' AND part = 'lower-back'", String::class.java))
            .isEqualTo("GONE")
        // the answer-only row has no kind/severity (DB CHECK) and the previous day's row is untouched
        assertThat(jdbc.queryForObject("SELECT kind FROM body_log WHERE calendar_date = '2026-11-21' AND part = 'lower-back'", String::class.java)).isNull()
        assertThat(jdbc.queryForObject("SELECT count(*) FROM body_log WHERE calendar_date = '2026-11-20'", Int::class.java)).isEqualTo(1)

        mutable.now = Instant.parse("2026-11-22T08:00:00Z")
        put("/api/body/today/lower-back/follow-up", """{"answer": "SAME"}""").andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("NO_FOLLOW_UP") }
        }
    }

    @Test
    fun `DELETE removes today's rating row and is NO_BODY_ENTRY the second time`() {
        put("/api/body/today/knee-left", """{"kind": "PAIN", "severity": "BAD"}""").andExpect { status { isOk() } }

        mvc.delete("/api/body/today/knee-left") { header("Origin", ALLOWED_ORIGIN) }.andExpect {
            status { isOk() }
            jsonPath("$.today.length()") { value(0) }
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM body_log", Int::class.java)).isZero()
        mvc.delete("/api/body/today/knee-left") { header("Origin", ALLOWED_ORIGIN) }.andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("NO_BODY_ENTRY") }
        }
    }

    @Test
    fun `an invalid body entry is 400 INVALID_BODY_ENTRY with the project's problem body`() {
        put("/api/body/today/knee-left", """{"kind": "SORE"}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_BODY_ENTRY") }
            jsonPath("$.status") { value(400) }
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM body_log", Int::class.java)).isZero()
    }
}
