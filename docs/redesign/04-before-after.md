# Redesign: before and after (final design pass, 2026-11-30)

Reviewer: ui-ux-designer (read-only pass; no build, no snapshot run; existing images only).
Measured against `docs/redesign/03-decisions.md` (R1–R25), `docs/redesign.md` §8 and ADR 0024 §4.1.

## Where the images are

| Alias | Path | What it is |
|---|---|---|
| `v4/` | `docs/design/v4/app-shots/` (committed, also on `main`) | BEFORE: old UI, JVM + `sim/` simulator shots (Nov 22–23) |
| `v4final/` | `docs/design/v4/final/shots/` (committed) | BEFORE: v4 reference shots incl. `today-fold-393-*` |
| `BEFORE/` | `<scratchpad>/before/` | BEFORE: full JVM snapshot set taken 29 Nov 23:03, before the step-A commit (old Compose chrome, old tabs) |
| `SNAP/` | `mobile/ui/build/snapshots/` (worktree build dir, written 30 Nov 04:12–04:37, after step C2) | AFTER: JVM snapshots. They draw a Compose stand-in for the chrome (old sliders icon, "‹ Back" text, Compose tab bar, Week eyebrow "Coach ›"), NOT the native bar |
| `SP/` | `<scratchpad>/` | AFTER: simulator shots with the real SwiftUI shell: `shots-c2/` (iPhone 17, after C2), `shots-c2-ipad/` (iPad portrait 834 pt), `shots-c1/`, `shots-iphone/` and `shots-ipad/` (step B) |

`main` has no mobile snapshot PNGs (`git ls-tree main` holds only `docs/design/**` shots and the app icon), so
`v4/`, `v4final/` and `BEFORE/` are the full before set. `BEFORE/`, `SP/` and `SNAP/` are not durable: a reboot
or `./gradlew clean` deletes them. Copy the images under "Look at these first" into the repo if they need to last.

## 1. Per screen

Verdict: **good** = meets the decision and reads well; **issue** = see the number in §2.

