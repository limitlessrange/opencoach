package dev.garmincoach.mobile.settings

import dev.garmincoach.mobile.text.Jargon

/**
 * The device counter behind "jargon carries its meaning inline" (design v3 §9.3): a term keeps its one-liner on Vandaag
 * for the first 14 days it is shown, then the line drops it (domain pages and Alle cijfers keep it). Stores only the
 * dates a term was shown, per term; nothing else.
 */
class JargonCounter(private val store: KeyValueStore, private val days: Int = 14) {
    /** Records [today] for [term] and answers whether the one-liner still shows. */
    fun show(term: Jargon, today: String): Boolean {
        val key = "jargon.${term.name}"
        val seen = store.get(key)?.split(',')?.filter { it.isNotEmpty() }?.toMutableSet() ?: mutableSetOf()
        if (today in seen) return true
        if (seen.size >= days) return false
        seen += today
        store.set(key, seen.sorted().joinToString(","))
        return true
    }
}
