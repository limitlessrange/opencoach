package dev.opencoach.mobile.ui.snapshot

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.CallLevel
import dev.opencoach.mobile.api.CallReason
import dev.opencoach.mobile.api.CallReasonCode
import dev.opencoach.mobile.api.EffectMetric
import dev.opencoach.mobile.api.Lead
import dev.opencoach.mobile.api.LeadDomain
import dev.opencoach.mobile.api.RangeStatus
import dev.opencoach.mobile.api.RecoveryMetric
import dev.opencoach.mobile.api.RecoveryState
import dev.opencoach.mobile.api.Status
import dev.opencoach.mobile.api.VerloopSport
import java.io.File

/**
 * The `behind-normal` scenario of docs/design/v4/batch5.md (B23) as the app reads it: the ADR 0014 good-day fixture with call NORMAL
 * (readiness 83), lead RECOVERY BEHIND, HRV off and far off, resting heart rate and Body Battery in range, and the because line
 * [SIGN_WORSE HRV]. Derived in code from the verbatim ADR fixture (no real data, no second copy of the contract).
 */
object BehindNormal {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")

    fun status(
        level: CallLevel = CallLevel.NORMAL,
        because: List<CallReason> = listOf(CallReason(CallReasonCode.SIGN_WORSE, metric = EffectMetric.HRV)),
        /** The far-off mover: HRV (default) or RESTING_HR, whose card then reads above the person's normal (the herstel-rhr shots). */
        mover: RecoveryMetric = RecoveryMetric.HRV,
    ): Status {
        val good = ApiJson.decodeFromString<Status>(File(fixtures, "adr-t1-good-day.json").readText())
        return good.copy(
            verdict = good.verdict.copy(
                call = good.verdict.call.copy(level = level),
                readiness = good.verdict.readiness?.copy(score = 83.0),
                lead = Lead(LeadDomain.RECOVERY, RecoveryState.BEHIND.name),
                because = because,
            ),
            recovery = good.recovery.copy(
                state = RecoveryState.BEHIND,
                metrics = good.recovery.metrics.map { m ->
                    val moves = m.metric == mover
                    val far = if (moves && mover == RecoveryMetric.RESTING_HR) {
                        // 63 bpm against a normal of 48-53: far above.
                        m.copy(value = 63.0, range = m.range?.copy(status = RangeStatus.ABOVE, low = 48.0, high = 53.0))
                    } else m
                    far.copy(off = moves, farOff = moves)
                },
            ),
        )
    }

    fun json(level: CallLevel = CallLevel.NORMAL, because: List<CallReason>? = null): String =
        ApiJson.encodeToString(Status.serializer(), if (because == null) status(level) else status(level, because))

    /** The same day with the resting heart rate as the far-off mover (63 bpm, normal 48-53) and a because line that names it. */
    fun restingHrJson(): String = ApiJson.encodeToString(
        Status.serializer(),
        status(because = listOf(CallReason(CallReasonCode.SIGN_WORSE, metric = EffectMetric.RESTING_HR)), mover = RecoveryMetric.RESTING_HR),
    )

    /**
     * The `_base` Verloop scenario of batch5.md (B10/B20): the current week running 2 (14 200 m, load 210), walking 3 (5 200 m, no load),
     * strength 1 (no distance, load 45); the week before with four types (the "+1 andere" case); the one before with `[]`; then a walker's week.
     */
    fun sportsJson(): String {
        val good = ApiJson.decodeFromString<Status>(File(fixtures, "adr-t1-good-day.json").readText())
        val newestFirst = listOf(
            listOf(VerloopSport("running", 2, 14200, 210.0), VerloopSport("walking", 3, 5200, null), VerloopSport("strength_training", 1, null, 45.0)),
            listOf(
                VerloopSport("running", 3, 21400, 312.0), VerloopSport("walking", 3, 5200, null),
                VerloopSport("strength_training", 2, null, 120.0), VerloopSport("cycling", 1, 31000, 140.0),
            ),
            emptyList(),
            listOf(VerloopSport("walking", 3, 5200, null), VerloopSport("running", 1, 6100, 96.0)),
        )
        val weeks = good.weeks.reversed().mapIndexed { i, w -> w.copy(sports = newestFirst.getOrElse(i) { emptyList() }) }.reversed()
        return ApiJson.encodeToString(Status.serializer(), good.copy(weeks = weeks))
    }
}
