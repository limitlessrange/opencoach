package dev.opencoach.app.persistence

import dev.opencoach.app.support.PersistenceTest
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.support.testUser
import dev.opencoach.core.energy.AnsweredQuestion
import dev.opencoach.core.energy.CategoryIcon
import dev.opencoach.core.energy.EnergyMoment
import dev.opencoach.core.energy.FatigueCheck
import dev.opencoach.core.energy.FixedCategory
import dev.opencoach.core.energy.NewQuestion
import dev.opencoach.core.energy.QuestionKind
import dev.opencoach.core.energy.QuestionStatus
import dev.opencoach.core.energy.StoredQuestion
import dev.opencoach.core.journal.port.ClosedSpan
import dev.opencoach.core.model.UserId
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
    JdbcEnergySettingsRepository::class, JdbcEnergyQuestionRepository::class, JdbcClosedQuestionQueries::class,
)
class JdbcEnergyLogRepositoriesTest @Autowired constructor(
    private val categories: JdbcEnergyCategoryRepository,
    private val moments: JdbcEnergyMomentRepository,
    private val checks: JdbcFatigueCheckRepository,
    private val settings: JdbcEnergySettingsRepository,
    private val questions: JdbcEnergyQuestionRepository,
    private val closed: JdbcClosedQuestionQueries,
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
        questions.insert(testUser(), UUID.randomUUID(), newQuestion(), t1)
        insertQuestion(other)
        val otherCategory = insertCategory(other, "Blijft")
        insertMoment(other, null, otherCategory)
        db.owner.update("INSERT INTO fatigue_check (user_id, calendar_date, level, answered_at, updated_at) VALUES (?, '2026-12-07', 2, now(), now())", other.value)
        for (person in listOf(testUser(), other)) {
            db.owner.update("INSERT INTO energy_exercise (user_id, offered_on, part, number, state, updated_at) VALUES (?, '2026-12-07', 'BODY', 1, 'OFFERED', now())", person.value)
        }

        wipe.deleteAll(testUser())

        for (table in listOf("energy_moment", "energy_category", "fatigue_check", "energy_settings", "energy_question", "energy_exercise")) assertThat(ownCount(table)).describedAs(table).isZero()
        assertThat(listOf("energy_moment", "energy_category", "fatigue_check", "energy_question", "energy_exercise").map { ownerCount(it, other) }).containsExactly(1, 1, 1, 1, 1)
    }

    // ------------------------------------------------------------------------------------------------ the questions of V73

    private fun insertQuestion(
        user: UserId, kind: String = "NAP", start: String = "2026-12-07T13:00:00Z", end: String = "2026-12-07T13:40:00Z", before: Int? = null, after: Int? = null, status: String = "OPEN",
    ) = db.owner.update(
        "INSERT INTO energy_question (user_id, id, local_date, kind, start_at, end_at, before_level, after_level, status, shown_at, updated_at) VALUES (?, ?, '2026-12-07', ?, ?::timestamptz, ?::timestamptz, ?, ?, ?, now(), now())",
        user.value, UUID.randomUUID(), kind, start, end, before, after, status,
    )

    private fun newQuestion(kind: QuestionKind = QuestionKind.DOWN, hour: Int = 13) = NewQuestion(
        day, kind, Instant.parse("2026-12-07T$hour:00:00Z"), Instant.parse("2026-12-07T$hour:45:00Z"), 52.takeIf { kind == QuestionKind.DOWN }, 43.takeIf { kind == QuestionKind.DOWN },
    )

    @Test
    fun `a question round trips, and the same kind and start is stored once`() {
        val first = UUID.randomUUID()
        val nap = UUID.randomUUID()
        questions.insert(testUser(), nap, newQuestion(QuestionKind.NAP, 15), t1)
        questions.insert(testUser(), first, newQuestion(), t1)
        questions.insert(testUser(), UUID.randomUUID(), newQuestion(), t2)

        val stored = questions.questionsOn(testUser(), day)
        assertThat(stored).containsExactly(
            StoredQuestion(first, day, QuestionKind.DOWN, Instant.parse("2026-12-07T13:00:00Z"), Instant.parse("2026-12-07T13:45:00Z"), 52, 43, QuestionStatus.OPEN),
            StoredQuestion(nap, day, QuestionKind.NAP, Instant.parse("2026-12-07T15:00:00Z"), Instant.parse("2026-12-07T15:45:00Z"), null, null, QuestionStatus.OPEN),
        )
        assertThat(questions.questionsOn(testUser(), day.minusDays(1))).isEmpty()

        questions.setStatus(testUser(), first, QuestionStatus.NOTHING, t2, t2)
        assertThat(questions.find(testUser(), first)).isEqualTo(AnsweredQuestion(stored.first().copy(status = QuestionStatus.NOTHING), t2))
        questions.setStatus(testUser(), first, QuestionStatus.OPEN, null, t2)
        assertThat(questions.find(testUser(), first)).isEqualTo(AnsweredQuestion(stored.first(), null))
        assertThat(questions.find(testUser(), UUID.randomUUID())).isNull()
    }

    @Test
    fun `the diary sees the times of the closed questions of the dates it asks for`() {
        val ids = listOf(13, 15, 17).map { hour -> UUID.randomUUID().also { questions.insert(testUser(), it, newQuestion(QuestionKind.NAP, hour), t1) } }
        questions.setStatus(testUser(), ids[0], QuestionStatus.ANSWERED, null, t1)
        questions.setStatus(testUser(), ids[1], QuestionStatus.NOTHING, t1, t1)

        assertThat(closed.closedSpans(testUser(), day.minusDays(2), day)).containsExactly(
            ClosedSpan(Instant.parse("2026-12-07T13:00:00Z"), Instant.parse("2026-12-07T13:45:00Z")),
            ClosedSpan(Instant.parse("2026-12-07T15:00:00Z"), Instant.parse("2026-12-07T15:45:00Z")),
        )
        assertThat(closed.closedSpans(testUser(), day.minusDays(2), day.minusDays(1))).isEmpty()
    }

    @Test
    fun `a moment keeps the question it answers, also one that is not stored`() {
        val question = UUID.randomUUID()
        val moment = fixedMoment().copy(question = question)
        moments.upsert(testUser(), moment, t1)

        assertThat(moments.find(testUser(), moment.id)).isEqualTo(moment)
        assertThat(moments.namesQuestion(testUser(), question)).isTrue()
        assertThat(moments.namesQuestion(testUser(), UUID.randomUUID())).isFalse()
        moments.upsert(testUser(), moment.copy(question = null), t1)
        assertThat(moments.namesQuestion(testUser(), question)).isFalse()
    }

    @Test
    fun `V73 refuses levels on another kind, a missing level, an end before the start, an unknown kind or status and the same start twice`() {
        val user = newUser()
        assertThat(insertQuestion(user, "DOWN", before = 52, after = 43)).isEqualTo(1)
        assertThat(insertQuestion(user, "NAP")).isEqualTo(1)

        for ((why, insert) in listOf<Pair<String, () -> Unit>>(
            "levels on a nap" to { insertQuestion(user, "REST", before = 52, after = 43) },
            "one level on a nap" to { insertQuestion(user, "REST", after = 43) },
            "no levels on a rise" to { insertQuestion(user, "UP") },
            "one level on a rise" to { insertQuestion(user, "UP", before = 43) },
            "end is start" to { insertQuestion(user, "REST", end = "2026-12-07T13:00:00Z") },
            "unknown kind" to { insertQuestion(user, "WALK") },
            "unknown status" to { insertQuestion(user, "REST", status = "SHOWN") },
            "the same kind and start" to { insertQuestion(user, "NAP", end = "2026-12-07T14:40:00Z") },
        )) {
            assertThatThrownBy { insert() }.describedAs(why).isInstanceOf(DataIntegrityViolationException::class.java)
        }
        assertThat(ownerCount("energy_question", user)).isEqualTo(2)
    }

    @Test
    fun `another person's questions are invisible and cannot be changed`() {
        val other = newUser()
        insertQuestion(other, status = "ANSWERED")
        val id = checkNotNull(db.owner.queryForObject("SELECT id FROM energy_question WHERE user_id = ?", UUID::class.java, other.value))

        assertThat(questions.questionsOn(other, day)).isEmpty()
        assertThat(questions.find(other, id)).isNull()
        assertThat(questions.find(testUser(), id)).isNull()
        assertThat(closed.closedSpans(other, day, day)).isEmpty()
        questions.setStatus(other, id, QuestionStatus.OPEN, null, t2)
        questions.setStatus(testUser(), id, QuestionStatus.OPEN, null, t2)
        assertThat(db.owner.queryForObject("SELECT status FROM energy_question WHERE user_id = ?", String::class.java, other.value)).isEqualTo("ANSWERED")
        // Last: a refused write aborts the test's transaction.
        assertThatThrownBy { questions.insert(other, UUID.randomUUID(), newQuestion(), t1) }.isInstanceOf(DataAccessException::class.java)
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
