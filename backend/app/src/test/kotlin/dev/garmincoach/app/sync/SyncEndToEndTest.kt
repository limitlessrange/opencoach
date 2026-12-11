package dev.garmincoach.app.sync

import dev.garmincoach.app.support.testUser
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.stubbing.Scenario
import dev.garmincoach.app.support.loopbackUrl
import dev.garmincoach.app.support.loopbackWireMock
import dev.garmincoach.app.support.FIT_BPMS
import dev.garmincoach.app.support.FIXTURE_ENDPOINTS
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.OwnerScopeExtension
import dev.garmincoach.app.support.TestDatabase
import org.junit.jupiter.api.extension.ExtendWith
import dev.garmincoach.app.support.TOKEN_PATH
import dev.garmincoach.app.support.garminFixture
import dev.garmincoach.app.support.stubActivityFile
import dev.garmincoach.app.support.stubFixtures
import dev.garmincoach.app.support.stubToken
import dev.garmincoach.core.sync.SyncOutcome
import dev.garmincoach.core.sync.SyncRunStatus
import dev.garmincoach.core.sync.SyncService
import dev.garmincoach.core.sync.SyncStream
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
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

private val TABLES = listOf(
    "daily_summary", "sleep", "hrv", "body_battery", "stress", "vo2_max", "daily_heart_rate", "fitness_age",
    "heart_rate_zones", "activity", "activity_file", "activity_heart_rate_sample", "sync_state", "sync_run",
    "daily_progress", "weight_entry", "weight_goal", "food_entry", "garmin_food_day",
)

/**
 * Test clock that stands mid-day on 2026-11-17, the date of the fixture's "today" record, and only ever moves
 * forward: the Garmin client's request pacer shares this clock and would sleep for the whole backwards jump.
 */
private class MutableClock(private var now: Instant) : Clock() {
    override fun instant(): Instant = now
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId): Clock = fixed(now, zone)
    fun advance(by: Duration) {
        now = now.plus(by)
    }
}

private val testClock = MutableClock(Instant.parse("2026-11-17T12:00:30Z"))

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
@Import(PostgresTestContainer::class, SyncEndToEndTest.TestApiKey::class, SyncEndToEndTest.TestClockConfig::class)
class SyncEndToEndTest {

    /** A fixed test key, so the test never depends on the real environment variable or key file. */
    @TestConfiguration(proxyBeanMethods = false)
    class TestApiKey {
        @Bean
        @Primary
        fun testApiKeySupplier(): ApiKeySupplier = ApiKeySupplier { "test-api-key" }
    }

    @TestConfiguration(proxyBeanMethods = false)
    class TestClockConfig {
        @Bean
        @Primary
        fun testClock(): Clock = testClock
    }

    @Autowired lateinit var syncService: SyncService
    @Autowired lateinit var postgres: TestDatabase

    /** Setup and inspection as the database owner: sees every row, whatever the scope (ADR 0019 U4). */
    private val jdbc: JdbcTemplate get() = postgres.owner

    @Autowired lateinit var mvc: MockMvc

    private val today: LocalDate get() = LocalDate.now(testClock)

    @BeforeEach
    fun resetWorld() {
        wiremock.resetAll()
        wiremock.stubToken()
        wiremock.stubFixtures()
        wiremock.stubActivityFile()
        jdbc.execute("TRUNCATE ${TABLES.joinToString()} RESTART IDENTITY CASCADE")
    }

    @Test
    fun `a full sync whose daily summaries include today writes exactly one progress snapshot, and a rerun none`() {
        // The clock sits on 2026-11-17, the date of the fixture's second daily summary.
        assertThat(today).isEqualTo(LocalDate.parse("2026-11-17"))

        assertThat(runSync().status).isEqualTo(SyncRunStatus.SUCCEEDED)

        assertThat(count("daily_progress")).isEqualTo(1)
        assertThat(count("daily_progress", "calendar_date = '$today'")).isEqualTo(1)
        // The six values of the fixture's 2026-11-17 record, not those of 2026-11-16.
        val row = jdbc.queryForMap(
            "SELECT steps, intensity_moderate, intensity_vigorous, stress_avg, body_battery_charged, body_battery_drained, observed_at " +
                "FROM daily_progress",
        )
        assertThat(listOf(row["steps"], row["intensity_moderate"], row["intensity_vigorous"], row["stress_avg"], row["body_battery_charged"], row["body_battery_drained"]))
            .containsExactly(6402, 10, 0, 31, 58, 60)

        // Same values again, but in a later minute: the identical values are skipped, not a second row.
        testClock.advance(Duration.ofMinutes(5))
        assertThat(runSync().status).isEqualTo(SyncRunStatus.SUCCEEDED)
        assertThat(count("daily_progress")).isEqualTo(1)
    }

