package dev.opencoach.core.notify

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/**
 * ADR 0031 section 2 (rulings L1): no queue. A pure function of (settings, ledger, data snapshot, now) that returns at
 * most ONE push for one user. Held = found again by a later evaluation; dropped = a predicate in [PushCandidates].
 *
 * Global rules, in this order: the master switch, a pause, a device to send to, quiet hours, the daily cap (per local
 * date, a push to N devices or with N subjects counts once), 60 min since the last push. Then the types that are on, in
 * priority order T6 > T4 > T1 > T3 > T2 > T5 > T7 ([PushType] order); the first with a candidate wins.
 */
class NotificationPlanner(private val clock: Clock, private val zone: ZoneId) {

    /** [scope] (ADR 0033 section 3.3): a type of an off function, or T1/T4 without a key, is held: never planned, found again when the function is back. */
    fun plan(
        settings: NotificationSettings, ledger: List<SentPush>, snapshot: NotificationSnapshot, now: Instant = clock.instant(),
        scope: NotificationScope = NotificationScope.ALL,
    ): PlannedPush? {
        val candidate = candidate(settings, Ledger(ledger), snapshot, now, scope) ?: return null
        return PlannedPush(candidate.type, candidate.subjects, PushWords.payload(candidate.content, settings.language, settings.details))
    }

    /**
     * The global rules alone (switch, pause, device, quiet hours, cap, gap): when they are closed nothing is planned, so the
     * caller can skip reading the snapshot. [plan] applies them again itself.
     */
    fun gatesOpen(settings: NotificationSettings, ledger: List<SentPush>, firstSubscriptionAt: Instant?, now: Instant = clock.instant()): Boolean =
        gatesOpen(settings, Ledger(ledger), firstSubscriptionAt, now)

    private fun gatesOpen(settings: NotificationSettings, ledger: Ledger, firstSubscriptionAt: Instant?, now: Instant): Boolean {
        if (!settings.enabled) return false
        settings.pausedUntil?.let { if (now.isBefore(it)) return false }
        if (firstSubscriptionAt == null) return false
        val local = now.atZone(zone)
        if (inQuietHours(local.toLocalTime(), settings.quietFrom, settings.quietTo)) return false
        if (ledger.pushesOn(local.toLocalDate()) >= settings.dailyCap) return false
        return ledger.lastSentAt?.let { Duration.between(it, now) >= MIN_GAP } ?: true
    }

    private fun candidate(settings: NotificationSettings, ledger: Ledger, snapshot: NotificationSnapshot, now: Instant, scope: NotificationScope): Candidate? {
        if (!gatesOpen(settings, ledger, snapshot.firstSubscriptionAt, now)) return null
        for (type in PushType.entries) {
            if (!active(settings, type, scope)) continue
            build(type, settings, ledger, snapshot, now, scope)?.let { return it }
        }
        return null
    }

    /** T2's switch is its cadence (ADR 0031 section 6 A1); the others have their own toggle; [scope] holds what the person's functions and key allow. */
    private fun active(settings: NotificationSettings, type: PushType, scope: NotificationScope): Boolean =
        scope.allows(type) && (if (type == PushType.WEIGH_IN) settings.weighInOn else settings.types.isOn(type))

    private fun build(type: PushType, settings: NotificationSettings, ledger: Ledger, snapshot: NotificationSnapshot, now: Instant, scope: NotificationScope): Candidate? =
        when (type) {
            PushType.ENERGY_LOW -> PushCandidates.energyLow(snapshot.energy, settings.quietFrom, settings.quietTo, ledger, now, zone)
            PushType.GARMIN -> PushCandidates.garmin(snapshot.garmin, ledger, now)
            PushType.WORKOUT -> PushCandidates.workout(snapshot.activities, snapshot.firstSubscriptionAt, ledger, settings.dailyCap, now, zone)
            PushType.BODY_CHECK -> PushCandidates.bodyCheck(snapshot.followUps, ledger, settings.quietTo, now, zone)
            PushType.WEIGH_IN -> PushCandidates.weighIn(
                lastWeighIn = snapshot.lastWeighIn,
                cadence = settings.weighCadence,
                weighDays = settings.weighDays,
                ledger = ledger,
                quietTo = settings.quietTo,
                bodyCheckDueToday = active(settings, PushType.BODY_CHECK, scope) &&
                    PushCandidates.bodyCheck(snapshot.followUps, ledger, settings.quietTo, now, zone, ignoreTime = true) != null,
                now = now,
                zone = zone,
                extra = PushCandidates.extraWeighIns(snapshot.completeLogDays, snapshot.weightGrip),
                quietFrom = settings.quietFrom,
            )
            PushType.WEEK -> PushCandidates.week(snapshot.activities, ledger, now, zone)
            PushType.DAY_CHECK -> PushCandidates.dayCheck(snapshot.dayCheck, settings.quietFrom, settings.quietTo, ledger, now, zone)
        }

    companion object {
        /** PO doc section 3 "No stacking": at least 60 min between two pushes. */
        val MIN_GAP: Duration = Duration.ofMinutes(60)

        /** Quiet hours [from, to), across midnight when [from] is after [to]; none when they are equal. */
        fun inQuietHours(time: LocalTime, from: LocalTime, to: LocalTime): Boolean = when {
            from == to -> false
            from.isBefore(to) -> !time.isBefore(from) && time.isBefore(to)
            else -> !time.isBefore(from) || time.isBefore(to)
        }
    }
}
