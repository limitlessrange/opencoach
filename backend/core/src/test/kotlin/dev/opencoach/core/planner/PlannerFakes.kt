package dev.opencoach.core.planner

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.bodycoach.OpenSpot
import dev.opencoach.core.call.CallLevel
import dev.opencoach.core.checkin.CheckIn
import dev.opencoach.core.checkin.port.CheckinRepository
import dev.opencoach.core.coach.FakeLanguageModel
import dev.opencoach.core.coach.FakeLanguageModels
import dev.opencoach.core.food.FixedMealSource
import dev.opencoach.core.model.DateRange
import dev.opencoach.core.model.UserId
import dev.opencoach.core.onboarding.CoachSwitch
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.MealSlot
import dev.opencoach.core.plan.MealieSync
import dev.opencoach.core.plan.OneVoiceKind
import dev.opencoach.core.plan.PlanContent
import dev.opencoach.core.plan.PlanMeal
import dev.opencoach.core.plan.PlanSource
import dev.opencoach.core.plan.PlanStatus
import dev.opencoach.core.plan.PlanWorkout
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.plan.Proposal
import dev.opencoach.core.plan.ProposalStatus
import dev.opencoach.core.plan.WeekPlan
import dev.opencoach.core.plan.WorkoutStatus
import dev.opencoach.core.plan.port.MealieRecipe
import dev.opencoach.core.plan.port.MealieRecipeQueries
import dev.opencoach.core.planner.port.AcceptResult
import dev.opencoach.core.planner.port.BusyInterval
import dev.opencoach.core.planner.port.CalendarBusyQueries
import dev.opencoach.core.planner.port.CoachStatus
import dev.opencoach.core.planner.port.CoachStatusQueries
import dev.opencoach.core.planner.port.MealPlanWriter
import dev.opencoach.core.planner.port.MealieWriteException
import dev.opencoach.core.planner.port.OverrideKind
import dev.opencoach.core.planner.port.OverrideSession
import dev.opencoach.core.planner.port.PlanOverride
import dev.opencoach.core.planner.port.PlanOverrideRepository
import dev.opencoach.core.planner.port.StoredWorkout
import dev.opencoach.core.planner.port.WeekPlanRepository
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.profile.CoachProfiles
import dev.opencoach.core.profile.ProfileReads
import dev.opencoach.core.profile.port.CoachProfileRepository
import dev.opencoach.core.shared.LanguageModel
import dev.opencoach.core.weight.WeightService
import dev.opencoach.core.weight.port.WeightQueries
import dev.opencoach.core.weight.port.WeightReading
import dev.opencoach.core.workout.FakeWorkoutQueries
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

/** The Sunday before the planned week; every test plan is for 2026-W49 (Monday 2026-11-30). */
val SUNDAY: LocalDate = LocalDate.parse("2026-11-29")
val WEEK: LocalDate = LocalDate.parse("2026-11-30")
val ZONE: ZoneId = ZoneOffset.UTC

fun day(offset: Int): LocalDate = WEEK.plusDays(offset.toLong())

fun instantAt(date: LocalDate, time: String): Instant = date.atTime(LocalTime.parse(time)).toInstant(ZoneOffset.UTC)

class MutableTestClock(var now: Instant) : Clock() {
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId): Clock = this
    override fun instant(): Instant = now
}

/** Sunday 12:00 by default: the whole planned week is in the future. */
fun clockAt(date: LocalDate = SUNDAY, time: String = "12:00") = MutableTestClock(instantAt(date, time))

fun workout(
    date: LocalDate,
    kind: PlannedKind = PlannedKind.RUN,
    intensity: Intensity = Intensity.NORMAL,
    start: String = "18:00",
    minutes: Int = 45,
    why: String? = "because",
    title: String = kind.name,
    id: Long = 0,
    status: WorkoutStatus = WorkoutStatus.PLANNED,
    fixed: Boolean = false,
) = PlanWorkout(id = id, date = date, kind = kind, title = title, intensity = intensity, start = LocalTime.parse(start), minutes = minutes, why = why, status = status, fixed = fixed)

fun content(vararg workouts: PlanWorkout, meals: List<PlanMeal> = emptyList(), source: PlanSource = PlanSource.MODEL) =
    PlanContent(source, null, "focus", workouts.toList(), meals)

