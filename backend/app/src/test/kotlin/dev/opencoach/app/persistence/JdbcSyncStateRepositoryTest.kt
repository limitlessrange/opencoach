package dev.opencoach.app.persistence

import dev.opencoach.app.support.testUser
import dev.opencoach.app.support.PersistenceTest
import dev.opencoach.core.sync.RefusedDay
import dev.opencoach.core.sync.SyncState
import dev.opencoach.core.sync.SyncStream
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Instant
import java.time.LocalDate

@PersistenceTest
class JdbcSyncStateRepositoryTest @Autowired constructor(
    private val repository: JdbcSyncStateRepository,
) {
    @Test
    fun `find returns null for unknown stream`() {
        repository.save(testUser(), SyncState(SyncStream.HRV, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 2, 1)))
        assertThat(repository.find(testUser(), SyncStream.SLEEP)).isNull()
        assertThat(repository.find(testUser(), SyncStream.HRV)).isNotNull() // the stream that is stored (U4 pair)
    }

    @Test
    fun `save then find round-trips all fields`() {
        val state = SyncState(
            stream = SyncStream.SLEEP,
            oldestSyncedDate = LocalDate.of(2026, 1, 1),
            newestSyncedDate = LocalDate.of(2026, 3, 1),
            backfillCompletedAt = Instant.parse("2026-03-02T10:00:00Z"),
            lastAttemptAt = Instant.parse("2026-03-02T10:05:00Z"),
            lastSuccessAt = Instant.parse("2026-03-02T10:04:00Z"),
            lastError = "oops",
            refusedDays = listOf(
                RefusedDay(LocalDate.of(2026, 2, 27), 3, Instant.parse("2026-03-02T10:03:00.123456Z")),
                RefusedDay(LocalDate.of(2026, 1, 5), 12, Instant.parse("2026-02-27T10:00:00Z")),
            ),
            refusedSince = Instant.parse("2026-03-01T08:00:00Z"),
        )

        repository.save(testUser(), state)

        assertThat(repository.find(testUser(), SyncStream.SLEEP)).isEqualTo(state)
    }

    @Test
    fun `save twice updates, including back to nulls`() {
        repository.save(testUser(), SyncState(SyncStream.HRV, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 2, 1), lastError = "e"))
        repository.save(testUser(), SyncState(SyncStream.HRV, LocalDate.of(2025, 12, 1), LocalDate.of(2026, 3, 1)))

        val found = repository.find(testUser(), SyncStream.HRV)!!
        assertThat(found.oldestSyncedDate).isEqualTo(LocalDate.of(2025, 12, 1))
        assertThat(found.newestSyncedDate).isEqualTo(LocalDate.of(2026, 3, 1))
        assertThat(found.lastError).isNull()
        assertThat(repository.findAll(testUser())).hasSize(1)
    }

    @Test
    fun `findAll returns every stream`() {
        repository.save(testUser(), SyncState.initial(SyncStream.HRV))
        repository.save(testUser(), SyncState.initial(SyncStream.SLEEP))

        assertThat(repository.findAll(testUser()).map { it.stream }).containsExactlyInAnyOrder(SyncStream.HRV, SyncStream.SLEEP)
    }
}
