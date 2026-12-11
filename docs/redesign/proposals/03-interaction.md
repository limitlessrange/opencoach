# Proposal 03: interaction design (flows, states, patterns)

Role: interaction designer, phase 3. Inputs: `00-brief.md` (binding), `01-inventory.md` (Inv), `02-research.md` (Res),
`proposals/01-ux-research.md` (UXR, success criteria S1–S16), `docs/design/v4/food.md`, `week-coach.md`, Swift shell.
Proposal only: no code, no words rows changed. "New word" = a candidate row for ADR 0024 §Words.

**Assumptions (the IA proposal decides; tap counts move by at most the tab tap):**
- A1. Working IA: tab roots show the **native nav bar** (large title on roots, inline on pushed pages; Inv §6.2 `LargeTitle` → P).
  Every tab root has the same two trailing toolbar items: **"+" (log food)** and **gear (Settings)**. Vandaag and Week also
  carry a leading **"Coach"** text item (`chat.title`). Positions never move between tabs (WCAG 3.2.6).
- A2. Food has a home one level from Vandaag at most (tab or pushed page, IA's call). The add flow never depends on it.
- A3. No shared-logic change unless listed in §6 "Exceptions". All writes use existing endpoints and stores.

**Six rules this proposal applies everywhere**
1. Push = drill into detail of the same context. Sheet = a task with its own commit (add, edit, form, opt-in, setup,
   settings). Full-screen cover = camera only. Dialog = destructive confirm only. Inline = save-on-tap controls.
2. **No programmatic tab switches** (P9, UXR S8 = 0). Doors push the target route in the current stack; only the tab
   bar, ⌘1–5 and the sidebar change tabs.
3. **One sheet at a time** (HIG). Inside a sheet, follow-up modals are pushes in the sheet's stack (opt-in, forms);
   the only exceptions are system UI (camera, Safari, iOS permission alert, confirmation dialogs).
4. Results are inline lines (polite live region), never toasts (system §4, C11). A 1-tap create offers **Undo** in its
   result line; a delete asks first and has no undo (no restore endpoint).
5. Every state says why and what to do (§2); blocked (no key, coach off, permission) is never shown as a network error.
6. Closing anything returns to where you started (UXR S5); the page under a sheet is re-read, not rebuilt.

---

## 1. Flows

Taps from a cold launch on Vandaag, Klaar/back counted, typing and camera not counted.

### F1 Log a meal (J2; several times a day)

**Entry points:** toolbar "+" on every tab root (S1); Vandaag's planned-meal line ("Gegeten" inline); Eten day page
"Eten toevoegen" + per-slot add; iPad ⌘N; **Home Screen quick actions** (long-press the app icon: "Eten toevoegen",
"Barcode scannen"; static `UIApplicationShortcutItem`s in Info.plist, Swift only). Long-press on "+" shows a native
`Menu` with the four methods + Scan (a shortcut for people who learn it; the tap path never needs it).

**Container:** the existing add sheet (`.large`; iPad form sheet; docked panel ≥ 940 unchanged), title `food.add.title`,
**Klaar** trailing, no Annuleren (each add commits on its own, D56). Method switch unchanged
(Gepland | Zoeken | Beschrijven | Snel), plus a **44 pt scan button at the trailing end of the method row** so scan is
one tap from every pane, not only from Zoeken (today it is pane-bound: `FoodAdd.kt:188`). Hidden when the scanner is
unsupported (as now).

| Method | Steps (after) | Taps before → after | States, confirm, undo |
|---|---|---|---|
| Planned meal from Vandaag | Vandaag food line shows the current slot's unlogged planned meal with an outline "Gegeten" (`food.planned.eat`) → tap | 4 → **1** | Saving: spinner in the verb's slot. Done: line becomes `food.added` + **Undo** (new word) for this visit; Undo = `DELETE` the created entry → `food.deleted`. Failure: `action.notSaved` + Opnieuw. No planned meal → line absent |
| Planned meal in the sheet | "+" → Gepland pane (default when planned meals exist) → Gegeten | 4 → **3** (incl. Klaar) | as now (`food.planned.paneNote`) + Undo in the result line |
| Barcode | "+" → scan (full-screen VisionKit, Annuleren top-leading, `food.scan.hint`) → first EAN → lookup → amount step pushed in the sheet → Toevoegen (bar) → Klaar | 6 → **4** (S2) | Looking up: `food.barcode.looking` in the pane. Not found: `error.PRODUCT_NOT_FOUND` + `food.notFound.byName` · `food.search.toQuick`. Camera denied: `food.scan.noCamera` + `food.scan.allow` (opens iOS Settings). 429/502: `error.FOOD_*` + `food.offDown.recent`, recents stay. From the quick action: app opens straight into the camera over Vandaag; the sheet appears under it when the amount step pushes |
| Recent item | "+" → Zoeken → recent row → amount step (prefilled last amount) → Toevoegen → Klaar | 7 → **4** | Recent load fails: section silently absent (food.md §4.4). Optional **⊕ re-add** on recent rows = 1 tap per item (needs §6 E1) |
| Search | "+" → Zoeken (field auto-focused when Zoeken is the opening pane) → type → keyboard Search → result → Toevoegen → Klaar | 7 → **4** | submit-only search, `error.QUERY_TOO_SHORT` under field, `food.search.none` + Snel invoeren; Mealie recipes block as now |
| Describe | "+" → Beschrijven → type → Schat in → confirm step (pushed; Weglaten/Aanpassen per item) → "n toevoegen" (bar) → Klaar | 6 → **5** | `estimate.working` (≤ 30 s, field readable); coach off → opt-in **pushed in the sheet** (not a sheet on a sheet); no model → "Taalmodel koppelen ›" pushes the Taalmodel form **in the add sheet's stack** (kills the 0.6 s sheet swap, Swift:481-490); partial save `estimate.partial`; limit → Snel |
| Quick kcal | "+" → Snel → fields (slot by clock) → Toevoegen → Klaar | 6 → **4** | field errors under the field (food.md §11) |
| Edit / delete | tap an entry (Eten page or slot) → edit sheet (Annuleren · `food.edit.title` · Opslaan) → Opslaan / Verwijderen → action sheet | 2-4 → same | dirty guard on Annuleren and swipe-down (exists, `DismissAttempt`); after delete `food.deleted` under the slot head |

Three breakfast items (S4 ≤ 7): Describe = 5; three recents = 8 (5 with E1). Feedback: result line + success haptic;
the page behind re-reads on dismiss (`FoodAddClosed`). **Rejected:** MacroFactor's Plate (Res §4.4): it changes
`FoodAddStore`'s per-item commit (shared, brief §2); the estimate confirm already is the plate for the AI path.

### F2 Morning check-in (J1, J4; daily, ≤ 10 s)

**Entry:** Vandaag only (the "one prompt" slot, UXR §4.1 priority 1: shown when today is unanswered). No sheet: the
signature `Track` saves on tap (D2) and sheets would add a tap and a dismissal.
1. Unanswered: "Even checken" panel sits in the prompt slot above today's plan items; energy Track 5 steps → tap = save.
2. Spot follow-ups (if open spots) expand **below** the track (never above: D5, no layout shift under the thumb);
   1 tap each.
3. The moment line ("Iets bijzonders? Sauna, alcohol…") **pushes** the journal page in Vandaag's stack (today it
   switches to Dagboek, P9).
