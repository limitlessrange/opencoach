package dev.garmincoach.app.web

import dev.garmincoach.app.support.testUser
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.OwnerScopeExtension
import dev.garmincoach.app.support.TestDatabase
import org.junit.jupiter.api.extension.ExtendWith
import dev.garmincoach.app.support.garminFixture
import dev.garmincoach.app.support.loopbackUrl
import dev.garmincoach.app.support.loopbackWireMock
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
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.put
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

private val TABLES = listOf(
    "daily_summary", "sleep", "hrv", "body_battery", "body_battery_sample", "body_battery_event", "stress", "vo2_max",
    "daily_heart_rate", "fitness_age", "heart_rate_zones", "activity", "activity_file", "activity_heart_rate_sample",
    "sync_state", "sync_run", "morning_checkin", "body_log", "journal_entry", "journal_moment",
)

private val NOW: Instant = Instant.parse("2026-11-17T08:00:00Z")

/**
 * ADR 0010 section 7 on real Postgres and a WireMock Garmin: a synced Body Battery report with a RECOVERY event for
 * yesterday (2026-11-16) becomes an open moment; labelling it writes the entry, deleting the entry keeps the moment
 * gone; home and insights carry the journal.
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
@Import(PostgresTestContainer::class, JournalEndToEndTest.TestConfig::class)
class JournalEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestConfig {
        @Bean
        @Primary
        fun testApiKeySupplier(): ApiKeySupplier = ApiKeySupplier { "test-api-key" }

        @Bean
        @Primary
        fun fixedClock(): Clock = Clock.fixed(NOW, ZoneOffset.UTC)
    }

    @Autowired lateinit var syncService: SyncService
    @Autowired lateinit var postgres: TestDatabase

    /** Setup and inspection as the database owner: sees every row, whatever the scope (ADR 0019 U4). */
    private val jdbc: JdbcTemplate get() = postgres.owner

    @Autowired lateinit var mvc: MockMvc

    private val recoveryId = "RECOVERY-${Instant.parse("2026-11-16T15:10:00Z").epochSecond}"

    @BeforeEach
    fun resetWorld() {
        wiremock.resetAll()
        wiremock.stubToken()
        wiremock.stubFixtures()
        wiremock.stubActivityFile()
        // The fixture report of 2026-11-16 plus a 50 minute RECOVERY event (+12) at 15:10 UTC.
        val withRecovery = garminFixture("body-battery.json").replace(
            """"bodyBatteryActivityEvent":[""",
            """"bodyBatteryActivityEvent":[{"eventType":"RECOVERY","eventStartTimeGmt":"2026-11-16T15:10:00.000","timezoneOffset":0,""" +
                """"durationInMilliseconds":3000000,"bodyBatteryImpact":12,"feedbackType":"RECOVERY_BREATHING","shortFeedback":"RELAXED"},""",
        )
        wiremock.stubFor(
            get(urlPathEqualTo("/wellness-service/wellness/bodyBattery/reports/daily"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(withRecovery)),
        )
        jdbc.execute("TRUNCATE ${TABLES.joinToString()} RESTART IDENTITY CASCADE")
    }

    private fun write(path: String, body: String?): ResultActionsDsl = mvc.put(path) {
        contentType = MediaType.APPLICATION_JSON
        if (body != null) content = body
        header("Origin", ALLOWED_ORIGIN)
    }

    @Test
    fun `a synced RECOVERY event is an open moment, labelling writes the entry, deleting it keeps the moment gone, and home and insights carry the journal`() {
        val run = (syncService.run(testUser(), SyncTrigger.MANUAL) as SyncOutcome.Completed).run
        assertThat(run.status).describedAs("run error: ${run.error}").isEqualTo(SyncRunStatus.SUCCEEDED)
        assertThat(jdbc.queryForObject("SELECT count(*) FROM body_battery_event WHERE event_type = 'RECOVERY'", Int::class.java)).isEqualTo(1)

        mvc.get("/api/journal").andExpect {
            status { isOk() }
            jsonPath("$.today.date") { value("2026-11-17") }
            jsonPath("$.yesterday.date") { value("2026-11-16") }
            jsonPath("$.yesterday.entries.length()") { value(0) }
            jsonPath("$.moments.length()") { value(1) }
            jsonPath("$.moments[0].id") { value(recoveryId) }
            jsonPath("$.moments[0].kind") { value("RELAXED") }
            jsonPath("$.moments[0].eventType") { value("RECOVERY") }
            jsonPath("$.moments[0].start") { value("2026-11-16T15:10:00") }
            jsonPath("$.moments[0].end") { value("2026-11-16T16:00:00") }
            jsonPath("$.moments[0].durationMinutes") { value(50) }
            jsonPath("$.moments[0].bodyBatteryImpact") { value(12) }
        }

        write("/api/journal/moments/$recoveryId/label", """{"item": "SPORTS_MASSAGE", "parts": ["lower-back"]}""").andExpect {
            status { isOk() }
            jsonPath("$.yesterday.entries[0].item") { value("SPORTS_MASSAGE") }
            jsonPath("$.yesterday.entries[0].time") { value("15:10") }
            jsonPath("$.yesterday.entries[0].source") { value("AUTO_CONFIRMED") }
            jsonPath("$.yesterday.entries[0].momentId") { value(recoveryId) }
            jsonPath("$.yesterday.entries[0].parts[0]") { value("lower-back") }
            jsonPath("$.moments.length()") { value(0) }
        }
        assertThat(jdbc.queryForObject("SELECT status FROM journal_moment WHERE moment_id = ?", String::class.java, recoveryId)).isEqualTo("LABELLED")
        assertThat(jdbc.queryForObject("SELECT source FROM journal_entry WHERE item = 'SPORTS_MASSAGE'", String::class.java)).isEqualTo("AUTO_CONFIRMED")
        write("/api/journal/moments/$recoveryId/label", """{"item": "SAUNA"}""").andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("NO_MOMENT") }
        }

        mvc.delete("/api/journal/yesterday/SPORTS_MASSAGE") { header("Origin", ALLOWED_ORIGIN) }.andExpect {
            status { isOk() }
            jsonPath("$.yesterday.entries.length()") { value(0) }
            jsonPath("$.moments.length()") { value(0) }
        }
        assertThat(jdbc.queryForObject("SELECT status FROM journal_moment WHERE moment_id = ?", String::class.java, recoveryId)).isEqualTo("DISMISSED")
        mvc.get("/api/journal").andExpect { jsonPath("$.moments.length()") { value(0) } }
        mvc.delete("/api/journal/yesterday/SPORTS_MASSAGE") { header("Origin", ALLOWED_ORIGIN) }.andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("NO_JOURNAL_ENTRY") }
        }

        write("/api/journal/today/ALCOHOL", """{"time": "21:30"}""").andExpect {
            status { isOk() }
            jsonPath("$.today.entries[0].time") { value("21:30") }
        }
        mvc.get("/api/home").andExpect {
            status { isOk() }
            jsonPath("$.journal.today.date") { value("2026-11-17") }
            jsonPath("$.journal.today.entries[0].item") { value("ALCOHOL") }
            jsonPath("$.journal.moments.length()") { value(0) }
        }
        mvc.get("/api/insights").andExpect {
            status { isOk() }
            jsonPath("$.journal.minDays") { value(5) }
            jsonPath("$.journal.startedOn") { value("2026-11-17") }
            jsonPath("$.journal.cards[0].id") { value("JOURNAL:ALCOHOL") }
            jsonPath("$.journal.cards[0].status") { value("NOT_ENOUGH_DATA") }
        }
    }

    @Test
    fun `home and insights are 200 with an empty journal before anything is logged`() {
        mvc.get("/api/home").andExpect {
            status { isOk() }
            jsonPath("$.journal.today.entries.length()") { value(0) }
            jsonPath("$.journal.moments.length()") { value(0) }
        }
        mvc.get("/api/insights").andExpect {
            status { isOk() }
            jsonPath("$.journal.startedOn") { value(null) }
            jsonPath("$.journal.cards.length()") { value(0) }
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
}
