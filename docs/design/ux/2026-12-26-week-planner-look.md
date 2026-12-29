# Week planner: the look (build values for a, b, c and g)

Design check of [the brief](2026-12-26-week-planner.md), 2026-12-26. Direction and the owner's answers stand. Pictures a, b, c and the
story are re-shot; keuze-1 and keuze-4 show what the owner was asked: **where they differ, this file counts.** Web paths are under
`frontend/components/`, app paths under `mobile/ui/…/ui/`.

## 1. Findings

**Must**
- **M1 The black button was as wide as the card**; a Primary hugs its label (`v5/system.md` §14). Now "Neem dit plan" (Primary) and
  "Niet deze week" (Secondary) in one row, the second under the first when it does not fit. Below them the text link "Bekijk in Week ›"
  (from step 3 "Verander iets ›") in the form of "Reageer ›". No "Reageer" here.
- **M2 The title read as a plan already set.** "Je week, …" is now "Weekvoorstel, 11 – 17 januari", a real heading.
- **M3 Two texts for the Weekplan row.** Everywhere (`fn.week.on`): "Je week met je vaste trainingen, op Vandaag en in de tab Week."
- **M4 "Nee" in the setup got no answer.** Now "Goed, je plant zelf. Aanzetten kan altijd in Instellingen › Functies.", the same as in (b). Two
  lines stay free for the answer, so "Verder" does not move.
- **M5 "Op zondag rond 18:00 staat…" is wrong on a Sunday.** Before 18:00 "Vanavond rond 18:00 staat…", after it "Volgende zondag rond 18:00 staat…".
- **M6 Two black buttons while the verdict shows "Nu ophalen"** (`status/VerdictHeader.tsx:122`). Then "Neem dit plan" is Secondary. The
  app has the rule (`quiet`, `screens/today/TodayScreen.kt:478`), the web needs it.
- **M7 The message strips the verdict in the app.** It pushes "Hoe voel je je?" down, and the fold ladder (§13.4) then removes reason and
  charts for nothing. While the message stands there, the ladder stays at step 0.
- **M8 The app hides the next-step place while the check-in is open** (`TodayScreen.kt:476-484`): who never checks in never gets the
  question. (b) and Monday's message show there too.
- **M9 A second tap hits what came in its place** ("Ja, graag" becomes "Maak nu een plan ›"). New controls take no tap for 400 ms
  (`SWAP_REST_MS`: `status/NoteFeel.tsx:13`, `screens/today/CoachNoteCard.kt:82`).
- **M10 Never push the message in under a finger.** It comes with the page's first read or at the next visit.
- **M11 "Op pauze" had no way back.** Under the row in Functies: "Op pauze. Er komt nu geen voorstel op zondag." with "Weer sturen".

