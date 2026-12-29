package dev.opencoach.app.web

import com.github.tomakehurst.wiremock.WireMockServer
import dev.opencoach.app.account.ExportLanguage
import dev.opencoach.app.account.ExportTickets
import dev.opencoach.app.auth.AuthService
import dev.opencoach.app.connection.UserKeyStore
import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.ALL_DATA_TABLES
import dev.opencoach.app.support.ENERGY_TABLES
import dev.opencoach.app.support.NoOwnerScope
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.support.loopbackUrl
import dev.opencoach.app.support.loopbackWireMock
import dev.opencoach.app.support.stubActivityFile
import dev.opencoach.app.support.stubFixtures
import dev.opencoach.app.support.stubToken
import dev.opencoach.app.support.restoreBootstrapState
import dev.opencoach.app.support.truncateData
import dev.opencoach.app.scheduling.NotificationRunner
import dev.opencoach.core.model.UserId
import dev.opencoach.core.notify.PushDevice
import dev.opencoach.core.notify.port.PushMessage
import dev.opencoach.core.notify.port.PushResult
import dev.opencoach.core.notify.port.PushSender
import dev.opencoach.garmin.EnvironmentOrFileApiKeySupplier
import jakarta.servlet.http.Cookie
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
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
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.HexFormat
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

private const val PASSWORD = "correct horse battery"
private const val NAME_A = "cross-a"
private const val NAME_B = "cross-b"
private const val KEY_A = "TEST-KEY-CROSS-A-41c7e2"
private const val KEY_A_NEW = "TEST-KEY-CROSS-A-NEW-9e02f1"
private const val KEY_B = "TEST-KEY-CROSS-B-58d3a7"

private val NOW: Instant = Instant.parse("2026-11-17T08:00:00Z")

/** The host of the test push devices: the recording sender accepts them (never a real push service). */
private const val TEST_PUSH_HOST = "https://push.example.test/"

/**
 * ADR 0019 U11 (gap review G11): the cross-user test, with auth ON and real logins, through every endpoint.
 *
 * - A is the bootstrap admin (the owner); B is a second user, logged in with their own session ([CrossUserData] has
 *   what each user owns: B has different values, dates and ids A lacks, and ids that collide with A's on purpose).
 * - Every read of A is recorded while A is the ONLY user; then B and B's data are added, B reads everything first
 *   (a cache keyed without the user would then serve B's answer), and every read of A must be byte-identical.
 * - B's ids in a path answer A exactly like an unknown id (or like a request that has nothing to act on): never 403.
 * - Every mutation as A leaves all of B's rows in all 28 data tables byte-identical (`row_to_json` over the owner
 *   connection), and is paired with a check that A's own change landed.
 * - The endpoints come from [RequestMappingHandlerMapping]: one that is neither covered here nor allow-listed with a
 *   reason fails the test, so a new endpoint cannot skip this test unnoticed.
 *
 * No user scope comes from the test ([NoOwnerScope]): every request gets its scope from the app's own filter.
 * Garmin is WireMock (token, fixtures, FIT file); the key files are in a temp directory.
 */
