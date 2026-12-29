package dev.opencoach.app.persistence

import dev.opencoach.core.model.UserId
import dev.opencoach.core.plan.FallbackReason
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
import dev.opencoach.core.plan.WeekPlan
import dev.opencoach.core.plan.WorkoutStatus
import dev.opencoach.core.planner.port.AcceptResult
import dev.opencoach.core.plan.MealSlot
import dev.opencoach.core.planner.port.ProposalAnswer
import dev.opencoach.core.planner.port.ReopenResult
import dev.opencoach.core.planner.port.StoredWorkout
import dev.opencoach.core.planner.port.WeekPlanRepository
import org.springframework.dao.DuplicateKeyException
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import java.math.BigDecimal
import java.sql.ResultSet
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/**
 * The week plan tables of V16 (ADR 0021 sections 3.4, 4, 8). Every statement names `user_id` itself (ADR 0019); the
 * partial unique indexes enforce one GENERATING/DRAFT and one ACCEPTED plan per week and one OPEN proposal per workout.
 */
@Repository
@Suppress("TooManyFunctions")
class JdbcWeekPlanRepository(private val jdbc: NamedParameterJdbcTemplate, manager: PlatformTransactionManager) : WeekPlanRepository {

    private val transaction = TransactionTemplate(manager)

    // ------------------------------------------------------------------------------------------------- plans

    private fun plan(rs: ResultSet) = WeekPlan(
        id = rs.getLong("id"),
        weekStart = checkNotNull(rs.localDateOrNull("week_start")),
        status = PlanStatus.valueOf(rs.getString("status")),
        source = rs.getString("source")?.let { PlanSource.valueOf(it) },
        fallbackReason = rs.getString("fallback_reason")?.let { FallbackReason.valueOf(it) },
        focus = rs.getString("focus"),
        mealieSync = MealieSync.valueOf(rs.getString("mealie_sync")),
        createdAt = checkNotNull(rs.instantOrNull("created_at")),
        acceptedAt = rs.instantOrNull("accepted_at"),
        updatedAt = checkNotNull(rs.instantOrNull("updated_at")),
    )

    private val planColumns = "id, week_start, status, source, fallback_reason, focus, mealie_sync, created_at, accepted_at, updated_at"

    override fun plan(userId: UserId, id: Long): WeekPlan? = jdbc.query(
        "SELECT $planColumns FROM week_plan WHERE user_id = :userId AND id = :id",
        mapOf("userId" to userId.value, "id" to id),
    ) { rs, _ -> plan(rs) }.firstOrNull()

    override fun plansOfWeek(userId: UserId, weekStart: LocalDate): List<WeekPlan> = jdbc.query(
        """
        SELECT $planColumns FROM week_plan
        WHERE user_id = :userId AND week_start = :week AND status IN ('GENERATING', 'DRAFT', 'FAILED', 'ACCEPTED')
        ORDER BY id
        """.trimIndent(),
        mapOf("userId" to userId.value, "week" to weekStart),
    ) { rs, _ -> plan(rs) }

    @Transactional
    override fun createGenerating(userId: UserId, weekStart: LocalDate, now: Instant): Long? {
        jdbc.update(
            "UPDATE week_plan SET status = 'DISCARDED', updated_at = :now WHERE user_id = :userId AND week_start = :week AND status = 'FAILED'",
            mapOf("userId" to userId.value, "week" to weekStart, "now" to now.toUtc()),
        )
        return jdbc.queryForList(
            """
            INSERT INTO week_plan (user_id, week_start, status, created_at, updated_at) VALUES (:userId, :week, 'GENERATING', :now, :now)
            ON CONFLICT (user_id, week_start) WHERE status IN ('GENERATING', 'DRAFT') DO NOTHING
            RETURNING id
            """.trimIndent(),
            mapOf("userId" to userId.value, "week" to weekStart, "now" to now.toUtc()),
            Long::class.java,
        ).firstOrNull()
    }

