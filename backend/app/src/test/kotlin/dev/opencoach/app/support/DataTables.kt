package dev.opencoach.app.support

import org.springframework.jdbc.core.JdbcTemplate

/** The 28 data tables of V1-V11 (ADR 0019 section 1, listed in V13): each has user_id, a user-first key and RLS. */
val DATA_TABLES: List<String> = listOf(
    "daily_summary", "sleep", "hrv", "body_battery", "stress", "vo2_max", "daily_heart_rate", "fitness_age",
    "heart_rate_zones", "activity", "activity_file", "activity_heart_rate_sample", "sync_state", "sync_run",
    "garmin_connection", "body_battery_sample", "daily_progress", "morning_checkin", "body_log",
    "activity_route_point", "journal_entry", "journal_moment", "body_battery_event", "strength_workout_step",
    "strength_set", "strength_exercise_setting", "strength_advice_state", "exercise_done",
)

/** The tables of V14 (ADR 0021 section 8): user_id, a user-first key and RLS like the 28, but no staging default on user_id. */
val WEIGHT_TABLES: List<String> = listOf("weight_entry", "weight_goal")

/** The tables of V15 (ADR 0021 section 8): secrets, calendar feeds and busy intervals, the Mealie connection and recipes. */
val INTEGRATION_TABLES: List<String> = listOf("integration_secret", "calendar_feed", "calendar_busy", "mealie_connection", "mealie_recipe")

/** The tables of V16 (ADR 0021 section 8): the coach profile, week plans with their workouts and meals, and the proposals. */
val PLAN_TABLES: List<String> = listOf("coach_profile", "week_plan", "planned_workout", "planned_meal", "coach_proposal")

/** The tables of V17, V26 and V31 with user_id (ADR 0021 R16.1, R20.3, ADR 0025 section 4, ADR 0027 section 4): the user's own model connection, the coach chat, its action cards and the daily notes. */
val COACH_TABLES: List<String> = listOf("coach_connection", "coach_message", "coach_action", "coach_daily_note", "coach_model_usage")

/**
 * The tables of V21 and V22 with user_id (ADR 0022 sections 4, 6): every food entry of every source, Garmin's own food day
 * totals, the user's incomplete-day flags and the stored target per day. `food_product` (V22) is global: see [NON_DATA_TABLES].
 */
val FOOD_TABLES: List<String> = listOf("food_entry", "garmin_food_day", "food_day", "food_target_day", "food_own_product", "food_meal_skip", "food_saved_meal", "food_saved_meal_item")

/** The table of V24 (ADR 0023 R1): the install ids of device calendar sources the user removed. */
val DEVICE_TABLES: List<String> = listOf("calendar_device_removed")

/** The tables of V28 (ADR 0026): the person's own workouts of the workout builder and the focuses the coach agreed with them. */
val BUILDER_TABLES: List<String> = listOf("workout_template", "coach_focus")

/** The table of V32 (ADR 0025 A15): the one-day overrides of the week (a skipped fixed session, a one-off session). */
val OVERRIDE_TABLES: List<String> = listOf("plan_override")

/** The table of V33 (ADR 0030): what one portion of a food weighs for the person ("kalkoenfilet, plakje = 10 g"). */
val PORTION_TABLES: List<String> = listOf("food_portion_memory")

/** The tables of V36 (ADR 0031 section 3): the notification settings, the push subscriptions, the ledger and the per-workout feel. */
val NOTIFICATION_TABLES: List<String> = listOf("notification_settings", "push_subscription", "notification_sent", "activity_feel")

/** The table of V43 (ADR 0015 K15): the exercises the person pinned on Kracht. */
val STRENGTH_PIN_TABLES: List<String> = listOf("strength_pin")

/** The table of V45 (ADR 0032 section 7): the daily-limit rows of feedback and the screenshots the person attached (the text is never stored). */
val FEEDBACK_TABLES: List<String> = listOf("feedback")

/** The tables of V46 (ADR 0033 section 8): where the person is in the first-run flow, and the Weekplan / Eten / Gewicht switches. */
val ONBOARDING_TABLES: List<String> = listOf("user_onboarding", "user_functions")

/** The tables of V47 (ADR 0033 section 8): the weights, workouts and body data a person without a Garmin enters by hand. */
val MANUAL_TABLES: List<String> = listOf("manual_weigh_in", "manual_workout", "body_profile")

