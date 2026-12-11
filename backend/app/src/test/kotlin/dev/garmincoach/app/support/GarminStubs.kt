package dev.garmincoach.app.support

import com.garmin.fit.DateTime
import com.garmin.fit.FileEncoder
import com.garmin.fit.FileIdMesg
import com.garmin.fit.Fit
import com.garmin.fit.Manufacturer
import com.garmin.fit.RecordMesg
import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.matching
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.time.Instant
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

const val TOKEN_PATH = "/personalapitoken-service/personal-api/personal-api-key/token"

/** Path patterns (ignoring dates and ids) of every endpoint the client calls, with the fixture each one serves. */
val FIXTURE_ENDPOINTS: List<Pair<String, String>> = listOf(
    "/usersummary-service/v2/dailysummaries" to "daily-summaries.json",
    "/sleep-service/sleep/dailySleepSummariesByDate" to "sleep-summaries.json",
    "/hrv-service/hrv/daily/[^/]+/[^/]+" to "hrv-summaries.json",
    "/wellness-service/wellness/bodyBattery/reports/daily" to "body-battery.json",
    "/usersummary-service/stats/stress/daily/[^/]+/[^/]+" to "daily-stress.json",
    "/metrics-service/metrics/maxmet/daily/[^/]+/[^/]+" to "vo2max.json",
    "/weight-service/weight/range/[^/]+/[^/]+" to "weight-range.json",
    "/goal-service/goal/user/effective/weightgoal/[^/]+/[^/]+" to "weight-goal.json",
    // ADR 0022: a day with a food log (the fixture's own date) and, listed AFTER the catch-all so that it wins, every other day
    // empty. One log per day would move the same logIds between days on every re-fetch.
    "/nutrition-service/food/logs/[^/]+" to "food-log-empty.json",
    "/nutrition-service/food/logs/2026-11-16" to "food-log.json",
    "/wellness-service/wellness/dailyHeartRate" to "daily-heart-rate.json",
    "/fitnessage-service/fitnessage/v2/[^/]+" to "fitness-age.json",
    "/biometric-service/heartRateZones/v2" to "heart-rate-zones.json",
    "/activitylist-service/activities/search/activities" to "activities-search.json",
    "/activity-service/activity/\\d+" to "activity-detail.json",
)

const val FILE_PATH_PATTERN = "/download-service/files/activity/\\d+"

fun garminFixture(name: String): String =
    (object {}.javaClass.getResourceAsStream("/garmin/$name") ?: error("Missing fixture $name"))
        .use { String(it.readAllBytes(), Charsets.UTF_8) }

/** An unsigned JWT-shaped token (`header.payload.`) with the given `exp` claim. */
fun unsignedJwt(expiresAt: Instant): String {
    val encoder = Base64.getUrlEncoder().withoutPadding()
    fun part(json: String) = encoder.encodeToString(json.toByteArray())
    return "${part("""{"alg":"none","typ":"JWT"}""")}.${part("""{"exp":${expiresAt.epochSecond}}""")}."
}

fun WireMockServer.stubToken(expiresAt: Instant = Instant.now().plusSeconds(10L * 365 * 24 * 3600)) {
    stubFor(post(urlPathEqualTo(TOKEN_PATH)).willReturn(aResponse().withBody(unsignedJwt(expiresAt))))
}

fun WireMockServer.stubFixtures() {
    FIXTURE_ENDPOINTS.forEach { (pattern, fixture) ->
        stubFor(
            get(urlPathMatching(pattern))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(garminFixture(fixture))),
        )
    }
    stubActivitySearchEnd()
}

/** Like the real API, the activity search is exhausted past the first page: any `start` offset above 0 is empty. */
private fun WireMockServer.stubActivitySearchEnd() {
    stubFor(
        get(urlPathEqualTo("/activitylist-service/activities/search/activities"))
            .withQueryParam("start", matching("[1-9][0-9]*"))
            .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("[]")),
    )
}

fun WireMockServer.stubActivityFile(zip: ByteArray = activityZip()) {
    stubFor(get(urlPathMatching(FILE_PATH_PATTERN)).willReturn(aResponse().withHeader("Content-Type", "application/zip").withBody(zip)))
}

val FIT_START: Instant = Instant.parse("2026-11-16T06:30:12Z")
val FIT_BPMS = listOf(100, 110, 120, 130, 140)

/** A real FIT file written with the official SDK encoder: one `record` per bpm, one second apart. */
fun fitFile(start: Instant = FIT_START, bpms: List<Int> = FIT_BPMS): ByteArray {
    val file = Files.createTempFile("activity", ".fit")
    try {
        val encoder = FileEncoder(file.toFile(), Fit.ProtocolVersion.V2_0)
        encoder.write(
            FileIdMesg().apply {
                type = com.garmin.fit.File.ACTIVITY
                manufacturer = Manufacturer.GARMIN
                product = 1
                timeCreated = DateTime(java.util.Date.from(start))
            },
        )
        bpms.forEachIndexed { i, bpm ->
            encoder.write(
                RecordMesg().apply {
                    timestamp = DateTime(java.util.Date.from(start.plusSeconds(i.toLong())))
                    heartRate = bpm.toShort()
                },
            )
        }
        encoder.close()
        return Files.readAllBytes(file)
    } finally {
        Files.deleteIfExists(file)
    }
}

fun activityZip(fit: ByteArray = fitFile()): ByteArray {
    val out = ByteArrayOutputStream()
    ZipOutputStream(out).use { zip ->
        zip.putNextEntry(ZipEntry("activity.fit"))
        zip.write(fit)
        zip.closeEntry()
    }
    return out.toByteArray()
}
