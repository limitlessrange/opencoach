package dev.opencoach.mobile.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.text.SegmentLayout
import dev.opencoach.mobile.ui.icons.GcIcons
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.inShape

/** A navigation destination as the shell shows it; [selectedIcon] for a filled form (the cairn, design v3 §6). */
data class NavItem(val key: String, val label: String, val icon: ImageVector, val selectedIcon: ImageVector = icon)

/**
 * The adaptive shell (§2): compact (< 700 pt) = content + a floating opaque capsule tab bar (64 pt, 11 pt labels,
 * selected = ink on a surface2 pill); regular = a 260 pt sidebar (brand, the five items, spacer, Instellingen, the
 * sync line), or a 76 pt icon rail when [rail] (Dagen, Trainingen with their list).
 */
@Composable
fun GcScaffold(
    regular: Boolean,
    rail: Boolean,
    items: List<NavItem>,
    selected: String?,
    onSelect: (String) -> Unit,
    settings: NavItem,
    settingsSelected: Boolean,
    onSettings: () -> Unit,
    syncLine: String?,
    tabBarHidden: Boolean = false,
    content: @Composable () -> Unit,
) {
    val c = Gc.colors
    if (regular) {
        // At an accessibility size the sidebar's words are at most `button` size (inside a shape) and the sidebar is as wide as its longest word needs
        // (220 to 320): beside it the words broke or stood larger than the page's own (#323).
        val ax = Gc.a11y.accessibilitySize
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val wordStyle = Gc.type.bodyStrong.inShape()
        val icon = gcIconSize(22.dp)
        val wide = remember(items, settings, wordStyle, icon, density, ax) {
            if (!ax) null else with(density) { sidebarWidth((items + settings).maxOf { measurer.measure(it.label, wordStyle, softWrap = false).size.width.toDp() }, icon) }
        }
        Row(Modifier.fillMaxSize().background(c.bg)) {
            Column(
                Modifier.width(if (rail) Gc.spacing.rail else wide ?: Gc.spacing.sidebar).fillMaxHeight().background(c.surface)
                    .windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = if (rail) 8.dp else 12.dp, vertical = 12.dp),
            ) {
                // v4 D20: no brand row (the cairn is the Vandaag icon); items start ≥ 52 pt from the top.
                Spacer(Modifier.height(if (rail) 44.dp else 40.dp))
                items.forEach { SidebarItem(it, it.key == selected && !settingsSelected, rail) { onSelect(it.key) } }
                Spacer(Modifier.weight(1f))
                SidebarItem(settings, settingsSelected, rail, onSettings)
                // v4 D16: the sidebar sync line is gone; "Bijgewerkt ↻" on the page is the one freshness readout.
            }
            Box(Modifier.width(1.dp).fillMaxHeight().background(c.hair))
            Box(Modifier.weight(1f).fillMaxHeight().windowInsetsPadding(WindowInsets.safeDrawing)) { content() }
        }
    } else {
        Box(Modifier.fillMaxSize().background(c.bg)) {
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) { content() }
            if (!tabBarHidden) TabBar(items, if (settingsSelected) null else selected, onSelect, Modifier.align(Alignment.BottomCenter))
        }
    }
}

/**
 * Space the content leaves free under the Compose chrome's floating tab bar (the pictures and `-composeChrome`; the native shell gives its own,
 * [dev.opencoach.mobile.ui.bottomClearance]). The same number as on the phone: the safe area under the system's tab bar (83) + 16 (#165).
 */
val TabBarClearance = 99.dp

