// Day details, the call's wording, check-in words, shared UI primitives. Informal Dutch ("je"), see docs/design/glossary-nl.md.
import type { FactorKey } from "@/lib/api";

// ADR 0048 §3 (R31): a server that does not answer is told in words for anyone, never "backend", never "draait hij"
const unreachableLong = "Kan de server niet bereiken.";

export const day = {
  pageTitle: "Dagdetails",
  unknownDate: "Onbekende datum",
  loading: { reading: "Je slaap wordt gelezen…" },
  readiness: "Gereedheid",
  dateUnavailable: "Die datum is niet beschikbaar.",
  loadFailed: "Het dashboard laden is niet gelukt. Probeer het zo opnieuw.",
  retry: "Probeer opnieuw",
  goToToday: "Naar vandaag",
  noGarminData: { before: "Nog geen Garmin-gegevens. Voeg je sleutel toe bij ", link: "Instellingen", after: "." },
  thatDay: "Die dag",
  noWorkouts: "Geen trainingen op die dag.",
  picker: { chooseDay: "Kies dag", previous: "Vorige dag", next: "Volgende dag" },

  // Body rows of "That day"
  body: {
    kind: { STIFF: "stijf", SORE: "spierpijn", PAIN: "pijn" },
    severity: { MILD: "licht", MODERATE: "matig", BAD: "ernstig" },
    answer: { BETTER: "beter", SAME: "hetzelfde", WORSE: "slechter", GONE: "weg" },
    nothingLogged: "Lichaam: niets vastgelegd voor deze dag",
    spotsLogged: (n: number) => `Lichaam: ${n} ${n === 1 ? "plek" : "plekken"} vastgelegd`,
    answered: (answer: string) => `Antwoord: ${answer}`,
    logOrChange: "Lichaam vastleggen of aanpassen",
  },

  // Metric rows
  metric: {
    soFarToday: (label: string) => label,
    learning: (days: number) => `Normaal opbouwen: ${days} van 4 dagen`,
    sofarAverage: (mean: string) => `7-daggemiddelde ${mean} (hele dagen)`,
    withinBalanced: (words: string) => `${words}, binnen je bereik in balans`,
    goodSign: ", een goed teken",
    strainSign: ", een teken van belasting",
    average: (mean: string) => `7-daggemiddelde ${mean}`,
    averages28: "28-daggemiddelden",
    average28: (mean: string) => `28-daggemiddelde ${mean}`,
    learning28: (days: number) => `28-daggemiddelde opbouwen: ${days} van 14 dagen`,
  },
  spark: {
    empty: "Niets vastgelegd in de afgelopen 7 dagen",
    label: (items: string) => `Laatste 7 dagen: ${items}`,
    noData: "geen gegevens",
    soFar: (text: string) => `${text} vandaag tot nu toe`,
  },
  goal: {
    valueText: (value: string, goal: string) => `${value} van ${goal} stappen`,
    text: (value: string, goal: string) => `${value} van ${goal}`,
  },

  // Metric groups
  groups: {
    lastNight: "Je laatste slaap",
    todaySoFar: "Vandaag tot nu toe",
    duringDay: "Overdag",
    noSleep: "Geen slaap vastgelegd.",
    noActivity: "Geen activiteit vastgelegd op deze dag.",
    sleepScore: "Slaapscore",
    sleepDuration: "Slaapduur",
    hrv: "HRV",
    restingHr: "Rusthartslag",
    bodyBatteryAtWake: "Body Battery bij ontwaken",
    steps: "Stappen",
    intensityMinutes: "Intensiteitsminuten",
    averageStress: "Gemiddelde stress",
    bodyBattery: "Body Battery",
    dashedLine: "Stippellijn: je 7-daggemiddelde.",
    dashedLineHollow: "Stippellijn: je 7-daggemiddelde. Open stip: vandaag tot nu toe.",
    quality: (label: string) => `Kwaliteit: ${label}`,
    sleepStages: "Slaapfases",
    deep: "Diep",
    light: "Licht",
    rem: "REM",
    awake: "Wakker",
    stressLevels: "Tijd per stressniveau",
    stressRest: "Rust",
    stressLow: "Laag",
    stressMedium: "Gemiddeld",
    stressHigh: "Hoog",
    weeklyAverage: "Weekgemiddelde",
    status: "Status",
    highest: "Hoogste",
    lowest: "Laagste",
    max: "Max",
    sleepNeed: (actual: string, usual: string | null) =>
      usual === null ? `Slaapbehoefte ${actual}` : `Slaapbehoefte ${actual} (normaal ${usual})`,
    runningTotals: "Lopende totalen. Ze groeien overdag en worden pas morgen beoordeeld.",
    stepsTowardGoal: "Stappen richting doel",
    intensityBreakdown: (moderate: string, vigorous: string) => `${moderate} matig, ${vigorous} intensief`,
    weeklyGoal: (goal: string) => `weekdoel ${goal}`,
    chargedDrainedSoFar: "opgeladen / verbruikt tot nu toe",
    chargedDrained: "opgeladen / verbruikt",
  },

  // Readiness card
  band: { READY: "Gereed", MODERATE: "Matig", TAKE_IT_EASY: "Rustig aan" },
  bandInstruction: {
    READY: "Een dag om hard te gaan.",
    MODERATE: "Een dag om te trainen, maar beheerst.",
    TAKE_IT_EASY: "Een dag voor herstel, mobiliteit of rust.",
  },
  factorShort: { SLEEP: "Slaap", HRV: "HRV", RESTING_HR: "Rusthartslag", BODY_BATTERY: "Body Battery", LOAD: "Belasting" },
  sleepFeedback: {
    sentence: (length: "LONG_AND" | "LONG_BUT" | "SHORT_BUT" | "SHORT_AND" | null, quality: string) => {
      switch (length) {
        case "LONG_AND":
          return `Lange slaap, ${quality}.`;
        case "LONG_BUT":
          return `Lange slaap, maar ${quality}.`;
        case "SHORT_BUT":
          return `Korte slaap, maar ${quality}.`;
        case "SHORT_AND":
          return `Korte slaap, ${quality}.`;
        default:
          return `Je slaap: ${quality}.`;
      }
    },
    quality: {
      HIGHLY_RECOVERING: "zeer herstellend",
      OPTIMAL_STRUCTURE: "een ideale opbouw",
      RECOVERING: "goed herstellend",
      DEEP: "veel diepe slaap",
      REFRESHING: "verfrissend",
      CONTINUOUS: "ononderbroken",
      CALM: "rustig",
      NOT_RESTORATIVE: "weinig herstellend",
      LIGHT: "vooral lichte slaap",
      NOT_REFRESHING: "niet verfrissend",
      DISCONTINUOUS: "onderbroken",
      RESTLESS: "onrustig",
      POOR_QUALITY: "van matige kwaliteit",
      POOR_STRUCTURE: "met een zwakke opbouw",
      NOT_ENOUGH_REM: "te weinig REM",
      TOO_MUCH_REM: "veel REM",
      NONRECOVERING: "niet herstellend",
    } as Record<string, string>,
    insight: {
      POSITIVE_ACCLIMATIZATION_IN_PROGRESS: "Je lichaam wende aan een nieuwe omgeving en dat ging goed.",
      NEGATIVE_ACCLIMATIZATION_IN_PROGRESS: "Wennen aan een nieuwe omgeving kostte je slaap wat.",
      POSITIVE_STRESSFUL_DAY: "Ondanks een drukke dag sliep je goed.",
      POSITIVE_RESTFUL_DAY: "Een rustige dag hielp je slaap.",
      POSITIVE_RESTFUL_EVENING: "Een rustige avond hielp je slaap.",
      POSITIVE_EXERCISE: "Je training hielp je slaap.",
      POSITIVE_DAILY_ACTIVITY: "Een actieve dag hielp je slaap.",
      POSITIVE_LATE_BED_TIME: "Je ging laat naar bed, maar sliep toch goed.",
      NEGATIVE_VERY_STRENUOUS_EXERCISE: "Een zeer zware training woog door op je slaap.",
      NEGATIVE_LATE_STRENUOUS_EXERCISE: "Een late, zware training woog door op je slaap.",
      NEGATIVE_STRENUOUS_EXERCISE: "Een zware training woog door op je slaap.",
      NEGATIVE_LATE_EXERCISE: "Een late training woog door op je slaap.",
      NEGATIVE_HIGHLY_STRESSFUL_DAY: "Een zeer stressvolle dag woog door op je slaap.",
      NEGATIVE_STRESSFUL_DAY: "Een stressvolle dag woog door op je slaap.",
      NEGATIVE_INACTIVE_DAY: "Een inactieve dag woog door op je slaap.",
      NEGATIVE_LATE_BED_TIME: "Laat naar bed gaan woog door op je slaap.",
    } as Record<string, string>,
  },
  trends: {
    summary: "Trends in woorden",
    note: "Laatste 30 dagen tegen de laatste 6 maanden. Stijgend of dalend is geen oordeel.",
    label: { RESTING_HR: "Rusthartslag", HRV: "HRV", SLEEP_SCORE: "Slaapscore", SLEEP_DURATION: "Slaapduur", BODY_BATTERY_AT_WAKE: "Body Battery bij ontwaken" } as Record<string, string>,
    direction: { UP: "stijgend", DOWN: "dalend", STABLE: "stabiel" },
    numbers: (recent: string, long: string) => `${recent} tegen ${long}`,
    notEnough: (n: number, min: number) => `nog te weinig gegevens (${n} van ${min} dagen)`,
  },
  rangeName: { SLEEP: "slaap", HRV: "HRV", RESTING_HR: "rusthartslag", BODY_BATTERY: "Body Battery", LOAD: "belasting" } as Record<FactorKey, string>,
  bands: {
    within: "binnen je normaal",
    lower: "lager dan normaal",
    higher: "hoger dan normaal",
    loadWithin: "binnen het veilige bereik",
    loadAbove: "boven het veilige bereik",
    loadBelow: "onder je normale belasting",
    window: " (28 d)",
    allWithin: "Alles binnen je normaal",
    warmingLine: (nights: number) => `Je normaal heeft nog ${nights} ${nights === 1 ? "dag" : "dagen"} nodig`,
    warming: (nights: number) => `je normaal heeft nog ${nights} ${nights === 1 ? "dag" : "dagen"} nodig`,
    explain: [
      "De balk toont je normale bereik: je gemiddelde van de laatste 28 dagen, plus en min je gewone schommeling. De regels onder \"Je laatste slaap\" vergelijken met de laatste 7 dagen.",
      "De stip is waar je vanochtend zat. Alleen de plek telt, kleur zegt hier niets over goed of slecht.",
      "Eén tik op een regel laat zien hoe het meetelt in de score.",
    ],
  },
  readinessExplain: [
    "Gereedheid is een score van 0 tot 100 uit je slaap, HRV, rusthartslag, Body Battery en belasting.",
    "Elke waarde telt mee tegen je eigen normaal, niet tegen die van een ander.",
    "Het is een hulpmiddel voor vandaag, geen oordeel over jou.",
  ],
  factorLabel: {
    SLEEP: "Slaapscore",
    HRV: "HRV",
    RESTING_HR: "Rusthartslag",
    BODY_BATTERY: "Body Battery bij ontwaken",
    LOAD: "Trainingsbelasting",
  },
  missing: {
    NO_DATA: "Niet vastgelegd",
    BASELINE_NOT_READY: "Normaal wordt opgebouwd",
    NOT_ENOUGH_HISTORY: "Heeft 28 dagen geschiedenis nodig",
    garminRange: "Garmin heeft je bereik nog niet bepaald.",
  },
  factorRef: {
    balanced: (low: string, upper: string) => `in balans ${low}–${upper} ms`,
    average7: (value: string) => `7-daggemiddelde ${value}`,
    safeUpTo: (value: string) => `veilig tot ${value}`,
  },
  insufficient: {
    noInputs: "Er zijn nog geen gegevens voor gereedheid.",
    onlyPercent: (have: string, need: string) => `Slechts ${have} van de invoer is beschikbaar (${need} nodig).`,
    needCore: "Voor een score zijn slaap of HRV nodig.",
    noCallToday: "Geen advies vandaag.",
    noCallDay: "Geen advies voor deze dag.",
    loadRatio: (value: string) => `belastingsratio ${value}`,
  },
  scoring: {
    summary: "Zo is dit berekend",
    coverage: (percent: string) => `Dekking ${percent}.`,
    rebalanced: (list: string, count: number) => `Gewichten herverdeeld: ${list} ${count === 1 ? "ontbreekt" : "ontbreken"}.`,
    score: (score: string) => `score ${score}`,
    arithmetic: (score: string, weight: string, before: string | null, contribution: string) =>
      `score ${score} × gewicht ${weight}%${before === null ? "" : ` (${before}% voor herverdeling)`} = ${contribution}`,
    srReadiness: " gereedheid, van de 100",
    contributions: "Bijdragen aan de gereedheidsscore van 100",
    outOf: (max: string) => `van ${max}`,
  },

  // Your morning
  morning: {
    title: "Jouw ochtend",
    question: "Hoe is je energie vandaag?",
    notAnswered: "Niet beantwoord",
    energy: (n: number) => `Energie ${n}`,
    saved: (time: string) => `opgeslagen ${time}`,
    edit: "Aanpassen",
    checkinSaved: "Check-in opgeslagen.",
    agreement: {
      YOU_HIGHER: "je voelt je beter dan Garmin denkt",
      YOU_LOWER: "je voelt je slechter dan Garmin denkt",
      SAME: "jij en Garmin zijn het eens",
    },
    you: (energy: number) => `Jij ${energy}/5`,
    noGarminCall: (you: string) => `${you}. Garmin heeft vandaag geen gereedheidsadvies om mee te vergelijken.`,
    withScore: (you: string, score: number) => `${you}, gereedheid ${score}.`,
    withAgreement: (you: string, score: number, agreement: string) => `${you}, gereedheid ${score}: ${agreement}.`,
    saveUnreachable: "Kan de server niet bereiken. Je antwoorden staan er nog; probeer het zo nog eens.",
    saveRejected: "Opslaan mislukt: de waarden zijn niet geaccepteerd. Laad de pagina opnieuw en probeer het nog eens.",
    saveFailed: "Je check-in opslaan is niet gelukt. Je antwoorden staan er nog; probeer opnieuw.",
    saving: "Opslaan…",
    tryAgain: "Probeer opnieuw",
    saveChanges: "Wijzigingen opslaan",
    saveCheckin: "Check-in opslaan",
    legend: "Energie, van 1 uitgeput tot 5 vol energie",
    drained: "Uitgeput",
    fullOfEnergy: "Vol energie",
    cancel: "Annuleren",
    pickFirst: "Kies eerst je energie.",
    building: (checkins: number, days: number) => `De vergelijking groeit naarmate je incheckt: ${checkins} van ${days} dagen tot nu toe.`,
    stripSummary: "Laatste 14 ochtenden: jij vs Garmin",
    stripCaption: "Je energie en Garmin-gereedheid, laatste 14 dagen",
    series: "Reeks",
    you2: "Jij",
    readinessRow: "Gereedheid",
    noCheckin: "Geen check-in",
    noCall: "Geen advies",
    gaps: "Lege plekken: geen check-in of geen gereedheidsadvies.",
  },

  // The call (lib/call.ts)
  call: {
    todaysCall: "Advies voor vandaag",
    line: {
      GO: "Een goede dag om hard te trainen.",
      NORMAL: "Train zoals gepland.",
      EASY: "Beweeg vandaag, maar hou het rustig.",
      REST: "Neem een rustdag.",
      insufficient: "Nog niet genoeg gegevens voor een advies.",
    },
    short: { GO: "Goed om te gaan", NORMAL: "Gewone dag", EASY: "Rustige dag", REST: "Rustdag", none: "Nog geen advies" },
    sleepDuration: (size: string | null, short: boolean) =>
      size === null ? "Je sliep te kort" : `Je sliep ${size} ${short ? "te kort" : "te lang"}`,
    sleepAgainst: (value: string, usual: string) => ` (${value} tegenover je normale ${usual})`,
    against: (value: string, usual: string) => ` (${value} tegenover ${usual})`,
    hrv: (size: string | null, below: boolean) =>
      size === null ? "HRV was lager dan normaal" : `HRV was ${size} ${below ? "lager" : "hoger"} dan normaal`,
    restingHr: (size: string | null, below: boolean) =>
      size === null
        ? "Rusthartslag was hoger dan normaal"
        : `Rusthartslag was ${size} ${below ? "lager" : "hoger"} dan normaal`,
    sleepScore: (size: string | null, below: boolean) =>
      size === null ? "Slaapscore was lager dan normaal" : `Slaapscore was ${size} ${below ? "lager" : "hoger"} dan normaal`,
    bodyBatteryAtWake: (size: string | null, below: boolean) =>
      size === null
        ? "Body Battery bij ontwaken was lager dan normaal"
        : `Body Battery bij ontwaken was ${size} ${below ? "lager" : "hoger"} dan normaal`,
    recoverySign: "Een herstelsignaal wijkt af van normaal",
    part: "lichaam",
    complaintState: (kind: "PAIN" | "STIFF" | "SORE", severity: "BAD" | "MILD" | "OTHER", still: boolean): string => {
      const nog = still ? "nog " : "";
      if (kind === "PAIN") return `doet ${nog}${severity === "BAD" ? "veel " : severity === "MILD" ? "een beetje " : ""}pijn`;
      if (kind === "SORE") return `heeft ${nog}${severity === "BAD" ? "veel " : severity === "MILD" ? "een beetje " : ""}spierpijn`;
      return `is ${nog}${severity === "BAD" ? "erg " : severity === "MILD" ? "een beetje " : ""}stijf`;
    },
    complaintLead: (part: string, state: string, worse: boolean) => `Je ${part} ${state}${worse ? ", en het is erger geworden" : ""}`,
    since: (when: string) => `sinds ${when}`,
    sinceToday: "vandaag",
    hardLead: (what: string) => `Je ${what} van gisteren was een zware sessie`,
    session: "training",
    aerobic: (value: string) => `aeroob trainingseffect ${value}`,
    anaerobic: (value: string) => `anaeroob trainingseffect ${value}`,
    loadHigh: "Je trainingsbelasting was de laatste tijd hoog",
    loadHighRest: (ratio: string, safe: string) => ` (${ratio} keer je normale, veilig tot ${safe})`,
    energyLow: "Je gaf aan dat je energie laag is",
    energyLowRest: (n: string) => ` (${n} van 5)`,
    bandWord: { READY: "hoog", MODERATE: "matig", TAKE_IT_EASY: "laag" },
    readiness: (word: string | null, score: string | null) =>
      word !== null && score !== null
        ? `Gereedheid is ${word} (${score})`
        : score !== null
          ? `Gereedheid is ${score}`
          : word !== null
            ? `Gereedheid is ${word}`
            : "Gereedheid is beschikbaar",
    readinessEasing: ", dus bewegen is prima; zware inspanning kan wachten",
    allInLine: "Je herstelsignalen zijn zoals normaal",
    restPaidOff: "Rust nemen heeft gewerkt: je bent weer op niveau",
    restPaidOffRest: (score: string) => ` (gereedheid ${score})`,
  },

  // Errors (lib/errors.ts) and API messages (lib/api.ts)
  errors: { unreachable: unreachableLong, hint: "Probeer het zo nog eens." },
  api: {
    networkError: "Netwerkfout",
    requestFailed: (status: number) => `Verzoek mislukt (${status})`,
    unexpected: (status: number) => `Onverwacht antwoord (${status})`,
    invalidResponse: "Ongeldig antwoord",
    syncDisabled: "Synchroniseren staat uit.",
    unreachableRunning: "Kan de server niet bereiken. Probeer het zo nog eens.",
    blocked: "Het verzoek is geblokkeerd. Laad de pagina opnieuw en probeer het nog eens.",
    invalidFormat: "Deze sleutel heeft een ongeldig formaat: gebruik 1 tot 512 tekens zonder spaties of stuurtekens.",
    managedByEnvironment: "De sleutel wordt beheerd via de omgevingsvariabele GARMIN_PERSONAL_API_KEY en kan hier niet worden aangepast.",
    keyRejected: "Garmin heeft deze sleutel geweigerd",
    garminUnreachable: "Garmin was niet bereikbaar, de sleutel is niet opgeslagen",
  },

  // Open-set enums from Garmin: known values get a Dutch name, the rest is humanised
  labels: { EXCELLENT: "Uitstekend", GOOD: "Goed", FAIR: "Redelijk", POOR: "Matig" } as Record<string, string>,
  codes: {
    HRV: "HRV",
    VO2_MAX: "VO2 max",
    VO2MAX: "VO2 max",
    Vo2max: "VO2 max",
    BODY_BATTERY: "Body Battery",
    SCHEDULED: "Gepland",
    MANUAL: "Handmatig",
    STARTUP: "Opstart",
    RUNNING: "Bezig",
    SUCCESS: "Gelukt",
    SUCCEEDED: "Gelukt",
    FAILED: "Mislukt",
    BALANCED: "In balans",
    UNBALANCED: "Uit balans",
    LOW: "Laag",
    POOR: "Matig",
    NONE: "Geen",
    SLEEP: "Slaap",
    STRESS: "Stress",
    STEPS: "Stappen",
    // Garmin training effect labels (open set; anything unlisted falls back to the humanised code)
    RECOVERY: "Herstel",
    BASE: "Basis",
    TEMPO: "Tempo",
    THRESHOLD: "Drempel",
    ANAEROBIC_CAPACITY: "Anaerobe capaciteit",
    SPRINT: "Sprint",
    MAINTAINING: "Onderhouden",
    IMPROVING: "Verbeteren",
    HIGHLY_IMPROVING: "Sterk verbeteren",
    OVERREACHING: "Overbelasting",
    NO_BENEFIT: "Geen effect",
  } as Record<string, string>,

  // UI primitives
  ui: { times: (on: number, n: number) => `${on} van ${n} keer` },
};
