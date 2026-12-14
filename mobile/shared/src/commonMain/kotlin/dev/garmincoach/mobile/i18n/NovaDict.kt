package dev.garmincoach.mobile.i18n

/**
 * The words of the NOVA group and the day's ultra-processed share: ADR 0042 section 8, copied verbatim, key by key by
 * `node tools/words.mjs docs/adr/0042-nova-processing.md --section 8 --app <this file>`. `{pct}`, `{group}` and `{name}` are
 * placeholders. `NovaWordsParityTest` parses the ADR table and fails (never skips) when this file and the ADR differ by one
 * character or one key. The backend sends codes only (group 1-4, source); these are the words.
 */
class NovaDict(private val words: Map<String, String>) {
    /** The raw template of [key]; a missing key is a programming error, caught by the parity test and the snapshots. */
    operator fun get(key: String): String = words[key] ?: error("missing nova word: $key")
    fun has(key: String): Boolean = key in words
    val keys: Set<String> get() = words.keys

    /** [key] with every `{name}` replaced by its value. */
    fun fill(key: String, vararg values: Pair<String, String>): String =
        values.fold(get(key)) { text, (name, value) -> text.replace("{$name}", value) }
}

val Lang.nova: NovaDict get() = if (this == Lang.NL) NlNova else EnNova

val NlNova = NovaDict(
    mapOf(
        // BEGIN GENERATED words (tools/words.mjs from ADR 0042 section 8; do not edit by hand)
        "food.nova.title" to "Ultrabewerkt eten",
        "food.nova.share" to "{pct} % van je kcal kwam uit ultrabewerkt eten",
        "food.nova.atLeast" to "Minstens {pct} % van je kcal kwam uit ultrabewerkt eten",
        "food.nova.zeroFull" to "Geen ultrabewerkt eten op deze dag",
        "food.nova.zeroPartial" to "Geen ultrabewerkt eten bij wat bekend is",
        "food.nova.coverage" to "NOVA-groep bekend voor {pct} % van je kcal",
        "food.nova.coverageAll" to "NOVA-groep bekend voor al je kcal",
        "food.nova.none" to "Nog geen NOVA-groep bekend voor deze dag. Die komt mee met eten dat je met een foto of beschrijving logt of scant; je kunt hem ook zelf kiezen bij een item.",
        "food.nova.source" to "NOVA-indeling volgens Monteiro e.a., van Open Food Facts of geschat.",
        "food.nova.chip" to "NOVA {group}",
        "food.nova.chipEstimate" to "± NOVA {group}",
        "food.nova.spoken" to "NOVA-groep {group}, {name}",
        "food.nova.spokenEstimate" to "NOVA-groep {group}, {name}, geschat",
        "food.nova.field" to "NOVA-groep",
        "food.nova.option" to "{group} · {name}",
        "food.nova.unknown" to "Onbekend",
        "food.nova.from.OFF" to "Van Open Food Facts",
        "food.nova.from.ESTIMATE" to "Geschat",
        "food.nova.from.USER" to "Door jou gekozen",
        "food.nova.group.1" to "Onbewerkt",
        "food.nova.group.2" to "Keukeningrediënt",
        "food.nova.group.3" to "Bewerkt",
        "food.nova.group.4" to "Ultrabewerkt",
        "food.nova.explainToggle" to "Wat zijn de NOVA-groepen?",
        "food.nova.explainIntro" to "NOVA deelt eten in vier groepen in, naar hoe sterk het bewerkt is.",
        "food.nova.explain.1" to "1 Onbewerkt of weinig bewerkt: groente, fruit, vlees, vis, eieren, melk, rijst en wat je daar zelf van kookt.",
        "food.nova.explain.2" to "2 Keukeningrediënten: olie, boter, suiker en zout.",
        "food.nova.explain.3" to "3 Bewerkt: met zout, suiker of olie gemaakt of bewaard, zoals kaas, vers brood en groente in blik.",
        "food.nova.explain.4" to "4 Ultrabewerkt: in de fabriek gemaakt met stoffen die je thuis niet gebruikt, zoals frisdrank, chips, koek, snoep en kant-en-klaarmaaltijden.",
        // END GENERATED words
    ),
)

val EnNova = NovaDict(
    mapOf(
        // BEGIN GENERATED words (tools/words.mjs from ADR 0042 section 8; do not edit by hand)
        "food.nova.title" to "Ultra-processed food",
        "food.nova.share" to "{pct} % of your kcal came from ultra-processed food",
        "food.nova.atLeast" to "At least {pct} % of your kcal came from ultra-processed food",
        "food.nova.zeroFull" to "No ultra-processed food on this day",
        "food.nova.zeroPartial" to "No ultra-processed food in what is known",
        "food.nova.coverage" to "NOVA group known for {pct} % of your kcal",
        "food.nova.coverageAll" to "NOVA group known for all your kcal",
        "food.nova.none" to "No NOVA group known for this day yet. It comes with food you log from a photo or a description, or scan; you can also choose it yourself on an item.",
        "food.nova.source" to "NOVA classification after Monteiro et al., from Open Food Facts or estimated.",
        "food.nova.chip" to "NOVA {group}",
        "food.nova.chipEstimate" to "± NOVA {group}",
        "food.nova.spoken" to "NOVA group {group}, {name}",
        "food.nova.spokenEstimate" to "NOVA group {group}, {name}, estimated",
        "food.nova.field" to "NOVA group",
        "food.nova.option" to "{group} · {name}",
        "food.nova.unknown" to "Unknown",
        "food.nova.from.OFF" to "From Open Food Facts",
        "food.nova.from.ESTIMATE" to "Estimated",
        "food.nova.from.USER" to "Chosen by you",
        "food.nova.group.1" to "Unprocessed",
        "food.nova.group.2" to "Culinary ingredient",
        "food.nova.group.3" to "Processed",
        "food.nova.group.4" to "Ultra-processed",
        "food.nova.explainToggle" to "What are the NOVA groups?",
        "food.nova.explainIntro" to "NOVA sorts food into four groups by how much it is processed.",
        "food.nova.explain.1" to "1 Unprocessed or minimally processed: vegetables, fruit, meat, fish, eggs, milk, rice and what you cook from them yourself.",
        "food.nova.explain.2" to "2 Culinary ingredients: oil, butter, sugar and salt.",
        "food.nova.explain.3" to "3 Processed: made or preserved with salt, sugar or oil, such as cheese, fresh bread and canned vegetables.",
        "food.nova.explain.4" to "4 Ultra-processed: made in a factory with ingredients you would not use at home, such as soft drinks, crisps, biscuits, sweets and ready meals.",
        // END GENERATED words
    ),
)
