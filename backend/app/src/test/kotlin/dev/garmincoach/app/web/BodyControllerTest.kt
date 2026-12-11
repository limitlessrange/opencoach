package dev.garmincoach.app.web

import dev.garmincoach.app.support.WebMvcCurrentUser
import dev.garmincoach.app.config.SyncProperties
import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.app.support.MutableClock
import dev.garmincoach.core.body.BodyActivity
import dev.garmincoach.core.body.BodyAnswer
import dev.garmincoach.core.body.BodyKind
import dev.garmincoach.core.body.BodyLogRow
import dev.garmincoach.core.body.BodyPart
import dev.garmincoach.core.body.BodyService
import dev.garmincoach.core.body.BodySeverity
import dev.garmincoach.core.body.BodySource
import dev.garmincoach.core.journal.FakeJournalRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.put
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** ADR 0009 sections 2 and 7 (body endpoints) with the ADR 0002 section 6 filter active. Today = 2026-11-20 (UTC). */
@WebMvcTest(controllers = [BodyController::class], properties = ["garmincoach.sync.zone=UTC"])
@Import(BodyControllerTest.Wiring::class, WebMvcCurrentUser::class)
class BodyControllerTest {

    @TestConfiguration(proxyBeanMethods = false)
    class Wiring {
        @Bean fun bodyLog() = FakeBodyLogRepository()
        @Bean fun clock() = MutableClock(Instant.parse("2026-11-20T10:00:00Z"))
        @Bean fun syncProperties() = SyncProperties(zone = ZoneId.of("UTC"))
        @Bean fun bodyService(repo: FakeBodyLogRepository, clock: Clock) = BodyService(repo, clock, ZoneId.of("UTC"), FakeJournalRepository())
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var repo: FakeBodyLogRepository
    @Autowired lateinit var clock: MutableClock

    private fun act(id: Long, local: String, name: String? = "Act $id", typeKey: String = "basketball") =
        BodyActivity(id, typeKey, name, Instant.parse("${local}Z"), LocalDateTime.parse(local))

    @BeforeEach
    fun reset() {
        clock.now = Instant.parse("2026-11-20T10:00:00Z")
        repo.rows.clear()
        repo.activities.clear()
        repo.activities += act(101, "2026-11-19T19:05:00", "Basketball")
        repo.activities += act(102, "2026-11-20T07:00:00", name = null, typeKey = "running")
        repo.activities += act(103, "2026-11-20T15:00:00") // starts after now: not a tag option
        repo.activities += act(104, "2026-11-16T07:00:00") // more than 2 days back: not a tag option
    }

    private fun rating(part: String, body: String?) = mvc.put("/api/body/today/$part") {
        contentType = MediaType.APPLICATION_JSON
        if (body != null) content = body
        header("Origin", ALLOWED_ORIGIN)
    }

    private fun followUp(part: String, body: String?) = mvc.put("/api/body/today/$part/follow-up") {
        contentType = MediaType.APPLICATION_JSON
        if (body != null) content = body
        header("Origin", ALLOWED_ORIGIN)
    }

    private fun delete(part: String) = mvc.delete("/api/body/today/$part") { header("Origin", ALLOWED_ORIGIN) }

    private val sore = """{"kind": "SORE", "severity": "MODERATE"}"""

    private fun ResultActionsDsl.problem(status: Int, code: String) = andExpect {
        status { isEqualTo(status) }
        content { contentTypeCompatibleWith("application/problem+json") }
        jsonPath("$.code") { value(code) }
        jsonPath("$.status") { value(status) }
    }

    private fun yesterdayRating(part: BodyPart, kind: BodyKind = BodyKind.SORE, severity: BodySeverity = BodySeverity.MODERATE) {
        repo.rows += row(LocalDate.of(2026, 11, 19), part, kind, severity)
    }

    private fun row(
        date: LocalDate,
        part: BodyPart,
        kind: BodyKind? = BodyKind.SORE,
        severity: BodySeverity? = BodySeverity.MODERATE,
        answer: BodyAnswer? = null,
    ) = BodyLogRow(date, part, kind, severity, answer, null, null, BodySource.USER, Instant.parse("2026-11-19T06:00:00Z"), Instant.parse("2026-11-19T06:00:00Z"))

    // --- PUT rating ---

