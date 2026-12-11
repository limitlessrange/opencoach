package dev.garmincoach.stub

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** 2026-11-19 11:00 in Amsterdam: part-way through "today", so today's totals are partial. */
internal val NOW: Instant = Instant.parse("2026-11-19T10:00:00Z")
internal val ZONE: ZoneId = ZoneId.of("Europe/Amsterdam")
internal val TODAY: LocalDate = NOW.atZone(ZONE).toLocalDate()
internal const val SEED = 7L

/** A clock tests can move. */
internal class MutableClock(private var now: Instant) : Clock() {
    /** Test hook: while true, reading the clock throws, which makes any data route fail with a bug-like exception. */
    @Volatile
    var failing = false

    override fun instant(): Instant = if (failing) throw IllegalStateException("clock failure injected by the test") else now
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId?): Clock = this

    fun set(instant: Instant) {
        now = instant
    }
}

internal class Reply(val status: Int, val body: ByteArray) {
    val text: String get() = String(body, Charsets.UTF_8)
}

/**
 * An in-process stub on the literal loopback address with a free port: a second bind to `127.0.0.1` on a taken port is
 * refused, so no other process can take over our requests (retro 005).
 */
internal class StubHarness(val seed: Long = SEED, val clock: MutableClock = MutableClock(NOW), val scenario: StubScenario = StubScenario.DEFAULT) : AutoCloseable {
    private val server = StubServer(seed, ZONE, clock, "127.0.0.1", 0, scenario).start()
    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()
    private val retrying = RetryingHttp(http)
    val baseUrl = "http://127.0.0.1:${server.port}"

    /** The same days the stub serves, for expected values (a pure function of the seed and the date). */
    fun days() = Days(seed, ZONE, clock.instant().atZone(ZONE).toLocalDate(), scenario)

    fun wellness() = Wellness(days(), ZONE, clock.instant())

    fun token(): String = String(post(TOKEN_PATH, "ApiKey stub-key").body)

    /** GET with a fresh bearer token, `Accept: application/json` unless [accept] says otherwise. */
    fun get(path: String, accept: String? = "application/json", bearer: String? = token()): Reply {
        val request = HttpRequest.newBuilder(URI.create(baseUrl + path)).timeout(Duration.ofSeconds(30)).GET()
        if (accept != null) request.header("Accept", accept)
        if (bearer != null) request.header("Authorization", "Bearer $bearer")
        val response = retrying.send(request.build())
        return Reply(response.statusCode(), response.body())
    }

    fun post(path: String, authorization: String?): Reply {
        val request = HttpRequest.newBuilder(URI.create(baseUrl + path)).timeout(Duration.ofSeconds(30)).POST(HttpRequest.BodyPublishers.noBody())
        if (authorization != null) request.header("Authorization", authorization)
        val response = retrying.send(request.build())
        return Reply(response.statusCode(), response.body())
    }

    override fun close() {
        http.close()
        server.close()
    }

    companion object {
        const val TOKEN_PATH = "/personalapitoken-service/personal-api/personal-api-key/token"
    }
}

/** Every date endpoint of the client, for one inclusive range (or one day). */
internal data class Endpoint(val name: String, val specPath: String, val path: String)

internal fun endpointsFor(from: LocalDate, to: LocalDate): List<Endpoint> = listOf(
    Endpoint("daily summaries", "/usersummary-service/v2/dailysummaries", "/usersummary-service/v2/dailysummaries?startDate=$from&endDate=$to"),
    Endpoint("sleep", "/sleep-service/sleep/dailySleepSummariesByDate", "/sleep-service/sleep/dailySleepSummariesByDate?startDate=$from&endDate=$to"),
    Endpoint("hrv", "/hrv-service/hrv/daily/{fromDate}/{toDate}", "/hrv-service/hrv/daily/$from/$to"),
    Endpoint("body battery", "/wellness-service/wellness/bodyBattery/reports/daily", "/wellness-service/wellness/bodyBattery/reports/daily?startDate=$from&endDate=$to"),
    Endpoint("stress", "/usersummary-service/stats/stress/daily/{startDate}/{endDate}", "/usersummary-service/stats/stress/daily/$from/$to"),
    Endpoint("vo2max", "/metrics-service/metrics/maxmet/daily/{startDate}/{endDate}", "/metrics-service/metrics/maxmet/daily/$from/$to"),
    Endpoint("activities", "/activitylist-service/activities/search/activities", "/activitylist-service/activities/search/activities?startDate=$from&endDate=$to&start=0&limit=100"),
    Endpoint("weight", "/weight-service/weight/range/{startDate}/{endDate}", "/weight-service/weight/range/$from/$to?includeAll=true"),
)

/** The endpoints that answer one date: an empty body when Garmin has nothing for it. */
internal fun perDayEndpointsFor(date: LocalDate): List<Endpoint> = listOf(
    Endpoint("daily heart rate", "/wellness-service/wellness/dailyHeartRate", "/wellness-service/wellness/dailyHeartRate?date=$date"),
    Endpoint("fitness age", "/fitnessage-service/fitnessage/v2/{calendarDate}", "/fitnessage-service/fitnessage/v2/$date"),
    Endpoint("food log", "/nutrition-service/food/logs/{date}", "/nutrition-service/food/logs/$date?includeGoals=false&includeMedia=false"),
)

internal val HEART_RATE_ZONES = Endpoint("heart rate zones", "/biometric-service/heartRateZones/v2", "/biometric-service/heartRateZones/v2")

internal val WEIGHT_GOAL = Endpoint(
    "weight goal",
    "/goal-service/goal/user/effective/weightgoal/{startDate}/{endDate}",
    "/goal-service/goal/user/effective/weightgoal/$TODAY/${TODAY.plusDays(365)}",
)
