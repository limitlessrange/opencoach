package dev.opencoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import dev.opencoach.mobile.ui.components.GcFocusRing
import dev.opencoach.mobile.ui.components.GcListItem
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotFocused
import dev.opencoach.mobile.ui.screens.settings.LocalPageShown
import dev.opencoach.mobile.ui.screens.settings.savedFocus
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.fixedMeal
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.i18n.v4
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.ui.screens.settings.CalendarsPage
import dev.opencoach.mobile.ui.screens.settings.CoachSettingsPage
import dev.opencoach.mobile.ui.screens.settings.FIXED_LINE_TAG
import dev.opencoach.mobile.ui.screens.settings.ModelPickPage
import dev.opencoach.mobile.ui.screens.settings.NotificationWeighPage
import dev.opencoach.mobile.ui.screens.settings.NotifyTags
import dev.opencoach.mobile.ui.screens.settings.WorkoutEditPage
import dev.opencoach.mobile.ui.screens.settings.WorkoutSettingsTags
import dev.opencoach.mobile.ui.screens.settings.focusOnSaved
import kotlin.test.assertNull
import dev.opencoach.mobile.ui.screens.settings.FeedPage
import dev.opencoach.mobile.ui.screens.settings.FixedMealPage
import dev.opencoach.mobile.ui.screens.settings.FixedMealTags
import dev.opencoach.mobile.ui.screens.settings.FocusKeys
import dev.opencoach.mobile.ui.screens.settings.GarminPage
import dev.opencoach.mobile.ui.screens.settings.MealieLinkPage
import dev.opencoach.mobile.ui.screens.settings.SavedFocus
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** #145 (rulings 2026-12-25 §17): after a successful save the focus goes to the row that was changed. One test per kind. */
@OptIn(ExperimentalTestApi::class)
class SavedFocusUiTest {
    private class FixedInput(override val inputMode: InputMode) : InputModeManager {
        override fun requestInputMode(inputMode: InputMode): Boolean = false
    }

    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val breakfast = "6f1c2d3e-0000-4000-8000-000000000001"
    private val lunch = "6f1c2d3e-0000-4000-8000-000000000002"

    @BeforeTest
    @AfterTest
    fun noWish() {
        SavedFocus.wanted.value = null
    }

