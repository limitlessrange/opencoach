package dev.opencoach.mobile.ui.snapshot

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.state.AuthState
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.util.TimeZone
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * #355 in pictures: a moment logged 25 minutes before "now" does not cover the "now" dot (ADR 0034 section 20.14 "The chart", "The now dot"); its marker
 * stands beside the line with its stem. A snapshot only proves that the state renders; the placing stands in `EnergyNowMarkerTest`. Run with
 * `:mobile-ui:snapshots --tests '*EnergyNowMarkerSnapshot*'`; PNGs in ui/build/snapshots/energy-now-marker/<state>/.
 */
class EnergyNowMarkerSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val energyOff = "\"energy\" : {\n    \"on\" : false,\n    \"why\" : null,\n    \"consent\" : \"NONE\"\n  }"
    private val energyOn = "\"energy\" : {\n    \"on\" : true,\n    \"why\" : null,\n    \"consent\" : \"CURRENT\"\n  }"
    private val allOn = read("adr33-functions-all-on")
    private val functionsEnergyOn = allOn.replace(energyOff, energyOn).also { assertNotEquals(allOn, it) }
    private val display = """{"largeText":false,"startScreen":"ENERGY","storedStartScreen":"ENERGY"}"""
    private val variants = listOf(Variant("iphone-light", 393, 1700), Variant("iphone-ax5", 393, 6000, ax5 = true))

    private var zone: TimeZone? = null
    @BeforeTest fun pinZone() { zone = TimeZone.getDefault(); TimeZone.setDefault(TimeZone.getTimeZone("Europe/Amsterdam")) }
    @AfterTest fun restore() { zone?.let { TimeZone.setDefault(it) } }

    /** The day of the fixture (now = 13:30Z) with its one moment 25 minutes before now (13:05Z) and no questions. */
    private fun dayWithMomentBeforeNow(): String {
        val o = ApiJson.parseToJsonElement(read("adr34-energy-day-questions")).jsonObject
        val moments = o.getValue("moments").jsonArray.map { m -> JsonObject(m.jsonObject + ("at" to JsonPrimitive("2026-12-07T13:05:00Z"))) }
        return JsonObject(o + ("moments" to JsonArray(moments)) + ("questions" to JsonArray(emptyList()))).toString()
    }

    @Test
    fun `a moment 25 minutes before now keeps its marker off the now dot`() {
        val files = Snapshots.render(
            "energy-now-marker/moment-before-now", "energy", variants, auth = AuthState.Ready, today = "2026-12-07",
            routes = mapOf("/api/functions" to functionsEnergyOn, "/api/display" to display, "/api/energy/day" to dayWithMomentBeforeNow(), "/api/energy/categories" to read("adr34-energy-categories")),
        )
        assertTrue(files.all { it.length() > 10_000 }, files.map { "${it.parentFile.name}/${it.name}=${it.length()}" }.toString())
    }
}
