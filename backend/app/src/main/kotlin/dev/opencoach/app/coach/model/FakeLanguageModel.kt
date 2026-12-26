package dev.opencoach.app.coach.model

import dev.opencoach.app.outbound.OutsideCalls
import dev.opencoach.core.chat.ChatPrompts
import dev.opencoach.core.chat.DailyNotePrompts
import dev.opencoach.core.food.EstimatePrompts
import dev.opencoach.core.food.FoodFacts
import dev.opencoach.core.json.MiniJson
import dev.opencoach.core.shared.LanguageModel
import dev.opencoach.core.shared.ModelMessage
import dev.opencoach.core.shared.ModelPurpose
import dev.opencoach.core.shared.ModelReply
import dev.opencoach.core.shared.ModelRequest
import dev.opencoach.core.shared.ModelStatus
import dev.opencoach.core.shared.ModelStop
import dev.opencoach.core.shared.ModelUsage
import dev.opencoach.core.shared.ToolCall
import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/**
 * ADR 0021 section 1, provider `fake` (the stub stack and demos): deterministic, no network. It reads the context JSON
 * that the planner prompts carry, plans a week of up to three workouts (and meals when recipes exist) in the free time
 * around the calendar, and answers the chat from a small script, including an intake turn that saves with
 * `update_profile`. The guardrails of core still judge everything it says.
 */
class FakeLanguageModel : LanguageModel {
    override val status: ModelStatus = ModelStatus.AVAILABLE

    /** ADR 0029: the stub stack's model "reads" a photo like the text (it ignores the pixels), so the photo flow can be tried without a key. */
    override val acceptsImages: Boolean = true

    override fun complete(request: ModelRequest): ModelReply {
        OutsideCalls.refuseInsideTransaction("the language model") // a stand-in obeys the rule of the real one, or the stub stack hides the mistake
        val reply = when (request.purpose) {
            ModelPurpose.DRAFT_WEEK, ModelPurpose.REPAIR_WEEK -> text(week(request))
            ModelPurpose.ADJUST -> text(adjust(request))
            ModelPurpose.CHAT -> chat(request)
            ModelPurpose.ESTIMATE_FOOD -> text(if (request.system == FoodFacts.SYSTEM) facts() else estimate(request))
            ModelPurpose.DAILY_NOTE -> text(dailyNote(request))
        }
        return reply.copy(usage = usage(request, reply))
    }

    /** ADR 0043 section 1: counts like a provider would report them, about one token per four characters of what went in and came out (counts only, no text kept). */
    private fun usage(request: ModelRequest, reply: ModelReply): ModelUsage {
        val sent = request.system.length + request.messages.sumOf(::length) +
            request.tools.sumOf { it.name.length + it.description.length + it.parametersSchema.length }
        val received = (reply.text?.length ?: 0) + reply.toolCalls.sumOf { it.argumentsJson.length }
        return ModelUsage("fake", (sent / CHARS_PER_TOKEN).toLong(), (received / CHARS_PER_TOKEN).toLong())
    }

    private fun length(message: ModelMessage): Int = when (message) {
        is ModelMessage.User -> message.text.length
        is ModelMessage.Assistant -> (message.text?.length ?: 0) + message.toolCalls.sumOf { it.argumentsJson.length }
        is ModelMessage.ToolResult -> message.json.length
    }

    /** ADR 0027 section 9: a fixed synthetic note per part of day, Dutch unless the prompt asks for English. No claims, no numbers. */
    private fun dailyNote(request: ModelRequest): String {
        val en = ENGLISH in request.system
        val part = request.system.substringAfter(DailyNotePrompts.PART_MARK, "").substringBefore('.')
        // ADR 0027 N8: the question the context asks for, as the real model puts it last, so the stub stack shows the answer buttons.
        val question = if (ASK_FEEL !in request.system) "" else if (en) " How did your last workout go?" else " Hoe ging je laatste training?"
        return dayNote(part, en) + question
    }

