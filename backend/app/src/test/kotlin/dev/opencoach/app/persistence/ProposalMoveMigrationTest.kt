package dev.opencoach.app.persistence

import dev.opencoach.app.config.UserScopeConfiguration
import dev.opencoach.app.scope.UserScope
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.core.model.UserId
import dev.opencoach.core.plan.PlanWorkout
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.ProposalChange
import dev.opencoach.core.planner.AdjustTriggers
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest
import org.springframework.context.annotation.Import
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.sql.DriverManager
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * V42 (ADR 0021 R44.1) on a real Postgres: a proposal date needs the USER trigger, and accepting a move (R44.5) locks the OPEN proposals
 * of BOTH days in one id-ordered statement before anything is resolved, so two accepts that touch a common day queue instead of deadlocking.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(PostgresTestContainer::class, UserScopeConfiguration::class, JdbcWeekPlanRepository::class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class ProposalMoveMigrationTest @Autowired constructor(
    private val plans: JdbcWeekPlanRepository,
    private val postgres: TestDatabase,
) {
    private val now = Instant.parse("2026-12-03T09:00:00Z")
    private val monday = LocalDate.parse("2026-11-30")
    private var user = 0L
    private var plan = 0L

    @BeforeEach
    fun setUp() {
        clean()
        user = checkNotNull(
            postgres.owner.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('move-a', 'h', 'USER', now()) " +
                    "ON CONFLICT (username) DO UPDATE SET username = EXCLUDED.username RETURNING id",
                Long::class.java,
            ),
        )
        plan = checkNotNull(
            postgres.owner.queryForObject(
                "INSERT INTO week_plan (user_id, week_start, status, source, focus, mealie_sync, created_at, updated_at, accepted_at) " +
                    "VALUES (?, '2026-11-30', 'ACCEPTED', 'MODEL', 'f', 'NONE', now(), now(), now()) RETURNING id",
                Long::class.java, user,
            ),
        )
    }

    @AfterEach
    fun clean() {
        listOf("coach_proposal", "planned_workout", "week_plan").forEach { postgres.owner.update("DELETE FROM $it") }
    }

    private fun workout(id: Long, date: String) = postgres.owner.update(
        "INSERT INTO planned_workout (user_id, id, plan_id, plan_date, kind, title, intensity, start_time, minutes, why) " +
            "VALUES (?, ?, ?, ?::date, 'RUN', 'run', 'NORMAL', '18:00', 45, 'w')",
        user, id, plan, date,
    )

    private fun proposal(id: Long, workoutId: Long, trigger: String, date: String? = null) = postgres.owner.update(
        "INSERT INTO coach_proposal (user_id, id, plan_id, workout_id, trigger_id, status, source, change_date, why, created_at) " +
            "VALUES (?, ?, ?, ?, ?, 'OPEN', 'FALLBACK', ?::date, '', now())",
        user, id, plan, workoutId, trigger, date,
    )

    private fun status(id: Long): String = checkNotNull(postgres.owner.queryForObject("SELECT status FROM coach_proposal WHERE id = ?", String::class.java, id))

    @Test
    fun `a change date needs the USER trigger`() {
        workout(1, "2026-12-01")
        proposal(1, 1, "USER", "2026-12-03")
        postgres.owner.update("UPDATE coach_proposal SET status = 'DISMISSED' WHERE id = 1")
        for (trigger in listOf("T1", "T2", "T3", "T4", "CHAT")) {
            assertThatThrownBy { proposal(2, 1, trigger, "2026-12-03") }.describedAs(trigger).isInstanceOf(DataIntegrityViolationException::class.java)
        }
        proposal(3, 1, "T3") // no date: fine for the triggers
        assertThatThrownBy { proposal(4, 1, "NOPE") }.isInstanceOf(DataIntegrityViolationException::class.java)
    }

    @Test
    fun `a stored move reads back with its date and nothing else`() {
        workout(1, "2026-12-01")
        proposal(1, 1, "USER", "2026-12-03")
        UserScope.run(user) {
            val p = plans.proposal(UserId(user), 1)!!
            assertThat(p.trigger).isEqualTo(dev.opencoach.core.plan.ProposalTrigger.USER)
            assertThat(p.change).isEqualTo(ProposalChange(date = LocalDate.parse("2026-12-03")))
        }
    }

    private fun movedWorkout(id: Long, to: String) = AdjustTriggers.apply(
        PlanWorkout(id = id, date = LocalDate.parse("2026-12-01"), kind = PlannedKind.RUN, title = "run", intensity = Intensity.NORMAL, start = java.time.LocalTime.of(18, 0), minutes = 45, why = "w"),
        ProposalChange(date = LocalDate.parse(to)),
    )

    /**
     * Item 10 moves from 12-01 to 12-05; [neighbour] (id 1) has an OPEN proposal on the day [lockedDay] and another connection holds that row's lock.
     * The accept has to queue on it BEFORE it resolves its own proposal (11): proposal 11 stays free while it waits. Without the lock on that day
     * the accept resolves 11 first and blocks only later, holding it.
     */
    private fun acceptWaitsBeforeItTouchesItsOwnProposal(lockedDay: String) {
        workout(10, "2026-12-01")
        workout(1, lockedDay)
        proposal(1, 1, "T1")
        proposal(11, 10, "USER", "2026-12-05")
        val holder = DriverManager.getConnection(postgres.url, postgres.user, postgres.secret)
        val pool = Executors.newSingleThreadExecutor()
        try {
            holder.autoCommit = false
            holder.createStatement().use { it.execute("SELECT id FROM coach_proposal WHERE id = 1 FOR UPDATE") }

            val accepted = pool.submit<Boolean> {
                UserScope.run(user) { plans.acceptProposal(UserId(user), 11, movedWorkout(10, "2026-12-05"), now) }
            }
            assertThatThrownBy { accepted.get(1500, TimeUnit.MILLISECONDS) }.isInstanceOf(TimeoutException::class.java)
            // Still waiting: its own proposal is untouched and not locked (NOWAIT fails when another transaction holds the row).
            postgres.owner.query("SELECT id FROM coach_proposal WHERE id = 11 FOR UPDATE NOWAIT") { rs, _ -> rs.getLong(1) }

            holder.commit()
            assertThat(accepted.get(10, TimeUnit.SECONDS)).isTrue()
        } finally {
            holder.rollback()
            holder.close()
            pool.shutdownNow()
        }
        assertThat(status(11)).isEqualTo("ACCEPTED")
        assertThat(status(1)).describedAs("the neighbour on the touched day").isEqualTo("EXPIRED")
        assertThat(postgres.owner.queryForObject("SELECT plan_date::text FROM planned_workout WHERE id = 10", String::class.java)).isEqualTo("2026-12-05")
        assertThat(postgres.owner.queryForObject("SELECT status FROM planned_workout WHERE id = 10", String::class.java)).isEqualTo("MOVED")
    }

    @Test
    fun `accepting a move waits for the open proposals of the new day before it resolves its own`() = acceptWaitsBeforeItTouchesItsOwnProposal("2026-12-05")

    @Test
    fun `accepting a move waits for the open proposals of the old day before it resolves its own`() = acceptWaitsBeforeItTouchesItsOwnProposal("2026-12-01")

    @Test
    fun `two moves onto one day cannot both be accepted`() {
        workout(10, "2026-12-01")
        workout(20, "2026-12-02")
        proposal(11, 10, "USER", "2026-12-05")
        proposal(21, 20, "USER", "2026-12-05")

        UserScope.run(user) {
            assertThat(plans.acceptProposal(UserId(user), 11, movedWorkout(10, "2026-12-05"), now)).isTrue()
            // The second card was made against the old week: it is EXPIRED, so accepting it finds nothing open.
            assertThat(plans.acceptProposal(UserId(user), 21, movedWorkout(20, "2026-12-05"), now)).isFalse()
        }

        assertThat(listOf(11L, 21L).map { status(it) }).containsExactly("ACCEPTED", "EXPIRED")
    }

    @Test
    fun `accepting a move expires the open proposals of both days and leaves other days alone`() {
        workout(10, "2026-12-01")
        workout(1, "2026-12-01")
        workout(2, "2026-12-05")
        workout(3, "2026-12-02")
        proposal(1, 1, "T1")
        proposal(2, 2, "T1")
        proposal(3, 3, "T1")
        proposal(11, 10, "USER", "2026-12-05")

        UserScope.run(user) {
            assertThat(plans.acceptProposal(UserId(user), 11, movedWorkout(10, "2026-12-05"), now)).isTrue()
        }

        assertThat(listOf(1L, 2L, 3L, 11L).map { status(it) }).containsExactly("EXPIRED", "EXPIRED", "OPEN", "ACCEPTED")
    }
}
