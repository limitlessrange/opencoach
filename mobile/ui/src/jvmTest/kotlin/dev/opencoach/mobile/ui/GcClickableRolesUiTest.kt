package dev.opencoach.mobile.ui

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.test.hasTestTag
import dev.opencoach.mobile.ui.theme.GcColors
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.calendar.CalendarAccess
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import androidx.compose.foundation.layout.Column
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.DoorItem
import dev.opencoach.mobile.ui.components.DoorList
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.GcDayPager
import dev.opencoach.mobile.ui.components.GcDayToggles
import dev.opencoach.mobile.ui.components.GcFilterChips
import dev.opencoach.mobile.ui.components.GcFocusRing
import dev.opencoach.mobile.ui.components.GcSegmented
import dev.opencoach.mobile.ui.components.GcToggleRow
import dev.opencoach.mobile.ui.components.ToggleKind
import dev.opencoach.mobile.ui.components.Track
import dev.opencoach.mobile.ui.components.UpdatedButton
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.screens.insights.InsightsScreen
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.GcTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * #293 (the role of every clickable part) and #217 (the keyboard focus ring in `gcClickable`): the role and the state are read
 * from the semantics tree of real screens; the ring is read from the semantics flag and from the pixels.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
class GcClickableRolesUiTest {
    private class FixedInput(override val inputMode: InputMode) : InputModeManager {
        override fun requestInputMode(inputMode: InputMode): Boolean = false
    }

    private val own = "11111111-1111-4111-8111-111111111111"
    private val phoneFeed = """{"id":9,"label":"iPhone","status":"OK","errorCode":null,"lastFetchedAt":"2026-12-01T07:12:00Z","kind":"DEVICE","stale":false,"installId":"$own"}"""
    private val integrations =
        """{"secretsReady":true,"calendar":{"feeds":[$phoneFeed]},"mealie":{"configured":false,"baseUrl":null,"status":null,"errorCode":null,"recipeCount":null,"lastFetchedAt":null},"coach":{"provider":"none","providerName":null,"available":false,"enabled":false}}"""
    private val onPrefs = mapOf("deviceCal.http://fixtures|open.installId" to own, "deviceCal.http://fixtures|open.unticked" to "holidays")

