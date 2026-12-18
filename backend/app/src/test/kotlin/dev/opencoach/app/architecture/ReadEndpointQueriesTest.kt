package dev.opencoach.app.architecture

import com.jayway.jsonpath.JsonPath
import dev.opencoach.app.persistence.UserScope
import dev.opencoach.app.support.CountingDataSourcePostProcessor
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.RecordedStatements
import dev.opencoach.app.support.StatementCounter
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.core.model.UserId
import dev.opencoach.core.sync.SyncOutcome
import dev.opencoach.core.sync.SyncRunStatus
import dev.opencoach.core.sync.SyncService
import dev.opencoach.core.sync.SyncTrigger
import dev.opencoach.garmin.ApiKeySupplier
import dev.opencoach.stub.StubServer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.web.bind.annotation.RequestMethod
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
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
 * How many SQL statements each `GET` of the API runs, on 130 days of stub data. The counts are fixed in
 * `performance/read-endpoint-queries.txt`: an endpoint that starts to read in a loop fails here, and one that got
 * better lowers its line. A new endpoint needs a line, or a reason in [NOT_MEASURED]. The times are only reported
 * (`build/reports/read-endpoints.md`): they depend on the machine, so nothing asserts them.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.backfill-days=130",
        "garmincoach.sync.per-day-backfill-days=130",
        "garmincoach.sync.max-activity-enrichments-per-run=1000",
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.garmin.min-request-interval=0ms",
        "garmincoach.garmin.initial-backoff=1ms",
    ],
)
@AutoConfigureMockMvc
@Import(PostgresTestContainer::class, ReadEndpointQueriesTest.Wiring::class)
@Tag("scenario")
class ReadEndpointQueriesTest {

    @TestConfiguration(proxyBeanMethods = false)
    class Wiring {
        @Bean @Primary fun testApiKeySupplier(): ApiKeySupplier = ApiKeySupplier { "stub-key" }
        @Bean @Primary fun testClock(): Clock = clock

        companion object {
            @Bean
            @JvmStatic
            fun countingDataSource() = CountingDataSourcePostProcessor()
        }
    }

    private class Measured(val endpoint: String, val statements: RecordedStatements, val medianMillis: Double, val bytes: Int)

    @Autowired lateinit var sync: SyncService
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase
    @Autowired lateinit var requestMappingHandlerMapping: RequestMappingHandlerMapping

    @Test
    fun `no read endpoint runs more SQL statements than its line allows`() {
        fillDatabase()
        val values = pathValues()
        val endpoints = readEndpoints()
        assertThat(NOT_MEASURED.keys - endpoints).describedAs("NOT_MEASURED names endpoints that do not exist").isEmpty()

        val paths = (endpoints - NOT_MEASURED.keys).associateWith { pathOf(it, values) }
        val unanswered = paths.values.map { it to mvc.get(it).andReturn().response }.filter { (_, response) -> response.status != 200 }
            .map { (path, response) -> "$path: ${response.status} ${response.contentAsString.take(200)}" }
        assertThat(unanswered).describedAs("endpoints without a 200: give them data or a path value, or a reason in NOT_MEASURED").isEmpty()

        val measured = paths.map { (endpoint, path) -> measure(endpoint, path) }
        report(measured)

        assertThat(measured.sumOf { it.statements.sql.size }).describedAs("statements seen by the counter").isGreaterThan(100)
        val expected = budget()
        val actual = measured.associate { it.endpoint to it.statements.sql.size }
        val differences = (expected.keys + actual.keys).sorted().mapNotNull { endpoint ->
            val now = actual[endpoint]
            val allowed = expected[endpoint]
            when {
                now == allowed -> null
                now == null -> "$endpoint: has a line but is not measured; remove the line"
                allowed == null -> "$endpoint: no line yet; it runs $now"
                now > allowed -> "$endpoint: runs $now statements, $allowed allowed; read in one query instead of in a loop"
                else -> "$endpoint: runs $now statements, better than $allowed; lower the line"
            }
        }
        assertThat(differences).describedAs("$BUDGET_FILE (details: $REPORT)").isEmpty()
    }

    private fun fillDatabase() {
        val owner = postgres.ownerId()
        val run = UserScope.run(owner) { (sync.run(UserId(owner), SyncTrigger.MANUAL) as SyncOutcome.Completed).run }
        assertThat(run.status).describedAs("sync error: ${run.error}").isEqualTo(SyncRunStatus.SUCCEEDED)
        for (seed in listOf("body-log-seed.sql", "journal-seed.sql", "coach-seed.sql", "weigh-days-seed.sql")) postgres.owner.execute(seedText(seed))
    }

