package dev.garmincoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.api.WeightDirection
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.food
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.text.FoodText
import dev.garmincoach.mobile.ui.screens.food.AddHooks
import dev.garmincoach.mobile.ui.screens.food.FOOD_DAY_MACROS
import dev.garmincoach.mobile.ui.screens.food.FOOD_WEEK_LINE
import dev.garmincoach.mobile.ui.screens.food.FoodDayScreen
import dev.garmincoach.mobile.ui.screens.food.FoodNav
import dev.garmincoach.mobile.ui.screens.food.TargetNav
import dev.garmincoach.mobile.ui.screens.food.TargetScreen
import dev.garmincoach.mobile.ui.screens.food.TargetTags
import dev.garmincoach.mobile.ui.screens.settings.PROFILE_GOAL_REACHED_TAG
import dev.garmincoach.mobile.ui.screens.settings.PROFILE_HOW_TAG
import dev.garmincoach.mobile.ui.screens.settings.PROFILE_PACE_NOTE_TAG
import dev.garmincoach.mobile.ui.screens.settings.ProfileFormRoute
import dev.garmincoach.mobile.ui.screens.settings.SetupPage
import dev.garmincoach.mobile.ui.snapshot.Snapshots
import dev.garmincoach.mobile.ui.theme.GcTheme
import dev.garmincoach.mobile.ui.theme.PlatformA11y
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * ADR 0022 F23 / design D77 in the drawn screens: the direction control of Settings > Coach, Dagdoel's ledger per direction with its doors and
 * notes, the 7-day line under the Eten meter and the setup step GOAL. Synthetic fixtures of :shared. Part of `jvmTest`.
 */
