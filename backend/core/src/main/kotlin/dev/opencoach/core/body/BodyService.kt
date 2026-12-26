package dev.opencoach.core.body

import dev.opencoach.core.model.BodyPart
import dev.opencoach.core.model.UserId
import dev.opencoach.core.body.port.BodyLogRepository
import dev.opencoach.core.journal.port.JournalEntryQueries
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

class InvalidBodyEntryException(message: String) : RuntimeException(message)

/** Today has no rating for the part (DELETE). */
class NoBodyEntryException(message: String) : RuntimeException(message)

/** The part was not open before today (follow-up answer). */
class NoFollowUpException(message: String) : RuntimeException(message)

data class TodayEntry(
    val part: BodyPart,
    val kind: BodyKind?,
    val severity: BodySeverity?,
    val answer: BodyAnswer?,
    val ratingTagActivityId: Long?,
    val answerTagActivityId: Long?,
    val updatedAt: Instant,
)

data class LastRating(val date: LocalDate, val kind: BodyKind, val severity: BodySeverity)

data class FollowUp(
    val part: BodyPart,
    val last: LastRating,
    val onsetAfter: List<OnsetCause>,
    val since: LocalDate,
)

/** A part whose episode the person closed ("weg") on [endedOn] (ADR 0025 A10.5: the coach asks whether it is still fine). */
data class ClosedSpot(val part: BodyPart, val endedOn: LocalDate)

data class TagOption(val activityId: Long, val typeKey: String, val name: String?, val startTimeLocal: LocalDateTime)

data class Body(
    val open: List<OpenPart>,
    val today: List<TodayEntry>,
    val followUps: List<FollowUp>,
    val tagOptions: List<TagOption>,
)

