package dev.garmincoach.mobile

/**
 * ADR word cells write an invisible character (a no-break space) as the six-character escape backslash-u plus four hex
 * digits, never typed (ADR 0033 E46); `tools/words.mjs` passes that escape through into the Kotlin source, where the
 * compiler turns it into the character. A parity test therefore decodes every such escape in an ADR cell before it
 * compares the cell with the dictionary.
 */
private val ESCAPE = Regex("""\\u([0-9A-Fa-f]{4})""")

fun decodeAdrCell(cell: String): String =
    ESCAPE.replace(cell) { it.groupValues[1].toInt(16).toChar().toString() }
