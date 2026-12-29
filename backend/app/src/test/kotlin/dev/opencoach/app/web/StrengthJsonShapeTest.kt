package dev.opencoach.app.web

import dev.opencoach.app.support.WebMvcCurrentUser
import dev.opencoach.core.body.BodyKind
import dev.opencoach.core.body.BodyLogRow
import dev.opencoach.core.model.BodyPart
import dev.opencoach.core.body.BodySeverity
import dev.opencoach.core.body.BodySource
import dev.opencoach.core.TEST_USER
import dev.opencoach.core.strength.AdviceDecision
import dev.opencoach.core.strength.FakeAdviceStates
import dev.opencoach.core.strength.FakeStrengthPins
import dev.opencoach.core.strength.FakeStrengthQueries
import tools.jackson.core.util.DefaultIndenter
import tools.jackson.core.util.DefaultPrettyPrinter
import tools.jackson.core.util.Separators
import tools.jackson.databind.json.JsonMapper
import java.time.Instant
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.context.annotation.Import
import org.springframework.test.json.JsonCompareMode
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import java.nio.file.Files
import java.nio.file.Path

/**
 * ADR 0015 section 5 "Shared fixtures", backend side: responses built by the real code (service + controller +
 * serialisation) from a deterministic fake input must equal the three JSON files in `docs/adr/0015-fixtures` STRICT: field names, types,
 * explicit nulls and ordering. The web and the app read the same files.
 */
@WebMvcTest(controllers = [StrengthController::class], properties = ["garmincoach.sync.zone=UTC"])
@Import(StrengthWiring::class, WebMvcCurrentUser::class)
class StrengthJsonShapeTest {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var queries: FakeStrengthQueries
    @Autowired lateinit var bodyLog: FakeBodyLogRepository

    private val b = StrengthBuilder()

    @Autowired lateinit var pins: FakeStrengthPins
    @Autowired lateinit var states: FakeAdviceStates

    @BeforeEach
    fun noBodyLog() {
        bodyLog.rows.clear()
        pins.pinned.clear()
        states.decided.clear()
    }

    private val fixtures016: Path = Path.of("../../docs/adr/0016-fixtures")
    private val fixtures: Path = Path.of("../../docs/adr/0015-fixtures")

    /** `GARMINCOACH_WRITE_FIXTURES=1` rewrites the fixture files from the served responses (synthetic data only); otherwise they are pinned STRICT. */
    private val writeFixtures = System.getenv("GARMINCOACH_WRITE_FIXTURES") == "1"
    private val printer = DefaultPrettyPrinter(Separators.createDefaultInstance().withObjectNameValueSpacing(Separators.Spacing.AFTER).withArrayEmptySeparator("").withObjectEmptySeparator(""))
        .also { it.indentArraysWith(DefaultIndenter.SYSTEM_LINEFEED_INSTANCE.withLinefeed("\n")) }
        .also { it.indentObjectsWith(DefaultIndenter.SYSTEM_LINEFEED_INSTANCE.withLinefeed("\n")) }
    private val pretty = JsonMapper.builder().defaultPrettyPrinter(printer).enable(tools.jackson.databind.SerializationFeature.INDENT_OUTPUT).build()

    private fun expected(name: String): String = Files.readString(fixtures.resolve(name))

    private fun check(path: String, fixture: String, dir: Path = fixtures) {
        val served = mvc.get(path).andExpect { status { isOk() } }.andReturn().response.contentAsString
        if (writeFixtures) {
            Files.writeString(dir.resolve(fixture), pretty.writeValueAsString(pretty.readTree(served)) + "\n")
        }
        mvc.get(path).andExpect {
            status { isOk() }
            content { json(Files.readString(dir.resolve(fixture)), JsonCompareMode.STRICT) }
        }
    }

    @Test
    fun `an empty history is the strength-empty fixture`() {
        queries.stored.clear()

        check("/api/strength", "strength-empty.json")
    }

    @Test
    fun `the overview is the strength-overview fixture, with both advice kinds, a flat row, a bodyweight exercise and one pinned exercise with five recent sets`() {
        b.overviewWorld(queries)
        pins.pin(TEST_USER, BENCH, Instant.parse("2026-11-10T09:00:00Z"))
        // a third candidate, older than every other session so it stands last, and dismissed: the two open ones stay
        queries.stored += b.free(24500000000, "2026-10-12", "LUNGE", "DUMBBELL_LUNGE", 12.0, 12, 12, 12)
        states.save(TEST_USER, "ADD_WEIGHT:LUNGE.DUMBBELL_LUNGE:24500000000", AdviceDecision.DISMISSED, Instant.parse("2026-10-13T09:00:00Z"))

        check("/api/strength", "strength-overview.json")
    }

    @Test
    fun `a sore lower back turns the deadlift advice into the HOLD of the strength-hold fixture`() {
        b.overviewWorld(queries)
        b.romanianDeadlift(queries)
        val day = java.time.LocalDate.of(2026, 11, 21)
        val at = java.time.Instant.parse("2026-11-21T08:00:00Z")
        bodyLog.rows += BodyLogRow(day, BodyPart.LOWER_BACK, BodyKind.SORE, BodySeverity.MODERATE, null, null, null, BodySource.USER, at, at)

        check("/api/strength", "strength-hold.json", fixtures016)
    }

    @Test
    fun `the exercise response is the strength-exercise fixture`() {
        queries.stored.clear()
        val history = listOf(
            Triple(24700000000L, "2026-09-26", 16.0 to listOf(10, 10, 9)),
            Triple(24700011111L, "2026-10-03", 16.0 to listOf(12, 11, 10)),
            Triple(24700022222L, "2026-10-10", 16.0 to listOf(12, 12, 12)),
            Triple(24700033333L, "2026-10-17", 16.0 to listOf(12, 12, 12)),
            Triple(24700044444L, "2026-10-24", 18.0 to listOf(9, 8, 8)),
            Triple(24700055555L, "2026-10-31", 18.0 to listOf(10, 10, 9)),
            Triple(24700066666L, "2026-11-07", 18.0 to listOf(11, 10, 10)),
            Triple(24700077777L, "2026-11-14", 18.0 to listOf(12, 12, 11)),
            Triple(24801123073L, "2026-11-21", 18.0 to listOf(12, 12, 12)),
        )
        history.forEach { (id, date, bench) -> queries.stored += b.dagB(id, date, bench) }

        check("/api/strength/exercises/$BENCH", "strength-exercise.json")
    }
}
