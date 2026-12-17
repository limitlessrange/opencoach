package dev.opencoach.core.coach

import dev.opencoach.core.food.EstimatedItem
import dev.opencoach.core.food.FoodUnit
import dev.opencoach.core.planner.CoachProfile
import dev.opencoach.core.planner.FixedSession
import dev.opencoach.core.planner.ProfileFields
import dev.opencoach.core.planner.Words
import dev.opencoach.core.weight.WeightDirection
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** One card of ADR 0025 section 5, texts already in the profile's language. [doneText] is null while the card is OPEN. */
data class ActionCard(
    val id: Long,
    val kind: String,
    val status: String,
    val title: String,
    val lines: List<String>,
    val confirmLabel: String,
    val dismissLabel: String,
    val doneText: String?,
    val refresh: List<String>,
)

/** A navigation button of a reply (ADR 0025 section 3). */
data class LinkView(val route: String, val label: String)

/** What a message carries besides its text (empty for a message without cards and links). */
data class MessageExtras(val actions: List<ActionCard> = emptyList(), val links: List<LinkView> = emptyList())

/**
 * Renders the cards and links of ADR 0025 from the stored rows, at read time, with the words of [CoachActionWords]
 * (section 6). Numbers use the language's format (NL decimal comma).
 */
object ActionCards {
    /** The `error_code` of a DONE CHECKIN card whose lines were all answered meanwhile (ADR 0025 A10.6): the card says nothing changed. */
    const val NOTHING_NEW = "NOTHING_NEW"

    private val NOTHING_NEW_KINDS = setOf(ActionKind.CHECKIN, ActionKind.JOURNAL, ActionKind.WORKOUT_STATUS, ActionKind.FEEL)

    fun render(action: CoachAction, language: String, today: LocalDate): ActionCard {
        val lang = if (language == "en") "en" else "nl"
        val (title, lines, confirm, done, refresh) = when (val p = action.payload) {
            is FoodLogPayload -> food(p, lang, today)
            is ProfilePayload -> profile(p, lang)
            is FixedMealPayload -> fixedMeal(p, lang, today)
            is FocusPayload -> BuilderCards.focus(p, lang, today)
            is WorkoutNewPayload -> BuilderCards.workoutNew(p, lang, today)
            is WorkoutChangePayload -> BuilderCards.workoutChange(p, lang)
            is WorkoutSchedulePayload -> BuilderCards.workoutSchedule(p, lang)
            is FocusClosePayload -> BuilderCards.focusClose(p, lang)
            is CheckinPayload -> CheckinCards.checkin(p, lang)
            is BodySpotPayload -> CheckinCards.bodySpot(p, lang)
            is JournalPayload -> HubCards.journal(p, lang, today)
            is WorkoutStatusPayload -> HubCards.workoutStatus(p, lang, today)
            is FoodEditPayload -> HubCards.foodEdit(p, lang)
            is FoodDeletePayload -> HubCards.foodDelete(p, lang, today)
            is WeekDraftPayload -> HubCards.weekDraft(p, lang)
            is FeelPayload -> HubCards.feel(p, lang, today)
        }
        val doneText = when (action.status) {
            ActionStatus.OPEN -> null
            // ADR 0025 A10.6 and A11: a tap that found nothing to do says so (the A11 table has no row of its own: the CHECKIN words are generic).
            ActionStatus.DONE -> if (action.errorCode == NOTHING_NEW && action.payload.kind in NOTHING_NEW_KINDS) CoachActionWords.text("action.CHECKIN.doneNothing", lang) else done
            ActionStatus.DISMISSED -> CoachActionWords.text("action.dismissed", lang)
            ActionStatus.FAILED -> CoachActionWords.text("action.failed", lang)
        }
        return ActionCard(
            action.id, action.kind.name, action.status.name, title, lines, confirm, CoachActionWords.text("action.dismiss", lang), doneText, refresh,
        )
    }

    internal data class Rendered(val title: String, val lines: List<String>, val confirm: String, val done: String, val refresh: List<String>)