    @Test
    fun `a sync stores the weigh-ins and the weight goal, asks for a year of weight in 31-day chunks, and a re-sync changes nothing`() {
        assertThat(runSync().status).isEqualTo(SyncRunStatus.SUCCEEDED)

        assertThat(count("weight_entry")).isEqualTo(3) // two on 11-16, one on 11-17
        assertThat(count("weight_entry", "calendar_date = '2026-11-16'")).isEqualTo(2)
        assertThat(count("weight_goal")).isEqualTo(1)
        val goal = jdbc.queryForMap("SELECT goal_grams, category, start_date FROM weight_goal")
        assertThat((goal["goal_grams"] as java.math.BigDecimal).toInt()).isEqualTo(80000)
        assertThat(goal["category"]).isEqualTo("MANUAL")
        val requests = wiremock.allServeEvents.map { it.request }.reversed() // oldest first
        val weightPaths = requests.filter { it.url.startsWith("/weight-service/weight/range/") }
        assertThat(weightPaths).hasSize(12)
        assertThat(weightPaths).allSatisfy { assertThat(it.url).endsWith("?includeAll=true") }
        assertThat(weightPaths.first().url).startsWith("/weight-service/weight/range/${today.minusDays(30)}/$today")
        assertThat(weightPaths.last().url).startsWith("/weight-service/weight/range/${today.minusDays(364)}/")
        assertThat(requests.map { it.url }).contains("/goal-service/goal/user/effective/weightgoal/$today/${today.plusDays(365)}")

        val before = contents()
        testClock.advance(Duration.ofMinutes(5))
        assertThat(runSync().status).isEqualTo(SyncRunStatus.SUCCEEDED)
        assertThat(contents()).isEqualTo(before)
        assertThat(count("weight_entry")).isEqualTo(3)
    }

    @Test
    fun `when Garmin no longer reports a weight goal the stored goal is deleted by the next sync`() {
        assertThat(runSync().status).isEqualTo(SyncRunStatus.SUCCEEDED)
        assertThat(count("weight_goal")).isEqualTo(1)

        wiremock.stubFor(
            get(urlPathEqualTo("/goal-service/goal/user/effective/weightgoal/$today/${today.plusDays(365)}"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("""{"userGoals":[],"userGoalRanges":[]}""")),
        )
        testClock.advance(Duration.ofMinutes(5))
        assertThat(runSync().status).isEqualTo(SyncRunStatus.SUCCEEDED)

        assertThat(count("weight_goal")).isZero()
        assertThat(count("weight_entry")).isEqualTo(3)
    }

    @Test
    fun `a sync stores Garmin's burned calories of each day in the daily summary columns`() {
        assertThat(runSync().status).isEqualTo(SyncRunStatus.SUCCEEDED)

        val first = jdbc.queryForMap("SELECT total_kcal, active_kcal, bmr_kcal FROM daily_summary WHERE calendar_date = '2026-11-16'")
        assertThat(listOf(first["total_kcal"], first["active_kcal"], first["bmr_kcal"]).map { (it as java.math.BigDecimal).toInt() }).containsExactly(2390, 640, 1750)
        val second = jdbc.queryForMap("SELECT total_kcal, active_kcal, bmr_kcal FROM daily_summary WHERE calendar_date = '2026-11-17'")
        assertThat(second.values).describedAs("a day without calories reports none").containsOnlyNulls()
    }

    private fun foodRows(): List<String> = jdbc.queryForList(
        "SELECT calendar_date || '|' || external_id || '|' || slot || '|' || kcal || '|' || hidden || '|' || invalid FROM food_entry WHERE source = 'GARMIN' ORDER BY external_id",
        String::class.java,
    ).map { checkNotNull(it) }

    @Test
    fun `a sync stores the Garmin food log items by slot with the day totals, asks one day at a time for 120 days, and a re-sync changes nothing`() {
        assertThat(runSync().status).isEqualTo(SyncRunStatus.SUCCEEDED)

        assertThat(foodRows()).containsExactly(
            "2026-11-16|log-0001|BREAKFAST|160|false|false",
            "2026-11-16|log-0002|BREAKFAST|180|false|false",
            "2026-11-16|log-0003|DINNER|750|false|false",
        )
        val day = jdbc.queryForMap("SELECT calendar_date, kcal, protein_g, carbs_g, fat_g FROM garmin_food_day")
        assertThat(day["calendar_date"].toString()).isEqualTo("2026-11-16")
        assertThat((day["kcal"] as java.math.BigDecimal).toInt()).isEqualTo(1090)
        assertThat((day["protein_g"] as java.math.BigDecimal).toDouble()).isEqualTo(58.0)
        assertThat(count("garmin_food_day")).describedAs("an empty day stores no totals").isEqualTo(1)
        assertThat(jdbc.queryForObject("SELECT raw ->> 'logId' FROM food_entry WHERE external_id = 'log-0001'", String::class.java)).isEqualTo("log-0001")
        val foodRequests = wiremock.allServeEvents.map { it.request.url }.filter { it.startsWith("/nutrition-service/food/logs/") }
        assertThat(foodRequests).hasSize(120).doesNotHaveDuplicates()
        assertThat(foodRequests).allSatisfy { assertThat(it).contains("includeGoals=false") }

        val before = contents()
        testClock.advance(Duration.ofMinutes(5))
        assertThat(runSync().status).isEqualTo(SyncRunStatus.SUCCEEDED)
        assertThat(contents()).isEqualTo(before)
    }

    private fun stubFoodDay(body: String) = wiremock.stubFor(
        get(urlPathEqualTo("/nutrition-service/food/logs/2026-11-16")).willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(body)),
    )