@SpringBootTest(
    properties = [
        "garmincoach.auth.enabled=true",
        "garmincoach.auth.username=$NAME_A",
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
        // ADR 0031: the seeded push endpoints are a dead loopback port (http), so a test push fails as UNREACHABLE, never a real service.
        "garmincoach.push.allow-insecure-endpoints=true",
        "garmincoach.push.extra-hosts=127.0.0.1",
        // ADR 0032: feedback is on; "GitHub" is the same loopback server (api-url below), never the real API.
        "garmincoach.feedback.github-token=github_pat_FAKE_CROSS_USER_TOKEN",
        "garmincoach.feedback.github-repo=owner/name",
        "garmincoach.feedback.public-url=https://garmin.example.org",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Import(PostgresTestContainer::class, CrossUserIsolationTest.TestBeans::class)
@NoOwnerScope
@Timeout(300)
@Tag("guard")
class CrossUserIsolationTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestBeans {
        @Bean
        @Primary
        fun fixedClock(): Clock = Clock.fixed(NOW, ZoneOffset.UTC)

        /**
         * ADR 0034 T6: the push sender of the app, except that a device on the test host `push.example.test` accepts and is recorded; every other
         * device (the seeded dead loopback endpoints) still goes to the real sender and fails as UNREACHABLE. Nothing leaves the process.
         */
        @Bean
        @Primary
        fun recordingPushSender(@Qualifier("pushSender") real: PushSender) = RecordingPushSender(real)

        /** The owner's (A's) key file in a temp directory; B's goes to `users/<id>/` next to it. */
        @Bean
        @Primary
        fun tempKeySupplier() = EnvironmentOrFileApiKeySupplier(emptyMap(), ownerKeyFile)
    }

    class RecordingPushSender(private val real: PushSender) : PushSender {
        /** (endpoint, payload type) of every push a test device received. */
        val sent = CopyOnWriteArrayList<Pair<String, String>>()

        override fun accepts(endpoint: String, p256dh: String, auth: String) = real.accepts(endpoint, p256dh, auth)

        override fun viaRelay(endpoint: String) = real.viaRelay(endpoint)

        override fun send(device: PushDevice, message: PushMessage): PushResult {
            if (!device.endpoint.startsWith(TEST_PUSH_HOST)) return real.send(device, message)
            sent += device.endpoint to message.payload.type
            return PushResult.Accepted(201)
        }
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var pushes: RecordingPushSender
    @Autowired lateinit var runner: NotificationRunner
    @Autowired lateinit var db: TestDatabase
    @Autowired lateinit var auth: AuthService
    @Autowired lateinit var keys: UserKeyStore
    @Autowired lateinit var tickets: ExportTickets
    @Autowired @Qualifier("requestMappingHandlerMapping") lateinit var mappings: RequestMappingHandlerMapping
    @Autowired @Qualifier("syncExecutor") lateinit var executor: ExecutorService
    @Autowired @Qualifier("integrationsExecutor") lateinit var integrationsExecutor: ExecutorService
    @Autowired @Qualifier("coachExecutor") lateinit var coachExecutor: ExecutorService

    private val owner: JdbcTemplate get() = db.owner

    private var a = 0L
    private var b = 0L
    private lateinit var cookieA: String
    private lateinit var cookieB: String

    /** The context is cached: hand the owner back as the bootstrap made them to whatever class runs next in it. */
    @AfterEach
    fun restoreOwner() {
        owner.restoreBootstrapState()
    }

    @BeforeEach
    fun onlyA() {
        garmin.resetAll()
        garmin.stubToken()
        garmin.stubFixtures()
        garmin.stubActivityFile()
        // The same loopback server also plays A's Mealie (ADR 0021 section 6.3): paths that no Garmin route uses.
        garmin.stubFor(com.github.tomakehurst.wiremock.client.WireMock.get("/api/users/self").willReturn(com.github.tomakehurst.wiremock.client.WireMock.aResponse().withBody("{}")))
        garmin.stubFor(
            com.github.tomakehurst.wiremock.client.WireMock.get(com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo("/api/recipes"))
                .willReturn(com.github.tomakehurst.wiremock.client.WireMock.aResponse().withBody("""{"page":1,"per_page":100,"total":1,"total_pages":1,"items":[{"id":"mealie-a-1","slug":"a","name":"A-soup"}]}""")),
        )
        // The same server also plays A's language model (ADR 0021 R16): /v1/models checks a key, /v1/chat/completions answers a chat turn.
        garmin.stubFor(
            com.github.tomakehurst.wiremock.client.WireMock.get(com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo("/v1/models"))
                .willReturn(com.github.tomakehurst.wiremock.client.WireMock.aResponse().withBody("""{"data":[]}""")),
        )
        garmin.stubFor(
            com.github.tomakehurst.wiremock.client.WireMock.post(com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo("/v1/chat/completions"))
                .willReturn(com.github.tomakehurst.wiremock.client.WireMock.aResponse().withBody("""{"choices":[{"message":{"role":"assistant","content":"A-chat-answer"},"finish_reason":"stop"}]}""")),
        )
        owner.truncateData(ALL_DATA_TABLES)
        // The isolation world starts A as a person who has not been through the flow (the mutations below move A's own rows): no onboarding or switch rows.
        owner.update("DELETE FROM user_onboarding")
        owner.update("DELETE FROM user_functions")
        // ADR 0032: the issue "GitHub" creates for A's feedback.
        garmin.stubFor(
            com.github.tomakehurst.wiremock.client.WireMock.post(com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo("/repos/owner/name/issues"))
                .willReturn(com.github.tomakehurst.wiremock.client.WireMock.aResponse().withStatus(201).withBody("""{"number":42}""")),
        )
        owner.update("DELETE FROM server_setting")
        owner.update("DELETE FROM auth_session")
        a = db.ownerId()
        owner.update("DELETE FROM app_user WHERE id <> ?", a)
        keyDir.toFile().listFiles()?.forEach { it.deleteRecursively() }
        keys.store(UserId(a)).store(KEY_A)
        keys.keyChanged(UserId(a))
        CrossUserData.seedA(owner, a)
        cookieA = login(NAME_A)
    }

    /** B with a session, a key file and data in every one of the 28 data tables. */
    private fun addB() {
        b = checkNotNull(
            owner.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, ?, 'USER', now()) RETURNING id",
                Long::class.java, NAME_B, auth.hash(PASSWORD),
            ),
        )
        CrossUserData.seedB(owner, b)
        keys.store(UserId(b)).store(KEY_B)
        keys.keyChanged(UserId(b))
        cookieB = login(NAME_B)
        val sessionOfB = checkNotNull(owner.queryForObject("SELECT id FROM auth_session WHERE user_id = ?", Long::class.java, b))
        sessionIdOfB = sessionOfB
        ticketOfB = (tickets.issue(b, sessionOfB, ExportLanguage.NL) as ExportTickets.Issue.Issued).ticket
        val empty = ALL_DATA_TABLES.filter { rows(it, b).isEmpty() }
        assertThat(empty).describedAs("B has rows in every data table").isEmpty()
    }

    // ------------------------------------------------------------------------------------------------- the cases

    private class Read(val pattern: String, val path: String)

    /** Every GET as A, with path variables and query values that B has data for and A has not. */
    private val reads = listOf(
        Read("/api/home", "/api/home"),
        Read("/api/account", "/api/account"), // ADR 0049: A is the owner here (OWNER), B's account state is B's own
        Read("/api/auth/sessions", "/api/auth/sessions"), // ADR 0049 section 3.2: A's own devices only; B's login makes no difference
        Read("/api/account/retention", "/api/account/retention"), // ADR 0049 section 2: A chose nothing, B chose 24 months and 3
        Read("/api/account/retention/preview", "/api/account/retention/preview?history=12&chats=3"), // B has an old workout, day and message that A has not
        Read("/api/account/routes", "/api/account/routes"), // ADR 0046 section 2.3: A has routes on (the owner of a migrated database), B has chosen off
        Read("/api/status", "/api/status"),
        Read("/api/healing/{part}", "/api/healing/knee-left"),
        Read("/api/healing/{part}", "/api/healing/lower-back"), // B: today
        Read("/api/healing/{part}", "/api/healing/hamstring-outer-left"), // B only
        Read("/api/insights", "/api/insights"),
        Read("/api/history", "/api/history"),
        Read("/api/history", "/api/history?days=7"),
        Read("/api/days", "/api/days"),
        Read("/api/activities", "/api/activities"),
        Read("/api/activities/{id}/heart-rate", "/api/activities/${CrossUserData.SHARED_ID}/heart-rate"),
        Read("/api/workouts", "/api/workouts"),
        Read("/api/workouts", "/api/workouts?type=cycling"), // B's type only
        Read("/api/workouts/{id}", "/api/workouts/${CrossUserData.SHARED_ID}"),
        Read("/api/workouts/{id}", "/api/workouts/${CrossUserData.SHARED_STRENGTH_ID}"),
        Read("/api/dashboard", "/api/dashboard"),
        Read("/api/dashboard", "/api/dashboard?date=${CrossUserData.YESTERDAY}"),
        Read("/api/dashboard", "/api/dashboard?date=${CrossUserData.B_ONLY_DAY}"),
        Read("/api/journal", "/api/journal"),
        Read("/api/strength", "/api/strength"),
        Read("/api/strength/exercises/{key}", "/api/strength/exercises/${CrossUserData.BENCH}"),
        Read("/api/body/suggestions", "/api/body/suggestions"),
        Read("/api/body/suggestions/{part}", "/api/body/suggestions/lower-back"),
        Read("/api/body/suggestions/{part}", "/api/body/suggestions/abs"), // B only, today
        Read("/api/exercises/{id}", "/api/exercises/${CrossUserData.STRETCH}"),
        Read("/api/exercises/{id}/photos/{n}", "/api/exercises/${CrossUserData.STRETCH}/photos/0"),
        Read("/api/checkin/today", "/api/checkin/today"),
        Read("/api/sync/status", "/api/sync/status"),
        Read("/api/garmin/connection", "/api/garmin/connection"),
        Read("/api/weight", "/api/weight"), // ADR 0021: A and B each have their own weigh-ins and goal
        Read("/api/integrations", "/api/integrations"), // ADR 0021: A and B each have their own feeds and Mealie
        Read("/api/coach/profile", "/api/coach/profile"), // ADR 0021: each user's own profile
        Read("/api/week", "/api/week?week=2026-W47"), // ADR 0021: this week: A's accepted plan, proposals and busy time
        Read("/api/week", "/api/week?week=2026-W48"), // B has a DRAFT here, A nothing
        Read("/api/week", "/api/week?week=2026-W49"), // A has a DRAFT here, B nothing
        Read("/api/coach/connection", "/api/coach/connection"), // ADR 0021 R16: each user's own model connection
        Read("/api/coach/messages", "/api/coach/messages"), // each user's own conversation
        Read("/api/coach/note", "/api/coach/note"), // ADR 0027: the user's own daily note (NONE here: no model is AVAILABLE; the rows are isolated in CoachDailyNoteTableTest)
        Read("/api/setup", "/api/setup"), // the setup checklist of the current user
        Read("/api/admin/setup", "/api/admin/setup"), // global settings: the same for every admin, 403 for B (a USER)
        Read("/api/admin/security", "/api/admin/security"), // ADR 0046 section 5: server-wide states, no user data; 403 for B (a USER)
        Read("/api/food", "/api/food?date=${CrossUserData.YESTERDAY}"), // ADR 0022: A's and B's own entries, Garmin items, totals and flag
        Read("/api/food", "/api/food?date=2026-11-17"), // A's planned meal, B's "B-soup" must not appear
        Read("/api/food/target/history", "/api/food/target/history?weeks=1"), // ADR 0022 F3: the user's own stored targets, intake and weight averages
        Read("/api/food/recent", "/api/food/recent"), // the user's own recent items
        Read("/api/food/recipes", "/api/food/recipes"), // the user's own Mealie cache
        Read("/api/food/meals", "/api/food/meals"), // ADR 0022 F36: A's saved meals only, B's "B-saved-meal" must not appear
        Read("/api/food/own-products", "/api/food/own-products"), // ADR 0022 F28: A's own products only, B's "B-own-product" must not appear
        Read("/api/workouts/templates", "/api/workouts/templates"), // ADR 0026: the user's own workouts of the workout builder
        Read("/api/workouts/templates/{id}", "/api/workouts/templates/${CrossUserData.A_TEMPLATE_ID}"),
        Read("/api/coach/focus", "/api/coach/focus"), // ADR 0026: the user's own focuses
        Read("/api/notifications/settings", "/api/notifications/settings"), // ADR 0031: B has a settings row, A the defaults
        Read("/api/notifications/devices", "/api/notifications/devices"), // each user's own devices
        Read("/api/notifications/vapid-key", "/api/notifications/vapid-key"), // the server's one public key, the same for everyone
        // ADR 0050 P6: the server's one relay address, the same for everyone; the route has no id, so it has no Foreign case.
        Read("/api/notifications/app-push", "/api/notifications/app-push"),
        Read("/api/feedback", "/api/feedback"), // ADR 0032: server-wide switches (B's 5 rows today change nothing for A)
        Read("/api/onboarding", "/api/onboarding"), // ADR 0033: A has no row (the flow shows at WELCOME), B is mid-flow at FUNCTIONS
        Read("/api/functions", "/api/functions"), // ADR 0033: A's live defaults from A's own evidence, B's stored switches and answer
        Read("/api/display", "/api/display"), // ADR 0034: A has the defaults, B has the large text and the start screen Energie
        Read("/api/energy/consent", "/api/energy/consent"), // ADR 0034: A has accepted nothing, B has accepted energie-1
        Read("/api/energy/settings", "/api/energy/settings"), // ADR 0034: A has the defaults, B has the medication answer and threshold 35
        Read("/api/energy/categories", "/api/energy/categories"), // ADR 0034 E4: A's own category only, never B's "B-secret-cat"
        // ADR 0034 E5 (EB6): A has no consent here (CONSENT_MISSING, nothing else read) while B has consent, a moment and a check; the day with both users'
        // data and A's consent is the test `A's Energie day shows only A's rows...` below.
        Read("/api/energy/day", "/api/energy/day"),
        Read("/api/energy/day", "/api/energy/day?date=${CrossUserData.YESTERDAY}"),
        // ADR 0034 E9 (EB6): A has no consent here (CONSENT_MISSING, nothing else); the patterns with both users' data and A's consent are the test
        // `A's Energie patterns use only A's logs...` below. The route has no id, so it has no Foreign case.
        Read("/api/energy/patterns", "/api/energy/patterns"),
        // ADR 0034 section 23 (EB6): A has no consent here (CONSENT_MISSING, nothing else read); the week with both users' data and A's consent is the test
        // `A's Energie week shows only A's rows...` below. The route has no id, so it has no Foreign case.
        Read("/api/energy/week", "/api/energy/week"),
        Read("/api/energy/week", "/api/energy/week?end=${CrossUserData.YESTERDAY}"),
        Read("/api/food/body", "/api/food/body"), // ADR 0033 section 5.4: A has no body data, B has a row
        Read("/api/workouts/manual", "/api/workouts/manual"), // ADR 0033 section 5.5: A's own manual workout only, never B's "B-secret-title"
    )

    /**
     * A request as A with B's id in it, and the request it must answer exactly like (an unknown id, or a read of the
     * same thing when nothing is there). [tokens] are the two ids, replaced in both bodies before the comparison.
     */
    private class Foreign(
        val method: String,
        val pattern: String,
        val path: String,
        val likePath: String,
        val tokens: Pair<String, String>,
        val status: Int,
        val body: String? = null,
        val likeMethod: String = method,
    )

    /** B's one-use export ticket (ADR 0049), made in [addB]; a getter below reads it, so the list is built after B exists. */
    private var ticketOfB = "no-ticket-of-b-yet"

    /** B's one session (ADR 0049 section 3.2), made in [addB]. */
    private var sessionIdOfB = 0L

    private val foreign get() = listOf(
        // ADR 0049 section 1.3: B's ticket opens nothing for A (the same 404 as an unknown ticket); A's session is another session.
        // ADR 0049 section 3.2: B's session id ends nothing of B's and answers like an unknown id (the same 404, never 403 or 409).
        Foreign("DELETE", "/api/auth/sessions/{id}", "/api/auth/sessions/$sessionIdOfB", "/api/auth/sessions/999999999", "$sessionIdOfB" to "999999999", 404),
        Foreign("GET", "/api/account/export/{ticket}", "/api/account/export/$ticketOfB", "/api/account/export/$UNKNOWN_TICKET", ticketOfB to UNKNOWN_TICKET, 404),
        Foreign("GET", "/api/workouts/{id}", "/api/workouts/${CrossUserData.B_ONLY_ID}", "/api/workouts/424242", "${CrossUserData.B_ONLY_ID}" to "424242", 404),
        Foreign("GET", "/api/workouts/{id}", "/api/workouts/${CrossUserData.B_ONLY_STRENGTH_ID}", "/api/workouts/424243", "${CrossUserData.B_ONLY_STRENGTH_ID}" to "424243", 404),
        Foreign(
            "GET", "/api/activities/{id}/heart-rate", "/api/activities/${CrossUserData.B_ONLY_ID}/heart-rate", "/api/activities/424242/heart-rate",
            "${CrossUserData.B_ONLY_ID}" to "424242", 200,
        ),
        Foreign("GET", "/api/strength/exercises/{key}", "/api/strength/exercises/${CrossUserData.DEADLIFT}", "/api/strength/exercises/$UNKNOWN_KEY", CrossUserData.DEADLIFT to UNKNOWN_KEY, 404),
        Foreign(
            "PUT", "/api/strength/exercises/{key}/settings", "/api/strength/exercises/${CrossUserData.DEADLIFT}/settings",
            "/api/strength/exercises/$UNKNOWN_KEY/settings", CrossUserData.DEADLIFT to UNKNOWN_KEY, 404, SETTINGS,
        ),
        Foreign(
            "DELETE", "/api/strength/exercises/{key}/settings", "/api/strength/exercises/${CrossUserData.DEADLIFT}/settings",
            "/api/strength/exercises/$UNKNOWN_KEY/settings", CrossUserData.DEADLIFT to UNKNOWN_KEY, 404,
        ),
        // ADR 0015 K15: B pinned its own deadlift; A, who has no such exercise, gets the answer of a key nobody has (404) and B's pin stays.
        Foreign(
            "PUT", "/api/strength/exercises/{key}/pin", "/api/strength/exercises/${CrossUserData.DEADLIFT}/pin",
            "/api/strength/exercises/$UNKNOWN_KEY/pin", CrossUserData.DEADLIFT to UNKNOWN_KEY, 404,
        ),
        Foreign(
            "DELETE", "/api/strength/exercises/{key}/pin", "/api/strength/exercises/${CrossUserData.DEADLIFT}/pin",
            "/api/strength/exercises/$UNKNOWN_KEY/pin", CrossUserData.DEADLIFT to UNKNOWN_KEY, 404,
        ),
        Foreign(
            "PUT", "/api/strength/advice/{id}/done", "/api/strength/advice/${CrossUserData.B_ONLY_ADVICE}/done",
            "/api/strength/advice/$UNKNOWN_ADVICE/done", CrossUserData.B_ONLY_ADVICE to UNKNOWN_ADVICE, 404,
        ),
        Foreign(
            "PUT", "/api/strength/advice/{id}/dismiss", "/api/strength/advice/${CrossUserData.B_ONLY_ADVICE}/dismiss",
            "/api/strength/advice/$UNKNOWN_ADVICE/dismiss", CrossUserData.B_ONLY_ADVICE to UNKNOWN_ADVICE, 404,
        ),
        // Undo of a decision that does not exist is fine (200): B's decision is not A's, so the same 200 as for an unknown id.
        Foreign(
            "DELETE", "/api/strength/advice/{id}", "/api/strength/advice/${CrossUserData.B_ONLY_ADVICE}",
            "/api/strength/advice/$UNKNOWN_ADVICE", CrossUserData.B_ONLY_ADVICE to UNKNOWN_ADVICE, 200,
        ),
        Foreign(
            "PUT", "/api/journal/moments/{id}/label", "/api/journal/moments/${CrossUserData.B_ONLY_MOMENT}/label",
            "/api/journal/moments/$UNKNOWN_MOMENT/label", CrossUserData.B_ONLY_MOMENT to UNKNOWN_MOMENT, 404, """{"item":"SAUNA"}""",
        ),
        Foreign(
            "PUT", "/api/journal/moments/{id}/dismiss", "/api/journal/moments/${CrossUserData.B_ONLY_MOMENT}/dismiss",
            "/api/journal/moments/$UNKNOWN_MOMENT/dismiss", CrossUserData.B_ONLY_MOMENT to UNKNOWN_MOMENT, 404,
        ),
        // B has TRAVEL today, A has not: like an item nobody has.
        Foreign("DELETE", "/api/journal/{day}/{item}", "/api/journal/today/TRAVEL", "/api/journal/today/ILL", "TRAVEL" to "ILL", 404),
        // B rated abs today, A did not: like a part nobody rated.
        Foreign("DELETE", "/api/body/today/{part}", "/api/body/today/abs", "/api/body/today/neck-front", "abs" to "neck-front", 404),
        // B has an open episode on this part, A has none: no follow-up, like a part nobody logged.
        Foreign(
            "PUT", "/api/body/today/{part}/follow-up", "/api/body/today/hamstring-outer-left/follow-up", "/api/body/today/neck-front/follow-up",
            "hamstring-outer-left" to "neck-front", 409, """{"answer":"BETTER"}""",
        ),
        // B has a calendar feed with this id, A has not: like a feed nobody has.
        Foreign(
            "DELETE", "/api/integrations/calendar/feeds/{id}", "/api/integrations/calendar/feeds/${CrossUserData.B_ONLY_FEED_ID}",
            "/api/integrations/calendar/feeds/424242", "${CrossUserData.B_ONLY_FEED_ID}" to "424242", 404,
        ),
        // B's plans, workouts and proposals: A gets the answer for ids nobody has (404), never 403 and never a trace of B.
        Foreign(
            "POST", "/api/week/plans/{id}/accept", "/api/week/plans/${CrossUserData.B_ONLY_DRAFT_ID}/accept", "/api/week/plans/424242/accept",
            "${CrossUserData.B_ONLY_DRAFT_ID}" to "424242", 404,
        ),
        Foreign(
            "POST", "/api/week/plans/{id}/discard", "/api/week/plans/${CrossUserData.B_ONLY_DRAFT_ID}/discard", "/api/week/plans/424242/discard",
            "${CrossUserData.B_ONLY_DRAFT_ID}" to "424242", 404,
        ),
        // ADR 0051 step 2: skipping, marking as seen and undoing B's Sunday proposal (B has its message row) is a plan nobody has.
        Foreign(
            "POST", "/api/week/plans/{id}/skip", "/api/week/plans/${CrossUserData.B_ONLY_DRAFT_ID}/skip", "/api/week/plans/424242/skip",
            "${CrossUserData.B_ONLY_DRAFT_ID}" to "424242", 404,
        ),
        Foreign(
            "PUT", "/api/week/plans/{id}/looked", "/api/week/plans/${CrossUserData.B_ONLY_DRAFT_ID}/looked", "/api/week/plans/424242/looked",
            "${CrossUserData.B_ONLY_DRAFT_ID}" to "424242", 404,
        ),
        Foreign(
            "POST", "/api/week/plans/{id}/reopen", "/api/week/plans/${CrossUserData.B_ONLY_PLAN_ID}/reopen", "/api/week/plans/424242/reopen",
            "${CrossUserData.B_ONLY_PLAN_ID}" to "424242", 404, """{"answer":"TAKEN"}""",
        ),
        Foreign(
            "POST", "/api/week/plans/{id}/mealie-sync", "/api/week/plans/${CrossUserData.B_ONLY_PLAN_ID}/mealie-sync", "/api/week/plans/424242/mealie-sync",
            "${CrossUserData.B_ONLY_PLAN_ID}" to "424242", 404,
        ),
        Foreign(
            "PATCH", "/api/week/workouts/{id}", "/api/week/workouts/${CrossUserData.B_ONLY_WORKOUT_ID}", "/api/week/workouts/424242",
            "${CrossUserData.B_ONLY_WORKOUT_ID}" to "424242", 404, """{"status":"DONE"}""",
        ),
        // ADR 0021 R44: B's item answers a move like an item nobody has (404 PLANNED_WORKOUT_NOT_FOUND), and B gets no proposal.
        Foreign(
            "POST", "/api/week/workouts/{id}/move", "/api/week/workouts/${CrossUserData.B_ONLY_WORKOUT_ID}/move", "/api/week/workouts/424242/move",
            "${CrossUserData.B_ONLY_WORKOUT_ID}" to "424242", 404, """{"date":"2026-11-19"}""",
        ),
        // ADR 0025 A15: B's one-off session (and a fixed session B skipped) answer A like an occurrence nobody has.
        Foreign(
            "PATCH", "/api/week/occurrences/{occurrenceId}", "/api/week/occurrences/ov:${CrossUserData.B_ONLY_OVERRIDE_ID}", "/api/week/occurrences/ov:424242",
            "ov:${CrossUserData.B_ONLY_OVERRIDE_ID}" to "ov:424242", 404, """{"status":"DONE"}""",
        ),
        // B skipped a fixed session on this date (V32 row); A gets the answer for an occurrence nobody has, for the fx form and the negative id.
        Foreign(
            "PATCH", "/api/week/occurrences/{occurrenceId}", "/api/week/occurrences/fx:2026-11-18:21:00", "/api/week/occurrences/fx:2026-11-18:20:00",
            "fx:2026-11-18:21:00" to "fx:2026-11-18:20:00", 404, """{"status":"DONE"}""",
        ),
        Foreign(
            "PATCH", "/api/week/workouts/{id}", "/api/week/workouts/${-(CrossUserData.B_ONLY_OVERRIDE_ID + 1_000_000_000_000L)}", "/api/week/workouts/-424242",
            "${-(CrossUserData.B_ONLY_OVERRIDE_ID + 1_000_000_000_000L)}" to "-424242", 404, """{"status":"DONE"}""",
        ),
        Foreign(
            "POST", "/api/coach/proposals/{id}/accept", "/api/coach/proposals/${CrossUserData.B_ONLY_PROPOSAL_ID}/accept", "/api/coach/proposals/424242/accept",
            "${CrossUserData.B_ONLY_PROPOSAL_ID}" to "424242", 404,
        ),
        Foreign(
            "POST", "/api/coach/proposals/{id}/dismiss", "/api/coach/proposals/${CrossUserData.B_ONLY_PROPOSAL_ID}/dismiss", "/api/coach/proposals/424242/dismiss",
            "${CrossUserData.B_ONLY_PROPOSAL_ID}" to "424242", 404,
        ),
        // ADR 0025 section 5: B's cards answer A like an id nobody has (404 ACTION_NOT_FOUND), and stay OPEN.
        Foreign(
            "POST", "/api/coach/actions/{id}/accept", "/api/coach/actions/${CrossUserData.B_ONLY_ACTION_ID}/accept", "/api/coach/actions/424242/accept",
            "${CrossUserData.B_ONLY_ACTION_ID}" to "424242", 404,
        ),
        Foreign(
            "POST", "/api/coach/actions/{id}/dismiss", "/api/coach/actions/${CrossUserData.B_ONLY_ACTION2_ID}/dismiss", "/api/coach/actions/424242/dismiss",
            "${CrossUserData.B_ONLY_ACTION2_ID}" to "424242", 404,
        ),
        // ADR 0026 section 5: B's workouts and focuses answer like ids nobody has (404), never 403 and never a trace of B.
        Foreign(
            "GET", "/api/workouts/templates/{id}", "/api/workouts/templates/${CrossUserData.B_ONLY_TEMPLATE_ID}", "/api/workouts/templates/424242",
            "${CrossUserData.B_ONLY_TEMPLATE_ID}" to "424242", 404,
        ),
        Foreign(
            "PATCH", "/api/workouts/templates/{id}", "/api/workouts/templates/${CrossUserData.B_ONLY_TEMPLATE_ID}", "/api/workouts/templates/424242",
            "${CrossUserData.B_ONLY_TEMPLATE_ID}" to "424242", 404, """{"name":"A-takes-over"}""",
        ),
        Foreign(
            "DELETE", "/api/workouts/templates/{id}", "/api/workouts/templates/${CrossUserData.B_ONLY_TEMPLATE_ID}", "/api/workouts/templates/424242",
            "${CrossUserData.B_ONLY_TEMPLATE_ID}" to "424242", 404,
        ),
        Foreign(
            "POST", "/api/coach/focus/{id}/close", "/api/coach/focus/${CrossUserData.B_ONLY_FOCUS_ID}/close", "/api/coach/focus/424242/close",
            "${CrossUserData.B_ONLY_FOCUS_ID}" to "424242", 404, """{"outcome":"A-closes-it"}""",
        ),
        // B's conversation: a `before` that is B's message id pages A's own messages, exactly like an id nobody has.
        Foreign(
            "GET", "/api/coach/messages", "/api/coach/messages?before=${CrossUserData.B_ONLY_MESSAGE_ID}", "/api/coach/messages?before=4242424",
            "${CrossUserData.B_ONLY_MESSAGE_ID}" to "4242424", 200,
        ),
        // B's food entry: PATCH and DELETE with B's id answer like an id nobody has.
        Foreign(
            "PATCH", "/api/food/entries/{id}", "/api/food/entries/${CrossUserData.B_ONLY_FOOD_ID}", "/api/food/entries/424242",
            "${CrossUserData.B_ONLY_FOOD_ID}" to "424242", 404, """{"kcal":10}""",
        ),
        // ADR 0022 F32: the entry is looked up first, so B's id answers 404 ENTRY_NOT_FOUND like an id nobody has, before the coach is asked.
        Foreign(
            "POST", "/api/food/entries/{id}/estimate-macros", "/api/food/entries/${CrossUserData.B_ONLY_FOOD_ID}/estimate-macros", "/api/food/entries/424242/estimate-macros",
            "${CrossUserData.B_ONLY_FOOD_ID}" to "424242", 404, """{"language":"nl"}""",
        ),
        Foreign(
            "DELETE", "/api/food/entries/{id}", "/api/food/entries/${CrossUserData.B_ONLY_FOOD_ID}", "/api/food/entries/424242",
            "${CrossUserData.B_ONLY_FOOD_ID}" to "424242", 404,
        ),
        // ADR 0022 F36: B's saved meal answers A like an id nobody has (404 SAVED_MEAL_NOT_FOUND), for change, delete and log alike.
        Foreign(
            "PUT", "/api/food/meals/{id}", "/api/food/meals/${CrossUserData.B_ONLY_MEAL_ID}", "/api/food/meals/424242",
            "${CrossUserData.B_ONLY_MEAL_ID}" to "424242", 404, """{"name":"A-takes-it"}""",
        ),
        Foreign(
            "DELETE", "/api/food/meals/{id}", "/api/food/meals/${CrossUserData.B_ONLY_MEAL_ID}", "/api/food/meals/424242",
            "${CrossUserData.B_ONLY_MEAL_ID}" to "424242", 404,
        ),
        Foreign(
            "POST", "/api/food/days/{date}/meals", "/api/food/days/2026-11-17/meals", "/api/food/days/2026-11-17/meals",
            "${CrossUserData.B_ONLY_MEAL_ID}" to "424242", 404, """{"mealId":${CrossUserData.B_ONLY_MEAL_ID},"slot":"SNACK","portions":1}""",
        ),
        // B's entry id in a save is stale (409 MEAL_STALE), exactly like an entry nobody has.
        Foreign(
            "POST", "/api/food/meals", "/api/food/meals", "/api/food/meals",
            "${CrossUserData.B_ONLY_FOOD_ID}" to "424242", 409, """{"name":"A-steals","entryIds":[${CrossUserData.B_ONLY_FOOD_ID}]}""",
        ),
        // ADR 0022 F35: B's fixed meal id on a day A has no such meal answers MEAL_NOT_FOUND, like the same body on a day without any meal.
        Foreign(
            "PUT", "/api/food/days/{date}/skips", "/api/food/days/${CrossUserData.YESTERDAY.minusDays(7)}/skips", "/api/food/days/2026-01-01/skips",
            "${CrossUserData.YESTERDAY.minusDays(7)}" to "2026-01-01", 404, """{"fixedMealId":"B-fixed","skipped":true}""",
        ),
        // ADR 0022 F28.3: B's own product answers A like an id nobody has (404 OWN_PRODUCT_NOT_FOUND); the body is valid, so only the id decides.
        Foreign(
            "PUT", "/api/food/own-products/{id}", "/api/food/own-products/${CrossUserData.B_ONLY_OWN_ID}", "/api/food/own-products/424242",
            "${CrossUserData.B_ONLY_OWN_ID}" to "424242", 404, """{"name":"A-takes-it","unit":"g","per100":{"kcal":100}}""",
        ),
        Foreign(
            "DELETE", "/api/food/own-products/{id}", "/api/food/own-products/${CrossUserData.B_ONLY_OWN_ID}", "/api/food/own-products/424242",
            "${CrossUserData.B_ONLY_OWN_ID}" to "424242", 404,
        ),
        // B marked this exercise for abs today, A did not: undo has nothing to remove, so it answers like A's read of abs.
        Foreign(
            "DELETE", "/api/exercises/{id}/done", "/api/exercises/${CrossUserData.STRETCH}/done?part=abs", "/api/body/suggestions/abs",
            "" to "", 200, likeMethod = "GET",
        ),
        // ADR 0031: B's device answers A like a device nobody has (404 DEVICE_NOT_FOUND), and is not pushed to.
        Foreign(
            "PATCH", "/api/notifications/devices/{id}", "/api/notifications/devices/${CrossUserData.B_ONLY_DEVICE_ID}", "/api/notifications/devices/424242",
            "${CrossUserData.B_ONLY_DEVICE_ID}" to "424242", 404, """{"enabled":false,"label":"A-takes-over"}""",
        ),
        Foreign(
            "DELETE", "/api/notifications/devices/{id}", "/api/notifications/devices/${CrossUserData.B_ONLY_DEVICE_ID}", "/api/notifications/devices/424242",
            "${CrossUserData.B_ONLY_DEVICE_ID}" to "424242", 404,
        ),
        Foreign(
            "POST", "/api/notifications/devices/{id}/test", "/api/notifications/devices/${CrossUserData.B_ONLY_DEVICE_ID}/test", "/api/notifications/devices/424242/test",
            "${CrossUserData.B_ONLY_DEVICE_ID}" to "424242", 404,
        ),
        // B's activity (with B's feel on it): A's feel answers like a workout nobody has.
        Foreign(
            "PUT", "/api/workouts/{activityId}/feel", "/api/workouts/${CrossUserData.B_ONLY_ID}/feel", "/api/workouts/424242/feel",
            "${CrossUserData.B_ONLY_ID}" to "424242", 404, """{"feel":"HARD","note":"A-feel"}""",
        ),
        Foreign(
            "DELETE", "/api/workouts/{activityId}/feel", "/api/workouts/${CrossUserData.B_ONLY_ID}/feel", "/api/workouts/424242/feel",
            "${CrossUserData.B_ONLY_ID}" to "424242", 404,
        ),
        // ADR 0033 section 9 (O2): B's manual workout answers A like one nobody has. A has a key here, so the edit is 409 for both ids (B's title never in it);
        // the 404 of an edit without a key is in ManualWorkoutEndToEndTest. B's row stays byte-identical (assertUnchanged).
        Foreign(
            "PUT", "/api/workouts/manual/{id}", "/api/workouts/manual/${CrossUserData.B_ONLY_MANUAL_ID}", "/api/workouts/manual/424242",
            "${CrossUserData.B_ONLY_MANUAL_ID}" to "424242", 409, """{"date":"2026-11-16","kind":"RUN","minutes":20,"intensity":"EASY"}""",
        ),
        Foreign(
            "DELETE", "/api/workouts/manual/{id}", "/api/workouts/manual/${CrossUserData.B_ONLY_MANUAL_ID}", "/api/workouts/manual/424242",
            "${CrossUserData.B_ONLY_MANUAL_ID}" to "424242", 404,
        ),
        // ADR 0043 C11: the estimate is pure computation with no id and no row of anyone; as A it is the same answer for B's model name (B has usage and a price).
        Foreign(
            "POST", "/api/coach/connection/estimate", "/api/coach/connection/estimate", "/api/coach/connection/estimate", "" to "", 200,
            """{"baseUrl":"https://generativelanguage.googleapis.com/v1beta/openai/","model":"gemini-3.1-flash-lite","inputUsdPerMillion":null,"outputUsdPerMillion":null}""",
        ),
        // ADR 0034 (EB6): B has consent, medication, threshold 35, Energie on and start screen Energie; A has none of it. Every Energie write of A is
        // judged on A's own rows: the same 409 or 400 as for a person with nothing, never B's consent, and B's rows stay byte-identical (assertUnchanged).
        Foreign("PUT", "/api/energy/settings", "/api/energy/settings", "/api/energy/settings", "" to "", 409, """{"heartRateMedication":false,"threshold":40}"""),
        Foreign("PUT", "/api/functions/{name}", "/api/functions/energy", "/api/functions/energy", "" to "", 409, """{"on":true}"""),
        Foreign("PUT", "/api/display", "/api/display", "/api/display", "" to "", 409, """{"largeText":false,"startScreen":"ENERGY","colourMode":"LIGHT","accent":"PULSE"}"""),
        Foreign("POST", "/api/energy/consent", "/api/energy/consent", "/api/energy/consent", "" to "", 400, """{"version":"energie-0"}"""),
        Foreign("DELETE", "/api/energy", "/api/energy", "/api/energy", "" to "", 204),
        // ADR 0034 E4 (EB6): the log and the check. A has no consent here, so B's ids answer A with the 409 of a person with nothing; the 404 and 400 for B's
        // ids (after A consents) are the mutation cases below. B's category, moment and check rows stay byte-identical (assertUnchanged).
        Foreign(
            "PUT", "/api/energy/categories/{id}", "/api/energy/categories/${CrossUserData.B_ONLY_CATEGORY_ID}", "/api/energy/categories/424242",
            "${CrossUserData.B_ONLY_CATEGORY_ID}" to "424242", 409, """{"name":"A-steal","icon":"STAR"}""",
        ),
        Foreign(
            "DELETE", "/api/energy/categories/{id}", "/api/energy/categories/${CrossUserData.B_ONLY_CATEGORY_ID}", "/api/energy/categories/424242",
            "${CrossUserData.B_ONLY_CATEGORY_ID}" to "424242", 409,
        ),
        Foreign("POST", "/api/energy/categories", "/api/energy/categories", "/api/energy/categories", "" to "", 409, """{"name":"A-new","icon":"STAR"}"""),
        Foreign(
            "PUT", "/api/energy/moments/{id}", "/api/energy/moments/${CrossUserData.B_MOMENT_ID}", "/api/energy/moments/${CrossUserData.UNKNOWN_MOMENT_ID}",
            "${CrossUserData.B_MOMENT_ID}" to "${CrossUserData.UNKNOWN_MOMENT_ID}", 409,
            """{"category":null,"ownCategory":${CrossUserData.B_ONLY_CATEGORY_ID},"at":"2026-11-17T07:00:00Z","minutes":null}""",
        ),
        Foreign(
            "DELETE", "/api/energy/moments/{id}", "/api/energy/moments/${CrossUserData.B_MOMENT_ID}", "/api/energy/moments/${CrossUserData.UNKNOWN_MOMENT_ID}",
            "${CrossUserData.B_MOMENT_ID}" to "${CrossUserData.UNKNOWN_MOMENT_ID}", 409,
        ),
        // ADR 0035 section 5.4 (EB10): the old check is retired, 410 right after the login for everyone, with or without consent; B's check stays byte-identical.
        Foreign("PUT", "/api/energy/check/{date}", "/api/energy/check/2026-11-16", "/api/energy/check/2026-11-16", "" to "", 410, """{"level":4,"overLimit":true}"""),
        Foreign("DELETE", "/api/energy/check/{date}", "/api/energy/check/2026-11-16", "/api/energy/check/2026-11-16", "" to "", 410),
        // ADR 0035 (EB6): B has answers and an over-limit answer on 2026-11-16; A has no consent here, so the same date answers A 409 and B's rows stay byte-identical.
        Foreign(
            "PUT", "/api/energy/batteries/{date}", "/api/energy/batteries/2026-11-16", "/api/energy/batteries/2026-11-16", "" to "", 409,
            """{"answers":{"BODY_STRENGTH":0,"MIND_CLEAR":0},"overLimit":false}""",
        ),
        // ADR 0035 section 12.6 (EB6, EB14): the exercise PUT names no id: B's row (MIND, number 3, offered today) is reachable by nothing A sends. A has no consent
        // here, so the same body answers 409 as for a person with nothing; the 409 EXERCISE_GONE after A consents is a mutation case below. B's row stays byte-identical.
        Foreign(
            "PUT", "/api/energy/exercise/{date}", "/api/energy/exercise/2026-11-17", "/api/energy/exercise/2026-11-17", "" to "", 409,
            """{"state":"NEVER","part":"MIND","number":3}""",
        ),
        // ADR 0034 section 20.9 (EB6): B's open question. A has no consent here, so B's id and an unknown one answer 409 alike; the 204 that changes nothing of B
        // (after A consents) is in the mutation cases below.
        Foreign(
            "PUT", "/api/energy/questions/{id}/nothing", "/api/energy/questions/${CrossUserData.B_QUESTION_ID}/nothing",
            "/api/energy/questions/${CrossUserData.UNKNOWN_MOMENT_ID}/nothing", "${CrossUserData.B_QUESTION_ID}" to "${CrossUserData.UNKNOWN_MOMENT_ID}", 409,
        ),
        Foreign(
            "DELETE", "/api/energy/questions/{id}/nothing", "/api/energy/questions/${CrossUserData.B_NOTHING_ID}/nothing",
            "/api/energy/questions/${CrossUserData.UNKNOWN_MOMENT_ID}/nothing", "${CrossUserData.B_NOTHING_ID}" to "${CrossUserData.UNKNOWN_MOMENT_ID}", 409,
        ),
    )

    /** A mutation as A, and the check that A's change landed (over the owner connection, A's rows only). */
    private class Mutation(val method: String, val pattern: String, val path: String, val body: String?, val status: Int, val landed: () -> Unit)

    private fun mutations(): List<Mutation> = listOf(
        // The planner endpoints first: the check-in and the sync below tell the coach, which may expire A's seeded proposals.
        Mutation("PUT", "/api/coach/profile", "/api/coach/profile", PROFILE, 200) {
            assertThat(rows("coach_profile", a)).singleElement().asString().contains("\"enabled\":true", "\"goal_text\":\"A-new-goal\"")
        },
        Mutation("POST", "/api/week/draft", "/api/week/draft", """{"week":"2026-W48"}""", 202) {
            coachExecutor.submit {}.get(60, TimeUnit.SECONDS)
            assertThat(rows("week_plan", a, "week_start = '2026-11-23'")).singleElement().asString().contains("\"status\":\"DRAFT\"", "\"source\":\"FALLBACK\"")
        },
        Mutation("POST", "/api/week/plans/{id}/accept", "/api/week/plans/${CrossUserData.A_DRAFT_ID}/accept", null, 200) {
            coachExecutor.submit {}.get(60, TimeUnit.SECONDS)
            assertThat(rows("week_plan", a, "id = ${CrossUserData.A_DRAFT_ID}")).singleElement().asString().contains("\"status\":\"ACCEPTED\"")
        },
        Mutation("POST", "/api/week/plans/{id}/mealie-sync", "/api/week/plans/${CrossUserData.A_DRAFT_ID}/mealie-sync", null, 202) {
            coachExecutor.submit {}.get(60, TimeUnit.SECONDS)
            assertThat(rows("week_plan", a, "id = ${CrossUserData.A_DRAFT_ID}")).singleElement().asString().contains("\"mealie_sync\":\"NONE\"")
        },
        // ADR 0051 step 2: A undoes the plan just taken, marks the message as seen and skips the week.
        Mutation("POST", "/api/week/plans/{id}/reopen", "/api/week/plans/${CrossUserData.A_DRAFT_ID}/reopen", """{"answer":"TAKEN"}""", 200) {
            coachExecutor.submit {}.get(60, TimeUnit.SECONDS)
            assertThat(rows("week_plan", a, "id = ${CrossUserData.A_DRAFT_ID}")).singleElement().asString().contains("\"status\":\"DRAFT\"", "\"accepted_at\":null")
        },
        Mutation("PUT", "/api/week/plans/{id}/looked", "/api/week/plans/${CrossUserData.A_DRAFT_ID}/looked", null, 204) {
            assertThat(rows("week_message", a, "tapped_at IS NOT NULL")).hasSize(1)
        },
        Mutation("POST", "/api/week/plans/{id}/skip", "/api/week/plans/${CrossUserData.A_DRAFT_ID}/skip", null, 204) {
            assertThat(rows("week_plan", a, "id = ${CrossUserData.A_DRAFT_ID}")).singleElement().asString().contains("\"status\":\"DISCARDED\"")
        },
        Mutation("POST", "/api/coach/proposals/{id}/accept", "/api/coach/proposals/${CrossUserData.A_PROPOSAL_ID}/accept", null, 200) {
            assertThat(rows("coach_proposal", a, "id = ${CrossUserData.A_PROPOSAL_ID}")).singleElement().asString().contains("\"status\":\"ACCEPTED\"")
            assertThat(rows("planned_workout", a, "id = ${CrossUserData.A_WORKOUT_ID}")).singleElement().asString().contains("\"intensity\":\"EASY\"")
        },
        Mutation("POST", "/api/coach/proposals/{id}/dismiss", "/api/coach/proposals/${CrossUserData.A_PROPOSAL2_ID}/dismiss", null, 204) {
            assertThat(rows("coach_proposal", a, "id = ${CrossUserData.A_PROPOSAL2_ID}")).singleElement().asString().contains("\"status\":\"DISMISSED\"")
        },
        // ADR 0021 R44: A moves their own session (its proposal was just dismissed): an OPEN USER proposal with A's user id and the date, nothing applied.
        Mutation("POST", "/api/week/workouts/{id}/move", "/api/week/workouts/${CrossUserData.A_WORKOUT2_ID}/move", """{"date":"2026-11-19"}""", 200) {
            assertThat(rows("coach_proposal", a, "workout_id = ${CrossUserData.A_WORKOUT2_ID} AND trigger_id = 'USER'")).singleElement().asString()
                .contains("\"status\":\"OPEN\"", "\"change_date\":\"2026-11-19\"")
            assertThat(rows("planned_workout", a, "id = ${CrossUserData.A_WORKOUT2_ID}")).singleElement().asString().contains("\"plan_date\":\"2026-11-18\"")
        },
        // ADR 0025: A taps their own food card: the entry lands in A's food log (source ESTIMATE) and the card is DONE.
        Mutation("POST", "/api/coach/actions/{id}/accept", "/api/coach/actions/${CrossUserData.A_ACTION_FOOD_ID}/accept", null, 200) {
            assertThat(rows("coach_action", a, "id = ${CrossUserData.A_ACTION_FOOD_ID}")).singleElement().asString().contains("\"status\":\"DONE\"")
            assertThat(rows("food_entry", a, "name = 'A-card-food'")).singleElement().asString().contains("\"source\":\"ESTIMATE\"", "\"kcal\":321", "\"portion_name\":\"plakje\"", "\"portion_count\":2")
            // ADR 0030: the card's portion teaches A's memory (the food key is the normalised name) and nobody else's: assertUnchanged covers B's rows.
            assertThat(rows("food_portion_memory", a, "food_key = 'a card food'")).singleElement().asString().contains("\"portion_name\":\"plakje\"", "\"size\":10", "\"unit\":\"g\"")
        },
        Mutation("POST", "/api/coach/actions/{id}/dismiss", "/api/coach/actions/${CrossUserData.A_ACTION_PROFILE_ID}/dismiss", null, 200) {
            assertThat(rows("coach_action", a, "id = ${CrossUserData.A_ACTION_PROFILE_ID}")).singleElement().asString().contains("\"status\":\"DISMISSED\"")
        },
        Mutation("PATCH", "/api/week/workouts/{id}", "/api/week/workouts/${CrossUserData.A_WORKOUT_ID}", """{"status":"DONE"}""", 200) {
            assertThat(rows("planned_workout", a, "id = ${CrossUserData.A_WORKOUT_ID}")).singleElement().asString().contains("\"status\":\"DONE\"", "\"status_manual\":true")
        },
        Mutation("PATCH", "/api/week/occurrences/{occurrenceId}", "/api/week/occurrences/ov:${CrossUserData.A_OVERRIDE_ID}", """{"status":"DONE"}""", 200) {
            assertThat(rows("plan_override", a, "id = ${CrossUserData.A_OVERRIDE_ID}")).singleElement().asString().contains("\"status\":\"DONE\"")
        },
        Mutation("POST", "/api/week/plans/{id}/discard", "/api/week/plans/${CrossUserData.A_PLAN_ID}/discard", null, 204) {
            assertThat(rows("week_plan", a, "id = ${CrossUserData.A_PLAN_ID}")).singleElement().asString().contains("\"status\":\"DISCARDED\"")
        },
        Mutation("PUT", "/api/checkin/today", "/api/checkin/today", """{"energy":2}""", 200) {
            assertThat(rows("morning_checkin", a, "calendar_date = '${CrossUserData.TODAY}'")).singleElement().asString().contains("\"energy\":2")
        },
        Mutation("PUT", "/api/body/today/{part}", "/api/body/today/lower-back", """{"kind":"SORE","severity":"MILD"}""", 200) {
            assertThat(rows("body_log", a, "calendar_date = '${CrossUserData.TODAY}' AND part = 'lower-back'")).singleElement().asString()
                .contains("\"kind\":\"SORE\"", "\"severity\":\"MILD\"")
        },
        Mutation("PUT", "/api/body/today/{part}/follow-up", "/api/body/today/knee-left/follow-up", """{"answer":"BETTER"}""", 200) {
            assertThat(rows("body_log", a, "calendar_date = '${CrossUserData.TODAY}' AND part = 'knee-left'")).singleElement().asString()
                .contains("\"answer\":\"BETTER\"")
        },
        Mutation("DELETE", "/api/body/today/{part}", "/api/body/today/lower-back", null, 200) {
            assertThat(rows("body_log", a, "calendar_date = '${CrossUserData.TODAY}' AND part = 'lower-back'")).isEmpty()
            assertThat(rows("body_log", a, "calendar_date = '${CrossUserData.TODAY}' AND part = 'knee-left'")).hasSize(1)
        },
        Mutation("PUT", "/api/journal/{day}/{item}", "/api/journal/today/SAUNA", null, 200) {
            assertThat(rows("journal_entry", a, "calendar_date = '${CrossUserData.TODAY}' AND item = 'SAUNA'")).hasSize(1)
        },
        Mutation("DELETE", "/api/journal/{day}/{item}", "/api/journal/today/SAUNA", null, 200) {
            assertThat(rows("journal_entry", a, "calendar_date = '${CrossUserData.TODAY}' AND item = 'SAUNA'")).isEmpty()
            assertThat(rows("journal_entry", a, "calendar_date = '${CrossUserData.YESTERDAY}' AND item = 'SAUNA'")).hasSize(1)
        },
        Mutation("PUT", "/api/journal/moments/{id}/label", "/api/journal/moments/${CrossUserData.SHARED_MOMENT}/label", """{"item":"COLD_EXPOSURE"}""", 200) {
            assertThat(rows("journal_moment", a, "moment_id = '${CrossUserData.SHARED_MOMENT}'")).singleElement().asString()
                .contains("\"status\":\"LABELLED\"", "\"item\":\"COLD_EXPOSURE\"")
        },
        Mutation("PUT", "/api/journal/moments/{id}/dismiss", "/api/journal/moments/${CrossUserData.A_ONLY_MOMENT}/dismiss", """{"reason":"OTHER"}""", 200) {
            assertThat(rows("journal_moment", a, "moment_id = '${CrossUserData.A_ONLY_MOMENT}'")).singleElement().asString()
                .contains("\"status\":\"DISMISSED\"", "\"reason\":\"OTHER\"")
        },
        Mutation("PUT", "/api/exercises/{id}/done", "/api/exercises/${CrossUserData.STRETCH}/done", """{"part":"lower-back"}""", 200) {
            assertThat(rows("exercise_done", a, "calendar_date = '${CrossUserData.TODAY}' AND exercise_id = '${CrossUserData.STRETCH}' AND part = 'lower-back'"))
                .hasSize(1)
            assertThat(rows("journal_entry", a, "calendar_date = '${CrossUserData.TODAY}' AND item = 'STRETCHING'")).singleElement().asString()
                .contains("lower-back")
        },
        Mutation("DELETE", "/api/exercises/{id}/done", "/api/exercises/${CrossUserData.STRETCH}/done?part=lower-back", null, 200) {
            assertThat(rows("exercise_done", a, "calendar_date = '${CrossUserData.TODAY}'")).isEmpty()
            assertThat(rows("exercise_done", a, "calendar_date = '${CrossUserData.YESTERDAY}'")).hasSize(1)
            assertThat(rows("journal_entry", a, "calendar_date = '${CrossUserData.TODAY}' AND item = 'STRETCHING'")).isEmpty()
        },
        Mutation("PUT", "/api/strength/exercises/{key}/settings", "/api/strength/exercises/${CrossUserData.BENCH}/settings", SETTINGS, 200) {
            assertThat(rows("strength_exercise_setting", a, "exercise_key = '${CrossUserData.BENCH}'")).singleElement().asString()
                .contains("\"rep_low\":6", "\"rep_high\":10", "\"sets\":4")
        },
        Mutation("DELETE", "/api/strength/exercises/{key}/settings", "/api/strength/exercises/${CrossUserData.BENCH}/settings", null, 200) {
            assertThat(rows("strength_exercise_setting", a)).isEmpty()
        },
        // ADR 0015 K15: A pins the shared exercise: A's own row (B's pins stay, assertUnchanged), A's exercise page says pinned for A only; unpinning removes A's row only.
        Mutation("PUT", "/api/strength/exercises/{key}/pin", "/api/strength/exercises/${CrossUserData.BENCH}/pin", null, 200) {
            assertThat(rows("strength_pin", a)).singleElement().asString().contains("\"exercise_key\":\"${CrossUserData.BENCH}\"")
            assertThat(rows("strength_pin", b)).hasSize(2)
        },
        Mutation("DELETE", "/api/strength/exercises/{key}/pin", "/api/strength/exercises/${CrossUserData.BENCH}/pin", null, 200) {
            assertThat(rows("strength_pin", a)).isEmpty()
            assertThat(rows("strength_pin", b)).hasSize(2)
        },
        Mutation("PUT", "/api/strength/advice/{id}/done", "/api/strength/advice/${CrossUserData.SHARED_ADVICE}/done", null, 200) {
            assertThat(rows("strength_advice_state", a, "advice_id = '${CrossUserData.SHARED_ADVICE}'")).singleElement().asString().contains("\"state\":\"DONE\"")
        },
        Mutation("DELETE", "/api/strength/advice/{id}", "/api/strength/advice/${CrossUserData.SHARED_ADVICE}", null, 200) {
            assertThat(rows("strength_advice_state", a)).isEmpty()
        },
        Mutation("PUT", "/api/strength/advice/{id}/dismiss", "/api/strength/advice/${CrossUserData.SHARED_ADVICE}/dismiss", null, 200) {
            assertThat(rows("strength_advice_state", a, "advice_id = '${CrossUserData.SHARED_ADVICE}'")).singleElement().asString()
                .contains("\"state\":\"DISMISSED\"")
        },
        // ADR 0049 section 3.2: A ends A's other sessions (A has none): B's session stays.
        Mutation("POST", "/api/auth/sessions/end-others", "/api/auth/sessions/end-others", null, 204) {
            assertThat(owner.queryForObject("SELECT count(*) FROM auth_session WHERE user_id = ?", Long::class.java, b)).describedAs("B's session").isEqualTo(1L)
            assertThat(owner.queryForObject("SELECT count(*) FROM auth_session WHERE user_id = ?", Long::class.java, a)).describedAs("A's own session").isEqualTo(1L)
        },
        // ADR 0049: A's own export (a ticket, nothing written) and A's own delete, which the owner guard refuses: A's account stays, B's rows are untouched.
        Mutation("POST", "/api/account/export", "/api/account/export", """{"password":"$PASSWORD","lang":"nl"}""", 200) {},
        Mutation("POST", "/api/account/delete", "/api/account/delete", """{"password":"$PASSWORD"}""", 409) {
            assertThat(owner.queryForObject("SELECT count(*) FROM app_user WHERE id = ?", Long::class.java, a)).isEqualTo(1L)
        },
        // ADR 0049 section 2.5: A's choice is A's own row (nothing is removed by the call); B's row stays 24 and 3 (assertUnchanged).
        Mutation("PUT", "/api/account/retention", "/api/account/retention", """{"history":24,"chats":3,"confirmed":true}""", 200) {
            assertThat(rows("data_retention", a)).singleElement().asString().contains("\"history_months\":24", "\"chat_months\":3")
            assertThat(rows("data_retention", b)).singleElement().asString().contains("\"history_months\":24", "\"chat_months\":3")
        },
        // ADR 0046 section 2.3: A turns routes off with the yes: A's row is false and A's points are gone; B's row (false) and B's points stay (assertUnchanged).
        Mutation("PUT", "/api/account/routes", "/api/account/routes", """{"on":false,"confirmed":true}""", 200) {
            assertThat(rows("route_settings", a)).singleElement().asString().contains("\"routes\":false")
            assertThat(rows("activity_route_point", a)).isEmpty()
            assertThat(rows("activity_route_point", b)).isNotEmpty()
            assertThat(owner.queryForObject("SELECT route_status FROM activity WHERE user_id = ? AND route_status = 'OFF' LIMIT 1", String::class.java, a)).isEqualTo("OFF")
        },
        Mutation("POST", "/api/sync", "/api/sync", null, 202) {
            awaitSyncIdle()
            // The seeded run plus this one, finished; and the fixture's steps are now A's.
            assertThat(owner.queryForList("SELECT status FROM sync_run WHERE user_id = ? ORDER BY id", String::class.java, a))
                .hasSize(2).last().isIn("SUCCEEDED", "PARTIAL")
            assertThat(owner.queryForList("SELECT steps FROM daily_summary WHERE user_id = ?", Int::class.java, a)).contains(11234)
        },
        Mutation("POST", "/api/integrations/calendar/feeds", "/api/integrations/calendar/feeds", """{"label":"A-second","url":"https://calendar.example/a-second.ics"}""", 201) {
            integrationsExecutor.submit {}.get(30, TimeUnit.SECONDS)
            assertThat(rows("calendar_feed", a)).hasSize(2).anySatisfy { assertThat(it).contains("\"label\":\"A-second\"") }
            assertThat(rows("integration_secret", a, "kind = 'CALENDAR_FEED'")).hasSize(2)
        },
        Mutation("DELETE", "/api/integrations/calendar/feeds/{id}", "/api/integrations/calendar/feeds/${CrossUserData.A_FEED_ID}", null, 204) {
            assertThat(rows("calendar_feed", a)).hasSize(1).allSatisfy { assertThat(it).doesNotContain("\"label\":\"A-calendar\"") }
            assertThat(rows("calendar_busy", a)).isEmpty()
            assertThat(rows("integration_secret", a, "kind = 'CALENDAR_FEED'")).hasSize(1)
        },
        Mutation("PUT", "/api/integrations/mealie", "/api/integrations/mealie", """{"baseUrl":"${garmin.loopbackUrl}","token":"A-new-mealie-token"}""", 200) {
            integrationsExecutor.submit {}.get(30, TimeUnit.SECONDS)
            assertThat(rows("mealie_connection", a)).singleElement().asString().contains("\"base_url\":\"${garmin.loopbackUrl}\"", "\"status\":\"OK\"", "\"recipe_count\":1")
            assertThat(rows("mealie_recipe", a)).singleElement().asString().contains("A-soup")
            assertThat(rows("integration_secret", a, "kind = 'MEALIE_TOKEN'")).hasSize(1)
        },
        Mutation("DELETE", "/api/integrations/mealie", "/api/integrations/mealie", null, 204) {
            assertThat(rows("mealie_connection", a)).isEmpty()
            assertThat(rows("mealie_recipe", a)).isEmpty()
            assertThat(rows("integration_secret", a, "kind = 'MEALIE_TOKEN'")).isEmpty()
        },
        Mutation("PUT", "/api/garmin/key", "/api/garmin/key", """{"apiKey":"$KEY_A_NEW"}""", 200) {
            assertThat(ownerKeyFile).hasContent(KEY_A_NEW)
            assertThat(owner.queryForObject("SELECT key_set_at FROM garmin_connection WHERE user_id = ?", OffsetDateTime::class.java, a)?.toInstant())
                .isEqualTo(NOW)
        },
        Mutation("DELETE", "/api/garmin/key", "/api/garmin/key", null, 204) {
            assertThat(ownerKeyFile).doesNotExist()
            assertThat(rows("garmin_connection", a)).isEmpty()
        },
        // ADR 0021 R16: A links a model of their own (checked with GET /v1/models), chats with it, and unlinks it.
        Mutation("PUT", "/api/coach/connection", "/api/coach/connection", """{"provider":"openai-compatible","baseUrl":"${garmin.loopbackUrl}/v1/","model":"A-new-model","providerName":"A-new-provider","apiKey":"A-new-model-key","structuredOutput":true,"fallbackModel":"A-new-backup","inputUsdPerMillion":0.35,"outputUsdPerMillion":2.8}""", 200) {
            assertThat(rows("coach_connection", a)).singleElement().asString().contains("\"model\":\"A-new-model\"", "\"provider_name\":\"A-new-provider\"", "\"fallback_model\":\"A-new-backup\"", "\"input_usd_per_million\":0.3500", "\"output_usd_per_million\":2.8000")
            assertThat(rows("integration_secret", a, "kind = 'COACH_KEY'")).hasSize(1).allSatisfy { assertThat(it).doesNotContain("A-new-model-key").doesNotContain("A-coach-secret") }
        },
        // ADR 0021 R34: listing models stores nothing and, with apiKey null, uses A's own stored key for the same server only.
        Mutation("POST", "/api/coach/connection/models", "/api/coach/connection/models", """{"provider":"openai-compatible","baseUrl":"${garmin.loopbackUrl}/v1/","apiKey":null}""", 200) {
            garmin.verify(
                com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor(com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo("/v1/models"))
                    .withHeader("Authorization", com.github.tomakehurst.wiremock.client.WireMock.equalTo("Bearer A-new-model-key")),
            )
            assertThat(rows("coach_connection", a)).singleElement().asString().contains("\"model\":\"A-new-model\"")
            assertThat(rows("integration_secret", a, "kind = 'COACH_KEY'")).hasSize(1)
        },
        Mutation("POST", "/api/coach/messages", "/api/coach/messages", """{"text":"A-chat-question"}""", 200) {
            assertThat(rows("coach_message", a)).hasSize(4).anySatisfy { assertThat(it).contains("A-chat-question") }.anySatisfy { assertThat(it).contains("A-chat-answer") }
        },
        // A has a conversation by now (the case above): the opening is a no-op (200, reply null), nothing stored; B untouched.
        Mutation("POST", "/api/coach/messages/open", "/api/coach/messages/open", null, 200) {
            assertThat(rows("coach_message", a)).hasSize(4)
        },
        Mutation("POST", "/api/setup/dismiss", "/api/setup/dismiss", null, 204) {
            assertThat(rows("coach_profile", a)).singleElement().asString().doesNotContain("\"setup_dismissed_at\":null")
        },
        Mutation("PUT", "/api/admin/mealie", "/api/admin/mealie", """{"defaultUrl":"http://a-default.example:9000"}""", 200) {
            assertThat(owner.queryForList("SELECT value FROM server_setting WHERE key = 'mealie.defaultUrl'", String::class.java)).containsExactly("http://a-default.example:9000")
        },
        Mutation("POST", "/api/food/entries", "/api/food/entries", """{"date":"2026-11-16","slot":"LUNCH","source":"QUICK","name":"A-new-food","amount":1,"unit":"serving","kcal":321}""", 201) {
            assertThat(rows("food_entry", a, "name = 'A-new-food'")).singleElement().asString().contains("\"kcal\":321")
        },
        // ADR 0022 F20: A copies their own SNACK of 16 Nov to 17 Nov; only A's items are the source, only A's day is written, B's rows stay as they were.
        Mutation("POST", "/api/food/days/{date}/copy", "/api/food/days/2026-11-17/copy", """{"from":"2026-11-16","slot":"SNACK"}""", 201) {
            val copied = rows("food_entry", a, "calendar_date = '2026-11-17' AND slot = 'SNACK'")
            assertThat(copied).isNotEmpty().allSatisfy { assertThat(it).contains("A-").doesNotContain("B-") }
            assertThat(copied.joinToString()).contains("A-quick-food")
        },
        Mutation("PATCH", "/api/food/entries/{id}", "/api/food/entries/${CrossUserData.A_FOOD_ID}", """{"kcal":99,"name":"A-edited-food"}""", 200) {
            assertThat(rows("food_entry", a, "id = ${CrossUserData.A_FOOD_ID}")).singleElement().asString().contains("\"kcal\":99", "A-edited-food")
        },
        // ADR 0022 F36: A saves their own entry, changes and logs their own saved meal and deletes it; only A's rows change, never B's.
        Mutation("POST", "/api/food/meals", "/api/food/meals", """{"name":"A-new-meal","entryIds":[${CrossUserData.A_FOOD_ID}]}""", 201) {
            assertThat(rows("food_saved_meal", a, "name = 'A-new-meal'")).singleElement().asString().doesNotContain("B-")
            assertThat(rows("food_saved_meal_item", a, "name = 'A-edited-food'")).singleElement().asString().doesNotContain("B-")
        },
        Mutation("PUT", "/api/food/meals/{id}", "/api/food/meals/${CrossUserData.A_MEAL_ID}", """{"name":"A-renamed-meal","items":[{"id":${CrossUserData.A_MEAL_ID + 1}}]}""", 200) {
            assertThat(rows("food_saved_meal", a, "id = ${CrossUserData.A_MEAL_ID}")).singleElement().asString().contains("A-renamed-meal")
        },
        Mutation("POST", "/api/food/days/{date}/meals", "/api/food/days/2026-11-18/meals", """{"mealId":${CrossUserData.A_MEAL_ID},"slot":"SNACK","portions":2}""", 201) {
            assertThat(rows("food_entry", a, "calendar_date = '2026-11-18' AND name = 'A-saved-meal-item'")).singleElement().asString().contains("\"kcal\":600")
        },
        Mutation("DELETE", "/api/food/meals/{id}", "/api/food/meals/${CrossUserData.A_MEAL_ID}", null, 204) {
            assertThat(rows("food_saved_meal", a, "id = ${CrossUserData.A_MEAL_ID}")).isEmpty()
            assertThat(rows("food_saved_meal_item", a, "meal_id = ${CrossUserData.A_MEAL_ID}")).isEmpty()
        },
        Mutation("PUT", "/api/food/days/{date}", "/api/food/days/${CrossUserData.YESTERDAY}", """{"incomplete":true}""", 204) {
            assertThat(rows("food_day", a, "calendar_date = '${CrossUserData.YESTERDAY}'")).singleElement().asString().contains("\"incomplete\":true")
        },
        // ADR 0022 F38: A says a day is complete; B's row (YESTERDAY, incomplete) and every other user's day stay as they were.
        Mutation("PUT", "/api/food/days/{date}", "/api/food/days/2026-11-18", """{"complete":true}""", 204) {
            assertThat(rows("food_day", a, "calendar_date = '2026-11-18'")).singleElement().asString().contains("\"complete\":true", "\"incomplete\":false")
        },
        // ADR 0022 F35: A skips their own fixed meal of YESTERDAY; one row for A, and B's skip row (another date) is untouched.
        Mutation("PUT", "/api/food/days/{date}/skips", "/api/food/days/${CrossUserData.YESTERDAY}/skips", """{"fixedMealId":"A-fixed","skipped":true}""", 204) {
            assertThat(rows("food_meal_skip", a, "calendar_date = '${CrossUserData.YESTERDAY}'")).singleElement().asString().contains("\"fixed_meal_id\":\"A-fixed\"")
        },
        Mutation("DELETE", "/api/food/entries/{id}", "/api/food/entries/${CrossUserData.A_FOOD_ID}", null, 204) {
            assertThat(rows("food_entry", a, "id = ${CrossUserData.A_FOOD_ID}")).isEmpty()
        },
        // ADR 0022 F28.3: A's own products only; B has a product with the same shape, and a different barcode.
        Mutation(
            "POST", "/api/food/own-products", "/api/food/own-products",
            """{"name":"A-new-own","brand":"A-new-brand","barcode":"6000000000042","unit":"ml","per100":{"kcal":50,"proteinG":1,"carbsG":10,"fatG":0.5}}""", 201,
        ) {
            assertThat(rows("food_own_product", a, "name = 'A-new-own'")).singleElement().asString().contains("\"barcode\":\"6000000000042\"", "\"unit\":\"ml\"")
        },
        Mutation(
            "PUT", "/api/food/own-products/{id}", "/api/food/own-products/${CrossUserData.A_OWN_ID}",
            """{"name":"A-edited-own","unit":"g","per100":{"kcal":410,"proteinG":10,"carbsG":60,"fatG":15}}""", 200,
        ) {
            assertThat(rows("food_own_product", a, "id = ${CrossUserData.A_OWN_ID}")).singleElement().asString().contains("A-edited-own", "\"barcode\":null")
            // The entry made from it keeps its copy (F28.4).
            assertThat(rows("food_entry", a, "source = 'OWN' AND calendar_date = '2026-11-16'")).singleElement().asString().contains("\"kcal\":200", "\"name\":\"A-own-product\"")
        },
        Mutation("DELETE", "/api/food/own-products/{id}", "/api/food/own-products/${CrossUserData.A_OWN_ID}", null, 204) {
            assertThat(rows("food_own_product", a, "id = ${CrossUserData.A_OWN_ID}")).isEmpty()
            // Both the entry of 16 Nov and its copy of 17 Nov (an earlier case) lose the link and keep the snapshot.
            assertThat(rows("food_entry", a, "source = 'OWN'")).hasSize(2).allSatisfy { assertThat(it).contains("\"own_product_id\":null", "A-brand") }
        },
        Mutation("DELETE", "/api/coach/connection", "/api/coach/connection", null, 204) {
            assertThat(rows("coach_connection", a)).isEmpty()
            assertThat(rows("integration_secret", a, "kind = 'COACH_KEY'")).isEmpty()
        },
        // ADR 0023: B already has a DEVICE source with this install id; A's PUT creates A's own and leaves B's row and intervals alone.
        Mutation(
            "PUT", "/api/integrations/calendar/devices/{installId}", "/api/integrations/calendar/devices/${CrossUserData.SHARED_INSTALL_ID}",
            """{"label":"A-phone","from":"2026-11-16","to":"2026-11-30","intervals":[{"start":"2026-11-20T09:00:00Z","end":"2026-11-20T10:00:00Z"}]}""", 200,
        ) {
            assertThat(rows("calendar_feed", a, "kind = 'DEVICE'")).singleElement().asString().contains("\"label\":\"A-phone\"", CrossUserData.SHARED_INSTALL_ID, "\"secret_ref\":null")
            assertThat(rows("calendar_busy", a, "starts_at = '2026-11-20T09:00:00Z'")).hasSize(1)
            assertThat(owner.queryForObject("SELECT count(*) FROM calendar_feed WHERE install_id = CAST(? AS uuid)", Long::class.java, CrossUserData.SHARED_INSTALL_ID)).isEqualTo(2L)
        },
        // R1: B's removed install id does not block A.
        Mutation(
            "PUT", "/api/integrations/calendar/devices/{installId}", "/api/integrations/calendar/devices/${CrossUserData.B_REMOVED_INSTALL_ID}",
            """{"label":"A-tablet","from":"2026-11-16","to":"2026-11-30","intervals":[]}""", 200,
        ) {
            assertThat(rows("calendar_feed", a, "kind = 'DEVICE'")).hasSize(2).anySatisfy { assertThat(it).contains("\"label\":\"A-tablet\"") }
            assertThat(rows("calendar_device_removed", a)).isEmpty()
        },
        // ADR 0026 section 5: A edits, deletes and closes A's own workouts and focus; B's rows (and B's planned workout link) do not move.
        Mutation("PATCH", "/api/workouts/templates/{id}", "/api/workouts/templates/${CrossUserData.A_TEMPLATE_ID}", """{"name":"A-renamed","minutes":35}""", 200) {
            assertThat(rows("workout_template", a, "id = ${CrossUserData.A_TEMPLATE_ID}")).singleElement().asString().contains("\"name\":\"A-renamed\"", "\"minutes\":35")
        },
        Mutation("DELETE", "/api/workouts/templates/{id}", "/api/workouts/templates/${CrossUserData.A_TEMPLATE2_ID}", null, 204) {
            assertThat(rows("workout_template", a, "id = ${CrossUserData.A_TEMPLATE2_ID}")).isEmpty()
            assertThat(rows("planned_workout", a, "id = ${CrossUserData.A_WORKOUT2_ID}")).singleElement().asString().contains("\"workout_id\":null")
        },
        Mutation("POST", "/api/coach/focus/{id}/close", "/api/coach/focus/${CrossUserData.A_FOCUS_ID}/close", """{"outcome":"A-done"}""", 200) {
            assertThat(rows("coach_focus", a, "id = ${CrossUserData.A_FOCUS_ID}")).singleElement().asString().contains("\"status\":\"CLOSED\"", "\"outcome\":\"A-done\"")
        },
        // ADR 0031: A's settings, pause, devices and feel; B has a row in every notification table, on the same endpoint and activity id.
        Mutation("PUT", "/api/notifications/settings", "/api/notifications/settings", NOTIFY_SETTINGS, 200) {
            assertThat(rows("notification_settings", a)).singleElement().asString().contains("\"daily_cap\":3", "\"weigh_cadence\":\"BIWEEKLY\"", "\"language\":\"en\"")
        },
        // ADR 0035 section 11: the day-check yes writes A's own column only; B's settings row (and its NULL) stays as it was.
        Mutation("PUT", "/api/notifications/day-check", "/api/notifications/day-check", """{"on":true}""", 200) {
            assertThat(owner.queryForObject("SELECT type_day_check FROM notification_settings WHERE user_id = ?", Boolean::class.java, a)).isTrue()
            assertThat(owner.queryForList("SELECT type_day_check FROM notification_settings WHERE user_id = ?", Boolean::class.javaObjectType, b)).singleElement().isNull()
        },
        Mutation("POST", "/api/notifications/pause", "/api/notifications/pause", """{"until":"7d"}""", 200) {
            val pausedUntil = owner.queryForObject("SELECT paused_until FROM notification_settings WHERE user_id = ?", OffsetDateTime::class.java, a)?.toInstant()
            assertThat(pausedUntil).isEqualTo(NOW.plus(java.time.Duration.ofDays(7)))
        },
        Mutation(
            "POST", "/api/notifications/devices", "/api/notifications/devices",
            """{"endpoint":"${CrossUserData.SHARED_ENDPOINT}","keys":{"p256dh":"${CrossUserData.BROWSER_KEY}","auth":"${CrossUserData.BROWSER_AUTH}"},"label":"A-laptop","language":"en"}""", 200,
        ) {
            // The same endpoint again is A's own device updated (idempotent), never B's row on that endpoint.
            assertThat(rows("push_subscription", a)).singleElement().asString()
                .contains("\"id\":${CrossUserData.A_DEVICE_ID}", "\"label\":\"A-laptop\"", "\"origin\":\"$ALLOWED_ORIGIN\"")
        },
        Mutation("PATCH", "/api/notifications/devices/{id}", "/api/notifications/devices/${CrossUserData.A_DEVICE_ID}", """{"enabled":false,"label":"A-renamed-phone"}""", 200) {
            assertThat(rows("push_subscription", a, "id = ${CrossUserData.A_DEVICE_ID}")).singleElement().asString().contains("\"enabled\":false", "A-renamed-phone")
        },
        Mutation("POST", "/api/notifications/devices/{id}/test", "/api/notifications/devices/${CrossUserData.A_DEVICE_ID}/test", null, 200) {
            assertThat(rows("push_subscription", a, "id = ${CrossUserData.A_DEVICE_ID}")).singleElement().asString().doesNotContain("\"last_failure_at\":null")
        },
        Mutation("DELETE", "/api/notifications/devices/{id}", "/api/notifications/devices/${CrossUserData.A_DEVICE_ID}", null, 204) {
            assertThat(rows("push_subscription", a, "id = ${CrossUserData.A_DEVICE_ID}")).isEmpty()
        },
        Mutation("PUT", "/api/workouts/{activityId}/feel", "/api/workouts/${CrossUserData.SHARED_ID}/feel", """{"feel":"GOOD","note":"A-feel-note"}""", 200) {
            assertThat(rows("activity_feel", a)).singleElement().asString().contains("\"feel\":\"GOOD\"", "A-feel-note")
        },
        Mutation("DELETE", "/api/workouts/{activityId}/feel", "/api/workouts/${CrossUserData.SHARED_ID}/feel", null, 204) {
            assertThat(rows("activity_feel", a)).isEmpty()
        },
        // ADR 0032: B is at the daily limit (5 rows today); A's first feedback still goes out (204), becomes A's one row, and B's rows stay byte-identical.
        Mutation("POST", "/api/feedback", "/api/feedback", """{"text":"A-feedback-text","page":"today","appVersion":"0.1.0 (1)"}""", 204) {
            assertThat(rows("feedback", a)).singleElement().asString().contains("\"issue_number\":42", "\"screenshot\":null").doesNotContain("A-feedback-text")
            assertThat(rows("feedback", b)).hasSize(5)
        },
        // ADR 0033 section 9: A moves A's own step, then ends A's flow; B stays mid-flow at FUNCTIONS with its own answer.
        Mutation("PUT", "/api/onboarding", "/api/onboarding", """{"step":"GARMIN"}""", 200) {
            assertThat(rows("user_onboarding", a)).singleElement().asString().contains("\"step\":\"GARMIN\"", "\"completed_at\":null")
        },
        Mutation("PUT", "/api/functions/{name}", "/api/functions/food", """{"on":false}""", 200) {
            assertThat(rows("user_functions", a)).singleElement().asString().contains("\"food_on\":false", "\"food_chosen\":true", "\"weight_chosen\":false")
        },
        Mutation("PUT", "/api/functions/{name}", "/api/functions/week", """{"on":false}""", 200) {
            assertThat(rows("user_functions", a)).singleElement().asString().contains("\"week_on\":false", "\"week_chosen\":true", "\"weight_chosen\":false")
        },
        Mutation("PUT", "/api/functions/{name}", "/api/functions/weight", """{"on":true}""", 200) {
            assertThat(rows("user_functions", a)).singleElement().asString()
                .contains("\"week_on\":false", "\"food_on\":false", "\"weight_on\":true", "\"weight_chosen\":true", "\"food_chosen\":true")
            assertThat(rows("user_functions", b)).singleElement().asString().contains("\"week_on\":true", "\"food_on\":false", "\"weight_on\":false", "\"week_chosen\":false")
        },
        // A's key was deleted by the key mutation above, so A can answer "Heb je een Garmin?" (the 409 with a key is in FunctionsEndToEndTest); B's answer stays.
        Mutation("PUT", "/api/functions/garmin", "/api/functions/garmin", """{"answer":"YES"}""", 200) {
            assertThat(rows("user_onboarding", a)).singleElement().asString().contains("\"garmin_answer\":\"YES\"", "\"step\":\"GARMIN\"")
        },
        // ADR 0033 section 5.3: A's key is gone (above), so A may enter a weight; 12 Nov has no Garmin weigh-in. B's manual weigh-in of 16 Nov stays.
        Mutation("PUT", "/api/weight/manual/{date}", "/api/weight/manual/2026-11-12", """{"kg":82.5}""", 200) {
            assertThat(rows("manual_weigh_in", a)).singleElement().asString().contains("\"calendar_date\":\"2026-11-12\"", "\"weight_kg\":82.5")
            assertThat(rows("weight_entry", a, "calendar_date = '2026-11-12'")).describedAs("never written into weight_entry").isEmpty()
        },
        // The same date as B's own manual entry: A has none on that date, so nothing of A's is removed and B's row is untouched (checked by the loop).
        Mutation("DELETE", "/api/weight/manual/{date}", "/api/weight/manual/${CrossUserData.YESTERDAY}", null, 204) {
            assertThat(rows("manual_weigh_in", a)).singleElement().asString().contains("\"calendar_date\":\"2026-11-12\"")
            assertThat(rows("manual_weigh_in", b)).singleElement().asString().contains("\"weight_kg\":81.4")
        },
        Mutation("POST", "/api/onboarding/finish", "/api/onboarding/finish", """{"via":"DONE"}""", 200) {
            assertThat(rows("user_onboarding", a)).singleElement().asString().contains("\"step\":\"COACH\"", "\"completed_via\":\"DONE\"")
            assertThat(rows("user_onboarding", b)).singleElement().asString().contains("\"step\":\"FUNCTIONS\"", "\"completed_at\":null", "\"garmin_answer\":\"NO\"")
        },
        // ADR 0051 section 6.1 (after A's setup is done: a report changes nothing before that): A reports the question of Friday 13 Nov (never answered), then answers no; B keeps its yes and its Friday.
        Mutation("PUT", "/api/functions/planning/asked", "/api/functions/planning/asked", """{"friday":"2026-11-13"}""", 200) {
            assertThat(rows("user_functions", a)).singleElement().asString().contains("\"planning_asked_on\":\"2026-11-13\"", "\"planning_chosen_at\":null")
            assertThat(rows("user_functions", b)).singleElement().asString().contains("\"planning_on\":true", "\"planning_asked_on\":\"2026-11-06\"")
        },
        Mutation("PUT", "/api/functions/planning", "/api/functions/planning", """{"on":false}""", 200) {
            assertThat(rows("user_functions", a)).singleElement().asString().contains("\"planning_on\":false", "\"planning_asked_on\":\"2026-11-13\"")
                .doesNotContain("\"planning_chosen_at\":null")
            assertThat(rows("user_functions", b)).singleElement().asString().contains("\"planning_on\":true", "\"planning_asked_on\":\"2026-11-06\"")
        },
        // ADR 0033 section 9: A stores and removes A's own body data; B's row (178, 1988, UNSAID, SITTING) stays byte-identical.
        Mutation("PUT", "/api/food/body", "/api/food/body", """{"heightCm":191,"birthYear":1970,"sex":"MALE","activity":"HEAVY"}""", 200) {
            assertThat(rows("body_profile", a)).singleElement().asString().contains("\"height_cm\":191", "\"birth_year\":1970", "\"sex\":\"MALE\"", "\"activity\":\"HEAVY\"")
        },
        Mutation("DELETE", "/api/food/body", "/api/food/body", null, 204) {
            assertThat(rows("body_profile", a)).isEmpty()
            assertThat(rows("body_profile", b)).singleElement().asString().contains("\"height_cm\":178", "\"birth_year\":1988")
        },
        // ADR 0033 sections 5.5 and 9 (O2): A's key is gone by now (PENDING), so A may enter, edit and delete A's own workouts; B's row (and its title) never changes.
        Mutation("POST", "/api/workouts/manual", "/api/workouts/manual", """{"date":"2026-11-16","kind":"SWIM","title":"A-new-manual","minutes":30,"intensity":"EASY","distanceKm":1.5}""", 201) {
            assertThat(rows("manual_workout", a)).hasSize(2)
            assertThat(rows("manual_workout", a, "title = 'A-new-manual'")).singleElement().asString().contains("\"kind\":\"SWIM\"", "\"plan_item\":null")
        },
        Mutation("PUT", "/api/workouts/manual/{id}", "/api/workouts/manual/${CrossUserData.A_MANUAL_ID}", """{"date":"2026-11-16","kind":"RUN","title":"A-edited","minutes":50,"intensity":"HARD","distanceKm":8}""", 200) {
            assertThat(rows("manual_workout", a, "id = ${CrossUserData.A_MANUAL_ID}")).singleElement().asString().contains("\"title\":\"A-edited\"", "\"minutes\":50")
        },
        Mutation("DELETE", "/api/workouts/manual/{id}", "/api/workouts/manual/${CrossUserData.A_MANUAL_ID}", null, 204) {
            assertThat(rows("manual_workout", a, "id = ${CrossUserData.A_MANUAL_ID}")).isEmpty()
            assertThat(rows("manual_workout", a)).hasSize(1)
        },
        // ADR 0034 (E2): A consents, sets A's own medication answer and threshold, switches Energie on, opens on Energie, then wipes. B's rows (consent,
        // medication true, threshold 35, Energie on, start screen Energie, large text) are checked byte for byte after each step by the loop.
        Mutation("POST", "/api/energy/consent", "/api/energy/consent", """{"version":"energie-2"}""", 200) {
            assertThat(rows("energy_settings", a)).singleElement().asString().contains("\"consent_version\":\"energie-2\"", "\"heart_rate_medication\":null", "\"threshold\":25")
        },
        Mutation("PUT", "/api/energy/settings", "/api/energy/settings", """{"heartRateMedication":false,"threshold":45}""", 200) {
            assertThat(rows("energy_settings", a)).singleElement().asString().contains("\"heart_rate_medication\":false", "\"threshold\":45", "\"consent_version\":\"energie-2\"")
        },
        // ADR 0034 E4 (EB6): A has the current consent now. A's own category 9601 and moment are seeded; B's category 9602, moment (B_MOMENT_ID) and check are
        // "B-secret-cat", 90 minutes and level 5. B's ids answer A 404 (category) or 400 (a moment on it) exactly like unknown ids; the same moment id is a
        // new row of A's own, never B's.
        Mutation("POST", "/api/energy/categories", "/api/energy/categories", """{"name":"A-new","icon":"STAR"}""", 201) {
            assertThat(rows("energy_category", a)).hasSize(2)
            assertThat(rows("energy_category", a, "name = 'A-new'")).singleElement().asString().contains("\"icon\":\"STAR\"", "\"archived_at\":null")
        },
        Mutation("PUT", "/api/energy/categories/{id}", "/api/energy/categories/${CrossUserData.A_CATEGORY_ID}", """{"name":"A-walked","icon":"HOUSE"}""", 200) {
            assertThat(rows("energy_category", a, "id = ${CrossUserData.A_CATEGORY_ID}")).singleElement().asString().contains("\"name\":\"A-walked\"", "\"icon\":\"HOUSE\"")
        },
        Mutation("PUT", "/api/energy/categories/{id}", "/api/energy/categories/${CrossUserData.B_ONLY_CATEGORY_ID}", """{"name":"A-steal","icon":"STAR"}""", 404) {
            assertThat(rows("energy_category", a, "name = 'A-steal'")).isEmpty()
        },
        Mutation("DELETE", "/api/energy/categories/{id}", "/api/energy/categories/${CrossUserData.B_ONLY_CATEGORY_ID}", null, 404) {
            assertThat(rows("energy_category", a)).hasSize(2)
        },
        Mutation(
            "PUT", "/api/energy/moments/{id}", "/api/energy/moments/${CrossUserData.A_MOMENT_ID}",
            """{"category":null,"ownCategory":${CrossUserData.A_CATEGORY_ID},"at":"2026-11-17T07:00:00Z","minutes":35}""", 200,
        ) {
            assertThat(rows("energy_moment", a, "id = '${CrossUserData.A_MOMENT_ID}'")).singleElement().asString().contains("\"minutes\":35", "\"own_category\":${CrossUserData.A_CATEGORY_ID}")
        },
        Mutation(
            "PUT", "/api/energy/moments/{id}", "/api/energy/moments/${CrossUserData.A_MOMENT_ID}",
            """{"category":null,"ownCategory":${CrossUserData.B_ONLY_CATEGORY_ID},"at":"2026-11-17T07:00:00Z","minutes":35}""", 400,
        ) {
            assertThat(rows("energy_moment", a, "id = '${CrossUserData.A_MOMENT_ID}'")).singleElement().asString().contains("\"own_category\":${CrossUserData.A_CATEGORY_ID}")
        },
        Mutation("PUT", "/api/energy/moments/{id}", "/api/energy/moments/${CrossUserData.B_MOMENT_ID}", """{"category":"REST","ownCategory":null,"at":"2026-11-17T07:10:00Z","minutes":null}""", 200) {
            assertThat(rows("energy_moment", a, "id = '${CrossUserData.B_MOMENT_ID}'")).singleElement().asString().contains("\"category\":\"REST\"", "\"minutes\":null")
        },
        Mutation("DELETE", "/api/energy/moments/{id}", "/api/energy/moments/${CrossUserData.B_MOMENT_ID}", null, 204) {
            assertThat(rows("energy_moment", a, "id = '${CrossUserData.B_MOMENT_ID}'")).describedAs("A's own row of that id").isEmpty()
            assertThat(rows("energy_moment", a)).hasSize(1)
        },
        // ADR 0034 section 20 (EB6): A's own question goes to NOTHING and back; B's ids answer 204 as unknown ones and B's questions (one open, one put aside, one
        // answered) stay byte-identical (the loop), also when a moment of A names one and is undone.
        Mutation("PUT", "/api/energy/questions/{id}/nothing", "/api/energy/questions/${CrossUserData.A_QUESTION_ID}/nothing", null, 204) {
            assertThat(rows("energy_question", a)).singleElement().asString().contains("\"status\":\"NOTHING\"").doesNotContain("\"nothing_at\":null")
        },
        Mutation("DELETE", "/api/energy/questions/{id}/nothing", "/api/energy/questions/${CrossUserData.A_QUESTION_ID}/nothing", null, 204) {
            assertThat(rows("energy_question", a)).singleElement().asString().contains("\"status\":\"OPEN\"", "\"nothing_at\":null")
        },
        Mutation("PUT", "/api/energy/questions/{id}/nothing", "/api/energy/questions/${CrossUserData.B_QUESTION_ID}/nothing", null, 204) {
            assertThat(rows("energy_question", a)).singleElement().asString().contains("\"status\":\"OPEN\"")
        },
        Mutation("DELETE", "/api/energy/questions/{id}/nothing", "/api/energy/questions/${CrossUserData.B_NOTHING_ID}/nothing", null, 204) {
            assertThat(rows("energy_question", a)).singleElement().asString().contains("\"status\":\"OPEN\"")
        },
        Mutation(
            "PUT", "/api/energy/moments/{id}", "/api/energy/moments/${CrossUserData.UNKNOWN_MOMENT_ID}",
            """{"category":"REST","ownCategory":null,"at":"2026-11-16T15:10:00Z","minutes":50,"question":"${CrossUserData.B_QUESTION_ID}"}""", 200,
        ) {
            assertThat(rows("energy_moment", a, "id = '${CrossUserData.UNKNOWN_MOMENT_ID}'")).singleElement().asString().contains("\"question\":\"${CrossUserData.B_QUESTION_ID}\"")
        },
        Mutation("DELETE", "/api/energy/moments/{id}", "/api/energy/moments/${CrossUserData.UNKNOWN_MOMENT_ID}?undo=true", null, 204) {
            assertThat(rows("energy_moment", a)).hasSize(1)
            assertThat(rows("energy_question", a)).singleElement().asString().contains("\"status\":\"OPEN\"")
        },
        // ADR 0035 (EB10): the old check is 410 and changes nothing; A's seeded check (level 2) stays as it was.
        Mutation("PUT", "/api/energy/check/{date}", "/api/energy/check/2026-11-16", """{"level":4,"overLimit":true}""", 410) {
            assertThat(rows("fatigue_check", a, "calendar_date = '2026-11-16'")).singleElement().asString().contains("\"level\":2", "\"over_limit\":null")
        },
        Mutation("DELETE", "/api/energy/check/{date}", "/api/energy/check/2026-11-16", null, 410) {
            assertThat(rows("fatigue_check", a, "calendar_date = '2026-11-16'")).singleElement().asString().contains("\"level\":2")
        },
        // ADR 0035 (EB6): A's answers on the SAME date as B's (2026-11-16); A's own seeded row changes, B's stays byte-identical (the loop).
        Mutation("PUT", "/api/energy/batteries/{date}", "/api/energy/batteries/2026-11-16", """{"answers":{"BODY_STRENGTH":4,"MIND_CLEAR":1},"overLimit":true}""", 200) {
            assertThat(rows("energy_battery_day", a, "calendar_date = '2026-11-16'")).singleElement().asString().contains("\"over_limit\":true")
            assertThat(rows("energy_battery_answer", a, "calendar_date = '2026-11-16'")).hasSize(2).anyMatch { it.contains("\"item\":\"BODY_STRENGTH\"") && it.contains("\"answer\":4") }
        },
        Mutation("PUT", "/api/energy/batteries/{date}", "/api/energy/batteries/2026-11-16", """{"answers":{"MIND_CLEAR":null},"overLimit":null}""", 200) {
            assertThat(rows("energy_battery_answer", a, "calendar_date = '2026-11-16'")).singleElement().asString().contains("\"item\":\"BODY_STRENGTH\"")
            assertThat(rows("energy_battery_day", a, "calendar_date = '2026-11-16'")).singleElement().asString().contains("\"over_limit\":null")
        },
        Mutation("PUT", "/api/energy/batteries/{date}", "/api/energy/batteries/2026-11-16", """{"answers":{"BODY_STRENGTH":"x"}}""", 400) {
            assertThat(rows("energy_battery_answer", a, "calendar_date = '2026-11-16'")).singleElement().asString().contains("\"answer\":4")
        },
        // ADR 0035 section 12.6 and 12.7 (EB6): A's own row says nothing is served today (opened yesterday), so the very body that B's row would accept is 409
        // EXERCISE_GONE for A and neither row changes; A's switch is A's own column, B's stays on (the loop).
        Mutation("PUT", "/api/energy/exercise/{date}", "/api/energy/exercise/2026-11-17", """{"state":"NEVER","part":"MIND","number":3}""", 409) {
            assertThat(rows("energy_exercise", a)).singleElement().asString().contains("\"state\":\"OPENED\"", "\"part\":\"BODY\"", "\"number\":2")
        },
        Mutation("PUT", "/api/energy/exercise/{date}", "/api/energy/exercise/2026-11-17", """{"state":"NEVER","part":"MIND","number":"3"}""", 400) {
            assertThat(rows("energy_exercise", a)).singleElement().asString().contains("\"state\":\"OPENED\"")
        },
        Mutation("PUT", "/api/energy/settings", "/api/energy/settings", """{"exercises":false}""", 200) {
            assertThat(rows("energy_settings", a)).singleElement().asString().contains("\"exercises\":false")
        },
        // A's category is used by A's moment: deleting it archives it.
        Mutation("DELETE", "/api/energy/categories/{id}", "/api/energy/categories/${CrossUserData.A_CATEGORY_ID}", null, 204) {
            assertThat(rows("energy_category", a, "id = ${CrossUserData.A_CATEGORY_ID}")).singleElement().asString().doesNotContain("\"archived_at\":null")
        },
        Mutation("PUT", "/api/functions/{name}", "/api/functions/energy", """{"on":true}""", 200) {
            assertThat(rows("user_functions", a)).singleElement().asString().contains("\"energy_on\":true", "\"energy_chosen\":true")
        },
        Mutation("PUT", "/api/display", "/api/display", """{"largeText":true,"startScreen":"ENERGY","colourMode":"LIGHT","accent":"PULSE"}""", 200) {
            assertThat(rows("user_display", a)).singleElement().asString()
                .contains("\"large_text\":true", "\"start_screen\":\"ENERGY\"", "\"colour_mode\":\"LIGHT\"", "\"accent\":\"PULSE\"")
        },
        Mutation("DELETE", "/api/energy", "/api/energy", null, 204) {
            assertThat(rows("energy_settings", a)).isEmpty()
            assertThat(rows("user_functions", a)).singleElement().asString().contains("\"energy_on\":false", "\"energy_chosen\":true")
            assertThat(rows("user_display", a)).singleElement().asString()
                .contains("\"large_text\":true", "\"start_screen\":\"TODAY\"", "\"colour_mode\":\"LIGHT\"", "\"accent\":\"PULSE\"")
        },
    )

    // ------------------------------------------------------------------------------------------------- the tests

    @Test
    fun `every read of A answers byte for byte as when A was the only user, also after B read everything first`() {
        val alone = reads.associate { it.path to answer(call("GET", it.path, cookieA)) }
        alone.forEach { (path, answer) -> assertThat(answer).describedAs("GET $path as A, alone").startsWith("200 ") }
        // The baseline shows A's own data (so the comparison is not between two empty answers).
        assertThat(alone.getValue("/api/days")).contains("1111").contains("1112")
        assertThat(alone.getValue("/api/activities")).contains("A-run").contains("A-walk")
        assertThat(alone.getValue("/api/strength")).contains(CrossUserData.SHARED_ADVICE).contains("\"pinned\":false").doesNotContain("\"pinned\":true")
        assertThat(alone.getValue("/api/journal")).contains(CrossUserData.SHARED_MOMENT).contains(CrossUserData.A_ONLY_MOMENT)
        assertThat(alone.getValue("/api/garmin/connection")).contains("\"state\":\"CONNECTED\"")
        // ADR 0033: A never started the flow and never answered; A has a key, so the mode is CONNECTED with the live (unfixed) defaults. B's answer "Nee" is not A's.
        assertThat(alone.getValue("/api/onboarding")).contains("\"show\":true", "\"step\":\"WELCOME\"")
        assertThat(alone.getValue("/api/functions")).contains("\"garmin\":\"CONNECTED\"", "\"garminAnswer\":null", "\"fixed\":false")
        // ADR 0033 section 4 and 9: A's first-sync progress (one day of sleep in A's window, no stream has reached the plan) and A hides no notification type.
        // E18: A's key was set on 2026-11-01, more than 24 hours ago, so the first sync is no longer active.
        assertThat(alone.getValue("/api/sync/status"))
            .contains("\"backfill\":{\"daysPlanned\":3,\"daysIn\":0,\"daysWithData\":1,\"normalNeeds\":14,\"complete\":false,\"active\":false}")
        // ADR 0033 section 5.5 (O2): A's own manual workout, never B's.
        assertThat(alone.getValue("/api/workouts/manual")).contains("A-manual-title", "\"distanceKm\":4.5").doesNotContain("B-secret-title")
        assertThat(alone.getValue("/api/notifications/settings")).contains("\"hidden\":[\"energyLow\",\"dayCheck\"]")
        assertThat(alone.getValue("/api/weight")).contains("\"latestKg\":84.0", "\"goalKg\":79.0", "\"goalSource\":\"PROFILE\"")
        assertThat(alone.getValue("/api/integrations")).contains("A-calendar", "A-mealie.example", "\"secretsReady\":true").doesNotContain("B-calendar")
        assertThat(alone.getValue("/api/week?week=2026-W47")).contains("A-plan-run", "A-soup", "\"view\":\"ACCEPTED\"").doesNotContain("B-plan")
        assertThat(alone.getValue("/api/week?week=2026-W49")).contains("\"view\":\"DRAFT\"")
        assertThat(alone.getValue("/api/coach/profile")).contains("\"goalText\":\"A-goal\"")
        assertThat(alone.getValue("/api/coach/connection")).contains("A-model", "A-provider", "\"apiKeySet\":true").doesNotContain("B-model").doesNotContain("A-coach")
        assertThat(alone.getValue("/api/coach/messages")).contains("A-question", "A-answer").doesNotContain("B-question")
        assertThat(alone.getValue("/api/workouts/templates")).contains("A-template", "A-step", "A-focus-topic").doesNotContain("B-template")
        assertThat(alone.getValue("/api/coach/focus")).contains("A-focus-topic", "A-focus-conclusion").doesNotContain("B-focus")
        assertThat(alone.getValue("/api/food?date=${CrossUserData.YESTERDAY}")).contains("A-quick-food", "A-garmin-food", "\"incomplete\":false").doesNotContain("B-quick-food")
        assertThat(alone.getValue("/api/food?date=2026-11-17")).contains("A-soup").doesNotContain("B-soup")
        // ADR 0022 F15: A's fixed meal is merged into the day (logged, through the entry's fixedMealId) and into the week, B's never.
        assertThat(alone.getValue("/api/food?date=${CrossUserData.YESTERDAY}")).contains("\"fixedMealId\":\"A-fixed\"", "A-fixed-meal").doesNotContain("B-fixed")
        assertThat(alone.getValue("/api/week?week=2026-W47")).contains("\"fixedMealId\":\"A-fixed\"").doesNotContain("B-fixed")
        assertThat(alone.getValue("/api/coach/profile")).contains("A-fixed-meal", "A-fixed-item").doesNotContain("B-fixed")
        // ADR 0022 F25 / ADR 0031 A8.4: A's own weigh plan (Mondays) in the profile, the settings echo and the week, never B's (every day).
        assertThat(alone.getValue("/api/coach/profile")).contains("\"weighDays\":[1]")
        assertThat(alone.getValue("/api/notifications/settings")).contains("\"weighDays\":[1]")
        assertThat(Regex("\"weighIn\":\"(\\w+)\"").findAll(alone.getValue("/api/week?week=2026-W47")).map { it.groupValues[1] }.toList())
            .describedAs("A's week: only Monday 16 November, weighed").containsExactly("DONE")
        // The stored target of YESTERDAY (A: 1700 kcal, 90 g, expenditure 2300) with the remaining after A's 450 kcal quick entry.
        assertThat(alone.getValue("/api/food?date=${CrossUserData.YESTERDAY}")).contains("\"target\":{\"kcal\":1700,\"proteinG\":90,\"source\":\"GARMIN\",\"expenditureKcal\":2300")
        assertThat(alone.getValue("/api/food/target/history?weeks=1")).contains("\"targetKcal\":1700", "\"burnedKcal\":2300,\"burnedRestingKcal\":1700,\"burnedActiveKcal\":600").doesNotContain("2800", "3400")
        assertThat(alone.getValue("/api/food/body")).endsWith("""{"body":null}""")

        addB()
        val ofB = reads.associate { it.path to answer(call("GET", it.path, cookieB)) }
        // B's own reads show B's data and nothing of A's: B's rows are there, and B's session acts as B.
        assertThat(ofB.getValue("/api/days")).describedAs("GET /api/days as B").contains("2222", "5555").doesNotContain("1111", "1112")
        assertThat(ofB.getValue("/api/activities")).describedAs("GET /api/activities as B").contains("B-ride", "B-swim").doesNotContain("A-run", "A-walk")
        assertThat(ofB.getValue("/api/workouts?type=cycling")).describedAs("GET /api/workouts?type=cycling as B").contains("B-ride")
        assertThat(ofB.getValue("/api/checkin/today")).describedAs("GET /api/checkin/today as B").contains("\"energy\":5")
        assertThat(ofB.getValue("/api/garmin/connection")).describedAs("GET /api/garmin/connection as B").contains("\"state\":\"INVALID\"")
        assertThat(ofB.getValue("/api/onboarding")).describedAs("GET /api/onboarding as B").contains("\"show\":true", "\"step\":\"FUNCTIONS\"")
        assertThat(ofB.getValue("/api/workouts/manual")).describedAs("GET /api/workouts/manual as B").contains("B-secret-title").doesNotContain("A-manual-title")
        assertThat(ofB.getValue("/api/functions")).describedAs("GET /api/functions as B").contains("\"garminAnswer\":\"NO\"", "\"fixed\":true", "\"food\":{\"on\":false")
        assertThat(ofB.getValue("/api/sync/status")).describedAs("B's first-sync progress").contains("\"backfill\":{\"daysPlanned\":3")
        assertThat(ofB.getValue("/api/notifications/settings")).describedAs("B's off Gewicht hides B's weighIn type, and B has Energie on with a consent, so no energyLow").contains("\"hidden\":[\"weighIn\"]")
        assertThat(ofB.getValue("/api/account/retention")).describedAs("GET /api/account/retention as B").endsWith("""{"history":24,"chats":3}""")
        assertThat(alone.getValue("/api/account/retention")).describedAs("GET /api/account/retention as A").endsWith("""{"history":null,"chats":null}""")
        assertThat(ofB.getValue("/api/account/retention/preview?history=12&chats=3")).describedAs("B's old day, workout and message").contains("\"days\":1,\"workouts\":1", "\"messages\":1")
        assertThat(alone.getValue("/api/account/retention/preview?history=12&chats=3")).describedAs("A has nothing older").contains("\"days\":0,\"workouts\":0", "\"messages\":0")
        assertThat(ofB.getValue("/api/account/routes")).describedAs("GET /api/account/routes as B").endsWith("""{"on":false}""")
        assertThat(alone.getValue("/api/account/routes")).describedAs("GET /api/account/routes as A").endsWith("""{"on":true}""")
        assertThat(ofB.getValue("/api/integrations")).describedAs("GET /api/integrations as B").contains("B-calendar", "B-mealie.example").doesNotContain("A-calendar", "A-mealie")
        assertThat(ofB.getValue("/api/week?week=2026-W47")).describedAs("GET /api/week as B").contains("B-plan-run", "B-soup", "B-plan-walk").doesNotContain("A-plan", "A-soup")
        assertThat(ofB.getValue("/api/week?week=2026-W48")).describedAs("B's draft week").contains("\"view\":\"DRAFT\"", "B-plan-gym")
        assertThat(ofB.getValue("/api/week?week=2026-W49")).describedAs("A's draft week, asked by B").contains("\"view\":\"NONE\"")
        assertThat(ofB.getValue("/api/coach/connection")).describedAs("GET /api/coach/connection as B").contains("B-model", "B-provider").doesNotContain("A-model", "A-provider")
        assertThat(ofB.getValue("/api/coach/messages")).describedAs("GET /api/coach/messages as B").contains("B-question", "B-answer").doesNotContain("A-question", "A-answer")
        // The seeded model keys are opaque bytes, so no user's model is AVAILABLE here: NONE for both, and never the other's text.
        assertThat(ofB.getValue("/api/coach/note")).describedAs("GET /api/coach/note as B").contains("\"status\":\"NONE\"").doesNotContain("A-note")
        assertThat(alone.getValue("/api/coach/note")).describedAs("GET /api/coach/note as A").contains("\"status\":\"NONE\"").doesNotContain("B-note")
        assertThat(ofB.getValue("/api/workouts/templates")).describedAs("GET /api/workouts/templates as B").contains("B-template", "B-step", "B-focus-topic").doesNotContain("A-template", "A-step")
        assertThat(ofB.getValue("/api/coach/focus")).describedAs("GET /api/coach/focus as B").contains("B-focus-topic").doesNotContain("A-focus")
        assertThat(ofB.getValue("/api/food?date=${CrossUserData.YESTERDAY}")).describedAs("GET /api/food as B").contains("B-quick-food", "B-garmin-food", "\"incomplete\":true").doesNotContain("A-quick-food", "A-garmin-food")
        assertThat(ofB.getValue("/api/food?date=2026-11-17")).describedAs("GET /api/food planned meals as B").contains("B-soup").doesNotContain("A-soup")
        assertThat(ofB.getValue("/api/food?date=${CrossUserData.YESTERDAY}")).describedAs("B's fixed meal on the food day").contains("\"fixedMealId\":\"B-fixed\"", "B-fixed-meal").doesNotContain("A-fixed")
        assertThat(ofB.getValue("/api/week?week=2026-W47")).describedAs("B's fixed meal in the week").contains("\"fixedMealId\":\"B-fixed\"").doesNotContain("A-fixed")
        assertThat(ofB.getValue("/api/coach/profile")).describedAs("B's fixed meals").contains("B-fixed-meal", "B-fixed-item").doesNotContain("A-fixed")
        assertThat(ofB.getValue("/api/coach/profile")).describedAs("B's weigh plan").contains("\"weighDays\":[1,2,3,4,5,6,7]")
        assertThat(ofB.getValue("/api/notifications/settings")).describedAs("B's weigh plan echoed").contains("\"weighDays\":[1,2,3,4,5,6,7]")
        assertThat(Regex("\"weighIn\":\"(\\w+)\"").findAll(ofB.getValue("/api/week?week=2026-W47")).map { it.groupValues[1] }.toList())
            .describedAs("B's week: every day planned, Monday and Tuesday weighed").containsExactly("DONE", "DONE", "PLANNED", "PLANNED", "PLANNED", "PLANNED", "PLANNED")
        assertThat(ofB.getValue("/api/food?date=${CrossUserData.YESTERDAY}")).describedAs("B's stored target").contains("\"target\":{\"kcal\":2800,\"proteinG\":145").doesNotContain("1700")
        assertThat(ofB.getValue("/api/food/target/history?weeks=1")).describedAs("B's history").contains("\"targetKcal\":2800", "\"burnedKcal\":3400,\"burnedRestingKcal\":1900,\"burnedActiveKcal\":1500").doesNotContain("1700", "2300")
        // ADR 0022 F38: B said YESTERDAY is incomplete (MARKED); A said nothing, so A's history never shows that statement
        assertThat(ofB.getValue("/api/food/target/history?weeks=1")).describedAs("B's statement").contains("\"logStatus\":\"MARKED\"")
        assertThat(alone.getValue("/api/food/target/history?weeks=1")).describedAs("B's statement is not A's").doesNotContain("MARKED", "CONFIRMED")
        assertThat(ofB.getValue("/api/food/recipes")).describedAs("GET /api/food/recipes as B").contains("B-recipe").doesNotContain("A-recipe")
        assertThat(ofB.getValue("/api/food/body")).describedAs("GET /api/food/body as B")
            .endsWith("""{"body":{"heightCm":178,"birthYear":1988,"sex":"UNSAID","activity":"SITTING"}}""")
        assertThat(ofB.getValue("/api/admin/setup")).describedAs("GET /api/admin/setup as B (a USER)").startsWith("403 ").contains("ADMIN_REQUIRED")
        assertThat(ofB.getValue("/api/admin/security")).describedAs("GET /api/admin/security as B (a USER)").startsWith("403 ").contains("ADMIN_REQUIRED")
        assertThat(ofB.getValue("/api/setup")).describedAs("GET /api/setup as B (a USER)").startsWith("200 ").doesNotContain("MEALIE_SERVER")
        assertThat(ofB.getValue("/api/coach/profile")).describedAs("GET /api/coach/profile as B").contains("\"goalText\":\"B-goal\"", "\"enabled\":true").doesNotContain("A-goal")
        assertThat(ofB.getValue("/api/weight")).describedAs("GET /api/weight as B").contains("\"latestKg\":99.0", "\"goalKg\":66.0", "\"goalSource\":\"PROFILE\"").doesNotContain("84.0", "80.0", "79.0")
        assertThat(call("GET", "/api/strength/exercises/${CrossUserData.DEADLIFT}", cookieB).status).describedAs("B's own exercise as B").isEqualTo(200)

        val withB = reads.associate { it.path to answer(call("GET", it.path, cookieA)) }
        val changed = reads.map { it.path }.filter { withB[it] != alone[it] }
        assertThat(changed)
            .describedAs("reads of A that changed once B existed:\n" + changed.joinToString("\n") { "GET $it\n  alone:  ${alone[it]}\n  with B: ${withB[it]}" })
            .isEmpty()
    }

    @Test
    fun `B's ids in a path answer A exactly like unknown ids, never 403, and change nothing of B`() {
        addB()
        val before = rowsOfB()
        for (case in foreign) {
            val what = "${case.method} ${case.path} as A"
            val response = call(case.method, case.path, cookieA, case.body)
            val like = call(case.likeMethod, case.likePath, cookieA, case.body.takeIf { case.likeMethod != "GET" })
            assertThat(response.status).describedAs(what).isNotEqualTo(403).isEqualTo(case.status)
            val answered = normalised(response, case.tokens.first)
            assertThat(answered).describedAs("$what, like ${case.likeMethod} ${case.likePath}").isEqualTo(normalised(like, case.tokens.second))
            // Apart from the id A sent (echoed in the problem's instance), nothing of B.
            assertThat(answered).describedAs(what).doesNotContain(*CrossUserData.B_MARKERS)
            assertUnchanged(before, what)
        }
    }

    @Test
    fun `every mutation as A changes A's rows only, and B's rows in all data tables stay byte-identical`() {
        addB()
        val before = rowsOfB()
        val keyOfB = Files.readString(UserKeyStore.userKeyFile(ownerKeyFile, b))
        assertThat(keyOfB).isEqualTo(KEY_B)
        for (mutation in mutations()) {
            val what = "${mutation.method} ${mutation.path} as A"
            val response = call(mutation.method, mutation.path, cookieA, mutation.body)
            assertThat(response.status).describedAs("$what: ${response.contentAsString}").isEqualTo(mutation.status)
            mutation.landed()
            assertUnchanged(before, what)
            assertThat(UserKeyStore.userKeyFile(ownerKeyFile, b)).describedAs("B's key file after $what").hasContent(KEY_B)
        }
        // B still sees exactly their own data where A wrote to the same day, part, item, exercise and advice id.
        assertThat(call("GET", "/api/checkin/today", cookieB).contentAsString).describedAs("B's check-in as B").contains("\"energy\":5")
        assertThat(call("GET", "/api/garmin/connection", cookieB).contentAsString).describedAs("B's connection as B").contains("\"state\":\"INVALID\"")
    }

    /**
     * ADR 0034 section 8 EB3: two users with rows in every table of `DataTables.kt`; A uses Energie through the API and wipes. Only A's rows of the
     * Energie health tables are gone (`ENERGY_TABLES` without `user_display`, which holds the large text and is kept); every other table of A
     * (the Garmin data, `daily_progress`, the ledger of other types, the display row) and every table of B has the same rows.
     */
    @Test
    fun `the wipe deletes exactly the Energie rows and keeps Garmin data, two users across every data table`() {
        addB()
        val energyUse = listOf(
            Triple("POST", "/api/energy/consent", """{"version":"energie-2"}"""),
            Triple("PUT", "/api/energy/settings", """{"heartRateMedication":true,"threshold":30}"""),
            // The log and the check through the API (A's seeded category, moment and check are there too): the wipe must take all of them.
            Triple("PUT", "/api/energy/moments/${CrossUserData.UNKNOWN_MOMENT_ID}", """{"category":"NAP","ownCategory":null,"at":"2026-11-17T07:30:00Z","minutes":15}"""),
            Triple("PUT", "/api/energy/batteries/2026-11-17", """{"answers":{"BODY_STRENGTH":3,"FEELING_CALM":2},"overLimit":false}"""),
            Triple("PUT", "/api/functions/energy", """{"on":true}"""),
            Triple("PUT", "/api/display", """{"largeText":true,"startScreen":"ENERGY","colourMode":"DARK","accent":"FLARE"}"""),
        )
        for ((method, path, body) in energyUse) assertThat(call(method, path, cookieA, body).status).describedAs("$method $path as A").isEqualTo(200)
        // V52 and D12 (today is 2026-11-17 on the fixed clock, sync zone UTC): A's T6 row of an earlier date (the wipe takes it), A's T6 row of today
        // (it stays: the once-a-day memory), one ledger row of another type of A (stays), and B's T6 rows of both dates (untouched).
        for ((user, type, subject) in listOf(
            Triple(a, "ENERGY_LOW", "low:2026-11-16"), Triple(a, "ENERGY_LOW", "low:2026-11-17"), Triple(a, "WEEK", "2026-W47"),
            Triple(b, "ENERGY_LOW", "low:2026-11-16"), Triple(b, "ENERGY_LOW", "low:2026-11-17"),
        )) {
            owner.update(
                "INSERT INTO notification_sent (user_id, type, subject, sent_at, local_date) VALUES (?, ?, ?, now(), ?::date)",
                user, type, subject, subject.removePrefix("low:").takeIf { type == "ENERGY_LOW" } ?: "2026-11-17",
            )
        }
        val aBefore = ALL_DATA_TABLES.associateWith { rows(it, a) }
        val bBefore = ALL_DATA_TABLES.associateWith { rows(it, b) }
        val wiped = (ENERGY_TABLES - "user_display").toSet()
        // Non-vacuity: the wipe has something to delete for both users, and A has Garmin data in most tables that it must keep.
        assertThat(wiped.map { aBefore.getValue(it).size }).describedAs("A's Energie rows before").allSatisfy { assertThat(it).isGreaterThan(0) }
        assertThat(wiped.map { bBefore.getValue(it).size }).describedAs("B's Energie rows before").allSatisfy { assertThat(it).isGreaterThan(0) }
        assertThat(aBefore.filterKeys { it !in ENERGY_TABLES }.count { it.value.isNotEmpty() }).describedAs("tables where A has rows to keep").isGreaterThan(25)

        assertThat(call("DELETE", "/api/energy", cookieA).status).isEqualTo(204)

        val aAfter = ALL_DATA_TABLES.associateWith { rows(it, a) }
        val bAfter = ALL_DATA_TABLES.associateWith { rows(it, b) }
        for (table in ALL_DATA_TABLES) {
            val expected = when (table) {
                in wiped -> 0
                "notification_sent" -> aBefore.getValue(table).count { !it.contains("low:2026-11-16") }
                else -> aBefore.getValue(table).size
            }
            assertThat(aAfter.getValue(table)).describedAs("A's rows in $table after the wipe").hasSize(expected)
            assertThat(bAfter.getValue(table)).describedAs("B's rows in $table after A's wipe").isEqualTo(bBefore.getValue(table))
        }
        // The T6 ledger rows (D12): A's row of an earlier date is gone, A's row of today and A's other row stay; both of B's rows are still there.
        assertThat(aBefore.getValue("notification_sent").filter { it.contains("\"type\":\"ENERGY_LOW\"") }).describedAs("A's T6 rows before").hasSize(2)
        assertThat(aAfter.getValue("notification_sent")).describedAs("A's ledger after: today's T6 row and the WEEK row")
            .hasSize(2).anyMatch { it.contains("low:2026-11-17") }.anyMatch { it.contains("\"type\":\"WEEK\"") }.noneMatch { it.contains("low:2026-11-16") }
        assertThat(bAfter.getValue("notification_sent").filter { it.contains("\"type\":\"ENERGY_LOW\"") }).describedAs("B's T6 rows after A's wipe").hasSize(2)
        // Everything A keeps is byte-identical, except the two rows the wipe changes on purpose: the switch and the start screen.
        val changedOnPurpose = wiped + setOf("user_functions", "user_display", "notification_sent")
        for (table in ALL_DATA_TABLES - changedOnPurpose) {
            assertThat(aAfter.getValue(table)).describedAs("A's rows in $table").isEqualTo(aBefore.getValue(table))
        }
        assertThat(aAfter.getValue("user_functions")).singleElement().asString().contains("\"energy_on\":false", "\"energy_chosen\":true")
        assertThat(aAfter.getValue("user_display")).singleElement().asString()
            .contains("\"large_text\":true", "\"start_screen\":\"TODAY\"", "\"colour_mode\":\"DARK\"", "\"accent\":\"FLARE\"")
        assertThat(call("GET", "/api/functions", cookieA).contentAsString).contains("\"energy\":{\"on\":false,\"why\":null,\"consent\":\"NONE\"}")
    }

    /**
     * ADR 0034 section 7 (E6): both people have Energie on with a current consent; A's body battery line today stays high, B's drops below the
     * threshold after rising. Evaluating both, only B gets a T6 (a T6 of one person never reads the other's line, settings or ledger), and only
     * B's ledger holds a `ENERGY_LOW` row.
     */
    @Test
    fun `a T6 goes only to the person whose own line is low, both with Energie on`() {
        addB()
        for (cookie in listOf(cookieA, cookieB)) {
            assertThat(call("POST", "/api/energy/consent", cookie, """{"version":"energie-2"}""").status).isEqualTo(200)
            assertThat(call("PUT", "/api/energy/settings", cookie, """{"heartRateMedication":false,"threshold":30}""").status).isEqualTo(200)
            assertThat(call("PUT", "/api/functions/energy", cookie, """{"on":true}""").status).isEqualTo(200)
        }
        // A clean push world: defaults for the settings, an empty ledger, and one recording device each (the seeded dead endpoints are removed).
        owner.update("DELETE FROM notification_sent")
        owner.update("DELETE FROM notification_settings")
        owner.update("DELETE FROM push_subscription")
        val deviceSince = OffsetDateTime.parse("2026-11-10T08:00:00Z")
        for ((user, id, endpoint) in listOf(Triple(a, 9001L, "${TEST_PUSH_HOST}iso-a"), Triple(b, 9002L, "${TEST_PUSH_HOST}iso-b"))) {
            owner.update(
                "INSERT INTO push_subscription (user_id, id, endpoint, p256dh, auth, label, origin, created_at) VALUES (?, ?, ?, 'k', 'a', 'phone', NULL, ?)",
                user, id, endpoint, deviceSince,
            )
        }
        // Today (2026-11-17, now 08:00, quiet hours ended 07:00): A 80 then 85, B 80 then 20 (a fresh crossing below 30).
        for (user in listOf(a, b)) {
            owner.update(
                "INSERT INTO body_battery (user_id, calendar_date, highest, lowest, raw, synced_at) VALUES (?, '2026-11-17'::date, 85, 20, '{}', ?)",
                user, OffsetDateTime.parse("2026-11-17T07:50:00Z"),
            )
        }
        for ((user, time, level) in listOf(Triple(a, "07:15", 80), Triple(a, "07:45", 85), Triple(b, "07:15", 80), Triple(b, "07:45", 20))) {
            owner.update(
                "INSERT INTO body_battery_sample (user_id, calendar_date, ts, level) VALUES (?, '2026-11-17'::date, ?, ?)",
                user, OffsetDateTime.parse("2026-11-17T$time:00Z"), level,
            )
        }

        runner.evaluate(UserId(a))
        runner.evaluate(UserId(b))

        assertThat(pushes.sent).describedAs("B's own low line gives B a T6").contains("${TEST_PUSH_HOST}iso-b" to "energyLow")
        assertThat(pushes.sent.filter { it.second == "energyLow" }).describedAs("A's high line gives A none").containsExactly("${TEST_PUSH_HOST}iso-b" to "energyLow")
        assertThat(rows("notification_sent", b).filter { it.contains("\"type\":\"ENERGY_LOW\"") }).describedAs("B's T6 ledger row").hasSize(1)
        assertThat(rows("notification_sent", a).filter { it.contains("\"type\":\"ENERGY_LOW\"") }).describedAs("A's T6 ledger rows").isEmpty()
    }

    /**
     * ADR 0034 E5 (EB6): with A's consent the day view of A is A's own moment, category, check and nothing of B's, byte for byte as when A was the only
     * user, also after B (who has a consent, an own category "B-secret-cat", a 90-minute moment today and a level 5 check yesterday) read their own days.
     */
    @Test
    fun `A's Energie day shows only A's rows, also after B read their own days`() {
        assertThat(call("POST", "/api/energy/consent", cookieA, """{"version":"energie-2"}""").status).isEqualTo(200)
        val paths = listOf("/api/energy/day", "/api/energy/day?date=${CrossUserData.YESTERDAY}")
        val alone = paths.associateWith { answer(call("GET", it, cookieA)) }
        assertThat(alone.getValue(paths[0])).startsWith("200 ").contains("\"minutes\":20", "A-walk").doesNotContain("B-secret-cat", "\"minutes\":90")
        assertThat(alone.getValue(paths[0])).describedAs("ADR 0034 section 22: A's seed has no 28 days to look ahead from, B's lines are not A's: the key is there and null").contains("\"lookAhead\":null")
        assertThat(alone.getValue(paths[1])).startsWith("200 ").contains("\"state\":\"OK\"", "\"check\":{\"level\":2,\"overLimit\":null,").doesNotContain("\"level\":5")
        assertThat(alone.getValue(paths[1])).describedAs("A's own question (section 20)").contains("\"questions\":[{\"id\":\"${CrossUserData.A_QUESTION_ID}\",\"kind\":\"NAP\",")
        val journalAlone = answer(call("GET", "/api/journal", cookieA))

        addB()
        // Section 20.6: B's put aside question covers A's open nap of 13:00, and B's questions of that date would fill both places: neither reaches A.
        assertThat(answer(call("GET", "/api/journal", cookieA))).describedAs("A's diary after B put a question aside").isEqualTo(journalAlone).contains(CrossUserData.A_ONLY_MOMENT)
        val ofB = paths.associateWith { answer(call("GET", it, cookieB)) }
        assertThat(ofB.getValue(paths[0])).contains("B-secret-cat", "\"minutes\":90").doesNotContain("A-walk")
        assertThat(ofB.getValue(paths[1])).contains("\"check\":{\"level\":5,\"overLimit\":true,")
        for (path in paths) assertThat(answer(call("GET", path, cookieA))).describedAs("GET $path as A after B read").isEqualTo(alone.getValue(path))
    }

    /**
     * ADR 0034 section 10 (E9): A's patterns are made of A's logs only. A has the current consent, one moment (today) and one check (2026-11-16);
     * B logs a visit and a level 5 check on six more days (2026-11-09 .. 2026-11-14). B's patterns count 8 logging days (their two seeded ones and
     * these six); A's stay at their own 2 and do not change when B read theirs.
     */
    @Test
    fun `A's Energie patterns use only A's logs, also after B logged more days`() {
        assertThat(call("POST", "/api/energy/consent", cookieA, """{"version":"energie-2"}""").status).isEqualTo(200)
        val alone = answer(call("GET", "/api/energy/patterns", cookieA))
        assertThat(alone).startsWith("200 ").contains("\"state\":\"OK\"", "\"loggingDays\":2,\"since\":\"2026-11-16\"", "\"lookback\":{\"weeks\":26,\"loggingDays\":2}", "\"unclear\":[]")

        addB()
        val logged = OffsetDateTime.parse("2026-11-17T07:30:00Z")
        for (day in 9..14) {
            val date = "2026-11-%02d".format(day)
            owner.update("INSERT INTO fatigue_check (user_id, calendar_date, level, over_limit, answered_at, updated_at) VALUES (?, ?::date, 5, true, ?, ?)", b, date, logged, logged)
            owner.update(
                "INSERT INTO energy_moment (user_id, id, local_date, at, category, minutes, created_at, updated_at) VALUES (?, ?, ?::date, ?, 'VISIT', 60, ?, ?)",
                b, java.util.UUID.randomUUID(), date, logged, logged, logged,
            )
        }
        // ADR 0035 section 6: B's battery days of 2026-11-05 .. 2026-11-08, before A's first logging day and on dates A did not log: they are B's
        // logging days and B's `since`, and a leak into A would move A's `since` or A's count
        for (day in 5..8) {
            val date = "2026-11-%02d".format(day)
            owner.update("INSERT INTO energy_battery_day (user_id, calendar_date, over_limit, created_at, updated_at) VALUES (?, ?::date, true, ?, ?)", b, date, logged, logged)
            for (item in listOf("BODY_STRENGTH", "FEELING_CALM", "MIND_CLEAR")) {
                owner.update("INSERT INTO energy_battery_answer (user_id, calendar_date, item, answer, answered_at) VALUES (?, ?::date, ?, 1, ?)", b, date, item, logged)
            }
        }
        val ofB = answer(call("GET", "/api/energy/patterns", cookieB))

        assertThat(ofB).startsWith("200 ").contains("\"loggingDays\":12,\"since\":\"2026-11-05\"", "\"lookback\":{\"weeks\":26,\"loggingDays\":12}")
        assertThat(ofB).describedAs("B's six visit days are B's unclear item (no card, 5 days or more); A's page never names it")
            .contains("\"unclear\":[{\"item\":{\"kind\":\"CATEGORY\",\"code\":\"VISIT\"")
        assertThat(answer(call("GET", "/api/energy/patterns", cookieA))).describedAs("A's patterns after B logged").isEqualTo(alone)
    }

    /**
     * ADR 0034 section 23 (EB6): A's week is made of A's rows only. A has the current consent, a battery day without an over-limit answer and a level 2 check
     * on 2026-11-16, and a moment on 2026-11-15 in A's own category. B (consent, a level 5 check and a battery day "over the limit" on the same 16 November)
     * logs a moment in "B-secret-cat" on the 15th too. B's week shows the over-limit answer and that name; A's shows neither, before and after B read theirs.
     */
    @Test
    fun `A's Energie week shows only A's rows, also after B read their own`() {
        assertThat(call("POST", "/api/energy/consent", cookieA, """{"version":"energie-2"}""").status).isEqualTo(200)
        val at = OffsetDateTime.parse("2026-11-15T10:00:00Z")
        owner.update(
            "INSERT INTO energy_moment (user_id, id, local_date, at, own_category, minutes, created_at, updated_at) VALUES (?, ?, '2026-11-15', ?, ?, 25, ?, ?)",
            a, java.util.UUID.randomUUID(), at, CrossUserData.A_CATEGORY_ID, at, at,
        )
        val alone = answer(call("GET", "/api/energy/week", cookieA))
        assertThat(alone).startsWith("200 ").contains("\"state\":\"OK\"", "\"to\":\"${CrossUserData.YESTERDAY}\"", "A-walk", "\"minutes\":25").doesNotContain("B-secret-cat", "\"overLimit\":true")

        addB()
        owner.update(
            "INSERT INTO energy_moment (user_id, id, local_date, at, own_category, minutes, created_at, updated_at) VALUES (?, ?, '2026-11-15', ?, ?, 40, ?, ?)",
            b, java.util.UUID.randomUUID(), at, CrossUserData.B_ONLY_CATEGORY_ID, at, at,
        )
        val ofB = answer(call("GET", "/api/energy/week", cookieB))

        assertThat(ofB).startsWith("200 ").contains("B-secret-cat", "\"minutes\":40", "\"overLimit\":true").doesNotContain("A-walk", "\"minutes\":25")
        assertThat(answer(call("GET", "/api/energy/week", cookieA))).describedAs("A's week after B read theirs").isEqualTo(alone)
    }

    /**
     * ADR 0033 section 9 "Compatibility": for a CONNECTED user with all three switches on, `GET /api/home` and `GET /api/status` are
     * unchanged. The two files were captured byte for byte from the code of commit afb813fa (the base of the onboarding work, no
     * ADR 0033 code) for this very seeded user A on this fixed clock; nothing in them is volatile (fixed `Clock`, `RESTART IDENTITY`),
     * so the comparison is exact, no field is removed. When an O-step adds a field here on purpose, this test fails and the fixtures
     * are re-captured from the current code for that field only. O2 task A did so for `call.basis` (ADR 0033 section 9): both
     * files differ from the first capture by exactly `"basis":"GARMIN"` at the end of the `call` object, nothing else.
     * `home` also lost `lastWorkout` (#308): no app release draws it (ADR 0044 section 4), so it may go without an `api` raise.
     */
    @Test
    fun `home and status of a connected user with every function on are byte-identical to the capture of the code before ADR 0033`() {
        owner.update(
            "INSERT INTO user_functions (user_id, week_on, food_on, weight_on, defaults_from, fixed_at, updated_at) VALUES (?, true, true, true, 'PLAIN', ?, ?)",
            a, OffsetDateTime.parse("2026-11-01T00:00:00Z"), OffsetDateTime.parse("2026-11-01T00:00:00Z"),
        )

        for (name in listOf("home", "status")) {
            val captured = Files.readString(Path.of("src/test/resources/compat/$name-main-afb813fa.json"))
            val response = call("GET", "/api/$name", cookieA)
            assertThat(response.status).describedAs("GET /api/$name").isEqualTo(200)
            assertThat(captured).describedAs("the capture is the seeded user's own answer, not an empty one").contains("\"lastSyncedAt\":\"2026-11-17T07:30:00Z\"", "\"signs\":[")
            assertThat(response.contentAsString).describedAs("GET /api/$name against the capture of the code before ADR 0033").isEqualTo(captured)
        }
    }

    /**
     * ADR 0033 section 5.3 and 5.2: manual weigh-ins and the day advice are per user. A has a key (409 on PUT), B too; each user's mode, weigh-ins
     * and check-in decide only their own `/api/weight` and call, and neither can remove the other's entry by date.
     */
    @Test
    fun `manual weigh-ins and the check-in call of A and B follow only their own rows and their own key`() {
        addB()
        val before = rowsOfB()
        // A holds a key: the entry is refused and nothing is stored, B's rows stay byte-identical.
        val refused = call("PUT", "/api/weight/manual/2026-11-12", cookieA, """{"kg":82.5}""")
        assertThat(refused.status).describedAs(refused.contentAsString).isEqualTo(409)
        assertThat(refused.contentAsString).contains("GARMIN_CONNECTED")
        assertThat(rows("manual_weigh_in", a)).isEmpty()
        assertUnchanged(before, "PUT /api/weight/manual as A with a key")
        assertThat(call("GET", "/api/weight", cookieA).contentAsString).contains("\"canEnter\":false")

        // A drops the key and enters a weight on a day without a Garmin weigh-in; B (still connected) is refused and sees none of it.
        assertThat(call("DELETE", "/api/garmin/key", cookieA).status).isEqualTo(204)
        val entered = call("PUT", "/api/weight/manual/2026-11-12", cookieA, """{"kg":82.5}""")
        assertThat(entered.status).describedAs(entered.contentAsString).isEqualTo(200)
        assertThat(entered.contentAsString).contains("\"canEnter\":true", "{\"date\":\"2026-11-12\",\"kg\":82.5,\"avg7Kg\":null,\"source\":\"MANUAL\"}")
        val ofB = call("GET", "/api/weight", cookieB).contentAsString
        assertThat(ofB).contains("\"canEnter\":false", "\"source\":\"GARMIN\"").doesNotContain("82.5", "81.4", "MANUAL")
        assertThat(call("PUT", "/api/weight/manual/2026-11-12", cookieB, """{"kg":70.0}""").status).isEqualTo(409)

        // B deletes "their" 12 Nov: they have none, so it answers 204 and A's entry stays; A deletes 16 Nov: B's entry stays.
        assertThat(call("DELETE", "/api/weight/manual/2026-11-12", cookieB).status).isEqualTo(204)
        assertThat(rows("manual_weigh_in", a)).singleElement().asString().contains("\"weight_kg\":82.5")
        assertThat(call("DELETE", "/api/weight/manual/${CrossUserData.YESTERDAY}", cookieA).status).isEqualTo(204)
        assertThat(rows("manual_weigh_in", b)).singleElement().asString().contains("\"weight_kg\":81.4")

        // The call: A (no key) has a check-in-only call, B (key) the Garmin one; B's check-in energy 5 never reaches A's call.
        val callOfA = call("GET", "/api/status", cookieA).contentAsString
        val callOfB = call("GET", "/api/status", cookieB).contentAsString
        assertThat(callOfA).contains("\"basis\":\"CHECKIN\"")
        assertThat(callOfB).contains("\"basis\":\"GARMIN\"").doesNotContain("CHECKIN")
        assertThat(call("GET", "/api/home", cookieA).contentAsString).contains("\"basis\":\"CHECKIN\"")
        assertThat(call("GET", "/api/home", cookieB).contentAsString).contains("\"basis\":\"GARMIN\"")
    }

    @Test
    fun `first-sync progress, hidden types, functions and the flow of A and B each follow only their own rows`() {
        addB()
        val today = CrossUserData.TODAY
        // B is further in the first sync than A: both advice streams reach back to today-2 and B has three days of sleep in the window.
        for (stream in listOf("SLEEP", "HRV")) {
            owner.update("DELETE FROM sync_state WHERE user_id = ? AND stream = ?", b, stream)
            owner.update(
                "INSERT INTO sync_state (user_id, stream, oldest_synced_date, newest_synced_date) VALUES (?, ?, ?, ?)",
                b, stream, today.minusDays(2), today,
            )
        }
        for (day in listOf(today, today.minusDays(2))) {
            owner.update("INSERT INTO sleep (user_id, calendar_date, score_overall, raw, synced_at) VALUES (?, ?, 70, '{}', ?)", b, day, NOW.atOffset(ZoneOffset.UTC))
        }
        val aBefore = answer(call("GET", "/api/sync/status", cookieA))
        val bBefore = answer(call("GET", "/api/sync/status", cookieB))
        assertThat(aBefore).contains("\"backfill\":{\"daysPlanned\":3,\"daysIn\":0,\"daysWithData\":1,")
        assertThat(bBefore).contains("\"backfill\":{\"daysPlanned\":3,\"daysIn\":3,\"daysWithData\":3,")

        // A switches Weekplan off and Gewicht on; A's hidden changes, B's does not, and neither flow, switch nor answer of B moves.
        call("PUT", "/api/functions/week", cookieA, """{"on":false}""").also { assertThat(it.status).isEqualTo(200) }
        call("PUT", "/api/functions/weight", cookieA, """{"on":true}""").also { assertThat(it.status).isEqualTo(200) }
        assertThat(call("GET", "/api/notifications/settings", cookieA).contentAsString).contains("\"hidden\":[\"week\",\"energyLow\",\"dayCheck\"]")
        assertThat(call("GET", "/api/notifications/settings", cookieB).contentAsString).contains("\"hidden\":[\"weighIn\"]")
        assertThat(call("GET", "/api/functions", cookieB).contentAsString)
            .contains("\"garminAnswer\":\"NO\"", "\"fixed\":true", "\"week\":{\"on\":true", "\"food\":{\"on\":false", "\"weight\":{\"on\":false")
        assertThat(call("GET", "/api/functions", cookieA).contentAsString).contains("\"week\":{\"on\":false", "\"weight\":{\"on\":true")
        assertThat(answer(call("GET", "/api/sync/status", cookieA))).describedAs("A's progress after A's switches").isEqualTo(aBefore)
        assertThat(answer(call("GET", "/api/sync/status", cookieB))).describedAs("B's progress after A's switches").isEqualTo(bBefore)

        // A finishes the flow; B's flow is untouched. A drops the key: A's backfill is null (not CONNECTED), B's stays.
        call("POST", "/api/onboarding/finish", cookieA, """{"via":"LATER"}""").also { assertThat(it.status).isEqualTo(200) }
        assertThat(call("GET", "/api/onboarding", cookieB).contentAsString).contains("\"show\":true", "\"step\":\"FUNCTIONS\"", "\"completedAt\":null")
        assertThat(call("GET", "/api/onboarding", cookieA).contentAsString).contains("\"show\":false", "\"completedVia\":\"LATER\"")
        assertThat(call("DELETE", "/api/garmin/key", cookieA).status).isEqualTo(204)
        assertThat(call("GET", "/api/sync/status", cookieA).contentAsString).contains("\"backfill\":null")
        assertThat(answer(call("GET", "/api/sync/status", cookieB))).describedAs("B's progress after A dropped the key").isEqualTo(bBefore)
        assertThat(call("GET", "/api/functions", cookieA).contentAsString).contains("\"garmin\":\"PENDING\"", "\"garminAnswer\":null", "\"code\":\"NO_KEY\"")
        assertThat(call("GET", "/api/functions", cookieB).contentAsString).contains("\"garmin\":\"CONNECTED\"")
    }

    @Test
    fun `B at the feedback limit gets 429 while A is not limited, and a non-admin cannot read B's screenshot or A's`() {
        addB()
        val bRows = rows("feedback", b)
        val limited = call("POST", "/api/feedback", cookieB, """{"text":"B-feedback","page":null,"appVersion":null}""")
        assertThat(limited.status).describedAs(limited.contentAsString).isEqualTo(429)
        assertThat(limited.contentAsString).contains("FEEDBACK_DAILY_LIMIT")
        assertThat(rows("feedback", b)).describedAs("the refused send changed nothing").isEqualTo(bRows)
        assertThat(call("POST", "/api/feedback", cookieA, """{"text":"A-feedback","page":null,"appVersion":null}""").status).isEqualTo(204)

        // B is a USER: not B's own row, not A's row. Always 403 ADMIN_REQUIRED, never the image.
        for (path in listOf("/api/admin/feedback/$b/${CrossUserData.B_FEEDBACK_ROW}/screenshot", "/api/admin/feedback/$a/${CrossUserData.B_FEEDBACK_ROW}/screenshot")) {
            val response = call("GET", path, cookieB)
            assertThat(response.status).describedAs(path).isEqualTo(403)
            assertThat(response.contentAsString).contains("ADMIN_REQUIRED")
            assertThat(response.contentType.orEmpty()).doesNotContain("image")
        }
        // A is the admin (U20): the one read works, by sender id and row id together, and nothing else of B is reachable through it.
        val read = call("GET", "/api/admin/feedback/$b/${CrossUserData.B_FEEDBACK_ROW}/screenshot", cookieA)
        assertThat(read.status).isEqualTo(200)
        assertThat(read.contentAsByteArray).isEqualTo(CrossUserData.B_FEEDBACK_SHOT)
        assertThat(call("GET", "/api/admin/feedback/$a/${CrossUserData.B_FEEDBACK_ROW}/screenshot", cookieA).status).describedAs("B's row id under A's id").isEqualTo(404)
    }

    @Test
    fun `the opening of A stores one coach message for A only, though B has a conversation, and B stays byte-identical`() {
        addB()
        owner.update("DELETE FROM coach_message WHERE user_id = ?", a)
        assertThat(call("PUT", "/api/coach/profile", cookieA, PROFILE.replace("\"intakeDone\":true", "\"intakeDone\":false")).status).isEqualTo(200)
        val link = """{"provider":"openai-compatible","baseUrl":"${garmin.loopbackUrl}/v1/","model":"A-m","providerName":null,"apiKey":"A-live-model-key","structuredOutput":true}"""
        assertThat(call("PUT", "/api/coach/connection", cookieA, link).status).isEqualTo(200)
        val before = rowsOfB()
        assertThat(rows("coach_message", b)).isNotEmpty()

        val response = call("POST", "/api/coach/messages/open", cookieA)

        assertThat(response.status).describedAs(response.contentAsString).isEqualTo(200)
        assertThat(response.contentAsString).contains("A-chat-answer")
        assertThat(rows("coach_message", a)).singleElement().asString().contains("\"role\":\"COACH\"", "A-chat-answer")
        assertUnchanged(before, "POST /api/coach/messages/open as A")
    }

    @Test
    fun `B cannot list models with A's stored key, not even for the very server A linked`() {
        addB()
        val link = """{"provider":"openai-compatible","baseUrl":"${garmin.loopbackUrl}/v1/","model":"A-m","providerName":null,"apiKey":"A-live-model-key","structuredOutput":true}"""
        assertThat(call("PUT", "/api/coach/connection", cookieA, link).status).isEqualTo(200)
        garmin.resetRequests()
        owner.update("DELETE FROM coach_connection WHERE user_id = ?", b) // B has no connection of their own: only A's key exists for this server

        val asB = call("POST", "/api/coach/connection/models", cookieB, """{"provider":"openai-compatible","baseUrl":"${garmin.loopbackUrl}/v1/","apiKey":null}""")

        assertThat(asB.status).isEqualTo(200)
        assertThat(asB.contentAsString).doesNotContain("A-live-model-key")
        garmin.verify(
            1,
            com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor(com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo("/v1/models"))
                .withHeader("Authorization", com.github.tomakehurst.wiremock.client.WireMock.absent()),
        )
    }

    @Test
    fun `another user's own barcode is looked up in Open Food Facts, and the owner's never is`() {
        addB()
        val path = "/api/v3/product/${CrossUserData.B_OWN_BARCODE}.json"
        val urlOfB = com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo(path)
        garmin.stubFor(
            com.github.tomakehurst.wiremock.client.WireMock.get(urlOfB).willReturn(
                com.github.tomakehurst.wiremock.client.WireMock.aResponse().withStatus(404).withBody(
                    """{"code":"${CrossUserData.B_OWN_BARCODE}","status":"failure","result":{"id":"product_not_found"},"errors":[{"message":{"id":"product_not_found"}}]}""",
                ),
            ),
        )
        val before = rowsOfB()

        // A scans B's barcode: for A it is an unknown barcode, asked at Open Food Facts like any other; nothing of B's product comes back.
        val asA = call("GET", "/api/food/products/barcode/${CrossUserData.B_OWN_BARCODE}", cookieA)
        assertThat(asA.status).describedAs(asA.contentAsString).isEqualTo(404)
        // (the barcode itself is echoed in the problem's instance: it is what A sent)
        assertThat(asA.contentAsString).contains("PRODUCT_NOT_FOUND").doesNotContain("B-own-product", "B-brand", "\"ownProductId\"")
        garmin.verify(1, com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor(urlOfB))

        // B scans their own barcode: their own product, and Open Food Facts is not asked again.
        val asB = call("GET", "/api/food/products/barcode/${CrossUserData.B_OWN_BARCODE}", cookieB)
        assertThat(asB.status).describedAs(asB.contentAsString).isEqualTo(200)
        assertThat(asB.contentAsString).contains("\"source\":\"OWN\"", "B-own-product", "\"ownProductId\":${CrossUserData.B_ONLY_OWN_ID}")
        garmin.verify(1, com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor(urlOfB))
        assertUnchanged(before, "the barcode lookups")
    }

    @Test
    fun `A cannot skip B's fixed meal, and no skip row is written for A or changed for B`() {
        addB()
        val beforeB = rowsOfB()
        val beforeA = rows("food_meal_skip", a)

        val response = call("PUT", "/api/food/days/${CrossUserData.YESTERDAY}/skips", cookieA, """{"fixedMealId":"B-fixed","skipped":true}""")

        assertThat(response.status).describedAs(response.contentAsString).isEqualTo(404)
        assertThat(response.contentAsString).contains("MEAL_NOT_FOUND").doesNotContain("B-fixed-meal")
        assertThat(rows("food_meal_skip", a)).describedAs("nothing stored for A").isEqualTo(beforeA)
        assertUnchanged(beforeB, "A's skip of B's fixed meal")
    }

    @Test
    fun `A cannot post an OWN entry with B's own product id, and nothing is stored`() {
        addB()
        val beforeB = rowsOfB()
        val beforeA = rows("food_entry", a)

        val response = call(
            "POST", "/api/food/entries", cookieA,
            """{"date":"2026-11-16","slot":"LUNCH","source":"OWN","ownProductId":${CrossUserData.B_ONLY_OWN_ID},"amount":50,"unit":"g"}""",
        )

        assertThat(response.status).describedAs(response.contentAsString).isEqualTo(400)
        assertThat(response.contentAsString).contains("INVALID_SOURCE").doesNotContain("B-own-product", "B-brand")
        assertThat(rows("food_entry", a)).describedAs("nothing stored for A").isEqualTo(beforeA)
        assertUnchanged(beforeB, "A's OWN entry with B's product id")
    }

    @Test
    fun `every endpoint is covered by a cross-user case or allow-listed with a reason`() {
        val endpoints = mappings.handlerMethods.keys.flatMap { info ->
            val methods = info.methodsCondition.methods.map { it.name }.ifEmpty { listOf("*") }
            info.patternValues.flatMap { pattern -> methods.map { "$it $pattern" } }
        }.toSortedSet()
        val covered = (reads.map { "GET ${it.pattern}" } + foreign.map { "${it.method} ${it.pattern}" } + mutations().map { "${it.method} ${it.pattern}" }).toSet()

        assertThat(endpoints).describedAs("the app has endpoints at all").contains("GET /api/home", "POST /api/sync")
        assertThat(endpoints - covered - ALLOW_LIST.keys)
            .describedAs("endpoints without a cross-user case: add a case to CrossUserIsolationTest, or allow-list it with a reason")
            .isEmpty()
        assertThat((covered + ALLOW_LIST.keys) - endpoints).describedAs("cases or allow-list entries for endpoints that do not exist").isEmpty()
        assertThat(covered.intersect(ALLOW_LIST.keys)).describedAs("covered endpoints need no allow-list entry").isEmpty()
        assertThat(ALLOW_LIST.values).allSatisfy { assertThat(it).isNotBlank() }
    }

    // ------------------------------------------------------------------------------------------------- helpers

    private fun call(method: String, path: String, cookie: String, body: String? = null): MockHttpServletResponse {
        val request = MockMvcRequestBuilders.request(HttpMethod.valueOf(method), URI.create(path)).cookie(Cookie("gc_session", cookie))
        if (method != "GET") {
            request.header("Origin", ALLOWED_ORIGIN).contentType(MediaType.APPLICATION_JSON)
            if (body != null) request.content(body)
        }
        return mvc.perform(request).andReturn().response
    }

    /** Status, content type and body; a binary body (a photo) as its SHA-256. */
    private fun answer(response: MockHttpServletResponse): String {
        val type = response.contentType.orEmpty()
        val body = if (type.startsWith("image/")) {
            HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(response.contentAsByteArray))
        } else {
            response.contentAsString
        }
        return "${response.status} $type $body"
    }

    private fun normalised(response: MockHttpServletResponse, token: String): String =
        answer(response).let { if (token.isEmpty()) it else it.replace(token, "<id>") }

    private fun login(username: String): String {
        val ip = "10.7.${ips.incrementAndGet() / 250}.${ips.get() % 250 + 1}"
        val result = mvc.perform(
            MockMvcRequestBuilders.post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .header("Origin", ALLOWED_ORIGIN)
                .content("""{"username":"$username","password":"$PASSWORD","client":"WEB"}""")
                .with { it.also { r -> r.remoteAddr = ip } },
        ).andReturn()
        check(result.response.status in 200..299) { "login of $username: ${result.response.status} ${result.response.contentAsString}" }
        return checkNotNull(result.response.getHeader("Set-Cookie")).substringAfter("gc_session=").substringBefore(';')
    }

    /** The rows of [user] in [table] as JSON, over the owner connection (no row-level security), in a stable order. */
    private fun rows(table: String, user: Long, where: String = "true"): List<String> =
        owner.queryForList("SELECT row_to_json(t)::text FROM $table t WHERE user_id = ? AND ($where) ORDER BY 1", String::class.java, user)
            .filterNotNull()

    private fun rowsOfB(): Map<String, List<String>> = ALL_DATA_TABLES.associateWith { rows(it, b) }

    private fun assertUnchanged(before: Map<String, List<String>>, what: String) {
        val after = rowsOfB()
        val changed = ALL_DATA_TABLES.filter { after[it] != before[it] }
        assertThat(changed)
            .describedAs("B's tables changed by $what:\n" + changed.joinToString("\n") { "$it\n  before: ${before[it]}\n  after:  ${after[it]}" })
            .isEmpty()
    }

    private fun awaitSyncIdle() {
        executor.submit {}.get(120, TimeUnit.SECONDS)
    }

    companion object {
        private val ips = AtomicInteger()
        private val garmin: WireMockServer = loopbackWireMock()
        private val keyDir: Path = Files.createTempDirectory("garmincoach-cross-user-key")
        private val ownerKeyFile: Path = keyDir.resolve("garmin").resolve(UserKeyStore.KEY_FILE_NAME)

        private const val SETTINGS = """{"repLow":6,"repHigh":10,"sets":4,"stepKg":2.5}"""
        private const val PROFILE = """{"enabled":true,"intakeDone":true,"goalText":"A-new-goal","weightGoalKg":79.5,"weightGoalDate":null,"sessionsPerWeek":3,"fixedSessions":[],"earliest":"06:30","latestEnd":"21:30","bufferMinutes":30,"mealSlots":["DINNER"],"dislikes":"","notes":""}"""
        private const val NOTIFY_SETTINGS = """{"enabled":true,"types":{"workout":true,"weighIn":false,"bodyCheck":false,"garmin":true,"week":true},"weighCadence":"BIWEEKLY","weighDay":null,"quietFrom":"22:00","quietTo":"06:30","dailyCap":3,"details":true,"pausedUntil":null,"language":"en"}"""
        private const val UNKNOWN_KEY = "NOPE.NO_SUCH_EXERCISE"
        private const val UNKNOWN_ADVICE = "ADD_WEIGHT:NOPE.NO_SUCH_EXERCISE:424242"
        private const val UNKNOWN_MOMENT = "NAP-1"
        private const val UNKNOWN_TICKET = "q0Zt3m9Yk1p7uVbX2sQeR5wLhN8cJdGfA4iToBzKx6E"

        /** Endpoints without a cross-user case, each with the reason it needs none. */
        private val ALLOW_LIST: Map<String, String> = mapOf(
            "POST /api/auth/login" to "auth: creates a session for the credentials given; reads app_user/auth_session only, no data table",
            "GET /api/auth/session" to "auth: the caller's own session and user; no data table (AuthEndToEndTest)",
            "PUT /api/auth/password" to "auth: changes the caller's own password; no data table (AuthEndToEndTest)",
            "POST /api/auth/logout" to "auth: ends the caller's own session; no data table",
            "GET /api/auth/second-factor" to "auth: the caller's own second-step state; reads second_factor/recovery_code (login tables, no data table) by the caller's id (SecondFactorEndToEndTest)",
            "POST /api/auth/second-factor/setup" to "auth: starts the caller's own second step; no data table (SecondFactorEndToEndTest)",
            "POST /api/auth/second-factor/confirm" to "auth: turns on the caller's own second step; no data table (SecondFactorEndToEndTest: parallel confirms, one wins)",
            "POST /api/auth/second-factor/recovery-codes" to "auth: new recovery codes for the caller only; no data table (SecondFactorEndToEndTest: another person's rows stay)",
            "POST /api/auth/second-factor/off" to "auth: turns off the caller's own second step; no data table (SecondFactorEndToEndTest: another person's rows stay)",
            "POST /api/food/estimate" to "estimate: stores nothing; the user's own model and daily counter are covered by FoodEstimateEndToEndTest (A's limit and connection vs B's, B without a link gets 503)",
            "POST /api/food/estimate-macros" to "estimate-macros for a fixed-meal item (ADR 0022 F34): stores nothing and reads only the caller's own coach profile, connection and daily counter, as /estimate; the per-user model and counter are covered by FoodEstimateEndToEndTest",
            "POST /api/auth/logout-all" to "auth: ends the caller's own sessions; no data table",
            "GET /api/admin/users" to "admin: lists accounts of all users by design (ADR 0019 section 6), never Garmin data (AdminUsersEndToEndTest)",
            "POST /api/admin/users" to "admin: creates an account; no data table (AdminUsersEndToEndTest)",
            "PUT /api/admin/users/{id}/disabled" to "admin: acts on another user's account by design, admin only (AdminUsersEndToEndTest)",
            "PUT /api/admin/users/{id}/password" to "admin: acts on another user's account by design, admin only (AdminUsersEndToEndTest)",
            "DELETE /api/admin/users/{id}/second-factor" to "admin: empties second_factor and recovery_code of another person and ends their sessions by design, admin only; no data table (AdminUsersEndToEndTest: another person's rows stay)",
            "DELETE /api/admin/users/{id}" to "admin: deletes a user and their data by design, admin only (AdminUsersEndToEndTest, cascade in MultiUserSchemaTest)",
            "GET /api/food/products/barcode/{code}" to "Open Food Facts lookup: reads and fills the GLOBAL food_product cache, no user data goes out; the portion in the answer is the caller's own memory (NaturalPortionsEndToEndTest: B's memory is not A's; FoodLogTablesTest, FoodEndToEndTest)",
            "GET /api/food/products" to "Open Food Facts search: same global cache, the query is the only input and goes nowhere but OFF; the portions in the answer are the caller's own memory (NaturalPortionsEndToEndTest; FoodEndToEndTest data minimisation)",
            "GET /api/food/portions" to "ADR 0030: the fixed list of portion words, global and constant; no table, no user data (NaturalPortionsEndToEndTest)",
            "GET /api/admin/feedback/{userId}/{id}/screenshot" to "ADR 0032 / ADR 0019 U20: the one admin read of a screenshot the sender chose to send, by sender id and random row id, admin only (FeedbackAdminScreenshotTest; the non-admin 403 case is below)",
            "* /error" to "Spring Boot's error page: not an /api endpoint, no UserScope, no data",
        )

        @JvmStatic
        @DynamicPropertySource
        fun garminUrl(registry: DynamicPropertyRegistry) {
            registry.add("garmincoach.garmin.base-url") { garmin.loopbackUrl }
            // Open Food Facts is the same loopback server: a lookup that reaches it is a request this test can count, never the real service.
            registry.add("garmincoach.food.off-base-url") { garmin.loopbackUrl }
            registry.add("garmincoach.food.off-search-url") { garmin.loopbackUrl }
            registry.add("garmincoach.feedback.api-url") { garmin.loopbackUrl }
        }
    }
}

