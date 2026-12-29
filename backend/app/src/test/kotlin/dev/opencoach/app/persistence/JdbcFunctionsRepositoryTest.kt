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

    // ------------------------------------------------------------------------------------------------ ADR 0051 (V70)

    @Test
    fun `a row stored by the defaults, whatever else it holds, has help off and never answered while V70 itself is in HelpWithPlanningMigrationTest`() {
        repository.insertIfAbsent(testUser(), plain.copy(active = ActiveFunctions.ALL_ON, defaultsFrom = DefaultsFrom.EXISTING))

        val row = checkNotNull(repository.find(testUser()))

        assertThat(row.planningOn).isFalse()
        assertThat(row.planningChosenAt).isNull()
        assertThat(row.planningAskedOn).isNull()
    }

    @Test
    fun `setPlanning stores the answer and when, renews the time for the same value and touches no switch`() {
        repository.insertIfAbsent(testUser(), plain)

        assertThat(repository.setPlanning(testUser(), true, t2)).isTrue()
        val yes = checkNotNull(repository.find(testUser()))
        assertThat(yes).matches { it.planningOn && it.planningChosenAt == t2 && it.updatedAt == t2 }
        assertThat(yes.active).isEqualTo(plain.active)
        assertThat(listOf(yes.weekChosen, yes.foodChosen, yes.weightChosen)).containsExactly(false, false, false)

        val t3 = t2.plusSeconds(60)
        repository.setPlanning(testUser(), true, t3)
        assertThat(checkNotNull(repository.find(testUser())).planningChosenAt).isEqualTo(t3)

        repository.setPlanning(testUser(), false, t3.plusSeconds(60))
        assertThat(checkNotNull(repository.find(testUser()))).matches { !it.planningOn && it.planningChosenAt == t3.plusSeconds(60) }
        assertThat(repository.setPlanning(newUser(), true, t1)).describedAs("no row").isFalse()
    }

    @Test
    fun `reportAsked stores the Friday only where nothing is stored and the person never answered`() {
        repository.insertIfAbsent(testUser(), plain)
        val friday = java.time.LocalDate.parse("2027-01-08")

        assertThat(repository.reportAsked(testUser(), friday)).isTrue()
        assertThat(checkNotNull(repository.find(testUser())).planningAskedOn).isEqualTo(friday)
        assertThat(repository.reportAsked(testUser(), friday.minusWeeks(1))).describedAs("already stored").isFalse()
        assertThat(checkNotNull(repository.find(testUser())).planningAskedOn).isEqualTo(friday)

        val answered = newUser()
        db.owner.update(
            "INSERT INTO user_functions (user_id, week_on, food_on, weight_on, defaults_from, fixed_at, updated_at, planning_on, planning_chosen_at) " +
                "VALUES (?, true, false, false, 'PLAIN', now(), now(), false, now())",
            answered.value,
        )
        UserScope.run(answered.value) {
            assertThat(repository.reportAsked(answered, friday)).describedAs("after an answer").isFalse()
            assertThat(checkNotNull(repository.find(answered)).planningAskedOn).isNull()
        }
    }

    @Test
    fun `another user's answer cannot be written from this scope`() {
        val other = newUser()
        db.owner.update(
            "INSERT INTO user_functions (user_id, week_on, food_on, weight_on, defaults_from, fixed_at, updated_at) VALUES (?, true, false, false, 'PLAIN', now(), now())",
            other.value,
        )

        assertThat(repository.setPlanning(other, true, t1)).isFalse()
        assertThat(repository.reportAsked(other, java.time.LocalDate.parse("2027-01-08"))).isFalse()
        assertThat(db.owner.queryForObject("SELECT planning_on FROM user_functions WHERE user_id = ?", Boolean::class.java, other.value)).isFalse()
        assertThat(db.owner.queryForObject("SELECT planning_asked_on FROM user_functions WHERE user_id = ?", java.sql.Date::class.java, other.value)).isNull()
    }

    @Test
    fun `the table refuses help on without an answer time`() {
        val other = ownerRow()

        assertThatThrownBy { db.owner.update("UPDATE user_functions SET planning_on = true WHERE user_id = ?", other.value) }
            .isInstanceOf(DataAccessException::class.java).hasMessageContaining("planning_on_is_chosen")
    }

    @Test
    fun `the table refuses a question date that is not a Friday`() {
        val other = ownerRow()

        assertThatThrownBy { db.owner.update("UPDATE user_functions SET planning_asked_on = DATE '2027-01-09' WHERE user_id = ?", other.value) }
            .isInstanceOf(DataAccessException::class.java).hasMessageContaining("planning_asked_on")
        assertThat(db.owner.update("UPDATE user_functions SET planning_asked_on = DATE '2027-01-08' WHERE user_id = ?", other.value)).isEqualTo(1)
    }

    // ------------------------------------------------------------------------------------------------ ADR 0051 step 2 (V71)

    @Test
    fun `the pause is stored once, only for the yes it was judged on, and a new yes clears it while a no keeps it`() {
        repository.insertIfAbsent(testUser(), plain)
        assertThat(checkNotNull(repository.find(testUser())).planningPausedAt).isNull()
        assertThat(repository.pausePlanning(testUser(), t1, t2)).describedAs("never answered").isFalse()
        repository.setPlanning(testUser(), true, t1)
        val later = t2.plusSeconds(60)

        assertThat(repository.pausePlanning(testUser(), t1.minusSeconds(1), t2)).describedAs("judged on an older yes").isFalse()
        assertThat(checkNotNull(repository.find(testUser())).planningPausedAt).isNull()
        assertThat(repository.pausePlanning(testUser(), t1, t2)).isTrue()
        assertThat(repository.pausePlanning(testUser(), t1, later)).describedAs("already paused").isFalse()
        assertThat(checkNotNull(repository.find(testUser()))).matches { it.planningPausedAt == t2 && it.planningOn && it.planningChosenAt == t1 }

        repository.setPlanning(testUser(), false, later)
        assertThat(checkNotNull(repository.find(testUser())).planningPausedAt).describedAs("no changes nothing about the pause").isEqualTo(t2)
        assertThat(repository.pausePlanning(testUser(), later, later)).describedAs("help is off").isFalse()
        repository.setPlanning(testUser(), true, later.plusSeconds(1))
        assertThat(checkNotNull(repository.find(testUser())).planningPausedAt).describedAs("a new yes").isNull()
    }

    @Test
    fun `another user's help cannot be paused from this scope`() {
        val other = ownerRow()
        db.owner.update("UPDATE user_functions SET planning_on = true, planning_chosen_at = ?::timestamptz WHERE user_id = ?", t1.toString(), other.value)

        assertThat(repository.pausePlanning(other, t1, t2)).isFalse()

        assertThat(db.owner.queryForObject("SELECT planning_paused_at IS NULL FROM user_functions WHERE user_id = ?", Boolean::class.java, other.value)).isTrue()
        assertThat(UserScope.run(other.value) { repository.pausePlanning(other, t1, t2) }).describedAs("their own scope").isTrue()
    }

    /** A row written over the owner connection (it commits,the test's own connection does not), so the owner can update it. */
    private fun ownerRow(): UserId {
        val other = newUser()
        db.owner.update(
            "INSERT INTO user_functions (user_id, week_on, food_on, weight_on, defaults_from, fixed_at, updated_at) VALUES (?, true, false, false, 'PLAIN', now(), now())",
            other.value,
        )
        return other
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
