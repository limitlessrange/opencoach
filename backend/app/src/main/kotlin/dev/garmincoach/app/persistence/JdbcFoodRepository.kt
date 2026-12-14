package dev.garmincoach.app.persistence

import dev.garmincoach.app.food.OffMicros
import dev.garmincoach.app.food.OffNova
import dev.garmincoach.core.food.Nova
import dev.garmincoach.core.food.NovaSource
import dev.garmincoach.core.food.FoodEntry
import dev.garmincoach.core.food.FoodProduct
import dev.garmincoach.core.food.FoodSlot
import dev.garmincoach.core.food.FoodSource
import dev.garmincoach.core.food.FoodUnit
import dev.garmincoach.core.food.GarminTotals
import dev.garmincoach.core.food.MealRef
import dev.garmincoach.core.food.MealSkips
import dev.garmincoach.core.food.NewFoodEntry
import dev.garmincoach.core.food.OwnSnapshot
import dev.garmincoach.core.food.Per100
import dev.garmincoach.core.food.PortionNutrition
import dev.garmincoach.core.json.MiniJson
import dev.garmincoach.core.food.StoredProduct
import dev.garmincoach.core.model.RawJson
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.planner.MealieSync
import dev.garmincoach.core.planner.PlanMeal
import dev.garmincoach.core.port.FoodRepository
import dev.garmincoach.core.port.MealSlot
import dev.garmincoach.core.port.PlannedMealQueries
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.math.BigDecimal
import java.sql.ResultSet
import java.time.Instant
import java.time.LocalDate

/**
 * `food_entry` (V21), `food_day` and `food_product` (V22) of ADR 0022. Every statement on a user table names `user_id`
 * itself (ADR 0019); `food_product` is the one global table (OFF data only, no user).
 */
@Repository
class JdbcFoodRepository(private val jdbc: NamedParameterJdbcTemplate) : FoodRepository {

    private val columns = "id, calendar_date, slot, source, name, amount, unit, kcal, protein_g, carbs_g, fat_g, product_code, recipe_id, planned_meal_id, hidden, invalid, fixed_meal_id, portion_name, portion_count, portion_nutrition::text AS portion_nutrition, alcohol_g, own_product_id, own_snapshot::text AS own_snapshot, micros::text AS micros, nova_group, nova_source"

    private fun entry(rs: ResultSet) = FoodEntry(
        id = rs.getLong("id"),
        date = checkNotNull(rs.localDateOrNull("calendar_date")),
        slot = FoodSlot.valueOf(rs.getString("slot")),
        source = FoodSource.valueOf(rs.getString("source")),
        name = rs.getString("name"),
        amount = rs.getBigDecimal("amount").toDouble(),
        unit = checkNotNull(FoodUnit.ofWire(rs.getString("unit"))),
        kcal = rs.getBigDecimal("kcal")?.toDouble(),
        proteinG = rs.getBigDecimal("protein_g")?.toDouble(),
        carbsG = rs.getBigDecimal("carbs_g")?.toDouble(),
        fatG = rs.getBigDecimal("fat_g")?.toDouble(),
        productCode = rs.getString("product_code"),
        recipeId = rs.getString("recipe_id"),
        plannedMealId = rs.longOrNull("planned_meal_id"),
        hidden = rs.getBoolean("hidden"),
        invalid = rs.getBoolean("invalid"),
        fixedMealId = rs.getString("fixed_meal_id"),
        portionName = rs.getString("portion_name"),
        portionCount = rs.getBigDecimal("portion_count")?.toDouble(),
        portionNutrition = rs.getString("portion_nutrition")?.let(::portionNutrition),
        alcoholG = rs.getBigDecimal("alcohol_g")?.toDouble(),
        ownProductId = rs.longOrNull("own_product_id"),
        ownSnapshot = rs.getString("own_snapshot")?.let(::ownSnapshot),
        micros = MicrosJson.read(rs.getString("micros")), // ADR 0041: held to the bounds again; a bad stored key is ignored
        nova = novaOf(rs.getInt("nova_group").takeUnless { rs.wasNull() }, rs.getString("nova_source")),
    )

    /** ADR 0042: group and source are both set or both null (V57's CHECK); an unknown source reads as unknown. */
    private fun novaOf(group: Int?, source: String?): Nova? {
        val parsed = NovaSource.entries.firstOrNull { it.name == source } ?: return null
        return Nova.of(group, parsed)
    }