| Screen | Before | After | What changed and why | Verdict |
|---|---|---|---|---|
| Vandaag, default (check-in holds the slot) | `v4/sim/iphone-today-light.png`, `v4final/today-fold-393-light.png` | `SP/shots-c2/c1-today.png`, `SNAP/today-redesign/checkin/iphone-light.png`, `…/iphone-dark.png` | Native `.inlineLarge` title "Vandaag" with the toolbar trio (R2, R3) replaces the Compose date header + sliders button. Order is now date · stair word + headline · Gepland (collapsed workout + planned meal with inline "Gegeten") · Eten │ Gewicht readouts · one prompt slot (R12–R15). The three Garmin answer cards that filled the old fold moved below it. The check-in energy track sits above the tab bar (§4.1 ruling) | good. The fold now answers "what do I do today, eat, weigh" instead of three Garmin cards. One ink action, no valence |
| Vandaag, SE (667 pt) | — | `SP/shots-c2/c2-fold-667.png`, `SNAP/today-redesign/se/se-light.png` | Third short-screen step: readout lines and charts dropped, tighter spacing, energy track above the bar (§4.1 b) | good. Tight but legible. The check-in card's top padding is visibly smaller than the other cards' (nit) |
| Vandaag, iPhone 17 Pro Max height | — | `SP/shots-c2/c2-fold-874.png` | Same order with more air | good |
| Vandaag, blocked key | `v4/today-pending-393-light.png` (old pending state, closest) | `SNAP/today-redesign/blocked/iphone-light.png`, `…/blocked-expired/iphone-light.png`, `…/blocked/iphone-dark.png` | Blocked card in the verdict place with `today.noKey` + ink "Instellen"; plan block hidden; slot continues with the check-in (R13, §8.1) | good |
| Vandaag, coach proposal | `BEFORE/plan-today-planned/iphone-light.png` | `SNAP/today-redesign/proposal/iphone-light.png` | Proposal in the prompt slot, "Doe maar" Secondary + "Hou het plan" Plain (R13, D6) | good |
| Vandaag, Sunday draft | `BEFORE/plan-today-draft-door/iphone-light.png` | `SNAP/today-redesign/draft/iphone-light.png`, `…/iphone-long-light.png` | Draft card in the slot; its button pushes `week:next` (R4) | issue §2-S4 (two "Je week" doors with different destinations) |
| Vandaag, Aan de slag | — (was a Settings row only) | `SNAP/today-redesign/setup/iphone-light.png`, `…/setup-pending/…`, `…/setup/iphone-long-ax5.png` | First-run card in the slot, "Niet meer tonen" + ink "Instellen" (R14); no auto-opened sheet | good |
| Vandaag, after "Gegeten" | `BEFORE/food/row-day/…` (old Fits row) | `SP/shots-c2/c1-eaten.png`, `SNAP/today-redesign/eaten/iphone-light.png` | Inline result line "… toegevoegd bij ontbijt." + "Aanpassen" (opens the editor; R15, no undo) | issue §2-M1 (Eten readout still says "Nog 820 kcal") |
| Vandaag, answered check-in | `v4/today-collapsed-393-long-light.png` | `SNAP/today-redesign/quiet/iphone-light.png` | "Meegenomen: …" + Wijzig, Dagboek › / Plek toevoegen › stay visible (R13) | good |
| Vandaag, below the fold | `v4/today-393-long-light.png` | `SP/shots-c2/b-today-end.png`, `SNAP/today-redesign/checkin/iphone-long-light.png` | Ledger, Past, Bij jou gezien, then the doors (Kracht, Fitter of voorzichtig, Alle cijfers, Dagboek) as `GcListItem`s; the generic Wat werkt / In Verloop doors are gone (D9/D33 row) | good. The opaque bar cuts the scrolled content with a visible sliver of the previous card (nit §2-N7) |
| Vandaag, AX5 | `BEFORE/settings/iphone-long-ax3.png`, `BEFORE/journal/iphone-long-ax3.png` (no Vandaag AX shot in v4) | `SNAP/today-redesign/checkin/iphone-long-ax5.png`, `…/weight/iphone-long-ax5.png` | Every M3 slot now scales (R18); the readouts stack; segmented controls wrap to rows | issue §2-S1 (mid-word breaks), §2-S2 (hierarchy flips) |
| Vandaag, iPad | `v4/sim/ipad-today-light.png` (portrait, 2 columns), `v4/today-1180-light.png` | `SP/shots-c2-ipad/c2-ipad-root-vandaag.png` (portrait 834), `SNAP/today-redesign/checkin/ipad-light.png` (1180) | Top tab bar with the five new tabs and the trio as ONE item (§4.1 a). 1180: two columns (verdict + check-in │ plan + readouts + fits/effects) | issue §2-S3 (portrait 834 pt is one stretched column; "Today wide ≥ 820" in §9.2 and the old portrait had two) |
| Gewicht page (new) | weight lived at the Week foot: `BEFORE/plan-week-accepted/iphone-long-light.png`, `BEFORE/plan-presteren-weight/…` | `SP/shots-c2/c1-weight.png`, `SNAP/today-redesign/weight/iphone-light.png`, `…/iphone-long-dark.png`, `…/weight-none/iphone-light.png` | Pushed from the Gewicht readout: readout + trend sentence + 90-day chart, Streefgewicht / Afvaltempo rows, "Tempo aanpassen", 8-week history, Je dagdoel (R16) | good overall. Nits: the readout label "Gewicht" repeats the nav title, and a 1.5 pt ink rule sits under the native bar (§2-N5). "Tempo aanpassen" is inset (§2-S6) |
| Gewicht › Tempo aanpassen (form sheet) | — | `SP/shots-c2/c1-pace-sheet.png`, `SP/shots-c2/c2-weight-saved.png`, `SNAP/food-fix/pace-form/iphone-393.png` | Contextual form sheet (R6); after a save the page keeps "Opgeslagen." (§4.1 ruling) | issue §2-S5 (truncated title; opens the whole profile form at the top) |
| Eten root (new tab) | `BEFORE/food/day/iphone-long-light.png` (pushed from Vandaag, "‹ Vandaag") | `SP/shots-c2/b-tab-eten.png`, `SNAP/redesign-shell/food-tab/iphone-light.png`, `…/iphone-dark.png`, `SP/shots-c2-ipad/c2-ipad-root-eten.png` | Eten became a tab (R1). Toolbar `+` on every root plus the in-content ink "Eten toevoegen" for thumb reach (R2). `GcDayPager` with › hidden on today | good. The pager shows only "di 1 dec"; "vandaag" (§8.3 "‹ vandaag · di 1 dec ›") appears only in the lede (nit) |
| Food add sheet | `BEFORE/food/add-search/iphone-long-light.png` | `SP/shots-c2/b-add-sheet.png`, `SP/shots-c2/b-cmd-n-add-sheet.png`, `SNAP/food/add-search/iphone-long-dark.png`, `SNAP/food-fix/add-search-widths/*.png`, `SP/shots-c2-ipad/b-cmd-n-add-sheet.png` | One sheet through `activeSheet` (R5); ⌘N opens it (R11); method row `GcSegmented` + one scan button (§4.1 c) | issue §2-S7 (4 methods wrap 2×2 at 393 pt), §2-N1 (no scan button in the simulator shot) |
| Food amount step | `BEFORE/food/add-amount/iphone-long-light.png` | `SP/shots-c2/b-food-step.png`, `SNAP/food-fix/add-amount/iphone-long-light.png` | Native back chevron + `.toolbarRole(.editor)` title "Hoeveelheid" beside the "Toevoegen" commit (R7) | good |
| Entry editor | `BEFORE/food/edit-recipe/iphone-light.png` | `SP/shots-c2/c1-editor.png`, `SNAP/food/edit-recipe/iphone-dark.png`, `SNAP/food/edit-delete/iphone-light.png` | Same grammar (Annuleren · Aanpassen · Opslaan), new `GcStepper`, slot segmented, "Verwijderen" set apart (D12) | good (barely changed, which is right) |
| Week root | `BEFORE/plan-week-accepted/iphone-light.png` (gear + "Coach ›" in the eyebrow) | `SP/shots-c2/b-tab-week.png`, `SP/shots-c2/b-week-foot.png`, `SNAP/plan-week-accepted/iphone-light.png`, `…/iphone-long-dark.png`, `SP/shots-c2-ipad/c2-ipad-root-week.png` | Native title + trio replace the eyebrow "Coach ›" and gear (R2, §8.6); weight left the foot (R16); "Wat de coach van je weet" and Koppelingen push in the Week stack (D49 row) | good. "Maak een nieuw voorstel" is inset (§2-S6) |
| Week › coach page | `BEFORE/plan-settings-coach/iphone-light.png` | `SP/shots-c2/b-week-coach-page.png`, `SNAP/plan-settings-coach/iphone-light.png` | Pushed in the Week stack instead of opening the Settings sheet (D49 row) | issue §2-S8 (coach on/off is a label-less "Uit │ Aan" segmented, not the `GcToggleRow(Switch)` from §8.11; unchanged from before) |
| Trainingen root | `BEFORE/workouts/iphone-light.png` | `SP/shots-c2/b-tab-trainingen.png`, `SNAP/workouts/iphone-light.png`, `SP/shots-c2-ipad/c2-ipad-root-trainingen.png` | Toolbar trio now on this root too (§8.8); rows on `GcListItem` (56 pt, regular-weight titles); iPad list + detail | good. No `GcFilterChips` by type in either shot (§8.8 lists them; nit) |
| Workout detail | `BEFORE/workouts-detail/iphone-light.png` (hand-drawn "‹ Trainingen") | `SP/shots-c2/b-workout-pushed.png`, `SNAP/workouts-detail/iphone-light.png`, `…/iphone-dark.png` | Native push with native back and edge swipe (R7); content unchanged | good. Nav title "Stub walk" (activity name as sent) vs headline "Wandelen" (nit §2-N6) |
| Verloop root | `v4/sim/iphone-verloop-light.png`, `v4/verloop-393-long-light.png` | `SP/shots-c2/b-tab-verloop.png`, `SNAP/v4-verloop/393-long-light.png`, `SP/shots-c2-ipad/c2-ipad-root-verloop.png` | Fifth tab with the trio (R1, R2); content unchanged | good |
| Insight pages (Alle cijfers, Herstel, Wat werkt, Dag) | `v4/herstel-393-long-light.png`, `BEFORE/insights/iphone-light.png`, `BEFORE/days/iphone-light.png` | `SP/shots-c2/b-herstel-pushed.png` (shows Alle cijfers), `SNAP/insights/iphone-light.png`, `SNAP/days/iphone-light.png`, `SNAP/v4-herstel/*` | Native pushes, in-screen swaps became routes (R7) | good. "Alle cijfers" title above the "Alle cijfers en de methode" headline repeats itself (nit §2-N6) |
| Dagboek | `BEFORE/journal/iphone-light.png` (was a tab) | `SP/shots-c2/c1-dagboek.png`, `SP/shots-c2/b-journal-pushed.png`, `SNAP/journal/iphone-dark.png`, `SP/shots-c2-ipad/b-journal-pushed.png` | Left the tab bar (R1); pushed from the check-in, the Vandaag doors and ⌘J (R4, R11). The scope switch uses the 1 pt edge, which fixes the old hairline | good. Two same-style segmented controls stacked (scope + day) compete (nit) |
| Settings root | `v4/sim/iphone-settings-light.png`, `v4final/settings-393-light.png` | `SP/shots-c2/b-settings-root.png`, `SNAP/redesign-shell/settings-root/iphone-dark.png` (full list incl. Beheer, Over), `…/settings-root-en/…`, `SP/shots-c2-ipad/b-settings-root.png` | Regrouped into [Aan de slag] · Account · Coach · Koppelingen · Gegevens · Taal · Beheer · Over (R8). The old flat Server / Garmin-sleutel groups became pages | good. `SP/shots-c2/c2-settings-root-foot.png` is identical to the root shot (it never scrolled), so Beheer/Over are proven only by the JVM shot (nit) |
| Settings › Account | `BEFORE/settings-forms/root-key/…` (old flat root) | `SP/shots-c2/b-settings-account.png`, `SNAP/redesign-shell/settings-account/iphone-light.png` | Ingelogd als, Server ›, Wachtwoord wijzigen ›, Uitloggen, then "Overal uitloggen" set apart (R8, D12) | issue §2-N4 (the logout note sits under "Verbonden", away from its row) |
| Settings › Garmin-sleutel / Agenda's / Mealie / Server | `BEFORE/settings-forms/garmin-key-*`, `links-ok`, `mealie-*` | `SP/shots-c2/b-settings-garmin.png`, `SNAP/redesign-shell/settings-garmin/iphone-dark.png`, `…/settings-calendars/iphone-light.png`, `…/settings-mealie/…`, `…/settings-server/…` | Own pages under Koppelingen (R8); removal set apart (D12); Agenda's page left ready for phone calendars (R23) | good. The root row value lost the StateSquare ("ingesteld" without ■, §8.11; nit). The Agenda's intro mentions Mealie, which now has its own page (nit) |
| Form sheet (server, profile) | `BEFORE/settings-forms/*`, `BEFORE/food/settings-coach-form/…` | `SP/shots-c2/b-settings-server-form.png`, `SP/shots-c2/b-form-sheet-profile.png`, `SP/shots-c2/c2-keyboard-form-iphone.png`, `SP/shots-c2-ipad/c2-keyboard-form-ipad.png`, `SP/shots-c2/c2-cmd-dirty-form.png` | Forms as contextual sheets with the Annuleren · title · Opslaan bar (R6). Keyboard: one gap, field visible (R10, §4.1). Commands ignored while dirty (§4.1) | good. The profile title truncates on iPhone (§2-S5) |
| Coach chat | `BEFORE/plan-chat-conversation/…` | `SP/shots-c2/c2-keyboard-chat-iphone.png`, `SP/shots-c2-ipad/c2-keyboard-chat-ipad.png` | Pushed from the toolbar Coach item (D34 row); composer sits on the keyboard with no double gap | good |
| iPad roots (all five) | `v4/sim/ipad-today-light.png`, `ipad-verloop-light.png`, `ipad-settings-light.png` | `SP/shots-c2-ipad/c2-ipad-root-{vandaag,eten,week,trainingen,verloop}.png` | Tab bar on top with Vandaag · Eten · Week · Trainingen · Verloop; trio `+` · Coach · Instellingen always visible, never in "•••" (§4.1) | issue §2-S3 (Vandaag portrait), §2-N8 (Eten/Week/Verloop rows stretch across 860 pt) |

