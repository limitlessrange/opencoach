package dev.opencoach.app.home

import dev.opencoach.app.support.testUser
import dev.opencoach.app.support.truncateData
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.core.owner.*
import dev.opencoach.app.support.OwnerScopeExtension
import dev.opencoach.app.support.TestDatabase
import org.junit.jupiter.api.extension.ExtendWith
import dev.opencoach.core.model.BodyPart
import dev.opencoach.core.body.PainPatterns
import dev.opencoach.core.body.PatternDirection
import dev.opencoach.core.body.PatternStatus
import dev.opencoach.core.home.HomeService
import dev.opencoach.core.insights.CardStatus
import dev.opencoach.core.effect.Strength
import dev.opencoach.core.effect.Valence
import dev.opencoach.core.journal.EntrySource
import dev.opencoach.core.journal.JournalInsightsService
import dev.opencoach.core.journal.JournalItem
import dev.opencoach.core.journal.MomentKind
import dev.opencoach.core.sync.SyncOutcome
import dev.opencoach.core.sync.SyncRunStatus
import dev.opencoach.core.sync.SyncService
import dev.opencoach.core.sync.SyncTrigger
import dev.opencoach.garmin.ApiKeySupplier
import dev.opencoach.stub.StubServer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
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
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** A clock the test moves between weekdays; the stub, the sync and the services all read this one instance. */
private class JournalSeedClock(@Volatile private var now: Instant) : Clock() {
    override fun instant(): Instant = now
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId): Clock = fixed(now, zone)
    fun set(instant: Instant) {
        now = instant
    }
}

private val clock = JournalSeedClock(Instant.parse("2026-11-16T10:00:00Z"))

/** The default stub seed of `garmin-stub/Main.kt`. */
private const val STUB_SEED = 20_260_101L

private val stub: StubServer = StubServer(STUB_SEED, ZoneOffset.UTC, clock, "127.0.0.1", 0).start()