@Composable
private fun TabBar(items: List<NavItem>, selected: String?, onSelect: (String) -> Unit, modifier: Modifier) {
    val c = Gc.colors
    val style = Gc.type.tab
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val needs = remember(items, style, density) {
        items.map { with(density) { measurer.measure(it.label, style, softWrap = false).size.width.toDp().value } + 2 * TAB_SIDE }
    }
    BoxWithConstraints(
        modifier.navigationBarsPadding().padding(horizontal = 12.dp, vertical = 4.dp).fillMaxWidth().height(64.dp)
            .shadow(24.dp, Gc.shapes.capsule, ambientColor = Color.Black.copy(alpha = 0.10f), spotColor = Color.Black.copy(alpha = 0.10f))
            .clip(Gc.shapes.capsule).background(c.surface).padding(6.dp),
    ) {
        // Five tabs as wide as each other, until a word does not fit its tab (large text, "Vandaag"): then each gets its word's width plus an equal
        // share of the room that is left, so no word is cut by its tab. The tab is then less round and its icon and word stand a little higher: the
        // word of a full tab would run into the round end, and the focus ring through its first and last letter (#295).
        val room = maxWidth.value - TAB_GAP * (items.size - 1)
        val even = needs.all { it <= room / items.size }
        // Where the words do not even fit with that room beside them (five tabs at 320 with "Energie", #330), the room beside a word gives way: the word is whole.
        val weights = when {
            even -> items.map { 1f }
            needs.sum() <= room -> SegmentLayout.weights(needs, room, 0f)
            else -> SegmentLayout.weights(needs.map { it - 2 * TAB_SIDE }, room, 0f)
        }
        val shape = if (even) Gc.shapes.capsule else FullTabShape
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(TAB_GAP.dp), verticalAlignment = Alignment.CenterVertically) {
            items.forEachIndexed { i, item ->
                val on = item.key == selected
                Column(
                    Modifier.weight(weights[i]).fillMaxHeight().clip(shape).background(if (on) c.accent else c.surface)
                        .gcClickable(role = Role.Tab, shape = shape, ring = if (on) c.onAccent else null) { onSelect(item.key) }
                        .spokenOnce(item.label) { this.selected = on }.padding(bottom = if (even) 0.dp else 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(if (on) item.selectedIcon else item.icon, contentDescription = null, tint = if (on) c.onAccent else c.ink2, modifier = Modifier.size(22.dp))
                    Text(item.label, style = style, color = if (on) c.onAccent else c.ink2, maxLines = 1, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

/** The room (pt) a tab keeps on each side of its word: the focus ring ends at 4, and the round end of the tab takes the rest beside the word. */
private const val TAB_SIDE = 10f
private const val TAB_GAP = 2f

/** A tab that its word fills: round enough to stay inside the bar's own round end, straight enough for the word. */
private val FullTabShape = RoundedCornerShape(16.dp)

@Composable
private fun SidebarItem(item: NavItem, on: Boolean, rail: Boolean, onClick: () -> Unit) {
    val c = Gc.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(vertical = 2.dp).clip(Gc.shapes.control)
            .background(if (on) c.accent else c.surface).gcClickable(role = Role.Tab, shape = Gc.shapes.control, ring = if (on) c.onAccent else null, onClick = onClick)
            .spokenOnce(item.label) { selected = on }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (rail) Arrangement.Center else Arrangement.Start,
    ) {
        val content = if (on) c.onAccent else c.ink
        val ax = Gc.a11y.accessibilitySize
        // At an accessibility size the icon grows with its word and stands in the middle of it, 8 before it (no typed spaces); at most `button` size.
        Icon(if (on) item.selectedIcon else item.icon, contentDescription = null, tint = content, modifier = Modifier.size(if (ax) gcIconSize(22.dp) else 22.dp))
        if (!rail && ax) Text(item.label, style = (if (on) Gc.type.bodyStrong else Gc.type.body).inShape(), color = content, modifier = Modifier.padding(start = 8.dp))
        else if (!rail) Text("  ${item.label}", style = if (on) Gc.type.bodyStrong else Gc.type.body, color = content)
    }
}

/**
 * The width of the iPad's sidebar at an accessibility size: its longest word at the `bodyStrong` size of a shape, plus 48 (12 + 12 of the sidebar and
 * 12 + 12 of an item), the icon and the 8 between, never under 220 nor over 320.
 */
internal fun sidebarWidth(longestWord: androidx.compose.ui.unit.Dp, icon: androidx.compose.ui.unit.Dp): androidx.compose.ui.unit.Dp =
    (longestWord + 48.dp + icon + 8.dp).coerceIn(220.dp, 320.dp)
