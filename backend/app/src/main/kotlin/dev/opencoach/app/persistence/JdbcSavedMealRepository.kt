package dev.opencoach.app.persistence

import dev.opencoach.core.food.FoodSource
import dev.opencoach.core.food.FoodUnit
import dev.opencoach.core.food.SavedMeal
import dev.opencoach.core.food.SavedMealItem
import dev.opencoach.core.food.SavedMealNameTakenException
import dev.opencoach.core.food.port.SavedMealRepository
import dev.opencoach.core.model.UserId
import org.springframework.dao.DuplicateKeyException
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.math.BigDecimal
import java.sql.ResultSet
import java.time.Instant

/**
 * `food_saved_meal` and `food_saved_meal_item` (V60, ADR 0022 F36.4). Every statement names `user_id` itself (ADR 0019); nothing here touches
 * `food_entry`, and nothing logs a name. The unique index `(user_id, lower(name))` is the last word on a taken name
 * ([SavedMealNameTakenException]).
 */
@Repository
class JdbcSavedMealRepository(private val jdbc: NamedParameterJdbcTemplate) : SavedMealRepository {

    private val itemColumns = "id, meal_id, source, name, amount, unit, kcal, protein_g, carbs_g, fat_g, alcohol_g, product_code, recipe_id, portion_name, " +
        "portion_count, portion_nutrition::text AS portion_nutrition, own_product_id, own_snapshot::text AS own_snapshot, micros::text AS micros, nova_group, nova_source"

    private fun item(rs: ResultSet) = SavedMealItem(
        id = rs.getLong("id"),
        source = FoodSource.valueOf(rs.getString("source")),
        name = rs.getString("name"),
        amount = rs.getBigDecimal("amount").toDouble(),
        unit = checkNotNull(FoodUnit.ofWire(rs.getString("unit"))),
        kcal = rs.getBigDecimal("kcal").toDouble(),
        proteinG = rs.getBigDecimal("protein_g")?.toDouble(),
        carbsG = rs.getBigDecimal("carbs_g")?.toDouble(),
        fatG = rs.getBigDecimal("fat_g")?.toDouble(),
        alcoholG = rs.getBigDecimal("alcohol_g")?.toDouble(),
        productCode = rs.getString("product_code"),
        recipeId = rs.getString("recipe_id"),
        portionName = rs.getString("portion_name"),
        portionCount = rs.getBigDecimal("portion_count")?.toDouble(),
        portionNutrition = rs.getString("portion_nutrition")?.let(FoodEntryJson::portionNutrition),
        ownProductId = rs.longOrNull("own_product_id"),
        ownSnapshot = rs.getString("own_snapshot")?.let(FoodEntryJson::ownSnapshot),
        micros = MicrosJson.read(rs.getString("micros")),
        nova = FoodEntryJson.nova(rs.getInt("nova_group").takeUnless { rs.wasNull() }, rs.getString("nova_source")),
    )

    private data class MealRow(val id: Long, val name: String, val lastUsedAt: Instant?)

    private fun meals(sql: String, params: Map<String, Any?>, skipEmpty: Boolean = false): List<SavedMeal> {
        val rows = jdbc.query(sql, params) { rs, _ -> MealRow(rs.getLong("id"), rs.getString("name"), rs.instantOrNull("last_used_at")) }
        if (rows.isEmpty()) return emptyList()
        val userId = params.getValue("userId")
        val items = jdbc.query(
            "SELECT $itemColumns FROM food_saved_meal_item WHERE user_id = :userId AND meal_id IN (:ids) ORDER BY meal_id, position, id",
            mapOf("userId" to userId, "ids" to rows.map { it.id }),
        ) { rs, _ -> rs.getLong("meal_id") to item(rs) }.groupBy({ it.first }, { it.second })
        // The list runs two statements outside a transaction: a meal deleted in between has no items left and is not returned half empty.
        return rows.mapNotNull { row -> if (skipEmpty && items[row.id].isNullOrEmpty()) null else SavedMeal(row.id, row.name, items[row.id].orEmpty(), row.lastUsedAt) }
    }

    override fun list(userId: UserId): List<SavedMeal> = meals(
        "SELECT id, name, last_used_at FROM food_saved_meal WHERE user_id = :userId ORDER BY last_used_at DESC, id DESC",
        mapOf("userId" to userId.value),
        skipEmpty = true,
    )

    override fun find(userId: UserId, id: Long, forUpdate: Boolean): SavedMeal? = meals(
        "SELECT id, name, last_used_at FROM food_saved_meal WHERE user_id = :userId AND id = :id" + if (forUpdate) " FOR UPDATE" else "",
        mapOf("userId" to userId.value, "id" to id),
    ).firstOrNull()

    override fun byName(userId: UserId, name: String): SavedMeal? = meals(
        "SELECT id, name, last_used_at FROM food_saved_meal WHERE user_id = :userId AND lower(name) = lower(:name)",
        mapOf("userId" to userId.value, "name" to name.replace("\u0000", "")),
    ).firstOrNull()

    override fun count(userId: UserId): Int =
        jdbc.queryForObject("SELECT count(*) FROM food_saved_meal WHERE user_id = :userId", mapOf("userId" to userId.value), Int::class.java) ?: 0

    override fun lock(userId: UserId) {
        jdbc.queryForList("SELECT pg_advisory_xact_lock(:lock)", mapOf("lock" to LOCK_BASE + userId.value))
    }

