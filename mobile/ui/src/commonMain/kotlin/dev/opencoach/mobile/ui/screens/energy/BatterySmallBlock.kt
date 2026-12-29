package dev.opencoach.mobile.ui.screens.energy

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import dev.opencoach.mobile.state.EnergyListPlan
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.focusable
import dev.opencoach.mobile.ui.components.Text
import dev.opencoach.mobile.api.ExerciseState
import dev.opencoach.mobile.i18n.batteries
import dev.opencoach.mobile.i18n.energy
import dev.opencoach.mobile.state.EnergyDayStore
import dev.opencoach.mobile.text.BatterySmall
import dev.opencoach.mobile.text.SmallAct
import dev.opencoach.mobile.text.SmallPlan
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.components.ClickFocus
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.Hairline
import dev.opencoach.mobile.ui.components.RuledText
import dev.opencoach.mobile.ui.components.clickFocus
import dev.opencoach.mobile.ui.components.gcClickable
import dev.opencoach.mobile.ui.components.gcIconSize
import dev.opencoach.mobile.ui.components.spokenOnce
import dev.opencoach.mobile.ui.i18n.redesign
import dev.opencoach.mobile.ui.theme.ET
import dev.opencoach.mobile.ui.theme.Gc
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Test tags of something small at a very low score (ADR 0035 section 12.12; sign-off `something-small-signoff.md`). */
internal object SmallTags {
    const val BLOCK = "battery-small"
    const val RULE = "battery-small-rule"
    const val RULE_END = "battery-small-rule-end"
    const val LEAD = "battery-small-lead"
    const val ROW = "battery-small-row"
    const val BODY = "battery-small-body"
    const val FREE = "battery-small-free"
    const val NOT_NOW = "battery-small-not-now"
    const val OTHER = "battery-small-other"
    const val LINE = "battery-small-line"
    const val UNDO = "battery-small-undo"
    const val NEVER = "battery-small-never"
    const val FAIL = "battery-small-fail"
    const val RETRY = "battery-small-retry"
}

/** The places focus can go in the block: the row, the line of `NOT_NOW` or `NEVER`, and the verbs. */
internal class SmallFocusers(
    val row: ClickFocus = ClickFocus(), val line: FocusRequester = FocusRequester(),
    val notNow: ClickFocus = ClickFocus(), val never: ClickFocus = ClickFocus(), val undo: ClickFocus = ClickFocus(), val other: ClickFocus = ClickFocus(),
) {
    fun verb(a: SmallAct): ClickFocus = when (a) { SmallAct.NOT_NOW -> notNow; SmallAct.NEVER -> never; SmallAct.UNDO -> undo }
}

/**
 * Something small at a very low score (ADR 0035 section 12.12): between the over-limit line and "Aanpassen", a hairline above and below. One row (title, time, chevron) that
 * opens in its place; open: the text, `free` and "Liever iets anders". After "Niet nu" or "Nooit meer tonen" the line of that answer and its verbs. Busy looks as it did (no fade,
 * spinner or word): every verb and the row are announced as disabled, stay focusable and ignore taps. The row is one stop that says whether it is open; a verb says what it is
 * about (the row's title or the line), so "Ongedaan maken" can stand on the page twice. No motion; the targets are 56.
 */
