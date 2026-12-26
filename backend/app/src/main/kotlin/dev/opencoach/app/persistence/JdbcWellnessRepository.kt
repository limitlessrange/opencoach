package dev.opencoach.app.persistence

import dev.opencoach.core.food.GarminFoodDay
import dev.opencoach.core.food.ValidatedGarminFood
import dev.opencoach.core.model.BodyBatteryRecord
import dev.opencoach.core.model.DailyHeartRate
import dev.opencoach.core.model.DailySummary
import dev.opencoach.core.model.DateRange
import dev.opencoach.core.model.FitnessAgeRecord
import dev.opencoach.core.model.HeartRateZones
import dev.opencoach.core.model.HrvRecord
import dev.opencoach.core.model.SleepRecord
import dev.opencoach.core.model.StressRecord
import dev.opencoach.core.model.UserId
import dev.opencoach.core.model.Vo2MaxRecord
import dev.opencoach.core.model.WeightEntry
import dev.opencoach.core.model.WeightGoal
import dev.opencoach.core.sync.port.WellnessRepository
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.LocalDate
import java.time.OffsetDateTime

/** Every statement names `user_id` explicitly (ADR 0019): the user's own rows, never another user's. */
@Repository
class JdbcWellnessRepository(
    private val jdbc: NamedParameterJdbcTemplate,
    private val clock: Clock,
) : WellnessRepository {

    private fun now(): OffsetDateTime = clock.instant().toUtc()

    /** Runs [sql] once per parameter set, each with `:userId` bound to [userId]. */
    private fun batch(userId: UserId, sql: String, params: List<MapSqlParameterSource>) {
        if (params.isEmpty()) return
        jdbc.batchUpdate(sql, params.map { it.addValue("userId", userId.value) }.toTypedArray())
    }

    override fun upsertDailySummaries(userId: UserId, records: List<DailySummary>) = batch(
        userId,
        """
        INSERT INTO daily_summary (
            user_id, calendar_date, resting_heart_rate, min_heart_rate, max_heart_rate, steps, step_goal,
            intensity_minutes_moderate, intensity_minutes_vigorous, intensity_minutes_goal,
            stress_avg, stress_max, body_battery_min, body_battery_max, body_battery_charged,
            body_battery_drained, stress_rest_seconds, stress_low_seconds, stress_medium_seconds,
            stress_high_seconds, raw, synced_at, total_kcal, active_kcal, bmr_kcal)
        VALUES (
            :userId, :date, :restingHeartRate, :minHeartRate, :maxHeartRate, :steps, :stepGoal,
            :intensityModerate, :intensityVigorous, :intensityGoal,
            :stressAvg, :stressMax, :bbMin, :bbMax, :bbCharged,
            :bbDrained, :stressRest, :stressLow, :stressMedium,
            :stressHigh, CAST(:raw AS jsonb), :syncedAt, :totalKcal, :activeKcal, :bmrKcal)
        ON CONFLICT (user_id,calendar_date) DO UPDATE SET
            resting_heart_rate = EXCLUDED.resting_heart_rate,
            min_heart_rate = EXCLUDED.min_heart_rate,
            max_heart_rate = EXCLUDED.max_heart_rate,
            steps = EXCLUDED.steps,
            step_goal = EXCLUDED.step_goal,
            intensity_minutes_moderate = EXCLUDED.intensity_minutes_moderate,
            intensity_minutes_vigorous = EXCLUDED.intensity_minutes_vigorous,
            intensity_minutes_goal = EXCLUDED.intensity_minutes_goal,
            stress_avg = EXCLUDED.stress_avg,
            stress_max = EXCLUDED.stress_max,
            body_battery_min = EXCLUDED.body_battery_min,
            body_battery_max = EXCLUDED.body_battery_max,
            body_battery_charged = EXCLUDED.body_battery_charged,
            body_battery_drained = EXCLUDED.body_battery_drained,
            stress_rest_seconds = EXCLUDED.stress_rest_seconds,
            stress_low_seconds = EXCLUDED.stress_low_seconds,
            stress_medium_seconds = EXCLUDED.stress_medium_seconds,
            stress_high_seconds = EXCLUDED.stress_high_seconds,
            raw = EXCLUDED.raw,
            synced_at = EXCLUDED.synced_at,
            total_kcal = EXCLUDED.total_kcal,
            active_kcal = EXCLUDED.active_kcal,
            bmr_kcal = EXCLUDED.bmr_kcal
        """.trimIndent(),
        records.map {
            MapSqlParameterSource()
                .addValue("date", it.date)
                .addValue("restingHeartRate", it.restingHeartRate)
                .addValue("minHeartRate", it.minHeartRate)
                .addValue("maxHeartRate", it.maxHeartRate)
                .addValue("steps", it.steps)
                .addValue("stepGoal", it.stepGoal)
                .addValue("intensityModerate", it.intensityMinutesModerate)
                .addValue("intensityVigorous", it.intensityMinutesVigorous)
                .addValue("intensityGoal", it.intensityMinutesGoal)
                .addValue("stressAvg", it.stressAvg)
                .addValue("stressMax", it.stressMax)
                .addValue("bbMin", it.bodyBatteryMin)
                .addValue("bbMax", it.bodyBatteryMax)
                .addValue("bbCharged", it.bodyBatteryCharged)
                .addValue("bbDrained", it.bodyBatteryDrained)
                .addValue("stressRest", it.stressRestSeconds)
                .addValue("stressLow", it.stressLowSeconds)
                .addValue("stressMedium", it.stressMediumSeconds)
                .addValue("stressHigh", it.stressHighSeconds)
                .addValue("raw", it.raw.json)
                .addValue("syncedAt", now())
                .addValue("totalKcal", it.totalKcal)
                .addValue("activeKcal", it.activeKcal)
                .addValue("bmrKcal", it.bmrKcal)
        },
    )

    override fun upsertSleep(userId: UserId, records: List<SleepRecord>) = batch(
        userId,
        """
        INSERT INTO sleep (
            user_id, calendar_date, sleep_seconds, deep_sleep_seconds, light_sleep_seconds, rem_sleep_seconds,
            awake_sleep_seconds, score_overall, score_qualifier, avg_sleep_stress, avg_heart_rate,
            sleep_end, sleep_need_minutes, sleep_need_baseline_minutes, raw, synced_at, first_synced_at, score_feedback, score_insight)
        VALUES (
            :userId, :date, :sleepSeconds, :deep, :light, :rem,
            :awake, :scoreOverall, :scoreQualifier, :avgSleepStress, :avgHeartRate,
            :sleepEnd, :sleepNeedMinutes, :sleepNeedBaselineMinutes, CAST(:raw AS jsonb), :syncedAt,
            CASE WHEN CAST(:sleepSeconds AS integer) IS NOT NULL THEN CAST(:syncedAt AS timestamptz) END, :scoreFeedback, :scoreInsight)
        ON CONFLICT (user_id,calendar_date) DO UPDATE SET
            -- ADR 0014 S20: set once, when sleep_seconds first appears on an existing row; never moved, never invented.
            first_synced_at = COALESCE(sleep.first_synced_at,
                CASE WHEN sleep.sleep_seconds IS NULL AND EXCLUDED.sleep_seconds IS NOT NULL THEN EXCLUDED.synced_at END),
            sleep_seconds = EXCLUDED.sleep_seconds,
            deep_sleep_seconds = EXCLUDED.deep_sleep_seconds,
            light_sleep_seconds = EXCLUDED.light_sleep_seconds,
            rem_sleep_seconds = EXCLUDED.rem_sleep_seconds,
            awake_sleep_seconds = EXCLUDED.awake_sleep_seconds,
            score_overall = EXCLUDED.score_overall,
            score_qualifier = EXCLUDED.score_qualifier,
            avg_sleep_stress = EXCLUDED.avg_sleep_stress,
            avg_heart_rate = EXCLUDED.avg_heart_rate,
            sleep_end = EXCLUDED.sleep_end,
            sleep_need_minutes = EXCLUDED.sleep_need_minutes,
            sleep_need_baseline_minutes = EXCLUDED.sleep_need_baseline_minutes,
            raw = EXCLUDED.raw,
            score_feedback = EXCLUDED.score_feedback,
            score_insight = EXCLUDED.score_insight,
            synced_at = EXCLUDED.synced_at
        """.trimIndent(),
        records.map {
            MapSqlParameterSource()
                .addValue("scoreFeedback", it.scoreFeedback)
                .addValue("scoreInsight", it.scoreInsight)
                .addValue("date", it.date)
                .addValue("sleepSeconds", it.sleepSeconds)
                .addValue("deep", it.deepSleepSeconds)
                .addValue("light", it.lightSleepSeconds)
                .addValue("rem", it.remSleepSeconds)
                .addValue("awake", it.awakeSleepSeconds)
                .addValue("scoreOverall", it.scoreOverall)
                .addValue("scoreQualifier", it.scoreQualifier)
                .addValue("avgSleepStress", it.avgSleepStress)
                .addValue("avgHeartRate", it.avgHeartRate)
                .addValue("sleepEnd", it.sleepEnd?.toUtc())
                .addValue("sleepNeedMinutes", it.sleepNeedMinutes)
                .addValue("sleepNeedBaselineMinutes", it.sleepNeedBaselineMinutes)
                .addValue("raw", it.raw.json)
                .addValue("syncedAt", now())
        },
    )

    override fun upsertHrv(userId: UserId, records: List<HrvRecord>) = batch(
        userId,
        """
        INSERT INTO hrv (
            user_id, calendar_date, last_night_avg, last_night_5min_high, weekly_avg, status,
            baseline_low_upper, baseline_balanced_low, baseline_balanced_upper, feedback_phrase,
            raw, synced_at)
        VALUES (
            :userId, :date, :lastNightAvg, :lastNight5MinHigh, :weeklyAvg, :status,
            :baselineLowUpper, :baselineBalancedLow, :baselineBalancedUpper, :feedbackPhrase,
            CAST(:raw AS jsonb), :syncedAt)
        ON CONFLICT (user_id,calendar_date) DO UPDATE SET
            last_night_avg = EXCLUDED.last_night_avg,
            last_night_5min_high = EXCLUDED.last_night_5min_high,
            weekly_avg = EXCLUDED.weekly_avg,
            status = EXCLUDED.status,
            baseline_low_upper = EXCLUDED.baseline_low_upper,
            baseline_balanced_low = EXCLUDED.baseline_balanced_low,
            baseline_balanced_upper = EXCLUDED.baseline_balanced_upper,
            feedback_phrase = EXCLUDED.feedback_phrase,
            raw = EXCLUDED.raw,
            synced_at = EXCLUDED.synced_at
        """.trimIndent(),
        records.map {
            MapSqlParameterSource()
                .addValue("date", it.date)
                .addValue("lastNightAvg", it.lastNightAvg)
                .addValue("lastNight5MinHigh", it.lastNight5MinHigh)
                .addValue("weeklyAvg", it.weeklyAvg)
                .addValue("status", it.status)
                .addValue("baselineLowUpper", it.baselineLowUpper)
                .addValue("baselineBalancedLow", it.baselineBalancedLow)
                .addValue("baselineBalancedUpper", it.baselineBalancedUpper)
                .addValue("feedbackPhrase", it.feedbackPhrase)
                .addValue("raw", it.raw.json)
                .addValue("syncedAt", now())
        },
    )

    /** One transaction: the report, then that date's samples and events replaced, so a re-sync is exact and idempotent. */
    @Transactional
    override fun upsertBodyBattery(userId: UserId, records: List<BodyBatteryRecord>) {
        // One record per date, the last wins (same rule as the per-timestamp dedupe in the adapter). Two records for one
        // date would otherwise collide on the sample PK, and the resulting JDBC message quotes the bound values.
        val unique = records.associateBy { it.date }.values.toList()
        batch(
            userId,
            """
            INSERT INTO body_battery (user_id, calendar_date, charged, drained, highest, lowest, raw, synced_at)
            VALUES (:userId, :date, :charged, :drained, :highest, :lowest, CAST(:raw AS jsonb), :syncedAt)
            ON CONFLICT (user_id,calendar_date) DO UPDATE SET
                charged = EXCLUDED.charged,
                drained = EXCLUDED.drained,
                highest = EXCLUDED.highest,
                lowest = EXCLUDED.lowest,
                raw = EXCLUDED.raw,
                synced_at = EXCLUDED.synced_at
            """.trimIndent(),
            unique.map {
                MapSqlParameterSource()
                    .addValue("date", it.date)
                    .addValue("charged", it.charged)
                    .addValue("drained", it.drained)
                    .addValue("highest", it.highest)
                    .addValue("lowest", it.lowest)
                    .addValue("raw", it.raw.json)
                    .addValue("syncedAt", now())
            },
        )
        batch(
            userId,
            "DELETE FROM body_battery_sample WHERE user_id = :userId AND calendar_date = :date",
            unique.map { MapSqlParameterSource().addValue("date", it.date) },
        )
        batch(
            userId,
            "INSERT INTO body_battery_sample (user_id, calendar_date, ts, level) VALUES (:userId, :date, :ts, :level)",
            unique.flatMap { record ->
                record.samples.map {
                    MapSqlParameterSource()
                        .addValue("date", record.date)
                        .addValue("ts", it.timestamp.toUtc())
                        .addValue("level", it.level)
                }
            },
        )
        // ADR 0010 section 4: the date's events replaced too; duplicates on (type, start): the last one wins.
        batch(
            userId,
            "DELETE FROM body_battery_event WHERE user_id = :userId AND calendar_date = :date",
            unique.map { MapSqlParameterSource().addValue("date", it.date) },
        )
        batch(
            userId,
            """
            INSERT INTO body_battery_event (user_id, calendar_date, event_type, start_utc, duration_s, impact, feedback_type, short_feedback)
            VALUES (:userId, :date, :type, :start, :durationSeconds, :impact, :feedbackType, :shortFeedback)
            """.trimIndent(),
            unique.flatMap { record ->
                record.events.associateBy { it.type to it.start }.values.map {
                    MapSqlParameterSource()
                        .addValue("date", record.date)
                        .addValue("type", it.type)
                        .addValue("start", it.start.toUtc())
                        .addValue("durationSeconds", it.durationSeconds)
                        .addValue("impact", it.impact)
                        .addValue("feedbackType", it.feedbackType)
                        .addValue("shortFeedback", it.shortFeedback)
                }
            },
        )
    }

    override fun upsertStress(userId: UserId, records: List<StressRecord>) = batch(
        userId,
        """
        INSERT INTO stress (
            user_id, calendar_date, overall_stress_level, rest_seconds, low_seconds, medium_seconds, high_seconds,
            raw, synced_at)
        VALUES (:userId, :date, :overall, :rest, :low, :medium, :high, CAST(:raw AS jsonb), :syncedAt)
        ON CONFLICT (user_id,calendar_date) DO UPDATE SET
            overall_stress_level = EXCLUDED.overall_stress_level,
            rest_seconds = EXCLUDED.rest_seconds,
            low_seconds = EXCLUDED.low_seconds,
            medium_seconds = EXCLUDED.medium_seconds,
            high_seconds = EXCLUDED.high_seconds,
            raw = EXCLUDED.raw,
            synced_at = EXCLUDED.synced_at
        """.trimIndent(),
        records.map {
            MapSqlParameterSource()
                .addValue("date", it.date)
                .addValue("overall", it.overallStressLevel)
                .addValue("rest", it.restSeconds)
                .addValue("low", it.lowSeconds)
                .addValue("medium", it.mediumSeconds)
                .addValue("high", it.highSeconds)
                .addValue("raw", it.raw.json)
                .addValue("syncedAt", now())
        },
    )

    override fun upsertVo2Max(userId: UserId, records: List<Vo2MaxRecord>) = batch(
        userId,
        """
        INSERT INTO vo2_max (user_id, calendar_date, sport, value, precise_value, raw, synced_at)
        VALUES (:userId, :date, :sport, :value, :preciseValue, CAST(:raw AS jsonb), :syncedAt)
        ON CONFLICT (user_id,calendar_date, sport) DO UPDATE SET
            value = EXCLUDED.value,
            precise_value = EXCLUDED.precise_value,
            raw = EXCLUDED.raw,
            synced_at = EXCLUDED.synced_at
        """.trimIndent(),
        records.map {
            MapSqlParameterSource()
                .addValue("date", it.date)
                .addValue("sport", it.sport.name)
                .addValue("value", it.value)
                .addValue("preciseValue", it.preciseValue)
                .addValue("raw", it.raw.json)
                .addValue("syncedAt", now())
        },
    )

    override fun upsertDailyHeartRate(userId: UserId, records: List<DailyHeartRate>) = batch(
        userId,
        """
        INSERT INTO daily_heart_rate (
            user_id, calendar_date, resting_heart_rate, min_heart_rate, max_heart_rate,
            last_seven_days_avg_resting_hr, raw, synced_at)
        VALUES (:userId, :date, :resting, :min, :max, :lastSevenDaysAvg, CAST(:raw AS jsonb), :syncedAt)
        ON CONFLICT (user_id,calendar_date) DO UPDATE SET
            resting_heart_rate = EXCLUDED.resting_heart_rate,
            min_heart_rate = EXCLUDED.min_heart_rate,
            max_heart_rate = EXCLUDED.max_heart_rate,
            last_seven_days_avg_resting_hr = EXCLUDED.last_seven_days_avg_resting_hr,
            raw = EXCLUDED.raw,
            synced_at = EXCLUDED.synced_at
        """.trimIndent(),
        records.map {
            MapSqlParameterSource()
                .addValue("date", it.date)
                .addValue("resting", it.restingHeartRate)
                .addValue("min", it.minHeartRate)
                .addValue("max", it.maxHeartRate)
                .addValue("lastSevenDaysAvg", it.lastSevenDaysAvgRestingHeartRate)
                .addValue("raw", it.raw.json)
                .addValue("syncedAt", now())
        },
    )

    override fun upsertFitnessAge(userId: UserId, records: List<FitnessAgeRecord>) = batch(
        userId,
        """
        INSERT INTO fitness_age (
            user_id, calendar_date, fitness_age, chronological_age, achievable_fitness_age, raw, synced_at)
        VALUES (:userId, :date, :fitnessAge, :chronologicalAge, :achievable, CAST(:raw AS jsonb), :syncedAt)
        ON CONFLICT (user_id,calendar_date) DO UPDATE SET
            fitness_age = EXCLUDED.fitness_age,
            chronological_age = EXCLUDED.chronological_age,
            achievable_fitness_age = EXCLUDED.achievable_fitness_age,
            raw = EXCLUDED.raw,
            synced_at = EXCLUDED.synced_at
        """.trimIndent(),
        records.map {
            MapSqlParameterSource()
                .addValue("date", it.date)
                .addValue("fitnessAge", it.fitnessAge)
                .addValue("chronologicalAge", it.chronologicalAge)
                .addValue("achievable", it.achievableFitnessAge)
                .addValue("raw", it.raw.json)
                .addValue("syncedAt", now())
        },
    )

    @Transactional
    override fun replaceWeight(userId: UserId, range: DateRange, records: List<WeightEntry>) {
        // Only this user's rows inside the chunk: whatever Garmin did not return was deleted there (ADR 0021 R11).
        val kept = records.map { it.timestamp.toUtc().toInstant() }.toSet()
        val stored = jdbc.query(
            "SELECT timestamp_gmt FROM weight_entry WHERE user_id = :userId AND calendar_date BETWEEN :start AND :end",
            mapOf("userId" to userId.value, "start" to range.start, "end" to range.end),
        ) { rs, _ -> checkNotNull(rs.getObject("timestamp_gmt", OffsetDateTime::class.java)) }
        batch(
            userId,
            "DELETE FROM weight_entry WHERE user_id = :userId AND timestamp_gmt = :timestamp",
            stored.filter { it.toInstant() !in kept }.map { MapSqlParameterSource().addValue("timestamp", it) },
        )
        upsertWeight(userId, records)
    }

    override fun upsertWeight(userId: UserId, records: List<WeightEntry>) = batch(
        userId,
        """
        INSERT INTO weight_entry (
            user_id, timestamp_gmt, calendar_date, weight_kg, bmi, body_fat_pct, muscle_mass, body_water_pct, raw, synced_at)
        VALUES (:userId, :timestamp, :date, :weightKg, :bmi, :bodyFatPct, :muscleMass, :bodyWaterPct, CAST(:raw AS jsonb), :syncedAt)
        ON CONFLICT (user_id, timestamp_gmt) DO UPDATE SET
            calendar_date = EXCLUDED.calendar_date,
            weight_kg = EXCLUDED.weight_kg,
            bmi = EXCLUDED.bmi,
            body_fat_pct = EXCLUDED.body_fat_pct,
            muscle_mass = EXCLUDED.muscle_mass,
            body_water_pct = EXCLUDED.body_water_pct,
            raw = EXCLUDED.raw,
            synced_at = EXCLUDED.synced_at
        """.trimIndent(),
        records.map {
            MapSqlParameterSource()
                .addValue("timestamp", it.timestamp.toUtc())
                .addValue("date", it.date)
                .addValue("weightKg", it.weightKg)
                .addValue("bmi", it.bmi)
                .addValue("bodyFatPct", it.bodyFatPct)
                .addValue("muscleMass", it.muscleMass)
                .addValue("bodyWaterPct", it.bodyWaterPct)
                .addValue("raw", it.raw.json)
                .addValue("syncedAt", now())
        },
    )

    override fun replaceWeightGoal(userId: UserId, goal: WeightGoal?) {
        if (goal == null) {
            jdbc.update("DELETE FROM weight_goal WHERE user_id = :userId", mapOf("userId" to userId.value))
            return
        }
        jdbc.update(
            """
            INSERT INTO weight_goal (user_id, goal_grams, start_date, end_date, category, raw, synced_at)
            VALUES (:userId, :goalGrams, :startDate, :endDate, :category, CAST(:raw AS jsonb), :syncedAt)
            ON CONFLICT (user_id) DO UPDATE SET
                goal_grams = EXCLUDED.goal_grams,
                start_date = EXCLUDED.start_date,
                end_date = EXCLUDED.end_date,
                category = EXCLUDED.category,
                raw = EXCLUDED.raw,
                synced_at = EXCLUDED.synced_at
            """.trimIndent(),
            MapSqlParameterSource()
                .addValue("userId", userId.value)
                .addValue("goalGrams", goal.goalGrams)
                .addValue("startDate", goal.startDate)
                .addValue("endDate", goal.endDate)
                .addValue("category", goal.category)
                .addValue("raw", goal.raw.json)
                .addValue("syncedAt", now()),
        )
    }

    @Transactional
    override fun replaceFoodLog(userId: UserId, date: LocalDate, day: GarminFoodDay?, entries: List<ValidatedGarminFood>) {
        // Only this user's GARMIN rows of the day: whatever Garmin did not return was removed there (like R11 for weight).
        val kept = entries.map { it.item.logId }.toSet()
        val stored = jdbc.query(
            "SELECT external_id FROM food_entry WHERE user_id = :userId AND source = 'GARMIN' AND calendar_date = :date",
            mapOf("userId" to userId.value, "date" to date),
        ) { rs, _ -> checkNotNull(rs.getString("external_id")) }
        batch(
            userId,
            "DELETE FROM food_entry WHERE user_id = :userId AND source = 'GARMIN' AND external_id = :externalId",
            stored.filter { it !in kept }.map { MapSqlParameterSource().addValue("externalId", it) },
        )
        // `hidden` is ONLY the user's choice and the import never touches it; `invalid` (S1) is separate (ruling F3).
        batch(
            userId,
            """
            INSERT INTO food_entry (
                user_id, calendar_date, slot, source, external_id, name, amount, unit, kcal, protein_g, carbs_g, fat_g,
                hidden, invalid, created_at, updated_at, raw)
            VALUES (
                :userId, :date, :slot, 'GARMIN', :externalId, :name, :amount, 'serving', :kcal, :protein, :carbs, :fat,
                false, :invalid, :now, :now, CAST(:raw AS jsonb))
            ON CONFLICT (user_id, source, external_id) WHERE external_id IS NOT NULL DO UPDATE SET
                calendar_date = EXCLUDED.calendar_date,
                slot = EXCLUDED.slot,
                name = EXCLUDED.name,
                amount = EXCLUDED.amount,
                kcal = EXCLUDED.kcal,
                protein_g = EXCLUDED.protein_g,
                carbs_g = EXCLUDED.carbs_g,
                fat_g = EXCLUDED.fat_g,
                invalid = EXCLUDED.invalid,
                updated_at = EXCLUDED.updated_at,
                raw = EXCLUDED.raw
            """.trimIndent(),
            entries.map {
                MapSqlParameterSource()
                    .addValue("date", date)
                    .addValue("slot", it.item.slot.name)
                    .addValue("externalId", it.item.logId)
                    // Postgres text cannot hold a NUL; the untouched JSON in raw keeps whatever Garmin sent.
                    .addValue("name", it.item.name.orEmpty().replace("\u0000", ""))
                    .addValue("amount", it.item.amount ?: 0.0)
                    .addValue("kcal", it.item.kcal)
                    .addValue("protein", it.item.proteinG)
                    .addValue("carbs", it.item.carbsG)
                    .addValue("fat", it.item.fatG)
                    .addValue("invalid", it.invalid)
                    .addValue("now", now())
                    .addValue("raw", it.item.raw.json)
            },
        )
        if (day == null) {
            jdbc.update("DELETE FROM garmin_food_day WHERE user_id = :userId AND calendar_date = :date", mapOf("userId" to userId.value, "date" to date))
        } else {
            jdbc.update(
                """
                INSERT INTO garmin_food_day (user_id, calendar_date, kcal, protein_g, carbs_g, fat_g, raw, synced_at)
                VALUES (:userId, :date, :kcal, :protein, :carbs, :fat, CAST(:raw AS jsonb), :syncedAt)
                ON CONFLICT (user_id, calendar_date) DO UPDATE SET
                    kcal = EXCLUDED.kcal,
                    protein_g = EXCLUDED.protein_g,
                    carbs_g = EXCLUDED.carbs_g,
                    fat_g = EXCLUDED.fat_g,
                    raw = EXCLUDED.raw,
                    synced_at = EXCLUDED.synced_at
                """.trimIndent(),
                MapSqlParameterSource()
                    .addValue("userId", userId.value)
                    .addValue("date", date)
                    .addValue("kcal", day.kcal)
                    .addValue("protein", day.proteinG)
                    .addValue("carbs", day.carbsG)
                    .addValue("fat", day.fatG)
                    .addValue("raw", day.raw.json)
                    .addValue("syncedAt", now()),
            )
        }
    }

    override fun latestGarminFoodDate(userId: UserId): LocalDate? = jdbc.queryForObject(
        """
        SELECT max(d) FROM (
            SELECT max(calendar_date) AS d FROM garmin_food_day WHERE user_id = :userId
            UNION ALL
            SELECT max(calendar_date) AS d FROM food_entry WHERE user_id = :userId AND source = 'GARMIN'
        ) latest
        """.trimIndent(),
        mapOf("userId" to userId.value),
    ) { rs, _ -> rs.getObject(1, LocalDate::class.java) }

    override fun upsertHeartRateZones(userId: UserId, records: List<HeartRateZones>) = batch(
        userId,
        """
        INSERT INTO heart_rate_zones (
            user_id, sport, training_method, resting_heart_rate_used, max_heart_rate_used,
            zone1_floor, zone2_floor, zone3_floor, zone4_floor, zone5_floor, raw, synced_at)
        VALUES (
            :userId, :sport, :trainingMethod, :restingUsed, :maxUsed,
            :zone1, :zone2, :zone3, :zone4, :zone5, CAST(:raw AS jsonb), :syncedAt)
        ON CONFLICT (user_id,sport) DO UPDATE SET
            training_method = EXCLUDED.training_method,
            resting_heart_rate_used = EXCLUDED.resting_heart_rate_used,
            max_heart_rate_used = EXCLUDED.max_heart_rate_used,
            zone1_floor = EXCLUDED.zone1_floor,
            zone2_floor = EXCLUDED.zone2_floor,
            zone3_floor = EXCLUDED.zone3_floor,
            zone4_floor = EXCLUDED.zone4_floor,
            zone5_floor = EXCLUDED.zone5_floor,
            raw = EXCLUDED.raw,
            synced_at = EXCLUDED.synced_at
        """.trimIndent(),
        records.map {
            MapSqlParameterSource()
                .addValue("sport", it.sport)
                .addValue("trainingMethod", it.trainingMethod)
                .addValue("restingUsed", it.restingHeartRateUsed)
                .addValue("maxUsed", it.maxHeartRateUsed)
                .addValue("zone1", it.zoneFloors.getOrNull(0))
                .addValue("zone2", it.zoneFloors.getOrNull(1))
                .addValue("zone3", it.zoneFloors.getOrNull(2))
                .addValue("zone4", it.zoneFloors.getOrNull(3))
                .addValue("zone5", it.zoneFloors.getOrNull(4))
                .addValue("raw", it.raw.json)
                .addValue("syncedAt", now())
        },
    )
}
