package dev.opencoach.app.web

import com.github.tomakehurst.wiremock.WireMockServer
import dev.opencoach.app.connection.UserKeyStore
import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.MutableClock
import dev.opencoach.app.support.NoOwnerScope
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.support.loopbackUrl
import dev.opencoach.app.support.loopbackWireMock
import dev.opencoach.app.support.restoreBootstrapState
import dev.opencoach.app.support.stubActivityFile
import dev.opencoach.app.support.stubFixtures
import dev.opencoach.app.support.stubToken
import dev.opencoach.app.support.truncateData
import dev.opencoach.core.model.UserId
import dev.opencoach.garmin.EnvironmentOrFileApiKeySupplier
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.json.JsonCompareMode
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.put
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.Instant
import java.time.LocalDate

/**
 * The world of the O1 end-to-end tests (ADR 0033): auth off (the owner is the user), real Postgres, a clock that stands on
 * [NOW], the owner's key file in a temp directory (a key is "stored" by writing it there; the real key path is untouched) and a
 * loopback WireMock as the only Garmin. Subclasses share one application context.
 *
 * `backfill-days` is 10 so a full sync is quick; `daysPlanned` of the sync status is then 10.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.sync.backfill-days=10",
        "garmincoach.sync.per-day-backfill-days=2",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.garmin.min-request-interval=0ms",
        "garmincoach.garmin.initial-backoff=1ms",
        "garmincoach.garmin.max-backoff=1ms",
    ],
)
@AutoConfigureMockMvc
@NoOwnerScope
@Import(PostgresTestContainer::class, OnboardingWebTestBase.Wiring::class)
abstract class OnboardingWebTestBase {

    @TestConfiguration(proxyBeanMethods = false)
    class Wiring {
        @Bean
        @Primary
        fun movingClock(): Clock = MutableClock(NOW)

        @Bean
        @Primary
        fun tempKeySupplier() = EnvironmentOrFileApiKeySupplier(emptyMap(), KEY_FILE)
    }

    @Autowired protected lateinit var mvc: MockMvc
    @Autowired protected lateinit var postgres: TestDatabase
    @Autowired protected lateinit var clock: Clock
    @Autowired protected lateinit var keys: UserKeyStore

    protected val db: JdbcTemplate get() = postgres.owner
    protected val owner: Long get() = postgres.ownerId()
    protected val today: LocalDate get() = LocalDate.ofInstant(NOW, java.time.ZoneOffset.UTC)

    /** The context is cached: hand the owner back as the bootstrap made them to whatever class runs next in it. */
    @AfterEach
    fun restoreOwner() {
        db.restoreBootstrapState()
    }

    @BeforeEach
    fun resetWorld() {
        (clock as MutableClock).now = NOW
        garmin.resetAll()
        garmin.stubToken()
        garmin.stubFixtures()
        garmin.stubActivityFile()
        db.truncateData(
            listOf(
                "user_onboarding", "user_functions", "garmin_food_day", "weight_entry", "weight_goal", "sleep", "hrv", "sync_state", "sync_run",
                "coach_profile", "daily_summary", "activity", "garmin_connection",
            ),
            options = "CASCADE",
        )
        // The O1 tests start from a person who has not been through the flow (no rows, ruling E17), not from the bootstrap owner.
        db.execute("DELETE FROM user_onboarding")
        db.execute("DELETE FROM user_functions")
        Files.deleteIfExists(KEY_FILE)
        keys.keyChanged(UserId(owner))
    }

    // ------------------------------------------------------------------------------------------------ the person's state

    /**
     * Stores a key for the owner through the key store (never a real key); the mode becomes CONNECTED. Like `PUT /api/garmin/key` it records
     * `keySetAt` ([keySetAt], default: now), which the first-sync gate reads (ADR 0033 E18).
     */
    protected fun storeKey(keySetAt: Instant = clock.instant()) {
        keys.store(UserId(owner)).store(TEST_KEY)
        keys.keyChanged(UserId(owner))
        db.update(
            "INSERT INTO garmin_connection (user_id, key_set_at) VALUES (?, ?) ON CONFLICT (user_id) DO UPDATE SET key_set_at = EXCLUDED.key_set_at",
            owner, keySetAt.atOffset(java.time.ZoneOffset.UTC),
        )
    }

    protected fun foodDays(count: Int) {
        for (i in 1..count) {
            db.update(
                "INSERT INTO garmin_food_day (user_id, calendar_date, kcal, raw, synced_at) VALUES (?, ?, 2000, '{}'::jsonb, now())",
                owner, today.minusDays(i.toLong()),
            )
        }
    }

    protected fun weighInDaysAgo(daysAgo: Long) {
        db.update(
            "INSERT INTO weight_entry (user_id, timestamp_gmt, calendar_date, weight_kg, raw, synced_at) VALUES (?, ?::timestamptz, ?, 80.0, '{}'::jsonb, now())",
            owner, "${today.minusDays(daysAgo)}T07:00:00Z", today.minusDays(daysAgo),
        )
    }

    protected fun syncState(stream: String, oldestDaysAgo: Long?, complete: Boolean) {
        db.update(
            "INSERT INTO sync_state (user_id, stream, oldest_synced_date, newest_synced_date, backfill_completed_at) VALUES (?, ?, ?, ?, ?::timestamptz)",
            owner, stream, oldestDaysAgo?.let { today.minusDays(it) }, oldestDaysAgo?.let { today },
            if (complete) "2026-12-05T08:00:00Z" else null,
        )
    }

    protected fun count(table: String): Int = checkNotNull(db.queryForObject("SELECT count(*) FROM $table", Int::class.java))

    // ------------------------------------------------------------------------------------------------ requests

    protected fun get(path: String): ResultActionsDsl = mvc.get(path)

    protected fun put(path: String, body: String?): ResultActionsDsl = mvc.put(path) { json(body) }

    protected fun post(path: String, body: String?): ResultActionsDsl = mvc.post(path) { json(body) }

    private fun org.springframework.test.web.servlet.MockHttpServletRequestDsl.json(body: String?) {
        header("Origin", ALLOWED_ORIGIN)
        if (body != null) {
            contentType = MediaType.APPLICATION_JSON
            content = body
        }
    }

    protected fun body(result: ResultActionsDsl): String = result.andReturn().response.contentAsString

    /** The response equals the fixture STRICT (names, types, explicit nulls, order). With `GARMINCOACH_WRITE_FIXTURES=1` the file is written first. */
    protected fun assertFixture(name: String, actual: String, folder: Path = FIXTURES) {
        if (System.getenv("GARMINCOACH_WRITE_FIXTURES") == "1") {
            Files.createDirectories(folder)
            Files.writeString(folder.resolve(name), prettyJson(actual) + "\n")
        }
        org.springframework.test.json.JsonComparator.of(JsonCompareMode.STRICT).assertIsMatch(Files.readString(folder.resolve(name)), actual)
    }

    private fun prettyJson(json: String): String {
        val mapper = tools.jackson.databind.json.JsonMapper.builder().enable(tools.jackson.databind.SerializationFeature.INDENT_OUTPUT).build()
        return mapper.writeValueAsString(mapper.readTree(json))
    }

    companion object {
        val NOW: Instant = Instant.parse("2026-12-05T09:14:03Z")
        const val TEST_KEY = "TEST-KEY-O1-5f2c91d7"
        private val keyDir: Path = Files.createTempDirectory("garmincoach-o1-key")
        val KEY_FILE: Path = keyDir.resolve("garmin").resolve(UserKeyStore.KEY_FILE_NAME)
        val FIXTURES: Path = Path.of("../../docs/adr/0033-fixtures")

        /** ADR 0051 section 10: the contract fixtures of "Hulp bij plannen". */
        val FIXTURES_0051: Path = Path.of("../../docs/adr/0051-fixtures")
        val garmin: WireMockServer = loopbackWireMock()

        @JvmStatic
        @DynamicPropertySource
        fun garminUrl(registry: DynamicPropertyRegistry) {
            registry.add("garmincoach.garmin.base-url") { garmin.loopbackUrl }
        }
    }
}
