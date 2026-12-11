# Module Boundaries

Hexagonal. Allowed dependencies: `app -> core`, `app -> garmin-client`, `garmin-stub -> garmin-client` (models + FIT
SDK; tests also its `testFixtures`, the shared `ContractSpec` validator). Nothing else; nothing depends on `garmin-stub`.

| Module | May contain | Must not contain |
|---|---|---|
| `core` | domain model, ports (`core/port`), sync logic | Spring, JDBC, HTTP, Jackson, Garmin DTOs |
| `garmin-client` | HTTP, auth, generated DTOs (from the spec), FIT decoding | Spring, domain types, handwritten DTOs |
| `garmin-stub` | synthetic Garmin HTTP server (ADR 0006) | Spring, domain types, anything derived from real data |
| `app` | adapters: `garmin/`, `persistence/`, `web/`, `scheduling/`, `config/` | business rules |

- Garmin DTO -> domain mapping happens only in `app/garmin/GarminClientDataSource`.
- Web responses are web-package DTOs; never serialize core types directly (API contract != domain model).
- Reads for the API: `OverviewQueries`. Writes: repository ports. Don't mix.
- Needing to break a boundary is a design question: stop and write it down (ADR) instead.
