package dev.garmincoach.core.planner

import dev.garmincoach.core.workout.WorkoutActivity
import java.time.LocalDate
import java.time.ZoneId

/**
 * ADR 0027 N6.2: the workout the daily note asks "how did it go" about, as the DAILY_NOTE context states it (`askFeel`): the same facts
 * the history entry of that activity sends, no name, distance or time. [activityId] never leaves the server in the context; the note
 * records it (V48) and the chat's system prompt names it (N6.6). [relative] is `today` or `yesterday`.
 */
data class FeelAsk(val activityId: Long, val typeKey: String?, val relative: String, val minutes: Int?) {
    companion object {
        private const val SECONDS = 60.0

        /**
         * ADR 0027 N6.1, pure: among [activities] (the person's Garmin activities only; a manual workout is never one) the candidates are
         * those whose local date (`start_time_local`, else `start_time` in [zone]) is [today] or the day before, with no feel in [feelIds].
         * Null = nothing to ask. Which candidate:
         * (a) [replacedAskId] set (a rewrite of a row that asked about that activity): that activity again while it is a candidate, else
         *     nothing; never another workout.
         * (b) [dateAsked] (another row of the note's date asked already, at most one question per local day): nothing.
         * (c) otherwise the newest candidate by start time that is not in [askedIds] (asked by another note).
         */
        @Suppress("LongParameterList")
        fun pick(
            activities: List<WorkoutActivity>, feelIds: Set<Long>, askedIds: Set<Long>, today: LocalDate, zone: ZoneId,
            dateAsked: Boolean = false, replacedAskId: Long? = null,
        ): FeelAsk? {
            val candidates = activities
                .filter { it.id !in feelIds }
                .mapNotNull { a ->
                    val date = a.startTimeLocal?.toLocalDate() ?: a.startTime.atZone(zone).toLocalDate()
                    val relative = when (date) {
                        today -> "today"
                        today.minusDays(1) -> "yesterday"
                        else -> return@mapNotNull null
                    }
                    a to relative
                }
            val chosen = when {
                replacedAskId != null -> candidates.firstOrNull { (a, _) -> a.id == replacedAskId }
                dateAsked -> null
                else -> candidates.filter { (a, _) -> a.id !in askedIds }.maxWithOrNull(compareBy({ (a, _) -> a.startTime }, { (a, _) -> a.id }))
            }
            return chosen?.let { (a, relative) -> of(a, relative) }
        }

        fun of(a: WorkoutActivity, relative: String) = FeelAsk(a.id, a.typeKey, relative, a.durationSeconds?.let { (it / SECONDS).toInt() })
    }
}
