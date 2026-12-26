# ADR 0045: The core by feature, ports with their feature (pilot: weight)

Status: accepted (owner, 2026-12-16), the pilot of §5 first; §6 is decided after it

## Context
The owner (2026-12-16): we built very fast and miss guardrails and good choices in the backend, above all in architecture
and speed; is a (Spring) hexagonal architecture a good idea?

The hexagon is there at module level: `app -> core`, `app -> garmin-client`, and no Spring, SQL or HTTP in `core`. Tests
guard it since 2026-12-16. What is missing is the inside of `core`. Measured that day:

- 28 packages, 23 of them in ONE cycle (`core-package-cycles.txt`, 124 dependencies). In practice nothing in those 23 can be
  understood, tested or changed apart from the rest.
- `core/port` is one package for every feature: 30 files, 1869 lines. A port names the types of its feature, and the
  feature uses the port, so each feature with a port is in a cycle with `port`, and through `port` with the others.
- `planner` is the hub: 39 files, 5864 lines. Other features use it for words that are not about planning, such as
  `WeightDirection` (lose, hold, gain).

## Decision

### 1. One package per feature, its ports inside it
```
core/<feature>/         what the feature does and what others may use: services, rules, models
core/<feature>/port/    what it needs from outside: its repositories and *Queries, with the records they return
core/garmin/            the person's Garmin as every feature sees it: GarminMode, GarminModes, GarminConnectedException
core/model/             ids and values without a feature (UserId, DateRange, RawJson)
core/shared/            technical ports without a feature: TransactionRunner, NestedTransaction, BackgroundWork
```
No `domain/`, `application/` or `usecase/` folders below a feature: most features have 1 to 12 files, and such folders say
what kind of file it is, not what it is about. A feature that grows too big is split by subject (`planner`, `food`).

A model that the feature's service also takes in or gives out stays in the feature itself, also when a port stores it
(`ManualWeighIn`).

`core/coach/port` was there already: the language model (ADR 0021), which `planner` and `food` use too. It stores nothing,
so §2 rule 1 does not hold for it. *ADR 0047 (accepted 2026-12-20) moves it to `core/shared` in its step 3, so that `food`
and `planner` no longer use `coach`; the exception in `CoreArchitectureTest` that names `coach.port` changes with it.*

`core/port` is empty since 2026-12-23, and a test keeps it so.

### 2. Who may use whom
Since 2026-12-23 the tests hold all three rules, for all the code (§7, "The end of `core`").
1. A feature may use another feature's services, models and read ports (`*Queries`). It never uses another feature's port
   that writes: that goes through the owner's service.
2. No cycles. When A uses B and B needs something of A, in this order:
   a. the word belongs to B: move it there (`WeightDirection` is about weight);
   b. it belongs to neither: `core/garmin`, `core/model` or `core/shared`, only when three or more features use it;
   c. else B gets a small `fun interface` for what it needs, and `config` wires A into it. `WeightService` does this
      already: it receives the goal and the direction from the profile as functions.
3. Features that bring others together (`planner`, `coach`, `home`, `notify`, `status`, `insights`) are used by no
   measuring feature (`weight`, `workout`, `food`, `body`, `strength`, `energy`).

### 3. Spring stays out of `core`
Services keep their plain constructors and `config` wires them. The gain is in the boundaries, not in annotations, and
`core` tests run without a container. Splitting features into Gradle modules is not part of this: it costs build time and
only works once the cycles are gone.

### 4. `app` stays by layer, for now
`web/`, `persistence/` and `config/` keep their flat layout. Rules such as "SQL only in `persistence`" lean on it, and the
harm is in `core`. Decided again after the pilot (§6).

### 5. The pilot: `weight`
Small (7 files, 540 lines), with everything a feature can have: a service, rules, a read port, a writing port, REST, and
other features that use it.

| What | From | To |
|---|---|---|
| `WeightQueries`, `WeightReading`, `WeightSource` | `core/port` | `core/weight/port` |
| `ManualWeights` | `core/port` (`ManualPorts.kt`) | `core/weight/port` |
| `WeightDirection` | `core/planner` | `core/weight` |
| `GarminModes` | `core/port` | `core/garmin` |
| `GarminMode`, `GarminConnectedException` | `core/onboarding` | `core/garmin` |

