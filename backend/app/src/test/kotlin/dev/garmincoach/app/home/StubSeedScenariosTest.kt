package dev.garmincoach.app.home

import dev.garmincoach.app.support.testUser
import dev.garmincoach.app.support.truncateData
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.core.owner.*
import dev.garmincoach.app.support.OwnerScopeExtension
import dev.garmincoach.app.support.TestDatabase
import org.junit.jupiter.api.extension.ExtendWith
import dev.garmincoach.core.body.BodyKind
import dev.garmincoach.core.body.BodyPart
import dev.garmincoach.core.body.BodyService
import dev.garmincoach.core.body.BodySeverity
import dev.garmincoach.core.body.OnsetSource
import dev.garmincoach.core.body.PainPattern
import dev.garmincoach.core.body.PainPatterns
import dev.garmincoach.core.body.PatternDirection
import dev.garmincoach.core.body.PatternStatus
import dev.garmincoach.core.call.CallLevel
import dev.garmincoach.core.call.CallReason
import dev.garmincoach.core.call.CallStatus
import dev.garmincoach.core.home.HomeService
import dev.garmincoach.core.sync.SyncOutcome
import dev.garmincoach.core.sync.SyncRunStatus
import dev.garmincoach.core.sync.SyncService
import dev.garmincoach.core.sync.SyncTrigger
import dev.garmincoach.core.workout.WorkoutResponseService
import dev.garmincoach.garmin.ApiKeySupplier
import dev.garmincoach.stub.StubServer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** A clock the test moves between weekdays; the stub, the sync and the services all read this one instance. */
private class MovableClock(@Volatile private var now: Instant) : Clock() {
    override fun instant(): Instant = now
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId): Clock = fixed(now, zone)
    fun set(instant: Instant) {
        now = instant
    }
}

private val clock = MovableClock(Instant.parse("2026-11-16T10:00:00Z"))

/** The default stub seed of `garmin-stub/Main.kt` (what `docker compose --profile stub` serves). */
private const val STUB_SEED = 20_260_101L

private val stub: StubServer = StubServer(STUB_SEED, ZoneOffset.UTC, clock, "127.0.0.1", 0).start()

