package dev.opencoach.core.model

import java.math.BigDecimal
import java.math.RoundingMode

private const val GROUP = 3

/** A number as the person's language writes it, at most [decimals] decimals and no zeros at the end: `1.234,5` in Dutch, `1,234.5` in English. */
fun numberText(value: Double, lang: String, decimals: Int = 1): String {
    val text = BigDecimal.valueOf(value).setScale(decimals, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
    val whole = text.substringBefore('.')
    val fraction = text.substringAfter('.', "")
    val grouped = whole.reversed().chunked(GROUP).joinToString(if (lang == "en") "," else ".").reversed()
    return if (fraction.isEmpty()) grouped else grouped + (if (lang == "en") "." else ",") + fraction
}
