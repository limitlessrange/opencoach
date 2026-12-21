package dev.opencoach.app.web

import dev.opencoach.app.support.WebMvcCurrentUser
import dev.opencoach.app.config.SyncProperties
import dev.opencoach.core.model.UserId
import dev.opencoach.core.owner.*
import dev.opencoach.core.body.BodyAnswer
import dev.opencoach.core.body.BodyKind
import dev.opencoach.core.body.BodyLogRow
import dev.opencoach.core.model.BodyPart
import dev.opencoach.core.body.BodyService
import dev.opencoach.core.body.BodySeverity
import dev.opencoach.core.body.BodySource
import dev.opencoach.core.checkin.CheckIn
import dev.opencoach.core.checkin.CheckinService
import dev.opencoach.core.checkin.FakeCheckinRepository
import dev.opencoach.core.dashboard.DashboardInputs
import dev.opencoach.core.dashboard.DashboardService
import dev.opencoach.core.dashboard.DayInputs
import dev.opencoach.core.journal.FakeJournalRepository
import dev.opencoach.core.model.BodyBatterySample
import dev.opencoach.core.insights.InsightsService
import dev.opencoach.core.insights.effectDays
import dev.opencoach.core.model.DateRange
import dev.opencoach.core.insights.port.InsightSession
import dev.opencoach.core.insights.port.InsightsQueries
import dev.opencoach.core.workout.WorkoutResponseService
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.test.json.JsonCompareMode
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.get
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * ADR 0004 section 4 / 4a as a JSON contract. The clock is 2026-11-19T23:30Z, which is already 2026-11-20 in the
 * configured zone (Pacific/Auckland), so the zone matters for the default date and for "after today".
 */
@WebMvcTest(controllers = [DashboardController::class], properties = ["garmincoach.sync.zone=Pacific/Auckland"])
@Import(DashboardControllerTest.Wiring::class, WebMvcCurrentUser::class)
class DashboardControllerTest {

    class FakeInputs : DashboardInputs {
        val days = mutableMapOf<LocalDate, DayInputs>()
        val samples = mutableListOf<BodyBatterySample>()
        val loads = mutableMapOf<LocalDate, Double>()
        var firstDay: LocalDate? = null
        var lastSynced: Instant? = null

        fun reset() {
            days.clear(); samples.clear(); loads.clear(); firstDay = null; lastSynced = null
        }

        override fun days(userId: UserId, range: DateRange) = days.values.filter { it.date in range.start..range.end }.sortedBy { it.date }
        override fun bodyBatterySamples(userId: UserId, windows: List<ClosedRange<Instant>>) =
            samples.filter { sample -> windows.any { sample.timestamp in it } }.sortedBy { it.timestamp }
        override fun dailyTrainingLoad(userId: UserId, range: DateRange) = loads.filterKeys { it in range.start..range.end }
        override fun firstStoredDay(userId: UserId) = firstDay ?: days.keys.minOrNull()
        override fun lastSyncedAt(userId: UserId) = lastSynced
    }

