package dev.garmincoach.app.home

import dev.garmincoach.app.support.OwnerScopeExtension
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.TestDatabase
import dev.garmincoach.app.support.testUser
import dev.garmincoach.app.support.truncateData
import dev.garmincoach.core.sync.SyncOutcome
import dev.garmincoach.core.sync.SyncRunStatus
import dev.garmincoach.core.sync.SyncService
import dev.garmincoach.core.sync.SyncTrigger
import dev.garmincoach.garmin.ApiKeySupplier
import dev.garmincoach.stub.StubServer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.nio.file.Files
import java.nio.file.Path
import java.sql.Date
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** A clock the test moves between weekdays; the stub, the sync and the seed all read this one instance. */
private class WeighSeedClock(@Volatile private var now: Instant) : Clock() {
    override fun instant(): Instant = now
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId): Clock = fixed(now, zone)
    fun set(instant: Instant) {
        now = instant
    }
}

private val weighClock = WeighSeedClock(Instant.parse("2026-11-16T10:00:00Z"))

private val weighStub: StubServer = StubServer(20_260_101L, ZoneOffset.UTC, weighClock, "127.0.0.1", 0).start()

/**
 * N9: tools/stub/weigh-days-seed.sql on a stub-synced database sets the profile's weigh days so Week shows done and planned
 * weigh lines: the weekdays of the two newest weigh-ins of the last seven days, of the newest missed day, and of T+2. Its own
 * class (own clock, like `JournalSeedScenariosTest`): the sync's rate limiter must never see the clock move backwards.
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
@ExtendWith(OwnerScopeExtension::class)
@Import(PostgresTestContainer::class, WeighDaysSeedTest.Wiring::class)
@org.junit.jupiter.api.Tag("scenario")
class WeighDaysSeedTest {

    @TestConfiguration(proxyBeanMethods = false)
    class Wiring {
        @Bean @Primary fun testApiKeySupplier(): ApiKeySupplier = ApiKeySupplier { "stub-key" }
        @Bean @Primary fun testClock(): Clock = weighClock
    }

    companion object {
        @JvmStatic
        @DynamicPropertySource
        fun garmin(registry: DynamicPropertyRegistry) {
            registry.add("garmincoach.garmin.base-url") { "http://127.0.0.1:${weighStub.port}" }
        }

        @JvmStatic
        @AfterAll
        fun stopStub() = weighStub.close()

        /** Monday 2026-11-16, Wednesday 11-18 and Sunday 11-22, ascending so the shared clock never moves backwards. */
        private val DAYS: List<Instant> = listOf(16, 18, 22).map { Instant.parse("2026-11-$it" + "T10:00:00Z") }
    }

    @Autowired lateinit var sync: SyncService
    @Autowired lateinit var postgres: TestDatabase

    /** Setup and inspection as the database owner: sees every row, whatever the scope (ADR 0019 U4). */
    private val jdbc: JdbcTemplate get() = postgres.owner

    @Test
    fun `the weigh-day seed plans the weekdays of done, missed and coming days, keeps the rest of the profile and a re-run changes nothing`() {
        val raw = Files.readString(Path.of("../../tools/stub/weigh-days-seed.sql"))
        assertThat(raw).contains("now()").contains(":'zone'")
        val failures = mutableListOf<String>()
        for (pinned in DAYS) {
            val today = pinned.atZone(ZoneOffset.UTC).toLocalDate()
            val label = "${today.dayOfWeek} $today"
            weighClock.set(pinned)
            jdbc.truncateData(allTables())
            val run = (sync.run(testUser(), SyncTrigger.MANUAL) as SyncOutcome.Completed).run
            assertThat(run.status).describedAs("$label sync error: ${run.error}").isEqualTo(SyncRunStatus.SUCCEEDED)
            // a profile the person has already filled in: the seed must leave it alone
            jdbc.update("INSERT INTO coach_profile (user_id, goal_text, updated_at) VALUES ((SELECT min(id) FROM app_user), 'Afvallen', now())")
            val seed = seedText(raw, pinned)

            jdbc.execute(seed)
            val first = profile()
            jdbc.execute(seed)

            assertThat(profile()).describedAs("$label re-run").isEqualTo(first)
            check(label, today, failures)
        }
        assertThat(failures).describedAs("failing days (weekday: assertion)").isEmpty()
    }

    private data class Profile(val weighDays: List<Int>, val goalText: String)

    private fun profile(): Profile = jdbc.queryForObject(
        "SELECT weigh_days::text, goal_text FROM coach_profile",
    ) { rs, _ ->
        Profile(rs.getString(1).trim('{', '}').split(',').filter { it.isNotBlank() }.map { it.trim().toInt() }, rs.getString(2))
    }

    private fun weighed(): Set<LocalDate> = jdbc.queryForList("SELECT DISTINCT calendar_date FROM weight_entry", Date::class.java).mapNotNull { it?.toLocalDate() }.toSet()

    private fun check(label: String, today: LocalDate, failures: MutableList<String>) {
        val p = profile()
        val weighed = weighed()
        val week = (0L..6L).map { today.minusDays(it) }
        val done = week.filter { it in weighed }.take(2)
        val missed = week.filter { it !in weighed && it < today }.take(1)
        val expected = (done + missed + today.plusDays(2)).map { it.dayOfWeek.value }.toSortedSet().toList()
        try {
            assertThat(p.weighDays).describedAs("weigh days").isEqualTo(expected)
            assertThat(p.weighDays.size).describedAs("2 to 4 weekdays").isBetween(2, 4)
            assertThat(done).describedAs("the stub has weigh-ins in the last 7 days").hasSize(2)
            assertThat(p.goalText).describedAs("the seed leaves the rest of the profile").isEqualTo("Afvallen")
        } catch (e: AssertionError) {
            failures += "$label: ${e.message?.lineSequence()?.take(6)?.joinToString(" | ")}"
        }
    }

    private fun allTables(): List<String> =
        jdbc.queryForList(
            "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public' AND table_type = 'BASE TABLE' " +
                "AND table_name NOT IN ('flyway_schema_history', 'app_user', 'auth_session') ORDER BY table_name",
            String::class.java,
        ).filterNotNull().also { assertThat(it).describedAs("tables to reset").contains("coach_profile", "weight_entry", "activity") }

    /** The seed with `now()` pinned and the psql meta-commands and `:'zone'` resolved. */
    private fun seedText(raw: String, pinned: Instant): String {
        val text = raw.lineSequence().filterNot { it.trimStart().startsWith("\\") }.joinToString("\n")
            .replace("now()", "'$pinned'::timestamptz")
            .replace(":'zone'", "'UTC'")
        assertThat(text).doesNotContain("now()").doesNotContain(":'zone'")
        return text
    }
}
