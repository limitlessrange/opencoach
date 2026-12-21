package dev.opencoach.core.dashboard

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.model.UserId
import dev.opencoach.core.model.BodyBatterySample
import dev.opencoach.core.model.DateRange
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * In-memory [DashboardInputs] keyed by [UserId] (ADR 0019). The plain properties ([days], [samples], [loads], [firstDay],
 * [lastSynced], [put]) are [TEST_USER]'s rows, so single-user tests read as before; [of] reaches any other user's.
 */
class FakeDashboardInputs : DashboardInputs {
    class Rows {
        val days = sortedMapOf<LocalDate, DayInputs>()
        val samples = mutableListOf<BodyBatterySample>()
        val loads = sortedMapOf<LocalDate, Double>()
        var firstDay: LocalDate? = null
        var lastSynced: Instant? = null

        fun put(day: DayInputs) {
            days[day.date] = day
        }
    }

    private val rows = mutableMapOf<UserId, Rows>()

    fun of(user: UserId): Rows = rows.getOrPut(user) { Rows() }

    val days get() = of(TEST_USER).days
    val samples get() = of(TEST_USER).samples
    val loads get() = of(TEST_USER).loads
    var firstDay: LocalDate?
        get() = of(TEST_USER).firstDay
        set(value) {
            of(TEST_USER).firstDay = value
        }
    var lastSynced: Instant?
        get() = of(TEST_USER).lastSynced
        set(value) {
            of(TEST_USER).lastSynced = value
        }
    /** The first and last instant of every sample read, one pair per read. */
    val sampleQueries = mutableListOf<Pair<Instant, Instant>>()

    override fun days(userId: UserId, range: DateRange) = of(userId).days.values.filter { it.date in range.start..range.end }

    override fun bodyBatterySamples(userId: UserId, windows: List<ClosedRange<Instant>>): List<BodyBatterySample> {
        sampleQueries += windows.minOf { it.start } to windows.maxOf { it.endInclusive }
        return of(userId).samples.filter { sample -> windows.any { sample.timestamp in it } }.sortedBy { it.timestamp }
    }

    override fun dailyTrainingLoad(userId: UserId, range: DateRange) =
        of(userId).loads.filterKeys { it in range.start..range.end }

    override fun firstStoredDay(userId: UserId) = of(userId).let { it.firstDay ?: it.days.keys.minOrNull() }

    override fun lastSyncedAt(userId: UserId) = of(userId).lastSynced

    fun put(day: DayInputs) = of(TEST_USER).put(day)
}

fun emptyDay(date: LocalDate) = DayInputs(
    date, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
    null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
)

fun wakeOf(date: LocalDate): Instant = date.atTime(6, 30).toInstant(ZoneOffset.UTC)
