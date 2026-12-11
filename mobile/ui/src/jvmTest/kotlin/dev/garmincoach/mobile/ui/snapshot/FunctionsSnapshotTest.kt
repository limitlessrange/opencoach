package dev.garmincoach.mobile.ui.snapshot

import dev.garmincoach.mobile.state.AuthState
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0033 O4 (design D93): Instellingen › Functies in each state, Vandaag with Eten and Weekplan off, the tab bar with three tabs and the
 * consent card with "Staat uit", from the ADR's contract fixtures (`adr33-*.json`). Each at the default size and at AX5, light and dark.
 * Run with `./gradlew :mobile-ui:snapshots --tests '*FunctionsSnapshot*'`; PNGs in ui/build/snapshots/functions/<state>/.
 */
class FunctionsSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String): String = File(fixtures, "$name.json").readText()

    private fun both(height: Int, ax5Height: Int) = listOf(
        Variant("iphone-light", 393, height), Variant("iphone-dark", 393, height, dark = true),
        Variant("ax5-light", 393, ax5Height, ax5 = true), Variant("ax5-dark", 393, ax5Height, dark = true, ax5 = true),
    )

    private fun shoot(name: String, tab: String, functions: String, detail: String? = null, vs: List<Variant>, lang: String = "nl") {
        val files = Snapshots.render(
            "functions/$name", tab, vs, detail = detail, auth = AuthState.Ready, routes = mapOf("/api/functions" to functions), lang = lang, today = "2026-12-05",
        )
        assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }

    /** Everything on, CONNECTED, the coach on: the contract's own all-on fixture (the Instellingen root then says "Coach · Aan" and 3 of 3). */
    private val allOn: String by lazy { fx("adr33-functions-all-on") }

    @Test
    fun `Functies with everything on`() = shoot("page-all-on", "settings", allOn, "functions", both(1500, 4200))

    @Test
    fun `Functies with Eten off and a FOUND line`() = shoot("page-eten-off-found", "settings", fx("adr33-functions-found"), "functions", both(1500, 4400))

    @Test
    fun `Functies without a Garmin`() = shoot("page-none", "settings", fx("adr33-functions-none"), "functions", both(1700, 4800))

    @Test
    fun `Functies with a Garmin that is not connected yet`() = shoot("page-pending", "settings", fx("adr33-functions-pending"), "functions", both(1700, 4800))

    // Fix round (A12): the states the first round had no shot of.
    @Test
    fun `Functies with a Garmin that is waiting for data`() = shoot("page-waiting", "settings", fx("adr33-functions-waiting"), "functions", both(1500, 4400))

    @Test
    fun `Functies with a Garmin and no evidence known`() = shoot("page-none-known", "settings", fx("adr33-functions-none-known"), "functions", both(1500, 4400))

    @Test
    fun `Functies on a small phone and on an iPad`() {
        shoot("page-se-320", "settings", fx("adr33-functions-found"), "functions", listOf(Variant("se-320-light", 320, 1700), Variant("se-320-ax5", 320, 5200, ax5 = true)))
        shoot("page-ipad", "settings", fx("adr33-functions-found"), "functions", listOf(Variant("ipad-light", 1180, 820), Variant("ipad-dark", 1180, 820, dark = true)))
    }

    /** A save: the row at once on the asked value (the PUT hangs), the done line, the failed line with Opnieuw. */
    private fun save(name: String, put: String, afterwards: String = fx("adr33-functions-connected-evidence")) {
        val files = Snapshots.render(
            "functions/$name", "settings", both(1500, 4400).take(2), detail = "functions", auth = AuthState.Ready, today = "2026-12-05",
            routes = mapOf("/api/functions" to afterwards, "PUT /api/functions/week" to put),
            prepare = { h -> h.stores.functions.view.reload(); h.stores.functions.set(dev.garmincoach.mobile.state.FunctionKey.WEEK, false) },
        )
        assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }

    @Test
    fun `Functies while a switch saves`() = save("pending", "HANG")

    @Test
    fun `Functies after a switch saved`() {
        // The server's own state after the write: the read that follows says the same as the answer.
        val weekOff = fx("adr33-functions-connected-evidence").replace("\"week\" : {\n    \"on\" : true", "\"week\" : {\n    \"on\" : false")
        save("done", weekOff, weekOff)
    }

    @Test
    fun `Functies after a switch did not save`() = save("failed", "500 {\"code\":\"BOOM\"}")

    @Test
    fun `Functies in English`() = shoot("page-en", "settings", fx("adr33-functions-found"), "functions", both(1500, 4400).take(1), lang = "en")

    @Test
    fun `the Instellingen root with the Functies row`() = shoot("root", "settings", allOn, null, both(1100, 3600).take(2))

    @Test
    fun `Vandaag with Eten and Weekplan off`() = shoot("today-eten-week-off", "today", fx("adr33-functions-off"), null, both(852, 2600))

    @Test
    fun `the tab bar with three tabs`() = shoot("tabbar-3", "today", fx("adr33-functions-off"), null, both(852, 852).take(2) + listOf(Variant("iphone-ax5-light", 393, 852, ax5 = true)))

    @Test
    fun `the tab bar with four tabs`() = shoot("tabbar-4", "today", fx("adr33-functions-found"), null, both(852, 852).take(1))

    @Test
    fun `the consent card with Staat uit`() = shoot("consent-off", "settings", fx("adr33-functions-off"), "coach-optin", both(900, 3000))

    @Test
    fun `the consent card with one function off`() = shoot(
        "consent-one-off", "settings",
        fx("adr33-functions-found").replace("\"weight\" : {\n    \"on\" : false", "\"weight\" : {\n    \"on\" : true").replace("\"coachOff\" : [ \"FOOD\", \"WEIGHT\" ]", "\"coachOff\" : [ \"FOOD\" ]"),
        "coach-optin", both(900, 3000).take(1),
    )
}
