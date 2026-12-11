# Design critique: v2 concepts (Clarity, Instrument, Vital)

- Panel: UX lead, accessibility specialist and data-visualisation expert, one combined review. 2026-11-22.
- Read: `concept-clarity.md`, `concept-instrument.md`, `concept-vital.md`, and the 48 screenshots in
  `mock-*/shots/` (393 and 1180 wide, light and dark). Mockup data checked against the text where it could be
  checked (zone minutes, readiness sums, effect-strip data, weekdays).
- Status: advice for the architect. Nothing here is binding until the architect accepts it.

## 1. Scores (1-10)

| Criterion | Clarity | Instrument | Vital |
|---|---|---|---|
| Clear for a non-expert | **9** | 8 | 7 |
| Graphs you can explain | 8 | **9** | 7 |
| Modern (2025-2026 platform direction) | 7 | **8** | 8 |
| Does NOT look like Claude or generic AI UI | 8 | **9** | 6 |
| iPad quality | 8 | **9** | 7 |
| Buildable in Compose Multiplatform | **9** | 8 | 7 |
| **Total** | 49 | **51** | 42 |

### Clarity
The calmest and most readable concept. Today reads in this order: a sentence, three reasons, four fixed rows, then
the check-in. "Hoe de 70 ontstaat" lists five rows with "18,6 van 30 punten" and a "Samen 70 van 100" sum row, which
is the clearest explanation of the score in any of the three concepts. Making Dagboek a tab that also holds Lichaam
is the right navigation choice. The iPad split view with an icon rail (day list beside the day detail) works well.
The checked numbers are correct: zones add up to 1:32, Z4-5 is 44 m, the readiness parts add up to 70, and the effect
data matches "9 van 11".
- Weak spots: it looks close to a stock iOS Settings screen. Inter plus a blue primary button is the most common
  "generic app" pairing, so it has less character than the others. The morning-after view is a table with no
  picture. Effect strips stack dots on top of each other (yoga shows 11 sessions but fewer dots can be seen). The
  strips have no "lager / hoger" labels on the axis. Effect cards leave out the `valence` that ADR 0008 returns, so a
  non-expert cannot tell whether "rusthartslag 3,1 bpm hoger" is good or bad. The load row says "hoger dan veilig",
  a verdict word that breaks its own neutral-words rule. The "Verder vandaag" rows reuse the square and circle
  marks, which already mean sleep and resting heart rate.

### Instrument
This has the strongest data visualisation:
- The **slot bar** sizes each part of readiness by its weight and fills it to the points earned, so the missing points
  can be seen at a glance.
- The **mornings-after slope plot** shows before, morning 1 and morning 2, each against that metric's own band.
- The **with vs without strip plot** puts the 9 alcohol mornings next to 61 mornings without alcohol.
- **Small multiples** are used instead of a second axis.

The iPad layout is the best of the three: a list beside the evidence in Wat werkt, and two columns where the answer is
on the left and the evidence on the right. Using ink as the only interaction colour (no accent hue at all) moves it
furthest from both Claude's look and the stock iOS look. Archivo with narrow tabular numerals gives it its own
identity. It is the only concept that computed Increase Contrast tokens.
- Weak spots:
  - The list gauges on Wat werkt are about 40 px wide and cannot be read on an iPhone.
  - The 4-step level meter on the call looks like the phone's signal-strength icon.
  - The hollow-circle marker for "Rechterkuit" clashes with HRV's circle.
  - In the effect list, the metric marker sits before the kind word ("◆ Training"), so the shapes read as categories.
  - The mock dates are wrong: 22 Nov 2026 is a Sunday but is shown as "zaterdag", and the workout is
    "dinsdag 18 nov" (a Wednesday). Today calls the same workout "vr 21 nov / gisteren".
  - Dagboek is a pushed screen, not a tab, even though it is the one thing the user logs every day.

### Vital
It is the warmest concept, with good ideas: "← lager / geen verschil / hoger →" labels on the effect strips,
favourable/unfavourable words, the "Wat zie je?" explainer box, and the written sum "72 = 18,6 + 20 + ...".
- But it has the most problems:
  - Its four domain colours put HRV, resting heart rate and Body Battery in the same teal with the same square marker.
    The readiness bar therefore relies on three teal shades, which breaks its own "shape + colour" rule.
  - In the mornings-after rows the markers overlap (before and morning 2 sit on top of each other).
  - Energy is 1-5 digits instead of words.
  - The route thumbnail is an oval on a grid.
  - The iPad has a duplicate settings button and pages that are taller than the window.
- Against the user's rule: big radius-28 cards with soft shadows stacked down the page are the closest of the three to
  "rounded-card soup". The scalloped badge reads as a gamified award and as a Material 3 Expressive "cookie" shape.
  Bricolage Grotesque is a current favourite in AI-generated landing pages.

## 2. Winner: **Instrument**

