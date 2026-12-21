package dev.opencoach.core.coach

import dev.opencoach.core.body.BodyAnswer
import dev.opencoach.core.body.BodyKind
import dev.opencoach.core.model.BodyPart
import dev.opencoach.core.body.BodySeverity
import dev.opencoach.core.builder.StepDiff
import dev.opencoach.core.builder.WorkoutJson
import dev.opencoach.core.builder.WorkoutKind
import dev.opencoach.core.builder.WorkoutStep
import dev.opencoach.core.food.EstimatedItem
import dev.opencoach.core.food.FoodEntry
import dev.opencoach.core.food.FoodSlot
import dev.opencoach.core.food.MicroBounds
import dev.opencoach.core.food.Nova
import dev.opencoach.core.food.NovaSource
import dev.opencoach.core.food.Portion
import dev.opencoach.core.food.PortionSize
import dev.opencoach.core.journal.JournalItem
import dev.opencoach.core.planner.WorkoutStatus
import dev.opencoach.core.food.FoodUnit
import dev.opencoach.core.json.MiniJson
import dev.opencoach.core.notify.Feel
import dev.opencoach.core.planner.Intensity
import dev.opencoach.core.planner.PlannedKind
import dev.opencoach.core.port.MealSlot
import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/** The kinds of coach action cards (ADR 0025 section 2, phase 1; five are ADR 0026 section 3, the last two ADR 0025 A10). */
enum class ActionKind {
    FOOD_LOG, PROFILE, FIXED_MEAL, FOCUS, WORKOUT_NEW, WORKOUT_CHANGE, WORKOUT_SCHEDULE, FOCUS_CLOSE, CHECKIN, BODY_SPOT,

    /** ADR 0025 A11. */
    JOURNAL, WORKOUT_STATUS, FOOD_EDIT, FOOD_DELETE, WEEK_DRAFT,

    /** ADR 0025 A24. */
    FEEL,
}

enum class ActionStatus { OPEN, DONE, DISMISSED, FAILED }

/** One field the model wants to change; [value] is what the model sent (text, number, boolean, list), applied by `ProfileFields`. */
data class ProfileChange(val field: String, val value: Any?)

/** What a tap executes. Stored as JSON in `coach_action.payload` through [ActionPayloads]. */
sealed interface ActionPayload {
    val kind: ActionKind
}

/** `log_food`: [items] passed S1 when the card was made; [dropped] counts the ones that did not. */
data class FoodLogPayload(val date: LocalDate, val slot: FoodSlot, val items: List<EstimatedItem>, val dropped: Int) : ActionPayload {
    override val kind get() = ActionKind.FOOD_LOG
}

/** All profile fields one turn changed (ADR 0025 section 2: one card per turn). */
data class ProfilePayload(val changes: List<ProfileChange>) : ActionPayload {
    override val kind get() = ActionKind.PROFILE
}

/**
 * `set_fixed_meal` (ADR 0025 A9): the fixed meal the tap adds, or puts in the place of the one of the same slot with overlapping
 * weekdays. [items] passed S1 when the card was made.
 */
data class FixedMealPayload(
    val slot: MealSlot,
    val name: String,
    val weekdays: List<DayOfWeek>,
    val items: List<EstimatedItem>,
    /** ADR 0041 V18: the day whose logged items of this meal get their micros with the same tap; null = none to fill in (also a card stored before it existed). */
    val fillDate: LocalDate? = null,
) : ActionPayload {
    override val kind get() = ActionKind.FIXED_MEAL
}

/** `set_focus` (ADR 0026 section 3): what the tap stores; [reviewOn] was worked out when the card was made. */
data class FocusPayload(val topic: String, val conclusion: String, val reviewOn: LocalDate) : ActionPayload {
    override val kind get() = ActionKind.FOCUS
}

