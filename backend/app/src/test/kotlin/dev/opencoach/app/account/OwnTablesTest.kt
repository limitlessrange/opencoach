package dev.opencoach.app.account

import dev.opencoach.app.persistence.JdbcOwnData
import dev.opencoach.app.support.ALL_DATA_TABLES
import dev.opencoach.app.support.TestPostgres
import org.assertj.core.api.Assertions.assertThat
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.springframework.jdbc.datasource.SingleConnectionDataSource
import tools.jackson.databind.json.JsonMapper
import java.nio.file.Files
import java.nio.file.Path

/**
 * ADR 0049 section 1.1: the list of what the export holds is checked against the MIGRATED schema, so a new table, a new bytea column or a
 * new secret-looking column cannot slip into (or out of) the export unseen, and against the fixture the clients and the review read.
 */
@Tag("guard")
class OwnTablesTest {

    private val postgres = TestPostgres.newDatabase()
    private val owner = SingleConnectionDataSource(postgres.url, postgres.user, postgres.secret, true)
    private val jdbc = JdbcTemplate(owner).also {
        Flyway.configure().dataSource(DriverManagerDataSource(postgres.url, postgres.user, postgres.secret)).load().migrate()
    }
    private val fixture = JsonMapper.builder().build().readTree(Files.readString(Path.of("../../docs/adr/0049-fixtures/export-omitted.json")))

    private fun strings(sql: String, vararg args: Any): List<String> = jdbc.queryForList(sql, String::class.java, *args).filterNotNull()

    private val schemaTables get() = strings("SELECT tablename FROM pg_tables WHERE schemaname = 'public'")

    @Test
    fun `every table of the schema is in the export list or in the list of what stays out, never both`() {
        val exported = OwnTables.EXPORTED.map { it.name }
        val left = OwnTables.NOT_EXPORTED.keys
        assertThat(exported).doesNotHaveDuplicates()
        assertThat(exported.intersect(left)).describedAs("in both lists").isEmpty()
        assertThat(exported + left).describedAs("the schema's tables and the two lists").containsExactlyInAnyOrderElementsOf(schemaTables)
    }

    @Test
    fun `every table with a user_id is in the lists, and the two left out are the sealed secrets and the push addresses`() {
        assertThat(OwnTables.EXPORTED.map { it.name } + OwnTables.NOT_EXPORTED.keys.intersect(ALL_DATA_TABLES.toSet()))
            .containsExactlyInAnyOrderElementsOf(ALL_DATA_TABLES)
        assertThat(OwnTables.NOT_EXPORTED.keys.intersect(ALL_DATA_TABLES.toSet())).containsExactlyInAnyOrder("integration_secret", "push_subscription")
        val withUserId = strings(
            "SELECT table_name FROM information_schema.columns WHERE table_schema = 'public' AND column_name = 'user_id' AND data_type = 'bigint' AND is_nullable = 'NO'",
        )
        assertThat(OwnTables.EXPORTED.map { it.name }).describedAs("exported tables have user_id, which every statement names").isSubsetOf(withUserId)
    }

