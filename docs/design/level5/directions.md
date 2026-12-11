# Level 5 design round: three directions for the experience home

> **Superseded (2026-11-21, Level 6) by [`docs/design/system.md`](../system.md).** Kept as history; where it disagrees with the system, the system wins.

- Status: **prototypes for the user's pick** (spec `agent-os/specs/2026-11-20-1440-experience-home/`, Task 2).
  The pick goes in `choice.md`. Date 2026-11-20. Owner: `ui-ux-designer`.
- Clickable: `cd frontend && npx next dev -p 3005`, then `/prototype` (index), `/prototype/a`, `/b`, `/c`. No backend
  calls; nothing is saved. Shared mock morning in `frontend/app/prototype/mock.ts`: readiness 85 but sleep 1:48 short,
  lower back sore after Wednesday's basketball (follow-up due), Thursday morning run (morning 1 = today), one insight
  with N (4 of 5) and one "not enough data yet (2 of 5)".
- Shared parts (identical in all three, so the comparison is about layout and mood):
  - `BodyMap.tsx` + `body-parts.ts`: our own segmented-figure SVG, front and back, 35 ids (`calf-left`,
    `lower-back`, ...) in 19 groups. Every part is a focusable `role="button"` with a name and state ("Left calf:
    stiff, mild"). Tap or Enter opens an inline picker (stiff / sore / pain x mild / moderate / bad, Save / Not any
    more / Cancel); focus returns to the part. Below 40rem one view at a time (Front/Back switch), so the smallest part
    (hand, Achilles) is about 24 px at 360. The "Marked" list labels the figure directly (no legend), and "All body parts as a list" is the
    screen-reader and keyboard fallback. Severity uses one ordered ochre ramp, not the good/bad colours.
  - `FollowUp.tsx`: the question, Better / Same / Worse / Gone as one segmented radio group, then the optional
    "It came from / It was helped by: <workout>" tag, Save, a confirmation, and "Change answer".
  - `shared.tsx`: the pain insight with a **tally** (one square per occasion, filled = the claimed outcome, words
    carry the direction, no green/red), the progress slots for "2 of 5", the guardrail line, and the Day details link.
- All three keep the Morning edition tokens (paper, ink, Newsreader + Plex, hairline and section rules). The one-line
  call is the same template output everywhere: "Move today, but keep it easy." with 3 reasons that match the strain
  signs (short sleep, sore back) instead of contradicting them.

Screenshots (scratch, not committed): `<scratchpad>/shots/prototype-<a|b|c>-<360|1440|3440>-<light|dark>.png`.
None of the 18 shots overflows horizontally.

---

## A: "Check-up"

**Idea.** The body is the page. At 1440 the big front and back figure takes the left half and stays in view while
you scroll. Beside it comes the morning question ("Before anything else"), then "So today" with the call, then the
last workout and the patterns. You fill in a chart; the coach answers.

- **Good at:** it is the direct form of the user's request (a body picture, "this part hurts" is clickable). Marking a
  part is the most obvious action of the three. The follow-up sits right next to the dashed lower back it is about.
- **Bad at:** the call is the third thing you read, so "can I train hard today?" is not answered first. That breaks
  `direction.md` §1.1, unless the user wants the body first. On a pain-free day a big empty figure is a lot of page
  for nothing. At 360 the figure pushes the call below the first two screens.
- Screens: `prototype-a-1440-light.png` (also 360 / 3440, light / dark).

## B: "Morning note"

**Idea.** The call is the headline (Newsreader display), with three numbered reasons under it. Next comes "How you
got here", a short timeline in plain words: Wed basketball, Thu back sore, Thu run, last night's sleep, then **this
morning's question**, inline in the timeline. The body map sits behind "Something else stiff or sore?". The margin
column holds the run as a clipping (big line, then "the morning after") and the patterns.

- **Good at:** it answers "what does it all mean?" first and literally. The timeline shows *why*: basketball, then
  sore back, then a short night. It continues the shipped Morning edition, so it costs least to build. It is the
  calmest on a normal day.
- **Bad at:** the body picture, which the user asked for by name, is hidden one tap away. Logging a new part is
  less discoverable. The timeline needs a backend story template (more ADR work than A or C).
- Screens: `prototype-b-1440-light.png` (also 360 / 3440, light / dark).

## C: "Locker room"

**Idea.** Full-width bands of different form, sans only, big tabular numbers. A dark call band at the top holds the
call and its three reasons as facts (−1:48, Lower back, 85). Then the body band: today's question with large answer
buttons next to the figure and its direct labels. Then the run as a result sheet (8.4 / 44:10 / 5:15 / 148 / 112), then
the pattern tally set large.

- **Good at:** it reads most like an *experience* and like sport, not a report. The first read is the strongest of
  the three: the answer and the reasons are visible in one glance, with the body and the question right after. It has
  the best thumb ergonomics for the follow-up at 360 (64 px answer buttons).
- **Bad at:** it is a new look, not Morning edition: an inverted band and sans display type. Day details and the other
  pages would then look like a different app unless they follow. A dark slab every morning can feel loud, and in dark
  mode the band is only a slight tint. The result sheet's big numbers draw the eye away from the call.
- Screens: `prototype-c-1440-light.png` (also 360 / 3440, light / dark).

---

## Designer's recommendation

**B's order with A's body visible**: the headline call and reasons first, then the question with the figure always
shown beside it (A's body column, smaller), then the run clipping and the tally. If the user wants more energy, use
C's call band and result sheet in the Morning edition faces.

## Anti-patterns

Removed or avoided: no boxed cards, pills, emoji, faces or stars (the follow-up is an equal-step segmented control),
no green/red on the tally or the morning-after rows, no "AI insight" framing (N, dates and "in your data" are shown,
plus the guardrail), no legend (direct labels), no SVG text labels (all labels are HTML). Proposed new entry:
**anatomy-poster body maps** (shaded muscle illustrations, heat-map gradients across the body). They are stock
fitness-app art, and the gradients suggest a precision the log does not have. Use flat segments with one ordered ramp.

Open: the 24 px parts at 360 meet WCAG 2.2 target size (2.5.8) only just. The build should measure them. Dark-mode
"mild" (`#54402d`) is a subtle fill; the outline and the Marked list carry it.
