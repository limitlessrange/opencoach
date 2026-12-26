package dev.opencoach.mobile.text

private val TICK: Char = Char(0x2713)
private val NO_BREAK: Char = Char(0xA0)

/**
 * #293: [text] as a screen reader says it. A visible check mark ("✓ gedaan", "· ✓ gedaan") is drawn, never spoken as a character
 * ("vinkje"): every mark goes, with the one space (plain or no-break) that follows it, so the words stay ("gedaan"). The visible text
 * does not change; a chosen row says it with `selected` or a toggle state instead.
 */
fun withoutTick(text: String): String {
    if (TICK !in text) return text
    val out = StringBuilder(text.length)
    var i = 0
    while (i < text.length) {
        if (text[i] == TICK) {
            i++
            if (i < text.length && (text[i] == ' ' || text[i] == NO_BREAK)) i++
        } else {
            out.append(text[i])
            i++
        }
    }
    return out.toString()
}
