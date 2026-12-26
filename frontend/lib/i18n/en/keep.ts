import type { Dict } from "../nl";

export const keep: Dict["keep"] = {
  title: "How long to keep",
  intro: "By default everything is kept, so you can compare years. Choose a period, and every night whatever is older is deleted.",
  history: "Measurements, workouts and journal",
  chats: "Chats with your coach",
  never: "What the coach knows about you, your goals, own products, meals, workout plans and settings always stay. So does a sore spot that has not healed yet.",
  value: {
    all: "Keep everything",
    set: "Changed",
    "3": "3 months",
    "12": "1 year",
    "24": "2 years",
    "60": "5 years",
  },
  confirm: {
    history:
      "Everything from before {date} is deleted tonight: now {days} days and {workouts} workouts. After that the date moves on every day. Records and comparisons then only cover what is left.",
    historyNone: "There is nothing from before {date} now. From now on, whatever is older is deleted every night.",
    chats: "Messages from before {date} are deleted tonight: now {messages}. After that the date moves on every day.",
    chatsNone: "There are no messages from before {date} now. From now on, whatever is older is deleted every night.",
    final: "Deleted is gone, also if you keep things longer again later. Until then you can still change your choice. Backups of the server may still hold it.",
    verb: "Delete older",
  },
  saved: "Saved. Deleting starts tonight.",
  savedLonger: "Saved. What was already deleted does not come back.",
  unit: {
    days: { one: "day", other: "days" },
    workouts: { one: "workout", other: "workouts" },
    messages: { one: "message", other: "messages" },
  },
  routes: {
    title: "Keep routes",
    note: "The map of your outdoor workouts. Off means this server keeps no routes of yours.",
    confirm: "All your stored routes are deleted now. This cannot be undone.",
    confirmVerb: "Delete routes",
  },
};
