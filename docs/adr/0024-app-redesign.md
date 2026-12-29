# ADR 0024: App redesign (iPhone and iPad structure, navigation and components)

- Status: accepted (2026-11-29; the user asked for a UI/UX redesign and its implementation of the iPhone/iPad app,
  done autonomously overnight, every assumption and trade-off documented; brief `docs/redesign/00-brief.md`)
- Builds on ADR 0012 (native client: SwiftUI shell + Compose content), ADR 0019 (words), ADR 0020, ADR 0021 (week
  planner, R32 every setting in the app), ADR 0022 (food log), ADR 0023 (phone calendars), design v4 "Steen en inkt".
- Design: `docs/redesign.md`. Decisions with reasons: `docs/redesign/03-decisions.md` (R1–R25).
- Scope: the app only (`mobile/ui`, `mobile/iosApp`). The web follows in a later deliverable (`docs/redesign.md` §13).

## Context
The app grew from a Garmin dashboard into a coach: food several times a day, a daily plan and check-in, a weight goal,
a weekly plan with calendar and meals. Its structure still followed the dashboard: Vandaag led with three Garmin
answers, food sat two levels deep, weight lived at the foot of Week, five doors switched tabs and lost the back stack,
Settings held about 18 pages in one sheet, and 27 bespoke components did the work of about 15
(`docs/redesign/01-inventory.md` §5). The architecture, the API, the stores and the words were sound and stay.

## 1. Decision
> Items 1 and 2 (tabs, toolbar) and the iPad toolbar rulings of §4.1 are superseded by **§4.2** (2026-11-30): tabs
> Vandaag · Coach · Eten · Week · Verloop, toolbar `[Instellingen] [+]`, Trainingen a segment of Verloop.

1. **Tabs:** Vandaag · Eten · Week · Trainingen · Verloop. Dagboek, Wat werkt, Coach and Instellingen are never iPhone
   tabs (R1).
2. **Toolbar on every tab root:** Coach · Instellingen (`gearshape`) · `+` (food add sheet), each a labelled item;
   `.inlineLarge` system-font titles on an opaque `bg` bar (R2, R3).
3. **Navigation:** no tab switch that carries a selection; only Vandaag's Eten and Week summary rows switch to that
   tab's root. Every other door pushes in the current stack. Native back everywhere; in-screen swaps become routes
   (R4, R7).
4. **Sheets and forms:** one sheet at a time through one `activeSheet` enum. Settings forms open as contextual form
   sheets from tab stacks and push inside a sheet; read pages push anywhere (R5, R6).
5. **Vandaag:** date · verdict · today's plan (collapsed workout + planned meal with inline "Gegeten") · Eten │ Gewicht
   readouts · one prompt slot (missing key → check-in → one proposal → Sunday draft → Aan de slag) (R12–R15).
