# REST API

- All endpoints under `/api`; each endpoint's contract (example payload + nullability) lives in the ADR that introduced
  it (ADR 0001 §6 covers Level 1 only). Update the ADR, the controller and `frontend/lib/api.ts` together.
- In that contract every derived field (status, strength, a verdict such as `recoveredBy`) names its exact inputs and
  sample rule, and every field read from a nullable column is `null` in an example or has its fallback stated
  (retro 008: I11, I12).
- JSON field names are camelCase; dates ISO-8601 (`2026-11-18`, `2026-11-18T07:30:00Z`).
- Errors are RFC 9457 `ProblemDetail` (`application/problem+json`); never stack traces or secrets.
- Validate query params (`limit` 1..366) and return 400 ProblemDetail on violation.
- Long work (sync) is asynchronous: `POST /api/sync` -> 202/409/503, poll `/api/sync/status`.
- Controllers are thin: map request -> port/service call -> response DTO.
- A new `/api` route gets a `Foreign` case in `CrossUserIsolationTest` (its coverage guard fails otherwise, ADR 0019);
  add that class to the targeted run (retro 024).
