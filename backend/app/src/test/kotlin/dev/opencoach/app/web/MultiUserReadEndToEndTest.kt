package dev.opencoach.app.web

import dev.opencoach.app.auth.AuthService
import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.MutableClock
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.support.TwoUserData
import dev.opencoach.garmin.EnvironmentOrFileApiKeySupplier
import jakarta.servlet.http.Cookie
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import org.springframework.beans.factory.annotation.Qualifier

private const val PASSWORD = "correct horse battery"

/**
 * ADR 0019 U11 for the read models, with auth on and real Postgres: two logged-in users whose data differ
 * ([TwoUserData]) call the read endpoints. A sees only A's rows, B only B's; B's activity id in a path answers exactly
 * like an unknown id (404 with the same body, never 403). No test reaches Garmin; the key file is a temp file.
 */
@SpringBootTest(
    properties = [
        "garmincoach.auth.enabled=true",
        "garmincoach.auth.username=alex",
        "garmincoach.auth.password=$PASSWORD",
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.enabled=false",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Import(PostgresTestContainer::class, MultiUserReadEndToEndTest.TestBeans::class)
class MultiUserReadEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestBeans {
        @Bean
        @Primary
        fun fixedClock() = MutableClock(Instant.parse("2026-03-15T10:00:00Z"))

        @Bean
        @Primary
        fun tempKeySupplier() = EnvironmentOrFileApiKeySupplier(emptyMap(), keyFile)
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var db: TestDatabase
    @Autowired lateinit var auth: AuthService
    @Autowired @Qualifier("requestMappingHandlerMapping") lateinit var mappings: RequestMappingHandlerMapping

    private val json = JsonMapper.builder().build()
    private lateinit var cookieA: String
    private lateinit var cookieB: String

    @BeforeEach
    fun seed() {
        if (seeded.compareAndSet(false, true)) {
            val a = db.ownerId() // the bootstrap user "alex"
            db.owner.update(
                "INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('reader-b', ?, 'USER', now())",
                auth.hash(PASSWORD),
            )
            val b = checkNotNull(db.owner.queryForObject("SELECT id FROM app_user WHERE username = 'reader-b'", Long::class.java))
            TwoUserData.seed(db, a, b)
        }
        cookieA = login("alex")
        cookieB = login("reader-b")
    }

    private fun login(username: String): String = mvc.post("/api/auth/login") {
        contentType = MediaType.APPLICATION_JSON
        header("Origin", ALLOWED_ORIGIN)
        content = """{"username":"$username","password":"$PASSWORD","client":"WEB"}"""
        with { it.also { r -> r.remoteAddr = "10.9.${ips.incrementAndGet() / 250}.${ips.get() % 250 + 1}" } }
    }.andReturn().let { it.response.getHeader("Set-Cookie")!!.substringAfter("gc_session=").substringBefore(';') }

    private fun get(path: String, cookie: String): MvcResult = mvc.get(path) { cookie(Cookie("gc_session", cookie)) }.andReturn()

    private fun body(path: String, cookie: String): JsonNode {
        val result = get(path, cookie)
        assertThat(result.response.status).describedAs("GET $path").isEqualTo(200)
        return json.readTree(result.response.contentAsString)
    }

    private fun JsonNode.texts(field: String) = (0 until size()).map { get(it).get(field).asString() }
    private fun JsonNode.ints(field: String) = (0 until size()).map { get(it).get(field).asInt() }

    @Test
    fun `days and activities list only the logged-in user's rows`() {
        assertThat(body("/api/days", cookieA).ints("steps")).containsExactly(1112, 1111)
        assertThat(body("/api/days", cookieB).ints("steps")).containsExactly(2222, 5555)
        assertThat(body("/api/activities", cookieA).texts("name")).containsExactly("A-run", "A-walk")
        assertThat(body("/api/activities", cookieB).texts("name")).containsExactly("B-ride", "B-swim")
    }

    @Test
    fun `the heart rate of a shared activity id is the user's own, and the other user's id has no samples`() {
        assertThat(body("/api/activities/${TwoUserData.SHARED_ID}/heart-rate", cookieA).ints("bpm")).containsExactly(140)
        assertThat(body("/api/activities/${TwoUserData.SHARED_ID}/heart-rate", cookieB).ints("bpm")).containsExactly(99)
        assertThat(body("/api/activities/${TwoUserData.B_ONLY_ID}/heart-rate", cookieA).size()).isZero()
        assertThat(body("/api/activities/${TwoUserData.B_ONLY_ID}/heart-rate", cookieB).size()).isZero() // B's has none either
        assertThat(body("/api/activities/${TwoUserData.SHARED_ID}/heart-rate", cookieB).size()).isEqualTo(1)
    }

    @Test
    fun `the workout list and detail are the user's own and the other user's id is 404 exactly like an unknown id`() {
        assertThat(body("/api/workouts", cookieA).get("workouts").texts("name")).containsExactly("A-run", "A-walk")
        assertThat(body("/api/workouts", cookieB).get("workouts").texts("name")).containsExactly("B-ride", "B-swim")
        assertThat(body("/api/workouts/${TwoUserData.SHARED_ID}", cookieA).get("workout").get("name").asString()).isEqualTo("A-run")
        assertThat(body("/api/workouts/${TwoUserData.SHARED_ID}", cookieB).get("workout").get("name").asString()).isEqualTo("B-ride")

        val others = get("/api/workouts/${TwoUserData.B_ONLY_ID}", cookieA)
        val unknown = get("/api/workouts/424242", cookieA)
        assertThat(others.response.status).isEqualTo(404)
        // the same problem body, apart from the request path it echoes
        assertThat(others.response.contentAsString.replace("/api/workouts/${TwoUserData.B_ONLY_ID}", "/api/workouts/x"))
            .isEqualTo(unknown.response.contentAsString.replace("/api/workouts/424242", "/api/workouts/x"))
        assertThat(get("/api/workouts/${TwoUserData.A_ONLY_ID}", cookieB).response.status).isEqualTo(404)
        assertThat(get("/api/workouts/${TwoUserData.A_ONLY_ID}", cookieA).response.status).isEqualTo(200)
    }

    @Test
    fun `the dashboard and the history are computed from the user's own days`() {
        val day = TwoUserData.DAY
        assertThat(body("/api/dashboard?date=$day", cookieA).get("sleep").get("score").get("value").asInt()).isEqualTo(81)
        assertThat(body("/api/dashboard?date=$day", cookieB).get("sleep").get("score").get("value").asInt()).isEqualTo(42)
        assertThat(body("/api/dashboard?date=$day", cookieA).get("lastSyncedAt").asString()).isEqualTo("2026-03-15T07:30:00Z")
        assertThat(body("/api/dashboard?date=$day", cookieB).get("lastSyncedAt").asString()).isEqualTo("2026-03-15T08:00:00Z")

        fun sleepOfDay(cookie: String) = body("/api/history?days=7", cookie).get("days")
            .first { it.get("date").asString() == day.toString() }.get("sleepScore").asInt()
        assertThat(sleepOfDay(cookieA)).isEqualTo(81)
        assertThat(sleepOfDay(cookieB)).isEqualTo(42)
    }

    @Test
    fun `the home shows the user's own last workout`() {
        assertThat(body("/api/home", cookieA).get("lastWorkout").get("workout").get("name").asString()).isEqualTo("A-run")
        assertThat(body("/api/home", cookieB).get("lastWorkout").get("workout").get("name").asString()).isEqualTo("B-ride")
    }

    @Test
    @Tag("guard")
    fun `no read endpoint of one user mentions the other user's activities`() {
        val reads = mappings.handlerMethods.keys.flatMap { info ->
            val methods = info.methodsCondition.methods.map { it.name }
            info.pathPatternsCondition?.patternValues.orEmpty()
                .filter { it.startsWith("/api/") && !it.contains("{") && !it.startsWith("/api/auth/") && !it.startsWith("/api/garmin") }
                .filter { methods.isEmpty() || "GET" in methods }
        }.distinct()
        assertThat(reads).contains("/api/home", "/api/status", "/api/insights", "/api/journal", "/api/history", "/api/workouts", "/api/days")

        for (path in reads) {
            val ofA = get(path, cookieA).response
            val ofB = get(path, cookieB).response
            assertThat(ofA.status).describedAs("GET $path as A").isLessThan(500)
            assertThat(ofB.status).describedAs("GET $path as B").isLessThan(500)
            assertThat(ofA.contentAsString).describedAs("GET $path as A").doesNotContain("B-ride", "B-swim")
            assertThat(ofB.contentAsString).describedAs("GET $path as B").doesNotContain("A-run", "A-walk")
        }
    }

    companion object {
        private val ips = AtomicInteger()
        private val seeded = java.util.concurrent.atomic.AtomicBoolean(false)
        private val keyDir: Path = Files.createTempDirectory("garmincoach-multiuser-key")
        private val keyFile: Path = keyDir.resolve("garmin").resolve("key")
    }
}
