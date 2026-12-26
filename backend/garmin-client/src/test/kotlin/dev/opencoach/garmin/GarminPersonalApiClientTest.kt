package dev.opencoach.garmin

import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.stubbing.Scenario
import dev.opencoach.garmin.model.HeartRateZonesDTO
import dev.opencoach.garmin.model.HrvSummaryDTO
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.Assertions.catchThrowable
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import tools.jackson.databind.json.JsonMapper
import java.net.URI
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

class GarminPersonalApiClientTest {
    private val clock = MutableClock(Instant.parse("2026-11-18T08:00:00Z"))
    private val sleeps = mutableListOf<Duration>()
    private val json = JsonMapper.builder().build()
    private val jwt get() = testJwt(clock.instant().plus(Duration.ofHours(24)))

    private val from = LocalDate.parse("2026-11-16")
    private val to = LocalDate.parse("2026-11-17")

    @BeforeEach
    fun start() {
        server.resetAll()
        server.stubFor(post(urlPathEqualTo(TOKEN_PATH)).willReturn(aResponse().withBody(jwt)))
    }

    private fun client(config: GarminClientConfig = GarminClientConfig(minRequestInterval = Duration.ZERO)) =
        GarminPersonalApiClient(
            config = config.copy(baseUrl = URI.create(server.loopbackUrl)),
            apiKeySupplier = { "secret-key" },
            clock = clock,
            sleeper = { sleeps += it; clock.advance(it) },
        )

