package dev.garmincoach.app.persistence

import dev.garmincoach.core.food.BarcodeTakenException
import dev.garmincoach.core.food.FoodUnit
import dev.garmincoach.core.food.OwnProduct
import dev.garmincoach.core.food.OwnProductDraft
import dev.garmincoach.core.food.Per100
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.port.OwnProductRepository
import org.springframework.dao.DuplicateKeyException
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.math.BigDecimal
import java.sql.ResultSet
import java.time.Instant

/**
 * `food_own_product` (V41, ADR 0022 F28): the person's own products. Every statement names `user_id` itself (ADR 0019); nothing here logs a name,
 * a brand or a barcode. The unique index `(user_id, barcode)` is the last word on a taken barcode ([BarcodeTakenException]).
 */
@Repository
class JdbcOwnProductRepository(private val jdbc: NamedParameterJdbcTemplate) : OwnProductRepository {

    private val columns = "id, name, brand, barcode, unit, kcal_per_100, protein_per_100, carbs_per_100, fat_per_100, alcohol_per_100"

    private fun row(rs: ResultSet) = OwnProduct(
        id = rs.getLong("id"),
        name = rs.getString("name"),
        brand = rs.getString("brand"),
        barcode = rs.getString("barcode"),
        unit = checkNotNull(FoodUnit.ofWire(rs.getString("unit"))),
        per100 = Per100(
            rs.getBigDecimal("kcal_per_100").toDouble(), rs.getBigDecimal("protein_per_100")?.toDouble(), rs.getBigDecimal("carbs_per_100")?.toDouble(),
            rs.getBigDecimal("fat_per_100")?.toDouble(), rs.getBigDecimal("alcohol_per_100")?.toDouble(),
        ),
    )

    override fun list(userId: UserId): List<OwnProduct> = jdbc.query(
        "SELECT $columns FROM food_own_product WHERE user_id = :userId ORDER BY lower(name), id",
        mapOf("userId" to userId.value),
    ) { rs, _ -> row(rs) }

    override fun find(userId: UserId, id: Long): OwnProduct? = jdbc.query(
        "SELECT $columns FROM food_own_product WHERE user_id = :userId AND id = :id",
        mapOf("userId" to userId.value, "id" to id),
    ) { rs, _ -> row(rs) }.firstOrNull()

    override fun byBarcode(userId: UserId, barcode: String): OwnProduct? = jdbc.query(
        "SELECT $columns FROM food_own_product WHERE user_id = :userId AND barcode = :barcode",
        mapOf("userId" to userId.value, "barcode" to barcode),
    ) { rs, _ -> row(rs) }.firstOrNull()

    override fun count(userId: UserId): Int =
        jdbc.queryForObject("SELECT count(*) FROM food_own_product WHERE user_id = :userId", mapOf("userId" to userId.value), Int::class.java) ?: 0

    private fun values(userId: UserId, p: OwnProductDraft, now: Instant) = MapSqlParameterSource()
        .addValue("userId", userId.value).addValue("name", p.name.replace("\u0000", "")).addValue("brand", p.brand?.replace("\u0000", ""))
        .addValue("barcode", p.barcode).addValue("unit", p.unit.wire)
        .addValue("kcal", p.per100.kcal?.let { BigDecimal.valueOf(it) }).addValue("protein", p.per100.proteinG?.let { BigDecimal.valueOf(it) })
        .addValue("carbs", p.per100.carbsG?.let { BigDecimal.valueOf(it) }).addValue("fat", p.per100.fatG?.let { BigDecimal.valueOf(it) })
        .addValue("alcohol", p.per100.alcoholG?.let { BigDecimal.valueOf(it) }).addValue("now", now.toUtc())

    override fun insert(userId: UserId, product: OwnProductDraft, now: Instant): OwnProduct = try {
        checkNotNull(
            jdbc.query(
                """
                INSERT INTO food_own_product (user_id, name, brand, barcode, unit, kcal_per_100, protein_per_100, carbs_per_100, fat_per_100, alcohol_per_100, created_at, updated_at)
                VALUES (:userId, :name, :brand, :barcode, :unit, :kcal, :protein, :carbs, :fat, :alcohol, :now, :now)
                RETURNING $columns
                """.trimIndent(),
                values(userId, product, now),
            ) { rs, _ -> row(rs) }.firstOrNull(),
        )
    } catch (_: DuplicateKeyException) {
        throw BarcodeTakenException()
    }

    override fun update(userId: UserId, id: Long, product: OwnProductDraft, now: Instant): OwnProduct? = try {
        jdbc.query(
            """
            UPDATE food_own_product SET name = :name, brand = :brand, barcode = :barcode, unit = :unit, kcal_per_100 = :kcal, protein_per_100 = :protein,
                carbs_per_100 = :carbs, fat_per_100 = :fat, alcohol_per_100 = :alcohol, updated_at = :now
            WHERE user_id = :userId AND id = :id
            RETURNING $columns
            """.trimIndent(),
            values(userId, product, now).addValue("id", id),
        ) { rs, _ -> row(rs) }.firstOrNull()
    } catch (_: DuplicateKeyException) {
        throw BarcodeTakenException()
    }

    override fun delete(userId: UserId, id: Long): Boolean = jdbc.update(
        "DELETE FROM food_own_product WHERE user_id = :userId AND id = :id",
        mapOf("userId" to userId.value, "id" to id),
    ) > 0
}