It does best on what the user asked for most ("explainable graphs", "clear and great to use", a look that is not
Claude's) and on iPad. Its weak spots are local and fixable, and none of them is structural. Clarity is a close
second, and its readability and navigation should be grafted in (section 3).

## 3. Ideas to graft into Instrument

From **Clarity**:
1. Navigation: tabs **Vandaag · Dagen · Trainingen · Wat werkt · Dagboek**. Dagboek holds the journal and Lichaam
   (segmented or sections). Settings stays a corner button, and on iPad it sits in the sidebar.
2. On iPad, when Dagen or Trainingen show list + detail, the sidebar shrinks to an icon rail.
3. Put a points column ("19,2 van 30 punten") and a **"Samen 66 van 100"** sum row under the slot bar, so the sum
   can be read without counting.
4. Effect strip with one dot per session plus a mean marker, inside the effect card (the evidence on the card itself,
   not only in the detail).
5. "Zo lees je een kaart" with the guardrail text, open the first time and collapsible after that.
6. The morning-after values also as a text table under the slope plot, at accessibility text sizes and in "Toon als tabel".

From **Vital**:
7. Axis words on every effect strip: "← lager · geen verschil · hoger →", plus a valence word from ADR 0008
   `valence` ("gunstig voor je herstel" / "teken van belasting"), always next to the arrow and never as colour.
8. The written sum under the readiness score: "66 = slaap 19,2 + HRV 16,4 + rusthartslag 12,4 + Body Battery 7,8 +
   belasting 10".
9. A "Wat zie je?" box (3 sentences at most) under the first explained chart on each screen.
10. Energy buttons at least 56 pt high on iPhone.
11. Today's marker label as a small ink pill with value and unit ("vannacht 46 ms").

## 4. Must-fixes for Instrument (before it goes to the build brief)

1. **Make the list gauges readable on Wat werkt.** On iPhone, replace the 40 px lollipop with a full-width strip
   under each row (at least 28 pt high), with "lager / je normaal / hoger" labels and the effect in real units at the
   dot. Keep the compact gauge only at iPad width, at 120 pt or more.
2. **Replace the level meter.** The 4 rising bars look like the signal-strength icon. Use a 4-step labelled scale
   (Rustdag · Rustige dag · Gewone dag · Goed om te gaan) with the current step in ink and the others in `ink3`, as
   words. It should not be an icon.
3. **Fix the shape clashes.** Body spots must not use the circle (that is HRV). Use the body glyph or the
   ring/half/full severity marks from the Lichaam spec. In the effect list, put the metric marker before the
   **metric name** ("● HRV 7,4 ms lager"), and write the kind (Dagboek / Training / Tijdstip) as a plain word.
4. **Fix the mock data so it is consistent.** Today is "zondag 22 november" (2026-11-22 is a Sunday). Choose one last
   workout (date, weekday, "gisteren", HRV delta) and use it on Today, the Workout detail and the comparison table.
   Correct "dinsdag 18 nov", which is a Wednesday. Use one readiness value (66) everywhere.
5. **Navigation:** Dagboek (journal + Lichaam) becomes the fifth tab instead of Lichaam (graft 1). Update §3 and the
   sidebar, and keep Settings out of the tabs.
6. **Show the valence in effect rows** from ADR 0008 `valence`. Show "nog geen duidelijk effect" for SMALL. The
   words must be neutral and never coloured.
7. **Slot bar:** add a points label inside or under each slot, the "Samen 66 van 100" row and the written sum
   (grafts 3 and 8). The slots must be separated by a 2 pt gap and by shape-coded labels, not by colour alone.
8. **Increase Contrast:** in IC mode the band fill vs surface is 1.32-1.40, so the dashed `edge` must become solid at
   2 pt in IC (as the hairline does). State this in §4.
9. **Font build note:** Compose on iOS (Skia) has limited support for variable-font axes. Ship **static instances**
   of Archivo (width 100 text and width 84 numerals, made with `fonttools varLib.instancer`) and do not rely on
   `FontVariation` at runtime. Add this to §11.
10. **Light-mode HRV teal vs Body Battery olive:** they are close for deuteranopes. The shapes save them, but in the
    14-night small multiples and the slope plot every series must show its shape at today's point and in its row
    label. Check this with a colour-blindness simulation of `day-393-light.png` and `workout-393-light.png`.
11. **Accessibility text sizes:** add one AX3 mock of Today (one-column readouts, stacked check-in segments, with the
    5-word energy control wrapping to 2 rows rather than truncating). This is the riskiest layout in the concept.
12. **Mini charts on iPad Today:** at 1180 the readout mini charts are about 130 x 24 px. Let them fill the quadrant
    width and be at least 40 pt high.

## 5. Shared open points (for the architect, not design must-fixes)

- A native SwiftUI glass tab shell vs a Compose-drawn opaque bar (all three concepts raise this; ADR 0012 "thin shell").
- A spike for Dynamic Type, Reduce Motion and Increase Contrast in Compose before any screen work.
- Whether the web adopts the v2 tokens and tab set (`docs/design/system.md` would be superseded).
