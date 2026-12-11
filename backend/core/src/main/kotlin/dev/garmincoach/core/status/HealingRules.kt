package dev.garmincoach.core.status

import dev.garmincoach.core.body.BodyAnswer
import dev.garmincoach.core.body.BodyEpisodes
import dev.garmincoach.core.body.BodyKind
import dev.garmincoach.core.body.BodyLogRow
import dev.garmincoach.core.body.BodyPart
import dev.garmincoach.core.body.BodySeverity
import dev.garmincoach.core.body.ClosedBy
import dev.garmincoach.core.body.ClosedEpisode
import dev.garmincoach.core.body.PartEpisodes
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** ADR 0014 S13-S15: spots, the usual healing duration and the healing state. Pure. */
object HealingRules {
    const val MIN_USUAL_EPISODES = 3
    const val MAX_USUAL_EPISODES = 8

    /** S15: P25/P50/P75 of the durations of the most recent <= 8 GONE episodes of [kind]; null below 3. */
    fun usual(closed: List<ClosedEpisode>, kind: BodyKind): Usual? {
        val durations = closed.filter { it.closedBy == ClosedBy.GONE && it.onsetKind == kind }
            .sortedBy { it.end }
            .takeLast(MAX_USUAL_EPISODES)
            .map { it.days }
        if (durations.size < MIN_USUAL_EPISODES) return null
        return Usual(
            Percentiles.nearestRank(durations, 25),
            Percentiles.nearestRank(durations, 50),
            Percentiles.nearestRank(durations, 75),
            durations.size,
        )
    }

    /** S15, first match. [answers] are the episode's answers oldest first (GONE never, it closes the episode). */
    fun state(answers: List<BodyAnswer>, severity: BodySeverity, day: Int, usual: Usual?): HealingState {
        val latest = answers.lastOrNull()
        return when {
            latest == BodyAnswer.WORSE -> HealingState.WORSE
            latest == null -> HealingState.NEW
            answers.size >= 2 && answers.takeLast(2).all { it == BodyAnswer.BETTER } && severity == BodySeverity.MILD -> HealingState.NEARLY_GONE
            usual != null && day > usual.high -> HealingState.SLOWER_THAN_USUAL
            usual != null -> HealingState.ON_TRACK
            latest == BodyAnswer.BETTER -> HealingState.IMPROVING
            else -> HealingState.UNCHANGED
        }
    }

    /** The open spot of one part's [rows] on [today], or null when the part has no open episode. */
    fun spot(part: BodyPart, rows: List<BodyLogRow>, today: LocalDate, episodes: PartEpisodes = BodyEpisodes.of(rows, today)): Spot? {
        val ep = episodes.openToday ?: return null
        val day = (ChronoUnit.DAYS.between(ep.since, today) + 1).toInt()
        val usual = usual(episodes.closed, ep.onsetKind)
        val byDate = rows.filter { !it.date.isAfter(today) }.associateBy { it.date }
        val days = generateSequence(ep.since) { it.plusDays(1) }.takeWhile { !it.isAfter(today) }
            .map { d -> byDate[d].let { SpotDay(d, it?.severity, it?.answer) } }.toList()
        return Spot(
            part = part,
            kind = ep.kind,
            severity = ep.severity,
            onsetSeverity = ep.onsetSeverity,
            since = ep.since,
            day = day,
            lastEntryDate = ep.lastEntryDate,
            trend = ep.trend,
            healingState = state(ep.answers, ep.severity, day, usual),
            usual = usual,
            earlierEpisodes = episodes.closed.count { it.onsetKind == ep.onsetKind },
            answeredToday = byDate[today]?.answer != null,
            days = days,
            flags = ep.flags(today),
        )
    }

    /** S13: every open spot, by latest entry (newest first), then severity (worst first), then catalogue order. */
    fun spots(rows: List<BodyLogRow>, today: LocalDate): List<Spot> {
        val byPart = rows.sortedBy { it.date }.groupBy { it.part }
        return BodyPart.entries.mapNotNull { part -> byPart[part]?.let { spot(part, it, today) } }
            .sortedWith(
                compareByDescending<Spot> { it.lastEntryDate }
                    .thenByDescending { it.severity.ordinal }
                    .thenBy { it.part.ordinal },
            )
    }
}
