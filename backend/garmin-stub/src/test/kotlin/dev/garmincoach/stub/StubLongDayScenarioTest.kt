package dev.garmincoach.stub

import dev.garmincoach.garmin.contract.ContractSpec
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/**
 * B5 proposal section 10 (N14): the `long-day` scenario. TODAY is Thursday 2026-11-19, so the last Sunday is 11-15 (a LONG
 * day: one 210 minute ride, done, with a training effect) and the Monday after it, 11-16, is a REST day.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class StubLongDayScenarioTest {
    private val stub = StubHarness(scenario = StubScenario.LONG_DAY)
    private val long = stub.days()
    private val plain = StubHarness().use { it.days() }
    private val sunday = LocalDate.of(2026, 11, 15)

    @AfterAll
    fun stopStub() = stub.close()

    @Test
    fun `the scenario id is accepted by the settings`() {
        assertThat(StubSettings.parse(mapOf("STUB_SCENARIO" to "long-day")).scenario).isEqualTo(StubScenario.LONG_DAY)
    }

    @Test
    fun `the Sunday carries one ride of exactly 210 minutes, which the default history does not`() {
        val ride = checkNotNull(long.day(sunday)).activities.single()

        assertThat(sunday.dayOfWeek).isEqualTo(DayOfWeek.SUNDAY)
        assertThat(ride.kind).isEqualTo(ActivityKind.RIDE)
        assertThat(ride.durationSeconds).isEqualTo(210 * 60)
        assertThat(ride.startLocal.toLocalTime()).isEqualTo(LocalTime.of(8, 0))
        assertThat(plain.day(sunday)?.activities?.map { it.kind }).describedAs("the default history has no ride that day").doesNotContain(ActivityKind.RIDE)
    }

    @Test
    fun `the long ride is a done activity with a training effect`() {
        val ride = checkNotNull(long.day(sunday)).activities.single()
        val summary = stub.get("/activitylist-service/activities/search/activities?startDate=$sunday&endDate=$sunday&start=0&limit=100").text

        assertThat(summary).contains(ride.id.toString()).contains("aerobicTrainingEffect")
        assertThat(ride.aerobicEffect).isGreaterThan(1.0)
        assertThat(ride.trainingLoad).isGreaterThan(0.0)
    }

    @Test
    fun `the Monday after the long ride is a rest day with no activity`() {
        val monday = sunday.plusDays(1)

        assertThat(checkNotNull(long.day(monday)).activities).isEmpty()
        assertThat(plain.day(monday)?.activities?.map { it.kind }).containsExactly(ActivityKind.RUN)
    }

    @Test
    fun `every Sunday has the ride, every Monday none, and every other day equals the default history`() {
        for (back in 0L..40L) {
            val date = TODAY.minusDays(back)
            val ids = { days: Days -> days.day(date)?.activities?.map { it.id } }
            if (date.dayOfWeek != DayOfWeek.SUNDAY && date.dayOfWeek != DayOfWeek.MONDAY) {
                assertThat(ids(long)).describedAs("$date").isEqualTo(ids(plain))
            }
            val day = long.day(date) ?: continue
            if (date.dayOfWeek == DayOfWeek.SUNDAY) {
                assertThat(day.activities.map { it.kind to it.durationSeconds }).describedAs("$date").containsExactly(ActivityKind.RIDE to 210 * 60)
            }
            if (date.dayOfWeek == DayOfWeek.MONDAY) assertThat(day.activities).describedAs("$date").isEmpty()
        }
    }

    @Test
    fun `the long day conforms to the effective spec`() {
        val effective = ContractSpec.effective()
        val ride = checkNotNull(long.day(sunday)).activities.single()
        val endpoints = endpointsFor(sunday, sunday.plusDays(1)) +
            Endpoint("activity ${ride.id}", "/activity-service/activity/{activityId}", "/activity-service/activity/${ride.id}")

        val violations = endpoints.flatMap { e ->
            val reply = stub.get(e.path)
            when {
                reply.status == 204 && e.name == "hrv" -> emptyList()
                reply.status != 200 -> listOf("${e.name}: HTTP ${reply.status}")
                reply.body.isEmpty() -> emptyList()
                else -> effective.violations(reply.text, e.specPath, e.path.substringBefore('?')).map { "${e.name}: $it" }
            }
        }
        assertThat(violations).isEmpty()
    }
}
