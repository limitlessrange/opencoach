package dev.opencoach.app.persistence

import dev.opencoach.app.support.ALL_DATA_TABLES
import dev.opencoach.app.support.DATA_TABLES
import dev.opencoach.app.support.NON_DATA_TABLES
import dev.opencoach.app.support.TestPostgres
import dev.opencoach.app.support.rowsPerTable
import dev.opencoach.app.support.seedEveryDataTable
import org.assertj.core.api.Assertions.assertThat
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.springframework.jdbc.datasource.SingleConnectionDataSource

/**
 * ADR 0019 sections 1-2, U3, U10 on a fully migrated database, read over the owner connection: every table that is not
 * on the allow-list has user_id, a policy and row-level security; keys and indexes lead with user_id; the app role can
 * do nothing but read and write rows; deleting a user removes all of their data and nobody else's.
 */
@Tag("guard")
class MultiUserSchemaTest {

    private val postgres = TestPostgres.newDatabase()
    private val owner = SingleConnectionDataSource(postgres.url, postgres.user, postgres.secret, true)
    private val jdbc = JdbcTemplate(owner).also {
        Flyway.configure().dataSource(DriverManagerDataSource(postgres.url, postgres.user, postgres.secret)).load().migrate()
    }

    private fun strings(sql: String, vararg args: Any): List<String> = jdbc.queryForList(sql, String::class.java, *args).filterNotNull()

    @Test
    fun `every table except app_user, auth_session and flyway_schema_history has user_id, a policy and row-level security on`() {
        val tables = strings("SELECT tablename FROM pg_tables WHERE schemaname = 'public'")
        val dataTables = tables - NON_DATA_TABLES
        assertThat(tables).containsAll(NON_DATA_TABLES)
        assertThat(dataTables).containsExactlyInAnyOrderElementsOf(ALL_DATA_TABLES)

        val withUserId = strings(
            "SELECT table_name FROM information_schema.columns WHERE table_schema = 'public' AND column_name = 'user_id' " +
                "AND data_type = 'bigint' AND is_nullable = 'NO'",
        )
        val withPolicy = strings(
            "SELECT tablename FROM pg_policies WHERE schemaname = 'public' AND " +
                "qual LIKE '%user_id = (NULLIF(current_setting(''garmincoach.user_id''::text, true), ''''::text))::bigint%' AND " +
                "with_check LIKE '%user_id = (NULLIF(current_setting(''garmincoach.user_id''::text, true), ''''::text))::bigint%'",
        )
        val withRls = strings("SELECT relname FROM pg_class WHERE relnamespace = 'public'::regnamespace AND relkind = 'r' AND relrowsecurity")
        val missing = dataTables.filter { it !in withUserId || it !in withPolicy || it !in withRls }
        assertThat(missing).describedAs("data tables without user_id, policy or row-level security").isEmpty()
        // The allow-list really is exempt (otherwise the app could not log in or migrate).
        assertThat(withRls).doesNotContainAnyElementsOf(NON_DATA_TABLES)
    }

    @Test
    fun `every data table has exactly one policy, permissive for all commands and everyone, with the user_id check and nothing else`() {
        // Policies combine: a second PERMISSIVE policy (e.g. USING (true)) would be OR-ed in and open the table, and a
        // policy for one command or one role only would leave the others unguarded. So the whole set is pinned.
        val userCheck = "(user_id = (NULLIF(current_setting('garmincoach.user_id'::text, true), ''::text))::bigint)"
        val policies = jdbc.query(
            "SELECT tablename, policyname, permissive, roles::text AS roles, cmd, qual, with_check FROM pg_policies WHERE schemaname = 'public'",
        ) { rs, _ ->
            rs.getString("tablename") to listOf(
                rs.getString("policyname"), rs.getString("permissive"), rs.getString("roles"), rs.getString("cmd"),
                rs.getString("qual"), rs.getString("with_check"),
            )
        }.groupBy({ it.first }, { it.second })

        assertThat(policies).isEqualTo(
            ALL_DATA_TABLES.associateWith { listOf(listOf("user_isolation", "PERMISSIVE", "{public}", "ALL", userCheck, userCheck)) },
        )
    }

