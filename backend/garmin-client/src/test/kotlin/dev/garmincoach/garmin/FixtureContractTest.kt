package dev.garmincoach.garmin

import com.atlassian.oai.validator.model.Request
import dev.garmincoach.garmin.contract.ContractSpec
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import tools.jackson.databind.json.JsonMapper

/**
 * Checks every fixture against the 200 response schema of its path in Garmin's official OpenAPI spec, in two layers:
 *
 * 1. `swagger-request-validator` validates structure and types (a string where an integer belongs, ...).
 * 2. A strict field-name walk ([ContractSpec.unknownFields]) fails on any property the schema does not declare. The
 *    library alone cannot do this: Garmin's schemas do not set `additionalProperties: false`, so a misspelled field
 *    passes it.
 *
 * Fixtures are checked against the EFFECTIVE spec (upstream + the deviations of ADR 0003). Each deviation fixture is
 * also proven to fail against the upstream spec, so a deviation cannot be added "just in case".
 */
class FixtureContractTest {
    data class Case(val fixture: String, val specPath: String, val requestPath: String) {
        override fun toString() = fixture
    }

    @ParameterizedTest
    @MethodSource("cases")
    fun `fixture conforms to the effective spec response schema`(case: Case) {
        assertThat(effective.violations(case)).isEmpty()
    }

    @Test
    fun `a chunked Body Battery fixture passes the contract test`() {
        val case = case("body-battery-report-chunks.json")
        assertThat(effective.violations(case)).isEmpty()
        assertThat(json.readTree(fixture("body-battery-report-chunks.json")).at("/0/bodyBatteryValuesArray")).hasSize(48)
    }

    @Test
    fun `D1 a date-time without an offset fails the upstream spec and passes the effective one`() {
        val case = case("body-battery.json")
        assertThat(upstream.violations(case)).anyMatch { atPointer(it, "/0/startTimestampGMT") }
        assertThat(effective.violations(case)).isEmpty()
    }

    @Test
    fun `D2 integer epoch-millisecond sleep timestamps fail the upstream spec and pass the effective one`() {
        val case = case("sleep-summaries.json")
        assertThat(upstream.violations(case)).anyMatch { atPointer(it, "/0/sleepStartTimestampGMT") }
        assertThat(effective.violations(case)).isEmpty()
    }

    @Test
    fun `D3 a string calendarDate in the daily heart rate fails the upstream spec and passes the effective one`() {
        val case = case("daily-heart-rate.json")
        assertThat(upstream.violations(case)).anyMatch { atPointer(it, "/calendarDate") }
        assertThat(effective.violations(case)).isEmpty()
    }

    @Test
    fun `D6 heart rate rows and cells are nullable only in the effective spec, and the fixture has a null cell`() {
        // The validator accepts a null against `type: object`, so D6 cannot be shown by a violation; the behavioural
        // proof is GarminPersonalApiClientTest (Jackson StrictNullChecks rejects the null without D6).
        val values = "/components/schemas/DailyHeartRateDTO/properties/heartRateValues/items"
        assertThat(upstream.spec.at("$values/nullable").isMissingNode).isTrue()
        assertThat(upstream.spec.at("$values/items/nullable").isMissingNode).isTrue()
        assertThat(effective.spec.at("$values/nullable").asBoolean()).isTrue()
        assertThat(effective.spec.at("$values/items/nullable").asBoolean()).isTrue()
        assertThat(json.readTree(fixture("daily-heart-rate.json")).at("/heartRateValues/1/1").isNull).isTrue()
        assertThat(effective.violations(case("daily-heart-rate.json"))).isEmpty()
    }

    @Test
    fun `D7 stress values map entries are nullable only in the effective spec, and the fixture has null durations`() {
        // Like D6, the validator accepts a null against `type: number`, so D7 cannot be shown by a violation; the
        // behavioural proof is GarminPersonalApiClientTest (Jackson StrictNullChecks rejects the null without D7).
        val entries = "/components/schemas/MultiValueWellnessChartItemDTO/properties/values/additionalProperties"
        assertThat(upstream.spec.at("$entries/nullable").isMissingNode).isTrue()
        assertThat(effective.spec.at("$entries/nullable").asBoolean()).isTrue()
        val values = json.readTree(fixture("daily-stress-null-durations.json")).at("/0/values")
        listOf("lowStressDuration", "mediumStressDuration", "highStressDuration").forEach { field ->
            assertThat(values.get(field).isNull).describedAs(field).isTrue()
        }
        assertThat(effective.violations(case("daily-stress-null-durations.json"))).isEmpty()
    }

    @Test
    fun `D9 string goal dates fail the upstream spec and pass the effective one`() {
        val case = case("weight-goal.json")
        listOf("/userGoals/0/startDate", "/userGoals/0/endDate", "/userGoals/0/updateDate", "/userGoals/0/createDate").forEach { pointer ->
            assertThat(upstream.violations(case)).describedAs(pointer).anyMatch { atPointer(it, pointer) }
        }
        assertThat(effective.violations(case)).isEmpty()
    }