    @Transactional
    override fun complete(userId: UserId, planId: Long, content: PlanContent, now: Instant): Boolean {
        val updated = jdbc.update(
            """
            UPDATE week_plan SET status = 'DRAFT', source = :source, fallback_reason = :reason, focus = :focus, updated_at = :now
            WHERE user_id = :userId AND id = :id AND status = 'GENERATING'
            """.trimIndent(),
            mapOf(
                "userId" to userId.value, "id" to planId, "source" to content.source.name, "reason" to content.fallbackReason?.name,
                "focus" to content.focus, "now" to now.toUtc(),
            ),
        )
        if (updated == 0) return false
        if (content.workouts.isNotEmpty()) {
            jdbc.batchUpdate(
                """
                INSERT INTO planned_workout (user_id, plan_id, plan_date, kind, title, intensity, start_time, minutes, why, status, status_manual, activity_id, adjusted_by, fixed, moved, workout_id)
                VALUES (:userId, :planId, :date, :kind, :title, :intensity, :start, :minutes, :why, :status, :manual, :activityId, :adjustedBy, :fixed, :moved,
                        (SELECT t.id FROM workout_template t WHERE t.user_id = :userId AND t.id = :workoutId))
                """.trimIndent(),
                content.workouts.map { workoutParams(userId, planId, it) }.toTypedArray(),
            )
        }
        if (content.meals.isNotEmpty()) {
            jdbc.batchUpdate(
                """
                INSERT INTO planned_meal (user_id, plan_id, plan_date, slot, recipe_id, recipe_name, kcal_per_serving, servings, mealie_entry_id, mealie_status)
                VALUES (:userId, :planId, :date, :slot, :recipeId, :name, :kcal, :servings, :entryId, :status)
                """.trimIndent(),
                content.meals.map {
                    MapSqlParameterSource()
                        .addValue("userId", userId.value).addValue("planId", planId).addValue("date", it.date).addValue("slot", it.slot.name)
                        .addValue("recipeId", it.recipeId).addValue("name", it.recipeName).addValue("kcal", it.kcalPerServing?.let { k -> BigDecimal.valueOf(k) })
                        .addValue("servings", it.servings).addValue("entryId", it.mealieEntryId).addValue("status", it.mealieStatus.name)
                }.toTypedArray(),
            )
        }
        return true
    }

    override fun fail(userId: UserId, planId: Long, now: Instant) {
        jdbc.update(
            "UPDATE week_plan SET status = 'FAILED', updated_at = :now WHERE user_id = :userId AND id = :id AND status = 'GENERATING'",
            mapOf("userId" to userId.value, "id" to planId, "now" to now.toUtc()),
        )
    }

    override fun markStarted(userId: UserId, planId: Long, now: Instant): Boolean = jdbc.update(
        "UPDATE week_plan SET started_at = :now, updated_at = :now WHERE user_id = :userId AND id = :id AND status = 'GENERATING'",
        mapOf("userId" to userId.value, "id" to planId, "now" to now.toUtc()),
    ) > 0

    override fun failStale(userId: UserId, startedBefore: Instant, now: Instant): Int = jdbc.update(
        "UPDATE week_plan SET status = 'FAILED', updated_at = :now WHERE user_id = :userId AND status = 'GENERATING' AND started_at < :cutoff",
        mapOf("userId" to userId.value, "now" to now.toUtc(), "cutoff" to startedBefore.toUtc()),
    )

    override fun failUnfinished(userId: UserId, createdBefore: Instant, now: Instant): Int = jdbc.update(
        "UPDATE week_plan SET status = 'FAILED', updated_at = :now WHERE user_id = :userId AND status = 'GENERATING' AND created_at < :cutoff",
        mapOf("userId" to userId.value, "now" to now.toUtc(), "cutoff" to createdBefore.toUtc()),
    )

