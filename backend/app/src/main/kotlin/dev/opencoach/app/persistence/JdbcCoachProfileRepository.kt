package dev.opencoach.app.persistence

import dev.opencoach.app.coach.SetupDismissals
import dev.opencoach.core.food.EstimatedItem
import dev.opencoach.core.food.FoodUnit
import dev.opencoach.core.food.Nova
import dev.opencoach.core.food.NovaSource
import dev.opencoach.core.json.MiniJson
import dev.opencoach.core.model.UserId
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.food.FixedMeal
import dev.opencoach.core.profile.FixedSession
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.profile.port.CoachProfileRepository
import dev.opencoach.core.plan.MealSlot
import dev.opencoach.core.weight.WeightDirection
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/** `coach_profile` of V16 (ADR 0021 section 5). Every statement names `user_id` itself (ADR 0019). */
@Repository
class JdbcCoachProfileRepository(private val jdbc: NamedParameterJdbcTemplate) : CoachProfileRepository, SetupDismissals {

    override fun find(userId: UserId): CoachProfile? = jdbc.query(
        """
        SELECT enabled, intake_done, goal_text, weight_goal_kg, weight_goal_date, sessions_per_week, fixed_sessions::text AS fixed_sessions,
               earliest, latest_end, buffer_minutes, meal_slots, dislikes, notes, language, setup_dismissed_at, weight_pace_kg_per_week,
               fixed_meals::text AS fixed_meals, carb_guide, weight_direction, weigh_days
        FROM coach_profile WHERE user_id = :userId
        """.trimIndent(),
        mapOf("userId" to userId.value),
    ) { rs, _ ->
        CoachProfile(
            enabled = rs.getBoolean("enabled"),
            intakeDone = rs.getBoolean("intake_done"),
            goalText = rs.getString("goal_text"),
            weightGoalKg = rs.getBigDecimal("weight_goal_kg")?.toDouble(),
            weightGoalDate = rs.localDateOrNull("weight_goal_date"),
            sessionsPerWeek = rs.intOrNull("sessions_per_week"),
            fixedSessions = fixedSessions(rs.getString("fixed_sessions")),
            earliest = checkNotNull(rs.getObject("earliest", LocalTime::class.java)),
            latestEnd = checkNotNull(rs.getObject("latest_end", LocalTime::class.java)),
            bufferMinutes = rs.getInt("buffer_minutes"),
            mealSlots = (rs.getArray("meal_slots")?.array as? Array<*>)?.filterIsInstance<String>()?.map { MealSlot.valueOf(it) }.orEmpty(),
            dislikes = rs.getString("dislikes"),
            notes = rs.getString("notes"),
            language = rs.getString("language"),
            weightPaceKgPerWeek = rs.getBigDecimal("weight_pace_kg_per_week").toDouble(),
            setupDismissedAt = rs.instantOrNull("setup_dismissed_at"),
            fixedMeals = fixedMeals(rs.getString("fixed_meals")),
            carbGuide = rs.getBoolean("carb_guide"),
            weightDirection = WeightDirection.parse(rs.getString("weight_direction")),
            weighDays = (rs.getArray("weigh_days")?.array as? Array<*>).orEmpty().map { DayOfWeek.of((it as Number).toInt()) }.toSet(),
        )
    }.firstOrNull()

    override fun save(userId: UserId, profile: CoachProfile, now: Instant) {
        jdbc.update(
            """
            INSERT INTO coach_profile (user_id, enabled, intake_done, goal_text, weight_goal_kg, weight_goal_date, sessions_per_week, fixed_sessions,
                                       earliest, latest_end, buffer_minutes, meal_slots, dislikes, notes, language, weight_pace_kg_per_week, fixed_meals,
                                       carb_guide, weight_direction, weigh_days, updated_at)
            VALUES (:userId, :enabled, :intakeDone, :goal, :weightKg, :weightDate, :sessions, CAST(:fixed AS jsonb),
                    :earliest, :latestEnd, :buffer, :slots, :dislikes, :notes, :language, :pace, CAST(:fixedMeals AS jsonb), :carbGuide, :direction,
                    CAST(:weighDays AS smallint[]), :now)
            ON CONFLICT (user_id) DO UPDATE SET
                enabled = EXCLUDED.enabled, intake_done = EXCLUDED.intake_done, goal_text = EXCLUDED.goal_text,
                weight_goal_kg = EXCLUDED.weight_goal_kg, weight_goal_date = EXCLUDED.weight_goal_date,
                sessions_per_week = EXCLUDED.sessions_per_week, fixed_sessions = EXCLUDED.fixed_sessions,
                earliest = EXCLUDED.earliest, latest_end = EXCLUDED.latest_end, buffer_minutes = EXCLUDED.buffer_minutes,
                meal_slots = EXCLUDED.meal_slots, dislikes = EXCLUDED.dislikes, notes = EXCLUDED.notes,
                language = EXCLUDED.language, weight_pace_kg_per_week = EXCLUDED.weight_pace_kg_per_week,
                fixed_meals = EXCLUDED.fixed_meals, carb_guide = EXCLUDED.carb_guide, weight_direction = EXCLUDED.weight_direction,
                weigh_days = EXCLUDED.weigh_days, updated_at = EXCLUDED.updated_at
            """.trimIndent(),
            mapOf(
                "userId" to userId.value, "enabled" to profile.enabled, "intakeDone" to profile.intakeDone, "goal" to profile.goalText,
                "weightKg" to profile.weightGoalKg?.let { BigDecimal.valueOf(it) }, "weightDate" to profile.weightGoalDate,
                "sessions" to profile.sessionsPerWeek, "fixed" to fixedSessionsJson(profile.fixedSessions),
                "earliest" to profile.earliest, "latestEnd" to profile.latestEnd, "buffer" to profile.bufferMinutes,
                "slots" to profile.mealSlots.map { it.name }.toTypedArray(), "dislikes" to profile.dislikes, "notes" to profile.notes,
                "language" to profile.language, "pace" to BigDecimal.valueOf(profile.weightPaceKgPerWeek), "fixedMeals" to fixedMealsJson(profile.fixedMeals),
                "carbGuide" to profile.carbGuide, "direction" to profile.weightDirection?.name,
                "weighDays" to weighDaysLiteral(profile.weighDays), "now" to now.toUtc(),
            ),
        )
    }