    @Test
    fun `a food item that Garmin no longer returns is deleted by the next sync, and a day that became empty loses its items and totals`() {
        assertThat(runSync().status).isEqualTo(SyncRunStatus.SUCCEEDED)
        assertThat(foodRows()).hasSize(3)

        // The user removed the yoghurt at Garmin: one meal with the other two items is left.
        fun item(logId: String, kcal: Int) =
            """{"logId":"$logId","type":"FOOD","servingQty":1.0,"foodMetaData":{"foodName":"x","languageCode":"en","regionCode":"NL"},"nutritionContent":{"calories":$kcal,"numberOfUnits":1.0,"servingUnit":"cup"}}"""
        stubFoodDay(
            """{"mealDate":"2026-11-16","dailyNutritionContent":{"calories":910},"mealDetails":[{"meal":{"mealName":"Breakfast"},"mealNutritionContent":{"calories":910},"loggedFoods":[${item("log-0001", 160)},${item("log-0003", 750)}]}]}""",
        )
        testClock.advance(Duration.ofMinutes(5))
        assertThat(runSync().status).isEqualTo(SyncRunStatus.SUCCEEDED)
        assertThat(foodRows()).containsExactly("2026-11-16|log-0001|BREAKFAST|160|false|false", "2026-11-16|log-0003|BREAKFAST|750|false|false")
        assertThat(checkNotNull(jdbc.queryForObject("SELECT kcal FROM garmin_food_day", java.math.BigDecimal::class.java)).toInt()).isEqualTo(910)

        stubFoodDay(garminFixture("food-log-empty.json"))
        testClock.advance(Duration.ofMinutes(5))
        assertThat(runSync().status).isEqualTo(SyncRunStatus.SUCCEEDED)
        assertThat(foodRows()).isEmpty()
        assertThat(count("garmin_food_day")).isZero()
    }

    @Test
    fun `an invalid Garmin food item is stored invalid and not hidden, hidden stays the user's choice across re-syncs and corrections`() {
        // 9000 kcal per serving, 2 servings: S1 judges the eaten total of 18000.
        stubFoodDay(garminFixture("food-log.json").replace("\"calories\":80,", "\"calories\":9000,"))
        assertThat(runSync().status).isEqualTo(SyncRunStatus.SUCCEEDED)

        assertThat(foodRows()).containsExactly(
            "2026-11-16|log-0001|BREAKFAST|18000|false|true",
            "2026-11-16|log-0002|BREAKFAST|180|false|false",
            "2026-11-16|log-0003|DINNER|750|false|false",
        )

        // The user hides log-0002 and the invalid log-0001; the same sync again does not show them again.
        jdbc.update("UPDATE food_entry SET hidden = true WHERE external_id IN ('log-0001', 'log-0002')")
        testClock.advance(Duration.ofMinutes(5))
        assertThat(runSync().status).isEqualTo(SyncRunStatus.SUCCEEDED)
        assertThat(foodRows()).contains("2026-11-16|log-0001|BREAKFAST|18000|true|true", "2026-11-16|log-0002|BREAKFAST|180|true|false")

        // Garmin corrects the item: it is valid again, and the user's hide is untouched.
        stubFoodDay(garminFixture("food-log.json"))
        testClock.advance(Duration.ofMinutes(5))
        assertThat(runSync().status).isEqualTo(SyncRunStatus.SUCCEEDED)
        assertThat(foodRows()).contains("2026-11-16|log-0001|BREAKFAST|160|true|false", "2026-11-16|log-0002|BREAKFAST|180|true|false")
    }

