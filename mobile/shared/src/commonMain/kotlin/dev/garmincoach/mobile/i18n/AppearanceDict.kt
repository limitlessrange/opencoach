package dev.garmincoach.mobile.i18n

/**
 * The words of Instellingen › Weergave's two colour rows ("Licht of donker", "Kleur"): ADR 0034 section 17, copied verbatim, key by key.
 * `AppearanceWordsParityTest` parses the ADR table and fails (never skips) when this file and the ADR differ by one character or one key.
 */
class AppearanceDict(private val words: Map<String, String>) {
    /** The raw word of [key]; a missing key is a programming error, caught by the parity test. */
    operator fun get(key: String): String = words[key] ?: error("missing appearance word: $key")
    val keys: Set<String> get() = words.keys
}

val Lang.appearance: AppearanceDict get() = if (this == Lang.NL) NlAppearance else EnAppearance

val NlAppearance = AppearanceDict(
    mapOf(
        "display.mode" to "Licht of donker",
        "display.mode.system" to "Automatisch",
        "display.mode.sub" to "Automatisch volgt de instelling van je telefoon of computer.",
        "display.mode.dark" to "Donker",
        "display.mode.light" to "Licht",
        "display.accent" to "Kleur",
        "display.accent.sub" to "Alleen knoppen en tabs; de kleuren van je dag en je cijfers blijven gelijk.",
        "display.accent.volt" to "Volt",
        "display.accent.flare" to "Flare",
        "display.accent.pulse" to "Pulse",
    ),
)

val EnAppearance = AppearanceDict(
    mapOf(
        "display.mode" to "Light or dark",
        "display.mode.system" to "Automatic",
        "display.mode.sub" to "Automatic follows your phone's or computer's setting.",
        "display.mode.dark" to "Dark",
        "display.mode.light" to "Light",
        "display.accent" to "Colour",
        "display.accent.sub" to "Buttons and tabs only; the colours of your day and your numbers stay the same.",
        "display.accent.volt" to "Volt",
        "display.accent.flare" to "Flare",
        "display.accent.pulse" to "Pulse",
    ),
)