    /** Locks the rows by id first, the order of [acceptProposal], so the two wait for each other instead of deadlocking. Only inside a transaction. */
    private fun expireOpenProposals(userId: UserId, planId: Long, now: Instant) {
        jdbc.queryForList(
            "SELECT id FROM coach_proposal WHERE user_id = :userId AND plan_id = :planId AND status = 'OPEN' ORDER BY id FOR UPDATE",
            mapOf("userId" to userId.value, "planId" to planId), Long::class.java,
        )
        jdbc.update(
            "UPDATE coach_proposal SET status = 'EXPIRED', resolved_at = :now WHERE user_id = :userId AND plan_id = :planId AND status = 'OPEN'",
            mapOf("userId" to userId.value, "planId" to planId, "now" to now.toUtc()),
        )
    }

    @Transactional
    override fun accept(userId: UserId, planId: Long, now: Instant): AcceptResult? {
        val week = jdbc.query(
            "SELECT week_start FROM week_plan WHERE user_id = :userId AND id = :id AND status = 'DRAFT' FOR UPDATE",
            mapOf("userId" to userId.value, "id" to planId),
        ) { rs, _ -> checkNotNull(rs.localDateOrNull("week_start")) }.firstOrNull() ?: return null
        val previous = jdbc.queryForList(
            "SELECT id FROM week_plan WHERE user_id = :userId AND week_start = :week AND status = 'ACCEPTED'",
            mapOf("userId" to userId.value, "week" to week), Long::class.java,
        )
        val stale = previous.flatMap { old ->
            jdbc.queryForList(
                "SELECT mealie_entry_id FROM planned_meal WHERE user_id = :userId AND plan_id = :planId AND mealie_entry_id IS NOT NULL ORDER BY id",
                mapOf("userId" to userId.value, "planId" to old), String::class.java,
            ).filterNotNull()
        }
        previous.filterNotNull().forEach { expireOpenProposals(userId, it, now) }
        jdbc.update(
            "UPDATE week_plan SET status = 'ARCHIVED', updated_at = :now WHERE user_id = :userId AND week_start = :week AND status = 'ACCEPTED'",
            mapOf("userId" to userId.value, "week" to week, "now" to now.toUtc()),
        )
        jdbc.update(
            """
            UPDATE week_plan SET status = 'ACCEPTED', accepted_at = :now, updated_at = :now,
                   mealie_sync = CASE WHEN EXISTS (SELECT 1 FROM planned_meal WHERE user_id = :userId AND plan_id = :id) THEN 'PENDING' ELSE 'NONE' END
            WHERE user_id = :userId AND id = :id
            """.trimIndent(),
            mapOf("userId" to userId.value, "id" to planId, "now" to now.toUtc()),
        )
        jdbc.update(
            "UPDATE planned_meal SET mealie_status = 'PENDING' WHERE user_id = :userId AND plan_id = :id",
            mapOf("userId" to userId.value, "id" to planId),
        )
        // ADR 0025 A17 b: the fixed sessions the person skipped (or did) while the week had no plan become the status of the matching
        // fixed plan rows, and only those overrides go; from here on the plan rows carry the status. A skip with no matching row (the
        // planner left a past or skipped session out) stays, so it is back when the plan is discarded and the week has no plan again
        // (A18). Only a row the person has not touched yet takes the override.
        jdbc.update(
            """
            WITH applied AS (
              UPDATE planned_workout w SET status = o.status, status_manual = true
              FROM plan_override o
              WHERE w.user_id = :userId AND w.plan_id = :id AND w.fixed AND w.status IN ('PLANNED', 'MOVED')
                AND o.user_id = w.user_id AND o.kind = 'FIXED_SKIPPED' AND o.on_date = w.plan_date AND o.fixed_start = w.start_time
              RETURNING o.id
            )
            DELETE FROM plan_override WHERE user_id = :userId AND id IN (SELECT id FROM applied)
            """.trimIndent(),
            mapOf("userId" to userId.value, "id" to planId),
        )
        return AcceptResult(stale, previous.filterNotNull())
    }

