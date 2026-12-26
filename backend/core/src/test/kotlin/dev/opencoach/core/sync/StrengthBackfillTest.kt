package dev.opencoach.core.sync

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.model.UserId
import dev.opencoach.core.sync.port.GarminSourceException
import dev.opencoach.core.sync.port.StrengthBackfillRepository
import dev.opencoach.core.sync.port.StrengthDecoder
import dev.opencoach.core.strength.StrengthSession
import dev.opencoach.core.strength.StrengthSet
import dev.opencoach.core.strength.StrengthStatus
import dev.opencoach.core.strength.StrengthStep
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

private class FakeStrengthRepository : StrengthBackfillRepository {
    class Row(val fit: ByteArray?, val fileDone: Boolean, var status: StrengthStatus = StrengthStatus.PENDING, var session: StrengthSession? = null)

    val rows = linkedMapOf<Long, Row>()
    var saves = 0

    override fun pendingStrengthIds(userId: UserId, limit: Int) =
        rows.filterValues { it.status == StrengthStatus.PENDING && it.fileDone }.keys.sortedDescending().take(limit)

    override fun fitBytes(userId: UserId, activityId: Long) = rows.getValue(activityId).fit

    override fun saveStrength(userId: UserId, activityId: Long, session: StrengthSession) {
        saves++
        rows.getValue(activityId).apply { this.session = session; status = StrengthStatus.DONE }
    }

    override fun markStrength(userId: UserId, activityId: Long, status: StrengthStatus) {
        rows.getValue(activityId).apply { this.status = status; session = null }
    }
}

class StrengthBackfillTest {
    private val repo = FakeStrengthRepository()
    private val settings = SyncSettings(zone = ZoneOffset.UTC, maxStrengthDecodesPerRun = 3)
    private val set = StrengthSet(0, null, "BENCH_PRESS", null, 10, 20.0, null, null)
    private val step = StrengthStep(0, "REPS", 10, "BENCH_PRESS", null, 20.0, 1)

    // The first byte decides what the decoder does: 1 = sets, 2 = steps only, 0 = nothing, 9 = corrupt.
    private val decoder = StrengthDecoder {
        when (it.first().toInt()) {
            1 -> StrengthSession("W", listOf(step), listOf(set))
            2 -> StrengthSession("W", listOf(step), emptyList())
            0 -> StrengthSession(null, emptyList(), emptyList())
            else -> throw IllegalStateException("corrupt")
        }
    }

    private fun add(id: Long, kind: Int, fileDone: Boolean = true) {
        repo.rows[id] = FakeStrengthRepository.Row(byteArrayOf(kind.toByte()), fileDone)
    }

    @Test
    fun `sets or steps are DONE, nothing is NONE, a decode error is FAILED and never retried`() {
        add(1, 9)
        add(2, 0)
        add(3, 1)
        var calls = 0
        val counting = StrengthDecoder { calls++; decoder.decode(it) }

        val stored = StrengthBackfill(repo, counting, settings).run(TEST_USER)
        StrengthBackfill(repo, counting, settings).run(TEST_USER)

        assertThat(stored).isEqualTo(1)
        assertThat(repo.rows.getValue(1).status).isEqualTo(StrengthStatus.FAILED)
        assertThat(repo.rows.getValue(2).status).isEqualTo(StrengthStatus.NONE)
        assertThat(repo.rows.getValue(3).status).isEqualTo(StrengthStatus.DONE)
        assertThat(repo.rows.getValue(3).session?.sets).containsExactly(set)
        assertThat(calls).describedAs("each file is decoded once").isEqualTo(3)
    }

    @Test
    fun `a workout without any set is still DONE`() {
        add(1, 2)

        StrengthBackfill(repo, decoder, settings).run(TEST_USER)

        assertThat(repo.rows.getValue(1).status).isEqualTo(StrengthStatus.DONE)
    }