    /** `{unit, brand, per100: {kcal, proteinG, carbsG, fatG, alcoholG}}` of V41; null when it cannot be read (the entry then edits as any invalid source). */
    private fun ownSnapshot(json: String): OwnSnapshot? {
        val map = MiniJson.parse(json) as? Map<*, *> ?: return null
        val per = map["per100"] as? Map<*, *> ?: return null
        fun number(key: String) = (per[key] as? BigDecimal)?.toDouble()
        return OwnSnapshot(
            FoodUnit.ofWire(map["unit"] as? String ?: return null) ?: return null, map["brand"] as? String,
            Per100(number("kcal") ?: return null, number("proteinG"), number("carbsG"), number("fatG"), number("alcoholG")),
        )
    }

    private fun ownSnapshotJson(s: OwnSnapshot): String = MiniJson.write(
        linkedMapOf(
            "unit" to s.unit.wire, "brand" to s.brand,
            "per100" to linkedMapOf("kcal" to s.per100.kcal, "proteinG" to s.per100.proteinG, "carbsG" to s.per100.carbsG, "fatG" to s.per100.fatG, "alcoholG" to s.per100.alcoholG),
        ),
    )

    private fun portionNutrition(json: String): PortionNutrition? {
        val map = MiniJson.parse(json) as? Map<*, *> ?: return null
        fun number(key: String) = (map[key] as? BigDecimal)?.toDouble()
        return PortionNutrition(number("kcal") ?: return null, number("proteinG"), number("carbsG"), number("fatG"), number("alcoholG"), MicrosJson.fromValue(map["micros"]))
    }

    override fun entries(userId: UserId, date: LocalDate): List<FoodEntry> = jdbc.query(
        "SELECT $columns FROM food_entry WHERE user_id = :userId AND calendar_date = :date ORDER BY id",
        mapOf("userId" to userId.value, "date" to date),
    ) { rs, _ -> entry(rs) }

    override fun entry(userId: UserId, id: Long, forUpdate: Boolean): FoodEntry? = jdbc.query(
        "SELECT $columns FROM food_entry WHERE user_id = :userId AND id = :id" + if (forUpdate) " FOR UPDATE" else "",
        mapOf("userId" to userId.value, "id" to id),
    ) { rs, _ -> entry(rs) }.firstOrNull()

    /** The `micros` key is written only when the portion has some (absent = none known, ADR 0041). */
    private fun portionNutritionJson(p: PortionNutrition): String = MiniJson.write(
        linkedMapOf<String, Any?>("kcal" to p.kcal, "proteinG" to p.proteinG, "carbsG" to p.carbsG, "fatG" to p.fatG, "alcoholG" to p.alcoholG)
            .also { m -> MicrosJson.embed(p.micros)?.let { m["micros"] = it } },
    )

    private fun values(userId: UserId, e: NewFoodEntry, now: Instant) = MapSqlParameterSource()
        .addValue("userId", userId.value).addValue("date", e.date).addValue("slot", e.slot.name).addValue("source", e.source.name)
        .addValue("name", e.name.replace("\u0000", "")).addValue("amount", BigDecimal.valueOf(e.amount)).addValue("unit", e.unit.wire)
        .addValue("kcal", BigDecimal.valueOf(e.kcal)).addValue("protein", e.proteinG?.let { BigDecimal.valueOf(it) })
        .addValue("carbs", e.carbsG?.let { BigDecimal.valueOf(it) }).addValue("fat", e.fatG?.let { BigDecimal.valueOf(it) })
        .addValue("productCode", e.productCode).addValue("recipeId", e.recipeId).addValue("plannedMealId", e.plannedMealId)
        .addValue("fixedMealId", e.fixedMealId).addValue("portionName", e.portionName).addValue("portionCount", e.portionCount?.let { BigDecimal.valueOf(it) })
        .addValue("portionNutrition", e.portionNutrition?.let { portionNutritionJson(it) })
        .addValue("micros", MicrosJson.write(e.micros))
        .addValue("novaGroup", e.nova?.group).addValue("novaSource", e.nova?.source?.name)
        .addValue("alcohol", e.alcoholG?.let { BigDecimal.valueOf(it) })
        .addValue("ownProductId", e.ownProductId).addValue("ownSnapshot", e.ownSnapshot?.let(::ownSnapshotJson))
        .addValue("now", now.toUtc())