/**
 * `propose_workout`: the workout the tap stores. [withTurnFocus]: the turn also made a FOCUS card and [focusId] is not known yet;
 * the tap links the workout to the focus that card made, when it was tapped before.
 */
data class WorkoutNewPayload(
    val name: String,
    val workoutKind: WorkoutKind,
    val minutes: Int,
    val steps: List<WorkoutStep>,
    val focusId: Long?,
    val withTurnFocus: Boolean,
    /** ADR 0025 A15: when set, the tap also puts the new workout in the week at this date and time (a one-off session). */
    val schedule: OneOffSchedule? = null,
) : ActionPayload {
    override val kind get() = ActionKind.WORKOUT_NEW
}

/** `change_workout`: [name] is the workout's name now (for the title); [newName], [minutes] and [steps] are what the tap replaces; [diff] what the card lists. */
data class WorkoutChangePayload(
    val workoutId: Long,
    val name: String,
    val newName: String?,
    val minutes: Int?,
    val steps: List<WorkoutStep>?,
    val diff: StepDiff,
) : ActionPayload {
    override val kind get() = ActionKind.WORKOUT_CHANGE
}

/** `schedule_workout`: the fixed sessions the tap sets (one per weekday); [name], [minutes] and [plannedKind] are the workout's now. */
data class WorkoutSchedulePayload(
    val workoutId: Long,
    val name: String,
    val weekdays: List<DayOfWeek>,
    val start: LocalTime,
    val intensity: Intensity,
    val minutes: Int,
    val plannedKind: PlannedKind,
) : ActionPayload {
    override val kind get() = ActionKind.WORKOUT_SCHEDULE
}

/** `close_focus`: [topic] is the focus's now (for the title). */
data class FocusClosePayload(val focusId: Long, val topic: String, val outcome: String) : ActionPayload {
    override val kind get() = ActionKind.FOCUS_CLOSE
}

/** One answer of a CHECKIN card: the follow-up of [part] (a catalogue part with its side) gets [answer]. */
data class CheckinSpotAnswer(val part: BodyPart, val answer: BodyAnswer)

/** `fill_checkin` (ADR 0025 A10): today's energy (1..5) and/or the answers to open follow-ups; at least one of them. */
data class CheckinPayload(val energy: Int?, val spots: List<CheckinSpotAnswer>) : ActionPayload {
    override val kind get() = ActionKind.CHECKIN
}

/**
 * `log_spot` (ADR 0025 A10.5): the rating the tap writes for [part] today, as `PUT /api/body/today/{part}` does (no note: the body log has no place for it).
 */
data class BodySpotPayload(val part: BodyPart, val spotKind: BodyKind, val severity: BodySeverity) : ActionPayload {
    override val kind get() = ActionKind.BODY_SPOT
}

/**
 * `log_journal` (ADR 0025 A11): the entry the tap writes on [date] (today or yesterday when the card was made; the tap turns it into
 * the Dagboek's `today`/`yesterday` and is FAILED when the day has moved on meanwhile). [parts] in body-map order, only for items with body parts.
 */
data class JournalPayload(val date: LocalDate, val item: JournalItem, val time: LocalTime?, val parts: List<BodyPart>) : ActionPayload {
    override val kind get() = ActionKind.JOURNAL
}

/** A date (today to the Sunday of this week) and start time of a one-off session (ADR 0025 A15). */
data class OneOffSchedule(val date: LocalDate, val time: LocalTime)

/** `set_workout_status` (ADR 0025 A11): [status] is DONE or SKIPPED; [title] and [date] are the workout's when the card was made. */
data class WorkoutStatusPayload(
    /** The plan row; null when the card is for an [occurrenceId]. */
    val workoutId: Long?,
    val title: String,
    val date: LocalDate,
    val status: WorkoutStatus,
    /** ADR 0025 A15, A17 g: set for a session that is not a plan row (`fx:<date>:<HH:mm>`, `ov:<id>`); [workoutId] is null then. */
    val occurrenceId: String? = null,
) : ActionPayload {
    override val kind get() = ActionKind.WORKOUT_STATUS
}

