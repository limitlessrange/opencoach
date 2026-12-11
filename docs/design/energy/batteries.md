# Lichaam, gevoel en hoofd: the daily check, screen by screen (design, plan BT1)

- Status: **proposal for BT4 (web) and BT5 (app)** (ui-ux-designer, 2026-12-07). Builds on `docs/design/energy/proposal.md`
  (the Energie design, accepted as ADR 0034 §15) and changes only block 4 of the day view, the check flow and one consent row.
- Binding inputs: ADR 0035 (§1-§3, §4.1, §7), ADR 0034 §6.4, §11.2 (the acceptance list), §12, §15;
  `agent-os/standards/frontend/design-anti-patterns.md`; the current code (`CheckCard.tsx`, `EnergyDayView.tsx`,
  `EnergySheet.tsx`, `day.css`, `energy.css`).
- Mocks: static HTML in `batteries/` that link the **real** stylesheets (`frontend/app/globals.css`, `ui.css`,
  `components/energy/energy.css`, `day.css`) plus the proposed `batteries/batteries.css`. Synthetic person, Monday 7
  December 2026 (group B), yesterday Sunday 6 December (group A). `mock.css` and `bt.js` are mock-only.
  - `step.html?n=1-10&y=1&stored=<i>&saved=1&state=pending|failed&tap=<i>&ans=3,2,_,…&item=<KEY>&frame=1&large=1`
  - `board.html?set=steps|more&large=1`: every step variant in real 390 px frames, each reporting its fit.
  - `cards.html?set=today|other&large=1`: block 4 in all its states.
  - `day.html?t=10|17|20&card=new|partial|complete&large=1`: the card's place before and after 16:00.
  - `consent.html?view=sheet|day&large=1`: consent `energie-2`.
- Shots: `batteries/shots/` (index in §12). Words: §7 of ADR 0035 plus **one** new row (§10).

**In one paragraph.** The old card with five tiredness words becomes a card that opens a full-screen question flow. On
every screen he sees one sentence and five answers, always in the same place. One tap saves and the next sentence
appears. A small row of ten squares and the word "Opgeslagen." show what has been saved so far. "Sluiten" is always top
right, and closing loses nothing: the card then says "3 van 10 ingevuld · Wat je al invulde, is bewaard." with
"Verder". When all three parts have a score, the card shows three plain rows: the name, an ink bar on a 0-100 track
and the number. There is no colour verdict and nothing on the Body Battery chart. Large text makes everything bigger,
and the whole question screen still fits on a 390 pt iPhone without scrolling (measured, §2.6).

---

## 1. The person and what follows from it

The person has limited energy (e.g. after an illness or injury). He tires fast, reads slowly when tired, and uses the
iPhone home-screen web app, usually with "Grote letters en veel contrast" on. So, on top of ADR 0034 §11.2:

- **One decision per screen** (ADR 0035 §2.1). Each screen has one sentence, five answers and three verbs that never
  move: Vorige (top left), Sluiten (top right), Sla over / Volgende (bottom right).
- **The answers stay in place.** The statement reserves the height of the longest sentence (three lines on a phone, two
  in the wide panel). The hint and the failure line share one slot of one target height. So "Klopt helemaal" sits at
  the same height on all nine screens (measured: the first answer starts at 365 px with large text, 341 px without,
  on every statement screen; §2.6). He aims where it was and hits it.
- **No doubt about what was saved.** Three cues say the same thing: the filled square, the word "Opgeslagen." right
  after a save, and the card's "{n} van 10 ingevuld" plus "Wat je al invulde, is bewaard.". None of them moves, fades
  or times out.
- **Nothing happens by itself.** There is no animation between screens, no auto-advance timer, no swipe between
  questions, no toast and no spinner.
- **Mistakes cost one tap.** "Vorige" shows the stored answer selected, and a new tap replaces it. "Aanpassen" opens
  screen 1 with all answers selected.

---

## 2. The step screen (ADR 0035 §2.1-§2.3)

### 2.1 Layout (phone; top to bottom)

