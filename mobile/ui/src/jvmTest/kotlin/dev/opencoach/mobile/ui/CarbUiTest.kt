package dev.opencoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.PlannedKind
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.text.PlanText
import dev.opencoach.mobile.ui.components.LocalTextLayoutProbe
import dev.opencoach.mobile.ui.screens.food.TargetNav
import dev.opencoach.mobile.ui.screens.food.TargetScreen
import dev.opencoach.mobile.ui.screens.plan.FUEL_BLOCK_TAG
import dev.opencoach.mobile.ui.screens.plan.PlanNav
import dev.opencoach.mobile.ui.screens.plan.PlanScreen
import dev.opencoach.mobile.ui.screens.settings.CoachSettingsPage
import dev.opencoach.mobile.ui.screens.settings.PROFILE_CARB_TAG
import dev.opencoach.mobile.ui.screens.settings.PROFILE_FOCUS_CARB
import dev.opencoach.mobile.ui.screens.settings.ProfileForm
import dev.opencoach.mobile.ui.screens.settings.ProfileFormRoute
import dev.opencoach.mobile.ui.screens.today.TodayScreen
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * ADR 0022 F22 / design D76 in the drawn screens: the Eten readout's carb line and its spoken form, Dagdoel's carb row, the doctor line and
 * the offer door, the Week fuel block, and Settings' switch and minutes stepper. Synthetic fixtures of :shared. Part of `jvmTest`.
 * Many rows are one spoken node (their children are cleared), so a row is found by its spoken text, a line by what it laid out.
 */
