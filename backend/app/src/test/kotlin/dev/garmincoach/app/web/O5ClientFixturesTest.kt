package dev.garmincoach.app.web

import dev.garmincoach.core.sync.SyncService
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.TestPropertySource

/**
 * ADR 0033 client batch O5 (the first-sync strip, Vandaag during the first sync, flow steps): the contract fixtures the clients decode,
 * produced by these STRICT shape tests (`GARMINCOACH_WRITE_FIXTURES=1` writes them). Synthetic data, the temp key file and the loopback
 * WireMock only. `daysPlanned` is the real configuration (180), not the 10 of the other end-to-end tests.
 */
@TestPropertySource(properties = ["garmincoach.sync.backfill-days=180"])
class O5ClientFixturesTest : OnboardingWebTestBase() {

    @Autowired lateinit var syncService: SyncService

    private val allStreams = listOf(
        "DAILY_SUMMARY", "SLEEP", "HRV", "BODY_BATTERY", "STRESS", "VO2_MAX", "DAILY_HEART_RATE", "ACTIVITIES",
        "FITNESS_AGE", "HEART_RATE_ZONES", "WEIGHT", "WEIGHT_GOAL", "FOOD_LOG",
    )

    private fun sleepDays(count: Int) {
        for (i in 0 until count) {
            db.update(
                "INSERT INTO sleep (user_id, calendar_date, raw, synced_at) VALUES (?, ?, '{}'::jsonb, now())", owner, today.minusDays(i.toLong()),
            )
        }
    }

    /** SLEEP and HRV (the advice streams) reach back to [daysIn] days; with [complete] every stream finished its backfill. */
    private fun progress(daysIn: Int, sleepDays: Int, complete: Boolean = false) {
        storeKey()
        val streams = if (complete) allStreams else listOf("SLEEP", "HRV")
        for (stream in streams) syncState(stream, oldestDaysAgo = (daysIn - 1).toLong(), complete = complete)
        sleepDays(sleepDays)
    }

    private fun failedRun() {
        db.update(
            "INSERT INTO sync_run (user_id, trigger, status, started_at, finished_at, error) VALUES (?, 'MANUAL', 'FAILED', ?::timestamptz, ?::timestamptz, ?)",
            owner, "2026-12-05T09:10:00Z", "2026-12-05T09:10:07Z", "Garmin rejected the key (401)",
        )
    }

    private fun syncStatus(): String = body(get("/api/sync/status").andExpect { status { isOk() } })

    private fun backfill(json: String, daysIn: Int, daysWithData: Int, complete: Boolean, active: Boolean) {
        assertThat(json).contains(
            "\"backfill\":{\"daysPlanned\":180,\"daysIn\":$daysIn,\"daysWithData\":$daysWithData,\"normalNeeds\":14,\"complete\":$complete,\"active\":$active}",
        )
        assertThat(json).doesNotContain(TEST_KEY)
    }

    // ------------------------------------------------------------------------------------------------ the strip states (ADR 0033 section 4)

    @Test
    fun `a first sync that just started has no data day yet`() {
        progress(daysIn = 3, sleepDays = 0)

        val json = syncStatus()

        assertFixture("sync-status-backfill-progress-start.json", json)
        backfill(json, daysIn = 3, daysWithData = 0, complete = false, active = true)
        assertThat(json).contains("\"running\":false", "\"lastRun\":null")
    }

    @Test
    fun `a first sync with fewer data days than the call needs is learning`() {
        progress(daysIn = 39, sleepDays = 6)

        val json = syncStatus()

        assertFixture("sync-status-backfill-progress-learning.json", json)
        backfill(json, daysIn = 39, daysWithData = 6, complete = false, active = true)
    }

    @Test
    fun `a first sync with enough data days and the window not yet reached is known`() {
        progress(daysIn = 100, sleepDays = 60)

        val json = syncStatus()

        assertFixture("sync-status-backfill-progress-known.json", json)
        backfill(json, daysIn = 100, daysWithData = 60, complete = false, active = true)
    }

    @Test
    fun `a first sync that reached the whole window but is not complete rests`() {
        progress(daysIn = 180, sleepDays = 120)
        db.update("UPDATE sync_state SET backfill_completed_at = NULL WHERE stream = 'HRV'")

        val json = syncStatus()

        assertFixture("sync-status-backfill-rest.json", json)
        backfill(json, daysIn = 180, daysWithData = 120, complete = false, active = true)
    }

    @Test
    fun `a complete first sync with enough data days is done`() {
        progress(daysIn = 180, sleepDays = 150, complete = true)

        val json = syncStatus()

        assertFixture("sync-status-backfill-done.json", json)
        backfill(json, daysIn = 180, daysWithData = 150, complete = true, active = false)
    }

    @Test
    fun `a complete first sync one data day short of what the call needs is short-one`() {
        progress(daysIn = 180, sleepDays = 13, complete = true)

        val json = syncStatus()

        assertFixture("sync-status-backfill-short-one.json", json)
        backfill(json, daysIn = 180, daysWithData = 13, complete = true, active = false)
    }

    @Test
    fun `a complete first sync several data days short of what the call needs is short`() {
        progress(daysIn = 180, sleepDays = 5, complete = true)

        val json = syncStatus()

        assertFixture("sync-status-backfill-short.json", json)
        backfill(json, daysIn = 180, daysWithData = 5, complete = true, active = false)
    }

