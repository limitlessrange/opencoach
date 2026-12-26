package dev.opencoach.app.sync

import dev.opencoach.app.support.testUser
import com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching
import com.jayway.jsonpath.JsonPath
import dev.opencoach.app.support.FILE_PATH_PATTERN
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.OwnerScopeExtension
import dev.opencoach.app.support.TestDatabase
import org.junit.jupiter.api.extension.ExtendWith
import dev.opencoach.app.support.SYNTHETIC_KEPT
import dev.opencoach.app.support.SYNTHETIC_ROUTE
import dev.opencoach.app.support.activityZip
import dev.opencoach.app.support.fitFile
import dev.opencoach.app.support.gpsFitFile
import dev.opencoach.app.support.loopbackUrl
import dev.opencoach.app.support.loopbackWireMock
import dev.opencoach.app.support.stubActivityFile
import dev.opencoach.app.support.stubFixtures
import dev.opencoach.app.support.stubToken
import dev.opencoach.core.sync.SyncOutcome
import dev.opencoach.core.sync.SyncService
import dev.opencoach.core.sync.SyncTrigger
import dev.opencoach.garmin.ApiKeySupplier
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
    fun `a new FIT with positions stores the route without its first and last 200 m and the API serves metres only`() {
        wiremock.stubActivityFile(activityZip(gpsFitFile()))

        runSync()

        ids().forEach { id ->
            assertThat(status(id)).isEqualTo("DONE")
            assertThat(jdbc.queryForObject("SELECT count(*) FROM activity_route_point WHERE activity_id = ?", Int::class.java, id))
                .describedAs("150 records of 625.8 m, the ones from 201.6 m to 424.2 m stay").isEqualTo(SYNTHETIC_KEPT)
            assertThat(jdbc.queryForObject("SELECT route_trimmed FROM activity WHERE activity_id = ?", Boolean::class.java, id)).isTrue()
            val door = SYNTHETIC_ROUTE.first().lat
            val end = SYNTHETIC_ROUTE.last().lat
            val metres = 111_194.9266
            assertThat(jdbc.queryForObject("SELECT min(lat) FROM activity_route_point WHERE activity_id = ?", Double::class.java, id)!!)
                .describedAs("nothing within 200 m of where the workout began").isGreaterThanOrEqualTo(door + 200 / metres)
            assertThat(jdbc.queryForObject("SELECT max(lat) FROM activity_route_point WHERE activity_id = ?", Double::class.java, id)!!)
                .describedAs("nothing within 200 m of where it ended").isLessThanOrEqualTo(end - 200 / metres)
        }
        val id = ids().first()
        val body = mvc.get("/api/workouts/$id").andExpect {
            status { isOk() }
            jsonPath("$.workout.hasRoute") { value(true) }
            jsonPath("$.route.pointCount") { value(SYNTHETIC_KEPT) }
            jsonPath("$.route.points[0].bpm") { value(100) }
            jsonPath("$.route.points[2].bpm") { value(null) }
        }.andReturn().response.contentAsString

        // 53 hops of 4.2 m due north, nothing east or west; and no coordinate at all.
        assertThat(JsonPath.read<Double>(body, "$.route.widthMeters")).isBetween(0.0, 0.5)
        assertThat(JsonPath.read<Double>(body, "$.route.heightMeters")).isBetween(222.0, 223.2)
        assertThat(body).doesNotContain("\"lat\"", "\"lon\"")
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
        mvc.get("/api/workouts/$second").andExpect { jsonPath("$.route.pointCount") { value(SYNTHETIC_KEPT) } }
        assertThat(jdbc.queryForObject("SELECT min(lat) FROM activity_route_point WHERE activity_id = ?", Double::class.java, second)!!)
            .describedAs("the backfill cuts the first 200 m too").isGreaterThanOrEqualTo(SYNTHETIC_ROUTE.first().lat + 200 / 111_194.9266)
        mvc.get("/api/workouts/$first").andExpect { jsonPath("$.route") { value(null) } }

        runSync() // idempotent: nothing pending, nothing changes
        assertThat(listOf(status(first), status(second))).containsExactly("FAILED", "DONE")
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity_route_point", Int::class.java)).isEqualTo(SYNTHETIC_KEPT)
    }

    @Test
    fun `a workout of under 400 m has no route through a real sync, and a route near the door is none either`() {
        wiremock.stubActivityFile(activityZip(gpsFitFile(records = SYNTHETIC_ROUTE.take(90)))) // 373.8 m

        runSync()

        ids().forEach { id -> assertThat(status(id)).isEqualTo("NONE") }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity_route_point", Int::class.java)).isZero()
        mvc.get("/api/workouts/${ids().first()}").andExpect { jsonPath("$.workout.hasRoute") { value(false) } }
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