@Composable
internal fun SmallBlock(
    store: EnergyDayStore, plan: SmallPlan, focus: SmallFocusers, modifier: Modifier = Modifier,
    /** The page's scroll (null = no page to scroll, as a card alone). */
    page: PageScroll? = null,
    /** The check or a sheet of the page is open, or the page is not on show: nothing scrolls (ADR 0035 12.12 "Scrolling": the wish is dropped, not kept). */
    quiet: () -> Boolean = { false },
) {
    val lang = LocalLang.current
    val w = lang.batteries
    val c = Gc.colors
    val scope = rememberCoroutineScope()
    // Scrolling (ADR 0035 12.12): after the person's own tap that opens the row, and when the failure of their own tap appears, the page scrolls at once (no motion, the page's own
    // `scrollBy`) just far enough that the end of the block stands above the tab bar, never so far that the row's (or the failure's) own top leaves the screen. A read, another
    // device or a block that appears scroll nothing; and nothing scrolls while the check or a sheet is open or the page is off show.
    val places = remember { SmallPlaces() }
    var wantOpen by remember { mutableStateOf(false) }
    var wantFail by remember { mutableStateOf(false) }
    val opened = (plan as? SmallPlan.Offer)?.open == true
    val failedNow = plan.failed != null
    LaunchedEffect(opened, failedNow) {
        val fromOpen = opened && wantOpen
        val fromFail = failedNow && wantFail
        if (opened) wantOpen = false
        if (failedNow) wantFail = false
        if (!fromOpen && !fromFail) return@LaunchedEffect
        // the block has its new height in the frame after the answer
        withFrameNanos { }
        withFrameNanos { }
        // a hidden page is drawn only on return: the store knows whether the failure landed on show
        if (quiet() || (fromFail && !store.smallFailOnShow)) return@LaunchedEffect
        page?.bringIn(if (fromFail) places.fail else places.row, places.block)
    }
    Column(
        modifier.fillMaxWidth().onGloballyPositioned { places.block = it }.testTag(SmallTags.BLOCK),
        // separate statements stand apart by more than the lines inside one: at the large sizes the line spacing alone is as wide as 4 dp plus a line, so the gap grows
        // with the text (half a line of the body text; not a fixed 8 or 12 dp, retro 081)
        verticalArrangement = Arrangement.spacedBy(
            Gc.spacing.s4 + if (Gc.a11y.accessibilitySize) with(LocalDensity.current) { ET.text.lineHeight.toDp() / 2 } else 0.dp,
        ),
    ) {
        Hairline(Modifier.padding(bottom = Gc.spacing.s8).testTag(SmallTags.RULE))
        // what a verb is about, in its spoken name: the row (title and time) or the line
        val about: String
        when (plan) {
            is SmallPlan.Offer -> {
                val title = w[BatterySmall.key(plan.part, plan.number, "title")]
                val time = w[BatterySmall.key(plan.part, plan.number, "time")]
                about = "$title, $time"
                Text(w["battery.small.lead"], style = ET.small, color = c.ink2, modifier = Modifier.testTag(SmallTags.LEAD))
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp).onGloballyPositioned { places.row = it }.clickFocus(focus.row)
                        .gcClickable(role = Role.Button) { if (!plan.busy) { if (!plan.open) wantOpen = true; store.smallRow() } }
                        .padding(vertical = Gc.spacing.s8).testTag(SmallTags.ROW)
                        .spokenOnce(about) {
                            stateDescription = lang.redesign[if (plan.open) "disclosure.expanded" else "disclosure.collapsed"]
                            if (plan.busy) disabled()
                        },
                    verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s8),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(title, style = ET.textStrong, color = c.ink)
                        Text(time, style = ET.small, color = c.ink2)
                    }
                    // the mark stands beside the FIRST line of the title, not the middle of three (retro 074)
                    Box(Modifier.height(with(LocalDensity.current) { ET.textStrong.lineHeight.toDp() }), contentAlignment = Alignment.Center) {
                        EnergyPathIcon(if (plan.open) "M6 14.5l6-6 6 6" else "M6 9.5l6 6 6-6", c.ink2, gcIconSize(20.dp))
                    }
                }
                if (plan.open) {
                    Text(w[BatterySmall.key(plan.part, plan.number, "text")], style = ET.text, color = c.ink, modifier = Modifier.testTag(SmallTags.BODY))
                    // 8 dp above at the normal sizes (the block's 4 and this 4), so that it does not read as part of the exercise; at the large sizes the half line is enough
                    Text(w["battery.small.free"], style = ET.small, color = c.ink2, modifier = Modifier.padding(top = if (Gc.a11y.accessibilitySize) 0.dp else Gc.spacing.s4).testTag(SmallTags.FREE))
                    Verbs {
                        SmallVerb(w["battery.small.other"], about, plan.busy, true, focus.other, SmallTags.OTHER) {
                            store.smallOther()
                            // focus goes to the row, which scrolls into view only when it is not (the next title may be longer); first the scroll at once, because
                            // a request for focus on a row off screen would scroll with motion
                            scope.launch {
                                withFrameNanos { }
                                withFrameNanos { }
                                if (quiet()) return@launch
                                page?.bringIn(places.row, places.row)
                                focus.row.request()
                            }
                        }
                    }
                } else if (plan.showNotNow) {
                    Verbs {
                        SmallVerb(w["battery.small.notNow"], about, plan.busy, true, focus.notNow, SmallTags.NOT_NOW) { wantFail = true; store.smallVerb(SmallAct.NOT_NOW) }
                    }
                }
            }
            is SmallPlan.Line -> {
                val line = w[if (plan.state == ExerciseState.NOT_NOW) "battery.small.aside" else "battery.small.off"]
                about = line
                // the line is a stop of its own (focus goes to it after the answer) and says its sentence as it is
                Text(line, style = ET.text, color = c.ink, modifier = Modifier.focusRequester(focus.line).focusable().testTag(SmallTags.LINE))
                Verbs {
                    SmallVerb(w["battery.small.undo"], about, plan.busy, true, focus.undo, SmallTags.UNDO) { wantFail = true; store.smallVerb(SmallAct.UNDO) }
                    // side by side the verbs keep their own padding; stacked, each stands flush at the content edge (as the reminder's)
                    if (plan.state == ExerciseState.NOT_NOW) SmallVerb(w["battery.small.never"], about, plan.busy, Gc.a11y.accessibilitySize, focus.never, SmallTags.NEVER) { wantFail = true; store.smallVerb(SmallAct.NEVER) }
                }
            }
        }
        plan.failed?.let { a ->
            val words = lang.energy
            // as the reminder's: a rule before the failure, under the verbs; "Opnieuw" sends the same verb again and focus goes to its verb
            Column(
                Modifier.fillMaxWidth().onGloballyPositioned { places.fail = it }.semantics { liveRegion = LiveRegionMode.Assertive }.testTag(SmallTags.FAIL),
                verticalArrangement = Arrangement.spacedBy(Gc.spacing.s4),
            ) {
                RuledText(words["energy.saveFailed"], Modifier.fillMaxWidth(), strong = true)
                // the failure is only drawn while no verb is on its way (a verb replaces it), so "Opnieuw" is never busy
                GcButton(words["energy.retry"], { wantFail = true; store.smallVerb(a, again = true) }, Modifier.heightIn(min = 56.dp).testTag(SmallTags.RETRY), smallLine = true)
            }
        }
        Hairline(Modifier.padding(top = Gc.spacing.s4).testTag(SmallTags.RULE_END))
    }
}

