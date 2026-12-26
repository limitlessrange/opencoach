package dev.opencoach.app.persistence

import dev.opencoach.core.food.DayClass
import dev.opencoach.core.food.DayStatement
import dev.opencoach.core.food.ExpenditureSource
import dev.opencoach.core.food.FoodEntry
import dev.opencoach.core.food.FoodSlot
import dev.opencoach.core.food.FoodSource
import dev.opencoach.core.food.FoodUnit
import dev.opencoach.core.food.GarminTotals
import dev.opencoach.core.food.PaceCap
import dev.opencoach.core.food.RefWeight
import dev.opencoach.core.model.UserId
import dev.opencoach.core.food.port.DayBurn
import dev.opencoach.core.food.port.StoredTarget
import dev.opencoach.core.food.port.TargetQueries
import dev.opencoach.core.weight.WeightDirection
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

/**
 * Range reads for the expenditure estimate and `food_target_day` (V22, V23) of ADR 0022. Every statement names `user_id`
 * itself (ADR 0019).
 */
@Repository
class JdbcTargetQueries(private val jdbc: NamedParameterJdbcTemplate) : TargetQueries {

    override fun entriesBetween(userId: UserId, from: LocalDate, to: LocalDate): List<FoodEntry> = jdbc.query(
        """
        SELECT id, calendar_date, slot, source, name, amount, unit, kcal, protein_g, carbs_g, fat_g, product_code, recipe_id,
               planned_meal_id, hidden, invalid, fixed_meal_id
        FROM food_entry WHERE user_id = :userId AND calendar_date BETWEEN :from AND :to ORDER BY calendar_date, id
        """.trimIndent(),
        range(userId, from, to),
    ) { rs, _ ->
        FoodEntry(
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
        )
    }

    override fun garminTotalsBetween(userId: UserId, from: LocalDate, to: LocalDate): Map<LocalDate, GarminTotals> = jdbc.query(
        "SELECT calendar_date, kcal, protein_g, carbs_g, fat_g FROM garmin_food_day WHERE user_id = :userId AND calendar_date BETWEEN :from AND :to",
        range(userId, from, to),
    ) { rs, _ ->
        checkNotNull(rs.localDateOrNull("calendar_date")) to GarminTotals(
            rs.getBigDecimal("kcal")?.toDouble(), rs.getBigDecimal("protein_g")?.toDouble(),
            rs.getBigDecimal("carbs_g")?.toDouble(), rs.getBigDecimal("fat_g")?.toDouble(),
        )
    }.toMap()

    override fun dayStatements(userId: UserId, from: LocalDate, to: LocalDate): Map<LocalDate, DayStatement> = jdbc.query(
        "SELECT calendar_date, complete FROM food_day WHERE user_id = :userId AND (incomplete OR complete) AND calendar_date BETWEEN :from AND :to",
        range(userId, from, to),
    ) { rs, _ ->
        checkNotNull(rs.localDateOrNull("calendar_date")) to if (rs.getBoolean("complete")) DayStatement.COMPLETE else DayStatement.INCOMPLETE
    }.toMap()

    override fun burnedBetween(userId: UserId, from: LocalDate, to: LocalDate): Map<LocalDate, DayBurn> = jdbc.query(
        "SELECT calendar_date, total_kcal, bmr_kcal, min_heart_rate IS NOT NULL AS heart_rate_measured FROM daily_summary " +
            "WHERE user_id = :userId AND calendar_date BETWEEN :from AND :to",
        range(userId, from, to),
    ) { rs, _ ->
        checkNotNull(rs.localDateOrNull("calendar_date")) to
            DayBurn(rs.getBigDecimal("total_kcal")?.toDouble(), rs.getBigDecimal("bmr_kcal")?.toDouble(), rs.getBoolean("heart_rate_measured"))
    }.toMap()