val SOUP = MealieRecipe("r-soup", "soup", "Linzensoep", listOf("veg"), 420.0)
val CURRY = MealieRecipe("r-curry", "curry", "Curry", emptyList(), null)

fun guard(
    today: LocalDate = SUNDAY,
    now: String = "12:00",
    callLevel: CallLevel? = null,
    weekWatch: Boolean = false,
    spots: List<OpenSpot> = emptyList(),
    loadRatio: Double? = null,
    profile: CoachProfile = CoachProfile(),
    busy: Map<LocalDate, DayBusy> = emptyMap(),
    recipes: List<MealieRecipe> = listOf(SOUP, CURRY),
) = GuardrailInput(WEEK, today, LocalTime.parse(now), callLevel, weekWatch, spots, loadRatio, profile, busy, recipes.associateBy { it.id })

fun busy(date: LocalDate, from: String, to: String) = date to DayBusy(listOf(LocalSpan(LocalTime.parse(from), LocalTime.parse(to))), false)

fun signals(
    today: LocalDate = SUNDAY,
    callLevel: CallLevel? = null,
    weekVerdict: dev.opencoach.core.fitness.WeekVerdict? = null,
    loadRatio: Double? = null,
    energyToday: Int? = null,
    spots: List<OpenSpot> = emptyList(),
) = PlannerSignals(today, callLevel, emptyList(), weekVerdict, loadRatio, null, null, energyToday, emptyList(), spots, emptyList())

class FakeSignals(var current: PlannerSignals = signals()) : PlannerSignalSource {
    /** How often the signals were computed (the real source runs a dozen queries per call). */
    var calls = 0
        private set

    override fun signals(userId: UserId): PlannerSignals {
        calls++
        return current
    }
}

class FakeCalendar : CalendarBusyQueries {
    val intervals = mutableListOf<BusyInterval>()
    var reads = 0
        private set

    override fun busy(userId: UserId, from: Instant, to: Instant): List<BusyInterval> {
        reads++
        return intervals.filter { it.start < to && it.end > from }
    }
}

class FakeRecipes(var recipes: List<MealieRecipe> = listOf(SOUP, CURRY)) : MealieRecipeQueries {
    var reads = 0
        private set

    override fun recipes(userId: UserId): List<MealieRecipe> {
        reads++
        return recipes
    }

    /** The id lists asked for, so a test can see that a screen loads only the recipes it shows. */
    val idReads = mutableListOf<Collection<String>>()

    override fun recipes(userId: UserId, ids: Collection<String>): List<MealieRecipe> {
        idReads += ids
        return recipes.filter { it.id in ids }
    }
}

class FakeWeightQueries : WeightQueries {
    override fun readings(userId: UserId, from: LocalDate, to: LocalDate): List<WeightReading> = emptyList()
    override fun latest(userId: UserId, upTo: LocalDate): WeightReading? = null
    override fun garminGoalGrams(userId: UserId): Double? = null
}

/** Also what `food` and `onboarding` read of the profile, mapped by the real [ProfileReads]. */
class FakeProfiles : CoachProfileRepository, FixedMealSource, CoachSwitch {
    val rows = mutableMapOf<UserId, CoachProfile>()

    /** What a feature gets that also changes a part of the profile. */
    val changes get() = CoachProfiles(this)
    override fun find(userId: UserId) = rows[userId]
    override fun fixedMeals(userId: UserId) = ProfileReads(this).fixedMeals(userId)
    override fun coachOn(userId: UserId) = ProfileReads(this).coachOn(userId)
    override fun save(userId: UserId, profile: CoachProfile, now: Instant) {
        rows[userId] = profile.copy(setupDismissedAt = rows[userId]?.setupDismissedAt)
    }
    override fun patch(userId: UserId, profile: CoachProfile, fields: Set<String>, now: Instant) {
        rows[userId] = (rows[userId] ?: CoachProfile()).withFieldsOf(profile, fields)
    }
    override fun saveLanguage(userId: UserId, language: String, now: Instant) {
        rows[userId] = (rows[userId] ?: CoachProfile()).copy(language = language)
    }
}