/** A food entry as the card saw it: what a tap compares with the entry as it is then (a changed entry is not edited or deleted blindly). */
data class FoodSnapshot(
    val date: LocalDate,
    val slot: FoodSlot,
    val name: String,
    val amount: Double,
    val unit: FoodUnit,
    val kcal: Double?,
    val proteinG: Double?,
    val carbsG: Double?,
    val fatG: Double?,
    /** ADR 0022 F27: part of the card's "Wordt", so a tap stores exactly it; a card stored before V40 reads back with null. */
    val alcoholG: Double? = null,
) {
    companion object {
        fun of(e: FoodEntry) = FoodSnapshot(e.date, e.slot, e.name, e.amount, e.unit, e.kcal, e.proteinG, e.carbsG, e.fatG, e.alcoholG)
    }
}

/** The fields of `edit_food` the model gave (the entry PATCH: null = unchanged). */
data class FoodPatch(
    val amount: Double?,
    val unit: FoodUnit?,
    val kcal: Double?,
    val proteinG: Double?,
    val carbsG: Double?,
    val fatG: Double?,
    val slot: FoodSlot?,
    val alcoholG: Double? = null,
)

/** `edit_food` (ADR 0025 A11): [before] is the entry when the card was made, [after] what the PATCH would make of it then. */
data class FoodEditPayload(val entryId: Long, val before: FoodSnapshot, val patch: FoodPatch, val after: FoodSnapshot) : ActionPayload {
    override val kind get() = ActionKind.FOOD_EDIT
}

/** `delete_food` (ADR 0025 A11): one entry, as it was when the card was made. */
data class FoodDeletePayload(val entryId: Long, val before: FoodSnapshot) : ActionPayload {
    override val kind get() = ActionKind.FOOD_DELETE
}

/** `request_week_draft` (ADR 0025 A11): the week (its Monday) a new draft is asked for. */
data class WeekDraftPayload(val weekStart: LocalDate) : ActionPayload {
    override val kind get() = ActionKind.WEEK_DRAFT
}

/**
 * `set_feel` (ADR 0025 A24): the label the tap stores for the Garmin activity [activityId]; [date] (its local date) and [typeKey] are the
 * activity's when the card was made, for the title. There is no note: the card holds the label only (ADR 0021 R42.3).
 */
data class FeelPayload(val activityId: Long, val feel: Feel, val date: LocalDate, val typeKey: String?) : ActionPayload {
    override val kind get() = ActionKind.FEEL
}

/** One `coach_action` row. */
data class CoachAction(
    val id: Long,
    val messageId: Long,
    val status: ActionStatus,
    val payload: ActionPayload,
    val createdAt: Instant,
    val decidedAt: Instant?,
    val errorCode: String?,
) {
    val kind: ActionKind get() = payload.kind
}

