package dev.opencoach.core.coach

import dev.opencoach.core.builder.WorkoutDose
import dev.opencoach.core.builder.WorkoutStep
import dev.opencoach.core.model.numberText
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * The cards of the workout builder (ADR 0026 section 3 and 6), rendered like [ActionCards] from the stored payload and the
 * words of [CoachActionWords].
 */
internal object BuilderCards {
    fun focus(p: FocusPayload, lang: String, today: LocalDate) = ActionCards.Rendered(
        CoachActionWords.text("action.FOCUS.title", lang, mapOf("topic" to p.topic)),
        listOf(CoachActionWords.text("action.FOCUS.line", lang, mapOf("date" to date(p.reviewOn, lang, today)))),
        CoachActionWords.text("action.FOCUS.confirm", lang),
        CoachActionWords.text("action.FOCUS.done", lang),
        listOf("focus"),
    )

    fun workoutNew(p: WorkoutNewPayload, lang: String, today: LocalDate) = ActionCards.Rendered(
        CoachActionWords.text("action.WORKOUT_NEW.title", lang, mapOf("name" to p.name, "minutes" to p.minutes.toString())),
        // ADR 0025 A15: a scheduled card says when ("vandaag 16:30") as its last line and also refreshes the week and today.
        p.steps.map { stepLine("action.step.line", it, lang) } + listOfNotNull(p.schedule?.let { scheduleLine(it, lang, today) }),
        CoachActionWords.text("action.WORKOUT_NEW.confirm", lang),
        CoachActionWords.text("action.WORKOUT_NEW.done", lang),
        if (p.schedule == null) listOf("workouts") else listOf("workouts", "week", "today"),
    )

    private fun scheduleLine(s: OneOffSchedule, lang: String, today: LocalDate): String {
        val day = if (s.date == today) CoachActionWords.text("action.day.today", lang)
        else s.date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.forLanguageTag(lang)).lowercase(Locale.forLanguageTag(lang))
        return CoachActionWords.text("action.WORKOUT_NEW.lineSchedule", lang, mapOf("day" to day, "time" to s.time.format(DateTimeFormatter.ofPattern("HH:mm"))))
    }

    /** What changes, in this order: the new name, the new length, added steps, removed steps, steps whose dose changed. */
    fun workoutChange(p: WorkoutChangePayload, lang: String): ActionCards.Rendered {
        val lines = mutableListOf<String>()
        p.newName?.let { lines += CoachActionWords.text("action.WORKOUT_CHANGE.name", lang, mapOf("name" to it)) }
        p.minutes?.let { lines += CoachActionWords.text("action.WORKOUT_CHANGE.minutes", lang, mapOf("minutes" to it.toString())) }
        lines += p.diff.added.map { stepLine("action.step.added", it, lang) }
        lines += p.diff.removed.map { CoachActionWords.text("action.step.removed", lang, mapOf("name" to it)) }
        lines += p.diff.changed.map { stepLine("action.step.line", it, lang) }
        lines += p.diff.restChanged.map { CoachActionWords.text("action.step.rest", lang, mapOf("name" to it.name, "seconds" to numberText(it.restSeconds.toDouble(), lang, 0))) }
        if (p.diff.reordered) lines += CoachActionWords.text("action.WORKOUT_CHANGE.order", lang)
        return ActionCards.Rendered(
            CoachActionWords.text("action.WORKOUT_CHANGE.title", lang, mapOf("name" to p.name)),
            lines,
            CoachActionWords.text("action.WORKOUT_CHANGE.confirm", lang),
            CoachActionWords.text("action.WORKOUT_CHANGE.done", lang),
            listOf("workouts", "profile", "week"),
        )
    }

    fun workoutSchedule(p: WorkoutSchedulePayload, lang: String) = ActionCards.Rendered(
        CoachActionWords.text("action.WORKOUT_SCHEDULE.title", lang, mapOf("name" to p.name, "days" to CoachActionWords.days(p.weekdays, lang))),
        p.weekdays.sorted().map {
            CoachActionWords.text(
                "action.WORKOUT_SCHEDULE.line", lang,
                mapOf(
                    "weekday" to it.getDisplayName(TextStyle.SHORT, Locale.forLanguageTag(lang)).lowercase(Locale.forLanguageTag(lang)),
                    "start" to p.start.toString(), "name" to p.name, "minutes" to p.minutes.toString(),
                ),
            )
        },
        CoachActionWords.text("action.WORKOUT_SCHEDULE.confirm", lang),
        CoachActionWords.text("action.WORKOUT_SCHEDULE.done", lang),
        listOf("workouts", "profile", "week"),
    )

    fun focusClose(p: FocusClosePayload, lang: String) = ActionCards.Rendered(
        CoachActionWords.text("action.FOCUS_CLOSE.title", lang, mapOf("topic" to p.topic)),
        listOf(p.outcome),
        CoachActionWords.text("action.FOCUS_CLOSE.confirm", lang),
        CoachActionWords.text("action.FOCUS_CLOSE.done", lang),
        listOf("focus"),
    )

    private fun stepLine(key: String, step: WorkoutStep, lang: String) =
        CoachActionWords.text(key, lang, mapOf("name" to step.name, "dose" to WorkoutDose.format(step, lang)))


    /** `5 december`, with the year when it is not the year of [today]. */
    private fun date(date: LocalDate, lang: String, today: LocalDate): String =
        date.format(DateTimeFormatter.ofPattern(if (date.year == today.year) "d MMMM" else "d MMMM yyyy", Locale.forLanguageTag(lang)))
}
