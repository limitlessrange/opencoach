// Shared words: navigation, formatting phrases, generic states. Informal Dutch ("je"), see docs/design/glossary-nl.md.
export const common = {
  brand: "OpenCoach",
  metaDescription: "Persoonlijk Garmin-trainingsdashboard",
  language: { title: "Taal", note: "Wordt direct opgeslagen.", nl: "Nederlands", en: "English" },
  nav: {
    label: "Hoofdmenu",
    today: "Vandaag",
    days: "Verloop",
    workouts: "Trainingen",
    insights: "Wat werkt",
    journal: "Dagboek",
    body: "Lichaam",
    settings: "Instellingen",
    /** ADR 0024 section 6 `verloop.overview`: the first Verloop segment (ADR 0028 section 2). */
    overview: "Overzicht",
  },
  /** ADR 0027 section 8: the coach note on Vandaag. tests/coachNoteWordsParity.test.ts parses the table. */
  note: { title: "Van je coach", reply: "Reageer" },
  fmt: {
    avgLabel: "7-daggemiddelde",
    synced: (time: string) => `Bijgewerkt ${time}`,
    syncedOn: (day: string, time: string) => `Bijgewerkt ${day}, ${time}`,
    inLineWith: (label: string, mean: string) => `In lijn met je ${label} (${mean})`,
    vsAverage: (size: string, above: boolean, label: string, mean: string) =>
      `${size} ${above ? "boven" : "onder"} je ${label} (${mean})`,
    hrvNoRange: "Garmin heeft je bereik nog niet bepaald.",
    hrvRange: (balancedLow: string, balancedUpper: string, lowUpper: string) =>
      `In balans ${balancedLow}–${balancedUpper} ms, laag onder ${lowUpper} ms`,
  },
  // "What is this?" summary for explainer disclosures (Disclosure tone="explain").
  explain: "Wat is dit?",
  // Band rows (components/ui/BandRow): the screen-reader sentence and the default summary for the arithmetic.
  band: {
    sr: (low: string, high: string, now: string) => `Je normaal over 28 dagen: ${low} tot ${high}. Nu ${now}.`,
    how: "Hoe is dit berekend?",
    srBalanced: (low: string, high: string, now: string) => `Garmins bereik voor in balans: ${low} tot ${high}. Nu ${now}.`,
    srSafe: (low: string, high: string, now: string) => `Veilig bereik: ${low} tot ${high}. Nu ${now}.`,
  },
};
