package dev.opencoach.core.sync

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.model.UserId
import dev.opencoach.core.model.RoutePoint
import dev.opencoach.core.model.RouteStatus
import dev.opencoach.core.sync.port.GarminSourceException
import dev.opencoach.core.sync.port.RouteBackfillRepository
import dev.opencoach.core.sync.port.RouteDecoder
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

private class FakeRouteRepository : RouteBackfillRepository {
    data class Row(val fit: ByteArray?, val fileDone: Boolean, var status: RouteStatus = RouteStatus.PENDING, var points: List<RoutePoint> = emptyList())

    val rows = linkedMapOf<Long, Row>()
    var saves = 0

    override fun pendingRouteIds(userId: UserId, limit: Int) =
        rows.filterValues { it.status == RouteStatus.PENDING && it.fileDone }.keys.sortedDescending().take(limit)

    override fun fitBytes(userId: UserId, activityId: Long) = rows.getValue(activityId).fit

    override fun saveRoute(userId: UserId, activityId: Long, points: List<RoutePoint>) {
        saves++
        rows.getValue(activityId).apply { this.points = points; status = RouteStatus.DONE }
    }

    override fun markRoute(userId: UserId, activityId: Long, status: RouteStatus) {
        rows.getValue(activityId).apply { this.status = status; points = emptyList() }
    }
}

class RouteBackfillTest {
    private val repo = FakeRouteRepository()
    private val settings = SyncSettings(zone = ZoneOffset.UTC, maxRouteDecodesPerRun = 3)
    private val pts = List(2) { RoutePoint(Instant.EPOCH.plusSeconds(it.toLong()), 1.0 + it, 2.0, null, null) }

    // The first byte decides what the decoder does: 1 = route, 0 = no GPS, 9 = corrupt.
    private val decoder = RouteDecoder {
        when (it.first().toInt()) {
            1 -> pts
            0 -> emptyList()
            else -> throw IllegalStateException("corrupt")
        }
    }

    private fun add(id: Long, kind: Int, fileDone: Boolean = true) {
        repo.rows[id] = FakeRouteRepository.Row(byteArrayOf(kind.toByte()), fileDone)
    }

    @Test
    fun `decodes at most the per-run cap, newest first, and the rest waits for the next run`() {
        (1L..5L).forEach { add(it, 1) }

        val stored = RouteBackfill(repo, decoder, settings).run(TEST_USER)

        assertThat(stored).isEqualTo(3)
        assertThat(repo.rows.filterValues { it.status == RouteStatus.DONE }.keys).containsExactlyInAnyOrder(3L, 4L, 5L)
        assertThat(repo.rows.filterValues { it.status == RouteStatus.PENDING }.keys).containsExactlyInAnyOrder(1L, 2L)
        assertThat(RouteBackfill(repo, decoder, settings).run(TEST_USER)).isEqualTo(2)
        assertThat(repo.rows.values.map { it.status }).containsOnly(RouteStatus.DONE)
    }

    @Test
    fun `a corrupt file is FAILED and not retried, a file without GPS is NONE, points are stored otherwise`() {
        add(1, 9)
        add(2, 0)
        add(3, 1)

        RouteBackfill(repo, decoder, settings).run(TEST_USER)

        assertThat(repo.rows.getValue(1).status).isEqualTo(RouteStatus.FAILED)
        assertThat(repo.rows.getValue(2).status).isEqualTo(RouteStatus.NONE)
        assertThat(repo.rows.getValue(3).status).isEqualTo(RouteStatus.DONE)
        assertThat(repo.rows.getValue(3).points).isEqualTo(pts)
    }

    @Test
    fun `a failed file does not stop the next one and is not decoded again`() {
        add(1, 1)
        add(2, 9)
        var calls = 0
        val counting = RouteDecoder { calls++; decoder.decode(it) }

        RouteBackfill(repo, counting, settings).run(TEST_USER)
        RouteBackfill(repo, counting, settings).run(TEST_USER)

        assertThat(repo.rows.getValue(1).status).isEqualTo(RouteStatus.DONE)
        assertThat(calls).isEqualTo(2)
    }

    @Test
    fun `files whose download is not DONE are skipped`() {
        add(1, 1, fileDone = false)

        assertThat(RouteBackfill(repo, decoder, settings).run(TEST_USER)).isZero()
        assertThat(repo.rows.getValue(1).status).isEqualTo(RouteStatus.PENDING)
    }

    @Test
    fun `a run is idempotent`() {
        add(1, 1)
        add(2, 0)
        add(3, 9)
        val backfill = RouteBackfill(repo, decoder, settings)

        backfill.run(TEST_USER)
        val saves = repo.saves
        val second = backfill.run(TEST_USER)

        assertThat(second).isZero()
        assertThat(repo.saves).isEqualTo(saves)
        assertThat(repo.rows.values.map { it.status }).containsExactlyInAnyOrder(RouteStatus.DONE, RouteStatus.NONE, RouteStatus.FAILED)
    }

