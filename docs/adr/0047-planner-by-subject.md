# ADR 0047: `planner` by subject

Status: accepted, 2026-12-20 (proposed 2026-12-18). The owner took the advice on all four questions at the end ("Is goed"):
Ja four times. The order is 0045 step 1 first (ports to their own feature), then steps 1 to 6 here, step 7 once `core/port` is
empty, then step 8.

Done, 2026-12-23: all eight steps. The knots of §4 are gone as well (ADR 0045 §7, "The end of `core`"), so `core` has no cycle. The
lists and `tools/core-cycles.py` that this text names are removed. Newer than the text: `TurnsUnderWay` went to `chat`, the workout
tools `BuilderTools` too. And §2's step 7 is done otherwise: `builder`, `coach` and `planner` write the profile through a small class
`CoachProfiles`, not through `CoachProfileService`, whose `save` also adds ids and `madeFrom`: that would be new behaviour.

## Context
ADR 0045 §6 step 2: "`planner` by subject (the profile, the meals, the coach context), with its own ADR". It estimated that
the cycle would go to about 4 packages once the ports are with their features and `planner` is split.

Today (`core-package-cycles.txt`, 2026-12-18) 17 packages and 83 dependencies form the cycle. `planner` has 38 files and
5894 lines. It is in 20 of the 83 lines: it uses 13 packages of the cycle, and 7 use it (`builder`, `coach`, `food`,
`notify`, `onboarding`, `port`, `workout`). Most of what the others take from it are words of the plan (`PlannedKind`,
`Intensity`, `WorkoutStatus`, `PlanWorkout`), the coach profile (`CoachProfile`) and three services (`WeekPlannerService`,
`OccurrenceService`, `WeekSessions`).

Calculated, not estimated. Two facts decide the shape of this ADR:
- With `core/port` as it is (97 types), even a `planner` that is gone leaves 16 packages and 63 dependencies in the cycle:
  `core/port` uses 14 features and almost every feature uses it. The split gives its gain only after 0045 step 1.
- So every step below has two columns: the tree as it is, and the tree after 0045 step 1 ("ports moved": each other type of
  `core/port` with the feature that owns it, mostly its only user; `TransactionRunner`, `NestedTransaction`, `BackgroundWork` to
  `core/shared`). That second column is a calculation of a future tree, not a promise.

How: per top-level declaration, from its own imports, the names it uses of its own package, and fully named types (comments
left out). For today this gives exactly the 83 lines of the test. `tools/core-cycles.py` moves only the importers' side of a
type, so it does not see the own imports of what moves (it shows `plan` out of the cycle even without the code of step 1)
nor what a step changes in code; its numbers are in the last column for the steps that are moves.

## Decision

### 1. Four packages, every file placed
No `domain/` or `application/` folders (0045 §1). Short nouns, as the others.

| Package | What it is | From `planner` | Lines |
|---|---|---|---|
| `plan` (new) | The words of a week plan that other features use: what a planned workout and meal are, their kinds, statuses and texts | `PlanModels.kt` (all 17 types), `Words.kt`, `DayWords.kt`; `IsoWeeks` out of `CoachContext.kt`; `OneVoiceKind` out of `OneVoice.kt` | 284 |
| `chat` (new) | The conversation with the coach and its daily note | `CoachChatService.kt`, `ChatTools.kt`, `HubTools.kt`, `FunctionScope.kt`, `CoachReads.kt`, `TodayChangePrompts.kt`, `DailyNoteService.kt` | 2622 |
| `profile` (new) | The coach profile: its record, its fields, its service | `CoachProfile.kt`, `ProfileFields.kt`, `CoachProfileService.kt` | 280 |
| `planner` (stays) | Making and changing week plans, proposals, guardrails, and the coach context the model reads | `AdjustService.kt`, `AdjustTriggers.kt`, `CoachContext.kt`, `DoneMatcher.kt`, `FallbackPlanner.kt`, `FeelAsk.kt`, `Guardrails.kt`, `HomePlannerSignals.kt`, `MoveService.kt`, `OccurrenceService.kt`, `OneVoice.kt`, `PlanFixer.kt`, `PlanParser.kt`, `PlanSessions.kt`, `PlanTracker.kt`, `PlannerContexts.kt`, `PlannerPrompts.kt`, `PlannerSignals.kt`, `ProposalService.kt`, `ProposalValidator.kt`, `SundayDraftJob.kt`, `WeekPlannerService.kt`, `WeekViewService.kt` | 2573 |
| `food` | The fixed meals are food: items checked by `NutritionValidator` (rule 2a) | `FixedMeals.kt`, `FoodDuplicates.kt` | 135 |

