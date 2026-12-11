# PO decisions: persona test 2026-12-01 → tonight's batch and the backlog

Product owner, 2026-12-02 (night). Input: BRIEF.md, seven reports (Sanne, Pieter, Fatima, Lars, Marieke, Ahmed, Emma).
Checked against the code in `<repo>` (branch `fix/estimate-alcohol`, HEAD
f0086105 = ADR 0022 F16, so main plus F16). All paths below are relative to that repo. Abbreviations:
`APP_I18N` = `mobile/shared/src/commonMain/kotlin/dev/garmincoach/mobile/i18n/`,
`APP_UI` = `mobile/ui/src/commonMain/kotlin/dev/garmincoach/mobile/ui/screens/`,
`STATE` = `mobile/shared/src/commonMain/kotlin/dev/garmincoach/mobile/state/`.

Already decided, not decided again here: ADR 0022 F16 (alcohol estimate kept with unknown macros, on
`fix/estimate-alcohol`, will be merged). The many "calorieën onbekend" search results (reported by the owner) stay an
open item. They are listed in the backlog (B3) so they are not lost.

---

## 1. Claims checked

Status: **CONFIRMED** (real product problem), **FIXTURE-ONLY** (comes from the demo data or the snapshot harness),
**WRONG** (the code shows otherwise), **BY DECISION** (true, but an ADR chose it, so changing it needs a ruling).

