package dev.garmincoach.core.sync

import org.assertj.core.api.Assertions.assertThat
import dev.garmincoach.core.model.DateRange
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** ADR 0001 A2.2 and A2.4: which runs ask Garmin for the food log. */
class StreamCadenceTest {
    private val amsterdam = ZoneId.of("Europe/Amsterdam")
    private val now = Instant.parse("2026-11-18T08:00:00Z") // 09:00 local; today starts 2026-11-17T23:00Z

    private fun state(lastSuccess: Instant?, backfillComplete: Boolean = true) = SyncState(
        stream = SyncStream.FOOD_LOG,
        backfillCompletedAt = if (backfillComplete) Instant.parse("2026-11-01T00:00:00Z") else null,
        lastSuccessAt = lastSuccess,
    )

    private fun due(
        state: SyncState,
        trigger: SyncTrigger = SyncTrigger.SCHEDULED,
        quiet: Boolean = true,
        at: Instant = now,
        zone: ZoneId = amsterdam,
        stream: SyncStream = SyncStream.FOOD_LOG,
    ) = StreamCadence.due(stream, state, trigger, quiet, at, zone)

    @Test
    fun `a quiet food log is fetched by the first scheduled run of a local day and skipped by the later ones`() {
        val yesterday = state(Instant.parse("2026-11-17T22:59:00Z")) // 23:59 local, the day before
        assertThat(due(yesterday, SyncTrigger.SCHEDULED)).isTrue()
        assertThat(due(yesterday, SyncTrigger.STARTUP)).isTrue()

        val today = state(Instant.parse("2026-11-17T23:00:00Z")) // 00:00 local today
        assertThat(due(today, SyncTrigger.SCHEDULED)).isFalse()
        assertThat(due(today, SyncTrigger.STARTUP)).isFalse()
    }

    @Test
    fun `a manual run always fetches the food log`() {
        assertThat(due(state(now.minusSeconds(60)), SyncTrigger.MANUAL)).isTrue()
    }

    @Test
    fun `a food log with Garmin food in the last 30 days is fetched by every run`() {
        val fetchedToday = state(now.minusSeconds(60))
        assertThat(due(fetchedToday, SyncTrigger.SCHEDULED, quiet = false)).isTrue()
        assertThat(due(fetchedToday, SyncTrigger.STARTUP, quiet = false)).isTrue()
    }

    @Test
    fun `a food log whose backfill is not complete is fetched by every run`() {
        val interrupted = state(now.minusSeconds(60), backfillComplete = false)
        assertThat(due(interrupted, SyncTrigger.SCHEDULED)).isTrue()
        assertThat(due(interrupted, SyncTrigger.STARTUP)).isTrue()
    }

    @Test
    fun `a quiet food log whose fetch failed is tried again by the next run`() {
        // A failed attempt moves lastAttemptAt and lastError, never lastSuccessAt.
        val failedToday = state(Instant.parse("2026-11-17T20:00:00Z")).failed("Unavailable", now.minusSeconds(60))
        assertThat(failedToday.lastAttemptAt).isAfter(Instant.parse("2026-11-17T23:00:00Z"))
        assertThat(due(failedToday, SyncTrigger.SCHEDULED)).isTrue()
    }

    @Test
    fun `a quiet food log whose fetch failed partway today is tried again by the next run`() {
        // covering() per chunk moved lastSuccessAt to today before the later chunk failed.
        val partway = state(Instant.parse("2026-11-17T20:00:00Z"))
            .covering(DateRange(LocalDate.parse("2026-11-17"), LocalDate.parse("2026-11-18")), now.minusSeconds(120))
            .failed("Unavailable", now.minusSeconds(60))
        assertThat(partway.lastSuccessAt).isAfter(Instant.parse("2026-11-17T23:00:00Z"))
        assertThat(due(partway, SyncTrigger.SCHEDULED)).isTrue()
        assertThat(due(partway, SyncTrigger.STARTUP)).isTrue()
    }

    @Test
    fun `the start of the day is the sync zone's, also on a DST day`() {
        // 2026-10-25: Amsterdam leaves summer time, the day lasts 25 hours and starts at 2026-10-24T22:00Z.
        val autumnNow = Instant.parse("2026-10-25T12:00:00Z")
        assertThat(due(state(Instant.parse("2026-10-24T22:30:00Z")), at = autumnNow)).isFalse()
        assertThat(due(state(Instant.parse("2026-10-24T21:59:00Z")), at = autumnNow)).isTrue()

        // 2026-03-29: it enters summer time, the day lasts 23 hours and starts at 2026-03-28T23:00Z.
        val springNow = Instant.parse("2026-03-29T10:00:00Z")
        assertThat(due(state(Instant.parse("2026-03-28T23:30:00Z")), at = springNow)).isFalse()
        assertThat(due(state(Instant.parse("2026-03-28T22:59:00Z")), at = springNow)).isTrue()

        // The same instants are another local day in UTC.
        assertThat(due(state(Instant.parse("2026-10-24T22:30:00Z")), at = autumnNow, zone = ZoneId.of("UTC"))).isTrue()
    }

    @Test
    fun `no other stream is ever skipped`() {
        for (stream in SyncStream.entries - SyncStream.FOOD_LOG) {
            val fresh = SyncState(stream, backfillCompletedAt = now, lastSuccessAt = now)
            assertThat(due(fresh, SyncTrigger.SCHEDULED, quiet = true, stream = stream)).`as`("$stream").isTrue()
            assertThat(due(fresh, SyncTrigger.STARTUP, quiet = true, stream = stream)).`as`("$stream").isTrue()
        }
    }
}
