package dev.garmincoach.app.web

import dev.garmincoach.core.TEST_USER
import dev.garmincoach.app.support.WebMvcCurrentUser
import org.springframework.context.annotation.Import
import dev.garmincoach.core.body.Body
import dev.garmincoach.core.owner.*
import dev.garmincoach.core.body.PainPatterns
import dev.garmincoach.core.call.Call
import dev.garmincoach.core.call.CallLevel
import dev.garmincoach.core.call.CallReason
import dev.garmincoach.core.call.CallStatus
import dev.garmincoach.core.checkin.CheckIn
import dev.garmincoach.core.dashboard.TrendDirection
import dev.garmincoach.core.fitness.EarlyWarning
import dev.garmincoach.core.fitness.EvidenceRow
import dev.garmincoach.core.fitness.WeekAnswer
import dev.garmincoach.core.fitness.WeekPush
import dev.garmincoach.core.fitness.WeekSignal
import dev.garmincoach.core.fitness.WeekVerdict
import dev.garmincoach.core.home.Home
import dev.garmincoach.core.home.HomeService
import dev.garmincoach.core.insights.Valence
import dev.garmincoach.core.journal.Journal
import dev.garmincoach.core.journal.JournalDay
import dev.garmincoach.core.status.Availability
import dev.garmincoach.core.status.AvailabilityUnit
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.mockito.BDDMockito.given
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.json.JsonAssert
import org.springframework.test.json.JsonCompareMode
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import tools.jackson.databind.json.JsonMapper
import java.time.Instant
import java.time.LocalDate

/**
 * ADR 0020 section 6, backend side and without a database: the JSON of `performing.week` and of the two new call
 * reasons equals the contract text STRICT (names, types, explicit nulls). The stub-synced fixtures in
 * `docs/adr/0020-fixtures` are pinned by `StatusScenariosTest`.
 */
@WebMvcTest(controllers = [HomeController::class], properties = ["garmincoach.sync.zone=UTC"])
@Import(WebMvcCurrentUser::class)
class WeekJsonShapeTest {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var json: JsonMapper
    @MockitoBean lateinit var service: HomeService

    private fun strict(expected: String, actual: String) = JsonAssert.comparator(JsonCompareMode.STRICT).assertIsMatch(expected, actual)

    private fun row(
        signal: WeekSignal, now: Double?, then: Double?, of: Int? = null, direction: TrendDirection? = null, valence: Valence? = null,
        push: WeekPush = WeekPush.NONE, judged: Boolean = true, strong: Boolean = false, acute: Double? = null, chronic: Double? = null,
    ) = EvidenceRow(signal, now, then, of, direction, valence, push, judged, strong, acute, chronic)

    private val rows = listOf(
        row(WeekSignal.VO2_MAX, 47.2, 46.1, direction = TrendDirection.UP, valence = Valence.BETTER, push = WeekPush.FITTER),
        row(WeekSignal.FITNESS_AGE, 38.5, null, judged = false),
        row(WeekSignal.RESTING_HR, 51.4, 49.6, direction = TrendDirection.UP, valence = Valence.WORSE, push = WeekPush.CAREFUL),
        row(WeekSignal.HRV, 55.0, 57.2, direction = TrendDirection.STABLE),
        row(WeekSignal.LOAD, 1.42, null, valence = Valence.WORSE, push = WeekPush.CAREFUL, acute = 640.0, chronic = 450.7),
        row(WeekSignal.RECOVERY, 3.0, null, of = 7, valence = Valence.WORSE, push = WeekPush.CAREFUL),
    )

    private val rowsJson = """
        [
          { "signal": "VO2_MAX", "unit": "ml/kg/min", "now": 47.2, "then": 46.1, "of": null, "direction": "UP", "valence": "BETTER", "push": "FITTER", "judged": true, "strong": false, "acute7d": null, "chronic28dWeekly": null },
          { "signal": "FITNESS_AGE", "unit": "years", "now": 38.5, "then": null, "of": null, "direction": null, "valence": null, "push": "NONE", "judged": false, "strong": false, "acute7d": null, "chronic28dWeekly": null },
          { "signal": "RESTING_HR", "unit": "bpm", "now": 51.4, "then": 49.6, "of": null, "direction": "UP", "valence": "WORSE", "push": "CAREFUL", "judged": true, "strong": false, "acute7d": null, "chronic28dWeekly": null },
          { "signal": "HRV", "unit": "ms", "now": 55.0, "then": 57.2, "of": null, "direction": "STABLE", "valence": null, "push": "NONE", "judged": true, "strong": false, "acute7d": null, "chronic28dWeekly": null },
          { "signal": "LOAD", "unit": "ratio", "now": 1.42, "then": null, "of": null, "direction": null, "valence": "WORSE", "push": "CAREFUL", "judged": true, "strong": false, "acute7d": 640.0, "chronic28dWeekly": 450.7 },
          { "signal": "RECOVERY", "unit": "mornings", "now": 3, "then": null, "of": 7, "direction": null, "valence": "WORSE", "push": "CAREFUL", "judged": true, "strong": false, "acute7d": null, "chronic28dWeekly": null }
        ]
    """.trimIndent()