/** JSON form of the payloads, so that the adapter only stores text. */
object ActionPayloads {
    fun toJson(payload: ActionPayload): String = MiniJson.write(
        when (payload) {
            is FoodLogPayload -> linkedMapOf(
                "date" to payload.date.toString(),
                "slot" to payload.slot.name,
                "dropped" to payload.dropped,
                "items" to payload.items.map(::itemMap),
            )
            is FixedMealPayload -> linkedMapOf<String, Any?>(
                "slot" to payload.slot.name,
                "name" to payload.name,
                "weekdays" to payload.weekdays.map { it.name },
                "items" to payload.items.map(::itemMap),
            ).also { m -> payload.fillDate?.let { m["fillDate"] = it.toString() } }
            is ProfilePayload -> linkedMapOf("changes" to payload.changes.map { linkedMapOf("field" to it.field, "value" to it.value) })
            is FocusPayload -> linkedMapOf("topic" to payload.topic, "conclusion" to payload.conclusion, "reviewOn" to payload.reviewOn.toString())
            is WorkoutNewPayload -> linkedMapOf(
                "name" to payload.name, "kind" to payload.workoutKind.name, "minutes" to payload.minutes, "steps" to payload.steps.map(WorkoutJson::toMap),
                "focusId" to payload.focusId, "withTurnFocus" to payload.withTurnFocus,
            ).also { m -> payload.schedule?.let { m["schedule"] = linkedMapOf("date" to it.date.toString(), "time" to it.time.toString()) } }
            is WorkoutChangePayload -> linkedMapOf(
                "workoutId" to payload.workoutId, "name" to payload.name, "newName" to payload.newName, "minutes" to payload.minutes,
                "steps" to payload.steps?.map(WorkoutJson::toMap),
                "added" to payload.diff.added.map(WorkoutJson::toMap), "removed" to payload.diff.removed, "changed" to payload.diff.changed.map(WorkoutJson::toMap),
                "restChanged" to payload.diff.restChanged.map(WorkoutJson::toMap), "reordered" to payload.diff.reordered,
            )
            is WorkoutSchedulePayload -> linkedMapOf(
                "workoutId" to payload.workoutId, "name" to payload.name, "weekdays" to payload.weekdays.map { it.name }, "start" to payload.start.toString(),
                "intensity" to payload.intensity.name, "minutes" to payload.minutes, "plannedKind" to payload.plannedKind.name,
            )
            is FocusClosePayload -> linkedMapOf("focusId" to payload.focusId, "topic" to payload.topic, "outcome" to payload.outcome)
            is CheckinPayload -> linkedMapOf(
                "energy" to payload.energy,
                "spots" to payload.spots.map { linkedMapOf("part" to it.part.id, "answer" to it.answer.name) },
            )
            is BodySpotPayload -> linkedMapOf(
                "part" to payload.part.id, "kind" to payload.spotKind.name, "severity" to payload.severity.name,
            )
            is JournalPayload -> linkedMapOf(
                "date" to payload.date.toString(), "item" to payload.item.name, "time" to payload.time?.toString(), "parts" to payload.parts.map { it.id },
            )
            is WorkoutStatusPayload -> linkedMapOf<String, Any?>(
                "title" to payload.title, "date" to payload.date.toString(), "status" to payload.status.name,
            ).also { m ->
                payload.workoutId?.let { m["workoutId"] = it }
                payload.occurrenceId?.let { m["occurrenceId"] = it }
            }
            is FoodEditPayload -> linkedMapOf(
                "entryId" to payload.entryId, "before" to snapshotMap(payload.before), "after" to snapshotMap(payload.after),
                "patch" to linkedMapOf(
                    "amount" to payload.patch.amount, "unit" to payload.patch.unit?.wire, "kcal" to payload.patch.kcal, "proteinG" to payload.patch.proteinG,
                    "carbsG" to payload.patch.carbsG, "fatG" to payload.patch.fatG, "slot" to payload.patch.slot?.name, "alcoholG" to payload.patch.alcoholG,
                ),
            )
            is FoodDeletePayload -> linkedMapOf("entryId" to payload.entryId, "before" to snapshotMap(payload.before))
            is WeekDraftPayload -> linkedMapOf("weekStart" to payload.weekStart.toString())
            is FeelPayload -> linkedMapOf("activityId" to payload.activityId, "feel" to payload.feel.name, "date" to payload.date.toString(), "typeKey" to payload.typeKey)
        },
    )

    private fun snapshotMap(s: FoodSnapshot) = linkedMapOf(
        "date" to s.date.toString(), "slot" to s.slot.name, "name" to s.name, "amount" to s.amount, "unit" to s.unit.wire,
        "kcal" to s.kcal, "proteinG" to s.proteinG, "carbsG" to s.carbsG, "fatG" to s.fatG, "alcoholG" to s.alcoholG,
    )

