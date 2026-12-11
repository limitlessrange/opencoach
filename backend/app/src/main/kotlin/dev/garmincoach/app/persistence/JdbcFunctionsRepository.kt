package dev.garmincoach.app.persistence

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.onboarding.ActiveFunctions
import dev.garmincoach.core.onboarding.DefaultsFrom
import dev.garmincoach.core.onboarding.FunctionName
import dev.garmincoach.core.onboarding.StoredFunctions
import dev.garmincoach.core.port.FunctionsRepository
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.time.Instant

/** `user_functions` of V46 (ADR 0033 sections 3, 8). Every statement names `user_id` itself (ADR 0019). */
@Repository
class JdbcFunctionsRepository(private val jdbc: NamedParameterJdbcTemplate) : FunctionsRepository {

    override fun find(userId: UserId): StoredFunctions? = jdbc.query(
        """
        SELECT week_on, food_on, weight_on, energy_on, week_chosen, food_chosen, weight_chosen, energy_chosen, defaults_from, fixed_at, updated_at
        FROM user_functions WHERE user_id = :userId
        """.trimIndent(),
        mapOf("userId" to userId.value),
    ) { rs, _ ->
        StoredFunctions(
            active = ActiveFunctions(
                week = rs.getBoolean("week_on"), food = rs.getBoolean("food_on"), weight = rs.getBoolean("weight_on"), energy = rs.getBoolean("energy_on"),
            ),
            weekChosen = rs.getBoolean("week_chosen"),
            foodChosen = rs.getBoolean("food_chosen"),
            weightChosen = rs.getBoolean("weight_chosen"),
            energyChosen = rs.getBoolean("energy_chosen"),
            defaultsFrom = DefaultsFrom.valueOf(rs.getString("defaults_from")),
            fixedAt = checkNotNull(rs.instantOrNull("fixed_at")),
            updatedAt = checkNotNull(rs.instantOrNull("updated_at")),
        )
    }.firstOrNull()

    override fun insertIfAbsent(userId: UserId, row: StoredFunctions): Boolean = jdbc.update(
        """
        INSERT INTO user_functions (user_id, week_on, food_on, weight_on, energy_on, week_chosen, food_chosen, weight_chosen, energy_chosen, defaults_from, fixed_at, updated_at)
        VALUES (:userId, :week, :food, :weight, :energy, :weekChosen, :foodChosen, :weightChosen, :energyChosen, :defaultsFrom, :fixedAt, :updatedAt)
        ON CONFLICT (user_id) DO NOTHING
        """.trimIndent(),
        mapOf(
            "userId" to userId.value, "week" to row.active.week, "food" to row.active.food, "weight" to row.active.weight, "energy" to row.active.energy,
            "weekChosen" to row.weekChosen, "foodChosen" to row.foodChosen, "weightChosen" to row.weightChosen, "energyChosen" to row.energyChosen,
            "defaultsFrom" to row.defaultsFrom.name, "fixedAt" to row.fixedAt.toUtc(), "updatedAt" to row.updatedAt.toUtc(),
        ),
    ) > 0

    override fun set(userId: UserId, function: FunctionName, on: Boolean, at: Instant): Boolean {
        val prefix = when (function) { // fixed names, never user input
            FunctionName.WEEK -> "week"
            FunctionName.FOOD -> "food"
            FunctionName.WEIGHT -> "weight"
            FunctionName.ENERGY -> "energy"
        }
        return jdbc.update(
            "UPDATE user_functions SET ${prefix}_on = :on, ${prefix}_chosen = true, updated_at = :at WHERE user_id = :userId",
            mapOf("userId" to userId.value, "on" to on, "at" to at.toUtc()),
        ) > 0
    }
}
