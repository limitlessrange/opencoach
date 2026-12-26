package dev.opencoach.core.sync

import dev.opencoach.core.dashboard.ReadinessModel
import dev.opencoach.core.garmin.GarminMode
import dev.opencoach.core.garmin.GarminModes
import dev.opencoach.core.model.UserId
import dev.opencoach.core.sync.port.FirstSyncQueries
import dev.opencoach.core.sync.port.SleepDays
import dev.opencoach.core.sync.port.HistoryKeepFrom
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * ADR 0033 section 4: how far the first sync is. The words and strip states are the clients'. [active] (ruling E18) is what the strip,
 * the first-sync headline and the note's wait read, never [complete] (a stream that keeps failing never completes).
 */
data class BackfillProgress(
    val daysPlanned: Int,
    val daysIn: Int,
    val daysWithData: Int,
    val normalNeeds: Int,
    val complete: Boolean,
    val active: Boolean,
)

/**
 * Derives [BackfillProgress] from the stream states (never stored). Backfill is newest first (ADR 0001), so how many days a stream has
 * is `today - oldestSyncedDate + 1`; the advice streams SLEEP and HRV come early in the order and decide `daysIn` (their minimum).
 * `active` is [firstSync] (ruling E18).
 */
class FirstSyncProgress(
    private val modes: GarminModes,
    private val sleepDays: SleepDays,
    private val daysPlanned: Int,
    private val clock: Clock,
    private val zone: ZoneId,
    /** ADR 0049 section 2.4: the planned days never reach before the first day the person keeps (the same day [SyncPlanner] stops at). */
    private val historyKeepFrom: HistoryKeepFrom = HistoryKeepFrom.EVERYTHING,
    private val firstSync: FirstSyncQueries,
) {
    /** Null unless the mode is CONNECTED. [streams] are the user's stream states as [SyncService.status] lists them. */
    fun of(userId: UserId, streams: List<SyncState>): BackfillProgress? {
        if (modes.mode(userId) != GarminMode.CONNECTED) return null
        val today = LocalDate.now(clock.withZone(zone))
        val planned = plannedDays(userId, today)
        val byStream = streams.associateBy { it.stream }
        fun daysOf(stream: SyncStream): Int {
            val oldest = byStream[stream]?.oldestSyncedDate ?: return 0
            return (ChronoUnit.DAYS.between(oldest, today) + 1).coerceIn(0, planned.toLong()).toInt()
        }
        return BackfillProgress(
            daysPlanned = planned,
            daysIn = minOf(daysOf(SyncStream.SLEEP), daysOf(SyncStream.HRV)),
            daysWithData = sleepDays.daysWithData(userId, today.minusDays(planned - 1L), today),
            normalNeeds = ReadinessModel.BASELINE_28D_MIN_DAYS,
            complete = streams.isNotEmpty() && streams.all { it.backfillComplete },
            active = firstSync.running(userId),
        )
    }

    /** The planned days, cut at the first day kept (at least 1: today). A failed read of the choice plans as usual. */
    private fun plannedDays(userId: UserId, today: LocalDate): Int {
        val keepFrom = try {
            historyKeepFrom.keepFrom(userId, today)
        } catch (e: RuntimeException) {
            log.warn("The retention choice could not be read ({}); planning as usual", e::class.simpleName)
            null
        } ?: return daysPlanned
        return minOf(daysPlanned.toLong(), ChronoUnit.DAYS.between(keepFrom, today) + 1).coerceAtLeast(1).toInt()
    }

    private companion object {
        private val log = LoggerFactory.getLogger(FirstSyncProgress::class.java)
    }
}
