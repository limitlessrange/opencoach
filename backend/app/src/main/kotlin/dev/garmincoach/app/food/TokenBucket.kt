package dev.garmincoach.app.food

import java.time.Clock
import java.time.Duration

/**
 * A server-wide limit (ADR 0022 section 4): [perMinute] calls, refilled continuously, shared by all users. [tryAcquire]
 * answers false instead of waiting, so that the caller refuses BEFORE calling out. Time comes from the injected [clock].
 */
class TokenBucket(private val perMinute: Int, private val clock: Clock) {
    init {
        require(perMinute > 0) { "A bucket holds at least one token" }
    }

    private var tokens = perMinute.toDouble()
    private var last = clock.instant()

    @Synchronized
    fun tryAcquire(): Boolean {
        val now = clock.instant()
        val elapsed = Duration.between(last, now).toMillis().coerceAtLeast(0)
        last = now
        tokens = minOf(perMinute.toDouble(), tokens + elapsed * perMinute / MILLIS_PER_MINUTE)
        if (tokens < 1.0) return false
        tokens -= 1.0
        return true
    }

    private companion object {
        const val MILLIS_PER_MINUTE = 60_000.0
    }
}
