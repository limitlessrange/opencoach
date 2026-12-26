package dev.opencoach.core.planner

import dev.opencoach.core.chat.ActivityDay
import dev.opencoach.core.chat.CheckinQuestions
import dev.opencoach.core.chat.CoachReads
import dev.opencoach.core.coach.ActionPayload
import dev.opencoach.core.coach.ActionStatus
import dev.opencoach.core.coach.CoachAction
import dev.opencoach.core.coach.port.CoachActionRepository
import dev.opencoach.core.model.UserId
import java.time.Instant
import java.time.LocalDate

/** In-memory [CoachActionRepository]; a card is only visible to the user it was written for. */
class FakeCoachActions : CoachActionRepository {
    val rows = mutableListOf<Pair<UserId, CoachAction>>()
    private var next = 1L

    fun insert(userId: UserId, messageId: Long, payload: ActionPayload, now: Instant): CoachAction =
        CoachAction(next++, messageId, ActionStatus.OPEN, payload, now, null, null).also { rows += userId to it }

    fun of(userId: UserId) = rows.filter { it.first == userId }.map { it.second }

    override fun forMessages(userId: UserId, messageIds: Collection<Long>): Map<Long, List<CoachAction>> =
        of(userId).filter { it.messageId in messageIds }.groupBy { it.messageId }

    override fun lock(userId: UserId, id: Long): CoachAction? = of(userId).firstOrNull { it.id == id }

    override fun decide(userId: UserId, id: Long, status: ActionStatus, errorCode: String?, now: Instant) {
        val i = rows.indexOfFirst { it.first == userId && it.second.id == id }
        rows[i] = userId to rows[i].second.copy(status = status, errorCode = errorCode, decidedAt = now)
    }
}

/** A [CoachReads] that records its calls and answers from [days], so tests can see the bounds ChatTools enforces. */
class FakeReads : CoachReads {
    val calls = mutableListOf<String>()
    val ownedActivities = mutableSetOf<Pair<UserId, Long>>()
    var activityRows: (LocalDate, LocalDate) -> List<Map<String, Any?>> = { _, _ -> emptyList() }

    override fun foodDay(userId: UserId, date: LocalDate): Map<String, Any?> {
        calls += "foodDay:$userId:$date"
        return mapOf("date" to date.toString(), "entries" to foodRows[date].orEmpty())
    }

    /** The entries `get_food_day` lists per date (name, slot, kcal as the real read shows them); none by default. */
    val foodRows = mutableMapOf<LocalDate, List<Map<String, Any?>>>()

    /** The journal `items` per date, as the real read shows them (`item`); none by default. */
    val journalRows = mutableMapOf<LocalDate, List<Map<String, Any?>>>()

    override fun checkin(userId: UserId, date: LocalDate): Map<String, Any?> {
        calls += "checkin:$userId:$date"
        return mapOf("date" to date.toString(), "open" to true)
    }

    /** What today's check-in still asks (ADR 0025 A10); nothing by default. */
    var questions: CheckinQuestions = CheckinQuestions(false, emptyList(), emptyList())

    override fun checkinQuestions(userId: UserId): CheckinQuestions {
        calls += "checkinQuestions:$userId"
        return questions
    }

    override fun status(userId: UserId): Map<String, Any?> {
        calls += "status:$userId"
        return mapOf("night" to "IN")
    }

    override fun activities(userId: UserId, from: LocalDate, to: LocalDate): List<Map<String, Any?>> {
        calls += "activities:$userId:$from:$to"
        return activityRows(from, to)
    }

    override fun journal(userId: UserId, from: LocalDate, to: LocalDate): List<Map<String, Any?>> {
        calls += "journal:$userId:$from:$to"
        return journalRows.filterKeys { it >= from && it <= to }.toSortedMap().map { (date, items) -> mapOf("date" to date.toString(), "items" to items, "moments" to emptyList<Any>()) }
    }

    override fun body(userId: UserId, signals: PlannerSignals): Map<String, Any?> {
        calls += "body:$userId"
        return mapOf("spots" to emptyList<Any>())
    }

    override fun ownsActivity(userId: UserId, activityId: Long) = (userId to activityId) in ownedActivities

    /** The Garmin activities the person owns with their local date and type key (ADR 0025 A24), by user and id; none by default. */
    val activityDays = mutableMapOf<Pair<UserId, Long>, ActivityDay>()

    override fun activityDay(userId: UserId, activityId: Long): ActivityDay? = activityDays[userId to activityId]

    /** The days on which something logged of a fixed meal could get its micros (ADR 0041 V18); none by default. */
    val fillable = mutableSetOf<Pair<UserId, LocalDate>>()

    override fun canFillMicros(userId: UserId, date: LocalDate, slot: dev.opencoach.core.plan.MealSlot, items: List<dev.opencoach.core.food.EstimatedItem>) =
        (userId to date) in fillable && items.any { it.micros != null }

    /** The food entries the person owns (ADR 0025 A11), by user and id. */
    val foodEntries = mutableMapOf<Pair<UserId, Long>, dev.opencoach.core.food.FoodEntry>()

    override fun foodEntry(userId: UserId, id: Long): dev.opencoach.core.food.FoodEntry? = foodEntries[userId to id]

    /** Answers with the entry as the patch would leave an ESTIMATE entry (no S1 here: the real one is tested with the service). */
    override fun previewFoodEdit(userId: UserId, id: Long, command: dev.opencoach.core.food.EntryCommand): dev.opencoach.core.food.FoodEntry {
        val e = foodEntries[userId to id] ?: throw dev.opencoach.core.food.FoodEntryNotFoundException()
        // S1 in miniature (the real one is tested with the food service): an absurd kcal is refused.
        if ((command.kcal ?: 0.0) > 9000.0) throw dev.opencoach.core.food.InvalidNutritionException(dev.opencoach.core.food.NutritionField.KCAL)
        // Like the food service: a recipe, planned or product entry computes its nutrition and ignores kcal and macros from the patch.
        val computed = e.source == dev.opencoach.core.food.FoodSource.MEALIE || e.source == dev.opencoach.core.food.FoodSource.PLANNED || e.source == dev.opencoach.core.food.FoodSource.OFF
        val kcal = if (computed) null else command.kcal
        return e.copy(
            slot = command.slot ?: e.slot, amount = command.amount ?: e.amount, unit = command.unit ?: e.unit, kcal = kcal ?: e.kcal,
            proteinG = if (kcal != null) command.proteinG else e.proteinG, carbsG = if (kcal != null) command.carbsG else e.carbsG, fatG = if (kcal != null) command.fatG else e.fatG,
        )
    }
}
