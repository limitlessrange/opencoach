package dev.opencoach.mobile

import dev.opencoach.mobile.api.OpenCoachApi
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope

/**
 * A fake of the notification endpoints of ADR 0031 section 6 (and the workout feel), with the fixtures' answers. [log] holds every request
 * as `METHOD path body`. Set the `*Status` fields to make a call fail; `PUT settings` answers with what it received, as the server's
 * effective settings would.
 */
class FakeNotifyServer {
    val log = ConcurrentLog<String>()
    var settings: String = Fixtures.notifySettings
    var devices: String = Fixtures.notifyDevices
    var workout: String = Fixtures.workoutDetailFeel
    /** `GET /api/coach/note` (ADR 0027 N8). */
    var coachNote = """{"status":"NONE"}"""
    var putStatus = 200
    /** What PUT answers when it is not the echo (the server's effective settings may differ from what was sent). */
    var putAnswer: String? = null
    var pauseStatus = 200
    /** `PUT /api/notifications/day-check` (ADR 0035 section 11.12): the 200 is the settings with the switch on. */
    var dayCheckAnswer: String = Fixtures.adr35NotificationsDayCheckOn
    var dayCheckStatus = 200
    /** `GET /api/energy/day`: the Energie card's day, for the tests where its question and the settings meet. */
    var energyDay: String = Fixtures.adr35BatteryAskNew
    var pauseAnswer: String? = null
    var patchStatus = 200
    var deleteStatus = 204
    var testStatus = 200
    /** The problem `code` of a failed test call (a demo server's 403 is `DEMO_READ_ONLY`). */
    var testCode = "BOOM"
    var testAnswer = """{"ok":true,"status":201,"reason":null}"""
    var feelStatus = 200
    /** The problem `code` of a failed feel call (the server's 409 is `FEEL_CLOSED`). */
    var feelCode = "BOOM"
    var feelDeleteStatus = 204
    var network = false

    /** ADR 0050 P6: the relay answer (`{"relay":null}` = this server cannot), and its status (404 = an older server). */
    var appPush = """{"relay":"https://push.opencoach.nl"}"""
    var appPushStatus = 200
    /** `POST /devices` (ADR 0050 P2): the status, the problem `code` of a failure and the row it made (also added to the list the next `GET` answers). */
    var subscribeStatus = 201
    var subscribeCode = "BOOM"
    var subscribeId = "13"
    /** `Authorization` header of every request, in the order of [log]. */
    val auth = ConcurrentLog<String?>()
    private class Hold(val path: String, val method: String?, val gate: kotlinx.coroutines.CompletableDeferred<Unit> = kotlinx.coroutines.CompletableDeferred())
    /** The requests that hang until [release] (the late answers); several paths can hang at once. */
    private val holds = mutableListOf<Hold>()

    /**
     * The server's own rule for `types.dayCheck` (ADR 0035 section 11.7), on once [trackDayCheck] ran: `PUT /settings` without the key keeps the stored value, with it stores it
     * (a `false` on a never chosen NULL stays NULL, which reads as off), `PUT /day-check` stores at the request and answers with the settings as they were then. A PUT answer
     * is the stored settings with the body over them, never an echo of the body.
     */
    var dayCheck: Boolean? = null
    private var tracksDayCheck = false

