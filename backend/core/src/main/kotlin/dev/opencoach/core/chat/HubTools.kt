package dev.opencoach.core.chat

import dev.opencoach.core.model.BodyPart
import dev.opencoach.core.coach.ActionPayload
import dev.opencoach.core.coach.FoodDeletePayload
import dev.opencoach.core.coach.FoodEditPayload
import dev.opencoach.core.coach.FoodPatch
import dev.opencoach.core.coach.FeelPayload
import dev.opencoach.core.coach.FoodSnapshot
import dev.opencoach.core.coach.JournalPayload
import dev.opencoach.core.coach.WeekDraftPayload
import dev.opencoach.core.coach.WorkoutStatusPayload
import dev.opencoach.core.shared.ToolSpec
import dev.opencoach.core.food.EntryCommand
import dev.opencoach.core.food.FoodEntry
import dev.opencoach.core.food.FoodEntryNotFoundException
import dev.opencoach.core.food.FoodSlot
import dev.opencoach.core.food.FoodSource
import dev.opencoach.core.food.FoodUnit
import dev.opencoach.core.food.InvalidFoodSourceException
import dev.opencoach.core.food.InvalidNutritionException
import dev.opencoach.core.journal.JournalItem
import dev.opencoach.core.json.MiniJson
import dev.opencoach.core.model.UserId
import dev.opencoach.core.notify.Feel
import dev.opencoach.core.notify.NotificationService
import dev.opencoach.core.plan.IsoWeeks
import dev.opencoach.core.plan.PlanStatus
import dev.opencoach.core.plan.WorkoutStatus
import dev.opencoach.core.planner.OccurrenceService
import dev.opencoach.core.planner.PlanSessions
import dev.opencoach.core.planner.port.WeekPlanQueries
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.abs

/**
 * The six tools of ADR 0025 A11 and A24 (`log_journal`, `set_workout_status`, `edit_food`, `delete_food`, `request_week_draft`, `set_feel`), used by
 * [ChatTools] for one turn. Each PREPARES one card (nothing is written until the person taps) after checking everything the server
 * already knows: ids the person does not own are an error like an unknown id (never another user's data), so the person is never shown
 * a card that cannot work. A card is one per target (the last call for the same journal item, workout, entry or week wins; an entry
 * gets one card per turn).
 */