@OptIn(ExperimentalTestApi::class)
class WeightDirectionUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val nb = FoodText.NBSP

    @Composable
    private fun Host(routes: Map<String, String>, a11y: PlatformA11y? = null, content: @Composable (AppHost) -> Unit) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 })
        }
        GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalNativeNav provides NativeNav({ _, _ -> }, {})) { content(host) }
        }
    }

    private fun SemanticsNodeInteractionsProvider.seen(text: String) =
        onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() ||
            onAllNodes(hasContentDescription(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun SemanticsNodeInteractionsProvider.count(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size
    private fun SemanticsNodeInteractionsProvider.chosen(label: String) = onAllNodes(hasText(label) and isSelected()).fetchSemanticsNodes().size == 1
    private fun SemanticsNodeInteractionsProvider.exists(label: String) = onAllNodes(hasText(label)).fetchSemanticsNodes().isNotEmpty()

    // ---- Settings > Coach: the control ----

    private fun androidx.compose.ui.test.ComposeUiTest.form(profile: String, hostOut: ((AppHost) -> Unit)? = null, a11y: PlatformA11y? = null) {
        setContent {
            Host(mapOf("/api/coach/profile" to read(profile)), a11y) { h ->
                hostOut?.invoke(h)
                LaunchedEffect(h) { h.stores.coach.profile.reload(); h.stores.plan.weight.reload() }
                ProfileFormRoute(h.stores.coach, h.stores.plan, onClose = {}, focus = null)
            }
        }
        waitUntil(timeoutMillis = 10_000) { seen("Afvallen of aankomen") }
    }

    @Test
    fun `the form of a LOSE profile selects Afvallen and offers three paces and the LOSE note`() = runDesktopComposeUiTest(393, 2400) {
        form("plan-profile")
        assertTrue(chosen("Afvallen"), "Afvallen is selected")
        assertTrue(exists("Houden") && exists("Aankomen"))
        assertTrue(chosen("0,5"), "the stored pace is selected")
        assertTrue(exists("0,25") && exists("0,75"))
        assertTrue(seen("Hoe snel"), "the pace legend")
        assertTrue(seen(Lang.NL.food["profile.paceNote"]))
        assertEquals(0, count(PROFILE_GOAL_REACHED_TAG))
    }

    @Test
    fun `the form of a GAIN profile offers two paces and the GAIN note`() = runDesktopComposeUiTest(393, 2400) {
        form("plan-profile-gain")
        assertTrue(chosen("Aankomen") && chosen("0,25"))
        assertTrue(exists("0,5"))
        assertFalse(exists("0,75"), "no 0,75 for a gain")
        assertTrue(seen(Lang.NL.food["profile.paceNote.GAIN"]))
        assertEquals(0, count(PROFILE_GOAL_REACHED_TAG), "85 kg as the goal is not reached at 84,2 kg")
    }

    @Test
    fun `the form of a HOLD profile has no pace to choose`() = runDesktopComposeUiTest(393, 2400) {
        form("plan-profile-hold")
        assertTrue(chosen("Houden"))
        assertEquals(0, count(PROFILE_HOW_TAG), "Hoe snel is hidden for Houden")
        assertFalse(seen("Hoe snel"))
        assertTrue(seen(Lang.NL.food["profile.paceNote.HOLD"]))
    }

    @Test
    fun `the form of a profile that chose nothing selects no direction and shows no pace and no note`() = runDesktopComposeUiTest(393, 2400) {
        form("plan-profile-unset")
        assertFalse(chosen("Afvallen") || chosen("Houden") || chosen("Aankomen"), "no segment is selected")
        assertEquals(0, count(PROFILE_HOW_TAG))
        assertEquals(0, count(PROFILE_PACE_NOTE_TAG))
    }

    @Test
    fun `the goal reached note shows when the goal is on the reached side of the weight`() = runDesktopComposeUiTest(393, 2400) {
        form("plan-profile-gain-reached")
        waitUntil(timeoutMillis = 10_000) { count(PROFILE_GOAL_REACHED_TAG) == 1 }
        assertTrue(seen("Met 80${nb}kg als streefgewicht ben je daar al: je dagdoel blijft op wat je verbrandt."))
    }

    @Test
    fun `switching direction pre-selects its default pace before Opslaan and sends nothing`() = runDesktopComposeUiTest(393, 2400) {
        var host: AppHost? = null
        form("plan-profile", { host = it })
        onAllNodes(hasText("Aankomen") and hasClickAction()).onFirst().performScrollTo().performClick()
        waitForIdle()
        // The stored pace stays when GAIN offers it (server and web), else GAIN starts at its default.
        val kept = host?.stores?.coach?.draft?.value?.weightPaceKgPerWeek
        assertTrue(kept == 0.25 || kept == 0.5, "a GAIN pace: $kept")
        assertTrue(chosen("Aankomen") && chosen(if (kept == 0.5) "0,5" else "0,25"), "Aankomen with a pace GAIN offers")
        assertFalse(exists("0,75"))
        assertTrue(seen(Lang.NL.food["profile.paceNote.GAIN"]))
        assertEquals(WeightDirection.GAIN, host.stores.coach.draft.value?.weightDirection)
        onAllNodes(hasText("0,25") and hasClickAction()).onFirst().performScrollTo().performClick()
        waitForIdle()
        assertEquals(0.25, host.stores.coach.draft.value?.weightPaceKgPerWeek)
        onAllNodes(hasText("Houden") and hasClickAction()).onFirst().performScrollTo().performClick()
        waitForIdle()
        assertEquals(0, count(PROFILE_HOW_TAG), "Hoe snel disappears for Houden")
        assertEquals(0.0, host.stores.coach.draft.value?.weightPaceKgPerWeek)
    }

    @Test
    fun `the pace options are spoken with their unit`() = runDesktopComposeUiTest(393, 2400) {
        form("plan-profile")
        assertTrue(onAllNodes(hasContentDescription("0,25 kg per week")).fetchSemanticsNodes().isNotEmpty() || seen("0,25 kg per week"))
        assertTrue(seen("0,75 kg per week"))
    }

    @Test
    fun `at AX5 the control still shows every direction`() = runDesktopComposeUiTest(393, 4800) {
        form("plan-profile-gain", a11y = PlatformA11y.Ax5)
        assertTrue(exists("Afvallen") && exists("Houden") && exists("Aankomen"))
        assertTrue(chosen("Aankomen"))
    }

    // ---- Dagdoel ----

    private fun androidx.compose.ui.test.ComposeUiTest.target(food: String, profile: String? = null, wait: String = Lang.NL.food["target.paceLink"]) {
        setContent { Host(mapOf("/api/food" to read(food)) + (profile?.let { mapOf("/api/coach/profile" to read(it)) } ?: emptyMap())) { h -> TargetScreen(h.stores.food, h.stores.coach, h.stores.plan, TargetNav({}, {})) } }
        waitUntil(timeoutMillis = 10_000) { seen(wait) }
        waitForIdle()
    }

    private fun SemanticsNodeInteractionsProvider.how(): String =
        onAllNodesWithTag(TargetTags.HOW, useUnmergedTree = true).fetchSemanticsNodes().single().config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty()

    @Test
    fun `Dagdoel for GAIN shows its how line the surplus row the cap note and the GAIN doctor line`() = runDesktopComposeUiTest(393, 2400) {
        target("food-gain", "plan-profile-gain")
        assertEquals("Wat je verbrandt, plus wat je wilt aankomen, plus je training.", how())
        assertTrue(seen("Aankomen, 0,5${nb}kg per week: +${nb}440${nb}kcal, begrensd op 0,5${nb}% van je gewicht per week".replace(nb, ' ')), "the spoken ledger row")
        assertEquals(1, count(TargetTags.MEDICAL))
        assertTrue(seen(Lang.NL.food["target.medical.GAIN"]))
        assertFalse(seen("hoe snel je afvalt"), "not the deficit line")
        assertTrue(seen("Afvallen of aankomen, Aankomen, 0,25 kg per week"), "the door reads the profile")
    }

    @Test
    fun `Dagdoel for LOSE keeps its how line and the capped note names the share of the weight`() = runDesktopComposeUiTest(393, 2400) {
        target("food-lose-capped")
        assertEquals("Wat je verbrandt, min wat je wilt afvallen, plus je training.", how())
        assertTrue(seen("Afvallen, 0,75 kg per week: − 770 kcal, begrensd op 1 % van je gewicht per week"))
        assertEquals(1, count(TargetTags.MEDICAL))
        assertTrue(seen(Lang.NL.food["target.medical"]))
    }

    @Test
    fun `Dagdoel for HOLD has the plain how line and no doctor line`() = runDesktopComposeUiTest(393, 2400) {
        target("food-hold", "plan-profile-hold")
        assertEquals("Wat je verbrandt, plus je training.", how())
        assertTrue(seen("Gewicht houden: 0 kcal"))
        assertEquals(0, count(TargetTags.MEDICAL))
    }

    @Test
    fun `Dagdoel when nothing is chosen says until you choose and the door reads Nog niet gekozen`() = runDesktopComposeUiTest(393, 2400) {
        target("food-unset", "plan-profile-unset")
        assertTrue(seen("Gewicht houden: 0 kcal, tot je kiest: afvallen, houden of aankomen"))
        assertTrue(seen("Afvallen of aankomen, Nog niet gekozen"))
        assertEquals(0, count(TargetTags.MEDICAL))
    }

    @Test
    fun `Dagdoel with a reached goal says Streefgewicht bereikt with zero kcal`() = runDesktopComposeUiTest(393, 2400) {
        target("food-gain-reached", "plan-profile-gain")
        assertTrue(seen("Streefgewicht bereikt: 0 kcal"))
        assertEquals(0, count(TargetTags.MEDICAL))
    }

    @Test
    fun `Dagdoel without a loaded profile reads the door value from the target`() = runDesktopComposeUiTest(393, 2400) {
        // The profile route answers with a failure: the door still names what the target was computed with.
        setContent { Host(mapOf("/api/food" to read("food-gain"), "/api/coach/profile" to "500 {\"code\":\"INTERNAL\"}")) { h -> TargetScreen(h.stores.food, h.stores.coach, h.stores.plan, TargetNav({}, {})) } }
        waitUntil(timeoutMillis = 10_000) { seen("Afvallen of aankomen, Aankomen, 0,5 kg per week") }
    }

    // ---- Eten: the 7-day line ----

    private fun androidx.compose.ui.test.ComposeUiTest.day(food: String, a11y: PlatformA11y? = null) {
        setContent {
            Host(mapOf("/api/food" to read(food)), a11y) { h -> FoodDayScreen(h.stores.food, h.stores.foodAdd, FoodNav({}, {}, {}, {}, AddHooks({}, {})), null) }
        }
        waitUntil(timeoutMillis = 10_000) { count(FOOD_DAY_MACROS) > 0 }
        waitForIdle()
    }

    private fun androidx.compose.ui.test.ComposeUiTest.weekLine(): String? =
        onAllNodesWithTag(FOOD_WEEK_LINE, useUnmergedTree = true).fetchSemanticsNodes().singleOrNull()?.config?.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }

    @Test
    fun `the Eten day page shows the 7-day line under the meter and above the macro line`() = runDesktopComposeUiTest(393, 2400) {
        day("food-week-under")
        assertEquals("De laatste 7 dagen at je 1.060${nb}kcal minder dan je dagdoelen samen (6 van de 7 dagen volledig ingevuld).", weekLine())
        val line = onAllNodesWithTag(FOOD_WEEK_LINE, useUnmergedTree = true).fetchSemanticsNodes().single()
        val macros = onAllNodesWithTag(FOOD_DAY_MACROS, useUnmergedTree = true).fetchSemanticsNodes().single()
        assertTrue(line.positionInRoot.y < macros.positionInRoot.y, "the week line comes before the macro line")
        assertEquals(listOf("De laatste 7 dagen at je 1.060 kcal minder dan je dagdoelen samen (6 van de 7 dagen volledig ingevuld)."), line.config.getOrNull(SemanticsProperties.ContentDescription))
    }

    @Test
    fun `the Eten day page over the week and even have their own sentence`() {
        runDesktopComposeUiTest(393, 2400) {
            day("food-week-over")
            assertEquals("De laatste 7 dagen at je 360${nb}kcal meer dan je dagdoelen samen.", weekLine())
        }
        runDesktopComposeUiTest(393, 2400) {
            day("food-week-even")
            assertEquals("De laatste 7 dagen at je ongeveer wat je dagdoelen samen waren (5 van de 7 dagen volledig ingevuld).", weekLine())
        }
    }

    @Test
    fun `the Eten day page without a week balance has no 7-day line`() = runDesktopComposeUiTest(393, 2400) {
        day("food-over")
        assertEquals(0, count(FOOD_WEEK_LINE), "the server sent no weekBalance")
    }

    @Test
    fun `the 7-day line wraps at AX5 and keeps its number with its unit`() = runDesktopComposeUiTest(393, 4800) {
        day("food-week-under", PlatformA11y.Ax5)
        val line = weekLine().orEmpty()
        assertTrue(line.contains("1.060${nb}kcal"), line)
        val node = onAllNodesWithTag(FOOD_WEEK_LINE, useUnmergedTree = true).fetchSemanticsNodes().single()
        assertTrue(node.size.height / density.density > 100f, "the sentence wraps over several lines: ${node.size.height / density.density} dp")
    }

    // ---- the setup step ----

    @Test
    fun `the setup step GOAL opens the profile form at the direction control`() = runDesktopComposeUiTest(393, 1400) {
        val opened = mutableListOf<Pair<String, String>>()
        val setup = """{"steps":[{"id":"GARMIN_KEY","done":true},{"id":"GOAL","done":false},{"id":"COACH_MODEL","done":false}],"show":true}"""
        setContent { Host(mapOf("/api/setup" to setup)) { h -> SetupPage(h.stores.coach, { page, arg -> opened += page to arg }, {}) } }
        waitUntil(timeoutMillis = 10_000) { seen("Afvallen, houden of aankomen") }
        onAllNodes(hasContentDescription("Afvallen, houden of aankomen, ", substring = true) and hasClickAction()).onFirst().performClick()
        assertEquals(listOf("coach-edit" to "pace"), opened)
    }

    @Test
    fun `a done GOAL step is not a door`() = runDesktopComposeUiTest(393, 1400) {
        val opened = mutableListOf<Pair<String, String>>()
        val setup = """{"steps":[{"id":"GARMIN_KEY","done":true},{"id":"GOAL","done":true},{"id":"COACH_MODEL","done":false}],"show":true}"""
        setContent { Host(mapOf("/api/setup" to setup)) { h -> SetupPage(h.stores.coach, { page, arg -> opened += page to arg }, {}) } }
        waitUntil(timeoutMillis = 10_000) { seen("Afvallen, houden of aankomen") }
        assertEquals(0, onAllNodes(hasContentDescription("Afvallen, houden of aankomen, ", substring = true) and hasClickAction()).fetchSemanticsNodes().size)
        assertTrue(opened.isEmpty())
    }
}
