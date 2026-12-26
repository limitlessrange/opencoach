package dev.opencoach.core.onboarding

import dev.opencoach.core.garmin.GarminMode
import dev.opencoach.core.garmin.GarminModes
import dev.opencoach.core.model.UserId
import dev.opencoach.core.onboarding.port.FunctionEvidence
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

/** The defaults of ADR 0033 section 3.2 at this moment, with what they were computed from. Never stored by a read. */
data class LiveDefaults(
    val mode: GarminMode,
    val active: ActiveFunctions,
    val from: DefaultsFrom,
    /** Garmin evidence behind Eten and Gewicht; "nothing, unknown" unless the mode is CONNECTED. */
    val food: Evidence,
    val weight: Evidence,
)

/**
 * ADR 0033 section 3.2, the one place the defaults are decided: Weekplan always on; for CONNECTED Eten on iff
 * `foodDays28 >= 7` and Gewicht iff `weighIns90 >= 1` (EVIDENCE); for PENDING and NONE both off (PLAIN). Computed per call from the
 * live mode and evidence (ruling E17); [FunctionsService.fix] stores the result, nothing else does.
 */
class FunctionDefaults(
    private val modes: GarminModes,
    private val evidence: FunctionEvidence,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    fun compute(userId: UserId): LiveDefaults {
        val mode = modes.mode(userId)
        if (mode != GarminMode.CONNECTED) {
            return LiveDefaults(mode, ActiveFunctions(week = true, food = false, weight = false), DefaultsFrom.PLAIN, NO_EVIDENCE, NO_EVIDENCE)
        }
        val today = LocalDate.now(clock.withZone(zone))
        val food = evidence.foodDays28(userId, today)
        val weight = evidence.weighIns90(userId, today)
        return LiveDefaults(
            mode = mode,
            active = ActiveFunctions(week = true, food = food.days >= FOOD_MIN_DAYS, weight = weight.days >= WEIGH_INS_MIN),
            from = DefaultsFrom.EVIDENCE,
            food = food,
            weight = weight,
        )
    }

    companion object {
        /** Days with Garmin food in the last 28 for Eten to default on (ADR 0033 section 3.2). */
        const val FOOD_MIN_DAYS = 7

        /** Garmin weigh-in days in the last 90 for Gewicht to default on. */
        const val WEIGH_INS_MIN = 1

        private val NO_EVIDENCE = Evidence(0, false)
    }
}
