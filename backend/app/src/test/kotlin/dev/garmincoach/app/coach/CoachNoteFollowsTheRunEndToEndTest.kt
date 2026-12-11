package dev.garmincoach.app.coach

import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.matching
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.jayway.jsonpath.JsonPath
import dev.garmincoach.app.scheduling.SyncScheduler
import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.app.support.MutableClock
import dev.garmincoach.app.support.NoOwnerScope
import dev.garmincoach.app.support.OwnerScopeExtension
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.TestDatabase
import dev.garmincoach.app.support.loopbackUrl
import dev.garmincoach.app.support.loopbackWireMock
import dev.garmincoach.app.support.stubActivityFile
import dev.garmincoach.app.support.stubFixtures
import dev.garmincoach.app.support.stubToken
import dev.garmincoach.app.week.SwitchableModels
import dev.garmincoach.core.coach.FakeLanguageModel
import dev.garmincoach.core.coach.port.ModelPurpose
import dev.garmincoach.core.coach.port.ModelReply
import dev.garmincoach.core.coach.port.ModelStatus
import dev.garmincoach.core.coach.port.ModelStop
import dev.garmincoach.core.planner.DailyNotePrompts
import dev.garmincoach.garmin.ApiKeySupplier
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import java.time.Clock
import java.time.Instant
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit

private const val SEARCH = "/activitylist-service/activities/search/activities"

