package dev.opencoach.core.chat

import dev.opencoach.core.body.BodyService
import dev.opencoach.core.body.ClosedSpot
import dev.opencoach.core.body.FollowUp
import dev.opencoach.core.call.CallReason
import dev.opencoach.core.checkin.CheckinService
import dev.opencoach.core.food.EntryCommand
import dev.opencoach.core.food.EstimatedItem
import dev.opencoach.core.food.FoodEntry
import dev.opencoach.core.food.FoodService
import dev.opencoach.core.food.TargetService
import dev.opencoach.core.garmin.GarminMode
import dev.opencoach.core.garmin.GarminModes
import dev.opencoach.core.model.UserId
import dev.opencoach.core.notify.port.ActivityFeelQueries
import dev.opencoach.core.journal.port.JournalEntryQueries
import dev.opencoach.core.planner.PlannerSignals
import dev.opencoach.core.workout.port.ManualWorkoutQueries
import dev.opencoach.core.plan.MealSlot
import dev.opencoach.core.workout.port.WorkoutQueries
import dev.opencoach.core.workout.ManualKinds
import dev.opencoach.core.status.StatusService
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * The open questions of today's check-in (ADR 0025 A10.1): [energyOpen] = no energy yet, [followUps] = the follow-ups of
 * parts that are open since before today and not answered today, [recentlyClosed] = parts closed in the last 14 days (asked
 * along when something else is open; never a reason to open by themselves).
 */
data class CheckinQuestions(val energyOpen: Boolean, val followUps: List<FollowUp>, val recentlyClosed: List<ClosedSpot>) {
    val open: Boolean get() = energyOpen || followUps.isNotEmpty()
}

/** A Garmin activity as `set_feel` needs it: its local [date] and [typeKey]. */
data class ActivityDay(val date: LocalDate, val typeKey: String?)

/**
 * What the coach may read beyond its context (ADR 0025 section 1): the person's own data, as JSON-ready maps of numbers and
 * short text. Every call names the user. The caller ([ChatTools]) bounds ranges; an implementation bounds rows ([MAX_ROWS]).
 * Never keys, tokens, URLs of integrations, other users or auth/admin data.
 */
interface CoachReads {
    fun foodDay(userId: UserId, date: LocalDate): Map<String, Any?>

    fun checkin(userId: UserId, date: LocalDate): Map<String, Any?>

    /** What today's check-in still asks (ADR 0025 A10.1); the same questions `get_checkin` reports. */
    fun checkinQuestions(userId: UserId): CheckinQuestions

    fun status(userId: UserId): Map<String, Any?>

    /** Activities starting in `[from, to]` (local dates), oldest first, at most [MAX_ROWS]: the newest ones when the range holds more. */
    fun activities(userId: UserId, from: LocalDate, to: LocalDate): List<Map<String, Any?>>

    /** One map per day of `[from, to]` that has an entry or an acted-on moment, at most [MAX_ROWS]. */
    fun journal(userId: UserId, from: LocalDate, to: LocalDate): List<Map<String, Any?>>

    /** The open body spots; [signals] are the caller's (a chat turn computes them once), their spot modes are shown. */
    fun body(userId: UserId, signals: PlannerSignals): Map<String, Any?>

    /** True when [activityId] is one of the user's activities (the `workout:<id>` link). */
    fun ownsActivity(userId: UserId, activityId: Long): Boolean

    /** ADR 0025 A24.1: the local date and type key of the user's own Garmin activity [activityId] (what a FEEL card shows), or null (unknown, another user's). */
    fun activityDay(userId: UserId, activityId: Long): ActivityDay?

    /** The user's own food entry [id], or null (unknown or another user's): what `edit_food` and `delete_food` (ADR 0025 A11) show on a card. */
    fun foodEntry(userId: UserId, id: Long): FoodEntry?

    /**
     * What the food entry PATCH would make of entry [id] with [command], stored nowhere (S1 included).
     * @throws dev.opencoach.core.food.FoodEntryNotFoundException @throws dev.opencoach.core.food.InvalidNutritionException
     * @throws dev.opencoach.core.food.InvalidFoodSourceException
     */
    fun previewFoodEdit(userId: UserId, id: Long, command: EntryCommand): FoodEntry

    /** ADR 0041 V18: whether a fixed meal of [items] would also fill in the micros of what is logged of it on [date]. Only yes or no: the coach sees no values (V11). */
    fun canFillMicros(userId: UserId, date: LocalDate, slot: MealSlot, items: List<EstimatedItem>): Boolean

    companion object {
        const val MAX_ROWS = 100
        const val MAX_DAYS = 31
    }
}

