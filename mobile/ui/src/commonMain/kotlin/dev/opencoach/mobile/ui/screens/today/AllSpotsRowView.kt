package dev.opencoach.mobile.ui.screens.today

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import dev.opencoach.mobile.ui.components.ClickFocus
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.BodyAnswer
import dev.opencoach.mobile.i18n.v3
import dev.opencoach.mobile.text.AllSpotsState
import dev.opencoach.mobile.text.CheckinLine
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.components.Text
import dev.opencoach.mobile.ui.components.GcSegmented
import dev.opencoach.mobile.ui.components.SegmentStyle
import dev.opencoach.mobile.ui.i18n.redesign
import dev.opencoach.mobile.ui.theme.Gc

/**
 * The all-spots row of the check-in card (v5 section 13.5 "All sore spots in one tap", BL-264): the title "Alle plekken sinds gisteren"
 * (17/680 `ink`, the card's left edge, no mark, kind, day or `›`), under it one line of 13 `ink2`, 8 lower the four answers in an OUTLINED
 * control, 48 high. The padding is 12 above and 14 below (the hairlines above and below are the card's). The row has no answer of its own:
 * [state] says what the spots show. The line has its one line of height from the start, and at an accessibility size the room of the
 * longest line it can show ([reserve]): nothing under it moves. One group "Alle plekken sinds gisteren", described by its line.
 */
@Composable
internal fun AllSpotsRowView(
    state: AllSpotsState,
    reserve: List<CheckinLine>,
    onTap: (BodyAnswer) -> Unit,
    firstAnswer: ClickFocus,
    modifier: Modifier = Modifier,
    /** Applied inside the row's own padding: its box is the title down to the answers, so the page moves the title (not the air above it) to the top. */
    placed: Modifier = Modifier,
) {
    val lang = LocalLang.current
    val c = Gc.colors
    val ax = Gc.a11y.accessibilitySize
    val title = lang.redesign["checkin.allSpots"]
    val words = checkinLineText(state.line, lang, "")
    // The same drawing as every line of the card (tick, words, live region): one composable.
    val line: @Composable (Modifier, CheckinLineText, Boolean) -> Unit = { m, w, shown -> CheckinLineView(m, w, shown, TodayTags.CHECK_ALL_LINE, c.ink2) }
    Column(modifier.fillMaxWidth().padding(top = 12.dp, bottom = 14.dp).then(placed).testTag(TodayTags.CHECK_ALL)) {
        // The group below names itself; the title is its picture, so a screen reader meets it once.
        Text(title, style = Gc.type.takeaway, color = c.ink, modifier = Modifier.clearAndSetSemantics { })
        // One line of room from the start; at an accessibility size the room of the longest line the row can show (a failed line may grow below it).
        Box(Modifier.fillMaxWidth()) {
            reserve.forEach { line(Modifier.alpha(0f).clearAndSetSemantics { }, checkinLineText(it, lang, ""), false) }
            line(Modifier, words, true)
        }
        GcSegmented(
            lang.v3.answerWords,
            state.selected?.let { SPOT_ORDER.indexOf(it) }?.takeIf { it >= 0 },
            { i -> onTap(SPOT_ORDER[i]) },
            modifier = Modifier.padding(top = 8.dp).testTag(TodayTags.CHECK_ALL_TRACK).focusGroup(),
            a11yLabel = title,
            style = SegmentStyle.Answer,
            compact = !ax,
            outlined = true,
            firstFocus = firstAnswer,
            groupDescription = words.text,
        )
    }
}
