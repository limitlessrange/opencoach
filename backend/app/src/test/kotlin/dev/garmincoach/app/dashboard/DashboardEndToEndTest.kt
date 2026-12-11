package dev.garmincoach.app.dashboard

import dev.garmincoach.app.support.testUser
import dev.garmincoach.app.support.loopbackUrl
import dev.garmincoach.app.support.loopbackWireMock
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.OwnerScopeExtension
import dev.garmincoach.app.support.TestDatabase
import org.junit.jupiter.api.extension.ExtendWith
import dev.garmincoach.app.support.stubActivityFile
import dev.garmincoach.app.support.stubFixtures
import dev.garmincoach.app.support.stubToken
import dev.garmincoach.core.sync.SyncOutcome
import dev.garmincoach.core.sync.SyncRunStatus
import dev.garmincoach.core.sync.SyncService
import dev.garmincoach.core.sync.SyncTrigger
import dev.garmincoach.garmin.ApiKeySupplier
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
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.put
import org.springframework.http.MediaType
import dev.garmincoach.app.support.ALLOWED_ORIGIN
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

private val TABLES = listOf(
    "daily_summary", "sleep", "hrv", "body_battery", "body_battery_sample", "stress", "vo2_max", "daily_heart_rate",
    "fitness_age", "heart_rate_zones", "activity", "activity_file", "activity_heart_rate_sample", "sync_state", "sync_run", "morning_checkin", "body_log",
)

private val NOW: Instant = Instant.parse("2026-11-19T07:31:02Z")

