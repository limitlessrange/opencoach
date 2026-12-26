# v4 decision log (design lead, Level 12 step 3)

- Date 2026-11-23. Input: `plan.md`, `../v3/system.md`, `proposal-{visual,interaction,dataviz,platform}.md`, their mocks,
  `debate-{visual,interaction,dataviz,platform}.md`, the user's iPad Today (structure only, no values copied).
- **Evidence gap:** the planned simulator walkthrough did not run (`walkthrough/iphone`, `walkthrough/ipad` are empty,
  no `walkthrough.md`). Nothing here rests on simulator evidence. Three numbers therefore stay **provisional until
  measured on the iOS 26 simulator in the build**: the real tab-bar top on 393 × 852 (D13), Compose pointer-hover
  delivery (D20), and whether bars react to Compose scrolling (D18). Each has a fallback written down.
- Measurements: `final/tokens.py` (WCAG 2.x, deuteranopia ΔE = OKLab × 100 after Machado 2009 severity 1, the same
  method as `cvd.py`), run 2026-11-23. Fold: `final/today.html?fold`, shot `final/shots/today-fold-393-light.png`.
- Names: **V** visual, **I** interaction, **D** data-viz, **P** platform. Format: options (strongest argument, by whom),
  **decision**, why, then what it means for placement/grouping and for colour.

## A. Today: controls, primary, grouping