class FakeCheckins : CheckinRepository {
    val rows = mutableMapOf<Pair<UserId, LocalDate>, CheckIn>()
    override fun upsert(userId: UserId, checkIn: CheckIn) { rows[userId to checkIn.date] = checkIn }
    override fun find(userId: UserId, date: LocalDate) = rows[userId to date]
    override fun range(userId: UserId, range: DateRange) = rows.filterKeys { it.first == userId && it.second in range.start..range.end }.values.sortedBy { it.date }
}

class FakeMealWriter : MealPlanWriter {
    val created = mutableListOf<Triple<LocalDate, MealSlot, String>>()
    val deleted = mutableListOf<String>()
    var failFor: Set<String> = emptySet()

    /** Runs after each created entry (a test discards the plan while the sync is writing). */
    var afterCreate: (Int) -> Unit = {}
    override fun createEntry(userId: UserId, date: LocalDate, slot: MealSlot, recipeId: String): String {
        if (recipeId in failFor) throw MealieWriteException(MealieWriteException.Reason.UNREACHABLE)
        created += Triple(date, slot, recipeId)
        afterCreate(created.size)
        return "entry-${created.size}"
    }
    override fun deleteEntry(userId: UserId, entryId: String) { deleted += entryId }
}

class FakeCoachStatus(var status: CoachStatus = CoachStatus("fake", "Fake", available = true, enabled = true)) : CoachStatusQueries {
    override fun status(userId: UserId) = status
}

/** In-memory [WeekPlanRepository] with the unique rules of V16 (one GENERATING/DRAFT and one ACCEPTED per week, one OPEN proposal per workout). */
class FakeWeekPlans : WeekPlanRepository {
    private class Stored(var plan: WeekPlan, var startedAt: Instant? = null, var workouts: MutableList<PlanWorkout> = mutableListOf(), var meals: MutableList<PlanMeal> = mutableListOf())

    private val plans = mutableMapOf<Pair<UserId, Long>, Stored>()
    private val proposals = mutableMapOf<Pair<UserId, Long>, Proposal>()
    private var nextId = 1L
    private var nextWorkoutId = 100L
    private var nextMealId = 500L
    private var nextProposalId = 900L

    private fun stored(userId: UserId, id: Long) = plans[userId to id]

    override fun plan(userId: UserId, id: Long) = stored(userId, id)?.plan

    override fun plansOfWeek(userId: UserId, weekStart: LocalDate) = plans.filterKeys { it.first == userId }.values.map { it.plan }
        .filter { it.weekStart == weekStart && it.status in setOf(PlanStatus.GENERATING, PlanStatus.DRAFT, PlanStatus.FAILED, PlanStatus.ACCEPTED) }.sortedBy { it.id }

    override fun createGenerating(userId: UserId, weekStart: LocalDate, now: Instant): Long? {
        val ofWeek = plans.filterKeys { it.first == userId }.values.filter { it.plan.weekStart == weekStart }
        if (ofWeek.any { it.plan.status == PlanStatus.GENERATING || it.plan.status == PlanStatus.DRAFT }) return null
        ofWeek.filter { it.plan.status == PlanStatus.FAILED }.forEach { it.plan = it.plan.copy(status = PlanStatus.DISCARDED) }
        val id = nextId++
        plans[userId to id] = Stored(WeekPlan(id, weekStart, PlanStatus.GENERATING, null, null, "", MealieSync.NONE, now, null))
        return id
    }

    override fun complete(userId: UserId, planId: Long, content: PlanContent, now: Instant): Boolean {
        val s = stored(userId, planId) ?: return false
        if (s.plan.status != PlanStatus.GENERATING) return false
        s.plan = s.plan.copy(status = PlanStatus.DRAFT, source = content.source, fallbackReason = content.fallbackReason, focus = content.focus)
        s.workouts = content.workouts.map { it.copy(id = nextWorkoutId++) }.toMutableList()
        s.meals = content.meals.map { it.copy(id = nextMealId++) }.toMutableList()
        return true
    }

    override fun fail(userId: UserId, planId: Long, now: Instant) {
        stored(userId, planId)?.let { if (it.plan.status == PlanStatus.GENERATING) it.plan = it.plan.copy(status = PlanStatus.FAILED) }
    }

    override fun markStarted(userId: UserId, planId: Long, now: Instant): Boolean {
        val s = stored(userId, planId)?.takeIf { it.plan.status == PlanStatus.GENERATING } ?: return false
        s.startedAt = now
        return true
    }

