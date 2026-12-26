package dev.opencoach.mobile.i18n

/**
 * The words of the "Vet en spieren" block on Gewicht: ADR 0036 section 8, copied verbatim, key by key by
 * `node tools/words.mjs docs/adr/0036-body-composition-weight.md --section 8 --app <this file>`. `{kg}`, `{pct}`, `{change}`
 * and `{date}` are placeholders. `CompositionWordsParityTest` parses the ADR table and fails (never skips) when this file and
 * the ADR differ by one character or one key.
 */
class CompositionDict(private val words: Map<String, String>) {
    /** The raw template of [key]; a missing key is a programming error, caught by the parity test and the snapshots. */
    operator fun get(key: String): String = words[key] ?: error("missing composition word: $key")
    fun has(key: String): Boolean = key in words
    val keys: Set<String> get() = words.keys

    /** [key] with every `{name}` replaced by its value. */
    fun fill(key: String, vararg values: Pair<String, String>): String =
        values.fold(get(key)) { text, (name, value) -> text.replace("{$name}", value) }
}

val Lang.composition: CompositionDict get() = if (this == Lang.NL) NlComposition else EnComposition

val NlComposition = CompositionDict(
    mapOf(
        // BEGIN GENERATED words (tools/words.mjs from ADR 0036 section 8; do not edit by hand)
        "composition.head" to "Vet en spieren",
        "composition.verdict.GAIN_MOSTLY_LEAN" to "Wat je aankomt, is vooral spieren en vocht.",
        "composition.verdict.GAIN_MIXED" to "Wat je aankomt, is deels vet en deels spieren en vocht.",
        "composition.verdict.GAIN_MOSTLY_FAT" to "Wat je aankomt, is vooral vet.",
        "composition.verdict.LOSS_MOSTLY_FAT" to "Wat je afvalt, is vooral vet.",
        "composition.verdict.LOSS_MIXED" to "Wat je afvalt, is deels vet en deels spieren en vocht.",
        "composition.verdict.LOSS_MOSTLY_LEAN" to "Wat je afvalt, is vooral spieren en vocht.",
        "composition.verdict.STEADY" to "Vet, spieren en vocht blijven gelijk.",
        "composition.verdict.STEADY_NO_WATER" to "Vet en spieren blijven gelijk.",
        "composition.verdict.STEADY_FAT_DOWN" to "Je gewicht blijft gelijk, maar vet daalt en spieren en vocht stijgen.",
        "composition.verdict.STEADY_FAT_UP" to "Je gewicht blijft gelijk, maar vet stijgt en spieren en vocht dalen.",
        "composition.verdict.UNCLEAR" to "Nog niet te zien hoe vet en spieren veranderen.",
        "composition.course.FITS.LOSE" to "Dat past bij afvallen.",
        "composition.course.FITS.HOLD" to "Dat past bij gewicht houden.",
        "composition.course.FITS.GAIN" to "Dat past bij aankomen.",
        "composition.course.PARTLY.LOSE" to "Dat past deels bij afvallen.",
        "composition.course.PARTLY.HOLD" to "Dat past deels bij gewicht houden.",
        "composition.course.PARTLY.GAIN" to "Dat past deels bij aankomen.",
        "composition.course.DIFFERS.LOSE" to "Dat past niet bij afvallen.",
        "composition.course.DIFFERS.HOLD" to "Dat past niet bij gewicht houden.",
        "composition.course.DIFFERS.GAIN" to "Dat past niet bij aankomen.",
        "composition.fat" to "Vet {kg} kg ({pct}%)",
        "composition.muscle" to "Spieren {kg} kg",
        "composition.change.up" to "stijgt {kg} kg per week",
        "composition.change.down" to "daalt {kg} kg per week",
        "composition.change.steady" to "blijft gelijk",
        "composition.note" to "Je weegschaal schat spieren via het vocht in je lichaam. Na krachttraining of veel koolhydraten telt extra vocht even als spier mee. Daarom kijken we naar de laatste 4 weken, niet naar één weegmoment.",
        "composition.measured" to "Vet en spieren gemeten {date}.",
        "composition.water" to "Vocht {pct}%",
        "composition.chart.fat" to "Vet",
        "composition.chart.muscle" to "Spieren",
        "composition.chart.water" to "Vocht",
        "composition.chart.changeKg" to "{sign}{kg} kg sinds {date}",
        "composition.chart.changePct" to "{sign}{pct} procentpunt sinds {date}",
        "composition.chart.same" to "even hoog als op {date}",
        "composition.chart.legendLine" to "lopend gemiddelde",
        "composition.chart.legendDot" to "weegmoment",
        "composition.chart.legendGap" to "niet gemeten",
        // END GENERATED words
    ),
)

