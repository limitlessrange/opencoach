// Strength progression coach (ADR 0015): Kracht page, exercise page, the Vandaag line. Informal Dutch ("je"). Word rule
// (docs/design/glossary-nl.md "Kracht", same in the app's StrengthDict): exercise names stay in English sentence case as
// in Garmin's exercise library ("Dumbbell bench press"), never half translated; a recorded session is a "training", the
// plan on the watch is a "workout" (Garmin's word), a piece of advice is a "voorstel" ("advies" is Vandaag's call);
// "herhalingen" and "sets" as on the watch, "3 × 12" as lifters write it. Codes arrive from the backend; every sentence is here.
const plural = (n: number, one: string, many: string) => (n === 1 ? one : many);
const trainingen = (n: number) => `${n} ${plural(n, "training", "trainingen")}`;

/** Exercise names: SDK category and exercise names, English sentence case in both languages (see the rule above). */
export const exerciseNames: Record<string, string> = {
  BENCH_PRESS: "Bench press",
  DUMBBELL_BENCH_PRESS: "Dumbbell bench press",
  INCLINE_DUMBBELL_BENCH_PRESS: "Incline dumbbell bench press",
  BARBELL_BENCH_PRESS: "Barbell bench press",
  SHOULDER_PRESS: "Shoulder press",
  DUMBBELL_SHOULDER_PRESS: "Dumbbell shoulder press",
  OVERHEAD_DUMBBELL_PRESS: "Overhead dumbbell press",
  ROW: "Row",
  DUMBBELL_ROW: "Dumbbell row",
  SEATED_CABLE_ROW: "Seated cable row",
  PULL_UP: "Pull-up",
  PULL_UP_ASSISTED: "Assisted pull-up",
  DEADLIFT: "Deadlift",
  ROMANIAN_DEADLIFT: "Romanian deadlift",
  SQUAT: "Squat",
  GOBLET_SQUAT: "Goblet squat",
  BARBELL_BACK_SQUAT: "Barbell back squat",
  LUNGE: "Lunge",
  WALKING_LUNGE: "Walking lunge",
  DUMBBELL_LUNGE: "Dumbbell lunge",
  CURL: "Curl",
  DUMBBELL_BICEPS_CURL: "Dumbbell biceps curl",
  TRICEPS_EXTENSION: "Triceps extension",
  LATERAL_RAISE: "Lateral raise",
  DUMBBELL_LATERAL_RAISE: "Dumbbell lateral raise",
  CALF_RAISE: "Calf raise",
  HIP_RAISE: "Hip raise",
  PLANK: "Plank",
  CRUNCH: "Crunch",
  FLYE: "Flye",
  SHRUG: "Shrug",
  PUSH_UP: "Push-up",
};

