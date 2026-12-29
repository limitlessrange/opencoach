package dev.opencoach.mobile.ui.screens.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import dev.opencoach.mobile.api.PlanningView
import dev.opencoach.mobile.i18n.forms
import dev.opencoach.mobile.i18n.onboarding
import dev.opencoach.mobile.i18n.planning
import dev.opencoach.mobile.state.FunctionsStore
import dev.opencoach.mobile.state.PlanningTapState
import dev.opencoach.mobile.text.PlanningRules
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.components.ClickFocus
import dev.opencoach.mobile.ui.components.FailedRetry
import dev.opencoach.mobile.ui.components.GcSegmented
import dev.opencoach.mobile.ui.components.Text
import dev.opencoach.mobile.ui.platform.Haptics
import dev.opencoach.mobile.ui.screens.strength.TextAction
import dev.opencoach.mobile.ui.theme.Gc

/**
 * ADR 0051 look (a): the question about help with planning in the setup, under the switches and before the weight question; built like
 * [DirectionTrack]. The answer is the functions store's (one owner: the card on Vandaag and the switch in Functies read the same tap). The line under
 * the answer stands in a reserved height (two lines, or the failed line), so "Verder" does not move after the choice at the usual sizes (at an accessibility
 * size only two lines are kept and it may move; no hidden control stands in the reserve at any size). "Mag later." until
 * answered; only a saved answer says what happens (section 8: only a server answer may say "staat aan").
 */
@Composable
internal fun PlanningTrack(functions: FunctionsStore, planning: PlanningView, modifier: Modifier = Modifier) {
    val lang = LocalLang.current
    val w = lang.planning
    val o = lang.onboarding
    val tap by functions.planningTap.collectAsState()
    val failed = tap?.state == PlanningTapState.FAILED
    LaunchedEffect(failed) { if (failed) Haptics.error() }
    val saving = tap?.takeIf { it.state == PlanningTapState.SAVING }
    val answer: Boolean? = saving?.on ?: planning.on.takeIf { planning.chosen }
    val line = PlanningRules.setupLine(planning.on.takeIf { planning.chosen }, lang) ?: o["fn.dir.later"]
    val options = listOf(w["planning.yes"], w["planning.no"])
    // "Opnieuw" removes itself from the screen: the focus goes to the chosen answer as the retry starts (the segment exists then; the frame waits for it).
    val track = remember { ClickFocus() }
    var retried by remember { mutableStateOf(false) }
    LaunchedEffect(retried, saving != null) {
        if (retried && saving != null) {
            // The flag goes down only after the request: it is a key of this effect, and changing it first would cancel the wait for the frame.
            withFrameNanos { }
            try { track.request() } catch (_: IllegalStateException) { }
            retried = false
        }
    }
    Column(modifier.testTag(OnboardingTags.PLANNING), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) {
        Text(w["planning.question"], style = Gc.type.subhead, color = Gc.colors.ink2, modifier = Modifier.semantics { heading() })
        GcSegmented(
            options, answer?.let { if (it) 0 else 1 },
            { i -> Haptics.selection(); functions.savePlanning(i == 0) }, Modifier.testTag(OnboardingTags.PLANNING_ANSWER),
            a11yLabel = w["planning.question"], compact = true, selectedFocus = track,
        )
        // At the usual sizes the height of the longest thing that can stand here is kept: two lines or the failed line (44), invisible texts only, no hidden
        // control. At an accessibility size only two lines are kept (the failed line is taller there and "Verder" may move: a third of the screen of air
        // was worse); while a tap is on its way one hidden two-line text holds them.
        val ax = Gc.a11y.accessibilitySize
        Box(if (ax) Modifier else Modifier.heightIn(min = Gc.spacing.target)) {
            if (!ax) {
                listOf(o["fn.dir.later"], w["planning.setup.yes"], w["planning.setup.no"]).forEach { s ->
                    Text(s, style = Gc.type.subheadRegular, minLines = 2, modifier = Modifier.alpha(0f).clearAndSetSemantics { })
                }
            } else if (saving != null) {
                Text("", style = Gc.type.subheadRegular, minLines = 2)
            }
            val shown = tap
            if (failed && shown != null) {
                if (shown.demo) {
                    Text(lang.forms["err.DEMO_READ_ONLY"], style = Gc.type.subhead, color = Gc.colors.ink, modifier = Modifier.testTag(OnboardingTags.PLANNING_FAILED).semantics { liveRegion = LiveRegionMode.Polite })
                } else {
                    FailedRetry(o["fn.saveFailed"], Modifier.testTag(OnboardingTags.PLANNING_FAILED), style = Gc.type.subhead) { flush ->
                        TextAction(o["fn.retry"], { retried = true; functions.retryPlanning() }, style = Gc.type.subhead, flush = flush, modifier = Modifier.testTag(OnboardingTags.PLANNING_RETRY))
                    }
                }
            } else if (saving == null) {
                // While a tap is on its way the old answer's line would stand beside the new choice: nothing stands, the height is reserved above.
                Text(
                    line, style = Gc.type.subheadRegular, color = Gc.colors.ink2, minLines = 2,
                    modifier = Modifier.testTag(OnboardingTags.PLANNING_LINE).semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
    }
}