/**
 * ADR 0004 end to end: a real sync (WireMock Garmin -> Postgres), then `GET /api/dashboard`. The fixtures are the app
 * copies in `src/test/resources/garmin/`; the day under test is 2026-11-16.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.backfill-days=10",
        "garmincoach.sync.per-day-backfill-days=2",
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.garmin.min-request-interval=0ms",
        "garmincoach.garmin.initial-backoff=1ms",
    ],
)
@AutoConfigureMockMvc
@ExtendWith(OwnerScopeExtension::class)
@Import(PostgresTestContainer::class, DashboardEndToEndTest.TestConfig::class)
class DashboardEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestConfig {
        @Bean
        @Primary
        fun testApiKeySupplier(): ApiKeySupplier = ApiKeySupplier { "test-api-key" }

        /** The sync and the controller both read this clock: lastSyncedAt and "today" are deterministic. */
        @Bean
        @Primary
        fun fixedClock(): Clock = Clock.fixed(NOW, ZoneOffset.UTC)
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
        wiremock.stubActivityFile()
        jdbc.execute("TRUNCATE ${TABLES.joinToString()} RESTART IDENTITY CASCADE")
    }

    @Test
    fun `dashboard for a synced day reflects the sleep, hrv, daily summary and body battery fixtures`() {
        val run = (syncService.run(testUser(), SyncTrigger.MANUAL) as SyncOutcome.Completed).run
        assertThat(run.status).describedAs("run error: ${run.error}").isEqualTo(SyncRunStatus.SUCCEEDED)
        assertThat(run.finishedAt).isEqualTo(NOW)

        /*
         * Expected readiness for 2026-11-16, by hand from ADR 0004 section 2 and the rulings:
         *  SLEEP        present, sub-score = sleep score 82
         *  HRV          present, 65 >= balancedLow 55 -> 100
         *  RESTING_HR   MISSING: window [11-09, 11-15] has 0 days (< 4) -> BASELINE_NOT_READY
         *  BODY_BATTERY present. Wake = 2026-11-16T06:05:00Z (sleepEndTimestampGMT 1794809100000). Samples inside
         *               [05:35, 07:05]: 05:45 (-20m, 36), 06:09 (+4m, 58), 06:55 (+50m, 70). Nearest = 06:09 -> 58.
         *               The 2026-11-15T22:10Z sample (32) is outside the window.
         *  LOAD         MISSING: first stored day = 11-16, D - first = 0 < 27 -> NOT_ENOUGH_HISTORY
         *  coverage = 0.30 + 0.25 + 0.15 = 0.70 (>= 0.60, SLEEP and HRV present) -> status OK
         *  effectiveWeight = 0.30/0.70 = 0.4286 (0.43), 0.25/0.70 = 0.3571 (0.36), 0.15/0.70 = 0.2143 (0.21)
         *  contribution (unrounded weight, R2): 0.428571*82 = 35.14 -> 35.1; 0.357143*100 = 35.71 -> 35.7;
         *                                      0.214286*58 = 12.43 -> 12.4
         *  score = round(35.1 + 35.7 + 12.4 = 83.2) = 83 -> READY (>= 75)
         */
        mvc.get("/api/dashboard?date=2026-11-16").andExpect {
            status { isOk() }
            jsonPath("$.date") { value("2026-11-16") }
            jsonPath("$.lastSyncedAt") { value("2026-11-19T07:31:02Z") }

            jsonPath("$.readiness.status") { value("OK") }
            jsonPath("$.readiness.score") { value(83) }
            jsonPath("$.readiness.band") { value("READY") }
            jsonPath("$.readiness.coverage") { value(0.70) }
            jsonPath("$.readiness.factors.length()") { value(5) }
            jsonPath("$.readiness.factors[0].key") { value("SLEEP") }
            jsonPath("$.readiness.factors[0].status") { value("OK") }
            jsonPath("$.readiness.factors[0].value") { value(82) }
            jsonPath("$.readiness.factors[0].effectiveWeight") { value(0.43) }
            jsonPath("$.readiness.factors[0].subScore") { value(82.0) }
            jsonPath("$.readiness.factors[0].contribution") { value(35.1) }
            jsonPath("$.readiness.factors[1].key") { value("HRV") }
            jsonPath("$.readiness.factors[1].value") { value(65) }
            jsonPath("$.readiness.factors[1].effectiveWeight") { value(0.36) }
            jsonPath("$.readiness.factors[1].subScore") { value(100.0) }
            jsonPath("$.readiness.factors[1].contribution") { value(35.7) }
            jsonPath("$.readiness.factors[1].reference.lowUpper") { value(50) }
            jsonPath("$.readiness.factors[1].reference.balancedLow") { value(55) }
            jsonPath("$.readiness.factors[1].reference.balancedUpper") { value(72) }
            jsonPath("$.readiness.factors[2].key") { value("RESTING_HR") }
            jsonPath("$.readiness.factors[2].status") { value("MISSING") }
            jsonPath("$.readiness.factors[2].missingReason") { value("BASELINE_NOT_READY") }
            jsonPath("$.readiness.factors[3].key") { value("BODY_BATTERY") }
            jsonPath("$.readiness.factors[3].value") { value(58) }
            jsonPath("$.readiness.factors[3].effectiveWeight") { value(0.21) }
            jsonPath("$.readiness.factors[3].contribution") { value(12.4) }
            jsonPath("$.readiness.factors[4].key") { value("LOAD") }
            jsonPath("$.readiness.factors[4].status") { value("MISSING") }
            jsonPath("$.readiness.factors[4].missingReason") { value("NOT_ENOUGH_HISTORY") }

            // sleep fixture
            jsonPath("$.sleep.score.value") { value(82) }
            jsonPath("$.sleep.duration.value") { value(27300) }
            jsonPath("$.sleep.qualifier") { value("GOOD") }
            jsonPath("$.sleep.stages.deepSeconds") { value(5400) }
            jsonPath("$.sleep.stages.lightSeconds") { value(15600) }
            jsonPath("$.sleep.stages.remSeconds") { value(6300) }
            jsonPath("$.sleep.stages.awakeSeconds") { value(1200) }
            jsonPath("$.sleep.needMinutes.actual") { value(495) }
            jsonPath("$.sleep.needMinutes.baseline") { value(510) }

            // hrv fixture
            jsonPath("$.hrv.lastNight.value") { value(65) }
            jsonPath("$.hrv.weeklyAvg") { value(62) }
            jsonPath("$.hrv.status") { value("BALANCED") }
            jsonPath("$.hrv.band.lowUpper") { value(50) }
            jsonPath("$.hrv.band.balancedLow") { value(55) }
            jsonPath("$.hrv.band.balancedUpper") { value(72) }

            // body battery report and the sample nearest the wake time
            jsonPath("$.bodyBattery.charged") { value(64) }
            jsonPath("$.bodyBattery.drained") { value(71) }
            jsonPath("$.bodyBattery.highest") { value(96) }
            jsonPath("$.bodyBattery.lowest") { value(32) }
            jsonPath("$.bodyBattery.atWake.value") { value(58) }

            // daily summary fixture
            jsonPath("$.restingHeartRate.value") { value(50) }
            jsonPath("$.stress.average.value") { value(28) }
            jsonPath("$.stress.max") { value(87) }
            jsonPath("$.stress.durations.restSeconds") { value(30000) }
            jsonPath("$.stress.durations.lowSeconds") { value(12000) }
            jsonPath("$.stress.durations.mediumSeconds") { value(4000) }
            jsonPath("$.stress.durations.highSeconds") { value(900) }
            jsonPath("$.activity.steps.value") { value(11234) }
            jsonPath("$.activity.stepGoal") { value(10000) }
            jsonPath("$.activity.intensityMinutes.value") { value(68) } // 32 + 2 * 18
            jsonPath("$.activity.intensityMinutesBreakdown.moderate") { value(32) }
            jsonPath("$.activity.intensityMinutesBreakdown.vigorous") { value(18) }
            jsonPath("$.activity.intensityMinutesBreakdown.goal") { value(150) }

            jsonPath("$.restingHeartRate.last7Days.length()") { value(7) }
            jsonPath("$.restingHeartRate.last7Days[6].date") { value("2026-11-16") }
            jsonPath("$.restingHeartRate.last7Days[6].value") { value(50) }
            jsonPath("$.restingHeartRate.baseline7d.valid") { value(false) }
        }
    }

    @Test
    fun `a date with no synced data is 200 with insufficient data`() {
        val run = (syncService.run(testUser(), SyncTrigger.MANUAL) as SyncOutcome.Completed).run
        assertThat(run.status).describedAs("run error: ${run.error}").isEqualTo(SyncRunStatus.SUCCEEDED)

        mvc.get("/api/dashboard?date=2026-11-10").andExpect {
            status { isOk() }
            jsonPath("$.date") { value("2026-11-10") }
            jsonPath("$.lastSyncedAt") { value("2026-11-19T07:31:02Z") }
            jsonPath("$.readiness.status") { value("INSUFFICIENT_DATA") }
            jsonPath("$.readiness.score") { value(null) }
            jsonPath("$.readiness.band") { value(null) }
            jsonPath("$.readiness.factors.length()") { value(5) }
            jsonPath("$.sleep.score.value") { value(null) }
            jsonPath("$.hrv.lastNight.value") { value(null) }
            jsonPath("$.bodyBattery.atWake.value") { value(null) }
        }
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

    @Test
    fun `ADR 0008 a check-in PUT for today shows up as checkin and as the last youVsGarmin entry of today's dashboard`() {
        mvc.put("/api/checkin/today") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"energy": 4, "soreness": 2, "areas": ["KNEES", "NECK"]}"""
            header("Origin", ALLOWED_ORIGIN)
        }.andExpect { status { isOk() } }

        mvc.get("/api/dashboard").andExpect {
            status { isOk() }
            jsonPath("$.date") { value("2026-11-19") }
            jsonPath("$.checkin.date") { value("2026-11-19") }
            jsonPath("$.checkin.energy") { value(4) }
            jsonPath("$.checkin.soreness") { doesNotExist() }
            jsonPath("$.checkin.areas") { doesNotExist() }
            jsonPath("$.body.length()") { value(0) }
            jsonPath("$.checkin.updatedAt") { value("2026-11-19T07:31:02Z") }
            jsonPath("$.youVsGarmin.length()") { value(14) }
            jsonPath("$.youVsGarmin[13].date") { value("2026-11-19") }
            jsonPath("$.youVsGarmin[13].energy") { value(4) }
            jsonPath("$.youVsGarmin[12].energy") { value(null) }
        }
        mvc.get("/api/dashboard?date=2026-11-18").andExpect { jsonPath("$.checkin") { value(null) } }
        mvc.get("/api/checkin/today").andExpect { jsonPath("$.checkin.energy") { value(4) } }

        // A second PUT the same day replaces the first (upsert on the date).
        mvc.put("/api/checkin/today") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"energy": 1}"""
            header("Origin", ALLOWED_ORIGIN)
        }.andExpect { status { isOk() } }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM morning_checkin", Int::class.java)).isEqualTo(1)
        assertThat(jdbc.queryForObject("SELECT soreness FROM morning_checkin", Int::class.javaObjectType)).isNull()
        assertThat(jdbc.queryForObject("SELECT areas::text FROM morning_checkin", String::class.java)).isEqualTo("{}")
        mvc.get("/api/dashboard").andExpect {
            jsonPath("$.checkin.energy") { value(1) }
            jsonPath("$.youVsGarmin[13].energy") { value(1) }
        }
    }
}
