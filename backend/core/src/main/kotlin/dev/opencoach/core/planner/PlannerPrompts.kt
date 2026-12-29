package dev.opencoach.core.planner

import dev.opencoach.core.dashboard.ReadinessModel
import dev.opencoach.core.garmin.GarminMode
import dev.opencoach.core.json.MiniJson
import dev.opencoach.core.plan.DayWords
import dev.opencoach.core.plan.IsoWeeks
import dev.opencoach.core.plan.PlanWorkout
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.plan.PlannedMinutes
import dev.opencoach.core.plan.ProposalTrigger
import dev.opencoach.core.profile.CoachProfile

/** The provider-neutral prompt text of the planner (ADR 0021 sections 1 to 3). Adapters only translate the request. */
object PlannerPrompts {
    /** ADR 0033 section 3.3: the one rule of the chat, planner and note prompts when the context has `functionsOff`. */
    const val FUNCTIONS_OFF_RULE = "The person turned these parts of the app off (the context's functionsOff). Do not bring them up; " +
        "if the person asks, say they can turn them on in Instellingen › Functies."

    /** ADR 0033 section 3.3: the rule when the person has no Garmin connected (mode NONE or PENDING). */
    const val NO_GARMIN_RULE = "There is no Garmin data. Never mention recovery, sleep, HRV, readiness, Body Battery or training load. " +
        "Today's call comes from the check-in only."

    /** The extra prompt lines of [ctx] (functions off, no Garmin); empty for all on and CONNECTED, so that prompt stays as it was. */
    fun scopeRules(ctx: CoachContext): String = listOfNotNull(
        FUNCTIONS_OFF_RULE.takeIf { ctx.functionsOff.isNotEmpty() },
        NO_GARMIN_RULE.takeIf { ctx.mode != GarminMode.CONNECTED },
    ).joinToString(" ")

    /** [system] with the [scopeRules] of [ctx] on a line of their own; unchanged when there are none. */
    fun withScope(system: String, ctx: CoachContext): String = scopeRules(ctx).let { if (it.isEmpty()) system else system + "\n" + it }

    /**
     * Issue 25 ("Sign worse is niet bekend"): the context and the tools speak in codes; the person must never read one. Every prompt whose text the
     * person reads (chat, daily note, the planners' short texts) carries this rule, with the meaning of today's call reasons in plain words.
     */
    const val PLAIN_WORDS_RULE = "The context and the tools use codes in capitals with underscores (SIGN_WORSE, LOAD_HIGH, RESTING_HR, BAD_PAIN) and key names " +
        "(todaysCall, loadRatio): they are for you, never words for the person. Never write a code or a key name, also not as normal words " +
        "(\"sign worse\", \"load high\"); say what it means in plain words. Today's call reasons: SIGN_WORSE = one of their recovery signals " +
        "(todaysCall.worseSigns: HRV, RESTING_HR resting heart rate, SLEEP_SCORE, SLEEP_DURATION, BODY_BATTERY_AT_WAKE Body Battery when they woke up) " +
        "is worse than their own normal; name that signal. COMPLAINT = a sore or painful spot they logged; LOAD_HIGH = they trained a lot more in the " +
        "last 7 days than they usually do; WEEK_CAREFUL = their week as a whole asks for care; ENERGY_LOW = they gave a low energy in their check-in; " +
        "HARD_YESTERDAY = yesterday's session was hard; READINESS = their training readiness; ALL_IN_LINE = their recovery signals are as normal; " +
        "REST_PAID_OFF = rest has worked and they are back on level; WEEK_FITTER = their week shows they are getting fitter."

    /** ADR 0021 R42.4: what an activity's "feel" means to the model. The note is never sent. */
    const val FEEL_RULE = "An activity's \"feel\" is the person's own answer to \"how did it go?\": GOOD (went well) or HARD (tough). " +
        "Weigh a recent HARD like a low check-in energy when you plan or suggest the next sessions; it is not an injury and not by itself a reason to skip. " +
        "You may ask what made it hard."

