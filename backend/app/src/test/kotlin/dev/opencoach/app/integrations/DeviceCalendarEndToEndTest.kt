package dev.opencoach.app.integrations

import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.jayway.jsonpath.JsonPath
import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.LogMessages
import dev.opencoach.app.support.OwnerScopeExtension
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.support.loopbackUrl
import dev.opencoach.app.support.testUser
import dev.opencoach.core.planner.port.CalendarBusyQueries
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import dev.opencoach.app.scheduling.CoachTriggerHook
import dev.opencoach.core.model.UserId
import java.util.concurrent.CopyOnWriteArrayList
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import java.time.Instant
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit

/**
 * ADR 0023 section 5, `PUT /api/integrations/calendar/devices/{installId}`, end to end: REST -> service -> Postgres.
 * The clock is fixed at 2026-11-29T10:00:00Z and the sync zone is UTC.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.integrations.allow-insecure-feeds=true",
        "garmincoach.integrations.fetch-timeout=1s",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ExtendWith(OwnerScopeExtension::class, OutputCaptureExtension::class)
@Import(PostgresTestContainer::class, IntegrationsTestClock::class, DeviceCalendarEndToEndTest.RecordingCoachConfig::class)
class DeviceCalendarEndToEndTest {
    /** Replaces the coach's trigger hook (the primary bean wins) so the test sees which pushes reach it. */
    class RecordingCoach : CoachTriggerHook {
        val calendar = CopyOnWriteArrayList<UserId>()
        override fun afterCheckin(userId: UserId) = Unit
        override fun afterSync(userId: UserId) = Unit
        override fun afterCalendarRefresh(userId: UserId) { calendar += userId }
    }

    @TestConfiguration(proxyBeanMethods = false)
    class RecordingCoachConfig {
        @Bean
        @Primary
        fun recordingCoach(): CoachTriggerHook = RecordingCoach()
    }

    @Autowired lateinit var hook: CoachTriggerHook
    private val recorded get() = (hook as RecordingCoach).calendar

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase
    @Autowired lateinit var busyQueries: CalendarBusyQueries
    @Autowired lateinit var integrations: IntegrationsService
    @Autowired @Qualifier("integrationsExecutor") lateinit var executor: ExecutorService

    private val server get() = integrationsServer
    private val phone = "0b5e8f0e-1111-4222-8333-444455556666"
    private val tablet = "0b5e8f0e-aaaa-4bbb-8ccc-ddddeeeeffff"

    @BeforeEach
    fun reset() {
        server.resetAll()
        recorded.clear()
        listOf("calendar_busy", "calendar_feed", "calendar_device_removed", "integration_secret").forEach { postgres.owner.update("DELETE FROM $it") }
    }

    // ------------------------------------------------------------------------------------------------ helpers

    private fun call(method: String, path: String, body: String? = null): MockHttpServletResponse {
        val request = MockMvcRequestBuilders.request(HttpMethod.valueOf(method), path)
        if (method != "GET") {
            request.header("Origin", ALLOWED_ORIGIN).contentType(MediaType.APPLICATION_JSON)
            if (body != null) request.content(body)
        }
        return mvc.perform(request).andReturn().response
    }

    private fun timed(start: String, end: String) = """{"start":"$start","end":"$end"}"""

    private fun body(
        label: String = "iPhone",
        from: String = "2026-11-29",
        to: String = "2026-12-20",
        vararg intervals: String = arrayOf(timed("2026-12-01T09:00:00+01:00", "2026-12-01T17:30:00+01:00")),
    ) = """{"label":"$label","from":"$from","to":"$to","intervals":[${intervals.joinToString(",")}]}"""

    private fun put(id: String = phone, body: String = body()) = call("PUT", "/api/integrations/calendar/devices/$id", body)

    private fun overview() = JsonPath.parse(call("GET", "/api/integrations").contentAsString)

    private fun busyRows(feedLabel: String? = null): List<String> = postgres.owner.queryForList(
        "SELECT to_char(b.starts_at AT TIME ZONE 'UTC', 'YYYY-MM-DD\"T\"HH24:MI') || '/' || to_char(b.ends_at AT TIME ZONE 'UTC', 'YYYY-MM-DD\"T\"HH24:MI') || '/' || b.all_day " +
            "FROM calendar_busy b JOIN calendar_feed f ON f.user_id = b.user_id AND f.id = b.feed_id " +
            (if (feedLabel != null) "WHERE f.label = '$feedLabel' " else "") + "ORDER BY b.starts_at, b.ends_at",
        String::class.java,
    ).filterNotNull()

    private fun rejected(response: MockHttpServletResponse, code: String, field: String? = null) {
        assertThat(response.status).describedAs(response.contentAsString).isEqualTo(400)
        val json = JsonPath.parse(response.contentAsString)
        assertThat(json.read<String>("$.code")).isEqualTo(code)
        if (field != null) assertThat(json.read<String>("$.field")).isEqualTo(field)
    }

    // ---------------------------------------------------------------------------------------------- the push

    @Test
    fun `the first push creates a DEVICE source, stores UTC intervals and reports the feed status`() {
        val response = put(body = body(intervals = arrayOf(timed("2026-12-01T09:00:00+01:00", "2026-12-01T17:30:00+01:00"), """{"date":"2026-12-05"}""")))

        assertThat(response.status).describedAs(response.contentAsString).isEqualTo(200)
        val json = JsonPath.parse(response.contentAsString)
        assertThat(json.read<String>("$.kind")).isEqualTo("DEVICE")
        assertThat(json.read<String>("$.installId")).isEqualTo(phone)
        assertThat(json.read<String>("$.label")).isEqualTo("iPhone")
        assertThat(json.read<String>("$.status")).isEqualTo("OK")
        assertThat(json.read<String?>("$.errorCode")).isNull()
        assertThat(json.read<String>("$.lastFetchedAt")).startsWith("2026-11-29T10:00:00")
        assertThat(json.read<Boolean>("$.stale")).isFalse()
        assertThat(busyRows()).containsExactly("2026-12-01T08:00/2026-12-01T16:30/false", "2026-12-05T00:00/2026-12-06T00:00/true")
        assertThat(busyQueries.busy(testUser(), Instant.parse("2026-12-01T00:00:00Z"), Instant.parse("2026-12-02T00:00:00Z")))
            .singleElement().satisfies({ assertThat(it.start).isEqualTo(Instant.parse("2026-12-01T08:00:00Z")) })
    }

    private fun sports(): List<String?> = postgres.owner.queryForList("SELECT sport FROM calendar_busy ORDER BY starts_at, ends_at", String::class.java)

    @Test
    fun `a timed interval with a sport is stored with it and the coach's busy query returns it (ADR 0023 section 9)`() {
        val response = put(body = body(intervals = arrayOf("""{"start":"2026-12-01T18:00:00Z","end":"2026-12-01T19:00:00Z","sport":"YOGA"}""", timed("2026-12-01T09:00:00Z", "2026-12-01T10:00:00Z"))))

        assertThat(response.status).describedAs(response.contentAsString).isEqualTo(200)
        assertThat(sports()).containsExactly(null, "YOGA")
        assertThat(busyQueries.busy(testUser(), Instant.parse("2026-12-01T00:00:00Z"), Instant.parse("2026-12-02T00:00:00Z")).map { it.sport?.name })
            .containsExactly(null, "YOGA")
    }

    @Test
    fun `an unknown sport is refused with INVALID_INTERVALS on the interval field and nothing is stored`() {
        val response = put(body = body(intervals = arrayOf("""{"start":"2026-12-01T18:00:00Z","end":"2026-12-01T19:00:00Z","sport":"CURLING"}""")))

        rejected(response, "INVALID_INTERVALS", "interval")
        assertThat(busyRows()).isEmpty()
    }

    @Test
    fun `a sport on an all-day date is refused with INVALID_INTERVALS on the interval field`() {
        rejected(put(body = body(intervals = arrayOf("""{"date":"2026-12-05","sport":"YOGA"}"""))), "INVALID_INTERVALS", "interval")
    }

    @Test
    fun `the same interval sent twice keeps the one with a sport whichever comes first`() {
        val plain = timed("2026-12-01T18:00:00Z", "2026-12-01T19:00:00Z")
        val yoga = """{"start":"2026-12-01T18:00:00Z","end":"2026-12-01T19:00:00Z","sport":"YOGA"}"""

        put(body = body(intervals = arrayOf(plain, yoga)))
        assertThat(sports()).containsExactly("YOGA")

        put(body = body(intervals = arrayOf(yoga, plain)))
        assertThat(sports()).containsExactly("YOGA")
    }

    @Test
    fun `a later push without the sport replaces the interval, so the sport is gone`() {
        put(body = body(intervals = arrayOf("""{"start":"2026-12-01T18:00:00Z","end":"2026-12-01T19:00:00Z","sport":"YOGA"}""")))
        put(body = body(intervals = arrayOf(timed("2026-12-01T18:00:00Z", "2026-12-01T19:00:00Z"))))

        assertThat(sports()).containsExactly(null)
    }

    @Test
    fun `a second push of the same install updates the label and replaces the intervals in the window`() {
        put(body = body(intervals = arrayOf(timed("2026-12-01T09:00:00Z", "2026-12-01T10:00:00Z"))))

        val again = put(body = body(label = "Mijn iPhone", intervals = arrayOf(timed("2026-12-02T09:00:00Z", "2026-12-02T10:00:00Z"))))

        assertThat(again.status).isEqualTo(200)
        assertThat(overview().read<List<Any>>("$.calendar.feeds")).hasSize(1)
        assertThat(overview().read<String>("$.calendar.feeds[0].label")).isEqualTo("Mijn iPhone")
        assertThat(busyRows()).containsExactly("2026-12-02T09:00/2026-12-02T10:00/false")
    }

    @Test
    fun `intervals of the same source outside the pushed window are kept`() {
        put(body = body(from = "2026-11-29", to = "2026-12-05", intervals = arrayOf(timed("2026-12-01T09:00:00Z", "2026-12-01T10:00:00Z"))))
        put(body = body(from = "2026-12-10", to = "2026-12-15", intervals = arrayOf(timed("2026-12-11T09:00:00Z", "2026-12-11T10:00:00Z"))))

        assertThat(busyRows()).containsExactly("2026-12-01T09:00/2026-12-01T10:00/false", "2026-12-11T09:00/2026-12-11T10:00/false")

        put(body = body(from = "2026-11-29", to = "2026-12-05", intervals = emptyArray()))
        assertThat(busyRows()).describedAs("an empty push clears its window only").containsExactly("2026-12-11T09:00/2026-12-11T10:00/false")
    }

    @Test
    fun `an interval crossing the window start is replaced, one wholly before it is kept, and old ones are pruned (ADR 0023 R3)`() {
        put(body = body(from = "2026-11-01", to = "2026-11-05", intervals = arrayOf(timed("2026-11-02T09:00:00Z", "2026-11-02T10:00:00Z"))))
        put(
            body = body(
                from = "2026-11-28", to = "2026-12-05",
                intervals = arrayOf(timed("2026-11-28T20:00:00Z", "2026-11-28T21:00:00Z"), timed("2026-11-28T23:00:00Z", "2026-11-29T01:00:00Z")),
            ),
        )
        assertThat(busyRows()).describedAs("the 2 Nov interval ended 26 days before the 28 Nov window (more than 14), so it is pruned")
            .containsExactly("2026-11-28T20:00/2026-11-28T21:00/false", "2026-11-28T23:00/2026-11-29T01:00/false")

        put(body = body(from = "2026-11-29", to = "2026-12-05", intervals = emptyArray()))
        assertThat(busyRows()).describedAs("the overnight interval overlaps the new window and is gone; the evening one before it stays")
            .containsExactly("2026-11-28T20:00/2026-11-28T21:00/false")
    }

    @Test
    fun `an installId that is not a canonical lowercase UUID is INVALID_PARAMETER`() {
        for (id in listOf("0000000-00000-0000-0000-000000000000", "0B5E8F0E-1111-4222-8333-444455556666", "0b5e8f0e111142228333444455556666----")) {
            rejected(put(id = id, body = body()), "INVALID_PARAMETER")
        }
    }

    @Test
    fun `identical intervals are stored once`() {
        val same = timed("2026-12-01T09:00:00Z", "2026-12-01T10:00:00Z")
        put(body = body(intervals = arrayOf(same, same, timed("2026-12-01T09:00:00+00:00", "2026-12-01T10:00:00Z"))))

        assertThat(busyRows()).containsExactly("2026-12-01T09:00/2026-12-01T10:00/false")
    }

    @Test
    fun `ICS intervals are untouched by a device push`() {
        server.stubFor(get(urlPathEqualTo("/calendar/work-$FEED_SECRET.ics")).willReturn(aResponse().withBody(ics(vevent("e1", "DTSTART:20261201T090000Z", "DTEND:20261201T100000Z")))))
        val added = call("POST", "/api/integrations/calendar/feeds", """{"label":"Werk","url":"${server.loopbackUrl}/calendar/work-$FEED_SECRET.ics"}""")
        assertThat(added.status).isEqualTo(201)
        executor.submit {}.get(30, TimeUnit.SECONDS)
        assertThat(busyRows("Werk")).hasSize(1)

        put(body = body(intervals = arrayOf(timed("2026-12-01T09:00:00Z", "2026-12-01T10:00:00Z"))))
        put(body = body(intervals = emptyArray()))

        assertThat(busyRows("Werk")).containsExactly("2026-12-01T09:00/2026-12-01T10:00/false")
        assertThat(overview().read<String>("$.calendar.feeds[0].kind")).isEqualTo("ICS")
        assertThat(overview().read<String?>("$.calendar.feeds[0].installId")).isNull()
        assertThat(overview().read<Boolean>("$.calendar.feeds[0].stale")).isFalse()
    }

    @Test
    fun `a pushed source also never gets a secret and other JSON fields are ignored, not stored`() {
        val response = put(body = """{"label":"iPhone","from":"2026-11-29","to":"2026-12-20","title":"Dentist","intervals":[{"start":"2026-12-01T09:00:00Z","end":"2026-12-01T10:00:00Z","title":"Dentist","location":"Main St"}]}""")

        assertThat(response.status).isEqualTo(200)
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM integration_secret", Long::class.java)).isZero()
        assertThat(postgres.owner.queryForObject("SELECT secret_ref FROM calendar_feed", String::class.java)).isNull()
        assertThat(postgres.owner.queryForList("SELECT to_jsonb(b)::text FROM calendar_busy b", String::class.java).joinToString()).doesNotContain("Dentist", "Main St")
    }

    // ------------------------------------------------------------------------------------------ the 400 cases

    @Test
    fun `an installId that is not a lowercase UUID is INVALID_PARAMETER`() {
        for (bad in listOf("not-a-uuid", "0B5E8F0E-1111-4222-8333-444455556666", "0b5e8f0e111142228333444455556666", "0b5e8f0e-1111-4222-8333-44445555666", "-".repeat(36), "g".repeat(36))) {
            rejected(put(id = bad), "INVALID_PARAMETER")
        }
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM calendar_feed", Long::class.java)).isZero()
    }

    @Test
    fun `a bad label is INVALID_INTERVALS with field label`() {
        for (bad in listOf("", "   ", "a".repeat(41))) rejected(put(body = body(label = bad)), "INVALID_INTERVALS", "label")
        rejected(put(body = """{"from":"2026-11-29","to":"2026-12-20","intervals":[]}"""), "INVALID_INTERVALS", "label")
        assertThat(put(body = body(label = "a".repeat(40))).status).isEqualTo(200)
    }

    @Test
    fun `a bad window is INVALID_INTERVALS with field window`() {
        rejected(put(body = body(from = "2026-12-05", to = "2026-12-04")), "INVALID_INTERVALS", "window")
        rejected(put(body = body(from = "2026-11-01", to = "2026-12-03")), "INVALID_INTERVALS", "window") // 32 days
        rejected(put(body = body(from = "yesterday")), "INVALID_INTERVALS", "window")
        rejected(put(body = """{"label":"iPhone","intervals":[]}"""), "INVALID_INTERVALS", "window")
        assertThat(put(body = body(from = "2026-11-01", to = "2026-12-02", intervals = emptyArray())).status).describedAs("31 days").isEqualTo(200)
    }

    @Test
    fun `more than 2000 intervals is INVALID_INTERVALS with field count`() {
        val one = timed("2026-12-01T09:00:00Z", "2026-12-01T10:00:00Z")
        rejected(put(body = body(intervals = Array(2001) { one })), "INVALID_INTERVALS", "count")
        assertThat(put(body = body(intervals = Array(2000) { one })).status).isEqualTo(200)
    }

    @Test
    fun `a bad interval is INVALID_INTERVALS with field interval`() {
        val bad = listOf(
            timed("2026-12-01T10:00:00Z", "2026-12-01T10:00:00Z"), // zero length
            timed("2026-12-01T10:00:00Z", "2026-12-01T09:00:00Z"), // end before start
            timed("2026-12-01T10:00:00Z", "2026-12-08T10:00:01Z"), // more than 7 days
            timed("2026-11-27T10:00:00Z", "2026-11-27T11:00:00Z"), // before from - 1 day
            timed("2026-12-22T10:00:00Z", "2026-12-22T11:00:00Z"), // after to + 1 day
            """{"date":"2026-12-21"}""", """{"date":"2026-11-28"}""", """{"date":"2026-12-5"}""",
            """{"start":"2026-12-01T09:00:00Z"}""", """{"start":"2026-12-01 09:00","end":"2026-12-01T10:00:00Z"}""", "{}",
            "null",
        )
        for (interval in bad) rejected(put(body = body(intervals = arrayOf(interval))), "INVALID_INTERVALS", "interval")
    }

    @Test
    fun `the checks run in the order installId label window count interval`() {
        val tooMany = Array(2001) { """{}""" }
        rejected(put(id = "x", body = body(label = "")), "INVALID_PARAMETER")
        rejected(put(body = body(label = "", from = "2026-12-05", to = "2026-12-04", intervals = tooMany)), "INVALID_INTERVALS", "label")
        rejected(put(body = body(from = "2026-12-05", to = "2026-12-04", intervals = tooMany)), "INVALID_INTERVALS", "window")
        rejected(put(body = body(intervals = tooMany)), "INVALID_INTERVALS", "count")
    }

    @Test
    fun `a request that fails validation leaves the old intervals and creates no source`() {
        put(body = body(intervals = arrayOf(timed("2026-12-01T09:00:00Z", "2026-12-01T10:00:00Z"))))

        val failed = put(body = body(intervals = arrayOf(timed("2026-12-02T09:00:00Z", "2026-12-02T10:00:00Z"), timed("2026-12-03T10:00:00Z", "2026-12-03T09:00:00Z"))))
        rejected(failed, "INVALID_INTERVALS", "interval")
        rejected(put(id = tablet, body = body(intervals = arrayOf("{}"))), "INVALID_INTERVALS", "interval")

        assertThat(busyRows()).containsExactly("2026-12-01T09:00/2026-12-01T10:00/false")
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM calendar_feed", Long::class.java)).isEqualTo(1L)
    }

    // --------------------------------------------------------------------------------------- the 409 limit

    @Test
    fun `a fourth device is TOO_MANY_DEVICES, a known one still updates, and ICS feeds do not count`() {
        server.stubFor(get(urlPathEqualTo("/calendar/work-$FEED_SECRET.ics")).willReturn(aResponse().withBody(ics())))
        assertThat(call("POST", "/api/integrations/calendar/feeds", """{"label":"Werk","url":"${server.loopbackUrl}/calendar/work-$FEED_SECRET.ics"}""").status).isEqualTo(201)
        val ids = listOf(phone, tablet, "0b5e8f0e-cccc-4ddd-8eee-ffff00001111")
        for (id in ids) assertThat(put(id = id).status).isEqualTo(200)

        val fourth = put(id = "0b5e8f0e-dddd-4eee-8fff-000011112222")

        assertThat(fourth.status).isEqualTo(409)
        assertThat(JsonPath.read<String>(fourth.contentAsString, "$.code")).isEqualTo("TOO_MANY_DEVICES")
        assertThat(put(id = tablet, body = body(label = "iPad")).status).isEqualTo(200)
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM calendar_feed WHERE kind = 'DEVICE'", Long::class.java)).isEqualTo(3L)
    }

    @Test
    fun `devices do not use up the five ICS feeds`() {
        for (id in listOf(phone, tablet)) put(id = id)
        server.stubFor(get(urlPathEqualTo("/calendar/work-$FEED_SECRET.ics")).willReturn(aResponse().withBody(ics())))
        repeat(5) {
            assertThat(call("POST", "/api/integrations/calendar/feeds", """{"label":"F$it","url":"${server.loopbackUrl}/calendar/work-$FEED_SECRET.ics"}""").status).isEqualTo(201)
        }
        assertThat(call("POST", "/api/integrations/calendar/feeds", """{"label":"F6","url":"${server.loopbackUrl}/calendar/work-$FEED_SECRET.ics"}""").status).isEqualTo(409)
        executor.submit {}.get(30, TimeUnit.SECONDS)
    }

    // ----------------------------------------------------------------------------------------- stale + list

    @Test
    fun `a device source is stale when its last push is older than 72 hours by the clock`() {
        put()
        fun staleAt(lastFetched: Instant): Boolean {
            postgres.owner.update("UPDATE calendar_feed SET last_fetched_at = ?", java.sql.Timestamp.from(lastFetched))
            return overview().read("$.calendar.feeds[0].stale")
        }
        assertThat(staleAt(NOW.minusSeconds(72 * 3600 - 1))).isFalse()
        assertThat(staleAt(NOW.minusSeconds(72 * 3600))).describedAs("exactly 72 h is not older").isFalse()
        assertThat(staleAt(NOW.minusSeconds(72 * 3600 + 1))).isTrue()
        assertThat(overview().read<String>("$.calendar.feeds[0].installId")).isEqualTo(phone)
    }

    // ------------------------------------------------------------------------------------------- remove

    @Test
    fun `deleting a device source removes it and its intervals, and a later push with its id is 410 DEVICE_REMOVED that stores nothing`() {
        val id = JsonPath.read<Number>(put().contentAsString, "$.id").toLong()
        put(id = tablet, body = body(label = "iPad"))

        assertThat(call("DELETE", "/api/integrations/calendar/feeds/$id").status).isEqualTo(204)

        assertThat(overview().read<List<String>>("$.calendar.feeds[*].label")).containsExactly("iPad")
        assertThat(busyRows()).hasSize(1)
        assertThat(call("DELETE", "/api/integrations/calendar/feeds/$id").status).isEqualTo(404)
        val gone = put()
        assertThat(gone.status).isEqualTo(410)
        assertThat(JsonPath.read<String>(gone.contentAsString, "$.code")).isEqualTo("DEVICE_REMOVED")
        assertThat(overview().read<List<String>>("$.calendar.feeds[*].label")).containsExactly("iPad")
        assertThat(busyRows()).hasSize(1)
    }

    @Test
    fun `a successful push tells the coach once, and no failing push does`() {
        assertThat(put().status).isEqualTo(200)
        assertThat(recorded).containsExactly(testUser())

        rejected(put(id = "bad"), "INVALID_PARAMETER")
        rejected(put(body = body(label = "")), "INVALID_INTERVALS", "label")
        rejected(put(body = body(from = "2026-12-05", to = "2026-12-04")), "INVALID_INTERVALS", "window")
        rejected(put(body = body(intervals = Array(2001) { "{}" })), "INVALID_INTERVALS", "count")
        rejected(put(body = body(intervals = arrayOf("{}"))), "INVALID_INTERVALS", "interval")
        for (id in listOf(tablet, "0b5e8f0e-cccc-4ddd-8eee-ffff00001111")) assertThat(put(id = id).status).isEqualTo(200)
        recorded.clear()
        assertThat(put(id = "0b5e8f0e-dddd-4eee-8fff-000011112222").status).isEqualTo(409)
        val feedId = JsonPath.read<Number>(put().contentAsString, "$.id").toLong()
        recorded.clear()
        call("DELETE", "/api/integrations/calendar/feeds/$feedId")
        recorded.clear()
        assertThat(put().status).isEqualTo(410)

        assertThat(recorded).isEmpty()
    }

    @Test
    fun `the removed check comes after the installId format and before the body is looked at`() {
        val id = JsonPath.read<Number>(put().contentAsString, "$.id").toLong()
        call("DELETE", "/api/integrations/calendar/feeds/$id")

        assertThat(put(body = body(label = "", from = "2026-12-05", to = "2026-12-04")).status).describedAs("bad body, removed id").isEqualTo(410)
        rejected(put(id = "NOT-A-UUID"), "INVALID_PARAMETER")
        assertThat(put(id = tablet, body = body(label = "")).status).describedAs("another, unknown id with a bad body").isEqualTo(400)
    }

    @Test
    fun `the device limit counts live sources only, so a removed one frees its place`() {
        val ids = listOf(phone, tablet, "0b5e8f0e-cccc-4ddd-8eee-ffff00001111")
        val feedIds = ids.map { JsonPath.read<Number>(put(id = it).contentAsString, "$.id").toLong() }
        val fourth = "0b5e8f0e-dddd-4eee-8fff-000011112222"
        assertThat(put(id = fourth).status).isEqualTo(409)

        call("DELETE", "/api/integrations/calendar/feeds/${feedIds[0]}")

        assertThat(put(id = fourth).status).isEqualTo(200)
        assertThat(put(id = phone).status).describedAs("the removed one stays removed").isEqualTo(410)
    }

    // ------------------------------------------------------------------------------- R5: a refused push leaves a trace

    private fun feedRow() = postgres.owner.queryForMap("SELECT status, error_code, last_fetched_at FROM calendar_feed")

    private val refusedBody get() = body(label = "LABEL-OF-THE-PHONE", intervals = arrayOf(timed("2026-12-03T10:00:00Z", "2026-12-03T09:00:00Z")))

    @Test
    fun `a refused push of a known source marks it FAILED with PUSH_REJECTED and keeps its intervals and last push time`() {
        put()
        postgres.owner.update("UPDATE calendar_feed SET last_fetched_at = ?", java.sql.Timestamp.from(NOW.minusSeconds(3600)))
        val before = feedRow()
        val intervals = busyRows()

        rejected(put(body = refusedBody), "INVALID_INTERVALS", "interval")

        val after = feedRow()
        assertThat(after).containsEntry("status", "FAILED").containsEntry("error_code", "PUSH_REJECTED")
        assertThat(after["last_fetched_at"]).isEqualTo(before["last_fetched_at"])
        assertThat(busyRows()).isEqualTo(intervals)
        assertThat(overview().read<String>("$.calendar.feeds[0].status")).isEqualTo("FAILED")
        assertThat(overview().read<String>("$.calendar.feeds[0].errorCode")).isEqualTo("PUSH_REJECTED")
    }

    @Test
    fun `a refused push of an unknown install id stores nothing`() {
        put()

        rejected(put(id = tablet, body = refusedBody), "INVALID_INTERVALS", "interval")

        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM calendar_feed", Long::class.java)).isEqualTo(1L)
        assertThat(feedRow()).containsEntry("status", "OK")
    }

    @Test
    fun `the next good push sets the source OK again`() {
        put()
        rejected(put(body = refusedBody), "INVALID_INTERVALS", "interval")

        assertThat(put().status).isEqualTo(200)

        assertThat(feedRow()).containsEntry("status", "OK").containsEntry("error_code", null)
        assertThat(overview().read<String>("$.calendar.feeds[0].status")).isEqualTo("OK")
    }

    @Test
    fun `the refusal log line holds the field and no value`(output: CapturedOutput) {
        put()

        rejected(put(body = refusedBody), "INVALID_INTERVALS", "interval")

        val lines = output.all.lines().filter { it.contains("Device calendar push") }
        // The message only: the timestamp in front of it holds "10:00" at ten o'clock and the date on 2026-12-03 (ADR 0048 R4, #39).
        assertThat(lines).singleElement()
        val message = LogMessages.message(lines.single())
        assertThat(message).matches("""Device calendar push of user \d+ refused: interval""")
        for (secret in listOf("LABEL-OF-THE-PHONE", phone, "2026-12-03", "10:00", "09:00")) assertThat(message).doesNotContain(secret)
    }

    @Test
    fun `a removed install id still answers 410 before any check`(output: CapturedOutput) {
        val id = JsonPath.read<Number>(put().contentAsString, "$.id").toLong()
        call("DELETE", "/api/integrations/calendar/feeds/$id")

        assertThat(put(body = refusedBody).status).isEqualTo(410)

        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM calendar_feed", Long::class.java)).isZero()
        assertThat(output.all).doesNotContain("Device calendar push")
    }

    // ----------------------------------------------------------------------------------- the ICS fetcher

    @Test
    fun `the ICS fetcher skips DEVICE sources`() {
        val id = JsonPath.read<Number>(put().contentAsString, "$.id").toLong()
        postgres.owner.update("UPDATE calendar_feed SET status = 'FAILED', error_code = 'X', last_fetched_at = ?", java.sql.Timestamp.from(NOW.minusSeconds(100)))
        val before = busyRows()

        integrations.refreshAllFeeds(testUser())
        integrations.refreshFeed(testUser(), id)

        assertThat(postgres.owner.queryForMap("SELECT status, error_code FROM calendar_feed")).containsEntry("status", "FAILED").containsEntry("error_code", "X")
        assertThat(busyRows()).isEqualTo(before)
        assertThat(server.allServeEvents).isEmpty()
    }
}
