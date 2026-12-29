package dev.opencoach.app.web

import dev.opencoach.app.support.WebMvcCurrentUser
import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.core.strength.AdviceDecision
import dev.opencoach.core.strength.ExerciseSettingValues
import dev.opencoach.core.strength.FakeAdviceStates
import dev.opencoach.core.strength.FakeStrengthQueries
import dev.opencoach.core.strength.FakeStrengthSettings
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.put

/**
 * ADR 0015 section 5 as a JSON contract with the ADR 0002 section 6 filter active. Today = 2026-11-23. Fake input: dumbbell
 * bench press in "Kracht Blok 1 - Dag B" planned 18 kg, the last session (2026-11-21) 3 x 12 at 18 kg, so one open
 * UPDATE_WORKOUT advice. One older session is 200 days back (outside every range but 365).
 */
@WebMvcTest(controllers = [StrengthController::class], properties = ["garmincoach.sync.zone=UTC"])
@Import(StrengthWiring::class, WebMvcCurrentUser::class)
class StrengthControllerTest {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var queries: FakeStrengthQueries
    @Autowired lateinit var settings: FakeStrengthSettings
    @Autowired lateinit var states: FakeAdviceStates
    @Autowired lateinit var pins: dev.opencoach.core.strength.FakeStrengthPins

    private val b = StrengthBuilder()
    private val adviceId = "UPDATE_WORKOUT:$BENCH:24801123073"

    @BeforeEach
    fun reset() {
        queries.stored.clear()
        settings.saved.clear()
        states.decided.clear()
        pins.pinned.clear()
        queries.stored += b.dagB(1, "2026-05-01", 16.0 to listOf(12, 12, 12))
        queries.stored += b.dagB(2, "2026-11-14", 18.0 to listOf(12, 12, 11))
        queries.stored += b.dagB(24801123073, "2026-11-21", 18.0 to listOf(12, 12, 12))
    }

    private fun write(path: String, body: String?, origin: String? = ALLOWED_ORIGIN) = mvc.put(path) {
        contentType = MediaType.APPLICATION_JSON
        if (body != null) content = body
        if (origin != null) header("Origin", origin)
    }

    private fun remove(path: String) = mvc.delete(path) { header("Origin", ALLOWED_ORIGIN) }

    private fun ResultActionsDsl.problem(status: Int, code: String) = andExpect {
        status { isEqualTo(status) }
        content { contentTypeCompatibleWith("application/problem+json") }
        jsonPath("$.code") { value(code) }
        jsonPath("$.status") { value(status) }
    }

    private val goodSettings = """{"repLow": 6, "repHigh": 10, "sets": 4, "stepKg": 2.5}"""

    @Test
    fun `GET is 200 with the open advice and the exercise rows`() {
        mvc.get("/api/strength").andExpect {
            status { isOk() }
            jsonPath("$.advice.length()") { value(1) }
            jsonPath("$.advice[0].id") { value(adviceId) }
            jsonPath("$.advice[0].kind") { value("UPDATE_WORKOUT") }
            jsonPath("$.advice[0].toKg") { value(20.0) }
            jsonPath("$.exercises.length()") { value(1) }
            jsonPath("$.exercises[0].exerciseKey") { value(BENCH) }
            jsonPath("$.exercises[0].sessions") { value(3) }
            jsonPath("$.exercises[0].openAdvice") { value(true) }
        }
    }

    @Test
    fun `the exercise key with its dot is a valid path and the default range is 182 days`() {
        mvc.get("/api/strength/exercises/$BENCH").andExpect {
            status { isOk() }
            jsonPath("$.exerciseKey") { value(BENCH) }
            jsonPath("$.from") { value("2026-05-26") }
            jsonPath("$.to") { value("2026-11-23") }
            jsonPath("$.settings.source") { value("WORKOUT") }
            jsonPath("$.sessions.length()") { value(2) }
            jsonPath("$.sessions[0].date") { value("2026-11-14") }
            jsonPath("$.advice[0].id") { value(adviceId) }
        }
    }

    @Test
    fun `days 90, 182 and 365 are the ranges, anything else is a 400 problem`() {
        mvc.get("/api/strength/exercises/$BENCH?days=90").andExpect { jsonPath("$.from") { value("2026-08-26") } }
        mvc.get("/api/strength/exercises/$BENCH?days=182").andExpect { jsonPath("$.sessions.length()") { value(2) } }
        mvc.get("/api/strength/exercises/$BENCH?days=365").andExpect { jsonPath("$.sessions.length()") { value(3) } }
        for (bad in listOf("7", "0", "-90", "abc", "", "90.0", "366")) {
            mvc.get("/api/strength/exercises/$BENCH?days=$bad").problem(400, "INVALID_PARAMETER")
        }
    }

    @Test
    fun `an unknown exercise key is a 404 UNKNOWN_EXERCISE on every exercise endpoint`() {
        mvc.get("/api/strength/exercises/NOPE").problem(404, "UNKNOWN_EXERCISE")
        write("/api/strength/exercises/NOPE/settings", goodSettings).problem(404, "UNKNOWN_EXERCISE")
        remove("/api/strength/exercises/NOPE/settings").problem(404, "UNKNOWN_EXERCISE")
    }