    override fun storedBetween(userId: UserId, from: LocalDate, to: LocalDate): List<StoredTarget> = jdbc.query(
        """
        SELECT calendar_date, expenditure_garmin_kcal, expenditure_adaptive_kcal, expenditure_kcal, target_kcal, protein_target_g,
               deficit_kcal, training_adjust_kcal, floor_applied, source,
               carb_target_g, carb_g_per_kg, carb_guide_g, carb_capped, carb_ref_kg, carb_day_class, training_minutes, long_spread_kcal,
               direction, pace_kg_per_week, surplus_kcal, pace_cap
        FROM food_target_day WHERE user_id = :userId AND calendar_date BETWEEN :from AND :to ORDER BY calendar_date
        """.trimIndent(),
        range(userId, from, to),
    ) { rs, _ ->
        StoredTarget(
            date = checkNotNull(rs.localDateOrNull("calendar_date")),
            garminKcal = rs.getBigDecimal("expenditure_garmin_kcal")?.toDouble(),
            adaptiveKcal = rs.getBigDecimal("expenditure_adaptive_kcal")?.toDouble(),
            expenditureKcal = rs.getBigDecimal("expenditure_kcal")?.toDouble(),
            targetKcal = rs.intOrNull("target_kcal"),
            proteinTargetG = rs.intOrNull("protein_target_g"),
            deficitKcal = rs.getBigDecimal("deficit_kcal")?.toDouble(),
            trainingAdjustKcal = rs.intOrNull("training_adjust_kcal"),
            floorApplied = rs.getBoolean("floor_applied"),
            source = ExpenditureSource.valueOf(rs.getString("source")),
            carbTargetG = rs.intOrNull("carb_target_g"),
            carbGPerKg = rs.intOrNull("carb_g_per_kg"),
            carbGuideG = rs.intOrNull("carb_guide_g"),
            carbCapped = rs.getObject("carb_capped") as? Boolean,
            carbRefKg = rs.getString("carb_ref_kg")?.let { RefWeight.valueOf(it) },
            carbDayClass = rs.getString("carb_day_class")?.let { DayClass.valueOf(it) },
            trainingMinutes = rs.intOrNull("training_minutes"),
            longSpreadKcal = rs.intOrNull("long_spread_kcal"),
            direction = WeightDirection.parse(rs.getString("direction")),
            paceKgPerWeek = rs.getBigDecimal("pace_kg_per_week")?.toDouble(),
            surplusKcal = rs.intOrNull("surplus_kcal"),
            paceCap = rs.getString("pace_cap")?.let { PaceCap.valueOf(it) },
        )
    }

    override fun save(userId: UserId, target: StoredTarget, now: Instant) {
        jdbc.update(
            """
            INSERT INTO food_target_day (user_id, calendar_date, expenditure_garmin_kcal, expenditure_adaptive_kcal, expenditure_kcal, target_kcal,
                                         protein_target_g, deficit_kcal, training_adjust_kcal, floor_applied, source, computed_at,
                                         carb_target_g, carb_g_per_kg, carb_guide_g, carb_capped, carb_ref_kg, carb_day_class, training_minutes, long_spread_kcal,
                                         direction, pace_kg_per_week, surplus_kcal, pace_cap)
            VALUES (:userId, :date, :garmin, :adaptive, :expenditure, :target, :protein, :deficit, :training, :floor, :source, :now,
                    :carbG, :carbPerKg, :carbGuideG, :carbCapped, :carbRef, :carbDay, :trainingMinutes, :longSpread,
                    :direction, :pace, :surplus, :paceCap)
            ON CONFLICT (user_id, calendar_date) DO UPDATE SET
                expenditure_garmin_kcal = EXCLUDED.expenditure_garmin_kcal, expenditure_adaptive_kcal = EXCLUDED.expenditure_adaptive_kcal,
                expenditure_kcal = EXCLUDED.expenditure_kcal, target_kcal = EXCLUDED.target_kcal, protein_target_g = EXCLUDED.protein_target_g,
                deficit_kcal = EXCLUDED.deficit_kcal, training_adjust_kcal = EXCLUDED.training_adjust_kcal,
                floor_applied = EXCLUDED.floor_applied, source = EXCLUDED.source, computed_at = EXCLUDED.computed_at,
                carb_target_g = EXCLUDED.carb_target_g, carb_g_per_kg = EXCLUDED.carb_g_per_kg, carb_guide_g = EXCLUDED.carb_guide_g,
                carb_capped = EXCLUDED.carb_capped, carb_ref_kg = EXCLUDED.carb_ref_kg, carb_day_class = EXCLUDED.carb_day_class,
                training_minutes = EXCLUDED.training_minutes, long_spread_kcal = EXCLUDED.long_spread_kcal,
                direction = EXCLUDED.direction, pace_kg_per_week = EXCLUDED.pace_kg_per_week, surplus_kcal = EXCLUDED.surplus_kcal,
                pace_cap = EXCLUDED.pace_cap
            """.trimIndent(),
            mapOf(
                "userId" to userId.value, "date" to target.date, "garmin" to target.garminKcal?.let { BigDecimal.valueOf(it) },
                "adaptive" to target.adaptiveKcal?.let { BigDecimal.valueOf(it) }, "expenditure" to target.expenditureKcal?.let { BigDecimal.valueOf(it) },
                "target" to target.targetKcal, "protein" to target.proteinTargetG, "deficit" to target.deficitKcal?.let { BigDecimal.valueOf(it) },
                "training" to target.trainingAdjustKcal, "floor" to target.floorApplied, "source" to target.source.name, "now" to now.toUtc(),
                "carbG" to target.carbTargetG, "carbPerKg" to target.carbGPerKg, "carbGuideG" to target.carbGuideG, "carbCapped" to target.carbCapped,
                "carbRef" to target.carbRefKg?.name, "carbDay" to target.carbDayClass?.name, "trainingMinutes" to target.trainingMinutes,
                "longSpread" to target.longSpreadKcal,
                "direction" to target.direction?.name, "pace" to target.paceKgPerWeek?.let { BigDecimal.valueOf(it) },
                "surplus" to target.surplusKcal, "paceCap" to target.paceCap?.name,
            ),
        )
    }

    private fun range(userId: UserId, from: LocalDate, to: LocalDate) = mapOf("userId" to userId.value, "from" to from, "to" to to)
}
