package dev.opencoach.core.sync

import dev.opencoach.core.food.GarminFoodDay
import dev.opencoach.core.food.GarminFoodLog
import dev.opencoach.core.food.ValidatedGarminFood
import dev.opencoach.core.model.ActivityDetail
import dev.opencoach.core.model.ActivityDetailStatus
import dev.opencoach.core.model.ActivityFile
import dev.opencoach.core.model.ActivityFileStatus
import dev.opencoach.core.model.ActivitySummary
import dev.opencoach.core.model.BodyBatteryRecord
import dev.opencoach.core.model.BodyBatterySample
import dev.opencoach.core.model.DailyHeartRate
import dev.opencoach.core.model.DailySummary
import dev.opencoach.core.model.DateRange
import dev.opencoach.core.model.FitnessAgeRecord
import dev.opencoach.core.model.HeartRateSample
import dev.opencoach.core.model.HeartRateZones
import dev.opencoach.core.model.HrvRecord
import dev.opencoach.core.model.RawJson
import dev.opencoach.core.model.SleepRecord
import dev.opencoach.core.model.StressRecord
import dev.opencoach.core.model.UserId
import dev.opencoach.core.model.Vo2MaxRecord
import dev.opencoach.core.model.Vo2MaxSport
import dev.opencoach.core.model.WeightEntry
import dev.opencoach.core.model.WeightGoal
import dev.opencoach.core.TEST_USER
import dev.opencoach.core.model.ProgressSnapshot
import dev.opencoach.core.sync.port.ActivityPage
import dev.opencoach.core.sync.port.ActivityRepository
import dev.opencoach.core.sync.port.FailedRetryRule
import dev.opencoach.core.sync.port.GarminDataSource
import dev.opencoach.core.sync.port.GarminDataSources
import dev.opencoach.core.sync.port.PendingActivity
import dev.opencoach.core.sync.port.ProgressSnapshotRepository
import dev.opencoach.core.sync.port.SyncRunRepository
import dev.opencoach.core.sync.port.SyncStateRepository
import dev.opencoach.core.sync.port.WellnessRepository
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset

private val raw = RawJson("{}")

/** One recorded call into [FakeGarminDataSource], e.g. `Call("sleep", "2026-11-01..2026-11-18")`. */
data class Call(val name: String, val arg: String = "")

/**
 * Has data for every date asked for, and for the configured [activities]. [beforeCall] runs after the call is
 * recorded and may throw (to simulate failures) or block (to simulate a slow source). As [GarminDataSources] it is the
 * source of every user: tests about separate users' keys use one fake per user.
 */
class FakeGarminDataSource : GarminDataSource, GarminDataSources {
    override fun forUser(userId: UserId): GarminDataSource = this

    val calls = mutableListOf<Call>()
    var activities: List<ActivitySummary> = emptyList()

    /** Ids Garmin returns but the adapter cannot map (no id): counted in `fetched`, absent from the page. */
    var unmappable: Set<Long> = emptySet()

    /** Garmin may return fewer elements than asked for. */
    var pageCap: Int? = null

    /** A broken API that ignores `start`: every call returns the first page again. */
    var ignoreOffset = false
    var beforeCall: (Call) -> Unit = {}

    fun callsTo(name: String): List<Call> = calls.filter { it.name == name }
    fun ranges(name: String): List<String> = callsTo(name).map { it.arg }

    private fun call(name: String, arg: String = "") = beforeCall(Call(name, arg).also(calls::add))

    private fun <T> perDate(name: String, range: DateRange, record: (LocalDate) -> T): List<T> {
        call(name, range.toString())
        return range.dates().map(record).toList()
    }

    /** Steps of every fake daily summary; change it between calls to simulate the day progressing. */
    var steps: Int? = 8000

    /** `bodyBattery.latestValue` of every fake daily summary (null = Garmin did not report it). */
    var bodyBatteryLatest: Int? = null

    override fun dailySummaries(range: DateRange) = perDate("dailySummaries", range) {
        DailySummary(it, 50, 45, 150, steps, 10000, 10, 5, 150, 30, 80, 20, 90, 70, 60, 30000, 12000, 4000, 900, raw)
            .copy(bodyBatteryLatest = bodyBatteryLatest)
    }