```
‹ Vorige                                   Sluiten     bar, 56 high: en-textbtn (en-text 600, underlined, 22 px chevron)
Vraag 4 van 10                        ✓ Opgeslagen.     bt-progress: en-small; "Vraag" 640 ink, "Opgeslagen." 560 ink2
■■■ □□□ □□□ □                                           bt-tally: 3 · 3 · 3 · 1 squares; a 3 px ink bar under "here"
    ‾
Gevoel                                                  bt-part (h2): en-text 720, wdth 92
Ik voelde me vandaag rustig vanbinnen.                  bt-statement: en-head 520, lh 1.3, min-height 3 lines
                                                        (reserved: answers never move)
Kies hoe goed deze zin klopt voor vandaag.              bt-slot (min 56): the hint, en-small ink2 | the failure line
┌ Klopt niet ──────────────────────────────┐            ed-opt × 5 (radiogroup), 56 min, 8 apart, scale order 0 → 4
┌ Klopt een beetje ────────────────────────┐
┌ Klopt half ──────────────────────────────┐
┌ Klopt grotendeels ──────────────────────┐
┌ Klopt helemaal ──────────────────────────┐
                                       Sla over ›       bt-foot: en-textbtn, right; "Volgende ›" (680) with a stored answer
░░░░░░░░░░░░░░░ home indicator (env(safe-area-inset-bottom)) ░░░░░░░░░░░░░
```

- **Frame:** the Energie sheet frame (`en-scrim` > `en-sheet` > `en-sheet-in`, energy.css). On a phone it fills the screen
  on `bg` and covers the tab bar. From 700 px it is the 38rem `surface` panel, with answers on `surface2`. There is no
  visible sheet title. The dialog's name is `battery.title` (`aria-label`), so the first read is the sentence and not
  a header.
