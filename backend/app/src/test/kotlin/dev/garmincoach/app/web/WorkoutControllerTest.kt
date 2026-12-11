package dev.garmincoach.app.web

import dev.garmincoach.app.support.WebMvcCurrentUser
import dev.garmincoach.app.config.SyncProperties
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.owner.*
import dev.garmincoach.core.dashboard.DashboardInputs
import dev.garmincoach.core.dashboard.DashboardService
import dev.garmincoach.core.dashboard.DayInputs
import dev.garmincoach.core.model.BodyBatterySample
import dev.garmincoach.core.model.DateRange
import dev.garmincoach.core.model.HeartRateSample
import dev.garmincoach.core.notify.ActivityFeel
import dev.garmincoach.core.notify.Feel
import dev.garmincoach.core.port.ActivityFeelRepository
import dev.garmincoach.core.workout.HeartRateZoneRow
import dev.garmincoach.core.workout.WorkoutResponseService
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.get
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** ADR 0007 section 3 as a JSON contract. UTC zone, now = 2026-11-20T10:00Z (today 2026-11-20). */
@WebMvcTest(controllers = [WorkoutController::class], properties = ["garmincoach.sync.zone=UTC"])
@Import(WorkoutControllerTest.Wiring::class, WebMvcCurrentUser::class)
class WorkoutControllerTest {

    class NoInputs : DashboardInputs {
        val days = mutableMapOf<LocalDate, DayInputs>()
        override fun days(userId: UserId, range: DateRange) = days.values.filter { it.date in range.start..range.end }.sortedBy { it.date }
        override fun bodyBatterySamples(userId: UserId, from: Instant, to: Instant) = emptyList<BodyBatterySample>()
        override fun dailyTrainingLoad(userId: UserId, range: DateRange) = emptyMap<LocalDate, Double>()
        override fun firstStoredDay(userId: UserId): LocalDate? = days.keys.minOrNull()
        override fun lastSyncedAt(userId: UserId): Instant? = null
    }

    @TestConfiguration(proxyBeanMethods = false)
    class Wiring {
        @Bean fun inputs() = NoInputs()
        @Bean fun queries() = FakeWorkoutQueries()
        @Bean fun feels() = FakeFeelRepository()
        @Bean fun clock(): Clock = Clock.fixed(Instant.parse("2026-11-20T10:00:00Z"), ZoneOffset.UTC)
        @Bean fun syncProperties() = SyncProperties(zone = ZoneId.of("UTC"))
        @Bean fun service(queries: FakeWorkoutQueries, inputs: NoInputs, clock: Clock) =
            WorkoutResponseService(queries, DashboardService(inputs), clock, ZoneOffset.UTC)
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var queries: FakeWorkoutQueries
    @Autowired lateinit var inputs: NoInputs
    @Autowired lateinit var feels: FakeFeelRepository

    /** The detail's feel (ADR 0031 section 6), for the one user of the slice. */
    class FakeFeelRepository : ActivityFeelRepository {
        val rows = mutableMapOf<Long, ActivityFeel>()
        override fun find(userId: UserId, activityId: Long) = rows[activityId]
        override fun save(userId: UserId, activityId: Long, feel: Feel, note: String?, now: Instant) = ActivityFeel(feel, note, now).also { rows[activityId] = it }
        override fun delete(userId: UserId, activityId: Long) = rows.remove(activityId) != null
        override fun feels(userId: UserId, activityIds: Collection<Long>): Map<Long, Feel> = activityIds.mapNotNull { id -> rows[id]?.let { id to it.feel } }.toMap()
    }

    @BeforeEach
    fun reset() {
        queries.reset(); inputs.days.clear(); feels.rows.clear()
    }

    private fun emptyDay(date: LocalDate) = DayInputs(
        date, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
        null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
    )

    private fun ResultActionsDsl.problem(status: Int, code: String) = andExpect {
        status { isEqualTo(status) }
        content { contentTypeCompatibleWith("application/problem+json") }
        jsonPath("$.code") { value(code) }
        jsonPath("$.status") { value(status) }
    }

    // --- list --------------------------------------------------------------------------------------------------