/**
 * What A and B own in [CrossUserIsolationTest]. Today is 2026-11-17 (UTC). Written over the owner connection with
 * `user_id` named in every insert.
 *
 * | | A | B |
 * |---|---|---|
 * | `daily_summary` yesterday steps | 1111 | 2222 |
 * | other day | 2026-11-15 (1112) | 2026-11-10 (5555, B only) |
 * | activity 7 (shared id) | "A-run", running | "B-ride", cycling |
 * | other activities | 8 "A-walk" | 100 "B-swim", 102 deadlift (B only) |
 * | strength activity 101 (shared id) | bench | bench |
 * | moment RECOVERY 15:10 (shared id) | open | dismissed |
 * | other moment | NAP 13:00 (open) | NAP 11:00 (labelled, B only) |
 * | today: check-in, body log, journal, exercise done | none | energy 5, lower-back PAIN, abs STIFF, SAUNA, TRAVEL, STRETCHING, stretch done |
 * | strength settings / advice decisions | none | bench + deadlift / bench DISMISSED, deadlift DONE |
 * | sync_state, sync_run, garmin_connection | 1 stream, 1 run, connected | 2 streams, 2 runs, rejected |
 */
internal object CrossUserData {
    val TODAY: LocalDate = LocalDate.parse("2026-11-17")
    val YESTERDAY: LocalDate = LocalDate.parse("2026-11-16")
    val A_ONLY_DAY: LocalDate = LocalDate.parse("2026-11-15")
    val B_ONLY_DAY: LocalDate = LocalDate.parse("2026-11-10")