    fun trackDayCheck() {
        tracksDayCheck = true
        dayCheck = (parse(settings)["types"] as? kotlinx.serialization.json.JsonObject)?.get("dayCheck")?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content?.toBooleanStrictOrNull() }
    }

    private fun parse(s: String) = kotlinx.serialization.json.Json.parseToJsonElement(s) as kotlinx.serialization.json.JsonObject

    /** The stored settings with the server's `dayCheck` in them (as GET and every answer show it). */
    private fun stored(): String {
        if (!tracksDayCheck) return settings
        val all = parse(settings)
        val types = (all["types"] as? kotlinx.serialization.json.JsonObject) ?: return settings
        val now = kotlinx.serialization.json.JsonObject(types + ("dayCheck" to kotlinx.serialization.json.JsonPrimitive(dayCheck ?: false)))
        return kotlinx.serialization.json.JsonObject(all + ("types" to now)).toString()
    }

    /** `PUT /settings` with the server's rule: the stored settings, the body over them, the switch only when the body has it. */
    private fun putSettings(body: String): String {
        if (!tracksDayCheck) return putAnswer ?: body
        val sent = parse(body)
        val sentTypes = sent["types"] as? kotlinx.serialization.json.JsonObject
        sentTypes?.get("dayCheck")?.let { v -> (v as? kotlinx.serialization.json.JsonPrimitive)?.content?.toBooleanStrictOrNull()?.let { if (it || dayCheck != null) dayCheck = it } }
        val old = parse(stored())
        val oldTypes = old["types"] as? kotlinx.serialization.json.JsonObject ?: kotlinx.serialization.json.JsonObject(emptyMap())
        val types = kotlinx.serialization.json.JsonObject(oldTypes + (sentTypes?.filterKeys { it != "dayCheck" } ?: emptyMap()))
        val merged = kotlinx.serialization.json.JsonObject(old + sent.filterKeys { it != "types" && it != "dayCheckAt" && it != "reachesDevice" } + ("types" to types))
        settings = merged.toString()
        return stored()
    }

    /** The row `POST /devices` made is added to the list the next `GET` answers (the real server's list has it); false = the list the page already holds is old. */
    var listsNewRow = true

    /** `GET /devices` answers this many times, then fails with a 500 (the read after an attempt that cannot be made). */
    var deviceReadsBeforeFailing = Int.MAX_VALUE
    private var deviceReads = 0

    fun hold(path: String, method: String? = null) {
        holds += Hold(path, method)
    }

    /** Lets every held request go on; with [path] only that path's. */
    fun release(path: String? = null) {
        holds.filter { path == null || it.path == path }.forEach { it.gate.complete(Unit) }
        holds.removeAll { path == null || it.path == path }
    }

    /** The requests of [method] to [path] (the path may be a prefix), as `METHOD path body`. */
    fun writes(method: String, path: String): List<String> = log.filter { it.startsWith("$method $path") }

    /** [token] is what the client sends as its login (null = none): a one-off client of a way out carries the OLD login (ADR 0050 A4). */
    fun api(scope: TestScope, token: String? = null, onUnauthenticated: () -> Unit = {}): OpenCoachApi = OpenCoachApi(
        "http://stub",
        tokens = token?.let { t -> dev.opencoach.mobile.auth.InMemoryTokenStore().also { s -> s.useServer("http://stub"); s.set(t) } },
        onUnauthenticated = onUnauthenticated,
        client =
        HttpClient(MockEngine(MockEngineConfig().apply {
            dispatcher = StandardTestDispatcher(scope.testScheduler)
            addHandler { req ->
                val path = req.url.encodedPath
                val body = (req.body as? TextContent)?.text.orEmpty()
                log += "${req.method.value} $path $body".trimEnd()
                auth += req.headers[HttpHeaders.Authorization]
                if (network) error("offline")
                // the server stores at the request, before an answer that is held can land (ADR 0035 section 11.7)
                val dayCheckBody = if (path == "/api/notifications/day-check" && tracksDayCheck && dayCheckStatus == 200) {
                    dayCheck = body.contains("true")
                    stored()
                } else null
                // a PUT of the settings is stored at the request too; its answer is made then
                val putBody = if (path == "/api/notifications/settings" && req.method == HttpMethod.Put && putStatus == 200 && tracksDayCheck) putSettings(body) else null
                // a pause answers with the settings as they were at its request, however long it hangs after that (#359)
                val pauseBody = if (path == "/api/notifications/pause") pauseAnswer ?: stored() else null
                holds.firstOrNull { it.path == path && (it.method == null || it.method == req.method.value) }?.gate?.await()
                val json = headersOf(HttpHeaders.ContentType, "application/json")
                val code = if (path.endsWith("/feel")) feelCode else if (path.endsWith("/test")) testCode else "BOOM"
                fun fail(status: Int) = respond("""{"code":"$code"}""", HttpStatusCode.fromValue(status), json)
                when {
                    path == "/api/notifications/settings" && req.method == HttpMethod.Get -> respond(stored(), HttpStatusCode.OK, json)
                    path == "/api/notifications/settings" && req.method == HttpMethod.Put ->
                        if (putStatus != 200) fail(putStatus) else respond(putAnswer ?: putBody ?: body, HttpStatusCode.OK, json)
                    path == "/api/energy/day" -> respond(energyDay, HttpStatusCode.OK, json)
                    path == "/api/notifications/day-check" ->
                        if (dayCheckStatus != 200) fail(dayCheckStatus) else respond(dayCheckBody ?: dayCheckAnswer, HttpStatusCode.OK, json)
                    path == "/api/notifications/pause" ->
                        if (pauseStatus != 200) fail(pauseStatus) else respond(pauseBody ?: stored(), HttpStatusCode.OK, json)
                    path == "/api/notifications/app-push" ->
                        if (appPushStatus != 200) respond("""{"code":"NOT_FOUND"}""", HttpStatusCode.fromValue(appPushStatus), json) else respond(appPush, HttpStatusCode.OK, json)
                    path == "/api/notifications/devices" && req.method == HttpMethod.Post -> {
                        if (subscribeStatus != 201) {
                            respond("""{"code":"$subscribeCode"}""", HttpStatusCode.fromValue(subscribeStatus), json)
                        } else {
                            val row = """{"id":"$subscribeId","label":"iPhone · app","enabled":true,"createdAt":"2026-12-23T10:00:00Z","lastSuccessAt":null,"lastFailureAt":null}"""
                            if (listsNewRow) devices = devices.trimEnd().dropLast(1) + "," + row + "]"
                            respond(row, HttpStatusCode.Created, json)
                        }
                    }
                    path == "/api/notifications/devices" ->
                        if (deviceReads++ >= deviceReadsBeforeFailing) fail(500) else respond(devices, HttpStatusCode.OK, json)
                    path.startsWith("/api/notifications/devices/") && path.endsWith("/test") ->
                        if (testStatus != 200) fail(testStatus) else respond(testAnswer, HttpStatusCode.OK, json)
                    path.startsWith("/api/notifications/devices/") && req.method == HttpMethod.Patch ->
                        if (patchStatus != 200) fail(patchStatus) else respond("{}", HttpStatusCode.OK, json)
                    path.startsWith("/api/notifications/devices/") && req.method == HttpMethod.Delete ->
                        if (deleteStatus != 204) fail(deleteStatus) else {
                            // The row is gone from the list the next GET answers, as on the real server.
                            val gone = path.substringAfterLast('/')
                            devices = kotlinx.serialization.json.JsonArray(
                                kotlinx.serialization.json.Json.parseToJsonElement(devices).let { it as kotlinx.serialization.json.JsonArray }
                                    .filter { (it as kotlinx.serialization.json.JsonObject)["id"]?.let { id -> (id as kotlinx.serialization.json.JsonPrimitive).content } != gone },
                            ).toString()
                            respond("", HttpStatusCode.NoContent)
                        }
                    path.endsWith("/feel") && req.method == HttpMethod.Put ->
                        if (feelStatus != 200) fail(feelStatus)
                        else respond(body.dropLast(1) + ""","updatedAt":"2026-11-23T09:00:00Z"}""", HttpStatusCode.OK, json)
                    path.endsWith("/feel") && req.method == HttpMethod.Delete ->
                        if (feelDeleteStatus != 204) fail(feelDeleteStatus) else respond("", HttpStatusCode.NoContent)
                    path == "/api/coach/note" -> respond(coachNote, HttpStatusCode.OK, json)
                    path.startsWith("/api/workouts/") -> respond(workout, HttpStatusCode.OK, json)
                    else -> fail(404)
                }
            }
        })),
    )
}
