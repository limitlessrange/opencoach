package dev.garmincoach.app.web

import dev.garmincoach.app.support.WebMvcCurrentUser
import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.core.fitness.WeekVerdict
import dev.garmincoach.core.strength.FakeStrengthQueries
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.context.annotation.Import
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.put

/** ADR 0020 section 5 and 6: while the week is WATCH the advice is a HOLD with the reason WEEK_CAREFUL and no part. */
@WebMvcTest(controllers = [StrengthController::class], properties = ["garmincoach.sync.zone=UTC"])
@Import(StrengthWiring::class, WebMvcCurrentUser::class)
class StrengthWeekHoldControllerTest {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var queries: FakeStrengthQueries
    @Autowired lateinit var bodyLog: FakeBodyLogRepository
    @Autowired lateinit var week: WeekVerdictHolder

    private val b = StrengthBuilder()

    @BeforeEach
    fun world() {
        bodyLog.rows.clear()
        b.overviewWorld(queries)
    }

    @AfterEach
    fun reset() {
        week.verdict = null
    }

    @Test
    fun `WATCH serves the bench advice as a WEEK_CAREFUL HOLD with the HOLD id and no part`() {
        week.verdict = WeekVerdict.WATCH

        mvc.get("/api/strength").andExpect {
            status { isOk() }
            jsonPath("$.advice.length()") { value(2) }
            jsonPath("$.advice[0].id") { value("HOLD_WEEK:$BENCH:24801123073") }
            jsonPath("$.advice[0].kind") { value("HOLD") }
            jsonPath("$.advice[0].reason") { value("WEEK_CAREFUL") }
            jsonPath("$.advice[0].part") { value(null) }
            jsonPath("$.advice[0].fromKg") { value(18.0) }
            jsonPath("$.advice[0].toKg") { value(18.0) }
            jsonPath("$.advice[1].kind") { value("HOLD") }
            jsonPath("$.advice[1].reason") { value("WEEK_CAREFUL") }
            jsonPath("$.exercises[?(@.exerciseKey == '$BENCH')].nextKg") { value(18.0) }
        }
    }

    @Test
    fun `without WATCH the same world serves the original advice`() {
        week.verdict = WeekVerdict.STABLE

        mvc.get("/api/strength").andExpect {
            status { isOk() }
            jsonPath("$.advice[0].id") { value("UPDATE_WORKOUT:$BENCH:24801123073") }
            jsonPath("$.advice[0].reason") { value("TARGET_REACHED") }
        }
    }

    @Test
    fun `the HOLD_WEEK id is accepted by done, dismiss and undo, and the original advice is not decidable while it is held`() {
        week.verdict = WeekVerdict.WATCH
        val id = "HOLD_WEEK:$BENCH:24801123073"

        mvc.put("/api/strength/advice/$id/done") { header("Origin", ALLOWED_ORIGIN) }.andExpect {
            status { isOk() }
            jsonPath("$.advice.length()") { value(1) } // the squat hold is left
        }
        mvc.delete("/api/strength/advice/$id") { header("Origin", ALLOWED_ORIGIN) }.andExpect {
            status { isOk() }
            jsonPath("$.advice[0].id") { value(id) }
        }
        mvc.put("/api/strength/advice/$id/dismiss") { header("Origin", ALLOWED_ORIGIN) }.andExpect { status { isOk() } }
        mvc.put("/api/strength/advice/UPDATE_WORKOUT:$BENCH:24801123073/dismiss") { header("Origin", ALLOWED_ORIGIN) }
            .andExpect { status { isNotFound() } }
    }
}