    /** One line per item and the total line (ADR 0025 A9: a FIXED_MEAL card reuses the FOOD_LOG lines). */
    private fun itemLines(items: List<EstimatedItem>, lang: String): MutableList<String> {
        val lines = items.map {
            val portion = it.portion
            val count = it.count
            if (portion != null && count != null) {
                // ADR 0030: "4 plakjes kalkoenfilet · 44 kcal"
                CoachActionWords.text("action.FOOD_LOG.linePortion", lang, mapOf("portion" to portionCount(portion.name, count, lang), "name" to it.name, "kcal" to number(it.kcal, lang, 0)))
            } else {
                CoachActionWords.text(
                    "action.FOOD_LOG.line", lang,
                    mapOf("name" to it.name, "amount" to number(it.amount, lang), "unit" to unit(it.unit, it.amount, lang), "kcal" to number(it.kcal, lang, 0)),
                )
            }
        }.toMutableList()
        // The total only when some item knows its protein: a total of nothing would read as "0 g protein".
        if (items.any { it.proteinG != null }) {
            lines += CoachActionWords.text(
                "action.FOOD_LOG.total", lang,
                mapOf("kcal" to number(items.sumOf { it.kcal }, lang, 0), "protein" to number(items.sumOf { it.proteinG ?: 0.0 }, lang)),
            )
        }
        return lines
    }

    private fun fixedMeal(p: FixedMealPayload, lang: String, today: LocalDate): Rendered {
        val slot = CoachActionWords.mealWord(p.slot.name, lang).lowercase(Locale.forLanguageTag(lang))
        val lines = itemLines(p.items, lang)
        p.fillDate?.let { lines += CoachActionWords.text("action.FIXED_MEAL.fill", lang, mapOf("day" to day(it, lang, today))) }
        return Rendered(
            CoachActionWords.text("action.FIXED_MEAL.title", lang, mapOf("slot" to slot, "days" to CoachActionWords.days(p.weekdays, lang))),
            lines,
            CoachActionWords.text("action.FIXED_MEAL.confirm", lang),
            CoachActionWords.text("action.FIXED_MEAL.done", lang, mapOf("Slot" to CoachActionWords.mealWord(p.slot.name, lang))),
            listOf("profile", "food", "week"),
        )
    }

    private fun food(p: FoodLogPayload, lang: String, today: LocalDate): Rendered {
        val slot = CoachActionWords.mealWord(p.slot.name, lang).lowercase(Locale.forLanguageTag(lang))
        val lines = itemLines(p.items, lang)
        if (p.dropped > 0) {
            lines += CoachActionWords.text(if (p.dropped == 1) "action.FOOD_LOG.dropped.one" else "action.FOOD_LOG.dropped.other", lang, mapOf("n" to p.dropped.toString()))
        }
        return Rendered(
            CoachActionWords.text("action.FOOD_LOG.title", lang, mapOf("slot" to slot, "day" to day(p.date, lang, today))),
            lines,
            CoachActionWords.text("action.FOOD_LOG.confirm", lang),
            CoachActionWords.text("action.FOOD_LOG.done", lang, mapOf("slot" to slot)),
            listOf("food"),
        )
    }

    private fun profile(p: ProfilePayload, lang: String): Rendered = Rendered(
        CoachActionWords.text("action.PROFILE.title", lang),
        p.changes.map { c ->
            CoachActionWords.text("action.PROFILE.line", lang, mapOf("field" to CoachActionWords.fieldLabel(c.field, lang), "value" to profileValue(c, lang)))
        },
        CoachActionWords.text("action.PROFILE.confirm", lang),
        CoachActionWords.text("action.PROFILE.done", lang),
        listOf("profile"),
    )

