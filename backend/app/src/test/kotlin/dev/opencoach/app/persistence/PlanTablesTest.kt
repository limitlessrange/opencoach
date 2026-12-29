package dev.opencoach.app.persistence

import dev.opencoach.app.config.UserScopeConfiguration
import dev.opencoach.app.scope.UserScope
import dev.opencoach.app.support.PLAN_TABLES
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.core.model.UserId
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.plan.FallbackReason
import dev.opencoach.core.profile.FixedSession
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.MealieSync
import dev.opencoach.core.plan.OneVoiceKind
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
import dev.opencoach.core.plan.MealSlot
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
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/**
 * V16 (ADR 0021 sections 3.4, 4, 5, 8) on a real Postgres: row-level security on the app's DataSource, the user-delete
 * cascade, the partial unique indexes of the plan lifecycle, and the repositories' round trips. Not a
 * `@PersistenceTest`: rows are seeded and removed over the owner connection, requests run in a [UserScope].
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(PostgresTestContainer::class, UserScopeConfiguration::class, JdbcCoachProfileRepository::class, JdbcWeekPlanRepository::class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class PlanTablesTest @Autowired constructor(
    private val jdbc: JdbcTemplate,
    private val profiles: JdbcCoachProfileRepository,
    private val plans: JdbcWeekPlanRepository,
    private val postgres: TestDatabase,
) {
    private val now = Instant.parse("2026-11-29T17:00:00Z")
    private val week = LocalDate.parse("2026-11-30")
    private var a = 0L
    private var b = 0L

    private fun user(name: String): Long = checkNotNull(
        postgres.owner.queryForObject(
            "INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, 'h', 'USER', now()) " +
                "ON CONFLICT (username) DO UPDATE SET username = EXCLUDED.username RETURNING id",
            Long::class.java, name,
        ),
    )

    private fun workout(date: LocalDate = week, kind: PlannedKind = PlannedKind.RUN, intensity: Intensity = Intensity.NORMAL) =
        PlanWorkout(date = date, kind = kind, title = "Titel", intensity = intensity, start = LocalTime.of(18, 0), minutes = 45, why = "omdat", adjustedBy = listOf("G2"), fixed = true)

    private fun meal(date: LocalDate = week) = PlanMeal(date = date, slot = MealSlot.DINNER, recipeId = "r1", recipeName = "Linzensoep", kcalPerServing = 420.0, servings = 2)

    private fun content(vararg workouts: PlanWorkout, meals: List<PlanMeal> = emptyList()) =
        PlanContent(PlanSource.MODEL, null, "Rustige week", workouts.toList(), meals)

    /** A DRAFT of [userId] for [weekStart]; returns its id. Runs in the scope of that user. */
    private fun draft(userId: Long, weekStart: LocalDate = week, content: PlanContent = content(workout(), workout(weekStart.plusDays(2)), meals = listOf(meal()))): Long =
        UserScope.run(userId) {
            val id = checkNotNull(plans.createGenerating(UserId(userId), weekStart, now))
            assertThat(plans.complete(UserId(userId), id, content, now)).isTrue()
            id
        }

    @BeforeEach
    fun setUp() {
        clean()
        a = user("plan-a")
        b = user("plan-b")
    }

    @AfterEach
    fun clean() {
        listOf("coach_proposal", "planned_meal", "planned_workout", "week_plan", "coach_profile").forEach { postgres.owner.update("DELETE FROM $it") }
    }

    private fun ownerCount(table: String, user: Long): Long =
        checkNotNull(postgres.owner.queryForObject("SELECT count(*) FROM $table WHERE user_id = ?", Long::class.java, user))

    private fun seedProposal(userId: Long, planId: Long): Long = UserScope.run(userId) {
        val workoutId = plans.workouts(UserId(userId), planId).first().id
        checkNotNull(plans.insertProposal(UserId(userId), Proposal(0, planId, workoutId, ProposalTrigger.T1, ProposalStatus.OPEN, PlanSource.FALLBACK, ProposalChange(intensity = Intensity.EASY), "why", now)))
    }

    // ------------------------------------------------------------------------------------------ RLS and cascade

    @Test
    fun `without a scope no plan row is visible and no write gets through, with a scope only the own rows are`() {
        val planA = draft(a)
        draft(b)
        seedProposal(a, planA)
        profiles.also { UserScope.run(a) { it.save(UserId(a), CoachProfile(enabled = true), now) } }

        assertThat(PLAN_TABLES.map { jdbc.queryForObject("SELECT count(*) FROM $it", Long::class.java) }).describedAs("no scope").containsOnly(0L)
        PLAN_TABLES.forEach { assertThat(jdbc.update("DELETE FROM $it")).describedAs(it).isZero() }
        assertThatThrownBy { plans.createGenerating(UserId(a), week.plusDays(7), now) }.isInstanceOf(DataAccessException::class.java)

        assertThat(PLAN_TABLES.map { ownerCount(it, a) }).describedAs("rows exist").allSatisfy { assertThat(it).isPositive() }
        UserScope.run(b) {
            assertThat(plans.plansOfWeek(UserId(b), week)).hasSize(1)
            assertThat(plans.plan(UserId(a), planA)).describedAs("A's plan, asked as B with A's id").isNull()
            assertThat(jdbc.queryForObject("SELECT count(*) FROM planned_workout", Long::class.java)).isEqualTo(2L)
            assertThat(jdbc.queryForObject("SELECT count(*) FROM coach_proposal", Long::class.java)).isZero()
            assertThat(profiles.find(UserId(a))).isNull()
        }
    }

    @Test
    fun `a scope cannot write a row for another user, on every table`() {
        val planA = draft(a)
        val workoutA = UserScope.run(a) { plans.workouts(UserId(a), planA).first().id }
        UserScope.run(b) {
            val inserts = mapOf(
                "coach_profile" to "INSERT INTO coach_profile (user_id, updated_at) VALUES ($a, now())",
                "week_plan" to "INSERT INTO week_plan (user_id, week_start, status, created_at, updated_at) VALUES ($a, '2026-12-14', 'GENERATING', now(), now())",
                "planned_workout" to "INSERT INTO planned_workout (user_id, plan_id, plan_date, kind, title, intensity, start_time, minutes) VALUES ($a, $planA, '2026-12-01', 'RUN', 't', 'EASY', '18:00', 30)",
                "planned_meal" to "INSERT INTO planned_meal (user_id, plan_id, plan_date, slot, recipe_id, recipe_name, servings) VALUES ($a, $planA, '2026-12-01', 'DINNER', 'r', 'n', 1)",
                "coach_proposal" to "INSERT INTO coach_proposal (user_id, plan_id, workout_id, trigger_id, status, source, why, created_at) VALUES ($a, $planA, $workoutA, 'T1', 'OPEN', 'MODEL', 'w', now())",
            )
            inserts.forEach { (table, sql) ->
                assertThatThrownBy { jdbc.update(sql) }.describedAs(table).isInstanceOf(DataAccessException::class.java).hasStackTraceContaining("row-level security")
            }
        }
        assertThat(ownerCount("week_plan", a)).isEqualTo(1L)
    }

    @Test
    fun `deleting a user removes all their plan rows and nobody else's`() {
        val doomed = user("plan-doomed")
        val doomedPlan = draft(doomed)
        seedProposal(doomed, doomedPlan)
        UserScope.run(doomed) { profiles.save(UserId(doomed), CoachProfile(), now) }
        val planB = draft(b)
        seedProposal(b, planB)
        UserScope.run(b) { profiles.save(UserId(b), CoachProfile(), now) }
        assertThat(PLAN_TABLES.map { ownerCount(it, doomed) }).allSatisfy { assertThat(it).isPositive() }

        postgres.owner.update("DELETE FROM app_user WHERE id = ?", doomed)

        assertThat(PLAN_TABLES.map { ownerCount(it, doomed) }).containsOnly(0L)
        assertThat(PLAN_TABLES.map { ownerCount(it, b) }).allSatisfy { assertThat(it).isPositive() }
    }

    @Test
    fun `deleting a plan takes its items and proposals along`() {
        val planA = draft(a)
        seedProposal(a, planA)
        postgres.owner.update("DELETE FROM week_plan WHERE user_id = ? AND id = ?", a, planA)
        assertThat(listOf("planned_workout", "planned_meal", "coach_proposal").map { ownerCount(it, a) }).containsOnly(0L)
    }

    @Test
    fun `an item and a proposal need a plan and a workout of the same user`() {
        val planA = draft(a)
        val planB = draft(b)
        val workoutA = UserScope.run(a) { plans.workouts(UserId(a), planA).first().id }
        assertThatThrownBy {
            postgres.owner.update("INSERT INTO planned_workout (user_id, plan_id, plan_date, kind, title, intensity, start_time, minutes) VALUES (?, ?, '2026-12-01', 'RUN', 't', 'EASY', '18:00', 30)", a, planB)
        }.isInstanceOf(DataAccessException::class.java)
        assertThatThrownBy {
            postgres.owner.update("INSERT INTO coach_proposal (user_id, plan_id, workout_id, trigger_id, status, source, why, created_at) VALUES (?, ?, ?, 'T1', 'OPEN', 'MODEL', 'w', now())", b, planB, workoutA)
        }.isInstanceOf(DataAccessException::class.java)
    }

    // ------------------------------------------------------------------------------------------ lifecycle indexes

    @Test
    fun `at most one GENERATING or DRAFT plan per user and week, another user or week is free`() {
        val first = draft(a)
        UserScope.run(a) {
            assertThat(plans.createGenerating(UserId(a), week, now)).describedAs("a DRAFT exists").isNull()
            assertThat(plans.createGenerating(UserId(a), week.plusDays(7), now)).describedAs("another week").isNotNull()
            assertThat(plans.createGenerating(UserId(a), week.plusDays(7), now)).describedAs("GENERATING exists").isNull()
        }
        assertThat(draft(b)).describedAs("another user, same week").isNotEqualTo(first)
    }

    @Test
    fun `accepting archives the previously accepted plan of that week, there is at most one ACCEPTED, and only a DRAFT can be accepted`() {
        val first = draft(a)
        UserScope.run(a) {
            val firstAccepted = checkNotNull(plans.accept(UserId(a), first, now))
            assertThat(firstAccepted.staleMealieEntryIds).isEmpty()
            // The accepted plan's meal was written to Mealie meanwhile.
            val meal = plans.meals(UserId(a), first).single()
            plans.saveMeal(UserId(a), meal.copy(mealieEntryId = "mealie-1", mealieStatus = MealieSync.DONE))
            assertThat(plans.accept(UserId(a), first, now)).describedAs("not a DRAFT any more").isNull()
        }
        // A new draft is possible while the plan is ACCEPTED.
        val second = draft(a, content = content(workout(week.plusDays(3)), meals = listOf(meal(week.plusDays(1)))))
        UserScope.run(a) {
            val replaced = checkNotNull(plans.accept(UserId(a), second, now))

            assertThat(replaced.staleMealieEntryIds).containsExactly("mealie-1")
            assertThat(plans.plan(UserId(a), first)?.status).isEqualTo(PlanStatus.ARCHIVED)
            assertThat(plans.plan(UserId(a), second)).matches { it?.status == PlanStatus.ACCEPTED && it.mealieSync == MealieSync.PENDING && it.acceptedAt == now }
            assertThat(plans.meals(UserId(a), second).single().mealieStatus).isEqualTo(MealieSync.PENDING)
            assertThat(plans.plansOfWeek(UserId(a), week).map { it.status }).containsExactly(PlanStatus.ACCEPTED)
        }
        assertThatThrownBy {
            postgres.owner.update("UPDATE week_plan SET status = 'ACCEPTED' WHERE user_id = ? AND id = ?", a, first)
        }.describedAs("the partial unique index").isInstanceOf(DataAccessException::class.java)
    }

    @Test
    fun `a plan without meals is accepted with mealieSync NONE`() {
        val id = draft(a, content = content(workout()))
        UserScope.run(a) {
            plans.accept(UserId(a), id, now)
            assertThat(plans.plan(UserId(a), id)?.mealieSync).isEqualTo(MealieSync.NONE)
        }
    }

    @Test
    fun `a plan completes once, a FAILED plan is discarded by the next draft, FAILED and DISCARDED never block`() {
        UserScope.run(a) {
            val id = checkNotNull(plans.createGenerating(UserId(a), week, now))
            plans.fail(UserId(a), id, now)
            assertThat(plans.complete(UserId(a), id, content(workout()), now)).describedAs("no longer GENERATING").isFalse()
            assertThat(plans.plansOfWeek(UserId(a), week).single().status).isEqualTo(PlanStatus.FAILED)

            val next = checkNotNull(plans.createGenerating(UserId(a), week, now))
            assertThat(plans.plan(UserId(a), id)?.status).isEqualTo(PlanStatus.DISCARDED)
            assertThat(plans.discard(UserId(a), next, now)).isTrue()
            assertThat(plans.discard(UserId(a), next, now)).describedAs("already discarded").isFalse()
            assertThat(plans.createGenerating(UserId(a), week, now)).isNotNull()
        }
    }

    @Test
    fun `discardDraft takes a DRAFT of this person only, never an accepted plan`() {
        val id = draft(a)
        UserScope.run(b) { assertThat(plans.discardDraft(UserId(b), id, now)).describedAs("somebody else's").isFalse() }
        UserScope.run(a) {
            assertThat(plans.discardDraft(UserId(a), id, now)).isTrue()
            assertThat(plans.plan(UserId(a), id)?.status).isEqualTo(PlanStatus.DISCARDED)
        }
        val taken = draft(a)
        UserScope.run(a) {
            checkNotNull(plans.accept(UserId(a), taken, now))
            assertThat(plans.discardDraft(UserId(a), taken, now)).isFalse()
            assertThat(plans.plan(UserId(a), taken)?.status).isEqualTo(PlanStatus.ACCEPTED)
        }
    }

    @Test
    fun `discarding an accepted plan returns the Mealie entries OpenCoach created`() {
        val id = draft(a)
        UserScope.run(a) {
            plans.accept(UserId(a), id, now)
            plans.saveMeal(UserId(a), plans.meals(UserId(a), id).single().copy(mealieEntryId = "m-9", mealieStatus = MealieSync.DONE))
            assertThat(plans.discard(UserId(a), id, now)).isTrue()
            assertThat(plans.meals(UserId(a), id).mapNotNull { it.mealieEntryId }).describedAs("the cleanup task reads these").containsExactly("m-9")
            assertThat(plans.plan(UserId(a), id)?.status).isEqualTo(PlanStatus.DISCARDED)
        }
    }

    // ------------------------------------------------------------------------------------------ round trips

    @Test
    fun `a draft round trips with its workouts, meals, source and fallback reason`() {
        val fallback = PlanContent(PlanSource.FALLBACK, FallbackReason.NOT_CONFIGURED, "focus", listOf(workout(intensity = Intensity.HARD)), emptyList())
        val id = draft(a, content = fallback)
        UserScope.run(a) {
            assertThat(plans.plan(UserId(a), id)).matches { it?.status == PlanStatus.DRAFT && it.source == PlanSource.FALLBACK && it.fallbackReason == FallbackReason.NOT_CONFIGURED && it.focus == "focus" }
            val w = plans.workouts(UserId(a), id).single()
            assertThat(w).matches {
                it.kind == PlannedKind.RUN && it.intensity == Intensity.HARD && it.start == LocalTime.of(18, 0) && it.minutes == 45 && it.why == "omdat" &&
                    it.adjustedBy == listOf("G2") && it.fixed && it.status == WorkoutStatus.PLANNED && !it.statusManual && it.activityId == null
            }
            assertThat(plans.setWorkoutStatus(UserId(a), w.id, WorkoutStatus.DONE)).describedAs("ADR 0051 H25: only in a plan that was taken").isFalse()
            assertThat(plans.matchWorkout(UserId(a), w.id, WorkoutStatus.DONE, 5)).describedAs("an activity too").isFalse()
            assertThat(plans.workout(UserId(a), w.id)).isEqualTo(dev.opencoach.core.planner.port.StoredWorkout(w, id, PlanStatus.DRAFT))
            plans.accept(UserId(a), id, now)
            assertThat(plans.setWorkoutStatus(UserId(a), w.id, WorkoutStatus.DONE)).isTrue()
            assertThat(plans.workout(UserId(a), w.id)).isEqualTo(
                dev.opencoach.core.planner.port.StoredWorkout(w.copy(status = WorkoutStatus.DONE, statusManual = true), id, PlanStatus.ACCEPTED),
            )
        }
        val withMeal = draft(b)
        UserScope.run(b) {
            assertThat(plans.meals(UserId(b), withMeal).single()).matches { it.recipeName == "Linzensoep" && it.kcalPerServing == 420.0 && it.mealieStatus == MealieSync.NONE && it.slot == MealSlot.DINNER }
            assertThat(plans.workouts(UserId(b), withMeal).map { it.date }).containsExactly(week, week.plusDays(2))
        }
    }

    private fun oneVoice(id: Long): String? = postgres.owner.queryForList("SELECT one_voice FROM coach_proposal WHERE id = ?", String::class.java, id).single()

    @Test
    fun `markOneVoice sets AGREE once, upgrades it to a disagreement and never changes a disagreement`() {
        val planA = draft(a)
        val planB = draft(b)
        val proposalId = seedProposal(a, planA)
        val other = seedProposal(b, planB)
        assertThat(oneVoice(proposalId)).describedAs("not judged yet").isNull()

        UserScope.run(a) {
            assertThat(plans.markOneVoice(UserId(a), proposalId, OneVoiceKind.AGREE)).describedAs("an agreement is no news").isFalse()
            assertThat(oneVoice(proposalId)).isEqualTo("AGREE")
            assertThat(plans.markOneVoice(UserId(a), proposalId, OneVoiceKind.AGREE)).isFalse()

            assertThat(plans.markOneVoice(UserId(a), proposalId, OneVoiceKind.EASIER_THAN_CALL)).describedAs("AGREE to a disagreement: newly set").isTrue()
            assertThat(oneVoice(proposalId)).isEqualTo("EASIER_THAN_CALL")

            assertThat(plans.markOneVoice(UserId(a), proposalId, OneVoiceKind.EASIER_THAN_CALL)).describedAs("the same again").isFalse()
            assertThat(plans.markOneVoice(UserId(a), proposalId, OneVoiceKind.ABOVE_CALL)).describedAs("never to another disagreement").isFalse()
            assertThat(plans.markOneVoice(UserId(a), proposalId, OneVoiceKind.AGREE)).describedAs("never back").isFalse()
            assertThat(oneVoice(proposalId)).isEqualTo("EASIER_THAN_CALL")

            assertThat(plans.markOneVoice(UserId(a), other, OneVoiceKind.ABOVE_CALL)).describedAs("another user's proposal is not visible").isFalse()
        }
        assertThat(oneVoice(other)).describedAs("untouched").isNull()
        UserScope.run(b) { assertThat(plans.markOneVoice(UserId(b), other, OneVoiceKind.ABOVE_CALL)).describedAs("from none straight to a disagreement").isTrue() }
        assertThat(oneVoice(other)).isEqualTo("ABOVE_CALL")
        assertThatThrownBy { postgres.owner.update("UPDATE coach_proposal SET one_voice = 'MAYBE' WHERE id = ?", proposalId) }
            .describedAs("the column holds codes only").isInstanceOf(DataAccessException::class.java)
    }

    @Test
    fun `one OPEN proposal per workout, resolving closes it, accepting changes the workout in the same step`() {
        val planA = draft(a)
        val proposalId = seedProposal(a, planA)
        UserScope.run(a) {
            val workoutId = plans.workouts(UserId(a), planA).first().id
            val dupe = Proposal(0, planA, workoutId, ProposalTrigger.T3, ProposalStatus.OPEN, PlanSource.MODEL, ProposalChange(rest = true), "again", now)
            assertThat(plans.insertProposal(UserId(a), dupe)).describedAs("an OPEN one exists").isNull()
            assertThat(plans.proposals(UserId(a), planA, ProposalStatus.OPEN).single()).matches {
                it.id == proposalId && it.trigger == ProposalTrigger.T1 && it.source == PlanSource.FALLBACK && it.change == ProposalChange(intensity = Intensity.EASY) && it.why == "why"
            }

            val changed = plans.workouts(UserId(a), planA).first().let { it.copy(intensity = Intensity.EASY, start = LocalTime.of(19, 30), status = WorkoutStatus.MOVED, moved = true) }
            assertThat(plans.acceptProposal(UserId(a), proposalId, changed, now)).isTrue()
            assertThat(plans.acceptProposal(UserId(a), proposalId, changed.copy(intensity = Intensity.HARD), now)).describedAs("closed").isFalse()
            assertThat(plans.workouts(UserId(a), planA).first()).matches { it.intensity == Intensity.EASY && it.status == WorkoutStatus.MOVED }
            assertThat(plans.proposal(UserId(a), proposalId)?.status).isEqualTo(ProposalStatus.ACCEPTED)

            assertThat(plans.insertProposal(UserId(a), dupe)).describedAs("the earlier one is closed").isNotNull()
            assertThat(plans.proposalsOfWorkout(UserId(a), workoutId)).hasSize(2)
            assertThat(plans.resolveProposal(UserId(a), proposalId, ProposalStatus.EXPIRED, now)).describedAs("already ACCEPTED").isFalse()
        }
    }

    @Test
    fun `the automatic match never writes an item the user set by hand, a manual PLANNED clears the activity`() {
        val id = draft(a)
        UserScope.run(a) {
            plans.accept(UserId(a), id, now)
            val item = plans.workouts(UserId(a), id).first().id
            assertThat(plans.matchWorkout(UserId(a), item, WorkoutStatus.DONE, 77)).isTrue()
            assertThat(plans.workouts(UserId(a), id).first()).matches { it.status == WorkoutStatus.DONE && it.activityId == 77L && !it.statusManual }

            plans.setWorkoutStatus(UserId(a), item, WorkoutStatus.SKIPPED)
            assertThat(plans.workouts(UserId(a), id).first()).matches { it.status == WorkoutStatus.SKIPPED && it.statusManual && it.activityId == 77L }
            assertThat(plans.matchWorkout(UserId(a), item, WorkoutStatus.DONE, 88)).describedAs("manual: untouched").isFalse()
            assertThat(plans.workouts(UserId(a), id).first()).matches { it.status == WorkoutStatus.SKIPPED && it.activityId == 77L }

            plans.setWorkoutStatus(UserId(a), item, WorkoutStatus.PLANNED)
            assertThat(plans.workouts(UserId(a), id).first()).matches { it.status == WorkoutStatus.PLANNED && it.statusManual && it.activityId == null }
        }
    }

    @Test
    fun `accepting a proposal writes only the fields it changes, the user's status stays`() {
        val planA = draft(a)
        val proposalId = seedProposal(a, planA)
        UserScope.run(a) {
            plans.accept(UserId(a), planA, now)
            val w = plans.workouts(UserId(a), planA).first()
            plans.setWorkoutStatus(UserId(a), w.id, WorkoutStatus.DONE)
            assertThat(plans.acceptProposal(UserId(a), proposalId, w.copy(intensity = Intensity.EASY), now)).isTrue()
            assertThat(plans.workouts(UserId(a), planA).first()).matches {
                it.intensity == Intensity.EASY && it.status == WorkoutStatus.DONE && it.statusManual && it.why == "omdat" && it.adjustedBy == listOf("G2")
            }
        }
    }

    @Test
    fun `replacing or discarding a plan expires its OPEN proposals`() {
        val first = draft(a)
        val proposal = seedProposal(a, first)
        UserScope.run(a) { plans.accept(UserId(a), first, now) }
        val second = draft(a)
        val onSecond = seedProposal(a, second)
        UserScope.run(a) { plans.accept(UserId(a), second, now) }
        UserScope.run(a) {
            assertThat(plans.proposal(UserId(a), proposal)).matches { it?.status == ProposalStatus.EXPIRED && it.resolvedAt == now }
            assertThat(plans.proposal(UserId(a), onSecond)?.status).isEqualTo(ProposalStatus.OPEN)
            plans.discard(UserId(a), second, now)
            assertThat(plans.proposal(UserId(a), onSecond)?.status).isEqualTo(ProposalStatus.EXPIRED)
        }
    }

    @Test
    fun `a GENERATING plan whose generation started before the cut-off becomes FAILED, a queued or younger or another user's one does not`() {
        val queued = UserScope.run(a) { checkNotNull(plans.createGenerating(UserId(a), week, now)) }
        UserScope.run(b) { plans.markStarted(UserId(b), checkNotNull(plans.createGenerating(UserId(b), week, now)), now) }
        UserScope.run(a) {
            assertThat(plans.failStale(UserId(a), now.plusSeconds(3600), now.plusSeconds(3600))).describedAs("never started: left to the startup cleanup").isZero()
            assertThat(plans.markStarted(UserId(a), queued, now)).isTrue()
            assertThat(plans.failStale(UserId(a), now.minusSeconds(1), now)).describedAs("started exactly at the cut-off: not older").isZero()
            assertThat(plans.failStale(UserId(a), now.plusSeconds(1), now.plusSeconds(1))).isEqualTo(1)
            assertThat(plans.plansOfWeek(UserId(a), week).single().status).isEqualTo(PlanStatus.FAILED)
            assertThat(plans.markStarted(UserId(a), queued, now)).describedAs("a FAILED plan is not started again").isFalse()
        }
        UserScope.run(b) { assertThat(plans.plansOfWeek(UserId(b), week).single().status).isEqualTo(PlanStatus.GENERATING) }
    }

    @Test
    fun `startup fails what was created before the boot instant, started or not, and nothing created after it`() {
        val before = UserScope.run(a) { checkNotNull(plans.createGenerating(UserId(a), week, now)) }
        val after = UserScope.run(b) { checkNotNull(plans.createGenerating(UserId(b), week, now.plusSeconds(10))) }
        UserScope.run(a) { assertThat(plans.failUnfinished(UserId(a), now.plusSeconds(5), now.plusSeconds(20))).isEqualTo(1) }
        UserScope.run(b) { assertThat(plans.failUnfinished(UserId(b), now.plusSeconds(5), now.plusSeconds(20))).describedAs("created after boot").isZero() }
        UserScope.run(a) { assertThat(plans.plan(UserId(a), before)?.status).isEqualTo(PlanStatus.FAILED) }
        UserScope.run(b) { assertThat(plans.plan(UserId(b), after)?.status).isEqualTo(PlanStatus.GENERATING) }
    }

    @Test
    fun `a move accepted on a fixed session is stored with G7 and moved, but never overwrites a status that is no longer planned`() {
        val planA = draft(a, content = content(workout().copy(fixed = true), workout(week.plusDays(2))))
        UserScope.run(a) {
            plans.accept(UserId(a), planA, now)
            val (first, second) = plans.workouts(UserId(a), planA)
            val p1 = checkNotNull(plans.insertProposal(UserId(a), Proposal(0, planA, first.id, ProposalTrigger.T2, ProposalStatus.OPEN, PlanSource.FALLBACK, ProposalChange(start = LocalTime.of(19, 30)), "w", now)))
            val p2 = checkNotNull(plans.insertProposal(UserId(a), Proposal(0, planA, second.id, ProposalTrigger.T2, ProposalStatus.OPEN, PlanSource.FALLBACK, ProposalChange(start = LocalTime.of(19, 30)), "w", now)))
            plans.setWorkoutStatus(UserId(a), second.id, WorkoutStatus.SKIPPED)

            assertThat(plans.acceptProposal(UserId(a), p1, dev.opencoach.core.planner.AdjustTriggers.apply(first, ProposalChange(start = LocalTime.of(19, 30))), now)).isTrue()
            assertThat(plans.acceptProposal(UserId(a), p2, dev.opencoach.core.planner.AdjustTriggers.apply(second, ProposalChange(start = LocalTime.of(19, 30))), now)).isTrue()

            val (movedFixed, skipped) = plans.workouts(UserId(a), planA)
            assertThat(movedFixed).matches { it.start == LocalTime.of(19, 30) && it.status == WorkoutStatus.MOVED && it.moved && it.adjustedBy == listOf("G2", "G7") }
            assertThat(skipped.status).describedAs("the user's own status stays").isEqualTo(WorkoutStatus.SKIPPED)
        }
    }

    @Test
    fun `the profile round trips with fixed sessions, meal slots and times, a language save creates the row with defaults`() {
        val profile = CoachProfile(
            enabled = true, intakeDone = true, goalText = "10k lopen", weightGoalKg = 78.5, weightGoalDate = LocalDate.parse("2027-03-01"),
            sessionsPerWeek = 4,
            fixedSessions = listOf(FixedSession(DayOfWeek.TUESDAY, LocalTime.of(19, 30), 60, PlannedKind.BASKETBALL, Intensity.HARD, "Basketbal \"club\"")),
            earliest = LocalTime.of(7, 0), latestEnd = LocalTime.of(21, 0), bufferMinutes = 15, mealSlots = listOf(MealSlot.LUNCH, MealSlot.DINNER),
            dislikes = "spruitjes", notes = "knie", language = "en",
        )
        UserScope.run(a) {
            assertThat(profiles.find(UserId(a))).isNull()
            profiles.save(UserId(a), profile, now)
            assertThat(profiles.find(UserId(a))).isEqualTo(profile)
            profiles.save(UserId(a), profile.copy(enabled = false, fixedSessions = emptyList()), now)
            assertThat(profiles.find(UserId(a))).matches { it?.enabled == false && it.fixedSessions.isEmpty() }
        }
        UserScope.run(b) {
            profiles.saveLanguage(UserId(b), "en", now)
            assertThat(profiles.find(UserId(b))).isEqualTo(CoachProfile(language = "en"))
        }
        postgres.owner.update("UPDATE coach_profile SET setup_dismissed_at = ? WHERE user_id = ?", java.sql.Timestamp.from(now), a)
        UserScope.run(a) {
            assertThat(profiles.find(UserId(a))?.setupDismissedAt).isEqualTo(now)
            profiles.save(UserId(a), profile, now)
            assertThat(profiles.find(UserId(a))?.setupDismissedAt).describedAs("a save keeps the read-only column").isEqualTo(now)
        }
    }

    @Test
    fun `the weigh days round trip through save and patch, a patch of another field keeps them, the table refuses a day out of 1-7`() {
        val plan = setOf(DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY)
        UserScope.run(a) {
            profiles.save(UserId(a), CoachProfile(weighDays = plan), now)
            assertThat(profiles.find(UserId(a))?.weighDays).isEqualTo(plan)
            profiles.patch(UserId(a), CoachProfile(notes = "nieuw", weighDays = emptySet()), setOf("notes"), now)
            assertThat(profiles.find(UserId(a))).matches { it?.weighDays == plan && it.notes == "nieuw" }
            profiles.patch(UserId(a), CoachProfile(weighDays = setOf(DayOfWeek.FRIDAY)), setOf("weighDays"), now)
            assertThat(profiles.find(UserId(a))?.weighDays).containsExactly(DayOfWeek.FRIDAY)
            profiles.patch(UserId(a), CoachProfile(), setOf("weighDays"), now)
            assertThat(profiles.find(UserId(a))?.weighDays).describedAs("an emptied plan").isEmpty()
        }
        assertThat(postgres.owner.queryForObject("SELECT weigh_days::text FROM coach_profile WHERE user_id = ?", String::class.java, a)).isEqualTo("{}")
        UserScope.run(a) { profiles.save(UserId(a), CoachProfile(weighDays = plan), now) }
        assertThat(postgres.owner.queryForObject("SELECT weigh_days::text FROM coach_profile WHERE user_id = ?", String::class.java, a))
            .describedAs("stored sorted").isEqualTo("{1,3,7}")
        for (bad in listOf("{0}", "{8}", "{1,NULL}")) {
            assertThatThrownBy { postgres.owner.update("UPDATE coach_profile SET weigh_days = CAST(? AS smallint[]) WHERE user_id = ?", bad, a) }
                .describedAs(bad).isInstanceOf(DataAccessException::class.java)
        }
    }

    @Test
    fun `the repositories name their user on the owner connection too`() {
        val planA = draft(a)
        draft(b)
        val ownerSource = checkNotNull(postgres.owner.dataSource)
        val onOwner = JdbcWeekPlanRepository(
            org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate(ownerSource), org.springframework.jdbc.datasource.DataSourceTransactionManager(ownerSource),
        )
        assertThat(onOwner.plansOfWeek(UserId(a), week).map { it.id }).containsExactly(planA)
        assertThat(onOwner.workouts(UserId(b), planA)).describedAs("A's plan id asked for B").isEmpty()
        assertThat(onOwner.plan(UserId(b), planA)).isNull()
        assertThat(onOwner.accept(UserId(b), planA, now)).isNull()
        assertThat(onOwner.discard(UserId(b), planA, now)).isFalse()
        assertThat(onOwner.discardGenerating(UserId(b), planA, now)).isFalse()
        val item = onOwner.workouts(UserId(a), planA).first().id
        assertThat(onOwner.reopen(UserId(b), planA, dev.opencoach.core.planner.port.ProposalAnswer.TAKEN, now.minusSeconds(60), now.plusSeconds(60), now))
            .isEqualTo(dev.opencoach.core.planner.port.ReopenResult.NOT_FOUND)
        assertThat(onOwner.plan(UserId(a), planA)?.status).isEqualTo(PlanStatus.DRAFT)
        assertThat(onOwner.markMealsPending(UserId(b), planA)).isFalse()
        assertThat(onOwner.meals(UserId(a), planA)).isNotEmpty().allMatch { it.mealieStatus == MealieSync.NONE }
        checkNotNull(onOwner.accept(UserId(a), planA, now))
        assertThat(onOwner.setWorkoutStatus(UserId(b), item, WorkoutStatus.DONE)).isFalse()
        assertThat(onOwner.matchWorkout(UserId(b), item, WorkoutStatus.DONE, 1)).isFalse()
        assertThat(onOwner.workouts(UserId(a), planA).first().status).isEqualTo(WorkoutStatus.PLANNED)
    }
}
