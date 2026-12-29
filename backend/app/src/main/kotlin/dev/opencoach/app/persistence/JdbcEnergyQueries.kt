package dev.opencoach.app.persistence

import dev.opencoach.core.energy.BatteryItem
import dev.opencoach.core.energy.CategoryIcon
import dev.opencoach.core.energy.CurvePoint
import dev.opencoach.core.energy.EnergyMoment
import dev.opencoach.core.energy.FatigueCheck
import dev.opencoach.core.energy.FixedCategory
import dev.opencoach.core.energy.GarminEnergyEvent
import dev.opencoach.core.energy.GarminEventType
import dev.opencoach.core.energy.OwnCategory
import dev.opencoach.core.energy.StoredBatteryDay
import dev.opencoach.core.model.UserId
import dev.opencoach.core.energy.port.EnergyQueries
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID

/**
 * The reads of `GET /api/energy/day` (ADR 0034 section 6.2). Every statement names `user_id` itself (ADR 0019). Nothing here logs a value (section 2.4).
 */
@Repository
class JdbcEnergyQueries(private val jdbc: NamedParameterJdbcTemplate) : EnergyQueries {

    override fun reportPoints(userId: UserId, from: Instant, to: Instant): List<CurvePoint> = jdbc.query(
        """
        SELECT ts, level FROM body_battery_sample
        WHERE user_id = :userId AND calendar_date BETWEEN :fromDate AND :toDate AND ts >= :from AND ts < :to
        ORDER BY ts, calendar_date
        """.trimIndent(),
        // calendar_date is Garmin's label of the report day: one day of slack on each side keeps the exact ts window and lets the key (user_id, calendar_date, ts) bound the scan.
        MapSqlParameterSource()
            .addValue("userId", userId.value)
            .addValue("fromDate", LocalDate.ofInstant(from, ZoneOffset.UTC).minusDays(1))
            .addValue("toDate", LocalDate.ofInstant(to, ZoneOffset.UTC).plusDays(1))
            .addValue("from", from.toUtc())
            .addValue("to", to.toUtc()),
    ) { rs, _ -> CurvePoint(checkNotNull(rs.instantOrNull("ts")), rs.getInt("level")) }

    override fun ownSamples(userId: UserId, from: LocalDate, to: LocalDate): List<CurvePoint> = jdbc.query(
        """
        SELECT observed_at, body_battery_latest FROM daily_progress
        WHERE user_id = :userId AND calendar_date BETWEEN :from AND :to AND body_battery_latest IS NOT NULL
        ORDER BY observed_at
        """.trimIndent(),
        mapOf("userId" to userId.value, "from" to from, "to" to to),
    ) { rs, _ -> CurvePoint(checkNotNull(rs.instantOrNull("observed_at")), rs.getInt("body_battery_latest")) }

    override fun moments(userId: UserId, date: LocalDate): List<EnergyMoment> = jdbc.query(
        """
        SELECT id, local_date, at, category, own_category, minutes, question FROM energy_moment
        WHERE user_id = :userId AND local_date = :date ORDER BY at, id
        """.trimIndent(),
        mapOf("userId" to userId.value, "date" to date),
    ) { rs, _ ->
        EnergyMoment(
            id = rs.getObject("id", UUID::class.java),
            category = rs.getString("category")?.let { FixedCategory.valueOf(it) },
            ownCategory = rs.getLong("own_category").takeUnless { rs.wasNull() },
            at = checkNotNull(rs.instantOrNull("at")),
            localDate = checkNotNull(rs.localDateOrNull("local_date")),
            minutes = rs.intOrNull("minutes"),
            question = rs.getObject("question", UUID::class.java),
        )
    }

    override fun ownCategoriesUsedOn(userId: UserId, date: LocalDate): List<OwnCategory> = jdbc.query(
        """
        SELECT c.id, c.name, c.icon, c.archived_at FROM energy_category c
        WHERE c.user_id = :userId AND EXISTS (
            SELECT 1 FROM energy_moment m WHERE m.user_id = :userId AND m.local_date = :date AND m.own_category = c.id)
        ORDER BY c.id
        """.trimIndent(),
        mapOf("userId" to userId.value, "date" to date),
    ) { rs, _ -> OwnCategory(rs.getLong("id"), rs.getString("name"), CategoryIcon.valueOf(rs.getString("icon")), rs.instantOrNull("archived_at") != null) }

