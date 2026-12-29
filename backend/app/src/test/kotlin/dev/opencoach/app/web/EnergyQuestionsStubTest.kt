package dev.opencoach.app.web

import com.jayway.jsonpath.JsonPath
import dev.opencoach.app.scope.UserScope
import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.core.model.UserId
import dev.opencoach.core.sync.SyncOutcome
import dev.opencoach.core.sync.SyncRunStatus
import dev.opencoach.core.sync.SyncService
import dev.opencoach.core.sync.SyncTrigger
import dev.opencoach.garmin.EnvironmentOrFileApiKeySupplier
import dev.opencoach.stub.StubServer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.http.MediaType
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

private val NOW: Instant = Instant.parse("2026-11-22T10:00:00Z")
private val clock: Clock = Clock.fixed(NOW, ZoneOffset.UTC)

/** The default stub seed of `garmin-stub/Main.kt` (what `docker compose --profile stub` serves). */
private const val STUB_SEED = 20_260_101L

private val stub: StubServer = StubServer(STUB_SEED, ZoneOffset.UTC, clock, "127.0.0.1", 0).start()

/**
 * The questions of ADR 0034 section 20 on 60 filled days of stub data: the stress and rest of yesterday (ADR 0010 section 9,
 * J4) give at least one. The cost of section 20.13 is only reported (`build/reports/energy-questions.md`): the times
 * depend on the machine, so nothing asserts them.
 */
@SpringBootTest(
    properties = [
        // the stub leaves out some days (no watch, not synced): 75 days give the 60 filled ones the cost is measured on
        "garmincoach.sync.backfill-days=75",
        "garmincoach.sync.per-day-backfill-days=75",
        "garmincoach.sync.max-activity-enrichments-per-run=1000",
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.garmin.min-request-interval=0ms",
        "garmincoach.garmin.initial-backoff=1ms",
    ],
)
@AutoConfigureMockMvc
@Import(PostgresTestContainer::class, EnergyQuestionsStubTest.Wiring::class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Tag("scenario")
class EnergyQuestionsStubTest {

    @TestConfiguration(proxyBeanMethods = false)
    class Wiring {
        @Bean @Primary fun testApiKeySupplier() = EnvironmentOrFileApiKeySupplier(
            mapOf(EnvironmentOrFileApiKeySupplier.KEY_VARIABLE to "stub-key"), Files.createTempDirectory("garmincoach-questions-key").resolve("key"),
        )

        @Bean @Primary fun testClock(): Clock = clock
    }

    @Autowired lateinit var sync: SyncService
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase

    @BeforeAll
    fun fillDatabase() {
        val owner = postgres.ownerId()
        mvc.post("/api/energy/consent") {
            header("Origin", ALLOWED_ORIGIN)
            contentType = MediaType.APPLICATION_JSON
            content = """{"version":"energie-2"}"""
        }.andExpect { status { isOk() } }
        val run = UserScope.run(owner) { (sync.run(UserId(owner), SyncTrigger.MANUAL) as SyncOutcome.Completed).run }
        assertThat(run.status).describedAs("sync error: ${run.error}").isEqualTo(SyncRunStatus.SUCCEEDED)
        assertThat(filledDays()).describedAs("days with a Body Battery line").isGreaterThanOrEqualTo(60)
    }

    @Test
    fun `the stress and rest of yesterday give a user of the stub at least one question`() {
        forget()

        val questions = questions("?date=2026-11-21&questions=new")

        assertThat(questions.map { it["kind"] to it["start"] }).describedAs("the stress and the rest of J4")
            .containsExactly("STRESS" to "2026-11-21T09:30:00Z", "REST" to "2026-11-21T15:10:00Z")
    }

    @Test
    fun `the cost of asking is reported for today and yesterday`() {
        val rows = listOf("today" to "?date=2026-11-22", "yesterday" to "?date=2026-11-21").map { (name, date) ->
            val plain = timed(date)
            val asking = timed("$date&questions=new")
            val stored = median("$date&questions=new") {}
            assertThat(questions(date)).describedAs("the poll answers what was stored").isEqualTo(questions("$date&questions=new"))
            "| $name | ${ms(plain)} | ${ms(asking)} | ${ms(asking - plain)} | ${ms(stored)} | ${questions(date).size} |"
        }
        val file = Path.of("build/reports/energy-questions.md")
        Files.createDirectories(file.parent)
        Files.writeString(
            file,
            "Median of $TIMED_RUNS reads of GET /api/energy/day after $WARM_UP to warm up, ${filledDays()} days with a Body Battery line.\n\n" +
                "| day | poll ms | questions=new, nothing stored ms | extra ms | questions=new, already stored ms | questions |\n|---|---|---|---|---|---|\n" +
                rows.joinToString("\n") + "\n",
        )
    }

    private fun filledDays(): Long = checkNotNull(
        postgres.owner.queryForObject("SELECT count(DISTINCT calendar_date) FROM body_battery_sample", Long::class.java),
    )

    private fun forget() = postgres.owner.update("DELETE FROM energy_question")

    private fun timed(query: String): Double = median(query) { forget() }

    private fun median(query: String, before: () -> Unit): Double {
        repeat(WARM_UP) {
            before()
            day(query)
        }
        return List(TIMED_RUNS) {
            before()
            val start = System.nanoTime()
            day(query)
            (System.nanoTime() - start) / 1_000_000.0
        }.sorted()[TIMED_RUNS / 2]
    }

    private fun ms(value: Double) = "%.1f".format(value)

    private fun questions(query: String): List<Map<String, Any?>> = JsonPath.read(day(query), "$.questions")

    private fun day(query: String): String {
        val response = mvc.get("/api/energy/day$query").andReturn().response
        assertThat(response.status).describedAs("GET $query: ${response.contentAsString.take(300)}").isEqualTo(200)
        return response.contentAsString
    }

    companion object {
        private const val WARM_UP = 15
        private const val TIMED_RUNS = 31

        @JvmStatic
        @DynamicPropertySource
        fun garmin(registry: DynamicPropertyRegistry) {
            registry.add("garmincoach.garmin.base-url") { "http://127.0.0.1:${stub.port}" }
        }

        @JvmStatic
        @AfterAll
        fun stopStub() = stub.close()
    }
}
