package dev.garmincoach.app.web

import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching
import dev.garmincoach.app.push.Base64Url
import dev.garmincoach.app.push.P256
import dev.garmincoach.app.scheduling.NotificationRunner
import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.app.support.MutableClock
import dev.garmincoach.app.support.NoOwnerScope
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.TestDatabase
import dev.garmincoach.app.support.loopbackUrl
import dev.garmincoach.app.support.loopbackWireMock
import dev.garmincoach.app.support.stubToken
import dev.garmincoach.core.model.UserId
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
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.post
import java.security.interfaces.ECPublicKey
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/**
 * ADR 0031 A6 end to end on real Postgres: a planned weigh-in push refreshes the user's Garmin weigh-ins of today (WireMock, never
 * the real API; one weight call) right before it is sent. A weigh-in that arrives in that refresh suppresses the push; none lets it
 * go with the ledger subject `plan:<date>`; a Garmin that answers 503 leaves the stored weigh-ins to decide. Auth off: the owner.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.garmin.min-request-interval=0ms",
        "garmincoach.garmin.initial-backoff=1ms",
        // A8.2: a rate-limited refresh pauses all refreshes for the max back-off; each test starts 10 ms later on the clock.
        "garmincoach.garmin.max-backoff=1ms",
        "garmincoach.push.allow-insecure-endpoints=true",
        "garmincoach.push.extra-hosts=127.0.0.1",
    ],
)
@AutoConfigureMockMvc
@NoOwnerScope
@Import(PostgresTestContainer::class, WeighDayPushEndToEndTest.TestConfig::class)
class WeighDayPushEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestConfig {
        @Bean
        @Primary
        fun testApiKeySupplier(): ApiKeySupplier = ApiKeySupplier { "test-api-key" }

        @Bean
        @Primary
        fun movingClock(): Clock = MutableClock(NOW)
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase
    @Autowired lateinit var runner: NotificationRunner
    @Autowired lateinit var clock: Clock

    private val db: JdbcTemplate get() = postgres.owner
    private val owner get() = postgres.ownerId()

    @BeforeEach
    fun reset() {
        started += 1
        (clock as MutableClock).now = NOW.plusMillis(started * 10L)
        db.execute(
            "TRUNCATE notification_settings, push_subscription, notification_sent, activity, sync_run, sync_state, garmin_connection, coach_profile, weight_entry CASCADE",
        )
        server.resetAll()
        server.stubToken()
        server.stubFor(post(urlPathMatching("/push/.*")).willReturn(aResponse().withStatus(201)))
        // A LOSE user (T2 on by default: a weigh-in in the last 90 days) who weighs on Wednesdays; today is Wednesday 2 December.
        db.update(
            "INSERT INTO coach_profile (user_id, weight_direction, weight_pace_kg_per_week, weigh_days, updated_at) VALUES (?, 'LOSE', 0.5, '{3}', now())",
            owner,
        )
        db.update(
            "INSERT INTO weight_entry (user_id, timestamp_gmt, calendar_date, weight_kg, raw, synced_at) VALUES (?, '2026-11-25T07:00:00Z', '2026-11-25', 84.9, '{}', now())",
            owner,
        )
        val key = Base64Url.encode(P256.encode(P256.generate().public as ECPublicKey))
        val auth = Base64Url.encode(ByteArray(16) { 5 })
        mvc.post("/api/notifications/devices") {
            header("Origin", ALLOWED_ORIGIN)
            contentType = MediaType.APPLICATION_JSON
            content = """{"endpoint":"${server.loopbackUrl}/push/phone","keys":{"p256dh":"$key","auth":"$auth"},"label":"iPhone","language":"nl"}"""
        }.andExpect { status { isOk() } }
        db.update("UPDATE push_subscription SET created_at = '2026-11-01T00:00:00Z' WHERE user_id = ?", owner)
    }

    private fun garminWeight(status: Int = 200, body: String = EMPTY) {
        server.stubFor(
            get(urlPathMatching(WEIGHT_PATH)).willReturn(aResponse().withStatus(status).withHeader("Content-Type", "application/json").withBody(body)),
        )
    }

    private fun weightCalls() = server.findAll(getRequestedFor(urlPathMatching(WEIGHT_PATH)))
    private fun pushes() = server.findAll(postRequestedFor(urlPathMatching("/push/.*"))).size
    private fun ledger() = db.queryForList("SELECT type || ':' || subject FROM notification_sent WHERE user_id = ?", String::class.java, owner)
    private fun weighedToday() = db.queryForObject("SELECT count(*) FROM weight_entry WHERE user_id = ? AND calendar_date = '2026-12-02'", Long::class.java, owner)

    @Test
    fun `a weigh-in that arrives in the refresh suppresses the planned push`() {
        garminWeight(body = THIS_MORNING)

        assertThat(runner.evaluate(UserId(owner))).isNull()

        assertThat(weightCalls()).describedAs("one weight call, for today only").singleElement()
            .matches { it.url.contains("/2026-12-02/2026-12-02") }
        assertThat(weighedToday()).describedAs("the refresh stored this morning's weigh-in").isEqualTo(1L)
        assertThat(pushes()).isZero()
        assertThat(ledger()).isEmpty()
        assertThat(runner.evaluate(UserId(owner))).describedAs("weighed: not due again, Garmin not asked again").isNull()
        assertThat(weightCalls()).hasSize(1)
    }

    @Test
    fun `without a weigh-in today the refreshed check sends the planned push once`() {
        garminWeight()

        val push = runner.evaluate(UserId(owner))

        assertThat(push?.subjects).containsExactly("plan:2026-12-02")
        assertThat(pushes()).isEqualTo(1)
        assertThat(ledger()).containsExactly("WEIGH_IN:plan:2026-12-02")
        assertThat(weightCalls()).hasSize(1)
        assertThat(db.queryForObject("SELECT count(*) FROM sync_run WHERE user_id = ?", Long::class.java, owner)).describedAs("not a sync run").isZero()
    }

    @Test
    fun `a Garmin that answers 503 leaves the stored weigh-ins to decide and the planned push still goes`() {
        garminWeight(status = 503, body = "{}")

        assertThat(runner.evaluate(UserId(owner))?.subjects).containsExactly("plan:2026-12-02")
        assertThat(weightCalls()).describedAs("the client's bounded back-off, then given up").isNotEmpty()
        assertThat(ledger()).containsExactly("WEIGH_IN:plan:2026-12-02")
    }

    @Test
    fun `A8 4 a 401 on the weight call marks the key rejected, writes no sync bookkeeping and the planned push still goes`() {
        garminWeight(status = 401, body = "{}")

        assertThat(runner.evaluate(UserId(owner))?.subjects).containsExactly("plan:2026-12-02")

        assertThat(weightCalls()).describedAs("the client's one retry after a fresh token, then Unauthorized").hasSize(2)
        assertThat(db.queryForObject("SELECT rejected_at IS NOT NULL FROM garmin_connection WHERE user_id = ?", Boolean::class.java, owner))
            .describedAs("garmin_connection.rejected_at is set, as a sync would").isTrue()
        assertThat(db.queryForObject("SELECT count(*) FROM sync_run WHERE user_id = ?", Long::class.java, owner)).isZero()
        assertThat(db.queryForObject("SELECT count(*) FROM sync_state WHERE user_id = ?", Long::class.java, owner)).isZero()
        assertThat(pushes()).isEqualTo(1)
        assertThat(ledger()).containsExactly("WEIGH_IN:plan:2026-12-02")
    }

    companion object {
        /** Tests started in this JVM: each one moves the clock on, past an A8.2 pause of the one before. */
        private var started = 0

        /** Wednesday 2 December 2026, 08:00 UTC (the sync zone): inside the plan window 07:30-12:00 of the default quiet hours. */
        private val NOW: Instant = Instant.parse("2026-12-02T08:00:00Z")
        private const val WEIGHT_PATH = "/weight-service/weight/range/[^/]+/[^/]+"
        private const val EMPTY = """{"dailyWeightSummaries":[],"totalAverage":{}}"""

        /** One weigh-in of 2 December 07:00 UTC, as the fixture `weight-range.json` has them. */
        private const val THIS_MORNING = """{"dailyWeightSummaries":[{"summaryDate":"2026-12-02","numOfWeightEntries":1,"minWeight":84300.0,"maxWeight":84300.0,
            "latestWeight":{"date":1796169600000,"calendarDate":"2026-12-02","weight":84300.0,"timestampGMT":1796194800000},
            "allWeightMetrics":[{"date":1796169600000,"calendarDate":"2026-12-02","weight":84300.0,"timestampGMT":1796194800000,"weightDelta":0.0}]}],
            "totalAverage":{}}"""

        private val server = loopbackWireMock()

        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("garmincoach.garmin.base-url") { server.loopbackUrl }
            registry.add("garmincoach.push.subject") { "mailto:push@example.org" }
        }

        @JvmStatic
        @AfterAll
        fun stop() = server.stop()
    }
}
