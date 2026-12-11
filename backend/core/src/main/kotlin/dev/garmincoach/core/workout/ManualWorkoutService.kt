package dev.garmincoach.core.workout

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.onboarding.GarminConnectedException
import dev.garmincoach.core.onboarding.GarminMode
import dev.garmincoach.core.planner.Intensity
import dev.garmincoach.core.planner.OccurrenceService
import dev.garmincoach.core.planner.PlanSessions
import dev.garmincoach.core.planner.PlanStatus
import dev.garmincoach.core.planner.PlannedKind
import dev.garmincoach.core.planner.WeekPlannerService
import dev.garmincoach.core.planner.WorkoutStatus
import dev.garmincoach.core.port.GarminModes
import dev.garmincoach.core.port.ManualWorkouts
import dev.garmincoach.core.port.TransactionRunner
import dev.garmincoach.core.port.WeekPlanRepository
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

/** The `field` of a 400 `WORKOUT_INVALID` (ADR 0033 section 9); [wire] is the JSON name. Never the value. */
enum class ManualWorkoutField(val wire: String) {
    DATE("date"), KIND("kind"), MINUTES("minutes"), INTENSITY("intensity"), DISTANCE_KM("distanceKm"), TITLE("title"), PLAN_ITEM("planItem"),
}

class InvalidManualWorkoutException(val field: ManualWorkoutField) : RuntimeException("The workout has a value that is out of range")

/** 404 `MANUAL_WORKOUT_NOT_FOUND`: no such workout, or another user's (ADR 0019 U10). */
class ManualWorkoutNotFoundException : RuntimeException("No such workout")

/** The body of POST and PUT as the client sent it (a JSON value each, null when absent); [ManualWorkoutService] judges every field. */
data class ManualWorkoutInput(
    val date: Any?,
    val kind: Any?,
    val title: Any?,
    val minutes: Any?,
    val intensity: Any?,
    val distanceKm: Any?,
    val planItem: Any?,
)

/** ADR 0033 section 5.5: how a manual workout appears as Garmin activity data (the Verloop and coach rows). */
object ManualKinds {
    /** The Garmin `typeKey` a manual [kind] is counted as (Verloop `weeks[].sports`, the coach's rows). */
    fun typeKey(kind: PlannedKind): String = when (kind) {
        PlannedKind.STRENGTH -> "strength_training"
        PlannedKind.RUN -> "running"
        PlannedKind.BASKETBALL -> "basketball"
        PlannedKind.YOGA -> "yoga"
        PlannedKind.CYCLING -> "cycling"
        PlannedKind.WALK -> "walking"
        PlannedKind.MOBILITY -> "yoga"
        PlannedKind.SWIM -> "lap_swimming"
        PlannedKind.OTHER -> "other"
    }

    /** The kinds that may carry a distance. */
    val WITH_DISTANCE: Set<PlannedKind> = setOf(PlannedKind.RUN, PlannedKind.CYCLING, PlannedKind.WALK, PlannedKind.SWIM)
}

/**
 * ADR 0033 section 5.5 and 9: the person's own workouts. Create and edit close while a Garmin is connected (409 before any field is judged);
 * delete never closes. A workout entered from a plan item ([ManualWorkoutInput.planItem]) sets that item DONE in the SAME transaction through the
 * existing status paths and stores the link; deleting it, or an edit that changes its date (E27), returns a still-DONE item (PLANNED, MOVED when it
 * was moved) and leaves any other state alone.
 * Writes only `manual_workout` and the plan statuses: never an activity, never Garmin. Acts as the user it is given (RLS).
 */
