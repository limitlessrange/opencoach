package dev.garmincoach.app.insights

import dev.garmincoach.app.support.testUser
import com.jayway.jsonpath.JsonPath
import dev.garmincoach.app.persistence.JdbcActivityRepository
import dev.garmincoach.app.persistence.JdbcWellnessRepository
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.OwnerScopeExtension
import dev.garmincoach.app.support.TestDatabase
import org.junit.jupiter.api.extension.ExtendWith
import dev.garmincoach.app.support.activitySummary
import dev.garmincoach.app.support.dailySummary
import dev.garmincoach.app.support.hrvRecord
import dev.garmincoach.app.support.sleepRecord
import dev.garmincoach.garmin.ApiKeySupplier
import org.assertj.core.api.Assertions.assertThat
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
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

private val TABLES = listOf(
    "daily_summary", "sleep", "hrv", "body_battery", "body_battery_sample", "stress", "vo2_max", "daily_heart_rate",
    "fitness_age", "heart_rate_zones", "activity", "activity_file", "activity_heart_rate_sample", "sync_state", "sync_run",
)

/** "Today" is 2026-11-20 (UTC zone). */
private val NOW: Instant = Instant.parse("2026-11-20T10:00:00Z")

/**
 * ADR 0008 section 4 end to end on Postgres: 6 yoga sessions (every 8 days, 18:00, 1 h) each followed by an HRV of 70
 * against a flat 50, and 3 running sessions (not enough for a card). Everything else is flat, so HRV is the headline.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.garmin.min-request-interval=0ms",
    ],
)
@AutoConfigureMockMvc
@ExtendWith(OwnerScopeExtension::class)
@Import(PostgresTestContainer::class, InsightsEndToEndTest.TestConfig::class)
class InsightsEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestConfig {
        @Bean
        @Primary
        fun testApiKeySupplier(): ApiKeySupplier = ApiKeySupplier { "test-api-key" }

        @Bean
        @Primary
        fun fixedClock(): Clock = Clock.fixed(NOW, ZoneOffset.UTC)
    }

    @Autowired lateinit var postgres: TestDatabase

    /** Setup and inspection as the database owner: sees every row, whatever the scope (ADR 0019 U4). */
    private val jdbc: JdbcTemplate get() = postgres.owner

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var activities: JdbcActivityRepository
    @Autowired lateinit var wellness: JdbcWellnessRepository

    private val yogaDays = listOf("2026-10-07", "2026-10-15", "2026-10-23", "2026-10-31", "2026-11-08", "2026-11-16").map(LocalDate::parse)
    private val runDays = listOf("2026-10-11", "2026-10-19", "2026-10-27").map(LocalDate::parse)

    @BeforeEach
    fun seed() {
        jdbc.execute("TRUNCATE ${TABLES.joinToString()} RESTART IDENTITY CASCADE")
        val days = generateSequence(LocalDate.of(2026, 9, 15)) { it.plusDays(1) }.takeWhile { it <= LocalDate.of(2026, 11, 20) }.toList()
        val boosted = yogaDays.map { it.plusDays(1) }.toSet()
        wellness.upsertSleep(testUser(), days.map { d -> sleepRecord(d).copy(sleepEnd = d.atTime(6, 30).toInstant(ZoneOffset.UTC)) })
        wellness.upsertHrv(testUser(), days.map { hrvRecord(it, if (it in boosted) 70 else 50) })
        wellness.upsertDailySummaries(testUser(), days.map { dailySummary(it) })
        yogaDays.forEachIndexed { i, d -> activities.upsertSummaries(testUser(), listOf(session(100L + i, d.atTime(18, 0), "yoga"))) }
        runDays.forEachIndexed { i, d -> activities.upsertSummaries(testUser(), listOf(session(200L + i, d.atTime(8, 0), "running"))) }
    }

    private fun session(id: Long, local: LocalDateTime, type: String) =
        activitySummary(id, local.toInstant(ZoneOffset.UTC), "Workout $id").copy(
            typeKey = type, durationSeconds = 3600.0, startTimeLocal = local,
        )

    private fun get(url: String): String = mvc.get(url).andReturn().response.contentAsString

    private fun card(body: String, path: String, id: String): Map<String, Any?> =
        JsonPath.read<List<Map<String, Any?>>>(body, "$path[?(@.id=='$id')]").single()

    @Test
    fun `the insights endpoint returns the yoga TYPE card OK and a NOT_ENOUGH_DATA running card with sampleSize 3`() {
        val body = get("/api/insights")

        assertThat(JsonPath.read<String>(body, "$.asOf")).isEqualTo("2026-11-20")
        assertThat(JsonPath.read<Int>(body, "$.minSessions")).isEqualTo(5)
        val yoga = card(body, "$.cards", "TYPE:yoga")
        assertThat(yoga["kind"]).isEqualTo("TYPE")
        assertThat(yoga["status"]).isEqualTo("OK")
        assertThat(yoga["strength"]).isEqualTo("CLEAR")
        assertThat(yoga["sampleSize"]).isEqualTo(6)
        assertThat(yoga["excludedOverlap"]).isEqualTo(0)
        @Suppress("UNCHECKED_CAST")
        val headline = yoga["headline"] as Map<String, Any?>
        assertThat(headline["metric"]).isEqualTo("HRV")
        assertThat(headline["valence"]).isEqualTo("BETTER")
        // delta = 70 - 7d baseline 50 = 20.0 (the previous spike is 8 days back); effectSd = delta / 28d SD of the flat-50 series with spikes
        assertThat((headline["delta"] as Number).toDouble()).isEqualTo(20.0)
        assertThat((headline["effectSd"] as Number).toDouble()).isEqualTo(4.2)
        @Suppress("UNCHECKED_CAST")
        val groups = yoga["groups"] as List<Map<String, Any?>>
        assertThat(groups.map { it["key"] }).containsExactly("ALL")
        assertThat(groups.single()["sessionCount"]).isEqualTo(6)
        @Suppress("UNCHECKED_CAST")
        val effects = groups.single()["effects"] as List<Map<String, Any?>>
        assertThat(effects.map { it["metric"] }).containsExactly("HRV", "RESTING_HR", "SLEEP_SCORE", "SLEEP_DURATION", "BODY_BATTERY_AT_WAKE")
        assertThat((effects[0]["delta"] as Number).toDouble()).isEqualTo(20.0)
        assertThat(effects[0]["sameDirection"]).isEqualTo(6)
        assertThat(effects[4]["delta"]).isNull()
        assertThat(effects[4]["sameDirection"]).isNull()
        @Suppress("UNCHECKED_CAST")
        val sessions = yoga["sessions"] as List<Map<String, Any?>>
        assertThat(sessions.map { it["id"] }).containsExactly(105, 104, 103, 102, 101, 100)
        assertThat(sessions.first()["startTimeLocal"]).isEqualTo("2026-11-16T18:00:00")
        assertThat(sessions.first()["group"]).isNull()

        val running = card(body, "$.cards", "TYPE:running")
        assertThat(running["status"]).isEqualTo("NOT_ENOUGH_DATA")
        assertThat(running["sampleSize"]).isEqualTo(3)
        assertThat(running["headline"]).isNull()
        assertThat(running["strength"]).isNull()
    }

    @Test
    fun `the dashboard for today carries the same OK card in insights, a past date has null`() {
        val insights = get("/api/insights")
        val today = get("/api/dashboard")

        assertThat(card(today, "$.insights", "TYPE:yoga")).isEqualTo(card(insights, "$.cards", "TYPE:yoga"))
        // RECOVERY:yoga is OK but SMALL, so it is not in the strip; running is NOT_ENOUGH_DATA.
        assertThat(JsonPath.read<List<Map<String, Any?>>>(today, "$.insights").map { it["id"] }).containsExactly("TYPE:yoga")

        val past = get("/api/dashboard?date=2026-11-19")
        assertThat(JsonPath.read<Map<String, Any?>>(past, "$")).containsKey("insights")
        assertThat(JsonPath.read<Any?>(past, "$.insights")).isNull()
    }
}