- **Screen 1** has no "Vorige". The bar keeps its 56 px, so nothing below it moves.
- **The tenth screen:** the progress line and tally stay. There is no part name and no hint. The question
  (`energy.check.overLimit` / `…Yesterday`) is the `h2` in the statement style at 600. "Ja" and "Nee" sit side by side
  (`ed-opts ed-two`, the app's two-answer pattern), with "Sla over" / "Volgende" under them. A stored answer is shown
  the same way as on the other screens.
- **Wide (≥ 700 px):** the same order in the panel. The statement reserves two lines, because the longest one (62
  characters) needs two at 20 and at 26 px in 38rem.

### 2.2 The answers

- These are the current `ed-opt` radios (day.css), unchanged. Each is 56 px minimum, 8 px apart, on `surface2` with a
  1 px `edge` ring (2 px with large text), with the label left at `--en-text` and `lh` 1.2. The order is top to bottom,
  0 "Klopt niet" to 4 "Klopt helemaal". The words carry the direction, with no numbers, colours or faces.
- **Stored** (`aria-checked="true"`): a `surface` fill, a 2.5 px `ink` ring, weight 680 and a 24 px check on the
  right. Shape and weight mark it; colour alone never does.
- **On its way** (`data-pending`, one request at a time): the tapped answer gets the stored look without the check: a
  `surface` fill, the 2.5 px ring and weight 680 (design review S1: with large text the ring alone barely differed). All
  five answers, "Vorige" and "Sla over"/"Volgende" are `aria-disabled="true"` and ignore taps. They are never
  `disabled`, so focus stays on the tapped answer (anti-pattern 2026-12-05). "Sluiten" stays active. Closing does not
  cancel the PUT, and the card uses its 200 body when it lands.
- Roving tabindex: the stored answer, or the first one, is the single tab stop.

### 2.3 What a tap does (ADR 0035 §2.2, §2.3)

| He does | Request | Then |
|---|---|---|
| taps an answer (none stored, or a different one) | `PUT /api/energy/batteries/{date}` with only that key | on 200: the next screen, instantly; it shows "Opgeslagen." and the square is filled |
| taps the stored answer | none | the next screen, also with "Opgeslagen." (it is true: it is stored) |
| "Volgende" (stored answer, no tap) | none | the next screen, no cue |
| "Sla over" | none | the next screen, no cue; the square stays open |
| "Vorige" | none | the earlier screen with its stored answer selected, no cue |
| "Sluiten" / Escape | none | the flow closes; focus goes to the card's heading (the button he came from may now be another one) |
| anything on screen 10 that moves on | as above | the flow closes; focus goes to the card's heading (ADR §2.5) |
| a failed save | the PUT failed | the screen stays; the tapped answer is not shown as stored; the slot shows the failure line (§2.4) |
| a 400 `BATTERY_INVALID` `field: date` | | the flow closes, the day is read again, the card shows `battery.error.date` (§3.6) |

"Opgeslagen." belongs to the screen it appears on and goes with that screen's next tap or failure. It is never shown
next to "Niet opgeslagen.".

### 2.4 The failure line

The hint slot becomes `<p class="bt-fail" role="alert">`: `energy.saveFailed` "Niet opgeslagen." in `--en-text` 640
with a 3 px ink rule at the start (the error-line look, not a tinted box), then the text verb `energy.retry` "Opnieuw".
"Opnieuw" sends the same answer again; on 200 the flow moves on. Tapping any answer also retries. The slot keeps its
56 px, so the answers do not move. The line sits right above the answers, where his eyes are, and the alert announces
it once.

### 2.5 Accessibility

- **The page behind is hidden from assistive tech.** While the step dialog is open, set `inert` on every child of
  `<body>` except the dialog's portal container, and remove it on close. Also keep `role="dialog"`, `aria-modal="true"`
  and the focus trap of `Sheet`. `aria-modal` alone is not reliable with VoiceOver on iOS, and `inert` is (Safari ≥
  15.5). Do not add `aria-hidden` on top, because together they stop VoiceOver from leaving the dialog when it reads
  line by line (TPGI). This is worth doing for every Energie sheet, but the step screen needs it now.
- **Focus on every screen change** goes to the progress line (`<p class="bt-progress" tabindex="-1">`).
  "Opgeslagen." comes first in its DOM and is placed visually right (`order`), so a screen reader says "Opgeslagen.
  Vraag 4 van 10". `aria-describedby` on the progress line points to the part heading and the statement, so the one
  focus reads progress, part and statement in that order (ADR §2.2). Swiping on reaches the hint, then the radios.
- **Radio group:** `role="radiogroup"` `aria-labelledby` the statement and `aria-describedby` the hint. The arrow keys
  move focus. Enter or Space chooses, which saves. An arrow never saves (`onRadioKeys`, unchanged).
- **The tally** is `aria-hidden`: "Vraag 4 van 10" and the card's "{n} van 10 ingevuld" say the same in words.
- **Escape** = Sluiten. The tab order is: Vorige, Sluiten, the radio group (one stop), Sla over/Volgende, and Opnieuw
  when it is shown.
- **No motion,** so `prefers-reduced-motion` has nothing to remove. The 100 ms press of the shared button stays.

### 2.6 It fits: measured at 390 and 360 with large text

The iPhone home-screen web app with the default status bar (`layout.tsx`: `statusBarStyle: "default"`,
`viewportFit: "cover"`) has a 797 pt tall web view whose bottom 34 pt is the home-indicator inset. That leaves **763
pt** for the controls. The mocks draw that frame (`frame=1`; hatched band = the inset), and `fit()` measures where the
last control ends:

| Screen | Width | Text | Last control ends | Answers start | Shot |
|---|---|---|---|---|---|
| Statement (screen 4, "Opgeslagen.") | 390 | large | **741 / 763** | 365 | `step-large-390-{light,dark}` |
| Longest statement (`BODY_PAIN.yesterday`, 62 characters, 3 lines) | 390 / 360 | large | **741 / 763** | 365 | `step-longest-large-{390,360}-light` |
| Statement | 360 | large | 741 / 763 | 365 | `step-large-360-{light,dark}` |
| Failure line in the slot | 390 | large | 741 / 763 | 365 | `board-more-large-1760-*` (frame 1) |
| Tenth screen | 390 | large | 353 / 763 | 233 | `board-more-large-1760-*` (frames 2, 4) |
| Statement | 390 / 360 | normal | 717 / 763 | 341 | `step-{390,360}-{light,dark}` |

There are 22 pt to spare at the worst case. In Safari's browser tab (not the home-screen app) the toolbars take about
100 pt more. There the screen scrolls by a few lines at large text, which is accepted: he uses the home-screen app.

**App ruling (BT5 fix round, design review S1).** The app's ET type grows with "Grote letters" and with the system size
(role 28 at AX1, cap 36.8 at AX3 and up), so the screen above is not a fixed height there. The growth stays. The rhythm is
tightened instead (8 pt between the controls, 8 pt vertical padding in an answer, one verb size) so all five answers stay
visible from AX1 up. At AX3 and up a short scroll to the bottom verb ("Volgende" / "Sla over") is accepted; a stored
answer that moves on by itself (B5) makes the verb a rare tap. The statement reserves three lines and the hint/failure
slot the taller of the hint and the stacked failure block ("Niet opgeslagen." on its own line, "Opnieuw" under it; fix
round 2), so the answers do not move between screens at AX1, AX3 or AX5. On the tenth screen this leaves an empty band
above Ja/Nee; the lead accepts it (2026-12-07): the answers stay where his thumb expects them. The check slot is reserved on
every row; at the cap the chosen answer keeps weight 400 (ring, fill and check still mark it) and the "Opgeslagen." cue
has its own reserved line.

### 2.7 Gisteren

The same flow for yesterday's nine statements, with the §7.3 sentences, `battery.step.hintYesterday` and
`energy.check.overLimitYesterday` on screen 10 (`board-more-large`, frames 3 and 4).

---

## 3. The card (block 4; ADR 0035 §2.5, §3)

The card is one `ed-panel` (surface, r 20, 16 inset, gap 12), the place of the old check card. The heading is an `h2`
`battery.title` "Lichaam, gevoel en hoofd" (`ed-h2`: `--en-head` 680, `tabindex="-1"`, the focus target after the
flow).

### 3.1 Not started

`battery.card.intro` (`en-p`), then **"Beginnen"** (`battery.card.start`) as `en-secondary en-heavy`: a full-width
56 px pill with a 2.5 px ink outline. It is not the ink fill, because the day view's one ink button is "Wat deed je?"
(ADR 0034 §11.2 "one primary action per screen"; Q-B1). "Wat is dit?" comes last (§4). `aria-haspopup="dialog"`.

### 3.2 Partial

A count row (`bt-count`): `battery.card.progress` "3 van 10 ingevuld" (`en-p` 640) and the same tally as the step
screen, with stored squares filled and no "here" bar. The tally wraps under the count when there is no room (large
text at 390). Then `battery.card.kept` "Wat je al invulde, is bewaard." (`en-p`, ink: it is the reassurance, so not
ink2) and **"Verder"** (`battery.card.resume`, `en-secondary en-heavy`). "Verder" opens the first screen without a
stored answer, in screen order.

### 3.3 Complete

- **Three rows** (`ul.bt-rows`), one per part in the order Lichaam, Gevoel, Hoofd. They share one column set (subgrid):
  `max-content | minmax(0, 1fr) | 3ch`, with 12 px between. Each row is 56 px minimum with 8 px vertical padding,
  between hairlines.
  - Name: `--en-text` 600.
  - Bar: a **12 px track** (`surface2` fill, `inset 0 0 0 var(--edge-w) var(--edge)` ring, fully rounded). The track
    *is* the scale: 0 at its start, 100 at its end, never fitted to the data. The bar is a fully rounded `ink` fill,
    `width: {n}%`. A score of 0 is an empty track: honest, not hidden.
  - Number: `--en-text` 640, tabular, `font-stretch: 84%`, right-aligned in `3ch`, so 50, 83 and 100 line up.
  - No score: `battery.score.none` "Te weinig antwoorden" (`--en-small` ink2) across the bar and number columns.
  - Screen reader: each `li` holds one `ed-sr` span with `battery.score.alt` "Lichaam: 67 van 100" (or
    `battery.score.noneAlt`). The visible name, bar and number are `aria-hidden`, so each row is read as one sentence.
- Under the rows: `energy.check.answer.overNo/overYes` "Over je grens: nee" (`en-p`) when answered.
- Then `battery.card.change` "Aanpassen" (`en-textbtn`, 56; opens screen 1 with the answers selected), then "Wat is
  dit?".
- Ink only: no red/green, no Garmin `bb` hue. The bars are self-ratings, so they never borrow the colour of the
  measured curve.

### 3.4 Gisteren

The same card, using `battery.card.introYesterday` when not started. The card never moves up on Gisteren.

### 3.5 Old days (ADR 0035 §3.4)

- **Only the old answer** (`batteries` null, `check` set): a panel without a heading, labelled by its first line.
  - `battery.old.answer` "Moeheid: **Erg moe**" (`en-p`, the word 640).
  - The over-limit line when answered.
  - `battery.old.note` "Toen vroeg de app hoe moe je was." (`en-p2`).
  - No verb.
- **Both:** the rows and the over-limit line first, then a hairline, then "Moeheid: …" and the note. The old row's own
  over-limit line is not repeated: one "Over je grens" line per day.
- **A past date** (the API allows it; the web does not link it today): rows only, no verb.

### 3.6 Midnight passed (`battery.error.date`)

After the 400, the day is read again (`editable: false`). The card shows `battery.error.date` "Deze dag kun je niet
meer aanpassen." as `en-p en-rule` with `role="alert"` at the top, then the rows (with "Te weinig antwoorden" where a
part has fewer than two answers) and no verb. Focus goes to the card's heading. This is the one place where a web user
sees "Te weinig antwoorden".

