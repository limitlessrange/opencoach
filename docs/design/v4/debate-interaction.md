# v4 debate: interaction designer on visual, data-viz and platform

Read: `proposal-{visual,dataviz,platform}.md`, `mock-visual/shots/today-1180-light.png`, `mock-dataviz/shots/`.
`walkthrough.md` did not exist yet when I wrote this (`walkthrough/ipad`, `walkthrough/iphone` were empty), so
the evidence below comes from the v3 shots, the user's iPad shot and the code.

## (a) Control placement and grouping on Today

- **AGREE, visual §4: phone Today has two surfaces, the answers panel and the question strip ("a form").** That is my
  model too: the check-in is the only thing you *do* on Today, so it is the only box besides the answers. Bij jou
  gezien and the door go flat on the canvas between hairlines.
- **OBJECT to the visual mock keeping the ink "Antwoorden" capsule** (`today-1180-light.png`). It is the biggest,
  darkest control on the page, and all it does is open a disclosure. Then "Opslaan" (a second ink control) appears and
  "Antwoorden" turns into "Later" under the finger. Counting taps for energy + 1 spot: Antwoorden, word, answer,
  Opslaan = 4. With chips that save on tap it is 2. **COUNTER:** the strip shows its chips open while anything is
  unanswered, and each tap saves through the existing PUTs. Platform's haptic map fits this: a selection tick on the
  tap, the success haptic once after the debounced re-read. The 5 s "Ongedaan maken" link sits on the right of the
  confirmation line. Answering everything collapses the strip to "Meegenomen … Wijzig".
- **The one primary on Today = the check-in chips.** In PENDING it is "Nu ophalen", and the chips drop to the outline
  style. Never two ink fills in one viewport.
- **Next to each other:** energy chips in one row; each spot's four answers in one row with the spot's name before
  them; "Ongedaan maken" with its confirmation; "Bij jou gezien" with "Wat werkt ›" (same topic). "Alle cijfers"
  and "Gereedheid 66 ›" go to the same place. That is fine: the shortcut sits in the eyebrow, the door at the end.
- **Kept apart:** chips never sit next to a navigating ›. On iPad the spot row is: name · day rail · chips, and only
  the spot *name* is the link (with ›), so a near-miss on a chip never navigates. Settings never sits near the
  check-in (top right on phone, sidebar foot on iPad). On the phone the sync control is in the top line; the commit
  chips are lower, in thumb reach.
- **AGREE, data-viz 3.5 + rule 11:** a HealMini needs `usual != null` and ≥ 2 days, and never appears on phone. That
  also settles my iPad spot row: without a rail the chips move left, so there is no empty slot.

## (b) Colour roles for interaction: ink only, no accent

- **AGREE.** Every spare hue is data. A blue link would read as sleep, an amber button as load, and data-viz rule 8
  bans accent in plots anyway. Ink at 18:1 is the most legible choice.
- **But discoverability must come from form, so I ask for these as binding rules** (or I object):
  1. **Every navigating row ends in a › in `ink3`** (5.97:1 on `surface`), in a fixed right column 44 pt wide. In
     v3 the Herstel chevron floats at the top right of a tall column and the spot rows have none. That gets fixed.
  2. **Chips have a visible boundary at rest**: 1 pt `edge` (3.94 light / 4.83 dark on `surface` passes 1.4.11).
     Not `surface2` fill alone, which is 1.0x:1, invisible. Selected = ink fill + ✓ glyph (not colour alone).
  3. **Inline text links** ("Wat werkt ›", "Wijzig", "Ongedaan maken", "Gereedheid 66 ›") are 600 weight + a › or
     an underline. Weight alone does not work after visual's weight budget, because 640 is also "bold number".
  4. **Pressed** = `surface2` in 100 ms (visual §6). **Focus** = 2 pt ink ring + 2 pt `bg` gap, never removed.
     **Hover** (iPad pointer, web) = `surface2`.
  5. **Disabled controls are hidden, not greyed** (the grey "Opslaan" on the spot page reads as broken).
- So: no accent, but the affordance rules above go into system.md as a table next to visual's colour roles.

## (c) iPad Today: visual's boxless ledger vs my three equal columns with spots in row 3

- **CONCEDE the box.** Visual is right: the white panel turned uneven content into dead white, and a ledger under one
  ink rule with hair column rules is better. Subgrid row-locking (label · word · line · trend · extra) does what my
  "equal height" was after, and does it better.
- **OBJECT to keeping the spots inside the Herstel ledger column.** The visual mock still ends Herstel ~180 pt below
  Presteren and Slaap. On canvas it is less ugly, but it is still a ragged bottom and still the "one column grows
  alone" problem the user's iPad shows (with 3 spots plus "en 1 andere" it is worse). Platform G10 flags the same and
  leans to "shared baseline + free-flowing extras". That fixes alignment, not the length.
