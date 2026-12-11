package dev.garmincoach.mobile.ui.snapshot

import dev.garmincoach.mobile.state.AuthState
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Backlog batch 1, design D81 (docs/design/v4/polish-b1.md), in the app: the sleep and goal words on Vandaag, Verloop and Dagdoel
 * (with its key row one entry per line and the end labels wrapped name over number at AX5), the spot page's track without Opslaan
 * (unanswered and with today's answer), Vandaag's "Er doet iets pijn" row (with and without a spot), the body editor sheet at its
 * region picker, and the fixed-meal Dagen grid. Light, dark and AX5. Synthetic fixtures only.
 * Run with `./gradlew :mobile-ui:snapshots --tests '*PolishB1*'`; PNGs in ui/build/snapshots/b1/<state>/.
 */
class PolishB1SnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String): String = File(fixtures, "$name.json").readText()

    private val long = listOf(
        Variant("iphone-long-light", 393, 2600),
        Variant("iphone-long-dark", 393, 2600, dark = true),
        Variant("iphone-long-ax5", 393, 9000, ax5 = true),
    )
    private val fold = listOf(
        Variant("iphone-light", 393, 852),
        Variant("iphone-dark", 393, 852, dark = true),
        Variant("iphone-ax5", 393, 3600, ax5 = true),
    )
    private val narrow = listOf(Variant("se-long-ax5", 320, 9000, ax5 = true))

    private fun check(files: List<File>) = assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")

    private fun shoot(name: String, tab: String, detail: String? = null, routes: Map<String, String> = emptyMap(), vs: List<Variant> = long, status: String = "adr-t4-morning-healing", lang: String = "nl", auth: AuthState? = null) =
        check(Snapshots.render("b1/$name", tab, vs, status = status, detail = detail, routes = routes, lang = lang, auth = auth))

    private val status = Json.parseToJsonElement(fx("adr-t4-morning-healing")).jsonObject
    private val noSpots: String = run {
        val recovery = status.getValue("recovery").jsonObject
        JsonObject(status + ("recovery" to JsonObject(recovery + ("spots" to JsonArray(emptyList()))))).toString()
    }
    private val answered: String = run {
        val verdict = status.getValue("verdict").jsonObject
        val checkin = JsonObject(mapOf("done" to JsonPrimitive(true), "energy" to JsonPrimitive(1),
            "spotAnswers" to JsonArray(listOf(JsonObject(mapOf("part" to JsonPrimitive("gastrocnemius-right"), "answer" to JsonPrimitive("BETTER")))))))
        JsonObject(status + ("verdict" to JsonObject(verdict + ("checkin" to checkin)))).toString()
    }

    // ---- Words (S1–S31, G1–G12): Vandaag, the pending night, the evening, Verloop, Dagdoel ----

    @Test fun `Vandaag with the spot rows and Er doet iets pijn`() = shoot("today", "today")
    @Test fun `Vandaag without a spot shows only Er doet iets pijn`() = shoot("today-nospot", "today", routes = mapOf("/api/status" to noSpots))
    @Test fun `Vandaag while the sleep is pending`() = shoot("today-pending", "today", status = "adr-t2-night-pending", vs = long.take(2))
    @Test fun `Vandaag in the evening names the coming sleep`() = shoot("today-evening", "today", status = "status-evening", vs = long.take(1))
    @Test fun `Verloop Overzicht counts short sleeps`() = shoot("verloop", "days", vs = long)
    @Test fun `Dagdoel with gem labels and the key`() = shoot("dagdoel", "today", detail = "food-target", vs = long + narrow)

    // ---- B17: the spot page and the body editor sheet ----

    @Test fun `the spot page track without Opslaan`() = shoot("spot", "today", detail = "heal:gastrocnemius-right")
    @Test fun `the spot page with today's answer selected`() = shoot("spot-answered", "today", detail = "heal:gastrocnemius-right", routes = mapOf("/api/status" to answered), vs = long.take(2))
    @Test fun `the body editor sheet at the region picker`() = shoot("spot-add", "spot-add", vs = fold)

    // ---- N17: Opnieuw under a failed read (Settings root, Settings › Coach › Trainingen and Focus) ----

    private val broken = """500 {"code":"INTERNAL"}"""
    @Test fun `the Settings root with a failed read offers Opnieuw`() =
        shoot("settings-retry", "settings", routes = mapOf("/api/integrations" to broken), vs = fold, auth = AuthState.Ready)
    @Test fun `Settings Coach with failed workouts and focus offers Opnieuw`() =
        shoot("coach-retry", "settings", detail = "coach", routes = mapOf("/api/workouts/templates" to broken, "/api/coach/focus" to broken), vs = long, auth = AuthState.Ready)

    // ---- N8: the fixed-meal Dagen picker on the weigh-day grid (4 + 3, D72 selected look; checkbox rows at AX5) ----

    @Test fun `the fixed-meal editor with the Dagen grid`() = check(
        Snapshots.render(
            "b1/fixed-meal-days", "settings", fold, detail = "coach/fixed-meal:6f1c2d3e-0000-4000-8000-000000000001", auth = AuthState.Ready, session = true,
            routes = mapOf(
                "/api/auth/session" to """{"authEnabled":true,"authenticated":true,"user":{"username":"demo","role":"ADMIN","mustChangePassword":false}}""",
                "/api/coach/profile" to fx("fixed-meals-profile"),
            ),
        ),
    )

    // ---- AX5 breaks (N4, N18): soft hyphens at the curated points, 393 and 320 pt ----

    @Test fun `Meldingen at AX5`() = shoot("meldingen", "settings", detail = "notifications", vs = long.drop(2) + narrow, auth = AuthState.Ready)
    @Test fun `the food add search pane at AX5`() = shoot("add-search", "today", detail = "food-add::SEARCH", vs = long.drop(2) + narrow)
}