    private fun dayNote(part: String, en: Boolean): String {
        return when (part) {
            "EVENING" ->
                if (en) "A calm evening: today's session is behind you and your food was in order. Tomorrow a short, easy start is enough."
                else "Een rustige avond: de training van vandaag zit erop en je eten was op orde. Morgen is een korte, rustige start genoeg."
            "AFTERNOON" ->
                if (en) "The day is going well so far. Keep your food steady this afternoon and leave room for the session that is still planned."
                else "De dag loopt tot nu toe goed. Eet vanmiddag rustig door en hou ruimte voor de training die nog gepland staat."
            else ->
                if (en) "Today asks for a calm start. Do the planned session at an easy pace and keep an eye on how your body feels."
                else "Vandaag vraagt om een rustige start. Doe de geplande training op een makkelijk tempo en let op hoe je lijf aanvoelt."
        }
    }

    /** ADR 0041 V19: the facts of the first item of a food card, so the stub stack shows vitamins and a NOVA group on what the coach logs. */
    private fun facts(): String = MiniJson.write(
        mapOf(
            "items" to listOf(
                mapOf("n" to 1, "micros" to listOf(mapOf("id" to "fibre", "amount" to 4.5), mapOf("id" to "calcium", "amount" to 320)), "nova" to 3),
            ),
        ),
    )

    /**
     * ADR 0022 section 9: a fixed answer for the stub stack, whatever the description says: two sound items and one that S1
     * must drop (an energy balance that does not add up), so the clients' "dropped" path shows too.
     */
    private fun estimate(request: ModelRequest): String {
        val en = request.system == EstimatePrompts.system("en") || request.system == EstimatePrompts.photoSystem("en")
        fun item(
            name: String, amount: Int, unit: String, kcal: Int, protein: Int, carbs: Int, fat: Int, portion: Map<String, Any?>? = null, count: Int? = null,
            micros: List<Map<String, Any?>> = emptyList(), nova: Int? = null,
        ) = mapOf("name" to name, "amount" to amount, "unit" to unit, "kcal" to kcal, "protein" to protein, "carbs" to carbs, "fat" to fat, "alcohol" to null, "micros" to micros) +
            (if (portion != null) mapOf("portion" to portion, "count" to count) else emptyMap()) +
            (if (nova != null) mapOf("nova" to nova) else emptyMap())
        // ADR 0022 F27: a drink with alcohol keeps its carbs, so the clients' stub stack shows the alcohol part (half a litre of 5 % beer).
        val described = request.messages.filterIsInstance<ModelMessage.User>().joinToString(" ") { it.text }.lowercase()
        if (BEER.containsMatchIn(described)) {
            return MiniJson.write(
                mapOf("items" to listOf(mapOf("name" to "Pils", "amount" to 500, "unit" to "ml", "kcal" to 215, "protein" to 2.5, "carbs" to 18, "fat" to 0, "alcohol" to 19.7))),
            )
        }
        return MiniJson.write(
            mapOf(
                "items" to listOf(
                    // ADR 0041: the bread carries micros the way a model sends them (list of id/amount pairs), with two the server must clean
                    // away: calcium 99999 mg is above the per-item bound, `vitaminZ` is not a nutrient. The cheese carries none.
                    item(
                        if (en) "Wholemeal bread" else "Volkorenbrood", 70, "g", 170, 7, 30, 2,
                        micros = listOf(
                            mapOf("id" to "fibre", "amount" to 5.0), mapOf("id" to "vitaminB1", "amount" to 0.2),
                            mapOf("id" to "calcium", "amount" to 99999), mapOf("id" to "vitaminZ", "amount" to 3),
                        ),
                        // ADR 0042: the bread has a model NOVA group (4), the cheese one the parser must clean away (7 = unknown), the bar none at all.
                        nova = 4,
                    ),
                    // ADR 0030: the cheese is counted in plakjes (2 x 20 g), so the clients' stub stack shows the count stepper
                    item(if (en) "Cheese" else "Kaas", 40, "g", 160, 10, 0, 13, mapOf("name" to "plakje", "grams" to 20, "ml" to null), 2, nova = 7),
                    item(if (en) "Mystery bar" else "Mysterieuze reep", 1, "serving", 100, 50, 50, 50),
                ),
            ),
        )
    }

    private fun text(json: String) = ModelReply(json, emptyList(), ModelStop.END)

    // ------------------------------------------------------------------------------------------------ the week

