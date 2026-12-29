package dev.opencoach.app.web

import dev.opencoach.app.support.MutableClock
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import java.time.Instant
import java.util.UUID

/**
 * ADR 0034 section 4.2 on real Postgres with the sync zone `Europe/Amsterdam` (the other E4 tests run in UTC): the local date of a moment, and what
 * "today or yesterday" means for a moment and for the check, follow `garmincoach.sync.zone` across midnight and across both DST changes. A zone that was
 * not wired (UTC, or a fixed offset) gives a different date in every case below.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=Europe/Amsterdam",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.sync.backfill-days=10",
        "garmincoach.sync.per-day-backfill-days=2",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.garmin.min-request-interval=0ms",
        "garmincoach.garmin.initial-backoff=1ms",
        "garmincoach.garmin.max-backoff=1ms",
    ],
)
class EnergyLogZoneEndToEndTest : OnboardingWebTestBase() {

    private fun clean() {
        for (table in listOf("energy_exercise", "energy_battery_answer", "energy_battery_day", "energy_question", "energy_moment", "energy_category", "fatigue_check", "energy_settings")) db.update("DELETE FROM $table")
    }

    @BeforeEach
    fun consentAndClean() {
        clean()
        post("/api/energy/consent", """{"version":"energie-2"}""").andExpect { status { isOk() } }
    }

    @AfterEach
    fun cleanAfter() = clean()

    private fun now(text: String) {
        (clock as MutableClock).now = Instant.parse(text)
    }

    private fun moment(at: String) = put(
        "/api/energy/moments/${UUID.randomUUID()}",
        """{"category":"REST","ownCategory":null,"at":"$at","minutes":null}""",
    )

    private fun accepted(at: String, date: String) = moment(at).andExpect {
        status { isOk() }
        jsonPath("$.date") { value(date) }
    }

    private fun refused(at: String) = moment(at).andExpect {
        status { isBadRequest() }
        jsonPath("$.code") { value("MOMENT_INVALID") }
        jsonPath("$.field") { value("at") }
    }

    @Test
    fun `a moment's local date follows the sync zone across midnight`() {
        now("2026-12-06T23:30:00Z") // 00:30 on 7 December in Amsterdam
        accepted("2026-12-06T23:10:00Z", "2026-12-07")
        accepted("2026-12-05T23:30:00Z", "2026-12-06") // 00:30 on the 6th: yesterday there
        refused("2026-12-05T22:30:00Z") // 23:30 on the 5th: two days back, though less than 48 hours ago
    }

    @Test
    fun `a moment's local date follows the sync zone when the clocks go forward`() {
        now("2026-03-29T22:30:00Z") // 00:30 CEST on 30 March; the clocks went forward at 02:00 on the 29th
        accepted("2026-03-29T22:10:00Z", "2026-03-30") // 00:10 CEST (23:10 on the 29th at a fixed +1)
        accepted("2026-03-29T21:30:00Z", "2026-03-29") // 23:30 CEST
        refused("2026-03-28T22:30:00Z") // 23:30 CET on the 28th: two days back (00:30 on the 29th at a fixed +2)
    }

    @Test
    fun `a moment's local date follows the sync zone when the clocks go back`() {
        now("2026-10-25T22:40:00Z") // 23:40 CET on 25 October; the clocks went back at 03:00 on the 25th
        accepted("2026-10-25T22:10:00Z", "2026-10-25") // 23:10 CET (00:10 on the 26th at a fixed +2)
        accepted("2026-10-24T22:30:00Z", "2026-10-25") // 00:30 CEST
        accepted("2026-10-24T21:30:00Z", "2026-10-24") // 23:30 CEST, yesterday
        refused("2026-10-23T21:30:00Z") // 23:30 CEST on the 23rd
    }

    @Test
    fun `the dates follow the sync zone across midnight`() {
        now("2026-12-06T23:30:00Z") // 7 December in Amsterdam, still the 6th in UTC
        // 2026-12-07 is group B (BODY_PAIN), 2026-12-06 is group A (BODY_WALK): each date asks its own statements, today's from the zone's today
        put("/api/energy/batteries/2026-12-07", """{"answers":{"BODY_PAIN":3}}""").andExpect { status { isOk() } }
        put("/api/energy/batteries/2026-12-06", """{"answers":{"BODY_WALK":3}}""").andExpect { status { isOk() } }
        put("/api/energy/batteries/2026-12-06", """{"answers":{"BODY_PAIN":3}}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.field") { value("item") }
        }
        put("/api/energy/batteries/2026-12-05", """{"answers":{"BODY_STRENGTH":3}}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.field") { value("date") }
        }
        put("/api/energy/batteries/2026-12-08", """{"answers":{"BODY_STRENGTH":3}}""").andExpect { status { isBadRequest() } }
        get("/api/energy/day").andExpect {
            jsonPath("$.date") { value("2026-12-07") }
            jsonPath("$.batteries.items[1].key") { value("BODY_AFTER_BREAK") }
            jsonPath("$.batteries.items[2].answer") { value(3) }
        }
    }

    @Test
    fun `the old check is retired whatever the date`() {
        now("2026-12-06T23:30:00Z")
        put("/api/energy/check/2026-12-07", """{"level":3}""").andExpect { status { isGone() } }
        put("/api/energy/check/2026-12-05", """{"level":3}""").andExpect { status { isGone() } }
    }
}