/**
 * ADR 0009 section 9: tools/stub/body-log-seed.sql run on a stub-synced database, for each of the seven weekdays
 * (the stub's layout is relative to "today"), and every scenario H1-H7 checked through the core services. The seed's
 * `now()` is replaced by the pinned instant; the app clock and the stub clock are that same instant.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.backfill-days=90",
        "garmincoach.sync.per-day-backfill-days=90",
        "garmincoach.sync.max-activity-enrichments-per-run=1000",
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.garmin.min-request-interval=0ms",
        "garmincoach.garmin.initial-backoff=1ms",
    ],
)
@AutoConfigureMockMvc
@ExtendWith(OwnerScopeExtension::class)
@Import(PostgresTestContainer::class, StubSeedScenariosTest.Wiring::class)
@org.junit.jupiter.api.Tag("scenario")
class StubSeedScenariosTest {

    @TestConfiguration(proxyBeanMethods = false)
    class Wiring {
        @Bean @Primary fun testApiKeySupplier(): ApiKeySupplier = ApiKeySupplier { "stub-key" }
        @Bean @Primary fun testClock(): Clock = clock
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

        /** Monday 2026-11-16 .. Sunday 2026-11-22, ascending so the shared clock never moves backwards. */
        private val WEEK: List<Instant> = (16..22).map { Instant.parse("2026-11-$it" + "T10:00:00Z") }
    }

    @Autowired lateinit var sync: SyncService
    @Autowired lateinit var postgres: TestDatabase

    /** Setup and inspection as the database owner: sees every row, whatever the scope (ADR 0019 U4). */
    private val jdbc: JdbcTemplate get() = postgres.owner

    @Autowired lateinit var home: HomeService
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var body: BodyService
    @Autowired lateinit var workouts: WorkoutResponseService

    @Test
    fun `the seed scenarios H1 to H7 hold on every weekday of a stub-synced database`() {
        val seed = seedScript()
        val failures = mutableListOf<String>()
        for (pinned in WEEK) {
            val day = pinned.atZone(ZoneOffset.UTC).toLocalDate()
            val label = "${day.dayOfWeek} $day"
            clock.set(pinned)
            jdbc.truncateData(allTables())
            val run = (sync.run(testUser(), SyncTrigger.MANUAL) as SyncOutcome.Completed).run
            assertThat(run.status).describedAs("$label sync error: ${run.error}").isEqualTo(SyncRunStatus.SUCCEEDED)
            jdbc.execute(seed(pinned))
            check(label, day, failures)
        }
        assertThat(failures).describedAs("failing scenarios (weekday: assertion)").isEmpty()
    }

    /** Every table of the schema (so none the sync fills is forgotten) except Flyway's own history and the users (ADR 0019). */
    private fun allTables(): List<String> =
        jdbc.queryForList(
            "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public' AND table_type = 'BASE TABLE' " +
                "AND table_name NOT IN ('flyway_schema_history', 'app_user', 'auth_session') ORDER BY table_name",
            String::class.java,
        ).filterNotNull().also { assertThat(it).describedAs("tables to reset").contains("body_battery_sample", "body_log", "activity") }

    /** Runs every scenario, collecting one line per failure so that all weekdays are reported at once. */
    private fun check(label: String, today: LocalDate, failures: MutableList<String>) {
        fun scenario(name: String, block: () -> Unit) {
            try {
                block()
            } catch (e: AssertionError) {
                failures += "$label $name: ${e.message?.lineSequence()?.take(4)?.joinToString(" | ")}"
            }
        }
        val h = home.home(testUser())
        assertThat(h.date).isEqualTo(today)
        // The real wiring (HomeConfiguration -> HomeController) serves the same day.
        mvc.get("/api/home").andExpect {
            status { isOk() }
            jsonPath("$.date") { value(today.toString()) }
            jsonPath("$.call.signs.length()") { value(5) }
            jsonPath("$.checkin.energy") { value(h.checkin?.energy) }
        }
        val b = h.body
        val patterns = h.painPatterns

        scenario("H1 open gastrocnemius-left STIFF MILD, no follow-up") {
            val open = b.open.firstOrNull { it.part == BodyPart.GASTROCNEMIUS_LEFT }
            assertThat(open).describedAs("open gastrocnemius-left").isNotNull
            assertThat(open?.kind).isEqualTo(BodyKind.STIFF)
            assertThat(open?.severity).isEqualTo(BodySeverity.MILD)
            assertThat(b.followUps.map { it.part }).doesNotContain(BodyPart.GASTROCNEMIUS_LEFT)
        }
        scenario("H2 follow-up due for lower-back, onsetAfter = activities of the day before the onset") {
            val due = b.followUps.firstOrNull { it.part == BodyPart.LOWER_BACK }
            assertThat(due).describedAs("follow-up lower-back").isNotNull
            assertThat(due?.since).isEqualTo(today.minusDays(1))
            assertThat(due?.last?.kind).isEqualTo(BodyKind.SORE)
            assertThat(due?.last?.severity).isEqualTo(BodySeverity.MODERATE)
            val expected = jdbc.queryForList(
                "SELECT activity_id FROM activity WHERE start_time_local::date = ? AND type_key IS NOT NULL ORDER BY activity_id",
                Long::class.javaObjectType, today.minusDays(2),
            )
            assertThat(expected).describedAs("stub activities on ${today.minusDays(2)}").isNotEmpty()
            assertThat(due?.onsetAfter?.map { it.activity.id }?.sorted()).isEqualTo(expected)
            assertThat(due?.onsetAfter?.map { it.source }?.distinct()).containsExactly(OnsetSource.AUTO)
            assertThat(b.open.map { it.part }).contains(BodyPart.LOWER_BACK)
        }
        scenario("H3 lower-back patterns OK: worse after basketball, better after strength_training") {
            val part = patterns.parts.firstOrNull { it.part == BodyPart.LOWER_BACK }
            assertThat(part).describedAs("lower-back patterns").isNotNull
            assertThat(part?.headline?.worse).isEqualTo("basketball")
            assertThat(part?.headline?.better).isEqualTo("strength_training")
            val basketball = part?.patterns?.firstOrNull { it.typeKey == "basketball" }
            val strength = part?.patterns?.firstOrNull { it.typeKey == "strength_training" }
            assertThat(basketball?.status).isEqualTo(PatternStatus.OK)
            assertThat(basketball?.direction).isEqualTo(PatternDirection.WORSE)
            assertThat(basketball?.n ?: 0).isGreaterThanOrEqualTo(PainPatterns.MIN_OBSERVATIONS)
            assertThat(basketball?.tagged ?: 0).isGreaterThanOrEqualTo(1)
            assertThat(strength?.status).isEqualTo(PatternStatus.OK)
            assertThat(strength?.direction).isEqualTo(PatternDirection.BETTER)
            assertThat(strength?.n ?: 0).isGreaterThanOrEqualTo(PainPatterns.MIN_OBSERVATIONS)
        }
        scenario("H4 gastrocnemius-left after running NOT_ENOUGH_DATA with n = 2") {
            val running: PainPattern? = patterns.parts.firstOrNull { it.part == BodyPart.GASTROCNEMIUS_LEFT }
                ?.patterns?.firstOrNull { it.typeKey == "running" }
            assertThat(running).describedAs("running pattern").isNotNull
            assertThat(running?.status).isEqualTo(PatternStatus.NOT_ENOUGH_DATA)
            assertThat(running?.n).describedAs("observations ${running?.observations?.map { it.date }}").isEqualTo(2)
        }
        scenario("H5 a run with a route and today's walk with a route") {
            val run = routeOf("running", null)
            assertThat(run).describedAs("a running activity with hasRoute").isNotNull
            val walk = routeOf("walking", today)
            assertThat(walk).describedAs("today's walking activity with hasRoute").isNotNull
        }
        scenario("H6 indoor sessions have no route") {
            val ids = jdbc.queryForList(
                "SELECT activity_id FROM activity WHERE type_key IN ('strength_training', 'basketball')", Long::class.javaObjectType,
            )
            assertThat(ids).isNotEmpty()
            ids.filterNotNull().forEach { id ->
                val detail = workouts.detail(id)
                assertThat(detail?.route).describedAs("route of $id").isNull()
                assertThat(detail?.workout?.hasRoute).describedAs("hasRoute of $id").isFalse()
            }
        }
        scenario("H7 call EASY because of low energy, with at least two reasons") {
            assertThat(h.call.status).isEqualTo(CallStatus.OK)
            val why = "reasons=${h.call.reasons.map { it.code }} signs=${h.call.signs.map { "${it.metric}:${it.verdict}" }}"
            assertThat(h.call.level).describedAs(why).isEqualTo(CallLevel.EASY)
            assertThat(h.call.reasons.size).describedAs(why).isGreaterThanOrEqualTo(2)
            assertThat(h.checkin?.date).isEqualTo(today)
            assertThat(h.checkin?.energy).isEqualTo(1)
            // Energy 1 caps the call at EASY every day. ADR 0009 5.4 shows at most 3 reasons, so on days with several
            // worse signs the ENERGY_LOW reason can be crowded out by two binding EASY SIGN_WORSE reasons.
            val energyShown = h.call.reasons.contains(CallReason.EnergyLow(1, CallLevel.EASY))
            val crowdedOut = h.call.reasons.filterIsInstance<CallReason.SignWorse>().count { it.cap == CallLevel.EASY } >= 2
            assertThat(energyShown || crowdedOut).describedAs(why).isTrue()
        }
    }

    /** The detail of the newest activity of [typeKey] (optionally on [onDate]) that has a route; null when none has. */
    private fun routeOf(typeKey: String, onDate: LocalDate?): Any? {
        val ids = jdbc.queryForList(
            "SELECT activity_id FROM activity WHERE type_key = ? AND route_status = 'DONE' AND (?::date IS NULL OR start_time_local::date = ?::date) " +
                "ORDER BY start_time DESC",
            Long::class.javaObjectType, typeKey, onDate, onDate,
        )
        return ids.filterNotNull().firstNotNullOfOrNull { id ->
            workouts.detail(id)?.takeIf { it.route != null && it.workout.hasRoute }
        }
    }

    /** The seed with `now()` pinned and the psql meta-commands and `:'zone'` resolved; fails when it no longer applies. */
    private fun seedScript(): (Instant) -> String {
        val raw = Files.readString(Path.of("../../tools/stub/body-log-seed.sql"))
        assertThat(raw).describedAs("the seed uses now()").contains("now()")
        assertThat(raw).describedAs("the seed uses :'zone'").contains(":'zone'")
        return { pinned ->
            val text = raw.lineSequence().filterNot { it.trimStart().startsWith("\\") }.joinToString("\n")
                .replace("now()", "'$pinned'::timestamptz")
                .replace(":'zone'", "'UTC'")
                .replace(":'scenario'", "'default'") // ADR 0014 section 7: the default seed scenario
            assertThat(text).doesNotContain("now()").doesNotContain(":'zone'")
            text
        }
    }
}
