package dev.opencoach.app.garmin

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import com.github.tomakehurst.wiremock.client.WireMock.absent
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching
import com.github.tomakehurst.wiremock.matching.StringValuePattern
import dev.opencoach.app.support.CLOSED_LOOPBACK_URL
import dev.opencoach.app.support.FILE_PATH_PATTERN
import dev.opencoach.app.support.FIT_BPMS
import dev.opencoach.app.support.FIT_START
import dev.opencoach.app.support.TOKEN_PATH
import dev.opencoach.app.support.garminFixture
import dev.opencoach.app.support.loopbackUrl
import dev.opencoach.app.support.loopbackWireMock
import dev.opencoach.app.support.stubActivityFile
import dev.opencoach.app.support.stubFixtures
import dev.opencoach.app.support.stubToken
import dev.opencoach.app.support.transactionsWithoutDatabase
import dev.opencoach.core.food.FoodSlot
import dev.opencoach.core.model.BodyBatteryEvent
import dev.opencoach.core.model.BodyBatterySample
import dev.opencoach.core.model.DateRange
import dev.opencoach.core.model.Vo2MaxSport
import dev.opencoach.core.sync.port.GarminSourceException
import dev.opencoach.garmin.ApiKeySupplier
import dev.opencoach.garmin.GarminClientConfig
import dev.opencoach.garmin.GarminPersonalApiClient
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.Assertions.catchThrowable
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.slf4j.LoggerFactory
import org.springframework.transaction.IllegalTransactionStateException
import java.net.URI
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

class GarminClientDataSourceTest {
    private val range = DateRange(LocalDate.parse("2026-11-16"), LocalDate.parse("2026-11-17"))
    private val day1 = LocalDate.parse("2026-11-16")
    private val day2 = LocalDate.parse("2026-11-17")

    @BeforeEach
    fun resetServer() {
        server.resetAll()
        server.stubToken()
        server.stubFixtures()
        server.stubActivityFile()
    }

    private val rejections = mutableListOf<String>()
    private val rejectionStarts = mutableListOf<Instant>()
    private val acceptances = mutableListOf<Instant>()
    private val clock = Clock.fixed(Instant.parse("2026-11-18T10:00:00Z"), ZoneOffset.UTC)

    private fun dataSource(
        apiKey: String? = "secret",
        maxRetries: Int = 0,
        zone: java.time.ZoneId = clock.zone,
        chunks: Int = 0,
        firstTodaySummaryLog: (LocalDate) -> Boolean = { true },
    ): GarminClientDataSource {
        val config = GarminClientConfig(
            baseUrl = URI.create(server.loopbackUrl),
            minRequestInterval = Duration.ZERO,
            maxRateLimitRetries = maxRetries,
            initialBackoff = Duration.ofMillis(1),
        )
        return GarminClientDataSource(
            GarminPersonalApiClient(config, ApiKeySupplier { apiKey }),
            clock,
            zone = zone,
            bodyBatteryChunks = chunks,
            firstTodaySummaryLog = firstTodaySummaryLog,
            onKeyAccepted = { acceptances += it },
            onKeyRejected = { reason, startedAt -> rejections += reason; rejectionStarts += startedAt },
        )
    }

    // --- mapping ---

    @Test
    fun `maps daily summaries with raw json`() {
        val result = dataSource().dailySummaries(range)

        assertThat(result.map { it.date }).containsExactly(day1, day2)
        val first = result.first()
        assertThat(first.restingHeartRate).isEqualTo(50)
        assertThat(first.minHeartRate).isEqualTo(46)
        assertThat(first.maxHeartRate).isEqualTo(158)
        assertThat(first.steps).isEqualTo(11234)
        assertThat(first.stepGoal).isEqualTo(10000)
        assertThat(first.intensityMinutesModerate).isEqualTo(32)
        assertThat(first.intensityMinutesVigorous).isEqualTo(18)
        assertThat(first.raw.json).contains("\"calendarDate\":\"2026-11-16\"").doesNotContain("\n")
        assertThat(listOf(first.totalKcal, first.activeKcal, first.bmrKcal)).describedAs("calories.burnedTotal, burnedActive, burnedResting").containsExactly(2390, 640, 1750)
        assertThat(listOf(result[1].totalKcal, result[1].activeKcal, result[1].bmrKcal)).describedAs("a day without calories").containsOnlyNulls()
    }

    // --- food log (ADR 0022 section 4) ---

    private fun stubFoodLog(body: String?) = server.stubFor(
        get(urlPathMatching("/nutrition-service/food/logs/.*")).willReturn(
            if (body == null) aResponse().withStatus(200) else aResponse().withHeader("Content-Type", "application/json").withBody(body),
        ),
    )

    private fun foodItem(logId: String?, extra: String = "") =
        """{${if (logId == null) "" else "\"logId\":\"$logId\","}"type":"FOOD","servingQty":1.0,"foodMetaData":{"foodName":"x","languageCode":"en","regionCode":"NL"},"nutritionContent":{"calories":100,"numberOfUnits":1.0,"servingUnit":"cup"$extra}}"""

    private fun foodDay(mealJson: String, items: String) =
        """{"mealDate":"2026-11-16","mealDetails":[{"meal":$mealJson,"mealNutritionContent":{},"loggedFoods":[$items]}]}"""

    @Test
    fun `maps the food log to the day totals and one item per logged food, the slot from the meal and the nutrition of the item`() {
        val log = checkNotNull(dataSource().foodLog(day1))

        assertThat(log.day.date).isEqualTo(day1)
        assertThat(listOf(log.day.kcal, log.day.proteinG, log.day.carbsG, log.day.fatG)).containsExactly(1090.0, 58.0, 115.5, 41.2)
        assertThat(log.day.raw.json).contains("\"mealDate\":\"2026-11-16\"").doesNotContain("\n")
        assertThat(log.items.map { it.logId }).containsExactly("log-0001", "log-0002", "log-0003")
        assertThat(log.items.map { it.slot }).containsExactly(FoodSlot.BREAKFAST, FoodSlot.BREAKFAST, FoodSlot.DINNER)
        val bread = log.items.first()
        assertThat(bread.name).isEqualTo("Whole wheat bread")
        assertThat(bread.amount).isEqualTo(2.0)
        assertThat(listOf(bread.kcal, bread.proteinG, bread.carbsG, bread.fatG)).containsExactly(160.0, 6.0, 30.0, 2.0)
        assertThat(bread.raw.json).startsWith("{\"logId\":\"log-0001\"").doesNotContain("\n")
        server.verify(com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor(urlPathEqualTo("/nutrition-service/food/logs/2026-11-16")))
    }

    @Test
    fun `the observed real food log shape, string day bounds and no dailyNutritionContent with empty meals, is an empty day not a failure (ADR 0022 F4, D10)`() {
        stubFoodLog("""{"mealDate":"2026-11-16","dayStartTime":"00:00:00","dayEndTime":"23:59:59","mealDetails":[],"loggedFoodsWithServingSizes":[]}""")

        val log = checkNotNull(dataSource().foodLog(day1))

        assertThat(log.items).isEmpty()
        assertThat(log.day.hasTotals).describedAs("no totals: the stream stores no garmin_food_day row").isFalse()
        assertThat(log.day.date).isEqualTo(day1)
    }

    @Test
    fun `a food log with string day bounds and items maps like one with the spec's objects would`() {
        stubFoodLog(
            """{"mealDate":"2026-11-16","dayStartTime":"00:00:00","dayEndTime":"23:59:59","dailyNutritionContent":{"calories":100,"protein":5.0,"carbs":10.0,"fat":4.0},
               "mealDetails":[{"meal":{"mealName":"Lunch","defaultMealName":"Lunch"},"mealNutritionContent":{},"loggedFoods":[${foodItem("a-1")}]}],"loggedFoodsWithServingSizes":[]}""",
        )

        val log = checkNotNull(dataSource().foodLog(day1))

        assertThat(log.items.map { it.logId }).containsExactly("a-1")
        assertThat(log.day.kcal).isEqualTo(100.0)
    }

