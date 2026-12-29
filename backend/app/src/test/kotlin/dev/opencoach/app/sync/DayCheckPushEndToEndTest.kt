package dev.opencoach.app.sync

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import dev.opencoach.app.scheduling.NotificationRunner
import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.MutableClock
import dev.opencoach.app.support.NoOwnerScope
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.support.restoreBootstrapState
import dev.opencoach.app.support.truncateData
import dev.opencoach.core.model.UserId
import dev.opencoach.core.notify.PushDevice
import dev.opencoach.core.notify.port.PushFailure
import dev.opencoach.core.notify.port.PushMessage
import dev.opencoach.core.notify.port.PushResult
import dev.opencoach.core.notify.port.PushSender
import dev.opencoach.garmin.ApiKeySupplier
import org.assertj.core.api.Assertions.assertThat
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
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.put
import java.time.Clock
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList

/**
 * ADR 0035 section 11.5 end to end (T7, the evening reminder) on real Postgres with a fake push sender, as `EnergyLowPushEndToEndTest` does for T6: a yes
 * through the real PUT, a real `energy_battery_day` row, the runner's evaluation, the ledger row `day:<date>` and the push. Zone UTC. No Garmin is involved.
 * The log lines of the push name no type (ADR 0035 section 4.3): a person's yes and an empty day are never in a log.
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
@Import(PostgresTestContainer::class, DayCheckPushEndToEndTest.TestConfig::class)
class DayCheckPushEndToEndTest {

    /** Answers with [result] and records every push; nothing leaves the process. */
    class FakePushSender : PushSender {
        val sent = CopyOnWriteArrayList<PushMessage>()
        @Volatile var result: PushResult = PushResult.Accepted(201)

        override fun accepts(endpoint: String, p256dh: String, auth: String) = true

        override fun viaRelay(endpoint: String) = false

        override fun send(device: PushDevice, message: PushMessage): PushResult {
            if (result is PushResult.Accepted) sent += message
            return result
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
    @Autowired lateinit var runner: NotificationRunner

    private val db: JdbcTemplate get() = postgres.owner
    private val owner get() = postgres.ownerId()

    private val appender = ListAppender<ILoggingEvent>()
    private val logger = LoggerFactory.getLogger("dev.opencoach") as Logger

    @BeforeEach
    fun reset() {
        db.truncateData(
            listOf(
                "energy_battery_answer", "energy_battery_day", "energy_settings", "notification_settings", "notification_sent", "push_subscription",
                "sync_run", "sync_state", "garmin_connection",
            ),
            options = "CASCADE",
        )
        fake.sent.clear()
        fake.result = PushResult.Accepted(201)
        appender.list.clear()
        appender.start()
        logger.addAppender(appender)
    }

    @AfterEach
    fun restoreOwner() {
        logger.detachAppender(appender)
        db.update("DELETE FROM energy_settings")
        db.restoreBootstrapState()
    }

    private fun call(path: String, body: String, put: Boolean = false) {
        val build: org.springframework.test.web.servlet.MockHttpServletRequestDsl.() -> Unit = {
            header("Origin", ALLOWED_ORIGIN)
            contentType = MediaType.APPLICATION_JSON
            content = body
        }
        (if (put) mvc.put(path, dsl = build) else mvc.post(path, dsl = build)).andExpect { status { isOk() } }
    }

    private fun ledger(): List<String> = db.queryForList("SELECT type || ':' || subject FROM notification_sent", String::class.java).filterNotNull()

    private fun at(local: String) {
        clock.now = Instant.parse("${local}Z")
    }

    private fun evaluate() = runner.evaluate(UserId(owner))

    @Test
    fun `a yes through the PUT is sent at 20 00 without a day row, once, with the date in the ledger, and not with a row that only holds the over-limit answer`() {
        at("2026-12-29T09:30:00")
        call("/api/energy/consent", """{"version":"energie-2"}""")
        call("/api/functions/energy", """{"on":true}""", put = true)
        call("/api/notifications/devices", """{"endpoint":"https://push.example.test/device-1","keys":{"p256dh":"k","auth":"a"},"label":"iPhone","language":"nl"}""")
        call("/api/notifications/day-check", """{"on":true}""", put = true)

        at("2026-12-29T19:55:00")
        assertThat(evaluate()).describedAs("before the window").isNull()

        // 20:00 a push that reaches no device: nothing is claimed, and the line does not say what kind of push it was
        at("2026-12-29T20:00:00")
        fake.result = PushResult.Failed(503, PushFailure.NO_VAPID_KEY)
        assertThat(evaluate()).isNull()
        assertThat(ledger()).describedAs("a push that reached no device is not claimed").isEmpty()
        assertThat(lines()).describedAs("the neutral line is there").anyMatch { it.contains("reached no device") }
        assertThat(lines()).describedAs("no line names the type of the reminder").noneMatch(::namesType)

        // the next tick (inside the two hours) sends it
        at("2026-12-29T20:05:00")
        fake.result = PushResult.Accepted(201)
        val sent = checkNotNull(evaluate())
        assertThat(sent.payload.type).isEqualTo("dayCheck")
        assertThat(sent.payload.url).isEqualTo("/energie?check=1")
        assertThat(fake.sent).hasSize(1)
        assertThat(ledger()).containsExactly("DAY_CHECK:day:2026-12-29")
        assertThat(lines()).describedAs("the neutral line is there").anyMatch { it.contains("A push sent to user") }
        assertThat(lines()).describedAs("no line names the type of the reminder").noneMatch(::namesType)

        at("2026-12-29T20:30:00")
        assertThat(evaluate()).describedAs("once a date").isNull()

        // the next day: a day row that holds only the over-limit answer is a day that has been filled in
        at("2026-12-30T18:00:00")
        call("/api/energy/batteries/2026-12-30", """{"overLimit":true}""", put = true)
        at("2026-12-30T20:00:00")
        assertThat(evaluate()).describedAs("a row with only the over-limit answer holds it").isNull()
        assertThat(ledger()).containsExactly("DAY_CHECK:day:2026-12-29")
        assertThat(fake.sent).hasSize(1)

        // and the day after, without a row, it is sent again
        at("2026-12-31T20:00:00")
        assertThat(evaluate()?.payload?.type).isEqualTo("dayCheck")
        assertThat(ledger()).containsExactlyInAnyOrder("DAY_CHECK:day:2026-12-29", "DAY_CHECK:day:2026-12-31")
    }

    private fun lines(): List<String> = appender.list.map { it.formattedMessage }

    private fun namesType(line: String) = line.contains("dayCheck", ignoreCase = true) || line.contains("DAY_CHECK") || line.contains("day-check", ignoreCase = true)

    companion object {
        private val clock = MutableClock(Instant.parse("2026-12-29T09:00:00Z"))
        private val fake = FakePushSender()
    }
}