/** [CoachReads] over the services the screens use, so the coach sees exactly what the person sees. */
class ServiceCoachReads(
    private val food: FoodService,
    private val targets: TargetService,
    private val checkins: CheckinService,
    private val status: StatusService,
    private val workouts: WorkoutQueries,
    private val journal: JournalEntryQueries,
    private val body: BodyService,
    private val clock: Clock,
    private val zone: ZoneId,
    /** ADR 0025 A22: the feel label of each activity row (never the note); null = none are listed. */
    private val feels: ActivityFeelQueries? = null,
    /** ADR 0033 E20: the Garmin mode decides what `get_status` returns; null = CONNECTED. */
    private val modes: GarminModes? = null,
    /** ADR 0033 section 5.5: the person's own workouts join `get_activities` as `source: MANUAL` rows; null = none are listed. */
    private val manual: ManualWorkoutQueries? = null,
) : CoachReads {

    override fun canFillMicros(userId: UserId, date: LocalDate, slot: MealSlot, items: List<EstimatedItem>): Boolean =
        food.canFillMicros(userId, date, slot, items)

    override fun foodDay(userId: UserId, date: LocalDate): Map<String, Any?> {
        val day = food.day(userId, date)
        val target = targets.targetOf(userId, date)?.target
        return linkedMapOf(
            "date" to date.toString(),
            "entries" to day.entries.filter { !it.hidden }.take(CoachReads.MAX_ROWS).map {
                linkedMapOf(
                    "id" to it.id, "slot" to it.slot.name, "name" to it.name, "amount" to it.amount, "unit" to it.unit.wire,
                    // ADR 0041 V17: carbs and fat too, so that a fixed meal made again from a logged day keeps them instead of a new guess.
                    "kcal" to it.kcal, "proteinG" to it.proteinG, "carbsG" to it.carbsG, "fatG" to it.fatG,
                )
            },
            "totals" to mapOf("source" to day.intake.source.name, "kcal" to day.intake.kcal, "proteinG" to day.intake.proteinG),
            "incomplete" to day.incomplete,
            "target" to target?.let { mapOf("kcal" to it.kcal, "proteinG" to it.proteinG) },
            "plannedMeals" to day.plannedMeals.filter { !it.skipped }.take(CoachReads.MAX_ROWS).map {
                mapOf("slot" to it.slot.name, "recipe" to it.recipeName, "kcalPerServing" to it.kcalPerServing, "logged" to it.logged)
            },
        )
    }

    override fun checkin(userId: UserId, date: LocalDate): Map<String, Any?> {
        val checkIn = checkins.find(userId, date)
        val spots = body.entriesOn(userId, date).filter { it.answer != null || it.kind != null }
        val result = linkedMapOf<String, Any?>(
            "date" to date.toString(),
            "open" to (checkIn == null),
            "energy" to checkIn?.energy,
            "spots" to spots.take(CoachReads.MAX_ROWS).map {
                mapOf("part" to it.part.id, "kind" to it.kind?.name, "severity" to it.severity?.name, "answer" to it.answer?.name)
            },
        )
        if (date == today()) result["questions"] = questionsJson(checkinQuestions(userId))
        return result
    }

    override fun checkinQuestions(userId: UserId): CheckinQuestions {
        val date = today()
        return CheckinQuestions(checkins.find(userId, date) == null, body.body(userId).followUps, body.recentlyClosed(userId))
    }

    private fun today(): LocalDate = clock.instant().atZone(zone).toLocalDate()

    /** The parts are catalogue ids with their side; the answers fill_checkin accepts are `BETTER`, `SAME`, `WORSE`, `GONE`. */
    private fun questionsJson(q: CheckinQuestions): Map<String, Any?> = linkedMapOf(
        "energyOpen" to q.energyOpen,
        "followUps" to q.followUps.take(CoachReads.MAX_ROWS).map {
            mapOf("part" to it.part.id, "kind" to it.last.kind.name, "severity" to it.last.severity.name, "lastRated" to it.last.date.toString())
        },
        "recentlyClosed" to q.recentlyClosed.take(CoachReads.MAX_ROWS).map { mapOf("part" to it.part.id, "closedOn" to it.endedOn.toString()) },
    )

    /**
     * ADR 0033 E20: without a key (mode NONE or PENDING) only `date`, `callLevel`, `callBasis` and `movers`; the night, readiness and lead
     * are Garmin concepts and are absent. `callBasis` is the call's own `basis` (section 5.2).
     */
    override fun status(userId: UserId): Map<String, Any?> {
        val s = status.status(userId)
        val v = s.verdict
        val connected = (modes?.mode(userId) ?: GarminMode.CONNECTED) == GarminMode.CONNECTED
        val movers = v.because.take(MAX_MOVERS).map { moverJson(it) }
        if (!connected) {
            return linkedMapOf("date" to s.date.toString(), "callLevel" to v.call.level?.name, "callBasis" to v.call.basis.name, "movers" to movers)
        }
        return linkedMapOf(
            "date" to s.date.toString(),
            "night" to s.night.status.name,
            "callLevel" to v.call.level?.name,
            "callBasis" to v.call.basis.name,
            "provisional" to v.provisional,
            "leadDomain" to v.lead.domain.name,
            "leadState" to v.lead.state?.name,
            "readinessScore" to v.readiness.score,
            "readinessBand" to v.readiness.band?.name,
            "movers" to movers,
        )
    }

    override fun activities(userId: UserId, from: LocalDate, to: LocalDate): List<Map<String, Any?>> {
        val start = from.atStartOfDay(zone).toInstant()
        val end = to.plusDays(1).atStartOfDay(zone).toInstant()
        val rows = workouts.startingBetween(userId, start, end).takeLast(CoachReads.MAX_ROWS)
        val feelOf = feels?.feels(userId, rows.map { it.id }).orEmpty()
        val garmin = rows.map {
            linkedMapOf<String, Any?>(
                "id" to it.id,
                "date" to (it.startTimeLocal?.toLocalDate() ?: it.startTime.atZone(zone).toLocalDate()).toString(),
                "kind" to it.typeKey,
                "minutes" to it.durationSeconds?.let { s -> Math.round(s / SECONDS) },
                "distanceKm" to it.distanceMeters?.let { m -> Math.round(m / METERS * TENTH) / TENTH },
                "load" to it.trainingLoad?.let { l -> Math.round(l) },
            ).also { m -> feelOf[it.id]?.let { f -> m["feel"] = f.name } }
        }
        // ADR 0033 section 5.5: the person's own workouts, marked MANUAL, with no id (a `workout:` link cannot point at one), no load and never the title.
        val own = manual?.list(userId, from, to, CoachReads.MAX_ROWS).orEmpty().map {
            linkedMapOf<String, Any?>(
                "date" to it.date.toString(),
                "kind" to ManualKinds.typeKey(it.kind),
                "minutes" to it.minutes,
                "distanceKm" to it.distanceKm,
                "intensity" to it.intensity.name,
                "source" to "MANUAL",
            )
        }
        if (own.isEmpty()) return garmin
        // A range with more rows than MAX_ROWS keeps the newest (both lists already hold their newest MAX_ROWS); the stable sort keeps a day's Garmin rows first.
        return (garmin + own).sortedBy { it["date"] as String }.takeLast(CoachReads.MAX_ROWS)
    }

    override fun journal(userId: UserId, from: LocalDate, to: LocalDate): List<Map<String, Any?>> {
        val entries = journal.entriesIn(userId, from, to).groupBy { it.date }
        val moments = journal.momentStates(userId, from).filter { it.date <= to }.groupBy { it.date }
        return (entries.keys + moments.keys).sorted().take(CoachReads.MAX_ROWS).map { date ->
            linkedMapOf(
                "date" to date.toString(),
                "items" to entries[date].orEmpty().map { mapOf("item" to it.item.name, "time" to it.time?.toString(), "parts" to it.parts.map { p -> p.id }) },
                "moments" to moments[date].orEmpty().map { mapOf("id" to it.id, "status" to it.status.name, "item" to it.item?.name, "reason" to it.reason?.name) },
            )
        }
    }

    override fun body(userId: UserId, signals: PlannerSignals): Map<String, Any?> {
        val today = clock.instant().atZone(zone).toLocalDate()
        val modes = signals.spots.associate { it.part to it.mode.name }
        return mapOf(
            "spots" to body.body(userId).open.take(CoachReads.MAX_ROWS).map {
                linkedMapOf(
                    "part" to it.part.id, "kind" to it.kind.name, "severity" to it.severity.name, "mode" to modes[it.part.id],
                    "days" to ChronoUnit.DAYS.between(it.since, today) + 1, "trend" to it.trend?.name,
                )
            },
        )
    }

    override fun ownsActivity(userId: UserId, activityId: Long): Boolean = workouts.activity(userId, activityId) != null

    override fun activityDay(userId: UserId, activityId: Long): ActivityDay? = workouts.activity(userId, activityId)?.let {
        ActivityDay(it.startTimeLocal?.toLocalDate() ?: it.startTime.atZone(zone).toLocalDate(), it.typeKey)
    }

    override fun foodEntry(userId: UserId, id: Long): FoodEntry? = food.entry(userId, id)

    override fun previewFoodEdit(userId: UserId, id: Long, command: EntryCommand): FoodEntry = food.previewUpdate(userId, id, command)

    internal companion object {
        /** One `get_status` mover; issue 25: a SIGN_WORSE mover names its metric, so that the coach says which signal and never the code. */
        fun moverJson(r: CallReason): Map<String, Any?> =
            linkedMapOf<String, Any?>("code" to r.code.name, "effect" to r.effect.name).also { m -> if (r is CallReason.SignWorse) m["metric"] = r.metric.name }

        const val MAX_MOVERS = 8
        const val SECONDS = 60.0
        const val METERS = 1000.0
        const val TENTH = 10.0
    }
}
