package dev.opencoach.mobile.ui.screens.plan

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import dev.opencoach.mobile.ui.components.Text
import dev.opencoach.mobile.ui.components.spokenWithoutTick
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.ActionStatus
import dev.opencoach.mobile.api.CoachAction
import dev.opencoach.mobile.i18n.v4
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.GcButtonRow
import dev.opencoach.mobile.ui.components.ResultLine
import dev.opencoach.mobile.ui.theme.Gc

/** Test tags of the coach's action cards and link buttons (ADR 0025 §7). */
object CoachActionTags {
    fun card(id: Long) = "coach-action-$id"
    const val LINK = "coach-link"
}

/**
 * ADR 0025 §7: an action card under a coach message. OPEN shows the title, the lines, a Primary [CoachAction.confirmLabel] and a
 * Secondary [CoachAction.dismissLabel] (both server-rendered); DONE shows "✓ doneText", DISMISSED and FAILED their doneText, all
 * without buttons. While a request runs the Primary spins and neither button acts; a failed request shows the generic save error
 * line and the Primary is the retry. No word here is the app's own except those generic ones.
 */
@Composable
internal fun CoachActionCard(
    a: CoachAction,
    busy: Boolean,
    failed: Boolean,
    onAccept: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val lang = LocalLang.current
    val c = Gc.colors
    Column(modifier.fillMaxWidth().clip(Gc.shapes.panel).background(c.surface).padding(16.dp).testTag(CoachActionTags.card(a.id))) {
        Text(a.title, style = Gc.type.takeaway, color = c.ink, modifier = Modifier.semantics { heading() })
        a.lines.forEach { Text(it, style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.padding(top = 2.dp)) }
        when (a.status) {
            ActionStatus.OPEN -> {
                GcButtonRow(
                    primary = { m -> GcButton(a.confirmLabel, onAccept, m, kind = ActionKind.Primary, busy = busy) },
                    secondary = { m -> GcButton(a.dismissLabel, onDismiss, m, enabled = !busy) },
                    modifier = Modifier.padding(top = 12.dp),
                )
                if (failed && !busy) ResultLine("${lang.v4.notSaved} · ${lang.v4.retry}", rule = false)
            }
            ActionStatus.DONE -> a.doneText?.let { Text("✓ $it", style = Gc.type.subhead, color = c.ink, modifier = Modifier.padding(top = 8.dp).spokenWithoutTick("✓ $it") { liveRegion = LiveRegionMode.Polite }) }
            ActionStatus.DISMISSED, ActionStatus.FAILED ->
                a.doneText?.let { Text(it, style = Gc.type.subhead, color = c.ink, modifier = Modifier.padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }) }
            ActionStatus.UNKNOWN -> Unit
        }
    }
}

/** The link buttons of a coach message: quiet, like the chat's "Opnieuw" (Plain). A route the app does not know shows no button. */
@Composable
internal fun CoachLinkButtons(links: List<dev.opencoach.mobile.api.CoachLink>, onOpen: (String, String) -> Unit) {
    links.forEach { link ->
        val target = CoachLinkRoutes.shellRoute(link.route) ?: return@forEach
        GcButton(link.label, { onOpen(target.first, target.second) }, Modifier.testTag(CoachActionTags.LINK), chevron = true)
    }
}

/**
 * ADR 0025 §3: the neutral link vocabulary mapped to the shell's routes `(key, arg)`; the shell's `RouteDecision` decides tab, push or
 * sheet. Unknown routes and malformed ids map to null (no button).
 */
object CoachLinkRoutes {
    private val date = Regex("""\d{4}-\d{2}-\d{2}""")

    fun shellRoute(route: String): Pair<String, String>? = when {
        route == "today" -> "today" to ""
        route == "food" -> "food" to ""
        route.startsWith("food:") -> route.removePrefix("food:").takeIf { date.matches(it) }?.let { "food" to it }
        route == "week" -> "week" to ""
        route == "weight" -> "weight" to ""
        route == "days" -> "days" to ""
        route == "workouts" -> "workouts" to ""
        route.startsWith("workout:") -> route.removePrefix("workout:").toLongOrNull()?.let { "workout" to it.toString() }
        route == "journal" -> "journal" to ""
        route == "strength" -> "strength" to ""
        route == "settings:coach" -> "settings-sheet" to "coach"
        else -> null
    }
}
