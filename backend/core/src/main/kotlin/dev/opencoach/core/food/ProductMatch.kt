package dev.opencoach.core.food

import java.text.Normalizer
import kotlin.math.abs

/**
 * ADR 0029 P5: which search result of Open Food Facts IS the product somebody named by brand and name. Names are compared by whole words
 * without case, accents and punctuation; a brand also without the spaces between its words, so "lays" is "Lay's" and "coca cola" is
 * "Coca-Cola", but "bio" is not in "biologische". "AH" and "Albert Heijn" are the same brand, and "de Lidl" is "Lidl". The size of a pack
 * ("350 g") never counts as a word: "melk 1,5 l" is not "melk 1,5%".
 */
internal object ProductMatch {
    private const val KCAL_AGREEMENT = 0.10
    private const val KCAL_SLACK = 3.0

    /** More than this times the estimate's own kcal per 100 (or less than its inverse) is [far] from it, unless they differ by at most [FAR_SLACK]. */
    private const val FAR_FACTOR = 2.0
    private const val FAR_SLACK = 20.0

    /** S1's tolerance of the energy balance, for a product of which only some macros are known. */
    private const val ENERGY_SHARE = 0.15
    private const val ENERGY_SLACK = 20.0

    /** Pure fat has 900 kcal per 100 g: more is a typing error (usually kJ in the kcal field). */
    private const val MAX_KCAL_PER_100 = 900.0
    private val DIACRITICS = Regex("\\p{M}+")
    private val NON_WORD = Regex("[^a-z0-9]+")
    private val ALBERT_HEIJN = Regex("\\balbert[^a-z0-9]*he(ij|y)n\\b")

    /** "350 g", "1,5 liter", "6 x 330 ml": the size of the pack says nothing about which product it is. */
    private val PACK_SIZE = Regex("\\b(\\d+\\s*x\\s*)?\\d+([.,]\\d+)?\\s*(g|gr|gram|kg|ml|cl|dl|l|lt|ltr|liter)\\b", RegexOption.IGNORE_CASE)
    private val ARTICLES = setOf("de", "het", "the")

    /** Shops whose products carry house brands: of these a second brand may say what the name leaves out (Vemondo at Lidl is vegetarian). */
    private val SHOPS = setOf(
        "ah", "jumbo", "lidl", "aldi", "plus", "dirk", "dekamarkt", "hoogvliet", "vomar", "spar", "coop", "ekoplaza", "picnic", "boni", "nettorama",
        "poiesz", "janlinders", "kruidvat", "etos", "hema", "delhaize", "colruyt", "carrefour", "rewe", "edeka", "kaufland", "tesco",
    )

    /** Words that name the plain kind: "Pindakaas Naturel" is what somebody means with "pindakaas". */
    private val PLAIN = ARTICLES + "naturel"

    /** Whether [brand] stands in [text] as one or more whole words. */
    fun names(text: String, brand: String): Boolean = key(brand)?.let { without(words(text), it) } != null

    /**
     * Whether [product] can be what was named: its name or one of its brands holds the [brand], these together hold every other word of
     * [name], and its kcal is possible.
     */
    fun fits(brand: String?, name: String?, product: FoodProduct): Boolean {
        val brandKey = brand?.let(::key)
        val needed = needed(brandKey, name)
        return (brandKey != null || needed.isNotEmpty()) && fit(product, brandKey, needed) != null
    }

    /**
     * Whether a product found by its barcode can be taken: all its macros are known and explain its kcal, or (macros missing, a sweetener, an
     * alcohol value that is missing) its kcal is possible and not [far] from [expected], the estimate's own kcal per 100 (null = unknown, so not far).
     */
    fun believable(product: FoodProduct, expected: Double?): Boolean {
        val kcal = product.per100.kcal?.takeIf { it <= MAX_KCAL_PER_100 } ?: return false
        return (product.per100.macrosKnown() && credible(product)) || expected == null || !far(kcal, expected)
    }

