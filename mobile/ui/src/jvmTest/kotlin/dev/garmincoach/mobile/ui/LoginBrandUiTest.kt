package dev.garmincoach.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.ui.screens.login.CHECKING_SPINNER_TAG
import dev.garmincoach.mobile.ui.screens.login.LocalGhostInsets
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.auth.InMemoryTokenStore
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.settings.AppSettings
import dev.garmincoach.mobile.settings.InMemoryStore
import dev.garmincoach.mobile.state.AuthState
import dev.garmincoach.mobile.state.AuthStore
import dev.garmincoach.mobile.state.LoginError
import dev.garmincoach.mobile.ui.screens.login.AuthIntro
import dev.garmincoach.mobile.ui.screens.login.AuthIntroTiming
import dev.garmincoach.mobile.ui.screens.login.BRAND_GHOST_TAG
import dev.garmincoach.mobile.ui.screens.login.BRAND_MARK_TAG
import dev.garmincoach.mobile.ui.screens.login.CheckingFrame
import dev.garmincoach.mobile.ui.screens.login.LocalAuthIntro
import dev.garmincoach.mobile.ui.screens.login.LoginScreen
import dev.garmincoach.mobile.ui.theme.Gc
import dev.garmincoach.mobile.ui.theme.GcTheme
import dev.garmincoach.mobile.ui.theme.PlatformA11y
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * The auth screens' brand block (docs/design/brand/login.md: the 76 dp OpenCoach mark in accentText, the name, the ghost mark, the entry animation)
 * and the login button (the real Primary). ADR 0039 phase 1.
 */
