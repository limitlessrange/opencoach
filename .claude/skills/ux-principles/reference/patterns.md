# Patterns: what the research says, and our choice

Each block: the source, the point in our words, then what it means here. Our standards win where they differ.

## Response times
https://www.nngroup.com/articles/response-times-3-important-limits/
- Up to 0.1 s feels immediate. Up to 1 s keeps the train of thought. From about 10 s attention is gone: say how long or
  how far, and offer a way out.
- Here: a tap reacts at once (pressed or busy state). An estimate or coach answer takes seconds: say what is happening,
  keep the input visible, let them leave and come back. Progress is real or absent.

## Loading
https://www.nngroup.com/articles/skeleton-screens/
- A skeleton that mirrors the page is for full-page loads; an empty frame tells no more than a spinner.
- Here: reserve the answer area at its final size (anti-pattern on "Loading…").

## Errors
https://www.nngroup.com/articles/error-message-guidelines/
- Near the cause, noticeable by more than colour, weight matching the impact, and not before the person is done.
- Say exactly what is wrong in plain words, offer a way out, no blame, no humour.
- Keep the input. If the likely fix is known, offer it as a choice.
- Here: every error code maps to a visible row (`ui-states.md`); a reused error must fit its new place (anti-pattern).

## Empty states
https://www.nngroup.com/articles/empty-state-interface-design/
- An empty area raises the question whether it is loading, broken or really empty. Answer it.
- Never say "nothing here" while still loading.
- Use the room to say what will appear and to start the task.
- Here: name what is needed and how far along it is ("2 van 5 ochtenden"). Nothing for functions that are off.

## Confirmations and undo
https://www.nngroup.com/articles/confirmation-dialog/
- Ask only before something serious or final. Asking for routine actions teaches people to tap through.
- Name the thing and the consequence. Buttons say what they do ("Verwijder maaltijd"), not yes and no. The dangerous
  one is not the default.
- Undo is better than asking.
- Here: aim for undo on what can be put back (an entry, an answer) and a confirmation on what cannot (wiping data,
  removing a key). Check what the screen's ADR says first.

## Slips and defaults
https://www.nngroup.com/articles/slips/
- Slips happen to people who know the app well. Constrain impossible input, suggest, format forgivingly.
- Here: a default must be likely and visible. An answer about feeling is never pre-filled.

## Forms
https://www.nngroup.com/articles/web-form-design/
- Short, one column, label close to its own field, field as wide as its content, requirements shown beforehand.
- A placeholder is not a label. Two or three options are visible, not in a dropdown. No "clear" button.
- Here: the keyboard fits the field (decimal for kg), and the unit stands next to the number.

## Touch targets
https://www.nngroup.com/articles/touch-target-size/ (at least 1 × 1 cm, larger when moving);
https://www.w3.org/WAI/WCAG22/Understanding/target-size-minimum.html (24 × 24 CSS px as the AA floor)
- Seeing it is not the same as being able to hit it. Small targets next to each other cause the wrong tap.
- Here: ≥ 44 pt with ≥ 8 between them, Energie ≥ 56. One centimetre is more than 44 pt on an iPhone, so the main action
  of a screen is larger than the minimum.

## Progressive disclosure
https://www.nngroup.com/articles/progressive-disclosure/
- First what most people need most of the time, the rest on request. Two levels; a third means the structure is wrong.
- The way down is visible, and its label says what is behind it.
- Here: verdict, then reasons, then numbers. "Meer" is not a label; "Waarom dit advies" is.

## Charts at a glance
https://www.nngroup.com/articles/dashboards-preattentive/
- Length and position are read quickly and precisely. Area, angle and hue are not: no pie, donut or gauge for an amount
  that has to be compared. Hue separates kinds, it does not order them.
- Here: the sentence first, the chart as its evidence. Direct labels, the person's normal as a band, gaps stay gaps.