    override fun insert(userId: UserId, entry: NewFoodEntry, now: Instant): FoodEntry = checkNotNull(
        jdbc.query(
            """
            INSERT INTO food_entry (user_id, calendar_date, slot, source, name, amount, unit, kcal, protein_g, carbs_g, fat_g,
                                    product_code, recipe_id, planned_meal_id, fixed_meal_id, portion_name, portion_count, portion_nutrition, alcohol_g, own_product_id, own_snapshot, micros, nova_group, nova_source, created_at, updated_at)
            VALUES (:userId, :date, :slot, :source, :name, :amount, :unit, :kcal, :protein, :carbs, :fat,
                    :productCode, :recipeId, :plannedMealId, :fixedMealId, :portionName, :portionCount, CAST(:portionNutrition AS jsonb), :alcohol,
                    :ownProductId, CAST(:ownSnapshot AS jsonb), CAST(:micros AS jsonb), :novaGroup, :novaSource, :now, :now)
            RETURNING $columns
            """.trimIndent(),
            values(userId, entry, now),
        ) { rs, _ -> entry(rs) }.firstOrNull(),
    )

    override fun lockCopies(userId: UserId) {
        jdbc.queryForList("SELECT pg_advisory_xact_lock(:lock)", mapOf("lock" to LOCK_COPY_BASE + userId.value))
    }

    override fun replace(userId: UserId, id: Long, entry: NewFoodEntry, now: Instant): FoodEntry? = jdbc.query(
        """
        UPDATE food_entry SET calendar_date = :date, slot = :slot, name = :name, amount = :amount, unit = :unit, kcal = :kcal,
            protein_g = :protein, carbs_g = :carbs, fat_g = :fat, product_code = :productCode, recipe_id = :recipeId,
            planned_meal_id = :plannedMealId, fixed_meal_id = :fixedMealId, portion_name = :portionName, portion_count = :portionCount, portion_nutrition = CAST(:portionNutrition AS jsonb), alcohol_g = :alcohol, micros = CAST(:micros AS jsonb), nova_group = :novaGroup, nova_source = :novaSource, updated_at = :now
        WHERE user_id = :userId AND id = :id AND source <> 'GARMIN' AND source = :source
        RETURNING $columns
        """.trimIndent(),
        values(userId, entry, now).addValue("id", id),
    ) { rs, _ -> entry(rs) }.firstOrNull()

    override fun setHidden(userId: UserId, id: Long, hidden: Boolean, now: Instant): FoodEntry? = jdbc.query(
        "UPDATE food_entry SET hidden = :hidden, updated_at = :now WHERE user_id = :userId AND id = :id AND source = 'GARMIN' RETURNING $columns",
        mapOf("userId" to userId.value, "id" to id, "hidden" to hidden, "now" to now.toUtc()),
    ) { rs, _ -> entry(rs) }.firstOrNull()

    override fun delete(userId: UserId, id: Long): Boolean = jdbc.update(
        "DELETE FROM food_entry WHERE user_id = :userId AND id = :id AND source <> 'GARMIN'",
        mapOf("userId" to userId.value, "id" to id),
    ) > 0

    override fun garminTotals(userId: UserId, date: LocalDate): GarminTotals? = jdbc.query(
        "SELECT kcal, protein_g, carbs_g, fat_g FROM garmin_food_day WHERE user_id = :userId AND calendar_date = :date",
        mapOf("userId" to userId.value, "date" to date),
    ) { rs, _ ->
        GarminTotals(
            rs.getBigDecimal("kcal")?.toDouble(), rs.getBigDecimal("protein_g")?.toDouble(),
            rs.getBigDecimal("carbs_g")?.toDouble(), rs.getBigDecimal("fat_g")?.toDouble(),
        )
    }.firstOrNull()

    override fun isIncomplete(userId: UserId, date: LocalDate): Boolean = jdbc.query(
        "SELECT incomplete FROM food_day WHERE user_id = :userId AND calendar_date = :date",
        mapOf("userId" to userId.value, "date" to date),
    ) { rs, _ -> rs.getBoolean("incomplete") }.firstOrNull() ?: false

    override fun setIncomplete(userId: UserId, date: LocalDate, incomplete: Boolean, now: Instant) {
        jdbc.update(
            """
            INSERT INTO food_day (user_id, calendar_date, incomplete, updated_at) VALUES (:userId, :date, :incomplete, :now)
            ON CONFLICT (user_id, calendar_date) DO UPDATE SET incomplete = EXCLUDED.incomplete, updated_at = EXCLUDED.updated_at
            """.trimIndent(),
            mapOf("userId" to userId.value, "date" to date, "incomplete" to incomplete, "now" to now.toUtc()),
        )
    }

