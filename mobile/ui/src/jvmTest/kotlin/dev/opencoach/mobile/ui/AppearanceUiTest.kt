package dev.opencoach.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.down
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.up
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.AccentChoice
import dev.opencoach.mobile.api.ColourMode
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.appearance
import dev.opencoach.mobile.i18n.energy
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.settings.ThemeCache
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.screens.food.CommitCapsule
import dev.opencoach.mobile.ui.screens.settings.AppearanceTags
import dev.opencoach.mobile.ui.screens.settings.DisplayPage
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.AccentTheme
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.GcColors
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import dev.opencoach.mobile.ui.theme.accentsFor
import dev.opencoach.mobile.ui.theme.secondaryEdge
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * V5-2 in the app (ADR 0034 section 17, design v5 §3 and §12): the two colour rows of Instellingen › Weergave and what they write, the app
 * following the person's setting (and the device cache before the network answers), and the light Primary and selected tab as an ink fill with the
 * theme's hue as label (V5-3 §2.5). An edge in the same ink would not show on an ink fill, so "no edge" is proven on the dark and disabled fills.
 */
@OptIn(ExperimentalTestApi::class)
class AppearanceUiTest {
    private val nl = Lang.NL
    private fun view(mode: String = "SYSTEM", accent: String = "VOLT") =
        """{"largeText":false,"startScreen":"TODAY","storedStartScreen":"TODAY","colourMode":"$mode","accent":"$accent"}"""