4. A proposal caused by the answer arrives at +3 s/+15 s (existing re-reads) and takes the prompt slot *after* the
   panel collapses; it never pushes the track.
- Taps: 2 + scroll → **1-2, no scroll** (S9). Failure reverts + `Niet opgeslagen · Opnieuw` (D3) + error haptic;
  offline: panel hidden; answered: one-line summary, tap re-opens (D5). Undo = tap another step (no deselect, D3).

### F3 See and adjust today's workout (J1; daily)

**Entry:** Vandaag "Vandaag" plan block (the Gepland row becomes the existing `WorkoutRow`, today's item expanded by
default per week-coach §4). No navigation needed for the daily job.
- See: line 1 + 2 (time, title, stair + intensity, minutes) and the why, inline. Tap the row = collapse/expand.
- Mark: the `StatusTrack` (Gepland | Gedaan | Overgeslagen) inline for date ≤ today and no matched activity; 1 tap,
  save-on-tap, revert on failure (D3). Auto-matched: "✓ gedaan" + "Bekijk de training ›" **pushes the workout detail in
  Vandaag's stack** (new pushed route `workout:<id>`; today SVC:117 switches to Trainingen; also fixes P15 in-screen swap).
- Adjust: no edit endpoint for a planned item (ADR 0021), so adjust = the OPEN proposal card under the row or
  "Bespreek het met de coach ›" → chat (F5). No fake edit affordance (no drag, no time picker).