    @Test
    fun `the list has summaries newest first, the paging cursor and the type counts`() {
        queries.activities += sampleWorkout(1, "2026-11-16T18:05:00", "basketball", 5400.0)
        queries.activities += sampleWorkout(2, "2026-11-17T18:05:00", "basketball", null)
        queries.activities += sampleWorkout(3, "2026-11-18T18:05:00", "running", 1800.0)

        val body = mvc.get("/api/workouts?limit=2").andExpect {
            status { isOk() }
            content { contentTypeCompatibleWith("application/json") }
            jsonPath("$.workouts.length()") { value(2) }
            jsonPath("$.workouts[0].id") { value(3) }
            jsonPath("$.workouts[0].typeKey") { value("running") }
            jsonPath("$.workouts[0].startTime") { value("2026-11-18T18:05:00Z") }
            jsonPath("$.workouts[0].startTimeLocal") { value("2026-11-18T18:05:00") }
            jsonPath("$.workouts[0].durationSeconds") { value(1800) }
            jsonPath("$.workouts[0].distanceMeters") { value(null) }
            jsonPath("$.workouts[0].averageHeartRate") { value(142) }
            jsonPath("$.workouts[0].maxHeartRate") { value(181) }
            jsonPath("$.workouts[0].aerobicTrainingEffect") { value(3.4) }
            jsonPath("$.workouts[0].trainingEffectLabel") { value("TEMPO") }
            jsonPath("$.workouts[0].trainingLoad") { value(168.0) }
            jsonPath("$.workouts[0].hasHeartRate") { value(true) }
            jsonPath("$.workouts[1].id") { value(2) }
            jsonPath("$.workouts[1].durationSeconds") { value(null) }
            jsonPath("$.nextBefore") { value("2026-11-17T18:05:00Z_2") }
            jsonPath("$.types[0].typeKey") { value("basketball") }
            jsonPath("$.types[0].count") { value(2) }
            jsonPath("$.types[1].typeKey") { value("running") }
            jsonPath("$.types[1].count") { value(1) }
        }.andReturn().response.contentAsString
        assertThat(body).contains(""""distanceMeters":null""")
    }

    @Test
    fun `the cursor pages on and the last page has a null nextBefore`() {
        queries.activities += sampleWorkout(1, "2026-11-16T18:05:00", "basketball", 5400.0)
        queries.activities += sampleWorkout(2, "2026-11-17T18:05:00", "basketball", 5400.0)

        mvc.get("/api/workouts?limit=1&before=2026-11-17T18:05:00Z").andExpect {
            status { isOk() }
            jsonPath("$.workouts.length()") { value(1) }
            jsonPath("$.workouts[0].id") { value(1) }
            jsonPath("$.nextBefore") { value(null) }
        }
    }

    @Test
    fun `the nextBefore cursor round trips verbatim, also across rows sharing a start time`() {
        queries.activities += sampleWorkout(1, "2026-11-17T18:05:00", "basketball", 5400.0)
        queries.activities += sampleWorkout(2, "2026-11-17T18:05:00", "basketball", 5400.0)
        queries.activities += sampleWorkout(3, "2026-11-17T18:05:00", "basketball", 5400.0)

        mvc.get("/api/workouts?limit=1").andExpect { jsonPath("$.workouts[0].id") { value(3) }; jsonPath("$.nextBefore") { value("2026-11-17T18:05:00Z_3") } }
        mvc.get("/api/workouts?limit=1&before=2026-11-17T18:05:00Z_3").andExpect {
            jsonPath("$.workouts[0].id") { value(2) }; jsonPath("$.nextBefore") { value("2026-11-17T18:05:00Z_2") }
        }
        mvc.get("/api/workouts?limit=1&before=2026-11-17T18:05:00Z_2").andExpect {
            jsonPath("$.workouts[0].id") { value(1) }; jsonPath("$.nextBefore") { value(null) }
        }
    }

    @Test
    fun `a bare instant before is still accepted as an exclusive bound`() {
        queries.activities += sampleWorkout(1, "2026-11-17T18:05:00", "basketball", 5400.0)
        queries.activities += sampleWorkout(2, "2026-11-17T18:05:00", "basketball", 5400.0)
        queries.activities += sampleWorkout(3, "2026-11-16T18:05:00", "basketball", 5400.0)

        mvc.get("/api/workouts?before=2026-11-17T18:05:00Z").andExpect {
            jsonPath("$.workouts.length()") { value(1) }; jsonPath("$.workouts[0].id") { value(3) }
        }
    }

