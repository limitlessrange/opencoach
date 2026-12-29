package dev.opencoach.app.account

/**
 * One table of the person's own data in the export (ADR 0049 section 1.1) and what the retention job does with it (section 2.2, [retention]).
 * [omit] are the columns that stay out of the JSON (a secret, a pointer to a secret, or a file that goes into the ZIP as a file); `user_id` is left
 * out of every table and is not listed. [order] is what the rows are sorted by (the primary key without `user_id`), so that two exports of the same
 * data are the same bytes.
 */
data class OwnTable(val name: String, val order: String, val retention: Retention, val omit: Set<String> = emptySet())

/** The one list of what is exported and the one list of what is not, each table with the reason. `OwnTablesTest` compares both with the migrated schema. */
object OwnTables {
    /** What every table leaves out, whatever it is. */
    const val USER_COLUMN = "user_id"

    private val never = Retention.Never
    private val own = Retention.OwnPeriod
    private fun day(column: String = "calendar_date") = Retention.History(HistoryDate.Day(column))
    private fun child(parent: String) = Retention.Child(parent)

    /** Alphabetical, as the files in the ZIP are. */
    val EXPORTED: List<OwnTable> = listOf(
        OwnTable("activity", "activity_id", Retention.History(HistoryDate.ActivityStart)),
        OwnTable("activity_feel", "activity_id", child("activity")),
        OwnTable("activity_file", "activity_id", child("activity"), omit = setOf("fit")),
        OwnTable("activity_heart_rate_sample", "activity_id, ts", child("activity")),
        OwnTable("activity_route_point", "activity_id, seq", child("activity")),
        OwnTable("body_battery", "calendar_date", day()),
        OwnTable("body_battery_event", "calendar_date, event_type, start_utc", child("body_battery")),
        OwnTable("body_battery_sample", "calendar_date, ts", child("body_battery")),
        OwnTable("body_log", "calendar_date, part", Retention.History(HistoryDate.OpenSpot)),
        OwnTable("body_profile", "user_id", never),
        OwnTable("calendar_busy", "feed_id, starts_at, ends_at", own),
        OwnTable("calendar_device_removed", "install_id", never),
        OwnTable("calendar_feed", "id", never, omit = setOf("secret_ref")),
        OwnTable("coach_action", "id", child("coach_message")),
        OwnTable("coach_connection", "user_id", never, omit = setOf("api_key_ref")),
        OwnTable("coach_daily_note", "note_date, part_of_day", own),
        OwnTable("coach_focus", "id", never),
        OwnTable("coach_message", "id", Retention.Chats("created_at")),
        OwnTable("coach_model_usage", "id", own),
        OwnTable("coach_profile", "user_id", never),
        OwnTable("coach_proposal", "id", child("week_plan")),
        OwnTable("daily_heart_rate", "calendar_date", day()),
        OwnTable("daily_progress", "calendar_date, observed_at", day()),
        OwnTable("daily_summary", "calendar_date", day()),
        OwnTable("data_retention", "user_id", never),
        OwnTable("energy_battery_answer", "calendar_date, item", child("energy_battery_day")),
        OwnTable("energy_battery_day", "calendar_date", day()),
        OwnTable("energy_category", "id", never),
        OwnTable("energy_exercise", "user_id", never),
        OwnTable("energy_moment", "id", day("local_date")),
        OwnTable("energy_question", "id", day("local_date")),
        OwnTable("energy_settings", "user_id", never),
        OwnTable("exercise_done", "calendar_date, exercise_id, part", day()),
        OwnTable("fatigue_check", "calendar_date", day()),
        OwnTable("feedback", "id", own, omit = setOf("screenshot")),
        OwnTable("fitness_age", "calendar_date", day()),
        OwnTable("food_day", "calendar_date", day()),
        OwnTable("food_entry", "id", day()),
        OwnTable("food_meal_skip", "calendar_date, created_at, planned_meal_id NULLS FIRST, fixed_meal_id", day()),
        OwnTable("food_own_product", "id", never),
        OwnTable("food_portion_memory", "food_key, portion_name", never),
        OwnTable("food_saved_meal", "id", never),
        OwnTable("food_saved_meal_item", "id", never),
        OwnTable("food_target_day", "calendar_date", day()),
        OwnTable("garmin_connection", "user_id", never),
        OwnTable("garmin_food_day", "calendar_date", day()),
        OwnTable("heart_rate_zones", "sport", never),
        OwnTable("hrv", "calendar_date", day()),
        OwnTable("journal_entry", "calendar_date, item", day()),
        OwnTable("journal_moment", "moment_id", day()),
        OwnTable("manual_weigh_in", "calendar_date", day()),
        OwnTable("manual_workout", "id", day("workout_date")),
        OwnTable("mealie_connection", "user_id", never, omit = setOf("secret_ref")),
        OwnTable("mealie_recipe", "recipe_id", never),
        OwnTable("morning_checkin", "calendar_date", day()),
        OwnTable("notification_sent", "type, subject", day("local_date")),
        OwnTable("notification_settings", "user_id", never),
        OwnTable("plan_override", "id", day("on_date")),
        OwnTable("planned_meal", "id", child("week_plan")),
        OwnTable("planned_workout", "id", child("week_plan")),
        OwnTable("route_settings", "user_id", never),
        OwnTable("sleep", "calendar_date", day()),
        OwnTable("strength_advice_state", "advice_id", never),
        OwnTable("strength_exercise_setting", "exercise_key", never),
        OwnTable("strength_pin", "exercise_key", never),
        OwnTable("strength_set", "activity_id, seq", child("activity")),
        OwnTable("strength_workout_step", "activity_id, step_index", child("activity")),
        OwnTable("stress", "calendar_date", day()),
        OwnTable("sync_run", "id", Retention.History(HistoryDate.Moment("started_at"))),
        OwnTable("sync_state", "stream", never),
        OwnTable("user_display", "user_id", never),
        OwnTable("user_functions", "user_id", never),
        OwnTable("user_onboarding", "user_id", never),
        OwnTable("vo2_max", "calendar_date, sport", day()),
        OwnTable("week_message", "week_start", day("week_start")),
        OwnTable("week_plan", "id", Retention.History(HistoryDate.WholeWeek)),
        OwnTable("weight_entry", "timestamp_gmt", day()),
        OwnTable("weight_goal", "user_id", never),
        OwnTable("workout_template", "id", never),
    )

    /**
     * Every table of the schema that is not in [EXPORTED], with why.
     * `integration_secret` and `push_subscription` hold a person's rows but are never touched by the retention job ([Retention.Never]).
     */
    val NOT_EXPORTED: Map<String, String> = mapOf(
        "integration_secret" to "sealed links and keys",
        "push_subscription" to "the push address of a device is a key in itself",
        "app_user" to "login data; account.json has the name, role and date",
        "auth_session" to "login data",
        "second_factor" to "login data",
        "recovery_code" to "login data",
        "server_setting" to "the server's, not the person's",
        "food_product" to "the Open Food Facts cache, not the person's",
        "flyway_schema_history" to "the server's",
    )
}