- "Je week ›" (`week.title`) under the block pushes `week` in Vandaag's stack (Week screen as a pushed page; same store).
- Taps: open detail 1 + tab switch → **1 pushed** (S7); mark done 3 + tab switch → **1**.
- States: no accepted plan → block shows `today.plannedNone`/is absent per IA; rest day "▁ Rust"; week load error →
  block silent, rest of Vandaag unaffected (partial); FALLBACK plan hides why (R18).

### F4 Sunday draft and coach proposals (J3, J4; weekly / daily)

**Entry:** Week tab (draft waiting: the "Volgende week staat klaar ›" row selects next week); Vandaag prompt slot
(priority 3: "Je weekvoorstel staat klaar · 7 – 13 dec ›") **pushes `week:next`** in Vandaag's stack, already on
Volgende week; native back returns to Vandaag. `WeekVisible` must also fire for a pushed Week page (C6).
1. Review days (plan cells, strips, meals). 2. Sticky decision bar (D51, Compose; surface to the screen edge):
   "Gooi weg" leading · "Neem dit plan" ink trailing. 3a. Accept: no confirm (not destructive; it is the purpose of the
   page) → `draft.accepted` under the lede + success haptic; Mealie line if pending/failed. 3b. Discard → native action
   sheet (`draft.discardConfirm`, `draft.discardNote.keep|none`), iPad anchored to the verb.
- Proposals (Vandaag max 2, Week under their workout, chat under the message): "Doe maar" outline / "Hou het plan" →
  card replaced in place by `proposal.accepted` / `proposal.kept` (no height jump); 409 → `proposal.closed` + re-read.
  **No undo** (no endpoint); the card's "in plaats van …" line is the preview that makes the decision safe.
- States: GENERATING (spinner glyph + `week.generatingNote` "you can leave", 3 s polling only while visible); FAILED
  (`week.failed` + Probeer opnieuw ink); `NOT_A_DRAFT` → re-read; offline → unreachable; accept fails →
  `action.notSaved` above the bar, bar stays.
- Taps: door 1 → tab switch → accept 3 → **2** (S10); from the Week tab **2** (tab + accept).

### F5 Chat with the coach (J4)

**Entry (fixed):** leading toolbar "Coach" on Vandaag and Week roots, "Bespreek …" on proposal cards and plan rows.
Always **pushed** in the current stack (D34 kept), title `chat.title`; iPad ≥ 1560 the existing dock. Other roots keep
two toolbar items; reach = Vandaag tab + Coach = 2 (S12).
- Opens at the bottom; composer sticky on the keyboard (WCAG 2.4.11); "Stuur" as specified (week-coach §8.1).
- States: loading 3 static message blocks; empty `chat.intro.*` / `chat.empty`; coach off → composer replaced by
  `chat.off` + "Coach aanzetten" → opt-in **pushed** (Annuleren · `optin.title` · Zet aan in the bar; result returns to
  the chat with the composer live); not configured → `chat.notConfigured` + "Taalmodel koppelen ›" opens the Taalmodel
  form as a **contextual form sheet** (§3.3), dismiss returns to the chat; daily limit `chat.limit` in the composer's
  place; send failed → `chat.failed` + Opnieuw under your message + error haptic; offline → history stays if loaded,
  composer shows the unreachable sentence.
- Taps: 2 from Week → **1** from Vandaag/Week roots.