    private val from = LocalDate.of(2026, 11, 17)
    private val to = LocalDate.of(2026, 11, 23)

    @Test
    fun `performing week is the contract example, RECOVERY now is a whole number`() {
        val answer = WeekAnswer(WeekVerdict.WATCH, Availability.OK, from, to, listOf(WeekSignal.RESTING_HR, WeekSignal.LOAD), rows, null)

        val actual = json.writeValueAsString(answer.toResponse())

        // JSONassert STRICT reads 3 and 3.0 as equal, so the integer type is pinned on the raw text
        assertThat(actual).contains(""""signal":"RECOVERY","unit":"mornings","now":3,"then":null,"of":7""")
        assertThat(actual).contains(""""signal":"VO2_MAX","unit":"ml/kg/min","now":47.2,"then":46.1""")
        strict(
            """{ "verdict": "WATCH", "availability": { "status": "OK", "have": null, "need": null, "unit": null },
                 "from": "2026-11-17", "to": "2026-11-23", "signals": ["RESTING_HR", "LOAD"], "evidence": $rowsJson, "early": null }""",
            actual,
        )
    }

    @Test
    fun `a null verdict is LEARNING with the six rows and no signals, an early warning carries its own rows`() {
        val learning = WeekAnswer(null, Availability.learning(31, 56, AvailabilityUnit.DAYS), from, to, emptyList(), rows, null)
        val early = WeekAnswer(
            WeekVerdict.STABLE, Availability.OK, from, to, emptyList(), rows,
            EarlyWarning(LocalDate.of(2026, 11, 25), listOf(WeekSignal.LOAD), rows),
        )

        strict(
            """{ "verdict": null, "availability": { "status": "LEARNING", "have": 31, "need": 56, "unit": "DAYS" },
                 "from": "2026-11-17", "to": "2026-11-23", "signals": [], "evidence": $rowsJson, "early": null }""",
            json.writeValueAsString(learning.toResponse()),
        )
        strict(
            """{ "verdict": "STABLE", "availability": { "status": "OK", "have": null, "need": null, "unit": null },
                 "from": "2026-11-17", "to": "2026-11-23", "signals": [], "evidence": $rowsJson,
                 "early": { "verdict": "WATCH", "asOf": "2026-11-25", "signals": ["LOAD"], "evidence": $rowsJson } }""",
            json.writeValueAsString(early.toResponse()),
        )
    }

    @Test
    fun `the two new call reasons are served with their contract fields on api home`() {
        val call = Call(
            CallStatus.OK, CallLevel.NORMAL,
            listOf(CallReason.WeekCareful(false, listOf(WeekSignal.RESTING_HR, WeekSignal.LOAD)), CallReason.WeekFitter(listOf(WeekSignal.VO2_MAX, WeekSignal.HRV))),
            emptyList(),
        )
        val day = LocalDate.of(2026, 11, 24)
        val home = Home(
            day, null, null as CheckIn?, Body(emptyList(), emptyList(), emptyList(), emptyList()), call, null, PainPatterns(5, emptyList()),
            Journal(JournalDay(day, emptyList()), JournalDay(day.minusDays(1), emptyList()), emptyList()), emptyList(),
        )
        given(service.home(TEST_USER)).willReturn(home)

        val text = mvc.get("/api/home").andExpect { status { isOk() } }.andReturn().response.contentAsString

        strict(
            """[
                 { "code": "WEEK_CAREFUL", "effect": "LIMITS", "cap": "NORMAL", "early": false, "signals": ["RESTING_HR", "LOAD"] },
                 { "code": "WEEK_FITTER", "effect": "SUPPORTS", "cap": null, "signals": ["VO2_MAX", "HRV"] }
               ]""",
            json.readTree(text).get("call").get("reasons").toString(),
        )
    }
}
