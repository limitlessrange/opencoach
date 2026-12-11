import type { Dict } from "../nl";

// ADR 0023 section 8, English column, verbatim (see ../nl/calendar.ts).
export const calendar: Dict["calendar"] = {
  words: {
    // BEGIN GENERATED words (tools/words.mjs from ADR 0023 section 8; do not edit by hand)
    "calendar.device.title": "Calendars on this iPhone",
    "calendar.device.titleIpad": "Calendars on this iPad",
    "calendar.device.intro": "Only your busy times go to the server, plus the sport when an appointment names one (like yoga). Never titles or details. The app updates them whenever you open it.",
    "calendar.device.turnOn": "Use calendars",
    "calendar.device.pick": "Which calendars count?",
    "calendar.device.allDayNote": "An all-day event only counts when it's shown as ‘Busy’.",
    "calendar.device.stale": "open the app on your {label}",
    "calendar.device.staleHere": "can't update right now",
    "calendar.device.turnOff": "Stop using",
    "calendar.device.denied": "OpenCoach isn't allowed to read your calendars. Under Calendars, choose ‘Full Access’.",
    "calendar.device.allow": "Allow access",
    "calendar.device.webNote": "Using Apple Calendar or other calendars on your iPhone or iPad? Turn them on in the app.",
    "calendar.device.none": "Pick at least one calendar.",
    "calendar.device.others": "Other calendars",
    "calendar.device.rowLabel": "Calendars on your {label}",
    "calendar.device.removeTitle": "Stop using the calendars on your {label}?",
    "calendar.device.removeNote": "Nothing is removed from your calendar.",
    "calendar.device.removeNoteOther": "Nothing is removed from your calendar. Turn them back on in the app on your {label}.",
    "calendar.device.usage": "OpenCoach reads when you're busy so it can plan your workouts around those times. Titles and details stay on this device.",
    "err.TOO_MANY_DEVICES": "You already use calendars from three devices. Remove one first.",
    // END GENERATED words
    // ADR 0023 section 9 (copied verbatim by hand: tools/words.mjs generates section 8 only; calendarWordsParity checks it)
    "busy.sport.OTHER": "Sport",
    "busy.sportSpoken": "{sport} {from} to {to}",
  },
};
