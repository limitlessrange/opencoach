package dev.garmincoach.stub

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper
import java.time.LocalDate

/** ADR 0006 section 1: the data is a pure function of (seed, date); the same day always looks the same. */
@org.junit.jupiter.api.Tag("scenario")
class StubDeterminismTest {
    private val windowStart = TODAY.minusDays(Scenarios.WINDOW_DAYS - 1)

    /** Everything the stub serves for the window, as raw bytes: every date endpoint, every activity detail and FIT download. */
    private fun everything(stub: StubHarness): Map<String, ByteArray> {
        val out = linkedMapOf<String, ByteArray>()
        val json = JsonMapper.builder().build()
        generateSequence(windowStart) { it.plusDays(27) }.takeWhile { !it.isAfter(TODAY) }.forEach { from ->
            val to = minOf(from.plusDays(26), TODAY)
            endpointsFor(from, to).forEach { out["${it.name} $from"] = stub.get(it.path).body }
            val search = stub.get(endpointsFor(from, to).single { it.name == "activities" }.path).text
            json.readTree(search).forEach { activity ->
                val id = activity.path("activityId").asLong()
                out["detail $id"] = stub.get("/activity-service/activity/$id").body
                out["fit $id"] = stub.get("/download-service/files/activity/$id", accept = "application/zip").body
            }
        }
        generateSequence(windowStart) { it.plusDays(1) }.takeWhile { !it.isAfter(TODAY) }.forEach { date ->
            perDayEndpointsFor(date).forEach { out["${it.name} $date"] = stub.get(it.path).body }
        }
        out["zones"] = stub.get(HEART_RATE_ZONES.path).body
        return out
    }

    @Test
    fun `the same seed and date give byte-identical responses, also from a second server`() {
        StubHarness(seed = 11).use { first ->
            StubHarness(seed = 11).use { second ->
                val a = everything(first)
                val b = everything(second)
                assertThat(a.keys).isEqualTo(b.keys)
                assertThat(a.values.sumOf { it.size }).isGreaterThan(1_000_000)
                a.forEach { (key, bytes) -> assertThat(b.getValue(key)).describedAs(key).isEqualTo(bytes) }
                // And again from the first server: no hidden state between requests.
                assertThat(everything(first)["daily heart rate $TODAY"]).isEqualTo(a["daily heart rate $TODAY"])
            }
        }
    }

    @Test
    fun `a different seed gives different values for every data stream`() {
        StubHarness(seed = 11).use { first ->
            StubHarness(seed = 12).use { second ->
                val a = everything(first)
                val b = everything(second)
                assertThat(a.keys).describedAs("same days, same shape").isEqualTo(b.keys)
                // Past days are complete, so each stream differs somewhere (a few days may coincide: the ranges are round).
                listOf("daily summaries", "sleep", "hrv", "body battery", "stress", "activities", "daily heart rate").forEach { stream ->
                    val keys = a.keys.filter { it.startsWith("$stream ") }
                    assertThat(keys.count { !a.getValue(it).contentEquals(b.getValue(it)) }).describedAs("$stream differing keys of ${keys.size}").isGreaterThan(keys.size / 2)
                }
            }
        }
    }

    @Test
    fun `the data does not depend on when the server started or how often it was asked`() {
        StubHarness().use { stub ->
            val day: LocalDate = TODAY.minusDays(10)
            val before = stub.get(endpointsFor(day, day).first().path).body
            repeat(3) { stub.get(endpointsFor(TODAY, TODAY).first().path) }
            assertThat(stub.get(endpointsFor(day, day).first().path).body).isEqualTo(before)
        }
    }
}
