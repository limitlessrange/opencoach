package dev.garmincoach.app.web

import dev.garmincoach.app.persistence.UserScope
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.sync.SyncOutcome
import dev.garmincoach.core.sync.SyncRunStatus
import dev.garmincoach.core.sync.SyncService
import dev.garmincoach.core.sync.SyncTrigger
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

/**
 * ADR 0033 section 4: `backfill` of `GET /api/sync/status` on real Postgres, from the real stream states, the sleep rows and a real sync
 * against the loopback Garmin (WireMock). `daysPlanned` is `garmincoach.sync.backfill-days` (10 here), never a constant of a client.
 */
class SyncBackfillProgressTest : OnboardingWebTestBase() {

    @Autowired lateinit var syncService: SyncService

    private fun sleepDay(daysAgo: Long) = db.update(
        "INSERT INTO sleep (user_id, calendar_date, raw, synced_at) VALUES (?, ?, '{}'::jsonb, now())", owner, today.minusDays(daysAgo),
    )

    private fun status(): String = body(get("/api/sync/status").andExpect { status { isOk() } })

    @Test
    fun `without a key the mode is not CONNECTED and backfill is null`() {
        get("/api/sync/status").andExpect { status { isOk() }; jsonPath("$.backfill") { value(null) } }

        put("/api/functions/garmin", """{"answer":"NO"}""")
        get("/api/sync/status").andExpect { jsonPath("$.backfill") { value(null) } }
    }

    @Test
    fun `daysIn is the minimum over SLEEP and HRV of today minus the oldest synced date plus one, clamped to the planned days`() {
        storeKey()
        syncState("SLEEP", oldestDaysAgo = 6, complete = false)
        syncState("HRV", oldestDaysAgo = 3, complete = false)
        syncState("ACTIVITIES", oldestDaysAgo = 9, complete = false)

        get("/api/sync/status").andExpect {
            jsonPath("$.backfill.daysPlanned") { value(10) }
            jsonPath("$.backfill.daysIn") { value(4) }
            jsonPath("$.backfill.complete") { value(false) }
        }

        db.update("UPDATE sync_state SET oldest_synced_date = ? WHERE stream IN ('SLEEP','HRV')", today.minusDays(400))
        get("/api/sync/status").andExpect { jsonPath("$.backfill.daysIn") { value(10) } }
    }

    @Test
    fun `an advice stream without an oldest date counts as zero days in`() {
        storeKey()
        syncState("SLEEP", oldestDaysAgo = 9, complete = false)

        get("/api/sync/status").andExpect { jsonPath("$.backfill.daysIn") { value(0) } }
    }

    @Test
    fun `a new watch has fewer data days than the call needs, even when the whole window is synced`() {
        storeKey()
        syncState("SLEEP", oldestDaysAgo = 9, complete = true)
        syncState("HRV", oldestDaysAgo = 9, complete = true)
        sleepDay(0)
        sleepDay(1)
        sleepDay(2)
        sleepDay(10) // one day before the planned window of 10 days: not counted

        get("/api/sync/status").andExpect {
            jsonPath("$.backfill.daysIn") { value(10) }
            jsonPath("$.backfill.daysWithData") { value(3) }
            jsonPath("$.backfill.normalNeeds") { value(14) }
        }
    }

    @Test
    fun `complete only when every stream completed its backfill, the contract fixture of a half way first sync`() {
        storeKey()
        syncState("SLEEP", oldestDaysAgo = 5, complete = false)
        syncState("HRV", oldestDaysAgo = 4, complete = false)
        sleepDay(0)
        sleepDay(4)

        val json = status()

        assertFixture("sync-status-backfill.json", json)
        assertThat(json).contains("\"backfill\":{\"daysPlanned\":10,\"daysIn\":5,\"daysWithData\":2,\"normalNeeds\":14,\"complete\":false,\"active\":true}")
        assertThat(json).doesNotContain(TEST_KEY)
    }

    @Test
    fun `active follows the first-sync gate, never complete`() {
        // E18: a new user (no completed onboarding) with a key set now, SLEEP and HRV open: the first sync runs.
        storeKey()
        syncState("SLEEP", oldestDaysAgo = 5, complete = false)
        syncState("HRV", oldestDaysAgo = 5, complete = false)
        syncState("FOOD_LOG", oldestDaysAgo = null, complete = false)
        get("/api/sync/status").andExpect { jsonPath("$.backfill.active") { value(true) }; jsonPath("$.backfill.complete") { value(false) } }

        // SLEEP and HRV complete, FOOD_LOG keeps failing: no longer active, while complete stays false.
        db.update("UPDATE sync_state SET backfill_completed_at = now() WHERE stream IN ('SLEEP','HRV')")
        get("/api/sync/status").andExpect { jsonPath("$.backfill.active") { value(false) }; jsonPath("$.backfill.complete") { value(false) } }
    }

    @Test
    fun `active is false for an existing user, and for a key set 24 hours ago or more`() {
        syncState("SLEEP", oldestDaysAgo = 5, complete = false)
        storeKey(keySetAt = clock.instant().minus(java.time.Duration.ofHours(24)))
        get("/api/sync/status").andExpect { jsonPath("$.backfill.active") { value(false) } }

        storeKey()
        get("/api/sync/status").andExpect { jsonPath("$.backfill.active") { value(true) } }
        db.update(
            "INSERT INTO user_onboarding (user_id, step, completed_at, completed_via, updated_at) VALUES (?, 'COACH', now(), 'EXISTING', now())", owner,
        )
        get("/api/sync/status").andExpect { jsonPath("$.backfill.active") { value(false) } }
    }

    @Test
    fun `a real first sync against the stub completes the backfill and a short history stays under what the call needs`() {
        storeKey()
        // The fixture nights are those of 16 and 17 November 2026: the clock stands on the day the stub's history ends.
        (clock as dev.garmincoach.app.support.MutableClock).now = java.time.Instant.parse("2026-11-17T12:00:30Z")

        val outcome = UserScope.run(owner) { syncService.run(UserId(owner), SyncTrigger.MANUAL) }

        assertThat((outcome as SyncOutcome.Completed).run.status).isEqualTo(SyncRunStatus.SUCCEEDED)
        get("/api/sync/status").andExpect {
            jsonPath("$.backfill.daysPlanned") { value(10) }
            jsonPath("$.backfill.daysIn") { value(10) }
            jsonPath("$.backfill.complete") { value(true) }
            jsonPath("$.backfill.normalNeeds") { value(14) }
        }
        val withData = db.queryForObject("SELECT count(DISTINCT calendar_date) FROM sleep WHERE user_id = ?", Int::class.java, owner)
        assertThat(withData).describedAs("the fixture watch has a couple of nights, a new watch").isBetween(1, 13)
        get("/api/sync/status").andExpect { jsonPath("$.backfill.daysWithData") { value(withData) } }
    }
}