    /** The psql script [file] of tools/stub as plain SQL, with `now()` at the fixed clock. */
    private fun seedText(file: String): String =
        Files.readString(Path.of("../../tools/stub/$file")).lineSequence().filterNot { it.trimStart().startsWith("\\") }.joinToString("\n")
            .replace("now()", "'$NOW'::timestamptz").replace(":'zone'", "'UTC'").replace(":'scenario'", "'default'")

    /** Every `GET` pattern of the app's own controllers. */
    private fun readEndpoints(): Set<String> = requestMappingHandlerMapping.handlerMethods
        .filter { (info, method) -> info.methodsCondition.methods.let { it.isEmpty() || RequestMethod.GET in it } && method.beanType.packageName.startsWith("dev.opencoach.app") }
        .flatMap { it.key.patternValues }.toSortedSet()

    /** A value that exists in the data for the path variables of each pattern that has them. */
    private fun pathValues(): Map<String, Map<String, String>> {
        val activity = checkNotNull(
            postgres.owner.queryForObject("SELECT max(activity_id) FROM activity WHERE type_key = 'running' AND route_status = 'DONE'", Long::class.java),
        ).toString()
        val exercise = JsonPath.read<String>(body("/api/strength"), "$.exercises[0].exerciseKey")
        return mapOf(
            "/api/activities/{id}/heart-rate" to mapOf("id" to activity),
            "/api/workouts/{id}" to mapOf("id" to activity),
            "/api/strength/exercises/{key}" to mapOf("key" to exercise),
            "/api/healing/{part}" to mapOf("part" to "lower-back"),
            "/api/body/suggestions/{part}" to mapOf("part" to "lower-back"),
            "/api/exercises/{id}" to mapOf("id" to LIBRARY_EXERCISE),
            "/api/exercises/{id}/photos/{n}" to mapOf("id" to LIBRARY_EXERCISE, "n" to "0"),
        )
    }

    private fun body(path: String): String {
        val response = mvc.get(path).andReturn().response
        assertThat(response.status).describedAs("GET $path: ${response.contentAsString.take(300)}").isEqualTo(200)
        return response.contentAsString
    }

    private fun pathOf(endpoint: String, values: Map<String, Map<String, String>>): String =
        values[endpoint].orEmpty().entries.fold(endpoint) { path, (name, value) -> path.replace("{$name}", value) }

    private fun measure(endpoint: String, path: String): Measured {
        repeat(WARM_UP) { body(path) }
        var bytes = 0
        val statements = StatementCounter.record { bytes = body(path).length }
        val millis = List(TIMED_RUNS) {
            val start = System.nanoTime()
            body(path)
            (System.nanoTime() - start) / 1_000_000.0
        }.sorted()
        return Measured(endpoint, statements, millis[TIMED_RUNS / 2], bytes)
    }

    private fun budget(): Map<String, Int> =
        checkNotNull(javaClass.classLoader.getResource(BUDGET_FILE)) { "no $BUDGET_FILE" }.readText().lines()
            .map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }
            .associate { line -> line.substringBeforeLast(' ').trim() to line.substringAfterLast(' ').toInt() }

    private fun report(measured: List<Measured>) {
        val rows = measured.sortedByDescending { it.statements.sql.size }.joinToString("\n") {
            val (sql, times) = it.statements.mostRepeated ?: ("-" to 0)
            "| ${it.endpoint} | ${it.statements.sql.size} | ${it.statements.checkouts} | ${"%.1f".format(it.medianMillis)} | ${it.bytes} | $times x `${sql.take(110).replace("|", "/")}` |"
        }
        val file = Path.of(REPORT)
        Files.createDirectories(file.parent)
        Files.writeString(file, "| endpoint | statements | connections | median ms | characters | most repeated |\n|---|---|---|---|---|---|\n$rows\n")
    }

    companion object {
        private const val BUDGET_FILE = "performance/read-endpoint-queries.txt"
        private const val REPORT = "build/reports/read-endpoints.md"
        private const val LIBRARY_EXERCISE = "Seated_Floor_Hamstring_Stretch"
        private const val WARM_UP = 3
        private const val TIMED_RUNS = 7

        /** Endpoints without a line, each with the reason. */
        private val NOT_MEASURED: Map<String, String> = mapOf(
            "/api/admin/feedback/{userId}/{id}/screenshot" to "no feedback with a screenshot in the stub data",
            "/api/admin/security" to "exists only with the login on",
            "/api/admin/users" to "exists only with the login on",
            "/api/food/products/barcode/{code}" to "asks Open Food Facts",
            "/api/food/products" to "asks Open Food Facts",
            "/api/workouts/templates/{id}" to "no own workout in the stub data",
        )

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