Also: `PlanParser.clean` (control characters out, ends trimmed) goes to `core/model`: `food`, `builder`, `profile` and
`planner` use it (rule 2b). `Guardrails.MIN_MINUTES` and `MAX_MINUTES` go to `plan`: they are limits of a planned workout,
and `CoachProfile` and `builder` use them (rule 2a). The mapping between `Intensity` and `CallLevel` leaves `Intensity` and
goes to `planner`, its only users (`Guardrails`, `OneVoice`, `AdjustTriggers`): with it, `plan` uses nothing but `model`.
The language model (`core/coach/port`, `LanguageModel.kt`) goes to `core/shared` (rule 2b: `planner`, `chat`, `food` and
`builder` use it; question 2). `OpenSpot` leaves `PlannerSignals.kt` for `bodycoach` in step 8.

Not a package of its own:
- **The meals.** The fixed meals are food (above). The planned meals (`PlanMeal`, `MealSlot`, `MealieSync`, the Mealie
  recipes) are words of the plan.
- **The coach context** (`CoachContext`, `PlannerContexts`, `PlannerPrompts`, `PlannerSignals`, `HomePlannerSignals`,
  `FeelAsk`, about 820 lines). `planner` and `chat` both use it and it uses almost every feature, so a package of its own
  takes no line out of the cycle. It can move later without a decision.

`plan` holds words and `planner` the services that use them. That looks like a split by layer, and 0045 §1 keeps a model with
the service that takes it in. Here rule 3 decides: `workout` and `food` need these words and may not use `planner`.

### 2. The ports go with them
| Port type (now in `core/port`) | To | Step |
|---|---|---|
| `MealSlot` (an enum, not a port) | `plan` | 1 |
| `ChatRole`, `ChatKind`, `CoachMessage`, `CoachReplyDraft`, `ChatTurnStore`, `CoachMessageRepository` (`CoachMessages.kt`); `NoteStatus`, `DailyNote`, `DailyNoteRepository` (`DailyNotes.kt`) | `chat/port` | 2 |
| `WeekPlanRepository`, `StoredWorkout`, `AcceptResult` (`PlannerPorts.kt`); `OverrideKind`, `OverrideSession`, `PlanOverride`, `PlanOverrideRepository` (`PlanOverrides.kt`); `BusyInterval`, `CalendarBusyQueries`, `MealPlanWriter`, `MealieWriteException`, `CoachStatus`, `CoachStatusQueries` (`Integrations.kt`) | `planner/port` | 5 |
| `MealieRecipe`, `MealieRecipeQueries` (`Integrations.kt`): `food` reads them too | `plan/port` | 5 |
| `CoachProfileRepository` (`PlannerPorts.kt`) | `profile/port` | 7 |

Rule 1 (a port that writes is used by its own feature only) is a test for `<feature>/port`. What it asks:
- step 5: `chat` (`ChatTools`, `HubTools`, `CoachChatService`) and `coach` (`CoachActionService`) only read the week plan
  (`workout` no longer uses it after step 4). They get a new `WeekPlanQueries` with the read methods of `WeekPlanRepository`; the adapter implements both. Needs code.
- step 7: `builder` (`WorkoutService`) and `coach` (`CoachActionService`) call `save` and `patch` of
  `CoachProfileRepository`: they go through `CoachProfileService`. `chat`, `notify` and `planner` only `find`: a new
  `CoachProfileQueries`. Needs code.

### 3. The steps
Each step is its own change that builds, with `core-package-cycles.txt` and `core-port-types.txt` shortened in the same
commit. Files are the main and test files that change (counted with grep; tests in package `planner` follow their subject).

| # | Step | Kind | Files | Tree as it is | Ports moved | `core-cycles.py` |
|---|---|---|---|---|---|---|
| | Today | | | 17 / 83 | 15 / 54 | 17 / 83 |
| 1 | `plan` | moves; code: the `Intensity`-`CallLevel` mapping to `planner` | 125 | 17 / 82 | 15 / 53 | 17 / 82 |
| 2 | `chat` with its ports | moves only | 45 | 17 / 81 | 14 / 46 | 17 / 82 |
| 3 | language model to `core/shared` | moves only (rule 2b) | 73 | 17 / 79 | 14 / 44 | 17 / 81 |
| 4 | `workout` stops using `planner` | needs code (2c) | 5 | 17 / 78 | 11 / 29 | - |
| 5 | the ports of §2 for `planner` and `plan` | moves; code: `WeekPlanQueries` | 56 | 17 / 78 | 11 / 29 | - |
| 6 | `food` stops using `planner` | needs code (2a, 2b, 2c) | 35 | 17 / 76 | 10 / 18 | - |
| 7 | `profile` | moves; code: `CoachProfileQueries`, writes through the service, the minute limits | 85 | 18 / 80 | 8 / 11 | - |
| 8 | `builder` stops using `planner` | needs code (2a, 2c) | 15 | 18 / 79 | 8 / 10 | - |

