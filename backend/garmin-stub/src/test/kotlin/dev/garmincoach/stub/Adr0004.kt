package dev.garmincoach.stub

import dev.garmincoach.garmin.ApiKeySupplier
import dev.garmincoach.garmin.GarminClientConfig
import dev.garmincoach.garmin.GarminPersonalApiClient
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.net.URI
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * The readiness oracle of the scenario tests: ADR 0004 as `core` computes it, copied from `core/dashboard`
 * (`ReadinessModel`, `Rounding`, `Baselines`, `DashboardService`), because the stub may not depend on `core`.
 * KEEP IT IN STEP with core: the arithmetic (BigDecimal.valueOf, DECIMAL128 shares, the HALF_UP sum of rounded
 * contributions R2, integer-hundredths coverage R10, R5/R6/R9/R11, the windows) is copied, not re-derived.
 *
 * Its inputs are what the stub SERVES, read through the real `GarminPersonalApiClient` (see [fromServed]), mapped the
 * way the app's adapter maps them: sleep score and wake time from the sleep summary, HRV last night and the band from the
 * HRV summary, resting HR from the daily summary, Body Battery samples from the report, the load from the activity
 * search on the `startTimeLocal` date. It never reads the stub's internal `Day` fields.
 */
internal class Adr0004(private val served: Served) {
    enum class Status { OK, INSUFFICIENT_DATA }

    enum class Band { READY, MODERATE, TAKE_IT_EASY }

    data class Readiness(
        val status: Status,
        val score: Int?,
        val band: Band?,
        val coverage: Double,
        val missing: Set<Factor>,
        /** The unrounded sub-score of each present factor. */
        val subScores: Map<Factor, Double>,
    )

    enum class Factor(val weightHundredths: Int) { SLEEP(30), HRV(25), RESTING_HR(20), BODY_BATTERY(15), LOAD(10) }

    /** One HRV summary as served: last night's average and the baseline band (null cells when Garmin sends none). */
    data class Hrv(val lastNight: Int?, val lowUpper: Int?, val balancedLow: Int?, val balancedUpper: Int?)

    /** Everything the oracle needs, as parsed from the served responses. */
    class Served(
        val sleepScore: Map<LocalDate, Int>,
        val sleepEnd: Map<LocalDate, Instant>,
        val hrv: Map<LocalDate, Hrv>,
        val restingHr: Map<LocalDate, Int>,
        val bodyBatterySamples: List<Pair<Instant, Int>>,
        /** Sum of `activityTrainingLoad` per `startTimeLocal` date; dates without load are absent. */
        val trainingLoad: Map<LocalDate, Double>,
        /** Earliest calendar date across daily summary, sleep, HRV and Body Battery (R6). */
        val firstStoredDay: LocalDate?,
    )

    private val hrvLastNight: Map<LocalDate, Int> = served.hrv.mapNotNull { (d, h) -> h.lastNight?.let { d to it } }.toMap()

    // --- values the scenario tests ask about, as served ---

    fun sleepScore(date: LocalDate): Int? = served.sleepScore[date]

    fun hrvLastNight(date: LocalDate): Int? = hrvLastNight[date]

    fun restingHr(date: LocalDate): Int? = served.restingHr[date]

    /** The unrounded 28-day HRV baseline mean (R3/R4), null when fewer than 14 nights. */
    fun hrvBaseline28d(date: LocalDate): Double? = baseline(hrvLastNight, date, BASELINE_28D_DAYS, BASELINE_28D_MIN_DAYS).mean

    // --- core/dashboard/Baselines.kt ---

    private class ExactBaseline(val mean: Double?, val sampleDays: Int, val valid: Boolean)

    private fun baseline(series: Map<LocalDate, Int>, date: LocalDate, windowDays: Int, minDays: Int): ExactBaseline {
        val values = (1..windowDays).mapNotNull { series[date.minusDays(it.toLong())] }
        val valid = values.size >= minDays
        val mean = if (valid) values.sumOf { it.toLong() }.toDouble() / values.size else null
        return ExactBaseline(mean, values.size, valid)
    }

    // --- core/dashboard/DashboardService.kt ---

    /** Nearest sample to the wake time within `[wake-30m, wake+60m]`, the later one on a tie (R9). */
    fun bodyBatteryAtWake(date: LocalDate): Int? {
        val wake = served.sleepEnd[date] ?: return null
        val lo = wake.minus(WAKE_WINDOW_BEFORE)
        val hi = wake.plus(WAKE_WINDOW_AFTER)
        return served.bodyBatterySamples
            .filter { (at, _) -> !at.isBefore(lo) && !at.isAfter(hi) }
            .minWithOrNull(compareBy({ abs(it.first.toEpochMilli() - wake.toEpochMilli()) }, { -it.first.toEpochMilli() }))
            ?.second
    }