internal class HubTools(
    private val userId: UserId,
    private val plans: WeekPlanQueries,
    private val reads: CoachReads,
    private val today: LocalDate,
    /** False once the turn holds its maximum of cards (ADR 0025 A6), whatever kind they are. */
    private val roomForCard: () -> Boolean,
    /** ADR 0025 A15: checks the sessions that are not plan rows; null = `occurrenceId` is refused. */
    private val occurrences: OccurrenceService? = null,
) {
    private val journalCards = linkedMapOf<Pair<LocalDate, JournalItem>, JournalPayload>()
    /** Keyed by the plan row id or the occurrence id (as text): one card per target. */
    private val statusCards = linkedMapOf<String, WorkoutStatusPayload>()
    private val foodCards = linkedMapOf<Long, ActionPayload>()
    private val draftCards = linkedMapOf<LocalDate, WeekDraftPayload>()

    /** ADR 0025 A24.1: one FEEL card per activity (a second call for the same id replaces the first). */
    private val feelCards = linkedMapOf<Long, FeelPayload>()

    fun cards(): List<ActionPayload> = journalCards.values + statusCards.values + foodCards.values + draftCards.values + feelCards.values

    fun cardCount(): Int = journalCards.size + statusCards.size + foodCards.size + draftCards.size + feelCards.size

    fun handles(name: String): Boolean = name in NAMES

    fun run(name: String, args: Map<String, Any?>): BuilderOutcome = when (name) {
        LOG_JOURNAL -> logJournal(args)
        SET_WORKOUT_STATUS -> setWorkoutStatus(args)
        EDIT_FOOD -> editFood(args)
        DELETE_FOOD -> deleteFood(args)
        REQUEST_WEEK_DRAFT -> requestWeekDraft(args)
        SET_FEEL -> setFeel(args)
        else -> error("UNKNOWN_TOOL", "There is no tool with this name")
    }

    private fun prepared(extra: Map<String, Any?> = emptyMap()) = BuilderOutcome(linkedMapOf<String, Any?>("ok" to true, "prepared" to true) + extra + ("message" to PREPARED), false)

    private fun error(code: String, message: String) = BuilderOutcome(mapOf("error" to code, "message" to message), true)

    private fun tooMany() = error("TOO_MANY_ACTIONS", "At most $MAX_CARDS cards in one turn")

    // ------------------------------------------------------------------------------------------------ log_journal

    private fun logJournal(args: Map<String, Any?>): BuilderOutcome {
        val date = when ((args["day"] as? String ?: throw IllegalArgumentException("day")).trim().lowercase()) {
            "today" -> today
            "yesterday" -> today.minusDays(1)
            else -> return error("INVALID_DAY", "day is today or yesterday (the journal takes only those two days)")
        }
        val item = JournalItem.entries.firstOrNull { it.name == (args["item"] as? String ?: throw IllegalArgumentException("item")).trim().uppercase() }
            ?: return error("INVALID_ITEM", "item is one of ${JournalItem.entries.joinToString(", ") { it.name }}")
        val time = when (val raw = args["time"]) {
            null -> null
            is String -> raw.trim().takeIf { TIME.matches(it) }?.let(LocalTime::parse) ?: return error("INVALID_TIME", "time is HH:mm (00:00 to 23:59)")
            else -> throw IllegalArgumentException("time")
        }
        val rawParts = when (val raw = args["parts"]) {
            null -> emptyList<Any?>()
            is List<*> -> raw
            else -> throw IllegalArgumentException("parts")
        }
        val parts = rawParts.map {
            BodyPart.fromId((it as? String ?: throw IllegalArgumentException("part")).trim().lowercase()) ?: return error("UNKNOWN_PART", "parts are body-map ids with their side, such as knee-left or lower-back")
        }.distinct().sortedBy { it.ordinal }
        if (parts.isNotEmpty() && !item.bodyParts) return error("PARTS_NOT_ALLOWED", "$item takes no body parts; leave parts out")
        // ADR 0025 A21.3: the same item with the same time and parts already in the journal on that date makes no card; another time or other parts is a real change.
        val logged = reads.journal(userId, date, date).any { day ->
            (day["items"] as? List<*>).orEmpty().any {
                val m = it as? Map<*, *>
                m?.get("item") == item.name && m["time"] == time?.toString() && (m["parts"] as? List<*>).orEmpty().toSet() == parts.map { p -> p.id }.toSet()
            }
        }
        if (logged) return error("ALREADY_IN_JOURNAL", "${item.name} with this time and these parts is already in the journal of $date; nothing is prepared. Say that it is already there")
        if ((date to item) !in journalCards && !roomForCard()) return tooMany()
        journalCards[date to item] = JournalPayload(date, item, time, parts)
        return prepared()
    }

    // ------------------------------------------------------------------------------------------------ set_workout_status

    private fun setWorkoutStatus(args: Map<String, Any?>): BuilderOutcome {
        // A negative id (what get_week lists for a session without a plan row) is that session's occurrence (ADR 0025 A17 a).
        val negative = (args["workoutId"] as? BigDecimal)?.takeIf { it.signum() < 0 }?.toLong()?.let(PlanSessions::occurrenceIdOf)
        val occurrence = (args["occurrenceId"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: negative
        val id = if (occurrence != null) null else id(args["workoutId"]) ?: throw IllegalArgumentException("workoutId")
        val status = when ((args["status"] as? String ?: throw IllegalArgumentException("status")).trim().uppercase()) {
            "DONE" -> WorkoutStatus.DONE
            "SKIPPED" -> WorkoutStatus.SKIPPED
            else -> return error("INVALID_STATUS", "status is DONE or SKIPPED")
        }
        if (occurrence != null) {
            // ADR 0025 A15: a session without a plan row (a fixed session of today without a week plan, a one-off session).
            val w = occurrences?.find(userId, occurrence)
                ?: return error("NO_SUCH_WORKOUT", "That session is not in the person's week (or the week has a plan: then use the plan row's id from get_week); use the occurrenceId from get_week or get_day")
            if (w.date > today) return error("WORKOUT_IN_FUTURE", "That session is still to come; only today's and earlier sessions can be marked done or skipped")
            if (occurrence !in statusCards && !roomForCard()) return tooMany()
            statusCards[occurrence] = WorkoutStatusPayload(null, w.title, w.date, status, occurrence)
            return prepared()
        }
        val stored = id?.let { plans.workout(userId, it) }
        if (id == null || stored == null || stored.planStatus != PlanStatus.ACCEPTED) {
            return error("NO_SUCH_WORKOUT", "That workout is not in the accepted plan; use the ids from get_week")
        }
        val w = stored.workout
        if (w.date > today) return error("WORKOUT_IN_FUTURE", "That workout is still to come; only today's and earlier workouts can be marked done or skipped")
        if (id.toString() !in statusCards && !roomForCard()) return tooMany()
        statusCards[id.toString()] = WorkoutStatusPayload(id, w.title, w.date, status)
        return prepared()
    }

    // ------------------------------------------------------------------------------------------------ set_feel

    /** ADR 0025 A24.1: one of the person's Garmin activities whose feel window is open; the card holds the label only, never a note. */
    private fun setFeel(args: Map<String, Any?>): BuilderOutcome {
        val id = id(args["doneWorkout"]) ?: throw IllegalArgumentException("doneWorkout")
        val feel = when ((args["feel"] as? String ?: throw IllegalArgumentException("feel")).trim().uppercase()) {
            "GOOD" -> Feel.GOOD
            "HARD" -> Feel.HARD
            else -> return error("INVALID_FEEL", "feel is GOOD or HARD")
        }
        val activity = reads.activityDay(userId, id)
            ?: return error("NO_SUCH_WORKOUT", "That activity is not one of the person's Garmin workouts; use the id the note's question names or one from get_activities")
        if (today.isAfter(activity.date.plusDays(NotificationService.FEEL_DAYS))) {
            return error("FEEL_WINDOW_CLOSED", "How a workout went can only be saved for ${NotificationService.FEEL_DAYS} days after it; this one is older")
        }
        if (id !in feelCards && !roomForCard()) return tooMany()
        feelCards[id] = FeelPayload(id, feel, activity.date, activity.typeKey)
        return prepared()
    }

    // ------------------------------------------------------------------------------------------------ edit_food and delete_food

    /** The user's own entry of the last [MAX_FOOD_DAYS_BACK] days that the app lets them change, or the error to answer with. */
    private fun ownEntry(args: Map<String, Any?>): Pair<FoodEntry?, BuilderOutcome?> {
        val id = id(args["entryId"]) ?: throw IllegalArgumentException("entryId")
        val entry = reads.foodEntry(userId, id) ?: return null to error("NO_SUCH_ENTRY", "That is not one of the person's food entries; use the ids from get_food_day")
        if (entry.source == FoodSource.GARMIN) return null to error("NOT_EDITABLE", "That entry comes from Garmin; it cannot be changed or removed here")
        if (entry.date > today || entry.date < today.minusDays(MAX_FOOD_DAYS_BACK)) {
            return null to error("ENTRY_TOO_OLD", "Only entries of the last $MAX_FOOD_DAYS_BACK days can be changed or removed")
        }
        if (id in foodCards) return null to error("ALREADY_PREPARED", "This entry already has a card in this turn")
        return entry to null
    }

    private fun editFood(args: Map<String, Any?>): BuilderOutcome {
        val amount = number(args, "amount")
        val unit = (args["unit"] as? String)?.let { FoodUnit.ofWire(it.trim().lowercase()) ?: return error("INVALID_UNIT", "unit is g, ml or serving") }
        val kcal = number(args, "kcal")
        val protein = number(args, "proteinG")
        val carbs = number(args, "carbsG")
        val fat = number(args, "fatG")
        val alcohol = number(args, "alcoholG")
        val slot =(args["slot"] as? String)?.let { s -> FoodSlot.entries.firstOrNull { it.name == s.trim().uppercase() } ?: return error("INVALID_SLOT", "slot is ${FoodSlot.entries.joinToString(", ") { it.name }}") }
        if (amount == null && unit == null && kcal == null && protein == null && carbs == null && fat == null && alcohol == null && slot == null) {
            return error("NOTHING_TO_CHANGE", "Give at least one of amount, unit, kcal, proteinG, carbsG, fatG, alcoholG, slot")
        }
        if (kcal == null && (protein != null || carbs != null || fat != null || alcohol != null)) {
            return error("KCAL_NEEDED", "A new protein, carbs, fat or alcohol comes with kcal: a new kcal replaces all five values")
        }
        val (entry, failure) = ownEntry(args)
        if (entry == null) return failure ?: error("NO_SUCH_ENTRY", "That is not one of the person's food entries")
        val after = try {
            reads.previewFoodEdit(userId, entry.id, EntryCommand(slot = slot, amount = amount, unit = unit, kcal = kcal, proteinG = protein, carbsG = carbs, fatG = fat, alcoholG = alcohol))
        } catch (_: InvalidNutritionException) {
            return error("INVALID_NUTRITION", "Those numbers do not add up (S1: kcal against protein, carbs and fat at 4/4/9, amount and kcal in range); nothing is prepared")
        } catch (_: InvalidFoodSourceException) {
            return error("NOT_EDITABLE", "That entry cannot be changed this way")
        } catch (_: FoodEntryNotFoundException) {
            return error("NO_SUCH_ENTRY", "That is not one of the person's food entries")
        }
        // A recipe or product entry computes its own nutrition: what the person would be shown must be what they asked for.
        if ((amount != null && after.amount != amount) || (unit != null && after.unit != unit) || (kcal != null && abs((after.kcal ?: 0.0) - kcal) > KCAL_TOLERANCE)) {
            return error("FIELD_NOT_EDITABLE", "This entry's nutrition is computed from its ${entry.source.name.lowercase()} source: only its amount (in its own unit) and slot can change")
        }
        val before = FoodSnapshot.of(entry)
        val afterSnapshot = FoodSnapshot.of(after)
        if (before == afterSnapshot) return error("NOTHING_CHANGES", "That edit changes nothing")
        if (!roomForCard()) return tooMany()
        foodCards[entry.id] = FoodEditPayload(entry.id, before, FoodPatch(amount, unit, kcal, protein, carbs, fat, slot, alcohol), afterSnapshot)
        return prepared(mapOf("entryId" to entry.id))
    }

    private fun deleteFood(args: Map<String, Any?>): BuilderOutcome {
        val (entry, failure) = ownEntry(args)
        if (entry == null) return failure ?: error("NO_SUCH_ENTRY", "That is not one of the person's food entries")
        if (!roomForCard()) return tooMany()
        foodCards[entry.id] = FoodDeletePayload(entry.id, FoodSnapshot.of(entry))
        return prepared(mapOf("entryId" to entry.id))
    }

    // ------------------------------------------------------------------------------------------------ request_week_draft

    private fun requestWeekDraft(args: Map<String, Any?>): BuilderOutcome {
        val monday = when ((args["week"] as? String ?: throw IllegalArgumentException("week")).trim().lowercase()) {
            "current" -> IsoWeeks.mondayOf(today)
            "next" -> IsoWeeks.mondayOf(today).plusDays(DAYS_IN_WEEK)
            else -> return error("INVALID_WEEK", "week is current or next")
        }
        if (plans.plansOfWeek(userId, monday).any { it.status == PlanStatus.GENERATING || it.status == PlanStatus.DRAFT }) {
            return error("DRAFT_EXISTS", "A proposal for that week exists already or is being made; the person sees it in Week")
        }
        if (monday !in draftCards && !roomForCard()) return tooMany()
        draftCards[monday] = WeekDraftPayload(monday)
        return prepared()
    }

    // ------------------------------------------------------------------------------------------------ values

    private fun id(raw: Any?): Long? = (raw as? BigDecimal)?.takeIf { it.signum() > 0 }?.toLong() ?: (raw as? String)?.trim()?.toLongOrNull()?.takeIf { it > 0 }

    private fun number(args: Map<String, Any?>, key: String): Double? = when (val raw = args[key]) {
        null -> null
        is BigDecimal -> raw.toDouble()
        is String -> raw.trim().replace(',', '.').toBigDecimalOrNull()?.toDouble() ?: throw IllegalArgumentException(key)
        else -> throw IllegalArgumentException(key)
    }?.also { if (!it.isFinite()) throw IllegalArgumentException(key) }

    companion object {
        const val LOG_JOURNAL = "log_journal"
        const val SET_WORKOUT_STATUS = "set_workout_status"
        const val EDIT_FOOD = "edit_food"
        const val DELETE_FOOD = "delete_food"
        const val REQUEST_WEEK_DRAFT = "request_week_draft"
        const val SET_FEEL = "set_feel"

        val NAMES = setOf(LOG_JOURNAL, SET_WORKOUT_STATUS, EDIT_FOOD, DELETE_FOOD, REQUEST_WEEK_DRAFT, SET_FEEL)

        /** Every one of them prepares a card; the opening answers them with an error (ADR 0025 A5). */
        val PREPARING = NAMES

        private const val MAX_CARDS = ChatTools.MAX_CARDS
        private const val MAX_FOOD_DAYS_BACK = ChatTools.MAX_FOOD_DAYS_BACK
        private const val DAYS_IN_WEEK = 7L
        private const val KCAL_TOLERANCE = 0.05
        private val TIME = Regex("([01]\\d|2[0-3]):[0-5]\\d")
        private const val PREPARED = "Prepared as a card; it waits for the person's tap. Nothing has changed yet: say that you prepared it, never that it is done."

        private fun schema(properties: Map<String, Any?>, required: List<String>): String =
            MiniJson.write(mapOf("type" to "object", "properties" to properties, "required" to required))

        private val NUMBER = mapOf("type" to "number")

        val SPECS: List<ToolSpec> = listOf(
            ToolSpec(
                LOG_JOURNAL,
                "Prepare a card that writes an item in the person's journal (Dagboek) for today or yesterday: sauna, massage, alcohol, a stressful day and so on. " +
                    "It is shown as a card the person taps; nothing is saved by this call. time is optional (HH:mm). " +
                    "An item that is already in the journal of that day with the same time and parts is refused with ALREADY_IN_JOURNAL (read get_journal first for yesterday). " +
                    "parts (body-map ids with their side, as in get_body or get_checkin) only for items with body parts: ${JournalItem.entries.filter { it.bodyParts }.joinToString(", ") { it.name }}.",
                schema(
                    mapOf(
                        "day" to mapOf("type" to "string", "enum" to listOf("today", "yesterday")),
                        "item" to mapOf("type" to "string", "enum" to JournalItem.entries.map { it.name }),
                        "time" to mapOf("type" to "string", "description" to "HH:mm"),
                        "parts" to mapOf("type" to "array", "items" to mapOf("type" to "string")),
                    ),
                    listOf("day", "item"),
                ),
            ),
            ToolSpec(
                SET_WORKOUT_STATUS,
                "Prepare a card that marks a planned session of the week as DONE or SKIPPED (today or earlier only). " +
                    "Give the id from get_week or get_day, or, for a session that has no id (a fixed session when there is no week plan, or a one-off session), its occurrenceId. " +
                    "It is shown as a card the person taps; nothing is changed by this call.",
                schema(
                    mapOf(
                        "workoutId" to mapOf("type" to "integer"), "occurrenceId" to mapOf("type" to "string"),
                        "status" to mapOf("type" to "string", "enum" to listOf("DONE", "SKIPPED")),
                    ),
                    listOf("status"),
                ),
            ),
            ToolSpec(
                EDIT_FOOD,
                "Prepare a card that changes ONE food log entry of the last 31 days (ids from get_food_day): its amount, unit, kcal, macros or meal slot. " +
                    "Only after the person said what is wrong with it. A new kcal replaces all five values (give proteinG, carbsG, fatG and, for a drink with alcohol, alcoholG with it when you know them). " +
                    "The card shows before and after; nothing is changed by this call.",
                schema(
                    mapOf(
                        "entryId" to mapOf("type" to "integer"),
                        "amount" to NUMBER,
                        "unit" to mapOf("type" to "string", "enum" to listOf("g", "ml", "serving")),
                        "kcal" to NUMBER, "proteinG" to NUMBER, "carbsG" to NUMBER, "fatG" to NUMBER, "alcoholG" to ChatTools.ALCOHOL_G,
                        "slot" to mapOf("type" to "string", "enum" to FoodSlot.entries.map { it.name }),
                    ),
                    listOf("entryId"),
                ),
            ),
            ToolSpec(
                DELETE_FOOD,
                "Prepare a card that removes ONE food log entry of the last 31 days (id from get_food_day). Only when the person clearly asks to remove or delete that entry; changing, adjusting or adding something to it is never a reason to remove it. One entry per call, never several at once. " +
                    "It is shown as a card the person taps; nothing is removed by this call.",
                schema(mapOf("entryId" to mapOf("type" to "integer")), listOf("entryId")),
            ),
            ToolSpec(
                REQUEST_WEEK_DRAFT,
                "Prepare a card that asks for a NEW week proposal (current or next week), only when the person asks for a new plan or wants a change that is too big for propose_change. " +
                    "Their accepted plan stays until they accept the new proposal in Week. It is shown as a card the person taps; nothing is started by this call.",
                schema(mapOf("week" to mapOf("type" to "string", "enum" to listOf("current", "next"))), listOf("week")),
            ),
            ToolSpec(
                SET_FEEL,
                "Prepare a card that saves how a workout went: GOOD or HARD only. The person taps to save it.",
                schema(mapOf("doneWorkout" to mapOf("type" to "integer"), "feel" to mapOf("type" to "string", "enum" to listOf("GOOD", "HARD"))), listOf("doneWorkout", "feel")),
            ),
        )
    }
}
