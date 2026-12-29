# v4 proposal: interaction and controls (interaction designer)

Status: proposal for the Level 12 debate. Audited on 2026-11-23: app shots `v3/app-shots/`, web shots `v3/web-shots/`,
mock `v3/final/shots/`, the user's real iPad Today (structure only), and the code (`QuestionStrip.tsx`, `SpotPage.kt`,
`SettingsScreen.kt`, `GarminConnectionCard.tsx`, `DayDetail.kt`, `DagboekPage.kt`, `BodyPage.kt`). IA, words and the
ADR 0014 contract stay as they are. No new data. Every proposal below uses existing endpoints (`PUT` check-in /
follow-up, `POST /api/sync`).

## 1. Inventory (every interactive element)

Hierarchy: **P** = primary (ink fill, max 1 visible per screen), **S** = secondary (ghost/outline), **T** = tertiary
(text link or row chevron), **N** = navigation. "Now" = what v3 ships; "v4" = what I propose.

| Screen | Element | Now | Problem | v4: place · level · target |
|---|---|---|---|---|
| All | Tab bar (5) / sidebar (5) | bottom bar · sidebar 260 pt | sidebar is 5 items in 260 pt of empty column; brand row duplicates the Vandaag icon | tab bar same; sidebar 220 pt, see §4 · N · 49/44 pt |
| All roots | Settings | round button top right (phone), sidebar foot (iPad/web) | fine on phone (rare = out of thumb zone); on web the Next dev badge sits on top of it (dev only, ignore) | keep · T |
| Vandaag | "bijgewerkt 08:00" | static text in top line, **and** "Gesynchroniseerd om 22:11" in the sidebar foot | two freshness readouts that disagree (08:00 vs 22:11 in the same shot); neither is actionable | ONE freshness readout per screen = the sync control (§3.3) · T |
| Vandaag | "Gereedheid 66 ›" | eyebrow, right | ok; on iPad it floats next to the call word, no longer reads as "the receipt" | keep; 44 pt hit box; iPad: right edge of the verdict column · T |
| Vandaag | Answer rows ×3 › | whole row = target, chevron far right/top | Herstel row contains its **own targets** (spot lines, "en 1 andere ›") = nested tap regions; spot lines have no chevron, "en 1 andere" does | split: domain head = one target; each spot = its own row with ›  (§3.2) · T |
| Vandaag | Past / Liever niet | text | not interactive, correct | keep, not a target |
| Vandaag | "N vragen voor je" + **Antwoorden** | ink button, expands; then ghost **Later** + ink **Opslaan** | 4 taps for 2 answers (Antwoorden → word → spot → Opslaan); the most-used action hides behind a disclosure; label swaps under the finger (Antwoorden → Later); two ink buttons appear at once | answers visible, **tap = saved** (§3.1); no Antwoorden, no Opslaan, no Later · P (the only P on Today) |
| Vandaag | Energy 5 words / spot Beter·Zelfde·Slechter·Weg | segmented, toggle | fine as chips; deselect-by-retap is invisible | chips 56 pt (energy) / 48 pt (spot); selected = ink fill + ✓ · part of P |
| Vandaag | "Wijzig" (Meegenomen) | text button | ok | keep, T, right of the summary |
| Vandaag | "+1 plek" | text in strip | ok | "Nog 1 plek ›" row, T |
| Vandaag | **Nu ophalen** (pending) | ink button inside the verdict block | correct as P in that state; but it competes with an open strip that also has ink buttons | P only while `night.status` PENDING; strip chips stay, no other ink |
| Vandaag | Wat werkt › / door "Alle cijfers" › | text link / panel row | door is a full panel for one link; on iPad it sits half-width under the strip | door = T row; iPad: in the right column under Bij jou gezien |
| Vandaag (evening) | Journal-moment row › | row in strip | ok | keep, T |
| Domain page | "‹ Vandaag" | 17 pt text, top left | small; no way to the sibling domain without going back | iOS back + **domain switcher** (3-seg, §3.4) · N |
| Domain page | door Alle cijfers | full-width panel | ok | T, grouped with "In Verloop ›" (same row group) |
| Spot page | Beter·Zelfde·Slechter·Weg + **Opslaan** | Opslaan disabled grey until chosen | 2 taps for 1 answer; disabled-grey button reads as broken | tap = saved, same component as Today · P |
| Verloop | Day rows › | rows with readiness + › | good affordance | keep · T |
| Day detail | ‹ › date stepper | top right, 44 pt | ok on iPad; on iPhone the right thumb reaches it only one-handed with stretch | keep; add horizontal swipe on iPhone; Next disabled on today · S |
| Day detail | chart metric rows | row tap sets chart metric | looks like a list, not a selector | show as a segmented/radio group with selected state · S |
| Trainingen | rows ›, "Meer laden" | ghost button at end | ok | keep (auto-load on scroll later) · S |
| Dagboek | Dagboek \| Lichaam switch, day switch, item toggles (52 pt), parts button (48 pt), Opslaan/Annuleren | segmented + checkbox rows | ok; Opslaan ink + Annuleren ghost stacked | keep; Cancel left / Save right on wide, Save on top on phone |
| Lichaam (body map) | figure tap, kind + severity segmented, **Opslaan**, **Verwijderen** + **Annuleren** (two ghosts side by side) | | destructive and safe action **same style, side by side** | Verwijderen = text in `problem` role, alone, below a hairline; Annuleren stays next to Opslaan |
| Instellingen | language seg, server URL + save, Nu ophalen, Garmin key: Opslaan / **Vervangen** + **Verwijderen** (both `ui-btn2`, adjacent), confirm uses ink `ui-btn` for the destructive confirm | | removing the key sits next to replacing it in the same style; the destructive confirm is styled as the happy path | group "Sleutel" (Vervangen S); "Gevarenzone" last group: Verwijderen text-`problem`; confirm button outline-`problem`, Annuleren first (left / top) |

