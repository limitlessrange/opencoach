package dev.opencoach.app.persistence

import dev.opencoach.app.scope.UserScope
import dev.opencoach.app.support.PersistenceTest
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.support.testUser
import dev.opencoach.core.model.UserId
import dev.opencoach.core.onboarding.ActiveFunctions
import dev.opencoach.core.onboarding.DefaultsFrom
import dev.opencoach.core.onboarding.FunctionName
import dev.opencoach.core.onboarding.StoredFunctions
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.springframework.dao.DataAccessException
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Import
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger

/** `user_functions` of V46 (ADR 0033 sections 3, 8). */
@PersistenceTest
@Import(JdbcFunctionsRepository::class)
class JdbcFunctionsRepositoryTest @Autowired constructor(
    private val repository: JdbcFunctionsRepository,
    private val db: TestDatabase,
) {
    private val t1 = Instant.parse("2026-12-01T10:00:00Z")
    private val t2 = Instant.parse("2026-12-01T11:00:00Z")

    private val plain = StoredFunctions(
        active = ActiveFunctions(week = true, food = false, weight = false),
        weekChosen = false, foodChosen = false, weightChosen = false,
        defaultsFrom = DefaultsFrom.PLAIN, fixedAt = t1, updatedAt = t1,
    )

    @Test
    fun `find is null while the functions are not fixed`() {
        assertThat(repository.find(testUser())).isNull()
    }

    @Test
    fun `insertIfAbsent stores the row and reads it back`() {
        assertThat(repository.insertIfAbsent(testUser(), plain)).isTrue()

        assertThat(repository.find(testUser())).isEqualTo(plain)
    }

    @Test
    fun `insertIfAbsent twice inserts once and the second call leaves the first row`() {
        assertThat(repository.insertIfAbsent(testUser(), plain)).isTrue()

        val second = plain.copy(active = ActiveFunctions.ALL_ON, defaultsFrom = DefaultsFrom.EVIDENCE, fixedAt = t2, updatedAt = t2)
        assertThat(repository.insertIfAbsent(testUser(), second)).isFalse()

        assertThat(repository.find(testUser())).isEqualTo(plain)
    }

    @Test
    fun `set changes one switch, marks only it chosen and moves updatedAt`() {
        repository.insertIfAbsent(testUser(), plain)

        assertThat(repository.set(testUser(), FunctionName.FOOD, true, t2)).isTrue()

        val row = checkNotNull(repository.find(testUser()))
        assertThat(row.active).isEqualTo(ActiveFunctions(week = true, food = true, weight = false))
        assertThat(listOf(row.weekChosen, row.foodChosen, row.weightChosen)).containsExactly(false, true, false)
        assertThat(row.updatedAt).isEqualTo(t2)
        assertThat(row.fixedAt).isEqualTo(t1)
        assertThat(row.defaultsFrom).isEqualTo(DefaultsFrom.PLAIN)
    }

    @Test
    fun `set switches each function off again and marks it chosen`() {
        repository.insertIfAbsent(testUser(), plain.copy(active = ActiveFunctions.ALL_ON))

        for (function in FunctionName.entries) assertThat(repository.set(testUser(), function, false, t2)).isTrue()

        val row = checkNotNull(repository.find(testUser()))
        assertThat(row.active).isEqualTo(ActiveFunctions(week = false, food = false, weight = false))
        assertThat(listOf(row.weekChosen, row.foodChosen, row.weightChosen)).containsOnly(true)
    }

    @Test
    fun `set without a row returns false and creates nothing`() {
        assertThat(repository.set(testUser(), FunctionName.WEEK, false, t1)).isFalse()

        assertThat(repository.find(testUser())).isNull()
    }

    @Test
    fun `another user's row is invisible to this user's scope and visible to its own`() {
        val other = newUser()
        db.owner.update(
            "INSERT INTO user_functions (user_id, week_on, food_on, weight_on, defaults_from, fixed_at, updated_at) VALUES (?, true, false, false, 'PLAIN', now(), now())",
            other.value,
        )

        assertThat(repository.find(other)).describedAs("owner scope, other user's row").isNull()
        assertThat(repository.set(other, FunctionName.FOOD, true, t1)).describedAs("owner scope cannot switch it").isFalse()
        assertThat(UserScope.run(other.value) { repository.find(other) }?.active).isEqualTo(ActiveFunctions(week = true, food = false, weight = false))
        // Last: a refused write aborts the test's transaction.
        assertThatThrownBy { repository.insertIfAbsent(other, plain) }.describedAs("the policy refuses a row for another user").isInstanceOf(DataAccessException::class.java)
        assertThat(db.owner.queryForObject("SELECT food_on FROM user_functions WHERE user_id = ?", Boolean::class.java, other.value)).isFalse()
    }

    private fun newUser() = UserId(
        checkNotNull(
            db.owner.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, 'h', 'USER', now()) RETURNING id",
                Long::class.java, "functions-other-${counter.incrementAndGet()}",
            ),
        ),
    )

    private companion object {
        val counter = AtomicInteger()
    }
}
