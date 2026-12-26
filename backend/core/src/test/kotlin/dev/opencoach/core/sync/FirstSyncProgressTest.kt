package dev.opencoach.core.sync

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.garmin.GarminMode
import dev.opencoach.core.onboarding.FakeGarminModes
import dev.opencoach.core.sync.port.SleepDays
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** ADR 0033 section 4: `backfill` of the sync status, derived from the stream states. */
class FirstSyncProgressTest {
    private val clock = Clock.fixed(Instant.parse("2026-12-05T09:00:00Z"), ZoneOffset.UTC)
    private val today = LocalDate.parse("2026-12-05")
    private val modes = FakeGarminModes(GarminMode.CONNECTED)
    private val sleepRows = mutableSetOf<LocalDate>()
    private val sleepDays = SleepDays { _, from, to -> sleepRows.count { it in from..to } }
    private var running = false
    private val progress = FirstSyncProgress(modes, sleepDays, 180, clock, ZoneOffset.UTC) { running }

    private fun state(stream: SyncStream, oldest: LocalDate?, complete: Boolean = false) = SyncState(
        stream = stream,
        oldestSyncedDate = oldest,
        newestSyncedDate = oldest?.let { today },
        backfillCompletedAt = if (complete) Instant.parse("2026-12-05T08:00:00Z") else null,
    )

    @Test
    fun `daysIn is the minimum over SLEEP and HRV of today minus the oldest synced date plus one`() {
        val streams = listOf(
            state(SyncStream.SLEEP, today.minusDays(97)),
            state(SyncStream.HRV, today.minusDays(40)),
            state(SyncStream.ACTIVITIES, today.minusDays(179)),
        )

        val result = checkNotNull(progress.of(TEST_USER, streams))

        assertThat(result.daysIn).isEqualTo(41)
        assertThat(result.daysPlanned).isEqualTo(180)
        assertThat(result.complete).isFalse()
    }

    @Test
    fun `daysIn is 0 for an advice stream without an oldest synced date, and clamped to the planned days`() {
        assertThat(checkNotNull(progress.of(TEST_USER, listOf(state(SyncStream.SLEEP, today.minusDays(10)), state(SyncStream.HRV, null)))).daysIn).isZero()
        assertThat(checkNotNull(progress.of(TEST_USER, emptyList())).daysIn).describedAs("a stream not listed counts as nothing").isZero()
        assertThat(
            checkNotNull(progress.of(TEST_USER, listOf(state(SyncStream.SLEEP, today.minusDays(400)), state(SyncStream.HRV, today.minusDays(400))))).daysIn,
        ).describedAs("clamped").isEqualTo(180)
        assertThat(
            checkNotNull(progress.of(TEST_USER, listOf(state(SyncStream.SLEEP, today.plusDays(3)), state(SyncStream.HRV, today.plusDays(3))))).daysIn,
        ).describedAs("a future oldest date clamps at 0").isZero()
    }

    @Test
    fun `daysWithData counts the sleep days of the planned window only, a new watch stays under what the call needs`() {
        for (d in 0..8) sleepRows += today.minusDays(d.toLong())
        sleepRows += today.minusDays(180) // one day before the window

        val result = checkNotNull(progress.of(TEST_USER, listOf(state(SyncStream.SLEEP, today.minusDays(179)), state(SyncStream.HRV, today.minusDays(179)))))

        assertThat(result.daysWithData).isEqualTo(9)
        assertThat(result.normalNeeds).isEqualTo(14)
        assertThat(result.daysWithData).isLessThan(result.normalNeeds)
    }

    private fun keeping(days: Long?) = FirstSyncProgress(modes, sleepDays, 180, clock, ZoneOffset.UTC, { _, now -> days?.let { now.minusDays(it) } }) { running }

    @Test
    fun `the planned days stop at the first day kept, later than, equal to and before the lowest day`() {
        for (d in 0..120) sleepRows += today.minusDays(d.toLong())
        val streams = listOf(state(SyncStream.SLEEP, today.minusDays(179)), state(SyncStream.HRV, today.minusDays(179)))

        val later = checkNotNull(keeping(days = 59).of(TEST_USER, streams))
        assertThat(later.daysPlanned).describedAs("today and 59 days back").isEqualTo(60)
        assertThat(later.daysIn).isEqualTo(60)
        assertThat(later.daysWithData).describedAs("only the days inside the kept window").isEqualTo(60)

        assertThat(checkNotNull(keeping(days = 179).of(TEST_USER, streams)).daysPlanned).describedAs("equal to the lowest day").isEqualTo(180)
        assertThat(checkNotNull(keeping(days = 365).of(TEST_USER, streams)).daysPlanned).describedAs("before the lowest day").isEqualTo(180)
        assertThat(checkNotNull(keeping(days = null).of(TEST_USER, streams)).daysPlanned).describedAs("no choice").isEqualTo(180)
        assertThat(checkNotNull(keeping(days = 0).of(TEST_USER, streams)).daysPlanned).describedAs("never fewer than today").isEqualTo(1)
    }

    @Test
    fun `a failed read of the choice plans as usual`() {
        val failing = FirstSyncProgress(modes, sleepDays, 180, clock, ZoneOffset.UTC, { _, _ -> error("db down") }) { running }
        assertThat(checkNotNull(failing.of(TEST_USER, emptyList())).daysPlanned).isEqualTo(180)
    }

    @Test
    fun `complete only when every stream completed its backfill`() {
        val done = SyncStream.entries.map { state(it, today.minusDays(179), complete = true) }
        assertThat(checkNotNull(progress.of(TEST_USER, done)).complete).isTrue()

        val oneOpen = done.map { if (it.stream == SyncStream.FOOD_LOG) it.copy(backfillCompletedAt = null) else it }
        assertThat(checkNotNull(progress.of(TEST_USER, oneOpen)).complete).isFalse()
    }

    @Test
    fun `active is the first-sync answer, not complete`() {
        // E18: a FOOD_LOG stream that never completes keeps `complete` false; `active` follows FirstSync alone.
        val oneOpen = SyncStream.entries.map { state(it, today.minusDays(179), complete = it != SyncStream.FOOD_LOG) }
        running = false
        val result = checkNotNull(progress.of(TEST_USER, oneOpen))
        assertThat(result.complete).isFalse()
        assertThat(result.active).isFalse()

        running = true
        assertThat(checkNotNull(progress.of(TEST_USER, oneOpen)).active).isTrue()
    }

    @Test
    fun `backfill is null for a user whose mode is not connected`() {
        for (mode in listOf(GarminMode.NONE, GarminMode.PENDING)) {
            modes.modes[TEST_USER] = mode
            assertThat(progress.of(TEST_USER, listOf(state(SyncStream.SLEEP, today)))).describedAs("$mode").isNull()
        }
    }
}
