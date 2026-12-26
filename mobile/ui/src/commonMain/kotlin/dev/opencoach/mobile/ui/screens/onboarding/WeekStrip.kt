package dev.opencoach.mobile.ui.screens.onboarding

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.ConnectionState
import dev.opencoach.mobile.i18n.forms
import dev.opencoach.mobile.i18n.onboarding
import dev.opencoach.mobile.i18n.settingsWords
import dev.opencoach.mobile.state.SyncAnswer
import dev.opencoach.mobile.text.SettingsText
import dev.opencoach.mobile.text.Strip
import dev.opencoach.mobile.text.StripKind
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.theme.Gc

/** Test tags of the first-sync strip. */
object StripTags {
    const val STRIP = "week-strip"
    const val TICKS = "week-strip-ticks"
    const val RETRY = "week-strip-retry"
    const val NOTE = "week-strip-note"
    const val CONNECT = "week-strip-connect"
}

/**
 * The first-sync strip (ADR 0033 section 4, design D94, E62): ticks = ceil(daysPlanned / 7), 2 pt gaps, 12 pt high, 1 pt radius, filled from
 * the right in ink2, the rest in the band colour; under them the line (600, ink) and the sub line (ink2). The strip is ONE element for
 * assistive tech: it reads "line, sub"; only at `strip.sub.known` and `strip.done` it is a polite live region, and then it holds the state
 * sentence alone (never the day count), so a growing count does not announce again. `strip.failed` has `strip.retry` (`POST /api/sync`).
 */
@Composable
fun WeekStrip(
    strip: Strip,
    modifier: Modifier = Modifier,
    retrying: Boolean = false,
    note: SyncAnswer? = null,
    onRetry: (() -> Unit)? = null,
    onConnect: (() -> Unit)? = null,
    /** E62 / V4: the key's state; a rejected or expired key is the reason a sync failed, and its action is `strip.connect`, not a retry. */
    keyState: ConnectionState? = null,
) {
    val lang = LocalLang.current
    val c = Gc.colors
    val keyFailed = strip.kind == StripKind.FAILED && (keyState == ConnectionState.INVALID || keyState == ConnectionState.EXPIRED)
    // `strip.failed` never shows `lastRun.error`: the key's own words, or the existing sync failure words (E62).
    val failedSub = when {
        strip.kind != StripKind.FAILED -> null
        keyFailed -> lang.forms[if (keyState == ConnectionState.INVALID) "garmin.invalidKey" else "garmin.expiredKey"]
        else -> lang.settingsWords.syncFailed
    }
    val sub = strip.sub ?: failedSub
    val spoken = if (strip.announce) listOfNotNull(strip.sub.takeIf { strip.kind == StripKind.PROGRESS } ?: strip.line, strip.sub.takeIf { strip.kind == StripKind.DONE }).joinToString(". ")
    else listOfNotNull(strip.line, sub).joinToString(". ")
    Column(modifier.fillMaxWidth().testTag(StripTags.STRIP)) {
        Column(
            Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
                contentDescription = spoken
                if (strip.announce) liveRegion = LiveRegionMode.Polite
            },
        ) {
            if (strip.ticks > 0) {
                Canvas(Modifier.fillMaxWidth().height(12.dp).testTag(StripTags.TICKS).clearAndSetSemantics { }) {
                    val gap = 2.dp.toPx()
                    val n = strip.ticks
                    val w = (size.width - gap * (n - 1)) / n
                    for (i in 0 until n) {
                        val filled = i >= n - strip.filled
                        drawRoundRect(if (filled) c.ink2 else c.surface2, Offset(i * (w + gap), 0f), Size(w, size.height), CornerRadius(1.dp.toPx()))
                    }
                }
            }
            Text(
                strip.line, style = Gc.type.subhead.copy(fontWeight = FontWeight(600)), color = c.ink,
                modifier = Modifier.padding(top = if (strip.ticks > 0) Gc.spacing.s8 else 0.dp).clearAndSetSemantics { },
            )
            sub?.let { Text(it, style = Gc.type.subheadRegular, color = c.ink2, modifier = Modifier.clearAndSetSemantics { }) }
        }
        if (keyFailed && onConnect != null) {
            GcButton(lang.onboarding["strip.connect"], onConnect, Modifier.testTag(StripTags.CONNECT), kind = ActionKind.Plain)
        } else if ((strip.kind == StripKind.FAILED || strip.kind == StripKind.WAITING) && onRetry != null) {
            GcButton(lang.onboarding["strip.retry"], onRetry, Modifier.testTag(StripTags.RETRY), kind = ActionKind.Plain, busy = retrying)
            note?.let {
                Text(
                    SettingsText.syncResult(it.result, it.error, lang), style = Gc.type.subhead, color = c.ink,
                    modifier = Modifier.testTag(StripTags.NOTE).semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
        if (strip.kind == StripKind.NO_KEY && onConnect != null) {
            GcButton(lang.onboarding["strip.connect"], onConnect, Modifier.testTag(StripTags.CONNECT), kind = ActionKind.Plain)
        }
    }
}
