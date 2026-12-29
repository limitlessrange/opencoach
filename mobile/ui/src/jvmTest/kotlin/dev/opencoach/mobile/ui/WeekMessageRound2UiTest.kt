package dev.opencoach.mobile.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.forms
import dev.opencoach.mobile.i18n.weekMessage
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.ui.screens.settings.PROFILE_FIXED_TAG
import dev.opencoach.mobile.ui.screens.settings.PROFILE_FOCUS_FIXED
import dev.opencoach.mobile.ui.screens.settings.ProfileFormRoute
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * ADR 0051 step 2, fix round 1: what the review found, on the real screen, with a separate route per week. The clock is pinned: Sunday 2027-01-10 18:30
 * (next week 2027-W02) and Monday 2027-01-11 09:00 (this week 2027-W02, next week 2027-W03).
 */
@OptIn(ExperimentalTestApi::class)
class WeekMessageRound2UiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String) = File(fixtures, "$name.json").readText()
    private fun read(name: String) = fx("adr51-week-message-$name")
    private val w = Lang.NL.weekMessage
    private val sundayNext = "/api/week?week=2027-W02"
    private val mondayNext = "/api/week?week=2027-W03"
    private val reopen = "POST /api/week/plans/412/reopen"
    private val functionsPut = "PUT /api/functions/planning"

    private fun ComposeUiTest.tagged(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun text(n: SemanticsNode): String =
        n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text } ?: n.children.joinToString(" ") { text(it) }
    private fun ComposeUiTest.textOf(tag: String) = text(onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode())
    private fun ComposeUiTest.focused(tag: String) = tagged(tag) && onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Focused) == true
    private fun posts(writes: List<String>, prefix: String) = synchronized(writes) { writes.filter { it.startsWith(prefix) } }

    private class Run(val routes: MutableMap<String, String>, val writes: MutableList<String>)

    private fun ComposeUiTest.app(routes: MutableMap<String, String>, today: String = "2027-01-10", minute: Int = 18 * 60 + 30, status: String = "adr-t4-morning-healing"): Run {
        dev.opencoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val writes = mutableListOf<String>()
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient(status, routes = routes, writes = writes))
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember { AppHost(settings, { api }, scope, initialAuth = AuthState.Ready, todayDate = { today }, minuteOfDay = { minute }) }
            App(settings, apiFor = { api }, host = host, darkOverride = false, a11yOverride = null, todayDate = { today })
        }
        return Run(routes, writes)
    }

    private fun ComposeUiTest.message(tag: String = TodayTags.MESSAGE) {
        waitUntil(timeoutMillis = 10_000) { tagged(tag) }
        rest()
    }

    private fun ComposeUiTest.rest() {
        mainClock.advanceTimeBy(700)
        waitForIdle()
    }

    private fun ComposeUiTest.tap(tag: String) { rest(); onNodeWithTag(tag, useUnmergedTree = true).performClick() }

    // ---- finding 6: the place is the served week against today, never the slot ----

    @Test
    fun `Monday's open proposal stands under the open check-in and is the proposal of this week`() = runDesktopComposeUiTest(393, 3200) {
        app(mutableMapOf("/api/week" to read("monday"), mondayNext to read("none")), today = "2027-01-11", minute = 9 * 60)
        message()
        assertTrue(tagged(TodayTags.MESSAGE_ACCEPT), "the proposal of this week is open on Monday")
        val check = onNodeWithTag(TodayTags.PROMPT, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val card = onNodeWithTag(TodayTags.MESSAGE, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue(card.top >= check.bottom - 1f, "Monday: the card stands under the open check-in (card ${card.top}, check-in bottom ${check.bottom})")
    }

    @Test
    fun `on iPad the Monday card stands in the left column under the check-in`() = runDesktopComposeUiTest(1180, 1500) {
        app(mutableMapOf("/api/week" to read("monday"), mondayNext to read("none")), today = "2027-01-11", minute = 9 * 60)
        message()
        val check = onNodeWithTag(TodayTags.PROMPT, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val card = onNodeWithTag(TodayTags.MESSAGE, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue(card.top >= check.bottom - 1f, "iPad: under the check-in (card ${card.top}, check-in bottom ${check.bottom})")
        assertTrue(card.left < check.right + 1f && card.right <= check.right + 1f, "iPad: in the column of the check-in (card ${card.left}..${card.right}, check-in ..${check.right})")
    }

    // ---- finding 10: the focus goes where the person's tap led, read as Focused on the node ----

    @Test
    fun `after Neem dit plan the line has the focus and after Toch niet the first button`() = runDesktopComposeUiTest(393, 3200) {
        app(mutableMapOf(sundayNext to read("open"), "POST /api/week/plans/412/accept" to read("taken"), reopen to read("open")))
        message()
        tap(TodayTags.MESSAGE_ACCEPT)
        waitUntil(timeoutMillis = 10_000) { focused(TodayTags.MESSAGE_LINE) }
        tap(TodayTags.MESSAGE_UNDO)
        waitUntil(timeoutMillis = 10_000) { focused(TodayTags.MESSAGE_ACCEPT) }
    }

    @Test
    fun `Opnieuw gives the focus to the button it repeats`() = runDesktopComposeUiTest(393, 3200) {
        val r = app(mutableMapOf(sundayNext to read("open"), "POST /api/week/plans/412/accept" to "NETWORK"))
        message()
        tap(TodayTags.MESSAGE_ACCEPT)
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.MESSAGE_RETRY) }
        r.routes["POST /api/week/plans/412/accept"] = read("taken")
        tap(TodayTags.MESSAGE_RETRY)
        waitUntil(timeoutMillis = 10_000) { posts(r.writes, "POST /api/week/plans/412/accept").size == 2 }
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.MESSAGE_LINE) }
        waitUntil(timeoutMillis = 10_000) { focused(TodayTags.MESSAGE_LINE) }
    }

    // ---- finding 15 and the ruling: the refused undo ----

    private fun undoOverRun(ui: ComposeUiTest): Run = with(ui) {
        val r = app(
            mutableMapOf(
                sundayNext to read("skipped"), reopen to "409 " + read("undo-over"),
                "/api/functions" to fx("adr51-functions-planning-yes"), functionsPut to fx("adr51-functions-planning-never"),
            ),
        )
        message()
        tap(TodayTags.MESSAGE_UNDO)
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.MESSAGE_NOTE) }
        r
    }

    @Test
    fun `the refused undo says so in a polite live region and the link is gone`() = runDesktopComposeUiTest(393, 3200) {
        undoOverRun(this)
        assertEquals(w["week.msg.undo.over"], textOf(TodayTags.MESSAGE_NOTE).trim())
        assertEquals(LiveRegionMode.Polite, onNodeWithTag(TodayTags.MESSAGE_NOTE, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.LiveRegion))
        assertFalse(tagged(TodayTags.MESSAGE_UNDO), "a refused undo is not offered again")
        assertEquals(w["week.msg.week"], textOf(TodayTags.MESSAGE_LINK).trim(), "Je week stands where the undo was")
        assertEquals(w["week.msg.stop"], textOf(TodayTags.MESSAGE_STOP).trim(), "Nooit meer sturen stays")
        assertTrue(onNodeWithTag(TodayTags.MESSAGE_LINK, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.left < onNodeWithTag(TodayTags.MESSAGE_STOP, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.left, "Je week on the left")
    }

    // ---- the web's design review taken along ----

    @Test
    fun `Gemaakt zonder coach is the last line under the link and the day starts with a capital`() = runDesktopComposeUiTest(393, 3600) {
        app(mutableMapOf(sundayNext to read("open-rules")))
        message()
        val look = onNodeWithTag(TodayTags.MESSAGE_LOOK, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val rules = onNodeWithTag(TodayTags.MESSAGE_NOTE + ".rules", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue(rules.top >= look.bottom - 1f, "the 'zonder coach' line is under the link: rules ${rules.top}, link ${look.bottom}")
        val week = dev.opencoach.mobile.api.ApiJson.decodeFromString(dev.opencoach.mobile.api.WeekResponse.serializer(), read("open-rules"))
        val first = dev.opencoach.mobile.text.WeekMessageRules.rows(week, "2027-01-10", 18 * 60 + 30).first()
        val day = dev.opencoach.mobile.format.formatWeekdayShort(first.date, Lang.NL).replaceFirstChar(Char::uppercaseChar)
        assertTrue(day.first().isUpperCase())
        assertTrue(onAllNodesWithTag(TodayTags.MESSAGE_ROW, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        assertTrue(
            onAllNodesWithText(day, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(),
            "the row says '$day' with a capital",
        )
    }

    @Test
    fun `the refused undo is not said beside the stopped line and is back after Zet terug with the link still gone`() = runDesktopComposeUiTest(393, 3200) {
        val r = undoOverRun(this)
        // What the server serves follows the answer: no message while help is off, the skipped one again after "Zet terug".
        r.routes[sundayNext] = read("none")
        tap(TodayTags.MESSAGE_STOP)
        waitUntil(timeoutMillis = 10_000) { textOf(TodayTags.MESSAGE_STOP).trim() == w["week.msg.stopped.undo"] }
        assertFalse(tagged(TodayTags.MESSAGE_NOTE), "beside 'Hulp bij plannen staat uit' there is no 'cannot be undone'")
        r.routes[sundayNext] = read("skipped")
        tap(TodayTags.MESSAGE_STOP)
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.MESSAGE_NOTE) }
        assertFalse(tagged(TodayTags.MESSAGE_UNDO), "the refused undo link stays gone")
    }

    // ---- the demo server: the question card's own demo line, nothing to repeat ----

    @Test
    fun `a demo server refusing the take gives the demo line and no Opnieuw`() = runDesktopComposeUiTest(393, 3200) {
        app(mutableMapOf(sundayNext to read("open"), "POST /api/week/plans/412/accept" to """403 {"status":403,"code":"DEMO_READ_ONLY"}"""))
        message()
        tap(TodayTags.MESSAGE_ACCEPT)
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.MESSAGE_FAILED) }
        assertEquals(Lang.NL.forms["err.DEMO_READ_ONLY"], textOf(TodayTags.MESSAGE_FAILED).trim())
        assertFalse(tagged(TodayTags.MESSAGE_RETRY), "a demo server never answers differently: nothing to repeat")
    }

    // ---- ruling 3: the evening note gives way only on a Sunday, by the local day ----

    @Test
    fun `on a Monday the evening note stays beside the message`() = runDesktopComposeUiTest(393, 3200) {
        app(
            mutableMapOf("/api/week" to read("monday"), mondayNext to read("none"), "/api/coach/note" to File(fixtures, "adr27-coach-note-ready.json").readText()),
            today = "2027-01-11", minute = 9 * 60, status = "status",
        )
        message()
        waitUntil(timeoutMillis = 10_000) { tagged(TodayTags.NOTE) }
        assertTrue(tagged(TodayTags.MESSAGE), "a message on Monday")
    }

    // ---- finding 12: "Kies dagen" opens the form at Vaste trainingen ----

    @Test
    fun `the fixed sessions door opens the form with Vaste trainingen at the top`() {
        fun top(focus: String?): Float {
            var y = -1f
            runDesktopComposeUiTest(393, 420) {
                setContent {
                    val scope = rememberCoroutineScope()
                    val host = remember {
                        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
                        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = mapOf("/api/coach/profile" to fx("plan-profile-weigh"))))
                        AppHost(settings, { api }, scope, todayDate = { "2027-01-10" }, minuteOfDay = { 18 * 60 + 30 })
                    }
                    GcTheme(regular = false, darkOverride = false, a11yOverride = null) {
                        CompositionLocalProvider(dev.opencoach.mobile.ui.LocalLang provides Lang.NL) {
                            LaunchedEffect(host) { host.stores.coach.profile.reload() }
                            ProfileFormRoute(host.stores.coach, host.stores.plan, onClose = {}, focus = focus)
                        }
                    }
                }
                waitUntil(timeoutMillis = 10_000) { tagged(PROFILE_FIXED_TAG) }
                waitForIdle()
                y = onAllNodesWithTag(PROFILE_FIXED_TAG, useUnmergedTree = true).fetchSemanticsNodes().first().positionInRoot.y / density.density
            }
            return y
        }
        val plain = top(null)
        val focused = top(PROFILE_FOCUS_FIXED)
        // The last block of the form cannot go to the very top (there is nothing under it to scroll), so it stands as high as the form allows.
        assertTrue(plain > 300f, "without a focus the form starts at Doel: $plain pt")
        assertTrue(focused < plain - 150f, "from Kies dagen the form has scrolled to Vaste trainingen: $focused pt against $plain pt")
    }
}