    override fun sleep(range: DateRange) = perDate("sleep", range) {
        SleepRecord(it, 28000, 5000, 15000, 6000, 2000, 80, "GOOD", 20.0, 52.0, null, null, null, raw)
    }

    override fun hrv(range: DateRange) = perDate("hrv", range) {
        HrvRecord(it, 60, 80, 62, "BALANCED", 40, 50, 70, "HRV_BALANCED", raw)
    }

    /** The readings of every fake Body Battery report. */
    var bodyBatterySamples: List<BodyBatterySample> = emptyList()

    override fun bodyBattery(range: DateRange) = perDate("bodyBattery", range) { BodyBatteryRecord(it, 60, 55, 90, 20, bodyBatterySamples, raw) }

    override fun stress(range: DateRange) = perDate("stress", range) { StressRecord(it, 30, 1000, 2000, 500, 100, raw) }

    override fun vo2Max(range: DateRange) = perDate("vo2Max", range) { Vo2MaxRecord(it, Vo2MaxSport.GENERIC, 50.0, 50.2, raw) }

    override fun dailyHeartRate(date: LocalDate): DailyHeartRate {
        call("dailyHeartRate", date.toString())
        return DailyHeartRate(date, 50, 45, 150, 51, raw)
    }

    override fun fitnessAge(asOf: LocalDate): FitnessAgeRecord {
        call("fitnessAge", asOf.toString())
        return FitnessAgeRecord(asOf, 30.0, 35, 28.0, raw)
    }

    override fun heartRateZones(): List<HeartRateZones> {
        call("heartRateZones")
        return listOf(HeartRateZones("DEFAULT", "MAX_HR", 50, 190, listOf(95, 114, 133, 152, 171), raw))
    }

    /** Dates on which Garmin has no weigh-in (the user deleted it there). */
    var weightMissingDates: Set<LocalDate> = emptySet()

    override fun weight(range: DateRange) = perDate("weight", range) {
        WeightEntry(it.atTime(7, 0).toInstant(ZoneOffset.UTC), it, 84.0, null, null, null, raw)
    }.filter { it.date !in weightMissingDates }

    /** What Garmin reports as the weight goal; null = the user has none. */
    var weightGoal: WeightGoal? = WeightGoal(80000.0, null, null, "MANUAL", raw)

    override fun weightGoal(asOf: LocalDate): WeightGoal? {
        call("weightGoal", asOf.toString())
        return weightGoal
    }

    /** Garmin's food log per day; a day not in the map has none (an empty body). */
    var foodLogs: Map<LocalDate, GarminFoodLog> = emptyMap()

    override fun foodLog(date: LocalDate): GarminFoodLog? {
        call("foodLog", date.toString())
        return foodLogs[date]
    }

    override fun activities(range: DateRange, offset: Int, limit: Int): ActivityPage {
        call("activities", "$range offset=$offset")
        val raw = activities
            .filter { it.startTimeLocal!!.toLocalDate() in range.start..range.end }
            .sortedByDescending { it.startTimeLocal }
            .drop(if (ignoreOffset) 0 else offset)
            .take(minOf(limit, pageCap ?: limit))
        return ActivityPage(raw.filter { it.activityId !in unmappable }, raw.size)
    }

    override fun activityDetail(activityId: Long): ActivityDetail {
        call("activityDetail", activityId.toString())
        return ActivityDetail(activityId, 30, "TEMPO", -10.0, raw)
    }

    override fun activityFile(activityId: Long): ActivityFile {
        call("activityFile", activityId.toString())
        return ActivityFile(activityId, byteArrayOf(1, 2, 3), listOf(HeartRateSample(Instant.EPOCH, 120)))
    }
}

fun activitySummary(id: Long, date: LocalDate) = ActivitySummary(
    activityId = id,
    name = "Activity $id",
    typeKey = "running",
    startTimeLocal = LocalDateTime.of(date, LocalTime.NOON),
    startTime = null,
    durationSeconds = 1800.0,
    distanceMeters = 5000.0,
    averageHeartRate = 140.0,
    maxHeartRate = 170.0,
    calories = 400.0,
    aerobicTrainingEffect = 3.0,
    anaerobicTrainingEffect = 1.0,
    trainingLoad = 90.0,
    hrTimeInZoneSeconds = emptyList(),
    raw = raw,
)

