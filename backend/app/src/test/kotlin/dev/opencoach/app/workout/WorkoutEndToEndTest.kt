package dev.opencoach.app.workout

import dev.opencoach.app.support.testUser
import com.jayway.jsonpath.JsonPath
import dev.opencoach.app.persistence.JdbcActivityRepository
import dev.opencoach.app.persistence.JdbcWellnessRepository
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.OwnerScopeExtension
import dev.opencoach.app.support.TestDatabase
import org.junit.jupiter.api.extension.ExtendWith
import dev.opencoach.app.support.activityDetail
import dev.opencoach.app.support.activityFile
import dev.opencoach.app.support.activitySummary
import dev.opencoach.app.support.dailySummary
import dev.opencoach.app.support.hrvRecord
import dev.opencoach.app.support.loopbackUrl
import dev.opencoach.app.support.loopbackWireMock
import dev.opencoach.app.support.rawJson
import dev.opencoach.app.support.sleepRecord
import dev.opencoach.core.model.HeartRateZones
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
import org.springframework.test.web.servlet.ResultActionsDsl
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

private val SUMMARY_KEYS = setOf(
    "id", "name", "typeKey", "startTime", "startTimeLocal", "durationSeconds", "distanceMeters", "averageHeartRate",
    "maxHeartRate", "aerobicTrainingEffect", "anaerobicTrainingEffect", "trainingEffectLabel", "trainingLoad", "hasHeartRate", "hasRoute",
)
private val METRIC_KEYS = setOf("value", "unit", "baseline7d", "baseline28d", "deltaVs7d", "last7Days")
private val MORNING_KEYS = setOf(
    "index", "date", "status", "readiness", "sleepScore", "sleepDuration", "hrv", "hrvBand", "restingHeartRate",
    "bodyBatteryAtWake", "overlaps",
)
private val OVERLAP_KEYS = setOf("id", "typeKey", "name", "startTime", "startTimeLocal")
private val SESSION_KEYS = setOf(
    "id", "startTimeLocal", "current", "durationSeconds", "averageHeartRate", "maxHeartRate", "timeInZoneSeconds",
    "aerobicTrainingEffect", "anaerobicTrainingEffect", "trainingLoad", "nextMorning",
)
private val TYPICAL_KEYS = setOf(
    "durationSeconds", "averageHeartRate", "maxHeartRate", "aerobicTrainingEffect", "anaerobicTrainingEffect",
    "trainingLoad", "nextMorningReadinessScore",
)

