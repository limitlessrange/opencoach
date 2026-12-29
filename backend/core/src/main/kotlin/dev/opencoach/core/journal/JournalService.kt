package dev.opencoach.core.journal

import dev.opencoach.core.model.UserId
import dev.opencoach.core.model.BodyPart
import dev.opencoach.core.effect.port.InsightsQueries
import dev.opencoach.core.journal.port.ClosedQuestionQueries
import dev.opencoach.core.journal.port.JournalQueries
import dev.opencoach.core.journal.port.JournalRepository
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.LocalTime
import java.time.ZoneId

/**
 * ADR 0010 sections 2, 5 and 7: writes for today and yesterday only, open moments, label and dismiss. One
 * `today`/`now` per request (ADR 0009 B19).
 */
class JournalService(
    private val repo: JournalRepository,
    private val queries: JournalQueries,
    private val sessions: InsightsQueries,
    private val answered: ClosedQuestionQueries,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    private inner class Request(val userId: UserId, val today: LocalDate, val now: Instant) {
        val yesterday: LocalDate = today.minusDays(1)

        /** Read once per request: label/dismiss check the moment and then return the journal (only journal tables change between). */
        val activities: List<Window> by lazy { MomentDetector.activityWindows(sessions.sessions(userId)) }
    }

    private fun request(userId: UserId): Request {
        val now = clock.instant()
        return Request(userId, LocalDate.ofInstant(now, zone), now)
    }

    /** `GET /api/journal`: one `today`/`now` per call (ADR 0009 B19). */
    fun journal(userId: UserId): Journal = journal(request(userId))

    /** The journal for a caller that already fixed its `today`/`now` (the home, ADR 0009 B19). */
    fun journal(userId: UserId, today: LocalDate, now: Instant): Journal = journal(Request(userId, today, now))

    /** `PUT /api/journal/{day}/{item}`: upsert; returns the full journal. */
    fun put(userId: UserId, day: JournalDayRef, item: JournalItem, time: LocalTime?, parts: List<BodyPart>): Journal = put(request(userId), day, item, time, parts)

    /**
     * As [put] for a caller that read the clock once ([now]) and resolved [day] from it (ADR 0025 A13 e); the entries of today and
     * yesterday are returned like `GET /api/journal` does for that instant.
     */
    fun put(userId: UserId, now: Instant, day: JournalDayRef, item: JournalItem, time: LocalTime?, parts: List<BodyPart>): Journal =
        put(Request(userId, LocalDate.ofInstant(now, zone), now), day, item, time, parts)

    /** The entries logged on [date] (a light read: no moment detection), in catalogue order. */
    fun entriesOn(userId: UserId, date: LocalDate): List<JournalEntry> = repo.entriesIn(userId, date, date).sortedBy { it.item.ordinal }

    private fun put(r: Request, day: JournalDayRef, item: JournalItem, time: LocalTime?, parts: List<BodyPart>): Journal {
        val userId = r.userId
        val ordered = checkedParts(item, parts)
        val date = if (day == JournalDayRef.TODAY) r.today else r.yesterday
        repo.upsert(userId, JournalEntry(date, item, time?.truncatedTo(ChronoUnit.MINUTES), ordered, EntrySource.USER, null, r.now, r.now))
        return journal(r)
    }

    /** `DELETE /api/journal/{day}/{item}`: [NoJournalEntryException] when absent; dismisses a linked moment. */
    fun delete(userId: UserId, day: JournalDayRef, item: JournalItem): Journal {
        val r = request(userId)
        val date = if (day == JournalDayRef.TODAY) r.today else r.yesterday
        if (!repo.delete(userId, date, item, r.now)) throw NoJournalEntryException("No journal entry for $item on $date")
        return journal(r)
    }

    /** `PUT /api/journal/moments/{id}/label`: [NoMomentException] unless open; [InvalidJournalEntryException] for an item outside its options. */
    fun label(userId: UserId, momentId: String, item: JournalItem, parts: List<BodyPart>): Journal = label(userId, momentId) { item to parts }

    /**
     * Label with a lazily parsed body, ONE clock read per request (ADR 0010 J14): the moment must be open (404) BEFORE
     * [body] runs, and [body] may throw [InvalidJournalEntryException] (400 after 404, section 7).
     */
    fun label(userId: UserId, momentId: String, body: () -> Pair<JournalItem, List<BodyPart>>): Journal {
        val r = request(userId)
        val c = openCandidate(r, momentId)
        val (item, parts) = body()
        if (item !in MomentRules.LABEL_OPTIONS.getValue(c.kind)) {
            throw InvalidJournalEntryException("$item is not a label option for a ${c.kind} moment")
        }
        val ordered = checkedParts(item, parts)
        val time = c.start.atZone(zone).toLocalTime().truncatedTo(ChronoUnit.MINUTES)
        val entry = JournalEntry(c.date, item, time, ordered, EntrySource.AUTO_CONFIRMED, c.id, r.now, r.now)
        repo.label(userId, entry, MomentState(c.id, c.date, MomentStatus.LABELLED, item, null, r.now, r.now))
        return journal(r)
    }

    /** `PUT /api/journal/moments/{id}/dismiss`. */
    fun dismiss(userId: UserId, momentId: String, reason: DismissReason?): Journal = dismiss(userId, momentId) { reason }

    /** As [label]: 404 first, then [reason] is evaluated, one clock read (J14). */
    fun dismiss(userId: UserId, momentId: String, reason: () -> DismissReason?): Journal {
        val r = request(userId)
        val c = openCandidate(r, momentId)
        val dismissReason = reason()
        repo.dismiss(userId, MomentState(c.id, c.date, MomentStatus.DISMISSED, null, dismissReason, r.now, r.now))
        return journal(r)
    }

    private fun checkedParts(item: JournalItem, parts: List<BodyPart>): List<BodyPart> {
        val ordered = parts.distinct().sortedBy { it.ordinal }
        if (ordered.isNotEmpty() && !item.bodyParts) throw InvalidJournalEntryException("$item does not take body parts")
        return ordered
    }

    private fun candidates(r: Request): List<MomentCandidate> {
        val open = MomentDetector.detect(queries.bodyBatteryEvents(r.userId, r.yesterday, r.today), r.activities)
        val acted = repo.momentStates(r.userId, r.yesterday).map { it.id }.toSet()
        return open.filter { it.id !in acted }
    }

    private fun openCandidate(r: Request, id: String): MomentCandidate =
        candidates(r).firstOrNull { it.id == id }
            ?: throw NoMomentException("No open moment $id")

    /**
     * The open moments minus those Energie already has an answer to (ADR 0034 section 20.6). Only for the list: [openCandidate] still finds such a moment, so
     * a label or a dismiss from a second device that still shows it is kept.
     */
    private fun listed(r: Request): List<MomentCandidate> {
        val open = candidates(r)
        if (open.isEmpty()) return open
        val closed = answered.closedSpans(r.userId, r.yesterday.minusDays(1), r.today)
        return open.filter { c -> closed.none { SameMoment.of(c.start, c.end, it.start, it.end) } }
    }

    private fun journal(r: Request): Journal {
        val entries = repo.entriesIn(r.userId, r.yesterday, r.today).sortedBy { it.item.ordinal }
        val open = listed(r)
        val span = MomentDetector.heartRateSpan(open, zone)
        val samples = if (span == null) emptyList() else queries.heartRateSamples(r.userId, span.start, span.end)
        val moments = open.map { c ->
            Moment(
                c.id, c.date, c.kind, c.eventType,
                c.start.atZone(zone).toLocalDateTime(), c.end.atZone(zone).toLocalDateTime(),
                MomentDetector.durationMinutes(c.durationSeconds), c.impact,
                MomentDetector.heartRate(c, zone, samples, r.activities),
                MomentRules.LABEL_OPTIONS.getValue(c.kind),
            )
        }
        return Journal(
            JournalDay(r.today, entries.filter { it.date == r.today }),
            JournalDay(r.yesterday, entries.filter { it.date == r.yesterday }),
            moments,
        )
    }
}