## 2. Remaining visual and UX issues in the AFTER images

### Must (verify first; it becomes a must only if the real app does it)
- **M1 — The Eten readout does not change after "Gegeten".** Breakfast 310 kcal was added, but the readout still says
  "Nog 820 kcal · nog 90 g eiwit" (`SP/shots-c2/c1-eaten.png`). The JVM fixture shows the same thing
  (`SNAP/today-redesign/eaten/iphone-light.png`). It may only be the static mock or fixture. Check on the stub
  backend: if the readout really stays stale, the inline action looks like it did nothing (R15's whole point).

### Should
- **S1 — Words break in the middle at AX5:** "Pompoensoe|p" in the plan row (`SNAP/today-redesign/checkin/iphone-long-ax5.png`,
  top of the second screen) and "Streefgewi|cht" (`SNAP/today-redesign/weight/iphone-long-ax5.png`). At AX the
  `GcListItem` label should get the full row width (value under it, as §8.11 says), and meal names should wrap at word
  boundaries.
- **S2 — The hierarchy flips at AX5:** the headline is capped at AX3, so at AX5 "Je lijf is nog bezig met zaterdag."
  is smaller than the "Gepland" eyebrow, the "Je week ›" aside and the readout labels. "Eten"/"Gewicht" labels are
  also larger than their values ("Nog 820 kcal", "84,2")
  (`SNAP/today-redesign/checkin/iphone-long-ax5.png`). Cap the labels and eyebrows with the display roles, or let
  the readout value cap later than its label.
- **S3 — iPad portrait Vandaag is a stretched phone column** (`SP/shots-c2-ipad/c2-ipad-root-vandaag.png`): lines run
  about 860 pt, the meter about 400 pt wide, and the 5-way segmented is 820 pt wide. §9.2 says "Today wide ≥ 820" and
  the old portrait had two columns (`v4/sim/ipad-today-light.png`). The 834 pt window is probably measured after
  padding and falls under 820. Landscape is fine (`SNAP/today-redesign/checkin/ipad-light.png`), but its left column
  leaves about 250 pt empty under the verdict, and the plan card wraps "Lunch · / Pompoensoep".
- **S4 — Two "Je week" doors go to different places** (`SNAP/today-redesign/draft/iphone-light.png`): the Gepland
  aside "Je week ›" switches to the Week root, while the draft card's ink "Je week" pushes `week:next`. Give the card
  button its own existing verb (for example the `week.nextReady`/`draft.*` wording) so VoiceOver and sighted users can
  tell them apart.
- **S5 — "Tempo aanpassen" opens the full profile form at "Doel", with the pace control below it**, and the sheet
  title truncates to "Wat de coach van j…" between Annuleren and Opslaan (`SP/shots-c2/c1-pace-sheet.png`,
  `SP/shots-c2/c2-keyboard-form-iphone.png`). Scroll the form to Afvaltempo (or focus it) when opened from this door,
  and use the short `.inline` title or let it wrap. The pace choice is a 2×2 grid where only the selected cell has a
  border; it does not read as one control (same image).
- **S6 — Plain buttons sit ~16 pt in from the text column:** "Tempo aanpassen" (`SP/shots-c2/c1-weight.png`), "Maak een
  nieuw voorstel" (`SP/shots-c2/b-week-foot.png`), "Bespreek het met de coach" (`SNAP/plan-week-accepted/iphone-light.png`)
  and "Aanpassen" in result lines (`SP/shots-c2/c1-eaten.png`). `GcButton(Plain)` keeps M3 TextButton's content
  padding, so the label misses the left edge every other text uses. Use zero start padding when the button is left-aligned.
- **S7 — The add sheet's method row wraps 2×2 at 393 pt when Gepland is present** ("Gepland │ Zoeken" over "Beschrijven
  │ Snel" + scan) (`SNAP/food/add-search/iphone-long-dark.png`, `SNAP/component-gallery/iphone-dark.png` slice 3).
  The two rows read as two controls, and the second row has no selection. Fit four short labels on one row (scan
  button in the sheet bar or in the search field's trailing slot), or switch at that width to a labelled menu.
- **S8 — The coach on/off control is a label-less "Uit │ Aan" segmented** (`SP/shots-c2/b-week-coach-page.png`,
  `SNAP/plan-settings-coach/iphone-light.png`). §8.11 asks for `GcToggleRow(Switch)` with "Coach", and that component
  already exists in the gallery (`SNAP/component-gallery/iphone-light.png`, Choices section). It is unchanged from
  before, so not a regression, but it was in scope.
- **S9 — In dark mode the selected segment is weak:** for `GcSegmented(Switch)` the selected segment is *darker* than
  the track and marked only by the 1 pt edge ("Nederlands", "Zoeken", "Dagboek" in `SNAP/component-gallery/iphone-dark.png`,
  `SNAP/journal/iphone-dark.png`). The Answer style uses a light fill + check, so dark mode has two selection grammars.
  Measure the selected-vs-unselected contrast against 1.4.11 (3:1), or give the selected Switch segment the same light
  fill.
- **S10 — The snapshots misrepresent the screens they guard:** `SNAP/food-fix/ax-day/iphone-long-ax3.png` was
  captured in the loading skeleton, so it proves nothing about AX3. The JVM chrome stand-in overlaps at AX
  ("InstellingeKlaar" in `SNAP/settings/iphone-long-ax3.png`, "‹ Va/Gewicht" in
  `SNAP/today-redesign/weight/iphone-long-ax5.png`). It still draws the old sliders icon, the Week eyebrow "Coach ›"
  and "‹ Trainingen", none of which exist in the real app. Reviewers reading only snapshots will flag ghosts. Wait for
  data before capturing, and drop or label the stand-in chrome.

### Nit
- **N1** No scan button in the simulator's add sheet (`SP/shots-c2/b-add-sheet.png`); probably hidden because the
  simulator has no camera. Confirm on a device that §4.1 c's single scan button shows.
- **N2** Toolbar grouping on iPhone: Coach stands alone while gear and `+` share one glass capsule
  (`SP/shots-c2/c1-today.png`). That pairs Settings with Add; Coach + gear │ `+` would match R2's order and meaning.
  The items are icon-only on iPhone, and the speech-bubble icon for Coach is a guess for a first-time user.
- **N3** Plan row: "Ontbijt · Havermout met / appel" breaks before the last word next to the Gegeten button
  (`SP/shots-c2/c1-today.png`).
- **N4** Account page: "Daarna log je hier opnieuw in. Je andere apparaten blijven ingelogd." sits under the
  "Verbonden" status line, not with the row it explains (`SP/shots-c2/b-settings-account.png`).
- **N5** Gewicht page: the readout label "Gewicht" repeats the nav title, and a 1.5 pt ink rule under the native bar
  looks like a leftover Compose header (`SP/shots-c2/c1-weight.png`).
- **N6** Titles say the same thing twice: "Alle cijfers" over "Alle cijfers en de methode" (`SP/shots-c2/b-herstel-pushed.png`),
  and "Stub walk" over "Wandelen" (`SP/shots-c2/b-workout-pushed.png`; data-driven).
- **N7** The large title never collapses (R3, by design). Scrolled content meets the opaque bar with a visible sliver of
  the previous card (`SP/shots-c2/b-today-end.png`, top).
- **N8** iPad portrait Eten/Week/Verloop rows run across ~860 pt (name at the left, kcal at the far right)
  (`SP/shots-c2-ipad/c2-ipad-root-eten.png`). A readable max width (~680 pt) or the wide layouts would help.
- **N9** At AX5, "Plek toevoegen ›" centres and its chevron drifts to the far right, unlike "Dagboek ›" beside it
  (`SNAP/today-redesign/checkin/iphone-long-ax5.png`, end of the check-in).
- **N10** The mock data disagrees with itself: Vandaag says "Dinsdag 1 december" while Week says "Vandaag · ma 30 nov"
  (`SP/shots-c2/c1-today.png` vs `SP/shots-c2/b-tab-week.png`), and Alle cijfers shows "82" over a "57 = …" sum.
  This is fixture or clock, not design, but it makes the shots harder to review.
- **N11** Settings › Coach: the "Aanpassen" header action runs to the card edge while its label is inset
  (`SP/shots-c2/b-week-coach-page.png`).

## 3. Look at these first (10)

1. `docs/design/v4/app-shots/sim/iphone-today-light.png`: the old Vandaag, for the comparison.
2. `<scratchpad>/shots-c2/c1-today.png`: the new Vandaag in the real shell.
3. `<scratchpad>/shots-c2/c1-eaten.png`: inline Gegeten (M1).
4. `<repo>/mobile/ui/build/snapshots/today-redesign/draft/iphone-light.png`: prompt slot with the draft (S4).
5. `<scratchpad>/shots-c2/c1-weight.png`: the new Gewicht page.
6. `<scratchpad>/shots-c2/c1-pace-sheet.png`: form sheet (S5).
7. `<scratchpad>/shots-c2/b-settings-root.png`: the regrouped Settings.
8. `<repo>/mobile/ui/build/snapshots/today-redesign/checkin/iphone-long-ax5.png`: AX5 (S1, S2).
9. `<scratchpad>/shots-c2-ipad/c2-ipad-root-vandaag.png`: iPad portrait (S3).
10. `<repo>/mobile/ui/build/snapshots/component-gallery/iphone-dark.png`: dark components, the 2×2 method row and the selection cue (S7, S9).

## 4. Durable copies

Images 2–10 above are copied (state after step C2) into `docs/redesign/shots-after-c2/` (`02-vandaag-sim.png` … `10-gallery-dark.png`); image 1 is already in the repo. The scratchpad and build folders are not durable.
