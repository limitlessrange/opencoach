package dev.garmincoach.core.notify

import dev.garmincoach.core.energy.CurvePoint
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * ADR 0034 section 7 (T6, the low-energy push): one behaviour per test. The sync zone is Amsterdam. The randomized invariant (EB1) is
 * `NotificationPlannerEnergyPropertyTest`.
 */
class NotificationPlannerEnergyTest {
    private val zone = ZoneId.of("Europe/Amsterdam")
    private val planner = NotificationPlanner(Clock.systemUTC(), zone)

    private fun at(local: String): Instant = LocalDateTime.parse(local).atZone(zone).toInstant()

    private val subscribed = at("2026-11-01T12:00")

    private val base = NotificationSettings(
        enabled = true,
        types = PushTypes(workout = true, weighIn = false, bodyCheck = true, garmin = true, week = false, energyLow = true),
        weighCadence = WeighCadence.OFF,
        quietFrom = LocalTime.of(21, 30),
        quietTo = LocalTime.of(7, 0),
        dailyCap = 2,
        details = false,
        pausedUntil = null,
        language = "nl",
    )

    private fun line(vararg points: Pair<String, Int>) = points.map { (time, level) -> CurvePoint(at("2026-12-02T$time"), level) }

    private fun snapshot(threshold: Int, vararg points: Pair<String, Int>, garmin: GarminHealth = GarminHealth(null, null, null)) =
        NotificationSnapshot(garmin = garmin, firstSubscriptionAt = subscribed, energy = EnergyLowInput(threshold, line(*points)))

    private fun plan(
        snapshot: NotificationSnapshot,
        now: String,
        settings: NotificationSettings = base,
        ledger: List<SentPush> = emptyList(),
        scope: NotificationScope = NotificationScope.ALL,
    ) = planner.plan(settings, ledger, snapshot, at(now), scope)

    @Test
    fun `a fresh value that crossed below the threshold after quiet end gives one T6 that names the time`() {
        // The liveness case of EB1: 40 at 13:00, 22 at 14:20, seen at 14:30, threshold 25, quiet 21:30-07:00.
        val planned = plan(snapshot(25, "13:00" to 40, "14:20" to 22), "2026-12-02T14:30")

        assertThat(planned?.type).isEqualTo(PushType.ENERGY_LOW)
        assertThat(planned?.subjects).containsExactly("low:2026-12-02")
        assertThat(planned?.payload?.body).isEqualTo("Rond 14:20 was je energie laag. Rust even, als dat kan.")
        assertThat(planned?.payload?.url).isEqualTo("/energie")
    }

    @Test
    fun `T6 goes before T4 when both are due`() {
        val rejected = GarminHealth(rejectedAt = at("2026-12-02T10:00"), lastSuccessAt = null, lastAttemptAt = null)
        val both = snapshot(25, "13:00" to 40, "14:20" to 22, garmin = rejected)

        assertThat(plan(both, "2026-12-02T14:30")?.type).isEqualTo(PushType.ENERGY_LOW)
        // Once T6 is in the ledger (an hour back), T4 is next.
        val ledger = listOf(SentPush(PushType.ENERGY_LOW, "low:2026-12-02", at("2026-12-02T13:25"), LocalDate.parse("2026-12-02")))
        assertThat(plan(both, "2026-12-02T14:30", ledger = ledger)?.type).isEqualTo(PushType.GARMIN)
    }

    @Test
    fun `a value that recovers and drops again gives no second push that day`() {
        val dipTwice = snapshot(25, "10:00" to 50, "11:00" to 20, "12:30" to 60, "15:00" to 18)
        val first = plan(snapshot(25, "10:00" to 50, "11:00" to 20), "2026-12-02T11:10")
        assertThat(first?.type).isEqualTo(PushType.ENERGY_LOW)
        val ledger = listOf(SentPush(PushType.ENERGY_LOW, first?.subjects.orEmpty().single(), at("2026-12-02T11:10"), LocalDate.parse("2026-12-02")))

        assertThat(plan(dipTwice, "2026-12-02T15:05", ledger = ledger)).describedAs("the second drop, hours after the gap of 60 minutes").isNull()
        // The next day starts fresh.
        val tomorrow = NotificationSnapshot(
            firstSubscriptionAt = subscribed,
            energy = EnergyLowInput(25, listOf(CurvePoint(at("2026-12-03T09:00"), 70), CurvePoint(at("2026-12-03T12:00"), 20))),
        )
        assertThat(plan(tomorrow, "2026-12-03T12:05", ledger = ledger)?.subjects).containsExactly("low:2026-12-03")
    }

    @Test
    fun `waking up below the threshold gives no push`() {
        assertThat(plan(snapshot(25, "07:00" to 20, "08:00" to 18, "09:00" to 15), "2026-12-02T09:10")).isNull()
        // Above the threshold before quiet end (07:00) does not count as a crossing either.
        assertThat(plan(snapshot(25, "05:00" to 90, "07:30" to 20, "09:00" to 15), "2026-12-02T09:10")).isNull()
    }

    @Test
    fun `a value at the threshold counts as low, one above does not`() {
        assertThat(plan(snapshot(25, "10:00" to 40, "11:00" to 25), "2026-12-02T11:05")?.type).isEqualTo(PushType.ENERGY_LOW)
        assertThat(plan(snapshot(25, "10:00" to 40, "11:00" to 26), "2026-12-02T11:05")).isNull()
    }