    @Test
    fun `types never contain a null type key but the unfiltered list still has the workout`() {
        queries.activities += sampleWorkout(1, "2026-11-17T18:05:00", null, 5400.0)
        queries.activities += sampleWorkout(2, "2026-11-16T18:05:00", "running", 5400.0)

        mvc.get("/api/workouts").andExpect {
            jsonPath("$.workouts.length()") { value(2) }
            jsonPath("$.types.length()") { value(1) }
            jsonPath("$.types[0].typeKey") { value("running") }
        }
    }

    @Test
    fun `the type filter is exact and an unknown type is an empty 200 that still has the type counts`() {
        queries.activities += sampleWorkout(1, "2026-11-16T18:05:00", "basketball", 5400.0)

        mvc.get("/api/workouts?type=curling").andExpect {
            status { isOk() }
            jsonPath("$.workouts.length()") { value(0) }
            jsonPath("$.nextBefore") { value(null) }
            jsonPath("$.types[0].typeKey") { value("basketball") }
        }
    }

    @Test
    fun `the default limit is 30 and 100 is the maximum`() {
        for (i in 1..35) queries.activities += sampleWorkout(i.toLong(), "2026-10-01T10:00:00".replace("10-01", "10-%02d".format((i % 28) + 1)).replace("T10", "T%02d".format(i % 20)), "basketball", 60.0)

        mvc.get("/api/workouts").andExpect { status { isOk() }; jsonPath("$.workouts.length()") { value(30) }; jsonPath("$.nextBefore") { exists() } }
        mvc.get("/api/workouts?limit=100").andExpect { status { isOk() }; jsonPath("$.workouts.length()") { value(35) } }
    }