    @Test
    fun `a first sync whose last run failed and is not running carries the failed run`() {
        progress(daysIn = 39, sleepDays = 6)
        failedRun()

        val json = syncStatus()

        assertFixture("sync-status-backfill-failed.json", json)
        backfill(json, daysIn = 39, daysWithData = 6, complete = false, active = true)
        assertThat(json).contains("\"running\":false", "\"status\":\"FAILED\"", "\"error\":\"Garmin rejected the key (401)\"")
    }

    // ------------------------------------------------------------------------------------------------ Vandaag during the first sync

    @Test
    fun `status for a connected user during the first sync has an INSUFFICIENT_DATA call on the Garmin basis and a pending night`() {
        progress(daysIn = 3, sleepDays = 0)

        val json = body(get("/api/status").andExpect { status { isOk() } })

        assertFixture("status-first-sync.json", json)
        assertThat(json).contains("\"INSUFFICIENT_DATA\"", "\"basis\":\"GARMIN\"", "\"PENDING\"")
    }

    @Test
    fun `home for a connected user during the first sync has an INSUFFICIENT_DATA call on the Garmin basis and warming-up ranges`() {
        progress(daysIn = 3, sleepDays = 0)

        val json = body(get("/api/home").andExpect { status { isOk() } })

        assertFixture("home-first-sync.json", json)
        assertThat(json).contains("\"status\":\"INSUFFICIENT_DATA\"", "\"basis\":\"GARMIN\"", "\"lastSyncedAt\":null", "\"status\":\"WARMING_UP\"")
    }

    // ------------------------------------------------------------------------------------------------ the flow steps

    @Test
    fun `saving step GARMIN answers the view of the flow at step 1`() {
        val json = body(put("/api/onboarding", """{"step":"GARMIN"}""").andExpect { status { isOk() } })

        assertFixture("onboarding-step-garmin.json", json)
        assertThat(json).contains("\"show\":true", "\"step\":\"GARMIN\"", "\"completedAt\":null", "\"completedVia\":null")
    }

    @Test
    fun `saving step COACH answers the view of the flow at step 3`() {
        val json = body(put("/api/onboarding", """{"step":"COACH"}""").andExpect { status { isOk() } })

        assertFixture("onboarding-step-coach.json", json)
        assertThat(json).contains("\"show\":true", "\"step\":\"COACH\"", "\"completedAt\":null", "\"completedVia\":null")
    }

    @Test
    fun `finishing from step 3 answers a view equal to the onboarding-done fixture`() {
        put("/api/onboarding", """{"step":"COACH"}""").andExpect { status { isOk() } }

        val json = body(post("/api/onboarding/finish", """{"via":"DONE"}""").andExpect { status { isOk() } })

        // The same bytes as the existing onboarding-done.json (OnboardingEndToEndTest): no second file is needed.
        assertFixture("onboarding-done.json", json)
        assertThat(json).contains("\"show\":false", "\"step\":\"COACH\"", "\"completedVia\":\"DONE\"")
    }

    @Test
    fun `a user who has not answered the Garmin question is PENDING with a null answer`() {
        val json = body(get("/api/functions").andExpect { status { isOk() } })

        assertFixture("functions-pending-unanswered.json", json)
        assertThat(json).contains("\"garmin\":\"PENDING\"", "\"garminAnswer\":null")
    }

    // ------------------------------------------------------------------------------------------------ POST /api/sync

    @Test
    fun `requesting a sync with a key answers 202 STARTED`() {
        storeKey()

        val result = post("/api/sync", null).andExpect { status { isAccepted() } }
        val json = body(result)
        // The run goes on in the background against the loopback Garmin: let it end before the next test resets the world.
        awaitIdle()

        assertFixture("sync-post-started.json", json)
        assertThat(json).isEqualTo("{\"result\":\"STARTED\"}")
    }

    @Test
    fun `requesting a sync that cannot run answers 503 DISABLED with a fixed reason`() {
        // The owner without a key gets a reason that names a server path (machine specific, the owner's server only); a disabled user's
        // reason has the same shape with fixed words, so the fixture stays stable. The user is enabled again at once.
        db.update("UPDATE app_user SET disabled_at = now() WHERE id = ?", owner)
        try {
            val json = body(post("/api/sync", null).andExpect { status { isServiceUnavailable() } })

            assertFixture("sync-post-disabled.json", json)
            assertThat(json).isEqualTo("{\"result\":\"DISABLED\",\"reason\":\"This user is disabled or no longer exists\"}")
        } finally {
            db.update("UPDATE app_user SET disabled_at = NULL WHERE id = ?", owner)
        }
    }

    private fun awaitIdle() {
        val deadline = System.nanoTime() + 60_000_000_000L
        while (System.nanoTime() < deadline) {
            val started = db.queryForObject("SELECT count(*) FROM sync_run", Int::class.java) ?: 0
            val open = db.queryForObject("SELECT count(*) FROM sync_run WHERE finished_at IS NULL", Int::class.java) ?: 0
            if (!syncService.isRunning && started > 0 && open == 0) return
            Thread.sleep(POLL_MILLIS)
        }
        error("the background sync did not end within 60 seconds")
    }

    private companion object {
        const val POLL_MILLIS = 100L
    }
}
