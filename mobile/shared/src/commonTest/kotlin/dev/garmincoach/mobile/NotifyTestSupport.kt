package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.GarminCoachApi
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
    var putStatus = 200
    /** What PUT answers when it is not the echo (the server's effective settings may differ from what was sent). */
    var putAnswer: String? = null
    var pauseStatus = 200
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

    /** The requests of [method] to [path] (the path may be a prefix), as `METHOD path body`. */
    fun writes(method: String, path: String): List<String> = log.filter { it.startsWith("$method $path") }

    fun api(scope: TestScope): GarminCoachApi = GarminCoachApi(
        "http://stub",
        HttpClient(MockEngine(MockEngineConfig().apply {
            dispatcher = StandardTestDispatcher(scope.testScheduler)
            addHandler { req ->
                val path = req.url.encodedPath
                val body = (req.body as? TextContent)?.text.orEmpty()
                log += "${req.method.value} $path $body".trimEnd()
                if (network) error("offline")
                val json = headersOf(HttpHeaders.ContentType, "application/json")
                val code = if (path.endsWith("/feel")) feelCode else if (path.endsWith("/test")) testCode else "BOOM"
                fun fail(status: Int) = respond("""{"code":"$code"}""", HttpStatusCode.fromValue(status), json)
                when {
                    path == "/api/notifications/settings" && req.method == HttpMethod.Get -> respond(settings, HttpStatusCode.OK, json)
                    path == "/api/notifications/settings" && req.method == HttpMethod.Put ->
                        if (putStatus != 200) fail(putStatus) else respond(putAnswer ?: body, HttpStatusCode.OK, json)
                    path == "/api/notifications/pause" ->
                        if (pauseStatus != 200) fail(pauseStatus) else respond(pauseAnswer ?: settings, HttpStatusCode.OK, json)
                    path == "/api/notifications/devices" -> respond(devices, HttpStatusCode.OK, json)
                    path.startsWith("/api/notifications/devices/") && path.endsWith("/test") ->
                        if (testStatus != 200) fail(testStatus) else respond(testAnswer, HttpStatusCode.OK, json)
                    path.startsWith("/api/notifications/devices/") && req.method == HttpMethod.Patch ->
                        if (patchStatus != 200) fail(patchStatus) else respond("{}", HttpStatusCode.OK, json)
                    path.startsWith("/api/notifications/devices/") && req.method == HttpMethod.Delete ->
                        if (deleteStatus != 204) fail(deleteStatus) else respond("", HttpStatusCode.NoContent)
                    path.endsWith("/feel") && req.method == HttpMethod.Put ->
                        if (feelStatus != 200) fail(feelStatus)
                        else respond(body.dropLast(1) + ""","updatedAt":"2026-11-23T09:00:00Z"}""", HttpStatusCode.OK, json)
                    path.endsWith("/feel") && req.method == HttpMethod.Delete ->
                        if (feelDeleteStatus != 204) fail(feelDeleteStatus) else respond("", HttpStatusCode.NoContent)
                    path.startsWith("/api/workouts/") -> respond(workout, HttpStatusCode.OK, json)
                    else -> fail(404)
                }
            }
        })),
    )
}
