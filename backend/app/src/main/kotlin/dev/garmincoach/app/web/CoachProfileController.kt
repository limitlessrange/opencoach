package dev.garmincoach.app.web

import com.fasterxml.jackson.annotation.JsonIgnore
import com.fasterxml.jackson.annotation.JsonSetter
import dev.garmincoach.core.builder.WorkoutService
import dev.garmincoach.core.planner.Guardrails
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.food.EstimatedItem
import dev.garmincoach.core.food.FoodUnit
import dev.garmincoach.core.planner.CoachProfile
import dev.garmincoach.core.planner.FixedMeal
import dev.garmincoach.core.planner.FixedMeals
import dev.garmincoach.core.planner.CoachProfileService
import dev.garmincoach.core.planner.FixedSession
import dev.garmincoach.core.planner.Intensity
import dev.garmincoach.core.planner.InvalidProfileException
import dev.garmincoach.core.planner.PlannedKind
import dev.garmincoach.core.planner.WeightDirection
import dev.garmincoach.core.port.MealSlot
import jakarta.servlet.http.HttpServletRequest
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/** `fixedSessions[].weekday` uses `java.time.DayOfWeek` names (ADR 0021 R17). Enums travel as text so a bad value is INVALID_PROFILE. */
data class FixedSessionBody(val weekday: String?, val start: String?, val minutes: Int?, val kind: String?, val intensity: String?, val title: String?) {
    /**
     * ADR 0026 section 4: the person's workout this session plans. An ABSENT field keeps the link the stored session of the same
     * weekday and start has (a client that does not know the field must not unlink it); `null` removes it. The setter records that
     * the field was sent.
     */
    var workoutId: Long? = null
        @JsonSetter("workoutId") set(value) {
            field = value
            workoutIdSent = true
        }

    @get:JsonIgnore
    var workoutIdSent: Boolean = false
        private set
}

/** ADR 0022 F15.1: one item of a fixed meal. Numbers and the unit travel loosely so that a bad one is INVALID_PROFILE `fixedMeals`. */
data class FixedMealItemBody(
    val name: String?,
    val amount: Double?,
    val unit: String?,
    val kcal: Double?,
    val proteinG: Double? = null,
    val carbsG: Double? = null,
    val fatG: Double? = null,
    /** ADR 0022 F27: absent = null (no alcohol). */
    val alcoholG: Double? = null,
    /**
     * ADR 0041 V15: `{id: number}` for exactly this item's amount; absent or null = none known. Travels loosely (any JSON) and is cleaned with
     * `MicroBounds.clean`: an unknown id, a bad or out-of-bound value is dropped, never INVALID_PROFILE.
     */
    val micros: Any? = null,
    /**
     * ADR 0042 section 6: `{group, source}`; absent or null = unknown. Travels loosely (any JSON) and is cleaned with `Nova.of`: an unreadable
     * value is dropped, never INVALID_PROFILE.
     */
    val nova: Any? = null,
)

/** ADR 0022 F15.1/F15.2: [id] is empty for a new meal (the server assigns it); `weekdays` use `DayOfWeek` names. */
data class FixedMealBody(val id: String?, val slot: String?, val name: String?, val weekdays: List<String>?, val items: List<FixedMealItemBody>?)

data class FixedMealItemResponse(
    val name: String,
    val amount: Double,
    val unit: String,
    val kcal: Double,
    val proteinG: Double?,
    val carbsG: Double?,
    val fatG: Double?,
    val alcoholG: Double? = null,
    /** ADR 0041 V15: `{id: number}` of known values for this item's amount; null = none known. */
    val micros: Map<String, Double>? = null,
    /** ADR 0042: the NOVA group of the item's food and its source; null = unknown. */
    val nova: NovaResponse? = null,
)

/** [madeFrom] is server-set and read-only (ADR 0022 F15.4); a PUT ignores it. */
data class FixedMealResponse(
    val id: String,
    val slot: String,
    val name: String,
    val weekdays: List<String>,
    val items: List<FixedMealItemResponse>,
    val madeFrom: LocalDate?,
    /** Server-set, read-only (F15.9): the meal applies to dates from this day on. */
    val since: LocalDate?,
)

