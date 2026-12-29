package dev.opencoach.app.sync

import dev.opencoach.app.support.testUser
import com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching
import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.FILE_PATH_PATTERN
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.OwnerScopeExtension
import dev.opencoach.app.support.TestDatabase
import org.junit.jupiter.api.extension.ExtendWith
import dev.opencoach.app.support.activityZip
import dev.opencoach.app.support.fitFile
import dev.opencoach.app.support.loopbackUrl
import dev.opencoach.app.support.loopbackWireMock
import dev.opencoach.app.support.stubActivityFile
import dev.opencoach.app.support.stubFixtures
import dev.opencoach.app.support.stubToken
import dev.opencoach.app.support.strengthFitFile
import dev.opencoach.core.sync.SyncOutcome
import dev.opencoach.core.sync.SyncService
import dev.opencoach.core.sync.SyncTrigger
import dev.opencoach.garmin.ApiKeySupplier
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.put
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

private val TABLES = listOf(
    "daily_summary", "sleep", "hrv", "body_battery", "stress", "vo2_max", "daily_heart_rate", "fitness_age",
    "heart_rate_zones", "activity", "activity_file", "activity_heart_rate_sample", "activity_route_point", "sync_state",
    "sync_run", "daily_progress", "strength_advice_state", "strength_exercise_setting",
)

private const val BENCH = "BENCH_PRESS.DUMBBELL_BENCH_PRESS"

