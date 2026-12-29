package dev.opencoach.core.coach

import dev.opencoach.core.food.Portion
import java.time.DayOfWeek

/**
 * The server-rendered texts of action cards and links (ADR 0025 section 6). [TABLE] is copied verbatim from the ADR; a core
 * test parses the ADR table and fails on any difference, so a changed word must change both. Placeholders are `{name}`.
 */
object CoachActionWords {
    data class Entry(val nl: String, val en: String)

    val TABLE: Map<String, Entry> = linkedMapOf(
        "action.FOOD_LOG.title" to Entry("Eten loggen · {slot}, {day}", "Log food · {slot}, {day}"),
        "action.FOOD_LOG.line" to Entry("{name} · {amount} {unit} · {kcal} kcal", "{name} · {amount} {unit} · {kcal} kcal"),
        "action.FOOD_LOG.linePortion" to Entry("{portion} {name} · {kcal} kcal", "{portion} {name} · {kcal} kcal"),
        "action.FOOD_LOG.total" to Entry("Samen {kcal} kcal, {protein} g eiwit", "Total {kcal} kcal, {protein} g protein"),
        "action.FOOD_LOG.dropped.one" to Entry(
            "1 onderdeel kon de coach niet goed schatten en staat er niet bij.",
            "The coach couldn't estimate 1 item well; it is left out.",
        ),
        "action.FOOD_LOG.dropped.other" to Entry(
            "{n} onderdelen kon de coach niet goed schatten; ze staan er niet bij.",
            "The coach couldn't estimate {n} items well; they are left out.",
        ),
        "action.FOOD_LOG.confirm" to Entry("Toevoegen", "Add"),
        "action.FOOD_LOG.done" to Entry("Toegevoegd bij {slot}.", "Added to {slot}."),
        // ADR 0030 section 6 (natural portions); the portion words are [Portion]'s, a test keeps both lists equal
        "portion.count" to Entry("{count} {portion}", "{count} {portion}"),
        "portion.grams" to Entry("{grams} g per {portion}", "{grams} g per {portion}"),
        *Portion.entries.flatMap {
            listOf(
                "portion.${it.wire}.one" to Entry(it.nlOne, it.enOne),
                "portion.${it.wire}.other" to Entry(it.nlMany, it.enMany),
            )
        }.toTypedArray(),
        "action.FIXED_MEAL.title" to Entry("Vaste maaltijd instellen · {slot}, {days}", "Set a fixed meal · {slot}, {days}"),
        "action.FIXED_MEAL.fill" to Entry(
            "Vult ook de vitamines en mineralen in bij wat je {day} al van deze maaltijd hebt gelogd. Calorieën en hoeveelheden blijven gelijk.",
            "Also fills in the vitamins and minerals of what you already logged of this meal {day}. Calories and amounts stay the same.",
        ),
        "action.FIXED_MEAL.confirm" to Entry("Instellen", "Set"),
        "action.FIXED_MEAL.done" to Entry("{Slot} staat nu als vaste maaltijd in je plan.", "{Slot} is now a fixed meal in your plan."),
        // ADR 0025 A10 (the check-in and the body spot through the coach)
        "action.CHECKIN.title" to Entry("Check-in van vandaag", "Today's check-in"),
        "action.CHECKIN.energy" to Entry("Energie: {value}", "Energy: {value}"),
        "action.CHECKIN.spot" to Entry("{part}: {value}", "{part}: {value}"),
        "action.CHECKIN.confirm" to Entry("Opslaan", "Save"),
        "action.CHECKIN.done" to Entry("Je check-in staat erin. Je advies van vandaag is bijgewerkt.", "Your check-in is saved. Today's advice is updated."),
        "action.CHECKIN.doneNothing" to Entry("Dit stond er al in; er is niets veranderd.", "This was already in; nothing changed."),
        "action.BODY_SPOT.title" to Entry("Lichaam vastleggen · {part}", "Log your body · {part}"),
        "action.BODY_SPOT.line" to Entry("{kind}, {severity}", "{kind}, {severity}"),
        "action.BODY_SPOT.confirm" to Entry("Vastleggen", "Log"),
        "action.BODY_SPOT.done" to Entry("Vastgelegd. De coach houdt het in de gaten.", "Logged. The coach keeps an eye on it."),
        "action.PROFILE.title" to Entry("Je profiel bijwerken", "Update your profile"),
        "action.PROFILE.line" to Entry("{field}: {value}", "{field}: {value}"),
        "action.PROFILE.confirm" to Entry("Opslaan", "Save"),
        "action.PROFILE.done" to Entry("Opgeslagen in je profiel.", "Saved to your profile."),
        // ADR 0026 section 6 (server card words of the workout builder; ADR 0025 section 6 style)
        "action.FOCUS.title" to Entry("Focus vastleggen · {topic}", "Set a focus · {topic}"),
        "action.FOCUS.line" to Entry("Terugkijken op {date}", "Look back on {date}"),
        "action.FOCUS.confirm" to Entry("Vastleggen", "Set"),
        "action.FOCUS.done" to Entry("Vastgelegd. De coach komt erop terug.", "Set. The coach will come back to it."),
        "action.WORKOUT_NEW.title" to Entry("Nieuwe workout · {name}, {minutes} min", "New workout · {name}, {minutes} min"),
        "action.WORKOUT_NEW.confirm" to Entry("Bewaren", "Save"),
        "action.WORKOUT_NEW.done" to Entry("Bewaard bij je workouts.", "Saved to your workouts."),
        "action.WORKOUT_CHANGE.title" to Entry("Workout aanpassen · {name}", "Change workout · {name}"),
        "action.WORKOUT_CHANGE.confirm" to Entry("Aanpassen", "Change"),
        "action.WORKOUT_CHANGE.name" to Entry("Nieuwe naam: {name}", "New name: {name}"),
        "action.WORKOUT_CHANGE.minutes" to Entry("Duur: {minutes} min", "Length: {minutes} min"),
        "action.WORKOUT_CHANGE.done" to Entry("Aangepast.", "Changed."),
        "action.WORKOUT_SCHEDULE.title" to Entry("Inplannen · {name}, {days}", "Schedule · {name}, {days}"),
        "action.WORKOUT_SCHEDULE.confirm" to Entry("Inplannen", "Schedule"),
        "action.WORKOUT_SCHEDULE.line" to Entry("{weekday} {start} · {name} · {minutes} min", "{weekday} {start} · {name} · {minutes} min"),
        "action.WORKOUT_SCHEDULE.done" to Entry("Staat nu in je week.", "Now in your week."),
        "action.FOCUS_CLOSE.title" to Entry("Focus afsluiten · {topic}", "Close focus · {topic}"),
        "action.FOCUS_CLOSE.confirm" to Entry("Afsluiten", "Close"),
        "action.FOCUS_CLOSE.done" to Entry("Afgesloten.", "Closed."),
        "action.step.rest" to Entry("{name} · {seconds} s rust", "{name} · {seconds} s rest"),
        "action.WORKOUT_CHANGE.order" to Entry("Nieuwe volgorde", "New order"),
        "action.step.line" to Entry("{name} · {dose}", "{name} · {dose}"),
        "action.step.added" to Entry("+ {name} · {dose}", "+ {name} · {dose}"),
        "action.step.removed" to Entry("− {name}", "− {name}"),
        // ADR 0025 A11 (the remaining phase 2 kinds)
        "action.JOURNAL.title" to Entry("Dagboek · {day}", "Journal · {day}"),
        "action.JOURNAL.line" to Entry("{item}", "{item}"),
        "action.JOURNAL.lineTime" to Entry("{item} · {time}", "{item} · {time}"),
        "action.JOURNAL.confirm" to Entry("Vastleggen", "Log"),
        "action.JOURNAL.done" to Entry("Staat in je dagboek.", "It's in your journal."),
        "action.WORKOUT_STATUS.title" to Entry("Training bijwerken · {title}, {day}", "Update workout · {title}, {day}"),
        "action.WORKOUT_STATUS.line.DONE" to Entry("Gedaan", "Done"),
        "action.WORKOUT_STATUS.line.SKIPPED" to Entry("Overgeslagen", "Skipped"),
        "action.WORKOUT_STATUS.confirm" to Entry("Bijwerken", "Update"),
        "action.WORKOUT_STATUS.done" to Entry("Bijgewerkt in je week.", "Updated in your week."),
        "action.FOOD_EDIT.title" to Entry("Eten aanpassen · {name}", "Change food · {name}"),
        "action.FOOD_EDIT.before" to Entry("Was: {amount} {unit} · {kcal} kcal", "Was: {amount} {unit} · {kcal} kcal"),
        "action.FOOD_EDIT.after" to Entry("Wordt: {amount} {unit} · {kcal} kcal", "Becomes: {amount} {unit} · {kcal} kcal"),
        "action.FOOD_EDIT.confirm" to Entry("Aanpassen", "Change"),
        "action.FOOD_EDIT.done" to Entry("Aangepast.", "Changed."),
        "action.FOOD_DELETE.title" to Entry("Eten verwijderen · {slot}, {day}", "Remove food · {slot}, {day}"),
        "action.FOOD_DELETE.line" to Entry("{name} · {amount} {unit} · {kcal} kcal", "{name} · {amount} {unit} · {kcal} kcal"),
        "action.FOOD_DELETE.confirm" to Entry("Verwijderen", "Remove"),
        "action.FOOD_DELETE.done" to Entry("Verwijderd.", "Removed."),
        "action.WEEK_DRAFT.title" to Entry("Nieuw weekvoorstel · {range}", "New week proposal · {range}"),
        "action.WEEK_DRAFT.line" to Entry(
            "De coach maakt een nieuw voorstel. Je huidige plan blijft staan tot je het nieuwe accepteert.",
            "The coach makes a new proposal. Your current plan stays until you accept the new one.",
        ),
        "action.WEEK_DRAFT.confirm" to Entry("Voorstel maken", "Make proposal"),
        "action.WEEK_DRAFT.done" to Entry(
            "De coach maakt je voorstel; je ziet het zo in Week.",
            "The coach is making your proposal; you'll see it in Week shortly.",
        ),
        // ADR 0025 A24 (how a workout went)
        "action.FEEL.title" to Entry("Hoe ging het? · {kind}, {day}", "How did it go? · {kind}, {day}"),
        "action.FEEL.line.GOOD" to Entry("Ging goed", "Went well"),
        "action.FEEL.line.HARD" to Entry("Zwaar", "Tough"),
        "action.FEEL.workout" to Entry("Training", "Workout"),
        "action.FEEL.confirm" to Entry("Opslaan", "Save"),
        "action.FEEL.done" to Entry("Opgeslagen bij je training.", "Saved with your workout."),
        "journal.item.SPORTS_MASSAGE" to Entry("Sportmassage", "Sports massage"),
        "journal.item.SAUNA" to Entry("Sauna", "Sauna"),
        "journal.item.STRETCHING" to Entry("Stretchen of mobiliteit", "Stretching or mobility"),
        "journal.item.PHYSIO" to Entry("Fysio", "Physio"),
        "journal.item.FOAM_ROLLING" to Entry("Foam rollen", "Foam rolling"),
        "journal.item.COLD_EXPOSURE" to Entry("Koude douche of ijsbad", "Cold shower or ice bath"),
        "journal.item.ALCOHOL" to Entry("Alcohol", "Alcohol"),
        "journal.item.LATE_CAFFEINE" to Entry("Cafeïne na 14:00", "Caffeine after 14:00"),
        "journal.item.LATE_MEAL" to Entry("Zware maaltijd laat", "Late heavy meal"),
        "journal.item.SCREEN_IN_BED" to Entry("Scherm in bed", "Screen in bed"),
        "journal.item.STRESSFUL_DAY" to Entry("Stressvolle dag", "Stressful day"),
        "journal.item.TRAVEL" to Entry("Reizen", "Travel"),
        "journal.item.ILL" to Entry("Ziek of ziek worden", "Ill or getting ill"),
        "action.dismiss" to Entry("Niet nu", "Not now"),
        "action.dismissed" to Entry("Niet gedaan.", "Not done."),
        "action.dismissed.notSaved" to Entry("Niet opgeslagen.", "Not saved."),
        "action.failed" to Entry("Dit lukte niet meer; er is niets veranderd.", "This no longer worked; nothing changed."),
        "action.day.today" to Entry("vandaag", "today"),
        "action.day.yesterday" to Entry("gisteren", "yesterday"),
        "action.WORKOUT_NEW.lineSchedule" to Entry("{day} {time}", "{day} {time}"),
        "link.today" to Entry("Naar Vandaag", "Go to Today"),
        "link.food" to Entry("Open Eten", "Open Food"),
        "link.week" to Entry("Bekijk je week", "See your week"),
        "link.weight" to Entry("Bekijk je gewicht", "See your weight"),
        "link.days" to Entry("Open Verloop", "Open Over time"),
        "link.workouts" to Entry("Bekijk je trainingen", "See your workouts"),
        "link.workout" to Entry("Open deze training", "Open this workout"),
        "link.journal" to Entry("Open je dagboek", "Open your journal"),
        "link.strength" to Entry("Open Kracht", "Open Strength"),
        "link.settingsCoach" to Entry("Coach-instellingen", "Coach settings"),
    )

