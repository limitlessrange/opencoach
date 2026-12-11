package dev.garmincoach.app.persistence

import dev.garmincoach.app.support.testUser
import dev.garmincoach.app.support.PersistenceTest
import dev.garmincoach.core.owner.*
import dev.garmincoach.app.support.activityFile
import dev.garmincoach.app.support.activitySummary
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Instant

/** ADR 0008 section 1 / I9: one batched read of every activity with a start time. */
@PersistenceTest
class JdbcInsightsQueriesTest @Autowired constructor(
    private val queries: JdbcInsightsQueries,
    private val activities: JdbcActivityRepository,
) {
    private fun t(text: String) = Instant.parse(text)

    private fun save(id: Long, start: String?, type: String? = "running", duration: Double? = 1800.0) =
        activities.upsertSummaries(testUser(), listOf(activitySummary(id, start?.let(::t)).copy(typeKey = type, durationSeconds = duration)))

    @Test
    fun `sessions are ascending by start then id, include a null type, and exclude rows without a start time`() {
        save(3, "2026-03-12T08:00:00Z")
        save(2, "2026-03-10T08:00:00Z", type = null)
        save(5, "2026-03-12T08:00:00Z", type = "yoga")
        save(1, "2026-03-11T08:00:00Z")
        save(9, null)

        val sessions = queries.sessions()

        assertThat(sessions.map { it.id }).containsExactly(2, 1, 3, 5)
        assertThat(sessions.map { it.typeKey }).containsExactly(null, "running", "running", "yoga")
        assertThat(sessions.first().startTime).isEqualTo(t("2026-03-10T08:00:00Z"))
        assertThat(sessions.first().startTimeLocal).isNotNull()
        assertThat(sessions.first().durationSeconds).isEqualTo(1800.0)
    }

    @Test
    fun `lastHeartRate is the newest sample for rows without a duration only`() {
        save(1, "2026-03-10T08:00:00Z", duration = null)
        activities.saveFile(testUser(), activityFile(1, 100, 120, 130, start = t("2026-03-10T08:00:00Z")))
        save(2, "2026-03-11T08:00:00Z", duration = null)
        save(3, "2026-03-12T08:00:00Z", duration = 1800.0)
        activities.saveFile(testUser(), activityFile(3, 100, 120, start = t("2026-03-12T08:00:00Z")))

        val byId = queries.sessions().associateBy { it.id }

        assertThat(byId.getValue(1).lastHeartRate).isEqualTo(t("2026-03-10T08:00:02Z"))
        assertThat(byId.getValue(2).lastHeartRate).isNull()
        assertThat(byId.getValue(3).lastHeartRate).isNull()
    }

    @Test
    fun `an empty table gives no sessions`() {
        assertThat(queries.sessions()).isEmpty()
        save(1, "2026-11-10T08:00:00Z") // U4 pair: the same read sees a stored session
        assertThat(queries.sessions().map { it.id }).containsExactly(1L)
    }
}
