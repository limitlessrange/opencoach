package dev.opencoach.app.status

import dev.opencoach.app.support.testUser
import dev.opencoach.app.support.truncateData
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.core.owner.*
import dev.opencoach.app.support.OwnerScopeExtension
import org.junit.jupiter.api.extension.ExtendWith
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.web.toResponse
import dev.opencoach.core.body.BodyService
import dev.opencoach.core.checkin.CheckinService
import dev.opencoach.core.dashboard.DashboardInputs
import dev.opencoach.core.dashboard.DashboardService
import dev.opencoach.core.fitness.WeekVerdictService
import dev.opencoach.core.insights.InsightsService
import dev.opencoach.core.body.port.BodyLogRepository
import dev.opencoach.core.status.port.StatusQueries
import dev.opencoach.core.workout.WorkoutResponseService
import dev.opencoach.core.model.BodyPart
import dev.opencoach.core.call.CallLevel
import dev.opencoach.core.call.CallReason
import dev.opencoach.core.call.ReasonCode
import dev.opencoach.core.call.ReasonEffect
import dev.opencoach.core.fitness.WeekSignal
import dev.opencoach.core.fitness.WeekVerdict
import dev.opencoach.core.home.HomeService
import dev.opencoach.core.model.AvailabilityStatus
import dev.opencoach.core.model.AvailabilityUnit
import dev.opencoach.core.status.Disagreement
import dev.opencoach.core.status.FeelState
import dev.opencoach.core.body.HealingState
import dev.opencoach.core.status.LeadDomain
import dev.opencoach.core.status.NightStatus
import dev.opencoach.core.status.PerformingState
import dev.opencoach.core.status.Phase
import dev.opencoach.core.recovery.RecoveryState
import dev.opencoach.core.status.SleepStressState
import dev.opencoach.core.status.Status
import dev.opencoach.core.status.StatusService
import dev.opencoach.core.status.StressUsual
import dev.opencoach.core.body.Usual
import dev.opencoach.core.sync.SyncOutcome
import dev.opencoach.core.sync.SyncRunStatus
import dev.opencoach.core.sync.SyncService
import dev.opencoach.core.sync.SyncTrigger
import dev.opencoach.garmin.ApiKeySupplier
import dev.opencoach.stub.StubScenario
import dev.opencoach.stub.StubServer
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.MethodOrderer
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestMethodOrder
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.json.JsonComparator
import org.springframework.test.json.JsonCompareMode
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import tools.jackson.databind.SerializationFeature
import tools.jackson.databind.json.JsonMapper
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

/** One clock for the stub, the sync and the services; moved between the scenario runs (never backwards within a day). */
private class ScenarioClock(@Volatile private var now: Instant) : Clock() {
    override fun instant(): Instant = now
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId): Clock = fixed(now, zone)
    fun set(instant: Instant) {
        now = instant
    }
}

private val clock = ScenarioClock(Instant.parse("2026-11-22T10:00:00Z"))

/** The default stub seed of `garmin-stub/Main.kt` (what `docker compose --profile stub` serves). */
private const val STUB_SEED = 20_260_101L

private val stub: StubServer = StubServer(STUB_SEED, ZoneOffset.UTC, clock, "127.0.0.1", 0).start()