    @Test
    fun `D10 string day bounds in the food log fail the upstream spec and pass the effective one, for a day with items and an empty day`() {
        for (fixture in listOf("food-log.json", "food-log-empty.json")) {
            val case = case(fixture)
            listOf("/dayStartTime", "/dayEndTime").forEach { pointer ->
                assertThat(upstream.violations(case)).describedAs("$fixture $pointer").anyMatch { atPointer(it, pointer) }
            }
            assertThat(effective.violations(case)).describedAs(fixture).isEmpty()
        }
    }

    @Test
    fun `D8 weight is documented in grams only in the effective spec, and the fixture weighs in grams`() {
        // A unit is not a type, so the validator cannot show it; the behavioural proof is GarminClientDataSourceTest (kg).
        val weight = "/components/schemas/DateWeightDTO/properties/weight/description"
        assertThat(upstream.spec.at(weight).stringValue()).contains("kilograms")
        assertThat(effective.spec.at(weight).stringValue()).contains("GRAMS")
        assertThat(json.readTree(fixture("weight-range.json")).at("/dailyWeightSummaries/0/allWeightMetrics/0/weight").asDouble()).isGreaterThan(500.0)
        assertThat(effective.violations(case("weight-range.json"))).isEmpty()
    }

    @Test
    fun `D5 string start and end timestamps in the daily heart rate fail the upstream spec and pass the effective one`() {
        val case = case("daily-heart-rate.json")
        listOf("/startTimestampGMT", "/endTimestampGMT", "/startTimestampLocal", "/endTimestampLocal").forEach { pointer ->
            assertThat(upstream.violations(case)).describedAs(pointer).anyMatch { atPointer(it, pointer) }
        }
        assertThat(effective.violations(case)).isEmpty()
    }

    @Test
    fun `D11 Body Battery rows and cells are nullable only in the effective spec, and the fixture has a null cell`() {
        // Like D6, the validator accepts a null against `type: object`, so D11 cannot be shown by a violation; the
        // behavioural proof is GarminPersonalApiClientTest (Jackson StrictNullChecks rejects the null without D11).
        val values = "/components/schemas/BodyBatteryDailyReportDTO/properties/bodyBatteryValuesArray/items"
        assertThat(upstream.spec.at("$values/nullable").isMissingNode).isTrue()
        assertThat(upstream.spec.at("$values/items/nullable").isMissingNode).isTrue()
        assertThat(effective.spec.at("$values/nullable").asBoolean()).isTrue()
        assertThat(effective.spec.at("$values/items/nullable").asBoolean()).isTrue()
        assertThat(json.readTree(fixture("body-battery-null-cell.json")).at("/0/bodyBatteryValuesArray/0/1").isNull).isTrue()
        assertThat(effective.violations(case("body-battery-null-cell.json"))).isEmpty()
    }

    @Test
    fun `D4 a single fitness age object fails the upstream spec and passes the effective one`() {
        val case = case("fitness-age.json")
        assertThat(upstream.violations(case)).anyMatch { atPointer(it, "") && it.contains("array expected") }
        assertThat(effective.violations(case)).isEmpty()
    }

    @Test
    fun `null Body Battery values and null stress values are not deviations`() {
        listOf("body-battery-null-values.json", "daily-stress-null-values.json").map(::case).forEach {
            assertThat(upstream.violations(it)).describedAs(it.fixture).isEmpty()
            assertThat(effective.violations(it)).describedAs(it.fixture).isEmpty()
        }
    }

    @Test
    fun `activityUUID is a string in the search and an object in the detail, both as the upstream spec says`() {
        listOf("activities-search.json", "activity-detail.json").map(::case).forEach {
            assertThat(upstream.violations(it)).describedAs(it.fixture).isEmpty()
            assertThat(effective.violations(it)).describedAs(it.fixture).isEmpty()
        }
        assertThat(fixture("activities-search.json")).contains("\"activityUUID\":\"")
        assertThat(fixture("activity-detail.json")).contains("\"activityUUID\":{\"uuid\"")
    }

    @Test
    fun `a misspelled field name is caught`() {
        val case = case("daily-summaries.json")
        val typo = fixture(case.fixture).replace("restingValue", "restingValu").replace("chargedValue", "chargdValue")

        assertThat(effective.unknownFields(json.readTree(typo), effective.responseSchema(case.specPath), "$"))
            .containsExactlyInAnyOrder("$.data[0].heartRate.restingValu", "$.data[0].bodyBattery.chargdValue", "$.data[1].heartRate.restingValu", "$.data[1].bodyBattery.chargdValue")
    }