    /**
     * The product, or null when the results do not say clearly which nutrition it has. Only results that fit ([fits]) and whose kcal agrees with
     * their own macros ([credible]) have a say.
     * - With a brand, only those that are called exactly that can win ([Fit.exact]), so "light" or "vegetarian" is never taken for the plain
     *   product: one that agrees with their middle kcal, when more than half of them do. More than half of those that only have the plain name
     *   ([Fit.plainName]) have to agree too. So a wrong entry of the community does not hide the rest.
     * - Without a brand (a label on a photo), one when ALL results that fit agree.
     *
     * Of those that agree, the first one with all its macros, else the first one; null when that one is [far] from [expected], the estimate's
     * own kcal per 100 (null = unknown): one of the two is wrong, and the person knows which.
     */
    fun clear(brand: String?, name: String?, results: List<FoodProduct>, expected: Double?): FoodProduct? {
        val brandKey = brand?.let(::key)
        val needed = needed(brandKey, name)
        if (brandKey == null && needed.isEmpty()) return null
        val fitting = results.filter(::credible).mapNotNull { fit(it, brandKey, needed) }
        val voting = if (brandKey == null) fitting else fitting.filter { it.exact }
        if (voting.isEmpty()) return null
        val reference = if (brandKey == null) voting.first().kcal else voting.map { it.kcal }.sorted()[(voting.size - 1) / 2]
        val agreeing = voting.filter { agree(it.kcal, reference) }
        fun most(of: List<Fit>) = of.count { agree(it.kcal, reference) } * 2 > of.size
        val enough = if (brandKey == null) agreeing.size == voting.size else most(voting) && most(fitting.filter { it.plainName })
        if (!enough) return null
        val best = agreeing.firstOrNull { it.product.per100.macrosKnown() } ?: agreeing.first()
        return best.product.takeUnless { expected != null && far(best.kcal, expected) }
    }

    /**
     * ADR 0029 P6: the products a person can choose from when it is another one than [clear] says, best first: [clear] itself, the results that
     * fit (those with the plain name before the other kinds), then those that hold every word of [name] without the brand (a house brand often leaves the shop's name out). Left out: a result
     * without kcal or whose kcal contradicts its own macros (a typing error), a result that [clear] speaks for (also when it was outvoted), and
     * a second result with the same words and the same kcal.
     */
    fun options(brand: String?, name: String?, results: List<FoodProduct>, clear: FoodProduct?): List<FoodProduct> {
        val brandKey = brand?.let(::key)
        val needed = needed(brandKey, name)
        if (brandKey == null && needed.isEmpty()) return listOfNotNull(clear)
        val fitting = results.mapNotNull { fit(it, brandKey, needed) }.filterNot { clear != null && it.exact }.sortedByDescending { it.plainName }.map { it.product }
        val others = if (needed.isEmpty()) emptyList() else results.filter { it.titleWords().containsAll(needed) }
        val kept = mutableListOf<FoodProduct>()
        for (product in (fitting + others).filter(::credible)) {
            val seen = (kept + listOfNotNull(clear)).any { it.code == product.code || (it.titleWords() == product.titleWords() && agree(product.per100.kcal ?: 0.0, it.per100.kcal ?: 0.0)) }
            val outvoted = clear != null && fit(product, brandKey, needed)?.exact == true
            if (!seen && !outvoted) kept += product
        }
        return listOfNotNull(clear) + kept
    }

    private fun needed(brandKey: String?, name: String?): Set<String> {
        val nameWords = titleWords(name.orEmpty())
        return (brandKey?.let { without(nameWords, it) } ?: nameWords).toSet() - ARTICLES
    }

    private fun FoodProduct.titleWords(): Set<String> = (titleWords(name) + words(brand.orEmpty())).toSet()

    private fun Per100.macrosKnown(): Boolean = proteinG != null && carbsG != null && fatG != null

