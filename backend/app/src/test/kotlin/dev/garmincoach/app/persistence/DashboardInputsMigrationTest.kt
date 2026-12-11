package dev.garmincoach.app.persistence

import org.assertj.core.api.Assertions.assertThat
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import dev.garmincoach.app.support.TestPostgres

/** Migrates to V3, stores rows the way the old code left them, then applies V4 and checks the backfill (ADR 0004 section 3). */
class DashboardInputsMigrationTest {

    @Test
    fun `V4 backfills the parsed columns and body battery samples from raw`() {
        TestPostgres.newDatabase().let { postgres ->
            val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
            fun flyway(target: String) = Flyway.configure().dataSource(dataSource).target(target).load()

            flyway("3").migrate()
            val jdbc = JdbcTemplate(dataSource)
            fun summary(date: String, raw: String) =
                jdbc.update("INSERT INTO daily_summary (calendar_date, raw, synced_at) VALUES (?::date, ?::jsonb, now())", date, raw)
            fun sleep(date: String, raw: String) =
                jdbc.update("INSERT INTO sleep (calendar_date, raw, synced_at) VALUES (?::date, ?::jsonb, now())", date, raw)
            fun battery(date: String, raw: String) =
                jdbc.update("INSERT INTO body_battery (calendar_date, raw, synced_at) VALUES (?::date, ?::jsonb, now())", date, raw)

            summary(
                "2026-11-16",
                """{"stress":{"avgLevel":28,"restDurationInMillis":30500999,"lowStressDurationInMillis":12000000,""" +
                    """"mediumStressDurationInMillis":999,"highStressDurationInMillis":"oops"}}""",
            )
            summary("2026-11-17", """{"calendarDate":"2026-11-17"}""")
            sleep(
                "2026-11-16",
                """{"sleepEndTimestampGMT":1794809100000,"sleepNeed":{"actual":495,"baseline":510}}""",
            )
            sleep("2026-11-17", """{"sleepEndTimestampGMT":null}""")
            battery(
                "2026-11-16",
                """{"bodyBatteryValuesArray":[[1763247600000,32],[1763247780000,null],[null,50],[1763248000000,"x"],[1763250000000,96]]}""",
            )
            // The same ts twice in one array: the LAST element wins, like the live mapping.
            battery("2026-11-19", """{"bodyBatteryValuesArray":[[1763500000000,10],[1763500060000,20],[1763500000000,77]]}""")
            battery("2026-11-17", """{"date":"2026-11-17"}""")
            battery("2026-11-18", """{"bodyBatteryValuesArray":null}""")

            flyway("4").migrate()

            fun durations(date: String) = jdbc.queryForMap(
                "SELECT stress_rest_seconds r, stress_low_seconds l, stress_medium_seconds m, stress_high_seconds h FROM daily_summary WHERE calendar_date = ?::date",
                date,
            ).values.toList()
            assertThat(durations("2026-11-16")).containsExactly(30500, 12000, 0, null)
            assertThat(durations("2026-11-17")).containsOnlyNulls()

            fun sleepRow(date: String) = jdbc.queryForMap(
                "SELECT extract(epoch FROM sleep_end)::bigint e, sleep_need_minutes n, sleep_need_baseline_minutes b FROM sleep WHERE calendar_date = ?::date",
                date,
            ).values.toList()
            assertThat(sleepRow("2026-11-16")).containsExactly(1794809100L, 495, 510)
            assertThat(sleepRow("2026-11-17")).containsOnlyNulls()

            val samples = jdbc.queryForList(
                "SELECT calendar_date || '@' || (extract(epoch FROM ts)::bigint) || '=' || level FROM body_battery_sample ORDER BY calendar_date, ts",
                String::class.java,
            )
            assertThat(samples).containsExactly(
                "2026-11-16@1763247600=32", "2026-11-16@1763250000=96",
                "2026-11-19@1763500000=77", "2026-11-19@1763500060=20",
            )
        }
    }
}
