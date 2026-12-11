package dev.garmincoach.app.web

import dev.garmincoach.app.support.WebMvcCurrentUser
import dev.garmincoach.app.config.SyncProperties
import dev.garmincoach.core.owner.*
import dev.garmincoach.app.persistence.ClasspathExerciseLibrary
import dev.garmincoach.app.support.MutableClock
import dev.garmincoach.core.bodycoach.BodyCoach
import dev.garmincoach.core.port.ExerciseLibrarySource
import tools.jackson.databind.json.JsonMapper
import dev.garmincoach.core.strength.FakeAdviceStates
import dev.garmincoach.core.strength.FakeStrengthQueries
import dev.garmincoach.core.strength.FakeStrengthSettings
import dev.garmincoach.core.strength.StrengthActivity
import dev.garmincoach.core.strength.StrengthService
import dev.garmincoach.core.strength.StrengthSession
import dev.garmincoach.core.strength.StrengthSet
import dev.garmincoach.core.strength.StrengthStep
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** The effective weekly verdict (ADR 0020) the fake strength wiring serves; none by default. */
class WeekVerdictHolder {
    @Volatile var verdict: dev.garmincoach.core.fitness.WeekVerdict? = null
}

const val BENCH = "BENCH_PRESS.DUMBBELL_BENCH_PRESS"
const val WORKOUT = "Kracht Blok 1 - Dag B"

/** Deterministic fake input for the strength controller tests (UTC, fixed clock). */
@TestConfiguration(proxyBeanMethods = false)
@org.springframework.context.annotation.Import(WebMvcCurrentUser::class)
class StrengthWiring {
    @Bean fun strengthQueries() = FakeStrengthQueries()
    @Bean fun strengthSettings() = FakeStrengthSettings()
    @Bean fun strengthStates() = FakeAdviceStates()
    @Bean fun strengthPins() = dev.garmincoach.core.strength.FakeStrengthPins()
    @Bean fun clock() = MutableClock(Instant.parse("2026-11-23T09:00:00Z"))
    @Bean fun syncProperties() = SyncProperties(zone = ZoneId.of("UTC"))
    @Bean fun bodyLog() = FakeBodyLogRepository()
    @Bean fun exerciseLibrarySource(): ExerciseLibrarySource = ClasspathExerciseLibrary(JsonMapper.builder().build())
    @Bean fun bodyCoach(source: ExerciseLibrarySource) = BodyCoach(source.library(), source.mappings())
    @Bean fun weekVerdict() = WeekVerdictHolder()
    @Bean fun strengthService(
        q: FakeStrengthQueries, s: FakeStrengthSettings, a: FakeAdviceStates, bodyLog: FakeBodyLogRepository, coach: BodyCoach, clock: Clock,
        week: WeekVerdictHolder, pins: dev.garmincoach.core.strength.FakeStrengthPins,
    ) = StrengthService(q, s, a, bodyLog, coach, clock, ZoneId.of("UTC"), pins) { _, _ -> week.verdict }
}

/** Builds stored activities for the fake input. */
class StrengthBuilder {
    private var seq = 0

    fun set(category: String, name: String?, reps: Int?, kg: Double?, step: Int? = null) =
        StrengthSet(seq++, null, category, name, reps, kg, 30.0, step)

    fun step(index: Int, category: String, name: String?, kg: Double?, reps: Int = 12, rounds: Int = 3) =
        StrengthStep(index, "REPS", reps, category, name, kg, rounds)

    fun activity(id: Long, date: String, workout: String?, steps: List<StrengthStep>, sets: List<StrengthSet>): StrengthActivity {
        seq = 0
        val day = LocalDate.parse(date)
        return StrengthActivity(id, LocalDateTime.of(day, LocalTime.of(18, 0)), day.atTime(18, 0).toInstant(java.time.ZoneOffset.UTC), StrengthSession(workout, steps, sets))
    }

    /** A "Dag B" session: dumbbell bench press (step 0) and, when [row] is given, dumbbell row (step 1). */
    fun dagB(id: Long, date: String, bench: Pair<Double, List<Int>>, row: Pair<Double, List<Int>>? = null): StrengthActivity {
        seq = 0
        val steps = buildList {
            add(step(0, "BENCH_PRESS", "DUMBBELL_BENCH_PRESS", bench.first))
            if (row != null) add(step(1, "ROW", "DUMBBELL_ROW", row.first))
        }
        val sets = bench.second.map { set("BENCH_PRESS", "DUMBBELL_BENCH_PRESS", it, bench.first, 0) } +
            row?.second.orEmpty().map { set("ROW", "DUMBBELL_ROW", it, row?.first, 1) }
        val day = LocalDate.parse(date)
        return StrengthActivity(id, LocalDateTime.of(day, LocalTime.of(18, 0)), day.atTime(18, 0).toInstant(java.time.ZoneOffset.UTC), StrengthSession(WORKOUT, steps, sets))
    }

    fun free(id: Long, date: String, category: String, name: String?, kg: Double?, vararg reps: Int): StrengthActivity =
        activity(id, date, null, emptyList(), reps.map { set(category, name, it, kg) })
}

/**
 * The ADR 0015 `strength-overview.json` world (today 2026-11-23): the dumbbell bench press and row, a goblet squat and a
 * plank. Shared by the strength and the pain-aware coach shape tests.
 */
fun StrengthBuilder.overviewWorld(queries: FakeStrengthQueries) {
    queries.stored.clear()
    val dates = listOf("2026-09-26", "2026-10-03", "2026-10-10", "2026-10-17", "2026-10-24", "2026-10-31", "2026-11-07", "2026-11-14")
    dates.forEachIndexed { i, date ->
        queries.stored += dagB(24700000000 + i, date, 16.0 to listOf(12, 12, 12), 22.0 to listOf(12, 12, 12))
    }
    queries.stored += dagB(24801123073, "2026-11-21", 18.0 to listOf(12, 12, 12), 22.0 to listOf(12, 11, 10))
    queries.stored += free(24771000000, "2026-11-04", "SQUAT", "GOBLET_SQUAT", 14.0, 12, 12, 12)
    queries.stored += free(24781100000, "2026-11-18", "SQUAT", "GOBLET_SQUAT", 16.0, 12, 12, 13)
    listOf("2026-10-17", "2026-10-24", "2026-10-31", "2026-11-07", "2026-11-14").forEachIndexed { i, date ->
        queries.stored += free(24600000000 + i, date, "PLANK", null, null, 45)
    }
}

/** Romanian deadlift 3 x 12 at its planned 30 kg: five earlier weekly sessions and the latest (activity 99002075511). */
fun StrengthBuilder.romanianDeadlift(queries: FakeStrengthQueries) {
    val dates = listOf("2026-10-10", "2026-10-17", "2026-10-24", "2026-10-31", "2026-11-07", "2026-11-21")
    dates.forEachIndexed { i, date ->
        val id = if (i == dates.lastIndex) 99002075511 else 99000000000 + i
        queries.stored += activity(
            id, date, WORKOUT, listOf(step(0, "DEADLIFT", "ROMANIAN_DEADLIFT", 30.0)),
            (0..2).map { set("DEADLIFT", "ROMANIAN_DEADLIFT", 12, 30.0, 0) },
        )
    }
}
