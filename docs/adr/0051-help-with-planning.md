# ADR 0051: Help with planning (the question and the Sunday message)

Status: accepted (lead, 2026-12-26). Issues #332 (step 1) and #333 (step 2) of #246. Design: `docs/design/ux/2026-12-26-week-planner.md`
(accepted by the owner, 2026-12-26) and its look, `docs/design/ux/2026-12-26-week-planner-look.md` ("the look", M1 to M11, S1 to S6).
**Words: §9 here counts, everywhere. Place, size and order: the look, then this ADR, then the design.** Steps 3 to 5 are out (§11).

The owner's four answers, which no ruling here may change: (1) two switches, Weekplan and Hulp bij plannen; (2) the Sunday message stands
on Vandaag; (3) after a yes only the Sunday notification is on; (4) help also works without the coach.

Short names used below: **help** = the stored answer; **help is on** = help said yes **and** Weekplan is on; **W** = the week a message is
about (its Monday); **the job** = `SundayDraftJob`. "Local" is always the server's clock in `garmincoach.sync.zone`.

## 1. What the code does now (read 2026-12-26)
- The Sunday draft is made for everybody with a profile, the coach on and Weekplan on (`core/planner/SundayDraftJob.kt:30-32`), at Sunday 18:00
  local (`app/scheduling/CoachScheduler.kt:33`), one user after the other on the coach executor, which has **one** thread
  (`app/config/CoachConfiguration.kt:117`). An open or accepted plan for that week stops it (`SundayDraftJob.kt:35-37`).
- A plan can already be made without the coach: `WeekPlannerService.draft` (`:80-92`) falls back to rules with reason `OFF`, `NOT_CONFIGURED`
  or `FAILED`. So a failing model never means "no plan"; only an unexpected error stores `FAILED` (`:67-77`).
- Vandaag shows a waiting draft of this or next week as a door on the web (`frontend/components/week/TodayPlan.tsx:95`) and as a card in the app
  (`mobile/ui/.../screens/today/TodayParts.kt:526`). Both clients read both weeks there already (`frontend/components/week/useWeek.ts:109-115`,
  `mobile/shared/.../state/PlanStore.kt:49-50`).
- The coach note of the evening starts at 18:00, the same minute as the job (`core/chat/CoachChatService.kt:377-392`).
- The switches live in `user_functions` and change only through `FunctionsService.set` (`core/onboarding/FunctionsService.kt:88-96`); a GET never
  writes (`:110`). `onCount` and `onCountAll` feed "4 van 5" (`:133`, `:138`; `frontend/components/settings/SettingsGroups.tsx:73`).

## 2. Step 1: the choice

- **H1 Storage.** Three columns on `user_functions` (§7): `planning_on`, `planning_chosen_at` (null = never answered), `planning_asked_on` (the
  Friday of the one weekend in which the question was on a screen).
- **H2 Default.** Off and "never answered" for everybody: new, existing, made by the admin, and the bootstrap owner. No backfill, no "existing users
  start with it on": who gets Sunday drafts today is asked like everybody else.
