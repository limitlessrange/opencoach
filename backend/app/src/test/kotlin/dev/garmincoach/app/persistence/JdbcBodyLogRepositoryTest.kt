package dev.garmincoach.app.persistence

import dev.garmincoach.app.support.testUser
import dev.garmincoach.app.support.PersistenceTest
import dev.garmincoach.core.body.BodyAnswer
import dev.garmincoach.core.body.BodyKind
import dev.garmincoach.core.body.BodyLogRow
import dev.garmincoach.core.body.BodyPart
import dev.garmincoach.core.body.BodySeverity
import dev.garmincoach.core.body.BodySource
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

/** ADR 0009 section 2: one row per (date, part), first `created_at` kept, activities by local start date. */
@PersistenceTest
class JdbcBodyLogRepositoryTest @Autowired constructor(
    private val repository: JdbcBodyLogRepository,
    private val jdbc: JdbcTemplate,
) {
    private val day = LocalDate.of(2026, 11, 20)
    private val t1 = Instant.parse("2026-11-20T06:41:00Z")
    private val t2 = Instant.parse("2026-11-20T09:00:00Z")

    private fun row(
        date: LocalDate = day,
        part: BodyPart = BodyPart.LOWER_BACK,
        kind: BodyKind? = BodyKind.SORE,
        severity: BodySeverity? = BodySeverity.MODERATE,
        answer: BodyAnswer? = null,
        ratingTag: Long? = null,
        answerTag: Long? = null,
        source: BodySource = BodySource.USER,
        created: Instant = t1,
        updated: Instant = t1,
    ) = BodyLogRow(date, part, kind, severity, answer, ratingTag, answerTag, source, created, updated)

    private fun activity(id: Long, typeKey: String?, local: String?, utc: String? = local?.let { "${it}Z" }, name: String? = "Act $id") {
        jdbc.update(
            """
            INSERT INTO activity (user_id, activity_id, name, type_key, start_time_local, start_time, summary_raw, summary_synced_at)
            VALUES (?, ?, ?, ?, ?::timestamp, ?::timestamptz, '{}'::jsonb, now())
            """.trimIndent(),
            testUser().value, id, name, typeKey, local, utc,
        )
    }

    @Test
    fun `a row with every column set reads back identical`() {
        activity(7, "running", "2026-11-19T18:00:00")
        activity(8, "cycling", "2026-11-20T05:00:00")
        val full = row(answer = BodyAnswer.WORSE, ratingTag = 7, answerTag = 8, source = BodySource.CHECKIN)

        repository.upsert(testUser(), full)

        assertThat(repository.find(testUser(), day, BodyPart.LOWER_BACK)).isEqualTo(full)
    }

    @Test
    fun `rating-only and answer-only rows read back with their nulls`() {
        repository.upsert(testUser(), row(part = BodyPart.KNEE_LEFT))
        repository.upsert(testUser(), row(part = BodyPart.KNEE_RIGHT, kind = null, severity = null, answer = BodyAnswer.GONE))

        assertThat(repository.find(testUser(), day, BodyPart.KNEE_LEFT)).isEqualTo(row(part = BodyPart.KNEE_LEFT))
        assertThat(repository.find(testUser(), day, BodyPart.KNEE_RIGHT)).isEqualTo(
            row(part = BodyPart.KNEE_RIGHT, kind = null, severity = null, answer = BodyAnswer.GONE),
        )
    }

    @Test
    fun `find is null for an unknown date or part`() {
        repository.upsert(testUser(), row())
        assertThat(repository.find(testUser(), day, BodyPart.LOWER_BACK)).isEqualTo(row()) // the row that is there (U4 pair)
        assertThat(repository.find(testUser(), day.minusDays(1), BodyPart.LOWER_BACK)).isNull()
        assertThat(repository.find(testUser(), day, BodyPart.NECK_BACK)).isNull()
    }

    @Test
    fun `upserting the same date and part replaces the values but keeps the first created_at`() {
        repository.upsert(testUser(), row(severity = BodySeverity.MILD, created = t1, updated = t1))
        repository.upsert(testUser(), row(severity = BodySeverity.BAD, answer = BodyAnswer.SAME, created = t2, updated = t2))

        assertThat(jdbc.queryForObject("SELECT count(*) FROM body_log", Int::class.java)).isEqualTo(1)
        assertThat(repository.find(testUser(), day, BodyPart.LOWER_BACK))
            .isEqualTo(row(severity = BodySeverity.BAD, answer = BodyAnswer.SAME, created = t1, updated = t2))
    }

    @Test
    fun `delete removes only that date and part`() {
        repository.upsert(testUser(), row())
        repository.upsert(testUser(), row(part = BodyPart.NECK_BACK))
        repository.upsert(testUser(), row(date = day.minusDays(1)))

        repository.delete(testUser(), day, BodyPart.LOWER_BACK)

        assertThat(repository.all(testUser()).map { it.date to it.part })
            .containsExactly(day.minusDays(1) to BodyPart.LOWER_BACK, day to BodyPart.NECK_BACK)
    }

    @Test
    fun `all returns oldest first, then catalogue order`() {
        repository.upsert(testUser(), row(date = day, part = BodyPart.LOWER_BACK))
        repository.upsert(testUser(), row(date = day, part = BodyPart.NECK_BACK))
        repository.upsert(testUser(), row(date = day.minusDays(2), part = BodyPart.KNEE_LEFT))

        assertThat(repository.all(testUser()).map { it.date to it.part }).containsExactly(
            day.minusDays(2) to BodyPart.KNEE_LEFT, day to BodyPart.NECK_BACK, day to BodyPart.LOWER_BACK,
        )
    }

    @Test
    fun `deleting an activity nulls the tags instead of deleting the row`() {
        activity(7, "running", "2026-11-19T18:00:00")
        repository.upsert(testUser(), row(ratingTag = 7, answerTag = 7, answer = BodyAnswer.SAME))

        jdbc.update("DELETE FROM activity WHERE activity_id = 7")

        val found = repository.find(testUser(), day, BodyPart.LOWER_BACK)
        assertThat(found).isNotNull
        assertThat(found?.ratingTagActivityId).isNull()
        assertThat(found?.answerTagActivityId).isNull()
    }

    @Test
    fun `activitiesByLocalDate uses the local start date inclusive, skips null type_key, newest first`() {
        activity(1, "running", "2026-11-17T23:59:59", "2026-11-17T22:59:59Z")
        activity(2, "running", "2026-11-18T00:00:00", "2026-11-17T23:00:00Z")
        activity(3, "cycling", "2026-11-19T07:00:00", "2026-11-19T06:00:00Z", name = null)
        activity(4, null, "2026-11-19T08:00:00", "2026-11-19T07:00:00Z")
        activity(5, "yoga", "2026-11-20T23:59:59", "2026-11-20T22:59:59Z")
        activity(6, "yoga", "2026-11-21T00:00:00", "2026-11-20T23:00:00Z")

        val found = repository.activitiesByLocalDate(testUser(), LocalDate.of(2026, 11, 18), LocalDate.of(2026, 11, 20))

        assertThat(found.map { it.id }).containsExactly(5L, 3L, 2L)
        assertThat(found[1].name).isNull()
        assertThat(found[1].startTimeLocal).isEqualTo(LocalDateTime.of(2026, 11, 19, 7, 0))
        assertThat(found[1].startTime).isEqualTo(Instant.parse("2026-11-19T06:00:00Z"))
        assertThat(found[1].typeKey).isEqualTo("cycling")
    }

    @Test
    fun `activity by id is null for a missing id or a null type_key`() {
        activity(1, "running", "2026-11-19T07:00:00")
        activity(2, null, "2026-11-19T08:00:00")

        assertThat(repository.activity(testUser(), 1)?.typeKey).isEqualTo("running")
        assertThat(repository.activity(testUser(), 2)).isNull()
        assertThat(repository.activity(testUser(), 99)).isNull()
    }
}
