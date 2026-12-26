package dev.opencoach.relay

import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Clock
import java.util.Base64

/**
 * At most [limit] events in any [windowMs] milliseconds: a sliding window that keeps the time of each event (a ring that grows only as far as
 * it is used). An event is out of the window when it is [windowMs] old. Not thread-safe: [Limits] holds the lock.
 */
internal class SlidingWindow(private val limit: Int, private val windowMs: Long) {
    private var times = LongArray(minOf(limit, INITIAL_CAPACITY))
    private var head = 0
    private var size = 0

    fun count(now: Long): Int {
        while (size > 0 && now - times[head] >= windowMs) {
            head = (head + 1) % times.size
            size--
        }
        return size
    }

    fun hasRoom(now: Long) = count(now) < limit

    /** Records an event; false (and nothing recorded) when the window is full. */
    fun tryAdd(now: Long): Boolean {
        if (!hasRoom(now)) return false
        if (size == times.size) grow()
        times[(head + size) % times.size] = now
        size++
        return true
    }

    private fun grow() {
        val bigger = LongArray(minOf(limit, times.size * 2))
        for (i in 0 until size) bigger[i] = times[(head + i) % times.size]
        times = bigger
        head = 0
    }

    private companion object {
        const val INITIAL_CAPACITY = 4
    }
}

/** A map that drops its oldest entry (the first one put in) when it holds more than [max]. */
private class BoundedMap<V>(private val max: Int) : LinkedHashMap<String, V>() {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, V>?) = size > max
}

/**
 * The limits of ADR 0050 R3, in memory. Every value that could identify somebody (a device token, a sender's address) is kept only as a
 * salted hash; the salt is made at start. Every table holds at most [maxEntries] entries and drops the oldest; a restart forgets all.
 *
 * Per hour (a sliding window): [tokenPerHour] per device token; [senderPerHour] per sender, of which [senderRefusedPerHour] that Apple
 * refused (400 or 410); [knownPerHour] together for the tokens Apple accepted since the start. The others, which Apple has not accepted, have
 * two totals: [unknownTrustedPerHour] together for those from a sender that had a push accepted since the start, [unknownPerHour] together for
 * those from every other sender, so made-up tokens from strangers can't use up the room of the relay's known senders.
 *
 * A request uses up the sender's count when it is judged ([admitSender]); a request refused after that uses up nothing else: the token's
 * and the totals' counts are only recorded by [commit], after the request has its place among the calls to Apple.
 */