**D1. Check-in shape.** (a) separate outlined pills, 13 of them (I: each chip is a visible target); (b) one segmented
track per question (V: 13 outlined pills is "pill badges for everything" and turns Today's lower half into a form).
**Decision: (b) one segmented track per question.** Energy track 56 pt, spot tracks 48 pt, 1 pt `edge` outline (3.94 /
4.83 on `surface`, passes 1.4.11), `hair` dividers, selected = ink fill + ✓ + `surface` text (18.5 / 15.6). Why: one
object per question reads as one question; I's real need (a visible boundary at rest) is met by the track outline.
Placement: question text above its track, full width on phone; on wide the subject (spot name, state) sits on line 1 and
the track spans the panel below it. Colour: ink only; no metric hue in any track.

**D2. Save per tap.** Unanimous: **yes.** Energy and spot follow-ups save on tap through the existing PUTs. Re-read of
`/api/status` is debounced 1.2 s after the last tap so the verdict changes once. Multi-field forms (body spot, server
URL, key) keep an explicit Opslaan (I rule 3).

**D3. Undo.** (a) 5 s "Ongedaan maken" (I: a safety net for a mis-tap); (b) none (P: chips stay visible, so undo = tap
another; a control that disappears after 5 s is a timing trap under WCAG 2.2.1 and changes under the finger). **Decision:
(b) no timed undo.** Change = tap another segment. Re-tapping the selected segment does nothing (no invisible deselect).
Failure: the segment reverts, inline "Niet opgeslagen · Opnieuw" (text button, ink 600) under that track, error haptic.
*(2026-12-16, Vandaag's check-in card: the line names the lost answer, "‘Moe’ is niet opgeslagen · Opnieuw"; the segment still
reverts. ADR 0024 §4.3, v5 system.md §13.5. The spot page keeps "Niet opgeslagen · Opnieuw".)*

**D4. Antwoorden / Opslaan / Later.** **Removed** (all four agree after the debate). No button on Today opens the check-in;
it is open while anything is unanswered.

**D5. Collapse to Meegenomen.** (a) collapse right after the last tap (I); (b) collapse on the next visit (P: a block
shrinking under the thumb sends the next tap into Bij jou gezien). **Decision: (b).** After the last answer and the
re-read, the panel stays the same height; its head line becomes "✓ Meegenomen · je advies blijft Rustige dag" (live
region, success haptic once). The next time Today appears (new launch, or returning from another tab), it renders
collapsed: "Meegenomen: je voelt je oké, kuit zelfde." + **Wijzig** (T, right). The call word, if it changed, crossfades
150 ms; no underline, no flash (V e3 and P agree that blinking is out; I's need "see the consequence" is met by the head line).
*(2026-12-16: "its head line" is now the status line under the five words; v5 system.md §13.5.)*

**D6. One primary per screen.** **Adopted** (I rule 1, V a2), sharpened: at most **one ink-filled button** per screen.
Selected track segments are ink-filled *state*, not buttons, and do not count. Today at rest has **no ink button**: its
primary is the check-in panel by position and form. PENDING: **Nu ophalen** (ink capsule, in the verdict block) is the
one primary; tracks stay outline. Spot page: its track. Body sheet / Dagboek editor: Opslaan (top-trailing). Settings: none.
*(2026-12-16: true again for Vandaag at rest. Between 2026-11-30 and this date the compact check-in card had the Primary "Vertel het
de coach"; ADR 0024 §4.3 as amended.)*

**D7. Spots as their own rows; iPad row 3 "Even checken" with day rail.** (a) spots stay inside Herstel (V's mock, D's
mock); (b) own 44 pt rows, and on ≥ 900 they leave Herstel and join the check-in (I; conceded by V, D, P).
**Decision: (b).** Phone: inside the answers panel under Herstel, after a dashed `hair` rule, each spot is its own row
(36 pt visual, 44 pt hit growing into the 8 pt gap) with its own › → spot page; the Herstel head is a separate target →
Herstel page. Wide: Herstel keeps one non-interactive pointer line "◐ ○ 2 plekken, hieronder" (same SeverityMarks, same
order as row 3); row 3 left (ledger columns 1–2) is the **Even checken** panel: energy, then per spot: SeverityMark ·
**name ›** (the only link in the row) · kind · dag N · healing word, the **day rail** at the right of that line (only if
`usual != null` and `days.length ≥ 2`, and only at ≥ 1000 pt), and the 4-segment track below. A chip never sits next to
a ›: the name is on line 1, the track on line 2. Row 3 right (column 3): Bij jou gezien, then the door list. Title
"Even checken" on every platform, with the count line "3 vragen · telt mee in je advies" (replaces "N vragen voor je").
*(2026-12-16: the title is the question, "Hoe voel je je?", and the count line is gone; due spots say "Nog 3 plekken ›".
"Even checken" stays where the headline itself asks, v5 system.md §13.5.)*

**D8. Gereedheid ›.** (a) right edge of the page on iPad (I); (b) right end of the eyebrow line, inside the hero's left
column (V: the shortcut explains the call; across 600 pt the relation breaks). **Decision: (b).** Phone: eyebrow right.
44 pt hit box, ink2 label 560, number ink 640, › ink3. Same destination as the "Alle cijfers" door; both stay (shortcut
up top, door at the end).

**D9. Which controls sit together / apart (the user's question).** Together: stair + call word + Gereedheid › (one
line); each question + its track + its saved/failed line; Bij jou gezien + "Wat werkt ›" + "Alle cijfers ›" as one door
list (phone: under the effect card; wide: column 3). Apart: sync (top-left, text) ↔ settings (top-right, round, phone
only); Nu ophalen ↔ tracks (never both ink); any › ↔ any track (different lines); destructive ↔ safe (D12). Three zones
on phone Today: **top** = rare (sync, settings), **middle** = read (verdict, answers), **lower 2/3** = do (check-in).

## B. Colour

**D10. Warm stone vs cool neutrals.** V proposed stone (chroma ≤ 0.012, hue 80); nobody objected; P confirmed it sits
well under Liquid Glass. **Decision: stone & ink**, V's values unchanged. Guard: not cream (chroma ≤ 0.012), no serif,
no gradient. System UI (keyboard, alerts, system sheets) stays system grey; never tint it.

**D11. Accent.** Unanimous: **no accent token.** Ink is the only interaction colour (buttons, selection, focus, links).
iOS tint: `AccentColor` asset = `ink` in four variants (light `#161310`, dark `#F3F1EE`, light IC `#030303`, dark IC
`#FFFFFF`) and `.tint(ink)` on the shell, or native controls and the selected tab draw system blue, which reads as Slaap (P).
Discoverability comes from form (I's binding list, adopted in system §4): › column on every navigating row, outlined
tracks, links 600 + › or underline, pressed/hover = token (`surface2` on `surface`, `surface` on `bg`; V b7, no alpha
overlay), focus 2 pt ink + 2 pt offset, disabled = hidden.

**D12. Destructive actions.** (a) red `problem` text (I: the universal signal); (b) ink text with an explicit verb, set
apart (V: a red would be the 6th saturated hue and is visually `rhr` ◆). **Decision: (b) in our UI, system red only in
system chrome.** "Sleutel verwijderen" / "Plek verwijderen" = ink text 600 in its own group, **last**, after a hairline
and ≥ 24 pt gap, with a one-line consequence note. Confirmation on iOS = native action sheet (`UIAlertController`
`.actionSheet`, destructive style: system red, Annuleren as cancel); web = inline confirm row, **Annuleren first**
(left), then an outline button with the verb. Never an ink-filled destructive confirm (v3's bug).

**D13. Metric hues (incl. D's CVD correction).** V: five hues at equal OKLCH lightness (bronze/apricot Presteren). D:
equal lightness collapses rhr/bb/load for deuteranopes; offset rhr darker, bb lighter. **Decision: V's equal lightness
for the Today triad (sleep, hrv, load); rhr −0.08 L and bb +0.04 L (light), rhr −0.07 / bb +0.05 (dark); dark hrv hue
185 → 175.** Measured (deuteranopia ΔE):

| Pair | v2 L / D | V proposal L / D | **v4 final L / D / L-IC / D-IC** |
|---|---|---|---|
| sleep–hrv | 18.1 / 14.6 | 12.5 / 7.3 | **12.5 / 9.5 / 11.9 / 5.7** |
| rhr–bb | 4.0 / 11.6 | 2.8 / 3.8 | **11.8 / 12.4 / 10.5 / 10.2** |
| rhr–load | 3.6 / 12.8 | 4.6 / 7.5 | **9.1 / 10.6 / 6.5 / 7.3** |
| bb–load | 1.8 / 1.6 | 1.9 / 3.8 | **4.0 / 5.8 / 4.6 / 5.1** |
| hrv–bb | 10.5 / 16.9 | 10.1 / 9.8 | **11.1 / 9.5 / 10.7 / 8.7** |

Final hues: light `sleep #445DAD hrv #0D736A rhr #85272B bb #4B7F27 load #905100`; dark `#A8BFFC #5DDABC #E58F92
#AFE393 #F2B366`; IC in system §2. Why: rhr–bb triples at no cost to Today; D's own light bb candidate `#4F8A22` failed
text contrast (4.21 on `surface`), `#4B7F27` passes (4.81). bb–load stays < 6 in every option, so v2's rule holds: rhr,
bb and load never touch without their shape and a word; the slot bar keeps 2 pt gaps + shape labels. Accepted weak spot:
dark IC sleep–hrv 5.7 (they never sit adjacent: own columns, own shapes, own labels).
Colour use: hue only on that metric's own data and its mark in a label; text in a hue only on `surface` (bb on `bg` is
4.08); on the canvas, end labels are ink.

**D14. Band on the canvas.** D: `band` on `bg` is 1.06, the ledger's normal band vanishes. **Decision: adopt D's two
tokens** `band-bg` `#DFDBD5` / `#34312C` and `edge-bg` `#6F6B65` / `#8E8B85` (D proposed `#726E68`; `#6F6B65` gives
≥ 3:1 vs both neighbours with margin: 4.49 vs `bg`, 3.84 vs `band-bg`). Used only by charts drawn on `bg` (wide ledger
minis, effect strip). Rejected: a `surface` plot well per mini (brings back the boxes).

## C. Type and space

**D15. Verdict typography and the 393 fold.** V: headline (760, wdth 86) + deck (440, same ink), 34/36. P: freeze the size
only after measuring the bar. V a6: spot rows cost 28 pt, cut to 33/35. **Decision: 33/35 phone, 48/50 wide**, deck in
ink (not ink2). Budget changes that make it fit: eyebrow margin 4, verdict margin 6, answer rows 12/13, spot rows 36
visual, phone minis **120 × 36** (D wanted 44; the 44 + caption made every row 10 pt taller than label + word, which
alone pushed the Slaap word under the bar: ≈ 795 read off the first shot, 741 measured after). **Measured: the Slaap word ends at 741 pt; bar top
assumed 756 (852 − 96, conservative vs V's 766): 15 pt slack.** If the simulator bar top is higher than 749, the first
cut is the inline-jargon line on Herstel (it drops after 14 days anyway), then the verdict to 32/34.

## D. Refresh, motion, haptics

**D16. Refresh.** **"Bijgewerkt 07:12 ↻" is the one freshness readout and a button** (I; typographic per V: 15/400
`ink2`, ↻ `ink3`, 44 pt box, pressed `surface2`) + **pull-to-refresh** on Today, Verloop, Trainingen (iPhone/iPad
touch) + **⌘R** (iPad, web). Sidebar foot loses "Gesynchroniseerd om" (all agree). Cairn: (a) cairn stacks 3 × 120 ms as
the spinner (V, withdrawn by V: loops or freezes on a 3–10 s sync, becomes a tic); (b) 8-spoke spinner, cairn never moves
(P original); (c) **stones follow the finger** (I counter, P concedes). **Decision: (c).** During the pull, stone 1
appears at 33 % of the threshold, stone 2 at 66 %, stone 3 at the threshold with a light impact. While fetching the
stacked cairn stays **still** beside "Ophalen…" (`ink3`); then "Net bijgewerkt". No loop, pulse or restack, ever.
↻ button / ⌘R / Nu ophalen: the ↻ glyph is replaced by a 15 pt 8-spoke spinner, no cairn. Reduce Motion: the full static
cairn appears at the threshold. Web: no pull (the browser owns it), button only. v3 §6 is amended for exactly this
(stones drawn in proportion to pull distance); everything else about the mark stands.
**Amended 2026-12-16 (a failed refresh keeps the age; both clients).** After a failed fetch the readout says both, the failure
first: "Ophalen lukte niet · Bijgewerkt 07:12 ↻" (EN "Fetching didn't work · Updated 07:12"); with an older sync "Ophalen
lukte niet · Laatste sync gisteren 21:40"; never fetched: only "Ophalen lukte niet". It stays until the next tap or until a
newer sync time arrives. Failed = the request failed or the server answered `DISABLED`. The button's label and the polite
live region say the same text. It holds wherever the readout stands (Vandaag, Verloop) and for every way to start it (↻, pull, ⌘R,
the app's "Nu ophalen"). It wraps at narrow widths and large text; ↻ stays at its end. No colour, no icon. The web's "Nu ophalen" in the
hero says its own failure beside the button and the readout keeps its age, so both are on screen there too (lead, 2026-12-16).

**D17. Motion budget.** One entrance per **new verdict day**: s1 then s2 rise 6 pt + fade 320 ms `cubic-bezier(.2,.7,.2,1)`
(s2 +60 ms), minis draw 250 ms after; in the accessibility tree from frame 0; off under Reduce Motion and in screenshot
runs. **No stair fill** (P: it reads as a battery charging; the stair appears filled). Re-open / refresh: changed words
and numbers crossfade 150 ms, layout never moves (reserved heights). Check-in: no height change while answering (D5);
collapse on next visit is a cut. Press: rows `surface2` 100 ms; capsule buttons scale 0.97; track segments fill only.
Push/pop native (or P1b slide); tab switch instant; skeleton = static `band` blocks after 250 ms, no shimmer. Nothing
else moves.

**D18. Haptics.** P's map adopted + V's addition: selection tick per track tap; **success once** when the check-in is
complete (after the debounced re-read); error on save/sync failure; light impact at the pull threshold (stone 3); selection
tick per day crossed while scrubbing a detail chart. **None** on tab switch, row tap, push, scroll, sheet open.

## E. Platform shell, navigation, settings

**D19. SwiftUI shell vs Compose chrome.** (a) P1: SwiftUI `TabView(.sidebarAdaptable)` + `NavigationStack` per tab,
Compose screens inside (P: real glass, edge-swipe back, system sidebar, menu bar, Settings as a real sheet; agreed by I, V);
(b) P1b: Compose chrome (P's honest cost list: state in the composition, routes over Obj-C, one Skia surface per push,
a second language). **Decision: a 1-day spike is the first build task**, go/no-go on P's five checks: (1) push/pop without
a blank frame, (2) interactive swipe-back over a chart screen, (3) Today's state survives tab switches, (4) `./gradlew
build` + snapshots green and unchanged, (5) VoiceOver order correct across shell and Compose. Moving `AppStores` out of
the composition comes first (pays off either way). **Any fail → P1b:** opaque stone capsule tab bar (`surface`, 0.5 pt
`hair` border, soft shadow), 220 pt inset sidebar, hand-rolled edge-swipe back, **no fake glass, no backdrop blur,
anywhere.** No claim of minimise-on-scroll unless the spike proves it. Needs an ADR 0012 §1 amendment: architect's call.

**D20. iPad sidebar.** 220 pt, floating inset (system sidebar under P1; P1b: 8 pt from window edges, radius 22, `surface`
on `bg`), **no brand row** (V d3; the cairn is the Vandaag icon), items start ≥ 52 pt from the top (window controls),
selected = `surface2` pill + 640 label + filled icon, foot = Instellingen only. Tab icons: SF Symbols weight-matched to a
custom cairn symbol (outline / fill). Pointer hover `surface2` 120 ms if Compose delivers hover on device, else none.

**D21. Settings + sheet buttons.** Settings = **sheet** everywhere on iOS (iPhone `.large` from the top-trailing toolbar
button on tab roots; iPad form sheet from the sidebar foot). Sheet bar: title centre, **Klaar** top-trailing (settings
commits per field). Forms in sheets (body spot, Dagboek editor, key form): **Annuleren top-leading, Opslaan top-trailing**
(ink 640 text; P's iOS idiom wins over I's "commit full width on top"). Groups in order: Taal → Gegevens (laatst opgehaald,
Nu ophalen) → Server → Garmin-sleutel (Sleutel vervangen ›) → gap + hairline → Sleutel verwijderen (D12). Web: `/settings`
stays a page with the same groups; form buttons bottom, Annuleren left, Opslaan right.

**D22. Web parity.** Phone web: **flat full-width bottom bar** (top `hair`, `env(safe-area-inset-bottom)`, no shadow,
no capsule: Safari's URL bar is already a capsule). Desktop: the same 220 sidebar language, no brand row on the web
either except a one-colour wordmark "GarminCoach" (720, wdth 90) above the items. `theme-color` per scheme = `bg`,
`apple-touch-icon` + manifest (cairn icon, `display: standalone`), View Transitions only under
`prefers-reduced-motion: no-preference`, Next `devIndicators: false` for shot runs. No SF Pro, no glass, no iOS controls on the web.

**D23. Detail pages, domain switcher, doors.** Domain pages are **pushed** on every platform (v3's iPhone sheet dropped).
**Domain switcher** "Presteren · Herstel · Slaap & stress" lives **in the navigation bar** next to the back button
(P1: native segmented `Picker` in the principal slot; P1b/web: our segmented, `surface2` track, selected `surface` +
640). Switching replaces the page; back always returns to Today. Spot page and Alle cijfers have no switcher. **Doors at
the end** of every domain page, one grouped list: "Alle cijfers en de methode ›", "In Verloop ›".

**D24. Range control.** One per detail page, **under the lede, above the first chart, left-aligned**, max 248 pt, 32 pt
high, 13 pt labels (7 d · 4 w · 3 m · 1 j), driving every chart on the page. It is visibly smaller than the switcher and
never adjacent to it (the lede sits between: ≥ 24 pt), so the two never read as one two-level filter (D). Today minis
have no controls. Scrub: whole plot, dashed ink rule + value + word, selection haptic per day.

**D25. Wide Today composition.** Hero (verdict 7 | Past/Liever niet 4 with a 1 pt `hair` left rule, not the 2 pt ink
caret) → **ledger** (no box, 1.5 pt ink top rule, 0.5 pt `hair` column rules, subgrid rows label · word · line · mini ·
extra; whole column is one target with › in the label row) → row 3 on the same 3-column grid (check-in panel = the only
box on wide Today, columns 1–2; Bij jou gezien + doors, column 3). Phone Today has exactly two boxes (answers, check-in).

**D26. Chart grammar.** D's 12 rules adopted with V's values (system §6). Changes from D: phone mini 120 × 36 (D15);
detail charts are not capped at 360 (minis are); diverging sleep mini adopted; day rail only in row 3 on wide.

## F. Fitter of voorzichtig (ADR 0020, foundation review 2026-11-24)

- Input: ADR 0020 §2–§8, spec `agent-os/specs/2026-11-24-0812-fitter-or-careful/shape.md` (four user decisions, fixed),
  the shipped Today/Verloop/Presteren on web and app (`web-shots/`, `app-shots/`, `app-shots/sim/`). Docs only: no
  build, no new shots this round. The implementers shoot the result; the designer reviews it in the next round.
- The final words table (key · NL · EN) is in the hand-back for ADR 0020 §7; D31 says what changed and why. Every
  string below in quotes is from that table; clients copy it verbatim (X2).

**D27. Today: the week sentence is its own row under the Presteren answer.** Options: (a) put the sentence inside the
Presteren line (zero height, but the whole answer row is one target to `/presteren`, so it could not open its own page
without a nested target, §4); (b) put it above the Presteren word (it would outrank the domain word and read as a
second headline next to the verdict); (c) **its own row under the Presteren answer, after a dashed `hair` rule, with its
own › to the page**, exactly like the spot rows under Herstel (D7). **Decision: (c).** It is the grammar Today already
has for "a sub-answer with its own page", so it needs no new form.
- **Phone (iPhone 393, web < 900), inside the answers panel:** Presteren head row (label · word · mini · line · ›, one
  target, unchanged) → dashed `hair` rule (same inset and dash as Herstel's) → **week row**: one line, `sub` 15/21, 600,
  `ink`, left edge on the line's left edge (no leading mark: it is Presteren's own sentence, not a spot), › `ink3` in the
  fixed right column; 36 pt visual, 44 pt hit (grows into the gap), pressed `surface2`, focus 2 pt ink. Then Herstel.
- **What the row says:** the **effective** verdict (ADR §3), one line, no tail: "Je wordt fitter." / "Je conditie
  blijft op peil." / "Pas deze week op jezelf."; with `early` non-null: "Je laatste 7 dagen: pas op jezelf." (replaces
  the settled sentence; see D31 for why not two lines); `verdict: null` and no early: "Weekoordeel: {have} van {need}
  dagen." (LEARNING) or "Weekoordeel: te weinig metingen." (NO_DATA). Every string is ≤ 35 characters so it stays on one
  line at 393 at the default text size; at larger text sizes it wraps, never truncates.
- **Hidden while Today itself is learning** (`learning.active`): the learning rows ("Wat we al kennen") already say we
  are still measuring; a second progress line in the panel is the "row that cannot say anything yet" anti-pattern. The
  page stays reachable through the Presteren page door (D28).
- **The Presteren line drops its VO2 tail** ("Je conditie blijft gelijk." / "Je VO2 max ging omhoog."): the week
  sentence says the same thing, better, one row lower. On Today only; the Presteren page keeps its VO2 card.
- **Spoken:** one link, "Fitter of voorzichtig: {sentence}". The Presteren head link's label is unchanged. VoiceOver order:
  Presteren → week row → Herstel → spots → Slaap & stress.
- **Fold (393 × 852, the app's measured rule: answer word bottom ≤ 788 − 8 = 780 pt; D15, `shell-spike.md`).** Measured
  on `app-shots/today-393-light.png` (the `status` story: two spots, inline jargon on; device pt = image px / 2 + 62, ink
  rows scanned per pixel row): under Herstel, line ink ends 566 → dashed rule 579.5 (13.5) → spot row starts 5.5 later →
  a one-line row is 36 → the group ends 3 after the last row. The same pieces under Presteren cost 13.5 + 1 + 5.5 + 36 + 3
  = 59 pt where the group now ends 13.5 after its line: **+45.5 pt**. The dropped VO2 tail gives back **−21 pt**
  (Presteren's line goes from 2 lines, ink 706–774 px, to 1). Net **+24.5**: "Korte nacht" moves from **728 to ≈ 753 pt**,
  27 pt inside the rule. A two-line row (larger text) or a story without the VO2 tail: ≈ 774, still inside; both at once
  ≈ 795, which is why every row string fits one line at the default size (≤ 35 characters). `TodayFoldTest` gains the
  week block: copy the `early-watch` fixture's `performing.week` into the `status` story (the longest line, "Je laatste 7
  dagen: pas op jezelf.") and keep the assertion as it is (≤ 780). Web phone has no fold test; the same pieces apply
  (`web-shots/today-morning-390-light.png`: "Korte nacht" ends ≈ 690 CSS px, so ≈ 715 after the change).
- **Wide (web ≥ 900, iPad ledger, D25):** the ledger gets a **sixth subgrid row "week"**, filled in the Presteren column
  only: dashed `hair` rule across the column's content width (inside the 28 pt column padding), then the week row
  (`sub` 15/21 600 ink, › in the column's 20 pt chevron track, 44 pt hit, pressed `surface` on `bg`). It is a sibling of
  the column link, never inside it (no nested targets); Herstel and Slaap leave that row empty, their hair column rules
  run through it. The line drops its VO2 tail here too; the ledger grows by at most the row (≈ 59 pt, less where the
  shorter line saves a line) and row 3 (Even checken) moves down by that much. Wide Today has no fold rule; the review round checks on the iPad and 1440
  shots that the Even checken head is still on the first screen.
- Colour: none. No metric hue, no valence mark on Today (the verdict lives in words; colour never carries a verdict,
  system §2.4). Motion: none of its own; changed text crossfades 150 ms like every word (§7).

**D28. The page "Fitter of voorzichtig" (web `/presteren/week`, app pushed screen `TodaySub.Week`, debug key `week`).**
One page, one first read: **what counts now**. Built from the existing page parts (eyebrow, lede with a 440 tail, cards,
doors last); no new component kinds except the evidence row.
```
‹                                                (nav: back only, no domain switcher; as Alle cijfers)
▮ Fitter of voorzichtig                          eyebrow, sub 560 ink2, load mark (it is a Presteren page)
Je wordt fitter. Vooral door hogere VO2 max      lede 28/32 (wide 36/40): sentence 760 wdth 86,
en lagere rusthartslag.                          tail 440 in the same ink (system §3 "lede")
Vorige week · 16 – 22 nov                        sub 15/21 ink2 (early: "Laatste 7 dagen · 19 – 25 nov")
Wat meetelt · jij tegenover jezelf               section label (as Verloop's)
┌ panel ─────────────────────────────────────┐
│ +  VO2 max                 richting fitter │  line 1: mark · name · push word
│    van 46,1 naar 47,2 in 12 weken          │  line 2: row text, numbers 640 ink tabular
├────────────────────────────────────────────┤  hair
│    Fitnessleeftijd                         │  context: muted, no mark, no push word
│    38,5 jaar · vergelijken kan na 12 weken meten
│ −  Rusthartslag       richting voorzichtig │
│    gemiddeld 51,4 bpm over 4 weken, de 4 weken ervoor 49,6
│    HRV                            neutraal │  judged, no push: no mark, word ink3
│    gemiddeld 55 ms over 4 weken, de 4 weken ervoor 57,2
│ −  Belasting          richting voorzichtig │
│    1,42× je gemiddelde week, telt boven 1,3×
│    640 in 7 dagen, 451 in een gemiddelde week   foot 13/18 ink3 (LOAD only, when both are non-null)
│ −  Herstelde ochtenden  richting voorzichtig
│    3 van 7 ochtenden hersteld              │
└────────────────────────────────────────────┘
+ in je voordeel · − in je nadeel                key, foot 13/18 ink2, on bg
Je laatste weken naast de weken ervoor, …        foot 13/18 ink2 (page.lede), then page.cadence
De laatste 8 weken                               section label
┌ Deze week · 23 – 29 nov            loopt nog ┐  word right; 44 pt rows; not links
│ Vorige week · 16 – 22 nov             fitter │
│ Week 46 · 9 – 15 nov                 op peil │
│ …                                          │
└────────────────────────────────────────────┘
┌ In Verloop ›  /  Alle cijfers en de methode › ┐   doors, grouped, last (D23)
```
- **Which evaluation the page shows.** `early` non-null → the page shows the early evaluation: sentence "Je laatste 7
  dagen: pas op jezelf.", range "Laatste 7 dagen · {asOf−6 … asOf}", `early.signals`, `early.evidence`. Otherwise the
  settled one: `verdict`, "Vorige week · {from … to}", `signals`, `evidence`. The settled week is never lost: it is the
  "Vorige week" row of the 8-week list. Stacking both 6-row tables (12 rows) would dump the contract (anti-pattern).
- **Lede tail:** FITTER/WATCH "Vooral door {signals}." with the signal phrases (D31: "hogere VO2 max", "veel
  belasting"), joined like the because line ("a en b"); STABLE "Je cijfers wijzen niet duidelijk één kant op.";
  LEARNING "Het vergelijkt 4 weken met de 4 weken ervoor, dus het heeft 8 weken nodig."; NO_DATA "Het oordeelt pas als
  minstens 3 van rusthartslag, HRV, belasting en herstelde ochtenden genoeg metingen hebben." With `verdict: null` the
  lede head is the null line itself ("Weekoordeel: 41 van 56 dagen.") and the table still shows its 6 rows (most muted).
- **Evidence row**, always the 6 in contract order (stable order, so weeks compare row by row; the 2 signals are already
  named in the lede). Phone: line 1 = valence mark column 16 pt + 8 gap · name (`sub` 600 ink) · push word right-aligned
  (`foot` 13/18); line 2 = row text (`sub` 400 ink2, numbers 640 ink, tabular); LOAD's detail as a third `foot` line in
  ink3. Padding 12/16, `hair` between rows. If name + push word do not fit (AX sizes, a long EN name), the push word
  wraps under the name (flex-wrap / `FlowRow`), never truncates. **Wide (≥ 900):** one grid line per row, columns
  `16 | 168 name | 1fr text | auto push`, text may wrap inside its column, detail under the text.
- **Valence marks: "+" and "−" (U+2212), `sub` 720 wdth 90, `ink`, in the 16 pt column.** Basketball's plus-minus:
  in your favour / against you. By valence: BETTER "+", WORSE "−", null no mark. Push word by push: FITTER "richting
  fitter", CAREFUL "richting voorzichtig" (both 640 ink); NONE with valence WORSE (VO2 down, fitness age up: it blocks
  FITTER, §3.4) "houdt fitter tegen" (640 ink, with its "−"); NONE otherwise "neutraal" (400 ink3). Rejected: metric
  hue marks beside the names (a hue next to "+" reads as "green = good"; this page has no charts, so identity marks have
  nothing to tie to); arrows (RHR down is better, so ↓ would read as bad); coloured pills (anti-pattern).
- **Muted rows** (`judged: false`, which includes fitness age as context): name 600 `ink3`, text `ink3`, no mark, no push
  word; never opacity. Text: rows 1–4 with `now` "{value} · nog te weinig om te vergelijken" (value: "47,2", "38,5
  jaar", "51,4 bpm", "55 ms"), fitness age with `then: null` its context line, RECOVERY with `of` 1–3 "{now} van {of}
  ochtenden hersteld · te weinig om te tellen", anything else "nog niet genoeg metingen". LOAD always uses
  `row.LOAD`, also with `strong` (ADR 0020 W15, 2026-11-24: load alone never makes WATCH, so the strong variant is gone).
- **The last 8 weeks:** the newest 8 of `weeks[]`, newest first, labels as Verloop ("Deze week", "Vorige week", "Week
  N" · Intl range). Word right: FITTER "fitter" and WATCH "voorzichtig" 640 ink, STABLE "op peil" 400 ink; current week
  with `fitness: null` "loopt nog" ink3; a past null week "—" ink3 (spoken "geen weekoordeel"). Not links (Verloop's week
  rows are not links either). No chart: 8 ordinal words read faster as a list, and a strip of 8 coloured cells would be a
  traffic light.
- **Wide (web ≥ 900, iPad ≥ 900):** two columns 7 : 4, gap 40, inside the existing page max width (1240): left =
  eyebrow, lede, range, Wat meetelt + key + foot lines; right = De laatste 8 weken, then the doors. < 900: one column, the
  order above. At 3440 the page keeps the shared 1240 cap like every detail page (no layout change for this page alone).
- **Entry points:** Today's week row (D27); the **Presteren domain page's door list gets a lead door** "Fitter of
  voorzichtig ›" with the effective sentence as its small line (D23: doors last, one grouped list). No door on Today's
  door list (the row is the door).
- **States:** loading = static `band` blocks at final positions after 250 ms (lede 2 lines, 6 rows × 52, 8 rows × 44);
  error = "Je weekoordeel kon niet geladen worden." under the eyebrow (polite, like Verloop's day error) and nothing else
  invented; 502 = the app's shared unreachable state. No empty-state illustration.
  *Review round (2026-11-24, built web 129db6b / app 4e80326):* the back link and the eyebrow stay in both states (the
  eyebrow is the h1 there); the error line is `role="alert"` on web like every page error (Verloop's day error is
  `alert` too, so "polite" above was wrong), plus "Probeer opnieuw" on web only (the web has no pull to refresh).
  **Numbers in line 2:** the measured values are 640 ink tabular; the fixed windows ("4 weken", "in 12 weken") and the
  threshold ("boven 1,3×") stay ink2. Rule, both clients: a number followed by " weken"/" weeks" or preceded by
  "boven "/"above " is not emphasised; nothing else is excluded (EN "from 50.7" is a value). Muted rows: no emphasis.
  **Wide web:** the six rows share one column set (CSS subgrid), the name track is 10.5rem (grows with the root size).
  **Thresholds (re-check 2026-11-24, replaces "≥ 900" in this entry):** both are measured on the page's own content
  width, not the viewport or the device, and are the same numbers on both clients (px = pt). "≥ 900 viewport" was wrong
  on the web: with the 268 px sidebar a 900 px window leaves 592 px, so 7 : 4 put the row texts in a one-word column. And
  the app's 820 is a content width too, so the two did not agree.
  - **Two columns 7 : 4 from a content width of 940** (left ≥ 520, right ≥ 320, so the week rows keep label, range and
    word on one line). Below that: one column, the phone order.
  - **One line per evidence row once the evidence column itself is ≥ 640** (32 + 10.5rem name + text + push word).
    Below that: the two-line phone row. The two rules are independent, so a 740 pt iPad portrait (one column) gets
    one-line rows, and a 1280 px window (two columns, left ≈ 593) gets two-line rows.
  - Web: container queries on `.v4-weekpage` and `.v4-wkleft`. App: `BoxWithConstraints` on the page content (940) and
    on the evidence column (640).
- **Spoken:** lede is the h1; each evidence row one element: "{name}: {row text}. {push word}." / muted "{name}: {row
  text}. Telt niet mee."; marks are `aria-hidden` (the push word says it); week rows "{label}, {range}: {word}". Table
  semantics: a list (`ul`), not a `table` (the rows are sentences, not cells).
- Colour: ink ramp only; the eyebrow's ▮ is the one hue on the page.

**D29. Verloop: the week's word at the right end of the week line.** Each "Per week" row (web `VerloopView` Weeks, app
`VerloopScreen` Weeks; 4 rows) gets its `fitness` word **right-aligned on line 1**, after "Deze week · 16 – 22 nov":
`sub` 15/21; FITTER/WATCH 640 ink, STABLE 400 ink, past null "—" ink3, current week null "loopt nog" ink3. Line 2 (the
three domain items with their marks) is unchanged. Why there: the word judges the whole week, so it belongs to the week's
own line, not inside the ▮ Presteren item (that is the load word, "Je bouwt op"; side by side they would read as one
phrase). The section sub becomes "dezelfde drie antwoorden en je weekoordeel" so the word has a name. Rows stay
non-interactive. Spoken: the row reads "…, weekoordeel: fitter". Wide/iPad: the week list sits in the right column
(≥ 440 wide), the word has room; phone 393: "Vorige week · 16 – 22 nov" + "voorzichtig" fits on one line (≈ 270 of 321 pt).

**D30. Call reasons, the because line and the Kracht hold.**
- **Reason lines** (the "Waarom" list on Gereedheid/Alle cijfers and the day page, `reasonLine` lead + rest, no full
  stop, like "Je trainingsbelasting was de laatste tijd hoog (1,42 keer …)"): WEEK_CAREFUL "Pas deze week op jezelf"
  + " ({signals})"; early "Je laatste 7 dagen: pas op jezelf" + " ({signals})"; WEEK_FITTER "Je wordt fitter" + "
  ({signals})". Signals as the inline phrases of D31, joined "a en b". No metric mark for these lines (they are
  multi-signal); `metric: "load"` where a line needs one (v2 rows), as LOAD_HIGH.
- **Because line** (under the verdict, S9; WEEK_CAREFUL can be a mover): mover = ▮ + **"je laatste weken"** (early:
  "je laatste dagen"), no signal list: "Vooral door ● lagere HRV en ▮ je laatste weken." (words of 2026-12-16, ADR 0014 S32) A list in brackets
  inside the because line would add a line above the fold; the Presteren week row right below names the sentence and
  the page names the signals. WEEK_FITTER is SUPPORTS and never a mover.
- **Kracht HOLD with `reason: WEEK_CAREFUL`:** change line "Blijf op {kg} kg: pas deze week op jezelf" in the place
  and style of the PART hold line ("Blijf op 30 kg: onderrug is gevoelig"); evidence and preview lines unchanged
  ("Romanian deadlift: blijf op 30 kg"). No mark (it is not a body spot). Done/Dismiss as any HOLD.

**D31. Words: what changed from the ADR draft, and why.**
- **No "rust" for WATCH.** The draft said "vraagt om rust" (calls for rest) in the early line, the push word, the LOAD
  row, both reasons and the hold. WATCH caps the day at **Gewone dag** ("Train zoals gepland"), and in this app "rust"
  is Rustdag (REST). "Je week vraagt om rust" under a "Gewone dag" verdict contradicts the call and sounds alarming.
  Everything now uses the user's own term, "pas op jezelf" / "watch yourself", or the page's word "voorzichtig".
- **"stabiel" → "op peil".** "Je conditie is stabiel" is the sentence of a hospital report (glossary: no diagnosis
  words). "Je conditie blijft op peil." is everyday Dutch; the Verloop word is "op peil". EN "steady" stays.
- **No "diagnose" in the page lede.** A negated medical word is still a medical word, and the disclaimer line is the
  stock health-app boilerplate. Now: "…: een richting, geen verklaring" (it says what the numbers are: an association
  in your own data, ADR mission).
- **Early warning on one line, as the effective sentence.** The draft stacked "Je conditie is stabiel." over "Deze week
  vraagt nu al om rust.": two sentences that contradict each other at a glance. The morning read is the effective
  verdict (it already caps the call and holds the weights), so Today shows "Je laatste 7 dagen: pas op jezelf." and the
  page shows the early evaluation (D28); the settled word stays visible as the "Vorige week" row. It names its window
  ("laatste 7 dagen"), so it is honest that it is not the settled week. Needs ADR §8 wording to follow (no contract
  change).
- **Null lines as progress, not a countdown.** LEARNING `have` is counted at the judged Sunday, not today, so "over N
  dagen" would be wrong by up to 6 days. "Weekoordeel: {have} van {need} dagen." matches the learning rows ("3 van 5
  dagen"); NO_DATA follows the same pattern ("Weekoordeel: te weinig metingen."), both ≤ 35 characters.
- **Row texts say the window and avoid "47,2, 12 weken".** NL decimal commas made "{now}, 12 weken terug {then}" read as
  a list of numbers. VO2/fitness age: "van {then} naar {now} in 12 weken" (story order); RHR/HRV: "gemiddeld {now} bpm
  over 4 weken, de 4 weken ervoor {then}" (they are 4-week means, not values "4 weeks earlier"); LOAD: "{now}× je
  gemiddelde week, telt boven 1,3×", plus a `strong` variant and a detail line with the two loads.
- **Push words are directions:** "richting fitter" / "richting voorzichtig" / "neutraal" (+ "houdt fitter tegen" for
  the VO2/fitness-age block), echoing the title. "wijst op" claimed more than one row decides; "geen verschil" was false
  for LOAD and RECOVERY (they compare nothing).
- **Signals in sentences are facts, not names:** FITTER "hogere VO2 max", "lagere fitnessleeftijd", "lagere
  rusthartslag", "hogere HRV"; CAREFUL "hogere rusthartslag", "lagere HRV", "veel belasting", "weinig herstelde
  ochtenden". "Je week vraagt om rust: belasting en rusthartslag" left the reader asking "what about them?".
- **Fitnessleeftijd** is Garmin's NL name (garmin.com/nl-BE, "Wat is jouw Garmin fitnessleeftijd"); Alle cijfers says
  "Fitheidsleeftijd" (web `status.ts` `cijfers.fitnessAge`, app `V3Dict.kt` `fitnessAge`): the implementers align it.

**D32. Accessibility and parity (both clients, both themes).** Text pairs used are all from system §2.3 (ink 15.5–20.6,
ink2 ≥ 7.2, ink3 ≥ 5.07 on `surface`/`bg`); no new colour, so `tokens.py` needs no rerun. The +/− marks are ink on
`surface` (≥ 15.5) and never the only carrier (push word beside them, spoken text without them). Dynamic Type to AX5:
the Today row wraps (the fold rule is for the default size only); evidence rows let the push word wrap under the name;
week list words wrap under the label. Dark and IC use the same roles. Grayscale: nothing on these surfaces depends on
hue. Web: the page is a real route with its own document title ("Fitter of voorzichtig"), back via history like
Alle cijfers; keyboard order = reading order.

## G. Week planner and coach (ADR 0021, designer sign-off 2026-11-29)

- Input: ADR 0021 §9 (contract, fixed), §10 (words, draft), §11 (screens); spec
  `agent-os/specs/2026-11-29-1032-week-planner-coach/`; the shipped shell (`frontend/components/ui/AppShell.tsx`,
  `mobile/iosApp/GarminCoach/GarminCoachApp.swift`), `app-shots/` and `web-shots/`. A static scratch mock of Week at
  393 / 1440 / 3440, light and dark, with the draft bar and the docked chat, decided D35, D36 and D34's dock (no
  overflow). Screens, wireframes and states: `week-coach.md`. Every decision below binds web **and** app.
- Words: the designer's table (key · NL · EN) is in the hand-back for ADR §10; D47 says what changed and why.

**D33. Week is the second tab; Wat werkt leaves the tab bar (resolves the 5-tab limit).** Options: (a) a sixth tab
(the iPhone `TabView` then shows "Meer": a junk drawer that hides one tab behind another tap and breaks ⌘1–5 parity
with the web's five); (b) Week inside Vandaag as a pushed page (the plan becomes a door at the bottom of a page whose
fold is already spent; a daily, forward-looking surface would sit two taps deep); (c) Week merged into Trainingen
(planned and done workouts in one list blurs plan and record, the glossary's "workout vs training" line); (d) **Week
replaces Wat werkt as a tab; Wat werkt becomes a pushed page.** **Decision: (d).** Tabs: **Vandaag · Week · Verloop ·
Trainingen · Dagboek** (today, the week ahead, the past, the sessions, your notes). Why: Wat werkt is the slowest
surface in the app (patterns move weekly) and it already has its daily face on Vandaag (Bij jou gezien + the "Wat
werkt ›" door, D9); a plan is opened every day. It stays one tap from Vandaag and gains a door at the end of Verloop.
Web: `/insights` keeps its URL, nav highlight Vandaag. App: `insights` is pushed in the current stack (it is no longer
an `AppTab`, so `onNavigate` pushes it). ⌘1–5 follow the new order. Amends v3 §2/§3 tab list and system §5's tab-bar
sketch; nothing else in D1–D32 changes.

**D34. Coach chat: a pushed screen, docked beside Week on very wide screens; never a tab, never a sheet.** Options:
(a) a tab (no room, D33; and a chat without the plan beside it loses its subject); (b) a sheet (hides the plan the
conversation is about; a long, keyboard-driven, scrolling history is not a transient task; sheet-over-sheet for the
opt-in); (c) **pushed** from Week's eyebrow "Coach ›" (the D8 shortcut place: right end of the eyebrow line) and from a
proposal card's "Bespreek het met de coach ›" (pushed in that tab's stack, so back returns where you were); (d) docked.
**Decision: (c), plus (d) when the Week content width is ≥ 1560**: a sticky right column `minmax(400, 560)` beside the
1240 page, `hair` rule, no box; the eyebrow link hides. Why: the user works at 3440; plan and conversation side by
side is the one place where extra width adds meaning instead of whitespace, and changes asked in the chat land in the
plan beside it. On every current iPad the dock never triggers (content < 1560), so it costs the app one
`BoxWithConstraints` branch, not a layout.

**D35. Week layout: one row per day with a shared time axis; past days collapse on the phone.** Options: (a) seven
day columns (calendar grid; at 1240 a column is ~150 wide, so the why and the meal cannot fit and it becomes seven
identical cards, the uniform-card anti-pattern); (b) a card per day (same anti-pattern, taller); (c) **a list of days,
each with a day strip; on wide the same rows become a ledger with one shared column set `day 128 | strip
minmax(240, 400) | plan 1fr`.** **Decision: (c).** Container thresholds on the Week content width (px = pt, D28
rule): ledger ≥ 860, dock ≥ 1560. Phone: from Tuesday the past days of the shown week fold into "Eerder deze week",
one 44 pt row each, expandable; today is expanded; height budget ≤ 2400 pt at 393 on the stub week (mock 2329).
Header: eyebrow (plan state + range) with "Coach ›" right → lede = the plan's focus sentence (h1) → a small
"Deze week | Volgende week" segmented control under the lede (D24's form and place; it is the page's only control of
that kind). No programmatic scroll. Weight and the doors close the page (wide: 7 : 4 like D28).

**D36. The day strip (chart grammar for busy time).** One strip per day, 14 pt, same domain for all seven days
(06:00–22:00 widened to whole hours for the profile window and every workout). Busy = `band-bg` fill with an
`edge-bg` outline (≥ 3:1 against `bg` and `band-bg`, system §2.3); workout = ink fill; today = dashed ink now tick;
all-day = one full block + "Hele dag bezet" in the day head. **No text in any block, ever** (busy blocks have no
titles, ADR §0; a "Bezet" label per block is noise). Axis printed once (HTML text, 12 pt, ink3). Strip `aria-hidden`;
the day's spoken label lists the busy times. Without a linked calendar no strips are drawn (an empty strip is a row
that cannot say anything). It uses the existing tokens for charts drawn on `bg` (D14); no new colour.

**D37. Workout row: intensity is a word with the call's stair glyph; details behind a disclosure.** Line 1: time
(tabular) · title; line 2: stair glyph at text size + intensity word (Rust / Rustig / Gewoon / Zwaar, 600 ink) ·
minutes · "vaste training" · status word. Lines 1–2 are one disclosure button; the expanded block (why, adjusted
line, "Je gewichten staan in Kracht ›" for STRENGTH (G4), "Bekijk de training ›" for an auto-matched DONE, the status
track) is its sibling, so nothing nests. Rejected: intensity colours (a green/amber/red traffic light, and system §2.4
forbids state colour); a pill per intensity (anti-pattern); dots of 1–4 (a new glyph for what the stair already
means). The stair is the same glyph as today's call, and Intensity maps 1:1 to CallLevel (ADR §3.1), so the G1
relation "today allows ▁▃ Rustig, the plan says ▁▃▅ Gewoon" is visible in form. **Status track** `Gepland | Gedaan |
Overgeslagen` (D1 radio track, D2 save on tap, D3 no deselect) only for accepted items dated today or earlier without
an `activityId`; the selected segment is the stored state (not a pre-picked answer: PLANNED is the truth until you
tap). Adjusted line: one sentence per guardrail family (D47), first match G3 > G2 > G1/G5 > G7.

**D38. Draft, generating, failed: one decision bar, honest waiting.** DRAFT: the eyebrow says "Voorstel voor
{range}" and a **sticky bottom action bar** (`surface`, hair top, ~~soft shadow~~ no shadow per ADR 0021 R19:
system §4) holds "Gooi weg" (ink text, leading) and "Neem dit plan" (the screen's one ink capsule, trailing). Why a
bar and not a top banner: you decide after reading seven days, and a tinted top banner is the "alert box for routine
information" anti-pattern; why not at the end of the page: on a 2400 pt phone page the decision would be invisible.
Discard confirms (D12: iOS action sheet, web inline row, Annuleren first, outline verb) with the consequence (your
accepted plan stays / no plan this week). GENERATING: the lede says the coach is planning, a static-able 8-spoke
spinner (D16's), "you can leave this screen", strips stay, polling 3 s only while visible; no progress bar or
percentage (the duration is unknown). FAILED: one sentence + "Probeer opnieuw" (ink). FALLBACK drafts: the lede is
`fallback.focus`, the tail says **why** there was no coach (off / not configured / no usable answer), so the two lines
no longer repeat each other (D47). Week reads both this and next week; on "Deze week" a row "Je voorstel voor
volgende week staat klaar ›" appears while next week has a DRAFT. Ink budget per Week state: NONE "Maak een
weekplan"; DRAFT "Neem dit plan"; FAILED "Probeer opnieuw"; ACCEPTED none (re-plan is an ink text verb).

**D39. Proposal card: the one box that appears for a decision; outline "Pas het plan aan"; never above the check-in.** Form:
`surface` panel, radius 20: title ("De coach stelt voor", or "Voorstel voor je plan" for FALLBACK, ADR §3.3: a
fallback is never the coach's words), the new item, "in plaats van" + only the old values that changed, the why,
then "Pas het plan aan" (**outline** capsule) and "Hou het plan" (ink text), and "Bespreek het met de coach ›" when the coach
is on. Why outline: a proposal shares a viewport with the screen's primary (Neem dit plan, Stuur, Nu ophalen) or with a
second proposal, and D6 allows one ink-filled button; counting per screen state would make the same card change form.
After a decision the card becomes one result line in place for the rest of the visit (no jump above it; D5 logic).
Placement: Week under its workout; Vandaag under Even checken (phone and wide), never above it, because a T3
proposal is caused by the energy tap and arrives seconds later; chat under its message while OPEN. **Amends D25 and
system §4 "Boxes":** phone Today has two boxes, plus one per open proposal (max 2 shown, then a "Nog N voorstellen
in je week ›" row); wide Today one, plus the same. **Language rule:** for `source: FALLBACK` the client renders the
words-table sentence for the trigger and ignores the server's `why`/`focus` text, so the language always follows the
app's switch.

**D40. Vandaag: a "Gepland" row, proposals after the check-in, a door when a draft waits; the fold does not move.**
The plan for today joins the Past / Liever niet list as a third label/value row, **Gepland**, navigating to Week (›
in the fixed column): "19:30 Basketbal · Zwaar", "Geen training", "… · ✓ gedaan". It is the call's own grammar
("Train zoals gepland" now has a plan to point at) and sits where Today already says how to move (phone: under the
answers; wide: hero right column). Absent without an accepted plan: no nag on the morning page. While a DRAFT waits
(this or next week) the door list gets a lead door "Je weekvoorstel staat klaar · {range} ›" (D9: one door list;
before the Kracht line). Nothing is added above the answers, so the measured fold (D15, D27) is unchanged and needs no
new test. Re-reads: on appear, on pull/↻, and at +3 s and +15 s after a check-in save, then stop (no polling on
Vandaag).

**D41. Chat: a transcript, not an "AI chat".** Coach text flat on `bg` in body type (max 60ch); your messages in a
quiet `surface` panel on the right; day separators left-aligned; no avatar, sparkle, robot, "AI" label, suggestion
pills, animated dots or typewriter. The typing state is the words "De coach denkt na…" with D16's spinner. Composer:
outlined field (1 pt `edge`) and "Stuur" as the chat's one ink capsule, shown only with text (disabled = hidden, width
reserved). Empty conversation before the intake: a left-aligned explanation block in UI voice ("De coach leert je
eerst kennen.") instead of a fake first coach message (the client cannot speak for the model). Coach off: history
stays readable, the composer is replaced by one sentence and a "Coach aanzetten" button that opens the opt-in in place
(not a pointer to a settings path). Failed turn: "De coach gaf geen antwoord." + "Opnieuw" under your message (D3's
inline retry pattern). The transcript is a polite `log`; each message is spoken with "Jij:" / "Coach:".

**D42. Opt-in: two labelled answers, "Gaat mee" and "Nooit", before one deliberate "Zet aan".** The consent text is
the ADR §0 list split into what goes and what never goes, set in the Past / Liever niet label/value form, not a
paragraph of fine print. iOS: a sheet, Annuleren top-leading, Zet aan top-trailing (D21). Web: an inline panel under
the Coach row (or in the chat's off state), Annuleren left, "Zet aan" right as the page's one ink capsule (consent is
not destructive, so D12's outline rule does not apply). Turning off saves at once without a confirmation (it only
reduces what leaves the server) and says so. The sentence names the provider by a display name; the adapter id
("openai-compatible") is never shown (contract gap, hand-back).

**D43. Settings: one "Week en coach" group with two pushed pages.** Rows "Coach" (Aan / Uit / Niet ingesteld ›) and
"Koppelingen" (summary ›). Web: after Taal; app sheet: after Gegevens (D21's order otherwise unchanged; the
destructive group stays last). Pages: web `/settings/coach`, `/settings/koppelingen` (one 38rem column, back to
Instellingen); app: pushed inside the settings sheet's own `NavigationStack`. Why pages and not inline groups: the
profile form (ten fields, a list of fixed sessions) and two credential forms would triple the length of a sheet whose
job is quick switches. Koppelingen: feed rows (label · status square + words · "Verwijderen"), "Agenda toevoegen ⌄"
form, Mealie (address, status, "Token vervangen ⌄"), "Mealie ontkoppelen" last (D12). Status in words with the
existing `StateSquare` (filled / hollow), never colour. Secrets key missing: one sentence (admin: names the env
variable; other users: ask your admin), no forms.

**D44. The app shows Koppelingen; links and tokens are entered in the web app.** *Replaced 2026-11-29 by D52
(ADR 0021 R32, the user wants no redirect to the browser): the app gets every form; kept below for the record.*
Options: (a) full forms in the app;
(b) **status in the app + "Agenda's en Mealie beheren ↗" to the web page**, exactly like "Sleutel vervangen ↗" (ADR
0012 §3). **Decision: (b).** Why: both secrets are copied from desktop web UIs (a calendar's "secret iCal address", a
Mealie API token page); one entry form is one place to test the write-only rules; and the app keeps its "no
credentials typed here" rule. The coach toggle, the opt-in and the profile **are** edited in the app (they are not
secrets). The architect may overrule; then the app gets the web fields in a pushed form page with Annuleren /
Opslaan (D21), nothing else changes.

**D45. Coach profile: read first, edit on purpose.** Settings › Coach shows the profile as label/value pairs ("Wat de
coach van je weet"), with "Aanpassen" opening the form (web in place, bottom Annuleren | Opslaan; app pushed with
Annuleren top-leading / Opslaan top-trailing, D21). Multi-field = explicit save (D2). Controls: text areas, kg number,
date, steppers, a 3-segment Zwaarte track (Rustig / Gewoon / Zwaar; Rust is not a session), checkbox rows for meal
slots (multi-select is not a segmented control). The coach toggle commits on its own and never sends unsaved form
values. The profile stays editable when the coach is off or not configured: it drives the fallback plan. The same
summary feeds the Week door "Wat de coach van je weet ›".

**D46. Weight row: a number, a sentence, an ink mini; no hue.** Label "Gewicht" → latest kg (num 25/29) → trend +
goal sentence (ADR words) → foot "gewogen {date} · laatste 90 dagen". Mini: avg7 as a 2 pt ink line, weigh-ins as
hollow ink3 dots, the standard now mark, the goal as a dashed ink rule **labelled at its end** ("doel 80"), y-domain
union(goal, data) ± 12 %, no mini under 3 points. Why ink: weight is not one of the five metrics, a sixth hue is out
(no new colours) and borrowing one would claim an identity it does not have. Direction carries no valence (losing is
not "good" for everyone). Placement: Week foot (wide: left 7 of 7 : 4) and Presteren (the last card before the doors).
**Amends D24:** the Presteren range control does not drive this row; its window is the contract's fixed 90 days and
the foot line names it.

**D47. Words: what changed from the ADR draft, and why** (full table in the hand-back).
- **"Hou het plan", not "Houd het plan":** the glossary says "hou", never "houd".
- **Proposal fallbacks name the cause in the app's own terms:** T1 says "Je advies vandaag is rustiger dan wat er
  gepland stond" (the call is "Advies" in the glossary; "herstel lager dan gepland" claimed recovery was planned); T4
  says "rustiger bewegen" (GENTLE is "Rustig bewegen, niets forceren"; "vraagt om rust" overstated it); T3 adds
  "vandaag".
- **"Aangepast aan je herstel" split into four:** G7 moves a workout because of the calendar, G3 because of a body
  spot, G2 because of the week verdict; one recovery sentence was false for three of them.
- **Fallback lede and tail no longer repeat each other:** the lede says what the plan is ("Je vaste trainingen,
  aangevuld met wat je meestal doet."), the tail says why there was no coach (off / not configured / no usable
  answer).
- **"Opnieuw proberen" removed from `mealie.FAILED`:** the contract has no retry endpoint, so a verb would be a dead
  promise; the plan-level line points to Koppelingen.
- **Opt-in lists everything §0 sends**, including check-in energy ("hoe je je voelde"), body spots and what you type to
  the coach (the draft omitted them), and what is never sent, including your name and calendar links.
- **Chat off gets a button instead of a settings path**; the daily-limit line no longer scolds ("Dit was je laatste
  vraag voor vandaag."); the tool-limit line gives advice ("Vraag je het in stukjes?").
- **"Agenda's (ICS-link)" → "Agenda's"** with the iCal/.ics explanation in the help line: jargon left the heading,
  and the help line no longer says "iCal" under an "ICS" title.
- **New keys** for every state the screens need (week switch, eyebrows, generating note, discard confirm, status
  inline words, day words, profile fields, feed and Mealie statuses, weight no-trend / at-goal).

**D48. Accessibility and parity.** Every text pair is from system §2.3 (ink ≥ 15.5, ink2 ≥ 7.2, ink3 ≥ 5.07 on
`surface`/`bg`); the strip's boundaries use `edge-bg` (≥ 3.81 on its neighbours); the outline "Pas het plan aan" is ink on
`surface` (≥ 15.5); no new colour, so `tokens.py` needs no rerun. Nothing on these screens depends on hue (grayscale
safe). Targets ≥ 44 pt, ≥ 8 pt apart; tracks 44 pt (status) / 48 (D1 spot tracks unchanged). Live regions: result
lines polite, errors `alert` on web; the chat log polite. Motion: none of its own except D16's spinner (static under
Reduce Motion); result lines appear without animation; the dock and the bar do not animate in. Dynamic Type to AX5:
rows wrap, the stair stays with its word, nothing truncates. Spoken orders in `week-coach.md` §13. Dark, light and IC
use the same roles.

**D49. Web review amendments (2026-11-29, first web build of D33–D48; screens amended in `week-coach.md`, each marked
"Amended 2026-11-29").** What the real build showed that the scratch mock did not:
- *One card per proposal on screen* (amends D34): at the dock the same proposal stood twice side by side, two "Doe
  maar" for one decision. The docked chat shows a one-line pointer when the Week column holds the card. The dock is its
  own screen for D6 (its "Stuur" may share the viewport with "Neem dit plan"); its composer sits at the column foot.
- *Rows that cannot say anything* (amends D35/D36): NONE without a calendar drew seven date-only rows; a phone day
  without busy time drew a bare baseline that read as a third divider. Both go; the phone day head says "Geen
  afspraken" instead. Past rows never say "Rust" without a plan.
- *Chat states* (amends D41): the limit line appeared twice, so it now shows once, in the composer's place; the
  failed line sits outside your panel; the composer is one box holding field and Stuur slot, sticky at the bottom;
  "Jij:" is screen-reader only. *Not configured gets an action* (ADR 0021 R16): each user links their own model, so
  the state says "Je hebt nog geen taalmodel gekoppeld." with "Taalmodel koppelen ›".
- *Taalmodel group* (new, ADR 0021 R16; amends D43/D45): Settings › Coach gets the per-user model connection between
  the track and the profile, Koppelingen's row-and-form pattern, web only (D44); the app shows status + ↗.
  *(App part replaced by D52: the app has the form too.)*
- *Weight mini* (amends D46): dots only at ≥ 6 px spacing (90 days in 120 px made a rope of dots); wide mini under
  the sentence at column width × 72 like its sibling charts.
- *Native controls* (amends D45): `accent-color: ink`; the sub-form commit is an outline capsule so "Opslaan" stays
  the one ink button.
- *Draft bar elevation* (ADR 0021 R19): no shadow, hair top only (D38 edited in place).

**D50. Round-2 web review and first app review (2026-11-29; screens amended in `week-coach.md`, each marked "Amended
2026-11-29, round 2").**
- *Destructive last, one form at a time* (amends D43/§10.1): my §10.1 sketch put "Taalmodel ontkoppelen" inside its
  group, so the build drew a destructive verb mid-page between two groups. It moves to the page end. Two forms on one
  page (Taalmodel, profile) each carry an ink "Opslaan"; only one may be open (D6).
- *No disclosure without content* (amends D37): FALLBACK rows hide `why` (R18) and drafts have no track, so their
  chevron opened an empty block.
- *The goal label belongs to the mini's frame* (amends D46): an absolutely placed label below the plot collided with
  the sentence at 360; beside the now mark it read as the current value.
- *Web settings sub-pages are flat* (amends §11.1's sketch): Coach and Koppelingen were built flat between hairlines
  and read well that way in the 38rem column; asking for panels now would be rework without a gain. The app keeps the
  sheet's inset cards.
- *Aan de slag* (new screen, R15.4/R16.6): a checklist in the settings column, not an onboarding wizard (no stepper,
  no progress bar, no hero), because the "generic onboarding stepper" is exactly the AI-generated look this product
  avoids, and every step already has a home in Instellingen. State = StateSquare + word once, in the right column.
- *Past-row wraps* (amends §2.1): long titles do wrap at 360; first-baseline alignment instead of a one-line promise.

**D51. Round-2 app re-check on the simulator (2026-11-29; amendments in `week-coach.md` marked "Amended 2026-11-29,
round 3").**
- *Draft bar reaches the screen edge* (amends §5.2, app): iOS 26's floating tab bar sits above the home indicator with
  a margin, so a bar placed on the safe-area edge leaves a band where content shows through. The surface goes under
  the tab bar; only the controls sit above it. The native confirm showing as a centred popover without Annuleren is
  iOS 26's own behaviour: accepted.
- *Steppers for times, a real picker for the date* (amends §10, app): a 15-minute stepper fits a narrow, rarely-changed
  day window and needs no foreign control; an ISO "yyyy-mm-dd" field is a developer format in a person's form, so the
  optional goal date gets the native `UIDatePicker` through UIKit interop plus "Verwijderen" to clear it.
- *One single-choice style* (amends §10, app): Dag, Zwaarte and the Coach track use Taal's segmented control; Soort
  wraps as chips with the same selected treatment. Three selection idioms on one page read as assembled from parts.
- *Sub-form commit in the bar* (amends §10, app): the pushed fixed-session page commits with "Toevoegen" as the bar's
  confirmation action; the in-page outline capsule stays web-only, where the sub-form is inline.

**D52. D44 replaced by ADR 0021 R32: every setting is a native page in the settings sheet; no setting opens the
browser (2026-11-29; screens in `week-coach.md` §10.1, §11.2, §15, §16, each marked "Amended 2026-11-29 (R32)").**
Also replaces D49's "app shows status + ↗" and §15's "Instellen ↗" rows. What the app does now:
- *One form grammar for every credential.* Each form is its own page pushed in the sheet's `NavigationStack` (D43,
  D51): native back hidden, **Annuleren** `.cancellationAction` (Esc) and **Opslaan** `.confirmationAction`, semibold
  (⌘S), exactly as the profile form. No commit inside the page, no ink button in the sheet (D21). Fields are the
  app's `FormField` (label above, `surface2` box, 1 pt `edge`); Return on the last field = Opslaan when it is enabled,
  Next before that; Tab moves between fields on an iPad keyboard. Why: a key form that looks like the profile form
  reads as part of the same settings, and one commit place per page keeps D6.
- *Where each form lives* (routes keep the shell's `settings-` prefix; names are suggestions):
  Instellingen root → Garmin-sleutel group: "Sleutel vervangen ›" (no key: the "Sleutel" row itself ›) →
  `settings-garmin-key`. Koppelingen (`settings-links`) → "Agenda toevoegen ›" `settings-links-feed`, "Mealie
  koppelen ›" / "Token vervangen ›" `settings-links-mealie`, ADMIN "Mealie-adres voor deze server ›"
  `settings-mealie-server` (its permanent home; the web only has it inside `/setup`). Coach (`settings-coach`) →
  Taalmodel "Taalmodel koppelen ›" / "Koppeling wijzigen ›" `settings-coach-model`. Aan de slag (`settings-setup`):
  every not-done step pushes the form that does it (GARMIN_KEY, MEALIE_SERVER, MEALIE_TOKEN, CALENDAR, COACH_MODEL)
  or the Coach page (COACH_ON). Account: "Wachtwoord wijzigen ›" `settings-password`; ADMIN "Gebruikers ›"
  `settings-users` (§16.5). The chat's not-configured "Taalmodel koppelen" opens the sheet at Coach › Taalmodel form.
- *Secret fields* (Garmin key, calendar link, Mealie token, model API key, another user's start password): secure
  entry (`KeyboardType.Password`, which turns on iOS secure text entry: bullets, no keyboard learning, no predictive
  bar, hidden in screen recordings; plus `PasswordVisualTransformation`), autocorrect off, capitalisation none,
  **paste allowed** (pasting is the normal path), no reveal toggle (the web has none), never prefilled. **No
  `.password` content type on API keys:** a key is not a login password, so the field must not offer the user's saved
  passwords in the QuickType bar or ask "Save password?"; the brief's `.textContentType(.password)` applies only to
  the real password fields of "Wachtwoord wijzigen" (`ContentType.Password` / `NewPassword`, like the login screen).
  The value lives only in `remember` (never `rememberSaveable`, a store snapshot, a route argument, a log, a crash
  breadcrumb, Keychain or UserDefaults; the dirty check keeps a Boolean, not the value) and is set to "" after every
  attempt, success or failure (as the web; R32). The calendar link stays secure, so it gets no URL keyboard: it is a
  credential (ADR §6.1) that is always pasted, never typed.
- *Keyboards:* addresses (Mealie, the server's Mealie address, the model's Adres) `KeyboardType.Uri`; Model and
  Gebruikersnaam `Ascii`; names text. Autocorrect off and no capitalisation on all of them except names (sentence case).
- *Dirty guard (D51):* dirty = any field differs from its opening value (a typed secret counts). Annuleren on a dirty
  form asks with the existing "formDiscard" dialog; the sheet cannot be dragged away while dirty; untouched forms just
  pop. The shell's dirty flag observes every form, not only the profile.
- *Enabled, saving, result.* Opslaan is disabled exactly where the web disables its submit (an empty required secret:
  Garmin key, feed Naam + Link, Mealie token, start password) and while a save runs; every other check runs on tap
  and answers inline. Saving: a native `ProgressView` takes Opslaan's slot (spoken "Opslaan…", the existing word),
  Annuleren and the fields are disabled; the server's own check may take up to 15 s and the app adds no timer of its
  own. Success pops back to the page that pushed the form, VoiceOver focus lands on the changed row, and a result line
  appears only where the web has one ("Sleutel opgeslagen.", "Gekoppeld.", the password and user words) as that
  group's footnote (polite). Failure keeps the form open with the error haptic (as "Nu ophalen").
- *Inline errors:* under the field they concern (footnote, ink, polite; the field carries the error semantics), with
  the web's code → field mapping (§16.1); errors that concern no field (secrets key missing, network, unknown) are one
  line at the top of the form. A field's error clears when the field is edited.
- *Destructive actions* (Sleutel verwijderen, Mealie ontkoppelen, Taalmodel ontkoppelen, a feed's Verwijderen, Overal
  uitloggen, a user's Uitschakelen / Verwijderen) stay where D12/D50 put them (last group, ink 600 verb + note; the
  feed verb ends its row) and confirm with a native `confirmationDialog`: title = the existing consequence sentence,
  destructive button = the verb, Annuleren as cancel; presented from the verb (iOS 26 popover accepted, D51). No
  swipe-only delete (it hides the action).
- *ENV-managed* (Garmin key, the owner's model, the server's Mealie address): read-only label/value rows, no ›, no
  form, no destructive verb, one footnote (the web's `managed` / `model.env`). Never a greyed form. A 409 on save pops
  the form and re-reads, so the page then shows the read-only state.
- *`secretsReady=false`:* as §11.1: the intro becomes the admin/user sentence for `secretsReason`, add/replace rows are
  hidden (disabled = hidden), status rows stay.
- *The one external link left* is Garmin's own token page in the Garmin key hint ("Garmin Connect-instellingen", the
  drawn external mark): it is where the key is made, not a setting of ours. It opens in an in-app Safari view
  (`SFSafariViewController` presented by the shell over the sheet), so "Gereed" returns to the same form.
- *iPad:* the same pages in the settings form sheet (D21), content max 580; fields scroll above the keyboard.
- *Words:* the app uses the web's form words; R32 removes `settings.linksInWeb`, `settings.linksManage`,
  `setup.inWeb`; the app's `manageOnWeb` and the "web-app" clauses of its key notes go. One gap for both clients
  (R29.3, key required after an address change) is in the hand-back.
- *Scope note for the architect:* the web's Instellingen also has Account (change password, log out everywhere) and,
  for admins, Gebruikers; R32 does not name them, but "every setting" covers them, so §16.4–16.5 specify them in the
  same grammar. They can be cut without touching the rest.

## H. Food log and daily target (ADR 0022, designer sign-off 2026-11-29)

- Input: ADR 0022 (commit d3b6d5c1) §1–§8 (contract §7 fixed), spec `agent-os/specs/2026-11-29-1600-food-log/`,
  D1–D52, `week-coach.md`, the shipped Vandaag (`app-shots/today-393-long-*.png`). A static scratch mock (synthetic,
  not in the repo) of the day page at 393 / 1440 / 3440, the target page at 393 / 1440, the add panes and the Vandaag
  row variants at 393, light and dark, decided D55, D56 and D62 (tool exit 0 everywhere). Screens, wireframes, states,
  shots and fixture scenarios: `food.md`. Every decision binds web **and** app. Words: the designer's §10 table is in
  the hand-back; D64 says what is worth knowing about it.
- Reference for the OFF rules: Open Food Facts terms of use (re-users "have to mention the licence and to attribute
  the authorship to Open Food Facts", link to the site or the product page; data "provided only for indicative
  information", "must not be used for medical purposes"), https://world.openfoodfacts.org/terms-of-use, read
  2026-11-29.

**D53. Eten is a pushed page from a Vandaag row; no tab, not inside Dagboek or Week.** Options: (a) a sixth tab (the
iPhone shows "Meer", D33 rejected exactly this); (b) replace a tab (each of the five is opened weekly or daily; Dagboek
holds the check-in history and notes); (c) inside **Dagboek** as a second list (Dagboek is words about how you felt;
a numeric log with a target beside it makes the tab two products and the journal prompts lose their place); (d) inside
**Week's day** (Week is the plan and is forward-looking; logging yesterday's snack from a plan row mixes plan and
record, the glossary's planned-vs-done line; and Week's phone page is already at its 2400 pt budget); (e) **a pushed
page "Eten" opened from a row on Vandaag**, in the Vandaag stack. **Decision: (e).** Why: you log during the day and
check the number in the morning, and Vandaag is the page you open for both; one tap from the tab root, back returns
to Vandaag. Web `/food` (`?date=`), `/food/target`, `/food/add` (narrow only); nav highlight Vandaag. The target
page is pushed from the food page. No door on Week, Verloop or Dagboek in this slice: one entrance, one place to learn.
Tabs and ⌘1–5 are unchanged; the 5-tab limit holds.

**D54. Vandaag: "Eten" is the fourth row of the Fits list; it is always there; the fold does not move.** The Fits list
(Past / Liever niet / Gepland, D40) is Vandaag's label/value list of practical facts for today; "Eten · Nog 820 kcal ·
nog 48 g eiwit ›" reads in the same grammar and the same place (phone under the answers; wide in the hero's right
column). Nothing is added above the answers, so D15/D27's measured fold holds (no new fold test). Value = a kcal part
(left / over / on target / target before logging / eaten without a target / nothing) + a protein part; kcal is a
ceiling, so the row says what is **left**; protein is a floor, so it says what is still **to go**, then "genoeg eiwit".
Every NL value at the default size fits one line at 393 except the over case (two lines, allowed: the list wraps,
never truncates; mock `today` variants). Always present, because it is the only door to logging; with no target and
nothing logged it says "Nog niets vandaag" (a fact, not a nag: no exclamation, no call to action). **Amends D40**
(fourth row).

**D55. Day page: one number first, the log as one ruled list; wide 7 : 4 with the add flow docked.** First read =
the lede "Nog 820 kcal voor vandaag." (760 head + 440 tail, one ink); then one thin ink meter to the target with both
ends labelled ("1.430 gegeten", "doel 2.250"), the macro line, and the "Je dagdoel ›" door row. Rejected: calorie
rings and per-macro progress bars (the stock fitness-app dashboard; three rings make three first reads), a stacked
bar per meal slot (the rainbow composite, colour legend), a card per meal (the uniform-card grid). The log is four
slot sections flat on `bg` between hairlines (D23's flat door grammar), one shared column set (name | amount | kcal)
across the page so numbers line up; entry kcal 400, slot totals 640 ink2, so the lede stays the only large number.
Empty slots draw nothing. Planned meals sit in their slot with an **outline** "Gegeten" (one tap logs 1 portion;
"Eten toevoegen" is the page's one ink button, D6). Day stepper at the right of the eyebrow (‹ date ›, no future).
Wide (content ≥ 940, D28 rule): left 7 = the page; right 4 = the add flow docked as a sticky `surface` panel, the
page's one box: at 1440 and on an iPad in landscape you search and see the day grow beside it, which is the use of
width a sheet over a 1172 px page would waste. 3440 keeps the 1240 cap (as every page). Height budget at 393 ≤ 1600
pt on `food-day` (mock ≈ 1390).

**D56. Add flow: four methods on both clients; barcode lives in the search field; the slot is chosen at the commit;
the container stays open.** Methods `Gepland · Zoeken · Beschrijven · Snel` as the small segmented control (D24
form). Options for barcode: (a) a fifth segment, app only (two different switches on two clients, and five labels do
not fit 353 pt at AX sizes); (b) **a scan button beside the search field in the app, and a typed 8–14 digit query on
both clients goes to the barcode lookup.** **Decision: (b):** the same four words everywhere, and the web gets barcode
entry by typing at no cost. Options for the slot: a slot track at the top of the sheet (two stacked segmented
controls, anti-pattern) or a per-slot "+" on the page (four identical verbs, MyFitnessPal's grammar) — **decision: a
"Maaltijd" picker in each commit step**, defaulting by the clock for today and **with no default for another day** (a
guessed slot for yesterday is fake data, the pre-picked-answer anti-pattern). Container: iPhone / narrow iPad = sheet
`.large` with **Klaar** top-trailing (each add commits on its own, like Settings, D21), web narrow = a page, wide =
the docked panel. It stays open after an add with an inline "✓ … toegevoegd bij …" line (breakfast is three items;
results inline, never a toast). Search runs on submit only, 3+ characters (OFF terms: no search-as-you-type), with
"Eerder toegevoegd" from `GET /api/food/recent` before the first search (no OFF call). Pushed steps use a fixed bar
title ("Hoeveelheid", "Schatting"): the product name as bar title collided with the bar buttons in the mock.

**D57. Estimate confirm: every item visible and editable, nothing pre-saved, one POST per item.** S1 says estimates
are never stored without an explicit POST; the design makes that visible: the step's title says whose estimate it is
("Schatting van de coach"), the lead sentence says it is only in your day after Toevoegen, each item has "Aanpassen"
(fields open in place) and "Weglaten", the commit counts what is left ("3 onderdelen toevoegen"), and dropped items
are named ("1 onderdeel kon de coach niet goed schatten; dat is weggelaten."). Estimated entries keep the line-2 note
"schatting" on the day page for good. The request pane says what leaves the server before you tap ("Je beschrijving
gaat naar {provider} om te schatten. Er gaat verder niets mee.", ADR §0). A failure mid-batch keeps the unsaved items
and says how many were saved (no silent loss, no duplicate on retry). Rejected: checkboxes per item (pre-ticked boxes
are the pre-picked anti-pattern; unticked ones add ten taps), a spinner with "AI is thinking" framing (D41: the words
"De coach schat in…", D16's spinner).

**D58. Garmin items say which total counts; the editor is a sheet (app) or in-place form (web); delete confirms.**
ADR §1 counts GarminCoach entries when there is one, else Garmin's totals; never both. That rule changes your numbers
when you add the first item to a Garmin day, so the page says it where it applies: on a GARMIN day under the macro
line ("…Voeg je hier iets toe, dan telt alleen wat je hier bijhoudt."), and on a GARMINCOACH day the Garmin items move
into one collapsed group "Ook in Garmin Connect · 2, telt niet mee" with the reason. Garmin items are read-only
disclosures with "Verbergen" (save on tap, reversible, no confirm); hidden ones collect in "N verborgen onderdelen".
Entry editor: app sheet Annuleren / Opslaan (D21), web row-in-place form (one open at a time, D50); fields by source
(PLANNED/MEALIE: servings only, the server computes); "Verwijderen" last with D12's confirm (it removes data the
target learns from).

**D59. Incomplete day: a checkbox that saves on tap, with its consequence.** "Niet alles bijgehouden" + "Dan telt
deze dag niet mee bij het leren van je verbruik." It is a fact about the day that steers the adaptive estimate (ADR
§3), so it sits at the end of the day's list, never pre-ticked, shown only once something counts (`intakeSource` ≠
NONE). Rejected: a toggle in the header (it would compete with the lede), a prompt each evening (a nag).

**D60. Open Food Facts: attribution with a licence link wherever OFF data shows; limits are said plainly.** Words
"Productgegevens: Open Food Facts (ODbL)" with "Open Food Facts" linking to the product page (or the site) and "ODbL"
to the licence, foot 13 ink3: under search results, in the amount step, in an OFF entry's editor, at the end of the day
page when `offAttribution`. The amount step adds "Een indicatie: kijk op het etiket als het precies moet." (OFF:
indicative only); no "verified" claim, no medical word. The search pane says what goes to OFF ("Je zoekwoorden en
barcodes gaan naar Open Food Facts, verder niets."). 429 is server-wide, so the line names the server ("…krijgt even
te veel vragen van deze server. Probeer het over een minuut opnieuw.") and the recent list stays usable; no countdown,
no auto-retry. Not found offers the two real next steps ("Zoek op naam", "Snel invoeren").

**D61. Target page: the arithmetic as a ledger, the safety rule in words, the source honest.** The page exists to
answer "where does 2.250 come from?", so the arithmetic is the content: one panel with rows Je verbruik (+ source
line: "gemiddelde van je laatste 7 dagen in Garmin" / "geschat uit wat je at en hoe je gewicht veranderde"), Afvallen
{pace} (− deficit), Je training vandaag (+ adjustment), Ondergrens (only when `floorApplied`, the amount it lifted),
a 1.5 pt ink rule, Dagdoel, Eiwit. Numbers right, tabular; "afgerond op 10 kcal" under the sum (the rows can differ
from the sum by ≤ 5). The floor rule is always printed in "Zo leert het" ("niet onder je rustverbruik in Garmin en
nooit onder 1.200 kcal"), so the safety is visible before it applies. NONE draws **no ledger** (no invented numbers)
and says what is needed in plain words. The client counts complete days from the history for "{n} van 14". One
disclaimer, glossary-style: "Je dagdoel is een schatting om op te sturen, geen voorschrift." (never "geen medisch
advies"). "Tempo aanpassen ›" goes to Settings › Coach, where ADR §5 puts the pace (new profile row "Afvaltempo", a
4-segment control, D51 style; D52's native page in the app). Always today's target.

**D62. History chart: dots on per-day dashes, incomplete days in a lane, weight as a second small multiple.** The
mock first drew 56 intake bars from zero with target and expenditure lines: every bar looked the same height under a
wall of ink and the differences (±300 kcal near 2.250) were invisible. Now: complete days = ink dots, each day's target
= a short ink dash, expenditure = a dashed ink2 step line, y-domain = union ± 12 % (dots need no zero; system §6 rule
5); incomplete days = hollow ink3 dots in a 14 pt lane under the baseline, not at their partial value (the "partial
total as a collapse" anti-pattern); today not plotted. A connected target line became a comb (the target moves daily
with training), so per-day dashes: a dot on its dash reads "on target" with no scale lookup. Weight (avg7) below as
D46's ink line on the same x positions: the two together tell the adaptive story. End labels in a 96 pt (phone) /
120 pt (wide) gutter, HTML text; < 3 points → text. No hue.
*Amended after the F5 web shots (2026-11-29):* the expenditure line is solid 1 pt ink2, not dashed (at 360 the 56
per-day target dashes merged into a dashed line of their own and the two series could not be told apart); the only
end label is expenditure (the last plotted target is yesterday's and contradicted the lede); no plot 1 when the 56 days
hold no target or expenditure (dots with nothing to read against); the key lists drawn series only. `food.md` §9.

**D63. No valence anywhere in food.** No green/red for under/over, no streaks, badges, "goed bezig", celebrations or
warnings; over the target is a number ("190 kcal boven je doel"), protein met is "genoeg eiwit". Why: eating and
weight are where a judging UI does harm, colour never carries a verdict in this system (§2.4), and the coach, not the
chrome, gives advice. The words use "schatting" for every estimate (expenditure, the model's items, the target).

**D64. Words: notes on the §10 table** (full table in the hand-back).
- "Eten" (page, row) and "Dagdoel" (target) are everyday Dutch; "verbruik" for expenditure and "rustverbruik" for
  Garmin's BMR (never "TDEE", "BMR", "macro's" in headings). "Afvaltempo" in the profile.
- "Beschrijven", not the ADR's "Beschrijf": segment labels are infinitives or adjectives (Zoeken, Gepland, Snel); an
  imperative among them reads as a button.
- Items of an estimate are "onderdelen"; entries on the page have no generic noun (their names are the label).
- **ADR 0021 `optin.sends` must grow** (ADR 0022 §0 amends ADR 0021 §0: intake totals and the target go into the coach
  context, and describe requests send the text). Proposed wording is in the hand-back; without it the consent text
  under-reports what leaves the server.
- Every §7 error code has words; the `INVALID_NUTRITION` consistency rule needs a `field` name (proposal `macros`).

**D65. Accessibility and parity.** Every text pair is from system §2.3 (ink ≥ 15.5, ink2 ≥ 7.2, ink3 ≥ 5.07 on
`surface`/`bg`); the meter's fill and tick are ink (≥ 15.5 on `bg`); its `band` rest is decorative because both
numbers are printed as text at its ends (the meter never carries meaning alone); the chart's baseline is `edge-bg`. No new colour, so `tokens.py` needs no rerun. Grayscale-safe: nothing
depends on hue. Targets ≥ 44, "Gegeten" 36 visual / 44 hit. Live regions: added / saved / deleted lines polite,
errors `alert` on web. Motion: D16's spinner only (static under Reduce Motion); nothing else animates. Dynamic Type to
AX5: rows stack, nothing truncates. Spoken orders in `food.md` §12. Dark, light and IC share the roles.

**D66. Model picker (ADR 0021 R34): a field that becomes a text box, never a stray row.** Shape and states in
`week-coach.md` §10.1 (amendment R34). Why each choice:
- *Field grammar, not a list cell.* The first app build drew Model as a white inset-card row (label inside at 17 pt,
  value trailing) between three `FormField` boxes: two systems on one form, and the brightest surface on the page
  read first. A long Ollama id (`llama3.1:70b-instruct-q4_K_M…`) squeezed the label to one letter per line. Label
  above and value in the box fixes both, and matches the web.
- *Naam beside Adres.* Naam names the server, so it sits with the server fields; Model comes last because it depends on
  all three above it. The two builds disagreed (web after Adres, app last); the web order wins.
- *Load in place, open on success.* Pushing a page that then pops itself on a 502 is motion without content (seen on
  the device: about 1.5 s of `model.loadingModels`, then a pop). The web already loads on the trigger.
- *One control per value.* After `model.other` or a failed load, the picker and a second "Model" box showed the same
  value; the box replaces the picker (the web does this for `model.other` already).
- *App list colours.* A bare SwiftUI `List` draws the system grouped greys (#F2F2F7 / #1C1C1E), cooler than the app's
  `bg` (#EEECE9 / #0F0E0C): the page changed colour on push. Use the app's tokens.

## I. Calendars from the phone (ADR 0023, designer sign-off 2026-11-29)

- Input: ADR 0023 §1–§8 (commit b1dc2042), `week-coach.md` §11 and §16, D43, D50–D52, glossary "Week en coach".
  Screens in `week-coach.md` §11.3; words in ADR 0023 §8 as amended. No mock: one settings section and one list change,
  drawn from existing parts (StateSquare, LabelValue, ink text rows, the profile's ✓ rows, D52's form page).
- Reference: Apple HIG, Privacy › Requesting permission and Pre-alert screens
  (https://developer.apple.com/design/human-interface-guidelines/privacy, read 2026-11-29): purpose strings are "a
  brief, complete sentence that's straightforward, specific", active voice, with a period; a screen before the alert has
  "only one button" that opens the alert, never titled "Allow" or similar, with no way out that skips the alert.

**D67. A device source is a calendar in the same list; the app lifts its own source into a section above it.**
Options: (a) a separate "Apparaten" group on both clients; (b) **one list of calendar sources, device rows first, and
on the app the own install's source as its own section "Agenda's op deze iPhone" above an "Andere agenda's" list**;
(c) a pushed page "Agenda's op deze iPhone" from a row in Koppelingen. **Decision: (b).** Why: to the planner and the
week view a device source is just more busy time, so on the web it is a row like a feed (label, StateSquare + words,
"Verwijderen") and needs no new group; (a) would split one kind of thing by plumbing. The app's own source is
different in kind on that screen: it is the only one it can switch, pick and repair, so it gets the controls, and
listing it again in the list would say the same thing twice. (c) hides the main path one level deeper for a section
that is three rows long. Device rows go first because the add row ends the list and belongs to the ICS feeds. The ADR
§7 path "Settings › Coach › Agenda's" is this page (Instellingen › Week en coach › Koppelingen); no new root row.
"Niet meer gebruiken" ends its own card rather than the page: like a feed's "Verwijderen" it removes one calendar
source in place, and the page end already holds "Mealie ontkoppelen" (D12). The app's Aan de slag CALENDAR step now
opens Koppelingen, where the one-tap path is.

**D68. Permission in context, then the checklist before anything leaves the phone.** "Agenda's gebruiken" opens the
iOS alert directly: the section head and the intro are the context, so no pre-alert screen (HIG: a custom screen is for
when context is not enough, and may only lead to the alert). After a grant the checklist page opens with the defaults
ticked and **Opslaan** sends the first push; Annuleren leaves the section off. Options were (a) turn on at once with
defaults and let the user review later, or (b) **show the checklist as the confirm step**. **Decision: (b)**, one tap
more, because the defaults can be wrong for this person in ways we cannot detect (a partner's shared family calendar
counts as busy) and the moment of turning on is when someone looks. The page is a D52 form (Annuleren / Opslaan,
dirty guard, inline top line) for first use and every later edit, and Opslaan waits for the PUT so "saved" means the
server has it; background pushes stay silent (ADR §4). None ticked: checked on tap (`calendar.device.none`), not a
disabled Opslaan (D52 disables only for an empty secret). Denied, restricted and write-only all read as DENIED with
"Toegang geven ⧉" to iOS Settings and the exact iOS choice to make ("Volledige toegang"); on return with access the
flow continues where it stopped. No calendar colour dots: hues the system does not have, which could read as metric
colours. **Open for the architect (ADR §7):** defaults leave **all** subscriptions unticked, not only holidays (iOS's
holiday calendar is a subscription; sports fixtures and school terms are rarely one's own commitments), and a calendar
added later counts unless it is a subscription (the app stores the unticked set).

**D69. Status in the feed's words, absolute times, a stale line that names the device.** Device rows reuse `feed.OK`
"bijgewerkt {time}" with the feed's time format (today "10:30", earlier "28 nov, 10:30"), not "Bijgewerkt {relative
time}": a relative time is wrong a minute later unless the screen ticks, and one list must not mix two time grammars.
So the draft's `calendar.device.updated` goes. Stale is a hollow StateSquare (never colour) + the old date + a tail:
for another device "open de app op je iPad" (the draft said "op je telefoon" for every device, wrong for an iPad;
"Al een paar dagen" repeated what the date shows, and "om bij te werken" repeated "bijgewerkt" in the same line); on the device itself "bijwerken lukt nu niet",
because telling someone to open the app they are holding is wrong and the only cause left is a failing push.

**D70. Words: notes on the §8 table** (full diff in the hand-back).
- *Device-neutral where the text can show on an iPad:* the intro, the usage string ("blijven op dit apparaat") and the
  stale tail no longer say "telefoon"; only the titles name the model (`title` / `titleIpad`, `{label}`).
- *The intro says what leaves and when it updates*, in plain Dutch: "Alleen je bezette tijden gaan naar de server"
  (the draft's "Alleen wanneer je bezet bent gaat naar de server" had a clause as its subject and read translated);
  "De app werkt ze bij als je hem opent" sets the expectation behind stale (no background fetch, ADR §4). Its first
  sentence went: the head and the button already say "use the calendars on this iPhone".
- *The web note names the case it exists for:* "Gebruik je Apple Agenda of andere agenda's op je iPhone of iPad? Zet ze
  aan in de app." Apple Agenda users are the ones who reach a dead end at the iCal-link form (ADR context).
- *Removing never sounds like deleting:* the confirm title is "Agenda's op je iPad niet meer gebruiken?" (not "iPad
  verwijderen?"), the message "Er verdwijnt niets uit je agenda.", the button `turnOff`. The row verb stays
  "Verwijderen" so one list has one verb.
- *New keys:* `allDayNote` (all-day events count only when set to Bezet: the planner's silent surprise otherwise),
  `staleHere`, `others`, `rowLabel`, `removeTitle`, `removeNote`, `removeNoteOther`. `err.TOO_MANY_DEVICES` says
  "Verwijder er eerst een" (the list's verb) instead of "Haal er eerst een weg".
- *Accessibility and parity:* no new colour or token (`tokens.py` needs no rerun); all text pairs are ink / ink2 on
  `surface` / `bg` (system §2.3); state is the StateSquare shape + words; targets ≥ 44; result and error lines polite;
  Dynamic Type to AX5 wraps, nothing truncates except the D52 bar title; light, dark and IC share the roles.

## Web components as the app's (ADR 0028 item 12, 2026-11-30)

**D71. Three button roles, one segmented look, on the web.** Buttons are capsules in the app's GcButton roles, drawn in ONE
block of `frontend/app/ui.css` (component sheets only place them): **Primary** ink fill (`.ui-btn` full width 52, `.wk-primary`,
`.v3-btn`, `.bm-primary`, and since V5-3 the Energie `.en-primary`), **Secondary** 1.5 px ink outline (`.ui-btn2`, `.wk-outline`, `.st-outline`, `.kr-done/save/reset`,
`.wh-done`, the body picker's other buttons; `.ui-btn2` was a `surface2` fill at 1.1 : 1 on `surface`, so it had no visible
boundary), **Plain** ink 600 text in a capsule press shape (`.wk-textbtn`, `.v4-textbtn`, `.v3-linkbtn`, `.kr-dismiss`,
`.dp-today`, `.bm-whole`). D6 holds per view: Vandaag PENDING keeps Nu ophalen as the one ink and the check-in ask steps down
to Secondary; the inline food editor commits with Secondary (Annuleren Plain) under "Eten toevoegen"; Settings has no ink
(its form commits are Secondary, as D49 already said for sub-forms). **Every segmented control** (check-in energy and
answers, Week status, Taal, Coach track, food methods/units, Verloop bar, range, Voor | Achter, the picker's Soort and Ernst,
the spot page) follows D23: `surface2` track with a `hair` ring, the choice a `surface` pill + 1 px `edge` ring + 640, never
ink; answer tracks keep their check. This amends D1's ink fill for the web. Ratios: `edge` on `surface2` 3.55 light / 4.26
dark (1.4.11), labels ink2 on `surface2` 7.67 / 8.01. **Dark divergence (closed by D72, 2026-12-01):** the app's switch fills the dark choice with ink
(`switchSelection`, design pass S9) because `surface` is darker than the track; the web keeps D23 in dark too and relies on the
`edge` ring (4.26 : 1) + weight; one of the two should move. The − / + steppers are the app's 44 round `edge` outline.

**D72. One selection grammar on both platforms: a lighter knob with an edge ring, never ink (ADR 0028 item 18; closes D71's
dark divergence; amends D1, D23, D71).** Evidence (2026-12-01): the app's `ComponentGallery` snapshots (iPhone light/dark,
`mobile/ui/build/snapshots/component-gallery/slices/iphone-{light,dark}-2.png`) and the web's Week, check-in, Settings › Coach
and Eten › Toevoegen at 390 and 1280 in both schemes. Today the app draws a chosen Answer as an ink fill + ✓ in both themes and
a chosen dark Switch as an ink fill, while its own `Segmented` (Basics.kt, the range control) and the whole web draw a
`surface` pill + `edge` ring + 640. So a person sees three selection looks across the two clients, two of them in the app.
Options: (a) ink everywhere (D1's original: the fill alone is 16.7 / 13.7 : 1 against the track); (b) D23 everywhere as the web
has it (`surface` on `surface2` in both schemes); (c) D23's grammar with the knob one step **lighter** than its track in both
schemes. **Decision: (c).**
- **Rule.** A segmented control is a track holding a knob. Track: `--seg-track` with a `hair` ring. Chosen option: a
  `--seg-knob` pill + a 1 px `edge` ring + label ink 640. Unchosen options: no fill, label ink2 at the regular weight. Light:
  track `surface2`, knob `surface`. Dark: track `bg`, knob `surface2`. IC follows the same aliases. **A view switch** (Deze
  week | Volgende week, Taal, Coach Uit | Aan, Verloop's bar, range, Voor | Achter, food methods) is exactly this. **An
  answer** (check-in energy and spots, Week status, Soort/Ernst, the spot page) is the same knob plus a ✓ in ink before the
  label; it keeps its 48 / 56 height. Never an ink fill for a selection on either platform; ink stays the one Primary (D6).
- **Why not ink.** A check-in with energy + three spot answers put four ink blocks on Vandaag at rest, out-shouting the
  verdict and Nu ophalen, the first read; in dark an ink fill is a near-white block, the brightest object on the screen.
  D6 already had to say "selected segments are state, not buttons"; a rule that needs that footnote is a weak rule.
- **Why not (b) in dark.** Dark `surface` (#1b1917) is darker than `surface2` (#262421), so the web's knob read as a hole
  in the track (S9's complaint was right: the knob was not raised). iOS's segmented control and GitHub Primer
  (`controlKnob` #262c36 on `controlTrack` #010409, primitives 11.10 dark) both lift the knob by making it lighter than its
  track. Swapping the track to `bg` does that with existing tokens, no new colour.
- **Ratios (WCAG 2.x).** The cue is the `edge` ring plus weight (and the ✓ on answers), never the fill alone.
  Ring against track: light 3.55 (edge/surface2), dark 5.32 (edge/bg); ring against knob: 3.94 / 4.26; IC light 8.32 / 9.21,
  IC dark 11.03 / 8.81: 1.4.11 passes everywhere. Knob vs track fill (not the cue): 1.11 light, 1.25 dark (lighter, was
  1.13 darker). Labels: chosen ink on knob 18.51 / 13.73; unchosen ink2 on track 7.67 / 9.98 (1.4.3 AA).
- **Web (done, 2026-12-01).** `--seg-track` / `--seg-knob` in `app/globals.css` (light `surface2`/`surface`, dark
  `bg`/`surface2`); every track and chosen rule in `app/ui.css` (`.ui-seg`, `.ui-switch`, `.ui-track`, `.ui-switch4`),
  `status.css` (`.v3-seg`) and `body-map.css` (`.bm-switch`, `.bm-choice`) uses them; `componentLook.test.ts` pins it.
- **App (to apply).** `GcSegmented` both styles and `Segmented` (Basics.kt) follow the rule; `switchSelection` returns the
  knob for both themes; `ColorSchemeContrastTest` asserts the ring (3 : 1 against track and knob) and that the knob is
  lighter than the track, instead of the dark fill. Filter chips (`GcFilterChips` ink fill vs the web's ink outline) and
  the setting toggle (`GcToggleRow`, an ink track when on) are not segmented controls and are out of this decision.

**D73. Text fields are the app's FormField on the web (ADR 0028 item 15).** One block in `app/ui.css` draws every text,
number, date and time input, textarea and select (and the model picker `.cm-pick`, D66): `surface2` box, 1 px `edge`
(3.55 on surface2, 3.34 on bg, 3.94 on surface; 4.26 / 5.32 / 4.83 dark), `r-control` corners, 48 px (the app's 48 pt),
14 px side padding, body 17 in ink, placeholder ink3 (5.39 / 5.59). Focus: the outline turns ink2 and the global 2 px
focus ring shows. Invalid: a 2 px ink outline (1 px border + 1 px inset ring, no shift) with the error as words under the
field (ink 560, 13 / 18). Label above in ink2 15 / 560, inset 16 like the app's, so it starts over the field's text; field
hints and errors share that inset. Disabled: ink3 text, the `edge` outline stays (the web's disabled-control rule; the app
uses `hair`). The rule has zero specificity, so component sheets only place fields and never depend on load order. The
chat composer stays its own box (the app's too). Previously each sheet drew its own field on `surface` (settings, auth,
users, coach settings, food, strength, journal, check-in), at 44 px with labels in ink 600.

## Food macros per meal (persona test B4, 2026-12-02)

**D74. Macros per meal as one quiet line under each slot head; the items without macros say so on their own row and
are named in the day's caveat; no setting (food-macros.md; amends food.md §3.1, §6, §11, §12).** Options: a per-person
setting (serves each group exactly, but two layouts and a switch the carb counter must first find), a disclosure
"Per maaltijd" (hides the meal figure that a carb counter reads at every meal: the meal is the unit of carb counting,
ADA/CDC), macro columns per row (breaks the shared row grid at 393 and triples the numbers: Sanne's and Fatima's
complaint), **one footnote line per slot** "Eiwit 18 g · koolhydraten 62 g · vet 9 g" (ink2 400, tabular, not in the
heading; ≈ +80 pt on `food-day`, inside the 1600 pt budget; the lede stays the one first read). Per item: the editor,
where recipes now get the OFF preview line. C10: line 2 of a counted entry says "alleen calorieën" or "{macros}
onbekend"; `food.macros.unknownNamed.*` names up to three items ("…en {n} andere") and which macros, so a carb counter
knows whether the carb total is exact. Vandaag row and the day line's content unchanged (carbs join the glance row only
with a carb target, B5). AX sizes: macro lines one part per line, no dangling " ·". No new colour or token. Nine new
words (food-macros.md §8).

## Same as yesterday (persona test B1, 2026-12-02)

**D75. "The usual" per meal, not per day: a "Gisteren · {names} · (Ook vandaag)" row in today's empty slot, one atomic
copy with an untimed undo, and a "+" with the last amount on "Eerder toegevoegd" (food-same.md; amends food.md §3.1,
§4.4, §12).** Options: copy the whole day (logs dinner at breakfast: fake data), a hidden swipe as MyFitnessPal has (not
discoverable, no word "gisteren" on screen), a Primary "Herhaal gisteren" (a second ink button beside "Eten toevoegen",
D6/D71), **a Secondary row in the Gepland grammar** shown only on today, only in a slot that is empty, has no planned
or fixed meal (they win) and whose clock window has started, with yesterday's names and kcal before the tap. One tap =
`POST /api/food/days/{date}/copy` (proposed, one transaction, yesterday's stored numbers so the preview is the result;
PLANNED → MEALIE, GARMIN never). Undo lives in the result line until something replaces it (D3: no timer, WCAG 2.2.1);
it exists here and not for "Gegeten" because a copy is several entries in one tap. Recent rows gain a 44 round "+"
into the slot picker above the list (existing picker; existing POST); the list does not reorder during the visit. Not
on past days, not on Vandaag (B6 open). Fatima's breakfast: 14 taps → 2. Seven new words (food-same.md §9).

**D76. Carbs join as parts and lines, never as a new block or meter (ADR 0022 F22, b5-carb-target.md §8–§9; amends
food.md §2, §3.1, §8, week-coach.md §4, §10, D74 §5).** Vandaag: a third part in the web row and a second line in the
app readout (parts from FoodText, never a split string), left out once the kcal target is used up. Day line
"koolhydraten x van y g" (nothing logged: "koolhydratendoel y g"). Dagdoel: a carb row after Eiwit (capped note as a
second foot line; NO_WEIGHT/NO_ROOM: empty value, the note says why); the doctor line under the panel, foot 13 ink2;
the offer as a door after Tempo aanpassen (label "Koolhydraten voor je training", value "Uit"). Week: a fuel block after
the adjusted line in the shared WorkoutRow (title 15/600 ink, lines 15 ink2, note + doctor line one foot paragraph
13 ink3), hidden on SKIPPED items and past days. Settings: a read row plus a form control after Afvaltempo, saved with
Opslaan; fixed-session minutes step 5 up to 120, 15 from 120 to 300. Spoken: the Vandaag button joins parts with ", ";
AX5 one part per line. Eight words changed or added (design review 2026-12-02).

## Lose, maintain or gain (persona test B7, 2026-12-02)

**D77. The target follows a chosen direction (Afvallen | Houden | Aankomen) plus a pace, and an over day is put in its
7 days in numbers, never in advice (food-goal.md; proposal for an ADR 0022 ruling; amends food.md §3.1, §8, §10, §12,
D61/D64 words).** GAIN paces 0,25 / 0,5 kg a week with a surplus capped at 500 kcal a day and 0,5 % of body weight a
week (Iraki 2019); a goal weight on the reached side zeroes the energy row in both directions ("Streefgewicht
bereikt"); a binding cap is named under the row in both directions. New profiles start "not chosen" (= Houden, no
deficit nobody asked for); existing users keep LOSE with their pace (HOLD at 0). Chosen in the intake (never assumed),
a new setup step GOAL (coach off too), Settings › Coach and the Dagdoel/Gewicht door, all labelled "Afvallen of
aankomen" (replaces "Afvaltempo" and "Tempo aanpassen", which Sanne did not understand). The ledger label comes from the
target, not the profile. The 7-day line sits under the Eten meter only on an over day (or the morning after), from a
server-side `weekBalance`, with at least 4 complete days; it states under / over / about even both ways, and no word
of making up for the day ("inhalen", "compenseren"), in the UI or the coach. Vandaag unchanged (B6).

## Vandaag by the person's goal (persona test B6, 2026-12-02)

**D78. The weight direction picks the Vandaag order; the science sits behind one remembered disclosure; one goal line
that never judges (today-goal.md; needs ruling R-5 as ADR 0024 §4.5; amends ADR 0024 §1.5, redesign.md §8.1 R12, ADR
0028's web Vandaag).** LOSE or GAIN = goal order: date · coach note · Eten │ Gewicht · verdict · plan · prompt; HOLD or
not chosen = day order (unchanged). Date line and note are fixed on top for everyone; the order changes only when the
person changes the direction, and only at scroll 0 (last direction kept on the device). The three answers (with the
week row), Bij jou gezien and Alle cijfers (web also Wat werkt) go behind one disclosure row at the end, "Training,
herstel en slaap / De cijfers achter je advies", collapsed by default for everyone and remembered on the device (Pieter
opens it once; Sanne, Marieke, Fatima never see it); verdict, because-line, Past, open spots, Kracht, Je week and
Dagboek stay visible. In goal order the Gewicht readout's line is "nog {kg} kg tot {goal} kg" (or "streefgewicht
bereikt"), the trend its second line; no pace comparison, no "op schema", no projection, no colour; no goal line in day
order. Fold: same four answers in both orders plus the goal line in goal order (fit 3 drops the trend, never the goal
line); N2 stands on SE. No REST change. Four both-client words, two app-only state words.

## Push notifications v1 (PO 2026-12-02, lead rulings L1-L8, ADR 0031)

**D79. Instellingen › Meldingen is one page of commit-per-field rows under a status line; the web's "this device" block
is the only place that differs; the workout's "Hoe ging het?" is one grouped section at the top of the detail
(notifications.md; words for ADR 0031).** Root: a Meldingen group between Coach and Koppelingen, one row with its state.
The page answers "will anything arrive?" first (status line with Hervatten / Alles weer aan inline), then the PO's
order: this device (web: install hint / unsupported / blocked with the platform's path / Primary "Meldingen aanzetten",
the prompt only from that tap / on with Testmelding sturen; app: the one ink2 hint line, no link) · Apparaten (rows →
a page in the app, a disclosure on the web: on/off, test, Verwijderen with confirm; the test in the app too, so the app
can test the home-screen web app on the same phone) · Soorten (toggle rows with one plain line; Weegmoment a picker
row: Elke week / Elke 2 weken / Uit + Weegdag, "Geen vaste dag") · Stille uren (15-minute steppers; Stil tot
morgenochtend and Pauze 7 dagen as rows that name their exact end) · Hoeveel per dag (1 | 2 | 3) · Details (one toggle,
the never-list always visible) · privacy line · full-width Secondary "Alles uit", undone by the same button. Options for
the feel answer: a Primary pair (two ink buttons break D6 and make one answer look right), thumbs or emoji (judging
and generic), a 1-5 scale (the PO chose two words), **two equal Secondary capsules that save on one tap**, then a list
row with the answer and note, and a form (segmented + note ≤ 200 with an always-visible counter) to change it within
7 days of the workout's date; read-only after. A due spot row sits under it. New for `GcToggleRow`: the switch drops
under the text at accessibility sizes. Push templates: the PO's verbatim, plus six added where a rule broke (no
distance, yesterday with details, highlight words, a 0 km week, lock-screen durations, the test push).

## Weigh days in the week plan (owner 2026-12-02)

**D80. Weigh days are a profile setting beside "Afvallen of aankomen"; Week shows them as the quiet last line of the
day, "Wegen · 's ochtends" or "Wegen · ✓ gewogen", never a session and never a miss; T2 follows them
(weigh-days.md; needs a profile field, a Week day field and an ADR 0031 amendment; amends week-coach.md §2.1, §2.4,
§4, notifications.md §2.3, §6.1).** Where: options were Week (a settings door between the days), the Meldingen page
(a reminder setting, but Week shows them with pushes off too) and **the coach profile** (a plan, works with the coach
off), edited in the Wat de coach van je weet form after "Hoe snel", with doors from Gewicht and the T2 page (deep link
`:weighDays`, as `:pace`). Picker: seven independent toggles in an equal 4 + 3 grid (one row of 7 at ≥ 600), D72's
answer look, never a flowing chip row (a ✓ that widens a chip moves the next day under the thumb; the fixed-meal Dagen
picker has that bug) and never an ink fill (three ink blocks against one Opslaan); AX sizes: seven checkbox rows. Week:
options were a mark on the day strip (no labels allowed there, no strip without a calendar), the day head's right slot
(taken by the call on today: two places for one item) and a first line (reads as the day's main item on the ledger's
first baseline); **the last line of the plan cell in the meal grammar**, no time column, no stair, no icon. A missed
past day looks exactly like a planned one, as a past PLANNED workout does; two weigh-ins are one ✓; a weigh-in on an
unplanned day is not shown (Week is the plan; Gewicht is the log); the current days apply to the whole shown week (no
history); with no plan and no calendar only the weigh days are drawn. Height budget 2480 with three lines. T2: on a
planned day a morning push only if that date has no weigh-in, never moved to the next day, push words unchanged; the
row reads "Op je weegdagen · ma, wo, vr" and its page is Op je weegdagen | Uit + the Weegdagen row. Proposed rulings:
retire `weighDay` (R-1: "Weegdag" and "Weegdagen" on one screen), A5 extras only on unplanned days within the 3 a week
(R-2), the fixed-meal picker adopts the grid (R-3). No weight number in Week. Twelve new words; R-1 drops two and changes two.

## Backlog batch 1 polish (owner 2026-12-02: empty the backlog first)

**D81. Sleep words name the sleep, not the night; chart averages say "gem."; dagdoel and streefgewicht are the only
goal words; the spot page's question is the Vandaag track and Vandaag gets one "Er doet iets pijn" row; AX5 breaks
get render-time soft hyphens; the fixed-meal Dagen picker takes the weigh-day grid (polish-b1.md; amends v3/system.md
§3.2, §7, §9, §10, ADR 0024 §6, ADR 0021/0022 word tables, food.md §9, D7, the glossary).** Sleep (Q1 = a): options
were "slaap" everywhere (wrong for counts and chart dates) or **four rules**: the sleep itself "slaap", the newest
reading "vandaag" (Garmin files it under the wake-up date, so it is true after a day sleep too), counts "dagen", the
coming sleep the label "Slaap". "Nacht" is kept for clock time only, and none is in the UI. 31 rows. B21: "gem." on the
expenditure and weight end labels only; a bare "doel" only next to a kcal number or on the weight chart's line; 12
rows. Proposal: draw the expenditure line through today so its label equals the ledger. B17: the greyed Opslaan was
correct code against D11, D2 and D6, so the button goes and a tap saves, a changeable answer as on Vandaag. Options
for the entry were a coach-only route (Marieke did not find it), a Dagboek link (the old hint, another tab) and **a
list row ending SpotRows** in both Vandaag orders that opens the body editor at the region picker. AX5: options were
a smaller step for some rows (shrinks what the person enlarged; the SE still breaks at AX3), patterns (data-heavy,
licence unchecked) and **a curated split table plus food heads**, applied at accessibility sizes only and never
stored. Skia breaks at U+00AD without drawing "-", so the helper measures and draws it. Two new words (P1, P2), three retired (P4's pair, `spotPage.answered`,
`target.history.target`).

## Backlog batch 3 (architect, 2026-12-03)

**D82. A due spot under the feel block is Vandaag's own spot row, without the new-spot row (notifications.md §3.1;
amends D79 §3; backlog N6).** Due = `recovery.spots` not answered today and started before today (the backend's
`followUpDue`, T3's trigger), in feel states A and B only, on a workout of today or yesterday. Options for the row were
a new "Even checken: je knie" row with its own words (a second way to say the same thing), the answer track inline
under the block (a second track to keep in step with the spot page and Vandaag) and **Vandaag's navigating row,
unchanged**, to the spot page where D81's track saves on tap. The "Er doet iets pijn" row stays on Vandaag only (D81:
one entry). App door `spot:<part>` pushes the same SpotPage over Trainingen. No new word.

## Backlog batch 5 (architect, 2026-12-03; brief `batch5.md`)

**D83. Under a call that allows training, a BEHIND lead names the far-off metric and the advice carries the caution;
the because line is one link to the first mover's page (ADR 0014 S8c, S9a; amends v3/system.md §9.2; backlog B23).**
A reported morning: the app said "Je herstel loopt achter. Je kunt gewoon trainen." under Gewone dag. Options
were a softer state word ("Je herstel is nog niet helemaal terug": still a state that argues with the call), dropping
the lead (loses why the call is not GO) and **the fact itself with its size**: "Je HRV ligt vandaag flink onder je
normaal.", with the advice as one sentence that holds the caution ("Je kunt gewoon trainen; houd het rustig als het
zwaar voelt."). EASY/REST keep "Je herstel loopt achter." (the call already says it). "Vandaag", never "vannacht"
(D81 rule 2, glossary). The tap: options were the lead as a link (it is the verdict heading with one spoken sentence,
§11; a link inside splits it) and both (two adjacent links to one page); **the because line only**, generalised to
its first mover so the line is always the same kind of thing (Herstel at that metric, Slaap, Presteren, the spot page;
ENERGY_LOW and state sentences stay text). Look: the line as now + " ›" in `ink3`, ≥ 44 pt. Web `/herstel#herstel-hrv`,
app `herstel:hrv` scroll to that card. Words: 6 sentences + `because.opens`.

**D84. Verloop's week rows carry one line per sport with km and load; the walking line is the Wandelen line;
Trainingen rows show duration and pace (ADR 0014 S16c; amends v3/system.md §7 WeekRow; backlog B10, B20).** Options for
B10 were a new km chart on Presteren (a second load view next to LoadTwoLines, which already has the acute/chronic
lines), a per-sport page (new navigation) and **the existing four week rows**, one line per sport under the counts:
"Hardlopen 3 keer · 21,4 km · belasting 312", at most three, "+{n} andere". For B20 options were a walking line on
Vandaag (one more block on the longest screen, C25), a walking-only field (a special case in the contract) and **the
same per-sport line**: a walker reads "Wandelen 3 keer · 5,2 km" four weeks under each other, which is the progress
Marieke asked for. Trainingen: the web row gains the duration the app row already has ("za 21 nov · 0:56"); both
rows gain pace "5:45 /km" for run and walk types (`running`, `treadmill_running`, `trail_running`, `walking`,
`hiking`: PlannedKind RUN + WALK) with ≥ 100 m and a pace ≤ 30:00 /km; never a speed for rides (not asked; one unit).

**D85. "Verplaats naar…" on a planned session opens a day list; the choice becomes the existing proposal card titled
"Verplaatsen?" (ADR 0021 R44; backlog B11).** Options were a direct move with undo (no confirm, but a second write
path into an accepted plan that skips the guardrails' re-check, and Week has no undo pattern), drag and drop (no
accessible equivalent, and the day cells are not drop targets) and **a USER proposal through the existing card**:
one write path (accept = R26 re-validation, MOVED), the card already shows the new item and "in plaats van {old}".
The action is a text button in the row's expanded block; the day list is a sheet (app) / dialog (web) with the
remaining days of the plan's week as rows ("vandaag", "morgen", "do 3 dec"), the item's own day absent. A refused day
shows "Dat past niet in je week. Kies een andere dag." under the list; the sheet stays open. Five words.
Design review (2026-12-03): the web draws the list as a dialog/bottom sheet, the app inline under the button (lead
decision); both have separated rows, a way out (Annuleren; the app's button toggles with ⌄/⌃) and the refused line
under the list. Capitals: list rows are labels and start with a capital ("Vandaag", "Morgen · wo 2 dec", "Do 3 dec");
the card's item line is a data line and stays lower case ("vr 4 dec 07:00 …"), and so does a day inside a sentence
("in plaats van morgen").

**D86. Kracht gets a "Vastgezet" section of at most five lifts with the estimated max and the last five sessions;
the exercise page gets the pin switch and the estimate per session (ADR 0015 K14-K16; backlog B19).** Options for
pins were device-only (pins differ between the phone and the web), a coach-profile field (unrelated form) and **a
small per-user table**. The pinned row: name · "geschat max 92 kg" · the last five best sets "18 kg × 12 · … " oldest
to newest · ›; a pinned exercise is not repeated under Oefeningen. Options for the estimate's name were "e1RM"
(jargon outside lifting), "1RM" (reads as a measured max) and **"geschat max"** with a one-line explanation on the
exercise page. The switch row "Vastzetten bovenaan Kracht" saves on tap (D2), a failure reverts with the existing
"Niet opgeslagen · Opnieuw". Six words.

## Backlog batch 6 (architect, 2026-12-04; brief `batch6.md`)

**D87. "Eerder toegevoegd" puts the picked meal's items first, the rest under a group break (ADR 0022 F29; amends D75
§4; backlog B24).** The owner read the "Maaltijd: Avondeten" picker above the list as a filter that did not work. Options
were a real filter (items of other meals disappear: an item eaten at another meal is gone until the picker changes),
a clearer picker label only (keeps the one flat list the owner already misread) and **meal first** (the owner's
choice, 2026-12-04: nothing disappears, the "+" still adds to the picked meal). The look: group A (logged at the picked meal), a 12 pt gap with the 1 pt
`hair` line, group B (the rest), each in the server's recency order. On the web the rows already have hairlines, so
the gap is what makes the break read as a group break; the app's rows have none, so the line alone carries it. No
label: the picker right above names the meal; the break is drawn, never focused or read. Changing the picker re-sorts
at once; a "+" never re-sorts (D75 §4 "the list does not move under the finger"). No word.
Design review (2026-12-04) reverses the "no label" part: a gap can say "another group" but not which, the app's rows
DO end in their own Hairline (so a second line drew a squashed empty row), and with an empty group A the list did not
change at all, which is the owner's original symptom. Group B now starts with the label "Andere maaltijden" (ADR 0022
F29.6/7 as superseded, `food.search.recentRest`); with an empty group A the label leads the list.

## Backlog batch 7 (architect, 2026-12-04; brief `batch7.md`)

**D88. "Feedback geven" is one row in its own group above Over, a plain form, and the app's ⚙ long press; the page
the person was on goes along (ADR 0032 §1, §9; backlog B26).** Options for the door were a third round button in every
tab root's header (more chrome for a rare action; ADR 0028 §7 keeps two), a floating "Feedback" tab on every page
(covers content, reads as a support chat) and **Instellingen** (settings parity: the form lives in the app), plus the
app's ⚙ long press, mirroring `+` (a long press offers what also exists at the destination). The web has no page menu,
so its door is the row, one tap from ⚙. The page is remembered in memory (web: the first path segment outside
Instellingen; app: the route key the sheet was opened over), never ids or dates. The form: an intro that says where it
goes (GitHub, the maker), one multiline field with an always-visible "{n}/2000", an optional "Screenshot toevoegen"
(library only) with the health-data warning always under it (owner decision: the UI says so next to the picker), a
footnote naming what goes along, and Versturen. Sent = the form gives way to "Bedankt, je feedback is binnen." with
"Nog iets sturen". Every error keeps the text and the screenshot. 20 words (parsed) + 4 for the admin's web-only
screenshot page.

## Backlog batch 8 (architect, 2026-12-04; brief `batch8.md`)

Three leftovers of batches 5-7, each in its smallest sound form. No word is added or changed (the designer signs the
"no words" of D89-D91 off before the clients start).

**D89. A mark stays on the line of its word (both clients; every rich text with marks, first seen in D83's because
line).** At AX5 the app drew "Vooral door ●" on one line and "HRV onder je normaal." on the next. Cause: Skia's
paragraph wrapper treats an inline placeholder as a word of its own, whatever the Unicode line-break class of its
neighbours (skia `modules/skparagraph/src/TextWrapper.cpp`, `lookAhead`: "Placeholder ends the previous word",
"Placeholder is separate word"), and the app draws each mark as an `appendInlineContent` placeholder
(`mobile/ui/.../components/V3.kt:149`, `:154-158`). So a WORD JOINER (U+2060) or a no-break space (U+00A0) beside the
placeholder cannot hold it; `GcButtons.kt:104` already puts U+00A0 before its "›" placeholder, to the same no effect.
The web breaks the same way: a browser offers a soft wrap opportunity after an atomic inline (CSS Text 3 §5.1), and
the mark is an inline-block `<i class="mk …">` (`frontend/components/v2/Marks.tsx:6`, `app/ui.css:80`) right before
`<b>HRV onder je normaal</b>` (`components/status/Glyphs.tsx:13`). Measured 2026-12-04 in headless Chrome
(`tools/screenshot.mjs --eval` over a static copy of that markup, 17 px text, the `.v3-because .mk` margins of
`status.css:54`): the mark and "H" sat on different lines at container widths 60-86 and 109-144 px; with the mark and
"HRV" inside one `white-space: nowrap` span, at no width from 60 to 400 px.
Options: (a) the mark as a text glyph joined by U+00A0 ("●" + U+00A0 + "HRV"): loses the drawn metric shapes of
`Marks.kt:35-60` (circle, a 45° square at 0.84, triangle, tall bar), the severity half disc and the check, and depends on
which font iOS falls back to; (b) the first word drawn inside the placeholder: a measured width per word, the word
leaves the text; (c) **no placeholder in the app and a no-wrap pair on the web**:
- *App* (`RichText`, `V3.kt:137-160`): a marked piece starts with a slot character, U+00A0 written as `Char(0xA0)`,
  whose advance is widened to the old placeholder's 0.9 em (`V3.kt:155`: a 0.9 em box whose last 2 dp are the gap
  before the word) with `letterSpacing` on that one character; the `letterSpacing` is the 0.9 em minus the slot's
  MEASURED advance in that piece's style (bold or not), never an assumed space width. After layout (`onTextLayout`)
  each mark is drawn into its slot from a `drawBehind`, with the drawing of `MarkGlyph` (`V3.kt:100-119`, moved into a
  `DrawScope` function both use): horizontally in the slot's first 0.9 em − 2 dp (`getBoundingBox` left), vertically
  where `PlaceholderVerticalAlign.TextCenter` put it, centred on the text of that line around its baseline
  (`getLineBaseline`), not on the bounding box's centre (the box spans the line height, which is taller than the text
  in the body styles). The Unicode rules then apply: a break is allowed after the space before the slot, never between
  the slot and the word (U+00A0 is class GL). The slot never enters `Piece.text`, `Rich.plain()` (`StatusText.kt:52`)
  or any spoken label.
- *Web* (`RichText`, `Glyphs.tsx:8-18`): a mark or severity part followed by text is rendered with the start of that
  text inside one `<span class="mk-join">` with `white-space: nowrap`: its leading spaces, if any, and its first word
  (up to the next space; the whole part when it has none). The leading-space case is real: the night-pending "Al bekend" fit
  row (`lib/status.ts:451`, `:455`, rendered through this `RichText` at `VerdictHeader.tsx:37`) writes
  `{ mark: "load" }` and `{ sev }` each followed by a string that starts with a space; joining only up to the first space would join nothing there and leave the
  mark free to end a line. A bold part stays bold in both halves (`<b>HRV</b>` in the span, `<b> onder je normaal</b>`
  after it). The break before the mark stays allowed.
It looks as today: in the app the B23 snapshot at default size shows every mark where it was (at most 1 px off; the
designer compares before and after), on the web the marks keep their `.mk` / `.sev` sizes and margins. Spoken, unchanged: the because link says its label, "Vooral door HRV onder je normaal. Opent
Herstel." (`becauseSpoken`, app `StatusText.kt:376-387`, web `VerdictHeader.tsx:203`); the marks stay silent (app: drawn,
no semantics node; web: `aria-hidden`); a plain rich text reads its words, where the slot's U+00A0 is as silent as the
placeholder's alternate " " was. VoiceOver is the only screen reader (the app is iPhone/iPad; a future Android target
would read the same strings). Out of this entry: the "›" of `GcButton` (`GcButtons.kt:104`) and the "↗" of
`GarminPages.kt:163` use the same placeholder and can break the same way; recorded as an open item, not changed here.

**D90. On a check-in morning the caution stays with its lead (ADR 0024 §4.6; ADR 0014 S8c.3; app only).** On a phone
the fold drops the deck sentence first (R12, `TodayScreen.kt:405`, `:489`), so under a BEHIND lead and a NORMAL or GO call
"Je HRV ligt vandaag flink onder je normaal." stood alone as the headline and "Je kunt gewoon trainen; houd het rustig
als het zwaar voelt." sat under "Even checken". Options: drop both sentences together (the verdict loses its headline),
shorten the caution (a word change for a layout problem), and **keep the deck in the headline when it is the S8c.3
caution**; the fold's other steps (the readout charts and gaps, then compact) make the room, as on every other
morning after the deck. The web already keeps both in one `h1` (`VerdictHeader.tsx:195-198`). No word.
**Withdrawn (owner, 2026-12-05):** built and measured, the kept deck pushed the check-in's Primary below the tab bar
(SE 105 pt, iPhone 17 with the note 254 pt); the owner chose to keep R12 as it is (ADR 0024 §4.6). No app change.

**D91. Narrow web: the Zoeken methods wrap 2 + 2, the search hint ends in "…", the Trainingen row takes two lines
(web; the app's search hint too).** At 320 CSS px (200 %) the four-method control (`AddPanel.tsx:217-222`, `:257-270`;
columns `minmax(min-content, 1fr)`, labels padded `var(--sp-2)`, `food.css:137-140`) can be wider than its track, so "Snel" is
cut; the placeholder "Zoek een product of typ een barcode" (`SearchPane.tsx:307`, at `--fs-foot` beside a 4.5rem
button reserve, `food.css:202-204`) is cut mid-word; and at a 200 px viewport the Trainingen head row needs
4.5rem + 3.5rem + 2 × `--sp-3` = 152 px of the 128 px inside a 160 px list (`workout-list.css:10-11`, `:15`; gutter
20 px, `globals.css:50`), 24 px over: 4 px past the viewport (the recorded overflow), and the rows' bpm column is cut
inside the panel, unseen because the `ul` clips it (`workout-list.css:9`).
- *Methods:* below the width at which four labels fit in one row, the four-method control shows two equal columns,
  2 + 2 in the one track: the app's own rule (`GcChoices.kt:175-177`, "4 → 2 + 2"), never a label cut or broken. Three
  methods (no Gepland) keep one row. Options were a smaller label step (the 200 % reader asked for larger text) and
  tighter padding (`--sp-1`: by a character-width estimate, not a measurement, the four labels then still need about
the whole 280 px track; not robust).
- *Search hint:* one line ending in "…" when it does not fit (both clients; the app clipped it too at AX5,
  `GcFields.kt:312`: one line, no overflow rule). On the web, `text-overflow` set on the `input` is what the browsers
  apply to its placeholder; if the 320 px shot still shows a hard cut, `.fa-searchbox input::placeholder` gets the same
  rule (the outcome is the "…", not the selector). The full sentence stays the field's accessible name (web `aria-label`,
  `SearchPane.tsx:306`; app `contentDescription`, `GcFields.kt:307`). A shorter hint would change the ADR 0022 §10 row
  `food.search.placeholder` (`0022:295`) and both parity tests: an open question for the owner, not done here.
  **Settled (owner, 2026-12-24, #121):** at the accessibility text sizes the app draws "Naam of barcode" / "Name or barcode"
  (`food.search.placeholder.short`); the full sentence, drawn whole, made the field 373 pt high at AX5 and 73 pt at the
  first letter. With the short hint it is 148 pt (Dutch) and 216 pt (English) at 393 wide, 178 pt (Dutch) at 320, so a
  smaller jump stays; hiding the "Zoek" button while the field is empty would take it further, not done. The full sentence stays the spoken name, and the hint at every other size; the web keeps the "…".
- *Trainingen:* below a 17.5rem list (the list at a 320 px viewport keeps three columns), the name line spans the row
  and the distance and bpm sit on a second line in `4rem 2.5rem` columns with `--sp-2` gaps (120 of 128 px at 200 px);
  the head row follows the same template, so its labels stay above their numbers. "Gem. bpm" / "Avg bpm" (13 px, 600)
  is wider than the 2.5rem column: it wraps at its space into two right-aligned lines ("Gem." over "bpm"), never
  clipped or ellipsed and never wider than its column; the 200 px shot shows it.
The app's method control is not affected: it measures each label's longest word and wraps into balanced rows, at AX
sizes inside one track (`GcChoices.kt:150-180`). No word.
- *Review rulings (lead, 2026-12-05; code review + design review of 946cc12c).* (a) Methods: the one-row width is
  measured with "Beschrijven" checked (the widest label weight), and the comment says so. Below the width at which
  "Beschrijven" (checked) fits in half the track, the control takes one column (4 × 1): at 200 px the 2 + 2 cell is
  ~76 px and "Beschrijven" runs ~10 px past its knob. (b) Trainingen: the two-line row starts below a 20rem list
  instead of 17.5rem, so a 320 px viewport (list 280 px) gets it too: with three columns the name cell there is 96 px
  and "Stub ba…" loses its sport (design review `workouts-320-light.png`). The builder measures both breakpoints, puts
  the numbers in the CSS comment, and the design review re-shoots 200/320/360 only.

## Onboarding, functions and the no-Garmin v1 (ADR 0033; designer sign-off 2026-12-05)

Input: ADR 0033 §1-§5, §10, §12, §13 (words), the three F30 rows of ADR 0022 §10; `../onboarding/proposal.md` §2-§9, §13,
§14 and the owner's answers §12.1; `../onboarding/plan.md` (design-review points of O3-O5). Binding earlier decisions:
D5 (collapse on the next visit), D6 (one ink button), D12 (destructive), D16/D17 (motion), D21 (sheet bars), D40 (Gepland
row), D41 (the client never speaks for the model), D42 (consent as label/value rows), D50 (no stepper, no hero), D72 (one
selection grammar), D73 (fields), D78 (goal order), D79 (toggle rows). No new colour or token (`tokens.py` needs no rerun);
every pair used is in system §2.3. Words are ADR 0033's verbatim; the open word findings W1-W11 and the clarifications
C1-C4 are at the end of this section, for the architect's ruling. Synthetic data only in every example below.

**D92. Without a Garmin: Vandaag asks first, every manual entry sits on the page it feeds, and nothing that needs a
Garmin is drawn empty (ADR 0033 §5.1-§5.5, §13; client batch O3).** One rule for every screen here: what cannot be filled
is **absent**, never greyed, never a dash in a score's place, never a stair, mark or metric hue without Garmin data;
"zelf ingevoerd" is a word, never a badge or a colour. Applies to mode NONE; PENDING differs only where named.
- *Where the check-in sits* (Vandaag, NONE and PENDING). Options: (a) keep today's phone order (verdict · plan ·
  readouts · check-in): one layout for all modes, but the headline asks a question whose answer sits below the fold on an
  SE; (b) lift only the energy track into the verdict block: the check-in splits in two places (spots elsewhere);
  (c) **the whole check-in slot directly under the verdict, fixed for the mode** (the headline asks, the track right
  under it answers; the spot questions stay with it). The order is fixed per mode, never per state (D17: nothing moves
  when the person answers). Phone, day order: top line · coach note (when on) · verdict · check-in slot · Gepland (D40) ·
  Eten │ Gewicht readouts · open spots + "Er doet iets pijn" · door list. Goal order (D78): the readouts move above the
  verdict as today; the check-in stays glued under the verdict. Wide (≥ 900, container width): hero 7 : 4 (verdict │
  Gepland and readouts), row 3 = check-in in columns 1-2 │ spots and doors in column 3, as today. Web `TodayView.tsx:206-273`
  (the `CheckInPanel` of `:243` moves to directly after `VerdictHeader`, `:228`); app `TodayScreen.kt:476-495` (the
  `slot` of `:408` goes right after `verdict()`, `:483`, in both orders).
- *Top line* (`TopLine`, web `SyncControl.tsx:71`, app `TodayScreen.kt:516`): NONE reads "{date} · Zonder Garmin" with no
  "Bijgewerkt ↻" button and no pull-to-refresh cairn (there is nothing to fetch; Vandaag re-reads on appear and after a
  check-in save, D40). PENDING keeps today's top line and today's banner (web `TodayView.tsx:209-218`; app
  `BlockedKeyCard`, `TodayParts.kt:153`): the banner asks for the key; NONE has no banner (C1).
- *Verdict under `call.basis = CHECKIN`* (the same `VerdictHeader`, web `VerdictHeader.tsx:163`, app `TodayScreen.kt:527`):
  never Gereedheid (`:184-193`), never "Nu ophalen" (`FetchNow`, `:212`), never "Wat we al kennen" (`LearningRows`,
  `:214`), never the night note (`:213`). The stair shows the level word with its step, or the outline stair with "Advies
  volgt" when the call is INSUFFICIENT_DATA (never "We leren je kennen": there is nothing to learn from). Headlines per
  ADR §5.2's table: `nog.ask.*` / `nog.good.*` or the existing level sentences (web `lib/status.ts:187`, `:246`; the server
  serves only FEEL, BODY or NONE leads under CHECKIN, so no recovery, sleep or "horloge" sentence can appear). `nog.honest`
  is a foot line under the because line: `sub` 15/21, ink2, no rule, no link, never boxed; it is the last sentence of the
  verdict's spoken label (web `#v3-spoken`, app the verdict's merged node).