    private class LoadResult(val acute: Double, val chronicWeekly: Double, val ratio: Double?, val enoughHistory: Boolean)

    private fun load(date: LocalDate): LoadResult {
        val loads = served.trainingLoad.filterKeys { !it.isBefore(date.minusDays(27)) && !it.isAfter(date) }
        val acute = loads.filterKeys { !it.isBefore(date.minusDays(6)) && !it.isAfter(date) }.values.sum()
        val chronicWeekly = loads.values.sum() / 4.0
        val first = served.firstStoredDay
        val enoughHistory = first != null && ChronoUnit.DAYS.between(first, date) >= MIN_LOAD_HISTORY_DAYS
        val ratio = if (enoughHistory && chronicWeekly > 0.0) acute / chronicWeekly else null
        return LoadResult(acute, chronicWeekly, ratio, enoughHistory)
    }

    /** Null when there is not enough history (R6) or no chronic load. */
    fun loadRatio(date: LocalDate): Double? = load(date).ratio

    fun readiness(date: LocalDate): Readiness {
        val rhr = served.restingHr[date]
        val rhrBaseline = baseline(served.restingHr, date, BASELINE_7D_DAYS, BASELINE_7D_MIN_DAYS)
        val load = load(date)
        // Present = the sub-score; null = missing (core's FactorEval.Missing, whatever the reason).
        val subScores: Map<Factor, Double?> = mapOf(
            Factor.SLEEP to served.sleepScore[date]?.toDouble(),
            Factor.HRV to hrvSubScore(served.hrv[date]),
            Factor.RESTING_HR to rhr?.let { v -> rhrBaseline.mean?.let { restingHrSubScore(v, it) } },
            Factor.BODY_BATTERY to bodyBatteryAtWake(date)?.toDouble(),
            Factor.LOAD to if (load.enoughHistory) load.ratio?.let(::loadSubScore) else null,
        )
        return assess(subScores)
    }

    /** R5: value null -> missing; any band edge null, `lowUpper <= 0` or `lowUpper >= balancedLow` -> missing (BASELINE_NOT_READY). */
    private fun hrvSubScore(h: Hrv?): Double? {
        val x = h?.lastNight ?: return null
        val low = h.lowUpper
        val balanced = h.balancedLow
        if (low == null || balanced == null || h.balancedUpper == null || low <= 0 || low >= balanced) return null
        return when {
            x >= balanced -> 100.0
            x >= low -> 60.0 + 40.0 * (x - low) / (balanced - low)
            else -> maxOf(0.0, 60.0 * x / low)
        }
    }

    // --- core/dashboard/ReadinessModel.kt ---

    private fun restingHrSubScore(value: Int, baselineMean: Double): Double {
        val delta = value - baselineMean
        return if (delta <= 0) 100.0 else maxOf(0.0, 100.0 - 10.0 * delta)
    }

    private fun loadSubScore(ratio: Double): Double =
        if (ratio <= SAFE_LOAD_MAX) 100.0 else maxOf(0.0, 100.0 - 200.0 * (ratio - SAFE_LOAD_MAX))

    fun bandOf(score: Int): Band = when {
        score >= READY_MIN_SCORE -> Band.READY
        score >= MODERATE_MIN_SCORE -> Band.MODERATE
        else -> Band.TAKE_IT_EASY
    }

    /** R2/R10: coverage in integer hundredths; each contribution rounded to 1 decimal, the score the HALF_UP rounded sum of those. */
    private fun assess(subScores: Map<Factor, Double?>): Readiness {
        val present = subScores.filterValues { it != null }
        val coverageHundredths = present.keys.sumOf { it.weightHundredths }
        val sufficient = coverageHundredths >= MIN_COVERAGE_HUNDREDTHS && (Factor.SLEEP in present || Factor.HRV in present)
        val score = if (sufficient) {
            roundToInt(
                present.entries.map { (factor, subScore) ->
                    val share = BigDecimal(factor.weightHundredths).divide(BigDecimal(coverageHundredths), MathContext.DECIMAL128)
                    round(share.multiply(BigDecimal.valueOf(requireNotNull(subScore))), 1).toDouble()
                }.fold(BigDecimal.ZERO) { a, c -> a + BigDecimal.valueOf(c) },
            )
        } else {
            null
        }
        return Readiness(
            status = if (sufficient) Status.OK else Status.INSUFFICIENT_DATA,
            score = score,
            band = score?.let(::bandOf),
            coverage = coverageHundredths / 100.0,
            missing = subScores.filterValues { it == null }.keys,
            subScores = present.mapValues { requireNotNull(it.value) },
        )
    }