    private fun snapshot(m: Any?): FoodSnapshot {
        val root = m as? Map<*, *> ?: throw IllegalArgumentException("snapshot")
        fun number(key: String) = (root[key] as? BigDecimal)?.toDouble()
        return FoodSnapshot(
            LocalDate.parse(root["date"] as? String ?: throw IllegalArgumentException("date")),
            FoodSlot.valueOf(root["slot"] as? String ?: throw IllegalArgumentException("slot")),
            root["name"] as? String ?: throw IllegalArgumentException("name"),
            number("amount") ?: throw IllegalArgumentException("amount"),
            (root["unit"] as? String)?.let(FoodUnit::ofWire) ?: throw IllegalArgumentException("unit"),
            number("kcal"), number("proteinG"), number("carbsG"), number("fatG"), number("alcoholG"),
        )
    }

    private fun itemMap(it: EstimatedItem): Map<String, Any?> {
        val map = linkedMapOf<String, Any?>(
            "name" to it.name, "amount" to it.amount, "unit" to it.unit.wire, "kcal" to it.kcal,
            "proteinG" to it.proteinG, "carbsG" to it.carbsG, "fatG" to it.fatG, "alcoholG" to it.alcoholG,
        )
        // ADR 0030: only an item that counts a portion carries the two keys (a card stored before V33 reads back without them).
        val portion = it.portion
        val count = it.count
        if (portion != null && count != null) {
            map["portion"] = linkedMapOf("name" to portion.name, "grams" to portion.grams, "ml" to portion.ml)
            map["count"] = count
        }
        // ADR 0041: the card carries the micros (wire ids, known values only); a card without them reads back without them.
        it.micros?.let { micros -> map["micros"] = micros.wire() }
        // ADR 0042: the card carries the NOVA group and its source; a card without it reads back without it.
        it.nova?.let { nova -> map["nova"] = linkedMapOf("group" to nova.group, "source" to nova.source.name) }
        return map
    }