/**
 * ADR 0014 section 7 and 8 ("stub"): each scenario T1-T8 is synced from the in-process stub into Postgres, seeded with
 * `tools/stub/body-log-seed.sql` (its `scenario` variable), and its codes are asserted through the services and the real
 * `GET /api/status`. With `GARMINCOACH_WRITE_FIXTURES=1` the responses are also written to `docs/adr/0014-fixtures/`
 * (synthetic data only): the contract fixtures the web and mobile clients build against.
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
@ExtendWith(OwnerScopeExtension::class)
@Import(PostgresTestContainer::class, StatusScenariosTest.Wiring::class)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
@org.junit.jupiter.api.Tag("scenario")
class StatusScenariosTest {

    @TestConfiguration(proxyBeanMethods = false)
    class Wiring {
        @Bean @Primary fun testApiKeySupplier(): ApiKeySupplier = ApiKeySupplier { "stub-key" }
        @Bean @Primary fun testClock(): Clock = clock

        /** These scenarios are a stub-synced, connected user (ADR 0033 section 1): the call is the Garmin one, as before the check-in-only call. */
        @Bean @Primary fun testGarminModes(): dev.opencoach.core.garmin.GarminModes =
            dev.opencoach.core.garmin.GarminModes { dev.opencoach.core.garmin.GarminMode.CONNECTED }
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

        private val writeFixtures = System.getenv("GARMINCOACH_WRITE_FIXTURES") == "1"
        private val fixtures: Path = Path.of("../../docs/adr/0014-fixtures")
        private val fixtures017: Path = Path.of("../../docs/adr/0020-fixtures")
        /** Fixtures are generated for this day; GARMINCOACH_STATUS_DAY checks the scenarios on another one. */
        private val DAY = System.getenv("GARMINCOACH_STATUS_DAY") ?: "2026-11-22"

        /**
         * The ADR 0020 fixtures' day: the Sunday after the T1-T8 day, so the runs go forward in time only (see below). The
         * stub's default history is relative to today (a yoga week at days -10..-4), so the default week's verdict depends on
         * the weekday: on a Sunday it is STABLE (F2), on a Wednesday the yoga week lies inside the judged week and it reads FITTER.
         */
        private const val DAY_0020 = "2026-11-29"
        private val BODY_SIGNALS = setOf(WeekSignal.RESTING_HR, WeekSignal.HRV, WeekSignal.RECOVERY)
    }

    @Autowired lateinit var sync: SyncService
    /** Setup and inspection as the database owner: sees every row, whatever the scope (ADR 0019 U4). */
    private val jdbc: JdbcTemplate get() = postgres.owner

    @Autowired lateinit var status: StatusService
    @Autowired lateinit var home: HomeService
    @Autowired lateinit var mvc: MockMvc

    private val pretty = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build()

    @Autowired lateinit var dashboards: DashboardService
    @Autowired lateinit var inputs: DashboardInputs
    @Autowired lateinit var body: BodyService
    @Autowired lateinit var bodyLog: BodyLogRepository
    @Autowired lateinit var checkins: CheckinService
    @Autowired lateinit var workouts: WorkoutResponseService
    @Autowired lateinit var insights: InsightsService
    @Autowired lateinit var queries: StatusQueries
    @Autowired lateinit var weeks: WeekVerdictService
    @Autowired lateinit var mapper: JsonMapper
    @Autowired lateinit var modes: dev.opencoach.core.garmin.GarminModes
    @Autowired lateinit var postgres: TestDatabase

    /**
     * A fresh stub-synced database for [scenario] at [time] on [DAY], seeded with [seed]; the status and its JSON. With
     * [phase] the status is read through a service with that dev-only override (as `garmincoach.status.phase-override`
     * does on backend-stub), so the fixture's phase is the ADR scenario's, not the clock's.
     */
    private fun run(
        scenario: StubScenario,
        seed: String,
        time: String,
        fixture: String? = null,
        phase: Phase? = null,
        dir: Path = fixtures,
        day: String = DAY,
    ): Pair<Status, String> {
        clock.set(Instant.parse("${day}T$time:00Z"))
        stub.scenario = scenario
        jdbc.truncateData(allTables())
        val run = (sync.run(testUser(), SyncTrigger.MANUAL) as SyncOutcome.Completed).run
        assertThat(run.status).describedAs("$scenario sync error: ${run.error}").isEqualTo(SyncRunStatus.SUCCEEDED)
        jdbc.execute(seedScript(seed))
        val served = mvc.get("/api/status").andExpect { status { isOk() } }.andReturn().response.contentAsString
        val s = if (phase == null) {
            status.status(testUser())
        } else {
            StatusService(inputs, body, bodyLog, checkins, workouts, insights, queries, weeks, clock, ZoneOffset.UTC, phase, modes).status(testUser())
        }
        val json = if (phase == null) served else mapper.writeValueAsString(s.toResponse())
        if (fixture != null) emit(dir, fixture, json)
        // S26: one call for /api/home and /api/status
        assertThat(s.verdict.call).isEqualTo(home.home(testUser()).call)
        // T4 holds in every scenario (seed H8)
        val calf = s.recovery.spots.single { it.part == BodyPart.GASTROCNEMIUS_RIGHT }
        assertThat(calf.day).isEqualTo(4)
        assertThat(calf.usual).isEqualTo(Usual(5, 5, 6, 3))
        assertThat(calf.healingState).isEqualTo(HealingState.ON_TRACK)
        // S9 (amended): because is LIMITS only, never READINESS
        assertThat(s.verdict.because).allMatch { it.effect == ReasonEffect.LIMITS && it !is CallReason.Readiness }
        return s to json
    }

    private fun write(name: String, json: String, dir: Path = fixtures) {
        Files.createDirectories(dir)
        Files.writeString(dir.resolve(name), pretty.writeValueAsString(pretty.readTree(json)) + "\n")
    }

    /**
     * Writes the fixture with `GARMINCOACH_WRITE_FIXTURES=1`. Otherwise the ADR 0020 fixtures are PINNED: the served JSON
     * must equal the file STRICT (names, types, explicit nulls), so a change of the contract or of a rule that moves a
     * fixture fails here until the fixtures are regenerated and the clients re-copy them.
     */
    private fun emit(dir: Path, name: String, json: String) {
        if (writeFixtures) {
            write(name, json, dir)
        } else if (dir == fixtures017) {
            JsonComparator.of(JsonCompareMode.STRICT).assertIsMatch(Files.readString(dir.resolve(name)), json)
        }
    }

    /** The data tables: not Flyway's history, not the users (the owner keeps its id, ADR 0019). */
    private fun allTables(): List<String> = jdbc.queryForList(
        "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public' AND table_type = 'BASE TABLE' " +
            "AND table_name NOT IN ('flyway_schema_history', 'app_user', 'auth_session') ORDER BY table_name",
        String::class.java,
    ).filterNotNull()

    private fun seedScript(scenario: String): String {
        val raw = Files.readString(Path.of("../../tools/stub/body-log-seed.sql"))
        assertThat(raw).contains(":'scenario'")
        return raw.lineSequence().filterNot { it.trimStart().startsWith("\\") }.joinToString("\n")
            .replace("now()", "'${clock.instant()}'::timestamptz")
            .replace(":'zone'", "'UTC'")
            .replace(":'scenario'", "'$scenario'")
    }

    /**
     * The runs go forward in time only: the client's pacer (and the token cache) read the shared clock, and a clock that
     * moves backwards would make the pacer wait for the difference.
     */
    @Test
    @Order(1)
    fun `T1 to T8 hold on a stub-synced database and serve their codes`() {
        // T4 (in every run, see run()) plus a MORNING before today's walk
        val (t4, _) = run(StubScenario.DEFAULT, "default", "07:00", "t4-morning-healing.json")
        assertThat(t4.phase).isEqualTo(Phase.MORNING)
        // The clients' only served example of BEHIND (S8c): the morning after the Saturday run
        assertThat(t4.recovery.state).isEqualTo(RecoveryState.BEHIND)

        // T2 night not in yet (before noon)
        val (t2, _) = run(StubScenario.NIGHT_PENDING, "night-pending", "09:00", "t2-night-pending.json", Phase.MORNING)
        assertThat(t2.night.status).isEqualTo(NightStatus.PENDING)
        assertThat(t2.night.expectedAround).isEqualTo(LocalTime.of(7, 30))
        assertThat(t2.verdict.lead.domain).isEqualTo(LeadDomain.NIGHT_PENDING)
        assertThat(t2.verdict.provisional).isTrue()
        assertThat(t2.yesterday).isNotNull()
        assertThat(t2.recovery.availability.status).isEqualTo(AvailabilityStatus.NOT_IN_YET)
        assertThat(t2.sleepStress.availability.status).isEqualTo(AvailabilityStatus.NOT_IN_YET)
        assertThat(t2.performing.state).isNotNull()
        assertThat(t2.recovery.spots).isNotEmpty()

        // T1 good day
        val (t1, _) = run(StubScenario.GOOD_DAY, "good-day", "10:00", "t1-good-day.json", Phase.MORNING)
        val why1 = "reasons=${t1.verdict.call.reasons.map { it.code }} signs=${t1.verdict.call.signs.map { "${it.metric}:${it.verdict}" }} " +
            "readiness=${t1.verdict.readiness.score}/${t1.verdict.readiness.band} recovery=${t1.recovery.metrics.map { "${it.metric}:${it.range.status}:${it.sign}" }}"
        assertThat(t1.verdict.call.level).describedAs(why1).isEqualTo(CallLevel.GO)
        assertThat(t1.verdict.lead.domain).describedAs(why1).isEqualTo(LeadDomain.RECOVERY)
        assertThat(t1.verdict.lead.state).describedAs(why1).isEqualTo(RecoveryState.RECOVERED)
        assertThat(t1.sleepStress.state).describedAs(why1).isEqualTo(SleepStressState.GOOD)
        assertThat(t1.verdict.disagreement).isEqualTo(Disagreement.NONE)
        assertThat(t1.verdict.because).describedAs("S9: LIMITS only").isEmpty() // GO without caps: ALL_IN_LINE is SUPPORTS

        // T3 warming up
        val (t3, _) = run(StubScenario.NEW, "new", "10:00", "t3-new.json", Phase.MORNING)
        assertThat(t3.learning.day).isEqualTo(5)
        assertThat(t3.learning.active).isTrue()
        assertThat(t3.performing.availability.status).isEqualTo(AvailabilityStatus.LEARNING)
        assertThat(t3.performing.availability.have).isEqualTo(5)
        assertThat(t3.performing.availability.need).isEqualTo(28)
        assertThat(t3.recovery.availability.status).isEqualTo(AvailabilityStatus.LEARNING)
        assertThat(t3.recovery.availability.unit).isEqualTo(AvailabilityUnit.NIGHTS)
        assertThat(t3.recovery.availability.need).isEqualTo(14)
        // S7a: 4 nights before today; HRV (no Garmin band) and Body Battery need 10 more, resting HR (none) 14: 2nd-smallest 10
        assertThat(t3.recovery.availability.have).isEqualTo(4)
        // S8a: recovery and performing are learning and never lead; sleep has a word from night 1
        assertThat(t3.verdict.lead.domain).isIn(LeadDomain.LEARNING, LeadDomain.BODY, LeadDomain.FEEL, LeadDomain.SLEEP_STRESS)
        assertThat(t3.recovery.state).isNull()
        assertThat(t3.sleepStress.availability.status).isEqualTo(AvailabilityStatus.OK) // Garmin's need works from night 1
        assertThat(t3.sleepStress.state).isNotNull()

        // T6 after session (the 07:40 walk has ended)
        val (t6, _) = run(StubScenario.DEFAULT, "default", "10:00", "t6-after-session.json")
        assertThat(t6.phase).isEqualTo(Phase.AFTER_SESSION)
        assertThat(t6.performing.todaySessions.map { it.typeKey }).contains("walking")
        assertThat(t6.verdict.call.level).isEqualTo(CallLevel.EASY) // ADR 0009 H7 stays

        // T7 no training in 28 days
        val (t7, _) = run(StubScenario.NO_TRAINING, "default", "10:00", "t7-no-training.json", Phase.MORNING)
        assertThat(t7.performing.state).isEqualTo(PerformingState.NO_TRAINING)
        assertThat(t7.effectOfTheDay).isNull()
        assertThat(t7.verdict.fits.ok).isEmpty()

        // T8 feel vs data
        val (t8h, _) = run(StubScenario.DEFAULT, "feel-higher", "10:00", "t8-feel-higher.json", Phase.MORNING)
        assertThat(t8h.verdict.call.level).isIn(CallLevel.EASY, CallLevel.REST)
        assertThat(t8h.verdict.disagreement).isEqualTo(Disagreement.FEEL_HIGHER)
        // with the stub's good-day: on default weekdays two binding SIGN_WORSE reasons can crowd ENERGY_LOW out of the 3 reasons
        val (t8l, _) = run(StubScenario.GOOD_DAY, "feel-lower", "10:00", "t8-feel-lower.json", Phase.MORNING)
        val why8 = "reasons=${t8l.verdict.call.reasons.map { "${it.code}:${it.cap}" }}"
        assertThat(t8l.verdict.disagreement).describedAs(why8).isEqualTo(Disagreement.FEEL_LOWER)
        assertThat(t8l.verdict.lead.domain).describedAs(why8).isEqualTo(LeadDomain.FEEL)
        assertThat(t8l.verdict.lead.state).isEqualTo(FeelState.LOW)

        // T2 after noon: the night is MISSING (no new stub scenario: night-pending at 13:00)
        val (t2m, _) = run(StubScenario.NIGHT_PENDING, "night-pending", "13:00", "t2-night-missing.json")
        assertThat(t2m.night.status).isEqualTo(NightStatus.MISSING)
        assertThat(t2m.recovery.availability.status).isEqualTo(AvailabilityStatus.NO_DATA)
        assertThat(t2m.sleepStress.availability.status).isEqualTo(AvailabilityStatus.NO_DATA)
        assertThat(t2m.verdict.provisional).isTrue()

        // T5 evening: IN_LINE keeps the morning word; BUSY in good-day
        val (t5, _) = run(StubScenario.DEFAULT, "default", "19:30", "t5-evening.json")
        assertThat(t5.phase).isEqualTo(Phase.EVENING)
        assertThat(t5.sleepStress.bedtimeAround).isNotNull()
        assertThat(t5.sleepStress.usualWake).isNotNull()
        assertThat(t5.sleepStress.bodyBattery?.today).isNotEmpty()
        assertThat(t5.sleepStress.stress?.usual).isEqualTo(StressUsual.IN_LINE)
        assertThat(t5.sleepStress.state).isNotEqualTo(SleepStressState.BUSY)
        val (t5busy, _) = run(StubScenario.GOOD_DAY, "good-day", "19:30", "t5-evening-busy.json")
        assertThat(t5busy.sleepStress.stress?.usual).isEqualTo(StressUsual.ABOVE)
        assertThat(t5busy.sleepStress.state).isEqualTo(SleepStressState.BUSY)

        // The spot page of T4 (on the last database)
        val healing = mvc.get("/api/healing/gastrocnemius-right").andExpect {
            status { isOk() }
            jsonPath("$.open.healingState") { value("ON_TRACK") }
            jsonPath("$.past.length()") { value(3) }
            jsonPath("$.usual.median") { value(5) }
        }.andReturn().response.contentAsString
        if (writeFixtures) write("healing-gastrocnemius-right.json", healing)
        val none = mvc.get("/api/healing/knee-right").andExpect {
            status { isOk() }
            jsonPath("$.open") { value(null) }
            jsonPath("$.reports.length()") { value(0) }
        }.andReturn().response.contentAsString
        if (writeFixtures) write("healing-no-episode.json", none)

        // ADR 0014 S28 harness on this stub-synced database (the good-day one): counts only, read-only connection
        val report = S28Distribution.run(postgres.url, postgres.user, postgres.secret, 90, LocalDate.parse(DAY).minusDays(1), ZoneId.of("Europe/Amsterdam"))
        Files.writeString(Path.of("build/s28-counts-stub.txt"), report)
        assertThat(report).contains("90 mornings read, 0 failed", "verdict.lead.domain", "S28 rules")
        assertThat(report).doesNotContainPattern("\\d{4}-\\d{2}-\\d{2}") // no dates
        assertThat(report.lines().filter { it.startsWith("  PASS") || it.startsWith("  FLAG") }).isNotEmpty()
        val readOnly = S28Distribution.dataSource(postgres.url, postgres.user, postgres.secret)
        // the harness's connection settings refuse a write
        assertThatThrownBy {
            JdbcTemplate(readOnly).update("DELETE FROM body_log")
        }.hasMessageContaining("read-only")
    }

    private val scenarioLog = StringBuilder()

    /** The rows and verdicts of each scenario, counts and codes only, for the retro and the ADR "result" (build/week-scenarios.txt). */
    private fun logScenario(line: String) {
        scenarioLog.appendLine(line)
        Files.writeString(Path.of("build/week-scenarios.txt"), scenarioLog.toString())
    }

    private fun describe(s: Status): String {
        val w = s.performing.week
        fun rows(e: List<dev.opencoach.core.fitness.EvidenceRow>) =
            e.joinToString("; ") { "${it.signal}:${it.now}/${it.then}/${it.of}:${it.direction}:${it.valence}:${it.push}:${if (it.judged) "J" else "-"}${if (it.strong) "S" else ""}" }
        return "verdict=${w.verdict} availability=${w.availability} range=${w.from}..${w.to} signals=${w.signals} rows=[${rows(w.evidence)}] " +
            "early=${w.early?.let { "${it.signals} [${rows(it.evidence)}]" }} level=${s.verdict.call.level} reasons=${s.verdict.call.reasons.map { it.code }} " +
            "verloop=${s.weeks.map { it.fitness }}"
    }

    /** ADR 0020 section 9 (F1-F5): each scenario is synced from the stub and decides its weekly verdict through the services. */
    @Test
    @Order(2) // after T1-T8: its day (DAY_0020) is later, the shared clock never goes backwards
    fun `ADR 0020 F1 to F5 settle their weekly verdicts from the stub`() {
        Files.createDirectories(Path.of("build"))
        // F1 fitter
        val (f1, _) = run(StubScenario.FITTER, "good-day", "10:00", "status-fitter.json", dir = fixtures017, day = DAY_0020)
        val why1 = describe(f1)
        logScenario("F1 $why1")
        assertThat(f1.performing.week.verdict).describedAs(why1).isEqualTo(WeekVerdict.FITTER)
        assertThat(f1.performing.week.early).describedAs(why1).isNull()
        assertThat(f1.verdict.call.reasons.map { it.code }).describedAs(why1).contains(ReasonCode.WEEK_FITTER)

        // F2 default
        val (f2, _) = run(StubScenario.DEFAULT, "default", "10:00", "status-stable.json", dir = fixtures017, day = DAY_0020)
        val why2 = describe(f2)
        logScenario("F2 $why2")
        assertThat(f2.performing.week.verdict).describedAs(why2).isEqualTo(WeekVerdict.STABLE)
        assertThat(f2.performing.week.early).describedAs(why2).isNull()

        // F3 watch
        val (f3, _) = run(StubScenario.WATCH, "good-day", "10:00", "status-watch.json", dir = fixtures017, day = DAY_0020)
        val why3 = describe(f3)
        logScenario("F3 $why3")
        assertThat(f3.performing.week.verdict).describedAs(why3).isEqualTo(WeekVerdict.WATCH)
        assertThat(f3.performing.week.signals).describedAs(why3).hasSize(2).anyMatch { it in BODY_SIGNALS } // W15
        val careful = f3.verdict.call.reasons.filterIsInstance<CallReason.WeekCareful>().single()
        assertThat(careful.cap).isEqualTo(CallLevel.NORMAL)
        assertThat(careful.early).isFalse()
        assertThat(f3.performing.week.evidence.first { it.signal == WeekSignal.RECOVERY }.let { checkNotNull(it.now) <= 3.0 && it.of == 7 }).describedAs(why3).isTrue()
        val strength = mvc.get("/api/strength").andExpect {
            status { isOk() }
            jsonPath("$.advice[?(@.reason == 'WEEK_CAREFUL')].kind") { value(org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.equalTo("HOLD"))) }
            jsonPath("$.advice[?(@.reason == 'WEEK_CAREFUL')].part") { value(org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.nullValue())) }
            jsonPath("$.advice[?(@.reason == 'WEEK_CAREFUL')]") { isNotEmpty() }
        }.andReturn().response.contentAsString
        emit(fixtures017, "strength-week-hold.json", strength)

        // F4 early watch
        val (f4, _) = run(StubScenario.EARLY_WATCH, "good-day", "10:00", "status-early-watch.json", dir = fixtures017, day = DAY_0020)
        val why4 = describe(f4)
        logScenario("F4 $why4")
        assertThat(f4.performing.week.verdict).describedAs(why4).isEqualTo(WeekVerdict.STABLE)
        val earlySignals = checkNotNull(f4.performing.week.early).signals
        assertThat(earlySignals).describedAs(why4).hasSize(2).anyMatch { it in BODY_SIGNALS } // W15: a body sign is needed
        assertThat(earlySignals).describedAs(why4).contains(WeekSignal.LOAD)
        assertThat(f4.weeks.last().fitness).describedAs(why4).isEqualTo(WeekVerdict.WATCH)
        assertThat(f4.verdict.call.reasons.filterIsInstance<CallReason.WeekCareful>().single().early).isTrue()

        // F5 new
        val (f5, _) = run(StubScenario.NEW, "new", "10:00", "status-new.json", dir = fixtures017, day = DAY_0020)
        logScenario("F5 ${describe(f5)}")
        assertThat(f5.performing.week.verdict).isNull()
        assertThat(f5.performing.week.availability.status).isEqualTo(AvailabilityStatus.LEARNING)
        assertThat(f5.performing.week.availability.need).isEqualTo(56)
        assertThat(f5.performing.week.availability.unit).isEqualTo(AvailabilityUnit.DAYS)
        assertThat(f5.performing.week.evidence).hasSize(6)
    }
}