/** ADR 0009 sections 2 and 4: orchestrates the body log over [BodyLogRepository]. Only today is written. */
class BodyService(
    private val repo: BodyLogRepository,
    private val clock: Clock,
    private val zone: ZoneId,
    private val journal: JournalEntryQueries,
) {
    fun today(): LocalDate = LocalDate.now(clock.withZone(zone))

    fun body(userId: UserId): Body = body(userId, today(), Instant.now(clock))

    /** B19: the caller's one `today`/`now` for the whole request ([today] is the local date of [now]). */
    fun body(userId: UserId, today: LocalDate, now: Instant): Body {
        val byPart = repo.all(userId).groupBy { it.part }
        val lookup = ActivityLookup(userId)
        val open = mutableListOf<OpenPart>()
        val todayEntries = mutableListOf<TodayEntry>()
        val followUps = mutableListOf<FollowUp>()
        for (part in BodyPart.entries) {
            val rows = byPart[part] ?: continue
            val episodes = BodyEpisodes.of(rows, today)
            episodes.openToday?.let { ep ->
                open += OpenPart(
                    part = part,
                    kind = ep.kind,
                    severity = ep.severity,
                    since = ep.since,
                    lastEntryDate = ep.lastEntryDate,
                    trend = ep.trend,
                    source = ep.source,
                    flags = ep.flags(today),
                    onsetAfter = onsetAfter(ep, lookup),
                )
            }
            rows.lastOrNull { it.date == today }?.let { row ->
                todayEntries += TodayEntry(
                    part, row.kind, row.severity, row.answer, row.ratingTagActivityId, row.answerTagActivityId, row.updatedAt,
                )
            }
            val before = episodes.openBeforeToday
            if (episodes.followUpDue && before != null) {
                followUps += FollowUp(
                    part = part,
                    last = LastRating(before.lastRatingDate, before.kind, before.severity),
                    onsetAfter = onsetAfter(before, lookup),
                    since = before.since,
                )
            }
        }
        return Body(open, todayEntries, followUps, tagOptions(userId, today, now))
    }

    /**
     * ADR 0025 A10.5: the parts whose episode was closed by a GONE answer on one of the last [CLOSED_DAYS] days before today and
     * that have no open episode now (nothing rated again since), catalogue order. A lapsed episode is not "closed": nobody said it was gone.
     */
    fun recentlyClosed(userId: UserId): List<ClosedSpot> {
        val today = today()
        val from = today.minusDays(CLOSED_DAYS)
        return repo.all(userId).groupBy { it.part }.mapNotNull { (part, rows) ->
            val episodes = BodyEpisodes.of(rows, today)
            if (episodes.openToday != null) return@mapNotNull null
            episodes.closed.lastOrNull()?.takeIf { it.closedBy == ClosedBy.GONE && it.end.isBefore(today) && !it.end.isBefore(from) }
                ?.let { ClosedSpot(part, it.end) }
        }.sortedBy { it.part.ordinal }
    }

    /** The rows of [date] as today-entries, catalogue order (read-only; `GET /api/dashboard` for any date). */
    fun entriesOn(userId: UserId, date: LocalDate): List<TodayEntry> =
        repo.all(userId).filter { it.date == date }.sortedBy { it.part.ordinal }.map {
            TodayEntry(it.part, it.kind, it.severity, it.answer, it.ratingTagActivityId, it.answerTagActivityId, it.updatedAt)
        }

    /** Section 2 onset cause: the onset rating's tag (TAGGED), else the activities of the day before (AUTO). */
    private fun onsetAfter(ep: Episode, lookup: ActivityLookup): List<OnsetCause> {
        // B15: a tag whose activity is missing (or has no type) is "not attributed", never the AUTO fallback.
        val tag = ep.onsetTagActivityId
        if (tag != null) return listOfNotNull(lookup.activity(tag)?.let { OnsetCause(it, OnsetSource.TAGGED) })
        return lookup.onDay(ep.since.minusDays(1)).map { OnsetCause(it, OnsetSource.AUTO) }
    }

    /** Per-call memo: a tag or onset day shared by several parts/episodes is read once (results are unchanged). */
    private inner class ActivityLookup(private val userId: UserId) {
        private val byId = HashMap<Long, BodyActivity?>()
        private val byDay = HashMap<LocalDate, List<BodyActivity>>()

        fun activity(id: Long): BodyActivity? =
            if (byId.containsKey(id)) byId[id] else repo.activity(userId, id).also { byId[id] = it }

        fun onDay(day: LocalDate): List<BodyActivity> = byDay.getOrPut(day) { repo.activitiesByLocalDate(userId, day, day) }
    }

    /** Section 2 tag options for today: started before now, local date in [D-2, D], newest first, at most 6. */
    fun tagOptions(userId: UserId): List<TagOption> = tagOptions(userId, today(), Instant.now(clock))

    fun tagOptions(userId: UserId, today: LocalDate, now: Instant): List<TagOption> {
        return repo.activitiesByLocalDate(userId, today.minusDays(2), today)
            .filter { it.startTime.isBefore(now) }
            .sortedByDescending { it.startTime }
            .take(MAX_TAG_OPTIONS)
            .map { TagOption(it.id, it.typeKey, it.name, it.startTimeLocal) }
    }

    fun putRating(userId: UserId, part: BodyPart, kind: BodyKind, severity: BodySeverity, tagActivityId: Long? = null): Body {
        val instant = Instant.now(clock)
        val today = localDate(instant)
        requireTag(userId, tagActivityId, today, instant)
        val now = instant.truncatedTo(ChronoUnit.SECONDS)
        val existing = repo.find(userId, today, part)
        repo.upsert(
            userId,
            BodyLogRow(
                date = today,
                part = part,
                kind = kind,
                severity = severity,
                answer = existing?.answer,
                ratingTagActivityId = tagActivityId,
                answerTagActivityId = existing?.answerTagActivityId,
                source = BodySource.USER,
                createdAt = existing?.createdAt ?: now,
                updatedAt = now,
            ),
        )
        return body(userId, today, instant)
    }

    fun deleteRating(userId: UserId, part: BodyPart): Body {
        val instant = Instant.now(clock)
        val today = localDate(instant)
        val existing = repo.find(userId, today, part)
        if (existing == null || existing.kind == null) throw NoBodyEntryException("No rating for this part today")
        if (existing.answer == null) {
            repo.delete(userId, today, part)
        } else {
            repo.upsert(
            userId,
                existing.copy(kind = null, severity = null, ratingTagActivityId = null, source = BodySource.USER, updatedAt = instant.truncatedTo(ChronoUnit.SECONDS)),
            )
        }
        return body(userId, today, instant)
    }

    fun putAnswer(userId: UserId, part: BodyPart, answer: BodyAnswer, tagActivityId: Long? = null): Body {
        val instant = Instant.now(clock)
        val today = localDate(instant)
        requireTag(userId, tagActivityId, today, instant)
        val rows = repo.all(userId).filter { it.part == part }
        if (BodyEpisodes.of(rows, today).openBeforeToday == null) throw NoFollowUpException("This part has no follow-up today")
        val now = instant.truncatedTo(ChronoUnit.SECONDS)
        val existing = repo.find(userId, today, part)
        repo.upsert(
            userId,
            BodyLogRow(
                date = today,
                part = part,
                kind = existing?.kind,
                severity = existing?.severity,
                answer = answer,
                ratingTagActivityId = existing?.ratingTagActivityId,
                answerTagActivityId = tagActivityId,
                source = BodySource.USER,
                createdAt = existing?.createdAt ?: now,
                updatedAt = now,
            ),
        )
        return body(userId, today, instant)
    }

    fun painPatterns(userId: UserId): PainPatterns = painPatterns(userId, today())

    /** B19: [today] is the caller's one request date. */
    fun painPatterns(userId: UserId, today: LocalDate): PainPatterns {
        val rows = repo.all(userId).filter { !it.date.isAfter(today) }
        if (rows.isEmpty()) return PainPatterns(PainPatterns.MIN_OBSERVATIONS, emptyList())
        val from = rows.minOf { it.date }.minusDays(1)
        val byDay = repo.activitiesByLocalDate(userId, from, today.minusDays(1)).groupBy { it.startTimeLocal.toLocalDate() }
        val entriesByDay = journal.entriesIn(userId, from, today.minusDays(1)).groupBy { it.date }
        return PainPatterns.of(rows, today, { day -> byDay[day].orEmpty() }, ActivityLookup(userId)::activity, { day -> entriesByDay[day].orEmpty() })
    }

    private fun requireTag(userId: UserId, tagActivityId: Long?, today: LocalDate, now: Instant) {
        if (tagActivityId != null && tagOptions(userId, today, now).none { it.activityId == tagActivityId }) {
            throw InvalidBodyEntryException("tagActivityId is not one of today's tag options")
        }
    }

    private fun localDate(instant: Instant): LocalDate = LocalDate.ofInstant(instant, zone)

    private companion object {
        const val CLOSED_DAYS = 14L
        const val MAX_TAG_OPTIONS = 6
    }
}
