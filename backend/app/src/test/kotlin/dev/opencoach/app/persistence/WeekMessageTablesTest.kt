package dev.opencoach.app.persistence

import dev.opencoach.app.config.UserScopeConfiguration
import dev.opencoach.app.scope.UserScope
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.core.model.UserId
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.MealSlot
import dev.opencoach.core.plan.MealieSync
import dev.opencoach.core.plan.PlanContent
import dev.opencoach.core.plan.PlanMeal
import dev.opencoach.core.plan.PlanSource
import dev.opencoach.core.plan.PlanStatus
import dev.opencoach.core.plan.PlanWorkout
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.plan.Proposal
import dev.opencoach.core.plan.ProposalChange
import dev.opencoach.core.plan.ProposalStatus
import dev.opencoach.core.plan.ProposalTrigger
import dev.opencoach.core.plan.WorkoutStatus
import dev.opencoach.core.planner.port.ProposalAnswer
import dev.opencoach.core.planner.port.ProposalAnswer.SKIPPED
import dev.opencoach.core.planner.port.ProposalAnswer.TAKEN
import dev.opencoach.core.planner.port.ReopenResult
import dev.opencoach.core.planner.port.WeekMessageKind
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest
import org.springframework.context.annotation.Import
import org.springframework.dao.DataAccessException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DataSourceTransactionManager
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * ADR 0051 step 2 on a real Postgres: the rows of `week_message` (V71) under row-level security, the undo of H25 with each of its refusals, and the undo
 * against every write that may happen at the same moment. In the races the first caller keeps its transaction open until the second one really waits for a
 * lock, so both orders are played for certain and not by chance. Rows are looked at over the owner connection.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(PostgresTestContainer::class, UserScopeConfiguration::class, JdbcWeekPlanRepository::class, JdbcWeekMessageRepository::class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class WeekMessageTablesTest @Autowired constructor(
    private val jdbc: JdbcTemplate,
    private val plans: JdbcWeekPlanRepository,
    private val rows: JdbcWeekMessageRepository,
    private val manager: PlatformTransactionManager,
    private val postgres: TestDatabase,
) {
    private val week = LocalDate.parse("2026-11-30")
    private val made = Instant.parse("2026-11-29T18:00:05Z")
    private val answered = Instant.parse("2026-11-29T19:00:00Z")
    private val undone = Instant.parse("2026-11-29T19:01:00Z")
    private val dayStart = Instant.parse("2026-11-29T00:00:00Z")
    private val dayEnd = Instant.parse("2026-11-30T00:00:00Z")
    private var a = 0L
    private var b = 0L

    private fun user(name: String): Long = checkNotNull(
        postgres.owner.queryForObject(
            "INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, 'h', 'USER', now()) " +
                "ON CONFLICT (username) DO UPDATE SET username = EXCLUDED.username RETURNING id",
            Long::class.java, name,
        ),
    )

    @BeforeEach
    fun setUp() {
        clean()
        a = user("message-a")
        b = user("message-b")
    }

    @AfterEach
    fun clean() {
        listOf("coach_proposal", "planned_meal", "planned_workout", "week_message", "week_plan").forEach { postgres.owner.update("DELETE FROM $it") }
    }

    private fun <T> asA(block: (UserId) -> T): T = UserScope.run(a) { block(UserId(a)) }

    private fun workout(date: LocalDate, fixed: Boolean = false) =
        PlanWorkout(date = date, kind = PlannedKind.RUN, title = "Loop", intensity = Intensity.NORMAL, start = LocalTime.of(18, 0), minutes = 45, why = "omdat", fixed = fixed)

    private val content = PlanContent(
        PlanSource.MODEL, null, "Rustige week", listOf(workout(week.plusDays(1)), workout(week.plusDays(3), fixed = true)),
        listOf(PlanMeal(date = week, slot = MealSlot.DINNER, recipeId = "r1", recipeName = "Linzensoep", kcalPerServing = 420.0, servings = 2)),
    )

    /** The proposal of the Sunday job as A finds it: a DRAFT with its row. */
    private fun proposal(user: Long = a, weekStart: LocalDate = week): Long = UserScope.run(user) {
        val id = checkNotNull(plans.createGenerating(UserId(user), weekStart, made.minusSeconds(5)))
        assertThat(rows.save(UserId(user), weekStart, WeekMessageKind.PROPOSAL, id, made.minusSeconds(5))).isTrue()
        assertThat(plans.complete(UserId(user), id, content, made)).isTrue()
        rows.made(UserId(user), id, made)
        id
    }

    private fun taken(): Long = proposal().also { id -> asA { checkNotNull(plans.accept(it, id, answered)) } }

    private fun reopen(id: Long, answer: ProposalAnswer = TAKEN, at: Instant = undone): ReopenResult = asA { plans.reopen(it, id, answer, dayStart, dayEnd, at) }

    private fun firstWorkout(planId: Long): Long = asA { u -> plans.workouts(u, planId).minBy { it.date }.id }

    private fun openChange(planId: Long, workoutId: Long): Long = asA { u ->
        checkNotNull(
            plans.insertProposal(
                u, Proposal(0, planId, workoutId, ProposalTrigger.T1, ProposalStatus.OPEN, PlanSource.FALLBACK, ProposalChange(intensity = Intensity.EASY), "why", answered),
            ),
        )
    }

    private fun status(planId: Long): String = checkNotNull(postgres.owner.queryForObject("SELECT status FROM week_plan WHERE id = ?", String::class.java, planId))

    /** Everything A has, byte for byte: a refusal may change none of it. */
    private fun everything(): List<String> = listOf("week_plan", "planned_workout", "planned_meal", "coach_proposal", "week_message").flatMap { table ->
        postgres.owner.queryForList("SELECT '$table ' || to_jsonb(t)::text FROM $table t ORDER BY 1", String::class.java).filterNotNull()
    }

    // ------------------------------------------------------------------------------------------ the rows

    @Test
    fun `a row is read back with its plan as it is now, by week, by plan and by range`() {
        val id = proposal()

        val row = checkNotNull(asA { rows.find(it, week) })

        assertThat(row.kind).isEqualTo(WeekMessageKind.PROPOSAL)
        assertThat(row.madeAt).isEqualTo(made)
        assertThat(row.tappedAt).isNull()
        assertThat(checkNotNull(row.plan)).matches { it.id == id && it.status == PlanStatus.DRAFT && it.source == PlanSource.MODEL && it.updatedAt == made }
        assertThat(asA { rows.ofPlan(it, id) }).isEqualTo(row)
        assertThat(asA { rows.ofPlan(it, id + 1000) }).isNull()
        assertThat(asA { rows.find(it, week.plusDays(7)) }).isNull()

        asA { plans.discardDraft(it, id, answered) }
        assertThat(asA { rows.find(it, week) }?.plan).describedAs("the plan as it is now").matches { it?.status == PlanStatus.DISCARDED && it.updatedAt == answered }
        asA { u -> for (back in 1L..4L) assertThat(rows.save(u, week.minusWeeks(back), WeekMessageKind.EMPTY, null, made)).isTrue() }
        assertThat(asA { rows.inRange(it, week.minusWeeks(3), week.minusWeeks(1)) }.map { it.weekStart })
            .containsExactly(week.minusWeeks(3), week.minusWeeks(2), week.minusWeeks(1))
    }

    @Test
    fun `a row that does not count is written over, one that counts is not`() {
        val gone = asA { u ->
            val id = checkNotNull(plans.createGenerating(u, week, made))
            assertThat(rows.save(u, week, WeekMessageKind.PROPOSAL, id, made)).isTrue()
            rows.tapped(u, id, made)
            plans.fail(u, id, made)
            id
        }
        assertThat(asA { rows.find(it, week) }?.plan?.source).describedAs("it never was a draft").isNull()

        val id = asA { u ->
            val next = checkNotNull(plans.createGenerating(u, week, answered))
            assertThat(rows.save(u, week, WeekMessageKind.PROPOSAL, next, answered)).describedAs("over a failed run").isTrue()
            next
        }
        assertThat(asA { rows.find(it, week) }).matches { it?.plan?.id == id && it.madeAt == answered && it.tappedAt == null }
        assertThat(asA { rows.ofPlan(it, gone) }).isNull()

        asA { plans.complete(it, id, content, answered) }
        for (kind in listOf(WeekMessageKind.EMPTY, WeekMessageKind.FIXED)) assertThat(asA { rows.save(it, week, kind, null, undone) }).describedAs("$kind over a proposal").isFalse()
        assertThat(asA { rows.find(it, week) }?.plan?.id).isEqualTo(id)
        asA { rows.save(it, week.plusDays(7), WeekMessageKind.EMPTY, null, made) }
        assertThat(asA { rows.save(it, week.plusDays(7), WeekMessageKind.FIXED, null, undone) }).describedAs("an empty message counts").isFalse()
    }

    @Test
    fun `count takes the kind, the weeks before this one and only rows made after the answer`() {
        asA { u ->
            rows.save(u, week.minusWeeks(4), WeekMessageKind.EMPTY, null, made.minusSeconds(4 * 604_800))
            rows.save(u, week.minusWeeks(3), WeekMessageKind.EMPTY, null, made.minusSeconds(3 * 604_800))
            rows.save(u, week.minusWeeks(2), WeekMessageKind.FIXED, null, made.minusSeconds(2 * 604_800))
            rows.save(u, week.minusWeeks(1), WeekMessageKind.EMPTY, null, made.minusSeconds(604_800))
            rows.save(u, week, WeekMessageKind.EMPTY, null, made)
        }

        assertThat(asA { rows.count(it, WeekMessageKind.EMPTY, week, Instant.EPOCH) }).isEqualTo(3)
        assertThat(asA { rows.count(it, WeekMessageKind.EMPTY, week, made.minusSeconds(4 * 604_800)) }).describedAs("strictly after the answer").isEqualTo(2)
        assertThat(asA { rows.count(it, WeekMessageKind.FIXED, week, Instant.EPOCH) }).isEqualTo(1)
    }

    @Test
    fun `the first look is stamped and a second one keeps it`() {
        val id = proposal()

        asA { rows.tapped(it, id, answered) }
        asA { rows.tapped(it, id, undone) }

        assertThat(asA { rows.find(it, week) }?.tappedAt).isEqualTo(answered)
    }

    @Test
    fun `without a scope and from another person's scope no message is seen or written`() {
        val id = proposal()
        val before = everything()

        assertThat(jdbc.queryForObject("SELECT count(*) FROM week_message", Long::class.java)).describedAs("no scope").isZero()
        assertThat(jdbc.update("DELETE FROM week_message")).describedAs("no scope").isZero()
        UserScope.run(b) {
            assertThat(rows.find(UserId(a), week)).isNull()
            assertThat(rows.ofPlan(UserId(a), id)).isNull()
            assertThat(rows.ofPlan(UserId(b), id)).isNull()
            assertThat(rows.inRange(UserId(a), week, week)).isEmpty()
            rows.tapped(UserId(a), id, answered)
            rows.made(UserId(a), id, answered)
            assertThat(plans.reopen(UserId(b), id, TAKEN, dayStart, dayEnd, undone)).isEqualTo(ReopenResult.NOT_FOUND)
            assertThat(plans.reopen(UserId(a), id, TAKEN, dayStart, dayEnd, undone)).isEqualTo(ReopenResult.NOT_FOUND)
            assertThat(plans.markMealsPending(UserId(a), id)).isFalse()
            assertThatThrownBy { rows.save(UserId(a), week.plusDays(7), WeekMessageKind.EMPTY, null, made) }.isInstanceOf(DataAccessException::class.java)
        }
        assertThat(everything()).isEqualTo(before)
    }

    // ------------------------------------------------------------------------------------------ the undo (H25)

    @Test
    fun `an undo of a taken plan makes it the open proposal again and closes what the coach had proposed on it`() {
        val id = taken()
        val change = openChange(id, firstWorkout(id))

        assertThat(reopen(id)).isEqualTo(ReopenResult.REOPENED)

        val plan = checkNotNull(asA { plans.plan(it, id) })
        assertThat(plan).matches { it.status == PlanStatus.DRAFT && it.acceptedAt == null && it.mealieSync == MealieSync.NONE && it.updatedAt == undone && it.source == PlanSource.MODEL }
        assertThat(asA { plans.proposal(it, change) }?.status).isEqualTo(ProposalStatus.EXPIRED)
        assertThat(asA { rows.find(it, week) }?.tappedAt).describedAs("an undone answer is not ignored").isEqualTo(undone)
        assertThat(asA { plans.workouts(it, id) }).hasSize(2)
        val after = everything()
        for (line in ProposalAnswer.entries) assertThat(reopen(id, line, undone.plusSeconds(60))).describedAs("a double tap on $line").isEqualTo(ReopenResult.ALREADY_OPEN)
        assertThat(everything()).isEqualTo(after)
        assertThat(asA { plans.accept(it, id, undone.plusSeconds(120)) }).describedAs("it can be taken again").isNotNull()
    }

    @Test
    fun `an undo of Niet deze week works beside a failed plan, which goes, so the week shows the reopened one`() {
        val id = proposal()
        asA { plans.discardDraft(it, id, answered) }
        val failed = asA { u -> checkNotNull(plans.createGenerating(u, week, answered)).also { plans.fail(u, it, answered) } }

        assertThat(reopen(id, SKIPPED)).isEqualTo(ReopenResult.REOPENED)

        assertThat(asA { plans.plansOfWeek(it, week) }.map { it.id }).containsExactly(id)
        assertThat(status(failed)).isEqualTo("DISCARDED")
        assertThat(status(id)).isEqualTo("DRAFT")
    }

    @Test
    fun `an undo keeps an earlier look and is over at midnight, before the day too`() {
        val id = taken()
        asA { rows.tapped(it, id, answered.minusSeconds(30)) }
        val before = everything()

        assertThat(asA { plans.reopen(it, id, TAKEN, dayEnd, dayEnd.plusSeconds(86_400), dayEnd.plusSeconds(1)) }).describedAs("the day after").isEqualTo(ReopenResult.UNDO_OVER)
        assertThat(asA { plans.reopen(it, id, TAKEN, dayStart, answered, undone) }).describedAs("an answer at the end of the range is not in it").isEqualTo(ReopenResult.UNDO_OVER)
        assertThat(everything()).isEqualTo(before)

        assertThat(asA { plans.reopen(it, id, TAKEN, answered, dayEnd, undone) }).describedAs("the first moment of the range is").isEqualTo(ReopenResult.REOPENED)
        assertThat(asA { rows.find(it, week) }?.tappedAt).isEqualTo(answered.minusSeconds(30))
    }

    @Test
    fun `an undo is refused for a plan that is archived, failed or not there, and changes nothing`() {
        val archived = taken()
        val own = asA { u -> checkNotNull(plans.createGenerating(u, week, answered)).also { plans.complete(u, it, content, answered) } }
        asA { checkNotNull(plans.accept(it, own, answered)) }
        val failed = asA { u -> checkNotNull(plans.createGenerating(u, week.plusDays(7), answered)).also { plans.fail(u, it, answered) } }
        val before = everything()

        for (line in ProposalAnswer.entries) {
            assertThat(reopen(archived, line)).isEqualTo(ReopenResult.UNDO_OVER)
            assertThat(reopen(failed, line)).isEqualTo(ReopenResult.UNDO_OVER)
            assertThat(reopen(987_654, line)).isEqualTo(ReopenResult.NOT_FOUND)
        }
        assertThat(everything()).isEqualTo(before)
    }

    @Test
    fun `an old line never takes back the newer answer, whatever else holds for the plan, and changes nothing`() {
        val id = proposal()
        asA { plans.discardDraft(it, id, answered) }
        assertThat(reopen(id, SKIPPED)).isEqualTo(ReopenResult.REOPENED)
        asA { u ->
            checkNotNull(plans.accept(u, id, undone))
            plans.saveMeal(u, plans.meals(u, id).single().copy(mealieEntryId = "entry-1", mealieStatus = MealieSync.DONE))
            plans.setMealieSync(u, id, MealieSync.DONE)
        }
        openChange(id, firstWorkout(id))
        val taken = everything()
        assertThat(reopen(id, SKIPPED)).describedAs("'Toch bekijken' on a taken plan").isEqualTo(ReopenResult.ANSWERED_AGAIN)
        assertThat(asA { plans.reopen(it, id, SKIPPED, dayEnd, dayEnd.plusSeconds(86_400), dayEnd.plusSeconds(1)) }).describedAs("judged before the day").isEqualTo(ReopenResult.ANSWERED_AGAIN)
        assertThat(everything()).isEqualTo(taken)

        asA { plans.setWorkoutStatus(it, firstWorkout(id), WorkoutStatus.DONE) }
        assertThat(reopen(id, SKIPPED)).describedAs("and before what happened to the plan").isEqualTo(ReopenResult.ANSWERED_AGAIN)
        asA { plans.discard(it, id, undone) }
        asA { checkNotNull(plans.createGenerating(it, week, undone)) }
        val skipped = everything()
        assertThat(reopen(id, TAKEN)).describedAs("'Toch niet' on a skipped plan, and before the other plan").isEqualTo(ReopenResult.ANSWERED_AGAIN)
        assertThat(everything()).isEqualTo(skipped)
    }

    @Test
    fun `an undo is refused while the week has another plan that is being made, open or accepted, and changes nothing`() {
        val id = proposal()
        asA { plans.discardDraft(it, id, answered) }
        val other = asA { checkNotNull(plans.createGenerating(it, week, answered)) }
        fun refused(what: String) {
            val before = everything()
            assertThat(reopen(id, SKIPPED)).describedAs(what).isEqualTo(ReopenResult.DRAFT_EXISTS)
            assertThat(everything()).describedAs(what).isEqualTo(before)
        }
        refused("GENERATING")
        asA { plans.complete(it, other, content, answered) }
        refused("DRAFT")
        asA { checkNotNull(plans.accept(it, other, answered)) }
        refused("ACCEPTED")
    }

    @Test
    fun `an undo is refused for everything that happened to the plan, a fixed session too, and changes nothing`() {
        val happenings = mapOf<String, (Long) -> Unit>(
            "a workout done" to { id -> asA { u -> plans.setWorkoutStatus(u, firstWorkout(id), WorkoutStatus.DONE) } },
            "a fixed session skipped" to { id -> asA { u -> plans.setWorkoutStatus(u, plans.workouts(u, id).single { it.fixed }.id, WorkoutStatus.SKIPPED) } },
            "a linked activity" to { id -> postgres.owner.update("UPDATE planned_workout SET activity_id = 4242 WHERE id = ?", firstWorkout(id)) },
            "a moved workout" to { id -> postgres.owner.update("UPDATE planned_workout SET moved = true WHERE id = ?", firstWorkout(id)) },
            "an accepted change" to { id ->
                val workoutId = firstWorkout(id)
                val change = openChange(id, workoutId)
                asA { u -> assertThat(plans.acceptProposal(u, change, checkNotNull(plans.workout(u, workoutId)).workout.copy(intensity = Intensity.EASY), answered)).isTrue() }
            },
        )
        for ((what, happen) in happenings) {
            clean()
            val id = taken()
            happen(id)
            openChange(id, asA { u -> plans.workouts(u, id).maxBy { it.date }.id }) // it would be closed by an undo: a refusal rolls that back
            val before = everything()

            assertThat(reopen(id)).describedAs(what).isEqualTo(ReopenResult.PLAN_IN_USE)
            assertThat(everything()).describedAs(what).isEqualTo(before)
        }
    }

    @Test
    fun `a discarded plan on which something happened stays discarded`() {
        val id = taken()
        asA { u -> plans.setWorkoutStatus(u, firstWorkout(id), WorkoutStatus.DONE) }
        asA { plans.discard(it, id, answered) }

        assertThat(reopen(id, SKIPPED)).isEqualTo(ReopenResult.PLAN_IN_USE)
        assertThat(status(id)).isEqualTo("DISCARDED")
    }

    // ------------------------------------------------------------------------------------------ the meals of a retry

    @Test
    fun `a retry marks only the meals that are not in Mealie yet, and never touches an entry id`() {
        val id = asA { u ->
            val next = checkNotNull(plans.createGenerating(u, week, made))
            plans.complete(u, next, content.copy(meals = (0L..3L).map { content.meals.single().copy(date = week.plusDays(it), recipeId = "r$it") }), made)
            checkNotNull(plans.accept(u, next, answered))
            next
        }
        val stored = mapOf("r0" to (null to MealieSync.FAILED), "r1" to ("entry-1" to MealieSync.DONE), "r2" to ("entry-2" to MealieSync.FAILED), "r3" to (null to MealieSync.NONE))
        asA { u -> for (m in plans.meals(u, id)) stored.getValue(m.recipeId).let { (entry, status) -> plans.saveMeal(u, m.copy(mealieEntryId = entry, mealieStatus = status)) } }

        assertThat(asA { plans.markMealsPending(it, id) }).isTrue()

        assertThat(asA { plans.meals(it, id) }.associate { it.recipeId to (it.mealieEntryId to it.mealieStatus) }).isEqualTo(
            mapOf("r0" to (null to MealieSync.PENDING), "r1" to ("entry-1" to MealieSync.DONE), "r2" to ("entry-2" to MealieSync.PENDING), "r3" to (null to MealieSync.PENDING)),
        )
        asA { u -> for (m in plans.meals(u, id)) plans.saveMeal(u, m.copy(mealieStatus = MealieSync.DONE)) }
        assertThat(asA { plans.markMealsPending(it, id) }).describedAs("all are in Mealie").isFalse()
    }

    @Test
    fun `a sync that is still writing does not touch a reopened plan`() {
        val id = taken()
        asA { plans.setMealieSync(it, id, MealieSync.PENDING) }
        assertThat(asA { plans.plan(it, id) }?.mealieSync).isEqualTo(MealieSync.PENDING)
        reopen(id)

        asA { plans.setMealieSync(it, id, MealieSync.DONE) }

        assertThat(asA { plans.plan(it, id) }?.mealieSync).isEqualTo(MealieSync.NONE)
    }

    // ------------------------------------------------------------------------------------------ two callers at once

    /** [first] writes and keeps its transaction open until [second] waits for a lock; then it commits. Returns both answers. */
    private fun <A, B> atTheSameMoment(first: (UserId) -> A, second: (UserId) -> B): Pair<A, B> {
        val written = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val one = pool.submit<A> {
                asA { u ->
                    TransactionTemplate(manager).execute {
                        first(u).also {
                            written.countDown()
                            awaitSomeoneWaiting()
                        }
                    }
                }
            }
            val two = pool.submit<B> {
                check(written.await(20, TimeUnit.SECONDS)) { "the first caller never wrote" }
                asA(second)
            }
            return one.get(60, TimeUnit.SECONDS) to two.get(60, TimeUnit.SECONDS)
        } finally {
            pool.shutdownNow()
        }
    }

    private fun awaitSomeoneWaiting() {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (System.nanoTime() < deadline) {
            val waiting = postgres.owner.queryForObject("SELECT count(*) FROM pg_locks WHERE NOT granted", Long::class.java)
            if (waiting != null && waiting > 0) return
            Thread.sleep(POLL_MS)
        }
        error("The second caller never waited for the first one")
    }

    private fun undo(id: Long, answer: ProposalAnswer = TAKEN): (UserId) -> ReopenResult = { plans.reopen(it, id, answer, dayStart, dayEnd, undone) }

    @Test
    fun `an old Toch bekijken and a new take at the same moment, the plan stays taken`() {
        val id = proposal()
        val (accepted, refused) = atTheSameMoment({ plans.accept(it, id, answered) }, undo(id, SKIPPED))
        assertThat(accepted).isNotNull()
        assertThat(refused).describedAs("judged after the take was in").isEqualTo(ReopenResult.ANSWERED_AGAIN)
        assertThat(status(id)).isEqualTo("ACCEPTED")
    }

    @Test
    fun `a retry while a sync stores the entry it made keeps that entry`() {
        val id = taken()
        val meal = asA { plans.meals(it, id) }.single()
        val (_, open) = atTheSameMoment({ plans.saveMeal(it, meal.copy(mealieEntryId = "entry-1", mealieStatus = MealieSync.DONE)) }) { plans.markMealsPending(it, id) }
        assertThat(open).describedAs("nothing is left to send").isFalse()
        assertThat(asA { plans.meals(it, id) }.single()).isEqualTo(meal.copy(mealieEntryId = "entry-1", mealieStatus = MealieSync.DONE))
    }

    /**
     * The open changes of a plan are locked in the order of `acceptProposal` (by id), so the two never wait for each other in a circle. The older one lies behind
     * the newer one in the table and in both indexes here (the later workout; its status, a key of the index, written again): whoever takes the rows as they lie
     * holds the newer one while waiting for the older one.
     */
    @Test
    fun `an undo waits for the oldest open change before it holds a newer one`() {
        val id = taken()
        val (first, second) = asA { u -> plans.workouts(u, id) }.sortedByDescending { it.id }.map { openChange(id, it.id) }
        listOf("EXPIRED", "OPEN").forEach { postgres.owner.update("UPDATE coach_proposal SET status = ? WHERE id = ?", it, first) }
        val pool = Executors.newSingleThreadExecutor()
        try {
            val held = TransactionTemplate(DataSourceTransactionManager(checkNotNull(postgres.owner.dataSource)))
            val answer = held.execute {
                postgres.owner.queryForObject("SELECT id FROM coach_proposal WHERE id = ? FOR UPDATE", Long::class.java, first)
                pool.submit<ReopenResult> { asA(undo(id)) }.also {
                    awaitSomeoneWaiting()
                    assertThat(postgres.owner.queryForList("SELECT id FROM coach_proposal WHERE id = ? FOR UPDATE SKIP LOCKED", Long::class.java, second))
                        .describedAs("the newer change is still free").containsExactly(second)
                }
            }
            assertThat(answer?.get(60, TimeUnit.SECONDS)).isEqualTo(ReopenResult.REOPENED)
        } finally {
            pool.shutdownNow()
        }
        assertThat(asA { u -> listOf(first, second).map { plans.proposal(u, it)?.status } }).containsOnly(ProposalStatus.EXPIRED)
    }

    @Test
    fun `an undo and a new draft at the same moment, the first one wins and there is one open plan`() {
        val id = proposal()
        asA { plans.discardDraft(it, id, answered) }
        val (draft, refused) = atTheSameMoment({ checkNotNull(plans.createGenerating(it, week, undone)) }, undo(id, SKIPPED))
        assertThat(refused).isEqualTo(ReopenResult.DRAFT_EXISTS)
        assertThat(status(id)).isEqualTo("DISCARDED")
        assertThat(status(draft)).isEqualTo("GENERATING")

        clean()
        val other = proposal()
        asA { plans.discardDraft(it, other, answered) }
        val (reopened, noDraft) = atTheSameMoment(undo(other, SKIPPED)) { plans.createGenerating(it, week, undone) }
        assertThat(reopened).isEqualTo(ReopenResult.REOPENED)
        assertThat(noDraft).describedAs("the week has an open plan again").isNull()
        assertThat(asA { plans.plansOfWeek(it, week) }.map { it.id to it.status }).containsExactly(other to PlanStatus.DRAFT)
    }

    @Test
    fun `Niet deze week and Neem dit plan at the same moment, the first one wins`() {
        val id = proposal()
        val (accepted, skipped) = atTheSameMoment({ plans.accept(it, id, answered) }) { plans.discardDraft(it, id, answered) }
        assertThat(accepted).isNotNull()
        assertThat(skipped).describedAs("the taken plan stays").isFalse()
        assertThat(status(id)).isEqualTo("ACCEPTED")

        clean()
        val other = proposal()
        val (first, second) = atTheSameMoment({ plans.discardDraft(it, other, answered) }) { plans.accept(it, other, answered) }
        assertThat(first).isTrue()
        assertThat(second).isNull()
        assertThat(status(other)).isEqualTo("DISCARDED")
    }

    @Test
    fun `an undo and a status on a workout at the same moment, a status that was written is never thrown away`() {
        val id = taken()
        val workoutId = firstWorkout(id)
        val (marked, refused) = atTheSameMoment({ plans.setWorkoutStatus(it, workoutId, WorkoutStatus.DONE) }, undo(id))
        assertThat(marked).isTrue()
        assertThat(refused).isEqualTo(ReopenResult.PLAN_IN_USE)
        assertThat(status(id)).isEqualTo("ACCEPTED")
        assertThat(asA { plans.workout(it, workoutId) }?.workout?.status).isEqualTo(WorkoutStatus.DONE)

        clean()
        val other = taken()
        val otherWorkout = firstWorkout(other)
        val (reopened, late) = atTheSameMoment(undo(other)) { plans.setWorkoutStatus(it, otherWorkout, WorkoutStatus.DONE) }
        assertThat(reopened).isEqualTo(ReopenResult.REOPENED)
        assertThat(late).describedAs("no mark on a proposal").isFalse()
        assertThat(asA { plans.workout(it, otherWorkout) }?.workout).matches { it?.status == WorkoutStatus.PLANNED && !it.statusManual }
    }

    @Test
    fun `an undo and the automatic match of an activity at the same moment, a match that was written is never thrown away`() {
        val id = taken()
        val workoutId = firstWorkout(id)
        val (matched, refused) = atTheSameMoment({ plans.matchWorkout(it, workoutId, WorkoutStatus.DONE, 4242) }, undo(id))
        assertThat(matched).isTrue()
        assertThat(refused).isEqualTo(ReopenResult.PLAN_IN_USE)

        clean()
        val other = taken()
        val otherWorkout = firstWorkout(other)
        val (reopened, late) = atTheSameMoment(undo(other)) { plans.matchWorkout(it, otherWorkout, WorkoutStatus.DONE, 4242) }
        assertThat(reopened).isEqualTo(ReopenResult.REOPENED)
        assertThat(late).isFalse()
        assertThat(asA { plans.workout(it, otherWorkout) }?.workout).matches { it?.status == WorkoutStatus.PLANNED && it.activityId == null }
    }

    @Test
    fun `an undo and the yes to a change of the plan at the same moment, the first one wins`() {
        val id = taken()
        val workoutId = firstWorkout(id)
        val change = openChange(id, workoutId)
        val easier = checkNotNull(asA { plans.workout(it, workoutId) }).workout.copy(intensity = Intensity.EASY)
        val (changed, refused) = atTheSameMoment({ plans.acceptProposal(it, change, easier, undone) }, undo(id))
        assertThat(changed).isTrue()
        assertThat(refused).isEqualTo(ReopenResult.PLAN_IN_USE)
        assertThat(asA { plans.workout(it, workoutId) }?.workout?.intensity).isEqualTo(Intensity.EASY)

        clean()
        val other = taken()
        val otherWorkout = firstWorkout(other)
        val otherChange = openChange(other, otherWorkout)
        val otherEasier = checkNotNull(asA { plans.workout(it, otherWorkout) }).workout.copy(intensity = Intensity.EASY)
        val (reopened, late) = atTheSameMoment(undo(other)) { plans.acceptProposal(it, otherChange, otherEasier, undone) }
        assertThat(reopened).isEqualTo(ReopenResult.REOPENED)
        assertThat(late).isFalse()
        assertThat(asA { plans.workout(it, otherWorkout) }?.workout?.intensity).isEqualTo(Intensity.NORMAL)
        assertThat(asA { plans.proposal(it, otherChange) }?.status).isEqualTo(ProposalStatus.EXPIRED)
    }

    private companion object {
        const val POLL_MS = 20L
    }
}
