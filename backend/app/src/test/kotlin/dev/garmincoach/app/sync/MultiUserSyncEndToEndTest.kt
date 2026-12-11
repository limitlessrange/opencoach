package dev.garmincoach.app.sync

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.anyUrl
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.matching
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching
import com.github.tomakehurst.wiremock.http.Request
import dev.garmincoach.app.auth.AuthService
import dev.garmincoach.app.connection.UserKeyStore
import dev.garmincoach.app.scheduling.SyncScheduler
import dev.garmincoach.app.scheduling.UserSyncAvailability
import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.app.support.FILE_PATH_PATTERN
import dev.garmincoach.app.support.FIXTURE_ENDPOINTS
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.TOKEN_PATH
import dev.garmincoach.app.support.TestDatabase
import dev.garmincoach.app.support.activityZip
import dev.garmincoach.app.support.garminFixture
import dev.garmincoach.app.support.loopbackUrl
import dev.garmincoach.app.support.loopbackWireMock
import dev.garmincoach.app.support.unsignedJwt
import dev.garmincoach.core.model.UserId
import dev.garmincoach.garmin.EnvironmentOrFileApiKeySupplier
import jakarta.servlet.http.Cookie
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.put
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

private const val PASSWORD = "correct horse battery"
private const val KEY_A = "TEST-KEY-A-7f3a91"
private const val KEY_B = "TEST-KEY-B-2d4f60"

/** Distinct tokens, so every data request shows whose key it was made with. */
private val JWT_A = unsignedJwt(Instant.now().plusSeconds(10L * 365 * 24 * 3600))
private val JWT_B = unsignedJwt(Instant.now().plusSeconds(10L * 365 * 24 * 3600 + 1))

private const val DAILY_SUMMARIES = "/usersummary-service/v2/dailysummaries"
private const val SLEEP = "/sleep-service/sleep/dailySleepSummariesByDate"
private const val ACTIVITY_SEARCH = "/activitylist-service/activities/search/activities"

/** B's daily summaries: the fixture with other step counts, so whose rows they are is visible in the values too. */
private val B_DAILY_SUMMARIES = garminFixture("daily-summaries.json").replace("\"value\":11234", "\"value\":22221").replace("\"value\":6402", "\"value\":7772")

/**
 * ADR 0019 sections 3-4 and U5/U6 end to end, with auth on: two users, each with their own key, against WireMock stubs
 * matched on the Authorization header (a key only works for its own user's stubs). Rounds go through the real
 * [SyncScheduler] and its executor; "Sync now" and the status go through the API with each user's session. Setup and
 * inspection SQL runs over the owner connection ([TestDatabase.owner], U4). Key files are in a temp directory.
 */
