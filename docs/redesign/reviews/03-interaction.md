# Review 03: interaction designer on proposals 01, 02, 04, 05

Phase 4, 2026-11-29. Mine: `proposals/03-interaction.md` (03). Every code claim below was checked. **Keep** / **conflict**
(with 03's flows or state matrix) / **change** (what I ask for). Accepted points amend 03 (§7).

## 1. 01 UX research
- **Keep:** S1–S16 as the yardstick, the "one prompt" priority (§4.1), the test script.
- **Change:** S5 "0 extra": Klaar is the add sheet's close, so count it. S5 = "Klaar returns to the origin, no back tap".
- **Change:** S8 (0 cross-tab jumps) vs 02's labelled switches. Reword it to "0 jumps to a tab other than the one the row
  names, and 0 that carry hidden state". Then Eten row ⇒ Eten and draft door ⇒ Week pass (§2).

## 2. 02 Information architecture
- **Keep:** Vandaag · Eten · Week · Trainingen · Verloop. The toolbar trio + / Coach / gear on every root (03 had Coach
  on two roots; adopted). `workout:<id>` pushed. Taalmodel form in the food sheet's stack. Settings regrouped. Agenda's
  op deze iPhone under Koppelingen › Agenda's. No search tab, FAB or bottom accessory.
- **Eten tab: yes.** The diary is read several times a day. Pushing a second Eten copy in Vandaag would give two homes
  and two `FoodRowAppeared` triggers. I accept "a summary row whose subject is a tab may switch to it". Logging never
  needs the tab (`+` on every root).
- **Dagboek out of the bar: yes, if** "Dagboek ›" and "Plek toevoegen ›" sit **inside** the check-in panel (as 03 F2's
  moment line). Below the answers they cost a scroll on top of 02's +1.
- **Conflict: the draft door "never carries a selection".** On Sunday this week is ACCEPTED and the draft is next week.
  Landing on Deze week adds the "Volgende week staat klaar ›" tap, so accepting takes 3 taps and S10 fails. **Change:**
  the door calls the existing `PlanStore.select` (next week) before switching. That is a ui call with no shared change,
  and it is the only switch that carries state; the door's words name the week.
- **Conflict: the Aan de slag card "on top".** **Change:** the prompt-slot priority is (1) no or expired key:
  `blocked.garmin` + key form, (2) unanswered check-in, (3) proposal, (4) draft, (5) setup card with `setup.progress`.
  **I drop 03's auto-opened setup sheet**: 02's dismissible card is better. Taps to "key saved" stay 2.
- **Conflict: Gewicht → Presteren** has no target or pace, so S11 fails. **Change** (replaces 03's new page): Gewicht pushes
  **Dagdoel** (`food-target`) with the existing `WeightRow` as its first block. Dagdoel already has the ledger, the
  8-week chart and "Tempo aanpassen". Presteren keeps its card. Words reused.
- **Keep, and 03 adopts it: forms pushed in the current stack** (inside a sheet: that sheet's stack). This replaces
  03's contextual form sheets. With the back hidden, edge swipe is off (05 §0.3), so Annuleren is the only exit and it
  asks when dirty. **Risk, fix before building:** `FormRegistry` holds **one** active form (`shared/state/Forms.kt:124-138`,
  one `MutableStateFlow<SaveForm?>`; one instance `ui/AppHost.kt:45`). Take a dirty form in Week, then a form opened in
  Eten: Opslaan binds to whichever page registered last. Fix in shell/ui: re-register the visible form on its page's
  appear and keep `formDirty` per stack. Add an XCUITest with two open forms in two tabs.
- **Conflict: opt-in "over the food sheet (unchanged)"** = sheet on sheet. **Change:** the opt-in is a sheet from a tab
  stack and a **push** inside any sheet.
- **Hooks (add to 02 §7):** `WeekVisible` false while a form is pushed on Week. Returning from the pushed journal must
  not re-fire `TodayAppeared`, because it would collapse the check-in (D5).

## 3. 04 UI
- **Keep:** M3 engine with the v4 skin, no ripple or floating labels. `ResultLine` (my rule 4). `EmptyState` + action
  (rule 5). `StaleBanner` X (my stale state is a line). **Rep range and server address as pushed form pages:** one form
  grammar (D52). 02 and 05 ask for a native sheet; pick the page: it opens from a row of a pushed page, and it avoids a
  third sheet type.
- **Coach Switch flips only after consent: yes, specified.** Off → on: the switch stays **off** and the opt-in opens at
  once (its appearance is the feedback). Zet aan → PUT → on success: on + `ResultLine` "De coach staat aan.".
  Annuleren or swipe: stays off, silent. Failure: the opt-in stays open with `action.notSaved`. On → off flips at once,
  saves on tap and reverts on failure (D42, no confirm). VoiceOver: `toggleable(value = store state)`, never "on" before
  the PUT.
- **GcSegmented / M3 SegmentedButton.** On androidx-main `SingleChoiceSegmentedButtonRow` and `SegmentedButton` have no
  `@ExperimentalMaterial3Api` ([source](https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/SegmentedButton.kt)).
  We pin CMP material3 1.9.0 (`mobile/gradle/libs.versions.toml:7`; androidx 1.4.0 in the Gradle cache). I could not
  confirm its status at 1.4.0, and the module opts in globally (`ui/build.gradle.kts:25`), so the compiler stays quiet.
  **Requirement either way:** save on tap, no deselect, re-tap = no-op + haptic (D1–D3), 2 per row at AX3+ / 1 at AX5 in
  one `selectableGroup`, "3 van 5" spoken. M3's row does not wrap, so the AX layout is ours anyway. **Recommendation:**
  build `GcSegmented` on our `Track` code with 04's look. Lead check: one compile without the opt-in. An error means
  the API is experimental, and our own code is the default.
- **Conflict: the add-sheet method switch as a native principal `Picker`.** Four NL labels plus Klaar do not fit at 393,
  it truncates at AX (food.md §12: nothing truncates), and it drops 03's scan button from the method row (barcode: 4
  taps with scan on every pane, 5 with scan on Zoeken only). **Change:** keep the switch in content (`GcSegmented`) +
  the 44 pt scan.
- **Conflict: `Readout` has no action slot.** 03's 1-tap "Gegeten" (S3) needs one. **Change:** add
  `action: (@Composable () -> Unit)?`. Eten shows `GcButton(Secondary, "Gegeten")` while the current slot has an
  unlogged planned meal (`FoodAddStore.planned()`, `FoodStores.kt:364`). It commits via `FoodStore.eatPlanned` (`:146`),
  using its busy and failed flows.
- **Draft bar as a native bottom toolbar:** check it in the simulator with the floating tab bar (05 §0.2). Until then keep
  the Compose `DraftBar` (D51): last in VoiceOver order, with content clearing it (2.4.11).
- **Dropping "Eten toevoegen" when `+` is in the bar:** fine on a filled day; **keep it as the empty state's action**.

## 4. 05 Platform and accessibility
- **Keyboard `DoNothing` + `imePadding`: yes.** DoNothing removes the automatic pan, so **every** field needs a scroll
  container with `imePadding` + bring-into-view on focus. The 5 sites listed are not all of them. Add: the coach profile
  form and fixed session, Snel, Beschrijven, the estimate item editor, the Dagboek note, the rep-range, MustChange and
  server forms. Audit every `BasicTextField` wrapper (Inv §6.3). Simulator check per site (iPhone, iPad portrait,
  landscape sheet): the focused field is visible, the composer sits on the keyboard, no double gap.
- **Native back on food steps: yes.** Edge swipe = cancel step works through the existing `onChange(of: foodPath.count)`
  → `FoodStepCancel`. But the reason the back was hidden comes back (F6 S8: a back titled "Toevoegen" beside the
  "Toevoegen" commit). **Change:** use a chevron-only back (`.toolbarRole(.editor)` or an empty back title on the root)
  **[verify]** on iOS 26. VoiceOver then says "Terug", and `foodBackSearch`/`foodBackDescribe` go unused.
- **Hand-drawn back links → routes: yes** (`DayDetail.kt:119`, `WorkoutsScreen.kt:277`, `InsightsScreen.kt:94`,
  `BodyPage.kt:177`). Condition: the detail must read its selection from a store that outlives the list's composition.
  `WorkoutsStore.open` is process-wide (SVC:117). `DagboekStore`, `BodyStore` and `DaysBrowser` live in the
  composition (P22), so hoist them into a ui-level holder first. Otherwise a re-created view controller opens an empty
  detail.
- **Keep:** `DismissAttempt` on every form sheet (a dirty Settings swipe is silent today). The sheet coordinator
  (= 03 §3.1). `announce()` if `liveRegion` does not reach VoiceOver. `.commands`. Scanner guidance. `.inlineLarge`
  roots. AX button pairs stacked with the primary first.

## 5. E1/E2 withdrawn: no shared change
- **E2 Undo:** the stores don't expose the id. `FoodStore.eatPlanned` drops the `FoodEntry` that `api.addFoodEntry` returns
  (`FoodStores.kt:146-166`, `GarminCoachApi.kt:265`). `AddedLine` is name/slot/count/estimate (`FoodStores.kt:38`). The
  forms report `onSaved(name, slot)` (`FoodForms.kt:175, 200, 256`). **Fallback (ui only):** after the re-read, find
  the entry in `FoodStore.loaded().entries` by `plannedMealId` (`FoodDto.kt:77`). The result line offers "Aanpassen"
  (`food.edit.title`) → `FoodStore.openEditor(id)` (`FoodStores.kt:209`) → Verwijderen + confirm. Other sources get no
  link (name + slot is ambiguous). The word `undo` is dropped.
- **E1 one-tap re-add:** not exposed either. `openRecent` always opens a step or Snel (`FoodStores.kt:520-532`), and a
  commit needs the form's save. Dropped: a recent item takes 2 taps (row + Toevoegen). S4 is met through Describe.

## 6. Re-count on 02's tabs + trio (iPhone, cold launch on Vandaag, Klaar counted)
| Task | 03 | Re-count | Note |
|---|---|---|---|
| Food methods, any root | 1 | **1** | `+` on all roots |
| Barcode | 4 | **4** (+ · scan · Toevoegen · Klaar) | 5 if scan stays Zoeken-only |
| Planned meal | 1 | **1** (Readout action); 2 from the Eten tab | correcting it: 3 + confirm (E2 fallback) |
| 3 breakfast items | 5 | describe **5**; recents **8**, **9** when Gepland is the default pane | E1 dropped |
| Search / recent / quick / describe | 4/4/4/5 | **4/4/4/5**, +1 when Gepland is the default pane | |
| Check-in; journal item | 1-2; — | **1-2; 2** | Dagboek link in the panel |
| Today's workout: done / detail | 1 / 1 | **1 / 1** | today's row starts expanded |
| Accept Sunday draft | 2 | **2** via the door + `select`; **3** from the Week tab | 3 without the §2 change |
| Chat from any root | 1-2 | **1** | trio |
| On track? / change pace | 1 / 3 | **1 / 3** (Gewicht · Tempo · Opslaan) | 02's route: 4 |
| Language; first-run key | 3; 2 | **3; 2** (card row · Opslaan) | |

## 7. 03 amendments accepted
Coach on every root. Forms pushed in the current stack. Setup = Vandaag card in prompt priority 5 (1 when the key is
missing). Gewicht → Dagdoel + `WeightRow`. Opt-in: a sheet from a tab stack, a push inside a sheet. E1/E2 withdrawn,
`undo` dropped. Chevron-only native back on the food steps. Rep range and server address are pushed form pages.