### F6 Weigh-in and weight trend (J5; daily glance, weekly review)

Weighing is **not an app action**: weight comes from the Garmin scale via sync (Personal API is read-only; no manual
entry and never a Garmin write, brief §8). The flow is "step on the scale → see it".
1. Glance: Vandaag weight line (`weight.title`, latest kg, trend sentence, "gewogen 28 nov"). Pull to refresh on
   Vandaag = `fetchNow` (sync), so a fresh weigh-in shows within one pull.
2. Review: tap the line → **pushes "Gewicht"** (`weight.title`, new composed page in `mobile/ui` from existing stores:
   the wide `WeightRow`, the Dagdoel ledger + 8-week history chart, and two doors: `target.paceLink` "Tempo aanpassen"
   and the weight-goal edit). One screen answers "on track?" (S11).
3. Adjust pace/goal: the door opens the coach profile form as a **contextual form sheet** (§3.3), not the Settings
   sheet at a deep path (today SVC:106) → Opslaan closes the sheet, the page re-reads, `profile.saved` inline.
- States: `weight.none` + `weight.scaleHint` (§5); < 3 points no mini; an old weigh-in is dated by the foot line (no
  banner); error: silent on Vandaag, `target.loadError`/unreachable on the page.
- Taps: 1 + ↓↓ (Week foot) → **0** to glance, **1** to review, **3** to change pace (was 5).

### F7 Edit a setting (J8; rare)

Two paths, one grammar:
- **Contextual edit** (the setting belongs to what you are looking at): a single-form sheet opened from the page —
  pace/goal (Gewicht, Dagdoel), Taalmodel (chat/describe not configured), Garmin key (blocked state), coach profile
  (Week "Coachprofiel"). Annuleren · title · Opslaan; saves → closes → page re-reads; dirty guard on Annuleren and swipe.
- **Browse** (gear on every tab root, ⌘,): the Settings sheet (`.large`, Klaar trailing); groups push pages in its
  stack; forms push with Annuleren/Opslaan in the bar (D52, kept). Save-on-tap controls (language, coach on/off,
  checkbox rows) save inline with result line / revert.
- Fixes (P16): server address → pushed form; Kracht rep range → native contextual sheet; the 0.6 s swap → §3.1.
- Taps: language 3 (gear, segment, Klaar) same; pace 5 → 3; Garmin key rotate 3 + Opslaan same.

### F8 First run: Garmin key, model key, calendars (J8; once; the invited athlete's gate, S13)

1. Login (server, user, password) → first-login password if forced (unchanged, native bar + Compose fields).
2. Shell appears. If `GET /api/setup` `show` is true, the **Aan de slag sheet opens once** (parity with the web's offer
   after login; amends week-coach §15 "Offer (web)"). Swipe-down or "Niet meer tonen" closes; Vandaag then shows the
   blocked/prompt state below until done.
3. Rows push the form that does the step **inside the setup sheet**; Opslaan pops back and the row turns "■ klaar"
   (re-read on appear, as specified):
   - Garmin key: `settings-garmin-key` → "Garmin Connect-instellingen" opens Safari (sheet, system) → copy key → back →
     paste (secure field, auto-focused, paste allowed, no AutoFill save) → Opslaan → `garmin.firstSync` offered inline.
   - Taalmodel: Soort preset → Adres → API-sleutel (paste) → Model › native searchable picker → Opslaan; errors on the
     field they name (D52 table).
   - Calendars (ADR 0023, week-coach §11.3): row pushes Koppelingen → "Agenda's gebruiken" → iOS permission alert
     (no pre-screen of ours) → granted: checklist page (defaults ticked) → Opslaan → pop to Koppelingen ON → back →
     row "klaar". Denied: card shows `calendar.device.denied` + "Toegang geven ⧉" (iOS Settings; re-read on
     foreground continues the flow). ICS link: "Agenda toevoegen ›" one row further.
   - Coach aanzetten: pushes the opt-in page in the setup stack (not a second sheet).
   - Mealie token / server (ADMIN): pushed forms as specified.