    @Test
    fun `a 403 on the food log fails only that stream, the run is PARTIAL and the other streams are stored`() {
        wiremock.stubFor(get(urlPathEqualTo("/nutrition-service/food/logs/$today")).willReturn(aResponse().withStatus(403)))

        val run = runSync()

        assertThat(run.status).isEqualTo(SyncRunStatus.PARTIAL)
        assertThat(jdbc.queryForObject("SELECT last_error FROM sync_state WHERE stream = 'FOOD_LOG'", String::class.java)).contains("Forbidden")
        assertThat(count("sync_state", "stream <> 'FOOD_LOG' AND last_error IS NOT NULL")).isZero()
        assertThat(count("daily_summary")).isGreaterThan(0)
    }

    @Test
    fun `a full sync whose daily summaries are all in the past writes no progress snapshot`() {
        // Move the fixture's two days to 11-15 and 11-16, so neither is today (the clock stands on 11-17).
        val shifted = garminFixture("daily-summaries.json").replace("2026-11-16", "2026-11-15").replace("2026-11-17", "2026-11-16")
        wiremock.stubFor(
            get(urlPathEqualTo("/usersummary-service/v2/dailysummaries"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(shifted)),
        )
        assertThat(runSync().status).isEqualTo(SyncRunStatus.SUCCEEDED)

        assertThat(count("daily_progress")).isZero()
    }

    private fun storedEvents(): List<String?> = jdbc.queryForList(
        "SELECT calendar_date || '|' || event_type || '|' || to_char(start_utc AT TIME ZONE 'UTC', 'HH24:MI:SS') || '|' || " +
            "coalesce(duration_s::text, '-') || '|' || coalesce(impact::text, '-') || '|' || coalesce(feedback_type, '-') || '|' || " +
            "coalesce(short_feedback, '-') FROM body_battery_event ORDER BY calendar_date, start_utc, event_type",
        String::class.java,
    )

    private fun stubBodyBatteryEvents(vararg events: String) = wiremock.stubFor(
        get(urlPathEqualTo("/wellness-service/wellness/bodyBattery/reports/daily")).willReturn(
            aResponse().withHeader("Content-Type", "application/json")
                .withBody("""[{"date":"2026-11-16","charged":64,"drained":71,"bodyBatteryActivityEvent":[${events.joinToString(",")}]}]"""),
        ),
    )

    private val sleepEvent = """{"eventType":"SLEEP","eventStartTimeGmt":"2026-11-15T22:30:00.000","durationInMilliseconds":27000000,"bodyBatteryImpact":55}"""
    private val recoveryEvent = """{"eventType":"RECOVERY","eventStartTimeGmt":"2026-11-16T14:10:00.000","durationInMilliseconds":3000000,"bodyBatteryImpact":12,"shortFeedback":"RELAXED"}"""

    @Test
    fun `a sync stores the body battery events of the report and a re-sync of the same raw stores the same rows`() {
        assertThat(runSync().status).isEqualTo(SyncRunStatus.SUCCEEDED)

        val first = storedEvents()
        assertThat(first).containsExactly("2026-11-16|ACTIVITY|17:00:00|3000|-12|EXERCISE_TRAINING_EFFECT_3|HARD_WORKOUT")

        testClock.advance(Duration.ofMinutes(5))
        assertThat(runSync().status).isEqualTo(SyncRunStatus.SUCCEEDED)
        assertThat(storedEvents()).isEqualTo(first)
    }

    @Test
    fun `a re-sync whose report has fewer events removes the stale ones`() {
        stubBodyBatteryEvents(sleepEvent, recoveryEvent)
        assertThat(runSync().status).isEqualTo(SyncRunStatus.SUCCEEDED)
        assertThat(storedEvents()).hasSize(2)

        stubBodyBatteryEvents(sleepEvent)
        testClock.advance(Duration.ofMinutes(5))
        assertThat(runSync().status).isEqualTo(SyncRunStatus.SUCCEEDED)

        assertThat(storedEvents()).containsExactly("2026-11-16|SLEEP|22:30:00|27000|55|-|-")
    }

    @Test
    fun `first run stores every stream and the api serves it`() {
        val run = runSync()

        assertThat(run.status).describedAs("run error: ${run.error}").isEqualTo(SyncRunStatus.SUCCEEDED)
        TABLES.forEach { table -> assertThat(count(table)).describedAs("rows in $table").isGreaterThan(0) }
        assertThat(count("activity")).isEqualTo(2)
        assertThat(count("activity", "file_status = 'DONE'")).isEqualTo(2)
        assertThat(count("activity", "detail_synced_at IS NOT NULL AND detail_status = 'DONE'")).isEqualTo(2)
        assertThat(count("activity_heart_rate_sample")).isEqualTo(2 * FIT_BPMS.size)
        assertThat(count("vo2_max")).isEqualTo(3) // two generic days and one cycling day
        assertThat(count("sync_state")).isEqualTo(SyncStream.entries.size)
        assertThat(count("sync_state", "backfill_completed_at IS NULL")).describedAs("streams still backfilling").isZero()
        assertThat(count("sync_state", "oldest_synced_date IS NULL OR newest_synced_date IS NULL")).isZero()
        assertThat(jdbc.queryForObject("SELECT trigger FROM sync_run", String::class.java)).isEqualTo("MANUAL")

        mvc.get("/api/sync/status").andExpect {
            status { isOk() }
            jsonPath("$.enabled") { value(true) }
            jsonPath("$.disabledReason") { value(null) }
            jsonPath("$.running") { value(false) }
            jsonPath("$.lastRun.status") { value("SUCCEEDED") }
            jsonPath("$.lastRun.trigger") { value("MANUAL") }
            jsonPath("$.lastRun.error") { value(null) }
            jsonPath("$.streams.length()") { value(SyncStream.entries.size) }
            jsonPath("$.streams[?(@.backfillComplete == false)]") { isEmpty() }
            jsonPath("$.streams[?(@.stream == 'SLEEP')].newestSyncedDate") { value(today.toString()) }
            jsonPath("$.streams[?(@.stream == 'SLEEP')].oldestSyncedDate") { value(today.minusDays(9).toString()) }
        }
        mvc.get("/api/days?limit=5").andExpect {
            status { isOk() }
            jsonPath("$[0].date") { value("2026-11-17") }
            jsonPath("$[0].sleepScore") { value(71) }
            jsonPath("$[1].date") { value("2026-11-16") }
            jsonPath("$[1].restingHeartRate") { value(50) }
            jsonPath("$[1].steps") { value(11234) }
            jsonPath("$[1].sleepScore") { value(82) }
            jsonPath("$[1].hrvLastNightAvg") { value(65) }
            jsonPath("$[1].hrvStatus") { value("BALANCED") }
        }
        mvc.get("/api/activities").andExpect {
            status { isOk() }
            jsonPath("$.length()") { value(2) }
            jsonPath("$[0].name") { value("Evening Ride") }
            jsonPath("$[0].fileStatus") { value("DONE") }
            jsonPath("$[0].heartRateSampleCount") { value(FIT_BPMS.size) }
            jsonPath("$[1].typeKey") { value("running") }
        }
        mvc.get("/api/activities/21000000001/heart-rate").andExpect {
            status { isOk() }
            jsonPath("$.length()") { value(FIT_BPMS.size) }
            jsonPath("$[0].timestamp") { value("2026-11-16T06:30:12Z") }
            jsonPath("$[0].bpm") { value(FIT_BPMS.first()) }
            jsonPath("$[4].bpm") { value(FIT_BPMS.last()) }
        }
    }

    @Test
    fun `second run is idempotent and only incremental`() {
        assertThat(runSync().status).isEqualTo(SyncRunStatus.SUCCEEDED)
        val firstRun = journal()
        val before = contents()
        wiremock.resetRequests()

        val second = runSync()

        assertThat(second.status).describedAs("run error: ${second.error}").isEqualTo(SyncRunStatus.SUCCEEDED)
        // Full row contents of every table, not just counts. Only timestamps that legitimately move are left out.
        before.forEach { (table, rows) -> assertThat(rows).describedAs("rows of $table are not empty").isNotEmpty() }
        assertThat(contents()).isEqualTo(before)
        assertThat(count("sync_run")).isEqualTo(2)
        assertThat(count("sync_state", "backfill_completed_at IS NULL")).isZero()

        val secondRun = journal()
        // First run backfilled 10 days back from today; the second only re-fetches the overlap window.
        assertThat(firstRun.startDates("/usersummary-service/v2/dailysummaries")).containsExactly(today.minusDays(9).toString())
        assertThat(secondRun.startDates("/usersummary-service/v2/dailysummaries")).containsExactly(today.minusDays(3).toString())
        assertThat(secondRun.startDates("/sleep-service/sleep/dailySleepSummariesByDate")).containsExactly(today.minusDays(3).toString())
        // No backfill requests, no new activity work, no new token.
        assertThat(firstRun.count("/activity-service/activity/\\d+")).isEqualTo(2)
        assertThat(firstRun.count("/download-service/files/activity/\\d+")).isEqualTo(2)
        assertThat(secondRun.count("/activity-service/activity/\\d+")).isZero()
        assertThat(secondRun.count("/download-service/files/activity/\\d+")).isZero()
        assertThat(secondRun.tokenCalls).isZero()
        FIXTURE_ENDPOINTS.map { it.first }.filter { !it.contains("activity-service") && !it.contains("dailyHeartRate") }.forEach { pattern ->
            assertThat(secondRun.count(pattern)).describedAs("requests to $pattern").isLessThanOrEqualTo(firstRun.count(pattern))
        }
    }

    @Test
    fun `a 401 on the first data request drops the token, fetches a new one and still succeeds`() {
        val path = "/usersummary-service/v2/dailysummaries"
        wiremock.stubFor(
            get(urlPathEqualTo(path)).inScenario("auth").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(401)).willSetStateTo("authorised"),
        )
        wiremock.stubFor(
            get(urlPathEqualTo(path)).inScenario("auth").whenScenarioStateIs("authorised")
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(garminFixture("daily-summaries.json"))),
        )