    @Test
    fun `a run with intervals, steps without any category and no sets, is NONE and never pending again (ADR 0048 R9)`() {
        val interval = StrengthStep(0, "TIME", null, null, null, null, 1)
        val intervals = StrengthDecoder { StrengthSession("Intervals", listOf(interval, interval.copy(index = 1)), emptyList()) }
        add(1, 0)
        var calls = 0

        val stored = StrengthBackfill(repo, { calls++; intervals.decode(it) }, settings).run(TEST_USER)
        StrengthBackfill(repo, { calls++; intervals.decode(it) }, settings).run(TEST_USER)

        assertThat(stored).isZero()
        assertThat(repo.saves).isZero()
        assertThat(repo.rows.getValue(1).status).isEqualTo(StrengthStatus.NONE)
        assertThat(repo.rows.getValue(1).session).isNull()
        assertThat(calls).describedAs("final: decoded once").isEqualTo(1)
    }

    @Test
    fun `a session with sets but no categorised step is still DONE`() {
        val uncategorised = StrengthDecoder { StrengthSession(null, listOf(StrengthStep(0, "TIME", null, null, null, null, 1)), listOf(set)) }
        add(1, 0)

        StrengthBackfill(repo, uncategorised, settings).run(TEST_USER)

        assertThat(repo.rows.getValue(1).status).isEqualTo(StrengthStatus.DONE)
    }

    @Test
    fun `decodes at most the per-run cap, newest first, and the rest waits`() {
        (1L..5L).forEach { add(it, 1) }

        assertThat(StrengthBackfill(repo, decoder, settings).run(TEST_USER)).isEqualTo(3)

        assertThat(repo.rows.filterValues { it.status == StrengthStatus.DONE }.keys).containsExactlyInAnyOrder(3L, 4L, 5L)
        assertThat(StrengthBackfill(repo, decoder, settings).run(TEST_USER)).isEqualTo(2)
    }

    @Test
    fun `files whose download is not DONE are skipped`() {
        add(1, 1, fileDone = false)

        assertThat(StrengthBackfill(repo, decoder, settings).run(TEST_USER)).isZero()

        assertThat(repo.rows.getValue(1).status).isEqualTo(StrengthStatus.PENDING)
    }

    @Test
    fun `a file without bytes (deleted, ADR 0046) is not FAILED and its session stays, and the next file is still decoded`() {
        val session = StrengthSession("W", listOf(step), listOf(set))
        repo.rows[1] = FakeStrengthRepository.Row(null, true, StrengthStatus.PENDING, session)
        add(2, 1)

        val stored = StrengthBackfill(repo, decoder, settings).run(TEST_USER)

        assertThat(stored).isEqualTo(1)
        assertThat(repo.rows.getValue(1).status).isEqualTo(StrengthStatus.PENDING)
        assertThat(repo.rows.getValue(1).session).isEqualTo(session)
        assertThat(repo.rows.getValue(2).status).isEqualTo(StrengthStatus.DONE)
    }

    @Test
    fun `the loop stops between decodes when the thread is interrupted`() {
        (1L..3L).forEach { add(it, 1) }
        var calls = 0
        val interrupting = StrengthDecoder { calls++; Thread.currentThread().interrupt(); decoder.decode(it) }

        try {
            StrengthBackfill(repo, interrupting, settings).run(TEST_USER)
        } finally {
            Thread.interrupted() // never leak the flag into other tests
        }

        assertThat(calls).isEqualTo(1)
        assertThat(repo.rows.filterValues { it.status == StrengthStatus.PENDING }).hasSize(2)
    }

    @Test
    fun `an InterruptedException from the decoder is not a FAILED file`() {
        add(1, 1)
        val interrupting = StrengthDecoder { throw InterruptedException("stop") }

        assertThatThrownBy { StrengthBackfill(repo, interrupting, settings).run(TEST_USER) }.isInstanceOf(InterruptedException::class.java)

        assertThat(repo.rows.getValue(1).status).isEqualTo(StrengthStatus.PENDING)
    }