/**
 * ADR 0010 section 9: tools/stub/body-log-seed.sql then tools/stub/journal-seed.sql on a stub-synced database, for each
 * of the seven weekdays (the stub's layout is relative to "today"). Its own class (own context, own clock): the sync's
 * rate limiter must never see the clock move backwards, which a second test in `StubSeedScenariosTest` would cause.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.backfill-days=130", // the whole history of the stub, as its stack has it: J2 needs nine Saturdays with a run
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
@Import(PostgresTestContainer::class, JournalSeedScenariosTest.Wiring::class)
@org.junit.jupiter.api.Tag("scenario")
class JournalSeedScenariosTest {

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
    @Autowired lateinit var journalInsights: JournalInsightsService

    /**
     * ADR 0010 section 9: tools/stub/journal-seed.sql after the stub sync and body-log-seed.sql, on every weekday; run
     * twice (idempotent), then J1, J2, J3, J4 (generator) and J5 checked through the core services.
     */
    @Test
    fun `the journal seed scenarios J1 to J5 hold on every weekday and a re-run changes nothing`() {
        val bodySeed = seedScript("body-log-seed.sql")
        val journalSeed = seedScript("journal-seed.sql")
        val failures = mutableListOf<String>()
        for (pinned in WEEK) {
            val today = pinned.atZone(ZoneOffset.UTC).toLocalDate()
            val label = "${today.dayOfWeek} $today"
            clock.set(pinned)
            jdbc.truncateData(allTables())
            val run = (sync.run(testUser(), SyncTrigger.MANUAL) as SyncOutcome.Completed).run
            assertThat(run.status).describedAs("$label sync error: ${run.error}").isEqualTo(SyncRunStatus.SUCCEEDED)
            jdbc.execute(bodySeed(pinned))
            jdbc.execute(journalSeed(pinned))
            val first = journalRows()
            jdbc.execute(journalSeed(pinned))
            assertThat(journalRows()).describedAs("$label re-run").isEqualTo(first)
            checkJournal(label, today, failures)
        }
        assertThat(failures).describedAs("failing scenarios (weekday: assertion)").isEmpty()
    }

    private fun journalRows(): List<String> = jdbc.queryForList(
        "SELECT calendar_date || ' ' || item || ' ' || coalesce(time_local::text, '-') || ' ' || parts::text || ' ' || source || ' ' || created_at " +
            "FROM journal_entry ORDER BY calendar_date, item",
        String::class.java,
    ).filterNotNull()

    private fun checkJournal(label: String, today: LocalDate, failures: MutableList<String>) {
        fun scenario(name: String, block: () -> Unit) {
            try {
                block()
            } catch (e: AssertionError) {
                failures += "$label $name: ${e.message?.lineSequence()?.take(6)?.joinToString(" | ")}"
            }
        }
        val h = home.home(testUser())
        val journal = h.journal
        val cards = journalInsights.insights(testUser())

        scenario("J1 lower-back JOURNAL:SPORTS_MASSAGE pattern OK and BETTER, yesterday's massage with parts") {
            val part = h.painPatterns.parts.firstOrNull { it.part == BodyPart.LOWER_BACK }
            val pattern = part?.patterns?.firstOrNull { it.journalItem == JournalItem.SPORTS_MASSAGE }
            assertThat(pattern).describedAs("journal pattern ${part?.patterns?.map { it.journalItem ?: it.typeKey }}").isNotNull
            assertThat(pattern?.typeKey).isNull()
            assertThat(pattern?.status).isEqualTo(PatternStatus.OK)
            assertThat(pattern?.direction).isEqualTo(PatternDirection.BETTER)
            assertThat(pattern?.n ?: 0).isGreaterThanOrEqualTo(PainPatterns.MIN_OBSERVATIONS)
            assertThat(pattern?.better ?: 0).isGreaterThanOrEqualTo(PainPatterns.MIN_OBSERVATIONS)
            val entry = journal.yesterday.entries.singleOrNull { it.item == JournalItem.SPORTS_MASSAGE }
            assertThat(entry).describedAs("yesterday's massage").isNotNull
            assertThat(entry?.parts).containsExactly(BodyPart.LOWER_BACK)
            assertThat(entry?.time).isEqualTo(java.time.LocalTime.of(15, 10))
            assertThat(entry?.source).isEqualTo(EntrySource.USER)
        }
        scenario("J2 ALCOHOL card OK, CLEAR, WORSE with the journal started >= 30 days back") {
            val card = cards.cards.firstOrNull { it.item == JournalItem.ALCOHOL }
            assertThat(card).describedAs("ALCOHOL card in ${cards.cards.map { it.id }}").isNotNull
            assertThat(card?.days?.size).isEqualTo(9)
            assertThat(card?.status).isEqualTo(CardStatus.OK)
            assertThat(card?.strength).describedAs("headline ${card?.headline} days=${card?.days} groups=${card?.groups?.map { g -> g.key to g.dayCount to g.effects.map { e -> "${e.metric}:${e.sampleSize}:${e.delta}:${e.effectSd}" } }}").isEqualTo(Strength.CLEAR)
            assertThat(card?.headline?.valence).describedAs("headline ${card?.headline} days=${card?.days} groups=${card?.groups?.map { g -> g.key to g.dayCount to g.effects.map { e -> "${e.metric}:${e.sampleSize}:${e.delta}:${e.effectSd}" } }}").isEqualTo(Valence.WORSE)
            assertThat(card?.fixedDays).describedAs("only on Saturdays: it may also be the day of the week").isTrue()
            assertThat(cards.startedOn).isNotNull
            assertThat(cards.startedOn).isBeforeOrEqualTo(today.minusDays(30))
        }
        scenario("J3 SAUNA is NOT_ENOUGH_DATA with 2") {
            val card = cards.cards.firstOrNull { it.item == JournalItem.SAUNA }
            assertThat(card?.status).isEqualTo(CardStatus.NOT_ENOUGH_DATA)
            assertThat(card?.sampleSize).isEqualTo(2)
            assertThat(card?.headline).isNull()
            assertThat(card?.days?.size).isEqualTo(2)
        }
        scenario("J4 open moments: RELAXED with a negative heart-rate delta and STRESSFUL, no 8 minute event") {
            val moments = journal.moments
            val relaxed = moments.singleOrNull { it.kind == MomentKind.RELAXED }
            val stressful = moments.singleOrNull { it.kind == MomentKind.STRESSFUL }
            assertThat(moments.map { "${it.eventType} ${it.durationMinutes}" }).describedAs("moments").hasSize(2)
            assertThat(relaxed?.eventType).isEqualTo("RECOVERY")
            assertThat(relaxed?.date).isEqualTo(today.minusDays(1))
            assertThat(relaxed?.bodyBatteryImpact).isEqualTo(12)
            assertThat(relaxed?.heartRate).describedAs("RELAXED heartRate").isNotNull
            assertThat(relaxed?.heartRate?.delta ?: 0.0).isLessThan(0.0)
            assertThat(stressful?.eventType).isEqualTo("STRESS")
            assertThat(stressful?.bodyBatteryImpact).isEqualTo(-6)
            assertThat(moments.none { it.durationMinutes == 8 }).isTrue()
        }
        scenario("J5 nothing is logged for today") {
            assertThat(journal.today.entries).isEmpty()
            assertThat(journal.today.date).isEqualTo(today)
        }
    }

    /** Every table of the schema except Flyway's own history and the users (the owner keeps its id, ADR 0019). */
    private fun allTables(): List<String> =
        jdbc.queryForList(
            "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public' AND table_type = 'BASE TABLE' " +
                "AND table_name NOT IN ('flyway_schema_history', 'app_user', 'auth_session') ORDER BY table_name",
            String::class.java,
        ).filterNotNull().also { assertThat(it).describedAs("tables to reset").contains("body_log", "activity", "journal_entry", "journal_moment") }

    /** The seed with `now()` pinned and the psql meta-commands and `:'zone'` resolved. */
    private fun seedScript(file: String): (Instant) -> String {
        val raw = Files.readString(Path.of("../../tools/stub/$file"))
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