/** The placed parts of the block, for the scroll: the block, the row, and the failure when there is one. */
private class SmallPlaces {
    var block: LayoutCoordinates? = null
    var row: LayoutCoordinates? = null
    var fail: LayoutCoordinates? = null
}

/**
 * The scroll of the day page, for the block (ADR 0035 12.12 "Scrolling"): without motion (`ScrollState.scrollBy`, as the line of a question), just far enough that the end of the block
 * stands above the tab bar ([clearancePx] of the page's bottom), never so far that the top of the part that was asked for leaves the screen.
 */
internal class PageScroll(val state: ScrollState, val viewport: () -> LayoutCoordinates?, val clearancePx: () -> Float) {
    /** Brings [top]'s top and [bottom]'s bottom into the viewport (without the tab bar), as far as both fit; a part that is not placed or not attached changes nothing. */
    suspend fun bringIn(top: LayoutCoordinates?, bottom: LayoutCoordinates?) {
        val v = viewport() ?: return
        if (!v.isAttached || top == null || !top.isAttached || bottom == null || !bottom.isAttached) return
        // clipBounds = false: a part below the window is cut to nothing by the default, and nothing would scroll
        val t = v.localBoundingBoxOf(top, clipBounds = false)
        val b = v.localBoundingBoxOf(bottom, clipBounds = false)
        val d = EnergyListPlan.scrollBy(t.top, b.bottom, 0f, v.size.height - clearancePx())
        if (d != 0f) state.scrollBy(d)
    }
}

/** The verbs of the block side by side; at an accessibility size under each other (a long label would clip). */
@Composable
private fun Verbs(content: @Composable () -> Unit) {
    if (Gc.a11y.accessibilitySize) Column(verticalArrangement = Arrangement.spacedBy(Gc.spacing.s4)) { content() }
    else Row(horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s8), verticalAlignment = Alignment.CenterVertically) { content() }
}

/** One verb: a text button of 56, announced as disabled while a said one is on its way (still focusable, taps ignored), its spoken name says what it is about. */
@Composable
private fun SmallVerb(label: String, about: String, busy: Boolean, flush: Boolean, focus: ClickFocus, tag: String, onTap: () -> Unit) {
    GcButton(
        label, { if (!busy) onTap() },
        Modifier.heightIn(min = 56.dp).widthIn(min = 56.dp).clickFocus(focus).testTag(tag).semantics { if (busy) disabled() },
        flush = flush, smallLine = true, spoken = "$label, $about",
    )
}
