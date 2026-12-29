# Secrets

The Garmin Personal API key and bearer token are secrets.

- Sources: env `GARMIN_PERSONAL_API_KEY` (wins), else the key file `GARMIN_PERSONAL_API_KEY_FILE`, default
  `~/.config/garmin/connect-personal-api-key` (0600, dir 0700). Resolved lazily per token exchange.
- Per user (ADR 0019 U5): the owner (lowest user id) uses the file above and the env var; every other user
  `<parent of that file>/users/<id>/connect-personal-api-key` (positive Long id only), written by the same single writer
  with an empty env map. One client and token cache per user; a user's key is never used for another user's sync.
  Deleting a user removes their key dir. Tests resolve all of these under `build/no-garmin-key/`.
- One writer: `PUT /api/garmin/key` (ADR 0002) validates via token exchange, then writes the file atomically (temp file
  created 0600 in the same dir, fsync, ATOMIC_MOVE). `DELETE` removes it. Both refuse (409) when env-managed.
- Write-only: no endpoint returns the key or any part of it. Never in logs, exception messages, ProblemDetail, the DB,
  browser storage or the Next proxy logs. Validation errors never echo the value. Log the *source*, not the value.
- Token cache is in memory only; `invalidateToken()` after the key changes.
- `/api/**` is protected against CSRF and DNS rebinding: Host allowlist (all methods), Origin allowlist (mutations),
  JSON-only bodies, no CORS headers. Any change here needs an ADR.
- A security control (auth filter, bootstrap, user scope/RLS, password-change gate) is always registered and reads its
  typed `@ConfigurationProperties` flag; never gate it with `@ConditionalOnProperty`, which string-matches `"true"` while
  the binder also reads `1`/`yes`/`on` as true (retro 019: `enabled=1` served every `/api` endpoint without a session).
  Its test sets a non-canonical true value. `SourceHygieneTest` refuses `havingValue` anywhere in main code.
- Tests: fake keys and unsigned JWTs against WireMock; assert the key string never appears in responses or captured
  logs, including for a key the HTTP client itself rejects (e.g. containing U+200B); mutation-check the security
  filter. Never the real API.
- The database login role password (`OPENCOACH_DB_APP_PASSWORD` or `_FILE`, old name `GARMINCOACH_DB_APP_PASSWORD`; ADR 0019 U19) is a secret too: never
  logged, never in SQL text or Flyway placeholders (it goes to Postgres only as a SCRAM hash).
- Agents never read, print or store a real key, even though the app now writes the file. Secret patterns in
  `.gitignore` get no `!` exceptions: rename the file instead (then grep for the old name).
- Mapping-failure logs carry a values-free JSON shape only (field names + types); never log Jackson's message for a
  Garmin record (it quotes values).
- Missing key is a normal state: the app starts, status reports `enabled=false` with the reason.