    const val SHARED_ID = 7L
    const val A_ONLY_ID = 8L
    const val B_ONLY_ID = 100L
    const val SHARED_STRENGTH_ID = 101L
    const val B_ONLY_STRENGTH_ID = 102L

    /** Explicit feed ids, far from the sequence a POST draws from (identity does not skip explicit values). */
    const val A_FEED_ID = 501L
    const val B_ONLY_FEED_ID = 502L

    /** ADR 0023: B's device source, and the install id both A's PUT and B's row carry (same id, two users, two sources). */
    const val B_DEVICE_FEED_ID = 503L
    const val SHARED_INSTALL_ID = "0b5e8f0e-1111-4222-8333-444455556666"

    /** ADR 0023 R1: B removed this install id; that must not block A's PUT with it. */
    const val B_REMOVED_INSTALL_ID = "0b5e8f0e-9999-4aaa-8bbb-ccccddddeeee"

    /** Plan ids (ADR 0021 V16), explicit and far from the sequences. This week is 2026-W47 (Monday 2026-11-16). */
    const val A_PLAN_ID = 601L
    const val B_ONLY_PLAN_ID = 602L
    const val B_ONLY_DRAFT_ID = 603L
    const val A_DRAFT_ID = 604L
    const val A_WORKOUT_ID = 701L
    const val B_ONLY_WORKOUT_ID = 702L
    const val A_DRAFT_WORKOUT_ID = 704L
    const val A_WORKOUT2_ID = 705L
    const val A_PROPOSAL_ID = 901L
    const val B_ONLY_PROPOSAL_ID = 902L
    const val A_PROPOSAL2_ID = 903L