internal class Limits(
    private val clock: Clock,
    private val maxEntries: Int = MAX_ENTRIES,
    private val tokenPerHour: Int = 10,
    private val senderPerHour: Int = 120,
    private val senderRefusedPerHour: Int = 20,
    unknownPerHour: Int = 500,
    knownPerHour: Int = 5_000,
    unknownTrustedPerHour: Int = 500,
) {
    private class Sender(limit: Int, refusedLimit: Int) {
        val all = SlidingWindow(limit, HOUR_MS)
        val refused = SlidingWindow(refusedLimit, HOUR_MS)
    }

    /** One total, with the word that names it in the log. */
    private class Total(val kind: String, limit: Int) {
        val window = SlidingWindow(limit, HOUR_MS)
    }

    /** What a check found: [ok], and when a total was the reason, its [fullKind]. */
    private class Verdict(val ok: Boolean, val fullKind: String? = null)

    private val lock = Any()
    private val salt = ByteArray(SALT_BYTES).also(SecureRandom()::nextBytes)
    private val senders = BoundedMap<Sender>(maxEntries)
    private val tokens = BoundedMap<SlidingWindow>(maxEntries)
    private val known = BoundedMap<Boolean>(maxEntries)
    private val trustedSenders = BoundedMap<Boolean>(maxEntries)
    private val unknownTotal = Total("unknown", unknownPerHour)
    private val unknownTrustedTotal = Total("unknown-from-known-senders", unknownTrustedPerHour)
    private val knownTotal = Total("known", knownPerHour)

    /** Called (outside the lock) with the total's kind when a check failed because that total is full. The relay turns it into a WARN. */
    @Volatile
    var onTotalFull: (String) -> Unit = {}

    /** The sender's 120 an hour, and its 20 refused by Apple. False = 429. The count is used up also when the 20 are the reason. */
    fun admitSender(sender: String): Boolean = synchronized(lock) {
        val now = clock.millis()
        val entry = senders.getOrPut(hash("a", sender)) { Sender(senderPerHour, senderRefusedPerHour) }
        entry.all.tryAdd(now) && entry.refused.hasRoom(now)
    }

    /** Whether [token] and its total (the one for [sender], when it is given) have room. Records nothing. */
    fun hasRoom(token: String, sender: String? = null): Boolean {
        val verdict = synchronized(lock) {
            val now = clock.millis()
            val key = hash("t", token)
            if (tokens[key]?.hasRoom(now) == false) return@synchronized Verdict(false)
            val total = total(key, sender)
            if (total.window.hasRoom(now)) Verdict(true) else Verdict(false, total.kind)
        }
        verdict.fullKind?.let(onTotalFull)
        return verdict.ok
    }

    /**
     * Records the call for the token and its total; false when another request took the room in between (the caller answers 429), or, when
     * [sender] is given, when Apple has refused 20 of its calls in the hour since it was judged: a burst goes over that by at most the calls
     * that are running.
     */
    fun commit(token: String, sender: String? = null): Boolean {
        val verdict = synchronized(lock) {
            val now = clock.millis()
            val key = hash("t", token)
            if (sender != null && senders[hash("a", sender)]?.refused?.hasRoom(now) == false) return@synchronized Verdict(false)
            val own = tokens.getOrPut(key) { SlidingWindow(tokenPerHour, HOUR_MS) }
            val total = total(key, sender)
            if (!own.hasRoom(now)) return@synchronized Verdict(false)
            if (!total.window.hasRoom(now)) return@synchronized Verdict(false, total.kind)
            own.tryAdd(now)
            total.window.tryAdd(now)
            Verdict(true)
        }
        verdict.fullKind?.let(onTotalFull)
        return verdict.ok
    }

    /** Apple answered 200: the token is known from now on, and [sender] is trusted for unknown tokens, until the tables drop them. */
    fun accepted(token: String, sender: String? = null) = synchronized(lock) {
        known[hash("t", token)] = true
        if (sender != null) trustedSenders[hash("a", sender)] = true
    }

    /** Apple answered 400 or 410 to a call of [sender]. */
    fun appleRefused(sender: String) = synchronized(lock) {
        senders[hash("a", sender)]?.refused?.tryAdd(clock.millis())
        Unit
    }

    fun isKnown(token: String): Boolean = synchronized(lock) { known.containsKey(hash("t", token)) }

    /** Every key of every table: for tests that check no token or address is kept in the clear. */
    internal fun tableKeys(): Set<String> = synchronized(lock) { senders.keys + tokens.keys + known.keys + trustedSenders.keys }

    /** The size of each table: for tests of the maximum. */
    internal fun tableSizes(): Map<String, Int> = synchronized(lock) {
        mapOf("senders" to senders.size, "tokens" to tokens.size, "known" to known.size, "trusted" to trustedSenders.size)
    }

    private fun total(tokenKey: String, sender: String?): Total = when {
        known.containsKey(tokenKey) -> knownTotal
        sender != null && trustedSenders.containsKey(hash("a", sender)) -> unknownTrustedTotal
        else -> unknownTotal
    }

    private fun hash(kind: String, value: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(salt)
        digest.update("$kind:$value".toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(digest.digest().copyOf(KEY_BYTES))
    }

    companion object {
        const val MAX_ENTRIES = 50_000
        private const val HOUR_MS = 3_600_000L
        private const val SALT_BYTES = 32
        private const val KEY_BYTES = 16
    }
}
