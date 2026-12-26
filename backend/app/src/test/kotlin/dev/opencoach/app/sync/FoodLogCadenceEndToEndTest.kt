package dev.opencoach.app.sync

import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching
import dev.opencoach.app.scheduling.SyncRequestResult
import dev.opencoach.app.scheduling.SyncScheduler
import dev.opencoach.app.support.MutableClock
import dev.opencoach.app.support.NoOwnerScope
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.support.garminFixture
import dev.opencoach.app.support.loopbackUrl
import dev.opencoach.app.support.loopbackWireMock
import dev.opencoach.app.support.stubActivityFile
import dev.opencoach.app.support.stubFixtures
import dev.opencoach.app.support.stubToken
import dev.opencoach.core.model.UserId
import dev.opencoach.core.sync.SyncTrigger
import dev.opencoach.garmin.ApiKeySupplier
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.time.Clock
import java.time.Instant
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.time.LocalDate

private const val FOOD_LOGS = "/nutrition-service/food/logs/.*"

/**
 * ADR 0001 A2 end to end on real Postgres, WireMock as Garmin (never the real one), the owner's shape: every backfill complete, no
 * Garmin food stored, the food log answering empty days. Counts requests to the food log endpoint and `sync_run` rows only.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.backfill-days=10",
        "garmincoach.sync.per-day-backfill-days=2",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.garmin.min-request-interval=0ms",
        "garmincoach.garmin.initial-backoff=1ms",
    ],
)
@NoOwnerScope
@Import(PostgresTestContainer::class, FoodLogCadenceEndToEndTest.TestConfig::class)
class FoodLogCadenceEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestConfig {
        @Bean
        @Primary
        fun testApiKeySupplier(): ApiKeySupplier = ApiKeySupplier { "test-api-key" }

        /** Only ever moves forward: the Garmin client's request pacer shares this clock. */
        @Bean
        @Primary
        fun movingClock(): Clock = clock
    }

    @Autowired lateinit var postgres: TestDatabase
    @Autowired lateinit var scheduler: SyncScheduler
    @Autowired @Qualifier("syncExecutor") lateinit var executor: ExecutorService

    private val db: JdbcTemplate get() = postgres.owner

    @BeforeEach
    fun reset() {
        db.execute(
            "TRUNCATE activity, activity_file, activity_heart_rate_sample, sync_run, sync_state, daily_summary, daily_progress, " +
                "weight_entry, weight_goal, food_entry, garmin_food_day, sleep, hrv, body_battery, stress, vo2_max, daily_heart_rate, " +
                "fitness_age, heart_rate_zones CASCADE",
        )
        garmin.resetAll()
        garmin.stubToken()
        garmin.stubFixtures()
        garmin.stubActivityFile()
        // The owner's shape: no Garmin food at all (the fixture's one logged day is emptied).
        garmin.stubFor(
            get(urlPathEqualTo("/nutrition-service/food/logs/2026-11-16"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(garminFixture("food-log-empty.json"))),
        )
        // The clock only ever moves forward (the client's request pacer shares it): every test lives on days of its own.
        testDay = LocalDate.parse("2026-12-02").plusDays(10L * nextTest.getAndIncrement())
        at(0, "10:00")
    }

    private var testDay: LocalDate = LocalDate.parse("2026-12-02")

    /** Moves the clock to [time] (UTC, also the sync zone) on the test's day plus [dayOffset]. */
    private fun at(dayOffset: Long, time: String) {
        clock.now = Instant.parse("${testDay.plusDays(dayOffset)}T$time:00Z")
    }

    private fun owner() = UserId(checkNotNull(db.queryForObject("SELECT min(id) FROM app_user", Long::class.java)))

    private fun awaitIdle() = executor.submit {}.get(120, TimeUnit.SECONDS)

    private fun manualRun() {
        assertThat(scheduler.requestRun(owner(), SyncTrigger.MANUAL)).isEqualTo(SyncRequestResult.Started)
        awaitIdle()
    }

    private fun round(trigger: SyncTrigger) {
        assertThat(scheduler.requestRound(trigger)).isEqualTo(SyncRequestResult.Started)
        awaitIdle()
    }

    private fun foodLogRequests() = garmin.findAll(getRequestedFor(urlPathMatching(FOOD_LOGS))).size
    private fun syncRuns() = checkNotNull(db.queryForObject("SELECT count(*) FROM sync_run", Long::class.java))

    /** The first sync of a user: every backfill complete, nothing in the food tables, 120 food log days asked once. */
    private fun firstSync() {
        manualRun()
        assertThat(foodLogRequests()).describedAs("the food log backfill (120 days)").isEqualTo(120)
        assertThat(db.queryForObject("SELECT count(*) FROM sync_state WHERE backfill_completed_at IS NULL", Long::class.java)).isZero()
        assertThat(db.queryForObject("SELECT count(*) FROM food_entry", Long::class.java)).isZero()
        assertThat(db.queryForObject("SELECT count(*) FROM garmin_food_day", Long::class.java)).isZero()
        garmin.resetRequests()
    }

    @Test
    fun `with no Garmin food for 30 days, a day of scheduled runs asks the food log for 4 days once`() {
        // Setup: the food log was last fetched on the day before with its newest date TODAY (a fetch near midnight in a zone ahead of
        // the sync zone, or the stored date written by a later run), so [newest - 3, today] is 4 days: the ADR's own count.
        firstSync()
        db.update("UPDATE sync_state SET newest_synced_date = ? WHERE stream = 'FOOD_LOG'", testDay.plusDays(1))

        at(1, "07:30") // the first run of a new local day
        round(SyncTrigger.SCHEDULED)
        at(1, "10:00")
        round(SyncTrigger.SCHEDULED)
        at(1, "12:00")
        round(SyncTrigger.SCHEDULED)

        assertThat(foodLogRequests()).describedAs("[newest - 3, today] once, not on every run").isEqualTo(4)
        assertThat(syncRuns()).describedAs("the first sync and three scheduled runs").isEqualTo(4)
    }

    @Test
    fun `the first scheduled run of a new local day asks the food log for 5 days`() {
        firstSync() // newest = the first day

        at(1, "07:30")
        round(SyncTrigger.SCHEDULED)
        at(1, "10:00")
        round(SyncTrigger.SCHEDULED)

        // [newest - 3, today] with newest = yesterday is 5 days: the daily fetch is 5 requests, then none until tomorrow.
        assertThat(foodLogRequests()).isEqualTo(5)
    }

    @Test
    fun `a manual run in between asks it again`() {
        firstSync()
        at(1, "07:30")
        round(SyncTrigger.SCHEDULED)
        at(1, "10:00")
        round(SyncTrigger.SCHEDULED)
        assertThat(foodLogRequests()).isEqualTo(5)

        at(1, "10:05")
        manualRun()

        assertThat(foodLogRequests()).isEqualTo(9) // newest is today now: 4 days
    }

    /** ADR 0048 R41, issue #307. */
    @Test
    fun `one food day that Garmin refuses with a 500 is stepped over, remembered, and fails three runs and not the fourth`() {
        val day = testDay.minusDays(40)
        garmin.stubFor(get(urlPathEqualTo("/nutrition-service/food/logs/$day")).willReturn(aResponse().withStatus(500)))
        fun lastStatus() = db.queryForObject("SELECT status FROM sync_run ORDER BY id DESC LIMIT 1", String::class.java)

        firstSync()
        assertThat(lastStatus()).isEqualTo("PARTIAL")
        assertThat(db.queryForObject("SELECT refused_days -> 0 ->> 'date' FROM sync_state WHERE stream = 'FOOD_LOG'", String::class.java)).isEqualTo("$day")

        for (time in listOf("12:00", "14:00")) {
            at(0, time)
            round(SyncTrigger.SCHEDULED)
            assertThat(lastStatus()).`as`(time).isEqualTo("PARTIAL")
        }
        assertThat(garmin.findAll(getRequestedFor(urlPathEqualTo("/nutrition-service/food/logs/$day")))).hasSize(2)

        at(0, "16:00")
        round(SyncTrigger.SCHEDULED)
        assertThat(lastStatus()).isEqualTo("SUCCEEDED")
        assertThat(db.queryForObject("SELECT last_error FROM sync_state WHERE stream = 'FOOD_LOG'", String::class.java)).isNull()
    }

    @Test
    fun `a restart 10 minutes after a completed run makes no Garmin call and no sync_run row`() {
        firstSync()
        val runsBefore = syncRuns()

        at(0, "10:10")
        round(SyncTrigger.STARTUP)

        assertThat(garmin.allServeEvents).describedAs("no Garmin call at all").isEmpty()
        assertThat(syncRuns()).isEqualTo(runsBefore)
    }

    @Test
    fun `a restart 40 minutes after a completed run is a full run`() {
        firstSync()
        val runsBefore = syncRuns()

        at(0, "10:40")
        round(SyncTrigger.STARTUP)

        assertThat(syncRuns()).isEqualTo(runsBefore + 1)
        assertThat(garmin.allServeEvents).isNotEmpty()
    }

    companion object {
        private val clock = MutableClock(Instant.parse("2026-12-02T10:00:00Z"))
        private val nextTest = AtomicInteger()
        private val garmin = loopbackWireMock()

        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("garmincoach.garmin.base-url") { garmin.loopbackUrl }
        }

        @JvmStatic
        @AfterAll
        fun stop() {
            garmin.stop()
        }
    }
}
