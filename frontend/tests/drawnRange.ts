/** #319: a range as it is drawn, with the word joiner that keeps it on one line behind its dash (lib/rangeText.ts). The spaces stay ordinary, as testing-library reads them. */
export const drawn = (text: string): string => text.replaceAll("–", `–${String.fromCharCode(0x2060)}`);