    override fun loggedPlannedMealIds(userId: UserId, date: LocalDate): Set<Long> = jdbc.query(
        "SELECT DISTINCT planned_meal_id FROM food_entry WHERE user_id = :userId AND calendar_date = :date AND planned_meal_id IS NOT NULL",
        mapOf("userId" to userId.value, "date" to date),
    ) { rs, _ -> rs.getLong("planned_meal_id") }.toSet()

    override fun mealSkips(userId: UserId, date: LocalDate): MealSkips {
        val rows = jdbc.query(
            "SELECT planned_meal_id, fixed_meal_id FROM food_meal_skip WHERE user_id = :userId AND calendar_date = :date",
            mapOf("userId" to userId.value, "date" to date),
        ) { rs, _ -> rs.longOrNull("planned_meal_id") to rs.getString("fixed_meal_id") }
        return MealSkips(rows.mapNotNull { it.first }.toSet(), rows.mapNotNull { it.second }.toSet())
    }

    override fun setMealSkipped(userId: UserId, date: LocalDate, meal: MealRef, skipped: Boolean, now: Instant) {
        val (column, value) = when (meal) {
            is MealRef.Planned -> "planned_meal_id" to meal.plannedMealId
            is MealRef.Fixed -> "fixed_meal_id" to meal.fixedMealId
        }
        val params = mapOf("userId" to userId.value, "date" to date, "meal" to value, "now" to now.toUtc())
        if (skipped) {
            jdbc.update(
                "INSERT INTO food_meal_skip (user_id, calendar_date, $column, created_at) VALUES (:userId, :date, :meal, :now) " +
                    "ON CONFLICT (user_id, calendar_date, $column) WHERE $column IS NOT NULL DO NOTHING",
                params,
            )
        } else {
            jdbc.update("DELETE FROM food_meal_skip WHERE user_id = :userId AND calendar_date = :date AND $column = :meal", params)
        }
    }

    override fun recentEntries(userId: UserId, limit: Int): List<FoodEntry> = jdbc.query(
        "SELECT $columns FROM food_entry WHERE user_id = :userId AND source <> 'GARMIN' ORDER BY created_at DESC, id DESC LIMIT :limit",
        mapOf("userId" to userId.value, "limit" to limit),
    ) { rs, _ -> entry(rs) }

    // ------------------------------------------------------------------------------------------------- food_product (global)

    override fun products(codes: Collection<String>): Map<String, StoredProduct> {
        if (codes.isEmpty()) return emptyMap()
        return jdbc.query(
            """
            SELECT code, name, brand, kcal_per_100, protein_per_100, carbs_per_100, fat_per_100, alcohol_per_100, serving_g, serving_label, unit, fetched_at, raw::text AS raw, (raw -> 'nutriments')::text AS nutriments, (raw -> 'nova_group')::text AS nova_group
            FROM food_product WHERE code IN (:codes)
            """.trimIndent(),
            mapOf("codes" to codes.toList()),
        ) { rs, _ ->
            StoredProduct(
                FoodProduct(
                    code = rs.getString("code"),
                    name = rs.getString("name"),
                    brand = rs.getString("brand"),
                    per100 = Per100(
                        rs.getBigDecimal("kcal_per_100")?.toDouble(), rs.getBigDecimal("protein_per_100")?.toDouble(),
                        rs.getBigDecimal("carbs_per_100")?.toDouble(), rs.getBigDecimal("fat_per_100")?.toDouble(),
                        rs.getBigDecimal("alcohol_per_100")?.toDouble(),
                        OffMicros.fromNutrimentsJson(rs.getString("nutriments")), // ADR 0041 V5: derived from `raw` on read, no column
                    ),
                    servingG = rs.getBigDecimal("serving_g")?.toDouble(),
                    servingLabel = rs.getString("serving_label"),
                    unit = checkNotNull(FoodUnit.ofWire(rs.getString("unit"))),
                    raw = RawJson(rs.getString("raw")),
                    novaGroup = OffNova.fromJsonText(rs.getString("nova_group")), // ADR 0042: derived from `raw` on read, no column
                ),
                checkNotNull(rs.instantOrNull("fetched_at")),
            )
        }.associateBy { it.product.code }
    }

