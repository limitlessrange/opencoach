import type { Dict } from "../nl";

export const common: Dict["common"] = {
  brand: "OpenCoach",
  metaDescription: "Personal Garmin training dashboard",
  language: { title: "Language", note: "Saved straight away.", nl: "Nederlands", en: "English" },
  nav: {
    label: "Main",
    today: "Today",
    days: "Over time",
    workouts: "Workouts",
    insights: "What works",
    journal: "Journal",
    body: "Body",
    settings: "Settings",
    overview: "Overview",
  },
  note: { title: "From your coach", reply: "Reply" },
  fmt: {
    avgLabel: "7-day average",
    synced: (time) => `Synced ${time}`,
    syncedOn: (day, time) => `Synced ${day}, ${time}`,
    inLineWith: (label, mean) => `In line with your ${label} (${mean})`,
    vsAverage: (size, above, label, mean) => `${size} ${above ? "above" : "below"} your ${label} (${mean})`,
    hrvNoRange: "Garmin hasn't set your range yet.",
    hrvRange: (balancedLow, balancedUpper, lowUpper) =>
      `Balanced ${balancedLow}–${balancedUpper} ms, low below ${lowUpper} ms`,
  },
  explain: "What is this?",
  band: {
    sr: (low, high, now) => `Your usual over 28 days: ${low} to ${high}. Now ${now}.`,
    how: "How is this worked out?",
    srBalanced: (low, high, now) => `Garmin's balanced range: ${low} to ${high}. Now ${now}.`,
    srSafe: (low, high, now) => `Safe range: ${low} to ${high}. Now ${now}.`,
  },
};
