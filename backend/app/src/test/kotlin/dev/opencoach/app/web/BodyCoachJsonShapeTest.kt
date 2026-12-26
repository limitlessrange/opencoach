package dev.opencoach.app.web

import dev.opencoach.core.TEST_USER
import dev.opencoach.app.support.WebMvcCurrentUser
import dev.opencoach.core.body.BodyAnswer
import dev.opencoach.core.body.BodyKind
import dev.opencoach.core.body.BodyLogRow
import dev.opencoach.core.model.BodyPart
import dev.opencoach.core.body.BodySeverity
import dev.opencoach.core.body.BodySource
import dev.opencoach.core.bodycoach.BodyCoach
import dev.opencoach.core.bodycoach.BodyCoachService
import dev.opencoach.core.bodycoach.DirectTransactions
import dev.opencoach.core.bodycoach.FakeExerciseDone
import dev.opencoach.core.journal.FakeJournalRepository
import dev.opencoach.core.journal.StretchingJournal
import dev.opencoach.core.bodycoach.port.ExerciseDone
import dev.opencoach.core.bodycoach.port.ExerciseLibrarySource
import dev.opencoach.core.strength.FakeAdviceStates
import dev.opencoach.core.strength.FakeStrengthQueries
import dev.opencoach.core.strength.FakeStrengthSettings
import dev.opencoach.core.strength.StrengthService
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.test.json.JsonCompareMode
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import tools.jackson.databind.json.JsonMapper
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * ADR 0016 sections 5 and 8, backend side: the responses built by the real code (library, rules, service, controller,
 * serialisation) from the deterministic fake input of the section 8 scenario must equal `docs/adr/0016-fixtures`
 * STRICT: field names, types, explicit nulls and ordering. The same input is the stub scenario test: exactly the spots
 * and modes of `suggestions.json`. Today = 2026-11-23 (UTC).
 */
@WebMvcTest(controllers = [BodyCoachController::class], properties = ["garmincoach.sync.zone=UTC"])
@Import(StrengthWiring::class, BodyCoachJsonShapeTest.Wiring::class, WebMvcCurrentUser::class)
class BodyCoachJsonShapeTest {

    @TestConfiguration(proxyBeanMethods = false)
    class Wiring {
        @Bean fun exerciseDone() = FakeExerciseDone()
        @Bean fun journal() = FakeJournalRepository()
        @Bean fun bodyCoachService(
            bodyLog: FakeBodyLogRepository, source: ExerciseLibrarySource, coach: BodyCoach, done: FakeExerciseDone, journal: FakeJournalRepository,
            strength: StrengthService, clock: Clock,
        ) = BodyCoachService(bodyLog, source, coach, done, StretchingJournal(journal), strength, DirectTransactions, clock, ZoneId.of("UTC"))
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var bodyLog: FakeBodyLogRepository
    @Autowired lateinit var queries: FakeStrengthQueries
    @Autowired lateinit var done: FakeExerciseDone
    @Autowired lateinit var settings: FakeStrengthSettings
    @Autowired lateinit var states: FakeAdviceStates
    @Autowired lateinit var service: BodyCoachService

    private val b = StrengthBuilder()
    private val fixtures: Path = Path.of("../../docs/adr/0016-fixtures")
    private val at = Instant.parse("2026-11-22T08:00:00Z")

    private fun expected(name: String): String = Files.readString(fixtures.resolve(name))

    private fun check(path: String, fixture: String) {
        mvc.get(path).andExpect {
            status { isOk() }
            content { json(expected(fixture), JsonCompareMode.STRICT) }
        }
    }

    private fun rate(date: String, part: BodyPart, kind: BodyKind?, severity: BodySeverity?, answer: BodyAnswer? = null) =
        bodyLog.rows.add(BodyLogRow(LocalDate.parse(date), part, kind, severity, answer, null, null, BodySource.USER, at, at))

    @BeforeEach
    fun reset() {
        bodyLog.rows.clear()
        queries.stored.clear()
        done.rows.clear()
        settings.saved.clear()
        states.decided.clear()
    }