/** Keeps records in maps keyed by user and natural key, so upserts behave like the real thing. */
class FakeWellnessRepository : WellnessRepository {
    private val tables = mutableMapOf<Pair<UserId, String>, MutableMap<Any, Any>>()

    /** A deep-enough copy of everything [user] has stored, for before/after comparisons. */
    fun snapshot(user: UserId = TEST_USER): Map<String, Map<Any, Any>> =
        tables.filterKeys { it.first == user }.entries.associate { it.key.second to it.value.toMap() }

    fun keys(table: String, user: UserId = TEST_USER): Set<Any> = tables[user to table]?.keys.orEmpty()

    private fun <T : Any> store(user: UserId, table: String, records: List<T>, key: (T) -> Any) {
        val rows = tables.getOrPut(user to table) { mutableMapOf() }
        records.forEach { rows[key(it)] = it }
    }

    override fun upsertDailySummaries(userId: UserId, records: List<DailySummary>) = store(userId, "dailySummaries", records) { it.date }
    override fun upsertSleep(userId: UserId, records: List<SleepRecord>) = store(userId, "sleep", records) { it.date }
    override fun upsertHrv(userId: UserId, records: List<HrvRecord>) = store(userId, "hrv", records) { it.date }
    override fun upsertBodyBattery(userId: UserId, records: List<BodyBatteryRecord>) = store(userId, "bodyBattery", records) { it.date }
    override fun upsertStress(userId: UserId, records: List<StressRecord>) = store(userId, "stress", records) { it.date }
    override fun upsertVo2Max(userId: UserId, records: List<Vo2MaxRecord>) = store(userId, "vo2Max", records) { it.date to it.sport }
    override fun upsertDailyHeartRate(userId: UserId, records: List<DailyHeartRate>) = store(userId, "dailyHeartRate", records) { it.date }
    override fun upsertFitnessAge(userId: UserId, records: List<FitnessAgeRecord>) = store(userId, "fitnessAge", records) { it.date }
    override fun upsertHeartRateZones(userId: UserId, records: List<HeartRateZones>) = store(userId, "heartRateZones", records) { it.sport }
    override fun upsertWeight(userId: UserId, records: List<WeightEntry>) = store(userId, "weight", records) { it.timestamp }
    override fun replaceWeight(userId: UserId, range: DateRange, records: List<WeightEntry>) {
        tables[userId to "weight"]?.entries?.removeIf { (it.value as WeightEntry).date in range.start..range.end }
        upsertWeight(userId, records)
    }
    override fun latestGarminFoodDate(userId: UserId): LocalDate? {
        val entryDates = tables[userId to "foodEntry"]?.values.orEmpty().map { (it as Pair<*, *>).first as LocalDate }
        val dayDates = tables.filterKeys { it.first == userId && it.second.startsWith("foodDay:") }.keys.map { LocalDate.parse(it.second.removePrefix("foodDay:")) }
        return (entryDates + dayDates).maxOrNull()
    }

    override fun replaceWeightGoal(userId: UserId, goal: WeightGoal?) {
        tables.remove(userId to "weightGoal")
        if (goal != null) store(userId, "weightGoal", listOf(goal)) { "goal" }
    }

    override fun replaceFoodLog(userId: UserId, date: LocalDate, day: GarminFoodDay?, entries: List<ValidatedGarminFood>) {
        // Rows are (date, entry) keyed by logId, like the unique (user, GARMIN, logId) of the real table.
        tables[userId to "foodEntry"]?.entries?.removeIf { (it.value as Pair<*, *>).first == date }
        store(userId, "foodEntry", entries.map { date to it }) { it.second.item.logId }
        tables.remove(userId to "foodDay:$date")
        if (day != null) store(userId, "foodDay:$date", listOf(day)) { date }
    }
}

