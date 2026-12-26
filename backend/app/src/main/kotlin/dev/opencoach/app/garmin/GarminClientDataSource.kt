package dev.opencoach.app.garmin

import dev.opencoach.app.outbound.OutsideCalls
import dev.opencoach.core.food.FoodSlot
import dev.opencoach.core.food.GarminFoodDay
import dev.opencoach.core.food.GarminFoodItem
import dev.opencoach.core.food.GarminFoodLog
import dev.opencoach.core.model.ActivityDetail
import dev.opencoach.core.model.ActivityFile
import dev.opencoach.core.model.ActivitySummary
import dev.opencoach.core.model.BodyBatteryEvent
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
import dev.opencoach.core.model.Vo2MaxRecord
import dev.opencoach.core.model.Vo2MaxSport
import dev.opencoach.core.model.WeightEntry
import dev.opencoach.core.model.WeightGoal
import dev.opencoach.core.sync.port.ActivityPage
import dev.opencoach.core.sync.port.GarminDataSource
import dev.opencoach.core.sync.port.GarminSourceException
import dev.opencoach.garmin.Fetched
import dev.opencoach.garmin.GarminApiException
import dev.opencoach.garmin.GarminPersonalApiClient
import dev.opencoach.garmin.fit.ActivityArchive
import dev.opencoach.garmin.fit.FitHeartRateDecoder
import dev.opencoach.garmin.model.BodyBatteryDailyReportDTO
import dev.opencoach.garmin.model.MealDTO
import dev.opencoach.garmin.model.SummarizedActivityDTO
import dev.opencoach.garmin.model.UserGoalDTO
import org.slf4j.LoggerFactory
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import kotlin.math.roundToInt

/**
 * [GarminDataSource] on top of [GarminPersonalApiClient]: maps Garmin DTOs to the domain model and
 * translates client exceptions to [GarminSourceException]. Records without a natural key are skipped with a WARN.
 */