/** `PUT /api/coach/profile`: every field of section 5; `setupDismissedAt` is read-only and ignored. A missing language keeps the stored one. */
data class CoachProfileBody(
    val enabled: Boolean?,
    val intakeDone: Boolean?,
    val goalText: String?,
    val weightGoalKg: Double?,
    val weightGoalDate: String?,
    val sessionsPerWeek: Int?,
    val fixedSessions: List<FixedSessionBody>?,
    val earliest: String?,
    val latestEnd: String?,
    val bufferMinutes: Int?,
    val mealSlots: List<String>?,
    val dislikes: String?,
    val notes: String?,
    val language: String?,
    val weightPaceKgPerWeek: Double? = null,
    /** ADR 0022 F15.2: absent keeps the stored list (an older client never clears it); an empty list removes every fixed meal. */
    val fixedMeals: List<FixedMealBody>? = null,
    /** ADR 0022 F22: absent keeps the stored switch (an older client never turns it off). */
    val carbGuide: Boolean? = null,
    /**
     * ADR 0022 F25 (design D80 section 7): ISO weekdays 1-7, distinct, any order; `[]` = no plan. Absent or null keeps the stored days
     * (an older client never clears them). Any JSON value is read (A8.4: also a string, a number or an object), so that anything but a
     * list of distinct whole numbers 1-7 is INVALID_PROFILE `weighDays`, never a generic unreadable body.
     */
    val weighDays: Any? = null,
) {
    /**
     * ADR 0022 F23: `LOSE`, `HOLD`, `GAIN` or `null` (not chosen). ABSENT = an older client: the stored direction is kept, and a
     * `weightPaceKgPerWeek` it sends is read by the old rules ([CoachProfile.withPaceOfOldClient]). The setter records that the field was sent
     * (an explicit `null` is "not chosen"). Text, so that a name that is none of the three is INVALID_PROFILE `weightPace`.
     */
    var weightDirection: String? = null
        @JsonSetter("weightDirection") set(value) {
            field = value
            weightDirectionSent = true
        }

    @get:JsonIgnore
    var weightDirectionSent: Boolean = false
        private set
}

data class FixedSessionResponse(val weekday: String, val start: String, val minutes: Int, val kind: String, val intensity: String, val title: String, val workoutId: Long? = null)

data class CoachProfileResponse(
    val enabled: Boolean,
    val intakeDone: Boolean,
    val goalText: String,
    val weightGoalKg: Double?,
    val weightGoalDate: LocalDate?,
    val sessionsPerWeek: Int?,
    val fixedSessions: List<FixedSessionResponse>,
    val earliest: String,
    val latestEnd: String,
    val bufferMinutes: Int,
    val mealSlots: List<String>,
    val dislikes: String,
    val notes: String,
    val language: String,
    val weightPaceKgPerWeek: Double,
    val setupDismissedAt: Instant?,
    val fixedMeals: List<FixedMealResponse>,
    /** ADR 0022 F22: the carb guide switch (off by default). */
    val carbGuide: Boolean,
    /** ADR 0022 F23: `LOSE`, `HOLD`, `GAIN` or null = not chosen (computed as HOLD). [weightPaceKgPerWeek] is its pace. */
    val weightDirection: String? = null,
    /** ADR 0022 F25: the planned weigh days, ISO 1 (Monday) to 7, sorted; `[]` = no plan. */
    val weighDays: List<Int> = emptyList(),
)

internal fun CoachProfile.toResponse() = CoachProfileResponse(
    enabled, intakeDone, goalText, weightGoalKg, weightGoalDate, sessionsPerWeek,
    fixedSessions.map { FixedSessionResponse(it.weekday.name, it.start.clockTime(), it.minutes, it.kind.name, it.intensity.name, it.title, it.workoutId) },
    earliest.clockTime(), latestEnd.clockTime(), bufferMinutes, mealSlots.map { it.name }, dislikes, notes, language, weightPaceKgPerWeek, setupDismissedAt,
    fixedMeals.map { m ->
        FixedMealResponse(
            m.id, m.slot.name, m.name, m.weekdays.map { it.name },
            m.items.map { FixedMealItemResponse(it.name, it.amount, it.unit.wire, it.kcal, it.proteinG, it.carbsG, it.fatG, it.alcoholG, it.micros?.wire(), it.nova.toResponse()) },
            m.madeFrom, m.since,
        )
    },
    carbGuide,
    weightDirection?.name,
    weighDays.map { it.value }.sorted(),
)

/** ADR 0021 section 5 and 9. Turning `enabled` on is the section 0 opt-in. */
@RestController
@RequestMapping("/api/coach/profile")
class CoachProfileController(private val service: CoachProfileService, private val workouts: WorkoutService) {

    @GetMapping
    fun profile(request: HttpServletRequest): CoachProfileResponse = service.profile(request.userId()).toResponse()

    @PutMapping
    fun save(@RequestBody body: CoachProfileBody, request: HttpServletRequest): CoachProfileResponse {
        val userId = request.userId()
        val stored = service.profile(userId)
        return service.save(userId, body.toProfile(userId, stored)).toResponse()
    }