    override fun failStale(userId: UserId, startedBefore: Instant, now: Instant): Int {
        failStaleCalls++
        val stale = plans.filterKeys { it.first == userId }.values.filter { it.plan.status == PlanStatus.GENERATING && (it.startedAt ?: Instant.MAX) < startedBefore }
        stale.forEach { it.plan = it.plan.copy(status = PlanStatus.FAILED) }
        return stale.size
    }

    override fun failUnfinished(userId: UserId, createdBefore: Instant, now: Instant): Int {
        val stale = plans.filterKeys { it.first == userId }.values.filter { it.plan.status == PlanStatus.GENERATING && it.plan.createdAt < createdBefore }
        stale.forEach { it.plan = it.plan.copy(status = PlanStatus.FAILED) }
        return stale.size
    }

    private fun expireOpenProposals(userId: UserId, planId: Long, now: Instant) {
        proposals.filterKeys { it.first == userId }.forEach { (key, p) ->
            if (p.planId == planId && p.status == ProposalStatus.OPEN) proposals[key] = p.copy(status = ProposalStatus.EXPIRED, resolvedAt = now)
        }
    }

    override fun accept(userId: UserId, planId: Long, now: Instant): AcceptResult? {
        val s = stored(userId, planId)?.takeIf { it.plan.status == PlanStatus.DRAFT } ?: return null
        val previous = plans.filterKeys { it.first == userId }.values.firstOrNull { it.plan.weekStart == s.plan.weekStart && it.plan.status == PlanStatus.ACCEPTED }
        val stale = previous?.meals?.mapNotNull { it.mealieEntryId }.orEmpty()
        previous?.let {
            it.plan = it.plan.copy(status = PlanStatus.ARCHIVED)
            expireOpenProposals(userId, it.plan.id, now)
        }
        val sync = if (s.meals.isEmpty()) MealieSync.NONE else MealieSync.PENDING
        s.meals = s.meals.map { it.copy(mealieStatus = sync) }.toMutableList()
        s.plan = s.plan.copy(status = PlanStatus.ACCEPTED, acceptedAt = now, mealieSync = sync)
        return AcceptResult(stale, listOfNotNull(previous?.plan?.id))
    }

    override fun discard(userId: UserId, planId: Long, now: Instant): Boolean {
        val s = stored(userId, planId)?.takeIf { it.plan.status !in setOf(PlanStatus.ARCHIVED, PlanStatus.DISCARDED) } ?: return false
        s.plan = s.plan.copy(status = PlanStatus.DISCARDED)
        expireOpenProposals(userId, planId, now)
        return true
    }

    /** Reads and writes counted for the tests that pin how often a screen or a turn goes to the tables. */
    var workoutReads = 0
        private set
    var failStaleCalls = 0
        private set

    override fun workouts(userId: UserId, planId: Long): List<PlanWorkout> {
        workoutReads++
        return stored(userId, planId)?.workouts.orEmpty().toList()
    }

    override fun workout(userId: UserId, workoutId: Long): StoredWorkout? =
        plans.filterKeys { it.first == userId }.values.firstNotNullOfOrNull { s -> s.workouts.firstOrNull { it.id == workoutId }?.let { StoredWorkout(it, s.plan.id, s.plan.status) } }

    private fun update(userId: UserId, id: Long, change: (PlanWorkout) -> PlanWorkout): Boolean {
        plans.filterKeys { it.first == userId }.values.forEach { s ->
            val i = s.workouts.indexOfFirst { it.id == id }
            if (i >= 0) {
                s.workouts[i] = change(s.workouts[i])
                return true
            }
        }
        return false
    }

    override fun setWorkoutStatus(userId: UserId, workoutId: Long, status: WorkoutStatus) {
        update(userId, workoutId) { it.copy(status = status, statusManual = true, activityId = if (status == WorkoutStatus.PLANNED) null else it.activityId) }
    }

    override fun matchWorkout(userId: UserId, workoutId: Long, status: WorkoutStatus, activityId: Long?): Boolean {
        val manual = workout(userId, workoutId)?.workout?.statusManual ?: return false
        if (manual) return false
        return update(userId, workoutId) { it.copy(status = status, activityId = activityId) }
    }

