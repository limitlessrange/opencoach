package dev.garmincoach.app.web

import dev.garmincoach.app.support.WebMvcCurrentUser
import dev.garmincoach.core.dashboard.DashboardInputs
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.owner.*
import dev.garmincoach.core.dashboard.DashboardService
import dev.garmincoach.core.dashboard.DayInputs
import dev.garmincoach.core.history.HistoryService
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
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** ADR 0013 as a JSON contract. UTC zone, now = 2026-11-22T09:00Z (today 2026-11-22). */
@WebMvcTest(controllers = [HistoryController::class])
@Import(HistoryControllerTest.Wiring::class, WebMvcCurrentUser::class)
class HistoryControllerTest {

    class Inputs : DashboardInputs {
        val days = mutableMapOf<LocalDate, DayInputs>()
        var reads = 0
        override fun days(userId: UserId, range: DateRange) =
            days.values.filter { it.date in range.start..range.end }.sortedBy { it.date }.also { reads++ }
        override fun bodyBatterySamples(userId: UserId, from: Instant, to: Instant) = emptyList<BodyBatterySample>().also { reads++ }
        override fun dailyTrainingLoad(userId: UserId, range: DateRange) = emptyMap<LocalDate, Double>().also { reads++ }
        override fun firstStoredDay(userId: UserId): LocalDate? = days.keys.minOrNull().also { reads++ }
        override fun lastSyncedAt(userId: UserId): Instant? = null.also { reads++ }
    }

    @TestConfiguration(proxyBeanMethods = false)
    class Wiring {
        @Bean fun inputs() = Inputs()
        @Bean fun history(inputs: Inputs) =
            HistoryService(DashboardService(inputs), Clock.fixed(Instant.parse("2026-11-22T09:00:00Z"), ZoneOffset.UTC), ZoneOffset.UTC)
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var inputs: Inputs

    @BeforeEach
    fun reset() {
        inputs.days.clear(); inputs.reads = 0
    }

    private fun day(date: String) = DayInputs(
        LocalDate.parse(date), null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
        null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
    )

    @Test
    fun `the default is the last 28 days ending today, oldest first, with explicit nulls and five keyed bands`() {
        inputs.days[LocalDate.parse("2026-11-21")] = day("2026-11-21").copy(sleepScore = 81, sleepSeconds = 27000, restingHeartRate = 52)

        val body = mvc.get("/api/history").andExpect {
            status { isOk() }
            content { contentTypeCompatibleWith("application/json") }
            jsonPath("$.from") { value("2026-10-26") }
            jsonPath("$.to") { value("2026-11-22") }
            jsonPath("$.days.length()") { value(28) }
            jsonPath("$.days[0].date") { value("2026-10-26") }
            jsonPath("$.days[27].date") { value("2026-11-22") }
            jsonPath("$.days[26].date") { value("2026-11-21") }
            jsonPath("$.days[26].sleepScore") { value(81) }
            jsonPath("$.days[26].sleepSeconds") { value(27000) }
            jsonPath("$.days[26].restingHr") { value(52) }
            jsonPath("$.days[26].readinessStatus") { value("INSUFFICIENT_DATA") }
            jsonPath("$.days[26].readinessScore") { value(null) }
            jsonPath("$.days[26].readinessBand") { value(null) }
            jsonPath("$.days[27].hrv") { value(null) }
            jsonPath("$.days[27].bodyBatteryAtWake") { value(null) }
            jsonPath("$.days[27].loadRatio") { value(null) }
            jsonPath("$.bands.SLEEP.status") { value("WARMING_UP") }
            jsonPath("$.bands.SLEEP.low") { value(null) }
            jsonPath("$.bands.SLEEP.source") { value(null) }
            jsonPath("$.bands.SLEEP.nightsNeeded") { value(13) }
            jsonPath("$.bands.LOAD.status") { exists() }
        }.andReturn().response.contentAsString
        assertThat(body).contains(""""hrv":null""", """"loadRatio":null""")
        assertThat(body.indexOf("\"SLEEP\"")).isLessThan(body.indexOf("\"HRV\""))
        assertThat(Regex("\"(SLEEP|HRV|RESTING_HR|BODY_BATTERY|LOAD)\":\\{").findAll(body).map { it.groupValues[1] }.toList())
            .containsExactly("SLEEP", "HRV", "RESTING_HR", "BODY_BATTERY", "LOAD")
    }

    @Test
    fun `every allowed N answers with N days and the same five reads`() {
        // A night with a wake time, so the Body Battery samples are read too.
        inputs.days[LocalDate.parse("2026-11-21")] = day("2026-11-21").copy(sleepEnd = Instant.parse("2026-11-21T06:30:00Z"))
        for (n in listOf(7, 28, 90, 365)) {
            inputs.reads = 0
            mvc.get("/api/history?days=$n").andExpect {
                status { isOk() }
                jsonPath("$.days.length()") { value(n) }
                jsonPath("$.to") { value("2026-11-22") }
                jsonPath("$.from") { value(LocalDate.of(2026, 11, 22).minusDays(n - 1L).toString()) }
            }
            assertThat(inputs.reads).describedAs("reads for $n").isEqualTo(5)
        }
    }

    @Test
    fun `any other days value is a 400 problem that does not echo the input and reads nothing`() {
        for (bad in listOf("0", "-7", "14", "30", "366", "abc", "", "7.0", "<script>", "99999999999")) {
            mvc.get("/api/history") { param("days", bad) }.andExpect {
                status { isBadRequest() }
                content { contentTypeCompatibleWith("application/problem+json") }
                jsonPath("$.status") { value(400) }
                jsonPath("$.code") { value("INVALID_PARAMETER") }
                jsonPath("$.detail") { value("days must be one of 7, 28, 90, 365") }
            }
        }
        assertThat(inputs.reads).isEqualTo(0)
    }
}
