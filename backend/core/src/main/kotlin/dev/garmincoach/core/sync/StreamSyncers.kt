package dev.garmincoach.core.sync

import dev.garmincoach.core.food.NutritionOrigin
import dev.garmincoach.core.food.NutritionValidator
import dev.garmincoach.core.food.ValidatedGarminFood
import dev.garmincoach.core.model.DateRange
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.port.ActivityRepository
import dev.garmincoach.core.port.GarminDataSource
import dev.garmincoach.core.port.WellnessRepository

/** Fetches and stores the data of one [SyncStream] for one user. */
internal interface StreamSyncer {
    /** Fetches and stores one planned chunk; returns the number of records stored. */
    fun sync(chunk: DateRange): Int

    /** Work that follows the last chunk of a run (activity enrichment); returns the number of records stored. */
    fun finish(): Int = 0
}

/** The syncer of [stream] for [userId]: fetches from that user's [source] and stores as that user. */
internal fun streamSyncer(
    userId: UserId,
    stream: SyncStream,
    source: GarminDataSource,
    wellness: WellnessRepository,
    activities: ActivityRepository,
    settings: SyncSettings,
    progress: ProgressRecorder,
): StreamSyncer = when (stream) {
    SyncStream.DAILY_SUMMARY -> rangeSyncer(source::dailySummaries) { records ->
        wellness.upsertDailySummaries(userId, records)
        // Only the chunk that contains today can yield a snapshot; the recorder filters by date.
        progress.record(userId, records)
    }
    SyncStream.SLEEP -> rangeSyncer(source::sleep) { wellness.upsertSleep(userId, it) }
    SyncStream.HRV -> rangeSyncer(source::hrv) { wellness.upsertHrv(userId, it) }
    SyncStream.BODY_BATTERY -> rangeSyncer(source::bodyBattery) { wellness.upsertBodyBattery(userId, it) }
    SyncStream.STRESS -> rangeSyncer(source::stress) { wellness.upsertStress(userId, it) }
    SyncStream.VO2_MAX -> rangeSyncer(source::vo2Max) { wellness.upsertVo2Max(userId, it) }
    SyncStream.DAILY_HEART_RATE -> rangeSyncer(
        fetch = { chunk -> chunk.dates().mapNotNull(source::dailyHeartRate).toList() },
        store = { wellness.upsertDailyHeartRate(userId, it) },
    )
    // Snapshot chunks are always [today, today].
    SyncStream.FITNESS_AGE -> rangeSyncer(
        fetch = { chunk -> listOfNotNull(source.fitnessAge(chunk.start)) },
        store = { wellness.upsertFitnessAge(userId, it) },
    )
    SyncStream.HEART_RATE_ZONES -> rangeSyncer({ source.heartRateZones() }) { wellness.upsertHeartRateZones(userId, it) }
    // R11: fetch first (a failed chunk throws before anything is stored), then replace the chunk's weigh-ins.
    SyncStream.WEIGHT -> object : StreamSyncer {
        override fun sync(chunk: DateRange): Int = source.weight(chunk).also { wellness.replaceWeight(userId, chunk, it) }.size
    }
    // Snapshot chunks are always [today, today]. No goal at Garmin: the empty list deletes the stored goal.
    SyncStream.WEIGHT_GOAL -> rangeSyncer(
        fetch = { chunk -> listOfNotNull(source.weightGoal(chunk.start)) },
        store = { wellness.replaceWeightGoal(userId, it.singleOrNull()) },
    )
    // ADR 0022 section 4: one day at a time; fetch first (a failed day throws before anything is stored), every item
    // through S1 (an invalid one is stored hidden, never counted), then replace the day. An empty day clears the day.
    SyncStream.FOOD_LOG -> object : StreamSyncer {
        override fun sync(chunk: DateRange): Int = chunk.dates().sumOf { date ->
            val log = source.foodLog(date)
            val entries = log?.items.orEmpty().map { item ->
                // Converted nutrition (ruling F6.2): an energy balance that does not fit is kept with its kcal and unknown macros.
                val verdict = NutritionValidator.check(item.asCandidate(), NutritionOrigin.CONVERTED)
                val stored = if (verdict.macrosUnknown) item.copy(proteinG = null, carbsG = null, fatG = null) else item
                ValidatedGarminFood(stored, invalid = verdict.violation != null)
            }
            wellness.replaceFoodLog(userId, date, log?.day?.takeIf { it.hasTotals }, entries)
            entries.size
        }
    }
    SyncStream.ACTIVITIES -> ActivitySyncer(userId, source, activities, settings)
}

private fun <T> rangeSyncer(fetch: (DateRange) -> List<T>, store: (List<T>) -> Unit) = object : StreamSyncer {
    override fun sync(chunk: DateRange): Int = fetch(chunk).also(store).size
}

/** Pages through the activity search per chunk (until an empty page), then enriches pending activities once per run. */
internal class ActivitySyncer(
    private val userId: UserId,
    private val source: GarminDataSource,
    private val repository: ActivityRepository,
    private val settings: SyncSettings,
) : StreamSyncer {
    private val enricher = ActivityEnricher(userId, source, repository, settings)

    override fun sync(chunk: DateRange): Int = fetchAndStore(chunk).stored

    /** What one paged search of a chunk stored: [stored] summaries, of which [inserted] ids were new. */
    class Fetched(val stored: Int, val inserted: List<Long>)

    /**
     * Also the activity poll's read (ADR 0001 A1.1): pages through [chunk] and upserts the summaries. The new ids go into the
     * caller-owned [inserted], so they survive a failure on a later page (the poll still reports them).
     */
    fun fetchAndStore(chunk: DateRange, inserted: MutableList<Long> = mutableListOf()): Fetched {
        var stored = 0
        var offset = 0
        // Paging runs on the RAW count: the adapter may drop records without an id, which must not shift the offset.
        // The only reliable end is an empty page (Garmin may cap `limit`, so "short page" proves nothing).
        while (true) {
            val page = source.activities(chunk, offset, settings.activityPageSize)
            if (page.fetched == 0) break
            // Guard against an API that ignores `start` and returns the same page forever.
            if (offset >= MAX_ACTIVITIES_PER_CHUNK) throw SyncLimitExceeded("Activity search for $chunk exceeded $MAX_ACTIVITIES_PER_CHUNK results")
            if (page.activities.isNotEmpty()) inserted += repository.upsertSummaries(userId, page.activities)
            stored += page.activities.size
            offset += page.fetched
        }
        return Fetched(stored, inserted)
    }

    override fun finish(): Int = enricher.enrichPending()

    /** The poll's enrichment: at most [limit] of the activities with an id in [only] (the ones this poll inserted), newest first. */
    fun enrich(limit: Int, only: Set<Long>): Int = enricher.enrichPending(limit, only)
}

/** No person logs this many activities in one ≤31-day chunk; reaching it means paging is broken. */
private const val MAX_ACTIVITIES_PER_CHUNK = 5_000