    class FakeInsightsQueries : InsightsQueries {
        var reads = 0
        override fun sessions(userId: UserId): List<InsightSession> {
            reads++
            return emptyList()
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    class Wiring {
        @Bean fun insightsQueries() = FakeInsightsQueries()
        @Bean fun insightsService(queries: FakeInsightsQueries, inputs: FakeInputs, clock: Clock) =
            InsightsService(queries, inputs.effectDays(), inputs, clock, ZoneId.of("Pacific/Auckland"))
        @Bean fun inputs() = FakeInputs()
        @Bean fun dashboardService(inputs: FakeInputs) = DashboardService(inputs)
        @Bean fun workoutQueries() = FakeWorkoutQueries()
        @Bean fun workoutService(queries: FakeWorkoutQueries, dashboards: DashboardService, clock: Clock) =
            WorkoutResponseService(queries, dashboards, clock, ZoneId.of("Pacific/Auckland"))
        @Bean fun checkins() = FakeCheckinRepository()
        @Bean fun checkinService(repo: FakeCheckinRepository, clock: Clock, dashboards: DashboardService) =
            CheckinService(repo, clock, ZoneId.of("Pacific/Auckland"), dashboards)
        @Bean fun bodyLog() = FakeBodyLogRepository()
        @Bean fun bodyService(repo: FakeBodyLogRepository, clock: Clock) = BodyService(repo, clock, ZoneId.of("Pacific/Auckland"), FakeJournalRepository())
        @Bean fun clock(): Clock = Clock.fixed(Instant.parse("2026-11-19T23:30:00Z"), ZoneOffset.UTC)
        @Bean fun syncProperties() = SyncProperties(zone = ZoneId.of("Pacific/Auckland"))
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var inputs: FakeInputs
    @Autowired lateinit var workouts: FakeWorkoutQueries
    @Autowired lateinit var checkins: FakeCheckinRepository
    @Autowired lateinit var bodyLog: FakeBodyLogRepository
    @Autowired lateinit var insightQueries: FakeInsightsQueries

    @BeforeEach
    fun reset() {
        inputs.reset()
        workouts.activities.clear()
        checkins.rows.clear()
        bodyLog.rows.clear()
        insightQueries.reads = 0
    }

    private val d = LocalDate.of(2026, 11, 19)

    private fun emptyDay(date: LocalDate) = DayInputs(
        date, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
        null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
    )

    /** D-28..D-1 have constant history; D differs, so every delta is non-zero or explicit. */
    private fun fullStore() {
        for (back in 28L downTo 0L) {
            val date = d.minusDays(back)
            val today = back == 0L
            val wake = date.atTime(6, 30).toInstant(ZoneOffset.UTC)
            inputs.days[date] = DayInputs(
                date = date,
                sleepScore = if (today) 85 else 80, sleepSeconds = if (today) 28800 else 27000, sleepQualifier = "GOOD",
                deepSleepSeconds = 5400, lightSleepSeconds = 14400, remSleepSeconds = 6000, awakeSleepSeconds = 900,
                sleepNeedMinutes = 495, sleepNeedBaselineMinutes = 510, sleepEnd = wake,
                hrvLastNight = if (today) 66 else 60, hrvWeeklyAvg = 61, hrvStatus = "BALANCED",
                hrvLowUpper = 45, hrvBalancedLow = 52, hrvBalancedUpper = 71,
                restingHeartRate = 50,
                bodyBatteryCharged = 62, bodyBatteryDrained = 55, bodyBatteryHighest = 88, bodyBatteryLowest = 21,
                stressAvg = if (today) 31 else 30, stressMax = 87,
                stressRestSeconds = 30000, stressLowSeconds = 12000, stressMediumSeconds = 4000, stressHighSeconds = 900,
                steps = if (today) 10000 else 8000, stepGoal = 8000,
                intensityMinutesModerate = 20, intensityMinutesVigorous = if (today) 15 else 10, intensityMinutesGoal = 150,
            )
            inputs.samples += BodyBatterySample(wake, if (today) 73 else 70)
            inputs.loads[date] = 100.0
        }
        inputs.lastSynced = Instant.parse("2026-11-19T07:31:02Z")
    }

    private fun metric(unit: String, value: Int?, mean7: Double?, mean28: Double?, delta: Double?, days: List<Int?>, sample7: Int = 7, sample28: Int = 28, sd28: Double? = if (mean28 != null) 0.0 else null) =
        """{
          "value": ${value ?: "null"}, "unit": "$unit",
          "baseline7d":  {"mean": ${mean7 ?: "null"}, "sampleDays": $sample7, "valid": ${mean7 != null}},
          "baseline28d": {"mean": ${mean28 ?: "null"}, "sampleDays": $sample28, "valid": ${mean28 != null}, "sd": ${sd28 ?: "null"}},
          "deltaVs7d": ${delta ?: "null"},
          "last7Days": [${days.mapIndexed { i, v -> """{"date": "2026-11-${13 + i}", "value": ${v ?: "null"}}""" }.joinToString(",")}]
        }"""

    private fun ResultActionsDsl.invalidDate(forbidden: String? = null) = andExpect {
        status { isBadRequest() }
        content { contentTypeCompatibleWith("application/problem+json") }
        jsonPath("$.code") { value("INVALID_DATE") }
        jsonPath("$.status") { value(400) }
        jsonPath("$.detail") { value("date must be an ISO date (YYYY-MM-DD) from 2000-01-01 up to today") }
        if (forbidden != null) content { string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(forbidden))) }
    }