    @Test
    fun `PUT rating is 200 with the Body of today, the part open since today and the tag options newest first`() {
        rating("lower-back", sore).andExpect {
            status { isOk() }
            jsonPath("$.open.length()") { value(1) }
            jsonPath("$.open[0].part") { value("lower-back") }
            jsonPath("$.open[0].kind") { value("SORE") }
            jsonPath("$.open[0].severity") { value("MODERATE") }
            jsonPath("$.open[0].since") { value("2026-11-20") }
            jsonPath("$.open[0].lastEntryDate") { value("2026-11-20") }
            jsonPath("$.open[0].trend") { value(null) }
            jsonPath("$.open[0].source") { value("USER") }
            jsonPath("$.open[0].flags.length()") { value(0) }
            jsonPath("$.open[0].onsetAfter[0].activityId") { value(101) }
            jsonPath("$.open[0].onsetAfter[0].source") { value("AUTO") }
            jsonPath("$.today.length()") { value(1) }
            jsonPath("$.today[0].part") { value("lower-back") }
            jsonPath("$.today[0].kind") { value("SORE") }
            jsonPath("$.today[0].answer") { value(null) }
            jsonPath("$.today[0].ratingTagActivityId") { value(null) }
            jsonPath("$.today[0].updatedAt") { value("2026-11-20T10:00:00Z") }
            jsonPath("$.followUps.length()") { value(0) }
            jsonPath("$.tagOptions.length()") { value(2) }
            jsonPath("$.tagOptions[0].activityId") { value(102) }
            jsonPath("$.tagOptions[0].name") { value(null) }
            jsonPath("$.tagOptions[1].activityId") { value(101) }
            jsonPath("$.tagOptions[1].typeKey") { value("basketball") }
            jsonPath("$.tagOptions[1].startTimeLocal") { value("2026-11-19T19:05:00") }
        }
    }

    @Test
    fun `PUT rating twice the same day replaces the rating and keeps one row`() {
        rating("lower-back", sore)
        rating("lower-back", """{"kind": "PAIN", "severity": "BAD"}""").andExpect {
            jsonPath("$.today.length()") { value(1) }
            jsonPath("$.open[0].kind") { value("PAIN") }
            jsonPath("$.open[0].flags[0]") { value("BAD_PAIN") }
        }
        assertThat(repo.rows).hasSize(1)
    }

    @Test
    fun `PUT rating with a tag from the tag options stores it and onsetAfter is TAGGED with a null name`() {
        rating("lower-back", """{"kind": "STIFF", "severity": "MILD", "tagActivityId": 102}""").andExpect {
            status { isOk() }
            jsonPath("$.today[0].ratingTagActivityId") { value(102) }
            jsonPath("$.open[0].onsetAfter.length()") { value(1) }
            jsonPath("$.open[0].onsetAfter[0].activityId") { value(102) }
            jsonPath("$.open[0].onsetAfter[0].source") { value("TAGGED") }
            jsonPath("$.open[0].onsetAfter[0].name") { value(null) }
        }
    }

    @Test
    fun `PUT rating with an explicit null tag is accepted`() {
        rating("lower-back", """{"kind": "STIFF", "severity": "MILD", "tagActivityId": null}""").andExpect { status { isOk() } }
    }

    @Test
    fun `a tag outside the tag options (future, too old, unknown) is INVALID_BODY_ENTRY and nothing is stored`() {
        listOf(103, 104, 999).forEach { id ->
            rating("lower-back", """{"kind": "SORE", "severity": "MILD", "tagActivityId": $id}""").problem(400, "INVALID_BODY_ENTRY")
        }
        assertThat(repo.rows).isEmpty()
    }

    @Test
    fun `an unknown part id is INVALID_BODY_ENTRY and is not echoed`() {
        rating("SECRET-PART", sore).problem(400, "INVALID_BODY_ENTRY").andExpect { jsonPath("$.detail") { value("Unknown body part") } }
        rating("lower-back-left", sore).problem(400, "INVALID_BODY_ENTRY")
        rating("Lower-Back", sore).problem(400, "INVALID_BODY_ENTRY")
        followUp("nope", """{"answer": "SAME"}""").problem(400, "INVALID_BODY_ENTRY")
        delete("nope").problem(400, "INVALID_BODY_ENTRY")
        assertThat(repo.rows).isEmpty()
    }

