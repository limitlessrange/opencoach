package dev.garmincoach.app.persistence

import dev.garmincoach.app.support.testUser
import dev.garmincoach.app.support.PersistenceTest
import dev.garmincoach.core.owner.*
import dev.garmincoach.app.support.activityFile
import dev.garmincoach.app.support.activitySummary
import dev.garmincoach.app.support.bodyBattery
import dev.garmincoach.app.support.dailySummary
import dev.garmincoach.app.support.hrvRecord
import dev.garmincoach.app.support.sleepRecord
import dev.garmincoach.core.model.ActivityFileStatus
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Instant
import java.time.LocalDate

@PersistenceTest
class JdbcOverviewQueriesTest @Autowired constructor(
    private val queries: JdbcOverviewQueries,
    private val wellness: JdbcWellnessRepository,
    private val activities: JdbcActivityRepository,
) {
    private val d1 = LocalDate.of(2026, 3, 1)
    private val d2 = d1.plusDays(1)
    private val d3 = d1.plusDays(2)
    private val d4 = d1.plusDays(3)

    @Test
    fun `recentDays joins tables, falls back for body battery, orders newest first`() {
        wellness.upsertDailySummaries(testUser(), listOf(dailySummary(d1, steps = 111, bbMax = 99, bbMin = 11), dailySummary(d2, bbMax = null, bbMin = null)))
        wellness.upsertSleep(testUser(), listOf(sleepRecord(d2, score = 77, seconds = 27000), sleepRecord(d3, score = null)))
        wellness.upsertHrv(testUser(), listOf(hrvRecord(d3, lastNightAvg = 64, status = "BALANCED")))
        wellness.upsertBodyBattery(testUser(), listOf(bodyBattery(d1, highest = 50, lowest = 5), bodyBattery(d2, highest = 88, lowest = 22), bodyBattery(d4, 70, 30)))

        val days = queries.recentDays(10)

        assertThat(days.map { it.date }).containsExactly(d4, d3, d2, d1)

        val day1 = days.single { it.date == d1 }
        assertThat(day1.steps).isEqualTo(111)
        assertThat(day1.bodyBatteryMax).isEqualTo(99) // daily_summary wins
        assertThat(day1.bodyBatteryMin).isEqualTo(11)
        assertThat(day1.sleepScore).isNull()

        val day2 = days.single { it.date == d2 }
        assertThat(day2.bodyBatteryMax).isEqualTo(88) // fallback to body_battery
        assertThat(day2.bodyBatteryMin).isEqualTo(22)
        assertThat(day2.sleepScore).isEqualTo(77)
        assertThat(day2.sleepSeconds).isEqualTo(27000)
        assertThat(day2.restingHeartRate).isEqualTo(50)

        val day3 = days.single { it.date == d3 }
        assertThat(day3.hrvLastNightAvg).isEqualTo(64)
        assertThat(day3.hrvStatus).isEqualTo("BALANCED")
        assertThat(day3.sleepScore).isNull() // nullable int stays null, not 0
        assertThat(day3.steps).isNull()
        assertThat(day3.restingHeartRate).isNull()

        val day4 = days.single { it.date == d4 }
        assertThat(day4.bodyBatteryMax).isEqualTo(70)
        assertThat(day4.hrvStatus).isNull()
    }

    @Test
    fun `recentDays honours the limit`() {
        wellness.upsertDailySummaries(testUser(), listOf(dailySummary(d1), dailySummary(d2), dailySummary(d3)))

        assertThat(queries.recentDays(2).map { it.date }).containsExactly(d3, d2)
    }

    @Test
    fun `recentActivities newest first with sample count and limit`() {
        activities.upsertSummaries(testUser(), 
            listOf(
                activitySummary(1, startTime = Instant.parse("2026-03-01T08:00:00Z")),
                activitySummary(2, startTime = Instant.parse("2026-03-03T08:00:00Z")),
                activitySummary(3, startTime = Instant.parse("2026-03-02T08:00:00Z"), averageHeartRate = null),
            ),
        )
        activities.saveFile(testUser(), activityFile(2, 100, 101, 102, 103))
        activities.markFileUnavailable(testUser(), 1, "none")

        val all = queries.recentActivities(10)

        assertThat(all.map { it.activityId }).containsExactly(2, 3, 1)
        assertThat(all[0].heartRateSampleCount).isEqualTo(4)
        assertThat(all[0].fileStatus).isEqualTo(ActivityFileStatus.DONE)
        assertThat(all[1].heartRateSampleCount).isZero()
        assertThat(all[1].averageHeartRate).isNull()
        assertThat(all[1].fileStatus).isEqualTo(ActivityFileStatus.PENDING)
        assertThat(all[2].fileStatus).isEqualTo(ActivityFileStatus.UNAVAILABLE)
        assertThat(all[0].startTimeLocal).isEqualTo(java.time.LocalDateTime.of(2026, 3, 3, 9, 0))
        assertThat(all[0].durationSeconds).isEqualTo(1800.0)
        assertThat(queries.recentActivities(1).map { it.activityId }).containsExactly(2)
    }

    @Test
    fun `activityHeartRate is ordered by timestamp`() {
        activities.upsertSummaries(testUser(), listOf(activitySummary(1)))
        val file = activityFile(1, 120, 130, 140)
        activities.saveFile(testUser(), 
            dev.garmincoach.core.model.ActivityFile(1, file.fitBytes, file.heartRate.reversed()),
        )

        val samples = queries.activityHeartRate(1)

        assertThat(samples.map { it.bpm }).containsExactly(120, 130, 140)
        assertThat(samples.map { it.timestamp }).isSorted()
        assertThat(queries.activityHeartRate(999)).isEmpty()
    }
}
