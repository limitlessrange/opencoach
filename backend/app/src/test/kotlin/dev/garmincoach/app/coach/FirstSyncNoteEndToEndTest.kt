package dev.garmincoach.app.coach

import com.jayway.jsonpath.JsonPath
import dev.garmincoach.app.connection.UserKeyStore
import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.app.support.MutableClock
import dev.garmincoach.app.support.NoOwnerScope
import dev.garmincoach.app.support.OwnerScopeExtension
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.TestDatabase
import dev.garmincoach.app.support.restoreBootstrapState
import dev.garmincoach.app.support.truncateData
import dev.garmincoach.app.week.SwitchableModels
import dev.garmincoach.core.coach.FakeLanguageModel
import dev.garmincoach.core.coach.port.ModelReply
import dev.garmincoach.core.coach.port.ModelStatus
import dev.garmincoach.core.coach.port.ModelStop
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.sync.SyncStream
import dev.garmincoach.garmin.EnvironmentOrFileApiKeySupplier
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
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
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit

/**
 * ADR 0033 ruling E18 end to end, through the real `SyncFirstSync` wiring (onboarding row, key source and `keySetAt`, the stream states):
 * the daily note waits (NONE, no model call, nothing stored) only for a new user's first sync, and `GET /api/sync/status` says
 * `backfill.active` the same. The owner's key source is a temp key file plus an in-memory environment (never the real ones).
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ExtendWith(OwnerScopeExtension::class)
@NoOwnerScope
@Import(PostgresTestContainer::class, FirstSyncNoteEndToEndTest.TestConfig::class)
class FirstSyncNoteEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestConfig {
        @Bean
        @Primary
        fun movingClock(): Clock = MutableClock(NOW)

        @Bean
        @Primary
        fun switchableModels() = SwitchableModels()

        /** The owner's key sources: [ENV] stands in for the process environment, [KEY_FILE] for the key file. */
        @Bean
        @Primary
        fun ownerKeySource() = EnvironmentOrFileApiKeySupplier(ENV, KEY_FILE)
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase
    @Autowired lateinit var models: SwitchableModels
    @Autowired lateinit var keys: UserKeyStore
    @Autowired lateinit var clock: Clock
    @Autowired @Qualifier("coachExecutor") lateinit var coach: ExecutorService

    private val owner: Long get() = postgres.ownerId()
    private lateinit var model: FakeLanguageModel

    /** The context is cached: hand the owner back as the bootstrap made them to whatever class runs next in it. */
    @AfterEach
    fun restoreOwner() {
        postgres.owner.restoreBootstrapState()
    }

    @BeforeEach
    fun clean() {
        (clock as MutableClock).now = NOW
        postgres.owner.truncateData(
            listOf(
                "coach_daily_note", "coach_action", "coach_message", "coach_profile", "user_onboarding", "user_functions", "sync_state", "sync_run",
                "garmin_connection",
            ),
            options = "CASCADE",
        )
        // The first-sync note is for a person whose flow is not EXISTING (ADR 0033 E18): no onboarding row, all functions on (the helper's row).
        postgres.owner.update("DELETE FROM user_onboarding WHERE user_id = ?", owner)
        ENV.clear()
        Files.deleteIfExists(KEY_FILE)
        keys.keyChanged(UserId(owner))
        model = FakeLanguageModel(ModelStatus.AVAILABLE) { _, _ -> ModelReply("Rustig aan vandaag.", emptyList(), ModelStop.END) }.also { models.model = it }
        val r = call(
            "PUT", "/api/coach/profile",
            """{"enabled":true,"intakeDone":true,"goalText":"","weightGoalKg":null,"weightGoalDate":null,"sessionsPerWeek":null,"fixedSessions":[],
               "earliest":"06:30","latestEnd":"21:30","bufferMinutes":30,"mealSlots":["DINNER"],"dislikes":"","notes":"","language":"nl"}""",
        )
        assertThat(r.status).describedAs(r.contentAsString).isEqualTo(200)
    }

    // ------------------------------------------------------------------------------------------------ the person's state

    /** A key in the owner's key file, recorded `keySetAt` ago as `PUT /api/garmin/key` records it. */
    private fun fileKey(setAgo: Duration) {
        keys.store(UserId(owner)).store("TEST-KEY-E18-file")
        keys.keyChanged(UserId(owner))
        keySetAt(NOW.minus(setAgo))
    }

    private fun keySetAt(at: Instant) = postgres.owner.update(
        "INSERT INTO garmin_connection (user_id, key_set_at) VALUES (?, ?) ON CONFLICT (user_id) DO UPDATE SET key_set_at = EXCLUDED.key_set_at",
        owner, at.atOffset(ZoneOffset.UTC),
    )

    private fun onboarding(via: String?) = postgres.owner.update(
        "INSERT INTO user_onboarding (user_id, step, completed_at, completed_via, updated_at) VALUES (?, 'COACH', ?, ?, now())",
        owner, via?.let { NOW.minusSeconds(3600).atOffset(ZoneOffset.UTC) }, via,
    )

    /** Every stream's backfill complete except [open]. */
    private fun streamsCompleteExcept(vararg open: SyncStream) {
        for (stream in SyncStream.entries) {
            postgres.owner.update(
                "INSERT INTO sync_state (user_id, stream, backfill_completed_at, last_error) VALUES (?, ?, ?, ?) " +
                    "ON CONFLICT (user_id, stream) DO UPDATE SET backfill_completed_at = EXCLUDED.backfill_completed_at, last_error = EXCLUDED.last_error",
                owner, stream.name, if (stream in open) null else NOW.minusSeconds(600).atOffset(ZoneOffset.UTC), if (stream in open) "HTTP 500" else null,
            )
        }
    }

    // ------------------------------------------------------------------------------------------------ requests

    private fun call(method: String, path: String, body: String? = null): MockHttpServletResponse {
        val request = MockMvcRequestBuilders.request(HttpMethod.valueOf(method), path)
        if (method != "GET") {
            request.header("Origin", ALLOWED_ORIGIN).contentType(MediaType.APPLICATION_JSON)
            if (body != null) request.content(body)
        }
        return mvc.perform(request).andReturn().response
    }

    private fun idle() = coach.submit {}.get(60, TimeUnit.SECONDS)

    private fun noteStatus(): String {
        val r = call("GET", "/api/coach/note")
        assertThat(r.status).isEqualTo(200)
        return JsonPath.read(r.contentAsString, "$.status")
    }

    private fun active(): Boolean = JsonPath.read(call("GET", "/api/sync/status").contentAsString, "$.backfill.active")

    private fun notesStored(): Int = checkNotNull(postgres.owner.queryForObject("SELECT count(*) FROM coach_daily_note", Int::class.java))

    private fun assertNoteWritten() {
        assertThat(noteStatus()).isEqualTo("WRITING")
        idle()
        assertThat(noteStatus()).isEqualTo("READY")
        assertThat(model.requests).hasSize(1)
    }

    // ------------------------------------------------------------------------------------------------ the tests

    @Test
    fun `a new user's first sync holds the note with NONE and no model call until SLEEP and HRV completed, then the note is written`() {
        onboarding(via = "DONE")
        fileKey(setAgo = Duration.ofHours(1))
        streamsCompleteExcept(SyncStream.SLEEP, SyncStream.HRV, SyncStream.FOOD_LOG)

        assertThat(noteStatus()).isEqualTo("NONE")
        idle()
        assertThat(model.requests).isEmpty()
        assertThat(notesStored()).isZero()
        assertThat(active()).isTrue()

        // SLEEP done, HRV still open: still waiting.
        streamsCompleteExcept(SyncStream.HRV, SyncStream.FOOD_LOG)
        assertThat(noteStatus()).isEqualTo("NONE")
        assertThat(active()).isTrue()

        // Both advice streams complete; FOOD_LOG never completing does not hold the note.
        streamsCompleteExcept(SyncStream.FOOD_LOG)
        assertThat(active()).isFalse()
        assertNoteWritten()
    }

    @Test
    fun `the owner with the environment key and an EXISTING onboarding gets the note although FOOD_LOG never completes`() {
        onboarding(via = "EXISTING")
        ENV["GARMIN_PERSONAL_API_KEY"] = "TEST-KEY-E18-env"
        keys.keyChanged(UserId(owner))
        keySetAt(NOW.minusSeconds(600)) // an old key file's metadata: the environment key wins and has no keySetAt
        streamsCompleteExcept(SyncStream.FOOD_LOG)

        assertThat(active()).isFalse()
        assertNoteWritten()
    }

    @Test
    fun `the environment key is never gated by the first sync even when the onboarding is DONE and the key file metadata is fresh`() {
        onboarding(via = "DONE") // not EXISTING: the adapter must reach the key-source condition of E18, not stop at the onboarding check
        ENV["GARMIN_PERSONAL_API_KEY"] = "TEST-KEY-E18-env-done"
        keys.keyChanged(UserId(owner))
        keySetAt(NOW.minusSeconds(60)) // fresh metadata of a key file that the environment key overrides
        streamsCompleteExcept(SyncStream.SLEEP, SyncStream.HRV, SyncStream.FOOD_LOG)

        assertThat(active()).isFalse()
        assertNoteWritten()
    }

    @Test
    fun `a SLEEP stream that keeps failing stops holding the note 24 hours after the key was set`() {
        fileKey(setAgo = Duration.ofHours(25))
        streamsCompleteExcept(SyncStream.SLEEP)

        assertThat(active()).isFalse()
        assertNoteWritten()
    }

    @Test
    fun `an existing user who rotates the key is not held`() {
        onboarding(via = "EXISTING")
        fileKey(setAgo = Duration.ofMinutes(1))
        streamsCompleteExcept(SyncStream.SLEEP, SyncStream.HRV)

        assertThat(active()).isFalse()
        assertNoteWritten()
    }

    private companion object {
        /** Sunday 2026-11-29 10:00 UTC: MORNING. */
        val NOW: Instant = Instant.parse("2026-11-29T10:00:00Z")
        val ENV: MutableMap<String, String> = ConcurrentHashMap()
        private val keyDir: Path = Files.createTempDirectory("garmincoach-e18-key")
        val KEY_FILE: Path = keyDir.resolve("garmin").resolve(UserKeyStore.KEY_FILE_NAME)
    }
}
