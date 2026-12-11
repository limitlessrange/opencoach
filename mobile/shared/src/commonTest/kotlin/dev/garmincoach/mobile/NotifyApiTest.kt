package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.APP_ORIGIN
import dev.garmincoach.mobile.api.ApiException
import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.Feel
import dev.garmincoach.mobile.api.NotificationDevice
import dev.garmincoach.mobile.api.NotificationSettings
import dev.garmincoach.mobile.api.WeighCadence
import dev.garmincoach.mobile.api.WorkoutDetail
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
import kotlinx.serialization.builtins.ListSerializer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** ADR 0031 section 6 as the app calls it: the paths, the methods, the Origin on every write and the bodies. */
class NotifyApiTest {
    private val requests = ConcurrentLog<HttpRequestData>()

    private fun api(status: HttpStatusCode = HttpStatusCode.OK, body: String = "{}") =
        dev.garmincoach.mobile.api.GarminCoachApi("http://stub", HttpClient(MockEngine { req ->
            requests += req
            respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
        }))

    private fun HttpRequestData.text() = (body as? TextContent)?.text.orEmpty()

    @Test
    fun `the settings fixture decodes with every field`() {
        val s = ApiJson.decodeFromString(NotificationSettings.serializer(), Fixtures.notifySettings)
        assertEquals(true, s.enabled)
        assertEquals(WeighCadence.WEEKLY, s.weighCadence)
        assertEquals(emptyList(), s.weighDays, "no plan in the plain fixture")
        assertEquals("21:30", s.quietFrom)
        assertEquals("07:00", s.quietTo)
        assertEquals(2, s.dailyCap)
        assertEquals(false, s.types.week)
        assertNull(s.pausedUntil)
    }

    @Test
    fun `an unknown cadence decodes to UNKNOWN and never crashes`() {
        val s = ApiJson.decodeFromString(NotificationSettings.serializer(), Fixtures.notifySettings.replace("WEEKLY", "MONTHLY"))
        assertEquals(WeighCadence.UNKNOWN, s.weighCadence)
    }

    @Test
    fun `the devices fixture decodes and a numeric id becomes text`() {
        val list = ApiJson.decodeFromString(ListSerializer(NotificationDevice.serializer()), Fixtures.notifyDevices)
        assertEquals(listOf("11", "12"), list.map { it.id })
        assertEquals("iPhone · beginscherm", list[0].label)
        assertEquals("2026-12-02T12:10:00Z", list[1].lastFailureAt)
    }

    @Test
    fun `a device id that is already text stays text`() {
        val list = ApiJson.decodeFromString(ListSerializer(NotificationDevice.serializer()), """[{"id":"a-1","label":"x"}]""")
        assertEquals("a-1", list.single().id)
        assertEquals(true, list.single().enabled)
    }

    @Test
    fun `reading the settings is a GET without an Origin`() = runTest {
        api(body = Fixtures.notifySettings).notificationSettings()
        val r = requests.single()
        assertEquals(HttpMethod.Get, r.method)
        assertEquals("http://stub/api/notifications/settings", r.url.toString())
        assertNull(r.headers[HttpHeaders.Origin])
    }

    @Test
    fun `saving the settings is a PUT of the whole object with the app Origin`() = runTest {
        val s = ApiJson.decodeFromString(NotificationSettings.serializer(), Fixtures.notifySettings).copy(language = "en")
        api(body = Fixtures.notifySettings).putNotificationSettings(s)
        val r = requests.single()
        assertEquals(HttpMethod.Put, r.method)
        assertEquals(APP_ORIGIN, r.headers[HttpHeaders.Origin])
        val sent = r.text()
        assertEquals(true, sent.contains("\"types\":{\"workout\":true,\"weighIn\":true,\"bodyCheck\":true,\"garmin\":true,\"week\":false,\"energyLow\":true}"), sent)
        assertEquals(true, sent.contains("\"language\":\"en\""), sent)
    }

    @Test
    fun `saving the settings never sends pausedUntil even in a pause`() = runTest {
        val paused = ApiJson.decodeFromString(NotificationSettings.serializer(), Fixtures.notifySettings).copy(pausedUntil = "2026-12-09T06:00:00Z")
        api(body = Fixtures.notifySettings).putNotificationSettings(paused)
        val sent = requests.single().text()
        assertEquals(false, sent.contains("pausedUntil"), "a stale screen cannot lift a pause: $sent")
        assertEquals(false, sent.contains("suggestedWeighCadence"), "GET only: $sent")
    }