    /** Explicit one-day override ids (V32, ADR 0025 A15): each user's one-off session (EXTRA) and skipped fixed session. */
    const val A_OVERRIDE_ID = 9301L
    const val A_OVERRIDE2_ID = 9302L
    const val B_ONLY_OVERRIDE_ID = 9401L
    const val B_ONLY_OVERRIDE2_ID = 9402L

    /** Explicit message ids (V17), far from the sequence. */
    const val B_ONLY_MESSAGE_ID = 8102L

    /** Explicit coach action ids (V26, ADR 0025): each user's food card and profile card on their answer. */
    const val A_ACTION_FOOD_ID = 9101L
    const val A_ACTION_PROFILE_ID = 9102L
    const val B_ONLY_ACTION_ID = 9201L
    const val B_ONLY_ACTION2_ID = 9202L

    /** Explicit focus and workout ids (V28, ADR 0026): each user's focus and workout; A's second workout is the one the delete case removes. */
    const val A_FOCUS_ID = 9301L
    const val B_ONLY_FOCUS_ID = 9302L
    const val A_TEMPLATE_ID = 9401L
    const val B_ONLY_TEMPLATE_ID = 9402L
    const val A_TEMPLATE2_ID = 9403L

    /** Explicit manual workout ids (V47, ADR 0033 section 5.5): A's, whose title is "A-manual-title", and B's, whose title is "B-secret-title". */
    const val A_MANUAL_ID = 9501L
    const val B_ONLY_MANUAL_ID = 9502L