    // --- core/dashboard/Rounding.kt (R1) ---

    private fun round(value: BigDecimal, scale: Int): BigDecimal = value.setScale(scale, RoundingMode.HALF_UP)

    private fun roundToInt(value: BigDecimal): Int = round(value, 0).intValueExact()

    companion object {
        private const val BASELINE_7D_DAYS = 7
        private const val BASELINE_7D_MIN_DAYS = 4
        private const val BASELINE_28D_DAYS = 28
        private const val BASELINE_28D_MIN_DAYS = 14
        private val WAKE_WINDOW_BEFORE: Duration = Duration.ofMinutes(30)
        private val WAKE_WINDOW_AFTER: Duration = Duration.ofMinutes(60)
        private const val MIN_COVERAGE_HUNDREDTHS = 60
        private const val SAFE_LOAD_MAX = 1.3
        private const val MIN_LOAD_HISTORY_DAYS = 27L
        private const val READY_MIN_SCORE = 75
        private const val MODERATE_MIN_SCORE = 50

        /** 1 decimal, HALF_UP through BigDecimal.valueOf (R1), for messages. */
        fun rounded(value: Double): Double = BigDecimal.valueOf(value).setScale(1, RoundingMode.HALF_UP).toDouble()

        /**
         * Reads the whole served window over HTTP with the real client (a mapping failure throws) and builds the oracle.
         * The client's clock follows the stub's, so a token the stub issues is never expired for the client.
         */
        fun fromServed(stub: StubHarness): Adr0004 {
            val now = stub.clock.instant()
            val today = now.atZone(ZONE).toLocalDate()
            val client = GarminPersonalApiClient(
                GarminClientConfig(baseUrl = URI.create(stub.baseUrl), minRequestInterval = Duration.ZERO),
                ApiKeySupplier { "stub-key" },
                Clock.fixed(now, ZONE),
            )
            val start = today.minusDays(Scenarios.WINDOW_DAYS - 1)
            fun <T> chunked(size: Long, fetch: (LocalDate, LocalDate) -> List<T>): List<T> =
                generateSequence(start) { it.plusDays(size) }.takeWhile { !it.isAfter(today) }.flatMap { from -> fetch(from, minOf(from.plusDays(size - 1), today)) }.toList()

            val summaries = client.dailySummaries(start, today).map { it.dto }
            val sleeps = chunked(31) { f, t -> client.sleepSummaries(f, t) }.map { it.dto }
            val hrvs = chunked(28) { f, t -> client.hrvSummaries(f, t) }.map { it.dto }
            val reports = chunked(31) { f, t -> client.bodyBatteryReports(f, t) }.map { it.dto }
            val activities = generateSequence(0) { it + 100 }.map { client.searchActivities(start, today, it, 100) }
                .takeWhile { it.isNotEmpty() }.flatten().map { it.dto }.toList()

            val served = Served(
                sleepScore = sleeps.mapNotNull { s -> s.sleepScores?.get("overall")?.value?.let { LocalDate.parse(s.calendarDate) to it } }.toMap(),
                sleepEnd = sleeps.mapNotNull { s -> s.sleepEndTimestampGMT?.let { LocalDate.parse(s.calendarDate) to Instant.ofEpochMilli(it) } }.toMap(),
                hrv = hrvs.associate { h ->
                    LocalDate.parse(h.calendarDate) to Hrv(h.lastNightAvg, h.baseline?.lowUpper, h.baseline?.balancedLow, h.baseline?.balancedUpper)
                },
                restingHr = summaries.mapNotNull { s -> s.calendarDate?.let { d -> s.heartRate?.restingValue?.let { d to it } } }.toMap(),
                bodyBatterySamples = reports.flatMap { r ->
                    r.bodyBatteryValuesArray.orEmpty().filterNotNull().map { Instant.ofEpochMilli((it[0] as Number).toLong()) to (it[1] as Number).toInt() }
                },
                trainingLoad = activities.mapNotNull { a ->
                    val load = a.activityTrainingLoad ?: return@mapNotNull null
                    LocalDate.parse(requireNotNull(a.startTimeLocal).take(10)) to load
                }.groupBy({ it.first }, { it.second }).mapValues { (_, v) -> v.sum() },
                firstStoredDay = (summaries.mapNotNull { it.calendarDate } + sleeps.map { LocalDate.parse(it.calendarDate) } +
                    hrvs.map { LocalDate.parse(it.calendarDate) } + reports.mapNotNull { it.date }).minOrNull(),
            )
            return Adr0004(served)
        }
    }
}
