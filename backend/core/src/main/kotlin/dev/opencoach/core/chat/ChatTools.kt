package dev.opencoach.core.chat

import dev.opencoach.core.body.BodyAnswer
import dev.opencoach.core.body.BodyKind
import dev.opencoach.core.model.BodyPart
import dev.opencoach.core.body.BodySeverity
import dev.opencoach.core.builder.BodyPartWords
import dev.opencoach.core.builder.BuilderPorts
import dev.opencoach.core.coach.ActionPayload
import dev.opencoach.core.coach.BodySpotPayload
import dev.opencoach.core.coach.CheckinPayload
import dev.opencoach.core.coach.CheckinSpotAnswer
import dev.opencoach.core.coach.FixedMealPayload
import dev.opencoach.core.coach.FoodLogPayload
import dev.opencoach.core.coach.ProfileChange
import dev.opencoach.core.coach.ProfilePayload
import dev.opencoach.core.shared.ModelMessage
import dev.opencoach.core.shared.ToolCall
import dev.opencoach.core.shared.ToolSpec
import dev.opencoach.core.food.EstimatedItem
import dev.opencoach.core.food.FoodPortions
import dev.opencoach.core.food.FoodProductService
import dev.opencoach.core.food.FoodSlot
import dev.opencoach.core.food.FoodSourceException
import dev.opencoach.core.food.FoodUnit
import dev.opencoach.core.food.Gtin
import dev.opencoach.core.food.InvalidFoodQueryException
import dev.opencoach.core.food.Micro
import dev.opencoach.core.food.MicroBounds
import dev.opencoach.core.food.Micros
import dev.opencoach.core.food.Nova
import dev.opencoach.core.food.NovaSource
import dev.opencoach.core.food.NutritionCandidate
import dev.opencoach.core.food.NutritionOrigin
import dev.opencoach.core.food.NutritionValidator
import dev.opencoach.core.food.Portion
import dev.opencoach.core.food.PortionBounds
import dev.opencoach.core.food.PortionSize
import dev.opencoach.core.food.portionAmount
import dev.opencoach.core.json.MiniJson
import dev.opencoach.core.model.UserId
import dev.opencoach.core.model.cleanLine
import dev.opencoach.core.plan.DayWords
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.IsoWeeks
import dev.opencoach.core.plan.MealSlot
import dev.opencoach.core.plan.PlanMeal
import dev.opencoach.core.plan.PlanStatus
import dev.opencoach.core.plan.PlanWorkout
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.plan.PlannedMinutes
import dev.opencoach.core.plan.ProposalChange
import dev.opencoach.core.plan.ProposalStatus
import dev.opencoach.core.plan.ProposalTrigger
import dev.opencoach.core.plan.WeekPlan
import dev.opencoach.core.plan.WorkoutStatus
import dev.opencoach.core.planner.AdjustInput
import dev.opencoach.core.planner.CoachContext
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.food.FixedMeal
import dev.opencoach.core.food.FixedMeals
import dev.opencoach.core.food.FoodDuplicates
import dev.opencoach.core.planner.GuardrailInput
import dev.opencoach.core.planner.Guardrails
import dev.opencoach.core.profile.InvalidProfileException
import dev.opencoach.core.planner.LocalSpan
import dev.opencoach.core.planner.OccurrenceService
import dev.opencoach.core.planner.PlanParser
import dev.opencoach.core.planner.PlannerContexts
import dev.opencoach.core.profile.ProfileFields
import dev.opencoach.core.planner.ProposalValidator
import dev.opencoach.core.planner.WeekSessions
import dev.opencoach.core.planner.port.WeekPlanQueries
import java.math.BigDecimal
import java.time.Clock
import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** A change the model proposed during a turn; it is written only when the turn succeeds (ADR 0021 R8). */
internal class PendingProposal(val planId: Long, val workoutId: Long, val trigger: ProposalTrigger, val change: ProposalChange, val why: String)

/**
 * The tools of the coach chat (ADR 0021 section 5, ADR 0025), implemented in core: JSON in, JSON out. One instance serves ONE
 * turn and keeps everything the turn prepares in memory ([pending], [preparedActions], [links]); the service writes it after the
 * model's last answer, so a turn that fails stores nothing (R8). A tool never throws: a problem is an error result the model
 * sees. NO tool changes data (ADR 0025 section 2): write tools prepare a card the person taps. Results hold computed values
 * and the user's own data, never a key, token, calendar title or other user's data.
 *
 * Reads are frozen at the start of the turn: the signals and recipes of [ctx], the guardrails and adjust input built from them
 * (cached per week), and a plan's workouts and meals are read once per turn. A turn is bounded by the turn deadline and no tool
 * writes, so nothing they were read from changes meanwhile (the clock-dependent `nowLocal` of the guardrails included).
 */