/**
 * The tables of V50 and V51 (ADR 0034 section 9; EB6): the Energie consent, medication answer and threshold, the per-user display settings, the own
 * categories, the moments and the fatigue checks; the batteries of V53, the questions of V73 (section 20) and the one row of something small of V75 (ADR 0035 section 12). `user_display` is in the list but is NOT
 * Energie health data: the wipe keeps it.
 */
val ENERGY_TABLES: List<String> = listOf(
    "energy_settings", "user_display", "energy_category", "energy_moment", "fatigue_check", "energy_battery_day", "energy_battery_answer", "energy_question",
    "energy_exercise",
)

/** The table of V62 (ADR 0049 section 2.3): how long the person lets history and chats stay. No row = keep everything. */
val RETENTION_TABLES: List<String> = listOf("data_retention")

/** The table of V65 (ADR 0046 section 2.3): whether the server keeps the person's routes. No row = off. */
val ROUTE_TABLES: List<String> = listOf("route_settings")

/** The table of V71 (ADR 0051 section 7): the Sunday message of "Hulp bij plannen", one row per week. */
val MESSAGE_TABLES: List<String> = listOf("week_message")

/**
 * Every table that has user_id and row-level security: the 28 of [DATA_TABLES], the [WEIGHT_TABLES], the
 * [INTEGRATION_TABLES], the [PLAN_TABLES], the [COACH_TABLES], the [FOOD_TABLES], the [DEVICE_TABLES], the [BUILDER_TABLES], the [OVERRIDE_TABLES],
 * the [PORTION_TABLES], the [NOTIFICATION_TABLES], the [STRENGTH_PIN_TABLES], the [FEEDBACK_TABLES], the [ONBOARDING_TABLES], the [MANUAL_TABLES]
 * and the [ENERGY_TABLES], [RETENTION_TABLES], [ROUTE_TABLES] and [MESSAGE_TABLES].
 * The one list the schema, migration and hygiene tests use (ADR 0021 R10).
 */
val ALL_DATA_TABLES: List<String> = DATA_TABLES + WEIGHT_TABLES + INTEGRATION_TABLES + PLAN_TABLES + COACH_TABLES + FOOD_TABLES + DEVICE_TABLES + BUILDER_TABLES +
    OVERRIDE_TABLES + PORTION_TABLES + NOTIFICATION_TABLES + STRENGTH_PIN_TABLES + FEEDBACK_TABLES + ONBOARDING_TABLES +
    MANUAL_TABLES + ENERGY_TABLES + RETENTION_TABLES + ROUTE_TABLES + MESSAGE_TABLES

/**
 * The tables without user_id and without RLS (ADR 0019 section 2); `server_setting` is global and admin-only (ADR 0021 R15.2);
 * `food_product` is the Open Food Facts cache: OFF data only, no user data (ADR 0022 section 4, FoodLogTablesTest pins that).
 */
val NON_DATA_TABLES: Set<String> = setOf("app_user", "auth_session", "second_factor", "recovery_code", "flyway_schema_history", "server_setting", "food_product")

/**
 * One row in each of [DATA_TABLES] for [userId] on the current schema, or without `user_id` when it is null (the V12
 * schema, before ADR 0019 added the column). There is no column default to fall back on (ADR 0019 U19.2), so every
 * statement names the user. [activityId] keeps two users' activities apart in the same database.
 */
