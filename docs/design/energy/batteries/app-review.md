# Design review: BT5 app, "Lichaam, gevoel en hoofd" (commits ce9eb165 + d249ca03)

- Reviewer: ui-ux-designer (BT1 designer), 2026-12-07. The design is `docs/design/energy/batteries.md`, and the web review is
  `batteries/review.md`. Also checked: ADR 0035 §2-§3 and §7.9 (B1-B9), and the app's own Energie look (ADR 0034 §15 D17/D18,
  `mobile/ui/.../theme/Type.kt` `ET` roles, `Colors.kt`, `EnergyAnswer.kt`, `EnergyDayScreen.kt` `RuledText`).
- Render: the JVM snapshot PNGs in `mobile/ui/build/snapshots/energy-day/battery-*` and `energy/consent-outdated`. Nothing
  was rebuilt. Every PNG is from 13:50:21 to 13:52:51, which is newer than every source file of both commits (the
  newest, `BatteryCard.kt` and `EnergyDayScreen.kt`, are from 13:49:47).
- How the numbers were taken. The PNGs are 2x, so 1 pt is 2 px. Vertical bands of non-background rows were measured
  in the PNGs. The snapshots draw **no safe area**, but on a device `GcScaffold` pads the content by `safeDrawing`. On
  a 393 × 852 iPhone that leaves **759 pt** visible (852 − 59 status bar − 34 home indicator), counted from the
  snapshot's y = 0. Line counts and widths of the §7 words were measured with the app's own Archivo instances
  (`composeResources/font/archivo_text_{400,560,640,680}.ttf`) in headless Chrome, at the `ET` sizes that
  `gcType().energy()` gives. Those are: default (text 20, small 17, head 22), "Grote letters" (`large`, the AX1 floor:
  28 / 23 / 25) and AX3-AX5 (the cap: 36.8 / 29.6 / 28.3). The measured counts match the renders wherever a render
  exists: BODY_STRENGTH has 2 / 3 / 3 lines, BODY_PAIN 2 / 3 / 3, and "Klopt grotendeels" at 680 wraps at AX5.
- Cited PNGs are copied to `batteries/app-review/` as `<state>-<variant>.png`.

## Verdict

**Not yet: three must-fixes, all in `BatteryFlow` and all at large text.** At the default size the app is a faithful
port in the app's own look. On the step screen, one sentence, five answers and the three verbs fit with 35 pt to
spare. The answers stay at 344.5 pt on every screen, the chosen answer is marked by shape, and the tally is honest.
The card's states, the old-day line, the place after 16:00, the colour discipline (ink only, one ink button) and every
text contrast are right. But "Grote letters" is the setting this person uses, and from that size up the core rule of
the design breaks: **the answers move between screens**. Three things cause it: a fixed 96 pt reserve under text that
grows (M1), a chosen answer that wraps (M2) and a progress line that wraps (M3). All three are small layout fixes in one
file, and each needs a snapshot that proves it.

## Checks

