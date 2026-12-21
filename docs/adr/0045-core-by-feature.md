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

`core/port` stays until it is empty. Nothing new goes into it (a test holds the list).

### 2. Who may use whom
For new code at once. The tests hold rule 2 (with today's cycles listed as known) and rule 1 for the ports that moved to
their feature. Rule 1 for what is still in `core/port`, and rule 3, are for the review until those moves are done.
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

## Alternatives
- **Leave it.** The tests stop it from getting worse, but the 23 stay one lump.
- **Everything at once.** Every open branch breaks and no one can review it.
- **Start with `planner`.** The largest gain, but also the largest risk, with a layout nobody has tried yet.
- **Spring Modulith.** It checks module boundaries with ArchUnit, from the packages of a Spring Boot application. Our
  features are in `core`, without Spring, and our own ArchUnit tests check the same thing there.

## Consequences
- A feature can be read in one folder, ports included.
- During the move there are two places for ports. The rule "nothing new in `core/port`" keeps that temporary.
- `git log --follow` is needed for the history of a moved file.
- `module-boundaries.md`, `CLAUDE.md` ("ports (`port/`)") and the agent files follow with the pilot's commits.