    @Test
    fun `every primary key, unique constraint and index of a data table starts with user_id, except the id of sync_run`() {
        val firstColumns = jdbc.query(
            """
            SELECT t.relname AS table_name, i.relname AS index_name, a.attname AS first_column
            FROM pg_index x
            JOIN pg_class t ON t.oid = x.indrelid
            JOIN pg_class i ON i.oid = x.indexrelid
            JOIN pg_attribute a ON a.attrelid = t.oid AND a.attnum = x.indkey[0]
            WHERE t.relnamespace = 'public'::regnamespace
            """.trimIndent(),
        ) { rs, _ -> Triple(rs.getString("table_name"), rs.getString("index_name"), rs.getString("first_column")) }
            .filter { it.first in ALL_DATA_TABLES }

        assertThat(firstColumns.map { it.second }).contains(
            "activity_pkey", "journal_moment_pkey", "strength_advice_state_pkey", "strength_exercise_setting_pkey", "strength_pin_pkey",
            "heart_rate_zones_pkey", "vo2_max_pkey", "daily_progress_pkey", "exercise_done_pkey", "garmin_connection_pkey",
            "sync_state_pkey", "weight_entry_pkey", "weight_entry_date_idx", "weight_goal_pkey", "activity_start_time_idx", "activity_pending_idx", "sync_run_started_at_idx", "body_log_part_idx",
        )
        assertThat(firstColumns.filter { it.third != "user_id" }.map { it.second }).containsExactly("sync_run_pkey")
    }