    /** @throws IllegalArgumentException when the JSON is not a payload of [kind]. */
    fun fromJson(kind: ActionKind, json: String): ActionPayload {
        val root = MiniJson.parse(json) as? Map<*, *> ?: throw IllegalArgumentException("payload")
        return when (kind) {
            ActionKind.FOOD_LOG -> FoodLogPayload(
                LocalDate.parse(root["date"] as? String ?: throw IllegalArgumentException("date")),
                FoodSlot.valueOf(root["slot"] as? String ?: throw IllegalArgumentException("slot")),
                (root["items"] as? List<*> ?: throw IllegalArgumentException("items")).map { item(it as? Map<*, *> ?: throw IllegalArgumentException("item")) },
                (root["dropped"] as? BigDecimal)?.toInt() ?: 0,
            )
            ActionKind.FIXED_MEAL -> FixedMealPayload(
                MealSlot.valueOf(root["slot"] as? String ?: throw IllegalArgumentException("slot")),
                root["name"] as? String ?: throw IllegalArgumentException("name"),
                (root["weekdays"] as? List<*> ?: throw IllegalArgumentException("weekdays")).map { DayOfWeek.valueOf(it as? String ?: throw IllegalArgumentException("weekday")) },
                (root["items"] as? List<*> ?: throw IllegalArgumentException("items")).map { item(it as? Map<*, *> ?: throw IllegalArgumentException("item")) },
                (root["fillDate"] as? String)?.let(LocalDate::parse),
            )
            ActionKind.PROFILE -> ProfilePayload(
                (root["changes"] as? List<*> ?: throw IllegalArgumentException("changes")).map {
                    val m = it as? Map<*, *> ?: throw IllegalArgumentException("change")
                    ProfileChange(m["field"] as? String ?: throw IllegalArgumentException("field"), m["value"])
                },
            )
            ActionKind.FOCUS -> FocusPayload(
                root["topic"] as? String ?: throw IllegalArgumentException("topic"),
                root["conclusion"] as? String ?: throw IllegalArgumentException("conclusion"),
                LocalDate.parse(root["reviewOn"] as? String ?: throw IllegalArgumentException("reviewOn")),
            )
            ActionKind.WORKOUT_NEW -> WorkoutNewPayload(
                root["name"] as? String ?: throw IllegalArgumentException("name"),
                WorkoutKind.valueOf(root["kind"] as? String ?: throw IllegalArgumentException("kind")),
                long(root, "minutes").toInt(),
                WorkoutJson.stepsFrom(root["steps"] as? List<*> ?: throw IllegalArgumentException("steps")),
                (root["focusId"] as? BigDecimal)?.toLong(),
                root["withTurnFocus"] as? Boolean ?: false,
                (root["schedule"] as? Map<*, *>)?.let {
                    OneOffSchedule(
                        LocalDate.parse(it["date"] as? String ?: throw IllegalArgumentException("schedule.date")),
                        LocalTime.parse(it["time"] as? String ?: throw IllegalArgumentException("schedule.time")),
                    )
                },
            )
            ActionKind.WORKOUT_CHANGE -> WorkoutChangePayload(
                long(root, "workoutId"),
                root["name"] as? String ?: throw IllegalArgumentException("name"),
                root["newName"] as? String,
                (root["minutes"] as? BigDecimal)?.toInt(),
                (root["steps"] as? List<*>)?.let(WorkoutJson::stepsFrom),
                StepDiff(
                    WorkoutJson.stepsFrom(root["added"] as? List<*> ?: emptyList<Any?>()),
                    (root["removed"] as? List<*> ?: emptyList<Any?>()).map { it as? String ?: throw IllegalArgumentException("removed") },
                    WorkoutJson.stepsFrom(root["changed"] as? List<*> ?: emptyList<Any?>()),
                    WorkoutJson.stepsFrom(root["restChanged"] as? List<*> ?: emptyList<Any?>()),
                    root["reordered"] as? Boolean ?: false,
                ),
            )
            ActionKind.WORKOUT_SCHEDULE -> WorkoutSchedulePayload(
                long(root, "workoutId"),
                root["name"] as? String ?: throw IllegalArgumentException("name"),
                (root["weekdays"] as? List<*> ?: throw IllegalArgumentException("weekdays")).map { DayOfWeek.valueOf(it as? String ?: throw IllegalArgumentException("weekday")) },
                LocalTime.parse(root["start"] as? String ?: throw IllegalArgumentException("start")),
                Intensity.valueOf(root["intensity"] as? String ?: throw IllegalArgumentException("intensity")),
                long(root, "minutes").toInt(),
                PlannedKind.valueOf(root["plannedKind"] as? String ?: throw IllegalArgumentException("plannedKind")),
            )
            ActionKind.FOCUS_CLOSE -> FocusClosePayload(
                long(root, "focusId"),
                root["topic"] as? String ?: throw IllegalArgumentException("topic"),
                root["outcome"] as? String ?: throw IllegalArgumentException("outcome"),
            )
            ActionKind.CHECKIN -> CheckinPayload(
                (root["energy"] as? BigDecimal)?.toInt(),
                (root["spots"] as? List<*> ?: throw IllegalArgumentException("spots")).map {
                    val m = it as? Map<*, *> ?: throw IllegalArgumentException("spot")
                    CheckinSpotAnswer(part(m["part"]), BodyAnswer.valueOf(m["answer"] as? String ?: throw IllegalArgumentException("answer")))
                },
            )
            ActionKind.BODY_SPOT -> BodySpotPayload(
                part(root["part"]),
                BodyKind.valueOf(root["kind"] as? String ?: throw IllegalArgumentException("kind")),
                BodySeverity.valueOf(root["severity"] as? String ?: throw IllegalArgumentException("severity")),
            )
            ActionKind.JOURNAL -> JournalPayload(
                LocalDate.parse(root["date"] as? String ?: throw IllegalArgumentException("date")),
                JournalItem.valueOf(root["item"] as? String ?: throw IllegalArgumentException("item")),
                (root["time"] as? String)?.let(LocalTime::parse),
                (root["parts"] as? List<*> ?: throw IllegalArgumentException("parts")).map { part(it) },
            )
            ActionKind.WORKOUT_STATUS -> WorkoutStatusPayload(
                if (root["workoutId"] == null) null else long(root, "workoutId"),
                root["title"] as? String ?: throw IllegalArgumentException("title"),
                LocalDate.parse(root["date"] as? String ?: throw IllegalArgumentException("date")),
                WorkoutStatus.valueOf(root["status"] as? String ?: throw IllegalArgumentException("status")),
                root["occurrenceId"] as? String,
            )
            ActionKind.FOOD_EDIT -> {
                val patch = root["patch"] as? Map<*, *> ?: throw IllegalArgumentException("patch")
                fun number(key: String) = (patch[key] as? BigDecimal)?.toDouble()
                FoodEditPayload(
                    long(root, "entryId"), snapshot(root["before"]),
                    FoodPatch(
                        number("amount"), (patch["unit"] as? String)?.let(FoodUnit::ofWire), number("kcal"), number("proteinG"), number("carbsG"), number("fatG"),
                        (patch["slot"] as? String)?.let(FoodSlot::valueOf), number("alcoholG"),
                    ),
                    snapshot(root["after"]),
                )
            }
            ActionKind.FOOD_DELETE -> FoodDeletePayload(long(root, "entryId"), snapshot(root["before"]))
            ActionKind.WEEK_DRAFT -> WeekDraftPayload(LocalDate.parse(root["weekStart"] as? String ?: throw IllegalArgumentException("weekStart")))
            ActionKind.FEEL -> FeelPayload(
                long(root, "activityId"),
                Feel.valueOf(root["feel"] as? String ?: throw IllegalArgumentException("feel")),
                LocalDate.parse(root["date"] as? String ?: throw IllegalArgumentException("date")),
                root["typeKey"] as? String,
            )
        }
    }

