# Garmin Fixtures

- One JSON per endpoint in `garmin-client/src/test/resources/fixtures/`, synthesized values (never real ones).
- Every fixture must pass `FixtureContractTest`: schema/type validation against the effective spec (upstream + `garmin/spec-deviations.md`) plus a strict
  unknown-field walk (catches misspelled names, which the spec's open schemas would allow).
- The app's end-to-end test uses copies in `app/src/test/resources/garmin/`; keep them in sync.
- FIT files are generated in tests with the FIT SDK `FileEncoder` (`GarminStubs.fitFile()`), never binary blobs.
- JWTs in tests are unsigned `header.payload.sig` with an `exp` claim.
- Rule-outcome fixtures (`docs/adr/00NN-fixtures`) come from `StatusScenariosTest` (`GARMINCOACH_WRITE_FIXTURES=1`, run
  alone, output to a file). Its stub clock never goes back, so a new scenario day comes after T1–T8 under `@Order`.
  Day-relative stub data makes verdicts weekday-dependent: pin the day (ADR 0020 W12; retro 020: 15 min lost to a hang).
