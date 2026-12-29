# GarminCoach design v2: "Instrument"

The look for the new iPhone/iPad app (ADR 0012), and later the web.

## The direction in 10 lines

1. A calm precision instrument: cool grey or near-black panels, big narrow tabular numbers (Archivo), no cream, serif or accent hue.
2. One recurring picture: **your own normal band** (28 days) behind every value and chart.
3. Every chart opens with one plain sentence and ends with a short "Wat zie je?" explanation.
4. Colour means **which metric** (sleep ■ blue, HRV ● teal, rusthartslag ◆ red, Body Battery ▲ green, belasting ▮ ochre), never good or bad.
5. Direction and judgement are words: "onder je normaal", "teken van belasting", "nog geen duidelijk effect".
6. Readiness is a receipt: five slots, points per part, "Samen 66 van 100" and the written sum.
7. Today: the call on a 4-word scale, three reasons, four readouts, a one-tap morning check-in.
8. What works: one dot per session on a strip against your normal, with N, consistency and "een verband, geen bewijs".
9. Tabs: Vandaag · Dagen · Trainingen · Wat werkt · Dagboek (journal + Lichaam); Settings in the corner or the iPad sidebar.
10. iPad: sidebar and two columns; list + detail with an icon rail on Dagen and Trainingen.

## Why

- **Research** (`research-apple.md`, `research-garmin-fitbit.md`, `research-whoop-oura-charts.md`): the big platforms
  are converging on a personal baseline band, scores that list their contributors, a minimum N before an insight, and
  plain-sentence chart headlines. Users complain about hidden data, reshuffled screens, grade words and chat-first UIs.
- **Critique** (`critique.md`): three concepts compared. Instrument won (51/60) on explainable graphs, iPad quality and
  being furthest from Claude's and generic AI looks. Clarity's navigation and readability and Vital's explanation
  ideas were grafted in, and all 12 must-fixes are done (ledger in `system.md` §15).

## Links

- Binding spec: [`system.md`](system.md) (tokens, components, chart grammar, screens, copy, accessibility, Compose mapping)
- Final mockups: [`final/`](final/) (`build.py` regenerates the HTML; invented data only)
- Screenshots: [`final/shots/`](final/shots/) (`<screen>-393-*` iPhone, `<screen>-1180-*` iPad, light + dark;
  `today-ax3-*` for accessibility text size; `states-*`; `cvd/` deuteranopia simulations)
- Inputs: [`concept-instrument.md`](concept-instrument.md), [`concept-clarity.md`](concept-clarity.md),
  [`concept-vital.md`](concept-vital.md), [`critique.md`](critique.md), glossary [`../glossary-nl.md`](../glossary-nl.md)
