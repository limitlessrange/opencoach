package dev.opencoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import dev.opencoach.mobile.ui.screens.today.WeightTags
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import dev.opencoach.mobile.ui.screens.today.TodayTags
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import androidx.compose.runtime.LaunchedEffect
import dev.opencoach.mobile.ui.screens.settings.PROFILE_FOCUS_PACE
import dev.opencoach.mobile.ui.screens.settings.PROFILE_PACE_TAG
import dev.opencoach.mobile.ui.screens.settings.ProfileFormRoute
import dev.opencoach.mobile.ui.screens.today.TodayScreen
import dev.opencoach.mobile.ui.screens.today.WeightPage
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcColors
import dev.opencoach.mobile.ui.theme.GcTheme
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Redesign step C1 (R12–R16, docs/redesign.md §4.1–4.4, §4.6, §8.1–8.2) under the native shell: what Vandaag's answers and its one
 * prompt slot do, and the Gewicht page's doors. Synthetic fixtures of :shared; the clock is 12:00, so the current planned meal is lunch
 * (made unlogged here, its entry kept so "Aanpassen" finds it after the stateless re-read). Part of `jvmTest`.
 */
@OptIn(ExperimentalTestApi::class)
class TodayRedesignTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()

    private val lunchOpen: String = run {
        val day = Json.parseToJsonElement(read("food-day")).jsonObject
        val meals = JsonArray(day.getValue("plannedMeals").jsonArray.map { m ->
            val o = m.jsonObject
            if (o["slot"]?.jsonPrimitive?.content == "LUNCH") JsonObject(o + ("logged" to JsonPrimitive(false))) else o
        })
        JsonObject(day + ("plannedMeals" to meals)).toString()
    }
    private val weekQuiet: String = run {
        val w = Json.parseToJsonElement(read("plan-week-accepted")).jsonObject
        JsonObject(w + ("proposals" to JsonArray(emptyList()))).toString()
    }
    private val noKey = """{"state":"NOT_CONNECTED","managedByEnvironment":false}"""
    private val entry = """{"id":26,"date":"2026-12-01","slot":"LUNCH","source":"PLANNED","name":"Pompoensoep","amount":1,"unit":"serving","kcal":205,"plannedMealId":39,"editable":true}"""

    private class Shell {
        val pushed = mutableListOf<Pair<String, String>>()
        val nav = NativeNav({ key, arg -> pushed += key to arg }, {})
        /** A door key as the shell gets it (`open(onNavigate)` in ScreenViewController). */
        val open: (String) -> Unit = { token -> nav.navigate(token.substringBefore(':'), token.substringAfter(':', "")) }
    }

    @Composable
    private fun Native(shell: Shell, status: String, routes: Map<String, String>, seen: MutableList<String>? = null, regular: Boolean = false, content: @Composable (AppHost) -> Unit) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            // A routes map that already names /api/food (a stateful one, M1) is passed as it is, so it stays live.
            val all = if ("/api/food" in routes) routes else mapOf("/api/food" to lunchOpen) + routes
            val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient(status, seen = seen, routes = all))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 })
        }
        GcTheme(regular = regular, darkOverride = false) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides shell.nav) { content(host) }
        }
    }

    @Composable
    private fun Today(shell: Shell, status: String, routes: Map<String, String> = emptyMap(), seen: MutableList<String>? = null) =
        Native(shell, status, routes, seen) { h ->
            val s = h.stores
            TodayScreen(s.today, h.settings.jargon, {}, shell.open, regular = false, strength = s.strength, body = s.body, plan = s.plan, food = s.food, foodAdd = s.foodAdd, garmin = s.garmin, coach = s.coach)
        }

    private fun SemanticsNodeInteractionsProvider.has(text: String) = onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `Gegeten posts the planned meal and Aanpassen opens its entry editor`() = runDesktopComposeUiTest(393, 1400) {
        val shell = Shell()
        val seen = mutableListOf<String>()
        setContent { Today(shell, "adr-t4-morning-healing", mapOf("POST /api/food/entries" to entry), seen) }
        val eat = hasContentDescription("Gegeten: Pompoensoep") and hasClickAction()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(eat).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(eat).onFirst().performClick()
        val adjust = hasText("Aanpassen") and hasClickAction()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(adjust).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(synchronized(seen) { "/api/food/entries" in seen }, "the planned meal was posted: $seen")
        assertTrue(has("Pompoensoep toegevoegd bij lunch."), "the result line names the meal")
        // The result state's shot is TodayRedesignSnapshotTest's (the snapshot task), not a side effect of this unit test.
        onAllNodes(adjust).onFirst().performClick()
        assertEquals("food-edit" to "26", shell.pushed.last())
    }

    /**
     * Design pass M1: after "Gegeten" the Eten readout shows the new totals. The app does re-read: `FoodStore.eatPlanned` posts and then
     * reloads the row the readout draws, so the readout follows the server. Here the server is stateful (its day answers with the lunch
     * eaten once the POST has arrived); the simulator walk and the C2 shots use the stateless fixture server, which answers the same day
     * before and after, so the readout there stays at "Nog 820 kcal" (a fixture limit, not the app).
     */
    @Test
    fun `after Gegeten the Eten readout shows the re-read totals`() = runDesktopComposeUiTest(393, 1400) {
        val shell = Shell()
        val seen = mutableListOf<String>()
        val eaten = run {
            val day = Json.parseToJsonElement(read("food-day")).jsonObject
            val meals = JsonArray(day.getValue("plannedMeals").jsonArray.map { m ->
                val o = m.jsonObject
                if (o["slot"]?.jsonPrimitive?.content == "LUNCH") JsonObject(o + ("logged" to JsonPrimitive(true))) else o
            })
            val totals = JsonObject(day.getValue("totals").jsonObject + ("kcal" to JsonPrimitive(1635)) + ("proteinG" to JsonPrimitive(103)))
            val remaining = JsonObject(mapOf("kcal" to JsonPrimitive(615), "proteinG" to JsonPrimitive(41)))
            val entries = JsonArray(day.getValue("entries").jsonArray + Json.parseToJsonElement(entry))
            JsonObject(day + ("plannedMeals" to meals) + ("totals" to totals) + ("remaining" to remaining) + ("entries" to entries)).toString()
        }
        val posted = { synchronized(seen) { "/api/food/entries" in seen } }
        // A stateful fixture server: the day it answers changes once the planned meal was posted.
        val routes = object : AbstractMap<String, String>() {
            private val before = mapOf("/api/food" to lunchOpen, "POST /api/food/entries" to entry)
            override val entries: Set<Map.Entry<String, String>> get() = (if (posted()) before + ("/api/food" to eaten) else before).entries
        }
        setContent { Native(shell, "adr-t4-morning-healing", routes, seen) { h ->
            val s = h.stores
            TodayScreen(s.today, h.settings.jargon, {}, shell.open, regular = false, strength = s.strength, body = s.body, plan = s.plan, food = s.food, foodAdd = s.foodAdd, garmin = s.garmin, coach = s.coach)
        } }
        val before = hasContentDescription("Eten: Nog 820 kcal", substring = true) and hasClickAction()
        val eat = hasContentDescription("Gegeten: Pompoensoep") and hasClickAction()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(eat).fetchSemanticsNodes().isNotEmpty() && onAllNodes(before).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(eat).onFirst().performClick()
        val after = hasContentDescription("Eten: Nog 615 kcal", substring = true) and hasClickAction()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(after).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(before).fetchSemanticsNodes().isEmpty(), "the readout no longer says Nog 820 kcal")
        assertTrue(onAllNodes(hasContentDescription("nog 41 g eiwit", substring = true)).fetchSemanticsNodes().isNotEmpty(), "the protein line follows too")
    }

    /**
     * Design pass S3 (redesign.md §9.2 "Today wide ≥ 820"): the iPad in portrait (834 pt window, 754 pt column after the 40 pt gutters)
     * shows Vandaag in two columns, the plan block beside the verdict, as the pre-redesign portrait did.
     */
    @Test
    fun `on the iPad in portrait Vandaag stays one capped column with the plan and the tiles stacked`()= runDesktopComposeUiTest(834, 1100) {
        val shell = Shell()
        setContent { Native(shell, "adr-t4-morning-healing", emptyMap(), regular = true) { h ->
            val s = h.stores
            TodayScreen(s.today, h.settings.jargon, {}, shell.open, regular = true, strength = s.strength, body = s.body, plan = s.plan, food = s.food, foodAdd = s.foodAdd, garmin = s.garmin, coach = s.coach)
        } }
        waitUntil(timeoutMillis = 10_000) { listOf(TodayTags.STAIR, TodayTags.PLAN, TodayTags.FOOD, TodayTags.HERO).all { onAllNodesWithTag(it, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() } }
        waitForIdle()
        fun node(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().first()
        val hero = node(TodayTags.HERO)
        val plan = node(TodayTags.PLAN)
        val food = node(TodayTags.FOOD)
        val d = density.density
        // V5-2 §14: the content column of an iPad in portrait (754 pt) is below 860, so ONE column capped at 720 pt: hero, plan, tiles (day order).
        assertTrue(plan.positionInRoot.y >= (hero.positionInRoot.y + hero.size.height), "the plan block sits under the hero: ${plan.positionInRoot.y / d} pt")
        // The tiles and the plan stack in the one column (their order is the goal order's business, `TodayGoalUiTest`): never side by side.
        val stacked = food.positionInRoot.y >= (plan.positionInRoot.y + plan.size.height) || plan.positionInRoot.y >= (food.positionInRoot.y + food.size.height)
        assertTrue(stacked, "the Eten tile and the plan block are stacked, not beside each other")
        assertEquals(hero.positionInRoot.x, plan.positionInRoot.x, 1f, "the plan block starts at the hero's left edge: one column")
        assertTrue(hero.size.width / d <= 720.5f, "the column is capped at 720 pt: ${hero.size.width / d}")
        assertTrue(hero.size.width / d >= 700f, "the column uses its cap on a 754 pt content width: ${hero.size.width / d}")
    }

    @Test
    fun `a missing key takes the place of the verdict and opens the key form`() = runDesktopComposeUiTest(393, 1400) {
        val shell = Shell()
        setContent { Today(shell, "adr-t4-morning-healing", mapOf("/api/garmin/connection" to noKey)) }
        // Part 1b + step-C1 review: title `v4.keyGroup` alone, body `today.noKey` (ADR 0024 §6).
        waitUntil(timeoutMillis = 10_000) { has("Nog geen Garmin-sleutel: vul de jouwe in bij Instellingen.") }
        assertTrue(!has("Garmin-sleutel · niet ingesteld"), "the title is the key's name alone")
        assertTrue(onAllNodesWithTag(TodayTags.STAIR, useUnmergedTree = true).fetchSemanticsNodes().isEmpty(), "the verdict is not drawn under the blocked card")
        assertEquals(1, onAllNodesWithTag(TodayTags.PROMPT, useUnmergedTree = true).fetchSemanticsNodes().size, "one prompt node: the check-in under the card")
        assertTrue(!has("Gegeten"), "the plan block is hidden while the key is blocked")
        onAllNodes(hasText("Instellen") and hasClickAction()).onFirst().performClick()
        assertEquals("settings" to "garmin-key", shell.pushed.last())
    }

    @Test
    fun `the open check-in holds the slot and a proposal waits for it to collapse`() = runDesktopComposeUiTest(393, 2400) {
        val shell = Shell()
        setContent { Today(shell, "status") }
        waitUntil(timeoutMillis = 10_000) { has("Hoe voel je je?") && has("Gepland") }
        assertTrue(!has("De coach stelt voor"), "no proposal while the check-in is open")
    }

    private fun SemanticsNodeInteractionsProvider.tagged(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes()

    private val selectedNode = androidx.compose.ui.test.SemanticsMatcher.expectValue(SemanticsProperties.Selected, true)

    /** v5 §13.5, first view: "Hoe voel je je?", the five words open and none selected, `checkin.counts`, "Vertel het de coach ›" as a quiet link. */
    @Test
    fun `the first view of the check-in has the five words open none selected and the counts line`() = runDesktopComposeUiTest(393, 2400) {
        val shell = Shell()
        setContent { Today(shell, "status") }
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.ENERGY).isNotEmpty() && tagged(TodayTags.CHECK_ASK).isNotEmpty() }
        assertTrue(has("Hoe voel je je?"), "the card's title")
        for (word in listOf("Leeg", "Moe", "Oké", "Fris", "Vol")) {
            assertEquals(1, onAllNodes(hasText(word) and hasAnyAncestor(hasTestTag(TodayTags.ENERGY)) and hasClickAction()).fetchSemanticsNodes().size, word)
        }
        assertTrue(onAllNodes(selectedNode and hasAnyAncestor(hasTestTag(TodayTags.ENERGY))).fetchSemanticsNodes().isEmpty(), "none selected")
        assertEquals("Telt mee in je advies", onAllNodesWithTag(TodayTags.CHECK_STATUS, useUnmergedTree = true).onFirst().fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.joinToString(""))
        assertTrue(!has("Zelf invullen") && !has("vragen · "), "the compact card and its count line are gone")
        assertEquals(1, tagged(TodayTags.PROMPT).size, "the card holds the prompt slot")
    }

    @Test
    fun `without a coach the check-in has no Vertel het de coach link and the rest is the same`() = runDesktopComposeUiTest(393, 2400) {
        val shell = Shell()
        val off = read("plan-profile").replace("\"enabled\": true", "\"enabled\": false")
        setContent { Today(shell, "status", mapOf("/api/coach/profile" to off)) }
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.ENERGY).isNotEmpty() }
        // The profile read decides; give it its time, then the link must be absent.
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_ASK).isEmpty() }
        waitForIdle()
        assertTrue(tagged(TodayTags.CHECK_ASK).isEmpty(), "no Vertel het de coach while the coach is off")
        assertTrue(has("Hoe voel je je?") && !has("Vertel het de coach") && tagged(TodayTags.CHECK_STATUS).isNotEmpty())
    }

    @Test
    fun `without a model the check-in has no Vertel het de coach link`() = runDesktopComposeUiTest(393, 2400) {
        val shell = Shell()
        val none = read("plan-connection").replace("\"provider\": \"openai-compatible\"", "\"provider\": \"none\"")
        setContent { Today(shell, "status", mapOf("/api/coach/connection" to none)) }
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.ENERGY).isNotEmpty() }
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_ASK).isEmpty() }
        waitForIdle()
        assertTrue(!has("Vertel het de coach"))
    }

    @Test
    fun `when the server says the model is not available the check-in has no Vertel het de coach link`() = runDesktopComposeUiTest(393, 2400) {
        val shell = Shell()
        val unavailable = read("plan-integrations").replace("\"available\": true", "\"available\": false")
        assertTrue(unavailable != read("plan-integrations"), "the fixture says available: true")
        setContent { Today(shell, "status", mapOf("/api/integrations" to unavailable)) }
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.ENERGY).isNotEmpty() }
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_ASK).isEmpty() }
        waitForIdle()
        assertTrue(!has("Vertel het de coach"))
    }

    @Test
    fun `the check-in stays in place with nothing pushed and nothing to expand`() = runDesktopComposeUiTest(393, 2400) {
        val shell = Shell()
        setContent { Today(shell, "status") }
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.ENERGY).isNotEmpty() }
        assertEquals(1, tagged(TodayTags.PROMPT).size)
        assertTrue(shell.pushed.isEmpty(), "nothing is pushed")
    }

    @Test
    fun `Vertel het de coach asks the coach door and the Compose chrome calls open with the check-in intent`() = runDesktopComposeUiTest(393, 1800) {
        dev.opencoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val shell = Shell()
        setContent { Today(shell, "status") }
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_ASK).isNotEmpty() }
        onAllNodesWithTag(TodayTags.CHECK_ASK, useUnmergedTree = true).onFirst().performScrollTo().performClick()
        assertEquals(listOf("coach" to "checkin"), shell.pushed, "the door the shells map to the Coach tab")
    }

    @Test
    fun `in the Compose chrome Vertel het de coach switches to the Coach tab and posts the check-in open once`() = runDesktopComposeUiTest(393, 1800) {
        dev.opencoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val writes = mutableListOf<String>()
        val api = OpenCoachApi(
            "http://fixtures",
            Snapshots.fixtureClient("status", routes = mapOf("POST /api/coach/messages/open" to """{"reply":{"id":31,"role":"COACH","text":"Hoe voel je je vandaag?","createdAt":"2026-12-01T10:05:00Z"},"proposals":[]}"""), writes = writes),
        )
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl", AppSettings.INITIAL_TAB to "today")))
        setContent { App(settings, apiFor = { api }, darkOverride = false, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 }) }
        waitUntil(timeoutMillis = 10_000) { has("Hoe voel je je?") }
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.CHECK_ASK).isNotEmpty() }
        onAllNodesWithTag(TodayTags.CHECK_ASK, useUnmergedTree = true).onFirst().performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { synchronized(writes) { writes.any { it.startsWith("POST /api/coach/messages/open") } } }
        waitForIdle()
        val posts = synchronized(writes) { writes.filter { it.startsWith("POST /api/coach/messages/open") } }
        assertEquals(1, posts.size, "writes: $writes")
        assertTrue(posts.single().endsWith("""{"language":"nl","intent":"CHECKIN"}"""), posts.single())
        assertTrue(tagged(TodayTags.CHECK_ASK).isEmpty(), "Vandaag is no longer on screen: the Coach tab is")
    }

    @Test
    fun `a collapsed check-in gives the slot to one proposal`() = runDesktopComposeUiTest(393, 2400) {
        val shell = Shell()
        setContent { Today(shell, "status-evening") }
        waitUntil(timeoutMillis = 10_000) { has("De coach stelt voor") }
        assertTrue(!has("Hoe voel je je?") && tagged(TodayTags.ENERGY).isEmpty(), "the check-in is collapsed to its line")
        assertTrue(has("Meegenomen"), "the collapsed check-in line stays under the slot")
    }

    @Test
    fun `without a proposal the Sunday draft takes the slot and pushes its week`() = runDesktopComposeUiTest(393, 2400) {
        val shell = Shell()
        setContent { Today(shell, "status-evening", mapOf("/api/week" to read("adr21-week-draft"))) }
        waitUntil(timeoutMillis = 10_000) { has("Je weekvoorstel staat klaar") }
        // Design pass S4: one destination per label. "Je week ›" (the plan block's aside) switches to the Week root; the card's verb
        // names the week it pushes ("Deze week" → week:this, "Volgende week" → week:next), never a second "Je week".
        assertEquals(1, onAllNodes(hasText("Je week") and hasClickAction()).fetchSemanticsNodes().size, "only the plan block's aside says Je week")
        val verbs = mapOf("Deze week" to "this", "Volgende week" to "next")
        val (verb, arg) = verbs.entries.first { (w, _) -> onAllNodes(hasText(w) and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasText(verb) and hasClickAction()).onLast().performScrollTo().performClick()
        assertEquals("week" to arg, shell.pushed.last(), "the card's verb $verb pushes its own week")
    }

    @Test
    fun `when nothing else waits Aan de slag takes the slot and opens the setup page`() = runDesktopComposeUiTest(393, 2400) {
        val shell = Shell()
        val seen = mutableListOf<String>()
        setContent { Today(shell, "status-evening", mapOf("/api/week" to weekQuiet, "POST /api/setup/dismiss" to "{}"), seen) }
        waitUntil(timeoutMillis = 10_000) { has("Aan de slag") }
        assertTrue(has("3 van 5"), "the progress of the steps")
        onAllNodes(hasText("Instellen") and hasClickAction()).onFirst().performScrollTo().performClick()
        assertEquals("settings" to "setup", shell.pushed.last())
        onAllNodes(hasText("Niet meer tonen") and hasClickAction()).onFirst().performScrollTo().performClick()
        waitUntil(timeoutMillis = 5_000) { synchronized(seen) { "/api/setup/dismiss" in seen } }
    }

    @Test
    fun `Dagboek is pushed by its door and the open check-in has no second add-spot entry`() = runDesktopComposeUiTest(393, 2400) {
        val shell = Shell()
        setContent { Today(shell, "status") }
        // v5 §13.5 lists the parts of the open card (no Dagboek link among them, as on the web); the Dagboek door among Vandaag's doors stays.
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.ENERGY).isNotEmpty() }
        val dagboek = (hasText("Dagboek", substring = true) or hasContentDescription("Dagboek", substring = true)) and hasClickAction()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(dagboek).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(dagboek and hasAnyAncestor(hasTestTag(TodayTags.PROMPT))).fetchSemanticsNodes().isEmpty(), "no Dagboek link inside the open check-in card")
        onAllNodes(dagboek).onFirst().performScrollTo().performClick()
        assertEquals("journal" to "", shell.pushed.last())
        // D81 §3: one entry for a new spot ("Er doet iets pijn", a row of the check-in card), not a second one in the check-in panel.
        assertTrue(onAllNodes(hasText("Plek toevoegen"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty(), "no Plek toevoegen in the check-in")
    }

    @Test
    fun `the Gewicht readout pushes its page and the Eten readout opens the Eten tab`() = runDesktopComposeUiTest(393, 1400) {
        val shell = Shell()
        setContent { Today(shell, "adr-t4-morning-healing") }
        val weight = hasContentDescription("Gewicht 84,2", substring = true) and hasClickAction()
        val food = hasContentDescription("Eten: Nog", substring = true) and hasClickAction()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(weight).fetchSemanticsNodes().isNotEmpty() && onAllNodes(food).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(weight).onFirst().performClick()
        assertEquals("weight" to "", shell.pushed.last())
        onAllNodes(food).onFirst().performClick()
        assertEquals("food" to "", shell.pushed.last())
    }

    @Test
    fun `the Gewicht page opens the pace form and Je dagdoel`() = runDesktopComposeUiTest(393, 2400) {
        val shell = Shell()
        setContent { Native(shell, "adr-t4-morning-healing", emptyMap()) { h -> WeightPage(h.stores.plan, h.stores.food, h.stores.coach, shell.open) } }
        // ADR 0022 F23 (D77 section 2.4): one door row "Afvallen of aankomen" (no separate "Tempo aanpassen" link any more).
        val pace = hasTestTag(WeightTags.PACE) and hasClickAction()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(pace).fetchSemanticsNodes().isNotEmpty() && has("Je gewicht daalt") }
        assertEquals(0, onAllNodes(hasText("Tempo aanpassen")).fetchSemanticsNodes().size, "the duplicate link is gone")
        onAllNodes(pace).onFirst().performScrollTo().performClick()
        // Design pass S5: the profile form scrolled to Afvaltempo (`coach-edit:pace`; the shell opens `settings-coach-edit` arg "pace").
        assertEquals("settings" to "coach/coach-edit:pace", shell.pushed.last())
        val target = hasContentDescription("Je dagdoel", substring = true) and hasClickAction()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(target).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(target).onFirst().performScrollTo().performClick()
        assertEquals("food-target" to "", shell.pushed.last())
    }

    /** Design pass S5: from "Tempo aanpassen" the profile form opens with Afvaltempo at its top, not at "Wat je wilt bereiken". */
    @Test
    fun `the pace door opens the profile form scrolled to Afvaltempo`() {
        fun paceTop(focus: String?): Float {
            var top = -1f
            runDesktopComposeUiTest(393, 700) {
                val shell = Shell()
                setContent {
                    Native(shell, "adr-t4-morning-healing", emptyMap()) { h ->
                        LaunchedEffect(h) { h.stores.coach.profile.reload() }
                        ProfileFormRoute(h.stores.coach, h.stores.plan, onClose = {}, focus = focus)
                    }
                }
                waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(PROFILE_PACE_TAG, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
                waitForIdle()
                top = onAllNodesWithTag(PROFILE_PACE_TAG, useUnmergedTree = true).fetchSemanticsNodes().first().positionInRoot.y / density.density
            }
            return top
        }
        val plain = paceTop(null)
        val focused = paceTop(PROFILE_FOCUS_PACE)
        assertTrue(plain > 150f, "without a focus the form starts at Doel (Afvaltempo at $plain pt)")
        // The page's 12 pt top padding stays above it: neither scrolled short nor past it.
        assertTrue(focused in 4f..20f, "from the pace door Afvaltempo is at the top of the sheet: $focused pt")
    }

    @Test
    fun `a saved pace keeps Opgeslagen on the Gewicht page when its form sheet closes`() = runDesktopComposeUiTest(393, 2400) {
        val shell = Shell()
        var host: AppHost? = null
        val put = mapOf("PUT /api/coach/profile" to read("plan-profile"))
        setContent { Native(shell, "adr-t4-morning-healing", put) { h -> host = h; WeightPage(h.stores.plan, h.stores.food, h.stores.coach, shell.open) } }
        val pace = hasTestTag(WeightTags.PACE) and hasClickAction()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(pace).fetchSemanticsNodes().isNotEmpty() && has("Je gewicht daalt") }
        onAllNodes(pace).onFirst().performScrollTo().performClick()
        // The form sheet's Opslaan (the shell calls CoachFormSave), then its dismissal after the save (the shell's FormSheetSaved).
        var saved = false
        host?.stores?.coach?.saveDraft { saved = true }
        waitUntil(timeoutMillis = 10_000) { saved }
        host?.settingsClosed(keepCoachNotice = true)
        waitUntil(timeoutMillis = 5_000) { has(Lang.NL.plan["profile.saved"]) }
    }

    @Test
    fun `while the verdict waits for the night the setup card asks with a secondary action`() = runDesktopComposeUiTest(393, 2400) {
        val shell = Shell()
        // D6 (ADR 0024 §4.1): "Nu ophalen" (pending night) is the screen's one ink action; the card's Instellen is outlined then.
        val setupOpen = """{"steps":[{"id":"GARMIN_KEY","done":true},{"id":"COACH_MODEL","done":false}],"show":true}"""
        // The pending-night story with its spots answered, so the check-in has collapsed and the slot goes to Aan de slag.
        val pending = Json.parseToJsonElement(read("adr-t2-night-pending")).jsonObject
        val recovery = pending.getValue("recovery").jsonObject
        val spots = JsonArray(recovery.getValue("spots").jsonArray.map { JsonObject(it.jsonObject + ("answeredToday" to JsonPrimitive(true))) })
        val answered = JsonObject(pending + ("recovery" to JsonObject(recovery + ("spots" to spots)))).toString()
        setContent { Today(shell, "adr-t2-night-pending", mapOf("/api/status" to answered, "/api/setup" to setupOpen, "/api/week" to weekQuiet)) }
        val fetch = hasText("Nu ophalen") and hasClickAction()
        val open = hasText("Instellen") and hasClickAction()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(fetch).fetchSemanticsNodes().isNotEmpty() && onAllNodes(open).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        // V5-3 §2.5: the light Primary is the darkest capsule (an ink fill, volt label, no edge); an outlined (Secondary) capsule is pale inside its 1 pt grey edge.
        val primaryLum = meanLuminance(onAllNodes(fetch).onFirst().captureToImage())
        val outlineLum = meanLuminance(onAllNodes(open).onFirst().performScrollTo().captureToImage())
        // #154.8: the Primary is told by its difference from the outline capsule beside it, not by a number of its own: the ink fill (volt label and
        // corners included) is far darker than the page showing through an outline; two capsules of one kind are not.
        assertTrue(outlineLum - primaryLum > 0.5f, "Nu ophalen is the Primary and Instellen outlined: $primaryLum against $outlineLum")
    }

    /** The pending night's sentence under the verdict: with a usual time it ends in that time, without one it is the web's no-time sentence. */
    @Test
    fun `a pending night without a usual arrival time says a whole sentence`() = runDesktopComposeUiTest(393, 2400) {
        val pending = Json.parseToJsonElement(read("adr-t2-night-pending")).jsonObject
        val noTime = JsonObject(pending + ("night" to JsonObject(mapOf("status" to JsonPrimitive("PENDING"), "expectedBasis" to JsonPrimitive(0))))).toString()
        setContent { Today(Shell(), "adr-t2-night-pending", mapOf("/api/status" to noTime, "/api/week" to weekQuiet)) }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(TodayTags.NIGHT_PENDING, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        val said = onAllNodesWithTag(TodayTags.NIGHT_PENDING, useUnmergedTree = true).onFirst().fetchSemanticsNode()
            .config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString("") { it.text }
        assertEquals("Je slaap komt hier binnen zodra je horloge hem naar Garmin Connect stuurt.", said)
    }

    @Test
    fun `a pending night with a usual arrival time ends in that time`() = runDesktopComposeUiTest(393, 2400) {
        setContent { Today(Shell(), "adr-t2-night-pending", mapOf("/api/week" to weekQuiet)) }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(TodayTags.NIGHT_PENDING, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        val said = onAllNodesWithTag(TodayTags.NIGHT_PENDING, useUnmergedTree = true).onFirst().fetchSemanticsNode()
            .config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString("") { it.text }
        assertEquals("Je slaap komt hier meestal binnen rond 07:30.", said)
    }

    /** The owner's phone, 2026-12-09: the headline, the pending sentence and "Nu ophalen" were drawn on top of each other. */
    @Test
    fun `a pending night stacks the headline, its sentence and Nu ophalen without overlap`() = runDesktopComposeUiTest(393, 2400) {
        setContent { Today(Shell(), "adr-t2-night-pending", mapOf("/api/week" to weekQuiet)) }
        val fetch = hasText("Nu ophalen") and hasClickAction()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(fetch).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        val headline = onAllNodes(isHeading() and hasAnyAncestor(hasTestTag(TodayTags.HERO_VERDICT)), useUnmergedTree = true).onFirst().fetchSemanticsNode().boundsInRoot
        val sentence = onAllNodesWithTag(TodayTags.NIGHT_PENDING, useUnmergedTree = true).onFirst().fetchSemanticsNode().boundsInRoot
        val button = onAllNodes(fetch).onFirst().fetchSemanticsNode().boundsInRoot
        val hero = onAllNodesWithTag(TodayTags.HERO, useUnmergedTree = true).onFirst().fetchSemanticsNode().boundsInRoot
        assertTrue(sentence.top >= headline.bottom, "the sentence starts under the headline ($sentence vs $headline)")
        assertTrue(button.top >= sentence.bottom, "Nu ophalen starts under the sentence ($button vs $sentence)")
        assertTrue(hero.bottom >= button.bottom, "the hero panel holds Nu ophalen ($hero vs $button)")
    }

    /** V5-3 §4.3: the hero panel of each call level is that day's `fill` (light), read from a pixel in the hero's top padding. */
    @Test
    fun `the hero panel is the fill of its day in light`() {
        val status = read("status")
        val cases = listOf(
            Triple("REST", status.replaceFirst("\"level\": \"EASY\"", "\"level\": \"REST\""), GcColors.Light.day.rust.fill),
            Triple("EASY", status, GcColors.Light.day.rustig.fill),
            Triple("NORMAL", status.replaceFirst("\"level\": \"EASY\"", "\"level\": \"NORMAL\""), GcColors.Light.day.gewoon.fill),
            Triple("GO", status.replaceFirst("\"level\": \"EASY\"", "\"level\": \"GO\""), GcColors.Light.day.goed.fill),
        )
        cases.forEach { (level, json, fill) ->
            runDesktopComposeUiTest(393, 1400) {
                val shell = Shell()
                setContent { Today(shell, "status", mapOf("/api/status" to json)) }
                waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(TodayTags.HERO, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
                waitForIdle()
                val img = onAllNodesWithTag(TodayTags.HERO, useUnmergedTree = true).onFirst().captureToImage()
                val px = IntArray(img.width * img.height)
                img.readPixels(px)
                val p = px[(4 * density.density).toInt() * img.width + img.width / 2]
                val want = (fill.red * 255f + 0.5f).toInt() shl 16 or ((fill.green * 255f + 0.5f).toInt() shl 8) or (fill.blue * 255f + 0.5f).toInt()
                assertEquals(want, p and 0xFFFFFF, "hero fill for $level")
            }
        }
    }

    private fun meanLuminance(img: androidx.compose.ui.graphics.ImageBitmap): Float {
        val px = IntArray(img.width * img.height)
        img.readPixels(px)
        return px.map { p -> ((p shr 16 and 0xFF) * 0.2126f + (p shr 8 and 0xFF) * 0.7152f + (p and 0xFF) * 0.0722f) / 255f }.average().toFloat()
    }
}