    /** `meal.*` of ADR 0021 section 10 (BREAKFAST ... SNACK); lower-cased where a sentence needs it. */
    private val MEAL = mapOf(
        "BREAKFAST" to Entry("Ontbijt", "Breakfast"),
        "LUNCH" to Entry("Lunch", "Lunch"),
        "DINNER" to Entry("Avondeten", "Dinner"),
        "SNACK" to Entry("Tussendoor", "Snack"),
    )

    /**
     * The labels the Settings > Coach profile form shows (ADR 0021 section 10 `profile.*`, `profile.pace` of ADR 0022). Keys of the
     * form used here: profile.goal, profile.weightGoal, profile.weightGoalDate, profile.sessionsPerWeek, profile.fixedSessions,
     * profile.earliest, profile.latestEnd, profile.buffer, profile.mealSlots, profile.dislikes, profile.notes, profile.pace.
     * `intakeDone` has no key in the form (it is not a field there): its label is a server word of its own.
     */
    private val FIELD = mapOf(
        "goalText" to Entry("Wat je wilt bereiken", "What you want to achieve"),
        "weightGoalKg" to Entry("Streefgewicht", "Goal weight"),
        "weightGoalDate" to Entry("Wanneer", "By when"),
        "sessionsPerWeek" to Entry("Trainingen per week", "Workouts per week"),
        "fixedSessions" to Entry("Vaste trainingen", "Fixed sessions"),
        "earliest" to Entry("Vroegst om", "Earliest at"),
        "latestEnd" to Entry("Uiterlijk klaar om", "Done by"),
        "bufferMinutes" to Entry("Ruimte rond afspraken", "Room around appointments"),
        "mealSlots" to Entry("Maaltijden in je plan", "Meals in your plan"),
        "dislikes" to Entry("Liever niet eten", "Rather not eat"),
        "notes" to Entry("Verder nog", "Anything else"),
        "weightPaceKgPerWeek" to Entry("Hoe snel", "How fast"),
        "weightDirection" to Entry("Afvallen of aankomen", "Lose or gain"),
        "intakeDone" to Entry("Kennismaking klaar", "Intake done"),
        "carbGuide" to Entry("Koolhydraten voor je training", "Carbs for your training"),
        // ADR 0022 F25, design D80 section 6: `profile.weighDays`.
        "weighDays" to Entry("Weegdagen", "Weigh days"),
    )