| Check | Result | PNG |
|---|---|---|
| Fit, default text | Answers 344.5-656 pt. "Sla over" ends at about 724 of 759. Fits | `battery-flow-first-iphone-light` |
| Fit, "Grote letters" | Answers 370-681.5. "Sla over" ends at about 749 of 759. Fits, 10 pt to spare | `battery-flow-first-iphone-large-dark` |
| Fit, AX5 | The answers fit (409-720.5). "Sla over" spans about 731-788, so it is half under the home indicator. On the stored screen "Volgende" is entirely below the fold (S1) | `battery-flow-first-iphone-ax5`, `battery-flow-stored-iphone-ax5` |
| Answers stay in place | Default: 344.5 on screens 1, 3 and stored. Large and AX5: they move with the statement's line count (M1), with the chosen answer's wrap (M2) and with "Opgeslagen." (M3) | see M1-M3 |
| Marked by shape | Chosen = 2.5 pt ink ring, weight 680 and a check. Others = 1 pt `edge` ring, 400. No colour meaning. Pending shows the check too early (S2) | `battery-flow-stored-iphone-light` |
| Tally | 3·3·3·1. Filled = stored, outline = open, a bar under "here". Hidden from VoiceOver. Matches the card's tally | `battery-flow-resume-iphone-large-dark`, `battery-partial-iphone-light` |
| "Opgeslagen." cue | **Not rendered in any snapshot.** From the code it is "✓ Opgeslagen." in ink before "Vraag n van 10" (ink2), in one row. The spoken order is right ("Opgeslagen. Vraag 4 van 10. Lichaam. …"). The layout fails at AX3+ (M3) | none |
| Tenth screen | The question is the `ET.head` line. Ja / Nee sit side by side at the answers' default place (344.5), then "Sla over". The tally's tenth square is "here" | `battery-flow-tenth-iphone-light` |
| Three rows | Name, a 12 pt rounded track, an ink bar, the number. "Te weinig antwoorden" in ink2 without a bar. They stack under "Grote letters". Track and number column: S4 | `battery-complete-iphone-light`, `battery-complete-iphone-large-dark`, `battery-past-iphone-light` |
| Contrast (from `Colors.kt`, light / dark / light IC / dark IC) | Bar `ink` on track `hair`: 13.28 / 11.68 / 6.64 / 5.53. Bar on panel `surface`: 18.51 / 15.55 / 20.62 / 18.41. Text `ink` on `surface`: 18.51 / 15.55 / 20.62 / 18.41. `ink2` on `surface`: 8.49 / 9.07 / 13.71 / 12.83. `ink` on `bg`: 15.70 / 17.11 / 16.74 / 20.62. `ink2` on `bg`: 7.20 / 9.98 / 11.13 / 14.37. Answer ring `edge` on `surface`: 3.94 / 4.83 / 9.21 / 9.85. Tally open ring `ink2` on `bg`: 7.20 / 9.98 / 11.13 / 14.37. **Bars ≥ 3:1 and text ≥ 7:1 everywhere.** The one failure is the track against the panel, `hair` on `surface`: **1.39 / 1.33** / 3.11 / 3.33 (S4) | computed |
| Old-day "Moeheid" | "Moeheid: **Erg moe**", "Over je grens: ja", the note in ink2 small, no heading, no verb. As designed and as the web | `battery-old-check-iphone-light` |
| Date-error card | Heading, the line, rows, "Over je grens", no verb. The line looks like a second heading (S5) | `battery-date-error-iphone-light` |
| Place in the evening | At 17:00 with a partial card, the card comes right under block 1 and above "Vandaag gedaan" and "Wat deed je?". As designed (1 · 4 · 2 · 3) | `battery-evening-iphone-light` |
| Card verbs | "Beginnen" and "Verder" are the heavy outline pill (B1). "Wat deed je?" stays the one ink button. "Aanpassen" is a centred Plain button (N1) | `battery-partial-iphone-light`, `battery-complete-iphone-light` |
| Consent "changed" line | It shows on OUTDATED (B3), above the facts, but in a style that reads as one more label (S8) | `consent-outdated-iphone-light` |
| English | The card is right: "Body, feeling and mind", "Over your limit: yes", "Change". The **English flow snapshot shows the Today tab, not the flow** (S7) | `battery-flow-en-iphone-light` |
| App Energie look | `ET` roles only, ink-only colours, the `answerLook` of E11b M2, panel shapes and spacing as the rest of the day. Nothing foreign. The bar's track colour breaks the app's own rule for tracks (S4) | all |

## Must-fix

**M1. With "Grote letters" the answers move between screens: the statement's reserve is a fixed 96 pt.**
`battery-flow-first-iphone-large-dark.png` and `battery-flow-resume-iphone-large-dark.png` (both statements have 3 lines,
answers at 370), against the code `Column(Modifier.fillMaxWidth().heightIn(min = 96.dp))` around the part name and the
statement (`BatteryCard.kt`, `BatteryFlow`).
- Design line: §1 "The answers stay in place. The statement reserves the height of the longest sentence"; §2.1
  "bt-statement … min-height 3 lines (reserved: answers never move)".
- At the default size, 96 pt holds any statement: all are 1-2 lines at 22 pt, so the answers stay at 344.5. At the AX1
  floor the statement is 25 pt, and the NL statements are 2 or 3 lines. The 3-line ones are BODY_STRENGTH, BODY_PAIN and
  MIND_SWITCH, plus the yesterday forms of BODY_WALK, BODY_PAIN, FEELING_TOMORROW, MIND_STIMULI and MIND_READ_TV. The
  EN statements are 1-3 lines. Both cases outgrow 96, so the column follows the text. Going from screen 1 (3 lines) to a
  2-line screen, the answers jump up by about 20 pt with "Grote letters" (17-23 pt from the render geometry) and by
  36 pt at AX3-AX5. He aims where "Klopt half" was and lands on its edge or on the next answer.