    /** The section 8 scenario (the body-log side; the strength side is [b] `romanianDeadlift`). */
    private fun scenario() {
        // lower back SORE MODERATE since D-2, entered every day
        for (d in 21..23) rate("2026-11-$d", BodyPart.LOWER_BACK, BodyKind.SORE, BodySeverity.MODERATE)
        // right inner hamstring STIFF MILD since D-1, entered today
        for (d in 22..23) rate("2026-11-$d", BodyPart.HAMSTRING_INNER_RIGHT, BodyKind.STIFF, BodySeverity.MILD)
        // left middle trapezius STIFF MILD since D-1 with an earlier closed episode in the last 42 days
        rate("2026-11-05", BodyPart.MIDDLE_TRAPEZIUS_LEFT, BodyKind.STIFF, BodySeverity.MILD)
        rate("2026-11-07", BodyPart.MIDDLE_TRAPEZIUS_LEFT, null, null, BodyAnswer.GONE)
        rate("2026-11-22", BodyPart.MIDDLE_TRAPEZIUS_LEFT, BodyKind.STIFF, BodySeverity.MILD)
        // left knee PAIN MILD since D-1 (joint part), right gastrocnemius PAIN BAD since D-3
        rate("2026-11-22", BodyPart.KNEE_LEFT, BodyKind.PAIN, BodySeverity.MILD)
        rate("2026-11-20", BodyPart.GASTROCNEMIUS_RIGHT, BodyKind.PAIN, BodySeverity.BAD)
        b.romanianDeadlift(queries)
        done.upsert(TEST_USER, ExerciseDone(LocalDate.of(2026, 11, 23), "Hug_Knees_To_Chest", "lower-back", false, at))
    }

    @Test
    fun `the section 8 scenario is exactly the suggestions fixture, spots and modes included`() {
        scenario()

        check("/api/body/suggestions", "suggestions.json")
    }

    @Test
    fun `the section 8 scenario gives these spots and modes in this order`() {
        scenario()

        val spots = service.suggestions(TEST_USER).spots

        assertThat(spots.map { "${it.part.id} ${it.mode} physio=${it.physio} recurring=${it.recurring}" }).containsExactly(
            "lower-back STRETCH physio=false recurring=false",
            "hamstring-inner-right STRETCH physio=false recurring=false",
            "middle-trapezius-left STRETCH physio=false recurring=true",
            "knee-left GENTLE physio=true recurring=false",
            "gastrocnemius-right REST physio=true recurring=false",
        )
    }

    @Test
    fun `no open spot is the suggestions-empty fixture`() {
        check("/api/body/suggestions", "suggestions-empty.json")
    }

    @Test
    fun `one open spot is the suggestions-part fixture, its held list is empty because the knee holds the deadlift`() {
        scenario()

        check("/api/body/suggestions/lower-back", "suggestions-part.json")
        mvc.get("/api/body/suggestions/knee-left").andExpect {
            status { isOk() }
            jsonPath("$.spot.mode") { value("GENTLE") }
            jsonPath("$.held[0].adviceId") { value("HOLD:DEADLIFT.ROMANIAN_DEADLIFT:99002075511") }
            jsonPath("$.held[0].part") { value("knee-left") }
            jsonPath("$.held[0].stayKg") { value(30.0) }
        }
    }

    @Test
    fun `a part without an open spot is the suggestions-part-closed fixture`() {
        scenario()

        check("/api/body/suggestions/biceps-left", "suggestions-part-closed.json")
    }

    @Test
    fun `the exercise is the exercise fixture`() {
        check("/api/exercises/Seated_Floor_Hamstring_Stretch", "exercise.json")
    }

    @Test
    fun `with the stub's whole strength history the goblet squat is held by the sore lower back as well`() {
        // ADR 0016 section 8 keeps the goblet squat's ADD_WEIGHT in the strength-hold fixture, but the rules hold it
        // (glutes are in both partMuscles(lower-back) and muscles(SQUAT.GOBLET_SQUAT)). The code follows the rules.
        scenario()
        b.overviewWorld(queries)
        b.romanianDeadlift(queries)

        val held = service.suggestions(TEST_USER).held

        assertThat(held.map { it.exerciseKey }).containsExactly("DEADLIFT.ROMANIAN_DEADLIFT", "SQUAT.GOBLET_SQUAT")
        assertThat(held.map { it.part.id }).containsOnly("knee-left")
    }
}