class GarminClientDataSource(
    private val client: GarminPersonalApiClient,
    private val clock: Clock,
    /** Called when a call succeeded, so a rejection recorded earlier is stale. Gets the moment the call began. */
    private val onKeyAccepted: (callStartedAt: Instant) -> Unit = {},
    /**
     * Called with a fixed, key-free reason when Garmin refuses the key (ADR 0002 section 3), and the moment the call
     * began, so a rejection of a key that was replaced meanwhile can be ignored.
     */
    private val onKeyRejected: (reason: String, callStartedAt: Instant) -> Unit = { _, _ -> },
    /** `garmincoach.sync.zone`: the zone Garmin's calendar dates are local to. */
    private val zone: ZoneId,
    /** `garmincoach.sync.body-battery-chunks` (ADR 0034 3.1): 0 sends no `chunks` parameter. */
    private val bodyBatteryChunks: Int = 0,
    /**
     * True the first time it is asked for a local day (per user): the "Daily summary of today" line is logged once per
     * user per local day. Without a memory (the default) it is logged on every call.
     */
    private val firstTodaySummaryLog: (LocalDate) -> Boolean = { true },
) : GarminDataSource {

    override fun dailySummaries(range: DateRange): List<DailySummary> = call {
        val summaries = dailySummariesMapped(range)
        val today = LocalDate.now(clock.withZone(zone))
        summaries.firstOrNull { it.date == today }?.let { summary ->
            if (firstTodaySummaryLog(today)) {
                log.info("Daily summary of today: bodyBattery.latestValue {}", if (summary.bodyBatteryLatest != null) "present" else "absent")
            }
        }
        summaries
    }

    private fun dailySummariesMapped(range: DateRange): List<DailySummary> =
        client.dailySummaries(range.start, range.end).mapNotNull { f ->
            val d = f.dto
            val date = keyed("daily summary", d.calendarDate) ?: return@mapNotNull null
            DailySummary(
                date = date,
                restingHeartRate = d.heartRate?.restingValue,
                minHeartRate = d.heartRate?.minValue,
                maxHeartRate = d.heartRate?.maxValue,
                steps = d.movement?.steps?.value,
                stepGoal = d.movement?.steps?.goal,
                intensityMinutesModerate = d.intensityMinutes?.moderate,
                intensityMinutesVigorous = d.intensityMinutes?.vigorous,
                intensityMinutesGoal = d.intensityMinutes?.goal,
                stressAvg = d.stress?.avgLevel,
                stressMax = d.stress?.maxLevel,
                bodyBatteryMin = d.bodyBattery?.minValue,
                bodyBatteryMax = d.bodyBattery?.maxValue,
                bodyBatteryCharged = d.bodyBattery?.chargedValue,
                bodyBatteryDrained = d.bodyBattery?.drainedValue,
                stressRestSeconds = d.stress?.restDurationInMillis?.div(MILLIS_PER_SECOND),
                stressLowSeconds = d.stress?.lowStressDurationInMillis?.div(MILLIS_PER_SECOND),
                stressMediumSeconds = d.stress?.mediumStressDurationInMillis?.div(MILLIS_PER_SECOND),
                stressHighSeconds = d.stress?.highStressDurationInMillis?.div(MILLIS_PER_SECOND),
                raw = f.raw(),
                totalKcal = d.calories?.burnedTotal,
                activeKcal = d.calories?.burnedActive,
                bmrKcal = d.calories?.burnedResting,
                bodyBatteryLatest = d.bodyBattery?.latestValue,
            )
        }

    override fun sleep(range: DateRange): List<SleepRecord> = call {
        client.sleepSummaries(range.start, range.end).mapNotNull { f ->
            val d = f.dto
            val date = keyed("sleep", d.calendarDate?.let(LocalDate::parse)) ?: return@mapNotNull null
            val overall = d.sleepScores?.get("overall")
            SleepRecord(
                date = date,
                sleepSeconds = d.sleepTimeSeconds,
                deepSleepSeconds = d.deepSleepSeconds,
                lightSleepSeconds = d.lightSleepSeconds,
                remSleepSeconds = d.remSleepSeconds,
                awakeSleepSeconds = d.awakeSleepSeconds,
                scoreOverall = overall?.value,
                scoreQualifier = overall?.qualifierKey,
                avgSleepStress = d.avgSleepStress,
                avgHeartRate = d.avgHeartRate,
                sleepEnd = d.sleepEndTimestampGMT?.let(Instant::ofEpochMilli),
                sleepNeedMinutes = d.sleepNeed?.actual,
                sleepNeedBaselineMinutes = d.sleepNeed?.baseline,
                raw = f.raw(),
                scoreFeedback = d.sleepScoreFeedback?.value,
                scoreInsight = d.sleepScoreInsight?.value,
            )
        }
    }

    override fun hrv(range: DateRange): List<HrvRecord> = call {
        client.hrvSummaries(range.start, range.end).mapNotNull { f ->
            val d = f.dto
            val date = keyed("HRV", d.calendarDate?.let(LocalDate::parse)) ?: return@mapNotNull null
            HrvRecord(
                date = date,
                lastNightAvg = d.lastNightAvg,
                lastNight5MinHigh = d.lastNight5MinHigh,
                weeklyAvg = d.weeklyAvg,
                status = d.status?.value,
                baselineLowUpper = d.baseline?.lowUpper,
                baselineBalancedLow = d.baseline?.balancedLow,
                baselineBalancedUpper = d.baseline?.balancedUpper,
                feedbackPhrase = d.feedbackPhrase?.value,
                raw = f.raw(),
            )
        }
    }

    override fun bodyBattery(range: DateRange): List<BodyBatteryRecord> = call {
        val records = client.bodyBatteryReports(range.start, range.end, bodyBatteryChunks).mapNotNull { f ->
            val d = f.dto
            val date = keyed("body battery", d.date) ?: return@mapNotNull null
            val levels = d.levels()
            BodyBatteryRecord(
                date = date,
                charged = d.charged,
                drained = d.drained,
                highest = levels.maxOrNull(),
                lowest = levels.minOrNull(),
                samples = d.samples(),
                raw = f.raw(),
                events = d.events(),
            )
        }
        logReportShape(records)
        records
    }

    /** ADR 0034 3.3: one INFO line per report call, counts only (never a level, a date, a timestamp, a key or a token). */
    private fun logReportShape(records: List<BodyBatteryRecord>) {
        val perDay = records.map { it.samples.size }.sorted()
        log.info(
            "Body Battery report: chunks={}, days={}, points per day min={} median={} max={}",
            bodyBatteryChunks, perDay.size, perDay.firstOrNull() ?: 0, perDay.getOrNull(perDay.size / 2) ?: 0, perDay.lastOrNull() ?: 0,
        )
    }

    override fun stress(range: DateRange): List<StressRecord> = call {
        client.dailyStress(range.start, range.end).mapNotNull { f ->
            val d = f.dto
            val date = keyed("stress", d.calendarDate) ?: return@mapNotNull null
            val values = d.propertyValues.orEmpty()
            fun value(key: String) = values[key]?.toDouble()?.roundToInt()
            StressRecord(
                date = date,
                overallStressLevel = value("overallStressLevel"),
                restSeconds = value("restStressDuration"),
                lowSeconds = value("lowStressDuration"),
                mediumSeconds = value("mediumStressDuration"),
                highSeconds = value("highStressDuration"),
                raw = f.raw(),
            )
        }
    }

    override fun vo2Max(range: DateRange): List<Vo2MaxRecord> = call {
        client.vo2Max(range.start, range.end).flatMap { f ->
            listOf(Vo2MaxSport.GENERIC to f.dto.generic, Vo2MaxSport.CYCLING to f.dto.cycling, Vo2MaxSport.ROWING to f.dto.rowing)
                .mapNotNull { (sport, block) ->
                    block ?: return@mapNotNull null
                    val date = keyed("VO2max $sport", block.calendarDate?.let(LocalDate::parse)) ?: return@mapNotNull null
                    Vo2MaxRecord(date, sport, block.vo2MaxValue, block.vo2MaxPreciseValue, f.raw())
                }
        }
    }

    override fun dailyHeartRate(date: LocalDate): DailyHeartRate? = call {
        val f = client.dailyHeartRate(date) ?: return@call null
        val d = f.dto
        val day = keyed("daily heart rate", d.calendarDate) ?: return@call null
        DailyHeartRate(
            date = day,
            restingHeartRate = d.restingHeartRate,
            minHeartRate = d.minHeartRate,
            maxHeartRate = d.maxHeartRate,
            lastSevenDaysAvgRestingHeartRate = d.lastSevenDaysAvgRestingHeartRate,
            raw = f.raw(),
        )
    }

    /** The endpoint carries no date of its own: the record is keyed by the day it was requested for. */
    override fun fitnessAge(asOf: LocalDate): FitnessAgeRecord? = call {
        val f = client.fitnessAge(asOf) ?: return@call null
        FitnessAgeRecord(asOf, f.dto.fitnessAge, f.dto.chronologicalAge, f.dto.achievableFitnessAge, f.raw())
    }

    override fun heartRateZones(): List<HeartRateZones> = call {
        client.heartRateZones().mapNotNull { f ->
            val d = f.dto
            val sport = keyed("heart rate zones", d.sport?.value) ?: return@mapNotNull null
            HeartRateZones(
                sport = sport,
                trainingMethod = d.trainingMethod?.value,
                restingHeartRateUsed = d.restingHeartRateUsed,
                maxHeartRateUsed = d.maxHeartRateUsed,
                zoneFloors = listOf(d.zone1Floor, d.zone2Floor, d.zone3Floor, d.zone4Floor, d.zone5Floor),
                raw = f.raw(),
            )
        }
    }

    /** Entries without an instant, a calendar date or a weight are skipped: the first two are the key, the last is the point. */
    override fun weight(range: DateRange): List<WeightEntry> = call {
        client.weightEntries(range.start, range.end).mapNotNull { f ->
            val d = f.dto
            val timestamp = keyed("weight", d.timestampGMT?.toLong()?.let(Instant::ofEpochMilli)) ?: return@mapNotNull null
            val date = keyed("weight", d.calendarDate?.let(LocalDate::parse)) ?: return@mapNotNull null
            // D8: Garmin reports `weight` in grams although the spec says kilograms.
            val kg = d.weight?.div(GRAMS_PER_KG) ?: run {
                log.warn("Skipping weight record without a weight value")
                return@mapNotNull null
            }
            WeightEntry(
                timestamp = timestamp,
                date = date,
                weightKg = kg,
                bmi = d.bmi,
                bodyFatPct = measured(d.bodyFat),
                muscleMass = measured(d.muscleMass?.toDouble()),
                raw = f.raw(),
                bodyWaterPct = measured(d.bodyWater),
            )
        }
    }

    /** D12: a weigh-in without a body measurement can carry 0 instead of nothing. No body is 0% fat or water, so it means "not measured". */
    private fun measured(value: Double?): Double? = value?.takeIf { it > 0 }

    /**
     * The goal asked for is "effective from [asOf] for a year". Of several weight goals the one that started last wins
     * (then the last updated); a goal that only starts after [asOf] is ignored, a goal without a start date is in effect
     * (ADR 0021 R12).
     */
    override fun weightGoal(asOf: LocalDate): WeightGoal? = call {
        // D9: the goal's dates are strings in reality; each is parsed leniently, an unparseable one counts as absent.
        // The update date keeps its full precision (R12: two goals with one start date, the one updated last wins).
        class Parsed(val fetched: Fetched<UserGoalDTO>, val start: LocalDate?, val end: LocalDate?, val updated: Instant?)
        client.weightGoals(asOf, asOf.plusDays(WEIGHT_GOAL_LOOKAHEAD_DAYS))
            .filter { it.dto.userGoalType == UserGoalDTO.UserGoalType.WEIGHT_GRAMS && it.dto.goalValue != null }
            .map { f ->
                Parsed(
                    f,
                    lenientDate("weight goal startDate", f.dto.startDate),
                    lenientDate("weight goal endDate", f.dto.endDate),
                    lenientMoment("weight goal updateDate", f.dto.updateDate)?.toInstant(),
                )
            }
            .filter { it.start?.isAfter(asOf) != true }
            .maxWithOrNull(compareBy({ it.start }, { it.updated }))
            ?.let { p ->
                val d = p.fetched.dto
                WeightGoal(
                    goalGrams = checkNotNull(d.goalValue),
                    startDate = p.start,
                    endDate = p.end,
                    category = d.userGoalCategory?.value,
                    raw = p.fetched.raw(),
                )
            }
    }

    /**
     * A date Garmin sends as a string of unspecified shape: `yyyy-MM-dd`, an ISO date-time (an offset or `Z` is converted to
     * the sync zone, without one the date part is taken as it is) or epoch milliseconds. Blank or null is absent; anything
     * else is absent too, with a WARN that names the field but never the value.
     */
    private fun lenientDate(what: String, raw: String?): LocalDate? = lenientMoment(what, raw)?.toLocalDate()

    /**
     * The same lenient reading as [lenientDate], with the time of day: a date alone is the start of that day in the sync
     * zone, a date-time without an offset is a wall clock time in the sync zone, an offset or `Z` and epoch milliseconds
     * are an instant. Callers that compare moments (R12) use this, not the date.
     */
    private fun lenientMoment(what: String, raw: String?): ZonedDateTime? {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return null
        val parsed = runCatching {
            when {
                s.all { it.isDigit() } -> Instant.ofEpochMilli(s.toLong()).atZone(zone)
                s.length == ISO_DATE_LENGTH -> LocalDate.parse(s).atStartOfDay(zone)
                else -> runCatching { OffsetDateTime.parse(s).atZoneSameInstant(zone) }
                    .getOrElse { LocalDateTime.parse(s).atZone(zone) }
            }
        }.getOrNull()
        if (parsed == null) log.warn("Cannot parse {}; treating it as absent", what)
        return parsed
    }

    /**
     * Garmin's food log of one day (ADR 0022 section 4): the day totals and every `mealDetails[].loggedFoods[]` item,
     * keyed by its `logId`. An item without a `logId` has no natural key and is skipped with a WARN (one line, the count).
     * Nothing is judged here: S1 runs in core on every item.
     */
    override fun foodLog(date: LocalDate): GarminFoodLog? = call {
        val day = client.foodLog(date) ?: return@call null
        val totals = day.summary.dto.dailyNutritionContent
        var skipped = 0
        val items = day.meals.flatMap { meal ->
            val slot = slotOf(meal.meal)
            meal.loggedFoods.mapNotNull { f ->
                val logId = f.dto.logId?.takeIf { it.isNotBlank() }
                if (logId == null) {
                    skipped++
                    return@mapNotNull null
                }
                val n = f.dto.nutritionContent
                // The spec: `nutritionContent` is ONE serving and `servingQty` its multiplier (ADR 0022 ruling F3).
                val qty = f.dto.servingQty
                GarminFoodItem(
                    logId = logId,
                    slot = slot,
                    name = f.dto.foodMetaData?.foodName,
                    amount = qty,
                    kcal = n.calories?.let { it * qty },
                    proteinG = n.protein?.let { it * qty },
                    carbsG = n.carbs?.let { it * qty },
                    fatG = n.fat?.let { it * qty },
                    raw = f.raw(),
                )
            }
        }
        if (skipped > 0) log.warn("Skipped {} food log item(s) without a logId", skipped)
        GarminFoodLog(
            GarminFoodDay(date, totals?.calories?.toDouble(), totals?.protein, totals?.carbs, totals?.fat, day.summary.raw()),
            items,
        )
    }

    /**
     * The slot of a Garmin meal, by NAME (the id/index order of Garmin's default meals is not documented): the default name
     * wins over the user's own, so a renamed meal keeps its slot; English and Dutch words; anything else is a snack.
     */
    private fun slotOf(meal: MealDTO?): FoodSlot {
        val names = listOfNotNull(meal?.defaultMealName, meal?.mealName).map { it.trim().lowercase() }
        for (name in names) {
            when {
                BREAKFAST_WORDS.any { it in name } -> return FoodSlot.BREAKFAST
                LUNCH_WORDS.any { it in name } -> return FoodSlot.LUNCH
                DINNER_WORDS.any { it in name } -> return FoodSlot.DINNER
                SNACK_WORDS.any { it in name } -> return FoodSlot.SNACK
            }
        }
        return FoodSlot.SNACK
    }

    override fun activities(range: DateRange, offset: Int, limit: Int): ActivityPage = call {
        val fetched = client.searchActivities(range.start, range.end, offset, limit)
        // `fetched` counts every element Garmin returned, also the ones skipped below: the caller pages on it.
        val activities = fetched.mapNotNull { f ->
            val a = f.dto
            val id = keyed("activity", a.activityId) ?: return@mapNotNull null
            ActivitySummary(
                activityId = id,
                name = a.activityName,
                typeKey = a.activityType?.typeKey,
                startTimeLocal = a.startLocal(),
                startTime = a.startUtc(),
                durationSeconds = a.duration,
                distanceMeters = a.distance,
                averageHeartRate = a.averageHR,
                maxHeartRate = a.maxHR,
                calories = a.calories,
                aerobicTrainingEffect = a.aerobicTrainingEffect,
                anaerobicTrainingEffect = a.anaerobicTrainingEffect,
                trainingLoad = a.activityTrainingLoad,
                hrTimeInZoneSeconds = listOf(a.hrTimeInZone1, a.hrTimeInZone2, a.hrTimeInZone3, a.hrTimeInZone4, a.hrTimeInZone5),
                raw = f.raw(),
            )
        }
        ActivityPage(activities, fetched.size)
    }

    override fun activityDetail(activityId: Long): ActivityDetail = call {
        val f = client.activityDetail(activityId)
        val summary = f.dto.summaryDTO
        ActivityDetail(
            activityId = activityId, // keyed by the id we asked for
            recoveryHeartRate = summary?.recoveryHeartRate,
            trainingEffectLabel = summary?.trainingEffectLabel,
            bodyBatteryDifference = summary?.differenceBodyBattery?.toDouble(),
            raw = f.raw(),
        )
    }

    override fun activityFile(activityId: Long): ActivityFile = call {
        val fit = ActivityArchive.extractFit(client.downloadActivityFile(activityId))
        val samples = FitHeartRateDecoder.decode(fit).map { HeartRateSample(it.timestamp, it.bpm) }
        ActivityFile(activityId, fit, samples, FitRouteDecoderAdapter.toCore(fit))
    }

    private fun <T> call(block: () -> T): T {
        OutsideCalls.refuseInsideTransaction("Garmin")
        val startedAt = clock.instant()
        return try {
            block().also { recordAcceptance(startedAt) }
        } catch (e: GarminApiException) {
            translate(e, startedAt)
        } catch (e: DateTimeParseException) {
            // No message, no cause: DateTimeParseException quotes the value, which would reach last_error (ADR 0003 §2a).
            throw GarminSourceException.Unavailable("Unparseable date in Garmin response")
        }
    }

    private fun translate(e: GarminApiException, startedAt: Instant): Nothing {
        if (e is GarminApiException.Unauthorized) recordRejection(e, startedAt)
        throw when (e) {
            is GarminApiException.NoApiKey, is GarminApiException.Unauthorized ->
                GarminSourceException.Unauthorized(e.message.orEmpty(), e)
            is GarminApiException.RateLimited -> GarminSourceException.RateLimited(e.message.orEmpty(), e)
            is GarminApiException.NotFound -> GarminSourceException.NotFound(e.message.orEmpty(), e)
            is GarminApiException.Forbidden -> GarminSourceException.Forbidden(e.message.orEmpty(), e)
            is GarminApiException.Interrupted -> GarminSourceException.Interrupted(e.message.orEmpty(), e)
            is GarminApiException.HttpStatus, is GarminApiException.Transport, is GarminApiException.InvalidResponse ->
                GarminSourceException.Unavailable(e.message.orEmpty(), e)
        }
    }

    private fun recordAcceptance(startedAt: Instant) {
        try {
            onKeyAccepted(startedAt)
        } catch (f: RuntimeException) {
            log.warn("Could not record that Garmin accepted the key: {}", f.javaClass.simpleName)
        }
    }

    private fun recordRejection(e: GarminApiException.Unauthorized, startedAt: Instant) {
        try {
            onKeyRejected(e.message.orEmpty(), startedAt)
        } catch (f: RuntimeException) {
            log.warn("Could not record that Garmin rejected the key: {}", f.javaClass.simpleName)
        }
    }

    private fun <T : Any> keyed(what: String, key: T?): T? {
        if (key == null) log.warn("Skipping {} record without a natural key (date/id)", what)
        return key
    }

    private fun <T> Fetched<T>.raw() = RawJson(rawJson)

    /** Body Battery levels (0-100) in time order; the column comes from the descriptors, falling back to index 1. */
    private fun BodyBatteryDailyReportDTO.levels(): List<Int> {
        val column = descriptorColumn("level", DEFAULT_LEVEL_COLUMN)
        return bodyBatteryValuesArray.orEmpty().mapNotNull { (it?.getOrNull(column) as? Number)?.roundedLevel() }
    }

    /**
     * A level rounded HALF_UP, the same as the V4 backfill's `round(numeric)` for the 0-100 range, so a
     * backfilled day and a re-synced day store the same samples (and highest/lowest) for the same raw.
     */
    private fun Number.roundedLevel(): Int = BigDecimal(toString()).setScale(0, RoundingMode.HALF_UP).toInt()

    /**
     * Readings with a numeric timestamp and level (a null row or a row with a null cell is skipped, D11), sorted by
     * timestamp; the last row wins when two share a timestamp. The columns come from the descriptors, falling back to
     * indexes 0 and 1.
     */
    private fun BodyBatteryDailyReportDTO.samples(): List<BodyBatterySample> {
        val tsColumn = descriptorColumn("timestamp", DEFAULT_TIMESTAMP_COLUMN)
        val levelColumn = descriptorColumn("level", DEFAULT_LEVEL_COLUMN)
        return bodyBatteryValuesArray.orEmpty()
            .mapNotNull { row ->
                if (row == null) return@mapNotNull null
                val ts = row.getOrNull(tsColumn) as? Number ?: return@mapNotNull null
                val level = row.getOrNull(levelColumn) as? Number ?: return@mapNotNull null
                BodyBatterySample(Instant.ofEpochMilli(ts.toLong()), level.roundedLevel())
            }
            .associateBy { it.timestamp }
            .values
            .sortedBy { it.timestamp }
    }

    /**
     * `bodyBatteryActivityEvent` (ADR 0010 section 4): an event without type or start is skipped, with ONE WARN carrying
     * the count only. Start is the GMT wall clock read as UTC; duration is milliseconds / 1000, truncated (as the V8
     * backfill does).
     */
    private fun BodyBatteryDailyReportDTO.events(): List<BodyBatteryEvent> {
        val all = bodyBatteryActivityEvent.orEmpty()
        val mapped = all.mapNotNull { e ->
            val type = e.eventType ?: return@mapNotNull null
            val start = e.eventStartTimeGmt ?: return@mapNotNull null
            BodyBatteryEvent(
                type = type,
                start = start.toInstant(ZoneOffset.UTC),
                durationSeconds = e.durationInMilliseconds?.let { it / MILLIS_PER_SECOND },
                impact = e.bodyBatteryImpact,
                feedbackType = e.feedbackType,
                shortFeedback = e.shortFeedback,
            )
        }
        if (mapped.size < all.size) log.warn("Skipped {} body battery event(s) without type or start time", all.size - mapped.size)
        return mapped
    }

    private fun BodyBatteryDailyReportDTO.descriptorColumn(keyPart: String, default: Int): Int =
        bodyBatteryValueDescriptorDTOList
            ?.firstOrNull { it.bodyBatteryValueDescriptorKey?.contains(keyPart, ignoreCase = true) == true }
            ?.bodyBatteryValueDescriptorIndex
            ?: default

    /** `startTimeLocal` parsed; wall-clock time without a zone. */
    private fun SummarizedActivityDTO.startLocal(): LocalDateTime? = startTimeLocal?.let { LocalDateTime.parse(it, GARMIN_DATE_TIME) }

    /** `startTimeGMT` parsed as a UTC instant. */
    private fun SummarizedActivityDTO.startUtc(): Instant? =
        startTimeGMT?.let { LocalDateTime.parse(it, GARMIN_DATE_TIME).toInstant(ZoneOffset.UTC) }

    private companion object {
        const val DEFAULT_LEVEL_COLUMN = 1
        const val DEFAULT_TIMESTAMP_COLUMN = 0
        const val MILLIS_PER_SECOND = 1000
        const val WEIGHT_GOAL_LOOKAHEAD_DAYS = 365L
        const val GRAMS_PER_KG = 1000.0
        const val ISO_DATE_LENGTH = 10
        val BREAKFAST_WORDS = listOf("breakfast", "ontbijt")
        val LUNCH_WORDS = listOf("lunch")
        val DINNER_WORDS = listOf("dinner", "diner", "avondeten", "supper")
        val SNACK_WORDS = listOf("snack", "tussendoor")
        val GARMIN_DATE_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        val log = LoggerFactory.getLogger(GarminClientDataSource::class.java)
    }
}