class ManualWorkoutService(
    private val workouts: ManualWorkouts,
    private val modes: GarminModes,
    private val plans: WeekPlanRepository,
    private val planner: WeekPlannerService,
    private val occurrences: OccurrenceService,
    private val transactions: TransactionRunner,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    private fun today(): LocalDate = LocalDate.now(clock.withZone(zone))

    /** The last 365 days, newest first, at most 200 (section 9). */
    fun list(userId: UserId): List<ManualWorkout> = workouts.list(userId, today().minusDays(LIST_DAYS), today(), LIST_LIMIT)

    /** @throws GarminConnectedException @throws InvalidManualWorkoutException */
    fun create(userId: UserId, input: ManualWorkoutInput): ManualWorkout {
        requireNotConnected(userId)
        val draft = validate(input).copy(planItem = optionalPlanItem(input.planItem))
        return transactions.run {
            draft.planItem?.let { markDone(userId, it, draft.date) }
            workouts.insert(userId, draft, clock.instant())
        }
    }

    /**
     * `planItem` of the body is ignored on edit (section 9). ADR 0033 E27: the link means "this item of this date was done by this workout", so
     * an edit that changes the date unlinks in the same transaction and reverts the item exactly as delete does; any other edit keeps the link
     * and leaves the plan alone. @throws GarminConnectedException @throws InvalidManualWorkoutException @throws ManualWorkoutNotFoundException
     */
    fun update(userId: UserId, id: Long, input: ManualWorkoutInput): ManualWorkout {
        requireNotConnected(userId)
        val draft = validate(input)
        return transactions.run {
            val before = workouts.find(userId, id) ?: throw ManualWorkoutNotFoundException()
            val link = before.planItem
            if (link != null && before.date != draft.date) {
                workouts.unlink(userId, id)
                revert(userId, link)
            }
            workouts.update(userId, id, draft, clock.instant()) ?: throw ManualWorkoutNotFoundException()
        }
    }

    /** Always allowed (a key does not stop a person deleting their own entry). @throws ManualWorkoutNotFoundException */
    fun delete(userId: UserId, id: Long) {
        transactions.run {
            val gone = workouts.delete(userId, id) ?: throw ManualWorkoutNotFoundException()
            gone.planItem?.let { revert(userId, it) }
        }
    }

    private fun requireNotConnected(userId: UserId) {
        if (modes.mode(userId) == GarminMode.CONNECTED) throw GarminConnectedException()
    }

    // ------------------------------------------------------------------------------------------------ the plan link

    private fun markDone(userId: UserId, item: Long, date: LocalDate) {
        if (item > 0) {
            val stored = plans.workout(userId, item)
            val ok = stored != null && stored.planStatus == PlanStatus.ACCEPTED && stored.workout.date == date && stored.workout.status.open()
            if (!ok) throw InvalidManualWorkoutException(ManualWorkoutField.PLAN_ITEM)
            planner.setWorkoutStatus(userId, item, WorkoutStatus.DONE)
        } else {
            val occurrence = PlanSessions.occurrenceIdOf(item) ?: throw InvalidManualWorkoutException(ManualWorkoutField.PLAN_ITEM)
            val current = occurrences.find(userId, occurrence)
            if (current == null || current.date != date || !current.status.open()) throw InvalidManualWorkoutException(ManualWorkoutField.PLAN_ITEM)
            occurrences.setStatus(userId, occurrence, WorkoutStatus.DONE)
        }
    }

    /** The item goes back only while it is still DONE; an item the person re-planned or skipped since is theirs. */
    private fun revert(userId: UserId, item: Long) {
        if (item > 0) {
            val stored = plans.workout(userId, item) ?: return
            if (stored.planStatus != PlanStatus.ACCEPTED || stored.workout.status != WorkoutStatus.DONE) return
            plans.setWorkoutStatus(userId, item, if (stored.workout.moved) WorkoutStatus.MOVED else WorkoutStatus.PLANNED)
        } else {
            val occurrence = PlanSessions.occurrenceIdOf(item) ?: return
            val current = occurrences.find(userId, occurrence) ?: return
            if (current.status == WorkoutStatus.DONE) occurrences.setStatus(userId, occurrence, WorkoutStatus.PLANNED)
        }
    }

    private fun WorkoutStatus.open(): Boolean = this == WorkoutStatus.PLANNED || this == WorkoutStatus.MOVED

    // ------------------------------------------------------------------------------------------------ validation

    private fun optionalPlanItem(raw: Any?): Long? {
        if (raw == null) return null
        val n = (raw as? Number)?.takeIf { it.isWhole() }?.toLong()
        if (n == null || n == 0L) throw InvalidManualWorkoutException(ManualWorkoutField.PLAN_ITEM)
        return n
    }

    private fun validate(input: ManualWorkoutInput): ManualWorkoutDraft {
        val date = (input.date as? String)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        if (date == null || date.isAfter(today()) || date.isBefore(today().minusDays(DATE_DAYS))) throw InvalidManualWorkoutException(ManualWorkoutField.DATE)
        val kind = (input.kind as? String)?.let { name -> PlannedKind.entries.firstOrNull { it.name == name } }
            ?: throw InvalidManualWorkoutException(ManualWorkoutField.KIND)
        val minutes = (input.minutes as? Number)?.takeIf { it.isWhole() }?.toLong()?.takeIf { it in MIN_MINUTES..MAX_MINUTES }?.toInt()
            ?: throw InvalidManualWorkoutException(ManualWorkoutField.MINUTES)
        val intensity = (input.intensity as? String)?.let { name -> FEELS.firstOrNull { it.name == name } }
            ?: throw InvalidManualWorkoutException(ManualWorkoutField.INTENSITY)
        return ManualWorkoutDraft(date, kind, title(input.title), minutes, intensity, distance(input.distanceKm, kind), planItem = null)
    }

    private fun distance(raw: Any?, kind: PlannedKind): Double? {
        if (raw == null) return null
        val km = (raw as? Number)?.toDouble() ?: throw InvalidManualWorkoutException(ManualWorkoutField.DISTANCE_KM)
        if (!km.isFinite() || km < MIN_KM || km > MAX_KM || kind !in ManualKinds.WITH_DISTANCE) throw InvalidManualWorkoutException(ManualWorkoutField.DISTANCE_KM)
        return Math.round(km * HUNDRED) / HUNDRED
    }

    private fun title(raw: Any?): String? {
        if (raw == null) return null
        val text = (raw as? String)?.trim() ?: throw InvalidManualWorkoutException(ManualWorkoutField.TITLE)
        if (text.isEmpty()) return null
        val bad = text.codePointCount(0, text.length) > MAX_TITLE ||
            text.codePoints().anyMatch { Character.isISOControl(it) || it == LINE_SEPARATOR || it == PARAGRAPH_SEPARATOR }
        if (bad) throw InvalidManualWorkoutException(ManualWorkoutField.TITLE)
        return text
    }

    /** True for an integral JSON number (an integer type, or a decimal without a fraction such as 35.0). */
    private fun Number.isWhole(): Boolean = when (this) {
        is Int, is Long, is Short, is Byte -> true
        else -> toDouble().let { it.isFinite() && it == Math.rint(it) && Math.abs(it) < MAX_SAFE }
    }

    companion object {
        const val LIST_DAYS = 365L
        const val LIST_LIMIT = 200
        const val DATE_DAYS = 31L
        const val MIN_MINUTES = 1L
        const val MAX_MINUTES = 600L
        const val MIN_KM = 0.1
        const val MAX_KM = 300.0
        const val MAX_TITLE = 60
        private val FEELS = listOf(Intensity.EASY, Intensity.NORMAL, Intensity.HARD)
        private const val HUNDRED = 100.0
        private const val MAX_SAFE = 9.0e15
        private const val LINE_SEPARATOR = 0x2028
        private const val PARAGRAPH_SEPARATOR = 0x2029
    }
}