    override fun insert(userId: UserId, name: String, items: List<SavedMealItem>, now: Instant): SavedMeal {
        val id = try {
            jdbc.queryForObject(
                "INSERT INTO food_saved_meal (user_id, name, created_at, updated_at, last_used_at) VALUES (:userId, :name, :now, :now, :now) RETURNING id",
                mapOf("userId" to userId.value, "name" to name.replace("\u0000", ""), "now" to now.toUtc()),
                Long::class.java,
            )
        } catch (_: DuplicateKeyException) {
            throw SavedMealNameTakenException()
        }
        insertItems(userId, checkNotNull(id), items)
        return checkNotNull(find(userId, id))
    }

    override fun replaceItems(userId: UserId, id: Long, name: String, items: List<SavedMealItem>, now: Instant): SavedMeal? {
        if (!rename(userId, id, name, now, used = true)) return null
        jdbc.update("DELETE FROM food_saved_meal_item WHERE user_id = :userId AND meal_id = :id", mapOf("userId" to userId.value, "id" to id))
        insertItems(userId, id, items)
        return find(userId, id)
    }

    override fun update(userId: UserId, id: Long, name: String, items: List<SavedMealItem>, now: Instant): SavedMeal? {
        if (!rename(userId, id, name, now, used = false)) return null
        jdbc.update(
            "DELETE FROM food_saved_meal_item WHERE user_id = :userId AND meal_id = :id AND id NOT IN (:keep)",
            mapOf("userId" to userId.value, "id" to id, "keep" to items.map { it.id }.ifEmpty { listOf(-1L) }),
        )
        items.forEachIndexed { position, item ->
            jdbc.update(
                """
                UPDATE food_saved_meal_item SET position = :position, amount = :amount, kcal = :kcal, protein_g = :protein, carbs_g = :carbs, fat_g = :fat,
                    alcohol_g = :alcohol, portion_count = :portionCount, micros = CAST(:micros AS jsonb)
                WHERE user_id = :userId AND meal_id = :mealId AND id = :id
                """.trimIndent(),
                itemValues(userId, id, position, item).addValue("id", item.id),
            )
        }
        return find(userId, id)
    }

    override fun delete(userId: UserId, id: Long): Boolean =
        jdbc.update("DELETE FROM food_saved_meal WHERE user_id = :userId AND id = :id", mapOf("userId" to userId.value, "id" to id)) > 0

    override fun markUsed(userId: UserId, id: Long, now: Instant) {
        jdbc.update(
            "UPDATE food_saved_meal SET last_used_at = :now WHERE user_id = :userId AND id = :id",
            mapOf("userId" to userId.value, "id" to id, "now" to now.toUtc()),
        )
    }

    private fun rename(userId: UserId, id: Long, name: String, now: Instant, used: Boolean): Boolean = try {
        jdbc.update(
            if (used) "UPDATE food_saved_meal SET name = :name, updated_at = :now, last_used_at = :now WHERE user_id = :userId AND id = :id"
            else "UPDATE food_saved_meal SET name = :name, updated_at = :now WHERE user_id = :userId AND id = :id",
            mapOf("userId" to userId.value, "id" to id, "name" to name.replace("\u0000", ""), "now" to now.toUtc()),
        ) > 0
    } catch (_: DuplicateKeyException) {
        throw SavedMealNameTakenException()
    }

    private fun itemValues(userId: UserId, mealId: Long, position: Int, i: SavedMealItem) = MapSqlParameterSource()
        .addValue("userId", userId.value).addValue("mealId", mealId).addValue("position", position).addValue("source", i.source.name)
        .addValue("name", i.name.replace("\u0000", "")).addValue("amount", BigDecimal.valueOf(i.amount)).addValue("unit", i.unit.wire)
        .addValue("kcal", BigDecimal.valueOf(i.kcal)).addValue("protein", i.proteinG?.let { BigDecimal.valueOf(it) })
        .addValue("carbs", i.carbsG?.let { BigDecimal.valueOf(it) }).addValue("fat", i.fatG?.let { BigDecimal.valueOf(it) })
        .addValue("alcohol", i.alcoholG?.let { BigDecimal.valueOf(it) }).addValue("productCode", i.productCode).addValue("recipeId", i.recipeId)
        .addValue("portionName", i.portionName).addValue("portionCount", i.portionCount?.let { BigDecimal.valueOf(it) })
        .addValue("portionNutrition", i.portionNutrition?.let(FoodEntryJson::portionNutritionJson))
        .addValue("ownProductId", i.ownProductId).addValue("ownSnapshot", i.ownSnapshot?.let(FoodEntryJson::ownSnapshotJson))
        .addValue("micros", MicrosJson.write(i.micros)).addValue("novaGroup", i.nova?.group).addValue("novaSource", i.nova?.source?.name)

    private fun insertItems(userId: UserId, mealId: Long, items: List<SavedMealItem>) {
        jdbc.batchUpdate(
            """
            INSERT INTO food_saved_meal_item (user_id, meal_id, position, source, name, amount, unit, kcal, protein_g, carbs_g, fat_g, alcohol_g, product_code,
                                              recipe_id, portion_name, portion_count, portion_nutrition, own_product_id, own_snapshot, micros, nova_group, nova_source)
            VALUES (:userId, :mealId, :position, :source, :name, :amount, :unit, :kcal, :protein, :carbs, :fat, :alcohol, :productCode,
                    :recipeId, :portionName, :portionCount, CAST(:portionNutrition AS jsonb), :ownProductId, CAST(:ownSnapshot AS jsonb), CAST(:micros AS jsonb),
                    :novaGroup, :novaSource)
            """.trimIndent(),
            items.mapIndexed { position, item -> itemValues(userId, mealId, position, item) }.toTypedArray(),
        )
    }

    private companion object {
        /** Advisory-lock namespace of the saved meals (the others: 21 to 27 billion, 28 the food copy, 29 the push evaluation, 30 the feedback). */
        const val LOCK_BASE = 31_000_000_000L
    }
}