    private fun SemanticsNodeInteractionsProvider.has(text: String) = onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun SemanticsNodeInteractionsProvider.selected(text: String) = onAllNodes(hasText(text) and isSelected()).fetchSemanticsNodes().isNotEmpty()
    private fun SemanticsNodeInteractionsProvider.tagged(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    /** Weergave on its own, with the routes of the fixture client; [writes] collects every write as `METHOD path body`. */
    private fun ComposeUiTest.page(routes: Map<String, String>, writes: MutableList<String>, dark: Boolean = false) {
        setContent {
            val scope = rememberCoroutineScope()
            val h = remember {
                val s = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
                val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes, writes = writes))
                AppHost(s, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 })
            }
            GcTheme(regular = false, darkOverride = dark) {
                CompositionLocalProvider(LocalLang provides nl, LocalNativeNav provides NativeNav({ _, _ -> }, {})) { DisplayPage(h.stores, { _, _ -> }, {}) }
            }
        }
    }

    // ---- Instellingen › Weergave ----

    @Test
    fun `Weergave shows the mode row then the colour row then the start screen with their words`() = runDesktopComposeUiTest(393, 1400) {
        page(mapOf("/api/display" to view()), mutableListOf())
        waitUntil(timeoutMillis = 10_000) { tagged(AppearanceTags.ACCENT) && selected("Automatisch") }
        val words = nl.appearance
        listOf("display.mode", "display.mode.sub", "display.accent", "display.accent.sub").forEach { assertTrue(has(words[it]), "missing: ${words[it]}") }
        val mode = onNodeWithTag(AppearanceTags.MODE, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
        val accent = onNodeWithTag(AppearanceTags.ACCENT, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
        val start = onAllNodesWithText(nl.energy["display.start"], useUnmergedTree = true).onFirst().fetchSemanticsNode().boundsInRoot.top
        assertTrue(mode < accent && accent < start, "mode $mode, colour $accent, start screen $start")
    }

    @Test
    fun `the Weergave section headings share one weight and colour`() = runDesktopComposeUiTest(393, 1400) {
        page(mapOf("/api/display" to view()), mutableListOf())
        waitUntil(timeoutMillis = 10_000) { tagged(AppearanceTags.ACCENT) && selected("Automatisch") }
        fun styleOf(text: String): androidx.compose.ui.text.TextStyle {
            val results = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().first().config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
            return results.first().layoutInput.style
        }
        val styles = listOf(nl.appearance["display.mode"], nl.appearance["display.accent"], nl.energy["display.start"]).map(::styleOf)
        assertEquals(1, styles.map { it.fontWeight }.distinct().size, "weights: ${styles.map { it.fontWeight }}")
        assertEquals(1, styles.map { it.color }.distinct().size, "colours: ${styles.map { it.color }}")
    }

    @Test
    fun `the stored mode and accent are the chosen ones`() = runDesktopComposeUiTest(393, 1400) {
        page(mapOf("/api/display" to view("LIGHT", "PULSE")), mutableListOf())
        waitUntil(timeoutMillis = 10_000) { selected("Licht") }
        assertTrue(!selected("Automatisch") && !selected("Donker"))
        onNodeWithTag(AppearanceTags.accent("pulse"), useUnmergedTree = true).assertIsSelected()
    }

    @Test
    fun `choosing Donker writes only the colour mode`() = runDesktopComposeUiTest(393, 1400) {
        val writes = mutableListOf<String>()
        page(mapOf("/api/display" to view(), "PUT /api/display" to view("DARK")), writes)
        waitUntil(timeoutMillis = 10_000) { selected("Automatisch") }
        onNode(hasText("Donker")).performClick()
        waitUntil(timeoutMillis = 5_000) { writes.isNotEmpty() }
        waitForIdle()
        assertEquals(listOf("PUT /api/display {\"colourMode\":\"DARK\"}"), writes.toList())
        assertTrue(selected("Donker"))
    }

    @Test
    fun `choosing Flare writes only the accent`() = runDesktopComposeUiTest(393, 1400) {
        val writes = mutableListOf<String>()
        page(mapOf("/api/display" to view("DARK", "VOLT"), "PUT /api/display" to view("DARK", "FLARE")), writes)
        waitUntil(timeoutMillis = 10_000) { selected("Donker") }
        onNodeWithTag(AppearanceTags.accent("flare"), useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { writes.isNotEmpty() }
        waitForIdle()
        assertEquals(listOf("PUT /api/display {\"accent\":\"FLARE\"}"), writes.toList())
        onNodeWithTag(AppearanceTags.accent("flare"), useUnmergedTree = true).assertIsSelected()
    }

    @Test
    fun `a failed mode write puts the previous mode back and shows the normal error`() = runDesktopComposeUiTest(393, 1400) {
        val writes = mutableListOf<String>()
        page(mapOf("/api/display" to view("LIGHT"), "PUT /api/display" to "500 {}"), writes)
        waitUntil(timeoutMillis = 10_000) { selected("Licht") }
        onNode(hasText("Donker")).performClick()
        waitUntil(timeoutMillis = 5_000) { has(nl.energy["display.failed"]) }
        waitForIdle()
        assertTrue(selected("Licht"), "the previous value is back")
        assertTrue(!selected("Donker"))
        assertEquals(1, writes.size)
    }

    @Test
    fun `a failed accent write puts the previous accent back and shows the normal error`() = runDesktopComposeUiTest(393, 1400) {
        page(mapOf("/api/display" to view("SYSTEM", "FLARE"), "PUT /api/display" to "400 {\"code\":\"DISPLAY_INVALID\"}"), mutableListOf())
        waitUntil(timeoutMillis = 10_000) { onNodeWithTag(AppearanceTags.accent("flare"), useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Selected) == true }
        onNodeWithTag(AppearanceTags.accent("pulse"), useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 5_000) { has(nl.energy["display.failed"]) }
        waitForIdle()
        onNodeWithTag(AppearanceTags.accent("flare"), useUnmergedTree = true).assertIsSelected()
    }

    // ---- the app follows the setting ----

    private fun ComposeUiTest.themeOf(mode: ColourMode, accent: AccentTheme): Pair<Boolean, Color> {
        var dark = false
        var fill = Color.Unspecified
        setContent { GcTheme(mode = mode, accent = accent) { dark = Gc.colors.isDark; fill = Gc.colors.accent } }
        waitForIdle()
        return dark to fill
    }

    @Test
    fun `the theme forces dark and light whatever the phone says`() = runDesktopComposeUiTest(200, 100) {
        assertEquals(true, themeOf(ColourMode.DARK, AccentTheme.Volt).first)
    }

    @Test
    fun `the theme forces light when the setting says light`() = runDesktopComposeUiTest(200, 100) {
        assertEquals(false, themeOf(ColourMode.LIGHT, AccentTheme.Volt).first)
    }

    @Test
    fun `the theme draws the accent of Flare`() = runDesktopComposeUiTest(200, 100) {
        assertEquals(GcColors.Dark.accentsFor(AccentTheme.Flare).accent, themeOf(ColourMode.DARK, AccentTheme.Flare).second)
    }

    private fun ComposeUiTest.app(
        display: String, dark: Boolean? = null, prefs: Map<String, String> = emptyMap(),
        gates: Map<String, kotlinx.coroutines.CompletableDeferred<Unit>> = emptyMap(),
    ) {
        dev.opencoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl", AppSettings.INITIAL_TAB to "today") + prefs))
        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = mapOf("/api/display" to display), gates = gates))
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember { AppHost(settings, { api }, scope, initialAuth = AuthState.Ready, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 }) }
            App(settings, apiFor = { api }, host = host, darkOverride = dark, todayDate = { "2026-12-01" })
        }
    }

    private fun ComposeUiTest.rootCanvas(): Color = onRoot().captureToImage().toPixelMap()[1, 1]

    @Test
    fun `the whole app draws dark when the person chose Donker`() = runDesktopComposeUiTest(393, 852) {
        app(view("DARK"))
        waitUntil(timeoutMillis = 10_000) { has(nl.dict.common.nav.today) }
        waitUntil(timeoutMillis = 10_000) { rootCanvas() == GcColors.Dark.bg }
        assertEquals(GcColors.Dark.bg, rootCanvas())
    }

    @Test
    fun `the whole app draws light when the person chose Licht`() = runDesktopComposeUiTest(393, 852) {
        app(view("LIGHT"))
        waitUntil(timeoutMillis = 10_000) { has(nl.dict.common.nav.today) }
        waitUntil(timeoutMillis = 10_000) { rootCanvas() == GcColors.Light.bg }
        assertEquals(GcColors.Light.bg, rootCanvas())
    }

    @Test
    fun `a cold start draws the cached mode before the network answers`() = runDesktopComposeUiTest(393, 852) {
        // The cache says LIGHT and the display answer is held back: the app must already be light (whatever the phone says). Then the answer
        // (DARK) arrives and replaces it.
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        app(view("DARK"), prefs = mapOf(ThemeCache.MODE to "LIGHT"), gates = mapOf("/api/display" to gate))
        waitUntil(timeoutMillis = 10_000) { has(nl.dict.common.nav.today) }
        waitUntil(timeoutMillis = 10_000) { rootCanvas() == GcColors.Light.bg }
        assertEquals(GcColors.Light.bg, rootCanvas(), "the cached mode before the answer")
        gate.complete(Unit)
        waitUntil(timeoutMillis = 10_000) { rootCanvas() == GcColors.Dark.bg }
        assertNotEquals(GcColors.Light.bg, rootCanvas(), "the answer replaced the cache")
    }

    // ---- §12: the light Primary and the selected tab ----

    private fun ComposeUiTest.primary(dark: Boolean, ic: Boolean = false, enabled: Boolean = true, theme: AccentTheme = AccentTheme.Volt, kind: ActionKind = ActionKind.Primary) {
        setContent {
            GcTheme(darkOverride = dark, a11yOverride = if (ic) PlatformA11y(increaseContrast = true) else null, accent = theme) {
                Box(Modifier.background(Gc.colors.bg).padding(8.dp)) { GcButton("Opslaan", {}, Modifier.width(240.dp).testTag("p"), kind = kind, enabled = enabled) }
            }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.edgePixel() = onNodeWithTag("p").captureToImage().toPixelMap()[60, 0]
    private fun ComposeUiTest.bodyPixel() = onNodeWithTag("p").captureToImage().toPixelMap()[60, 8]

    private fun rgb(v: Int) = Color(0xFF000000.toInt() or v)

    /** How many pixels of the node are exactly [color]: the label is drawn in it, so a label of the hue has at least one. */
    private fun ComposeUiTest.pixelsOf(tag: String, color: Color): Int =
        onNodeWithTag(tag).captureToImage().toPixelMap().let { px -> (0 until px.height).sumOf { y -> (0 until px.width).count { x -> px[x, y] == color } } }

    @Test
    fun `a light Primary is the ink 0B0E14 with a volt CBFF33 label`() = runDesktopComposeUiTest(300, 100) {
        primary(dark = false)
        assertEquals(rgb(0x0B0E14), edgePixel(), "the first row is already the ink fill")
        assertEquals(rgb(0x0B0E14), bodyPixel())
        assertEquals(rgb(0x0B0E14), onNodeWithTag("p").captureToImage().toPixelMap()[60, 1])
        assertTrue(pixelsOf("p", rgb(0xCBFF33)) > 0, "the label is volt")
    }

    @Test
    fun `a light IC Primary is black with a volt CBFF33 label`() = runDesktopComposeUiTest(300, 100) {
        primary(dark = false, ic = true)
        assertEquals(rgb(0x000000), edgePixel())
        assertEquals(rgb(0x000000), bodyPixel())
        assertTrue(pixelsOf("p", rgb(0xCBFF33)) > 0, "the label is volt")
    }

    @Test
    fun `a dark Primary has no edge`() = runDesktopComposeUiTest(300, 100) {
        primary(dark = true)
        assertEquals(GcColors.Dark.accent, edgePixel())
        assertEquals(GcColors.Dark.accent, bodyPixel())
    }

    @Test
    fun `a disabled light Primary has no edge and keeps the surface fill`() = runDesktopComposeUiTest(300, 100) {
        primary(dark = false, enabled = false)
        assertEquals(GcColors.Light.surface2, edgePixel())
        assertEquals(GcColors.Light.surface2, bodyPixel())
    }

    @Test
    fun `a light Flare Primary is ink with an orange label`() = runDesktopComposeUiTest(300, 100) {
        primary(dark = false, theme = AccentTheme.Flare)
        assertEquals(rgb(0x0B0E14), edgePixel())
        assertEquals(rgb(0x0B0E14), bodyPixel())
        assertTrue(pixelsOf("p", rgb(0xFF7A1A)) > 0, "the label is the Flare hue")
    }

    @Test
    fun `the Eten commit capsule in light is ink with a volt label`() = runDesktopComposeUiTest(300, 100) {
        setContent {
            GcTheme(darkOverride = false) {
                Box(Modifier.background(Gc.colors.bg).padding(8.dp)) { CommitCapsule("Opslaan", false, {}, Modifier.width(240.dp).testTag("p")) }
            }
        }
        waitForIdle()
        assertEquals(rgb(0x0B0E14), edgePixel())
        assertEquals(rgb(0x0B0E14), bodyPixel())
        assertTrue(pixelsOf("p", rgb(0xCBFF33)) > 0, "the label is volt")
    }

    @Test
    fun `a Secondary button is a transparent fill with a 1 dp grey edge`() = runDesktopComposeUiTest(300, 100) {
        primary(dark = false, kind = ActionKind.Secondary)
        assertEquals(GcColors.Light.edge, edgePixel())
        assertEquals(GcColors.Light.bg, onNodeWithTag("p").captureToImage().toPixelMap()[60, 1], "the edge is 1 dp: the second row is already the page")
        assertEquals(GcColors.Light.bg, bodyPixel())
    }

    @Test
    fun `a disabled Secondary button has a 1 dp hair edge and an ink3 label`() = runDesktopComposeUiTest(300, 100) {
        primary(dark = false, kind = ActionKind.Secondary, enabled = false)
        assertEquals(GcColors.Light.hair, edgePixel())
        assertEquals(GcColors.Light.bg, onNodeWithTag("p").captureToImage().toPixelMap()[60, 1])
        assertEquals(GcColors.Light.bg, bodyPixel())
        assertEquals(GcColors.Light.secondaryEdge(false), GcColors.Light.hair)
        assertEquals(GcColors.Light.secondaryEdge(true), GcColors.Light.edge)
    }

    @Test
    fun `a dark Secondary button has the dark grey edge`() = runDesktopComposeUiTest(300, 100) {
        primary(dark = true, kind = ActionKind.Secondary)
        assertEquals(GcColors.Dark.edge, edgePixel())
    }

    @Test
    fun `a pressed light Primary is the lighter ink 2A303C with the volt label`() = runDesktopComposeUiTest(300, 100) {
        primary(dark = false)
        onNodeWithTag("p").performTouchInput { down(center) }
        waitForIdle()
        assertEquals(rgb(0x2A303C), bodyPixel())
        assertTrue(pixelsOf("p", rgb(0xCBFF33)) > 0, "the label stays volt while pressed")
        onNodeWithTag("p").performTouchInput { up() }
    }

    @Test
    fun `a pressed light IC Primary keeps its black fill`() = runDesktopComposeUiTest(300, 100) {
        primary(dark = false, ic = true)
        onNodeWithTag("p").performTouchInput { down(center) }
        waitForIdle()
        assertEquals(rgb(0x000000), bodyPixel())
        onNodeWithTag("p").performTouchInput { up() }
    }

    @Test
    fun `a pressed dark Primary keeps its fill`() = runDesktopComposeUiTest(300, 100) {
        primary(dark = true)
        onNodeWithTag("p").performTouchInput { down(center) }
        waitForIdle()
        assertEquals(GcColors.Dark.accent, bodyPixel())
        onNodeWithTag("p").performTouchInput { up() }
    }

    private val tabRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
    /** The top-centre pixel of the selected tab (its pill or sidebar row): the edge is the first row inside the shape. */
    private fun ComposeUiTest.selectedTabTop(): Color {
        val px = onAllNodes(tabRole and isSelected(), useUnmergedTree = true).onFirst().captureToImage().toPixelMap()
        return px[px.width / 2, 0]
    }
    private fun ComposeUiTest.selectedTabPixel(y: Int): Color {
        val px = onAllNodes(tabRole and isSelected(), useUnmergedTree = true).onFirst().captureToImage().toPixelMap()
        return px[px.width / 2, y]
    }
    private fun ComposeUiTest.selectedTabHas(color: Color): Boolean {
        val px = onAllNodes(tabRole and isSelected(), useUnmergedTree = true).onFirst().captureToImage().toPixelMap()
        return (0 until px.height).any { y -> (0 until px.width).any { x -> px[x, y] == color } }
    }

    @Test
    fun `the selected tab pill of a light phone is ink with a volt label`() = runDesktopComposeUiTest(393, 852) {
        app(view(), dark = false)
        waitUntil(timeoutMillis = 10_000) { has(nl.dict.common.nav.today) }
        waitForIdle()
        assertEquals(rgb(0x0B0E14), selectedTabTop())
        assertEquals(rgb(0x0B0E14), selectedTabPixel(4))
        assertTrue(selectedTabHas(rgb(0xCBFF33)), "the icon and label are volt")
    }

    @Test
    fun `the selected tab pill of a dark phone has no edge`() = runDesktopComposeUiTest(393, 852) {
        app(view(), dark = true)
        waitUntil(timeoutMillis = 10_000) { has(nl.dict.common.nav.today) }
        waitForIdle()
        assertEquals(GcColors.Dark.accent, selectedTabTop())
    }

    @Test
    fun `the selected tab of the app takes the hue the person chose as its label`() = runDesktopComposeUiTest(393, 852) {
        app(view("LIGHT", "FLARE"))
        waitUntil(timeoutMillis = 10_000) {
            onAllNodes(tabRole and isSelected(), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() && selectedTabHas(rgb(0xFF7A1A))
        }
        assertEquals(rgb(0x0B0E14), selectedTabTop(), "the fill is the same ink, only the hue of the label changed")
    }

    @Test
    fun `the selected sidebar item of a light iPad is ink with a volt label`() = runDesktopComposeUiTest(1180, 820) {
        app(view(), dark = false)
        waitUntil(timeoutMillis = 10_000) { onAllNodes(tabRole and isSelected(), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        assertEquals(rgb(0x0B0E14), selectedTabTop())
        assertTrue(selectedTabHas(rgb(0xCBFF33)), "the icon and label are volt")
    }

    // ---- §2.5 row 15: the Kleur swatches show the hue, not the ink fill ----

    private fun ComposeUiTest.swatchPixel(theme: String): Color =
        // the 28 pt dot stands above its name, centred, under 12 pt of padding
        onNodeWithTag(AppearanceTags.accent(theme), useUnmergedTree = true).captureToImage().toPixelMap().let { it[it.width / 2, 26] }

    @Test
    fun `the three swatches show the hues in light and not the ink`() = runDesktopComposeUiTest(393, 1400) {
        page(mapOf("/api/display" to view("LIGHT")), mutableListOf(), dark = false)
        waitUntil(timeoutMillis = 10_000) { tagged(AppearanceTags.ACCENT) && selected("Licht") }
        assertEquals(rgb(0xCBFF33), swatchPixel("volt"))
        assertEquals(rgb(0xFF7A1A), swatchPixel("flare"))
        assertEquals(rgb(0xFD70A7), swatchPixel("pulse"))
    }

    @Test
    fun `the three swatches show the same hues in dark`() = runDesktopComposeUiTest(393, 1400) {
        page(mapOf("/api/display" to view("DARK")), mutableListOf(), dark = true)
        waitUntil(timeoutMillis = 10_000) { tagged(AppearanceTags.ACCENT) && selected("Donker") }
        assertEquals(rgb(0xCBFF33), swatchPixel("volt"))
        assertEquals(rgb(0xFF7A1A), swatchPixel("flare"))
        assertEquals(rgb(0xFD70A7), swatchPixel("pulse"))
    }

    @Test
    fun `the device cache reaches the stores of the app host`() = runDesktopComposeUiTest(200, 100) {
        val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", ThemeCache.MODE to "LIGHT", ThemeCache.ACCENT to "PULSE")))
        var seen: Pair<ColourMode, AccentChoice>? = null
        setContent {
            val scope = rememberCoroutineScope()
            val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing"))
            val host = remember { AppHost(settings, { api }, scope, initialAuth = AuthState.Ready) }
            seen = host.stores.display.view.value.let { it.effectiveMode to it.effectiveAccent }
        }
        waitForIdle()
        assertEquals(ColourMode.LIGHT to AccentChoice.PULSE, seen)
    }
}
