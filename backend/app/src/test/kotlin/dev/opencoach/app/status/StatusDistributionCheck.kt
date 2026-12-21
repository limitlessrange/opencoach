package dev.opencoach.app.status

import dev.opencoach.app.support.testUser
import ch.qos.logback.classic.Level
import dev.opencoach.core.owner.*
import ch.qos.logback.classic.Logger
import dev.opencoach.app.persistence.JdbcBodyLogRepository
import dev.opencoach.app.persistence.JdbcCheckinRepository
import dev.opencoach.app.persistence.JdbcDashboardInputs
import dev.opencoach.app.persistence.JdbcInsightsQueries
import dev.opencoach.app.persistence.JdbcJournalRepository
import dev.opencoach.app.persistence.JdbcStatusQueries
import dev.opencoach.app.persistence.JdbcWorkoutQueries
import dev.opencoach.core.body.BodyService
import dev.opencoach.core.checkin.CheckinService
import dev.opencoach.core.dashboard.DashboardService
import dev.opencoach.core.fitness.WeekVerdictService
import dev.opencoach.core.insights.InsightsService
import dev.opencoach.core.insights.effectDays
import dev.opencoach.core.status.Phase
import dev.opencoach.core.status.StatusService
import dev.opencoach.core.workout.WorkoutResponseService
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.slf4j.LoggerFactory
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.datasource.DriverManagerDataSource
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale
import java.util.Properties

/**
 * ADR 0014 S28 freeze gate: the distribution of every domain state over the last N mornings, COUNTS ONLY.
 *
 * Read-only by construction: no Spring context, no Flyway, the connection runs with pgjdbc `readOnly=true` and
 * `readOnlyMode=always` (every statement in a read-only transaction, so a write fails), and the only output is the count
 * table (no dates, no values, no per-day lines; logging is switched off while it runs, and a failing day is counted, its
 * message is never printed).
 */
object S28Distribution {
    const val MAX_SHARE = 60
    const val MAX_HEAVY_SHARE = 25
    val HEAVY = setOf("BEHIND", "SHORT", "MUCH_MORE")

    /** The count report of the [days] mornings ending at [lastDay], each read at 09:00 in [zone] with phase MORNING. */
    fun run(jdbcUrl: String, user: String, password: String, days: Int, lastDay: LocalDate, zone: ZoneId): String {
        val root = LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME) as Logger
        val previous = root.level
        root.level = Level.OFF
        try {
            return counts(dataSource(jdbcUrl, user, password), days, lastDay, zone)
        } finally {
            root.level = previous
        }
    }

    internal fun dataSource(url: String, user: String, password: String) = DriverManagerDataSource(url).apply {
        connectionProperties = Properties().apply {
            setProperty("user", user)
            setProperty("password", password)
            setProperty("readOnly", "true")
            setProperty("readOnlyMode", "always")
            setProperty("logServerErrorDetail", "false")
        }
    }

    private fun counts(dataSource: javax.sql.DataSource, days: Int, lastDay: LocalDate, zone: ZoneId): String {
        val client = JdbcClient.create(dataSource)
        val named = NamedParameterJdbcTemplate(dataSource)
        val inputs = JdbcDashboardInputs(named)
        val dashboards = DashboardService(inputs)
        val bodyLog = JdbcBodyLogRepository(client)
        val journal = JdbcJournalRepository(client)
        val checkins = JdbcCheckinRepository(client)
        val workouts = JdbcWorkoutQueries(named)
        val insightsQueries = JdbcInsightsQueries(client)
        val statusQueries = JdbcStatusQueries(client)

        val tally = linkedMapOf<String, MutableMap<String, Int>>()
        fun count(group: String, code: String) {
            val g = tally.getOrPut(group) { sortedMapOf() }
            g[code] = (g[code] ?: 0) + 1
        }
        var failed = 0
        for (back in (days - 1) downTo 0) {
            val day = lastDay.minusDays(back.toLong())
            val clock = Clock.fixed(day.atTime(LocalTime.of(9, 0)).atZone(zone).toInstant(), zone)
            val service = StatusService(
                inputs, BodyService(bodyLog, clock, zone, journal), bodyLog,
                CheckinService(checkins, clock, zone, dashboards), WorkoutResponseService(workouts, dashboards, clock, zone),
                InsightsService(insightsQueries, inputs.effectDays(), inputs, clock, zone), statusQueries, WeekVerdictService(dashboards, inputs, statusQueries), clock, zone, Phase.MORNING,
            )
            val s = try {
                service.status(testUser())
            } catch (_: RuntimeException) {
                failed++
                continue
            }
            count("performing.state", s.performing.state?.name ?: "null")
            count("performing.availability", s.performing.availability.status.name)
            count("recovery.state", s.recovery.state?.name ?: "null")
            count("recovery.availability", s.recovery.availability.status.name)
            count("sleepStress.state", s.sleepStress.state?.name ?: "null")
            count("sleepStress.availability", s.sleepStress.availability.status.name)
            count("night.status", s.night.status.name)
            count("verdict.lead.domain", s.verdict.lead.domain.name)
            count("verdict.call.level", s.verdict.call.level?.name ?: "null")
            s.recovery.spots.forEach { count("spot.healingState (spot-days)", it.healingState.name) }
        }
        return report(tally, days, failed)
    }

    private fun pct(n: Int, of: Int) = if (of == 0) 0.0 else 100.0 * n / of

    private fun report(tally: Map<String, Map<String, Int>>, days: Int, failed: Int): String = buildString {
        val read = days - failed
        appendLine("ADR 0014 S28 distribution (counts only): $read mornings read, $failed failed")
        for ((group, codes) in tally) {
            appendLine(group)
            codes.forEach { (code, n) -> appendLine(String.format(Locale.ROOT, "  %-22s %4d  %5.1f %%", code, n, pct(n, read))) }
        }
        appendLine("S28 rules")
        for (domain in listOf("performing.state", "recovery.state", "sleepStress.state")) {
            tally[domain].orEmpty().filterKeys { it != "null" }.forEach { (code, n) ->
                val share = pct(n, read)
                if (share > MAX_SHARE) appendLine(String.format(Locale.ROOT, "  FLAG %s %s %.1f %% > %d %%", domain, code, share, MAX_SHARE))
                if (code in HEAVY && share > MAX_HEAVY_SHARE) {
                    appendLine(String.format(Locale.ROOT, "  FLAG %s %s %.1f %% > %d %%", domain, code, share, MAX_HEAVY_SHARE))
                }
            }
            val flagged = tally[domain].orEmpty().filterKeys { it != "null" }.any { (code, n) ->
                pct(n, read) > MAX_SHARE || (code in HEAVY && pct(n, read) > MAX_HEAVY_SHARE)
            }
            if (!flagged) appendLine("  PASS $domain")
        }
    }
}

