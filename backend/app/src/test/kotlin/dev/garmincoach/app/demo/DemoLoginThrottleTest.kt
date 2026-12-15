package dev.garmincoach.app.demo

import dev.garmincoach.app.auth.LoginThrottle
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant

/** ADR 0044 D6: the per-username login limit is off in demo mode, the per-IP limit stays. */
class DemoLoginThrottleTest {
    private val t0 = Instant.parse("2026-03-15T10:00:00Z")

    @Test
    fun `without the username limit the eleventh attempt for one name from a new IP is allowed, and no name is tracked`() {
        val throttle = LoginThrottle(usernameLimited = false)
        repeat(30) { assertThat(throttle.begin("10.0.0.$it", "demo", t0.plusSeconds(it.toLong()))).isNull() }
        assertThat(throttle.trackedKeys().second).isZero()
    }

    @Test
    fun `without the username limit the per-IP limit still blocks the sixth attempt`() {
        val throttle = LoginThrottle(usernameLimited = false)
        repeat(5) { assertThat(throttle.begin("1.1.1.1", "demo", t0)).isNull() }
        assertThat(throttle.begin("1.1.1.1", "demo", t0.plusSeconds(1))).isNotNull()
    }
}
