package dev.opencoach.app.architecture

import com.jayway.jsonpath.JsonPath
import dev.opencoach.app.scope.UserScope
import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.CountingDataSourcePostProcessor
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.RecordedStatements
import dev.opencoach.app.support.StatementCounter
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.core.builder.Workout
import dev.opencoach.core.builder.WorkoutKind
import dev.opencoach.core.builder.WorkoutStep
import dev.opencoach.core.model.UserId
import dev.opencoach.core.builder.port.WorkoutRepository
import dev.opencoach.core.sync.SyncOutcome
import dev.opencoach.core.sync.SyncRunStatus
import dev.opencoach.core.sync.SyncService
import dev.opencoach.core.sync.SyncTrigger
import dev.opencoach.garmin.EnvironmentOrFileApiKeySupplier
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
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import org.springframework.web.bind.annotation.RequestMethod
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
import java.nio.file.Files
import java.nio.file.Path
import java.sql.Timestamp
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
@Tag("guard")
class ReadEndpointQueriesTest {

    @TestConfiguration(proxyBeanMethods = false)
    class Wiring {
        /** The app's own supplier with a key, so that the app itself finds the owner connected: without one it skips Garmin reads. */
        @Bean @Primary fun testApiKeySupplier() =
            EnvironmentOrFileApiKeySupplier(mapOf(EnvironmentOrFileApiKeySupplier.KEY_VARIABLE to "stub-key"), Files.createTempDirectory("garmincoach-queries-key").resolve("key"))

        @Bean @Primary fun testClock(): Clock = clock

        companion object {
            @Bean
            @JvmStatic
            fun countingDataSource() = CountingDataSourcePostProcessor()
        }
    }

    private class Measured(val endpoint: String, val statements: RecordedStatements, val medianMillis: Double, val bytes: Int)

