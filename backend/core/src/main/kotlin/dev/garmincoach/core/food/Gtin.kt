package dev.garmincoach.core.food

/** ADR 0029 section 3: a barcode read from a photo is only looked up when it is a well-formed EAN-8, UPC-A (12) or EAN-13 with a correct check digit. */
object Gtin {
    private val LENGTHS = setOf(8, 12, 13)

    fun isValid(code: String): Boolean {
        if (code.length !in LENGTHS || !code.all { it in '0'..'9' }) return false
        // From the right, the digit before the check digit weighs 3, then 1, 3, ...
        val sum = code.dropLast(1).reversed().withIndex().sumOf { (i, c) -> (c - '0') * (if (i % 2 == 0) 3 else 1) }
        return (10 - sum % 10) % 10 == code.last() - '0'
    }
}