- Fix: reserve lines, not points. Use `minLines = 3` on the statement `Text`, and let the part name keep its own line.
  The reserve then grows with the type and holds the longest statement at every size (measured: no statement
  needs 4 lines at 28.3 pt). The worst case is what the snapshots already show, so the fit does not change.
- The same rule for the slot: at large text the hint takes 2 lines (65 pt at AX1, 84 pt at AX5), but the failure row is
  56. On "Niet opgeslagen." the answers therefore move **up**, right when he is about to tap again. Give the slot the
  hint's height in both states. For example, keep the hint laid out with `alpha(0f)` and cleared semantics under the
  failure line, or `minLines = 2` on both.
- Proof: a snapshot of a 2-line screen (for example screen 2 of `adr35-battery-day-partial`) at large and AX5, plus a
  failure snapshot. The first answer must sit at the same y as in `battery-flow-first`. A JVM UI test that asserts the
  `battery-answer-0` top on screens 1 and 2 at AX1 would keep it that way.

**M2. At AX5 the chosen answer wraps to two lines, its text runs over its own ring, and the answer below moves down 35 pt.**
`battery-flow-stored-iphone-ax5.png`: "Klopt grotendeels" spans 601-691.5 pt instead of 55.5 pt, and "Klopt helemaal"
moves from 665 to 700. The descender of "grotendeels" crosses the bottom ring, and "Klopt" touches the top one.
- Design lines: §1 "The answers stay in place" and §2.2 "Stored: … weight 680 and a 24 px check … Shape and weight mark it".
  ADR 0035 §2.1 asks for "a check mark and a heavier border", not the weight.
- Cause, measured: at AX3+ the answer text is 36.8 pt. "Klopt grotendeels" is 286.5 pt wide at 400 and 309.3 pt at 680.
  The room is 353 − 32 padding − 28 check = 293 pt. So the label fits unchosen and wraps when chosen. The same happens
  on the pending look and on "Vorige" or "Aanpassen" screens. With "Grote letters" (28 pt, 235 pt bold) it fits.
- Fix: choosing must not change the label's line count. (1) Reserve the check slot (20 + 8) on all five rows, so the
  label width is the same in both states. (2) Where the 680 label would not fit one line, keep the chosen label at 400.
  The 2.5 pt ink ring, the check and the fill still mark it by shape (ADR §2.1). The simplest rule is a `TextMeasurer`
  check per screen, or "no weight change at the AX3 cap". (3) Give the row 8 pt vertical padding, so a label that ever
  does wrap stays inside its ring. Test: at AX5, NL and EN, each answer row is the same height chosen and not chosen.

**M3. At AX3+ "Opgeslagen." pushes "Vraag n van 10" onto a second line, so every saved screen moves down about 40 pt.**
Not rendered. Computed from the code and the measured widths.
- Code: one `Row` of check icon (20), "Opgeslagen." and "Vraag n van 10", with `spacedBy(8)`, all `ET.smallStrong`
  (`BatteryFlow`, the progress row).
- At 29.6 pt (AX3-AX5) the row needs 20 + 8 + 174 + 8 + 197 = 407 pt in NL ("Vraag 4 van 10") and 366 pt in EN
  ("Saved." + "Question 10 of 10"). It has 353. Compose gives the last text what is left (143 pt), so it wraps to two
  lines. The progress row grows from 44 to about 84 pt, and the tally, statement and answers all move down on exactly
  the screens that say "Opgeslagen.". With "Grote letters" it fits: 337 pt NL, 292 pt EN.
- A second, smaller break at every size: the cue comes **first**, so "Vraag n van 10" shifts sideways on saved screens.
  Design line: §2.1 "Vraag 4 van 10 … ✓ Opgeslagen." (progress left, cue right), and §1 "None of them moves".
- Fix: "Vraag n van 10" first, at a fixed place on the left, and "✓ Opgeslagen." after it, aligned to the end. Where the
  two cannot share one line, reserve the cue's line on **every** screen, so a saved screen and an unsaved one have
  the same height. Measure "Vraag 10 van 10" + "Opgeslagen." against the width, as for M2. Keep the spoken order as it
  is (`BatteryShown.spoken` already says "Opgeslagen." first). Proof: a snapshot of a screen after a saved tap at
  large and AX5, NL and EN (the snapshot set has none today, see S7).

## Should-fix

