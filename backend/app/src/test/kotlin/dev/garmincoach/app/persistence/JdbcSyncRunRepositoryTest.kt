package dev.garmincoach.app.persistence

import dev.garmincoach.app.support.testUser
import dev.garmincoach.app.support.PersistenceTest
import dev.garmincoach.core.sync.SyncRun
import dev.garmincoach.core.sync.SyncRunStatus
import dev.garmincoach.core.sync.SyncTrigger
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Instant

@PersistenceTest
class JdbcSyncRunRepositoryTest @Autowired constructor(
    private val repository: JdbcSyncRunRepository,
) {
    private val t0 = Instant.parse("2026-03-10T08:00:00Z")

    @Test
    fun `latest is null without runs`() {
        assertThat(repository.latest(testUser())).isNull()
        val run = repository.start(testUser(), SyncTrigger.MANUAL, Instant.parse("2026-11-18T10:00:00Z")) // U4 pair
        assertThat(repository.latest(testUser())?.id).isEqualTo(run.id)
    }

    @Test
    fun `start inserts a running row with generated id`() {
        val run = repository.start(testUser(), SyncTrigger.MANUAL, t0)

        assertThat(run.id).isPositive()
        assertThat(run).isEqualTo(SyncRun(run.id, SyncTrigger.MANUAL, t0, null, SyncRunStatus.RUNNING, null))
        assertThat(repository.latest(testUser())).isEqualTo(run)
    }

    @Test
    fun `finish records status, time and error`() {
        val run = repository.start(testUser(), SyncTrigger.SCHEDULED, t0)

        repository.finish(testUser(), run.id, SyncRunStatus.PARTIAL, t0.plusSeconds(30), "stream X failed")

        assertThat(repository.latest(testUser())).isEqualTo(
            run.copy(status = SyncRunStatus.PARTIAL, finishedAt = t0.plusSeconds(30), error = "stream X failed"),
        )
    }

    @Test
    fun `latest returns the most recently started run`() {
        repository.start(testUser(), SyncTrigger.STARTUP, t0)
        val newer = repository.start(testUser(), SyncTrigger.SCHEDULED, t0.plusSeconds(3600))
        repository.start(testUser(), SyncTrigger.MANUAL, t0.minusSeconds(3600))

        assertThat(repository.latest(testUser())).isEqualTo(newer)
    }

    @Test
    fun `latestCompleted returns the newest SUCCEEDED or PARTIAL run and ignores RUNNING and FAILED`() {
        assertThat(repository.latestCompleted(testUser())).isNull()
        val old = repository.start(testUser(), SyncTrigger.SCHEDULED, t0)
        repository.finish(testUser(), old.id, SyncRunStatus.SUCCEEDED, t0.plusSeconds(30), null)
        val partial = repository.start(testUser(), SyncTrigger.STARTUP, t0.plusSeconds(3600))
        repository.finish(testUser(), partial.id, SyncRunStatus.PARTIAL, t0.plusSeconds(3630), "Failed streams: [HRV]")
        val failed = repository.start(testUser(), SyncTrigger.SCHEDULED, t0.plusSeconds(7200))
        repository.finish(testUser(), failed.id, SyncRunStatus.FAILED, t0.plusSeconds(7230), "All streams failed")
        repository.start(testUser(), SyncTrigger.MANUAL, t0.plusSeconds(10800)) // still RUNNING

        assertThat(repository.latestCompleted(testUser())).isEqualTo(
            partial.copy(status = SyncRunStatus.PARTIAL, finishedAt = t0.plusSeconds(3630), error = "Failed streams: [HRV]"),
        )
        assertThat(repository.latest(testUser())?.status).isEqualTo(SyncRunStatus.RUNNING)
    }

    @Test
    fun `failStaleRuns fails only the runs still RUNNING`() {
        val done = repository.start(testUser(), SyncTrigger.MANUAL, t0)
        repository.finish(testUser(), done.id, SyncRunStatus.SUCCEEDED, t0.plusSeconds(30), null)
        repository.start(testUser(), SyncTrigger.SCHEDULED, t0.plusSeconds(60))
        val stale = repository.start(testUser(), SyncTrigger.STARTUP, t0.plusSeconds(120))
        val at = t0.plusSeconds(3600)

        assertThat(repository.failStaleRuns(testUser(), at, "interrupted (application stopped)")).isEqualTo(2)

        assertThat(repository.latest(testUser())).isEqualTo(
            stale.copy(status = SyncRunStatus.FAILED, finishedAt = at, error = "interrupted (application stopped)"),
        )
        assertThat(repository.failStaleRuns(testUser(), at, "again")).isZero()
    }
}