    /** Explicit own-category ids (V51, ADR 0034 section 4.4): A's "A-walk" and B's "B-secret-cat"; and each user's seeded moment (B's is on B's category). */
    const val A_CATEGORY_ID = 9601L
    const val B_ONLY_CATEGORY_ID = 9602L
    val A_MOMENT_ID: java.util.UUID = java.util.UUID.fromString("a0a0a0a0-0000-4000-8000-00000000a601")
    val B_MOMENT_ID: java.util.UUID = java.util.UUID.fromString("b0b0b0b0-0000-4000-8000-00000000b601")
    val UNKNOWN_MOMENT_ID: java.util.UUID = java.util.UUID.fromString("c0c0c0c0-0000-4000-8000-00000000c601")

    /** V73 (ADR 0034 section 20), all of YESTERDAY: A's open nap question; B's open one, one put aside (over A's nap) and an answered one. */
    val A_QUESTION_ID: java.util.UUID = java.util.UUID.fromString("a0a0a0a0-0000-4000-8000-00000000a701")
    val B_QUESTION_ID: java.util.UUID = java.util.UUID.fromString("b0b0b0b0-0000-4000-8000-00000000b701")
    val B_NOTHING_ID: java.util.UUID = java.util.UUID.fromString("b0b0b0b0-0000-4000-8000-00000000b702")
    val B_ANSWERED_ID: java.util.UUID = java.util.UUID.fromString("b0b0b0b0-0000-4000-8000-00000000b703")