/**
 * ADR 0007 section 3 end to end: rows seeded through the repositories into Postgres, then the three HTTP surfaces.
 *
 * Seeded world (UTC, sleep ends at 06:30Z of their wake date, sleep/hrv/daily rows for 2026-11-10..11-20):
 *  basketball 91..94 (11-02, 11-05, 11-08, 11-12 at 18:00), 100 (11-18 18:00, 90 min, HR + detail), 200 (11-19 20:00, 60 min)
 *  yoga 102 (11-19 01:00), 201 (11-20 08:00); strength_training 101 (11-19 07:00); no type: 400 (11-13 09:00)
 *  running 301, 302, 303 share 11-10 08:00; 304 is 11-09 08:00.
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
@Import(PostgresTestContainer::class, WorkoutEndToEndTest.TestConfig::class)
class WorkoutEndToEndTest {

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

    @BeforeEach
    fun seed() {
        jdbc.execute("TRUNCATE ${TABLES.joinToString()} RESTART IDENTITY CASCADE")
        val days = generateSequence(LocalDate.of(2026, 11, 10)) { it.plusDays(1) }.takeWhile { it <= LocalDate.of(2026, 11, 20) }.toList()
        wellness.upsertSleep(testUser(), days.map { d -> sleepRecord(d).copy(sleepEnd = d.atTime(6, 30).toInstant(ZoneOffset.UTC)) })
        wellness.upsertHrv(testUser(), days.map { hrvRecord(it) })
        wellness.upsertDailySummaries(testUser(), days.map { dailySummary(it) })
        wellness.upsertHeartRateZones(testUser(), listOf(HeartRateZones("DEFAULT", null, null, null, listOf(98, 118, 137, 157, 176), rawJson("sport" to "DEFAULT"))))

        listOf(
            workout(91, "2026-11-02T18:00:00Z", "basketball", avgHr = 130.0),
            workout(92, "2026-11-05T18:00:00Z", "basketball", avgHr = 140.0),
            workout(93, "2026-11-08T18:00:00Z", "basketball", avgHr = 150.0),
            workout(94, "2026-11-12T18:00:00Z", "basketball", avgHr = 160.0),
            workout(100, "2026-11-18T18:00:00Z", "basketball", duration = 5400.0, avgHr = 142.0).copy(distanceMeters = null),
            workout(200, "2026-11-19T20:00:00Z", "basketball"),
            workout(102, "2026-11-19T01:00:00Z", "yoga"),
            workout(201, "2026-11-20T08:00:00Z", "yoga"),
            workout(101, "2026-11-19T07:00:00Z", "strength_training"),
            workout(400, "2026-11-13T09:00:00Z", null),
            workout(301, "2026-11-10T08:00:00Z", "running"),
            workout(302, "2026-11-10T08:00:00Z", "running"),
            workout(303, "2026-11-10T08:00:00Z", "running"),
            workout(304, "2026-11-09T08:00:00Z", "running"),
        ).forEach { activities.upsertSummaries(testUser(), listOf(it)) }
        activities.saveDetail(testUser(), activityDetail(100))
        activities.saveFile(testUser(), activityFile(100, 100, 120, 140, start = Instant.parse("2026-11-18T18:00:00Z")))
    }

    private fun workout(id: Long, start: String, type: String?, duration: Double = 3600.0, avgHr: Double = 140.0) =
        Instant.parse(start).let { at ->
            activitySummary(id, at, "Workout $id", avgHr).copy(
                typeKey = type, durationSeconds = duration, startTimeLocal = LocalDateTime.ofInstant(at, ZoneOffset.UTC),
            )
        }

    private fun ResultActionsDsl.body(): String = andReturn().response.contentAsString

    private fun keys(body: String, path: String): Set<String> =
        JsonPath.read<Map<String, Any?>>(body, path).keys

    private fun ResultActionsDsl.problem(status: Int, code: String) = andExpect {
        status { isEqualTo(status) }
        content { contentTypeCompatibleWith("application/problem+json") }
        jsonPath("$.code") { value(code) }
        jsonPath("$.status") { value(status) }
    }

    // --- GET /api/workouts ---------------------------------------------------------------------------------------

    @Test
    fun `the list has the summary shape newest first, no cursor when all fit, and all-time type counts`() {
        val body = mvc.get("/api/workouts").andExpect {
            status { isOk() }
            jsonPath("$.workouts.length()") { value(14) }
            jsonPath("$.workouts[0].id") { value(201) }
            jsonPath("$.nextBefore") { value(null) }
            jsonPath("$.types.length()") { value(4) }
            jsonPath("$.types[0].typeKey") { value("basketball") }
            jsonPath("$.types[0].count") { value(6) }
            jsonPath("$.types[1].typeKey") { value("running") }
            jsonPath("$.types[1].count") { value(4) }
            jsonPath("$.types[2].typeKey") { value("yoga") }
            jsonPath("$.types[2].count") { value(2) }
            jsonPath("$.types[3].typeKey") { value("strength_training") }
            jsonPath("$.types[3].count") { value(1) }
            // workout 100 (index 4) with every summary field
            jsonPath("$.workouts[4].id") { value(100) }
            jsonPath("$.workouts[4].name") { value("Workout 100") }
            jsonPath("$.workouts[4].typeKey") { value("basketball") }
            jsonPath("$.workouts[4].startTime") { value("2026-11-18T18:00:00Z") }
            jsonPath("$.workouts[4].startTimeLocal") { value("2026-11-18T18:00:00") }
            jsonPath("$.workouts[4].durationSeconds") { value(5400) }
            jsonPath("$.workouts[4].distanceMeters") { value(null) }
            jsonPath("$.workouts[4].averageHeartRate") { value(142) }
            jsonPath("$.workouts[4].maxHeartRate") { value(170) }
            jsonPath("$.workouts[4].aerobicTrainingEffect") { value(3.2) }
            jsonPath("$.workouts[4].anaerobicTrainingEffect") { value(0.5) }
            jsonPath("$.workouts[4].trainingEffectLabel") { value("TEMPO") }
            jsonPath("$.workouts[4].trainingLoad") { value(90.0) }
            jsonPath("$.workouts[4].hasHeartRate") { value(true) }
            // no-type workout is listed unfiltered, with explicit nulls; no HR series
            jsonPath("$.workouts[5].id") { value(400) }
            jsonPath("$.workouts[5].typeKey") { value(null) }
            jsonPath("$.workouts[5].trainingEffectLabel") { value(null) }
            jsonPath("$.workouts[5].hasHeartRate") { value(false) }
        }.body()

        assertThat(keys(body, "$.workouts[4]")).isEqualTo(SUMMARY_KEYS)
        assertThat(keys(body, "$")).isEqualTo(setOf("workouts", "nextBefore", "types"))
        assertThat(keys(body, "$.types[0]")).isEqualTo(setOf("typeKey", "count"))
    }

    @Test
    fun `an empty type parameter means no filter`() {
        val all = mvc.get("/api/workouts").body()
        val empty = mvc.get("/api/workouts?type=").body()
        assertThat(empty).isEqualTo(all)
    }

    @Test
    fun `an unknown type is an empty list with 200 and the types still count all time`() {
        mvc.get("/api/workouts?type=curling").andExpect {
            status { isOk() }
            jsonPath("$.workouts.length()") { value(0) }
            jsonPath("$.nextBefore") { value(null) }
            jsonPath("$.types.length()") { value(4) }
        }
    }

    @Test
    fun `cursor paging never skips or repeats rows that share a start time across the page boundary`() {
        // unfiltered newest first: 201 200 101 102 100 400 94 303 | 302 | 301 304 93 92 91; page 1 of 9 ends on 302
        val first = mvc.get("/api/workouts?limit=9").andExpect {
            status { isOk() }
            jsonPath("$.workouts.length()") { value(9) }
            jsonPath("$.workouts[7].id") { value(303) }
            jsonPath("$.workouts[8].id") { value(302) }
            jsonPath("$.nextBefore") { value("2026-11-10T08:00:00Z_302") }
        }.body()
        val cursor = JsonPath.read<String>(first, "$.nextBefore")

        mvc.get("/api/workouts") {
            param("limit", "9")
            param("before", cursor)
        }.andExpect {
            status { isOk() }
            jsonPath("$.workouts.length()") { value(5) }
            jsonPath("$.workouts[0].id") { value(301) }
            jsonPath("$.workouts[1].id") { value(304) }
            jsonPath("$.workouts[2].id") { value(93) }
            jsonPath("$.workouts[3].id") { value(92) }
            jsonPath("$.workouts[4].id") { value(91) }
            jsonPath("$.nextBefore") { value(null) }
        }
    }

    @Test
    fun `paging a filtered type through a tie reaches every row once`() {
        mvc.get("/api/workouts?type=running&limit=2").andExpect {
            status { isOk() }
            jsonPath("$.workouts[0].id") { value(303) }
            jsonPath("$.workouts[1].id") { value(302) }
            jsonPath("$.nextBefore") { value("2026-11-10T08:00:00Z_302") }
        }
        mvc.get("/api/workouts") {
            param("type", "running")
            param("limit", "2")
            param("before", "2026-11-10T08:00:00Z_302")
        }.andExpect {
            status { isOk() }
            jsonPath("$.workouts.length()") { value(2) }
            jsonPath("$.workouts[0].id") { value(301) }
            jsonPath("$.workouts[1].id") { value(304) }
            jsonPath("$.nextBefore") { value(null) }
        }
    }

    @Test
    fun `a bare ISO instant is still accepted as before and is exclusive`() {
        mvc.get("/api/workouts?before=2026-11-10T08:00:00Z&limit=1").andExpect {
            status { isOk() }
            jsonPath("$.workouts[0].id") { value(304) }
            jsonPath("$.nextBefore") { value("2026-11-09T08:00:00Z_304") }
        }
    }

    @Test
    fun `malformed before or limit is 400 INVALID_PARAMETER`() {
        listOf(
            "before=yesterday", "before=2026-11-10T08:00:00Z_x", "before=2026-11-10T08:00:00Z_1_2", "before=",
            "before=%2B10000-01-01T00:00:00Z", "before=%2B10000-01-01T00:00:00Z_5", "before=-0001-01-01T00:00:00Z_5",
            "limit=0", "limit=101", "limit=-1", "limit=abc", "limit=",
        ).forEach { query -> mvc.get("/api/workouts?$query").problem(400, "INVALID_PARAMETER") }
        listOf("+10000-01-01T00:00:00Z", "+1000000000-12-31T23:59:59.999999999Z", "-1000000000-01-01T00:00:00Z")
            .forEach { before -> mvc.get("/api/workouts") { param("before", before) }.problem(400, "INVALID_PARAMETER") }
    }

    // --- GET /api/workouts/{id} ----------------------------------------------------------------------------------

    @Test
    fun `detail has every section of the contract with the right nullability and two OK mornings with overlaps`() {
        val body = mvc.get("/api/workouts/100").andExpect {
            status { isOk() }
            jsonPath("$.workout.id") { value(100) }
            jsonPath("$.workout.startTime") { value("2026-11-18T18:00:00Z") }
            jsonPath("$.workout.endTime") { value("2026-11-18T19:30:00Z") }
            jsonPath("$.workout.calories") { value(400) }
            jsonPath("$.workout.bodyBatteryDifference") { value(-12) }
            jsonPath("$.workout.distanceMeters") { value(null) }
            jsonPath("$.workout.trainingEffectLabel") { value("TEMPO") }

            jsonPath("$.heartRate.sampleCount") { value(3) }
            jsonPath("$.heartRate.points.length()") { value(3) }
            jsonPath("$.heartRate.points[0].t") { value(0) }
            jsonPath("$.heartRate.points[0].bpm") { value(100) }
            jsonPath("$.heartRate.points[2].t") { value(2) }
            jsonPath("$.heartRate.points[2].bpm") { value(140) }
            jsonPath("$.heartRate.zones.sport") { value("DEFAULT") }
            jsonPath("$.heartRate.zones.floors[0]") { value(98) }
            jsonPath("$.heartRate.zones.floors[4]") { value(176) }
            jsonPath("$.heartRate.timeInZoneSeconds[0]") { value(60) }
            jsonPath("$.heartRate.timeInZoneSeconds[2]") { value(null) }
            jsonPath("$.heartRate.timeInZoneSeconds[3]") { value(300) }

            jsonPath("$.recovery.garminRecoveryHeartRate") { value(30) }
            jsonPath("$.recovery.drop60s") { value(null) }
            jsonPath("$.recovery.drop120s") { value(null) }

            jsonPath("$.response.window.start") { value("2026-11-18T19:30:00Z") }
            jsonPath("$.response.window.end") { value("2026-11-20T06:30:00Z") }
            jsonPath("$.response.before.date") { value("2026-11-18") }
            jsonPath("$.response.mornings.length()") { value(2) }
            jsonPath("$.response.mornings[0].index") { value(1) }
            jsonPath("$.response.mornings[0].date") { value("2026-11-19") }
            jsonPath("$.response.mornings[0].status") { value("OK") }
            jsonPath("$.response.mornings[0].sleepScore.value") { value(80) }
            jsonPath("$.response.mornings[0].sleepScore.unit") { exists() }
            jsonPath("$.response.mornings[0].hrv.value") { value(55) }
            jsonPath("$.response.mornings[0].hrvBand.lowUpper") { value(40) }
            jsonPath("$.response.mornings[0].hrvBand.balancedLow") { value(42) }
            jsonPath("$.response.mornings[0].hrvBand.balancedUpper") { value(60) }
            jsonPath("$.response.mornings[0].restingHeartRate.value") { value(50) }
            // yoga 102 starts 01:00 on 11-19, before wake(11-19) = 06:30
            jsonPath("$.response.mornings[0].overlaps.length()") { value(1) }
            jsonPath("$.response.mornings[0].overlaps[0].id") { value(102) }
            jsonPath("$.response.mornings[0].overlaps[0].typeKey") { value("yoga") }
            jsonPath("$.response.mornings[0].overlaps[0].name") { value("Workout 102") }
            jsonPath("$.response.mornings[0].overlaps[0].startTime") { value("2026-11-19T01:00:00Z") }
            jsonPath("$.response.mornings[0].overlaps[0].startTimeLocal") { value("2026-11-19T01:00:00") }
            jsonPath("$.response.mornings[1].index") { value(2) }
            jsonPath("$.response.mornings[1].date") { value("2026-11-20") }
            jsonPath("$.response.mornings[1].status") { value("OK") }
            // strength 101 (07:00) and basketball 200 (20:00) start in [wake(11-19), wake(11-20)); 201 (11-20 08:00) is outside
            jsonPath("$.response.mornings[1].overlaps.length()") { value(2) }
            jsonPath("$.response.mornings[1].overlaps[0].id") { value(101) }
            jsonPath("$.response.mornings[1].overlaps[1].id") { value(200) }
        }.body()

        // ADR 0031 section 6: the detail gained `feel` (null here: no feel stored).
        assertThat(keys(body, "$")).isEqualTo(setOf("workout", "heartRate", "recovery", "response", "comparison", "route", "feel"))
        assertThat(keys(body, "$.workout")).isEqualTo(SUMMARY_KEYS + setOf("endTime", "calories", "bodyBatteryDifference"))
        assertThat(keys(body, "$.heartRate")).isEqualTo(setOf("points", "sampleCount", "zones", "timeInZoneSeconds"))
        assertThat(keys(body, "$.heartRate.zones")).isEqualTo(setOf("sport", "floors"))
        assertThat(keys(body, "$.recovery")).isEqualTo(setOf("garminRecoveryHeartRate", "drop60s", "drop120s"))
        assertThat(keys(body, "$.response")).isEqualTo(setOf("window", "before", "mornings"))
        assertThat(keys(body, "$.response.before")).isEqualTo(setOf("date", "readiness"))
        assertThat(keys(body, "$.response.before.readiness")).isEqualTo(setOf("status", "score", "band"))
        assertThat(keys(body, "$.response.window")).isEqualTo(setOf("start", "end"))
        assertThat(keys(body, "$.response.mornings[0]")).isEqualTo(MORNING_KEYS)
        assertThat(keys(body, "$.response.mornings[1]")).isEqualTo(MORNING_KEYS)
        assertThat(keys(body, "$.response.mornings[0].sleepScore")).isEqualTo(METRIC_KEYS)
        assertThat(keys(body, "$.response.mornings[0].bodyBatteryAtWake")).isEqualTo(METRIC_KEYS)
        assertThat(keys(body, "$.response.mornings[0].readiness")).isEqualTo(setOf("status", "score", "band"))
        assertThat(keys(body, "$.response.mornings[0].hrvBand")).isEqualTo(setOf("lowUpper", "balancedLow", "balancedUpper"))
        assertThat(keys(body, "$.response.mornings[0].overlaps[0]")).isEqualTo(OVERLAP_KEYS)
        // Every seeded day is the same good day (sleep 80, HRV 55 in the balanced band, resting HR at its baseline), so all three read alike.
        for (path in listOf("$.response.before.readiness", "$.response.mornings[0].readiness", "$.response.mornings[1].readiness")) {
            assertThat(JsonPath.read<Map<String, Any?>>(body, path)).describedAs(path).isEqualTo(mapOf("status" to "OK", "score" to 92, "band" to "READY"))
        }
    }

    @Test
    fun `the heart rate of a long activity comes back reduced to 300 points, each the mean of its time bucket`() {
        // 1000 samples, one a second: the first 4 (the first bucket) ramp 100 to 103, the rest are 120.
        val bpms = IntArray(1000) { if (it < 4) 100 + it else 120 }
        activities.saveFile(testUser(), activityFile(101, *bpms, start = Instant.parse("2026-11-19T07:00:00Z")))

        mvc.get("/api/workouts/101").andExpect {
            status { isOk() }
            jsonPath("$.heartRate.sampleCount") { value(1000) }
            jsonPath("$.heartRate.points.length()") { value(300) }
            jsonPath("$.heartRate.points[0].t") { value(0) }
            jsonPath("$.heartRate.points[0].bpm") { value(102) }
            jsonPath("$.heartRate.points[1].t") { value(4) }
            jsonPath("$.heartRate.points[1].bpm") { value(120) }
            jsonPath("$.heartRate.points[299].t") { value(996) }
        }
    }

    @Test
    fun `a morning after today is NOT_YET with every value null but its overlaps filled, and no HR series is an empty list`() {
        // 200 ends 21:00 on 11-19; no sleep row ends after that, so morning 1 = 11-20 (today), morning 2 = 11-21
        val body = mvc.get("/api/workouts/200").andExpect {
            status { isOk() }
            jsonPath("$.workout.hasHeartRate") { value(false) }
            jsonPath("$.workout.endTime") { value("2026-11-19T21:00:00Z") }
            jsonPath("$.workout.bodyBatteryDifference") { value(null) }
            jsonPath("$.heartRate.points.length()") { value(0) }
            jsonPath("$.heartRate.sampleCount") { value(0) }
            jsonPath("$.recovery.garminRecoveryHeartRate") { value(null) }
            jsonPath("$.response.window.end") { value("2026-11-21T12:00:00Z") }
            jsonPath("$.response.mornings[0].date") { value("2026-11-20") }
            jsonPath("$.response.mornings[0].status") { value("OK") }
            jsonPath("$.response.mornings[0].overlaps.length()") { value(0) }
            jsonPath("$.response.mornings[1].index") { value(2) }
            jsonPath("$.response.mornings[1].date") { value("2026-11-21") }
            jsonPath("$.response.mornings[1].status") { value("NOT_YET") }
            jsonPath("$.response.mornings[1].readiness") { value(null) }
            jsonPath("$.response.mornings[1].sleepScore") { value(null) }
            jsonPath("$.response.mornings[1].sleepDuration") { value(null) }
            jsonPath("$.response.mornings[1].hrv") { value(null) }
            jsonPath("$.response.mornings[1].hrvBand") { value(null) }
            jsonPath("$.response.mornings[1].restingHeartRate") { value(null) }
            jsonPath("$.response.mornings[1].bodyBatteryAtWake") { value(null) }
            // yoga 201 (11-20 08:00) starts after wake(11-20) = 06:30 -> morning 2
            jsonPath("$.response.mornings[1].overlaps.length()") { value(1) }
            jsonPath("$.response.mornings[1].overlaps[0].id") { value(201) }
        }.body()

        assertThat(keys(body, "$.response.mornings[1]")).isEqualTo(MORNING_KEYS)
    }

    @Test
    fun `the comparison lists earlier sessions of the type oldest first with the current one flagged, and a typical mean`() {
        val body = mvc.get("/api/workouts/100").andExpect {
            status { isOk() }
            jsonPath("$.comparison.typeKey") { value("basketball") }
            jsonPath("$.comparison.sessions.length()") { value(5) }
            jsonPath("$.comparison.sessions[0].id") { value(91) }
            jsonPath("$.comparison.sessions[3].id") { value(94) }
            jsonPath("$.comparison.sessions[4].id") { value(100) }
            jsonPath("$.comparison.sessions[0].current") { value(false) }
            jsonPath("$.comparison.sessions[4].current") { value(true) }
            jsonPath("$.comparison.sessions[0].startTimeLocal") { value("2026-11-02T18:00:00") }
            jsonPath("$.comparison.sessions[0].durationSeconds") { value(3600) }
            jsonPath("$.comparison.sessions[0].averageHeartRate") { value(130) }
            jsonPath("$.comparison.sessions[4].averageHeartRate") { value(142) }
            jsonPath("$.comparison.sessions[0].timeInZoneSeconds[2]") { value(null) }
            jsonPath("$.comparison.sessions[0].nextMorning.date") { value("2026-11-03") }
            jsonPath("$.comparison.sessions[0].nextMorning.status") { value("OK") }
            jsonPath("$.comparison.sessions[4].nextMorning.date") { value("2026-11-19") }
            // mean over the four other sessions: (130 + 140 + 150 + 160) / 4, durations all 3600
            jsonPath("$.comparison.typical.averageHeartRate") { value(145.0) }
            jsonPath("$.comparison.typical.durationSeconds") { value(3600.0) }
            jsonPath("$.comparison.typical.maxHeartRate") { value(170.0) }
            jsonPath("$.comparison.typical.aerobicTrainingEffect") { value(3.2) }
            jsonPath("$.comparison.typical.trainingLoad") { value(90.0) }
        }.body()

        assertThat(keys(body, "$.comparison")).isEqualTo(setOf("typeKey", "sessions", "typical"))
        assertThat(keys(body, "$.comparison.sessions[0]")).isEqualTo(SESSION_KEYS)
        assertThat(keys(body, "$.comparison.sessions[0].nextMorning"))
            .isEqualTo(setOf("date", "status", "readinessScore", "readinessBand"))
        assertThat(keys(body, "$.comparison.typical")).isEqualTo(TYPICAL_KEYS)
    }

    @Test
    fun `a workout without a type compares only with itself and has no typical`() {
        mvc.get("/api/workouts/400").andExpect {
            status { isOk() }
            jsonPath("$.workout.typeKey") { value(null) }
            jsonPath("$.comparison.typeKey") { value(null) }
            jsonPath("$.comparison.sessions.length()") { value(1) }
            jsonPath("$.comparison.sessions[0].id") { value(400) }
            jsonPath("$.comparison.sessions[0].current") { value(true) }
            jsonPath("$.comparison.typical") { value(null) }
        }
    }

    @Test
    fun `an unknown id is 404 WORKOUT_NOT_FOUND and a non-numeric id is 400 INVALID_PARAMETER`() {
        mvc.get("/api/workouts/999999").problem(404, "WORKOUT_NOT_FOUND")
        mvc.get("/api/workouts/abc").problem(400, "INVALID_PARAMETER")
        mvc.get("/api/workouts/1.5").problem(400, "INVALID_PARAMETER")
    }

    // --- additive field on GET /api/dashboard --------------------------------------------------------------------

    @Test
    fun `the dashboard lists that day's workouts oldest first and an empty list when none`() {
        val body = mvc.get("/api/dashboard?date=2026-11-19").andExpect {
            status { isOk() }
            jsonPath("$.workouts.length()") { value(3) }
            jsonPath("$.workouts[0].id") { value(102) }
            jsonPath("$.workouts[0].typeKey") { value("yoga") }
            jsonPath("$.workouts[0].name") { value("Workout 102") }
            jsonPath("$.workouts[0].startTimeLocal") { value("2026-11-19T01:00:00") }
            jsonPath("$.workouts[0].durationSeconds") { value(3600) }
            jsonPath("$.workouts[1].id") { value(101) }
            jsonPath("$.workouts[2].id") { value(200) }
        }.body()
        assertThat(keys(body, "$.workouts[0]")).isEqualTo(setOf("id", "typeKey", "name", "startTimeLocal", "durationSeconds"))

        mvc.get("/api/dashboard?date=2026-11-15").andExpect {
            status { isOk() }
            jsonPath("$.workouts.length()") { value(0) }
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
