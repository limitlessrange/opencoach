package dev.garmincoach.app.persistence

import dev.garmincoach.app.support.PersistenceTest
import dev.garmincoach.app.support.TestDatabase
import dev.garmincoach.app.support.testUser
import dev.garmincoach.core.energy.CategoryIcon
import dev.garmincoach.core.energy.EnergyMoment
import dev.garmincoach.core.energy.FatigueCheck
import dev.garmincoach.core.energy.FixedCategory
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
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/**
 * `energy_category`, `energy_moment` and `fatigue_check` of V51 (ADR 0034 sections 4, 5, 9) through their repositories, the constraints of the schema
 * (run as the database owner on their own user, so a refused statement leaves no aborted transaction behind) and the wipe's statements.
 */
@PersistenceTest
@Import(
    JdbcEnergyCategoryRepository::class, JdbcEnergyMomentRepository::class, JdbcFatigueCheckRepository::class,
    JdbcEnergySettingsRepository::class,
)
class JdbcEnergyLogRepositoriesTest @Autowired constructor(
    private val categories: JdbcEnergyCategoryRepository,
    private val moments: JdbcEnergyMomentRepository,
    private val checks: JdbcFatigueCheckRepository,
    private val settings: JdbcEnergySettingsRepository,
    private val db: TestDatabase,
    private val jdbc: JdbcTemplate,
    named: NamedParameterJdbcTemplate,
    clock: Clock,
) {
    private val wipe = JdbcEnergyDataWipe(named, clock, ZoneId.of("Europe/Amsterdam"))

    private val t1 = Instant.parse("2026-12-06T10:00:00Z")
    private val t2 = Instant.parse("2026-12-07T10:00:00Z")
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
                Long::class.java, "energy-log-${counter.incrementAndGet()}",
            ),
        ),
    ).also { created += it }

    private fun fixedMoment(id: UUID = UUID.randomUUID(), minutes: Int? = null) = EnergyMoment(id, FixedCategory.VISIT, null, t1, day, minutes)

    // ------------------------------------------------------------------------------------------------ categories

    @Test
    fun `categories round trip, list active ones oldest first and find archived ones`() {
        val first = categories.insert(testUser(), "Wandelen", CategoryIcon.WALK, t1)
        val second = categories.insert(testUser(), "Boek", CategoryIcon.BOOK, t2)

        assertThat(categories.listActive(testUser()).map { it.id }).containsExactly(first.id, second.id)
        assertThat(categories.find(testUser(), first.id)).isEqualTo(first)
        assertThat(categories.update(testUser(), first.id, "Lopen", CategoryIcon.STAR, t2)).isTrue()
        assertThat(categories.find(testUser(), first.id)?.name).isEqualTo("Lopen")
        assertThat(categories.update(testUser(), 424242, "Nergens", CategoryIcon.STAR, t2)).isFalse()

        categories.archive(testUser(), first.id, t2)
        assertThat(categories.listActive(testUser()).map { it.id }).containsExactly(second.id)
        assertThat(categories.find(testUser(), first.id)?.archived).isTrue()
        assertThat(jdbc.queryForObject("SELECT archived_at FROM energy_category WHERE user_id = ? AND id = ?", java.sql.Timestamp::class.java, testUser().value, first.id))
            .isNotNull()
        categories.archive(testUser(), first.id, Instant.parse("2026-12-09T00:00:00Z"))
        assertThat(jdbc.queryForObject("SELECT archived_at = ?::timestamptz FROM energy_category WHERE user_id = ? AND id = ?", Boolean::class.java, t2.toString(), testUser().value, first.id))
            .describedAs("a second archive keeps the first moment").isTrue()
    }

    @Test
    fun `an active name is found case-insensitively, except the category itself, and an archived name is free`() {
        val walk = categories.insert(testUser(), "Wandelen", CategoryIcon.WALK, t1)

        assertThat(categories.activeNameExists(testUser(), "WANDELEN", null)).isTrue()
        assertThat(categories.activeNameExists(testUser(), "wandelen", walk.id)).describedAs("its own name").isFalse()
        assertThat(categories.activeNameExists(testUser(), "Fietsen", null)).isFalse()
        categories.archive(testUser(), walk.id, t2)
        assertThat(categories.activeNameExists(testUser(), "Wandelen", null)).isFalse()
        assertThat(categories.insert(testUser(), "wandelen", CategoryIcon.WALK, t2).name).isEqualTo("wandelen")
    }

    @Test
    fun `usedByMoments sees a moment of this person, and delete removes the category`() {
        val own = categories.insert(testUser(), "Wandelen", CategoryIcon.WALK, t1)
        assertThat(categories.usedByMoments(testUser(), own.id)).isFalse()
        moments.upsert(testUser(), EnergyMoment(UUID.randomUUID(), null, own.id, t1, day, 20), t1)
        assertThat(categories.usedByMoments(testUser(), own.id)).isTrue()

        val unused = categories.insert(testUser(), "Leeg", CategoryIcon.STAR, t1)
        categories.delete(testUser(), unused.id)
        assertThat(categories.find(testUser(), unused.id)).isNull()
    }

    @Test
    fun `lockWrites runs for a person with a consent row`() {
        settings.acceptConsent(testUser(), "energie-1", t1)
        categories.lockWrites(testUser())
        assertThat(ownCount("energy_settings")).isEqualTo(1)
    }

    // ------------------------------------------------------------------------------------------------ moments

    @Test
    fun `putting the same moment twice stores one row and keeps the first created_at`() {
        val id = UUID.randomUUID()
        moments.upsert(testUser(), fixedMoment(id, minutes = 20), t1)
        moments.upsert(testUser(), fixedMoment(id, minutes = 45), t2)

        assertThat(ownCount("energy_moment")).isEqualTo(1)
        assertThat(moments.find(testUser(), id)?.minutes).isEqualTo(45)
        val row = jdbc.queryForMap("SELECT created_at = ?::timestamptz AS created_kept, updated_at = ?::timestamptz AS updated, local_date FROM energy_moment WHERE user_id = ?", t1.toString(), t2.toString(), testUser().value)
        assertThat(row["created_kept"]).isEqualTo(true)
        assertThat(row["updated"]).isEqualTo(true)
    }

    @Test
    fun `a moment keeps its fixed or own category, its minutes and its local date`() {
        val own = categories.insert(testUser(), "Wandelen", CategoryIcon.WALK, t1)
        val fixed = fixedMoment(minutes = 600)
        val ownMoment = EnergyMoment(UUID.randomUUID(), null, own.id, t2, LocalDate.parse("2026-12-08"), null)
        moments.upsert(testUser(), fixed, t1)
        moments.upsert(testUser(), ownMoment, t1)

        assertThat(moments.find(testUser(), fixed.id)).isEqualTo(fixed)
        assertThat(moments.find(testUser(), ownMoment.id)).isEqualTo(ownMoment)
        // changing a moment from fixed to own replaces the category
        moments.upsert(testUser(), ownMoment.copy(id = fixed.id), t2)
        assertThat(moments.find(testUser(), fixed.id)).isEqualTo(ownMoment.copy(id = fixed.id))
        moments.delete(testUser(), fixed.id)
        moments.delete(testUser(), fixed.id)
        assertThat(moments.find(testUser(), fixed.id)).isNull()
    }

    // ------------------------------------------------------------------------------------------------ fatigue checks

    @Test
    fun `the check keeps one row per day and the last answer wins`() {
        checks.upsert(testUser(), FatigueCheck(day, 2, true, t1))
        checks.upsert(testUser(), FatigueCheck(day, 5, null, t2))
        checks.upsert(testUser(), FatigueCheck(day.minusDays(1), 3, false, t1))

        assertThat(ownCount("fatigue_check")).isEqualTo(2)
        val row = jdbc.queryForMap("SELECT level, over_limit, answered_at = ?::timestamptz AS answered FROM fatigue_check WHERE user_id = ? AND calendar_date = ?", t2.toString(), testUser().value, day)
        assertThat((row["level"] as Number).toInt()).isEqualTo(5)
        assertThat(row["over_limit"]).describedAs("the last answer replaces the over-limit answer too").isNull()
        assertThat(row["answered"]).isEqualTo(true)
        checks.delete(testUser(), day)
        checks.delete(testUser(), day)
        assertThat(ownCount("fatigue_check")).isEqualTo(1)
    }

    // ------------------------------------------------------------------------------------------------ the constraints of V51

    private fun insertMoment(user: UserId, category: String?, own: Long?, minutes: Int? = null) = db.owner.update(
        "INSERT INTO energy_moment (user_id, id, local_date, at, category, own_category, minutes, created_at, updated_at) VALUES (?, ?, '2026-12-07', now(), ?, ?, ?, now(), now())",
        user.value, UUID.randomUUID(), category, own, minutes,
    )

    private fun insertCategory(user: UserId, name: String, icon: String = "WALK", archived: Boolean = false): Long = checkNotNull(
        db.owner.queryForObject(
            "INSERT INTO energy_category (user_id, name, icon, archived_at, created_at, updated_at) VALUES (?, ?, ?, ?::timestamptz, now(), now()) RETURNING id",
            Long::class.java, user.value, name, icon, if (archived) "2026-12-01T00:00:00Z" else null,
        ),
    )

    @Test
    fun `V51 constraints refuse a moment with both or neither category`() {
        val user = newUser()
        val own = insertCategory(user, "Wandelen")

        assertThat(insertMoment(user, "VISIT", null)).isEqualTo(1)
        assertThat(insertMoment(user, null, own)).isEqualTo(1)
        assertThatThrownBy { insertMoment(user, "VISIT", own) }.describedAs("both").isInstanceOf(DataIntegrityViolationException::class.java)
        assertThatThrownBy { insertMoment(user, null, null) }.describedAs("neither").isInstanceOf(DataIntegrityViolationException::class.java)
        assertThatThrownBy { insertMoment(user, "SWIMMING", null) }.describedAs("not a fixed category").isInstanceOf(DataIntegrityViolationException::class.java)
        assertThat(ownerCount("energy_moment", user)).isEqualTo(2)
    }

    @Test
    fun `V51 refuses a moment on another person's category, minutes outside 1 to 600, a bad icon, a long name and a level outside 1 to 5`() {
        val user = newUser()
        val other = newUser()
        val foreignCategory = insertCategory(other, "Geheim")

        assertThatThrownBy { insertMoment(user, null, foreignCategory) }.describedAs("the key is (user_id, id)").isInstanceOf(DataIntegrityViolationException::class.java)
        for (bad in listOf(0, 601)) {
            assertThatThrownBy { insertMoment(user, "NAP", null, bad) }.describedAs("minutes $bad").isInstanceOf(DataIntegrityViolationException::class.java)
        }
        assertThat(insertMoment(user, "NAP", null, 1) + insertMoment(user, "NAP", null, 600)).isEqualTo(2)
        assertThatThrownBy { insertCategory(user, "Boot", icon = "SHIP") }.describedAs("icon").isInstanceOf(DataIntegrityViolationException::class.java)
        assertThatThrownBy { insertCategory(user, "") }.describedAs("empty name").isInstanceOf(DataIntegrityViolationException::class.java)
        assertThatThrownBy { insertCategory(user, "a".repeat(25)) }.describedAs("25 characters").isInstanceOf(DataIntegrityViolationException::class.java)
        assertThat(insertCategory(user, "a".repeat(24))).isPositive()
        for (level in listOf(0, 6)) {
            assertThatThrownBy {
                db.owner.update("INSERT INTO fatigue_check (user_id, calendar_date, level, answered_at, updated_at) VALUES (?, '2026-12-07', ?, now(), now())", user.value, level)
            }.describedAs("level $level").isInstanceOf(DataIntegrityViolationException::class.java)
        }
        assertThat(ownerCount("fatigue_check", user)).isZero()
    }

    @Test
    fun `V51 names are unique per person among active categories, case-insensitively, and an archived one frees its name`() {
        val user = newUser()
        val other = newUser()
        insertCategory(user, "Wandelen")

        assertThatThrownBy { insertCategory(user, "WANDELEN") }.isInstanceOf(DataIntegrityViolationException::class.java)
        assertThat(insertCategory(other, "Wandelen")).describedAs("another person may use the name").isPositive()
        insertCategory(user, "Archief", archived = true)
        assertThat(insertCategory(user, "archief")).describedAs("an archived name is free").isPositive()
        assertThat(insertCategory(user, "ARCHIEF", archived = true)).describedAs("archived ones may repeat").isPositive()
    }

    // ------------------------------------------------------------------------------------------------ the wipe and isolation

    @Test
    fun `the wipe deletes this person's moments before their categories, the checks and the settings, and nothing of another person`() {
        val other = newUser()
        settings.acceptConsent(testUser(), "energie-1", t1)
        val own = categories.insert(testUser(), "Wandelen", CategoryIcon.WALK, t1)
        moments.upsert(testUser(), EnergyMoment(UUID.randomUUID(), null, own.id, t1, day, null), t1)
        checks.upsert(testUser(), FatigueCheck(day, 3, null, t1))
        val otherCategory = insertCategory(other, "Blijft")
        insertMoment(other, null, otherCategory)
        db.owner.update("INSERT INTO fatigue_check (user_id, calendar_date, level, answered_at, updated_at) VALUES (?, '2026-12-07', 2, now(), now())", other.value)

        wipe.deleteAll(testUser())

        for (table in listOf("energy_moment", "energy_category", "fatigue_check", "energy_settings")) assertThat(ownCount(table)).describedAs(table).isZero()
        assertThat(listOf("energy_moment", "energy_category", "fatigue_check").map { ownerCount(it, other) }).containsExactly(1, 1, 1)
    }

    @Test
    fun `another person's rows are invisible to this person's scope`() {
        val other = newUser()
        val otherCategory = insertCategory(other, "Geheim")
        val otherMoment = UUID.randomUUID()
        db.owner.update(
            "INSERT INTO energy_moment (user_id, id, local_date, at, category, created_at, updated_at) VALUES (?, ?, '2026-12-07', now(), 'REST', now(), now())",
            other.value, otherMoment,
        )

        assertThat(categories.find(other, otherCategory)).isNull()
        assertThat(categories.listActive(other)).isEmpty()
        assertThat(categories.usedByMoments(other, otherCategory)).isFalse()
        assertThat(moments.find(other, otherMoment)).isNull()
        moments.delete(other, otherMoment)
        checks.delete(other, day)
        assertThat(ownerCount("energy_moment", other)).describedAs("a delete as another person removes nothing").isEqualTo(1)
        // Last: a refused write aborts the test's transaction.
        assertThatThrownBy { categories.insert(other, "Nee", CategoryIcon.STAR, t1) }.describedAs("the policy refuses a row for another user").isInstanceOf(DataAccessException::class.java)
    }

    private companion object {
        val counter = AtomicInteger()
    }
}
