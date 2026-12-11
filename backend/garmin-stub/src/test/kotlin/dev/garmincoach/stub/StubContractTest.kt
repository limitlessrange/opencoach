package dev.garmincoach.stub

import dev.garmincoach.garmin.contract.ContractSpec
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import tools.jackson.databind.json.JsonMapper
import java.time.LocalDate
import java.time.LocalTime

/**
 * ADR 0006 section 3: every response the stub serves is checked against the EFFECTIVE spec with the same validator and
 * strict unknown-field walk as `FixtureContractTest`. The stub cannot drift from what has been observed live.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class StubContractTest {
    private val stub = StubHarness()
    private val effective = ContractSpec.effective()
    private val json = JsonMapper.builder().build()

    @AfterAll
    fun stopStub() = stub.close()

    fun windowDays(): List<LocalDate> = (-(Scenarios.WINDOW_DAYS - 1)..0L).map { TODAY.plusDays(it) }

    @ParameterizedTest(name = "{0}")
    @MethodSource("windowDays")
    fun `every endpoint conforms to the effective spec for each day of the window`(date: LocalDate) {
        assertThat(violationsOn(date, date)).describedAs("day ${date.toEpochDay() - TODAY.toEpochDay()}").isEmpty()
    }

    @Test
    fun `every endpoint conforms to the effective spec for whole ranges`() {
        // Ranges as the client sends them, up to each endpoint's documented maximum, so paging and ordering are covered.
        val windowStart = TODAY.minusDays(Scenarios.WINDOW_DAYS - 1)
        assertThat(violationsOn(windowStart, windowStart.plusDays(27))).isEmpty()
        assertThat(violationsOn(TODAY.minusDays(27), TODAY)).isEmpty()
        assertThat(violationsOn(TODAY.minusDays(70), TODAY.minusDays(43))).describedAs("range across the gap week").isEmpty()
    }

    @ParameterizedTest(name = "today at {0}")
    @MethodSource("clockTimesOfToday")
    fun `today conforms to the effective spec at other times of the day, with partial totals`(localTime: LocalTime) {
        // 00:30 (todayFraction near 0: no daytime Body Battery points, no activity done) and 21:30 (all activities done).
        stub.clock.set(TODAY.atTime(localTime).atZone(ZONE).toInstant())
        try {
            assertThat(violationsOn(TODAY, TODAY)).describedAs("today at $localTime").isEmpty()
            assertThat(violationsOn(TODAY.minusDays(27), TODAY)).describedAs("range ending today at $localTime").isEmpty()
        } finally {
            stub.clock.set(NOW)
        }
    }

    fun clockTimesOfToday(): List<LocalTime> = listOf(LocalTime.of(0, 30), LocalTime.of(21, 30))

    @Test
    fun `heart rate zones conform to the effective spec`() {
        assertThat(violations(HEART_RATE_ZONES)).isEmpty()
    }

    @Test
    fun `the weight goal conforms to the effective spec`() {
        assertThat(stub.get(WEIGHT_GOAL.path).body).isNotEmpty()
        assertThat(violations(WEIGHT_GOAL)).isEmpty()
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("outOfRange")
    fun `requests outside the window are valid and empty`(range: Pair<LocalDate, LocalDate>) {
        val (from, to) = range
        assertThat(violationsOn(from, to)).isEmpty()
        endpointsFor(from, to).forEach { assertThat(emptyResult(stub.get(it.path))).describedAs(it.name).isTrue() }
        generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(to) }.forEach { date ->
            perDayEndpointsFor(date).forEach { assertThat(stub.get(it.path).body).describedAs("${it.name} $date").isEmpty() }
        }
    }

    fun outOfRange(): List<Pair<LocalDate, LocalDate>> = listOf(
        TODAY.minusDays(200) to TODAY.minusDays(190),
        TODAY.minusDays(140) to TODAY.minusDays(136),
        TODAY.plusDays(1) to TODAY.plusDays(5),
    )

    @Test
    fun `a conformant response is not vacuous, the validator rejects a deviation`() {
        // D2 as the UPSTREAM spec says it (a string date-time) is not what we serve; the effective spec must reject the string.
        val sleep = stub.get(endpointsFor(TODAY, TODAY)[1].path).text
        val asString = sleep.replace(Regex("\"sleepStartTimestampGMT\":\\d+"), "\"sleepStartTimestampGMT\":\"2026-11-19T06:00:00.000Z\"")
        assertThat(asString).isNotEqualTo(sleep)
        assertThat(effective.violations(asString, "/sleep-service/sleep/dailySleepSummariesByDate", "/sleep-service/sleep/dailySleepSummariesByDate")).isNotEmpty()
    }

    /** Violations of every endpoint for the range [from]..[to], and of each activity detail the search returned. */
    private fun violationsOn(from: LocalDate, to: LocalDate): List<String> {
        val endpoints = endpointsFor(from, to) + perDayEndpointsFor(to)
        val details = detailEndpoints(from, to)
        return (endpoints + details).flatMap { violations(it) }
    }

    private fun detailEndpoints(from: LocalDate, to: LocalDate): List<Endpoint> {
        val search = stub.get(endpointsFor(from, to).single { it.name == "activities" }.path).text
        return json.readTree(search).toList().map { activity ->
            val id = activity.path("activityId").asLong()
            Endpoint("activity $id", "/activity-service/activity/{activityId}", "/activity-service/activity/$id")
        }
    }

    private fun violations(endpoint: Endpoint): List<String> {
        val reply = stub.get(endpoint.path)
        // 204 is the documented answer for "no HRV data in the range"; it has no body to validate.
        if (reply.status == 204 && endpoint.name == "hrv" && reply.body.isEmpty()) return emptyList()
        if (reply.status != 200) return listOf("${endpoint.name}: HTTP ${reply.status}")
        if (reply.body.isEmpty()) return emptyList() // "nothing for that date" is an empty body; nothing to validate
        val requestPath = endpoint.path.substringBefore('?')
        return effective.violations(reply.text, endpoint.specPath, requestPath).map { "${endpoint.name} ${endpoint.path}: $it" }
    }

    /** An empty list, a wrapper around an empty list, or an empty body. */
    private fun emptyResult(reply: Reply): Boolean {
        if (reply.status == 204) return reply.body.isEmpty()
        if (reply.status != 200) return false
        if (reply.body.isEmpty()) return true
        val node = json.readTree(reply.text)
        return when {
            node.isArray -> node.isEmpty
            node.isObject -> node.properties().filter { it.value.isArray }.all { it.value.isEmpty }
            else -> false
        }
    }
}
