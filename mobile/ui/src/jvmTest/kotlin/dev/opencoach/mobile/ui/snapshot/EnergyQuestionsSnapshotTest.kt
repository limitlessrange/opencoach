package dev.opencoach.mobile.ui.snapshot

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.ui.AppHost
import dev.opencoach.mobile.ui.screens.energy.DayTags
import dev.opencoach.mobile.ui.screens.energy.EnergyStart
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.util.TimeZone
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Part 1 of brief 339-E in pictures: the questions in Energie (ADR 0034 section 20.14): the dots in the chart, the rows between the moments, the line
 * in the question's place, the failure in the row, Gisteren, and the plain question sheet. A snapshot only proves that the state renders; what the
 * screen decides stands in `EnergyListPlanTest` and `EnergyQuestionsUiTest`. Run with `:mobile-ui:snapshots --tests '*EnergyQuestionsSnapshot*'`;
 * PNGs in ui/build/snapshots/energy-questions/<state>/.
 */
class EnergyQuestionsSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()

    private val energyOff = "\"energy\" : {\n    \"on\" : false,\n    \"why\" : null,\n    \"consent\" : \"NONE\"\n  }"
    private val energyOn = "\"energy\" : {\n    \"on\" : true,\n    \"why\" : null,\n    \"consent\" : \"CURRENT\"\n  }"
    private val allOn = read("adr33-functions-all-on")
    private val functionsEnergyOn = allOn.replace(energyOff, energyOn).also { assertNotEquals(allOn, it) }
    private val display = """{"largeText":false,"startScreen":"ENERGY","storedStartScreen":"ENERGY"}"""
    private val categories = read("adr34-energy-categories")
    private val q1 = "0b7e4c1a-6f52-4d38-8a90-1c3e5d7f9b01"
    private val q2 = "0b7e4c1a-6f52-4d38-8a90-1c3e5d7f9b02"

    private val full = listOf(
        Variant("iphone-light", 393, 1700),
        Variant("iphone-dark", 393, 1700, dark = true),
        Variant("iphone-large-light", 393, 3600, large = true),
        Variant("iphone-large-dark", 393, 3600, dark = true, large = true),
        Variant("iphone-ax5", 393, 6000, ax5 = true),
        Variant("ipad-light", 1180, 1000),
    )
    private val few = listOf(Variant("iphone-light", 393, 1700), Variant("iphone-dark", 393, 1700, dark = true), Variant("iphone-ax5", 393, 6000, ax5 = true))
    private val sheet = listOf(
        Variant("iphone-light", 393, 852), Variant("iphone-dark", 393, 852, dark = true), Variant("iphone-large-light", 393, 852, large = true),
        Variant("iphone-ax5", 393, 852, ax5 = true), Variant("ipad-light", 1180, 820),
    )
    private val sheetLarge = listOf(Variant("iphone-large-light", 393, 852, large = true))
    private fun own(n: Int) = """{"fixed":["VISIT","GROCERIES","THERAPY","NAP","REST","SCREEN"],"own":[${(1..n).joinToString(",") { """{"id":$it,"name":"Activiteit $it","icon":"STAR"}""" }}],"ownMax":5}"""

    private var zone: TimeZone? = null
    @BeforeTest fun pinZone() { zone = TimeZone.getDefault(); TimeZone.setDefault(TimeZone.getTimeZone("Europe/Amsterdam")) }
    @AfterTest fun restore() { zone?.let { TimeZone.setDefault(it) }; EnergyStart.sheet = null }

    private fun check(files: List<File>) = assertTrue(files.all { it.length() > 10_000 }, files.map { "${it.parentFile.name}/${it.name}=${it.length()}" }.toString())

    /** The questions fixture with only the named questions. */
    private fun dayWith(vararg keep: String): String {
        val o = ApiJson.parseToJsonElement(read("adr34-energy-day-questions")).jsonObject
        val qs = o.getValue("questions").jsonArray.filter { it.jsonObject.getValue("id").jsonPrimitive.content in keep }
        return JsonObject(o + ("questions" to JsonArray(qs))).toString()
    }

    private fun shot(
        state: String, day: String = read("adr34-energy-day-questions"), v: List<Variant> = full, extra: Map<String, String> = emptyMap(), server: Map<String, String>? = null, detail: String? = null,
        start: String? = null, tag: String? = null, ready: ((AppHost) -> Boolean)? = null, cats: String = categories, toEnd: Boolean = false,
    ) {
        EnergyStart.sheet = start
        check(
            Snapshots.render(
                "energy-questions/$state", "energy", v, auth = AuthState.Ready, today = "2026-12-07", detail = detail,
                routes = server ?: (mapOf("/api/functions" to functionsEnergyOn, "/api/display" to display, "/api/energy/day" to day, "/api/energy/categories" to cats) + extra),
                ready = ready, onScreenTag = tag, toEnd = toEnd,
            ),
        )
    }

    /** Acts once the day is on the store (the screen listens for the questions through it), then waits until [done] holds. */
    private fun after(act: (AppHost) -> Unit, done: (AppHost) -> Boolean): (AppHost) -> Boolean {
        // one host per variant: each acts once
        val acted = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<AppHost, Boolean>())
        return { h ->
            val s = h.stores.energyDay
            if (h !in acted && s.questions.value.isNotEmpty()) { acted += h; act(h) }
            h in acted && done(h)
        }
    }

    @Test fun `two questions as dots and rows`() = shot("two")

    @Test fun `one question as a dot and a row`() = shot("one", dayWith(q2), few)

    /** The server of the shots after "Niets bijzonders": the question is put aside, so the next read of the day no longer holds it. */
    private fun serverAfterNothing(): Map<String, String> {
        val put = "PUT /api/energy/questions/$q1/nothing"
        return object : HashMap<String, String>() {
            private val asked = java.util.concurrent.atomic.AtomicBoolean(false)
            override fun get(key: String): String? {
                // every variant starts a new host that asks for the functions first: its server starts with the question still open
                if (key == "/api/functions") asked.set(false)
                if (key == put) asked.set(true)
                return if (key == "/api/energy/day" && asked.get()) dayWith(q2) else super.get(key)
            }
        }.also {
            it["/api/functions"] = functionsEnergyOn; it["/api/display"] = display; it["/api/energy/day"] = dayWith(q1, q2)
            it["/api/energy/categories"] = categories; it[put] = "204 "
        }
    }

    @Test fun `Niets bijzonders puts a line in the place of the row`() = shot(
        "nothing-line", dayWith(q1, q2), few,
        server = serverAfterNothing(),
        ready = after({ h -> h.stores.energyDay.answerNothing(h.stores.energyDay.questions.value.first { it.id == q1 }) }, { h -> h.stores.energyDay.result.value != null }),
        tag = DayTags.Q_LINE,
    )

    @Test fun `a failed answer leaves the failure in the row`() = shot(
        "failed", dayWith(q1, q2), few,
        extra = mapOf("PUT /api/energy/questions/$q1/nothing" to "500 {}"),
        ready = after({ h -> h.stores.energyDay.answerNothing(h.stores.energyDay.questions.value.first { it.id == q1 }) }, { h -> h.stores.energyDay.failures.value.isNotEmpty() }),
        tag = DayTags.Q_FAIL,
    )

    @Test fun `Gisteren with a question`() = shot("yesterday", read("adr34-energy-day-questions"), few, detail = "yesterday:2026-12-07")

    /** The day of the fixture with no line points from 10:00Z to 12:59Z: the question of 12:00 local stands in a data gap, its dot on the base line with the stem from it. */
    private fun dayWithGap(): String {
        val o = ApiJson.parseToJsonElement(dayWith(q1, q2)).jsonObject
        val curve = o.getValue("curve").jsonObject
        val points = curve.getValue("points").jsonArray.filter { p -> p.jsonObject.getValue("at").jsonPrimitive.content.substring(11, 13).toInt() !in 10..12 }
        return JsonObject(o + ("curve" to JsonObject(curve + ("points" to JsonArray(points))))).toString()
    }

    @Test fun `Gisteren with a question in a data gap`() = shot("yesterday-gap", dayWithGap(), few, detail = "yesterday:2026-12-07")

    @Test fun `the sheet of a question`() = shot("sheet", dayWith(q2), sheet, start = "question:$q2", tag = DayTags.Q_SHEET)

    /** Five own activities: no add tile and no limit line; at large text the grid is longer than the sheet, shot at its end: Niets bijzonders stays at the bottom. */
    @Test fun `the sheet of a question with five own activities at its end`() =
        shot("sheet-five", dayWith(q2), sheetLarge, start = "question:$q2", tag = DayTags.Q_SHEET, cats = own(5), toEnd = true)

    @Test fun `the own activity sheet from a question`() = shot("own", dayWith(q2), sheet, start = "question-own:$q2", tag = DayTags.OWN)

    /** The server after a tile: the next read of the day holds the moment the app made (its id is in the PUT's path) and no longer the question. */
    private fun serverAfterTile(): Map<String, String> {
        val dayOf = { id: String ->
            val o = ApiJson.parseToJsonElement(dayWith(q2)).jsonObject
            val made = ApiJson.parseToJsonElement("""{"id":"$id","category":"VISIT","ownCategory":null,"at":"2026-12-07T09:00:00Z","minutes":40,"effect":null,"asked":true}""")
            val kept = o.getValue("questions").jsonArray.filter { it.jsonObject.getValue("id").jsonPrimitive.content != q1 }
            JsonObject(o + ("moments" to JsonArray(listOf(made) + o.getValue("moments").jsonArray)) + ("questions" to JsonArray(kept))).toString()
        }
        return object : HashMap<String, String>() {
            @Volatile private var made: String? = null
            override fun get(key: String): String? {
                if (key == "/api/functions") made = null
                if (key.startsWith("PUT /api/energy/moments/")) {
                    val id = key.substringAfterLast('/')
                    made = id
                    return """{"id":"$id","category":"VISIT","ownCategory":null,"at":"2026-12-07T09:00:00Z","minutes":40,"date":"2026-12-07","asked":true}"""
                }
                val id = made
                return if (key == "/api/energy/day" && id != null) dayOf(id) else super.get(key)
            }
        }.also {
            it["/api/functions"] = functionsEnergyOn; it["/api/display"] = display; it["/api/energy/day"] = dayWith(q1, q2); it["/api/energy/categories"] = categories
        }
    }

    /** #355: after a tile on a short window with large text the new row and its line both stand in view (and when they do not fit, the line). */
    @Test fun `a tile on a short screen at large text keeps the new row and its line in view`() = shot(
        "answered-short", dayWith(q1, q2), listOf(Variant("iphone-light", 393, 852), Variant("iphone-ax5", 393, 852, ax5 = true)),
        server = serverAfterTile(),
        ready = after(
            { h -> h.stores.energyDay.answerQuestion(h.stores.energyDay.questions.value.first { it.id == q1 }, dev.opencoach.mobile.state.LogTarget(dev.opencoach.mobile.api.EnergyCategory.VISIT, null)) },
            { h -> h.stores.energyDay.result.value != null },
        ),
        tag = DayTags.Q_LINE,
    )

    @Test fun `a tile puts a line under the new row`() = shot(
        "answered", dayWith(q1, q2), few,
        server = serverAfterTile(),
        ready = after(
            { h -> h.stores.energyDay.answerQuestion(h.stores.energyDay.questions.value.first { it.id == q1 }, dev.opencoach.mobile.state.LogTarget(dev.opencoach.mobile.api.EnergyCategory.VISIT, null)) },
            { h -> h.stores.energyDay.result.value != null },
        ),
        tag = DayTags.Q_LINE,
    )
}