    private fun ComposeUiTest.devicePage(tab: String = "settings", detail: String? = "links-device") {
        dev.opencoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val settings = AppSettings(
            InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl", AppSettings.INITIAL_TAB to tab) + (detail?.let { mapOf(AppSettings.INITIAL_DETAIL to it) } ?: emptyMap()) + onPrefs),
        )
        val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = mapOf("/api/integrations" to integrations)))
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember {
                AppHost(settings, { api }, scope, initialAuth = dev.opencoach.mobile.state.AuthState.Ready, todayDate = { "2026-12-01" })
                    .also { h -> h.deviceCalendars.target = FakeDeviceCalendars(CalendarAccess.FULL) }
            }
            App(settings, apiFor = { api }, host = host, darkOverride = false, todayDate = { "2026-12-01" })
        }
    }

    private fun role(role: Role) = SemanticsMatcher("role $role") { it.config.getOrNull(SemanticsProperties.Role) == role }

    @Test
    fun `the back row of a pushed page is a button`() = runDesktopComposeUiTest(393, 1200) {
        devicePage(tab = "insights", detail = null)
        waitUntil(timeoutMillis = 10_000) { onAllNodes(role(Role.Button) and hasText("‹", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        val back =onAllNodes(role(Role.Button) and hasClickAction() and hasText("‹", substring = true)).fetchSemanticsNodes()
        assertEquals(1, back.size, "one back row, a button: ${back.map { it.config }}")
        assertEquals(null, back.single().config.getOrNull(SemanticsProperties.ToggleableState), "a button has no on/off state")
        assertEquals(null, back.single().config.getOrNull(SemanticsProperties.Selected), "a button has no selected state")
    }

    @Test
    fun `a calendar of the checklist is a checkbox with its state and no check mark in its words`() = runDesktopComposeUiTest(393, 1200) {
        devicePage()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(role(Role.Checkbox)).fetchSemanticsNodes().isNotEmpty() }
        fun state(title: String): ToggleableState? =
            onAllNodes(role(Role.Checkbox) and hasContentDescription(title)).fetchSemanticsNodes().single().config.getOrNull(SemanticsProperties.ToggleableState)
        assertEquals(ToggleableState.On, state("Thuis"), "a ticked calendar")
        assertEquals(ToggleableState.Off, state("Feestdagen in Nederland"), "an unticked calendar")
        // The merged node: what it says (its description) and what it shows as text; the visible mark is no speech of its own.
        val spoken = onAllNodes(role(Role.Checkbox)).fetchSemanticsNodes().map {
            (it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { t -> t.text }).joinToString()
        }
        assertTrue(spoken.isNotEmpty() && spoken.none { it.orEmpty().contains(Char(0x2713)) }, "no check mark is spoken: $spoken")
        onAllNodes(role(Role.Checkbox) and hasContentDescription("Werk")).onFirst().performClick()
        waitUntil(timeoutMillis = 5_000) {
            onAllNodes(role(Role.Checkbox) and hasContentDescription("Werk")).fetchSemanticsNodes().single().config.getOrNull(SemanticsProperties.ToggleableState) == ToggleableState.Off
        }
    }

    @Test
    fun `a block that opens and closes is a button with an expanded or collapsed state`() = runDesktopComposeUiTest(393, 1600) {
        setContent {
            val scope = rememberCoroutineScope()
            val host = remember {
                val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
                val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing"))
                AppHost(settings, { api }, scope, todayDate = { "2026-12-01" })
            }
            GcTheme(regular = false, darkOverride = false) {
                CompositionLocalProvider(LocalLang provides Lang.NL) { InsightsScreen(host.stores.insights, host.stores.today, onSettings = {}) }
            }
        }
        fun states(): List<String> = onAllNodes(role(Role.Button) and SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription)).fetchSemanticsNodes()
            .mapNotNull { it.config.getOrNull(SemanticsProperties.StateDescription) }
        waitUntil(timeoutMillis = 10_000) { states().any { it == "uitgeklapt" || it == "ingeklapt" } }
        val first = states().first { it == "uitgeklapt" || it == "ingeklapt" }
        fun toggle() = onAllNodes(role(Role.Button) and SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, if (states().contains("uitgeklapt")) "uitgeklapt" else "ingeklapt")).onFirst().performClick()
        toggle()
        waitUntil(timeoutMillis = 5_000) { states().contains(if (first == "ingeklapt") "uitgeklapt" else "ingeklapt") }
        toggle()
        waitUntil(timeoutMillis = 5_000) { states().contains(first) }
    }

    // ---- #217: the focus ring ----

    private var dens = 1f
    private fun px(dp: Float) = (dp * dens).toInt()

    /** The pixel of node [tag] at ([x], [y]) dp from its top left corner. */
    private fun ComposeUiTest.pix(tag: String, x: Float, y: Float): Int = onNodeWithTag(tag).captureToImage().toPixelMap()[px(x), px(y)].toArgb()

    @Composable
    private fun Pair(input: InputMode, colorOut: (Int) -> Unit) {
        colorOut(Gc.colors.accentText.toArgb())
        dens = androidx.compose.ui.platform.LocalDensity.current.density
        CompositionLocalProvider(LocalInputModeManager provides FixedInput(input)) {
            // The scene is captured: a plain part's ring runs 4 pt outside its left and right edge, which its own picture would cut off.
            Row(Modifier.testTag("scene").padding(16.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp)) {
                Box(Modifier.testTag("a").width(120.dp).height(48.dp).gcClickable(role = Role.Button) { })
                Box(Modifier.testTag("b").width(120.dp).height(48.dp).gcClickable(role = Role.Button) { })
            }
        }
    }

    private fun ComposeUiTest.pair(input: InputMode): Int {
        var accent = 0
        setContent { GcTheme(regular = false, darkOverride = false) { Pair(input) { accent = it } } }
        return accent
    }

    private fun ComposeUiTest.hasRing(tag: String) = onNodeWithTag(tag).fetchSemanticsNode().config.contains(GcFocusRing)

    @Test
    fun `keyboard focus shows the ring and the neighbours stay where they are`() = runDesktopComposeUiTest(400, 200) {
        pair(InputMode.Keyboard)
        waitForIdle()
        val before = listOf("a", "b").map { onNodeWithTag(it).fetchSemanticsNode().boundsInRoot }
        assertFalse(hasRing("a"), "no ring before the focus")
        onNodeWithTag("a").requestFocus()
        waitForIdle()
        assertTrue(hasRing("a"), "the focused part shows the ring")
        assertFalse(hasRing("b"), "the neighbour shows none")
        assertEquals(before, listOf("a", "b").map { onNodeWithTag(it).fetchSemanticsNode().boundsInRoot }, "the ring moves and resizes nothing")
    }

    @Test
    fun `the ring is drawn in the accent colour at the edge and not without keyboard focus`() = runDesktopComposeUiTest(400, 200) {
        val accent = pair(InputMode.Keyboard)
        waitForIdle()
        // Part a sits at 16..136 dp, 16..64 dp in the scene. Its ring: 4 pt outside left and right (stroke 12..14 dp), flush above and below.
        fun top(x: Float) = pix("scene", x, 17f)
        fun leftOutside() = pix("scene", 13f, 40f)
        val plainTop = top(76f)
        assertNotEquals(accent, plainTop, "no ring yet")
        onNodeWithTag("a").requestFocus()
        waitForIdle()
        assertEquals(accent, top(76f), "the ring runs along the top edge")
        assertEquals(accent, leftOutside(), "and 4 pt outside the left edge, clear of the content")
        assertEquals(plainTop, top(76f + 120f + 16f), "the neighbour is untouched")
    }

    @Test
    fun `touch focus shows no ring`() = runDesktopComposeUiTest(400, 200) {
        val accent = pair(InputMode.Touch)
        waitForIdle()
        val plain = pix("scene", 76f, 17f)
        onNodeWithTag("a").requestFocus()
        waitForIdle()
        assertFalse(hasRing("a"), "VoiceOver and touch never draw it")
        val after = pix("scene", 76f, 17f)
        assertEquals(plain, after)
        assertNotEquals(accent, after)
    }

    // ---- #217 M1: the ring by where the part sits in its panel ----

    private fun ComposeUiTest.keyboardScene(content: @Composable (accent: (Int) -> Unit) -> Unit): Int {
        var accent = 0
        setContent {
            GcTheme(regular = false, darkOverride = false) {
                accent = Gc.colors.accentText.toArgb()
                dens = androidx.compose.ui.platform.LocalDensity.current.density
                CompositionLocalProvider(LocalInputModeManager provides FixedInput(InputMode.Keyboard)) { content { accent = it } }
            }
        }
        return accent
    }

    private fun ComposeUiTest.focus(tag: String) {
        onNodeWithTag(tag).requestFocus()
        waitForIdle()
    }

    @Test
    fun `the first row of a grouped section has its ring 4 pt inside and the panel corner does not cut it`() = runDesktopComposeUiTest(400, 400) {
        val accent = keyboardScene {
            androidx.compose.foundation.layout.Column(Modifier.testTag("scene")) {
                dev.opencoach.mobile.ui.components.GcListSection(style = dev.opencoach.mobile.ui.components.ListStyle.Grouped) {
                    Box(Modifier.testTag("first").fillMaxWidth().height(48.dp).gcClickable(role = Role.Button) { })
                    Box(Modifier.fillMaxWidth().height(48.dp))
                }
            }
        }
        focus("first")
        // Panel coordinates (the first row sits 1 dp above the panel top): the stroke is 4 pt inside the row, so 5 dp from the left (4..6) and
        // 4 dp from the top (3..5); the corner arc has radius 12, its 45 degree point is at 8.5 dp across and 7.5 dp down.
        assertEquals(accent, pix("scene", 5f, 24f), "the ring runs 4 pt inside the left edge")
        assertEquals(accent, pix("scene", 200f, 4f), "and 4 pt inside the top edge")
        assertNotEquals(accent, pix("scene", 1f, 24f), "nothing on the edge itself")
        assertEquals(accent, pix("scene", 8.5f, 7.5f), "the corner arc is whole: the panel's 20 pt corner does not cut it")
    }

    @Test
    fun `the last row of a grouped section has its ring 4 pt inside the bottom and the corner arc whole`() = runDesktopComposeUiTest(400, 400) {
        val accent = keyboardScene {
            androidx.compose.foundation.layout.Column(Modifier.testTag("scene")) {
                dev.opencoach.mobile.ui.components.GcListSection(style = dev.opencoach.mobile.ui.components.ListStyle.Grouped) {
                    Box(Modifier.fillMaxWidth().height(48.dp))
                    Box(Modifier.testTag("last").fillMaxWidth().height(48.dp).gcClickable(role = Role.Button) { })
                }
            }
        }
        focus("last")
        assertEquals(accent, pix("last", 200f, 43f), "4 pt inside the bottom edge (48 - 4 - 1)")
        assertEquals(accent, pix("last", 8.5f, 39.5f), "the bottom corner arc is whole")
    }

    @Test
    fun `a text button in a padded panel has its ring 4 pt outside and clear of the text`() = runDesktopComposeUiTest(400, 400) {
        val accent = keyboardScene {
            dev.opencoach.mobile.ui.components.Panel(Modifier.testTag("scene"), padding = true) {
                Box(Modifier.testTag("tb").width(100.dp).height(44.dp).gcClickable(role = Role.Button) { })
            }
        }
        focus("tb")
        // The button sits at 16 dp in the panel; the ring's left stroke is 12..14 dp and its right stroke 118..120 dp, in panel coordinates.
        assertEquals(accent, pix("scene", 13f, 38f), "the left stroke is 4 pt outside the part")
        assertEquals(accent, pix("scene", 119f, 38f), "and the right")
        assertNotEquals(accent, pix("scene", 15f, 38f), "the 2 pt next to the text stay clear")
        assertEquals(accent, pix("scene", 66f, 17f), "flush above (the panel padding is 16 dp, there is room for nothing outside there)")
    }

    @Test
    fun `a text button in an unpadded panel at the panel edge has its ring 4 pt inside the panel`() = runDesktopComposeUiTest(400, 400) {
        val accent = keyboardScene {
            dev.opencoach.mobile.ui.components.Panel(Modifier.testTag("scene"), padding = false) {
                Box(Modifier.testTag("tb").width(100.dp).height(44.dp).gcClickable(role = Role.Button) { })
                Box(Modifier.fillMaxWidth().height(44.dp))
            }
        }
        focus("tb")
        assertEquals(accent, pix("scene", 5f, 22f), "the left stroke is 4 pt inside the panel's edge (it cannot go outside it)")
        assertNotEquals(accent, pix("scene", 1f, 22f), "nothing on the panel edge")
        assertEquals(accent, pix("scene", 103f, 22f), "the right stroke is 4 pt outside the part")
        assertEquals(accent, pix("scene", 50f, 5f), "and 4 pt inside the top")
    }

    @Test
    fun `a row of a plain section at an accessibility size has the plain ring outside its edges`() = runDesktopComposeUiTest(400, 400) {
        val accent = keyboardScene {
            androidx.compose.foundation.layout.Column(Modifier.testTag("scene").padding(16.dp)) {
                dev.opencoach.mobile.ui.components.GcListSection(style = dev.opencoach.mobile.ui.components.ListStyle.Plain) {
                    Box(Modifier.fillMaxWidth().height(48.dp))
                    Box(Modifier.testTag("flat").fillMaxWidth().height(48.dp).gcClickable(role = Role.Button) { })
                }
            }
        }
        focus("flat")
        // The list column clips only above and below: the ring 4 pt outside the left edge (stroke 12..14 dp in the scene) stays whole.
        assertEquals(accent, pix("scene", 13f, 16f + 48f + 24f), "outside the left edge, not cut by the list")
    }

    @Test
    fun `the first row of a plain section has its whole top stroke 2 dp thick at an accessibility size`() = runDesktopComposeUiTest(400, 400) {
        val accent = keyboardScene {
            androidx.compose.foundation.layout.Column(Modifier.testTag("scene").padding(16.dp)) {
                dev.opencoach.mobile.ui.components.GcListSection(style = dev.opencoach.mobile.ui.components.ListStyle.Plain) {
                    Box(Modifier.testTag("first").fillMaxWidth().height(48.dp).gcClickable(role = Role.Button) { })
                    Box(Modifier.fillMaxWidth().height(48.dp))
                }
            }
        }
        focus("first")
        // The section hides 1 pt of its first row at the top (scene y 15..16 is cut): the stroke starts 1 pt inside the row, so both its dp
        // (scene 16..18) are drawn; before it was 15..17 with one of them cut away.
        assertEquals(accent, pix("scene", 100f, 16.5f), "the top stroke, first dp")
        assertEquals(accent, pix("scene", 100f, 17.5f), "the top stroke, second dp")
    }

    @Test
    fun `a disabled clickable shows no ring when a focusable child has the focus`() = runDesktopComposeUiTest(400, 200) {
        keyboardScene {
            Box(Modifier.testTag("parent").width(120.dp).height(48.dp).gcClickable(role = Role.Button, enabled = false) { }) {
                Box(Modifier.testTag("child").size(40.dp).focusable())
            }
        }
        onNodeWithTag("child", useUnmergedTree = true).requestFocus()
        waitForIdle()
        assertFalse(hasRing("parent"), "the parent is disabled: it has no focus of its own to show")
    }

    // ---- #217 M4: on a filled control the ring has the label colour ----

    private fun ComposeUiTest.keyboardDark(content: @Composable (GcColors) -> Unit): GcColors {
        var colors: GcColors? = null
        setContent {
            GcTheme(regular = false, darkOverride = true) {
                colors = Gc.colors
                dens = androidx.compose.ui.platform.LocalDensity.current.density
                CompositionLocalProvider(LocalInputModeManager provides FixedInput(InputMode.Keyboard), LocalLang provides Lang.NL) { content(Gc.colors) }
            }
        }
        waitForIdle()
        return checkNotNull(colors)
    }

    private fun ComposeUiTest.ringOnFill(focused: SemanticsMatcher, picture: SemanticsMatcher, expectedRing: androidx.compose.ui.graphics.Color, atY: Float) {
        val map = { onNode(picture).captureToImage().toPixelMap() }
        val width = onNode(picture).fetchSemanticsNode().boundsInRoot.width / dens
        val before = map()[px(width / 2), px(atY)].toArgb()
        onNode(focused).requestFocus()
        waitForIdle()
        // The ring stands 2 dp clear of the edge (design M1: the fill shows on both sides of it, so it does not blend into the page): it
        // covers 2 to 4 dp from the edge, sampled at 3; at 1 dp (between the edge and the ring) the fill is still there.
        val ring = map()[px(width / 2), px(atY + 2f)].toArgb()
        val gap = map()[px(width / 2), px(atY)].toArgb()
        val column = (0..8).map { y -> map()[px(width / 2), px(y.toFloat())].toArgb().toUInt().toString(16) }
        assertEquals(expectedRing.toArgb(), ring, "the ring has the label colour; the top pixels in dp: $column, expected ${expectedRing.toArgb().toUInt().toString(16)}")
        assertEquals(before, gap, "1 dp from the edge is still the fill: $column")
        assertNotEquals(before, ring, "and the ring shows on the fill")
    }

    @Test
    fun `the ring of the commit capsule has the label colour and shows on its fill in the dark set`() = runDesktopComposeUiTest(400, 200) {
        var colors: GcColors? = null
        keyboardDark { c -> colors = c; dev.opencoach.mobile.ui.screens.food.CommitCapsule("Opslaan", false, { }, Modifier.testTag("cap")) }
        ringOnFill(role(Role.Button), hasTestTag("cap"), checkNotNull(colors).onAccent, atY = 1f)
    }

    @Test
    fun `the ring of a selected chip has the label colour and shows on its fill in the dark set`() = runDesktopComposeUiTest(400, 200) {
        var colors: GcColors? = null
        keyboardDark { c -> colors = c; dev.opencoach.mobile.ui.components.Chip("Kies", Modifier.testTag("chip"), selected = true) { } }
        ringOnFill(role(Role.Button), hasTestTag("chip"), checkNotNull(colors).surface, atY = 1f)
    }

    private val items = listOf(
        dev.opencoach.mobile.ui.components.NavItem("a", "Een", dev.opencoach.mobile.ui.icons.GcIcons.ChevronRight),
        dev.opencoach.mobile.ui.components.NavItem("b", "Twee", dev.opencoach.mobile.ui.icons.GcIcons.ChevronRight),
    )
    private val settingsItem = dev.opencoach.mobile.ui.components.NavItem("s", "Instellingen", dev.opencoach.mobile.ui.icons.GcIcons.ChevronRight)

    private fun selectedTab() = role(Role.Tab) and SemanticsMatcher.expectValue(SemanticsProperties.Selected, true)

    @Test
    fun `the ring of the selected tab has the label colour and shows on its fill in the dark set`() = runDesktopComposeUiTest(393, 400) {
        var colors: GcColors? = null
        keyboardDark { c ->
            colors = c
            dev.opencoach.mobile.ui.components.GcScaffold(false, false, items, "a", { }, settingsItem, false, { }, null) { Box(Modifier.fillMaxWidth()) }
        }
        ringOnFill(selectedTab(), selectedTab(), checkNotNull(colors).onAccent, atY = 1f)
    }

    @Test
    fun `the ring of the selected sidebar item has the label colour and shows on its fill in the dark set`() = runDesktopComposeUiTest(900, 500) {
        var colors: GcColors? = null
        keyboardDark { c ->
            colors = c
            dev.opencoach.mobile.ui.components.GcScaffold(true, false, items, "a", { }, settingsItem, false, { }, null) { Box(Modifier.fillMaxWidth()) }
        }
        ringOnFill(selectedTab(), selectedTab(), checkNotNull(colors).onAccent, atY = 1f)
    }

    // ---- #295: the word of a tab and the ring round it ----

    private fun navItems(vararg words: String) = words.map { dev.opencoach.mobile.ui.components.NavItem(it, it, dev.opencoach.mobile.ui.icons.GcIcons.ChevronRight) }

    @Test
    fun `at the largest text the word of every tab stays inside the ring, and at the normal size the tabs are as wide as each other`() {
        val nl = navItems("Vandaag", "Coach", "Eten", "Week", "Verloop")
        val en = navItems("Today", "Coach", "Food", "Week", "Trends")
        for (tabs in listOf(nl, en)) for (width in listOf(393, 375)) for (large in listOf(false, true)) runDesktopComposeUiTest(width, 400) {
            setContent {
                GcTheme(regular = false, darkOverride = false, a11yOverride = if (large) dev.opencoach.mobile.ui.theme.PlatformA11y.Ax5 else null) {
                    dens = androidx.compose.ui.platform.LocalDensity.current.density
                    dev.opencoach.mobile.ui.components.GcScaffold(false, false, tabs, tabs.first().key, { }, settingsItem, false, { }, null) { Box(Modifier.fillMaxWidth()) }
                }
            }
            val cells = onAllNodes(role(Role.Tab)).fetchSemanticsNodes().map { it.boundsInRoot }
            assertEquals(5, cells.size)
            tabs.zip(cells).forEach { (item, cell) ->
                val node = onAllNodes(androidx.compose.ui.test.hasText(item.label), useUnmergedTree = true).fetchSemanticsNodes().single()
                val out = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
                node.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
                val word = out.single().multiParagraph.maxIntrinsicWidth
                // 2 clear of the edge, 2 of ring, 2 of air on each side.
                assertTrue(cell.width - word >= 2 * px(6f), "${item.label} at $width, large=$large: ${cell.width} for a word of $word")
            }
            if (!large) assertTrue(cells.all { kotlin.math.abs(it.width - cells[0].width) <= 1f }, "equal tabs: ${cells.map { it.width }}")
        }
    }

    @Test
    fun `five tabs with Energie on a 320 screen at the largest text keep every word whole`() = runDesktopComposeUiTest(320, 400) {
        val tabs = navItems("Energie", "Vandaag", "Coach", "Eten", "Verloop")
        setContent {
            GcTheme(regular = false, darkOverride = false, a11yOverride = dev.opencoach.mobile.ui.theme.PlatformA11y.Ax5) {
                dev.opencoach.mobile.ui.components.GcScaffold(false, false, tabs, tabs.first().key, { }, settingsItem, false, { }, null) { Box(Modifier.fillMaxWidth()) }
            }
        }
        val cells = onAllNodes(role(Role.Tab)).fetchSemanticsNodes().map { it.boundsInRoot }
        tabs.zip(cells).forEach { (item, cell) ->
            val node = onAllNodes(androidx.compose.ui.test.hasText(item.label), useUnmergedTree = true).fetchSemanticsNodes().single()
            val out = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            node.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
            val word = out.single().multiParagraph.maxIntrinsicWidth
            assertTrue(cell.width >= word, "${item.label}: ${cell.width} for a word of $word")
        }
    }

    // ---- #295: the shared parts that have a click of their own ----

    @Test
    fun `every shared part that can have the keyboard focus shows the ring, one at a time`() {
        val parts: Map<String, @Composable () -> Unit> = mapOf(
            "primary" to { GcButton("Opslaan", {}, kind = ActionKind.Primary) },
            "secondary" to { GcButton("Annuleren", {}, kind = ActionKind.Secondary) },
            "plain" to { GcButton("Verwijderen", {}) },
            "segments" to { GcSegmented(listOf("Een", "Twee"), 0, {}, a11yLabel = "keuze") },
            "chips" to { GcFilterChips(listOf("Kracht", "Hardlopen"), setOf(0), {}, "soort") },
            "switch" to { GcToggleRow("Meldingen", true, {}) },
            "checkbox" to { GcToggleRow("Sauna", false, {}, kind = ToggleKind.Checkbox) },
            "stepper" to { GcDayPager("di 1 dec", {}, {}, "Vorige dag", "Volgende dag") },
            "days" to { GcDayToggles(listOf("ma", "di", "wo", "do", "vr", "za", "zo"), listOf("maandag", "dinsdag", "woensdag", "donderdag", "vrijdag", "zaterdag", "zondag"), setOf(1), {}) },
            "track" to { Track(listOf("Gepland", "Gedaan"), 0, {}, "status") },
            "readout" to { UpdatedButton("Bijgewerkt 07:12", false, {}) },
            "doors" to { DoorList(listOf(DoorItem("Alle cijfers", null) {})) },
        )
        for ((name, part) in parts) runDesktopComposeUiTest(393, 600) {
            keyboardScene { Column(Modifier.padding(20.dp)) { part() } }
            val focusable = SemanticsMatcher.keyIsDefined(SemanticsProperties.Focused)
            val n = onAllNodes(focusable).fetchSemanticsNodes().size
            assertTrue(n > 0, "$name can have the focus")
            for (i in 0 until n) {
                onAllNodes(focusable)[i].requestFocus()
                waitForIdle()
                assertEquals(1, onAllNodes(SemanticsMatcher.keyIsDefined(GcFocusRing)).fetchSemanticsNodes().size, "$name, stop ${i + 1} of $n")
            }
        }
    }

    /** The pixels of a column down the middle of [picture], from the first one that has the colour [fill]. */
    private fun ComposeUiTest.fromFill(picture: SemanticsMatcher, fill: androidx.compose.ui.graphics.Color): List<Int> {
        val map = onNode(picture).captureToImage().toPixelMap()
        val column = (0 until map.height).map { map[map.width / 4, it].toArgb() }
        return column.drop(column.indexOf(fill.toArgb()).also { assertTrue(it >= 0, "the fill is on the picture") })
    }

    @Test
    fun `the ring of the main button runs inside its own fill in the label colour, also where the touch target is larger than the button`() {
        // Large text: a 56 pt target round a button that is lower than that; the ring belongs to the button, not to the target.
        for (large in listOf(false, true)) runDesktopComposeUiTest(400, 200) {
            var colors: GcColors? = null
            setContent {
                GcTheme(regular = false, darkOverride = false, largeText = large) {
                    colors = Gc.colors
                    dens = androidx.compose.ui.platform.LocalDensity.current.density
                    CompositionLocalProvider(LocalInputModeManager provides FixedInput(InputMode.Keyboard)) {
                        Box(Modifier.testTag("scene").padding(20.dp)) { GcButton("Opslaan van je antwoorden", {}, kind = ActionKind.Primary) }
                    }
                }
            }
            onNode(role(Role.Button)).requestFocus()
            waitForIdle()
            val c = checkNotNull(colors)
            val column = fromFill(hasTestTag("scene"), c.accent)
            assertEquals(c.accent.toArgb(), column[px(1f)], "large=$large: the fill shows outside the ring")
            assertEquals(c.onAccent.toArgb(), column[px(3f)], "large=$large: the ring, 2 to 4 dp from the edge of the fill")
        }
    }

    @Test
    fun `a chosen segment and one in focus are not the same picture`() = runDesktopComposeUiTest(400, 200) {
        var ink = 0
        val accent = keyboardScene {
            ink = Gc.colors.ink.toArgb()
            Box(Modifier.testTag("scene").padding(20.dp)) { GcSegmented(listOf("Een", "Twee"), 0, {}, a11yLabel = "keuze") }
        }
        fun colours() = onNodeWithTag("scene").captureToImage().toPixelMap().let { m -> (0 until m.height).map { m[m.width / 5, it].toArgb() } }
        val before = colours()
        assertTrue(accent in before, "the chosen segment has its accent edge")
        // The chosen segment is drawn last (Material), so it is not the first node of the tree.
        onNode(role(Role.RadioButton) and SemanticsMatcher.expectValue(SemanticsProperties.Selected, true)).requestFocus()
        waitForIdle()
        val y = before.indexOf(accent)
        assertEquals(accent, colours()[y], "the accent edge stays")
        assertEquals(ink, colours()[y + px(3f)], "and the ring stands inside it in the colour of the label")
    }

    @Test
    fun `a screen that draws its own ring switches the shared one off`()= runDesktopComposeUiTest(400, 200) {
        setContent {
            GcTheme(regular = false, darkOverride = false) {
                CompositionLocalProvider(LocalInputModeManager provides FixedInput(InputMode.Keyboard)) {
                    CompositionLocalProvider(dev.opencoach.mobile.ui.components.LocalGcFocusRing provides false) {
                        Box(Modifier.testTag("own").width(120.dp).height(48.dp).gcClickable(role = Role.Button) { })
                    }
                }
            }
        }
        onNodeWithTag("own").requestFocus()
        waitForIdle()
        assertFalse(hasRing("own"), "the part keeps to its own ring")
    }
}