    /** Server copy of the clients' `fixedMeal.everyDay` (ADR 0022 F15.8), used for `{days}` of the FIXED_MEAL card. */
    private val EVERY_DAY = Entry("elke dag", "every day")

    /** Server copy of D80's `profile.weighDays.none`: the PROFILE card's value for an emptied weigh plan. */
    private val NO_WEIGH_DAYS = Entry("Geen vaste dagen", "No set days")

    /** `{days}` of [days], or D80's `profile.weighDays.none` when there are none (the PROFILE card's `weighDays` value). */
    fun weighDays(weekdays: Collection<DayOfWeek>, language: String): String =
        if (weekdays.isEmpty()) pick(NO_WEIGH_DAYS, language) else days(weekdays, language)

    private val WEEKDAYS_NL = listOf("ma", "di", "wo", "do", "vr", "za", "zo")
    private val WEEKDAYS_EN = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

    /** `{days}` of ADR 0022 F15.8: `everyDay` for all seven, else the short weekday names in week order joined with ", ". */
    fun days(weekdays: Collection<DayOfWeek>, language: String): String {
        val set = weekdays.toSet()
        if (set.size == DayOfWeek.entries.size) return pick(EVERY_DAY, language)
        val names = if (language == "en") WEEKDAYS_EN else WEEKDAYS_NL
        return DayOfWeek.entries.filter { it in set }.joinToString(", ") { names[it.ordinal] }
    }

