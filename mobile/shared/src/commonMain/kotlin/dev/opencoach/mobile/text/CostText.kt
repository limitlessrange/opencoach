package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.CoachConnection
import dev.opencoach.mobile.api.CoachCost
import dev.opencoach.mobile.api.CostBasis
import dev.opencoach.mobile.api.CostState
import dev.opencoach.mobile.api.PriceSource
import dev.opencoach.mobile.format.formatDayMonthYear
import dev.opencoach.mobile.format.formatNumber
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.cost
import kotlin.math.roundToLong

/** The lines of the Kosten row and of the form's live estimate (ADR 0043 section 7). */
data class CostView(
    /** The headline: the amount, "free" or the unknown sentence. */
    val amount: String,
    /** The accessible name of the amount (a screen reader never reads the approximately sign); null = [amount] itself. */
    val spoken: String?,
    /** The lines under it, in order. */
    val notes: List<String>,
)

/** What the two price fields hold (ADR 0043 section 7). */
sealed interface PriceParse {
    /** Both empty = no user price (nulls); both valid = the numbers. */
    data class Ok(val input: Double?, val output: Double?) : PriceParse
    /** Exactly one is empty: `model.price.both`. */
    data object Both : PriceParse
    /** Not a number with at most 4 decimals, or outside 0..1000: `model.price.invalid`. */
    data object Invalid : PriceParse
}

/** ADR 0043 section 7 in pure functions: every decision the cost lines and the price fields make. The words come from [CostDict]. */
object CostText {
    private fun money(n: Double, lang: Lang): String = formatNumber(n, lang, 2)

    /**
     * The summary row and the live estimate. [hint]: `model.cost.unknownHint` points at the form, so only the summary of a
     * UI-managed link shows it. `model.cost.prices` is for PRICED only (C18). A basis or state this app does not know = null (no row).
     */
    fun view(cost: CoachCost, lang: Lang, hint: Boolean): CostView? {
        val w = lang.cost
        if (cost.state == CostState.UNKNOWN || cost.basis == CostBasis.UNKNOWN) return null
        if (cost.state == CostState.UNKNOWN_PRICE) return CostView(w["model.cost.unknown"], null, if (hint) listOf(w["model.cost.unknownHint"]) else emptyList())
        val notes = mutableListOf<String>()
        if (cost.basis == CostBasis.MEASURED) {
            val days = cost.days ?: 1
            notes += if (days == 1) w["model.cost.measuredNoteOne"] else w.fill("model.cost.measuredNote", "days" to days.toString())
            if (days < MEASURED_EARLY_DAYS) notes += w["model.cost.measuredEarly"]
        } else {
            notes += w["model.cost.estimateNote"]
        }
        if (cost.state == CostState.LOCAL) return CostView(w["model.cost.free"], null, listOf(w["model.cost.local"]) + notes)
        if (cost.priceSource == PriceSource.USER) notes += w["model.cost.userPrice"]
        if (cost.priceSource == PriceSource.ENV) notes += w["model.cost.envPrice"]
        notes += w.fill("model.cost.prices", "date" to formatDayMonthYear(cost.pricesAsOf, lang), "rate" to money(cost.usdToEur, lang))
        val eur = cost.eurPerMonth ?: 0.0
        // #225: only a higher later amount is said (the sentence says "duurder"); "below a cent" now and then is not higher.
        cost.nextPrice?.takeIf { it.eurPerMonth > eur }?.let {
            notes += w.fill("model.cost.nextPrice", "date" to formatDayMonthYear(it.from, lang), "amount" to money(it.eurPerMonth, lang))
        }
        if (eur == 0.0) return CostView(w["model.cost.belowCent"], null, notes)
        return CostView(w.fill("model.cost.amount", "amount" to money(eur, lang)), w.fill("model.cost.spoken", "amount" to money(eur, lang)), notes)
    }

    /** `model.cost.measuredEarly` shows while fewer than this many days were measured. */
    const val MEASURED_EARLY_DAYS = 7

    /** A price as the field shows it: the language's decimal separator, at most 4 decimals, no trailing zeros ("0,35", "2,8", "10"). */
    fun priceText(n: Double, lang: Lang): String {
        val scaled = (n * 10_000).roundToLong()
        val whole = scaled / 10_000
        val fraction = (scaled % 10_000).toString().padStart(4, '0').trimEnd('0')
        return if (fraction.isEmpty()) whole.toString() else "$whole${if (lang == Lang.NL) ',' else '.'}$fraction"
    }

    /** ASCII digits only: on Kotlin/Native `\d` may match other scripts' digits, which `toDouble()` then throws on. */
    private val AMOUNT = Regex("""^[0-9]+(?:[.,][0-9]{1,4})?$""")

    /** Both empty = no price; one empty = [PriceParse.Both]; not a number (at most 4 decimals, "," or ".") or outside 0..1000 = [PriceParse.Invalid]. */
    fun parsePrices(input: String, output: String): PriceParse {
        val a = input.trim()
        val b = output.trim()
        if (a.isEmpty() && b.isEmpty()) return PriceParse.Ok(null, null)
        if (a.isEmpty() || b.isEmpty()) return PriceParse.Both
        if (!AMOUNT.matches(a) || !AMOUNT.matches(b)) return PriceParse.Invalid
        val x = a.replace(',', '.').toDouble()
        val y = b.replace(',', '.').toDouble()
        if (x > MAX_PRICE || y > MAX_PRICE) return PriceParse.Invalid
        return PriceParse.Ok(x, y)
    }

    private const val MAX_PRICE = 1000.0

    /**
     * The built-in price shown as the price fields' placeholder (C18): the TABLE price of the model being picked (the live estimate),
     * else the saved connection's while the model is unchanged; null = no placeholder.
     */
    fun placeholderCost(live: CoachCost?, saved: CoachConnection?, model: String): CoachCost? =
        if (live?.priceSource == PriceSource.TABLE) live
        else saved?.cost?.takeIf { it.priceSource == PriceSource.TABLE && saved.model == model.trim() }
}
