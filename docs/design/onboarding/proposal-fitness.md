# Onboarding proposal: the fitness, health and nutrition angle

- Status: **proposal** (designer, 2026-12-05), one of three. Brief: `brief.md`. Mock: `mock-fitness.html`, shots in
  `shots-fitness/`.
- Angle: how fitness, health and nutrition apps let a new person in, choose what they want, and live through the
  "no data yet" days. Then a proposal for GarminCoach (iPhone, iPad and web: same steps, same words).
- Synthetic data only. No production code, ADR, contract or schema is changed by this document.

## Part 1. Research

How to read this: **Seen** says what I actually had in front of me. Most app flows are behind an account or an app
install, so for most of them I read the vendor's own help pages and independent teardowns (UX write-ups, Mobbin-style
flow libraries); I did not walk the screens myself. Where a fact comes from a community forum, I say so.

### 1.1 MacroFactor (nutrition coach with an adaptive calorie target)

- **Asks, in order:** a setup wizard builds a "coached program" from goals and preferences: body data and lifestyle
  for a formula estimate of expenditure, then the goal (lose, maintain, gain) and the rate, then the program style.
  Sources: [MacroFactor welcome guide](https://macrofactor.com/welcome/) (seen: the guide's text).
- **No data yet:** it says plainly that the first expenditure is a standard formula that "can considerably over- or
  underestimate", that the estimate "sticks around for a few days" and starts moving after about a week, and that good
  estimates come after 14 to 30 days of logging. Two ways to skip the wait: import the last 30 days from another app,
  or type a known expenditure that overrides the formula
  ([help: initial expenditure too high or low](https://help.macrofactorapp.com/en/articles/206-what-should-i-do-if-my-initial-expenditure-or-recommended-energy-intake-seems-too-high-or-too-low),
  [algorithms and philosophy](https://macrofactor.com/macrofactors-algorithms-and-core-philosophy/); seen: text).
- **What you choose:** three program styles, switchable at any time "without losing data or setting a new goal":
  *Coached* (the app sets the weekly targets), *Collaborative* (the app sets the weekly budget, you set the daily
  split), *Manual* (you set everything; no weekly budget) ([welcome guide](https://macrofactor.com/welcome/)).
- **Value before asking:** the honesty itself. It tells you what the number is now (a guess), when it becomes yours,
  and what speeds that up.
- **Gets wrong:** the setup is long for someone who only wants to log, and the "why this number" lives in long
  articles rather than on the screen.
- **For us:** our dagdoel already works this way (Garmin's expenditure first, adaptive after 14 complete days:
  `docs/adr/0022-food-log-and-target.md:85`, words `target.learn.GARMIN` at `:456`). Borrow the honesty on the
  onboarding screen, and the idea that switching a style never deletes data.

### 1.2 WHOOP (recovery wearable)

- **Asks:** account, profile (demographics), band pairing. WHOOP says it uses the signup demographics as the
  starting point for calibration, so a good fit with its guess calibrates faster
  ([WHOOP: demographic data](https://www.whoop.com/thelocker/ask-whoop-demographic-data); seen: search summary only,
  the page returned 403).
- **No data yet:** the Recovery score is greyed out for about the first four days while it learns your normal range;
  full baselines take weeks ([WHOOP podcast 40 page](https://www.whoop.com/at/en/thelocker/podcast-40-whoop-recovery-maximize-readiness/);
  [community: how long to learn baselines](https://community.whoop.com/t/how-long-does-it-take-for-whoop-to-learn-your-baseline-metrics/359),
  forum). Tiles such as Tonight's Sleep simply do not appear yet
  ([community: Sleep Planner not showing](https://www.community.whoop.com/t/sleep-planner-tonights-sleep-not-showing-up/11589), forum).
- **What you choose:** little at the start; journal behaviours are picked later.
- **Gets wrong:** a grey score with nothing to do and no count of how far along you are; a tile that is missing reads
  as broken, not as "coming".
- **For us:** we do not need a calibration period at all: Garmin already holds months of history and our backfill
  fetches 180 days, newest first (`backend/app/src/main/resources/application.yml:61`,
  `docs/adr/0001-architecture.md:88-90`). That is the strongest thing we can show a new person.

### 1.3 Oura (ring)

- **No data yet:** it starts from population averages and builds a personal baseline; it "can take up to two weeks for
  the Oura App to learn your average values for each contributor"
  ([Oura: readiness contributors](https://support.ouraring.com/hc/en-us/articles/360057791533), seen: text;
  [Oura: how it works](https://ouraring.com/getting-started), seen: text).
- **Value before asking:** the home shows Readiness and Sleep from the first morning, with the learning caveat in help
  pages rather than on the score.
- **Gets wrong:** the score looks equally sure on day 2 and day 20. Nothing on the screen says "this is still a
  population guess" (our mission's third USP point says the opposite: show N, say "not enough data yet").
- **For us:** every early number gets its basis next to it ("je normaal · 28 van 28 dagen"), which our Vandaag
  already does with `learnRows` (`frontend/lib/i18n/nl/status.ts:162-166`).

### 1.4 Garmin Connect (the data source itself)

- **What you choose:** the 2024 redesign made the home ("Today") a card hub where you pick up to five *In Focus*
  panels and up to eight *At a Glance* cards; which cards exist depends on the paired watch
  ([DC Rainmaker walk-through](https://www.dcrainmaker.com/2024/01/garmin-connect-mobile-revamp-walk-through.html),
  [Garmin blog: the new Garmin Connect mobile](https://www.garmin.com/en-US/blog/fitness/new-garmin-connect-mobile/);
  seen: text and screenshots in the review).
- **Gets wrong:** users hide a card and cannot find how to get it back, the edit list shows cards the watch cannot fill,
  and edits reportedly revert
  ([forum: hidden Training Readiness](https://forums.garmin.com/apps-software/mobile-apps-web/f/garmin-connect-mobile-andriod/320902/when-opening-garmin-connect-i-cant-see-some-of-the-items-like-training-readiness-i-must-have-hidden-them-how-do-i-get-them-back-i-have-checked-the-edit-my-day-but-still-not-showing),
  [forum: My Day settings not saved](https://forums.garmin.com/apps-software/mobile-apps-web/f/garmin-connect-mobile-ios/264725/garmin-connect-refusing-to-save-my-day-settings);
  forum reports).
- **For us:** customising per card is the wrong grain (it is what our users already find confusing in Garmin). Switch
  whole functions, keep one fixed place to switch them back, and never offer something the data cannot fill.

### 1.5 Strava

- **Asks:** sport and intent ("what will you use Strava for": train for an event, build a habit; multi-select),
  birthday with a stated reason (age check and safety), then find friends, then record or connect a device
  ([Screens Design: Strava onboarding](https://screensdesign.com/articles/strava-onboarding-design/),
  [Lazyweb: Strava onboarding flow](https://lazyweb.com/canvas/flows/strava/onboarding), 22 steps; seen: captions).
- **Value before asking:** social proof first; the analysis features come after you have seen your own activity.
- **Gets wrong (per the teardown's caution):** location, contacts, notifications and health access asked as one growth
  sequence, so no single permission has a clear purpose at the moment of the system prompt.
- **For us:** ask for each OS permission (notifications, calendars) only from the screen that shows what it gives,
  with "Niet nu" next to it. Our notifications design already says the prompt comes "only from this tap"
  (`docs/design/v4/notifications.md:62`).

### 1.6 Runna (running plans)

- **Asks, in order:** goal, race, self-rated ability, which days you want to run, predicted time, km or mi; then a plan
  introduction with estimated race times "without Runna 1:59, with Runna 1:51", the four run types with coach videos,
  and the first easy run ([UX Collective case study, via the author's newsletter](https://growth-dives.kit.com/posts/growth-dives-how-to-nail-onboarding-a-case-study-of-runna);
  original [uxdesign.cc](https://uxdesign.cc/how-to-nail-onboarding-a-case-study-of-runna-7780ba89c202) returned 403;
  seen: text). Plan setup pre-fills questions from earlier run times
  ([Built for Mars: Runna](https://builtformars.com/company/runna), seen: summary). Onboarding answers set the first
  session's level ([Runna support](https://support.runna.com/en/articles/15231838-how-does-runna-build-your-training-plan-around-your-current-fitness), seen: text).
- **Value before asking:** the plan preview and the predicted time; an unrealistic 5k time is refused, which reads as
  "this app is calibrated".
- **Gets wrong:** about 30 screens and 12 minutes before the home, ending in a paywall
  ([Screens Design: Runna showcase](https://screensdesign.com/showcase/runna-running-training-plans), 26 steps).
- **For us:** the answers must visibly shape the first screen (we can do that live), and every question we can answer
  from Garmin we pre-fill instead of asking (Runna does it with run times; we can do it with fixed sessions and
  sessions per week).

### 1.7 Fitbod (strength)

- **Asks:** goal, experience, equipment (very detailed), training split; then generates the first workout and shows a
  muscle-recovery map ([Fitbod help: getting started](https://help.fitbod.me/hc/en-us/articles/30721771750039-Getting-Started-with-Fitbod-A-New-User-s-Guide),
  [Garage Gym Reviews](https://www.garagegymreviews.com/fitbod-review); seen: text). Tooltips explain the dense
  workout screen on first use; the paywall comes after the first workout is generated
  ([Screens Design: Fitbod](https://screensdesign.com/showcase/fitbod-gym-fitness-planner), seen: captions).
- **Gets wrong:** a long equipment checklist up front for a person who just wants to see what the app does.
- **For us:** branch: only ask about a function when it is switched on; ask the least, show the result at once.

### 1.8 Apple Health and Apple Watch Activity

- **What you choose:** the **Health Checklist** lists features as *Inactive* (each with a way to turn it on) and
  *Active*; it appears on Summary after setup and stays reachable from the profile
  ([Apple: use the Health app](https://support.apple.com/104997), seen: text). *Pinned* lets you edit what Summary
  shows.
- **No data yet:** the Watch asks body data and an activity level, then recommends a first-week Move goal you can
  change any time ([Apple Watch User Guide: track daily activity](https://support.apple.com/en-lk/guide/watch/apd3bf6d85a6/8.0/watchos),
  seen: text).
- **For us:** one list, same words, in onboarding and later in Instellingen; inactive things are not greyed but
  stated ("Uit") with the way to turn them on; a suggested starting value that you can change.

### 1.9 Food trackers: MyFitnessPal and Cronometer

- **MyFitnessPal:** goal selection (multi-select, "Lose weight"), body data, activity level, then the calorie goal; 19
  to 25 steps with a soft trial paywall ([Screens Design: MyFitnessPal](https://screensdesign.com/showcase/myfitnesspal-calorie-counter),
  seen: captions). A UX Collective critique calls the health-data copy "alarming versus calming" and the busy UI a
  delay before the first "magic moment"
  ([How MyFitnessPal became MyFitnessEnemy](https://uxdesign.cc/how-myfitnesspal-became-myfitnessenemy-ffc49b481534),
  seen: search summary, member-only).
- **Cronometer:** targets live in one place (Targets/Profile), with three macro styles (ratios, fixed, keto); you
  choose which nutrients are highlighted on the diary and can reset all to default
  ([Cronometer web quick start](https://support.cronometer.com/hc/en-us/articles/360021897491-Web-Quick-Start-Guide),
  [Cronometer: setting targets](https://cronometer.com/blog/how-to-set-your-macro-and-micronutrient-targets); seen: text).
- **Gets wrong:** both open with weight-loss framing; a person who trains and only wants a protein check meets a diet.
- **For us:** the glossary already bans diet words ("dieet", "te veel", praise and blame; `docs/design/glossary-nl.md`
  Eten section). The weight question offers "Houden" as an equal choice, and Eten can be off entirely.

### 1.10 Welltory (HRV and stress), briefly

- After sign-up a few short stories explain how it works, then the first recommended step is to connect more data
  sources ([Welltory help: getting started](https://help.welltory.com/en/articles/11093263-getting-started-with-welltory),
  seen: text). **Gets wrong:** a story carousel (people skip it) and "connect more" as the first job, before any
  answer.

### 1.11 What the research says, in five lines

1. Value first: show the thing the app will say before asking anything that is not needed for it (Runna's preview,
   Fitbod's first workout).
2. Be honest about the learning period, with a count, not a grey score (MacroFactor yes; WHOOP and Oura no).
3. Switch whole functions, in one list that lives on afterwards (Apple's Health Checklist), not per card (Garmin).
4. Ask only about what is on, and pre-fill from data you already have (Fitbod's branching, Runna's pre-fill).
5. Each OS permission from the screen that shows its use, with a "not now" (the Strava caution).

What none of them can do and we can: **no calibration wait**. The person has worn a Garmin for months; within minutes
of the key we have their last week, and within the first sync their last 180 days.

## Part 2. What exists today (verified in the code)

| Thing | Where | What it means for onboarding |
|---|---|---|
| Invite = admin creates the user with a start password; first login forces a new password | `mobile/shared/src/commonMain/kotlin/dev/garmincoach/mobile/api/SettingsDto.kt:100-110` (`mustChangePassword`), `frontend/components/auth/LoginForm.tsx:39`, `mobile/shared/.../state/SettingsForms.kt:507` (`PasswordForm(initial)`) | There is no invite *link*: step 0 is "log in, choose your password". Onboarding starts after that. |
| Garmin key entered in the app and on the web, one write path | `GarminConnectionController.kt:27` (`PUT /api/garmin/key`), app `SettingsDto.kt:32-37`, `SettingsForms.kt:95` (`GarminKeyForm`); words `frontend/lib/i18n/nl/settings.ts:58-73` | Reuse as is. "Eerste synchronisatie starten" (`settings.ts:73`) becomes automatic after the key is accepted. |
| First sync: 180 days back, 14 for per-day streams, newest first, state saved per chunk | `backend/app/src/main/resources/application.yml:61-62`, `docs/adr/0001-architecture.md:88-90`, "minutes" at `:233` | Progress is readable from `GET /api/sync/status` streams (oldest, newest, backfillComplete; `docs/adr/0001-architecture.md:130`). |
| Baselines need 4 of 7 days (7-day) and 14 of 28 (28-day) | `docs/adr/0004-daily-dashboard-and-readiness.md:28-29` | With backfill, Vandaag's advice is usually computable from the first chunk. |
| First-time setup checklist ("Aan de slag") | `backend/app/src/main/kotlin/dev/garmincoach/app/coach/ServerSetup.kt:57` (steps `GARMIN_KEY, GOAL, MEALIE_SERVER, MEALIE_TOKEN, CALENDAR, COACH_MODEL, COACH_ON`), `:77-90`; endpoints `web/CoachController.kt:238-255`; web `frontend/components/setup/SetupView.tsx:22-36`; app card `mobile/ui/.../screens/today/TodayParts.kt:384-396`, Settings row `screens/settings/SettingsScreen.kt:153-159`; words `frontend/lib/i18n/nl/week.ts:265-283` | The skeleton of an onboarding already exists, as a checklist of links into Settings. This proposal turns it into a guided flow and keeps the checklist as the "resume" list. |
| Coach opt-in, off by default; per-user model and key | `backend/core/.../planner/CoachProfile.kt:26` (`enabled = false`), `docs/adr/0021-week-planner-coach.md:35` (§0), `:763-768` (R16 own key); consent words `week.ts:54, 139-144`; model form `SettingsForms.kt:269` | The coach is a real switch with a legal default. Turning it on = the existing consent + model form. |
| Weight direction (lose, hold, gain) and pace; weigh days; carb guide (off) | `CoachProfile.kt:43, 52, 57`; setup step `GOAL` (`ServerSetup.kt:56-57`) | Existing settings, asked only when Eten is on. |
| Notifications: on by default; workout, body check, Garmin on; week off; weigh-in from the cadence | `backend/core/.../notify/NotificationModels.kt:178-190`; endpoints `web/NotificationController.kt:42-74` | Existing per-type switches; the onboarding sets them with the same words. |
| Food log and daily target | `web/FoodController.kt:82`; target from Garmin calories on 4 of 7 days, adaptive after 14 complete days (`docs/adr/0022-food-log-and-target.md:85, 405, 456`) | No switch today. Eten is a tab (ADR 0024 §4.2). |
| Strength suggestions (Kracht) | `web/StrengthController.kt:25` (ADR 0015) | No switch today. |
| Body spots, pain-aware coach | `web/BodyController.kt:24`, `web/BodyCoachController.kt:26` (ADR 0016) | No switch today. |
| Week plan, fixed sessions, calendars, Mealie | `web/WeekController.kt:49-55`, `web/IntegrationsController.kt:104-162`, profile `fixedSessions` (`web/CoachProfileController.kt:97`) | Week works without the coach (fallback plan, `week.ts:144`). Calendars and Mealie are links that are off until set. |
| Tabs | app `mobile/ui/.../ui/App.kt:67-68` (`TODAY, COACH, FOOD, WEEK, DAYS`), web `frontend/components/ui/AppShell.tsx:18-24` | Hiding a function can hide its tab. |
| Settings root order | web `frontend/app/settings/page.tsx:14-35`, app `SettingsScreen.kt:144-174` | The new "Functies" group slots in after Account. |
| Vandaag without a key / without data | app `TodayParts.kt:153` (key card), web `status.ts:349` ("Nog geen gegevens. Koppel Garmin in Instellingen") | Today's empty state is a sentence and a link. The proposal replaces it with the "data coming in" state below. |

## Part 3. The proposal

### 3.1 The idea in one paragraph

**"Je horloge kent je al."** A short, honest flow (about three minutes, four counted steps) that starts the first sync
as early as possible and lets the person switch whole functions on or off while their data comes in. Every choice
shows, right there, what it gives and what "uit" means. Questions we can answer from Garmin we pre-fill and only ask to
confirm. It ends on a real Vandaag, not a "you're all set" page, and the same list of switches lives on in
Instellingen › Functies.

### 3.2 The flow, step by step (iPhone, iPad, web: same steps, same words)

```
 (existing)        K1          K2               K3                 K4 (only what is on)         K5           K6
 Inloggen  ──▶  Welkom  ──▶  Garmin  ──▶  Wat wil je gebruiken? ──▶ Eten · Week · Coach ──▶ Meldingen ──▶ Klaar ──▶ Vandaag
 eigen          (no count)   Stap 1 van 4  Stap 2 van 4               Stap 3 van 4              Stap 4 van 4  (no count)
 wachtwoord                       │
                                  └─ first sync starts here, runs behind every later step (top line shows it)
```

| Step | Shows | Asks | Skip / back |
|---|---|---|---|
| 0 (exists) | Login, then "Kies je eigen wachtwoord" | password | — |
| **K1 Welkom** | One sentence of what GarminCoach does, a small synthetic Vandaag labelled "Voorbeeld", "about 3 minutes, all changeable later", the language switch | Taal (Nederlands / English) | Primary `Beginnen` |
| **K2 Garmin** | Why the key, that we only read, three ordered steps to make a key in Garmin Connect | the key, optional expiry date | `Later` (quiet). Back to K1 |
| **K3 Wat wil je gebruiken?** | The function list with switches and smart defaults (§3.3); one row at a time opens a preview of what it gives and what "uit" means; the sync line on top | switches | `Verder` (Primary). Nothing is required |
| **K4 Over jou** | One short screen per function that is on and needs an answer, in this order: **Eten** (lose / hold / gain, pace), **Weekplan** (fixed sessions found in Garmin, sessions per week, agenda's), **De coach** (only when switched on: consent, then the model) | only those | Each has `Later`. A function switched off skips its screen. |
| **K5 Meldingen** | A sample notification as it will look on the lock screen; the types that apply to what is on | OS permission, from the Primary tap only | `Niet nu` |
| **K6 Klaar** | "Wat we al kennen": what is ready now and what grows (counts) | — | Primary `Naar Vandaag` |

Progress: an eyebrow line "Stap 2 van 4 · Functies" and four short ink segments (filled = done). Named steps instead of
dots, because K4's length varies with the switches and dots would lie. The count only covers K2 to K5.

Resume: the onboarding state lives on the server (§3.8), so closing the app at K3 and opening the web later continues at
K3. A second device after completion goes straight to Vandaag.

### 3.3 The switchable functions, defaults, and what "uit" means

Garmin-gegevens and the advice (Vandaag, Verloop, Trainingen, Dagboek) are the base and always on. The rest:

| Functie (NL name) | Default | Off means (UI) | Off means (coach) | Off means (notifications) | Data |
|---|---|---|---|---|---|
| **Even checken** (morning check-in, ADR 0008 / 0024 §4.3) | Aan | No check-in card or prompt on Vandaag; the advice no longer says "voorlopig"; Wat werkt drops the "your verdict vs the sensor" patterns | The coach does not ask how you feel or fill it in | — | Answers you gave stay; nothing new is asked |
| **Pijn en stijfheid** (spots, ADR 0016) | Aan | No "Er doet iets pijn" row, no spot follow-ups on Vandaag | Does not ask about spots; guardrails for open spots still apply while a spot is open | T3 "Even checken" (spot) off | An open spot stays until you close it (the switch row says "1 plek open") |
| **Eten en dagdoel** (ADR 0022) | Aan | Eten tab hidden (four tabs), `+` hidden, Eten readout gone from Vandaag, meals gone from the week plan | Gets no food context, never proposes a food entry | — | Garmin's food stream keeps syncing; your entries stay |
| ↳ Koolhydraten voor je training (`carbGuide`) | Uit (existing default, `CoachProfile.kt:52`) | No carb number or fuelling note | — | — | — |
| **Gewicht** (ADR 0021 §7, 0022 F25) | **Smart:** Aan when Garmin has a weigh-in in the last 90 days, else Uit | Gewicht readout and page hidden, weigh days off | Does not talk about weight | T2 weegmoment off | Weight keeps syncing. With Eten on and Gewicht off, the dagdoel stays on Garmin's expenditure and never becomes adaptive (the screen says so) |
| **Weekplan** (ADR 0021) | Aan | Week tab hidden, no Sunday draft | Does not propose plan changes | T5 Je week off | Fixed sessions are kept |
| ↳ Agenda's | Uit until linked | — | Free/busy not used | — | — |
| ↳ Maaltijden uit Mealie | Shown only when the server has Mealie; Uit until linked | — | — | — | — |
| **Kracht** (ADR 0015) | **Smart:** Aan when Garmin has ≥ 2 strength trainings in the last 8 weeks, else Uit | No Kracht row in Verloop › Trainingen, no "Kracht: 2 voorstellen" on Vandaag | Does not propose weights | — | Strength sets keep syncing |
| **De coach** (ADR 0021 §0, 0025, 0027) | **Uit** (legal default; turning it on goes through the existing consent) | Coach tab stays, showing what the coach does and `Coach aanzetten`; no daily note on Vandaag; Eten loses Beschrijven and photo | — | — | Nothing leaves the server (existing §0 wording) |
| **Meldingen** (ADR 0031) | Existing defaults (`NotificationModels.kt:178-190`): on; workout, body check, Garmin on; week off | per type, as Instellingen › Meldingen | — | — | — |

Rules behind the table:
- **Off hides and silences; it never deletes and never stops the sync.** Turning a function on later shows its history
  at once (MacroFactor's "switch without losing data"). This keeps ADR 0001's "store everything raw" intact.
- **Smart defaults say why.** A row with a smart default carries its reason under the name: "Aan, want we zien 14
  krachttrainingen in 8 weken." Until the activities are in, the row says "We kijken nog in je Garmin" and starts Uit;
  when the sync finds strength sessions later, Vandaag's prompt slot (priority list, ADR 0024 §1 item 5) offers it once:
  "We zien krachttraining in je Garmin. Kracht aanzetten?"
- **No disabled-looking rows** (v4 §4: disabled controls are hidden, not greyed): an off function is a row with "Uit"
  in ink, never dimmed.
- **Dependencies are stated, not enforced silently:** Maaltijden needs Eten and Weekplan; switching Eten off folds the
  Maaltijden sub-row away and the line says "Maaltijden in je weekplan gaan mee uit."

### 3.4 Each screen, its interactions, and its Dutch words

Words follow `docs/design/glossary-nl.md` (je, sentence case, no exclamation marks, "kennismaken" never "onboarding",
"de coach" never "AI", "melding" never "notificatie", "ophalen" for the sync in running text). New word proposed for
the glossary: **functie / functies** = a part of the app you can switch on or off; never "module", "feature" or
"onderdeel" (that word is taken by food items).

#### K1 Welkom

| Key | NL | EN |
|---|---|---|
| welcome.title | Welkom bij GarminCoach | Welcome to GarminCoach |
| welcome.lede | Elke ochtend één zin: wat je lijf vandaag aankan, en waarom. | Every morning one sentence: what your body can take today, and why. |
| welcome.deck | We leren uit je Garmin wat voor jou werkt. | We learn from your Garmin what works for you. |
| welcome.sample | Voorbeeld | Example |
| welcome.time | Dit duurt ongeveer 3 minuten. Alles kun je later aanpassen in Instellingen. | This takes about 3 minutes. You can change everything later in Settings. |
| welcome.start | Beginnen | Start |

Interaction: the sample is the real Vandaag component with synthetic data (verdict, stair, two answer rows), static,
labelled "Voorbeeld" in the eyebrow. Not a carousel (people skip carousels: research §1.10). The language switch is the
existing two-segment control and changes the screen in place (crossfade 150 ms).

#### K2 Garmin koppelen

| Key | NL | EN |
|---|---|---|
| garmin.eyebrow | Stap 1 van 4 · Garmin | Step 1 of 4 · Garmin |
| garmin.title | Koppel je Garmin | Connect your Garmin |
| garmin.lede | Met je eigen sleutel halen we je gegevens op. We lezen alleen: we zetten nooit iets in Garmin. | With your own key we fetch your data. We only read: we never put anything into Garmin. |
| garmin.step1 | Open de Garmin Connect-instellingen › | Open the Garmin Connect settings › |
| garmin.step2 | Maak een sleutel aan en kies hoe lang hij geldig blijft. | Create a key and choose how long it stays valid. |
| garmin.step3 | Plak hem hieronder. Garmin toont hem maar één keer. | Paste it below. Garmin shows it only once. |
| (existing) settings.connection.keyLabel / expiryLabel | Garmin Personal API-sleutel / Verloopdatum (optioneel) | |
| garmin.connect | Koppelen | Connect |
| garmin.later | Later | Later |
| garmin.ok | Gekoppeld. We halen je laatste 180 dagen op; je laatste week is er meestal binnen een paar minuten. | Connected. We're fetching your last 180 days; your last week usually arrives within a few minutes. |
| (existing) invalidKey / expiredKey | Garmin heeft de sleutel geweigerd. Vervang hem door een nieuwe. | |

Interaction: the three steps are numbered because they are ordered. Paste from the clipboard fills the field; the key
is masked after paste. `Koppelen` = `PUT /api/garmin/key`, then `POST /api/sync` without a second tap. Success: the
button row becomes the `garmin.ok` line (results inline, never a toast; v4 §4), success haptic once, and after 600 ms
the next step pushes. Failure: the existing words under the field, focus to the field, error haptic. `Later` goes to K3;
the sync line then says "Nog niet gekoppeld · Koppelen ›".

#### K3 Wat wil je gebruiken? (the centre of the flow)

| Key | NL | EN |
|---|---|---|
| features.eyebrow | Stap 2 van 4 · Functies | Step 2 of 4 · Features |
| features.title | Wat wil je gebruiken? | What do you want to use? |
| features.lede | Wat uit staat, zie je niet en hoor je niet van de coach. We halen alles wel op, dus later aanzetten werkt meteen. | What's off you won't see, and the coach won't bring it up. We still fetch everything, so turning it on later works at once. |
| sync.line | Ophalen · {n} van 180 dagen | Fetching · {n} of 180 days |
| sync.lineWeek | Je laatste week is binnen | Your last week is in |
| sync.done | Alles is binnen · {n} dagen | Everything is in · {n} days |
| sync.failed | Ophalen lukte niet. We proberen het zo opnieuw. | Fetching failed. We'll try again shortly. |
| f.checkin / .sub | Even checken / Elke ochtend 3 vragen. Je antwoord telt mee in je advies. | Quick check / Three questions every morning. Your answer counts in your advice. |
| f.checkin.off | Uit: je advies komt alleen uit je Garmin. | Off: your advice comes from your Garmin only. |
| f.body / .sub | Pijn en stijfheid / Meld een plek, dan vragen we elke dag hoe het gaat. Je advies houdt er rekening mee. | Pain and stiffness / Mark a spot and we ask every day how it is. Your advice takes it into account. |
| f.body.off | Uit: je ziet geen "Er doet iets pijn" op Vandaag. | Off: you won't see "Something hurts" on Today. |
| f.food / .sub | Eten en dagdoel / Hou bij wat je eet, met een dagdoel uit je verbruik in Garmin. | Food and daily target / Log what you eat, with a daily target from your Garmin expenditure. |
| f.food.off | Uit: geen tab Eten, en de coach praat niet over eten. | Off: no Food tab, and the coach doesn't talk about food. |
| f.weight / .sub | Gewicht / Je gewicht uit Garmin Connect, met je weegdagen. | Weight / Your weight from Garmin Connect, with your weigh days. |
| f.weight.why.on / .off | Aan, want we zien {n} weegmomenten in 90 dagen. / We zien nog geen gewicht in je Garmin. | On, because we see {n} weigh-ins in 90 days. / We don't see any weight in your Garmin yet. |
| f.week / .sub | Weekplan / Een plan voor je week, rond je vaste trainingen en je agenda. | Week plan / A plan for your week, around your fixed sessions and your calendar. |
| f.week.off | Uit: geen tab Week. | Off: no Week tab. |
| f.strength / .sub | Kracht / Een voorstel zodra je zwaarder kunt. | Strength / A suggestion as soon as you can go heavier. |
| f.strength.why.on / .off / .wait | Aan, want we zien {n} krachttrainingen in 8 weken. / We zien nog geen krachttraining. / We kijken nog in je Garmin. | On, because we see {n} strength sessions in 8 weeks. / We don't see strength training yet. / Still looking in your Garmin. |
| f.coach / .sub | De coach / Een gesprek met je coach en elke dag een korte notitie. Hij gebruikt een taalmodel. | The coach / A conversation with your coach and a short note every day. It uses a language model. |
| f.coach.off | Uit: er gaat niets naar buiten. Je weekplan maken we dan uit je vaste trainingen. | Off: nothing leaves the server. We then build your week plan from your fixed sessions. |
| features.on / .off | Aan / Uit | On / Off |
| features.next | Verder | Continue |

Interaction:
- **Row anatomy** (one ruled list on `bg`, not a card per row: anti-pattern "one block per item"): name 600 · line
  under it in `ink2` · switch at the right (48 × 28, `edge` outline, ink fill when on; the web's existing `.nf-switch`,
  `frontend/components/notify/notify.css:21-26`). The switch toggles; tapping the name or line opens the row.
- **Open row = preview.** One row open at a time. It shows a 1:1 crop of the real component that the function adds
  (Eten readout "Nog 820 kcal · nog 48 g eiwit"; Kracht line "Goblet squat: volgende keer zwaarder"; the coach note),
  drawn with the person's own data when it is in, else synthetic and marked "Voorbeeld"; under it the "Uit:" line.
  Opening: height grows 200 ms `cubic-bezier(.2,.7,.2,1)`, content fades in 150 ms; Reduce Motion: instant.
- **Toggling** fills the switch (150 ms), selection haptic, and the reason line changes in place ("Uit" / "Aan").
  Dependent sub-rows (Koolhydraten, Agenda's, Mealie) unfold under their parent when it is on.
- **The coach row** does not flip to Aan directly: it opens the consent (K4c) because ADR 0021 §0 needs an explicit
  yes; returning without "Zet aan" leaves it Uit.
- **Sync line** at the top: text plus a 2 pt bar (`band` track, `ink` fill) that steps forward per chunk, no animation
  loop. Announced politely at "Je laatste week is binnen" and "Alles is binnen" only (not per chunk).
- **Wide (web ≥ 900 px, iPad ≥ 900 pt):** two columns. Left: the list (38rem). Right: **"Zo ziet je Vandaag eruit"**, a
  live Vandaag at real size that adds or removes blocks as switches change (Eten readout, Gewicht readout, Even
  checken card, coach note). At 3440 px the preview uses the wide Vandaag ledger layout, so the width is used for
  the real thing rather than for margins.

#### K4a Eten: wat wil je met je gewicht? (only when Eten is on)

| Key | NL | EN |
|---|---|---|
| food.eyebrow | Stap 3 van 4 · Eten | Step 3 of 4 · Food |
| food.title | Wat wil je met je gewicht? | What do you want with your weight? |
| food.choices | Afvallen / Houden / Aankomen | Lose / Hold / Gain |
| food.pace (existing profile words) | Afvaltempo · 0,25 / 0,5 / 0,75 kg per week | |
| food.target | Je dagdoel begint bij {kcal} kcal: je verbruik in Garmin, min je tempo. | Your daily target starts at {kcal} kcal: your Garmin expenditure, minus your pace. |
| food.learn | Na 14 volledig bijgehouden dagen leren we wat je echt verbrandt. Nu: 0 van 14. | After 14 fully logged days we learn what you really burn. Now: 0 of 14. |
| (existing) target disclaimer | een schatting om op te sturen, geen voorschrift | |
| food.later | Later kiezen | Choose later |

Interaction: the three choices are a segmented track (one tap = chosen, no extra save; nothing pre-picked, as the
check-in rule says). The target number appears under the choice as soon as Garmin's calories for 4 of the last 7 days
are in; before that the line says the existing `target.noneBody` sentence. Changing the pace crossfades the number
(150 ms). The weekly-weigh line appears only when Gewicht is on.

#### K4b Weekplan: je vaste trainingen (only when Weekplan is on)

| Key | NL | EN |
|---|---|---|
| week.eyebrow | Stap 3 van 4 · Weekplan | Step 3 of 4 · Week plan |
| week.title | Je vaste trainingen | Your fixed sessions |
| week.lede | Dit zien we steeds terug in je Garmin. Klopt het? | We keep seeing this in your Garmin. Is that right? |
| week.found | {sport} · {dag} {tijd} · {min} min | Basketbal · dinsdag 20:00 · 90 min |
| week.foundWhy | {n} van de laatste 8 weken | {n} of the last 8 weeks |
| week.yes / week.no | Vaste training / Niet vast | Fixed session / Not fixed |
| week.add | Vaste training toevoegen | Add a fixed session |
| week.perWeek | Trainingen per week | Sessions per week |
| week.perWeekWhy | Je deed er gemiddeld {n} in de laatste 8 weken. | You did {n} on average in the last 8 weeks. |
| week.calendar | Agenda's op deze iPhone gebruiken (app) / Geheime iCal-link toevoegen (web) | |
| week.calendarWhy | Dan plannen we niet over je afspraken heen. We lezen alleen bezet en vrij, nooit titels. | Then we don't plan over your appointments. We only read busy and free, never titles. |

Interaction: each suggestion is a row with a two-segment track `Vaste training | Niet vast`, unanswered at rest.
Pre-filled "Trainingen per week" is a stepper with the history average. Agenda's: the iOS calendar permission comes only
from the tap on that row (ADR 0023 words: "Toegang geven"), with `Niet nu` beside it.

#### K4c De coach (only when the person switched it on in K3)

Reuses the existing consent sheet word for word (`optin.title` "Coach aanzetten", `optin.lead`, "Gaat mee" /
"Nooit", `optin.off`; `frontend/lib/i18n/nl/week.ts:54, 139-144`) and then the existing model form
(`SettingsForms.kt:269`), with the Gemini preset first. If the server has no model and the person has no key, the
screen says one line, "Hiervoor heb je een sleutel van een taalmodel nodig. Je kunt de coach later aanzetten in
Instellingen › Coach." with `Later` as the only way on (no dead end, no browser).

#### K5 Meldingen

| Key | NL | EN |
|---|---|---|
| notify.eyebrow | Stap 4 van 4 · Meldingen | Step 4 of 4 · Notifications |
| notify.title | Wil je een seintje? | Want a nudge? |
| notify.lede | Hooguit {cap} per dag, nooit tussen {van} en {tot}. (defaults 2, 21:30, 07:00: `NotificationModels.kt:147-149`) | At most {cap} a day, never between {from} and {to}. |
| notify.sample | (lock-screen card) GarminCoach · Basketbal is binnen. Hoe ging het? · actions `Ging goed` / `Zwaar` (existing `feel.*`) | |
| notify.types | the existing type words of Instellingen › Meldingen, only for functions that are on | |
| notify.enable | Meldingen aanzetten | Turn on notifications |
| notify.notNow | Niet nu | Not now |

Interaction: the sample card is drawn as the system shows it (opaque, `surface`), with the person's last Garmin activity
when it is in. The OS prompt comes from the Primary tap only. Web: the same screen; on iPhone Safari without a Home
Screen install it shows the existing `notify.install` line instead of the button.

#### K6 Klaar

| Key | NL | EN |
|---|---|---|
| done.title.ready | Je advies voor vandaag staat klaar. | Your advice for today is ready. |
| done.title.waiting | Je gegevens komen binnen. | Your data is coming in. |
| done.learn (existing label) | Wat we al kennen | What we already know |
| done.row.normal | Je normaal · {n} van 28 dagen | Your normal · {n} of 28 days |
| done.row.works | Wat werkt · {sport} al, {sport2} {n} van 5 | What works · {sport} already, {sport2} {n} of 5 |
| done.row.target | Dagdoel · uit je verbruik in Garmin, leert na 14 dagen | Daily target · from your Garmin expenditure, learns after 14 days |
| done.row.checkin | Even checken · telt mee vanaf je eerste antwoord | Quick check · counts from your first answer |
| done.change | Je keuzes staan in Instellingen › Functies. | Your choices are in Settings › Features. |
| done.go | Naar Vandaag | Go to Today |

Interaction: the rows fill in as the sync moves (each count crossfades 150 ms). `Naar Vandaag` replaces the flow with
the tab shell; Vandaag plays its one daily entrance (v4 §7). No confetti, no celebration screen.

### 3.5 "First sync still running": Vandaag while the data comes in

The person may tap `Naar Vandaag` after one minute. Vandaag then:
- **Top line** (the one freshness control, v4 §5): "Ophalen · 34 van 180 dagen" instead of "Bijgewerkt 07:12"; the ↻
  is hidden while it runs.
- **The answer area is reserved at its final size** (anti-pattern "a lone Loading line"), as static `band` blocks
  (no shimmer). Each block fills as its data lands; newest-first backfill means the verdict usually lands first.
- **Before the verdict can be computed** (no last sleep yet, or fewer than 4 of 7 days): the headline is the existing
  pending wording, "Je advies komt met je slaap" (`frontend/lib/i18n/nl/status.ts:151-152`), and under it the "Wat we al kennen" rows from K6.
- **Never a centred "No data yet".** The coach note (if on) says nothing until it has a context; the Coach tab says
  "De coach leest nog mee. Over een paar minuten kent hij je laatste week."
- **When the sync fails:** "Ophalen lukte niet. We proberen het zo opnieuw." with `Nu ophalen`, the existing button.
- **Brand-new Garmin user** (key works, little history): the rows count honestly ("Je normaal · 3 van 28 dagen"), and
  the verdict waits as above. No population averages are passed off as personal (research §1.3).

### 3.6 Changing your mind later: Instellingen › Functies

- A new group **Functies** directly after Account (web `frontend/app/settings/page.tsx:21`, app `SettingsScreen.kt:161`):
  the same rows, words, switches and previews as K3, the same smart-default reasons, and the dependency lines. A switch
  saves on tap (commit per field, as D79's Meldingen page); the result line sits in the row ("Eten staat uit. Je tab
  Eten is weg.").
- Under the list one row **"Opnieuw kennismaken"** that runs K1–K6 with the current values filled in.
- The existing **Aan de slag** row stays, now meaning "steps you skipped": it lists K2 (if skipped), K4a/b/c for
  functions that are on but unanswered, and the notification permission. Same checklist component, new step ids.
- Every switch is in the app (owner rule "app settings parity"); nothing says "go to the web".
- Each hidden tab is reachable from its row: "Eten staat uit · Aanzetten" is the only door back, no dead links
  elsewhere (Vandaag's doors to a hidden function are removed, not greyed).

### 3.7 Motion, accessibility, platforms

- **Motion budget** (v4 §7 holds): step push = native (slide, 30 % parallax; web 200 ms crossfade + 8 px rise);
  switch 150 ms; row open 200 ms; number crossfade 150 ms. Reduce Motion / `prefers-reduced-motion`: all instant,
  crossfades kept at 0. Nothing loops; the sync bar steps per chunk.
- **Haptics:** selection on a switch or track; success once when the key is accepted; error on a refused key.
- **Accessibility:** the step eyebrow is part of the `h1` label ("Stap 2 van 4, Functies, Wat wil je gebruiken?");
  focus moves to it on each step; switches are `role="switch"` with the name as label and the line as description;
  sync progress is a polite live region at two moments only; tracks are radio groups. Dynamic Type to AX5: the switch
  moves under the name, the reason line wraps; nothing truncates.
- **iPhone:** full-screen cover over the tab shell; `Later` / `Niet nu` are quiet text buttons at the bottom next to the
  one Primary (D6: one ink button per screen).
- **iPad:** the same cover; ≥ 900 pt shows the live Vandaag preview on the right (K3, K4a, K5).
- **Web:** route `/welkom`, shown after the first login (instead of today's `/setup` offer); 360 px one column;
  ≥ 900 px the two columns; wide: the preview column grows into the wide Vandaag layout.

### 3.8 What it asks of the backend (high level, for the architect's ADR)

1. **Per-user function switches** ("functies"): checkin, body, food, weight, week, strength, plus the existing coach
   `enabled`. Stored per user with RLS like every data table; read by both clients, by the coach context builder
   (`CoachContext` leaves out what is off), by the notification planner (T2/T3/T5 follow their function) and by the
   setup checklist. Whether these are columns on `coach_profile` or their own table is the architect's call; the
   existing `carbGuide` and `weighDays` precedent puts profile switches on `coach_profile`.
2. **Onboarding state per user**: the step reached and a completed-at, so any device resumes and a second device skips
   it. `setup_dismissed_at` (`CoachProfile.kt:45`) means "hide the checklist" and should stay separate.
3. **Setup steps**: `SetupStepId` (`ServerSetup.kt:57`) gains steps for the new screens (or is replaced by the onboarding
   state); `done` stays derived from real state.
4. **History facts for smart defaults** (read-only, derived): strength sessions in 8 weeks, weigh-ins in 90 days,
   recurring activity slots (sport, weekday, start, minutes, weeks seen) and average sessions per week. One small read
   endpoint, or computed by the clients from `/api/workouts` and `/api/weight`; the recurring-slot detection is better
   in core (one implementation for both clients).
5. **First-sync progress**: readable from `GET /api/sync/status` today; a derived "days fetched of days planned" field
   would save both clients the arithmetic (optional).
6. **No change** to the key path (ADR 0002), the consent (ADR 0021 §0) or what is synced.

### 3.9 Open questions for the owner (each with a recommendation)

1. **Must every new user bring their own language-model key for the coach?** ADR 0021 R16 says yes, which makes the
   coach the hardest step for a non-technical friend. *Recommendation:* keep R16 for now and keep the coach Uit by
   default; K4c offers `Later` without a dead end. Decide separately whether the owner may share a household model.
2. **Eten on or off by default?** *Recommendation:* on (it is a tab and the dagdoel needs nothing but Garmin), with
   "Houden" as an equal choice and no pre-picked direction.
3. **Hide the tab when a function is off, or show it with an "uit" page?** *Recommendation:* hide Eten and Week; keep
   the Coach tab (the heart, ADR 0024 §4.2) with a page that explains and offers `Coach aanzetten`.
4. **Does "off" stop fetching that data?** *Recommendation:* no. Off hides and silences only; turning on later works at
   once with history.
5. **Smart defaults from Garmin history (Kracht, Gewicht): yes?** *Recommendation:* yes, always with the reason shown,
   and a one-time Vandaag offer when the evidence arrives later.
6. **May Pijn en stijfheid be switched off?** It feeds safety guardrails. *Recommendation:* yes, but an open spot stays
   active until closed and the row says so.
7. **Should the admin preset functions when creating a user?** *Recommendation:* no for now; the person chooses.
8. **Does the coach chat "kennismaken" (intake) still run after onboarding?** *Recommendation:* yes, for free text
   (what you want to achieve, notes); onboarding only collects the structured basics, so the coach's first message
   can skip what it already knows.
9. **Replace the web's after-login `/setup` page with `/welkom`?** *Recommendation:* yes; `/setup` stays as the
   "Aan de slag" resume list.

### 3.10 Anti-patterns this proposal avoids (and two new ones)

Avoided: story carousel; centred "No data yet"; greyed-out disabled rows; a card per option; pre-picked answers;
confetti and celebration; bundled permission prompts; a second ink button on a screen; diet/valence words; "AI"
framing.

Proposed new entries for `design-anti-patterns.md`:
- "A score shown on day 2 with the same confidence as on day 200 (population averages passed off as yours)." It is the
  wearable default; it hides that the number is a guess. Show the basis and the count next to it.
- "An onboarding that ends on a 'You're all set' page with confetti instead of the first real screen." Generic
  product-tour output; the first real answer is the reward.
