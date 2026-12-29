package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.BatteryPart
import dev.opencoach.mobile.api.EnergyMeasured
import dev.opencoach.mobile.api.EnergyMeasuredCard
import dev.opencoach.mobile.api.EnergyPatterns
import dev.opencoach.mobile.api.MeasuredDirection
import dev.opencoach.mobile.api.MeasuredValue
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.batteries
import dev.opencoach.mobile.i18n.energy

/** The squares of the count row: one per day up to the 30 the words name ("{n} van 30"). */
const val MEASURED_SQUARES = 30

/**
 * "Je horloge en wat jij invulde" (ADR 0034 section 21.8, issue #353): which state the part is in, which cards, the joined names, the sentences and what is
 * spoken. Pure, so a test proves each rule; the screen only draws [View].
 */
object MeasuredShown {
    enum class State { ZERO, COUNT, NO_LINK, LINKS }

    /** A card: the label, the sentence and the count line; a screen reader hears it as one stop. */
    data class Card(val label: String, val sentence: String, val count: String) {
        val spoken: String get() = "$label. $sentence $count"

        override fun toString(): String = "MeasuredShown.Card(redacted)"
    }

    /** The row "Dagen met antwoord en meting" with the count on the right; null in the other states. */
    data class CountRow(val label: String, val count: String, val filled: Int, val spoken: String) {
        override fun toString(): String = "MeasuredShown.CountRow(redacted)"
    }

    /**
     * Every line of the part, top to bottom in the order of the table: [intro], [zero], [countRow], [cards], [none], then [noneLong] and [excluded] (in that order: "that can take months" must not
     * stand right under the medicine line; with links there is no [noneLong]), then one of [wait] or [usual].
     * A line that is null is not drawn. The title is always there.
     */
    data class View(
        val state: State,
        val title: String,
        val intro: String? = null,
        val zero: String? = null,
        val countRow: CountRow? = null,
        val cards: List<Card> = emptyList(),
        val none: String? = null,
        val excluded: String? = null,
        val wait: String? = null,
        val noneLong: String? = null,
        val usual: String? = null,
    ) {
        override fun toString(): String = "MeasuredShown.View(redacted)"
    }

    /** The squares are filled for the first [days] of [MEASURED_SQUARES], never more. */
    fun filledSquares(days: Int): Int = days.coerceIn(0, MEASURED_SQUARES)

    /** `a`, `a en b`, `a, b en c` (EN "and", no comma before it). */
    fun joinNames(lang: Lang, names: List<String>): String = FunctionsText.joinList(names, lang)

    /** The state of [m] before any card is looked at: 0 days, 1 up to `neededDays` - 1, else the cards decide. */
    fun stateOf(m: EnergyMeasured, drawableCards: Int): State = when {
        m.days <= 0 -> State.ZERO
        m.days < m.neededDays -> State.COUNT
        drawableCards > 0 -> State.LINKS
        else -> State.NO_LINK
    }

    /** A card the app can draw: a known value, part and direction and group sizes that are no negative numbers. */
    fun drawable(c: EnergyMeasuredCard): Boolean =
        c.value != MeasuredValue.UNKNOWN && c.part != BatteryPart.UNKNOWN && c.direction != MeasuredDirection.UNKNOWN && c.lowDays >= 0 && c.highDays >= 0

    fun card(lang: Lang, c: EnergyMeasuredCard): Card? {
        if (!drawable(c)) return null
        val e = lang.energy
        val key = "energy.measured.${c.value.name}.${c.direction.name}"
        val part = "battery.name.${c.part.name}"
        if (!e.has(key) || !lang.batteries.has(part)) return null
        return Card(
            label = e["energy.measured.label.${c.value.name}"],
            sentence = e.fill(key, "part" to lang.batteries[part]),
            count = e.fill("energy.measured.count.${c.value.name}", "low" to c.lowDays.toString(), "high" to c.highDays.toString()),
        )
    }

    /** The names of `unclear` in the server's order; a value the app does not know is left out. */
    fun names(lang: Lang, m: EnergyMeasured): List<String> =
        m.unclear.filter { it != MeasuredValue.UNKNOWN }.map { lang.energy["energy.measured.name.${it.name}"] }

    /** Null = the part is not drawn at all (`measured` absent, null or broken). */
    fun view(lang: Lang, p: EnergyPatterns): View? {
        val m = p.measured ?: return null
        val e = lang.energy
        // two cards of one value: only the first is drawn (as the web does)
        val cards = m.cards.filter { drawable(it) }.distinctBy { it.value }.mapNotNull { card(lang, it) }
        val state = stateOf(m, cards.size)
        val title = e["energy.measured.title"]
        val noStress = MeasuredValue.STRESS in m.excluded
        val intro = e[if (noStress) "energy.measured.intro.noStress" else "energy.measured.intro"]
        val excluded = if (noStress) e["energy.measured.excluded"] else null
        val names = names(lang, m)
        val none = if (names.isEmpty()) null else e.fill("energy.measured.none", "names" to joinNames(lang, names))
        return when (state) {
            State.ZERO -> View(state, title, intro = intro, zero = e["energy.measured.zero"])
            State.COUNT -> View(
                state, title, intro = intro,
                countRow = CountRow(
                    label = e["energy.measured.days"],
                    count = e.fill("energy.measured.days.count", "n" to m.days.toString()),
                    filled = filledSquares(m.days),
                    spoken = e.fill("energy.measured.days.spoken", "n" to m.days.toString()),
                ),
                wait = e["energy.measured.wait"],
            )
            State.NO_LINK -> View(state, title, none = none, excluded = excluded, noneLong = e["energy.measured.none.long"])
            State.LINKS -> View(state, title, cards = cards, none = none, excluded = excluded, usual = e["energy.measured.usual"])
        }
    }
}
