// ADR 0026 section 6, the CLIENT words table ("Client words (both clients; verbatim + parity test)"): copied verbatim.
// tools/words.mjs would also pull the server card rows of the first table of that section, so this block is by hand and
// tests/workouts/builder.test.tsx ("client words parity") checks it against the second table. Templates keep their {placeholders}; `fill` in
// lib/planWords.ts resolves them.
export const builder = {
  words: {
    "workout.title": "Workout",
    "workout.list": "Workouts",
    "workout.empty": "Nog geen eigen workouts. Vertel de coach wat je wilt verbeteren; samen stellen jullie er een samen.",
    "workout.focus": "Voor: {topic}",
    "workout.why": "Waarom",
    "workout.how": "Zo doe je het",
    "workout.ownStep": "Uitleg van de coach",
    "workout.rest": "{seconds} s rust",
    "workout.perSide": "per kant",
    "workout.done": "Gedaan",
    "workout.askCoach": "Vraag de coach om dit aan te passen",
    "workout.askCoachText": "Kun je mijn workout \"{name}\" aanpassen?",
    "workout.rename": "Naam wijzigen",
    "workout.remove": "Workout verwijderen",
    "workout.removeNote": "Hij verdwijnt ook uit je vaste trainingen.",
    "workout.reorder": "Volgorde wijzigen",
    "workout.removeStep": "Oefening verwijderen",
    "workout.edit": "Bewerken",
    "workout.sets": "Sets",
    "workout.reps": "Herhalingen",
    "workout.seconds": "Seconden",
    "workout.notFound": "Deze workout bestaat niet (meer).",
    "workout.loadsSpot": "Belast je {part}. Vraag de coach om een alternatief.",
    "focus.title": "Focus",
    "focus.active": "Waar je nu aan werkt",
    "focus.closed": "Afgerond",
    "focus.review": "Terugkijken op {date}",
    "focus.close": "Afsluiten",
    "focus.empty": "Nog geen focus. Die ontstaat in een gesprek met de coach.",
  },
};