The re-read can also answer `batteries: null` (nothing stored, no longer editable): the card then keeps its heading and
the alert and shows no rows; see ADR 0035 B8.

### 3.7 Where the card sits (ADR 0035 §2.6)

| When | Phone order | Wide (≥ 1100) | Shot |
|---|---|---|---|
| before 16:00, or complete | 1 · 2 · 3 · **4** · 5 · 6 | right column: 3 · **4** · 5 · 6 | `day-1000-*`, `day-2000-complete-large-390-*` |
| from 16:00 and `complete` false | 1 · **4** · 2 · 3 · 5 · 6 | right column: **4** · 3 · 5 · 6 | `day-1700-large-{390,1440}-*` |
| a day with only the old answer | the old line in block 4, never up | same | `cards-other-large-*` |

The current `EnergyDayView` rule stays, with a new condition: `up = !yesterday && checkIsDue(now) && batteries !== null &&
!batteries.complete`, decided once at render and never moved while the page is open. On a 390 phone with large text,
at 17:00 the card's "Verder" is not above the fold when the outlook row shows (design review S2); the card still moves up
above blocks 2 and 3, and the person scrolls to it.

---

## 4. The explanation ("Wat is dit?")

The explanation is `energy.explain` "Wat is dit?" as the same inline disclosure as under the number (`Disclosure
tone="explain"`, `ed-explain`: a 56 px summary at `--en-small` 600), opening to `battery.explain.1-3` (`--en-small`
ink, a hairline above). It is last in the card in every state (`cards-today-*`, "Complete, Wat is dit? open").

