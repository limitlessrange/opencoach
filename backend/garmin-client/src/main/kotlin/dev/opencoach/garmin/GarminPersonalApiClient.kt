package dev.opencoach.garmin

import dev.opencoach.garmin.model.ActivitySummaryDTO
import dev.opencoach.garmin.model.BodyBatteryDailyReportDTO
import dev.opencoach.garmin.model.DailyHeartRateDTO
import dev.opencoach.garmin.model.DailyNutritionSummaryDTO
import dev.opencoach.garmin.model.DailySleepDTO
import dev.opencoach.garmin.model.DateWeightDTO
import dev.opencoach.garmin.model.FitnessAgeDTO
import dev.opencoach.garmin.model.HeartRateZonesDTO
import dev.opencoach.garmin.model.HrvSummaryDTO
import dev.opencoach.garmin.model.MaxMetDTO
import dev.opencoach.garmin.model.MultiValueWellnessChartItemDTO
import dev.opencoach.garmin.model.SummarizedActivityDTO
import dev.opencoach.garmin.model.UserDailySummaryV2DTO
import dev.opencoach.garmin.model.UserGoalDTO
import org.slf4j.LoggerFactory
import tools.jackson.core.JacksonException
import tools.jackson.databind.DeserializationFeature
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.KotlinModule
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/** Read-only client for the Garmin Connect Personal API. Thread-safe; requests are serialised by the pacer. */
class GarminPersonalApiClient(
    private val config: GarminClientConfig,
    apiKeySupplier: ApiKeySupplier,
    private val clock: Clock = Clock.systemUTC(),
    private val httpClient: HttpClient = HttpClient.newBuilder().connectTimeout(config.requestTimeout).build(),
    private val sleeper: (Duration) -> Unit = ::sleepInterruptibly,
) {
    private val tokens = BearerTokenProvider(config, apiKeySupplier, clock, httpClient)
    private val pacerLock = Any()
    private var lastRequestAt: Instant? = null

    /**
     * Checks that Garmin accepts [key], without caching the token or using the supplier.
     * @throws GarminApiException.Unauthorized when Garmin answers 401/403; other [GarminApiException]s when Garmin
     *   cannot be reached or answers unexpectedly.
     */
    fun verifyApiKey(key: String) = tokens.verify(key)

    /** Drops the cached bearer token: call after the API key changed. */
    fun invalidateToken() = tokens.invalidate()

    fun dailySummaries(start: LocalDate, end: LocalDate): List<Fetched<UserDailySummaryV2DTO>> =
        fetchList("/usersummary-service/v2/dailysummaries", listOf("startDate" to start, "endDate" to end), unwrap = "data")

    fun sleepSummaries(start: LocalDate, end: LocalDate): List<Fetched<DailySleepDTO>> =
        fetchList("/sleep-service/sleep/dailySleepSummariesByDate", listOf("startDate" to start, "endDate" to end))

    fun hrvSummaries(start: LocalDate, end: LocalDate): List<Fetched<HrvSummaryDTO>> =
        fetchList("/hrv-service/hrv/daily/$start/$end", unwrap = "hrvSummaries")

    /**
     * [chunks] is the spec's `chunks` query parameter (number of intervals per day; Garmin answers the low and the high
     * of each). Zero (the default) leaves it out, which is the call as it was before ADR 0034.
     */
    fun bodyBatteryReports(start: LocalDate, end: LocalDate, chunks: Int = 0): List<Fetched<BodyBatteryDailyReportDTO>> =
        fetchList(
            "/wellness-service/wellness/bodyBattery/reports/daily",
            listOf("startDate" to start, "endDate" to end) + if (chunks > 0) listOf("chunks" to chunks) else emptyList(),
        )

    fun dailyStress(start: LocalDate, end: LocalDate): List<Fetched<MultiValueWellnessChartItemDTO>> =
        fetchList("/usersummary-service/stats/stress/daily/$start/$end")

    fun vo2Max(start: LocalDate, end: LocalDate): List<Fetched<MaxMetDTO>> =
        fetchList("/metrics-service/metrics/maxmet/daily/$start/$end")

    /** Null when Garmin has no heart rate data for [date] (empty body). */
    fun dailyHeartRate(date: LocalDate): Fetched<DailyHeartRateDTO>? =
        readTree(get("/wellness-service/wellness/dailyHeartRate", listOf("date" to date)))?.let { element(it) }

    /** Null when Garmin has no fitness age for [date] (empty body). The endpoint returns one object (ADR 0003, D4). */
    fun fitnessAge(date: LocalDate): Fetched<FitnessAgeDTO>? =
        readTree(get("/fitnessage-service/fitnessage/v2/$date"))?.let { element(it) }

    /**
     * Every weigh-in of the range, one [Fetched] per `allWeightMetrics[]` entry (`includeAll=true`), oldest summary first.
     * Empty when Garmin has no weight data (empty body or no summaries).
     */
    fun weightEntries(start: LocalDate, end: LocalDate): List<Fetched<DateWeightDTO>> {
        val root = readTree(get("/weight-service/weight/range/$start/$end", listOf("includeAll" to true))) ?: return emptyList()
        val summaries = root.path("dailyWeightSummaries")
        if (summaries.isMissingNode || summaries.isNull) return emptyList()
        if (!summaries.isArray) throw GarminApiException.InvalidResponse("Expected dailyWeightSummaries to be a JSON array")
        return summaries.toList().flatMap { summary ->
            val metrics = summary.path("allWeightMetrics")
            if (metrics.isMissingNode || metrics.isNull) {
                emptyList()
            } else {
                if (!metrics.isArray) throw GarminApiException.InvalidResponse("Expected allWeightMetrics to be a JSON array")
                metrics.toList().map { element<DateWeightDTO>(it) }
            }
        }
    }

    /** The `userGoals[]` of the effective weight goals for [start]..[end], one [Fetched] per goal; empty when Garmin has none. */
    fun weightGoals(start: LocalDate, end: LocalDate): List<Fetched<UserGoalDTO>> =
        fetchList("/goal-service/goal/user/effective/weightgoal/$start/$end", unwrap = "userGoals")

    /**
     * Garmin's food log of [date] (goals and images are not asked for). Null when Garmin has nothing for the date (empty
     * body). Each `mealDetails[].loggedFoods[]` item comes with its own raw JSON.
     */
    fun foodLog(date: LocalDate): FoodLogDay? {
        val root = readTree(get("/nutrition-service/food/logs/$date", listOf("includeGoals" to false, "includeMedia" to false))) ?: return null
        val summary = element<DailyNutritionSummaryDTO>(root)
        val mealNodes = root.path("mealDetails").takeIf { it.isArray }?.toList().orEmpty()
        val meals = summary.dto.mealDetails.orEmpty().mapIndexed { m, details ->
            val foodNodes = mealNodes.getOrNull(m)?.path("loggedFoods")?.takeIf { it.isArray }?.toList().orEmpty()
            FoodLogMeal(
                details.meal,
                details.loggedFoods.orEmpty().mapIndexed { i, food ->
                    val node = foodNodes.getOrNull(i) ?: throw GarminApiException.InvalidResponse("Cannot match logged food $i of meal $m")
                    Fetched(food, mapper.writeValueAsString(node))
                },
            )
        }
        return FoodLogDay(summary, meals)
    }

    fun heartRateZones(): List<Fetched<HeartRateZonesDTO>> =
        fetchList("/biometric-service/heartRateZones/v2")

    fun searchActivities(start: LocalDate, end: LocalDate, offset: Int, limit: Int): List<Fetched<SummarizedActivityDTO>> =
        fetchList(
            "/activitylist-service/activities/search/activities",
            listOf("startDate" to start, "endDate" to end, "start" to offset, "limit" to limit),
        )

    fun activityDetail(id: Long): Fetched<ActivitySummaryDTO> {
        val tree = readTree(get("/activity-service/activity/$id"))
            ?: throw GarminApiException.InvalidResponse("Empty activity detail for $id")
        return element(tree)
    }

    /** Raw bytes of the original activity file (normally a ZIP holding a FIT file). */
    fun downloadActivityFile(id: Long): ByteArray =
        get("/download-service/files/activity/$id", accept = FILE_ACCEPT)
            .also { if (it.isEmpty()) throw GarminApiException.InvalidResponse("Empty activity file for $id") }

    // --- JSON handling ---

    private inline fun <reified T : Any> fetchList(
        path: String,
        query: List<Pair<String, Any>> = emptyList(),
        unwrap: String? = null,
    ): List<Fetched<T>> {
        val root = readTree(get(path, query)) ?: return emptyList()
        val array = if (unwrap == null) root else root.path(unwrap)
        if (array.isMissingNode || array.isNull) return emptyList()
        if (!array.isArray) throw GarminApiException.InvalidResponse("Expected a JSON array from $path")
        return array.toList().map { element<T>(it) }
    }

    private inline fun <reified T : Any> element(node: JsonNode): Fetched<T> = try {
        Fetched(mapper.treeToValue(node, T::class.java), mapper.writeValueAsString(node))
    } catch (e: JacksonException) {
        logMappingFailure(T::class.simpleName, e, node)
        // No Jackson message and no cause: both quote the offending value, which would reach sync_state.last_error.
        throw GarminApiException.InvalidResponse("Cannot map ${T::class.simpleName} at ${e.pathReference}")
    }

    /**
     * One WARN line to find the deviation: target type, Jackson's reference chain (field names and indexes only) and the
     * record's shape (names and JSON types). No values and not Jackson's message, which quotes the offending value.
     */
    private fun logMappingFailure(type: String?, e: JacksonException, node: JsonNode) {
        val line = "Cannot map $type; path: ${e.pathReference}; shape: ${JsonShape.render(node)}"
        log.warn(JsonShape.cap(line, MAX_LOG_LINE))
    }

    private fun readTree(body: ByteArray): JsonNode? {
        if (body.isEmpty() || body.all { it.toInt().toChar().isWhitespace() }) return null
        return try {
            mapper.readTree(body)
        } catch (e: JacksonException) {
            // Jackson's message quotes the offending token (body content), so only the position is kept.
            throw GarminApiException.InvalidResponse("Response is not valid JSON (line ${e.location?.lineNr}, column ${e.location?.columnNr})")
        }
    }

    // --- HTTP handling ---

    private fun get(path: String, query: List<Pair<String, Any>> = emptyList(), accept: String = "application/json"): ByteArray {
        val target = path + query.joinToString(separator = "&", prefix = if (query.isEmpty()) "" else "?") { (name, value) ->
            "$name=${URLEncoder.encode(value.toString(), Charsets.UTF_8)}"
        }
        var authRetried = false
        var rateLimitRetries = 0
        while (true) {
            val token = tokens.token()
            val response = send(target, token, accept)
            val status = response.statusCode()
            when {
                status in 200..299 -> return response.body()
                status == 401 && !authRetried -> {
                    authRetried = true
                    tokens.invalidate(token)
                }
                status == 429 || status == 503 -> {
                    if (rateLimitRetries >= config.maxRateLimitRetries) {
                        throw GarminApiException.RateLimited("GET $target is rate limited (HTTP $status after $rateLimitRetries retries)")
                    }
                    sleeper(retryDelay(response, rateLimitRetries++))
                }
                else -> throw failure(status, response, target)
            }
        }
    }

    private fun failure(status: Int, response: HttpResponse<ByteArray>, target: String) =
        httpFailure(status, String(response.body(), Charsets.UTF_8), "GET $target")

    private fun send(target: String, token: String, accept: String): HttpResponse<ByteArray> {
        val request = HttpRequest.newBuilder(URI.create(config.baseUrl.toString().trimEnd('/') + target))
            .timeout(config.requestTimeout)
            .header("Authorization", "Bearer $token")
            .header("Accept", accept)
            .GET()
            .build()
        awaitTurn()
        log.debug("GET {}", target)
        return httpClient.sendWithin(request, HttpResponse.BodyHandlers.ofByteArray(), config.requestTimeout, "GET $target")
    }

    /**
     * Sleeps so that consecutive requests are at least `minRequestInterval` apart, and never longer than that: a clock that
     * stepped back (NTP, a manual change) must not make the pause the size of the step (ADR 0048 R11).
     */
    private fun awaitTurn() = synchronized(pacerLock) {
        lastRequestAt?.let { last ->
            val wait = (config.minRequestInterval - Duration.between(last, clock.instant())).coerceAtMost(config.minRequestInterval)
            if (!wait.isNegative && !wait.isZero) sleeper(wait)
        }
        lastRequestAt = clock.instant()
    }

    private fun retryDelay(response: HttpResponse<*>, attempt: Int): Duration {
        val delay = retryAfter(response)
            ?: config.initialBackoff.multipliedBy(1L shl attempt.coerceAtMost(MAX_BACKOFF_SHIFT))
        return delay.coerceAtMost(config.maxBackoff)
    }

    /** `Retry-After` is either delay-seconds or an HTTP-date (RFC 9110). */
    private fun retryAfter(response: HttpResponse<*>): Duration? {
        val value = response.headers().firstValue("Retry-After").orElse(null)?.trim() ?: return null
        value.toLongOrNull()?.let { return Duration.ofSeconds(it.coerceAtLeast(0)) }
        return try {
            val date = ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()
            Duration.between(clock.instant(), date).coerceAtLeast(Duration.ZERO)
        } catch (_: DateTimeParseException) {
            null
        }
    }

    private companion object {
        const val FILE_ACCEPT = "application/zip, application/x-zip-compressed, application/octet-stream"
        const val MAX_BACKOFF_SHIFT = 20
        const val MAX_LOG_LINE = 4096
        val log = LoggerFactory.getLogger(GarminPersonalApiClient::class.java)
        val mapper: JsonMapper = JsonMapper.builder()
            .addModule(KotlinModule.Builder().build())
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build()
    }
}