        val run = runSync()

        assertThat(run.status).describedAs("run error: ${run.error}").isEqualTo(SyncRunStatus.SUCCEEDED)
        val events = wiremock.allServeEvents.reversed() // oldest first
        val rejected = events.indexOfFirst { it.response.status == 401 }
        assertThat(rejected).describedAs("the 401 was served").isGreaterThanOrEqualTo(0)
        assertThat(events.drop(rejected + 1).any { it.request.url.startsWith(TOKEN_PATH) })
            .describedAs("token endpoint called again after the 401").isTrue()
        assertThat(events.filter { it.request.url.startsWith(path) }.map { it.response.status }).containsExactly(401, 200)
        assertThat(count("daily_summary")).isGreaterThan(0)
    }

    private fun runSync() = (syncService.run(testUser(), SyncTrigger.MANUAL) as SyncOutcome.Completed).run

    /**
     * Every row of every table except `sync_run`, as JSON without the `*synced_at`, `stored_at`, `last_attempt_at`
     * and `last_success_at` columns, sorted. Two equal snapshots mean the same data, not just the same row counts.
     */
    private fun contents(): Map<String, List<String>> = TABLES.filter { it != "sync_run" }.associateWith { table ->
        jdbc.queryForList(
            """
            SELECT (SELECT jsonb_object_agg(key, value) FROM jsonb_each(to_jsonb(t))
                    WHERE key !~ '(synced_at|stored_at|last_attempt_at|last_success_at${if (table == "food_entry") "|updated_at" else ""})$')::text AS row
            FROM $table t
            ORDER BY 1
            """.trimIndent(),
            String::class.java,
        ).map { checkNotNull(it) }
    }

    private fun count(table: String, where: String = "TRUE"): Int =
        jdbc.queryForObject("SELECT count(*) FROM $table WHERE $where", Int::class.java)!!

    private class Journal(private val requests: List<com.github.tomakehurst.wiremock.verification.LoggedRequest>) {
        private fun matching(pathRegex: String) = requests.filter { it.url.substringBefore('?').matches(Regex(pathRegex)) }
        fun count(pathRegex: String) = matching(pathRegex).size
        fun startDates(pathRegex: String) = matching(pathRegex).map { it.queryParameter("startDate").firstValue() }.distinct()
        val tokenCalls get() = requests.count { it.url.startsWith(TOKEN_PATH) }
    }

    private fun journal() = Journal(wiremock.allServeEvents.map { it.request })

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
