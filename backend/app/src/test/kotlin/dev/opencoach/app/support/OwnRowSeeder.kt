package dev.opencoach.app.support

import org.springframework.jdbc.core.JdbcTemplate

/**
 * One row in EVERY table that has `user_id` (all of [ALL_DATA_TABLES]), read from the migrated schema, so that a table a later migration adds is
 * seeded too (or this fails by name). Every text column of a row holds `S<userId>:<table>.<column>` and the pointers and files that an export must
 * leave out hold `LEAK<userId>:...`, so that a test can look for one user's values in the bytes of another user's export.
 *
 * The owner connection bypasses row-level security. `session_replication_role = replica` for the insert switches the foreign keys off (a row
 * of another table does not have to exist); the CHECK constraints stay, which is why a value comes from the constraint where it is a list or a
 * lower bound, and [OVERRIDES] has the few cross-column ones.
 */
class OwnRowSeeder(private val jdbc: JdbcTemplate) {

    private data class Column(val name: String, val udt: String, val nullable: Boolean, val hasDefault: Boolean)

    /** table -> the error of the insert; empty when every table got its row. */
    fun seed(userId: Long): Map<String, String> {
        val failures = linkedMapOf<String, String>()
        jdbc.execute("SET session_replication_role = replica")
        try {
            val checks = checkConstraints()
            for (table in ALL_DATA_TABLES) {
                try {
                    insert(table, userId, columns(table), checks[table].orEmpty())
                } catch (e: Exception) {
                    failures[table] = e.message.orEmpty().lines().first()
                }
            }
        } finally {
            jdbc.execute("SET session_replication_role = DEFAULT")
        }
        return failures
    }

    private fun columns(table: String): List<Column> = jdbc.query(
        "SELECT column_name, udt_name, is_nullable, column_default, is_identity, is_generated FROM information_schema.columns " +
            "WHERE table_schema = 'public' AND table_name = ? ORDER BY ordinal_position",
        { rs, _ ->
            val generated = rs.getString("is_identity") == "YES" || rs.getString("is_generated") != "NEVER"
            Column(rs.getString("column_name"), rs.getString("udt_name"), rs.getString("is_nullable") == "YES", rs.getString("column_default") != null || generated)
        },
        table,
    ).filter { it.name != "user_id" }

    private fun insert(table: String, userId: Long, columns: List<Column>, checks: List<String>) {
        val overrides = OVERRIDES[table].orEmpty()
        val chosen = columns.filter { (!it.nullable && !it.hasDefault) || it.name in overrides }
        val names = listOf("user_id") + chosen.map { "\"${it.name}\"" }
        val marks = listOf("?") + chosen.map { "CAST(? AS ${it.udt})" }
        val values = listOf<Any>(userId) + chosen.map { value(table, userId, it, overrides[it.name], checks) }
        jdbc.update("INSERT INTO $table (${names.joinToString()}) VALUES (${marks.joinToString()})", *values.toTypedArray())
    }

    private fun value(table: String, userId: Long, column: Column, override: String?, checks: List<String>): String {
        if (override != null) return override.replace("{u}", userId.toString())
        val text = "S$userId:$table.${column.name}"
        val listed = checks.firstNotNullOfOrNull { listedValue(it, column.name) }
        if (listed != null) return listed
        return when (column.udt) {
            "text", "varchar", "bpchar" -> text
            "bytea" -> text
            "int2", "int4", "int8", "numeric", "float4", "float8" -> lowerBound(checks, column.name)
            "bool" -> "false"
            "date" -> "2026-03-14"
            "timestamptz", "timestamp" -> "2026-03-14 10:00:00+00"
            "time" -> "10:00:00"
            "jsonb", "json" -> """{"s":"$text"}"""
            "uuid" -> java.util.UUID.randomUUID().toString()
            else -> error("no seed value for ${column.udt} of $table.${column.name}")
        }
    }

    /** `(status)::text = ANY ((ARRAY['OK'::character varying, ...])::text[])` gives `OK`, the first of the list. */
    private fun listedValue(check: String, column: String): String? =
        Regex("""\(*$column\)*(?:::\w+)? = ANY \(+ARRAY\['([^']*)'""").find(check)?.groupValues?.get(1)