    override fun saveProducts(products: List<FoodProduct>, fetchedAt: Instant) {
        if (products.isEmpty()) return
        jdbc.batchUpdate(
            """
            INSERT INTO food_product (code, name, brand, kcal_per_100, protein_per_100, carbs_per_100, fat_per_100, alcohol_per_100, serving_g, serving_label, unit, fetched_at, raw)
            VALUES (:code, :name, :brand, :kcal, :protein, :carbs, :fat, :alcohol, :servingG, :servingLabel, :unit, :now, CAST(:raw AS jsonb))
            ON CONFLICT (code) DO UPDATE SET
                name = EXCLUDED.name, brand = EXCLUDED.brand, kcal_per_100 = EXCLUDED.kcal_per_100, protein_per_100 = EXCLUDED.protein_per_100,
                carbs_per_100 = EXCLUDED.carbs_per_100, fat_per_100 = EXCLUDED.fat_per_100, alcohol_per_100 = EXCLUDED.alcohol_per_100, serving_g = EXCLUDED.serving_g,
                serving_label = EXCLUDED.serving_label, unit = EXCLUDED.unit, fetched_at = EXCLUDED.fetched_at, raw = EXCLUDED.raw
            """.trimIndent(),
            products.map {
                MapSqlParameterSource()
                    .addValue("code", it.code).addValue("name", it.name.replace("\u0000", "")).addValue("brand", it.brand?.replace("\u0000", ""))
                    .addValue("kcal", it.per100.kcal?.let { v -> BigDecimal.valueOf(v) }).addValue("protein", it.per100.proteinG?.let { v -> BigDecimal.valueOf(v) })
                    .addValue("carbs", it.per100.carbsG?.let { v -> BigDecimal.valueOf(v) }).addValue("fat", it.per100.fatG?.let { v -> BigDecimal.valueOf(v) })
                    .addValue("alcohol", it.per100.alcoholG?.let { v -> BigDecimal.valueOf(v) })
                    .addValue("servingG", it.servingG?.let { v -> BigDecimal.valueOf(v) }).addValue("servingLabel", it.servingLabel?.replace("\u0000", ""))
                    .addValue("unit", it.unit.wire).addValue("now", fetchedAt.toUtc()).addValue("raw", it.raw.json)
            }.toTypedArray(),
        )
    }

    private companion object {
        /** Advisory-lock namespace of the food copy (the others: 21 to 27 billion, 29 billion the push evaluation in JdbcNotificationLedger). */
        const val LOCK_COPY_BASE = 28_000_000_000L
    }
}

/** The planned meals (V16) of the user's ACCEPTED plan; a draft or archived plan offers nothing to eat. */
@Repository
class JdbcPlannedMealQueries(private val jdbc: NamedParameterJdbcTemplate) : PlannedMealQueries {

    private val select = """
        SELECT m.id, m.plan_date, m.slot, m.recipe_id, m.recipe_name, m.kcal_per_serving, m.servings, m.mealie_entry_id, m.mealie_status
        FROM planned_meal m JOIN week_plan p ON p.user_id = m.user_id AND p.id = m.plan_id
        WHERE m.user_id = :userId AND p.status = 'ACCEPTED'
    """.trimIndent()

    private fun meal(rs: ResultSet) = PlanMeal(
        id = rs.getLong("id"),
        date = checkNotNull(rs.localDateOrNull("plan_date")),
        slot = MealSlot.valueOf(rs.getString("slot")),
        recipeId = rs.getString("recipe_id"),
        recipeName = rs.getString("recipe_name"),
        kcalPerServing = rs.getBigDecimal("kcal_per_serving")?.toDouble(),
        servings = rs.getInt("servings"),
        mealieEntryId = rs.getString("mealie_entry_id"),
        mealieStatus = MealieSync.valueOf(rs.getString("mealie_status")),
    )

    override fun mealsOn(userId: UserId, date: LocalDate) = jdbc.query(
        "$select AND m.plan_date = :date ORDER BY m.id",
        mapOf("userId" to userId.value, "date" to date),
    ) { rs, _ -> meal(rs) }

    override fun meal(userId: UserId, id: Long) = jdbc.query(
        "$select AND m.id = :id",
        mapOf("userId" to userId.value, "id" to id),
    ) { rs, _ -> meal(rs) }.firstOrNull()
}
