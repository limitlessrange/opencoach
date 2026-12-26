// ADR 0049 section 2.7: how long your data stays. Copied verbatim from the table; `{date}`, `{days}`, `{workouts}` and `{messages}` are filled by the page.
// `unit` is the web's own: the singular words of "1 dag", "1 training", "1 bericht" (the table says "with 1", it does not spell them).
export const keep = {
  title: "Hoe lang bewaren",
  intro: "Standaard blijft alles bewaard, zodat je jaren kunt vergelijken. Kies je een periode, dan wordt elke nacht verwijderd wat ouder is.",
  history: "Metingen, trainingen en dagboek",
  chats: "Gesprekken met je coach",
  never: "Wat de coach van je weet, je doelen, eigen producten, maaltijden, workouts en instellingen blijven altijd staan. Ook een plek die nog niet over is.",
  value: {
    all: "Alles bewaren",
    set: "Aangepast",
    "3": "3 maanden",
    "12": "1 jaar",
    "24": "2 jaar",
    "60": "5 jaar",
  },
  confirm: {
    history:
      "Alles van vóór {date} wordt komende nacht verwijderd: nu {days} dagen en {workouts} trainingen. Daarna schuift die datum elke dag op. Records en vergelijkingen gaan dan alleen over wat er nog is.",
    historyNone: "Er is nu niets van vóór {date}. Vanaf nu wordt elke nacht verwijderd wat ouder is.",
    chats: "Berichten van vóór {date} worden komende nacht verwijderd: nu {messages}. Daarna schuift die datum elke dag op.",
    chatsNone: "Er zijn nu geen berichten van vóór {date}. Vanaf nu wordt elke nacht verwijderd wat ouder is.",
    final: "Verwijderd is weg, ook als je later weer langer bewaart. Tot die tijd kun je je keuze nog veranderen. In back-ups van de server kan het nog staan.",
    verb: "Ouder verwijderen",
  },
  saved: "Opgeslagen. Het verwijderen begint komende nacht.",
  savedLonger: "Opgeslagen. Wat al verwijderd is, komt niet terug.",
  unit: {
    days: { one: "dag", other: "dagen" },
    workouts: { one: "training", other: "trainingen" },
    messages: { one: "bericht", other: "berichten" },
  },
  // ADR 0046 section 2.4 "Words" (#41): the switch "Routes bewaren" on this page.
  routes: {
    title: "Routes bewaren",
    note: "De kaart van je buitentrainingen. Uit betekent dat deze server geen routes van je bewaart.",
    confirm: "Al je bewaarde routes worden nu verwijderd. Dit kan niet ongedaan worden.",
    confirmVerb: "Routes verwijderen",
  },
};