    @Transactional
    override fun discard(userId: UserId, planId: Long, now: Instant): Boolean {
        val status = jdbc.query(
            "SELECT status FROM week_plan WHERE user_id = :userId AND id = :id FOR UPDATE",
            mapOf("userId" to userId.value, "id" to planId),
        ) { rs, _ -> rs.getString("status") }.firstOrNull()
        if (status == null || status == "ARCHIVED" || status == "DISCARDED") return false
        jdbc.update(
            "UPDATE week_plan SET status = 'DISCARDED', updated_at = :now WHERE user_id = :userId AND id = :id",
            mapOf("userId" to userId.value, "id" to planId, "now" to now.toUtc()),
        )
        expireOpenProposals(userId, planId, now)
        return true
    }

    /** One statement, so an accept at the same moment wins or loses as a whole. A DRAFT has no proposals to expire. */
    override fun discardDraft(userId: UserId, planId: Long, now: Instant): Boolean = jdbc.update(
        "UPDATE week_plan SET status = 'DISCARDED', updated_at = :now WHERE user_id = :userId AND id = :id AND status = 'DRAFT'",
        mapOf("userId" to userId.value, "id" to planId, "now" to now.toUtc()),
    ) > 0

    override fun discardGenerating(userId: UserId, planId: Long, now: Instant): Boolean = jdbc.update(
        "UPDATE week_plan SET status = 'DISCARDED', updated_at = :now WHERE user_id = :userId AND id = :id AND status = 'GENERATING'",
        mapOf("userId" to userId.value, "id" to planId, "now" to now.toUtc()),
    ) > 0

    /**
     * ADR 0051 H25. The plan row is locked first: a status that is being written holds it ([liveWorkout]), and so does an accept or a discard. An accept of a
     * change proposal holds the proposal instead, which the expiry waits for. Whatever they committed is seen by the reads after them. A draft that starts at
     * the same moment meets the unique index of the open plan of a week, and that exception has to end the transaction first.
     */
    override fun reopen(userId: UserId, planId: Long, answer: ProposalAnswer, answeredFrom: Instant, answeredTo: Instant, now: Instant): ReopenResult = try {
        checkNotNull(
            transaction.execute { tx ->
                val result = reopenLocked(userId, planId, answer, answeredFrom, answeredTo, now)
                if (result != ReopenResult.REOPENED) tx.setRollbackOnly()
                result
            },
        )
    } catch (_: DuplicateKeyException) {
        ReopenResult.DRAFT_EXISTS
    }

    @Suppress("ReturnCount", "LongParameterList") // the order of the refusals is the contract (ADR 0051 section 6.3)
    private fun reopenLocked(userId: UserId, planId: Long, answer: ProposalAnswer, answeredFrom: Instant, answeredTo: Instant, now: Instant): ReopenResult {
        val plan = jdbc.query(
            "SELECT $planColumns FROM week_plan WHERE user_id = :userId AND id = :id FOR UPDATE",
            mapOf("userId" to userId.value, "id" to planId),
        ) { rs, _ -> plan(rs) }.firstOrNull() ?: return ReopenResult.NOT_FOUND
        val (last, answeredAt) = when (plan.status) {
            PlanStatus.DRAFT -> return ReopenResult.ALREADY_OPEN
            PlanStatus.ACCEPTED -> ProposalAnswer.TAKEN to plan.acceptedAt
            PlanStatus.DISCARDED -> ProposalAnswer.SKIPPED to plan.updatedAt
            else -> return ReopenResult.UNDO_OVER
        }
        if (last != answer) return ReopenResult.ANSWERED_AGAIN
        if (answeredAt == null || answeredAt < answeredFrom || answeredAt >= answeredTo) return ReopenResult.UNDO_OVER
        val params = mapOf("userId" to userId.value, "id" to planId, "week" to plan.weekStart, "now" to now.toUtc())
        if (exists("SELECT 1 FROM week_plan WHERE user_id = :userId AND week_start = :week AND id <> :id AND status IN ('GENERATING', 'DRAFT', 'ACCEPTED')", params)) return ReopenResult.DRAFT_EXISTS
        expireOpenProposals(userId, planId, now)
        val happened = """
            SELECT 1 FROM planned_workout WHERE user_id = :userId AND plan_id = :id AND (status <> 'PLANNED' OR moved OR activity_id IS NOT NULL)
            UNION ALL
            SELECT 1 FROM coach_proposal WHERE user_id = :userId AND plan_id = :id AND status = 'ACCEPTED'
        """.trimIndent()
        if (exists(happened, params)) return ReopenResult.PLAN_IN_USE
        jdbc.update("UPDATE week_plan SET status = 'DISCARDED', updated_at = :now WHERE user_id = :userId AND week_start = :week AND status = 'FAILED'", params)
        jdbc.update("UPDATE week_plan SET status = 'DRAFT', accepted_at = NULL, mealie_sync = 'NONE', updated_at = :now WHERE user_id = :userId AND id = :id", params)
        jdbc.update("UPDATE week_message SET tapped_at = COALESCE(tapped_at, :now) WHERE user_id = :userId AND plan_id = :id", params)
        return ReopenResult.REOPENED
    }