- **H3 It is not a fifth function.** It is no `FunctionName`, is not counted in `onCount` or `onCountAll` (an app on a phone would say "6 van 5"), and never
  stands in `coachOff` or in what the model reads. A fallback "all on" (`ActiveFunctions.ALL_ON`; the web's failed read) never turns help on.
- **H4 One writer.** `FunctionsService.setPlanning(userId, on)`: fixes the defaults first, like `set` (E16), then in the same transaction stores
  `planning_on` and `planning_chosen_at = now` (also when the value stays the same: H20 needs that). **On while Weekplan is off** also sets
  `week_on = true, week_chosen = true`. Off changes nothing else.
- **H5 Weekplan off while help is on:** the stored answer stays, help is not on, and the row "Hulp bij plannen" is not shown. Weekplan on again: help is
  on again as it was. No switch flips by itself (ADR 0033 I3). Since the row and the question are hidden while Weekplan is off, the "turns both on" case
  of H4 happens only when another device turned Weekplan off a moment ago; the result line then says both (`planning.done.on.week`).
- **H6 The setup (step Functies).** The question of §9.1 under the switches, before the weight question, only while Weekplan is on there. A tap saves at
  once (`PUT /api/functions/planning`), as the switches do. No answer = nothing is written; "Verder" works. Weekplan turned off there: the
  question goes, an answer already given is kept.

### The question once, on Vandaag
- **H7 The server decides** (`planning.ask`, §6.1), on its own clock. `ask` is true when **all** hold:
  1. the setup is done and its local date is at least 7 days ago (`user_onboarding.completed_at`; one rule for `DONE`, `LATER` and `EXISTING`);
  2. today is Friday, Saturday or Sunday; 3. Weekplan is on; 4. never answered;
  5. `planning_asked_on` is null **or** is the Friday of this weekend; 6. the server is not in demo mode (its PUTs are refused).
- **H8 "Really on the screen"** = the question line and each of the two buttons has been completely inside the visible part of the page for one second without a
  break, not necessarily at the same moment (at the largest text the card is taller than the screen), with the tab visible or the app in front. Then the client sends
  `PUT /api/functions/planning/asked` with `{"friday": "2027-01-08"}`, the Friday of the weekend in which it was on the screen, once per visit. The server stores that
  date where the setup is done, the column is null, the person never answered and the date is this or an earlier weekend's Friday, **on any day of the week**; else it changes
  nothing (it does not make a `user_functions` row either) and still answers 200. A card that was drawn on Sunday and is first seen after midnight counts for the
  weekend in which it was drawn.
- **H9 Never twice.** After that write, `ask` is false for ever once that weekend is over, on every device. In the same weekend a second device may still show the
  question until one of them answers: that is the same one time. An answer on any device ends it everywhere at the next read; two different answers: the last one
  wins, as with every switch. **A lost report:** the client also keeps the Friday on the device (web `localStorage`, app settings, both cleared with the
  account's other local data) *before* sending. With a kept Friday that is not this weekend's it never shows the question again, and while the server's answer still says
  never answered it sends that same Friday again, once per visit. What is left: every report of that device was lost, or it did not open Vandaag again, **and** another device does the next weekend.
- **H10 The place** is the next-step place under the check-in. Order: change proposal → **question** → Sunday draft card → Aan de slag. A higher card means:
  question not drawn, so not reported, so it waits for the next Friday. "Higher card" means it exists, also while the open check-in hides it, so the question is not
  drawn before the first read of the week has ended (well or badly). A change proposal that arrives while the
  question stands waits for the next visit. The question also shows while the check-in is still open (look M8: today
  `TodayScreen.kt:480` returns null there; only the question, and Monday's message in step 2, get past that line).
- **H11 `ask` is read live.** Only from an answer of this visit, never from the `gc-fn` cookie, a cached view or a fixture default. Both clients read the
  functions again when Vandaag comes to the front and their last answer is from an earlier local day. No `planning` in the answer (an older server): no
  question, no row, no setup question.
- **H12 After the tap** the result line stays for this visit only (§8.1). `nextOn` picks its words: today = tonight, today is Sunday and `nextOn` is not = next Sunday, else
  Sunday (look M5). "Maak nu een plan ›" opens Week, it makes nothing.

### The Sunday job from step 1 on
- **H13** Its first condition becomes "help is on, and the answer is from before this run's 18:00" (the moment of the tick, not of this person's turn in the queue: who says yes at 18:01
  reads "Volgende zondag"), and no longer the coach: no profile or coach off = a plan from the rules. After `generate` it reads the switches again: help not on any more = it discards the
  plan, only while that is still `DRAFT`. **A plan without any workout is discarded at once**, in step 1 too; nothing is shown (with no coach and no history the rules place nothing).
  The help reader is a required argument of the job; no default means on. `SKIPPED_NOT_ENABLED` becomes
  `SKIPPED_HELP_OFF`. Everything else in the job stays. In step 1 the draft is still shown by the web door and the app's card.
- **H14 Drafts that already wait** when step 1 goes live, for somebody who never chose: left alone, shown as now, gone with their week. A row does not say who made it, and
  a draft the person asked for must not vanish. From then on nobody gets a new one without a yes.
- **H15 The app on phones (0.2.0)** knows no question, so somebody who uses only that app and never answers elsewhere gets no Sunday draft until they update. That follows from
  the owner's rule; the release text says it.

## 3. Step 2: the Sunday message

- **H16 What it is.** One row in `week_message` per person and week (§7), written only by the job. `GET /api/week` of week W shows it as `message` (§6.3). Its text is the plan's
  `focus`, its rows are that week's `days`: no second model call, no copy of the plan. **When:** from the moment the job is done on Sunday until Monday 23:59 local
  and only while help is on. The message `PAUSE` has no row: it is served on the local day of `planning_paused_at`, that day only.
  **A row counts** when it is `EMPTY` or `FIXED`, or when its plan has a `source`. The database keeps `source` null until a plan becomes a draft, so the row of a running, failed or withdrawn run does not
  count. That one test (`WeekMessage.counts`) stands in front of everything that reads a row: the message, "ignored" (H20), skip and looked (H24), undo (H25) and the job itself. So nothing ever has to be cleaned up.
- **H17 The job, in this order, for week W = the Monday after the tick:**
  1. H13's first condition does not hold → stop. 2. A row for W that counts → stop. 3. `failStale`; then a `GENERATING`, `DRAFT` or `ACCEPTED` plan for W → stop, **no row**: the person already planned.
  4. `planning_paused_at` is set → stop. 5. Ignored three times (H20) → set `planning_paused_at` to now, stop; no plan is made.
  6. **Nothing to plan with** → H19 empty, stop; the model is not called. It means: no fixed sessions and no usual sport by the rules planner's own filter (not `OTHER`, at least 0.5 times a week; one shared function
     with `FallbackPlanner`), and, only when the coach can make the plan (on, and its model available), also no "trainingen per week" of 1 or more.
  7. **The start, one transaction:** `startDraft` and the row `PROPOSAL` with its plan's id (written over a row that does not count).
  8. `generate`. An unexpected error → the plan is `FAILED`, as now (H18).
  9. **The end, one transaction,** in place of `complete`: `generate` takes what to do with the finished content, and by default completes, as `POST /api/week/draft` does. The switches are read again. Then the first that fits:
     help not on any more → discard the plan; no workouts, from the rules, with nothing to plan with (6, counted without the coach) → discard, H19 empty; no workouts otherwise (a holiday that fills the calendar) → discard, no message, the evening note comes as always;
     only fixed sessions and no meals → discard, H19 fixed; else the plan becomes `DRAFT` and the row's `made_at` is now. A discarded plan never was a draft here, so its row does not count.
     This takes the place of step 1's discards after `generate` (H13). A plan that is no longer `GENERATING` by then stores nothing.
- **H18 Failure and a server that was down.** A model that fails is not a failure here (rules make the plan). The same job runs once more on **Monday 07:00** (`garmincoach.coach.monday-cron`, default `0 0 7 * * MON`)
  for W = this week, only for who answered yes before the Sunday 18:00 before it. It does not know why Sunday left nothing: it is for everybody without a row that counts and without a plan, so also for somebody whose own
  plan of W is gone by then. Then nothing until the next Sunday; nobody is told.
- **H19 Empty, and only fixed sessions.** Rows `EMPTY` and `FIXED`, written every time it is true (so the Monday run does not ask the coach for the same plan again), but each served at most in the first two such
  weeks since `planning_chosen_at`; after that `message` is null and the evening note comes as always. The words of `FIXED` say what stands there,
  never that the week is "full" (one basketball night is not a full week). Neither has a choice to make, neither leaves a draft, and neither counts for H20. If the person makes a plan for W themself, the server stops sending
  the message; `EMPTY` also goes once there is a fixed session.
- **H20 Ignored** is derived when the job runs, never counted up: a `PROPOSAL` row whose `tapped_at` is null and whose plan is still `DRAFT`, made after `planning_chosen_at`.
  The pause comes when the rows of W−7, W−14 and W−21 days are all three ignored; a week without such a row (own plan, empty, only fixed sessions, server down) breaks the three. Not opening the app counts
  as ignored (§12). Any answer counts, wherever it is given: taken, "Niet deze week", "Gooi weg" in Week, "Bekijk in Week" on the message.
  **Resuming:** "Weer sturen" = `PUT /api/functions/planning {"on": true}`: clears the pause and renews `planning_chosen_at`, so the three start again. The switch stays on during a pause.
- **H21 One message, not three.** While the server sends a `message`, in both clients:
  - the evening note: `DailyNoteService.current` answers `NONE`, and `generate` stores nothing, on a Sunday while `GET /api/week` would serve this person a `message` (one function, `WeekMessage.served`, for both). Check it before the model
    status and again inside the background work. The note's turn normally comes after the message. A note that got into the queue just before the jobs may still be written and seen, until the message is served.
    No message (failed, own plan, a week the calendar fills): the note comes as always. A client that draws the message on a Sunday draws no note, also not one it still holds.
  - the web door and the app's draft card skip a draft with `sunday: true` (§6.3) and look at the other week: not on Sunday, not on Monday, not later that week, not after help is switched off. The row exists before the
    draft does (H17.7), so there is no moment, and no crash, that leaves a door. Drafts the person made keep their door. After Monday the proposal is only in Week.
- **H22 The place.** Sunday directly under the verdict; Monday in the next-step place with the order of H10, where it takes the question's rank (they never meet: one needs a yes, the other none). It waits behind a change proposal that this client's page really draws.
  It is put in only by a read that comes with opening Vandaag, coming back to it (tab visible, app to the front) or refreshing (pull; ↻, "Nu ophalen" and the iPad's ⌘R on Vandaag once their fetch has ended, also when it failed or did not start), and only while the page is at its top, as the note (`useCoachNote.ts`, `TodayScreen.kt:511`); else at the next such
  read (look M10). Those reads take **both** weeks; today the web reads no week on coming back or ↻ (`useWeekToday`, `TodayView.tsx:353`), and the app's pull only this week (`TodayScreen.kt:528`). Who keeps the page in view while the job runs sees neither note
  nor message until then. A session of today that is over (`sessionPassed`, web `lib/planWeek.ts:102`, app `PlanText.kt:131`) is not a row; with no row left, text and buttons stand alone.
  When the plan has meals (plan meals in the served `days`), `week.msg.meals` stands under the rows: taking the plan also writes them to Mealie. Nothing is reported as seen, so H8's rule does not apply here.
- **H23 "Neem dit plan"** = the existing `POST /api/week/plans/{id}/accept`. On a second device, or when Week changed it meanwhile: 409 `NOT_A_DRAFT` or 404 → read the week again and show what is
  true now, without an error line. No guardrail is checked or skipped differently from accepting in Week. The line afterwards names the first `PLANNED` session that is not over (`week.msg.taken.first`); none left → `week.msg.taken`.
- **H24 "Niet deze week"** = a new call, `POST /api/week/plans/{id}/skip`: it discards only a `DRAFT` (`discardDraft`). Week's `discard` also throws away a plan that was taken, so a card left open on another device must not use it.
  **"Bekijk in Week ›"** opens W and sends `PUT /api/week/plans/{id}/looked`; losing that call costs nothing but one possible "ignored".
- **H25 Undo** of both = one new call, `POST /api/week/plans/{id}/reopen`: `ACCEPTED` or `DISCARDED` → `DRAFT`. It says which answer it takes back (`TAKEN` or `SKIPPED`, §6.3): an old "Toch bekijken" on a second device never undoes a plan
  that was taken after it. Allowed only for a plan a message row that counts points at, and only
  **on the local day of the answer** (`accepted_at`, or `updated_at` of a discarded plan; `WeekPlan` gets that field). One transaction, in this order; a refusal rolls all of it back:
  1. lock the plan row, and close the plan's open change proposals (so one being accepted at this moment is waited for);
  2. refuse (`PLAN_IN_USE`), whatever the plan's status, when anything happened to it: a workout, **fixed ones too**, that is not `PLANNED`, was moved or has an activity, or a change proposal of this plan that was accepted. Undo must
     not throw away something that happened, and so it never has to put a mark on a fixed session back anywhere. `setWorkoutStatus` and `matchWorkout` therefore write only while the plan is `ACCEPTED`, holding its row (`FOR SHARE`);
  3. turn a `FAILED` plan of that week into `DISCARDED`, before this one changes, as `createGenerating` does (`JdbcWeekPlanRepository.kt:73-77`): the week shows the last of its open and failed plans, and that must be this one;
  4. this plan: `DRAFT`, `accepted_at` null, `mealie_sync` `NONE`; and `tapped_at` is stamped, so an undone answer is not "ignored". A draft started at the same moment breaks the unique index `week_plan_open_idx`: that
     `DuplicateKeyException` is caught outside the transaction and becomes 409 `DRAFT_EXISTS`.

  Then, on the coach executor, it deletes the plan's Mealie entries. It clears the stored id and status **only of entries that are really gone** (deleted, or Mealie says there is none; today `deleteEntries` hides a failure), and
  the sync creates nothing for a meal that still has an id: it marks it `DONE`. So Mealie being down during the undo never gives a meal twice (only an entry whose creation timed out, of which we have no id, can: `MealieClient.createEntry`). Entries that could not be deleted go when the plan
  is skipped or discarded; nothing retries by itself.
  An already open plan answers 200 and changes nothing (a double tap).
- **H26 "Nooit meer sturen"** (only after "Niet deze week") = `PUT planning {"on": false}`; its undo "Zet terug" = `{"on": true}`, on the same line, for this visit. Afterwards the switch is the way back.
  Switched off while a proposal is open: the message goes, the proposal stays in Week, nothing is deleted.
- **H27 A new proposal meanwhile** (discard in Week, then "Maak een weekplan"): the message is about its own plan only, so it disappears; the new draft is the person's own and has the door.
- **H28 Without the coach** (`source = FALLBACK`): eyebrow without "Van je coach", no coach text, and the line `draft.fallback.*` of ADR 0021 §10 under the rows. `EMPTY`, `FIXED` and `PAUSE` say "ik" when the week's
  `coach.enabled && coach.available`, else "we".
- **H29 Open sore spot.** Nothing new is decided: the guardrails already lower the plan. When a workout in the proposal has `G3` in `adjustedBy` the message has the line `week.msg.eased`.
- **H30 The coach's text.** The draft prompt says what `focus` is: at most two short sentences, about 110 characters, why the week looks like this, no list of workouts (look S2; `PlannerPrompts.kt:123` only says
  "short and plain"). Also what Week shows as its heading. The hard limit of 300 (`PlanParser.kt:27`) stays; the card wraps.
- **H31 To see if it works** (#333 "look at how many are taken"): no new counting. `week_message` with its plan's status answers it in one query on the server.
- **H32 "Gepland" on a Sunday without a plan** (designer, 2026-12-27; #348). On the last day of a week without an accepted plan and without a session today, the app's block Gepland on Vandaag says `today.plannedNone` ("Geen training" / "No workout"), not `week.none`:
  "Nog geen plan voor deze week." right under "Je plan staat." read as if the tap had not worked. The last day is `to` of the served week against the device's local day. Nothing else counts (which message stands, help on or off), so nothing moves after the tap. The look is that of
  `week.none`, not of a planned rest day. Monday to Saturday `week.none` stays. The web never says `week.none` on Vandaag and does not change.

## 4. Safety invariants
Each one is a property test written with the function (`testing/test-levels.md`), seeded, with a count that proves the interesting states occurred.

| # | What must never happen | The one function, and who calls it | Oracle and liveness |
|---|---|---|---|
| I1 | A plan, question or message about a plan is made or served for somebody who did not say yes, or has Weekplan off | `PlanningHelp.isOn(stored)`: the job (both crons), `WeekViewService.week` for `message`, the note rule H21 | Random switch, answer and clock sequences; the test keeps its own "last answer and Weekplan" and compares. Live: yes + Weekplan on + a plan from the rules + free time and a usual sport that the fixed sessions and "trainingen per week" leave room for, no plan yet and not paused, always gives a draft on Sunday (step 2: a row that counts) |
| I2 | The question is asked in two different weekends | `PlanningAsk.of(stored, onboarding, now)` for `ask` and for the `asked` write | Two devices with a kept Friday each, reports lost, late and repeated, over 60 days. The test records in which weekends a card was **drawn**, not what was stored: at most one, except H9's last sentence. Live: an unanswered person who opens Vandaag gets it once |
| I3 | A plan counts without a tap | `WeekPlanRepository.accept` is called only by `POST .../accept` (as today); the job never calls it | After any run of the job no plan of that person is newly `ACCEPTED` |
| I4 | Help changes what a plan may hold | The job uses the same `startDraft`, `generate`, guardrails and context as `POST /api/week/draft` | For the same data the context and the rules-made plan are equal with help on and off |
| I5 | Undo, or "Niet deze week" on an old card, loses something that happened or that the person said | `WeekPlanRepository.reopen`; `discardDraft` for `skip` | accept → random status (fixed sessions too, also ones the fixer shifted), move, sync, proposal, `skip` and undo, in random order; the test keeps its own list of what happened: every `DONE`, `SKIPPED`, activity link and move on it is still there afterwards. Also: an `OPEN` or `TAKEN` proposal is always about the plan served as `draft` or `accepted` in the same answer. Live: accept → reopen → accept, and discard → reopen → accept, with nothing between, always work when no session was marked before the first accept |
| I6 | A person is kept being sent proposals they ignore | `PlanningPause.due(rows)` in the job | At most three ignored `PROPOSAL` rows in a row after any `planning_chosen_at`. Live: one answer in between, and the fourth comes |

## 5. What each part builds
- **core:** `onboarding`: `StoredFunctions.planning`, `setPlanning`, `reportAsked`, `PlanningHelp`, `PlanningAsk`; `FunctionsRepository` gets those two writes (and `pause` in step 2). `planner`: the job, `WeekMessage`, `PlanningPause`,
  port `WeekMessageRepository`, `skip`, `reopen`. `planner` and `chat` already read `onboarding`; `onboarding` must not read `planner` (that is why the pause is a column of `user_functions`).
- **app:** the JDBC adapters, the two crons in `CoachScheduler`, the controllers, demo mode for H7.6. Step 2 adds `monday-cron` to the line of `sunday-cron` in `README.md`.
- **web and app:** the places and values of the look §2; one store for the switch, the setup question, the card on Vandaag and "Weer sturen" (web `lib/functions.ts`, app `FunctionsStore`), so all agree without a re-read.

## 6. REST contract
Additive only: old apps ignore unknown keys (`OpenCoachApi.kt:42`; the web parser keeps them, `lib/api.ts:2351`). All calls need a session and pass the filters of ADR 0002 §6 as today.
A PUT or POST without a body needs no content type. In demo mode the PUTs under `/api/functions` answer 403 `DEMO_READ_ONLY` before anything else; the week calls work there as today.

### 6.1. Functions (step 1; `paused` comes with step 2: a step 1 server does not send it)
`GET /api/functions` → 200, one key more:
```json
{
  "garmin": "CONNECTED", "garminAnswer": null, "fixed": true,
  "week": {"on": true, "why": null}, "food": {"on": true, "why": null}, "weight": {"on": true, "why": null},
  "coach": {"on": true}, "energy": {"on": false, "why": null, "consent": "NONE"},
  "onCount": 4, "onCountAll": 4,
  "coachSends": ["RECOVERY", "FEEL", "WORKOUTS", "WEIGHT", "SPOTS", "JOURNAL", "GOALS", "FREE_TIME", "RECIPES", "FOOD", "ESTIMATES", "CHAT"],
  "coachOff": [],
  "planning": {"on": false, "chosen": false, "ask": true, "nextOn": "2027-01-10", "paused": false}
}
```
- `on` is the stored answer, also while `week.on` is false (clients then hide it). `chosen` = answered at least once.
- `nextOn` = the date of the next Sunday 18:00 local strictly after now (at 18:00:00 itself: a week later). Always there. The words say 18:00, so a host who changes `sunday-cron` gets words that do not fit: accepted, said in the README. `paused` missing = false.

`PUT /api/functions/planning` with `{"on": true}` → 200 with the whole answer above. Checked in this order: 400 `INVALID_PARAMETER` (`on` missing or not a boolean). Nothing else can refuse it.

`PUT /api/functions/planning/asked` with `{"friday": "2027-01-08"}` → 200 with the whole answer. 400 `INVALID_PARAMETER` when `friday` is missing, not a date or not a Friday. A Friday in the future, already stored or
already answered: 200, nothing changes.

Clients send neither call when the GET has no `planning` (an older server refuses both).

### 6.2. The unchanged call the message uses
`POST /api/week/plans/{id}/accept` → 200 week; 404 `PLAN_NOT_FOUND`, then 409 `NOT_A_DRAFT`. (`discard` stays Week's own.)

### 6.3. The week (step 2)
`GET /api/week?week=2027-W02` on Sunday 10 January, 18:30 → 200. New: `message`, and `sunday` in `accepted` and `draft`.
```json
{
  "week": "2027-W02", "from": "2027-01-11", "to": "2027-01-17", "view": "DRAFT", "accepted": null,
  "draft": {"id": 412, "status": "DRAFT", "source": "MODEL", "fallbackReason": null,
    "focus": "Je bent goed hersteld, dus er kan een langere loop bij. Rond je basketbal houden we het rustig.",
    "createdAt": "2027-01-10T17:00:04Z", "mealieSync": "NONE", "sunday": true},
  "days": [
    {"date": "2027-01-11", "busy": [], "allDayBusy": false, "meals": [], "checkinEnergy": null, "callLevel": null, "weighIn": null,
     "workouts": [{"id": 9001, "kind": "RUN", "title": "Hardlopen", "intensity": "EASY", "start": "18:00", "minutes": 35, "why": "Rustig beginnen.",
       "status": "PLANNED", "statusManual": false, "adjustedBy": [], "activityId": null, "fixed": false, "workoutId": null, "occurrenceId": null, "fuel": null}]},
    {"date": "2027-01-12", "busy": [], "allDayBusy": false, "meals": [], "checkinEnergy": null, "callLevel": null, "weighIn": null,
     "workouts": [{"id": 9002, "kind": "BASKETBALL", "title": "Basketbal", "intensity": "HARD", "start": "19:30", "minutes": 90, "why": null,
       "status": "PLANNED", "statusManual": false, "adjustedBy": [], "activityId": null, "fixed": true, "workoutId": null, "occurrenceId": null, "fuel": null}]},
    {"date": "2027-01-13", "busy": [], "allDayBusy": false, "meals": [], "checkinEnergy": null, "callLevel": null, "weighIn": null, "workouts": []},
    {"date": "2027-01-14", "busy": [], "allDayBusy": false, "meals": [], "checkinEnergy": null, "callLevel": null, "weighIn": null, "workouts": []},
    {"date": "2027-01-15", "busy": [], "allDayBusy": false, "meals": [], "checkinEnergy": null, "callLevel": null, "weighIn": null, "workouts": []},
    {"date": "2027-01-16", "busy": [], "allDayBusy": false, "meals": [], "checkinEnergy": null, "callLevel": null, "weighIn": null, "workouts": []},
    {"date": "2027-01-17", "busy": [], "allDayBusy": false, "meals": [], "checkinEnergy": null, "callLevel": null, "weighIn": null, "workouts": []}
  ],
  "proposals": [], "acceptedToday": [], "coach": {"available": true, "enabled": true, "providerName": "Gemini"},
  "message": {"kind": "PROPOSAL", "state": "OPEN", "planId": 412, "fixedCount": null, "madeAt": "2027-01-10T17:05:11Z"}
}
```
`message` is null on every other week and moment. An unknown `kind` or `state`: the client draws nothing. The server fills it only for this week on a Monday and next week on a Sunday, with help on.
The table is about rows that count (H16), and `PAUSE`. While the job runs (`GENERATING`) or after it failed: null.

| kind | state | when | the other fields |
|---|---|---|---|
| `PROPOSAL` | `OPEN` | its plan is `DRAFT` | `planId` |
| `PROPOSAL` | `TAKEN` | its plan is `ACCEPTED`, accepted today (local) | `planId`; words from `accepted` and `days` |
| `PROPOSAL` | `SKIPPED` | its plan is `DISCARDED` today (local), and the week has no other open or accepted plan | `planId` |
| `EMPTY` | `OPEN` | one of the first two (H19), no open or accepted plan in the week, and no fixed session in the served `days` | none |
| `FIXED` | `OPEN` | one of the first two (H19), no open or accepted plan in the week, and `fixedCount` is at least 1 | `fixedCount` = the fixed sessions in the served `days` that are not `SKIPPED`, counted at every read |
| `PAUSE` | `OPEN` | `planning_paused_at` is today (local) | none; `madeAt` is that moment |

Every other combination → `message: null`. `sunday` = a message row points at this plan, whether the row counts or not. In `GET /api/functions`, `paused` = `planning_paused_at` is set and `on` is true.

`POST /api/week/plans/{id}/skip`, no body → 204, then the Mealie cleanup as after `discard`. 404 `PLAN_NOT_FOUND` as in 1 below. Already `DISCARDED`: 204, nothing changes. 409 `NOT_A_DRAFT`: another status (taken elsewhere).

`POST /api/week/plans/{id}/reopen` with `{"answer": "TAKEN"}` or `{"answer": "SKIPPED"}`, the line the person tapped "Toch niet" or "Toch bekijken" on → 200 with the week as above. No or another `answer`: 400 `INVALID_ANSWER`; no body at all: 400 `INVALID_FORMAT`. Checked in this order, 2 to 6 with the row locked:
1. 404 `PLAN_NOT_FOUND`: not this person's plan, or no message row that counts points at it. 2. Already `DRAFT`: 200, nothing changes.
3. 409 `NOT_A_DRAFT`: `TAKEN` while the plan is `DISCARDED`, or `SKIPPED` while it is `ACCEPTED` (answered again elsewhere); the client reads both weeks and shows what is true. 4. 409 `UNDO_OVER`: another status, or the answer was not today.
5. 409 `DRAFT_EXISTS`: the week has another `GENERATING`, `DRAFT` **or `ACCEPTED`** plan, also one that started at this moment; a `FAILED` one does not refuse (H25). 6. 409 `PLAN_IN_USE` (H25).

`PUT /api/week/plans/{id}/looked`, no body → 204; the first time stamps `tapped_at`. 404 `PLAN_NOT_FOUND` as in 1.

Errors are `application/problem+json` with `code`, as every planner error (`ApiExceptionHandler.kt:170-173`):
```json
{"detail": "The plan is already in use", "status": 409, "title": "Conflict", "code": "PLAN_IN_USE"}
```

**App 0.2.0 with a step 2 server:** ignores `message` and `sunday`, keeps its draft card ("Je weekvoorstel staat klaar"), which opens Week, where taking and discarding work and count as an answer. It shows no evening note that Sunday.

## 7. Schema
```sql
-- V70__help_with_planning.sql (step 1)
ALTER TABLE user_functions
    ADD COLUMN planning_on        boolean NOT NULL DEFAULT false,
    ADD COLUMN planning_chosen_at timestamptz,
    ADD COLUMN planning_asked_on  date CHECK (extract(isodow FROM planning_asked_on) = 5),
    ADD CONSTRAINT planning_on_is_chosen CHECK (NOT planning_on OR planning_chosen_at IS NOT NULL);

-- V71__week_message.sql (step 2)
ALTER TABLE user_functions ADD COLUMN planning_paused_at timestamptz;

CREATE TABLE week_message (
    user_id     bigint      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    week_start  date        NOT NULL CHECK (extract(isodow FROM week_start) = 1),
    kind        text        NOT NULL CHECK (kind IN ('PROPOSAL', 'EMPTY', 'FIXED')),
    plan_id     bigint,
    made_at     timestamptz NOT NULL,
    tapped_at   timestamptz,
    PRIMARY KEY (user_id, week_start),
    FOREIGN KEY (user_id, plan_id) REFERENCES week_plan (user_id, id) ON DELETE CASCADE,
    CHECK ((kind = 'PROPOSAL') = (plan_id IS NOT NULL))
);
ALTER TABLE week_message ENABLE ROW LEVEL SECURITY;
CREATE POLICY user_isolation ON week_message
    USING (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint)
    WITH CHECK (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint);
GRANT SELECT, INSERT, UPDATE, DELETE ON week_message TO garmincoach_app;
```
- Existing rows get the defaults; no stored value is rewritten in either file. `user_functions` already has its policy and grants (V46). If V70 or V71 is taken by then, use the next free number.
- **Export (ADR 0049):** the columns come along by themselves (whole rows, `JdbcOwnData.kt:48`). `week_message` goes in `OwnTables.EXPORTED` between `vo2_max` and `week_plan`: order `week_start`,
  retention `day("week_start")`; also in `support/DataTables.kt` and the retention groups of `OwnTablesTest`.
- **Account deletion:** both through the cascade from `app_user`.

## 8. States
Rules above all three tables. **Owner:** the answer belongs to the account's one functions store (web `lib/functions.ts`, app `FunctionsStore`), and ends at log-out, never with the card; the message to the week read (app `PlanStore`, web `useWeekToday`, §8.3). **Which answer wins:** the
newest tap; an older PUT's answer or a GET sent before it never overwrites it (the functions stores number their answers; the week: §8.3). **Other writers of the same fact:** setup, card, switch, "Weer sturen", "Nooit meer sturen", "Zet terug" (planning); Week's own accept
and discard (the plan). **Only a server answer may say** "staat aan", "staat uit", "je plan staat", "geen plan". New controls take no tap for 400 ms (look M9). A session that ended: the login page, nothing kept.

### 8.1. The question (setup and card)
| Action or event | idle | saving | failed | answered (this visit) |
|---|---|---|---|---|
| Tap yes or no | save; the tapped one looks chosen | the last tap wins; the earlier result is not shown | saves again, the line goes | setup: change it freely. Card: only the links are there |
| Answer 200 | | setup: the line under the buttons. Card: result line in its place | | |
| Fails, or no answer | | both buttons back, "Niet opgeslagen." + "Opnieuw" (repeats the last tap); nothing says it was saved | the same | "Toch niet" / "Wijzig" failed: the result line stays, "Niet opgeslagen." under it |
| "Toch niet" (after yes) / "Wijzig" (after no) | | | | "Toch niet" saves no and shows that line. "Wijzig" shows the question again **without saving**; leaving then keeps the no |
| A re-read lands with `ask: false` | the card goes only when the page is at its top and nothing was tapped; else at the next visit | nothing moves | nothing moves | the line stays |
| A change proposal arrives (card) | the question stays for this visit; the proposal comes at the next visit | the same | the same | the line stays |
| Weekplan turned off elsewhere | as above; in the setup the question goes with the switch | the answer decides (H4) | "Opnieuw" still works (H4) | the line stays |
| Leave and come back, a new day, next device | card: again while `ask`. Setup: "Mag later." | the PUT goes on; read again on return | card: the question; nothing was saved | card: gone. Setup: the stored answer is chosen |
| A re-read fails | an open card stays; no card appears | | | |

### 8.2. The switch in Functies
Exactly the switches there today (optimistic, one result line owned by the newest tap, "Opnieuw", the demo line; `FunctionsSettings.tsx:103-261`, `FunctionsStore.kt`), plus:

| State | What stands there |
|---|---|
| Weekplan on, never answered or no | switch off, `planning.off` |
| Weekplan on, yes | switch on, `planning.on` |
| paused (step 2) | switch on, `planning.paused`, "Weer sturen" outside the switch's label; saving it → `planning.resumed`; failed → "Niet opgeslagen." + "Opnieuw", the pause line stays |
| Weekplan off | no row. Weekplan's own tap saves first; the row goes with that answer and comes back if it failed |
| server without `planning`, or the read failed | no row |

### 8.3. The Sunday message
**One card state per visit and per local day**, as built for the question. A visit starts when Vandaag is opened. Coming back to it (tab visible, app to the front) only reads again: it ends no line, link or error. On a later local day it
does start a new visit, wherever the page is scrolled, with the first answer of that day (the app takes the old card away at once) and after a save that still runs; what stood there goes, but a tap made on the new day keeps its result. In front over midnight: in the app nothing moves until it comes to the front again; the web reads again by itself (`useDayChange`), and that answer starts the new visit.
**Older answers:** the app's `Loader` lets the newest read or `set` win. The web's `useWeekToday` numbers nothing today: it gets one counter, raised by every read, tap and answer that sets a week; an answer with an older number is dropped.
On the web the message lives with the page: who leaves while a call runs gets the state from the first read on return; if that still says `OPEN`, a second tap is answered as below.
**Focus:** after a tap on the line; after an undo on the button tapped first, or "Neem dit plan" when that is unknown (other device, new visit). An answer that lands while the person works elsewhere takes no focus and scrolls nothing. "Opnieuw"
gives the focus to the control whose call it repeats. The 400 ms rest also holds for links and for buttons that come back.

| Action or event | `OPEN` | running | failed | `TAKEN` | `SKIPPED` |
|---|---|---|---|---|---|
| "Neem dit plan" | accept | ignored (both buttons rest; the link works) | again | – | – |
| "Niet deze week" | skip | ignored | again | – | – |
| "Bekijk in Week ›" | opens W, sends looked | opens W; the call goes on | opens W | "Je week ›" opens W | – |
| "Toch niet" / "Toch bekijken" | – | ignored | again | reopen → card back | the same |
| "Nooit meer sturen" / "Zet terug" | – | ignored | again | – | `PUT planning`; line `week.msg.stopped`, then back to the `SKIPPED` line |
| Answer 200 (accept, reopen) | | the new state, from the answer's week; it is stored as the week it names (on Sunday that is **next** week, while the web's `setWeek` fills only this week, `useWeek.ts:138`). **The person's own tap decides, for this visit, also when that week has `message: null`** (a page open on Tuesday, help just switched off elsewhere): after accept the `TAKEN` line with its undo, after reopen the card | | | |
| Answer 204 (skip) | | the `SKIPPED` line stands at once; then both weeks are read; a failed read leaves the line | | | |
| Network error or 5xx | | | card or line stays as it was, "Niet opgeslagen." + "Opnieuw" (the same call again) | the same | the same |
| **Lost answer** (the server did it) | | shown as failed; "Opnieuw" gives 204 (skip), or 409 → read again → the true state | | reopen again → 200 | the same |
| 409 `NOT_A_DRAFT`, 404 | | read both weeks; show what is true; no error line | | | |
| 409 `PLAN_IN_USE`, `UNDO_OVER`, `DRAFT_EXISTS` | | | | the line stays, under it `week.msg.undo.over`; the undo link goes | the same, and "Je week ›" (`week.msg.week`, opens W) takes the place of the undo link: the line says that changing can be done there |
| A re-read (other device, Week tab) shows another state | changes at the top of the page, else at the next visit | waits for the running answer | the new state wins, the error line goes | the same | the same |
| A re-read says `message: null` | the card goes (top of the page or next visit), except one the person's own undo just brought back: that stays for this visit | waits | goes (top of the page or next visit); a line or an undone card whose call failed stays, as its own column says | the line stays for this visit | the same |
| A change proposal arrives (Monday) | – | – | – | the line stays; the proposal comes at the next visit | the same |
| A re-read fails | stays (app: read with `keepOnError`, only data answered on the same local day; else the error as before) | stays | stays | stays | stays |
| Only one of the two weeks answers | the week that failed says nothing: no card goes or changes because of it. A message in the week that did land counts, also to put the card in | waits | as `OPEN` | as `OPEN` | as `OPEN` |
| 409 `NOT_A_DRAFT` or 404, and the re-read that must show the truth fails | | | "Niet opgeslagen." + "Opnieuw": nobody knows the truth then | the same | the same |
| Any other read (after a check-in, a saved workout) | may change a card that stands, never puts one in (H22) | waits | as `OPEN` | as `OPEN` | as `OPEN` |
| A demo server refuses the planning answer (403 `DEMO_READ_ONLY`) | | | | – | the demo line of the question card, no "Opnieuw" |
| Midnight Sunday → Monday | next visit: Monday's place | | | next visit: gone; the undo link on a page still open → `UNDO_OVER` | the same |
| Midnight Monday → Tuesday | next visit: gone; a tap on the open page still works | | | the undo link → `UNDO_OVER` | the same |

When a Sunday message goes to nothing on the open page, the page asks once for the coach's note (H21): while the message stood, the server answered `NONE`.
`EMPTY`, `FIXED`: only a link; nothing is saved. `PAUSE`: "Weer sturen" as in 8.2, then the line `planning.resumed`, for this visit, also when the next read has no `message`. While the message stands in the app, the fold ladder stays at step 0 (look M7), and while the verdict shows "Nu ophalen" the
black button is the lighter one (look M6). Changing width or text size changes only the layout, never the state.

## 9. Words
Mechanism, as for ADR 0033 §12 and 0021 §10: the tables below are the source; `node tools/words.mjs docs/adr/0051-help-with-planning.md --section 9.1 --web frontend/lib/i18n --web-file planning --app
mobile/shared/src/commonMain/kotlin/dev/opencoach/mobile/i18n/PlanningDict.kt`, and `--section 9.2 --web-file weekmessage … WeekMessageDict.kt`, fill the blocks between the `GENERATED words` markers (make the new files with their markers by hand first; the tool wants them). Existing parity tests of this form:
`frontend/tests/onboardingWordsParity.test.ts`, `weekWordsParity.test.tsx`, `ownDataWordsParity.test.tsx`; app `OnboardingWordsParityTest.kt`, `PlanWordsParityTest.kt`, `OwnDataWordsParityTest.kt` (path by a Gradle system property). They want exactly three cells per row
and no other table in the section. One new parity test per client covers 9.1 and 9.2. Clients set no-break spaces themselves, as for the other week words.

Reused, not repeated: `fn.dir.later`, `fn.saveFailed`, `fn.retry`, `draft.accept`, `draft.fallback.*`, `workout.fixed`, `workout.minutes`, `intensity.*`.
**One row outside this ADR:** the look (M3) changes `fn.week.on` to "Je week met je vaste trainingen, op Vandaag en in de tab Week." / "Your week with your fixed sessions, on Today and in the Week tab." The parity test holds it to ADR 0033 §12, so the lead changes that row there in the
commit of step 1.

### 9.1. Words of step 1

| key | NL | EN |
|---|---|---|
| planning.question | Kun je hulp of een duwtje gebruiken bij het plannen van je week? | Could you use some help or a nudge with planning your week? |
| planning.yes | Ja, graag | Yes, please |
| planning.no | Nee, ik plan zelf | No, I plan myself |
| planning.setup.yes | Elke zondag krijg je een voorstel voor je week. Jij beslist of je het neemt. | Every Sunday you get a proposal for your week. You decide whether to use it. |
| planning.setup.no | Goed, je plant zelf. Aanzetten kan altijd in Instellingen › Functies. | Fine, you plan yourself. You can always turn it on in Settings › Functions. |
| planning.once.body | Elke zondag krijg je dan een voorstel voor je week. Jij beslist of je het neemt. | You then get a proposal for your week every Sunday. You decide whether to use it. |
| planning.once.foot | Dit vragen we maar één keer. | We only ask this once. |
| planning.once.yes.sunday | Op zondag rond 18:00 staat je eerste voorstel op Vandaag. | On Sunday around 18:00 your first proposal appears on the Today tab. |
| planning.once.yes.tonight | Vanavond rond 18:00 staat je eerste voorstel op Vandaag. | This evening around 18:00 your first proposal appears on the Today tab. |
| planning.once.yes.next | Volgende zondag rond 18:00 staat je eerste voorstel op Vandaag. | Next Sunday around 18:00 your first proposal appears on the Today tab. |
| planning.once.now | Maak nu een plan | Make a plan now |
| planning.once.undo | Toch niet | Never mind |
| planning.once.change | Wijzig | Change |
| planning.name | Hulp bij plannen | Help with planning |
| planning.on | Elke zondag een voorstel voor je week. Jij beslist of je het neemt. | A proposal for your week every Sunday. You decide whether to use it. |
| planning.off | Uit: geen voorstel voor je week op zondag. | Off: no proposal for your week on Sunday. |
| planning.done.on.sunday | Hulp bij plannen staat aan. Zondag rond 18:00 komt je voorstel. | Help with planning is on. Your proposal comes on Sunday around 18:00. |
| planning.done.on.tonight | Hulp bij plannen staat aan. Vanavond rond 18:00 komt je voorstel. | Help with planning is on. Your proposal comes this evening around 18:00. |
| planning.done.on.next | Hulp bij plannen staat aan. Volgende zondag rond 18:00 komt je voorstel. | Help with planning is on. Your proposal comes next Sunday around 18:00. |
| planning.done.on.week | Hulp bij plannen staat aan, en Weekplan ook. | Help with planning is on, and so is Week plan. |
| planning.done.off | Hulp bij plannen staat uit. Je plan en de tab Week blijven. | Help with planning is off. Your plan and the Week tab stay. |

### 9.2. Words of step 2
`{day}` is the full weekday from the clients' own date words, "vandaag"/"today" or "morgen"/"tomorrow"; a client writes a capital where the line starts with it. In the two eyebrow rows it is always the weekday. `{range}` as in the look: "11 – 17 januari".
The text of `FIXED` is two sentences: `week.msg.fixed.next` on Sunday or `.this` on Monday (`.one` when `fixedCount` is 1), then `week.msg.fixed.nothing.coach` or `.rules` (H28). The look calls this state "Full week"; its place and form stand, its words do not.

| key | NL | EN |
|---|---|---|
| week.msg.from.coach | Van je coach · {time} | From your coach · {time} |
| week.msg.from.coach.day | Van je coach · {day} {time} | From your coach · {day} {time} |
| week.msg.from.rules | {day} {time} | {day} {time} |
| week.msg.title | Weekvoorstel, {range} | Week proposal, {range} |
| week.msg.look | Bekijk in Week | View in Week |
| week.msg.skip | Niet deze week | Not this week |
| week.msg.row.spoken | {date}, {time}, {name}, {intensity}, {n} minuten | {date}, {time}, {name}, {intensity}, {n} minutes |
| week.msg.eased | Rustiger gemaakt voor een plek in je lichaam. | Made easier for a spot in your body. |
| week.msg.meals | Met {n} maaltijden. Die zie je in Week. | With {n} meals. You can see them in Week. |
| week.msg.meals.one | Met 1 maaltijd. Die zie je in Week. | With 1 meal. You can see it in Week. |
| week.msg.taken | Je plan staat. | Your plan is set. |
| week.msg.taken.first | Je plan staat. Je eerste training is {day} om {time}: {name}. | Your plan is set. Your first session is {day} at {time}: {name}. |
| week.msg.week | Je week | Your week |
| week.msg.taken.undo | Toch niet | Never mind |
| week.msg.skipped | Geen plan voor die week. Volgende zondag komt er weer een voorstel. | No plan for that week. Next Sunday there is a new proposal. |
| week.msg.skipped.undo | Toch bekijken | View it after all |
| week.msg.stop | Nooit meer sturen | Never send again |
| week.msg.stopped | Hulp bij plannen staat uit. | Help with planning is off. |
| week.msg.stopped.undo | Zet terug | Undo |
| week.msg.undo.over | Terugdraaien kan niet meer. Aanpassen kan in Week. | This can no longer be undone. You can change it in Week. |
| week.msg.empty.coach | Ik weet nog niet wanneer je traint. Kies je vaste dagen, dan maak ik een voorstel. | I do not know yet when you train. Choose your fixed days and I will make a proposal. |
| week.msg.empty.rules | We weten nog niet wanneer je traint. Kies je vaste dagen, dan staan ze in je week. | We do not know yet when you train. Choose your fixed days and they will be in your week. |
| week.msg.empty.link | Kies dagen | Choose days |
| week.msg.fixed.next | Komende week staan je {n} vaste trainingen. | Next week has your {n} fixed sessions. |
| week.msg.fixed.next.one | Komende week staat je vaste training. | Next week has your fixed session. |
| week.msg.fixed.this | Deze week staan je {n} vaste trainingen. | This week has your {n} fixed sessions. |
| week.msg.fixed.this.one | Deze week staat je vaste training. | This week has your fixed session. |
| week.msg.fixed.nothing.coach | Ik zet er niets bij. | I am not adding anything. |
| week.msg.fixed.nothing.rules | We zetten er niets bij. | We are not adding anything. |
| week.msg.pause.coach | Ik stuur even geen weekvoorstel. | I am not sending a week proposal for now. |
| week.msg.pause.rules | We sturen even geen weekvoorstel. | We are not sending a week proposal for now. |
| planning.paused | Op pauze. Er komt nu geen voorstel op zondag. | Paused. No proposal comes on Sunday for now. |
| planning.resume | Weer sturen | Send again |
| planning.resumed | Volgende zondag komt er weer een voorstel. | Next Sunday there is a new proposal. |

"Kies dagen" opens Instellingen › Coach at "Vaste trainingen" (`CoachSettings.tsx`, app `CoachSettings.kt:831`), which works with the coach off. `planning.resumed` tapped on a Sunday before 18:00 still says next Sunday only when `nextOn` is not today; else use `planning.done.on.tonight`.

## 10. Fixtures and tests
**Contract fixtures**, written by the backend's strict shape tests to `docs/adr/0051-fixtures/`, copied to the app as `adr51-*.json` and into web scenarios of `tools/fixtures/` (never by hand):
- step 1: `functions-planning-ask`, `-never` (weekday, not answered), `-yes`, `-no`, `-week-off` (yes stored, Weekplan off);
- step 2: `functions-planning-paused`; `week-message-open`, `-open-rules` (coach off, one `G3`), `-monday`, `-taken`, `-skipped`, `-empty`, `-fixed`, `-fixed-one`, `-pause`, `-running` (`GENERATING`, `message: null`), `-none` (an own draft, `sunday: false`), `-meals`, and the 409s `-in-use`, `-undo-over`, `-draft-exists`.
- `_base/GET_functions.json` gets `planning` with `ask: false`; the ten `0033-fixtures/functions-*.json` and their copies `adr33-functions-*.json` are made again with it.

**Existing tests that hold behaviour that changes** (grep, 2026-12-26):
- step 1, backend: `SundayDraftJobTest` ("a user without the opt-in, or without a profile, gets nothing" turns around; every other case needs help on), `PlannerFunctionsTest`, `PlannerFakes`, `WeekEndToEndTest`; for the new columns and key `FunctionsServiceTest`,
  `OnboardingFakesTest`, `FunctionsEndToEndTest`, `FunctionsClientFixturesTest`, `JdbcFunctionsRepositoryTest`, `support/TestFunctions.kt`. `EnergyFunctionTest` and web `tests/energy/count.test.tsx` must stay green **unchanged** (H3).
- step 1, web: `tests/functions/Functies.test.tsx`, `FunctiesFix.test.tsx`, `functions/fixtures.ts`, `onboardingWordsParity.test.ts` (`fn.week.on`). App: `FunctionsStoreTest`, `FunctionsUiTest`, `FunctionsFixRoundUiTest`, `FunctionsSnapshotTest`, `OnboardingWordsParityTest`.
- step 2: `SundayDraftJobTest`, `DailyNoteServiceTest`, `CoachNoteEndToEndTest`, `PlanTablesTest`, `OwnTablesTest`, `support/DataTables.kt`, `CrossUserIsolationTest`, `WeekEndToEndTest`; web `tests/week/Today.test.tsx`; app `TodayRedesignTest`, `NativeRoutesTest`, `PlanStore` tests. The pictures are in the look §4.

**New tests that must exist** besides §4: a switch flipped **inside** the model call; yes at 18:01 while the person's job runs at 18:03; a card taller than the screen (AX5, web 320 at 200 %) that is still reported; the question on Thursday 23:59, Friday 00:00, Sunday 23:59 and Monday 00:00 local, and across the change to summer time; day 6 and day 7 after setup; yes at Sunday 17:59 and 18:01 (`nextOn`, and the Monday run skips the second one); the message
on Monday 23:59 and Tuesday 00:00; take on one device and "Niet deze week" on the other (409, the plan and its marks stay, the second device shows `TAKEN`); skip, undo, take, and then the old "Toch bekijken" on the other device (409, the plan stays taken, its meals stay in Mealie); reopen while a Mealie sync is queued; a note asked for at 18:00 exactly, with held background work, in both orders (note first: written, then `NONE` once the message is served; job first: nothing stored); two people whose jobs run one after the other.
Step 2 also: reopen beside a `FAILED` plan (the served draft is the reopened one); reopen and `POST /api/week/draft` at the same moment (one wins, the other 409); Mealie down during the undo, then taken again (no meal twice); a week the calendar fills, with fixed sessions in
the profile (no row, the evening note comes); one fixed night and nothing else (`FIXED`, count 1); the server stops between start and end (no message, no door, and the Monday run makes one); a pause set by the Monday run is seen that Monday; the web tab that was hidden
while the job ran shows the message when it comes back; "Neem dit plan" on Monday after today's session is over; a 204 whose re-read fails; a third `EMPTY` and a third `FIXED` (a row, no message, the note comes, the Monday run does nothing); `EMPTY` after days were chosen; a plan with meals and only fixed
sessions (a proposal); an own plan between two ignored Sundays; a workout marked, and a change proposal accepted, at the moment of a reopen; per client: an old read that lands after accept, accept on Tuesday on a page still open, coming back scrolled on a later day, a tap on
the new day, "Zet terug" after switching away and back, "Weer sturen" and then a read without `message`.

## 11. Out, and what must not be blocked
- **Step 3** (change a proposal, move without a card): the link becomes "Verander iets ›" on the same place; `reopen` and `sunday` stay valid for an edited draft, because the message points at the plan and holds no copy.
- **Step 4** (buttons under the note, one question after a missed workout): gates on the same `PlanningHelp.isOn`; `SKIPPED` this week = no questions, readable from the row. `planning.off` gets its longer text then.
- **Step 5** (notifications): one push per `PROPOSAL` row that counts, key W, so the ledger can use it as its subject. After a yes only that one is on, the others off, and they are hidden while help is off. "Meldingen staan uit" in the question comes then. The existing "Je week" push (T5,
  `PushCandidates.kt:144`) stays apart. Nothing in steps 1 and 2 sends a notification.

## 12. Differs from the design
1. "Je plan staat. Morgen om 18:00 begin je met hardlopen." → "Je eerste training is morgen om 18:00: Hardlopen." Names are free text ("Lange duurloop", "Core 20 min"), which do not fit after "begin je met".
2. "Bekijk in Week" without taking the plan is a look, so it does **not** count as ignored. The design left it open.
3. Three ignored must be three Sundays in a row; the design only says three.
4. Undo ends at midnight, and is refused once something in the plan happened, also a fixed session you marked. The design sets no end.
5. Empty weeks: "trainingen per week" in the profile is enough when the coach makes the plan; the rules need a usual sport or a fixed session. A week the calendar fills gives no message at all.
   Without the coach the words promise no proposal ("dan staan ze in je week"): fixed sessions alone never lead to one.
6. "Je week is al vol: vier vaste trainingen" → "Komende week staan je 4 vaste trainingen. Ik zet er niets bij." A plan with only fixed sessions does not mean that nothing else fits.
   At most twice, as the empty week (lead, 2026-12-26); after that the evening note is there again.
7. "Meldingen staan uit… Zet aan" waits for step 5, and the off line in Functies promises nothing about questions until step 4 (as the look says).
8. A Sunday on which the app was never opened counts as ignored (lead, 2026-12-26). After a holiday of three weeks the proposals stop, and after that one Sunday evening only Functies says so. It is the promise "we do not keep sending", and one tap resumes it.
9. "Deze week geen plan." → "Geen plan voor die week.": on Sunday the message is about next week. And the message names the meals in the plan, because taking it writes them to Mealie.
