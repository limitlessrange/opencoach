package dev.opencoach.app.home

import dev.opencoach.app.support.OwnerScopeExtension
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.support.testUser
import dev.opencoach.app.support.truncateData
import dev.opencoach.core.effect.Strength
import dev.opencoach.core.effect.Valence
import dev.opencoach.core.insights.InsightCard
import dev.opencoach.core.insights.InsightsService
import dev.opencoach.core.insights.RecoveredBy
import dev.opencoach.core.sync.SyncOutcome
import dev.opencoach.core.sync.SyncRunStatus
import dev.opencoach.core.sync.SyncService
import dev.opencoach.core.sync.SyncTrigger
import dev.opencoach.garmin.ApiKeySupplier
import dev.opencoach.stub.StubServer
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
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/** A clock the test moves between weekdays; the stub, the sync and the service all read this one instance. */
private class EffectCardsClock(@Volatile private var now: Instant) : Clock() {
    override fun instant(): Instant = now
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId): Clock = fixed(now, zone)
    fun set(instant: Instant) {
        now = instant
    }
}

private val clock = EffectCardsClock(Instant.parse("2026-11-16T10:00:00Z"))

/** The default stub seed of `garmin-stub/Main.kt`: what the synthetic stack serves. */
private const val STUB_SEED = 20_260_101L

private val stub: StubServer = StubServer(STUB_SEED, ZoneOffset.UTC, clock, "127.0.0.1", 0).start()

/**
 * ADR 0008 amendment #337 point 8, S1 to S4: the synthetic stack shows every kind of card CLEAR, on every weekday of today, through the real sync and the real
 * [InsightsService]. `StubEffectScenarioTest` asserts the same with its own copy of the chance bar; this one proves that the copy and `core` agree. The sync
 * keeps its defaults (180 days, Body Battery 14), as the stack has them. Its own class for its own clock (see [JournalSeedScenariosTest]).
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.max-activity-enrichments-per-run=1",
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.garmin.min-request-interval=0ms",
        "garmincoach.garmin.initial-backoff=1ms",
    ],
)
@ExtendWith(OwnerScopeExtension::class)
@Import(PostgresTestContainer::class, StubEffectCardsTest.Wiring::class)
@org.junit.jupiter.api.Tag("scenario")
class StubEffectCardsTest {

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

        /**
         * Thursday 2026-11-19 .. Wednesday 2026-11-25, ascending so the shared clock never moves backwards. The stub's noise hangs on the date: a card stays
         * under the bar on a few dates in a hundred (`StubEffectScenarioTest` holds that rate), and none of these seven is one of them.
         */
        private val WEEK: List<Instant> = (19..25).map { Instant.parse("2026-11-$it" + "T10:00:00Z") }
    }

    @Autowired lateinit var sync: SyncService
    @Autowired lateinit var postgres: TestDatabase
    @Autowired lateinit var insights: InsightsService

    @Test
    fun `the synced stub shows every kind of card CLEAR, better and worse, with and without fixed days, on every weekday`() {
        val seen = WEEK.associate { now ->
            clock.set(now)
            postgres.owner.truncateData(allTables())
            val run = (sync.run(testUser(), SyncTrigger.MANUAL) as SyncOutcome.Completed).run
            assertThat(run.status).describedAs("$now sync error: ${run.error}").isEqualTo(SyncRunStatus.SUCCEEDED)
            val cards = insights.insights(testUser()).cards.associateBy { it.id }
            now.atZone(ZoneOffset.UTC).dayOfWeek to INTENDED.keys.associateWith { verdict(cards[it]) }
        }

        assertThat(seen).isEqualTo(seen.mapValues { INTENDED })
    }

    private data class Verdict(val strength: Strength?, val valence: Valence?, val fixedDays: Boolean, val recoveredBy: RecoveredBy? = null)

    private fun verdict(card: InsightCard?): Verdict? = card?.let { Verdict(it.strength, it.headline?.valence, it.fixedDays, it.recoveredBy) }

    /** Yoga and basketball fall on other weekdays every round; the Saturday run and the strength of Tuesday and Thursday never do. */
    private val INTENDED: Map<String, Verdict> = mapOf(
        "TYPE:yoga" to Verdict(Strength.CLEAR, Valence.BETTER, fixedDays = false),
        "TYPE:basketball" to Verdict(Strength.CLEAR, Valence.WORSE, fixedDays = false),
        "RECOVERY:running" to Verdict(Strength.CLEAR, Valence.WORSE, fixedDays = true, RecoveredBy.MORNING_2),
        "TIME_OF_DAY:strength_training" to Verdict(Strength.CLEAR, Valence.WORSE, fixedDays = true),
        "BACK_TO_BACK:basketball" to Verdict(Strength.CLEAR, Valence.WORSE, fixedDays = false),
    )

    /** Every table of the schema except Flyway's own history and the users (the owner keeps its id, ADR 0019). */
    private fun allTables(): List<String> =
        postgres.owner.queryForList(
            "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public' AND table_type = 'BASE TABLE' " +
                "AND table_name NOT IN ('flyway_schema_history', 'app_user', 'auth_session') ORDER BY table_name",
            String::class.java,
        ).filterNotNull().also { assertThat(it).describedAs("tables to reset").contains("activity", "sleep") }
}
