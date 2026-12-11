package dev.garmincoach.core.status

import dev.garmincoach.core.TEST_USER
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.call.dashboard
import dev.garmincoach.core.dashboard.Baseline
import dev.garmincoach.core.dashboard.Dashboard
import dev.garmincoach.core.dashboard.FactorKey
import dev.garmincoach.core.dashboard.FactorRange
import dev.garmincoach.core.dashboard.HrvBand
import dev.garmincoach.core.dashboard.KeyedRange
import dev.garmincoach.core.dashboard.Metric
import dev.garmincoach.core.dashboard.RangeSource
import dev.garmincoach.core.dashboard.RangeStatus
import dev.garmincoach.core.dashboard.SleepNeed
import dev.garmincoach.core.model.DateRange
import dev.garmincoach.core.port.FitnessAgePoint
import dev.garmincoach.core.port.ProgressPoint
import dev.garmincoach.core.port.StatusQueries
import dev.garmincoach.core.port.StatusSession
import dev.garmincoach.core.port.Vo2Point
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

/** In-memory [StatusQueries] keyed by [UserId]; the plain properties are [TEST_USER]'s rows, [of] reaches others. */
class FakeStatusQueries : StatusQueries {
    class Rows {
        val arrivals = sortedMapOf<LocalDate, Instant>()
        val vo2 = mutableListOf<Vo2Point>()
        val fitnessAges = mutableListOf<FitnessAgePoint>()
        val sessions = mutableListOf<StatusSession>()
        val snapshots = mutableListOf<ProgressPoint>()
    }

    private val rows = mutableMapOf<UserId, Rows>()

    fun of(user: UserId): Rows = rows.getOrPut(user) { Rows() }

    val arrivals get() = of(TEST_USER).arrivals
    val vo2 get() = of(TEST_USER).vo2
    val fitnessAges get() = of(TEST_USER).fitnessAges
    val sessions get() = of(TEST_USER).sessions
    val snapshots get() = of(TEST_USER).snapshots
    var calls = 0

    override fun sleepArrivals(userId: UserId, range: DateRange) =
        also { calls++ }.of(userId).arrivals.filterKeys { it in range.start..range.end }

    override fun vo2Max(userId: UserId, range: DateRange) =
        also { calls++ }.of(userId).vo2.filter { it.date in range.start..range.end }.sortedBy { it.date }

    override fun fitnessAge(userId: UserId, range: DateRange) =
        also { calls++ }.of(userId).fitnessAges.filter { it.date in range.start..range.end }.sortedBy { it.date }

    override fun sessions(userId: UserId, range: DateRange) =
        also { calls++ }.of(userId).sessions.filter { it.startTimeLocal.toLocalDate() in range.start..range.end }
            .sortedWith(compareBy({ it.startTime }, { it.id }))

    override fun progressSnapshots(userId: UserId, range: DateRange) =
        also { calls++ }.of(userId).snapshots.filter { it.date in range.start..range.end }.sortedBy { it.observedAt }
}

/** A UTC session of [minutes] starting at [local]. */
fun session(
    id: Long,
    local: String,
    typeKey: String? = "running",
    load: Double? = 100.0,
    aerobic: Double? = 3.0,
    anaerobic: Double? = 1.0,
    minutes: Int = 60,
    label: String? = "TEMPO",
    distance: Double? = null,
): StatusSession {
    val t = LocalDateTime.parse(local)
    return StatusSession(id, typeKey, "S$id", t.toInstant(ZoneOffset.UTC), t, minutes * 60.0, null, aerobic, anaerobic, load, label, distance)
}

fun range(status: RangeStatus, low: Double? = 50.0, high: Double? = 70.0, source: RangeSource? = RangeSource.SD28, nightsNeeded: Int? = null) =
    if (status == RangeStatus.WARMING_UP) FactorRange(status, null, null, null, nightsNeeded ?: 5) else FactorRange(status, low, high, source, null)

/** A metric with a value, a 7-day mean/delta ([delta] picks the sign) and a 28-day baseline. */
fun m(value: Int?, delta: Double? = 0.0, mean28: Double? = value?.toDouble(), sd28: Double? = null, valid: Boolean = true) = Metric(
    value = value,
    baseline7d = Baseline(value?.let { v -> delta?.let { v - it } }, 7, valid && value != null && delta != null),
    baseline28d = Baseline(mean28, if (valid) 28 else 5, valid, sd28),
    deltaVs7d = delta,
    last7Days = emptyList(),
)

/** A dashboard with explicit ADR 0011 ranges (the CallFakes dashboard carries none). */
fun statusDashboard(
    hrv: Metric = m(60),
    rhr: Metric = m(50),
    bb: Metric = m(70),
    sleepScore: Metric = m(80),
    sleepDuration: Metric = m(27000),
    needMinutes: Int? = 450,
    hrvBand: HrvBand = HrvBand(null, null, null),
    hrvRange: FactorRange = range(RangeStatus.IN_RANGE),
    rhrRange: FactorRange = range(RangeStatus.IN_RANGE),
    bbRange: FactorRange = range(RangeStatus.IN_RANGE),
    sleepRange: FactorRange = range(RangeStatus.IN_RANGE),
    band: dev.garmincoach.core.dashboard.ReadinessBand? = dev.garmincoach.core.dashboard.ReadinessBand.READY,
): Dashboard {
    val d = dashboard(band = band, hrv = hrv, restingHr = rhr, sleepScore = sleepScore, sleepDuration = sleepDuration, bodyBattery = bb, hrvBand = hrvBand)
    return d.copy(
        sleep = d.sleep.copy(needMinutes = SleepNeed(needMinutes, needMinutes)),
        ranges = listOf(
            KeyedRange(FactorKey.SLEEP, sleepRange),
            KeyedRange(FactorKey.HRV, hrvRange),
            KeyedRange(FactorKey.RESTING_HR, rhrRange),
            KeyedRange(FactorKey.BODY_BATTERY, bbRange),
            KeyedRange(FactorKey.LOAD, range(RangeStatus.IN_RANGE, 0.8, 1.3, RangeSource.SAFE_RANGE)),
        ),
    )
}