@Suppress("TooManyFunctions", "LargeClass")
internal class ChatTools(
    private val userId: UserId,
    private val plans: WeekPlanQueries,
    private val contexts: PlannerContexts,
    private val ctx: CoachContext,
    initialProfile: CoachProfile,
    private val clock: Clock,
    private val zone: ZoneId,
    private val reads: CoachReads,
    /** ADR 0025 A5: in the R37 opening nothing can be prepared (cards, links and profile changes are dropped there). */
    private val opening: Boolean = false,
    /** ADR 0026: the workout builder's tools; null = the chat has none (the tools are not offered either, see [specs]). */
    builder: BuilderPorts? = null,
    /** ADR 0025 A15: the week's items as Vandaag shows them, and the checks of an occurrence; null = only the plan's own rows. */
    private val occurrences: OccurrenceService? = null,
    private val sessions: WeekSessions? = null,
    /** ADR 0029 section 3: the Open Food Facts product search for `search_food_products`; null = the chat has no such tool. */
    private val products: FoodProductService? = null,
    /** ADR 0030 section 2: the person's remembered portion sizes, for the items of `log_food` that count a portion. */
    private val portions: FoodPortions = FoodPortions(),
    /** ADR 0041 V19: fills in the micros and NOVA group the model left out of the items of a card (one call to the model); the default leaves them unknown. */
    private val withFacts: (List<EstimatedItem>) -> List<EstimatedItem> = { it },
) {
    private val builderTools: BuilderTools? = builder?.let {
        BuilderTools(
            userId, it.workouts, it.focuses, it.validator, it.library, ctx.signals.spots, ctx.profile.language, today(),
            profile = { profile }, setProfile = { p -> profile = p }, roomForCard = { cardCount() < MAX_CARDS },
        )
    }

    /** ADR 0025 A11: journal, workout status, food edit and delete, week draft. */
    private val hubTools = HubTools(userId, plans, reads, today(), roomForCard = { cardCount() < MAX_CARDS }, occurrences = occurrences)

    /** The tools the model is offered: the chat's own, A11's, and the builder's when the chat has it. */
    fun specs(): List<ToolSpec> =
        ((if (builderTools == null) SPECS + HubTools.SPECS else SPECS + HubTools.SPECS + BuilderTools.SPECS) + listOfNotNull(PRODUCT_SPEC.takeIf { products != null }))
            .filter { it.name !in offTools } // ADR 0033 section 3.3: no tool of an off function is offered

    /** The tools of the functions the person turned off (ADR 0033 section 3.3). */
    private val offTools: Set<String> = FunctionScope.offTools(ctx.functions)
    private val offFields: Set<String> = FunctionScope.offFields(ctx.functions)

    /** The profile as the turn's `update_profile` calls would leave it: only to check values (and for later calls). Never written. */
    var profile: CoachProfile = initialProfile
        private set
    val pending = mutableListOf<PendingProposal>()

    /** The fields the turn's `update_profile` calls prepared, in call order, the last value of a field winning (ADR 0025 section 2). */
    private val profileChanges = linkedMapOf<String, Any?>()
    private var productSearches = 0
    private val foodCards = mutableListOf<FoodLogPayload>()
    private val fixedMealCards = mutableListOf<FixedMealPayload>()
    private val linkRoutes = linkedSetOf<String>()

    /** ADR 0025 A14.2: how often `log_food` was refused this turn for missing macros. */
    private var macroRefusals = 0

    /** ADR 0025 A27: the items `log_food` named this turn because it could not use them (in at most [MAX_UNUSABLE_REFUSALS] refusals); after that they are left off the card and counted. */
    private val unusableNamed = mutableSetOf<String>()
    private var unusableRefusals = 0

    /** ADR 0025 A10: what `fill_checkin` prepared this turn; ONE CHECKIN card for all calls (the last energy wins, one answer per part). */
    private var checkinEnergy: Int? = null
    private val checkinSpots = linkedMapOf<BodyPart, BodyAnswer>()
    private val bodySpotCards = linkedMapOf<BodyPart, BodySpotPayload>()

    /** Today's open check-in questions, read once per turn (no tool changes data meanwhile). */
    private val questions: CheckinQuestions by lazy { reads.checkinQuestions(userId) }

    private fun checkinCard(): CheckinPayload? =
        if (checkinEnergy == null && checkinSpots.isEmpty()) null else CheckinPayload(checkinEnergy, checkinSpots.map { (p, a) -> CheckinSpotAnswer(p, a) })

    /** The cards of this turn: one FOOD_LOG per `log_food` call, one FIXED_MEAL per `set_fixed_meal` call, ONE PROFILE card for all profile fields, ONE CHECKIN card and one BODY_SPOT card per part. */
    fun preparedActions(): List<ActionPayload> =
        foodCards + fixedMealCards + listOfNotNull(profileChanges.takeIf { it.isNotEmpty() }?.let { ProfilePayload(it.map { (f, v) -> ProfileChange(f, v) }) }) +
            listOfNotNull(checkinCard()) + bodySpotCards.values + hubTools.cards() + builderTools?.cards().orEmpty()

    /** True when the turn prepared a card or a workout proposal so far (ADR 0025 A8: then a text that says so is not a false claim). */
    fun hasPrepared(): Boolean = preparedActions().isNotEmpty() || pending.isNotEmpty()

    /** The routes `show_link` attached, in call order, at most [MAX_LINKS]. */
    val links: List<String> get() = linkRoutes.toList()

    private val guardrailCache = mutableMapOf<LocalDate, GuardrailInput>()
    private val adjustCache = mutableMapOf<Pair<LocalDate, CoachProfile>, AdjustInput>()

    /** Runs one tool call; the answer carries the call's id so that every call of a round is answered. */
    fun run(call: ToolCall): ModelMessage.ToolResult {
        // ADR 0033 section 3.3: a tool of an off function is refused before its arguments are even read.
        val result: Result = if (call.name in offTools) {
            error("TOOL_OFF", "The person turned this part of the app off; do not use it. They can turn it on in Instellingen › Functies")
        } else try {
            val args = parseArgs(call.argumentsJson)
            when {
                opening && (call.name in PREPARING || call.name in HubTools.PREPARING || call.name in BuilderTools.PREPARING) -> error("NOTHING_TO_PREPARE", "Nothing can be prepared in the first message; ask first")
                else -> dispatch(call.name, args)
            }
        } catch (_: MiniJson.ParseException) {
            error("INVALID_ARGUMENTS", "The arguments are not a JSON object")
        } catch (_: IllegalArgumentException) {
            error("INVALID_ARGUMENTS", "An argument is missing or has the wrong type")
        } catch (_: ArithmeticException) {
            error("INVALID_ARGUMENTS", "A number is not a whole number")
        } catch (_: DateTimeException) {
            error("INVALID_ARGUMENTS", "A date or time has the wrong format")
        } catch (_: InvalidProfileException) {
            error("INVALID_PROFILE", "That value is out of range; nothing was saved")
        }
        return ModelMessage.ToolResult(call.id, call.name, MiniJson.write(result.json), result.isError)
    }

    private fun dispatch(name: String, args: Map<String, Any?>): Result = when (name) {
        GET_WEEK -> ok(getWeek())
        GET_DAY -> getDay(args)
        GET_FREE_SLOTS -> getFreeSlots(args)
        SEARCH_RECIPES -> ok(searchRecipes(args))
        GET_WEIGHT_TREND -> ok(weightTrend())
        PROPOSE_CHANGE -> proposeChange(args)
        UPDATE_PROFILE -> updateProfile(args)
        GET_FOOD_DAY -> optionalDate(args).let { d -> ok(DayWords.fields(d, today()) + reads.foodDay(userId, d)) }
        GET_CHECKIN -> ok(reads.checkin(userId, optionalDate(args)))
        GET_STATUS -> ok(reads.status(userId))
        GET_ACTIVITIES -> ranged(args) { from, to -> mapOf("activities" to reads.activities(userId, from, to).take(CoachReads.MAX_ROWS)) }
        GET_JOURNAL -> ranged(args) { from, to -> mapOf("days" to reads.journal(userId, from, to).take(CoachReads.MAX_ROWS).map(::withDayWords)) }
        GET_BODY -> ok(reads.body(userId, ctx.signals))
        LOG_FOOD -> logFood(args)
        SEARCH_FOOD_PRODUCTS -> if (products == null) error("UNKNOWN_TOOL", "There is no tool with this name") else searchFoodProducts(products, args)
        SET_FIXED_MEAL -> setFixedMeal(args)
        FILL_CHECKIN -> fillCheckin(args)
        LOG_SPOT -> logSpot(args)
        SHOW_LINK -> showLink(args)
        else -> hubTools.takeIf { it.handles(name) }?.run(name, args)?.let { Result(it.json, it.isError) }
            ?: builderTools?.takeIf { it.handles(name) }?.run(name, args)?.let { Result(it.json, it.isError) } ?: error("UNKNOWN_TOOL", "There is no tool with this name")
    }

    private class Result(val json: Map<String, Any?>, val isError: Boolean)

    private fun ok(json: Map<String, Any?>) = Result(json, false)

    private fun error(code: String, message: String) = Result(mapOf("error" to code, "message" to message), true)

    private fun parseArgs(json: String): Map<String, Any?> {
        if (json.isBlank()) return emptyMap()
        @Suppress("UNCHECKED_CAST")
        return MiniJson.parse(json) as? Map<String, Any?> ?: throw IllegalArgumentException("not an object")
    }

    // ------------------------------------------------------------------------------------------------ reading

    // No tool changes data, so what a turn reads from the plan tables is read once per week/plan and kept for the turn.
    private val planByWeek = mutableMapOf<LocalDate, WeekPlan?>()
    private val workoutsByPlan = mutableMapOf<Long, List<PlanWorkout>>()
    private val mealsByPlan = mutableMapOf<Long, List<PlanMeal>>()

    private fun planOf(monday: LocalDate): WeekPlan? = planByWeek.getOrPut(monday) {
        val ofWeek = plans.plansOfWeek(userId, monday)
        val chosen = ofWeek.lastOrNull { it.status == PlanStatus.ACCEPTED } ?: ofWeek.lastOrNull { it.status == PlanStatus.DRAFT }
        // The context already read the accepted plan's rows of its week to list the sessions: one read per turn (ADR 0021 R29).
        val listed = ctx.sessions
        if (chosen != null && chosen.status == PlanStatus.ACCEPTED && monday == ctx.weekStart && listed != null) {
            workoutsByPlan.getOrPut(chosen.id) { listed.filter { it.occurrenceId == null } }
        }
        chosen
    }

    private fun workoutsOf(planId: Long): List<PlanWorkout> = workoutsByPlan.getOrPut(planId) { plans.workouts(userId, planId) }

    private fun mealsOf(planId: Long): List<PlanMeal> = mealsByPlan.getOrPut(planId) { plans.meals(userId, planId) }

    private val sessionsByWeek = mutableMapOf<LocalDate, List<PlanWorkout>>()

    /** The week's items as Vandaag shows them (ADR 0025 A15); an open draft with no accepted plan is shown as it is. */
    private fun itemsOf(monday: LocalDate, plan: WeekPlan?): List<PlanWorkout> = when {
        plan?.status == PlanStatus.DRAFT -> workoutsOf(plan.id) + sessions?.extras(userId, monday).orEmpty()
        else -> sessionsByWeek.getOrPut(monday) {
            ctx.sessions?.takeIf { monday == ctx.weekStart } ?: sessions?.week(userId, monday, profile) ?: plan?.let { workoutsOf(it.id) }.orEmpty()
        }
    }

    private fun workoutJson(w: PlanWorkout) = linkedMapOf(
        "id" to w.id, "occurrenceId" to w.occurrenceId, "date" to w.date.toString(), "kind" to w.kind.name, "title" to w.title, "intensity" to w.intensity.name,
        "start" to w.start.format(CoachContext.HHMM), "minutes" to w.minutes, "status" to w.status.name,
    )

    private fun mealJson(m: PlanMeal) = linkedMapOf(
        "date" to m.date.toString(), "slot" to m.slot.name, "recipe" to m.recipeName, "servings" to m.servings, "kcalPerServing" to m.kcalPerServing,
    )

    /** ADR 0022 F15.9: a plan meal in a slot a stored fixed meal fills on its date is not shown (as the Week view does). */
    private fun fixedFills(m: PlanMeal): Boolean = FixedMeals.of(ctx.profile.fixedMeals, m.slot, m.date) != null

    private fun getWeek(): Map<String, Any?> {
        val monday = ctx.weekStart
        val plan = planOf(monday)
        val workouts = itemsOf(monday, plan)
        val meals = plan?.let { mealsOf(it.id) }.orEmpty()
        return linkedMapOf(
            "week" to IsoWeeks.id(monday),
            "plan" to plan?.let { mapOf("status" to it.status.name, "source" to it.source?.name, "focus" to it.focus) },
            "days" to (0L..6L).map { monday.plusDays(it) }.map { d ->
                mapOf("date" to d.toString(), "workouts" to workouts.filter { it.date == d }.map(::workoutJson), "meals" to meals.filter { it.date == d && !fixedFills(it) }.map(::mealJson))
            },
        )
    }

    private fun guardrailsFor(monday: LocalDate): GuardrailInput = guardrailCache.getOrPut(monday) {
        contexts.guardrails(userId, monday, profile, ctx.signals, knownRecipes = ctx.rules.recipes)
    }

    private fun dateArg(args: Map<String, Any?>): LocalDate = LocalDate.parse(args["date"] as? String ?: throw IllegalArgumentException("date"))

    private fun getDay(args: Map<String, Any?>): Result {
        val date = dateArg(args)
        val monday = IsoWeeks.mondayOf(date)
        val plan = planOf(monday)
        val busy = guardrailsFor(monday).busyOn(date)
        return ok(
            linkedMapOf<String, Any?>().apply {
                putAll(DayWords.fields(date, today()))
                put("planStatus", plan?.status?.name)
                put("workouts", itemsOf(monday, plan).filter { it.date == date }.map(::workoutJson))
                put("meals", plan?.let { p -> mealsOf(p.id).filter { it.date == date && !fixedFills(it) }.map(::mealJson) }.orEmpty())
                put("allDayBusy", busy.allDay)
                put("busy", busy.spans.map(CoachContext::busySpan))
            },
        )
    }

    private fun getFreeSlots(args: Map<String, Any?>): Result {
        val date = dateArg(args)
        val monday = IsoWeeks.mondayOf(date)
        val g = guardrailsFor(monday)
        val planned = itemsOf(monday, planOf(monday)).filter { it.date == date }
        return ok(
            DayWords.fields(date, today()) + mapOf(
                "slots" to freeSlots(g, date, planned).map { mapOf("start" to it.start.format(CoachContext.HHMM), "end" to it.end.format(CoachContext.HHMM)) },
            ),
        )
    }

    /** The time of [date] inside the profile's hours that is clear of the calendar (with the buffer) and of the planned workouts. */
    private fun freeSlots(g: GuardrailInput, date: LocalDate, planned: List<PlanWorkout>): List<LocalSpan> {
        val busy = g.busyOn(date)
        if (date < g.today || busy.allDay) return emptyList()
        val p = g.profile
        var from = p.earliest.toSecondOfDay() / SECONDS
        if (date == g.today) from = maxOf(from, (g.nowLocal.toSecondOfDay() / SECONDS + Guardrails.SLOT_STEP - 1) / Guardrails.SLOT_STEP * Guardrails.SLOT_STEP)
        val to = p.latestEnd.toSecondOfDay() / SECONDS
        val blocked = busy.spans.map { (it.start.toSecondOfDay() / SECONDS - p.bufferMinutes) to (it.end.toSecondOfDay() / SECONDS + p.bufferMinutes) } +
            planned.filter { it.intensity != Intensity.REST }.map { (it.start.toSecondOfDay() / SECONDS) to (it.start.toSecondOfDay() / SECONDS + it.minutes) }
        val out = mutableListOf<LocalSpan>()
        var cursor = from
        for ((s, e) in blocked.sortedBy { it.first }) {
            if (s - cursor >= PlannedMinutes.MIN && s <= to) out += span(cursor, minOf(s, to))
            cursor = maxOf(cursor, e)
        }
        if (to - cursor >= PlannedMinutes.MIN) out += span(cursor, to)
        return out
    }

    private fun span(from: Int, to: Int) = LocalSpan(LocalTime.of(from / MINUTES, from % MINUTES), LocalTime.of(to / MINUTES, to % MINUTES))

    private fun searchRecipes(args: Map<String, Any?>): Map<String, Any?> {
        val query = (args["query"] as? String).orEmpty().trim().lowercase()
        val found = ctx.recipes.filter { query.isEmpty() || it.name.lowercase().contains(query) || it.tags.any { t -> t.lowercase().contains(query) } }.take(MAX_RECIPES)
        return mapOf("recipes" to found.map { mapOf("id" to it.id, "name" to it.name, "tags" to it.tags, "kcalPerServing" to it.kcalPerServing) })
    }

    private fun weightTrend(): Map<String, Any?> = ctx.weight.toMap()

    // ------------------------------------------------------------------------------------------------ proposing

    private fun proposeChange(args: Map<String, Any?>): Result {
        val workoutId = (args["workoutId"] as? BigDecimal)?.toLong() ?: (args["workoutId"] as? String)?.toLongOrNull() ?: throw IllegalArgumentException("workoutId")
        val change = args["change"] as? Map<*, *> ?: throw IllegalArgumentException("change")
        val why = args["why"] as? String ?: throw IllegalArgumentException("why")
        val stored = plans.workout(userId, workoutId)
        if (stored == null || stored.planStatus != PlanStatus.ACCEPTED) {
            return error("NO_SUCH_WORKOUT", "That workout is not in the accepted plan; use the ids from get_week")
        }
        val w = stored.workout
        if (w.status != WorkoutStatus.PLANNED && w.status != WorkoutStatus.MOVED) return error("WORKOUT_CLOSED", "That workout is done or skipped")
        val parsed = PlanParser.parseChange(MiniJson.write(change.entries.associate { it.key.toString() to it.value } + ("why" to why)))
            ?: return error("INVALID_CHANGE", "The change needs intensity, kind, start (HH:mm), minutes or rest")
        if (parsed.why.isBlank()) return error("INVALID_CHANGE", "Give the reason in why")
        if (parsed.change == ProposalChange()) return error("INVALID_CHANGE", "The change changes nothing")
        if (pending.any { it.workoutId == workoutId } || plans.proposalsOfWorkout(userId, workoutId).any { it.status == ProposalStatus.OPEN }) {
            return error("PROPOSAL_EXISTS", "This workout already has an open proposal")
        }
        val plan = plans.plan(userId, stored.planId) ?: return error("NO_SUCH_WORKOUT", "That workout is not in the accepted plan")
        // The raw plan rows plus the week's one-off sessions (A17): a suggestion must not collide with them, and no status is overlaid.
        val week = workoutsOf(stored.planId) + sessions?.extras(userId, plan.weekStart).orEmpty()
        val input = adjustCache.getOrPut(plan.weekStart to profile) { contexts.adjustInput(userId, plan.weekStart, profile, ctx.signals, ctx.rules.recipes) }
        if (input.g.isPast(w.date, w.start)) return error("WORKOUT_STARTED", "That workout has started or is in the past")
        if (!ProposalValidator.isValid(week, workoutId, parsed.change, parsed.why, input)) {
            return error("BREAKS_RULES", "That change breaks a rule of the plan (intensity may only go down, the day stays, no overlap with the calendar, no weights); suggest another change or explain it")
        }
        val trigger = ProposalTrigger.CHAT
        pending += PendingProposal(plan.id, workoutId, trigger, parsed.change, parsed.why)
        return ok(mapOf("ok" to true, "message" to "The proposal is shown to the person, who decides; do not apply it yourself"))
    }

    // ------------------------------------------------------------------------------------------------ profile

    /**
     * Prepares a PROFILE card (ADR 0025 section 2): the value is checked now (and the model told when it is out of range), but
     * nothing is written; the person's tap writes it. All fields of the turn end up on ONE card.
     */
    private fun updateProfile(args: Map<String, Any?>): Result {
        val field = args["field"] as? String ?: throw IllegalArgumentException("field")
        if (field !in PROFILE_FIELDS || field in offFields) {
            return error("FIELD_NOT_ALLOWED", "Allowed fields: ${PROFILE_FIELDS.filter { it !in offFields }.joinToString(", ")}")
        }
        if (profileChanges.isEmpty() && cardCount() >= MAX_CARDS) return error("TOO_MANY_ACTIONS", "At most $MAX_CARDS cards in one turn")
        val raw = cleanValue(args["value"])
        profile = ProfileFields.apply(profile, field, raw).validated()
        profileChanges[field] = raw
        return ok(mapOf("ok" to true, "prepared" to true, "field" to field, "message" to PREPARED))
    }

    private fun cardCount(): Int =
        foodCards.size + fixedMealCards.size + (if (profileChanges.isEmpty()) 0 else 1) + (if (checkinCard() == null) 0 else 1) + bodySpotCards.size +
            hubTools.cardCount() + (builderTools?.cardCount() ?: 0)

    // ------------------------------------------------------------------------------------------------ check-in and body spot (ADR 0025 A10)

    /**
     * Prepares the CHECKIN card: [energy] only while today's energy is open, each spot only for a part whose follow-up is open
     * today with one of BETTER, SAME, WORSE, GONE. Anything else is an error and nothing of the call is prepared; nothing is
     * saved until the person taps.
     */
    private fun fillCheckin(args: Map<String, Any?>): Result {
        val energy = args["energy"]?.let { (it as? BigDecimal ?: throw IllegalArgumentException("energy")).intValueExact() }
        val rawSpots = args["spots"] as? List<*> ?: if (args["spots"] == null) emptyList<Any?>() else throw IllegalArgumentException("spots")
        if (energy == null && rawSpots.isEmpty()) return error("NOTHING_TO_FILL", "Give energy (1 to 5) and/or spots: [{part, answer}]")
        if (energy != null) {
            if (energy !in ENERGY_RANGE) return error("INVALID_ENERGY", "energy is a whole number from 1 (empty) to 5 (full)")
            if (!questions.energyOpen) return error("ENERGY_NOT_OPEN", "Today's energy is already filled in; leave it out")
        }
        val spots = linkedMapOf<BodyPart, BodyAnswer>()
        for (raw in rawSpots) {
            val m = raw as? Map<*, *> ?: throw IllegalArgumentException("spot")
            val part = BodyPart.fromId((m["part"] as? String ?: throw IllegalArgumentException("part")).trim())
                ?: return error("UNKNOWN_PART", "part is a body-part id with its side, as get_checkin lists it under questions.followUps")
            val answer = BodyAnswer.entries.firstOrNull { it.name == (m["answer"] as? String ?: throw IllegalArgumentException("answer")).trim().uppercase() }
                ?: return error("INVALID_ANSWER", "answer is one of ${BodyAnswer.entries.joinToString(", ") { it.name }}")
            if (questions.followUps.none { it.part == part }) return error("SPOT_NOT_OPEN", "${part.id} has no open follow-up today (see get_checkin, questions.followUps)")
            spots[part] = answer
        }
        if (checkinCard() == null && cardCount() >= MAX_CARDS) return error("TOO_MANY_ACTIONS", "At most $MAX_CARDS cards in one turn")
        if (energy != null) checkinEnergy = energy
        checkinSpots.putAll(spots)
        return ok(mapOf("ok" to true, "prepared" to true, "message" to PREPARED))
    }

    /**
     * Prepares a BODY_SPOT card: the place must be exact. [part] is a base id of the body map and [side] `left` or `right` where the
     * part has sides (a full id such as `knee-left` is read as base and side). Strict: an unknown or sideless-but-sided part, or a
     * kind or severity that is not the body log's, is an error the model answers by asking the person.
     */
    private fun logSpot(args: Map<String, Any?>): Result {
        val rawPart = (args["part"] as? String ?: throw IllegalArgumentException("part")).trim().lowercase()
        val side = (args["side"] as? String)?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        if (side != null && side != "left" && side != "right") return error("INVALID_SIDE", "side is left or right")
        val part = BodyPart.fromId(rawPart)?.takeIf { side == null || it.side?.name?.lowercase() == side }
            ?: side?.let { BodyPart.fromId("$rawPart-$it") }
        if (part == null) {
            val sided = BodyPart.fromId("$rawPart-left") != null
            return when {
                sided && side == null -> error("SIDE_NEEDED", "$rawPart has a left and a right side: ask the person which one, then call again with side")
                side != null && BodyPart.fromId(rawPart)?.side != null -> error("SIDE_CONFLICT", "$rawPart already names a side that differs from side; ask the person which side it is")
                side != null && BodyPart.fromId(rawPart) != null -> error("SIDE_NOT_APPLICABLE", "$rawPart has no side; leave side out")
                else -> error("UNKNOWN_PART", "part is one of the body-map ids: ${BodyPartWords.BASE_IDS.joinToString(", ")}. Ask the person where exactly instead of guessing")
            }
        }
        val kind = BodyKind.entries.firstOrNull { it.name == (args["kind"] as? String ?: throw IllegalArgumentException("kind")).trim().uppercase() }
            ?: return error("INVALID_KIND", "kind is one of ${BodyKind.entries.joinToString(", ") { it.name }}")
        val severity = BodySeverity.entries.firstOrNull { it.name == (args["severity"] as? String ?: throw IllegalArgumentException("severity")).trim().uppercase() }
            ?: return error("INVALID_SEVERITY", "severity is one of ${BodySeverity.entries.joinToString(", ") { it.name }}")
        if (part !in bodySpotCards && cardCount() >= MAX_CARDS) return error("TOO_MANY_ACTIONS", "At most $MAX_CARDS cards in one turn")
        bodySpotCards[part] = BodySpotPayload(part, kind, severity)
        return ok(mapOf("ok" to true, "prepared" to true, "part" to part.id, "message" to PREPARED))
    }

    /** Model text inside a stored value: control characters become spaces, like every other model text (ADR 0025 A6). */
    private fun cleanValue(raw: Any?): Any? = when (raw) {
        is String -> cleanLine(raw)
        is List<*> -> raw.map(::cleanValue)
        is Map<*, *> -> raw.entries.associate { it.key.toString() to cleanValue(it.value) }
        else -> raw
    }

    // ------------------------------------------------------------------------------------------------ reading more (ADR 0025 section 1)

    private fun today(): LocalDate = clock.instant().atZone(zone).toLocalDate()

    private fun optionalDate(args: Map<String, Any?>): LocalDate = (args["date"] as? String)?.let(LocalDate::parse) ?: today()

    /** `from` and `to` (inclusive) of at most [CoachReads.MAX_DAYS] days; a longer range is an error, never silently cut. */
    private fun ranged(args: Map<String, Any?>, read: (LocalDate, LocalDate) -> Map<String, Any?>): Result {
        val from = LocalDate.parse(args["from"] as? String ?: throw IllegalArgumentException("from"))
        val to = LocalDate.parse(args["to"] as? String ?: throw IllegalArgumentException("to"))
        if (to < from) return error("INVALID_RANGE", "to is before from")
        if (ChronoUnit.DAYS.between(from, to) + 1 > CoachReads.MAX_DAYS) return error("RANGE_TOO_LARGE", "At most ${CoachReads.MAX_DAYS} days in one call; ask in parts")
        return ok(linkedMapOf<String, Any?>("from" to from.toString(), "to" to to.toString()) + read(from, to))
    }

    // ------------------------------------------------------------------------------------------------ log_food and show_link

    /**
     * Prepares a FOOD_LOG card (ADR 0025 section 2): every item passes S1 (entered mode), or the call is refused once with the names of those
     * that do not (A27) and after that they are dropped and counted; no valid item is an error and no card. Nothing is stored in the food log
     * until the person taps.
     */
    private fun logFood(args: Map<String, Any?>): Result {
        val date = optionalDate(args)
        val slot = FoodSlot.valueOf((args["slot"] as? String ?: throw IllegalArgumentException("slot")).trim().uppercase())
        val raw = args["items"] as? List<*> ?: throw IllegalArgumentException("items")
        if (date > today() || date < today().minusDays(MAX_FOOD_DAYS_BACK)) return error("INVALID_DATE", "The date must be today or at most $MAX_FOOD_DAYS_BACK days back")
        if (cardCount() >= MAX_CARDS) return error("TOO_MANY_ACTIONS", "At most $MAX_CARDS cards in one turn")
        // ADR 0025 A14.2: every item carries estimated macros, except an item of about 0 kcal. The error names the items so the model retries.
        // After the second refusal in one turn the items are accepted with kcal only, so that the person still gets a card.
        refusedItems(raw.take(MAX_FOOD_ITEMS), LOG_FOOD)?.let { return it }
        val read = raw.take(MAX_FOOD_ITEMS).map { it to (it as? Map<*, *>)?.let(::foodItem) }
        val items = read.mapNotNull { it.second }
        val dropped = raw.size - items.size
        if (items.isEmpty()) return error("NO_VALID_ITEMS", "None of the items could be used (name, amount, unit g/ml/serving and kcal are needed, and the numbers must add up); nothing is prepared")
        // ADR 0025 A27: a person who ate five things must not get a card with one of them because the model made a slip in the others.
        val unusable = read.mapIndexedNotNull { i, (given, item) -> if (item == null) itemName(given) ?: "item ${i + 1}" else null }
        if (unusableRefusals < MAX_UNUSABLE_REFUSALS && unusableNamed.addAll(unusable)) {
            unusableRefusals++
            return error(
                "UNUSABLE_ITEMS",
                "These items could not be used: ${unusable.joinToString(", ")}. Each item needs name, amount, unit g/ml/serving and kcal, and proteinG, carbsG and fatG must match kcal (4/4/9) and fit in the amount. " +
                    "Correct them and call $LOG_FOOD again with ALL ${read.size} items, also the ones that were fine; when you leave one out, tell the person which. Nothing is prepared",
            )
        }
        // ADR 0025 A21.2: an item that is already in the food log of that date (any meal) is left off the card, unless the person confirmed another portion.
        val again = args["again"] == true
        val existing = if (again) emptyList() else entriesOf(date)
        val checked = items.map { item -> item to existing.firstOrNull { FoodDuplicates.matches(item.name, it["name"] as? String ?: "") } }
        val alreadyLogged = checked.mapNotNull { it.second }.distinct().map { linkedMapOf("name" to it["name"], "slot" to it["slot"], "kcal" to it["kcal"]) }
        if (checked.all { it.second != null }) {
            return Result(
                mapOf(
                    "error" to "ALREADY_LOGGED",
                    "message" to "Everything you wanted to log is already in the food log of $date; nothing is prepared. Say that it is already there, " +
                        "and call log_food again with again: true only after the person said it was another portion",
                    "entries" to alreadyLogged,
                ),
                true,
            )
        }
        val fresh = checked.filter { it.second == null }.map { it.first }
        foodCards += FoodLogPayload(date, slot, withFacts(fresh), dropped)
        val result = linkedMapOf<String, Any?>("ok" to true, "prepared" to true, "dropped" to dropped)
        if (alreadyLogged.isNotEmpty()) result["alreadyLogged"] = alreadyLogged
        result["message"] = if (alreadyLogged.isEmpty()) PREPARED else "$PREPARED Items in alreadyLogged were left off the card because they are already in the food log: tell the person."
        return ok(result)
    }

    /**
     * The refusals both `log_food` and `set_fixed_meal` apply to their items, or null. ADR 0022 F21.2: an item name joining several foods
     * (" + ") is SPLIT_ITEMS, never counted; ADR 0025 A14.2: every item above [ZERO_KCAL] needs macros (MACROS_REQUIRED), the same two refusals
     * per turn for both tools, then the items are accepted with kcal only.
     */
    private fun refusedItems(items: List<*>, tool: String): Result? {
        val maps = items.mapNotNull { it as? Map<*, *> }
        val joined = maps.mapNotNull { (it["name"] as? String)?.let(::cleanLine) }.filter { SPLIT_MARK in it }
        if (joined.isNotEmpty()) {
            return error("SPLIT_ITEMS", "An item name joins several foods ($SPLIT_MARK): ${joined.joinToString(", ") { it.take(40) }}. Give one item per food, each with its own amount, kcal and macros. Call $tool again; nothing is prepared")
        }
        val withoutMacros = if (macroRefusals >= MAX_MACRO_REFUSALS) emptyList() else maps.filter(::lacksMacros)
        if (withoutMacros.isEmpty()) return null
        macroRefusals++
        val names = withoutMacros.joinToString(", ") { itemName(it).orEmpty() }
        return error("MACROS_REQUIRED", "Every item needs an estimated proteinG, carbsG and fatG (grams for exactly that amount, matching kcal at 4/4/9); only items of at most ${ZERO_KCAL.toInt()} kcal may leave them out. Missing for: $names. Call $tool again with all items filled in; nothing is prepared")
    }

    /** The name the model gave an item, to name it back in an error; null when it has none. */
    private fun itemName(item: Any?): String? = ((item as? Map<*, *>)?.get("name") as? String)?.let(::cleanLine)?.take(40)?.takeIf { it.isNotEmpty() }

    /** The visible entries of the food log of [date] as [CoachReads.foodDay] lists them (name, slot, kcal), read once per date and turn. */
    private fun entriesOf(date: LocalDate): List<Map<String, Any?>> = foodEntriesByDate.getOrPut(date) {
        (reads.foodDay(userId, date)["entries"] as? List<*>).orEmpty().mapNotNull { e -> (e as? Map<*, *>)?.takeIf { it["name"] is String }?.let { m -> m.entries.associate { (k, v) -> k.toString() to v } } }
    }

    private val foodEntriesByDate = mutableMapOf<LocalDate, List<Map<String, Any?>>>()

    private fun withDayWords(day: Map<String, Any?>): Map<String, Any?> {
        val date = (day["date"] as? String)?.let(LocalDate::parse) ?: return day
        return DayWords.fields(date, today()) + day
    }

    /**
     * ADR 0029 section 3: Open Food Facts for a product read from a photo's label. [FoodProductService] only ever gets the text the model
     * typed here (a barcode of 6 to 14 digits, else "brand name"), never the photo. Reads only; nothing is prepared or stored in the log.
     */
    private fun searchFoodProducts(service: FoodProductService, args: Map<String, Any?>): Result {
        val query = (args["query"] as? String ?: throw IllegalArgumentException("query")).trim()
        if (productSearches >= MAX_PRODUCT_SEARCHES) return error("TOO_MANY_SEARCHES", "At most $MAX_PRODUCT_SEARCHES product searches in one turn; estimate the rest yourself and say so")
        productSearches++
        // Only a barcode or a short product text leaves the server: anything else (a sentence, personal data, other text from the photo) is refused.
        val barcode = query.matches(DIGITS)
        if (barcode && !Gtin.isValid(query)) return error("INVALID_QUERY", "That is not a valid EAN-8, UPC-A or EAN-13 barcode; read it again or search by brand and product name")
        if (!barcode && (query.length > FoodProductService.MAX_QUERY || !query.matches(PRODUCT_TEXT))) {
            return error("INVALID_QUERY", "The query must be a barcode or the brand and product name: 3 to ${FoodProductService.MAX_QUERY} letters, digits, spaces and . , ' & + -")
        }
        val found = try {
            if (barcode) listOf(service.offBarcode(userId, query)) else service.search(query).take(MAX_PRODUCT_RESULTS)
        } catch (e: FoodSourceException) {
            return if (e.kind == FoodSourceException.Kind.NOT_FOUND) ok(mapOf("products" to emptyList<Any>()))
            else error("PRODUCTS_UNAVAILABLE", "Open Food Facts could not be reached; estimate the product yourself and say so")
        } catch (_: InvalidFoodQueryException) {
            return error("INVALID_QUERY", "The query must be a barcode or 3 to ${FoodProductService.MAX_QUERY} characters (brand and product name)")
        }
        val rows = found.map { p ->
            linkedMapOf(
                "code" to p.code, "name" to p.name, "brand" to p.brand, "unit" to p.unit.wire, "servingG" to p.servingG,
                "per100" to mapOf("kcal" to p.per100.kcal, "proteinG" to p.per100.proteinG, "carbsG" to p.per100.carbsG, "fatG" to p.per100.fatG),
            )
        }
        return ok(mapOf("products" to rows))
    }

    /**
     * Prepares a FIXED_MEAL card (ADR 0025 A9, ADR 0022 F15): a meal the person eats the same way on set weekdays (default every
     * day). Unlike `log_food` an item that does not pass S1 is an error and no card (a dropped item would change the meal's total
     * for good). Nothing is stored until the person taps.
     */
    private fun setFixedMeal(args: Map<String, Any?>): Result {
        val slot = MealSlot.valueOf((args["slot"] as? String ?: throw IllegalArgumentException("slot")).trim().uppercase())
        val name = (args["name"] as? String)?.let(::cleanLine)?.takeIf { it.isNotEmpty() } ?: throw IllegalArgumentException("name")
        val weekdays = when (val raw = args["weekdays"]) {
            null -> DayOfWeek.entries.toList()
            is List<*> -> raw.map { DayOfWeek.valueOf((it as? String ?: throw IllegalArgumentException("weekday")).trim().uppercase()) }.distinct()
            else -> throw IllegalArgumentException("weekdays")
        }
        val raw = args["items"] as? List<*> ?: throw IllegalArgumentException("items")
        if (cardCount() >= MAX_CARDS) return error("TOO_MANY_ACTIONS", "At most $MAX_CARDS cards in one turn")
        refusedItems(raw.take(FixedMeals.MAX_ITEMS), SET_FIXED_MEAL)?.let { return it }
        val items = raw.take(FixedMeals.MAX_ITEMS).mapNotNull { (it as? Map<*, *>)?.let(::foodItem) }
        if (items.isEmpty() || items.size != raw.size) {
            return error("INVALID_ITEMS", "Every item needs name, amount, unit g/ml/serving and kcal, at most ${FixedMeals.MAX_ITEMS} items, and the numbers must add up; nothing is prepared")
        }
        val meal = FixedMeal("", slot, name, weekdays, items)
        val next = FixedMeals.withIds(FixedMeals.with(profile.fixedMeals, meal))
        if (weekdays.isEmpty() || !meal.isValid() || !FixedMeals.validate(next)) {
            return error("INVALID_FIXED_MEAL", "A fixed meal has a name of at most ${FixedMeals.MAX_NAME} characters, 1 to 7 weekdays and at most ${FixedMeals.MAX_MEALS} fixed meals exist; nothing is prepared")
        }
        profile = profile.copy(fixedMeals = next)
        val complete = withFacts(items)
        val fillDate = today().takeIf { reads.canFillMicros(userId, it, slot, complete) } // ADR 0041 V18
        fixedMealCards += FixedMealPayload(slot, name, weekdays, complete, fillDate)
        return ok(mapOf("ok" to true, "prepared" to true, "fillsToday" to (fillDate != null), "message" to if (fillDate == null) PREPARED else "$PREPARED $FILLS_TODAY"))
    }

    /** True when the item has a readable kcal above [ZERO_KCAL] but no protein, carbs or fat (a macro that is present but unreadable is left to [foodItem]). */
    private fun lacksMacros(m: Map<*, *>): Boolean {
        val kcal = amount(m["kcal"]) ?: return false
        return kcal > ZERO_KCAL && listOf("proteinG", "carbsG", "fatG").any { m[it] == null }
    }

    /** One item of `log_food` or `set_fixed_meal` (the same fields, micros included: ADR 0041 V17), or null when it does not pass S1. */
    private fun foodItem(m: Map<*, *>): EstimatedItem? {
        val name = (m["name"] as? String)?.let(::cleanLine)?.takeIf { it.isNotEmpty() } ?: return null
        // ADR 0030: an item that counts a portion ("4 plakjes") gives portion + count; amount and unit are computed here from the person's
        // remembered grams, else the model's, else the table (FoodPortions), and the nutrition is scaled to them.
        val size = portionSize(m["portion"])
        val count = amount(m["count"])?.takeIf { size != null && PortionBounds.countOk(it) }
        val counted = if (size != null && count != null) size to count else null
        val unit = counted?.first?.unit ?: (m["unit"] as? String)?.trim()?.lowercase()?.let(FoodUnit::ofWire) ?: return null
        val amount = counted?.let { (s, c) -> portionAmount(c, s) } ?: amount(m["amount"]) ?: return null
        val kcal = amount(m["kcal"]) ?: return null
        val protein = macro(m["proteinG"]) ?: return null
        val carbs = macro(m["carbsG"]) ?: return null
        val fat = macro(m["fatG"]) ?: return null
        val alcohol = macro(m["alcoholG"]) ?: return null
        val item = portions.apply(
            userId,
            EstimatedItem(
                name, amount, unit, kcal, protein.value, carbs.value, fat.value, portion = counted?.first, count = counted?.second, alcoholG = alcohol.value,
                micros = micros(m["micros"]),
                nova = Nova.of(m["nova"], NovaSource.ESTIMATE), // ADR 0042 N9: optional, a bad value is unknown, never a refusal
            ),
            null,
        )
        val candidate = NutritionCandidate(name, item.amount, item.unit, item.kcal, item.proteinG, item.carbsG, item.fatG, item.alcoholG)
        val verdict = NutritionValidator.check(candidate, NutritionOrigin.ESTIMATED)
        if (verdict.violation != null) return null
        // ADR 0022 F16 and F27.2: kcal the macros cannot explain keeps the kcal and leaves the macros and the alcohol unknown.
        return if (verdict.macrosUnknown) item.copy(proteinG = null, carbsG = null, fatG = null, alcoholG = null) else item
    }

    /** ADR 0041 section 5: optional `[{id, amount}]`; a pair that is not readable is skipped and micros never cause a refusal; the bounds are [MicroBounds]'. */
    private fun micros(raw: Any?): Micros? {
        val pairs = (raw as? List<*>).orEmpty().mapNotNull { pair ->
            val map = pair as? Map<*, *> ?: return@mapNotNull null
            val id = map["id"] as? String ?: return@mapNotNull null
            id to (amount(map["amount"]) ?: return@mapNotNull null)
        }
        return MicroBounds.clean(pairs)?.rounded()
    }

    /** `{name, grams, ml}` of ONE portion: a name of the fixed list (any language) and a positive number of grams or ml; anything else is no portion. */
    private fun portionSize(raw: Any?): PortionSize? {
        val map = raw as? Map<*, *> ?: return null
        val portion = Portion.parse(map["name"] as? String) ?: return null
        return PortionSize.orNull(portion.wire, amount(map["grams"])?.takeIf { it > 0.0 }, amount(map["ml"])?.takeIf { it > 0.0 })
    }

    private fun amount(raw: Any?): Double? = when (raw) {
        is BigDecimal -> raw.toDouble()
        is String -> raw.trim().replace(',', '.').toBigDecimalOrNull()?.toDouble()
        else -> null
    }?.takeIf { it.isFinite() }

    private class Macro(val value: Double?)

    /** A macro is a number or absent (unknown); anything else makes the item unreadable. */
    private fun macro(raw: Any?): Macro? = if (raw == null) Macro(null) else amount(raw)?.let(::Macro)

    /** Attaches a navigation button (ADR 0025 section 3): a known route, an owned activity, at most [MAX_LINKS] per reply. */
    private fun showLink(args: Map<String, Any?>): Result {
        val route = (args["route"] as? String ?: throw IllegalArgumentException("route")).trim()
        // ADR 0033 E22: a refusal lists only the routes of functions that are on, so it never tells the model about a hidden part.
        val known = (ROUTES.filter { !FunctionScope.offRoute(it, ctx.functions) } + listOfNotNull("food:<yyyy-mm-dd>".takeIf { ctx.functions.food }) + "workout:<activityId>")
            .joinToString(", ")
        if (FunctionScope.offRoute(route, ctx.functions)) return error("UNKNOWN_ROUTE", "Routes: $known")
        val valid = when {
            route in ROUTES -> true
            route.startsWith("food:") -> route.removePrefix("food:").let { runCatching { LocalDate.parse(it).toString() == it }.getOrDefault(false) }
            route.startsWith("workout:") -> {
                val id = route.removePrefix("workout:").toLongOrNull()?.takeIf { it > 0 && it.toString() == route.removePrefix("workout:") }
                    ?: return error("UNKNOWN_ROUTE", "workout:<id> needs an activity id from get_activities")
                if (!reads.ownsActivity(userId, id)) return error("NO_SUCH_WORKOUT", "That activity is not one of the person's own")
                true
            }
            else -> false
        }
        if (!valid) return error("UNKNOWN_ROUTE", "Routes: $known")
        if (route !in linkRoutes && linkRoutes.size >= MAX_LINKS) return error("TOO_MANY_LINKS", "At most $MAX_LINKS links per reply")
        linkRoutes += route
        return ok(mapOf("ok" to true, "message" to "The button is shown under your reply"))
    }

    companion object {
        const val GET_WEEK = "get_week"
        const val GET_DAY = "get_day"
        const val GET_FREE_SLOTS = "get_free_slots"
        const val SEARCH_RECIPES = "search_recipes"
        const val GET_WEIGHT_TREND = "get_weight_trend"
        const val PROPOSE_CHANGE = "propose_change"
        const val UPDATE_PROFILE = "update_profile"
        const val GET_FOOD_DAY = "get_food_day"
        const val GET_CHECKIN = "get_checkin"
        const val GET_STATUS = "get_status"
        const val GET_ACTIVITIES = "get_activities"
        const val GET_JOURNAL = "get_journal"
        const val GET_BODY = "get_body"
        /** ADR 0025 A14.2: an item of at most this many kcal (black coffee, tea, water) may leave its macros out. */
        const val ZERO_KCAL = 5.0
        private const val MAX_MACRO_REFUSALS = 2

        /** ADR 0025 A27: with the macro refusals this leaves room in the turn's tool rounds for the card and the answer. */
        private const val MAX_UNUSABLE_REFUSALS = 2
        private const val SPLIT_MARK = " + "
        const val LOG_FOOD = "log_food"
        const val SEARCH_FOOD_PRODUCTS = "search_food_products"
        private const val MAX_PRODUCT_RESULTS = 5
        const val MAX_PRODUCT_SEARCHES = 3
        private val DIGITS = Regex("[0-9]+")
        private val PRODUCT_TEXT = Regex("[\\p{L}\\p{N} .,'&+-]{3,80}")

        /** ADR 0029 section 3; offered only when the chat has a product service. */
        val PRODUCT_SPEC = ToolSpec(
            SEARCH_FOOD_PRODUCTS,
            "Look a packaged product up in Open Food Facts (per-100 g/ml nutrition, serving size). query is a barcode read from the label, " +
                "else the brand and product name as one text (\"Calvé pindakaas\"). Use it for a product on a photo, then log_food the amount eaten " +
                "with the per-100 values times that amount. Several different results = not sure which one: estimate and say so. Nothing is logged by this call.",
            MiniJson.write(mapOf("type" to "object", "properties" to mapOf("query" to mapOf("type" to "string")), "required" to listOf("query"))),
        )
        const val SET_FIXED_MEAL = "set_fixed_meal"
        const val SHOW_LINK = "show_link"
        const val FILL_CHECKIN = "fill_checkin"
        const val LOG_SPOT = "log_spot"
        private val ENERGY_RANGE = 1..5

        /** ADR 0025 section 3: the routes without a parameter; `food:<date>` and `workout:<id>` are checked separately. */
        val ROUTES = listOf("today", "food", "week", "weight", "days", "workouts", "journal", "strength", "settings:coach")

        const val MAX_LINKS = 3
        const val MAX_CARDS = 5
        const val MAX_FOOD_DAYS_BACK = 31L

        /** The tools that prepare something; the opening answers them with an error (ADR 0025 A5). */
        private val PREPARING = setOf(UPDATE_PROFILE, LOG_FOOD, SET_FIXED_MEAL, SHOW_LINK, FILL_CHECKIN, LOG_SPOT)
        const val MAX_FOOD_ITEMS = 10
        private const val PREPARED = "Prepared as a card; it waits for the person's tap. Nothing has changed yet: say that you prepared it, never that it is done."
        private const val FILLS_TODAY = "The same tap also fills in the vitamins and minerals of what is already logged of this meal today; calories and amounts stay the same: tell the person."

        /** The whitelist of `update_profile` (ADR 0021 section 5): never `enabled` (the opt-in is the user's) nor `language`. */
        val PROFILE_FIELDS = listOf(
            "goalText", "weightGoalKg", "weightGoalDate", "sessionsPerWeek", "fixedSessions", "earliest", "latestEnd",
            "bufferMinutes", "mealSlots", "dislikes", "notes", "intakeDone", "weightPaceKgPerWeek", "weightDirection", "carbGuide",
            "weighDays",
        )

        private const val MAX_RECIPES = 20
        private const val SECONDS = 60
        private const val MINUTES = 60

        private fun schema(properties: Map<String, Any?>, required: List<String>): String =
            MiniJson.write(mapOf("type" to "object", "properties" to properties, "required" to required))

        private val STRING = mapOf("type" to "string")
        private val NUMBER = mapOf("type" to "number")

        /** ADR 0022 F27.4: the optional alcohol of a food item; shared by `log_food`, `set_fixed_meal` and `edit_food_entry`. */
        val ALCOHOL_G = mapOf("type" to "number", "description" to "grams of alcohol for exactly that amount; only for a drink with alcohol, leave it out otherwise")

        /** ADR 0041 section 5 and V17: the optional micros of a `log_food` and `set_fixed_meal` item (the same `[{id, amount}]` shape as the estimate). */
        val MICROS = mapOf(
            "type" to "array",
            "description" to "optional: fibre, vitamins and minerals for exactly that amount, only those you can reasonably estimate; units: " +
                Micro.entries.joinToString(", ") { "${it.wire} ${it.unit.label}" },
            "items" to mapOf(
                "type" to "object",
                "properties" to mapOf("id" to mapOf("type" to "string", "enum" to Micro.entries.map { it.wire }), "amount" to mapOf("type" to "number")),
                "required" to listOf("id", "amount"),
            ),
        )
        /** ADR 0042 N9: the optional NOVA group of a `log_food` and `set_fixed_meal` item. */
        val NOVA = mapOf("type" to listOf("integer", "null"), "description" to "optional: the NOVA group 1-4 of the food (4 = ultra-processed), null when unsure")
        private val DATE = mapOf("type" to "string", "description" to "A date as YYYY-MM-DD")

        val SPECS: List<ToolSpec> = listOf(
            ToolSpec(GET_WEEK, "The planned workouts and meals of the current week, with the workout ids.", schema(emptyMap(), emptyList())),
            ToolSpec(GET_DAY, "One day: its planned workouts and meals and the busy times of the calendar (no titles).", schema(mapOf("date" to DATE), listOf("date"))),
            ToolSpec(GET_FREE_SLOTS, "The free time slots of one day for a workout (inside the person's hours, around busy times).", schema(mapOf("date" to DATE), listOf("date"))),
            ToolSpec(SEARCH_RECIPES, "Search all of the person's recipes by name or tag (the context lists only some of them); an empty query lists some.", schema(mapOf("query" to STRING), listOf("query"))),
            ToolSpec(GET_WEIGHT_TREND, "The weight: latest, 7-day average, change per week, goal, and where the 28-day change sits (fat or lean mass).", schema(emptyMap(), emptyList())),
            ToolSpec(
                PROPOSE_CHANGE,
                "Propose a change to ONE planned workout of the accepted plan. The person decides. Intensity can only go down, the day stays.",
                schema(
                    mapOf(
                        "workoutId" to mapOf("type" to "integer", "description" to "The id from get_week or get_day"),
                        "change" to mapOf(
                            "type" to "object",
                            "properties" to mapOf(
                                "intensity" to mapOf("type" to "string", "enum" to listOf("EASY", "NORMAL", "HARD")),
                                "kind" to mapOf("type" to "string", "enum" to PlannedKind.entries.map { it.name }),
                                "start" to mapOf("type" to "string", "description" to "HH:mm"),
                                "minutes" to mapOf("type" to "integer"),
                                "rest" to mapOf("type" to "boolean", "description" to "true turns the workout into a rest day"),
                            ),
                        ),
                        "why" to STRING,
                    ),
                    listOf("workoutId", "change", "why"),
                ),
            ),
            ToolSpec(
                UPDATE_PROFILE,
                "Prepare a change to the person's profile (goals, times, meal slots, dislikes, notes: what they tell you ABOUT THEMSELVES, never what they ate). " +
                    "It is shown as ONE card that the person taps; nothing is saved by this call. " +
                    "value is text: plain text, a number, true or false, a time HH:mm, a date YYYY-MM-DD, or JSON for lists. " +
                    "fixedSessions is a JSON list of {weekday: MONDAY..SUNDAY, start: HH:mm, minutes, kind, intensity, title}; mealSlots a JSON list of BREAKFAST, LUNCH, DINNER, SNACK. " +
                    "Set intakeDone to true when the intake is finished. " +
                    "weightDirection (LOSE, HOLD or GAIN) is whether the person wants to lose weight, maintain it or gain it: set it only to what the person said, never assume it; " +
                    "weightPaceKgPerWeek (kg per week) follows it: LOSE 0.25, 0.5 or 0.75; GAIN 0.25 or 0.5; HOLD has no pace. " +
                    "carbGuide (true or false) turns the person's daily carb guideline and the food advice around long sessions on or off: only when the person asks for it. " +
                    "weighDays is a JSON list of the weekdays (MONDAY..SUNDAY) on which the person plans to weigh, [] for none: only the days the person names.",
                schema(mapOf("field" to mapOf("type" to "string", "enum" to PROFILE_FIELDS), "value" to STRING), listOf("field", "value")),
            ),
            ToolSpec(GET_FOOD_DAY, "One day of the food log: the entries (id, slot, name, amount, unit, kcal, protein, carbs, fat), totals, target and planned meals. No date = today.", schema(mapOf("date" to DATE), emptyList())),
            ToolSpec(GET_CHECKIN, "The morning check-in of one day (energy, body spots) and whether it is still open. No date = today.", schema(mapOf("date" to DATE), emptyList())),
            ToolSpec(GET_STATUS, "Today's readiness as the Today page shows it: the call level, the night, the lead and the main reasons.", schema(emptyMap(), emptyList())),
            ToolSpec(
                GET_ACTIVITIES,
                "The Garmin activities between two dates (id, date, kind, minutes, distance, load, and feel when the person said how it went); at most ${CoachReads.MAX_DAYS} days.",
                schema(mapOf("from" to DATE, "to" to DATE), listOf("from", "to")),
            ),
            ToolSpec(
                GET_JOURNAL,
                "The journal days between two dates (items such as sauna or alcohol, and moments); at most ${CoachReads.MAX_DAYS} days.",
                schema(mapOf("from" to DATE, "to" to DATE), listOf("from", "to")),
            ),
            ToolSpec(GET_BODY, "The open body spots (part, kind, severity, mode, number of days, trend).", schema(emptyMap(), emptyList())),
            ToolSpec(
                LOG_FOOD,
                "Prepare a card that adds food the person ate to their food log. It is shown to the person, who taps it; nothing is logged by this call. " +
                    "Use this, never update_profile or notes, for anything the person ate or drank. No date = today. Each item needs name, amount, unit (g, ml or serving) and kcal for exactly that amount; " +
                    "proteinG, carbsG and fatG are REQUIRED for every item above ${ZERO_KCAL.toInt()} kcal: estimate them for exactly that amount, matching kcal (4/4/9); the call is refused without them. " +
                    "When an item does not add up the call is refused once with its name: correct it and send ALL items again. One item per food: a name that joins foods (\"kwark + banaan\") is refused with SPLIT_ITEMS. " +
                    "Food the person counts in pieces (plakjes, boterhammen, eetlepels, glazen, kopjes) gets portion {name, grams} (ml for a drink) of ONE such portion and count (how many); " +
                    "amount and unit then are the total (count x grams of one portion) and kcal and macros are for that total. " +
                    "A packaged product is ONE usual portion (2 plakjes kalkoenfilet, 1 boterham, 1 eetlepel), never the whole pack, unless the person said how much. " +
                    "When you cannot tell how much, ask ONCE in portions (\"Hoeveel plakjes?\"), never in grams, and log nothing until they answer. " +
                    "Items that are already in the food log of that date (any meal; the same name or a shared main word) are left off the card and come back in alreadyLogged; " +
                    "when all of them are there the call fails with ALREADY_LOGGED and nothing is prepared: tell the person it is already logged. " +
                    "Set again to true ONLY after the person confirmed that it was another portion.",
                schema(
                    mapOf(
                        "date" to DATE,
                        "again" to mapOf("type" to "boolean", "description" to "true skips the check for entries already logged; only after the person confirmed another portion"),
                        "slot" to mapOf("type" to "string", "enum" to FoodSlot.entries.map { it.name }),
                        "items" to mapOf(
                            "type" to "array",
                            "items" to mapOf(
                                "type" to "object",
                                "properties" to mapOf(
                                    "name" to STRING, "amount" to NUMBER, "unit" to mapOf("type" to "string", "enum" to listOf("g", "ml", "serving")),
                                    "kcal" to NUMBER, "proteinG" to NUMBER, "carbsG" to NUMBER, "fatG" to NUMBER, "alcoholG" to ALCOHOL_G, "micros" to MICROS, "nova" to NOVA,
                                    "portion" to mapOf(
                                        "type" to "object",
                                        "properties" to mapOf(
                                            "name" to mapOf("type" to "string", "enum" to Portion.entries.map { it.wire }),
                                            "grams" to NUMBER, "ml" to NUMBER,
                                        ),
                                        "required" to listOf("name"),
                                    ),
                                    "count" to NUMBER,
                                ),
                                "required" to listOf("name", "amount", "unit", "kcal"),
                            ),
                        ),
                    ),
                    listOf("slot", "items"),
                ),
            ),
            ToolSpec(
                SET_FIXED_MEAL,
                "Prepare a card that makes a meal the person eats the same way on set weekdays their FIXED meal: it is then in their week plan on those days and logged with one tap. " +
                    "Use it when they say they eat something every day or on set days (\"elke dag een boterham met kaas\"), never update_profile or notes. " +
                    "It is shown as a card the person taps; nothing is saved by this call. weekdays defaults to every day (MONDAY..SUNDAY). " +
                    "Each item needs name, amount, unit (g, ml or serving) and kcal for exactly that amount; all items must be valid or nothing is prepared. " +
                    "Give ONE item per food (kwark, banaan, granola, koffie), never one item that joins foods (a name with \" + \" is refused with SPLIT_ITEMS): " +
                    "logging the meal adds one food-log line per item. proteinG, carbsG and fatG are REQUIRED for every item above ${ZERO_KCAL.toInt()} kcal, " +
                    "estimated for exactly that amount and matching kcal (4/4/9); the call is refused without them. The meal's own name may join the foods.",
                schema(
                    mapOf(
                        "slot" to mapOf("type" to "string", "enum" to MealSlot.entries.map { it.name }),
                        "name" to STRING,
                        "weekdays" to mapOf("type" to "array", "items" to mapOf("type" to "string", "enum" to DayOfWeek.entries.map { it.name })),
                        "items" to mapOf(
                            "type" to "array",
                            "items" to mapOf(
                                "type" to "object",
                                "properties" to mapOf(
                                    "name" to STRING, "amount" to NUMBER, "unit" to mapOf("type" to "string", "enum" to listOf("g", "ml", "serving")),
                                    "kcal" to NUMBER, "proteinG" to NUMBER, "carbsG" to NUMBER, "fatG" to NUMBER, "alcoholG" to ALCOHOL_G, "micros" to MICROS, "nova" to NOVA,
                                ),
                                "required" to listOf("name", "amount", "unit", "kcal"),
                            ),
                        ),
                    ),
                    listOf("slot", "name", "items"),
                ),
            ),
            ToolSpec(
                FILL_CHECKIN,
                "Prepare the card that fills in today's check-in for the person, from what they told you about how they feel. It is shown as a card the person taps; nothing is saved by this call. " +
                    "energy is 1 (empty), 2 (tired), 3 (OK), 4 (fresh) or 5 (full) and only while today's energy is still open. " +
                    "spots answers the follow-up of an open spot: part (the id with its side from get_checkin, questions.followUps) and answer BETTER, SAME, WORSE or GONE. " +
                    "Ask again when you are not sure which value the person means (\"moe of leeg?\"); never guess. Anything that is not open today is an error.",
                schema(
                    mapOf(
                        "energy" to mapOf("type" to "integer", "minimum" to 1, "maximum" to 5),
                        "spots" to mapOf(
                            "type" to "array",
                            "items" to mapOf(
                                "type" to "object",
                                "properties" to mapOf("part" to STRING, "answer" to mapOf("type" to "string", "enum" to BodyAnswer.entries.map { it.name })),
                                "required" to listOf("part", "answer"),
                            ),
                        ),
                    ),
                    emptyList(),
                ),
            ),
            ToolSpec(
                LOG_SPOT,
                "Prepare a card that writes down where in the body the person has stiffness, soreness or pain, today. It is shown as a card the person taps; nothing is saved by this call. " +
                    "The place must be exact: ask until you know which side (left or right), front or back, and which joint or muscle; never guess. " +
                    "part is the body-map id without the side (${BodyPartWords.BASE_IDS.joinToString(", ")}); side is left or right for every part that has sides (not for neck-front, neck-back, abs, lower-back). " +
                    "kind is STIFF, SORE or PAIN; severity is MILD, MODERATE or BAD. " +
                    "Use it for a spot that is back again after it was closed, too.",
                schema(
                    mapOf(
                        "part" to mapOf("type" to "string", "enum" to BodyPartWords.BASE_IDS.toList()),
                        "side" to mapOf("type" to "string", "enum" to listOf("left", "right")),
                        "kind" to mapOf("type" to "string", "enum" to BodyKind.entries.map { it.name }),
                        "severity" to mapOf("type" to "string", "enum" to BodySeverity.entries.map { it.name }),
                    ),
                    listOf("part", "kind", "severity"),
                ),
            ),
            ToolSpec(
                SHOW_LINK,
                "Show a button under your reply that takes the person to a page. Routes: ${ROUTES.joinToString(", ")}, food:<yyyy-mm-dd>, workout:<activityId> (an id from get_activities). At most $MAX_LINKS per reply.",
                schema(mapOf("route" to STRING), listOf("route")),
            ),
        )
    }
}
