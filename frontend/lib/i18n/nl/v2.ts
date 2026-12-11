// Words of design v2 "Instrument" (docs/design/v2/system.md §7, §9 and the final mockups; same copy as the iOS app's
// V2Dict). Informal Dutch ("je"), neutral band words, never a grade. See docs/design/glossary-nl.md.
import type { CallLevel } from "@/lib/api";

const list = (items: string[]) => (items.length <= 1 ? items.join("") : `${items.slice(0, -1).join(", ")} en ${items[items.length - 1]}`);
const cap = (s: string) => (s === "" ? s : s.charAt(0).toUpperCase() + s.slice(1));
const nights = (n: number) => (n === 1 ? "dag" : "dagen");

export const v2 = {
  callAdvice: "Advies voor vandaag",
  /** Word scale order: REST, EASY, NORMAL, GO (the call's short words, `day.call.short`). */
  wordScale: ["REST", "EASY", "NORMAL", "GO"] as CallLevel[],
  wordScaleA11y: (word: string, step: number, of: number) => `Advies: ${word}, stap ${step} van ${of}`,
  why: (score: string | null) => (score === null ? "Waarom: gereedheid en je laatste slaap" : `Waarom: gereedheid ${score} en je laatste slaap`),
  hardBold: (type: string) => `${type} gisteren`,
  hardRest: " was een zware sessie",
  lastNight: "Je laatste slaap · tegen je normaal",
  readout: { SLEEP: "Slaap", HRV: "HRV", RESTING_HR: "Rusthartslag", BODY_BATTERY: "Body Battery", LOAD: "Belasting" },
  unitScore: "score",
  unitAtWake: "bij wakker",
  unitA11y: { ms: "milliseconden", bpm: "slagen per minuut" },
  bands: {
    below: "onder normaal",
    slightlyBelow: "iets onder normaal",
    within: "binnen normaal",
    slightlyAbove: "iets boven normaal",
    above: "boven normaal",
  },
  watZieJe: "Wat zie je?",
  notYetIn: "nog niet binnen",
  readoutsExplain: (below: string[], above: string[], missing: string[] = []) => {
    const base = "Elke lijn is 7 dagen, de stip is vandaag. De baan in dezelfde kleur is jouw normaal over 28 dagen.";
    const verb = (xs: string[]) => (xs.length === 1 ? "ligt" : "liggen");
    let notice: string;
    if (below.length === 0 && above.length === 0) notice = "Vandaag liggen ze allemaal binnen die baan.";
    else if (above.length === 0) notice = `${cap(list(below))} ${verb(below)} vandaag onder die baan.`;
    else if (below.length === 0) notice = `${cap(list(above))} ${verb(above)} vandaag boven die baan.`;
    else notice = `${cap(list(below))} ${verb(below)} vandaag onder die baan, ${list(above)} erboven.`;
    const pending =
      missing.length === 0
        ? ""
        : ` ${cap(list(missing))} van vandaag ${missing.length === 1 ? "is" : "zijn"} nog niet binnen van Garmin; dat komt bij een volgende synchronisatie.`;
    return `${base} ${notice}${pending}`;
  },
  yourMorning: "Jouw ochtend",
  showAll: "Alles tonen",
  energyQuestion: "Hoeveel energie heb je?",
  energyWords: ["Leeg", "Moe", "Oké", "Fris", "Vol"],
  sinceShort: (weekday: string) => `sinds ${weekday}`,
  saveCheckIn: (n: number) => (n === 0 ? "Check-in opslaan" : `Check-in opslaan (${n} ${n === 1 ? "antwoord" : "antwoorden"})`),
  lastWorkout: "Laatste training",
  all: "Alle",
  yesterdaySuffix: "(gisteren)",
  avgBpm: (bpm: string) => `gem. ${bpm} bpm`,
  noRoute: "binnen, geen route",
  noRouteLine: "Binnen gespeeld: geen route.",
  morningPending: (date: string) => `Je herstel verschijnt hier na de synchronisatie van ${date}.`,
  morningHrv: (size: string, lower: boolean) => `Vanochtend: HRV ${size} ms ${lower ? "lager" : "hoger"} dan je 7-daggemiddelde.`,
  morning2Tomorrow: "Ochtend 2 volgt morgen.",
  body: "Lichaam",
  journalLink: "Dagboek",
  spotsMarked: (n: number) => (n === 0 ? "Niets gemarkeerd" : `${n} ${n === 1 ? "plek" : "plekken"} gemarkeerd`),
  momentHeader: (yesterday: boolean) => `Dagboek · een moment van ${yesterday ? "gisteren" : "vandaag"}`,
  momentFoot: "Eén tik bewaart het. Later zie je in Wat werkt wat het doet.",
  readiness: "Gereedheid",
  ourScore: "Onze score, niet die van Garmin",
  together: (score: string) => `Samen ${score} van 100`,
  pointsOf: (points: string, max: string) => `${points} van ${max} punten`,
  writtenSum: (score: string, parts: string, exact: string) => `${score} = ${parts} (${exact}, afgerond)`,
  sumPart: { SLEEP: "slaap", HRV: "HRV", RESTING_HR: "rusthartslag", BODY_BATTERY: "Body Battery", LOAD: "belasting" },
  thresholds: { TAKE_IT_EASY: "Rustig aan < 50", MODERATE: "Matig 50–74", READY: "Gereed ≥ 75" },
  bandRange: { TAKE_IT_EASY: "onder 50", MODERATE: "50–74", READY: "75 of meer" },
  ranges: { 7: "7 d", 28: "4 w", 90: "3 m", 365: "1 j" } as Record<7 | 28 | 90 | 365, string>,
  rangesA11y: { 7: "7 dagen", 28: "4 weken", 90: "3 maanden", 365: "1 jaar" } as Record<7 | 28 | 90 | 365, string>,
  rangeLabel: "Periode",
  yourNormal: (low: string, high: string) => `jouw normaal ${low}–${high}`,
  tonight: (value: string) => `vandaag ${value}`,
  sevenDayLine: "7-daags gemiddelde",
  nightMarks: "een dag",
  todayMark: "vandaag",
  bandKey: "jouw normaal (28 d)",
  axisLower: "← lager",
  axisNone: "geen verschil",
  axisHigher: "hoger →",
  normalLabel: "je normaal",
  meanPill: (value: string) => `gem. ${value}`,
  howTo: {
    title: "Zo lees je een kaart",
    mean: "Het zwarte label is het gemiddelde verschil de ochtend erna.",
    band: "De baan in dezelfde kleur is je normaal: binnen die baan is er geen duidelijk verschil.",
    axis: "Links is lager dan normaal, rechts hoger. Wat goed is, staat er in woorden bij.",
    guard: "Een verband, geen bewijs. Een kaart telt pas vanaf 5 keer.",
  },
  valence: { BETTER: "goed teken", WORSE: "teken van belasting", NONE: "nog geen duidelijk effect" },
  theMorningAfter: "de ochtend erna",
  loggedAt: (time: string) => `gelogd ${time}`,
  logged: "gelogd",
  frequency: {
    title: "Hoe vaak · laatste 5 weken",
    times: (n: number) => `${n}×`,
    toWhatWorks: "→ Wat werkt",
    more: (n: number) => `nog ${n} keer`,
    foot: "Elk vakje is één dag, rechts is vandaag. Vanaf 5 keer zie je in Wat werkt wat het doet.",
    empty: "Nog niets genoteerd in de laatste 5 weken.",
    a11y: (name: string, n: number) => `${name}: ${n} van de laatste 35 dagen`,
    error: "Hoe vaak kon niet worden geladen.",
  },
  loading: "Laden",
  errorTitle: "Kan je server niet bereiken",
  errorCause: "Controleer of de server draait en of je op hetzelfde netwerk zit.",
  retry: "Probeer opnieuw",
  changeServer: "Serveradres aanpassen",
  stale: (time: string) => `Gegevens van ${time}.`,
  warming: (n: number) => `Nog ongeveer ${n} ${nights(n)} tot je normaal bekend is.`,
  warmingCount: (have: number, of: number) => `${have} van ${of} dagen`,
  hrvChart: {
    section: "HRV · tegen je normaal",
    title: "HRV",
    takeawayLowest: (value: string, span: string) => `Vandaag ${value} ms, je laagste in ${span}.`,
    takeawayHighest: (value: string, span: string) => `Vandaag ${value} ms, je hoogste in ${span}.`,
    takeawayBelow: (value: string) => `Vandaag ${value} ms, onder je normaal.`,
    takeawayAbove: (value: string) => `Vandaag ${value} ms, boven je normaal.`,
    takeawayWithin: (value: string) => `Vandaag ${value} ms, binnen je normaal.`,
    takeawayNone: "Nog geen HRV voor vandaag.",
    span: { 7: "7 dagen", 28: "4 weken", 90: "3 maanden", 365: "een jaar" } as Record<7 | 28 | 90 | 365, string>,
    see: (n: number) => [
      `Elke stip is een dag, de lijn het gemiddelde van 7 dagen. ${n} ${nights(n)} in beeld.`,
      "De baan in dezelfde kleur is jouw normaal: je gemiddelde over 28 dagen, plus en min je gewone schommeling.",
      "Let op de grote stip rechts: dat is vandaag, met de waarde in het zwarte label.",
    ],
    a11y: (span: string, band: string | null, today: string | null) =>
      [`HRV, ${span}.`, band ? `Jouw normaal ${band} milliseconden.` : null, today ? `Vandaag ${today}.` : null].filter(Boolean).join(" "),
    empty: "Nog geen metingen in deze periode.",
    error: "De grafiek kon niet worden geladen.",
  },
  multiples: {
    title: "14 dagen · tegen je normaal",
    takeaway: (n: number) => (n === 0 ? "Alle drie binnen je normaal vandaag." : `${n} van de 3 buiten je normaal vandaag.`),
  },
};