**Should**
- S1 "Elke zondag krijg je dan een voorstel…" (not "Op zondag"); "Maak nu een plan ›" (not "Nu al een plan ›").
- S2 The coach says why, not the list again: two sentences, about 110 characters.
- S3 Pause: "Ik stuur even geen weekvoorstel." (without a coach "We sturen…"). No count of what you did not open.
- S4 Until step 5 no "Meldingen staan uit…" in (b). Until step 4 the off line in Functies is "Uit: geen voorstel voor je week op zondag."
- S5 "Nooit meer sturen" switches something off: colour `ink`, not green (#220).
- S6 Name the true day after "Neem dit plan": "Morgen om 18:00…", "Vandaag om 18:00…" or "Woensdag om 18:00…".

## 2. Build values

**All four.** Nothing is cut; everything may wrap except a day and a time. Dark: same tokens, the black button turns lime by itself.
Contrast in both themes: ink ≥ 16, ink2 ≥ 7.8, ink3 ≥ 5.5, green links ≥ 7, button edge ≥ 4. Taps ≥ 44.
**Result line** (after a tap, in place of the card's content): tick + 17/560 `ink`; links 17/650 `accent-text`, one left, one right,
stacked left at large text. Focus goes to the line (web `tabIndex=-1`, app focus + polite live region) and it scrolls into view. "Toch
niet", "Wijzig", "Toch bekijken" and "Zet terug" bring focus back to the button tapped first.

**(a) Setup.** Under the switches, before the weight question; built like that question.
- Web: `ob-dir`, `onboarding/FunctionsStep.tsx:58-74`; question `.ob-h2` 17/680 `ink`; `Track`; line `.ob-sub` 15 `ink2`, `min-height: 2.8em`,
  role status; gap 12, 24 above.
- App: `DirectionTrack`, `screens/onboarding/OnboardingScreen.kt:505`; heading `subhead` `ink2`; `GcSegmented` compact; line `subheadRegular`
  `ink2`, two lines kept, polite; gap 8.
- "Mag later." until answered. "Verder" is the only black button. Focus stays on the answer. Spoken: the question, then "Ja, graag, 1 van 2".
- 1440 and iPad: same column. 320 and large text: the two halves under each other.

**(b) The question on Vandaag.** After the check-in, the next-step place.
- Web: `late` slot, `status/TodayView.tsx:370-385`; `.cn-card`, padding 16, no eyebrow or icon; h2 17/680 `ink`; text 17/400 `ink`, 4 below;
  two `.ui-btn2`, gap 8, 12 above; foot 13 `ink3`.
- App: `Panel` (`components/Basics.kt:265`); title as `PromptCard`; text `body`; two Secondary `GcButton`s in `GcButtonRow`'s flow with gap 8
  (new parameter, now 22). Not `GcWeightPair`: "Nee, ik plan zelf" does not fit half of 375. Foot `footnote` `ink3`.
- No black button. 360 to 390 side by side, 320 under each other. App AX: full width, stacked. Web at 200 %: a label may take two lines.
- Wide: left column, same place.

**(c) The Sunday message.** Sunday under the verdict, before "Gepland"; Monday in the place of (b). Replaces the evening note, `DraftDoor`
(`TodayView.tsx:429`) and `draftCard` (`screens/today/TodayParts.kt:526`).
- Web: `status/CoachNoteCard.tsx:21`, `.cn-card` 16 16 4. Eyebrow 13/640 `ink2`; h2 17/680; text 17/400, 1.45. Rows are a list: day 640, time
  400 tabular, name 600, all 17; columns 2em / 3.05em / rest; padding 9; hairlines above each row, none after the last unless a line follows (meals). The day has a capital. From the time
  column on (both clients, design review 2026-12-27: under the name the longest line wraps at 390) `.wk-line` (`week/week.css:72`): 15 `ink2`, the word 600 `ink`, only the stair in `load`. `.wk-primary` + `.ui-btn2`, gap 8; link `.cn-reply`.
- App: `screens/today/CoachNoteCard.kt:57` for card, eyebrow and link; time and title styles of `WorkoutRow` (`screens/plan/PlanParts.kt:291`), day
  before the time; `IntensityLine` (`:172`); buttons as (b), the first Primary.
- Eyebrow "Van je coach · 18:05", on Monday "· zondag 18:05".
- Wide (web 1176, app 860): the coach note's place, top right; the left column does not move. Monday: left, after the check-in. iPad
  portrait: phone order, column at most 720. Check-in first and large text: verdict, check-in, message, rest.
- 390: buttons in one row, four workouts above the tab bar (black button ends at 694 of 844). 375 and narrower, and "Grote letters": buttons under
  each other. More workouts: the page scrolls, no row is hidden.
- Largest text (web 320 at 200 %, app AX): day and time, name, intensity, each on its own line at the left edge; buttons full width.
- Rows are not buttons: no arrow, no press state. Spoken as one: "maandag 11 januari, 18:00, Hardlopen, rustig, 35 minuten", plus "vaste
  training". Then "Neem dit plan", "Niet deze week", link.

**(g) Functies.** Directly under Weekplan, hidden while that is off; Energie's second row is the example.
- Web: `.fn-start` (`settings/functions.css:13`, `FunctionsSettings.tsx:214-223`), indent 16, hairline above; result `.fn-result` 15/560.
- App: `Hairline` + `GcToggleRow` as `screens/settings/FunctionsPage.kt:173-183`; result `ResultRow` (`:230`).
- On: "Elke zondag een voorstel voor je week. Jij beslist of je het neemt." Off: S4. Result: "Hulp bij plannen staat aan. Zondag rond 18:00
  komt je voorstel." / "Hulp bij plannen staat uit. Je plan en de tab Week blijven." Focus stays on the switch.
- Pause: the switch stays on; line and "Weer sturen" (own 44 target) outside the switch's label, at large text under each other.

## 3. States without a picture (same card, same place)

- **Failed save:** all stays; under the buttons "Niet opgeslagen." 15/560 `ink` + "Opnieuw" (app `components/FailedRetry.kt:22`); focus stays.
- **No coach:** eyebrow calendar icon + "Zondag 18:05", no coach text, last line 13 `ink2` from `draft.fallback.*` (`frontend/lib/i18n/nl/week.ts`).
- **Empty week:** eyebrow, title, the text, link "Kies dagen ›"; no rows, no button.
- **Full week:** eyebrow, title, the text, link "Je week ›"; no rows, no button.
- **Sore spot:** one line 15 `ink2` between text and rows: "Rustiger gemaakt voor een plek in je lichaam."
- **Pause:** eyebrow, S3's line 17/400, link "Weer sturen"; no title. Then the result line "Volgende zondag komt er weer een voorstel."
- **After "Niet deze week":** "Deze week geen plan. Volgende zondag komt er weer een voorstel."; left "Toch bekijken", right "Nooit meer
  sturen". After that one: "Hulp bij plannen staat uit." with "Zet terug".
- **After "Neem dit plan":** "Je plan staat. Morgen om 18:00 begin je met hardlopen."; left "Je week ›", right "Toch niet".

## 4. Pictures the builders make (light unless named)

**Web:** (a) open 360 and 1440, yes and no 360. (b) question 360 light and dark, 320 at 200 %, after yes 360. (c) proposal 360, 390 light and
dark, 1440, 320 at 200 %; at 390 with "Nu ophalen", taken, not this week, failed save, no coach + sore spot, empty, full, pause, Monday with an
open check-in. (g) on, off, pause 360.

**App (JVM):** (a) open and no, SE 375. (b) SE 375 and AX5. (c) proposal SE 375, 393 light and dark, AX3, iPad landscape; the same nine
states at 393. (g) on and pause 393, on at AX5.

**By hand, once, VoiceOver:** focus after "Neem dit plan" and "Toch niet"; a double tap on "Ja, graag" and on "Niet deze week".
