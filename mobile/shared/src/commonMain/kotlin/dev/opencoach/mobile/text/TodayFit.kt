package dev.opencoach.mobile.text

/**
 * The fold ladder of Vandaag (v5 system.md §13.4), as pure rules; Compose only draws what these say. Steps are cumulative:
 *
 * | step | what gives way |
 * |---|---|
 * | 0 | nothing |
 * | 1 | three trims: eyebrow row 36 visual (hit area kept), hero to row-3 gap 4, Gepland header row 32 visual |
 * | 2 | readout charts go, gaps 8 |
 * | 3 | the reason line leaves the hero; the why card draws it |
 * | 4 | the deck sentence moves under the check-in card |
 * | 5 | compact |
 *
 * The charts go first: the hero answers the page's question (may I train hard, and why), a chart is one tap away. A short screen starts at [SHORT_START] ([start]). Only up within a visit, only at the top of the page, never at an accessibility
 * text size (not even the start; the caller checks the first two), and two columns keep the reason line in the hero.
 */
object TodayFit {
    const val SHORT_START = 4
    const val LAST = 5

    fun trimmed(level: Int): Boolean = level >= 1
    fun charts(level: Int): Boolean = level < 2
    fun reasonLeavesHero(level: Int): Boolean = level >= 3
    fun deckInHero(level: Int): Boolean = level < 4
    fun compact(level: Int): Boolean = level >= LAST

    /** Gap in dp between the blocks under the hero. */
    fun gap(level: Int): Int = if (compact(level)) 4 else if (!charts(level)) 8 else 12

    /** Gap in dp between the hero and the next block; the trim of step 1 takes it to 4. */
    fun heroGap(level: Int): Int = if (trimmed(level)) 4 else 12

    /**
     * The hero keeps its reason line until step 3; a verdict without a line has nothing to keep. Two columns ([wide], §14) keep it always:
     * there the fold is not measured and the line stays in the hero, also when the window is low.
     */
    fun heroKeepsReason(v: VerdictModel, level: Int, wide: Boolean = false): Boolean = v.heroReason != null && (wide || !reasonLeavesHero(level))

    /** The step a visit starts at: a short screen starts at [SHORT_START], but never at an accessibility text size (the line wraps and stays there). */
    fun start(short: Boolean, accessibilitySize: Boolean): Int = if (short && !accessibilitySize) SHORT_START else 0
}