    override fun patch(userId: UserId, profile: CoachProfile, fields: Set<String>, now: Instant) {
        val values = mapOf<String, Pair<String, Any?>>(
            "goalText" to ("goal_text = :goalText" to profile.goalText),
            "weightGoalKg" to ("weight_goal_kg = :weightGoalKg" to profile.weightGoalKg?.let { BigDecimal.valueOf(it) }),
            "weightGoalDate" to ("weight_goal_date = :weightGoalDate" to profile.weightGoalDate),
            "sessionsPerWeek" to ("sessions_per_week = :sessionsPerWeek" to profile.sessionsPerWeek),
            "fixedSessions" to ("fixed_sessions = CAST(:fixedSessions AS jsonb)" to fixedSessionsJson(profile.fixedSessions)),
            "earliest" to ("earliest = :earliest" to profile.earliest),
            "latestEnd" to ("latest_end = :latestEnd" to profile.latestEnd),
            "bufferMinutes" to ("buffer_minutes = :bufferMinutes" to profile.bufferMinutes),
            "mealSlots" to ("meal_slots = :mealSlots" to profile.mealSlots.map { it.name }.toTypedArray()),
            "dislikes" to ("dislikes = :dislikes" to profile.dislikes),
            "notes" to ("notes = :notes" to profile.notes),
            "intakeDone" to ("intake_done = :intakeDone" to profile.intakeDone),
            "weightPaceKgPerWeek" to ("weight_pace_kg_per_week = :weightPaceKgPerWeek" to BigDecimal.valueOf(profile.weightPaceKgPerWeek)),
            "fixedMeals" to ("fixed_meals = CAST(:fixedMeals AS jsonb)" to fixedMealsJson(profile.fixedMeals)),
            "carbGuide" to ("carb_guide = :carbGuide" to profile.carbGuide),
            "weightDirection" to ("weight_direction = :weightDirection" to profile.weightDirection?.name),
            "weighDays" to ("weigh_days = CAST(:weighDays AS smallint[])" to weighDaysLiteral(profile.weighDays)),
        )
        // F23: a direction change may move the pace with it, and the table checks the pair: both are written, in one statement.
        val written = if ("weightDirection" in fields) fields + "weightPaceKgPerWeek" else fields
        val chosen = values.filterKeys { it in written } // a name outside the whitelist (enabled, language ...) is never written
        if (chosen.isEmpty()) return
        val set = (chosen.values.map { it.first } + "updated_at = :now").joinToString(", ")
        jdbc.update(
            "UPDATE coach_profile SET $set WHERE user_id = :userId",
            chosen.mapValues { it.value.second } + mapOf("userId" to userId.value, "now" to now.toUtc()),
        )
    }

    override fun saveLanguage(userId: UserId, language: String, now: Instant) {
        jdbc.update(
            """
            INSERT INTO coach_profile (user_id, language, updated_at) VALUES (:userId, :language, :now)
            ON CONFLICT (user_id) DO UPDATE SET language = EXCLUDED.language, updated_at = EXCLUDED.updated_at
            """.trimIndent(),
            mapOf("userId" to userId.value, "language" to language, "now" to now.toUtc()),
        )
    }

