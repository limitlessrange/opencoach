package dev.garmincoach.core.sync

import dev.garmincoach.core.onboarding.CompletedVia
import dev.garmincoach.core.onboarding.GarminMode
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant

/** ADR 0033 ruling E18: when the first sync is running (the strip, the first-sync headline and the note's wait read it). */
class FirstSyncRuleTest {
    private val now = Instant.parse("2026-12-05T09:00:00Z")

    private fun running(
        mode: GarminMode = GarminMode.CONNECTED,
        via: CompletedVia? = null,
        keySetAt: Instant? = now.minusSeconds(3600),
        sleep: Boolean = false,
        hrv: Boolean = false,
    ) = FirstSyncRule.running(mode, via, keySetAt, now, sleep, hrv)

    @Test
    fun `the owner with the environment key and an EXISTING onboarding is never gated, whatever stream stays open`() {
        // The environment key has no keySetAt; FOOD_LOG (or any stream) never completing does not matter: only SLEEP and HRV are read.
        assertThat(running(via = CompletedVia.EXISTING, keySetAt = null, sleep = true, hrv = true)).isFalse()
        assertThat(running(via = CompletedVia.EXISTING, keySetAt = null, sleep = false, hrv = false)).isFalse()
        assertThat(running(via = null, keySetAt = null)).describedAs("no keySetAt alone is enough").isFalse()
    }

    @Test
    fun `a new user with a fresh key is gated until SLEEP and HRV both completed their backfill`() {
        for (via in listOf(null, CompletedVia.DONE, CompletedVia.LATER)) {
            assertThat(running(via = via)).describedAs("$via, nothing complete").isTrue()
            assertThat(running(via = via, sleep = true)).describedAs("$via, HRV open").isTrue()
            assertThat(running(via = via, hrv = true)).describedAs("$via, SLEEP open").isTrue()
            assertThat(running(via = via, sleep = true, hrv = true)).describedAs("$via, both complete").isFalse()
        }
    }

    @Test
    fun `a SLEEP stream that keeps failing stops gating 24 hours after the key was set`() {
        assertThat(running(keySetAt = now.minus(FirstSyncRule.KEY_WINDOW).plusSeconds(1))).isTrue()
        assertThat(running(keySetAt = now.minus(FirstSyncRule.KEY_WINDOW))).isFalse()
        assertThat(running(keySetAt = now.minusSeconds(3 * 24 * 3600))).isFalse()
    }

    @Test
    fun `an existing user who rotates the key is not gated`() {
        assertThat(running(via = CompletedVia.EXISTING, keySetAt = now.minusSeconds(60))).isFalse()
    }

    @Test
    fun `without a Garmin nothing runs`() {
        for (mode in listOf(GarminMode.NONE, GarminMode.PENDING)) assertThat(running(mode = mode)).describedAs("$mode").isFalse()
    }
}
