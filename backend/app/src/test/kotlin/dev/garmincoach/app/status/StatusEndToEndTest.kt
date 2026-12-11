package dev.garmincoach.app.status

import dev.garmincoach.app.support.testUser
import com.jayway.jsonpath.JsonPath
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.OwnerScopeExtension
import org.junit.jupiter.api.extension.ExtendWith
import dev.garmincoach.core.sync.SyncOutcome
import dev.garmincoach.core.sync.SyncRunStatus
import dev.garmincoach.core.sync.SyncService
import dev.garmincoach.core.sync.SyncTrigger
import dev.garmincoach.garmin.ApiKeySupplier
import dev.garmincoach.stub.StubServer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.config.BeanPostProcessor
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
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import java.sql.Connection
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicInteger
import javax.sql.DataSource

private val NOW: Instant = Instant.parse("2026-11-22T10:00:00Z")
private val clock: Clock = Clock.fixed(NOW, ZoneOffset.UTC)
private val stub: StubServer = StubServer(20_260_101L, ZoneOffset.UTC, clock, "127.0.0.1", 0).start()

/** Every statement prepared or created on a connection of the application DataSource. */
private val statements = AtomicInteger()

/**
 * ADR 0014 end to end: the shape of `GET /api/status` and `GET /api/healing/{part}`, their errors, the dev-only phase
 * override (set to EVENING here, at 10:00) and a bounded number of SQL statements per status read (as ADR 0013).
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
        "garmincoach.status.phase-override=EVENING",
    ],
)
@AutoConfigureMockMvc
@ExtendWith(OwnerScopeExtension::class)
@Import(PostgresTestContainer::class, StatusEndToEndTest.Wiring::class)
class StatusEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class Wiring {
        @Bean @Primary fun testApiKeySupplier(): ApiKeySupplier = ApiKeySupplier { "stub-key" }
        @Bean @Primary fun testClock(): Clock = clock

        @Bean
        fun countingDataSource(): BeanPostProcessor = object : BeanPostProcessor {
            override fun postProcessAfterInitialization(bean: Any, beanName: String): Any =
                if (bean is DataSource) counting(bean) else bean
        }

        private fun counting(target: DataSource): DataSource = Proxy.newProxyInstance(
            DataSource::class.java.classLoader, arrayOf(DataSource::class.java),
        ) { _, method, args ->
            val result = invoke(target, method, args)
            if (result is Connection) countingConnection(result) else result
        } as DataSource

        private fun countingConnection(target: Connection): Connection = Proxy.newProxyInstance(
            Connection::class.java.classLoader, arrayOf(Connection::class.java),
        ) { _, method, args ->
            if (method.name in setOf("prepareStatement", "createStatement", "prepareCall")) statements.incrementAndGet()
            invoke(target, method, args)
        } as Connection

        private fun invoke(target: Any, method: java.lang.reflect.Method, args: Array<out Any?>?): Any? = try {
            method.invoke(target, *(args ?: emptyArray()))
        } catch (e: InvocationTargetException) {
            throw e.targetException
        }
    }

    companion object {
        @JvmStatic
        @DynamicPropertySource
        fun garmin(registry: DynamicPropertyRegistry) {
            registry.add("garmincoach.garmin.base-url") { "http://127.0.0.1:${stub.port}" }
        }

        @JvmStatic
        @AfterAll
        fun stopStub() = stub.close()

        /** Measured 2026-11-23 with 130 synced days; the read does not grow with history (batched dashboards). */
        private const val MAX_STATEMENTS = 40
        /** Measured 2026-11-24 with 130 synced days: home 37 (38 before the first-stored-day reuse), strength 13 (14). */
        private const val MAX_HOME_STATEMENTS = 40
        private const val MAX_STRENGTH_STATEMENTS = 16
    }

    @Autowired lateinit var sync: SyncService
    @Autowired lateinit var mvc: MockMvc

    private fun synced() {
        val run = (sync.run(testUser(), SyncTrigger.MANUAL) as SyncOutcome.Completed).run
        assertThat(run.status).describedAs("sync error: ${run.error}").isEqualTo(SyncRunStatus.SUCCEEDED)
    }

    @Test
    fun `status has the ADR 0014 shape, the overridden phase and a bounded number of statements`() {
        synced()
        statements.set(0)
        val body = mvc.get("/api/status").andExpect {
            status { isOk() }
            content { contentTypeCompatibleWith("application/json") }
        }.andReturn().response.contentAsString
        val count = statements.get()
        assertThat(count).describedAs("SQL statements of one GET /api/status").isBetween(1, MAX_STATEMENTS)

        fun <T> read(path: String): T = JsonPath.read(body, path)
        assertThat(read<String>("$.date")).isEqualTo("2026-11-22")
        assertThat(read<String>("$.now")).isEqualTo("2026-11-22T10:00:00Z")
        assertThat(read<String>("$.phase")).isEqualTo("EVENING") // the dev-only override wins over 10:00
        assertThat(read<Map<String, Any?>>("$")).containsOnlyKeys(
            "date", "now", "lastSyncedAt", "phase", "night", "yesterday", "learning", "verdict", "performing", "recovery",
            "sleepStress", "effectOfTheDay", "thenVsNow", "weeks",
        )
        assertThat(read<Map<String, Any?>>("$.night")).containsOnlyKeys("status", "expectedAround", "expectedBasis")
        assertThat(read<Map<String, Any?>>("$.verdict")).containsOnlyKeys(
            "call", "baseLevel", "step", "readiness", "provisional", "lead", "because", "checkin", "disagreement", "fits",
        )
        assertThat(read<Map<String, Any?>>("$.verdict.lead")).containsOnlyKeys("domain", "state", "part", "session")
        assertThat(read<Map<String, Any?>>("$.performing")).containsOnlyKeys(
            "state", "availability", "load7d", "sessions7d", "sessionsWithoutLoad7d", "loadWeekAvg28d", "normalWeek", "weeks",
            "todaySessions", "days", "intensityMinutes7d", "fitness", "mix28d", "week",
        )
        // ADR 0020 section 6: always present, 6 evidence rows in contract order, `early` explicit
        assertThat(read<Map<String, Any?>>("$.performing.week")).containsOnlyKeys("verdict", "availability", "from", "to", "signals", "evidence", "early")
        assertThat(read<List<String>>("$.performing.week.evidence[*].signal"))
            .containsExactly("VO2_MAX", "FITNESS_AGE", "RESTING_HR", "HRV", "LOAD", "RECOVERY")
        assertThat(read<Map<String, Any?>>("$.performing.week.evidence[0]")).containsOnlyKeys(
            "signal", "unit", "now", "then", "of", "direction", "valence", "push", "judged", "strong", "acute7d", "chronic28dWeekly",
        )
        assertThat(read<Map<String, Any?>>("$.weeks[0]")).containsKey("fitness")
        assertThat(read<List<Any>>("$.performing.weeks")).hasSize(9)
        assertThat(read<List<Any>>("$.performing.days")).hasSize(56)
        assertThat(read<Map<String, Any?>>("$.recovery")).containsOnlyKeys("state", "availability", "keyMetric", "metrics", "spots")
        assertThat(read<List<String>>("$.recovery.metrics[*].metric")).containsExactly("HRV", "RESTING_HR", "BODY_BATTERY_AT_WAKE")
        assertThat(read<Map<String, Any?>>("$.recovery.metrics[0]")).containsOnlyKeys("metric", "value", "unit", "range", "sign", "off", "farOff", "last7")
        assertThat(read<Map<String, Any?>>("$.sleepStress")).containsOnlyKeys(
            "state", "availability", "night", "last7", "debt7dMinutes", "needTonightMinutes", "usualWake", "bedtimeAround", "stress", "bodyBattery",
        )
        assertThat(read<String?>("$.sleepStress.bedtimeAround")).matches("\\d\\d:\\d\\d") // EVENING (override)
        assertThat(read<List<String>>("$.thenVsNow[*].metric")).containsExactly("RESTING_HR", "HRV", "SLEEP_DURATION", "VO2_MAX", "PAIN_DAYS")
        assertThat(read<List<Any>>("$.weeks")).hasSize(8)
        assertThat(read<Map<String, Any?>>("$.learning")).containsOnlyKeys("active", "day", "fullAt")
        // nulls are explicit, never absent
        assertThat(body).contains("\"effectOfTheDay\":").contains("\"part\":null")

        // a second read with the same data needs the same number of statements (nothing per day or per session)
        statements.set(0)
        mvc.get("/api/status").andExpect { status { isOk() } }
        assertThat(statements.get()).isEqualTo(count)
    }

    /** Measured once per request type; written to build/statement-counts.txt for the retro. */
    private fun measured(path: String): Int {
        statements.set(0)
        mvc.get(path).andExpect { status { isOk() } }
        val count = statements.get()
        java.nio.file.Files.writeString(
            java.nio.file.Path.of("build/statement-counts.txt"), "$path $count\n",
            java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND,
        )
        return count
    }

    @Test
    fun `home has a bounded number of statements that does not grow with a second read (ADR 0020 week verdict)`() {
        synced()
        val first = measured("/api/home")
        assertThat(first).describedAs("SQL statements of one GET /api/home").isBetween(1, MAX_HOME_STATEMENTS)
        assertThat(measured("/api/home")).isEqualTo(first)
    }

    @Test
    fun `strength has a bounded number of statements (ADR 0020 week verdict)`() {
        synced()
        val first = measured("/api/strength")
        assertThat(first).describedAs("SQL statements of one GET /api/strength").isBetween(1, MAX_STRENGTH_STATEMENTS)
        assertThat(measured("/api/strength")).isEqualTo(first)
    }

    @Test
    fun `healing of a part without rows is 200 with open null and empty lists`() {
        mvc.get("/api/healing/knee-left").andExpect {
            status { isOk() }
            jsonPath("$.part") { value("knee-left") }
            jsonPath("$.open") { value(null) }
            jsonPath("$.reports.length()") { value(0) }
            jsonPath("$.past.length()") { value(0) }
            jsonPath("$.usual") { value(null) }
            jsonPath("$.patterns") { value(null) }
        }
    }

    @Test
    fun `an unknown part is a 400 INVALID_PART problem whose detail does not echo the id`() {
        val body = mvc.get("/api/healing/elbow-of-doom").andExpect {
            status { isBadRequest() }
            content { contentTypeCompatibleWith("application/problem+json") }
            jsonPath("$.code") { value("INVALID_PART") }
        }.andReturn().response.contentAsString
        assertThat(JsonPath.read<String>(body, "$.detail")).doesNotContain("elbow-of-doom") // `instance` is the request path, as for every problem
    }

    @Test
    fun `a healing path without a part and an unknown status path are 404`() {
        mvc.get("/api/healing/").andExpect { status { isNotFound() } }
        mvc.get("/api/status/today").andExpect { status { isNotFound() } }
    }
}