    @Test
    fun `a store error on one item marks it FAILED and never blocks the older pending ones`() {
        (1L..3L).forEach { add(it, 1) }
        val flaky = object : StrengthBackfillRepository by repo {
            override fun saveStrength(userId: UserId, activityId: Long, session: StrengthSession) {
                if (activityId == 3L) throw IllegalStateException("constraint violation")
                repo.saveStrength(userId, activityId, session)
            }
        }

        val stored = StrengthBackfill(flaky, decoder, settings).run(TEST_USER)

        assertThat(stored).isEqualTo(2)
        assertThat(repo.rows.getValue(3).status).isEqualTo(StrengthStatus.FAILED)
        assertThat(repo.rows.getValue(2).status).isEqualTo(StrengthStatus.DONE)
        assertThat(repo.rows.getValue(1).status).isEqualTo(StrengthStatus.DONE)
    }

    @Test
    fun `when even marking FAILED fails the loop still goes on`() {
        (1L..2L).forEach { add(it, 1) }
        val broken = object : StrengthBackfillRepository by repo {
            override fun saveStrength(userId: UserId, activityId: Long, session: StrengthSession) {
                if (activityId == 2L) throw IllegalStateException("db")
                repo.saveStrength(userId, activityId, session)
            }
            override fun markStrength(userId: UserId, activityId: Long, status: StrengthStatus) {
                if (activityId == 2L) throw IllegalStateException("db")
                repo.markStrength(userId, activityId, status)
            }
        }

        StrengthBackfill(broken, decoder, settings).run(TEST_USER)

        assertThat(repo.rows.getValue(1).status).isEqualTo(StrengthStatus.DONE)
    }

    private val source = FakeGarminDataSource()
    private val states = FakeSyncStateRepository()
    private val runs = FakeSyncRunRepository()

    private fun service(
        repository: StrengthBackfillRepository? = repo,
        strengthDecoder: StrengthDecoder? = decoder,
    ) = SyncService(
        source, FakeWellnessRepository(), FakeActivityRepository(), FakeProgressSnapshotRepository(),
        states, runs, { SyncAvailability.Enabled }, settings,
        Clock.fixed(Instant.parse("2026-11-18T08:00:00Z"), ZoneOffset.UTC), listOf(SyncStream.ACTIVITIES),
        strengthRepository = repository, strengthDecoder = strengthDecoder,
    )

    @Test
    fun `the sync run executes the backfill even when Garmin is down`() {
        add(1, 1)
        source.beforeCall = { throw GarminSourceException.Unavailable("503") }

        service().run(TEST_USER, SyncTrigger.MANUAL)

        assertThat(repo.rows.getValue(1).status).isEqualTo(StrengthStatus.DONE)
    }

    @Test
    fun `an interrupted run skips the backfill`() {
        add(1, 1)
        source.beforeCall = { throw GarminSourceException.Interrupted("interrupted") }

        service().run(TEST_USER, SyncTrigger.MANUAL)

        assertThat(repo.rows.getValue(1).status).isEqualTo(StrengthStatus.PENDING)
    }

    @Test
    fun `a failing backfill does not fail the run or the stream`() {
        val broken = object : StrengthBackfillRepository by repo {
            override fun pendingStrengthIds(userId: UserId, limit: Int): List<Long> = throw IllegalStateException("db down")
        }

        val outcome = service(repository = broken).run(TEST_USER, SyncTrigger.MANUAL) as SyncOutcome.Completed

        assertThat(outcome.run.status).isEqualTo(SyncRunStatus.SUCCEEDED)
        assertThat(states.states.getValue(SyncStream.ACTIVITIES).lastError).isNull()
    }

    @Test
    fun `an interrupt inside the backfill restores the thread interrupt flag`() {
        val interrupting = object : StrengthBackfillRepository by repo {
            override fun pendingStrengthIds(userId: UserId, limit: Int): List<Long> = throw InterruptedException("stop")
        }

        try {
            service(repository = interrupting).run(TEST_USER, SyncTrigger.MANUAL)
            assertThat(Thread.currentThread().isInterrupted).isTrue()
        } finally {
            Thread.interrupted()
        }
    }

    @Test
    fun `a half-wired strength backfill is rejected`() {
        assertThatThrownBy { service(strengthDecoder = null) }.isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy { service(repository = null) }.isInstanceOf(IllegalArgumentException::class.java)
    }
}