/**
 * Runs [S28Distribution] against `GARMINCOACH_S28_JDBC_URL` (only when set). Writes `build/s28-counts.txt`.
 * `GARMINCOACH_S28_USER` / `_PASSWORD` default to garmincoach; `GARMINCOACH_S28_DAYS` defaults to 180, ending yesterday
 * in Europe/Amsterdam.
 */
@EnabledIfEnvironmentVariable(named = "GARMINCOACH_S28_JDBC_URL", matches = ".+")
class StatusDistributionCheck {

    @Test
    fun `S28 counts of every domain state over the last mornings`() {
        val env = System.getenv()
        val zone = ZoneId.of("Europe/Amsterdam")
        val report = S28Distribution.run(
            jdbcUrl = env.getValue("GARMINCOACH_S28_JDBC_URL"),
            user = env["GARMINCOACH_S28_USER"]?.takeIf { it.isNotBlank() } ?: "garmincoach",
            password = env["GARMINCOACH_S28_PASSWORD"]?.takeIf { it.isNotBlank() } ?: "garmincoach",
            days = env["GARMINCOACH_S28_DAYS"]?.toIntOrNull() ?: 180,
            lastDay = LocalDate.now(Clock.system(zone)).minusDays(1),
            zone = zone,
        )
        Files.writeString(Path.of("build/s28-counts.txt"), report)
        println(report)
    }

    @Test
    fun `ADR 0020 counts of the weekly verdict over the stored weeks`() {
        val env = System.getenv()
        val zone = ZoneId.of("Europe/Amsterdam")
        val report = WeekDistribution.run(
            jdbcUrl = env.getValue("GARMINCOACH_S28_JDBC_URL"),
            user = env["GARMINCOACH_S28_USER"]?.takeIf { it.isNotBlank() } ?: "garmincoach",
            password = env["GARMINCOACH_S28_PASSWORD"]?.takeIf { it.isNotBlank() } ?: "garmincoach",
            lastDay = LocalDate.now(Clock.system(zone)).minusDays(1),
        )
        Files.writeString(Path.of("build/week-counts.txt"), report)
        println(report)
    }
}