    @Test
    fun `a day without a food log, or one without meals, gives no items and an empty body is null`() {
        assertThat(dataSource().foodLog(day2)!!.items).describedAs("the stubbed empty day").isEmpty()
        assertThat(dataSource().foodLog(day2)!!.day.hasTotals).isFalse()

        stubFoodLog(null)
        assertThat(dataSource().foodLog(day1)).isNull()
    }

    @Test
    fun `the slot follows the meal name, the default name wins over a renamed meal, anything else is a snack`() {
        fun slotOf(meal: String): FoodSlot {
            stubFoodLog(foodDay(meal, foodItem("l")))
            return dataSource().foodLog(day1)!!.items.single().slot
        }

        assertThat(slotOf("""{"mealName":"Breakfast"}""")).isEqualTo(FoodSlot.BREAKFAST)
        assertThat(slotOf("""{"mealName":"LUNCH"}""")).isEqualTo(FoodSlot.LUNCH)
        assertThat(slotOf("""{"mealName":"Dinner"}""")).isEqualTo(FoodSlot.DINNER)
        assertThat(slotOf("""{"mealName":"Snacks"}""")).isEqualTo(FoodSlot.SNACK)
        assertThat(slotOf("""{"mealName":"Ontbijt"}""")).isEqualTo(FoodSlot.BREAKFAST)
        assertThat(slotOf("""{"mealName":"Avondeten"}""")).isEqualTo(FoodSlot.DINNER)
        assertThat(slotOf("""{"mealName":"Post-gym feast","defaultMealName":"Lunch"}""")).describedAs("the default name wins").isEqualTo(FoodSlot.LUNCH)
        assertThat(slotOf("""{"mealName":"Second breakfast"}""")).isEqualTo(FoodSlot.BREAKFAST)
        assertThat(slotOf("""{"mealName":"Midnight feast"}""")).describedAs("unknown").isEqualTo(FoodSlot.SNACK)
        assertThat(slotOf("""{"mealName":"x","mealId":1,"mealIndex":1}""")).describedAs("ids are not trusted").isEqualTo(FoodSlot.SNACK)
        stubFoodLog("""{"mealDate":"2026-11-16","mealDetails":[{"mealNutritionContent":{},"loggedFoods":[${foodItem("l")}]}]}""")
        assertThat(dataSource().foodLog(day1)!!.items.single().slot).describedAs("a meal without a meal object").isEqualTo(FoodSlot.SNACK)
    }

    @Test
    fun `a food item without a logId has no key and is skipped, with one WARN that carries only the count`() {
        val logger = LoggerFactory.getLogger(GarminClientDataSource::class.java) as Logger
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        logger.addAppender(appender)
        stubFoodLog(foodDay("""{"mealName":"Lunch"}""", "${foodItem("keep")},${foodItem(null)},${foodItem("")},${foodItem("  ")}"))

        val log = try {
            dataSource().foodLog(day1)
        } finally {
            logger.detachAppender(appender)
        }

        assertThat(log!!.items.map { it.logId }).containsExactly("keep")
        assertThat(appender.list.filter { it.level == Level.WARN }.map { it.formattedMessage }).containsExactly("Skipped 3 food log item(s) without a logId")
    }

    @Test
    fun `an item without kcal or macros is mapped with nulls, it is S1's to judge`() {
        stubFoodLog(
            foodDay(
                """{"mealName":"Lunch"}""",
                """{"logId":"n","type":"RECIPE","servingQty":0.0,"nutritionContent":{"numberOfUnits":1.0,"servingUnit":"cup"},"foodMetaData":{"foodName":"x","languageCode":"en","regionCode":"NL"}}""",
            ),
        )

        val item = dataSource().foodLog(day1)!!.items.single()

        assertThat(listOf(item.kcal, item.proteinG, item.carbsG, item.fatG)).containsOnlyNulls()
        assertThat(item.amount).isEqualTo(0.0)
    }

    @Test
    fun `the food log endpoint translates failures like every other one (http-failure-modes)`() {
        val pattern = "/nutrition-service/food/logs/.*"
        fun stubbed(status: Int) {
            server.resetAll()
            server.stubToken()
            server.stubFor(get(urlPathMatching(pattern)).willReturn(aResponse().withStatus(status).withBody("boom")))
        }
        stubbed(401)
        assertThatThrownBy { dataSource().foodLog(day1) }.describedAs("401").isInstanceOf(GarminSourceException.Unauthorized::class.java)
        stubbed(403)
        assertThatThrownBy { dataSource().foodLog(day1) }.describedAs("403").isInstanceOf(GarminSourceException.Forbidden::class.java)
        stubbed(429)
        assertThatThrownBy { dataSource().foodLog(day1) }.describedAs("429").isInstanceOf(GarminSourceException.RateLimited::class.java)
        stubbed(503)
        assertThatThrownBy { dataSource().foodLog(day1) }.describedAs("503").isInstanceOf(GarminSourceException.RateLimited::class.java)
        stubbed(500)
        assertThatThrownBy { dataSource().foodLog(day1) }.describedAs("500").isInstanceOf(GarminSourceException.Unavailable::class.java)
        stubbed(404)
        assertThatThrownBy { dataSource().foodLog(day1) }.describedAs("404").isInstanceOf(GarminSourceException.NotFound::class.java)
        stubFoodLog("""{"mealDate":"2026-11-16","mealDetails":[{"mealNutritionContent":{},"loggedFoods":[{"servingQty":"secret-value"}]}]}""")
        assertThatThrownBy { dataSource().foodLog(day1) }.describedAs("unmappable").isInstanceOf(GarminSourceException.Unavailable::class.java).message().doesNotContain("secret-value")
    }

    @Test
    @org.junit.jupiter.api.Timeout(30)
    fun `a food log response that stalls past the deadline is Unavailable, not a hang`() {
        server.stubFor(
            get(urlPathMatching("/nutrition-service/food/logs/.*")).willReturn(aResponse().withBody("x".repeat(200)).withChunkedDribbleDelay(10, 5_000)),
        )
        val config = GarminClientConfig(baseUrl = URI.create(server.loopbackUrl), minRequestInterval = Duration.ZERO, requestTimeout = Duration.ofMillis(500))
        val source = GarminClientDataSource(GarminPersonalApiClient(config, ApiKeySupplier { "secret" }), clock, zone = clock.zone)

        assertThatThrownBy { source.foodLog(day1) }.isInstanceOf(GarminSourceException.Unavailable::class.java)
    }

    @Test
    fun `maps sleep score from sleepScores overall`() {
        val result = dataSource().sleep(range)

        assertThat(result).hasSize(2)
        assertThat(result[0].scoreOverall).isEqualTo(82)
        assertThat(result[0].scoreQualifier).isEqualTo("GOOD")
        assertThat(result[0].sleepSeconds).isEqualTo(27300)
        assertThat(result[0].deepSleepSeconds).isEqualTo(5400)
        assertThat(result[0].avgSleepStress).isEqualTo(17.5)
        assertThat(result[1].scoreOverall).isEqualTo(71)
        assertThat(result[1].scoreQualifier).isEqualTo("FAIR")
    }

    @Test
    fun `maps hrv with baseline`() {
        val first = dataSource().hrv(range).first()

        assertThat(first.date).isEqualTo(day1)
        assertThat(first.lastNightAvg).isEqualTo(65)
        assertThat(first.weeklyAvg).isEqualTo(62)
        assertThat(first.status).isEqualTo("BALANCED")
        assertThat(first.baselineLowUpper).isEqualTo(50)
        assertThat(first.baselineBalancedUpper).isEqualTo(72)
    }

    @Test
    fun `computes body battery highest and lowest from the levels`() {
        val record = dataSource().bodyBattery(range).single()

        assertThat(record.date).isEqualTo(day1)
        assertThat(record.charged).isEqualTo(64)
        assertThat(record.drained).isEqualTo(71)
        assertThat(record.highest).isEqualTo(96)
        assertThat(record.lowest).isEqualTo(32)
    }

