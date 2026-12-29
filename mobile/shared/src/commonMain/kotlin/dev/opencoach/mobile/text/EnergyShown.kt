package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.CardStrength
import dev.opencoach.mobile.api.EnergyDay
import dev.opencoach.mobile.api.EnergyItem
import dev.opencoach.mobile.api.EnergyItemEffect
import dev.opencoach.mobile.api.EnergyLookback
import dev.opencoach.mobile.api.EnergyMetric
import dev.opencoach.mobile.api.EnergyOutlook
import dev.opencoach.mobile.api.EnergyPatternCard
import dev.opencoach.mobile.api.EnergyPatterns
import dev.opencoach.mobile.api.EnergyProgress
import dev.opencoach.mobile.api.ItemKind
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.energy
import dev.opencoach.mobile.api.EnergyState
import dev.opencoach.mobile.api.LookAhead
import dev.opencoach.mobile.api.OutlookState
import dev.opencoach.mobile.api.Valence

/** At most this many progress lines (ADR 0034 section 9: the server sends at most 5; the page never shows more). */
const val PROGRESS_CAP = 5

/** What the Energie screens decide to show (pure, so a test can prove each rule; the Composables only draw the answer). */
object EnergyShown {
    /** An own item with no name is not drawn (an archived one carries its name; an unnamed one is a server fault). */
    fun named(i: EnergyItem): Boolean = i.kind != ItemKind.OWN || !i.name.isNullOrBlank()

    /** CLEAR cards only (ADR 0034 D15): a card of any other strength has no WORSE/BETTER sentence and is not drawn. */
    fun visibleCards(p: EnergyPatterns): List<EnergyPatternCard> =
        p.cards.filter { it.strength == CardStrength.CLEAR && it.status == "OK" && it.headline.metric != EnergyMetric.UNKNOWN && it.headline.valence != Valence.UNKNOWN && named(it.item) }

    fun visibleEffects(p: EnergyPatterns): List<EnergyItemEffect> = p.momentEffects.filter { named(it.item) }

    /** Progress toward a pattern: from one day, at most [PROGRESS_CAP]. */
    fun progressRows(p: EnergyPatterns): List<EnergyProgress> = p.progress.filter { it.sampleSize >= 1 && named(it.item) }.take(PROGRESS_CAP)

    /** The old server's weeks (ADR 0034 19.5 fallback). */
    const val OLD_LOOKBACK_WEEKS = 8

    /** The "since" sentence's numbers: the server's `lookback`, else (absent or malformed) 8 weeks with the old `loggingDays`. */
    fun lookback(p: EnergyPatterns): EnergyLookback = p.lookback?.takeIf { it.weeks >= 1 && it.loggingDays >= 0 } ?: EnergyLookback(OLD_LOOKBACK_WEEKS, p.loggingDays)

    /** The row labels of the items with no clear difference yet, in the server's order; an unnamed own item and an unknown kind are left out. */
    fun unclearLabels(lang: Lang, p: EnergyPatterns): List<String> =
        p.unclear.map { it.item }.filter { named(it) && it.kind != ItemKind.UNKNOWN }.map { EnergyChart.itemNames(lang, it).label }.filter { it.isNotBlank() }

    /** The one line of the "no clear difference yet" section: the labels joined by ", "; null = no section. */
    fun unclearText(lang: Lang, p: EnergyPatterns): String? = unclearLabels(lang, p).takeIf { it.isNotEmpty() }?.joinToString(", ")

    /** Where "how a link appears" stands: once, under the last of the two sections drawn (unclear, progress); NONE when neither is drawn. */
    enum class HowUnder { NONE, UNCLEAR, PROGRESS }

    fun howUnder(lang: Lang, p: EnergyPatterns): HowUnder = when {
        progressRows(p).isNotEmpty() -> HowUnder.PROGRESS
        unclearText(lang, p) != null -> HowUnder.UNCLEAR
        else -> HowUnder.NONE
    }

    /**
     * D17: the outlook line is for today only; while the usual band is still learning that counter is the only one, so an outlook that is
     * not READY (its own LEARNING or WAITING line) stays away.
     */
    fun outlookShown(day: EnergyDay, yesterday: Boolean): EnergyOutlook? {
        val usual = day.usual
        val outlook = day.outlook ?: return null
        val usualLearning = usual != null && !usual.valid
        val quiet = outlook.state != OutlookState.READY
        // ADR 0034 section 22.5: while the look-ahead sentence is there a LEARNING or WAITING row stays away (READY stays)
        val ahead = lookAhead(day, yesterday) != null
        return if (!yesterday && !(usualLearning && quiet) && !(ahead && quiet)) outlook else null
    }

    /**
     * ADR 0034 section 22.5: the day's look-ahead when its sentence is drawn: today only, state OK with a reading that is not stale; else null
     * (Gisteren, a stale reading, another state, a server without the field or with nothing to say).
     */
    fun lookAhead(day: EnergyDay, yesterday: Boolean): LookAhead? {
        if (yesterday || day.state != EnergyState.OK) return null
        val now = day.now ?: return null
        return if (now.stale || now.level <= day.threshold) null else day.lookAhead // at or under the limit "energy.belowLimit" stands there, never both
    }

    /** True while the look-ahead sentence stands on the page (the sheet behind "Vanochtend" and "Wat is dit?" follow it). */
    fun lookAheadShown(day: EnergyDay, yesterday: Boolean): Boolean = lookAhead(day, yesterday) != null

    private val NBSP: Char = Char(0xA0)

    /**
     * The look-ahead sentence of [lookAhead] in words, or null. [glue] = drawn: "rond 16:30" and "binnen een uur" hold together with U+00A0
     * (never in the dictionary); false = what VoiceOver gets, plain spaces.
     */
    fun lookAheadText(lang: Lang, day: EnergyDay, yesterday: Boolean, glue: Boolean): String? {
        val ahead = lookAhead(day, yesterday) ?: return null
        val at = ahead.at
        val words = lang.energy
        val plain = if (at == null) words["energy.ahead.soon"] else words.fill("energy.ahead.at", "time" to at)
        if (!glue) return plain
        val phrase = when {
            at != null -> (if (lang == Lang.NL) "rond " else "around ") + at
            lang == Lang.NL -> "binnen een uur"
            else -> "within an hour"
        }
        return plain.replace(phrase, phrase.replace(' ', NBSP))
    }
}