`WeighInRefresher` stays where it is: it is a need of `notify`, not of `weight`.

Calculated from the imports before anything moves. For today it gives the same 23 packages as the test and one dependency
more (125; the test, which reads the compiled classes, has 124), so the last row is an estimate:

| | Today | After the pilot |
|---|---|---|
| `weight` uses | `model`, `onboarding`, `planner`, `port` | `garmin`, `model` |
| `weight` in the cycle | yes | no |
| Packages in the cycle | 23 | 22 |
| Dependencies inside it | 125 | 115 |

Measured after the moves (2026-12-16, `CoreArchitectureTest`): `weight` is in no cycle, ten dependencies are gone and none
came: 124 became 114.

- Only moves and imports (some types come out of a file they share with other features): no behaviour, REST contract, SQL or migration changes. About 51 main files and 50 test files get
  another import, about half of them only for `core/garmin`.
- Two commits that each build: first `core/garmin`, then `weight`.
- The tests follow in the same commits: `core-package-cycles.txt` gets shorter; "a controller calls no port that writes"
  also knows `core/<feature>/port`; a new rule "another feature's port that writes is not used".
- It touches many imports, so it goes in when no other branch has open backend work.

**The pilot worked when:** `weight` is out of the cycle, the full build is green with no test changed but for imports,
`GET /api/weight` still runs 8 statements, and the owner finds the result easier to read than what was there. If not, the
two commits are reverted.

### 6. After the pilot
Calculated the same way: moving every port to its feature brings the cycle from 23 to about 20 packages, and splitting
`planner` after that to about 4. So the ports prepare, and `planner` gives the gain. Order, each step its own change:
1. the ports of one feature at a time, together with other work on that feature;
2. `planner` by subject (the profile, the meals, the coach context), with its own ADR;
3. `app`: by layer or by feature.

Step 1 so far, measured by `CoreArchitectureTest`: after `weight`, `feedback`, `journal` and `insights` (2026-12-17) 19
packages and 91 dependencies are left. With `insights` also `dashboard` left the cycle: `EffectMetric` and the rule which
morning follows an activity (`Mornings`, ADR 0007 §1) are words of `dashboard` (§2 rule 2a), and the others use them there.
On 2026-12-18 `journal` left too (18 packages, 85 dependencies): the catalogue of body parts (`BodyPart`, `BodyView`,
`BodySide`, ADR 0009 §1) went to `core/model` (§2 rule 2b), as eight features use it and the journal needed nothing else of
`body`.
The same day `route` left (17 packages, 83 dependencies). It needed only `HeartRateZoneRow` of `workout`, which went to
`core/model` next to `HeartRateZones`, the zone configuration that `sync` stores and of which the row is the stored form.
Only `workout` and `route` use the row itself, so this stretches rule 2b over the family of zone types; rule 2a would have
put a word about heart rate in `route`. The two ports of the route backfill (`RouteBackfillRepository`, `RouteDecoder`)
went to `core/sync/port`: `RouteBackfill` in `sync` is their only user in `core`.

### 7. The rest of step 1 (rulings, 2026-12-23, #100)
Every type that is left in `core/port`, with the package it goes to. Calculated with `tools/core-cycles.py`: P1 to P5 bring
17 packages and 83 dependencies to 15 and about 60, and no line is new. The tool sees only the importers of a type that moves; the test decides.
Result (2026-12-23, `CoreArchitectureTest`): P1 to P5 are done, 14 packages and 49 dependencies are left, and no line was new.

