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
import org.springframework.test.web.servlet.put
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** ADR 0009 section 7 "Contract nullability fixtures" for `Body`: one payload per branch, asserted on the raw JSON. */
@WebMvcTest(controllers = [BodyController::class], properties = ["garmincoach.sync.zone=UTC"])
@Import(BodyJsonShapeTest.Wiring::class, WebMvcCurrentUser::class)
class BodyJsonShapeTest {

    @TestConfiguration(proxyBeanMethods = false)
    class Wiring {
        @Bean fun bodyLog() = FakeBodyLogRepository()
        @Bean fun clock() = MutableClock(Instant.parse("2026-11-20T10:00:00Z"))
        @Bean fun syncProperties() = SyncProperties(zone = ZoneId.of("UTC"))
        @Bean fun bodyService(repo: FakeBodyLogRepository, clock: Clock) = BodyService(repo, clock, ZoneId.of("UTC"), FakeJournalRepository())
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var repo: FakeBodyLogRepository
    @Autowired lateinit var json: JsonMapper

    private val at = Instant.parse("2026-11-19T06:00:00Z")

    private fun d(day: Int) = LocalDate.of(2026, 11, day)

    private fun row(
        day: Int,
        part: BodyPart,
        kind: BodyKind? = null,
        severity: BodySeverity? = null,
        answer: BodyAnswer? = null,
        source: BodySource = BodySource.USER,
        ratingTag: Long? = null,
    ) = BodyLogRow(d(day), part, kind, severity, answer, ratingTag, null, source, at, at).also { repo.rows += it }

    @BeforeEach
    fun reset() {
        repo.rows.clear()
        repo.activities.clear()
    }