## 2. Problems, ranked

1. **The check-in is the only thing the user DOES on Today, and it costs 4 taps behind a disclosure.** "Antwoorden"
   is an ink button that only opens; the real commit ("Opslaan") appears later, elsewhere, with a second ink button
   ("Later" ghost) jumping into the place the finger just tapped.
2. **Nested targets in Herstel.** Row = target, spots inside = targets. Fingers miss; VoiceOver reads one long row.
3. **Freshness twice, disagreeing, not actionable.** "bijgewerkt 08:00" (top) vs "Gesynchroniseerd om 22:11" (sidebar).
   Sync now lives in Settings, Today's pending state, and nowhere else.
4. **iPad Today does not compose.** Herstel's column grows with spots (two HealMini strips, "en 1 andere") while
   Presteren and Slaap end after one paragraph: two tall white voids, then the card is cut by the screen edge. The
   sidebar is a 260 pt column with 5 items. Check-in and door are half-width tiles of unequal height.
5. **Two-step answers everywhere** (strip, spot page, body sheet) with disabled-grey "Opslaan" as the default look.
6. **Destructive next to safe, same weight** (Vervangen | Verwijderen; Verwijderen | Annuleren).
7. **Detail pages are dead ends sideways**: Presteren → Herstel = back + tap; spec says sheet on iPhone, build pushes.

## 3. Proposals

### 3.1 Check-in: visible, one tap per answer, saved on tap
- The strip becomes **"Even checken"** (keeps "N vragen voor je" as its count line): questions are **always open**
  while unanswered. Each chip tap **saves immediately** (`PUT` check-in / follow-up, existing calls), shows a 1-line
  inline confirmation in the row ("✓ Oké · telt mee") and a 5 s **Ongedaan maken** text button. Re-read of
  `/api/status` is debounced 1.2 s after the last tap so the verdict changes once, not per tap.
- Taps for energy + 2 spots: **3** (was 5). Answering = done; no Opslaan, no Later. "Later" is simply scrolling past.
- After all answered: collapses to the existing **Meegenomen** line + **Wijzig** (T). Height animates 200 ms;
  Reduce Motion = crossfade. The verdict, if it changed, gets a 600 ms `ink` underline flash on the call word (no
  colour), so the user sees the consequence of their answer. VoiceOver announces "Meegenomen. Je advies blijft
  Rustige dag." via a polite live region.
- Placement: **iPhone**: directly after the three answers (fold rule untouched: the open strip lives below the fold;
  the three words stay above it). Chips are in the lower half of the screen when scrolled = thumb zone.
  **iPad/web**: row 3, left, spanning 2 columns, next to the spots it asks about (§3.2).
- The spot page uses the **same component** (one question, one row of chips, tap = saved). One record, one control.

### 3.2 Spots: one target per thing
- Herstel row on Today: head (label · word · line · trend) is the target → Herstel page. Below a hairline, each spot is
  a **separate 44 pt row with its own ›** → spot page. "en 1 andere ›" becomes a row like the others.