    /** Test helper: sets the activity of an item the way the matcher would, bypassing the manual guard. */
    fun linkActivity(userId: UserId, workoutId: Long, activityId: Long?) {
        update(userId, workoutId) { it.copy(activityId = activityId) }
    }

    override fun meals(userId: UserId, planId: Long) = stored(userId, planId)?.meals.orEmpty().toList()

    override fun saveMeal(userId: UserId, meal: PlanMeal) {
        plans.filterKeys { it.first == userId }.values.forEach { s ->
            val i = s.meals.indexOfFirst { it.id == meal.id }
            if (i >= 0) s.meals[i] = meal
        }
    }

    override fun setMealieSync(userId: UserId, planId: Long, state: MealieSync) {
        stored(userId, planId)?.let { it.plan = it.plan.copy(mealieSync = state) }
    }

    override fun proposals(userId: UserId, planId: Long, status: ProposalStatus?) =
        proposals.filterKeys { it.first == userId }.values.filter { it.planId == planId && (status == null || it.status == status) }.sortedBy { it.id }

    override fun proposal(userId: UserId, id: Long) = proposals[userId to id]

    override fun proposalsOfWorkout(userId: UserId, workoutId: Long) = proposals.filterKeys { it.first == userId }.values.filter { it.workoutId == workoutId }

    override fun insertProposal(userId: UserId, proposal: Proposal): Long? {
        if (proposalsOfWorkout(userId, proposal.workoutId).any { it.status == ProposalStatus.OPEN }) return null
        val id = nextProposalId++
        proposals[userId to id] = proposal.copy(id = id)
        return id
    }

    /** The one-voice kinds stored by [markOneVoice], by proposal id (ADR 0021 R43.3). */
    val oneVoice = mutableMapOf<Long, OneVoiceKind>()

    override fun markOneVoice(userId: UserId, proposalId: Long, kind: OneVoiceKind): Boolean {
        if (proposals[userId to proposalId] == null) return false
        val stored = oneVoice[proposalId]
        if (stored != null && !(stored == OneVoiceKind.AGREE && kind != OneVoiceKind.AGREE)) return false
        oneVoice[proposalId] = kind
        return kind != OneVoiceKind.AGREE
    }

    override fun resolveProposal(userId: UserId, id: Long, status: ProposalStatus, now: Instant): Boolean {
        val p = proposals[userId to id]?.takeIf { it.status == ProposalStatus.OPEN } ?: return false
        proposals[userId to id] = p.copy(status = status, resolvedAt = now)
        return true
    }

    override fun acceptProposal(userId: UserId, id: Long, changed: PlanWorkout, now: Instant): Boolean {
        if (!resolveProposal(userId, id, ProposalStatus.ACCEPTED, now)) return false
        val planId = workout(userId, changed.id)?.planId
        val oldDate = workout(userId, changed.id)?.workout?.date
        update(userId, changed.id) {
            val movedNow = changed.start != it.start || changed.date != it.date
            it.copy(
                date = changed.date, intensity = changed.intensity, kind = changed.kind, start = changed.start, minutes = changed.minutes,
                status = if (movedNow && (it.status == WorkoutStatus.PLANNED || it.status == WorkoutStatus.MOVED)) WorkoutStatus.MOVED else it.status,
                moved = it.moved || movedNow,
                adjustedBy = if ("G7" in changed.adjustedBy && movedNow) (it.adjustedBy + "G7").distinct() else it.adjustedBy,
            )
        }
        // The other open suggestions of that day were made against the old week.
        val sameDay = plans.filterKeys { it.first == userId }.values.filter { it.plan.id == planId }.flatMap { s -> s.workouts.filter { it.date == changed.date || it.date == oldDate }.map { it.id } }
        proposals.filterKeys { it.first == userId }.forEach { (key, p) ->
            if (p.status == ProposalStatus.OPEN && p.workoutId in sameDay) proposals[key] = p.copy(status = ProposalStatus.EXPIRED, resolvedAt = now)
        }
        return true
    }
}

/** In-memory [PlanOverrideRepository] (ADR 0025 A15): one list of rows per user, retention applied on write like the adapter. */
class FakePlanOverrides : PlanOverrideRepository {
    val rows = mutableListOf<Pair<UserId, PlanOverride>>()
    private var next = 1L