    private fun exists(select: String, params: Map<String, Any>): Boolean = jdbc.queryForObject("SELECT EXISTS ($select)", params, Boolean::class.java) == true

    // ---------------------------------------------------------------------------------------------- workouts

    private val workoutColumns = "id, plan_date, kind, title, intensity, start_time, minutes, why, status, status_manual, activity_id, adjusted_by, fixed, moved, workout_id"

    private fun workout(rs: ResultSet) = PlanWorkout(
        id = rs.getLong("id"),
        date = checkNotNull(rs.localDateOrNull("plan_date")),
        kind = PlannedKind.valueOf(rs.getString("kind")),
        title = rs.getString("title"),
        intensity = Intensity.valueOf(rs.getString("intensity")),
        start = checkNotNull(rs.getObject("start_time", LocalTime::class.java)),
        minutes = rs.getInt("minutes"),
        why = rs.getString("why"),
        status = WorkoutStatus.valueOf(rs.getString("status")),
        statusManual = rs.getBoolean("status_manual"),
        activityId = rs.longOrNull("activity_id"),
        adjustedBy = (rs.getArray("adjusted_by")?.array as? Array<*>)?.filterIsInstance<String>().orEmpty(),
        fixed = rs.getBoolean("fixed"),
        moved = rs.getBoolean("moved"),
        workoutId = rs.longOrNull("workout_id"),
    )

    private fun workoutParams(userId: UserId, planId: Long, w: PlanWorkout) = MapSqlParameterSource()
        .addValue("userId", userId.value).addValue("planId", planId).addValue("date", w.date).addValue("kind", w.kind.name)
        .addValue("title", w.title).addValue("intensity", w.intensity.name).addValue("start", w.start).addValue("minutes", w.minutes)
        .addValue("why", w.why).addValue("status", w.status.name).addValue("manual", w.statusManual).addValue("activityId", w.activityId)
        .addValue("adjustedBy", w.adjustedBy.toTypedArray()).addValue("fixed", w.fixed).addValue("moved", w.moved).addValue("workoutId", w.workoutId)

    override fun workouts(userId: UserId, planId: Long): List<PlanWorkout> = jdbc.query(
        "SELECT $workoutColumns FROM planned_workout WHERE user_id = :userId AND plan_id = :planId ORDER BY plan_date, start_time, id",
        mapOf("userId" to userId.value, "planId" to planId),
    ) { rs, _ -> workout(rs) }

    override fun workout(userId: UserId, workoutId: Long): StoredWorkout? {
        val row = jdbc.query(
            "SELECT $workoutColumns, plan_id FROM planned_workout WHERE user_id = :userId AND id = :id",
            mapOf("userId" to userId.value, "id" to workoutId),
        ) { rs, _ -> workout(rs) to rs.getLong("plan_id") }.firstOrNull() ?: return null
        val status = jdbc.queryForList(
            "SELECT status FROM week_plan WHERE user_id = :userId AND id = :id",
            mapOf("userId" to userId.value, "id" to row.second), String::class.java,
        ).firstOrNull() ?: return null
        return StoredWorkout(row.first, row.second, PlanStatus.valueOf(status))
    }

