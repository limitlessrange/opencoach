package dev.garmincoach.app.persistence

import org.assertj.core.api.Assertions.assertThat
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import dev.garmincoach.app.support.TestPostgres

/** ADR 0009 section 3 (B9): V6 check-in rows with areas become `body_log` ratings when V7 is applied. */
class BodyLogMigrationTest {

    private data class Migrated(val date: String, val part: String, val severity: String, val created: String, val updated: String)

    @Test
    fun `V7 turns V6 check-in areas into SORE body_log rows per ADR 0009 section 3 and leaves check-ins in place`() {
        TestPostgres.newDatabase().let { postgres ->
            val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
            Flyway.configure().dataSource(dataSource).target("6").load().migrate()
            val jdbc = JdbcTemplate(dataSource)
            fun checkin(date: String, energy: Int, soreness: Int, areas: String, at: String) = jdbc.update(
                "INSERT INTO morning_checkin (calendar_date, energy, soreness, areas, created_at, updated_at) " +
                    "VALUES (?::date, ?, ?, ?::text[], ?::timestamptz, ?::timestamptz)",
                date, energy, soreness, areas, at, "${date}T12:00:00Z",
            )
            checkin("2026-11-10", 3, 2, "{NECK,SHOULDERS}", "2026-11-10T06:00:00Z")
            checkin("2026-11-11", 4, 3, "{LOWER_BACK,ANKLES_FEET}", "2026-11-11T06:00:00Z")
            checkin("2026-11-12", 2, 5, "{KNEES}", "2026-11-12T06:00:00Z")
            checkin("2026-11-13", 5, 1, "{}", "2026-11-13T06:00:00Z")
            checkin("2026-11-14", 3, 4, "{ARMS,UPPER_BACK,HIPS,THIGHS,CALVES}", "2026-11-14T06:00:00Z")
            // A duplicate conflict: the repeated area maps to the same (date, part) twice; ON CONFLICT DO NOTHING keeps one.
            checkin("2026-11-15", 3, 3, "{NECK,NECK}", "2026-11-15T06:00:00Z")

            // One activity per file_status: after V7 only a file that can never arrive has no route to wait for.
            listOf("PENDING", "DONE", "UNAVAILABLE", "FAILED").forEachIndexed { i, status ->
                jdbc.update(
                    "INSERT INTO activity (activity_id, summary_raw, summary_synced_at, file_status) VALUES (?, '{}', now(), ?)",
                    i + 1L, status,
                )
            }

            Flyway.configure().dataSource(dataSource).target("7").load().migrate()

            val rows = jdbc.query(
                "SELECT calendar_date::text d, part, severity, (created_at AT TIME ZONE 'UTC')::text c, (updated_at AT TIME ZONE 'UTC')::text u FROM body_log ORDER BY calendar_date, part",
            ) { rs, _ -> Migrated(rs.getString("d"), rs.getString("part"), rs.getString("severity"), rs.getString("c"), rs.getString("u")) }

            fun at(day: Int) = "2026-11-$day 06:00:00"
            fun upd(day: Int) = "2026-11-$day 12:00:00"
            assertThat(rows).containsExactlyInAnyOrder(
                Migrated("2026-11-10", "neck-back", "MILD", at(10), upd(10)),
                Migrated("2026-11-10", "side-deltoid-left", "MILD", at(10), upd(10)),
                Migrated("2026-11-10", "side-deltoid-right", "MILD", at(10), upd(10)),
                Migrated("2026-11-11", "lower-back", "MODERATE", at(11), upd(11)),
                Migrated("2026-11-11", "ankle-left", "MODERATE", at(11), upd(11)),
                Migrated("2026-11-11", "ankle-right", "MODERATE", at(11), upd(11)),
                Migrated("2026-11-12", "knee-left", "BAD", at(12), upd(12)),
                Migrated("2026-11-12", "knee-right", "BAD", at(12), upd(12)),
                Migrated("2026-11-14", "biceps-left", "BAD", at(14), upd(14)),
                Migrated("2026-11-14", "biceps-right", "BAD", at(14), upd(14)),
                Migrated("2026-11-14", "middle-trapezius-left", "BAD", at(14), upd(14)),
                Migrated("2026-11-14", "middle-trapezius-right", "BAD", at(14), upd(14)),
                Migrated("2026-11-14", "hip-flexor-left", "BAD", at(14), upd(14)),
                Migrated("2026-11-14", "hip-flexor-right", "BAD", at(14), upd(14)),
                Migrated("2026-11-14", "quad-middle-left", "BAD", at(14), upd(14)),
                Migrated("2026-11-14", "quad-middle-right", "BAD", at(14), upd(14)),
                Migrated("2026-11-14", "gastrocnemius-left", "BAD", at(14), upd(14)),
                Migrated("2026-11-14", "gastrocnemius-right", "BAD", at(14), upd(14)),
                Migrated("2026-11-15", "neck-back", "MODERATE", at(15), upd(15)),
            )
            assertThat(
                jdbc.queryForList("SELECT activity_id || ':' || file_status || ':' || route_status FROM activity ORDER BY activity_id", String::class.java),
            ).containsExactly("1:PENDING:PENDING", "2:DONE:PENDING", "3:UNAVAILABLE:NONE", "4:FAILED:NONE")
            // The empty-areas check-in (2026-11-13) creates no rows.
            assertThat(rows.none { it.date == "2026-11-13" }).isTrue()
            assertThat(
                jdbc.queryForList("SELECT DISTINCT source || '/' || kind || '/' || coalesce(answer, '-') FROM body_log", String::class.java),
            ).containsExactly("CHECKIN/SORE/-")

            // soreness is nullable now; the check-ins themselves stay as history.
            assertThat(jdbc.queryForObject("SELECT count(*) FROM morning_checkin", Int::class.java)).isEqualTo(6)
            assertThat(
                jdbc.queryForObject(
                    "SELECT is_nullable FROM information_schema.columns WHERE table_name = 'morning_checkin' AND column_name = 'soreness'",
                    String::class.java,
                ),
            ).isEqualTo("YES")
            jdbc.update("INSERT INTO morning_checkin (calendar_date, energy, soreness, areas, created_at, updated_at) VALUES ('2026-11-20', 3, NULL, '{}', now(), now())")
        }
    }
}
