package dev.opencoach.core.sync

import dev.opencoach.core.model.UserId
import dev.opencoach.core.sync.port.SyncRunRepository
import dev.opencoach.core.sync.port.SyncStateRepository
import java.time.Clock
import java.time.Duration

/**
 * ADR 0001 A2.5: whether a `STARTUP` round skips a user. Null = run. Otherwise the whole minutes since the user's last completed run
 * (SUCCEEDED or PARTIAL with `finished_at`), which ended at most `startup-skip-within` ago, while every stream of the user has its
 * backfill complete. Only the scheduler's startup round asks; a scheduled or manual run never does.
 */
fun interface StartupSkipCheck {
    fun minutesSinceLastCompleted(userId: UserId): Long?

    companion object {
        val NEVER = StartupSkipCheck { null }
    }
}

/** The [StartupSkipCheck] over stored data only (never a switch); `startup-skip-within: 0` never skips. */
class StartupSkipRule(
    private val runRepo: SyncRunRepository,
    private val stateRepo: SyncStateRepository,
    private val settings: SyncSettings,
    private val clock: Clock,
    private val streams: List<SyncStream> = SyncStream.entries,
) : StartupSkipCheck {
    override fun minutesSinceLastCompleted(userId: UserId): Long? {
        val within = settings.startupSkipWithin
        if (within.isZero) return null
        val finishedAt = runRepo.latestCompleted(userId)?.finishedAt ?: return null
        val age = Duration.between(finishedAt, clock.instant()).coerceAtLeast(Duration.ZERO)
        if (age > within) return null
        val complete = stateRepo.findAll(userId).filter { it.backfillComplete }.map { it.stream }.toSet()
        if (!complete.containsAll(streams)) return null
        return age.toMinutes()
    }
}
