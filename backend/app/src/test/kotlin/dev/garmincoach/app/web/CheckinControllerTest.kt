package dev.garmincoach.app.web

import dev.garmincoach.app.support.WebMvcCurrentUser
import dev.garmincoach.app.config.SyncProperties
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.owner.*
import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.core.checkin.CheckinService
import dev.garmincoach.core.checkin.FakeCheckinRepository
import dev.garmincoach.core.dashboard.DashboardInputs
import dev.garmincoach.core.dashboard.DashboardService
import dev.garmincoach.core.dashboard.DayInputs
import dev.garmincoach.core.model.BodyBatterySample
import dev.garmincoach.core.model.DateRange
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.put
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * ADR 0008 sections 3 and 4 (check-in endpoints) with the ADR 0002 section 6 filter active. The clock is
 * 2026-11-19T23:30Z, already 2026-11-20 in Pacific/Auckland: "today" is computed server-side in that zone.
 */
@WebMvcTest(controllers = [CheckinController::class], properties = ["garmincoach.sync.zone=Pacific/Auckland"])
@Import(CheckinControllerTest.Wiring::class, WebMvcCurrentUser::class)
class CheckinControllerTest {

    @TestConfiguration(proxyBeanMethods = false)
    class Wiring {
        @Bean fun checkins() = FakeCheckinRepository()
        @Bean fun clock(): Clock = Clock.fixed(Instant.parse("2026-11-19T23:30:00Z"), ZoneOffset.UTC)
        @Bean fun syncProperties() = SyncProperties(zone = ZoneId.of("Pacific/Auckland"))
        @Bean fun checkinService(repo: FakeCheckinRepository, clock: Clock): CheckinService {
            val inputs = object : DashboardInputs {
                override fun days(userId: UserId, range: DateRange): List<DayInputs> = emptyList()
                override fun bodyBatterySamples(userId: UserId, from: Instant, to: Instant): List<BodyBatterySample> = emptyList()
                override fun dailyTrainingLoad(userId: UserId, range: DateRange): Map<java.time.LocalDate, Double> = emptyMap()
                override fun firstStoredDay(userId: UserId): java.time.LocalDate? = null
                override fun lastSyncedAt(userId: UserId): Instant? = null
            }
            return CheckinService(repo, clock, ZoneId.of("Pacific/Auckland"), DashboardService(inputs))
        }
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var repo: FakeCheckinRepository

    @BeforeEach
    fun reset() = repo.rows.clear()

    private fun putJson(body: String?) = mvc.put("/api/checkin/today") {
        contentType = MediaType.APPLICATION_JSON
        if (body != null) content = body
        header("Origin", ALLOWED_ORIGIN)
    }

    private fun ResultActionsDsl.invalid() = andExpect {
        status { isBadRequest() }
        content { contentTypeCompatibleWith("application/problem+json") }
        jsonPath("$.code") { value("INVALID_CHECKIN") }
        jsonPath("$.status") { value(400) }
    }

    @Test
    fun `section 4 GET is 200 with checkin null when not done today, for today in the configured zone`() {
        mvc.get("/api/checkin/today").andExpect {
            status { isOk() }
            jsonPath("$.date") { value("2026-11-20") }
            jsonPath("$.checkin") { value(null) }
        }
    }

    @Test
    fun `ADR 0009 PUT saves energy for today, returns the CheckIn without soreness or areas and GET then returns it`() {
        val body = putJson("""{"energy": 4}""").andExpect {
            status { isOk() }
            jsonPath("$.date") { value("2026-11-20") }
            jsonPath("$.energy") { value(4) }
            jsonPath("$.soreness") { doesNotExist() }
            jsonPath("$.areas") { doesNotExist() }
            jsonPath("$.updatedAt") { value("2026-11-19T23:30:00Z") }
        }.andReturn().response.contentAsString
        assertThat(body).isEqualTo("""{"date":"2026-11-20","energy":4,"updatedAt":"2026-11-19T23:30:00Z"}""")

        mvc.get("/api/checkin/today").andExpect {
            jsonPath("$.date") { value("2026-11-20") }
            jsonPath("$.checkin.energy") { value(4) }
            jsonPath("$.checkin.soreness") { doesNotExist() }
        }
    }

    @Test
    fun `ADR 0009 unknown fields (the old soreness and areas, even invalid ones) are ignored`() {
        putJson("""{"energy": 2, "soreness": 9, "areas": ["TAIL"], "other": 1}""").andExpect {
            status { isOk() }
            jsonPath("$.energy") { value(2) }
        }
        putJson("""{"energy": 5, "soreness": "x", "areas": null}""").andExpect { status { isOk() } }
    }

    @Test
    fun `section 4 a body date field is ignored, the endpoint has no date parameter`() {
        putJson("""{"energy": 3, "date": "2020-01-01"}""").andExpect {
            status { isOk() }
            jsonPath("$.date") { value("2026-11-20") }
        }
    }

    @Test
    fun `section 4 missing energy is INVALID_CHECKIN, also when only the old fields are sent`() {
        putJson("""{"soreness": 2}""").invalid()
        putJson("{}").invalid()
    }

    @Test
    fun `section 4 non-integer energy (3_5, string, null, boolean, 4_0) is INVALID_CHECKIN`() {
        putJson("""{"energy": 3.5}""").invalid()
        putJson("""{"energy": "4"}""").invalid()
        putJson("""{"energy": null}""").invalid()
        putJson("""{"energy": true}""").invalid()
        putJson("""{"energy": 4.0}""").invalid()
    }

    @Test
    fun `section 4 out-of-range energy is INVALID_CHECKIN and nothing is stored`() {
        putJson("""{"energy": 0}""").invalid()
        putJson("""{"energy": 6}""").invalid()
        putJson("""{"energy": 99999999999}""").invalid()
        assertThat(repo.rows).isEmpty()
    }

    @Test
    fun `section 4 malformed JSON, a non-object body and an empty body are INVALID_CHECKIN`() {
        putJson("""{"energy": """).invalid()
        putJson("not json").invalid()
        putJson("[1, 2]").invalid()
        putJson("null").invalid()
        putJson(null).invalid()
    }

    @Test
    fun `ADR 0002 section 6 PUT without an Origin is 403 and stores nothing`() {
        mvc.put("/api/checkin/today") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"energy": 3}"""
        }.andExpect { status { isForbidden() } }
        assertThat(repo.rows).isEmpty()
    }

    @Test
    fun `ADR 0002 section 6 PUT from a foreign Origin is 403`() {
        mvc.put("/api/checkin/today") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"energy": 3}"""
            header("Origin", "http://evil.example")
        }.andExpect { status { isForbidden() } }
    }

    @Test
    fun `ADR 0002 section 6 PUT without a JSON content type is 415`() {
        mvc.put("/api/checkin/today") {
            contentType = MediaType.TEXT_PLAIN
            content = """{"energy": 3}"""
            header("Origin", ALLOWED_ORIGIN)
        }.andExpect { status { isUnsupportedMediaType() } }
        assertThat(repo.rows).isEmpty()
    }

    @Test
    fun `GET needs no Origin and still works`() {
        mvc.get("/api/checkin/today").andExpect { status { isOk() } }
    }
}
