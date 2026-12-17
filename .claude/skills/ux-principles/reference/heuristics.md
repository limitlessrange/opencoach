# The ten usability heuristics, applied to OpenCoach

Heuristics: Jakob Nielsen, https://www.nngroup.com/articles/ten-usability-heuristics/ (1994, reviewed 2024). The names are
his; the explanation and the checks are ours. "Ours" points to a rule that already exists: check it, don't restate it.

## H1 Visibility of system status
The person always knows what the app is doing and whether their action landed.
- How old is this number? A morning screen on yesterday's data must say so.
- After a save: is the result visible where they were looking?
- Syncing, estimating, the coach thinking: does the waiting say what it waits for?
- Is "no data" told apart from "still loading" and "failed"?
- Ours: `ui-states.md` (reads, writes, one announcement), the anti-pattern on focus after a busy action.

## H2 Match with the real world
The app speaks the person's language and follows the order they expect.
- Would they say this word themselves? "Verbruik", "belasting", "HRV" need a reason or a first explanation.
- No codes, field names or Garmin enums on screen.
- Does the order follow the day or the question, or the order of our data model?
- Ours: `docs/design/glossary-nl.md`. The same thing has the same word everywhere.

## H3 User control and freedom
A wrong tap costs one step back, not a detour.
- Is there undo, or a way back that keeps what was typed?
- Can they close the sheet, leave the flow, switch the feature off, and find the switch again?
- A coach proposal can be refused as easily as accepted.

## H4 Consistency and standards
The same thing looks and behaves the same, here and in the other apps on their phone.
- Same action, same word, same place, same control, on web and app?
- Does the app follow the platform (back gesture, sheets, pickers, tab bar) where people expect it?
- Two different things that look alike are also inconsistent.
- Ours: side by side at 393 and 1440 (`delegation.md`); the iOS and iPadOS skills for platform conventions.

## H5 Error prevention
Better than a good error message: the error does not happen.
- Slips (right goal, wrong tap): room between targets, constraints, forgiving input ("7,5" and "7.5").
- Mistakes (wrong idea of how it works): show the effect before they commit.
- Defaults: helpful where the value is likely and the reason is shown. Never a default that writes an answer about how
  someone feels. Ours: anti-patterns on pre-picked answers and silent defaults.
- A model's guess (calories, a product match) is shown as a guess before it counts.

## H6 Recognition rather than recall
The person does not have to remember anything between screens.
- Recent and fixed meals, last weights lifted, yesterday's answer: offered, not asked again.
- Does a detail screen repeat the number they tapped on?
- Icons without a label: would a new person know?
- Is an option hidden behind a gesture or a long press with no visible sign of it?

## H7 Flexibility and efficiency of use
The daily user gets a short way, the new user is not bothered by it.
- What does the hundredth time of this task cost in taps? Count them.
- Can frequent things be repeated in one go ("zelfde als gisteren")?
- Keyboard on the web, and no task that only works with a drag.

## H8 Aesthetic and minimalist design
Everything on screen competes with the answer.
- Name the first read. If two people would name different ones, there is none.
- For each element: which task needs it here? None: move it one tap deeper.
- This is not a plea for plain or grey. Colour with a job helps; the owner wants sporty and bright.
- Ours: one first read, height budgets, "each value once per page".

## H9 Recognise, diagnose and recover from errors
A message says what happened, in plain words, and what to do now.
- Next to the cause, visible without scrolling, not by colour alone?
- Is the next step possible on this screen?
- Is what they typed still there?
- No blame, no jokes, no code unless it helps when asking for support.
- More: `patterns.md` "Errors".

## H10 Help and documentation
It works without help; where that fails, the help is short and at the spot.
- Is a difficult term explained where it appears ("Wat is dit?"), in three sentences or fewer?
- Does an empty screen say what will appear and how to get it going?
- A line of explanation under every control is a sign that the control is unclear: fix the control first.

## Own heuristics for a coach on health data
NN/g advises adding domain rules to the ten. These come from `agent-os/product/mission.md` and the ADRs.

- **O1 Honest certainty.** Does the screen show how sure it is: sample size, estimate, "nog niet genoeg gegevens"? An
  association is never told as a cause.
- **O2 So what.** Every screen leads with what it means for the person, not with the measurement.
- **O3 No judgement.** Food, weight, rest days and missed sessions are told without praise or blame, and without
  streaks that punish a break.
- **O4 My verdict counts.** Where the person's own feeling and the sensor disagree, both are shown.
- **O5 Works on a bad day.** Tired, in pain, in a hurry, with large text: the main task still works.