    /** `setup_dismissed_at` (ADR 0021 R15.4): the user does not want the first-time setup offered again. Creates the row with defaults when there is none. */
    override fun dismissSetup(userId: UserId, now: Instant) {
        jdbc.update(
            """
            INSERT INTO coach_profile (user_id, setup_dismissed_at, updated_at) VALUES (:userId, :now, :now)
            ON CONFLICT (user_id) DO UPDATE SET setup_dismissed_at = EXCLUDED.setup_dismissed_at, updated_at = EXCLUDED.updated_at
            """.trimIndent(),
            mapOf("userId" to userId.value, "now" to now.toUtc()),
        )
    }

    /** ADR 0022 F25: the weigh days as a Postgres array literal of ISO numbers, distinct and sorted (`{1,3,5}`; `{}` = no plan). */
    private fun weighDaysLiteral(days: Set<DayOfWeek>): String = days.map { it.value }.sorted().joinToString(",", "{", "}")

    private fun fixedMealsJson(meals: List<FixedMeal>): String = MiniJson.write(
        meals.map { m ->
            mapOf(
                "id" to m.id, "slot" to m.slot.name, "name" to m.name, "madeFrom" to m.madeFrom?.toString(), "since" to m.since?.toString(), "weekdays" to m.weekdays.map { it.name },
                "items" to m.items.map {
                    linkedMapOf<String, Any?>(
                        "name" to it.name, "amount" to it.amount, "unit" to it.unit.wire, "kcal" to it.kcal, "proteinG" to it.proteinG, "carbsG" to it.carbsG, "fatG" to it.fatG,
                        "alcoholG" to it.alcoholG,
                    ).also { item ->
                        MicrosJson.embed(it.micros)?.let { micros -> item["micros"] = micros } // ADR 0041 V15: absent = none known
                        it.nova?.let { nova -> item["nova"] = linkedMapOf("group" to nova.group, "source" to nova.source.name) } // ADR 0042: absent = unknown
                    }
                },
            )
        },
    )

    /** `{"group": 4, "source": "ESTIMATE"}` of a stored fixed meal item through [Nova.of]; anything unreadable is unknown. */
    private fun novaFromStored(value: Any?): Nova? {
        val map = value as? Map<*, *> ?: return null
        val source = NovaSource.entries.firstOrNull { it.name == map["source"] } ?: return null
        return Nova.of(map["group"], source)
    }

    private fun fixedMeals(json: String?): List<FixedMeal> {
        val list = json?.let { MiniJson.parse(it) } as? List<*> ?: return emptyList()
        return list.mapNotNull { raw ->
            val m = raw as? Map<*, *> ?: return@mapNotNull null
            fun number(item: Map<*, *>, key: String) = (item[key] as? BigDecimal)?.toDouble()
            FixedMeal(
                id = m["id"] as String,
                slot = MealSlot.valueOf(m["slot"] as String),
                name = m["name"] as String,
                madeFrom = (m["madeFrom"] as? String)?.let { LocalDate.parse(it) },
                since = (m["since"] as? String)?.let { LocalDate.parse(it) },
                weekdays = (m["weekdays"] as List<*>).map { DayOfWeek.valueOf(it as String) },
                items = (m["items"] as List<*>).map { i ->
                    val item = i as Map<*, *>
                    EstimatedItem(
                        item["name"] as String, checkNotNull(number(item, "amount")), checkNotNull(FoodUnit.ofWire(item["unit"] as String)),
                        checkNotNull(number(item, "kcal")), number(item, "proteinG"), number(item, "carbsG"), number(item, "fatG"),
                        alcoholG = number(item, "alcoholG"),
                        micros = MicrosJson.fromValue(item["micros"]), // held to the bounds again; a bad stored key is ignored
                        nova = novaFromStored(item["nova"]), // ADR 0042: a bad stored value reads as unknown
                    )
                },
            )
        }
    }

    private fun fixedSessionsJson(sessions: List<FixedSession>): String = MiniJson.write(
        sessions.map {
            // ADR 0026 section 4: `workoutId` is stored only when the session points to one of the person's workouts.
            linkedMapOf<String, Any?>(
                "weekday" to it.weekday.name, "start" to it.start.toString(), "minutes" to it.minutes, "kind" to it.kind.name, "intensity" to it.intensity.name, "title" to it.title,
            ).also { m -> it.workoutId?.let { id -> m["workoutId"] = id } }
        },
    )

    private fun fixedSessions(json: String?): List<FixedSession> {
        val list = json?.let { MiniJson.parse(it) } as? List<*> ?: return emptyList()
        return list.mapNotNull { raw ->
            val m = raw as? Map<*, *> ?: return@mapNotNull null
            FixedSession(
                weekday = DayOfWeek.valueOf(m["weekday"] as String),
                start = LocalTime.parse(m["start"] as String),
                minutes = (m["minutes"] as BigDecimal).toInt(),
                kind = PlannedKind.valueOf(m["kind"] as String),
                intensity = Intensity.valueOf(m["intensity"] as String),
                title = m["title"] as? String ?: "",
                workoutId = (m["workoutId"] as? BigDecimal)?.toLong(),
            )
        }
    }
}
