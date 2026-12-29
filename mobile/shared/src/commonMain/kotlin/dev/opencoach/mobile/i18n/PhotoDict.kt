package dev.opencoach.mobile.i18n

/**
 * The words of food from a photo: ADR 0029 section 6 table, copied verbatim, key by key. `{provider}` is a placeholder.
 * `PhotoWordsParityTest` parses the ADR table and fails (never skips) when this file and the ADR differ by one character or one
 * key. The backend sends codes only (`PHOTO_INVALID`, `PHOTO_UNSUPPORTED`); these are the words.
 */
class PhotoDict(private val words: Map<String, String>) {
    /** The raw template of [key]; a missing key is a programming error, caught by the parity test. */
    operator fun get(key: String): String = words[key] ?: error("missing photo word: $key")
    val keys: Set<String> get() = words.keys

    /** [key] with its `{name}` placeholders filled. */
    fun w(key: String, vararg values: Pair<String, String>): String =
        values.fold(get(key)) { acc, (name, value) -> acc.replace("{$name}", value) }
}

val Lang.photo: PhotoDict get() = if (this == Lang.NL) NlPhoto else EnPhoto

val NlPhoto = PhotoDict(
    mapOf(
        "photo.add" to "Foto",
        "photo.take" to "Maak een foto",
        "photo.pick" to "Kies een foto",
        "photo.remove" to "Foto weghalen",
        "photo.preparing" to "Foto voorbereiden…",
        "photo.privacy" to "Je foto gaat naar {provider} om te schatten en wordt niet bewaard.",
        "photo.marker" to "foto",
        "photo.invalid" to "Deze foto kan ik niet lezen. Probeer een andere.",
        "photo.unsupported" to "Je taalmodel kan geen foto's lezen. Beschrijf het in tekst.",
        "estimate.fromProduct" to "uit Open Food Facts",
        "estimate.otherProduct" to "Ander product",
        "estimate.pickProduct" to "Kies product",
        "estimate.unsure.one" to "1 mogelijk product gevonden",
        "estimate.unsure.other" to "Meerdere producten gevonden",
        "estimate.lookupFailed" to "Open Food Facts gaf geen antwoord. Dit is de schatting van de coach.",
        "estimate.options" to "Welk product is het?",
    ),
)

val EnPhoto = PhotoDict(
    mapOf(
        "photo.add" to "Photo",
        "photo.take" to "Take a photo",
        "photo.pick" to "Choose a photo",
        "photo.remove" to "Remove photo",
        "photo.preparing" to "Preparing photo…",
        "photo.privacy" to "Your photo goes to {provider} for the estimate and is not kept.",
        "photo.marker" to "photo",
        "photo.invalid" to "I can't read this photo. Try another one.",
        "photo.unsupported" to "Your language model can't read photos. Describe it in text.",
        "estimate.fromProduct" to "from Open Food Facts",
        "estimate.otherProduct" to "Change product",
        "estimate.pickProduct" to "Choose product",
        "estimate.unsure.one" to "1 possible product found",
        "estimate.unsure.other" to "Several products found",
        "estimate.lookupFailed" to "Open Food Facts didn't answer. This is the coach's estimate.",
        "estimate.options" to "Which product is it?",
    ),
)