    @Test
    fun `missing or unknown kind or severity is INVALID_BODY_ENTRY`() {
        rating("lower-back", """{"severity": "MILD"}""").problem(400, "INVALID_BODY_ENTRY")
        rating("lower-back", """{"kind": "SORE"}""").problem(400, "INVALID_BODY_ENTRY")
        rating("lower-back", """{"kind": "TORN", "severity": "MILD"}""").problem(400, "INVALID_BODY_ENTRY")
        rating("lower-back", """{"kind": "SORE", "severity": "HUGE"}""").problem(400, "INVALID_BODY_ENTRY")
        rating("lower-back", """{"kind": "sore", "severity": "MILD"}""").problem(400, "INVALID_BODY_ENTRY")
        rating("lower-back", """{"kind": null, "severity": "MILD"}""").problem(400, "INVALID_BODY_ENTRY")
        rating("lower-back", """{"kind": 1, "severity": "MILD"}""").problem(400, "INVALID_BODY_ENTRY")
        rating("lower-back", """{"kind": "SORE", "severity": "MILD", "tagActivityId": "101"}""").problem(400, "INVALID_BODY_ENTRY")
        rating("lower-back", """{"kind": "SORE", "severity": "MILD", "tagActivityId": 1.5}""").problem(400, "INVALID_BODY_ENTRY")
        assertThat(repo.rows).isEmpty()
    }

    @Test
    fun `malformed JSON, a non-object body and an empty body are INVALID_BODY_ENTRY`() {
        rating("lower-back", """{"kind": """).problem(400, "INVALID_BODY_ENTRY")
        rating("lower-back", "not json").problem(400, "INVALID_BODY_ENTRY")
        rating("lower-back", "[1]").problem(400, "INVALID_BODY_ENTRY")
        rating("lower-back", "null").problem(400, "INVALID_BODY_ENTRY")
        rating("lower-back", null).problem(400, "INVALID_BODY_ENTRY")
        followUp("lower-back", """{"answer": """).problem(400, "INVALID_BODY_ENTRY")
        followUp("lower-back", null).problem(400, "INVALID_BODY_ENTRY")
    }

    // --- DELETE ---

    @Test
    fun `DELETE of a rating without an answer removes the row and returns the Body`() {
        rating("lower-back", sore)
        delete("lower-back").andExpect {
            status { isOk() }
            jsonPath("$.open.length()") { value(0) }
            jsonPath("$.today.length()") { value(0) }
            jsonPath("$.tagOptions.length()") { value(2) }
        }
        assertThat(repo.rows).isEmpty()
    }

    @Test
    fun `DELETE of a rating that carries an answer keeps the answer and clears kind, severity and tag`() {
        yesterdayRating(BodyPart.LOWER_BACK)
        rating("lower-back", """{"kind": "SORE", "severity": "MILD", "tagActivityId": 101}""")
        followUp("lower-back", """{"answer": "SAME"}""")

        delete("lower-back").andExpect {
            status { isOk() }
            jsonPath("$.today.length()") { value(1) }
            jsonPath("$.today[0].kind") { value(null) }
            jsonPath("$.today[0].severity") { value(null) }
            jsonPath("$.today[0].ratingTagActivityId") { value(null) }
            jsonPath("$.today[0].answer") { value("SAME") }
        }
    }

    @Test
    fun `DELETE is 404 NO_BODY_ENTRY when today has no rating, also for an answer-only row`() {
        delete("lower-back").problem(404, "NO_BODY_ENTRY")
        repo.rows += row(LocalDate.of(2026, 11, 20), BodyPart.LOWER_BACK, kind = null, severity = null, answer = BodyAnswer.SAME)
        delete("lower-back").problem(404, "NO_BODY_ENTRY")
        repo.rows += row(LocalDate.of(2026, 11, 19), BodyPart.NECK_BACK)
        delete("neck-back").problem(404, "NO_BODY_ENTRY")
    }

    // --- follow-up ---

    @Test
    fun `follow-up is 409 NO_FOLLOW_UP when the part was not open before today`() {
        followUp("lower-back", """{"answer": "BETTER"}""").problem(409, "NO_FOLLOW_UP")
        rating("lower-back", sore) // open today, but only since today
        followUp("lower-back", """{"answer": "BETTER"}""").problem(409, "NO_FOLLOW_UP")
        assertThat(repo.rows.single().answer).isNull()
    }

    @Test
    fun `follow-up is 409 when the last entry is more than 14 days old (lapsed)`() {
        repo.rows += row(LocalDate.of(2026, 11, 5), BodyPart.LOWER_BACK)
        followUp("lower-back", """{"answer": "SAME"}""").problem(409, "NO_FOLLOW_UP")
    }

