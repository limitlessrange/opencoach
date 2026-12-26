package dev.opencoach.core.planner

import dev.opencoach.core.json.MiniJson
import dev.opencoach.core.model.cleanLine
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.MealSlot
import dev.opencoach.core.plan.PlanContent
import dev.opencoach.core.plan.PlanMeal
import dev.opencoach.core.plan.PlanSource
import dev.opencoach.core.plan.PlanWorkout
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.plan.ProposalChange
import dev.opencoach.core.plan.Words
import java.math.BigDecimal
import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalTime

/** [plan] is null when the reply is not a JSON object with a `workouts` array; [issues] lists every shape problem found. */
data class ParsedPlan(val plan: PlanContent?, val issues: List<String>)

/** A parsed ADJUST reply: [why] may be blank. */
data class ParsedChange(val change: ProposalChange, val why: String)

/** ADR 0021 section 3.3 step 3: core never trusts the model's JSON, it parses and validates every reply itself. */
object PlanParser {
    private const val MAX_FOCUS = 300
    private const val MAX_TITLE = 80
    private const val MAX_WHY = 400
    private const val MAX_RECIPE_ID = 64

    /** What is processed of one reply: more than this is ignored (model output is untrusted, ADR 0021 R24.5). */
    const val MAX_WORKOUTS = 14
    const val MAX_MEALS = 28
    const val MAX_ISSUES = 30

    fun parse(text: String, g: GuardrailInput): ParsedPlan {
        val root = MiniJson.parseObjectLeniently(text) ?: return ParsedPlan(null, listOf("the reply is not a JSON object"))
        val rawWorkouts = root["workouts"] as? List<*> ?: return ParsedPlan(null, listOf("\"workouts\" must be an array"))
        val issues = mutableListOf<String>()
        val workouts = rawWorkouts.take(MAX_WORKOUTS).mapIndexedNotNull { i, raw -> workout(i, raw, g.profile.language, issues) }
        if (rawWorkouts.size > MAX_WORKOUTS) issues += "at most $MAX_WORKOUTS workouts are read"
        (root["restDays"] as? List<*>)?.forEachIndexed { i, d -> if (date(d) == null) issues += "restDays[$i] is not a YYYY-MM-DD date" }
        val rawMeals = root["meals"] as? List<*> ?: emptyList<Any?>()
        val meals = rawMeals.take(MAX_MEALS).mapIndexedNotNull { i, raw -> meal(i, raw, g, issues) }
        if (rawMeals.size > MAX_MEALS) issues += "at most $MAX_MEALS meals are read"
        val focus = cleanLine((root["focus"] as? String).orEmpty()).take(MAX_FOCUS)
        return ParsedPlan(PlanContent(PlanSource.MODEL, null, focus, workouts, meals), issues.take(MAX_ISSUES))
    }

    private fun workout(i: Int, raw: Any?, language: String, issues: MutableList<String>): PlanWorkout? {
        val m = raw as? Map<*, *> ?: return null.also { issues += "workouts[$i] must be an object" }
        val date = date(m["date"])
        val kind = enumOf<PlannedKind>(m["kind"])
        val intensity = enumOf<Intensity>(m["intensity"])
        val start = time(m["start"])
        val minutes = int(m["minutes"])
        val problems = listOfNotNull(
            "date".takeIf { date == null }, "kind".takeIf { kind == null }, "intensity".takeIf { intensity == null },
            "start".takeIf { start == null }, "minutes".takeIf { minutes == null },
        )
        if (problems.isNotEmpty() || date == null || kind == null || intensity == null || start == null || minutes == null) {
            issues += "workouts[$i]: ${problems.joinToString()} missing or invalid (date YYYY-MM-DD, kind, intensity, start HH:mm, minutes)"
            return null
        }
        if (intensity == Intensity.REST) return null // a rest day is the absence of a workout
        return PlanWorkout(
            date = date, kind = kind, intensity = intensity, start = start, minutes = minutes,
            title = (m["title"] as? String)?.let { cleanLine(it) }?.take(MAX_TITLE)?.takeIf { it.isNotEmpty() } ?: Words.kind(kind, language),
            why = (m["why"] as? String)?.let { cleanLine(it) }?.take(MAX_WHY)?.takeIf { it.isNotEmpty() },
        )
    }

    private fun meal(i: Int, raw: Any?, g: GuardrailInput, issues: MutableList<String>): PlanMeal? {
        val m = raw as? Map<*, *> ?: return null.also { issues += "meals[$i] must be an object" }
        val date = date(m["date"])
        val slot = enumOf<MealSlot>(m["slot"])
        val recipeId = (m["recipeId"] as? String)?.let { cleanLine(it) }?.take(MAX_RECIPE_ID)
        val servings = int(m["servings"])
        if (date == null || slot == null || recipeId.isNullOrBlank() || servings == null) {
            issues += "meals[$i]: date YYYY-MM-DD, slot, recipeId and servings are required"
            return null
        }
        val recipe = g.recipes[recipeId]
        return PlanMeal(date = date, slot = slot, recipeId = recipeId, recipeName = recipe?.name.orEmpty(), kcalPerServing = recipe?.kcalPerServing, servings = servings)
    }

    /** The change of an ADJUST reply, or null when it is not a usable object. */
    fun parseChange(text: String): ParsedChange? {
        val root = MiniJson.parseObjectLeniently(text) ?: return null
        val intensityRaw = root["intensity"]
        val kindRaw = root["kind"]
        val startRaw = root["start"]
        val minutesRaw = root["minutes"]
        val intensity = enumOf<Intensity>(intensityRaw)
        val kind = enumOf<PlannedKind>(kindRaw)
        val start = time(startRaw)
        val minutes = int(minutesRaw)
        // A field that is present but not usable makes the whole reply unusable (never half a change).
        if ((intensityRaw != null && intensity == null) || (kindRaw != null && kind == null) ||
            (startRaw != null && start == null) || (minutesRaw != null && minutes == null)
        ) {
            return null
        }
        // A rest day is only that: kind, time and length next to it are ignored (R25.1).
        val change = if (root["rest"] == true) ProposalChange(rest = true) else ProposalChange(intensity, kind, start, minutes, false)
        return ParsedChange(change, cleanLine((root["why"] as? String).orEmpty()).take(MAX_WHY))
    }

    private fun date(v: Any?): LocalDate? = (v as? String)?.let { try { LocalDate.parse(it) } catch (_: DateTimeException) { null } }

    private fun time(v: Any?): LocalTime? = (v as? String)?.let { try { LocalTime.parse(it) } catch (_: DateTimeException) { null } }

    private fun int(v: Any?): Int? = (v as? BigDecimal)?.let { try { it.intValueExact() } catch (_: ArithmeticException) { null } }

    private inline fun <reified E : Enum<E>> enumOf(v: Any?): E? = (v as? String)?.let { s -> enumValues<E>().firstOrNull { it.name == s.trim().uppercase() } }
}
