package dev.garmincoach.mobile.i18n

/**
 * The words of vitamins and minerals: ADR 0041 section 8 table (the line starting `- Words (both clients`), copied verbatim, key by key.
 * `{name}` is a placeholder. `MicrosWordsParityTest` parses the ADR table and fails (never skips) when this file and the ADR differ by one
 * character or one key. A separate dictionary, not [FoodDict]: `FoodWordsParityTest` pins that one to the ADR 0022 table. The backend sends
 * codes only (nutrient ids); these are the words.
 */
class MicrosDict(private val words: Map<String, String>) {
    /** The raw template of [key]; a missing key is a programming error, caught by the parity test. */
    operator fun get(key: String): String = words[key] ?: error("missing micros word: $key")
    fun has(key: String): Boolean = key in words
    val keys: Set<String> get() = words.keys
}

val Lang.micros: MicrosDict get() = if (this == Lang.NL) NlMicros else EnMicros

val NlMicros = MicrosDict(
    mapOf(
        "food.micros.title" to "Vitamines en mineralen",
        "food.micros.group.vitamins" to "Vitamines",
        "food.micros.group.minerals" to "Mineralen",
        "food.micros.itemToggle" to "Vitamines en mineralen · {n} bekend",
        "food.micros.coverage" to "Bekend van {known} van {total} items",
        "food.micros.coverageAll" to "Bekend van alle {total} items",
        "food.micros.none" to "Nog geen vitamines en mineralen bekend voor deze dag. Ze komen mee als je eten met een foto of beschrijving logt, of een product dat ze vermeldt.",
        "food.micros.atLeast" to "minstens {value}",
        "food.micros.ofReference" to "{pct} % van de dagwaarde",
        "food.micros.pct" to "{pct} %",
        "food.micros.ofMax" to "{value} van max. {max}",
        "food.micros.aboveMax" to "boven de richtwaarde",
        "food.micros.unknownList" to "Nog onbekend: {names}",
        "food.micros.source" to "Dagwaarden: EU-referentie-inname van etiketten, vezels: Gezondheidsraad. Het zijn schattingen.",
        "food.micros.unit.g" to "g",
        "food.micros.unit.mg" to "mg",
        "food.micros.unit.ug" to "µg",
        "food.micro.fibre" to "Vezels",
        "food.micro.vitaminA" to "Vitamine A",
        "food.micro.vitaminB1" to "Vitamine B1",
        "food.micro.vitaminB2" to "Vitamine B2",
        "food.micro.vitaminB3" to "Vitamine B3",
        "food.micro.vitaminB6" to "Vitamine B6",
        "food.micro.vitaminB9" to "Foliumzuur",
        "food.micro.vitaminB12" to "Vitamine B12",
        "food.micro.vitaminC" to "Vitamine C",
        "food.micro.vitaminD" to "Vitamine D",
        "food.micro.vitaminE" to "Vitamine E",
        "food.micro.vitaminK" to "Vitamine K",
        "food.micro.calcium" to "Calcium",
        "food.micro.iron" to "IJzer",
        "food.micro.magnesium" to "Magnesium",
        "food.micro.phosphorus" to "Fosfor",
        "food.micro.potassium" to "Kalium",
        "food.micro.zinc" to "Zink",
        "food.micro.iodine" to "Jodium",
        "food.micro.selenium" to "Seleen",
        "food.micro.salt" to "Zout",
    ),
)

val EnMicros = MicrosDict(
    mapOf(
        "food.micros.title" to "Vitamins and minerals",
        "food.micros.group.vitamins" to "Vitamins",
        "food.micros.group.minerals" to "Minerals",
        "food.micros.itemToggle" to "Vitamins and minerals · {n} known",
        "food.micros.coverage" to "Known for {known} of {total} items",
        "food.micros.coverageAll" to "Known for all {total} items",
        "food.micros.none" to "No vitamins and minerals known for this day yet. They come with food you log from a photo or a description, or a product that lists them.",
        "food.micros.atLeast" to "at least {value}",
        "food.micros.ofReference" to "{pct} % of the daily value",
        "food.micros.pct" to "{pct} %",
        "food.micros.ofMax" to "{value} of max {max}",
        "food.micros.aboveMax" to "above the guideline",
        "food.micros.unknownList" to "Not known yet: {names}",
        "food.micros.source" to "Daily values: EU reference intakes from food labels, fibre: Dutch Health Council. These are estimates.",
        "food.micros.unit.g" to "g",
        "food.micros.unit.mg" to "mg",
        "food.micros.unit.ug" to "µg",
        "food.micro.fibre" to "Fibre",
        "food.micro.vitaminA" to "Vitamin A",
        "food.micro.vitaminB1" to "Vitamin B1",
        "food.micro.vitaminB2" to "Vitamin B2",
        "food.micro.vitaminB3" to "Vitamin B3",
        "food.micro.vitaminB6" to "Vitamin B6",
        "food.micro.vitaminB9" to "Folate",
        "food.micro.vitaminB12" to "Vitamin B12",
        "food.micro.vitaminC" to "Vitamin C",
        "food.micro.vitaminD" to "Vitamin D",
        "food.micro.vitaminE" to "Vitamin E",
        "food.micro.vitaminK" to "Vitamin K",
        "food.micro.calcium" to "Calcium",
        "food.micro.iron" to "Iron",
        "food.micro.magnesium" to "Magnesium",
        "food.micro.phosphorus" to "Phosphorus",
        "food.micro.potassium" to "Potassium",
        "food.micro.zinc" to "Zinc",
        "food.micro.iodine" to "Iodine",
        "food.micro.selenium" to "Selenium",
        "food.micro.salt" to "Salt",
    ),
)
