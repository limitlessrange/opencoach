package dev.opencoach.app.persistence

import dev.opencoach.app.support.testUser
import dev.opencoach.app.support.PersistenceTest
import dev.opencoach.core.bodycoach.port.ExerciseDone
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Instant
import java.time.LocalDate

@PersistenceTest
class JdbcExerciseDoneRepositoryTest @Autowired constructor(private val repository: JdbcExerciseDoneRepository) {
    private val day = LocalDate.of(2026, 11, 23)
    private val t1 = Instant.parse("2026-11-23T08:00:00Z")
    private val t2 = Instant.parse("2026-11-23T09:00:00Z")

    @Test
    fun `a mark is stored and read back for its day only, oldest first`() {
        repository.upsert(testUser(), ExerciseDone(day, "B", "abs", false, t2))
        repository.upsert(testUser(), ExerciseDone(day, "A", "lower-back", true, t1))
        repository.upsert(testUser(), ExerciseDone(day.minusDays(1), "C", "abs", false, t1))

        assertThat(repository.on(testUser(), day)).containsExactly(ExerciseDone(day, "A", "lower-back", true, t1), ExerciseDone(day, "B", "abs", false, t2))
        assertThat(repository.find(testUser(), day, "A", "lower-back")?.createdJournal).isTrue()
        assertThat(repository.find(testUser(), day, "A", "abs")).isNull()
    }

    @Test
    fun `a second upsert of the same key replaces created_journal and created_at, the entry identity of P10`() {
        repository.upsert(testUser(), ExerciseDone(day, "A", "abs", false, t1))

        repository.upsert(testUser(), ExerciseDone(day, "A", "abs", true, t2))

        assertThat(repository.on(testUser(), day)).containsExactly(ExerciseDone(day, "A", "abs", true, t2))
    }

    @Test
    fun `delete says whether there was a row`() {
        repository.upsert(testUser(), ExerciseDone(day, "A", "abs", false, t1))

        assertThat(repository.delete(testUser(), day, "A", "abs")).isTrue()
        assertThat(repository.delete(testUser(), day, "A", "abs")).isFalse()
        assertThat(repository.on(testUser(), day)).isEmpty()
    }
}
