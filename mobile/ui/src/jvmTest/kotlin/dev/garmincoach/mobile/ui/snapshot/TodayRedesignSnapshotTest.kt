package dev.garmincoach.mobile.ui.snapshot

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.ui.App
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Redesign step C1 (R12–R16, docs/redesign.md §8.1, §8.2): Vandaag in each state of its prompt slot (the check-in open, one proposal,
 * the Sunday draft, Aan de slag, the blocked key in the verdict's place), at AX5, dark and on iPad, and the Gewicht page. The JVM renders
 * the Compose chrome (the native bar and tab bar are SwiftUI); the clock is 12:00, so the current planned meal is lunch (the fixture's
 * lunch is made unlogged here so the "Gegeten" row shows). Synthetic data only (the stub fixtures of :shared).
 * Run with `./gradlew :mobile-ui:snapshots --tests '*TodayRedesign*'`; PNGs in ui/build/snapshots/today-redesign/<state>/.
 */
class TodayRedesignSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()

    private val phone = listOf(Variant("iphone-light", 393, 852), Variant("iphone-long-light", 393, 2300))
    private val dark = listOf(Variant("iphone-dark", 393, 852, dark = true), Variant("iphone-long-dark", 393, 2300, dark = true))
    private val ax5 = listOf(Variant("iphone-long-ax5", 393, 5200, ax5 = true))
    private val ipad = listOf(Variant("ipad-light", 1180, 820), Variant("ipad-long-light", 1180, 1500))

    /** food-day with its lunch not logged yet: at the shots' 12:00 the current slot's planned meal is open. */
    private val lunchOpen: String = run {
        val day = Json.parseToJsonElement(read("food-day")).jsonObject
        val meals = JsonArray(day.getValue("plannedMeals").jsonArray.map { m ->
            val o = m.jsonObject
            if (o["slot"]?.jsonPrimitive?.content == "LUNCH") JsonObject(o + ("logged" to JsonPrimitive(false))) else o
        })
        // Its entry goes too: the lunch was not eaten yet.
        val entries = JsonArray(day.getValue("entries").jsonArray.filter { it.jsonObject["plannedMealId"]?.jsonPrimitive?.content != "39" })
        JsonObject(day + ("plannedMeals" to meals) + ("entries" to entries)).toString()
    }

    /** The accepted week without proposals (the slot then falls through to the next candidate). */
    private val weekQuiet: String = run {
        val w = Json.parseToJsonElement(read("plan-week-accepted")).jsonObject
        JsonObject(w + ("proposals" to JsonArray(emptyList()))).toString()
    }

    private val setupDone = """{ "steps": [ { "id": "GARMIN_KEY", "done": true } ], "show": false }"""
    private val noKey = """{"state":"NOT_CONNECTED","source":null,"managedByEnvironment":false,"keySetAt":null,"expiresOn":null,"daysUntilExpiry":null,"rejectedAt":null,"rejectedReason":null}"""
    private val expired = """{"state":"EXPIRED","source":"FILE","managedByEnvironment":false,"keySetAt":"2026-08-01T08:00:00Z","expiresOn":"2026-11-30","daysUntilExpiry":0,"rejectedAt":null,"rejectedReason":null}"""

    private fun shoot(state: String, status: String, routes: Map<String, String>, variants: List<Variant>, tab: String = "today"): List<File> =
        Snapshots.render("today-redesign/$state", tab, variants, status = status, lang = "nl", routes = mapOf("/api/food" to lunchOpen) + routes)

    private fun check(files: List<File>) = assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.parentFile.name}/${it.name}=${it.length()}" }}")

    /** V5-3 §4.3: the hero of each call level (level and stair step in step; no NORMAL fixture exists, so status.json's level is swapped). */
    @Test
    fun `four day heroes`() {
        val status = read("status")
        fun level(l: String) = mapOf("/api/status" to status.replaceFirst("\"level\": \"EASY\"", "\"level\": \"$l\""))
        val lightDark = listOf(Variant("iphone-light", 393, 852), Variant("iphone-dark", 393, 852, dark = true))
        val files = listOf("REST" to "rust", "EASY" to "rustig", "NORMAL" to "gewoon", "GO" to "goed").flatMap { (l, name) ->
            val extra = if (l == "GO") listOf(Variant("iphone-large-dark", 393, 852, dark = true, large = true)) else emptyList()
            shoot("day-hero-$name", "status", level(l), lightDark + extra)
        }
        check(files)
    }

    @Test
    fun `the check-in is the prompt while it is open`() = check(shoot("checkin", "status", emptyMap(), phone + dark + ax5 + ipad))

    @Test
    fun `one proposal takes the slot once the check-in has collapsed`() = check(shoot("proposal", "status-evening", emptyMap(), phone + ipad.take(1)))

    @Test
    fun `the Sunday draft takes the slot without a proposal`() = check(shoot("draft", "status-evening", mapOf("/api/week" to read("adr21-week-draft")), phone))

    @Test
    fun `Aan de slag takes the slot when nothing above it is open`() = check(shoot("setup", "status-evening", mapOf("/api/week" to weekQuiet), phone + ax5))

    /** D6 (ADR 0024 §4.1, step C2): the night is pending, so "Nu ophalen" is the ink action and the card's "Instellen" is outlined. */
    @Test
    fun `while the night is pending Aan de slag asks with an outlined action`() {
        val pending = Json.parseToJsonElement(read("adr-t2-night-pending")).jsonObject
        val recovery = pending.getValue("recovery").jsonObject
        val spots = JsonArray(recovery.getValue("spots").jsonArray.map { JsonObject(it.jsonObject + ("answeredToday" to JsonPrimitive(true))) })
        val answered = JsonObject(pending + ("recovery" to JsonObject(recovery + ("spots" to spots)))).toString()
        check(shoot("setup-pending", "adr-t2-night-pending", mapOf("/api/status" to answered, "/api/week" to weekQuiet), phone))
    }

    /** ADR 0025 A19: a NORMAL call with nothing planned today says "Je kunt gewoon trainen.", not "Train zoals gepland.". */
    @Test
    fun `a normal day without a planned session says you can train as usual`() {
        val normal = read("status-good").replace("\"level\": \"GO\"", "\"level\": \"NORMAL\"")
        val noPlanToday = JsonObject(Json.parseToJsonElement(weekQuiet).jsonObject + ("acceptedToday" to JsonArray(emptyList()))).toString()
        check(shoot("normal-no-plan", "status-good", mapOf("/api/status" to normal, "/api/week" to noPlanToday, "/api/setup" to setupDone), listOf(Variant("iphone-light", 393, 852))))
    }

    @Test
    fun `the collapsed check-in stands alone when no prompt waits`() =
        check(shoot("quiet", "status-evening", mapOf("/api/week" to weekQuiet, "/api/setup" to setupDone), phone))

    @Test
    fun `a missing key puts the blocked card in the place of the verdict`() = check(shoot("blocked", "status", mapOf("/api/garmin/connection" to noKey), phone + dark.take(1) + ipad.take(1)))

    @Test
    fun `an expired key says so on the blocked card`() = check(shoot("blocked-expired", "status-evening", mapOf("/api/garmin/connection" to expired), phone.take(1)))

    @Test
    fun `the iPhone SE keeps the four answers by dropping the deck`() = check(shoot("se", "status", emptyMap(), listOf(Variant("se-light", 375, 667))))

    /**
     * The eaten state (R15) needs a tap: rendered through the Compose UI test host and written next to the others (moved here from
     * TodayRedesignTest, step-C1 review nit: a unit test no longer writes PNGs). The lunch's entry stays in the day, so the stateless
     * re-read after the POST finds it for "Aanpassen".
     */
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `the eaten meal becomes its result line`() = runDesktopComposeUiTest(393, 852) {
        val day = Json.parseToJsonElement(read("food-day")).jsonObject
        val meals = JsonArray(day.getValue("plannedMeals").jsonArray.map { m ->
            val o = m.jsonObject
            if (o["slot"]?.jsonPrimitive?.content == "LUNCH") JsonObject(o + ("logged" to JsonPrimitive(false))) else o
        })
        val entry = """{"id":26,"date":"2026-12-01","slot":"LUNCH","source":"PLANNED","name":"Pompoensoep","amount":1,"unit":"serving","kcal":205,"plannedMealId":39,"editable":true}"""
        val routes = mapOf("/api/food" to JsonObject(day + ("plannedMeals" to meals)).toString(), "POST /api/food/entries" to entry)
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.INITIAL_TAB to "today", AppSettings.LANG to "nl")))
        val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes))
        setContent { App(settings, apiFor = { api }, darkOverride = false, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 }) }
        val eat = hasContentDescription("Gegeten: Pompoensoep") and hasClickAction()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(eat).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(eat).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Pompoensoep toegevoegd bij lunch.", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        val png = Image.makeFromBitmap(onRoot().captureToImage().asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)?.bytes
        val file = File(File(System.getProperty("gc.out") ?: "build/snapshots"), "today-redesign/eaten/iphone-light.png")
        if (png != null) file.apply { parentFile.mkdirs(); writeBytes(png) }
        check(listOf(file))
    }

    /** ADR 0024 §4.3: "Zelf invullen" expands the compact card in place (a tap, so it goes through the UI test host like the eaten state). */
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `Zelf invullen expands the check-in in place`() = runDesktopComposeUiTest(393, 1400) {
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.INITIAL_TAB to "today", AppSettings.LANG to "nl")))
        val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("status", routes = mapOf("/api/food" to lunchOpen)))
        setContent { App(settings, apiFor = { api }, darkOverride = false, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 }) }
        val self = androidx.compose.ui.test.hasTestTag(dev.garmincoach.mobile.ui.screens.today.TodayTags.CHECK_SELF)
        waitUntil(timeoutMillis = 10_000) { onAllNodes(self, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(self, useUnmergedTree = true).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Opgeslagen", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isEmpty() && onAllNodes(androidx.compose.ui.test.hasTestTag(dev.garmincoach.mobile.ui.screens.today.TodayTags.ENERGY), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        val png = Image.makeFromBitmap(onRoot().captureToImage().asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)?.bytes
        val file = File(File(System.getProperty("gc.out") ?: "build/snapshots"), "today-redesign/checkin-expanded/iphone-light.png")
        if (png != null) file.apply { parentFile.mkdirs(); writeBytes(png) }
        check(listOf(file))
    }

    /**
     * Design pass S3: Vandaag as the native shell hosts it on the iPad in portrait (834 pt, no sidebar: the tab bar is on top), in its two
     * columns. The Compose chrome's iPad shots have a 220 pt sidebar, so this one renders the screen alone through the UI test host.
     */
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `the iPad in portrait shows Vandaag in two columns`() = runDesktopComposeUiTest(834, 1112) {
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
        val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("status", routes = mapOf("/api/food" to lunchOpen)))
        setContent {
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            val h = androidx.compose.runtime.remember { dev.garmincoach.mobile.ui.AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 }) }
            dev.garmincoach.mobile.ui.theme.GcTheme(regular = true, darkOverride = false) {
                androidx.compose.runtime.CompositionLocalProvider(
                    dev.garmincoach.mobile.ui.LocalLang provides dev.garmincoach.mobile.i18n.Lang.NL,
                    dev.garmincoach.mobile.ui.LocalNativeNav provides dev.garmincoach.mobile.ui.NativeNav({ _, _ -> }, {}),
                ) {
                    val s = h.stores
                    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().background(dev.garmincoach.mobile.ui.theme.Gc.colors.bg)) {
                        dev.garmincoach.mobile.ui.screens.today.TodayScreen(s.today, h.settings.jargon, {}, {}, regular = true, strength = s.strength, body = s.body, plan = s.plan, food = s.food, foodAdd = s.foodAdd, garmin = s.garmin, coach = s.coach)
                    }
                }
            }
        }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Gepland", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        Thread.sleep(500)
        waitForIdle()
        val png = Image.makeFromBitmap(onRoot().captureToImage().asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)?.bytes
        val file = File(File(System.getProperty("gc.out") ?: "build/snapshots"), "today-redesign/ipad-portrait/ipad-834-light.png")
        if (png != null) file.apply { parentFile.mkdirs(); writeBytes(png) }
        check(listOf(file))
    }

    @Test
    fun `the Gewicht page renders`() = check(
        Snapshots.render("today-redesign/weight", "weight", listOf(Variant("iphone-light", 393, 852), Variant("iphone-long-light", 393, 1700), Variant("iphone-long-dark", 393, 1700, dark = true), Variant("iphone-long-ax5", 393, 4200, ax5 = true), Variant("ipad-light", 1180, 1300)), lang = "nl"),
    )

    @Test
    fun `the Gewicht page without weigh-ins says so`() = check(
        Snapshots.render("today-redesign/weight-none", "weight", listOf(Variant("iphone-light", 393, 852)), lang = "nl", routes = mapOf("/api/weight" to """{"points":[]}""")),
    )
}
