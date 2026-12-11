package dev.garmincoach.stub

import dev.garmincoach.garmin.ApiKeySupplier
import dev.garmincoach.garmin.GarminClientConfig
import dev.garmincoach.garmin.GarminPersonalApiClient
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import java.net.URI
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/** ADR 0021 section 12: 90 days of falling weigh-ins in grams like real Garmin (D8, as is the goal), a few gaps, some days with two entries, and a goal. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class StubWeightTest {
    private val stub = StubHarness()
    private val client = GarminPersonalApiClient(
        GarminClientConfig(baseUrl = URI.create(stub.baseUrl), minRequestInterval = Duration.ZERO),
        ApiKeySupplier { "stub-key" },
        Clock.fixed(NOW, ZONE),
    )
    private val first = TODAY.minusDays(89)

    @AfterAll
    fun stopStub() = stub.close()

    private fun entries(from: LocalDate = TODAY.minusDays(150), to: LocalDate = TODAY) = client.weightEntries(from, to).map { it.dto }

    @Test
    fun `the history covers exactly the last 90 days`() {
        val dates = entries().map { LocalDate.parse(it.calendarDate) }.distinct()

        assertThat(dates).isSorted()
        assertThat(dates.first()).isBetween(first, first.plusDays(2))
        assertThat(dates.last()).isBetween(TODAY.minusDays(2), TODAY)
        assertThat(dates).allSatisfy { assertThat(it).isBetween(first, TODAY) }
        assertThat(entries(TODAY.minusDays(200), first.minusDays(1))).isEmpty()
        assertThat(entries(TODAY.plusDays(1), TODAY.plusDays(5))).isEmpty()
    }

    @Test
    fun `a few days have no weigh-in and some days have two entries, the day summary names both`() {
        val all = entries()
        val perDay = all.groupBy { it.calendarDate }

        assertThat(perDay.size).isBetween(60, 85)
        assertThat(perDay.values.count { it.size == 2 }).isBetween(3, 25)
        assertThat(perDay.values).allSatisfy { assertThat(it.size).isLessThanOrEqualTo(2) }
        val summaries = client.weightEntries(TODAY.minusDays(30), TODAY).size
        assertThat(summaries).isEqualTo(all.count { LocalDate.parse(it.calendarDate) >= TODAY.minusDays(30) })
    }

    @Test
    fun `weights are in grams like real Garmin (D8), plausible for an adult, and fall slowly over the 90 days`() {
        val all = entries()
        fun mean(from: LocalDate, to: LocalDate) = all.filter { LocalDate.parse(it.calendarDate) in from..to }.mapNotNull { it.weight }.average() / 1000

        assertThat(all.mapNotNull { it.weight }).allSatisfy { assertThat(it).isBetween(60_000.0, 120_000.0) }
        val early = mean(first, first.plusDays(13))
        val late = mean(TODAY.minusDays(13), TODAY)
        assertThat(early - late).describedAs("kg lost over the window").isBetween(1.5, 4.5)
    }

    @Test
    fun `entries carry the instant, the calendar date, bmi and body composition`() {
        val e = entries().first()

        assertThat(e.timestampGMT).isNotNull()
        assertThat(Instant.ofEpochMilli(e.timestampGMT!!.toLong()).atZone(ZONE).toLocalDate().toString()).isEqualTo(e.calendarDate)
        assertThat(e.bmi).isBetween(18.0, 40.0)
        assertThat(e.bodyFat).isNotNull()
        assertThat(e.muscleMass).isNotNull()
    }

    @Test
    fun `muscleMass is grams (between 30 and 50 percent of the weight in grams), bodyFat is a percentage between 10 and 35 and falls over the 90 days`() {
        val all = entries()

        for (e in all) {
            val grams = checkNotNull(e.weight)
            val muscle = checkNotNull(e.muscleMass).toDouble()
            assertThat(muscle / grams).describedAs("muscle share of ${e.calendarDate}").isBetween(0.30, 0.50)
            assertThat(checkNotNull(e.bodyFat)).describedAs("fat of ${e.calendarDate}").isBetween(10.0, 35.0)
        }
        fun meanFat(from: LocalDate, to: LocalDate) = all.filter { LocalDate.parse(it.calendarDate) in from..to }.mapNotNull { it.bodyFat }.average()
        assertThat(meanFat(first, first.plusDays(13)) - meanFat(TODAY.minusDays(13), TODAY)).describedAs("fat percentage points lost").isBetween(1.5, 3.0)
    }

    @Test
    fun `the two weigh-ins of a day share the day's body fat percentage`() {
        val twice = entries().groupBy { it.calendarDate }.values.filter { it.size == 2 }

        assertThat(twice).isNotEmpty()
        assertThat(twice).allSatisfy { assertThat(it[0].bodyFat).isEqualTo(it[1].bodyFat) }
    }

    @Test
    fun `bodyWater is a percentage between 45 and 65 on every weigh-in, the same for both weigh-ins of a day (ADR 0037 C3)`() {
        val all = entries()

        assertThat(all).isNotEmpty()
        assertThat(all).allSatisfy { assertThat(checkNotNull(it.bodyWater)).describedAs("water of ${it.calendarDate}").isBetween(45.0, 65.0) }
        val twice = all.groupBy { it.calendarDate }.values.filter { it.size == 2 }
        assertThat(twice).isNotEmpty()
        assertThat(twice).allSatisfy { assertThat(it[0].bodyWater).isEqualTo(it[1].bodyWater) }
    }

    @Test
    fun `a weigh-in later than now is not there yet`() {
        // Today at 11:00 local the morning weigh-in (06:20-07:20) is in Garmin; at 05:00 it is not.
        val early = StubHarness(clock = MutableClock(TODAY.atTime(5, 0).atZone(ZONE).toInstant()))
        try {
            val body = early.get("/weight-service/weight/range/$TODAY/$TODAY?includeAll=true").text
            assertThat(body).doesNotContain(TODAY.toString())
        } finally {
            early.close()
        }
    }

    @Test
    fun `the same seed gives the same history and another seed another one`() {
        val path = "/weight-service/weight/range/${first}/$TODAY?includeAll=true"
        val same = StubHarness(seed = SEED)
        val other = StubHarness(seed = SEED + 1)
        try {
            assertThat(same.get(path).body).isEqualTo(stub.get(path).body)
            assertThat(other.get(path).body).isNotEqualTo(stub.get(path).body)
        } finally {
            same.close()
            other.close()
        }
    }

    @Test
    fun `the goal is one manual weight goal in grams below the current weight`() {
        val goals = client.weightGoals(TODAY, TODAY.plusDays(365))

        val goal = goals.single().dto
        assertThat(goal.userGoalType?.value).isEqualTo("WEIGHT_GRAMS")
        assertThat(goal.goalValue).isEqualTo(80_000.0)
        assertThat(LocalDate.parse(goal.startDate)).isBefore(TODAY)
        assertThat(checkNotNull(entries().last().weight)).isGreaterThan(goal.goalValue)
    }

    @Test
    fun `weight without includeAll is refused, the client always sends it`() {
        assertThat(stub.get("/weight-service/weight/range/$TODAY/$TODAY").status).isEqualTo(400)
    }
}