    @Test
    fun `children reference their parent within the same user, and the body log only loses its tag`() {
        val foreignKeys = strings(
            "SELECT conrelid::regclass || ' ' || pg_get_constraintdef(oid) FROM pg_constraint " +
                "WHERE contype = 'f' AND connamespace = 'public'::regnamespace AND confrelid <> 'app_user'::regclass",
        )
        assertThat(foreignKeys).containsExactlyInAnyOrder(
            "activity_file FOREIGN KEY (user_id, activity_id) REFERENCES activity(user_id, activity_id) ON DELETE CASCADE",
            "activity_heart_rate_sample FOREIGN KEY (user_id, activity_id) REFERENCES activity(user_id, activity_id) ON DELETE CASCADE",
            "activity_route_point FOREIGN KEY (user_id, activity_id) REFERENCES activity(user_id, activity_id) ON DELETE CASCADE",
            "energy_battery_answer FOREIGN KEY (user_id, calendar_date) REFERENCES energy_battery_day(user_id, calendar_date) ON DELETE CASCADE",
            "strength_workout_step FOREIGN KEY (user_id, activity_id) REFERENCES activity(user_id, activity_id) ON DELETE CASCADE",
            "strength_set FOREIGN KEY (user_id, activity_id) REFERENCES activity(user_id, activity_id) ON DELETE CASCADE",
            "body_battery_sample FOREIGN KEY (user_id, calendar_date) REFERENCES body_battery(user_id, calendar_date) ON DELETE CASCADE",
            "body_battery_event FOREIGN KEY (user_id, calendar_date) REFERENCES body_battery(user_id, calendar_date) ON DELETE CASCADE",
            "body_log FOREIGN KEY (user_id, rating_tag_activity_id) REFERENCES activity(user_id, activity_id) ON DELETE SET NULL (rating_tag_activity_id)",
            "body_log FOREIGN KEY (user_id, answer_tag_activity_id) REFERENCES activity(user_id, activity_id) ON DELETE SET NULL (answer_tag_activity_id)",
            // V15 (ADR 0021): a feed or Mealie connection points at its own user's secret; busy time belongs to its own user's feed.
            "calendar_feed FOREIGN KEY (user_id, secret_ref) REFERENCES integration_secret(user_id, ref)",
            "mealie_connection FOREIGN KEY (user_id, secret_ref) REFERENCES integration_secret(user_id, ref)",
            "calendar_busy FOREIGN KEY (user_id, feed_id) REFERENCES calendar_feed(user_id, id) ON DELETE CASCADE",
            // V16 (ADR 0021): a plan's items and proposals belong to their own user's plan and workout.
            "planned_workout FOREIGN KEY (user_id, plan_id) REFERENCES week_plan(user_id, id) ON DELETE CASCADE",
            "planned_meal FOREIGN KEY (user_id, plan_id) REFERENCES week_plan(user_id, id) ON DELETE CASCADE",
            "coach_proposal FOREIGN KEY (user_id, plan_id) REFERENCES week_plan(user_id, id) ON DELETE CASCADE",
            "coach_proposal FOREIGN KEY (user_id, workout_id) REFERENCES planned_workout(user_id, id) ON DELETE CASCADE",
            // V17 (ADR 0021 R16): a model connection points at its own user's sealed key.
            "coach_connection FOREIGN KEY (user_id, api_key_ref) REFERENCES integration_secret(user_id, ref)",
            // V26 (ADR 0025): an action card belongs to a message of its own user and goes with it.
            "coach_action FOREIGN KEY (user_id, message_id) REFERENCES coach_message(user_id, id) ON DELETE CASCADE",
            // V28 (ADR 0026): a workout points at a focus of its own user (it loses only that link), and a planned workout at a workout of its own user.
            "workout_template FOREIGN KEY (user_id, focus_id) REFERENCES coach_focus(user_id, id) ON DELETE SET NULL (focus_id)",
            "planned_workout FOREIGN KEY (user_id, workout_id) REFERENCES workout_template(user_id, id) ON DELETE SET NULL (workout_id)",
            // V36 (ADR 0031): a feel belongs to an activity of its own user and goes with it.
            "activity_feel FOREIGN KEY (user_id, activity_id) REFERENCES activity(user_id, activity_id) ON DELETE CASCADE",
            "plan_override FOREIGN KEY (user_id, workout_id) REFERENCES workout_template(user_id, id) ON DELETE SET NULL (workout_id)",
            // V41 (ADR 0022 F28): an OWN entry points at an own product of its own user and loses only that link when the product goes.
            "food_entry FOREIGN KEY (user_id, own_product_id) REFERENCES food_own_product(user_id, id) ON DELETE SET NULL (own_product_id)",
            // V60 (ADR 0022 F36): a saved meal's items belong to their own user's meal and go with it; an item of an own product loses only that link.
            "food_saved_meal_item FOREIGN KEY (user_id, meal_id) REFERENCES food_saved_meal(user_id, id) ON DELETE CASCADE",
            "food_saved_meal_item FOREIGN KEY (user_id, own_product_id) REFERENCES food_own_product(user_id, id) ON DELETE SET NULL (own_product_id)",
            // V51 (ADR 0034 section 4.4): a moment uses an own category of its own user; a category with moments is archived, never deleted under them.
            "energy_moment FOREIGN KEY (user_id, own_category) REFERENCES energy_category(user_id, id)",
            // ADR 0050 P5 (V66): the iPhone app's device ends with its login, and can only point at the same person's session.
            "push_subscription FOREIGN KEY (user_id, session_id) REFERENCES auth_session(user_id, id) ON DELETE CASCADE",
            // V71 (ADR 0051 H16): a Sunday message is about a plan of its own user and goes with it.
            "week_message FOREIGN KEY (user_id, plan_id) REFERENCES week_plan(user_id, id) ON DELETE CASCADE",
        )
        val toUsers = strings(
            "SELECT conrelid::regclass::text FROM pg_constraint WHERE contype = 'f' AND confrelid = 'app_user'::regclass " +
                "AND pg_get_constraintdef(oid) = 'FOREIGN KEY (user_id) REFERENCES app_user(id) ON DELETE CASCADE'",
        )
        assertThat(toUsers).containsExactlyInAnyOrderElementsOf(ALL_DATA_TABLES + "auth_session" + "second_factor" + "recovery_code")
    }

