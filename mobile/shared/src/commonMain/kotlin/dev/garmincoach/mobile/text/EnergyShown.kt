package dev.garmincoach.mobile.text

import dev.garmincoach.mobile.api.CardStrength
import dev.garmincoach.mobile.api.EnergyDay
import dev.garmincoach.mobile.api.EnergyItem
import dev.garmincoach.mobile.api.EnergyItemEffect
import dev.garmincoach.mobile.api.EnergyMetric
import dev.garmincoach.mobile.api.EnergyOutlook
import dev.garmincoach.mobile.api.EnergyPatternCard
import dev.garmincoach.mobile.api.EnergyPatterns
import dev.garmincoach.mobile.api.EnergyProgress
import dev.garmincoach.mobile.api.ItemKind
import dev.garmincoach.mobile.api.OutlookState
import dev.garmincoach.mobile.api.Valence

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

    /**
     * D17: the outlook line is for today only; while the usual band is still learning that counter is the only one, so an outlook that is
     * not READY (its own LEARNING or WAITING line) stays away.
     */
    fun outlookShown(day: EnergyDay, yesterday: Boolean): EnergyOutlook? {
        val usual = day.usual
        val outlook = day.outlook ?: return null
        val usualLearning = usual != null && !usual.valid
        val quiet = outlook.state != OutlookState.READY
        return if (!yesterday && !(usualLearning && quiet)) outlook else null
    }
}