- On iPad/web the spot rows **leave the Herstel column** and join the check-in in row 3: each spot row = name · dag N ·
  healing word · HealMini · its four answer chips. The question sits next to the thing it is about. Herstel's column
  keeps "2 plekken · ◐ ○" as a one-line pointer so the domain still owns them. (Debate point for visual/platform.)

### 3.3 Sync and settings
- **One freshness control**: the top line's "bijgewerkt 07:12" becomes a button "Bijgewerkt 07:12 ↻" (T, 44 pt);
  tap = `POST /api/sync`, spinner replaces ↻, then "Net bijgewerkt". iPhone also gets **pull-to-refresh** on Today
  and Verloop (same call). The sidebar foot loses its own "Gesynchroniseerd om" line.
- **Nu ophalen** stays the P only in PENDING (it is the one thing to do then) and no other ink exists on that screen.
- Settings: phone = round button top right on tab roots (rare action, out of thumb reach, fine). iPad/web = sidebar
  foot. Inside: groups in order Taal → Server → Sync → Sleutel → (hairline, 32 pt gap) Gevarenzone.

### 3.4 Navigation: Vandaag ↔ details ↔ Verloop
- Domain pages are **pushed** on every platform (drop v3's iPhone sheet: the build pushes already, and swipe-back is
  what thumbs know). Top of each domain page: a 3-segment **domain switcher** "Presteren · Herstel · Slaap & stress"
  (same order as Today), selected = the page. Swipe between domains is not added (conflicts with back swipe).
- End of each domain page: one grouped door list: **Alle cijfers ›** and **In Verloop ›** (the 8-week view of the
  same domain). Verloop day rows → day detail (stepper + swipe). Verloop never links "back" to Today: it is a tab.
- iPad: the sidebar keeps Vandaag selected while on a domain/spot page (correct today); back = "‹ Vandaag" at the
  content's top left, 44 pt, plus ⌘[ / Esc on keyboard.

### 3.5 iPad / web width (≥ 900)
- Sidebar 220 pt (was 260), brand row stays; the freed 40 pt goes to the content.
- Grid of 3 equal columns, every row aligned to it; **no column grows alone**: the three answers hold the same
  content budget (word, line, trend, one wide-extra), so they end together. Spots move to row 3 (§3.2).
- Content cap 1240 stays; on 3440 web the cap stays, left-aligned (v3).

## 4. Wireframes

iPhone Today (393 pt; P = the only ink)
```
Zondag 22 nov · Bijgewerkt 07:12 ↻          (⚙)
▁▃▅█ Rustige dag               Gereedheid 66 ›
Je lijf is nog bezig met zaterdag.
Beweeg vandaag licht.
Vooral door ● HRV … en ▮ zwaar basketbal.
┌──────────────────────────────────────────┐
│ ▮ Presteren  Je bouwt op        ▂▃▃▅▃▆  › │
│ ● Herstel    Nog bezig          ─╲─•    › │
│ ┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄ │
│ ◐ Rechterkuit · dag 4 · Op schema        › │
│ ○ Linkerknie · dag 2 · Gaat beter        › │
│ ■ Slaap & stress  Korte nacht    ▇▇▆▇▅  › │  <- fold (all 3 words above)
└──────────────────────────────────────────┘
Past  Yoga, een wandeling · Liever niet  Basketbal …
┌ Even checken · 3 vragen ─────────────────┐
│ Hoe voel je je?                           │
│ [Leeg][Moe][Oké][Fris][Top]   56 pt  (P)  │
│ ◐ Je kuit, vergeleken met gisteren?       │
│ [Beter][Zelfde][Slechter][Weg]  48 pt     │
│ ○ Je knie?  [Beter][Zelfde][Slechter][Weg]│
│ ✓ Oké · telt mee          Ongedaan maken │
└───────────────────────────────────────────┘
Bij jou gezien …                   Wat werkt ›
Alle cijfers en de methode                  ›
[ Vandaag | Verloop | Trainingen | Wat werkt | Dagboek ]
```

