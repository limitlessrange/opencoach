// ADR 0023 section 8 (signed off 2026-11-29, D67-D70): copied verbatim. tests/calendarWordsParity.test.tsx parses the
// table from the ADR and fails when a row differs. Templates keep their {placeholders}; `fill` in lib/planWords.ts
// resolves them. No client-only strings: a missing word is a question for the architect.
export const calendar = {
  words: {
    // BEGIN GENERATED words (tools/words.mjs from ADR 0023 section 8; do not edit by hand)
    "calendar.device.title": "Agenda's op deze iPhone",
    "calendar.device.titleIpad": "Agenda's op deze iPad",
    "calendar.device.intro": "Alleen je bezette tijden gaan naar de server, en de sport als een afspraak er een noemt (zoals yoga). Nooit titels of details. De app werkt ze bij als je hem opent.",
    "calendar.device.turnOn": "Agenda's gebruiken",
    "calendar.device.pick": "Welke agenda's tellen mee?",
    "calendar.device.allDayNote": "Een afspraak van een hele dag telt alleen mee als hij op ‘Bezet’ staat.",
    "calendar.device.stale": "open de app op je {label}",
    "calendar.device.staleHere": "bijwerken lukt nu niet",
    "calendar.device.turnOff": "Niet meer gebruiken",
    "calendar.device.denied": "OpenCoach mag je agenda's niet lezen. Kies bij Agenda's voor ‘Volledige toegang’.",
    "calendar.device.allow": "Toegang geven",
    "calendar.device.webNote": "Gebruik je Apple Agenda of andere agenda's op je iPhone of iPad? Zet ze aan in de app.",
    "calendar.device.none": "Kies minstens één agenda.",
    "calendar.device.others": "Andere agenda's",
    "calendar.device.rowLabel": "Agenda's op je {label}",
    "calendar.device.removeTitle": "Agenda's op je {label} niet meer gebruiken?",
    "calendar.device.removeNote": "Er verdwijnt niets uit je agenda.",
    "calendar.device.removeNoteOther": "Er verdwijnt niets uit je agenda. Je zet ze weer aan in de app op je {label}.",
    "calendar.device.usage": "OpenCoach leest wanneer je bezet bent om je trainingen eromheen te plannen. Titels en details blijven op dit apparaat.",
    "err.TOO_MANY_DEVICES": "Je gebruikt al agenda's van drie apparaten. Verwijder er eerst een.",
    // END GENERATED words
    // ADR 0023 section 9 (copied verbatim by hand: tools/words.mjs generates section 8 only; calendarWordsParity checks it)
    "busy.sport.OTHER": "Sport",
    "busy.sportSpoken": "{sport} {from} tot {to}",
  },
};
