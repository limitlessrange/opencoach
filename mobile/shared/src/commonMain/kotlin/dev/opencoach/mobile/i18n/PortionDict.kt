package dev.opencoach.mobile.i18n

/**
 * The sentences around the natural portions (ADR 0030 section 6; the same keys as the web's portion.ts). The portion names
 * themselves (plakje, stuk, ...) come from `GET /api/food/portions`, with the fixed list as a local copy in `text/Portions.kt`.
 * `{placeholders}` as in the other tables. `PortionWordsTest` fails when NL and EN differ in keys.
 */
class PortionDict(private val words: Map<String, String>) {
    operator fun get(key: String): String = words[key] ?: error("missing portion word: $key")
    val keys: Set<String> get() = words.keys
}

val Lang.portion: PortionDict get() = if (this == Lang.NL) NlPortion else EnPortion

val NlPortion = PortionDict(
    mapOf(
        "portion.count" to "{count} {portion}",
        "portion.grams" to "{grams} g per {portion}",
        "portion.ml" to "{ml} ml per {portion}",
        "portion.countLabel" to "Aantal",
        "portion.typeCount" to "Aantal typen",
        "portion.kindLabel" to "Soort portie",
        "portion.sizeLabel" to "Gewicht of inhoud per portie",
        "portion.toGrams" to "In gram",
        "portion.sizeRange" to "Een portie is meer dan 0 en hoogstens {max} {unit}.",
    ),
)

val EnPortion = PortionDict(
    mapOf(
        "portion.count" to "{count} {portion}",
        "portion.grams" to "{grams} g per {portion}",
        "portion.ml" to "{ml} ml per {portion}",
        "portion.countLabel" to "Count",
        "portion.typeCount" to "Type a number",
        "portion.kindLabel" to "Portion type",
        "portion.sizeLabel" to "Weight or volume per portion",
        "portion.toGrams" to "In grams",
        "portion.sizeRange" to "A portion is more than 0 and at most {max} {unit}.",
    ),
)
