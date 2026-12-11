package dev.garmincoach.app.history

import dev.garmincoach.app.support.testUser
import com.jayway.jsonpath.JsonPath
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.OwnerScopeExtension
import org.junit.jupiter.api.extension.ExtendWith
import dev.garmincoach.core.sync.SyncOutcome
import dev.garmincoach.core.sync.SyncRunStatus
import dev.garmincoach.core.sync.SyncService
import dev.garmincoach.core.sync.SyncTrigger
import dev.garmincoach.garmin.ApiKeySupplier
import dev.garmincoach.stub.StubServer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

private val NOW: Instant = Instant.parse("2026-11-22T10:00:00Z")
private val TODAY: LocalDate = LocalDate.of(2026, 11, 22)
private val clock: Clock = Clock.fixed(NOW, ZoneOffset.UTC)

/** The default stub seed of `garmin-stub/Main.kt` (what `docker compose --profile stub` serves). */
private const val STUB_SEED = 20_260_101L

/** Stub window: about 130 days ending today (`Scenarios.WINDOW_DAYS`). */
private const val STUB_DAYS = 130L

private val stub: StubServer = StubServer(STUB_SEED, ZoneOffset.UTC, clock, "127.0.0.1", 0).start()

/**
 * ADR 0013 end to end on a stub-synced Postgres: `GET /api/history?days=365` reports, per date, exactly what
 * `GET /api/dashboard?date=` reports, and its `bands` are `GET /api/home` `ranges`.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.backfill-days=$STUB_DAYS",
        "garmincoach.sync.per-day-backfill-days=$STUB_DAYS",
        "garmincoach.sync.max-activity-enrichments-per-run=1000",
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.garmin.min-request-interval=0ms",
        "garmincoach.garmin.initial-backoff=1ms",
    ],
)
@AutoConfigureMockMvc
@ExtendWith(OwnerScopeExtension::class)
@Import(PostgresTestContainer::class, HistoryEndToEndTest.Wiring::class)
class HistoryEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class Wiring {
        @Bean @Primary fun testApiKeySupplier(): ApiKeySupplier = ApiKeySupplier { "stub-key" }
        @Bean @Primary fun testClock(): Clock = clock
    }

    companion object {
        @JvmStatic
        @DynamicPropertySource
        fun garmin(registry: DynamicPropertyRegistry) {
            registry.add("garmincoach.garmin.base-url") { "http://127.0.0.1:${stub.port}" }
        }

        @JvmStatic
        @AfterAll
        fun stopStub() = stub.close()
    }

    @Autowired lateinit var sync: SyncService
    @Autowired lateinit var mvc: MockMvc

    private fun get(path: String): String =
        mvc.get(path).andExpect { status { isOk() } }.andReturn().response.contentAsString

    @Test
    fun `a year of history equals the dashboard of every date and today's home ranges`() {
        val run = (sync.run(testUser(), SyncTrigger.MANUAL) as SyncOutcome.Completed).run
        assertThat(run.status).describedAs("sync error: ${run.error}").isEqualTo(SyncRunStatus.SUCCEEDED)

        val history = get("/api/history?days=365")
        assertThat(JsonPath.read<String>(history, "$.from")).isEqualTo(TODAY.minusDays(364).toString())
        assertThat(JsonPath.read<String>(history, "$.to")).isEqualTo(TODAY.toString())
        val days = JsonPath.read<List<Map<String, Any?>>>(history, "$.days")
        assertThat(days).hasSize(365)
        assertThat(days.map { it["date"] }).containsExactlyElementsOf((364L downTo 0L).map { TODAY.minusDays(it).toString() })

        // Before the stub window: no data at all, every value null.
        val before = days.filter { LocalDate.parse(it["date"] as String).isBefore(TODAY.minusDays(STUB_DAYS + 30)) }
        assertThat(before).isNotEmpty.allSatisfy { day ->
            assertThat(day).containsEntry("readinessStatus", "INSUFFICIENT_DATA")
            assertThat(day.filterKeys { it !in setOf("date", "readinessStatus") }.values).containsOnlyNulls()
        }

        // Inside the window: every date equals its own dashboard (same rounding).
        val inWindow = days.filter { !LocalDate.parse(it["date"] as String).isBefore(TODAY.minusDays(STUB_DAYS - 1)) }
        assertThat(inWindow).hasSize(STUB_DAYS.toInt())
        for (day in inWindow) {
            val dash = get("/api/dashboard?date=${day["date"]}")
            val expected = mapOf(
                "date" to day["date"],
                "readinessScore" to JsonPath.read<Any?>(dash, "$.readiness.score"),
                "readinessBand" to JsonPath.read<Any?>(dash, "$.readiness.band"),
                "readinessStatus" to JsonPath.read<Any?>(dash, "$.readiness.status"),
                "sleepScore" to JsonPath.read<Any?>(dash, "$.sleep.score.value"),
                "sleepSeconds" to JsonPath.read<Any?>(dash, "$.sleep.duration.value"),
                "hrv" to JsonPath.read<Any?>(dash, "$.hrv.lastNight.value"),
                "restingHr" to JsonPath.read<Any?>(dash, "$.restingHeartRate.value"),
                "bodyBatteryAtWake" to JsonPath.read<Any?>(dash, "$.bodyBattery.atWake.value"),
                "loadRatio" to JsonPath.read<Any?>(dash, "$.load.ratio"),
            )
            assertThat(day).describedAs(day["date"].toString()).isEqualTo(expected)
        }
        // The stub is not empty here: scores, ratios and OK readiness appear.
        assertThat(inWindow).anyMatch { it["readinessStatus"] == "OK" && it["readinessScore"] != null }
        assertThat(inWindow).anyMatch { it["loadRatio"] != null && it["hrv"] != null && it["bodyBatteryAtWake"] != null }

        // bands = /api/home ranges, keyed and in factor order.
        val ranges = JsonPath.read<List<Map<String, Any?>>>(get("/api/home"), "$.ranges")
        val bands = JsonPath.read<Map<String, Map<String, Any?>>>(history, "$.bands")
        assertThat(bands.keys).containsExactly("SLEEP", "HRV", "RESTING_HR", "BODY_BATTERY", "LOAD")
        assertThat(bands).isEqualTo(ranges.associate { r -> r["key"] to r.filterKeys { it != "key" } })
    }

    @Test
    fun `a bad days value is a 400 problem`() {
        mvc.get("/api/history?days=30").andExpect {
            status { isBadRequest() }
            content { contentTypeCompatibleWith("application/problem+json") }
            jsonPath("$.code") { value("INVALID_PARAMETER") }
        }
    }
}
