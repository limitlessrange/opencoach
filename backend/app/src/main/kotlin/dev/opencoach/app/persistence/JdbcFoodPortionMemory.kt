package dev.opencoach.app.persistence

import dev.opencoach.core.food.FoodUnit
import dev.opencoach.core.model.UserId
import dev.opencoach.core.food.port.FoodPortionMemory
import dev.opencoach.core.food.port.RememberedPortion
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.math.BigDecimal
import java.time.Instant

/** `food_portion_memory` (V33, ADR 0030): what one portion of a food weighs or holds for one person. Every statement names `user_id` (ADR 0019). */
@Repository
class JdbcFoodPortionMemory(private val jdbc: NamedParameterJdbcTemplate) : FoodPortionMemory {

    override fun recall(userId: UserId, foodKeys: Collection<String>): List<RememberedPortion> {
        if (foodKeys.isEmpty()) return emptyList()
        return jdbc.query(
            "SELECT food_key, portion_name, size, unit, updated_at FROM food_portion_memory WHERE user_id = :userId AND food_key IN (:keys) ORDER BY updated_at DESC",
            mapOf("userId" to userId.value, "keys" to foodKeys.toList()),
        ) { rs, _ ->
            RememberedPortion(
                rs.getString("food_key"), rs.getString("portion_name"), rs.getBigDecimal("size").toDouble(),
                checkNotNull(FoodUnit.ofWire(rs.getString("unit"))), checkNotNull(rs.instantOrNull("updated_at")),
            )
        }
    }

    override fun remember(userId: UserId, foodKey: String, portionName: String, amount: Double, unit: FoodUnit, now: Instant) {
        jdbc.update(
            """
            INSERT INTO food_portion_memory (user_id, food_key, portion_name, size, unit, updated_at) VALUES (:userId, :key, :portion, :size, :unit, :now)
            ON CONFLICT (user_id, food_key, portion_name) DO UPDATE SET size = EXCLUDED.size, unit = EXCLUDED.unit, updated_at = EXCLUDED.updated_at
            """.trimIndent(),
            mapOf(
                "userId" to userId.value, "key" to foodKey.replace("\u0000", ""), "portion" to portionName, "size" to BigDecimal.valueOf(amount),
                "unit" to unit.wire, "now" to now.toUtc(),
            ),
        )
    }
}