6. **Weight:** a Gewicht page composed from existing parts (R16).
7. **Settings root:** [Aan de slag] · Account · Coach · Koppelingen (Garmin-sleutel, Agenda's, Mealie) · Gegevens ·
   Taal · Beheer (admin) · Over; max depth 3 (R8).
8. **Visual system:** v4 unchanged; Material 3 is the engine behind the v4 tokens (full `ColorScheme`, 15-slot
   `Typography` from the scaled roles, `Shapes`; ripple off, no tonal tint, 44 pt targets, `outline = edge`); the
   look-alike components consolidate into one set (R17–R19).
9. **Phone calendars** (ADR 0023) are built in Koppelingen › Agenda's (R23).
10. **Order:** theme/components → shell navigation → screens → phone calendars, build and tests after each (R25).

## 2. Rules this ADR amends

| Rule | Was | Now |
|---|---|---|
| ADR 0021 R3 + D33 (tab set and order) | Vandaag · Week · Verloop · Trainingen · Dagboek | Vandaag · Coach · Eten · Week · Verloop (§4.2); ⌘1–5 follow; Trainingen is a segment of Verloop; Dagboek is pushed (iPad: sidebar-only item, optional) |
| D34 (chat placement) | pushed from the Week eyebrow or a proposal | the Coach tab (§4.2); every other door switches to it; never a sheet |
| ADR 0022 §8 + D53 (Eten placement) | pushed from a Vandaag row; no tab | Eten is a tab; the Vandaag readout switches to it; `+` opens the add sheet from every root |
| D40 + D54 + `TodayFoldTest` ("the fold does not move"; Eten = fourth Fits row) | three answer words above the tab bar | the fold pins stair word, plan row, both readout values and the prompt header; answers move below; Eten leaves the Fits list; D39 "never above the check-in" kept |
| week-coach §7 (Gepland row) | a row; tap switches to Week | collapsed `WorkoutRow` with status inline; the activity pushes `workout:<id>`; "Je week ›" switches to the Week root |
| food.md §2 (Vandaag food row) | Fits list row | `Readout` + inline "Gegeten" for the current slot's planned meal; result line offers "Aanpassen" (no undo, D3 kept) |
| ADR 0021 §7 + week-coach §12 + D46 (weight placement) | Week foot + Presteren card | Vandaag Gewicht readout + Gewicht page; Presteren card stays; leaves the Week foot. D46's look is kept |
| ADR 0021 A1 + D43 (settings sub-pages only in the sheet stack; one "Week en coach" group) | sheet only; groups Taal · Gegevens · Week en coach · Server · Account · Garmin-sleutel · Over | root regrouped (§1.7); read pages push in any stack; forms are contextual sheets outside the Settings sheet |
| D52 (form grammar) | each form pushed in the sheet's stack | unchanged inside a sheet; outside a sheet the same bar grammar in a contextual form sheet; the rep range and the server address become form pages (no Compose sheet, no inline edit) |
| D42 (opt-in) | sheet, also over the food sheet | a sheet from a tab stack; a push inside any sheet (one sheet at a time) |
| D49 (Week empty-calendar line, profile/Koppelingen doors) | open the Settings sheet | push Agenda's / the coach page in the Week stack; a door about Mealie (the failed Mealie sync line, the doors item when its preview is `week.noMealie`) opens the Mealie page instead (step-B review) |
| D9 / D33 (Wat werkt doors on Vandaag) | generic Wat werkt and In Verloop doors | removed from Vandaag; Wat werkt via Bij jou gezien and Verloop; Verloop is a tab |
| D56 (barcode lives in the search field) | scan in Zoeken only | also a 44 pt scan button at the end of the method row on every pane |
| ADR 0023 §7 + week-coach §11.3 (path) | Instellingen › Week en coach › Koppelingen | Instellingen › Koppelingen › Agenda's (own page); §11.3.3: the CALENDAR setup step pushes Agenda's |
| week-coach §15 (setup offer, app) | a Settings row only | an Aan de slag card in Vandaag's prompt slot (priority 5); no auto-opened sheet; the web keeps its after-login offer |
| system.md §9 + D19–D21 (shell) | tab roots hide the bar, Compose headers, gear drawn in Compose, invisible shortcut buttons | native `.inlineLarge` bar on roots, toolbar trio, `.commands` (⌘1–5, ⌘N, ⌘J, ⌘R, ⌘,); ⌘[ (back) stays a hidden keyboard shortcut — no "back" word is added for a menu title (step-B review) |
| system.md §3 (type) | 25 roles, M3 typography with unscaled defaults | fewer roles; every M3 slot built from the scaled roles; display roles cap at AX3 |
| system.md §2.4 / §4 (controls, fold) | control borders in `hair` in places; fold = three answers | control borders in `edge` (`outline`); `hair` decoration only; fold per this table's D40 row |
| system.md §5 (placement per screen) | Vandaag, Week, Settings as built | `docs/redesign.md` §8 |
| D23 (domain switcher) | `Picker("")` without a label | labelled `domain.pickerLabel` (§6) |

Unchanged: v4 tokens and chart grammar, D1–D5 check-in, D6 one ink button per screen, D12 destructive last + native
confirm, D63 no valence, R32 every setting in the app, secrets rules, no Garmin writes.

## 3. Exceptions to "shared untouched" (brief §2)
- **X1:** the ADR 0023 app client in `mobile/shared`: `CalendarFeed` gains `kind`, `stale`, `installId`; the API gets
  `PUT`/`DELETE .../calendar/devices/{installId}` with a store entry; `AppSettings` keeps the `installId`. The contract
  is ADR 0023's, unchanged.
- **X2:** the ADR 0023 §8 words dictionary + its parity test (frozen rows, copied verbatim).
- The §6 words live in `mobile/ui` with their own parity test, so they need no shared change.

## 4. Tests that change (rewritten, never deleted)
- `TabTest`: NL Vandaag · Coach · Eten · Week · Verloop (§4.2; was Vandaag · Eten · Week · Trainingen · Verloop); `food`
  and `coach` parse to their tabs; `workouts`, `journal`, `insights`, `settings` parse to no tab.
- `TodayFoldTest`: the four answers of §2 (D40 row) after re-measuring the `.inlineLarge` bar and top inset.
- `TypeInstancesTest`: the reduced roles; new: every M3 slot larger at AX5 than at the default size.
- `ShellSpikeUITests`: new tab indices; edge swipe on the workout detail and a food step.
- New: `TargetSizeTest`, `LabelsTest`; the §6 words parity test.

### 4.1 Rulings during implementation (lead)
- **iPad toolbar (step-B review):** on regular width the toolbar trio must be visible, never in the system "•••"
  overflow: no `ToolbarSpacer` there, items in the order `+` · Coach · Instellingen; the iPad branches of
  `ShellSpikeUITests` assert all three and are run on an iPad simulator. (Since §4.2: `+` · Instellingen.)
- **Commands vs sheets:** a command (⌘N, ⌘,, ⌘J, ⌘1–5) never dismisses a dirty form sheet: with `formDirty` it is
  ignored; with a clean sheet it queues behind the dismissal (the coordinator waits until the old sheet is gone).
- **Keyboard:** the bottom clearance never includes the IME inset (the root `imePadding` already shrinks the
  viewport), so no screen gets a double keyboard gap.

- **Check-in above the fold (step-C1 review):** the check-in's energy track (not only its header) must sit above the
  tab bar on iPhone 17 and SE when the check-in holds the prompt slot (§4.2, S9 "no scroll"). The short-screen rule
  applies whenever the track would not fit: drop the deck sentence first, then the readout charts. `TodayFoldTest`
  asserts the track's bottom ≤ tab bar top − 8. *(2026-12-16: §4.3 brought this rule back; the full order, with the
  reason line before the deck sentence, is `docs/design/v5/system.md` §13.4.)*
- **Accepted deviations (step C2):** (a) iPad: the trio is ONE toolbar item holding three labelled buttons
  (`+` · Coach · Instellingen; since §4.2 `+` · Instellingen) because iPadOS 26 folds separate items into "•••"; inside it `+` is a Button with the
  food methods as a context menu. (b) SE: a measured third short-screen step (readout lines dropped, tighter spacing,
  44 pt track), never at AX sizes — the real SE tab bar top is 584 pt. (c) One scan button, in the add sheet's method
  row (the D56 row's "also" is replaced: none beside the search field).
- **One ink action (D6):** while the verdict shows its pending "Nu ophalen", the prompt card's action is Secondary.
- **Pace save notice:** a form sheet dismissed after a successful save keeps the page's "Opgeslagen." notice.
- **API-key fields (security, pre-existing):** Compose 1.12 infers `ContentType.Password` from the password keyboard
  for every secret field (this predates the redesign). Deferred to the user: check on a device whether iOS offers to
  save the key; if it does, non-credential secrets switch to a non-secure ASCII keyboard with masking.

### 4.2 The coach is the heart (user 2026-11-30: the coach should be more prominent, the heart of the application)
Supersedes R1's tab set, §6.2's toolbar trio and D34. Step 1 of two (step 2, the daily coach note at the top of
Vandaag, needs a server change and its own ADR).
1. **Tabs:** Vandaag · Coach · Eten · Week · Verloop (`nav.today`, `chat.title`, `food.title`, `nav.week`,
   `nav.days`); symbols keep theirs, Coach `bubble.left.and.text.bubble.right`. ⌘1–5 follow this order. Launch still
   lands on Vandaag. iPad Nice: the same five; Trainingen, Dagboek, Wat werkt, Instellingen stay reachable (Trainingen
   as a sidebar-only item is allowed).
2. **Coach tab root:** the chat (`CoachChatScreen` and the shared `ChatStore`, unchanged behaviour incl. R37's
   opening), title "Coach" (`.inlineLarge`), toolbar `[Instellingen] [+]`. One conversation: every coach door
   (proposal "Bespreek het met de coach", the Week door, the Vandaag line, ⌘ shortcut) switches to the Coach tab
   instead of pushing a second chat; a pushed `coach` route that remains for compatibility selects the tab.
   Re-selecting the tab re-reads the messages only: R37's opening is tried at most once per app session (a failed
   opening waits for the next launch, or the person simply starts), never once per tab switch (§4.2 review). A
   focus request from a door is dropped when the composer is not shown (coach off, not configured, limit), so the
   keyboard never pops up later unasked.
3. **Toolbar:** the Coach item leaves every root: `[Instellingen] [+]` (iPad: the one item holds `+` · Instellingen).
4. **Trainingen in Verloop:** the Verloop root gets a segmented control at the top (`GcSegmented`, style as the
   existing domain switcher): `verloop.overview` (Overzicht) | `nav.workouts` (Trainingen). Overzicht is today's
   Verloop root, Trainingen today's Trainingen root (Kracht row, filters, list, Voor je lichaam), each with its own
   scroll position; the choice is remembered for the session. Every route that opened the Trainingen tab
   (`workout:<id>` from Week, Vandaag's doors, Kracht) pushes in the current stack as before or selects Verloop ›
   Trainingen; nothing becomes unreachable.
5. **Vandaag coach line:** directly under the prompt slot, one row "Vraag je coach" (`chat.placeholderShort`) styled
   as a quiet field (not a button capsule; D6 keeps one ink action) that switches to the Coach tab and focuses the
   composer. It does not move the fold (TodayFoldTest unchanged: it sits below the prompt). Accepted: while the
   check-in holds the slot on an iPhone, the line is below the fold; the Coach tab itself is the always-visible door,
   and step 2 (the daily coach note) brings the coach to the top of Vandaag.
   **Amended 2026-12-17 (BL-265, owner):** the row is now the first row of the doors card, a plain row like the ones under it; its old
   place, the last row of the check-in card, is taken by "Er doet iets pijn". It opens what it opened. Design: `docs/design/v5/system.md`
   §13.1 (row 9) and §13.2.

### 4.3 The check-in through the coach (user 2026-11-30: the "how do you feel" check-in is very large on the dashboard; with the coach it can be a question whose answer the coach fills in)
Supersedes the "check-in above the fold" ruling of §4.1 and its `TodayFoldTest` energy-track assertion; applies to the
web's Vandaag too (both clients).
**Amended 2026-12-16 (owner's yes to "check in with one tap", `docs/design/ux/2026-12-16-vandaag.md` question 2): items 1, 3 and
4 are replaced by the text below.** The compact card (no controls, a Primary "Vertel het de coach", "Zelf invullen") is gone. What the
owner objected to on 2026-11-30 was the size; the open card is 25 px taller than the compact one (36 with sore spots, web mock).
1. While the check-in holds the prompt slot the five energy words **stand open**, nothing pre-selected, a tap saves (v4 D2). Sore
   spots that are due stay behind one link in the card until it is tapped. The card has **no Primary in any state**.
   `checkin.askCoach` is a quiet link at the right end of the title row, drawn only when the coach can be asked. All states and
   their words: `docs/design/v5/system.md` §13.5.
2. `checkin.askCoach` switches to the Coach tab (web: /coach) and asks the server to open a check-in turn (ADR 0025
   ruling A10); the coach asks the questions in words and prepares a CHECKIN card the person taps.
3. Fold: the five words end ≥ 8 pt above the tab bar (`TodayFoldTest` asserts the energy track, as §4.1 once did). What
   gives way first: `docs/design/v5/system.md` §13.4.
4. Words (both clients; verbatim + parity; `{n}` and `{answer}` are filled in by the client; 2026-12-17: the words of BL-263 and BL-264):

| Key | NL | EN |
|---|---|---|
| checkin.askCoach | Vertel het de coach | Tell the coach |
| checkin.counts | Telt mee in je advies | Counts towards your advice |
| checkin.provisional | Geeft een voorlopig advies | Gives a provisional advice |
| checkin.saved | Opgeslagen · telt mee in je advies | Saved · counts towards your advice |
| checkin.savedProvisional | Opgeslagen · je advies is voorlopig | Saved · your advice is provisional |
| checkin.savedShort | Opgeslagen | Saved |
| checkin.moreSpot | Nog 1 zere plek | 1 more sore spot |
| checkin.moreSpots | Nog {n} zere plekken | {n} more sore spots |
| checkin.allSpots | Alle plekken sinds gisteren | All spots since yesterday |
| checkin.allOnce | Eén tik voor alle {n} | One tap for all {n} |
| checkin.allSaved | Alle {n} opgeslagen | All {n} saved |
| checkin.allFailedOne | Bij 1 plek niet opgeslagen | 1 spot was not saved |
| checkin.allFailed | Bij {n} plekken niet opgeslagen | {n} spots were not saved |
| checkin.failed | ‘{answer}’ is niet opgeslagen | ‘{answer}’ was not saved |
| checkin.failedOffline | ‘{answer}’ is niet opgeslagen: geen verbinding | ‘{answer}’ was not saved: no connection |
| checkin.refused | Deze plek staat niet meer open, je antwoord is niet opgeslagen. | This spot is no longer open, your answer was not saved. |
| checkin.alsoToday | Je antwoord geldt ook op Vandaag. | Your answer counts on Today too. |
| checkin.tapOther | Tik een ander om het te wijzigen. | Tap another to change it. |

### 4.4 Dagboek in Verloop (user 2026-11-30: Dagboek "terug", then "Wat zou jij doen?" — lead's call)
1. Verloop's segmented control becomes **Overzicht · Trainingen · Dagboek** (`verloop.overview`, `nav.workouts`,
   the existing Dagboek title word); Dagboek = today's Dagboek root (journal, body log, moments), each segment keeps
   its own scroll, the choice is remembered for the session. The tab bar stays five (no iOS "More").
2. Every door that pushed Dagboek (check-in link, Vandaag doors, ⌘J, coach links `journal`) now selects Verloop ›
   Dagboek instead (the same rule as `workouts` → Verloop › Trainingen); nothing becomes unreachable.
3. Revisit after a few days of use; a sixth tab or Dagboek replacing a tab stays possible.
4. The web follows with the rest of §5's web divergence.
- **API-key fields (closes the §4.1 deferral):** the user did not see iOS offer to save a key in Passwords
  (2026-11-30); no change.

### 4.5 Vandaag by goal (lead, 2026-12-02; persona backlog B6, ruling R-5; user: "Yes")
Amends the Vandaag hierarchy of §1 and `docs/redesign.md` §8 as designed in `docs/design/v4/today-goal.md` (D78,
binding): (1) one order rule from the weight direction (ADR 0022 F23): LOSE or GAIN puts Eten and Gewicht right after
the date line and the coach note, before the verdict; HOLD or not chosen keeps today's order; the date line and the
coach note stay on top for everyone; the order switches only at scroll 0 and the device remembers the last direction it
saw. (2) The three answers, "Bij jou gezien" and "Alle cijfers en de methode" (web also "Wat werkt") sit behind one
disclosure row at the end of Vandaag, closed by default for everyone, the person's choice remembered on the device;
the verdict, its because-line and "Gereedheid ›" stay visible. (3) In goal order the Gewicht readout's first line is the
goal line (`today.goal.toGo` / `today.goal.reached`, from the latest weigh-in, the number the tile shows (owner
2026-12-12; was the 7-day average); a goal on the far side of the chosen direction counts as reached); no pace
comparison, no projection, no colour; HOLD shows none.
(4) The fold keeps the same four items above it in both orders (`TodayFoldTest` measures it); spoken order follows the
visual order. (5) The web adopts the app's order and the disclosure. No REST change. Words (both clients, verbatim +
a parity test):

| Key | NL | EN |
|---|---|---|
| today.goal.toGo | nog {kg} kg tot {goal} kg | {kg} kg to go to {goal} kg |
| today.goal.reached | streefgewicht bereikt | goal weight reached |
| today.more | Training, herstel en slaap | Training, recovery and sleep |
| today.more.sub | De cijfers achter je advies | The numbers behind your advice |

**Amendment V5-2 (owner 2026-12-08, decision O2; `docs/design/v5/audit-2026-12-08.md`, `docs/design/v5/system.md`
§13).** It replaces point (1) above and `today-goal.md` §1 goal order:
- **The verdict comes first for everyone.** The day hero sits directly under the date line, in both orders.
- **The weight direction now moves only the Eten │ Gewicht tiles:**
  - with LOSE or GAIN they sit directly under the hero, before the plan;
  - with HOLD or no direction they sit after the plan.

  The scroll-0 switch rule and the remembered direction still apply to that move.
- **The coach note leaves the top.** On a phone it sits below the Even checken card (ADR 0027 §6, amendment N7). On a
  wide layout it is the first item of the right column.
- **The order below Even checken** is the why card ("Vooral door …" plus Past / Liever niet), then Je lijf (open spots
  plus "Er doet iets pijn"), then the doors card ending in the disclosure row of point (2). Point (2) stays; its
  content opens as rows in one card. *(2026-12-17, BL-265: "Er doet iets pijn" is a row of the check-in card; Je lijf shows only with an
  open spot; the doors card begins with "Vraag je coach".)*
- **At large text the check-in card comes directly under the hero** (2026-12-17, BL-210, owner), in both orders;
  `docs/design/v5/system.md` §13.1.
- **Point (4) still holds:** `TodayFoldTest` measures the fold in both orders, and its order assertions are rewritten
  to the new order, never deleted.
- **Point (5) still holds.** No REST change.

### 4.6 The caution on a check-in morning (architect, 2026-12-04; owner decision 2026-12-05; backlog batch 8, open from batch 5; design D90)
*(2026-12-16: still in force. The check-in's Primary below is now the row of five words (§4.3), and the fold steps have new numbers,
`docs/design/v5/system.md` §13.4; the deck sentence still moves under "Even checken" when the words would not fit.)*
**Owner decision (2026-12-05): R12 stays as it is; no app change.** On a check-in morning the caution keeps its place
under "Even checken". Measured in batch 8 (`TodayFoldTest`, scenario `behind-normal` with the check-in open; mobile
hand-back `.claude/handbacks/mobile-implementer-a6e69c35b82b16be2.md`): with the caution kept in the headline the
check-in's Primary ends at 681 pt on the iPhone SE (limit 576) and at 1037 pt on the iPhone 17 with the note (limit
783); today it fits (576 and 773). Item 2 below fired; the owner chose the Primary above the fold over lead and caution
together. Item 1 is withdrawn and kept below only as the measured alternative. Facts (app,
`mobile/ui/.../screens/today/TodayScreen.kt`): a short screen starts at step 2 (`:376`, `:383`; `DECK_FOLD` 620 pt,
`:267`), and a step is added while the check-in's Primary ends lower than the tab bar top − 8 (`:388-395`); sentence 2
(the deck) stays in the headline only at step 0 (`:405`, `deck = wide || level < 1`; drawn at `:563-564`) and is drawn
under the prompt slot from step 1 (`:489`). Under a BEHIND lead with a NORMAL or GO call, sentence 1 names the far-off
metric and sentence 2 is the caution (ADR 0014 S8c; `shared/.../text/StatusText.kt:221-226`, `:295`). So on an iPhone SE
(always short) and on any phone whose check-in costs a step, "Je HRV ligt vandaag flink onder je normaal." stands alone
and "Je kunt gewoon trainen; houd het rustig als het zwaar voelt." sits under "Even checken".
1. **(Withdrawn by the owner decision above; the measured alternative.) When sentence 2 is the S8c.3 caution, the deck never drops.** Both sentences stay in the headline at every step;
   the steps that make room are the readout charts and gaps (2) and compact (3). Model:
   `VerdictModel.cautionDeck`, true exactly when `sentence2` returned the S8c.3 caution (the branch at
   `StatusText.kt:295`); `TodayScreen.kt:405` keeps the deck when it is true and `:489` draws nothing then. Every other
   day keeps R12 unchanged. Wide (`:401`, deck always in the headline) is unchanged.
