package dev.opencoach.core.weight

import dev.opencoach.core.garmin.GarminMode
import dev.opencoach.core.garmin.GarminModes
import dev.opencoach.core.model.UserId
import dev.opencoach.core.weight.port.WeightQueries
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

/** `GET /api/weight` (ADR 0021 section 9): "today" is judged in [zone] with the injected [clock]. */
class WeightService(
    private val queries: WeightQueries,
    private val clock: Clock,
    private val zone: ZoneId,
    /** ADR 0033 section 5.3: `canEnter` is true while the mode is not CONNECTED; null (old callers, tests) = CONNECTED. */
    private val modes: GarminModes? = null,
    /** The coach profile's `weight_goal_kg` (ADR 0021 section 5, 7), the goal when set; Garmin's goal is the fallback (ADR 0037 G1). */
    private val profileGoalKg: (UserId) -> Double? = { null },
    /** The coach profile's weight direction (ADR 0036 section 4); null = not chosen, then the composition has no course. */
    private val direction: (UserId) -> WeightDirection? = { null },
) {
    fun trend(userId: UserId): WeightTrendResult {
        val today = LocalDate.now(clock.withZone(zone))
        val readings = queries.readings(userId, WeightTrend.earliestNeeded(today), today)
        val result = WeightTrend.compute(readings, today, queries.garminGoalGrams(userId), profileGoalKg(userId), queries.latest(userId, today))
        val goalDirection = direction(userId)
        return result.copy(
            canEnter = modes != null && modes.mode(userId) != GarminMode.CONNECTED,
            composition = BodyComposition.compute(readings, today, goalDirection),
            goalProgress = GoalProgress.of(result.latestKg, result.goalKg, goalDirection),
        )
    }
}
