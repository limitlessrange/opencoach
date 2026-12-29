# ADR 0033: Onboarding for new users, switchable functions, and a real v1 without a Garmin

Status: **Accepted** (2026-12-05; owner answers `proposal.md` §12.1; the two choices the owner may overrule later stand as
written: manual entry closes once a Garmin is connected (§5.3, §5.5), manual strength sessions do not feed Kracht
progression in v1 (§5.5, §14)). Proposed by the architect 2026-12-05. Design source: `docs/design/onboarding/proposal.md` (§2-§9, §14) and
`voorstel.html`; owner answers `proposal.md` §12.1 (binding). Build plan: `docs/design/onboarding/plan.md`.

## Context
Users are invite-only (ADR 0018 §1, ADR 0019 §6): the admin creates a user with a *beginwachtwoord*, the person picks a
password at first login (`frontend/components/auth/LoginForm.tsx:60-72`) and then lands on Vandaag with the five fixed
tabs (`mobile/ui/src/commonMain/kotlin/dev/opencoach/mobile/ui/App.kt:62-68`, `frontend/components/ui/AppShell.tsx:18-24`)
and, on the web, a one-time "Aan de slag" offer (`LoginForm.tsx:65-71`, steps `backend/app/.../coach/ServerSetup.kt:77-91`).
Nothing asks what the person wants to use, and a person without a Garmin gets a nagging banner
(`frontend/components/status/TodayView.tsx:208-216`, `frontend/lib/i18n/nl/status.ts:349`), no advice on a good day
(`backend/core/.../call/TodayCall.kt:32-35`), no way to record weight (`backend/app/.../web/WeightController.kt:14`,
GET only) or a workout (`web/WorkoutController.kt:27,44`, GET only), and never a daily food target
(`docs/adr/0022-food-log-and-target.md:76,89`).

Owner decisions (2026-12-05, binding):
1. People without a Garmin get a real v1: **manual weight**, a **day advice from the check-in alone** (honest, never a
   fake recovery score), a **calorie start from body data** until the adaptive target can learn, and **manual workouts**.
   Apple Health is not in scope.
2. **Eten** defaults on only with Garmin food on ≥ 7 of the last 28 days; **Gewicht** only with a Garmin weigh-in in the
   last 90 days; the reason shows on the row; a switch never flips by itself.
3. **"Uit"** hides the Eten and Week tabs (and their parts of Vandaag), the coach gets nothing about them, their
   notifications stop; nothing is deleted and the Garmin sync never stops. The Coach tab always stays.
4. Own language-model key per user, as today ("Later" in step 3).
5. Notifications are not in the flow (offered later, in context).
6. Existing users never see the flow; everything stays on for them; they get Instellingen › Functies.

Standing rules that bind this ADR: settings parity (every setting in the app, never "go to the web"), identical words on
web and app (parity tests parse §12/§13; `node tools/words.mjs` copies them), one Garmin key per person, the ADR 0002 §6
filter unchanged, no CORS, Garmin is read-only.

## Decision

### 1. Three Garmin modes (derived, never stored as such)
Core gets `enum class GarminMode { CONNECTED, PENDING, NONE }` and a port `GarminModes.mode(userId)`; the app adapter
derives it per request from two facts:
- **CONNECTED**: a key is stored for the user: `GarminConnectionService.connection(userId).state` is anything but
  `NOT_CONNECTED` (`backend/app/.../connection/GarminConnectionService.kt:16`), the environment key of the owner included.
  `INVALID`/`EXPIRED` stay CONNECTED (their data exists; the existing key-error words apply).
