package dev.opencoach.core.journal

import dev.opencoach.core.model.UserId
import dev.opencoach.core.TEST_USER
import dev.opencoach.core.model.BodyPart
import dev.opencoach.core.owner.*
import dev.opencoach.core.insights.FakeInsightsQueries
import dev.opencoach.core.journal.port.ClosedSpan
import dev.opencoach.core.journal.port.HeartRateSample
import dev.opencoach.core.effect.port.InsightSession
import dev.opencoach.core.journal.port.JournalQueries
import dev.opencoach.core.journal.port.StoredBbEvent
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

/** ADR 0010 sections 2, 5 and 7. Clock: 2026-11-22 10:00 UTC, so today = 11-22 and yesterday = 11-21. */
class JournalServiceTest {
    private val repo = FakeJournalRepository()
    private val queries = FakeJournalQueries()
    private val sessions = FakeInsightsQueries()
    private val answered = FakeClosedQuestions()
    private val now = Instant.parse("2026-11-22T10:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private val service = JournalService(repo, queries, sessions, answered,clock, ZoneOffset.UTC)

    private val today = LocalDate.parse("2026-11-22")
    private val yesterday = LocalDate.parse("2026-11-21")
    private val momentStart = Instant.parse("2026-11-21T15:10:20Z")

    private fun recovery(at: Instant = momentStart, date: LocalDate = yesterday, duration: Long = 3000, impact: Int? = 12) =
        queries.events.add(StoredBbEvent(date, "RECOVERY", at, duration, impact))

    private fun openId(): String = service.journal(TEST_USER).moments.single().id

    @Test
    fun `label and dismiss read the sessions once per request`() {
        recovery()
        val labelId = openId()
        sessions.calls = 0
        service.label(TEST_USER, labelId, JournalItem.SAUNA, emptyList())
        assertThat(sessions.calls).isEqualTo(1)

        recovery(at = momentStart.plusSeconds(7200))
        val dismissId = service.journal(TEST_USER).moments.single().id
        sessions.calls = 0
        service.dismiss(TEST_USER, dismissId, null)
        assertThat(sessions.calls).isEqualTo(1)
    }

    // --- answered or put aside in Energie (ADR 0034 section 20.6) ---

    private fun closed(from: String, to: String, date: LocalDate = yesterday) {
        answered.spans.getOrPut(TEST_USER) { mutableListOf() } += date to ClosedSpan(Instant.parse(from), Instant.parse(to))
    }

    @Test
    fun `a moment that Energie already has an answer to is not listed`() {
        recovery() // 15:10:20 to 16:00:20
        closed("2026-11-21T15:00:00Z", "2026-11-21T16:00:00Z")

        assertThat(service.journal(TEST_USER).moments).isEmpty()
        assertThat(repo.moments).describedAs("nothing is written to the diary").isEmpty()
        assertThat(repo.entries).isEmpty()
    }

    @Test
    fun `less than half of the moment inside the question leaves it listed`() {
        recovery()
        closed("2026-11-21T14:00:00Z", "2026-11-21T15:35:00Z") // 24:40 of the 50 minutes

        assertThat(service.journal(TEST_USER).moments).hasSize(1)
    }

    @Test
    fun `label and dismiss still work on a moment that only Energie closed`() {
        recovery()
        recovery(at = momentStart.plusSeconds(7200))
        closed("2026-11-21T15:00:00Z", "2026-11-21T19:00:00Z")
        assertThat(service.journal(TEST_USER).moments).isEmpty()

        service.label(TEST_USER, "RECOVERY-${momentStart.epochSecond}", JournalItem.SPORTS_MASSAGE, emptyList())
        service.dismiss(TEST_USER, "RECOVERY-${momentStart.plusSeconds(7200).epochSecond}", null)

        assertThat(repo.entries.keys).containsExactly(yesterday to JournalItem.SPORTS_MASSAGE)
        assertThat(repo.moments.values.map { it.status }).containsExactlyInAnyOrder(MomentStatus.LABELLED, MomentStatus.DISMISSED)
    }

    @Test
    fun `the answers of Energie are only read when a moment is open`() {
        service.journal(TEST_USER)

        assertThat(answered.calls).isZero()
    }

    @Test
    fun `the times of an acted moment come from its id and from the event with that id, else an hour`() {
        val start = Instant.parse("2026-11-21T15:10:20Z")
        fun state(id: String) = MomentState(id, yesterday, MomentStatus.DISMISSED, null, null, now, now)
        val states = listOf(state("RECOVERY-${start.epochSecond}"), state("STRESS-${start.epochSecond}"), state("NAP-${start.plusSeconds(60).epochSecond}"), state("odd"))
        val events = listOf(StoredBbEvent(yesterday, "RECOVERY", start, 3000, 12), StoredBbEvent(yesterday, "STRESS", start, null, -5))

        assertThat(MomentDetector.actedWindows(states, events)).containsExactly(
            Window(start, start.plusSeconds(3000)),
            Window(start, start.plusSeconds(3600)), // the event has no duration
            Window(start.plusSeconds(60), start.plusSeconds(3660)), // the event is not stored any more
        )
    }

    // --- writes ---

    @Test
    fun `put writes today and yesterday entries`() {
        service.put(TEST_USER, JournalDayRef.TODAY, JournalItem.SAUNA, null, emptyList())
        val j = service.put(TEST_USER, JournalDayRef.YESTERDAY, JournalItem.ALCOHOL, LocalTime.of(21, 30, 45), emptyList())
        assertThat(j.today.date).isEqualTo(today)
        assertThat(j.today.entries.map { it.item }).containsExactly(JournalItem.SAUNA)
        assertThat(j.yesterday.entries.single()).isEqualTo(
            JournalEntry(yesterday, JournalItem.ALCOHOL, LocalTime.of(21, 30), emptyList(), EntrySource.USER, null, now, now),
        )
    }

    @Test
    fun `entries come back in catalogue order`() {
        service.put(TEST_USER, JournalDayRef.TODAY, JournalItem.ILL, null, emptyList())
        val j = service.put(TEST_USER, JournalDayRef.TODAY, JournalItem.SAUNA, null, emptyList())
        assertThat(j.today.entries.map { it.item }).containsExactly(JournalItem.SAUNA, JournalItem.ILL)
    }

    @Test
    fun `a non body-part item with parts is invalid and writes nothing`() {
        assertThatThrownBy { service.put(TEST_USER, JournalDayRef.TODAY, JournalItem.SAUNA, null, listOf(BodyPart.LOWER_BACK)) }
            .isInstanceOf(InvalidJournalEntryException::class.java)
        assertThat(repo.entries).isEmpty()
    }

    @Test
    fun `parts come back in catalogue order with duplicates collapsed`() {
        val j = service.put(TEST_USER, 
            JournalDayRef.TODAY, JournalItem.SPORTS_MASSAGE, null,
            listOf(BodyPart.LOWER_BACK, BodyPart.NECK_FRONT, BodyPart.LOWER_BACK),
        )
        assertThat(j.today.entries.single().parts).containsExactly(BodyPart.NECK_FRONT, BodyPart.LOWER_BACK)
    }

    @Test
    fun `put on an existing entry replaces time and parts and keeps source moment and created at`() {
        recovery()
        service.label(TEST_USER, openId(), JournalItem.SPORTS_MASSAGE, listOf(BodyPart.NECK_FRONT))
        val later = JournalService(repo, queries, sessions, answered,Clock.fixed(now.plusSeconds(60), ZoneOffset.UTC), ZoneOffset.UTC)
        val e = later.put(TEST_USER, JournalDayRef.YESTERDAY, JournalItem.SPORTS_MASSAGE, LocalTime.of(9, 0), listOf(BodyPart.LOWER_BACK))
            .yesterday.entries.single()
        assertThat(e.source).isEqualTo(EntrySource.AUTO_CONFIRMED)
        assertThat(e.momentId).isEqualTo("RECOVERY-${momentStart.epochSecond}")
        assertThat(e.createdAt).isEqualTo(now)
        assertThat(e.updatedAt).isEqualTo(now.plusSeconds(60))
        assertThat(e.time).isEqualTo(LocalTime.of(9, 0))
        assertThat(e.parts).containsExactly(BodyPart.LOWER_BACK)
    }

    @Test
    fun `delete of an absent entry is a NoJournalEntry error`() {
        assertThatThrownBy { service.delete(TEST_USER, JournalDayRef.TODAY, JournalItem.SAUNA) }
            .isInstanceOf(NoJournalEntryException::class.java)
    }

    @Test
    fun `delete removes the entry and returns the journal`() {
        service.put(TEST_USER, JournalDayRef.TODAY, JournalItem.SAUNA, null, emptyList())
        assertThat(service.delete(TEST_USER, JournalDayRef.TODAY, JournalItem.SAUNA).today.entries).isEmpty()
    }

    @Test
    fun `deleting a labelled entry dismisses its moment so it is not offered again`() {
        recovery()
        service.label(TEST_USER, openId(), JournalItem.SAUNA, emptyList())
        val j = service.delete(TEST_USER, JournalDayRef.YESTERDAY, JournalItem.SAUNA)
        assertThat(j.yesterday.entries).isEmpty()
        assertThat(j.moments).isEmpty()
        assertThat(repo.moments.values.single().status).isEqualTo(MomentStatus.DISMISSED)
    }

    @Test
    fun `the midnight boundary uses the clock and zone, not UTC`() {
        val auckland = ZoneId.of("Pacific/Auckland") // UTC+13: 2026-11-21 12:00Z is 2026-11-22 01:00 local
        val svc = JournalService(repo, queries, sessions, answered,Clock.fixed(Instant.parse("2026-11-21T12:00:00Z"), ZoneOffset.UTC), auckland)
        val j = svc.put(TEST_USER, JournalDayRef.TODAY, JournalItem.SAUNA, null, emptyList())
        assertThat(j.today.date).isEqualTo(today)
        assertThat(j.yesterday.date).isEqualTo(yesterday)
        assertThat(repo.entries.keys.single().first).isEqualTo(today)
    }

    // --- moments: list, label, dismiss ---

    @Test
    fun `journal lists open moments with local times, impact, minutes and label options`() {
        recovery()
        queries.events.add(StoredBbEvent(yesterday, "STRESS", Instant.parse("2026-11-21T09:30:00Z"), 2100, -6))
        val m = service.journal(TEST_USER).moments
        assertThat(m.map { it.eventType }).containsExactly("RECOVERY", "STRESS")
        val r = m.first()
        assertThat(r.id).isEqualTo("RECOVERY-${momentStart.epochSecond}")
        assertThat(r.date).isEqualTo(yesterday)
        assertThat(r.kind).isEqualTo(MomentKind.RELAXED)
        assertThat(r.start).isEqualTo(LocalDateTime.parse("2026-11-21T15:10:20"))
        assertThat(r.end).isEqualTo(LocalDateTime.parse("2026-11-21T16:00:20"))
        assertThat(r.durationMinutes).isEqualTo(50)
        assertThat(r.bodyBatteryImpact).isEqualTo(12)
        assertThat(r.labelOptions).isEqualTo(MomentRules.LABEL_OPTIONS.getValue(MomentKind.RELAXED))
        assertThat(m.last().bodyBatteryImpact).isEqualTo(-6)
        assertThat(m.last().kind).isEqualTo(MomentKind.STRESSFUL)
    }

    @Test
    fun `moments intersecting an activity are not offered`() {
        recovery()
        sessions.all.add(InsightSession(1, "running", momentStart.minusSeconds(600), null, 900.0, null))
        assertThat(service.journal(TEST_USER).moments).isEmpty()
    }

    @Test
    fun `label creates the entry with the moment's time source and moment id and returns no open moment`() {
        recovery()
        val id = openId()
        val j = service.label(TEST_USER, id, JournalItem.SPORTS_MASSAGE, listOf(BodyPart.LOWER_BACK))
        assertThat(j.yesterday.entries.single()).isEqualTo(
            JournalEntry(
                yesterday, JournalItem.SPORTS_MASSAGE, LocalTime.of(15, 10), listOf(BodyPart.LOWER_BACK),
                EntrySource.AUTO_CONFIRMED, id, now, now,
            ),
        )
        assertThat(j.moments).isEmpty()
        assertThat(repo.moments.getValue(id)).extracting("status", "item").containsExactly(MomentStatus.LABELLED, JournalItem.SPORTS_MASSAGE)
    }

    @Test
    fun `label keeps an existing entry unchanged`() {
        recovery()
        service.put(TEST_USER, JournalDayRef.YESTERDAY, JournalItem.SAUNA, LocalTime.of(7, 0), emptyList())
        val j = service.label(TEST_USER, openId(), JournalItem.SAUNA, emptyList())
        val e = j.yesterday.entries.single()
        assertThat(e.source).isEqualTo(EntrySource.USER)
        assertThat(e.time).isEqualTo(LocalTime.of(7, 0))
        assertThat(e.momentId).isNull()
        assertThat(j.moments).isEmpty()
    }

    @Test
    fun `label with an item outside the moment's options is invalid and leaves it open`() {
        recovery()
        val id = openId()
        assertThatThrownBy { service.label(TEST_USER, id, JournalItem.ALCOHOL, emptyList()) }.isInstanceOf(InvalidJournalEntryException::class.java)
        assertThat(repo.entries).isEmpty()
        assertThat(service.journal(TEST_USER).moments).hasSize(1)
    }

    @Test
    fun `label with parts on a non body-part item is invalid`() {
        recovery()
        assertThatThrownBy { service.label(TEST_USER, openId(), JournalItem.SAUNA, listOf(BodyPart.ABS)) }
            .isInstanceOf(InvalidJournalEntryException::class.java)
    }

    @Test
    fun `dismiss stores the reason and the moment is not offered again`() {
        recovery()
        val id = openId()
        val j = service.dismiss(TEST_USER, id, DismissReason.NAP)
        assertThat(j.moments).isEmpty()
        assertThat(repo.moments.getValue(id).reason).isEqualTo(DismissReason.NAP)
        assertThat(repo.entries).isEmpty()
    }

    @Test
    fun `dismiss without a reason stores null`() {
        recovery()
        val id = openId()
        service.dismiss(TEST_USER, id, null)
        assertThat(repo.moments.getValue(id)).extracting("status", "reason").containsExactly(MomentStatus.DISMISSED, null)
    }

    @Test
    fun `label and dismiss of an unknown moment are NoMoment even with a bad item`() {
        assertThatThrownBy { service.label(TEST_USER, "RECOVERY-1", JournalItem.ALCOHOL, emptyList()) }.isInstanceOf(NoMomentException::class.java)
        assertThatThrownBy { service.dismiss(TEST_USER, "RECOVERY-1", null) }.isInstanceOf(NoMomentException::class.java)
    }

    @Test
    fun `label and dismiss of a labelled or dismissed moment are NoMoment`() {
        recovery()
        val id = openId()
        service.label(TEST_USER, id, JournalItem.SAUNA, emptyList())
        assertThatThrownBy { service.label(TEST_USER, id, JournalItem.SAUNA, emptyList()) }.isInstanceOf(NoMomentException::class.java)
        assertThatThrownBy { service.dismiss(TEST_USER, id, null) }.isInstanceOf(NoMomentException::class.java)

        val other = StoredBbEvent(today, "NAP", Instant.parse("2026-11-22T08:00:00Z"), 900, 4)
        queries.events.add(other)
        val napId = service.journal(TEST_USER).moments.single().id
        service.dismiss(TEST_USER, napId, DismissReason.NAP)
        assertThatThrownBy { service.dismiss(TEST_USER, napId, null) }.isInstanceOf(NoMomentException::class.java)
        assertThatThrownBy { service.label(TEST_USER, napId, JournalItem.SAUNA, emptyList()) }.isInstanceOf(NoMomentException::class.java)
    }

    @Test
    fun `a moment older than yesterday or below threshold is NoMoment`() {
        val old = Instant.parse("2026-11-20T15:10:00Z")
        queries.events.add(StoredBbEvent(LocalDate.parse("2026-11-20"), "RECOVERY", old, 3000, 12))
        val below = Instant.parse("2026-11-21T12:00:00Z")
        queries.events.add(StoredBbEvent(yesterday, "RECOVERY", below, 480, 2))
        assertThat(service.journal(TEST_USER).moments).isEmpty()
        assertThatThrownBy { service.dismiss(TEST_USER, "RECOVERY-${old.epochSecond}", null) }.isInstanceOf(NoMomentException::class.java)
        assertThatThrownBy { service.label(TEST_USER, "RECOVERY-${below.epochSecond}", JournalItem.SAUNA, emptyList()) }
            .isInstanceOf(NoMomentException::class.java)
    }

    // --- heart-rate context ---

    private class CountingQueries(private val d: FakeJournalQueries) : JournalQueries by d {
        var hrCalls = 0
        override fun heartRateSamples(userId: UserId, from: Instant, to: Instant): List<HeartRateSample> {
            hrCalls++
            return d.heartRateSamples(userId, from, to)
        }
    }

    /** [n] samples inside the moment's window shifted back by [daysBack], with the given bpm values (cycled). */
    private fun samples(daysBack: Long, n: Int, vararg bpm: Int) {
        val s = momentStart.minusSeconds(daysBack * 86_400)
        repeat(n) { queries.heartRate.add(HeartRateSample(s.plusSeconds(60L * (it + 1)), bpm[it % bpm.size])) }
    }

    private fun hr() = service.journal(TEST_USER).moments.single().heartRate

    @Test
    fun `heart rate is null with fewer than 3 samples in the moment window`() {
        recovery()
        samples(0, 2, 60)
        (1L..14).forEach { samples(it, 3, 70) }
        assertThat(hr()).isNull()
    }

    @Test
    fun `heart rate is null with fewer than 5 usual days`() {
        recovery()
        samples(0, 3, 60)
        (1L..4).forEach { samples(it, 3, 70) }
        samples(5, 2, 70) // too few samples: does not count
        assertThat(hr()).isNull()
    }

    @Test
    fun `heart rate with 5 usual days gives mean usual and a negative delta`() {
        recovery()
        samples(0, 3, 60, 64, 65) // mean 63
        (1L..5).forEach { samples(it, 3, 70) }
        assertThat(hr()).isEqualTo(HeartRateContext(63, 70.0, -7.0))
    }

    @Test
    fun `delta is computed from unrounded values and rounded half up with the sign kept`() {
        recovery()
        samples(0, 3, 71, 71, 72) // 71.333..
        samples(1, 3, 70)
        samples(2, 3, 70)
        samples(3, 3, 70)
        samples(4, 3, 70)
        samples(5, 3, 70, 70, 71) // 70.333..
        // usual = (4*70 + 70.333)/5 = 70.0666 -> 70.1; delta = 71.3333 - 70.0666 = 1.2667 -> 1.3 (rounded values would give 1.2)
        assertThat(hr()).isEqualTo(HeartRateContext(71, 70.1, 1.3))
        queries.heartRate.clear()
        samples(0, 3, 60, 60, 61) // 60.333
        (1L..5).forEach { samples(it, 3, 70) }
        assertThat(hr()).isEqualTo(HeartRateContext(60, 70.0, -9.7))
    }

    @Test
    fun `a usual day intersecting an activity is excluded`() {
        recovery()
        samples(0, 3, 60)
        (1L..5).forEach { samples(it, 3, 70) }
        assertThat(hr()).isNotNull()
        // activity on day -3 overlapping the shifted window: only 4 usual days remain
        val shifted = momentStart.minusSeconds(3 * 86_400)
        sessions.all.add(InsightSession(7, "running", shifted.minusSeconds(300), null, 600.0, null))
        assertThat(hr()).isNull()
    }

    @Test
    fun `heart rate usual days beyond 14 do not count`() {
        recovery()
        samples(0, 3, 60)
        (1L..4).forEach { samples(it, 3, 70) }
        samples(15, 3, 70)
        assertThat(hr()).isNull()
    }

    @Test
    fun `heart rate is read once per request for all moments`() {
        recovery()
        queries.events.add(StoredBbEvent(yesterday, "STRESS", Instant.parse("2026-11-21T09:30:00Z"), 2100, -6))
        val counting = CountingQueries(queries)
        JournalService(repo, counting, sessions, answered,clock, ZoneOffset.UTC).journal(TEST_USER)
        assertThat(counting.hrCalls).isEqualTo(1)
    }

    @Test
    fun `heart rate usual windows follow the local wall clock of the configured zone`() {
        val zone = ZoneId.of("Pacific/Auckland")
        val zoned = JournalService(repo, queries, sessions, answered,clock, zone)
        // 03:10Z on 11-21 is 16:10 local (UTC+13); the clock is 2026-11-22 23:00 local
        val at = Instant.parse("2026-11-21T03:10:00Z")
        queries.events.add(StoredBbEvent(yesterday, "RECOVERY", at, 3000, 12))
        repeat(3) { queries.heartRate.add(HeartRateSample(at.plusSeconds(60L * (it + 1)), 60)) }
        (1L..5).forEach { k -> repeat(3) { queries.heartRate.add(HeartRateSample(at.minusSeconds(k * 86_400).plusSeconds(60L * (it + 1)), 70)) } }
        val m = zoned.journal(TEST_USER).moments.single()
        assertThat(m.start).isEqualTo(LocalDateTime.parse("2026-11-21T16:10:00"))
        assertThat(m.heartRate).isEqualTo(HeartRateContext(60, 70.0, -10.0))
    }

    // --- J14: one clock read per label/dismiss; lazy body after the 404 ---

    private class CountingClock(private val d: Clock) : Clock() {
        var reads = 0
        override fun instant(): Instant {
            reads++
            return d.instant()
        }
        override fun getZone(): ZoneId = d.zone
        override fun withZone(zone: ZoneId): Clock = CountingClock(d.withZone(zone))
    }

    private val counting = CountingClock(clock)
    private val counted = JournalService(repo, queries, sessions, answered,counting, ZoneOffset.UTC)

    @Test
    fun `label reads the clock exactly once`() {
        recovery()
        val id = openId()
        counting.reads = 0
        counted.label(TEST_USER, id, JournalItem.SAUNA, emptyList())
        assertThat(counting.reads).isEqualTo(1)
        assertThat(repo.entries.values.single().createdAt).isEqualTo(now)
    }

    @Test
    fun `dismiss reads the clock exactly once`() {
        recovery()
        val id = openId()
        counting.reads = 0
        counted.dismiss(TEST_USER, id, DismissReason.NAP)
        assertThat(counting.reads).isEqualTo(1)
    }

    @Test
    fun `label reads the clock once when the lazy body throws an invalid entry and writes nothing`() {
        recovery()
        val id = openId()
        counting.reads = 0
        assertThatThrownBy { counted.label(TEST_USER, id) { throw InvalidJournalEntryException("bad body") } }
            .isInstanceOf(InvalidJournalEntryException::class.java)
        assertThat(counting.reads).isEqualTo(1)
        assertThat(repo.entries).isEmpty()
        assertThat(repo.moments).isEmpty()
    }

    @Test
    fun `dismiss reads the clock once when the lazy reason throws an invalid entry and writes nothing`() {
        recovery()
        val id = openId()
        counting.reads = 0
        assertThatThrownBy { counted.dismiss(TEST_USER, id) { throw InvalidJournalEntryException("bad reason") } }
            .isInstanceOf(InvalidJournalEntryException::class.java)
        assertThat(counting.reads).isEqualTo(1)
        assertThat(repo.moments).isEmpty()
    }

    @Test
    fun `label with an item outside the options reads the clock once`() {
        recovery()
        val id = openId()
        counting.reads = 0
        assertThatThrownBy { counted.label(TEST_USER, id, JournalItem.ALCOHOL, emptyList()) }.isInstanceOf(InvalidJournalEntryException::class.java)
        assertThat(counting.reads).isEqualTo(1)
    }

    @Test
    fun `the lazy body of label and dismiss is not invoked when the moment is not open and the clock is read once`() {
        var invoked = 0
        counting.reads = 0
        assertThatThrownBy { counted.label(TEST_USER, "RECOVERY-1") { invoked++; JournalItem.SAUNA to emptyList() } }
            .isInstanceOf(NoMomentException::class.java)
        assertThat(counting.reads).isEqualTo(1)
        counting.reads = 0
        assertThatThrownBy { counted.dismiss(TEST_USER, "RECOVERY-1") { invoked++; null } }.isInstanceOf(NoMomentException::class.java)
        assertThat(counting.reads).isEqualTo(1)
        assertThat(invoked).isEqualTo(0)
    }

    // --- label time is the local start time ---

    private val amsterdam = ZoneId.of("Europe/Amsterdam")

    @Test
    fun `a labelled entry gets the local start time and the event row's calendar date even when local midnight has passed`() {
        // 23:10Z on 11-21 is 00:10 local on 11-22 (UTC+1); the event row's calendar_date is 11-21.
        val at = Instant.parse("2026-11-21T23:10:00Z")
        queries.events.add(StoredBbEvent(yesterday, "RECOVERY", at, 3000, 12))
        val svc = JournalService(repo, queries, sessions, answered,clock, amsterdam) // 10:00Z = 11:00 local on 11-22
        val moment = svc.journal(TEST_USER).moments.single()
        assertThat(moment.date).isEqualTo(yesterday)
        assertThat(moment.start).isEqualTo(LocalDateTime.parse("2026-11-22T00:10:00"))
        val j = svc.label(TEST_USER, moment.id, JournalItem.SAUNA, emptyList())
        val e = j.yesterday.entries.single()
        assertThat(e.date).isEqualTo(yesterday) // the row's calendar_date, not the local start date
        assertThat(e.time).isEqualTo(LocalTime.of(0, 10))
        assertThat(j.today.entries).isEmpty()
        assertThat(repo.moments.getValue(moment.id).date).isEqualTo(yesterday)
    }

    @Test
    fun `a labelled entry of an event row dated today lands on today with the local time`() {
        val at = Instant.parse("2026-11-21T23:10:00Z")
        queries.events.add(StoredBbEvent(today, "RECOVERY", at, 3000, 12))
        val svc = JournalService(repo, queries, sessions, answered,clock, amsterdam)
        val j = svc.label(TEST_USER, svc.journal(TEST_USER).moments.single().id, JournalItem.SAUNA, emptyList())
        assertThat(j.today.entries.single().date).isEqualTo(today)
        assertThat(j.today.entries.single().time).isEqualTo(LocalTime.of(0, 10))
        assertThat(j.yesterday.entries).isEmpty()
    }
}
