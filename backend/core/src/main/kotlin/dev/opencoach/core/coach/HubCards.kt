package dev.opencoach.core.coach

import dev.opencoach.core.model.numberText
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.plan.Words
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The JOURNAL, WORKOUT_STATUS, FOOD_EDIT, FOOD_DELETE and WEEK_DRAFT cards (ADR 0025 A11), rendered like [ActionCards] from the stored payload. */
internal object HubCards {
    /** `{item}`, with the time when given and the body parts the entry names (the A11 table has no row for them: they follow the item after a middle dot). */
    fun journal(p: JournalPayload, lang: String, today: LocalDate): ActionCards.Rendered {
        val item = CoachActionWords.journalItem(p.item.name, lang)
        val vars = mapOf("item" to item, "time" to p.time?.toString().orEmpty())
        val base = CoachActionWords.text(if (p.time == null) "action.JOURNAL.line" else "action.JOURNAL.lineTime", lang, vars)
        val line = if (p.parts.isEmpty()) base else base + SEP + p.parts.joinToString(", ") { CheckinWords.part(it, lang) }
        return ActionCards.Rendered(
            CoachActionWords.text("action.JOURNAL.title", lang, mapOf("day" to ActionCards.day(p.date, lang, today))),
            listOf(line),
            CoachActionWords.text("action.JOURNAL.confirm", lang),
            CoachActionWords.text("action.JOURNAL.done", lang),
            listOf("journal", "today"),
        )
    }

    fun workoutStatus(p: WorkoutStatusPayload, lang: String, today: LocalDate) = ActionCards.Rendered(
        CoachActionWords.text("action.WORKOUT_STATUS.title", lang, mapOf("title" to p.title, "day" to ActionCards.day(p.date, lang, today))),
        listOf(CoachActionWords.text("action.WORKOUT_STATUS.line.${p.status.name}", lang)),
        CoachActionWords.text("action.WORKOUT_STATUS.confirm", lang),
        CoachActionWords.text("action.WORKOUT_STATUS.done", lang),
        listOf("week", "today"),
    )

    /** Was/Wordt from the entry at card time and what the patch makes of it; a changed slot is added to both lines (it is not in amount, unit or kcal). */
    fun foodEdit(p: FoodEditPayload, lang: String): ActionCards.Rendered {
        val slotChanged = p.before.slot != p.after.slot
        fun line(key: String, s: FoodSnapshot): String {
            val text = CoachActionWords.text(key, lang, mapOf("amount" to numberText(s.amount, lang), "unit" to ActionCards.unit(s.unit, s.amount, lang), "kcal" to kcal(s, lang)))
            return if (slotChanged) text + SEP + CoachActionWords.mealWord(s.slot.name, lang) else text
        }
        return ActionCards.Rendered(
            CoachActionWords.text("action.FOOD_EDIT.title", lang, mapOf("name" to p.before.name)),
            listOf(line("action.FOOD_EDIT.before", p.before), line("action.FOOD_EDIT.after", p.after)),
            CoachActionWords.text("action.FOOD_EDIT.confirm", lang),
            CoachActionWords.text("action.FOOD_EDIT.done", lang),
            listOf("food"),
        )
    }

    fun foodDelete(p: FoodDeletePayload, lang: String, today: LocalDate): ActionCards.Rendered {
        val s = p.before
        val slot = CoachActionWords.mealWord(s.slot.name, lang).lowercase(Locale.forLanguageTag(lang))
        return ActionCards.Rendered(
            CoachActionWords.text("action.FOOD_DELETE.title", lang, mapOf("slot" to slot, "day" to ActionCards.day(s.date, lang, today))),
            listOf(
                CoachActionWords.text(
                    "action.FOOD_DELETE.line", lang,
                    mapOf("name" to s.name, "amount" to numberText(s.amount, lang), "unit" to ActionCards.unit(s.unit, s.amount, lang), "kcal" to kcal(s, lang)),
                ),
            ),
            CoachActionWords.text("action.FOOD_DELETE.confirm", lang),
            CoachActionWords.text("action.FOOD_DELETE.done", lang),
            listOf("food"),
        )
    }

    fun weekDraft(p: WeekDraftPayload, lang: String) = ActionCards.Rendered(
        CoachActionWords.text("action.WEEK_DRAFT.title", lang, mapOf("range" to range(p.weekStart, lang))),
        listOf(CoachActionWords.text("action.WEEK_DRAFT.line", lang)),
        CoachActionWords.text("action.WEEK_DRAFT.confirm", lang),
        CoachActionWords.text("action.WEEK_DRAFT.done", lang),
        listOf("week"),
    )

    /** ADR 0025 A24.5: `{kind}` is [Words.kind] of the activity's planned kind, else the generic `action.FEEL.workout`. */
    fun feel(p: FeelPayload, lang: String, today: LocalDate): ActionCards.Rendered {
        val kind = PlannedKind.ofTypeKey(p.typeKey)?.let { Words.kind(it, lang) } ?: CoachActionWords.text("action.FEEL.workout", lang)
        return ActionCards.Rendered(
            CoachActionWords.text("action.FEEL.title", lang, mapOf("kind" to kind, "day" to ActionCards.day(p.date, lang, today))),
            listOf(CoachActionWords.text("action.FEEL.line.${p.feel.name}", lang)),
            CoachActionWords.text("action.FEEL.confirm", lang),
            CoachActionWords.text("action.FEEL.done", lang),
            listOf("today"),
        )
    }

    /** The week as the Week tab writes it: `30 november – 6 december`, `7 – 13 december` when both ends are in one month. */
    private fun range(monday: LocalDate, lang: String): String {
        val locale = Locale.forLanguageTag(lang)
        val sunday = monday.plusDays(6)
        val from = if (monday.month == sunday.month) monday.dayOfMonth.toString() else monday.format(DateTimeFormatter.ofPattern("d MMMM", locale))
        return from + " – " + sunday.format(DateTimeFormatter.ofPattern("d MMMM", locale))
    }

    private fun kcal(s: FoodSnapshot, lang: String): String = s.kcal?.let { numberText(it, lang, 0) } ?: DASH

    private const val SEP = " · "
    private const val DASH = "–"
}