    @Test
    fun `an out of range or malformed limit or before is 400 INVALID_PARAMETER and never echoed`() {
        listOf("limit=0", "limit=101", "limit=-1", "limit=abc", "limit=").forEach {
            mvc.get("/api/workouts?$it").problem(400, "INVALID_PARAMETER")
        }
        listOf("before=yesterday", "before=2026-11-18", "before=", "before=2026-11-18T18:05:00Z_", "before=2026-11-18T18:05:00Z_x", "before=2026-11-18T18:05:00Z_1_2", "before=_1").forEach {
            mvc.get("/api/workouts?$it").problem(400, "INVALID_PARAMETER")
        }
        mvc.get("/api/workouts?before=zzz-secret").andExpect { content { string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("zzz-secret"))) } }
    }

    // --- detail ------------------------------------------------------------------------------------------------

    @Test
    fun `the detail is the complete ADR 0007 document`() {
        queries.activities += sampleWorkout(10, "2026-11-18T18:00:00", "basketball", 5400.0) // ends 19:30
        queries.activities += sampleWorkout(11, "2026-11-19T07:00:00", "strength_training", 1800.0) // morning 2 overlap
        queries.activities += sampleWorkout(9, "2026-11-10T18:00:00", "basketball", 3600.0)
        queries.zones["DEFAULT"] = HeartRateZoneRow("DEFAULT", listOf(98, 118, 137, 157, 176))
        queries.sleepEnds[LocalDate.of(2026, 11, 19)] = Instant.parse("2026-11-19T06:30:00Z")
        queries.sleepEnds[LocalDate.of(2026, 11, 20)] = Instant.parse("2026-11-20T06:12:00Z")
        queries.samples[10] = listOf(HeartRateSample(Instant.parse("2026-11-18T18:00:18Z"), 104), HeartRateSample(Instant.parse("2026-11-18T18:00:00Z"), 96))
        inputs.days[LocalDate.of(2026, 11, 19)] = emptyDay(LocalDate.of(2026, 11, 19)).copy(sleepScore = 77)

        val body = mvc.get("/api/workouts/10").andExpect {
            status { isOk() }
            content { contentTypeCompatibleWith("application/json") }
            jsonPath("$.workout.id") { value(10) }
            jsonPath("$.workout.endTime") { value("2026-11-18T19:30:00Z") }
            jsonPath("$.workout.calories") { value(820) }
            jsonPath("$.workout.bodyBatteryDifference") { value(-18) }
            jsonPath("$.workout.hasHeartRate") { value(true) }
            jsonPath("$.heartRate.points[0].t") { value(0) }
            jsonPath("$.heartRate.points[0].bpm") { value(96) }
            jsonPath("$.heartRate.points[1].t") { value(18) }
            jsonPath("$.heartRate.sampleCount") { value(2) }
            jsonPath("$.heartRate.zones.sport") { value("DEFAULT") }
            jsonPath("$.heartRate.zones.floors[4]") { value(176) }
            jsonPath("$.heartRate.timeInZoneSeconds[2]") { value(1800) }
            jsonPath("$.recovery.garminRecoveryHeartRate") { value(31) }
            jsonPath("$.recovery.drop60s") { value(null) }
            jsonPath("$.recovery.drop120s") { value(null) }
            jsonPath("$.response.window.start") { value("2026-11-18T19:30:00Z") }
            jsonPath("$.response.window.end") { value("2026-11-20T06:12:00Z") }
            jsonPath("$.response.mornings.length()") { value(2) }
            jsonPath("$.response.mornings[0].index") { value(1) }
            jsonPath("$.response.mornings[0].date") { value("2026-11-19") }
            jsonPath("$.response.mornings[0].status") { value("OK") }
            jsonPath("$.response.mornings[0].readiness.status") { value("INSUFFICIENT_DATA") }
            jsonPath("$.response.mornings[0].sleepScore.value") { value(77) }
            jsonPath("$.response.mornings[0].sleepScore.unit") { value("score") }
            jsonPath("$.response.mornings[0].sleepScore.last7Days.length()") { value(7) }
            jsonPath("$.response.mornings[0].sleepScore.baseline28d.valid") { value(false) }
            jsonPath("$.response.mornings[0].sleepDuration.unit") { value("seconds") }
            jsonPath("$.response.mornings[0].hrv.unit") { value("ms") }
            jsonPath("$.response.mornings[0].hrvBand.lowUpper") { value(null) }
            jsonPath("$.response.mornings[0].restingHeartRate.unit") { value("bpm") }
            jsonPath("$.response.mornings[0].bodyBatteryAtWake.unit") { value("level") }
            jsonPath("$.response.mornings[0].overlaps.length()") { value(0) }
            jsonPath("$.response.mornings[1].index") { value(2) }
            jsonPath("$.response.mornings[1].overlaps[0].id") { value(11) }
            jsonPath("$.response.mornings[1].overlaps[0].typeKey") { value("strength_training") }
            jsonPath("$.response.mornings[1].overlaps[0].startTimeLocal") { value("2026-11-19T07:00:00") }
            jsonPath("$.comparison.typeKey") { value("basketball") }
            jsonPath("$.comparison.sessions.length()") { value(2) }
            jsonPath("$.comparison.sessions[0].id") { value(9) }
            jsonPath("$.comparison.sessions[0].current") { value(false) }
            jsonPath("$.comparison.sessions[1].current") { value(true) }
            jsonPath("$.comparison.sessions[1].nextMorning.date") { value("2026-11-19") }
            jsonPath("$.comparison.sessions[1].nextMorning.status") { value("OK") }
            jsonPath("$.comparison.typical.averageHeartRate") { value(null) }
        }.andReturn().response.contentAsString
        assertThat(body).contains(""""drop60s":null""", """"typical":{""")
    }

    @Test
    fun `a morning after today is NOT_YET with explicit nulls`() {
        queries.activities += sampleWorkout(10, "2026-11-20T08:00:00", "basketball", 3600.0) // M1 = 11-21

        val body = mvc.get("/api/workouts/10").andExpect {
            status { isOk() }
            jsonPath("$.response.mornings[0].status") { value("NOT_YET") }
            jsonPath("$.response.mornings[0].readiness") { value(null) }
            jsonPath("$.response.mornings[1].sleepScore") { value(null) }
            jsonPath("$.heartRate.zones") { value(null) }
            jsonPath("$.heartRate.points.length()") { value(0) }
        }.andReturn().response.contentAsString
        assertThat(body).contains(""""readiness":null""", """"hrvBand":null""", """"zones":null""")
    }

    @Test
    fun `an unknown id is 404 WORKOUT_NOT_FOUND and a non numeric id is 400 INVALID_PARAMETER`() {
        mvc.get("/api/workouts/999").problem(404, "WORKOUT_NOT_FOUND")
        mvc.get("/api/workouts/abc").problem(400, "INVALID_PARAMETER")
    }

    @Test
    fun `a Host outside the allowlist is rejected like on every other API endpoint`() {
        mvc.get("/api/workouts") { header("Host", "rebind.evil.example") }.andExpect {
            status { isForbidden() }
            jsonPath("$.code") { value("ORIGIN_NOT_ALLOWED") }
        }
    }

    // --- feel (ADR 0031 section 6) ------------------------------------------------------------------------------

    @Test
    fun `the detail has feel null without a stored feel and the stored feel with its note and time`() {
        queries.activities += sampleWorkout(1, "2026-11-18T18:00:00", "basketball", 3600.0)
        mvc.get("/api/workouts/1").andExpect { jsonPath("$.feel") { value(null) } }

        feels.rows[1L] = ActivityFeel(Feel.HARD, "Zware benen", Instant.parse("2026-11-19T07:00:00Z"))
        mvc.get("/api/workouts/1").andExpect {
            jsonPath("$.feel.feel") { value("HARD") }
            jsonPath("$.feel.note") { value("Zware benen") }
            jsonPath("$.feel.updatedAt") { value("2026-11-19T07:00:00Z") }
        }
    }

    // --- route (ADR 0009 section 7) ----------------------------------------------------------------------------

    @Test
    fun `route is null and hasRoute false without a stored route`() {
        queries.activities += sampleWorkout(1, "2026-11-18T18:00:00", "basketball", 3600.0)

        mvc.get("/api/workouts/1").andExpect {
            status { isOk() }
            jsonPath("$.route") { value(null) }
            jsonPath("$.workout.hasRoute") { value(false) }
        }
        mvc.get("/api/workouts").andExpect { jsonPath("$.workouts[0].hasRoute") { value(false) } }
    }

    @Test
    fun `a route has relative metres only and explicit nulls for missing bpm, zone and speed, and never lat or lon`() {
        queries.activities += sampleWorkout(1, "2026-11-18T18:00:00", "basketball", 3600.0).copy(hasRoute = true)
        queries.zones["DEFAULT"] = HeartRateZoneRow("DEFAULT", listOf(98, 118, 137, 157, 176))
        queries.routes[1] = listOf(
            dev.garmincoach.core.model.RoutePoint(Instant.parse("2026-11-18T18:00:00Z"), 52.5, 4.25, 130, 2.5),
            dev.garmincoach.core.model.RoutePoint(Instant.parse("2026-11-18T18:00:30Z"), 52.51, 4.26, null, null),
        )

        val body = mvc.get("/api/workouts/1").andExpect {
            status { isOk() }
            jsonPath("$.workout.hasRoute") { value(true) }
            jsonPath("$.route.pointCount") { value(2) }
            jsonPath("$.route.points[0].x") { value(0.0) }
            jsonPath("$.route.points[0].y") { value(0.0) }
            jsonPath("$.route.points[0].t") { value(0) }
            jsonPath("$.route.points[0].bpm") { value(130) }
            jsonPath("$.route.points[0].zone") { value(2) }
            jsonPath("$.route.points[0].speedMps") { value(2.5) }
            jsonPath("$.route.points[1].t") { value(30) }
            jsonPath("$.route.points[1].bpm") { value(null) }
            jsonPath("$.route.points[1].zone") { value(null) }
            jsonPath("$.route.points[1].speedMps") { value(null) }
        }.andReturn().response.contentAsString

        assertThat(body).contains(""""bpm":null""", """"zone":null""", """"speedMps":null""")
        assertThat(com.jayway.jsonpath.JsonPath.read<Map<String, Any?>>(body, "$.route").keys)
            .containsExactlyInAnyOrder("pointCount", "widthMeters", "heightMeters", "points")
        assertThat(com.jayway.jsonpath.JsonPath.read<Map<String, Any?>>(body, "$.route.points[0]").keys)
            .containsExactlyInAnyOrder("x", "y", "t", "bpm", "zone", "speedMps")
        assertThat(body).doesNotContain("\"lat\"", "\"lon\"", "52.5", "4.25", "4.26")
    }
}