@OptIn(ExperimentalTestApi::class)
class LoginBrandUiTest {
    private fun settings() = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))

    private fun isButton(label: String) = SemanticsMatcher("button $label") { n ->
        n.config.getOrNull(SemanticsProperties.Role) == Role.Button && n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true
    }

    private fun login(busy: Boolean, requests: MutableList<String>): Pair<AuthStore, AppSettings> {
        val settings = settings()
        val tokens = InMemoryTokenStore()
        val client = HttpClient(MockEngine { req -> requests += req.url.encodedPath; respond("{}", HttpStatusCode.OK) })
        val auth = AuthStore(CoroutineScope(Dispatchers.Unconfined), settings, tokens, { GarminCoachApi(it, client, tokens) }, initial = AuthState.LoginRequired(busy = busy))
        return auth to settings
    }

    @Test
    fun `the login button is a Button node with the text Inloggen`() = runDesktopComposeUiTest(393, 852) {
        val (auth, settings) = login(busy = false, requests = mutableListOf())
        setContent { GcTheme(darkOverride = false) { CompositionLocalProvider(LocalLang provides Lang.NL) { LoginScreen(auth, settings) } } }
        waitForIdle()
        val node = onNode(isButton("Inloggen"))
        node.assertExists()
        assertEquals(null, node.fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription), "idle: no busy state")
    }

    @Test
    fun `while busy the login button reports the busy label and a tap calls nothing`() = runDesktopComposeUiTest(393, 852) {
        val requests = mutableListOf<String>()
        val (auth, settings) = login(busy = true, requests = requests)
        setContent { GcTheme(darkOverride = false) { CompositionLocalProvider(LocalLang provides Lang.NL) { LoginScreen(auth, settings) } } }
        waitForIdle()
        val node = onNode(isButton("Inloggen"))
        assertEquals("Inloggen…", node.fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription))
        node.performClick()
        waitForIdle()
        assertEquals(AuthState.LoginRequired(busy = true), auth.state.value, "a tap while busy does not start or fail a login")
        assertEquals(emptyList(), requests, "no request")
    }

    /** The checking frame (brand block, ghost, a line) with the given a11y and intro; the screen both auth frames share their brand with. */
    private fun ComposeUiTest.showChecking(intro: AuthIntro, a11y: PlatformA11y? = null, dark: Boolean = false) = setContent {
        GcTheme(darkOverride = dark, a11yOverride = a11y) {
            CompositionLocalProvider(LocalLang provides Lang.NL, LocalAuthIntro provides intro) { CheckingFrame(false, false, settings(), {}, {}) }
        }
    }

    private val reduced = PlatformA11y(reduceMotion = true)

    @Test
    fun `the brand block is one semantics node OpenCoach and the mark has no description`() = runDesktopComposeUiTest(393, 852) {
        showChecking(AuthIntro(), reduced)
        waitForIdle()
        assertEquals(1, onAllNodes(hasContentDescription("OpenCoach")).fetchSemanticsNodes().size, "one merged node")
        assertEquals(0, onAllNodesWithText("OpenCoach").fetchSemanticsNodes().size, "the name is not a second node a reader can read")
        assertEquals(0, onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Role)).fetchSemanticsNodes().size, "no image or other role node in the merged tree")
        val mark = onNodeWithTag(BRAND_MARK_TAG, useUnmergedTree = true).fetchSemanticsNode()
        assertEquals(null, mark.config.getOrNull(SemanticsProperties.ContentDescription), "the mark is decoration")
    }

    private fun ghostIsSilentAndInTheCorner(width: Int) = runDesktopComposeUiTest(width, 852) {
        showChecking(AuthIntro(), reduced)
        waitForIdle()
        val ghost = onNodeWithTag(BRAND_GHOST_TAG, useUnmergedTree = true).fetchSemanticsNode()
        assertEquals(listOf("TestTag"), ghost.config.map { it.key.name }, "width $width: the ghost has no semantics but its tag")
        assertEquals(0, ghost.children.size, "width $width: nothing under the ghost")
        val b = ghost.boundsInRoot
        assertEquals(330f, b.width, "width $width: 330 wide")
        assertTrue(kotlin.math.abs(b.right - (width + 120f)) < 0.5f, "width $width: 120 past the screen's right edge, not the 480 column's (right = ${b.right})")
        assertTrue(kotlin.math.abs(b.top + 70f) < 0.5f, "width $width: 70 above the top (top = ${b.top})")
    }

    @Test
    fun `the ghost has no semantics and sits at the screens top right on a phone and an iPad`() {
        ghostIsSilentAndInTheCorner(393)
        ghostIsSilentAndInTheCorner(1180)
    }

    private fun ComposeUiTest.markPixels(): IntArray {
        val img = onNodeWithTag(BRAND_MARK_TAG, useUnmergedTree = true).captureToImage()
        return IntArray(img.width * img.height).also { img.readPixels(it) }
    }

    private fun IntArray.count(c: Color) = count { it == c.toArgb() }

    /** The pixel of the arrow tip (95 %, 5 % of the mark's square), which no part of the ring covers. */
    private fun ComposeUiTest.tipPixel(px: IntArray): Int {
        val side = kotlin.math.sqrt(px.size.toDouble()).toInt()
        return px[(side * 0.05).toInt() * side + (side * 0.95).toInt()]
    }

    private fun markIsTinted(dark: Boolean) = runDesktopComposeUiTest(393, 852) {
        var accent = Color.Unspecified
        var ink = Color.Unspecified
        setContent {
            GcTheme(darkOverride = dark, a11yOverride = reduced) {
                accent = Gc.colors.accentText
                ink = Gc.colors.ink
                CompositionLocalProvider(LocalLang provides Lang.NL, LocalAuthIntro provides AuthIntro()) { CheckingFrame(false, false, settings(), {}, {}) }
            }
        }
        waitForIdle()
        val node = onNodeWithTag(BRAND_MARK_TAG, useUnmergedTree = true)
        assertEquals(76f, node.fetchSemanticsNode().boundsInRoot.width, "the mark is 76 dp")
        val px = markPixels()
        assertTrue(px.count(accent) > 2000, "dark=$dark: the mark is drawn in accentText (${px.count(accent)} px of ${px.size})")
        assertEquals(0, px.count(ink), "dark=$dark: no ink pixel in the mark")
    }

    @Test
    fun `the mark is tinted accentText and never ink in light and dark`() {
        markIsTinted(dark = false)
        markIsTinted(dark = true)
    }

    /** Pixels of the fully drawn mark: the end state of the animation, from a run that has finished. */
    private fun finalPixels(dark: Boolean = false): Pair<IntArray, Color> {
        var accent = Color.Unspecified
        var px = IntArray(0)
        runDesktopComposeUiTest(393, 852) {
            mainClock.autoAdvance = false
            setContent {
                GcTheme(darkOverride = dark) {
                    accent = Gc.colors.accentText
                    CompositionLocalProvider(LocalLang provides Lang.NL, LocalAuthIntro provides AuthIntro()) { CheckingFrame(false, false, settings(), {}, {}) }
                }
            }
            mainClock.advanceTimeBy(2_000)
            px = markPixels()
        }
        return px to accent
    }

    @Test
    fun `under reduce motion the mark is fully drawn at frame 0`() {
        val (final, accent) = finalPixels()
        runDesktopComposeUiTest(393, 852) { reducedAtFrameZero(final, accent) }
    }

    private fun ComposeUiTest.reducedAtFrameZero(final: IntArray, accent: Color) {
        mainClock.autoAdvance = false
        showChecking(AuthIntro(), reduced)
        // Frame 0: nothing has advanced the clock yet.
        val px = markPixels()
        assertTrue(final.count(accent) > 2000)
        assertEquals(final.count(accent), px.count(accent), "the ring and the tip are all there at once")
        assertEquals(accent.toArgb(), tipPixel(px), "the arrow tip is drawn")
    }

    @Test
    fun `with motion the ring is part drawn at 300 ms with no tip and everything is final at 1200 ms`() {
        val (final, accent) = finalPixels()
        runDesktopComposeUiTest(393, 852) { motionTimeline(final, accent) }
    }

    private fun ComposeUiTest.motionTimeline(final: IntArray, accent: Color) {
        mainClock.autoAdvance = false
        showChecking(AuthIntro())
        mainClock.advanceTimeBy(300)
        val early = markPixels()
        assertTrue(early.count(accent) > 0, "the ring has started")
        assertTrue(early.count(accent) < final.count(accent) * 0.8, "the ring is only part drawn (${early.count(accent)} of ${final.count(accent)} px)")
        assertNotEquals(accent.toArgb(), tipPixel(early), "the tip is not visible yet")
        mainClock.advanceTimeBy(900)
        val end = markPixels()
        assertEquals(final.count(accent), end.count(accent), "all drawn at 1.2 s")
        assertEquals(accent.toArgb(), tipPixel(end), "the tip is in its place at 1.2 s")
    }

    private fun checkingThenLogin(afterwards: (ComposeUiTest, IntArray, Color, AuthStore, AuthIntro) -> Unit) {
        val (final, accent) = finalPixels()
        runDesktopComposeUiTest(393, 852) { checkingThenLoginRun(final, accent, afterwards) }
    }

    private fun ComposeUiTest.checkingThenLoginRun(final: IntArray, accent: Color, afterwards: (ComposeUiTest, IntArray, Color, AuthStore, AuthIntro) -> Unit) {
        val (auth, settings) = login(busy = false, requests = mutableListOf())
        val intro = AuthIntro(now = { mainClock.currentTime })
        var onLogin by mutableStateOf(false)
        mainClock.autoAdvance = false
        setContent {
            GcTheme(darkOverride = false) {
                CompositionLocalProvider(LocalLang provides Lang.NL, LocalAuthIntro provides intro) {
                    if (onLogin) LoginScreen(auth, settings) else CheckingFrame(false, false, settings, {}, {})
                }
            }
        }
        mainClock.advanceTimeBy(2_000)
        assertEquals(final.count(accent), markPixels().count(accent), "the checking screen played the mark")
        onLogin = true
        afterwards(this, final, accent, auth, intro)
    }

    @Test
    fun `going from checking to the login form does not replay the mark but staggers the form`() = checkingThenLogin { t, final, accent, _, intro ->
        t.mainClock.advanceTimeByFrame()
        t.mainClock.advanceTimeByFrame()
        assertEquals(final.count(accent), t.markPixels().count(accent), "the mark is in place at once")
        val early = t.onNode(isButton("Inloggen")).captureToImage().let { img -> IntArray(img.width * img.height).also { img.readPixels(it) } }
        t.mainClock.advanceTimeBy(2_000)
        val late = t.onNode(isButton("Inloggen")).captureToImage().let { img -> IntArray(img.width * img.height).also { img.readPixels(it) } }
        assertTrue(!early.contentEquals(late), "the Primary was still rising and fading in right after the swap")
        assertEquals(final.count(accent), t.markPixels().count(accent))
    }

    @Test
    fun `an error on the login form does not replay the mark`() = checkingThenLogin { t, final, accent, auth, _ ->
        t.mainClock.advanceTimeBy(2_000)
        auth.login("http://fixtures", "", "")
        assertEquals(LoginError.Kind.EMPTY, (auth.state.value as AuthState.LoginRequired).error?.kind)
        t.mainClock.advanceTimeByFrame()
        t.mainClock.advanceTimeByFrame()
        assertEquals(final.count(accent), t.markPixels().count(accent), "the mark did not start over")
    }

    @Test
    fun `a login screen that appears mid intro continues the mark and neither snaps to the end nor starts again`() {
        val (final, accent) = finalPixels()
        runDesktopComposeUiTest(393, 852) {
            val (auth, settings) = login(busy = false, requests = mutableListOf())
            // The iOS shell: two separate compositions, one intro whose start time is the host's. The time source is the test clock.
            val intro = AuthIntro(now = { mainClock.currentTime })
            var onLogin by mutableStateOf(false)
            mainClock.autoAdvance = false
            setContent {
                GcTheme(darkOverride = false) {
                    CompositionLocalProvider(LocalLang provides Lang.NL, LocalAuthIntro provides intro) {
                        if (onLogin) LoginScreen(auth, settings) else CheckingFrame(false, false, settings, {}, {})
                    }
                }
            }
            mainClock.advanceTimeBy(250)
            val lastChecking = markPixels().count(accent)
            assertTrue(lastChecking in 1 until final.count(accent), "the checking screen is part way ($lastChecking of ${final.count(accent)} px)")
            onLogin = true
            mainClock.advanceTimeByFrame()
            mainClock.advanceTimeByFrame()
            onNode(isButton("Inloggen")).assertExists()
            val firstLogin = markPixels().count(accent)
            assertTrue(firstLogin >= lastChecking, "the login does not start again ($firstLogin px after $lastChecking)")
            assertTrue(firstLogin < final.count(accent), "the login does not snap to the end ($firstLogin of ${final.count(accent)} px)")
            mainClock.advanceTimeBy(2_000)
            assertEquals(final.count(accent), markPixels().count(accent), "and then reaches the final state")
        }
    }

    private fun ghostPixelAndColour(dark: Boolean): Pair<Int, Color> {
        var expected = Color.Unspecified
        var px = 0
        runDesktopComposeUiTest(393, 852) {
            setContent {
                GcTheme(darkOverride = dark, a11yOverride = reduced) {
                    expected = if (dark) Gc.colors.surface else Gc.colors.surface2
                    CompositionLocalProvider(LocalLang provides Lang.NL, LocalAuthIntro provides AuthIntro.alreadyPlayed()) { CheckingFrame(false, false, settings(), {}, {}) }
                }
            }
            waitForIdle()
            val b = onNodeWithTag(BRAND_GHOST_TAG, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val img = onRoot().captureToImage()
            // On the ghost's ring, 125 left of its centre: clear of the mark and the name.
            px = img.toPixelMap()[(b.center.x - 125f).toInt(), b.center.y.toInt()].toArgb()
        }
        return px to expected
    }

    @Test
    fun `the ghost is surface2 in light and surface in dark`() {
        val (lightPx, light) = ghostPixelAndColour(dark = false)
        assertEquals(light.toArgb(), lightPx, "light: surface2")
        val (darkPx, dark) = ghostPixelAndColour(dark = true)
        assertEquals(dark.toArgb(), darkPx, "dark: surface")
    }

    @Test
    fun `the ghost adds the top and end insets back so it hangs from the screen corner`() = runDesktopComposeUiTest(393, 852) {
        setContent {
            GcTheme(darkOverride = false, a11yOverride = reduced) {
                CompositionLocalProvider(LocalLang provides Lang.NL, LocalAuthIntro provides AuthIntro.alreadyPlayed(), LocalGhostInsets provides WindowInsets(0.dp, 30.dp, 20.dp, 0.dp)) {
                    CheckingFrame(false, false, settings(), {}, {})
                }
            }
        }
        waitForIdle()
        val b = onNodeWithTag(BRAND_GHOST_TAG, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue(kotlin.math.abs(b.right - (393f + 120f + 20f)) < 0.5f, "right = ${b.right}")
        assertTrue(kotlin.math.abs(b.top - (-70f - 30f)) < 0.5f, "top = ${b.top}")
    }

    @Test
    fun `the checking spinner is frozen under reduce motion and turns otherwise`() {
        fun spinnerAt(a11y: PlatformA11y?): Pair<IntArray, IntArray> {
            lateinit var pair: Pair<IntArray, IntArray>
            runDesktopComposeUiTest(393, 852) {
                mainClock.autoAdvance = false
                setContent {
                    GcTheme(darkOverride = false, a11yOverride = a11y) {
                        CompositionLocalProvider(LocalLang provides Lang.NL, LocalAuthIntro provides AuthIntro.alreadyPlayed()) { CheckingFrame(false, false, settings(), {}, {}) }
                    }
                }
                fun shot(): IntArray = onNodeWithTag(CHECKING_SPINNER_TAG, useUnmergedTree = true).captureToImage().let { i -> IntArray(i.width * i.height).also { i.readPixels(it) } }
                mainClock.advanceTimeBy(300)
                val first = shot()
                mainClock.advanceTimeBy(400)
                pair = first to shot()
            }
            return pair
        }
        val (a, b) = spinnerAt(reduced)
        assertTrue(a.contentEquals(b), "reduce motion: the same pixels 400 ms apart")
        val (c, d) = spinnerAt(null)
        assertTrue(!c.contentEquals(d), "with motion the spokes turn")
    }

    @Test
    fun `the entry timings follow the spec table`() {
        val t = AuthIntroTiming
        assertEquals(0f, t.ring(0f)); assertEquals(1f, t.ring(700f)); assertTrue(t.ring(350f) in 0.05f..0.95f)
        assertEquals(0f, t.tip(560f)); assertEquals(1f, t.tip(980f)); assertTrue((560..980 step 10).any { t.tip(it.toFloat()) > 1f }, "the tip overshoots")
        assertEquals(0f, t.ghost(650f)); assertEquals(1f, t.ghost(1550f))
        assertEquals(0f, t.name(620f)); assertEquals(1f, t.name(1040f))
        assertEquals(0f, t.formItem(720f, 0)); assertEquals(0f, t.formItem(720f + 34f, 1)); assertTrue(t.formItem(1000f, 0) > 0.8f)
        assertEquals(1412f, t.FORM_END, "the last form item (index 8) starts at 992 ms and runs 420 ms")
        assertEquals(1550f, t.GHOST_END)
        assertEquals(maxOf(t.FORM_END, t.GHOST_END), t.END_MS, "the intro ends with its last part, the ghost")
        assertEquals(1f, t.formItem(t.END_MS, 8))
        assertEquals(1f, t.ghost(t.END_MS))
    }
}
