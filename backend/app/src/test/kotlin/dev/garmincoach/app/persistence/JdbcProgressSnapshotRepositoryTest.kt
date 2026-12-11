package dev.garmincoach.app.persistence

import dev.garmincoach.app.support.testUser
import dev.garmincoach.app.support.PersistenceTest
import dev.garmincoach.core.model.ProgressSnapshot
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import java.time.Instant
import java.time.LocalDate

@PersistenceTest
class JdbcProgressSnapshotRepositoryTest @Autowired constructor(
    private val repository: JdbcProgressSnapshotRepository,
    private val jdbc: JdbcTemplate,
) {
    private val day = LocalDate.of(2026, 11, 18)

    private fun snapshot(date: LocalDate, at: String, steps: Int? = 100) =
        ProgressSnapshot(date, Instant.parse(at), steps, 1, 2, 3, 4, 5)

    @Test
    fun `V49 adds a nullable body_battery_latest`() {
        val column = jdbc.queryForMap(
            "SELECT data_type, is_nullable, column_default FROM information_schema.columns WHERE table_name = 'daily_progress' AND column_name = 'body_battery_latest'",
        )
        assertThat(column["data_type"]).isEqualTo("smallint")
        assertThat(column["is_nullable"]).isEqualTo("YES")
        assertThat(column["column_default"]).isNull()
    }

    @Test
    fun `the latest Body Battery value round-trips, and a row without one reads null`() {
        repository.insert(testUser(), snapshot(day, "2026-11-18T10:00:00Z").copy(bodyBatteryLatest = 57))
        assertThat(repository.latest(testUser(), day)?.bodyBatteryLatest).isEqualTo(57)

        repository.insert(testUser(), snapshot(day, "2026-11-18T11:00:00Z"))
        assertThat(repository.latest(testUser(), day)?.bodyBatteryLatest).isNull()
    }

    @Test
    fun `latest is null without snapshots`() {
        repository.insert(testUser(), snapshot(day.minusDays(1), "2026-11-17T10:00:00Z"))
        assertThat(repository.latest(testUser(), day)).isNull()
        assertThat(repository.latest(testUser(), day.minusDays(1))).isNotNull() // the day that has one (U4 pair)
    }

    @Test
    fun `latest picks the greatest observed_at of that date and ignores other dates`() {
        repository.insert(testUser(), snapshot(day, "2026-11-18T10:00:00Z", steps = 2))
        repository.insert(testUser(), snapshot(day, "2026-11-18T12:00:00Z", steps = 3))
        repository.insert(testUser(), snapshot(day, "2026-11-18T08:00:00Z", steps = 1))
        // Later in time but another date: must not be returned for `day`.
        repository.insert(testUser(), snapshot(day.plusDays(1), "2026-11-19T09:00:00Z", steps = 99))

        assertThat(repository.latest(testUser(), day)).isEqualTo(snapshot(day, "2026-11-18T12:00:00Z", steps = 3))
        assertThat(repository.latest(testUser(), day.plusDays(1))?.steps).isEqualTo(99)
        assertThat(repository.latest(testUser(), day.minusDays(1))).isNull()
    }

    @Test
    fun `null metrics round-trip as null, not zero`() {
        val empty = ProgressSnapshot(day, Instant.parse("2026-11-18T10:00:00Z"), null, null, null, null, null, null)

        repository.insert(testUser(), empty)

        assertThat(repository.latest(testUser(), day)).isEqualTo(empty)
    }

    @Test
    fun `inserting the same date and observed_at twice keeps the first row`() {
        assertThat(repository.insert(testUser(), snapshot(day, "2026-11-18T10:00:00Z", steps = 1))).isTrue()
        assertThat(repository.insert(testUser(), snapshot(day, "2026-11-18T10:00:00Z", steps = 2))).isFalse()

        assertThat(jdbc.queryForObject("SELECT count(*) FROM daily_progress", Int::class.java)).isEqualTo(1)
        assertThat(repository.latest(testUser(), day)?.steps).isEqualTo(1)
    }
}