    private fun stubJson(path: String, fixture: String) =
        server.stubFor(get(urlPathEqualTo(path)).willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(fixture(fixture))))

    private fun elements(fixture: String, unwrap: String? = null): List<String> {
        val root = json.readTree(fixture(fixture))
        return (if (unwrap == null) root else root[unwrap]).toList().map { json.writeValueAsString(it) }
    }

    private fun assertRawJsonMatches(actual: List<String>, expected: List<String>) {
        assertThat(actual).hasSameSizeAs(expected)
        actual.zip(expected).forEach { (a, e) ->
            assertThat(a).doesNotContain("\n")
            assertThat(json.readTree(a)).isEqualTo(json.readTree(e))
        }
    }

    // --- endpoints ---

    @Test
    fun `dailySummaries unwraps data and sends auth headers and dates`() {
        stubJson("/usersummary-service/v2/dailysummaries", "daily-summaries.json")

        val result = client().dailySummaries(from, to)

        assertThat(result).hasSize(2)
        val day = result[0].dto
        assertThat(day.calendarDate).isEqualTo(from)
        assertThat(day.heartRate?.restingValue).isEqualTo(50)
        assertThat(day.heartRate?.minValue).isEqualTo(46)
        assertThat(day.movement?.steps?.value).isEqualTo(11234)
        assertThat(day.movement?.steps?.goal).isEqualTo(10000)
        assertThat(day.calories?.burnedTotal).isEqualTo(2390)
        assertThat(day.calories?.burnedActive).isEqualTo(640)
        assertThat(day.calories?.burnedResting).isEqualTo(1750)
        assertThat(result[1].dto.calories).isNull()
        assertThat(day.intensityMinutes?.vigorous).isEqualTo(18)
        assertThat(day.stress?.avgLevel).isEqualTo(28)
        assertThat(day.bodyBattery?.chargedValue).isEqualTo(64)
        assertRawJsonMatches(result.map { it.rawJson }, elements("daily-summaries.json", "data"))
        server.verify(
            getRequestedFor(urlPathEqualTo("/usersummary-service/v2/dailysummaries"))
                .withQueryParam("startDate", equalTo("2026-11-16"))
                .withQueryParam("endDate", equalTo("2026-11-17"))
                .withHeader("Authorization", equalTo("Bearer $jwt"))
                .withHeader("Accept", equalTo("application/json")),
        )
    }

    @Test
    fun `sleepSummaries`() {
        stubJson("/sleep-service/sleep/dailySleepSummariesByDate", "sleep-summaries.json")
        val result = client().sleepSummaries(from, to)
        val sleep = result[0].dto
        assertThat(sleep.calendarDate).isEqualTo("2026-11-16")
        assertThat(sleep.sleepTimeSeconds).isEqualTo(27300)
        assertThat(sleep.deepSleepSeconds).isEqualTo(5400)
        assertThat(sleep.avgSleepStress).isEqualTo(17.5)
        assertThat(sleep.avgHeartRate).isEqualTo(49.0)
        assertThat(sleep.sleepStartTimestampGMT).isEqualTo(1794780600000L)
        assertThat(sleep.sleepEndTimestampLocal).isEqualTo(1794812700000L)
        assertThat(sleep.sleepScores?.get("overall")?.value).isEqualTo(82)
        assertThat(sleep.sleepScores?.get("overall")?.qualifierKey).isEqualTo("GOOD")
        assertRawJsonMatches(result.map { it.rawJson }, elements("sleep-summaries.json"))
    }

    @Test
    fun `hrvSummaries unwraps hrvSummaries`() {
        stubJson("/hrv-service/hrv/daily/2026-11-16/2026-11-17", "hrv-summaries.json")
        val result = client().hrvSummaries(from, to)
        val hrv = result[1].dto
        assertThat(hrv.lastNightAvg).isEqualTo(54)
        assertThat(hrv.weeklyAvg).isEqualTo(61)
        assertThat(hrv.lastNight5MinHigh).isEqualTo(80)
        assertThat(hrv.status).isEqualTo(HrvSummaryDTO.Status.UNBALANCED)
        assertThat(hrv.feedbackPhrase?.value).isEqualTo("HRV_UNBALANCED_4")
        assertThat(hrv.baseline?.balancedLow).isEqualTo(55)
        assertThat(hrv.baseline?.lowUpper).isEqualTo(50)
        assertThat(hrv.baseline?.balancedUpper).isEqualTo(72)
        assertRawJsonMatches(result.map { it.rawJson }, elements("hrv-summaries.json", "hrvSummaries"))
    }

    @Test
    fun `bodyBatteryReports parses date-times without an offset`() {
        stubJson("/wellness-service/wellness/bodyBattery/reports/daily", "body-battery.json")
        val result = client().bodyBatteryReports(from, to)
        val report = result.single().dto
        assertThat(report.date).isEqualTo(from)
        assertThat(report.charged).isEqualTo(64)
        assertThat(report.drained).isEqualTo(71)
        assertThat(report.startTimestampGMT).isEqualTo(LocalDateTime.parse("2026-11-15T23:00:00"))
        assertThat(report.bodyBatteryValuesArray).hasSize(5)
        assertThat(report.bodyBatteryValuesArray?.map { it?.get(1) }).containsExactly(32, 36, 58, 70, 96)
        assertRawJsonMatches(result.map { it.rawJson }, elements("body-battery.json"))
    }

    @Test
    fun `bodyBatteryReports with null values maps to nulls`() {
        stubJson("/wellness-service/wellness/bodyBattery/reports/daily", "body-battery-null-values.json")
        val report = client().bodyBatteryReports(from, to).single().dto
        assertThat(report.bodyBatteryValuesArray).isNull()
        assertThat(report.bodyBatteryValueDescriptorDTOList).isNull()
    }

    @Test
    fun `bodyBatteryReports keeps a reading without a level as a null cell (D11)`() {
        stubJson("/wellness-service/wellness/bodyBattery/reports/daily", "body-battery-null-cell.json")
        val result = client().bodyBatteryReports(from, to)
        val rows = result.single().dto.bodyBatteryValuesArray.orEmpty()
        assertThat(rows).hasSize(3)
        assertThat(rows[0]?.get(1)).isNull()
        assertThat(rows.map { it?.get(1) }).containsExactly(null, 36, 58)
        assertRawJsonMatches(result.map { it.rawJson }, elements("body-battery-null-cell.json"))
    }

    @Test
    fun `the Body Battery report sends chunks when configured`() {
        val path = "/wellness-service/wellness/bodyBattery/reports/daily"
        stubJson(path, "body-battery-report-chunks.json")
        val report = client().bodyBatteryReports(from, to, chunks = 96).single().dto
        assertThat(report.bodyBatteryValuesArray).hasSize(48)
        server.verify(
            getRequestedFor(urlPathEqualTo(path))
                .withQueryParam("chunks", equalTo("96"))
                .withQueryParam("startDate", equalTo("2026-11-16"))
                .withQueryParam("endDate", equalTo("2026-11-17")),
        )
    }

    @Test
    fun `the Body Battery report sends no chunks when it is 0`() {
        val path = "/wellness-service/wellness/bodyBattery/reports/daily"
        stubJson(path, "body-battery.json")
        client().bodyBatteryReports(from, to, chunks = 0)
        client().bodyBatteryReports(from, to)
        server.verify(2, getRequestedFor(urlPathEqualTo(path)).withQueryParam("chunks", com.github.tomakehurst.wiremock.client.WireMock.absent()))
    }

    @Test
    fun `dailyStress`() {
        stubJson("/usersummary-service/stats/stress/daily/2026-11-16/2026-11-17", "daily-stress.json")
        val result = client().dailyStress(from, to)
        assertThat(result[1].dto.calendarDate).isEqualTo(to)
        assertThat(result[1].dto.propertyValues?.get("overallStressLevel")).isEqualByComparingTo("31.5")
        assertThat(result[0].dto.propertyValues?.get("overallStressLevel")).isEqualByComparingTo("28")
        assertRawJsonMatches(result.map { it.rawJson }, elements("daily-stress.json"))
    }

    @Test
    fun `dailyStress with null values maps to null`() {
        stubJson("/usersummary-service/stats/stress/daily/2026-11-16/2026-11-17", "daily-stress-null-values.json")
        val result = client().dailyStress(from, to)
        assertThat(result.single().dto.calendarDate).isEqualTo(to)
        assertThat(result.single().dto.propertyValues).isNull()
    }

    @Test
    fun `dailyStress keeps null durations as null entries (D7)`() {
        stubJson("/usersummary-service/stats/stress/daily/2026-11-16/2026-11-17", "daily-stress-null-durations.json")
        val values = client().dailyStress(from, to).single().dto.propertyValues
        assertThat(values?.get("overallStressLevel")).isEqualByComparingTo("31")
        assertThat(values).containsEntry("highStressDuration", null)
    }

    @Test
    fun `vo2Max`() {
        stubJson("/metrics-service/metrics/maxmet/daily/2026-11-16/2026-11-17", "vo2max.json")
        val result = client().vo2Max(from, to)
        assertThat(result[0].dto.generic?.vo2MaxValue).isEqualTo(52.0)
        assertThat(result[0].dto.generic?.vo2MaxPreciseValue).isEqualTo(52.3)
        assertThat(result[0].dto.generic?.calendarDate).isEqualTo("2026-11-16")
        assertThat(result[0].dto.cycling?.vo2MaxValue).isEqualTo(49.0)
        assertThat(result[1].dto.cycling).isNull()
        assertRawJsonMatches(result.map { it.rawJson }, elements("vo2max.json"))
    }

    @Test
    fun `weightEntries flattens allWeightMetrics of every day, sends includeAll and keeps each entry raw`() {
        stubJson("/weight-service/weight/range/2026-11-16/2026-11-17", "weight-range.json")

        val result = client().weightEntries(from, to)

        assertThat(result).hasSize(3)
        assertThat(result.map { it.dto.calendarDate }).containsExactly("2026-11-16", "2026-11-16", "2026-11-17")
        assertThat(result[0].dto.weight).describedAs("D8: grams as Garmin reports them, converted by the adapter").isEqualTo(84900.0)
        assertThat(result[0].dto.timestampGMT?.toLong()).isEqualTo(1794810600000L)
        assertThat(result[1].dto.bmi).isEqualTo(25.9)
        assertThat(result[2].dto.bodyFat).isNull()
        val expected = json.readTree(fixture("weight-range.json"))["dailyWeightSummaries"].flatMap { it["allWeightMetrics"].toList() }
        assertRawJsonMatches(result.map { it.rawJson }, expected.map { json.writeValueAsString(it) })
        server.verify(getRequestedFor(urlPathEqualTo("/weight-service/weight/range/2026-11-16/2026-11-17")).withQueryParam("includeAll", equalTo("true")))
    }

    @Test
    fun `weightEntries is empty for an empty body, no summaries or a day without metrics`() {
        val path = "/weight-service/weight/range/2026-11-16/2026-11-17"
        server.stubFor(get(urlPathEqualTo(path)).willReturn(aResponse().withStatus(200)))
        assertThat(client().weightEntries(from, to)).isEmpty()
        server.stubFor(get(urlPathEqualTo(path)).willReturn(aResponse().withBody("""{"dailyWeightSummaries":[]}""")))
        assertThat(client().weightEntries(from, to)).isEmpty()
        server.stubFor(get(urlPathEqualTo(path)).willReturn(aResponse().withBody("""{"dailyWeightSummaries":[{"summaryDate":"2026-11-16"}]}""")))
        assertThat(client().weightEntries(from, to)).isEmpty()
    }

    @Test
    fun `weightGoals returns the userGoals one by one with their own raw JSON, an empty body or no goals is empty`() {
        stubJson("/goal-service/goal/user/effective/weightgoal/2026-11-17/2027-11-17", "weight-goal.json")

        val result = client().weightGoals(to, LocalDate.parse("2027-11-17"))

        val goal = result.single().dto
        assertThat(goal.userGoalType?.value).isEqualTo("WEIGHT_GRAMS")
        assertThat(goal.goalValue).isEqualTo(80000.0)
        assertThat(goal.userGoalCategory?.value).isEqualTo("MANUAL")
        // D9: the dates are strings.
        assertThat(goal.startDate).isEqualTo("2026-09-01")
        assertThat(goal.endDate).isEqualTo("2027-03-01T00:00:00")
        assertThat(goal.updateDate).isEqualTo("1788249600000")
        assertRawJsonMatches(result.map { it.rawJson }, elements("weight-goal.json", unwrap = "userGoals"))

        val path = "/goal-service/goal/user/effective/weightgoal/2026-11-17/2027-11-17"
        server.stubFor(get(urlPathEqualTo(path)).willReturn(aResponse().withStatus(200)))
        assertThat(client().weightGoals(to, LocalDate.parse("2027-11-17"))).isEmpty()
        server.stubFor(get(urlPathEqualTo(path)).willReturn(aResponse().withBody("""{"userGoals":[],"userGoalRanges":[]}""")))
        assertThat(client().weightGoals(to, LocalDate.parse("2027-11-17"))).isEmpty()
    }

    // The weight streams fail like every other data endpoint (garmin/http-failure-modes.md).
    private val weightCalls: Map<String, (GarminPersonalApiClient) -> Any?> = mapOf(
        "/weight-service/weight/range/2026-11-16/2026-11-17" to { c -> c.weightEntries(from, to) },
        "/goal-service/goal/user/effective/weightgoal/2026-11-16/2026-11-17" to { c -> c.weightGoals(from, to) },
    )

    @Test
    fun `weight endpoints a second 401 is Unauthorized after one token refresh`() = weightCalls.forEach { (path, call) ->
        server.resetAll()
        server.stubFor(post(urlPathEqualTo(TOKEN_PATH)).willReturn(aResponse().withBody(jwt)))
        server.stubFor(get(urlPathEqualTo(path)).willReturn(aResponse().withStatus(401)))
        assertThatThrownBy { call(client()) }.describedAs(path).isInstanceOf(GarminApiException.Unauthorized::class.java)
        assertThat(server.findAll(getRequestedFor(urlPathEqualTo(path)))).hasSize(2)
    }

    @Test
    fun `weight endpoints 403 is Forbidden and not retried`() = weightCalls.forEach { (path, call) ->
        server.resetAll()
        server.stubFor(post(urlPathEqualTo(TOKEN_PATH)).willReturn(aResponse().withBody(jwt)))
        server.stubFor(get(urlPathEqualTo(path)).willReturn(aResponse().withStatus(403)))
        assertThatThrownBy { call(client()) }.describedAs(path).isInstanceOf(GarminApiException.Forbidden::class.java)
        assertThat(server.findAll(getRequestedFor(urlPathEqualTo(path)))).hasSize(1)
    }

    @Test
    fun `weight endpoints persistent 429 and 503 become RateLimited after the retries`() = weightCalls.forEach { (path, call) ->
        listOf(429, 503).forEach { status ->
            server.resetAll()
            server.stubFor(post(urlPathEqualTo(TOKEN_PATH)).willReturn(aResponse().withBody(jwt)))
            server.stubFor(get(urlPathEqualTo(path)).willReturn(aResponse().withStatus(status)))
            assertThatThrownBy { call(client()) }.describedAs("$path $status").isInstanceOf(GarminApiException.RateLimited::class.java)
        }
    }

    @Test
    fun `weight endpoints 500 is HttpStatus and 404 is NotFound`() = weightCalls.forEach { (path, call) ->
        server.resetAll()
        server.stubFor(post(urlPathEqualTo(TOKEN_PATH)).willReturn(aResponse().withBody(jwt)))
        server.stubFor(get(urlPathEqualTo(path)).willReturn(aResponse().withStatus(500)))
        assertThatThrownBy { call(client()) }.describedAs(path).isInstanceOfSatisfying(GarminApiException.HttpStatus::class.java) {
            assertThat(it.status).isEqualTo(500)
        }
        server.stubFor(get(urlPathEqualTo(path)).willReturn(aResponse().withStatus(404)))
        assertThatThrownBy { call(client()) }.describedAs(path).isInstanceOf(GarminApiException.NotFound::class.java)
    }

    @Test
    @Timeout(30)
    fun `weight endpoints a body that dribbles past the deadline is a Transport error`() = weightCalls.forEach { (path, call) ->
        server.resetAll()
        server.stubFor(post(urlPathEqualTo(TOKEN_PATH)).willReturn(aResponse().withBody(jwt)))
        server.stubFor(get(urlPathEqualTo(path)).willReturn(aResponse().withBody("x".repeat(200)).withChunkedDribbleDelay(10, 5_000)))
        val config = GarminClientConfig(requestTimeout = Duration.ofMillis(500), minRequestInterval = Duration.ZERO)
        assertThatThrownBy { call(client(config)) }.describedAs(path).isInstanceOf(GarminApiException.Transport::class.java)
    }

    @Test
    fun `weight endpoints an unmappable record is InvalidResponse`() {
        server.stubFor(get(urlPathEqualTo("/weight-service/weight/range/2026-11-16/2026-11-17")).willReturn(aResponse().withBody("""{"dailyWeightSummaries":[{"allWeightMetrics":[{"weight":"heavy"}]}]}""")))
        assertThatThrownBy { client().weightEntries(from, to) }.isInstanceOf(GarminApiException.InvalidResponse::class.java)
        server.stubFor(get(urlPathEqualTo("/goal-service/goal/user/effective/weightgoal/2026-11-16/2026-11-17")).willReturn(aResponse().withBody("""{"userGoals":[{"goalValue":"heavy"}]}""")))
        assertThatThrownBy { client().weightGoals(from, to) }.isInstanceOf(GarminApiException.InvalidResponse::class.java)
    }

    // --- food log (ADR 0022 section 4) ---

    private val foodPath = "/nutrition-service/food/logs/2026-11-16"

    @Test
    fun `foodLog returns the day, its meals and every logged food with its own raw JSON, asking for no goals or images`() {
        stubJson(foodPath, "food-log.json")

        val day = client().foodLog(from)!!

        assertThat(day.summary.dto.mealDate).isEqualTo("2026-11-16")
        assertThat(day.summary.dto.dailyNutritionContent?.calories).isEqualTo(1090)
        assertThat(day.summary.dto.dailyNutritionContent?.protein).isEqualTo(58.0)
        assertThat(day.meals.map { it.meal?.mealName }).containsExactly("Breakfast", "Dinner")
        val foods = day.meals.flatMap { it.loggedFoods }
        assertThat(foods.map { it.dto.logId }).containsExactly("log-0001", "log-0002", "log-0003")
        assertThat(foods[0].dto.foodMetaData?.foodName).isEqualTo("Whole wheat bread")
        assertThat(foods[0].dto.servingQty).isEqualTo(2.0)
        assertThat(foods[0].dto.nutritionContent.calories).describedAs("one serving; servingQty 2 is the multiplier").isEqualTo(80)
        assertThat(foods[0].dto.logTimestamp).isEqualTo(LocalDateTime.parse("2026-11-16T07:55:00"))
        assertThat(foods[2].dto.logCategory).isEqualTo(dev.opencoach.garmin.model.LoggedFoodDTO.LogCategory.QUICK_ADD)
        assertThat(json.readTree(day.summary.rawJson)).isEqualTo(json.readTree(fixture("food-log.json")))
        val expected = json.readTree(fixture("food-log.json"))["mealDetails"].flatMap { it["loggedFoods"].toList() }.map { json.writeValueAsString(it) }
        assertRawJsonMatches(foods.map { it.rawJson }, expected)
        server.verify(
            getRequestedFor(urlPathEqualTo(foodPath)).withQueryParam("includeGoals", equalTo("false")).withQueryParam("includeMedia", equalTo("false")),
        )
    }

    @Test
    fun `foodLog is null for an empty body and has no meals for a day without mealDetails`() {
        server.stubFor(get(urlPathEqualTo(foodPath)).willReturn(aResponse().withStatus(200)))
        assertThat(client().foodLog(from)).isNull()

        server.stubFor(get(urlPathEqualTo(foodPath)).willReturn(aResponse().withBody("""{"mealDate":"2026-11-16","mealDetails":[]}""")))
        val empty = client().foodLog(from)!!
        assertThat(empty.meals).isEmpty()
        assertThat(empty.summary.dto.dailyNutritionContent).isNull()

        server.stubFor(get(urlPathEqualTo(foodPath)).willReturn(aResponse().withBody("""{"mealDate":"2026-11-16"}""")))
        assertThat(client().foodLog(from)!!.meals).isEmpty()
    }

    private val foodCalls: Map<String, (GarminPersonalApiClient) -> Any?> = mapOf(foodPath to { c -> c.foodLog(from) })

    @Test
    fun `foodLog a second 401 is Unauthorized after one token refresh`() = foodCalls.forEach { (path, call) ->
        server.resetAll()
        server.stubFor(post(urlPathEqualTo(TOKEN_PATH)).willReturn(aResponse().withBody(jwt)))
        server.stubFor(get(urlPathEqualTo(path)).willReturn(aResponse().withStatus(401)))
        assertThatThrownBy { call(client()) }.describedAs(path).isInstanceOf(GarminApiException.Unauthorized::class.java)
        assertThat(server.findAll(getRequestedFor(urlPathEqualTo(path)))).hasSize(2)
    }

    @Test
    fun `foodLog 403 is Forbidden and not retried`() = foodCalls.forEach { (path, call) ->
        server.resetAll()
        server.stubFor(post(urlPathEqualTo(TOKEN_PATH)).willReturn(aResponse().withBody(jwt)))
        server.stubFor(get(urlPathEqualTo(path)).willReturn(aResponse().withStatus(403)))
        assertThatThrownBy { call(client()) }.describedAs(path).isInstanceOf(GarminApiException.Forbidden::class.java)
        assertThat(server.findAll(getRequestedFor(urlPathEqualTo(path)))).hasSize(1)
    }

    @Test
    fun `foodLog persistent 429 and 503 become RateLimited after the retries`() = foodCalls.forEach { (path, call) ->
        listOf(429, 503).forEach { status ->
            server.resetAll()
            server.stubFor(post(urlPathEqualTo(TOKEN_PATH)).willReturn(aResponse().withBody(jwt)))
            server.stubFor(get(urlPathEqualTo(path)).willReturn(aResponse().withStatus(status)))
            assertThatThrownBy { call(client()) }.describedAs("$path $status").isInstanceOf(GarminApiException.RateLimited::class.java)
        }
    }

    @Test
    fun `foodLog 500 is HttpStatus and 404 is NotFound`() = foodCalls.forEach { (path, call) ->
        server.resetAll()
        server.stubFor(post(urlPathEqualTo(TOKEN_PATH)).willReturn(aResponse().withBody(jwt)))
        server.stubFor(get(urlPathEqualTo(path)).willReturn(aResponse().withStatus(500)))
        assertThatThrownBy { call(client()) }.describedAs(path).isInstanceOfSatisfying(GarminApiException.HttpStatus::class.java) {
            assertThat(it.status).isEqualTo(500)
        }
        server.stubFor(get(urlPathEqualTo(path)).willReturn(aResponse().withStatus(404)))
        assertThatThrownBy { call(client()) }.describedAs(path).isInstanceOf(GarminApiException.NotFound::class.java)
    }

    @Test
    @Timeout(30)
    fun `foodLog a body that dribbles past the deadline is a Transport error`() = foodCalls.forEach { (path, call) ->
        server.resetAll()
        server.stubFor(post(urlPathEqualTo(TOKEN_PATH)).willReturn(aResponse().withBody(jwt)))
        server.stubFor(get(urlPathEqualTo(path)).willReturn(aResponse().withBody("x".repeat(200)).withChunkedDribbleDelay(10, 5_000)))
        val config = GarminClientConfig(requestTimeout = Duration.ofMillis(500), minRequestInterval = Duration.ZERO)
        assertThatThrownBy { call(client(config)) }.describedAs(path).isInstanceOf(GarminApiException.Transport::class.java)
    }

    @Test
    fun `foodLog an unmappable day or item is InvalidResponse without quoting the value, and so is a body that is not JSON`() {
        server.stubFor(get(urlPathEqualTo(foodPath)).willReturn(aResponse().withBody("""{"mealDate":"2026-11-16","mealDetails":[{"mealNutritionContent":{},"loggedFoods":[{"servingQty":"secret-value"}]}]}""")))
        assertThatThrownBy { client().foodLog(from) }.isInstanceOf(GarminApiException.InvalidResponse::class.java).message().doesNotContain("secret-value")

        server.stubFor(get(urlPathEqualTo(foodPath)).willReturn(aResponse().withBody("""{"mealDate":"2026-11-16","mealDetails":"none"}""")))
        assertThatThrownBy { client().foodLog(from) }.isInstanceOf(GarminApiException.InvalidResponse::class.java)

        server.stubFor(get(urlPathEqualTo(foodPath)).willReturn(aResponse().withBody("<html>")))
        assertThatThrownBy { client().foodLog(from) }.isInstanceOf(GarminApiException.InvalidResponse::class.java)
    }

    @Test
    fun `dailyHeartRate reads calendarDate (D3) and the four timestamps (D5) as strings`() {
        stubJson("/wellness-service/wellness/dailyHeartRate", "daily-heart-rate.json")
        val result = client().dailyHeartRate(to)!!
        assertThat(result.dto.calendarDate).isEqualTo(to)
        assertThat(result.dto.startTimestampGMT).isEqualTo(LocalDateTime.parse("2026-11-16T23:00:00"))
        assertThat(result.dto.endTimestampGMT).isEqualTo(LocalDateTime.parse("2026-11-17T22:59:59"))
        assertThat(result.dto.startTimestampLocal).isEqualTo(LocalDateTime.parse("2026-11-17T00:00:00"))
        assertThat(result.dto.endTimestampLocal).isEqualTo(LocalDateTime.parse("2026-11-17T23:59:59"))
        assertThat(result.dto.heartRateValues!![1]!![1]).isNull() // D6: a minute without a reading
        assertThat(result.dto.restingHeartRate).isEqualTo(49)
        assertThat(result.dto.minHeartRate).isEqualTo(47)
        assertThat(result.dto.maxHeartRate).isEqualTo(121)
        assertThat(result.dto.lastSevenDaysAvgRestingHeartRate).isEqualTo(50)
        assertThat(json.readTree(result.rawJson)).isEqualTo(json.readTree(fixture("daily-heart-rate.json")))
        server.verify(getRequestedFor(urlPathEqualTo("/wellness-service/wellness/dailyHeartRate")).withQueryParam("date", equalTo("2026-11-17")))
    }

    @Test
    fun `dailyHeartRate and fitnessAge with an empty body are null and an empty list body is an empty list`() {
        server.stubFor(get(urlPathEqualTo("/wellness-service/wellness/dailyHeartRate")).willReturn(aResponse().withStatus(200)))
        server.stubFor(get(urlPathEqualTo("/fitnessage-service/fitnessage/v2/2026-11-17")).willReturn(aResponse().withStatus(200)))
        server.stubFor(get(urlPathEqualTo("/usersummary-service/v2/dailysummaries")).willReturn(aResponse().withStatus(200).withBody("{}")))

        assertThat(client().dailyHeartRate(to)).isNull()
        assertThat(client().fitnessAge(to)).isNull()
        assertThat(client().dailySummaries(from, to)).isEmpty()
    }

    /** Calls dailyHeartRate on [body], expecting InvalidResponse; returns the exception and everything written to stderr. */
    private fun failToMap(body: String): Pair<GarminApiException.InvalidResponse, String> {
        server.stubFor(get(urlPathEqualTo("/wellness-service/wellness/dailyHeartRate")).willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(body)))
        val captured = java.io.ByteArrayOutputStream()
        val original = System.err
        System.setErr(java.io.PrintStream(captured, true, Charsets.UTF_8))
        val thrown = try {
            catchThrowable { client().dailyHeartRate(to) }
        } finally {
            System.setErr(original)
        }
        assertThat(thrown).isInstanceOf(GarminApiException.InvalidResponse::class.java)
        return thrown as GarminApiException.InvalidResponse to captured.toString(Charsets.UTF_8)
    }

    private fun warnLines(stderr: String) = stderr.lines().filter { it.contains("WARN") && it.contains("Cannot map") }

    @Test
    fun `a record that cannot be mapped logs one WARN with the type, the path and the shape but no values`() {
        val body = """{"calendarDate":"SENTINEL-DATE-xyz","maxHeartRate":424242,"startTimestampGMT":"SENTINEL-TS-abc",""" +
            """"endTimestampGMT":{"date":"SENTINEL-NESTED","localDate":"x"},"heartRateValues":[[1763335200000,987654]]}"""
        val (thrown, stderr) = failToMap(body)

        val warns = warnLines(stderr)
        assertThat(warns).hasSize(1)
        assertThat(warns.single())
            .contains("DailyHeartRateDTO", "DailyHeartRateDTO[\"calendarDate\"]")
            .contains("calendarDate:string", "maxHeartRate:number", "startTimestampGMT:string")
            .contains("endTimestampGMT:object{date:string,localDate:string}", "heartRateValues:[[number]]")
        val sentinels = listOf("SENTINEL", "424242", "987654", "1763335200000")
        assertThat(stderr).doesNotContain(sentinels)
        assertThat(generateSequence<Throwable>(thrown) { it.cause }.toList()).isNotEmpty().allSatisfy { assertThat(it.message.orEmpty()).doesNotContain(sentinels) }
        assertThat(thrown.cause).isNull()
        assertThat(thrown.message).isEqualTo("Cannot map DailyHeartRateDTO at dev.opencoach.garmin.model.DailyHeartRateDTO[\"calendarDate\"]")
    }

    @Test
    fun `a body that is not valid JSON does not echo its content`() {
        server.stubFor(get(urlPathEqualTo("/wellness-service/wellness/dailyHeartRate")).willReturn(aResponse().withBody("{\"a\": SENTINEL-TOKEN-9}")))
        val thrown = catchThrowable { client().dailyHeartRate(to) }
        assertThat(thrown).isInstanceOf(GarminApiException.InvalidResponse::class.java)
        assertThat(generateSequence(thrown) { it.cause }.toList()).allSatisfy { assertThat(it.message.orEmpty()).doesNotContain("SENTINEL") }
    }

    @Test
    fun `the shape stops at depth 8`() {
        val deep = (1..12).fold("\"SENTINEL-LEAF\"") { inner, i -> "{\"l$i\":$inner}" }
        val (_, stderr) = failToMap("""{"calendarDate":"x","deep":$deep}""")

        val line = warnLines(stderr).single()
        assertThat(line).contains("l12:object{l11:object{").endsWith("l5:object}}}}}}}}").doesNotContain("l4:", "SENTINEL")
    }

    @Test
    fun `a long shape is cut at 4096 code points with a marker and no values`() {
        val fields = (1..600).joinToString(",") { "\"field_number_$it\":\"SENTINEL-$it\"" }
        val (_, stderr) = failToMap("""{"calendarDate":"x",$fields}""")

        val message = warnLines(stderr).single().substringAfter(" - ")
        assertThat(message).endsWith("...(truncated)").doesNotContain("SENTINEL")
        assertThat(message.removeSuffix("...(truncated)").codePointCount(0, message.length - 14)).isEqualTo(4096)
    }

    @Test
    fun `control characters in field names are escaped in the shape`() {
        val (_, stderr) = failToMap("""{"calendarDate":"x","a\nFORGED WARN line":1}""")
        assertThat(warnLines(stderr).single()).contains("a\\u000aFORGED WARN line:number")
    }

    @Test
    fun `fitnessAge reads a single object (D4)`() {
        stubJson("/fitnessage-service/fitnessage/v2/2026-11-17", "fitness-age.json")
        val result = client().fitnessAge(to)!!
        assertThat(result.dto.chronologicalAge).isEqualTo(41)
        assertThat(result.dto.fitnessAge).isEqualTo(33.4)
        assertThat(result.dto.achievableFitnessAge).isEqualTo(29.0)
        assertThat(result.dto.lastUpdated).isEqualTo("2026-11-16T07:00:00.000")
        assertThat(json.readTree(result.rawJson)).isEqualTo(json.readTree(fixture("fitness-age.json")))
    }

    @Test
    fun `heartRateZones`() {
        stubJson("/biometric-service/heartRateZones/v2", "heart-rate-zones.json")
        val result = client().heartRateZones()
        val zones = result[0].dto
        assertThat(zones.sport).isEqualTo(HeartRateZonesDTO.Sport.DEFAULT)
        assertThat(zones.trainingMethod).isEqualTo(HeartRateZonesDTO.TrainingMethod.HR_MAX)
        assertThat(zones.restingHeartRateUsed).isEqualTo(49)
        assertThat(zones.maxHeartRateUsed).isEqualTo(178)
        assertThat(listOf(zones.zone1Floor, zones.zone2Floor, zones.zone3Floor, zones.zone4Floor, zones.zone5Floor))
            .containsExactly(104, 119, 133, 148, 163)
        assertRawJsonMatches(result.map { it.rawJson }, elements("heart-rate-zones.json"))
    }

    @Test
    fun `searchActivities`() {
        stubJson("/activitylist-service/activities/search/activities", "activities-search.json")
        val result = client().searchActivities(from, to, offset = 20, limit = 50)
        val run = result[0].dto
        assertThat(run.activityId).isEqualTo(21000000001L)
        assertThat(run.activityName).isEqualTo("Morning Run")
        assertThat(run.activityType?.typeKey).isEqualTo("running")
        assertThat(run.duration).isEqualTo(3012.7)
        assertThat(run.distance).isEqualTo(10250.4)
        assertThat(run.averageHR).isEqualTo(152.0)
        assertThat(run.maxHR).isEqualTo(174.0)
        assertThat(run.calories).isEqualTo(720.0)
        assertThat(run.aerobicTrainingEffect).isEqualTo(3.4)
        assertThat(run.anaerobicTrainingEffect).isEqualTo(0.8)
        assertThat(run.activityTrainingLoad).isEqualTo(142.6)
        assertThat(run.hrTimeInZone1).isEqualTo(120.5)
        assertThat(run.hrTimeInZone5).isEqualTo(92.0)
        assertThat(run.activityUUID).isEqualTo(java.util.UUID.fromString("6f1c1a52-1c2e-4a5b-9a53-0d7f3b1d9a11")) // a string in the search
        assertThat(run.startTimeLocal).isEqualTo("2026-11-16 07:30:12")
        assertThat(run.startTimeGMT).isEqualTo("2026-11-16 06:30:12")
        assertRawJsonMatches(result.map { it.rawJson }, elements("activities-search.json"))
        server.verify(
            getRequestedFor(urlPathEqualTo("/activitylist-service/activities/search/activities"))
                .withQueryParam("startDate", equalTo("2026-11-16"))
                .withQueryParam("endDate", equalTo("2026-11-17"))
                .withQueryParam("start", equalTo("20"))
                .withQueryParam("limit", equalTo("50")),
        )
    }

    @Test
    fun `activityDetail`() {
        stubJson("/activity-service/activity/21000000001", "activity-detail.json")
        val result = client().activityDetail(21000000001L)
        assertThat(result.dto.activityId).isEqualTo(21000000001L)
        assertThat(result.dto.activityUUID?.uuid).isEqualTo("6f1c1a52-1c2e-4a5b-9a53-0d7f3b1d9a11") // an object in the detail
        assertThat(result.dto.summaryDTO?.recoveryHeartRate).isEqualTo(31)
        assertThat(result.dto.summaryDTO?.trainingEffectLabel).isEqualTo("TEMPO")
        assertThat(result.dto.summaryDTO?.differenceBodyBattery).isEqualTo(-14)
        assertThat(json.readTree(result.rawJson)).isEqualTo(json.readTree(fixture("activity-detail.json")))
    }

    @Test
    fun `downloadActivityFile returns raw bytes and rejects an empty body`() {
        val bytes = byteArrayOf(0x50, 0x4B, 1, 2, 3)
        server.stubFor(get(urlPathEqualTo("/download-service/files/activity/7")).willReturn(aResponse().withBody(bytes)))
        server.stubFor(get(urlPathEqualTo("/download-service/files/activity/8")).willReturn(aResponse().withStatus(200)))

        assertThat(client().downloadActivityFile(7)).isEqualTo(bytes)
        assertThat(server.findAll(getRequestedFor(urlPathEqualTo("/download-service/files/activity/7"))).single().getHeader("Accept"))
            .isEqualTo("application/zip, application/x-zip-compressed, application/octet-stream")
        assertThatThrownBy { client().downloadActivityFile(8) }.isInstanceOf(GarminApiException.InvalidResponse::class.java)
    }

    // --- errors and retries ---

    @Test
    fun `401 refreshes the token and retries once`() {
        server.stubFor(
            get(urlPathEqualTo("/biometric-service/heartRateZones/v2")).inScenario("auth")
                .whenScenarioStateIs(Scenario.STARTED).willReturn(aResponse().withStatus(401)).willSetStateTo("refreshed"),
        )
        server.stubFor(
            get(urlPathEqualTo("/biometric-service/heartRateZones/v2")).inScenario("auth")
                .whenScenarioStateIs("refreshed").willReturn(aResponse().withBody(fixture("heart-rate-zones.json"))),
        )

        assertThat(client().heartRateZones()).hasSize(2)
        assertThat(server.findAll(postRequestedFor(urlPathEqualTo(TOKEN_PATH)))).hasSize(2)
    }

    @Test
    fun `a second 401 is unauthorized`() {
        server.stubFor(get(urlPathEqualTo("/biometric-service/heartRateZones/v2")).willReturn(aResponse().withStatus(401)))

        assertThatThrownBy { client().heartRateZones() }.isInstanceOf(GarminApiException.Unauthorized::class.java)
        assertThat(server.findAll(getRequestedFor(urlPathEqualTo("/biometric-service/heartRateZones/v2")))).hasSize(2)
        assertThat(server.findAll(postRequestedFor(urlPathEqualTo(TOKEN_PATH)))).hasSize(2)
    }

    @Test
    fun `429 honours Retry-After then succeeds`() {
        server.stubFor(
            get(urlPathEqualTo("/biometric-service/heartRateZones/v2")).inScenario("rate")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(429).withHeader("Retry-After", "7")).willSetStateTo("ok"),
        )
        server.stubFor(
            get(urlPathEqualTo("/biometric-service/heartRateZones/v2")).inScenario("rate")
                .whenScenarioStateIs("ok").willReturn(aResponse().withBody(fixture("heart-rate-zones.json"))),
        )

        assertThat(client().heartRateZones()).hasSize(2)
        assertThat(sleeps).containsExactly(Duration.ofSeconds(7))
    }

    @Test
    fun `Retry-After is capped at maxBackoff`() {
        server.stubFor(
            get(urlPathEqualTo("/biometric-service/heartRateZones/v2")).inScenario("cap")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(429).withHeader("Retry-After", "3600")).willSetStateTo("ok"),
        )
        server.stubFor(
            get(urlPathEqualTo("/biometric-service/heartRateZones/v2")).inScenario("cap")
                .whenScenarioStateIs("ok").willReturn(aResponse().withBody("[]")),
        )

        client().heartRateZones()
        assertThat(sleeps).containsExactly(Duration.ofSeconds(60))
    }

    @Test
    fun `persistent 429 backs off exponentially and then throws RateLimited`() {
        server.stubFor(get(urlPathEqualTo("/biometric-service/heartRateZones/v2")).willReturn(aResponse().withStatus(429)))

        assertThatThrownBy { client().heartRateZones() }.isInstanceOf(GarminApiException.RateLimited::class.java)
        assertThat(sleeps).containsExactly(Duration.ofSeconds(2), Duration.ofSeconds(4), Duration.ofSeconds(8))
        assertThat(server.findAll(getRequestedFor(urlPathEqualTo("/biometric-service/heartRateZones/v2")))).hasSize(4)
    }

    @Test
    fun `persistent 503 becomes RateLimited after the retries`() {
        server.stubFor(get(urlPathEqualTo("/biometric-service/heartRateZones/v2")).willReturn(aResponse().withStatus(503).withBody("down")))

        assertThatThrownBy { client(GarminClientConfig(maxRateLimitRetries = 1, minRequestInterval = Duration.ZERO)).heartRateZones() }
            .isInstanceOf(GarminApiException.RateLimited::class.java)
        assertThat(sleeps).containsExactly(Duration.ofSeconds(2))
    }

    @Test
    fun `Retry-After accepts an HTTP date`() {
        server.stubFor(
            get(urlPathEqualTo("/biometric-service/heartRateZones/v2")).inScenario("date")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(429).withHeader("Retry-After", "Wed, 18 Nov 2026 08:00:30 GMT")).willSetStateTo("ok"),
        )
        server.stubFor(
            get(urlPathEqualTo("/biometric-service/heartRateZones/v2")).inScenario("date")
                .whenScenarioStateIs("ok").willReturn(aResponse().withBody("[]")),
        )

        client().heartRateZones()
        assertThat(sleeps).containsExactly(Duration.ofSeconds(30))
    }

    @Test
    fun `403 on a data request is Forbidden and is not retried`() {
        server.stubFor(get(urlPathEqualTo("/activity-service/activity/5")).willReturn(aResponse().withStatus(403)))

        assertThatThrownBy { client().activityDetail(5) }.isInstanceOf(GarminApiException.Forbidden::class.java)
        assertThat(server.findAll(getRequestedFor(urlPathEqualTo("/activity-service/activity/5")))).hasSize(1)
        assertThat(server.findAll(postRequestedFor(urlPathEqualTo(TOKEN_PATH)))).hasSize(1)
    }

    @Test
    @Timeout(20)
    fun `a body that dribbles past the deadline is a Transport error, quickly`() {
        server.stubFor(
            get(urlPathEqualTo("/biometric-service/heartRateZones/v2"))
                .willReturn(aResponse().withBody("x".repeat(200)).withChunkedDribbleDelay(10, 5_000)),
        )
        val config = GarminClientConfig(requestTimeout = Duration.ofMillis(500), minRequestInterval = Duration.ZERO)

        val started = System.nanoTime()
        assertThatThrownBy { client(config).heartRateZones() }.isInstanceOf(GarminApiException.Transport::class.java)

        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(4))
    }

    @Test
    @Timeout(20)
    fun `the token request has the same overall deadline`() {
        server.stubFor(post(urlPathEqualTo(TOKEN_PATH)).willReturn(aResponse().withBody("x".repeat(200)).withChunkedDribbleDelay(10, 5_000)))
        val config = GarminClientConfig(requestTimeout = Duration.ofMillis(500), minRequestInterval = Duration.ZERO)

        val started = System.nanoTime()
        assertThatThrownBy { client(config).heartRateZones() }.isInstanceOf(GarminApiException.Transport::class.java)

        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(4))
    }

    @Test
    fun `the default sleeper surfaces an interrupt as Interrupted and keeps the flag`() {
        stubJson("/biometric-service/heartRateZones/v2", "heart-rate-zones.json")
        // Default sleeper, real clock, long pacing: the second call must sleep before sending.
        val client = GarminPersonalApiClient(
            GarminClientConfig(baseUrl = URI.create(server.loopbackUrl), minRequestInterval = Duration.ofSeconds(30)),
            { "secret-key" },
            clock, // fixed test clock keeps the stubbed token valid; the sleeper stays the default
        )
        client.heartRateZones() // caches the token and starts the pacing window

        Thread.currentThread().interrupt()
        try {
            assertThatThrownBy { client.heartRateZones() }.isInstanceOf(GarminApiException.Interrupted::class.java)
            assertThat(Thread.currentThread().isInterrupted).isTrue()
        } finally {
            Thread.interrupted()
        }
    }

    @Test
    fun `sleepInterruptibly turns an interrupt into Interrupted and re-sets the flag`() {
        Thread.currentThread().interrupt()
        try {
            assertThatThrownBy { sleepInterruptibly(Duration.ofSeconds(30)) }.isInstanceOf(GarminApiException.Interrupted::class.java)
            assertThat(Thread.currentThread().isInterrupted).isTrue()
        } finally {
            Thread.interrupted()
        }
    }

    @Test
    fun `404 is NotFound`() {
        server.stubFor(get(urlPathEqualTo("/download-service/files/activity/9")).willReturn(aResponse().withStatus(404)))
        assertThatThrownBy { client().downloadActivityFile(9) }.isInstanceOf(GarminApiException.NotFound::class.java)
    }

    @Test
    fun `other statuses become HttpStatus with a truncated body`() {
        server.stubFor(get(urlPathEqualTo("/biometric-service/heartRateZones/v2")).willReturn(aResponse().withStatus(500).withBody("x".repeat(2000))))
        assertThatThrownBy { client().heartRateZones() }
            .isInstanceOfSatisfying(GarminApiException.HttpStatus::class.java) {
                assertThat(it.status).isEqualTo(500)
                assertThat(it.body).hasSize(500)
                assertThat(it.message).isEqualTo("HTTP 500") // the body may echo values; it never reaches last_error
            }
    }

    @Test
    fun `unparseable JSON is an invalid response`() {
        server.stubFor(get(urlPathEqualTo("/biometric-service/heartRateZones/v2")).willReturn(aResponse().withBody("<html>")))
        assertThatThrownBy { client().heartRateZones() }.isInstanceOf(GarminApiException.InvalidResponse::class.java)
    }

    @Test
    fun `connection failure is a Transport error`() {
        val closedUrl = CLOSED_LOOPBACK_URL // privileged port 1, never an ephemeral port: nothing answers
        val offline = GarminPersonalApiClient(
            GarminClientConfig(baseUrl = URI.create(closedUrl), minRequestInterval = Duration.ZERO),
            { "secret-key" },
            clock,
            sleeper = { sleeps += it },
        )
        assertThatThrownBy { offline.heartRateZones() }.isInstanceOf(GarminApiException.Transport::class.java)
    }

    @Test
    fun `missing key throws NoApiKey`() {
        val keyless = GarminPersonalApiClient(GarminClientConfig(baseUrl = URI.create(server.loopbackUrl)), { null }, clock)
        assertThatThrownBy { keyless.heartRateZones() }.isInstanceOf(GarminApiException.NoApiKey::class.java)
    }

    @Test
    fun `requests are spaced by minRequestInterval`() {
        server.stubFor(get(urlPathEqualTo("/biometric-service/heartRateZones/v2")).willReturn(aResponse().withBody("[]")))
        val client = client(GarminClientConfig(minRequestInterval = Duration.ofMillis(250)))

        client.heartRateZones()
        assertThat(sleeps).isEmpty()
        client.heartRateZones()
        assertThat(sleeps).containsExactly(Duration.ofMillis(250))

        clock.advance(Duration.ofMillis(100))
        client.heartRateZones()
        assertThat(sleeps).containsExactly(Duration.ofMillis(250), Duration.ofMillis(150))

        clock.advance(Duration.ofSeconds(1))
        client.heartRateZones()
        assertThat(sleeps).hasSize(2)
    }

    @Test
    fun `a clock that steps back an hour never makes the pause longer than minRequestInterval (ADR 0048 R11)`() {
        server.stubFor(get(urlPathEqualTo("/biometric-service/heartRateZones/v2")).willReturn(aResponse().withBody("[]")))
        val client = client(GarminClientConfig(minRequestInterval = Duration.ofMillis(250)))

        client.heartRateZones()
        clock.advance(Duration.ofHours(-1))
        client.heartRateZones()

        assertThat(sleeps).containsExactly(Duration.ofMillis(250))
        // The pacing carries on from the new time: the next request right after waits the whole interval again.
        client.heartRateZones()
        assertThat(sleeps).containsExactly(Duration.ofMillis(250), Duration.ofMillis(250))
    }

    private companion object {
        private val server = loopbackWireMock()

        const val TOKEN_PATH = "/personalapitoken-service/personal-api/personal-api-key/token"

        @JvmStatic
        @AfterAll
        fun stopServer() = server.stop()
    }
}