    /** ADR 0036 section 6: how to read a weight change through `weight.composition`. Chat and daily note only (the planners write no weight text). */
    const val COMPOSITION_RULE = "When weight.composition is in the context, read a weight change through it: verdict says where the 28-day change sits " +
        "(fat or lean mass, lean = everything that is not fat) and course whether that fits the person's weightDirection. " +
        "A gain that is mostly lean is not fat gain; say so plainly, without praise or blame. Never compare two single weigh-ins. " +
        "A scale's muscle reading follows body water: after strength training or carbohydrates water reads as muscle. " +
        "Do not mention metabolic age or visceral fat. " +
        "In Dutch, say 'spieren en vocht', never 'vetvrije massa'."

    /**
     * ADR 0023 section 9, provider-neutral: what a busy span with a "sport" means. Shared by the week planner and the chat.
     * The kind is the only thing known about the event; its title never leaves the phone.
     */
    const val SPORT_BUSY = "A busy span in the calendar that has a \"sport\" is a session the person does elsewhere (a class, a match, a run with friends): " +
        "count it as that day's training, do not plan the same kind again that day nor a hard session in the 3 hours before it, " +
        "and you may mention it (\"je hebt vanavond yoga\")."

    /**
     * ADR 0022 F22.5 (the carb clause of A20), for the chat, the daily note and the planner: grams of carbohydrate come only from the
     * context, as a guideline for sport, and never as advice on blood glucose.
     */
    const val CARB_CLAUSE = "State carbohydrate grams only from nutrition.carbTargetG and sessions[].fuel in the context, as a guideline for sport, never as a prescription; " +
        "when nutrition.carbGuide is false give no carb target of your own (you may point to the setting \"Koolhydraten voor je training\" in Settings > Coach). " +
        "When the person mentions a condition or medication (for example diabetes), say once to discuss eating around training with their doctor or diabetes nurse; " +
        "never advise on blood glucose, low blood sugar, insulin or the timing of medication."

    /** The clause as the week planner and the adjuster need it: their answer is a plan, so the grams stay out of it unless the context states them. */
    const val CARB_CLAUSE_PLANNER = "Never write carbohydrate grams in the short text unless they are nutrition.carbTargetG or sessions[].fuel of the context; " +
        "never advise on blood glucose, low blood sugar, insulin or the timing of medication; with a condition or medication in the profile notes, say to discuss eating around training with their doctor or diabetes nurse."

    /** ADR 0025 A20: the medical rule of the coach chat, always present (consults on or off). */
    const val MEDICAL_RULE = "Give no medical advice: no diagnosis, no medication or dose advice, no blood glucose or blood pressure advice. " +
        "When the person mentions a condition or medication (for example diabetes, heart or blood pressure problems, pregnancy, an eating disorder), " +
        "in the chat or in their profile notes in the context, stay careful: for a calorie deficit, a faster weight-loss pace or hard training, " +
        "tell them once in the conversation to check it with their doctor (huisarts), and never push a harder session or a bigger deficit. " +
        "For pain that is sharp, gets worse, or comes with swelling, numbness or pain at night, tell them to see a professional. " + CARB_CLAUSE

    /** ADR 0025 A20: the same rule for the week planner and the workout adjuster, whose answer is a plan and not a conversation. */
    const val MEDICAL_RULE_PLANNER = "Give no medical advice: no diagnosis, no medication or dose advice. " +
        "When the person's profile notes in the context mention a condition or medication, stay careful: never plan a harder session or more training than they usually do, " +
        "and where it fits say in the short text (focus, why) to check hard training with their doctor (huisarts). " +
        "For pain that is sharp, gets worse, or comes with swelling, numbness or pain at night, plan rest and tell them to see a professional. " + CARB_CLAUSE_PLANNER

    private fun languageName(language: String) = if (language == "en") "English" else "Dutch"

