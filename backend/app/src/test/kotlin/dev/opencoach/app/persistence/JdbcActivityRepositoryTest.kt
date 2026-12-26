package dev.opencoach.app.persistence

import dev.opencoach.app.support.testUser
import dev.opencoach.app.support.PersistenceTest
import dev.opencoach.app.support.activityDetail
import dev.opencoach.app.support.activityFile
import dev.opencoach.app.support.activitySummary
import dev.opencoach.app.support.TEST_NOW
import dev.opencoach.core.sync.port.FailedRetryRule
import dev.opencoach.core.sync.port.PendingActivity
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import java.time.Duration
import java.time.Instant

@PersistenceTest
class JdbcActivityRepositoryTest @Autowired constructor(
    private val repository: JdbcActivityRepository,
    private val jdbc: JdbcTemplate,
) {
    private fun status(id: Long): Map<String, Any?> = jdbc.queryForMap(
        "SELECT file_status, file_attempts, file_error, detail_synced_at, file_synced_at FROM activity WHERE activity_id = ?", id,
    )

    private fun sampleBpms(id: Long): List<Int> = jdbc.queryForList(
        "SELECT bpm::int FROM activity_heart_rate_sample WHERE activity_id = ? ORDER BY ts", Int::class.javaObjectType, id,
    ).map { checkNotNull(it) }

    @Test
    fun `upsertSummaries returns only the ids it inserted, not the known rows it updated (ADR 0001 A1_7)`() {
        assertThat(repository.upsertSummaries(testUser(), listOf(activitySummary(1), activitySummary(2)))).containsExactlyInAnyOrder(1L, 2L)

        val second = repository.upsertSummaries(testUser(), listOf(activitySummary(1, name = "Renamed"), activitySummary(2), activitySummary(3)))

        assertThat(second).describedAs("1 and 2 are known; their update is not an insert").containsExactly(3L)
        assertThat(repository.upsertSummaries(testUser(), listOf(activitySummary(3)))).isEmpty()
        assertThat(repository.upsertSummaries(testUser(), emptyList())).isEmpty()
    }

    @Test
    fun `first_synced_at is set when an activity is first stored and kept on a re-sync`() {
        repository.upsertSummaries(testUser(), listOf(activitySummary(1)))
        val first = jdbc.queryForObject("SELECT first_synced_at FROM activity WHERE activity_id = 1", java.sql.Timestamp::class.java)
        val syncedAt = jdbc.queryForObject("SELECT summary_synced_at FROM activity WHERE activity_id = 1", java.sql.Timestamp::class.java)
        assertThat(first).describedAs("set on insert, to the same time as summary_synced_at").isNotNull().isEqualTo(syncedAt)

        jdbc.update("UPDATE activity SET first_synced_at = '2020-01-01T00:00:00Z' WHERE activity_id = 1") // an older arrival than the (fixed) clock
        repository.upsertSummaries(testUser(), listOf(activitySummary(1, name = "Renamed")))

        assertThat(jdbc.queryForObject("SELECT first_synced_at::text FROM activity WHERE activity_id = 1", String::class.java)).startsWith("2020-01-01")
        assertThat(jdbc.queryForObject("SELECT name FROM activity WHERE activity_id = 1", String::class.java)).isEqualTo("Renamed")
    }

    @Test
    fun `new activities start pending and store the zone array and raw`() {
        repository.upsertSummaries(testUser(), listOf(activitySummary(1)))

        val row = jdbc.queryForMap(
            "SELECT file_status, detail_synced_at, hr_time_in_zone_seconds::text AS zones, summary_raw ->> 'activityId' AS id FROM activity",
        )
        assertThat(row["file_status"]).isEqualTo("PENDING")
        assertThat(row["detail_synced_at"]).isNull()
        assertThat(row["zones"]).isEqualTo("{60,600,NULL,300,0}")
        assertThat(row["id"]).isEqualTo("1")
    }

    @Test
    fun `re-upserting a summary updates it but keeps detail and file state`() {
        repository.upsertSummaries(testUser(), listOf(activitySummary(1, name = "Before")))
        repository.saveDetail(testUser(), activityDetail(1))
        repository.saveFile(testUser(), activityFile(1, 100, 110, 120))

        repository.upsertSummaries(testUser(), listOf(activitySummary(1, name = "After", averageHeartRate = 150.0)))

        val row = jdbc.queryForMap(
            "SELECT name, average_heart_rate, file_status, detail_synced_at, recovery_heart_rate, detail_raw ->> 'activityId' AS d FROM activity",
        )
        assertThat(row["name"]).isEqualTo("After")
        assertThat(row["average_heart_rate"]).isEqualTo(150.0)
        assertThat(row["file_status"]).isEqualTo("DONE")
        assertThat(row["detail_synced_at"]).isNotNull()
        assertThat(row["recovery_heart_rate"]).isEqualTo(30)
        assertThat(row["d"]).isEqualTo("1")
        assertThat(sampleBpms(1)).containsExactly(100, 110, 120)
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity", Int::class.java)).isEqualTo(1)
    }

    @Test
    fun `saveFile twice replaces the samples`() {
        repository.upsertSummaries(testUser(), listOf(activitySummary(1)))

        repository.saveFile(testUser(), activityFile(1, 100, 110, 120))
        repository.saveFile(testUser(), activityFile(1, 90, 95))

        assertThat(sampleBpms(1)).containsExactly(90, 95)
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity_file", Int::class.java)).isEqualTo(1)
        val s = status(1)
        assertThat(s["file_status"]).isEqualTo("DONE")
        assertThat(s["file_error"]).isNull()
        assertThat(s["file_synced_at"]).isNotNull()
    }

    @Test
    fun `saveFile clears an earlier error`() {
        repository.upsertSummaries(testUser(), listOf(activitySummary(1)))
        repository.recordFileFailure(testUser(), 1, "boom", maxAttempts = 3)

        repository.saveFile(testUser(), activityFile(1, 100))

        assertThat(status(1)["file_error"]).isNull()
        assertThat(status(1)["file_status"]).isEqualTo("DONE")
    }

    @Test
    fun `findPending returns newest first, limited, with flags`() {
        repository.upsertSummaries(testUser(), 
            listOf(
                activitySummary(1, startTime = Instant.parse("2026-03-01T08:00:00Z")),
                activitySummary(2, startTime = Instant.parse("2026-03-03T08:00:00Z")),
                activitySummary(3, startTime = Instant.parse("2026-03-02T08:00:00Z")),
                activitySummary(4, startTime = null),
                activitySummary(5, startTime = Instant.parse("2026-03-04T08:00:00Z")),
            ),
        )
        // 5: fully done -> not pending. 3: detail done, file pending. 2: file unavailable, detail missing.
        repository.saveDetail(testUser(), activityDetail(5))
        repository.saveFile(testUser(), activityFile(5, 100))
        repository.saveDetail(testUser(), activityDetail(3))
        repository.markFileUnavailable(testUser(), 2, "no file")
        repository.recordFileFailure(testUser(), 1, "x", maxAttempts = 5)

        val pending = repository.findPending(testUser(), 10)

        assertThat(pending).containsExactly(
            PendingActivity(2, needsDetail = true, needsFile = false),
            PendingActivity(3, needsDetail = false, needsFile = true),
            PendingActivity(1, needsDetail = true, needsFile = true),
            PendingActivity(4, needsDetail = true, needsFile = true),
        )
        assertThat(repository.findPending(testUser(), 2).map { it.activityId }).containsExactly(2, 3)
    }

    @Test
    fun `recordFileFailure retries until max attempts then fails`() {
        repository.upsertSummaries(testUser(), listOf(activitySummary(1)))

        repository.recordFileFailure(testUser(), 1, "first", maxAttempts = 3)
        repository.recordFileFailure(testUser(), 1, "second", maxAttempts = 3)
        assertThat(status(1)["file_status"]).isEqualTo("PENDING")
        assertThat(status(1)["file_attempts"]).isEqualTo(2)

        repository.recordFileFailure(testUser(), 1, "third", maxAttempts = 3)

        assertThat(status(1)["file_status"]).isEqualTo("FAILED")
        assertThat(status(1)["file_attempts"]).isEqualTo(3)
        assertThat(status(1)["file_error"]).isEqualTo("third")
    }

    @Test
    fun `markFileUnavailable sets status and reason and is not pending for files`() {
        repository.upsertSummaries(testUser(), listOf(activitySummary(1)))
        repository.saveDetail(testUser(), activityDetail(1))

        repository.markFileUnavailable(testUser(), 1, "manual entry")

        assertThat(status(1)["file_status"]).isEqualTo("UNAVAILABLE")
        assertThat(status(1)["file_error"]).isEqualTo("manual entry")
        assertThat(repository.findPending(testUser(), 10)).isEmpty()
    }

    /** Puts the last failed attempt of [part] this long before now; null = a row from before the time was kept. */
    private fun failedAgo(id: Long, part: String, ago: Duration?, attempts: Int = 3) = jdbc.update(
        "UPDATE activity SET ${part}_status = 'FAILED', ${part}_attempts = ?, ${part}_failed_at = CAST(? AS timestamptz) WHERE activity_id = ?",
        attempts, ago?.let { TEST_NOW.minus(it).toString() }, id,
    )

    @Test
    fun `findFailedDue gives what is due by the rule, the longest waiting first, only the parts that are due (ADR 0048 R38)`() {
        val day = Duration.ofDays(1)
        repository.upsertSummaries(testUser(), (1L..8L).map { activitySummary(it) })
        failedAgo(1, "detail", day) // due, to the second
        failedAgo(2, "detail", day.minusSeconds(1)) // not yet
        failedAgo(3, "file", null) // from before the time was kept: due, before all others
        failedAgo(4, "file", day.multipliedBy(6), attempts = 10) // once a week from the tenth attempt
        failedAgo(5, "file", day.multipliedBy(7), attempts = 10)
        failedAgo(6, "detail", day.multipliedBy(2), attempts = 9)
        failedAgo(6, "file", Duration.ofHours(1))
        repository.markFileUnavailable(testUser(), 7, "HTTP 404")

        val due = repository.findFailedDue(testUser(), FailedRetryRule(), 10)

        assertThat(due).containsExactly(
            PendingActivity(3, needsDetail = false, needsFile = true),
            PendingActivity(5, needsDetail = false, needsFile = true),
            PendingActivity(6, needsDetail = true, needsFile = false),
            PendingActivity(1, needsDetail = true, needsFile = false),
        )
        assertThat(repository.findFailedDue(testUser(), FailedRetryRule(), 2).map { it.activityId }).containsExactly(3, 5)
    }

    @Test
    fun `a failed attempt keeps its time, so a FAILED part is not due again at once (ADR 0048 R38)`() {
        repository.upsertSummaries(testUser(), listOf(activitySummary(1)))

        repository.recordDetailFailure(testUser(), 1, "x", maxAttempts = 1)
        repository.recordFileFailure(testUser(), 1, "x", maxAttempts = 1)

        assertThat(repository.findFailedDue(testUser(), FailedRetryRule(), 10)).isEmpty()
        assertThat(repository.findFailedDue(testUser(), FailedRetryRule(after = Duration.ZERO), 10))
            .containsExactly(PendingActivity(1, needsDetail = true, needsFile = true))
    }

    @Test
    fun `a file that comes in after it was given up on has its sets read again, a normal one keeps its status (ADR 0048 R38)`() {
        fun strength(id: Long) = jdbc.queryForObject("SELECT strength_status FROM activity WHERE activity_id = ?", String::class.java, id)
        repository.upsertSummaries(testUser(), listOf(activitySummary(1), activitySummary(2)))
        repository.recordFileFailure(testUser(), 1, "x", maxAttempts = 1)
        assertThat(strength(1)).isEqualTo("NONE")
        jdbc.update("UPDATE activity SET strength_status = 'NONE' WHERE activity_id = 2")

        repository.saveFile(testUser(), activityFile(1, 100))
        repository.saveFile(testUser(), activityFile(2, 100))

        assertThat(status(1)["file_status"]).isEqualTo("DONE")
        assertThat(strength(1)).isEqualTo("PENDING")
        assertThat(strength(2)).isEqualTo("NONE")
        assertThat(jdbc.queryForObject("SELECT route_status FROM activity WHERE activity_id = 1", String::class.java)).isNotEqualTo("PENDING")
    }

    private fun detail(id: Long): Map<String, Any?> = jdbc.queryForMap(
        "SELECT detail_status, detail_attempts, detail_error, detail_synced_at FROM activity WHERE activity_id = ?", id,
    )

    @Test
    fun `new activities start with detail pending and saveDetail marks it done`() {
        repository.upsertSummaries(testUser(), listOf(activitySummary(1)))
        assertThat(detail(1)["detail_status"]).isEqualTo("PENDING")
        repository.recordDetailFailure(testUser(), 1, "flaky", maxAttempts = 3)

        repository.saveDetail(testUser(), activityDetail(1))

        assertThat(detail(1)["detail_status"]).isEqualTo("DONE")
        assertThat(detail(1)["detail_error"]).isNull()
        assertThat(detail(1)["detail_synced_at"]).isNotNull()
        assertThat(repository.findPending(testUser(), 10).single().needsDetail).isFalse()
    }

    @Test
    fun `recordDetailFailure retries until max attempts, then the activity stops being pending for detail`() {
        repository.upsertSummaries(testUser(), listOf(activitySummary(1)))
        repository.saveFile(testUser(), activityFile(1, 100))

        repository.recordDetailFailure(testUser(), 1, "first", maxAttempts = 2)
        assertThat(detail(1)["detail_status"]).isEqualTo("PENDING")
        assertThat(detail(1)["detail_attempts"]).isEqualTo(1)
        assertThat(repository.findPending(testUser(), 10)).containsExactly(PendingActivity(1, needsDetail = true, needsFile = false))

        repository.recordDetailFailure(testUser(), 1, "second", maxAttempts = 2)

        assertThat(detail(1)["detail_status"]).isEqualTo("FAILED")
        assertThat(detail(1)["detail_error"]).isEqualTo("second")
        assertThat(repository.findPending(testUser(), 10)).isEmpty()
    }

    @Test
    fun `markDetailUnavailable is final`() {
        repository.upsertSummaries(testUser(), listOf(activitySummary(1)))
        repository.saveFile(testUser(), activityFile(1, 100))

        repository.markDetailUnavailable(testUser(), 1, "HTTP 403")

        assertThat(detail(1)["detail_status"]).isEqualTo("UNAVAILABLE")
        assertThat(detail(1)["detail_error"]).isEqualTo("HTTP 403")
        assertThat(repository.findPending(testUser(), 10)).isEmpty()
    }

    @Test
    fun `re-upserting a summary keeps detail failure state`() {
        repository.upsertSummaries(testUser(), listOf(activitySummary(1)))
        repository.recordDetailFailure(testUser(), 1, "x", maxAttempts = 1)

        repository.upsertSummaries(testUser(), listOf(activitySummary(1, name = "Renamed")))

        assertThat(detail(1)["detail_status"]).isEqualTo("FAILED")
        assertThat(detail(1)["detail_attempts"]).isEqualTo(1)
    }

    @Test
    fun `empty summary list is a no-op`() {
        repository.upsertSummaries(testUser(), emptyList())

        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity", Int::class.java)).isZero()
        // The same count sees a stored summary (ADR 0019 U4: the zero is not row-level security hiding rows).
        repository.upsertSummaries(testUser(), listOf(activitySummary(1)))
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity", Int::class.java)).isEqualTo(1)
    }
}
