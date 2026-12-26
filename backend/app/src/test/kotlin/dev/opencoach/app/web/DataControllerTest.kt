package dev.opencoach.app.web

import dev.opencoach.app.support.WebMvcCurrentUser
import dev.opencoach.core.model.ActivityFileStatus
import dev.opencoach.core.owner.*
import dev.opencoach.core.model.HeartRateSample
import dev.opencoach.core.history.port.ActivityOverview
import dev.opencoach.core.history.port.DailyOverview
import dev.opencoach.core.history.port.OverviewQueries
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

@WebMvcTest(DataController::class)
@Import(DataControllerTest.Mocks::class, WebMvcCurrentUser::class)
class DataControllerTest {

    @TestConfiguration(proxyBeanMethods = false)
    class Mocks {
        @Bean
        fun overviewQueries(): OverviewQueries = mockk()
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var queries: OverviewQueries

    @BeforeEach
    fun reset() = clearMocks(queries)

    @Test
    fun `days default to 14 and use the documented field names`() {
        every { queries.recentDays(14) } returns listOf(
            DailyOverview(LocalDate.parse("2026-11-17"), 49, 11234, 31, 96, 32, 82, 27300, 65, "BALANCED"),
            DailyOverview(LocalDate.parse("2026-11-16"), null, null, null, null, null, null, null, null, null),
        )

        mvc.get("/api/days").andExpect {
            status { isOk() }
            jsonPath("$.length()") { value(2) }
            jsonPath("$[0].date") { value("2026-11-17") }
            jsonPath("$[0].restingHeartRate") { value(49) }
            jsonPath("$[0].steps") { value(11234) }
            jsonPath("$[0].stressAvg") { value(31) }
            jsonPath("$[0].bodyBatteryMax") { value(96) }
            jsonPath("$[0].bodyBatteryMin") { value(32) }
            jsonPath("$[0].sleepScore") { value(82) }
            jsonPath("$[0].sleepSeconds") { value(27300) }
            jsonPath("$[0].hrvLastNightAvg") { value(65) }
            jsonPath("$[0].hrvStatus") { value("BALANCED") }
            jsonPath("$[1].date") { value("2026-11-16") }
            jsonPath("$[1].sleepScore") { value(null) }
        }
    }

    @Test
    fun `days pass an explicit limit through`() {
        every { queries.recentDays(366) } returns emptyList()

        mvc.get("/api/days?limit=366").andExpect { status { isOk() }; jsonPath("$.length()") { value(0) } }
        verify { queries.recentDays(366) }
    }

    @Test
    fun `activities default to 20 and use the documented field names`() {
        every { queries.recentActivities(20) } returns listOf(
            ActivityOverview(
                21000000001, "Morning Run", "running", LocalDateTime.parse("2026-11-16T07:30:12"), 3012.7,
                152.0, 174.0, 142.6, ActivityFileStatus.DONE, 5,
            ),
        )

        mvc.get("/api/activities").andExpect {
            status { isOk() }
            jsonPath("$[0].activityId") { value(21000000001) }
            jsonPath("$[0].name") { value("Morning Run") }
            jsonPath("$[0].typeKey") { value("running") }
            jsonPath("$[0].startTimeLocal") { value("2026-11-16T07:30:12") }
            jsonPath("$[0].durationSeconds") { value(3012.7) }
            jsonPath("$[0].averageHeartRate") { value(152.0) }
            jsonPath("$[0].maxHeartRate") { value(174.0) }
            jsonPath("$[0].trainingLoad") { value(142.6) }
            jsonPath("$[0].fileStatus") { value("DONE") }
            jsonPath("$[0].heartRateSampleCount") { value(5) }
        }
    }

    @Test
    fun `heart rate series`() {
        every { queries.activityHeartRate(42) } returns listOf(
            HeartRateSample(Instant.parse("2026-11-16T06:30:12Z"), 100),
            HeartRateSample(Instant.parse("2026-11-16T06:30:13Z"), 110),
        )

        mvc.get("/api/activities/42/heart-rate").andExpect {
            status { isOk() }
            jsonPath("$.length()") { value(2) }
            jsonPath("$[0].timestamp") { value("2026-11-16T06:30:12Z") }
            jsonPath("$[0].bpm") { value(100) }
            jsonPath("$[1].bpm") { value(110) }
        }
    }

    @Test
    fun `unknown activity has an empty series`() {
        every { queries.activityHeartRate(99) } returns emptyList()

        mvc.get("/api/activities/99/heart-rate").andExpect { status { isOk() }; jsonPath("$.length()") { value(0) } }
    }

    @Test
    fun `limit outside 1 to 366 is a 400 problem detail`() {
        listOf("/api/days?limit=0", "/api/days?limit=367", "/api/activities?limit=-1", "/api/activities?limit=1000").forEach { url ->
            mvc.get(url).andExpect {
                status { isBadRequest() }
                content { contentTypeCompatibleWith("application/problem+json") }
                jsonPath("$.status") { value(400) }
                jsonPath("$.detail") { value("limit must be between 1 and 366") }
            }
        }
    }

    @Test
    fun `non numeric parameters are 400 problem details`() {
        mvc.get("/api/days?limit=abc").andExpect {
            status { isBadRequest() }
            content { contentTypeCompatibleWith("application/problem+json") }
        }
        mvc.get("/api/activities/abc/heart-rate").andExpect {
            status { isBadRequest() }
            content { contentTypeCompatibleWith("application/problem+json") }
        }
    }
}