    private fun part(id: Any?): BodyPart = BodyPart.fromId(id as? String ?: throw IllegalArgumentException("part")) ?: throw IllegalArgumentException("part")

    private fun long(root: Map<*, *>, key: String): Long = (root[key] as? BigDecimal)?.toLong() ?: throw IllegalArgumentException(key)

    private fun item(m: Map<*, *>): EstimatedItem {
        fun number(key: String) = (m[key] as? BigDecimal)?.toDouble()
        val portion = (m["portion"] as? Map<*, *>)?.let { p ->
            val grams = (p["grams"] as? BigDecimal)?.toDouble()
            val ml = (p["ml"] as? BigDecimal)?.toDouble()
            (p["name"] as? String)?.takeIf { Portion.parse(it) != null }?.let { PortionSize.orNull(it, grams, ml) }
        }
        return EstimatedItem(
            m["name"] as? String ?: throw IllegalArgumentException("name"),
            number("amount") ?: throw IllegalArgumentException("amount"),
            (m["unit"] as? String)?.let(FoodUnit::ofWire) ?: throw IllegalArgumentException("unit"),
            number("kcal") ?: throw IllegalArgumentException("kcal"),
            number("proteinG"), number("carbsG"), number("fatG"),
            portion = portion, alcoholG = number("alcoholG"), count = if (portion != null) number("count") else null,
            micros = (m["micros"] as? Map<*, *>)?.let { raw -> MicroBounds.clean(raw.entries.mapNotNull { (k, v) -> (k as? String)?.let { it to v } }) },
            nova = (m["nova"] as? Map<*, *>)?.let { n -> (n["source"] as? String)?.let { s -> NovaSource.entries.firstOrNull { it.name == s } }?.let { s -> Nova.of(n["group"], s) } },
        )
    }
}