- *The check-in under `nog.ask`*: the headline just asked "Hoe voel je je vandaag?" and said the answer decides, so for
  that visit the panel draws neither its count line ("1 vraag · telt mee in je advies") nor the visible "Hoe voel je je?"
  above the energy track; the radiogroup keeps "Hoe voel je je?" as its accessible name. After the tap the panel shows its
  existing saved line in the same reserved height; the next visit is D5. Without this the first screen says the same
  question twice and "telt mee in je advies" twice within 120 pt (anti-pattern "the same templated phrase").
- *Gone in NONE*: the disclosure "Training, herstel en slaap" with everything in it (web `TodayView.tsx:268-272`; app
  `TodayScreen.kt:464-471`, `:497-505`): its answers, Bij jou gezien and Alle cijfers all need Garmin, and an empty
  disclosure is D50's "no disclosure without content". The Kracht line only with open advice, as today (`TodayView.tsx:112`).
- *Gewicht, `canEnter: true`* (web `WeightView.tsx:59`, app `WeightPage.kt:55`). Options: (a) a sheet from "+" (the "+" is
  Eten's, and hidden with Eten off); (b) a row "Gewicht invoeren ›" to a form page (two taps for a daily action); (c) **an
  inline form at the top of Gewicht**. Under the readout (or under `nog.weight.none`): title `nog.weight.add` (`title`
  17/23 680), one row of two D73 fields, `nog.weight.kg` (decimal keyboard, one decimal, `inputmode="decimal"`, empty, never
  prefilled) and `nog.weight.date` (app: the compact native `IosDatePicker`, `IosDatePicker.kt:58`; web `<input type="date">`;
  default today, min today − 31, max today), then `nog.weight.save` as the page's one Primary capsule (web `.wk-primary`, app
  `GcButton` Primary, `GcButtons.kt:127`). Saved: `ResultLine` "Opgeslagen." under the form (`GcText.kt:65`; web a polite
  `role="status"` line), the readout and mini update (150 ms crossfade, D17), the kg field clears, the date returns to
  today. Errors as words under their field (`nog.weight.error.kg`, `nog.error.date`); 409 re-reads and the form gives way to
  `nog.weight.fromGarmin`. `weight.source` (web `WeightView.tsx:156-160`) is not drawn while `canEnter` (it says the weight
  comes from Garmin Connect); after connecting, `nog.weight.fromGarmin` takes its place when manual points exist (one line,
  not two that say the same). The readout line ends "· zelf ingevoerd" when the latest reading is manual. The mini draws
  every weigh-in the same way (both are weigh-ins).
