package dev.opencoach.app.persistence

import dev.opencoach.app.connection.StoredKeyGarminModes
import dev.opencoach.app.scope.UserScope
import dev.opencoach.app.support.PersistenceTest
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.support.testUser
import dev.opencoach.core.garmin.GarminMode
import dev.opencoach.core.model.UserId
import dev.opencoach.core.onboarding.CompletedVia
import dev.opencoach.core.onboarding.GarminAnswer
import dev.opencoach.core.onboarding.OnboardingStep
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.springframework.dao.DataAccessException
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Import
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger

/** `user_onboarding` of V46 and the Garmin mode derived from it (ADR 0033 sections 1, 2, 8). */
@PersistenceTest
@Import(JdbcOnboardingRepository::class)
class JdbcOnboardingRepositoryTest @Autowired constructor(
    private val repository: JdbcOnboardingRepository,
    private val db: TestDatabase,
) {
    private val t1 = Instant.parse("2026-12-01T10:00:00Z")
    private val t2 = Instant.parse("2026-12-01T11:00:00Z")
    private val t3 = Instant.parse("2026-12-01T12:00:00Z")

    @Test
    fun `find is null before anything was stored`() {
        assertThat(repository.find(testUser())).isNull()
    }

    @Test
    fun `saveStep creates the row and a second call moves the step`() {
        repository.saveStep(testUser(), OnboardingStep.GARMIN, t1)
        assertThat(repository.find(testUser())).isEqualTo(
            dev.opencoach.core.onboarding.StoredOnboarding(OnboardingStep.GARMIN, null, null, null, t1),
        )

        repository.saveStep(testUser(), OnboardingStep.FUNCTIONS, t2)

        val row = checkNotNull(repository.find(testUser()))
        assertThat(row.step).isEqualTo(OnboardingStep.FUNCTIONS)
        assertThat(row.updatedAt).isEqualTo(t2)
        assertThat(row.completed).isFalse()
    }

    @Test
    fun `saveGarminAnswer creates the row at WELCOME and keeps the step of an existing row`() {
        repository.saveGarminAnswer(testUser(), GarminAnswer.NO, t1)
        val created = checkNotNull(repository.find(testUser()))
        assertThat(created.step).isEqualTo(OnboardingStep.WELCOME)
        assertThat(created.garminAnswer).isEqualTo(GarminAnswer.NO)

        repository.saveStep(testUser(), OnboardingStep.FUNCTIONS, t2)
        repository.saveGarminAnswer(testUser(), GarminAnswer.YES, t3)

        val row = checkNotNull(repository.find(testUser()))
        assertThat(row.step).isEqualTo(OnboardingStep.FUNCTIONS)
        assertThat(row.garminAnswer).isEqualTo(GarminAnswer.YES)
    }

    @Test
    fun `finish completes the flow and keeps the answer`() {
        repository.saveGarminAnswer(testUser(), GarminAnswer.NO, t1)

        repository.finish(testUser(), CompletedVia.DONE, t2)

        val row = checkNotNull(repository.find(testUser()))
        assertThat(row.step).isEqualTo(OnboardingStep.COACH)
        assertThat(row.completedAt).isEqualTo(t2)
        assertThat(row.completedVia).isEqualTo(CompletedVia.DONE)
        assertThat(row.garminAnswer).isEqualTo(GarminAnswer.NO)
    }

    @Test
    fun `finish without a row creates a completed row`() {
        repository.finish(testUser(), CompletedVia.LATER, t1)

        assertThat(repository.find(testUser())).isEqualTo(
            dev.opencoach.core.onboarding.StoredOnboarding(OnboardingStep.COACH, null, t1, CompletedVia.LATER, t1),
        )
    }

    @Test
    fun `a completed row keeps its first completedAt and completedVia and ignores a later step`() {
        repository.finish(testUser(), CompletedVia.DONE, t1)
        val completed = checkNotNull(repository.find(testUser()))

        repository.finish(testUser(), CompletedVia.LATER, t2)
        repository.saveStep(testUser(), OnboardingStep.WELCOME, t3)

        assertThat(repository.find(testUser())).isEqualTo(completed)
    }

    @Test
    fun `another user's row is invisible to this user's scope and visible to its own`() {
        val other = newUser()
        db.owner.update("INSERT INTO user_onboarding (user_id, step, garmin_answer, updated_at) VALUES (?, 'GARMIN', 'NO', now())", other.value)

        assertThat(repository.find(other)).describedAs("owner scope, other user's row").isNull()
        assertThat(UserScope.run(other.value) { repository.find(other) }?.step).isEqualTo(OnboardingStep.GARMIN)
        // Last: a refused write aborts the test's transaction.
        assertThatThrownBy { repository.finish(other, CompletedVia.DONE, t1) }.describedAs("the policy refuses a write for another user").isInstanceOf(DataAccessException::class.java)
        assertThat(db.owner.queryForObject("SELECT completed_at IS NULL FROM user_onboarding WHERE user_id = ?", Boolean::class.java, other.value)).isTrue()
    }

    @Test
    fun `the mode is CONNECTED with a key whatever the answer, NONE without a key after Nee, PENDING otherwise`() {
        var key = false
        val modes = StoredKeyGarminModes({ key }, repository)
        val user = testUser()

        assertThat(modes.mode(user)).describedAs("no key, no row").isEqualTo(GarminMode.PENDING)
        repository.saveGarminAnswer(user, GarminAnswer.YES, t1)
        assertThat(modes.mode(user)).describedAs("no key, answer Ja").isEqualTo(GarminMode.PENDING)
        repository.saveGarminAnswer(user, GarminAnswer.NO, t2)
        assertThat(modes.mode(user)).describedAs("no key, answer Nee").isEqualTo(GarminMode.NONE)
        key = true
        assertThat(modes.mode(user)).describedAs("key stored, answer Nee").isEqualTo(GarminMode.CONNECTED)
    }

    private fun newUser() = UserId(
        checkNotNull(
            db.owner.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, 'h', 'USER', now()) RETURNING id",
                Long::class.java, "onboarding-other-${counter.incrementAndGet()}",
            ),
        ),
    )

    private companion object {
        val counter = AtomicInteger()
    }
}
