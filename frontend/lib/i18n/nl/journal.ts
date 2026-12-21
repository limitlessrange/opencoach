// Journal (sheet, check-in prompts, item catalogue, sentences). Informal Dutch ("je"), see docs/design/glossary-nl.md.
// Item ids are the contract (docs/adr/0010-journal-items.json); only the labels live here.
export const journal = {
  pageTitle: "Dagboek",
  back: "Vandaag",
  loading: "Je dagboek lezen…",
  loadError: "Kon je dagboek niet laden. Probeer het zo opnieuw.",
  dayLegend: "Dag",
  day: { today: "Vandaag", yesterday: "Gisteren" },
  groups: {
    RECOVERY_CARE: "Herstelzorg",
    LIFESTYLE: "Leefstijl",
    STRESS_MOOD: "Stress en stemming",
  },
  /** `name`: the chip; `inline`: inside a sentence ("Na sportmassage"). */
  items: {
    SPORTS_MASSAGE: { name: "Sportmassage", inline: "sportmassage" },
    SAUNA: { name: "Sauna", inline: "sauna" },
    STRETCHING: { name: "Stretchen of mobiliteit", inline: "stretchen" },
    PHYSIO: { name: "Fysio", inline: "fysio" },
    FOAM_ROLLING: { name: "Foam rollen", inline: "foam rollen" },
    COLD_EXPOSURE: { name: "Koude douche of ijsbad", inline: "een koude douche of ijsbad" },
    ALCOHOL: { name: "Alcohol", inline: "alcohol" },
    LATE_CAFFEINE: { name: "Cafeïne na 14:00", inline: "late cafeïne" },
    LATE_MEAL: { name: "Zware maaltijd laat", inline: "een late zware maaltijd" },
    SCREEN_IN_BED: { name: "Scherm in bed", inline: "schermgebruik in bed" },
    STRESSFUL_DAY: { name: "Stressvolle dag", inline: "een stressvolle dag" },
    TRAVEL: { name: "Reizen", inline: "reizen" },
    ILL: { name: "Ziek of ziek worden", inline: "ziekte" },
  },
  newDay: "Een nieuwe dag is begonnen; die staat nu in beeld.",
  idle: "Tik aan wat je deed. Het wordt direct opgeslagen; tik nogmaals om het te verwijderen.",
  saving: "Opslaan…",
  done: "Klaar",
  whenToday: "vandaag",
  whenYesterday: "gisteren",
  removed: (name: string, when: string) => `${name} van ${when} verwijderd.`,
  logged: (name: string, when: string) => `${name} genoteerd voor ${when}.`,
  updated: (name: string) => `${name} bijgewerkt.`,
  alreadyRemoved: (what: string) => `${what} was al verwijderd. Je ziet wat is opgeslagen.`,
  failure: {
    editKept: "Je keuze blijft staan; pas aan en probeer opnieuw.",
    tapNotSaved: "Je wijziging is niet opgeslagen. Tik nogmaals om het opnieuw te proberen.",
    unreachableEdit: (what: string) => `${what} is niet opgeslagen; je keuze blijft staan.`,
    notAccepted: (what: string, invalid: boolean, outcome: string) =>
      `${what} is niet geaccepteerd${invalid ? ": controleer de tijd en de lichaamsdelen" : ""}. ${outcome}`,
    couldNotSave: (what: string, edit: boolean, outcome: string) =>
      `Kon ${what.toLowerCase()} niet opslaan. ${edit ? "Je keuze blijft staan; probeer opnieuw." : outcome}`,
  },
  where: {
    button: "Waar? (optioneel)",
    wholeBody: "Hele lichaam",
    heading: (inline: string) => `Waar had je ${inline}?`,
  },
  detailsLabel: (name: string) => `${name}, details`,
  timeOptional: "Tijd (optioneel)",
  prompts: {
    whatWasIt: "Wat was het?",
    nap: "Dutje",
    other: "Iets anders",
    couldNotSave: "Kon dat niet opslaan.",
    notSaved: (base: string) => `${base} Je antwoord is niet opgeslagen; probeer opnieuw.`,
    logged: (name: string, addWhere: boolean) =>
      `${name} genoteerd.${addWhere ? " Voeg in het dagboek toe waar, als je wilt." : ""}`,
    nappedNoted: "Genoteerd als dutje.",
    otherNoted: "Genoteerd. Hier vragen we niet meer naar.",
  },
  text: {
    heartRateGap: (size: string, below: boolean) => `${size} bpm ${below ? "onder" : "boven"}`,
    heartRateClause: (gap: string) => `Hartslag ${gap} normaal voor dat moment.`,
    detailWithHr: (impact: string, gap: string) => `${impact}, hartslag ${gap} normaal`,
    question: (name: string, time: string, impact: string, hr: string | null) =>
      `${name} ${time} (${impact}). ${hr ? `${hr} ` : ""}Wat was het?`,
    stressful: "een stressvol moment om",
    relaxed: "heel ontspannen",
    earlier: (name: string) => `Gisteren: ${name}`,
  },
};