    private fun context(request: ModelRequest): Map<String, Any?>? {
        val first = request.messages.filterIsInstance<ModelMessage.User>().firstOrNull()?.text ?: return null
        val json = first.substringAfter(CONTEXT_MARK, "").ifEmpty { return null }
        return MiniJson.parseObjectLeniently(json)
    }

    private fun week(request: ModelRequest): String {
        val ctx = context(request) ?: return MiniJson.write(mapOf("focus" to "", "workouts" to emptyList<Any>(), "restDays" to emptyList<Any>(), "meals" to emptyList<Any>()))
        val from = LocalDate.parse(ctx.map("week").string("from"))
        val today = LocalDate.parse(ctx.map("today").string("date"))
        val profile = ctx.map("profile")
        val earliest = LocalTime.parse(profile.string("earliest"))
        val latestEnd = LocalTime.parse(profile.string("latestEnd"))
        val buffer = profile.int("bufferMinutes")
        val calm = ctx.map("body").list("openSpots").isNotEmpty() || ctx.map("body")["weekVerdict"] == "WATCH"
        val intensity = if (calm) "EASY" else "NORMAL"
        val busy = ctx.list("calendar").map { it as Map<*, *> }.associate { day ->
            LocalDate.parse(day["date"] as String) to Pair(
                day["allDayBusy"] == true,
                (day["busy"] as List<*>).map { b -> LocalTime.parse((b as Map<*, *>)["start"] as String) to LocalTime.parse(b["end"] as String) },
            )
        }

        val workouts = mutableListOf<Map<String, Any?>>()
        val fixedDays = mutableSetOf<LocalDate>()
        for (f in profile.list("fixedSessions").map { it as Map<*, *> }) {
            val date = from.plusDays((DayOfWeek.valueOf(f["weekday"] as String).value - 1).toLong())
            if (date < today) continue
            fixedDays += date
            workouts += workout(date, f["kind"] as String, f["title"] as String, f["intensity"] as String, f["start"] as String, (f["minutes"] as BigDecimal).toInt(), "Je vaste training.")
        }
        val kinds = listOf(Triple("STRENGTH", "Kracht", 45), Triple("RUN", "Hardlopen", 40), Triple("WALK", "Wandelen", 30))
        var next = 0
        for (offset in listOf(1, 3, 5)) {
            val date = from.plusDays(offset.toLong())
            if (date <= today || date in fixedDays || next >= kinds.size) continue
            val (kind, title, minutes) = kinds[next]
            val start = freeStart(earliest, latestEnd, buffer, minutes, busy[date]) ?: continue
            workouts += workout(date, kind, title, intensity, start.toString(), minutes, "Past in je vrije tijd en bij je herstel.")
            next++
        }

        val meals = mutableListOf<Map<String, Any?>>()
        val recipes = ctx.list("recipes").map { (it as Map<*, *>)["id"] as String }
        val slots = profile.list("mealSlots").map { it as String }
        if (recipes.isNotEmpty()) {
            for (slot in slots.take(1)) {
                val days = (0L..6L).map { from.plusDays(it) }.filter { it > today }
                days.take(minOf(4, 2 * recipes.size)).forEachIndexed { i, d ->
                    meals += mapOf("date" to d.toString(), "slot" to slot, "recipeId" to recipes[i % recipes.size], "servings" to 2)
                }
            }
        }
        return MiniJson.write(mapOf("focus" to "Een rustige week met een paar vaste momenten.", "workouts" to workouts, "restDays" to emptyList<Any>(), "meals" to meals))
    }

    private fun workout(date: LocalDate, kind: String, title: String, intensity: String, start: String, minutes: Int, why: String) = mapOf(
        "date" to date.toString(), "kind" to kind, "title" to title, "intensity" to intensity, "start" to start, "minutes" to minutes, "why" to why,
    )

