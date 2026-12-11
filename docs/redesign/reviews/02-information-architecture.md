# Review 02: the information architect on proposals 01, 03, 04 and 05

Phase 4, 2026-11-29. "Adopt" means another proposal beats my IA (02), and my sitemap changes as listed in §6.

## 1. Proposal 01 (UX research)

- **Keep:** the job ranking (food first, then today's plan, then weight), S1-S16 as the acceptance set, the depth
  budget and the test script. Most of my IA already meets them.
- **Four answers above the fold (§4.1): adopt as the `TodayFoldTest` contract.** The test pins four things: today's
  workout qualified by one readiness word, kcal left, the weight trend, and exactly one waiting prompt. My Vandaag
  root had deferred the order. This settles it, and the three domain answers move below the fold.
- **Conflict: the prompt slot.** 04's wireframe has the proposal card inside the plan block *and* the check-in
  below. To keep 01's "exactly one prompt": proposals for today sit under their workout row (04, 03 F3), so they are
  part of the plan answer and never compete for the slot. The prompt slot then carries, in priority order: unanswered
  check-in → Sunday draft → open setup or a blocked key. A proposal for tomorrow stays below the fold.
- **S12 (coach ≤ 2 taps, one fixed spot):** I meet it with 1 tap from every root (§5 below), which is stricter than
  03.

## 2. Proposal 03 (interaction)

| Topic | 03 says | My IA said | Decision |
|---|---|---|---|
| Tab switches | Rule 2: no programmatic tab switches. Doors push the target in the current stack | Exception: Vandaag summary rows switch to the Eten/Week root | **Adopt 03.** S8 = 0 without exceptions. The Vandaag Eten row pushes `food` in Vandaag's stack (as built today; `FoodRowAppeared` keeps working). "Je week ›" pushes `week`. Duplicate instances are cheap because the stores are process-wide (Inv Facts 3) |
| Sunday draft from Vandaag | pushes `week:next` | switches to the Week root | **Adopt 03.** Caveats: `PlanStore.select` is shared, so the Week tab also shows Volgende week afterwards (acceptable: same data, same truth). `WeekVisible` must count a pushed Week page as visible (C6) |
| Planned meal | inline "Gegeten" on the Vandaag food line, with Undo | not placed (only in the sheet) | **Adopt.** 4 taps → 1 is the biggest win after `+`. Undo depends on E2. If the entry id is not surfaced, the fallback is "Aanpassen" (03 already says so) |
| Gewicht | tap the line → **pushed composed `weight` page** (wide `WeightRow`, Dagdoel ledger, 8-week chart, Tempo/goal doors) | Gewicht row → Presteren page | **Adopt 03.** One screen answers "on track?" (S11), while Presteren only shows the curve. Presteren keeps its weight card. I add a Gewicht entry to the Verloop sections so the trend has a home among the trends |
| Settings forms in context | **contextual form sheet** (Annuleren · title · Opslaan; save closes; the page re-reads) | `settings-*` pages pushed in any stack | **Adopt 03 for forms, keep push for read pages.** Reason: a form hides the back button, which turns off edge swipe (05 §0.3), so a pushed form is half a push. A sheet is the HIG container for a task with a commit. Rule: any page with Opslaan opens as a contextual sheet with its own `NavigationStack` (the model picker and the fixed session push inside it). Read pages (the coach page "Wat de coach van je weet", Agenda's, Garmin-sleutel status) still push in the current stack. Already inside a sheet (food add, setup, Settings) → push in that sheet's stack, never sheet-on-sheet |
| Sheet coordinator | one `activeSheet: ShellSheet?` enum; queued requests presented from `onDismiss` | implicit flags; removed the 0.6 s timer | **Adopt.** It is the mechanism my "one sheet at a time" needed. The cases: settings, foodAdd(date), foodEdit(id), contextForm(route), setup, optIn, repRange |
| First run | the Aan de slag **sheet opens once** after login; Vandaag then shows the prompt/blocked state | a dismissible Vandaag card only | **Adopt 03, keeping my card as the prompt slot.** It matches the web's offer after login (week-coach §15). "Once" = once per Shell lifetime (per login) while `GET /api/setup` says `show`. "Niet meer tonen" = the existing `POST /api/setup/dismiss`. No shared change, no new storage |
| Coach entry | leading "Coach" on Vandaag and Week only; 2 taps elsewhere | trio on every root | **Keep mine.** With `.inlineLarge` (§4) the leading slot is the title, so a leading text item would collide with it. Same trailing spot on all five roots = WCAG 3.2.6 + 1 tap (S12) |
| Quick actions (app icon) | "Eten toevoegen", "Barcode scannen" | none | **Adopt.** Reuse `food.add` / `food.scan`. These are InfoPlist.strings copies of existing keys, so no new ADR row |
| Scan button in the method row | 44 pt, every pane | long-press `+` › Scan | **Adopt both.** The menu stays an accelerator, and the method-row button is the discoverable path |

## 3. Proposal 04 (UI)

- **Keep:** two list styles (plain diary/week vs grouped setup), the `Readout` pair Eten | Gewicht on Vandaag (it
  is the IA's fold answer 2 + 3), and the capsules. The flat answer ledger below the fold fits 01.
- **Archivo native large titles vs 05:** keep the Archivo face, but use 05's display mode (§4). Ask 04 to verify that
  `UINavigationBarAppearance` title attributes apply under `.inlineLarge`. If they don't, the bar title falls back to
  SF Pro and the voice stays in the content lede. That is a fallback, not a blocker.
- **Changes to the wireframes:**
  - The Vandaag bar shows (+)(⚙) and lacks Coach. The Week bar shows (Coach)(⚙) and lacks (+). Every root gets the
    same trio, see §5.
  - Food day: drop the in-content "Eten toevoegen" on the Eten root (04 offers this already). The bar `+` is the one
    primary entry, and the empty state keeps a button.
- **Settings root:** 04 is better on two points, so I adopt both:
  1. An identity row "anna · Ingelogd als ›" on top, leading to the Account page.
  2. **Taalmodel under Coach** (the value shows the model and sits next to what it powers), instead of under my
     Koppelingen group.

  I keep two of mine:
  1. **Sleutel verwijderen** goes inside the Garmin-sleutel page (no destructive item on the root).
  2. **Server** goes on the Account page, not in a new "App" group (that saves a new word).

  "Beheer" stays the only new header (ADR 0024). Agenda's value = `settings.linksValue.calendars.*`.

## 4. Proposal 05 (platform/a11y): large titles

- **05 is right:** Compose scroll is not a `UIScrollView`, so `.large` titles never collapse. They would also spend
  about 52 pt of the fold permanently, which 01's four answers cannot afford. **Decision: `.toolbarTitleDisplayMode(.inlineLarge)`
  on all five roots**, with the trailing toolbar trio. Pushed pages use `.inline`. This replaces "native large title"
  in my §1 principle 4 and in 04 §1.2. `TodayFoldTest.TAB_BAR_TOP` and the top inset get re-measured [verify].
- **Also adopted from 05:**
  - Wat werkt evidence and the body-region zoom become routes (`insight:<id>`, `body:<region>`). They are in-screen
    swaps today, like the workout detail.
  - The ⌘ shortcuts move to `.commands` (named in the menu bar), including ⌘N food add and ⌘J coach.
  - `DismissAttempt` on every form sheet.
  - The iOS 26 bottom accessory has nothing to minimise against under Compose (§0.2), so it would hold its height
    permanently. That strengthens my rejection of a `+` accessory.
- **Sidebar-only items:** 05 uses `.defaultVisibility(.hidden, for: .tabBar)`, I used `.tabPlacement(.sidebarOnly)`.
  Either works, so the shell spike picks one. **No `TabSection`**, because its header would be a new word. The items
  are Dagboek, Wat werkt, Coach and Instellingen.

## 5. Final positions

1. **Tabs (unchanged):** Vandaag · Eten · Week · Trainingen · Verloop, all existing words. Dagboek, Wat werkt,
   Coach and Instellingen are never iPhone tabs; on iPad they are sidebar-only items. Fallback: four tabs with
   Trainingen inside Verloop.
2. **`+` entry:** a trailing toolbar item on every root. Tap opens the food add sheet; the long-press `Menu` offers
   Scan barcode, Dagboek, Plek toevoegen. Also: the scan button in the method row, inline "Gegeten" on Vandaag, Home
   Screen quick actions and ⌘N. Never a tab, FAB or bottom accessory.
3. **Coach entry:** a trailing toolbar item at the same spot on every root (1 tap). It pushes the chat in the
   current stack, as do "Bespreek…" on proposal cards and plan rows. On iPad it is a sidebar item. Never a tab or a
   sheet on iPhone.
4. **Toolbar order** (trailing, one glass group): Coach · Instellingen · `+`. The primary action is outermost. The
   title is `.inlineLarge` on the leading side.
5. **Settings root:**
   - [Aan de slag while open]
   - Account row (→ Ingelogd als, Server form, Wachtwoord, Uitloggen, Overal uitloggen)
   - **Coach** (Coach › Aan/Uit + profile; Taalmodel › model)
   - **Koppelingen** (Garmin-sleutel › with Sleutel verwijderen inside; Agenda's › with Agenda's op deze iPhone at
     the top, then ICS; Mealie ›)
   - **Gegevens** (Laatst opgehaald, Nu ophalen)
   - **Taal**
   - **Beheer** (admin: Gebruikers, Mealie-server)
   - Over

   Maximum depth 3. iPhone: a sheet. iPad: a sidebar page.
6. **Coach profile home:** Week → "Wat de coach van je weet" (a pushed read page). Wijzigen opens it as a contextual
   form sheet. Also reachable from Gewicht (goal, Tempo), Dagdoel (Tempo) and Settings › Coach.

## 6. Sitemap changes against 02 (to fold into `docs/redesign.md`)

| 02 said | Now |
|---|---|
| Vandaag Eten row ⇒ Eten tab; draft/"Nog N" ⇒ Week root | push `food` / `week` / `week:next` in the Vandaag stack. No ⇒ arrows anywhere |
| Gewicht row → Presteren | Gewicht readout → `weight` page (new composition); also a Verloop section |
| Gepland inline (workout) | plus the planned meal "Gegeten" inline with Undo |
| `settings-*` forms pushed in any stack | forms = contextual sheets (own stack); read pages push; inside a sheet = push |
| Aan de slag card on Vandaag | sheet once per login while `show`, then the prompt slot; blocked key card with "Instellen" |
| Native large titles | `.inlineLarge` |
| Taalmodel under Koppelingen; Sleutel verwijderen in Garmin | Taalmodel under Coach; unchanged |
| new routes: `workout:<id>` | plus `weight`, `insight:<id>`, `body:<region>`, `week:next`; sheet routes via `activeSheet` |

ADR list in 02 §8, added: week-coach §7 (Gepland inline, doors push), §15 (setup offered once in the app), food.md
§2 (Vandaag "Gegeten"), D42 (opt-in pushed inside sheets), D52 (forms as contextual sheets).