    /** The value as the profile holds it after the change; a value that cannot be read is shown as the model sent it. */
    private fun profileValue(c: ProfileChange, lang: String): String {
        val before = CoachProfile()
        val after = try {
            ProfileFields.apply(before, c.field, c.value)
        } catch (_: RuntimeException) {
            return c.value?.toString().orEmpty()
        }
        return when (c.field) {
            "goalText" -> after.goalText.ifBlank { DASH }
            "weightGoalKg" -> after.weightGoalKg?.let { number(it, lang) + NBSP + "kg" } ?: DASH
            "weightGoalDate" -> after.weightGoalDate?.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.forLanguageTag(lang))) ?: DASH
            "sessionsPerWeek" -> after.sessionsPerWeek?.toString() ?: DASH
            "fixedSessions" -> after.fixedSessions.joinToString("; ") { session(it, lang) }.ifBlank { DASH }
            "earliest" -> after.earliest.toString()
            "latestEnd" -> after.latestEnd.toString()
            "bufferMinutes" -> "${after.bufferMinutes} min"
            "mealSlots" -> after.mealSlots.joinToString(", ") { CoachActionWords.mealWord(it.name, lang) }.ifBlank { DASH }
            "dislikes" -> after.dislikes.ifBlank { DASH }
            "notes" -> after.notes.ifBlank { DASH }
            "weightPaceKgPerWeek" -> pace(after.weightPaceKgPerWeek, lang)
            // F23: the combined result, "Aankomen, 0,25 kg per week" (the pace the direction ended on).
            "weightDirection" -> after.weightDirection?.let { direction(it, after.weightPaceKgPerWeek, lang) } ?: DASH
            "carbGuide" -> if (after.carbGuide) (if (lang == "en") "on" else "aan") else (if (lang == "en") "off" else "uit")
            "weighDays" -> CoachActionWords.weighDays(after.weighDays, lang)
            else -> if (after.intakeDone) (if (lang == "en") "yes" else "ja") else (if (lang == "en") "no" else "nee") // intakeDone
        }
    }

    private fun direction(direction: WeightDirection, kg: Double, lang: String): String =
        CoachActionWords.directionText(direction.name, lang, number(kg, lang, 2))

    private fun pace(kg: Double, lang: String): String = when {
        kg == 0.0 -> CoachActionWords.directionText("HOLD", lang, "")
        lang == "en" -> "${number(kg, lang, 2)} kg a week"
        else -> "${number(kg, lang, 2)} kg per week"
    }

    internal fun session(s: FixedSession, lang: String): String {
        val weekday = s.weekday.getDisplayName(TextStyle.SHORT, Locale.forLanguageTag(lang))
        val name = s.title.ifBlank { Words.kind(s.kind, lang) }
        return "$weekday ${s.start} $SEP $name $SEP ${s.minutes} min"
    }

    internal fun day(date: LocalDate, lang: String, today: LocalDate): String = when (date) {
        today -> CoachActionWords.text("action.day.today", lang)
        today.minusDays(1) -> CoachActionWords.text("action.day.yesterday", lang)
        else -> date.format(DateTimeFormatter.ofPattern(if (date.year == today.year) "d MMMM" else "d MMMM yyyy", Locale.forLanguageTag(lang)))
    }

    /** `portion.count` of ADR 0030: "4 plakjes", "1 plakje" (singular only for exactly one). */
    internal fun portionCount(portion: String, count: Double, lang: String): String = CoachActionWords.text(
        "portion.count", lang,
        mapOf("count" to number(count, lang), "portion" to CoachActionWords.text("portion.$portion.${if (count == 1.0) "one" else "other"}", lang)),
    )

    internal fun unit(unit: FoodUnit, amount: Double, lang: String): String = when {
        unit != FoodUnit.SERVING -> unit.wire
        lang == "en" -> if (amount == 1.0) "serving" else "servings"
        else -> if (amount == 1.0) "portie" else "porties"
    }

    /** At most [decimals] decimals, none when whole; the NL format has a comma. */
    internal fun number(value: Double, lang: String, decimals: Int = 1): String {
        val text = BigDecimal.valueOf(value).setScale(decimals, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
        val whole = text.substringBefore('.')
        val fraction = text.substringAfter('.', "")
        val grouped = whole.reversed().chunked(GROUP).joinToString(if (lang == "en") "," else ".").reversed()
        return if (fraction.isEmpty()) grouped else grouped + (if (lang == "en") "." else ",") + fraction
    }

    // ------------------------------------------------------------------------------------------------ links

    /** The link of [route] (already checked by the tool); null for a route this server does not know. */
    fun link(route: String, language: String): LinkView? {
        val lang = if (language == "en") "en" else "nl"
        val key = when (route.substringBefore(':')) {
            "today" -> "link.today"
            "food" -> "link.food"
            "week" -> "link.week"
            "weight" -> "link.weight"
            "days" -> "link.days"
            "workouts" -> "link.workouts"
            "workout" -> "link.workout"
            "journal" -> "link.journal"
            "strength" -> "link.strength"
            "settings" -> "link.settingsCoach"
            else -> return null
        }
        return LinkView(route, CoachActionWords.text(key, lang))
    }

    private const val GROUP = 3
    private const val NBSP =" "
    private const val SEP = "·"
    private const val DASH = "–"
}
