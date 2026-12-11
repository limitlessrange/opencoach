package dev.garmincoach.app.support

import dev.garmincoach.app.config.UserScopeConfiguration
import org.junit.jupiter.api.extension.ExtendWith
import dev.garmincoach.app.persistence.JdbcActivityRepository
import dev.garmincoach.app.persistence.JdbcBodyLogRepository
import dev.garmincoach.app.persistence.JdbcCheckinRepository
import dev.garmincoach.app.persistence.JdbcCoachProfileRepository
import dev.garmincoach.app.persistence.JdbcDashboardInputs
import dev.garmincoach.app.persistence.JdbcExerciseDoneRepository
import dev.garmincoach.app.persistence.JdbcInsightsQueries
import dev.garmincoach.app.persistence.JdbcJournalQueries
import dev.garmincoach.app.persistence.JdbcJournalRepository
import dev.garmincoach.app.persistence.JdbcOverviewQueries
import dev.garmincoach.app.persistence.JdbcProgressSnapshotRepository
import dev.garmincoach.app.persistence.JdbcStatusQueries
import dev.garmincoach.app.persistence.JdbcStrengthAdviceStateRepository
import dev.garmincoach.app.persistence.JdbcStrengthRepository
import dev.garmincoach.app.persistence.JdbcStrengthSettingsRepository
import dev.garmincoach.app.persistence.JdbcSyncRunRepository
import dev.garmincoach.app.persistence.JdbcSyncStateRepository
import dev.garmincoach.app.persistence.JdbcWeekPlanRepository
import dev.garmincoach.app.persistence.JdbcWeightQueries
import dev.garmincoach.app.persistence.JdbcWellnessRepository
import dev.garmincoach.app.persistence.JdbcWorkoutQueries
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/** The instant every persistence test sees as "now". */
val TEST_NOW: Instant = Instant.parse("2026-03-15T10:00:00Z")

@TestConfiguration(proxyBeanMethods = false)
class FixedClockConfig {
    @Bean
    fun clock(): Clock = Clock.fixed(TEST_NOW, ZoneOffset.UTC)
}

/**
 * Slice test for the persistence adapter: JDBC infrastructure + Flyway migrations on a real Postgres
 * (Testcontainers), the JDBC repositories and a fixed [Clock]. No web, scheduler or Garmin beans.
 * Each test runs in a transaction that is rolled back.
 *
 * As in the app (ADR 0019): the DataSource runs as `garmincoach_app` under row-level security, Flyway as the owner,
 * and every test runs as the owner ([OwnerScopeExtension]), so the repositories see exactly the owner's rows.
 * Inspection SQL on the injected JdbcTemplate runs in the test's transaction and scope; the owner connection
 * ([TestDatabase.owner]) cannot see the uncommitted rows of that transaction.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ExtendWith(OwnerScopeExtension::class)
@Import(
    PostgresTestContainer::class,
    UserScopeConfiguration::class,
    FixedClockConfig::class,
    JdbcWellnessRepository::class,
    JdbcWeightQueries::class,
    JdbcCoachProfileRepository::class,
    JdbcWeekPlanRepository::class,
    JdbcActivityRepository::class,
    JdbcSyncStateRepository::class,
    JdbcSyncRunRepository::class,
    JdbcOverviewQueries::class,
    JdbcProgressSnapshotRepository::class,
    JdbcDashboardInputs::class,
    JdbcWorkoutQueries::class,
    JdbcInsightsQueries::class,
    JdbcCheckinRepository::class,
    JdbcBodyLogRepository::class,
    JdbcJournalRepository::class,
    JdbcExerciseDoneRepository::class,
    JdbcJournalQueries::class,
    JdbcStatusQueries::class,
    JdbcStrengthRepository::class,
    JdbcStrengthSettingsRepository::class,
    JdbcStrengthAdviceStateRepository::class,
)
annotation class PersistenceTest
