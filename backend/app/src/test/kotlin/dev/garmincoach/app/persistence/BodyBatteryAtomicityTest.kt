package dev.garmincoach.app.persistence

import dev.garmincoach.app.support.testUser
import dev.garmincoach.app.support.PersistenceTest
import dev.garmincoach.app.support.bodyBattery
import dev.garmincoach.core.model.BodyBatterySample
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.dao.DataAccessException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.time.LocalDate
import javax.sql.DataSource

/**
 * Not transactional (the test must not supply the transaction the repository is supposed to provide), so it cleans up
 * its own rows. Also the home of the "no bound Garmin value in a JDBC failure message" check, which needs real commits.
 */
@PersistenceTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class BodyBatteryAtomicityTest @Autowired constructor(
    private val repository: JdbcWellnessRepository,
    private val jdbc: JdbcTemplate,
    private val dataSource: DataSource,
) {
    private val day = LocalDate.of(2026, 3, 10)
    private val t0 = Instant.parse("2026-03-10T06:00:00Z")

    @AfterEach
    fun cleanUp() {
        jdbc.update("DELETE FROM body_battery WHERE calendar_date = ?", day) // samples cascade
    }

    private fun storedSamples() = jdbc.query(
        "SELECT ts, level FROM body_battery_sample WHERE calendar_date = ? ORDER BY ts",
        { rs, _ -> BodyBatterySample(rs.getTimestamp("ts").toInstant(), rs.getInt("level")) },
        day,
    )

    private fun highest() = jdbc.queryForObject("SELECT highest FROM body_battery WHERE calendar_date = ?", Int::class.java, day)

    @Test
    fun `a failing sample batch rolls back the report upsert and the sample delete`() {
        val old = listOf(BodyBatterySample(t0, 30), BodyBatterySample(t0.plusSeconds(600), 40))
        repository.upsertBodyBattery(testUser(), listOf(bodyBattery(day, highest = 90, samples = old)))

        // 40000 does not fit the smallint column: the report upsert and the delete have already run when this batch fails.
        val bad = bodyBattery(day, highest = 99, samples = listOf(BodyBatterySample(t0.plusSeconds(1200), 40_000)))
        assertThatThrownBy { repository.upsertBodyBattery(testUser(), listOf(bad)) }.isInstanceOf(DataAccessException::class.java)

        assertThat(highest()).isEqualTo(90)
        assertThat(storedSamples()).containsExactlyElementsOf(old)
    }

    @Test
    fun `the application datasource config keeps bound values out of a real JDBC batch failure message`() {
        val marker = 40_123 // bound as the sample level; out of smallint range, so the batch fails on the server
        val bad = bodyBattery(day, samples = listOf(BodyBatterySample(t0, marker)))

        val failure = runCatching { repository.upsertBodyBattery(testUser(), listOf(bad)) }.exceptionOrNull()

        assertThat(failure).isNotNull()
        val chain = generateSequence(failure) { it.cause }.toList()
        assertThat(chain.any { it is java.sql.BatchUpdateException }).isTrue()
        assertThat(chain.mapNotNull { it.message }).isNotEmpty().noneMatch { it.contains(marker.toString()) }
        assertThat(dataSource.unwrap(com.zaxxer.hikari.HikariDataSource::class.java).dataSourceProperties["logServerErrorDetail"])
            .describedAs("the property comes from application.yml, not from the test").isEqualTo("false")
    }
}
