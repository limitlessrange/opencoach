package dev.garmincoach.app.status

import ch.qos.logback.classic.Level
import dev.garmincoach.core.owner.*
import ch.qos.logback.classic.Logger
import dev.garmincoach.app.persistence.JdbcDashboardInputs
import dev.garmincoach.app.persistence.JdbcStatusQueries
import dev.garmincoach.core.dashboard.DashboardService
import dev.garmincoach.core.fitness.TodayRecovery
import dev.garmincoach.core.fitness.Vo2Series
import dev.garmincoach.core.fitness.WeekEvaluation
import dev.garmincoach.core.fitness.WeekInputs
import dev.garmincoach.core.fitness.WeekPush
import dev.garmincoach.core.fitness.WeekSignal
import dev.garmincoach.core.fitness.WeekVerdict
import dev.garmincoach.core.fitness.WeekVerdictRules
import dev.garmincoach.core.fitness.WeekVerdictService
import dev.garmincoach.core.insights.Valence
import dev.garmincoach.core.model.DateRange
import dev.garmincoach.core.status.RecoveryRules
import org.slf4j.LoggerFactory
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.jdbc.core.simple.JdbcClient
import java.time.LocalDate
import java.util.Locale

/**
 * ADR 0020 W6 calibration gate: the distribution of the weekly verdict over the stored data, COUNTS ONLY.
 * Same read-only construction as [S28Distribution] (readOnly connection, no Flyway, no Spring context, logging off);
 * no date, value or per-week line is ever printed.
 */
