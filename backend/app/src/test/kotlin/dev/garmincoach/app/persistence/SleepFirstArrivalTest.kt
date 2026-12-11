package dev.garmincoach.app.persistence

import dev.garmincoach.app.support.testUser
import dev.garmincoach.app.support.PersistenceTest
import dev.garmincoach.core.owner.*
import dev.garmincoach.app.support.TEST_NOW
import dev.garmincoach.app.support.activitySummary
import dev.garmincoach.app.support.sleepRecord
import dev.garmincoach.core.model.DateRange
import dev.garmincoach.core.model.FitnessAgeRecord
import dev.garmincoach.core.model.ProgressSnapshot
import dev.garmincoach.core.model.Vo2MaxRecord
import dev.garmincoach.core.model.Vo2MaxSport
import dev.garmincoach.app.support.rawJson
import org.assertj.core.api.Assertions.assertThat
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import dev.garmincoach.app.support.TestPostgres
import java.sql.Timestamp
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

/** ADR 0014 section 5 (S20): `sleep.first_synced_at` is set once, when a night first arrives, and never invented. */
@PersistenceTest
class SleepFirstArrivalTest @Autowired constructor(
    private val repository: JdbcWellnessRepository,
    private val activities: JdbcActivityRepository,
    private val progress: JdbcProgressSnapshotRepository,
    private val queries: JdbcStatusQueries,
    private val jdbc: JdbcTemplate,
) {
    private val day = LocalDate.of(2026, 3, 10)
    private val earlier: Instant = Instant.parse("2026-03-10T07:30:00Z")

    private fun firstSyncedAt(): Instant? =
        jdbc.queryForObject("SELECT first_synced_at FROM sleep WHERE calendar_date = ?", Timestamp::class.java, day)?.toInstant()

    @Test
    fun `a new row with a night gets the sync time as its first arrival`() {
        repository.upsertSleep(testUser(), listOf(sleepRecord(day)))
        assertThat(firstSyncedAt()).isEqualTo(TEST_NOW)
        assertThat(queries.sleepArrivals(DateRange(day, day))).isEqualTo(mapOf(day to TEST_NOW))
    }

    @Test
    fun `a row without sleep seconds has no arrival until the night appears`() {
        repository.upsertSleep(testUser(), listOf(sleepRecord(day, seconds = null)))
        assertThat(firstSyncedAt()).isNull()
        assertThat(queries.sleepArrivals(DateRange(day, day))).isEmpty()

        repository.upsertSleep(testUser(), listOf(sleepRecord(day)))
        assertThat(firstSyncedAt()).isEqualTo(TEST_NOW)
    }

    @Test
    fun `a re-sync keeps the first arrival`() {
        repository.upsertSleep(testUser(), listOf(sleepRecord(day)))
        jdbc.update("UPDATE sleep SET first_synced_at = ? WHERE calendar_date = ?", Timestamp.from(earlier), day)
        repository.upsertSleep(testUser(), listOf(sleepRecord(day, score = 60)))
        assertThat(firstSyncedAt()).isEqualTo(earlier)
    }

    @Test
    fun `an existing row with a night but no arrival (before V9) never gets one invented`() {
        repository.upsertSleep(testUser(), listOf(sleepRecord(day)))
        jdbc.update("UPDATE sleep SET first_synced_at = NULL WHERE calendar_date = ?", day)
        repository.upsertSleep(testUser(), listOf(sleepRecord(day, score = 60)))
        assertThat(firstSyncedAt()).isNull()
        // U4 pair: the same row was read and updated.
        assertThat(jdbc.queryForObject("SELECT score_overall FROM sleep WHERE calendar_date = ?", Int::class.java, day)).isEqualTo(60)
    }

    @Test
    fun `status queries read sessions by local date, VO2 max, fitness age and stress snapshots`() {
        activities.upsertSummaries(testUser(), listOf(activitySummary(1, Instant.parse("2026-03-10T08:00:00Z")), activitySummary(2, Instant.parse("2026-03-12T23:30:00Z"))))
        val sessions = queries.sessions(DateRange(day, day))
        assertThat(sessions.map { it.id }).containsExactly(1L)
        assertThat(sessions.single().startTimeLocal).isEqualTo(LocalDateTime.of(2026, 3, 10, 9, 0))
        assertThat(sessions.single().trainingLoad).isEqualTo(90.0)
        assertThat(sessions.single().trainingEffectLabel).isNull()
        assertThat(queries.sessions(DateRange(day.plusDays(3), day.plusDays(3))).map { it.id }).containsExactly(2L) // 00:30 local on 03-13

        repository.upsertVo2Max(testUser(), listOf(Vo2MaxRecord(day, Vo2MaxSport.GENERIC, 47.0, 47.2, rawJson("x" to 1))))
        assertThat(queries.vo2Max(DateRange(day, day)).single().preciseValue).isEqualTo(47.2)
        repository.upsertFitnessAge(testUser(), listOf(FitnessAgeRecord(day, 38.5, 44, 36.0, rawJson("x" to 1))))
        assertThat(queries.fitnessAge(DateRange(day, day)).single().chronologicalAge).isEqualTo(44)

        progress.insert(testUser(), ProgressSnapshot(day, Instant.parse("2026-03-10T17:00:00Z"), 100, 1, 0, 24, 5, 5))
        progress.insert(testUser(), ProgressSnapshot(day, Instant.parse("2026-03-10T18:00:00Z"), 100, 1, 0, null, 5, 5))
        assertThat(queries.progressSnapshots(DateRange(day, day)).map { it.stressAvg }).containsExactly(24)
    }
}

/** V9 on top of V8: the column exists and existing rows keep a null first arrival (no backfill). */
class SleepFirstSyncedAtMigrationTest {

    @Test
    fun `V9 adds a nullable first_synced_at without backfilling existing nights`() {
        TestPostgres.newDatabase().let { postgres ->
            val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
            Flyway.configure().dataSource(dataSource).target("8").load().migrate()
            val jdbc = JdbcTemplate(dataSource)
            jdbc.update("INSERT INTO sleep (calendar_date, sleep_seconds, raw, synced_at) VALUES ('2026-03-10', 28800, '{}', now())")

            Flyway.configure().dataSource(dataSource).target("9").load().migrate()

            val column = jdbc.queryForMap(
                "SELECT data_type, is_nullable FROM information_schema.columns WHERE table_name = 'sleep' AND column_name = 'first_synced_at'",
            )
            assertThat(column["data_type"]).isEqualTo("timestamp with time zone")
            assertThat(column["is_nullable"]).isEqualTo("YES")
            assertThat(jdbc.queryForObject("SELECT first_synced_at FROM sleep", Timestamp::class.java)).isNull()
        }
    }
}
