package dev.opencoach.core.weight

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * ADR 0048 R35: how far the latest weigh-in is from the goal weight, judged on the two numbers a person sees. [toGoalKg] is never
 * negative and has one decimal; the clients show it and compute neither it nor [reached].
 */
data class GoalProgress(val toGoalKg: Double, val reached: Boolean) {
    companion object {
        private const val ANSWER_DECIMALS = 2
        private const val SCREEN_DECIMALS = 1

        /**
         * The one place that rounds for this: each value as the answer gives it (two decimals, HALF_UP, as the response prints `latestKg` and
         * `goalKg`), and THAT to one decimal, HALF_UP, as the screens print it. The distance is that of the two screen numbers. Reached: they
         * are equal, or [direction] is LOSE and the weight is below the goal, or GAIN and above it. Null without a [latestKg] or a [goalKg].
         * The latest weigh-in counts, never the seven-day average.
         */
        fun of(latestKg: Double?, goalKg: Double?, direction: WeightDirection?): GoalProgress? {
            if (latestKg == null || goalKg == null) return null
            val latest = screen(latestKg)
            val goal = screen(goalKg)
            val reached = latest.compareTo(goal) == 0 ||
                (direction == WeightDirection.LOSE && latest < goal) ||
                (direction == WeightDirection.GAIN && latest > goal)
            return GoalProgress(latest.subtract(goal).abs().toDouble(), reached)
        }

        private fun screen(kg: Double): BigDecimal =
            BigDecimal.valueOf(kg).setScale(ANSWER_DECIMALS, RoundingMode.HALF_UP).setScale(SCREEN_DECIMALS, RoundingMode.HALF_UP)
    }
}
