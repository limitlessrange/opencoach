# Design review: BT4 web, "Lichaam, gevoel en hoofd" (commits 979549c9 + 716a8378)

- Reviewer: ui-ux-designer (BT1 designer), 2026-12-07. Source of truth: `docs/design/energy/batteries.md` (the design),
  ADR 0035 §2-§3 and §7.9 (B1-B9).
- Render: `tools/fixture-server.mjs --port 18599` (scenarios `battery-*`, `energy-day`, server `now` pinned to
  2026-12-01T12:00:00Z) + `next dev -p 3599` on `localhost`, shot with `tools/screenshot.mjs --now 2026-12-07T<hh>:00`.
  Both servers were stopped afterwards. Shots: `batteries/review/` (all runs exit 0, no horizontal overflow, D6 primary=0).
- Large text was switched on in the page (`<html data-display="large">`, the same attribute the `gc-display` cookie
  renders). The battery fixtures answer `largeText: false`. Flows were driven by `--eval` clicks. The failure and
  midnight states used a `fetch` override in the page that answers the PUT with 500 or 400 `BATTERY_INVALID field:date`.
  So these are real renders of the built components, but the error answers were simulated.
- `batteries.css` in `frontend/components/energy/` is byte-identical to `docs/design/energy/batteries/batteries.css`
  (`diff`: no output), as ruled in §7.9.

## Verdict

**Pass, with no must-fix.** The step screen matches the design to the pixel on a real render. With large text at
390, the first answer starts at **365** and the last control ends at **741 / 763** on statement 1, on BODY_PAIN, on the
"Opgeslagen." screen and on the failure screen. These are the same numbers as the BT1 fit check (§2.6). Without large
text the numbers are 341 and 717, also as designed. The card's three states, the old-day line, the midnight card, the
16:00 move, `inert`, focus return and the insights sentences all behave as designed. Three should-fixes follow. Two
are corrections to my own BT1 design that the render exposed, and one is a small CSS gap. None of them blocks the merge.

## Checks (what was measured, where)

| Check | Result | Shot |
|---|---|---|
| Fit at 390, large text: statement + 5 answers + controls without scrolling (763 pt budget) | statement 1: answers 365, last control 741, `.en-scrim` scrollable 0. BODY_PAIN (62 chars, 3 lines): 365 / 741 / 0. After a save: 365 / 741. Failure line: 365 / 741. Tenth screen: Ja/Nee 233, last 353 | `step1-large-focus-390-*`, `step-bodypain-large-390-*`, `step-saved-large-390-*`, `step-fail-large-390-*`, `step-ten-large-390-*` |
| Answers stay at the same height | 365 on screens 1, 2, 3, 9 and after a failure (large). 341 on screens 1 and 2 (normal). Every answer is 56 high, the slot 56, the statement reserves 3 lines (2-line statements keep 3) | same, `step-stored-vorige-390-light` |
| Progress line and tally | "Vraag n van 10" left, "✓ Opgeslagen." right. In the DOM "Opgeslagen." comes first, so focus reads "Opgeslagen. Vraag 2 van 10". The tally has 3·3·3·1 groups and the "here" bar is under the current square | `step-saved-large-390-*`, `step-ten-large-390-*` |
| "Opgeslagen." cue | shows after a saved tap. It also shows after a tap on the already stored answer, with no request (B5). It is not shown after Vorige, Sla over or Volgende, and never next to "Niet opgeslagen." | `step-saved-large-*`, `step-stored-vorige-390-light`, `step-fail-large-*` |
| Vorige / Aanpassen | Aanpassen opens screen 1 with "Klopt helemaal" selected and "Volgende". Vorige shows the stored answer selected | `step-stored-vorige-390-light` (eval) |
| Pending tap | ring without the check. The answers, Vorige and Sla over are `aria-disabled`, focus stays on the tapped answer | `step-pending-large-390-light` (see should-fix S1) |
| `inert` background (B4) | while open: every `body` child except `.en-scrim` has `inert` (the shell, `#__next` div, the route announcer). After Sluiten or Escape: 0 `[inert]` left. No `aria-hidden` was added | eval in every step run, `complete-large-1000-*` |
| Focus | opening the flow and every screen change focus `.bt-progress`. Escape or Sluiten move focus to the card's `h2`, and so does the midnight error. Arrow keys move focus inside the radio group (Klopt niet → Klopt half) and never save | eval, `complete-large-1000-*`, `date-error-large-390-light` |
| Focus visible | no rule removes the global `:focus-visible` ring (2 px, 3 px large, offset 2) from `.ed-opt`, `.en-textbtn` or `summary`. `.bt-progress` and the card `h2` have their own `:focus-visible` outline. Headless Chrome without window focus never matches `:focus`, so the ring is drawn with the same values on a marker attribute (`step1-large-focusring-sim-*`). It stays clear of the neighbours (8 px gap), and it is told apart from the selected answer's inset ring and check | `step1-large-focusring-sim-390-*` |
| Contrast | the computed colours in the render equal the tokens, light / dark / large-light / large-dark: bar ink on track 16.71 / 13.73 / 18.62 / 16.47. Bar on panel 18.51 / 15.55 / 20.62 / 18.41. Track ring on panel 3.94 / 4.83 / 9.21 / 9.85, on track 3.55 / 4.26 / 8.32 / 8.81. Text ink on bg 15.70 / 17.11 / 16.74 / 20.62. ink2 text on bg 7.20 / 9.98 / 11.13 / 14.37, on panel 8.49 / 9.07 / 13.71 / 12.83. Bars ≥ 3:1 and text ≥ 7:1 everywhere | `complete-*`, eval |
| Sizes | card text 20 / 24. The note (`en-p2`), the explanation and the "Wat is dit?" summary are 17 / 20. Statement 22 / 26. Every verb, answer and summary is 56 high | eval |
| Old day "Moeheid: …" | yesterday in `battery-old-check`: a panel with no heading, "Moeheid: **Erg moe**", "Over je grens: ja", the note, and no verb. This matches `cards-other-large-390` | `old-check-yesterday-390-*` |
| Place before and after 16:00 | partial at 10:00: block 4, after "Wat deed je?". Partial at 17:00: directly under block 1. Complete at 17:00: stays in block 4. Wide (1440, 17:00): top of the right column, above "Wat deed je?" | `partial-1000-*`, `partial-1700-*`, `complete-1700-*`, `day-energy-day-1700-1440-*` |
| Midnight passed (B8, §3.6) | the flow closes. Then the ink-rule alert "Deze dag kun je niet meer aanpassen.", the rows with "Te weinig antwoorden", no verb, and focus on the heading | `date-error-large-390-light` |
| Insights | three sentences: MIND_SAME "Op dagen met boodschappen vulde je bij Hoofd meestal lager in.", the retiring FATIGUE_NEXT in its 0034 words "De dag na therapie was je meestal meer moe.", and BODY_NEXT "De dag na bezoek vulde je bij Lichaam meestal lager in.". The samenhang note "Dit zijn samenhangen in je eigen gegevens, geen oorzaken." stands above them with its ink rule. There is no cause word. Layout unchanged from E10 | `insights-{390,1440}-*` |
| Anti-patterns (§9 of the design) | the scale has no faces or colours, the scores no traffic lights, there is no toast and no timer, no answer is pre-selected, no `disabled` button takes the focus, there is no tinted error box, and the tally shows what is stored | all |

