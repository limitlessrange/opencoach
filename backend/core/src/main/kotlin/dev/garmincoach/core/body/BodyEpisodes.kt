package dev.garmincoach.core.body

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** An open episode of one part as of some day (ADR 0009 section 2). */
data class Episode(
    val since: LocalDate,
    val kind: BodyKind,
    val severity: BodySeverity,
    val lastEntryDate: LocalDate,
    val lastRatingDate: LocalDate,
    /** Latest answer in this episode, null when none yet. */
    val trend: BodyAnswer?,
    /** Answers of this episode, oldest first (GONE closes, so never present). */
    val answers: List<BodyAnswer>,
    /** Source and tag of the onset row. */
    val source: BodySource,
    val onsetTagActivityId: Long?,
    /** ADR 0014 S14: kind and severity of the onset rating (the current [kind]/[severity] may have changed since). */
    val onsetKind: BodyKind = kind,
    val onsetSeverity: BodySeverity = severity,
) {
    fun flags(today: LocalDate): List<BodyFlag> = buildList {
        if (kind == BodyKind.PAIN && severity == BodySeverity.BAD) add(BodyFlag.BAD_PAIN)
        if (ChronoUnit.DAYS.between(since, today) >= BodyEpisodes.LAPSE_DAYS) add(BodyFlag.PERSISTENT)
        if (answers.size >= 3 && answers.takeLast(3).all { it == BodyAnswer.WORSE }) add(BodyFlag.WORSENING)
    }
}

/** A pain-pattern observation before attribution: an onset (WORSE) or an applied answer. */
data class RawObservation(
    val date: LocalDate,
    val outcome: BodyAnswer,
    val tagActivityId: Long?,
)

/** Result of walking one part's rows. */
data class PartEpisodes(
    /** The open episode after all rows <= today, null when closed or lapsed by today. */
    val openToday: Episode?,
    /** The open episode after rows < today and within 14 days of today: the follow-up basis. */
    val openBeforeToday: Episode?,
    /** True when [openBeforeToday] is set and today's row has no answer. */
    val followUpDue: Boolean,
    /** Observations from all rows <= today, oldest first (answer before onset within a row). */
    val observations: List<RawObservation>,
    /** ADR 0014 S14: every episode closed by today (GONE, or LAPSED after 14 days without an entry), oldest first. */
    val closed: List<ClosedEpisode> = emptyList(),
)

enum class ClosedBy { GONE, LAPSED }

/** ADR 0014 S14: [end] is the GONE row's date, or for LAPSED the last entry's date. */
data class ClosedEpisode(val since: LocalDate, val end: LocalDate, val onsetKind: BodyKind, val closedBy: ClosedBy) {
    /** Inclusive: the onset day is day 1. */
    val days: Int get() = (ChronoUnit.DAYS.between(since, end) + 1).toInt()
}

/** ADR 0009 section 2 "Episodes": pure, per part. */
object BodyEpisodes {
    const val LAPSE_DAYS = 14L

    /** [rows] are one part's rows, oldest first. Rows after [today] are ignored. */
    fun of(rows: List<BodyLogRow>, today: LocalDate): PartEpisodes {
        val upToToday = rows.filter { !it.date.isAfter(today) }
        val all = walk(upToToday)
        val before = walk(upToToday.filter { it.date.isBefore(today) }).episode.liveOn(today)
        val todayRow = upToToday.lastOrNull { it.date == today }
        val openToday = all.episode.liveOn(today)
        // The walk's last episode that is no longer live today has lapsed by today.
        val lapsedByToday = all.episode?.takeIf { openToday == null }?.let { ClosedEpisode(it.since, it.lastEntryDate, it.onsetKind, ClosedBy.LAPSED) }
        return PartEpisodes(
            openToday = openToday,
            openBeforeToday = before,
            followUpDue = before != null && todayRow?.answer == null,
            observations = all.observations,
            closed = all.closed + listOfNotNull(lapsedByToday),
        )
    }

    private fun Episode?.liveOn(today: LocalDate): Episode? =
        this?.takeIf { ChronoUnit.DAYS.between(it.lastEntryDate, today) <= LAPSE_DAYS }

    private class Walked(val episode: Episode?, val observations: List<RawObservation>, val closed: List<ClosedEpisode>)

    private fun walk(rows: List<BodyLogRow>): Walked {
        var ep: Episode? = null
        val observations = mutableListOf<RawObservation>()
        val closed = mutableListOf<ClosedEpisode>()
        for (row in rows) {
            val open = ep
            if (open != null && ChronoUnit.DAYS.between(open.lastEntryDate, row.date) > LAPSE_DAYS) {
                closed += ClosedEpisode(open.since, open.lastEntryDate, open.onsetKind, ClosedBy.LAPSED)
                ep = null
            }
            val answer = row.answer
            val afterLapse = ep
            // An answer while CLOSED is ignored entirely.
            if (answer != null && afterLapse != null) {
                observations += RawObservation(row.date, answer, row.answerTagActivityId)
                ep = if (answer == BodyAnswer.GONE) {
                    closed += ClosedEpisode(afterLapse.since, row.date, afterLapse.onsetKind, ClosedBy.GONE)
                    null
                } else {
                    afterLapse.copy(trend = answer, answers = afterLapse.answers + answer, lastEntryDate = row.date)
                }
            }
            val kind = row.kind
            val severity = row.severity
            if (kind != null && severity != null) {
                val current = ep
                if (current == null) {
                    observations += RawObservation(row.date, BodyAnswer.WORSE, row.ratingTagActivityId)
                    ep = Episode(
                        since = row.date,
                        kind = kind,
                        severity = severity,
                        lastEntryDate = row.date,
                        lastRatingDate = row.date,
                        trend = null,
                        answers = emptyList(),
                        source = row.source,
                        onsetTagActivityId = row.ratingTagActivityId,
                    )
                } else {
                    ep = current.copy(kind = kind, severity = severity, lastEntryDate = row.date, lastRatingDate = row.date)
                }
            }
        }
        return Walked(ep, observations, closed)
    }
}
