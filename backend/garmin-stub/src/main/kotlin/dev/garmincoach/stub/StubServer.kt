package dev.garmincoach.stub

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import dev.garmincoach.garmin.model.ApiDocumentListUserDailySummaryV2DTO
import dev.garmincoach.garmin.model.HrvDailySummaryDTO
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeParseException
import java.util.Base64
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * The synthetic Garmin Personal API (ADR 0006): exactly the endpoints `GarminPersonalApiClient` and
 * `BearerTokenProvider` call, with the same methods, paths, query names and Accept handling.
 *
 * [bindAddress] is explicit on purpose: outside a container the stub binds the loopback literal `127.0.0.1`, so another
 * process cannot take over its port (retro 005). Only the container sets `0.0.0.0`, and compose publishes it on loopback.
 * Port 0 picks a free port; read it back from [port].
 */
class StubServer(
    private val seed: Long,
    private val zone: ZoneId,
    private val clock: Clock,
    bindAddress: String,
    port: Int,
    scenario: StubScenario = StubScenario.DEFAULT,
) : AutoCloseable {
    /** Read per request, so a test can switch the whole stub between scenarios (ADR 0014 section 7). */
    @Volatile
    var scenario: StubScenario = scenario

    private val server: HttpServer = HttpServer.create(InetSocketAddress(bindAddress, port), 0)
    private val executor: ExecutorService = Executors.newFixedThreadPool(WORKER_THREADS)
    private val integrations = Integrations(zone)

    val port: Int get() = server.address.port

    init {
        server.createContext("/") { exchange -> exchange.use { handle(it) } }
        server.executor = executor
    }

    fun start(): StubServer = apply { server.start() }

    override fun close() {
        server.stop(0)
        executor.shutdownNow()
    }

    private class Route(val method: String, val path: Regex, val accepts: List<String>, val handler: (Request) -> Reply)

    /** [params] are the capture groups of the route's path pattern, in order. */
    private class Request(
        val params: List<String>,
        val query: Map<String, String>,
        val authorization: String?,
        val now: Instant,
        val wellness: Wellness,
        val days: Days,
        val weights: Weights,
        val foods: Foods,
    )

    private class Reply(val status: Int, val contentType: String, val body: ByteArray)

    private class HttpError(val status: Int, message: String) : RuntimeException(message)

    private fun json(body: Any) = Reply(200, JSON, Json.bytes(body))

    /** Garmin answers "nothing for that date" with an empty 200 body; the client reads it as no record. */
    private fun empty() = Reply(200, JSON, ByteArray(0))

    private fun noContent() = Reply(204, JSON, ByteArray(0))

    private val routes = listOf(
        Route("POST", Regex(TOKEN_PATH), listOf("*/*", "text/plain", JSON)) { r -> token(r) },
        Route("GET", Regex("/usersummary-service/v2/dailysummaries"), listOf(JSON)) { r ->
            val items = datesOf(r.query["startDate"], r.query["endDate"], MAX_YEAR_DAYS, r.days).mapNotNull(r.days::day).map(r.wellness::dailySummary)
            json(ApiDocumentListUserDailySummaryV2DTO(data = items))
        },
        Route("GET", Regex("/sleep-service/sleep/dailySleepSummariesByDate"), listOf(JSON)) { r ->
            json(datesOf(r.query["startDate"], r.query["endDate"], MAX_MONTH_DAYS, r.days).filterNot { nightPending(it, r.days.today) }.mapNotNull(r.days::day).map(r.wellness::sleep))
        },
        Route("GET", Regex("/hrv-service/hrv/daily/([^/]+)/([^/]+)"), listOf(JSON)) { r ->
            val items = datesOf(r.params[0], r.params[1], MAX_YEAR_DAYS, r.days).filterNot { nightPending(it, r.days.today) }.mapNotNull(r.days::day).map(r.wellness::hrv)
            // The spec documents 204 for "no HRV data in the range"; the client reads an empty 2xx body as an empty list.
            if (items.isEmpty()) noContent() else json(HrvDailySummaryDTO(hrvSummaries = items, userProfilePk = 1L))
        },
        Route("GET", Regex("/wellness-service/wellness/bodyBattery/reports/daily"), listOf(JSON)) { r ->
            // `chunks` (spec: "number of time intervals each day is divided into"): absent keeps the 7-point output.
            val chunks = r.query["chunks"]?.let { it.toIntOrNull()?.takeIf { n -> n in 1..MAX_CHUNKS } ?: throw HttpError(400, "Invalid chunks") } ?: 0
            json(datesOf(r.query["startDate"], r.query["endDate"], MAX_MONTH_DAYS, r.days).mapNotNull(r.days::day).mapNotNull { r.wellness.bodyBattery(it, chunks) })
        },
        Route("GET", Regex("/usersummary-service/stats/stress/daily/([^/]+)/([^/]+)"), listOf(JSON)) { r ->
            json(datesOf(r.params[0], r.params[1], MAX_STRESS_DAYS, r.days).mapNotNull(r.days::day).map(r.wellness::stress))
        },
        Route("GET", Regex("/metrics-service/metrics/maxmet/daily/([^/]+)/([^/]+)"), listOf(JSON)) { r ->
            json(datesOf(r.params[0], r.params[1], MAX_YEAR_DAYS, r.days).mapNotNull(r.days::day).mapNotNull(r.wellness::vo2Max))
        },
        Route("GET", Regex("/wellness-service/wellness/dailyHeartRate"), listOf(JSON)) { r ->
            val date = parseDate(r.query["date"])
            r.days.day(date)?.let { json(r.wellness.dailyHeartRate(it)) } ?: empty()
        },
        Route("GET", Regex("/fitnessage-service/fitnessage/v2/([^/]+)"), listOf(JSON)) { r ->
            // D4: one object, not an array.
            r.days.day(parseDate(r.params[0]))?.let { json(r.wellness.fitnessAge(it)) } ?: empty()
        },
        Route("GET", Regex("/weight-service/weight/range/([^/]+)/([^/]+)"), listOf(JSON)) { r ->
            if (r.query["includeAll"] != "true") throw HttpError(400, "includeAll=true is the only form the client uses")
            json(r.weights.range(datesOf(r.params[0], r.params[1], MAX_YEAR_DAYS, r.days)))
        },
        Route("GET", Regex("/goal-service/goal/user/effective/weightgoal/([^/]+)/([^/]+)"), listOf(JSON)) { r ->
            parseDate(r.params[0])
            parseDate(r.params[1])
            json(r.weights.goals())
        },
        Route("GET", Regex("/nutrition-service/food/logs/([^/]+)"), listOf(JSON)) { r ->
            // ADR 0022: a day Garmin has no data for is an empty body; a day without food is a log without meals.
            r.foods.foodLog(parseDate(r.params[0]))?.let { json(it) } ?: empty()
        },
        Route("GET", Regex("/biometric-service/heartRateZones/v2"), listOf(JSON)) { r -> json(r.wellness.heartRateZones()) },
        Route("GET", Regex("/activitylist-service/activities/search/activities"), listOf(JSON)) { r -> searchActivities(r) },
        Route("GET", Regex("/activity-service/activity/([^/]+)"), listOf(JSON)) { r ->
            json(r.wellness.activityDetail(activityOf(r.params[0], r)))
        },
        Route("GET", Regex("/download-service/files/activity/([^/]+)"), listOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) { r ->
            val activity = activityOf(r.params[0], r)
            Reply(200, ZIP, FitFiles.downloadOf(activity, r.days.strengthSession(activity)))
        },
    )

    private fun handle(exchange: HttpExchange) {
        val reply = try {
            integrationReply(exchange) ?: dispatch(exchange)
        } catch (e: HttpError) {
            message(e.status, e.message.orEmpty())
        } catch (e: Exception) {
            // A bug in the stub must not drop the connection (the client would read it as a network failure): answer 500
            // with a generic message, no stack trace, and keep the details in the log.
            LOG.log(System.Logger.Level.ERROR, "Unhandled error for ${exchange.requestMethod} ${exchange.requestURI.rawPath}", e)
            message(500, "stub error")
        }
        exchange.responseHeaders.add("Content-Type", reply.contentType)
        exchange.sendResponseHeaders(reply.status, if (reply.body.isEmpty()) -1 else reply.body.size.toLong())
        if (reply.body.isNotEmpty()) exchange.responseBody.use { it.write(reply.body) }
    }

    /**
     * `/mealie/...`, `/calendar/{name}.ics` (ADR 0021 section 12) and `/off/...`, `/off-search/...` (ADR 0022 section 9) are not
     * Garmin routes: no token, no Accept check.
     */
    private fun integrationReply(exchange: HttpExchange): Reply? {
        val body = exchange.requestBody.use { it.readNBytes(MAX_REQUEST_BODY) }
        val query = queryOf(exchange.requestURI.rawQuery)
        val reply = integrations.handle(
            exchange.requestMethod, exchange.requestURI.rawPath, query,
            exchange.requestHeaders.getFirst("Authorization"), body, clock.instant(),
        ) ?: OpenFoodFacts.handle(exchange.requestMethod, exchange.requestURI.rawPath, query) ?: return null
        return Reply(reply.status, reply.contentType, reply.body)
    }

    private fun dispatch(exchange: HttpExchange): Reply {
        val path = exchange.requestURI.rawPath
        val matching = routes.filter { it.path.matches(path) }
        if (matching.isEmpty()) throw HttpError(404, "Not found")
        val route = matching.firstOrNull { it.method == exchange.requestMethod }
            ?: throw HttpError(405, "Method not allowed")
        val now = clock.instant()
        if (route.method == "GET") requireBearer(exchange, now)
        if (!acceptable(exchange.requestHeaders.getFirst("Accept"), route.accepts)) throw HttpError(406, "Not acceptable")
        val days = Days(seed, zone, now.atZone(zone).toLocalDate(), scenario)
        val params = route.path.matchEntire(path)?.groupValues.orEmpty().drop(1)
        val request = Request(params, queryOf(exchange.requestURI.rawQuery), exchange.requestHeaders.getFirst("Authorization"), now, Wellness(days, zone, now), days, Weights(seed, zone, days.today, now), Foods(seed, zone, days, now))
        return route.handler(request)
    }

    /** ADR 0014 T2: in `night-pending` today's night (sleep and HRV) has not reached Garmin yet. */
    private fun nightPending(date: LocalDate, today: LocalDate): Boolean =
        scenario == StubScenario.NIGHT_PENDING && date == today

    /** Any `ApiKey <non-empty>` is accepted; the answer is an unsigned JWT that expires in 24 hours. */
    private fun token(r: Request): Reply {
        val key = r.authorization.orEmpty().takeIf { it.startsWith("ApiKey ") }?.removePrefix("ApiKey ")?.trim()
        if (key.isNullOrEmpty()) throw HttpError(401, "Unauthorized")
        return Reply(200, "text/plain", Jwt.issue(r.now).toByteArray())
    }

    private fun message(status: Int, text: String) = Reply(status, JSON, Json.bytes(mapOf("message" to text)))

    private fun requireBearer(exchange: HttpExchange, now: Instant) {
        val header = exchange.requestHeaders.getFirst("Authorization").orEmpty()
        val jwt = header.removePrefix("Bearer ").takeIf { header.startsWith("Bearer ") }?.trim()
        if (jwt.isNullOrEmpty() || !Jwt.valid(jwt, now)) throw HttpError(401, "Unauthorized")
    }

    private fun acceptable(accept: String?, supported: List<String>): Boolean {
        if (accept.isNullOrBlank()) return true
        return accept.split(',').map { it.substringBefore(';').trim().lowercase() }.any { wanted ->
            wanted == "*/*" || wanted in supported || (wanted.endsWith("/*") && supported.any { it.startsWith(wanted.dropLast(1)) })
        }
    }

    private fun queryOf(raw: String?): Map<String, String> =
        raw.orEmpty().split('&').filter { it.isNotEmpty() }.associate {
            URLDecoder.decode(it.substringBefore('='), Charsets.UTF_8) to URLDecoder.decode(it.substringAfter('=', ""), Charsets.UTF_8)
        }

    private fun parseDate(value: String?): LocalDate = try {
        LocalDate.parse(value ?: throw HttpError(400, "Missing date"))
    } catch (_: DateTimeParseException) {
        throw HttpError(400, "Invalid date")
    }

    /** The calendar days of an inclusive range; the range limits are the ones the spec documents per endpoint. */
    private fun datesOf(start: String?, end: String?, maxDays: Long, days: Days): List<LocalDate> {
        val from = parseDate(start)
        val to = parseDate(end)
        if (to.isBefore(from)) throw HttpError(400, "endDate is before startDate")
        if (to.toEpochDay() - from.toEpochDay() + 1 > maxDays) throw HttpError(400, "Range exceeds $maxDays days")
        // Nothing exists after today, so a range into the future is cut there (Garmin has no data for it either).
        return generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(to) && !it.isAfter(days.today) }.toList()
    }

    private fun searchActivities(r: Request): Reply {
        val from = parseDate(r.query["startDate"])
        val to = parseDate(r.query["endDate"])
        if (to.isBefore(from)) throw HttpError(400, "endDate is before startDate")
        val offset = intParam(r.query["start"], 0)
        val limit = intParam(r.query["limit"], DEFAULT_LIMIT)
        if (offset < 0 || limit < 1) throw HttpError(400, "Invalid paging")
        val ascending = r.query["sortOrder"].equals("asc", ignoreCase = true)
        val all = generateSequence(from) { it.plusDays(1) }
            .takeWhile { !it.isAfter(to) && !it.isAfter(r.days.today) }
            .mapNotNull(r.days::day)
            .flatMap { r.wellness.completedActivities(it) }
            .sortedBy { it.start }
            .toList()
            .let { if (ascending) it else it.reversed() }
        // Garmin may cap `limit`; so does the stub, and the client pages until an empty page.
        return json(all.drop(offset).take(limit.coerceAtMost(MAX_LIMIT)).map(r.wellness::activitySummary))
    }

    /** [name] absent gives [default]; a value that is not an Int (or is out of the Int range) is a 400, not a silent default. */
    private fun intParam(value: String?, default: Int): Int =
        if (value == null) default else value.toIntOrNull() ?: throw HttpError(400, "Invalid paging")

    private fun activityOf(idText: String, r: Request): ActivityPlan {
        val id = idText.toLongOrNull() ?: throw HttpError(400, "Invalid activity id")
        val (date, index) = ActivityPlan.decode(id) ?: throw HttpError(404, "Not found")
        val day = r.days.day(date) ?: throw HttpError(404, "Not found")
        return r.wellness.completedActivities(day).firstOrNull { it.id == id && it.id == ActivityPlan.idOf(date, index) }
            ?: throw HttpError(404, "Not found")
    }

    private companion object {
        val LOG: System.Logger = System.getLogger("dev.garmincoach.stub")
        const val TOKEN_PATH = "/personalapitoken-service/personal-api/personal-api-key/token"
        const val JSON = "application/json"
        const val ZIP = "application/x-zip-compressed"
        const val WORKER_THREADS = 4
        const val MAX_REQUEST_BODY = 64 * 1024
        const val MAX_YEAR_DAYS = 366L
        const val MAX_MONTH_DAYS = 31L
        const val MAX_CHUNKS = 288
        const val MAX_STRESS_DAYS = 28L
        const val DEFAULT_LIMIT = 99
        const val MAX_LIMIT = 100
    }
}

/** The unsigned JWTs the token endpoint hands out. */
internal object Jwt {
    val LIFETIME: Duration = Duration.ofHours(24)

    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private val expClaim = Regex("\"exp\":(\\d+)")

    fun issue(now: Instant): String {
        fun part(json: String) = encoder.encodeToString(json.toByteArray())
        val claims = """{"jti":"stub-${now.epochSecond}","iat":${now.epochSecond},"exp":${now.plus(LIFETIME).epochSecond}}"""
        return "${part("""{"alg":"none","typ":"JWT"}""")}.${part(claims)}."
    }

    fun valid(jwt: String, now: Instant): Boolean {
        val payload = jwt.split('.').getOrNull(1) ?: return false
        val claims = try {
            String(Base64.getUrlDecoder().decode(payload))
        } catch (_: IllegalArgumentException) {
            return false
        }
        val exp = expClaim.find(claims)?.groupValues?.get(1)?.toLongOrNull() ?: return false
        return exp > now.epochSecond
    }
}
