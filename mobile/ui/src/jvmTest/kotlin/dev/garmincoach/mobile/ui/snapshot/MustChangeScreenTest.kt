package dev.garmincoach.mobile.ui.snapshot

import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.i18n.EnAuth
import dev.garmincoach.mobile.i18n.EnForms
import dev.garmincoach.mobile.i18n.NlAuth
import dev.garmincoach.mobile.i18n.NlForms
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.state.AuthState
import dev.garmincoach.mobile.ui.App
import dev.garmincoach.mobile.ui.AppHost
import dev.garmincoach.mobile.ui.screens.login.BRAND_GHOST_TAG
import dev.garmincoach.mobile.ui.screens.login.BRAND_MARK_TAG
import dev.garmincoach.mobile.ui.screens.login.BRAND_NAME_TAG
import dev.garmincoach.mobile.ui.theme.GcColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * ADR 0019 U9 on the rendered screen (not only a PNG): the verbatim sentence, exactly one clickable thing ("Uitloggen")
 * and nothing else (no link, no second button); a tap on the button ends the session and shows the login.
 */
@OptIn(ExperimentalTestApi::class)
class MustChangeScreenTest {
    /** R32: the first-login screen is the password form (admin.password words); "Uitloggen" is the bar's cancel. */
    private fun check(lang: String, title: String, intro: String, logout: String) = runDesktopComposeUiTest(393, 852) {
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to lang)))
        val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("status"))
        val host = AppHost(settings, { api }, CoroutineScope(Dispatchers.Unconfined), initialAuth = AuthState.PasswordChangeRequired)
        setContent { App(settings, apiFor = { api }, host = host, darkOverride = false) }
        waitForIdle()
        val texts = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .flatMap { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } }
        assertEquals(true, title in texts && intro in texts && logout in texts, "$lang: title, intro and the logout verb are on screen: $texts")
        assertEquals(false, texts.any { it.contains("web-app") || it.contains("web app") }, "$lang: nothing sends the user to the browser")
        onNodeWithText(logout).performClick()
        // The logout request runs on the mock engine's own thread: wait for the answer.
        waitUntil(timeoutMillis = 5_000) { host.auth.state.value is AuthState.LoginRequired }
        assertEquals(AuthState.LoginRequired(), host.auth.state.value, "$lang: logout returns to login")
    }

    private fun homeCalls(initial: AuthState): List<String> {
        val seen = mutableListOf<String>()
        runDesktopComposeUiTest(393, 852) {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("status", seen = seen))
            val host = AppHost(settings, { api }, CoroutineScope(Dispatchers.Unconfined), initialAuth = initial)
            setContent { App(settings, apiFor = { api }, host = host, darkOverride = false) }
            waitForIdle()
            if (initial is AuthState.Ready) waitUntil(timeoutMillis = 5_000) { synchronized(seen) { "/api/home" in seen } }
        }
        return synchronized(seen) { seen.filter { it == "/api/home" } }
    }

    @Test
    fun `no home call while the password must change or on the login, one once the app runs`() {
        assertEquals(emptyList(), homeCalls(AuthState.PasswordChangeRequired), "must-change screen: no data call")
        assertEquals(emptyList(), homeCalls(AuthState.LoginRequired()), "login screen: no data call")
        assertEquals(true, homeCalls(AuthState.Ready).isNotEmpty(), "Ready: the home is loaded")
    }

    /** A root screen paints its own canvas: in dark the empty area under the form is the dark `bg`, not what lies behind. */
    @Test
    fun `in dark the first login screen paints the dark canvas`() = runDesktopComposeUiTest(393, 852) {
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
        val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("status"))
        val host = AppHost(settings, { api }, CoroutineScope(Dispatchers.Unconfined), initialAuth = AuthState.PasswordChangeRequired)
        setContent { App(settings, apiFor = { api }, host = host, darkOverride = true) }
        waitForIdle()
        val img = onRoot().captureToImage()
        val px = IntArray(img.width * img.height).also { img.readPixels(it) }
        // Bottom quarter, middle: below the three fields at 393 x 852.
        assertEquals(GcColors.Dark.bg.toArgb(), px[(img.height * 9 / 10) * img.width + img.width / 2], "dark canvas under the form")
    }

    /** The first-login screen on App()'s own bar; [afterwards] runs once the screen is up, the intro already played unless [played] is false. */
    private fun brandScreen(played: Boolean, afterwards: ComposeUiTest.() -> Unit) = runDesktopComposeUiTest(393, 852) {
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
        val api = GarminCoachApi("http://fixtures", Snapshots.fixtureClient("status"))
        val host = AppHost(settings, { api }, CoroutineScope(Dispatchers.Unconfined), initialAuth = AuthState.PasswordChangeRequired)
        if (played) host.authIntro.finish()
        mainClock.autoAdvance = false
        setContent { App(settings, apiFor = { api }, host = host, darkOverride = false) }
        mainClock.advanceTimeByFrame()
        afterwards()
    }

    @Test
    fun `the first login screen has one OpenCoach node and a silent ghost`() = brandScreen(played = true) {
        assertEquals(1, onAllNodes(hasContentDescription("OpenCoach")).fetchSemanticsNodes().size, "one merged node")
        assertEquals(0, onAllNodesWithText("OpenCoach").fetchSemanticsNodes().size, "the name is not a second node")
        val ghost = onNodeWithTag(BRAND_GHOST_TAG, useUnmergedTree = true).fetchSemanticsNode()
        assertEquals(listOf("TestTag"), ghost.config.map { it.key.name }, "the ghost has no semantics but its tag")
        // boundsInRoot is cut by the content's clip: the size and the position say where the 330 square really is.
        assertEquals(330, ghost.size.width)
        assertEquals(393f + 120f, ghost.positionInRoot.x + ghost.size.width, "120 past the right edge")
    }

    @Test
    fun `the block sits above the intro and the ghost hangs from the content corner`() = brandScreen(played = true) {
        val mark = onNodeWithTag(BRAND_MARK_TAG, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val name = onNodeWithTag(BRAND_NAME_TAG, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val intro = onNodeWithText(NlForms["password.intro"], useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val ghost = onNodeWithTag(BRAND_GHOST_TAG, useUnmergedTree = true).fetchSemanticsNode().positionInRoot
        assertEquals(76f, mark.width)
        assertEquals(14f, name.top - mark.bottom, "name 14 below the mark")
        assertEquals(28f, intro.top - name.bottom, "intro 28 below the name")
        // The page's 12 top gap: the mark is 12 below the content's top; the ghost 70 above it (no safe-area top added).
        assertEquals(-70f, ghost.y - (mark.top - 12f), "the ghost hangs from the content's top")
    }

    /** FormPage clips the ghost to the content box: it shows below the content's top and never paints over the bar. */
    @Test
    fun `the ghost is cut by the bar and shows under it`() = brandScreen(played = true) {
        val top = (onNodeWithTag(BRAND_MARK_TAG, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top - 12f).toInt()
        val img = onRoot().captureToImage()
        val px = IntArray(img.width * img.height).also { img.readPixels(it) }
        fun at(x: Int, y: Int) = px[y * img.width + x]
        // 3 above the content's top, inside the bar: x 300 lies on the ring (left of the slit) were it not clipped; x 20 is
        // outside the ghost's square. Both must be the bar's own colour.
        assertEquals(at(20, top - 3), at(300, top - 3), "no ghost in the bar strip")
        // Inside the content, on the ring's left side, between the mark and the name: the ghost's colour.
        assertEquals(GcColors.Light.surface2.toArgb(), at(223, top + 95), "the ghost shows below the bar")
    }

    @Test
    fun `after the intro finished the mark is fully drawn at frame 0`() {
        var finalCount = 0
        brandScreen(played = true) { finalCount = markCount() }
        brandScreen(played = true) {
            assertTrue(finalCount > 2000, "the mark has pixels ($finalCount)")
            assertEquals(finalCount, markCount(), "same at frame 0")
            val px = markPixels()
            val side = kotlin.math.sqrt(px.size.toDouble()).toInt()
            assertNotEquals(px[0], px[(side * 0.05).toInt() * side + (side * 0.95).toInt()], "the arrow tip is drawn")
        }
        brandScreen(played = false) {
            assertTrue(markCount() < finalCount * 0.5, "a launch straight into must-change starts the intro (${markCount()} of $finalCount)")
        }
    }

    private fun ComposeUiTest.markPixels(): IntArray {
        val img = onNodeWithTag(BRAND_MARK_TAG, useUnmergedTree = true).captureToImage()
        return IntArray(img.width * img.height).also { img.readPixels(it) }
    }

    private fun ComposeUiTest.markCount(): Int = markPixels().let { px -> px.count { it != px[0] } }

    @Test
    fun `the Dutch first login form shows the admin password words and logs out`() =
        check("nl", NlForms["password.title"], NlForms["password.intro"], NlAuth.mustChangeLogout)

    @Test
    fun `the English first login form shows the admin password words and logs out`() =
        check("en", EnForms["password.title"], EnForms["password.intro"], EnAuth.mustChangeLogout)
}