4. Done: "Klaar" closes; Vandaag re-reads. Nothing in the checklist is required to use the app.
- Blocked outside setup: no key → `blocked.garmin` + "Instellen" (contextual key sheet) on Vandaag/Verloop/Trainingen,
  never an empty verdict; expired/rejected → `garmin.expiredKey` / `garmin.invalidKey` + Instellen. Offline: the form's
  top line (`action.notSaved` / network sentence), the sheet stays.
- Taps to "Garmin key saved": gear-hunt ≥ 3 + no prompt → **2** (row, Opslaan) with the sheet already open.

### Tap summary (iPhone)

| Task | Before | After | UXR |
|---|---|---|---|
| Reach food methods | 2 (Vandaag), more elsewhere | 1 from every root | S1 ✓ |
| Barcode / planned (Vandaag) / 3 items | 6 / 4 / 10-12 | 4 / 1 / 5 | S2 S3 S4 ✓ |
| Check-in | 2 + scroll | 1-2 | S9 ✓ |
| Today's workout detail / mark done | 1 + tab / 3 + tab | 1 / 1 | S7 ✓ |
| Accept Sunday draft | 2-3 | 2 | S10 ✓ |
| Chat | 2 | 1 (Vandaag/Week), 2 elsewhere | S12 ✓ |
| On track? / change pace | 2-3 screens / 5 | 1 screen / 3 | S11 ✓ |
| Cross-tab jumps | 5 | 0 | S8 ✓ |

---

## 2. State matrix (main screens)

"Unreachable" = the shared sentence (`unreachable` + `unreachableHint`, Nl.kt:145) + `retry` "Probeer opnieuw".
Loading appears after 250 ms, static band blocks at final positions, no shimmer (as built).

| Screen | Loading | Empty | Error | Offline / 502 | Stale (refresh failed, data shown) | Blocked / partial |
|---|---|---|---|---|---|---|
| Vandaag | header + band blocks per section | pending night: `adviceFollows` + Nu ophalen; learning: `warmingLine` | per section: food line "—" (`food.row.unavailable` spoken), plan block silent, weight silent | full-page unreachable only when status itself fails | keep data + **stale line** under the header (new word) with Opnieuw | no Garmin key → blocked card (new words); setup open → prompt slot `setup.title` + `setup.progress` ›; coach off → no proposals, no "Bespreek" |
| Eten day | band blocks (food.md §3.3) | `food.lede.start`/`nothing`/`nothingPast` | `food.loadError` + pull | unreachable | stale line | `intakeSource: GARMIN` → `food.garmin.source`; stepper keeps working when one day fails |
| Add sheet | per pane (spinner by Zoek; `estimate.working`) | `food.search.none`, `estimate.empty`, no recent section | pane error lines (food.md §11) | `error.FOOD_SOURCE_UNAVAILABLE` / network sentence in the pane | — (live calls) | coach off / no model: pane opens in that state, no doomed button; camera denied |
| Gewicht (new) | band 96 + chart 132 | `weight.none` + scale hint | `target.loadError` | unreachable | stale line | no goal → no goal sentence/line; target NONE row (food.md §8.3) |
| Week | band blocks (week-coach §2.4) | `week.none` + Maak een weekplan; no calendar `week.noCalendar` | `week.loadError` + pull | unreachable | stale line | GENERATING / FAILED / DRAFT per §5; no Mealie → no meal lines |
| Coach chat | 3 message blocks | `chat.intro.*` / `chat.empty` | `chat.loadError` + Probeer opnieuw | history kept if loaded; composer → unreachable sentence | — | off / not configured / limit replace the composer |
| Verloop, day details | band blocks | `warmingLine`, "nog niet genoeg metingen" (`rowMissing`) | page error + pull | unreachable | stale line | no Garmin key → blocked card |
| Trainingen list / detail | band blocks | (existing empty words) | page error + pull | unreachable | stale line | detail 404 → back + re-read |
| Dagboek / Lichaam | band blocks | existing empty words | page error | unreachable | stale line | save-on-tap failures inline (`notSaved`) |
| Settings / Aan de slag | band blocks (5 rows × 48) | all done: no dismiss row | `settings.loadError` + Probeer opnieuw | `account.unreachable` / `form.unreachable` | — | ENV-managed rows read-only (D52) |

