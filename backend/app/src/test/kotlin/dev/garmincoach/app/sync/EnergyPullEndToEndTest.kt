package dev.garmincoach.app.sync

import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import dev.garmincoach.app.scheduling.SyncScheduler
import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.app.support.MutableClock
import dev.garmincoach.app.support.NoOwnerScope
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.TestDatabase
import dev.garmincoach.app.support.garminFixture
import dev.garmincoach.app.support.loopbackUrl
import dev.garmincoach.app.support.loopbackWireMock
import dev.garmincoach.app.support.restoreBootstrapState
import dev.garmincoach.app.support.stubFixtures
import dev.garmincoach.app.support.stubToken
import dev.garmincoach.app.support.truncateData
import dev.garmincoach.garmin.ApiKeySupplier
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.MethodOrderer
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestMethodOrder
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
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.put
import java.time.Clock
import java.time.Instant

private const val SUMMARIES = "/usersummary-service/v2/dailysummaries"
private const val REPORT = "/wellness-service/wellness/bodyBattery/reports/daily"

/**
 * ADR 0034 section 3.5 end to end on real Postgres, with WireMock as Garmin (never the real one): a user with Energie on and the current
 * consent gets today's summary about every 15 minutes in the window and today's Body Battery report when the latest value changed; a new
 * reading between two ticks is stored without a `sync_run` or `sync_state` row.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.sync.activity-poll.enabled=false",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.garmin.min-request-interval=0ms",
        "garmincoach.garmin.initial-backoff=1ms",
    ],
)
@AutoConfigureMockMvc
@NoOwnerScope
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
@Import(PostgresTestContainer::class, EnergyPullEndToEndTest.TestConfig::class)
class EnergyPullEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestConfig {
        @Bean
        @Primary
        fun testApiKeySupplier(): ApiKeySupplier = ApiKeySupplier { "test-api-key" }

        @Bean
        @Primary
        fun connectedModes(): dev.garmincoach.core.port.GarminModes = dev.garmincoach.core.port.GarminModes { dev.garmincoach.core.onboarding.GarminMode.CONNECTED }

        /** Only ever moves forward: the Garmin client's request pacer shares this clock. */
        @Bean
        @Primary
        fun movingClock(): Clock = clock
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase
    @Autowired lateinit var scheduler: SyncScheduler

    private val db: JdbcTemplate get() = postgres.owner

    @BeforeEach
    fun reset() {
        db.truncateData(
            listOf(
                "energy_settings", "body_battery_sample", "body_battery_event", "body_battery", "daily_summary", "daily_progress", "sync_run",
                "sync_state", "garmin_connection", "notification_settings", "notification_sent",
            ),
            options = "CASCADE",
        )
        garmin.resetAll()
        garmin.stubToken()
        garmin.stubFixtures()
    }

    @AfterEach
    fun restoreOwner() {
        db.update("DELETE FROM energy_settings")
        db.restoreBootstrapState()
    }

    /** Garmin's summary of 2026-11-16 (the fixture's day) with this latest Body Battery value. */
    private fun summaryHas(latest: Int) = garmin.stubFor(
        get(urlPathEqualTo(SUMMARIES)).willReturn(
            aResponse().withHeader("Content-Type", "application/json").withBody(garminFixture("daily-summaries.json").replace("\"latestValue\":38", "\"latestValue\":$latest")),
        ),
    )

    /** Garmin's report of that day with one more reading at [epochMs]. */
    private fun reportEndsWith(epochMs: Long, level: Int) = garmin.stubFor(
        get(urlPathEqualTo(REPORT)).willReturn(
            aResponse().withHeader("Content-Type", "application/json")
                .withBody(garminFixture("body-battery.json").replace("[1794830000000,96]]", "[1794830000000,96],[$epochMs,$level]]")),
        ),
    )

    private fun summaryCalls() = garmin.findAll(getRequestedFor(urlPathEqualTo(SUMMARIES))).size
    private fun reportCalls() = garmin.findAll(getRequestedFor(urlPathEqualTo(REPORT))).size
    private fun samples(): Int = db.queryForObject("SELECT count(*) FROM body_battery_sample", Int::class.java) ?: 0

    private fun energyOn() {
        mvc.post("/api/energy/consent") {
            header("Origin", ALLOWED_ORIGIN)
            contentType = MediaType.APPLICATION_JSON
            content = """{"version":"energie-2"}"""
        }.andExpect { status { isOk() } }
        mvc.put("/api/functions/energy") {
            header("Origin", ALLOWED_ORIGIN)
            contentType = MediaType.APPLICATION_JSON
            content = """{"on":true}"""
        }.andExpect { status { isOk() } }
    }

    @Test
    @Order(1)
    fun `a new Body Battery point between two ticks is stored without a sync run row`() {
        energyOn()

        // 10:00: the first tick of the day: the summary and, as the first snapshot of the day, the report.
        clock.now = Instant.parse("2026-11-16T10:00:00Z")
        summaryHas(38)
        reportEndsWith(1794831000000, 38)
        scheduler.snapshotRun()
        assertThat(summaryCalls()).isEqualTo(1)
        assertThat(reportCalls()).describedAs("the first snapshot of the local day fetches the report").isEqualTo(1)
        val first = samples()
        assertThat(first).isGreaterThan(0)

        // 10:05: five minutes later nothing is due, whatever Garmin has now.
        summaryHas(31)
        reportEndsWith(1794832000000, 31)
        clock.now = Instant.parse("2026-11-16T10:05:00Z")
        scheduler.snapshotRun()
        assertThat(summaryCalls()).describedAs("not due inside 15 minutes").isEqualTo(1)
        assertThat(reportCalls()).isEqualTo(1)

        // 10:20: the summary is asked, its latest value changed, so the report is fetched and the new point is stored.
        clock.now = Instant.parse("2026-11-16T10:20:00Z")
        scheduler.snapshotRun()
        assertThat(summaryCalls()).isEqualTo(2)
        assertThat(reportCalls()).isEqualTo(2)
        assertThat(samples()).describedAs("the day's samples are replaced by the new report").isEqualTo(first)
        assertThat(db.queryForObject("SELECT count(*) FROM body_battery_sample WHERE ts = to_timestamp(1794832000)::timestamptz AND level = 31", Int::class.java))
            .describedAs("the new reading is stored").isEqualTo(1)
        assertThat(db.queryForObject("SELECT body_battery_latest FROM daily_progress ORDER BY observed_at DESC LIMIT 1", Int::class.java)).isEqualTo(31)
        assertThat(db.queryForObject("SELECT count(*) FROM sync_run", Int::class.java)).describedAs("no sync_run row").isZero()
        assertThat(db.queryForObject("SELECT count(*) FROM sync_state", Int::class.java)).describedAs("no sync_state row").isZero()

        // 10:40: the watch has not synced: the summary is asked, nothing changed, no report.
        clock.now = Instant.parse("2026-11-16T10:40:00Z")
        scheduler.snapshotRun()
        assertThat(summaryCalls()).isEqualTo(3)
        assertThat(reportCalls()).describedAs("an unchanged latest value fetches no report").isEqualTo(2)

        // The consent is out of date (a new version): the user is on the hourly snapshot again, and a changed value fetches no report.
        // (One test: the shared clock only ever moves forward.)
        db.update("UPDATE energy_settings SET consent_version = 'energie-0'")
        summaryHas(25)
        clock.now = Instant.parse("2026-11-16T11:40:00Z")
        scheduler.snapshotRun()
        assertThat(summaryCalls()).describedAs("the hourly snapshot is due (55 minutes after the last attempt)").isEqualTo(4)
        clock.now = Instant.parse("2026-11-16T12:00:00Z")
        summaryHas(20)
        scheduler.snapshotRun()
        assertThat(summaryCalls()).describedAs("not due again after 20 minutes").isEqualTo(4)
        assertThat(reportCalls()).describedAs("without the current consent there is no report call").isEqualTo(2)
    }

    @Test
    @Order(2)
    fun `a 401 on the Body Battery report during an energy pull marks the key rejected as a run does`() {
        energyOn()
        clock.now = Instant.parse("2026-11-16T13:00:00Z") // after the first test (the shared clock only moves forward)
        summaryHas(38)
        garmin.stubFor(get(urlPathEqualTo(REPORT)).willReturn(aResponse().withStatus(401)))
        assertThat(db.queryForObject("SELECT count(*) FROM garmin_connection WHERE rejected_at IS NOT NULL", Int::class.java)).isZero()

        scheduler.snapshotRun()

        assertThat(summaryCalls()).describedAs("the summary was fetched").isEqualTo(1)
        assertThat(reportCalls()).describedAs("the report was asked (and refused, also after a new token)").isGreaterThanOrEqualTo(1)
        assertThat(db.queryForObject("SELECT count(*) FROM garmin_connection WHERE rejected_at IS NOT NULL", Int::class.java)).describedAs("the key is marked rejected").isEqualTo(1)
        assertThat(db.queryForObject("SELECT count(*) FROM sync_run", Int::class.java)).isZero()
        assertThat(db.queryForObject("SELECT count(*) FROM sync_state", Int::class.java)).isZero()
    }

    companion object {
        private val clock = MutableClock(Instant.parse("2026-11-16T09:00:00Z"))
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