    fun of(userId: UserId) = rows.filter { it.first == userId }.map { it.second }

    override fun inRange(userId: UserId, from: LocalDate, to: LocalDate) = of(userId).filter { it.date in from..to }.sortedWith(compareBy({ it.date }, { it.id }))
    override fun find(userId: UserId, id: Long) = of(userId).firstOrNull { it.id == id }

    override fun markFixed(userId: UserId, date: LocalDate, fixedStart: LocalTime, status: WorkoutStatus, now: Instant, retainFrom: LocalDate) {
        rows.removeIf { it.first == userId && it.second.date < retainFrom }
        val i = rows.indexOfFirst { it.first == userId && it.second.kind == OverrideKind.FIXED_SKIPPED && it.second.date == date && it.second.fixedStart == fixedStart }
        if (i >= 0) rows[i] = userId to rows[i].second.copy(status = status)
        else rows += userId to PlanOverride(next++, date, OverrideKind.FIXED_SKIPPED, fixedStart, status, null, null)
    }

    override fun clearFixed(userId: UserId, date: LocalDate, fixedStart: LocalTime) =
        rows.removeIf { it.first == userId && it.second.kind == OverrideKind.FIXED_SKIPPED && it.second.date == date && it.second.fixedStart == fixedStart }

    override fun addExtra(userId: UserId, date: LocalDate, session: OverrideSession, workoutId: Long?, now: Instant, retainFrom: LocalDate): PlanOverride {
        rows.removeIf { it.first == userId && it.second.date < retainFrom }
        return PlanOverride(next++, date, OverrideKind.EXTRA, null, WorkoutStatus.PLANNED, session, workoutId).also { rows += userId to it }
    }

    override fun setExtraStatus(userId: UserId, id: Long, status: WorkoutStatus): Boolean {
        val i = rows.indexOfFirst { it.first == userId && it.second.id == id && it.second.kind == OverrideKind.EXTRA }
        if (i < 0) return false
        rows[i] = userId to rows[i].second.copy(status = status)
        return true
    }
}

/** Everything a planner test needs, wired with fakes. */
class PlannerWorld(
    val clock: MutableTestClock = clockAt(),
    model: LanguageModel = FakeLanguageModel(dev.opencoach.core.shared.ModelStatus.NOT_CONFIGURED) { _, _ -> error("no model call expected") },
    val user: UserId = TEST_USER,
) {
    val plans = FakeWeekPlans()
    val profiles = FakeProfiles()
    val sig = FakeSignals()
    val calendar = FakeCalendar()
    val recipes = FakeRecipes()
    val workouts = FakeWorkoutQueries()
    val checkins = FakeCheckins()
    val writer = FakeMealWriter()
    val coachStatus = FakeCoachStatus()
    var models = FakeLanguageModels(model)
    val overrides = FakePlanOverrides()
    val sessions get() = WeekSessions(plans, overrides, workouts, ZONE) { LocalDate.now(clock.withZone(ZONE)) }
    val occurrences get() = OccurrenceService(overrides, profiles, plans, clock, ZONE)
    val contexts get() = PlannerContexts(sig, calendar, recipes, WeightService(FakeWeightQueries(), clock, ZONE), workouts, clock, ZONE, sessions = sessions, overrides = overrides)
    val planner get() = WeekPlannerService(plans, profiles.changes, contexts, models, writer, clock, ZONE)
    val adjust get() = AdjustService(plans, profiles, contexts, sig, models, clock, ZONE)
    val adjustWithOneVoiceCheck get() = AdjustService(plans, profiles, contexts, sig, models, clock, ZONE, oneVoiceCheck = true)
    val proposalService get() = ProposalService(plans, profiles, contexts, sig, clock, ZONE)
    val moveService get() = MoveService(plans, profiles, contexts, sig, clock, ZONE)
    val sunday get() = SundayDraftJob(planner, profiles, plans, clock, ZONE)
    val view get() = WeekViewService(plans, profiles, checkins, contexts, sig, coachStatus, clock, ZONE, overrides = overrides, sessions = sessions)

    fun enable(profile: CoachProfile = CoachProfile()) { profiles.rows[user] = profile.copy(enabled = true) }
}
