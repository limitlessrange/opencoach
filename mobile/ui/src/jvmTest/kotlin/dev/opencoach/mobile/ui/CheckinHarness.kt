package dev.opencoach.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.ui.components.TabBarClearance
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.ui.screens.today.TodayScreen
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/**
 * What the tests and the snapshots of the check-in card (v5 section 13.5) share: Vandaag as the native shell hosts it, on a status fixture
 * (synthetic, edited in place: no spots, provisional, a stored energy), with the writes the app sent.
 */
@OptIn(ExperimentalTestApi::class)
internal object CheckinHarness {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    fun read(name: String) = File(fixtures, "$name.json").readText()

    /** [name]'s fixture with [path] replaced by [value] (the objects on the way must exist). */
    fun edit(json: String, path: List<String>, value: JsonElement): String {
        fun put(o: JsonObject, p: List<String>): JsonObject =
            if (p.size == 1) JsonObject(o + (p.first() to value)) else JsonObject(o + (p.first() to put(o.getValue(p.first()).jsonObject, p.drop(1))))
        return put(Json.parseToJsonElement(json).jsonObject, path).toString()
    }

    fun noSpots(json: String) = edit(json, listOf("recovery", "spots"), JsonArray(emptyList()))
    fun provisional(json: String) = edit(json, listOf("verdict", "provisional"), JsonPrimitive(true))
    fun energy(json: String, level: Int) = edit(json, listOf("verdict", "checkin", "energy"), JsonPrimitive(level))

    /** The status fixture [name] with its first [keep] spots (0..2 in `status`). */
    fun spots(json: String, keep: Int): String {
        val all = Json.parseToJsonElement(json).jsonObject.getValue("recovery").jsonObject.getValue("spots") as JsonArray
        return edit(json, listOf("recovery", "spots"), JsonArray(all.take(keep)))
    }

    /**
     * The status fixture with [spots] listed as open (those in [answered], part -> answer code, answered today) and the check-in as the
     * server holds it. A part in [answered] that is not in [spots] is a spot the server dropped ("Weg") but still keeps the answer of.
     */
    fun statusWith(spots: List<String>, answered: Map<String, String> = emptyMap(), energy: Int? = null, done: Boolean = false): String {
        val all = Json.parseToJsonElement(read("status")).jsonObject.getValue("recovery").jsonObject.getValue("spots") as JsonArray
        val kept = all.map { it.jsonObject }.filter { it.getValue("part").jsonPrimitive.content in spots }
            .map { o -> JsonObject(o + ("answeredToday" to JsonPrimitive(o.getValue("part").jsonPrimitive.content in answered))) }
        val checkin = JsonObject(
            mapOf(
                "done" to JsonPrimitive(done),
                "energy" to (energy?.let { JsonPrimitive(it) } ?: kotlinx.serialization.json.JsonNull),
                "spotAnswers" to JsonArray(answered.map { (p, a) -> JsonObject(mapOf("part" to JsonPrimitive(p), "answer" to JsonPrimitive(a))) }),
            ),
        )
        return edit(edit(read("status"), listOf("recovery", "spots"), JsonArray(kept)), listOf("verdict", "checkin"), checkin)
    }

    /** The scrolling page's area and the floating tab bar of [Today] with insets. */
    const val AREA = "harness.area"
    const val TAB_BAR = "harness.tabbar"

    const val ANKLE = "gastrocnemius-right"
    const val KNEE = "knee-left"
    const val HIP = "hip-flexor-left"

    /**
     * The status fixture with THREE due spots (BL-264): its two spots plus a third made like the knee, as another part (derived from the
     * fixture, synthetic). [answered]: part -> answer code, answered today, as `statusWith`.
     */
    fun threeSpots(answered: Map<String, String> = emptyMap(), energy: Int? = null, done: Boolean = false): String {
        val base = statusWith(listOf(ANKLE, KNEE), answered, energy, done)
        val spots = Json.parseToJsonElement(base).jsonObject.getValue("recovery").jsonObject.getValue("spots") as JsonArray
        val knee = spots.map { it.jsonObject }.first { it.getValue("part").jsonPrimitive.content == KNEE }
        val third = JsonObject(knee + ("part" to JsonPrimitive(HIP)) + ("answeredToday" to JsonPrimitive(HIP in answered)))
        return edit(base, listOf("recovery", "spots"), JsonArray(spots + third))
    }

    private class Shell { val nav = NativeNav({ _, _ -> }, {}) }