iPad Today landscape (1180 content; 220 sidebar)
```
┌sidebar 220┐┌────────────────── content, 3-col grid ───────────────────────────────┐
│≡ GarminC. ││ Zondag 22 november · Bijgewerkt 07:12 ↻                              │
│● Vandaag  ││ ▁▃▅█ Rustige dag                                   Gereedheid 66 ›  │
│  Verloop  ││ Je lijf is nog bezig met zaterdag.        │ Past        Yoga, wandel │
│  Trainingen│ Beweeg vandaag licht.         (cols 1-2) │ Liever niet Basketbal …  │
│  Wat werkt││ Vooral door ● HRV … ▮ basketbal.          │ (col 3, ink rule)        │
│  Dagboek  ││ ┌Presteren ›──────┬Herstel ›────────┬Slaap & stress ›─┐           │
│           ││ │Je bouwt op      │Nog bezig        │Korte nacht      │ equal     │
│           ││ │line · trend 64  │line · trend 64  │line · trend 64  │ height    │
│           ││ │wide-extra       │2 plekken ◐ ○ ↓  │wide-extra       │           │
│           ││ └─────────────────┴─────────────────┴─────────────────┘           │
│           ││ ┌Even checken · 3 vragen (cols 1-2)──────────┐┌Bij jou gezien (3)┐  │
│           ││ │Hoe voel je je? [Leeg][Moe][Oké][Fris][Top] ││ effect card       │  │
│           ││ │◐ Rechterkuit dag 4 Op schema ▫▫▫◌  [B][Z][S][W] ›││ Wat werkt ›  │  │
│           ││ │○ Linkerknie dag 2 Gaat beter ▫◌    [B][Z][S][W] ›│├──────────────┤  │
│⚙ Instell. ││ └────────────────────────────────────────────┘│Alle cijfers ›│  │
└───────────┘└───────────────────────────────────────────────────────────────────┘
```

Detail page (Herstel; iPhone, same on iPad in 2 cols)
```
‹ Vandaag
[ Presteren | Herstel● | Slaap & stress ]     <- domain switcher, 44 pt
● Herstel · Nog bezig
HRV 46 ms, onder je normaal.
[explained charts …]
┌ Alle cijfers en de methode            › ┐
│ In Verloop: 8 weken herstel           › │
└──────────────────────────────────────────┘
```

## 5. Rules (proposed for system.md v4)

1. **One primary per screen.** Ink fill = the one thing to do now: Today = check-in chips (or **Nu ophalen** in
   PENDING, then the chips are S-styled); spot page = its chips; body sheet / Dagboek editor = Opslaan; Settings =
   none at rest. Never two ink fills in one viewport.
2. **A button never changes meaning under the finger** (no Antwoorden→Later swap). Toggle state is shown, not relabelled.
3. **Tap = saved** for single-choice answers that are cheap to change (energy, spot follow-up). Multi-field forms
   (body spot: part + kind + severity; server URL; key) keep an explicit Opslaan.
4. **One target per thing; no nested targets.** A row with a › goes to exactly one place; anything else inside it is
   moved out into its own row.
5. **Grouping:** related actions sit together, ordered safe → commit (Annuleren left/top, Opslaan right/bottom on
   wide; on phone the commit is full width on top, cancel text below). **Destructive actions are never adjacent to a
   safe action of the same style**: they are a text button in the `problem` role, last, after a hairline and ≥ 24 pt
   gap, and confirm inline with Annuleren first.
6. **Targets:** ≥ 44 × 44 pt everywhere (web 44 px), answer chips 48, energy 56; ≥ 8 pt between adjacent targets.
   Text links in sentences get a 44 pt hit box via padding, not via size.
7. **Affordance:** every navigating row ends with ›; every chip has a visible boundary (`edge` 1 pt, ≥ 3:1) and a
   selected state with ✓ + fill (not colour alone); disabled buttons are not shown at rest (hide, don't grey).
8. **Feedback within 100 ms:** pressed state (ink 8 % overlay / iOS highlight), then spinner in place of the label
   for network; result as one inline line, never a toast; errors inline with a retry text button.
9. **Reach:** frequent actions (check-in, tab bar) in the lower 2/3 on iPhone; rare ones (settings, stepper) top.
10. **Keyboard/pointer (iPad, web):** chips are a radio group (arrow keys move, Space selects = saves); ⌘R = sync;
    Esc / ⌘[ = back; hover = `band` fill on rows; focus ring 2 pt ink, offset 2, never removed.
11. **Freshness once per screen** and it is the sync control.

## 6. Open for the debate
- Visual: does an always-open check-in make Today feel busier? (My answer: it replaces a strip + 2 buttons; net
  height on iPhone +~120 pt below the fold.)
- Platform: domain switcher as a segmented control vs. iPadOS-26 toolbar tabs; pull-to-refresh on a page that has
  a sync button.
- Data-viz: HealMini moves from Herstel's column to the check-in row on wide; it must still read at that size.