Stale: a failed refresh now replaces data with the error (`Loader` → `Error`); `mobile/ui` keeps the last rendered `Data` per screen and shows the stale line (presentation-only, A3).

---

## 3. Patterns to standardise

### 3.1 Sheets
| Sheet | Detents | Leading | Trailing | Dismiss |
|---|---|---|---|---|
| Settings (browse) | `.large`; iPad form sheet | — | Klaar (semibold) | swipe; blocked while a form is dirty |
| Add food | `.large` (keyboard); docked ≥ 940 | — (scan in content) | Klaar | swipe always (nothing unsaved: adds commit) |
| Contextual form (pace, goal, model, Garmin key, rep range, food edit) | `.large`; iPad form sheet | Annuleren | Opslaan → ProgressView while saving | swipe = Annuleren; dirty → "Wijzigingen weggooien?" action sheet (`DismissAttempt`, exists) |
| Aan de slag | `.large` | — | Klaar | swipe; "Niet meer tonen" in content |
| Opt-in | pushed page in whatever sheet/stack asked; standalone only from a tab root: `.medium` + `.large` (AX: `.large`), grabber visible | Annuleren | Zet aan | swipe = Annuleren |
- One Swift `activeSheet: ShellSheet?` enum replaces the six flags; a request while another sheet is up is queued and
  presented from the first sheet's `onDismiss` (no timers). Medium-detent sheets show the grabber
  (`presentationDragIndicator(.visible)`); `.large`-only sheets do not.
- Pushed steps inside a sheet: back names the pane (as built), commit in `.confirmationAction`, title = fixed word.

### 3.2 Destructive confirms
Native `confirmationDialog`: title = the question naming the thing ("Linzensoep verwijderen?"), message = the
consequence, destructive verb, Annuleren (cancel role). iPad: anchored to the tapped control. Always last on its page,
after a hair rule (D12). **Not** for reversible or low-cost actions: coach off, Weglaten in the estimate, status track,
"Hou het plan", unchecking a calendar. Never a Compose `ConfirmCard` on iOS.

### 3.3 Inline vs modal editing
- **Inline save-on-tap:** single-choice state with one meaning per tap (energy Track, status track, incomplete day,
  language, coach on/off, checkbox rows, proposal verbs, "Gegeten"). Revert + `Niet opgeslagen · Opnieuw` on failure.
