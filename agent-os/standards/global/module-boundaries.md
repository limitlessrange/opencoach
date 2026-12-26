# Module Boundaries

Hexagonal. Allowed dependencies: `app -> core`, `app -> garmin-client`, `garmin-stub -> garmin-client` (models + FIT
SDK; tests also its `testFixtures`, the shared `ContractSpec` validator). Nothing else; nothing depends on `garmin-stub`.
`push-relay` depends on no module, and none on it.

| Module | May contain | Must not contain |
|---|---|---|
| `core` | one package per feature with its ports (below), sync logic | Spring, JDBC, HTTP, Jackson, Garmin DTOs |
| `garmin-client` | HTTP, auth, generated DTOs (from the spec), FIT decoding | Spring, domain types, handwritten DTOs |
| `garmin-stub` | synthetic Garmin HTTP server (ADR 0006) | Spring, domain types, anything derived from real data |
| `push-relay` | the service between OpenCoach servers and Apple's push (ADR 0050 §3), JDK only | any library but Kotlin's own, a database, anything readable of a notification |
| `app` | adapters: `garmin/`, `persistence/`, `web/`, `scheduling/`, `config/` and others (below) | business rules |

- Garmin DTO -> domain mapping happens only in `app/garmin/GarminClientDataSource`.
- Web responses are web-package DTOs; never serialize core types directly (API contract != domain model).
- Reads for the API: `OverviewQueries`. Writes: repository ports. Don't mix.
- Needing to break a boundary is a design question: stop and write it down (ADR) instead.

## Inside `core` (ADR 0045; `weight` is the example)

- `core/<feature>/`: services, rules and models, what others may use. `core/<feature>/port/`: what it needs from outside
  (repositories, `*Queries`) with the records they return. No `domain/` or `application/` folders.
- Technical ports without a feature are in `core/shared`: transactions, background work, the language model.
- Another feature's services, models and `*Queries` may be used, its port that writes never, and no cycles. Two features
  need each other? Move the word to the one it belongs to; else to `core/garmin` (the person's Garmin) or `core/model`,
  when three or more features use it; else a small `fun interface` that `config` fills.

## Inside `app` (ADR 0045 §8)

By layer, not by feature. What several layers use has a package of its own: `scope` (as which user the work runs) and
`settings` (the `@ConfigurationProperties` classes). `config` wires and nothing uses it. A package that needs a table gets an
interface next to its user; the `Jdbc*` class in `persistence` implements it.

## Enforced by tests (2026-12-23)

`CoreArchitectureTest` (`core`) and `AppArchitectureTest` (`app`) read the compiled classes (ArchUnit). Beside the table above:
- no two packages of `core`, and none of `app`, need each other, also not through others;
- a feature's port that writes is used by that feature only;
- a feature that measures (`weight`, `workout`, `food`, `body`, `strength`, `energy`, `effect`, `recovery`) uses none that brings
  others together (`planner`, `profile`, `coach`, `chat`, `home`, `notify`, `status`, `insights`);
- the time comes from the injected `Clock`;
- SQL only in `app/persistence`, and in `scope` the one statement that names the user; a `Jdbc*` class is wired in `config` and
  used through an interface;
- a controller calls a service or a `*Queries` port, not a port that writes, the interface of a repository in `app` or the
  language model, and answers with web DTOs;
- a transaction opens in `persistence` or in a small class named `<Something>Transactions`, and such a class makes no HTTP
  call, also not through another class of `app`;
- only `OutboundHttp`, `GarminClientDataSource` and `GarminConnectionService` call a system outside, and each refuses while a
  transaction is open (`OutsideCalls`, at run time: also behind a port of `core`). A stand-in for such a system does the same.
  Slow work that a write starts goes through `AfterCommitWork`, so it finds what was written.

`config` is exempt from the SQL, `Jdbc*` and transaction rules: it wires them. For the review, because the tests do not see
it: a core type in a field of a web DTO, a cycle made by a `const val` alone (the compiler copies its value), and a service of `core` that calls a system outside within its transaction (refused
only when that line runs, so such a path has a test that runs it).

There is no list of known breaks any more: every rule holds for all the code. An exception needs the lead's ruling in an ADR.
