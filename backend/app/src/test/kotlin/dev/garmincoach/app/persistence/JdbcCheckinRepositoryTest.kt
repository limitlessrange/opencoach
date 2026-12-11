package dev.garmincoach.app.persistence

import dev.garmincoach.app.support.testUser
import dev.garmincoach.app.support.PersistenceTest
import dev.garmincoach.core.checkin.CheckIn
import dev.garmincoach.core.model.DateRange
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import java.time.Instant
import java.time.LocalDate

/** ADR 0008 section 3 / ADR 0009 section 3: upsert keeps `created_at`; V6 columns are written NULL/'{}' and never read. */
@PersistenceTest
class JdbcCheckinRepositoryTest @Autowired constructor(
    private val repository: JdbcCheckinRepository,
    private val jdbc: JdbcTemplate,
) {
    private val day = LocalDate.of(2026, 11, 20)
    private val first = Instant.parse("2026-11-20T06:41:00Z")
    private val second = Instant.parse("2026-11-20T09:00:00Z")

    private fun checkIn(date: LocalDate, energy: Int = 4, at: Instant = first) = CheckIn(date, energy, at)

    private fun createdAt(date: LocalDate) =
        jdbc.queryForObject("SELECT created_at FROM morning_checkin WHERE calendar_date = ?", java.time.OffsetDateTime::class.java, date)?.toInstant()

    @Test
    fun `find is null without a check-in`() {
        repository.upsert(testUser(), checkIn(day.minusDays(1)))
        assertThat(repository.find(testUser(), day)).isNull()
        assertThat(repository.find(testUser(), day.minusDays(1))).isNotNull() // the day that has one (U4 pair)
    }

    @Test
    fun `a saved check-in reads back and the V6 columns are written soreness NULL and areas empty`() {
        repository.upsert(testUser(), checkIn(day))

        assertThat(repository.find(testUser(), day)).isEqualTo(checkIn(day))
        assertThat(jdbc.queryForObject("SELECT soreness FROM morning_checkin", Int::class.javaObjectType)).isNull()
        assertThat(jdbc.queryForObject("SELECT areas::text FROM morning_checkin", String::class.java)).isEqualTo("{}")
    }

    @Test
    fun `an old V6 row with soreness and areas still reads as energy only`() {
        jdbc.update(
            "INSERT INTO morning_checkin (user_id, calendar_date, energy, soreness, areas, created_at, updated_at) " +
                "VALUES (?, ?, 3, 4, '{KNEES,NECK}', ?::timestamptz, ?::timestamptz)",
            testUser().value, day, first.toString(), first.toString(),
        )

        assertThat(repository.find(testUser(), day)).isEqualTo(checkIn(day, energy = 3))
    }

    @Test
    fun `upserting the same date twice keeps created_at, updates energy and updated_at, and clears nothing else`() {
        repository.upsert(testUser(), checkIn(day, energy = 2, at = first))
        repository.upsert(testUser(), checkIn(day, energy = 5, at = second))

        assertThat(jdbc.queryForObject("SELECT count(*) FROM morning_checkin", Int::class.java)).isEqualTo(1)
        assertThat(createdAt(day)).isEqualTo(first)
        assertThat(repository.find(testUser(), day)).isEqualTo(checkIn(day, energy = 5, at = second))
    }

    @Test
    fun `range returns the inclusive window oldest first`() {
        listOf(day.minusDays(3), day.minusDays(1), day, day.plusDays(1)).forEach { repository.upsert(testUser(), checkIn(it)) }

        val found = repository.range(testUser(), DateRange(day.minusDays(2), day))

        assertThat(found.map { it.date }).containsExactly(day.minusDays(1), day)
    }
}