    @Test
    fun `body battery levels use the descriptor column and fall back to index 1`() {
        stubBodyBattery(
            """[{"date":"2026-11-16","bodyBatteryValuesArray":[[1,"MEASURED",44,2.0],[2,"MEASURED",60,2.0]],""" +
                """"bodyBatteryValueDescriptorDTOList":[{"bodyBatteryValueDescriptorIndex":0,"bodyBatteryValueDescriptorKey":"timestamp"},""" +
                """{"bodyBatteryValueDescriptorIndex":2,"bodyBatteryValueDescriptorKey":"bodyBatteryLevel"}]}]""",
        )
        assertThat(dataSource().bodyBattery(range).single().let { it.highest to it.lowest }).isEqualTo(60 to 44)

        stubBodyBattery("""[{"date":"2026-11-16","bodyBatteryValuesArray":[[1,61]]}]""")
        assertThat(dataSource().bodyBattery(range).single().let { it.highest to it.lowest }).isEqualTo(61 to 61)

        stubBodyBattery("""[{"date":"2026-11-16"}]""")
        assertThat(dataSource().bodyBattery(range).single().let { it.highest to it.lowest }).isEqualTo(null to null)
    }

    @Test
    fun `maps a body battery report whose values are null`() {
        server.stubFor(
            get(urlPathEqualTo("/wellness-service/wellness/bodyBattery/reports/daily"))
                .willReturn(aResponse().withBody(garminFixture("body-battery-null-values.json"))),
        )

        val record = dataSource().bodyBattery(range).single()

        assertThat(record.date).isEqualTo(day2)
        assertThat(record.charged).isEqualTo(0)
        assertThat(record.highest).isNull()
        assertThat(record.lowest).isNull()
    }

    @Test
    fun `maps a stress record whose values are null`() {
        server.stubFor(
            get(urlPathEqualTo("/usersummary-service/stats/stress/daily/2026-11-16/2026-11-17"))
                .willReturn(aResponse().withBody(garminFixture("daily-stress-null-values.json"))),
        )

        val record = dataSource().stress(range).single()

        assertThat(record.date).isEqualTo(day2)
        assertThat(record.overallStressLevel).isNull()
        assertThat(record.restSeconds).isNull()
    }

    @Test
    fun `maps a stress record with null durations to null seconds, not zero (D7)`() {
        server.stubFor(
            get(urlPathEqualTo("/usersummary-service/stats/stress/daily/2026-11-16/2026-11-17"))
                .willReturn(aResponse().withBody(garminFixture("daily-stress-null-durations.json"))),
        )

        val record = dataSource().stress(range).single()

        assertThat(record.overallStressLevel).isEqualTo(31)
        assertThat(record.restSeconds).isEqualTo(19800)
        assertThat(record.lowSeconds).isNull()
        assertThat(record.mediumSeconds).isNull()
        assertThat(record.highSeconds).isNull()
    }

    @Test
    fun `maps sleep with integer epoch-millisecond timestamps and a string calendar date`() {
        val first = dataSource().sleep(range).first()

        assertThat(first.date).isEqualTo(day1)
        assertThat(first.sleepSeconds).isEqualTo(27300)
    }

    private fun stubBodyBattery(body: String) = server.stubFor(
        get(urlPathEqualTo("/wellness-service/wellness/bodyBattery/reports/daily")).willReturn(aResponse().withBody(body)),
    )

    private fun <T> capturingInfo(block: () -> T): Pair<T, List<String>> {
        val logger = LoggerFactory.getLogger(GarminClientDataSource::class.java) as Logger
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        logger.addAppender(appender)
        val result = try {
            block()
        } finally {
            logger.detachAppender(appender)
        }
        return result to appender.list.filter { it.level == Level.INFO }.map { it.formattedMessage }
    }

    private fun bodyBatteryRequests(chunks: StringValuePattern) =
        getRequestedFor(urlPathEqualTo("/wellness-service/wellness/bodyBattery/reports/daily")).withQueryParam("chunks", chunks)

    @Test
    fun `a chunked report keeps each interval's low and high as separate samples`() {
        stubBodyBattery(garminFixture("body-battery-report-chunks.json"))

        // The fixture is a 24-interval day (hourly), 48 points: the request matches it.
        val record = dataSource(chunks = 24).bodyBattery(range).single()

        assertThat(record.samples).hasSize(48)
        assertThat(record.samples.map { it.timestamp }).isSorted()
        // The interval 10:00-11:00 (local) has its high first and its low 59 minutes later: two samples, two timestamps.
        assertThat(record.samples).contains(
            BodyBatterySample(Instant.ofEpochMilli(1794819600000), 82),
            BodyBatterySample(Instant.ofEpochMilli(1794823140000), 70),
        )
        assertThat(record.highest).isEqualTo(96)
        assertThat(record.lowest).isEqualTo(26)
        server.verify(1, bodyBatteryRequests(equalTo("24")))
    }

    @Test
    fun `no chunks parameter is sent when the configured chunks is 0`() {
        stubBodyBattery(garminFixture("body-battery.json"))

        dataSource(chunks = 0).bodyBattery(range)

        server.verify(1, bodyBatteryRequests(absent()))
    }

    @Test
    fun `a null cell in a chunked row is skipped`() {
        stubBodyBattery(
            """[{"date":"2026-11-16","bodyBatteryValuesArray":[[1794783600000,28],[1794787140000,null],[1794787200000,39]],""" +
                """"bodyBatteryValueDescriptorDTOList":[{"bodyBatteryValueDescriptorIndex":0,"bodyBatteryValueDescriptorKey":"timestamp"},""" +
                """{"bodyBatteryValueDescriptorIndex":1,"bodyBatteryValueDescriptorKey":"bodyBatteryLevel"}]}]""",
        )

        val record = dataSource(chunks = 96).bodyBattery(range).single()

        assertThat(record.samples.map { it.level }).containsExactly(28, 39)
    }

    @Test
    fun `the report count line carries counts only`() {
        stubBodyBattery(garminFixture("body-battery-report-chunks.json"))

        val (_, lines) = capturingInfo { dataSource(chunks = 96).bodyBattery(range) }

        assertThat(lines.filter { it.startsWith("Body Battery report") })
            .containsExactly("Body Battery report: chunks=96, days=1, points per day min=48 median=48 max=48")
        // No level, no date, no timestamp, no key or token.
        assertThat(lines.joinToString("\n")).doesNotContain("secret", "2026", "17947", "Bearer", "eyJ")
    }

    @Test
    fun `the count line of a report with an empty values array shows min 0`() {
        stubBodyBattery("""[{"date":"2026-11-16","bodyBatteryValuesArray":[]},{"date":"2026-11-17","bodyBatteryValuesArray":[[1794783600000,28],[1794787140000,38]]}]""")

        val (records, lines) = capturingInfo { dataSource(chunks = 96).bodyBattery(range) }

        assertThat(records.map { it.samples.size }).containsExactly(0, 2)
        assertThat(lines).contains("Body Battery report: chunks=96, days=2, points per day min=0 median=2 max=2")
    }

    @Test
    fun `today's summary maps bodyBattery latestValue and logs only whether it is present, once per day`() {
        val today = """{"calendarDate":"2026-11-18","bodyBattery":{"latestValue":38}}"""
        server.stubFor(get(urlPathEqualTo("/usersummary-service/v2/dailysummaries")).willReturn(aResponse().withBody("""{"data":[$today]}""")))
        val logged = mutableSetOf<LocalDate>()
        val source = dataSource(firstTodaySummaryLog = { logged.add(it) })

        val (summary, first) = capturingInfo { source.dailySummaries(range).single() }
        val (_, second) = capturingInfo { source.dailySummaries(range) }

        assertThat(summary.bodyBatteryLatest).isEqualTo(38)
        assertThat(first).containsExactly("Daily summary of today: bodyBattery.latestValue present")
        assertThat(second).isEmpty()
    }

