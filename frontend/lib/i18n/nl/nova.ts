// ADR 0042 section 8 (words: NOVA group and the day's ultra-processed share): copied verbatim by tools/words.mjs
// (--section 8 --web-file nova). tests/novaWordsParity.test.ts parses the table from the ADR and fails when a row differs.
// Templates keep their {placeholders}; `fill` resolves them. Never type a word here by hand.
export const nova = {
  words: {
    // BEGIN GENERATED words (tools/words.mjs from ADR 0042 section 8; do not edit by hand)
    "food.nova.title": "Ultrabewerkt eten",
    "food.nova.share": "{pct} % van je kcal kwam uit ultrabewerkt eten",
    "food.nova.atLeast": "Minstens {pct} % van je kcal kwam uit ultrabewerkt eten",
    "food.nova.zeroFull": "Geen ultrabewerkt eten op deze dag",
    "food.nova.zeroPartial": "Geen ultrabewerkt eten bij wat bekend is",
    "food.nova.coverage": "NOVA-groep bekend voor {pct} % van je kcal",
    "food.nova.coverageAll": "NOVA-groep bekend voor al je kcal",
    "food.nova.none": "Nog geen NOVA-groep bekend voor deze dag. Die komt mee met eten dat je met een foto of beschrijving logt of scant; je kunt hem ook zelf kiezen bij een item.",
    "food.nova.source": "NOVA-indeling volgens Monteiro e.a., van Open Food Facts of geschat.",
    "food.nova.chip": "NOVA {group}",
    "food.nova.chipEstimate": "± NOVA {group}",
    "food.nova.spoken": "NOVA-groep {group}, {name}",
    "food.nova.spokenEstimate": "NOVA-groep {group}, {name}, geschat",
    "food.nova.field": "NOVA-groep",
    "food.nova.option": "{group} · {name}",
    "food.nova.unknown": "Onbekend",
    "food.nova.from.OFF": "Van Open Food Facts",
    "food.nova.from.ESTIMATE": "Geschat",
    "food.nova.from.USER": "Door jou gekozen",
    "food.nova.group.1": "Onbewerkt",
    "food.nova.group.2": "Keukeningrediënt",
    "food.nova.group.3": "Bewerkt",
    "food.nova.group.4": "Ultrabewerkt",
    "food.nova.explainToggle": "Wat zijn de NOVA-groepen?",
    "food.nova.explainIntro": "NOVA deelt eten in vier groepen in, naar hoe sterk het bewerkt is.",
    "food.nova.explain.1": "1 Onbewerkt of weinig bewerkt: groente, fruit, vlees, vis, eieren, melk, rijst en wat je daar zelf van kookt.",
    "food.nova.explain.2": "2 Keukeningrediënten: olie, boter, suiker en zout.",
    "food.nova.explain.3": "3 Bewerkt: met zout, suiker of olie gemaakt of bewaard, zoals kaas, vers brood en groente in blik.",
    "food.nova.explain.4": "4 Ultrabewerkt: in de fabriek gemaakt met stoffen die je thuis niet gebruikt, zoals frisdrank, chips, koek, snoep en kant-en-klaarmaaltijden.",
    // END GENERATED words
  },
};