    /** The guardrails in plain words, so that the model aims for a valid plan first time (ADR 0021 section 2 `rules`). */
    fun rules(g: GuardrailInput): List<String> = listOf(
        "G1: a workout on today (${g.today}) has an intensity at most today's call level (REST, EASY, NORMAL, HARD maps to REST, EASY, NORMAL, GO).",
        "G2: when the weekVerdict is WATCH, plan no HARD workout this week.",
        "G3: with an open spot in mode REST every workout except MOBILITY is at most EASY; with mode GENTLE no HARD.",
        "G4: never prescribe weights or weight increases; strength details live on the Strength page.",
        "G5: no two HARD days in a row; at most ${Guardrails.MAX_HARD_DAYS} HARD days a week, or ${Guardrails.MAX_HARD_DAYS_HIGH_LOAD} when the load ratio is " +
            "${ReadinessModel.SAFE_LOAD_MAX} or more.",
        "G6: at least one day without a workout (a MOBILITY session of at most ${Guardrails.MOBILITY_FREE_MINUTES} minutes is allowed).",
        "G7: every workout fits a free slot: no overlap with a busy interval or another workout, at least ${g.profile.bufferMinutes} minutes from busy intervals, " +
            "starting ${g.profile.earliest} or later and ending ${g.profile.latestEnd} or earlier.",
        "G8: plan the profile's fixed sessions exactly as given (date from the weekday, time, kind, minutes).",
        "G9: dates inside the week, ${PlannedMinutes.MIN} to ${PlannedMinutes.MAX} minutes (a fixed session of run, ride, swim or walk up to ${CoachProfile.MAX_ENDURANCE_MINUTES}), at most ${Guardrails.MAX_PER_DAY} workouts a day, nothing in the past.",
        "M1: a meal's recipeId is one of the recipes given; its slot is one of the profile's mealSlots; servings ${Guardrails.MIN_SERVINGS} to ${Guardrails.MAX_SERVINGS}; " +
            "never plan a meal in a slot the profile's fixedMeals already fill on that weekday (the person eats that every time).",
        "M2: the same recipe at most ${Guardrails.MAX_SAME_RECIPE} times a week.",
    )

    /** ADR 0051 H30: what the person reads first, in the Sunday message and above the week. The workouts stand under it, so it never lists them. */
    const val FOCUS_RULE = "focus tells the person why the week looks like this: at most two short sentences, about 110 characters together, no list of the workouts."

    fun draftSystem(language: String): String = """
        You are the training coach of one person. You plan their week of workouts in their free time and, when recipes are given, their meals.
        Deterministic rules guard the plan; you cannot overrule them, so follow every rule in the context's "rules" list. Respect the body signals:
        a hard call or an open spot means easier training. Prefer what the person usually does (history) and their fixed sessions.
        $SPORT_BUSY
        $FEEL_RULE
        $MEDICAL_RULE_PLANNER
        $PLAIN_WORDS_RULE
        Answer with one JSON object only, no prose, no code fence, in exactly this shape:
        {"focus": string, "workouts": [{"date": "YYYY-MM-DD", "kind": string, "title": string, "intensity": "EASY|NORMAL|HARD", "start": "HH:mm", "minutes": number, "why": string}], "restDays": ["YYYY-MM-DD"], "meals": [{"date": "YYYY-MM-DD", "slot": "BREAKFAST|LUNCH|DINNER|SNACK", "recipeId": string, "servings": number}]}
        "kind" is one of ${PlannedKind.entries.joinToString("|") { it.name }}. Times are local wall-clock times. Write focus, title and why in ${languageName(language)}, short and plain.
        $FOCUS_RULE
    """.trimIndent()

    fun draftUser(ctx: CoachContext): String =
        "Plan the week ${IsoWeeks.id(ctx.weekStart)} (${ctx.weekStart} to ${ctx.rules.weekEnd}). ${DayWords.sentence(ctx.signals.today)} The context follows as JSON.\n${ctx.toJson()}"