- **Deviation from the brief's "explanation sheet"** (Q-B2): the same two words open the same kind of thing everywhere
  on Energie. A full-screen sheet for three sentences would make "Wat is dit?" behave in two ways on one page, and it
  is one more context switch for him. The disclosure keeps the rows in view while he reads what 100 means.
- **Two "Wat is dit?" on one page:** give the card's `summary` `aria-describedby` the card heading, so a screen reader
  hears "Wat is dit?, Lichaam, gevoel en hoofd" and the two are told apart without a new word.

---

## 5. Consent `energie-2` (ADR 0035 §4.1)

- The day's `CONSENT_MISSING` state is unchanged (E8: `energy.consentMissing`, "Afspraken lezen",
  `energy.consentMissing.kept`).
- The sheet is the current `ConsentFacts` list with **`battery.consent.what`** in the "Wat we bewaren" row. Every
  other row is unchanged (`consent-large-{390,1440}-*`).
- **Proposed behaviour (Q-B3):** show `energy.consent.changed` "De afspraken zijn net veranderd. Lees ze opnieuw." at
  the top whenever the person agreed to an earlier version (`OUTDATED`), not only after a `CONSENT_VERSION_MISMATCH`.
  He agreed a week ago. Without this line the sheet looks the same as then, and he may think nothing changed.
  It uses an existing word and is not a new consent text, so no new version is needed.
- The sheet's `CONSENT_VERSION` becomes `"energie-2"` (BT4) and its "what" key `battery.consent.what`; the wipe confirm
  uses `battery.wipe.what`, and `NO_GARMIN` uses `battery.noGarmin`. All are word swaps in place, with no layout change.

---

## 6. Tokens and sizes for the builders

