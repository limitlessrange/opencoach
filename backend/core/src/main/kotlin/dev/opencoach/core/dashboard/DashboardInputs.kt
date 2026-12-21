package dev.opencoach.core.dashboard

import dev.opencoach.core.model.UserId
import dev.opencoach.core.model.BodyBatterySample
import dev.opencoach.core.model.DateRange
import java.time.Instant
import java.time.LocalDate

/** Per-day stored inputs; null = not reported / no row. */
data class DayInputs(
    val date: LocalDate,
    val sleepScore: Int?, val sleepSeconds: Int?, val sleepQualifier: String?,
    val deepSleepSeconds: Int?, val lightSleepSeconds: Int?, val remSleepSeconds: Int?, val awakeSleepSeconds: Int?,
    val sleepNeedMinutes: Int?, val sleepNeedBaselineMinutes: Int?, val sleepEnd: Instant?,
    val hrvLastNight: Int?, val hrvWeeklyAvg: Int?, val hrvStatus: String?,
    val hrvLowUpper: Int?, val hrvBalancedLow: Int?, val hrvBalancedUpper: Int?,
    val restingHeartRate: Int?,
    val bodyBatteryCharged: Int?, val bodyBatteryDrained: Int?, val bodyBatteryHighest: Int?, val bodyBatteryLowest: Int?,
    val stressAvg: Int?, val stressMax: Int?,
    val stressRestSeconds: Int?, val stressLowSeconds: Int?, val stressMediumSeconds: Int?, val stressHighSeconds: Int?,
    val steps: Int?, val stepGoal: Int?,
    val intensityMinutesModerate: Int?, val intensityMinutesVigorous: Int?, val intensityMinutesGoal: Int?,
    /** ADR 0011 section 4: Garmin's `sleepScoreFeedback` / `sleepScoreInsight` from the stored raw; null = not reported. */
    val sleepScoreFeedback: String? = null, val sleepScoreInsight: String? = null,
)

/** Read port for the dashboard (ADR 0004 §3). The adapter does SQL only; core does the arithmetic. */
interface DashboardInputs {
    /** Days in [range] with any wellness row, ascending; absent dates = no data. */
    fun days(userId: UserId, range: DateRange): List<DayInputs>

    /**
     * The samples that lie in one of [windows] (both ends included), each once, ascending. There are hundreds a day: ask
     * for the windows that are used, not for the span around them.
     */
    fun bodyBatterySamples(userId: UserId, windows: List<ClosedRange<Instant>>): List<BodyBatterySample>

    /** Sum of non-null training_load per start_time_local date in [range]; dates without load absent. */
    fun dailyTrainingLoad(userId: UserId, range: DateRange): Map<LocalDate, Double>

    /** Earliest calendar_date across daily_summary, sleep, hrv, body_battery (R6); null if none. */
    fun firstStoredDay(userId: UserId): LocalDate?

    /** R12. */
    fun lastSyncedAt(userId: UserId): Instant?
}