    /**
     * ADR 0031 (V36): each user's push device, both on the same endpoint (a dead loopback port: a test push fails, never reaches a
     * service), with a valid P-256 key so that a push gets as far as the network.
     */
    const val A_DEVICE_ID = 9601L
    const val B_ONLY_DEVICE_ID = 9602L
    const val SHARED_ENDPOINT = "http://127.0.0.1:9/push/shared-endpoint"
    val BROWSER_KEY: String = dev.opencoach.app.push.Base64Url.encode(
        dev.opencoach.app.push.P256.encode(dev.opencoach.app.push.P256.generate().public as java.security.interfaces.ECPublicKey),
    )
    val BROWSER_AUTH: String = dev.opencoach.app.push.Base64Url.encode(ByteArray(16) { 1 })

    /** Explicit food entry ids (V21): each user's quick entry of YESTERDAY. */
    const val A_FOOD_ID = 801L
    const val B_ONLY_FOOD_ID = 802L

    /** Explicit own product ids (V41), the quick entry's id plus [OWN_ID_OFFSET], and each user's own barcode (ADR 0022 F28). */
    const val OWN_ID_OFFSET = 10L

    /** Explicit saved meal ids (V60, ADR 0022 F36): the quick entry's id plus [MEAL_ID_OFFSET]; the item's id is the meal's plus one. */
    const val MEAL_ID_OFFSET = 20L
    const val A_MEAL_ID = A_FOOD_ID + MEAL_ID_OFFSET
    const val B_ONLY_MEAL_ID = B_ONLY_FOOD_ID + MEAL_ID_OFFSET
    const val A_OWN_ID = A_FOOD_ID + OWN_ID_OFFSET
    const val B_ONLY_OWN_ID = B_ONLY_FOOD_ID + OWN_ID_OFFSET
    const val A_OWN_BARCODE = "6000000000011"
    const val B_OWN_BARCODE = "6000000000028"

    const val BENCH = "BENCH_PRESS.DUMBBELL_BENCH_PRESS"
    const val DEADLIFT = "DEADLIFT.ROMANIAN_DEADLIFT"
    const val SHARED_ADVICE = "ADD_WEIGHT:$BENCH:$SHARED_STRENGTH_ID"
    const val B_ONLY_ADVICE = "ADD_WEIGHT:$DEADLIFT:$B_ONLY_STRENGTH_ID"
    const val STRETCH = "Overhead_Stretch"

    private val SHARED_MOMENT_AT: Instant = Instant.parse("2026-11-16T15:10:00Z")
    private val A_MOMENT_AT: Instant = Instant.parse("2026-11-16T13:00:00Z")
    private val B_MOMENT_AT: Instant = Instant.parse("2026-11-16T11:00:00Z")
    val SHARED_MOMENT = "RECOVERY-${SHARED_MOMENT_AT.epochSecond}"
    val A_ONLY_MOMENT = "NAP-${A_MOMENT_AT.epochSecond}"
    val B_ONLY_MOMENT = "NAP-${B_MOMENT_AT.epochSecond}"

    /** Strings only B's data contains. */
    val B_MARKERS = arrayOf("B-ride", "B-swim", "B-gym", "ROMANIAN_DEADLIFT", "B-calendar", "B-mealie", "B-plan", "B-soup", "B-why", "B-goal", "B-model", "B-provider", "B-question", "B-answer", "B-quick-food", "B-garmin-food", "B-recipe", "B-fixed", "B-focus", "B-template", "B-step", "B-portion-food", "B-phone", "B-feel-note", "B-own-product", "B-brand", "B-secret-title", B_OWN_BARCODE, "\"threshold\":35", "B-secret-cat", "B-saved-meal")

    private val SYNCED: OffsetDateTime = OffsetDateTime.parse("2026-11-17T07:30:00Z")

