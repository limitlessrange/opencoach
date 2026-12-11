// ADR 0030 section 6 "Words" (natural portions). The portion names themselves (plakje, stuk, ...) come from GET /api/food/portions,
// with the fixed list as a local copy in lib/portions.ts; these are the sentences around them. {placeholders} as in the other tables.
export const portion = {
  words: {
    "portion.count": "{count} {portion}",
    "portion.grams": "{grams} g per {portion}",
    "portion.ml": "{ml} ml per {portion}",
    "portion.countLabel": "Aantal",
    "portion.kindLabel": "Soort portie",
    "portion.sizeLabel": "Gewicht of inhoud per portie",
    "portion.toGrams": "In gram",
    "portion.sizeRange": "Een portie is meer dan 0 en hoogstens {max} {unit}.",
  },
};