    /** The first quarter of an hour inside the allowed hours that is clear of the busy intervals and their buffer; evenings first. */
    private fun freeStart(earliest: LocalTime, latestEnd: LocalTime, buffer: Int, minutes: Int, day: Pair<Boolean, List<Pair<LocalTime, LocalTime>>>?): LocalTime? {
        if (day?.first == true) return null
        val first = (earliest.toSecondOfDay() / 60 + 14) / 15 * 15
        val last = latestEnd.toSecondOfDay() / 60 - minutes
        val candidates = (first..last step 15).map { LocalTime.of(it / 60, it % 60) }
        val evening = candidates.filter { it >= LocalTime.of(17, 30) } + candidates.filter { it < LocalTime.of(17, 30) }
        return evening.firstOrNull { start ->
            val s = start.toSecondOfDay() / 60
            val e = s + minutes
            day?.second.orEmpty().none { (bs, be) -> s < be.toSecondOfDay() / 60 + buffer && e > bs.toSecondOfDay() / 60 - buffer }
        }
    }

    private fun adjust(request: ModelRequest): String {
        val text = request.messages.filterIsInstance<ModelMessage.User>().firstOrNull()?.text.orEmpty()
        val workout = MiniJson.parseObjectLeniently(text.substringAfter("The workout: ").substringBefore('\n'))
        val lowered = when (workout?.get("intensity")) {
            "HARD" -> "NORMAL"
            "NORMAL" -> "EASY"
            else -> null
        }
        val change = mapOf("intensity" to lowered, "kind" to null, "start" to null, "minutes" to null, "rest" to (lowered == null), "why" to "Even rustiger aan, zodat je plan past bij vandaag.")
        return MiniJson.write(change)
    }

    // ------------------------------------------------------------------------------------------------ the chat

    private fun chat(request: ModelRequest): ModelReply {
        val en = ENGLISH in request.system
        val last = request.messages.last()
        if (last is ModelMessage.ToolResult) return afterCheckinRead(request, last, en) ?: ModelReply(afterTools(request, en), emptyList(), ModelStop.END)
        val said = (last as? ModelMessage.User)?.text.orEmpty()
        if (said == ChatPrompts.OPEN) { // ADR 0021 R37.6: the opening of the intake
            return ModelReply(
                if (en) "Hi, I'm your coach. I'd like to get to know you first: what is your main goal, and how many times a week do you want to train?"
                else "Hoi, ik ben je coach. Ik wil je eerst leren kennen: wat is je belangrijkste doel, en hoe vaak per week wil je trainen?",
                emptyList(), ModelStop.END,
            )
        }
        if (said.startsWith(ChatPrompts.CHECKIN_OPEN)) { // ADR 0025 A10.1: the opening of the check-in asks a fixed question
            return ModelReply(
                if (en) "Quick check: how are you feeling this morning, and how is your back doing?"
                else "Even checken: hoe voel je je vanochtend, en hoe gaat het met je rug?",
                emptyList(), ModelStop.END,
            )
        }
        val lower = said.lowercase()
        return when {
            // ADR 0025 A10: how the person feels goes through the check-in; read what is open first (then fill_checkin, see [afterCheckinRead]).
            FEELING.containsMatchIn(lower) -> calls(ToolCall("fake-1", "get_checkin", "{}"))
            // The intake first: an answer that names a meal slot ("ontbijt") is an answer, not food that was eaten.
            ChatPrompts.INTAKE_OPEN in request.system -> calls(
                ToolCall("fake-1", "update_profile", MiniJson.write(mapOf("field" to "goalText", "value" to said.take(MAX_GOAL)))),
                ToolCall("fake-2", "update_profile", MiniJson.write(mapOf("field" to "intakeDone", "value" to "true"))),
            )
            // ADR 0026: the scripted consult of the stub: a focus and a mobility workout, as a pair of cards (the real model asks first).
            "stijf" in lower || "mobiliteit" in lower || "stiff" in lower || "mobility" in lower -> calls(
                ToolCall("fake-1", "set_focus", MiniJson.write(consultFocus(en))),
                ToolCall("fake-2", "propose_workout", MiniJson.write(consultWorkout(en))),
            )
            // ADR 0025: food the person ate goes through log_food (a card). "gegeten" contains "eten", so this comes before the recipes.
            "breakfast" in lower || "ontbijt" in lower || "gegeten" in lower -> calls(ToolCall("fake-1", "log_food", MiniJson.write(BREAKFAST)))
            "week" in lower || "plan" in lower -> calls(ToolCall("fake-1", "get_week", "{}"))
            "gewicht" in lower || "weight" in lower -> calls(ToolCall("fake-1", "get_weight_trend", "{}"))
            "recept" in lower || "eten" in lower || "recipe" in lower -> calls(ToolCall("fake-1", "search_recipes", MiniJson.write(mapOf("query" to ""))))
            else -> ModelReply(if (en) "I'm your demo coach. Ask me about your week, your weight or your recipes." else "Ik ben je democoach. Vraag me naar je week, je gewicht of je recepten.", emptyList(), ModelStop.END)
        }
    }