    @Test
    fun `a file without bytes (deleted, ADR 0046) is not FAILED and its points stay, and the next file is still decoded`() {
        repo.rows[1] = FakeRouteRepository.Row(null, true, RouteStatus.PENDING, pts)
        add(2, 1)

        val stored = RouteBackfill(repo, decoder, settings).run(TEST_USER)

        assertThat(stored).isEqualTo(1)
        assertThat(repo.rows.getValue(1).status).isEqualTo(RouteStatus.PENDING)
        assertThat(repo.rows.getValue(1).points).isEqualTo(pts)
        assertThat(repo.rows.getValue(2).status).isEqualTo(RouteStatus.DONE)
    }

    private val source = FakeGarminDataSource()
    private val states = FakeSyncStateRepository()
    private val runs = FakeSyncRunRepository()

    private fun service(
        repository: RouteBackfillRepository? = repo,
        routeDecoder: RouteDecoder? = decoder,
        availability: SyncAvailability = SyncAvailability.Enabled,
    ) = SyncService(
        source, FakeWellnessRepository(), FakeActivityRepository(), FakeProgressSnapshotRepository(),
        states, runs, { availability }, settings,
        Clock.fixed(Instant.parse("2026-11-18T08:00:00Z"), ZoneOffset.UTC), listOf(SyncStream.ACTIVITIES), repository, routeDecoder,
    )

    @Test
    fun `the sync run executes the backfill`() {
        add(1, 1)

        service().run(TEST_USER, SyncTrigger.MANUAL)

        assertThat(repo.rows.getValue(1).status).isEqualTo(RouteStatus.DONE)
    }

    @Test
    fun `the backfill still runs when the Garmin activity search fails, and the stream shows the Garmin failure`() {
        add(1, 1)
        source.beforeCall = { if (it.name == "activities") throw GarminSourceException.Unavailable("503") }

        service().run(TEST_USER, SyncTrigger.MANUAL)

        assertThat(repo.rows.getValue(1).status).isEqualTo(RouteStatus.DONE)
        assertThat(states.states.getValue(SyncStream.ACTIVITIES).lastError).contains("Unavailable")
    }

    @Test
    fun `the backfill still runs when the run is aborted`() {
        add(1, 1)
        source.beforeCall = { throw GarminSourceException.Unauthorized("401") }

        val outcome = service().run(TEST_USER, SyncTrigger.MANUAL) as SyncOutcome.Completed

        assertThat(outcome.run.status).isEqualTo(SyncRunStatus.FAILED)
        assertThat(repo.rows.getValue(1).status).isEqualTo(RouteStatus.DONE)
    }

    @Test
    fun `the run row is finished before the backfill starts`() {
        add(1, 1)
        var statusDuringDecode: SyncRunStatus? = null
        val observing = RouteDecoder { statusDuringDecode = runs.runs.single().status; pts }

        service(routeDecoder = observing).run(TEST_USER, SyncTrigger.MANUAL)

        assertThat(statusDuringDecode).isEqualTo(SyncRunStatus.SUCCEEDED)
    }

    @Test
    fun `an interrupt during a stream skips the backfill and the pending route stays PENDING`() {
        add(1, 1)
        // The InterruptedException already cleared the thread flag, so only the typed result can stop the backfill.
        source.beforeCall = { throw GarminSourceException.Interrupted("interrupted") }

        val outcome = service().run(TEST_USER, SyncTrigger.MANUAL) as SyncOutcome.Completed

        assertThat(outcome.run.error).contains("interrupted")

        assertThat(repo.rows.getValue(1).status).isEqualTo(RouteStatus.PENDING)
    }

    @Test
    fun `a failing backfill does not mark the activities stream or the run failed`() {
        val broken = object : RouteBackfillRepository by repo {
            override fun pendingRouteIds(userId: UserId, limit: Int): List<Long> = throw IllegalStateException("db down")
        }

        val outcome = service(repository = broken).run(TEST_USER, SyncTrigger.MANUAL)

        assertThat(outcome).isInstanceOf(SyncOutcome.Completed::class.java)
        assertThat((outcome as SyncOutcome.Completed).run.status).isEqualTo(SyncRunStatus.SUCCEEDED)
        assertThat(states.states.getValue(SyncStream.ACTIVITIES).lastError).isNull()
    }

    @Test
    fun `an interrupt inside the backfill restores the thread interrupt flag`() {
        val interrupting = object : RouteBackfillRepository by repo {
            override fun pendingRouteIds(userId: UserId, limit: Int): List<Long> = throw InterruptedException("stop")
        }

        try {
            val outcome = service(repository = interrupting).run(TEST_USER, SyncTrigger.MANUAL)

            assertThat(outcome).isInstanceOf(SyncOutcome.Completed::class.java)
            assertThat(Thread.currentThread().isInterrupted).isTrue()
        } finally {
            Thread.interrupted() // never leak the flag into other tests
        }
    }

    @Test
    fun `a half-wired route backfill is rejected`() {
        assertThatThrownBy { service(routeDecoder = null) }.isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy { service(repository = null) }.isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `the loop stops between decodes when the thread is interrupted`() {
        (1L..3L).forEach { add(it, 1) }
        var calls = 0
        val interrupting = RouteDecoder { calls++; Thread.currentThread().interrupt(); pts }

        try {
            RouteBackfill(repo, interrupting, settings).run(TEST_USER)
        } finally {
            Thread.interrupted() // never leak the flag into other tests
        }

        assertThat(calls).isEqualTo(1)
        assertThat(repo.rows.filterValues { it.status == RouteStatus.PENDING }).hasSize(2)
    }
}
