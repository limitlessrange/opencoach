package dev.opencoach.app.food

/**
 * ADR 0029 P5: the ONE mapping from a brand as Open Food Facts sends it to the brand a person reads. The OFF fetch and the read of a cached
 * `food_product` row both call it, so a brand that was cached as a tag reads well at once.
 *
 * The product read gives the brand as entered ("Albert Heijn"). The search gives tags (observed 2026-12-16): a language prefix and then the
 * brand as entered (`xx:Calvé`) or its slug (`xx:albert-heijn`, `xx:lay-s`). A slug is turned back into words; its capitals are a guess.
 */
object OffBrand {
    private val PREFIX = Regex("^[a-z]{2}:")
    private val SLUG = Regex("[a-z0-9]+(-[a-z0-9]+)*")

    /** A lone `s` in a slug is the 's of a name: lay-s, tony-s-chocolonely. */
    private val POSSESSIVE = Regex("-s(?=-|$)")

    /** A text without a tag prefix is returned as it is; null for none or a bare prefix. */
    fun readable(brand: String?): String? {
        val text = brand?.trim().orEmpty()
        val tag = PREFIX.find(text) ?: return text.ifEmpty { null }
        val value = text.substring(tag.value.length).trim()
        if (value.isEmpty()) return null
        if (!SLUG.matches(value)) return value
        return value.replace(POSSESSIVE, "'s").split('-').joinToString(" ") { word -> word.replaceFirstChar { it.uppercaseChar() } }
    }
}