    @Test
    fun `the app role cannot log in, is no superuser, cannot bypass row-level security, owns nothing and cannot truncate`() {
        val role = jdbc.queryForMap("SELECT rolsuper, rolbypassrls, rolcanlogin, rolcreaterole, rolcreatedb FROM pg_roles WHERE rolname = 'garmincoach_app'")
        assertThat(role).containsExactlyInAnyOrderEntriesOf(
            mapOf("rolsuper" to false, "rolbypassrls" to false, "rolcanlogin" to false, "rolcreaterole" to false, "rolcreatedb" to false),
        )
        val owned = strings(
            "SELECT relname FROM pg_class WHERE relowner = 'garmincoach_app'::regrole " +
                "UNION ALL SELECT nspname FROM pg_namespace WHERE nspowner = 'garmincoach_app'::regrole " +
                "UNION ALL SELECT proname FROM pg_proc WHERE proowner = 'garmincoach_app'::regrole " +
                "UNION ALL SELECT typname FROM pg_type WHERE typowner = 'garmincoach_app'::regrole",
        )
        assertThat(owned).isEmpty()
        // ... while the tables do have an owner: the migrating user.
        assertThat(strings("SELECT DISTINCT tableowner FROM pg_tables WHERE schemaname = 'public'")).containsExactly(postgres.user)

        for (table in ALL_DATA_TABLES + "app_user" + "auth_session" + "second_factor" + "recovery_code") {
            val privileges = listOf("SELECT", "INSERT", "UPDATE", "DELETE", "TRUNCATE").associateWith {
                jdbc.queryForObject("SELECT has_table_privilege('garmincoach_app', ?, ?)", Boolean::class.java, table, it)
            }
            assertThat(privileges).describedAs(table).isEqualTo(
                mapOf("SELECT" to true, "INSERT" to true, "UPDATE" to true, "DELETE" to true, "TRUNCATE" to false),
            )
        }
        assertThat(jdbc.queryForObject("SELECT has_sequence_privilege('garmincoach_app', 'sync_run_id_seq', 'USAGE')", Boolean::class.java)).isTrue()
        // U16: Flyway's own history is not the app's (V13 granted it; the afterMigrate callback revokes it).
        val history = listOf("SELECT", "INSERT", "UPDATE", "DELETE", "TRUNCATE").filter {
            jdbc.queryForObject("SELECT has_table_privilege('garmincoach_app', 'flyway_schema_history', ?)", Boolean::class.java, it) == true
        }
        assertThat(history).isEmpty()
        // A table a later migration creates gets the same grants (ALTER DEFAULT PRIVILEGES).
        jdbc.execute("CREATE TABLE later_table (id bigint)")
        assertThat(jdbc.queryForObject("SELECT has_table_privilege('garmincoach_app', 'later_table', 'INSERT')", Boolean::class.java)).isTrue()
        assertThat(jdbc.queryForObject("SELECT has_table_privilege('garmincoach_app', 'later_table', 'TRUNCATE')", Boolean::class.java)).isFalse()
    }

    @Test
    fun `deleting a user removes their rows from all 28 tables and leaves the other user's rows alone`() {
        val (a, b) = listOf("user-a", "user-b").map { name ->
            checkNotNull(
                jdbc.queryForObject(
                    "INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, 'h', 'USER', now()) RETURNING id",
                    Long::class.java,
                    name,
                ),
            )
        }
        // Both users get the SAME natural keys (activity 1, the same day, ...): the keys are per user now.
        for (user in listOf(a, b)) jdbc.seedEveryDataTable(user, activityId = 1)
        assertThat(jdbc.rowsPerTable(a)).isEqualTo(DATA_TABLES.associateWith { listOf(2L, 1L) })

        jdbc.update("DELETE FROM app_user WHERE id = ?", a)

        assertThat(jdbc.rowsPerTable(b)).isEqualTo(DATA_TABLES.associateWith { listOf(1L, 1L) })
    }

    @Test
    fun `deleting an activity clears only the body log's tag, never its user`() {
        val user = checkNotNull(
            jdbc.queryForObject("INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('tagger', 'h', 'USER', now()) RETURNING id", Long::class.java),
        )
        jdbc.seedEveryDataTable(user, activityId = 7)
        jdbc.update("UPDATE body_log SET answer = 'SAME', answer_tag_activity_id = 7")
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity_route_point", Long::class.java)).isEqualTo(1L)

        jdbc.update("DELETE FROM activity WHERE activity_id = 7")

        assertThat(jdbc.queryForMap("SELECT user_id, rating_tag_activity_id, answer_tag_activity_id FROM body_log"))
            .isEqualTo(mapOf("user_id" to user, "rating_tag_activity_id" to null, "answer_tag_activity_id" to null))
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity_route_point", Long::class.java)).isZero()
    }

    @AfterEach
    fun close() = owner.destroy()
}
