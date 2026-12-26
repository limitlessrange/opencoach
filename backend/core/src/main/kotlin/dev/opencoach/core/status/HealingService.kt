package dev.opencoach.core.status

import dev.opencoach.core.body.HealingRules
import dev.opencoach.core.model.UserId
import dev.opencoach.core.body.BodyEpisodes
import dev.opencoach.core.model.BodyPart
import dev.opencoach.core.body.BodyService
import dev.opencoach.core.body.port.BodyLogQueries
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

/** The part id is not one of the ADR 0009 catalogue ids. Fixed text: the input is never echoed. */
class InvalidPartException : RuntimeException("Unknown body part")

/** ADR 0014 section 3 `GET /api/healing/{part}`: one part's open episode, its past episodes and its patterns. */
class HealingService(
    private val bodyLog: BodyLogQueries,
    private val body: BodyService,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    fun healing(userId: UserId, partId: String): Healing {
        val part = BodyPart.fromId(partId) ?: throw InvalidPartException()
        val today = LocalDate.now(clock.withZone(zone))
        val rows = bodyLog.all(userId).filter { it.part == part && !it.date.isAfter(today) }.sortedBy { it.date }
        val episodes = BodyEpisodes.of(rows, today)
        val open = HealingRules.spot(part, rows, today, episodes)
        val reports = if (open == null) {
            emptyList()
        } else {
            val byDay = bodyLog.activitiesByLocalDate(userId, open.since, today).groupBy { it.startTimeLocal.toLocalDate() }
            rows.filter { !it.date.isBefore(open.since) }.map { row ->
                HealingReport(
                    date = row.date,
                    kind = row.kind,
                    severity = row.severity,
                    answer = row.answer,
                    sessionsThatDay = byDay[row.date].orEmpty().sortedBy { it.startTime }.map { SessionThatDay(it.id, it.typeKey, it.name) },
                )
            }
        }
        val past = episodes.closed.sortedByDescending { it.end }.take(MAX_PAST)
            .map { PastEpisode(it.since, it.end, it.days, it.onsetKind, it.closedBy) }
        val usualKind = open?.let { checkNotNull(episodes.openToday).onsetKind } ?: past.firstOrNull()?.kind
        return Healing(
            part = part,
            open = open,
            reports = reports,
            past = past,
            usual = usualKind?.let { HealingRules.usual(episodes.closed, it) },
            patterns = body.painPatterns(userId, today).parts.firstOrNull { it.part == part },
        )
    }

    private companion object {
        const val MAX_PAST = 20
    }
}
