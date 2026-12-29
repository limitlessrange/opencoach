package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.FoodDay
import dev.opencoach.mobile.api.IntakeSource
import dev.opencoach.mobile.api.SleepStress
import dev.opencoach.mobile.api.WeightResponse
import dev.opencoach.mobile.format.dateTimeParts
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.hm
import dev.opencoach.mobile.i18n.plan
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

// V5-2 decisions of the app (docs/design/v5/system.md §13-§15; ADR 0024 §4.5 "Amendment V5-2"), as pure functions so a test pins each
// one and the screens only draw them (retro 026: a decision in a Composable has no content test).

/**
 * The blocks of Vandaag below the date line, by job (§13.1). [CHECKIN] is the Even checken card and, unless the order has a [NEXT], the
 * next-step card under it; [NEXT] (the next-step card alone) is in the order only at large text, where the card has left for the hero.
 */
enum class TodayBlock { HERO, TILES, PLAN, CHECKIN, NEXT, MESSAGE, NOTE, WHY, BODY, DOORS }

/** The width tiers of Vandaag (§14), by the CONTENT column, not the window. */
enum class TodayTier { PHONE, COLUMN, WIDE }

/** Vandaag's order and layout (V5-2 §13.1, §13.3, §14). */
object TodayLayout {
    /** A content column from this width (dp) on is two columns (iPad landscape; web >= 1176). */
    const val WIDE_FROM = 860f

    /** From this content width (dp) a single column uses the wide hero type and is capped at [COLUMN_MAX] (iPad portrait 754). */
    const val COLUMN_FROM = 600f
    const val COLUMN_MAX = 720f

    fun tier(contentDp: Float): TodayTier = when {
        contentDp >= WIDE_FROM -> TodayTier.WIDE
        contentDp >= COLUMN_FROM -> TodayTier.COLUMN
        else -> TodayTier.PHONE
    }

    /**
     * One column (phone and the capped column), top to bottom, below the date line: the hero first for everyone; with a LOSE/GAIN goal
     * ([goalOrder]) the tiles sit directly under it, otherwise after the plan; Even checken, the note, the why card, Je lijf, the doors.
     * A call from the check-in alone ([checkinFirst], D92) has the check-in right under the hero, before the tiles and the plan.
     * At large text ([large], BL-210: an accessibility size or "Grote letters en veel contrast") the check-in CARD stands right under the hero
     * too, in every state of it; its own flag, because [checkinFirst] also keeps the next-step card with the check-in: that card stays after
     * the tiles and the plan ([TodayBlock.NEXT]). Without a Garmin ([checkinFirst]) the order is that one already and [large] changes nothing.
     */
    fun column(goalOrder: Boolean, checkinFirst: Boolean, large: Boolean = false, message: Boolean = false): List<TodayBlock> = buildList {
        val moved = large && !checkinFirst
        add(TodayBlock.HERO)
        if (checkinFirst || moved) add(TodayBlock.CHECKIN)
        // ADR 0051 H22 and look (c): Sunday's message directly under the verdict, before "Gepland"; with the check-in first (or at large text): verdict, check-in, message, rest.
        if (message) add(TodayBlock.MESSAGE)
        if (goalOrder) add(TodayBlock.TILES)
        add(TodayBlock.PLAN)
        if (!goalOrder) add(TodayBlock.TILES)
        if (moved) add(TodayBlock.NEXT)
        if (!checkinFirst && !moved) add(TodayBlock.CHECKIN)
        add(TodayBlock.NOTE)
        add(TodayBlock.WHY)
        add(TodayBlock.BODY)
        add(TodayBlock.DOORS)
    }

    /**
     * Two columns (§14): left hero, why, plan, Even checken (check-in first right after the hero); right note, tiles, Je lijf, doors. At
     * large text ([large]) left is hero, Even checken, why, plan, the next-step card; the right column does not change.
     */
    fun wide(checkinFirst: Boolean, large: Boolean = false, message: Boolean = false): Pair<List<TodayBlock>, List<TodayBlock>> {
        val left = when {
            checkinFirst -> listOf(TodayBlock.HERO, TodayBlock.CHECKIN, TodayBlock.WHY, TodayBlock.PLAN)
            large -> listOf(TodayBlock.HERO, TodayBlock.CHECKIN, TodayBlock.WHY, TodayBlock.PLAN, TodayBlock.NEXT)
            else -> listOf(TodayBlock.HERO, TodayBlock.WHY, TodayBlock.PLAN, TodayBlock.CHECKIN)
        }
        // Sunday's message takes the coach note's place, the top of the right column; the left column does not move (look (c)).
        return left to (if (message) listOf(TodayBlock.MESSAGE) else emptyList()) + listOf(TodayBlock.NOTE, TodayBlock.TILES, TodayBlock.BODY, TodayBlock.DOORS)
    }

