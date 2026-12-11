# Garmin Personal API Client

Facts (verified against the official spec, see `agent-os/product/garmin-api-research.md`):
- Base `https://personal.connectapi.garmin.com`; all data endpoints are GET; read-only.
- Token: `POST /personalapitoken-service/personal-api/personal-api-key/token`, header `Authorization: ApiKey <key>`,
  body = JWT text, valid ~24 h, no refresh token. Renew at `exp - min(tokenRenewBefore, lifetime / 2)` (`exp` claim).
- Activity file download = ZIP containing the FIT file.

Behaviour of `GarminPersonalApiClient` (keep it):
- 401 -> drop token, re-exchange, retry once (persistent 401 = `Unauthorized`). 429/503 -> exponential back-off
  honouring `Retry-After` (seconds or HTTP-date), bounded; still failing after the retries = `RateLimited` (also 503).
- 403 on a data request = `Forbidden` (not retried, does not abort a run). On the token endpoint 401 and 403 are both
  `Unauthorized`.
- One overall deadline per request (`requestTimeout`, headers + body, `sendAsync(...).get(timeout)` + cancel) and a
  connect timeout; a timeout is `Transport`. Interrupt -> `Interrupted` with the interrupt flag re-set.
- `minRequestInterval` between requests (rate limits are undocumented: be polite).
- Each record returned as `Fetched(dto, rawJson)`: `dto` is a model GENERATED from the effective spec (ADR 0003,
  package `dev.garmincoach.garmin.model`, in build/); unknown fields ignored.
- Clock and sleeper are injected so tests never wait.
