package dev.garmincoach.app.auth

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

class LoginThrottleTest {
    private val t0 = Instant.parse("2026-03-15T10:00:00Z")
    private val throttle = LoginThrottle()

    private fun attempt(ip: String, user: String, at: Instant): Long? = throttle.begin(ip, user, at)

    @Test
    fun `the sixth attempt from one IP within 15 minutes is blocked and says when to retry`() {
        repeat(5) { assertThat(attempt("1.1.1.1", "u$it", t0.plusSeconds(it * 60L))).isNull() }
        // oldest attempt at t0 leaves the window at t0+15min; now is t0+6min -> 9 minutes = 540 s (ADR example)
        assertThat(attempt("1.1.1.1", "u9", t0.plus(Duration.ofMinutes(6)))).isEqualTo(540)
    }

    @Test
    fun `the IP is free again once the oldest attempt leaves the window`() {
        repeat(5) { attempt("1.1.1.1", "u$it", t0) }
        assertThat(attempt("1.1.1.1", "x", t0.plus(Duration.ofMinutes(14)))).isNotNull()
        assertThat(attempt("1.1.1.1", "x", t0.plus(Duration.ofMinutes(15)))).isNull()
    }

    @Test
    fun `the eleventh attempt for one username in an hour is blocked from a new IP`() {
        repeat(10) { assertThat(attempt("10.0.0.$it", "alex", t0.plusSeconds(it * 10L))).isNull() }
        assertThat(attempt("10.9.9.9", "alex", t0.plus(Duration.ofMinutes(30)))).isNotNull()
        assertThat(attempt("10.9.9.9", "someone-else", t0.plus(Duration.ofMinutes(30)))).isNull()
        assertThat(attempt("10.9.9.9", "alex", t0.plus(Duration.ofMinutes(60)))).isNull()
    }

    @Test
    fun `blocked attempts are not recorded, so the block ends when the real failures expire`() {
        repeat(5) { attempt("1.1.1.1", "u$it", t0) }
        repeat(20) { assertThat(attempt("1.1.1.1", "x", t0.plusSeconds(60))).isNotNull() }
        assertThat(attempt("1.1.1.1", "x", t0.plus(Duration.ofMinutes(15)))).isNull()
    }

    @Test
    fun `a successful login does not count as a failure`() {
        repeat(5) {
            val at = t0.plusSeconds(it.toLong())
            assertThat(attempt("1.1.1.1", "alex", at)).isNull()
            throttle.succeeded("1.1.1.1", "alex", at)
        }
        assertThat(attempt("1.1.1.1", "alex", t0.plusSeconds(10))).isNull()
    }

    @Test
    fun `blocked attempts and lookups create no map entries`() {
        repeat(5) { attempt("1.1.1.1", "known", t0) }
        assertThat(throttle.trackedKeys()).isEqualTo(1 to 1)
        repeat(50) { assertThat(attempt("1.1.1.1", "junk$it", t0)).isNotNull() }
        assertThat(throttle.trackedKeys()).describedAs("the IP is blocked, so junk usernames must not be tracked").isEqualTo(1 to 1)
    }

    @Test
    fun `the username-only limit used by password change counts and forgives`() {
        repeat(10) { assertThat(throttle.beginUsername("alex", t0)).isNull() }
        assertThat(throttle.beginUsername("alex", t0.plusSeconds(1))).isNotNull()
        throttle.succeededUsername("alex", t0)
        assertThat(throttle.beginUsername("alex", t0.plusSeconds(2))).isNull()
    }
}
