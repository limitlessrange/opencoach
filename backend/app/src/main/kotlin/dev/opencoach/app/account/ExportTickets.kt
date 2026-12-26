package dev.opencoach.app.account

import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * The one-use tickets of the export download and the bounds around it (ADR 0049 section 1.3). A browser can only stream a GET to disk, so the
 * password is asked on a POST that answers with a ticket, and the ticket opens one GET: valid once, for [ttl], for the session that asked.
 *
 * Only the hash of a ticket is kept. Everything is in memory and gone at a restart. Bounds: [perWindow] tickets per person per [window], at most
 * [serverSlots] downloads at once on the server and one per person.
 */
class ExportTickets(
    private val clock: Clock,
    private val generate: () -> String,
    private val hash: (String) -> String,
    private val ttl: Duration = Duration.ofSeconds(60),
    private val perWindow: Int = 5,
    private val window: Duration = Duration.ofHours(24),
    private val serverSlots: Int = 2,
) {
    /** The answer to a request for a ticket. */
    sealed interface Issue {
        class Issued(val ticket: String, val expiresAt: Instant) : Issue {
            override fun toString() = "Issued(redacted)"
        }

        data object Busy : Issue

        data class Limit(val retryAfterSeconds: Long) : Issue
    }

    /** The answer to a ticket presented at the download. */
    sealed interface Start {
        data object Gone : Start

        data object Busy : Start

        /** The ticket is used up; close [slot] when the download ends, however it ends. */
        class Started(val slot: AutoCloseable, val language: ExportLanguage) : Start
    }

    private class Ticket(val userId: Long, val sessionId: Long, val language: ExportLanguage, val expiresAt: Instant)

    private val lock = Any()
    private val tickets = HashMap<String, Ticket>()
    private val issuedAt = HashMap<Long, ArrayDeque<Instant>>()
    private val running = HashSet<Long>()

    /**
     * What [issue] would refuse right now ([Issue.Limit] before [Issue.Busy]), or null; changes nothing. Asked after the password is right and before the
     * code (nothing is said before the password), so a refusal never uses up a second-step code (ADR 0049 section 3.3). [issue] judges again: a request that slipped in between is refused there.
     */
    fun refusal(userId: Long): Issue? = synchronized(lock) {
        val now = clock.instant()
        prune(now)
        val history = issuedAt[userId]
        if (history != null && history.size >= perWindow) return Issue.Limit(Duration.between(now, history.first().plus(window)).seconds.coerceAtLeast(1))
        if (isBusy(userId)) Issue.Busy else null
    }

    /** A new ticket for [userId]'s session [sessionId], after the password was right. The limit is judged before the busy check: its wait is the longer one. */
    fun issue(userId: Long, sessionId: Long, language: ExportLanguage): Issue = synchronized(lock) {
        val now = clock.instant()
        prune(now)
        val history = issuedAt.getOrPut(userId) { ArrayDeque() }
        if (history.size >= perWindow) {
            val wait = Duration.between(now, history.first().plus(window)).seconds
            return Issue.Limit(wait.coerceAtLeast(1))
        }
        if (isBusy(userId)) return Issue.Busy
        val ticket = generate()
        val expiresAt = now.plus(ttl)
        tickets[hash(ticket)] = Ticket(userId, sessionId, language, expiresAt)
        history.addLast(now)
        Issue.Issued(ticket, expiresAt)
    }

    /**
     * Opens a download. Order: the ticket (used, expired, unknown and another session's are all [Start.Gone]), then a free slot ([Start.Busy] leaves
     * the ticket alone), then the ticket is used up.
     */
    fun start(ticket: String, userId: Long, sessionId: Long): Start = synchronized(lock) {
        val now = clock.instant()
        prune(now)
        val key = hash(ticket)
        val found = tickets[key]
        if (found == null || found.userId != userId || found.sessionId != sessionId) return Start.Gone
        if (isBusy(userId)) return Start.Busy
        tickets.remove(key)
        running.add(userId)
        Start.Started(Slot(userId), found.language)
    }

    /**
     * The person is gone (their account was deleted): their tickets and their count of issued tickets go. A download that already runs is not
     * stopped: its REPEATABLE READ snapshot finishes with the rows as they were when it began.
     */
    fun forget(userId: Long) = synchronized(lock) {
        tickets.values.removeIf { it.userId == userId }
        issuedAt.remove(userId)
    }

    /** The place of one running download; closing it twice frees it once, so a late close can never free the next download's place. */
    private inner class Slot(private val userId: Long) : AutoCloseable {
        private var closed = false

        override fun close() = synchronized(lock) {
            if (!closed) {
                closed = true
                running.remove(userId)
            }
            Unit
        }
    }

    private fun isBusy(userId: Long) = userId in running || running.size >= serverSlots

    private fun prune(now: Instant) {
        tickets.values.removeIf { !now.isBefore(it.expiresAt) }
        val oldest = now.minus(window)
        val iterator = issuedAt.values.iterator()
        while (iterator.hasNext()) {
            val history = iterator.next()
            while (history.isNotEmpty() && !history.first().isAfter(oldest)) history.removeFirst()
            if (history.isEmpty()) iterator.remove()
        }
    }
}
