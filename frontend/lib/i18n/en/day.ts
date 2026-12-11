import type { Dict } from "../nl";

export const day: Dict["day"] = {
  pageTitle: "Day details",
  unknownDate: "Unknown date",
  loading: { reading: "Reading your sleep…" },
  readiness: "Readiness",
  dateUnavailable: "That date isn't available.",
  loadFailed: "Could not load the dashboard. Try again in a moment.",
  retry: "Retry",
  goToToday: "Go to today",
  noGarminData: { before: "No Garmin data yet. Add your key in ", link: "Settings", after: "." },
  thatDay: "That day",
  noWorkouts: "No workouts that day.",
  picker: { chooseDay: "Choose day", previous: "Previous day", next: "Next day" },

  body: {
    kind: { STIFF: "stiff", SORE: "sore", PAIN: "pain" },
    severity: { MILD: "mild", MODERATE: "moderate", BAD: "bad" },
    answer: { BETTER: "better", SAME: "the same", WORSE: "worse", GONE: "gone" },
    nothingLogged: "Body: nothing logged for this day",
    spotsLogged: (n) => `Body: ${n} ${n === 1 ? "spot" : "spots"} logged`,
    answered: (answer) => `Answered: ${answer}`,
    logOrChange: "Log or change your body",
  },

  metric: {
    soFarToday: (label) => `${label}, so far today`,
    learning: (days) => `Learning your normal: ${days} of 4 days`,
    sofarAverage: (mean) => `7-day average ${mean} (full days)`,
    withinBalanced: (words) => `${words}, within your balanced range`,
    goodSign: ", a good sign",
    strainSign: ", a strain sign",
    average: (mean) => `7-day average ${mean}`,
    averages28: "28-day averages",
    average28: (mean) => `28-day average ${mean}`,
    learning28: (days) => `Learning your 28-day average: ${days} of 14 days`,
  },
  spark: {
    empty: "Nothing recorded in the last 7 days",
    label: (items) => `Last 7 days: ${items}`,
    noData: "no data",
    soFar: (text) => `${text} so far today`,
  },
  goal: {
    valueText: (value, goal) => `${value} of ${goal} steps`,
    text: (value, goal) => `${value} of ${goal}`,
  },

  groups: {
    lastNight: "Your last sleep",
    todaySoFar: "Today so far",
    duringDay: "During the day",
    noSleep: "No sleep was recorded.",
    noActivity: "No activity was recorded on this day.",
    sleepScore: "Sleep score",
    sleepDuration: "Sleep duration",
    hrv: "HRV",
    restingHr: "Resting heart rate",
    bodyBatteryAtWake: "Body Battery at wake",
    steps: "Steps",
    intensityMinutes: "Intensity minutes",
    averageStress: "Average stress",
    bodyBattery: "Body Battery",
    dashedLine: "Dashed line: your 7-day average.",
    dashedLineHollow: "Dashed line: your 7-day average. Hollow dot: today so far.",
    quality: (label) => `Quality: ${label}`,
    sleepStages: "Sleep stages",
    deep: "Deep",
    light: "Light",
    rem: "REM",
    awake: "Awake",
    stressLevels: "Time in stress levels",
    stressRest: "Rest",
    stressLow: "Low",
    stressMedium: "Medium",
    stressHigh: "High",
    weeklyAverage: "Weekly average",
    status: "Status",
    highest: "Highest",
    lowest: "Lowest",
    max: "Max",
    sleepNeed: (actual, usual) => (usual === null ? `Sleep need ${actual}` : `Sleep need ${actual} (usually ${usual})`),
    runningTotals: "Running totals. They grow during the day and aren't judged until tomorrow.",
    stepsTowardGoal: "Steps toward goal",
    intensityBreakdown: (moderate, vigorous) => `${moderate} moderate, ${vigorous} vigorous`,
    weeklyGoal: (goal) => `weekly goal ${goal}`,
    chargedDrainedSoFar: "charged / drained so far",
    chargedDrained: "charged / drained",
  },

  band: { READY: "Ready", MODERATE: "Moderate", TAKE_IT_EASY: "Take it easy" },
  bandInstruction: {
    READY: "A day to go hard.",
    MODERATE: "A day to train, but controlled.",
    TAKE_IT_EASY: "A day for recovery, mobility or rest.",
  },
  factorShort: { SLEEP: "Sleep", HRV: "HRV", RESTING_HR: "Resting HR", BODY_BATTERY: "Body Battery", LOAD: "Load" },
  sleepFeedback: {
    sentence: (length, quality) => {
      switch (length) {
        case "LONG_AND":
          return `Long sleep, ${quality}.`;
        case "LONG_BUT":
          return `Long sleep, but ${quality}.`;
        case "SHORT_BUT":
          return `Short sleep, but ${quality}.`;
        case "SHORT_AND":
          return `Short sleep, ${quality}.`;
        default:
          return `Your sleep: ${quality}.`;
      }
    },
    quality: {
      HIGHLY_RECOVERING: "highly recovering",
      OPTIMAL_STRUCTURE: "an ideal structure",
      RECOVERING: "recovering well",
      DEEP: "a lot of deep sleep",
      REFRESHING: "refreshing",
      CONTINUOUS: "uninterrupted",
      CALM: "calm",
      NOT_RESTORATIVE: "not very restorative",
      LIGHT: "mostly light sleep",
      NOT_REFRESHING: "not refreshing",
      DISCONTINUOUS: "interrupted",
      RESTLESS: "restless",
      POOR_QUALITY: "of poor quality",
      POOR_STRUCTURE: "with a weak structure",
      NOT_ENOUGH_REM: "too little REM",
      TOO_MUCH_REM: "a lot of REM",
      NONRECOVERING: "not recovering",
    },
    insight: {
      POSITIVE_ACCLIMATIZATION_IN_PROGRESS: "Your body was getting used to a new environment, and it went well.",
      NEGATIVE_ACCLIMATIZATION_IN_PROGRESS: "Getting used to a new environment cost some sleep.",
      POSITIVE_STRESSFUL_DAY: "You slept well despite a busy day.",
      POSITIVE_RESTFUL_DAY: "A restful day helped your sleep.",
      POSITIVE_RESTFUL_EVENING: "A restful evening helped your sleep.",
      POSITIVE_EXERCISE: "Your workout helped your sleep.",
      POSITIVE_DAILY_ACTIVITY: "An active day helped your sleep.",
      POSITIVE_LATE_BED_TIME: "You went to bed late but still slept well.",
      NEGATIVE_VERY_STRENUOUS_EXERCISE: "A very strenuous workout weighed on your sleep.",
      NEGATIVE_LATE_STRENUOUS_EXERCISE: "A late, strenuous workout weighed on your sleep.",
      NEGATIVE_STRENUOUS_EXERCISE: "A strenuous workout weighed on your sleep.",
      NEGATIVE_LATE_EXERCISE: "A late workout weighed on your sleep.",
      NEGATIVE_HIGHLY_STRESSFUL_DAY: "A highly stressful day weighed on your sleep.",
      NEGATIVE_STRESSFUL_DAY: "A stressful day weighed on your sleep.",
      NEGATIVE_INACTIVE_DAY: "An inactive day weighed on your sleep.",
      NEGATIVE_LATE_BED_TIME: "Going to bed late weighed on your sleep.",
    },
  },
  trends: {
    summary: "Trends in words",
    note: "Last 30 days against the last 6 months. Rising or falling is not a verdict.",
    label: { RESTING_HR: "Resting heart rate", HRV: "HRV", SLEEP_SCORE: "Sleep score", SLEEP_DURATION: "Sleep duration", BODY_BATTERY_AT_WAKE: "Body Battery at wake" },
    direction: { UP: "rising", DOWN: "falling", STABLE: "steady" },
    numbers: (recent, long) => `${recent} against ${long}`,
    notEnough: (n, min) => `not enough data yet (${n} of ${min} days)`,
  },
  rangeName: { SLEEP: "sleep", HRV: "HRV", RESTING_HR: "resting heart rate", BODY_BATTERY: "Body Battery", LOAD: "load" },
  bands: {
    within: "within your usual",
    lower: "lower than usual",
    higher: "higher than usual",
    loadWithin: "within the safe range",
    loadAbove: "above the safe range",
    loadBelow: "below your usual load",
    window: " (28 d)",
    allWithin: "Everything within your usual",
    warmingLine: (nights) => `Your usual needs ${nights} more ${nights === 1 ? "day" : "days"}`,
    warming: (nights) => `your usual needs ${nights} more ${nights === 1 ? "day" : "days"}`,
    explain: [
      "The bar shows your usual range: your average of the last 28 days, plus and minus your normal swing. The lines under \"Your last sleep\" compare with the last 7 days.",
      "The dot is where you were this morning. Only the position counts; colour says nothing about good or bad here.",
      "One tap on a row shows how it counts towards the score.",
    ],
  },
  readinessExplain: [
    "Readiness is a score from 0 to 100 built from your sleep, HRV, resting heart rate, Body Battery and load.",
    "Each value is weighed against your own usual, not against anyone else's.",
    "It is a tool for today, not a verdict on you.",
  ],
  factorLabel: {
    SLEEP: "Sleep score",
    HRV: "HRV",
    RESTING_HR: "Resting HR",
    BODY_BATTERY: "Body Battery at wake",
    LOAD: "Training load",
  },
  missing: {
    NO_DATA: "Not recorded",
    BASELINE_NOT_READY: "Learning your normal",
    NOT_ENOUGH_HISTORY: "Needs 28 days of history",
    garminRange: "Garmin hasn't set your range yet.",
  },
  factorRef: {
    balanced: (low, upper) => `balanced ${low}–${upper} ms`,
    average7: (value) => `7-day average ${value}`,
    safeUpTo: (value) => `safe up to ${value}`,
  },
  insufficient: {
    noInputs: "No readiness inputs are available yet.",
    onlyPercent: (have, need) => `Only ${have} of the inputs are available (${need} needed).`,
    needCore: "Sleep or HRV is needed for a score.",
    noCallToday: "No call today.",
    noCallDay: "No call for this day.",
    loadRatio: (value) => `load ratio ${value}`,
  },
  scoring: {
    summary: "How this is scored",
    coverage: (percent) => `Coverage ${percent}.`,
    rebalanced: (list) => `Weights re-balanced: ${list} missing.`,
    score: (score) => `score ${score}`,
    arithmetic: (score, weight, before, contribution) =>
      `score ${score} × weight ${weight}%${before === null ? "" : ` (${before}% before re-balancing)`} = ${contribution}`,
    srReadiness: " readiness, out of 100",
    contributions: "Contributions to the readiness score of 100",
    outOf: (max) => `of ${max}`,
  },

  morning: {
    title: "Your morning",
    question: "How is your energy today?",
    notAnswered: "Not answered",
    energy: (n) => `Energy ${n}`,
    saved: (time) => `saved ${time}`,
    edit: "Edit",
    checkinSaved: "Check-in saved.",
    agreement: {
      YOU_HIGHER: "you feel better than Garmin thinks",
      YOU_LOWER: "you feel worse than Garmin thinks",
      SAME: "you and Garmin agree",
    },
    you: (energy) => `You ${energy}/5`,
    noGarminCall: (you) => `${you}. Garmin has no readiness call today to compare with.`,
    withScore: (you, score) => `${you}, readiness ${score}.`,
    withAgreement: (you, score, agreement) => `${you}, readiness ${score}: ${agreement}.`,
    saveUnreachable: "Couldn't reach the backend. Your answers are still here; try again when it is running.",
    saveRejected: "Couldn't save: the values were not accepted. Reload and try again.",
    saveFailed: "Couldn't save your check-in. Your answers are still here; try again.",
    saving: "Saving…",
    tryAgain: "Try again",
    saveChanges: "Save changes",
    saveCheckin: "Save check-in",
    legend: "Energy, 1 drained to 5 full of energy",
    drained: "Drained",
    fullOfEnergy: "Full of energy",
    cancel: "Cancel",
    pickFirst: "Pick your energy first.",
    building: (checkins, days) => `The comparison builds up as you check in: ${checkins} of ${days} days so far.`,
    stripSummary: "Last 14 mornings: you vs Garmin",
    stripCaption: "Your energy and Garmin readiness, last 14 days",
    series: "Series",
    you2: "You",
    readinessRow: "Readiness",
    noCheckin: "No check-in",
    noCall: "No call",
    gaps: "Gaps: no check-in, or no readiness call.",
  },

  call: {
    todaysCall: "Today's call",
    line: {
      GO: "A good day to train hard.",
      NORMAL: "Train as planned.",
      EASY: "Move today, but keep it easy.",
      REST: "Take a rest day.",
      insufficient: "Not enough data for a call yet.",
    },
    short: { GO: "Good to go", NORMAL: "Normal day", EASY: "Easy day", REST: "Rest day", none: "No call yet" },
    sleepDuration: (size, short) => (size === null ? "Sleep was short" : `Sleep was ${size} ${short ? "short" : "long"}`),
    sleepAgainst: (value, usual) => ` (${value} against your usual ${usual})`,
    against: (value, usual) => ` (${value} against ${usual})`,
    hrv: (size, below) => (size === null ? "HRV was below your usual" : `HRV was ${size} ${below ? "below" : "above"} your usual`),
    restingHr: (size, below) =>
      size === null ? "Resting heart rate was above your usual" : `Resting heart rate was ${size} ${below ? "below" : "above"} your usual`,
    sleepScore: (size, below) =>
      size === null ? "Sleep score was below your usual" : `Sleep score was ${size} ${below ? "below" : "above"} your usual`,
    bodyBatteryAtWake: (size, below) =>
      size === null
        ? "Body Battery at wake was below your usual"
        : `Body Battery at wake was ${size} ${below ? "below" : "above"} your usual`,
    recoverySign: "A recovery sign is off your usual",
    part: "body",
    complaintState: (kind, severity, still) => {
      if (kind === "PAIN") {
        const state = severity === "BAD" ? "hurts a lot" : severity === "MILD" ? "hurts a little" : "hurts";
        return still ? `still ${state}` : state;
      }
      const grade = severity === "BAD" ? "very " : severity === "MILD" ? "a little " : "";
      return `is ${still ? "still " : ""}${grade}${kind === "STIFF" ? "stiff" : "sore"}`;
    },
    complaintLead: (part, state, worse) => `Your ${part} ${state}${worse ? ", and it got worse" : ""}`,
    since: (when) => `since ${when}`,
    sinceToday: "today",
    hardLead: (what) => `Yesterday's ${what} was a hard session`,
    session: "session",
    aerobic: (value) => `aerobic training effect ${value}`,
    anaerobic: (value) => `anaerobic training effect ${value}`,
    loadHigh: "Your training load has been high lately",
    loadHighRest: (ratio, safe) => ` (${ratio} times your usual, safe up to ${safe})`,
    energyLow: "You said your energy is low",
    energyLowRest: (n) => ` (${n} of 5)`,
    bandWord: { READY: "high", MODERATE: "moderate", TAKE_IT_EASY: "low" },
    readiness: (word, score) =>
      word !== null && score !== null
        ? `Readiness is ${word} (${score})`
        : score !== null
          ? `Readiness is ${score}`
          : word !== null
            ? `Readiness is ${word}`
            : "Readiness is available",
    readinessEasing: ", so moving is fine; hard efforts can wait",
    allInLine: "Your recovery signs are in line with your usual",
    restPaidOff: "Rest paid off: you are back on form",
    restPaidOffRest: (score) => ` (readiness ${score})`,
  },

  errors: { unreachable: "Cannot reach the backend right now.", hint: "Check that it is running, then reload." },
  api: {
    networkError: "Network error",
    requestFailed: (status) => `Request failed (${status})`,
    unexpected: (status) => `Unexpected response (${status})`,
    invalidResponse: "Invalid response",
    syncDisabled: "Sync is disabled.",
    unreachableRunning: "Cannot reach the backend. Is it running?",
    blocked: "The request was blocked. Reload the page and try again.",
    invalidFormat: "This key has an invalid format: use 1 to 512 characters without spaces or control characters.",
    managedByEnvironment: "The key is managed by the environment variable GARMIN_PERSONAL_API_KEY and cannot be changed here.",
    keyRejected: "Garmin rejected this key",
    garminUnreachable: "Garmin could not be reached, the key was not saved",
  },

  labels: {},
  codes: { HRV: "HRV", VO2_MAX: "VO2 max", VO2MAX: "VO2 max", Vo2max: "VO2 max", BODY_BATTERY: "Body Battery" },

  ui: { times: (on, n) => `${on} of ${n} times` },
};