    /** A known, possible kcal that the product's own macros explain (S1's energy balance); of unknown macros only the known ones count, which may not carry more. */
    fun credible(product: FoodProduct): Boolean {
        val p = product.per100
        if (p.kcal == null || p.kcal > MAX_KCAL_PER_100) return false
        val known = 4 * (p.proteinG ?: 0.0) + 4 * (p.carbsG ?: 0.0) + 9 * (p.fatG ?: 0.0)
        if (!p.macrosKnown() && known > p.kcal + maxOf(ENERGY_SLACK, ENERGY_SHARE * p.kcal)) return false
        val verdict = NutritionValidator.check(NutritionCandidate(product.name, 100.0, product.unit, p.kcal, p.proteinG, p.carbsG, p.fatG, p.alcoholG), NutritionOrigin.CONVERTED)
        return verdict.violation == null && !verdict.macrosUnknown
    }

    /**
     * A result that fits. [plainName]: its name has no other word than the brand, what was named and [PLAIN] ("Pepsi Max" has one). [exact]: its
     * brands do not say otherwise either: none that holds the brand adds a word ("AH Terra"), and beside a shop stands no second brand, unless the
     * name itself holds the shop.
     */
    private class Fit(val product: FoodProduct, val kcal: Double, val plainName: Boolean, val exact: Boolean)

    private fun fit(product: FoodProduct, brandKey: String?, needed: Set<String>): Fit? {
        val kcal = product.per100.kcal?.takeIf { it <= MAX_KCAL_PER_100 } ?: return null
        val name = titleWords(product.name)
        val labels = (listOfNotNull(product.brand) + product.otherBrands).map(::words)
        if (!(name + labels.flatten()).containsAll(needed)) return null
        fun plain(words: List<String>) = (words.toSet() - needed - PLAIN).isEmpty()
        if (brandKey == null) return Fit(product, kcal, plainName = plain(name), exact = false)
        val nameLeft = without(name, brandKey)
        val labelsLeft = labels.mapNotNull { without(it, brandKey) }
        if (nameLeft == null && labelsLeft.isEmpty()) return null
        val secondBrand = nameLeft == null && brandKey in SHOPS && labelsLeft.size < labels.size
        val plainName = plain(nameLeft ?: name)
        return Fit(product, kcal, plainName, exact = plainName && !secondBrand && labelsLeft.all(::plain))
    }

    /** Within 10% of [reference], or within [KCAL_SLACK] kcal per 100 (a diet drink of 0.3 and one of 1 kcal are the same). */
    private fun agree(kcal: Double, reference: Double): Boolean = abs(kcal - reference) <= maxOf(reference * KCAL_AGREEMENT, KCAL_SLACK)

    private fun far(kcal: Double, expected: Double): Boolean = abs(kcal - expected) > FAR_SLACK && (kcal > expected * FAR_FACTOR || expected > kcal * FAR_FACTOR)

    /** [words] without each run of words that spells [key]; null when there is no such run. */
    private fun without(words: List<String>, key: String): List<String>? {
        val rest = mutableListOf<String>()
        var i = 0
        while (i < words.size) {
            val run = runLength(words, i, key)
            if (run == 0) rest += words[i++] else i += run
        }
        return rest.takeIf { it.size < words.size }
    }

    /** How many words from [start] on spell exactly [key] together; 0 when they do not. */
    private fun runLength(words: List<String>, start: Int, key: String): Int {
        var spelled = ""
        for (i in start until words.size) {
            spelled += words[i]
            if (spelled == key) return i - start + 1
            if (!key.startsWith(spelled)) return 0
        }
        return 0
    }

    /** The brand's words in one piece, without an article in front: "de Lidl" is "lidl". */
    private fun key(brand: String): String? {
        val all = words(brand)
        return (if (all.size > 1 && all.first() in ARTICLES) all.drop(1) else all).joinToString("").takeIf { it.isNotEmpty() }
    }

    /** The [words] of a product's name without the size of its pack. */
    private fun titleWords(name: String): List<String> = words(name.replace(PACK_SIZE, " "))

    private fun words(text: String): List<String> =
        Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD).replace(DIACRITICS, "").replace(ALBERT_HEIJN, "ah").split(NON_WORD).filter { it.isNotEmpty() }
}