    @Test
    fun `the weigh days of the plan are echoed on GET and never sent back on PUT`() = runTest {
        val s = ApiJson.decodeFromString(NotificationSettings.serializer(), Fixtures.notifySettingsPlan)
        assertEquals(listOf(1, 3, 5), s.weighDays)
        api(body = Fixtures.notifySettingsPlan).putNotificationSettings(s)
        val sent = requests.single().text()
        assertEquals(false, sent.contains("weighDays"), "the profile owns the days (ADR 0031 A6): $sent")
        assertEquals(false, sent.contains("weighDay\""), "weighDay is retired: $sent")
    }

    @Test
    fun `a server without weigh days reads as no plan`() {
        val s = ApiJson.decodeFromString(NotificationSettings.serializer(), """{"enabled":true,"weighCadence":"WEEKLY"}""")
        assertEquals(emptyList(), s.weighDays)
    }

    @Test
    fun `a pause is a POST with until`() = runTest {
        api(body = Fixtures.notifySettings).pauseNotifications("morning")
        val r = requests.single()
        assertEquals(HttpMethod.Post, r.method)
        assertEquals("http://stub/api/notifications/pause", r.url.toString())
        assertEquals("{\"until\":\"morning\"}", r.text())
        assertEquals(APP_ORIGIN, r.headers[HttpHeaders.Origin])
    }

    @Test
    fun `a device is PATCHed with only the fields given`() = runTest {
        api().patchNotificationDevice("12", enabled = false)
        val r = requests.single()
        assertEquals(HttpMethod.Patch, r.method)
        assertEquals("http://stub/api/notifications/devices/12", r.url.toString())
        assertEquals("{\"enabled\":false}", r.text())
        assertEquals(APP_ORIGIN, r.headers[HttpHeaders.Origin])
    }

    @Test
    fun `a device is removed with DELETE and tested with POST`() = runTest {
        api(HttpStatusCode.NoContent, "").deleteNotificationDevice("12")
        val del = requests.single()
        assertEquals(HttpMethod.Delete, del.method)
        assertEquals(APP_ORIGIN, del.headers[HttpHeaders.Origin])
        val result = api(body = """{"ok":true,"status":201,"reason":null}""").testNotificationDevice("11")
        assertEquals(true, result.ok)
        assertEquals("http://stub/api/notifications/devices/11/test", requests.last().url.toString())
        assertEquals(HttpMethod.Post, requests.last().method)
    }

    @Test
    fun `a feel is a PUT that always carries the note and null clears it`() = runTest {
        api(body = """{"feel":"GOOD","note":null,"updatedAt":"2026-11-23T09:00:00Z"}""").putFeel(99002077900, Feel.GOOD, null)
        val r = requests.single()
        assertEquals(HttpMethod.Put, r.method)
        assertEquals("http://stub/api/workouts/99002077900/feel", r.url.toString())
        assertEquals("{\"feel\":\"GOOD\",\"note\":null}", r.text())
        assertEquals(APP_ORIGIN, r.headers[HttpHeaders.Origin])
    }

    @Test
    fun `a feel with a note sends it as typed`() = runTest {
        api(body = """{"feel":"HARD","note":"Zware benen","updatedAt":"2026-11-23T09:00:00Z"}""").putFeel(1, Feel.HARD, "Zware benen")
        assertEquals("{\"feel\":\"HARD\",\"note\":\"Zware benen\"}", requests.single().text())
    }

    @Test
    fun `a feel is deleted with DELETE`() = runTest {
        api(HttpStatusCode.NoContent, "").deleteFeel(1)
        assertEquals(HttpMethod.Delete, requests.single().method)
        assertEquals("http://stub/api/workouts/1/feel", requests.single().url.toString())
    }

    @Test
    fun `a feel outside the window arrives as a 409`() = runTest {
        val e = assertFailsWith<ApiException> { api(HttpStatusCode.Conflict, """{"code":"FEEL_WINDOW_CLOSED"}""").putFeel(1, Feel.GOOD, null) }
        assertEquals(409, e.status)
    }

    @Test
    fun `a workout with a feel decodes it and one without has none`() {
        val with = ApiJson.decodeFromString(WorkoutDetail.serializer(), Fixtures.workoutDetailFeel)
        assertEquals(Feel.HARD, with.feel?.feel)
        assertEquals("Zware benen na de rust.", with.feel?.note)
        assertNull(ApiJson.decodeFromString(WorkoutDetail.serializer(), Fixtures.workoutDetail).feel, "the key is absent")
        assertNull(ApiJson.decodeFromString(WorkoutDetail.serializer(), Fixtures.workoutDetailFeel.replace(Regex("""^\{"feel":\{[^}]*\},"""), "{\"feel\":null,")).feel, "feel null")
    }

    @Test
    fun `a feel this app does not know decodes to UNKNOWN`() {
        val d = ApiJson.decodeFromString(WorkoutDetail.serializer(), Fixtures.workoutDetailFeel.replace("\"HARD\"", "\"EPIC\""))
        assertEquals(Feel.UNKNOWN, d.feel?.feel)
    }
}
