package dev.garmincoach.core.sync

import dev.garmincoach.core.dashboard.ReadinessModel
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.onboarding.GarminMode
import dev.garmincoach.core.port.FirstSync
import dev.garmincoach.core.port.GarminModes
import dev.garmincoach.core.port.SleepDays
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
    private val firstSync: FirstSync,
) {
    /** Null unless the mode is CONNECTED. [streams] are the user's stream states as [SyncService.status] lists them. */
    fun of(userId: UserId, streams: List<SyncState>): BackfillProgress? {
        if (modes.mode(userId) != GarminMode.CONNECTED) return null
        val today = LocalDate.now(clock.withZone(zone))
        val byStream = streams.associateBy { it.stream }
        fun daysOf(stream: SyncStream): Int {
            val oldest = byStream[stream]?.oldestSyncedDate ?: return 0
            return (ChronoUnit.DAYS.between(oldest, today) + 1).coerceIn(0, daysPlanned.toLong()).toInt()
        }
        return BackfillProgress(
            daysPlanned = daysPlanned,
            daysIn = minOf(daysOf(SyncStream.SLEEP), daysOf(SyncStream.HRV)),
            daysWithData = sleepDays.daysWithData(userId, today.minusDays(daysPlanned - 1L), today),
            normalNeeds = ReadinessModel.BASELINE_28D_MIN_DAYS,
            complete = streams.isNotEmpty() && streams.all { it.backfillComplete },
            active = firstSync.running(userId),
        )
    }
}
