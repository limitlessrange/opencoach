// Pain-aware coach (ADR 0016): "Wat helpt" on the spot page, the exercise page, "Voor je lichaam" on Kracht. Informal
// Dutch ("je"). Word rules: docs/design/glossary-nl.md "Oefeningen". Exercise names stay English (curated data, never
// translated); roles are Rekken / Losmaken / Kracht; "gevoelig", never "geblesseerd"; the physio line is the only
// medical sentence and never a diagnosis (P1). Codes arrive from the backend; every sentence is here.
export const coach = {
  spot: {
    title: "Wat helpt",
    sub: "algemene oefeningen",
    loading: "Wat helpt laden…",
    loadError: "Kon de oefeningen niet laden. Probeer het zo nog eens.",
    retry: "Opnieuw",
    mode: {
      STRETCH: "Rek en beweeg dit gebied",
      GENTLE: "Rustig bewegen, niets forceren",
      REST: "Laat dit rusten",
    } as Record<string, string>,
    physio: "Laat het nakijken als het blijft",
    listLabel: "Oefeningen voor dit gebied",
    strongerTitle: "Sterker maken",
    strongerLabel: "Oefeningen om dit gebied sterker te maken",
    /** The held weights as ONE row to Kracht (ADR 0016 section 7): head, then "Romanian deadlift 30 kg · Goblet squat 16 kg". */
    heldHead: "Kracht: voor nu niet zwaarder",
    heldItem: (exercise: string, kg: string) => `${exercise} ${kg}\u00a0kg`,
  },
  role: { STRETCH: "Rekken", MOBILITY: "Losmaken", STRENGTH: "Kracht" } as Record<string, string>,
  row: {
    /** One toggle button (aria-pressed): tap = done, tap again = not done (a mis-tap would otherwise write the journal). */
    done: "Gedaan",
    doneFor: (exercise: string) => `Gedaan: ${exercise}`,
    notSaved: "Niet opgeslagen",
    retry: "Opnieuw",
    notSavedSpoken: "Niet opgeslagen. Je kunt opnieuw proberen.",
  },
  page: {
    title: "Oefening",
    back: "Vandaag",
    loading: "Oefening laden…",
    loadError: "Kon deze oefening niet laden. Probeer het zo nog eens.",
    retry: "Probeer opnieuw",
    changeServer: "Serveradres aanpassen",
    notFoundTitle: "Oefening niet gevonden",
    notFound: "Deze oefening bestaat niet (meer) in de bibliotheek.",
    steps: "Zo doe je het",
    muscles: "Spieren",
    /** "Hamstrings · ook kuiten". */
    muscleLine: (primary: string, secondary: string) => (secondary ? `${primary} · ook ${secondary}` : primary),
    /** Hidden when the library says null: upstream null is "not stated", not "nothing needed" (Hamstring Stretch needs a strap). */
    equipment: "Materiaal",
    garmin: "In Garmin",
    photoOf: (name: string, n: number, total: number) => `${name}, foto ${n} van ${total}`,
  },
  /** The body map's plain words for the library's muscle groups (free-exercise-db names). */
  /** The body map's words (lib/i18n/nl/home.ts) in running text, so "Bovenrug" on a spot meets "bovenrug" here. */
  muscle: {
    abdominals: "buikspieren",
    abductors: "zijkant heup",
    adductors: "lies",
    biceps: "biceps",
    calves: "kuiten",
    chest: "borst",
    forearms: "onderarmen",
    glutes: "billen",
    hamstrings: "hamstrings",
    lats: "zijkant rug",
    "lower back": "onderrug",
    "middle back": "bovenrug",
    neck: "nek",
    quadriceps: "quads",
    shoulders: "schouders",
    traps: "bovenkant schouders",
    triceps: "triceps",
  } as Record<string, string>,
  equipmentWord: {
    bands: "Band",
    "body only": "Eigen gewicht",
    cable: "Kabel",
    dumbbell: "Dumbbell",
    "exercise ball": "Fitnessbal",
    "foam roll": "Foamroller",
    kettlebells: "Kettlebell",
    /** "other" is a strap, a pole, a chair: the steps name it. */
    other: "Zie de stappen",
  } as Record<string, string>,
  body: {
    title: "Voor je lichaam",
    sub: "plekken die je meldde",
    label: "Plekken met oefeningen",
    /** Line 2 of a row: the mode, then how many exercises wait on the spot page. */
    mode: { STRETCH: "Rek en beweeg", GENTLE: "Rustig bewegen", REST: "Laat rusten" } as Record<string, string>,
    count: (n: number) => (n === 1 ? "1 oefening" : `${n} oefeningen`),
  },
};