**S1. At AX3-AX5 the bottom verb is below the fold: decide the AX3+ fit (for the lead).**
`battery-flow-first-iphone-ax5.png`: "Sla over" spans about 731-788 pt against 759 visible.
`battery-flow-stored-iphone-ax5.png`: "Volgende" spans about 770-826 pt.
- Design line: §2.6 "the whole question screen still fits … without scrolling". That was measured for the web's
  large text, which equals the app's AX1, and that fits here (749 / 759).
- The ET roles grow past AX1 up to the AX3 cap (E11b M1), and the M3 fix adds one line at that size. So the step screen
  cannot fit at AX3+ without capping its type. My recommendation:
  - Keep the ET growth.
  - Tighten the rhythm: bar top padding 16 → 4, because the safe area already clears the status bar; gaps 12 → 8 above
    the statement; no 44 pt minimum on the progress row, which is not a tap target.
  - Then all five answers stay above the fold at AX3+ and only "Sla over" / "Volgende" needs a short scroll. Nothing is
    lost: tapping the stored answer also moves on (B5).
- The alternative is to cap the step screen's text at the AX1 size, where it fits with 10 pt to spare. Either way,
  write the choice into §2.6.

**S2. The answer on its way already shows the check.** `AnswerRow`: `val look = on || pending` and
`if (look) EnergyPathIcon(CHECK_PATH …)`.
- Design line: §2.2 as amended by web review S1: "On its way: the stored look **without the check** … the check arrives
  with the save". §1: "No doubt about what was saved".
- On a slow save he sees "✓ Klopt half". On a failure the check disappears and "Niet opgeslagen." appears, so the check
  said something that was not true.
- Fix: `if (on)` for the check. Keep the ring, the fill and the weight for `look`.
- Builder open issue 4: no separate "failed" look on the answer is wanted. The store's behaviour (the failed answer
  goes back to unchosen, and the line shows in the slot) is exactly §2.3.

**S3. The failure line is small and has no rule, and no snapshot shows it.** It is `ET.smallStrong` "Niet opgeslagen."
followed by an underlined "Opnieuw".
- Design line: §2.4 "`--en-text` 640 with a 3 px ink rule at the start (the error-line look, not a tinted box)".
- The app already has this look: `RuledText` in `EnergyDayScreen.kt` (a 3 pt ink rule + `ET.text`, used for
  `energy.stale`).
- Fix: use it, at `ET.textStrong`, with "Opnieuw" after it. Make `RuledText` internal and share it. Combine this with
  M1's slot height, and add `battery-flow-failed` at large and AX5.