val EnComposition = CompositionDict(
    mapOf(
        // BEGIN GENERATED words (tools/words.mjs from ADR 0036 section 8; do not edit by hand)
        "composition.head" to "Fat and muscle",
        "composition.verdict.GAIN_MOSTLY_LEAN" to "What you're gaining is mostly muscle and water.",
        "composition.verdict.GAIN_MIXED" to "What you're gaining is partly fat, partly muscle and water.",
        "composition.verdict.GAIN_MOSTLY_FAT" to "What you're gaining is mostly fat.",
        "composition.verdict.LOSS_MOSTLY_FAT" to "What you're losing is mostly fat.",
        "composition.verdict.LOSS_MIXED" to "What you're losing is partly fat, partly muscle and water.",
        "composition.verdict.LOSS_MOSTLY_LEAN" to "What you're losing is mostly muscle and water.",
        "composition.verdict.STEADY" to "Fat, muscle and water are holding steady.",
        "composition.verdict.STEADY_NO_WATER" to "Fat and muscle are holding steady.",
        "composition.verdict.STEADY_FAT_DOWN" to "Your weight is steady, but fat is going down and muscle and water are going up.",
        "composition.verdict.STEADY_FAT_UP" to "Your weight is steady, but fat is going up and muscle and water are going down.",
        "composition.verdict.UNCLEAR" to "It's not clear yet how fat and muscle are changing.",
        "composition.course.FITS.LOSE" to "That fits losing weight.",
        "composition.course.FITS.HOLD" to "That fits maintaining your weight.",
        "composition.course.FITS.GAIN" to "That fits gaining weight.",
        "composition.course.PARTLY.LOSE" to "That partly fits losing weight.",
        "composition.course.PARTLY.HOLD" to "That partly fits maintaining your weight.",
        "composition.course.PARTLY.GAIN" to "That partly fits gaining weight.",
        "composition.course.DIFFERS.LOSE" to "That doesn't fit losing weight.",
        "composition.course.DIFFERS.HOLD" to "That doesn't fit maintaining your weight.",
        "composition.course.DIFFERS.GAIN" to "That doesn't fit gaining weight.",
        "composition.fat" to "Fat {kg} kg ({pct}%)",
        "composition.muscle" to "Muscle {kg} kg",
        "composition.change.up" to "up {kg} kg per week",
        "composition.change.down" to "down {kg} kg per week",
        "composition.change.steady" to "holding steady",
        "composition.note" to "Your scale estimates muscle from the water in your body. After strength training or a lot of carbohydrates, extra water briefly counts as muscle. That is why we look at the last 4 weeks, not at a single weigh-in.",
        "composition.measured" to "Fat and muscle measured {date}.",
        "composition.water" to "Water {pct}%",
        "composition.chart.fat" to "Fat",
        "composition.chart.muscle" to "Muscle",
        "composition.chart.water" to "Water",
        "composition.chart.changeKg" to "{sign}{kg} kg since {date}",
        "composition.chart.changePct" to "{sign}{pct} percentage points since {date}",
        "composition.chart.same" to "same as on {date}",
        "composition.chart.legendLine" to "running average",
        "composition.chart.legendDot" to "weigh-in",
        "composition.chart.legendGap" to "not measured",
        // END GENERATED words
    ),
)
