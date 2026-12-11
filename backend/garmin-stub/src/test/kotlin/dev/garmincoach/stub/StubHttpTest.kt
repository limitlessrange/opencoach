package dev.garmincoach.stub

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import tools.jackson.databind.json.JsonMapper
import dev.garmincoach.garmin.ApiKeySupplier
import dev.garmincoach.garmin.GarminClientConfig
import dev.garmincoach.garmin.GarminPersonalApiClient
import java.net.URI
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.Base64

/** The HTTP behaviour the client relies on: token flow, auth, Accept, ranges, paging, unknown paths, the FIT download. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class StubHttpTest {
    private val stub = StubHarness()
    private val json = JsonMapper.builder().build()
    private val summaries = "/usersummary-service/v2/dailysummaries"
    private val search = "/activitylist-service/activities/search/activities"

    @AfterAll
    fun stopStub() = stub.close()

    @Test
    fun `any non-empty ApiKey gives an unsigned JWT that expires in 24 hours`() {
        val reply = stub.post(StubHarness.TOKEN_PATH, "ApiKey whatever")
        assertThat(reply.status).isEqualTo(200)
        val (header, payload, signature) = reply.text.trim().split('.', limit = 3)
        val decoder = Base64.getUrlDecoder()
        assertThat(json.readTree(decoder.decode(header)).path("alg").asString()).isEqualTo("none")
        assertThat(signature).isEmpty()
        assertThat(json.readTree(decoder.decode(payload)).path("exp").asLong()).isEqualTo(NOW.plusSeconds(24 * 3600).epochSecond)
    }

    @Test
    fun `an empty, missing or malformed ApiKey is refused with 401`() {
        listOf("ApiKey ", "ApiKey", "Bearer x", "").forEach {
            assertThat(stub.post(StubHarness.TOKEN_PATH, it).status).describedAs("'$it'").isEqualTo(401)
        }
        assertThat(stub.post(StubHarness.TOKEN_PATH, null).status).isEqualTo(401)
    }

    @Test
    fun `data endpoints need a valid unexpired bearer token`() {
        assertThat(stub.get("$summaries?startDate=$TODAY&endDate=$TODAY", bearer = null).status).isEqualTo(401)
        assertThat(stub.get("$summaries?startDate=$TODAY&endDate=$TODAY", bearer = "junk").status).isEqualTo(401)
        val expired = Jwt.issue(Instant.parse("2026-11-01T00:00:00Z"))
        assertThat(stub.get("$summaries?startDate=$TODAY&endDate=$TODAY", bearer = expired).status).isEqualTo(401)
    }

    @Test
    fun `unknown paths are 404 and a wrong method is 405`() {
        assertThat(stub.get("/nope").status).isEqualTo(404)
        assertThat(stub.get("/usersummary-service/v2/other").status).isEqualTo(404)
        assertThat(stub.get(StubHarness.TOKEN_PATH).status).isEqualTo(405)
        assertThat(stub.post(summaries, "ApiKey x").status).isEqualTo(405)
    }

    @Test
    fun `bad dates and ranges over the documented limits are 400`() {
        assertThat(stub.get("$summaries?startDate=nope&endDate=$TODAY").status).isEqualTo(400)
        assertThat(stub.get("$summaries?endDate=$TODAY").status).isEqualTo(400)
        assertThat(stub.get("$summaries?startDate=$TODAY&endDate=${TODAY.minusDays(1)}").status).describedAs("reversed").isEqualTo(400)
        assertThat(stub.get("$summaries?startDate=${TODAY.minusDays(366)}&endDate=$TODAY").status).describedAs("367 days").isEqualTo(400)
        assertThat(stub.get("$summaries?startDate=${TODAY.minusDays(365)}&endDate=$TODAY").status).describedAs("366 days").isEqualTo(200)
        val sleep = "/sleep-service/sleep/dailySleepSummariesByDate"
        assertThat(stub.get("$sleep?startDate=${TODAY.minusDays(31)}&endDate=$TODAY").status).describedAs("32 days").isEqualTo(400)
        assertThat(stub.get("$sleep?startDate=${TODAY.minusDays(30)}&endDate=$TODAY").status).describedAs("31 days").isEqualTo(200)
        assertThat(stub.get("/usersummary-service/stats/stress/daily/${TODAY.minusDays(28)}/$TODAY").status).describedAs("29 days").isEqualTo(400)
        assertThat(stub.get("/wellness-service/wellness/dailyHeartRate?date=31-12-2026").status).isEqualTo(400)
        assertThat(stub.get("$search?startDate=$TODAY&endDate=$TODAY&start=-1&limit=5").status).isEqualTo(400)
    }

    @Test
    fun `paging values that are not an Int are 400, not a silent default`() {
        listOf("limit=abc", "limit=", "limit=0", "limit=99999999999", "limit=1.5", "start=abc", "start=999999999999", "start=").forEach {
            val reply = stub.get("$search?startDate=$TODAY&endDate=$TODAY&$it")
            assertThat(reply.status).describedAs(it).isEqualTo(400)
            assertThat(json.readTree(reply.text).path("message").asString()).describedAs(it).isNotBlank()
        }
        assertThat(stub.get("$search?startDate=$TODAY&endDate=$TODAY&start=0&limit=5").status).isEqualTo(200)
    }

    @Test
    fun `a bug in a route is a generic 500 JSON message without a stack trace, not a dropped connection`() {
        stub.clock.failing = true
        try {
            val reply = stub.post(StubHarness.TOKEN_PATH, "ApiKey x")
            assertThat(reply.status).isEqualTo(500)
            assertThat(reply.text).isEqualTo("""{"message":"stub error"}""")
        } finally {
            stub.clock.failing = false
        }
        // The server keeps serving afterwards.
        assertThat(stub.post(StubHarness.TOKEN_PATH, "ApiKey x").status).isEqualTo(200)
    }

    @Test
    fun `HRV with no data in the range is 204 with an empty body and the real client reads it as no summaries`() {
        val outside = "/hrv-service/hrv/daily/${TODAY.minusDays(200)}/${TODAY.minusDays(190)}"
        val reply = stub.get(outside)
        assertThat(reply.status).isEqualTo(204)
        assertThat(reply.body).isEmpty()
        val client = GarminPersonalApiClient(
            GarminClientConfig(baseUrl = URI.create(stub.baseUrl), minRequestInterval = Duration.ZERO),
            ApiKeySupplier { "stub-key" },
            Clock.fixed(NOW, ZONE),
        )
        assertThat(client.hrvSummaries(TODAY.minusDays(200), TODAY.minusDays(190))).isEmpty()
        // A range with data stays a 200 wrapper.
        assertThat(stub.get("/hrv-service/hrv/daily/${TODAY.minusDays(3)}/$TODAY").status).isEqualTo(200)
    }

    @Test
    fun `the Accept header is honoured`() {
        val path = "$summaries?startDate=$TODAY&endDate=$TODAY"
        assertThat(stub.get(path, accept = null).status).isEqualTo(200)
        assertThat(stub.get(path, accept = "*/*").status).isEqualTo(200)
        assertThat(stub.get(path, accept = "text/html").status).isEqualTo(406)
        val file = "/download-service/files/activity/${anyActivityId()}"
        assertThat(stub.get(file, accept = "application/zip, application/x-zip-compressed, application/octet-stream").status).isEqualTo(200)
        assertThat(stub.get(file, accept = "application/json").status).isEqualTo(406)
    }

    @Test
    fun `activity search pages by offset and limit, newest first, and ends with an empty page`() {
        val from = TODAY.minusDays(60)
        fun page(offset: Int, limit: Int, order: String = "desc") =
            json.readTree(stub.get("$search?startDate=$from&endDate=$TODAY&start=$offset&limit=$limit&sortOrder=$order").text).toList().map { it.path("activityId").asLong() }
        val all = page(0, 100)
        assertThat(all.size).isGreaterThan(10)
        assertThat(all).doesNotHaveDuplicates().isSortedAccordingTo(Comparator.reverseOrder())
        assertThat(page(0, 5) + page(5, 5) + page(10, all.size - 10)).isEqualTo(all)
        assertThat(page(all.size, 5)).isEmpty()
        assertThat(page(0, 100, "asc")).isEqualTo(all.reversed())
        // The window of dates filters on the local start date, inclusive.
        val day = json.readTree(stub.get("$search?startDate=${TODAY.minusDays(2)}&endDate=${TODAY.minusDays(2)}").text)
        assertThat(day.toList().map { it.path("startTimeLocal").asString().take(10) }).allMatch { it == TODAY.minusDays(2).toString() }
    }

    @Test
    fun `the FIT download is a ZIP with one FIT file, and unknown or unavailable activities are 404`() {
        val id = anyActivityId()
        val reply = stub.get("/download-service/files/activity/$id", accept = "application/zip")
        assertThat(reply.status).isEqualTo(200)
        val entries = java.util.zip.ZipInputStream(reply.body.inputStream()).use { zip -> generateSequence { zip.nextEntry }.map { it.name }.toList() }
        assertThat(entries).containsExactly("${id}_ACTIVITY.fit")
        assertThat(stub.get("/download-service/files/activity/12345", accept = "application/zip").status).isEqualTo(404)
        assertThat(stub.get("/activity-service/activity/12345").status).isEqualTo(404)
        assertThat(stub.get("/activity-service/activity/abc").status).isEqualTo(400)
        // An activity id of the gap week (no data) and of the future do not exist.
        assertThat(stub.get("/activity-service/activity/${ActivityPlan.idOf(TODAY.minusDays(57), 0)}").status).isEqualTo(404)
        assertThat(stub.get("/activity-service/activity/${ActivityPlan.idOf(TODAY.plusDays(2), 0)}").status).isEqualTo(404)
    }

    private fun anyActivityId(): Long =
        json.readTree(stub.get("$search?startDate=${TODAY.minusDays(30)}&endDate=$TODAY").text).first().path("activityId").asLong()
}