- *The own entries on Gewicht*: under the form, a ruled list headed `nog.workout.manual` "Zelf ingevoerd" (the same word as
  Trainingen) of the 90-day window's points with `source: MANUAL`, newest first: "di 1 dec · 81,4 kg" (date from `Intl`,
  kg tabular) and a Plain `nog.weight.delete` at the row end (ink 600, ≥ 44). Seven rows, then "Toon alle {n}" (W11) opens
  the rest in place. Deleting confirms (D12): app native action sheet, destructive verb + Annuleren, no title; web an inline
  confirm row in that row, Annuleren first, then the outline verb. Result `nog.weight.deleted` under the list. The list also
  shows after connecting a Garmin (`canEnter: false`), without the form.
- *Trainingen, mode ≠ CONNECTED* (web `WorkoutList.tsx:197-237`, app `WorkoutsScreen.kt:160-252`): segments · deck · the
  group `nog.workout.manual` (`GcSectionHeader`, `GcLists.kt:190`; web an `h2` in the list's head style) · a Secondary
  capsule `nog.workout.add` (full width on a phone, its own width from 700) · the rows, or `nog.workout.empty` left-aligned
  (never centred). The Garmin part draws nothing while nothing was ever synced (no second empty line); the type chips
  appear only with Garmin types. NONE: the Kracht door (`WorkoutList.tsx:205-211`, app `StrengthDoor`, `:254`) only when
  the strength overview has advice or exercises (manual sessions never feed Kracht, ADR §5.5). CONNECTED: the group sits
  under the Garmin list, only when manual workouts exist, without the add button; each row has no chevron and a Plain
  `nog.workout.delete` at its end (the Gewicht list's grammar; editing is closed, deleting is not).
- *A manual row*: no metric mark (the ▮ claims measured load), name line = the title or the kind word (`kind.*`), meta line
  "za 5 dec · 0:35 · Gewoon" (date · minutes in the D84 h:mm form · intensity word), the distance in the distance column
  when given, no pace (the minutes are typed, not measured) and no bpm column: the group's own head row is "Training ·
  Afstand" (the existing head words). Spoken: "{name}, {date}, {minutes}, {intensity}[, {km}], Zelf ingevoerd" (the word
  `nog.workout.manual`). Twenty rows, then each client's existing "Toon 20 oudere".
- *The workout sheet* (one sheet for Trainingen, a manual row and Week's Gedaan). Options: an inline form at the top of
  Trainingen (Week's Gedaan cannot reach it) or **one sheet**. App: a `.large` sheet with Annuleren top-leading · title ·
  Opslaan top-trailing (D21; the Compose chrome draws `FormBar`, `CoachSettings.kt:118`). Web: the `MoveDialog` shell
  (`MoveDialog.tsx:20`: modal, Esc and scrim close, focus trapped and returned to the opener), a full-height bottom sheet
  below 700 px, a 38rem dialog from 700; Annuleren (Plain) left, Opslaan (Primary, the dialog's one ink) right, at the foot.
  Fields, top to bottom: `nog.workout.kind` as a D72 answer track of the nine kinds (app `GcSegmented` Answer,
  `GcChoices.kt:125`, balanced 3 + 3 + 3; web `Track`, `Track.tsx:16`; one option per row at AX sizes and at 320) ·
  `nog.workout.date` (as Gewicht's) · `nog.workout.minutes` (D73 number field, numeric keyboard) · `nog.workout.feel` as an
  answer track Rustig │ Gewoon │ Zwaar (`intensity.*`) · `nog.workout.distance`, only for RUN, CYCLING, WALK and SWIM,
  appearing under Minuten at the moment such a kind is chosen (the one layout move, at a choice, never while typing; a
  kind without distance hides and clears it) · `nog.workout.title`, max 60 with the counter from 50 (`fieldCounter`,
  `GcFields.kt:204`). Kind comes first because it is the first thing a person says ("I ran"). A new entry starts with no
  kind and no intensity chosen and empty minutes (no pre-picked answers); the date is today.
- *From a plan item* (Week's status track: web `Day.tsx:76-86`, app `PlanParts.kt:297`; mode ≠ CONNECTED): a tap on
  "Gedaan" does not move the knob; it opens the sheet prefilled with the item's date, kind, minutes, intensity and title.
  Under the fields a Plain `nog.workout.justDone` (left, ink 600) does the existing PATCH and closes. Opslaan posts with
  `planItem`; the knob then moves to Gedaan and the row shows `ResultLine` `nog.workout.planDone`. Annuleren leaves the
  track as it was. Vandaag has no Gedaan control (its Gepland row opens Week, D40), so nothing changes there.
- *Edit and delete*: a manual row (mode ≠ CONNECTED) opens the sheet titled `nog.workout.edit` with the stored values and,
  set apart at its end (D12: hairline + ≥ 24 pt), `nog.workout.delete` (`SetApartAction`, `GcButtons.kt:237`; web ink 600
  text) → app native action sheet titled `nog.workout.deleteConfirm` (destructive verb + Annuleren); web an inline confirm
  row with that sentence, Annuleren first, outline verb. Errors: the word under its field (D73 invalid look), focus to the
  first invalid field, every value kept; a missing kind or intensity uses W10; 409 closes the sheet and re-reads (data
  stays, the button goes); 404 says `nog.workout.error.MANUAL_WORKOUT_NOT_FOUND` as a result line over the list. After
  Opslaan from Trainingen the sheet closes and focus goes to the new row at the top of the group (its spoken label is the
  confirmation; no toast).
- *Verloop, NONE*: `nog.verloop` in the lede's place (`sub` 15/21 ink2, as the Trainingen deck); "Jij nu, en 4 weken
  geleden", its band tracks and the Per dag list are not drawn (they cannot be filled); Per week stays, with manual
  sessions counted ("Hardlopen 3 keer · 21,4 km", the "belasting" part left out when there is no load; D84).
- *Eten: the starting target.* Target page (web `TargetView.tsx:159`, app `FoodTarget.kt:191`): `targetNeeds: BODY` →
  `nog.target.none` in `target.noneBody`'s place, then one navigating row `nog.body.door` › (`GcListItem`, `GcLists.kt:111`;
  web the page's door row); `WEIGHT` → `nog.body.needsWeight` and the same door (the form holds the weight field, so Eten
  works with Gewicht off). Source BODY → D61's ledger with the F30 words, and at its end the door `fn.bodyData` › to edit.
  The Eten day page's dagdoel row (web `FoodView.tsx:465`, app `FoodDay.kt:226`) keeps its words and opens the target page.
- *The body form "Je startdoel"* (a pushed page; web a route under `/food`, so it is hidden with Eten off, §3.3): lede
  `nog.body.lede` (`body` 17/24 ink) · `nog.body.height` (integer field, numeric keyboard) · `nog.body.birthYear` (a
  four-digit number field, never a date picker: a year only, ADR §7) · `nog.body.sex` as an answer track Man │ Vrouw │
  Zeg ik liever niet, nothing chosen, `nog.body.sexHelp` under it (`foot` 13/18 ink2); left unanswered it saves UNSAID,
  which is what the help line promises (C4) · `nog.body.activity` as an answer track of three, one option per row whenever
  the labels do not fit (always at 320 and AX sizes), nothing chosen · `nog.weight.kg`, **only** when mode ≠ CONNECTED and
  there is no weigh-in in the last 30 days (from `GET /api/weight`, which answers with Gewicht off too), empty and never
  prefilled (an old weight saved today would be a fake weigh-in); it writes `PUT /api/weight/manual/{today}` before the
  body PUT · `nog.body.private` (`foot` ink2) above the commit. Commit: app bar Opslaan (D21); web Annuleren │ Opslaan
  at the foot (the page's one ink). An existing row ends, set apart, with `nog.body.remove` (confirm as above; result
  `nog.body.removed` on the target page). Errors under their fields; under 18 under Geboortejaar; a missing activity W10.
- *Accessibility and parity.* AX5: every two-field row stacks, every track goes one option per row, list rows wrap,
  nothing truncates; the switch rule of `GcToggleRow` is unchanged. Web 320 px: one column, no horizontal scroll (tool exit
  0), the dialog full-height. Reduce Motion: the only motion is the native sheet presentation and D17's 150 ms crossfade of
  changed numbers (cut). Spoken: the verdict as one sentence ending in `nog.honest`; fields named by their visible label;
  tracks are radio groups; result lines polite, field errors announced with the field. Light, dark and IC share the roles.

**D93. Instellingen › Functies is one page of switch rows that each name their price, a coach row that leads to consent,
and the one way back for everything a switch hides (ADR 0033 §3.3-§3.5; client batch O4).** Options for the home of the
switches: (a) Instellingen › Coach (the switches are not coach data: ADR "Rejected"); (b) switches on the root itself (the
root is rows to pages, D79); (c) **one row in its own group directly after Account, opening a page**: D79's Meldingen
grammar, group word = row word.
- *Root row*: group header `settings.functions`, one `GcListItem` (`GcLists.kt:111`) / web `Row`
  (`SettingsGroups.tsx:38`, as `NotifyGroup`, `:73`) "Functies · 3 van 4 aan ›" (`settings.functions.value`, `{n}` =
  `onCount`). App after `AccountGroup` (`SettingsScreen.kt:161`); web after `AccountCard` (`app/settings/page.tsx:21`).
  Page: app `settings-functions` pushed in the sheet's stack; web `/settings/functies` in the 38rem column, flat between
  hairlines (D50).
- *The page*: `fn.settings.lede` (`sub` 15/21 ink2) · one ruled panel (app inset card, web flat rows) with the three switch
  rows Weekplan, Eten, Gewicht, then the row "De coach · Aan/Uit ›" (`coach.name`, `fn.coach.on/off`; pushes the existing
  coach page: app `open("coach", "")`, web `/settings/coach`); the › column tells it apart from the switches (system §4) ·
  the Garmin block (below) · `fn.settings.notify` (`foot` 13/18 ink2) last. No ink button (D6: Settings has none).
- *Switch row anatomy* (shared by this page and flow step 2): name (`body` 17, 600) · the consequence line (`sub` 15/21):
  `fn.<fn>.on` (or `.on.noGarmin` for mode ≠ CONNECTED) in **ink2** when on, `fn.<fn>.off` in **ink** when off · the reason
  line `fn.why.*` (`sub` 15/21, ink3: 5.97 / 5.07 on `surface`), absent when `why` is null · the switch at the end. An off
  row is never dimmer than an on row: it states its price in the strongest text colour (anti-pattern "dimmed with
  opacity"; proposal §3 "no greyed rows"). The consequence line sits in a height reserved for the longer of its two texts
  (measured), so toggling crossfades it in 150 ms and nothing below moves (cut under Reduce Motion). Components: app
  `GcToggleRow` (`GcChoices.kt:279`) gains an optional `reason` third line and a supporting colour that follows `checked`;
  web `Toggle` (`components/notify/Toggle.tsx:9`) gains `reason` with a second `aria-describedby` id. The switch stays the
  existing 48 × 28 (`.nf-switch`, `notify.css:21-26`; Material `Switch`; outline `edge` 3.94 / 4.83 on `surface`, ink when on:
  D72 leaves toggles out of the segmented rule) and drops under the text at AX sizes / 200 % (existing rule). Spoken:
  "{name}, {aan|uit}. {consequence}. {reason}" with role switch.
- *Saving*: a tap saves (`PUT /api/functions/{name}`), selection haptic; `ResultLine` (`GcText.kt:65`, no rule) under that
  row with `fn.done.<fn>.<on|off>`, polite; one result line on the page at a time (the newest replaces the last). Failure:
  the switch returns, `fn.saveFailed` + `fn.retry` (the ResultLine action) under the row, error haptic, focus stays on the
  switch. The shell re-reads after every write, so a tab goes or comes while the page is open.
- *The startdoel door*: `fn.bodyData` › directly under the Eten row, only while Eten is on and (mode ≠ CONNECTED or a
  body row exists) (C2).
- *The Garmin block* (its own group under the panel; CONNECTED: none). NONE: `fn.noGarmin` (`sub` ink2) and the row
  `fn.connectGarmin` › to Koppelingen › Garmin (app `open("garmin", "")`; web the Koppelingen page's Garmin section).
  PENDING: `fn.why.NO_KEY`, the same row, and the Plain button `fn.noGarminAnswer` (ink 600, left), which writes
  `answer: NO`; the block then becomes the NONE block and `fn.noGarmin` is announced politely; 409 shows
  `fn.error.GARMIN_CONNECTED` as its result line. No confirmation: connecting a Garmin later undoes it.
- *Loading and failure*: static `band` rows at their final heights (web `SettingsSkeleton.tsx`, app `SkeletonPanels`,
  `Panels.kt:27`), no shimmer; a failed read: `settings.loadError` + Opnieuw (N17's root pattern).
- *Tabs and chrome*: the visible set in the fixed order Vandaag · Coach · [Eten] · [Week] · Verloop (app `Tab`, `App.kt:67`;
  web `TABS`, `AppShell.tsx:18-24`); the web phone bar divides its width by the visible count; the sidebar simply lists
  fewer items; ⌘1-n follow. No placeholder, no greyed tab, no gap. The `+` goes with Eten (web header, app toolbar and its
  long press). When the function of the current tab goes (turned off in the settings sheet), the app selects Vandaag as the
  sheet closes. Before the first `GET /api/functions` the last known set is drawn (§3.3), never a flash.
- *Vandaag with parts off* (§3.3): the Gepland row, the draft door, the Eten and Gewicht readouts are absent (no row, no
  gap). One readout left takes the readout row's full width (never a half-empty pair: anti-pattern "one container around
  columns of unequal height").
- *Hidden routes* (web `/food…`, `/week…`, `/gewicht`): `PageHeader` with the function's name (`fn.week` / `fn.food` /
  `fn.weight`) and back to Vandaag, then one left-aligned paragraph `fn.hidden.<fn>` (`body` 17 ink) at the top of the
  column and the link `fn.hidden.link` › (600, ≥ 44) to `/settings/functies`. No sidebar item is current. Never centred.
  The app opens Vandaag for such a deep link, without a page.
- *Meldingen*: rows listed in `hidden` are not drawn (no gap, no greyed row); `fn.settings.notify` closes the Soorten group
  on both clients.
- *The consent card with "Staat uit"* (web `OptIn.tsx:36-45`, app `OptInPage`, `CoachSettings.kt:141-153`): three label/value
  rows in the D42 form, in this order: `optin.sendsLabel` (the parts of `coachSends` joined with ", " and `list.and`) ·
  `optin.offLabel` with `optin.offList` (only when `coachOff` is non-empty; W4) · `optin.neverLabel`. "Staat uit" sits between
  what goes and what never goes because it is the state between them: not now, while off. `optin.offNoPlan` replaces
  `optin.off` with Weekplan off. At AX sizes each label stands over its value. The same card in the chat's off state,
  Instellingen › Coach and flow step 3; "Zet aan" stays its one ink capsule (D42).

**D94. The flow is a short form in the app's own voice: Welkom, three captioned steps, the real chrome as the preview, and
it ends on the first real screen (ADR 0033 §2, §4; proposal §2, §4-§7; client batch O5).** Options for progress: dots or a
bar (D50: the generated look), the coach proposal's cairn (a mascot by the back door), **a text caption in the heading**.
For the preview: a picture of a phone (the stock onboarding illustration), open-row crops (*fitness*: a second rendering
of every component), **the chrome drawn where it will be, plus the live Vandaag on wide**. For the container: a sheet (a
swipe-down is an exit ADR §2.2 does not allow), **a full-screen cover in the app and a route without live navigation on
the web**.
- *Container.* App: a SwiftUI full-screen cover over the shell hosting a `NavigationStack` of Compose steps; Welkom is
  its root (no back), every later step has the native back button and edge swipe; no close button. Web: `/welkom`, the
  step in the URL so browser back works (the server's `step` wins on load). The web's real nav is not live during the
  flow: phone web shows no bar except step 2's preview; from 700 px the sidebar is drawn as the preview (below) on every
  step, `inert` and `aria-hidden`, without Instellingen. Column: 38rem (web) / 580 pt (app `Page`, `Common.kt:124`), at the
  reading position after the gutter, at every width (Instellingen's rule: one decision per screen needs no width; from
  1920 px the root size grows as everywhere).
- *Every step*: "Terug" (web only, Plain, ≥ 44, above the caption) · caption `step.caption` (`sub` 15/21, 560, ink2, tabular)
  · `h1` in the `lede` role (28/32 phone, 36/40 wide, 760 wdth 86). The heading's spoken label is `step.spoken`; the
  caption is hidden from assistive tech. Focus moves to the heading on every step (web `tabindex="-1"` + `focus()`; app the
  heading node first). The step's Primary (the one ink) and its quiet button (Plain, ink 600) sit at the **end of the
  content**, never pinned: the same place on every step, never covering text at AX5, and free of step 2's preview bar.
  Step change: app native push; web 150 ms crossfade (cut under Reduce Motion). No haptic on a step change.
- *Welkom*: `welcome.title` (h1, no caption) · `welcome.lede` (`body` 17/24 ink) · the three `welcome.step.*` as a plain
  ruled list (no numerals, no icons, no checkmarks: the caption numbers the steps later) · `welcome.time` (`foot` ink2) ·
  Primary `welcome.start`, Plain `welcome.later` (→ finish LATER → Vandaag; Aan de slag keeps the rest). Top-aligned,
  never centred, no illustration, no wordmark beyond the shell's.
- *Step 1*: `garmin.title`, `garmin.ask.lede`, a two-option answer track `garmin.yes` │ `garmin.no` (D72 Answer, 48, nothing
  chosen; a tap saves the answer). The part under the track swaps in place (150 ms crossfade, cut): **Ja** → `garmin.lede`,
  the four facts as label/value rows (label 560 ink2 / value ink, the D42 form; AX sizes stack label over value), the
  existing key form of Koppelingen › Garmin (app `GarminKeyPage` fields, `GarminPages.kt:128`; web the field of
  `GarminConnectionCard.tsx:39`), the `garmin.how` disclosure with the existing hint, Primary `garmin.connect`, Plain
  `garmin.later`. **Nee** → an `h2` `nogarmin.title`, `nogarmin.works.label`/`.works` and `nogarmin.not.label`/`.not` as two
  label/value rows, `nogarmin.later` (`sub` ink2), Primary `nogarmin.next`. Key accepted: success haptic, the track and the
  key part give way to `ResultLine` `garmin.ok` and Primary `garmin.next`; the client starts `POST /api/sync` without a
  tap. Refused: the existing key words under the field, focus to the field, error haptic.
- *Step 2*: the week strip (CONNECTED; PENDING its `strip.noKey` state, whose `strip.connect` returns to step 1's key form)
  · caption and `fn.title` · `fn.lede` for CONNECTED, `fn.lede.noGarmin` for PENDING and NONE (nothing is fetched there, so
  "we halen alles wel op" would be untrue) · `fn.always` (`sub` ink2) · the D93 panel of three switch rows (no coach row,
  no Garmin block, no door) · when Eten or Gewicht is on: `fn.dir.title` with the answer track
  `profile.direction.short.LOSE/HOLD/GAIN` (nothing chosen, saved on tap with the Settings write and default pace) and
  `fn.dir.later` (`foot` ink3) under it; turning both off removes the track (the answer stays saved) · Primary `fn.next`.
- *The preview, phone* (app, and web below 700 px): the tab bar drawn by the step at the real bar's position and size, with
  the real icons and labels of the visible set, as an **opaque** capsule (D19's P1b look: `surface`, 0.5 pt `hair`; never an
  imitation of Liquid Glass, D19), `inert` and hidden from assistive tech; directly above it the caption `fn.tabs` (`caption`
  12/14 560 ink3) and the line `fn.today` (parts joined " · ", `sub` ink2). A tab that comes grows from zero width while its
  label fades in (220 ms `cubic-bezier(.2,.7,.2,1)` + 160 ms label), one that goes shrinks the same way; Reduce Motion:
  instant. The change is spoken by the row's `fn.done.*` result line (polite), never by the preview. At AX sizes the bar is
  replaced by the visible sentence `fn.tabs.spoken` in the content (not pinned). iPad below 900 pt: the preview sits where
  iPadOS draws the shell's tab bar (top), with the same rules.
- *The preview, wide* (web content box ≥ 900 px, iPad cover ≥ 900 pt; container width, not viewport): the sidebar in its
  real place and size (220, D20/D22 look; web the real `AppShell` nav made `inert`; iPad drawn in the cover, opaque, hidden
  from VoiceOver), the step column, and on step 2 only a third area `fn.preview`: the person's real Vandaag at real size,
  rendered by Vandaag's own components in a container, so its layout follows its own width (at 3440 the wide hero rather
  than more margin). It shows the person's real state (first sync: `today.first`; NONE and PENDING: `nog.ask`), never a
  verdict, a score, a stair step or a metric number that does not exist. Its switchable blocks appear and go with the
  switches; a block with real data shows it; Eten and Gewicht without data show their real empty words; only the Gepland
  row, which has no honest empty state, shows an example ("Wandelen · Rustig") with `fn.example` as its caption (`caption`
  ink3). No coach sentence is ever drawn (D41). Hidden from assistive tech. `fn.today` is not drawn when this area shows.
- *Step 3*: caption `step.caption` with `coach.name`, h1 `optin.title`. A model available: D93's consent card inline (the
  page is the card: no sheet), Primary "Zet aan", Plain `coach.without`. After "Zet aan": success haptic, `ResultLine`
  `coach.onDone`, the Primary becomes `coach.meet` (finish DONE → the Coach tab, where the model writes its R37 opening;
  D41's empty state until it does) with Plain `coach.toToday` beside it. No model: `coach.noModel` (`body` ink), Primary
  `coach.connect` (app pushes the existing model page, D52; web opens the existing model form inline in its place, whose
  Opslaan is then the one ink), Plain `coach.later` (finish DONE → Vandaag, coach off). Every exit of step 3 finishes DONE.
- *The week strip* (steps 2-3 at the top of the column; Vandaag under the top line, CONNECTED and not complete): ticks =
  ceil(`daysPlanned` / 7) (26 at 180; never a hard-coded count), equal width with 2 pt gaps, 12 pt high, 1 pt radius; filled
  from the right (newest first) in `ink2` (9.07 / 9.98 on `bg`), the rest `band-bg` (decorative, D14); count filled =
  round(`daysIn` / `daysPlanned` × ticks). Under it the line (`sub` 15/21, 600, ink, tabular) and the sub line (`sub`, ink2),
  states and words per ADR §4 / §12.3. Flat on `bg`, no box, no percentage, no spinner, nothing loops; a tick fills in 150 ms
  as its chunk lands (instant under Reduce Motion). One element for assistive tech, label = line + sub line, ticks hidden;
  announced politely only at `strip.sub.known` and `strip.done`. `strip.failed`: the existing sync or key words + Plain
  `strip.retry` (never a second ink; step 2's Primary is Verder). On Vandaag "Alles binnen" shows only in the session that
  saw it complete; the strip then leaves on the next open.
- *Vandaag during the first sync* (ADR §4): the answer area keeps its final size (static `band` blocks, no shimmer); headline
  `today.first` / `today.firstDeck` with the outline stair and "Advies volgt"; "Wat we al kennen" counts up as today; the
  check-in works. With the coach on, the note slot holds `today.coachReading` as a plain `sub` ink2 line in the note's
  position, **not** a `CoachNoteCard` (no "Van je coach" eyebrow: it is the app speaking about the coach, D41).
- *Resume and endings*: each client reads `GET /api/onboarding` at start and on foreground / focus; `show: true` opens the
  step (step 1 at its derived sub-state), `show: false` closes an open flow onto Vandaag (app: the cover dismisses with the
  standard animation). No "klaar" page, no confetti, no summary.
- *Accessibility*: VoiceOver order caption-heading → lede → controls → Primary → quiet button; switches, tracks and result
  lines as D93; the preview bar, sidebar and live Vandaag never in the accessibility tree; AX5 nothing truncates, fact rows
  stack, the preview becomes the sentence; web 320 px one column, no horizontal scroll; keyboard: Tab order as the visual
  order, Space toggles and selects, Enter on the Primary, the 2 px ink focus ring with 2 px offset. Haptics (app) per
  proposal §6: selection per switch and track tap, success at key accepted and "Zet aan", error on a failed save or key.
  Contrast: only system §2.3 pairs (ink ≥ 15.5, ink2 ≥ 7.2, ink3 ≥ 5.07, `edge` on `surface` 3.94 / 4.83); no metric hue in
  the flow except inside the live Vandaag where the person's own data has one.

**Words: sign-off of ADR 0033 §12, §13 and the ADR 0022 §10 F30 rows (2026-12-05).** Checked against the glossary, the
anti-patterns and the screens above. Signed off: every row except those below. Findings for the architect (the ADR is
not edited by the designer; the words freeze before O3 once ruled):

| # | Key | Current | Proposed (NL / EN) | Why |
|---|---|---|---|---|
| W1 | `fn.weight.off` | Uit: geen gewicht op Vandaag en geen weegmoment. | Uit: geen gewicht op Vandaag en geen melding om te wegen. / unchanged | The glossary's "weegmoment" is a weigh-in, and two lines up on the same row `fn.why.WEIGH_INS` counts "weegmomenten" in that sense; "geen weegmoment" reads as "you cannot weigh". The EN already says "reminder". |
| W2 | `fn.why.FOOD_DAYS` | … op {n} van de 28 dagen eten bij. | … op {n} van de laatste 28 dagen eten bij. / unchanged | Names its window like the EN ("of the last 28 days"); "de 28 dagen" points at a window the screen never named. |
| W3 | `today.coachReading` | De coach leest nog mee. … / The coach is still reading along. … | De coach leest zich nog in. … / The coach is still catching up. … | "Meelezen" is reading over someone's shoulder; in a privacy-sensitive app it says the opposite of what is meant. "Zich inlezen" is the Dutch for getting up to speed. |
| W4 | `optin.offList` | {list}: die gaan niet mee zolang ze uit staan. | add `optin.offList.one`: {list}: gaat niet mee zolang het uit staat. / {list}: doesn't go along while it's off. | One function off (the common case) gives "Gewicht: die gaan niet mee zolang ze uit staan": plural for one item. |
| W5 | `nog.good.s1` | Je voelt je goed. (energy 3-5) | add `nog.ok.s1`: Je voelt je oké. / You feel okay. (energy 3); `nog.good.s1` for 4-5 | Energy 3 is "Oké" on the track one line below; the headline must not claim more than the person said (anti-pattern "copy that contradicts…"). |
| W6 | `nog.honest` | Zonder Garmin zeggen we niets over je herstel of je slaap. | Zonder gekoppelde Garmin zeggen we niets over je herstel of je slaap. / Without a connected Garmin we say nothing about your recovery or your sleep. | The check-in basis also applies to PENDING, people who answered "Ja": "Zonder Garmin" is untrue for them. Alternative: a PENDING-only variant. |
| W7 | `nog.weight.delete`, `nog.weight.deleted`, `nog.workout.delete`, `nog.workout.deleteConfirm`, `nog.body.remove`, `nog.body.removed` | Weghalen / Weggehaald. / Deze training weghalen? / Gegevens weghalen / Weggehaald. Zonder … | Verwijderen / Verwijderd. / Deze training verwijderen? / Gegevens verwijderen / Verwijderd. Zonder deze gegevens is er geen startdoel. / EN Delete, Deleted., Delete this training?, Delete details, Deleted. … | Glossary: Delete = Verwijderen. The app deletes stored records with "Verwijderen" (`food.edit.delete`, `feel.delete`, `feed.remove`); "weghalen" is only for taking something out of a form before saving (`photo.remove`, `feedback.screenshot.remove`). |
| W8 | `nog.workout.distance`, `nog.workout.title` | Afstand in km (mag leeg) / Naam (mag leeg) | Afstand in km (optioneel) / Naam (optioneel); EN unchanged | Five existing labels say "(optioneel)" (`expiryLabel`, `feel.note`, `timeOptional`, …); "(mag leeg)" is a second convention for the same thing. |
| W9 | `nog.body.sex` | De formule rekent met / The formula calculates with | Waarmee mag de formule rekenen? / What may the formula use? | Label and answer must read as one pair; "De formule rekent met: Zeg ik liever niet" does not parse. A question to the person fits all three answers, the refusal included. |
| W10 | (missing) | — | `nog.workout.error.kind` Kies een soort. / Choose a kind. · `nog.workout.error.intensity` Kies hoe zwaar het was. / Choose how hard it was. · `nog.body.error.activity` Kies hoe je op een gewone dag beweegt. / Choose how you move on an ordinary day. | `WORKOUT_INVALID` `kind`/`intensity` and `BODY_INVALID` `activity` are reachable (no pre-picked answers), but have no words. |
| W11 | (missing) | — | `nog.weight.showAll` Toon alle {n} / Show all {n} | The Gewicht list of own entries needs a cap (anti-pattern "a list that grows"); the web's existing `showAll` words, made a shared row. |

Clarifications (not words), for the architect's ruling: **C1** on Vandaag a PENDING user sees the existing banner only;
the strip's `strip.noKey` state is used in flow steps 2-3 (two lines saying "connect your Garmin" on one screen otherwise).
**C2** the `fn.bodyData` door shows only while Eten is on (the body form is under Eten's routes, §3.3's hidden routes).
**C3** the step-2 live Vandaag never shows a synthetic verdict, score or metric; `fn.example` marks only the Gepland
example. **C4** an unanswered sex choice in the body form is sent as UNSAID (the client keeps §5.4's "all four required"
server rule and makes `nog.body.sexHelp` true).

## Backlog batch 9: the owner's real use (architect, 2026-12-06; brief `batch9.md`, analysis `docs/private/2026-12-06-usage-analysis.md`)

Two Eten decisions from measured use. The phone-calendar fix (ADR 0023 R4-R6) and the feel question (ADR 0027 N6, ADR
0025 A24) change no screen: the first restores the existing section, the second uses the note and the generic card. The
designer signed off the five new client rows (ADR 0022 §10 four, ADR 0021 §10 `feed.error.PUSH_REJECTED`) and the six
server card rows (ADR 0025 A24) on 2026-12-06 after M1-M5 (ADR 0022 F32 amendment, ADR 0027 N6.3, ADR 0023 R7, R8).

**D95. The add flow puts the methods in the order of use; the fixed meal leads its slot (ADR 0022 F31; amends D56's
order, keeps its words and container).** Measured: 65 % of the owner's items by estimate, 28 % by the fixed meal, 4 %
Snel, 2.5 % by search (2 logs from 16 searches); the flow opened on Zoeken whenever no planned meal waited. Options: (a)
hide Zoeken behind a "Meer" (a fifth, invisible method; barcode loses its door; users who do search lose a tap); (b) a
per-person learned order (the control moves under the person's thumb from week to week, and the measured mix is one
person over 8 days); (c) **one fixed order by measured use, `Gepland · Beschrijven · Zoeken · Snel`, and Beschrijven as
the default when no planned meal waits and describing is available.** **Decision: (c)**, for both clients. Why: the
segment the hand finds first is the one used two times in three; Gepland stays first because it only appears when a
meal waits, and then it is one tap; nothing disappears; D91's narrow-width rules hold (the same four labels). On the
day page an unlogged planned or fixed-meal row becomes the FIRST row of its slot (it was after the logged entries), so
"Gegeten" is where the eye lands in the meal that repeats; "Ook vandaag" already is the first row of an empty slot.
No word. Spoken order follows the visual order (the control and the slot rows are read top to bottom as drawn).
Fixture scenarios `usage-eten` (the fixed breakfast unlogged under a logged coffee, so the row order shows) and
`usage-eten-done` (the fixed meal logged: the flow's default shows) carry the owner's shape in counts only.

**D96. "Laat de coach schatten" in the editor of an item with unknown macros fills only the empty fields; the person
saves (ADR 0022 F32).** 11 of the owner's 81 items had no protein. Options: (a) a "+" chip on the row that writes the
estimate at once with an undo (stores an estimate the person never saw: against S1's "never stored without an explicit
POST" spirit and D57); (b) F18's link as is, opening Beschrijven (logs the item a second time); (c) **a quiet link in the
editor, under the macro fields, that fills the empty fields with the coach's split of the KNOWN kcal and says so in one
line; Opslaan stores it.** **Decision: (c).** The link uses F18's words (`food.search.estimate`), the busy state
`estimate.working`, the result line `food.entry.estimated` (footnote, ink2, polite live region, under the fields), and
errors in the editor's own error line. Filled fields look like typed ones (no colour, no badge: the line says where they
came from). Shown only for QUICK and ESTIMATE items with an unknown macro while describing is available. At AX5 the
link wraps under the last field like the editor's other quiet links; at 200 % (web, 320 CSS px) no horizontal scroll.
Amended 2026-12-06 by the web design review (ADR 0022 F33): the link keeps focus while busy (`aria-disabled`, never
`disabled`), focus goes to the first filled field after a fill and to the error line when an error removes the link
(F33.1); "Maak dit je vaste …" is hidden while its slot shows an unlogged fixed meal (F33.4); the day's macro line on the
web wraps between its parts again (F33.3).

**D97. "Mijn maaltijden" is a door above the add methods, not a fifth method; a meal is saved from the day with a second
verb on the existing verb row, and one "+" logs a whole portion (ADR 0022 F36; GitHub issue 10; `saved-meals.md`).**
Where the saved meals stand: (a) a fifth segment (four labels already fill the track, D91; five rows at AX5); (b) a group
on top of Zoeken (the flow opens on Beschrijven or Gepland, D95, so nothing on the first screen says the meals exist);
(c) **a door row "Mijn maaltijden 4 ›" at the top of the flow, above the methods, only when there is at least one meal.**
**Decision: (c)**, plus matches in Zoeken as you type. Why: two taps to the list, on screen whatever method is open, and
still on the first screen at AX5. Saving: "Bewaar maaltijd" shares ONE wrapping row with "Maak dit je vaste …", so a full
day does not grow where both fit; the form leaves items out with checkboxes and asks "Vervangen?" in place. The "+" logs
one portion to the meal in the picker and returns to the root with `food.added` + undo (D75 keeps its list open for loose
items; a saved meal is the whole meal). The log step puts portions, meal and the one Primary before the items, so 30 items
never push the button away. No new colour, token or icon.

**D98. On Gewicht "Gegeten en verbrand" takes the place of the 8-week chart: one week of day rows with two bars and the
difference in words; Dagdoel keeps the chart (ADR 0022 F37; GitHub issue 11; `burned-eaten.md`; amends food.md §9 and D62 for
Gewicht only).** The place: (a) a new section beside the chart (two charts with "gegeten" on one page, and the reader has to find
out how they differ); (b) the day's burned value as a fifth series in the chart (56 days on 224 px, no day can be read or
tapped); (c) **the new part in the chart's place when there is something burned and something eaten, else the chart as it is.**
**Decision: (c)**; what Gewicht loses is on Dagdoel, one tap below. The form: a bar from a zero line per day (says only the
difference, and "left is less" needs a lookup); two dots on a line (no zero, needs an axis); **two bars from zero with their
numbers, and "420 minder" at the end of the row.** Why: the words answer, the bars show it, and because every row is text and
one button, speech, keyboard and AX5 need no second version. "−420" was rejected: a sign must be decoded. One ISO week with
‹ › (all 8 under each other are 56 rows), opened on the week of yesterday; the week's mean is the lead. Days open in place and
independently (one panel below the list is far from the tapped day), so nothing moves under the finger. An open bar is a number that
is not the whole day. Below 100 it says "ongeveer gelijk", as the 7-day line does. Eaten is `food` (v5 §5), burned `ink3`, the
difference always ink: no judgement (D63), also when it is very large.
*Design review 2026-12-17 (R1 to R10 in the file):* the date and word columns get one width for all weeks, because a word column that
follows the week on screen made the same bar mean 10 % more in another week; from 480 wide that column is 144, so a word never wraps where there is room; the lead
keeps its own line on both clients; at AX5 the space between two parts is larger than inside one.