class FakeActivityRepository : ActivityRepository {
    data class Row(
        val summary: ActivitySummary,
        val detail: ActivityDetail? = null,
        val detailStatus: ActivityDetailStatus = ActivityDetailStatus.PENDING,
        val detailAttempts: Int = 0,
        val fileStatus: ActivityFileStatus = ActivityFileStatus.PENDING,
        val fileAttempts: Int = 0,
        val file: ActivityFile? = null,
        val reasons: List<String> = emptyList(),
        val detailFailedAt: Instant? = null,
        val fileFailedAt: Instant? = null,
    )

    /** The time of a failed attempt, and what [findFailedDue] counts from: a test moves it on. */
    var now: Instant = Instant.EPOCH

    private val byUser = mutableMapOf<UserId, LinkedHashMap<Long, Row>>()

    fun rows(user: UserId): LinkedHashMap<Long, Row> = byUser.getOrPut(user) { linkedMapOf() }

    /** The rows of [TEST_USER]. */
    val rows: LinkedHashMap<Long, Row> get() = rows(TEST_USER)

    fun row(id: Long): Row = rows.getValue(id)

    override fun upsertSummaries(userId: UserId, records: List<ActivitySummary>): List<Long> {
        val rows = rows(userId)
        val inserted = mutableListOf<Long>()
        records.forEach {
            if (it.activityId !in rows) inserted += it.activityId
            rows[it.activityId] = rows[it.activityId]?.copy(summary = it) ?: Row(it)
        }
        return inserted
    }

    override fun findPending(userId: UserId, limit: Int): List<PendingActivity> = rows(userId).values
        .filter { it.detailStatus == ActivityDetailStatus.PENDING || it.fileStatus == ActivityFileStatus.PENDING }
        .sortedByDescending { it.summary.startTimeLocal }
        .take(limit)
        .map {
            PendingActivity(
                it.summary.activityId,
                it.detailStatus == ActivityDetailStatus.PENDING,
                it.fileStatus == ActivityFileStatus.PENDING,
            )
        }

    override fun findFailedDue(userId: UserId, rule: FailedRetryRule, limit: Int): List<PendingActivity> {
        fun due(failed: Boolean, at: Instant?, attempts: Int) =
            failed && (at == null || !at.isAfter(now.minus(if (attempts >= rule.slowFromAttempts) rule.slowAfter else rule.after)))
        return rows(userId).values
            .map {
                it to PendingActivity(
                    it.summary.activityId,
                    due(it.detailStatus == ActivityDetailStatus.FAILED, it.detailFailedAt, it.detailAttempts),
                    due(it.fileStatus == ActivityFileStatus.FAILED, it.fileFailedAt, it.fileAttempts),
                )
            }
            .filter { (_, pending) -> pending.needsDetail || pending.needsFile }
            .sortedBy { (row, pending) ->
                listOfNotNull(
                    (row.detailFailedAt ?: Instant.MIN).takeIf { pending.needsDetail },
                    (row.fileFailedAt ?: Instant.MIN).takeIf { pending.needsFile },
                ).min()
            }
            .take(limit)
            .map { (_, pending) -> pending }
    }

    override fun saveDetail(userId: UserId, detail: ActivityDetail) =
        update(userId, detail.activityId) { it.copy(detail = detail, detailStatus = ActivityDetailStatus.DONE) }

    override fun markDetailUnavailable(userId: UserId, activityId: Long, reason: String) =
        update(userId, activityId) { it.copy(detailStatus = ActivityDetailStatus.UNAVAILABLE, reasons = it.reasons + reason) }

    override fun recordDetailFailure(userId: UserId, activityId: Long, reason: String, maxAttempts: Int) = update(userId, activityId) {
        val attempts = it.detailAttempts + 1
        it.copy(reasons = it.reasons + reason, detailAttempts = attempts, detailFailedAt = now, detailStatus = if (attempts >= maxAttempts) ActivityDetailStatus.FAILED else it.detailStatus)
    }

    override fun saveFile(userId: UserId, file: ActivityFile) =
        update(userId, file.activityId) { it.copy(file = file, fileStatus = ActivityFileStatus.DONE) }