export const strength = {
  pageTitle: "Kracht",
  /** The deck while nothing is known (loading, error, empty). With data the deck is the answer: `lede`. */
  deck: "Wanneer het zwaarder kan, en welke workout op je horloge nog het oude gewicht heeft.",
  /** The so-what of the page: how many exercises can go heavier, then how many watch workouts to edit. */
  /** v4 lede: head 760 (how many can go heavier), tail 440 in the same ink (what to edit). Same words as the app. */
  ledeHead: (open: number) => `${open === 1 ? "1 oefening kan" : `${open} oefeningen kunnen`} zwaarder.`,
  ledeTail: (workouts: number) => (workouts > 0 ? ` Pas ${workouts} ${plural(workouts, "workout", "workouts")} aan in Garmin Connect.` : ""),
  /** W18: every open advice is a HOLD (common in WATCH weeks); same words as the app's ledeHold. */
  ledeHold: "Voor nu geen zwaarder gewicht.",
  ledeNone: "Je gewichten kloppen met je laatste trainingen.",
  door: "Kracht",
  doorSub: "Wanneer het zwaarder kan",
  doorOpen: (n: number) => (n === 1 ? "1 voorstel open" : `${n} voorstellen open`),
  doorNone: "Geen voorstel open",
  back: "Trainingen",
  loading: "Kracht laden…",
  loadError: "Kon je krachtgegevens niet laden. Probeer het zo nog eens.",
  retry: "Probeer opnieuw",
  changeServer: "Serveradres aanpassen",
  empty: "Nog geen krachttrainingen. Sets die je op je horloge opneemt verschijnen hier, met een voorstel zodra het zwaarder kan.",
  kg: (v: string) => `${v} kg`,
  exercise: exerciseNames,
  advice: {
    sectionTitle: "Voorstellen",
    none: "Geen voorstel open: je gewichten kloppen met je laatste trainingen.",
    /** Line 1 (ink2): what to do. */
    updateWorkout: (workout: string) => `Werk ‘${workout}’ bij`,
    addWeight: "Volgende keer zwaarder",
    /** HOLD (ADR 0016): the change line says to stay at the weight and why ("gevoelig", never "geblesseerd"). */
    hold: (kg: string, part: string | null) => (part ? `Blijf op ${kg} kg: ${part} is gevoelig` : `Blijf op ${kg} kg`),
    /** HOLD for the week (ADR 0020, reason WEEK_CAREFUL, no part). */
    holdWeek: (kg: string) => `Blijf op ${kg} kg: pas deze week op jezelf`,
    /** Line 2 (the read): the exercise and both weights. */
    change: (exercise: string, from: string, to: string) => `${exercise} ${from} → ${to} kg`,
    /** HOLD evidence: what you last lifted (not "gehaald": a hold is not a target to celebrate). */
    /** HOLD in one line (the Vandaag door), same words as the app: "Romanian deadlift: blijf op 30 kg". */
    holdPreview: (exercise: string, kg: string) => `${exercise}: blijf op ${kg} kg`,
    holdWhy: (sets: number, reps: number, kg: string) => `Laatst ${sets} × ${reps} met ${kg} kg`,
    targetReached: (sets: number, reps: number) => `${sets} × ${reps} gehaald`,
    liftedHeavier: (lifted: string, planned: string) => `Je tilde ${lifted} kg; je workout staat op ${planned} kg`,
    done: "Gedaan",
    /** #202: a workout you change in Garmin Connect is "Aangepast", not "Gedaan". */
    updated: "Aangepast",
    dismiss: "Negeren",
    doneFor: (exercise: string) => `Gedaan: ${exercise}`,
    updatedFor: (workout: string) => `Aangepast: ${workout}`,
    dismissFor: (exercise: string) => `Negeren: ${exercise}`,
    notSaved: "Niet opgeslagen",
    retry: "Opnieuw",
    notSavedSpoken: "Voorstel niet opgeslagen. Je kunt opnieuw proberen.",
  },
  /** ADR 0015 (2026-12-26): the decided suggestions, to put one back. */
  decided: {
    toggle: (n: number) => `Gedaan of genegeerd (${n})`,
    DONE: "Je tikte op Gedaan",
    UPDATED: "Je tikte op Aangepast",
    DISMISSED: "Je tikte op Negeren",
    putBack: "Terugzetten",
    putBackFor: (exercise: string) => `Terugzetten: ${exercise}`,
  },
  list: {
    title: "Oefeningen",
    label: "Oefeningen",
    sessions: trainingen,
    last: (date: string) => `laatst ${date}`,
    topSpoken: "zwaarste gewicht",
    adviceOpen: "voorstel open",
    bodyweight: "Eigen gewicht",
    trend: { UP: "gaat omhoog", FLAT: "gelijk", DOWN: "gaat omlaag", NOT_ENOUGH: "nog te weinig om te zien" } as Record<string, string>,
  },
  /** ADR 0015 K17 (B19). The unit stays with its number (no-break space); "geschat max", never "e1RM" or "1RM" (glossary). */
  pinned: { title: "Vastgezet" },
  pin: {
    toggle: "Vastzetten bovenaan Kracht",
    limit: "Je kunt 5 oefeningen vastzetten. Maak er eerst een los.",
  },
  e1rm: {
    value: (kg: string) => `geschat max ${kg} kg`,
    explain: "Geschat max: wat je volgens je beste set één keer zou kunnen tillen.",
  },
  recent: {
    /** The last five best sets of a pinned row, read aloud (one entry per training, oldest first). */
    spoken: (n: number, list: string) => `Laatste ${n} trainingen: ${list}.`,
    spokenOne: (list: string) => `Laatste training: ${list}.`,
  },
  exercisePage: {
    back: "Kracht",
    loading: "Oefening laden…",
    loadError: "Kon deze oefening niet laden. Probeer het zo nog eens.",
    notFoundTitle: "Oefening niet gevonden",
    notFound: "Van deze oefening zijn nog geen trainingen binnen. Misschien is hij nog niet gesynchroniseerd.",
    /** Under the title: the workout this exercise was last done in (the one to edit), or this line. */
    noWorkout: "Zonder workout op je horloge",
    topTitle: "Zwaarste gewicht",
    volumeTitle: "Volume",
    topTakeaway: (from: string, to: string) => `Van ${from} naar ${to} kg.`,
    topSteady: (kg: string) => `Steeds ${kg} kg.`,
    volumeTakeaway: (last: string) => `Laatste training: ${last} kg getild.`,
    planned: "in je workout",
    plannedSame: "in je workout: gelijk aan wat je tilde",
    tooFew: "Te weinig trainingen voor een lijn. Vanaf 3 trainingen in deze periode zie je het verloop.",
    since: (date: string) => `Sinds ${date}`,
    chartLabel: (what: string, span: string) => `${what}, ${span}`,
    topSpoken: (from: string, to: string, n: number) => `Zwaarste gewicht per training: van ${from} naar ${to} kg in ${trainingen(n)}`,
    volumeSpoken: (last: string, n: number) => `Volume per training: laatst ${last} kg, ${trainingen(n)}`,
    sessionsHeading: "Laatste trainingen",
    sessionRow: (date: string, kg: string | null, reps: number[]) => `${date} · ${kg === null ? "Eigen gewicht × " : `${kg} kg × `}${reps.join(", ")}`,
    reachedMark: "doel gehaald",
    advice: "Voorstel bij deze oefening",
  },
  settings: {
    title: "Herhalingen en sets",
    sourceLabel: "Nu in gebruik",
    source: {
      SAVED: "Door jou ingesteld",
      WORKOUT: "Uit je Garmin-workout",
      DEFAULT: "Standaard",
    } as Record<string, string>,
    repLow: "Herhalingen: minimaal",
    repHigh: "Herhalingen: doel",
    sets: "Sets",
    stepKg: "Stap omhoog (kg)",
    help: "Haalt elke werkset het doel, dan stellen we de stap omhoog voor.",
    save: "Opslaan",
    saving: "Opslaan…",
    saved: "Opgeslagen",
    reset: "Terug naar workout of standaard",
    errors: {
      repLow: "Minimaal: een geheel getal van 1 tot en met 50.",
      repHigh: "Doel: een geheel getal van 1 tot en met 50, minstens het minimum.",
      sets: "Sets: een geheel getal van 1 tot en met 10.",
      stepKg: "Stap omhoog: tussen 0,25 en 20 kg, in stappen van 0,25.",
    },
    notSaved: "Niet opgeslagen. Probeer opnieuw.",
    invalid: "De server vond deze waarden ongeldig. Controleer ze en probeer opnieuw.",
  },
  today: {
    /** The Vandaag door (same words as the app): "Kracht: 2 voorstellen" over the first change. */
    line: (n: number) => (n === 1 ? "Kracht: 1 voorstel" : `Kracht: ${n} voorstellen`),
    preview: (first: string, others: number) =>
      others === 0 ? first : `${first} en ${others} ${plural(others, "ander voorstel", "andere voorstellen")}`,
  },
};