object WeekDistribution {
    fun run(jdbcUrl: String, user: String, password: String, lastDay: LocalDate): String {
        val root = LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME) as Logger
        val previous = root.level
        root.level = Level.OFF
        try {
            return counts(S28Distribution.dataSource(jdbcUrl, user, password), lastDay)
        } finally {
            root.level = previous
        }
    }

    private fun counts(dataSource: javax.sql.DataSource, lastDay: LocalDate): String {
        val client = JdbcClient.create(dataSource)
        val inputs = JdbcDashboardInputs(NamedParameterJdbcTemplate(dataSource))
        val dashboards = DashboardService(inputs)
        val queries = JdbcStatusQueries(client)
        val first = inputs.firstStoredDay() ?: return "no data stored\n"
        val dates = DateRange(first, lastDay).dates().toList()
        val (sport, vo2) = Vo2Series.of(queries.vo2Max(DateRange(first.minusDays(WeekVerdictService.FITNESS_DAYS), lastDay)))
        val fitnessAge = queries.fitnessAge(DateRange(first.minusDays(WeekVerdictService.FITNESS_DAYS), lastDay)).sortedBy { it.date }
        val week = WeekInputs(dashboards.dashboards(dates, first), sport, vo2, fitnessAge, first)

        // Sundays inside the data range.
        val firstSunday = first.plusDays(((7 - first.dayOfWeek.value) % 7).toLong())
        val sundays = generateSequence(firstSunday) { it.plusDays(7) }.takeWhile { !it.isAfter(lastDay) }.toList()
        val settled = sundays.associateWith { WeekVerdictRules.evaluate(it, week) }

        // Per day: settled verdict of its ISO week (Sunday before) and the rolling evaluation (the early rule).
        val earlyDays = mutableListOf<LocalDate>()
        val effectiveWatchDay = HashSet<LocalDate>()
        var daysRead = 0
        for (day in generateSequence(first) { it.plusDays(1) }.takeWhile { !it.isAfter(lastDay) }) {
            val sunday = WeekVerdictService.settledEnd(day)
            val s = settled[sunday] ?: WeekVerdictRules.evaluate(sunday, week)
            val served = week.dashboards[day]?.takeIf { it.sleep.duration.value != null }?.let { RecoveryRules.evaluate(it).state }
            val rolling = WeekVerdictRules.evaluate(day, week, TodayRecovery(day, served))
            daysRead++
            val early = rolling.verdict == WeekVerdict.WATCH && s.verdict != WeekVerdict.WATCH
            if (early) earlyDays += day
            if (early || s.verdict == WeekVerdict.WATCH) effectiveWatchDay += day
        }
        val earlyWeeks = earlyDays.map { WeekVerdictService.settledEnd(it) }.toSet().size
        val strength = client.sql(
            "SELECT (start_time_local)::date FROM activity WHERE type_key = 'strength_training' AND start_time_local IS NOT NULL",
        ).query(java.sql.Date::class.java).list().mapNotNull { it?.toLocalDate() }.filter { it in first..lastDay }

        val evals = settled.values.toList()
        val scored = evals.filter { it.verdict != null }
        return buildString {
            appendLine("ADR 0020 week distribution (counts only)")
            appendLine("settled weeks (Sunday inside data): ${evals.size}; days read: $daysRead")
            appendLine("settled verdict")
            for (v in WeekVerdict.entries) appendLine(line(v.name, evals.count { it.verdict == v }, evals.size))
            appendLine(line("null-LEARNING", evals.count { it.verdict == null && it.availability.status.name == "LEARNING" }, evals.size))
            appendLine(line("null-NO_DATA", evals.count { it.verdict == null && it.availability.status.name == "NO_DATA" }, evals.size))
            appendLine("per row, over scored weeks (verdict non-null): ${scored.size}")
            appendLine(String.format(Locale.ROOT, "  %-12s %7s %7s %7s %7s", "row", "FITTER", "CAREFUL", "NONE", "judged"))
            for (signal in WeekSignal.entries) {
                val rows = scored.map { e -> e.evidence.first { it.signal == signal } }
                appendLine(
                    String.format(
                        Locale.ROOT, "  %-12s %7d %7d %7d %7d", signal.name,
                        rows.count { it.push == WeekPush.FITTER }, rows.count { it.push == WeekPush.CAREFUL },
                        rows.count { it.push == WeekPush.NONE }, rows.count { it.judged },
                    ),
                )
            }
            appendLine("LOAD strong weeks: ${scored.count { e -> e.evidence.any { it.strong } }}")
            appendLine("RECOVERY CAREFUL weeks: ${scored.count { e -> e.evidence.any { it.signal == WeekSignal.RECOVERY && it.push == WeekPush.CAREFUL } }}")
            appendLine("early warning")
            appendLine("  days with early WATCH (settled not WATCH): ${earlyDays.size} of $daysRead")
            appendLine("  distinct weeks with at least one such day: $earlyWeeks")
            val watch = evals.filter { it.verdict == WeekVerdict.WATCH }
            val loadWatch = watch.count { loadPushes(it) }
            appendLine("WATCH weeks: ${watch.size}; with LOAD > 1.3: $loadWatch; only recovery/HR signals: ${watch.size - loadWatch}")
            appendLine("FITTER blocked by a WORSE VO2/fitness-age row: ${scored.count { blocked(it) }}")
            appendLine("strength sessions in range: ${strength.size}; in an effective-WATCH day: ${strength.count { it in effectiveWatchDay }}")
        }
    }

    private fun loadPushes(e: WeekEvaluation) = e.evidence.any { it.signal == WeekSignal.LOAD && it.push == WeekPush.CAREFUL }

    private fun blocked(e: WeekEvaluation): Boolean {
        val rows = e.evidence
        val careful = rows.count { it.push == WeekPush.CAREFUL }
        val fitter = rows.count { it.push == WeekPush.FITTER }
        return e.verdict != WeekVerdict.WATCH && fitter >= WeekVerdictRules.MIN_PUSHES && careful == 0 &&
            rows.take(2).any { it.valence == Valence.WORSE }
    }

    private fun line(code: String, n: Int, of: Int) =
        String.format(Locale.ROOT, "  %-14s %4d  %5.1f %%", code, n, if (of == 0) 0.0 else 100.0 * n / of)
}
