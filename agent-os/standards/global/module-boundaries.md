# Module Boundaries

Hexagonal. Allowed dependencies: `app -> core`, `app -> garmin-client`, `garmin-stub -> garmin-client` (models + FIT
SDK; tests also its `testFixtures`, the shared `ContractSpec` validator). Nothing else; nothing depends on `garmin-stub`.

| Module | May contain | Must not contain |
|---|---|---|
| `core` | one package per feature with its ports (below), sync logic | Spring, JDBC, HTTP, Jackson, Garmin DTOs |
| `garmin-client` | HTTP, auth, generated DTOs (from the spec), FIT decoding | Spring, domain types, handwritten DTOs |
| `garmin-stub` | synthetic Garmin HTTP server (ADR 0006) | Spring, domain types, anything derived from real data |
| `app` | adapters: `garmin/`, `persistence/`, `web/`, `scheduling/`, `config/` | business rules |

- Garmin DTO -> domain mapping happens only in `app/garmin/GarminClientDataSource`.
- Web responses are web-package DTOs; never serialize core types directly (API contract != domain model).
- Reads for the API: `OverviewQueries`. Writes: repository ports. Don't mix.
- Needing to break a boundary is a design question: stop and write it down (ADR) instead.

## Inside `core` (ADR 0045; `weight` is the example)

- `core/<feature>/`: services, rules and models, what others may use. `core/<feature>/port/`: what it needs from outside
  (repositories, `*Queries`) with the records they return. No `domain/` or `application/` folders.
- A new port goes to its feature, never to `core/port`: that package is being emptied, one feature at a time.
- Another feature's services, models and `*Queries` may be used, its port that writes never, and no cycles. Two features
  need each other? Move the word to the one it belongs to; else to `core/garmin` (the person's Garmin) or `core/model`,
  when three or more features use it; else a small `fun interface` that `config` fills.

## Enforced by tests (2026-12-16)

`CoreArchitectureTest` (`core`) and `AppArchitectureTest` (`app`) read the compiled classes (ArchUnit). Beside the table above:
- no new dependency between packages that closes a cycle;
- nothing new in `core/port`, and a feature's port that writes is used by that feature only (not yet seen for what is still
  in `core/port`; `core/coach/port`, the language model, is shared on purpose);
- the time comes from the injected `Clock`;
- SQL only in `app/persistence`; a `Jdbc*` class is wired in `config` and used through an interface;
- a controller calls a service or a `*Queries` port, not a port that writes, and answers with web DTOs;
- a transaction opens in `persistence` or in a small class named `<Something>Transactions`, and such a class makes no HTTP
  call, also not through another class of `app`;
- only `OutboundHttp`, `GarminClientDataSource` and `GarminConnectionService` call a system outside, and each refuses while a
  transaction is open (`OutsideCalls`, at run time: also behind a port of `core`). A stand-in for such a system does the same.
  Slow work that a write starts goes through `AfterCommitWork`, so it finds what was written.

`config` is exempt from the SQL, `Jdbc*` and transaction rules: it wires them. For the review, because the tests do not see
it: a core type in a field of a web DTO, and a service of `core` that calls a system outside within its transaction (refused
only when that line runs, so such a path has a test that runs it).

What already broke a rule is listed as known: `architecture/*.txt` (test resources) and the `known` sets in
`AppArchitectureTest`. These lists only get shorter: a solved line must go, and a new one needs the lead's ruling in an ADR. The test (`Ratchet`)
fails on a line too many as on one too few, so a green run proves the whole list exact; its revert check is one removed line
put back (SOLVED).
