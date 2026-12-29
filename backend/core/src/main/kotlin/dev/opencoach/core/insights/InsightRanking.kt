package dev.opencoach.core.insights

import dev.opencoach.core.effect.Strength
import kotlin.math.abs

/** Ranking and dashboard top 3 of ADR 0008 §1. */
internal object InsightRanking {
    const val TOP_CARDS = 3

    private val byKindThenType = compareBy<InsightCard>({ it.kind.ordinal }, { it.typeKey })

    /** CLEAR by |effectSd| desc, then SMALL likewise, then NOT_ENOUGH_DATA; ties: sampleSize desc, kind, typeKey. */
    fun rank(cards: List<InsightCard>): List<InsightCard> {
        val clear = cards.filter { it.status == CardStatus.OK && it.strength == Strength.CLEAR }
        val small = cards.filter { it.status == CardStatus.OK && it.strength != Strength.CLEAR }
        val rest = cards.filter { it.status != CardStatus.OK }
        val okOrder = compareBy<InsightCard>({ -abs(it.headline?.effectSd ?: 0.0) }, { -it.sampleSize }).then(byKindThenType)
        val restOrder = compareBy<InsightCard> { -it.sampleSize }.then(byKindThenType)
        return clear.sortedWith(okOrder) + small.sortedWith(okOrder) + rest.sortedWith(restOrder)
    }

    /**
     * From the ranked OK+CLEAR cards: distinct type keys first, then fill in rank order (output in rank order); at most [TOP_CARDS]. Never a card with
     * `fixedDays`: the dashboard has no room for its sentence, and without it the card says too much (#337).
     */
    fun top(ranked: List<InsightCard>): List<InsightCard> {
        val clear = ranked.filter { it.status == CardStatus.OK && it.strength == Strength.CLEAR && !it.fixedDays }
        val taken = mutableListOf<InsightCard>()
        val seenTypes = mutableSetOf<String>()
        for (card in clear) {
            if (taken.size < TOP_CARDS && seenTypes.add(card.typeKey)) taken += card
        }
        for (card in clear) {
            if (taken.size < TOP_CARDS && card !in taken) taken += card
        }
        return clear.filter { it in taken }
    }
}
