package dev.opencoach.core.chat

import dev.opencoach.core.model.UserId
import java.util.concurrent.ConcurrentHashMap

/**
 * ADR 0048 R6: the turns a person has under way, so that a daily limit holds for calls at the same moment. A chat turn counts the stored messages
 * of the day and stores its own only after the model answered: two turns that start together both read "one place left". A turn takes its place
 * ([take]) before the model is called, in the one count of stored messages plus the turns under way, and gives it back when it ends, in any way
 * ([Place.close]). One server process, so the count is in memory (a restart has no turn under way).
 */
class TurnsUnderWay {
    /** One counter per person (a one-element array, also the lock of that person): a slow count of one person holds up nobody else. At most one entry per user of the server. */
    private val underway = ConcurrentHashMap<Long, IntArray>()

    /**
     * A place for a turn of [userId], or null when [stored] (the messages stored today, read inside the same per-person lock) plus the turns under way is
     * [limit] or more. The caller closes the place when the turn ends.
     */
    fun take(userId: UserId, limit: Int, stored: () -> Int): Place? {
        val counter = underway.computeIfAbsent(userId.value) { IntArray(1) }
        synchronized(counter) {
            if (stored() + counter[0] >= limit) return null
            counter[0]++
        }
        return Place(userId)
    }

    private fun release(userId: UserId) {
        val counter = underway[userId.value] ?: return
        synchronized(counter) { if (counter[0] > 0) counter[0]-- }
    }

    /** One place of one turn. Closing it twice gives back one place. */
    inner class Place internal constructor(private val userId: UserId) : AutoCloseable {
        private var open = true

        override fun close() {
            val wasOpen = synchronized(this) { open.also { open = false } }
            if (wasOpen) release(userId)
        }
    }
}