/**
 * ADR 0015 end to end on Postgres + WireMock: a FIT with sets and a Garmin workout is decoded with the new file, the
 * API serves the advice, the backfill decodes stored files without a Garmin call, and a corrupt file is FAILED for good.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.backfill-days=10",
        "garmincoach.sync.per-day-backfill-days=2",
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.sync.max-strength-decodes-per-run=1",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.garmin.min-request-interval=0ms",
        "garmincoach.garmin.initial-backoff=1ms",
    ],
)
@AutoConfigureMockMvc
@ExtendWith(OwnerScopeExtension::class)
@Import(PostgresTestContainer::class, StrengthEndToEndTest.TestConfig::class)
class StrengthEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestConfig {
        @Bean
        @Primary
        fun testApiKeySupplier(): ApiKeySupplier = ApiKeySupplier { "test-api-key" }

        @Bean
        @Primary
        fun fixedClock(): Clock = Clock.fixed(Instant.parse("2026-11-17T12:00:30Z"), ZoneOffset.UTC)
    }

    @Autowired lateinit var syncService: SyncService
    @Autowired lateinit var postgres: TestDatabase

    /** Setup and inspection as the database owner: sees every row, whatever the scope (ADR 0019 U4). */
    private val jdbc: JdbcTemplate get() = postgres.owner

    @Autowired lateinit var mvc: MockMvc

    @BeforeEach
    fun resetWorld() {
        wiremock.resetAll()
        wiremock.stubToken()
        wiremock.stubFixtures()
        jdbc.execute("TRUNCATE ${TABLES.joinToString()} RESTART IDENTITY CASCADE")
    }

    private fun runSync() = (syncService.run(testUser(), SyncTrigger.MANUAL) as SyncOutcome.Completed).run
    private fun ids() = jdbc.queryForList("SELECT activity_id FROM activity ORDER BY activity_id", Long::class.javaObjectType).map { checkNotNull(it) }
    private fun status(id: Long): String = checkNotNull(jdbc.queryForObject("SELECT strength_status FROM activity WHERE activity_id = ?", String::class.java, id))
    private fun fileDownloads() = wiremock.findAll(getRequestedFor(urlPathMatching(FILE_PATH_PATTERN))).size

    @Test
    fun `a sync with a FIT with sets and a workout stores them and the API advises to update the Garmin workout`() {
        wiremock.stubActivityFile(activityZip(strengthFitFile()))

        runSync()
        runSync() // the cap is 1 per run: the second activity is decoded by the next run

        ids().forEach { assertThat(status(it)).isEqualTo("DONE") }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM strength_set", Int::class.java)).isEqualTo(6)
        assertThat(jdbc.queryForObject("SELECT count(*) FROM strength_workout_step", Int::class.java)).isEqualTo(4)
        val newest = ids().last()
        mvc.get("/api/strength").andExpect {
            status { isOk() }
            jsonPath("$.advice.length()") { value(1) }
            jsonPath("$.advice[0].id") { value("UPDATE_WORKOUT:$BENCH:$newest") }
            jsonPath("$.advice[0].kind") { value("UPDATE_WORKOUT") }
            jsonPath("$.advice[0].reason") { value("TARGET_REACHED") }
            jsonPath("$.advice[0].workoutName") { value("Kracht Blok 1 - Dag B") }
            jsonPath("$.advice[0].fromKg") { value(18.0) }
            jsonPath("$.advice[0].toKg") { value(20.0) }
            jsonPath("$.advice[0].evidence.repsPerSet[0]") { value(12) }
            jsonPath("$.exercises[0].sessions") { value(2) }
        }
        mvc.get("/api/strength/exercises/$BENCH").andExpect {
            jsonPath("$.settings.source") { value("WORKOUT") }
            jsonPath("$.sessions[0].plannedKg") { value(18.0) }
            jsonPath("$.sessions[0].targetReached") { value(true) }
        }

        mvc.put("/api/strength/advice/UPDATE_WORKOUT:$BENCH:$newest/done") {
            contentType = MediaType.APPLICATION_JSON
            header("Origin", ALLOWED_ORIGIN)
        }.andExpect {
            status { isOk() }
            jsonPath("$.advice.length()") { value(0) }
            jsonPath("$.decided.length()") { value(1) }
            jsonPath("$.decided[0].decision") { value("DONE") }
            jsonPath("$.decided[0].advice.id") { value("UPDATE_WORKOUT:$BENCH:$newest") }
        }
        mvc.get("/api/strength").andExpect { jsonPath("$.advice.length()") { value(0) } }

        mvc.put("/api/strength/advice/UPDATE_WORKOUT:$BENCH:$newest/dismiss") {
            contentType = MediaType.APPLICATION_JSON
            header("Origin", ALLOWED_ORIGIN)
        }.andExpect {
            status { isOk() }
            jsonPath("$.decided[0].decision") { value("DISMISSED") }
        }
        mvc.delete("/api/strength/advice/UPDATE_WORKOUT:$BENCH:$newest") { header("Origin", ALLOWED_ORIGIN) }.andExpect {
            status { isOk() }
            jsonPath("$.decided.length()") { value(0) }
            jsonPath("$.advice[0].id") { value("UPDATE_WORKOUT:$BENCH:$newest") }
        }
    }

    @Test
    fun `a FIT without sets is NONE and the API is empty`() {
        wiremock.stubActivityFile(activityZip(fitFile()))

        runSync()
        runSync()

        assertThat(ids().map(::status)).containsOnly("NONE")
        mvc.get("/api/strength").andExpect {
            status { isOk() }
            jsonPath("$.advice.length()") { value(0) }
            jsonPath("$.exercises.length()") { value(0) }
        }
    }

    @Test
    fun `the backfill decodes stored files at the per-run cap without a Garmin call, FAILED is final`() {
        wiremock.stubActivityFile(activityZip(fitFile())) // both files stored, no sets: NONE
        runSync()
        runSync()
        val (first, second) = ids()
        assertThat(ids().map(::status)).containsOnly("NONE")
        // History after the migration: both PENDING again, the newer file now has sets, the older one is corrupt.
        jdbc.update("UPDATE activity SET strength_status = 'PENDING'")
        jdbc.update("UPDATE activity_file SET fit = ? WHERE activity_id = ?", strengthFitFile(), second)
        jdbc.update("UPDATE activity_file SET fit = ? WHERE activity_id = ?", "not a fit file".toByteArray(), first)
        wiremock.resetRequests()

        runSync() // cap is 1: the newest (second) is decoded first
        assertThat(listOf(status(first), status(second))).containsExactly("PENDING", "DONE")
        runSync()

        assertThat(listOf(status(first), status(second))).containsExactly("FAILED", "DONE")
        assertThat(fileDownloads()).describedAs("backfill must not download files").isZero()
        mvc.get("/api/strength").andExpect { jsonPath("$.advice.length()") { value(1) } }

        runSync() // idempotent: nothing pending, nothing changes
        assertThat(listOf(status(first), status(second))).containsExactly("FAILED", "DONE")
        assertThat(jdbc.queryForObject("SELECT count(*) FROM strength_set", Int::class.java)).isEqualTo(3)
    }

    companion object {
        private val wiremock = loopbackWireMock()

        @JvmStatic
        @DynamicPropertySource
        fun garminBaseUrl(registry: DynamicPropertyRegistry) {
            registry.add("garmincoach.garmin.base-url") { wiremock.loopbackUrl }
        }

        @JvmStatic
        @AfterAll
        fun stopWireMock() = wiremock.stop()
    }
}