    /**
     * "moe, rug gaat beter": after get_checkin the stub fills in what it can map: "moe"/"tired" is energy 2 while the energy is open,
     * "beter"/"better" answers BETTER for the open follow-up of a back part. Nothing to map: it asks.
     */
    private fun afterCheckinRead(request: ModelRequest, result: ModelMessage.ToolResult, en: Boolean): ModelReply? {
        if (result.name != "get_checkin") return null
        val said = request.messages.filterIsInstance<ModelMessage.User>().lastOrNull()?.text.orEmpty().lowercase()
        if (!FEELING.containsMatchIn(said)) return null
        val questions = MiniJson.parseObjectLeniently(result.json)?.map("questions") ?: emptyMap()
        val args = linkedMapOf<String, Any?>()
        if (TIRED.containsMatchIn(said) && questions["energyOpen"] == true) args["energy"] = 2
        if (BETTER.containsMatchIn(said)) {
            val back = questions.list("followUps").map { it as Map<*, *> }.firstOrNull { (it["part"] as? String)?.contains("back") == true }
            if (back != null) args["spots"] = listOf(mapOf("part" to back["part"], "answer" to "BETTER"))
        }
        if (args.isEmpty()) {
            return ModelReply(if (en) "Is that tired or empty? And which spot do you mean?" else "Bedoel je moe of leeg? En welke plek bedoel je?", emptyList(), ModelStop.END)
        }
        return calls(ToolCall("fake-2", "fill_checkin", MiniJson.write(args)))
    }

    private fun calls(vararg calls: ToolCall) = ModelReply(null, calls.toList(), ModelStop.TOOL_CALLS)

    private fun afterTools(request: ModelRequest, en: Boolean): String {
        val results = request.messages.takeLastWhile { it !is ModelMessage.User }.filterIsInstance<ModelMessage.ToolResult>()
        if (results.any { it.name == "propose_workout" && it.isError }) {
            return if (en) "I couldn't put that workout together right now; tell me more about what feels stiff." else "Ik kon daar nu geen workout van maken; vertel me meer over wat stijf voelt."
        }
        return when (results.firstOrNull()?.name) {
            "set_focus" -> if (en) "I've prepared a focus and a short mobility workout for it: tap the cards to keep them." else "Ik heb een focus en een korte mobiliteitsworkout klaargezet: tik op de kaarten om ze te bewaren."
            "update_profile" -> if (en) "Thanks, I've prepared that for your profile: tap the card to save it." else "Bedankt, ik heb het klaargezet voor je profiel: tik op de kaart om het op te slaan."
            "fill_checkin" -> if (en) "I've prepared your check-in: tap the card to save it." else "Ik heb je check-in klaargezet: tik op de kaart om hem op te slaan."
            "log_food" -> if (en) "I've prepared that for your food log: tap the card to add it." else "Ik heb het klaargezet voor je voedsellogboek: tik op de kaart om het toe te voegen."
            "get_week" -> {
                val days = MiniJson.parseObjectLeniently(results.first().json)?.get("days") as? List<*> ?: emptyList<Any>()
                val count = days.sumOf { ((it as? Map<*, *>)?.get("workouts") as? List<*>)?.size ?: 0 }
                if (en) "You have $count workouts planned this week." else "Je hebt deze week $count trainingen gepland."
            }
            "get_weight_trend" -> if (en) "Your weight is in the weight view; keep weighing in." else "Je gewicht staat bij Gewicht; blijf je wegen."
            "search_recipes" -> if (en) "Here are some recipes from your Mealie." else "Hier zijn wat recepten uit je Mealie."
            else -> if (en) "Done." else "Klaar."
        }
    }