**S4. The score track does not show where 100 is, and the number column is not fixed.**
`battery-complete-iphone-light.png`, `battery-complete-iphone-large-dark.png`.
- The track is a `hair` fill: 1.39:1 (light) and 1.33:1 (dark) against the panel. A 42 bar reads as a black bar with no
  scale.
  - Design lines: §3.3 "The track *is* the scale: 0 at its start, 100 at its end" and §7 "track ring `edge` on panel
    ≥ 3 (the scale's end is seen)".
  - `Colors.kt` itself says `edge` is for "Control outlines (tracks)", and `EnergyAnswer.kt` says "no `hair` outline on a
    control (1.3:1 is not a boundary)".
  - Fix: track = `surface2` fill + a `1.dp` `edge` border, `2.dp` in the IC palettes. That is 3.94 / 4.83 / 9.21 / 9.85
    on `surface`, and the bar stays 16.7 / 13.7 / 18.6 / 16.5 on `surface2`.
- The number is `widthIn(min = 28.dp)`, left-aligned, in the proportional text face.
  - "100" at 20 pt 640 needs about 36 pt, so that row's track is about 8 pt shorter than the others. The same bar length
    would then mean a different score. Under "Grote letters" the width changes with the digits.
  - Design line: §3.3 "Number: … tabular, right-aligned in `3ch`, so 50, 83 and 100 line up".
  - Fix: a fixed width measured on "100" in the row's style, `TextAlign.End`, and tabular figures. `gcNumeralFamily()`
    ships 640, or add `fontFeatureSettings = "tnum"`.
- The name column is a fixed `76.dp`. Between the default size and AX1 (xL-xxxL, not stacked yet) "Lichaam" grows past
  76 pt. Size the column from the widest of the three names (`IntrinsicSize.Max`) instead.
- Test: at default and xxxL, NL and EN, with scores 7, 67 and 100, the three tracks have the same left and right edges.

**S5. The date-error line looks like a second heading.** `battery-date-error-iphone-light.png`: the heading and "Deze
dag kun je niet meer aanpassen." are both 20 pt bold ink, so they read as one three-line heading.
- Design line: §3.6 "`battery.error.date` … as `en-p en-rule` with `role="alert"` at the top".
- Fix: `RuledText` (`ET.text`, the 3 pt ink rule) under the heading, and keep the assertive live region.

**S6. The three fixed verbs come in three sizes.**
- "Vorige" is `ET.smallStrong` (17 / 23), "Sluiten" is a `GcButton` (the `button` role 17, capped at AX3) and "Sla over /
  Volgende" is `ET.textStrong` (20 / 28). See `battery-flow-resume-iphone-light`: "‹ Vorige" is visibly smaller than
  "Sla over ›".
- Design line: §1 "three verbs that never move" and §6 "Bar (Vorige / Sluiten) … `--en-text` 20, 600 … 24".
- Fix: one style for all three (`ET.textStrong`, chevrons 20). At AX5, "‹ Vorige" (about 125 pt) and "Sluiten"
  (about 145 pt) still share the bar. Underlining is not needed: the app's chevron links ("‹ Gisteren") are not underlined.

**S7. The snapshot set cannot prove the flow.**
- `battery-flow-en-iphone-light.png` shows the **Today tab** ("Sunday 22 November"), not the English flow. The English
  step screen is therefore unreviewed. "Question 10 of 10" with "Saved." is the widest EN line (M3).
- No snapshot shows "Opgeslagen.", the failure line, the pending look, a 2-line statement at large text, the
  "both old and new" card, or the iPad panel (`widthIn(max = 640.dp)`).
- Add them (`flow` with a `saved` and a `failed` hook, like `forSnapshotDateError`) before the re-review.

**S8. The consent "changed" line reads as one more label.** `consent-outdated-iphone-light.png`: "De afspraken zijn net
veranderd. Lees ze opnieuw." is `ET.smallStrong` ink, the same size and weight as the row labels under it ("Geen
medisch hulpmiddel", ink2).
- Design line: §5 / Q-B3: "Without this line the sheet looks the same as then, and he may think nothing changed".
- Fix: `RuledText` (the `energy.stale` look). It is the one sentence on this page that explains why the page is back.

## Nits

- **N1 (builder open issue 5).** Keep "Aanpassen" as the app's Plain text verb, but drop its `fillMaxWidth()`. It then
  starts at the content edge like "Niet nu" on the consent page (`consent-outdated-iphone-light`) and does not float in
  the middle of the card (`battery-complete-iphone-light`).
- **N2.** Under "Grote letters" the statement (`ET.head`, 25 pt, rising to 28.3) is smaller than the answers (`ET.text`, 28,
  rising to 36.8), because of the app's role table. Its 680 weight still makes it the first read. Accepted. Do not
  switch it to `ET.text`: that adds a fourth line and breaks the fit.
- **N3.** The tenth screen keeps Ja / Nee at the answers' default place, with a large empty band under the question
  (`battery-flow-tenth-iphone-light`). Under "Grote letters" it no longer lines up with "Klopt niet" (344.5 against 370).
  Either is fine; the design put them right under the question.
- **N4.** "Erg moe" is drawn at `FontWeight.Bold` (700). The ET strong weight is 640 (`ET.textStrong`); use that.
- **N5.** The rows have no hairlines between them (§3.3). Under "Grote letters" the stacked name sits only a little
  closer to its own bar than to the bar above it (`battery-complete-iphone-large-dark`). Add 8 pt or a `hair` rule
  between rows.
- **N6.** While a save runs, the other answers and the verbs ignore taps without saying so. Design B6 has them
  `aria-disabled`. In Compose, add `disabled()` semantics while `busy`, but keep them focusable.
- **N7.** The old line in a card that also has battery answers has no hairline above it. This is web review S3, on the
  app side, and no snapshot covers it.
- **N8.** `battery-past` renders on the Gisteren view of 3 December, with "Gisteren gedaan" and "Wat deed je gisteren?".
  That comes from the snapshot hook, not from the product. The card itself is right.

## Not covered

- The iPad (no battery variant at 1180), the small iPhones (375 × 667, where the default size does not fit 647 pt
  either), and VoiceOver on a device. The JVM tests cover only the semantics tree. Focus on the progress line and
  on the heading was not seen: there is no simulator in this review, by the brief.
- The Gisteren flow (`hintYesterday`, the yesterday statements): no snapshot. The line counts above include the
  yesterday forms.

## Re-review (fix round cd2e8189, 2026-12-07)

- Read-only. Nothing was rendered and Gradle was not run.
- Judged on the PNGs in `mobile/ui/build/snapshots/energy-day/battery-*` and `energy/consent-outdated`, rendered
  14:18:12-14:19:59. That is after the newest source file of the commit (`BatteryCard.kt`, 14:17:46).
- Measured the same way as above: bands in pt, and 759 pt visible on a 393 × 852 iPhone.
- The cited PNGs are copied to `batteries/app-review/rereview/`.
- Lead ruling on S1: keep the growth with ET, tighten the rhythm, and accept a short scroll for the bottom verb at AX3+.
  It is recorded in `batteries.md` §2.6.

**Verdict: one must-fix is left, and it is small.** It is the failure line at large text (M1, its slot part). Everything
else that was a must-fix now holds on the renders:

| Answers start at (pt) | default | "Grote letters" | AX5 |
|---|---|---|---|
| three-line statement (`battery-flow-three-lines`) | 292.5 | 319 | 393.5 |
| two-line statement (`battery-flow-two-lines`) | 292.5 | 319 | 393.5 |
| stored (`battery-flow-stored`) | 292.5 | 319 | 393.5 |
| after a saved tap (`battery-flow-saved`) | **294** | 319 | 393.5 |
| answer on its way (`battery-flow-pending`) | 292.5 | 319 | 393.5 |
| **failed save** (`battery-flow-failed`) | 292.5 | **331** | **410.5** |

| Item | Status | Judged on |
|---|---|---|
| M1 statement reserve | **Resolved.** With `minLines = 3` the answers are at the same y on 2- and 3-line statements at every size | `battery-flow-two-lines-*`, `battery-flow-three-lines-*` (large-dark, ax5) |
| M1 slot (hint vs failure line) | **Not resolved: must-fix.** The failure row is taller than the 2-line hint. "Niet opgeslagen." in `ET.textStrong` plus "Opnieuw" do not fit one line (about 376 pt at AX1 against 353), so the row wraps. On a failure the answers move **down 12 pt** at "Grote letters" and **17 pt** at AX5, just as he taps again. At AX5 the word also breaks mid-word, "Niet opge / slagen.", which is hard for a slow reader. Fix: stack the failure block ("Niet opgeslagen." on its own ruled line, "Opnieuw" under it) so no word is split. Lay out both the hint and the failure block on every screen, the hidden one at `alpha(0f)` with cleared semantics, and let the slot take the taller of the two. The answers then sit a little lower on every screen; at AX1 they still end well inside 759. Proof: `battery-flow-failed` answers at the same y as `battery-flow-two-lines` at all three sizes | `battery-flow-failed-iphone-large-dark`, `battery-flow-failed-iphone-ax5` |
| M2 chosen answer wraps at AX5 | **Resolved.** The check slot is reserved on every row, the label stays 400 from 32 sp up, and there is 8 pt vertical padding. "Klopt half" at AX5 is one line, 55.5 pt like the others | `battery-flow-saved-iphone-ax5`, `battery-flow-stored-iphone-ax5` |
| M3 "Opgeslagen." moves the screen | **Resolved at "Grote letters" and AX5.** At AX3+ the cue has its own reserved line (blank when not saved, see `battery-flow-failed-iphone-ax5`), and "Vraag n van 10" stays left. At the default size a **1.5 pt** shift remains on saved screens (294 against 292.5), because the 20 pt check icon makes the progress row a little taller. Nit N9 below | `battery-flow-saved-iphone-light`, `battery-flow-saved-iphone-ax5` |
| S1 fit at AX3+ | **Resolved per the ruling.** Top padding is 4 and gaps are 8. At AX5 all five answers end at 705 pt and "Sla over" / "Volgende" sits at the fold (text 726.5-760), so it is a short scroll. At "Grote letters" everything fits (the verb ends at about 682). On the failure screen at AX5 the answers end at 722 (still visible) | `battery-flow-first-iphone-ax5`, `battery-flow-saved-iphone-ax5` |
| S2 pending shows the check | **Partly resolved: should-fix stays.** The check is gone. But the tapped answer is now marked only by a 2 pt `ink2` ring over the 1 pt `edge` ring, with no fill change and no weight. Against the plain ring that is **2.16 / 1.88 / 1.49 / 1.30** (light / dark / light IC / dark IC), so in his palette (IC) it is barely visible. This is the web's S1 finding again. Design §2.2 (amended): pending = the stored look without the check, i.e. `answerLook(true)` (2.5 pt `ink` ring, selection fill) and weight 680 (400 at the cap) | `battery-flow-pending-iphone-large-dark` ("Klopt grotendeels") |
| S3 failure line | **Resolved for the look.** `RuledText` strong with "Opnieuw" underlined, and a snapshot exists. The height is M1 above | `battery-flow-failed-iphone-large-dark` |
| S4 track and columns | **Resolved.** The track is a `surface2` fill inside an `edge` ring (3.94 / 4.83 / 9.21 / 9.85 on the panel; bar on track 16.71 / 13.73 / 18.62 / 16.47). Numbers are right-aligned in a column measured on "100" with tabular figures, and the name column is measured. No render has a "100", so that part is judged on the code | `battery-complete-iphone-light` |
| S5 date-error line | **Resolved.** It is the ruled line under the heading and no longer reads as a second heading. B8 (no `batteries`): heading, ruled alert, the old "Moeheid" block, no rows, no verb | `battery-date-error-iphone-light`, `battery-date-error-old-iphone-light` |
| S6 three verb sizes | **Resolved.** "‹ Vorige", "Sluiten" and "Sla over ›" / "Volgende ›" are all `ET.textStrong`. During a request "Vorige" and the bottom verb carry `disabled()` semantics, and so do the answers (N6 resolved too) | `battery-flow-saved-iphone-ax5`, `battery-flow-failed-iphone-large-dark` |
| S7 snapshot set | **Partly resolved.** The saved, failed, pending, two-line, three-line, iPad, both-answers and B8 shots exist, and `battery-flow-en` now shows the English flow ("Question 2 of 10", "Half true" chosen, "Next ›"). But **`battery-flow-first-iphone-large-dark` now shows the Today tab** ("Zondag 22 november", "Even checken"), not the flow. The flake has moved to another shot rather than gone away. It looks like a race between the snapshot's flow start and the shell's first-tab choice (D18: the first `/api/display` answer picks the start tab). That is a harness should-fix: the lead should check every `battery-flow-*` PNG after the full build, and the test should assert the flow tag is on screen before it shoots | `battery-flow-first-iphone-large-dark`, `battery-flow-en-iphone-light` |
| S8 consent "changed" line | **Resolved.** It is a ruled strong line under the title and reads as a message, not a label | `consent-outdated-iphone-light` |
| N1 "Aanpassen" | **Resolved.** It now starts at the content edge | `battery-new-and-old-iphone-light` |

Other nits, unchanged or new:
- **N4 resolved.** "Erg moe" is 640.
- **N7 still open.** No hairline above the old block when rows are shown (`battery-new-and-old-iphone-light`).
- **N9 (new).** Fix the progress row's height to the text line (or draw the check at the line height), so a saved screen
  at the default size does not sit 1.5 pt lower.
- **N10 (new).** On the iPad (`battery-flow-ipad-ipad-light`) the 3-line reserve leaves about 100 pt of empty space under
  a one-line statement in the 640 pt column. The design reserved 2 lines on wide screens. Also, the sidebar stays
  visible and tappable next to the flow. Confirm it is hidden from VoiceOver like the page (B4), or cover it.

## B11 text sizes (commit 0c9df19d, 2026-12-07)

ADR 0035 B11: with "Grote letters" off, Energie uses the app's normal sizes, text 17, small 15, head 20 (were 20 / 17 /
22). "Grote letters", the 56 targets and the line reserves are unchanged. Judged on the lead's renders of this commit
(`mobile/ui/build/snapshots/energy-day/`, `.../energy/`: `ok` iphone-light + ipad-light, `battery-new`, `battery-complete`,
`battery-flow-{three-lines,two-lines,failed,tenth}` iphone-light, `battery-flow-three-lines` iphone-large-dark,
`battery-flow-ipad`, `patterns`, `consent`, `settings` iphone-light) and on web shots at 390 light with the fixture
server (`battery-new` day, flow screen 1, flow screen 10, `energy-insights` patterns; no overflow).