/**
 * ADR 0027 N4 end to end (Testcontainers Postgres, WireMock as Garmin, never the real one): a morning note written before the run
 * reached the server is rewritten once after the activity poll stores the run, and the new note's context holds the run.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.garmin.min-request-interval=0ms",
        "garmincoach.garmin.initial-backoff=1ms",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ExtendWith(OwnerScopeExtension::class)
@NoOwnerScope
@Import(PostgresTestContainer::class, CoachNoteFollowsTheRunEndToEndTest.TestConfig::class)
class CoachNoteFollowsTheRunEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestConfig {
        @Bean
        @Primary
        fun testApiKeySupplier(): ApiKeySupplier = ApiKeySupplier { "test-api-key" }

        /** Only ever moves forward: the Garmin client's request pacer shares this clock. */
        @Bean
        @Primary
        fun movingClock(): Clock = clock

        @Bean
        @Primary
        fun switchableModels() = SwitchableModels()
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase
    @Autowired lateinit var scheduler: SyncScheduler
    @Autowired lateinit var models: SwitchableModels
    @Autowired @Qualifier("coachExecutor") lateinit var coach: ExecutorService

    @BeforeEach
    fun reset() {
        postgres.owner.execute(
            "TRUNCATE activity_feel, activity, activity_file, activity_heart_rate_sample, notification_settings, push_subscription, notification_sent, " +
                "sync_run, sync_state, daily_summary, daily_progress, garmin_connection, coach_daily_note, coach_action, coach_message, coach_profile CASCADE",
        )
        garmin.resetAll()
        garmin.stubToken()
        garmin.stubFixtures()
        garmin.stubActivityFile()
    }

    private fun call(method: String, path: String, body: String? = null): MockHttpServletResponse {
        val request = MockMvcRequestBuilders.request(HttpMethod.valueOf(method), path)
        if (method != "GET") {
            request.header("Origin", ALLOWED_ORIGIN).contentType(MediaType.APPLICATION_JSON)
            if (body != null) request.content(body)
        }
        return mvc.perform(request).andReturn().response
    }

    private fun searchReturns(vararg activities: String) {
        garmin.stubFor(get(urlPathEqualTo(SEARCH)).willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("[${activities.joinToString(",")}]")))
        garmin.stubFor(
            get(urlPathEqualTo(SEARCH)).withQueryParam("start", matching("[1-9][0-9]*"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("[]")),
        )
    }

    /** Synthetic: a 45-minute run that started at 07:00 on the note's date. */
    private val morningRun = """{"activityId":7101,"activityName":"Morning Run","startTimeLocal":"2026-12-02 07:00:00","startTimeGMT":"2026-12-02 07:00:00",
        "activityType":{"typeId":1,"typeKey":"running","parentTypeId":17},"distance":8000.0,"duration":2700.0,"calories":500.0,"averageHR":150.0,"maxHR":170.0,
        "activityTrainingLoad":80.0}""".replace("\n", "")

    private fun note(): MockHttpServletResponse = call("GET", "/api/coach/note")

    private fun status(r: MockHttpServletResponse) = JsonPath.read<String>(r.contentAsString, "$.status")

    private fun idle() = coach.submit {}.get(60, TimeUnit.SECONDS)

    @Test
    fun `a note written in the morning is rewritten once after the activity poll stores a run of today, and the new note's context holds the run`() {
        val r = call(
            "PUT", "/api/coach/profile",
            """{"enabled":true,"intakeDone":true,"goalText":"","weightGoalKg":null,"weightGoalDate":null,"sessionsPerWeek":null,"fixedSessions":[],
               "earliest":"06:30","latestEnd":"21:30","bufferMinutes":30,"mealSlots":["DINNER"],"dislikes":"","notes":"","language":"nl"}""",
        )
        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
        val answers = listOf("Vandaag staat er geen training op de planning.", "Je hebt vandaag al 45 minuten hardgelopen.")
        val seen = java.util.concurrent.atomic.AtomicInteger()
        val model = FakeLanguageModel(ModelStatus.AVAILABLE) { request, _ ->
            val n = seen.getAndIncrement()
            check(request.purpose == ModelPurpose.DAILY_NOTE)
            ModelReply(answers[n], emptyList(), ModelStop.END)
        }
        models.model = model

        // 08:30: the run is not on the server yet; the first note says there is no training.
        clock.now = Instant.parse("2026-12-02T08:30:00Z")
        searchReturns()
        assertThat(status(note())).isEqualTo("WRITING")
        idle()
        val first = note()
        assertThat(status(first)).isEqualTo("READY")
        assertThat(JsonPath.read<String>(first.contentAsString, "$.text")).isEqualTo(answers[0])
        assertThat(model.requests.single().system).describedAs("no run in the first request's context").doesNotContain("\"type\":\"running\"")

        // 10:20: the poll tick stores the run that started at 07:00; first_synced_at is the tick's time.
        searchReturns(morningRun)
        clock.now = Instant.parse("2026-12-02T10:20:00Z")
        scheduler.snapshotRun()
        assertThat(postgres.owner.queryForObject("SELECT (first_synced_at AT TIME ZONE 'UTC')::text FROM activity WHERE activity_id = 7101", String::class.java)).isEqualTo("2026-12-02 10:20:00")

        // 10:21: the note is stale (a run of its date arrived after it): WRITING, then READY with the second answer.
        clock.now = Instant.parse("2026-12-02T10:21:00Z")
        assertThat(status(note())).isEqualTo("WRITING")
        idle()
        val second = note()
        assertThat(status(second)).isEqualTo("READY")
        assertThat(JsonPath.read<String>(second.contentAsString, "$.text")).isEqualTo(answers[1])
        assertThat(JsonPath.read<String>(second.contentAsString, "$.writtenAt")).isEqualTo("2026-12-02T10:21:00Z")
        assertThat(model.requests).hasSize(2)
        assertThat(model.requests.map { it.purpose }).containsOnly(ModelPurpose.DAILY_NOTE)
        assertThat(model.requests[1].system).contains("\"date\":\"2026-12-02\",\"relative\":\"today\",\"type\":\"running\"", DailyNotePrompts.TODAY_DONE_RULE)

        // 10:41: the next poll tick (the poll interval is 20 minutes, so 10:39 would not be due) returns the same run again;
        // first_synced_at must stay the first arrival (10:20), or the note would turn stale again.
        clock.now = Instant.parse("2026-12-02T10:41:00Z")
        searchReturns(morningRun)
        scheduler.snapshotRun()
        assertThat(postgres.owner.queryForObject("SELECT (first_synced_at AT TIME ZONE 'UTC')::text FROM activity WHERE activity_id = 7101", String::class.java)).isEqualTo("2026-12-02 10:20:00")

        // 10:42: nothing new since the rewrite: served as READY, no model call (2 requests in total).
        clock.now = Instant.parse("2026-12-02T10:42:00Z")
        val later = note()
        idle()
        assertThat(status(later)).isEqualTo("READY")
        assertThat(JsonPath.read<String>(later.contentAsString, "$.text")).isEqualTo(answers[1])
        assertThat(model.requests).hasSize(2)
    }

    companion object {
        private val clock = MutableClock(Instant.parse("2026-12-01T12:00:00Z"))
        private val garmin = loopbackWireMock()

        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("garmincoach.garmin.base-url") { garmin.loopbackUrl }
        }

        @JvmStatic
        @AfterAll
        fun stop() {
            garmin.stop()
        }
    }
}