## Must-fix

None.

## Should-fix

**S1. The pending answer is hard to tell apart with large text.** `step-pending-large-390-light.png`. Design §2.2 says
"On its way: the tapped answer gets the 2.5 px ring without the check". This is my BT1 spec, and the render shows it is
too weak for the person it is for. Large text uses the increased-contrast palette, where every answer already has a
2 px `edge` ring (#4b4742 light, #c1bdb7 dark). The pending ring is 2.5 px `ink`, so the change is 0.5 px and a ring
contrast of 2.24:1 (light) or 1.87:1 (dark) against the old ring. On mobile data a save can take a second. During
that second he sees almost no response to his tap, while the answers ignore further taps. The fix is a CSS change in
the file I own. It is a design amendment, so the lead or a frontend implementer applies it:
`.bt-answers .ed-opt[data-pending] { background: var(--surface); box-shadow: inset 0 0 0 2.5px var(--ink); font-weight: 680; }`
This is the stored look without the check, so a tap looks taken at once and the check arrives with the save. Amend
§2.2 and §6 to match. It is not a must-fix: a slow save still ends in the next screen or in "Niet opgeslagen.".

**S2. Design §3.7's "Verder above the fold" does not hold on a realistic day.** `day-energy-day-1700-large-390-light.png`.
Design §3.7 says "On a 390 phone with large text, at 17:00 the card's 'Verder' is above the fold (top at about 660
pt)". On the `energy-day` fixture the number is under the limit, so block 1 adds "Onder jouw grens van 25." and the
"Vanochtend" outlook row. There the card heading starts at about 607 and "3 van 10 ingevuld" is visible, but "Verder"
starts at **784**, 21 pt below the 763 budget. The build places the card exactly as designed, so this is my claim
being optimistic, not a build fault. Proposal: correct §3.7 to "the card's heading and count are above the fold;
'Verder' may need a short scroll on a day under the limit". Changing the order is not worth it. Block 1 must stay
first, and the heading already tells him the card is there.

**S3. The old "Moeheid" line has no hairline in a new or partial card.** `day-energy-day-1700-1440-light.png`,
`day-energy-day-1700-large-390-light.png`. Design §3.5 says "Both: … then a hairline, then 'Moeheid: …' and the
note". The hairline rule (`.bt-rows + .bt-old, .bt-lines + .bt-old`) covers only the complete card. In the partial
card (the `energy-day` fixture holds both a check and three battery answers) "Moeheid: Erg moe" follows the "Verder"
pill with no separator, so it reads as part of the action group. Per the BT2 ruling this combination can only arise
on the deploy day, so the impact is small. Fix in `batteries.css` (my file, a one-line amendment):
`.bt-card .en-secondary + .bt-old { padding-top: var(--sp-3); border-top: 1px solid var(--hair); }`

## Nits

- **N1.** `inert` also lands on `next-route-announcer` and the `script` elements, because the loop takes every body
  child. This is harmless: the announcer is not needed while the dialog is open, and the attribute is removed on
  close. No change.
- **N2.** The `energy-day` contract fixture (`energy-day-ok-mixed`) has an old `check` and a partial `batteries` on
  the same date. That is a deploy-day-only combination, and it is what most Energie scenarios now show. The fixture
  is a byte copy of the ADR fixture, so this is the lead's or backend's call. A design shot of an ordinary partial day
  needs `battery-partial`, which has no Garmin curve.

## Not covered on a render

- The Gisteren flow (statements in §7.3 wording, `hintYesterday`, `overLimitYesterday`): no fixture has yesterday's
  `batteries` (`_base` and `battery-old-check` answer yesterday with `batteries: null`). The vitest suite holds it.
  Add a `battery-yesterday` scenario if a render is wanted.
- The wide (≥ 700 px) step panel: the brief asked 1440 only for the day view and insights. BT1 shots `step-1440-*` hold the design.
- The consent sheet `energie-2` (Q-B3, B7): not in this brief.
- Real `:focus-visible` from a hardware Tab: headless Chrome has no window focus. A simulator or desktop Safari pass
  would close this.