    private fun consultFocus(en: Boolean): Map<String, Any?> = mapOf(
        "topic" to (if (en) "Stiff shoulders and hips" else "Stijve schouders en heupen"),
        "conclusion" to (if (en) "Mobility work twice a week that seeks the end of your range should loosen them."
        else "Twee keer per week mobiliteit die het einde van je bereik opzoekt, moet ze losmaken."),
        "reviewInDays" to 14,
    )

    /** Library steps (ids of the curated set) and one step of the coach's own, so that the stub shows both kinds. */
    private fun consultWorkout(en: Boolean): Map<String, Any?> {
        fun step(id: String, reps: Int?, hold: Int?, sets: Int, perSide: Boolean, why: String) = mapOf(
            "exerciseId" to id, "sets" to sets, "reps" to reps, "holdSeconds" to hold, "perSide" to perSide, "restSeconds" to REST_SECONDS, "why" to why,
        )
        return mapOf(
            "name" to (if (en) "Loosen up: shoulders and hips" else "Losmaken: schouders en heupen"),
            "kind" to "MOBILITY",
            "minutes" to CONSULT_MINUTES,
            "steps" to listOf(
                // None of these loads the knee, the hamstrings or the quadriceps: the stub's own seed may have a knee spot (ADR 0026 B8).
                step("Knee_Across_The_Body", null, 20, 2, true, if (en) "Opens the hip and the side of the back." else "Opent je heup en de zijkant van je rug."),
                step("Standing_Hip_Circles", 10, null, 2, true, if (en) "Takes the hip through its whole range." else "Laat je heup door het hele bereik bewegen."),
                step("Arm_Circles", 12, null, 2, false, if (en) "Warms up the shoulder joints." else "Warmt je schoudergewrichten op."),
                step("Shoulder_Stretch", null, 20, 2, true, if (en) "Gives the shoulder room at the end of its range." else "Geeft je schouder ruimte aan het einde van het bereik."),
                mapOf(
                    "name" to (if (en) "Wall slide" else "Wandoefening voor je schouders"), "sets" to 2, "reps" to 8, "restSeconds" to REST_SECONDS,
                    "how" to (if (en) "Stand with your back against a wall and slide your arms up and down along it, keeping elbows and wrists against the wall."
                    else "Sta met je rug tegen een muur en schuif je armen langs de muur omhoog en omlaag; hou je ellebogen en polsen tegen de muur."),
                    "why" to (if (en) "Gives the shoulder blades room to move." else "Geeft je schouderbladen ruimte om te bewegen."),
                ),
            ),
        )
    }

    private fun Map<String, Any?>.map(key: String): Map<String, Any?> {
        @Suppress("UNCHECKED_CAST")
        return this[key] as? Map<String, Any?> ?: emptyMap()
    }

    private fun Map<String, Any?>.list(key: String): List<Any?> = this[key] as? List<*> ?: emptyList<Any?>()

    private fun Map<String, Any?>.string(key: String): String = this[key] as? String ?: error("The context has no $key")

    private fun Map<String, Any?>.int(key: String): Int = (this[key] as? BigDecimal)?.toInt() ?: error("The context has no $key")

    override fun toString() = "FakeLanguageModel"

    private companion object {
        const val CHARS_PER_TOKEN = 4
        /** The key in the note's context (ADR 0027 N6.2), not the word in the rule about it. */
        const val ASK_FEEL = "\"askFeel\":{"
        const val CONTEXT_MARK = "The context follows as JSON.\n"
        const val ENGLISH = "Answer in English"
        const val MAX_GOAL = 400
        val BEER = Regex("bier|beer")
        val TIRED = Regex("\\b(moe|tired)\\b")
        val BETTER = Regex("\\b(beter|better)\\b")
        val FEELING = Regex("\\b(moe|tired)\\b")
        const val REST_SECONDS = 20
        const val CONSULT_MINUTES = 25

        /** A fixed breakfast that passes S1 (4 x 16 + 4 x 38 + 9 x 10 = 306 against 320 kcal). */
        val BREAKFAST: Map<String, Any?> = mapOf(
            "slot" to "BREAKFAST",
            "items" to listOf(mapOf("name" to "Brood met kaas", "amount" to 2, "unit" to "serving", "kcal" to 320, "proteinG" to 16, "carbsG" to 38, "fatG" to 10)),
        )
    }
}