    @Test
    fun `an invalid or missing body on an unknown key is 400 INVALID_SETTINGS, not 404`() {
        write("/api/strength/exercises/NOPE/settings", """{"repLow": 0, "repHigh": 12, "sets": 3, "stepKg": 2.0}""").problem(400, "INVALID_SETTINGS")
        write("/api/strength/exercises/NOPE/settings", null).problem(400, "INVALID_SETTINGS")
    }

    @Test
    fun `PUT settings saves them, answers with the exercise and DELETE goes back to the workout`() {
        write("/api/strength/exercises/$BENCH/settings", goodSettings).andExpect {
            status { isOk() }
            jsonPath("$.exerciseKey") { value(BENCH) }
            jsonPath("$.settings.repLow") { value(6) }
            jsonPath("$.settings.repHigh") { value(10) }
            jsonPath("$.settings.sets") { value(4) }
            jsonPath("$.settings.stepKg") { value(2.5) }
            jsonPath("$.settings.source") { value("SAVED") }
            jsonPath("$.advice.length()") { value(0) } // saved: 4 sets needed, only 3 were done
        }
        assertThat(settings.saved.getValue(BENCH)).isEqualTo(ExerciseSettingValues(6, 10, 4, 2.5))

        remove("/api/strength/exercises/$BENCH/settings").andExpect {
            status { isOk() }
            jsonPath("$.settings.source") { value("WORKOUT") }
            jsonPath("$.advice.length()") { value(1) }
        }
        assertThat(settings.saved).isEmpty()
    }

    @Test
    fun `each settings bound and every malformed body is a 400 INVALID_SETTINGS and stores nothing`() {
        val bad = listOf(
            """{"repLow": 0, "repHigh": 12, "sets": 3, "stepKg": 2.0}""",
            """{"repLow": 13, "repHigh": 12, "sets": 3, "stepKg": 2.0}""",
            """{"repLow": 8, "repHigh": 51, "sets": 3, "stepKg": 2.0}""",
            """{"repLow": 8, "repHigh": 12, "sets": 0, "stepKg": 2.0}""",
            """{"repLow": 8, "repHigh": 12, "sets": 11, "stepKg": 2.0}""",
            """{"repLow": 8, "repHigh": 12, "sets": 3, "stepKg": 0.0}""",
            """{"repLow": 8, "repHigh": 12, "sets": 3, "stepKg": 20.25}""",
            """{"repLow": 8, "repHigh": 12, "sets": 3, "stepKg": 2.3}""",
            """{"repLow": 8.5, "repHigh": 12, "sets": 3, "stepKg": 2.0}""",
            """{"repLow": "8", "repHigh": 12, "sets": 3, "stepKg": 2.0}""",
            """{"repHigh": 12, "sets": 3, "stepKg": 2.0}""",
            """{"repLow": 8, "repHigh": 12, "sets": 3, "stepKg": "2"}""",
            """[1, 2]""",
            """{not json""",
        )
        for (body in bad) write("/api/strength/exercises/$BENCH/settings", body).problem(400, "INVALID_SETTINGS")
        write("/api/strength/exercises/$BENCH/settings", null).problem(400, "INVALID_SETTINGS")
        assertThat(settings.saved).isEmpty()
        write("/api/strength/exercises/$BENCH/settings", """{"repLow": 1, "repHigh": 50, "sets": 10, "stepKg": 20}""").andExpect { status { isOk() } }
        write("/api/strength/exercises/$BENCH/settings", """{"repLow": 8, "repHigh": 12, "sets": 3, "stepKg": 0.25}""").andExpect { status { isOk() } }
    }

    @Test
    fun `done and dismiss answer with the overview, are idempotent and the latest call wins`() {
        write("/api/strength/advice/$adviceId/done", null).andExpect {
            status { isOk() }
            jsonPath("$.advice.length()") { value(0) }
            jsonPath("$.exercises[0].openAdvice") { value(false) }
            jsonPath("$.decided[0].decision") { value("DONE") }
            jsonPath("$.decided[0].advice.id") { value(adviceId) }
        }
        write("/api/strength/advice/$adviceId/done", null).andExpect { status { isOk() } }
        assertThat(states.decided).containsExactly(org.assertj.core.api.Assertions.entry(adviceId, AdviceDecision.DONE))

        write("/api/strength/advice/$adviceId/dismiss", null).andExpect { status { isOk() } }
        assertThat(states.decided).containsExactly(org.assertj.core.api.Assertions.entry(adviceId, AdviceDecision.DISMISSED))
        mvc.get("/api/strength/exercises/$BENCH").andExpect { jsonPath("$.advice.length()") { value(0) } }
    }