    /** The ACCEPTED plan of a workout, held until the write is in: an undo locks that row first, so it waits for the write and then sees it (ADR 0051 H25). */
    private val liveWorkout = """
        WITH live AS (
          SELECT p.id FROM week_plan p JOIN planned_workout w ON w.user_id = p.user_id AND w.plan_id = p.id
          WHERE p.user_id = :userId AND w.id = :id AND p.status = 'ACCEPTED' FOR SHARE OF p
        )
    """.trimIndent()

    override fun setWorkoutStatus(userId: UserId, workoutId: Long, status: WorkoutStatus): Boolean = jdbc.update(
        """
        $liveWorkout
        UPDATE planned_workout SET status = :status, status_manual = true,
               activity_id = CASE WHEN :status = 'PLANNED' THEN NULL ELSE activity_id END
        WHERE user_id = :userId AND id = :id AND plan_id IN (SELECT id FROM live)
        """.trimIndent(),
        mapOf("userId" to userId.value, "id" to workoutId, "status" to status.name),
    ) > 0

    override fun matchWorkout(userId: UserId, workoutId: Long, status: WorkoutStatus, activityId: Long?): Boolean = jdbc.update(
        """
        $liveWorkout
        UPDATE planned_workout SET status = :status, activity_id = :activityId
        WHERE user_id = :userId AND id = :id AND status_manual = false AND plan_id IN (SELECT id FROM live)
        """.trimIndent(),
        mapOf("userId" to userId.value, "id" to workoutId, "status" to status.name, "activityId" to activityId),
    ) > 0

    // ------------------------------------------------------------------------------------------------ meals

    private fun meal(rs: ResultSet) = PlanMeal(
        id = rs.getLong("id"),
        date = checkNotNull(rs.localDateOrNull("plan_date")),
        slot = MealSlot.valueOf(rs.getString("slot")),
        recipeId = rs.getString("recipe_id"),
        recipeName = rs.getString("recipe_name"),
        kcalPerServing = rs.getBigDecimal("kcal_per_serving")?.toDouble(),
        servings = rs.getInt("servings"),
        mealieEntryId = rs.getString("mealie_entry_id"),
        mealieStatus = MealieSync.valueOf(rs.getString("mealie_status")),
    )

    override fun meals(userId: UserId, planId: Long): List<PlanMeal> = jdbc.query(
        """
        SELECT id, plan_date, slot, recipe_id, recipe_name, kcal_per_serving, servings, mealie_entry_id, mealie_status
        FROM planned_meal WHERE user_id = :userId AND plan_id = :planId ORDER BY plan_date, id
        """.trimIndent(),
        mapOf("userId" to userId.value, "planId" to planId),
    ) { rs, _ -> meal(rs) }

    override fun saveMeal(userId: UserId, meal: PlanMeal) {
        jdbc.update(
            "UPDATE planned_meal SET mealie_entry_id = :entryId, mealie_status = :status WHERE user_id = :userId AND id = :id",
            mapOf("userId" to userId.value, "id" to meal.id, "entryId" to meal.mealieEntryId, "status" to meal.mealieStatus.name),
        )
    }

    override fun markMealsPending(userId: UserId, planId: Long): Boolean = jdbc.update(
        "UPDATE planned_meal SET mealie_status = 'PENDING' WHERE user_id = :userId AND plan_id = :planId AND mealie_status <> 'DONE'",
        mapOf("userId" to userId.value, "planId" to planId),
    ) > 0

    override fun setMealieSync(userId: UserId, planId: Long, state: MealieSync) {
        jdbc.update(
            "UPDATE week_plan SET mealie_sync = :state WHERE user_id = :userId AND id = :id AND status = 'ACCEPTED'",
            mapOf("userId" to userId.value, "id" to planId, "state" to state.name),
        )
    }

    // -------------------------------------------------------------------------------------------- proposals

    private val proposalColumns = """
        id, plan_id, workout_id, trigger_id, status, source, change_intensity, change_kind, change_start, change_minutes, change_rest, change_date, why, created_at, resolved_at
    """.trimIndent()

