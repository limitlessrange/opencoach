# Test Levels

| Module | Kind | Tools | Docker |
|---|---|---|---|
| `core` | unit, in-memory fakes (`core/src/test/.../Fakes.kt`) | JUnit 5, AssertJ | no |
| `garmin-client` | HTTP behaviour + fixture contract | WireMock, `FixtureContractTest` vs official spec | no |
| `app` persistence | SQL against real Postgres | `@PersistenceTest` (JdbcTest slice + `PostgresTestContainer`) | yes |
| `app` web | controller contract | `@WebMvcTest` | no |
| `app` end-to-end | full sync Garmin -> DB -> REST | `@SpringBootTest` + `PostgresTestContainer` + WireMock (`GarminStubs`) | yes |
| `core`, `app` architecture | package and layer rules (`global/module-boundaries.md`) | ArchUnit | no |
| `app` read endpoints | SQL statements per `GET`, fixed in `performance/read-endpoint-queries.txt`; a new `GET` needs a line; times in `build/reports/read-endpoints.md`. The stub data has one shape: a change that cuts reads also pins the count in `core` with a counting fake, once per input that sets the read's range (retro 058) | `ReadEndpointQueriesTest` (tag `scenario`), `StatementCounter` | yes |
| `frontend` | formatting + component states | Vitest, Testing Library, `fetch` mocked per URL, never by call order (retro 017: a new read broke WorkoutList/TodayView tests); a "ready" wait asks for what only the loaded state draws, never a heading alone (retro 053) | no |

- Prefer fakes over mocks in `core`; mocks only at framework seams.
- A check that measures (statements, times, sizes) is red when there is too little to measure: it asserts the state and the
  rows behind each number (retro 065: Energie's 9 statements were 18 with a connected person; food was timed on 130 days, not five years).
- Fixed `Clock`, injected sleepers: no `Thread.sleep`, no real time, no real network, no real key. Enforced for every
  backend test JVM by `backend/build.gradle.kts` (`jdk.net.hosts.file` = `gradle/test-hosts`, dead Garmin base URL, key
  env removed, key file under `build/`) and proved by `TestIsolationTest`; never override or bypass it. Set test
  properties with `@SpringBootTest(properties)`, `@DynamicPropertySource` or `--` args, never
  `SpringApplicationBuilder.properties()` (lowest precedence: application.yml won and sync likely made one real token
  call, retro 019).
- If Docker is unavailable, app tests cannot run: report that, never claim green.
- Postgres in tests: import `PostgresTestContainer` (Spring) or call `TestPostgres.newDatabase()` (plain tests, e.g.
  migrations). Never start your own `PostgreSQLContainer`: there is one container per test JVM and every context or
  call gets its own fresh database in it (a container per context made `:app:test` start ~30 containers).
- Test names state behaviour: `` `second run only fetches the incremental window` ``.

Test HTTP servers (WireMock and the like) bind **127.0.0.1 explicitly** via the module's `loopbackWireMock()` helper and
are addressed as `http://127.0.0.1:<port>` (never `localhost`, never `dynamicPort()`/`baseUrl()` directly). A wildcard
bind lets another process's 127.0.0.1 socket on the same port steal requests: retro 005's flaky 403/IOException.
One server per class, `resetAll()` + stubs per test.

## Safety invariants (a rule must bound untrusted output: model replies, user input; or must hold whatever the action order: where typed credentials go, one busy guard across buttons)
Ruled by the lead BEFORE the first brief, in the ADR, per invariant:
1. one predicate over the WHOLE resulting state ("the accepted week after the change: the changed item has no
   violation; no other item gains one"), not a list of per-case checks;
2. the ONE function that enforces it and every entry point that calls it (create, accept, retry, scheduled job); for
   a UI store, the table of `frontend/ui-states.md` "A component that saves"; the design-review brief carries the same
   table (retro 044);
3. a property test written WITH that function, not after review: seeded random states that include states already
   violating other rules; soundness (whatever passes satisfies the predicate) AND liveness (named safe changes, e.g. a
   pure lowering in an overloaded week, always pass); a non-vacuity count; red itself when the rule it guards is taken
   out, logged in revert.log (another test going red is no proof; retro 077); an oracle that does not call the code under test (pairwise overlap, time and range checks written in the test). For a store: every ordered pair of
   entry points in one frame, plus an edit during the run, against the predicate;
4. a promise to a person (what is deleted, hidden, locked or kept) is written as what must never happen ("no stored point
   within 200 m of the door"), not as the method ("200 m along the route"). The reviewer who will review the build reads
   that section at its commit BEFORE the first brief and tries to break it: noise, repeats, a wrong first value, data that
   is already stored, a stale second client, and per write a lost answer: what does the person read then? No read, no
   brief (retro 063: at least 8 commits changed a ruling after the builds began).
A reviewer's counterexample becomes a seed or named case in that test; the fix changes the one function, never a
special case beside it (retro 022: ADR 0021 R24-R27 + P6 took five rounds; the R26 property test used
`Guardrails.check` as its own oracle and could not see a masked G7 overlap).

- Log assertions (backend): a `logging.level.*` test property sets the JVM-wide Logback level and outlives its Spring
  context in the same test JVM (several app classes set `org.springframework.web=DEBUG`, which logs request bodies:
  `grep -rl 'logging.level' backend/app/src/test`). A test that asserts what the log does NOT contain filters to the
  app's loggers (`dev.opencoach.`, as `CoachConnectionEndToEndTest` "no prompt or reply text…") and first asserts one
  expected app line, so the filter is shown to match. A pass alone says nothing about the suite (retro 042). Absence is
  checked on the message only: assert the line `contains(" : ")`, then check `substringAfter(" : ")`; the prefix holds a
  timestamp, PID, thread and port (retro 043: "7.5" matched 16:41:37.503 on public CI). Over raw `output.all` only long
  unique tokens (a key, a marker word); never short digits or a clock time (`"10:00"` fails a run at 10:00).