    /** B's feedback row with a screenshot (ADR 0032): its id and bytes. */
    val B_FEEDBACK_ROW: java.util.UUID = java.util.UUID.fromString("b0b0b0b0-0000-4000-8000-00000000b001")
    val B_FEEDBACK_SHOT: ByteArray = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0x42, 0x42)

    private fun at(text: String): OffsetDateTime = OffsetDateTime.parse(text)

    private fun question(o: JdbcTemplate, u: Long, id: java.util.UUID, kind: String, start: String, end: String, status: String) {
        o.update(
            "INSERT INTO energy_question (user_id, id, local_date, kind, start_at, end_at, status, nothing_at, shown_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            u, id, YESTERDAY, kind, at(start), at(end), status, SYNCED.takeIf { status == "NOTHING" }, SYNCED, SYNCED,
        )
    }

    fun seedA(o: JdbcTemplate, u: Long) {
        wellness(
            o, u, steps = YESTERDAY to 1111, otherSteps = A_ONLY_DAY to 1112, sleepScore = 81, hrv = YESTERDAY to 60, highest = 90, lowest = 10,
            level = 70, stress = 30, vo2 = 50.4, fitnessAge = 35.0, zoneFloor = 100, dayBpm = 61,
        )
        o.update(
            "INSERT INTO body_battery_event (user_id, calendar_date, event_type, start_utc, duration_s, impact) VALUES (?, ?, 'RECOVERY', ?, 3000, 12)",
            u, YESTERDAY, SHARED_MOMENT_AT.atOffset(ZoneOffset.UTC),
        )
        o.update(
            "INSERT INTO body_battery_event (user_id, calendar_date, event_type, start_utc, duration_s, impact) VALUES (?, ?, 'NAP', ?, 1800, 5)",
            u, YESTERDAY, A_MOMENT_AT.atOffset(ZoneOffset.UTC),
        )
        activity(o, u, SHARED_ID, "A-run", "running", at("2026-11-16T17:00:00Z"), load = 100.0, route = 52.0, bpm = 140)
        activity(o, u, A_ONLY_ID, "A-walk", "walking", at("2026-11-14T10:00:00Z"), load = 10.0, route = null, bpm = null)
        strength(o, u, SHARED_STRENGTH_ID, "A-gym", "BENCH_PRESS", "DUMBBELL_BENCH_PRESS")

        o.update(
            "INSERT INTO sync_state (user_id, stream, oldest_synced_date, newest_synced_date, last_attempt_at, last_success_at) VALUES (?, 'DAILY_SUMMARY', ?, ?, ?, ?)",
            u, A_ONLY_DAY, YESTERDAY, SYNCED, SYNCED,
        )
        o.update(
            "INSERT INTO sync_run (user_id, trigger, status, started_at, finished_at) VALUES (?, 'SCHEDULED', 'SUCCEEDED', ?, ?)",
            u, at("2026-11-17T07:00:00Z"), SYNCED,
        )
        o.update("INSERT INTO garmin_connection (user_id, key_set_at) VALUES (?, ?)", u, at("2026-11-01T00:00:00Z"))
        // ADR 0033 V47 (O2): A's own manual workout (a manual workout stays after a Garmin is connected); B's is "B-secret-title".
        o.update(
            "INSERT INTO manual_workout (user_id, id, workout_date, kind, title, minutes, intensity, distance_km, plan_item, created_at, updated_at) " +
                "VALUES (?, ?, ?, 'RUN', 'A-manual-title', 30, 'EASY', 4.5, NULL, ?, ?)",
            // 2026-08-01 is before the eight Verloop weeks, so the byte-identical status capture of the code before ADR 0033 stays valid.
            u, A_MANUAL_ID, java.time.LocalDate.parse("2026-08-01"), SYNCED, SYNCED,
        )
        // ADR 0034 V51 (E4): A's own category, a moment on it and yesterday's fatigue check (level 2, no over-limit answer).
        o.update("INSERT INTO energy_category (user_id, id, name, icon, created_at, updated_at) VALUES (?, ?, 'A-walk', 'WALK', ?, ?)", u, A_CATEGORY_ID, SYNCED, SYNCED)
        o.update(
            "INSERT INTO energy_moment (user_id, id, local_date, at, own_category, minutes, created_at, updated_at) VALUES (?, ?, '2026-11-17', ?, ?, 20, ?, ?)",
            u, A_MOMENT_ID, SYNCED, A_CATEGORY_ID, SYNCED, SYNCED,
        )
        o.update("INSERT INTO fatigue_check (user_id, calendar_date, level, over_limit, answered_at, updated_at) VALUES (?, '2026-11-16', 2, NULL, ?, ?)", u, SYNCED, SYNCED)
        // ADR 0035 V53: A's battery answers of 2026-11-16 (the same date as B's): one answer, over-limit not answered.
        o.update("INSERT INTO energy_battery_day (user_id, calendar_date, over_limit, created_at, updated_at) VALUES (?, '2026-11-16', NULL, ?, ?)", u, SYNCED, SYNCED)
        o.update("INSERT INTO energy_battery_answer (user_id, calendar_date, item, answer, answered_at) VALUES (?, '2026-11-16', 'BODY_STRENGTH', 2, ?)", u, SYNCED)
        question(o, u, A_QUESTION_ID, "NAP", "2026-11-16T13:00:00Z", "2026-11-16T13:30:00Z", "OPEN")
        // ADR 0035 V75: A's one row of something small, opened yesterday (so not served today: 2026-11-17 is the fixed clock's date).
        o.update("INSERT INTO energy_exercise (user_id, offered_on, part, number, state, updated_at) VALUES (?, '2026-11-16', 'BODY', 2, 'OPENED', ?)", u, SYNCED)
        weight(o, u, baseKg = 84.0, goal = 80_000.0)
        food(o, u, "A", kcal = 1800, quickId = A_FOOD_ID)
        integrations(o, u, "A", A_FEED_ID)
        coach(o, u, "A", 8001L)
        planning(o, u, "A", enabled = false, accepted = A_PLAN_ID, draft = A_DRAFT_ID, draftWeek = "2026-11-30", workout = A_WORKOUT_ID, workout2 = A_WORKOUT2_ID, draftWorkout = A_DRAFT_WORKOUT_ID, meal = 801, proposal = A_PROPOSAL_ID, proposal2 = A_PROPOSAL2_ID)
        builder(o, u, "A", focus = A_FOCUS_ID, template = A_TEMPLATE_ID, template2 = A_TEMPLATE2_ID, plannedWorkout = A_WORKOUT2_ID)
        overrides(o, u, "A", A_OVERRIDE_ID, A_OVERRIDE2_ID)
        o.update(
            "INSERT INTO push_subscription (user_id, id, endpoint, p256dh, auth, label, origin, created_at) VALUES (?, ?, ?, ?, ?, 'A-phone', NULL, ?)",
            u, A_DEVICE_ID, SHARED_ENDPOINT, BROWSER_KEY, BROWSER_AUTH, SYNCED,
        )
        o.update("INSERT INTO daily_progress (user_id, calendar_date, observed_at, steps, stress_avg) VALUES (?, ?, ?, 400, 33)", u, YESTERDAY, at("2026-11-16T09:00:00Z"))
        o.update("INSERT INTO morning_checkin (user_id, calendar_date, energy, created_at, updated_at) VALUES (?, ?, 3, ?, ?)", u, YESTERDAY, SYNCED, SYNCED)
        bodyLog(o, u, YESTERDAY, "knee-left", "SORE", "MILD", null)
        journal(o, u, YESTERDAY, "SAUNA", "{}")
        o.update(
            "INSERT INTO exercise_done (user_id, calendar_date, exercise_id, part, created_journal, created_at) VALUES (?, ?, ?, 'knee-left', false, ?)",
            u, YESTERDAY, STRETCH, SYNCED,
        )
    }

    fun seedB(o: JdbcTemplate, u: Long) {
        wellness(
            o, u, steps = YESTERDAY to 2222, otherSteps = B_ONLY_DAY to 5555, sleepScore = 42, hrv = B_ONLY_DAY to 99, highest = 40, lowest = 3,
            level = 20, stress = 77, vo2 = 30.2, fitnessAge = 55.0, zoneFloor = 90, dayBpm = 99,
        )
        o.update(
            "INSERT INTO vo2_max (user_id, calendar_date, sport, value, precise_value, raw, synced_at) VALUES (?, ?, 'CYCLING', 28.0, 28.1, '{}', ?)",
            u, B_ONLY_DAY, SYNCED,
        )
        o.update(
            "INSERT INTO body_battery_event (user_id, calendar_date, event_type, start_utc, duration_s, impact) VALUES (?, ?, 'RECOVERY', ?, 3000, 12)",
            u, YESTERDAY, SHARED_MOMENT_AT.atOffset(ZoneOffset.UTC),
        )
        o.update(
            "INSERT INTO body_battery_event (user_id, calendar_date, event_type, start_utc, duration_s, impact) VALUES (?, ?, 'NAP', ?, 1800, 4)",
            u, YESTERDAY, B_MOMENT_AT.atOffset(ZoneOffset.UTC),
        )
        activity(o, u, SHARED_ID, "B-ride", "cycling", at("2026-11-16T19:00:00Z"), load = 300.0, route = 10.0, bpm = 99)
        activity(o, u, B_ONLY_ID, "B-swim", "swimming", at("2026-11-12T10:00:00Z"), load = 20.0, route = null, bpm = 111)
        strength(o, u, SHARED_STRENGTH_ID, "B-gym", "BENCH_PRESS", "DUMBBELL_BENCH_PRESS")
        strength(o, u, B_ONLY_STRENGTH_ID, "B-gym", "DEADLIFT", "ROMANIAN_DEADLIFT")
        weight(o, u, baseKg = 99.0, goal = 90_000.0)
        food(o, u, "B", kcal = 2900, quickId = B_ONLY_FOOD_ID)
        integrations(o, u, "B", B_ONLY_FEED_ID)
        deviceSource(o, u)
        coach(o, u, "B", B_ONLY_MESSAGE_ID - 1)
        planning(o, u, "B", enabled = true, accepted = B_ONLY_PLAN_ID, draft = B_ONLY_DRAFT_ID, draftWeek = "2026-11-23", workout = B_ONLY_WORKOUT_ID, workout2 = 706, draftWorkout = 703, meal = 802, proposal = B_ONLY_PROPOSAL_ID, proposal2 = 904)
        overrides(o, u, "B", B_ONLY_OVERRIDE_ID, B_ONLY_OVERRIDE2_ID)
        // ADR 0031: B's settings, device on the shared endpoint, a ledger row and feels on the shared and the B-only activity.
        o.update(
            "INSERT INTO notification_settings (user_id, enabled, weigh_cadence, daily_cap, language, paused_until, updated_at) VALUES (?, true, 'WEEKLY', 1, 'en', ?, ?)",
            u, at("2026-11-20T07:00:00Z"), SYNCED,
        )
        o.update(
            "INSERT INTO push_subscription (user_id, id, endpoint, p256dh, auth, label, origin, created_at) VALUES (?, ?, ?, ?, ?, 'B-phone', 'https://b.example', ?)",
            u, B_ONLY_DEVICE_ID, SHARED_ENDPOINT, BROWSER_KEY, BROWSER_AUTH, SYNCED,
        )
        o.update("INSERT INTO notification_sent (user_id, type, subject, sent_at, local_date) VALUES (?, 'WORKOUT', '7', ?, ?)", u, SYNCED, TODAY)
        o.update("INSERT INTO activity_feel (user_id, activity_id, feel, note, updated_at) VALUES (?, ?, 'HARD', 'B-feel-note', ?)", u, SHARED_ID, SYNCED)
        o.update("INSERT INTO activity_feel (user_id, activity_id, feel, note, updated_at) VALUES (?, ?, 'GOOD', NULL, ?)", u, B_ONLY_ID, SYNCED)
        builder(o, u, "B", focus = B_ONLY_FOCUS_ID, template = B_ONLY_TEMPLATE_ID, template2 = null, plannedWorkout = 706)

        for ((stream, error) in listOf("DAILY_SUMMARY" to null, "SLEEP" to "Forbidden")) {
            o.update(
                "INSERT INTO sync_state (user_id, stream, oldest_synced_date, newest_synced_date, last_attempt_at, last_success_at, last_error) VALUES (?, ?, ?, ?, ?, ?, ?)",
                u, stream, B_ONLY_DAY, TODAY, SYNCED, SYNCED, error,
            )
        }
        o.update(
            "INSERT INTO sync_run (user_id, trigger, status, started_at, finished_at) VALUES (?, 'MANUAL', 'PARTIAL', ?, ?)",
            u, at("2026-11-17T07:40:00Z"), at("2026-11-17T07:50:00Z"),
        )
        o.update(
            "INSERT INTO sync_run (user_id, trigger, status, started_at, finished_at, error) VALUES (?, 'SCHEDULED', 'FAILED', ?, ?, 'Unauthorized')",
            u, at("2026-11-16T07:40:00Z"), at("2026-11-16T07:41:00Z"),
        )
        o.update(
            "INSERT INTO garmin_connection (user_id, key_set_at, expires_on, rejected_at, rejected_reason) VALUES (?, ?, ?, ?, 'Garmin rejected the key')",
            u, at("2026-10-01T00:00:00Z"), LocalDate.parse("2027-01-01"), at("2026-11-16T00:00:00Z"),
        )
        o.update("INSERT INTO daily_progress (user_id, calendar_date, observed_at, steps, stress_avg) VALUES (?, ?, ?, 900, 77)", u, YESTERDAY, at("2026-11-16T09:00:00Z"))
        o.update("INSERT INTO daily_progress (user_id, calendar_date, observed_at, steps, stress_avg) VALUES (?, ?, ?, 300, 66)", u, TODAY, at("2026-11-17T07:00:00Z"))
        o.update("INSERT INTO morning_checkin (user_id, calendar_date, energy, created_at, updated_at) VALUES (?, ?, 5, ?, ?)", u, TODAY, SYNCED, SYNCED)
        o.update("INSERT INTO morning_checkin (user_id, calendar_date, energy, created_at, updated_at) VALUES (?, ?, 1, ?, ?)", u, YESTERDAY, SYNCED, SYNCED)
        bodyLog(o, u, TODAY, "lower-back", "PAIN", "BAD", null)
        bodyLog(o, u, TODAY, "abs", "STIFF", "MILD", null)
        bodyLog(o, u, YESTERDAY, "knee-left", "PAIN", "BAD", null)
        bodyLog(o, u, TODAY, "knee-left", null, null, "WORSE")
        bodyLog(o, u, YESTERDAY, "hamstring-outer-left", "SORE", "MODERATE", null)
        journal(o, u, TODAY, "SAUNA", "{}")
        journal(o, u, TODAY, "TRAVEL", "{}")
        journal(o, u, TODAY, "STRETCHING", "{lower-back,abs}")
        journal(o, u, YESTERDAY, "ALCOHOL", "{}")
        o.update(
            "INSERT INTO journal_moment (user_id, moment_id, calendar_date, status, item, reason, created_at, updated_at) VALUES (?, ?, ?, 'DISMISSED', NULL, 'NAP', ?, ?)",
            u, SHARED_MOMENT, YESTERDAY, SYNCED, SYNCED,
        )
        o.update(
            "INSERT INTO journal_moment (user_id, moment_id, calendar_date, status, item, reason, created_at, updated_at) VALUES (?, ?, ?, 'LABELLED', 'SAUNA', NULL, ?, ?)",
            u, B_ONLY_MOMENT, YESTERDAY, SYNCED, SYNCED,
        )
        for ((key, sets) in listOf(BENCH to 3, DEADLIFT to 5)) {
            o.update(
                "INSERT INTO strength_exercise_setting (user_id, exercise_key, rep_low, rep_high, sets, step_kg, updated_at) VALUES (?, ?, 5, 6, ?, 5.0, ?)",
                u, key, sets, SYNCED,
            )
        }
        o.update("INSERT INTO strength_advice_state (user_id, advice_id, state, decided_at) VALUES (?, ?, 'DISMISSED', ?)", u, SHARED_ADVICE, SYNCED)
        o.update("INSERT INTO strength_advice_state (user_id, advice_id, state, decided_at) VALUES (?, ?, 'DONE', ?)", u, B_ONLY_ADVICE, SYNCED)
        // ADR 0015 K15: B pins the shared exercise and its own; A pins nothing (A's overview must show no pin, A cannot pin B's deadlift).
        for (key in listOf(BENCH, DEADLIFT)) o.update("INSERT INTO strength_pin (user_id, exercise_key, pinned_at) VALUES (?, ?, ?)", u, key, SYNCED)
        // ADR 0032: B has sent 5 feedbacks today (B is at the daily limit; A's count must not see them), one with a screenshot.
        for (i in 1..5) {
            o.update(
                "INSERT INTO feedback (user_id, id, created_at, issue_number, screenshot) VALUES (?, ?, ?, ?, ?)",
                u, if (i == 1) B_FEEDBACK_ROW else java.util.UUID.randomUUID(), SYNCED, 100 + i, if (i == 1) B_FEEDBACK_SHOT else null,
            )
        }
        // ADR 0033 V46: B is mid-flow (step FUNCTIONS, answered "Nee") with Eten and Gewicht off; the endpoints of O1 add their own cases.
        o.update("INSERT INTO user_onboarding (user_id, step, garmin_answer, updated_at) VALUES (?, 'FUNCTIONS', 'NO', ?)", u, SYNCED)
        o.update(
            "INSERT INTO user_functions (user_id, week_on, food_on, weight_on, defaults_from, fixed_at, updated_at) VALUES (?, true, false, false, 'PLAIN', ?, ?)",
            u, SYNCED, SYNCED,
        )
        // ADR 0034 V50: B has the current consent, answered "yes" to the medication question, threshold 35, Energie on, the large text and the start screen Energie.
        o.update("INSERT INTO energy_settings (user_id, consent_version, consent_at, heart_rate_medication, threshold, updated_at) VALUES (?, 'energie-2', ?, true, 35, ?)", u, SYNCED, SYNCED)
        o.update("INSERT INTO user_display (user_id, large_text, start_screen, colour_mode, accent, updated_at) VALUES (?, true, 'ENERGY', 'DARK', 'FLARE', ?)", u, SYNCED)
        o.update("UPDATE user_functions SET energy_on = true, energy_chosen = true WHERE user_id = ?", u)
        // ADR 0051 V70: B said yes to "Hulp bij plannen" (after being asked on Friday 6 Nov); A's writes never touch it.
        o.update("UPDATE user_functions SET planning_on = true, planning_chosen_at = ?, planning_asked_on = DATE '2026-11-06' WHERE user_id = ?", SYNCED, u)
        // ADR 0049 V62: B keeps 24 months of history and 3 of chats, and has one day, one workout and one message older than 12 and 3 months (all outside the windows of the reads).
        o.update("INSERT INTO data_retention (user_id, history_months, chat_months, updated_at) VALUES (?, 24, 3, ?)", u, SYNCED)
        // ADR 0046 V65: B has chosen routes off (A, the owner of the migrated database, has them on).
        o.update("INSERT INTO route_settings (user_id, routes, updated_at) VALUES (?, false, ?)", u, SYNCED)
        o.update(
            "INSERT INTO journal_entry (user_id, calendar_date, item, parts, source, created_at, updated_at) VALUES (?, DATE '2024-05-05', 'SAUNA', ARRAY[]::text[], 'USER', ?, ?)",
            u, SYNCED, SYNCED,
        )
        o.update(
            "INSERT INTO manual_workout (user_id, id, workout_date, kind, title, minutes, intensity, distance_km, plan_item, created_at, updated_at) " +
                "VALUES (?, 990001, DATE '2024-05-05', 'RUN', 'B-old-title', 30, 'EASY', 4.5, NULL, ?, ?)",
            u, SYNCED, SYNCED,
        )
        o.update("INSERT INTO coach_message (user_id, id, role, text, created_at) VALUES (?, 990002, 'USER', 'B-old-question', ?)", u, OffsetDateTime.parse("2026-01-01T10:00:00Z"))
        // ADR 0034 V51 (E4): B's own category "B-secret-cat", a 90 minute moment on it (B_MOMENT_ID) and a level 5 check "over the limit" for 16 November.
        o.update("INSERT INTO energy_category (user_id, id, name, icon, created_at, updated_at) VALUES (?, ?, 'B-secret-cat', 'STAR', ?, ?)", u, B_ONLY_CATEGORY_ID, SYNCED, SYNCED)
        o.update(
            "INSERT INTO energy_moment (user_id, id, local_date, at, own_category, minutes, created_at, updated_at) VALUES (?, ?, '2026-11-17', ?, ?, 90, ?, ?)",
            u, B_MOMENT_ID, SYNCED, B_ONLY_CATEGORY_ID, SYNCED, SYNCED,
        )
        o.update("INSERT INTO fatigue_check (user_id, calendar_date, level, over_limit, answered_at, updated_at) VALUES (?, '2026-11-16', 5, true, ?, ?)", u, SYNCED, SYNCED)
        // ADR 0035 V53: B's battery answers of 2026-11-16: two answers and "over the limit".
        o.update("INSERT INTO energy_battery_day (user_id, calendar_date, over_limit, created_at, updated_at) VALUES (?, '2026-11-16', true, ?, ?)", u, SYNCED, SYNCED)
        o.update("INSERT INTO energy_battery_answer (user_id, calendar_date, item, answer, answered_at) VALUES (?, '2026-11-16', 'BODY_STRENGTH', 4, ?)", u, SYNCED)
        o.update("INSERT INTO energy_battery_answer (user_id, calendar_date, item, answer, answered_at) VALUES (?, '2026-11-16', 'MIND_CLEAR', 3, ?)", u, SYNCED)
        question(o, u, B_QUESTION_ID, "REST", "2026-11-16T15:10:00Z", "2026-11-16T16:00:00Z", "OPEN")
        // ADR 0035 V75: B's one row of something small, offered today: A naming the same part and number must find nothing of it.
        o.update("INSERT INTO energy_exercise (user_id, offered_on, part, number, state, updated_at) VALUES (?, '2026-11-17', 'MIND', 3, 'OFFERED', ?)", u, SYNCED)
        question(o, u, B_NOTHING_ID, "NAP", "2026-11-16T13:00:00Z", "2026-11-16T13:30:00Z", "NOTHING")
        question(o, u, B_ANSWERED_ID, "NAP", "2026-11-16T11:00:00Z", "2026-11-16T11:30:00Z", "ANSWERED")
        // ADR 0033 V47: B has entered a weight, a workout and body data by hand; the O2 endpoints add their own cases. A has no manual weigh-in and no
        // body data, and one manual workout of its own (A_MANUAL_ID, seeded with A's data above).
        o.update("INSERT INTO manual_weigh_in (user_id, calendar_date, weight_kg, entered_at) VALUES (?, ?, 81.4, ?)", u, YESTERDAY, SYNCED)
        o.update(
            "INSERT INTO manual_workout (user_id, id, workout_date, kind, title, minutes, intensity, distance_km, plan_item, created_at, updated_at) " +
                "VALUES (?, ?, ?, 'RUN', 'B-secret-title', 35, 'NORMAL', 5.2, NULL, ?, ?)",
            u, B_ONLY_MANUAL_ID, YESTERDAY, SYNCED, SYNCED,
        )
        o.update("INSERT INTO body_profile (user_id, height_cm, birth_year, sex, activity, updated_at) VALUES (?, 178, 1988, 'UNSAID', 'SITTING', ?)", u, SYNCED)
        for (part in listOf("lower-back", "abs")) {
            o.update(
                "INSERT INTO exercise_done (user_id, calendar_date, exercise_id, part, created_journal, created_at) VALUES (?, ?, ?, ?, true, ?)",
                u, TODAY, STRETCH, part, SYNCED,
            )
        }
    }

    @Suppress("LongParameterList")
    private fun wellness(
        o: JdbcTemplate, u: Long, steps: Pair<LocalDate, Int>, otherSteps: Pair<LocalDate, Int>, sleepScore: Int, hrv: Pair<LocalDate, Int>,
        highest: Int, lowest: Int, level: Int, stress: Int, vo2: Double, fitnessAge: Double, zoneFloor: Int, dayBpm: Int,
    ) {
        for ((day, n) in listOf(steps, otherSteps)) {
            o.update(
                "INSERT INTO daily_summary (user_id, calendar_date, steps, resting_heart_rate, stress_avg, raw, synced_at) VALUES (?, ?, ?, 50, ?, '{}', ?)",
                u, day, n, stress, SYNCED,
            )
        }
        val wake = at("2026-11-16T06:30:00Z")
        o.update(
            "INSERT INTO sleep (user_id, calendar_date, score_overall, sleep_seconds, sleep_end, first_synced_at, raw, synced_at) VALUES (?, ?, ?, 27000, ?, ?, '{}', ?)",
            u, YESTERDAY, sleepScore, wake, wake, SYNCED,
        )
        o.update(
            "INSERT INTO hrv (user_id, calendar_date, last_night_avg, status, raw, synced_at) VALUES (?, ?, ?, 'BALANCED', '{}', ?)",
            u, hrv.first, hrv.second, SYNCED,
        )
        o.update(
            "INSERT INTO body_battery (user_id, calendar_date, highest, lowest, raw, synced_at) VALUES (?, ?, ?, ?, '{}', ?)",
            u, YESTERDAY, highest, lowest, SYNCED,
        )
        o.update("INSERT INTO body_battery_sample (user_id, calendar_date, ts, level) VALUES (?, ?, ?, ?)", u, YESTERDAY, wake, level)
        o.update(
            "INSERT INTO stress (user_id, calendar_date, overall_stress_level, raw, synced_at) VALUES (?, ?, ?, '{}', ?)",
            u, YESTERDAY, stress, SYNCED,
        )
        o.update(
            "INSERT INTO vo2_max (user_id, calendar_date, sport, value, precise_value, raw, synced_at) VALUES (?, ?, 'GENERIC', ?, ?, '{}', ?)",
            u, YESTERDAY, Math.round(vo2).toDouble(), vo2, SYNCED,
        )
        val sampleMs = Instant.parse("2026-11-16T14:05:00Z").toEpochMilli()
        o.update(
            "INSERT INTO daily_heart_rate (user_id, calendar_date, raw, synced_at) VALUES (?, ?, ?::jsonb, ?)",
            u, YESTERDAY, """{"heartRateValues":[[$sampleMs,$dayBpm]]}""", SYNCED,
        )
        o.update(
            "INSERT INTO fitness_age (user_id, calendar_date, fitness_age, chronological_age, achievable_fitness_age, raw, synced_at) VALUES (?, ?, ?, 40, 30.0, '{}', ?)",
            u, YESTERDAY, fitnessAge, SYNCED,
        )
        o.update(
            """
            INSERT INTO heart_rate_zones (user_id, sport, zone1_floor, zone2_floor, zone3_floor, zone4_floor, zone5_floor, raw, synced_at)
            VALUES (?, 'DEFAULT', ?, ?, ?, ?, ?, '{}', ?)
            """.trimIndent(),
            u, zoneFloor, zoneFloor + 20, zoneFloor + 40, zoneFloor + 60, zoneFloor + 80, SYNCED,
        )
    }

    /** A synced activity with its FIT file; [route] is the latitude of its one route point, [bpm] its one HR sample. */
    @Suppress("LongParameterList")
    private fun activity(o: JdbcTemplate, u: Long, id: Long, name: String, type: String, start: OffsetDateTime, load: Double, route: Double?, bpm: Int?) {
        o.update(
            """
            INSERT INTO activity (user_id, activity_id, name, type_key, start_time, start_time_local, duration_seconds, training_load,
                                  summary_raw, summary_synced_at, detail_status, detail_synced_at, file_status, route_status, strength_status)
            VALUES (?, ?, ?, ?, ?, ?, 3600, ?, '{}', ?, 'DONE', ?, 'DONE', ?, 'NONE')
            """.trimIndent(),
            u, id, name, type, start, LocalDateTime.ofInstant(start.toInstant(), ZoneOffset.UTC), load, SYNCED, SYNCED,
            if (route == null) "NONE" else "DONE",
        )
        o.update("INSERT INTO activity_file (user_id, activity_id, fit, stored_at) VALUES (?, ?, ?, ?)", u, id, byteArrayOf(id.toByte(), 1), SYNCED)
        if (bpm != null) {
            o.update("INSERT INTO activity_heart_rate_sample (user_id, activity_id, ts, bpm) VALUES (?, ?, ?, ?)", u, id, start.plusMinutes(10), bpm)
        }
        if (route != null) {
            o.update("INSERT INTO activity_route_point (user_id, activity_id, seq, ts, lat, lon) VALUES (?, ?, 0, ?, ?, ?)", u, id, start, route, route)
        }
    }

    /** A strength session two days ago: three sets of 12 x 30 kg of one exercise (so ADD_WEIGHT advice for it), and its plan step. */
    private fun strength(o: JdbcTemplate, u: Long, id: Long, name: String, category: String, exercise: String) {
        o.update(
            """
            INSERT INTO activity (user_id, activity_id, name, type_key, start_time, start_time_local, duration_seconds, summary_raw,
                                  summary_synced_at, detail_status, detail_synced_at, file_status, route_status, strength_status)
            VALUES (?, ?, ?, 'strength_training', '2026-11-15T18:00:00Z', '2026-11-15T18:00:00', 1800, '{}', ?, 'DONE', ?, 'DONE', 'NONE', 'DONE')
            """.trimIndent(),
            u, id, name, SYNCED, SYNCED,
        )
        o.update(
            "INSERT INTO strength_workout_step (user_id, activity_id, step_index, workout_name, category, exercise_name, target_reps) VALUES (?, ?, 0, ?, ?, ?, 12)",
            u, id, name, category, exercise,
        )
        for (seq in 0..2) {
            o.update(
                "INSERT INTO strength_set (user_id, activity_id, seq, category, exercise_name, reps, weight_kg, duration_seconds, step_index) VALUES (?, ?, ?, ?, ?, 12, 30, 30, NULL)",
                u, id, seq, category, exercise,
            )
        }
    }

    /** One row in each V15 table (ADR 0021 section 8): secrets are opaque bytes here, the app never reads them in these tests. */
    private fun integrations(o: JdbcTemplate, u: Long, who: String, feedId: Long) {
        o.update(
            "INSERT INTO integration_secret (user_id, kind, ref, ciphertext, nonce, created_at) VALUES (?, 'CALENDAR_FEED', ?, ?, ?, ?)",
            u, "$who-feed-secret", "$who-cipher".toByteArray(), ByteArray(12), SYNCED,
        )
        o.update(
            "INSERT INTO integration_secret (user_id, kind, ref, ciphertext, nonce, created_at) VALUES (?, 'MEALIE_TOKEN', ?, ?, ?, ?)",
            u, "$who-mealie-secret", "$who-token-cipher".toByteArray(), ByteArray(12), SYNCED,
        )
        o.update(
            "INSERT INTO calendar_feed (user_id, id, label, secret_ref, status, created_at) VALUES (?, ?, ?, ?, 'OK', ?)",
            u, feedId, "$who-calendar", "$who-feed-secret", SYNCED,
        )
        o.update(
            "INSERT INTO calendar_busy (user_id, feed_id, starts_at, ends_at, all_day) VALUES (?, ?, ?, ?, false)",
            u, feedId, at("2026-11-17T09:00:00Z"), at("2026-11-17T10:00:00Z"),
        )
        o.update(
            "INSERT INTO mealie_connection (user_id, base_url, secret_ref, status, created_at) VALUES (?, ?, ?, 'OK', ?)",
            u, "http://$who-mealie.example", "$who-mealie-secret", SYNCED,
        )
        o.update(
            "INSERT INTO mealie_recipe (user_id, recipe_id, slug, name, tags, raw, synced_at) VALUES (?, ?, ?, ?, '{}', '{}', ?)",
            u, "recipe-$who", "slug-$who", "$who-recipe", SYNCED,
        )
    }

    /** ADR 0023: B's phone as a DEVICE source (no secret) with one busy interval; its install id is the one A's PUT uses too. */
    private fun deviceSource(o: JdbcTemplate, u: Long) {
        o.update(
            "INSERT INTO calendar_feed (user_id, id, label, secret_ref, kind, install_id, status, last_fetched_at, created_at) " +
                "VALUES (?, ?, 'B-calendar-phone', NULL, 'DEVICE', CAST(? AS uuid), 'OK', ?, ?)",
            u, CrossUserData.B_DEVICE_FEED_ID, CrossUserData.SHARED_INSTALL_ID, SYNCED, SYNCED,
        )
        o.update(
            "INSERT INTO calendar_busy (user_id, feed_id, starts_at, ends_at, all_day) VALUES (?, ?, ?, ?, false)",
            u, CrossUserData.B_DEVICE_FEED_ID, at("2026-11-18T09:00:00Z"), at("2026-11-18T10:00:00Z"),
        )
        o.update("INSERT INTO calendar_device_removed (user_id, install_id, removed_at) VALUES (?, CAST(? AS uuid), ?)", u, CrossUserData.B_REMOVED_INSTALL_ID, SYNCED)
    }

    /** One row in each V17 table (ADR 0021 R16, R20.3): a model connection with its sealed key (opaque bytes here), and one question with its answer. */
    private fun coach(o: JdbcTemplate, u: Long, who: String, firstMessageId: Long) {
        o.update(
            "INSERT INTO integration_secret (user_id, kind, ref, ciphertext, nonce, created_at) VALUES (?, 'COACH_KEY', ?, ?, ?, ?)",
            u, "$who-coach-secret", "$who-coach-cipher".toByteArray(), ByteArray(12), SYNCED,
        )
        o.update(
            "INSERT INTO coach_connection (user_id, provider, base_url, model, provider_name, api_key_ref, structured_output, last_check_ok, last_check_at, updated_at) VALUES (?, 'openai-compatible', ?, ?, ?, ?, true, true, ?, ?)",
            u, "http://$who-model.example/v1/", "$who-model", "$who-provider", "$who-coach-secret", SYNCED, SYNCED,
        )
        // ADR 0043 (V59): one answered call per user (counts only); a user's cost is measured from their own rows alone.
        o.update(
            "INSERT INTO coach_model_usage (user_id, recorded_at, purpose, model, input_tokens, output_tokens) VALUES (?, ?, 'CHAT', ?, 4000, 400)",
            u, java.sql.Timestamp.from(SYNCED.toInstant()), "$who-model",
        )
        // ADR 0027 (V31): one READY note per user.
        o.update(
            "INSERT INTO coach_daily_note (user_id, note_date, part_of_day, status, text, written_at) VALUES (?, '2026-11-17', 'MORNING', 'READY', ?, ?)",
            u, "$who-note", SYNCED,
        )
        o.update("INSERT INTO coach_message (user_id, id, role, text, created_at) VALUES (?, ?, 'USER', ?, ?)", u, firstMessageId, "$who-question", SYNCED)
        o.update("INSERT INTO coach_message (user_id, id, role, text, created_at) VALUES (?, ?, 'COACH', ?, ?)", u, firstMessageId + 1, "$who-answer", SYNCED)
        // ADR 0025 (V26): two OPEN cards on the answer, a food log and a profile change; the ids are explicit and far from the sequence.
        val (foodId, profileId) = if (who == "A") A_ACTION_FOOD_ID to A_ACTION_PROFILE_ID else B_ONLY_ACTION_ID to B_ONLY_ACTION2_ID
        o.update(
            "INSERT INTO coach_action (user_id, id, message_id, kind, payload, status, created_at) VALUES (?, ?, ?, 'FOOD_LOG', CAST(? AS jsonb), 'OPEN', ?)",
            u, foodId, firstMessageId + 1,
            """{"date":"2026-11-16","slot":"LUNCH","dropped":0,"items":[{"name":"$who-card-food","amount":20,"unit":"g","kcal":321,"proteinG":null,"carbsG":null,"fatG":null,"portion":{"name":"plakje","grams":10,"ml":null},"count":2}]}""", SYNCED,
        )
        o.update(
            "INSERT INTO coach_action (user_id, id, message_id, kind, payload, status, created_at) VALUES (?, ?, ?, 'PROFILE', CAST(? AS jsonb), 'OPEN', ?)",
            u, profileId, firstMessageId + 1, """{"changes":[{"field":"notes","value":"$who-card-note"}]}""", SYNCED,
        )
    }

    /**
     * One row in each V16 table (ADR 0021 section 8): a profile, an ACCEPTED plan of this week with two workouts, a meal and two
     * OPEN proposals, and a DRAFT of another week with one workout. Titles, goals and reasons carry the user's marker.
     */
    @Suppress("LongParameterList")
    private fun planning(
        o: JdbcTemplate, u: Long, who: String, enabled: Boolean, accepted: Long, draft: Long, draftWeek: String,
        workout: Long, workout2: Long, draftWorkout: Long, meal: Long, proposal: Long, proposal2: Long,
    ) {
        o.update(
            "INSERT INTO coach_profile (user_id, enabled, intake_done, goal_text, weight_goal_kg, fixed_meals, weigh_days, updated_at) " +
                "VALUES (?, ?, true, ?, ?, CAST(? AS jsonb), CAST(? AS smallint[]), ?)",
            u, enabled, "$who-goal", if (who == "A") 79.0 else 66.0,
            // ADR 0022 F15: each user's own fixed meal (SNACK, every day, since before the seeded days) so that the food day and the week merge it.
            """[{"id":"$who-fixed","slot":"SNACK","name":"$who-fixed-meal","since":"2026-11-01","weekdays":["MONDAY","TUESDAY","WEDNESDAY","THURSDAY","FRIDAY","SATURDAY","SUNDAY"],
                 "items":[{"name":"$who-fixed-item","amount":1,"unit":"serving","kcal":100,"proteinG":null,"carbsG":null,"fatG":null}]}]""",
            // ADR 0022 F25: A weighs on Mondays, B every day (both have weigh-ins on the days up to TODAY).
            if (who == "A") "{1}" else "{1,2,3,4,5,6,7}",
            SYNCED,
        )
        o.update(
            "INSERT INTO week_plan (user_id, id, week_start, status, source, focus, mealie_sync, created_at, updated_at, accepted_at) VALUES (?, ?, '2026-11-16', 'ACCEPTED', 'MODEL', ?, 'NONE', ?, ?, ?)",
            u, accepted, "$who-plan-focus", SYNCED, SYNCED, SYNCED,
        )
        o.update(
            "INSERT INTO week_plan (user_id, id, week_start, status, source, focus, mealie_sync, created_at, updated_at) VALUES (?, ?, ?::date, 'DRAFT', 'MODEL', ?, 'NONE', ?, ?)",
            u, draft, draftWeek, "$who-draft-focus", SYNCED, SYNCED,
        )
        // ADR 0051 step 2 (V71): the draft came as the Sunday message, not looked at yet.
        o.update("INSERT INTO week_message (user_id, week_start, kind, plan_id, made_at) VALUES (?, ?::date, 'PROPOSAL', ?, ?)", u, draftWeek, draft, SYNCED)
        o.update(
            "INSERT INTO planned_workout (user_id, id, plan_id, plan_date, kind, title, intensity, start_time, minutes, why) VALUES (?, ?, ?, '2026-11-17', 'RUN', ?, 'NORMAL', '18:00', 45, ?)",
            u, workout, accepted, "$who-plan-run", "$who-why",
        )
        o.update(
            "INSERT INTO planned_workout (user_id, id, plan_id, plan_date, kind, title, intensity, start_time, minutes, why) VALUES (?, ?, ?, '2026-11-18', 'WALK', ?, 'EASY', '12:00', 30, ?)",
            u, workout2, accepted, "$who-plan-walk", "$who-why",
        )
        o.update(
            "INSERT INTO planned_workout (user_id, id, plan_id, plan_date, kind, title, intensity, start_time, minutes, why) VALUES (?, ?, ?, ?::date + 1, 'STRENGTH', ?, 'NORMAL', '07:00', 45, ?)",
            u, draftWorkout, draft, draftWeek, "$who-plan-gym", "$who-why",
        )
        o.update(
            "INSERT INTO planned_meal (user_id, id, plan_id, plan_date, slot, recipe_id, recipe_name, servings) VALUES (?, ?, ?, '2026-11-17', 'DINNER', ?, ?, 2)",
            u, meal, accepted, "recipe-$who", "$who-soup",
        )
        for ((id, workoutId) in listOf(proposal to workout, proposal2 to workout2)) {
            o.update(
                "INSERT INTO coach_proposal (user_id, id, plan_id, workout_id, trigger_id, status, source, change_intensity, why, created_at) VALUES (?, ?, ?, ?, 'T3', 'OPEN', 'FALLBACK', 'EASY', ?, ?)",
                u, id, accepted, workoutId, "$who-why", SYNCED,
            )
        }
    }

    /**
     * ADR 0026 (V28): a focus and a workout of the workout builder per user (A has a second workout, planned on [plannedWorkout], for the
     * delete case). Names, topics and texts carry the user's marker; the ids are explicit and far from the sequences.
     */
    @Suppress("LongParameterList")
    private fun builder(o: JdbcTemplate, u: Long, who: String, focus: Long, template: Long, template2: Long?, plannedWorkout: Long) {
        o.update(
            "INSERT INTO coach_focus (user_id, id, topic, conclusion, status, review_on, created_at) VALUES (?, ?, ?, ?, 'ACTIVE', '2026-11-30', ?)",
            u, focus, "$who-focus-topic", "$who-focus-conclusion", SYNCED,
        )
        val steps = """[{"exerciseId":null,"name":"$who-step","garmin":null,"sets":2,"reps":10,"holdSeconds":null,"durationSeconds":null,"perSide":false,"weightKg":null,"restSeconds":20,"how":"$who-how","why":"$who-step-why"}]"""
        for ((id, name) in listOfNotNull(template to "$who-template", template2?.let { it to "$who-template-2" })) {
            o.update(
                "INSERT INTO workout_template (user_id, id, name, kind, minutes, focus_id, steps, created_at, updated_at) VALUES (?, ?, ?, 'MIXED', 30, ?, CAST(? AS jsonb), ?, ?)",
                u, id, name, focus, steps, SYNCED, SYNCED,
            )
        }
        o.update("UPDATE planned_workout SET workout_id = ? WHERE user_id = ? AND id = ?", template2 ?: template, u, plannedWorkout)
    }

    /** ADR 0025 A15 (V32): a one-off session (EXTRA, title carries the user's marker) and a skipped fixed session per user, ids explicit and far from the sequence. */
    private fun overrides(o: JdbcTemplate, u: Long, who: String, extra: Long, skipped: Long) {
        o.update(
            "INSERT INTO plan_override (user_id, id, on_date, kind, status, session, created_at) VALUES (?, ?, '2026-11-17', 'EXTRA', 'PLANNED', CAST(? AS jsonb), ?)",
            u, extra, """{"kind":"STRENGTH","title":"$who-extra-session","intensity":"NORMAL","start":"16:30","minutes":50}""", SYNCED,
        )
        o.update(
            "INSERT INTO plan_override (user_id, id, on_date, kind, fixed_start, status, created_at) VALUES (?, ?, '2026-11-18', 'FIXED_SKIPPED', '21:00', 'SKIPPED', ?)",
            u, skipped, SYNCED,
        )
    }

    /** Four weigh-ins on the days up to TODAY, [baseKg] falling 0.1 kg a day, and a goal in grams (ADR 0021): every value is the user's own. */
    private fun weight(o: JdbcTemplate, u: Long, baseKg: Double, goal: Double) {
        for (back in 0..3) {
            val day = TODAY.minusDays(back.toLong())
            o.update(
                "INSERT INTO weight_entry (user_id, timestamp_gmt, calendar_date, weight_kg, raw, synced_at) VALUES (?, ?, ?, ?, '{}', ?)",
                u, at("${day}T06:45:00Z"), day, baseKg + back * 0.1, SYNCED,
            )
        }
        o.update("INSERT INTO weight_goal (user_id, goal_grams, category, raw, synced_at) VALUES (?, ?, 'MANUAL', '{}', ?)", u, goal, SYNCED)
    }

    /**
     * Food of one user (ADR 0022): a Garmin item with the logId both users share (the natural key is per user), the user's own
     * quick entry (explicit id [quickId], far from the sequence), Garmin's day totals, the incomplete flag and the stored target
     * of the day. A's entry is on YESTERDAY, B's too; the planned meals of 2026-11-17 are in [planning].
     */
    private fun food(o: JdbcTemplate, u: Long, who: String, kcal: Int, quickId: Long) {
        o.update(
            "INSERT INTO food_entry (user_id, calendar_date, slot, source, external_id, name, kcal, created_at, updated_at, raw) VALUES (?, ?, 'LUNCH', 'GARMIN', 'shared-log', ?, ?, ?, ?, '{}')",
            u, YESTERDAY, "$who-garmin-food", kcal, SYNCED, SYNCED,
        )
        o.update(
            "INSERT INTO food_entry (user_id, id, calendar_date, slot, source, name, kcal, created_at, updated_at) VALUES (?, ?, ?, 'SNACK', 'QUICK', ?, ?, ?, ?)",
            u, quickId, YESTERDAY, "$who-quick-food", kcal / 4, SYNCED, SYNCED,
        )
        // ADR 0022 F15.6: an entry logged from the user's fixed meal (the id points at that user's meal in the coach profile).
        o.update(
            "INSERT INTO food_entry (user_id, calendar_date, slot, source, name, kcal, fixed_meal_id, created_at, updated_at) VALUES (?, ?, 'SNACK', 'PLANNED', ?, 100, ?, ?, ?)",
            u, YESTERDAY, "$who-fixed-meal", "$who-fixed", SYNCED, SYNCED,
        )
        // ADR 0030 (V33): an entry that counts a portion, and the user's memory of what one such portion weighs (the same food key for both: the grams differ).
        o.update(
            "INSERT INTO food_entry (user_id, calendar_date, slot, source, name, amount, unit, kcal, portion_name, portion_count, created_at, updated_at) VALUES (?, ?, 'SNACK', 'ESTIMATE', ?, ?, 'g', 44, 'plakje', 4, ?, ?)",
            u, YESTERDAY, "$who-portion-food", kcal / 180.0, SYNCED, SYNCED,
        )
        o.update("INSERT INTO food_portion_memory (user_id, food_key, portion_name, size, unit, updated_at) VALUES (?, 'shared-food', 'plakje', ?, 'g', ?)", u, kcal / 180.0 / 4, SYNCED)
        // ADR 0022 F28 (V41): the user's own product, with its own barcode (explicit id, far from the sequence); an entry of it, and its snapshot.
        val ownId = quickId + OWN_ID_OFFSET
        val barcode = if (who == "A") A_OWN_BARCODE else B_OWN_BARCODE
        o.update(
            """
            INSERT INTO food_own_product (user_id, id, name, brand, barcode, unit, kcal_per_100, protein_per_100, carbs_per_100, fat_per_100, created_at, updated_at)
            OVERRIDING SYSTEM VALUE VALUES (?, ?, ?, ?, ?, 'g', 400, 10, 60, 14, ?, ?)
            """.trimIndent(),
            u, ownId, "$who-own-product", "$who-brand", barcode, SYNCED, SYNCED,
        )
        o.update(
            """
            INSERT INTO food_entry (user_id, calendar_date, slot, source, name, amount, unit, kcal, own_product_id, own_snapshot, created_at, updated_at)
            VALUES (?, ?, 'SNACK', 'OWN', ?, 50, 'g', 200, ?, CAST(? AS jsonb), ?, ?)
            """.trimIndent(),
            u, YESTERDAY, "$who-own-product", ownId, """{"unit":"g","brand":"$who-brand","per100":{"kcal":400,"proteinG":10,"carbsG":60,"fatG":14,"alcoholG":null}}""", SYNCED, SYNCED,
        )
        // ADR 0022 F36 (V60): one saved meal with one item per user (explicit ids, far from the sequence).
        val mealId = quickId + MEAL_ID_OFFSET
        o.update(
            "INSERT INTO food_saved_meal (user_id, id, name, created_at, updated_at, last_used_at) OVERRIDING SYSTEM VALUE VALUES (?, ?, ?, ?, ?, ?)",
            u, mealId, "$who-saved-meal", SYNCED, SYNCED, SYNCED,
        )
        o.update(
            """
            INSERT INTO food_saved_meal_item (user_id, id, meal_id, position, source, name, amount, unit, kcal, protein_g, carbs_g, fat_g)
            OVERRIDING SYSTEM VALUE VALUES (?, ?, ?, 0, 'QUICK', ?, 1, 'serving', 300, 10, 30, 10)
            """.trimIndent(),
            u, mealId + 1, mealId, "$who-saved-meal-item",
        )
        // ADR 0022 F37: what Garmin says the user burned yesterday (A 2300 = 1700 resting + 600 active, B 3400 = 1900 + 1500), on the row `wellness` made.
        o.update("UPDATE daily_summary SET total_kcal = ?, bmr_kcal = ? WHERE user_id = ? AND calendar_date = ?", kcal + 500, if (who == "A") 1700 else 1900, u, YESTERDAY)
        o.update("INSERT INTO garmin_food_day (user_id, calendar_date, kcal, raw, synced_at) VALUES (?, ?, ?, '{}', ?)", u, YESTERDAY, kcal, SYNCED)
        o.update("INSERT INTO food_day (user_id, calendar_date, incomplete, updated_at) VALUES (?, ?, ?, ?)", u, YESTERDAY, who == "B", SYNCED)
        // ADR 0022 F35 (V58): a "Niet gegeten" of the user's fixed meal a week before YESTERDAY (the mutation below skips it on YESTERDAY itself).
        o.update("INSERT INTO food_meal_skip (user_id, calendar_date, fixed_meal_id, created_at) VALUES (?, ?, ?, ?)", u, YESTERDAY.minusDays(7), "$who-fixed", SYNCED)
        o.update(
            """
            INSERT INTO food_target_day (user_id, calendar_date, expenditure_garmin_kcal, expenditure_kcal, target_kcal, protein_target_g,
                                         deficit_kcal, training_adjust_kcal, floor_applied, source, computed_at)
            VALUES (?, ?, ?, ?, ?, ?, 400, 100, false, 'GARMIN', ?)
            """.trimIndent(),
            u, YESTERDAY, kcal + 500, kcal + 500, kcal - 100, kcal / 20, SYNCED,
        )
    }

    @Suppress("LongParameterList")
    private fun bodyLog(o: JdbcTemplate, u: Long, day: LocalDate, part: String, kind: String?, severity: String?, answer: String?) {
        o.update(
            "INSERT INTO body_log (user_id, calendar_date, part, kind, severity, answer, source, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, 'USER', ?, ?)",
            u, day, part, kind, severity, answer, SYNCED, SYNCED,
        )
    }

    private fun journal(o: JdbcTemplate, u: Long, day: LocalDate, item: String, parts: String) {
        o.update(
            "INSERT INTO journal_entry (user_id, calendar_date, item, parts, source, created_at, updated_at) VALUES (?, ?, ?, ?::text[], 'USER', ?, ?)",
            u, day, item, parts, SYNCED, SYNCED,
        )
    }
}
