// ADR 0043 section 6 (words: the coach's cost per month at the language-model link): copied verbatim by tools/words.mjs
// (--section 6 --web-file cost). tests/costWordsParity.test.ts parses the table from the ADR and fails when a row differs.
// Templates keep their {placeholders}; `fill` resolves them. Never type a word here by hand.
export const cost = {
  words: {
    // BEGIN GENERATED words (tools/words.mjs from ADR 0043 section 6; do not edit by hand)
    "model.cost.title": "Kosten",
    "model.cost.amount": "≈ € {amount} per maand",
    "model.cost.spoken": "Ongeveer {amount} euro per maand",
    "model.cost.belowCent": "Minder dan 1 cent per maand",
    "model.cost.free": "€ 0 per maand",
    "model.cost.local": "Gratis: dit model draait op je eigen computer of server.",
    "model.cost.measuredNote": "Gemeten over {days} dagen van je gebruik, omgerekend naar een maand.",
    "model.cost.measuredNoteOne": "Gemeten over 1 dag van je gebruik, omgerekend naar een maand.",
    "model.cost.measuredEarly": "Hoe langer je de coach gebruikt, hoe preciezer dit bedrag wordt.",
    "model.cost.estimateNote": "Schatting bij gewoon gebruik: elke dag een paar berichten, je dagnotitie en eten schatten, en elke week een weekplan.",
    "model.cost.unknown": "De prijs van dit model is onbekend, dus er is geen bedrag.",
    "model.cost.unknownHint": "Vul de prijs in bij Koppeling wijzigen.",
    "model.cost.userPrice": "Met de prijs die jij invulde.",
    "model.cost.envPrice": "Met de prijs uit de serverconfiguratie.",
    "model.cost.prices": "Prijzen van {date}, 1 dollar = {rate} euro.",
    "model.cost.nextPrice": "Vanaf {date} wordt dit model duurder: dan ongeveer € {amount} per maand.",
    "model.price.title": "Prijs van het model",
    "model.price.input": "Invoer per miljoen tokens",
    "model.price.output": "Uitvoer per miljoen tokens",
    "model.price.input.spoken": "Invoer per miljoen tokens, in dollar",
    "model.price.output.spoken": "Uitvoer per miljoen tokens, in dollar",
    "model.price.hint": "Leeg laten = de ingebouwde prijs. Staat je model er niet in, neem dan de prijs over van de prijspagina van je aanbieder.",
    "model.price.both": "Vul beide prijzen in, of laat beide leeg.",
    "model.price.invalid": "Vul een bedrag in van 0 tot 1000.",
    // END GENERATED words
  },
};