- **Form (pushed in a sheet or contextual sheet):** anything with more than one field, free text, or a secret. Commit
  in the bar, never a Compose capsule inside the content on iOS (exception: the add panes' commit capsules, D56).
- Never edit in place inside a list row on iOS (the web may, food.md §6).

### 3.4 Pull to refresh
Every tab root and data page (`CairnPullBox`, kept); Vandaag pull = `fetchNow` (as "Bijgewerkt ↻"), elsewhere
re-read. Not in sheets, forms, panes or the chat. Failure = stale line, data stays.

### 3.5 Result lines, haptics, toasts
Result line directly under the control that caused it (or under the slot head / lede when the cause was a closed
sheet), polite live region, stays for the visit. Success haptic on create/accept, error haptic on failure, none on
navigation. No toasts, snackbars or banners anywhere (C11). Undo lives in the result line, ≥ 44 pt target.

### 3.6 Form validation
Validate on submit, not per keystroke (counters excepted). Client limits first (food.md §11, D52), then the server's
`field` code lands under that field; non-field errors in the form's top line (`action.notSaved`). On error: focus and
VoiceOver go to the first failing field; the message is attached to it. Opslaan is disabled only for an empty required
secret and while saving (D52). Secrets are cleared after every attempt (C8).

### 3.7 Keyboard
- The focused field is never under the keyboard or a sticky bar (WCAG 2.4.11): Compose IME insets +
  bring-into-view; sticky composers sit on the keyboard.
- Auto-focus only single-purpose inputs: search when Zoeken opens, the chat composer when the transcript is empty,
  single-field forms (Garmin key, feed link). Never in multi-field forms (the keyboard hides the context).
- Return key: `.next` between fields, `.search` in search, `.send`-like ⌘Return in chat, `.done` on the last field.
  Decimal pads have no return; the commit is in the bar. Scrolling dismisses the keyboard interactively.
- Hardware keyboard: ⌘S save, Esc cancel, ⌘Return send, ⌘N add food (new), ⌘, settings, ⌘1–5 tabs, ⌘[ back.

---

## 4. Native SwiftUI vs Compose, per flow

The shell owns chrome; Compose owns everything between the bars.

| Flow | SwiftUI (shell) | Compose (content) |
|---|---|---|
| F1 Log | "+" toolbar item + long-press `Menu`, quick actions, add/edit sheets, bars (Klaar, back-with-pane, commit, ProgressView), scanner full-screen cover, delete action sheet, ⌘N | method switch + scan button, panes, amount/estimate steps, result line + Undo, Vandaag "Gegeten" line |
| F2 Check-in | — (Vandaag root bar only) | panel, Track, follow-ups, collapse |
| F3 Workout | push of `workout:<id>` and `week` | `WorkoutRow`, status track, proposal card |
| F4 Draft | push `week:next`, discard action sheet, `WeekVisible` hook | days, sticky decision bar, result lines |
| F5 Chat | push, nav title, leading "Coach" item, opt-in page bar | transcript, composer, states |
| F6 Weight | push `weight`, contextual form sheet | Gewicht page, chart grammar |
| F7 Settings | sheet coordinator, stacks, form bars, dirty guard, confirms, model picker, Safari | pages, fields, inline errors |
| F8 First run | auth gate, setup sheet, iOS calendar permission (EventKit), checklist page bar, iOS Settings link | login fields, checklist rows, forms, calendar section states |

Motion: native push/pop + edge swipe (P15 goes); inline expansions ≤ 200 ms, cross-fade only under Reduce Motion.

## 5. New words (candidates for ADR 0024 §Words; everything else reuses existing keys)
| Key | NL | EN | Where |
|---|---|---|---|
| `undo` | Ongedaan maken | Undo | result line after a 1-tap add |
| `stale.line` | Niet bijgewerkt · laatst {time} | Not updated · last {time} | under a header after a failed refresh |
| `quick.add` / `quick.scan` | Eten toevoegen / Barcode scannen | Add food / Scan barcode | Home Screen quick actions, "+" a11y label, scan button label (also InfoPlist.strings) |
| `blocked.garmin` | Er is nog geen Garmin-sleutel, dus er komen geen gegevens binnen. | There's no Garmin key yet, so no data comes in. | blocked card (+ `setup.open` "Instellen") |
| `weight.scaleHint` | Weeg je op je Garmin-weegschaal; het gewicht komt bij de volgende synchronisatie binnen. | Weigh yourself on your Garmin scale; it arrives with the next sync. | Gewicht empty state |

## 6. Exceptions, ADR touches, web divergence, risks
- **E1 (shared, optional):** 1-tap re-add of a recent item needs a `FoodAddStore` entry point that commits with the
  last amount without opening the amount step. Without it, recents stay 3 taps (S4 still met via Describe).
- **E2 (shared, check):** Undo needs the created entry id from the add commit. If `FoodAddStore` does not surface it,
  fall back to "Aanpassen" in the result line (opens the editor; delete from there).
- ADR touches (architect): week-coach §7 (Gepland row → inline WorkoutRow; doors push, not switch), food.md §2
  (Vandaag "Gegeten"), §15 (app offers setup once after login), D42 (opt-in pushed inside sheets), D53/D34 per IA.
- Web: global add = a header button; undo, stale line, blocked card and pushed doors apply to the web too; quick
  actions, ⌘N and the camera are app-only. Vandaag reorder diverges until the web follows (brief §7).
- Risks: `WeekVisible` / `FoodRowAppeared` hooks must follow pushed copies of Week and Eten (C6); `TabTest`,
  `TodayFoldTest`, `ShellSpikeUITests` need rewriting for pushed doors and toolbar items, not deleting (C4).