    private fun lowerBound(checks: List<String>, column: String): String {
        for (check in checks) {
            Regex("""\(+$column >= (\d+)\)""").find(check)?.let { return it.groupValues[1] }
            Regex("""\(+$column > (\d+)\)""").find(check)?.let { return (it.groupValues[1].toLong() + 1).toString() }
        }
        return "1"
    }

    private fun checkConstraints(): Map<String, List<String>> = jdbc.query(
        "SELECT conrelid::regclass::text AS t, pg_get_constraintdef(oid) AS def FROM pg_constraint WHERE contype = 'c' AND connamespace = 'public'::regnamespace",
    ) { rs, _ -> rs.getString("t") to rs.getString("def") }.groupBy({ it.first }, { it.second })

    companion object {
        /**
         * ADR 0046 section 2.2 (V64): `raw` of these may be NULL, so the seeder would leave it out. It is seeded all the same, so that the export test and the
         * retention tests start from a row that has the value to clear (`food_entry` and `activity` are in [OVERRIDES] below).
         */
        private val RAW_TABLES = listOf(
            "daily_summary", "sleep", "hrv", "body_battery", "stress", "vo2_max", "daily_heart_rate", "fitness_age",
            "heart_rate_zones", "weight_entry", "weight_goal", "garmin_food_day",
        )

        /** What a table needs where its CHECKs tie columns together, or a column that is left out of an export and must hold a value to be looked for. `{u}` is the user id. */
        val OVERRIDES: Map<String, Map<String, String>> = mapOf(
            "calendar_feed" to mapOf("secret_ref" to "LEAK{u}:calendar_feed.secret_ref"),
            "coach_connection" to mapOf("api_key_ref" to "LEAK{u}:coach_connection.api_key_ref"),
            "mealie_connection" to mapOf("secret_ref" to "LEAK{u}:mealie_connection.secret_ref"),
            "activity_file" to mapOf("fit" to "FIT{u}-bytes"),
            "feedback" to mapOf("screenshot" to "JPG{u}-bytes"),
            "integration_secret" to mapOf("nonce" to "nonce0123456", "ciphertext" to "LEAK{u}:integration_secret.ciphertext"),
            "coach_daily_note" to mapOf("text" to "S{u}:coach_daily_note.text"),
            "calendar_busy" to mapOf("ends_at" to "2026-03-14 11:00:00+00"),
            "food_entry" to mapOf("kcal" to "100", "raw" to """{"s":"S{u}:food_entry.raw"}"""),
            "activity" to mapOf("summary_raw" to """{"s":"S{u}:activity.summary_raw"}"""),
            "body_log" to mapOf("kind" to "STIFF", "severity" to "MILD"),
            "energy_moment" to mapOf("category" to "VISIT"),
            // ADR 0034 V73: the first kind of the CHECK is DOWN, which always has both levels, and the end lies after the start.
            "energy_question" to mapOf("before_level" to "52", "after_level" to "43", "end_at" to "2026-03-14 11:00:00+00"),
            "journal_moment" to mapOf("item" to "SAUNA"),
            "manual_weigh_in" to mapOf("weight_kg" to "70.0"),
            "food_meal_skip" to mapOf("planned_meal_id" to "1"),
            "plan_override" to mapOf("fixed_start" to "10:00:00"),
            // ADR 0051 V70: an answer to "Hulp bij plannen" that the export must carry (a Friday for the question's date; the CHECK ties on to a time).
            "user_functions" to mapOf(
                "planning_on" to "true", "planning_chosen_at" to "2026-03-14 10:00:00+00", "planning_asked_on" to "2026-03-13", "planning_paused_at" to "2026-03-14 11:00:00+00",
            ),
            // ADR 0051 V71: a proposal always points at a plan, and a week starts on a Monday (the first one after the seeded day).
            "week_message" to mapOf("week_start" to "2026-03-16", "plan_id" to "1", "tapped_at" to "2026-03-14 11:00:00+00"),
        ) + RAW_TABLES.associateWith { mapOf("raw" to """{"s":"S{u}:$it.raw"}""") }
    }
}
