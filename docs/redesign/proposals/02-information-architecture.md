# Proposal 02: information architecture (iPhone + iPad)

Author: information architect, 2026-11-29. Inputs: `00-brief.md` (binding), `01-inventory.md` (§2 checklist, §3
frequency, §5 problems P1-P22), `02-research.md`, `GarminCoachApp.swift` (Swift), `ScreenViewController.kt` (SVC).
Scope: where things live and how you get there. Screen composition (order inside Vandaag, card styles) belongs to the
screen proposals; I state only the IA-level priority. Presentation layer only: no store, API or word-row change.

## 1. Principles

1. **Tabs follow the job's rhythm, not the data source.** Several times a day (eat), every morning (today), weekly
   (plan), per session (workouts), slow patterns (over time). Inputs live next to where they are asked for.
2. **One grammar for moving around.** A detail is *pushed* in the current stack. A scoped task with Cancel/Save, or
   with Klaar, is a *sheet*. A tab switch happens only when you tap a tab, or when you tap a Vandaag summary row
   whose subject *is* a tab (Eten, Week). That switch lands on that tab's root and never carries a selection. No
   other cross-tab jumps (fixes P9).
3. **Routes are stack-agnostic.** Every Compose route, including the `settings-*` pages and forms, can be pushed in
   any stack. So "change your pace" pushes the profile form where you are. It does not close a sheet and open
   Settings (fixes P6, P11; removes the 0.6 s sheet-swap timer, Swift:481-490).
4. **The same three toolbar items on every tab root**, in the native bar (tab roots show a native large title, see
   inventory §6.2 `LargeTitle` → P): `+` (Eten toevoegen), Coach, Instellingen (fixes P13, P18; WCAG 3.2.6
   consistent help).
5. **Settings holds what you set once. What you tune while using the app lives in context and is also reachable
   from Settings** (HIG Settings: "put task-specific options in the screen they affect").

## 2. Navigation model

### 2.1 Tab bar (iPhone; iPad when the sidebar is collapsed): five tabs, every label is an existing word

| # | Tab (NL / EN) | Key | Word source | SF Symbol | Root shows (IA-level) | Why a tab |
|---|---|---|---|---|---|---|
| 1 | Vandaag / Today | `today` | `nav.today` | `sun.horizon` (or keep `mountain.2`) | First read: verdict word + what to do today (Gepland, proposals), then Eten row (kcal left), Gewicht row, check-in "Even checken" (energy, spots, moment, **Dagboek ›**, **Plek toevoegen ›**), the three answers (→ domain pages), Fits list, Bij jou gezien, doors. While setup steps are open: an "Aan de slag" card on top | Daily (J1, J4, J5) |
| 2 | Eten / Food | `food` | `food.title` | `fork.knife` | Food day page as today (`FoodDayScreen`): lede, meter, slots, Garmin items, ‹ › day stepper, "Eten toevoegen", Dagdoel › | Several times a day (J2). D53 rejected a tab only because of the 5-tab limit |
| 3 | Week / Week | `week` | `nav.week` | `calendar` | Plan (lede, days, proposals, draft bar, Deze/Volgende week), then "Wat de coach van je weet ›" (coach profile, canonical home), the empty-calendar line "Geen agenda gekoppeld · Koppelingen ›" (pushes, no sheet) | Weekly plan cycle + daily glance (J3) |
| 4 | Trainingen / Workouts | `workouts` | `nav.workouts` | `figure.run` (or keep) | Kracht row on top, the list by week (filter, paging), Voor je lichaam | Per session, 3-5×/week (J6, J7) |
| 5 | Verloop / Over time | `days` | `nav.days` | `chart.line.uptrend.xyaxis` | Slopes, Per week, Per dag, plus sections that link to the insight pages: Presteren · Herstel · Slaap (domain pages), Fitter of voorzichtig, Alle cijfers, **Wat werkt** (canonical home) | Weekly reading (J6). Oura's "trends by horizon" |

Leaves the tab bar: **Dagboek** (episodic; it moves next to the check-in on Vandaag that already feeds it, P5).
Never tabs: Coach chat, Wat werkt, Instellingen. ⌘1-5 follow the new order.

### 2.2 Toolbar on every tab root (trailing, native glass group)

