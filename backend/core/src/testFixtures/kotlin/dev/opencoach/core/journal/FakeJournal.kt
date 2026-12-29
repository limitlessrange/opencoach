package dev.opencoach.core.journal

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.model.UserId
import dev.opencoach.core.journal.port.HeartRateSample
import dev.opencoach.core.journal.port.JournalQueries
import dev.opencoach.core.journal.port.JournalRepository
import dev.opencoach.core.journal.port.StoredBbEvent
import dev.opencoach.core.journal.port.ClosedQuestionQueries
import dev.opencoach.core.journal.port.ClosedSpan
import java.time.Instant
import java.time.LocalDate

/** In-memory [ClosedQuestionQueries], keyed by user; nothing is closed unless the test says so. [calls] counts the reads. */
class FakeClosedQuestions : ClosedQuestionQueries {
    val spans = mutableMapOf<UserId, MutableList<Pair<LocalDate, ClosedSpan>>>()
    var calls = 0

    override fun closedSpans(userId: UserId, from: LocalDate, to: LocalDate): List<ClosedSpan> {
        calls++
        return spans[userId].orEmpty().filter { it.first in from..to }.map { it.second }.sortedBy { it.start }
    }
}

/**
 * In-memory [JournalRepository] with the adapter semantics of the port's KDoc (ADR 0010 section 2), keyed by user.
 * [entries] and [moments] are the rows of [TEST_USER].
 */
class FakeJournalRepository : JournalRepository {
    private val entriesByUser = mutableMapOf<UserId, MutableMap<Pair<LocalDate, JournalItem>, JournalEntry>>()
    private val momentsByUser = mutableMapOf<UserId, MutableMap<String, MomentState>>()

    fun entriesOf(userId: UserId) = entriesByUser.getOrPut(userId) { mutableMapOf() }

    fun momentsOf(userId: UserId) = momentsByUser.getOrPut(userId) { mutableMapOf() }

    val entries: MutableMap<Pair<LocalDate, JournalItem>, JournalEntry> get() = entriesOf(TEST_USER)
    val moments: MutableMap<String, MomentState> get() = momentsOf(TEST_USER)

    override fun all(userId: UserId) = entriesOf(userId).values.sortedWith(compareBy({ it.date }, { it.item.ordinal }))

    override fun entriesIn(userId: UserId, from: LocalDate, to: LocalDate) = all(userId).filter { it.date in from..to }

    override fun find(userId: UserId, date: LocalDate, item: JournalItem) = entriesOf(userId)[date to item]

    override fun findForUpdate(userId: UserId, date: LocalDate, item: JournalItem) = find(userId, date, item)

    override fun upsert(userId: UserId, entry: JournalEntry) {
        val rows = entriesOf(userId)
        val first = rows[entry.date to entry.item]
        rows[entry.date to entry.item] =
            if (first == null) entry else first.copy(time = entry.time, parts = entry.parts, updatedAt = entry.updatedAt)
    }

    override fun delete(userId: UserId, date: LocalDate, item: JournalItem, now: Instant): Boolean {
        val removed = entriesOf(userId).remove(date to item) ?: return false
        removed.momentId?.let { id ->
            val states = momentsOf(userId)
            val first = states[id]
            states[id] = MomentState(id, date, MomentStatus.DISMISSED, null, null, first?.createdAt ?: now, now)
        }
        return true
    }

    override fun label(userId: UserId, entry: JournalEntry, state: MomentState) {
        entriesOf(userId).putIfAbsent(entry.date to entry.item, entry)
        val states = momentsOf(userId)
        states[state.id] = state.copy(createdAt = states[state.id]?.createdAt ?: state.createdAt)
    }

    override fun dismiss(userId: UserId, state: MomentState) {
        val states = momentsOf(userId)
        states[state.id] = state.copy(createdAt = states[state.id]?.createdAt ?: state.createdAt)
    }

    override fun momentStates(userId: UserId, from: LocalDate) = momentsOf(userId).values.filter { it.date >= from }.sortedBy { it.id }
}

/** In-memory [JournalQueries], keyed by user; the lists are the test's stored rows of [TEST_USER]. */
class FakeJournalQueries : JournalQueries {
    private val eventsByUser = mutableMapOf<UserId, MutableList<StoredBbEvent>>()
    private val heartRateByUser = mutableMapOf<UserId, MutableList<HeartRateSample>>()
    private val rowDaysByUser = mutableMapOf<UserId, MutableSet<LocalDate>>()

    fun eventsOf(userId: UserId) = eventsByUser.getOrPut(userId) { mutableListOf() }

    fun heartRateOf(userId: UserId) = heartRateByUser.getOrPut(userId) { mutableListOf() }

    /** A day has a row when it has an event or was added explicitly to the row days. */
    fun rowDaysOf(userId: UserId) = rowDaysByUser.getOrPut(userId) { mutableSetOf() }

    val events: MutableList<StoredBbEvent> get() = eventsOf(TEST_USER)
    val heartRate: MutableList<HeartRateSample> get() = heartRateOf(TEST_USER)
    val rowDays: MutableSet<LocalDate> get() = rowDaysOf(TEST_USER)

    override fun bodyBatteryEvents(userId: UserId, from: LocalDate, to: LocalDate) =
        eventsOf(userId).filter { it.date in from..to }.sortedWith(compareBy({ it.start }, { it.type }))

    override fun bodyBatteryDays(userId: UserId, from: LocalDate, to: LocalDate) =
        (rowDaysOf(userId) + eventsOf(userId).map { it.date }).filter { it in from..to }.toSet()

    override fun heartRateSamples(userId: UserId, from: Instant, to: Instant) =
        heartRateOf(userId).filter { it.at >= from && it.at < to }.sortedBy { it.at }
}