`batteries/batteries.css` is the production stylesheet: **copy it unchanged to
`frontend/components/energy/batteries.css`** and import it next to `day.css`. It defines no new token. It uses only
`--en-*`, `--sp-*`, `--r-*`, `--ink/--ink2`, `--surface/--surface2/--bg`, `--edge/--edge-w` and `--hair`. It has no
fixed px line height and no 44/48 px size, so `tests/largeTextTokens.test.ts` passes. Px values are drawing sizes (the
tally squares, the 12 px track, the 3 px rules), never type or line heights.

| Element | Class | Normal | Large | Notes |
|---|---|---|---|---|
| Bar (Vorige / Sluiten) | `bt-bar` + `en-textbtn` | 56 high, `--en-text` 17, 600 | 24 | underlined (`en-textbtn`), chevrons 22 stroke 2.25 |
| Progress | `bt-progress` | `--en-small` 15, lh 1.4; "Vraag" 640 tabular | 20 | "Opgeslagen." 560 ink2 + check 20 stroke 2.5 |
| Tally | `bt-tally` | 14 × 14 squares, r 3, 4 apart, groups 10 apart | same | open: inset 1.5 `ink2` ring; stored: `ink` fill; here: 3 px `ink` bar 4 px under |
| Part name (h2) | `bt-part` | `--en-text` 17, 720, wdth 92, lh 1.2 | 24 | 20 px above (`--sp-5`), 6 under |
| Statement | `bt-statement` | `--en-head` 20, 520, lh 1.3, min 3 lines | 26 | min 2 lines from 700 px; `text-wrap: pretty` |
| Slot | `bt-slot` | min 56 (`--en-tap`), 8 above | same | hint `--en-small` ink2; failure `--en-text` 640 + 3 px ink rule |
| Answers | `ed-opts bt-answers` + `ed-opt` | 56 min, 8 gap, `--en-text`, 16 above | 24 | as day.css; pending = the stored look without the check (fill, ring, weight 680; S1) |
| Sla over / Volgende | `bt-foot` + `en-textbtn` | 56, right, `--en-text` 600 / 680 | 24 | chevron right |
| Sheet padding | `en-sheet-in bt-in` | 12 top, `--gutter` 20 sides, bottom `max(16px, env(safe-area-inset-bottom))` | same | 38rem panel and 32 bottom from 700 |
| Card | `ed-panel bt-card` | gap 12, inset 16 | same | heading `ed-h2` 20 / 26 |
| Card verbs | `en-secondary en-heavy` | 56 pill, 2.5 px ink outline | same | never ink fill (Q-B1) |
| Rows | `bt-rows` / `bt-row` | 56 min, subgrid `max-content 1fr 3ch`, gap 12 | same | hairlines `--hair` |
| Track / bar | `bt-track` / `> i` | 12 high, `surface2` + `--edge-w` `--edge` ring; bar `ink` | edge 2 px | fully rounded |
| Number | `bt-n` | `--en-text` 640 tabular wdth 84 | 24 | right in 3ch |

---

## 7. Contrast (measured, WCAG 2.x; light / dark / light IC = large / dark IC = large)

