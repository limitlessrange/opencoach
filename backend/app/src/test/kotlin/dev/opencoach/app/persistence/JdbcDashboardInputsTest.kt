package dev.opencoach.app.persistence

import dev.opencoach.app.support.testUser
import dev.opencoach.app.support.PersistenceTest
import dev.opencoach.core.owner.*
import dev.opencoach.app.support.activitySummary
import dev.opencoach.app.support.bodyBattery
import dev.opencoach.app.support.dailySummary
import dev.opencoach.app.support.hrvRecord
import dev.opencoach.app.support.sleepRecord
import dev.opencoach.core.dashboard.DayInputs
import dev.opencoach.core.model.BodyBatterySample
import dev.opencoach.core.model.DateRange
import dev.opencoach.core.sync.SyncRunStatus
import dev.opencoach.core.sync.SyncTrigger
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

@PersistenceTest
class JdbcDashboardInputsTest @Autowired constructor(
    private val inputs: JdbcDashboardInputs,
    private val wellness: JdbcWellnessRepository,
    private val activities: JdbcActivityRepository,
    private val syncRuns: JdbcSyncRunRepository,
    private val jdbc: NamedParameterJdbcTemplate,
) {
    private val d1 = LocalDate.of(2026, 3, 1)
    private val d2 = d1.plusDays(1)
    private val d3 = d1.plusDays(2)
    private val d4 = d1.plusDays(3)

    /** `:u` is the test's user (ADR 0019 U19.2: every insert names its user_id). */
    private fun sql(statement: String, vararg params: Pair<String, Any?>) = jdbc.update(statement, mapOf("u" to testUser().value, *params))

    @Test
    fun `sleep feedback and insight are read from the stored raw without a migration, null when absent`() {
        sql(
            "INSERT INTO sleep (user_id, calendar_date, raw, synced_at) VALUES (:u, :d, '{\"sleepScoreFeedback\":\"POSITIVE_RECOVERING\",\"sleepScoreInsight\":\"NONE\"}'::jsonb, now())",
            "d" to d1,
        )
        sql("INSERT INTO sleep (user_id, calendar_date, raw, synced_at) VALUES (:u, :d, '{}'::jsonb, now())", "d" to d2)
        val days = inputs.days(DateRange(d1, d2)).associateBy { it.date }
        assertThat(days.getValue(d1).sleepScoreFeedback).isEqualTo("POSITIVE_RECOVERING")
        assertThat(days.getValue(d1).sleepScoreInsight).isEqualTo("NONE")
        assertThat(days.getValue(d2).sleepScoreFeedback).isNull()
        assertThat(days.getValue(d2).sleepScoreInsight).isNull()
    }

    @Test
    fun `days maps every column to its own field`() {
        // A distinct value per column, so a swapped column fails. daily_summary's body_battery_* are decoys.
        sql(
            """
            INSERT INTO daily_summary (user_id, calendar_date, resting_heart_rate, steps, step_goal, intensity_minutes_moderate,
                intensity_minutes_vigorous, intensity_minutes_goal, stress_avg, stress_max, body_battery_min,
                body_battery_max, body_battery_charged, body_battery_drained, stress_rest_seconds, stress_low_seconds,
                stress_medium_seconds, stress_high_seconds, raw, synced_at)
            VALUES (:u, :d, 41, 42, 43, 44, 45, 46, 47, 48, 901, 902, 903, 904, 49, 50, 51, 52, '{}', now())
            """.trimIndent(),
            "d" to d1,
        )
        sql(
            """
            INSERT INTO sleep (user_id, calendar_date, sleep_seconds, deep_sleep_seconds, light_sleep_seconds, rem_sleep_seconds,
                awake_sleep_seconds, score_overall, score_qualifier, sleep_end, sleep_need_minutes,
                sleep_need_baseline_minutes, raw, synced_at)
            VALUES (:u, :d, 61, 62, 63, 64, 65, 66, 'FAIR', '2026-03-01T06:45:00Z', 67, 68, '{}', now())
            """.trimIndent(),
            "d" to d1,
        )
        sql(
            """
            INSERT INTO hrv (user_id, calendar_date, last_night_avg, last_night_5min_high, weekly_avg, status, baseline_low_upper,
                baseline_balanced_low, baseline_balanced_upper, raw, synced_at)
            VALUES (:u, :d, 71, 799, 72, 'UNBALANCED', 73, 74, 75, '{}', now())
            """.trimIndent(),
            "d" to d1,
        )
        sql(
            "INSERT INTO body_battery (user_id, calendar_date, charged, drained, highest, lowest, raw, synced_at) VALUES (:u, :d, 81, 82, 83, 84, '{}', now())",
            "d" to d1,
        )

        val day = inputs.days(DateRange.single(d1)).single()

        assertThat(day).isEqualTo(
            DayInputs(
                date = d1,
                sleepScore = 66, sleepSeconds = 61, sleepQualifier = "FAIR",
                deepSleepSeconds = 62, lightSleepSeconds = 63, remSleepSeconds = 64, awakeSleepSeconds = 65,
                sleepNeedMinutes = 67, sleepNeedBaselineMinutes = 68, sleepEnd = Instant.parse("2026-03-01T06:45:00Z"),
                hrvLastNight = 71, hrvWeeklyAvg = 72, hrvStatus = "UNBALANCED",
                hrvLowUpper = 73, hrvBalancedLow = 74, hrvBalancedUpper = 75,
                restingHeartRate = 41,
                bodyBatteryCharged = 81, bodyBatteryDrained = 82, bodyBatteryHighest = 83, bodyBatteryLowest = 84,
                stressAvg = 47, stressMax = 48,
                stressRestSeconds = 49, stressLowSeconds = 50, stressMediumSeconds = 51, stressHighSeconds = 52,
                steps = 42, stepGoal = 43,
                intensityMinutesModerate = 44, intensityMinutesVigorous = 45, intensityMinutesGoal = 46,
            ),
        )
    }

    @Test
    fun `body battery fields come from body_battery only, never from daily_summary`() {
        wellness.upsertDailySummaries(testUser(), listOf(dailySummary(d1, bbMax = 99, bbMin = 11))) // charged 60, drained 55
        assertThat(inputs.days(DateRange.single(d1)).single())
            .extracting({ it.bodyBatteryCharged }, { it.bodyBatteryDrained }, { it.bodyBatteryHighest }, { it.bodyBatteryLowest })
            .containsExactly(null, null, null, null)

        wellness.upsertBodyBattery(testUser(), listOf(bodyBattery(d1, highest = 88, lowest = 22))) // charged 60, drained 50
        assertThat(inputs.days(DateRange.single(d1)).single())
            .extracting({ it.bodyBatteryCharged }, { it.bodyBatteryDrained }, { it.bodyBatteryHighest }, { it.bodyBatteryLowest })
            .containsExactly(60, 50, 88, 22)
    }

    @Test
    fun `a day present in only one table has the other fields null`() {
        wellness.upsertHrv(testUser(), listOf(hrvRecord(d1, lastNightAvg = 64)))
        wellness.upsertSleep(testUser(), listOf(sleepRecord(d2, score = null)))

        val days = inputs.days(DateRange(d1, d4))

        assertThat(days.map { it.date }).containsExactly(d1, d2)
        val hrvOnly = days[0]
        assertThat(hrvOnly.hrvLastNight).isEqualTo(64)
        assertThat(hrvOnly).extracting(
            { it.sleepScore }, { it.sleepSeconds }, { it.sleepEnd }, { it.restingHeartRate }, { it.steps },
            { it.stressAvg }, { it.stressRestSeconds }, { it.bodyBatteryHighest }, { it.intensityMinutesGoal },
        ).containsOnlyNulls()
        val sleepOnly = days[1]
        assertThat(sleepOnly.sleepSeconds).isEqualTo(28800)
        assertThat(sleepOnly.sleepScore).isNull() // a null stays null, not 0
        assertThat(sleepOnly.hrvLastNight).isNull()
        assertThat(sleepOnly.hrvStatus).isNull()
    }

    @Test
    fun `days are the union of the four tables, inclusive of both range bounds, ascending`() {
        wellness.upsertBodyBattery(testUser(), listOf(bodyBattery(d4)))
        wellness.upsertDailySummaries(testUser(), listOf(dailySummary(d2)))
        wellness.upsertSleep(testUser(), listOf(sleepRecord(d3)))
        wellness.upsertHrv(testUser(), listOf(hrvRecord(d1)))
        wellness.upsertHrv(testUser(), listOf(hrvRecord(d1.minusDays(1)), hrvRecord(d4.plusDays(1))))

        assertThat(inputs.days(DateRange(d1, d4)).map { it.date }).containsExactly(d1, d2, d3, d4)
        assertThat(inputs.days(DateRange(d2, d3)).map { it.date }).containsExactly(d2, d3)
        assertThat(inputs.days(DateRange.single(d4)).map { it.date }).containsExactly(d4)
    }

    @Test
    fun `bodyBatterySamples with the same ts under two dates come back ordered by calendar date`() {
        val ts = Instant.parse("2026-03-01T23:00:00Z")
        // Inserted in the opposite order so a missing tie-break would show the later date first.
        wellness.upsertBodyBattery(testUser(), listOf(bodyBattery(d2, samples = listOf(BodyBatterySample(ts, 20)))))
        wellness.upsertBodyBattery(testUser(), listOf(bodyBattery(d1, samples = listOf(BodyBatterySample(ts, 10)))))

        val levels = inputs.bodyBatterySamples(ts.minusSeconds(1), ts.plusSeconds(1)).map { it.level }

        assertThat(levels).containsExactly(10, 20)
    }

    @Test
    fun `bodyBatterySamples include both bounds exactly and exclude 1 ms outside, across dates, ascending`() {
        val from = Instant.parse("2026-03-01T22:00:00Z")
        val to = Instant.parse("2026-03-02T02:00:00Z")
        wellness.upsertBodyBattery(testUser(), 
            listOf(
                bodyBattery(
                    d1,
                    samples = listOf(
                        BodyBatterySample(from.minusMillis(1), 10),
                        BodyBatterySample(from, 20),
                        BodyBatterySample(Instant.parse("2026-03-01T23:00:00Z"), 30),
                    ),
                ),
                bodyBattery(
                    d2,
                    samples = listOf(
                        BodyBatterySample(to.plusMillis(1), 50),
                        BodyBatterySample(to, 40),
                    ),
                ),
            ),
        )

        val samples = inputs.bodyBatterySamples(from, to)

        assertThat(samples).containsExactly(
            BodyBatterySample(from, 20),
            BodyBatterySample(Instant.parse("2026-03-01T23:00:00Z"), 30),
            BodyBatterySample(to, 40),
        )
    }

    @Test
    fun `bodyBatterySamples of several windows leave out what lies between them and give a sample of two windows once`() {
        fun at(time: String) = Instant.parse("2026-03-${time}:00Z")
        wellness.upsertBodyBattery(
            testUser(),
            listOf(
                bodyBattery(d1, samples = listOf(BodyBatterySample(at("01T06:00"), 11), BodyBatterySample(at("01T06:30"), 12), BodyBatterySample(at("01T06:40"), 14), BodyBatterySample(at("01T12:00"), 13))),
                bodyBattery(d2, samples = listOf(BodyBatterySample(at("02T06:00"), 21), BodyBatterySample(at("02T12:00"), 22))),
                bodyBattery(d4, samples = listOf(BodyBatterySample(at("04T06:00"), 41))),
            ),
        )

        val samples = inputs.bodyBatterySamples(
            testUser(),
            // Not in order, and the last two both hold 06:30 and 06:40.
            listOf(at("04T05:00")..at("04T07:00"), at("02T05:00")..at("02T07:00"), at("01T06:15")..at("01T06:45"), at("01T06:30")..at("01T07:00")),
        )

        assertThat(samples.map { it.level }).containsExactly(12, 14, 21, 41)
        assertThat(inputs.bodyBatterySamples(testUser(), emptyList())).isEmpty()
    }

    @Test
    fun `bodyBatterySamples find a sample whose calendar date is the day before or after its UTC date`() {
        // 23:30 UTC on 1 March is already 2 March east of UTC; 02:00 UTC on 3 March is still 2 March west of it.
        val east = Instant.parse("2026-03-01T23:30:00Z")
        val west = Instant.parse("2026-03-03T02:00:00Z")
        wellness.upsertBodyBattery(testUser(), listOf(bodyBattery(d2, samples = listOf(BodyBatterySample(east, 31), BodyBatterySample(west, 32)))))

        val samples = inputs.bodyBatterySamples(testUser(), listOf(east..east, west..west))

        assertThat(samples.map { it.level }).containsExactly(31, 32)
    }

    @Test
    fun `dailyTrainingLoad sums per local date, skips null load, groups by local not UTC date, omits days without load`() {
        // (id, local start, UTC start, load)
        val rows = listOf(
            listOf(1L, LocalDateTime.of(2026, 3, 1, 8, 0), "2026-03-01T07:00:00Z", 10.0),
            listOf(2L, LocalDateTime.of(2026, 3, 1, 9, 0), "2026-03-01T08:00:00Z", 5.5),
            listOf(3L, LocalDateTime.of(2026, 3, 1, 10, 0), "2026-03-01T09:00:00Z", null),
            // Local 23:30 on d2 but already d3 in UTC: must land on d2.
            listOf(4L, LocalDateTime.of(2026, 3, 2, 23, 30), "2026-03-03T00:30:00Z", 7.0),
            // d3 has only a null-load activity: the date is absent.
            listOf(5L, LocalDateTime.of(2026, 3, 3, 12, 0), "2026-03-03T11:00:00Z", null),
            // Outside the range.
            listOf(6L, LocalDateTime.of(2026, 3, 10, 12, 0), "2026-03-10T11:00:00Z", 99.0),
        )
        activities.upsertSummaries(testUser(), 
            rows.map { (id, _, utc, load) ->
                activitySummary(id as Long, Instant.parse(utc as String)).copy(trainingLoad = load as Double?)
            },
        )
        rows.forEach { (id, local, _, _) -> sql("UPDATE activity SET start_time_local = :l WHERE activity_id = :id", "l" to local, "id" to id) }

        val load = inputs.dailyTrainingLoad(DateRange(d1, d4))

        assertThat(load).containsOnlyKeys(d1, d2)
        assertThat(load[d1]).isEqualTo(15.5)
        assertThat(load[d2]).isEqualTo(7.0)
    }

    @Test
    fun `firstStoredDay is the earliest date over the four tables, null when empty`() {
        assertThat(inputs.firstStoredDay()).isNull()

        wellness.upsertBodyBattery(testUser(), listOf(bodyBattery(d3)))
        assertThat(inputs.firstStoredDay()).isEqualTo(d3)
        wellness.upsertHrv(testUser(), listOf(hrvRecord(d2)))
        assertThat(inputs.firstStoredDay()).isEqualTo(d2)
        wellness.upsertSleep(testUser(), listOf(sleepRecord(d1.plusDays(0))))
        assertThat(inputs.firstStoredDay()).isEqualTo(d1)
        wellness.upsertDailySummaries(testUser(), listOf(dailySummary(d1.minusDays(5))))
        assertThat(inputs.firstStoredDay()).isEqualTo(d1.minusDays(5))
    }

    @Test
    fun `lastSyncedAt is the latest finish of a SUCCEEDED or PARTIAL run, ignoring FAILED and RUNNING`() {
        assertThat(inputs.lastSyncedAt()).isNull()

        val t = Instant.parse("2026-03-10T10:00:00Z")
        val succeeded = syncRuns.start(testUser(), SyncTrigger.MANUAL, t)
        syncRuns.finish(testUser(), succeeded.id, SyncRunStatus.SUCCEEDED, t.plusSeconds(60), null)
        assertThat(inputs.lastSyncedAt()).isEqualTo(t.plusSeconds(60))

        val partial = syncRuns.start(testUser(), SyncTrigger.SCHEDULED, t.plusSeconds(100))
        syncRuns.finish(testUser(), partial.id, SyncRunStatus.PARTIAL, t.plusSeconds(160), "x")
        assertThat(inputs.lastSyncedAt()).isEqualTo(t.plusSeconds(160))

        val failed = syncRuns.start(testUser(), SyncTrigger.SCHEDULED, t.plusSeconds(200))
        syncRuns.finish(testUser(), failed.id, SyncRunStatus.FAILED, t.plusSeconds(260), "boom")
        syncRuns.start(testUser(), SyncTrigger.SCHEDULED, t.plusSeconds(300)) // RUNNING, finished_at null

        assertThat(inputs.lastSyncedAt()).isEqualTo(t.plusSeconds(160))
    }

    @Test
    fun `lastSyncedAt is null when only FAILED and RUNNING runs exist`() {
        val t = Instant.parse("2026-03-10T10:00:00Z")
        val failed = syncRuns.start(testUser(), SyncTrigger.MANUAL, t)
        syncRuns.finish(testUser(), failed.id, SyncRunStatus.FAILED, t.plusSeconds(5), "boom")
        syncRuns.start(testUser(), SyncTrigger.MANUAL, t.plusSeconds(10))

        assertThat(inputs.lastSyncedAt()).isNull()
        // U4 pair: a SUCCEEDED run of the same user is seen.
        val succeeded = syncRuns.start(testUser(), SyncTrigger.MANUAL, t.plusSeconds(20))
        syncRuns.finish(testUser(), succeeded.id, SyncRunStatus.SUCCEEDED, t.plusSeconds(30), null)
        assertThat(inputs.lastSyncedAt()).isEqualTo(t.plusSeconds(30))
    }
}
