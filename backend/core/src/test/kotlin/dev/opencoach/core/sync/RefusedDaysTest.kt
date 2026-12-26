package dev.opencoach.core.sync

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.food.FoodSlot
import dev.opencoach.core.food.GarminFoodDay
import dev.opencoach.core.food.GarminFoodItem
import dev.opencoach.core.food.GarminFoodLog
import dev.opencoach.core.food.ValidatedGarminFood
import dev.opencoach.core.model.RawJson
import dev.opencoach.core.sync.port.GarminSourceException
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** ADR 0048 R41 (issue #307): a day Garmin refuses does not hold up the days behind it. */
class RefusedDaysTest {
    private val clock = object : Clock() {
        var now: Instant = Instant.parse("2026-11-18T08:00:00Z")
        override fun instant() = now
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = this
    }
    private val firstDay = LocalDate.parse("2026-11-18")
    private val source = FakeGarminDataSource()
    private val wellness = FakeWellnessRepository()
    private val states = FakeSyncStateRepository()

    /** The days Garmin refuses, and with what. */
    private var refused: (LocalDate) -> Boolean = { false }
    private var failure: () -> Throwable = { GarminSourceException.Unavailable("HTTP 500") }

    private fun service(vararg streams: SyncStream, keepFrom: LocalDate? = null) = SyncService(
        source, wellness, FakeActivityRepository(), FakeProgressSnapshotRepository(), states, FakeSyncRunRepository(),
        { SyncAvailability.Enabled }, SyncSettings(zone = ZoneOffset.UTC, overlapDays = 3), clock, streams.toList(),
        historyKeepFrom = { _, _ -> keepFrom },
    )

    private val food = service(SyncStream.SLEEP, SyncStream.FOOD_LOG)

    init {
        source.beforeCall = { if (it.name in PER_DAY_CALLS && refused(LocalDate.parse(it.arg))) throw failure() }
    }

    private fun d(offset: Long): LocalDate = firstDay.plusDays(offset)
    private fun days(vararg offsets: Long) = offsets.map { d(it) }.toSet()

    private fun SyncService.go(trigger: SyncTrigger = SyncTrigger.SCHEDULED): SyncRunStatus =
        (run(TEST_USER, trigger) as SyncOutcome.Completed).run.status

    private fun state(stream: SyncStream = SyncStream.FOOD_LOG) = states.states.getValue(stream)

    /** The offsets of the food days asked by [block], in order. */
    private fun asked(block: () -> Unit): List<Long> {
        val before = source.callsTo("foodLog").size
        block()
        return source.ranges("foodLog").drop(before).map { LocalDate.parse(it).toEpochDay() - firstDay.toEpochDay() }
    }

    private fun later(duration: Duration) {
        clock.now = clock.now.plus(duration)
    }

    /** Food of two days ago, stored and at Garmin, so a re-read of that day keeps it. */
    private fun recentFood() {
        val item = GarminFoodItem("x", FoodSlot.LUNCH, "x", 1.0, 200.0, null, null, null, RawJson("{}"))
        source.foodLogs = mapOf(d(-2) to GarminFoodLog(GarminFoodDay(d(-2), 200.0, null, null, null, RawJson("{}")), listOf(item)))
        wellness.replaceFoodLog(TEST_USER, d(-2), null, listOf(ValidatedGarminFood(item, invalid = false)))
    }

    @Test
    fun `one refused day in the first import does not stop the days before it, and the stream says it is not complete`() {
        refused = { it == d(-10) }

        val offsets = asked { assertThat(food.go()).isEqualTo(SyncRunStatus.PARTIAL) }

        assertThat(offsets).containsExactlyElementsOf((0L downTo -119L).toList())
        assertThat(state().oldestSyncedDate).isEqualTo(d(-119))
        assertThat(state().newestSyncedDate).isEqualTo(d(0))
        assertThat(state().backfillComplete).isTrue()
        assertThat(state().refusedDays).containsExactly(RefusedDay(d(-10), 1, clock.now))
        assertThat(state().lastError).contains("HTTP 500")
    }

    @Test
    fun `a refused day is given up on after three rounds, and then the run succeeds`() {
        refused = { it == d(-10) }

        val statuses = (1..4).map { food.go().also { later(Duration.ofHours(2)) } }

        assertThat(statuses).containsExactly(SyncRunStatus.PARTIAL, SyncRunStatus.PARTIAL, SyncRunStatus.PARTIAL, SyncRunStatus.SUCCEEDED)
        assertThat(state().refusedDays.single().attempts).isEqualTo(3)
        assertThat(state().lastError).isNull()
    }

    @Test
    fun `a day that was given up on is asked again a day later and from the tenth attempt a week later, without failing the run`() {
        recentFood()
        refused = { it == d(-10) }
        repeat(3) { food.go() }
        fun asksTheDay() = d(-10).toEpochDay() - firstDay.toEpochDay() in asked { assertThat(food.go()).isEqualTo(SyncRunStatus.SUCCEEDED) }

        later(Duration.ofHours(23))
        assertThat(asksTheDay()).describedAs("not within the day").isFalse()
        later(Duration.ofHours(1))
        assertThat(asksTheDay()).isTrue()
        repeat(6) {
            later(Duration.ofDays(1))
            assertThat(asksTheDay()).isTrue()
        }
        assertThat(state().refusedDays.single().attempts).isEqualTo(10)

        later(Duration.ofDays(6))
        assertThat(asksTheDay()).describedAs("from the tenth attempt once a week").isFalse()
        later(Duration.ofDays(1))
        assertThat(asksTheDay()).isTrue()
    }

    @Test
    fun `a refused day that Garmin answers again is stored and forgotten`() {
        refused = { it == d(-10) }
        food.go()
        refused = { false }

        val offsets = asked { assertThat(food.go(SyncTrigger.MANUAL)).isEqualTo(SyncRunStatus.SUCCEEDED) }

        assertThat(offsets).containsExactly(-3, -2, -1, 0, -10)
        assertThat(state().refusedDays).isEmpty()
        assertThat(state().oldestSyncedDate).isEqualTo(d(-119))
    }

    @Test
    fun `a refused day among the re-read days lets today through`() {
        food.go()
        refused = { it == d(-1) }

        val offsets = asked { assertThat(food.go(SyncTrigger.MANUAL)).isEqualTo(SyncRunStatus.PARTIAL) }

        assertThat(offsets).containsExactly(-3, -2, -1, 0)
        assertThat(state().refusedDays.single().date).isEqualTo(d(-1))
    }

    @Test
    fun `a refused first day is remembered as soon as a later one answers`() {
        refused = { it == d(0) }

        food.go()

        assertThat(state().newestSyncedDate).isEqualTo(d(0))
        assertThat(state().refusedDays).containsExactly(RefusedDay(d(0), 1, clock.now))
        assertThat(state().backfillComplete).isTrue()
    }

    @Test
    fun `when Garmin refuses every day it is an outage and no day is counted or stepped over`() {
        food.go()
        val before = state()
        recentFood()
        refused = { true }

        repeat(5) {
            later(Duration.ofHours(2))
            assertThat(asked { assertThat(food.go()).isEqualTo(SyncRunStatus.PARTIAL) }).containsExactly(-3, -2, -1, 0)
        }

        assertThat(state().refusedDays).isEmpty()
        assertThat(state().oldestSyncedDate).isEqualTo(before.oldestSyncedDate)
        assertThat(state().newestSyncedDate).isEqualTo(before.newestSyncedDate)
        assertThat(state().lastError).contains("HTTP 500")

        refused = { false }
        assertThat(food.go()).isEqualTo(SyncRunStatus.SUCCEEDED)
        assertThat(state().refusedSince).isNull()
    }

    @Test
    fun `a first import that is refused on every day asks five days and the far end, and starts again at today`() {
        refused = { true }

        repeat(2) { assertThat(asked { food.go() }).containsExactly(0, -1, -2, -3, -4, -119) }
        assertThat(state().oldestSyncedDate).isNull()
        assertThat(state().backfillComplete).isFalse()
        assertThat(state().refusedDays).isEmpty()
    }

    /** Every day of the coverage is stored or remembered: nothing is lost in silence. */
    private fun assertNothingLost(refusedDays: Set<LocalDate>) {
        val covered = generateSequence(state().oldestSyncedDate!!) { it.plusDays(1) }.takeWhile { !it.isAfter(state().newestSyncedDate!!) }.toSet()
        assertThat(state().refusedDays.map { it.date }).containsExactlyInAnyOrderElementsOf(covered intersect refusedDays)
        val answered = source.ranges("foodLog").map { LocalDate.parse(it) }.toSet() - refusedDays
        assertThat(answered).containsAll(covered - refusedDays)
    }

    @Test
    fun `a first import whose newest weeks are refused still gets to the days before them`() {
        val row = (0L downTo -11L).map { d(it) }.toSet()
        refused = { it in row }

        assertThat(asked { food.go() }).containsExactly(0, -1, -2, -3, -4, -119)
        assertThat(state().oldestSyncedDate).describedAs("the far day was not adjoining, so it is not covered").isEqualTo(d(-4))
        assertThat(state().refusedSince).isNull()
        assertNothingLost(row)
        repeat(2) { food.go() }

        assertThat(state().oldestSyncedDate).isEqualTo(d(-119))
        assertThat(state().backfillComplete).isTrue()
        assertNothingLost(row)
    }

    @Test
    fun `after a pause a row of refused days longer than the limit does not keep today away`() {
        food.go()
        later(Duration.ofDays(12))
        val row = (-3L..9L).map { d(it) }.toSet() // the whole start of the plan
        refused = { it in row }

        val first = asked { assertThat(food.go()).isEqualTo(SyncRunStatus.PARTIAL) }
        assertThat(first).startsWith(-3, -2, -1, 0, 1).contains(12)
        assertThat(state().newestSyncedDate).isEqualTo(d(1))
        assertNothingLost(row)
        repeat(4) {
            later(Duration.ofHours(2))
            food.go()
        }

        assertThat(state().newestSyncedDate).isEqualTo(d(12))
        assertNothingLost(row)
    }

    @Test
    fun `days still in their first attempts keep the run from succeeding, also when there are more than one run asks again`() {
        refused = { it.isBefore(d(-20)) && !it.isBefore(d(-32)) }
        repeat(2) { food.go() } // ten remembered, five of them asked twice
        refused = { false }

        assertThat(food.go()).describedAs("five asked again, five still open").isEqualTo(SyncRunStatus.PARTIAL)
        assertThat(state().refusedDays).hasSize(5)
        assertThat(state().lastError).contains("5 refused days")
        assertThat(food.go()).isEqualTo(SyncRunStatus.SUCCEEDED)
        assertThat(state().refusedDays).isEmpty()
    }

    @Test
    fun `a run asks at most five remembered days again, and a fresh one goes before those that were given up on`() {
        val given = (-30L..-25L).map { RefusedDay(d(it), 4, clock.now.minus(Duration.ofDays(30))) }
        val fresh = RefusedDay(d(-40), 1, clock.now)
        states.save(
            TEST_USER,
            SyncState(SyncStream.FOOD_LOG, d(-119), d(0), backfillCompletedAt = clock.now, refusedDays = given + fresh),
        )

        val offsets = asked { assertThat(food.go(SyncTrigger.MANUAL)).isEqualTo(SyncRunStatus.SUCCEEDED) }

        assertThat(offsets).hasSize(4 + 5).startsWith(-3, -2, -1, 0, -40)
        assertThat(state().refusedDays).hasSize(2)
    }

    @Test
    fun `a rate limit after a day was stepped over, or while asking one again, does not lose the remembered day`() {
        source.beforeCall = {
            if (it.name == "foodLog" && it.arg == "${d(-10)}") throw GarminSourceException.Unavailable("HTTP 500")
            if (it.name == "foodLog" && it.arg == "${d(-15)}") throw GarminSourceException.RateLimited("429")
        }
        assertThat(food.go()).isEqualTo(SyncRunStatus.FAILED)
        assertThat(state().refusedDays).containsExactly(RefusedDay(d(-10), 1, clock.now))
        assertThat(state().oldestSyncedDate).isEqualTo(d(-14))

        source.beforeCall = { if (it.name == "foodLog" && it.arg == "${d(-10)}") throw GarminSourceException.RateLimited("429") }
        assertThat(food.go()).describedAs("the retry itself is rate limited").isEqualTo(SyncRunStatus.FAILED)
        assertThat(state().refusedDays).containsExactly(RefusedDay(d(-10), 1, clock.now))
        assertThat(state().oldestSyncedDate).isEqualTo(d(-119))
    }

    @Test
    fun `a food log that Garmin refuses for a full day no longer fails the run when there is no food in it, and is asked once a day`() {
        refused = { true }
        assertThat(food.go()).isEqualTo(SyncRunStatus.PARTIAL)
        later(Duration.ofHours(23))
        assertThat(food.go()).describedAs("within the day").isEqualTo(SyncRunStatus.PARTIAL)

        later(Duration.ofHours(1)) // 08:00 the next day, asked at 07:00
        assertThat(asked { assertThat(food.go()).isEqualTo(SyncRunStatus.SUCCEEDED) }).describedAs("later that day").isEmpty()
        assertThat(asked { assertThat(food.go(SyncTrigger.MANUAL)).isEqualTo(SyncRunStatus.SUCCEEDED) }).describedAs("Sync nu").hasSize(6)

        later(Duration.ofDays(1))
        assertThat(asked { assertThat(food.go()).isEqualTo(SyncRunStatus.SUCCEEDED) }).describedAs("the next day").hasSize(6)
        assertThat(state().lastError).describedAs("the reason stays on the stream").contains("HTTP 500")
        assertThat(asked { food.go() }).describedAs("later the next day").isEmpty()
    }

    @Test
    fun `a food log refused for good keeps failing the run of a person who has recent food in it`() {
        food.go()
        recentFood()
        refused = { true }
        food.go()
        // Also after 30 days: the refusal itself must not make them someone without food.
        for (days in listOf(2L, 40L)) {
            later(Duration.ofDays(days))
            assertThat(food.go()).`as`("$days days on").isEqualTo(SyncRunStatus.PARTIAL)
            assertThat(state().lastError).contains("HTTP 500")
        }
    }

    @Test
    fun `once Garmin answers again the import that was refused for good starts by itself`() {
        refused = { true }
        food.go()
        later(Duration.ofDays(1))
        food.go()
        refused = { false }
        later(Duration.ofDays(1))

        assertThat(asked { assertThat(food.go()).isEqualTo(SyncRunStatus.SUCCEEDED) }).hasSize(120)
        assertThat(state().refusedSince).isNull()
        assertThat(state().backfillComplete).isTrue()
    }

    @Test
    fun `a long row of refused days is stepped over five a run, and the import still gets behind it`() {
        refused = { it.isBefore(d(-20)) && !it.isBefore(d(-32)) } // 12 days

        food.go()
        assertThat(state().oldestSyncedDate).isEqualTo(d(-25))
        assertThat(state().backfillComplete).isFalse()
        repeat(2) { food.go() }

        assertThat(state().oldestSyncedDate).isEqualTo(d(-119))
        assertThat(state().backfillComplete).isTrue()
        assertThat(state().refusedDays).hasSize(12)
    }

    @Test
    fun `a day given up on among the re-read days is asked by every run without using up attempts, and the run ends well`() {
        recentFood()
        refused = { it == d(0) }
        repeat(3) { food.go() }

        repeat(9) {
            assertThat(asked { assertThat(food.go()).isEqualTo(SyncRunStatus.SUCCEEDED) }).contains(0)
        }
        assertThat(state().refusedDays.single().attempts).describedAs("so its next try outside them is a day away, not a week").isEqualTo(3)
    }

    @Test
    fun `a refused day that falls out of the window or of the kept history is forgotten`() {
        refused = { it == d(-10) || it == d(-119) }
        food.go()
        assertThat(state().refusedDays).hasSize(2)

        later(Duration.ofDays(1))
        food.go()
        assertThat(state().refusedDays.map { it.date }).describedAs("120 days ago is outside the window").containsExactly(d(-10))

        service(SyncStream.FOOD_LOG, keepFrom = d(-9)).go(SyncTrigger.MANUAL)
        assertThat(state().refusedDays).isEmpty()
    }

    @Test
    fun `a rate limit, a rejected key and a fault of our own still end the walk at that day`() {
        for (stop in listOf(GarminSourceException.RateLimited("429"), GarminSourceException.Unauthorized("401"), IllegalStateException("db"))) {
            states.states.clear()
            refused = { it == d(-10) }
            failure = { stop }

            val offsets = asked { food.go() }

            assertThat(offsets.last()).`as`("$stop").isEqualTo(-10)
            assertThat(state().oldestSyncedDate).`as`("$stop").isEqualTo(d(-9))
            assertThat(state().refusedDays).`as`("$stop").isEmpty()
        }
    }

    @Test
    fun `the daily heart rate steps over a refused day too, and always says so when every day is refused`() {
        val heart = service(SyncStream.SLEEP, SyncStream.DAILY_HEART_RATE)
        refused = { it == d(-5) }
        assertThat(heart.go()).isEqualTo(SyncRunStatus.PARTIAL)
        assertThat(state(SyncStream.DAILY_HEART_RATE).oldestSyncedDate).isEqualTo(d(-13))
        assertThat(state(SyncStream.DAILY_HEART_RATE).refusedDays.single().date).isEqualTo(d(-5))

        refused = { true }
        heart.go()
        later(Duration.ofDays(3))
        assertThat(heart.go()).isEqualTo(SyncRunStatus.PARTIAL)
    }

    private companion object {
        val PER_DAY_CALLS = setOf("foodLog", "dailyHeartRate")
    }
}