    private fun CoachProfileBody.toProfile(userId: UserId, stored: CoachProfile): CoachProfile = try {
        CoachProfile(
            enabled = enabled ?: invalid(),
            intakeDone = intakeDone ?: invalid(),
            goalText = goalText.orEmpty(),
            weightGoalKg = weightGoalKg,
            weightGoalDate = weightGoalDate?.let { LocalDate.parse(it) },
            sessionsPerWeek = sessionsPerWeek,
            fixedSessions = (fixedSessions ?: invalid()).map { it.toSession(userId, stored) },
            earliest = LocalTime.parse(earliest ?: invalid()),
            latestEnd = LocalTime.parse(latestEnd ?: invalid()),
            bufferMinutes = bufferMinutes ?: invalid(),
            mealSlots = (mealSlots ?: invalid()).map { MealSlot.valueOf(it) },
            dislikes = dislikes.orEmpty(),
            notes = notes.orEmpty(),
            language = language ?: stored.language,
            weightPaceKgPerWeek = stored.weightPaceKgPerWeek,
            weightDirection = stored.weightDirection,
            fixedMeals = fixedMeals?.map { it.toMeal() } ?: stored.fixedMeals,
            carbGuide = carbGuide ?: stored.carbGuide,
            weighDays = weighDays?.let(::weighDaysOf) ?: stored.weighDays,
        ).withWeightOf(this)
    } catch (_: DateTimeException) {
        invalid()
    } catch (_: IllegalArgumentException) {
        invalid()
    }

    /**
     * ADR 0022 F23 (this profile still holds the stored direction and pace): a body with a direction sets it (the stored pace stays when it
     * is allowed for it, a pace in the body wins); an older body without one keeps the direction and reads the pace by the old rules.
     * Pairs that do not go together are refused by [CoachProfile.validated] (INVALID_PROFILE `weightPace`).
     */
    private fun CoachProfile.withWeightOf(body: CoachProfileBody): CoachProfile {
        val pace = body.weightPaceKgPerWeek
        if (!body.weightDirectionSent) return if (pace == null) this else withPaceOfOldClient(pace)
        val direction = body.weightDirection?.let { WeightDirection.parse(it) ?: throw InvalidProfileException("The weight direction is not known", "weightPace") }
        val moved = withDirection(direction)
        return if (pace == null) moved else moved.copy(weightPaceKgPerWeek = pace)
    }

    private fun FixedSessionBody.toSession(userId: UserId, stored: CoachProfile): FixedSession {
        val day = DayOfWeek.valueOf(weekday ?: invalid())
        val time = LocalTime.parse(start ?: invalid())
        val linked = if (workoutIdSent) workoutId else stored.fixedSessions.firstOrNull { it.weekday == day && it.start == time }?.workoutId
        val workout = linked?.let { workouts.find(userId, it) }
        // ADR 0026 B9: a link the person's stored profile had, to a workout that is gone now, is dropped (a stale form is no error);
        // any other id that is not the person's own workout is refused.
        if (linked != null && workout == null && stored.fixedSessions.none { it.workoutId == linked }) invalid()
        val form = FixedSession(
            weekday = day,
            start = time,
            minutes = minutes ?: invalid(),
            kind = PlannedKind.valueOf(kind ?: invalid()),
            intensity = Intensity.valueOf(intensity ?: invalid()),
            title = title.orEmpty(),
            workoutId = workout?.id,
        )
        // A linked session takes name, length and kind from the workout: a stale form never writes old values back.
        return if (workout == null) form else WorkoutService.plannedKind(workout.kind).let { linkedKind ->
            form.copy(minutes = workout.minutes.coerceIn(Guardrails.MIN_MINUTES, CoachProfile.maxMinutes(linkedKind)), kind = linkedKind, title = workout.name)
        }
    }

    /** A fixed meal that cannot be read is INVALID_PROFILE with `field: "fixedMeals"` (ADR 0022 F15.2). */
    private fun FixedMealBody.toMeal(): FixedMeal = try {
        FixedMeal(
            id = id.orEmpty(),
            slot = MealSlot.valueOf(slot ?: badMeals()),
            name = FixedMeals.cleanName(name ?: badMeals()),
            weekdays = (weekdays ?: badMeals()).map { DayOfWeek.valueOf(it) },
            items = (items ?: badMeals()).map {
                EstimatedItem(
                    it.name ?: badMeals(), it.amount ?: badMeals(), FoodUnit.ofWire(it.unit ?: badMeals()) ?: badMeals(), it.kcal ?: badMeals(),
                    it.proteinG, it.carbsG, it.fatG, alcoholG = it.alcoholG, micros = microsOf(it.micros), nova = novaOf(it.nova),
                )
            },
        )
    } catch (_: IllegalArgumentException) {
        badMeals()
    }

    /** ADR 0022 F25: whole numbers 1-7, each at most once; anything else is INVALID_PROFILE with `field: "weighDays"`. */
    private fun weighDaysOf(raw: Any): Set<DayOfWeek> {
        val values = raw as? List<*> ?: throw InvalidProfileException("The weigh days have a value that is out of range", "weighDays")
        val days = values.map { value ->
            val day = (value as? Int)?.takeIf { it in 1..DayOfWeek.entries.size }
                ?: throw InvalidProfileException("The weigh days have a value that is out of range", "weighDays")
            DayOfWeek.of(day)
        }
        if (days.size != days.toSet().size) throw InvalidProfileException("The weigh days have a value that is out of range", "weighDays")
        return days.toSet()
    }

    private fun badMeals(): Nothing = throw InvalidProfileException("The fixed meals have a value that is out of range", "fixedMeals")

    private fun invalid(): Nothing = throw InvalidProfileException("The profile has a value that is out of range")
}