- **NONE**: no key, and the person answered "Nee" to "Heb je een Garmin?" (`user_onboarding.garmin_answer = 'NO'`, §8).
- **PENDING**: no key, answer "Ja" or not answered (an existing user who removed their key, a new user who chose "Later
  koppelen", an invited user before the flow).

The mode is read by: the call (§5.2), the manual-entry endpoints (§5.3, §5.5), the coach context and consent list
(§3.3), notifications (§3.3), the setup checklist (§3.3), `GET /api/functions` (§9). Saving a key (ADR 0002's single
writer, `PUT /api/garmin/key`) is unchanged: it makes the mode CONNECTED by derivation; nothing else is written.

### 2. The flow (iPhone, iPad, web: same steps, same words)
```
first login → [0] Kies je eigen wachtwoord (exists, server gate, unchanged)
            → WELCOME   Welkom                       Beginnen → GARMIN   ·  Later → finish(LATER)
            → GARMIN    Stap 1 van 3 · Garmin        Ja → key form → Koppelen (PUT key, then POST /api/sync) → Verder
                                                     Ja → Later koppelen → FUNCTIONS
                                                     Nee → "Zonder Garmin" screen → Verder zonder Garmin → FUNCTIONS
            → FUNCTIONS Stap 2 van 3 · Functies      switches (commit per tap), direction (optional) → Verder → COACH
            → COACH     Stap 3 van 3 · De coach      Zet aan → Kennismaken → finish(DONE), Coach tab
                                                     Zonder coach verder / Naar Vandaag / Later → finish(DONE), Vandaag
```
1. **Who sees it.** `GET /api/onboarding` says `show: true` exactly when the user has no `user_onboarding` row with
   `completed_at` set. V46 (§8) gives every existing user a completed row (`completed_via = 'EXISTING'`): a user who
   chose a password (`app_user.must_change_password = false`, `V13__multi_user.sql:24`) or has at least one row in any
   user data table at migration time (E25). Users created by `AuthBootstrap` (the placeholder owner with logins off,
   the environment admin on an empty table: `backend/app/.../auth/AuthBootstrap.kt:12,31-39`) get a completed EXISTING
   row and all-on functions at creation. Users created by the admin (`UserAdminService.create`,
   `backend/app/.../auth/UserAdminService.kt:39`) get nothing and see the flow at their first login, right after the
   password page.
2. **States and writes.** `step ∈ {WELCOME, GARMIN, FUNCTIONS, COACH}`. Every navigation writes the step the person is on
   (`PUT /api/onboarding {step}`), back navigation too; going back never undoes a saved choice. Each control saves on tap
   (Garmin answer, key, switch, direction, consent) through its own endpoint (§9). The flow ends only through
   `POST /api/onboarding/finish {via}`: `LATER` from Welkom, `DONE` from step 3 (any of its exits). There is no other exit
   control in steps 1-3 (step 2's defaults are an answer; step 1 has "Later koppelen" / "Verder zonder Garmin").
3. **Step 1 sub-state** is derived from `GET /api/functions` (`garmin`, `garminAnswer`): answer null → the Ja/Nee track;
   YES + PENDING → the facts and the key form; YES + CONNECTED → the result line `garmin.ok` and "Verder"; NO → the
   "Zonder Garmin" screen. "Ja" then "Nee" (or back) rewrites the answer; `409 GARMIN_CONNECTED` once a key is stored.
   After a successful `PUT /api/garmin/key` the client calls `POST /api/sync` without a second tap (202 and 409 are both
   success here; 503 shows the existing sync words). No auto-advance (VoiceOver focus would move under the person).
4. **Resume on another device.** Progress lives on the server only. At start (after the session and password gate) and
   whenever the app returns to the foreground / the web tab regains focus, each client reads `GET /api/onboarding`:
   `show: true` opens the flow at `step` (with the step-1 sub-state of 3), `show: false` closes an open flow and shows
   Vandaag. Two devices mid-flow: each control is its own write, the last write wins, nothing merges; the other device
   catches up on its next read. A killed app or closed tab resumes at the stored step; nothing is lost.
5. **Presentation.** App: a full-screen cover over the shell (iPad the same, two columns at ≥ 900 pt). Web: route
   `/welkom` in the 38rem settings column (two columns at ≥ 900 px, proposal §5). The web's after-login `/setup` offer
   (`LoginForm.tsx:65-71`, `SETUP_CHECK_KEY`) is removed: after login and the password page the web goes to `/welkom`
   when `show`, else to `next`. "Aan de slag" stays as the "still open" list (Vandaag prompt slot and the top of
   Instellingen), filtered per §3.3.
6. **Endings.** No "klaar" page. Coach off: Vandaag. Coach on: after "Zet aan" the result line (`coach.onDone`,
   `frontend/lib/i18n/nl/week.ts:149`) and "Kennismaken" opens the Coach tab, where the model writes its existing
   opening (R37); "Naar Vandaag" beside it. Without a model: one sentence + the existing model form (app pushed page,
   web inline); "Later" leaves the coach off.
7. **Words, motion, accessibility** as proposal §4, §6, §7 (binding for the designer's D92-D94); the words are §12.

### 3. Function switches
#### 3.1 Which, and where they live
Three switches: **Weekplan** (`week`), **Eten** (`food`), **Gewicht** (`weight`). The coach is not a switch: it stays
`coach_profile.enabled` (`backend/core/.../planner/CoachProfile.kt:26`), changed only through the consent; the Functies
page shows it as a navigating row. Always on (no switch): Vandaag's advice, Even checken, Pijn en stijfheid, Verloop
(Trainingen, Kracht, Dagboek, Wat werkt).

Stored in `user_functions` (§8), one row per user: `week_on`, `food_on`, `weight_on`, `food_chosen`, `weight_chosen`,
`week_chosen` (the person touched it), `defaults_from` (`EXISTING | EVIDENCE | PLAIN`), `fixed_at`. Core:
`FunctionsService` is the **only** writer (`fix`, `set`); `ActiveFunctions(week, food, weight)` is the value every
consumer reads (one read per request or job).

#### 3.2 Defaults, fixed once
- **Not fixed yet** (no row): `GET /api/functions` returns `fixed: false` and the defaults computed live (below). Nothing
  is written by a GET.
- **Fixed** at the first of: `PUT /api/onboarding {step: FUNCTIONS}`, `POST /api/onboarding/finish`, any
  `PUT /api/functions/{name}`. `fix` inserts the row from the defaults of that moment (`ON CONFLICT DO NOTHING`).
- **Defaults** by mode at the fix moment:

| Mode | Weekplan | Eten | Gewicht | defaults_from |
|---|---|---|---|---|
| existing user (V46, bootstrap) | Aan | Aan | Aan | EXISTING |
| CONNECTED | Aan | Aan iff `foodDays28 ≥ 7` | Aan iff `weighIns90 ≥ 1` | EVIDENCE |
| PENDING or NONE | Aan | Uit | Uit | PLAIN |

- **Evidence** (read-only, derived; never stored):
  - `foodDays28` = distinct calendar dates in [today − 28, today − 1] with a `garmin_food_day` row whose `kcal > 0`
    (ADR 0022 §4, V21). `foodKnown` = the `FOOD_LOG` stream's `oldestSyncedDate ≤ today − 28` or its backfill is complete.
  - `weighIns90` = distinct calendar dates in [today − 90, today] with a `weight_entry` row (Garmin only; manual weigh-ins
    of §5.3 never count as Garmin evidence). 90 = `NotificationDefaults.WEIGH_IN_RECENT_DAYS`
    (`backend/core/.../notify/NotificationModels.kt:151`). `weightKnown` = the `WEIGHT` stream's `oldestSyncedDate ≤
    today − 90` or its backfill is complete.
  - Positive evidence is known as soon as it is stored; "none" only once known. Streams sync one after another
    (`backend/core/.../sync/SyncService.kt:341-346`, order `SyncStream.kt:14-26`: weight after activities, the food log
    last, one request per day), so at step 2 Eten is often still `WAITING` and starts Uit.
- **A switch never flips by itself.** After `fix`, `*_on` changes only through `PUT /api/functions/{name}` (invariant
  I3). Evidence that arrives later changes only the reason line (`FOUND`).

#### 3.3 What "Uit" means (the server respects, the clients hide)
"Uit" hides and silences. It never deletes a row and never changes what is synced (`SyncPlanner` and `SyncService` do
not read the switches). **The REST API of an off function keeps answering** (old clients, data kept); the server only
changes what it initiates or sends out. Turning a function on shows its history at once.

| | Weekplan uit | Eten uit | Gewicht uit |
|---|---|---|---|
| Tabs (app tab bar, web sidebar) | no Week | no Eten, no `+` (app `+`, web header `+`) | — |
| Vandaag | no "Gepland" row, no draft door, no session bits | no Eten readout | no Gewicht readout, no door to the weight page |
| Coach context (`PlannerContexts.context`, `backend/core/.../planner/PlannerContexts.kt:88`; keys of `CoachContext.toMap`, `CoachContext.kt:77-140`) — keys **absent**, not null | `sessionsThisWeek`, `calendar`, `usualPerWeekOver8Weeks`, `rules`; profile `sessionsPerWeek`, `fixedSessions`, `earliest`, `latestEnd`, `bufferMinutes` (`CoachContext.kt:148-171`) | `nutrition`, `recipes`; profile `mealSlots`, `dislikes`, `fixedMeals` | `weight`; profile `weightGoalKg`, `weightGoalDate`, `weighDays` |
| Coach tools (`ChatTools.specs`, `ChatTools.kt:96-97`; specs `:728`, `HubTools.kt:255`, `BuilderTools.kt:346`) — not offered, and the dispatcher refuses a call to one with `TOOL_OFF` | `get_week`, `get_day`, `get_free_slots`, `propose_change`, `set_workout_status`, `request_week_draft`, `schedule_workout` | `get_food_day`, `log_food`, `edit_food`, `delete_food`, `search_food_products`, `search_recipes`, `set_fixed_meal` | `get_weight_trend` |
| `show_link` (`ChatTools.kt:696` routes) refuses | `week` | `food`, `food:<date>` | `weight` |
| `update_profile` refuses the fields (`INVALID_PROFILE`-style tool error) | the Weekplan profile fields above | `mealSlots`, `dislikes`, `fixedMeals`, `carbGuide`, `weightPaceKgPerWeek` | `weightGoalKg`, `weightGoalDate`, `weighDays` |
| Daily note (ADR 0027) | follows the context; the prompt gets `functionsOff` | same | same |
| Consent "Gaat mee" (§3.4) loses | `FREE_TIME` | `RECIPES`, `FOOD`, `ESTIMATES` | `WEIGHT` |
| Notifications (`NotificationPlanner.active`, `NotificationPlanner.kt:51-52`) | T5 "Je week" never | — | T2 "Weegmoment" never |
| Week planner | no Sunday draft (`CoachScheduler.kt:33` skips the user), no adjust proposals (ADR 0021 §4.3), no T5 | plans no meals, writes nothing to Mealie; stored planned meals stay | — |
| Food target (ADR 0022 S2) | today's plan items do not count; today's training day is classified from the Garmin activities done today only, and the long-day spread is unchanged (E21) | — (no target is shown) | none: the target keeps using weigh-ins |
| "Aan de slag" (`ServerSetup.kt:81-90`) | no `CALENDAR` | no `MEALIE_SERVER`, `MEALIE_TOKEN` | `GOAL` only while Eten or Gewicht is on |

Further rules:
- The weight direction lives in `profile.weightDirection` (a new key of `profileMap`, `CoachContext.kt:190`; the
  profile's value, null = not chosen), sent whenever Eten **or** Gewicht is on; `nutrition.weightDirection` stays as well
  while Eten is on. Both leave the context only when Eten **and** Gewicht are off; `update_profile` then refuses
  `weightDirection` too (E24).
- The context carries `"functionsOff": ["FOOD", …]` (fixed order WEEK, FOOD, WEIGHT; absent when empty) and the chat,
  planner and note prompts get one rule: "The person turned these parts of the app off. Do not bring them up; if the
  person asks, say they can turn them on in Instellingen › Functies." (EN equivalent.)
- **Mode ≠ CONNECTED:** the context omits `body.loadRatio` and `body.weekVerdict`, carries `"garmin": "NONE"`, and the
  prompts get: "There is no Garmin data. Never mention recovery, sleep, HRV, readiness, Body Battery or training load.
  Today's call comes from the check-in only." `RECOVERY` leaves the consent list. T1 (workout) and T4 (Garmin) never
  fire. "Aan de slag" drops `GARMIN_KEY` for NONE (PENDING keeps it).
- **Hidden routes on the clients:** a direct URL or a stale deep link to an off function (web `/food…`, `/week…`,
  `/gewicht`) shows one line `fn.hidden.<fn>` with a link `fn.hidden.link` to Instellingen › Functies; the app opens
  Vandaag. No push or coach link points there (both are suppressed above).
- **Meldingen:** rows of types listed in `hidden` (§9) are not shown; their stored values stay and return when the
  function comes back. The footnotes `fn.notify.hidden` / `fn.notify.hidden.garmin` and the Details line follow E52.
- **Tab order** stays Vandaag · Coach · [Eten] · [Week] · Verloop; the app's ⌘1-n follow the visible tabs in that order.
  The shell reads `GET /api/functions` before it draws its tabs; while it loads the last known value is used (app: the
  in-memory store of the session; web: the `gc-fn` cookie, E57; first launch: all five), never a flash of a missing
  Coach tab.

#### 3.4 The consent list follows the switches
The existing `optin.sends` (ADR 0021 §10, `frontend/lib/i18n/nl/week.ts:141`) becomes a composition of twelve parts,
decided by the server (`GET /api/functions` `coachSends`, in this order): `RECOVERY, FEEL, WORKOUTS, WEIGHT, SPOTS,
JOURNAL, GOALS, FREE_TIME, RECIPES, FOOD, ESTIMATES, CHAT`, minus §3.3's removals. Clients join the part words (§12.4)
with ", " and the last with " en " / " and " (`list.and`). With all twelve the composed text equals `optin.sends`
exactly in both languages (a parity test asserts it). `coachOff` lists the off functions; when non-empty the card shows
"Staat uit" with `optin.offList` ({list} = the function names joined the same way), `optin.offList.one` for exactly one
(E4). With Weekplan off, `optin.off` is
replaced by `optin.offNoPlan` (the original promises a week plan without the coach). Shown in step 3 and on the existing
coach page (Instellingen › Coach), on both clients.

#### 3.5 Instellingen › Functies (both clients, settings parity)
A new root group directly after Account (web `frontend/app/settings/page.tsx`, app
`mobile/ui/.../screens/settings/SettingsScreen.kt`): one navigating row `settings.functions` with the value
`settings.functions.value` ({n} = `onCount`, the coach included) → the page: `fn.settings.lede`, the three switch rows
(name, consequence line, reason line, switch; the same rows as step 2), the row "De coach · Aan/Uit ›" (pushes the
existing coach page: consent and model), the Garmin line (NONE: `fn.noGarmin` + door `fn.connectGarmin` → app
Instellingen › Koppelingen › Garmin, web `/settings#garmin` (E55); PENDING: no lead line (E53), the same door + the quiet
button `fn.noGarminAnswer`, which writes `answer: NO`), while Eten is on and for mode ≠ CONNECTED or an existing
`body_profile` the door `fn.bodyData` (§5.4) under the Eten row (E13), and
the footnote `fn.settings.notify` (this page only, E52). A switch saves on tap; the row shows `fn.done.<fn>.<on|off>` as
its result line, from the write's own 200 body (E58); a failed save returns the switch and shows `fn.saveFailed` +
`fn.retry`.

#### 3.6 The `why` line of a row (server-decided, `GET /api/functions`)
For `food` and `weight` (Weekplan has no reason, `why: null`), first match:

| Condition | `why.code` (`n`) |
|---|---|
| the person changed this switch (`*_chosen`) | null |
| mode NONE | null (the row's consequence line is the no-Garmin variant) |
| mode PENDING | `NO_KEY` |
| on, `defaults_from = EVIDENCE`, evidence ≥ threshold | `FOOD_DAYS` (`foodDays28`) / `WEIGH_INS` (`weighIns90`) |
| on (otherwise) | null |
| off, evidence ≥ threshold | `FOUND` (n) |
| off, known | `FOOD_NONE` / `WEIGHT_NONE` |
| off, not known | `WAITING` |

Thresholds: food 7, weight 1. While not fixed, the same table applies to the live defaults.

### 4. The first sync
`GET /api/sync/status` (`backend/app/.../web/SyncController.kt:21-27`) gains `backfill` (null when the mode is not
CONNECTED):
- `daysPlanned` = `garmincoach.sync.backfill-days` (`application.yml:61`, 180). Never hard-coded on a client.
- `daysIn` = min over the `SLEEP` and `HRV` streams (the advice streams, early in the order) of `today −
  oldestSyncedDate + 1`, clamped to [0, daysPlanned]; 0 for a stream without `oldestSyncedDate`. Backfill is newest first
  (ADR 0001 §"Plan per run" 2, `docs/adr/0001-architecture.md:88-90`).
- `daysWithData` = distinct dates in [today − daysPlanned + 1, today] with a `sleep` row.
- `normalNeeds` = `ReadinessModel.BASELINE_28D_MIN_DAYS` (14, `backend/core/.../dashboard/ReadinessModel.kt:21`).
- `complete` = every stream's `backfillComplete`.
- `active` = the first sync is running for this person (E18): `FirstSync.running`. The strip on Vandaag, the first-sync
  headline and the note's wait read `active`, never `complete` (a stream that keeps failing never completes).

Strip states (clients, first match; words §12.3): PENDING → `strip.noKey` · `strip.connect` in flow steps 2-3 only
(Vandaag keeps its existing key banner, E12); NONE → no strip;
`lastRun.status = FAILED`, not running, `daysIn < daysPlanned` → `strip.failed` + existing sync/key error words +
`strip.retry` (`POST /api/sync`); `daysIn < daysPlanned` → `strip.progress` with sub `strip.sub.start` (daysWithData 0),
`strip.sub.learning` (< normalNeeds), `strip.sub.known`; `daysIn = daysPlanned`, not complete → `strip.rest` +
`strip.sub.rest`; complete with `daysWithData ≥ normalNeeds` → `strip.done`/`strip.doneOne`; complete with fewer →
`strip.done` + `strip.sub.short`/`strip.sub.shortOne` ({k} = normalNeeds − daysWithData). Shown in steps 2-3 (any
CONNECTED state) and on Vandaag under the top line while `active` is true; on Vandaag the "Alles binnen" state shows
only in the session that saw `active` turn false with `complete` true (in memory). Polled with the existing sync-status
read (no new poll). (E18 replaces "while `complete` is false".)

**Vandaag during the first sync** (mode CONNECTED, `active`, `daysWithData < normalNeeds`, call `INSUFFICIENT_DATA`):
headline `today.first` / `today.firstDeck` instead of the pending words (`today.waitDeck` while nothing was ever fetched: ADR 0048
R36); the check-in works and counts. **The daily note
waits** (ADR 0027 amendment N5): while `active` is true `GET /api/coach/note` answers `NONE` without a model call, and the
note slot shows `today.coachReading` when the coach is on and the last run did not fail (R36: nothing is being read then).

### 5. Without a Garmin: the v1 features
#### 5.1 What changes for modes NONE and PENDING
- **NONE:** Vandaag's top line ends in ` · ` + `nog.top`; no "Nog geen gegevens" banner; no strip; the check-in is the
  first read; no Presteren/Herstel/Slaap answers, no doors to them, no "Wat we al kennen", no Wat werkt door; Kracht
  shows only with open advice, as today (`TodayView.tsx:108`). Never a score, never "je horloge".
- **PENDING:** the existing banner stays (it asks for the key); the call (§5.2) and manual entry (§5.3, §5.5) work.
- Both: Verloop › Trainingen shows the manual list (§5.5); Gewicht can be entered (§5.3); Eten can get a start target
  (§5.4).

#### 5.2 The day advice from the check-in alone (amends ADR 0009 §5.3)
`CallInput` gains `checkinOnly: Boolean` (default false), set by `CallAssembler.assemble`
(`backend/core/.../call/CallAssembler.kt:23-37`, the one place `/api/home` and `/api/status` build the call) to
`mode != CONNECTED`. `Call` gains `basis: CallBasis` (`GARMIN | CHECKIN`). In `TodayCall.decide` (the one function):
- `checkinOnly = true`: readiness, the five signs, the load ratio, the week verdict and yesterday's activities are
  **ignored** (signs are returned as five `NO_DATA`); only today's check-in energy (`CheckIn.energy` 1..5,
  `backend/core/.../checkin/CheckIn.kt:8-12`) and the open parts with today's answers count.
- **Base** = `NORMAL` when the check-in has an energy **or** any `COMPLAINT` cap exists; otherwise
  `status: INSUFFICIENT_DATA`, `level: null`, `reasons: []`. GO is impossible.
- **Caps** as ADR 0009 §5.3 (`TodayCall.kt:118-121`, `:134-144`): `ENERGY_LOW` 1 → EASY, 2 → NORMAL; `COMPLAINT` per
  kind/severity, WORSE today → at most EASY, PAIN + BAD → REST. Level = min(base, caps). Reasons by §5.4 order; only
  `COMPLAINT` and `ENERGY_LOW` can appear (no READINESS, ALL_IN_LINE, REST_PAID_OFF, WEEK_*, SIGN_WORSE, LOAD_HIGH,
  HARD_YESTERDAY). No new `ReasonCode`.
- `checkinOnly = false`: unchanged, bit for bit (every existing `TodayCall` test stays as is).

Resulting table (words §13.1; existing level words `status.ts:20`, reason fragment `status.ts:123`):

| Situation (basis CHECKIN) | Level | Headline | Under it |
|---|---|---|---|
| no check-in, no capping spot | `INSUFFICIENT_DATA` | `nog.ask.s1` / `nog.ask.s2` | Even checken |
| energy 3, no capping spot | NORMAL, no reason | `nog.ok.s1` / `nog.good.s2` | `nog.honest` |
| energy 4-5, no capping spot | NORMAL, no reason | `nog.good.s1` / `nog.good.s2` | `nog.honest` |
| energy 2 (and nothing lower) | NORMAL + ENERGY_LOW | existing NORMAL headline | existing because line + `nog.honest` |
| energy 1, or a spot capping at EASY | EASY + reason | existing EASY headline | existing because line + `nog.honest` |
| PAIN + BAD | REST + COMPLAINT | existing REST headline | existing because line + `nog.honest` |
| a capping spot, no check-in | the cap | existing headline | existing because line + `nog.honest` |

The coach context's `body.todaysCall` carries `basis`. The REST field is `call.basis` (§9). Property test: invariant I2.

#### 5.3 Manual weight
- **Who:** `PUT` only while the mode is not CONNECTED (`409 GARMIN_CONNECTED` otherwise: a Garmin user enters weight in
  Garmin Connect, which syncs). `DELETE` always (the person may remove old entries).
- **Store:** `manual_weigh_in (user_id, calendar_date, weight_kg, entered_at)`, one per day (a second entry for the same
  date replaces it); date in [today − 31, today] in the user's zone; kg 30.0-300.0 with one decimal (the
  `CoachProfile.validated` range, `CoachProfile.kt:65`). Never written into `weight_entry` (V14) and never sent to Garmin.
- **Reads:** `WeightQueries.readings`/`latest` (`backend/core/.../port/WeightQueries.kt:11-19`) return Garmin and manual
  readings; `WeightReading` gains `source: GARMIN | MANUAL` (manual timestamp = `entered_at`). `WeightTrend.dailyValues`
  (`WeightTrend.kt:81-82`): on a date with a Garmin reading the Garmin readings win; otherwise the latest manual one.
- **Feeds** everything weight feeds today: the weight page and Vandaag readout, S2's `W`, the F24 slope and grip, T2's
  default (`lastWeighIn`, `NotificationModels.kt:167-172`), the coach's `weight` facts, and Week's `weighIn: DONE` (ADR
  0022 F25.2 now reads "a weigh-in of that date", either source).
- **After connecting a Garmin:** the field disappears (`canEnter: false`, `nog.weight.fromGarmin`); manual entries stay
  and keep counting on days without a Garmin weigh-in.

#### 5.4 The calorie start from body data (amends ADR 0022 §2 S2 and §3)
**Data** (`body_profile`, §8, one row per user, all four required): `heightCm` 120-230 (integer), `birthYear` (age 18-100
at save), `sex` `MALE | FEMALE | UNSAID`, `activity` `SITTING | STANDING | HEAVY` (daily life without workouts:
workouts already add S2's training adjustment). Plus a weight: S2's `W` (7-day average of daily values, else the latest
weigh-in) **with the latest weigh-in at most 30 days before today**; else no estimate (`targetNeeds: WEIGHT`). The form
writes a weight through §5.3 when the person fills one in there (so Eten works with Gewicht off).

**Formula** (Mifflin-St Jeor resting expenditure × a daily-life factor), core `BodyEstimate` (pure, one function):
```
A    = year(today in the user's zone) − birthYear
RMR  = 10·W + 6.25·heightCm − 5·A + s        s: MALE +5, FEMALE −161, UNSAID −78 (the midpoint)
PAL  = SITTING 1.3, STANDING 1.5, HEAVY 1.7
E_b  = min(5000, RMR · PAL)                  (a formula is not trusted at the extremes)
```
**Guards** (all inside ADR 0022's S2; `TargetCalculator.calculate` stays the one target function, `TargetCalculator.kt:87`):
1. **Order of `E`:** `E_a` when available (source ADAPTIVE), else `E_g` (GARMIN), else `E_b` (new source **BODY**), else
   none (NONE). `E_b` is never used while `E_g` exists, so a connected Garmin takes over once it has 4 of 7 days
   (`ExpenditureEstimator.kt:86-87`).
2. **Floor:** `floor = max(1200, ceil(B))` where `B` = the Garmin BMR mean when Garmin reported one, else `RMR` when body
   data and `W` exist (`TargetCalculator.kt:94` takes the new `bmrKcal`). The floor only rises; the target is never
   below the person's estimated resting expenditure.
3. **Deficit and surplus caps, pace, direction, training adjustment, carb guide:** unchanged (`TargetCalculator.kt:133-161`).
4. **Hand-over to the adaptive target:** `E_a`'s clamp (`ExpenditureEstimator.kt:99`) uses `E_g` when it exists, else
   `E_b` when it exists (`[0.75·E_b, 1.25·E_b]`), else none (as today). Its smoothing seed (`:100`) is the previous stored
   `E_a`, else `E_g`, else `E_b` when it exists (`E_a = 0.8·E_b + 0.2·clamped`: no jump on the hand-over day; `E_g` as a
   seed since 2026-12-25, ADR 0022 F30.3), else none. A kept `E_a` (F24.3, F24.8.2) falls back to `E_g`, else `E_b`. A complete day without Garmin kcal
   stays "≥ 1200 kcal logged" (`ExpenditureEstimator.kt:62`). Manual weigh-ins (§5.3) give the slope.
5. **No body data, no target:** `target: null`, source NONE, and `targetNeeds` says what is missing (`BODY` or
   `WEIGHT`); the UI never guesses (ADR 0022 S2 last line stands).
6. **Under 18:** refused at save (`400 BODY_UNDER_18`): no target; logging works.

`food_target_day.source` gains `BODY` (V47 replaces the V22 check, `V22__food_log.sql:41`). Every consumer of
`ExpenditureSource` handles BODY: core `TargetCalculator.kt:9`, `ExpenditureEstimator`, the coach context
`nutrition.source`; web `frontend/components/food/TargetView.tsx`, `frontend/lib/api.ts`; app
`mobile/shared/.../api/FoodDto.kt`, `.../text/FoodText.kt` (three new word rows, §11 F30). An unknown source on an old
client reads as NONE (a missing word is never shown). Property test: invariant I1.

#### 5.5 Manual workouts
- **Who:** create and edit only while the mode is not CONNECTED (`409 GARMIN_CONNECTED`); delete always.
- **Fields:** `date` (today − 31 … today), `kind` (`PlannedKind`, `backend/core/.../planner/PlanModels.kt:38-51`; words
  `kind.*`, `week.ts:21-29`), `minutes` 1-600 (the `planned_workout` range, `V16__week_plan.sql:59`), `intensity`
  `EASY | NORMAL | HARD` (words `intensity.*`, `week.ts:18-20`), `distanceKm` optional 0.1-300 and only for RUN,
  CYCLING, WALK, SWIM, `title` optional ≤ 60 characters (no control characters). No free note, no sets.
- **Store:** `manual_workout` (§8), never in `activity` (Garmin ids are the natural key there) and never sent to Garmin.
  `GET /api/workouts/{id}` never resolves a manual id.
- **Plan done-marking:** a manual workout marks a plan item done **only when it is entered from that item**
  (`planItem`): the server sets that item DONE through the existing manual status path in the same transaction (plan
  row: `WeekPlannerService.setWorkoutStatus`, `WeekPlannerService.kt:201`; occurrence: `OccurrenceService.setStatus`,
  `OccurrenceService.kt:56`; both as `backend/app/.../web/WeekController.kt:91-104` calls them) and stores the link. Deleting the workout returns a still-DONE linked
  item to PLANNED (MOVED when it was moved). `DoneMatcher` (`DoneMatcher.kt:26-55`) is unchanged: it never sees manual
  workouts. In Week and on Vandaag, "Gedaan" on an item opens the manual sheet prefilled (date, kind, minutes,
  intensity, title) for mode ≠ CONNECTED; "Alleen afvinken" keeps the existing PATCH.
- **Feeds:**

| Feeds | How |
|---|---|
| Verloop › Trainingen | the group "Zelf ingevoerd" (`GET /api/workouts/manual`), above the Garmin list when mode ≠ CONNECTED, below it otherwise; a row opens the edit sheet |
| Verloop weeks (`weeks[].sports`) | `sessions` +1 per workout, `distanceMeters` + distanceKm·1000, `load` unchanged; typeKey by kind: STRENGTH `strength_training`, RUN `running`, BASKETBALL `basketball`, YOGA `yoga`, CYCLING `cycling`, WALK `walking`, MOBILITY `yoga`, SWIM `lap_swimming`, OTHER `other` |
| Coach `history.last14Days`, `get_activities` | rows with `"source": "MANUAL"`, the mapped `type`, `minutes`, `intensity`; no `load`, no `id` (so `show_link workout:` cannot point at one), never the title |
| Fallback planner usual week (`PlannerContexts.kt:115-121`, `FallbackPlanner.kt:22`) | counted by kind like activities |
| Plan done-marking | only via `planItem` (above) |

  **Not fed** (they need Garmin measurements): training load and the acute:chronic ratio, `HARD_YESTERDAY`, Wat werkt
  effects, Fits, the week verdict (ADR 0020), Kracht progression (ADR 0015 needs per-set FIT data), the T1 push.
- **After connecting a Garmin:** manual workouts stay, marked "Zelf ingevoerd", deletable; a day may then show a manual
  and a Garmin session for the same training (accepted; the person can delete the manual one).

#### 5.6 Connecting a Garmin later
One place: Instellingen › Koppelingen › Garmin (the existing key form); Functies carries the door (§3.5). After the key:
the client calls `POST /api/sync`, the mode is CONNECTED, the strip appears on Vandaag, the call's basis becomes GARMIN
(with the first-sync words of §4), manual entry closes (data stays), Gewicht and Eten keep their switches (a switch never
flips; their `why` now follows Garmin evidence), and the food target moves from BODY to GARMIN once `E_g` exists.

### 6. Safety invariants (`agent-os/standards/testing/test-levels.md` "Safety invariants")
Each: one predicate over the whole result, the one function, its entry points, and a property test written with the
function (seeded worlds incl. states that break other rules; soundness, liveness, a non-vacuity count, an oracle that
does not call the code under test).

- **I1 Calorie start inside S2.** *Predicate:* for every world (heightCm 120-230, age 18-100, sex, activity, W 30-300 with
  a weigh-in 0-60 days old, Garmin `E_g`/BMR present or not, a stored previous `E_a` or not, every valid direction/pace,
  intensity, carb guide on/off): (a) the source is ADAPTIVE / GARMIN / BODY / NONE by the order of §5.4.1; (b) with BODY,
  `E` equals `min(5000, RMR·PAL)` of the oracle within 1e-6; (c) `target ≥ max(1200, ceil(B))` with `B` per §5.4.2;
  (d) the S2 properties of ADR 0022 §2 hold (deficit ≤ each cap, target non-increasing in pace for LOSE, ≥ E − 1000);
  (e) `target == null` iff no `E`; (f) with `E_g` null and `E_b` present a newly learned `E_a` lies in
  `[0.75·E_b, 1.25·E_b]` before smoothing; (g) `E_b` is non-decreasing in W, height and PAL, non-increasing in age, and
  MALE > UNSAID > FEMALE at equal inputs. *Function:* `BodyEstimate.of` + `ExpenditureEstimator.estimate` +
  `TargetCalculator.calculate`. *Entry points:* `TargetService` (API `GET /api/food`, target history, the coach
  context's `nutrition`, the planner, `TargetSnapshotHook`). *Oracle:* the Mifflin constants and PAL table written as
  literals in the test. *Liveness:* 175 cm, 40 y, 75 kg, UNSAID, SITTING, a weigh-in today → a non-null BODY target.
  *Non-vacuity:* counts of floor-applied BODY worlds, capped-at-5000 worlds and seeded hand-overs, each > 0.
- **I2 Check-in-only call.** *Predicate:* for basis CHECKIN, `(status, level, reason codes)` equals the oracle of §5.2
  (written in the test as a table over energy × the worst capping spot × WORSE-today); never GO; signs are five
  `NO_DATA`; worlds whose dashboard has readiness READY, WORSE signs or a high load ratio give the same result as without
  them. For basis GARMIN the result equals the pre-change function on the same input (the existing cases). Monotone: a
  lower energy or an extra spot never raises the level. *Function:* `TodayCall.decide`. *Entry points:*
  `CallAssembler.assemble` (home, status, coach context, notifications). *Liveness:* energy 4, no spot → OK NORMAL, no
  reason. *Non-vacuity:* each of REST, EASY, NORMAL, INSUFFICIENT_DATA occurs.
- **I3 Switches hide, never delete, never flip.** *Predicate:* after any sequence of `fix`, `set`, sync runs and evidence
  changes, each stored `*_on` equals its value after the last `set` naming it (else its fixed default); no data-table row
  count changes because of a `set`; the sync plan is the same for every switch state. *Function:* `FunctionsService`.
  *Test:* a core state-machine property test with fakes, plus an app test that toggles each switch off and on and
  compares the row counts of every table in `DataTables.kt`.
- **I4 What leaves the server follows the switches.** *Predicate:* for each of the 8 switch subsets × 3 modes, the
  serialized model request (chat, planner, note) contains none of §3.3's keys of an off function, none of the mode keys,
  no tool spec of an off function, and never a `body_profile` value (height, birth year, sex, activity) for any user.
  *Function:* `PlannerContexts.context` + `ChatTools.specs` + the dispatcher's `TOOL_OFF`. *Oracle:* the key lists of
  §3.3 written in the test. *Liveness:* all on → today's context unchanged (the existing context tests).
- **I5 Notifications follow the switches.** The ADR 0031 §2 property test gains: never T2 with Gewicht off, never T5
  with Weekplan off, never T1 or T4 without a key; the held types return unchanged when the function comes back.
- **I6 Isolation.** `CrossUserIsolationTest` (`backend/app/src/test/.../web/CrossUserIsolationTest.kt`) covers every
  endpoint of §9 and `DataTables.kt` lists the five new tables.
- **I7 Garmin data stays Garmin's.** A sync never writes a manual table; a manual endpoint never writes `activity` or
  `weight_entry`; no request to Garmin carries manual data (WireMock asserts no write method reaches the Garmin stub).

### 7. Privacy
- **Body data is sensitive.** Height, birth year, sex and activity stay in `body_profile` on the server. They never
  leave it: not in the model request (I4), not in a push, not in feedback, not in a log line or an exception message
  (`toString` of the request and model classes redacts them), not in the coach context. The coach gets only the
  resulting numbers it already gets (`nutrition.targetKcal`, `source: BODY`). The form says so (`nog.body.private`).
  Birth **year** only, never a date. `DELETE /api/food/body` removes the row; the user's deletion cascades.
- **Manual weight and workouts** follow the existing consent parts `WEIGHT` and `WORKOUTS`: numbers, kind, minutes,
  intensity; never the workout title. The workout title and the kg never appear in a log line, exception message or
  ProblemDetail either (E28).
- **The Garmin answer** ("Nee") and the switches leave the server only as `functionsOff` / `garmin: NONE` in the coach
  context, and only while the coach is on: facts about the app's settings, no health data, so no new consent part.
- No new outbound integration, no new secret, no change to the key path (ADR 0002 §1, §4).

### 8. Schema (new Flyway files; next free is V46: the last applied is `V45__feedback.sql`)
Every table: `user_id bigint NOT NULL REFERENCES app_user (id) ON DELETE CASCADE` first in the key, `user_isolation`
RLS policy and the grant exactly as `V45__feedback.sql`, **no `user_id` default** (ADR 0019 U19.2, V38), comment header
in the V45 style. `DataTables.kt` gains a `ONBOARDING_TABLES` (V46) and a `MANUAL_TABLES` (V47) list.

- **`V46__onboarding_and_functions.sql`** (batch O1):
  - `user_onboarding (user_id PK, step text NOT NULL CHECK (step IN ('WELCOME','GARMIN','FUNCTIONS','COACH')),
    garmin_answer text CHECK (garmin_answer IN ('YES','NO')), completed_at timestamptz, completed_via text CHECK
    (completed_via IN ('DONE','LATER','EXISTING')), updated_at timestamptz NOT NULL)`, with CHECK
    `(completed_at IS NULL) = (completed_via IS NULL)`.
  - `user_functions (user_id PK, week_on boolean NOT NULL, food_on boolean NOT NULL, weight_on boolean NOT NULL,
    week_chosen, food_chosen, weight_chosen boolean NOT NULL DEFAULT false, defaults_from text NOT NULL CHECK
    (defaults_from IN ('EXISTING','EVIDENCE','PLAIN')), fixed_at timestamptz NOT NULL, updated_at timestamptz NOT NULL)`.
  - Backfill (cross-user, as `V37__weigh_days.sql:15`): for every `app_user` that chose a password or has at least one
    row in any table with a `user_id` column except `user_onboarding`, `user_functions`, `auth_session` and `feedback`
    (E25): `user_onboarding (step 'COACH', completed_at now(), 'EXISTING')` and
    `user_functions (true, true, true, 'EXISTING')`. Others get nothing (they will see the flow).
- **`V47__manual_entries.sql`** (batch O2):
  - `manual_weigh_in (user_id, calendar_date date, weight_kg numeric(5,1) NOT NULL CHECK (weight_kg BETWEEN 30 AND 300),
    entered_at timestamptz NOT NULL, PRIMARY KEY (user_id, calendar_date))`.
  - `manual_workout (user_id, id bigint GENERATED BY DEFAULT AS IDENTITY, workout_date date NOT NULL, kind text NOT NULL
    CHECK (kind IN (…the nine PlannedKind values…)), title text, minutes integer NOT NULL CHECK (minutes BETWEEN 1 AND
    600), intensity text NOT NULL CHECK (intensity IN ('EASY','NORMAL','HARD')), distance_km numeric(5,2) CHECK
    (distance_km IS NULL OR distance_km BETWEEN 0.1 AND 300), plan_item bigint, created_at, updated_at timestamptz NOT
    NULL, PRIMARY KEY (user_id, id))`, index `(user_id, workout_date DESC)`. `plan_item` holds the Week id as the API
    gives it (positive plan row or negative occurrence number, ADR 0025 A17); no foreign key (occurrences have no row).
  - `body_profile (user_id PK, height_cm smallint NOT NULL CHECK (height_cm BETWEEN 120 AND 230), birth_year smallint NOT
    NULL CHECK (birth_year BETWEEN 1900 AND 2100), sex text NOT NULL CHECK (sex IN ('MALE','FEMALE','UNSAID')), activity
    text NOT NULL CHECK (activity IN ('SITTING','STANDING','HEAVY')), updated_at timestamptz NOT NULL)`.
  - `food_target_day`: replace the source check with `('GARMIN','ADAPTIVE','BODY','NONE')`. Verify the constraint's name
    with `\d food_target_day` first (V22 left it unnamed: Postgres names it `food_target_day_source_check`); drop and
    re-add.

### 9. REST contract (fixed; logged-in users; ADR 0018 auth; the ADR 0002 §6 filter unchanged; no CORS)
All writes are JSON with the existing Host/Origin/JSON filter. Errors are ProblemDetail; `field` names the input when a
code carries one. Unknown body fields are ignored.

**Onboarding**
- `GET /api/onboarding` → `200`
  ```json
  { "show": true, "step": "FUNCTIONS", "completedAt": null, "completedVia": null }
  ```
  No row → `{"show": true, "step": "WELCOME", "completedAt": null, "completedVia": null}`.
- `PUT /api/onboarding {"step": "COACH"}` → `200` the view. `step = FUNCTIONS` fixes the functions (§3.2). After
  completion the step is ignored (`200`, unchanged view). `400 INVALID_PARAMETER` for an unknown step.
- `POST /api/onboarding/finish {"via": "DONE"}` (`DONE | LATER`) → `200 {"show": false, "step": "COACH",
  "completedAt": "2026-12-05T09:14:03Z", "completedVia": "DONE"}`. Fixes the functions. Idempotent: a second call keeps
  the first `completedAt` and `completedVia`. `400 INVALID_PARAMETER` for another `via`.

**Functions**
- `GET /api/functions` → `200`
  ```json
  { "garmin": "CONNECTED", "garminAnswer": "YES", "fixed": true,
    "week":   { "on": true,  "why": null },
    "food":   { "on": true,  "why": { "code": "FOOD_DAYS", "n": 19 } },
    "weight": { "on": false, "why": { "code": "WAITING", "n": null } },
    "coach":  { "on": false },
    "onCount": 2,
    "coachSends": ["RECOVERY","FEEL","WORKOUTS","SPOTS","JOURNAL","GOALS","FREE_TIME","RECIPES","FOOD","ESTIMATES","CHAT"],
    "coachOff": ["WEIGHT"] }
  ```
  `garmin` = §1 mode; `garminAnswer` `YES | NO | null`; `why.code` per §3.6 (`n` null for codes without a count);
  `coachOff` in the order WEEK, FOOD, WEIGHT. A user without a Garmin, all on, coach off:
  `"garmin": "NONE", "garminAnswer": "NO", "food": {"on": true, "why": null}, "coachSends": [ …without RECOVERY… ]`.
- `PUT /api/functions/{name} {"on": false}` with `name ∈ week | food | weight` → `200` the view (fixes first when not
  fixed; sets `*_chosen`). `400 INVALID_PARAMETER`: another name (incl. `coach`: the consent is the only way), `on`
  missing or not a boolean.
- `PUT /api/functions/garmin {"answer": "NO"}` (`YES | NO`) → `200` the view. `409 GARMIN_CONNECTED` while a key is
  stored. `400 INVALID_PARAMETER` otherwise.

**Sync** — `GET /api/sync/status` gains (null when the mode is not CONNECTED):
```json
"backfill": { "daysPlanned": 180, "daysIn": 98, "daysWithData": 96, "normalNeeds": 14, "complete": false, "active": true }
```

**Call** — `CallResponse` (`backend/app/.../web/HomeResponse.kt:33`, used by `GET /api/home` and `GET /api/status`
`verdict.call`) gains `"basis": "GARMIN" | "CHECKIN"`. Example (no Garmin, energy 4):
`"call": {"status": "OK", "level": "NORMAL", "reasons": [], "signs": [ …five NO_DATA… ], "basis": "CHECKIN"}`.

**Notifications** — `GET /api/notifications/settings` gains `"hidden": ["weighIn", "week"]`: the `types` keys
(`NotificationResponse.kt:13`) the Meldingen page does not show (off function, or `workout`/`garmin` without a key).
`PUT` is unchanged and still stores a hidden type's value.

**Weight** — `GET /api/weight` gains `"canEnter": true` (mode ≠ CONNECTED) and each point `"source": "GARMIN" |
"MANUAL"` (the day's winning reading, §5.3).
- `PUT /api/weight/manual/{date} {"kg": 81.4}` → `200` the `GET /api/weight` body. `400 WEIGHT_INVALID` (`field`
  `kg | date`), `409 GARMIN_CONNECTED`.
- `DELETE /api/weight/manual/{date}` → `204` (also when there was none).

**Body data and the target**
- `GET /api/food/body` → `200 {"body": {"heightCm": 178, "birthYear": 1988, "sex": "UNSAID", "activity": "SITTING"}}`,
  or `200 {"body": null}` without a row.
- `PUT /api/food/body {heightCm, birthYear, sex, activity}` → `200 {"body": {…}}`. `400 BODY_INVALID` (`field` `heightCm |
  birthYear | sex | activity`), `400 BODY_UNDER_18`. Allowed in every mode (only used without `E_g`).
- `DELETE /api/food/body` → `204`.
- `GET /api/food` gains `"targetNeeds": "BODY" | "WEIGHT" | null` (BODY: mode ≠ CONNECTED, no `E_a`/`E_g` and no body
  row; WEIGHT: body row but no weigh-in in 30 days; else null); `target.source` and the history's `source` may be
  `BODY`. Example: `"target": {"kcal": 2010, "proteinG": 146, "source": "BODY", "expenditureKcal": 2234.0,
  "deficitKcal": 0.0, "trainingAdjustKcal": 0, "floorApplied": false, "floorBasis": "BODY", …}`. `target.floorBasis`
  (`GARMIN | BODY | NONE`) names what set the floor (E35).

**Manual workouts**
- `GET /api/workouts/manual` → `200 {"workouts": [ … ]}`: the last 365 days, newest first (date, then id), at most 200.
- `POST /api/workouts/manual` with
  `{"date": "2026-12-05", "kind": "RUN", "title": null, "minutes": 35, "intensity": "NORMAL", "distanceKm": 5.2, "planItem": -29486100}`
  → `201`
  `{"id": 12, "date": "2026-12-05", "kind": "RUN", "title": null, "minutes": 35, "intensity": "NORMAL", "distanceKm": 5.2, "planItem": -29486100, "createdAt": "2026-12-05T18:40:11Z"}`.
  `planItem` (optional) is a Week item id of that date with status PLANNED or MOVED; it is set DONE in the same
  transaction.
- `PUT /api/workouts/manual/{id}` (same body; `planItem` is ignored on edit) → `200` the workout.
- `DELETE /api/workouts/manual/{id}` → `204` (§5.5 revert).
- Errors: `400 WORKOUT_INVALID` (`field` `date | kind | minutes | intensity | distanceKm | title | planItem`),
  `404 MANUAL_WORKOUT_NOT_FOUND` (also another user's id, ADR 0019 U10), `409 GARMIN_CONNECTED` (POST, PUT).

**Check order** (every new write): auth (401/403 as today), path and body shape (400), `GARMIN_CONNECTED` (409),
field validation (400), not found (404).

**Compatibility.** All additive. An old client ignores `basis`, `hidden`, `canEnter`, `backfill`, `targetNeeds`; it never
calls the new endpoints, so it shows every tab and never the flow. A new client against an old server: `GET
/api/onboarding` or `GET /api/functions` answers 404 → no flow, all functions on, CONNECTED (treat any non-200 the same).
Contract fixtures: `docs/adr/0033-fixtures/` (produced by the backend's strict shape tests, §10).

### 10. Clients (both; design D92-D94 by the designer before the clients start)
- **Shell:** reads `GET /api/onboarding` and `GET /api/functions` after the session; hides tabs, `+`, Vandaag parts and
  routes per §3.3; re-reads both on foreground/focus and after any key or consent write; a switch or Garmin-answer write
  puts its own 200 body (the view) into the store instead of re-reading (E58).
- **Flow:** §2 and proposal §2-§7 (no stepper, caption only, live tab bar preview hidden from assistive tech with a
  polite announcement, iPad/web two columns with a live Vandaag).
- **Functies:** §3.5. **Meldingen:** §3.3. **Coach consent:** §3.4 on step 3 and the coach page.
- **No-Garmin screens:** §5.1-§5.5: Vandaag check-in-first; Gewicht entry field and delete; Trainingen "Zelf
  ingevoerd" with the entry sheet; Week/Vandaag "Gedaan" opening the sheet; Eten target "Startdoel instellen" and the
  body form; Verloop's no-Garmin line.
- **Words:** §12 → web `lib/i18n/{nl,en}/onboarding.ts`, app `OnboardingDict.kt`; §13 → web `nogarmin.ts`, app
  `NoGarminDict.kt`, each generated by `node tools/words.mjs docs/adr/0033-onboarding-and-functions.md --section 12
  --web frontend/lib/i18n --web-file onboarding --app <dict>` (and `--section 13`). Parity tests (web
  `tests/onboardingWordsParity.test.ts`, `tests/noGarminWordsParity.test.ts`; app `OnboardingWordsParityTest`,
  `NoGarminWordsParityTest`) parse the sections, keep every row and fail (never skip) when the ADR is missing. Reused
  rows stay in their own ADR: `kind.*`, `intensity.*`, `optin.*`, `coach.onDone`, `setup.*` (ADR 0021 §10), the
  direction words `profile.direction.short.*` (ADR 0022 §10).
- **Fixture scenarios** (`tools/fixtures/`, README under "Onboarding"): `_base` answers `GET /api/onboarding`
  `show: false` and `GET /api/functions` all on, CONNECTED (so every existing walk is unchanged); new `onboarding-new`,
  `onboarding-functions` (evidence food 19, weigh-ins 11), `onboarding-waiting`, `onboarding-pending`,
  `no-garmin` (NONE, before the check-in), `no-garmin-good` (energy 4), `no-garmin-food` (BODY target), `functions-off`
  (Eten and Weekplan off). Rule-outcome files are copied from `docs/adr/0033-fixtures/`, never hand-made.

### 11. Amendments to other ADRs (appended as dated amendments on acceptance, 2026-12-05; their history stays; 0002 and 0016 need none)
- **ADR 0001** (sync): unchanged; `GET /api/sync/status` gains `backfill` (§4).
- **ADR 0002** (key): unchanged. No new writer or reader; auto-start of the first sync is a client call.
- **ADR 0009 §5.3** (call): the check-in-only basis (§5.2); `CallInput.checkinOnly`, `Call.basis`.
- **ADR 0014** (status): `verdict.call.basis`; Vandaag for mode NONE (§5.1); the first-sync headline (§4).
- **ADR 0015** (strength): unchanged; manual strength sessions do not feed progression (§5.5).
- **ADR 0016** (pain-aware): unchanged; spots cap the check-in call as before.
- **ADR 0018** (login): an admin-created user sees the flow after the password page; bootstrap users do not (§2.1).
- **ADR 0019** (multi-user) **U21**: five new user tables with RLS and no `user_id` default; the V46 cross-user backfill;
  `CrossUserIsolationTest` and `DataTables` cover them (I6).
- **ADR 0020** (fitter or careful): the week verdict is not used under the check-in basis.
- **ADR 0021** **R46**: §0's consent list is composed from parts and follows the functions and the mode (§3.4); the
  planner skips the Sunday draft and adjust proposals with Weekplan off, plans no meals with Eten off (§3.3); R15.4/R16.6
  setup steps follow the functions and the mode (§3.3).
- **ADR 0022** **F30**: S2 and §3 gain `E_b`, source BODY, the floor's `B` fallback, the `E_a` clamp and seed (§5.4);
  F25.2's `weighIn: DONE` counts manual weigh-ins (§5.3); Weekplan off gives no training adjustment (§3.3). §10 gains
  three rows (copy into the food dictionary with the existing `--section 10 --web-file food` run):

  | key | NL | EN |
  |---|---|---|
  | food.targetRow.BODY | geschat uit je lengte, leeftijd en gewicht | estimated from your height, age and weight |
  | target.expenditure.BODY | geschat uit je lengte, leeftijd, gewicht en hoe je beweegt | estimated from your height, age, weight and how you move |
  | target.learn.BODY | Na 14 volledig bijgehouden dagen in 4 weken leren we hoeveel je echt verbrandt uit wat je eet en hoe je gewicht verandert. Nu: {n} van 14. | After 14 fully logged days in 4 weeks we learn how much you really burn from what you eat and how your weight changes. Now: {n} of 14. |
- **ADR 0024 §4.2** (app tabs, `App.kt:62-68`): the tab set is Vandaag · Coach · [Eten] · [Week] · Verloop; Eten and Week
  can be hidden by a function; ⌘1-n follow the visible tabs. **ADR 0028** (web): the sidebar the same.
- **ADR 0025** **A23**: tools, `show_link` routes and `update_profile` fields follow the functions (§3.3); manual workouts
  appear in `get_activities` without an id.
- **ADR 0027** **N5**: the note's context follows the functions and the mode; no note while the first backfill runs (§4).
- **ADR 0031 §12**: T2/T5 held by Gewicht/Weekplan off, T1/T4 without a key; `hidden` in the settings response; T2's
  default counts manual weigh-ins (§5.3). The in-context notification offer stays later (§14).

### 12. Words: the flow and Functies
Web `dictionaries[lang].onboarding`, app `Lang.onboarding` (`OnboardingDict`), exactly these rows. Composed templates:
`step.caption` is the visible caption; the heading's spoken label is `step.spoken`; lists (`{list}`, consent parts) join
with ", " and the last with " " + `list.and` + " "; `fn.today` joins its parts with " · "; Vandaag's top line is the
existing date + " · " + `nog.top` (§13).

#### 12.1 Welkom and step 1
| key | NL | EN |
|---|---|---|
| welcome.title | Welkom bij OpenCoach | Welcome to OpenCoach |
| welcome.lede | Elke ochtend in één zin wat je lijf vandaag aankan, en waarom. | Every morning, in one sentence, what your body can handle today, and why. |
| welcome.step.garmin | Je Garmin koppelen, als je er een hebt | Connect your Garmin, if you have one |
| welcome.step.functions | Kiezen wat je gebruikt | Choose what you use |
| welcome.step.coach | De coach, als je wilt | The coach, if you like |
| welcome.time | Een paar minuten. Alles kun je later aanpassen in Instellingen. | A few minutes. You can change everything later in Settings. |
| welcome.start | Beginnen | Start |
| welcome.later | Later | Later |
| step.caption | Stap {n} van 3 · {name} | Step {n} of 3 · {name} |
| step.spoken | Stap {n} van 3, {name}. {title} | Step {n} of 3, {name}. {title} |
| step.back | Terug | Back |
| garmin.name | Garmin | Garmin |
| garmin.title | Heb je een Garmin? | Do you have a Garmin? |
| garmin.ask.lede | Je slaap, herstel en trainingen komen uit Garmin Connect. Zonder Garmin werkt een deel van de app; je ziet zo welk deel. | Your sleep, recovery and training come from Garmin Connect. Without a Garmin part of the app works; you'll see which part next. |
| garmin.yes | Ja | Yes |
| garmin.no | Nee | No |
| garmin.lede | Koppel je Garmin. Daarvoor is je eigen sleutel nodig. | Connect your Garmin. You need your own key for that. |
| garmin.fact.read.label | Alleen lezen | Read only |
| garmin.fact.read | We halen je gegevens op. We zetten nooit iets in Garmin. | We fetch your data. We never put anything into Garmin. |
| garmin.fact.own.label | Alleen van jou | Only yours |
| garmin.fact.own | Je sleutel en je gegevens horen bij jouw account. Anderen op deze server zien ze niet. | Your key and your data belong to your account. Others on this server can't see them. |
| garmin.fact.hidden.label | Daarna onzichtbaar | Hidden afterwards |
| garmin.fact.hidden | Na het opslaan tonen we de sleutel niet meer, ook niet aan jou. Hij gaat nooit naar de coach. | After saving we never show the key again, not even to you. It never goes to the coach. |
| garmin.fact.revoke.label | Altijd in te trekken | Revocable any time |
| garmin.fact.revoke | Verwijder hem in Instellingen › Koppelingen of in Garmin Connect. | Remove it in Settings › Connections or in Garmin Connect. |
| garmin.how | Hoe maak ik een sleutel? | How do I make a key? |
| garmin.connect | Koppelen | Connect |
| garmin.next | Verder | Continue |
| garmin.later | Later koppelen | Connect later |
| garmin.ok | Gekoppeld. We halen je gegevens op, de nieuwste eerst. Dat loopt door terwijl jij verder gaat. | Connected. We're fetching your data, newest first. That carries on while you continue. |
| nogarmin.title | Zonder Garmin | Without a Garmin |
| nogarmin.works.label | Dit werkt | This works |
| nogarmin.works | Even checken met een dagadvies, pijn en stijfheid, je weekplan, eten bijhouden met een startdoel, je gewicht en je trainingen zelf invoeren, en de coach. | A quick check-in with a day advice, pain and stiffness, your week plan, food logging with a starting target, entering your weight and your training yourself, and the coach. |
| nogarmin.not.label | Dit niet | This doesn't |
| nogarmin.not | Je herstel en je slaap, en trainingen die vanzelf binnenkomen. Die komen uit Garmin. | Your recovery and your sleep, and training that comes in by itself. Those come from Garmin. |
| nogarmin.later | Krijg je later een Garmin? Koppel hem in Instellingen › Koppelingen. Je geschiedenis komt dan mee. | Getting a Garmin later? Connect it in Settings › Connections. Your history comes along. |
| garmin.fact.revoke.web | Verwijder hem in Instellingen › Garmin-koppeling of in Garmin Connect. | Remove it in Settings › Garmin connection or in Garmin Connect. |
| nogarmin.later.web | Krijg je later een Garmin? Koppel hem in Instellingen › Garmin-koppeling. Je geschiedenis komt dan mee. | Getting a Garmin later? Connect it in Settings › Garmin connection. Your history comes along. |
| nogarmin.next | Verder zonder Garmin | Continue without a Garmin |

The key field, its label, the expiry date, the three-line key hint behind `garmin.how` and the key errors are the
existing words of the Koppelingen › Garmin form, unchanged.

#### 12.2 Step 2 and Instellingen › Functies
| key | NL | EN |
|---|---|---|
| fn.name | Functies | Functions |
| fn.title | Wat wil je gebruiken? | What do you want to use? |
| fn.lede | Wat uit staat, zie je niet en hoor je niet van de coach. We halen alles wel op, dus later aanzetten werkt meteen. | What's off, you don't see and don't hear about from the coach. We still fetch everything, so turning it on later works straight away. |
| fn.lede.noGarmin | Wat uit staat, zie je niet en hoor je niet van de coach. Wat je bijhield blijft bewaard, dus later aanzetten kan altijd. | What's off, you don't see and don't hear about from the coach. What you kept stays saved, so you can always turn it on later. |
| fn.always | Altijd aan: je advies, even checken, pijn en stijfheid, en Verloop met je trainingen. | Always on: your advice, the check-in, pain and stiffness, and Over time with your training. |
| fn.week | Weekplan | Week plan |
| fn.week.on | Je week met je vaste trainingen, op Vandaag en in de tab Week. | Your week with your fixed sessions, on Today and in the Week tab. |
| fn.week.off | Uit: geen tab Week en geen plan op Vandaag. | Off: no Week tab and no plan on Today. |
| fn.food | Eten | Food |
| fn.food.on | Bijhouden wat je eet, met een dagdoel uit je verbruik in Garmin. | Logging what you eat, with a daily target from what Garmin says you burn. |
| fn.food.on.noGarmin | Bijhouden wat je eet, met een startdoel uit je lengte, leeftijd en gewicht. | Logging what you eat, with a starting target from your height, age and weight. |
| fn.food.off | Uit: geen tab Eten en geen +. Wat je bijhield blijft bewaard. | Off: no Food tab and no +. What you logged stays saved. |
| fn.weight | Gewicht | Weight |
| fn.weight.on | Je gewicht uit Garmin op Vandaag, met je weegdagen. | Your weight from Garmin on Today, with your weigh days. |
| fn.weight.on.noGarmin | Je gewicht zelf invoeren, op Vandaag met je weegdagen. | Enter your weight yourself, on Today with your weigh days. |
| fn.weight.off | Uit: geen gewicht op Vandaag en geen melding om te wegen. | Off: no weight on Today and no weigh-in reminder. |
| fn.why.FOOD_DAYS | Aan, want je hield in Garmin op {n} van de laatste 28 dagen eten bij. | On, because you logged food in Garmin on {n} of the last 28 days. |
| fn.why.WEIGH_INS | Aan, want we zien {n} weegmomenten in 90 dagen. | On, because we see {n} weigh-ins in 90 days. |
| fn.why.WEIGH_INS.one | Aan, want we zien 1 weegmoment in 90 dagen. | On, because we see 1 weigh-in in 90 days. |
| fn.why.FOOD_NONE | We zien geen eten in je Garmin. | We see no food in your Garmin. |
| fn.why.WEIGHT_NONE | We zien nog geen gewicht in je Garmin. | We see no weight in your Garmin yet. |
| fn.why.WAITING | We kijken nog in je Garmin. | We're still looking in your Garmin. |
| fn.why.NO_KEY | Nog geen Garmin gekoppeld. | No Garmin connected yet. |
| fn.why.FOUND.food | We zien nu {n} dagen met eten. Zet hem aan als je wilt. | We now see {n} days with food. Turn it on if you like. |
| fn.why.FOUND.weight | We zien nu {n} weegmomenten. Zet hem aan als je wilt. | We now see {n} weigh-ins. Turn it on if you like. |
| fn.why.FOUND.weight.one | We zien nu 1 weegmoment. Zet hem aan als je wilt. | We now see 1 weigh-in. Turn it on if you like. |
| fn.dir.title | Wat wil je met je gewicht? | What do you want with your weight? |
| fn.dir.later | Mag later. | Can wait. |
| fn.tabs | Zo wordt je tabbalk | This is your tab bar |
| fn.tabs.spoken | Je tabbladen: {list} | Your tabs: {list} |
| fn.today | Op Vandaag: {parts} | On Today: {parts} |
| fn.part.advice | advies | advice |
| fn.part.plan | plan | plan |
| fn.part.food | eten | food |
| fn.part.weight | gewicht | weight |
| fn.part.note | notitie van de coach | the coach's note |
| fn.preview | Zo ziet je Vandaag eruit | This is how your Today looks |
| fn.preview.weightFound | Je laatste weegmoment komt hier | Your latest weigh-in shows here |
| fn.example | Voorbeeld | Example |
| fn.done.week.on | Weekplan staat aan, met de tab Week. | Week plan is on, with the Week tab. |
| fn.done.week.off | Weekplan staat uit. De tab Week verdwijnt. | Week plan is off. The Week tab goes away. |
| fn.done.food.on | Eten staat aan, met de tab Eten. | Food is on, with the Food tab. |
| fn.done.food.off | Eten staat uit. De tab Eten verdwijnt. | Food is off. The Food tab goes away. |
| fn.done.weight.on | Gewicht staat aan. | Weight is on. |
| fn.done.weight.off | Gewicht staat uit. | Weight is off. |
| fn.saveFailed | Niet opgeslagen. | Not saved. |
| fn.retry | Opnieuw | Try again |
| fn.next | Verder | Continue |
| settings.functions | Functies | Functions |
| settings.functions.value | {n} van 4 aan | {n} of 4 on |
| fn.settings.lede | Wat uit staat, zie je niet en hoor je niet van de coach. Je gegevens blijven bewaard, dus aanzetten kan altijd. | What's off, you don't see and don't hear about from the coach. Your data stays saved, so you can always turn it on. |
| fn.coach.on | Aan | On |
| fn.coach.off | Uit | Off |
| fn.settings.notify | Meldingen die bij een functie horen gaan mee aan en uit. De rest regel je bij Meldingen. | Notifications that belong to a function go on and off with it. The rest you set in Notifications. |
| fn.notify.hidden | Meldingen van een functie die uit staat, zie je hier niet. Zet je de functie aan in Instellingen › Functies, dan komen ze terug zoals je ze had ingesteld. | Notifications of a function that's off aren't shown here. Turn the function on in Settings › Functions and they come back as you had set them. |
| fn.notify.hidden.garmin | Meldingen die uit Garmin komen, zie je zodra er een Garmin gekoppeld is. | Notifications that come from Garmin show once a Garmin is connected. |
| fn.notify.details | Afstand en duur, in {list}. | Distance and duration, in {list}. |
| fn.noGarmin | Je gebruikt OpenCoach zonder Garmin. | You use OpenCoach without a Garmin. |
| fn.connectGarmin | Garmin koppelen | Connect a Garmin |
| fn.noGarminAnswer | Ik heb geen Garmin | I don't have a Garmin |
| fn.bodyData | Gegevens voor je startdoel | Details for your starting target |
| fn.hidden.week | Weekplan staat uit. Aanzetten kan in Instellingen › Functies. | Week plan is off. You can turn it on in Settings › Functions. |
| fn.hidden.food | Eten staat uit. Aanzetten kan in Instellingen › Functies. | Food is off. You can turn it on in Settings › Functions. |
| fn.hidden.weight | Gewicht staat uit. Aanzetten kan in Instellingen › Functies. | Weight is off. You can turn it on in Settings › Functions. |
| fn.hidden.link | Naar Functies | To Functions |
| fn.error.GARMIN_CONNECTED | Er is al een Garmin gekoppeld. | A Garmin is already connected. |

The direction track uses `profile.direction.short.LOSE/HOLD/GAIN` (ADR 0022 §10) and saves with the Settings direction
control's write and default pace (ADR 0022 F23 §2). Announcements after a toggle are the `fn.done.*` rows.

#### 12.3 The week strip and Vandaag during the first sync
| key | NL | EN |
|---|---|---|
| strip.progress | Ophalen · {in} van {planned} dagen | Fetching · {in} of {planned} days |
| strip.sub.start | Je nieuwste dagen eerst, dus je eerste advies staat er over een paar minuten. | Your newest days first, so your first advice is here in a few minutes. |
| strip.sub.learning | Voor je normaal zijn {need} dagen nodig, er zijn er {n}. Hoe jij je voelt telt al mee. | Your normal needs {need} days, there are {n}. How you feel already counts. |
| strip.sub.known | Je normaal is bekend. De rest is voor Verloop. | Your normal is known. The rest is for Over time. |
| strip.rest | Ophalen · trainingen en eten | Fetching · training and food |
| strip.sub.rest | Je advies werkt al. Verloop vult zich nog. | Your advice works already. Over time is still filling up. |
| strip.done | Alles binnen · {n} dagen | All in · {n} days |
| strip.doneOne | Alles binnen · 1 dag | All in · 1 day |
| strip.sub.short | Garmin heeft nog niet meer van je. Je normaal kennen we over {k} dagen. | Garmin doesn't have more of you yet. We'll know your normal in {k} days. |
| strip.sub.shortOne | Garmin heeft nog niet meer van je. Je normaal kennen we morgen. | Garmin doesn't have more of you yet. We'll know your normal tomorrow. |
| strip.failed | Ophalen lukte niet. | Fetching didn't work. |
| strip.waiting | Er is nog niets opgehaald bij Garmin. | Nothing has been fetched from Garmin yet. |
| strip.retry | Nu ophalen | Fetch now |
| strip.noKey | Nog geen Garmin gekoppeld | No Garmin connected yet |
| strip.connect | Koppelen | Connect |
| today.first | Je eerste advies komt eraan. | Your first advice is on its way. |
| today.firstDeck | Zodra je slaap binnen is. | As soon as your sleep is in. |
| today.waitDeck | Zodra je gegevens zijn opgehaald. | As soon as your data has been fetched. |
| night.first.word | Nog niet binnen | Not in yet |
| night.first.recovery | HRV en rusthartslag komen met de eerste keer ophalen. | HRV and resting heart rate come with the first fetch. |
| night.first.sleep | Je slaap komt met de eerste keer ophalen. | Your sleep comes with the first fetch. |
| today.coachReading | De coach leest zich nog in. Over een paar minuten kent hij je laatste week. | The coach is still catching up. In a few minutes it will know your last week. |

The ticks have no words (hidden from assistive tech); the strip's spoken label is its line, announced politely only at
`strip.sub.known` and at `strip.done`.

#### 12.4 Step 3: the coach and the consent parts
| key | NL | EN |
|---|---|---|
| coach.name | De coach | The coach |
| optin.part.RECOVERY | je herstel | your recovery |
| optin.part.FEEL | hoe je je voelde | how you felt |
| optin.part.WORKOUTS | je trainingen en hoe ze gingen (goed of zwaar, zonder je notities) | your training and how it went (well or tough, not your notes) |
| optin.part.WEIGHT | je gewicht | your weight |
| optin.part.SPOTS | plekken die je meldde | spots you reported |
| optin.part.JOURNAL | je dagboek | your journal |
| optin.part.GOALS | je doelen en wat je over jezelf schreef | your goals and what you wrote about yourself |
| optin.part.GOALS.beforeLast | je doelen, wat je over jezelf schreef | your goals, what you wrote about yourself |
| optin.part.FREE_TIME | je vrije tijden (zonder agendatitels) | your free times (no calendar titles) |
| optin.part.RECIPES | je recepten | your recipes |
| optin.part.FOOD | wat je at met de calorieën | what you ate with its calories |
| optin.part.ESTIMATES | wat je beschrijft of fotografeert om te laten schatten | what you describe or photograph for an estimate |
| optin.part.CHAT | wat je de coach vertelt | what you tell the coach |
| list.and | en | and |
| optin.offLabel | Staat uit | Turned off |
| optin.offList | {list}: die gaan niet mee zolang ze uit staan. | {list}: those don't go along while they're off. |
| optin.offList.one | {list}: gaat niet mee zolang het uit staat. | {list}: doesn't go along while it's off. |
| optin.offNoPlan | Je kunt hem altijd uitzetten. Zonder coach gaat er niets naar buiten. | You can turn it off any time. Without the coach nothing leaves the server. |
| coach.without | Zonder coach verder | Continue without the coach |
| coach.meet | Kennismaken | Get acquainted |
| coach.toToday | Naar Vandaag | To Today |
| coach.noModel | Voor de coach is een sleutel van een taalmodel nodig. Dat kan nu, of later in Instellingen › Coach. | The coach needs a language model key. You can add it now, or later in Settings › Coach. |
| coach.connect | Taalmodel koppelen | Connect a language model |
| coach.later | Later | Later |

`{list}` in `optin.offList` = the names `fn.week`, `fn.food`, `fn.weight` of `coachOff`. Reused unchanged: `optin.title`,
`optin.lead`, `optin.sendsLabel`, `optin.neverLabel`, `optin.never`, `optin.off`, `optin.confirm`, `coach.onDone`
(ADR 0021 §10). `optin.part.GOALS.beforeLast` replaces `optin.part.GOALS` only when GOALS is directly followed by the
last part (E54).

#### 12.5 Coach texts with Weekplan off (E50)
| key | NL | EN |
|---|---|---|
| settings.coachNote.offNoPlan | Uit: er gaat niets naar buiten. | Off: nothing leaves the server. |
| model.removeNoteNoPlan | Daarna werkt de coach niet meer, tot je weer een taalmodel koppelt. | After that the coach stops working until you link a language model again. |
| chat.offBodyNoPlan | Met de coach aan kun je hier vragen stellen. | With the coach on you can ask questions here. |
| optin.leadNoPlan | De coach gebruikt {provider}. Om je vragen te beantwoorden, krijgt hij een samenvatting van je gegevens. | The coach uses {provider}. To answer your questions, it gets a summary of your data. |
| setup.ledeNoPlan | Een paar stappen, dan kan de coach je helpen. Je kunt alles overslaan en later doen in Instellingen. | A few steps, then the coach can help you. You can skip anything and do it later in Settings. |
| chat.empty.noWeek | Vraag iets over je training of je gewicht. | Ask about your training or your weight. |
| chat.empty.noWeight | Vraag iets over je week of je training. | Ask about your week or your training. |
| chat.empty.training | Vraag iets over je training. | Ask about your training. |
| chat.intro.body.noWeek | Hij vraagt naar je doelen en wat je eet. Je antwoorden staan daarna in Instellingen › Coach. | It asks about your goals and what you eat. Your answers end up in Settings › Coach. |
| chat.intro.body.noFood | Hij vraagt naar je doelen, je vaste trainingen en wanneer je kunt. Je antwoorden staan daarna in Instellingen › Coach. | It asks about your goals, your fixed sessions and when you can train. Your answers end up in Settings › Coach. |
| chat.intro.body.goals | Hij vraagt naar je doelen. Je antwoorden staan daarna in Instellingen › Coach. | It asks about your goals. Your answers end up in Settings › Coach. |

Each `NoPlan` row replaces the ADR 0021 §10 row of the same key without `NoPlan` (`settings.coachNote.off`, `model.removeNote`,
`chat.offBody`, `optin.lead`, `setup.lede`) while Weekplan is off; the originals stay unchanged in ADR 0021.

*Added 2026-12-24 (#188):* the empty chat names only parts that are on. `chat.empty` (ADR 0021 §10) looks at Weekplan and
Gewicht: `.noWeek`, `.noWeight`, or `.training` with both off. `chat.intro.body` looks at Weekplan (the fixed sessions and
times, E51) and Eten (what you eat): `.noWeek`, `.noFood`, or `.goals` with both off. All on: the ADR 0021 rows.

### 13. Words: without a Garmin
Web `dictionaries[lang].nogarmin`, app `Lang.noGarmin` (`NoGarminDict`), exactly these rows.

#### 13.1 Vandaag and Verloop
| key | NL | EN |
|---|---|---|
| nog.top | Zonder Garmin | Without a Garmin |
| nog.ask.s1 | Hoe voel je je vandaag? | How do you feel today? |
| nog.ask.s2 | Je antwoord bepaalt je advies. | Your answer decides your advice. |
| nog.good.s1 | Je voelt je goed. | You feel good. |
| nog.good.s2 | Doe wat je van plan was. | Do what you planned. |
| nog.ok.s1 | Je voelt je oké. | You feel okay. |
| nog.honest | Zonder gekoppelde Garmin zeggen we niets over je herstel of je slaap. | Without a connected Garmin we say nothing about your recovery or your sleep. |
| nog.verloop | Zonder Garmin zie je hier je ingevoerde trainingen, je dagboek en je plekken. | Without a Garmin you see your entered training, your journal and your spots here. |
| nog.workouts.lede | Trainingen die je zelf invoert. | Training you enter yourself. |
| nog.week.empty | Geen trainingen ingevoerd. | No training entered. |
| nog.checkin.edit | Check-in aanpassen | Edit check-in |
| nog.lead.body.PAIN | Je {part} doet pijn | Your {part} hurts |
| nog.lead.body.SORE | Je {part} heeft spierpijn | Your {part} is sore |
| nog.lead.body.STIFF | Je {part} is stijf | Your {part} is stiff |
| nog.error.date | Kies vandaag of een dag in de laatste 31 dagen. | Choose today or a day in the last 31 days. |

#### 13.2 Manual weight
| key | NL | EN |
|---|---|---|
| nog.weight.add | Gewicht invoeren | Enter weight |
| nog.weight.kg | Gewicht in kg | Weight in kg |
| nog.weight.date | Datum | Date |
| nog.weight.save | Opslaan | Save |
| nog.weight.saved | Opgeslagen. | Saved. |
| nog.weight.delete | Verwijderen | Delete |
| nog.weight.deleteConfirm | Dit weegmoment verwijderen? | Delete this weigh-in? |
| nog.weight.deleted | Verwijderd. | Deleted. |
| nog.weight.showAll | Toon alle {n} | Show all {n} |
| nog.weight.none | Nog geen weegmomenten. Voer je gewicht in. | No weigh-ins yet. Enter your weight. |
| nog.weight.manual | zelf\u00A0ingevoerd | entered\u00A0by\u00A0you |
| nog.weight.fromGarmin | Je gewicht komt nu uit Garmin. Een weegmoment invoeren doe je in Garmin Connect. | Your weight now comes from Garmin. You enter a weigh-in in Garmin Connect. |
| nog.weight.error.kg | Vul een gewicht in tussen 30 en 300 kg. | Enter a weight between 30 and 300 kg. |

`nog.weight.none` replaces `weight.none` ("Nog geen weegmomenten in Garmin Connect.") when `canEnter`; the date error is
`nog.error.date`.

#### 13.3 Manual workouts
| key | NL | EN |
|---|---|---|
| nog.workout.add | Training invoeren | Enter a training |
| nog.workout.edit | Training aanpassen | Edit training |
| nog.workout.kind | Soort | Kind |
| nog.workout.kind.none | Kies een soort | Choose a kind |
| nog.workout.date | Datum | Date |
| nog.workout.minutes | Minuten | Minutes |
| nog.workout.feel | Hoe zwaar was het? | How hard was it? |
| nog.workout.distance | Afstand in km (optioneel) | Distance in km (optional) |
| nog.workout.title | Naam (optioneel) | Name (optional) |
| nog.workout.save | Opslaan | Save |
| nog.workout.justDone | Alleen afvinken | Just tick it off |
| nog.workout.delete | Verwijderen | Delete |
| nog.workout.deleteConfirm | Deze training verwijderen? | Delete this training? |
| nog.workout.manual | Zelf ingevoerd | Entered by you |
| nog.workout.empty | Nog geen trainingen. Voer je eerste in. | No training yet. Enter your first one. |
| nog.workout.showAll | Toon alle {n} | Show all {n} |
| nog.workout.planDone | {title} staat op gedaan. | {title} is marked done. |
| nog.workout.error.kind | Kies een soort. | Choose a kind. |
| nog.workout.error.intensity | Kies hoe zwaar het was. | Choose how hard it was. |
| nog.workout.error.minutes | Vul 1 tot 600 minuten in. | Enter 1 to 600 minutes. |
| nog.workout.error.distance | Vul een afstand in tussen 0,1 en 300 km, of laat hem leeg. | Enter a distance between 0.1 and 300 km, or leave it empty. |
| nog.workout.error.title | Een naam van hoogstens 60 tekens. | A name of at most 60 characters. |
| nog.workout.error.planItem | Dit staat niet meer zo in je week. Probeer het opnieuw vanuit Week. | This is no longer in your week like that. Try again from Week. |
| nog.workout.error.MANUAL_WORKOUT_NOT_FOUND | Deze training is er niet meer. | This training is gone. |

Kinds and the feel choices reuse `kind.*` and `intensity.EASY/NORMAL/HARD` (ADR 0021 §10). `nog.workout.manual` is both
the Trainingen group header and the row marker. `{title}` in `nog.workout.planDone` is the plan item's title.

#### 13.4 The starting target (body data)
| key | NL | EN |
|---|---|---|
| nog.body.title | Je startdoel | Your starting target |
| nog.body.lede | Zonder Garmin weten we niet wat je verbrandt. Met je lengte, leeftijd en gewicht schatten we een startdoel. Na 14 volledig bijgehouden dagen leren we het uit wat je eet en weegt. | Without a Garmin we don't know what you burn. With your height, age and weight we estimate a starting target. After 14 fully logged days we learn it from what you eat and weigh. |
| nog.body.height | Lengte in cm | Height in cm |
| nog.body.birthYear | Geboortejaar | Year of birth |
| nog.body.sex | Waarmee mag de formule rekenen? | What may the formula use? |
| nog.body.sex.MALE | Man | Male |
| nog.body.sex.FEMALE | Vrouw | Female |
| nog.body.sex.UNSAID | Zeg ik liever niet | I'd rather not say |
| nog.body.sexHelp | Voor mannen en vrouwen rekent de formule iets anders. Zonder keuze nemen we het midden. | The formula differs a little for men and women. Without a choice we take the middle. |
| nog.body.activity | Hoe beweeg je op een gewone dag, zonder je trainingen? | How do you move on an ordinary day, leaving out your training? |
| nog.body.activity.SITTING | Vooral zittend | Mostly sitting |
| nog.body.activity.STANDING | Veel staan of lopen | A lot of standing or walking |
| nog.body.activity.HEAVY | Zwaar lichamelijk werk | Heavy physical work |
| nog.body.save | Opslaan | Save |
| nog.body.private | Dit blijft op de server. De coach krijgt alleen je dagdoel, niet je lengte, leeftijd of wat je hier kiest. | This stays on the server. The coach only gets your daily target, not your height, age or what you choose here. |
| nog.body.remove | Gegevens verwijderen | Delete details |
| nog.body.removed | Verwijderd. Zonder deze gegevens is er geen startdoel. | Deleted. Without these details there is no starting target. |
| nog.body.door | Startdoel instellen | Set a starting target |
| nog.body.needsWeight | Voor je startdoel is een gewicht van de laatste 30 dagen nodig. | Your starting target needs a weight from the last 30 days. |
| nog.body.error.height | Vul een lengte in tussen 120 en 230 cm. | Enter a height between 120 and 230 cm. |
| nog.body.error.birthYear | Vul een geboortejaar in waarmee je tussen 18 en 100 jaar bent. | Enter a year of birth that makes you between 18 and 100. |
| nog.body.error.activity | Kies hoe je op een gewone dag beweegt. | Choose how you move on an ordinary day. |
| nog.body.error.BODY_UNDER_18 | Een dagdoel geven we vanaf 18 jaar. Bijhouden wat je eet kan wel. | We give a daily target from 18. Logging what you eat works. |
| nog.target.none | Zonder Garmin schatten we je startdoel uit je lengte, leeftijd en gewicht. Vul ze in, dan staat je dagdoel er meteen. | Without a Garmin we estimate your starting target from your height, age and weight. Fill them in and your daily target is there straight away. |

The weight field of the body form uses `nog.weight.kg` and `nog.weight.error.kg`. `nog.target.none` replaces
`target.noneBody` (ADR 0022 §10) when `targetNeeds` is `BODY`; `nog.body.needsWeight` when it is `WEIGHT`.

### 14. What stays out (and why)
- **Apple Health** as a second source (owner decision 1): its own ADR if ever.
- **Admin presets** per user and an **invite link**: users stay invite-only with an initial password (ADR 0018).
- **Asking the coach to switch a function** (a new card kind): later; the coach only says where the switch is.
- **Manual strength sets** (exercise, reps, kg per set) and Kracht progression without a watch: later; v1 manual
  strength sessions count as sessions only.
- **The in-context notification offer** (owner decision 5): later, after the native app can receive pushes
  (`mobile/shared/.../i18n/NotifyDict.kt:36`); the web defaults apply meanwhile.
- **A one-time Vandaag offer** when Eten/Gewicht evidence arrives after the flow; reordering the sync streams so the food
  log and weight evidence arrive before step 2: later (the `FOUND` line covers it meanwhile).
- A phone-camera heart-rate measurement, recurring-session detection, a replay of the flow (Functies is the replay).
- **The web's Garmin key card on `/settings/koppelingen`** (as the app's Koppelingen › Garmin): later, outside O4 (E55).
  Until then the web's door is `/settings#garmin`, and the rows that name "Instellingen › Koppelingen" for the key
  (`garmin.fact.revoke`, `nogarmin.later`) are the app's; the web shows their `.web` rows, "Instellingen ›
  Garmin-koppeling", the heading of the card there (`settings.connection.title`; 2026-12-24, #188).

## Consequences
- New users get a short, honest start; existing users see only a new Instellingen › Functies.
- A person without a Garmin gets a usable product: a day advice from how they feel, weight, workouts and a food target
  that starts from a formula and learns from their own log, without a fake score.
- Two migrations, five user tables, about fifteen new endpoints, two new word dictionaries, and a filter on the coach
  context, tools, notifications, planner and setup list. The REST API of an off function stays open.
- The call gets a second basis; existing calls are unchanged bit for bit.

## Rejected
- **Switches stored on `coach_profile`:** a new user often has no profile row (ADR 0022 F23.6), and the switches are not
  coach data.
- **Defaults recomputed on every read:** a switch would flip by itself (owner decision 2).
- **Hiding the REST endpoints of an off function (403):** breaks old clients and gains nothing; hiding is a client
  concern, silencing a server one.
- **Manual workouts in `activity` with synthetic ids, or through `DoneMatcher`:** mixes them with Garmin data and its
  natural keys; the explicit `planItem` link is enough.
- **A check-in-only GO:** a check-in cannot show recovery; GO needs Garmin evidence.
- **Asking body data in the flow:** it is only needed by people without a Garmin who turn Eten on; asked where it is used.
- **Birth date, or a required sex:** a year is enough for the formula; "Zeg ik liever niet" uses the midpoint.

## Verification
Backend: core `FunctionsServiceTest` (I3 property), `OnboardingServiceTest`, `TodayCallCheckinOnlyPropertyTest` (I2),
`BodyEstimatePropertyTest` + `ExpenditureEstimatorBodyTest` + the extended S2 property test (I1), `CoachContextFunctionsTest`
(I4), the extended `NotificationPlanner` property test (I5); app Testcontainers `OnboardingEndToEndTest`,
`FunctionsEndToEndTest`, `ManualWeightEndToEndTest`, `ManualWorkoutEndToEndTest`, `BodyTargetEndToEndTest`,
`SyncBackfillProgressTest`, migration tests for V46 (existing users completed and all on; a new user not) and V47, the
`CrossUserIsolationTest` + `DataTables` (I6), WireMock: no write method reaches the Garmin stub (I7). Clients: the four
parity tests, store and screen tests, snapshots, simulator and browser walks on the fixture scenarios of §10. Owner:
the iPhone checks per batch in `docs/design/onboarding/plan.md`.

## Rulings
Numbered E1-E17 (architect, 2026-12-05). E1-E11 rule the designer's word findings W1-W11 and E12-E15 the clarifications
C1-C4 of the sign-off in `docs/design/v4/decisions.md` (section "Onboarding, functions and the no-Garmin v1", commit
62ba1a72). Accepted words are in the §12/§13 tables, the only source.

- **E1 (W1) accepted.** `fn.weight.off` NL "… en geen melding om te wegen." ("weegmoment" is a weigh-in, as in
  `fn.why.WEIGH_INS`); EN unchanged.
- **E2 (W2) accepted.** `fn.why.FOOD_DAYS` NL "… op {n} van de laatste 28 dagen …"; EN unchanged.
- **E3 (W3) accepted.** `today.coachReading` "De coach leest zich nog in. …" / "The coach is still catching up. …".
- **E4 (W4) accepted.** New row `optin.offList.one`, used when `coachOff` has exactly one item (all three function names
  are "het" words); §3.4 updated.
- **E5 (W5) accepted.** New row `nog.ok.s1` for energy 3 (the track's "Oké", `frontend/lib/i18n/nl/v2.ts:48`);
  `nog.good.s1` for 4-5. Client-side choice from `verdict.checkin.energy`; no backend change; §5.2 table updated.
- **E6 (W6) accepted.** `nog.honest` "Zonder gekoppelde Garmin …" / "Without a connected Garmin …": true for NONE and
  PENDING alike, so no second variant.
- **E7 (W7) accepted.** Stored records are deleted with "Verwijderen" (glossary): `nog.weight.delete/deleted`,
  `nog.workout.delete/deleteConfirm`, `nog.body.remove/removed` reworded, EN "Delete"/"Deleted.". Keys unchanged.
- **E8 (W8) accepted.** "(optioneel)" in `nog.workout.distance` and `nog.workout.title`; EN unchanged.
- **E9 (W9) accepted.** `nog.body.sex` "Waarmee mag de formule rekenen?" / "What may the formula use?".
- **E10 (W10) accepted.** New rows `nog.workout.error.kind`, `nog.workout.error.intensity`, `nog.body.error.activity`;
  existing §9 codes, no new one: `400 WORKOUT_INVALID` with `field` `kind` / `intensity`, `400 BODY_INVALID` with
  `field` `activity`. Field → word map for both clients: weight `kg` → `nog.weight.error.kg`, `date` → `nog.error.date`;
  workout `date` → `nog.error.date`, `kind`, `intensity`, `minutes`, `distanceKm` → `nog.workout.error.distance`, `title`,
  `planItem` → their `nog.workout.error.*` rows; body `heightCm` → `nog.body.error.height`, `birthYear` →
  `nog.body.error.birthYear`, `activity` → `nog.body.error.activity`, `BODY_UNDER_18` → `nog.body.error.BODY_UNDER_18`;
  `409 GARMIN_CONNECTED` on any manual write → `fn.error.GARMIN_CONNECTED` (and the client re-reads `/api/functions`).
  `BODY_INVALID` `sex` cannot occur from these clients (E15).
- **E11 (W11) accepted.** New row `nog.weight.showAll`; the Gewicht list of own entries shows the newest seven (D92), then
  "Toon alle {n}" ({n} = all manual points in the 90-day window). No REST change (`GET /api/weight` already returns them).
- **E12 (C1) accepted.** A PENDING user's Vandaag shows only the existing key banner; `strip.noKey` is used in flow steps
  2-3 only (§4 updated).
- **E13 (C2) accepted.** The `fn.bodyData` door shows only while Eten is on (the body form lives under Eten's hidden
  routes); §3.5 updated.
- **E14 (C3) accepted.** The step-2 live Vandaag preview never shows a synthetic verdict, score or metric; `fn.example`
  marks only the example Gepland row. Before the person's own numbers exist, the preview shows the blocks' shapes and
  the person's own words only.
- **E15 (C4) accepted.** An unanswered sex choice is sent as `UNSAID` (what `nog.body.sexHelp` promises); the server keeps
  "all four required" (§5.4) and is unchanged.
- **E16 Foundation readings (5216db8b, `core/port/OnboardingPorts.kt`) accepted as ADR 0033 §2, §3.2.**
  `FunctionEvidence.foodDays28` / `weighIns90` return `Evidence(days, known)` (the `why` table compares `days` with the
  threshold before it looks at `known`). `FunctionsRepository`: `find` (null = not fixed), `insertIfAbsent` (the fix,
  `ON CONFLICT DO NOTHING`), `set` (one switch, marks it chosen, false without a row: `FunctionsService.set` fixes first,
  then sets, in one transaction). `OnboardingRepository`: `find`; `saveStep` upserts and leaves a completed row unchanged;
  `saveGarminAnswer` creates the row at `WELCOME` when there is none and on an existing row (also a completed one, the
  Functies button of §3.5) changes only the answer; `finish` sets step `COACH` for both `DONE` and `LATER` (the step means
  nothing once completed) and is idempotent, keeping the first `completedAt` and `completedVia`.
- **E17 Active functions without a `user_functions` row** (the ADR was silent). The server's one answer is
  `FunctionsService.active(userId)`: the stored row's switches when it exists, else **the live defaults of §3.2** for the
  current mode and evidence (CONNECTED: Weekplan on, Eten on iff `foodDays28 ≥ 7`, Gewicht on iff `weighIns90 ≥ 1`;
  PENDING/NONE: Weekplan on, Eten and Gewicht off), computed per call and never written by a read. The coach context
  and tools, the daily note, the consent list, notifications, the week planner, the S2 training adjustment and the setup
  checklist all read it, so the server matches what `GET /api/functions` shows (`fixed: false`). Only users created after
  V46 by the admin can be in this state (V46 and `AuthBootstrap` give everyone else a row), and only until step 2 or
  `finish`; their coach is off until step 3's consent, so in practice only the planner, notifications and the setup list
  read it. `ActiveFunctions.ALL_ON` is not a fallback for a missing row; it is used only for a client-side non-200
  (§9 compatibility).

Rulings E18-E23 (architect, 2026-12-05) rule the O1 implementers' open points (merged at ec414b0b).

- **E18 The first-sync gate (N5, §4).** Evidence: a stream's backfill completes only in a run in which all its chunks
  were stored (`SyncService.kt:413-420`: an exception leaves `backfillCompleted` unset, the stream is recorded as failed
  and the run goes on, `:346-367`), and `SyncPlanner.kt:18-19` keeps planning the backfill until then; so one stream
  that keeps failing (the 120 per-day `FOOD_LOG` requests, `SyncStream.kt:26`, or a stream added later, which starts
  incomplete for every existing user) would keep `complete` false for good. B's adapter
  (`app/coach/SyncFirstSync.kt`: CONNECTED and not every stream complete) would then take the owner's daily note away.
  **Ruling:** `FirstSync.running(userId)` is true only when all of: mode CONNECTED; the user's onboarding is not
  completed via `EXISTING`; the stored key has a `keySetAt` (`GarminConnectionService.kt:23`; null for the environment
  key, `:55-59`) less than 24 hours ago (injected `Clock`); and `SLEEP` or `HRV` has not completed its backfill (the
  advice streams, as `daysIn`). `GET /api/sync/status` `backfill` gains `active` = this value (§4, §9); the Vandaag strip,
  the first-sync headline and the note's wait read `active`, never `complete`. The `FirstSync` port is accepted; it moves
  from `core/planner/DailyNoteService.kt:32` to `core/port/` with this change (ports live there). Tests: the owner case
  (EXISTING, environment key, a FOOD_LOG stream that never completes → the note is written), a new user (gated until SLEEP
  and HRV complete), the 24 h cap (a failing SLEEP stream stops gating after 24 h), a key rotation by an existing user
  (not gated).
- **E19 `PUT /api/functions/garmin` check order confirmed.** Missing or non-string `answer` → 400 `INVALID_PARAMETER`
  (shape), a stored key → 409 `GARMIN_CONNECTED`, an unknown string → 400 `INVALID_PARAMETER` (field): exactly §9's
  order (auth, shape, `GARMIN_CONNECTED`, field validation).
- **E20 `get_status` and `get_body` under mode ≠ CONNECTED.** `get_status` (`CoachReads.kt:139-152`) returns the night,
  readiness score and band, the lead domain/state and `provisional`: Garmin concepts that are empty or misleading without
  a key and contradict the no-Garmin prompt rule. **Ruling:** for mode NONE or PENDING `get_status` returns only `date`,
  `callLevel`, `callBasis` and `movers` (the keys `night`, `provisional`, `leadDomain`, `leadState`, `readinessScore`,
  `readinessBand` are absent); for CONNECTED it gains `callBasis` and is otherwise unchanged. `get_body`
  (`CoachReads.kt:184-195`) returns only the open spots, which are always-on data: unchanged. I4's oracle gains the
  absent `get_status` keys. *Interim (confirmed, O1):* until O2 adds `Call.basis`, `get_status` derives `callBasis` from
  the mode (GARMIN when CONNECTED, else CHECKIN), for CONNECTED users too; this equals §5.2 exactly, because
  `checkinOnly` is set from `mode != CONNECTED`. O2 replaces the derivation with the call's own `basis` (§5.2).
- **E21 Weekplan off and the food target: corrected.** B classifies the whole day as REST (`TargetService.kt`, 433fb8f3:
  `TrainingDayResult.REST`, `priorLong` 0). `TrainingDay.classify` (`TrainingDay.kt:33-40`) also counts the Garmin
  activities done that day; those are not the plan, and the person really trained. **Ruling:** with Weekplan off only
  the plan items drop out: `TrainingDay.classify(emptyList(), activities[today])`, `t` from its strongest intensity, tLong
  from it, and `priorLong` computed as with Weekplan on (it already reads done activities only). §3.3 and ADR 0022 F30.5
  rewritten. Test: Weekplan off, a 100-minute run done today → the same LONG day and adjustment as with no plan and
  Weekplan on; a planned session not done → no adjustment.
- **E22 B's placements accepted, one correction.** The Sunday-draft skip in `SundayDraftJob`
  (`SundayDraftJob.kt:9,29`, outcome `SKIPPED_WEEK_OFF`) instead of `CoachScheduler` is accepted (the job is the one place
  that decides a draft). `hidden` is always present in the notification settings (`NotificationResponse.kt:29`; `[]` when
  nothing is hidden) is accepted. `TOOL_OFF` (`ChatTools.kt:149`) as the only new tool code, with refused profile fields as
  `FIELD_NOT_ALLOWED` (`:369`, listing only the allowed fields) and refused routes as `UNKNOWN_ROUTE` (`:647`), is
  accepted. **Correction:** the general `UNKNOWN_ROUTE` message at `ChatTools.kt:659` still lists every route and
  `food:<yyyy-mm-dd>`; it lists only the routes of functions that are on, as `:647` does (`food:<yyyy-mm-dd>` only with
  Eten on), so a refusal never tells the model about a hidden part. Test: Eten off, `show_link("nonsense")` → the message
  contains neither `food` nor `food:`.
- **E23 `daysPlanned` is read, never assumed.** The contract fixture's `daysPlanned: 10` (the test configuration) is
  correct as it is; clients always render `backfill.daysPlanned` (§4 "never hard-coded") and no client test, snapshot or
  fixture assertion may rely on 180. The §9 example's 180 is the production default (`application.yml:61`), not a
  contract value.

Rulings E24-E25 (architect, 2026-12-05) rule two gaps from the opus review of O1 (HEAD 1e94d5e5).

- **E24 Where the weight direction lives in the context.** Evidence: `profileMap` (`CoachContext.kt:190` onward) has no
  `weightDirection`; only `nutrition` carries it, and the filter (`:174-176`) removes a profile key that never exists. With
  Eten off and Gewicht on the coach lost the direction while `update_profile` still accepted it. **Ruling:**
  `profileMap` gains `"weightDirection"` (the profile's value; null = not chosen, computed as maintain); it is present
  whenever Eten or Gewicht is on and removed when both are off. `nutrition.weightDirection` is unchanged (present while
  Eten is on). §3.3 rewritten. I4's oracle: Eten off + Gewicht on → `profile.weightDirection` present, `nutrition` absent;
  both off → neither.
- **E25 "Existing user" for the V46 backfill.** Evidence: an admin reset sets `must_change_password = true`
  (`JdbcUserAdminRepository.kt:64`), so an existing user mid-reset without a key or coach profile (only check-ins or a
  journal) got no row and would see the flow with PLAIN defaults, against owner decision 6. **Ruling:** existing =
  `must_change_password = false` **or** at least one row, at migration time, in any public base table with a `user_id`
  column other than `user_onboarding`, `user_functions` and two bookkeeping tables that are not the person's data:
  `auth_session` (an invited user who logged in once without choosing a password has a session) and `feedback` (V45 rate
  limit and screenshots) (V46 at 2b35b76f; generic over the catalog like `V38__drop_user_id_defaults.sql`,
  so no table list to keep in sync; `garmin_connection` and `coach_profile` are covered by it). An invited user who never
  logged in has no rows and still sees the flow. V46 is on no applied database outside tests (checked: not on `main` or
  `origin/main`), so it is **edited in place** for this, once, before it reaches `main`; from then on never. The V46
  migration test gains: a reset user with only a `morning_checkin` row is completed EXISTING and all on; an invited user
  without rows gets nothing.

Rulings E26-E28 (architect, 2026-12-05) rule the gaps from the opus review of O2 (merged at eb8e6e79).

- **E26 (must) The verdict around a CHECKIN call.** Evidence: `/api/status` computes
  `DisagreementRule.of(checkin?.energy, call)` for every call (`core/status/StatusService.kt:154`); on a CHECKIN call the
  energy is compared with a level it made itself (`VerdictLead.kt:96-100`), giving FEEL_LOWER / FEEL_HIGHER whose words
  speak of "je cijfers" (`frontend/lib/i18n/nl/status.ts:125,137`). `provisional = nightStatus != IN`
  (`StatusService.kt:145`) and `VerdictLead.lead` returns NIGHT_PENDING first (`VerdictLead.kt:30`) though no night ever
  arrives without a key. **Ruling, for `call.basis = CHECKIN`:** `verdict.disagreement` is **null**;
  `verdict.provisional` is **false**; `verdict.lead` is decided only from the call's LIMITS reasons
  (`COMPLAINT` → BODY with its spot, `ENERGY_LOW` → FEEL LOW, `VerdictLead.kt:56-63`), else `NONE`: never NIGHT_PENDING,
  LEARNING, RECOVERY, SLEEP_STRESS or PERFORMING. One place: `StatusService` passes the basis to `DisagreementRule.of`
  and `VerdictLead.lead`, which return these values for CHECKIN (GARMIN unchanged bit for bit). Clients show no
  disagreement sentence, no "voorlopig" marking and no night-pending words; a BODY or FEEL lead uses its existing lead
  words (FEEL: "Je voelt je {word}.", `status.ts:86`, which needs no numbers); with lead NONE the §5.2 headlines stand.
  `/api/home` carries none of these fields (`HomeResponse.kt:33`, the call only): nothing to change there. Tests: the
  three cases named by the review (energy 1, energy 2, PAIN + BAD) give null / false / FEEL or BODY; a GARMIN-basis
  status is unchanged. The `status-checkin-*` contract fixtures are re-generated by the shape test after the fix.
- **E27 Editing a linked manual workout.** The link means "this item of this date was done by this workout" (POST
  requires an item of the workout's date, §9). **Ruling:** an edit that changes the **date** unlinks: in the same
  transaction `plan_item` becomes null and the item is reverted exactly as on delete (a still-DONE item → PLANNED, or
  MOVED when it was moved; an item changed since is left alone). An edit of kind, minutes, intensity, distance or title
  keeps the link and changes nothing in the plan (POST does not require the kind to match either). `planItem` in a PUT
  body stays ignored: relinking is done by deleting and entering from the item. Tests: date change reverts; kind change
  keeps DONE; an item re-planned since is untouched.
- **E28 Manual entries stay out of logs.** Evidence: `WeightController.kt:35` and `ManualWorkoutController.kt:50,54`
  take `@RequestBody body: Any?`, so a DEBUG request-body log line would print the kg and the workout title.
  **Ruling:** yes, out of logs too, the same rule as body data (§7): the manual-weight and manual-workout request bodies
  are wrapped like `FoodBodyRequest` (`FoodBodyController.kt:35-36`, delegating JSON, `toString` = `…(***)`), and no log
  line, exception message or ProblemDetail `detail` carries a kg value, a workout title, a height, a birth year, a sex or
  an activity. A log-capture test at DEBUG for each of the three write endpoints asserts the values are absent. §7 now
  reads "the workout title and the kg never in a log" in addition to "never to the coach".

Rulings E29-E34 (architect, 2026-12-05) rule the words the O3 builders missed (merged at 7f862fbc). New rows are in §13.

- **E29 The startdoel doors: two keys, one meaning each.** `nog.body.door` ("Startdoel instellen") is the door while
  `targetNeeds` is `BODY` (no body data yet); `fn.bodyData` ("Gegevens voor je startdoel", §12.2) is the door to edit
  existing body data, on the Eten target page and in Functies (§3.5), on both clients (a client may read a row of the
  other dictionary). `nog.body.title` ("Je startdoel") is only the body form's page title. The web's edit door changes
  to `fn.bodyData`.
- **E30 409 `GARMIN_CONNECTED` on a manual entry (weight, workout, body form when it writes a weight).** As E10: the
  form shows `fn.error.GARMIN_CONNECTED` as its error line (assertive), the client re-reads `GET /api/functions`, and the
  entry control then disappears (`canEnter` false) while the line stays until the person leaves the page. Saying
  nothing is not allowed (the person's input would vanish without a reason): the web changes to the app's behaviour.
- **E31 Trainingen's lede without a key.** For mode NONE and PENDING the hidden "je horloge" lede is replaced by the new
  row `nog.workouts.lede` ("Trainingen die je zelf invoert."); for CONNECTED the existing lede is unchanged.
- **E32 No "Zonder Garmin" top line on Verloop.** Verloop has no date top line (it is not a day page); for mode NONE its
  lede is the sentence `nog.verloop` (which already starts with "Zonder Garmin"), without a date. The words alone as a top
  line are not used. `nog.top` is Vandaag's only.
- **E33 Deleting a weigh-in asks first, on both clients.** Title: the new row `nog.weight.deleteConfirm` ("Dit weegmoment
  verwijderen?"); message: the row's own label as the list shows it (e.g. "za 5 dec · 81,0 kg", the existing date
  format and kg format); the destructive button `nog.weight.delete`, the cancel button `food.cancel` (ADR 0022 §10,
  "Annuleren", as the food delete confirm). The app's row-label title changes to this title with the label as message.
- **E34 The kind is not preselected.** No pre-picked answers (D72): a new manual workout starts without a kind; the web
  select shows the new row `nog.workout.kind.none` ("Kies een soort") as its empty, non-submittable first option; the
  app's segmented control starts with no segment chosen (no placeholder needed). Saving without a kind shows
  `nog.workout.error.kind`. Entered from a plan item (§5.5) the kind is prefilled from the item.

Rulings E35-E42 (architect, 2026-12-05) rule the gaps from the O3 code and design reviews.

- **E35 (must) "Zo leert het" without Garmin.** `target.learn.weight` and `target.floorNote` speak of Garmin
  (`frontend/lib/i18n/nl/food.ts:267,270`, ADR 0022 §10 `:460,463`). **Ruling:** three rows in ADR 0022 §10 (F30.7):
  `target.learn.weight.manual` (the designer's words; EN "enter it under Weight") replaces `target.learn.weight` while the
  mode is not CONNECTED (where the weight comes from, whatever the source); the floor line follows a new server field
  `target.floorBasis` (`GARMIN | BODY | NONE`, §9): GARMIN → `target.floorNote` (unchanged), BODY →
  `target.floorNote.BODY` (the designer's words), NONE (only the 1200 minimum) → `target.floorNote.NONE`. Backend:
  `TargetService` sets `floorBasis` from the `B` it used (§5.4.2); a client without the field shows `target.floorNote`.
- **E36 Notes and Fits under a CHECKIN call.** Notes that need no Garmin data stay on both clients: on REST the rest
  note ("Rust telt mee…") shows under the because line and `nog.honest`; notes built on Garmin data (night, readiness,
  load, week) are absent. The web adds the rest note. Fits: the night gate (no Fits while the night is PENDING) applies
  to a GARMIN call only; under CHECKIN `verdict.fits` is shown as served: `ok` is empty without Garmin history (manual
  workouts do not feed Fits, §5.5), `avoid` rows from a spot ("Liever niet") show. The app removes its night gate for
  CHECKIN.
- **E37 No Garmin disclosure on a CHECKIN call.** The "Training, herstel en slaap" disclosure (and its domain answers)
  is absent for every CHECKIN call, PENDING included (E26: no night-pending words); a PENDING user keeps only the key
  banner (E12) as the door to Garmin.
- **E38 One BODY lead on both clients.** The app's verb forms are the rule: new §13.1 rows `nog.lead.body.PAIN`
  ("Je {part} doet pijn"), `.SORE` ("Je {part} heeft spierpijn"), `.STIFF` ("Je {part} is stijf"), joined as today:
  `{lead}, dag` + U+00A0 + `{n}: {healing}.` (the existing join, `V3Dict.kt:374`; EN `day`). Both clients use these rows
  for the BODY lead on every basis (GARMIN too); the web's `Je ${part} is ${kind}` (`status.ts:85`, EN `:78`) goes.
- **E39 Trainingen for a NONE/PENDING user with old Garmin workouts.** `nog.workout.empty` shows only when there are no
  manual **and** no Garmin workouts. With Garmin rows and no manual ones, the "Zelf ingevoerd" group shows its header
  and the `nog.workout.add` door without an empty line, and the Garmin list follows unchanged (kept data, as it was).
- **E40 "Aan de slag" without a key.** For mode ≠ CONNECTED the next-step card sits after the check-in (the check-in
  stays the first read, §5.1). NONE has no `GARMIN_KEY` step (§3.3, confirmed); PENDING keeps it.
- **E41 Manual workouts page at 20.** Both clients show the newest 20 manual workouts, then `nog.workout.showAll`
  ("Toon alle {n}", new §13.3 row, {n} = all fetched) reveals the rest of the at most 200 already fetched; no extra
  request.
- **E42 Verloop and charts without a key (D92 confirmed).** Mode NONE: the lede is `nog.verloop` in lede style; no slope,
  no bands, no Per dag; **Per week stays**, with manual sessions counted in its sport lines only (no Garmin marks, no
  dash for missing metrics, no "geen ochtenden"). Both clients build it this way (the web restores Per week, the app adds
  it). Charts for mode ≠ CONNECTED (designer W-S3): a series of Garmin's burned calories (source GARMIN days) and its
  key are hidden; ADAPTIVE days are drawn with their existing words in every mode (E47); BODY days use
  `target.history.keyExpenditure.BODY` / `target.history.expenditure.BODY` (E44). (E44 and E47 replace "any series that
  names 'verbrand' is hidden" and "labelled with `target.expenditure.BODY`".)

Rulings E43-E49 (architect, 2026-12-05) rule the O3 fix-round re-review and design re-check (merged at 7960d93b).

- **E43 The compact check-in card on a CHECKIN call.** On a GARMIN call the card says what the check-in changed; on a
  CHECKIN call the verdict above it already *is* the check-in, so the card repeats nothing: no "Meegenomen" sentence and
  no "Je advies …" part on either client. It shows one door, the new §13.1 row `nog.checkin.edit` ("Check-in
  aanpassen"), which opens the check-in for editing (allowed all day, ADR 0009 §3). The app's "Je advies blijft …"
  wording goes too.
- **E44 The expenditure key without Garmin.** For BODY days the chart's key uses the new ADR 0022 §10 row
  `target.history.keyExpenditure.BODY` ("wat je verbrandt (geschat)") and the line's end label
  `target.history.expenditure.BODY` ("geschat {kcal}"); never the long `target.expenditure.BODY` sentence (that stays in
  the ledger). When the expenditure line equals the target line on every drawn day (no deficit, surplus or adjustment),
  the expenditure line and its key entry are not drawn: the key lists only what is visible.
- **E45 Empty weeks in Per week (NONE).** A week without a manual session shows its heading with the new §13.1 row
  `nog.week.empty` ("Geen trainingen ingevoerd.") under it, in `ink3`; weeks are not folded (the four weeks stay a fixed
  frame, D84).
- **E46 Said once, and lines that do not split.** `target.learn.weight.manual` (ADR 0022 §10) becomes "Daarvoor is ook
  je gewicht nodig: vul je weegmomenten in bij Gewicht." / "… enter your weigh-ins under Weight.": the frequency is said
  only by `target.grip.SPARSE` ("Weeg je een keer per week."). No-break spaces are written in the ADR cell as the
  six-character escape backslash-u00A0 (never a typed U+00A0) in `target.floorNote`, `target.floorNote.BODY`,
  `target.floorNote.NONE` (between "1.200"/"1,200" and "kcal") and `nog.weight.manual` (between its words); the client
  joins the weight readout and `nog.weight.manual` with U+00A0 (a code escape) + "· ": the dot stays with the text before it, so no
  line starts with a dot (2026-12-24, #189; it was " ·" + U+00A0, which let a line start with one). **Tooling (lead, `tools/`):**
  `words.mjs` must pass a backslash-uXXXX escape in a cell through as the same escape in the generated TS and Kotlin
  source (today `esc` doubles every backslash, `tools/words.mjs:48`), and the parity tests decode it in ADR cells before
  comparing. Until that tool change lands, these four rows are not re-copied.
- **E47 ADAPTIVE is drawn in every mode.** Without a key ADAPTIVE is learned from the person's own intake and manual
  weigh-ins, not from Garmin, so it is not hidden: its existing words (`target.expenditure.ADAPTIVE`, the existing key)
  show for every mode. Only GARMIN expenditure is hidden for mode ≠ CONNECTED (E42 rewritten).
- **E48 `floorBasis` of stored days.** `food_target_day` has no floor-basis column and none is added (no migration):
  `floorBasis` is computed only for today's target (the live `B`, §5.4.2) and is **null** for every stored earlier day;
  the server never guesses it. Clients: today → the note of E35; a stored day with null → `target.floorNote` when the
  mode is CONNECTED (true for those days), and **no floor note** when the mode is not CONNECTED (which floor applied is
  unknown).
- **E49 The BODY target's direction.** `TargetService` passes the profile's direction and pace for every source
  (`core/food/TargetService.kt:250-252`): BODY does not ignore it. The fixture `food-body-target.json` is right for its
  world: `BodyTargetEndToEndTest` produces it without a `coach_profile` row (`BodyTargetEndToEndTest.kt:93-101`), so
  direction null (not chosen, computed as HOLD, ADR 0022 F23.6). The inconsistency is the client scenario's profile
  (LOSE, inherited from another scenario): the `no-garmin-food` scenario gets its own `GET_coach_profile.json` with
  `weightDirection: null` and pace 0, the realistic new-user state. No backend change.

Rulings E50-E58 (architect, 2026-12-06) rule the gaps the O4 code and design reviews found (web at 9b7976c4 on
`onboarding/o4-web`; design D93, `docs/design/v4/decisions.md:1451-1508`). Each binds the app too unless it says
otherwise. New rows are in §12.2, §12.4 and §12.5.

- **E50 Coach texts that promise a week plan, with Weekplan off.** Evidence: ADR 0021 §10 rows outside the Week tab
  still promise a plan: `settings.coachNote.off` (`docs/adr/0021-week-planner-coach.md:487`,
  `frontend/lib/i18n/nl/week.ts:154`; web `CoachSettings.tsx:588`, app `PlanText.kt:609`), `model.removeNote` (`:590`,
  `week.ts:257`; web `ModelGroup.tsx:513,528`, app `CoachSettings.kt:246-247`, the hint and the confirm), the chat's
  coach-off state `chat.offBody` (`:468`, `week.ts:135`; web `CoachChat.tsx:498`, app `CoachChatScreen.kt:246`), the
  consent card's own `optin.lead` "Om je week te plannen …" (`:472`, `week.ts:139`; web `OptIn.tsx:35`, app
  `CoachSettings.kt:148`), and "Aan de slag": `setup.lede` "… je week plannen" (`:599`, `week.ts:266`; web
  `SetupView.tsx:90`, app `CoachSettings.kt:520`) and `setup.continue` "Naar je week", a link to `/week` (`:610`,
  `SetupView.tsx:138-140`), a hidden route with Weekplan off. **Ruling:** while Weekplan is off (the functions store's
  `week.on`; before the first read, the last known set) both clients show the §12.5 row instead of the original:
  `settings.coachNote.offNoPlan`, `model.removeNoteNoPlan` (hint and confirm alike), `chat.offBodyNoPlan`,
  `optin.leadNoPlan` (everywhere `optin.lead` shows: flow step 3, the chat's off state, Instellingen › Coach),
  `setup.ledeNoPlan`; the web's `setup.continue` link becomes `coach.toToday` (§12.4) to Vandaag (the app has no such
  link). Weekplan on: the originals, unchanged. Only Weekplan decides (Eten and Gewicht do not touch these sentences).
  `week.noneBody.rules` (`week.ts:75`) needs no variant: it lives on the Week tab, which is hidden. The new rows keep the
  glossary's coach voice (`docs/design/glossary-nl.md:148-149,172-174`: "de coach" (hij), "taalmodel" only where setup
  needs it, "Er gaat niets naar buiten").
- **E51 "Wat de coach van je weet" hides the rows of an off function.** Evidence: the read view and the form show every
  profile field whatever the functions (web `ProfileSummary`, `CoachSettings.tsx:455-491`, form `:316-428`; app
  `ProfileRead`, `CoachSettings.kt:574-587`, form `:636-760`). **Ruling (as §3.3: hidden, values kept, back when on):**
  the rows and form fields of an off function are exactly the profile keys §3.3 takes out of the context
  (`CoachContext.kt:228-230`) plus the food-only values `update_profile` refuses (§3.3):
  - Weekplan off: `profile.sessionsPerWeek` (Trainingen per week), `profile.fixedSessions` (Vaste trainingen, with
    `profile.fixedAdd`), `profile.times` (Tijden; in the form `profile.earliest`, `profile.latestEnd`,
    `profile.buffer`) = `sessionsPerWeek`, `fixedSessions`, `earliest`, `latestEnd`, `bufferMinutes`.
  - Eten off: `profile.mealSlots` (Maaltijden in je plan), `profile.dislikes` (Liever niet eten) and the Vaste
    maaltijden group (`fixedMeal.title`; web `FixedMealsGroup`, `CoachSettings.tsx:655`; app `FixedMealsGroup`,
    `FixedMealPages.kt:66`) = `mealSlots`, `dislikes`, `fixedMeals`; `profile.carbGuide` (`carbGuide`, absent with
    `nutrition`, `CoachContext.kt:127`); and the pace: the row `profile.pace` ("Afvallen of aankomen") shows the
    direction only (`profile.direction.short.<dir>`, or `profile.direction.unset`), and the form keeps the direction
    choice without "Hoe snel", its pace note and `profile.goalReached` (all three speak of the dagdoel,
    `frontend/lib/i18n/nl/food.ts:306-309`) = `weightPaceKgPerWeek`.
  - Gewicht off: `profile.weightGoal` (Streefgewicht, with `profile.weightGoalDate` and the note
    `profile.weightGoalGarmin`) and `profile.weighDays` (Weegdagen) = `weightGoalKg`, `weightGoalDate`, `weighDays`.
  - Eten **and** Gewicht off: the row `profile.pace` goes as well (`weightDirection`, E24).
  - Always shown: `profile.goal` (Wat je wilt bereiken) and `profile.notes` (Verder nog); the page's other groups
    (workouts, focus) are not function data in §3.3 and stay.

  Hidden fields keep their values: the form's save (`PUT /api/coach/profile`, a whole-profile write, web
  `CoachSettings.tsx:262-280`) sends each hidden field's stored value unchanged, never null or empty (`weighDays` and
  `fixedMeals` stay absent unless changed, as today: absent keeps); a direction change with Eten off keeps the stored pace
  when the new direction allows it, else that direction's default (the existing rule, `CoachSettings.tsx:338-341`). The
  focus entries into the form (pace, carbs, weigh days from Gewicht, Eten or Meldingen) start only on visible pages, so
  none points at a hidden field. The remaining rows close up: no gap, no placeholder.
- **E52 Meldingen: where a hidden kind comes back, and the Details line.** Evidence: `fn.settings.notify` ends "De rest
  regel je bij Meldingen." (§12.2) and D93 also puts it at the foot of Meldingen' Soorten (`decisions.md:1495-1496`),
  where it points at the page it is on; `hidden` (§9) also holds `workout`/`garmin` without a key, which no function
  brings back. The Details toggle's line `notify.details.sub` "Afstand en duur, in Training binnengekomen en Je week."
  (`frontend/lib/i18n/nl/notify.ts:84`; web `NotificationSettings.tsx:355`, app `NotificationPages.kt:248`) names T1 and
  T5, which can be hidden. **Ruling:** `fn.settings.notify` shows on Instellingen › Functies only. On Meldingen, under
  Soorten and only when `hidden` is non-empty: `fn.notify.hidden` when it holds `weighIn` or `week` (a function is off),
  `fn.notify.hidden.garmin` when it holds `workout` or `garmin` (no key), both (in that order, a paragraph each) when
  both apply. The Details line is composed from the visible kinds: `fn.notify.details` with {list} = the existing kind
  names `notify.type.T1` ("Training binnengekomen", `notify.ts:56`) and `notify.type.T5` ("Je week", `:64`) of the kinds
  not in `hidden`, in that order, joined as §12 lists (" " + `list.and` + " "); with both visible the composed text
  equals `notify.details.sub` exactly in both languages (a parity assertion beside §3.4's). With neither visible the
  toggle "Trainingscijfers tonen" is not drawn (it would change nothing; its stored `details` value stays, like a hidden
  type's), and the group "Details in meldingen" keeps only `notify.details.never`, which stays true.
- **E53 PENDING: no lead line in the Garmin block.** Evidence: for PENDING, §3.6 gives Eten and Gewicht the reason
  `NO_KEY` (unless chosen) and §3.5 repeated `fn.why.NO_KEY` as the block's lead, so the page said it three times (web
  `FunctionsSettings.tsx:151` on `onboarding/o4-web`). **Ruling:** the rows keep `fn.why.NO_KEY` (§3.6 unchanged: it says
  why the row is off); the PENDING Garmin block has no lead line, only the row `fn.connectGarmin` › and the quiet button
  `fn.noGarminAnswer`, and keeps its accessible name `garmin.name`. When both rows were chosen (no reason line) the door's
  own words say it; no lead comes back. After `answer: NO` the block becomes the NONE block with its lead `fn.noGarmin`,
  announced politely as before. NONE is unchanged. §3.5 amended.
- **E54 The consent list before its last part.** Evidence: with Weekplan and Eten off, `coachSends` ends GOALS, CHAT
  (§3.3 removes FREE_TIME, RECIPES, FOOD, ESTIMATES), so the composition reads "… je doelen en wat je over jezelf schreef
  en wat je de coach vertelt". `optin.part.GOALS` itself cannot change: with all twelve parts it must reproduce
  "je doelen en wat je over jezelf schreef," inside `optin.sends` (`docs/adr/0021-week-planner-coach.md:474`), which the
  parity test asserts. **Ruling:** a variant, not a rewording: `optin.part.GOALS.beforeLast` ("je doelen, wat je over
  jezelf schreef") replaces `optin.part.GOALS` exactly when GOALS is directly followed by the last part, giving "… je
  dagboek, je doelen, wat je over jezelf schreef en wat je de coach vertelt". GOALS and CHAT are never removed (§3.3), so
  this happens only with Weekplan and Eten both off; with all twelve GOALS is never before the last part, so the parity
  with `optin.sends` is untouched. The parity test gains this case (Weekplan and Eten off, both languages).
- **E55 The web's door to the Garmin key.** Evidence: the web has no Koppelingen › Garmin page: `/settings/koppelingen`
  holds calendars and Mealie (`SettingsGroups.tsx:103-106`), and the key card (`GarminConnectionCard`) sits in the
  Gegevens group of the settings root after the sync tables (`StatusPanel.tsx:125-126`, `app/settings/page.tsx:25-27`);
  O4 links `fn.connectGarmin` to `/settings` (`FunctionsSettings.tsx:153`), as the existing "no sync" links do
  (`TodayView.tsx:243` `noSyncLink`, `DailyDashboard.tsx:110` `noGarminData.link`). **Ruling (web only; the app keeps
  Koppelingen › Garmin):** the key card's section carries `id="garmin"`; `fn.connectGarmin` and the two "no sync" links
  go to `/settings#garmin`. Arriving with that hash (also by a same-page navigation), the page scrolls the card into view
  once it has rendered (it loads after the page) and moves focus to its heading (`tabIndex={-1}`), once; no smooth
  scroll under reduced motion. The "change server" links to `/settings` (`PageState.tsx:70` and the Kracht and exercise
  error states) are about the server, not the key, and stay. Moving the card to `/settings/koppelingen` is out of O4
  (§14).
- **E56 Chat history with Weekplan off: confirmed, history is not rewritten.** The chat's proposal cards are the OPEN
  proposals of the week read plus this visit's replies (`CoachChat.tsx:387`, drawn at `:427-450`); with Weekplan off no
  new adjust proposal is made (§3.3) and the REST API keeps answering, so "Pas het plan aan" / "Hou het plan" on an older card
  still work. **Ruling:** the lead's direction stands: the cards stay as they are, actionable; a decision changes only the
  stored plan (kept data, shown again when Weekplan comes back), with the existing result line. Reason: the chat is a
  record of what was said, and a card that silently went dead or disappeared would rewrite it; nothing reaches the person
  unasked (no push, no new card). Old link chips in the history (`CoachLinks`, `:426`) to `week` or `food` keep their
  target and land on §3.3's hidden-route line (web) or Vandaag (app).
- **E57 The web's first paint draws the right tabs.** Evidence: the server HTML has all five tabs (the store's server
  snapshot is all on, `frontend/lib/functions.ts:24,84` on `onboarding/o4-web`) and the client reads the last known set
  from localStorage only after hydration (`:26-35`), so a person with Eten off sees the Eten tab and `+` flash on every
  load. **Ruling (web; the lead's direction, with one change):** the last known set lives in one first-party cookie
  `gc-fn` (named like `gc-lang`, `frontend/lib/i18n/lang.ts:7`): the value is three characters `1`/`0` for week, food,
  weight in that order (`101` = Eten off), the attributes are `gc-lang`'s (`path=/; max-age=31536000; samesite=lax`,
  `LangProvider.tsx:38`), and nothing else is in it: no user id, no mode, nothing personal. The client writes it on every
  200 view that passes the contract check (where it now writes localStorage, `functions.ts:67-72`); a failed read leaves
  it. The root layout reads it with `cookies()` (as `lib/i18n/server.ts:6`) and hands the flags to the functions store
  as its initial value, used for the server render and the hydration snapshot alike, so the tabs, the `+` and a hidden
  route's line are right in the first HTML and the first client render agrees; a missing or malformed cookie means all
  five. `GET /api/functions` stays the only truth: the cookie decides only what is drawn until the read lands, and the
  backend never reads it (the `/api` proxy may forward it; it is ignored). **The change:** the localStorage copy
  (`garmincoach.functions`) is dropped, not kept beside the cookie: two stored copies can disagree (the server would draw
  one set and the client hydrate another, which is the flash again); the client removes that key on load (guarded) for
  browsers that hold it from the O4 build. **Shared browsers:** logout and logout-all (`frontend/lib/auth.ts:74,78`) and
  the login page on mount (an expired session ends there without a logout) expire the cookie (`max-age=0`), remove the
  old localStorage key and reset the in-memory store, so the next person starts from all five, never the previous
  person's set. Like `gc-lang` it is a functional first-party cookie (no consent prompt; §7 unchanged). App: unchanged
  (the in-memory store of the session, §3.3), reset on logout and on a change of user; nothing is persisted.
- **E58 A switch write's answer is the view; the newest write wins.** Evidence: `PUT /api/functions/{name}` and
  `PUT /api/functions/garmin` return the full view (§9), yet O4 sends a `GET` after each (`FunctionsSettings.tsx:82-84,
  100-101`; D93's "the shell re-reads after every write", `decisions.md:1478-1479`), and a read already in flight when a
  write is sent can answer after it with the state from before the write, flipping a tab back. **Ruling (both
  clients):** the 200 of either write goes into the shared functions store exactly as a read's 200 does (the same
  contract check, the same cookie write of E57), with no follow-up `GET`; the done line `fn.done.<fn>.<on|off>` follows
  that body's `<fn>.on`. Order: every functions request (GET or PUT) takes the next number from one counter when it is
  sent; a response, a failed GET included, is applied only when its number is higher than that of the last applied
  response **and**, for a GET, no PUT was sent after that GET was sent. So a read sent before a write never overwrites
  the write's result, two quick taps end in the later tap's state, and a read sent after the last write applies as
  usual. A failed PUT (non-200, network error, or a body that fails the contract check) changes nothing in the store,
  returns the switch (§3.5) and sends one GET (the server may have stored the write before the connection broke). The
  consent write (coach on/off) does not return the view and keeps its re-read (§10 amended).
- **E59 (lead, 2026-12-06) A pushed page of a function that goes off closes too.** Evidence: the app keeps Vandaag ›
  Gewicht (pushed, not a tab) and a `food-target` pushed from Gewicht on screen after Gewicht or Eten is turned off
  (O4 app review; `App.kt:238` and `selectVisibleTab` check only the tab). **Ruling (app):** when the visible set
  changes, every route in the stack for which `RouteIsOff` is true is dropped (SwiftUI `paths`, Compose `weightOpen` /
  `foodPage` and their kin), in the same step that resolves the tab, so the person lands on the nearest remaining page
  (Vandaag when nothing remains). Web: already covered, a stale path renders the hidden-route page (§3.3).
- **E60 (lead, 2026-12-06) The consent card never under-discloses.** Evidence: the app drops a `coachSends` code it has
  no word for (`FunctionsText.kt:90-93`), and the web review asked the same of `isView`; an older client against a
  newer server would then show a "Gaat mee" list that omits a part the model does get. **Ruling (both clients):** if
  `coachSends` holds any code the client has no `optin.part.*` word for, the card shows the full ADR 0021 `optin.sends`
  text in place of the composed list (the pre-O4 text names everything the coach could get; saying too much is safe,
  saying too little is not). `coachOff` codes without a word are dropped from "Staat uit" (that row only ever narrows).
  A test per client with one unknown code.
- **E61 (lead, 2026-12-06) Vandaag reads the sync status itself and follows the first sync.** Evidence: §4 assumes an
  "existing sync-status read" on Vandaag that did not exist; O5 web added one `GET /api/sync/status` per Vandaag load for
  CONNECTED users, polling (5 s) only while `backfill.active` (O5 web review). **Ruling (both clients):** accepted, one
  read per Vandaag load, the poll only while `active`, with a backoff after a failed read (10 s, 30 s, then stop until the
  next load/foreground). While the poll runs, Vandaag re-reads its status/home when `daysWithData` changes or `active`
  turns false, so `today.first` gives way to the advice without a reload and never falls back to the pending words. "Alles
  binnen" is remembered per session (in memory, across Vandaag mounts), not per mount. Moving `backfill.active` onto
  `/api/home` is a later contract change (§14).
- **E62 (lead, 2026-12-06) The strip announces a state, never a count.** The polite live region holds only the state
  sentence (`strip.sub.known` at known; the done line and its sub at done), written once when the state changes; a
  growing `daysIn` never rewrites it. `strip.failed` uses the existing sync failure words of Vandaag (or the key-state
  words for INVALID/EXPIRED), never `lastRun.error` (backend text). Both clients.
- **E63 (lead, 2026-12-06) The step-2 preview is a picture, not a second app.** Web: the preview (an iframe of the real
  Vandaag, accepted) is mounted only while the flow is two columns (≥ 900 px); it gets the flow's functions view and sync
  status pushed in, so it sends no `GET /api/functions` after a switch and runs no poll of its own; its own ink capsule
  (the prompt slot) is not drawn (one ink per screen, D6). App: the same, the preview is drawn from the flow's stores. The
  `fn.example` Gepland row (D94 l.1564) is built on both clients. Web has no AX type sizes: `fn.tabs.spoken` is app-only
  (the web bar is aria-hidden and the `fn.done.*` lines carry the change). The onboarding step reads and writes follow
  E58's rule (one counter; a read sent before the newest step write or finish never applies), and a `PUT /api/onboarding`
  or finish 200 with `show: false` closes the flow.
- **E64 (lead, 2026-12-06) A failed read never closes an open flow.** §9's "any non-200 = no flow" is the start-up rule.
  Once the flow is open (web `/welkom` showing a step, app cover presented), only a 200 with `show: false` closes it; a
  failed foreground/focus read keeps the flow at its step. Both clients.
- **E65 (lead, 2026-12-25, #328) The app's first frame has the tabs of the last answer.** Evidence: `FunctionsStore` kept
  the switches in memory only, so every start drew Eten and Week on and Energie off until `GET /api/functions` answered: with
  Energie on every tab moved, and a tab that is off came by (seen on an iPad simulator, 9 to 13 frames). **Ruling (app;
  replaces "App: unchanged" of E57 and "nothing is persisted"):** the device keeps the four switches of the last 200 and
  whether the app starts on Energie (`GET /api/display`), in one record of the preferences with the server's address
  (`ShellMemory`). The next start draws the bar and selects the start tab with it; the answer still wins and is kept in its
  turn. The record is forgotten whenever a login ends (logout, everywhere, account deleted, rejected login, other server), so the
  next person starts from all five, and an answer that arrives after that writes nothing. "Known" stays "answered by the server":
  the mode, the consent card and the wait of a tapped notification do not read the record. **A read without a connection** says
  nothing about the switches, so the tabs stay as they are; a 404, a 500 or a broken body still means all on, Energie off (§9). Web:
  unchanged (E57's cookie; a page without a connection is not loaded at all).