- **COUNTER (keep mine, inside visual's ledger):** spots leave the Herstel column on ≥ 900 and form a full-width
  **row 3: "Even checken"**. Left 2/3: energy chips, then one row per spot: SeverityMark · **name ›** · dag N ·
  healing word · data-viz's day rail (when allowed) · four answer chips. Right 1/3: Bij jou gezien, then the door.
  The Herstel column keeps one pointer line: "2 plekken ◐ ○ ↓". Arguments:
  1. The ledger becomes truly even, because every column has the same content budget.
  2. The question sits next to the thing it asks about, so you no longer have to match "◐ Je kuit: beter?" in the
     strip with the spot line 300 pt above.
  3. Data-viz's day rail gets 2/3 width instead of a 280 pt column.
  4. Fewer boxes: strip and healing line become one block.
- Phone stays v3: spots are one line each inside Herstel (fold rule), and the open strip below asks the questions.

## (d) Platform P1: native SwiftUI shell vs Compose chrome

- **AGREE with P1.** From the interaction side it gives exactly what I asked for: edge-swipe back on every pushed
  page, a native back label, a collapsible sidebar with the window controls cleared, ⌘ shortcuts in the menu bar,
  and a tab bar that minimises on scroll and so frees thumb space. iOS 26 is the only target, so there is no fallback
  path. A hand-rolled swipe-back (P1b) is the thing users will feel as "almost iOS".
- **AGREE: Instellingen = sheet**, not a push. It is a task you come back from, and it keeps Today's stack clean.
- **AGREE: domain pages are pushed on every platform** (this drops v3's iPhone sheet; P1 makes this native).
- **COUNTER on my domain switcher:** with a native nav bar, put the 3-segment Presteren · Herstel · Slaap & stress
  picker in the toolbar's principal slot instead of a title (a title would repeat the selected segment). On web it
  is the first element of the page. Switching replaces the page instead of pushing it, so back always goes to Today.
- **AGREE with P9: flat bottom bar on web 390**, not a second capsule under Safari's.
- Required for P1: Compose screens drop their own "‹ Vandaag" links when native navigation is on
  (`LocalUseNativeNavigation`), so there is never a double back.

## (e) Refresh: pull-to-refresh + "Bijgewerkt ↻" vs the cairn stacking

- Platform says: no cairn, an 8-spoke spinner, since v3 §6 says the mark never animates. Visual says: the cairn
  stacks, 3 × 120 ms, as the refresh indicator.
- **COUNTER (both get what they need): the cairn tracks the pull itself, and nothing plays on its own.** While you
  pull, the stones appear one by one as you pass ⅓, ⅔ and the threshold (the third stone = threshold + platform's
  light haptic). Your finger builds it. It is not a loop, it encodes no body state, and it teaches the gesture. While
  fetching, the stacked cairn stays still next to "Ophalen…". No spinning, no breathing. Then the line shows "Net
  bijgewerkt", and words that changed crossfade (platform P6). Reduce Motion: the full static cairn + text. This
  amends v3 §6 only for "stones drawn in proportion to pull distance". A sync started by ⌘R, the ↻ button or
  "Nu ophalen" shows **no** cairn: the inline spinner replaces ↻.
- **Keep "Bijgewerkt 07:12 ↻" as a button** next to pull-to-refresh: pull exists on iPhone only. On iPad with a pointer, on
  web, with VoiceOver or Switch Control it is undiscoverable or unavailable. The button is the accessible equivalent
  and the one freshness readout. **AGREE with platform P3: the sidebar foot loses "Gesynchroniseerd om".** The v3
  build showed 22:11 there and 08:00 in the top line in the same shot.
- Pull on Today, Verloop and Trainingen (platform P5): agree. Not on detail pages, which re-read when you go back.

**Conceded:** the box, ink-only (visual); native shell, settings sheet, haptic map, flat web bar (platform); HealMini rules (data-viz).

## Revised position (8 bullets)

1. **One primary per screen; on Today it is the check-in.** Chips open while unanswered, a tap saves, 5 s undo; no
   "Antwoorden", "Opslaan" or "Later". "Nu ophalen" takes the primary role only in PENDING.
2. **Ink-only interaction, made discoverable by form:** a › column on every navigating row, chips with a 1 pt
   `edge` boundary + ink/✓ when selected, links 600 + › or underline, pressed and hover `surface2`, a 2 pt ink focus
   ring, and disabled controls hidden.
3. **Grouping:** chips in rows, each with its subject before it. No chip next to a ›, destructive actions never
   next to a same-style safe action. Settings, sync and the check-in sit in three separate zones.
4. **iPad Today = visual's boxless ledger (subgrid), with spots moved to a row-3 "Even checken"** (spot + rail +
   chips, 2/3 width). Bij jou gezien + the door take 1/3. Herstel keeps a one-line spot pointer.
5. **Phone Today keeps the v3 order and fold rule**: spots stay as one-line rows inside Herstel, each its own
   44 pt target with ›.
6. **Native SwiftUI shell (P1)**: edge-swipe back, the system sidebar (220), Instellingen as a sheet, domain pages
   pushed everywhere with a toolbar domain switcher, ⌘ shortcuts.
7. **Refresh:** one freshness readout "Bijgewerkt 07:12 ↻" (a button) + pull-to-refresh on the three tab roots. On
   pull, the cairn stones appear with the pull distance (never a loop), and the sidebar sync line goes.
8. **Targets and feedback:** ≥ 44 pt (chips 48, energy 56, ≥ 8 pt apart). Feedback within 100 ms, results as one
   inline line, never a toast. Haptics per platform's map (selection on a chip, success once per save).