    @Test
    fun `a misspelled nested field in a map value is caught`() {
        val case = case("sleep-summaries.json")
        val typo = fixture(case.fixture).replace("qualifierKey", "qualifierKy")

        assertThat(effective.unknownFields(json.readTree(typo), effective.responseSchema(case.specPath), "$")).isNotEmpty().allMatch { it.endsWith(".qualifierKy") }
    }

    @Test
    fun `a wrongly typed value is caught by the validator`() {
        val wrong = fixture("daily-summaries.json").replace("\"value\":11234", "\"value\":\"lots\"")

        val report = effective.validator.validateResponse("/usersummary-service/v2/dailysummaries", Request.Method.GET, response(wrong))
        assertThat(report.hasErrors()).isTrue()
    }

    companion object {
        private val json = JsonMapper.builder().build()
        private val upstream = ContractSpec.upstream()
        private val effective = ContractSpec.effective()

        /** Validator errors and unknown property paths of the fixture of [case]. Empty = conforms. */
        private fun ContractSpec.violations(case: Case): List<String> = violations(fixture(case.fixture), case.specPath, case.requestPath)

        /** A violation is "<instance pointer> <message>": true when it is reported exactly at [pointer] ("" = the body root). */
        private fun atPointer(violation: String, pointer: String) = violation.substringBefore(' ') == pointer

        private fun response(body: String) = ContractSpec.response(body)

        private fun case(fixture: String) = cases().single { it.fixture == fixture }

        @JvmStatic
        fun cases() = listOf(
            Case("daily-summaries.json", "/usersummary-service/v2/dailysummaries", "/usersummary-service/v2/dailysummaries"),
            Case("sleep-summaries.json", "/sleep-service/sleep/dailySleepSummariesByDate", "/sleep-service/sleep/dailySleepSummariesByDate"),
            Case("hrv-summaries.json", "/hrv-service/hrv/daily/{fromDate}/{toDate}", "/hrv-service/hrv/daily/2026-11-16/2026-11-17"),
            Case("body-battery.json", "/wellness-service/wellness/bodyBattery/reports/daily", "/wellness-service/wellness/bodyBattery/reports/daily"),
            Case("body-battery-null-values.json", "/wellness-service/wellness/bodyBattery/reports/daily", "/wellness-service/wellness/bodyBattery/reports/daily"),
            Case("body-battery-null-cell.json", "/wellness-service/wellness/bodyBattery/reports/daily", "/wellness-service/wellness/bodyBattery/reports/daily"),
            // ADR 0034 section 3: the report asked with `chunks`; the low and the high of each interval are two rows.
            Case("body-battery-report-chunks.json", "/wellness-service/wellness/bodyBattery/reports/daily", "/wellness-service/wellness/bodyBattery/reports/daily"),
            Case("daily-stress.json", "/usersummary-service/stats/stress/daily/{startDate}/{endDate}", "/usersummary-service/stats/stress/daily/2026-11-16/2026-11-17"),
            Case("daily-stress-null-values.json", "/usersummary-service/stats/stress/daily/{startDate}/{endDate}", "/usersummary-service/stats/stress/daily/2026-11-16/2026-11-17"),
            Case("daily-stress-null-durations.json", "/usersummary-service/stats/stress/daily/{startDate}/{endDate}", "/usersummary-service/stats/stress/daily/2026-11-16/2026-11-17"),
            Case("vo2max.json", "/metrics-service/metrics/maxmet/daily/{startDate}/{endDate}", "/metrics-service/metrics/maxmet/daily/2026-11-16/2026-11-17"),
            Case("weight-range.json", "/weight-service/weight/range/{startDate}/{endDate}", "/weight-service/weight/range/2026-11-16/2026-11-17"),
            Case("weight-goal.json", "/goal-service/goal/user/effective/weightgoal/{startDate}/{endDate}", "/goal-service/goal/user/effective/weightgoal/2026-11-17/2027-11-17"),
            Case("food-log.json", "/nutrition-service/food/logs/{date}", "/nutrition-service/food/logs/2026-11-16"),
            Case("food-log-empty.json", "/nutrition-service/food/logs/{date}", "/nutrition-service/food/logs/2026-11-17"),
            Case("daily-heart-rate.json", "/wellness-service/wellness/dailyHeartRate", "/wellness-service/wellness/dailyHeartRate"),
            Case("fitness-age.json", "/fitnessage-service/fitnessage/v2/{calendarDate}", "/fitnessage-service/fitnessage/v2/2026-11-17"),
            Case("heart-rate-zones.json", "/biometric-service/heartRateZones/v2", "/biometric-service/heartRateZones/v2"),
            Case("activities-search.json", "/activitylist-service/activities/search/activities", "/activitylist-service/activities/search/activities"),
            Case("activity-detail.json", "/activity-service/activity/{activityId}", "/activity-service/activity/21000000001"),
        )
    }
}