    @Test
    fun `the retention groups are the ones of ADR 0049 section 2_2, each table in exactly one`() {
        fun named(predicate: (Retention) -> Boolean) = OwnTables.EXPORTED.filter { predicate(it.retention) }.map { it.name }

        val byCalendarDate = listOf(
            "daily_summary", "sleep", "hrv", "body_battery", "stress", "vo2_max", "daily_heart_rate", "fitness_age", "daily_progress", "morning_checkin",
            "journal_entry", "journal_moment", "exercise_done", "weight_entry", "manual_weigh_in", "food_entry", "garmin_food_day", "food_day",
            "food_target_day", "food_meal_skip", "fatigue_check", "energy_battery_day",
        )
        fun dayColumn(table: OwnTable): String? = ((table.retention as? Retention.History)?.date as? HistoryDate.Day)?.column
        assertThat(OwnTables.EXPORTED.filter { dayColumn(it) == "calendar_date" }.map { it.name }).containsExactlyInAnyOrderElementsOf(byCalendarDate)
        assertThat(named { it is Retention.History && it.date == HistoryDate.OpenSpot }).containsExactly("body_log")
        assertThat(named { it is Retention.History && it.date == HistoryDate.ActivityStart }).containsExactly("activity")
        assertThat(named { it is Retention.History && it.date == HistoryDate.WholeWeek }).containsExactly("week_plan")
        val otherDay = OwnTables.EXPORTED.filter { dayColumn(it) != null && dayColumn(it) != "calendar_date" }.associate { it.name to checkNotNull(dayColumn(it)) }
        assertThat(otherDay).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                "manual_workout" to "workout_date", "energy_moment" to "local_date", "energy_question" to "local_date", "plan_override" to "on_date",
                "notification_sent" to "local_date", "week_message" to "week_start",
            ),
        )
        assertThat(OwnTables.EXPORTED.single { it.name == "sync_run" }.retention).isEqualTo(Retention.History(HistoryDate.Moment("started_at")))
        assertThat(OwnTables.EXPORTED.single { it.name == "coach_message" }.retention).isEqualTo(Retention.Chats("created_at"))
        assertThat(named { it == Retention.OwnPeriod }).containsExactlyInAnyOrder("coach_daily_note", "coach_model_usage", "feedback", "calendar_busy")
        assertThat(named { it == Retention.Never } + OwnTables.NOT_EXPORTED.keys.intersect(ALL_DATA_TABLES.toSet())).containsExactlyInAnyOrder(
            "coach_profile", "body_profile", "weight_goal", "heart_rate_zones", "coach_focus", "workout_template", "strength_exercise_setting", "strength_pin",
            "strength_advice_state", "food_own_product", "food_saved_meal", "food_saved_meal_item", "food_portion_memory", "energy_category", "energy_settings",
            "energy_exercise", "user_display", "user_onboarding", "user_functions", "notification_settings", "push_subscription", "integration_secret", "calendar_feed",
            "calendar_device_removed", "mealie_connection", "mealie_recipe", "coach_connection", "garmin_connection", "sync_state", "data_retention",
            "route_settings",
        )
    }

    @Test
    fun `every child names an exported parent, and the schema really deletes it with the parent`() {
        val children = OwnTables.EXPORTED.filter { it.retention is Retention.Child }
        val parents = children.map { (it.retention as Retention.Child).parent }.toSet()
        assertThat(parents).containsExactlyInAnyOrder("activity", "body_battery", "coach_message", "week_plan", "energy_battery_day")
        for (parent in parents) {
            assertThat(OwnTables.EXPORTED.single { it.name == parent }.retention).describedAs("$parent takes children, so it is itself a group").isNotInstanceOf(Retention.Child::class.java)
        }
        val cascading = jdbc.query(
            """
            SELECT c.conrelid::regclass::text AS child, c.confrelid::regclass::text AS parent
            FROM pg_constraint c WHERE c.contype = 'f' AND c.confdeltype = 'c' AND c.connamespace = 'public'::regnamespace
            """.trimIndent(),
        ) { rs, _ -> rs.getString("child") to rs.getString("parent") }.toSet()
        for (child in children) {
            val parent = (child.retention as Retention.Child).parent
            assertThat(cascading).describedAs("${child.name} is deleted with $parent by ON DELETE CASCADE").contains(child.name to parent)
        }
    }

    @Test
    fun `the files are alphabetical, as the ZIP says`() {
        val names = OwnTables.EXPORTED.map { it.name }
        assertThat(names).isEqualTo(names.sorted())
    }

    @Test
    fun `what is left out is what the fixture says, whole tables and columns`() {
        assertThat(fixture.get("everyTable").values().map { it.asString() }).containsExactly(OwnTables.USER_COLUMN)
        val fixtureTables = (fixture.get("tables").values() + fixture.get("tablesFrom47").values()).map { it.asString() }
        // second_factor and recovery_code come with #47: listed here only once the schema has them.
        val expected = fixtureTables.filter { it in schemaTables || it in fixture.get("tables").values().map { t -> t.asString() } }
        assertThat(OwnTables.NOT_EXPORTED.keys).containsExactlyInAnyOrderElementsOf(expected)

        val fixtureColumns = fixture.get("columns").properties().flatMap { (table, columns) -> columns.values().map { "$table.${it.asString()}" } }
        val ours = OwnTables.EXPORTED.flatMap { table -> table.omit.map { "${table.name}.$it" } }
        assertThat(ours).containsExactlyInAnyOrderElementsOf(fixtureColumns)
        val existing = strings("SELECT table_name || '.' || column_name FROM information_schema.columns WHERE table_schema = 'public'")
        assertThat(existing).describedAs("an omitted column that no longer exists would leave its replacement exported").containsAll(ours)
    }

    @Test
    fun `no exported column is a bytea or has a name that looks like a secret, except the ones the fixture allows`() {
        val suspect = Regex(fixture.get("suspect").asString())
        val allowed = fixture.get("allowed").properties().associate { (table, columns) -> table to columns.values().map { it.asString() }.toSet() }
        val exported = owner.connection.use { connection ->
            OwnTables.EXPORTED.associate { it.name to JdbcOwnData.exportedColumns(connection, it) }
        }
        val bytea = strings("SELECT table_name || '.' || column_name FROM information_schema.columns WHERE table_schema = 'public' AND udt_name = 'bytea'").toSet()
        val problems = exported.flatMap { (table, columns) ->
            columns.mapNotNull { column ->
                when {
                    "$table.$column" in bytea -> "$table.$column is bytea"
                    suspect.containsMatchIn(column) && column !in allowed[table].orEmpty() -> "$table.$column looks like a secret"
                    else -> null
                }
            }
        }
        assertThat(problems).isEmpty()
        assertThat(exported.getValue("coach_model_usage")).describedAs("the allowed names are really exported").contains("input_tokens", "output_tokens", "cached_tokens")
        assertThat(exported.values.flatten()).doesNotContain(OwnTables.USER_COLUMN)
        assertThat(exported.getValue("activity_file")).doesNotContain("fit")
        assertThat(exported.getValue("feedback")).doesNotContain("screenshot")
        assertThat(exported.getValue("calendar_feed")).doesNotContain("secret_ref")
    }

    @Test
    fun `the order of a table is its primary key without user_id, so that two exports of the same data are the same bytes`() {
        val keys = jdbc.query(
            """
            SELECT t.relname AS table_name,
                   array_agg(a.attname ORDER BY k.ord) FILTER (WHERE a.attname <> 'user_id') AS columns
            FROM pg_index x
            JOIN pg_class t ON t.oid = x.indrelid
            CROSS JOIN LATERAL unnest(x.indkey::int2[]) WITH ORDINALITY AS k(attnum, ord)
            JOIN pg_attribute a ON a.attrelid = t.oid AND a.attnum = k.attnum
            WHERE x.indisprimary AND t.relnamespace = 'public'::regnamespace
            GROUP BY t.relname
            """.trimIndent(),
        ) { rs, _ -> rs.getString("table_name") to (rs.getArray("columns")?.array as? Array<*>)?.map { it.toString() }.orEmpty() }.toMap()

        for (table in OwnTables.EXPORTED) {
            val key = keys[table.name]
            if (key == null) {
                // The one table without a primary key (food_meal_skip) is ordered by all of its columns that tell rows apart.
                assertThat(table.order).describedAs("${table.name} has no primary key").contains(",")
                continue
            }
            val order = table.order.split(",").map { it.trim().substringBefore(' ') }
            // A table whose key is user_id alone is ordered by it: one row per person.
            val expected = key.ifEmpty { listOf(OwnTables.USER_COLUMN) }
            assertThat(order).describedAs("order of ${table.name}").isEqualTo(expected)
        }
    }
}