    override fun garminEvents(userId: UserId, date: LocalDate): List<GarminEnergyEvent> = jdbc.query(
        """
        SELECT event_type, start_utc, duration_s, impact FROM body_battery_event
        WHERE user_id = :userId AND calendar_date = :date AND event_type IN ('ACTIVITY', 'NAP', 'RECOVERY')
        ORDER BY start_utc, event_type
        """.trimIndent(),
        mapOf("userId" to userId.value, "date" to date),
    ) { rs, _ ->
        GarminEnergyEvent(
            type = GarminEventType.valueOf(checkNotNull(rs.getString("event_type"))),
            start = checkNotNull(rs.instantOrNull("start_utc")),
            durationSeconds = rs.longOrNull("duration_s"),
            impact = rs.intOrNull("impact"),
        )
    }

    override fun check(userId: UserId, date: LocalDate): FatigueCheck? = checksBetween(userId, date, date).firstOrNull()

    override fun batteryDay(userId: UserId, date: LocalDate): StoredBatteryDay? = readBatteryDay(jdbc, userId, date)

    override fun batteryDaysBetween(userId: UserId, from: LocalDate, to: LocalDate): Map<LocalDate, StoredBatteryDay> {
        val params = mapOf("userId" to userId.value, "from" to from, "to" to to)
        val answers: Map<LocalDate, Map<BatteryItem, Int>> = jdbc.query(
            "SELECT calendar_date, item, answer FROM energy_battery_answer WHERE user_id = :userId AND calendar_date BETWEEN :from AND :to",
            params,
        ) { rs, _ -> Triple(checkNotNull(rs.localDateOrNull("calendar_date")), BatteryItem.valueOf(rs.getString("item")), rs.getInt("answer")) }
            .groupBy({ it.first }, { it.second to it.third }).mapValues { it.value.toMap() }
        return jdbc.query(
            "SELECT calendar_date, over_limit, updated_at FROM energy_battery_day WHERE user_id = :userId AND calendar_date BETWEEN :from AND :to ORDER BY calendar_date",
            params,
        ) { rs, _ ->
            val date = checkNotNull(rs.localDateOrNull("calendar_date"))
            date to StoredBatteryDay(rs.booleanOrNull("over_limit"), checkNotNull(rs.instantOrNull("updated_at")), answers[date].orEmpty())
        }.toMap()
    }

    override fun firstLoggingDay(userId: UserId): LocalDate? = jdbc.query(
        """
        SELECT LEAST(
            (SELECT min(local_date) FROM energy_moment WHERE user_id = :userId),
            (SELECT min(calendar_date) FROM fatigue_check WHERE user_id = :userId),
            (SELECT min(calendar_date) FROM energy_battery_day WHERE user_id = :userId)
        ) AS first_day
        """.trimIndent(),
        mapOf("userId" to userId.value),
    ) { rs, _ -> rs.localDateOrNull("first_day") }.firstOrNull()

    override fun momentsBetween(userId: UserId, from: LocalDate, to: LocalDate): List<EnergyMoment> = jdbc.query(
        """
        SELECT id, local_date, at, category, own_category, minutes, question FROM energy_moment
        WHERE user_id = :userId AND local_date BETWEEN :from AND :to ORDER BY at, id
        """.trimIndent(),
        mapOf("userId" to userId.value, "from" to from, "to" to to),
    ) { rs, _ ->
        EnergyMoment(
            id = rs.getObject("id", UUID::class.java),
            category = rs.getString("category")?.let { FixedCategory.valueOf(it) },
            ownCategory = rs.getLong("own_category").takeUnless { rs.wasNull() },
            at = checkNotNull(rs.instantOrNull("at")),
            localDate = checkNotNull(rs.localDateOrNull("local_date")),
            minutes = rs.intOrNull("minutes"),
            question = rs.getObject("question", UUID::class.java),
        )
    }

    override fun allOwnCategories(userId: UserId): List<OwnCategory> = jdbc.query(
        "SELECT id, name, icon, archived_at FROM energy_category WHERE user_id = :userId ORDER BY id",
        mapOf("userId" to userId.value),
    ) { rs, _ -> OwnCategory(rs.getLong("id"), rs.getString("name"), CategoryIcon.valueOf(rs.getString("icon")), rs.instantOrNull("archived_at") != null) }

    override fun checksBetween(userId: UserId, from: LocalDate, to: LocalDate): List<FatigueCheck> = jdbc.query(
        """
        SELECT calendar_date, level, over_limit, answered_at FROM fatigue_check
        WHERE user_id = :userId AND calendar_date BETWEEN :from AND :to ORDER BY calendar_date
        """.trimIndent(),
        mapOf("userId" to userId.value, "from" to from, "to" to to),
    ) { rs, _ ->
        FatigueCheck(
            date = checkNotNull(rs.localDateOrNull("calendar_date")),
            level = rs.getInt("level"),
            overLimit = rs.booleanOrNull("over_limit"),
            answeredAt = checkNotNull(rs.instantOrNull("answered_at")),
        )
    }
}