    private fun body(): JsonNode {
        // Any write returns the whole Body; rate an unrelated part and read it back.
        val text = mvc.put("/api/body/today/neck-front") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"kind": "STIFF", "severity": "MILD"}"""
            header("Origin", ALLOWED_ORIGIN)
        }.andReturn().response.contentAsString
        return json.readTree(text)
    }

    private fun JsonNode.part(list: String, id: String): JsonNode =
        get(list).first { it.get("part").stringValue() == id }

    private fun JsonNode.strings(): List<String> = (0 until size()).map { get(it).stringValue() }

    @Test
    fun `all four lists are present and empty-or-minimal when there is no history`() {
        val node = body()
        assertThat(node.propertyNames().asSequence().toList()).containsExactlyInAnyOrder("open", "today", "followUps", "tagOptions")
        assertThat(node.get("followUps").size()).isZero()
        assertThat(node.get("tagOptions").size()).isZero()
        val open = node.get("open")[0]
        assertThat(open.propertyNames().asSequence().toList()).containsExactlyInAnyOrder(
            "part", "kind", "severity", "since", "lastEntryDate", "trend", "source", "flags", "onsetAfter",
        )
        assertThat(open.get("trend").isNull).isTrue()
        assertThat(open.get("flags").isArray && open.get("flags").isEmpty).isTrue()
        assertThat(open.get("onsetAfter").isArray && open.get("onsetAfter").isEmpty).isTrue()
    }

    @Test
    fun `OpenPart trend is null, BETTER, SAME and WORSE, and source CHECKIN is carried from the onset row`() {
        row(18, BodyPart.KNEE_LEFT, BodyKind.STIFF, BodySeverity.MILD, source = BodySource.CHECKIN)
        row(19, BodyPart.KNEE_LEFT, answer = BodyAnswer.BETTER)
        row(19, BodyPart.KNEE_RIGHT, BodyKind.SORE, BodySeverity.MILD)
        row(20, BodyPart.KNEE_RIGHT, answer = BodyAnswer.SAME)
        row(19, BodyPart.BICEPS_LEFT, BodyKind.SORE, BodySeverity.MODERATE)
        row(20, BodyPart.BICEPS_LEFT, answer = BodyAnswer.WORSE)

        val node = body()

        val left = node.part("open", "knee-left")
        assertThat(left.get("trend").stringValue()).isEqualTo("BETTER")
        assertThat(left.get("source").stringValue()).isEqualTo("CHECKIN")
        assertThat(left.get("since").stringValue()).isEqualTo("2026-11-18")
        assertThat(left.get("lastEntryDate").stringValue()).isEqualTo("2026-11-19")
        assertThat(node.part("open", "knee-right").get("trend").stringValue()).isEqualTo("SAME")
        assertThat(node.part("open", "biceps-left").get("trend").stringValue()).isEqualTo("WORSE")
        assertThat(node.part("open", "biceps-left").get("source").stringValue()).isEqualTo("USER")
        assertThat(node.part("open", "biceps-left").get("kind").stringValue()).isEqualTo("SORE")
    }

    @Test
    fun `OpenPart flags BAD_PAIN, PERSISTENT and WORSENING each appear, in that order`() {
        // all three: PAIN BAD since 11-05 (15 days), last three answers WORSE
        row(5, BodyPart.LOWER_BACK, BodyKind.PAIN, BodySeverity.BAD)
        row(12, BodyPart.LOWER_BACK, answer = BodyAnswer.WORSE)
        row(16, BodyPart.LOWER_BACK, answer = BodyAnswer.WORSE)
        row(19, BodyPart.LOWER_BACK, answer = BodyAnswer.WORSE)
        // BAD_PAIN only
        row(19, BodyPart.NECK_BACK, BodyKind.PAIN, BodySeverity.BAD)
        // PERSISTENT only
        row(6, BodyPart.TRICEPS_LEFT, BodyKind.SORE, BodySeverity.MILD)
        row(13, BodyPart.TRICEPS_LEFT, answer = BodyAnswer.SAME)
        row(19, BodyPart.TRICEPS_LEFT, answer = BodyAnswer.SAME)
        // WORSENING only
        row(15, BodyPart.WRIST_LEFT, BodyKind.SORE, BodySeverity.MILD)
        row(17, BodyPart.WRIST_LEFT, answer = BodyAnswer.WORSE)
        row(18, BodyPart.WRIST_LEFT, answer = BodyAnswer.WORSE)
        row(19, BodyPart.WRIST_LEFT, answer = BodyAnswer.WORSE)

        val node = body()

        fun flags(id: String) = node.part("open", id).get("flags").strings()
        assertThat(flags("lower-back")).containsExactly("BAD_PAIN", "PERSISTENT", "WORSENING")
        assertThat(flags("neck-back")).containsExactly("BAD_PAIN")
        assertThat(flags("triceps-left")).containsExactly("PERSISTENT")
        assertThat(flags("wrist-left")).containsExactly("WORSENING")
    }

    @Test
    fun `onsetAfter is empty without activities, AUTO with them, and TAGGED with a null name`() {
        repo.activities += BodyActivity(
            201, "running", "Morning run", Instant.parse("2026-11-17T07:00:00Z"), LocalDateTime.parse("2026-11-17T07:00:00"),
        )
        repo.activities += BodyActivity(
            202, "yoga", null, Instant.parse("2026-11-16T18:00:00Z"), LocalDateTime.parse("2026-11-16T18:00:00"),
        )
        row(18, BodyPart.QUAD_MIDDLE_LEFT, BodyKind.SORE, BodySeverity.MILD) // day before = 11-17: AUTO
        row(18, BodyPart.QUAD_MIDDLE_RIGHT, BodyKind.SORE, BodySeverity.MILD, ratingTag = 202) // TAGGED, name null
        row(19, BodyPart.REAR_DELTOID_LEFT, BodyKind.SORE, BodySeverity.MILD) // day before = 11-18: none

        val node = body()

        val auto = node.part("open", "quad-middle-left").get("onsetAfter")
        assertThat(auto.size()).isEqualTo(1)
        assertThat(auto[0].propertyNames().asSequence().toList())
            .containsExactlyInAnyOrder("activityId", "typeKey", "name", "startTimeLocal", "source")
        assertThat(auto[0].get("activityId").longValue()).isEqualTo(201)
        assertThat(auto[0].get("source").stringValue()).isEqualTo("AUTO")
        assertThat(auto[0].get("name").stringValue()).isEqualTo("Morning run")
        assertThat(auto[0].get("startTimeLocal").stringValue()).isEqualTo("2026-11-17T07:00:00")
        val tagged = node.part("open", "quad-middle-right").get("onsetAfter")
        assertThat(tagged.size()).isEqualTo(1)
        assertThat(tagged[0].get("source").stringValue()).isEqualTo("TAGGED")
        assertThat(tagged[0].get("name").isNull).isTrue()
        assertThat(node.part("open", "rear-deltoid-left").get("onsetAfter").isEmpty).isTrue()
    }

    @Test
    fun `TodayEntry shows answer-only with null kind and severity, and rating-only with a null answer`() {
        row(19, BodyPart.LOWER_BACK, BodyKind.SORE, BodySeverity.MODERATE)
        row(20, BodyPart.LOWER_BACK, answer = BodyAnswer.BETTER) // answer-only
        row(20, BodyPart.KNEE_LEFT, BodyKind.STIFF, BodySeverity.MILD) // rating-only

        val node = body()

        val answerOnly = node.part("today", "lower-back")
        assertThat(answerOnly.propertyNames().asSequence().toList()).containsExactlyInAnyOrder(
            "part", "kind", "severity", "answer", "ratingTagActivityId", "answerTagActivityId", "updatedAt",
        )
        assertThat(answerOnly.get("kind").isNull).isTrue()
        assertThat(answerOnly.get("severity").isNull).isTrue()
        assertThat(answerOnly.get("answer").stringValue()).isEqualTo("BETTER")
        assertThat(answerOnly.get("ratingTagActivityId").isNull).isTrue()
        assertThat(answerOnly.get("answerTagActivityId").isNull).isTrue()
        assertThat(answerOnly.get("updatedAt").stringValue()).isEqualTo("2026-11-19T06:00:00Z")
        val ratingOnly = node.part("today", "knee-left")
        assertThat(ratingOnly.get("kind").stringValue()).isEqualTo("STIFF")
        assertThat(ratingOnly.get("severity").stringValue()).isEqualTo("MILD")
        assertThat(ratingOnly.get("answer").isNull).isTrue()
        // today's entries are in catalogue order
        assertThat((0 until node.get("today").size()).map { node.get("today")[it].get("part").stringValue() }).containsExactly("neck-front", "lower-back", "knee-left")
    }

    @Test
    fun `FollowUp has part, last, onsetAfter and since`() {
        row(19, BodyPart.LOWER_BACK, BodyKind.PAIN, BodySeverity.MILD)

        val follow = body().part("followUps", "lower-back")

        assertThat(follow.propertyNames().asSequence().toList()).containsExactlyInAnyOrder("part", "last", "onsetAfter", "since")
        assertThat(follow.get("last").propertyNames().asSequence().toList()).containsExactlyInAnyOrder("date", "kind", "severity")
        assertThat(follow.get("last").get("date").stringValue()).isEqualTo("2026-11-19")
        assertThat(follow.get("last").get("kind").stringValue()).isEqualTo("PAIN")
        assertThat(follow.get("last").get("severity").stringValue()).isEqualTo("MILD")
        assertThat(follow.get("since").stringValue()).isEqualTo("2026-11-19")
        assertThat(follow.get("onsetAfter").isArray).isTrue()
    }
}