| Item | Look | Tap | Long-press / ⌘ |
|---|---|---|---|
| Eten toevoegen (`food.add`) | `plus` | Opens the **food add sheet** for today (from Eten on another day: that day). 1 tap from any root, was 2 from Vandaag | `Menu(primaryAction:)`: Scan barcode (`food.scan`), Dagboek, Plek toevoegen. All three also exist in content, so the menu is an accelerator, never the only path. ⌘N |
| Coach (`chat.title`) | `bubble.left.and.text.bubble.right` | **Pushes** the chat in the current stack (back returns where you were, D34's reason kept) | ⌘J (proposed) |
| Instellingen (`nav.settings`) | `gearshape` | iPhone: Settings **sheet** (.large). iPad with sidebar: selects the Settings sidebar item | ⌘, |

Pushed pages show the native back button + title only. Exceptions in context: the domain switcher (D23) and the form
bars.

### 2.3 Push vs sheet vs dialog

| Presentation | What |
|---|---|
| **Push** (current stack) | Every detail: domain pages, Alle cijfers, Fitter of voorzichtig, spot page, exercise, Wat werkt, day details, **workout detail (new route, replaces the in-screen swap, P15)**, Kracht + exercise, Dagboek (+ Lichaam), Dagdoel, coach chat, coach page, profile form, fixed session, Taalmodel form + model list, Koppelingen pages and forms when opened in context |
| **Sheet** | Food add (.medium/.large, Klaar, its own step stack: amount, recipe, estimate, **and now the Taalmodel form when the model is missing**), food entry editor, coach opt-in (.medium), Settings (iPhone), Kracht rep range (**native sheet instead of the Compose-drawn one**, P16), Safari (Garmin token page only) |
| **Full screen** | VisionKit barcode scanner (unchanged) |
| **Dialog** | `confirmationDialog` for every destructive verb and for discarding a form (unchanged, D52) |

One sheet at a time (HIG). A sheet never opens another sheet type except the opt-in over the food sheet (unchanged).

### 2.4 Where the named areas live

| Area | Home | Other entrances (all pushes) |
|---|---|---|
| Coach chat | Toolbar on every tab root | Proposal card "Bespreek…", chat links on the Coach page; iPad sidebar item |
| Food log | Eten tab | Vandaag Eten row (switches tab), toolbar `+` (sheet) |
| Weight | Vandaag Gewicht row (`WeightRow`, moved from the Week foot) → Presteren page (weight card) | Verloop › Presteren |
| Check-in | Vandaag "Even checken" | Dagboek (history), toolbar menu |
| Week plan | Week tab | Vandaag Gepland row: inline `WorkoutRow` disclosure (why, Gedaan/Overgeslagen) + "Nog N voorstellen ›" / draft door (switch to Week root) |
| Workouts / strength | Trainingen tab | Vandaag Kracht door, Week workout row → workout detail pushed in Week |
| Sleep, HRV, readiness, Presteren | Verloop sections → domain pages (switcher D23), Alle cijfers (readiness, HRV, the method) | Vandaag answers (one tap from the summary, research §2) |
| Sync status | Vandaag top line "Bijgewerkt 07:12 ↻" + pull to refresh | Settings › Garmin-sleutel page (last fetched, Nu ophalen); ⌘R |
| Settings | Toolbar (iPhone sheet) / sidebar (iPad) | Context forms pushed in place (§4) |

### 2.5 iPad (`.sidebarAdaptable`, ≤ 2 levels, HIG Sidebars)

Sidebar: the five tabs, then four **sidebar-only** items (`Tab(...).tabPlacement(.sidebarOnly)`, iOS 18+):
**Dagboek, Wat werkt, Coach, Instellingen**. No section header, so no new word. Each has its own
`NavigationStack`. Settings is a full page here, not a sheet. Coach is the chat at full height (D34's "docked"
intent without a width threshold). When the sidebar collapses to the top tab bar (narrow Split View), the
sidebar-only items fall back to their content and toolbar entrances. Inside a destination, the existing Compose
list-detail panes stay (≥ 700 pt): Trainingen list + detail, Verloop days + detail, Eten with the add flow docked
≥ 940. Their compact branch now pushes the workout detail natively. The shell gets no nested `NavigationSplitView`,
so the per-tab stacks and the C6 hooks keep working.

## 3. Sitemap

```
Launch → checking → login → [mustchange: first-login password] → Shell
Shell
├─ [toolbar on every root]  + Eten toevoegen (sheet) · Coach (push) · Instellingen (sheet / iPad sidebar)
├─ 1 Vandaag
│   ├─ Aan de slag card (while steps open) → settings-setup → each step's form (push)
│   ├─ Gepland (inline workout row) · proposals (Doe maar / Laat staan; Bespreek… → coach) · Nog N ›⇒Week
│   ├─ Eten row ⇒Eten tab · Gewicht row → Presteren (weight card)
│   ├─ Even checken: energy, spot follow-ups, moment → Dagboek · Dagboek › · Plek toevoegen › (Dagboek/Lichaam add)
│   ├─ answers → Presteren | Herstel | Slaap (switcher) → spot page → Wat helpt → exercise (Gedaan)
│   ├─ Fits list · Bij jou gezien → Wat werkt · doors: draft ›⇒Week, Kracht →strength, Alle cijfers →cijfers,
│   │   Fitter of voorzichtig →today/week
│   └─ Dagboek → journal (Vandaag/Gisteren, moments, items, note, Hoe vaak → Wat werkt) | Lichaam (body map,
│       add spot, follow-ups, patterns → Wat werkt)
├─ 2 Eten  (day page, ‹ › days, Incomplete, hide Garmin item, OFF attribution)
│   ├─ Eten toevoegen ⇢ sheet: Gepland | Zoeken (+recent, Mealie, Scan ⇢ scanner) | Beschrijven | Snel
│   │     → amount / recipe / estimate (sheet stack) · model missing → Taalmodel form (sheet stack) · opt-in ⇢
│   ├─ entry ⇢ editor sheet (Opslaan, Verwijderen + confirm)
│   └─ Dagdoel → Tempo → profile form (push, form bar)
├─ 3 Week  (Deze/Volgende week, make/remake, days, status track, draft bar, Mealie line, proposals)
│   ├─ workout row → workout:<id> (detail, push) · Kracht → strength
│   ├─ Wat de coach van je weet → settings-coach (on/off ⇢ opt-in, Taalmodel status, profile)
│   │     → settings-coach-edit (form) → settings-coach-fixed
│   └─ Geen agenda gekoppeld · Koppelingen → settings-calendars (push)
├─ 4 Trainingen  (list, filter, paging)
│   ├─ workout:<id> (recap, stats, route, HR, mornings after, comparison; "alle van dit type" filters the list)
│   ├─ Kracht → strength (Gedaan/Negeren) → strength-exercise ⇢ rep-range sheet
│   └─ Voor je lichaam → spot page
├─ 5 Verloop  (slopes, Per week, Per dag)
│   ├─ day → day details (prev/next)
│   ├─ Presteren | Herstel | Slaap · Fitter of voorzichtig · Alle cijfers
│   └─ Wat werkt (section + page)
└─ Instellingen (§4)        iPad sidebar-only: Dagboek · Wat werkt · Coach · Instellingen
```
`→` push, `⇢` sheet/full screen, `⇒` tab switch to the root.

## 4. Settings: from ~18 pages in one sheet to five groups, max depth 3

Root, top to bottom (all labels are existing words). Destructive items come last inside their page.

| Group (header word) | Rows → page | Was | Notes |
|---|---|---|---|
| Aan de slag (`setup.title`), only while steps are open | → `settings-setup` | Week en coach › Aan de slag (2) | Also the Vandaag card (§5) |
| **Koppelingen** (`settings.links`) | Garmin-sleutel (`v4.keyGroup`, state line) → `settings-garmin`: state, Gegevens (last fetched, Nu ophalen), Vervangen → key form (+ Safari), Sleutel verwijderen + confirm · Taalmodel (`model.title`) → `settings-coach-model` → model list · Agenda's (`settings.calendar`) → `settings-calendars`: **Agenda's op deze iPhone** (ADR 0023, new UI) above Andere agenda's, Agenda toevoegen · Mealie (`settings.mealie`) → `settings-mealie`: status, connect/replace, unlink | Garmin group at root, Gegevens at root, model under Week en coach › Coach, calendars + Mealie in Koppelingen | Every connection in one place. Garmin and sync merge: both are about getting data in |
| **Coach** (`settings.coach`) | Coach → `settings-coach` (same page as Week's "Wat de coach van je weet") | Week en coach › Coach | Canonical home moves to Week (P6). The row stays so nobody has to guess |
| **Account** (`account`) | Ingelogd als · Server (`server`) → `settings-server` form (native bar, replaces the inline edit, P16) · Wachtwoord wijzigen → form · Uitloggen · Overal uitloggen | Account + Server groups at root | Server lives with the session it belongs to |
| **Taal** (`language.title`) | NL / EN segmented, inline | root | Unchanged, 1 tap |
| **Beheer** (ADMIN only; **new word**, ADR 0024) | Gebruikers → users / add / user / reset · Mealie-server (`setup.step.MEALIE_SERVER`) → form | Users at root, Mealie server in Koppelingen | Admin is apart from personal settings |
| Over (`about`) | font licence, privacy | root | Unchanged |

Moved **out of** Settings into context (and still reachable from Settings): coach profile + fixed sessions (Week);
pace (Dagdoel › Tempo, pushed in the Eten stack); calendar empty state (Week line pushes Agenda's); missing model
(chat and food sheet push the Taalmodel form in place); missing or expired Garmin key (Vandaag blocked state pushes
the key form). R32 holds: every setting is still editable in the app, now often in fewer taps.

## 5. Global actions, first run, search

- **Log entry point:** the toolbar `+` (§2.2). It is not a tab, because the HIG says tabs navigate and never act;
  it is not a floating button, because that would be a custom, non-native control that can cover focus (WCAG
  2.4.11). The content entrances stay: Eten's "Eten toevoegen", the check-in links. Weight cannot be logged: the
  Garmin API is read-only and weight comes from the scale.
- **First run:** after login, Vandaag shows an **"Aan de slag" card** while `GET /api/setup` has open steps. Its rows
  push each step's form in the Vandaag stack (Garmin-sleutel, Taalmodel, coach intake/profile, Agenda's, Mealie).
  You can dismiss it with the existing `POST /api/setup/dismiss`, and Settings keeps the row. A missing key is a
  **blocked state** on Vandaag (cause + "Garmin-sleutel ›"), never an empty verdict (P8; research §3.4). No forced
  wizard: the server already models the steps, and a modal would block reading.
- **Search:** none globally. The only large searchable sets already have native search: food products (Zoeken pane)
  and the model list (`.searchable`). Settings has about 15 rows. An iOS 26 search tab would cost the fifth slot to
  search almost nothing.

## 6. Feature placement (every §2 feature; taps from a cold launch on Vandaag, ↓ = scroll)

| Feature (01-inventory §2) | Old location | New location | Taps old → new |
|---|---|---|---|
| Session check, login, first-login password | auth gate | unchanged | 0 → 0 |
| Aan de slag | Sheet › Week en coach › Aan de slag | Vandaag card (+ Settings row) | 2 → 0 to see, 1 to open |
| Date + Bijgewerkt ↻ / pull to refresh | Vandaag top line | unchanged | 0/1 → 0/1 |
| Verdict, answers, spot rows, week row | Vandaag | Vandaag (order per Vandaag proposal) | 0 → 0 |
| Fits list | Vandaag ↓ | Vandaag | 0↓ → 0↓ |
| Gepland row | Vandaag ↓, tap ⇒ Week tab | Vandaag, inline disclosure; Gedaan in place | 0↓ (jump) → 0; mark done 3 → 2 |
| Eten row | Vandaag ↓ → push Eten | Vandaag ⇒ Eten tab | 1 → 1 |
| Check-in energy / spots / moment | Vandaag ↓; moment ⇒ Dagboek tab | Vandaag; moment → Dagboek (push) | 1 each → 1 each |
| Proposal cards, "Nog N ›" | Vandaag ↓; ⇒ Week | Vandaag; ⇒ Week root | 1 → 1 |
| Bij jou gezien + doors | Vandaag ↓ | Vandaag; generic "Wat werkt ›" door removed (card + Verloop remain) | 1 → 1 |
| Domain pages Presteren/Herstel/Slaap + switcher | push from Vandaag | Vandaag answers or Verloop sections | 1 → 1 (Verloop 2) |
| Alle cijfers | push from Vandaag | Vandaag door or Verloop | 1 → 1 (Verloop 2) |
| Fitter of voorzichtig | push from Vandaag | Vandaag week row or Verloop; title fixed (P19) | 1 → 1 (Verloop 2) |
| Spot page; Wat helpt; exercise Gedaan | Vandaag push | unchanged (also from Trainingen, Dagboek) | 1 / 2 / 3 → same |
| Wat werkt | 5 doors | Verloop section (home) + Bij jou gezien card; iPad sidebar | 1↓ → 1 (card) / 2 |
| Eten day page | Vandaag ↓ → push | Eten tab root | 1 → 1, no scroll |
| Other day | Eten ‹ › | same | 2 → 2 |
| Add flow sheet | Eten → Eten toevoegen | toolbar `+` on any root, or Eten button | 2 → 1 |
| Eat planned meal | sheet › Gepland | same | 3 → 2 |
| Search OFF / recent / Mealie (+amount, commit) | sheet › Zoeken | same | 5-6 → 4-5 |
| Barcode scan | sheet › Zoeken › scan | same, or long-press `+` › Scan barcode | 3-4 → 2 (+commit 3) |
| Describe + confirm | sheet › Beschrijven | same; model missing → Taalmodel form in the sheet stack | 5 → 4 |
| Quick kcal | sheet › Snel | same | 3+ → 2+ |
| Edit / delete entry | Eten → entry sheet | Eten tab → entry | 2 / 3 / 4 → same |
| Hide Garmin item; Incomplete day | Eten | Eten tab | 2 → 2 |
| Dagdoel | Eten → push | Eten tab → push | 2 → 2 |
| Change pace | Dagdoel › Tempo ⇢ Settings sheet | Dagdoel › Tempo → profile form (push) | 3 + save → 3 + save, no context loss |
| Week eyebrow Coach ›, gear | Week root | toolbar (all roots) | 1 → 1 |
| Lede, make/remake, Deze/Volgende week, days | Week tab | Week tab (position 3) | 1-2 → 1-2 |
| Mark workout Gedaan/Overgeslagen | Week ⌄ | Week ⌄; today's also on Vandaag | 3 → 3 (2 today) |
| Open matched activity | Week ⇒ Trainingen tab | Week → workout:<id> (push) | 3 (jump) → 3 |
| Draft bar accept / discard | Week | unchanged | 2 / 3 → same |
| Weight row | Week foot ↓↓; Presteren card | Vandaag row; Presteren card | 1↓↓ → 0 |
| Doors Coachprofiel / Koppelingen | Week ⇢ Settings sheet | Week → coach page (push); Koppelingen only as the empty-calendar line → Agenda's (push) | 2 → 2 |
| Coach chat | Week → Coach › (or Vandaag card) | toolbar on every root; proposal card | 2 → 1 |
| Coach opt-in | chat or Settings › Coach | chat / coach page ⇢ opt-in | 3-4 → 2-3 |
| Kracht door | Week / Trainingen push | Trainingen top row, Vandaag door | 2 → 2 (1 + door) |
| Verloop root, slopes, weeks, days | Verloop tab | Verloop tab (position 5) | 1 → 1 |
| Day details | Verloop → day | same | 2 → 2 |
| Wat werkt door (Verloop end) | Verloop ↓ | Verloop section | 2↓ → 2 |
| Workouts list, filter, paging | Trainingen tab | same | 1 → 1 |
| Workout detail | in-screen swap | native push `workout:<id>` (edge swipe) | 2 → 2 |
| Kracht exercise; rep range | push; Compose sheet | push; native sheet | 3 / 4 → same |
| Voor je lichaam | Trainingen → spot | same | 3 → 3 |
| Journal (items, moments, note, Hoe vaak) | Dagboek tab | Vandaag → Dagboek (push); iPad sidebar; `+` menu | 1 / log 2 → 2 / 3 (iPad 1 / 2) |
| Lichaam body map, add spot | Dagboek › Lichaam | Vandaag "Plek toevoegen ›" → Lichaam add | 2 / add ≈7 → 2 / add ≈5 |
| Patterns → Wat werkt | Dagboek, Lichaam | same (in-context links) | 3 → 4 |
| Language | Settings root | Settings › Taal | 2 → 2 |
| Last fetched + Nu ophalen | Settings root | Vandaag top line; Settings › Garmin-sleutel | 1/2 → 0/1 (Settings 2/3) |
| Server address | Settings root, inline edit | Settings › Account › Server (form) | 2+save → 3+save |
| Coach on/off, model status, profile read, unlink | Settings › Week en coach › Coach | Week → coach page; Settings › Coach | 2 → 2 |
| Coach profile form, fixed session | Settings … Wijzigen | Week → coach page → form → fixed | 3 / 4 → 3 / 4 (from Week, no sheet) |
| Taalmodel form + model list | Settings › Week en coach › Coach › Taalmodel | Settings › Taalmodel; in context from chat / food sheet | 3 / 4-5 → 2 / 3-4 |
| Calendar feeds list, remove; add ICS | Settings › Koppelingen | Settings › Agenda's | 2 / 3 → 2 / 3 |
| **Device calendars (ADR 0023, not built)** | — | Settings › Agenda's › "Agenda's op deze iPhone" (top section) | — → 2 (+ Agenda's gebruiken) |
| Mealie connect / replace / unlink | Settings › Koppelingen › Mealie | Settings › Mealie | 3 → 2-3 |
| Mealie server (ADMIN) | Settings › Koppelingen | Settings › Beheer › Mealie-server | 3 → 2 |
| Account: Ingelogd als, password, log out, everywhere | Settings root / page | Settings › Account | 2 → 2 |
| Users (ADMIN): list, add, user, reset, delete | Settings › Gebruikers … | Settings › Beheer › Gebruikers … | 2 / 3 / 4 → same |
| Garmin key state, replace (+ Safari), remove | Settings root group | Settings › Garmin-sleutel page; Vandaag blocked state → key form | 2 / 3 / 2+c → 2 / 3 / 3+c (blocked state: 1) |
| Over | Settings ↓ | Settings ↓ | 1↓ → 1↓ |
| Component gallery (debug) | `-initialTab gallery`, Compose chrome | debug launch argument only | n/a |

Nothing is removed. Five things get slower: journal (+1), patterns (+1), server (+1), Garmin key remove (+1), and
the Verloop route to the insight pages (2, while Vandaag stays at 1). They are all episodic or rare, and each one
pays for a daily job that got faster: food add 2 → 1, chat 2 → 1, weight 1↓↓ → 0, the diary without a scroll.

## 7. Routes and deep links that change

There is no URL scheme (no `CFBundleURLTypes`, no `onOpenURL`). The "deep links" are internal `(key,arg)` routes,
the debug launch arguments (`mobile/README.md`) and the XCUITests.

| Route / entry | Old | New |
|---|---|---|
| `AppTab` | today, week, days, workouts, journal | today, food, week, workouts, days. Sidebar-only (iPad): journal, insights, coach, settings |
| `food` | push in Vandaag | tab root. `food:<date>` still sets the day; the Vandaag row sends a tab switch |
| `workouts` + `stores.workouts.open(id)` (SVC:117) | tab switch with selection | new push route `workout:<id>` (compact: native page; regular: the list-detail keeps the selection when the stack is Trainingen's) |
| `journal` | tab root | push; arg `body` opens Lichaam; arg `body:add` starts add spot |
| `settings` with arg (`coach/coach-model`, `coach/coach-edit`, `links`) | opens the sheet at a page | callers push the `settings-*` page in their own stack (or the food sheet's stack). The bare `settings` key still opens the sheet / sidebar item |
| `settings-*` | sheet stack only | any stack. New pages: `settings-garmin`, `settings-calendars`, `settings-mealie`, `settings-server`. The form-bar modifier (`settingsFormRoutes`, Swift:216) becomes a generic modifier for every stack |
| `today/<sub>` (spot, domains, cijfers, week) | Vandaag stack, title "Vandaag" | any stack (Vandaag, Verloop, Trainingen), each with its own title via `ShellTitle` (P17). Keys unchanged, so the `TodaySub` round-trip test holds |
| `-initialTab journal` / `-initialTab settings` | tab / sheet | `-initialTab today -initialDetail journal` / unchanged (iPad: sidebar item). README update |
| ⌘1-5, ⌘, ⌘R, ⌘[ | old order | new order; + ⌘N (food add), ⌘J (coach) |

Lifecycle hooks to re-attach (C6): `FoodRowAppeared` fires on a switch back to Vandaag as well as on a Vandaag pop.
The Eten root re-reads on tab selection. `SettingsClosed` also fires when a `settings-*` page is popped from any tab
stack (coach/plan/chat re-read). `WeekVisible` adds "no settings page pushed in Week". `TodayAppeared` is unchanged.

## 8. ADR rules and tests to amend (through the architect)

| Rule | Today | Amendment |
|---|---|---|
| ADR 0021 R3 + D33 (tab set and order, ⌘1-5 parity with the web) | Vandaag · Week · Verloop · Trainingen · Dagboek | Vandaag · Eten · Week · Trainingen · Verloop. Dagboek is pushed from Vandaag (iPad sidebar-only) |
| D34 (chat pushed from Week eyebrow / proposal; never tab, never sheet) | Week eyebrow | Pushed from the toolbar on every tab root + proposal cards. iPad sidebar-only item. Still never an iPhone tab, never a sheet |
| ADR 0022 §8 + D53 (Eten pushed from a Vandaag row, no tab, one entrance) | push | Eten is a tab; the Vandaag row switches to it; the toolbar `+` opens the add sheet from any root |
| D54 + D40 "the fold does not move" + `TodayFoldTest` | the three answer words above the bar | The fold pins the new first read (verdict word + Gepland/Eten per the Vandaag proposal). Rewrite the test, never delete it |
| ADR 0021 §7 / week-coach §12 (weight row at the Week foot) | Week | Vandaag (Gewicht row) + the Presteren card |
| ADR 0021 A1 / D43 (settings sub-pages only in the sheet stack), D52 form grammar | sheet only | form pages pushable in any stack, same bar grammar |
| ADR 0023 §7 + week-coach §11.3 path | Instellingen › Week en coach › Koppelingen | Instellingen › Koppelingen › Agenda's (same section order and words) |
| D9 / D33 Wat werkt doors | Vandaag door + Verloop end | Verloop section + Bij jou gezien card; Vandaag generic door goes |
| D49 empty-calendar line on Week | opens the sheet | pushes Agenda's |
| system.md §5 tab-bar sketch, §9 navigation | old tabs, hidden root bars | new tabs, native large titles + the toolbar trio on roots |
| `TabTest` | five labels / order, insights + coach not tabs | new labels/order (NL Vandaag·Eten·Week·Trainingen·Verloop; EN Today·Food·Week·Workouts·Over time); `journal`, `insights`, `coach`, `settings` parse to no tab; `food` parses to `Tab.FOOD` (new entry) |
| `ShellSpikeUITests` | tab indices | update indices; add "workout detail edge-swipes back" (P15) |
| ADR 0024 §Words (new, app-only) | — | `Beheer`/`Admin` group header. Possibly a Vandaag blocked-state line for a missing key and the Aan de slag card lede (reuse `setup.*` / `garmin.*` first). Toolbar labels reuse `food.add`, `chat.title`, `nav.settings` |

**Web divergence (brief §7):** the web nav still has the old five, so ⌘1-5 parity breaks until the web follows.
Web routes need nothing new (`/food` exists). The web would promote `/food` to nav and demote `/journal` to a
Vandaag link.

## 9. Alternatives rejected

| Alternative | Why not |
|---|---|
| Keep the five tabs, add only the `+` | Fixes adding food but not reading it (the diary stays 1↓ deep, several times a day). Dagboek keeps a slot it uses episodically. P3 and P5 stay |
| Coach as a tab (WHOOP) | The chat is weekly. Coach output already sits inline on Vandaag/Week (research §2). D34: a chat without the plan loses its subject. The toolbar gives it one fixed place anyway |
| Four tabs: Vandaag · Eten · Week · Verloop (Trainingen inside Verloop) | Close second, and the fallback if a lighter bar is wanted. It makes the per-session job (3-5×/week) 2 taps and overloads the Verloop root |
| Central `+` tab (MyFitnessPal) or floating button | HIG: tabs navigate, never act. It breaks ⌘1-5, VoiceOver announces it as a tab, and a FAB can cover focus (WCAG 2.4.11) |
| iOS 26 `tabViewBottomAccessory` "Eten toevoegen" | Meant for persistent playback context. It takes height on every screen, including pushed pages, collides with Week's sticky draft bar and the fold budget, and has no sidebar counterpart. Revisit after the build |
| Dagboek inside Verloop | Dagboek is input (how you felt), Verloop is reading. The check-in that feeds Dagboek is on Vandaag |
| "Ik"/profile tab or Settings as a tab | Garmin's "More" junk drawer. Settings are set-once |
| Settings as a pushed page on iPhone | With depth ≤ 3 the sheet keeps the "out of the flow" feel of Apple's account sheets. iPad gets a real page in the sidebar |
| Forced first-run wizard | Blocks reading. The server already tracks the steps. A dismissible card keeps control with the user |
| Global search / search tab | Nothing worth searching beyond food and models, which already have search |
| Weight in the `+` menu | No write path: the Garmin API is read-only and weight comes from the scale |