**Verdict: no must-fix.** Every Energie screen still reads at the normal size. Head 20 / 680 over text 17 / 400 is a
clear step on the card, the sheets and the settings pages; the number, the chart labels and the rows needed no retune.
The large and AX5 renders are unchanged (the line heights move by under 1 pt). Four should-fixes, all about space that
was sized for 20 px text and now shows.

| # | Should-fix | Where (PNG) | Change |
|---|---|---|---|
| B11-S1 | **The app's hint floats away from the answers.** On a statement screen the slot is the taller of the hint and the stacked failure block (ruled line + 56 pt "Opnieuw"), and the hint is top-aligned in it. At 15 pt the hint now sits about 35 pt under the statement and **66 pt** above "Klopt niet", so it reads as a caption to the statement with a dead band before the answers. The web puts the hint in the middle of its 56 slot: 52 px under the statement, 33 px above the answers, so it reads as the instruction for the answers. The answers do not move either way. | `energy-day/battery-flow-three-lines/iphone-light.png`, `battery-flow-two-lines/iphone-light.png` (hint 222-237 pt, answers 303.5 pt) | `BatteryCard.kt` slot: `Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.BottomStart)` and drop `minLines = 2` on the hint (the failure block is the taller one at every size, so the reserve and the answers' y stay). Re-render `battery-flow-{two-lines,three-lines,failed}` at the three sizes and check the answers' y is unchanged |
| B11-S2 | **iPad Energie text is now smaller than the iPad app's body.** B11 says "the app's normal sizes"; the app's body on iPad is 18 / 26 (`Type.kt` `body`), Energie text is 17 / 24 on every device. On the iPad day "Negen korte zinnen…" and "Lager dan je gewoon…" (17) sit next to "Wat je ziet in je gegevens" and the sidebar (18) and look a step smaller. | `energy-day/ok/ipad-light.png`, `battery-flow-ipad/ipad-light.png` | `energyText = if (iPad) energy(18f, 28f, 26f, 400) else energy(17f, 28f, 24f, 400)`. Lead ruling: B11 names 17; this reads "normal" as the device's normal. Small (15, as `subhead`) and head (20) need no change |
| B11-S3 | **The app's "Nog niet genoeg dagen" rows float.** Each row is held to 56 pt but is not a target (one spoken sentence, no action), with 12 pt between rows and no rule. With 17 pt text that is a 68 pt pitch for one short line, and the three rows read as loose words. The web draws the same list as ruled rows between hairlines. | `energy-day/patterns/iphone-light.png` against web `patterns-390-light.png` | `EnergyPatternsScreen.kt`: lay the progress rows out in one `Column` without spacing and a 1 dp `c.hair` line between rows (as the "Na je momenten" list at line 143), each row `heightIn(min = 48.dp)` with `padding(vertical = Gc.spacing.s8)`; 56 is the target floor and these are not targets |
| B11-S4 | **The app's patterns headings are a step weaker than the web's.** `Heading()` uses `ET.textStrong` (17 / 640), the same style as the "Bezoek" item title inside the panel under it; the web uses `--en-head` 20. The hierarchy still reads thanks to the panels, but heading and item are equal. | `energy-day/patterns/iphone-light.png` | `Heading()` in `EnergyPatternsScreen.kt`: `ET.head` (20 / 680), as on the web and in the day screen's section heads |