    @Composable
    fun Today(
        status: String,
        routes: MutableMap<String, String>,
        writes: MutableList<String>,
        lang: Lang = Lang.NL,
        dark: Boolean = false,
        a11y: PlatformA11y? = null,
        regular: Boolean = false,
        /** Verloop's page (its own "Bijgewerkt ↻" reads the same fetch flag) instead of Vandaag. */
        verloop: Boolean = false,
        /** A response held back until its gate is completed (a slow line), per path. */
        gates: Map<String, kotlinx.coroutines.CompletableDeferred<Unit>> = emptyMap(),
        /** False = the card has left the screen (another tab): its composition is gone, the stores stay. */
        shown: () -> Boolean = { true },
        /** False = Vandaag is kept alive but not on show (what the shell passes as `stripVisible`): the minute tick waits. */
        stripVisible: () -> Boolean = { true },
        /** The app's host, for a test that plays the part of another page (the spot page answering through the store). */
        onHost: (AppHost) -> Unit = {},
        /** Every path asked, reads included (the re-read of the status is a GET). */
        seen: MutableList<String>? = null,
        /** The screen reads the served functions (`/api/functions`), so the Garmin mode (none, pending) shapes Vandaag as in the app. */
        withFunctions: Boolean = false,
        /** The switch "Grote letters en veel contrast". */
        largeText: Boolean = false,
        /**
         * The window as the app's shell gives it: [topInset] (the status bar) and [bottomInset] (the home indicator) are not the page's, and
         * [tabBar] floats over the page's bottom (72 high, tagged [TAB_BAR]; the page's clearance is the shell's `TabBarClearance`). The page
         * itself is tagged [AREA]. All zero/false = the page fills the window (the other tests).
         */
        topInset: Dp = 0.dp,
        bottomInset: Dp = 0.dp,
        tabBar: Boolean = false,
        /** The native shell's clearance (`ScreenViewController`: the safe area's bottom + 16; #84) instead of `TabBarClearance`, and the floating bar's height. */
        clearance: Dp? = null,
        barHeight: Dp = 72.dp,
        /** The device clock in minutes of the day, read each time the page asks (default 12:00); a test moves it. */
        minute: () -> Int = { 12 * 60 },
        /** The page's lifecycle (a test returns to the page through it); null = the harness' own. */
        lifecycleOwner: androidx.lifecycle.LifecycleOwner? = null,
    ) {
        val scope = rememberCoroutineScope()
        val shell = remember { Shell() }
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to lang.name.lowercase())))
            val all = if ("/api/status" in routes) routes else routes.also { it["/api/status"] = status }
            val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("status", routes = all, writes = writes, gates = gates, seen = seen))
            AppHost(settings, { api }, scope, todayDate = { "2026-11-22" }, minuteOfDay = { minute() }).also(onHost)
        }
        GcTheme(regular = regular, darkOverride = dark, a11yOverride = a11y, largeText = largeText) {
            val owners = if (lifecycleOwner != null) arrayOf(androidx.lifecycle.compose.LocalLifecycleOwner provides lifecycleOwner) else emptyArray()
            CompositionLocalProvider(LocalLang provides lang, LocalNativeNav provides shell.nav, LocalBottomClearance provides (clearance ?: if (tabBar) TabBarClearance else 0.dp), *owners) {
                val s = host.stores
                // The page's own ground (as the app's shell gives it, and as PageHost): a snapshot judges the cards against it, not the harness' white.
                Box(Modifier.fillMaxSize().background(Gc.colors.bg)) {
                    Box(Modifier.fillMaxSize().padding(top = topInset, bottom = bottomInset).testTag(AREA)) {
                        if (!shown()) Unit else if (verloop)dev.opencoach.mobile.ui.screens.days.VerloopScreen(s.today, s.api, regular = regular, onSettings = {}, onOpenDay = {}) else TodayScreen(s.today, host.settings.jargon, {}, {}, regular = regular, strength = s.strength, body = s.body, plan = s.plan, food = s.food, foodAdd = s.foodAdd, garmin = s.garmin, coach = s.coach, functions = if (withFunctions) s.functions else null, stripVisible = stripVisible())
                        if (tabBar) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(barHeight).testTag(TAB_BAR))
                    }
                }
            }
        }
    }

    val selectedNode: SemanticsMatcher = SemanticsMatcher.expectValue(SemanticsProperties.Selected, true)

    /** A word of the energy track. */
    fun energyWord(word: String) = hasText(word) and hasAnyAncestor(hasTestTag(TodayTags.ENERGY)) and hasClickAction()

    /** A word of the spot [part]'s track. */
    fun spotWord(part: String, word: String) = hasText(word) and hasAnyAncestor(hasTestTag(TodayTags.CHECK_SPOT + part)) and hasClickAction()

    fun ComposeUiTest.tagged(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes()

    /** The text of the node tagged [tag] (its Text property joined), or null when there is none. */
    fun ComposeUiTest.textOf(tag: String): String? = tagged(tag).firstOrNull()?.config?.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }

    fun ComposeUiTest.tap(matcher: SemanticsMatcher) {
        onAllNodes(matcher).onFirst().performScrollTo().performClick()
    }

    /** Waits until the page has its five words. */
    fun ComposeUiTest.ready() {
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.ENERGY).isNotEmpty() && tagged(TodayTags.CHECK_STATUS).isNotEmpty() }
        waitForIdle()
    }

    /** The top of the node tagged [tag] in the window (unclipped, so a node below the fold reads true). */
    fun ComposeUiTest.top(tag: String): Float = onAllNodesWithTag(tag, useUnmergedTree = true).onFirst().fetchSemanticsNode().positionInRoot.y

    fun ComposeUiTest.rowHeight(tag: String): Int = onAllNodesWithTag(tag, useUnmergedTree = true).onFirst().fetchSemanticsNode().size.height
}