    @Test
    fun `a value older than 45 minutes never triggers, one of exactly 45 minutes does`() {
        val dip = snapshot(25, "10:00" to 40, "13:00" to 20)

        assertThat(plan(dip, "2026-12-02T13:45")?.type).isEqualTo(PushType.ENERGY_LOW)
        assertThat(plan(dip, "2026-12-02T13:46")).describedAs("a stale value").isNull()
        // A later fresh value still can.
        val later = snapshot(25, "10:00" to 40, "13:00" to 20, "14:30" to 19)
        assertThat(plan(later, "2026-12-02T14:35")?.type).isEqualTo(PushType.ENERGY_LOW)
    }

    @Test
    fun `a dip in quiet hours is not pushed, and not when quiet hours end later`() {
        val evening = snapshot(25, "19:00" to 60, "21:40" to 20)
        assertThat(plan(evening, "2026-12-02T21:45")).describedAs("21:45 is quiet").isNull()
        val noQuiet = base.copy(quietFrom = LocalTime.of(22, 0), quietTo = LocalTime.of(22, 0))
        assertThat(plan(evening, "2026-12-02T21:45", settings = noQuiet)?.type).describedAs("no quiet hours").isEqualTo(PushType.ENERGY_LOW)
    }

    @Test
    fun `with a daytime quiet window the day starts at midnight before it and at its end after it (D12)`() {
        val daytime = base.copy(quietFrom = LocalTime.of(13, 0), quietTo = LocalTime.of(15, 0))

        // Before the window has been reached the morning counts: 40 at 10:00, 22 at 12:20, seen at 12:30.
        assertThat(plan(snapshot(25, "10:00" to 40, "12:20" to 22), "2026-12-02T12:30", settings = daytime)?.type)
            .describedAs("a daytime window not yet reached does not hold the morning back").isEqualTo(PushType.ENERGY_LOW)
        // After the window only points from its end count: the morning high is no crossing at 16:00.
        assertThat(plan(snapshot(25, "10:00" to 40, "15:40" to 22), "2026-12-02T16:00", settings = daytime)).isNull()
        assertThat(plan(snapshot(25, "10:00" to 40, "15:10" to 40, "15:40" to 22), "2026-12-02T16:00", settings = daytime)?.type)
            .isEqualTo(PushType.ENERGY_LOW)
    }

    @Test
    fun `T6 is held when the switch is off or Energie is out of scope`() {
        val dip = snapshot(25, "13:00" to 40, "14:20" to 22)
        val off = base.copy(types = base.types.copy(energyLow = false))

        assertThat(plan(dip, "2026-12-02T14:30", settings = off)).isNull()
        assertThat(plan(dip, "2026-12-02T14:30", scope = NotificationScope(week = true, weight = true, garmin = true, energy = false))).isNull()
        assertThat(plan(NotificationSnapshot(firstSubscriptionAt = subscribed), "2026-12-02T14:30")).describedAs("no line read").isNull()
    }

    @Test
    fun `T6 obeys the global rules, the 60 minute gap and the daily cap`() {
        val dip = snapshot(25, "13:00" to 40, "14:20" to 22)
        val gap = listOf(SentPush(PushType.WORKOUT, "9", at("2026-12-02T13:50"), LocalDate.parse("2026-12-02")))
        val capped = listOf(
            SentPush(PushType.WORKOUT, "1", at("2026-12-02T08:00"), LocalDate.parse("2026-12-02")),
            SentPush(PushType.WEEK, "w", at("2026-12-02T10:00"), LocalDate.parse("2026-12-02")),
        )

        assertThat(plan(dip, "2026-12-02T14:30", ledger = gap)).describedAs("40 minutes after a push").isNull()
        assertThat(plan(dip, "2026-12-02T14:30", ledger = capped)).describedAs("the cap of 2 is used").isNull()
        assertThat(plan(dip, "2026-12-02T14:30", settings = base.copy(pausedUntil = at("2026-12-02T18:00")))).isNull()
    }

    @Test
    fun `the time is the local sync-zone time of the point, also on the day summer time starts and ends`() {
        fun body(utcPoint: String, now: String): String? {
            val points = listOf(CurvePoint(Instant.parse(utcPoint).minus(Duration.ofHours(2)), 70), CurvePoint(Instant.parse(utcPoint), 20))
            val snap = NotificationSnapshot(firstSubscriptionAt = subscribed, energy = EnergyLowInput(25, points))
            return planner.plan(base, emptyList(), snap, Instant.parse(now), NotificationScope.ALL)?.payload?.body
        }
        // 2026-03-29: clocks go 02:00 -> 03:00; 10:20Z is 12:20 local (CEST).
        assertThat(body("2026-03-29T10:20:00Z", "2026-03-29T10:30:00Z")).startsWith("Rond 12:20")
        // 2026-10-25: clocks go 03:00 -> 02:00; 12:20Z is 13:20 local (CET).
        assertThat(body("2026-10-25T12:20:00Z", "2026-10-25T12:30:00Z")).startsWith("Rond 13:20")
    }
}