| Part | Types | To |
|---|---|---|
| P1 | `TransactionRunner`, `NestedTransaction`, `BackgroundWork` | `core/shared` |
| P2 | `BodyLogRepository` | `body/port` |
| P2 | `CheckinRepository` | `checkin/port` |
| P2 | `ExerciseLibrarySource`, `ExerciseDone`, `ExerciseDoneRepository` | `bodycoach/port` |
| P3 | all of `EnergyPorts.kt` and `EnergyQueries.kt` | `energy/port` |
| P3 | all of `OnboardingPorts.kt` | `onboarding/port` |
| P3 | all of `Notifications.kt` but `WeighInRefresh` and `WeighInRefresher` | `notify/port` |
| P4 | all of `FoodPorts.kt` and `TargetPorts.kt`, `BodyProfiles` | `food/port` |
| P4 | `ManualWorkouts`, `WorkoutQueries` | `workout/port` |
| P4 | `StrengthQueries`, `StrengthSettingsRepository`, `StrengthPinRepository`, `StrengthAdviceStateRepository` | `strength/port` |
| P4 | all of `StatusQueries.kt` | `status/port` |
| P4 | `OverviewQueries`, `DailyOverview`, `ActivityOverview` (only `web` uses them: the lists of days and activities) | `history/port` |
| P5 | all of `GarminDataSource.kt` and `Repositories.kt`, `SleepDays`, `StrengthBackfillRepository`, `StrengthDecoder` | `sync/port` |
| P5 | `WorkoutRepository`, `FocusRepository` | `builder/port` |
| P5 | `CoachActionRepository` | `coach/port` |
| with ADR 0047 | the ports of its §2, in its steps | |
| after ADR 0047 step 6 | `FirstSync` (as `FirstSyncQueries`: it only reads) to `sync/port`, `WeighInRefresh` to `sync`, `WeighInRefresher` | `notify/port` |

- **R1. A port that writes and that others read is split.** §2 rule 1 now counts for it. The reading methods go to a
  `*Queries` interface in the same package and the writing port extends it, so the adapter, the wiring and the SQL stay as they
  are and only the type in a constructor changes. Read from the code of 2026-12-23 (the others only read): `BodyLogQueries` (`all`,
  `find`, `activitiesByLocalDate`, `activity`), `CheckinQueries` (`find`, `range`), `EnergySettingsQueries` (`find`),
  `ActivityFeelQueries` (`find`, `feels`), `ManualWorkoutQueries` (`find`, `list`), `FocusQueries` (`list`, `find`, `byAction`),
  `CoachActionQueries` (`forMessages`). The feature itself, `app/persistence` and `app/config` may keep the writing port.
- **R2. Why three types wait.** `planner` uses `FirstSync` (the daily note), `notify` and `sync` both use `WeighInRefresh`. Moved
  now, `planner -> sync` or `notify -> sync` would be a new line in the cycle. After ADR 0047 the daily note is in `chat`, which nothing uses, and
  `sync` no longer reaches `notify`.
- **R3. A file moves with `git mv` when all its types go to one package**, else its types come out into a file named after them.
  Names, comments and signatures stay, but for R1 and `FirstSyncQueries`. The tests move only when their package is the feature's.
