package dev.opencoach.app.sync

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import dev.opencoach.app.scheduling.SyncScheduler
import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.MutableClock
import dev.opencoach.app.support.NoOwnerScope
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.support.garminFixture
import dev.opencoach.app.support.loopbackUrl
import dev.opencoach.app.support.loopbackWireMock
import dev.opencoach.app.support.restoreBootstrapState
import dev.opencoach.app.support.stubFixtures
import dev.opencoach.app.support.stubToken
import dev.opencoach.app.support.truncateData
import dev.opencoach.core.notify.PushDevice
import dev.opencoach.core.notify.port.PushMessage
import dev.opencoach.core.notify.port.PushResult
import dev.opencoach.core.notify.port.PushSender
import dev.opencoach.garmin.ApiKeySupplier
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.slf4j.LoggerFactory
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
import java.util.concurrent.CopyOnWriteArrayList

private const val SUMMARIES = "/usersummary-service/v2/dailysummaries"
private const val REPORT = "/wellness-service/wellness/bodyBattery/reports/daily"

/**
 * ADR 0034 section 7 end to end (E6) on real Postgres, with WireMock as Garmin (never the real one) and a fake push sender: a dip that the
 * 15-minute energy pull sees is pushed by the evaluation that pull triggers, in the same tick, once, with the time of the reading and no
 * level (details are off by default).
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
@Import(PostgresTestContainer::class, EnergyLowPushEndToEndTest.TestConfig::class)
class EnergyLowPushEndToEndTest {

    /** Accepts every push and records it; nothing leaves the process. */
    class FakePushSender : PushSender {
        val sent = CopyOnWriteArrayList<PushMessage>()

        override fun accepts(endpoint: String, p256dh: String, auth: String) = true

        override fun viaRelay(endpoint: String) = false

        override fun send(device: PushDevice, message: PushMessage): PushResult {
            sent += message
            return PushResult.Accepted(201)
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    class TestConfig {
        @Bean
        @Primary
        fun testApiKeySupplier(): ApiKeySupplier = ApiKeySupplier { "test-api-key" }

        @Bean
        @Primary
        fun connectedModes(): dev.opencoach.core.garmin.GarminModes = dev.opencoach.core.garmin.GarminModes { dev.opencoach.core.garmin.GarminMode.CONNECTED }

        @Bean
        @Primary
        fun movingClock(): Clock = clock

        @Bean
        @Primary
        fun fakePushSender(): FakePushSender = fake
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
                "sync_state", "garmin_connection", "notification_settings", "notification_sent", "push_subscription",
            ),
            options = "CASCADE",
        )
        fake.sent.clear()
        garmin.resetAll()
        garmin.stubToken()
        garmin.stubFixtures()
    }

    @AfterEach
    fun restoreOwner() {
        db.update("DELETE FROM energy_settings")
        db.restoreBootstrapState()
    }

    private fun summaryHas(latest: Int) = garmin.stubFor(
        get(urlPathEqualTo(SUMMARIES)).willReturn(
            aResponse().withHeader("Content-Type", "application/json").withBody(garminFixture("daily-summaries.json").replace("\"latestValue\":38", "\"latestValue\":$latest")),
        ),
    )

    /** Garmin's report of 2026-11-16 with these readings (UTC time of day to level). */
    private fun reportHas(vararg readings: Pair<String, Int>) {
        val values = readings.joinToString(",", "\"bodyBatteryValuesArray\":[", "],") { (time, level) ->
            "[${Instant.parse("2026-11-16T$time:00Z").toEpochMilli()},$level]"
        }
        garmin.stubFor(
            get(urlPathEqualTo(REPORT)).willReturn(
                aResponse().withHeader("Content-Type", "application/json")
                    .withBody(garminFixture("body-battery.json").replace(Regex("\"bodyBatteryValuesArray\":\\[.*?\\]\\],"), values)),
            ),
        )
    }

    private fun post(path: String, body: String) = mvc.post(path) {
        header("Origin", ALLOWED_ORIGIN)
        contentType = MediaType.APPLICATION_JSON
        content = body
    }.andExpect { status { isOk() } }

    private fun ledger(): List<String> = db.queryForList("SELECT type || ':' || subject FROM notification_sent", String::class.java).filterNotNull()

    @Test
    fun `a dip seen by the energy pull sends one T6 in the same tick`() {
        post("/api/energy/consent", """{"version":"energie-2"}""")
        mvc.put("/api/functions/energy") {
            header("Origin", ALLOWED_ORIGIN)
            contentType = MediaType.APPLICATION_JSON
            content = """{"on":true}"""
        }.andExpect { status { isOk() } }
        clock.now = Instant.parse("2026-11-16T09:30:00Z")
        post("/api/notifications/devices", """{"endpoint":"https://push.example.test/device-1","keys":{"p256dh":"k","auth":"a"},"label":"iPhone","language":"nl"}""")

        // 10:00: a good value, the first tick of the day: nothing to say.
        clock.now = Instant.parse("2026-11-16T10:00:00Z")
        summaryHas(60)
        reportHas("08:00" to 58, "09:00" to 59, "09:45" to 60)
        scheduler.snapshotRun()
        assertThat(fake.sent).describedAs("a high value is not pushed").isEmpty()

        // 10:20: the latest value is 22 (threshold 25), the report has a 10:15 reading of 23: the pull stores it and the same tick pushes.
        clock.now = Instant.parse("2026-11-16T10:20:00Z")
        summaryHas(22)
        reportHas("08:00" to 58, "09:00" to 59, "09:45" to 60, "10:15" to 23)
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        val logger = LoggerFactory.getLogger("dev.opencoach") as Logger
        logger.addAppender(appender)
        try {
            scheduler.snapshotRun()
        } finally {
            logger.detachAppender(appender)
        }
        assertThat(fake.sent).describedAs("one T6 in the same tick").hasSize(1)
        val lines = appender.list.map { it.formattedMessage }
        assertThat(lines).describedAs("the neutral line is there").anyMatch { it.contains("A push sent to user") }
        assertThat(lines).describedAs("no line says that the energy was low (ADR 0034 section 2.4)").noneMatch { it.contains("energyLow", ignoreCase = true) || it.contains("ENERGY_LOW") }
        val payload = fake.sent.single().payload
        assertThat(payload.type).isEqualTo("energyLow")
        assertThat(payload.url).isEqualTo("/energie")
        assertThat(payload.body).describedAs("the time of the newest reading, no level (details are off)").isEqualTo("Rond 10:20 was je energie laag. Rust even, als dat kan.")
        assertThat(ledger()).containsExactly("ENERGY_LOW:low:2026-11-16")

        // 10:40: still low: no second push that day.
        clock.now = Instant.parse("2026-11-16T10:40:00Z")
        summaryHas(20)
        reportHas("08:00" to 58, "09:00" to 59, "09:45" to 60, "10:15" to 23, "10:35" to 20)
        scheduler.snapshotRun()
        assertThat(fake.sent).describedAs("once a day, here held back by the 60 minute gap too").hasSize(1)

        // 11:30: still low, a fresh reading, and now the gap (60 minutes since 10:20) and the cap (2 a day, 1 sent) are both open: only the
        // once-a-day rule (the ledger subject low:<date>) holds a second T6 back.
        clock.now = Instant.parse("2026-11-16T11:30:00Z")
        summaryHas(19)
        reportHas("08:00" to 58, "09:00" to 59, "09:45" to 60, "10:15" to 23, "10:35" to 20, "11:25" to 19)
        scheduler.snapshotRun()
        assertThat(fake.sent).describedAs("no second T6 with the gap and the cap open").hasSize(1)
        assertThat(ledger()).containsExactly("ENERGY_LOW:low:2026-11-16")
    }

    companion object {
        private val clock = MutableClock(Instant.parse("2026-11-16T09:00:00Z"))
        private val garmin = loopbackWireMock()
        private val fake = FakePushSender()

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
