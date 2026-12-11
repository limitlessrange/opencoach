package dev.garmincoach.app.sync

import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.matching
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching
import dev.garmincoach.app.push.Base64Url
import dev.garmincoach.app.push.P256
import dev.garmincoach.app.scheduling.SyncScheduler
import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.app.support.MutableClock
import dev.garmincoach.app.support.NoOwnerScope
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.TestDatabase
import dev.garmincoach.app.support.loopbackUrl
import dev.garmincoach.app.support.loopbackWireMock
import dev.garmincoach.app.support.stubActivityFile
import dev.garmincoach.app.support.stubFixtures
import dev.garmincoach.app.support.stubToken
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

private const val SEARCH = "/activitylist-service/activities/search/activities"

/**
 * ADR 0001 A1 (backlog N7) end to end on real Postgres, with WireMock as Garmin and as the push service (never the real ones): a
 * workout that appears in the activity search between two 5-minute ticks gets its T1 push on the next due tick, with no new
 * `sync_run` row, and outside 06:00-23:00 in the sync zone no search call is made.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.garmin.min-request-interval=0ms",
        "garmincoach.garmin.initial-backoff=1ms",
        "garmincoach.push.allow-insecure-endpoints=true",
        "garmincoach.push.extra-hosts=127.0.0.1",
    ],
)
@AutoConfigureMockMvc
@NoOwnerScope
@Import(PostgresTestContainer::class, ActivityPollEndToEndTest.TestConfig::class)
class ActivityPollEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestConfig {
        @Bean
        @Primary
        fun testApiKeySupplier(): ApiKeySupplier = ApiKeySupplier { "test-api-key" }

        /** The owner has a Garmin connection here (ADR 0033: T1 is held without one). */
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
    private val browserKey = Base64Url.encode(P256.encode(P256.generate().public as ECPublicKey))
    private val auth = Base64Url.encode(ByteArray(16) { 5 })

    @BeforeEach
    fun reset() {
        db.execute(
            "TRUNCATE notification_settings, push_subscription, notification_sent, activity_feel, activity, activity_file, activity_heart_rate_sample, " +
                "sync_run, sync_state, daily_summary, daily_progress, garmin_connection CASCADE",
        )
        garmin.resetAll()
        push.resetAll()
        garmin.stubToken()
        garmin.stubFixtures()
        garmin.stubActivityFile()
        push.stubFor(post(urlPathMatching("/push/.*")).willReturn(aResponse().withStatus(201)))
    }

    private fun searchReturns(vararg activities: String) {
        garmin.stubFor(get(urlPathEqualTo(SEARCH)).willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("[${activities.joinToString(",")}]")))
        garmin.stubFor(
            get(urlPathEqualTo(SEARCH)).withQueryParam("start", matching("[1-9][0-9]*"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("[]")),
        )
    }

    private val newRun = """{"activityId":7001,"activityName":"Lunch Run","startTimeLocal":"2026-12-02 09:00:00","startTimeGMT":"2026-12-02 09:00:00",
        "activityType":{"typeId":1,"typeKey":"running","parentTypeId":17},"distance":5200.0,"duration":1800.0,"calories":300.0,"averageHR":150.0,"maxHR":170.0,
        "activityTrainingLoad":80.0}""".replace("\n", "")

    private fun searchCalls() = garmin.findAll(getRequestedFor(urlPathEqualTo(SEARCH))).size

    private fun ledger(): List<String> = db.queryForList("SELECT type || ':' || subject FROM notification_sent", String::class.java).filterNotNull()

    @Test
    fun `a workout that appears in the activity search between two ticks gets its T1 push on the next due tick without a new sync run row`() {
        // The owner has a device since yesterday (T1 pushes only after the first subscription).
        clock.now = Instant.parse("2026-12-01T12:00:00Z")
        mvc.post("/api/notifications/devices") {
            header("Origin", ALLOWED_ORIGIN)
            contentType = MediaType.APPLICATION_JSON
            content = """{"endpoint":"${push.loopbackUrl}/push/phone","keys":{"p256dh":"$browserKey","auth":"$auth"},"label":"iPhone","language":"nl"}"""
        }.andExpect { status { isOk() } }

        // 10:00: the first tick polls (no earlier attempt); Garmin has nothing yet.
        clock.now = Instant.parse("2026-12-02T10:00:00Z")
        searchReturns()
        scheduler.snapshotRun()
        assertThat(searchCalls()).describedAs("the first tick in the window polls").isEqualTo(1)
        assertThat(ledger()).isEmpty()

        // 10:05: the workout is on Garmin now, but the user was polled five minutes ago: not due.
        searchReturns(newRun)
        clock.now = Instant.parse("2026-12-02T10:05:00Z")
        scheduler.snapshotRun()
        assertThat(searchCalls()).describedAs("not due before the 20-minute interval").isEqualTo(1)
        push.verify(0, postRequestedFor(urlPathMatching("/push/.*")))

        // 10:20: due; the poll inserts the activity and the push evaluation runs in the same tick.
        clock.now = Instant.parse("2026-12-02T10:20:00Z")
        scheduler.snapshotRun()

        assertThat(searchCalls()).isEqualTo(3) // the 10:00 poll (1) and the 10:20 poll (2: offset 0 and the empty page)
        assertThat(db.queryForObject("SELECT count(*) FROM activity WHERE activity_id = 7001", Int::class.java)).isEqualTo(1)
        push.verify(1, postRequestedFor(urlPathEqualTo("/push/phone")).withoutHeader("Topic"))
        assertThat(ledger()).containsExactly("WORKOUT:7001")
        assertThat(db.queryForObject("SELECT count(*) FROM sync_run", Int::class.java)).describedAs("a poll writes no sync_run row").isZero()
        assertThat(db.queryForObject("SELECT count(*) FROM sync_state", Int::class.java)).isZero()
        assertThat(db.queryForObject("SELECT detail_status FROM activity WHERE activity_id = 7001", String::class.java)).describedAs("the poll enriched it").isEqualTo("DONE")

        // 10:40: the same page again inserts nothing: no second push, no second ledger row.
        clock.now = Instant.parse("2026-12-02T10:40:00Z")
        scheduler.snapshotRun()
        push.verify(1, postRequestedFor(urlPathMatching("/push/.*")))
        assertThat(ledger()).containsExactly("WORKOUT:7001")

        // Outside the window nothing is called: 23:00 that evening and 05:59 the next morning; 06:00 polls again. (One test, because
        // the shared clock only ever moves forward.)
        val before = searchCalls()
        for (time in listOf("2026-12-02T23:00:00Z", "2026-12-03T05:59:00Z")) {
            clock.now = Instant.parse(time)
            scheduler.snapshotRun()
        }
        assertThat(searchCalls()).describedAs("23:00 and 05:59 make no search call").isEqualTo(before)

        clock.now = Instant.parse("2026-12-03T06:00:00Z")
        scheduler.snapshotRun()
        assertThat(searchCalls()).describedAs("06:00 polls").isGreaterThan(before)
    }

    companion object {
        private val clock = MutableClock(Instant.parse("2026-12-01T12:00:00Z"))
        private val garmin = loopbackWireMock()
        private val push = loopbackWireMock()

        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("garmincoach.garmin.base-url") { garmin.loopbackUrl }
            registry.add("garmincoach.push.subject") { "mailto:push@example.org" }
        }

        @JvmStatic
        @AfterAll
        fun stop() {
            garmin.stop()
            push.stop()
        }
    }
}