2. **The fold rule stays.** §4.3.3 (the compact check-in's Primary above the tab bar, `TodayFoldTest`) is measured for
   the check-in morning of item 5 on the iPhone 17 (with the three-line note) and the iPhone SE (without the note;
   ruling N2 of ADR 0027 §6 waives the SE with the note). If the Primary then ends lower than tab bar top − 8 on one of
   those, the builder stops and reports the numbers: lead and caution together versus the Primary above the fold is an
   owner decision, not guessed.
3. **Spoken:** unchanged; the headline's one spoken sentence holds both (`contentDescription = v.spoken`, `:568`); the
   copy under the slot was already hidden from VoiceOver (`:489`).
4. **Web: not affected.** Its `h1` always holds sentence 1 and sentence 2 (`frontend/components/status/VerdictHeader.tsx:195-198`,
   `.v4-s1` and `.v3-act` both `display: block`, `status.css:50-51`), and the check-in sits after the verdict in
   `.v3-lower` (`TodayView.tsx:241-251`); the web has no fold step.
5. **Fixture (owner-visible state).** `tools/fixtures/behind-normal` already is a check-in morning: call NORMAL, lead
   RECOVERY BEHIND, HRV far off, check-in not done (`behind-normal/GET_status.json:22`), no planned session (the
   no-plan caution). New scenario `behind-note`: the same plus a READY three-line morning note (the owner's coach is
   on; on an iPhone 17 the note is what makes the check-in cost a step). The app's jvm double `BehindNormal`
   (`ui/src/jvmTest/.../snapshot/BehindNormal.kt:24-50`) derives from `adr-t1-good-day.json`, whose check-in is done
   (`:84`): it gains a check-in-open variant. Before and after are shown from these in the design review.

### 4.7 Tabs follow the functions (architect, 2026-12-05; ADR 0033 §3.3)
§4.2's tab set becomes Vandaag · Coach · [Eten] · [Week] · Verloop: Eten and Week are hidden when the person turns that
function off (Instellingen › Functies); the Coach tab always stays. ⌘1-n follow the visible tabs in that order. With
Eten off the `+` and its long press are hidden too. The shell reads `GET /api/functions` before drawing its tabs and
keeps the last known set while it loads (first launch: all five).

## 5. Consequences
- Daily jobs get faster (food add 2 → 1 tap from every root, barcode 5 → 3, planned meal 3 → 1, chat 2 → 1, weight
  visible without a scroll); five episodic paths get one tap slower (`docs/redesign.md` §6.7).
- The web diverges until it follows: tab set and ⌘1–5 parity, Vandaag order, Gewicht page, Settings grouping, first
  run (`docs/redesign.md` §13). The words in §6 are app-only until the web needs them.
- One sheet at a time keeps `FormRegistry` (one active form) correct without a shared change.
- Material 3 adoption is theme-level; a future Android target reuses the theme and components but needs its own
  chrome (`docs/redesign.md` §9.3).

## 6. Words (app-only, NL + EN; glossary `docs/design/glossary-nl.md`; the app copies them verbatim + a parity test)
`{label}` is the stepper's field label as shown. Every other UI text in the redesign reuses an existing key
(`docs/redesign.md` §11.2).
D81 amendment (2026-12-02, `docs/design/v4/polish-b1.md` §1 S8): sleep words name the sleep, not the night;
`today.nightNoTime` says "Je slaap" / "Your sleep" (key name unchanged; the web's `status.because.pendingNoTime` follows).

| Key | NL | EN |
|---|---|---|
| settings.adminGroup | Beheer | Admin |
| stepper.decrease | {label} verlagen | {label}, decrease |
| stepper.increase | {label} verhogen | {label}, increase |
| domain.pickerLabel | Onderdeel | Section |
| today.noKey | Nog geen Garmin-sleutel: vul de jouwe in bij Instellingen. | No Garmin key yet: enter yours in Settings. |
| today.nightNoTime | Je slaap komt hier binnen zodra je horloge hem naar Garmin Connect stuurt. | Your sleep arrives here once your watch sends it to Garmin Connect. |
| verloop.overview | Overzicht | Overview |
| disclosure.expanded | uitgeklapt | expanded |
| disclosure.collapsed | ingeklapt | collapsed |