    @Test
    fun `a fully populated day is the complete ADR 0004 document`() {
        fullStore()
        val expected = """
        {
          "date": "2026-11-19",
          "lastSyncedAt": "2026-11-19T07:31:02Z",
          "readiness": {
            "status": "OK", "score": 92, "band": "READY", "coverage": 1.0,
            "factors": [
              {"key": "SLEEP", "status": "OK", "missingReason": null, "weight": 0.3, "effectiveWeight": 0.3,
               "value": 85, "unit": "score", "reference": null, "subScore": 85.0, "contribution": 25.5,
               "range": {"status": "ABOVE", "low": 80.0, "high": 80.0, "source": "SD28", "nightsNeeded": null}},
              {"key": "HRV", "status": "OK", "missingReason": null, "weight": 0.25, "effectiveWeight": 0.25,
               "value": 66, "unit": "ms", "reference": {"lowUpper": 45, "balancedLow": 52, "balancedUpper": 71},
               "subScore": 100.0, "contribution": 25.0,
               "range": {"status": "IN_RANGE", "low": 52.0, "high": 71.0, "source": "GARMIN_BALANCED", "nightsNeeded": null}},
              {"key": "RESTING_HR", "status": "OK", "missingReason": null, "weight": 0.2, "effectiveWeight": 0.2,
               "value": 50, "unit": "bpm", "reference": {"baseline7d": 50.0}, "subScore": 100.0, "contribution": 20.0,
               "range": {"status": "IN_RANGE", "low": 50.0, "high": 50.0, "source": "SD28", "nightsNeeded": null}},
              {"key": "BODY_BATTERY", "status": "OK", "missingReason": null, "weight": 0.15, "effectiveWeight": 0.15,
               "value": 73, "unit": "level", "reference": null, "subScore": 73.0, "contribution": 11.0,
               "range": {"status": "ABOVE", "low": 70.0, "high": 70.0, "source": "SD28", "nightsNeeded": null}},
              {"key": "LOAD", "status": "OK", "missingReason": null, "weight": 0.1, "effectiveWeight": 0.1,
               "value": 1.0, "unit": "ratio", "reference": {"acute7d": 700.0, "chronic28dWeekly": 700.0, "safeMax": 1.3},
               "subScore": 100.0, "contribution": 10.0,
               "range": {"status": "IN_RANGE", "low": 0.8, "high": 1.3, "source": "SAFE_RANGE", "nightsNeeded": null}}
            ]
          },
          "sleep": {
            "score": ${metric("score", 85, 80.0, 80.0, 5.0, listOf(80, 80, 80, 80, 80, 80, 85))},
            "duration": ${metric("seconds", 28800, 27000.0, 27000.0, 1800.0, listOf(27000, 27000, 27000, 27000, 27000, 27000, 28800))},
            "qualifier": "GOOD",
            "stages": {"deepSeconds": 5400, "lightSeconds": 14400, "remSeconds": 6000, "awakeSeconds": 900},
            "needMinutes": {"actual": 495, "baseline": 510},
            "feedback": null
          },
          "hrv": {
            "lastNight": ${metric("ms", 66, 60.0, 60.0, 6.0, listOf(60, 60, 60, 60, 60, 60, 66))},
            "weeklyAvg": 61, "status": "BALANCED",
            "band": {"lowUpper": 45, "balancedLow": 52, "balancedUpper": 71}
          },
          "bodyBattery": {
            "atWake": ${metric("level", 73, 70.0, 70.0, 3.0, listOf(70, 70, 70, 70, 70, 70, 73))},
            "charged": 62, "drained": 55, "highest": 88, "lowest": 21
          },
          "restingHeartRate": ${metric("bpm", 50, 50.0, 50.0, 0.0, listOf(50, 50, 50, 50, 50, 50, 50))},
          "stress": {
            "average": ${metric("level", 31, 30.0, 30.0, 1.0, listOf(30, 30, 30, 30, 30, 30, 31))},
            "max": 87,
            "durations": {"restSeconds": 30000, "lowSeconds": 12000, "mediumSeconds": 4000, "highSeconds": 900}
          },
          "activity": {
            "steps": ${metric("steps", 10000, 8000.0, 8000.0, 2000.0, listOf(8000, 8000, 8000, 8000, 8000, 8000, 10000))},
            "stepGoal": 8000,
            "intensityMinutes": ${metric("minutes", 50, 40.0, 40.0, 10.0, listOf(40, 40, 40, 40, 40, 40, 50))},
            "intensityMinutesBreakdown": {"moderate": 20, "vigorous": 15, "goal": 150}
          },
          "load": {"acute7d": 700.0, "chronic28dWeekly": 700.0, "ratio": 1.0},
          "workouts": [],
          "checkin": null,
          "body": [],
          "insights": null,
          "trends": [
            {"metric": "RESTING_HR", "status": "NOT_ENOUGH_DATA", "recent": {"mean": null, "n": 29}, "longTerm": {"mean": null, "n": 29}, "delta": null, "direction": null, "threshold": null},
{"metric": "HRV", "status": "NOT_ENOUGH_DATA", "recent": {"mean": null, "n": 29}, "longTerm": {"mean": null, "n": 29}, "delta": null, "direction": null, "threshold": null},
{"metric": "SLEEP_SCORE", "status": "NOT_ENOUGH_DATA", "recent": {"mean": null, "n": 29}, "longTerm": {"mean": null, "n": 29}, "delta": null, "direction": null, "threshold": null},
{"metric": "SLEEP_DURATION", "status": "NOT_ENOUGH_DATA", "recent": {"mean": null, "n": 29}, "longTerm": {"mean": null, "n": 29}, "delta": null, "direction": null, "threshold": null},
{"metric": "BODY_BATTERY_AT_WAKE", "status": "NOT_ENOUGH_DATA", "recent": {"mean": null, "n": 29}, "longTerm": {"mean": null, "n": 29}, "delta": null, "direction": null, "threshold": null}
          ],
          "youVsGarmin": [
            {"date": "2026-11-06", "energy": null, "readinessScore": 88, "readinessBand": "READY", "agreement": null},
            {"date": "2026-11-07", "energy": null, "readinessScore": 88, "readinessBand": "READY", "agreement": null},
            {"date": "2026-11-08", "energy": null, "readinessScore": 88, "readinessBand": "READY", "agreement": null},
            {"date": "2026-11-09", "energy": null, "readinessScore": 88, "readinessBand": "READY", "agreement": null},
            {"date": "2026-11-10", "energy": null, "readinessScore": 88, "readinessBand": "READY", "agreement": null},
            {"date": "2026-11-11", "energy": null, "readinessScore": 88, "readinessBand": "READY", "agreement": null},
            {"date": "2026-11-12", "energy": null, "readinessScore": 88, "readinessBand": "READY", "agreement": null},
            {"date": "2026-11-13", "energy": null, "readinessScore": 88, "readinessBand": "READY", "agreement": null},
            {"date": "2026-11-14", "energy": null, "readinessScore": 88, "readinessBand": "READY", "agreement": null},
            {"date": "2026-11-15", "energy": null, "readinessScore": 88, "readinessBand": "READY", "agreement": null},
            {"date": "2026-11-16", "energy": null, "readinessScore": 88, "readinessBand": "READY", "agreement": null},
            {"date": "2026-11-17", "energy": null, "readinessScore": 88, "readinessBand": "READY", "agreement": null},
            {"date": "2026-11-18", "energy": null, "readinessScore": 90, "readinessBand": "READY", "agreement": null},
            {"date": "2026-11-19", "energy": null, "readinessScore": 92, "readinessBand": "READY", "agreement": null}
          ]
        }"""

        val body = mvc.get("/api/dashboard?date=2026-11-19").andExpect {
            status { isOk() }
            content { contentTypeCompatibleWith("application/json") }
            content { json(expected, JsonCompareMode.STRICT) }
        }.andReturn().response.contentAsString
        // JSON comparison treats 85 and 85.0 alike; R3 wants a decimal point on subScore, R7 on the LOAD ratio.
        assertThat(body).contains(""""subScore":85.0""")
        assertThat(body).contains(""""value":1.0,"unit":"ratio"""")
        assertThat(body).contains(""""value":85,"unit":"score","reference":null""")
    }

    @Test
    fun `a non-zero baseline28d sd reaches the JSON per metric, as the 1-decimal sample SD`() {
        fullStore()
        // Sleep score alternates 70/80 over D-28..D-1: sample SD = sqrt(28 * 25 / 27) = 5.0918 -> 5.1
        // (the population SD would be exactly 5.0). Steps stay constant, so their sd stays 0.0.
        for (back in 1L..28L) {
            val date = d.minusDays(back)
            inputs.days[date] = inputs.days.getValue(date).copy(sleepScore = if (back % 2 == 0L) 70 else 80)
        }

        mvc.get("/api/dashboard?date=2026-11-19").andExpect {
            status { isOk() }
            jsonPath("$.sleep.score.baseline28d.mean") { value(75.0) }
            jsonPath("$.sleep.score.baseline28d.sd") { value(5.1) }
            jsonPath("$.activity.steps.baseline28d.sd") { value(0.0) }
            jsonPath("$.sleep.score.baseline7d.sd") { doesNotExist() }
            content { string(org.hamcrest.Matchers.containsString("\"sd\":5.1")) }
        }
    }

    @Test
    fun `fractional coverage and effective weights are written with 2 decimals`() {
        fullStore()
        inputs.samples.clear() // no wake sample -> BODY_BATTERY missing
        inputs.loads.clear() // no load -> LOAD missing; present: 0.30 + 0.25 + 0.20 = coverage 0.75

        val body = mvc.get("/api/dashboard?date=2026-11-19").andExpect {
            status { isOk() }
            jsonPath("$.readiness.status") { value("OK") }
            jsonPath("$.readiness.coverage") { value(0.75) }
            jsonPath("$.readiness.factors[0].effectiveWeight") { value(0.4) }
            jsonPath("$.readiness.factors[1].effectiveWeight") { value(0.33) } // 0.25 / 0.75 = 0.3333...
            jsonPath("$.readiness.factors[2].effectiveWeight") { value(0.27) } // 0.20 / 0.75 = 0.2666...
            jsonPath("$.readiness.factors[3].effectiveWeight") { value(0.0) }
        }.andReturn().response.contentAsString

        assertThat(body).contains(""""coverage":0.75""", """"effectiveWeight":0.33,""", """"effectiveWeight":0.27,""")
    }

    @Test
    fun `a load ratio that sits on a half-up tie is rounded up to 2 decimals in the value and the load block`() {
        fullStore()
        inputs.loads.clear()
        // acute (D-6..D) = 6 * 30 + 29 = 209; chronic weekly = (209 + 20 * 28 + 31) / 4 = 200; ratio 1.045 -> 1.05
        for (back in 0L..5L) inputs.loads[d.minusDays(back)] = 30.0
        inputs.loads[d.minusDays(6)] = 29.0
        for (back in 7L..26L) inputs.loads[d.minusDays(back)] = 28.0
        inputs.loads[d.minusDays(27)] = 31.0

        val body = mvc.get("/api/dashboard?date=2026-11-19").andExpect {
            status { isOk() }
            jsonPath("$.load.ratio") { value(1.05) }
            jsonPath("$.readiness.factors[4].value") { value(1.05) }
        }.andReturn().response.contentAsString

        assertThat(body).contains(""""ratio":1.05""", """"value":1.05,"unit":"ratio"""")
    }

    @Test
    fun `the dashboard lists the workouts that started on its date, oldest first, as the day link`() {
        workouts.activities += sampleWorkout(2, "2026-11-19T19:05:00", "basketball", 5400.0)
        workouts.activities += sampleWorkout(1, "2026-11-19T07:00:00", null, null)
        workouts.activities += sampleWorkout(3, "2026-11-18T19:05:00", "running", 100.0)

        mvc.get("/api/dashboard?date=2026-11-19").andExpect {
            status { isOk() }
            jsonPath("$.workouts.length()") { value(2) }
            jsonPath("$.workouts[0]") {
                value(mapOf("id" to 1, "typeKey" to null, "name" to "W1", "startTimeLocal" to "2026-11-19T07:00:00", "durationSeconds" to null))
            }
            jsonPath("$.workouts[1].id") { value(2) }
            jsonPath("$.workouts[1].typeKey") { value("basketball") }
            jsonPath("$.workouts[1].durationSeconds") { value(5400) }
        }
    }

    @Test
    fun `an empty store is 200 with everything null and insufficient data`() {
        val missing = { key: String, unit: String, reason: String, weight: Double ->
            """{"key": "$key", "status": "MISSING", "missingReason": "$reason", "weight": $weight, "effectiveWeight": 0.0,
               "value": null, "unit": "$unit", "reference": null, "subScore": null, "contribution": null,
               "range": {"status": "WARMING_UP", "low": null, "high": null, "source": null, "nightsNeeded": ${if (key == "LOAD") 27 else 14}}}"""
        }
        val nothing = listOf<Int?>(null, null, null, null, null, null, null)
        val empty = { unit: String -> metric(unit, null, null, null, null, nothing, 0, 0) }
        val expected = """
        {
          "date": "2026-11-19", "lastSyncedAt": null,
          "readiness": {
            "status": "INSUFFICIENT_DATA", "score": null, "band": null, "coverage": 0.0,
            "factors": [
              ${missing("SLEEP", "score", "NO_DATA", 0.3)},
              ${missing("HRV", "ms", "NO_DATA", 0.25)},
              ${missing("RESTING_HR", "bpm", "NO_DATA", 0.2)},
              ${missing("BODY_BATTERY", "level", "NO_DATA", 0.15)},
              ${missing("LOAD", "ratio", "NOT_ENOUGH_HISTORY", 0.1)}
            ]
          },
          "sleep": {
            "score": ${empty("score")}, "duration": ${empty("seconds")}, "qualifier": null,
            "stages": {"deepSeconds": null, "lightSeconds": null, "remSeconds": null, "awakeSeconds": null},
            "needMinutes": {"actual": null, "baseline": null},
            "feedback": null
          },
          "hrv": {"lastNight": ${empty("ms")}, "weeklyAvg": null, "status": null,
                  "band": {"lowUpper": null, "balancedLow": null, "balancedUpper": null}},
          "bodyBattery": {"atWake": ${empty("level")}, "charged": null, "drained": null, "highest": null, "lowest": null},
          "restingHeartRate": ${empty("bpm")},
          "stress": {"average": ${empty("level")}, "max": null,
                     "durations": {"restSeconds": null, "lowSeconds": null, "mediumSeconds": null, "highSeconds": null}},
          "activity": {"steps": ${empty("steps")}, "stepGoal": null, "intensityMinutes": ${empty("minutes")},
                       "intensityMinutesBreakdown": {"moderate": null, "vigorous": null, "goal": null}},
          "load": {"acute7d": 0.0, "chronic28dWeekly": 0.0, "ratio": null},
          "workouts": [],
          "checkin": null,
          "trends": [
            {"metric": "RESTING_HR", "status": "NOT_ENOUGH_DATA", "recent": {"mean": null, "n": 0}, "longTerm": {"mean": null, "n": 0}, "delta": null, "direction": null, "threshold": null},
{"metric": "HRV", "status": "NOT_ENOUGH_DATA", "recent": {"mean": null, "n": 0}, "longTerm": {"mean": null, "n": 0}, "delta": null, "direction": null, "threshold": null},
{"metric": "SLEEP_SCORE", "status": "NOT_ENOUGH_DATA", "recent": {"mean": null, "n": 0}, "longTerm": {"mean": null, "n": 0}, "delta": null, "direction": null, "threshold": null},
{"metric": "SLEEP_DURATION", "status": "NOT_ENOUGH_DATA", "recent": {"mean": null, "n": 0}, "longTerm": {"mean": null, "n": 0}, "delta": null, "direction": null, "threshold": null},
{"metric": "BODY_BATTERY_AT_WAKE", "status": "NOT_ENOUGH_DATA", "recent": {"mean": null, "n": 0}, "longTerm": {"mean": null, "n": 0}, "delta": null, "direction": null, "threshold": null}
          ],
          "body": [],
          "insights": null,
          "youVsGarmin": [{"date": "2026-11-06", "energy": null, "readinessScore": null, "readinessBand": null, "agreement": null},{"date": "2026-11-07", "energy": null, "readinessScore": null, "readinessBand": null, "agreement": null},{"date": "2026-11-08", "energy": null, "readinessScore": null, "readinessBand": null, "agreement": null},{"date": "2026-11-09", "energy": null, "readinessScore": null, "readinessBand": null, "agreement": null},{"date": "2026-11-10", "energy": null, "readinessScore": null, "readinessBand": null, "agreement": null},{"date": "2026-11-11", "energy": null, "readinessScore": null, "readinessBand": null, "agreement": null},{"date": "2026-11-12", "energy": null, "readinessScore": null, "readinessBand": null, "agreement": null},{"date": "2026-11-13", "energy": null, "readinessScore": null, "readinessBand": null, "agreement": null},{"date": "2026-11-14", "energy": null, "readinessScore": null, "readinessBand": null, "agreement": null},{"date": "2026-11-15", "energy": null, "readinessScore": null, "readinessBand": null, "agreement": null},{"date": "2026-11-16", "energy": null, "readinessScore": null, "readinessBand": null, "agreement": null},{"date": "2026-11-17", "energy": null, "readinessScore": null, "readinessBand": null, "agreement": null},{"date": "2026-11-18", "energy": null, "readinessScore": null, "readinessBand": null, "agreement": null},{"date": "2026-11-19", "energy": null, "readinessScore": null, "readinessBand": null, "agreement": null}]
        }"""

        mvc.get("/api/dashboard?date=2026-11-19").andExpect {
            status { isOk() }
            content { json(expected, JsonCompareMode.STRICT) }
        }
    }

    @Test
    fun `null fields are present as explicit null, not omitted`() {
        val body = mvc.get("/api/dashboard?date=2026-11-19").andReturn().response.contentAsString
        assertThat(body).contains(""""lastSyncedAt":null""")
        assertThat(body).contains(""""score":null,"band":null""")
    }

    @Test
    fun `the default date is today in the configured zone, not in UTC`() {
        mvc.get("/api/dashboard").andExpect {
            status { isOk() }
            jsonPath("$.date") { value("2026-11-20") }
            jsonPath("$.sleep.score.last7Days[6].date") { value("2026-11-20") }
        }
    }

    @Test
    fun `today in the configured zone is accepted though it is tomorrow in UTC`() {
        mvc.get("/api/dashboard?date=2026-11-20").andExpect { status { isOk() }; jsonPath("$.date") { value("2026-11-20") } }
    }

    @Test
    fun `a date after today is INVALID_DATE`() {
        mvc.get("/api/dashboard?date=2026-11-21").invalidDate("2026-11-21")
    }

    @Test
    fun `dates before 2000-01-01 are INVALID_DATE, including ISO extremes that used to be a 500`() {
        mvc.get("/api/dashboard?date=1999-12-31").invalidDate("1999-12-31")
        listOf("-999999999-01-05", "+999999999-12-31", "-5000-01-01").forEach { input ->
            mvc.get("/api/dashboard") { param("date", input) }.invalidDate(input)
        }
    }

    @Test
    fun `2000-01-01 is the earliest valid date`() {
        mvc.get("/api/dashboard?date=2000-01-01").andExpect {
            status { isOk() }
            jsonPath("$.date") { value("2000-01-01") }
        }
    }

    @Test
    fun `malformed dates are INVALID_DATE and never echoed`() {
        listOf("abc", "2026-13-01", "2026-11-19T00:00", "").forEach { input ->
            mvc.get("/api/dashboard") { param("date", input) }.invalidDate(input.ifEmpty { null })
        }
    }

    @Test
    fun `a Host outside the allowlist is rejected like on every other API endpoint`() {
        mvc.get("/api/dashboard") { header("Host", "rebind.evil.example") }.andExpect {
            status { isForbidden() }
            content { contentTypeCompatibleWith("application/problem+json") }
            jsonPath("$.code") { value("ORIGIN_NOT_ALLOWED") }
        }
    }

    // --- ADR 0008 section 4: additive `checkin` and `youVsGarmin` fields ---

    private val at = Instant.parse("2026-11-19T06:41:00Z")

    private fun checkIn(date: LocalDate, energy: Int) =
        CheckIn(date, energy, at).also { checkins.rows[date] = it }

    private fun row(
        date: LocalDate,
        part: BodyPart,
        kind: BodyKind? = BodyKind.SORE,
        severity: BodySeverity? = BodySeverity.MODERATE,
        answer: BodyAnswer? = null,
    ) = BodyLogRow(date, part, kind, severity, answer, null, null, BodySource.USER, at, at)

    /** A bad night on [date]: low sleep, low HRV, high resting heart rate, low body battery. */
    private fun badNight(date: LocalDate) {
        inputs.days[date] = inputs.days.getValue(date).copy(sleepScore = 20, hrvLastNight = 40, restingHeartRate = 75)
        inputs.samples.removeAll { it.timestamp == date.atTime(6, 30).toInstant(ZoneOffset.UTC) }
        inputs.samples += BodyBatterySample(date.atTime(6, 30).toInstant(ZoneOffset.UTC), 15)
    }

    @Test
    fun `section 4 checkin is null and youVsGarmin has 14 entries when nothing was recorded`() {
        fullStore()

        val body = mvc.get("/api/dashboard?date=2026-11-19").andExpect {
            status { isOk() }
            jsonPath("$.checkin") { value(null) }
            jsonPath("$.youVsGarmin.length()") { value(14) }
            jsonPath("$.youVsGarmin[0].date") { value("2026-11-06") }
            jsonPath("$.youVsGarmin[13].date") { value("2026-11-19") }
            jsonPath("$.youVsGarmin[13].energy") { value(null) }
        }.andReturn().response.contentAsString
        assertThat(body).contains(""""checkin":null""")
        assertThat(body).contains(""""energy":null,"readinessScore":92,"readinessBand":"READY","agreement":null""")
    }

    @Test
    fun `ADR 0009 the check-in of the requested date is returned as date, energy and updatedAt only`() {
        fullStore()
        checkIn(d, 4)

        val body = mvc.get("/api/dashboard?date=2026-11-19").andExpect {
            jsonPath("$.checkin.date") { value("2026-11-19") }
            jsonPath("$.checkin.energy") { value(4) }
            jsonPath("$.checkin.updatedAt") { value("2026-11-19T06:41:00Z") }
            jsonPath("$.checkin.soreness") { doesNotExist() }
            jsonPath("$.checkin.areas") { doesNotExist() }
        }.andReturn().response.contentAsString
        assertThat(body).contains(""""checkin":{"date":"2026-11-19","energy":4,"updatedAt":"2026-11-19T06:41:00Z"}""")
    }

    @Test
    fun `ADR 0009 body is an empty list when that date has no body-log rows`() {
        fullStore()
        bodyLog.rows += row(LocalDate.of(2026, 11, 18), BodyPart.LOWER_BACK)

        val body = mvc.get("/api/dashboard?date=2026-11-19").andExpect { jsonPath("$.body.length()") { value(0) } }
            .andReturn().response.contentAsString
        assertThat(body).contains(""""body":[]""")
    }

    @Test
    fun `ADR 0009 body lists that date's rows in catalogue order, rating-only and answer-only, for a past date too`() {
        fullStore()
        val past = LocalDate.of(2026, 11, 14)
        bodyLog.rows += row(past, BodyPart.KNEE_LEFT, answer = BodyAnswer.BETTER, kind = null, severity = null)
        bodyLog.rows += row(past, BodyPart.NECK_BACK)
        bodyLog.rows += row(d, BodyPart.LOWER_BACK)

        mvc.get("/api/dashboard?date=2026-11-14").andExpect {
            jsonPath("$.body.length()") { value(2) }
            jsonPath("$.body[0].part") { value("neck-back") }
            jsonPath("$.body[0].kind") { value("SORE") }
            jsonPath("$.body[0].severity") { value("MODERATE") }
            jsonPath("$.body[0].answer") { value(null) }
            jsonPath("$.body[1].part") { value("knee-left") }
            jsonPath("$.body[1].kind") { value(null) }
            jsonPath("$.body[1].severity") { value(null) }
            jsonPath("$.body[1].answer") { value("BETTER") }
            jsonPath("$.body[1].updatedAt") { value("2026-11-19T06:41:00Z") }
        }
    }

    @Test
    fun `section 4 a past date shows the check-in of that date, not today's`() {
        fullStore()
        checkIn(d, 5)
        checkIn(LocalDate.of(2026, 11, 14), 2)

        mvc.get("/api/dashboard?date=2026-11-14").andExpect {
            jsonPath("$.checkin.date") { value("2026-11-14") }
            jsonPath("$.checkin.energy") { value(2) }
            jsonPath("$.youVsGarmin[13].date") { value("2026-11-14") }
            jsonPath("$.youVsGarmin[13].energy") { value(2) }
            jsonPath("$.youVsGarmin[0].date") { value("2026-11-01") }
        }
    }

    @Test
    fun `section 4 youVsGarmin shows SAME, YOU_LOWER, YOU_HIGHER and null agreement, one per day`() {
        fullStore()
        badNight(LocalDate.of(2026, 11, 17))
        checkIn(d, 5)                                // HIGH vs READY: SAME
        checkIn(LocalDate.of(2026, 11, 18), 1)       // LOW vs READY: YOU_LOWER
        checkIn(LocalDate.of(2026, 11, 17), 5)       // HIGH vs a bad night: YOU_HIGHER
        // 2026-11-16: no check-in -> agreement null although the readiness band exists

        mvc.get("/api/dashboard?date=2026-11-19").andExpect {
            jsonPath("$.youVsGarmin[13].agreement") { value("SAME") }
            jsonPath("$.youVsGarmin[12].agreement") { value("YOU_LOWER") }
            jsonPath("$.youVsGarmin[12].energy") { value(1) }
            jsonPath("$.youVsGarmin[11].agreement") { value("YOU_HIGHER") }
            jsonPath("$.youVsGarmin[11].readinessBand") { value("TAKE_IT_EASY") }
            jsonPath("$.youVsGarmin[10].agreement") { value(null) }
            jsonPath("$.youVsGarmin[10].readinessBand") { value("READY") }
        }
    }

    @Test
    fun `section 4 a day with a check-in but insufficient readiness has null score, band and agreement`() {
        fullStore()
        inputs.days.remove(LocalDate.of(2026, 11, 18))
        checkIn(LocalDate.of(2026, 11, 18), 3)

        mvc.get("/api/dashboard?date=2026-11-19").andExpect {
            jsonPath("$.youVsGarmin[12].date") { value("2026-11-18") }
            jsonPath("$.youVsGarmin[12].energy") { value(3) }
            jsonPath("$.youVsGarmin[12].readinessScore") { value(null) }
            jsonPath("$.youVsGarmin[12].readinessBand") { value(null) }
            jsonPath("$.youVsGarmin[12].agreement") { value(null) }
        }
    }

    @Test
    fun `insights is null for a past date and the effect cards are not computed for it (ADR 0008 I5)`() {
        mvc.get("/api/dashboard?date=2026-11-19").andExpect {
            status { isOk() }
            jsonPath("$.insights") { value(null) }
        }
        assertThat(insightQueries.reads).isZero()
    }

    @Test
    fun `insights is an empty list for today when no card qualifies, read once (ADR 0008 section 4, I9)`() {
        mvc.get("/api/dashboard").andExpect {
            status { isOk() }
            jsonPath("$.date") { value("2026-11-20") }
            jsonPath("$.insights.length()") { value(0) }
        }
        assertThat(insightQueries.reads).isEqualTo(1)
    }
}