    @Test
    fun `a today's summary without latestValue maps to null and is logged as absent`() {
        server.stubFor(
            get(urlPathEqualTo("/usersummary-service/v2/dailysummaries"))
                .willReturn(aResponse().withBody("""{"data":[{"calendarDate":"2026-11-18","bodyBattery":{"minValue":20}}]}""")),
        )

        val (summary, lines) = capturingInfo { dataSource().dailySummaries(range).single() }

        assertThat(summary.bodyBatteryLatest).isNull()
        assertThat(lines).containsExactly("Daily summary of today: bodyBattery.latestValue absent")
    }

    @Test
    fun `maps stress durations from milliseconds to whole seconds`() {
        server.stubFor(
            get(urlPathEqualTo("/usersummary-service/v2/dailysummaries")).willReturn(
                aResponse().withBody(
                    """{"data":[{"calendarDate":"2026-11-16","stress":{"restDurationInMillis":30500999,"lowStressDurationInMillis":12000000,""" +
                        """"mediumStressDurationInMillis":999,"highStressDurationInMillis":900000}},{"calendarDate":"2026-11-17"}]}""",
                ),
            ),
        )

        val (first, second) = dataSource().dailySummaries(range)

        assertThat(listOf(first.stressRestSeconds, first.stressLowSeconds, first.stressMediumSeconds, first.stressHighSeconds))
            .containsExactly(30500, 12000, 0, 900)
        assertThat(listOf(second.stressRestSeconds, second.stressLowSeconds, second.stressMediumSeconds, second.stressHighSeconds))
            .containsOnlyNulls()
    }

    @Test
    fun `maps sleep end from epoch milliseconds and the sleep need`() {
        val first = dataSource().sleep(range).first()
        assertThat(first.sleepEnd).isEqualTo(Instant.ofEpochMilli(1794809100000))

        server.stubFor(
            get(urlPathEqualTo("/sleep-service/sleep/dailySleepSummariesByDate")).willReturn(
                aResponse().withBody(
                    """[{"calendarDate":"2026-11-16","sleepEndTimestampGMT":1794809100000,"sleepNeed":{"actual":495,"baseline":510}},""" +
                        """{"calendarDate":"2026-11-17"}]""",
                ),
            ),
        )
        val (with, without) = dataSource().sleep(range)
        assertThat(with.sleepNeedMinutes).isEqualTo(495)
        assertThat(with.sleepNeedBaselineMinutes).isEqualTo(510)
        assertThat(without.sleepEnd).isNull()
        assertThat(without.sleepNeedMinutes).isNull()
        assertThat(without.sleepNeedBaselineMinutes).isNull()
    }

    @Test
    fun `maps body battery samples sorted by timestamp, skipping non-numeric, null or missing cells and null rows, and keeping the last duplicate`() {
        stubBodyBattery(
            """[{"date":"2026-11-16","bodyBatteryValuesArray":[[3000,70],[1000,40],[2000,"x"],["y",50],[1000,41],[4000],[5000,null],null]}]""",
        )

        val samples = dataSource().bodyBattery(range).single().samples

        assertThat(samples).containsExactly(
            BodyBatterySample(Instant.ofEpochMilli(1000), 41),
            BodyBatterySample(Instant.ofEpochMilli(3000), 70),
        )
    }

    @Test
    fun `fractional body battery levels round half up like the V4 backfill, for samples and highest and lowest`() {
        stubBodyBattery(
            """[{"date":"2026-11-16","bodyBatteryValuesArray":[[1000,57.5],[2000,57.4],[3000,10.5],[4000,90.49]]}]""",
        )

        val record = dataSource().bodyBattery(range).single()

        assertThat(record.samples.map { it.level }).containsExactly(58, 57, 11, 90)
        assertThat(record.highest).isEqualTo(90)
        assertThat(record.lowest).isEqualTo(11)
    }

    @Test
    fun `body battery samples use the descriptor columns`() {
        stubBodyBattery(
            """[{"date":"2026-11-16","bodyBatteryValuesArray":[["MEASURED",2000,44],["MEASURED",1000,60]],""" +
                """"bodyBatteryValueDescriptorDTOList":[{"bodyBatteryValueDescriptorIndex":1,"bodyBatteryValueDescriptorKey":"Timestamp"},""" +
                """{"bodyBatteryValueDescriptorIndex":2,"bodyBatteryValueDescriptorKey":"bodyBatteryLevel"}]}]""",
        )

        assertThat(dataSource().bodyBattery(range).single().samples).containsExactly(
            BodyBatterySample(Instant.ofEpochMilli(1000), 60),
            BodyBatterySample(Instant.ofEpochMilli(2000), 44),
        )
    }

    @Test
    fun `maps body battery events with UTC start, duration truncated to seconds, impact and feedback`() {
        stubBodyBattery(
            """[{"date":"2026-11-16","bodyBatteryActivityEvent":[""" +
                """{"eventType":"RECOVERY","eventStartTimeGmt":"2026-11-16T14:10:00.000","timezoneOffset":3600000,"durationInMilliseconds":2999999,"bodyBatteryImpact":12,"feedbackType":"RECOVERY_X","shortFeedback":"RELAXED"},""" +
                """{"eventType":"STRESS","eventStartTimeGmt":"2026-11-16T08:30:00.000","bodyBatteryImpact":-6},""" +
                """{"eventType":"SOMETHING_NEW","eventStartTimeGmt":"2026-11-16T09:00:00.000"}]}]""",
        )

        val events = dataSource().bodyBattery(range).single().events

        assertThat(events).containsExactly(
            BodyBatteryEvent("RECOVERY", Instant.parse("2026-11-16T14:10:00Z"), 2999, 12, "RECOVERY_X", "RELAXED"),
            BodyBatteryEvent("STRESS", Instant.parse("2026-11-16T08:30:00Z"), null, -6, null, null),
            BodyBatteryEvent("SOMETHING_NEW", Instant.parse("2026-11-16T09:00:00Z"), null, null, null, null),
        )
    }

    @Test
    fun `the body battery fixture event maps`() {
        assertThat(dataSource().bodyBattery(range).single().events).containsExactly(
            BodyBatteryEvent("ACTIVITY", Instant.parse("2026-11-16T17:00:00Z"), 3000, -12, "EXERCISE_TRAINING_EFFECT_3", "HARD_WORKOUT"),
        )
    }

    @Test
    fun `body battery events without type or start are skipped with one WARN that carries the count and no values`() {
        stubBodyBattery(
            """[{"date":"2026-11-16","bodyBatteryActivityEvent":[""" +
                """{"eventType":"SECRET-TYPE-ONLY","durationInMilliseconds":424242},""" +
                """{"eventStartTimeGmt":"2026-11-16T14:10:00.000","shortFeedback":"SECRET-FEEDBACK"},""" +
                """{"eventType":"RECOVERY","eventStartTimeGmt":"2026-11-16T15:00:00.000"}]}]""",
        )
        val logger = LoggerFactory.getLogger(GarminClientDataSource::class.java) as Logger
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        logger.addAppender(appender)

        val events = try {
            dataSource().bodyBattery(range).single().events
        } finally {
            logger.detachAppender(appender)
        }

        assertThat(events.map { it.type }).containsExactly("RECOVERY")
        val warns = appender.list.filter { it.level == Level.WARN && it.formattedMessage.contains("body battery event") }
        assertThat(warns).hasSize(1)
        assertThat(warns.single().formattedMessage).contains("Skipped 2 ").doesNotContain("SECRET", "424242", "2026-11-16")
    }

    @Test
    fun `body battery without events has none`() {
        stubBodyBattery("""[{"date":"2026-11-16"}]""")
        assertThat(dataSource().bodyBattery(range).single().events).isEmpty()
    }

    @Test
    fun `body battery without a values array has no samples`() {
        stubBodyBattery("""[{"date":"2026-11-16"}]""")
        assertThat(dataSource().bodyBattery(range).single().samples).isEmpty()
    }