| Pair | Ratios | Rule |
|---|---|---|
| bar `ink` on track `surface2` | 16.71 / 13.73 / 18.62 / 16.47 | ≥ 3 |
| bar `ink` on panel `surface` | 18.51 / 15.55 / 20.62 / 18.41 | ≥ 3 |
| track ring `edge` on panel `surface` | 3.94 / 4.83 / 9.21 / 9.85 | ≥ 3 (the scale's end is seen) |
| track ring `edge` on track `surface2` | 3.55 / 4.26 / 8.32 / 8.81 | ≥ 3 |
| tally open ring `ink2` on `bg` (phone) · `surface` (panel) | 7.20 / 9.98 / 11.13 / 14.37 · 8.49 / 9.07 / 13.71 / 12.83 | ≥ 3 |
| tally stored `ink` on `bg` | 15.70 / 17.11 / 16.74 / 20.62 | ≥ 3 |
| text `ink` on `bg` · `surface2` (answers) | 15.70 / 17.11 / 16.74 / 20.62 · 16.71 / 13.73 / 18.62 / 16.47 | ≥ 7 |
| text `ink2` (hint, "Opgeslagen.", "Te weinig antwoorden") on `bg` · `surface` | 7.20 / 9.98 / 11.13 / 14.37 · 8.49 / 9.07 / 13.71 / 12.83 | ≥ 7 |
| answer ring `edge` on `bg` · `surface2` | 3.34 / 5.32 / 7.48 / 11.03 · 3.55 / 4.26 / 8.32 / 8.81 | ≥ 3 |
| selected ring `ink` on `surface` | 18.51 / 15.55 / 20.62 / 18.41 | ≥ 3 |

Every pair passes in all four palettes. `ink3` is not used.

---

## 8. ADR 0034 §11.2 checklist

| Rule | Here |
|---|---|
| Body ≥ 20 (24), nothing < 16 | *Amended by ADR 0035 B11 (2026-12-07, owner):* with "Grote letters" off Energie uses the app's normal sizes; the floors hold with it on. Statement 20/26, answers and verbs 17/24, meta (`--en-small`) 15/20; nothing smaller. Targets stay 56 and the reserves stay in lines |
| Text 7:1, graphics 3:1 | §7 |
| Targets ≥ 56, 8 apart | every verb, answer, summary and retry is 56 high; answers 8 apart; tally and bars are not targets |
| ≤ 6 blocks, one primary | the card is block 4; "Beginnen" / "Verder" are heavy outlines; the one ink button stays "Wat deed je?" |
| No carousel, swipe or long press | one screen at a time by taps only; no swipe between questions |
| Chart unchanged | the parts are never drawn on it (ADR 0035 §3.2) |
| B1, ≤ 15 words a sentence | §7 rows checked (§10); the one new row is one word |
| Never colour alone | stored = ring + check + weight; tally = fill vs ring + words; scores = bar length + number |
| No motion | instant screen change; no timer, no toast |
| Mistakes undoable | answers are editable via Vorige / Aanpassen (last answer wins), today and yesterday |

---

## 9. Anti-patterns

**Avoided:**
- faces, stars or emoji on the scale (five words);
- traffic-light colours on the scores (ink only);
- a ring or gauge per part (bars on a fixed 0-100 track with the number);
- a timed "saved" toast (a still word that leaves with the next tap);
- a pre-selected answer (none);
- a disabled focused button (`aria-disabled`);
- a tinted error box (ink rule);
- a progress dot row that only shows position (the tally shows what is stored);
- "AI" framing (none).

**Proposed standard entries** (verbatim in the hand-back):
1. "A one-question-per-screen flow whose answer buttons follow the question text, so they move up or down from one
   screen to the next. The person aims where 'Klopt helemaal' was and hits the one above. It is what a flex column
   does by default. Reserve the longest question's height, so the answers stay put on every screen."
2. "A step indicator that shows only where you are (dots, 'step 6 of 10') and not what was saved. After a skip or a
   'back', it looks the same whether five or three answers are stored. It is the wizard-kit default. Mark the stored
   answers themselves."
3. "A save confirmation as a toast that slides in and fades out on a timer. It is generic, and a slow reader misses it.
   Say 'Opgeslagen.' in a fixed place on the next screen, and remove it only with the next action."

---

## 10. Words: amendment of ADR 0035 §7 (for the lead to commit) and the §7 sign-off

One row is missing: the save cue. "Opgeslagen." is one word, B1, says nothing of the earlier method, and contains no
part name or answer word.

```
#### 7.8 Amendment (designer, BT1, 2026-12-07): the step screen
Shown at the top right of the next step screen after a tap was saved (design batteries.md §2.3); it goes with that
screen's next tap or failure.

| key | NL | EN |
|---|---|---|
| battery.step.saved | Opgeslagen. | Saved. |
```

**§7 sign-off:** every §7.1-§7.7 row was read on its screen in the mocks.
- No row names the earlier method or says "batterij"/"battery".
- No sentence is longer than 15 words.
- The answer words fit one line in a 390 answer at 24 px.
- The longest statement (62 characters) fits the reserved three lines at 360 with large text.
- §7 is signed off with the one addition above. Rows reused from ADR 0034 §12: `energy.close`, `energy.saveFailed`,
  `energy.retry`, `energy.explain`, `energy.check.overLimit(Yesterday)`, `energy.check.yes/no`,
  `energy.check.answer.overYes/overNo`, `energy.check.4` (the old line), `energy.consent.*` (sheet frame),
  `energy.consent.changed` (Q-B3).

---

## 11. Questions for the lead

| # | What | Why | Needs |
|---|---|---|---|
| Q-B1 | "Beginnen" and "Verder" are heavy outline pills, not the ink fill ADR 0035 §2.5 calls "primary" | ADR 0034 §11.2 allows one primary per screen, and that is "Wat deed je?". Two ink pills compete, most of all from 16:00, when the card sits above the chart | the lead's OK (a wording note in §2.5) |
| Q-B2 | "Wat is dit?" on the card is the inline disclosure, not a sheet | the same words open the same kind of thing as under the number; less context switching | the lead's OK |
| Q-B3 | `energy.consent.changed` shows whenever the consent is OUTDATED | he agreed before; the line says why the text is back | the lead's OK (behaviour, existing word) |
| Q-B4 | `inert` on the background of the step dialog (and ideally every Energie sheet) | VoiceOver on iOS does not reliably honour `aria-modal` alone | none (implementation detail for BT4; BT5: the native modal already isolates) |
| Q-B5 | The tap on the stored answer also shows "Opgeslagen." | the same action gives the same feedback, and it is true | none |

BT5 (app): the same order, slots and sizes in pt. The answers use the app's radio row with the check. `inert` is not
needed, because a full-screen modal isolates accessibility by itself. The tally is a `Row` of 14 pt squares.

---

## 12. Shot index (`batteries/shots/`, every run exit 0, no horizontal overflow)

`<name>-<width>-<scheme>.png`. 390 = iPhone, 360 = small Android, 1440 = desktop. The boards (1760) hold real 390 px
frames.

| Screen | Files |
|---|---|
| Step, screen 4 after a save | `step-390-{light,dark}`, `step-360-{light,dark}`, `step-large-390-{light,dark}`, `step-large-360-{light,dark}`, `step-1440-{light,dark}` |
| Step, longest statement | `step-longest-large-{390,360}-light` |
| Screen 1, after a save, Vorige with a stored answer, the tap on its way | `board-steps-large-1760-light` |
| Failure, tenth screen, Gisteren step, Gisteren tenth | `board-more-large-1760-{light,dark}` |
| Card: not started, partial, complete, complete + explanation | `cards-today-{390,360}-{light,dark}`, `cards-today-large-390-{light,dark}` |
| Card: Gisteren, old day, both, midnight passed, past date | `cards-other-large-390-{light,dark}` |
| Place before 16:00 | `day-1000-{390,1440}-{light,dark}` |
| Place after 16:00 (not complete) | `day-1700-large-{390,1440}-{light,dark}` |
| Complete in the evening (back in block 4) | `day-2000-complete-large-390-{light,dark}` |
| Consent `energie-2` | `consent-large-{390,1440}-{light,dark}` |

To reproduce one run at a time, use for example
`node tools/screenshot.mjs "file://$PWD/docs/design/energy/batteries/step.html?n=4&saved=1&frame=1&large=1" --widths
390,360 --schemes light,dark --out docs/design/energy/batteries/shots --name step-large --eval "fit()"`. The boards
need `--wait-for "body[data-done]"`.

References:
- W3C COGA, "Making Content Usable for People with Cognitive and Learning Disabilities",
  https://www.w3.org/TR/coga-usable/. The patterns used here: one thing per page (one decision per screen); a
  consistent design (answers in a fixed place, the same "Wat is dit?" everywhere); help the user avoid and correct
  mistakes (Vorige, Aanpassen); no timers (no toast, no auto-advance); "show progress" (the tally and the count).
- WCAG 2.2, https://www.w3.org/TR/WCAG22/: 1.4.6 (7:1 text), 1.4.11 (3:1 for the bars, track and rings), 2.5.8 (target
  size), 3.2.3/3.2.4 (consistent navigation and identification: fixed verbs, one meaning for "Wat is dit?"), 1.3.2
  (meaningful sequence: "Opgeslagen." first in the DOM).
- web.dev, "The inert attribute", https://web.dev/articles/inert (Safari ≥ 15.5). TPGI, "The current state of modal dialog
  accessibility", https://www.tpgi.com/the-current-state-of-modal-dialog-accessibility (why not `aria-hidden` together
  with `inert`). a11ysupport.io, `aria-modal`, https://a11ysupport.io/tech/aria/aria-modal_attribute (partial support
  with VoiceOver on iOS).
