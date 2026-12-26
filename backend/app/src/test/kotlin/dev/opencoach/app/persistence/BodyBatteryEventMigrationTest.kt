package dev.opencoach.app.persistence

import dev.opencoach.app.scope.ScopedDataSource
import dev.opencoach.app.scope.UserScope
import dev.opencoach.app.support.testUser
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import dev.opencoach.app.garmin.GarminClientDataSource
import dev.opencoach.app.support.loopbackUrl
import dev.opencoach.app.support.loopbackWireMock
import dev.opencoach.app.support.stubToken
import dev.opencoach.core.model.DateRange
import dev.opencoach.garmin.ApiKeySupplier
import dev.opencoach.garmin.GarminClientConfig
import dev.opencoach.garmin.GarminPersonalApiClient
import org.assertj.core.api.Assertions.assertThat
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import dev.opencoach.app.support.TestPostgres
import java.net.URI
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * ADR 0010 section 4: V8 backfills `body_battery_event` from `body_battery.raw`, and the rows must equal what the live
 * mapping (`GarminClientDataSource` + `JdbcWellnessRepository`) stores for the same raw.
 *
 * The duplicate (type, start) element has DIFFERENT values (impact 12, then 9): both paths keep the last one.
 */
class BodyBatteryEventMigrationTest {

    private val day = LocalDate.parse("2026-11-16")

    private val raw = """{"date":"2026-11-16","charged":64,"drained":71,"bodyBatteryActivityEvent":[""" +
        """{"eventType":"ACTIVITY","eventStartTimeGmt":"2026-11-16T17:00:00.000","timezoneOffset":3600000,"durationInMilliseconds":3000000,"bodyBatteryImpact":-12,"feedbackType":"EXERCISE_TRAINING_EFFECT_3","shortFeedback":"HARD_WORKOUT"},""" +
        """{"eventType":"RECOVERY","eventStartTimeGmt":"2026-11-16T14:10:00","durationInMilliseconds":2999999,"bodyBatteryImpact":12},""" +
        """{"eventType":"STRESS","eventStartTimeGmt":"2026-11-16T08:30:00.5"},""" +
        """{"eventStartTimeGmt":"2026-11-16T10:00:00.000","bodyBatteryImpact":1},""" +
        """{"eventType":"NAP","durationInMilliseconds":60000},""" +
        """{"eventType":"RECOVERY","eventStartTimeGmt":"2026-11-16T14:10:00.000","durationInMilliseconds":2999999,"bodyBatteryImpact":9},""" +
        """{"eventType":"SLEEP","eventStartTimeGmt":"2026-11-15T22:30:00.000","durationInMilliseconds":27000000,"bodyBatteryImpact":55}""" +
        """]}"""

    private data class Row(val type: String, val start: Instant, val durationSeconds: Long?, val impact: Int?, val feedback: String?, val short: String?)

    private fun rows(jdbc: JdbcTemplate, date: LocalDate) = jdbc.query(
        "SELECT event_type, start_utc, duration_s, impact, feedback_type, short_feedback FROM body_battery_event WHERE calendar_date = ? ORDER BY start_utc, event_type",
        { rs, _ ->
            Row(
                rs.getString("event_type"), rs.getTimestamp("start_utc").toInstant(),
                rs.getObject("duration_s", Long::class.javaObjectType), rs.getObject("impact", Int::class.javaObjectType),
                rs.getString("feedback_type"), rs.getString("short_feedback"),
            )
        },
        date,
    )

    @Test
    fun `V8 backfills body battery events from raw, equal to what the live mapping stores for the same raw`() {
        TestPostgres.newDatabase().let { postgres ->
            val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)
            Flyway.configure().dataSource(dataSource).target("7").load().migrate()
            val jdbc = JdbcTemplate(dataSource)
            fun battery(date: String, rawJson: String) =
                jdbc.update("INSERT INTO body_battery (calendar_date, raw, synced_at) VALUES (?::date, ?::jsonb, now())", date, rawJson)
            battery("2026-11-16", raw)
            // Rows V8 must survive: a malformed time, a time with a space, non-object elements, a non-array, no key at all.
            battery(
                "2026-11-15",
                """{"bodyBatteryActivityEvent":[{"eventType":"X","eventStartTimeGmt":"not a time"},""" +
                    """{"eventType":"Y","eventStartTimeGmt":"2026-11-15 17:00:00"},5,null,{"eventType":7,"eventStartTimeGmt":"2026-11-15T17:00:00"}]}""",
            )
            battery("2026-11-14", """{"bodyBatteryActivityEvent":"oops"}""")
            battery("2026-11-13", """{"date":"2026-11-13"}""")

            Flyway.configure().dataSource(dataSource).target("8").load().migrate()

            val backfilled = rows(jdbc, day)
            assertThat(backfilled.map { it.type }).containsExactly("SLEEP", "STRESS", "RECOVERY", "ACTIVITY")
            assertThat(rows(jdbc, LocalDate.parse("2026-11-15"))).isEmpty()
            assertThat(rows(jdbc, LocalDate.parse("2026-11-14"))).isEmpty()
            assertThat(rows(jdbc, LocalDate.parse("2026-11-13"))).isEmpty()

            // Now the live path for the very same raw replaces the day's rows; they must come out identical. The live
            // repository is today's, so the schema is too (V13 makes the rows the placeholder owner's), and it runs as
            // the app does: through the scoped DataSource, as the owner.
            Flyway.configure().dataSource(dataSource).load().migrate()
            val owner = checkNotNull(jdbc.queryForObject("SELECT min(id) FROM app_user", Long::class.java))
            val server = loopbackWireMock()
            try {
                server.stubToken()
                server.stubFor(
                    get(urlPathEqualTo("/wellness-service/wellness/bodyBattery/reports/daily"))
                        .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("[$raw]")),
                )
                val clock = Clock.fixed(Instant.parse("2026-11-18T10:00:00Z"), ZoneOffset.UTC)
                val config = GarminClientConfig(baseUrl = URI.create(server.loopbackUrl), minRequestInterval = Duration.ZERO)
                val source = GarminClientDataSource(GarminPersonalApiClient(config, ApiKeySupplier { "secret" }), clock, zone = clock.zone)
                val repository = JdbcWellnessRepository(NamedParameterJdbcTemplate(ScopedDataSource(dataSource)), clock)
                UserScope.run(owner) { repository.upsertBodyBattery(testUser(), source.bodyBattery(DateRange(day, day))) }
            } finally {
                server.stop()
            }

            assertThat(rows(jdbc, day)).isEqualTo(backfilled)
            assertThat(backfilled.first { it.type == "RECOVERY" }).isEqualTo(
                Row("RECOVERY", Instant.parse("2026-11-16T14:10:00Z"), 2999, 9, null, null),
            )
        }
    }
}