    fun repairUser(issues: List<String>, violations: List<Violation>): String = buildString {
        append("Your plan cannot be used as it is. Fix every item below and answer with the complete corrected JSON object only.\n")
        issues.forEach { append("- FORMAT: ").append(it).append('\n') }
        // A reply can be wrong in many places: list the first ones only, the prompt must stay small.
        violations.take(PlanParser.MAX_ISSUES).forEach { append("- ").append(it.id).append(": ").append(it.message).append('\n') }
    }

    val DRAFT_SCHEMA: String = MiniJson.write(
        mapOf(
            "type" to "object",
            "additionalProperties" to false,
            "required" to listOf("focus", "workouts", "restDays", "meals"),
            "properties" to mapOf(
                "focus" to mapOf("type" to "string"),
                "workouts" to mapOf(
                    "type" to "array",
                    "items" to mapOf(
                        "type" to "object",
                        "additionalProperties" to false,
                        "required" to listOf("date", "kind", "title", "intensity", "start", "minutes", "why"),
                        "properties" to mapOf(
                            "date" to mapOf("type" to "string"),
                            "kind" to mapOf("type" to "string", "enum" to PlannedKind.entries.map { it.name }),
                            "title" to mapOf("type" to "string"),
                            "intensity" to mapOf("type" to "string", "enum" to listOf("EASY", "NORMAL", "HARD")),
                            "start" to mapOf("type" to "string"),
                            "minutes" to mapOf("type" to "integer"),
                            "why" to mapOf("type" to "string"),
                        ),
                    ),
                ),
                "restDays" to mapOf("type" to "array", "items" to mapOf("type" to "string")),
                "meals" to mapOf(
                    "type" to "array",
                    "items" to mapOf(
                        "type" to "object",
                        "additionalProperties" to false,
                        "required" to listOf("date", "slot", "recipeId", "servings"),
                        "properties" to mapOf(
                            "date" to mapOf("type" to "string"),
                            "slot" to mapOf("type" to "string", "enum" to listOf("BREAKFAST", "LUNCH", "DINNER", "SNACK")),
                            "recipeId" to mapOf("type" to "string"),
                            "servings" to mapOf("type" to "integer"),
                        ),
                    ),
                ),
            ),
        ),
    )

    fun adjustSystem(language: String): String = """
        You are the training coach of one person. One planned workout no longer fits (the trigger is given). Propose ONE change to that workout.
        The deterministic rules in the context's "rules" list still apply to the changed workout. $FEEL_RULE $MEDICAL_RULE_PLANNER $PLAIN_WORDS_RULE Answer with one JSON object only, no prose:
        {"intensity": "EASY|NORMAL|HARD"|null, "kind": string|null, "start": "HH:mm"|null, "minutes": number|null, "rest": boolean, "why": string}
        A null field means unchanged; "rest": true turns the workout into a rest day. Write "why" in ${languageName(language)}, one short plain sentence.
    """.trimIndent()

    fun adjustUser(ctx: CoachContext, workout: PlanWorkout, trigger: ProposalTrigger): String =
        "Trigger ${trigger.name}. The workout: ${MiniJson.write(
            mapOf("date" to workout.date.toString(), "kind" to workout.kind.name, "intensity" to workout.intensity.name, "start" to workout.start.format(CoachContext.HHMM), "minutes" to workout.minutes),
        )}\n${DayWords.sentence(ctx.signals.today)} The context follows as JSON.\n${ctx.toJson()}"

    val ADJUST_SCHEMA: String = MiniJson.write(
        mapOf(
            "type" to "object",
            "additionalProperties" to false,
            "required" to listOf("intensity", "kind", "start", "minutes", "rest", "why"),
            "properties" to mapOf(
                "intensity" to mapOf("type" to listOf("string", "null"), "enum" to listOf("EASY", "NORMAL", "HARD", null)),
                "kind" to mapOf("type" to listOf("string", "null"), "enum" to PlannedKind.entries.map { it.name } + null),
                "start" to mapOf("type" to listOf("string", "null")),
                "minutes" to mapOf("type" to listOf("integer", "null")),
                "rest" to mapOf("type" to "boolean"),
                "why" to mapOf("type" to "string"),
            ),
        ),
    )
}
