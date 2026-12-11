package dev.garmincoach.mobile.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.ui.icons.GcIcons
import dev.garmincoach.mobile.ui.theme.Gc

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
        Row(Modifier.fillMaxSize().background(c.bg)) {
            Column(
                Modifier.width(if (rail) Gc.spacing.rail else Gc.spacing.sidebar).fillMaxHeight().background(c.surface)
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

/** Space the content leaves free for the floating tab bar on iPhone. */
val TabBarClearance = 88.dp

@Composable
private fun TabBar(items: List<NavItem>, selected: String?, onSelect: (String) -> Unit, modifier: Modifier) {
    val c = Gc.colors
    Row(
        modifier.navigationBarsPadding().padding(horizontal = 12.dp, vertical = 4.dp).fillMaxWidth().height(64.dp)
            .shadow(24.dp, Gc.shapes.capsule, ambientColor = Color.Black.copy(alpha = 0.10f), spotColor = Color.Black.copy(alpha = 0.10f))
            .clip(Gc.shapes.capsule).background(c.surface).padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { item ->
            val on = item.key == selected
            Column(
                Modifier.weight(1f).fillMaxHeight().clip(Gc.shapes.capsule).background(if (on) c.accent else c.surface)
                    .gcClickable(role = Role.Tab) { onSelect(item.key) }
                    .semantics(mergeDescendants = true) { this.selected = on; contentDescription = item.label },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(if (on) item.selectedIcon else item.icon, contentDescription = null, tint = if (on) c.onAccent else c.ink2, modifier = Modifier.size(22.dp))
                Text(item.label, style = Gc.type.tab, color = if (on) c.onAccent else c.ink2, maxLines = 1, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun SidebarItem(item: NavItem, on: Boolean, rail: Boolean, onClick: () -> Unit) {
    val c = Gc.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(vertical = 2.dp).clip(Gc.shapes.control)
            .background(if (on) c.accent else c.surface).gcClickable(role = Role.Tab, onClick = onClick)
            .semantics(mergeDescendants = true) { selected = on; contentDescription = item.label }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (rail) Arrangement.Center else Arrangement.Start,
    ) {
        val content = if (on) c.onAccent else c.ink
        Icon(if (on) item.selectedIcon else item.icon, contentDescription = null, tint = content, modifier = Modifier.size(22.dp))
        if (!rail) Text("  ${item.label}", style = if (on) Gc.type.bodyStrong else Gc.type.body, color = content)
    }
}
