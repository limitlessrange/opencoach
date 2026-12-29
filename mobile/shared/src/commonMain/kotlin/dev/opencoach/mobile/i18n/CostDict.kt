package dev.opencoach.mobile.i18n

/**
 * The words of the coach's cost per month at the language-model link: ADR 0043 section 6, copied verbatim, key by key by
 * `node tools/words.mjs docs/adr/0043-coach-cost-estimate.md --section 6 --app <this file>`. `{amount}` and `{days}` are
 * placeholders. `CostWordsParityTest` parses the ADR table and fails (never skips) when this file and the ADR differ by one
 * character or one key. The backend sends codes and numbers only; these are the words.
 */
class CostDict(private val words: Map<String, String>) {
    /** The raw template of [key]; a missing key is a programming error, caught by the parity test and the snapshots. */
    operator fun get(key: String): String = words[key] ?: error("missing cost word: $key")
    fun has(key: String): Boolean = key in words
    val keys: Set<String> get() = words.keys

    /** [key] with every `{name}` replaced by its value. */
    fun fill(key: String, vararg values: Pair<String, String>): String =
        values.fold(get(key)) { text, (name, value) -> text.replace("{$name}", value) }
}

val Lang.cost: CostDict get() = if (this == Lang.NL) NlCost else EnCost

val NlCost = CostDict(
    mapOf(
        // BEGIN GENERATED words (tools/words.mjs from ADR 0043 section 6; do not edit by hand)
        "model.cost.title" to "Kosten",
        "model.cost.amount" to "≈ € {amount} per maand",
        "model.cost.spoken" to "Ongeveer {amount} euro per maand",
        "model.cost.belowCent" to "Minder dan 1 cent per maand",
        "model.cost.free" to "€ 0 per maand",
        "model.cost.local" to "Gratis: dit model draait op je eigen computer of server.",
        "model.cost.measuredNote" to "Gemeten over {days} dagen van je gebruik, omgerekend naar een maand.",
        "model.cost.measuredNoteOne" to "Gemeten over 1 dag van je gebruik, omgerekend naar een maand.",
        "model.cost.measuredEarly" to "Hoe langer je de coach gebruikt, hoe preciezer dit bedrag wordt.",
        "model.cost.estimateNote" to "Schatting bij gewoon gebruik: elke dag een paar berichten, je dagnotitie en eten schatten, en elke week een weekplan.",
        "model.cost.unknown" to "De prijs van dit model is onbekend, dus er is geen bedrag.",
        "model.cost.unknownHint" to "Vul de prijs in bij Koppeling wijzigen.",
        "model.cost.userPrice" to "Met de prijs die jij invulde.",
        "model.cost.envPrice" to "Met de prijs uit de serverconfiguratie.",
        "model.cost.prices" to "Prijzen van {date}, 1 dollar = {rate} euro.",
        "model.cost.nextPrice" to "Vanaf {date} wordt dit model duurder: dan ongeveer € {amount} per maand.",
        "model.price.title" to "Prijs van het model",
        "model.price.input" to "Invoer per miljoen tokens",
        "model.price.output" to "Uitvoer per miljoen tokens",
        "model.price.input.spoken" to "Invoer per miljoen tokens, in dollar",
        "model.price.output.spoken" to "Uitvoer per miljoen tokens, in dollar",
        "model.price.hint" to "Leeg laten = de ingebouwde prijs. Staat je model er niet in, neem dan de prijs over van de prijspagina van je aanbieder.",
        "model.price.both" to "Vul beide prijzen in, of laat beide leeg.",
        "model.price.invalid" to "Vul een bedrag in van 0 tot 1000.",
        // END GENERATED words
    ),
)

val EnCost = CostDict(
    mapOf(
        // BEGIN GENERATED words (tools/words.mjs from ADR 0043 section 6; do not edit by hand)
        "model.cost.title" to "Cost",
        "model.cost.amount" to "≈ €{amount} a month",
        "model.cost.spoken" to "About {amount} euros a month",
        "model.cost.belowCent" to "Less than 1 cent a month",
        "model.cost.free" to "€0 a month",
        "model.cost.local" to "Free: this model runs on your own computer or server.",
        "model.cost.measuredNote" to "Measured over {days} days of your use, scaled to a month.",
        "model.cost.measuredNoteOne" to "Measured over 1 day of your use, scaled to a month.",
        "model.cost.measuredEarly" to "The longer you use the coach, the more precise this amount gets.",
        "model.cost.estimateNote" to "Estimate for typical use: a few messages, your daily note and food estimates every day, and a week plan every week.",
        "model.cost.unknown" to "This model's price is unknown, so there is no amount.",
        "model.cost.unknownHint" to "Enter the price under Change link.",
        "model.cost.userPrice" to "Using the price you entered.",
        "model.cost.envPrice" to "Using the price from the server configuration.",
        "model.cost.prices" to "Prices as of {date}, 1 dollar = {rate} euros.",
        "model.cost.nextPrice" to "This model gets more expensive on {date}: about €{amount} a month from then on.",
        "model.price.title" to "Model price",
        "model.price.input" to "Input per million tokens",
        "model.price.output" to "Output per million tokens",
        "model.price.input.spoken" to "Input per million tokens, in dollars",
        "model.price.output.spoken" to "Output per million tokens, in dollars",
        "model.price.hint" to "Leave empty to use the built-in price. If your model is not in it, copy the price from your provider's pricing page.",
        "model.price.both" to "Enter both prices, or leave both empty.",
        "model.price.invalid" to "Enter an amount from 0 to 1000.",
        // END GENERATED words
    ),
)