    @Test
    fun `missing or unknown answer is INVALID_BODY_ENTRY, and GONE, BETTER, SAME, WORSE are accepted`() {
        yesterdayRating(BodyPart.LOWER_BACK)
        followUp("lower-back", """{}""").problem(400, "INVALID_BODY_ENTRY")
        followUp("lower-back", """{"answer": "FINE"}""").problem(400, "INVALID_BODY_ENTRY")
        followUp("lower-back", """{"answer": "better"}""").problem(400, "INVALID_BODY_ENTRY")
        followUp("lower-back", """{"answer": "SAME", "tagActivityId": 104}""").problem(400, "INVALID_BODY_ENTRY")
        for (a in listOf("GONE", "BETTER", "SAME", "WORSE")) {
            followUp("lower-back", """{"answer": "$a"}""").andExpect { status { isOk() }; jsonPath("$.today[0].answer") { value(a) } }
        }
    }

    @Test
    fun `follow-up across days rate today, due tomorrow, answer BETTER keeps it open, answer GONE closes it`() {
        rating("lower-back", sore).andExpect { jsonPath("$.followUps.length()") { value(0) } }

        clock.now = Instant.parse("2026-11-21T08:00:00Z")
        // Tomorrow the part is open (since 11-20) and due; read the Body via an unrelated rating.
        rating("neck-front", """{"kind": "STIFF", "severity": "MILD"}""").andExpect {
            jsonPath("$.followUps.length()") { value(1) }
            jsonPath("$.followUps[0].part") { value("lower-back") }
            jsonPath("$.followUps[0].last.date") { value("2026-11-20") }
            jsonPath("$.followUps[0].last.kind") { value("SORE") }
            jsonPath("$.followUps[0].last.severity") { value("MODERATE") }
            jsonPath("$.followUps[0].since") { value("2026-11-20") }
            jsonPath("$.open.length()") { value(2) }
        }

        followUp("lower-back", """{"answer": "BETTER"}""").andExpect {
            status { isOk() }
            jsonPath("$.followUps.length()") { value(0) }
            jsonPath("$.open[1].part") { value("lower-back") }
            jsonPath("$.open[1].trend") { value("BETTER") }
            jsonPath("$.today.length()") { value(2) }
        }

        // The answer can be changed all day; GONE closes the episode.
        followUp("lower-back", """{"answer": "GONE"}""").andExpect {
            status { isOk() }
            jsonPath("$.open.length()") { value(1) }
            jsonPath("$.open[0].part") { value("neck-front") }
            jsonPath("$.today[1].part") { value("lower-back") }
            jsonPath("$.today[1].answer") { value("GONE") }
        }

        clock.now = Instant.parse("2026-11-22T08:00:00Z")
        followUp("lower-back", """{"answer": "SAME"}""").problem(409, "NO_FOLLOW_UP")
    }

    // --- ADR 0002 section 6 ---

    @Test
    fun `ADR 0002 section 6 PUT, follow-up PUT and DELETE without or from a foreign Origin are 403 and store nothing`() {
        yesterdayRating(BodyPart.LOWER_BACK)
        val before = repo.rows.toList()
        for (origin in listOf(null, "http://evil.example")) {
            mvc.put("/api/body/today/neck-back") {
                contentType = MediaType.APPLICATION_JSON
                content = sore
                if (origin != null) header("Origin", origin)
            }.andExpect { status { isForbidden() } }
            mvc.put("/api/body/today/lower-back/follow-up") {
                contentType = MediaType.APPLICATION_JSON
                content = """{"answer": "SAME"}"""
                if (origin != null) header("Origin", origin)
            }.andExpect { status { isForbidden() } }
            mvc.delete("/api/body/today/lower-back") { if (origin != null) header("Origin", origin) }
                .andExpect { status { isForbidden() } }
        }
        assertThat(repo.rows).isEqualTo(before)
    }

    @Test
    fun `ADR 0002 section 6 PUT without a JSON content type is 415 and stores nothing`() {
        mvc.put("/api/body/today/neck-back") {
            contentType = MediaType.TEXT_PLAIN
            content = sore
            header("Origin", ALLOWED_ORIGIN)
        }.andExpect { status { isUnsupportedMediaType() } }
        yesterdayRating(BodyPart.LOWER_BACK)
        mvc.put("/api/body/today/lower-back/follow-up") {
            contentType = MediaType.TEXT_PLAIN
            content = """{"answer": "SAME"}"""
            header("Origin", ALLOWED_ORIGIN)
        }.andExpect { status { isUnsupportedMediaType() } }
        assertThat(repo.rows).hasSize(1)
    }
}