(packages / dependencies in the cycle)

What goes per step, and why it is not only a move:
1. Takes `notify -> planner` out (`notify` used only `PlannedKind` and `Words`). `plan` is in no cycle.
2. Takes `planner -> status` out. `chat` uses everything, as `coach` does; nothing in `core` uses it.
3. Takes `food -> coach` and `planner -> coach` out: both used `coach` only for the language model. `core/shared` exists in
   0045 §1 for technical ports without a feature; this changes the line there that keeps the model in `coach`.
4. `ManualWorkoutService` marks a plan item done and puts it back (`WeekPlannerService`, `OccurrenceService`,
   `PlanSessions.occurrenceIdOf`, `WeekPlanRepository`). Those few lines move to `planner`; `workout` gets a small interface
   of its own for "mark done" and "put back", and `config` wires it. Same transaction, same result. Takes `workout -> planner`
   out.
5. No line out on its own; it empties `core/port` of the planner and makes rule 1 hold for these ports.
6. `FixedMeals.kt` and `FoodDuplicates.kt` to `food`, `PlanParser.clean` to `core/model`. `FoodService`, `FoodCopy`,
   `FoodEstimateService` and `TargetService` read the profile (fixed meals, carb guide, coach on) and `TargetService` the
   sessions of the week (`WeekSessions`): each gets a small `fun interface` of its own that `config` fills, as `WeightService`
   gets the goal (0045 §2 rule 2c). `onboarding`'s `FunctionsService` reads "coach on" the same way. Takes `food -> planner`
   and `onboarding -> planner` out (the latter is the one the test sees and `core-cycles.py` does not).
7. On the tree as it is this step adds 5 lines and a package (`builder`, `coach`, `notify` and `planner -> profile`, and
   `profile -> food`) and takes 1 out (`port -> planner`): `profile` sits above `food` (a fixed meal holds food items) and `core/port` ties it back.
   With the ports moved it is the step with the gain (10 / 18 to 8 / 11). So it goes after 0045 step 1 (question 3).
8. `OpenSpot` (an open body spot with its `SuggestionMode`) to `bodycoach` (2a); `WorkoutService` gets its own
   `fun interface` for the open spots instead of `PlannerSignalSource` (2c). Takes `builder -> planner` out.

No step needs BL-220 (own records per user instead of shared models). It stays separate.

### 4. What stays in the cycle at the end
After all steps, and with the ports moved: 8 packages and 10 dependencies, in three knots that do not touch each other:
- `builder -> coach -> builder`, and `planner` with them: `coach -> planner` (`CoachActionService` uses `OccurrenceService`,
  `WeekPlannerService`, `WeekPlanRepository`), `planner -> builder` (`Focus`, `FocusStatus`, `Workout`, `WorkoutService`),
  `builder -> coach` (`ActionCards`, the payloads in `BuilderTools`).
- `energy -> onboarding -> energy`.
- `call -> fitness -> status -> call`.

That is 8, not the 4 that 0045 estimated. Calculated further: when `builder` stops using `coach` (`BuilderTools.kt` to
`coach`, `ActionCards.number` out of `WorkoutDose`), 5 remain and `planner` is out. That is not `planner`'s split and gets a
backlog row of its own (question 4). Without step 3 the end is 11 packages and 23 dependencies: `food` and `planner` stay tied
to `coach` through the language model.

On the tree as it is, steps 1 to 6 take 7 lines out (83 to 76) and no package: `planner` stays in the cycle through
`core/port`.

### 5. Who may use whom
| Package | Uses (in `core`) | Used by | Rule 3 |
|---|---|---|---|
| `plan` | `model` | everyone, measuring features too | words only, uses no feature |
| `profile` | `plan`, `food`, `weight`, `json`, `model` | `builder`, `coach`, `chat`, `notify`, `planner` | brings together: used by no measuring feature after step 6 |
| `chat` | almost every feature, `planner`, `profile`, `plan` | nothing in `core` (`app` only) | brings together: joins the list of rule 3 |
| `planner` | every feature it reads, `plan`, `profile` | `chat`, `coach`; `calendar` (`BusyInterval`, outside the cycle) | stays on the list |
| `core/shared` | `model` | `chat`, `planner`, `food`, `builder` | technical, no feature |