    @Composable
    private fun Host(routes: Map<String, String>, content: @Composable (AppHost) -> Unit) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes))
            AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 })
        }
        GcTheme(regular = false, darkOverride = false) { CompositionLocalProvider(LocalLang provides Lang.NL) { content(host) } }
    }

    private fun ComposeUiTest.awaitFocus(node: () -> SemanticsNodeInteraction) {
        waitUntil(timeoutMillis = 10_000) { runCatching { node().assertIsFocused() }.isSuccess }
    }

    private fun ComposeUiTest.shown(tag: String) = onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    /** The confirm card draws the verb a second time, above the page's own. */
    private fun ComposeUiTest.confirm(verb: String) {
        val match = hasText(verb) and hasClickAction()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(match).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(match).onFirst().performScrollTo().performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(match).fetchSemanticsNodes().size >= 2 }
        onAllNodes(match).onFirst().performClick()
    }

    @Test
    fun `the wish names a row, a row after a removal, and a new row`() {
        assertTrue(FocusKeys.matches("meal:a", "meal:a"))
        assertFalse(FocusKeys.matches("meal:a", "meal:b"))
        val after = FocusKeys.afterRemoval(listOf("a", "b", "c"), "b", { "meal:$it" }, FocusKeys.MEALS)
        assertEquals("meal:b>meal:c", after, "the next row")
        assertEquals("meal:c>meal:b", FocusKeys.afterRemoval(listOf("a", "b", "c"), "c", { "meal:$it" }, FocusKeys.MEALS), "else the previous one")
        assertEquals("meal:a>meals", FocusKeys.afterRemoval(listOf("a"), "a", { "meal:$it" }, FocusKeys.MEALS), "else the heading")
        assertTrue(FocusKeys.matches(after, "meal:c"))
        assertFalse(FocusKeys.matches(after, "meal:c", present = listOf("meal:b", "meal:c")), "not while the removed row is still there")
        val new = FocusKeys.new("feed", listOf(3, 4))
        assertTrue(FocusKeys.matches(new, FocusKeys.feed(5)))
        assertFalse(FocusKeys.matches(new, FocusKeys.feed(4)), "a row that was there is not the new one")
        assertFalse(FocusKeys.matches(new, FocusKeys.user(5)), "another kind of row")
    }

    /** Coach settings and the fixed meal's editor, as the sheet's stack shows them. */
    @Composable
    private fun Meals(h: AppHost, open: String?, onOpen: (String?) -> Unit) {
        if (open == null) CoachSettingsPage(h.stores.coach, h.stores.plan, { _, id -> onOpen(id) }, onBack = {})
        else FixedMealPage(h.stores.coach, open, onBack = { onOpen(null) })
    }

    private fun ComposeUiTest.meals(routes: Map<String, String>) {
        setContent {
            Host(routes) { h ->
                var open by remember { mutableStateOf<String?>(null) }
                Meals(h, open) { open = it }
            }
        }
    }

    @Test
    fun `a changed row takes the focus`() = runDesktopComposeUiTest(393, 1800) {
        val profile = read("fixed-meals-profile")
        meals(mapOf("/api/coach/profile" to profile, "PUT /api/coach/profile" to profile))
        val row = FixedMealTags.ROW_PREFIX + lunch
        waitUntil(timeoutMillis = 10_000) { shown(row) }
        onNodeWithTag(row).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { shown(FixedMealTags.NAME) }
        onAllNodes(hasSetTextAction()).onFirst().performTextReplacement("Brood met hagelslag")
        onAllNodes(hasText("Opslaan") and hasClickAction()).onFirst().performClick()
        awaitFocus { onNodeWithTag(row) }
    }

    @Test
    fun `the saved row takes the focus itself when the last input was a touch and no ring shows`() = savedRow(InputMode.Touch)

    @Test
    fun `the saved row takes the focus itself and rings for the keyboard`() = savedRow(InputMode.Keyboard)

    /**
     * A settings row as the pages draw it. The desktop lets a `clickable` take the focus in every input mode, so the phone's rule (none
     * after a touch: `Focusability.SystemDefined` on iOS) is laid on it here, nearest to the click, where the platform's default stands.
     */
    private fun savedRow(input: InputMode) = runDesktopComposeUiTest {
        var focus: androidx.compose.ui.focus.FocusManager? = null
        val requester = FocusRequester()
        setContent {
            Host(emptyMap()) {
                CompositionLocalProvider(LocalInputModeManager provides FixedInput(input)) {
                    focus = androidx.compose.ui.platform.LocalFocusManager.current
                    GcListItem(
                        "Wachtwoord", Modifier.savedFocus("x").focusRequester(requester).focusProperties { canFocus = input != InputMode.Touch }.testTag("row"),
                        onClick = {},
                    )
                }
            }
        }
        waitForIdle()
        SavedFocus.wanted.value = "x"
        awaitFocus { onNodeWithTag("row") }
        assertNull(SavedFocus.wanted.value)
        val ring = onNodeWithTag("row").fetchSemanticsNode().config.getOrNull(GcFocusRing) == true
        assertEquals(input == InputMode.Keyboard, ring, "the ring")
        runOnIdle { requireNotNull(focus).clearFocus(force = true) }
        onNodeWithTag("row").assertIsNotFocused()
        // A keyboard's: a Tab stop as ever. A finger's: closed again.
        runOnIdle { assertEquals(input == InputMode.Keyboard, requester.requestFocus()) }
    }

    @Test
    fun `after a removal the row next to it takes the focus`() = runDesktopComposeUiTest(393, 1800) {
        val profile = read("fixed-meals-profile")
        meals(mapOf("/api/coach/profile" to profile, "PUT /api/coach/profile" to profile))
        waitUntil(timeoutMillis = 10_000) { shown(FixedMealTags.ROW_PREFIX + lunch) }
        onNodeWithTag(FixedMealTags.ROW_PREFIX + lunch).performScrollTo().performClick()
        confirm(Lang.NL.fixedMeal["fixedMeal.remove"])
        awaitFocus { onNodeWithTag(FixedMealTags.ROW_PREFIX + breakfast) }
    }

    @Test
    fun `an emptied list gives the focus to its heading`() = runDesktopComposeUiTest(393, 1800) {
        val one = read("fixed-meals-profile").let { json ->
            val root = kotlinx.serialization.json.Json.parseToJsonElement(json) as kotlinx.serialization.json.JsonObject
            val meals = root.getValue("fixedMeals") as kotlinx.serialization.json.JsonArray
            kotlinx.serialization.json.JsonObject(root + ("fixedMeals" to kotlinx.serialization.json.JsonArray(meals.take(1)))).toString()
        }
        val routes = mutableMapOf("/api/coach/profile" to one, "PUT /api/coach/profile" to read("plan-profile"))
        meals(routes)
        waitUntil(timeoutMillis = 10_000) { shown(FixedMealTags.ROW_PREFIX + breakfast) }
        onNodeWithTag(FixedMealTags.ROW_PREFIX + breakfast).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { shown(FixedMealTags.REMOVE) }
        routes["/api/coach/profile"] = read("plan-profile")
        confirm(Lang.NL.fixedMeal["fixedMeal.remove"])
        awaitFocus { onAllNodes(hasText(Lang.NL.fixedMeal["fixedMeal.title"]) and isFocused(), useUnmergedTree = true).onFirst() }
    }

    @Test
    fun `an added item gives the focus to its own row`() = runDesktopComposeUiTest(393, 1800) {
        val before = read("plan-integrations")
        val added = before.replaceFirst("\"feeds\": [", "\"feeds\": [{\"id\": 9, \"label\": \"Sport\", \"status\": \"OK\"},")
            .replaceFirst("\"feeds\":[", "\"feeds\":[{\"id\":9,\"label\":\"Sport\",\"status\":\"OK\"},")
        assertTrue(added != before, "the fixture got the new feed")
        val routes = mutableMapOf("/api/integrations" to before, "POST /api/integrations/calendar/feeds" to "201 {\"id\":9,\"label\":\"Sport\",\"status\":\"OK\"}")
        setContent {
            Host(routes) { h ->
                var adding by remember { mutableStateOf(false) }
                if (adding) FeedPage(h.stores.coach, h.stores.api,onBack = { adding = false })
                else CalendarsPage(h.stores.coach, h.stores.admin, false, { _, _ -> adding = true }, onBack = {})
            }
        }
        val add = androidx.compose.ui.test.hasContentDescription(Lang.NL.plan["settings.calendarAdd"]) and hasClickAction()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(add).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(add).onFirst().performScrollTo().performClick()
        onAllNodes(hasSetTextAction())[0].performTextReplacement("Sport")
        onAllNodes(hasSetTextAction())[1].performTextReplacement("https://example.org/a.ics")
        routes["/api/integrations"] = added
        onAllNodes(hasText("Opslaan") and hasClickAction()).onFirst().performClick()
        awaitFocus { onAllNodes(androidx.compose.ui.test.hasContentDescription("Sport, ", substring = true)).onFirst() }
    }

    @Test
    fun `after Sleutel verwijderen the key row that says Instellen takes the focus`() = runDesktopComposeUiTest(393, 1800) {
        val routes = mutableMapOf("/api/garmin/connection" to read("garmin-connection"), "DELETE /api/garmin/key" to "{}")
        setContent { Host(routes) { h -> GarminPage(h.stores.garmin, { _, _ -> }, onBack = {}) } }
        val verb = Lang.NL.v4.keyRemove
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText(verb) and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        routes["/api/garmin/connection"] = read("garmin-connection").replace("\"CONNECTED\"", "\"NO_KEY\"")
        confirm(verb)
        awaitFocus { onAllNodes(androidx.compose.ui.test.hasContentDescription(Lang.NL.v4.key, substring = true) and hasClickAction()).onFirst() }
    }

    @Test
    fun `after Mealie ontkoppelen the Mealie row takes the focus`() = runDesktopComposeUiTest(393, 1800) {
        val linked = read("plan-integrations")
        val routes = mutableMapOf("/api/integrations" to linked, "DELETE /api/integrations/mealie" to "{}")
        setContent { Host(routes) { h -> MealieLinkPage(h.stores.coach, h.stores.admin, false, { _, _ -> }, onBack = {}) } }
        val verb = Lang.NL.plan["settings.mealieRemove"]
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText(verb) and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        routes["/api/integrations"] = linked.replace(Regex("\"configured\"\\s*:\\s*true"), "\"configured\":false")
        confirm(verb)
        awaitFocus { onAllNodes(androidx.compose.ui.test.hasContentDescription(Lang.NL.plan["settings.mealieConnect"], substring = true)).onFirst() }
    }

    @Test
    fun `an added fixed session takes the focus in the coach draft`() = runDesktopComposeUiTest(393, 2600) {
        setContent { Host(emptyMap()) { h -> CoachSettingsPage(h.stores.coach, h.stores.plan, { _, _ -> }, startPage = "fixed", onBack = {}) } }
        val add = Lang.NL.plan["profile.fixedAddShort"]
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText(add) and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasText(add) and hasClickAction()).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { shown(FIXED_LINE_TAG) }
        awaitFocus { onAllNodesWithTag(FIXED_LINE_TAG, useUnmergedTree = true).onLast() }
    }

    @Test
    fun `a picked model gives the focus to the box it fills`() = runDesktopComposeUiTest(393, 1800) {
        val routes = mapOf("POST /api/coach/connection/models" to """{"models":["gemini-2.5-flash","gemini-2.5-pro"]}""")
        setContent { Host(routes) { h -> ModelPickPage(h.stores.coach, onBack = {}, debug = "demo") } }
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasContentDescription("gemini-2.5-flash")).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasContentDescription("gemini-2.5-flash")).onFirst().performClick()
        assertEquals(FocusKeys.MODEL_FIELD, SavedFocus.wanted.value)
    }

    @Test
    fun `the weigh days row takes the focus after the profile form saved`() = runDesktopComposeUiTest(393, 1800) {
        setContent { Host(mapOf("/api/notifications/settings" to read("notify-settings-plan"))) { h -> NotificationWeighPage(h.stores.notifications, { _, _ -> }, onBack = {}) } }
        waitUntil(timeoutMillis = 10_000) { shown(NotifyTags.WEIGH_DAYS) }
        SavedFocus.wanted.value = FocusKeys.PROFILE
        awaitFocus { onNodeWithTag(NotifyTags.WEIGH_DAYS) }
    }

    @Test
    fun `a saved workout takes the focus in the list`() = runDesktopComposeUiTest(393, 3200) {
        val template = read("adr26-workout-template")
        val routes = mapOf(
            "/api/workouts/templates" to read("adr26-workout-templates"), "/api/workouts/templates/1" to template,
            "PATCH /api/workouts/templates/1" to template, "/api/coach/focus" to read("adr26-coach-focus"),
        )
        setContent {
            Host(routes) { h ->
                var editing by remember { mutableStateOf(true) }
                if (editing) WorkoutEditPage(h.stores.builder, 1L, onBack = { editing = false })
                else CoachSettingsPage(h.stores.coach, h.stores.plan, { _, _ -> }, onBack = {}, builder = h.stores.builder)
            }
        }
        waitUntil(timeoutMillis = 10_000) { shown(WorkoutSettingsTags.NAME) }
        onAllNodes(hasSetTextAction()).onFirst().performTextReplacement("Kracht in de tuin")
        onNodeWithTag(WorkoutSettingsTags.SAVE).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { shown(WorkoutSettingsTags.ROW_PREFIX + 1) }
        awaitFocus { onNodeWithTag(WorkoutSettingsTags.ROW_PREFIX + 1) }
    }

    @Test
    fun `a wish waits until the page says it is on screen`() = runDesktopComposeUiTest(393, 1800) {
        val onScreen = kotlinx.coroutines.flow.MutableStateFlow(false)
        setContent {
            Host(mapOf("/api/notifications/settings" to read("notify-settings-plan"))) { h ->
                CompositionLocalProvider(LocalPageShown provides onScreen) { NotificationWeighPage(h.stores.notifications, { _, _ -> }, onBack = {}) }
            }
        }
        waitUntil(timeoutMillis = 10_000) { shown(NotifyTags.WEIGH_DAYS) }
        SavedFocus.wanted.value = FocusKeys.PROFILE
        waitForIdle()
        mainClock.advanceTimeBy(1_000)
        assertEquals(FocusKeys.PROFILE, SavedFocus.wanted.value, "the wish stays while the page is not on screen")
        onNodeWithTag(NotifyTags.WEIGH_DAYS).assertIsNotFocused()
        onScreen.value = true
        awaitFocus { onNodeWithTag(NotifyTags.WEIGH_DAYS) }
        assertNull(SavedFocus.wanted.value)
    }

    @Test
    fun `an item added before its list was read gives the focus to the heading`() = runDesktopComposeUiTest(393, 1800) {
        val routes = mutableMapOf("/api/integrations" to read("plan-integrations"), "POST /api/integrations/calendar/feeds" to "201 {\"id\":9,\"label\":\"Sport\",\"status\":\"OK\"}")
        var host: AppHost? = null
        setContent {
            Host(routes) { h ->
                host = h
                var adding by remember { mutableStateOf(true) }
                if (adding) FeedPage(h.stores.coach, h.stores.api, onBack = { adding = false })
                else CalendarsPage(h.stores.coach, h.stores.admin, false, { _, _ -> }, onBack = {})
            }
        }
        waitForIdle()
        assertFalse(requireNotNull(host).stores.coach.integrations.state.value is dev.opencoach.mobile.state.LoadState.Data, "the list is not read")
        onAllNodes(hasSetTextAction())[0].performTextReplacement("Sport")
        onAllNodes(hasSetTextAction())[1].performTextReplacement("https://example.org/a.ics")
        onAllNodes(hasText("Opslaan") and hasClickAction()).onFirst().performClick()
        // The section header's box holds the focus, its title under it.
        awaitFocus { onAllNodes(androidx.compose.ui.test.hasAnyDescendant(hasText(Lang.NL.plan["settings.calendar"])) and isFocused(), useUnmergedTree = true).onFirst() }
    }

    @Test
    fun `a heading that could not take the focus stays no Tab stop`() = runDesktopComposeUiTest {
        setContent {
            androidx.compose.foundation.layout.Box(
                Modifier.focusProperties { canFocus = false }.savedFocus(own = true) { it == "x" }.testTag("heading").size(10.dp),
            )
        }
        SavedFocus.wanted.value = "x"
        waitForIdle()
        mainClock.advanceTimeBy(1_000)
        waitForIdle()
        assertNull(SavedFocus.wanted.value, "asked")
        onNodeWithTag("heading").assert(androidx.compose.ui.test.SemanticsMatcher.keyNotDefined(androidx.compose.ui.semantics.SemanticsActions.RequestFocus))
    }

    @Test
    fun `the coach form takes its save hook with it`() = runDesktopComposeUiTest(393, 2600) {
        var host: AppHost? = null
        var open by mutableStateOf(true)
        setContent { Host(emptyMap()) { h -> host = h; if (open) CoachSettingsPage(h.stores.coach, h.stores.plan, { _, _ -> }, startPage = "edit", onBack = {}) } }
        waitUntil(timeoutMillis = 10_000) { host?.stores?.coach?.onDraftSaved != null }
        open = false
        waitForIdle()
        assertNull(requireNotNull(host).stores.coach.onDraftSaved)
    }

    @Test
    fun `a wish no row took is dropped when the settings close, when the session changes and by a new form`() = runDesktopComposeUiTest {
        var host: AppHost? = null
        setContent { Host(emptyMap()) { h -> host = h } }
        waitForIdle()
        val h = requireNotNull(host)
        runOnIdle {
            h.stores
            SavedFocus.wanted.value = FocusKeys.PROFILE
            h.settingsClosed(keepCoachNotice = true)
            assertNull(SavedFocus.wanted.value, "the settings closed")
            SavedFocus.wanted.value = FocusKeys.PROFILE
            assertTrue(h.settings.setServerUrl("http://another"), "another server, so new stores as after a logout")
            h.stores
            assertNull(SavedFocus.wanted.value, "the session changed")
            SavedFocus.wanted.value = FocusKeys.PROFILE
            val form = h.stores.coach.newModelForm(null, "Ollama")
            form.focusOnSaved { FocusKeys.MODEL }
            assertNull(SavedFocus.wanted.value, "a new form")
            SavedFocus.wanted.value = FocusKeys.MODEL_FIELD
            form.focusOnSaved { FocusKeys.MODEL }
            assertEquals(FocusKeys.MODEL_FIELD, SavedFocus.wanted.value, "the same form, found again under its model list, keeps the wish")
        }
    }
}
