package dev.garmincoach.mobile.text

import dev.garmincoach.mobile.api.ScheduleSlot
import dev.garmincoach.mobile.api.WorkoutStep
import dev.garmincoach.mobile.api.WorkoutTemplate
import dev.garmincoach.mobile.format.CalendarDate
import dev.garmincoach.mobile.format.formatWeekdayShort
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.builder
import io.ktor.http.encodeURLPathPart

/** The workout builder's lines (ADR 0026 sections 4 and 6): the dose format is one on both clients (the web's `doseText`). */
object BuilderText {
    /** A kilogram value in the language's number format (ruling B11): "20", NL "12,5", EN "12.5". */
    fun kg(value: Double, lang: Lang): String = FoodText.trimmed(value, lang, 2)

    /**
     * The dose (ADR 0026 section 6 and ruling B11, the same strings as the server's cards): reps `{sets} × {reps}`, hold
     * `{sets} × {holdSeconds} s`, duration `{minutes} min` (whole minutes) or `{seconds} s`, with `{sets} × ` before it when there is more
     * than one set; ` per kant` / ` per side` when [WorkoutStep.perSide]; ` · {weightKg} kg` when set.
     */
    fun dose(s: WorkoutStep, lang: Lang): String {
        var dose = when {
            s.reps != null -> "${s.sets} × ${s.reps}"
            s.holdSeconds != null -> "${s.sets} × ${s.holdSeconds} s"
            s.durationSeconds != null -> {
                val time = if (s.durationSeconds % 60 == 0) "${s.durationSeconds / 60} min" else "${s.durationSeconds} s"
                if (s.sets > 1) "${s.sets} × $time" else time
            }
            else -> "${s.sets}"
        }
        if (s.perSide) dose += " ${lang.builder["workout.perSide"]}"
        s.weightKg?.let { dose += " · ${kg(it, lang)} kg" }
        return dose
    }

    /** `workout.loadsSpot` for a step that loads an open spot (ruling B13), else null. */
    fun loadsSpot(s: WorkoutStep, lang: Lang): String? = s.loadsSpot?.takeIf { it.isNotBlank() }?.let { lang.builder.w("workout.loadsSpot", "part" to it) }

    /** At most two photos per library step (the existing ADR 0016 photo endpoint); an own step has none. */
    fun photoPaths(s: WorkoutStep): List<String> {
        val id = s.exerciseId ?: return emptyList()
        return (0 until minOf(s.photos ?: 0, 2)).map { "/api/exercises/${id.encodeURLPathPart()}/photos/$it" }
    }

    /** `workout.rest`, or null when there is no rest. */
    fun rest(s: WorkoutStep, lang: Lang): String? = if (s.restSeconds > 0) lang.builder.w("workout.rest", "seconds" to s.restSeconds.toString()) else null

    /** The page's second line: "30 min · Voor: Stijve schouders" (the focus only when the workout serves one). */
    fun sub(w: WorkoutTemplate, topic: String?, lang: Lang): String =
        listOfNotNull(PlanText.minutes(w.minutes, lang), topic?.let { lang.builder.w("workout.focus", "topic" to it) }).joinToString(" · ")

    /** "wo 18:30, vr 18:30" (ruling B1 `schedule`), in week order; null when the workout is not in the week. */
    fun schedule(slots: List<ScheduleSlot>, lang: Lang): String? {
        val sorted = slots.filter { it.weekday.iso in 1..7 }.sortedWith(compareBy({ it.weekday.iso }, { it.start }))
        if (sorted.isEmpty()) return null
        // 2026-11-30 is a Monday.
        return sorted.joinToString(", ") { formatWeekdayShort(CalendarDate(2026, 11, 30).plusDays(it.weekday.iso - 1L).toString(), lang).lowercase() + " " + it.start }
    }

    /** The composer's prefilled message of "Vraag de coach om dit aan te passen" (nothing is sent). */
    fun askCoachText(name: String, lang: Lang): String = lang.builder.w("workout.askCoachText", "name" to name)

    /** "Terugkijken op 14 dec": the focus's review date in the short day form. */
    fun review(reviewOn: String?, lang: Lang): String? =
        reviewOn?.let { lang.builder.w("focus.review", "date" to dev.garmincoach.mobile.format.formatDayShort(it, lang)) }
}
