package dev.garmincoach.app.integrations

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.delete
import com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching
import com.jayway.jsonpath.JsonPath
import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.app.support.CLOSED_LOOPBACK_URL
import dev.garmincoach.app.support.INTEGRATION_TABLES
import dev.garmincoach.app.support.OwnerScopeExtension
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.TestDatabase
import dev.garmincoach.app.support.loopbackUrl
import dev.garmincoach.app.support.loopbackWireMock
import dev.garmincoach.app.support.testUser
import dev.garmincoach.app.scheduling.IntegrationsScheduler
import dev.garmincoach.core.port.CalendarBusyQueries
import dev.garmincoach.core.port.MealPlanWriter
import dev.garmincoach.core.port.MealSlot
import dev.garmincoach.core.port.MealieRecipeQueries
import dev.garmincoach.core.port.MealieWriteException
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit

internal val NOW: Instant = Instant.parse("2026-11-29T10:00:00Z")
internal const val FEED_SECRET = "SECRET-ICS-TOKEN-91c3"
internal const val MEALIE_SECRET = "MEALIE-TOKEN-SECRET-77d1"

/** The loopback server that plays the calendar host and Mealie for the end-to-end tests of this package. */
internal val integrationsServer: WireMockServer by lazy { loopbackWireMock() }

internal fun ics(vararg events: String): String =
    "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//test//EN\r\n" + events.joinToString("") + "END:VCALENDAR\r\n"

internal fun vevent(uid: String, vararg lines: String): String =
    "BEGIN:VEVENT\r\nUID:$uid\r\nDTSTAMP:20261101T000000Z\r\n" + lines.joinToString("") { "$it\r\n" } + "END:VEVENT\r\n"

/** Fixed clock, an `ApiKeySupplier` is not needed: nothing here calls Garmin. */
@TestConfiguration(proxyBeanMethods = false)
class IntegrationsTestClock {
    @Bean
    @Primary
    fun fixedClock(): Clock = Clock.fixed(NOW, ZoneOffset.UTC)
}

