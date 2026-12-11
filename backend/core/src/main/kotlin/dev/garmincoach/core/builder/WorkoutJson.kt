package dev.garmincoach.core.builder

import dev.garmincoach.core.json.MiniJson
import java.math.BigDecimal

/**
 * The JSON form of steps: the model's tool arguments, the stored `steps` column and the stored card payloads share it, so a
 * step is read the same way everywhere. Reading is strict about shape (a wrong type is an [IllegalArgumentException]) and
 * loose about numbers (a number may arrive as text, as models do); the LIMITS are [WorkoutValidator]'s, not checked here.
 */
object WorkoutJson {
    fun toMap(s: WorkoutStep): Map<String, Any?> = linkedMapOf(
        "exerciseId" to s.exerciseId, "name" to s.name, "garmin" to s.garmin, "sets" to s.sets, "reps" to s.reps,
        "holdSeconds" to s.holdSeconds, "durationSeconds" to s.durationSeconds, "perSide" to s.perSide, "weightKg" to s.weightKg,
        "restSeconds" to s.restSeconds, "how" to s.how, "why" to s.why,
    )

    /** A person's or model's text as one clean line: control characters (a NUL cannot be stored) become spaces. */
    fun cleanText(text: String): String = text.replace(CONTROL, " ").trim()

    private val CONTROL = Regex("[\\p{Cntrl}]")

    fun toJson(steps: List<WorkoutStep>): String = MiniJson.write(steps.map(::toMap))

    /** @throws IllegalArgumentException when the text is not an array of steps. */
    fun stepsFromJson(json: String): List<WorkoutStep> {
        val parsed = try {
            MiniJson.parse(json)
        } catch (_: MiniJson.ParseException) {
            throw IllegalArgumentException("steps")
        }
        return stepsFrom(parsed as? List<*> ?: throw IllegalArgumentException("steps"))
    }

    fun stepsFrom(list: List<*>): List<WorkoutStep> = list.map { fromMap(it as? Map<*, *> ?: throw IllegalArgumentException("step")) }

    /** [clean] is applied to every text (the model's control characters); the stored form passes the identity. */
    fun fromMap(m: Map<*, *>, clean: (String) -> String = { it }): WorkoutStep {
        fun text(key: String): String? = when (val v = m[key]) {
            null -> null
            is String -> clean(v).takeIf { it.isNotEmpty() }
            else -> throw IllegalArgumentException(key)
        }
        return WorkoutStep(
            exerciseId = text("exerciseId"),
            name = text("name") ?: "",
            garmin = text("garmin"),
            sets = int(m["sets"]) ?: DEFAULT_SETS,
            reps = int(m["reps"]),
            holdSeconds = int(m["holdSeconds"]),
            durationSeconds = int(m["durationSeconds"]),
            perSide = when (val v = m["perSide"]) {
                null -> false
                is Boolean -> v
                else -> throw IllegalArgumentException("perSide")
            },
            weightKg = number(m["weightKg"])?.toDouble(),
            restSeconds = int(m["restSeconds"]) ?: 0,
            how = text("how"),
            why = text("why") ?: "",
        )
    }

    private fun number(raw: Any?): BigDecimal? = when (raw) {
        null -> null
        is BigDecimal -> raw
        is Number -> BigDecimal(raw.toString())
        is String -> raw.trim().replace(',', '.').takeUnless { it.isEmpty() || it == "null" }?.toBigDecimalOrNull() ?: throw IllegalArgumentException("number")
        else -> throw IllegalArgumentException("number")
    }

    /** A whole number; a fraction is refused (never rounded silently). */
    private fun int(raw: Any?): Int? = number(raw)?.intValueExact()

    private const val DEFAULT_SETS = 1
}
