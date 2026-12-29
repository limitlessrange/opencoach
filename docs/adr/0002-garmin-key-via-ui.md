# ADR 0002: Entering the Garmin API key through the UI

- Status: accepted
- Date: 2026-11-18

## Context
Until now the key could only come from `GARMIN_PERSONAL_API_KEY` or a key file. The user wants to enter it in the UI.
The REST API has no authentication and is bound to localhost (ADR 0001, compose), so the main threats are other
websites the user visits: cross-site request forgery and DNS rebinding.

## Decisions

### 1. Storage: the existing key file is the only store
- `PUT` writes the key to the key-file source: `GARMIN_PERSONAL_API_KEY_FILE`, or
  `~/.config/garmin/connect-personal-api-key` by default. There is no new secret store, and the key is never in
  Postgres or browser storage.
- The write is atomic: a temp file in the same directory, created with `0600` permissions, then `fsync`, then
  `ATOMIC_MOVE` over the target. The parent directory is created `0700`. On non-POSIX file systems the write fails
  with an error rather than silently storing an unprotected file.
- If `GARMIN_PERSONAL_API_KEY` is set, it wins (ADR 0001). The UI then shows "managed by environment", and
  `PUT`/`DELETE` return `409`.
- Non-secret metadata goes in Postgres, in table `garmin_connection` (single row, migration V3): `key_set_at`,
  `expires_on` (an optional date the user enters; Garmin keys last 30 or 90 days, 6 months or 1 year),
  `rejected_at` and `rejected_reason`. It never holds any part of the key.
- Docker: the backend's key directory is a named volume, so the key survives container restarts.

### 2. Validate the key before saving it
- `garmin-client` gets `verifyApiKey(key)`. It exchanges the given key for a token without touching the cache or
  the supplier, and the token is thrown away.
- Outcomes:
  - Success: save the key.
  - `Unauthorized` (Garmin answered 401/403): `422`, "Garmin rejected this key".
  - `Transport`, `RateLimited` or `HttpStatus`: `502`, "Garmin could not be reached, the key was not saved".
- Format checks happen before any network call: the key is trimmed, must be 1..512 characters, and may only contain
  printable ASCII (`0x21..0x7E`). Otherwise `400`. Anything else could not be sent as an HTTP header anyway, and the
  JDK's error message for it contains the value. Defence in depth: non-Garmin exceptions from the token exchange
  are wrapped in a fixed message with no cause.

### 3. The new key takes effect without a restart
- After a successful save or delete: `client.invalidateToken()` and the connection metadata are updated
  (`rejected_*` cleared). Availability is already re-evaluated on every call (ADR 0001 §5), so sync is enabled at
  once.
- The UI offers "Start first sync", which calls the existing `POST /api/sync`.
- When a sync run or token exchange fails with `Unauthorized` because Garmin rejected the key, the Garmin adapter
  records `rejected_at` and `rejected_reason`. The connection state then becomes `INVALID`.
- Rejections only count for the current key: a 401 from a call that started before the key was saved is ignored.
  The next successful token exchange or data call clears `rejected_*`.
- When the key comes from the environment, the key-file metadata (`keySetAt`, `expiresOn`) and any rejection recorded
  before this process started are ignored.

### 4. The key is write-only
- No endpoint returns the key or any part of it, not even masked.
- It must not appear in logs, exception messages, ProblemDetail responses or Next.js proxy logs. Request bodies are
  never logged. Format-validation errors never echo the value.

### 5. REST contract
| Method | Path | Request | Response |
|---|---|---|---|
| GET | `/api/garmin/connection` | none | `200 {state, source, managedByEnvironment, keySetAt, expiresOn, daysUntilExpiry, rejectedAt, rejectedReason}` |
| PUT | `/api/garmin/key` | `{apiKey, expiresOn?}` JSON | `200` + connection body; `400` format; `409` env-managed; `422` rejected by Garmin; `502` Garmin unreachable |
| DELETE | `/api/garmin/key` | none | `204`; `409` env-managed |

- `state` is one of:
  - `NOT_CONNECTED`: no key.
  - `CONNECTED`: a key is present and not rejected.
  - `INVALID`: Garmin rejected the key after it was set.
  - `EXPIRED`: `expiresOn` is in the past.
- `source` is `ENVIRONMENT`, `KEY_FILE` or `null`.
- `daysUntilExpiry` is null when there is no expiry date. The UI warns when it is 14 or less.
- Errors are ProblemDetail responses with a stable `code` property: `INVALID_FORMAT`, `MANAGED_BY_ENVIRONMENT`,
  `KEY_REJECTED`, `GARMIN_UNREACHABLE`, `ORIGIN_NOT_ALLOWED`, `UNSUPPORTED_MEDIA_TYPE`.

### 6. Protection against cross-site requests and DNS rebinding (all `/api/**`)
A servlet filter in the `app` web layer applies these rules:
1. **Host allowlist, all methods.** `Host`, and `X-Forwarded-Host` when the request comes through the Next.js
   proxy, must be one of `garmincoach.security.allowed-hosts` (default `localhost`, `127.0.0.1`, `[::1]`,
   `backend`; the port is ignored). Otherwise `403 ORIGIN_NOT_ALLOWED`. This blocks DNS rebinding, because a
   rebinding page sends its own domain in `Host`.
2. **Origin allowlist, state-changing methods** (`POST`/`PUT`/`PATCH`/`DELETE`). `Origin` is required and must be
   in `garmincoach.security.allowed-origins` (default `http://localhost:3000`, `http://127.0.0.1:3000`,
   `http://localhost:8080`, `http://127.0.0.1:8080`). Otherwise `403`. A missing `Origin` is also rejected, so
   curl and scripts must send `-H 'Origin: http://localhost:8080'`.
3. **JSON only** for requests with a body (`POST`/`PUT`/`PATCH`). Otherwise `415 UNSUPPORTED_MEDIA_TYPE`. A
   cross-site JSON request triggers a CORS preflight, and we send no CORS headers, so the browser blocks it.

The Next.js proxy forwards the browser's `Origin` and sets `X-Forwarded-Host` to the host the browser used. It
never logs request bodies.

## Consequences
- A key entered in the UI ends up in the same place and gets the same treatment as a hand-made key file. There is
  one code path for reading the key and one for writing it.
- Scripts that call mutating endpoints must send an allowed `Origin`. The README documents this.
- Deferred: authentication for the API. Binding to localhost plus the rules above is enough for a single-user,
  self-hosted app; exposing the app beyond localhost needs a new ADR.