@SpringBootTest(
    properties = [
        "garmincoach.auth.enabled=true",
        "garmincoach.auth.username=owner-a",
        "garmincoach.auth.password=$PASSWORD",
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.sync.backfill-days=3",
        "garmincoach.sync.per-day-backfill-days=1",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.garmin.min-request-interval=0ms",
        "garmincoach.garmin.initial-backoff=1ms",
        "garmincoach.garmin.max-backoff=1ms",
        "garmincoach.garmin.request-timeout=20s",
        "logging.level.dev.garmincoach=DEBUG",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Import(PostgresTestContainer::class, MultiUserSyncEndToEndTest.TempKeyFile::class)
@ExtendWith(OutputCaptureExtension::class)
@Timeout(120)
class MultiUserSyncEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TempKeyFile {
        /** The owner's key file in a temp directory; the other users' key files go to `users/<id>/` next to it. */
        @Bean
        @Primary
        fun tempKeySupplier() = EnvironmentOrFileApiKeySupplier(emptyMap(), ownerKeyFile)
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase
    @Autowired lateinit var scheduler: SyncScheduler
    @Autowired lateinit var keys: UserKeyStore
    @Autowired lateinit var auth: AuthService
    @Autowired @Qualifier("syncExecutor") lateinit var executor: ExecutorService

    private val jdbc: JdbcTemplate get() = postgres.owner

    // The real ids are set in reset(); a UserId is always positive, so these are placeholders only.
    private var a = UserId(Long.MAX_VALUE)
    private var b = UserId(Long.MAX_VALUE)

    @BeforeEach
    fun reset() {
        gate = null
        garmin.resetAll()
        jdbc.execute("TRUNCATE ${DATA_TABLES_SYNCED.joinToString()} RESTART IDENTITY CASCADE")
        jdbc.update("DELETE FROM auth_session")
        a = UserId(postgres.ownerId())
        jdbc.update("DELETE FROM app_user WHERE id <> ?", a.value)
        val bId = checkNotNull(
            jdbc.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('user-b', ?, 'USER', now()) RETURNING id",
                Long::class.java,
                auth.hash(PASSWORD),
            ),
        )
        b = UserId(bId)
        keyDir.toFile().listFiles()?.forEach { it.deleteRecursively() }
        // Through the one writer, like PUT /api/garmin/key; and fresh clients (a cached token would skip the token call).
        keys.store(a).store(KEY_A)
        keys.store(b).store(KEY_B)
        keys.keyChanged(a)
        keys.keyChanged(b)
        garmin.stubUser(KEY_A, JWT_A, garminFixture("daily-summaries.json"), garminFixture("activities-search.json"))
        garmin.stubUser(KEY_B, JWT_B, B_DAILY_SUMMARIES, "[]")
    }

    // --- rounds through the scheduler ---

    @Test
    fun `a round syncs every user with their own key, and each user's rows hold only their own data`() {
        scheduler.dailyRun()
        awaitIdle()

        assertThat(runs()).containsExactly("${a.value} SUCCEEDED", "${b.value} SUCCEEDED")
        assertThat(jdbc.queryForList("SELECT user_id || ':' || steps FROM daily_summary ORDER BY user_id, calendar_date", String::class.java))
            .containsExactly("${a.value}:11234", "${a.value}:6402", "${b.value}:22221", "${b.value}:7772")
        assertThat(jdbc.queryForList("SELECT DISTINCT user_id FROM activity", Long::class.java)).containsExactly(a.value)
        assertThat(count("sleep", a)).isPositive().isEqualTo(count("sleep", b))
        // The post-sync hook stored today's food target row of each synced user (the wiring of ADR 0022 F7.4).
        assertThat(jdbc.queryForList("SELECT user_id FROM food_target_day ORDER BY user_id", Long::class.java)).containsExactly(a.value, b.value)
        // Each key was exchanged once, for its own user, and every data request used the matching token.
        assertThat(garmin.findAll(postRequestedFor(urlPathEqualTo(TOKEN_PATH))).map { it.getHeader("Authorization") })
            .containsExactly("ApiKey $KEY_A", "ApiKey $KEY_B")
        assertThat(garmin.findAll(getRequestedFor(anyUrl()).withHeader("Authorization", equalTo("Bearer $JWT_B")))).isNotEmpty()
        assertThat(garmin.findAllUnmatchedRequests()).isEmpty()

        // Through the API, each user sees their own run.
        val statusA = mvc.get("/api/sync/status") { as_(a) }.andReturn().json()
        val statusB = mvc.get("/api/sync/status") { as_(b) }.andReturn().json()
        assertThat(statusA).contains("\"id\":${runId(a)}").doesNotContain("\"id\":${runId(b)},")
        assertThat(statusB).contains("\"id\":${runId(b)}").doesNotContain("\"id\":${runId(a)},")
    }

    @Test
    fun `Garmin rejecting A's key marks only A's connection INVALID, and the round goes on with B`() {
        garmin.stubFor(post(urlPathEqualTo(TOKEN_PATH)).withHeader("Authorization", equalTo("ApiKey $KEY_A")).willReturn(aResponse().withStatus(401)))

        scheduler.dailyRun()
        awaitIdle()

        assertThat(runs()).containsExactly("${a.value} FAILED", "${b.value} SUCCEEDED")
        assertThat(error(a)).contains("Unauthorized")
        assertThat(connectionState(a)).isEqualTo("INVALID")
        assertThat(connectionState(b)).isEqualTo("CONNECTED")
        assertThat(count("daily_summary", b)).isPositive()
    }

    @Test
    fun `RateLimited ends the round, so the next user is not called at all`() {
        garmin.stubFor(
            get(urlPathEqualTo(DAILY_SUMMARIES)).withHeader("Authorization", equalTo("Bearer $JWT_A"))
                .willReturn(aResponse().withStatus(429).withHeader("Retry-After", "0")),
        )

        scheduler.dailyRun()
        awaitIdle()

        assertThat(runs()).containsExactly("${a.value} FAILED")
        assertThat(error(a)).contains("RateLimited")
        assertThat(garmin.findAll(postRequestedFor(urlPathEqualTo(TOKEN_PATH)).withHeader("Authorization", equalTo("ApiKey $KEY_B")))).isEmpty()
        assertThat(garmin.findAll(getRequestedFor(anyUrl()).withHeader("Authorization", equalTo("Bearer $JWT_B")))).isEmpty()
    }

    @Test
    fun `a 403 on a data request stays Forbidden for that stream, the key is not marked rejected and the round goes on`() {
        garmin.stubFor(get(urlPathEqualTo(SLEEP)).withHeader("Authorization", equalTo("Bearer $JWT_A")).willReturn(aResponse().withStatus(403)))

        scheduler.dailyRun()
        awaitIdle()

        assertThat(runs()).containsExactly("${a.value} PARTIAL", "${b.value} SUCCEEDED")
        assertThat(jdbc.queryForObject("SELECT last_error FROM sync_state WHERE user_id = ? AND stream = 'SLEEP'", String::class.java, a.value))
            .contains("Forbidden")
        assertThat(connectionState(a)).isEqualTo("CONNECTED")
        assertThat(jdbc.queryForObject("SELECT count(*) FROM garmin_connection WHERE rejected_at IS NOT NULL", Int::class.java)).isZero()
    }

    @Test
    fun `a user disabled while their run is between streams stops at the next stream`() {
        holdFirst(DAILY_SUMMARIES, JWT_B) { jdbc.update("UPDATE app_user SET disabled_at = now() WHERE id = ?", b.value) }

        scheduler.dailyRun()
        awaitIdle()

        assertThat(runs()).containsExactly("${a.value} SUCCEEDED", "${b.value} FAILED")
        assertThat(error(b)).isEqualTo("Stopped at SLEEP: ${UserSyncAvailability.USER_UNAVAILABLE}")
        assertThat(bRequestsTo(SLEEP)).isEmpty()
        assertThat(count("daily_summary", b)).describedAs("the stream that was running finished").isPositive()
    }

    @Test
    fun `a user deleted during their run makes no further Garmin call and leaves no rows`() {
        holdFirst(DAILY_SUMMARIES, JWT_B) { jdbc.update("DELETE FROM app_user WHERE id = ?", b.value) }

        scheduler.dailyRun()
        awaitIdle()

        assertThat(runs()).containsExactly("${a.value} SUCCEEDED")
        assertThat(bRequestsTo(SLEEP)).isEmpty()
        assertThat(DATA_TABLES_SYNCED.sumOf { count(it, b) }).isZero()
    }

    // --- "Sync now" and the status, per user through the API ---

    @Test
    fun `Sync now syncs only the asking user through the scheduler, and while it runs another user gets 409 and a tick is skipped`() {
        val release = holdFirst(DAILY_SUMMARIES, JWT_A, wait = true)

        mvc.post("/api/sync") { as_(a); header("Origin", ALLOWED_ORIGIN) }.andExpect { status { isAccepted() } }
        try {
            assertThat(release.reached.await(10, TimeUnit.SECONDS)).isTrue()

            assertThat(mvc.get("/api/sync/status") { as_(a) }.andReturn().json()).contains("\"running\":true")
            assertThat(mvc.get("/api/sync/status") { as_(b) }.andReturn().json()).contains("\"running\":false")
            mvc.post("/api/sync") { as_(b); header("Origin", ALLOWED_ORIGIN) }.andExpect {
                status { isConflict() }
                jsonPath("$.result") { value("ALREADY_RUNNING") }
            }
            scheduler.dailyRun() // skipped: a run is busy
        } finally {
            release.proceed.countDown()
        }
        awaitIdle()

        assertThat(runs()).containsExactly("${a.value} SUCCEEDED")
        assertThat(garmin.findAll(getRequestedFor(anyUrl()).withHeader("Authorization", equalTo("Bearer $JWT_B")))).isEmpty()
        assertThat(mvc.get("/api/sync/status") { as_(a) }.andReturn().json()).contains("\"running\":false")
    }

    @Test
    fun `Sync now as B runs B's sync only, in B's scope`() {
        mvc.post("/api/sync") { as_(b); header("Origin", ALLOWED_ORIGIN) }.andExpect { status { isAccepted() } }
        awaitIdle()

        assertThat(runs()).containsExactly("${b.value} SUCCEEDED")
        assertThat(jdbc.queryForList("SELECT DISTINCT user_id FROM daily_summary", Long::class.java)).containsExactly(b.value)
        assertThat(garmin.findAll(getRequestedFor(anyUrl()).withHeader("Authorization", equalTo("Bearer $JWT_A")))).isEmpty()
    }

    // --- the key of a user who is not the owner ---

    @Test
    fun `a non-owner's key and key file never appear in a response or the logs, and their reason names no server detail`(output: CapturedOutput) {
        keys.store(b).remove()
        val responses = mutableListOf<String>()

        val noKey = mvc.get("/api/sync/status") { as_(b) }.andReturn().json().also(responses::add)
        assertThat(noKey).contains("\"disabledReason\":\"${UserSyncAvailability.NO_KEY_NON_OWNER}\"")
        responses += mvc.post("/api/sync") { as_(b); header("Origin", ALLOWED_ORIGIN) }.andExpect { status { isServiceUnavailable() } }.andReturn().json()

        responses += mvc.put("/api/garmin/key") {
            as_(b)
            header("Origin", ALLOWED_ORIGIN)
            contentType = MediaType.APPLICATION_JSON
            content = """{"apiKey":"$KEY_B"}"""
        }.andExpect { status { isOk() }; jsonPath("$.state") { value("CONNECTED") }; jsonPath("$.managedByEnvironment") { value(false) } }.andReturn().json()
        responses += mvc.get("/api/garmin/connection") { as_(b) }.andReturn().json()
        responses += mvc.get("/api/sync/status") { as_(b) }.andReturn().json()
        assertThat(UserKeyStore.userKeyFile(ownerKeyFile, b.value)).hasContent(KEY_B)
        responses += mvc.delete("/api/garmin/key") { as_(b); header("Origin", ALLOWED_ORIGIN) }.andExpect { status { isNoContent() } }.andReturn().json()

        assertThat(UserKeyStore.userKeyFile(ownerKeyFile, b.value)).doesNotExist()
        assertThat(ownerKeyFile).describedAs("the owner's key is another file").hasContent(KEY_A)
        responses.forEach {
            assertThat(it).doesNotContain(KEY_B).doesNotContain(keyDir.toString()).doesNotContain(EnvironmentOrFileApiKeySupplier.KEY_VARIABLE)
        }
        assertThat(output.all).doesNotContain(KEY_B).doesNotContain(keyDir.toString())
    }

    @Test
    fun `GET and PUT of the key act on the current user only`() {
        // A's key file is A's alone: B's view and B's delete do not touch it.
        assertThat(mvc.get("/api/garmin/connection") { as_(b) }.andReturn().json()).contains("\"state\":\"CONNECTED\"")
        mvc.delete("/api/garmin/key") { as_(b); header("Origin", ALLOWED_ORIGIN) }.andExpect { status { isNoContent() } }

        assertThat(mvc.get("/api/garmin/connection") { as_(b) }.andReturn().json()).contains("\"state\":\"NOT_CONNECTED\"")
        assertThat(mvc.get("/api/garmin/connection") { as_(a) }.andReturn().json()).contains("\"state\":\"CONNECTED\"")
        assertThat(ownerKeyFile).hasContent(KEY_A)
    }

    // --- helpers ---

    private class Hold(val reached: CountDownLatch, val proceed: CountDownLatch)

    /**
     * Holds the response to the first request for [path] made with [jwt] until [action] ran (or, with [wait], until
     * the returned [Hold.proceed] is counted down): the run is then provably between two calls.
     */
    private fun holdFirst(path: String, jwt: String, wait: Boolean = false, action: () -> Unit = {}): Hold {
        val hold = Hold(CountDownLatch(1), CountDownLatch(if (wait) 1 else 0))
        val seen = AtomicInteger()
        gate = { request ->
            if (request.url.startsWith(path) && request.getHeader("Authorization") == "Bearer $jwt" && seen.getAndIncrement() == 0) {
                action()
                hold.reached.countDown()
                check(hold.proceed.await(30, TimeUnit.SECONDS)) { "the test never released the held request" }
            }
        }
        return hold
    }

    private fun awaitIdle() {
        executor.submit {}.get(60, TimeUnit.SECONDS)
    }

    private fun runs(): List<String> =
        jdbc.queryForList("SELECT user_id || ' ' || status FROM sync_run ORDER BY user_id, id", String::class.java).filterNotNull()

    private fun runId(user: UserId): Long = checkNotNull(jdbc.queryForObject("SELECT max(id) FROM sync_run WHERE user_id = ?", Long::class.java, user.value))

    private fun error(user: UserId): String? = jdbc.queryForObject("SELECT error FROM sync_run WHERE user_id = ? ORDER BY id DESC LIMIT 1", String::class.java, user.value)

    private fun count(table: String, user: UserId): Int =
        checkNotNull(jdbc.queryForObject("SELECT count(*) FROM $table WHERE user_id = ?", Int::class.java, user.value))

    private fun connectionState(user: UserId): String? =
        Regex(""""state":"([A-Z_]+)"""").find(mvc.get("/api/garmin/connection") { as_(user) }.andReturn().json())?.groupValues?.get(1)

    private fun bRequestsTo(path: String) =
        garmin.findAll(getRequestedFor(urlPathEqualTo(path)).withHeader("Authorization", equalTo("Bearer $JWT_B")))

    private fun MvcResult.json(): String = response.contentAsString

    private val sessions = mutableMapOf<UserId, String>()

    /** Acts as [user] with a session of their own (logged in once per test). */
    private fun org.springframework.test.web.servlet.MockHttpServletRequestDsl.as_(user: UserId) {
        val token = sessions.getOrPut(user) { login(if (user == a) "owner-a" else "user-b") }
        cookie(Cookie("gc_session", token))
        val ip = freshIp()
        with { it.also { r -> r.remoteAddr = ip } }
    }

    private fun login(username: String): String {
        val ip = freshIp()
        val result = mvc.post("/api/auth/login") {
            contentType = MediaType.APPLICATION_JSON
            header("Origin", ALLOWED_ORIGIN)
            content = """{"username":"$username","password":"$PASSWORD","client":"WEB"}"""
            with { it.also { r -> r.remoteAddr = ip } }
        }.andReturn()
        check(result.response.status in 200..299) { "login of $username: ${result.response.status} ${result.response.contentAsString}" }
        return checkNotNull(result.response.getHeader("Set-Cookie")).substringAfter("gc_session=").substringBefore(';')
    }

    private fun freshIp() = "10.2.${ips.incrementAndGet() / 250}.${ips.get() % 250 + 1}"

    companion object {
        private val ips = AtomicInteger()
        private val garmin: WireMockServer = loopbackWireMock()
        private val keyDir: Path = Files.createTempDirectory("garmincoach-multi-user-key")
        private val ownerKeyFile: Path = keyDir.resolve("garmin").resolve("connect-personal-api-key")

        /** The sync tables plus what the tests read; TRUNCATE runs over the owner connection. */
        private val DATA_TABLES_SYNCED = listOf(
            "daily_summary", "sleep", "hrv", "body_battery", "body_battery_sample", "body_battery_event", "stress", "vo2_max",
            "daily_heart_rate", "fitness_age", "heart_rate_zones", "activity", "activity_file", "activity_heart_rate_sample",
            "activity_route_point", "strength_set", "strength_workout_step", "sync_state", "sync_run", "daily_progress",
            "garmin_connection",
        )

        /** Runs in WireMock's request thread before the response is sent (see [holdFirst]). */
        @Volatile
        private var gate: ((Request) -> Unit)? = null

        init {
            garmin.addMockServiceRequestListener { request, _ -> gate?.invoke(request) }
        }

        @JvmStatic
        @DynamicPropertySource
        fun garminUrl(registry: DynamicPropertyRegistry) {
            registry.add("garmincoach.garmin.base-url") { garmin.loopbackUrl }
        }

        /** Every endpoint answers only requests that carry [key] (token) or [jwt] (data): another user's key gets a 404. */
        private fun WireMockServer.stubUser(key: String, jwt: String, dailySummaries: String, activities: String) {
            val bearer = equalTo("Bearer $jwt")
            stubFor(post(urlPathEqualTo(TOKEN_PATH)).withHeader("Authorization", equalTo("ApiKey $key")).willReturn(aResponse().withBody(jwt)))
            FIXTURE_ENDPOINTS.forEach { (pattern, fixture) ->
                val body = when (fixture) {
                    "daily-summaries.json" -> dailySummaries
                    "activities-search.json" -> activities
                    else -> garminFixture(fixture)
                }
                stubFor(get(urlPathMatching(pattern)).withHeader("Authorization", bearer).willReturn(jsonBody(body)))
            }
            stubFor(
                get(urlPathEqualTo(ACTIVITY_SEARCH)).withHeader("Authorization", bearer).withQueryParam("start", matching("[1-9][0-9]*"))
                    .willReturn(jsonBody("[]")),
            )
            stubFor(
                get(urlPathMatching(FILE_PATH_PATTERN)).withHeader("Authorization", bearer)
                    .willReturn(aResponse().withHeader("Content-Type", "application/zip").withBody(activityZip())),
            )
        }

        private fun jsonBody(body: String) = aResponse().withHeader("Content-Type", "application/json").withBody(body)
    }
}
