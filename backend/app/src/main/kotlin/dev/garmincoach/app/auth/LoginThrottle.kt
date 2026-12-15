package dev.garmincoach.app.auth

import java.time.Duration
import java.time.Instant

/**
 * Brute-force limits (ADR 0018 section 4): 5 failed logins per IP per 15 minutes, 10 per username per hour (names
 * that do not exist count too). Every attempt is recorded up front, so parallel guesses cannot slip through a
 * check-then-record gap; a successful login removes its own record again. Blocked attempts are not recorded.
 * The caller passes `now` (from the injected Clock).
 *
 * A map entry is created only when an allowed attempt is recorded, never while checking (R13): requests that get
 * blocked, or that carry junk keys, cannot make the maps grow.
 *
 * State is in memory and is lost on restart. That is accepted: a restart needs server access, and the attacker then
 * gets at most one more window of guesses.
 */
class LoginThrottle(
    private val ipLimit: Int = 5,
    private val ipWindow: Duration = Duration.ofMinutes(15),
    private val usernameLimit: Int = 10,
    private val usernameWindow: Duration = Duration.ofHours(1),
    /** ADR 0044 D6: false in demo mode, where the password is public and the per-username limit would only let anyone lock the demo. */
    private val usernameLimited: Boolean = true,
) {
    private val byIp = HashMap<String, ArrayDeque<Instant>>()
    private val byUsername = HashMap<String, ArrayDeque<Instant>>()
    private var lastSweep: Instant = Instant.EPOCH

    /** Returns null and records the attempt when it may proceed, otherwise the seconds until it may. */
    @Synchronized
    fun begin(ip: String, username: String, now: Instant): Long? {
        sweep(now)
        val waits = listOfNotNull(
            wait(live(byIp, ip, ipWindow, now), ipLimit, ipWindow, now),
            if (usernameLimited) wait(live(byUsername, username, usernameWindow, now), usernameLimit, usernameWindow, now) else null,
        )
        if (waits.isNotEmpty()) return waits.max()
        byIp.getOrPut(ip) { ArrayDeque() }.addLast(now)
        if (usernameLimited) byUsername.getOrPut(username) { ArrayDeque() }.addLast(now)
        return null
    }

    /** Username-only limit (password change, R8): null and recorded when allowed, otherwise the seconds to wait. */
    @Synchronized
    fun beginUsername(username: String, now: Instant): Long? {
        if (!usernameLimited) return null
        sweep(now)
        wait(live(byUsername, username, usernameWindow, now), usernameLimit, usernameWindow, now)?.let { return it }
        byUsername.getOrPut(username) { ArrayDeque() }.addLast(now)
        return null
    }

    /** The attempt recorded by [begin] at [attemptAt] worked: it does not count as a failure. */
    @Synchronized
    fun succeeded(ip: String, username: String, attemptAt: Instant) {
        byIp[ip]?.remove(attemptAt)
        byUsername[username]?.remove(attemptAt)
    }

    @Synchronized
    fun succeededUsername(username: String, attemptAt: Instant) {
        byUsername[username]?.remove(attemptAt)
    }

    /** Number of keys held per map (IP, username); for tests that check the maps do not grow. */
    @Synchronized
    internal fun trackedKeys(): Pair<Int, Int> = byIp.size to byUsername.size

    /** Looks up without creating an entry; drops expired attempts of an existing one. */
    private fun live(map: HashMap<String, ArrayDeque<Instant>>, key: String, window: Duration, now: Instant): ArrayDeque<Instant>? {
        val entries = map[key] ?: return null
        while (entries.isNotEmpty() && !entries.first().plus(window).isAfter(now)) entries.removeFirst()
        return entries
    }

    private fun wait(entries: ArrayDeque<Instant>?, limit: Int, window: Duration, now: Instant): Long? {
        if (entries == null || entries.size < limit) return null
        val millis = Duration.between(now, entries.first().plus(window)).toMillis()
        return maxOf(1L, (millis + 999) / 1000)
    }

    /** Drops keys whose entries are all expired, at most once a minute. */
    private fun sweep(now: Instant) {
        if (Duration.between(lastSweep, now) < Duration.ofMinutes(1)) return
        lastSweep = now
        byIp.values.removeIf { e -> e.isEmpty() || !e.last().plus(ipWindow).isAfter(now) }
        byUsername.values.removeIf { e -> e.isEmpty() || !e.last().plus(usernameWindow).isAfter(now) }
    }
}