- **R4. Features go on sharing their models (#105).** Decided for every feature at once, so that no step has to ask it again: another
  feature may read a feature's models and `*Queries` as they are (§2 rule 1), and a controller may call a `*Queries` port. A
  record of its own only when it takes a line out of `core-package-cycles.txt` or keeps a sensitive field away from a reader that does not need
  it. Reason: one deployable and one team. A copy per reader gives about as many records and mappings again, and what it
  protects against (a change of model that breaks another feature) the compiler already shows in the same build. This goes
  against four Strata shards (`spi-ports-return-info-classes`, `cross-module-access-via-named-interfaces`,
  `hexagonal-layers-per-module`, `inbound-adapters-only-call-use-cases`), as §1 and §2 already did. Look again when a feature becomes a Gradle module.

- **R8. A script for the import lines** (owner, 2026-12-23: "Ja, doe het verplaatsen maar met het script"). For the moves of #100, #101 and
  #102 only: a small script changes the `package` and `import` lines of the Kotlin files in `backend/` and refuses a file of which any other line
  would change. All else stays with Edit and Write (`CLAUDE.md`): names written in full, comments, lists, code.

**The end of `core` (2026-12-23, #100, #101).** After the steps of ADR 0047 and the last knots `core/port` is empty and no package of
`core` is in a cycle. `core-package-cycles.txt`, `core-port-types.txt` and `tools/core-cycles.py` are gone: the test now allows no cycle at
all, and §2 rule 3 is a test too. What went differently from the table or was not in it:
- `WeighInRefresher` is in `notify/port`, as only `notify` asks for it; its answer `WeighInRefresh` is a word of `sync`.
- `builder` no longer uses `coach`: the chat tools for workouts (`BuilderTools`) live in `chat`.
- `energy` and `onboarding`: `energy` asks through two small interfaces of its own (`EnergyActive`, `EnergySwitchOff`; rule 2c).
- `call`, `fitness` and `status`: the recovery signs and their rules have a package of their own, `recovery`. The words of what
  someone can do today (`Availability`) are in `core/model`, and `fitness` reads through a port of its own, `FitnessQueries`, which `StatusQueries` extends.
- The measuring features no longer use one that brings others together: the statistics of an effect are in `effect`.

### 8. `app` stays by layer, without cycles (rulings, 2026-12-23, #102)
§4 and §6.3 asked for this decision after the pilot. `app` keeps its layers: twelve of its packages form one cycle (46
dependencies), but the imports show five small causes, not a wrong layout. Splitting by feature would move about 250 files and the rules that
lean on the layers (SQL, transactions, controllers) for the same result.

| Part | Cause | What changes |
|---|---|---|
| A1 | `coach`, `integrations`, `push` use five `Jdbc*` classes; a repository sits in `connection` | an interface next to its user, implemented by the class in `persistence`, as `auth.AuthRepository`; `JdbcGarminConnectionRepository` to `persistence`; `WorkoutController` takes `ActivityFeelQueries` (§7 R1). The three `known` sets become empty |
| A2 | every package that starts work for a user uses `persistence.UserScope` | `UserScope.kt` as it is (with `ScopedDataSource`, which it checks) to a new package `scope` |
| A3 | `coach`, `scheduling` and `web` use the settings classes in `config` | the `@ConfigurationProperties` classes to a new package `settings`; `SyncAvailabilityCheck` to `scheduling`. Then nothing uses `config` |
| A4 | `integrations` and `mealie` use each other; `scheduling` uses `coach.CoachWork` and `coach` implements `scheduling.CoachTriggerHook` | `mealie` (2 files) into `integrations`; `CoachScheduler` takes the `BackgroundWork` of `core/shared` |

- **R5.** The end is an empty `app-package-cycles.txt`. A line that is left after A4 is reported, not solved with a new idea.
- **R6.** The rule "SQL is in persistence only" also allows `scope`: it holds the one statement that puts the user on a connection. That is a
  move of code that was allowed before, not a new exception for others.
- **R7.** Property names, bean names that a `@Qualifier` uses, and log lines stay the same: a running server notices nothing.

Result (2026-12-23): A1 to A4 are done and no package of `app` is in a cycle. The list and the `known` sets are gone; the tests allow no
break. `ServerSettings` (the interface of the server's own settings) is in `settings`: `coach` and `push` both use it. The log lines are the
same, but the class name in front of them follows the package (`core.chat.CoachChatService`): only a log level set on the old name notices.

## Alternatives
- **Leave it.** The tests stop it from getting worse, but the 23 stay one lump.
- **Everything at once.** Every open branch breaks and no one can review it.
- **Start with `planner`.** The largest gain, but also the largest risk, with a layout nobody has tried yet.
- **Spring Modulith.** It checks module boundaries with ArchUnit, from the packages of a Spring Boot application. Our
  features are in `core`, without Spring, and our own ArchUnit tests check the same thing there.

## Consequences
- A feature can be read in one folder, ports included.
- During the move there were two places for ports; since 2026-12-23 `core/port` is empty, and a test keeps it so.
- `git log --follow` is needed for the history of a moved file.
- `module-boundaries.md`, `CLAUDE.md` ("ports (`port/`)") and the agent files follow with the pilot's commits.
