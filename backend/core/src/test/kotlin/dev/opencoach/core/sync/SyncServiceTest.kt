package dev.opencoach.core.sync

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.food.FoodSlot
import dev.opencoach.core.food.GarminFoodDay
import dev.opencoach.core.food.GarminFoodItem
import dev.opencoach.core.food.GarminFoodLog
import dev.opencoach.core.food.ValidatedGarminFood
import dev.opencoach.core.model.RawJson
import dev.opencoach.core.model.UserId
import dev.opencoach.core.model.ActivityDetailStatus
import dev.opencoach.core.model.ActivityFileStatus
import dev.opencoach.core.sync.port.GarminSourceException
import dev.opencoach.core.sync.port.SyncStateRepository
import dev.opencoach.core.sync.port.WellnessRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class SyncServiceTest {
    private val now = Instant.parse("2026-11-18T08:00:00Z")
    private val today = LocalDate.parse("2026-11-18")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private val settings = SyncSettings(
        zone = ZoneOffset.UTC,
        backfillDays = 60,
        perDayBackfillDays = 3,
        overlapDays = 2,
        activityPageSize = 2,
        maxActivityEnrichmentsPerRun = 3,
        maxActivityEnrichmentAttempts = 2,
    )

    private val source = FakeGarminDataSource()
    private val wellness = FakeWellnessRepository()
    private val activities = FakeActivityRepository()
    private val states = FakeSyncStateRepository()
    private val runs = FakeSyncRunRepository()
    private val progress = FakeProgressSnapshotRepository()
    private var availability: SyncAvailability = SyncAvailability.Enabled

    private fun service(streams: List<SyncStream> = SyncStream.entries, settings: SyncSettings = this.settings) =
        SyncService(source, wellness, activities, progress, states, runs, { availability }, settings, clock, streams)

    private fun SyncService.runCompleted(): SyncRun = (run(TEST_USER, SyncTrigger.MANUAL) as SyncOutcome.Completed).run

    private fun d(offsetFromToday: Long): LocalDate = today.plusDays(offsetFromToday)
    private fun range(from: Long, to: Long) = "${d(from)}..${d(to)}"

    private fun failOnCall(name: String, nth: Int = 1, failure: () -> Throwable) {
        var seen = 0
        source.beforeCall = { if (it.name == name && ++seen == nth) throw failure() }
    }

    private fun activitiesOnRecentDays(count: Int) {
        source.activities = (1..count).map { activitySummary(it.toLong(), d(-it.toLong())) }
    }

    @Test
    fun `first run backfills every stream and leaves complete contiguous state`() {
        val run = service().runCompleted()

        assertThat(run.status).isEqualTo(SyncRunStatus.SUCCEEDED)
        assertThat(run.error).isNull()
        assertThat(source.ranges("sleep")).containsExactly(range(-30, 0), range(-59, -31))
        assertThat(source.ranges("dailySummaries")).containsExactly(range(-59, 0))
        assertThat(source.ranges("dailyHeartRate")).containsExactly("${d(0)}", "${d(-1)}", "${d(-2)}")
        assertThat(source.ranges("fitnessAge")).containsExactly("${d(0)}")
        assertThat(source.callsTo("heartRateZones")).hasSize(1)

        for (stream in SyncStream.entries) {
            val state = states.states.getValue(stream)
            val expectedOldest = when (stream.kind) {
                SyncStream.Kind.RANGE -> d(-(maxOf(settings.backfillDays, stream.minBackfillDays) - 1L))
                SyncStream.Kind.PER_DAY -> d(-(maxOf(settings.perDayBackfillDays, stream.minBackfillDays) - 1L))
                SyncStream.Kind.SNAPSHOT -> d(0)
            }
            assertThat(state.oldestSyncedDate).`as`("$stream oldest").isEqualTo(expectedOldest)
            assertThat(state.newestSyncedDate).`as`("$stream newest").isEqualTo(d(0))
            assertThat(state.backfillComplete).`as`("$stream backfill").isTrue()
            assertThat(state.lastError).isNull()
        }
        assertThat(wellness.keys("sleep")).hasSize(60)
        assertThat(runs.latest(TEST_USER)).isEqualTo(run)
    }

    @Test
    fun `a first day kept stops the first run there and the backfill is done, so the next run fetches nothing below it`() {
        val keeping = SyncService(
            source, wellness, activities, progress, states, runs, { availability }, settings, clock, listOf(SyncStream.SLEEP),
            historyKeepFrom = { _, now -> now.minusDays(40) },
        )

        keeping.runCompleted()

        assertThat(source.ranges("sleep")).containsExactly(range(-30, 0), range(-40, -31))
        assertThat(states.states.getValue(SyncStream.SLEEP).oldestSyncedDate).isEqualTo(d(-40))
        assertThat(states.states.getValue(SyncStream.SLEEP).backfillComplete).isTrue()
        assertThat(wellness.keys("sleep")).hasSize(41)
    }

    @Test
    fun `a choice that cannot be read fetches as if there were none`() {
        val failing = SyncService(
            source, wellness, activities, progress, states, runs, { availability }, settings, clock, listOf(SyncStream.SLEEP),
            historyKeepFrom = { _, _ -> error("db down") },
        )

        failing.runCompleted()

        assertThat(source.ranges("sleep")).containsExactly(range(-30, 0), range(-59, -31))
    }

    @Test
    fun `weight is fetched in 31-day chunks over a year and stored as the user`() {
        service(listOf(SyncStream.WEIGHT)).runCompleted()

        assertThat(source.ranges("weight")).hasSize(12).startsWith(range(-30, 0)).endsWith(range(-364, -341))
        assertThat(wellness.keys("weight")).hasSize(365)
    }

    @Test
    fun `a weigh-in deleted in Garmin disappears from the chunk that covered it and a day outside the re-fetched chunk stays`() {
        val service = service(listOf(SyncStream.WEIGHT))
        service.runCompleted()
        assertThat(wellness.keys("weight")).hasSize(365)

        // Garmin no longer has d(-1) (inside the re-fetched recent chunk) and d(-100) (outside it, not asked for again).
        source.weightMissingDates = setOf(d(-1), d(-100))
        source.calls.clear()
        service.runCompleted()

        assertThat(source.callsTo("weight")).describedAs("only the recent chunk is fetched again").hasSize(1)
        assertThat(wellness.keys("weight")).hasSize(364)
    }

    @Test
    fun `a failed weight chunk deletes nothing`() {
        val service = service(listOf(SyncStream.WEIGHT))
        service.runCompleted()

        source.weightMissingDates = setOf(d(-1), d(-2))
        failOnCall("weight") { GarminSourceException.Unavailable("HTTP 500") }
        service.runCompleted()

        assertThat(wellness.keys("weight")).hasSize(365)
    }

    @Test
    fun `the weight goal is stored, replaced by a new one and deleted when Garmin has none`() {
        val service = service(listOf(SyncStream.WEIGHT_GOAL))

        service.runCompleted()
        assertThat(source.ranges("weightGoal")).containsExactly("${d(0)}")
        assertThat(wellness.keys("weightGoal")).hasSize(1)

        source.weightGoal = null
        val run = service.runCompleted()

        assertThat(run.status).isEqualTo(SyncRunStatus.SUCCEEDED)
        assertThat(wellness.keys("weightGoal")).isEmpty()
    }

    private fun foodItem(logId: String, kcal: Double? = 200.0, protein: Double? = null, amount: Double? = 1.0) =
        GarminFoodItem(logId, FoodSlot.LUNCH, "Item $logId", amount, kcal, protein, null, null, RawJson("{}"))

    private fun foodLog(date: LocalDate, vararg items: GarminFoodItem) =
        GarminFoodLog(GarminFoodDay(date, items.sumOf { it.kcal ?: 0.0 }, null, null, null, RawJson("{}")), items.toList())

    private fun storedFood(): Map<String, Pair<LocalDate, ValidatedGarminFood>> =
        wellness.snapshot()["foodEntry"].orEmpty().entries.associate { (key, value) ->
            @Suppress("UNCHECKED_CAST")
            key as String to (value as Pair<LocalDate, ValidatedGarminFood>)
        }

    @Test
    fun `the food log is fetched one day at a time over 120 days and every day is stored`() {
        source.foodLogs = mapOf(d(0) to foodLog(d(0), foodItem("a"), foodItem("b")))

        val run = service(listOf(SyncStream.FOOD_LOG)).runCompleted()

        assertThat(run.status).isEqualTo(SyncRunStatus.SUCCEEDED)
        assertThat(source.callsTo("foodLog")).hasSize(120)
        assertThat(source.ranges("foodLog").first()).isEqualTo("${d(0)}")
        assertThat(source.ranges("foodLog").last()).isEqualTo("${d(-119)}")
        assertThat(storedFood().keys).containsExactlyInAnyOrder("a", "b")
        assertThat(states.states.getValue(SyncStream.FOOD_LOG).oldestSyncedDate).isEqualTo(d(-119))
    }

    @Test
    fun `an item missing from a re-fetched day is deleted, and an empty day clears the day`() {
        val service = service(listOf(SyncStream.FOOD_LOG))
        source.foodLogs = mapOf(d(0) to foodLog(d(0), foodItem("a"), foodItem("b")), d(-1) to foodLog(d(-1), foodItem("c")))
        service.runCompleted()
        assertThat(storedFood().keys).containsExactlyInAnyOrder("a", "b", "c")

        // The user removed b today and the whole of yesterday at Garmin; both days are inside the overlap.
        source.foodLogs = mapOf(d(0) to foodLog(d(0), foodItem("a")))
        service.runCompleted()

        assertThat(storedFood().keys).containsExactly("a")
        assertThat(wellness.keys("foodDay:${d(-1)}")).isEmpty()
        assertThat(wellness.keys("foodDay:${d(0)}")).containsExactly(d(0))
    }

    @Test
    fun `every Garmin item goes through S1, an invalid one is stored flagged invalid and a valid one is not`() {
        source.foodLogs = mapOf(
            d(0) to foodLog(
                d(0),
                foodItem("ok", kcal = 300.0),
                foodItem("too-many-kcal", kcal = 9000.0),
                foodItem("no-kcal", kcal = null),
                foodItem("no-amount", amount = 0.0),
                foodItem("negative-protein", kcal = 100.0, protein = -1.0),
            ),
        )

        service(listOf(SyncStream.FOOD_LOG)).runCompleted()

        assertThat(storedFood().mapValues { it.value.second.invalid }).containsExactlyInAnyOrderEntriesOf(
            mapOf("ok" to false, "too-many-kcal" to true, "no-kcal" to true, "no-amount" to true, "negative-protein" to true),
        )
    }

    @Test
    fun `a Garmin item whose only S1 failure is the energy balance is kept with its kcal and unknown macros (ADR 0022 F6)`() {
        source.foodLogs = mapOf(
            d(0) to foodLog(d(0), foodItem("beer", kcal = 142.0, protein = 1.65).copy(carbsG = 11.9, fatG = 0.0)),
        )

        service(listOf(SyncStream.FOOD_LOG)).runCompleted()

        val beer = storedFood().getValue("beer").second
        assertThat(beer.invalid).isFalse()
        assertThat(beer.item.kcal).isEqualTo(142.0)
        assertThat(listOf(beer.item.proteinG, beer.item.carbsG, beer.item.fatG)).containsOnlyNulls()
    }

    @Test
    fun `a failed food log day stores nothing for that day and fails the stream, not the run`() {
        val service = service(listOf(SyncStream.SLEEP, SyncStream.FOOD_LOG))
        source.foodLogs = mapOf(d(0) to foodLog(d(0), foodItem("a")))
        service.runCompleted()

        source.foodLogs = mapOf(d(0) to foodLog(d(0), foodItem("a"), foodItem("late")))
        // The re-run asks for d(-2), d(-1), d(0) in that order: the third call is today.
        failOnCall("foodLog", nth = 3) { GarminSourceException.Unavailable("HTTP 500") }
        val run = service.runCompleted()

        assertThat(run.status).isEqualTo(SyncRunStatus.PARTIAL)
        assertThat(storedFood().keys).containsExactly("a")
        assertThat(states.states.getValue(SyncStream.FOOD_LOG).lastError).contains("HTTP 500")
    }

    @Test
    fun `a 403 on the food log fails only that stream and a 401 aborts the run`() {
        failOnCall("foodLog") { GarminSourceException.Forbidden("HTTP 403") }
        val forbidden = service(listOf(SyncStream.SLEEP, SyncStream.FOOD_LOG)).runCompleted()
        assertThat(forbidden.status).isEqualTo(SyncRunStatus.PARTIAL)
        assertThat(states.states.getValue(SyncStream.SLEEP).lastError).isNull()

        failOnCall("foodLog") { GarminSourceException.Unauthorized("HTTP 401") }
        val unauthorized = service(listOf(SyncStream.FOOD_LOG)).runCompleted()
        assertThat(unauthorized.status).isEqualTo(SyncRunStatus.FAILED)
    }

    @Test
    fun `a failing weight goal call keeps the stored goal`() {
        val service = service(listOf(SyncStream.WEIGHT_GOAL))
        service.runCompleted()

        failOnCall("weightGoal") { GarminSourceException.Unavailable("HTTP 500") }
        service.runCompleted()

        assertThat(wellness.keys("weightGoal")).hasSize(1)
        assertThat(states.states.getValue(SyncStream.WEIGHT_GOAL).lastError).isNotNull()
    }

    @Test
    fun `state is saved after every chunk`() {
        service(listOf(SyncStream.SLEEP)).runCompleted()

        assertThat(states.saves.map { it.oldestSyncedDate to it.backfillComplete })
            .containsExactly(d(-30) to false, d(-59) to false, d(-59) to true)
    }

    @Test
    fun `running twice leaves identical contents and the second run only fetches incrementally`() {
        activitiesOnRecentDays(3)
        val service = service()
        service.runCompleted()
        val wellnessAfterFirst = wellness.snapshot()
        val activitiesAfterFirst = activities.rows.toMap()
        val statesAfterFirst = states.states.mapValues { it.value.copy(lastAttemptAt = null, lastSuccessAt = null) }
        val firstRunCalls = source.calls.size

        val second = service.runCompleted()

        assertThat(second.status).isEqualTo(SyncRunStatus.SUCCEEDED)
        assertThat(wellness.snapshot()).isEqualTo(wellnessAfterFirst)
        assertThat(activities.rows).isEqualTo(activitiesAfterFirst)
        assertThat(states.states.mapValues { it.value.copy(lastAttemptAt = null, lastSuccessAt = null) }).isEqualTo(statesAfterFirst)

        val secondRunCalls = source.calls.drop(firstRunCalls)
        val incremental = range(-2, 0)
        for (name in listOf("dailySummaries", "sleep", "hrv", "bodyBattery", "stress", "vo2Max")) {
            assertThat(secondRunCalls.filter { it.name == name }.map { it.arg }).`as`(name).containsExactly(incremental)
        }
        assertThat(secondRunCalls.filter { it.name == "dailyHeartRate" }.map { it.arg })
            .containsExactly("${d(-2)}", "${d(-1)}", "${d(0)}")
        assertThat(secondRunCalls.filter { it.name == "activities" }.map { it.arg })
            .containsExactly("$incremental offset=0", "$incremental offset=2")
        assertThat(secondRunCalls.filter { it.name.startsWith("activity") && it.name != "activities" }).isEmpty()
    }

    @Test
    fun `a failure on the third backfill chunk keeps the first two and the next run resumes after them`() {
        val service = service(listOf(SyncStream.SLEEP, SyncStream.STRESS), settings.copy(backfillDays = 90))
        failOnCall("sleep", nth = 3) { GarminSourceException.Unavailable("boom") }

        val first = service.runCompleted()

        assertThat(first.status).isEqualTo(SyncRunStatus.PARTIAL)
        val interrupted = states.states.getValue(SyncStream.SLEEP)
        assertThat(interrupted.oldestSyncedDate).isEqualTo(d(-61))
        assertThat(interrupted.newestSyncedDate).isEqualTo(d(0))
        assertThat(interrupted.backfillComplete).isFalse()
        assertThat(interrupted.lastError).contains("Unavailable", "boom")
        assertThat(wellness.keys("sleep")).hasSize(62)
        assertThat(states.states.getValue(SyncStream.STRESS).backfillComplete).isTrue()

        source.beforeCall = {}
        val callsBefore = source.calls.size
        val second = service.runCompleted()

        assertThat(second.status).isEqualTo(SyncRunStatus.SUCCEEDED)
        assertThat(source.calls.drop(callsBefore).filter { it.name == "sleep" }.map { it.arg })
            .containsExactly(range(-2, 0), range(-89, -62))
        val resumed = states.states.getValue(SyncStream.SLEEP)
        assertThat(resumed.oldestSyncedDate).isEqualTo(d(-89))
        assertThat(resumed.backfillComplete).isTrue()
        assertThat(resumed.lastError).isNull()
        assertThat(wellness.keys("sleep")).hasSize(90)
    }

    @ParameterizedTest
    @MethodSource("abortingFailures")
    fun `unauthorized or rate limited aborts the run and later streams are not called`(failure: GarminSourceException) {
        failOnCall("sleep") { failure }

        val run = service().runCompleted()

        assertThat(run.status).isEqualTo(SyncRunStatus.FAILED)
        assertThat(run.error).contains("SLEEP", failure.message!!)
        assertThat(source.calls.map { it.name }.distinct()).containsExactly("dailySummaries", "sleep")
        assertThat(states.states.getValue(SyncStream.DAILY_SUMMARY).backfillComplete).isTrue()
        assertThat(states.states.getValue(SyncStream.SLEEP).lastError).contains(failure::class.simpleName!!, failure.message!!)
        assertThat(states.states).doesNotContainKeys(SyncStream.HRV, SyncStream.ACTIVITIES)
        assertThat(runs.latest(TEST_USER)?.status).isEqualTo(SyncRunStatus.FAILED)
    }

    @Test
    fun `a generic failure fails only that stream and the run ends partial`() {
        source.beforeCall = { if (it.name == "hrv") throw GarminSourceException.Unavailable("hrv is down") }

        val run = service().runCompleted()

        assertThat(run.status).isEqualTo(SyncRunStatus.PARTIAL)
        assertThat(run.error).contains("HRV")
        val failed = states.states.getValue(SyncStream.HRV)
        assertThat(failed.lastError).contains("hrv is down")
        assertThat(failed.newestSyncedDate).isNull()
        val others = SyncStream.entries - SyncStream.HRV
        assertThat(others).allSatisfy { assertThat(states.states.getValue(it).backfillComplete).isTrue() }
    }

    @Test
    fun `a 403 on the weight stream fails only that stream, the goal and the other streams still sync (PARTIAL)`() {
        failOnCall("weight") { GarminSourceException.Forbidden("no weight for you") }

        val run = service().runCompleted()

        assertThat(run.status).isEqualTo(SyncRunStatus.PARTIAL)
        assertThat(run.error).contains("WEIGHT")
        assertThat(states.states.getValue(SyncStream.WEIGHT).lastError).contains("Forbidden")
        assertThat(wellness.keys("weight")).isEmpty()
        assertThat(states.states.getValue(SyncStream.WEIGHT_GOAL).backfillComplete).isTrue()
        assertThat(wellness.keys("weightGoal")).hasSize(1)
        assertThat(states.states.getValue(SyncStream.SLEEP).backfillComplete).isTrue()
    }

    @ParameterizedTest
    @MethodSource("abortingFailures")
    fun `unauthorized or rate limited on the weight stream aborts the run before the goal`(failure: GarminSourceException) {
        failOnCall("weight") { failure }

        val run = service().runCompleted()

        assertThat(run.status).isEqualTo(SyncRunStatus.FAILED)
        assertThat(source.calls.map { it.name }).doesNotContain("weightGoal")
        assertThat(states.states).doesNotContainKey(SyncStream.WEIGHT_GOAL)
    }

    @Test
    fun `a run where every stream fails is FAILED`() {
        source.beforeCall = { throw GarminSourceException.Unavailable("down") }

        val run = service(listOf(SyncStream.SLEEP, SyncStream.HRV)).runCompleted()

        assertThat(run.status).isEqualTo(SyncRunStatus.FAILED)
    }

    @Test
    fun `an unexpected exception is recorded as its class name only, never its message`() {
        source.beforeCall = { if (it.name == "sleep") throw IllegalStateException("Detail: Key (ts)=($MARKER) already exists") }

        service(listOf(SyncStream.SLEEP, SyncStream.STRESS)).runCompleted()

        assertThat(states.states.getValue(SyncStream.SLEEP).lastError).isEqualTo("IllegalStateException")
    }

    @Test
    fun `a GarminSourceException message is still stored (values-free by contract) and truncated`() {
        source.beforeCall = { if (it.name == "sleep") throw GarminSourceException.Unavailable("x".repeat(2000)) }

        service(listOf(SyncStream.SLEEP, SyncStream.STRESS)).runCompleted()

        assertThat(states.states.getValue(SyncStream.SLEEP).lastError!!).hasSize(500).startsWith("Unavailable: xxx")
    }

    @Test
    fun `a persistence crash that fails the whole run stores only the class name in the run error`() {
        val crashing = object : SyncStateRepository by states {
            override fun save(userId: UserId, state: SyncState) {
                if (state.lastError != null) throw IllegalStateException("insert failed: $MARKER")
                states.save(userId, state)
            }
        }
        source.beforeCall = { throw GarminSourceException.Unavailable("down") }

        val run = SyncService(source, wellness, activities, progress, crashing, runs, { availability }, settings, clock, listOf(SyncStream.SLEEP))
            .runCompleted()

        assertThat(run.status).isEqualTo(SyncRunStatus.FAILED)
        assertThat(run.error).isEqualTo("IllegalStateException")
        assertThat(runs.latest(TEST_USER)?.error).isEqualTo("IllegalStateException")
    }

    @Test
    fun `an unexpected exception during activity enrichment stores only its class name as the failure reason`() {
        activitiesOnRecentDays(1)
        source.beforeCall = { if (it.name == "activityFile") throw IllegalArgumentException("bad row: $MARKER") }

        service(listOf(SyncStream.ACTIVITIES)).runCompleted()

        assertThat(activities.row(1).reasons).isNotEmpty().allMatch { it == "IllegalArgumentException" }
    }

    @Test
    fun `activity search pages until an empty page and covers every chunk`() {
        activitiesOnRecentDays(5)

        service(listOf(SyncStream.ACTIVITIES)).runCompleted()

        assertThat(source.ranges("activities")).containsExactly(
            "${range(-30, 0)} offset=0",
            "${range(-30, 0)} offset=2",
            "${range(-30, 0)} offset=4",
            "${range(-30, 0)} offset=5",
            "${range(-59, -31)} offset=0",
        )
        assertThat(activities.rows.keys).containsExactly(1L, 2L, 3L, 4L, 5L)
    }

    @Test
    fun `an id-less record on a full page neither shifts the offset nor ends the paging`() {
        activitiesOnRecentDays(5)
        source.unmappable = setOf(2L) // page 1 = [1, 2]: 2 raw elements, 1 mappable

        service(listOf(SyncStream.ACTIVITIES)).runCompleted()

        assertThat(source.ranges("activities").take(4)).containsExactly(
            "${range(-30, 0)} offset=0",
            "${range(-30, 0)} offset=2",
            "${range(-30, 0)} offset=4",
            "${range(-30, 0)} offset=5",
        )
        assertThat(activities.rows.keys).containsExactly(1L, 3L, 4L, 5L)
    }

    @Test
    fun `paging stays correct when Garmin caps the limit below the page size`() {
        activitiesOnRecentDays(5)
        source.pageCap = 1

        service(listOf(SyncStream.ACTIVITIES)).runCompleted()

        assertThat(activities.rows.keys).containsExactly(1L, 2L, 3L, 4L, 5L)
    }

    @Test
    fun `an API that ignores the offset ends the run PARTIAL via the paging safety cap`() {
        activitiesOnRecentDays(5)
        source.ignoreOffset = true

        // A second stream, so one failed stream means PARTIAL rather than "all streams failed".
        val run = service(listOf(SyncStream.SLEEP, SyncStream.ACTIVITIES)).runCompleted()

        assertThat(run.status).isEqualTo(SyncRunStatus.PARTIAL)
        assertThat(states.states.getValue(SyncStream.ACTIVITIES).lastError).startsWith("SyncLimitExceeded: Activity search for ").contains("exceeded") // core-authored, values-free: kept
        // 5000 / page size 2 = 2500 pages before the cap trips, then the stream stops.
        assertThat(source.callsTo("activities").size).isBetween(1, 2_600)
    }

    @Test
    fun `enrichment is limited per run, newest first, and the rest follows on the next run`() {
        activitiesOnRecentDays(5)
        val service = service(listOf(SyncStream.ACTIVITIES))

        service.runCompleted()

        assertThat(activities.rows.values.filter { it.detail != null }.map { it.summary.activityId }).containsExactly(1L, 2L, 3L)
        assertThat(activities.rows.values.filter { it.fileStatus == ActivityFileStatus.DONE }).hasSize(3)
        assertThat(source.callsTo("activityDetail")).hasSize(3)

        service.runCompleted()

        assertThat(activities.rows.values).allSatisfy {
            assertThat(it.detail).isNotNull()
            assertThat(it.fileStatus).isEqualTo(ActivityFileStatus.DONE)
        }
        assertThat(source.callsTo("activityDetail")).hasSize(5)
    }

    @Test
    fun `enrichment runs once after all activity chunks`() {
        activitiesOnRecentDays(1)

        service(listOf(SyncStream.ACTIVITIES)).runCompleted()

        val names = source.calls.map { it.name }
        assertThat(names.indexOf("activityDetail")).isGreaterThan(names.lastIndexOf("activities"))
    }

    @Test
    fun `a missing file is marked unavailable and the run still succeeds`() {
        activitiesOnRecentDays(2)
        source.beforeCall = { if (it == Call("activityFile", "1")) throw GarminSourceException.NotFound("no file") }

        val run = service(listOf(SyncStream.ACTIVITIES)).runCompleted()

        assertThat(run.status).isEqualTo(SyncRunStatus.SUCCEEDED)
        assertThat(activities.row(1).fileStatus).isEqualTo(ActivityFileStatus.UNAVAILABLE)
        assertThat(activities.row(1).detail).isNotNull()
        assertThat(activities.row(2).fileStatus).isEqualTo(ActivityFileStatus.DONE)
    }

    @Test
    fun `repeated file failures are recorded until the activity is marked failed, never failing the run`() {
        activitiesOnRecentDays(2)
        source.beforeCall = { if (it == Call("activityFile", "1")) throw GarminSourceException.Unavailable("fit broken") }
        val service = service(listOf(SyncStream.ACTIVITIES))

        assertThat(service.runCompleted().status).isEqualTo(SyncRunStatus.SUCCEEDED)
        assertThat(activities.row(1).fileAttempts).isEqualTo(1)
        assertThat(activities.row(1).fileStatus).isEqualTo(ActivityFileStatus.PENDING)
        assertThat(activities.row(2).fileStatus).isEqualTo(ActivityFileStatus.DONE)

        assertThat(service.runCompleted().status).isEqualTo(SyncRunStatus.SUCCEEDED)
        assertThat(activities.row(1).fileAttempts).isEqualTo(2)
        assertThat(activities.row(1).fileStatus).isEqualTo(ActivityFileStatus.FAILED)

        val fileCalls = source.callsTo("activityFile").size
        service.runCompleted()
        assertThat(source.callsTo("activityFile")).hasSize(fileCalls)
    }

    @Test
    fun `a failing detail does not block the file, counts attempts and ends FAILED instead of being retried forever`() {
        activitiesOnRecentDays(1)
        source.beforeCall = { if (it.name == "activityDetail") throw GarminSourceException.Unavailable("detail down") }
        val service = service(listOf(SyncStream.ACTIVITIES))

        assertThat(service.runCompleted().status).isEqualTo(SyncRunStatus.SUCCEEDED)
        assertThat(activities.row(1).detail).isNull()
        assertThat(activities.row(1).detailAttempts).isEqualTo(1)
        assertThat(activities.row(1).detailStatus).isEqualTo(ActivityDetailStatus.PENDING)
        assertThat(activities.row(1).fileStatus).isEqualTo(ActivityFileStatus.DONE)

        service.runCompleted()
        assertThat(activities.row(1).detailStatus).isEqualTo(ActivityDetailStatus.FAILED)

        val detailCalls = source.callsTo("activityDetail").size
        service.runCompleted()
        assertThat(source.callsTo("activityDetail")).hasSize(detailCalls)
        assertThat(source.callsTo("activityFile")).hasSize(1)
    }

    @Test
    fun `a failing detail is retried and succeeds on a later run`() {
        activitiesOnRecentDays(1)
        failOnCall("activityDetail") { GarminSourceException.Unavailable("flaky") }
        val service = service(listOf(SyncStream.ACTIVITIES))

        service.runCompleted()
        assertThat(activities.row(1).detail).isNull()
        service.runCompleted()

        assertThat(activities.row(1).detail).isNotNull()
        assertThat(activities.row(1).detailStatus).isEqualTo(ActivityDetailStatus.DONE)
    }

    @Test
    fun `an activity whose detail keeps failing does not starve the activities behind it`() {
        activitiesOnRecentDays(5)
        source.beforeCall = { if (it == Call("activityDetail", "1")) throw GarminSourceException.Unavailable("poisoned") }
        val service = service(listOf(SyncStream.ACTIVITIES)) // 3 enrichments per run, 2 attempts

        repeat(3) { service.runCompleted() }

        assertThat(activities.row(1).detailStatus).isEqualTo(ActivityDetailStatus.FAILED)
        assertThat((2L..5L).map { activities.row(it).detailStatus }).containsOnly(ActivityDetailStatus.DONE)
        assertThat(activities.rows.values.map { it.fileStatus }).containsOnly(ActivityFileStatus.DONE)
    }

    @ParameterizedTest
    @MethodSource("finalFailures")
    fun `NotFound or Forbidden on detail or file is final for that activity and the run succeeds`(failure: GarminSourceException) {
        activitiesOnRecentDays(2)
        source.beforeCall = {
            if (it == Call("activityDetail", "1") || it == Call("activityFile", "1")) throw failure
        }
        val service = service(listOf(SyncStream.ACTIVITIES, SyncStream.FITNESS_AGE))

        val run = service.runCompleted()

        assertThat(run.status).isEqualTo(SyncRunStatus.SUCCEEDED)
        assertThat(activities.row(1).detailStatus).isEqualTo(ActivityDetailStatus.UNAVAILABLE)
        assertThat(activities.row(1).fileStatus).isEqualTo(ActivityFileStatus.UNAVAILABLE)
        assertThat(activities.row(2).detailStatus).isEqualTo(ActivityDetailStatus.DONE)
        assertThat(source.callsTo("fitnessAge")).hasSize(1)

        service.runCompleted()
        assertThat(source.callsTo("activityDetail").filter { it.arg == "1" }).hasSize(1)
        assertThat(source.callsTo("activityFile").filter { it.arg == "1" }).hasSize(1)
    }

    @Test
    fun `an undecodable file (unexpected exception) counts as a failed attempt and the next activity is still processed`() {
        activitiesOnRecentDays(2)
        source.beforeCall = { if (it == Call("activityFile", "1")) throw IllegalArgumentException("bad zip") }

        val run = service(listOf(SyncStream.ACTIVITIES)).runCompleted()

        assertThat(run.status).isEqualTo(SyncRunStatus.SUCCEEDED)
        assertThat(activities.row(1).fileAttempts).isEqualTo(1)
        assertThat(activities.row(1).fileStatus).isEqualTo(ActivityFileStatus.PENDING)
        assertThat(activities.row(2).fileStatus).isEqualTo(ActivityFileStatus.DONE)
    }

    /** The activity repository with [fail] thrown by the save of activity 1's detail or file (ADR 0048 R13). */
    private fun repositoryFailingToStore(what: String, failure: () -> Throwable = { IllegalStateException("Key (id)=($MARKER) violates a constraint") }) =
        object : dev.opencoach.core.sync.port.ActivityRepository by activities {
            override fun saveDetail(userId: UserId, detail: dev.opencoach.core.model.ActivityDetail) {
                if (what == "detail" && detail.activityId == 1L) throw failure()
                activities.saveDetail(userId, detail)
            }

            override fun saveFile(userId: UserId, file: dev.opencoach.core.model.ActivityFile) {
                if (what == "file" && file.activityId == 1L) throw failure()
                activities.saveFile(userId, file)
            }
        }

    private fun serviceWith(
        repository: dev.opencoach.core.sync.port.ActivityRepository,
        streams: List<SyncStream> = listOf(SyncStream.ACTIVITIES, SyncStream.HRV),
    ) = SyncService(source, wellness, repository, progress, states, runs, { availability }, settings, clock, streams)

    /** Saves of a kind throw while [detailsBroken] / [filesBroken] is true (that part of the storage is down), whatever the row. */
    private class FlakyStorage(
        private val delegate: dev.opencoach.core.sync.port.ActivityRepository,
        var detailsBroken: Boolean = true,
        var filesBroken: Boolean = true,
    ) : dev.opencoach.core.sync.port.ActivityRepository by delegate {
        var broken: Boolean
            get() = detailsBroken || filesBroken
            set(value) {
                detailsBroken = value
                filesBroken = value
            }

        override fun saveDetail(userId: UserId, detail: dev.opencoach.core.model.ActivityDetail) {
            if (detailsBroken) throw IllegalStateException("could not execute statement", IllegalArgumentException("Key (id)=($MARKER) is bad"))
            delegate.saveDetail(userId, detail)
        }

        override fun saveFile(userId: UserId, file: dev.opencoach.core.model.ActivityFile) {
            if (filesBroken) throw IllegalStateException("could not execute statement", IllegalArgumentException("Key (id)=($MARKER) is bad"))
            delegate.saveFile(userId, file)
        }
    }

    @Test
    fun `a detail that is fetched but cannot be stored counts as an attempt, ends FAILED at the limit and the others go on (ADR 0048 R13)`() {
        activitiesOnRecentDays(3)
        val service = serviceWith(repositoryFailingToStore("detail"))

        val first = service.runCompleted()

        assertThat(first.status).describedAs("a failed save is never silent: the stream ends failed, the run is partial").isEqualTo(SyncRunStatus.PARTIAL)
        assertThat(first.error).doesNotContain(MARKER)
        assertThat(states.states.getValue(SyncStream.ACTIVITIES).lastError)
            .describedAs("the class names of the cause chain, no message")
            .contains("IllegalStateException").doesNotContain(MARKER).doesNotContain("violates")
        assertThat(states.states.getValue(SyncStream.ACTIVITIES).newestSyncedDate).describedAs("coverage is saved before the enrichment").isNotNull()
        assertThat(activities.row(1).detailAttempts).isEqualTo(1)
        assertThat(activities.row(1).detailStatus).isEqualTo(ActivityDetailStatus.PENDING)
        assertThat(activities.row(1).reasons).containsExactly("IllegalStateException") // the class name, never the row's value
        assertThat((2L..3L).map { activities.row(it).detailStatus }).containsOnly(ActivityDetailStatus.DONE)
        assertThat(activities.rows.values.map { it.fileStatus }).containsOnly(ActivityFileStatus.DONE)

        service.runCompleted()
        assertThat(activities.row(1).detailStatus).isEqualTo(ActivityDetailStatus.FAILED) // maxActivityEnrichmentAttempts = 2
        service.runCompleted()
        assertThat(source.callsTo("activityDetail").filter { it.arg == "1" }).describedAs("not again the same day").hasSize(2)
    }

    /** ADR 0048 R38: the one activity is FAILED for both parts after two runs (maxActivityEnrichmentAttempts = 2). */
    private fun givenUpOn(service: SyncService) {
        source.beforeCall = { if (it.arg == "1" && it.name.startsWith("activity")) throw GarminSourceException.Unavailable("outage") }
        repeat(2) { service.runCompleted() }
        assertThat(activities.row(1).detailStatus).isEqualTo(ActivityDetailStatus.FAILED)
        assertThat(activities.row(1).fileStatus).isEqualTo(ActivityFileStatus.FAILED)
    }

    private fun detailCalls() = source.callsTo("activityDetail").count { it.arg == "1" }

    @Test
    fun `an activity that was given up on comes back by itself a day after its last attempt (ADR 0048 R38)`() {
        activitiesOnRecentDays(1)
        val service = service(listOf(SyncStream.ACTIVITIES))
        givenUpOn(service)
        source.beforeCall = {}

        activities.now = activities.now.plus(Duration.ofHours(23))
        service.runCompleted()
        assertThat(detailCalls()).describedAs("not within the day").isEqualTo(2)

        activities.now = activities.now.plus(Duration.ofHours(1))
        service.runCompleted()

        assertThat(activities.row(1).detailStatus).isEqualTo(ActivityDetailStatus.DONE)
        assertThat(activities.row(1).fileStatus).isEqualTo(ActivityFileStatus.DONE)
    }

    @Test
    fun `an activity that keeps failing is tried once a day, and from the tenth attempt once a week, without end (ADR 0048 R38)`() {
        activitiesOnRecentDays(1)
        val service = service(listOf(SyncStream.ACTIVITIES))
        givenUpOn(service)

        repeat(8) {
            activities.now = activities.now.plus(Duration.ofDays(1))
            repeat(2) { service.runCompleted() }
        }
        assertThat(activities.row(1).detailAttempts).isEqualTo(10)

        repeat(14) {
            activities.now = activities.now.plus(Duration.ofDays(1))
            service.runCompleted()
        }
        assertThat(activities.row(1).detailAttempts).isEqualTo(12)
        assertThat(activities.row(1).fileAttempts).isEqualTo(12)
        assertThat(runs.runs.last().status).isEqualTo(SyncRunStatus.SUCCEEDED)
    }

    @Test
    fun `a retry never takes the place of a pending activity, and the activity poll does none (ADR 0048 R38)`() {
        activitiesOnRecentDays(1)
        val service = service(listOf(SyncStream.ACTIVITIES))
        givenUpOn(service)
        activities.now = activities.now.plus(Duration.ofDays(1))

        service.pollActivities(TEST_USER)
        assertThat(detailCalls()).describedAs("the poll").isEqualTo(2)

        activities.upsertSummaries(TEST_USER, (2L..4L).map { activitySummary(it, d(0)) }) // 3 enrichments per run
        service.runCompleted()
        assertThat((2L..4L).map { activities.row(it).detailStatus }).containsOnly(ActivityDetailStatus.DONE)
        assertThat(detailCalls()).describedAs("no room left").isEqualTo(2)

        service.runCompleted()
        assertThat(detailCalls()).isEqualTo(3)
    }

    @Test
    fun `retries that cannot be stored count their attempt, so they do not break every run (ADR 0048 R38)`() {
        activitiesOnRecentDays(2)
        source.beforeCall = { if (it.name == "activityDetail") throw GarminSourceException.Unavailable("outage") }
        repeat(2) { service(listOf(SyncStream.ACTIVITIES)).runCompleted() }
        source.beforeCall = {}
        activities.now = activities.now.plus(Duration.ofDays(1))
        val service = serviceWith(FlakyStorage(activities, filesBroken = false), listOf(SyncStream.ACTIVITIES))

        assertThat(service.runCompleted().status).describedAs("never silent").isNotEqualTo(SyncRunStatus.SUCCEEDED)
        assertThat(activities.rows.values.map { it.detailAttempts }).containsOnly(3)

        assertThat(service.runCompleted().status).describedAs("the next one is not due").isEqualTo(SyncRunStatus.SUCCEEDED)
    }

    @Test
    fun `a rate limit in a retry does not lose the failed attempt of a pending activity in the same run (ADR 0048 R38)`() {
        activitiesOnRecentDays(1)
        givenUpOn(service(listOf(SyncStream.ACTIVITIES)))
        activities.now = activities.now.plus(Duration.ofDays(1))
        activities.upsertSummaries(TEST_USER, listOf(activitySummary(2, d(0))))
        source.beforeCall = { if (it.arg == "1" && it.name == "activityDetail") throw GarminSourceException.RateLimited("slow down") }

        serviceWith(FlakyStorage(activities, filesBroken = false), listOf(SyncStream.ACTIVITIES)).runCompleted()

        assertThat(detailCalls()).describedAs("the retry was reached").isEqualTo(3)
        assertThat(activities.row(2).detailAttempts).isEqualTo(1)
    }

    @Test
    fun `when no save succeeds and two activities fail it is the storage's fault, no attempt is counted and all are DONE once it is repaired (ADR 0048 R13)`() {
        activitiesOnRecentDays(3)
        val storage = FlakyStorage(activities)
        val service = serviceWith(storage)

        repeat(3) {
            val run = service.runCompleted()
            assertThat(run.status).describedAs("never silent").isEqualTo(SyncRunStatus.PARTIAL)
            assertThat(run.error).doesNotContain(MARKER)
        }
        assertThat(activities.rows.values.map { it.detailAttempts + it.fileAttempts }).describedAs("no attempt counted").containsOnly(0)
        assertThat(activities.rows.values.map { it.detailStatus }).containsOnly(ActivityDetailStatus.PENDING)
        assertThat(states.states.getValue(SyncStream.ACTIVITIES).lastError)
            .contains("IllegalStateException").contains("IllegalArgumentException").doesNotContain(MARKER).doesNotContain("Key (id)")

        storage.broken = false
        val repaired = service.runCompleted()

        assertThat(repaired.status).isEqualTo(SyncRunStatus.SUCCEEDED)
        assertThat(activities.rows.values.map { it.detailStatus }).containsOnly(ActivityDetailStatus.DONE)
        assertThat(activities.rows.values.map { it.fileStatus }).containsOnly(ActivityFileStatus.DONE)
    }

    @Test
    fun `the activity poll with a failing save still returns the ids it inserted (ADR 0048 R13)`() {
        source.activities = listOf(activitySummary(1, d(0)), activitySummary(2, d(-1)))

        val outcome = serviceWith(FlakyStorage(activities)).pollActivities(TEST_USER)

        assertThat(outcome).isInstanceOfSatisfying(PollOutcome.Failed::class.java) {
            assertThat(it.inserted).containsExactlyInAnyOrder(1L, 2L)
        }
        assertThat(activities.rows.values.map { it.detailAttempts }).containsOnly(0)
    }

    @Test
    fun `a file that is fetched but cannot be stored counts as an attempt and the others go on (ADR 0048 R13)`() {
        activitiesOnRecentDays(2)
        val service = serviceWith(repositoryFailingToStore("file"))

        val run = service.runCompleted()
        service.runCompleted()

        assertThat(run.status).isEqualTo(SyncRunStatus.PARTIAL)
        assertThat(activities.row(1).fileStatus).isEqualTo(ActivityFileStatus.FAILED)
        assertThat(activities.row(1).fileAttempts).isEqualTo(2)
        assertThat(activities.row(1).detailStatus).isEqualTo(ActivityDetailStatus.DONE)
        assertThat(activities.row(2).fileStatus).isEqualTo(ActivityFileStatus.DONE)
    }

    @Test
    fun `when the read after a failed save fails too, the database is gone and the stream ends there (ADR 0048 R13)`() {
        activitiesOnRecentDays(3)
        var reads = 0
        val gone = object : dev.opencoach.core.sync.port.ActivityRepository by repositoryFailingToStore("detail") {
            override fun findPending(userId: UserId, limit: Int): List<dev.opencoach.core.sync.port.PendingActivity> {
                // The first read picks the batch; the second one is the check after the failed save of activity 1.
                if (++reads >= 2) throw IllegalStateException("connection lost: $MARKER")
                return activities.findPending(userId, limit)
            }
        }

        val run = serviceWith(gone).runCompleted()

        assertThat(run.status).isNotEqualTo(SyncRunStatus.SUCCEEDED)
        assertThat(run.error).doesNotContain("connection lost").doesNotContain(MARKER)
        assertThat(source.callsTo("activityDetail").map { it.arg }).describedAs("nothing after the failed save ran").containsExactly("1")
        assertThat(source.callsTo("activityFile")).isEmpty()
    }

    @Test
    fun `files that never save while details do are judged apart, no attempt is counted over four runs and all are DONE once repaired (ADR 0048 R13)`() {
        fun newestFirst(n: Int) = (1..n).map {
            activitySummary(it.toLong(), d(0)).copy(startTimeLocal = java.time.LocalDateTime.of(d(0), java.time.LocalTime.of(it, 0)))
        }
        val storage = FlakyStorage(activities, detailsBroken = false, filesBroken = true)
        val service = serviceWith(storage)

        for (n in 2..5) { // a new activity in each run: its detail saves, so "something saved", but not of the file kind
            source.activities = newestFirst(n)
            val run = service.runCompleted()
            assertThat(run.status).describedAs("run $n is never silent").isEqualTo(SyncRunStatus.PARTIAL)
        }
        assertThat(activities.rows.values.map { it.fileAttempts }).describedAs("no attempt counted for the file kind").containsOnly(0)
        assertThat(activities.rows.values.map { it.fileStatus }).containsOnly(ActivityFileStatus.PENDING)

        storage.filesBroken = false
        repeat(3) { service.runCompleted() }

        assertThat(activities.rows.values.map { it.fileStatus }).containsOnly(ActivityFileStatus.DONE)
        assertThat(activities.rows.values.map { it.detailStatus }).containsOnly(ActivityDetailStatus.DONE)
    }

    @Test
    fun `an interrupt while storing is no failed attempt and ends the run (ADR 0048 R13)`() {
        activitiesOnRecentDays(2)
        val service = serviceWith(repositoryFailingToStore("detail") { Thread.currentThread().interrupt(); IllegalStateException("io failed") })
        try {
            val run = service.runCompleted()

            assertThat(run.status).isEqualTo(SyncRunStatus.FAILED)
            assertThat(activities.row(1).detailAttempts).isZero()
        } finally {
            Thread.interrupted()
        }
    }

    @Test
    fun `Forbidden on a data stream fails only that stream and never aborts the run`() {
        source.beforeCall = { if (it.name == "hrv") throw GarminSourceException.Forbidden("403") }

        val run = service().runCompleted()

        assertThat(run.status).isEqualTo(SyncRunStatus.PARTIAL)
        assertThat(source.callsTo("heartRateZones")).hasSize(1)
        assertThat(states.states.getValue(SyncStream.HRV).lastError).contains("Forbidden")
    }

    @Test
    fun `an interrupt ends the run FAILED as interrupted and writes no lastError on any stream`() {
        source.beforeCall = {
            if (it.name == "sleep") {
                Thread.currentThread().interrupt()
                throw GarminSourceException.Unavailable("failed after interrupt")
            }
        }
        try {
            val run = service().runCompleted()

            assertThat(run.status).isEqualTo(SyncRunStatus.FAILED)
            assertThat(run.error).contains("interrupted", "SLEEP")
            assertThat(states.states.values.mapNotNull { it.lastError }).isEmpty()
            assertThat(source.calls.map { it.name }.distinct()).containsExactly("dailySummaries", "sleep")
            assertThat(runs.latest(TEST_USER)?.status).isEqualTo(SyncRunStatus.FAILED)
        } finally {
            Thread.interrupted()
        }
    }

    @Test
    fun `an Interrupted source exception aborts the run even when the flag was cleared`() {
        source.beforeCall = { if (it.name == "sleep") throw GarminSourceException.Interrupted("stop") }

        val run = service().runCompleted()

        assertThat(run.status).isEqualTo(SyncRunStatus.FAILED)
        assertThat(run.error).contains("interrupted")
        assertThat(states.states.values.mapNotNull { it.lastError }).isEmpty()
    }

    @Test
    fun `an interrupt during enrichment propagates instead of counting as a failed attempt`() {
        activitiesOnRecentDays(2)
        source.beforeCall = {
            if (it.name == "activityFile") {
                Thread.currentThread().interrupt()
                throw IllegalStateException("io failed")
            }
        }
        try {
            val run = service(listOf(SyncStream.ACTIVITIES)).runCompleted()

            assertThat(run.status).isEqualTo(SyncRunStatus.FAILED)
            assertThat(activities.row(1).fileAttempts).isZero()
        } finally {
            Thread.interrupted()
        }
    }

    @Test
    fun `failStaleRuns marks leftover RUNNING runs as failed`() {
        val stale = runs.start(TEST_USER, SyncTrigger.SCHEDULED, now.minusSeconds(3600))
        val service = service(listOf(SyncStream.SLEEP))

        assertThat(service.failStaleRuns(TEST_USER)).isEqualTo(1)

        val after = runs.runs.single { it.id == stale.id }
        assertThat(after.status).isEqualTo(SyncRunStatus.FAILED)
        assertThat(after.error).isEqualTo("interrupted (application stopped)")
        assertThat(after.finishedAt).isEqualTo(now)
        assertThat(service.failStaleRuns(TEST_USER)).isZero()
    }

    @Test
    fun `failStaleRuns also works during a run of this instance and leaves that run alone`() {
        val stale = runs.start(TEST_USER, SyncTrigger.SCHEDULED, now.minusSeconds(3600))
        val service = service(listOf(SyncStream.SLEEP))
        var marked = -1
        source.beforeCall = { if (marked < 0) marked = service.failStaleRuns(TEST_USER) }

        val run = service.runCompleted()

        assertThat(marked).isEqualTo(1)
        assertThat(runs.runs.single { it.id == stale.id }.status).isEqualTo(SyncRunStatus.FAILED)
        assertThat(run.status).isEqualTo(SyncRunStatus.SUCCEEDED)
    }

    @Test
    fun `rate limiting during enrichment aborts the run`() {
        activitiesOnRecentDays(2)
        source.beforeCall = { if (it.name == "activityFile") throw GarminSourceException.RateLimited("slow down") }

        val run = service(listOf(SyncStream.ACTIVITIES, SyncStream.FITNESS_AGE)).runCompleted()

        assertThat(run.status).isEqualTo(SyncRunStatus.FAILED)
        assertThat(source.callsTo("fitnessAge")).isEmpty()
        assertThat(states.states.getValue(SyncStream.ACTIVITIES).lastError).contains("RateLimited")
        assertThat(activities.row(1).fileAttempts).isZero()
        assertThat(activities.row(1).detailAttempts).isZero()
    }

    @Test
    fun `disabled availability returns Disabled without creating a run or calling the source`() {
        availability = SyncAvailability.Disabled("no API key")

        val outcome = service().run(TEST_USER, SyncTrigger.STARTUP)

        assertThat(outcome).isEqualTo(SyncOutcome.Disabled("no API key"))
        assertThat(runs.runs).isEmpty()
        assertThat(source.calls).isEmpty()
        assertThat(service().isRunning).isFalse()
    }

    @Test
    fun `the run row records its trigger`() {
        service(listOf(SyncStream.HEART_RATE_ZONES)).run(TEST_USER, SyncTrigger.SCHEDULED)

        assertThat(runs.runs.single().trigger).isEqualTo(SyncTrigger.SCHEDULED)
        assertThat(runs.runs.single().startedAt).isEqualTo(now)
        assertThat(runs.runs.single().finishedAt).isEqualTo(now)
    }

    /** The owner's shape: a completed backfill, no Garmin food stored, the first run already done today (ADR 0001 A2). */
    private fun quietFoodLogService(): SyncService =
        service(listOf(SyncStream.DAILY_SUMMARY, SyncStream.FOOD_LOG)).also { it.run(TEST_USER, SyncTrigger.MANUAL) }

    @Test
    fun `a skipped stream makes no call, writes no sync state and leaves a run SUCCEEDED`() {
        val service = quietFoodLogService()
        val callsBefore = source.callsTo("foodLog").size
        val savesBefore = states.saves.size
        val foodState = states.states.getValue(SyncStream.FOOD_LOG)

        val outcome = service.run(TEST_USER, SyncTrigger.SCHEDULED) as SyncOutcome.Completed

        assertThat(outcome.run.status).isEqualTo(SyncRunStatus.SUCCEEDED)
        assertThat(outcome.run.error).isNull()
        assertThat(source.callsTo("foodLog")).hasSize(callsBefore)
        assertThat(states.saves.drop(savesBefore).map { it.stream }).doesNotContain(SyncStream.FOOD_LOG)
        assertThat(states.states.getValue(SyncStream.FOOD_LOG)).isEqualTo(foodState)
        assertThat(source.callsTo("dailySummaries")).hasSize(2) // the other stream still ran
    }

    @Test
    fun `a run whose only attempted streams all failed is FAILED, a skipped one not counted`() {
        val service = quietFoodLogService()
        source.beforeCall = { if (it.name == "dailySummaries") throw GarminSourceException.Unavailable("down") }

        val run = (service.run(TEST_USER, SyncTrigger.SCHEDULED) as SyncOutcome.Completed).run

        assertThat(run.status).isEqualTo(SyncRunStatus.FAILED)
        assertThat(run.error).isEqualTo("All streams failed: [DAILY_SUMMARY]")
    }

    @Test
    fun `Garmin food stored in the last 30 days wakes the food log and food older than that does not`() {
        val service = quietFoodLogService()
        wellness.replaceFoodLog(TEST_USER, d(-40), null, listOf(ValidatedGarminFood(foodItem("old"), invalid = false)))
        val before = source.callsTo("foodLog").size
        service.run(TEST_USER, SyncTrigger.SCHEDULED)
        assertThat(source.callsTo("foodLog")).hasSize(before) // 40 days ago: still quiet

        wellness.replaceFoodLog(TEST_USER, d(-10), null, listOf(ValidatedGarminFood(foodItem("recent"), invalid = false)))
        service.run(TEST_USER, SyncTrigger.SCHEDULED)
        assertThat(source.callsTo("foodLog")).hasSize(before + 3) // overlap 2 days + today
    }

    @Test
    fun `Garmin food exactly 30 days ago wakes the food log`() {
        val service = quietFoodLogService()
        wellness.replaceFoodLog(TEST_USER, d(-30), null, listOf(ValidatedGarminFood(foodItem("edge"), invalid = false)))
        val before = source.callsTo("foodLog").size
        service.run(TEST_USER, SyncTrigger.SCHEDULED)
        assertThat(source.callsTo("foodLog")).hasSize(before + 3)
    }

    @Test
    fun `Garmin food 31 days ago keeps the food log quiet`() {
        val service = quietFoodLogService()
        wellness.replaceFoodLog(TEST_USER, d(-31), null, listOf(ValidatedGarminFood(foodItem("edge"), invalid = false)))
        val before = source.callsTo("foodLog").size
        service.run(TEST_USER, SyncTrigger.SCHEDULED)
        assertThat(source.callsTo("foodLog")).hasSize(before)
    }

    @Test
    fun `a failing quiet check fetches the food log and records no failure`() {
        quietFoodLogService()
        val throwing = object : WellnessRepository by wellness {
            override fun latestGarminFoodDate(userId: UserId): LocalDate? = error("database hiccup")
        }
        val service = SyncService(
            source, throwing, activities, progress, states, runs, { availability }, settings, clock,
            listOf(SyncStream.DAILY_SUMMARY, SyncStream.FOOD_LOG),
        )
        val before = source.callsTo("foodLog").size

        val run = (service.run(TEST_USER, SyncTrigger.SCHEDULED) as SyncOutcome.Completed).run

        assertThat(run.status).isEqualTo(SyncRunStatus.SUCCEEDED)
        assertThat(source.callsTo("foodLog")).hasSize(before + 3)
        assertThat(states.states.getValue(SyncStream.FOOD_LOG).lastError).isNull()
    }

    @Test
    @Timeout(10)
    fun `a second run while one is in progress returns AlreadyRunning`() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        source.beforeCall = {
            entered.countDown()
            release.await()
        }
        val service = service(listOf(SyncStream.SLEEP))

        val first = CompletableFuture.supplyAsync { service.run(TEST_USER, SyncTrigger.SCHEDULED) }
        assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue()

        assertThat(service.run(TEST_USER, SyncTrigger.MANUAL)).isEqualTo(SyncOutcome.AlreadyRunning)
        assertThat(service.isRunning).isTrue()
        assertThat(service.status(TEST_USER).running).isTrue()
        assertThat(runs.runs).hasSize(1)

        release.countDown()
        assertThat(first.get(5, TimeUnit.SECONDS)).isInstanceOf(SyncOutcome.Completed::class.java)
        assertThat(service.isRunning).isFalse()
        assertThat(service.run(TEST_USER, SyncTrigger.MANUAL)).isInstanceOf(SyncOutcome.Completed::class.java)
    }

    @Test
    fun `status before any run synthesises initial states for the enabled streams`() {
        val status = service(listOf(SyncStream.ACTIVITIES, SyncStream.SLEEP)).status(TEST_USER)

        assertThat(status.availability).isEqualTo(SyncAvailability.Enabled)
        assertThat(status.running).isFalse()
        assertThat(status.lastRun).isNull()
        assertThat(status.streams).containsExactly(SyncState.initial(SyncStream.SLEEP), SyncState.initial(SyncStream.ACTIVITIES))
    }

    @Test
    fun `status after a partial run reports the latest run and stored states`() {
        source.beforeCall = { if (it.name == "stress") throw GarminSourceException.Unavailable("nope") }
        val service = service(listOf(SyncStream.SLEEP, SyncStream.STRESS, SyncStream.FITNESS_AGE))
        val run = service.runCompleted()

        val status = service.status(TEST_USER)

        assertThat(status.lastRun).isEqualTo(run)
        assertThat(status.lastRun?.status).isEqualTo(SyncRunStatus.PARTIAL)
        assertThat(status.streams.map { it.stream }).containsExactly(SyncStream.SLEEP, SyncStream.STRESS, SyncStream.FITNESS_AGE)
        assertThat(status.streams[0].backfillComplete).isTrue()
        assertThat(status.streams[1].lastError).contains("nope")
        assertThat(status.streams[1].newestSyncedDate).isNull()
        assertThat(status.streams[2].newestSyncedDate).isEqualTo(d(0))
    }

    @Test
    fun `status reports disabled availability`() {
        availability = SyncAvailability.Disabled("no API key")

        assertThat(service().status(TEST_USER).availability).isEqualTo(SyncAvailability.Disabled("no API key"))
    }

    companion object {
        private const val MARKER = "MARKER-7731"

        @JvmStatic
        fun finalFailures(): List<GarminSourceException> = listOf(
            GarminSourceException.NotFound("gone"),
            GarminSourceException.Forbidden("403"),
        )

        @JvmStatic
        fun abortingFailures(): List<GarminSourceException> = listOf(
            GarminSourceException.Unauthorized("key rejected"),
            GarminSourceException.RateLimited("429 after retries"),
        )
    }
}
