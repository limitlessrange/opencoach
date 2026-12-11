package dev.garmincoach.stub

import dev.garmincoach.garmin.ApiKeySupplier
import dev.garmincoach.garmin.GarminClientConfig
import dev.garmincoach.garmin.GarminPersonalApiClient
import dev.garmincoach.garmin.fit.ActivityArchive
import dev.garmincoach.garmin.fit.FitHeartRateDecoder
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import java.net.URI
import java.time.Clock
import java.time.Duration
import java.time.LocalDate

/**
 * ADR 0006 section 3: the REAL `GarminPersonalApiClient`, pointed at an in-process stub, maps every stream over the whole
 * window without error (a mapping failure throws), in the chunk sizes the sync uses.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class StubClientTest {
    private val stub = StubHarness()
    private val client = GarminPersonalApiClient(
        GarminClientConfig(baseUrl = URI.create(stub.baseUrl), minRequestInterval = Duration.ZERO),
        ApiKeySupplier { "stub-key" },
        Clock.fixed(NOW, ZONE),
    )
    private val windowStart = TODAY.minusDays(Scenarios.WINDOW_DAYS - 1)
    private val daysWithData = (0 until Scenarios.WINDOW_DAYS).map(windowStart::plusDays).filter { !Scenarios.gap(it.toEpochDay() - TODAY.toEpochDay()) }

    @AfterAll
    fun stopStub() = stub.close()

    private fun chunks(size: Long): List<Pair<LocalDate, LocalDate>> =
        generateSequence(windowStart) { it.plusDays(size) }.takeWhile { !it.isAfter(TODAY) }.map { it to minOf(it.plusDays(size - 1), TODAY) }.toList()

    @Test
    fun `the client maps every range stream over the whole window`() {
        // One request for the year (the daily summaries limit), the others in their documented chunks.
        val summaries = client.dailySummaries(windowStart.minusDays(100), TODAY)
        val sleep = chunks(31).flatMap { (from, to) -> client.sleepSummaries(from, to) }
        val hrv = chunks(28).flatMap { (from, to) -> client.hrvSummaries(from, to) }
        val bodyBattery = chunks(31).flatMap { (from, to) -> client.bodyBatteryReports(from, to) }
        val stress = chunks(28).flatMap { (from, to) -> client.dailyStress(from, to) }
        val vo2 = chunks(31).flatMap { (from, to) -> client.vo2Max(from, to) }

        assertThat(summaries.map { it.dto.calendarDate }).containsExactlyElementsOf(daysWithData)
        assertThat(sleep.map { it.dto.calendarDate }).containsExactlyElementsOf(daysWithData.map { it.toString() })
        assertThat(hrv.map { it.dto.calendarDate }).containsExactlyElementsOf(daysWithData.map { it.toString() })
        assertThat(stress.map { it.dto.calendarDate }).containsExactlyElementsOf(daysWithData)
        assertThat(bodyBattery.map { it.dto.date })
            .containsExactlyElementsOf(daysWithData.filter { !Scenarios.noBodyBatteryReport(it.toEpochDay() - TODAY.toEpochDay()) })
        assertThat(vo2).isNotEmpty()
        // D2: the sleep timestamps are epoch milliseconds, and sleep ends after it starts.
        assertThat(sleep).allSatisfy { assertThat(it.dto.sleepEndTimestampGMT).isGreaterThan(it.dto.sleepStartTimestampGMT) }
    }

    @Test
    fun `the client maps the daily heart rate of every day, with null cells on the scenario days`() {
        val nullCellDates = Scenarios.nullHeartRateCellDays.map { TODAY.plusDays(it) }.toSet()
        daysWithData.forEach { date ->
            val record = requireNotNull(client.dailyHeartRate(date)) { "no daily heart rate for $date" }
            assertThat(record.dto.calendarDate).isEqualTo(date)
            val hasNullCell = record.dto.heartRateValues.orEmpty().any { row -> row?.getOrNull(1) == null }
            assertThat(hasNullCell).describedAs("null cell on $date").isEqualTo(date in nullCellDates)
        }
        assertThat(client.dailyHeartRate(TODAY.minusDays(57))).describedAs("gap week").isNull()
        assertThat(client.dailyHeartRate(windowStart.minusDays(1))).describedAs("before the window").isNull()
    }

    @Test
    fun `the client maps the fitness age (D4) and the heart rate zones`() {
        val age = requireNotNull(client.fitnessAge(TODAY))
        assertThat(age.dto.fitnessAge).isNotNull()
        assertThat(client.fitnessAge(TODAY.minusDays(57))).describedAs("gap week").isNull()
        assertThat(client.heartRateZones().map { it.dto.sport?.value }).containsExactly("DEFAULT", "CYCLING")
    }

    @Test
    fun `the client pages through the activities, reads every detail and decodes every FIT file to the series behind the summary`() {
        val pageSize = 7 // small, so several pages (and a final empty one) are walked
        val all = generateSequence(0) { it + pageSize }
            .map { offset -> client.searchActivities(windowStart, TODAY, offset, pageSize) }
            .takeWhile { it.isNotEmpty() }
            .flatten()
            .toList()
        val expected = daysWithData.flatMap { stub.wellness().completedActivities(requireNotNull(stub.days().day(it))) }

        assertThat(all.map { it.dto.activityId }).containsExactlyInAnyOrderElementsOf(expected.map { it.id }).doesNotHaveDuplicates()
        assertThat(all.map { it.dto.activityName }).allMatch { it?.startsWith("Stub ") == true }
        all.forEach { summary ->
            val id = requireNotNull(summary.dto.activityId)
            val plan = expected.single { it.id == id }
            assertThat(client.activityDetail(id).dto.activityId).isEqualTo(id)

            val samples = FitHeartRateDecoder.decode(ActivityArchive.extractFit(client.downloadActivityFile(id)))
            assertThat(samples.map { it.bpm }).describedAs("HR samples of $id").containsExactlyElementsOf((plan.heartRate + plan.tailHeartRate).toList())
            assertThat(samples.first().timestamp).isEqualTo(plan.start)
            // The summary values describe the activity itself, not the recording after stop.
            val during = samples.take(plan.heartRate.size)
            assertThat(during.maxOf { it.bpm }.toDouble()).describedAs("max HR of $id").isEqualTo(summary.dto.maxHR)
            assertThat(during.map { it.bpm }.average()).describedAs("average HR of $id").isCloseTo(requireNotNull(summary.dto.averageHR), org.assertj.core.data.Offset.offset(0.05))
        }
    }
}
