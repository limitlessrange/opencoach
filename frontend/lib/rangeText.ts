// #319: a range never breaks at its dash ("52–71", "16 – 22 nov"). A line may end after an en dash, even before a no-break space (UAX #14), so a
// word joiner stands behind it. For drawn text only: a spoken text keeps its plain spaces.
const NBSP = String.fromCharCode(0xa0);
const WORD_JOINER = String.fromCharCode(0x2060);

/** One whole range, dates and all: "30 nov – 6 dec" or "52–71" stays on one line. */
export const wholeRange = (range: string): string => range.replaceAll(" ", NBSP).replaceAll("–", `–${WORD_JOINER}`);

/** A drawn text that is also a spoken name (an aria-label): without the joiner. */
export const spokenRange = (text: string): string => text.replaceAll(WORD_JOINER, "");

/** The number ranges inside a longer text ("bij jou meestal 5–6 dagen", "06:30 – 21:30"); the rest of the text wraps as before. */
export const keepRanges = (text: string): string => text.replace(/(\d)–(?=\d)/g, `$1–${WORD_JOINER}`).replace(/(\d) – (?=\d)/g, `$1${NBSP}–${WORD_JOINER}${NBSP}`);