    private fun pick(entry: Entry, language: String) = if (language == "en") entry.en else entry.nl

    /** The text of [key] in [language] (`nl` unless `en`) with `{name}` replaced from [vars]. */
    fun text(key: String, language: String, vars: Map<String, String> = emptyMap()): String {
        // One pass over the template: a value that itself contains `{kcal}` (a food name) stays literal.
        return PLACEHOLDER.replace(pick(TABLE.getValue(key), language)) { m -> vars[m.groupValues[1]] ?: m.value }
    }

    private val PLACEHOLDER = Regex("\\{([A-Za-z]+)}")

    /** `journal.item.*` of ADR 0025 A11, for the journal item with this enum [name]. */
    fun journalItem(name: String, language: String): String = pick(TABLE.getValue("journal.item.$name"), language)

    fun mealWord(slot: String, language: String): String = pick(MEAL.getValue(slot), language)

    fun fieldLabel(field: String, language: String): String = FIELD[field]?.let { pick(it, language) } ?: field

    /**
     * ADR 0022 F23 (design D77 section 6): the clients' `profile.direction.LOSE|HOLD|GAIN`, copied verbatim; the value of a profile card of
     * the weight direction. [kg] is the pace already formatted for [language].
     */
    private val DIRECTION = mapOf(
        "LOSE" to Entry("Afvallen, {kg} kg per week", "Lose {kg} kg a week"),
        "HOLD" to Entry("Gewicht houden", "Maintain weight"),
        "GAIN" to Entry("Aankomen, {kg} kg per week", "Gain {kg} kg a week"),
    )

    fun directionText(direction: String, language: String, kg: String): String = pick(DIRECTION.getValue(direction), language).replace("{kg}", kg)
}
