package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.CoachProfile
import dev.opencoach.mobile.api.FallbackReason
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.MealieSync
import dev.opencoach.mobile.api.PlanInfo
import dev.opencoach.mobile.api.PlanSource
import dev.opencoach.mobile.api.PlanStatus
import dev.opencoach.mobile.api.WeekResponse
import dev.opencoach.mobile.api.WeekView
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeoutCapability
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope

/** One request the fake server saw: `GET /api/week`, with its query and (for writes) its JSON body. */
data class Seen(val method: String, val path: String, val query: String, val body: String?, val requestTimeoutMs: Long? = null, val socketTimeoutMs: Long? = null, /** The `Origin` header the request carried (ADR 0002 section 6: a write without it is refused). */ val origin: String? = null) {
    override fun toString() = "$method $path"
}

/** An answer of the fake server. */
data class Answer(val status: Int = 200, val body: String = "{}")

/**
 * A fake backend for the week and coach stores: [handler] answers by method and path; every request is recorded in
 * [seen]. Time is the test scheduler's, so `delay` in a store is virtual.
 */
class PlanServer(var handler: (method: String, path: String, query: String, body: String?) -> Answer) {
    val seen = mutableListOf<Seen>()

    /** Virtual milliseconds a request to a path waits before it is answered (an answer that arrives late). */
    var latency: (path: String) -> Long = { 0L }

    fun count(prefix: String) = seen.count { it.toString().startsWith(prefix) }

    fun api(scope: TestScope): OpenCoachApi = OpenCoachApi("http://stub", HttpClient(MockEngine(MockEngineConfig().apply {
        dispatcher = StandardTestDispatcher(scope.testScheduler)
        addHandler { req ->
            val body = (req.body as? TextContent)?.text
            seen += Seen(req.method.value, req.url.encodedPath, req.url.encodedQuery, body, req.getCapabilityOrNull(HttpTimeoutCapability)?.requestTimeoutMillis, req.getCapabilityOrNull(HttpTimeoutCapability)?.socketTimeoutMillis, req.headers[HttpHeaders.Origin])
            val a = handler(req.method.value, req.url.encodedPath, req.url.encodedQuery, body)
            latency(req.url.encodedPath).takeIf { it > 0 }?.let { kotlinx.coroutines.delay(it) }
            val json = headersOf(HttpHeaders.ContentType, "application/json")
            if (a.status == 204 || a.status == 202 && a.body.isEmpty()) respond("", HttpStatusCode.fromValue(a.status))
            else respond(a.body, HttpStatusCode.fromValue(a.status), json)
        }
    })))
}

fun week(json: String = Fixtures.planWeekAccepted): WeekResponse = ApiJson.decodeFromString(WeekResponse.serializer(), json)

fun WeekResponse.encode(): String = ApiJson.encodeToString(WeekResponse.serializer(), this)

fun profile(json: String = Fixtures.planProfile): CoachProfile = ApiJson.decodeFromString(CoachProfile.serializer(), json)

fun CoachProfile.encode(): String = ApiJson.encodeToString(CoachProfile.serializer(), this)

fun problem(code: String) = """{"code":"$code"}"""

/** No plan for the week: the days stay (busy, check-in), the plan cells do not. */
fun WeekResponse.none() = copy(view = WeekView.NONE, accepted = null, draft = null, proposals = emptyList(), acceptedToday = emptyList(), days = days.map { it.copy(workouts = emptyList(), meals = emptyList()) })

fun WeekResponse.draft(status: PlanStatus, source: PlanSource = PlanSource.MODEL, reason: FallbackReason? = null, mealie: MealieSync = MealieSync.NONE) =
    copy(view = WeekView.DRAFT, draft = PlanInfo(12, status, source, "Een eigen focus van de server.", "2026-11-29T17:00:02Z", mealie, reason), proposals = emptyList())

fun WeekResponse.accepted(mealie: MealieSync) = copy(accepted = accepted?.copy(mealieSync = mealie))