    /** The spoken order is the visual one; on wide the whole left column is read before the right (§13.3 lead ruling). */
    fun spoken(tier: TodayTier, goalOrder: Boolean, checkinFirst: Boolean, large: Boolean = false, message: Boolean = false): List<TodayBlock> =
        if (tier == TodayTier.WIDE) wide(checkinFirst, large, message).let { it.first + it.second } else column(goalOrder, checkinFirst, large, message)

    /** Whether the check-in card draws the next-step card under itself: always, except where the order has the card of its own ([TodayBlock.NEXT]). */
    fun nextInCheckin(order: List<TodayBlock>): Boolean = TodayBlock.NEXT !in order

    /** Je lijf (§13.1 row 8): the card of the open spots exists only when there is one; without it no card and no gap ("Er doet iets pijn" is in the check-in card). */
    fun bodyShown(h: HealingLineModel): Boolean = h.lines.isNotEmpty()
}

/** The Eten | Gewicht tiles' numeral size (§7 item 4, §15): stepped down by 8 % while it wraps, never below 70 %; a pair uses ONE size. */
object TileScale {
    const val STEP = 0.08f
    const val FLOOR = 0.7f

    /** The ⬣ / ▼ shape next to a tile's label is 0.7 of the label's font size (a fixed 10 stayed small beside a 40 pt label at AX5). */
    const val MARK_RATIO = 0.7f
    fun markSize(labelSize: Float): Float = MARK_RATIO * labelSize

    /**
     * The ink2 sub-lines under a tile's value never grow past 0.7 of the value's size, so the hierarchy holds at AX5 where tiles stand side by side. Where the tiles
     * [stacked] stand under each other (an accessibility size) the line is the `footnote` itself, 44 (design ruling 4, C18): the value is at 100 % there.
     */
    const val LINE_RATIO = 0.7f
    fun lineSize(lineSize: Float, valueSize: Float, stacked: Boolean = false): Float = if (stacked) lineSize else min(lineSize, LINE_RATIO * valueSize)

    fun stepDown(scale: Float): Float = max(FLOOR, round((scale - STEP) * 100f) / 100f)

    /** What a tile draws: its own fit, or the smaller of its own and its neighbour's (side by side both use the smaller scale). */
    fun displayed(own: Float, other: Float?): Float = max(FLOOR, min(own, other ?: 1f))

    /** The tile's own scale after a layout: one more step down from what is drawn while the value wraps, never below the floor. */
    fun next(displayed: Float, wraps: Boolean): Float = if (wraps && displayed > FLOOR) stepDown(displayed) else displayed

    /**
     * The tile's OWN scale after a layout: it only ever steps down, and only when its own value wraps. A value that fits at the shared scale
     * says nothing about the own one (the neighbour may be the one drawing smaller), so it never adopts the displayed scale: the pair can
     * return to 100 % once the value that forced the step has shortened. Bounded by [FLOOR], so it cannot loop.
     */
    fun ownAfter(own: Float, displayed: Float, wraps: Boolean): Float = if (wraps) min(own, next(displayed, true)) else own
}

/** The coach note's eyebrow (§15.6): "Van je coach · 06:40" in the person's local time; the title alone without a time. */
object NoteEyebrow {
    fun text(title: String, writtenAt: String?): String = dateTimeParts(writtenAt)?.second?.let { "$title · $it" } ?: title
}

/** The coach-off state of the Coach tab (§15.6, ADR 0021 chat.off.*): the state line, the lead and the plain rows. */
object CoachOffText {
    /** The rows after the lead: the note and the answers always, "stelt hij je week voor" only with Weekplan on (ADR 0033 E50). */
    fun rows(weekOn: Boolean, lang: Lang): List<String> {
        val w = lang.plan
        return listOf(w["chat.off.note"], w["chat.off.answers"]) + if (weekOn) listOf(w["chat.off.week"]) else emptyList()
    }
}

/** The second card of the Slaap page (§15.1): which of the three rows have something to show. */
enum class SleepRow { SLEEP, SCORE, STRESS }