fun JdbcTemplate.seedEveryDataTable(userId: Long?, activityId: Long = 1) {
    val id = activityId
    listOf(
        "INSERT INTO daily_summary (calendar_date, raw, synced_at) VALUES ('2026-11-16', '{}', now())",
        "INSERT INTO sleep (calendar_date, raw, synced_at) VALUES ('2026-11-16', '{}', now())",
        "INSERT INTO hrv (calendar_date, raw, synced_at) VALUES ('2026-11-16', '{}', now())",
        "INSERT INTO body_battery (calendar_date, raw, synced_at) VALUES ('2026-11-16', '{}', now())",
        "INSERT INTO stress (calendar_date, raw, synced_at) VALUES ('2026-11-16', '{}', now())",
        "INSERT INTO vo2_max (calendar_date, sport, raw, synced_at) VALUES ('2026-11-16', 'GENERIC', '{}', now())",
        "INSERT INTO daily_heart_rate (calendar_date, raw, synced_at) VALUES ('2026-11-16', '{}', now())",
        "INSERT INTO fitness_age (calendar_date, raw, synced_at) VALUES ('2026-11-16', '{}', now())",
        "INSERT INTO heart_rate_zones (sport, raw, synced_at) VALUES ('DEFAULT', '{}', now())",
        "INSERT INTO activity (activity_id, summary_raw, summary_synced_at) VALUES ($id, '{}', now())",
        "INSERT INTO activity_file (activity_id, fit, stored_at) VALUES ($id, '\\x01'::bytea, now())",
        "INSERT INTO activity_heart_rate_sample (activity_id, ts, bpm) VALUES ($id, now(), 120)",
        "INSERT INTO sync_state (stream) VALUES ('DAILY_SUMMARIES')",
        "INSERT INTO sync_run (trigger, status, started_at) VALUES ('MANUAL', 'SUCCEEDED', now())",
        "INSERT INTO garmin_connection DEFAULT VALUES",
        "INSERT INTO body_battery_sample (calendar_date, ts, level) VALUES ('2026-11-16', now(), 50)",
        "INSERT INTO daily_progress (calendar_date, observed_at) VALUES ('2026-11-16', now())",
        "INSERT INTO morning_checkin (calendar_date, energy, created_at, updated_at) VALUES ('2026-11-16', 3, now(), now())",
        "INSERT INTO body_log (calendar_date, part, kind, severity, rating_tag_activity_id, created_at, updated_at) " +
            "VALUES ('2026-11-16', 'lower-back', 'SORE', 'MILD', $id, now(), now())",
        "INSERT INTO activity_route_point (activity_id, seq, ts, lat, lon) VALUES ($id, 0, now(), 52.0, 5.0)",
        "INSERT INTO journal_entry (calendar_date, item, created_at, updated_at) VALUES ('2026-11-16', 'SAUNA', now(), now())",
        "INSERT INTO journal_moment (moment_id, calendar_date, status, created_at, updated_at) " +
            "VALUES ('STRESS-1763280000', '2026-11-16', 'DISMISSED', now(), now())",
        "INSERT INTO body_battery_event (calendar_date, event_type, start_utc) VALUES ('2026-11-16', 'NAP', now())",
        "INSERT INTO strength_workout_step (activity_id, step_index) VALUES ($id, 0)",
        "INSERT INTO strength_set (activity_id, seq) VALUES ($id, 0)",
        "INSERT INTO strength_exercise_setting (exercise_key, rep_low, rep_high, sets, step_kg, updated_at) " +
            "VALUES ('BENCH_PRESS', 8, 12, 3, 2.5, now())",
        "INSERT INTO strength_advice_state (advice_id, state, decided_at) VALUES ('advice-1', 'DONE', now())",
        "INSERT INTO exercise_done (calendar_date, exercise_id, part, created_at) VALUES ('2026-11-16', 'cat-cow', 'lower-back', now())",
    ).forEach { update(if (userId == null) it else withUserId(it, userId)) }
}

/** `INSERT INTO t (a, b) VALUES (x, y)` becomes `INSERT INTO t (user_id, a, b) VALUES (<userId>, x, y)`. */
private fun withUserId(insert: String, userId: Long): String {
    if (insert == "INSERT INTO garmin_connection DEFAULT VALUES") return "INSERT INTO garmin_connection (user_id) VALUES ($userId)"
    val named = insert.replaceFirst(Regex("""^INSERT INTO (\w+) \("""), "INSERT INTO $1 (user_id, ")
        .replaceFirst(" VALUES (", " VALUES ($userId, ")
    check(named.length == insert.length + "user_id, ".length + "$userId, ".length) { "not a plain INSERT: $insert" }
    return named
}

/** `[rows, rows of userId]` per data table, read over an owner connection (no RLS). */
fun JdbcTemplate.rowsPerTable(userId: Long): Map<String, List<Long>> = DATA_TABLES.associateWith { table ->
    query("SELECT count(*) AS total, count(*) FILTER (WHERE user_id = ?) AS mine FROM $table", { rs, _ ->
        listOf(rs.getLong("total"), rs.getLong("mine"))
    }, userId).single()
}