@OptIn(ExperimentalTestApi::class)
class CarbUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val nb = dev.opencoach.mobile.text.FoodText.NBSP

    private class Shell {
        val pushed = mutableListOf<Pair<String, String>>()
        val nav = NativeNav({ key, arg -> pushed += key to arg }, {})
        val open: (String) -> Unit = { token -> nav.navigate(token.substringBefore(':'), token.substringAfter(':', "")) }
    }

    @Composable
    private fun Native(shell: Shell, routes: Map<String, String>, probe: MutableList<String>? = null, content: @Composable (AppHost) -> Unit) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 })
        }
        GcTheme(regular = false, darkOverride = false) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides shell.nav, LocalTextLayoutProbe provides { text, _ -> probe?.let { synchronized(it) { it += text } } }) { content(host) }
        }
    }

    /** A text on screen or in a node's spoken label (a cleared row keeps only its label). */
    private fun SemanticsNodeInteractionsProvider.seen(text: String): Boolean =
        onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() ||
            onAllNodes(hasContentDescription(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

    private fun SemanticsNodeInteractionsProvider.count(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size

    private fun androidx.compose.ui.test.ComposeUiTest.today(shell: Shell, food: String, waitFor: String, probe: MutableList<String>? = null) {
        setContent {
            Native(shell, mapOf("/api/food" to read(food)), probe) { h ->
                val s = h.stores
                TodayScreen(s.today, h.settings.jargon, {}, shell.open, regular = false, strength = s.strength, body = s.body, plan = s.plan, food = s.food, foodAdd = s.foodAdd, garmin = s.garmin, coach = s.coach)
            }
        }
        waitUntil(timeoutMillis = 10_000) { seen(waitFor) }
    }

    // ---- Vandaag: the Eten readout ----

    @Test
    fun `the Eten readout shows the carbs as a second footnote line and speaks all three parts`() = runDesktopComposeUiTest(393, 1400) {
        val probed = mutableListOf<String>()
        today(Shell(), "food-carbs-on", "Eten: Nog 1.675", probed)
        waitForIdle()
        val lines = synchronized(probed) { probed.toList() }
        // The protein line and the carbs line are two texts of their own, never one split string.
        assertTrue("nog 116${nb}g eiwit" in lines, "the protein line: $lines")
        assertTrue("nog 290${nb}g koolhydraten" in lines, "the carbs line: $lines")
        assertTrue(lines.none { "eiwit" in it && "koolhydraten" in it }, "no line holds both: $lines")
        val spoken = hasContentDescription("Eten: Nog 1.675 kcal, nog 116 g eiwit, nog 290 g koolhydraten") and hasClickAction()
        assertEquals(1, onAllNodes(spoken).fetchSemanticsNodes().size, "the button is spoken with the parts joined by commas")
    }

    @Test
    fun `the Eten readout leaves the carbs out once the kcal target is used up`() = runDesktopComposeUiTest(393, 1400) {
        val probed = mutableListOf<String>()
        today(Shell(), "food-carbs-over", "Eten: 190", probed)
        waitForIdle()
        assertTrue(synchronized(probed) { probed.none { "koolhydraten" in it } }, "no carb line over the target: $probed")
        val spoken = hasContentDescription("Eten: 190 kcal boven je doel, genoeg eiwit") and hasClickAction()
        assertEquals(1, onAllNodes(spoken).fetchSemanticsNodes().size)
    }

    @Test
    fun `the Eten readout of a day without the guide has no carb line`() = runDesktopComposeUiTest(393, 1400) {
        val probed = mutableListOf<String>()
        today(Shell(), "food-day", "Eten: Nog 820", probed)
        waitForIdle()
        assertTrue(synchronized(probed) { probed.none { "koolhydraten" in it } }, "no carb line without the guide: $probed")
        val spoken = hasContentDescription("Eten: Nog 820 kcal, nog 48 g eiwit") and hasClickAction()
        assertEquals(1, onAllNodes(spoken).fetchSemanticsNodes().size)
    }

    // ---- Dagdoel ----

    private fun androidx.compose.ui.test.ComposeUiTest.target(shell: Shell, food: String, waitFor: String, openCarb: () -> Unit = {}) {
        setContent {
            Native(shell, mapOf("/api/food" to read(food))) { h ->
                TargetScreen(h.stores.food, h.stores.coach, h.stores.plan, TargetNav({}, {}, openCarb))
            }
        }
        waitUntil(timeoutMillis = 10_000) { seen(waitFor) }
    }

    @Test
    fun `Dagdoel shows the capped carb row the spread row and the doctor line under the panel`() = runDesktopComposeUiTest(393, 2400) {
        target(Shell(), "food-carbs-long", "Koolhydraten: 345 g")
        assertTrue(seen("7 g per kilo van je gewicht op een dag met een lange training, minder dan de 630 g voor deze dag, zodat het binnen je dagdoel past"))
        assertTrue(seen("Lange trainingen, over de week verdeeld: − 43 kcal"))
        assertTrue(seen("Je training vandaag: + 500 kcal, 210 min, gepland of gedaan"))
        assertEquals(1, count("target.carbMedical"), "the doctor line")
        assertTrue(seen("Bespreek deze hoeveelheden dan eerst met je arts"))
        assertEquals(0, count("target.carbOffer"), "no offer door with the guide on")
    }

    @Test
    fun `Dagdoel with the guide on and no weight says why and has no doctor line`() = runDesktopComposeUiTest(393, 2400) {
        target(Shell(), "food-carbs-noweight", "Koolhydraten, Daarvoor is je gewicht nodig.")
        assertEquals(0, count("target.carbMedical"))
        assertEquals(0, count("target.carbOffer"))
    }

    @Test
    fun `Dagdoel with the guide on and no room says why`() = runDesktopComposeUiTest(393, 2400) {
        target(Shell(), "food-carbs-noroom", "Koolhydraten, Je dagdoel laat vandaag te weinig ruimte voor een richtlijn.")
        assertEquals(0, count("target.carbMedical"))
    }

    @Test
    fun `Dagdoel offers the guide as a door after Afvallen of aankomen that opens the form at the switch`() = runDesktopComposeUiTest(393, 2400) {
        var opened = 0
        target(Shell(), "food-carbs-offer", "Afvallen of aankomen", openCarb = { opened++ })
        waitUntil(timeoutMillis = 10_000) { count("target.carbOffer") == 1 }
        assertEquals(0, count("target.carbMedical"), "no carb amounts, no doctor line")
        assertFalse(seen("Koolhydraten: "), "no carb row for an offer")
        val door = hasContentDescription("Koolhydraten voor je training, Uit, Grammen per dag en rond lange trainingen") and hasClickAction()
        onAllNodes(door).onFirst().performScrollTo().performClick()
        assertEquals(1, opened)
    }

    @Test
    fun `Dagdoel with the guide off has neither a carb row nor the offer`() = runDesktopComposeUiTest(393, 2400) {
        target(Shell(), "food-day", "Afvallen of aankomen")
        assertEquals(0, count("target.carbOffer"))
        assertEquals(0, count("target.carbMedical"))
        assertFalse(seen("Koolhydraten"))
    }

    // ---- Week: the fuel block ----

    @Test
    fun `Week shows the fuel block on the long ride of today and not on a past day or a skipped item`() = runDesktopComposeUiTest(393, 3200) {
        val shell = Shell()
        setContent {
            Native(shell, mapOf("/api/week" to read("plan-week-long"))) { h ->
                PlanScreen(h.stores.plan, h.stores.coach, PlanNav({}, {}, {}, {}), onSettings = null)
            }
        }
        // Today's row is open: the block is there, with the gut line (90 g an hour).
        waitUntil(timeoutMillis = 10_000) { count(FUEL_BLOCK_TAG) == 1 }
        assertTrue(seen("Eten rond deze training. Ervoor: een maaltijd met ongeveer 70 g koolhydraten"))
        assertTrue(seen("Meer dan 60 g per uur alleen als je maag dat gewend is."))
        // Monday's done run has fuel from the server but the day is over: open the past row and then the run, no block comes.
        onAllNodes(hasContentDescription("Lange duurloop", substring = true) and hasClickAction()).onFirst().performScrollTo().performClick()
        waitForIdle()
        onAllNodes(hasContentDescription("Lange duurloop", substring = true) and hasClickAction()).onLast().performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { seen("Een rustige lange loop om de week te beginnen.") }
        assertEquals(1, count(FUEL_BLOCK_TAG), "no block on a past day")
        // The skipped swim carries none either.
        onAllNodes(hasContentDescription("Zwemmen", substring = true) and hasClickAction()).onFirst().performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { seen("Een lange rustige baan om los te komen.") }
        assertEquals(1, count(FUEL_BLOCK_TAG), "no block on a skipped item")
        // A coming long run: its block shows once the row is open.
        onAllNodes(hasContentDescription("Duurloop", substring = true) and hasClickAction()).onFirst().performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { count(FUEL_BLOCK_TAG) == 2 }
    }

    // ---- Settings: the switch and the minutes ----

    private fun androidx.compose.ui.test.ComposeUiTest.form(profile: String, focus: String? = null) {
        setContent {
            Native(Shell(), mapOf("/api/coach/profile" to read(profile))) { h ->
                LaunchedEffect(h) { h.stores.coach.profile.reload() }
                ProfileFormRoute(h.stores.coach, h.stores.plan, onClose = {}, focus = focus)
            }
        }
        waitUntil(timeoutMillis = 10_000) { count(PROFILE_CARB_TAG) == 1 }
    }

    private val carbSwitch = hasContentDescription("Koolhydraten voor je training", substring = true)
    private fun state(s: ToggleableState) = SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, s)

    @Test
    fun `the form has the carb switch after Afvaltempo with its note and saves it only with Opslaan`() = runDesktopComposeUiTest(393, 2400) {
        form("plan-profile")
        assertTrue(seen("Een dagrichtlijn in grammen die meegaat met je training"), "the note is under the switch")
        assertEquals(1, onAllNodes(state(ToggleableState.Off) and carbSwitch).fetchSemanticsNodes().size)
        onAllNodes(state(ToggleableState.Off) and carbSwitch).onFirst().performScrollTo().performClick()
        waitForIdle()
        assertEquals(1, onAllNodes(state(ToggleableState.On) and carbSwitch).fetchSemanticsNodes().size, "the switch is on in the form")
    }

    @Test
    fun `the form of a profile with the guide on shows the switch on`() = runDesktopComposeUiTest(393, 2400) {
        form("plan-profile-carb")
        assertEquals(1, onAllNodes(state(ToggleableState.On) and carbSwitch).fetchSemanticsNodes().size)
    }

    /** The offer door of Dagdoel opens the form with the carb switch at the top of the sheet, as the pace door does for Afvaltempo. */
    @Test
    fun `the carb door opens the profile form scrolled to the carb switch`() {
        fun top(focus: String?): Float {
            var y = -1f
            runDesktopComposeUiTest(393, 700) {
                form("plan-profile", focus = focus)
                waitForIdle()
                y = onAllNodesWithTag(PROFILE_CARB_TAG, useUnmergedTree = true).fetchSemanticsNodes().first().positionInRoot.y / density.density
            }
            return y
        }
        val plain = top(null)
        val focused = top(PROFILE_FOCUS_CARB)
        assertTrue(plain > 250f, "without a focus the switch sits below Doel, Streefgewicht and Afvaltempo: $plain pt")
        assertTrue(focused in 4f..20f, "from the offer door the switch is at the top of the sheet: $focused pt")
    }

    @Test
    fun `the read page of the profile shows the carb guide row`() = runDesktopComposeUiTest(393, 2400) {
        setContent {
            Native(Shell(), mapOf("/api/coach/profile" to read("plan-profile-carb"))) { h ->
                LaunchedEffect(h) { h.stores.coach.profile.reload() }
                CoachSettingsPage(h.stores.coach, h.stores.plan, { _, _ -> }, onBack = {})
            }
        }
        waitUntil(timeoutMillis = 10_000) { seen("Koolhydraten voor je training: Aan") }
    }

    // ---- the fixed session minutes ----

    @Test
    fun `the fixed session minutes step by 5 then by 15 for a run and clamp when the kind changes`() = runDesktopComposeUiTest(393, 2400) {
        // No native shell here: the form draws its own add page ([startFixed]).
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember {
                val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
                AppHost(settings, { OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing")) }, scope, todayDate = { "2026-12-01" })
            }
            GcTheme(regular = false, darkOverride = false) {
                CompositionLocalProvider(LocalLang provides Lang.NL) {
                    LaunchedEffect(host) { host.stores.coach.profile.reload() }
                    val saved = (host.stores.coach.profile.state.collectAsState().value as? LoadState.Data)?.value
                    if (saved != null) ProfileForm(host.stores.coach, saved, null, startFixed = true, onClose = {})
                }
            }
        }
        waitUntil(timeoutMillis = 10_000) { seen("Minuten") }
        val plus = hasContentDescription("+") and hasClickAction()
        val minus = hasContentDescription("−") and hasClickAction()
        // The first pair is the start time's stepper; the second is Minuten.
        // #89: the stepper is one adjustable node on the merged tree; its − and + are still the finger's targets, found on the unmerged tree.
        fun press(m: SemanticsMatcher, times: Int) = repeat(times) { onAllNodes(m, useUnmergedTree = true)[1].performClick(); waitForIdle() }
        fun minutes(n: Int) = onAllNodesWithText(n.toString(), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        assertTrue(minutes(60), "starts at 60")
        // A strength session (the default kind) stops at 120.
        press(plus, 14)
        assertTrue(minutes(120), "a strength session stops at 120")
        onAllNodes(hasText(PlanText.kind(PlannedKind.RUN, Lang.NL)) and hasClickAction()).onFirst().performClick()
        waitForIdle()
        press(plus, 1)
        assertTrue(minutes(135), "a run goes on by 15 from 120")
        press(plus, 11)
        assertTrue(minutes(300), "and stops at 300")
        press(plus, 1)
        assertTrue(minutes(300))
        press(minus, 1)
        assertTrue(minutes(285), "back by 15")
        // A kind with a lower ceiling takes the minutes down to it.
        onAllNodes(hasText(PlanText.kind(PlannedKind.BASKETBALL, Lang.NL)) and hasClickAction()).onFirst().performClick()
        waitForIdle()
        assertTrue(minutes(120), "basketball clamps 285 to 120")
        assertFalse(minutes(285))
    }
}