    private fun proposal(rs: ResultSet) = Proposal(
        id = rs.getLong("id"),
        planId = rs.getLong("plan_id"),
        workoutId = rs.getLong("workout_id"),
        trigger = ProposalTrigger.valueOf(rs.getString("trigger_id")),
        status = ProposalStatus.valueOf(rs.getString("status")),
        source = PlanSource.valueOf(rs.getString("source")),
        change = ProposalChange(
            intensity = rs.getString("change_intensity")?.let { Intensity.valueOf(it) },
            kind = rs.getString("change_kind")?.let { PlannedKind.valueOf(it) },
            start = rs.getObject("change_start", LocalTime::class.java),
            minutes = rs.intOrNull("change_minutes"),
            rest = rs.getBoolean("change_rest"),
            date = rs.localDateOrNull("change_date"),
        ),
        why = rs.getString("why"),
        createdAt = checkNotNull(rs.instantOrNull("created_at")),
        resolvedAt = rs.instantOrNull("resolved_at"),
    )

    override fun proposals(userId: UserId, planId: Long, status: ProposalStatus?): List<Proposal> = jdbc.query(
        """
        SELECT $proposalColumns FROM coach_proposal
        WHERE user_id = :userId AND plan_id = :planId AND (CAST(:status AS text) IS NULL OR status = :status) ORDER BY id
        """.trimIndent(),
        mapOf("userId" to userId.value, "planId" to planId, "status" to status?.name),
    ) { rs, _ -> proposal(rs) }

    override fun proposal(userId: UserId, id: Long): Proposal? = jdbc.query(
        "SELECT $proposalColumns FROM coach_proposal WHERE user_id = :userId AND id = :id",
        mapOf("userId" to userId.value, "id" to id),
    ) { rs, _ -> proposal(rs) }.firstOrNull()

    override fun proposalsOfWorkout(userId: UserId, workoutId: Long): List<Proposal> = jdbc.query(
        "SELECT $proposalColumns FROM coach_proposal WHERE user_id = :userId AND workout_id = :workoutId ORDER BY id",
        mapOf("userId" to userId.value, "workoutId" to workoutId),
    ) { rs, _ -> proposal(rs) }

    override fun insertProposal(userId: UserId, proposal: Proposal): Long? = jdbc.queryForList(
        """
        INSERT INTO coach_proposal (user_id, plan_id, workout_id, trigger_id, status, source, change_intensity, change_kind, change_start,
                                    change_minutes, change_rest, change_date, why, created_at)
        VALUES (:userId, :planId, :workoutId, :trigger, 'OPEN', :source, :intensity, :kind, :start, :minutes, :rest, :date, :why, :now)
        ON CONFLICT (user_id, workout_id) WHERE status = 'OPEN' DO NOTHING
        RETURNING id
        """.trimIndent(),
        mapOf(
            "userId" to userId.value, "planId" to proposal.planId, "workoutId" to proposal.workoutId, "trigger" to proposal.trigger.name,
            "source" to proposal.source.name, "intensity" to proposal.change.intensity?.name, "kind" to proposal.change.kind?.name,
            "start" to proposal.change.start, "minutes" to proposal.change.minutes, "rest" to proposal.change.rest, "date" to proposal.change.date, "why" to proposal.why,
            "now" to proposal.createdAt.toUtc(),
        ),
        Long::class.java,
    ).firstOrNull()

    override fun resolveProposal(userId: UserId, id: Long, status: ProposalStatus, now: Instant): Boolean = jdbc.update(
        "UPDATE coach_proposal SET status = :status, resolved_at = :now WHERE user_id = :userId AND id = :id AND status = 'OPEN'",
        mapOf("userId" to userId.value, "id" to id, "status" to status.name, "now" to now.toUtc()),
    ) > 0