    @Test
    fun `an id that is not advice is a 404 NO_ADVICE for done and dismiss`() {
        write("/api/strength/advice/UPDATE_WORKOUT:$BENCH:999/done", null).problem(404, "NO_ADVICE")
        write("/api/strength/advice/nonsense/dismiss", null).problem(404, "NO_ADVICE")
        assertThat(states.decided).isEmpty()
    }

    @Test
    fun `DELETE advice is the undo and is 200 also when there is no state`() {
        write("/api/strength/advice/$adviceId/done", null)

        remove("/api/strength/advice/$adviceId").andExpect {
            status { isOk() }
            jsonPath("$.advice[0].id") { value(adviceId) }
        }
        assertThat(states.decided).isEmpty()
        remove("/api/strength/advice/$adviceId").andExpect { status { isOk() } }
        remove("/api/strength/advice/whatever").andExpect { status { isOk() } }
    }

    @Test
    fun `ADR 0002 section 6 every write without or from a foreign Origin is 403 and stores nothing`() {
        for (origin in listOf(null, "http://evil.example")) {
            write("/api/strength/exercises/$BENCH/settings", goodSettings, origin).andExpect { status { isForbidden() } }
            write("/api/strength/advice/$adviceId/done", null, origin).andExpect { status { isForbidden() } }
            write("/api/strength/advice/$adviceId/dismiss", null, origin).andExpect { status { isForbidden() } }
            mvc.delete("/api/strength/advice/$adviceId") { if (origin != null) header("Origin", origin) }.andExpect { status { isForbidden() } }
            mvc.delete("/api/strength/exercises/$BENCH/settings") { if (origin != null) header("Origin", origin) }
                .andExpect { status { isForbidden() } }
            write("/api/strength/exercises/$BENCH/pin", null, origin).andExpect { status { isForbidden() } }
            mvc.delete("/api/strength/exercises/$BENCH/pin") { if (origin != null) header("Origin", origin) }.andExpect { status { isForbidden() } }
        }
        assertThat(settings.saved).isEmpty()
        assertThat(states.decided).isEmpty()
        assertThat(pins.pinned).isEmpty()
    }

    // ------------------------------------------------------------------------------------ ADR 0015 K15 pins

    @Test
    fun `PUT pin answers with the exercise, pinned in the overview with its five recent sets, DELETE unpins, both are idempotent`() {
        write("/api/strength/exercises/$BENCH/pin", null).andExpect {
            status { isOk() }
            jsonPath("$.exerciseKey") { value(BENCH) }
            jsonPath("$.pinned") { value(true) }
            jsonPath("$.sessions[0].e1rmKg") { value(25.0) } // 18 x 11 (the 2026-11-14 session): 18 x (1 + 12/30) = 25.2
        }
        write("/api/strength/exercises/$BENCH/pin", null).andExpect { status { isOk() }; jsonPath("$.pinned") { value(true) } }
        assertThat(pins.pinned).hasSize(1)

        mvc.get("/api/strength").andExpect {
            jsonPath("$.exercises[0].pinned") { value(true) }
            jsonPath("$.exercises[0].recent.length()") { value(3) } // all three stored sessions, also the one 200 days back
            jsonPath("$.exercises[0].recent[0].date") { value("2026-05-01") }
            jsonPath("$.exercises[0].recent[2].activityId") { value(24801123073) }
        }
        mvc.get("/api/strength/exercises/$BENCH").andExpect { jsonPath("$.pinned") { value(true) } }

        remove("/api/strength/exercises/$BENCH/pin").andExpect { status { isOk() }; jsonPath("$.pinned") { value(false) } }
        remove("/api/strength/exercises/$BENCH/pin").andExpect { status { isOk() }; jsonPath("$.pinned") { value(false) } }
        assertThat(pins.pinned).isEmpty()
        mvc.get("/api/strength").andExpect { jsonPath("$.exercises[0].pinned") { value(false) }; jsonPath("$.exercises[0].recent.length()") { value(0) } }
    }

    @Test
    fun `pinning an unknown exercise is 404 UNKNOWN_EXERCISE and the sixth pin is 409 PIN_LIMIT`() {
        write("/api/strength/exercises/NOPE/pin", null).problem(404, "UNKNOWN_EXERCISE")
        remove("/api/strength/exercises/NOPE/pin").problem(404, "UNKNOWN_EXERCISE")

        listOf("A", "B", "C", "D", "E").forEachIndexed { i, n ->
            queries.stored += b.free(50L + i, "2026-11-0${i + 1}", "SQUAT", n, 20.0, 10, 10, 10)
            write("/api/strength/exercises/SQUAT.$n/pin", null).andExpect { status { isOk() } }
        }
        write("/api/strength/exercises/$BENCH/pin", null).problem(409, "PIN_LIMIT")
        assertThat(pins.pinned).hasSize(5)
        write("/api/strength/exercises/SQUAT.A/pin", null).andExpect { status { isOk() } } // pinned already: fine at the limit
        remove("/api/strength/exercises/SQUAT.E/pin").andExpect { status { isOk() } }
        write("/api/strength/exercises/$BENCH/pin", null).andExpect { status { isOk() } }
    }
}
