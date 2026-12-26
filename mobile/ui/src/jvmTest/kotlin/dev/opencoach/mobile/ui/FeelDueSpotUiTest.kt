package dev.opencoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.Status
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import dev.opencoach.mobile.api.BodyAnswer
import dev.opencoach.mobile.text.BodyParts
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.TodayStore
import dev.opencoach.mobile.state.WorkoutPager
import kotlinx.coroutines.CompletableDeferred
import dev.opencoach.mobile.ui.screens.today.TodayScreen
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.screens.workouts.FeelTags
import dev.opencoach.mobile.ui.screens.workouts.WorkoutDetailPage
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * D82 (docs/design/v4/notifications.md section 3.1, backlog N6): the follow-ups that are due sit under the workout's feel block in A and B,
 * as Vandaag's own spot rows without "Er doet iets pijn"; a row opens the spot page through the door `spot:<part>` and Back returns to the
 * workout. The status fixture is 2026-11-22 with the left calf (started today), the lower back (since 2026-11-21, due) and the right calf
 * (since 2026-11-19, due); the workout is of 2026-11-22. Synthetic fixtures of :shared only. Part of `jvmTest`.
 */
@OptIn(ExperimentalTestApi::class)
class FeelDueSpotUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private val withNote = File(fixtures, "workout-detail-feel.json").readText()
    private val none = File(fixtures, "workout-detail.json").readText()
    private val statusJson = File(fixtures, "adr-t4-morning-healing.json").readText()
    private val id = 99002077900L

    /** "dag 2" as the app writes it: with a no-break space. */
    private fun day(n: Int) = "dag${Char(0xA0)}$n"

    /** The door's taps, the paths the fake server answered, and the Today store the rows read (set by [Host]). */
    private class Door {
        val opened = mutableListOf<String>()
        val seen = mutableListOf<String>()
        var today: TodayStore? = null
    }

    /** A clock the test moves by hand (days are UTC days). */
    private class Clock(var now: Long = 10 * 3_600_000L) {
        val nowMs: () -> Long = { now }
        val dayOf: (Long) -> Long = { ms -> ms.floorDiv(86_400_000L) }
    }

    /**
     * [clock]: the Today store reads its staleness from it. [prime]: the status is already on show (fresh, as [TodayStore.status].set).
     * [gates]: an answer held back until the gate is completed.
     */
    @Composable
    private fun Host(
        detail: String, door: Door, routes: Map<String, String> = emptyMap(), clock: Clock? = null, prime: Boolean = false,
        gates: Map<String, CompletableDeferred<Unit>> = emptyMap(), ageMs: Long = 0, a11y: dev.opencoach.mobile.ui.theme.PlatformA11y? = null,
    ) {
        val scope = rememberCoroutineScope()
        val host = remember {
            val s = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = OpenCoachApi(
                "http://fixtures",
                Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes + ("/api/workouts/$id" to detail), seen = door.seen, gates = gates),
            )
            AppHost(s, { api }, scope, todayDate = { "2026-11-22" })
        }
        val today = remember(host) {
            val t = if (clock == null) host.stores.today else TodayStore(scope, host.stores.api, nowMs = clock.nowMs, dayOf = clock.dayOf)
            if (prime) t.status.set(ApiJson.decodeFromString<Status>(statusJson))
            if (clock != null) clock.now += ageMs
            door.today = t
            t
        }
        val spotDoor = remember(today) { SpotDoor(today) { door.opened += it } }
        GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalSpotDoor provides spotDoor) {
                WorkoutDetailPage(host.stores.workouts, WorkoutPager(scope, host.stores.api), id) {}
            }
        }
    }

    /** The status read has answered: the request was seen and the Today status is Data (or [asError]: Error). */
    private fun androidx.compose.ui.test.ComposeUiTest.awaitStatus(door: Door, asError: Boolean = false) {
        waitUntil(timeoutMillis = 10_000) {
            val state = door.today?.status?.state?.value
            synchronized(door.seen) { "/api/status" in door.seen } && (if (asError) state is LoadState.Error else state is LoadState.Data<*>)
        }
        waitForIdle()
    }

    private fun SemanticsNodeInteractionsProvider.has(text: String) = onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun androidx.compose.ui.test.ComposeUiTest.tagged(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    /** The status with more open spots, all started before today. */
    private fun statusWithSpots(vararg parts: String): String {
        val s = ApiJson.decodeFromString<Status>(statusJson)
        val base = s.recovery.spots.last()
        val spots = s.recovery.spots.take(1) + parts.mapIndexed { i, p -> base.copy(part = p, since = "2026-11-1$i", day = 12 - i) }
        return ApiJson.encodeToString(Status.serializer(), s.copy(recovery = s.recovery.copy(spots = spots)))
    }

    @Test
    fun `a due spot shows under the feel block in A and in B`() = runDesktopComposeUiTest(393, 2400) {
        setContent { Host(none, Door()) }
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.SPOTS) }
        assertTrue(tagged(FeelTags.GOOD), "state A asks")
        assertTrue(has(day(2)) && has(day(4)), "the due lower back and right calf read like Vandaag's rows")
        assertFalse(has(day(1)), "the calf that started today is not due")
    }

    @Test
    fun `a due spot shows under the saved answer`() = runDesktopComposeUiTest(393, 2400) {
        setContent { Host(withNote, Door()) }
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.SPOTS) }
        assertTrue(tagged(FeelTags.SAVED + "-row"), "state B")
    }

    @Test
    fun `no spot row while the feel is edited`() = runDesktopComposeUiTest(393, 2800) {
        setContent { Host(withNote, Door()) }
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.SPOTS) }
        onNodeWithTag(FeelTags.SAVED + "-row", useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.SAVE) }
        assertFalse(tagged(FeelTags.SPOTS), "the form is the task")
        onNodeWithTag(FeelTags.CANCEL, useUnmergedTree = true).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.SPOTS) }
    }

    @Test
    fun `no spot row on a workout older than yesterday`() = runDesktopComposeUiTest(393, 2400) {
        val old = none.replace("2026-11-22T07:40:00", "2026-11-20T07:40:00")
        val door = Door()
        // The status is already on show and fresh: were the workout's date taken for a day in the window, the rows would draw at once.
        setContent { Host(old, door, prime = true) }
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.GOOD) }
        waitForIdle()
        assertTrue(door.today?.status?.state?.value is LoadState.Data<*>, "the status is there to be read")
        assertFalse(tagged(FeelTags.SPOTS))
        assertFalse(has(day(2)))
        assertFalse(synchronized(door.seen) { "/api/status" in door.seen }, "no status is read for a workout outside today and yesterday")
    }

    @Test
    fun `a workout of yesterday still shows the due spot`() = runDesktopComposeUiTest(393, 2400) {
        setContent { Host(none.replace("2026-11-22T07:40:00", "2026-11-21T07:40:00"), Door()) }
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.SPOTS) }
    }

    @Test
    fun `a spot answered today or started today is not due`() = runDesktopComposeUiTest(393, 2400) {
        // The left calf started today (not due); the other two are answered today.
        val answered = statusJson.replace("\"answeredToday\" : false", "\"answeredToday\" : true")
        val door = Door()
        setContent { Host(none, door, mapOf("/api/status" to answered)) }
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.GOOD) }
        awaitStatus(door)
        assertFalse(tagged(FeelTags.SPOTS))
        assertFalse(has(day(1)), "the calf of today is not a row")
    }

    @Test
    fun `at most two spot rows and the en N andere row`() = runDesktopComposeUiTest(393, 3000) {
        setContent { Host(none, Door(), mapOf("/api/status" to statusWithSpots("knee-left", "knee-right", "neck", "hip-left"))) }
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.SPOTS) }
        assertTrue(has("en 2 andere"), "four due spots: two rows, then the rest")
        assertEquals(2, listOf(12, 11, 10, 9).count { has(day(it)) }, "two rows with a day")
    }

    /** D3: the words "en 1 andere" start where the names of the rows above them start (the mark and its 8 are the same width in every row), at xxxl and AX5. */
    @Test
    fun `the en N andere row starts its words where the names of the spot rows start at xxxl and AX5`() {
        for (a11y in listOf(dev.opencoach.mobile.ui.snapshot.XxxLarge, dev.opencoach.mobile.ui.theme.PlatformA11y.Ax5)) for (width in listOf(320, 393)) runDesktopComposeUiTest(width, 6000) {
            setContent { Host(none, Door(), mapOf("/api/status" to statusWithSpots("knee-left", "knee-right", "neck")), a11y = a11y) }
            waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.SPOTS) }
            waitForIdle()
            fun left(text: String) = onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().minOf { it.positionInRoot.x }
            val more = left("en 1 andere")
            val marks = onAllNodes(androidx.compose.ui.test.SemanticsMatcher("a spot mark") { n -> n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag)?.startsWith(TodayTags.SPOT_MARK) == true }, useUnmergedTree = true).fetchSemanticsNodes()
            assertEquals(2, marks.size, "$width: two spot rows")
            val name = marks.first().let { it.positionInRoot.x + it.size.width } + 8f * density.density
            assertEquals(name, more, 1f, "$width: the names start at $name, the words of the more row at $more")
        }
    }

    @Test
    fun `the feel block never shows Er doet iets pijn`() = runDesktopComposeUiTest(393, 2400) {
        setContent { Host(none, Door()) }
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.SPOTS) }
        assertFalse(has("Er doet iets pijn"))
        assertFalse(tagged(TodayTags.SPOT_NEW))
    }

    @Test
    fun `a spot row hands its part to the door spot`() = runDesktopComposeUiTest(393, 2400) {
        val door = Door()
        setContent { Host(none, door) }
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.SPOTS) }
        onAllNodes(hasContentDescription(day(2), substring = true)).onFirst().performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { door.opened.isNotEmpty() }
        assertEquals(listOf("lower-back"), door.opened)
    }

    @Test
    fun `without the door there is no row and no error`() = runDesktopComposeUiTest(393, 2400) {
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember {
                val s = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
                AppHost(s, { OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = mapOf("/api/workouts/$id" to none))) }, scope, todayDate = { "2026-11-22" })
            }
            GcTheme(regular = false, darkOverride = false) {
                CompositionLocalProvider(LocalLang provides Lang.NL) { WorkoutDetailPage(host.stores.workouts, WorkoutPager(scope, host.stores.api), id) {} }
            }
        }
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.GOOD) }
        assertFalse(tagged(FeelTags.SPOTS))
    }

    @Test
    fun `a failed status read shows no spot row and no error`() = runDesktopComposeUiTest(393, 2400) {
        val door = Door()
        setContent { Host(none, door, mapOf("/api/status" to "500 {\"code\":\"BOOM\"}")) }
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.GOOD) }
        awaitStatus(door, asError = true)
        assertFalse(tagged(FeelTags.SPOTS))
        assertFalse(has("Niet opgeslagen"))
    }

    @Test
    fun `a spot answered on its page is gone from the rows at once and stays gone`() = runDesktopComposeUiTest(393, 2400) {
        val door = Door()
        setContent { Host(none, door) }
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.SPOTS) }
        assertTrue(has(day(2)) && has(day(4)))
        // The tap on the spot page (the store call it makes), then Back within the 1.2 s before the re-read: the row must not wait for it.
        door.today?.answerSpot("lower-back", BodyAnswer.BETTER)
        waitUntil(timeoutMillis = 10_000) { door.today?.saved?.value?.contains("lower-back") == true }
        waitForIdle()
        assertFalse(has(day(2)), "the answered spot is no row")
        assertTrue(has(day(4)), "the other due spot stays")
        // The re-read comes (the status fixture still lists the spot as open): the row does not come back, nothing changes.
        waitUntil(timeoutMillis = 10_000) { synchronized(door.seen) { door.seen.count { it == "/api/status" } >= 2 } }
        waitForIdle()
        assertFalse(has(day(2)))
        assertTrue(has(day(4)))
    }

    @Test
    fun `a fresh cached status draws its rows at once without a read`() = runDesktopComposeUiTest(393, 2400) {
        val door = Door()
        setContent { Host(none, door, clock = Clock(), prime = true) }
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.SPOTS) }
        waitForIdle()
        assertFalse(synchronized(door.seen) { "/api/status" in door.seen }, "a fresh status is not read again")
    }

    @Test
    fun `a stale cached status draws no rows until its re-read answered`() = runDesktopComposeUiTest(393, 2400) {
        val door = Door()
        val clock = Clock()
        val gate = CompletableDeferred<Unit>()
        // The cached status is two days old; the read for today is held back.
        setContent { Host(none, door, clock = clock, prime = true, ageMs = 2 * 86_400_000L, gates = mapOf("/api/status" to gate)) }
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.GOOD) }
        waitUntil(timeoutMillis = 10_000) { (door.today?.status?.state?.value as? LoadState.Data<*>)?.refreshing == true }
        waitForIdle()
        assertFalse(tagged(FeelTags.SPOTS), "yesterday's verdict is not drawn while the read for today runs")
        assertFalse(has(day(2)))
        gate.complete(Unit)
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.SPOTS) }
        assertTrue(has(day(2)))
    }

    @Test
    fun `Vandaag still shows Er doet iets pijn`() = runDesktopComposeUiTest(393, 3000) {
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember {
                val s = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
                AppHost(s, { OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing")) }, scope, todayDate = { "2026-11-22" })
            }
            GcTheme(regular = false, darkOverride = false) {
                CompositionLocalProvider(LocalLang provides Lang.NL) {
                    val st = host.stores
                    TodayScreen(st.today, host.settings.jargon, {}, {}, regular = false, strength = st.strength, body = st.body, plan = st.plan, food = st.food, foodAdd = st.foodAdd, garmin = st.garmin, coach = st.coach)
                }
            }
        }
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.SPOT_NEW) }
        assertTrue(has("Er doet iets pijn"))
    }

    @Test
    fun `a spot row opens the spot page of that part and Back returns to the workout`() = runDesktopComposeUiTest(393, 2400) {
        val doors = startApp()
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.SPOTS) }
        onAllNodes(hasContentDescription(day(2), substring = true)).onFirst().performScrollTo().performClick()
        // The spot page replaces the workout; its back link says where it goes.
        waitUntil(timeoutMillis = 10_000) { !tagged(FeelTags.SPOTS) && has("‹") }
        assertFalse(tagged(FeelTags.GOOD), "the workout is behind the spot page")
        // The back link names where Back goes: the workout's list (Trainingen), not Vandaag; the page is the lower back's.
        val back = onAllNodes(hasText("‹", substring = true) and hasClickAction()).onFirst()
        back.assertTextContains("Trainingen", substring = true)
        assertFalse(has("‹ Vandaag"))
        assertTrue(has(BodyParts.label("lower-back", Lang.NL)), "the page is the spot page of the lower back")
        assertTrue(doors.isNotEmpty())
        back.performClick()
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.GOOD) }
        assertTrue(tagged(FeelTags.SPOTS), "back on the workout, no tab switch")
    }

    @Test
    fun `a door used while the spot page is open leaves the spot page`() = runDesktopComposeUiTest(393, 2400) {
        val doors = startApp()
        waitUntil(timeoutMillis = 10_000) { tagged(FeelTags.SPOTS) }
        onAllNodes(hasContentDescription(day(2), substring = true)).onFirst().performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { !tagged(FeelTags.SPOTS) && has("‹") }
        assertTrue(has(BodyParts.label("lower-back", Lang.NL)))
        // A door such as Eten's (what Settings or a link would use) lands on that page, not behind the spot page.
        runOnIdle { doors.single()("food") }
        waitForIdle()
        assertFalse(has(BodyParts.label("lower-back", Lang.NL)), "the spot page is gone")
        assertFalse(has("‹ Trainingen"))
        assertFalse(tagged(FeelTags.GOOD), "and so is the workout: the Eten tab is the page")
    }

    /** The whole app on the workout of [id] (Compose chrome); returns the door functions the app handed out. */
    private fun androidx.compose.ui.test.ComposeUiTest.startApp(): List<(String) -> Unit> {
        dev.opencoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val settings = AppSettings(
            InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl", AppSettings.INITIAL_TAB to "workouts", AppSettings.INITIAL_DETAIL to id.toString())),
        )
        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", spotEpisodes = true, routes = mapOf("/api/workouts/$id" to none)))
        val doors = mutableListOf<(String) -> Unit>()
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember { AppHost(settings, { api }, scope, initialAuth = dev.opencoach.mobile.state.AuthState.Ready, todayDate = { "2026-11-22" }) }
            App(settings, apiFor = { api }, host = host, darkOverride = false, todayDate = { "2026-11-22" }, doors = { doors += it })
        }
        return doors
    }
}
