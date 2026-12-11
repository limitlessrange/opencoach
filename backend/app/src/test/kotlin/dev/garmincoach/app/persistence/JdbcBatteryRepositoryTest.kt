package dev.garmincoach.app.persistence

import dev.garmincoach.app.support.PersistenceTest
import dev.garmincoach.app.support.TestDatabase
import dev.garmincoach.app.support.testUser
import dev.garmincoach.core.energy.BatteryItem
import dev.garmincoach.core.model.UserId
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Import
import org.springframework.dao.DataAccessException
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger

/**
 * `energy_battery_day` and `energy_battery_answer` of V53 (ADR 0035 section 5.1) through their repository, the constraints of the schema (run as the
 * database owner on their own user, so a refused statement leaves no aborted transaction behind), the isolation and the wipe's statements.
 */
@PersistenceTest
@Import(JdbcBatteryRepository::class, JdbcEnergySettingsRepository::class)
class JdbcBatteryRepositoryTest @Autowired constructor(
    private val batteries: JdbcBatteryRepository,
    private val db: TestDatabase,
    private val jdbc: JdbcTemplate,
    named: NamedParameterJdbcTemplate,
    clock: Clock,
) {
    private val wipe = JdbcEnergyDataWipe(named, clock, ZoneId.of("Europe/Amsterdam"))

    private val t1 = Instant.parse("2026-12-07T10:00:00Z")
    private val t2 = Instant.parse("2026-12-07T11:00:00Z")
    private val day = LocalDate.parse("2026-12-07")
    private val created = mutableListOf<UserId>()

    @AfterEach
    fun removeUsers() {
        created.forEach { db.owner.update("DELETE FROM app_user WHERE id = ?", it.value) }
    }

    private fun ownCount(table: String): Long =
        checkNotNull(jdbc.queryForObject("SELECT count(*) FROM $table WHERE user_id = ?", Long::class.java, testUser().value))

    private fun ownerCount(table: String, user: UserId): Long =
        checkNotNull(db.owner.queryForObject("SELECT count(*) FROM $table WHERE user_id = ?", Long::class.java, user.value))

    private fun newUser(): UserId = UserId(
        checkNotNull(
            db.owner.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, 'h', 'USER', now()) RETURNING id",
                Long::class.java, "energy-battery-${counter.incrementAndGet()}",
            ),
        ),
    ).also { created += it }

    private fun ownerDay(user: UserId) {
        db.owner.update("INSERT INTO energy_battery_day (user_id, calendar_date, over_limit, created_at, updated_at) VALUES (?, '2026-12-07', NULL, now(), now())", user.value)
    }

    private fun ownerAnswer(user: UserId, item: String, answer: Int) {
        db.owner.update("INSERT INTO energy_battery_answer (user_id, calendar_date, item, answer, answered_at) VALUES (?, '2026-12-07', ?, ?, now())", user.value, item, answer)
    }

    // ------------------------------------------------------------------------------------------------ the repository

    @Test
    fun `a day and its answers round trip`() {
        batteries.upsertDay(testUser(), day, true, t1)
        batteries.upsertAnswer(testUser(), day, BatteryItem.BODY_STRENGTH, 3, t1)
        batteries.upsertAnswer(testUser(), day, BatteryItem.MIND_CLEAR, 0, t1)

        val stored = checkNotNull(batteries.find(testUser(), day))

        assertThat(stored.overLimit).isTrue()
        assertThat(stored.updatedAt).isEqualTo(t1)
        assertThat(stored.answers).containsExactlyInAnyOrderEntriesOf(mapOf(BatteryItem.BODY_STRENGTH to 3, BatteryItem.MIND_CLEAR to 0))
        assertThat(batteries.find(testUser(), day.minusDays(1))).isNull()
    }

    @Test
    fun `saving the same answer twice stores one row and the last answer wins`() {
        batteries.upsertDay(testUser(), day, null, t1)
        batteries.upsertAnswer(testUser(), day, BatteryItem.BODY_STRENGTH, 3, t1)
        batteries.upsertAnswer(testUser(), day, BatteryItem.BODY_STRENGTH, 3, t1)
        batteries.upsertAnswer(testUser(), day, BatteryItem.BODY_STRENGTH, 1, t2)
        batteries.upsertDay(testUser(), day, false, t2)

        assertThat(ownCount("energy_battery_answer")).isEqualTo(1)
        assertThat(ownCount("energy_battery_day")).isEqualTo(1)
        val stored = checkNotNull(batteries.find(testUser(), day))
        assertThat(stored.answers).containsExactlyEntriesOf(mapOf(BatteryItem.BODY_STRENGTH to 1))
        assertThat(stored.overLimit).isFalse()
        assertThat(stored.updatedAt).isEqualTo(t2)
        assertThat(jdbc.queryForObject("SELECT created_at FROM energy_battery_day WHERE user_id = ?", java.time.OffsetDateTime::class.java, testUser().value)!!.toInstant())
            .describedAs("created_at stays the first one").isEqualTo(t1)
    }

    @Test
    fun `deleting an answer keeps the others and deleting the day takes its answers`() {
        batteries.upsertDay(testUser(), day, null, t1)
        batteries.upsertAnswer(testUser(), day, BatteryItem.BODY_STRENGTH, 3, t1)
        batteries.upsertAnswer(testUser(), day, BatteryItem.MIND_CLEAR, 2, t1)

        batteries.deleteAnswer(testUser(), day, BatteryItem.BODY_STRENGTH)
        batteries.deleteAnswer(testUser(), day, BatteryItem.BODY_STRENGTH)
        assertThat(checkNotNull(batteries.find(testUser(), day)).answers).containsOnlyKeys(BatteryItem.MIND_CLEAR)

        batteries.deleteDay(testUser(), day)
        batteries.deleteDay(testUser(), day)
        assertThat(ownCount("energy_battery_answer")).describedAs("the cascade").isZero()
        assertThat(batteries.find(testUser(), day)).isNull()
    }

    // ------------------------------------------------------------------------------------------------ the schema

    @Test
    fun `V53 refuses an unknown statement key and an answer of 5`() {
        val user = newUser()
        ownerDay(user)

        assertThatThrownBy { ownerAnswer(user, "BODY_NOPE", 2) }.isInstanceOf(DataIntegrityViolationException::class.java).hasMessageContaining("energy_battery_answer_item_check")
        assertThatThrownBy { ownerAnswer(user, "body_strength", 2) }.isInstanceOf(DataIntegrityViolationException::class.java)
        for (answer in listOf(5, -1, 100)) {
            assertThatThrownBy { ownerAnswer(user, "BODY_STRENGTH", answer) }.describedAs("answer $answer")
                .isInstanceOf(DataIntegrityViolationException::class.java).hasMessageContaining("energy_battery_answer_answer_check")
        }
        assertThat(ownerCount("energy_battery_answer", user)).isZero()
    }

    @Test
    fun `V53 accepts every statement of the enum and every answer from 0 to 4`() {
        val user = newUser()
        ownerDay(user)

        for (item in BatteryItem.entries) ownerAnswer(user, item.name, item.ordinal % 5)

        assertThat(ownerCount("energy_battery_answer", user)).describedAs("the 21 keys of the code are the keys of the CHECK").isEqualTo(BatteryItem.entries.size.toLong())
        assertThat(BatteryItem.entries).hasSize(21)
        for (answer in 0..4) {
            db.owner.update("DELETE FROM energy_battery_answer WHERE user_id = ?", user.value)
            ownerAnswer(user, "BODY_STRENGTH", answer)
        }
    }

    @Test
    fun `V53 refuses an answer without its day row and deleting the person deletes their rows`() {
        val user = newUser()

        assertThatThrownBy { ownerAnswer(user, "BODY_STRENGTH", 2) }.isInstanceOf(DataIntegrityViolationException::class.java)
        ownerDay(user)
        ownerAnswer(user, "BODY_STRENGTH", 2)
        db.owner.update("DELETE FROM app_user WHERE id = ?", user.value)

        assertThat(ownerCount("energy_battery_day", user)).isZero()
        assertThat(ownerCount("energy_battery_answer", user)).isZero()
    }

    // ------------------------------------------------------------------------------------------------ the wipe and isolation

    @Test
    fun `the wipe deletes this person's days and answers, and nothing of another person`() {
        val other = newUser()
        batteries.upsertDay(testUser(), day, true, t1)
        batteries.upsertAnswer(testUser(), day, BatteryItem.BODY_STRENGTH, 3, t1)
        ownerDay(other)
        ownerAnswer(other, "BODY_STRENGTH", 2)

        wipe.deleteAll(testUser())

        for (table in listOf("energy_battery_day", "energy_battery_answer")) assertThat(ownCount(table)).describedAs(table).isZero()
        assertThat(listOf("energy_battery_day", "energy_battery_answer").map { ownerCount(it, other) }).containsExactly(1, 1)
    }

    @Test
    fun `another person's rows are invisible to this person's scope`() {
        val other = newUser()
        ownerDay(other)
        ownerAnswer(other, "BODY_STRENGTH", 2)

        assertThat(batteries.find(other, day)).isNull()
        batteries.deleteAnswer(other, day, BatteryItem.BODY_STRENGTH)
        batteries.deleteDay(other, day)
        assertThat(ownerCount("energy_battery_answer", other)).describedAs("a delete as another person removes nothing").isEqualTo(1)
        assertThat(ownerCount("energy_battery_day", other)).isEqualTo(1)
        // Last: a refused write aborts the test's transaction.
        assertThatThrownBy { batteries.upsertDay(other, LocalDate.parse("2026-12-06"), null, t1) }
            .describedAs("the policy refuses a row for another user").isInstanceOf(DataAccessException::class.java)
    }

    private companion object {
        val counter = AtomicInteger()
    }
}