    @Test
    fun `maps stress values in seconds`() {
        val result = dataSource().stress(range)

        assertThat(result).hasSize(2)
        assertThat(result[0].overallStressLevel).isEqualTo(28)
        assertThat(result[0].restSeconds).isEqualTo(21000)
        assertThat(result[0].lowSeconds).isEqualTo(18000)
        assertThat(result[0].mediumSeconds).isEqualTo(6000)
        assertThat(result[0].highSeconds).isEqualTo(1200)
        assertThat(result[1].overallStressLevel).isEqualTo(32) // 31.5 rounds half up
    }

    @Test
    fun `maps one vo2max record per sport block using the block date`() {
        val result = dataSource().vo2Max(range)

        assertThat(result.map { Triple(it.date, it.sport, it.value) }).containsExactly(
            Triple(day1, Vo2MaxSport.GENERIC, 52.0),
            Triple(day1, Vo2MaxSport.CYCLING, 49.0),
            Triple(day2, Vo2MaxSport.GENERIC, 52.0),
        )
        assertThat(result.first().preciseValue).isEqualTo(52.3)
    }

    @Test
    fun `an unparseable date in a mapped record becomes Unavailable without the value anywhere in the chain`() {
        server.stubFor(
            get(urlPathEqualTo("/sleep-service/sleep/dailySleepSummariesByDate"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("""[{"calendarDate":"SENTINEL-DAY-77q"}]""")),
        )

        val thrown = catchThrowable { dataSource().sleep(DateRange(day1, day2)) }

        assertThat(thrown).isInstanceOf(GarminSourceException.Unavailable::class.java)
        assertThat(generateSequence<Throwable>(thrown) { it.cause }.toList()).allSatisfy { assertThat(it.message.orEmpty()).doesNotContain("SENTINEL") }
    }

    @Test
    fun `a record that cannot be mapped becomes Unavailable without the offending value anywhere in the chain`() {
        server.stubFor(
            get(urlPathEqualTo("/wellness-service/wellness/dailyHeartRate"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("""{"calendarDate":"SENTINEL-DATE-xyz","maxHeartRate":424242}""")),
        )

        val thrown = catchThrowable { dataSource().dailyHeartRate(day2) }

        assertThat(thrown).isInstanceOf(GarminSourceException.Unavailable::class.java)
        // SyncService stores the message as sync_state.last_error and exposes it on /api/sync/status.
        assertThat(generateSequence<Throwable>(thrown) { it.cause }.toList()).allSatisfy { assertThat(it.message.orEmpty()).doesNotContain("SENTINEL", "424242") }
        assertThat(thrown.message).contains("DailyHeartRateDTO", "calendarDate")
    }

    @Test
    fun `maps daily heart rate fitness age and heart rate zones`() {
        val source = dataSource()

        val hr = source.dailyHeartRate(day2)!!
        assertThat(hr.date).isEqualTo(day2)
        assertThat(hr.restingHeartRate).isEqualTo(49)
        assertThat(hr.maxHeartRate).isEqualTo(121)
        assertThat(hr.lastSevenDaysAvgRestingHeartRate).isEqualTo(50)

        val age = source.fitnessAge(day2)!!
        assertThat(age.date).isEqualTo(day2)
        assertThat(age.fitnessAge).isEqualTo(33.4)
        assertThat(age.chronologicalAge).isEqualTo(41)

        val zones = source.heartRateZones()
        assertThat(zones.map { it.sport }).startsWith("DEFAULT")
        assertThat(zones.first().zoneFloors).containsExactly(104, 119, 133, 148, 163)
        assertThat(zones.first().maxHeartRateUsed).isEqualTo(178)
    }

    @Test
    fun `maps activities with utc start time and hr zones`() {
        val page = dataSource().activities(range, 0, 100)
        val result = page.activities
        assertThat(page.fetched).isEqualTo(2)

        assertThat(result.map { it.activityId }).containsExactly(21000000001, 21000000002)
        val run = result.first()
        assertThat(run.name).isEqualTo("Morning Run")
        assertThat(run.typeKey).isEqualTo("running")
        assertThat(run.startTimeLocal).isEqualTo(LocalDateTime.parse("2026-11-16T07:30:12"))
        assertThat(run.startTime).isEqualTo(Instant.parse("2026-11-16T06:30:12Z"))
        assertThat(run.durationSeconds).isEqualTo(3012.7)
        assertThat(run.averageHeartRate).isEqualTo(152.0)
        assertThat(run.trainingLoad).isEqualTo(142.6)
        assertThat(run.hrTimeInZoneSeconds).containsExactly(120.5, 600.0, 1500.2, 700.0, 92.0)
    }

    @Test
    fun `maps activity detail`() {
        val detail = dataSource().activityDetail(21000000001)

        assertThat(detail.activityId).isEqualTo(21000000001)
        assertThat(detail.recoveryHeartRate).isEqualTo(31)
        assertThat(detail.trainingEffectLabel).isEqualTo("TEMPO")
        assertThat(detail.bodyBatteryDifference).isEqualTo(-14.0)
    }

    @Test
    fun `activity file goes download to zip to fit to heart rate samples`() {
        val file = dataSource().activityFile(21000000001)

        assertThat(file.activityId).isEqualTo(21000000001)
        assertThat(file.fitBytes).isNotEmpty()
        assertThat(file.heartRate.map { it.bpm }).isEqualTo(FIT_BPMS)
        assertThat(file.heartRate.first().timestamp).isEqualTo(FIT_START)
    }

    @Test
    fun `skips records without a natural key`() {
        server.stubFor(
            get(urlPathEqualTo("/usersummary-service/stats/stress/daily/2026-11-16/2026-11-17")).willReturn(
                aResponse().withBody("""[{"values":{"overallStressLevel":10}},{"calendarDate":"2026-11-17","values":{"overallStressLevel":20}}]"""),
            ),
        )
        server.stubFor(
            get(urlPathEqualTo("/metrics-service/metrics/maxmet/daily/2026-11-16/2026-11-17")).willReturn(
                aResponse().withBody("""[{"generic":{"vo2MaxValue":50.0},"cycling":{"calendarDate":"2026-11-17","vo2MaxValue":45.0}}]"""),
            ),
        )
        server.stubFor(
            get(urlPathMatching("/activitylist-service/activities/search/activities")).willReturn(
                aResponse().withBody("""[{"activityName":"no id"},{"activityId":5,"activityName":"ok"}]"""),
            ),
        )

        val source = dataSource()
        assertThat(source.stress(range).map { it.date }).containsExactly(day2)
        assertThat(source.vo2Max(range).map { it.sport }).containsExactly(Vo2MaxSport.CYCLING)
        val page = source.activities(range, 0, 10)
        assertThat(page.activities.map { it.activityId }).containsExactly(5L)
        assertThat(page.fetched).describedAs("raw element count, including the id-less record").isEqualTo(2)
    }

    @Test
    fun `maps weigh-ins with the instant, Garmin's calendar date, the kilograms and the composition, and keeps the entry's raw JSON`() {
        val result = dataSource().weight(range)

        assertThat(result).hasSize(3)
        val first = result[0]
        assertThat(first.timestamp).isEqualTo(Instant.parse("2026-11-16T06:30:00Z"))
        assertThat(first.date).isEqualTo(day1)
        assertThat(first.weightKg).isEqualTo(84.9)
        assertThat(first.bmi).isEqualTo(26.1)
        assertThat(first.bodyFatPct).isEqualTo(20.1)
        assertThat(first.muscleMass).isEqualTo(39000.0)
        assertThat(first.bodyWaterPct).describedAs("ADR 0037 C1: bodyWater is a percentage").isEqualTo(55.2)
        assertThat(result[1].bodyWaterPct).isNull()
        assertThat(first.raw.json).contains("\"weight\":84900.0").doesNotContain("\n")
        assertThat(result[1].timestamp).isEqualTo(Instant.parse("2026-11-16T19:10:00Z"))
        assertThat(result[1].date).describedAs("two entries on one day").isEqualTo(day1)
        assertThat(result[2].date).isEqualTo(day2)
        assertThat(result[2].bmi).isNull()
        assertThat(result[2].muscleMass).isNull()
    }

    /** D12, ADR 0048 R42 (issue #303). */
    @Test
    fun `a body measurement of zero is not measured, per value, and the weigh-in itself is kept`() {
        server.stubFor(
            get(urlPathMatching("/weight-service/weight/range/.*")).willReturn(
                aResponse().withBody(
                    """{"dailyWeightSummaries":[{"allWeightMetrics":[
                        {"timestampGMT":1794810600000,"calendarDate":"2026-11-16","weight":84000.0,"bodyFat":0.0,"bodyWater":0.0,"muscleMass":0},
                        {"timestampGMT":1794814200000,"calendarDate":"2026-11-16","weight":83900.0,"bodyFat":19.8,"bodyWater":0.0,"muscleMass":38900}]}]}""",
                ),
            ),
        )

        val (none, partly) = dataSource().weight(range)

        assertThat(listOf(none.bodyFatPct, none.muscleMass, none.bodyWaterPct)).containsOnlyNulls()
        assertThat(none.weightKg).isEqualTo(84.0)
        assertThat(none.raw.json).contains("\"bodyFat\":0.0")
        assertThat(listOf(partly.bodyFatPct, partly.muscleMass, partly.bodyWaterPct)).containsExactly(19.8, 38900.0, null)
    }

    @Test
    fun `weigh-ins without an instant, a calendar date or a weight are skipped`() {
        server.stubFor(
            get(urlPathMatching("/weight-service/weight/range/.*")).willReturn(
                aResponse().withBody(
                    """{"dailyWeightSummaries":[{"allWeightMetrics":[
                        {"calendarDate":"2026-11-16","weight":84000.0},
                        {"timestampGMT":1794810600000,"weight":84000.0},
                        {"timestampGMT":1794810600000,"calendarDate":"2026-11-16"},
                        {"timestampGMT":1794814200000,"calendarDate":"2026-11-16","weight":83900.0}]}]}""",
                ),
            ),
        )

        val logger = LoggerFactory.getLogger(GarminClientDataSource::class.java) as Logger
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        logger.addAppender(appender)

        val weights = try {
            dataSource().weight(range).map { it.weightKg }
        } finally {
            logger.detachAppender(appender)
        }

        assertThat(weights).containsExactly(83.9)
        val warns = appender.list.filter { it.level == Level.WARN }.map { it.formattedMessage }
        assertThat(warns.filter { it.contains("without a weight value") }).hasSize(1)
        assertThat(warns.filter { it.contains("natural key") }).hasSize(2)
    }

    @Test
    fun `a day in the weight fixture that has no entries gives no weigh-in`() {
        server.stubFor(get(urlPathMatching("/weight-service/weight/range/.*")).willReturn(aResponse().withStatus(200)))

        assertThat(dataSource().weight(range)).isEmpty()
    }

    @Test
    fun `maps the weight goal in grams with its dates, category and own raw JSON`() {
        val goal = checkNotNull(dataSource().weightGoal(day2))

        assertThat(goal.goalGrams).isEqualTo(80000.0)
        assertThat(goal.startDate).isEqualTo(LocalDate.parse("2026-09-01"))
        assertThat(goal.endDate).isEqualTo(LocalDate.parse("2027-03-01"))
        assertThat(goal.category).isEqualTo("MANUAL")
        assertThat(goal.raw.json).contains("\"goalValue\":80000.0").doesNotContain("\"userGoals\"")
        server.verify(com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor(urlPathEqualTo("/goal-service/goal/user/effective/weightgoal/2026-11-17/2027-11-17")))
    }

    @Test
    fun `of several weight goals the one that started last wins, and other goal types or goals without a value are ignored`() {
        server.stubFor(
            get(urlPathMatching("/goal-service/goal/user/effective/weightgoal/.*")).willReturn(
                aResponse().withBody(
                    """{"userGoals":[
                        {"userGoalType":"WEIGHT_GRAMS","goalValue":70000.0,"startDate":"2026-01-01"},
                        {"userGoalType":"WEIGHT_GRAMS","goalValue":75000.0,"startDate":"2026-06-01"},
                        {"userGoalType":"WEIGHT_GRAMS","startDate":"2026-10-01"},
                        {"userGoalType":"WEIGHT_GRAMS","goalValue":72000.0,"startDate":"2026-03-01"}]}""",
                ),
            ),
        )

        assertThat(dataSource().weightGoal(day2)?.goalGrams).isEqualTo(75000.0)
    }

    @Test
    fun `a weight goal that only starts after today is ignored, a goal without a start date is in effect (R12)`() {
        server.stubFor(
            get(urlPathMatching("/goal-service/goal/user/effective/weightgoal/.*")).willReturn(
                aResponse().withBody(
                    """{"userGoals":[
                        {"userGoalType":"WEIGHT_GRAMS","goalValue":75000.0,"startDate":"2026-06-01"},
                        {"userGoalType":"WEIGHT_GRAMS","goalValue":60000.0,"startDate":"2027-01-01"}]}""",
                ),
            ),
        )
        assertThat(dataSource().weightGoal(day2)?.goalGrams).isEqualTo(75000.0)

        server.stubFor(
            get(urlPathMatching("/goal-service/goal/user/effective/weightgoal/.*")).willReturn(
                aResponse().withBody(
                    """{"userGoals":[
                        {"userGoalType":"WEIGHT_GRAMS","goalValue":60000.0,"startDate":"2027-01-01"},
                        {"userGoalType":"WEIGHT_GRAMS","goalValue":71000.0}]}""",
                ),
            ),
        )
        assertThat(dataSource().weightGoal(day2)?.goalGrams).isEqualTo(71000.0)

        server.stubFor(
            get(urlPathMatching("/goal-service/goal/user/effective/weightgoal/.*")).willReturn(
                aResponse().withBody("""{"userGoals":[{"userGoalType":"WEIGHT_GRAMS","goalValue":60000.0,"startDate":"2027-01-01"}]}"""),
            ),
        )
        assertThat(dataSource().weightGoal(day2)).isNull()
    }

    private fun twoGoals(a: String, b: String) = server.stubFor(
        get(urlPathMatching("/goal-service/goal/user/effective/weightgoal/.*")).willReturn(
            aResponse().withBody(
                """{"userGoals":[
                    {"userGoalType":"WEIGHT_GRAMS","goalValue":70000.0,"startDate":"2026-09-01",$a},
                    {"userGoalType":"WEIGHT_GRAMS","goalValue":71000.0,"startDate":"2026-09-01",$b}]}""",
            ),
        ),
    )

    @Test
    fun `of two goals with the same start date the one updated last wins, whatever format and day the update dates have (R12)`() {
        val afternoon = Instant.parse("2026-10-01T15:00:00Z").toEpochMilli()
        // Same day, different formats and hours: only the time of day tells them apart, and the later one is listed second.
        twoGoals("\"updateDate\":\"2026-10-01T09:00:00\"", "\"updateDate\":\"$afternoon\"")
        assertThat(dataSource().weightGoal(day2)?.goalGrams).describedAs("same day, the epoch afternoon is later").isEqualTo(71000.0)

        // Different days: the later one is listed first.
        twoGoals("\"updateDate\":\"$afternoon\"", "\"updateDate\":\"2026-09-30T23:00:00\"")
        assertThat(dataSource().weightGoal(day2)?.goalGrams).describedAs("a later day wins however it is written").isEqualTo(70000.0)

        // Same calendar day in the sync zone (2026-10-02), 23:30Z against a local 00:30 that is 22:30Z: full precision decides.
        val amsterdam = java.time.ZoneId.of("Europe/Amsterdam")
        twoGoals("\"updateDate\":\"2026-10-01T23:30:00Z\"", "\"updateDate\":\"2026-10-02T00:30:00\"")
        assertThat(dataSource(zone = amsterdam).weightGoal(day2)?.goalGrams).describedAs("23:30Z is after 00:30 local = 22:30Z").isEqualTo(70000.0)
        twoGoals("\"updateDate\":\"2026-10-02T00:30:00\"", "\"updateDate\":\"2026-10-01T23:30:00Z\"")
        assertThat(dataSource(zone = amsterdam).weightGoal(day2)?.goalGrams).isEqualTo(71000.0)

        // An update date that is absent loses against one that is present.
        twoGoals("\"goalName\":\"a\"", "\"updateDate\":\"2026-10-01T09:00:00\"")
        assertThat(dataSource().weightGoal(day2)?.goalGrams).isEqualTo(71000.0)
    }

    private fun goalDates(vararg fields: String) = server.stubFor(
        get(urlPathMatching("/goal-service/goal/user/effective/weightgoal/.*")).willReturn(
            aResponse().withBody("""{"userGoals":[{"userGoalType":"WEIGHT_GRAMS","goalValue":75000.0,${fields.joinToString(",")}}]}"""),
        ),
    )

    @Test
    fun `goal dates are parsed from an ISO date, an ISO date-time with or without offset, and epoch milliseconds (D9)`() {
        // 2026-09-01T23:30Z is already 2026-09-02 in the sync zone; the clock of this test runs in UTC.
        val epoch = Instant.parse("2026-09-01T23:30:00Z").toEpochMilli()
        goalDates("\"startDate\":\"2026-09-01\"", "\"endDate\":\"2027-03-01T10:00:00\"")
        dataSource().weightGoal(day2).let {
            assertThat(it?.startDate).isEqualTo(LocalDate.parse("2026-09-01"))
            assertThat(it?.endDate).isEqualTo(LocalDate.parse("2027-03-01"))
        }
        goalDates("\"startDate\":\"$epoch\"", "\"endDate\":\"2027-03-01T23:30:00+00:00\"")
        dataSource().weightGoal(day2).let {
            assertThat(it?.startDate).isEqualTo(LocalDate.parse("2026-09-01"))
            assertThat(it?.endDate).isEqualTo(LocalDate.parse("2027-03-01"))
        }
        goalDates("\"startDate\":\"2026-09-01T08:00:00Z\"", "\"endDate\":null")
        dataSource().weightGoal(day2).let {
            assertThat(it?.startDate).isEqualTo(LocalDate.parse("2026-09-01"))
            assertThat(it?.endDate).isNull()
        }
    }

    @Test
    fun `goal dates with an instant are converted to the sync zone, not the clock zone`() {
        val amsterdam = java.time.ZoneId.of("Europe/Amsterdam")
        val epoch = Instant.parse("2026-09-01T23:30:00Z").toEpochMilli()
        goalDates("\"startDate\":\"$epoch\"", "\"endDate\":\"2027-03-01T23:30:00Z\"")

        val goal = dataSource(zone = amsterdam).weightGoal(day2)

        assertThat(goal?.startDate).isEqualTo(LocalDate.parse("2026-09-02"))
        assertThat(goal?.endDate).isEqualTo(LocalDate.parse("2027-03-02"))
    }

    @Test
    fun `an unparseable goal date is absent with a WARN that does not contain the value, the goal stays in effect`() {
        val logger = LoggerFactory.getLogger(GarminClientDataSource::class.java) as Logger
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        logger.addAppender(appender)
        goalDates("\"startDate\":\"next-tuesday-secret\"", "\"endDate\":\"\"")

        val goal = try {
            dataSource().weightGoal(day2)
        } finally {
            logger.detachAppender(appender)
        }

        assertThat(goal?.goalGrams).isEqualTo(75000.0)
        assertThat(goal?.startDate).isNull()
        val warns = appender.list.filter { it.level == Level.WARN }.map { it.formattedMessage }
        assertThat(warns).hasSize(1)
        assertThat(warns.single()).contains("startDate").doesNotContain("secret").doesNotContain("tuesday")
    }

    @Test
    fun `no weight goal at Garmin is null`() {
        server.stubFor(get(urlPathMatching("/goal-service/goal/user/effective/weightgoal/.*")).willReturn(aResponse().withBody("""{"userGoals":[],"userGoalRanges":[]}""")))
        assertThat(dataSource().weightGoal(day2)).isNull()

        server.stubFor(get(urlPathMatching("/goal-service/goal/user/effective/weightgoal/.*")).willReturn(aResponse().withStatus(200)))
        assertThat(dataSource().weightGoal(day2)).isNull()
    }

    @Test
    fun `the weight endpoints translate failures like every other one (http-failure-modes)`() {
        val calls: Map<String, (GarminClientDataSource) -> Any?> = mapOf(
            "/weight-service/weight/range/.*" to { s -> s.weight(range) },
            "/goal-service/goal/user/effective/weightgoal/.*" to { s -> s.weightGoal(day2) },
        )
        fun stubbed(pattern: String, status: Int) {
            server.resetAll()
            server.stubToken()
            server.stubFor(get(urlPathMatching(pattern)).willReturn(aResponse().withStatus(status).withBody("boom")))
        }

        calls.forEach { (pattern, call) ->
            stubbed(pattern, 401)
            assertThatThrownBy { call(dataSource()) }.describedAs("$pattern 401").isInstanceOf(GarminSourceException.Unauthorized::class.java)
            stubbed(pattern, 403)
            assertThatThrownBy { call(dataSource()) }.describedAs("$pattern 403").isInstanceOf(GarminSourceException.Forbidden::class.java)
            stubbed(pattern, 429)
            assertThatThrownBy { call(dataSource()) }.describedAs("$pattern 429").isInstanceOf(GarminSourceException.RateLimited::class.java)
            stubbed(pattern, 503)
            assertThatThrownBy { call(dataSource()) }.describedAs("$pattern 503").isInstanceOf(GarminSourceException.RateLimited::class.java)
            stubbed(pattern, 500)
            assertThatThrownBy { call(dataSource()) }.describedAs("$pattern 500").isInstanceOf(GarminSourceException.Unavailable::class.java)
            stubbed(pattern, 404)
            assertThatThrownBy { call(dataSource()) }.describedAs("$pattern 404").isInstanceOf(GarminSourceException.NotFound::class.java)
        }
    }

    @Test
    @org.junit.jupiter.api.Timeout(30)
    fun `a weight response that stalls past the deadline is Unavailable, not a hang`() {
        server.stubFor(
            get(urlPathMatching("/weight-service/weight/range/.*")).willReturn(aResponse().withBody("x".repeat(200)).withChunkedDribbleDelay(10, 5_000)),
        )
        val config = GarminClientConfig(baseUrl = URI.create(server.loopbackUrl), minRequestInterval = Duration.ZERO, requestTimeout = Duration.ofMillis(500))
        val source = GarminClientDataSource(GarminPersonalApiClient(config, ApiKeySupplier { "secret" }), clock, zone = clock.zone)

        assertThatThrownBy { source.weight(range) }.isInstanceOf(GarminSourceException.Unavailable::class.java)
    }

    // --- exception translation ---

    @Test
    fun `no api key is unauthorized`() {
        assertThatThrownBy { dataSource(apiKey = null).sleep(range) }.isInstanceOf(GarminSourceException.Unauthorized::class.java)
    }

    @Test
    fun `rejected key at the token endpoint is unauthorized`() {
        server.stubFor(post(urlPathEqualTo(TOKEN_PATH)).willReturn(aResponse().withStatus(401)))

        assertThatThrownBy { dataSource().sleep(range) }.isInstanceOf(GarminSourceException.Unauthorized::class.java)
    }

    @Test
    fun `persistent 401 on data is unauthorized`() {
        server.stubFor(get(urlPathMatching("/sleep-service/.*")).willReturn(aResponse().withStatus(401)))

        assertThatThrownBy { dataSource().sleep(range) }.isInstanceOf(GarminSourceException.Unauthorized::class.java)
    }

    @Test
    fun `429 is rate limited`() {
        server.stubFor(get(urlPathMatching("/sleep-service/.*")).willReturn(aResponse().withStatus(429)))

        assertThatThrownBy { dataSource().sleep(range) }.isInstanceOf(GarminSourceException.RateLimited::class.java)
    }

    @Test
    fun `403 on a data request is forbidden, not unauthorized`() {
        server.stubFor(get(urlPathMatching(FILE_PATH_PATTERN)).willReturn(aResponse().withStatus(403)))
        server.stubFor(get(urlPathMatching("/activity-service/activity/.*")).willReturn(aResponse().withStatus(403)))

        val source = dataSource()
        assertThatThrownBy { source.activityFile(1) }.isInstanceOf(GarminSourceException.Forbidden::class.java)
        assertThatThrownBy { source.activityDetail(1) }.isInstanceOf(GarminSourceException.Forbidden::class.java)
    }

    @Test
    fun `403 at the token endpoint is unauthorized`() {
        server.stubFor(post(urlPathEqualTo(TOKEN_PATH)).willReturn(aResponse().withStatus(403)))

        assertThatThrownBy { dataSource().sleep(range) }.isInstanceOf(GarminSourceException.Unauthorized::class.java)
    }

    @Test
    fun `404 is not found`() {
        server.stubFor(get(urlPathMatching(FILE_PATH_PATTERN)).willReturn(aResponse().withStatus(404)))

        assertThatThrownBy { dataSource().activityFile(1) }.isInstanceOf(GarminSourceException.NotFound::class.java)
    }

    @Test
    fun `server errors and garbage are unavailable`() {
        server.stubFor(get(urlPathMatching("/sleep-service/.*")).willReturn(aResponse().withStatus(500).withBody("boom")))
        server.stubFor(get(urlPathMatching("/hrv-service/.*")).willReturn(aResponse().withBody("not json")))
        server.stubFor(get(urlPathMatching(FILE_PATH_PATTERN)).willReturn(aResponse().withBody("not a zip")))

        val source = dataSource()
        assertThatThrownBy { source.sleep(range) }.isInstanceOf(GarminSourceException.Unavailable::class.java)
        assertThatThrownBy { source.hrv(range) }.isInstanceOf(GarminSourceException.Unavailable::class.java)
        assertThatThrownBy { source.activityFile(1) }.isInstanceOf(GarminSourceException.Unavailable::class.java)
    }

    @Test
    fun `an interrupted client call is Interrupted`() {
        server.stubFor(get(urlPathMatching("/sleep-service/.*")).willReturn(aResponse().withStatus(429)))
        val source = GarminClientDataSource(
            GarminPersonalApiClient(
                GarminClientConfig(baseUrl = URI.create(server.loopbackUrl), minRequestInterval = Duration.ZERO, initialBackoff = Duration.ofSeconds(30)),
                ApiKeySupplier { "secret" },
            ),
            clock,
            zone = clock.zone,
        )
        Thread.currentThread().interrupt()
        try {
            assertThatThrownBy { source.sleep(range) }.isInstanceOf(GarminSourceException.Interrupted::class.java)
        } finally {
            Thread.interrupted()
        }
    }

    @Test
    fun `unreachable server is unavailable`() {
        // Port 1 on the loopback literal: privileged, never handed out as an ephemeral port, so nothing answers.
        val closedUrl = CLOSED_LOOPBACK_URL
        val source = GarminClientDataSource(
            GarminPersonalApiClient(
                GarminClientConfig(baseUrl = URI.create(closedUrl), minRequestInterval = Duration.ZERO, maxRateLimitRetries = 0, initialBackoff = Duration.ofMillis(1)),
                ApiKeySupplier { "secret" },
            ),
            clock,
            zone = clock.zone,
        )

        assertThatThrownBy { source.sleep(range) }.isInstanceOf(GarminSourceException.Unavailable::class.java)
    }

    // --- rejection callback (ADR 0002 section 3) ---

    @Test
    fun `a key Garmin rejects is reported once per failing call, with a reason that is free of the key`() {
        server.stubFor(post(urlPathEqualTo(TOKEN_PATH)).willReturn(aResponse().withStatus(401)))

        assertThatThrownBy { dataSource(apiKey = "TEST-KEY-7f3a91").sleep(range) }.isInstanceOf(GarminSourceException.Unauthorized::class.java)

        assertThat(rejections).hasSize(1)
        assertThat(rejections.single()).contains("401").doesNotContain("TEST-KEY-7f3a91")
    }

    @Test
    fun `a persistent 401 on data is reported as a rejection`() {
        server.stubFor(get(urlPathMatching("/sleep-service/.*")).willReturn(aResponse().withStatus(401)))

        assertThatThrownBy { dataSource().sleep(range) }.isInstanceOf(GarminSourceException.Unauthorized::class.java)

        assertThat(rejections).hasSize(1)
    }

    @Test
    fun `the rejection carries the moment the call began`() {
        server.stubFor(post(urlPathEqualTo(TOKEN_PATH)).willReturn(aResponse().withStatus(401)))

        assertThatThrownBy { dataSource().sleep(range) }.isInstanceOf(GarminSourceException.Unauthorized::class.java)

        assertThat(rejectionStarts).containsExactly(clock.instant())
    }

    @Test
    fun `a successful call reports the acceptance with the moment it began, a failed one does not`() {
        dataSource().sleep(range)
        assertThat(acceptances).containsExactly(clock.instant())

        server.stubFor(get(urlPathMatching("/hrv-service/.*")).willReturn(aResponse().withStatus(500)))
        assertThatThrownBy { dataSource().hrv(range) }.isInstanceOf(GarminSourceException.Unavailable::class.java)

        assertThat(acceptances).hasSize(1)
    }

    @Test
    fun `a missing key, a 403 on data, a 5xx and a 429 are not rejections of the key`() {
        server.stubFor(get(urlPathMatching("/sleep-service/.*")).willReturn(aResponse().withStatus(403)))
        server.stubFor(get(urlPathMatching("/hrv-service/.*")).willReturn(aResponse().withStatus(500)))
        server.stubFor(get(urlPathMatching("/usersummary-service/.*")).willReturn(aResponse().withStatus(429)))

        val source = dataSource()
        assertThatThrownBy { source.sleep(range) }.isInstanceOf(GarminSourceException.Forbidden::class.java)
        assertThatThrownBy { source.hrv(range) }.isInstanceOf(GarminSourceException.Unavailable::class.java)
        assertThatThrownBy { source.dailySummaries(range) }.isInstanceOf(GarminSourceException.RateLimited::class.java)
        assertThatThrownBy { dataSource(apiKey = null).sleep(range) }.isInstanceOf(GarminSourceException.Unauthorized::class.java)

        assertThat(rejections).isEmpty()
        assertThat(acceptances).isEmpty()
    }

    @Test
    fun `a failing rejection callback does not hide the Unauthorized failure`() {
        server.stubFor(post(urlPathEqualTo(TOKEN_PATH)).willReturn(aResponse().withStatus(401)))
        val config = GarminClientConfig(baseUrl = URI.create(server.loopbackUrl), minRequestInterval = Duration.ZERO)
        val source = GarminClientDataSource(
            GarminPersonalApiClient(config, ApiKeySupplier { "secret" }),
            clock,
            zone = clock.zone,
            onKeyAccepted = { error("database down") },
            onKeyRejected = { _, _ -> error("database down") },
        )

        assertThatThrownBy { source.sleep(range) }.isInstanceOf(GarminSourceException.Unauthorized::class.java)
    }

    @Test
    fun `Garmin is not asked while a database transaction is open, and nothing is recorded about the key`() {
        assertThatThrownBy { transactionsWithoutDatabase().execute { dataSource().weight(range) } }.isInstanceOf(IllegalTransactionStateException::class.java)

        assertThat(server.allServeEvents).isEmpty()
        assertThat(acceptances).isEmpty()
        assertThat(rejections).isEmpty()
    }

    companion object {
        private val server = loopbackWireMock()

        @JvmStatic
        @AfterAll
        fun stopServer() = server.stop()
    }
}