    override fun markOneVoice(userId: UserId, proposalId: Long, kind: OneVoiceKind): Boolean = jdbc.update(
        """
        UPDATE coach_proposal SET one_voice = :kind
        WHERE user_id = :userId AND id = :id AND (one_voice IS NULL OR (one_voice = 'AGREE' AND CAST(:kind AS text) <> 'AGREE'))
        """.trimIndent(),
        mapOf("userId" to userId.value, "id" to proposalId, "kind" to kind.name),
    ) > 0 && kind != OneVoiceKind.AGREE

    @Transactional
    override fun acceptProposal(userId: UserId, id: Long, changed: PlanWorkout, now: Instant): Boolean {
        // Every OPEN proposal of that day is locked in the same order (by id) before anything is resolved, so two accepts on
        // one day wait for each other instead of deadlocking (R27). A move (R44.5) changes two days: the OPEN proposals of the
        // item's old day AND of its new day are locked in ONE statement, so two accepts that touch a common day still queue.
        val oldDate = jdbc.queryForList(
            "SELECT plan_date FROM planned_workout WHERE user_id = :userId AND id = :wid",
            mapOf("userId" to userId.value, "wid" to changed.id), LocalDate::class.java,
        ).firstOrNull() ?: return false
        // R44.10.2: an OPEN move that wants one of these days (change_date) touches that day too, so two moves onto one day share
        // rows and the second finds its card EXPIRED.
        jdbc.queryForList(
            """
            SELECT id FROM coach_proposal
            WHERE user_id = :userId AND status = 'OPEN' AND (change_date IN (:oldDate, :date) OR workout_id IN (
                SELECT id FROM planned_workout
                WHERE user_id = :userId AND plan_date IN (:oldDate, :date) AND plan_id IN (SELECT plan_id FROM planned_workout WHERE user_id = :userId AND id = :wid)
            ))
            ORDER BY id FOR UPDATE
            """.trimIndent(),
            mapOf("userId" to userId.value, "oldDate" to oldDate, "date" to changed.date, "wid" to changed.id), Long::class.java,
        )
        if (!resolveProposal(userId, id, ProposalStatus.ACCEPTED, now)) return false
        // Only what the proposal can change. MOVED, `moved` and the G7 mark only when THIS proposal changes the start or the
        // date (the old values are still visible on the right-hand side of the same UPDATE); the user's status stays otherwise.
        jdbc.update(
            """
            UPDATE planned_workout SET intensity = :intensity, kind = :kind, start_time = :start, minutes = :minutes, plan_date = :date,
                   status = CASE WHEN (start_time <> :start OR plan_date <> :date) AND status IN ('PLANNED', 'MOVED') THEN 'MOVED' ELSE status END,
                   moved = (moved OR start_time <> :start OR plan_date <> :date),
                   adjusted_by = CASE WHEN :g7 AND (start_time <> :start OR plan_date <> :date) AND NOT ('G7' = ANY (adjusted_by)) THEN array_append(adjusted_by, 'G7') ELSE adjusted_by END
            WHERE user_id = :userId AND id = :id
            """.trimIndent(),
            mapOf(
                "userId" to userId.value, "id" to changed.id, "intensity" to changed.intensity.name, "kind" to changed.kind.name,
                "start" to changed.start, "minutes" to changed.minutes, "date" to changed.date, "g7" to ("G7" in changed.adjustedBy),
            ),
        )
        // The week changed: the other open suggestions of that day were made against the old one (R26.4).
        jdbc.update(
            """
            UPDATE coach_proposal SET status = 'EXPIRED', resolved_at = :now
            WHERE user_id = :userId AND status = 'OPEN' AND id <> :proposalId AND (change_date IN (:oldDate, :date) OR workout_id IN (
                SELECT id FROM planned_workout
                WHERE user_id = :userId AND plan_date IN (:oldDate, :date) AND plan_id IN (SELECT plan_id FROM planned_workout WHERE user_id = :userId AND id = :id)
            ))
            """.trimIndent(),
            mapOf("userId" to userId.value, "id" to changed.id, "proposalId" to id, "oldDate" to oldDate, "date" to changed.date, "now" to now.toUtc()),
        )
        return true
    }
}
