package dev.opencoach.mobile

import dev.opencoach.mobile.api.APP_ORIGIN
import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.EnergyDay
import dev.opencoach.mobile.api.NotificationSettings
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0035 section 11.7 as the app reads and sends it: the day's `askReminderAt`, the settings' `types.dayCheck`, `dayCheckAt` and `reachesDevice`,
 * and `PUT /api/notifications/day-check`. An older server that sends none of it reads as before.
 */
class DayCheckApiTest {
    private val requests = ConcurrentLog<HttpRequestData>()

    private fun api(status: HttpStatusCode = HttpStatusCode.OK, body: String = "{}") =
        dev.opencoach.mobile.api.OpenCoachApi("http://stub", HttpClient(MockEngine { req ->
            requests += req
            respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
        }))

    private fun HttpRequestData.text() = (body as? TextContent)?.text.orEmpty()

    @Test
    fun `the three days that ask decode to nine statements out of ten with the reminder time`() {
        for (json in listOf(Fixtures.adr35BatteryAskNew, Fixtures.adr35BatteryAskPartial, Fixtures.adr35BatteryAskComplete)) {
            val d = ApiJson.decodeFromString(EnergyDay.serializer(), json)
            val b = d.batteries
            assertEquals("20:00", d.askReminderAt)
            assertEquals(9, b?.items?.size)
            assertEquals(10, b?.total, "the server's total counts the nine plus the limit question")
        }
        assertEquals(0, ApiJson.decodeFromString(EnergyDay.serializer(), Fixtures.adr35BatteryAskNew).batteries?.answered)
        assertTrue(ApiJson.decodeFromString(EnergyDay.serializer(), Fixtures.adr35BatteryAskComplete).batteries?.complete == true)
    }

    @Test
    fun `a day of a server that sends no reminder field has none`() {
        assertNull(ApiJson.decodeFromString(EnergyDay.serializer(), Fixtures.adr35BatteryDayNew).askReminderAt)
    }

    @Test
    fun `the day-check settings fixtures decode with the switch the time and the device`() {
        val on = ApiJson.decodeFromString(NotificationSettings.serializer(), Fixtures.adr35NotificationsDayCheckOn)
        assertEquals(true, on.types.dayCheck)
        assertEquals("20:00", on.dayCheckAt)
        assertEquals(true, on.reachesDevice)
        val none = ApiJson.decodeFromString(NotificationSettings.serializer(), Fixtures.adr35NotificationsDayCheckOnNoDevice)
        assertEquals(false, none.reachesDevice)
    }

    @Test
    fun `settings of an older server read as none and a save to it carries no dayCheck`() = runTest {
        val old = ApiJson.decodeFromString(NotificationSettings.serializer(), Fixtures.notifySettings)
        assertNull(old.types.dayCheck)
        assertNull(old.dayCheckAt)
        assertNull(old.reachesDevice)
        api(body = Fixtures.notifySettings).putNotificationSettings(old)
        val body = requests.single().text()
        assertFalse(body.contains("dayCheck"), body)
        assertFalse(body.contains("reachesDevice"), body)
        val types = ApiJson.parseToJsonElement(body).jsonObject["types"]?.jsonObject
        assertEquals(setOf("workout", "weighIn", "bodyCheck", "garmin", "week", "energyLow"), types?.keys)
    }

    @Test
    fun `a save carries dayCheck as read and never the time or the device`() = runTest {
        for (value in listOf(true, false)) {
            val s = ApiJson.decodeFromString(NotificationSettings.serializer(), Fixtures.adr35NotificationsDayCheckOn)
            api(body = Fixtures.adr35NotificationsDayCheckOn).putNotificationSettings(s.copy(types = s.types.copy(dayCheck = value)))
        }
        val bodies = requests.toList().map { it.text() }
        assertTrue(bodies[0].contains("\"dayCheck\":true"), bodies[0])
        assertTrue(bodies[1].contains("\"dayCheck\":false"), bodies[1])
        bodies.forEach {
            assertFalse(it.contains("dayCheckAt"), it)
            assertFalse(it.contains("reachesDevice"), it)
            assertFalse(it.contains("\"hidden\""), it)
        }
    }

    @Test
    fun `the answer to the question is a PUT with the Origin and its body is the switch`() = runTest {
        val s = api(body = Fixtures.adr35NotificationsDayCheckOn).putDayCheck(true)
        val r = requests.single()
        assertEquals(HttpMethod.Put, r.method)
        assertEquals("http://stub/api/notifications/day-check", r.url.toString())
        assertEquals(APP_ORIGIN, r.headers[HttpHeaders.Origin])
        assertEquals("""{"on":true}""", r.text())
        assertEquals("20:00", s.dayCheckAt)
        api(body = Fixtures.adr35NotificationsDayCheckOn).putDayCheck(false)
        assertEquals("""{"on":false}""", requests.toList().last().text())
    }

    @Test
    fun `a failed answer to the question throws`() = runTest {
        assertFailsWith<ApiException> { api(status = HttpStatusCode.InternalServerError).putDayCheck(true) }
    }

    @Test
    fun `the answer to the question gives up after 15 seconds with both timeouts and an engine that runs out of time is an api error`() = runTest {
        var seen: Pair<Long?, Long?>? = null
        val http = HttpClient(MockEngine { req ->
            val cap = req.getCapabilityOrNull(io.ktor.client.plugins.HttpTimeoutCapability)
            seen = cap?.requestTimeoutMillis to cap?.socketTimeoutMillis
            respond(Fixtures.adr35NotificationsDayCheckOn, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        })
        dev.opencoach.mobile.api.OpenCoachApi("http://stub", http).putDayCheck(true)
        assertEquals(15_000L, dev.opencoach.mobile.api.DAY_CHECK_TIMEOUT_MS)
        assertEquals(15_000L to 15_000L, seen, "the request limit and the socket limit: the Darwin engine maps only the socket one")
        val never = HttpClient(MockEngine { req -> throw io.ktor.client.plugins.HttpRequestTimeoutException(req.url.toString(), 15_000L) })
        assertFailsWith<ApiException> { dev.opencoach.mobile.api.OpenCoachApi("http://stub", never).putDayCheck(true) }
    }
}