    @Autowired lateinit var sync: SyncService
    @Autowired lateinit var workouts: WorkoutRepository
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
        // routes are off for a person without a row (ADR 0046 §2.3); the measured activity needs its route
        postgres.owner.update("INSERT INTO route_settings (user_id, routes, updated_at) VALUES (?, true, now()) ON CONFLICT DO NOTHING", owner)
        // Energie shows nothing without the CURRENT consent; the sync stores the same with or without it, so the order is for the reader
        send("POST", "/api/energy/consent", """{"version":"energie-2"}""")
        val run = UserScope.run(owner) { (sync.run(UserId(owner), SyncTrigger.MANUAL) as SyncOutcome.Completed).run }
        assertThat(run.status).describedAs("sync error: ${run.error}").isEqualTo(SyncRunStatus.SUCCEEDED)
        for (seed in listOf("body-log-seed.sql", "journal-seed.sql", "coach-seed.sql", "weigh-days-seed.sql")) postgres.owner.execute(seedText(seed))
        seedEnergy(owner)
        seedCoachChat(owner)
        seedOwnProducts()
        seedManualWorkouts(owner)
        seedWorkoutTemplates(owner)
        assertSeeded()
    }

    /** A write of the app's own REST API as the owner (auth is off); the Origin header is the one the `/api` filter wants. */
    private fun send(method: String, path: String, json: String): String {
        val response = mvc.perform(
            MockMvcRequestBuilders.request(HttpMethod.valueOf(method), path)
                .header("Origin", ALLOWED_ORIGIN).contentType(MediaType.APPLICATION_JSON).content(json),
        ).andReturn().response
        assertThat(response.status).describedAs("$method $path: ${response.contentAsString.take(300)}").isIn(200, 201)
        return response.contentAsString
    }

    /** Energie on with its settings, 3 own categories, 4 moments today and one yesterday, battery answers for both days, and 3 old checks (the check itself is retired, ADR 0035 §5.4). */
    private fun seedEnergy(owner: Long) {
        send("PUT", "/api/energy/settings", """{"heartRateMedication":false,"threshold":40}""")
        val own = listOf("Wandelen" to "WALK", "Lezen" to "BOOK", "Muziek" to "MUSIC").map { (name, icon) ->
            JsonPath.read<Number>(send("POST", "/api/energy/categories", """{"name":"$name","icon":"$icon"}"""), "$.id").toLong()
        }
        val moments = listOf(
            """{"category":"VISIT","ownCategory":null,"at":"2026-11-22T08:30:00Z","minutes":30}""",
            """{"category":"NAP","ownCategory":null,"at":"2026-11-22T07:00:00Z","minutes":20}""",
            """{"category":null,"ownCategory":${own[0]},"at":"2026-11-22T09:00:00Z","minutes":15}""",
            """{"category":null,"ownCategory":${own[1]},"at":"2026-11-22T09:30:00Z","minutes":45}""",
            """{"category":"VISIT","ownCategory":null,"at":"2026-11-21T19:00:00Z","minutes":60}""",
        )
        moments.forEachIndexed { i, json -> send("PUT", "/api/energy/moments/00000000-0000-0000-0000-00000000010$i", json) }
        // a COMPLETE day (group B: nine statements) with Lichaam at 0: the save offers something small, and the read of today serves it (ADR 0035 section 12)
        send(
            "PUT", "/api/energy/batteries/2026-11-22",
            """{"answers":{"BODY_STRENGTH":0,"BODY_AFTER_BREAK":0,"BODY_PAIN":0,"FEELING_CALM":3,"FEELING_COPE":3,"FEELING_NEEDS":3,"MIND_CLEAR":3,"MIND_FOCUS":3,"MIND_CONVERSATION":3}}""",
        )
        send("PUT", "/api/energy/batteries/2026-11-21", """{"answers":{"BODY_STRENGTH":1}}""")
        for ((date, level) in listOf("2026-11-20" to 2, "2026-11-19" to 3, "2026-11-18" to 4)) {
            postgres.owner.update(
                "INSERT INTO fatigue_check (user_id, calendar_date, level, over_limit, answered_at, updated_at) VALUES (?, ?::date, ?, false, ?::timestamptz, ?::timestamptz)",
                owner, date, level, NOW.toString(), NOW.toString(),
            )
        }
    }

    /** 3 turns of the coach chat; the language model is not asked, so the rows are written the way a turn stores them: one card (V26) and one link on the second answer. */
    private fun seedCoachChat(owner: Long) {
        val turns = listOf("Hoe slaap ik beter?" to "Probeer vaste tijden.", "Wat eet ik na het sporten?" to "Iets met eiwit.", "Ik heb zin in een wandeling." to "Goed idee.")
        turns.forEachIndexed { i, (question, answer) ->
            val at = Timestamp.from(NOW.minusSeconds(3600L - i * 600L))
            val asked = Timestamp.from(NOW.minusSeconds(3600L - i * 600L - 60L))
            postgres.owner.update("INSERT INTO coach_message (user_id, role, text, created_at) VALUES (?, 'USER', ?, ?)", owner, question, asked)
            val reply = checkNotNull(
                postgres.owner.queryForObject(
                    "INSERT INTO coach_message (user_id, role, text, created_at, links) VALUES (?, 'COACH', ?, ?, CAST(? AS jsonb)) RETURNING id",
                    Long::class.java, owner, answer, at, if (i == 1) """["food:2026-11-21"]""" else null,
                ),
            )
            if (i == 1) {
                postgres.owner.update(
                    "INSERT INTO coach_action (user_id, message_id, kind, payload, status, created_at) VALUES (?, ?, 'FOOD_LOG', CAST(? AS jsonb), 'OPEN', ?)",
                    owner, reply,
                    """{"date":"2026-11-21","slot":"LUNCH","dropped":0,"items":[{"name":"Skyr","amount":150,"unit":"g","kcal":95,"proteinG":16,"carbsG":6,"fatG":0,"portion":null,"count":null}]}""", at,
                )
            }
        }
    }

    /** 3 own products through the REST route; one is logged with a portion, so that it has a usual portion. */
    private fun seedOwnProducts() {
        // kcal = 4 protein + 4 carbs + 9 fat (the server refuses numbers that do not add up)
        val ids = listOf(listOf("Eigen granola", 400, 10, 60, 13), listOf("Eigen yoghurt", 60, 5, 5, 2), listOf("Eigen brood", 250, 8, 45, 4)).map { (name, kcal, p, c, f) ->
            JsonPath.read<Number>(
                send("POST", "/api/food/own-products", """{"name":"$name","brand":"Huismerk","barcode":null,"unit":"g","per100":{"kcal":$kcal,"proteinG":$p,"carbsG":$c,"fatG":$f}}"""),
                "$.ownProductId",
            ).toLong()
        }
        send("POST", "/api/food/entries", """{"date":"2026-11-22","slot":"BREAKFAST","source":"OWN","ownProductId":${ids[2]},"portion":{"name":"plakje","grams":35,"ml":null},"count":2}""")
    }

    /** Own workouts are closed to a person with a Garmin key (409 GARMIN_CONNECTED), as the owner of the stub data is: so rows. */
    private fun seedManualWorkouts(owner: Long) {
        listOf(Triple("2026-11-21", "RUN", 30), Triple("2026-11-19", "WALK", 45), Triple("2026-11-17", "YOGA", 40)).forEach { (date, kind, minutes) ->
            postgres.owner.update(
                "INSERT INTO manual_workout (user_id, workout_date, kind, title, minutes, intensity, distance_km, created_at, updated_at) VALUES (?, ?::date, ?, NULL, ?, 'NORMAL', NULL, ?, ?)",
                owner, date, kind, minutes, Timestamp.from(NOW), Timestamp.from(NOW),
            )
        }
    }

    /** 3 workout templates with 2 steps each, through the repository the app uses. */
    private fun seedWorkoutTemplates(owner: Long) {
        val steps = listOf(
            WorkoutStep("Goblet_Squat", "Goblet Squat", "SQUAT.GOBLET_SQUAT", 3, 10, null, null, false, 20.0, 45, null, "Diep zakken"),
            WorkoutStep(null, "Wandoefening", null, 2, null, 20, null, true, null, 20, "Schuif langs de muur", "Ruimte voor de schouders"),
        )
        for ((name, kind) in listOf("Losmaken" to WorkoutKind.MOBILITY, "Kracht" to WorkoutKind.STRENGTH, "Rustig" to WorkoutKind.MIXED)) {
            UserScope.run(owner) { workouts.insert(UserId(owner), Workout(0, name, kind, 25, null, steps, NOW, NOW)) }
        }
    }

    /** A seed that silently stops working would make its endpoints cheap again: each one answers with at least 3 rows here. */
    private fun assertSeeded() {
        val day = body("/api/energy/day")
        assertThat(JsonPath.read<String>(day, "$.state")).describedAs("Energie day: any other state skips most of its reads").isEqualTo("OK")
        assertThat(JsonPath.read<List<Any>>(day, "$.moments")).describedAs("moments of today").hasSizeGreaterThanOrEqualTo(3)
        assertThat(JsonPath.read<Any?>(day, "$.batteries")).describedAs("battery answers of today").isNotNull()
        val week = body("/api/energy/week")
        assertThat(JsonPath.read<String>(week, "$.state")).describedAs("Energie week: any other state skips its reads").isEqualTo("OK")
        assertThat(JsonPath.read<List<Any>>(week, "$.days[?(@.measured == 'FULL')]")).describedAs("a FULL day of the week").isNotEmpty()
        assertThat(JsonPath.read<List<Any>>(week, "$.days[*].moments[*]")).describedAs("a moment in the week").isNotEmpty()
        assertThat(JsonPath.read<String?>(day, "$.batteries.exercise.part")).describedAs("something small is served today: the day read then reads the row and the switch").isEqualTo("BODY")
        assertThat(JsonPath.read<String?>(body("/api/energy/consent"), "$.acceptedVersion")).describedAs("accepted consent").isEqualTo("energie-2")
        assertThat(JsonPath.read<List<Any>>(body("/api/energy/categories"), "$.own")).describedAs("own categories").hasSizeGreaterThanOrEqualTo(3)
        assertThat(JsonPath.read<Number>(body("/api/energy/settings"), "$.threshold").toInt()).describedAs("Energie settings").isEqualTo(40)
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM fatigue_check", Long::class.java)).describedAs("fatigue checks").isGreaterThanOrEqualTo(3)
        val chat = body("/api/coach/messages")
        assertThat(JsonPath.read<List<Any>>(chat, "$.messages")).describedAs("coach messages").hasSizeGreaterThanOrEqualTo(6)
        assertThat(JsonPath.read<List<Any>>(chat, "$.messages[*].actions[*]")).describedAs("action cards").isNotEmpty()
        assertThat(JsonPath.read<List<Any>>(chat, "$.messages[*].links[*]")).describedAs("links").isNotEmpty()
        val own = body("/api/food/own-products")
        assertThat(JsonPath.read<List<Any>>(own, "$.products")).describedAs("own products").hasSizeGreaterThanOrEqualTo(3)
        assertThat(JsonPath.read<List<Any?>>(own, "$.products[?(@.portion != null)]")).describedAs("own products with a portion").isNotEmpty()
        assertThat(JsonPath.read<List<Any>>(body("/api/food/recent"), "$.items[?(@.ownProductId != null)]")).describedAs("own products logged before").isNotEmpty()
        assertThat(JsonPath.read<List<Any>>(body("/api/workouts/manual"), "$.workouts")).describedAs("own workouts").hasSizeGreaterThanOrEqualTo(3)
        val templates = JsonPath.read<List<Map<String, Any?>>>(body("/api/workouts/templates"), "$.workouts")
        assertThat(templates).describedAs("workout templates").hasSizeGreaterThanOrEqualTo(3)
        assertThat(templates.map { (it["steps"] as? List<*>)?.size ?: 0 }).describedAs("steps per template").allMatch { it >= 2 }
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
        val template = checkNotNull(postgres.owner.queryForObject("SELECT min(id) FROM workout_template", Long::class.java)).toString()
        val exercise = JsonPath.read<String>(body("/api/strength"), "$.exercises[0].exerciseKey")
        return mapOf(
            "/api/activities/{id}/heart-rate" to mapOf("id" to activity),
            "/api/workouts/{id}" to mapOf("id" to activity),
            "/api/strength/exercises/{key}" to mapOf("key" to exercise),
            "/api/healing/{part}" to mapOf("part" to "lower-back"),
            "/api/body/suggestions/{part}" to mapOf("part" to "lower-back"),
            "/api/workouts/templates/{id}" to mapOf("id" to template),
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
        values[endpoint].orEmpty().entries.fold(endpoint) { path, (name, value) -> path.replace("{$name}", value) } + QUERIES[endpoint].orEmpty()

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

        /** The query of an endpoint that refuses to answer without one. */
        private val QUERIES: Map<String, String> = mapOf("/api/account/retention/preview" to "?history=12&chats=3")

        /** Endpoints without a line, each with the reason. */
        private val NOT_MEASURED: Map<String, String> = mapOf(
            "/api/account" to "exists only with the login on",
            "/api/account/export/{ticket}" to "exists only with the login on; a ticket works once",
            "/api/admin/feedback/{userId}/{id}/screenshot" to "no feedback with a screenshot in the stub data",
            "/api/admin/security" to "exists only with the login on",
            "/api/admin/users" to "exists only with the login on",
            "/api/auth/sessions" to "exists only with the login on",
            "/api/auth/second-factor" to "exists only with the login on",
            "/api/food/products/barcode/{code}" to "asks Open Food Facts",
            "/api/food/products" to "asks Open Food Facts",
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
