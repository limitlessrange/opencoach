package dev.garmincoach.app.sync

import dev.garmincoach.app.support.testUser
import com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching
import com.jayway.jsonpath.JsonPath
import dev.garmincoach.app.support.FILE_PATH_PATTERN
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.OwnerScopeExtension
import dev.garmincoach.app.support.TestDatabase
import org.junit.jupiter.api.extension.ExtendWith
import dev.garmincoach.app.support.SYNTHETIC_ROUTE
import dev.garmincoach.app.support.activityZip
import dev.garmincoach.app.support.fitFile
import dev.garmincoach.app.support.gpsFitFile
import dev.garmincoach.app.support.loopbackUrl
import dev.garmincoach.app.support.loopbackWireMock
import dev.garmincoach.app.support.stubActivityFile
import dev.garmincoach.app.support.stubFixtures
import dev.garmincoach.app.support.stubToken
import dev.garmincoach.core.sync.SyncOutcome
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
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

private val TABLES = listOf(
    "daily_summary", "sleep", "hrv", "body_battery", "stress", "vo2_max", "daily_heart_rate", "fitness_age",
    "heart_rate_zones", "activity", "activity_file", "activity_heart_rate_sample", "activity_route_point", "sync_state",
    "sync_run", "daily_progress",
)

/**
 * ADR 0009 section 6 end to end on Postgres + WireMock: V7 applies, the enricher stores the route with a new FIT file,
 * the backfill re-decodes stored files without any Garmin call, and the API serves relative metres only.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.backfill-days=10",
        "garmincoach.sync.per-day-backfill-days=2",
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.sync.max-route-decodes-per-run=1",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.garmin.min-request-interval=0ms",
        "garmincoach.garmin.initial-backoff=1ms",
    ],
)
@AutoConfigureMockMvc
@ExtendWith(OwnerScopeExtension::class)
@Import(PostgresTestContainer::class, RouteEndToEndTest.TestConfig::class)
class RouteEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestConfig {
        @Bean
        @Primary
        fun testApiKeySupplier(): ApiKeySupplier = ApiKeySupplier { "test-api-key" }

        @Bean
        @Primary
        fun fixedClock(): Clock = Clock.fixed(Instant.parse("2026-11-17T12:00:30Z"), ZoneOffset.UTC)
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
        jdbc.execute("TRUNCATE ${TABLES.joinToString()} RESTART IDENTITY CASCADE")
    }

    private fun runSync() = (syncService.run(testUser(), SyncTrigger.MANUAL) as SyncOutcome.Completed).run
    private fun ids() = jdbc.queryForList("SELECT activity_id FROM activity ORDER BY activity_id", Long::class.javaObjectType).map { checkNotNull(it) }
    private fun status(id: Long): String = checkNotNull(jdbc.queryForObject("SELECT route_status FROM activity WHERE activity_id = ?", String::class.java, id))
    private fun fileDownloads() = wiremock.findAll(getRequestedFor(urlPathMatching(FILE_PATH_PATTERN))).size

    @Test
    fun `a new FIT with positions stores the route with the file and the API serves metres only`() {
        wiremock.stubActivityFile(activityZip(gpsFitFile()))

        runSync()

        ids().forEach { id ->
            assertThat(status(id)).isEqualTo("DONE")
            assertThat(jdbc.queryForObject("SELECT count(*) FROM activity_route_point WHERE activity_id = ?", Int::class.java, id))
                .isEqualTo(SYNTHETIC_ROUTE.size)
        }
        val id = ids().first()
        val body = mvc.get("/api/workouts/$id").andExpect {
            status { isOk() }
            jsonPath("$.workout.hasRoute") { value(true) }
            jsonPath("$.route.pointCount") { value(SYNTHETIC_ROUTE.size) }
            jsonPath("$.route.points[0].bpm") { value(100) }
            jsonPath("$.route.points[2].bpm") { value(null) }
        }.andReturn().response.contentAsString

        // 0.002 deg of longitude at lat 10.0005 is ~219.0 m, 0.001 deg of latitude ~111.2 m.
        assertThat(JsonPath.read<Double>(body, "$.route.widthMeters")).isBetween(218.0, 220.0)
        assertThat(JsonPath.read<Double>(body, "$.route.heightMeters")).isBetween(111.0, 111.5)
        assertThat(body).doesNotContain("\"lat\"", "\"lon\"", "10.001", "20.002", "10.0005")
        val list = mvc.get("/api/workouts").andReturn().response.contentAsString
        assertThat(JsonPath.read<List<Boolean>>(list, "$.workouts[*].hasRoute")).containsOnly(true)
        assertThat(list).doesNotContain("\"lat\"", "\"lon\"")
    }

    @Test
    fun `a new FIT without positions is NONE, route is null and hasRoute false`() {
        wiremock.stubActivityFile(activityZip(fitFile()))

        runSync()

        val id = ids().first()
        assertThat(status(id)).isEqualTo("NONE")
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity_route_point", Int::class.java)).isZero()
        mvc.get("/api/workouts/$id").andExpect {
            status { isOk() }
            jsonPath("$.route") { value(null) }
            jsonPath("$.workout.hasRoute") { value(false) }
        }
    }

    @Test
    fun `the backfill re-decodes stored files at the per-run cap without a Garmin call, FAILED is final`() {
        wiremock.stubActivityFile(activityZip(fitFile())) // both files stored, no GPS: NONE
        runSync()
        val (first, second) = ids()
        assertThat(ids().map(::status)).containsOnly("NONE")
        // Simulate history: both routes pending again, the newer file now carries positions, the older is corrupt.
        jdbc.update("UPDATE activity SET route_status = 'PENDING'")
        jdbc.update("UPDATE activity_file SET fit = ? WHERE activity_id = ?", gpsFitFile(), second)
        jdbc.update("UPDATE activity_file SET fit = ? WHERE activity_id = ?", "not a fit file".toByteArray(), first)
        wiremock.resetRequests()

        runSync() // cap is 1: one of them is decoded, the other waits
        assertThat(ids().count { status(it) == "PENDING" }).describedAs("one route decoded, one waiting").isEqualTo(1)
        runSync()

        assertThat(listOf(status(first), status(second))).containsExactly("FAILED", "DONE")
        assertThat(fileDownloads()).describedAs("backfill must not download files").isZero()
        mvc.get("/api/workouts/$second").andExpect { jsonPath("$.route.pointCount") { value(SYNTHETIC_ROUTE.size) } }
        mvc.get("/api/workouts/$first").andExpect { jsonPath("$.route") { value(null) } }

        runSync() // idempotent: nothing pending, nothing changes
        assertThat(listOf(status(first), status(second))).containsExactly("FAILED", "DONE")
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity_route_point", Int::class.java)).isEqualTo(SYNTHETIC_ROUTE.size)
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
