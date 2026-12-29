import type { Dict } from "../nl";

const list = (items: string[]) => (items.length <= 1 ? items.join("") : `${items.slice(0, -1).join(", ")} and ${items[items.length - 1]}`);
const cap = (s: string) => (s === "" ? s : s.charAt(0).toUpperCase() + s.slice(1));
const nights = (n: number) => (n === 1 ? "day" : "days");

export const v2: Dict["v2"] = {
  callAdvice: "Today's call",
  wordScale: ["REST", "EASY", "NORMAL", "GO"],
  wordScaleA11y: (word, step, of) => `Call: ${word}, step ${step} of ${of}`,
  why: (score) => (score === null ? "Why: readiness and your last sleep" : `Why: readiness ${score} and your last sleep`),
  lastNight: "Your last sleep · against your usual",
  readout: { SLEEP: "Sleep", HRV: "HRV", RESTING_HR: "Resting HR", BODY_BATTERY: "Body Battery", LOAD: "Load" },
  unitScore: "score",
  unitAtWake: "at wake",
  unitA11y: { ms: "milliseconds", bpm: "beats per minute" },
  bands: {
    below: "below usual",
    slightlyBelow: "a bit below usual",
    within: "within usual",
    slightlyAbove: "a bit above usual",
    above: "above usual",
  },
  watZieJe: "What do you see?",
  notYetIn: "not in yet",
  readoutsExplain: (below, above, missing = []) => {
    const base = "Each line is 7 days, the dot is today. The band in the same colour is your usual over 28 days.";
    const verb = (xs: string[]) => (xs.length === 1 ? "is" : "are");
    let notice: string;
    if (below.length === 0 && above.length === 0) notice = "Today they are all inside that band.";
    else if (above.length === 0) notice = `${cap(list(below))} ${verb(below)} below that band today.`;
    else if (below.length === 0) notice = `${cap(list(above))} ${verb(above)} above that band today.`;
    else notice = `${cap(list(below))} ${verb(below)} below that band today, ${list(above)} above it.`;
    const pending =
      missing.length === 0 ? "" : ` Today's ${list(missing)} ${missing.length === 1 ? "is" : "are"} not in from Garmin yet; it arrives with a later sync.`;
    return `${base} ${notice}${pending}`;
  },
  yourMorning: "Your morning",
  showAll: "Show all",
  energyQuestion: "How much energy do you have?",
  energyWords: ["Empty", "Tired", "OK", "Fresh", "Full"],
  sinceShort: (weekday) => `since ${weekday}`,
  saveCheckIn: (n) => (n === 0 ? "Save check-in" : `Save check-in (${n} ${n === 1 ? "answer" : "answers"})`),
  all: "All",
  yesterdaySuffix: "(yesterday)",
  avgBpm: (bpm) => `avg ${bpm} bpm`,
  noRoute: "indoors, no route",
  noRouteLine: "Indoors: no route.",
  morningPending: (date) => `Your recovery appears here after the sync of ${date}.`,
  morningHrv: (size, lower) => `This morning: HRV ${size} ms ${lower ? "lower" : "higher"} than your 7-day average.`,
  morning2Tomorrow: "Morning 2 follows tomorrow.",
  body: "Body",
  journalLink: "Journal",
  spotsMarked: (n) => (n === 0 ? "Nothing marked" : `${n} ${n === 1 ? "spot" : "spots"} marked`),
  momentHeader: (yesterday) => `Journal · a moment from ${yesterday ? "yesterday" : "today"}`,
  momentFoot: "One tap saves it. Later, What works shows what it does.",
  readiness: "Readiness",
  ourScore: "Our score, not Garmin's",
  together: (score) => `Together ${score} of 100`,
  pointsOf: (points, max) => `${points} of ${max} points`,
  writtenSum: (score, parts, exact) => `${score} = ${parts} (${exact}, rounded)`,
  sumPart: { SLEEP: "sleep", HRV: "HRV", RESTING_HR: "resting HR", BODY_BATTERY: "Body Battery", LOAD: "load" },
  thresholds: { TAKE_IT_EASY: "Take it easy < 50", MODERATE: "Moderate 50–74", READY: "Ready ≥ 75" },
  bandRange: { TAKE_IT_EASY: "below 50", MODERATE: "50–74", READY: "75 or more" },
  ranges: { 7: "7 d", 28: "4 w", 90: "3 m", 365: "1 y" },
  rangesA11y: { 7: "7 days", 28: "4 weeks", 90: "3 months", 365: "1 year" },
  rangeLabel: "Period",
  yourNormal: (low, high) => `your usual ${low}–${high}`,
  tonight: (value) => `today ${value}`,
  sevenDayLine: "7-day average",
  nightMarks: "one day",
  todayMark: "today",
  bandKey: "your usual (28 d)",
  axisLower: "← lower",
  axisNone: "no difference",
  axisHigher: "higher →",
  normalLabel: "your usual",
  meanPill: (value) => `avg ${value}`,
  howTo: {
    title: "How to read a card",
    mean: "The black label is the average difference the morning after.",
    band: "The band is your normal swing. Clear is a difference that falls outside it and was seen often enough that chance is unlikely.",
    axis: "Left is lower than usual, right is higher. Whether that is good is said in words.",
    guard: "A link, not proof. A card only counts from 5 times.",
  },
  valence: { BETTER: "good sign", WORSE: "sign of strain", NONE: "no clear effect yet" },
  theMorningAfter: "the morning after",
  loggedAt: (time) => `logged ${time}`,
  logged: "logged",
  frequency: {
    title: "How often · last 5 weeks",
    times: (n) => `${n}×`,
    toWhatWorks: "→ What works",
    more: (n) => `${n} more ${n === 1 ? "time" : "times"}`,
    foot: "Each square is one day, today on the right. From 5 times, What works shows what it does.",
    empty: "Nothing logged in the last 5 weeks yet.",
    a11y: (name, n) => `${name}: ${n} of the last 35 days`,
    error: "How often could not be loaded.",
  },
  loading: "Loading",
  errorTitle: "Can't reach your server",
  errorCause: "Check that the server is running and that you are on the same network.",
  retry: "Try again",
  changeServer: "Change server address",
  stale: (time) => `Data from ${time}.`,
  warming: (n) => `About ${n} more ${nights(n)} until your usual is known.`,
  warmingCount: (have, of) => `${have} of ${of} days`,
  hrvChart: {
    section: "HRV · against your usual",
    title: "HRV",
    takeawayLowest: (value, span) => `Today ${value} ms, your lowest in ${span}.`,
    takeawayHighest: (value, span) => `Today ${value} ms, your highest in ${span}.`,
    takeawayBelow: (value) => `Today ${value} ms, below your usual.`,
    takeawayAbove: (value) => `Today ${value} ms, above your usual.`,
    takeawayWithin: (value) => `Today ${value} ms, within your usual.`,
    takeawayNone: "No HRV for today yet.",
    span: { 7: "7 days", 28: "4 weeks", 90: "3 months", 365: "a year" },
    see: (n) => [
      `Each dot is a day, the line the average of 7 days. ${n} ${nights(n)} shown.`,
      "The band in the same colour is your usual: your 28-day average, plus and minus your normal swing.",
      "Look at the big dot on the right: that is today, with its value in the black label.",
    ],
    a11y: (span, band, today) =>
      [`HRV, ${span}.`, band ? `Your usual ${band} milliseconds.` : null, today ? `Today ${today}.` : null].filter(Boolean).join(" "),
    empty: "No measurements in this period yet.",
    error: "The chart could not be loaded.",
  },
  multiples: {
    title: "14 days · against your usual",
    takeaway: (n) => (n === 0 ? "All three within your usual today." : `${n} of the 3 outside your usual today.`),
  },
};