    override fun markFileUnavailable(userId: UserId, activityId: Long, reason: String) =
        update(userId, activityId) { it.copy(fileStatus = ActivityFileStatus.UNAVAILABLE, reasons = it.reasons + reason) }

    override fun recordFileFailure(userId: UserId, activityId: Long, reason: String, maxAttempts: Int) = update(userId, activityId) {
        val attempts = it.fileAttempts + 1
        it.copy(reasons = it.reasons + reason, fileAttempts = attempts, fileFailedAt = now, fileStatus = if (attempts >= maxAttempts) ActivityFileStatus.FAILED else it.fileStatus)
    }

    private fun update(userId: UserId, id: Long, change: (Row) -> Row) {
        val rows = rows(userId)
        rows[id] = change(rows.getValue(id))
    }
}

class FakeSyncStateRepository : SyncStateRepository {
    private val byUser = mutableMapOf<UserId, LinkedHashMap<SyncStream, SyncState>>()

    fun states(user: UserId): LinkedHashMap<SyncStream, SyncState> = byUser.getOrPut(user) { linkedMapOf() }

    /** The states of [TEST_USER]. */
    val states: LinkedHashMap<SyncStream, SyncState> get() = states(TEST_USER)

    /** Every state ever saved (any user), in order, to check that state is saved after each chunk. */
    val saves = mutableListOf<SyncState>()

    override fun find(userId: UserId, stream: SyncStream) = states(userId)[stream]
    override fun findAll(userId: UserId) = states(userId).values.toList()
    override fun save(userId: UserId, state: SyncState) {
        saves += state
        states(userId)[state.stream] = state
    }
}

class FakeSyncRunRepository : SyncRunRepository {
    private val byUser = mutableMapOf<UserId, MutableList<SyncRun>>()
    private var nextId = 1L

    fun runs(user: UserId): MutableList<SyncRun> = byUser.getOrPut(user) { mutableListOf() }

    /** The runs of [TEST_USER]. */
    val runs: MutableList<SyncRun> get() = runs(TEST_USER)

    override fun start(userId: UserId, trigger: SyncTrigger, at: Instant): SyncRun =
        SyncRun(id = nextId++, trigger = trigger, startedAt = at).also(runs(userId)::add)

    override fun finish(userId: UserId, runId: Long, status: SyncRunStatus, at: Instant, error: String?) {
        val runs = runs(userId)
        val index = runs.indexOfFirst { it.id == runId }
        runs[index] = runs[index].copy(status = status, finishedAt = at, error = error)
    }

    override fun latest(userId: UserId): SyncRun? = runs(userId).lastOrNull()

    override fun latestCompleted(userId: UserId): SyncRun? = runs(userId)
        .lastOrNull { (it.status == SyncRunStatus.SUCCEEDED || it.status == SyncRunStatus.PARTIAL) && it.finishedAt != null }

    override fun failStaleRuns(userId: UserId, startedBefore: Instant, at: Instant, error: String): Int {
        val runs = runs(userId)
        var count = 0
        runs.indices.filter { runs[it].status == SyncRunStatus.RUNNING && runs[it].startedAt < startedBefore }.forEach {
            runs[it] = runs[it].copy(status = SyncRunStatus.FAILED, finishedAt = at, error = error)
            count++
        }
        return count
    }
}

class FakeProgressSnapshotRepository : ProgressSnapshotRepository {
    private val byUser = mutableMapOf<UserId, MutableList<ProgressSnapshot>>()

    fun rows(user: UserId): MutableList<ProgressSnapshot> = byUser.getOrPut(user) { mutableListOf() }

    /** The snapshots of [TEST_USER]. */
    val rows: MutableList<ProgressSnapshot> get() = rows(TEST_USER)

    override fun latest(userId: UserId, date: LocalDate) = rows(userId).filter { it.date == date }.maxByOrNull { it.observedAt }

    override fun insert(userId: UserId, snapshot: ProgressSnapshot): Boolean {
        val rows = rows(userId)
        if (rows.any { it.date == snapshot.date && it.observedAt == snapshot.observedAt }) return false
        rows += snapshot
        return true
    }
}