Accepted and unchanged, for the record:
- **Screen 10's band** (lead ruling 2026-12-07, `batteries.md` §2.6): about 140 pt between the one-line question and
  Ja / Nee at the default size (`battery-flow-tenth/iphone-light.png`), about 150 pt before B11. The web has no band
  (no slot, no reserve on screen 10; failure there adds the slot). No change asked.
- **N10** (iPad statement reserve) is a little more visible: about 144 pt from a one-line statement to the answers in
  the 640 pt column, with one 15 pt hint inside (`battery-flow-ipad/ipad-light.png`). Same fix as before (two lines on
  the iPad); S1 above makes it read better too.

Nits:
- **B11-N1.** The web's text-button chevrons are 22 px (`bt-bar`, `bt-foot`, `ed-mrow`, `ed-outlook` in
  `batteries.css` / `day.css`), sized for 20 px text; next to 17 px "Vorige" / "Sla over" they look a touch heavy. The app
  draws them at 20. `width/height: 1.25em` would track the text and stay 30 at large.
- **B11-N2.** `batteries.css` line 94's comment ("two lines at 22 and at 26 px") is out of date; it is 20 now. The
  design copy `docs/design/energy/batteries/batteries.css` and the production copy are identical, so fix both together.
- **B11-N3.** In the day card the "Wat is dit?" summary row (56) plus the panel inset leaves about 40 pt under a 15 pt
  label (`battery-new`, `battery-complete` iphone-light); unchanged by B11 in points, more visible at 15. No change asked.

Design docs updated to B11: `docs/design/energy/proposal.md` §1.1 and §2.1, `docs/design/energy/batteries.md` §2.1
(wide statement reserve), §6 table, §8.