| # | Claim (personas) | Status | Evidence |
|---|---|---|---|
| C1 | "There is no way to enter my weight" (Sanne) | CONFIRMED, BY DECISION | Only `GET /api/weight` exists (`backend/app/.../web/WeightController.kt:14`). No coach tool writes a weight (`ChatTools.kt:610-622`), and the check-in has no weight. ADR 0021 line 20: "Weight is weighed in Garmin." The screens tell you to weigh yourself but never say where the number comes from: `APP_I18N/PlanDict.kt:81` `weight.none`, `APP_I18N/FoodDict.kt:205` `target.learn.weight`, `frontend/lib/i18n/nl/week.ts:67`. |
| C2 | A dropped estimate item is not named, and the user cannot still add it (Sanne, Emma, Fatima, owner) | CONFIRMED | Response carries only a count: `backend/app/.../web/FoodResponse.kt:243` `dropped: Int`. Words: `APP_I18N/FoodDict.kt:169-170`. Shown in `APP_UI/food/FoodAdd.kt:514` and `frontend/components/food/EstimateConfirm.tsx:194`. Worse: both prompts say "Als je een onderdeel niet kunt schatten, laat het weg" / "If you cannot estimate an item, leave it out" (`backend/core/.../food/FoodEstimateService.kt`, `EstimatePrompts` NL/EN/PHOTO_*, around lines 400-450). An item the model leaves out is not even counted as dropped. |
| C3 | Privacy texts contradict each other (Marieke) | CONFIRMED | Settings › Over: "Je gegevens blijven op je eigen netwerk" (`APP_I18N/SettingsDict.kt:87,131`, `frontend/lib/i18n/nl/settings.ts:21`), while the coach, the estimate and the photo send data to the model and the search sends words to Open Food Facts. The opt-in list is also out of date. It says "je calorieën en eiwit per dag (zonder wat je at)" (`APP_I18N/PlanDict.kt:155,449`, `frontend/lib/i18n/nl/week.ts:141`, ADR 0021:469), but since ADR 0025 `get_food_day` sends the entries' names (ADR 0025:23), and the journal, the body spots and photos go as well. |
| C3b | "The coach chat has no disclosure at all" (Marieke) | WRONG | The opt-in screen names what goes and what never goes: `APP_UI/settings/CoachSettings.kt:142-144`. The problem is that it is outdated (C3) and only shown once. |
| C3c | "{provider} is unexplained" (Marieke) | WRONG | It is a placeholder that is filled with the provider's name (e.g. "Google Gemini", `PlanDict.kt:252`) at `APP_UI/food/FoodAdd.kt:315`. Marieke read the dictionary, not a rendered screen. |
| C4 | No "ask your doctor" or no-medical-advice rule in the coach (Ahmed) | CONFIRMED | The chat system prompt (`backend/core/.../planner/CoachChatService.kt:560-610`) has no medical rule. Only the CONSULT block (`:549`, pain → professional, and only when consults are on) and the daily note (`DailyNoteService.kt:208`, "Give no medical advice") have one. The Dagdoel screen asks for a weight-loss pace without any line about a medical condition. The free-text profile notes DO reach the coach (`CoachContext.kt:132` `"notes"`), but the field ("Verder nog", `PlanDict.kt:231`) does not say what to put there. |
| C5 | Interrupted input is lost (Fatima) | CONFIRMED (partly) | `FoodAddStore.open()` clears the text, the photo and the estimate every time the flow opens (`STATE/FoodStores.kt:491-503`). `close()` (`:524`) ends the session, so closing the sheet and opening it again wipes everything, including a paid estimate. Web: the describe text is local `useState` (`frontend/components/food/AddPanel.tsx:61`). An app switch that keeps the process alive keeps the sheet. A process kill loses everything (nothing is persisted). |
| C6 | Photo logging is buried: Eten › Eten toevoegen › Beschrijven › Foto (Fatima) | CONFIRMED | The only add button on Eten is `APP_UI/food/FoodDay.kt:211`. The photo is a secondary control inside `DescribePane` (`APP_UI/food/FoodAdd.kt:311`). The Coach input has a Foto button too (`APP_UI/plan/CoachChatScreen.kt:336`). |
| C7 | No "same as yesterday" (Fatima) | CONFIRMED | No copy-day action exists. "Eerder toegevoegd" exists (`STATE/FoodStores.kt:410`, `openRecent` `:706`), and so do fixed meals with one-tap "Gegeten" (ADR 0022 F15). |
| C8 | Verloop breaks at large text: "6:/35", "krachttraini/ng", stacked switch (Marieke) | CONFIRMED | Snapshot `mobile/ui/build/snapshots/days/iphone-long-ax3.png`. The then/now values have a fixed `width(52.dp)` and wrap (`APP_UI/days/VerloopScreen.kt:199,238`). The day label is `width(72.dp)` and the sport text breaks mid-word (`:307-309`). The week title and the verdict word squeeze into one row (`:261-274`). |
| C8b | The bottom tab bar never grows at large text (Marieke) | WRONG on device | On the iPhone the tab bar is the native SwiftUI `TabView` (`mobile/iosApp/GarminCoach/GarminCoachApp.swift:291`), which has the system Large Content Viewer. The tiny bar in the JVM snapshot is the Compose stand-in. |
| C9 | No carbs per meal or per item (Ahmed, Pieter, Lars) | CONFIRMED | Slot headers show kcal only (`APP_UI/food/FoodDay.kt:239-245`). Every entry has `carbsG` (`FoodResponse.kt`). |
| C10 | "Kan meer zijn" does not say which items lack macros (Ahmed, Lars) | CONFIRMED | `APP_I18N/FoodDict.kt:56`, shown at `APP_UI/food/FoodDay.kt:197`. |
| C11 | The meal slot blocks the add until picked (Emma) | WRONG for today | For today the slot defaults by the clock (`STATE/FoodStores.kt` `defaultSlot()` → `slotByClock`). For another day there is no default, by design (food.md 4.2, "a guessed slot for yesterday would be fake data"). |
| C12 | The coach writes its assumption in Dutch in the English UI (Emma) | FIXTURE-ONLY | The text comes from the shared fixture `mobile/shared/src/commonTest/fixtures/food-estimate-portions.json`. The prompts follow the language (`EstimatePrompts.system(language)` / `photoSystem(language)`). |
| C13 | Dutch internal names leak into the English UI (Emma) | Mostly WRONG | "Over time" and "Strength" are the English screen names. Only "In Over time" (`frontend/lib/i18n/en/status.ts:263`) reads oddly. |
| C14 | "Watch yourself this week" reads as a warning; "Fitter or careful" is odd (Emma) | CONFIRMED, BY DECISION | Frozen words in ADR 0020 §7 (`frontend/lib/i18n/en/status.ts:430-489`, `APP_I18N/WeekDict.kt:137,190`). |
| C15 | Exercise names are in English in the Dutch app (Marieke) | BY DECISION | ADR 0016 glossary: "exercise names stay English" (`APP_I18N/BodyCoachDict.kt:8`). |
| C16 | No "Wandelen" filter chip (Marieke) | FIXTURE-ONLY | The chips are the person's 3 most frequent types (`frontend/components/workouts/WorkoutList.tsx:93-94`). The demo has few walks. |
| C17 | "Stub run/walk", basketball, HRV 62 vs 41, verdict "train hard" next to a "make it easier" card (Pieter, Marieke, Sanne) | FIXTURE-ONLY | Synthetic names and two fixture files that do not describe the same morning. Not a product finding. Real data is needed to judge whether the verdict and a check-in card can disagree (backlog B12). |
| C18 | Protein "nog 48 g" (app) vs "55 van 144" (web) (Lars) | FIXTURE-ONLY | Different fixture days (22 nov vs 1 dec), as Lars noted himself. |
| C19 | Dagdoel "verbruik 2.600" vs chart "verbruik 2.560" (Sanne) | Explicable, unlabelled | The table is the "gemiddelde van je laatste 7 dagen" (`FoodDict.kt:183`). The chart point is a week's figure (`:213`, `"verbruik {kcal}"`). Two windows, and neither label says which. Fixed by the word change in UX8; a "gem." label goes to the backlog. |
| C20 | Settings › Coach shows "Dit kon niet geladen worden" (Ahmed) | FIXTURE-ONLY (no retry is real) | `PlanDict.kt:244`. The screenshot stack does not serve those endpoints. A retry action is missing (backlog, minor). |
| C21 | "Je verbruik", "Niet alles bijgehouden", "leren van je verbruik" are jargon (Sanne, Fatima, Ahmed, Emma: "expenditure") | CONFIRMED | `FoodDict.kt:64,146-147,180-217`; EN `:295,377-378,411-449`. |
| C22 | A 02:00 meal falls on the next day (Ahmed) | CONFIRMED, BY DECISION | `food_entry.calendar_date` in the sync zone (ADR 0022). |
| C23 | Sleep words assume a night (Ahmed) | CONFIRMED | Wording such as "Je nacht is nog niet binnen" and "Korte nacht". Larger rework → backlog. |
| C24 | No training-load or volume trend, no "move a session", no own products, no carb target or fuelling advice (Pieter, Lars, Emma) | CONFIRMED | Absent in the code and the dictionaries. Backlog. |
| C25 | Vandaag is long and full of jargon before food and weight (Sanne, Fatima, Lars, Marieke, Pieter) | CONFIRMED (structure) | Many blocks in `APP_UI/today/TodayScreen.kt`. The order is ADR 0024/0009 design → backlog with a ruling. |
| C26 | Beer is kept by F16, but with unknown carbs (Ahmed's carb counting) | CONFIRMED, BY DECISION | ADR 0022 F16 ("alcoholG left for later"). |

---

## 2. Clusters (weight = number of personas)

1. **Food input loses things or takes too many taps** (Sanne, Fatima, Emma, Lars, owner): dropped items without a name
   (C2), the photo hidden under a tab (C6), interrupted input lost (C5), no "same as yesterday" (C7). → UX3, UX5, UX6;
   backlog B1.
2. **Jargon and the weight-loss frame** (Sanne, Fatima, Ahmed, Emma, Marieke): verbruik/expenditure,
   "Niet alles bijgehouden", "Watch yourself", the weight-loss default. → UX8; backlog B7.
3. **Weight** (Sanne, plus Emma's goal): no entry and no explanation (C1). → UX4; backlog B2.
4. **Trust: privacy and medical care** (Marieke, Ahmed): C3, C4. → UX1, UX2.
5. **Carbs and macros** (Ahmed, Pieter, Lars, Emma): C9, C10, carb target. → backlog B4/B5 (data exists, first item
   after tonight).
6. **Large text** (Marieke): C8. → UX7.
7. **Vandaag is too long, the athlete's frame** (5 personas): C25. → backlog B6 (needs a design ruling, not a night fix).
8. **Sport depth** (Pieter, Emma, Lars): load trend, move a session, fuelling, 1RM. → backlog.
9. **Shift work and day sleep** (Ahmed): C22, C23. → backlog.

---

## 3. Tonight's batch

Rules for every builder: CLAUDE.md applies (Edit/Write only, no sed edit scripts; verification commands for real;
`allWarningsAsErrors`). **Word changes are copied into the ADR word tables that the parity tests parse**
(`frontend/tests/*WordsParity*.test.*`, e.g. `foodWordsParity`, `weekWordsParity`, `photoWordsParity`). Change the
ADR row in the same commit as the words; the architect records the ruling line (section 5). The web follows the app:
every item that exists on both platforms is built on both. NL is the default; NL and EN are given for every word.

### UX1: Honest privacy words (S) · app, web
- **Personas:** Marieke (blocker); privacy is a product value.
- **Problem (verified, C3):** "Je gegevens blijven op je eigen netwerk" (`SettingsDict.kt:87`, web `settings.ts:21`) is
  false when the coach is on, and the opt-in list says "(zonder wat je at)" while `get_food_day` sends entry names
  (ADR 0025:23).
- **Change:**
  - Settings › Over, `privacy` (app `SettingsDict`, web `settings.privacy`):
    - NL: "Je gegevens staan op de server waar deze app draait, niet bij een bedrijf. Geen analyse, geen reclame. Staat
      de coach aan, dan gaat wat je hem vraagt, beschrijft of fotografeert, met een samenvatting van je gegevens, naar
      het taalmodel dat je bij Coach hebt gekozen. Zoekwoorden en barcodes gaan naar Open Food Facts."
    - EN: "Your data is on the server this app runs on, not at a company. No analytics, no ads. When the coach is on,
      what you ask, describe or photograph goes, with a summary of your data, to the language model you chose under
      Coach. Search words and barcodes go to Open Food Facts."
  - `optin.sends` (app `PlanDict.kt:155,449`, web `week.ts:141`, ADR 0021 §10 row):
    - NL: "je herstel, hoe je je voelde, je trainingen, je gewicht, plekken die je meldde, je dagboek, je vrije tijden
      (zonder agendatitels), je recepten, wat je at met de calorieën, wat je beschrijft of fotografeert om te laten
      schatten en wat je de coach vertelt"
    - EN: "your recovery, how you felt, your training, your weight, spots you reported, your journal, your free times
      (no calendar titles), your recipes, what you ate with its calories, what you describe or photograph for an
      estimate and what you tell the coach"
  - The builder checks every read tool in `ChatTools.kt:610-622` against this list and reports any gap. The list must be
    complete, not merely shorter.
- **Acceptance:** no NL or EN dictionary contains "eigen netwerk" / "own network" or "zonder wat je at" /
  "not what you ate". The parity tests are green with the ADR 0021 row updated. An app snapshot of Settings shows the
  new text at default and AX3 sizes without truncation.
- **Risk:** low (words only). It changes ADR 0021 §10 → ruling R-1.

### UX2: A careful coach: no medical advice, ask your doctor (S) · backend, app, web
- **Personas:** Ahmed (blocker); the product brief ("the coach must stay careful").
- **Problem (verified, C4):** the chat prompt has no medical rule (`CoachChatService.kt:560-610`), and Dagdoel asks for
  a weight-loss pace without a doctor line.
- **Change:**
  1. Backend: add a `MEDICAL_RULE` constant in `ChatPrompts`, appended always (consults on or off), with this text:
     "Give no medical advice: no diagnosis, no medication or dose advice, no blood glucose or blood pressure advice.
     When the person mentions a condition or medication (for example diabetes, heart or blood pressure problems,
     pregnancy, an eating disorder), or their notes in the context do, stay careful: for a calorie deficit, a faster
     weight-loss pace or hard training, tell them once in the conversation to check it with their doctor (huisarts),
     and never push a harder session or a bigger deficit. For pain that is sharp, gets worse, or comes with swelling,
     numbness or pain at night, tell them to see a professional." Also add it to the week-planner system prompt if
     that prompt is built separately (the builder checks `PlannerPrompts`).
  2. Profile field "Verder nog" gets a hint under it, new key `profile.notesHint` (app `PlanDict`, web `week.ts`):
     - NL: "Bijvoorbeeld een aandoening, medicijnen of wisseldiensten. De coach houdt er rekening mee, maar geeft geen
       medisch advies."
     - EN: "For example a condition, medication or shift work. The coach takes it into account but gives no medical
       advice."
  3. Dagdoel (app `FoodTarget.kt`, web `TargetView.tsx`), new key `target.medical`, shown under the pace row when the
     target has a deficit (> 0):
     - NL: "Heb je een aandoening of gebruik je medicijnen, bijvoorbeeld voor diabetes? Overleg dan eerst met je
       huisarts hoe snel je afvalt."
     - EN: "Do you have a condition or take medication, for example for diabetes? Check with your doctor first how fast
       you lose weight."
- **Acceptance:** a core unit test asserts that the chat system prompt contains the medical rule both with consults on
  and with consults off (and the planner prompt, if touched). App and web tests show `target.medical` with a deficit
  and hide it with "Gewicht vasthouden". The hint is visible under "Verder nog" on both clients. Parity tests are green.
- **Risk:** low. Prompt text only, no behaviour change in the tools.

### UX3: Name the dropped item and let me still add it; the model no longer leaves out what I named (M) · backend, app, web
- **Personas:** Sanne, Emma, Fatima, the owner (a few cans of beer described in one line).
- **Problem (verified, C2):** `dropped: Int` only; the message blames nobody in particular and offers only
  "Opnieuw beschrijven". The prompts tell the model to leave out what it cannot estimate, uncounted.
- **Change:**
  1. Prompts (NL, EN, PHOTO_NL, PHOTO_EN): replace "Als je een onderdeel niet kunt schatten, laat het weg." with
     "Laat nooit eten of drinken weg dat de gebruiker noemt: geef je beste schatting van de kcal; weet je eiwit,
     koolhydraten of vet niet, zet die dan op null." In EN replace "If you cannot estimate an item, leave it out." with
     "Never leave out food or drink the user names: give your best estimate of the kcal; when you do not know protein,
     carbs or fat, put null." Null macros already pass S1 (and F16 covers kcal above the macros).
  2. Core: `FoodEstimate` gains `droppedNames: List<String>`: the `name` of every raw item that failed S1 and has a
     readable name, cleaned like other text (control characters removed, trimmed, at most 60 characters, at most 10
     names). The `log_food` card's dropped count stays as it is.
  3. REST (additive): `FoodEstimateResponse.droppedNames: List<String>` (default `[]`). `dropped` keeps its meaning.
     Update the ADR 0022 §7 contract and the estimate fixtures on both clients.
  4. Clients: when names are known, the dropped line names them. Under it, one link per name (at most 3) opens Snel
     with that name filled in and the chosen slot kept (`FoodAddStore.openWithQuick`, `STATE/FoodStores.kt:527`; same
     on the web). With no names the old line stays, plus one "Zelf invullen" link that opens an empty Snel.
     - `estimate.droppedNamed.one`: NL "{name} kon de coach niet schatten; het staat er niet bij." EN "The coach couldn't
       estimate {name}; it isn't in the list."
     - `estimate.droppedNamed.other`: NL "{names} kon de coach niet schatten; die staan er niet bij." EN "The coach
       couldn't estimate {names}; they aren't in the list." (names joined with ", " and " en " / " and ")
     - `estimate.addOwn`: NL "{name} zelf invullen" EN "Add {name} yourself"
     - `estimate.addOwnPlain`: NL "Zelf invullen" EN "Add it yourself"
- **Acceptance:**
  - A core test: a reply with an item named "wijn" that fails S1 gives `dropped = 1`, `droppedNames = ["wijn"]`.
  - A prompt test asserts the new sentence in all four prompts and the absence of "laat het weg" / "leave it out".
  - A web-layer test asserts that `droppedNames` is serialised.
  - App and web UI tests: the dropped line names the item, and tapping "{name} zelf invullen" opens Snel with the name
    filled in.
  - The FakeLanguageModel's dropped path (`FakeLanguageModel.kt:59`) carries a name, so the stub stack shows it.
- **Risk:** medium. An additive REST field: the backend lead announces it through the architect (ADR 0022 §7
  amendment F17). The prompt change can make the model guess more; the person still confirms every item.

### UX4: Weight: say where it comes from and how to add it (S) · app, web
- **Personas:** Sanne (blocker), Emma.
- **Problem (verified, C1):** the Gewicht page and Dagdoel say "weeg je" but nowhere say that the weight is read from
  Garmin Connect.
- **Change (words, plus one footnote on Gewicht in the app `WeightPage.kt` and the web `WeightView.tsx`, always shown
  under the chart):**
  - New key `weight.source`:
    - NL: "Je gewicht komt uit Garmin Connect. Geen Garmin-weegschaal? Zet je gewicht in de Garmin Connect-app; het
      staat hier na de volgende synchronisatie."
    - EN: "Your weight comes from Garmin Connect. No Garmin scale? Add your weight in the Garmin Connect app; it shows
      here after the next sync."
  - `weight.none`: NL "Nog geen weegmomenten in Garmin Connect." EN "No weigh-ins in Garmin Connect yet." (the footnote
    explains the rest)
  - `target.learn.weight`: NL "Daarvoor is ook je gewicht nodig: weeg je minstens een keer per week en zet het in Garmin
    Connect." EN "Your weight is needed too: weigh yourself at least once a week and add it in Garmin Connect."
- **Acceptance:** the footnote is shown on Gewicht with data and without data (app and web tests). Parity tests are
  green (ADR 0021 §10 rows updated). The snapshot at AX3 does not truncate.
- **Risk:** low. Open check for the owner: that a weight typed into the Garmin Connect app comes through the Personal
  API weight range. `DateWeightDTO` has no source field, so this can only be confirmed on a real account; it is
  recorded in next-levels. A manual entry in GarminCoach itself is backlog B2 (ruling R-4).

### UX5: Keep unsent food input (S/M) · app, web
- **Personas:** Fatima.
- **Problem (verified, C5):** `FoodAddStore.open()` wipes the describe text, the photo, the estimate result and the
  slot on every open (`STATE/FoodStores.kt:491-503`). Web `AddPanel.tsx:61`.
- **Change:** in memory only (no disk, no server: ADR 0029 "photos never stored" is respected). Opening the add flow
  again on the SAME date, within the same app session and within 3 hours, keeps:
  - the describe text,
  - the attached photo,
  - an unconfirmed estimate result (confirm step, drafts with their edits),
  - the chosen slot and method.

  It is cleared by a successful add, by "Opnieuw beschrijven", by removing the photo, by a different date and by
  logout. The search query may reset as today. Web: lift the describe and estimate state from `AddPanel` into the food
  context so closing the panel keeps it under the same rules. A process kill still loses it (backlog B9).
- **Acceptance:** store tests on both clients: (a) type text, close, reopen on the same date → the text is still there;
  (b) the same after an estimate → the confirm step is back with the same items and no second model call (assert that
  the API was called once); (c) a different date → clean; (d) after a successful add → clean.
- **Risk:** low to medium (state lifecycle). Watch that the Gepland default (`effectiveMethod`) and `ensureOpen` still
  behave (existing tests).

### UX6: Photo from Eten in one tap (M) · app, web
- **Personas:** Fatima (blocker), Sanne, Emma.
- **Problem (verified, C6):** the photo needs Eten › Eten toevoegen › Beschrijven › Foto › Maak een foto.
- **Change:**
  - Next to the primary "Eten toevoegen" on the Eten day (`APP_UI/food/FoodDay.kt:211`; web day view), add a Secondary
    capsule "Foto" (camera icon). It opens the add flow on Beschrijven and immediately starts `attachPhoto`: the camera
    when available, else the library (`canTakePhoto()`); on the web, the file input with `capture`.
  - After the photo, the existing flow continues unchanged: an optional text, "Schat in", the confirm step. The slot
    defaults by the clock for today, as now.
  - Hide the button when the coach is off or no model is linked (the describe pane's off states). On other days the
    button is shown too, and the flow keeps the day the person is looking at (as "Eten toevoegen" does now).
  - Words, key `food.addPhoto`: NL "Foto", EN "Photo". Accessibility label `food.addPhoto.spoken`: NL "Eten toevoegen
    met een foto", EN "Add food with a photo".
- **Acceptance:** UI tests on both clients: tapping "Foto" opens the add flow on Beschrijven with the picker requested
  once (fake picker); cancelling leaves the Beschrijven pane open with no photo; with the coach off the button is
  absent. Snapshots at default and AX5: the two buttons stack at accessibility sizes and nothing overlaps.
  Taps from Eten to an added lunch: Foto, shutter, use, Schat in, N toevoegen (5, down from 8 or 9).
- **Risk:** medium (iOS picker timing from a just-pushed screen). The ui-ux-designer reviews the two-button layout.

### UX7: Verloop › Overzicht readable at large text (S) · app
- **Personas:** Marieke.
- **Problem (verified, C8):** `VerloopScreen.kt:199,238` fixed 52 dp value columns wrap "6:35" into "6:"/"35";
  `:307` 72 dp day column; the sport text breaks "krachttraini/ng"; the week row squeezes the verdict word.
- **Change (follow the existing pattern in `FoodDay.kt` `Gc.a11y.accessibilitySize`):**
  - Then and now values use `softWrap = false` with `widthIn(min = 52.dp)`. At accessibility sizes the values row
    becomes two lines: the values, then the slope.
  - Day rows at accessibility sizes stack the date above the sport and readiness. Sport text uses `.hyphenated()` like
    `EntryLine` (and follows the soft-hyphen note in next-levels item 3).
  - Week rows at accessibility sizes put the verdict word under the title.
  - The segmented control at AX3 is a design question → ui-ux-designer decides in review (it may stay as is).
- **Acceptance:** new snapshots `days/iphone-long-ax3` and `ax5` show no value split across lines and no mid-word break
  in "krachttraining" (a test asserts that the value Text has one line at AX3 via semantics or text layout). The
  default-size snapshot is unchanged.
- **Risk:** low (app only; the web had its mid-word fix in round 4).

### UX8: Plain words: "verbruik" → "verbrand", the "Niet alles bijgehouden" note, two English fixes (S) · app, web
- **Personas:** Sanne, Fatima, Ahmed, Emma.
- **Problem (verified, C14, C21):** jargon in `FoodDict.kt:64,146-147,180-217` (EN `:295,377-378,411-449`), web
  `frontend/lib/i18n/{nl,en}/food.ts`; the English "Watch yourself" and "In Over time".
- **Change (NL / EN):**
  - `food.targetRow.GARMIN`: "op basis van wat je verbrandt volgens Garmin" / "based on the calories Garmin says you burn"
  - `target.how`: "Wat je verbrandt, min wat je wilt afvallen, plus je training." / "What you burn, minus what you want
    to lose, plus your training."
  - `target.expenditure`: "Wat je verbrandt" / "Calories you burn"
  - `target.noneBody`: replace "je verbruik" with "wat je verbrandt" / "your expenditure" with "the calories you burn"
    (rest unchanged)
  - `target.learn.GARMIN`: "…leren we hoeveel je echt verbrandt uit wat je eet en hoe je gewicht verandert…" /
    "…we learn how much you really burn from what you eat and how your weight changes…"
  - `target.history.expenditure`: "verbrand {kcal}" / "burned {kcal}"; `target.history.keyExpenditure`: "verbrand" /
    "burned"
  - `food.incomplete`: "Niet alles ingevuld" / "Not everything logged" (EN unchanged)
  - `food.incompleteNote`: "Vink aan als je vandaag iets niet hebt opgeschreven. Dan telt deze dag niet mee als we
    leren hoeveel je verbrandt." / "Tick this if you didn't log everything today. Then this day doesn't count when we
    learn how much you burn."
  - `incompleteNote` style keys in other dictionaries that say "leren van je verbruik": same wording.
  - EN only: `WeekVerdict.WATCH` / `WEEK_CAREFUL` / `reasonCareful`: "Take it easier this week." / "Take it easier this
    week" / "Take it easier this week ({reason})". `title` / `door` "Fitter or careful" → "Fitter or take care".
    `status.inVerloop` EN "In Over time" → "See Over time". NL unchanged.
- **Acceptance:** no user-facing NL food word contains "verbruik" (a test greps the NL food dictionaries of both
  clients, `rustverbruik` in `target.floorNote` excepted; that one becomes "wat je in rust verbrandt"). The EN word
  "expenditure" no longer appears in the food dictionaries. The EN "Watch yourself" no longer appears. Parity tests are
  green with ADR 0022 and ADR 0020 §7 rows updated.
- **Risk:** low. Rulings R-2 (ADR 0020 frozen words) and R-3 (ADR 0022 words).

---

## 4. Backlog (priority order)

| # | Item | Why | Size |
|---|---|---|---|
| B1 | "Zelfde als gisteren" per meal slot (copy yesterday's entries of that slot to today with one tap and an undo), plus one-tap add from "Eerder toegevoegd" with the last amount | Fatima: 14 taps for a routine breakfast. Fixed meals cover set routines; this covers "the usual" without setup. Needs a copy rule per source (OFF / ESTIMATE / QUICK) | M |
| B2 | Weight entry in GarminCoach itself (manual `weight_entry` source, check-in or Gewicht field, coach tool) | Sanne: people without a smart scale. Needs ruling R-4 (ADR 0021 #5 "weighed in Garmin"), a migration (source column), a REST endpoint, and both clients. First see whether UX4 (Garmin Connect manual entry) is enough for the owner | M/L |
| B3 | Food search: hide or rank "calorieën onbekend" results below products with nutrition; "Zelf invullen" from an unknown result | Owner report today plus Emma. Open Food Facts data quality | S/M |
| B4 | Carbs (and protein) per meal under the slot header and per entry in the editor; name the items with unknown macros in the "kan meer zijn" line | Ahmed, Lars, Pieter. The data exists (C9, C10). First item after tonight; needs a food.md 3.1 design change (ui-ux-designer) | S |
| B5 | Carb target and fuelling: g/kg per day by session load, ride/long-run day advice, coach states grams | Pieter, Emma, Ahmed. Needs an ADR 0022 target extension | L |
| B6 | Vandaag order by the person's goal (food and weight first for weight-loss users), science cards behind "Meer", one goal-progress line ("je zit op schema, nog 4,5 kg") | 5 personas. Contradicts the ADR 0024/0009 layout → design ruling first | M/L |
| B7 | Goal at setup (afvallen / gewicht houden / aankomen) and non-weight-loss words; after an over-target day a week balance line | Emma, Lars (bulk). The pace "hold" exists, but the words assume loss | M |
| B8 | Own products and recipes per 100 g ("Eigen product"), also from "We kennen dit product nog niet"; fixed meal editor showing amounts and macros | Lars blocker for precise loggers | L (migration) |
| B9 | Persist an unsent describe and estimate draft across a process kill (no photo on disk) | Fatima, after UX5 | S/M |
| B10 | Training load trend on Verloop (weekly load, km per week, acute:chronic) and pace/duration in the Trainingen list | Pieter. ADR 0013/0014 extension | M |
| B11 | Move a session in Week ("Verplaats naar…" → existing coach proposal card with the week diff) | Pieter. Reuses `propose_change`, UI work in Week (app and web) | M |
| B12 | One voice on Vandaag: the verdict takes the check-in and the open coach card into account, with a "Waarom" line | Pieter. Verify with real data first (C17 was fixture-only) | M |
| B13 | Shift work: day cut-off per user ("mijn dag begint om"), "slaap" instead of "nacht", the main sleep of the last 24 h, per-day availability | Ahmed. ADR 0022 `calendar_date` and sleep model → ruling | L |
| B14 | Health profile as a structured field (conditions, medication) that the coach must read, beyond UX2's notes hint | Ahmed. Privacy and medical scope → ADR | M |
| B15 | Alcohol as its own nutrient (`alcoholG`), so beer keeps its carbs | Ahmed. Already named in F16 as later | M |
| B16 | Dutch exercise names (or a Dutch subtitle) | Marieke. Contradicts the ADR 0016 glossary → ruling | M |
| B17 | Knee/spot flow: one entry "Mijn … doet pijn", "Opslaan" that looks enabled, clearer "Dezelfde vraag als op Vandaag" | Marieke. The grey Opslaan was not verified in code: check in design review | S |
| B18 | Settings › Coach load-error rows with "Opnieuw" | Ahmed (fixture-only trigger, real missing retry) | S |
| B19 | Strength: pinned key lifts, last 5 sessions, e1RM | Lars | M |
| B20 | Walking progress line ("deze week 3 wandelingen, 5,2 km") | Marieke | S/M |
| B21 | Label Dagdoel chart figures "gem." and a single goal vocabulary (dagdoel / streefgewicht / doel) | Sanne (C19) | S |
| B22 | "Drankjes" quick items (glas wijn, biertje, pint) | Sanne, Emma. After F16 and UX3, see whether still needed | S |

---

## 5. ADR conflicts and rulings needed (architect records them; nothing changes silently)

- **R-1 (UX1) ADR 0021 §10 `optin.sends` and the settings privacy line:** the frozen words no longer match ADR 0025's
  read tools. Ruling: the list follows what the tools actually send. Update the ADR row.
- **R-2 (UX8) ADR 0020 §7 frozen EN words:** "Watch yourself this week" and "Fitter or careful" change in English only.
  NL unchanged.
- **R-3 (UX8, UX2, UX3) ADR 0022 words and §7 contract:** "verbruik" → "verbrand", the incomplete note, the new
  `target.medical`, the estimate words, and the additive `droppedNames` field plus the prompt change (proposed
  amendment F17: "a named item is never left out; a dropped item is named").
- **R-4 (B2) ADR 0021 #5 "Weight is weighed in Garmin":** a manual weight entry in GarminCoach reverses this. Not
  tonight. The owner decides after UX4.
- **R-5 (B6) ADR 0024 / 0009 Vandaag order:** reordering by goal changes the redesign's hierarchy.
- **R-6 (B16) ADR 0016 glossary:** "exercise names stay English".
- **R-7 (B13) ADR 0022 calendar day** in the sync zone vs a personal day cut-off.
- **Note (UX5) ADR 0029** "photos never stored": the draft is kept in memory only, never on disk or the server, so the
  ADR holds. Record that interpretation.
- **Note (UX2):** the daily note already has "Give no medical advice" (`DailyNoteService.kt:208`). The chat now gets the
  same, extended for conditions and medication. ADR 0025 gains one line.