/**
 * ADR 0021 section 9, `/api/integrations*`, end to end: REST -> service -> Postgres, with WireMock as the calendar host
 * and as Mealie. The secrets key is the generated file under `build/` (no environment key, no Mealie default URL).
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.integrations.allow-insecure-feeds=true",
        // 3 s: the 5 MB TOO_LARGE answer must reach its headers within it on a slow CI runner (1 s flaked as UNREACHABLE on
        // 2026-12-01 and 2026-12-02); the timeout tests answer after 5 s, so they still time out.
        "garmincoach.integrations.fetch-timeout=3s",
        "logging.level.dev.garmincoach=DEBUG",
        "logging.level.org.springframework.web=DEBUG",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ExtendWith(OwnerScopeExtension::class, OutputCaptureExtension::class)
@Import(PostgresTestContainer::class, IntegrationsTestClock::class)
class IntegrationsEndToEndTest {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase
    @Autowired lateinit var busyQueries: CalendarBusyQueries
    @Autowired lateinit var recipeQueries: MealieRecipeQueries
    @Autowired lateinit var writer: MealPlanWriter
    @Autowired lateinit var integrations: IntegrationsService
    @Autowired lateinit var scheduler: IntegrationsScheduler
    @Autowired @Qualifier("integrationsExecutor") lateinit var executor: ExecutorService

    private val server get() = integrationsServer
    private val bodies = mutableListOf<String>()

    @BeforeEach
    fun reset() {
        server.resetAll()
        bodies.clear()
        listOf("calendar_busy", "mealie_recipe", "mealie_connection", "calendar_feed", "integration_secret").forEach { postgres.owner.update("DELETE FROM $it") }
    }

    // ------------------------------------------------------------------------------------------------ helpers

    private fun call(method: String, path: String, body: String? = null): MockHttpServletResponse {
        val request = MockMvcRequestBuilders.request(org.springframework.http.HttpMethod.valueOf(method), path)
        if (method != "GET") {
            request.header("Origin", ALLOWED_ORIGIN).contentType(MediaType.APPLICATION_JSON)
            if (body != null) request.content(body)
        }
        return mvc.perform(request).andReturn().response.also { bodies += it.contentAsString }
    }

    private fun idle() {
        executor.submit {}.get(30, TimeUnit.SECONDS)
    }

    private fun feedUrl(name: String = "work") = "${server.loopbackUrl}/calendar/$name-$FEED_SECRET.ics"

    private fun stubFeed(body: String, name: String = "work") =
        server.stubFor(get(urlPathEqualTo("/calendar/$name-$FEED_SECRET.ics")).willReturn(aResponse().withBody(body)))

    private fun addFeed(label: String = "Werk", url: String = feedUrl()): MockHttpServletResponse =
        call("POST", "/api/integrations/calendar/feeds", """{"label":"$label","url":"$url"}""")

    private fun feedId(response: MockHttpServletResponse) = JsonPath.read<Number>(response.contentAsString, "$.id").toLong()

    private fun overview(): String = call("GET", "/api/integrations").contentAsString

    private fun busyNow() = busyQueries.busy(testUser(), Instant.parse("2026-11-29T00:00:00Z"), Instant.parse("2026-12-20T00:00:00Z"))

    private fun mealieJson(base: String = server.loopbackUrl, token: String = MEALIE_SECRET) = """{"baseUrl":"$base","token":"$token"}"""

    private fun stubMealieOk(pages: List<String> = listOf(recipePage(1, 1, recipe("r1", "Linzensoep", """{"calories":"320"}""")))) {
        server.stubFor(get(urlPathEqualTo("/api/users/self")).willReturn(aResponse().withBody("{}")))
        pages.forEachIndexed { index, page ->
            server.stubFor(
                get(urlPathEqualTo("/api/recipes")).withQueryParam("page", com.github.tomakehurst.wiremock.client.WireMock.equalTo("${index + 1}"))
                    .willReturn(aResponse().withBody(page)),
            )
        }
    }

    private fun recipe(id: String, name: String, nutrition: String = "null", tags: String = "[]") =
        """{"id":"$id","slug":"${name.lowercase()}","name":"$name","tags":$tags,"nutrition":$nutrition}"""

    private fun recipePage(page: Int, totalPages: Int, vararg items: String) =
        """{"page":$page,"per_page":100,"total":${items.size},"total_pages":$totalPages,"items":[${items.joinToString(",")}]}"""

    private val workWeek = ics(
        vevent("work", "DTSTART:20261201T090000Z", "DTEND:20261201T170000Z", "SUMMARY:Secret title", "RRULE:FREQ=DAILY;COUNT=2", "EXDATE:20261202T090000Z"),
        vevent("cancelled", "DTSTART:20261203T090000Z", "DTEND:20261203T100000Z", "STATUS:CANCELLED"),
        vevent("free", "DTSTART:20261203T120000Z", "DTEND:20261203T130000Z", "TRANSP:TRANSPARENT"),
        vevent("holiday", "DTSTART;VALUE=DATE:20261205", "DTEND;VALUE=DATE:20261206"),
        vevent("birthday", "DTSTART;VALUE=DATE:20261206", "DTEND;VALUE=DATE:20261207", "TRANSP:OPAQUE"),
    )

    // ------------------------------------------------------------------------------------------------ GET

    @Test
    fun `a fresh user has no feeds, no Mealie, a ready secrets key and no coach`() {
        val response = call("GET", "/api/integrations")

        assertThat(response.status).isEqualTo(200)
        val json = JsonPath.parse(response.contentAsString)
        assertThat(json.read<Map<String, Any?>>("$")).containsOnlyKeys("secretsReady", "secretsReason", "calendar", "mealie", "coach")
        assertThat(json.read<Boolean>("$.secretsReady")).isTrue()
        assertThat(json.read<Any?>("$.secretsReason")).isNull()
        assertThat(json.read<List<Any>>("$.calendar.feeds")).isEmpty()
        assertThat(json.read<Map<String, Any?>>("$.mealie")).containsExactlyInAnyOrderEntriesOf(
            mapOf("configured" to false, "baseUrl" to null, "status" to null, "errorCode" to null, "recipeCount" to null, "lastFetchedAt" to null),
        )
        assertThat(json.read<Map<String, Any?>>("$.coach")).containsExactlyInAnyOrderEntriesOf(
            mapOf("provider" to "none", "providerName" to null, "available" to false, "enabled" to false),
        )
    }

    // ------------------------------------------------------------------------------------------------ calendar

    @Test
    fun `adding a feed answers 201 pending at once, then the fetch makes it OK with the busy intervals and nothing else`(output: CapturedOutput) {
        stubFeed(workWeek)

        val created = addFeed()
        assertThat(created.status).isEqualTo(201)
        val json = JsonPath.parse(created.contentAsString)
        assertThat(json.read<Map<String, Any?>>("$")).containsOnlyKeys("id", "label", "status", "errorCode", "lastFetchedAt", "kind", "stale", "installId")
        assertThat(json.read<String>("$.kind")).isEqualTo("ICS")
        assertThat(json.read<String>("$.label")).isEqualTo("Werk")
        assertThat(json.read<String>("$.status")).isEqualTo("PENDING")
        assertThat(json.read<Any?>("$.errorCode")).isNull()
        assertThat(json.read<Any?>("$.lastFetchedAt")).isNull()

        idle()
        val feed = JsonPath.parse(overview()).read<Map<String, Any?>>("$.calendar.feeds[0]")
        assertThat(feed).containsEntry("status", "OK").containsEntry("errorCode", null).containsEntry("lastFetchedAt", "2026-11-29T10:00:00Z")
        // The weekly rule (2 days, one excluded), the all-day OPAQUE birthday; not the cancelled, the transparent or the holiday.
        assertThat(busyNow().map { it.start to it.allDay }).containsExactly(
            Instant.parse("2026-12-01T09:00:00Z") to false,
            Instant.parse("2026-12-06T00:00:00Z") to true,
        )

        // Titles are never stored, and the link is only in the table of encrypted secrets.
        val everything = INTEGRATION_TABLES.flatMap { table ->
            postgres.owner.queryForList("SELECT row_to_json(t)::text FROM $table t", String::class.java)
        }.joinToString("\n")
        assertThat(everything).doesNotContain("Secret title", FEED_SECRET, "loopback", server.loopbackUrl)
        assertThat(postgres.owner.queryForObject("SELECT encode(ciphertext, 'escape') FROM integration_secret", String::class.java)).doesNotContain(FEED_SECRET)
        assertNoSecrets(output)
    }

    @Test
    fun `the same link twice is allowed, each feed with its own label`() {
        stubFeed(workWeek)

        val first = addFeed("Werk")
        val second = addFeed("Werk privé")

        assertThat(first.status).isEqualTo(201)
        assertThat(second.status).isEqualTo(201)
        assertThat(feedId(first)).isNotEqualTo(feedId(second))
        idle()
        assertThat(JsonPath.read<List<String>>(overview(), "$.calendar.feeds[*].label")).containsExactly("Werk", "Werk privé")
    }

    @Test
    fun `a sixth feed is 409 TOO_MANY_FEEDS and stores nothing`() {
        stubFeed(workWeek)
        repeat(5) { assertThat(addFeed("f$it").status).isEqualTo(201) }

        val sixth = addFeed("f5")

        assertThat(sixth.status).isEqualTo(409)
        assertThat(JsonPath.read<String>(sixth.contentAsString, "$.code")).isEqualTo("TOO_MANY_FEEDS")
        assertThat(sixth.contentType).startsWith("application/problem+json")
        idle()
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM calendar_feed", Long::class.java)).isEqualTo(5L)
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM integration_secret", Long::class.java)).isEqualTo(5L)
    }

    @Test
    fun `an invalid link is 400 INVALID_URL, a missing label 400 INVALID_FORMAT, and nothing is stored or echoed`(output: CapturedOutput) {
        val bad = listOf(
            "ftp://calendar.example/x.ics", "not a url", "", "   ", "https://", "https://user:pass-$FEED_SECRET@calendar.example/x.ics",
            "https://169.254.169.254/latest/meta-data/$FEED_SECRET", "https://[fe80::1]/x-$FEED_SECRET.ics", "javascript:alert('$FEED_SECRET')",
        )
        bad.forEach { url ->
            val response = addFeed(url = url.replace("\"", ""))
            assertThat(response.status).describedAs(url).isEqualTo(400)
            assertThat(JsonPath.read<String>(response.contentAsString, "$.code")).describedAs(url).isEqualTo("INVALID_URL")
        }
        assertThat(call("POST", "/api/integrations/calendar/feeds", """{"label":"x"}""").status).isEqualTo(400)
        assertThat(call("POST", "/api/integrations/calendar/feeds", """{"label":"  ","url":"${feedUrl()}"}""").let { JsonPath.read<String>(it.contentAsString, "$.code") }).isEqualTo("INVALID_FORMAT")
        assertThat(call("POST", "/api/integrations/calendar/feeds", "not json").let { it.status }).isEqualTo(400)

        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM calendar_feed", Long::class.java)).isZero()
        assertNoSecrets(output)
    }

    @Test
    fun `deleting a feed is 204 and removes its intervals, an unknown or already deleted id is 404`() {
        stubFeed(workWeek)
        val id = feedId(addFeed())
        idle()
        assertThat(busyNow()).isNotEmpty()

        assertThat(call("DELETE", "/api/integrations/calendar/feeds/$id").status).isEqualTo(204)

        assertThat(busyNow()).isEmpty()
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM integration_secret", Long::class.java)).isZero()
        val again = call("DELETE", "/api/integrations/calendar/feeds/$id")
        assertThat(again.status).isEqualTo(404)
        assertThat(JsonPath.read<String>(again.contentAsString, "$.code")).isEqualTo("FEED_NOT_FOUND")
        assertThat(call("DELETE", "/api/integrations/calendar/feeds/424242").status).isEqualTo(404)
        assertThat(call("DELETE", "/api/integrations/calendar/feeds/abc").status).isEqualTo(400)
    }

    @Test
    fun `a 404 from the calendar host is HTTP_404, other statuses carry their number`() {
        stubFeed(workWeek)
        val id = feedId(addFeed())
        idle()

        fun codeAfter(status: Int): String? {
            server.resetAll()
            server.stubFor(get(urlPathEqualTo("/calendar/work-$FEED_SECRET.ics")).willReturn(aResponse().withStatus(status)))
            integrations.refreshFeed(testUser(), id)
            return JsonPath.read(overview(), "$.calendar.feeds[0].errorCode")
        }

        assertThat(codeAfter(404)).isEqualTo("HTTP_404")
        assertThat(codeAfter(401)).isEqualTo("HTTP_401")
        assertThat(codeAfter(500)).isEqualTo("HTTP_500")
        assertThat(JsonPath.read<String>(overview(), "$.calendar.feeds[0].status")).isEqualTo("FAILED")
    }

    @Test
    fun `something that is not a calendar is NOT_ICS`() {
        stubFeed("<html><body>Please sign in</body></html>")

        addFeed()
        idle()

        assertThat(JsonPath.read<String>(overview(), "$.calendar.feeds[0].status")).isEqualTo("FAILED")
        assertThat(JsonPath.read<String>(overview(), "$.calendar.feeds[0].errorCode")).isEqualTo("NOT_ICS")
    }

    @Test
    fun `a calendar over 5 MB is TOO_LARGE`() {
        // The size is declared, as real calendar hosts do, so the refusal comes from the headers and never races the 1 s
        // test fetch timeout with a 5 MB streamed body (a slow CI runner turned that into UNREACHABLE).
        val body = ics(vevent("a", "DTSTART:20261201T090000Z", "DTEND:20261201T100000Z", "DESCRIPTION:" + "x".repeat(5 * 1024 * 1024)))
        server.stubFor(
            get(urlPathEqualTo("/calendar/work-$FEED_SECRET.ics")).willReturn(
                aResponse().withHeader("Content-Length", body.toByteArray().size.toString()).withBody(body),
            ),
        )

        addFeed()
        idle()

        assertThat(JsonPath.read<String>(overview(), "$.calendar.feeds[0].errorCode")).isEqualTo("TOO_LARGE")
        assertThat(busyNow()).isEmpty()
    }

    @Test
    fun `a calendar host that answers too slowly or not at all is UNREACHABLE`() {
        server.stubFor(get(urlPathEqualTo("/calendar/slow-$FEED_SECRET.ics")).willReturn(aResponse().withFixedDelay(5000).withBody(workWeek)))
        addFeed("slow", feedUrl("slow"))
        addFeed("closed", "http://127.0.0.1:1/calendar/closed-$FEED_SECRET.ics")
        idle()

        assertThat(JsonPath.read<List<String>>(overview(), "$.calendar.feeds[*].errorCode")).containsExactly("UNREACHABLE", "UNREACHABLE")
    }

    @Test
    fun `a redirect to another host is refused and its target is never fetched`() {
        server.stubFor(
            get(urlPathEqualTo("/calendar/work-$FEED_SECRET.ics")).willReturn(
                aResponse().withStatus(302).withHeader("Location", "http://127.1:${server.port()}/elsewhere.ics"),
            ),
        )
        server.stubFor(get(urlPathEqualTo("/elsewhere.ics")).willReturn(aResponse().withBody(workWeek)))

        addFeed()
        idle()

        assertThat(JsonPath.read<String>(overview(), "$.calendar.feeds[0].errorCode")).isEqualTo("UNREACHABLE")
        assertThat(busyNow()).isEmpty()
        server.verify(0, com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor(urlPathEqualTo("/elsewhere.ics")))
    }

    @Test
    fun `a redirect on the same host is followed`() {
        server.stubFor(get(urlPathEqualTo("/calendar/work-$FEED_SECRET.ics")).willReturn(aResponse().withStatus(301).withHeader("Location", "/calendar/moved.ics")))
        server.stubFor(get(urlPathEqualTo("/calendar/moved.ics")).willReturn(aResponse().withBody(workWeek)))

        addFeed()
        idle()

        assertThat(JsonPath.read<String>(overview(), "$.calendar.feeds[0].status")).isEqualTo("OK")
        assertThat(busyNow()).hasSize(2)
    }

    @Test
    fun `a failing fetch keeps the last good intervals and the last good time`() {
        stubFeed(workWeek)
        val id = feedId(addFeed())
        idle()
        val before = busyNow()

        server.resetAll()
        server.stubFor(get(urlPathEqualTo("/calendar/work-$FEED_SECRET.ics")).willReturn(aResponse().withStatus(503)))
        integrations.refreshFeed(testUser(), id)

        val feed = JsonPath.parse(overview()).read<Map<String, Any?>>("$.calendar.feeds[0]")
        assertThat(feed).containsEntry("status", "FAILED").containsEntry("errorCode", "HTTP_503").containsEntry("lastFetchedAt", "2026-11-29T10:00:00Z")
        assertThat(busyNow()).isEqualTo(before)

        stubFeed(ics(vevent("n", "DTSTART:20261210T090000Z", "DTEND:20261210T100000Z")))
        integrations.refreshFeed(testUser(), id)
        assertThat(busyNow().map { it.start }).describedAs("a good fetch replaces them").containsExactly(Instant.parse("2026-12-10T09:00:00Z"))
        assertThat(JsonPath.read<String>(overview(), "$.calendar.feeds[0].status")).isEqualTo("OK")
    }

    @Test
    fun `the timer refreshes every feed of the owner`() {
        stubFeed(workWeek)
        addFeed()
        idle()
        postgres.owner.update("DELETE FROM calendar_busy")
        assertThat(busyNow()).isEmpty()

        scheduler.refreshCalendars()
        idle()

        assertThat(busyNow()).hasSize(2)
    }

    @Test
    fun `a feed whose secret no longer opens is RELINK, the host is not contacted, and the other feeds are still fetched`() {
        stubFeed(workWeek)
        val broken = feedId(addFeed("Kapot"))
        idle()
        server.resetRequests()
        // The key changed: the first feed's secret does not authenticate any more (R22).
        postgres.owner.update("UPDATE integration_secret SET ciphertext = ? WHERE ref = (SELECT secret_ref FROM calendar_feed WHERE id = ?)", ByteArray(24), broken)
        stubFeed(workWeek, "other")
        addFeed("Ander", feedUrl("other"))
        idle()
        server.resetRequests()

        integrations.refreshAllFeeds(testUser())

        val feeds = JsonPath.parse(overview())
        assertThat(feeds.read<String>("$.calendar.feeds[0].status")).isEqualTo("FAILED")
        assertThat(feeds.read<String>("$.calendar.feeds[0].errorCode")).isEqualTo("RELINK")
        assertThat(feeds.read<String>("$.calendar.feeds[1].status")).isEqualTo("OK")
        assertThat(server.allServeEvents.map { it.request.url }).describedAs("only the readable feed was requested").hasSize(1)
    }

    @Test
    fun `an interrupt while refreshing records nothing and stops the loop`() {
        stubFeed(workWeek)
        val first = feedId(addFeed("Een"))
        stubFeed(workWeek, "two")
        addFeed("Twee", feedUrl("two"))
        idle()
        server.resetRequests()
        try {
            Thread.currentThread().interrupt()
            integrations.refreshFeed(testUser(), first)
            integrations.refreshAllFeeds(testUser())
        } finally {
            assertThat(Thread.interrupted()).describedAs("the flag was kept").isTrue()
        }

        val feeds = JsonPath.parse(overview())
        assertThat(feeds.read<List<String>>("$.calendar.feeds[*].status")).containsExactly("OK", "OK")
        assertThat(feeds.read<List<String?>>("$.calendar.feeds[*].errorCode")).containsExactly(null, null)
        assertThat(server.allServeEvents).isEmpty()
    }

    @Test
    fun `a calendar with more busy intervals than the cap is TOO_LARGE and the last good intervals stay`() {
        stubFeed(ics(vevent("n", "DTSTART:20261210T090000Z", "DTEND:20261210T100000Z")))
        val id = feedId(addFeed())
        idle()
        val base = Instant.parse("2026-12-02T00:00:00Z")
        stubFeed(ics(*(0..5000).map { i -> vevent("e$i", "DTSTART:${stamp(base.plusSeconds(i * 60L))}", "DTEND:${stamp(base.plusSeconds(i * 60L + 30))}") }.toTypedArray()))

        integrations.refreshFeed(testUser(), id)

        assertThat(JsonPath.read<String>(overview(), "$.calendar.feeds[0].errorCode")).isEqualTo("TOO_LARGE")
        assertThat(busyNow().map { it.start }).containsExactly(Instant.parse("2026-12-10T09:00:00Z"))
    }

    private fun stamp(at: Instant) = java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC).format(at)

    // ------------------------------------------------------------------------------------------------ Mealie

    @Test
    fun `a Mealie token that no longer opens is RELINK and Mealie is not contacted`() {
        stubMealieOk()
        call("PUT", "/api/integrations/mealie", mealieJson())
        idle()
        postgres.owner.update("UPDATE integration_secret SET ciphertext = ? WHERE kind = 'MEALIE_TOKEN'", ByteArray(24))
        server.resetRequests()

        integrations.refreshRecipes(testUser())

        val mealie = JsonPath.parse(overview())
        assertThat(mealie.read<String>("$.mealie.status")).isEqualTo("FAILED")
        assertThat(mealie.read<String>("$.mealie.errorCode")).isEqualTo("RELINK")
        assertThat(server.allServeEvents).isEmpty()
    }

    @Test
    fun `replacing or unlinking Mealie leaves no old token behind, not even an orphan from an earlier race`() {
        stubMealieOk()
        call("PUT", "/api/integrations/mealie", mealieJson())
        idle()
        postgres.owner.update(
            "INSERT INTO integration_secret (user_id, ref, kind, nonce, ciphertext, created_at) VALUES (?, 'orphan', 'MEALIE_TOKEN', ?, ?, now())",
            testUser().value, ByteArray(12), ByteArray(4),
        )
        val tokens = { postgres.owner.queryForList("SELECT ref FROM integration_secret WHERE kind = 'MEALIE_TOKEN'", String::class.java) }
        assertThat(tokens()).hasSize(2)

        call("PUT", "/api/integrations/mealie", mealieJson(token = "second-token"))
        idle()
        assertThat(tokens()).describedAs("only the new token").hasSize(1).doesNotContain("orphan")

        call("DELETE", "/api/integrations/mealie")
        assertThat(tokens()).isEmpty()
    }

    @Test
    fun `a 200 that is not a Mealie user object is not a valid token check`() {
        server.stubFor(get(urlPathEqualTo("/api/users/self")).willReturn(aResponse().withBody("<html>catch-all</html>")))

        val response = call("PUT", "/api/integrations/mealie", mealieJson())

        assertThat(response.status).isEqualTo(502)
        assertThat(JsonPath.read<String>(response.contentAsString, "$.code")).isEqualTo("MEALIE_UNREACHABLE")
    }

    @Test
    fun `linking Mealie answers 200 pending, validates the token, then fetches the recipes with their calories`(output: CapturedOutput) {
        stubMealieOk(
            listOf(
                recipePage(1, 2, recipe("r1", "Linzensoep", """{"calories":"320"}""", """[{"name":"soep"}]"""), recipe("r2", "Hutspot")),
                recipePage(2, 2, recipe("r3", "Erwtensoep", """{"calories":410}""")),
            ),
        )

        val response = call("PUT", "/api/integrations/mealie", mealieJson())

        assertThat(response.status).isEqualTo(200)
        val json = JsonPath.parse(response.contentAsString)
        assertThat(json.read<Map<String, Any?>>("$")).containsOnlyKeys("configured", "baseUrl", "status", "errorCode", "recipeCount", "lastFetchedAt")
        assertThat(json.read<Boolean>("$.configured")).isTrue()
        assertThat(json.read<String>("$.baseUrl")).isEqualTo(server.loopbackUrl)
        assertThat(json.read<String>("$.status")).isEqualTo("PENDING")
        assertThat(json.read<Any?>("$.recipeCount")).isNull()

        idle()
        val mealie = JsonPath.parse(overview()).read<Map<String, Any?>>("$.mealie")
        assertThat(mealie).containsEntry("status", "OK").containsEntry("recipeCount", 3).containsEntry("lastFetchedAt", "2026-11-29T10:00:00Z").containsEntry("errorCode", null)
        val recipes = recipeQueries.recipes(testUser()).associateBy { it.name }
        assertThat(recipes.getValue("Linzensoep").kcalPerServing).isEqualTo(320.0)
        assertThat(recipes.getValue("Linzensoep").tags).containsExactly("soep")
        assertThat(recipes.getValue("Hutspot").kcalPerServing).isNull()
        assertThat(recipes.getValue("Erwtensoep").kcalPerServing).isEqualTo(410.0)
        val ids = recipes.getValue("Linzensoep").id
        assertThat(recipeQueries.recipes(testUser(), listOf(ids, "gone")).map { it.name }).describedAs("only the asked ids, unknown ones absent").containsExactly("Linzensoep")
        assertThat(recipeQueries.recipes(testUser(), emptyList())).isEmpty()
        assertThat(postgres.owner.queryForObject("SELECT encode(ciphertext, 'escape') FROM integration_secret", String::class.java)).doesNotContain(MEALIE_SECRET)
        assertThat(postgres.owner.queryForList("SELECT row_to_json(t)::text FROM mealie_connection t", String::class.java).joinToString()).doesNotContain(MEALIE_SECRET)
        assertNoSecrets(output)
    }

    @Test
    fun `a token Mealie rejects is 422 MEALIE_TOKEN_REJECTED for 401 and 403, and nothing is stored`(output: CapturedOutput) {
        listOf(401, 403).forEach { status ->
            server.resetAll()
            server.stubFor(get(urlPathEqualTo("/api/users/self")).willReturn(aResponse().withStatus(status).withBody("""{"detail":"$MEALIE_SECRET"}""")))

            val response = call("PUT", "/api/integrations/mealie", mealieJson())

            assertThat(response.status).describedAs("$status").isEqualTo(422)
            assertThat(JsonPath.read<String>(response.contentAsString, "$.code")).isEqualTo("MEALIE_TOKEN_REJECTED")
        }
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM mealie_connection", Long::class.java)).isZero()
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM integration_secret", Long::class.java)).isZero()
        assertNoSecrets(output)
    }

    @Test
    fun `a Mealie that cannot be reached is 502 MEALIE_UNREACHABLE for 5xx, a timeout, a closed port and a wrong path`(output: CapturedOutput) {
        server.stubFor(get(urlPathEqualTo("/api/users/self")).willReturn(aResponse().withStatus(500)))
        assertThat(call("PUT", "/api/integrations/mealie", mealieJson()).status).isEqualTo(502)

        server.resetAll()
        server.stubFor(get(urlPathEqualTo("/api/users/self")).willReturn(aResponse().withStatus(503)))
        assertThat(call("PUT", "/api/integrations/mealie", mealieJson()).status).isEqualTo(502)

        server.resetAll()
        server.stubFor(get(urlPathEqualTo("/api/users/self")).willReturn(aResponse().withFixedDelay(5000)))
        val timeout = call("PUT", "/api/integrations/mealie", mealieJson())
        assertThat(timeout.status).isEqualTo(502)
        assertThat(JsonPath.read<String>(timeout.contentAsString, "$.code")).isEqualTo("MEALIE_UNREACHABLE")

        val closed = call("PUT", "/api/integrations/mealie", mealieJson(CLOSED_LOOPBACK_URL))
        assertThat(closed.status).isEqualTo(502)

        server.resetAll() // nothing stubbed: WireMock answers 404 for /api/users/self
        assertThat(call("PUT", "/api/integrations/mealie", mealieJson()).status).isEqualTo(502)

        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM mealie_connection", Long::class.java)).isZero()
        assertNoSecrets(output)
    }

    @Test
    fun `an invalid address is 400 INVALID_URL, also none at all when the server has no default, and a missing token 400`(output: CapturedOutput) {
        listOf("ftp://mealie.example", "not a url", "http://u:p@mealie.example", "http://mealie.example/?token=$MEALIE_SECRET", "http://169.254.169.254", "").forEach { base ->
            val response = call("PUT", "/api/integrations/mealie", mealieJson(base))
            assertThat(response.status).describedAs(base).isEqualTo(400)
            assertThat(JsonPath.read<String>(response.contentAsString, "$.code")).describedAs(base).isEqualTo("INVALID_URL")
        }
        val noDefault = call("PUT", "/api/integrations/mealie", """{"baseUrl":null,"token":"$MEALIE_SECRET"}""")
        assertThat(noDefault.status).isEqualTo(400)
        assertThat(JsonPath.read<String>(noDefault.contentAsString, "$.code")).isEqualTo("INVALID_URL")
        assertThat(call("PUT", "/api/integrations/mealie", """{"baseUrl":"${server.loopbackUrl}"}""").status).isEqualTo(400)
        assertThat(call("PUT", "/api/integrations/mealie", """{"baseUrl":"${server.loopbackUrl}","token":"  "}""").status).isEqualTo(400)
        assertThat(server.allServeEvents).describedAs("nothing was sent to Mealie").isEmpty()
        assertNoSecrets(output)
    }

    @Test
    fun `a failed recipe fetch keeps the cached recipes and shows FAILED with a code`() {
        stubMealieOk()
        call("PUT", "/api/integrations/mealie", mealieJson())
        idle()
        assertThat(recipeQueries.recipes(testUser())).hasSize(1)

        server.stubFor(get(urlPathEqualTo("/api/recipes")).willReturn(aResponse().withStatus(500)))
        integrations.refreshRecipes(testUser())

        val mealie = JsonPath.parse(overview()).read<Map<String, Any?>>("$.mealie")
        assertThat(mealie).containsEntry("status", "FAILED").containsEntry("errorCode", "HTTP_500").containsEntry("recipeCount", 1)
        assertThat(recipeQueries.recipes(testUser())).hasSize(1)
    }

    @Test
    fun `linking again replaces the token and the old one is gone, and unlinking is 204 also when nothing is linked`() {
        stubMealieOk()
        call("PUT", "/api/integrations/mealie", mealieJson())
        call("PUT", "/api/integrations/mealie", mealieJson(token = "second-token"))
        idle()

        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM integration_secret WHERE kind = 'MEALIE_TOKEN'", Long::class.java)).isEqualTo(1L)

        assertThat(call("DELETE", "/api/integrations/mealie").status).isEqualTo(204)
        assertThat(JsonPath.read<Boolean>(overview(), "$.mealie.configured")).isFalse()
        assertThat(recipeQueries.recipes(testUser())).isEmpty()
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM integration_secret", Long::class.java)).isZero()
        assertThat(call("DELETE", "/api/integrations/mealie").status).isEqualTo(204)
    }

    @Test
    fun `the meal plan writer creates and deletes entries in the user's Mealie with the user's token`() {
        stubMealieOk()
        call("PUT", "/api/integrations/mealie", mealieJson())
        idle()
        server.stubFor(post(urlPathEqualTo("/api/households/mealplans")).willReturn(aResponse().withBody("""{"id":55}""")))
        server.stubFor(delete(urlPathMatching("/api/households/mealplans/55")).willReturn(aResponse().withBody("{}")))

        val id = writer.createEntry(testUser(), java.time.LocalDate.parse("2026-12-01"), MealSlot.DINNER, "r1")
        writer.deleteEntry(testUser(), id)

        assertThat(id).isEqualTo("55")
        server.verify(postRequestedFor(urlPathEqualTo("/api/households/mealplans")).withHeader("Authorization", com.github.tomakehurst.wiremock.client.WireMock.equalTo("Bearer $MEALIE_SECRET")))
        server.verify(deleteRequestedFor(urlPathEqualTo("/api/households/mealplans/55")).withHeader("Authorization", com.github.tomakehurst.wiremock.client.WireMock.equalTo("Bearer $MEALIE_SECRET")))
    }

    @Test
    fun `the meal plan writer without a linked Mealie, or with one that is down, fails with a reason`() {
        assertThatThrownBy { writer.createEntry(testUser(), java.time.LocalDate.parse("2026-12-01"), MealSlot.DINNER, "r1") }
            .isInstanceOfSatisfying(MealieWriteException::class.java) { assertThat(it.reason).isEqualTo(MealieWriteException.Reason.NOT_CONFIGURED) }

        stubMealieOk()
        call("PUT", "/api/integrations/mealie", mealieJson())
        idle()
        server.stubFor(post(urlPathEqualTo("/api/households/mealplans")).willReturn(aResponse().withStatus(500)))
        assertThatThrownBy { writer.createEntry(testUser(), java.time.LocalDate.parse("2026-12-01"), MealSlot.DINNER, "r1") }
            .isInstanceOfSatisfying(MealieWriteException::class.java) {
                assertThat(it.reason).isEqualTo(MealieWriteException.Reason.UNREACHABLE)
                assertThat(it.message).doesNotContain(MEALIE_SECRET)
            }
    }

    @Test
    fun `the daily timer refreshes the recipes`() {
        stubMealieOk()
        call("PUT", "/api/integrations/mealie", mealieJson())
        idle()
        postgres.owner.update("DELETE FROM mealie_recipe")

        scheduler.refreshRecipes()
        idle()

        assertThat(recipeQueries.recipes(testUser())).hasSize(1)
    }

    // ------------------------------------------------------------------------------------------------ secrets

    @Test
    fun `no response body ever holds a link or a token, over the calls of this test and the captured log`(output: CapturedOutput) {
        stubFeed(workWeek)
        stubMealieOk()
        addFeed()
        call("PUT", "/api/integrations/mealie", mealieJson())
        idle()
        overview()
        addFeed(url = "https://169.254.169.254/$FEED_SECRET")
        call("PUT", "/api/integrations/mealie", mealieJson(token = "$MEALIE_SECRET-bad").replace("loopback", "x").replace(server.loopbackUrl, "ftp://x"))

        assertThat(bodies.joinToString("\n")).doesNotContain(FEED_SECRET, MEALIE_SECRET, "calendar/work")
        assertNoSecrets(output)
    }

    private fun assertNoSecrets(output: CapturedOutput) {
        assertThat(bodies.joinToString("\n")).doesNotContain(FEED_SECRET, MEALIE_SECRET)
        assertThat(output.all).doesNotContain(FEED_SECRET, MEALIE_SECRET, "$MEALIE_SECRET-bad", "second-token")
    }
}