Rule 3 checked on the end state: `workout` uses `plan` and no `planner` (step 4); `food` uses `plan` and neither `planner`,
`profile` nor `coach` (steps 3, 6). Three uses that break rule 3 already today are not `planner`'s and stay as they are:
`food -> status` (`Fits`, `Intensity`), `strength -> status` (`HealingRules`, `Spot`), `energy -> insights`
(`EffectSeries`, `InsightsQueries` and others). They get a backlog row.

### 6. Not part of it
- No behaviour, REST contract, SQL or migration change. Code steps move lines and wire them; a test that changes, changes
  only for an import, a constructor that `config` fills, or a fake.
- `app` keeps its layout (0045 §4): only imports and the wiring in `config` change.
- The coach context stays in `planner` (§1). BL-220 stays separate.

## Alternatives
- **Leave `planner` as it is, only move ports.** Calculated with the ports moved: 15 packages and 54 dependencies stay,
  against 8 and 10.
- **Split by layer** (all models, all services, all ports of `planner` in their own folders). Against 0045 §1, and it breaks
  no line: the services that `workout` and `food` call would still use every feature.
- **One big change.** The steps together change about 400 files; at once that breaks every open branch and no one can
  review it.
- **The chat inside `coach`** (rule 2a would allow it). Calculated on the tree as it is: after step 2, 17 / 84 against
  17 / 81 (it adds `coach -> onboarding`, `coach -> status`, `coach -> workout`); after step 6, 17 / 79 against 17 / 76. The
  end with the ports moved is the same (8 / 10). A separate `chat` also keeps `coach` small: the action cards and what a tap
  does.
- **A package for the coach context.** No line fewer (§1); a later move if `planner` is still too big to read.

## Consequences
- After step 7 `planner` has 23 files and about 2570 lines, half of today, and only the chat, the coach's actions and
  `calendar` (`BusyInterval`) use it.
- `chat` is the largest new package (7 files, 2622 lines); `ChatTools.kt` alone is 975.
- Step 3 changes 0045 §1 (the language model in `coach`) and the exception in `CoreArchitectureTest` that names
  `coach.port`.
- `tools/core-cycles.py` misses what a moved file imports itself. It stays as it is (the lead, 2026-12-23): the test sees the
  classes and decides, and the steps of §3 are calculated already.
- `git log --follow` for the history of a moved file, as with the pilot.

## Risks
- Open work: on 2026-12-18 no branch is ahead of `origin/main` but four dependabot branches, and every worktree is clean.
  Other sessions work in `food`, `body` and `checkin`. Steps 1, 3, 5 and 6 change files in `food` (imports in 1, 3 and 5,
  code in 6): they go when no session works there. No step changes `body` or `checkin` beyond imports.
- Step 1 changes about 125 files, most of them only an import: it goes in when no other branch has open backend work, as
  the pilot did.
- Steps 4, 6, 7 and 8 change code. Each is small and has its own review; a step whose full build is not green with only
  imports, wiring and fakes changed in tests is reverted.
- The numbers come from the sources. The test reads the compiled classes and decides: a type used without its name (as
  `onboarding` reads `CoachProfile` today) can add a line the calculation does not see.

## Questions for the owner
1. Shall `planner` be split into `plan`, `chat`, `profile` and `planner` as in §1, in the steps of §3? Otherwise `planner`
   stays one package and BL-216 goes on with the ports only. Advice: Ja.
2. Shall the language model move from `coach` to `core/shared` (step 3, a change of ADR 0045 §1)? Otherwise `food` and
   `planner` stay tied to `coach`, and the end is 11 packages instead of 8. Advice: Ja.
3. Shall step 7 (`profile`) wait until `core/port` is empty (0045 step 1)? Otherwise it goes now and the cycle list gets 5
   lines and a package that leave again later. Advice: Ja.
4. Shall the knot of `builder` and `coach`, which keeps `planner` in the cycle at the end, get its own backlog row now (with
   the three old rule 3 breaks of §5)? Otherwise it waits until the steps here are done. Advice: Ja.

Answers (owner, 2026-12-20): 1 Ja, 2 Ja, 3 Ja, 4 Ja (BL-317).
