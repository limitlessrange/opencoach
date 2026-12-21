package dev.opencoach.core.insights

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.owner.*
import dev.opencoach.core.model.UserId
import dev.opencoach.core.dashboard.DashboardInputs
import dev.opencoach.core.dashboard.FakeDashboardInputs
import dev.opencoach.core.dashboard.emptyDay
import dev.opencoach.core.model.BodyBatterySample
import dev.opencoach.core.model.DateRange
import dev.opencoach.core.insights.port.InsightSession
import dev.opencoach.core.insights.port.InsightsQueries
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** In-memory [InsightsQueries] keyed by [UserId]; [all] is [TEST_USER]'s sessions, [of] reaches another user's. */
class FakeInsightsQueries : InsightsQueries {
    private val rows = mutableMapOf<UserId, MutableList<InsightSession>>()
    var calls = 0

    fun of(user: UserId): MutableList<InsightSession> = rows.getOrPut(user) { mutableListOf() }

    val all get() = of(TEST_USER)

    override fun sessions(userId: UserId): List<InsightSession> {
        calls++
        return of(userId).sortedWith(compareBy({ it.startTime }, { it.id }))
    }
}

/** Counts reads; delegates to the in-memory inputs. */
class CountingInputs(private val delegate: DashboardInputs) : DashboardInputs by delegate {
    var daysCalls = 0
    var sampleCalls = 0

    override fun days(userId: UserId, range: DateRange) = delegate.days(userId, range).also { daysCalls++ }

    override fun bodyBatterySamples(userId: UserId, windows: List<ClosedRange<Instant>>): List<BodyBatterySample> =
        delegate.bodyBatterySamples(userId, windows).also { sampleCalls++ }
}

/**
 * A flat history (HRV 60, resting HR 50, sleep score 80, sleep 27000 s, Body Battery at wake 70, wake 06:30 local) from
 * 2025-01-01 to [today]. A flat window has SD 0, so margins are the fixed R22 ones (HRV 3, RHR 2, score 2, sleep 1200,
 * BB 5). Spikes are added to single mornings; keep spiked mornings >= 30 days apart to keep baselines clean.
 */
class InsightsWorld(val zone: ZoneId = ZoneId.of("Europe/Amsterdam")) {
    val today: LocalDate = LocalDate.of(2026, 11, 20)
    val clock: Clock = Clock.fixed(today.atTime(12, 0).atZone(zone).toInstant(), zone)
    val fake = FakeDashboardInputs()
    val inputs = CountingInputs(fake)
    val queries = FakeInsightsQueries()
    val firstDay: LocalDate = LocalDate.of(2025, 1, 1)
    private var nextId = 1L
    private val bb = mutableMapOf<LocalDate, Int>()

    init {
        var d = firstDay
        while (!d.isAfter(today)) {
            fake.put(emptyDay(d).copy(hrvLastNight = 60, restingHeartRate = 50, sleepScore = 80, sleepSeconds = 27000, sleepEnd = wake(d)))
            bb[d] = 70
            d = d.plusDays(1)
        }
    }

    fun wake(d: LocalDate): Instant = d.atTime(6, 30).atZone(zone).toInstant()

    fun edit(d: LocalDate, f: (dev.opencoach.core.dashboard.DayInputs) -> dev.opencoach.core.dashboard.DayInputs) {
        fake.put(f(fake.days.getValue(d)))
    }

    fun spike(morning: LocalDate, hrv: Int = 0, rhr: Int = 0, score: Int = 0, sleep: Int = 0, battery: Int = 0) {
        edit(morning) {
            it.copy(
                hrvLastNight = it.hrvLastNight?.plus(hrv), restingHeartRate = it.restingHeartRate?.plus(rhr),
                sleepScore = it.sleepScore?.plus(score), sleepSeconds = it.sleepSeconds?.plus(sleep),
            )
        }
        bb[morning] = (bb[morning] ?: 70) + battery
    }

    /** [localOverride] sets `start_time_local` independently of `start_time`; `noLocal = true` leaves it null. */
    fun session(
        type: String?, day: LocalDate, hour: Int = 10, minute: Int = 0, minutes: Int = 60,
        localOverride: LocalDateTime? = null, noLocal: Boolean = false,
    ): Long {
        val local = LocalDateTime.of(day, java.time.LocalTime.of(hour, minute))
        val id = nextId++
        queries.all += InsightSession(id, type, local.atZone(zone).toInstant(), if (noLocal) null else localOverride ?: local, minutes * 60.0, null)
        return id
    }

    /** No Body Battery at wake for [d]. */
    fun dropBattery(d: LocalDate) {
        bb.remove(d)
    }

    /** [count] sessions of [type] on [first] + k * [stride] days, each with the spike on its morning 1 (the next day). */
    fun series(
        type: String, first: LocalDate, count: Int = 5, stride: Long = 30, hour: Int = 10, minute: Int = 0,
        hrv: Int = 0, rhr: Int = 0, score: Int = 0, sleep: Int = 0, battery: Int = 0,
    ): List<LocalDate> = (0 until count).map { k ->
        val day = first.plusDays(k * stride)
        session(type, day, hour, minute)
        spike(day.plusDays(1), hrv, rhr, score, sleep, battery)
        day
    }

    fun service(): InsightsService {
        fake.samples.clear()
        bb.forEach { (d, level) -> fake.samples += BodyBatterySample(wake(d), level) }
        return InsightsService(queries, inputs.effectDays(), inputs, clock, zone)
    }

    fun cards() = service().insights().cards
}
