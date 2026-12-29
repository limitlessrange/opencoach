# Adding a Garmin Endpoint or Stream

DTOs are generated from Garmin's spec (ADR 0003). Never hand-write or edit a DTO.

1. Look up path, params, range limit and schema in `garmin-client/build/garmin/personal-api-schemas.txt` (made by
   `./gradlew :garmin-client:flattenGarminSpec`; full types in `garmin-client/build/openapi/`). The spec is fetched
   from Garmin's docs site at build and checked against the pin `src/main/openapi/garmin-personal-api.sha256`
   (ADR 0039 P1); Garmin published a new one = the build fails: diff it, then update the pin.
2. `./gradlew :garmin-client:compileKotlin` generates the models; add a client method returning `Fetched<Model>`.
3. Fixture `garmin-client/src/test/resources/fixtures/<name>.json` (synthesized values) + entry in
   `FixtureContractTest` (must pass the effective spec) + client test. Copy it to `app/src/test/resources/garmin/`.
4. `core`: domain record (with `raw: RawJson`), `GarminDataSource` method, repository method, `SyncStream` entry with
   `kind` and `maxChunkDays` (documented limit, else conservative <= 31).
5. `app`: mapping in `GarminClientDataSource`, Flyway table (parsed + `raw` + `synced_at`, natural PK), upsert.
6. Tests at each level; extend `SyncEndToEndTest` stubs (`GarminStubs.FIXTURE_ENDPOINTS`).

Real data contradicts the spec? Only when OBSERVED: add the case to `spec-deviations.md` and the patch file, with a
fixture that fails the upstream spec and passes the effective one. Never preemptively. Never call the real API.
PER_DAY endpoints (1 request per day) use the short `perDayBackfillDays` window, unless the stream sets a larger
`minBackfillDays` (e.g. FOOD_LOG, 120 days, ADR 0022).