object SleepRows {
    /** Slaap always (it says "nog niet binnen" itself); Slaapscore with a score; Stress tot nu toe with an average so far. */
    fun shown(s: SleepStress): List<SleepRow> = buildList {
        add(SleepRow.SLEEP)
        if (s.night?.score != null) add(SleepRow.SCORE)
        if (s.stress?.avgSoFar != null) add(SleepRow.STRESS)
    }

    /** One duration format on the Slaap page, the headline's "6 u 21" (never "6:21 u"); "—" without a night. */
    fun duration(minutes: Int?, lang: Lang): String = minutes?.let(lang::hm) ?: "—"
}

/**
 * Segment sizes of the own segmented control (§15.2): each segment is as wide as its one-line label plus its padding, the spare width is
 * shared equally, and when the labels do not fit one row they wrap to the next row (never a break inside a word, never an ellipsis).
 */
object SegmentLayout {
    /** The rows (indices) in order: a row takes labels while they fit [room] with [gap] between them; a label wider than the room is alone. */
    fun rows(widths: List<Float>, room: Float, gap: Float): List<List<Int>> {
        val rows = mutableListOf<MutableList<Int>>()
        var used = 0f
        widths.forEachIndexed { i, w ->
            val need = if (rows.isEmpty() || rows.last().isEmpty()) w else used + gap + w
            if (rows.isEmpty() || need > room) {
                rows += mutableListOf(i)
                used = w
            } else {
                rows.last() += i
                used = need
            }
        }
        return rows
    }

    /** A hugging control's width: its labels' widths and the track inset on both sides, never above the [room] it has. */
    fun hugWidth(widths: List<Float>, inset: Float, room: Float): Float = min(room, widths.sum() + 2 * inset)

    /** The layout weights of one row: each label's width plus an equal share of the spare room (the row's widths then add up to [room]). */
    fun weights(widths: List<Float>, room: Float, gap: Float): List<Float> {
        if (widths.isEmpty()) return emptyList()
        val spare = max(0f, room - widths.sum() - gap * (widths.size - 1))
        return widths.map { it + spare / widths.size }
    }
}

/**
 * The empty Eten and Gewicht pages (§15.6, web `DomainBand` / `EmptyFrame`): when the page is "empty" (a header band with the lede, an empty
 * frame in the chart's place), where the eyebrow goes, and where the page's ONE Primary sits.
 */
object EmptyPages {
    /** Eten: nothing logged, no intake source and no day target = no data yet (web `FoodView`). */
    fun foodEmpty(day: FoodDay): Boolean = day.intakeSource == IntakeSource.NONE && day.target == null && day.entries.isEmpty()

    /** Gewicht: no weigh-in at all. */
    fun weightEmpty(r: WeightResponse): Boolean = r.latestKg == null

    /** The band's eyebrow (the domain's shape and word) only where the page has no title of its own. */
    fun eyebrow(pageHasTitle: Boolean): Boolean = !pageHasTitle

    /** Gewicht with entry possible: the form's save is the one Primary, so the band holds a text link that focuses the weight field. */
    fun weightLink(canEnter: Boolean): Boolean = canEnter

    /** Eten: the band holds the add Primary (it hugs its label); on a docked (wide) page the add panel does, so the band has none. */
    fun foodPrimaryInBand(docked: Boolean): Boolean = !docked
}

/**
 * The Presteren load chart's one x scale (§15.6): the 7-day-sum line, the per-day bars and the now mark (the line's end dot and the last
 * bar's cap) all take day i's x from [x] over the same plot width, and the first and last bar sit inside the plot edges.
 */
object LoadChartScale {
    /** The right gutter (dp) of the plot, where the line's end value is written. */
    const val GUTTER = 46f

    /** The day whose bar carries the ink now cap (§15.6): always the last day, as the Today mini does, even when its bar is still empty. */
    fun nowCapDay(days: Int): Int? = if (days > 0) days - 1 else null

    /** A bar's width (dp): at most 8, at least 1.5, half a day's slot. */
    fun barWidth(plot: Float, days: Int): Float = max(1.5f, min(8f, plot / max(1, days) / 2f))

    /** The inset of day 0 and the last day from the plot edges: half a bar and 4. */
    fun inset(plot: Float, days: Int): Float = 4f + barWidth(plot, days) / 2f

    /** Day [i] of [days] in a plot of width [plot]: the same x for the line, the bars and the now mark. */
    fun x(i: Int, days: Int, plot: Float): Float {
        val pad = inset(plot, days)
        return pad + i * (plot - 2 * pad) / max(1, days - 1)
    }
}
