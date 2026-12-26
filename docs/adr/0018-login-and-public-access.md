# ADR 0018: Login, and the app behind a public reverse proxy

- Status: accepted (2026-11-24; the user agreed to build this first). The user wants the web app and the iPhone app reachable from outside the home
  through Nginx Proxy Manager (NPM), with login in the app itself. ADR 0002 deferred authentication and said that
  exposing the app beyond localhost needs a new ADR; this is that ADR. The user also wants the login to be ready for
  multiple users. This ADR builds the login on users from the start, but runs with ONE user. Garmin data stays
  single-tenant until ADR 0019 (multi-user data) is accepted and built. There is no sign-up.
- Amended by ADR 0049 §3, from the moment it is built (#47): an optional second step at login, and a list of your devices.

## 1. Users, and the first one
- New table `app_user` (migration V12): `id`, `username` (unique, case-insensitive), `password_hash` (bcrypt, cost
  12, via `spring-security-crypto` only, not full Spring Security), `role` (`ADMIN` | `USER`), `created_at`,
  `disabled_at`.
- **Bootstrap:** when the table is empty at startup, the backend creates an `ADMIN` from `GARMINCOACH_AUTH_USERNAME`
  and `GARMINCOACH_AUTH_PASSWORD` (from `backend.env`, 0600). After that the environment values are ignored, and the
  password lives only as a hash in Postgres.
- **Forgotten password:** start the backend once with `GARMINCOACH_AUTH_RESET=true`. It then sets the password of
  `GARMINCOACH_AUTH_USERNAME` to `GARMINCOACH_AUTH_PASSWORD`, re-enables that user, ends all of that user's sessions
  and logs that a reset happened (never the value). Remove the flag afterwards; the backend warns on every start
  while it is set. Only someone with access to the server can do this.
- Minimum password length is 12, enforced at bootstrap and on change. Passwords are never logged or returned.
- There is no "set a password on first visit" flow: on a public URL, a stranger could get there first.
- While this ADR runs alone (without 0019), there is exactly one user. Creating more users is ADR 0019.
- `garmincoach.auth.enabled` defaults to `false`, so local development, the stub stack, `tools/run-local.sh` and the
  existing tests are unchanged. The server compose file sets it to `true` and requires the bootstrap values (`:?`).

## 2. Sessions: opaque tokens, stored hashed
- New table `auth_session` (V12): `id`, `user_id` (references `app_user`, `ON DELETE CASCADE`), `token_sha256`
  (unique), `client` (`WEB` | `APP`), `label` (e.g. "iPhone"), `created_at`, `last_used_at`, `expires_at`. The token
  itself (32 random bytes, base64url) is never stored.
- Lifetimes slide on use: WEB 30 days, APP 180 days. `last_used_at` is written at most once an hour.
- Changing your password ends all your OTHER sessions. A disabled user's sessions stop working at once.
- The app layer resolves the session to a `CurrentUser(id, username, role)` per request. Until ADR 0019, nothing
  below the web layer uses it.

## 3. Contract (new endpoints)
| Method | Path | Auth | Body / response |
|---|---|---|---|
| `POST` | `/api/auth/login` | none | `{username, password, client: "WEB"\|"APP", label?}`. WEB -> `204` + `Set-Cookie`; APP -> `200 {token}`. Wrong username OR password -> the same `401 INVALID_CREDENTIALS` (no user enumeration; the same bcrypt work for unknown names). Disabled user -> the same `401`. Throttled -> `429 TOO_MANY_ATTEMPTS` + `Retry-After` |
| `GET` | `/api/auth/session` | none | `200 {authEnabled, authenticated, user?: {username, role}}`; clients use it to decide whether to show the login screen |
| `PUT` | `/api/auth/password` | session | `{currentPassword, newPassword}` -> `204`; ends your other sessions. Wrong current -> `401 INVALID_CREDENTIALS`; too short -> `400 PASSWORD_TOO_SHORT`; too long -> `400 PASSWORD_TOO_LONG` (R4); throttled -> `429 TOO_MANY_ATTEMPTS` + `Retry-After` (R8) |
| `POST` | `/api/auth/logout` | session | ends the current session; `204` (clears the cookie for WEB) |
| `POST` | `/api/auth/logout-all` | session | ends all of YOUR sessions, including this one; `204` |

Examples (all errors are RFC 9457 problem+json with a `code`, like every other endpoint):
```http
POST /api/auth/login            {"username":"alice","password":"correct horse battery","client":"APP","label":"iPhone"}
200                             {"token":"q3F...43 base64url chars"}

POST /api/auth/login            {"username":"alice","password":"correct horse battery","client":"WEB"}
204                             Set-Cookie: gc_session=<token>; Max-Age=2592000; Path=/; HttpOnly; SameSite=Strict; Secure

POST /api/auth/login            {"username":"alice","password":"wrong","client":"WEB"}
401 application/problem+json    {"type":"about:blank","title":"Unauthorized","status":401,"code":"INVALID_CREDENTIALS"}

GET  /api/auth/session          (no cookie, auth enabled)
200                             {"authEnabled":true,"authenticated":false,"user":null}
GET  /api/auth/session          (auth disabled)
200                             {"authEnabled":false,"authenticated":true,"user":null}

GET  /api/home                  (no session, auth enabled)
401 application/problem+json    {"type":"about:blank","title":"Unauthorized","status":401,"code":"UNAUTHENTICATED"}

POST /api/auth/login            (6th failure from this IP within 15 min)
429 Retry-After: 540            {"type":"about:blank","title":"Too Many Requests","status":429,"code":"TOO_MANY_ATTEMPTS"}
```
- `client` is required; anything else -> `400 INVALID_LOGIN`. `label` max 60 characters. `username` is trimmed and
  compared case-insensitively. Usernames: 3-40 characters of `[a-z0-9._-]` (stored lowercase).
- Precedence: the ADR 0002 filter (Host/Origin/JSON) first, then authentication, then the endpoint. Login and logout
  are POSTs, so they need an allowed `Origin` like every mutation.
- A request with BOTH a cookie and a bearer token uses the bearer token.

Rulings from the implementation (2026-11-24):
- **R2:** the shape is validated before credentials. A missing or invalid `client` returns `400 INVALID_LOGIN`.
- **R3:** `POST /api/auth/logout` is an open path too. It always returns `204` and clears the cookie, also with an
  expired or invalid session, so an expired browser can clean up. The Origin check still applies.
- **R4:** passwords longer than 72 UTF-8 bytes return `400 PASSWORD_TOO_LONG`, because bcrypt silently cuts them. The
  same limit applies at bootstrap.
- **R5:** with auth disabled, login, password and logout-all return `404 AUTH_DISABLED`. Session and logout behave as
  shown above.
- **R6:** the WEB cookie's `Max-Age` is re-sent whenever the server extends the session (at most hourly), so the
  cookie and the session slide together.
- **R7:** the examples fix `status`, `title` and `code`. Other problem fields (`type`, `instance`, `detail`) may differ
  by endpoint. Clients read `code` only.
- **R8:** wrong current passwords on `PUT /api/auth/password` count towards the same per-username limit (section 4),
  so a stolen session cannot be used to guess the password. The new password is validated FIRST (400 before any
  password check, so it gives nothing away), then the throttle, then the current password. Throttled ->
  `429 TOO_MANY_ATTEMPTS` + `Retry-After`, as at login. Accepted cost: someone holding a session can lock the owner's
  login for an hour.
- **R13 (client IP for the throttle):** no Tomcat `RemoteIpValve` (`server.forward-headers-strategy: none`). The client
  IP is the RIGHTMOST `X-Forwarded-For` entry when it parses as an IP literal: that is the entry Nginx Proxy Manager
  appends, and the web proxy forwards it unchanged. Without one, it is the TCP peer. IPv6 is keyed on its /64, and
  anything else falls in one shared "unknown" bucket. Throttle maps get an entry only when an allowed attempt is
  recorded, never on a lookup. Accepted limits: a client that reaches the web app directly, bypassing NPM, chooses its
  own IP key, and the per-username limit still holds. IPv6 clients behind a docker-proxy share one key.
- **R14:** at login, an over-long password is just a wrong password (`401 INVALID_CREDENTIALS`, counted).
  `PASSWORD_TOO_LONG` is only for `PUT /api/auth/password` and the bootstrap.

- The WEB cookie is `gc_session`: `HttpOnly; SameSite=Strict; Path=/; Max-Age=30d`. It also gets `Secure` unless
  `garmincoach.auth.cookie-secure=false` (local HTTP only).
- The APP sends `Authorization: Bearer <token>`.
- Every other `/api/**` path needs a valid session once auth is enabled. Otherwise -> `401 UNAUTHENTICATED`
  (problem+json). `/actuator/health` stays open: the container healthcheck needs it, and it only says `UP`/`DOWN`.
- All existing endpoints are unchanged in shape.

## 4. Brute force
- Per client IP: 5 failed logins per 15 minutes. Per username: 10 failed logins per hour, from any IP. Either limit
  returns `429` until its window passes. This is a deliberate trade-off: an attacker can lock ONE account out for an
  hour, but cannot keep guessing, and other users are not affected. The username limit also counts names that don't
  exist, so the response gives nothing away.
- The client IP: see R13 (section 3). The earlier plan to trust Tomcat's `RemoteIpValve` defaults was dropped: it lets a
  client choose its key when every hop is private.
- The password comparison takes constant time. Failures are logged without the attempted password.

## 5. The ADR 0002 filter stays, and runs first
The Host, Origin and JSON checks still run before authentication. Behind the proxy:
- `GARMINCOACH_SECURITY_ALLOWEDHOSTS` gets the public domain.
- `GARMINCOACH_SECURITY_ALLOWEDORIGINS` gets `https://<domain>`.

Cookie sessions plus the Origin check on mutations plus `SameSite=Strict` cover CSRF. Bearer tokens are not sent
automatically by browsers.

## 6. One public entry: the web app
- NPM forwards `https://<domain>` to the **frontend** only (`frontend:3000`). The backend gets no public route (its host port
  30234 is for the own network only, section 8).
- The iPhone app uses `https://<domain>/api/...`, through the web app's existing `/api/*` proxy. That proxy already
  forwards request headers such as `Authorization`, `Cookie` and `Origin`. It must now also pass `Set-Cookie` (every one, unmerged) and `Retry-After` back,
  where today it copies only `Content-Type`.
- HTTPS is NPM's job (Let's Encrypt). The containers keep plain HTTP on the internal Docker network.

## 7. Clients
- **Web:** a `/login` page (username and password fields, NL/EN copy, problem codes shown as text). Any
  `401 UNAUTHENTICATED` sends the user to `/login?next=...`. Settings gets "Change password", "Log out" and "Log out
  everywhere". The Garmin key page stays the one writer of the key (ADR 0002).
- **iPhone/iPad:** a login screen (server URL, username and password). The token goes in the iOS Keychain. Every request sends
  `Authorization: Bearer`, and a `401` returns to the login screen. Settings gets "Log out". HTTPS to a public domain
  needs no App Transport Security exception. Local HTTP keeps working as in ADR 0012.
- Client rulings from the reviews (2026-11-24):
  - **R9 (both clients):** `GET /api/auth/session` answering `404` (a backend from before this ADR) means
    `authEnabled=false`.
  - **R10 (app):** the app remembers the last `authEnabled` answer per server URL (not a secret, so
    `NSUserDefaults`). When the server is unreachable and the last answer was `false`, the app opens as before. A
    login answered with `404 AUTH_DISABLED` (R5) re-checks the session and opens the app. The app never ends in a
    state it cannot leave: every failed check ends on the login screen with a visible retry, or in the app.
  - **R11 (app):** the Keychain item is tied to its server. The account is the normalized server URL, and only the
    token for the current URL is read and sent. A token is never sent to another server, also after a reinstall.
  - **R12 (app):** the session check times out after 8 seconds (then it counts as unreachable), and a visible
    checking state is shown, never a blank screen.

## 8. Delivery
- A second image, `ghcr.io/<owner>/garmincoach-frontend` (public, `linux/amd64`), comes from a `frontend`
  workflow (lint, typecheck, test, build, then publish on `main`), the same way as ADR 0017.
- `deploy/backend/compose.yml` (renamed to `deploy/compose.yml`) gains the `frontend` service. It is published on
  host port `30233` for NPM, and the backend on host port `30234` for direct calls on the own network (2026-11-24,
  the user wanted it this simple; fixed ports, no port or tag variables; the router keeps both closed, NPM over
  HTTPS is the public entry; over plain HTTP nobody can log in, the session cookie is Secure). Dockwatch follows
  both images. **Since 2026-12-17 (ADR 0046 §1.1):** both ports answer on the server itself only, unless `OPENCOACH_BIND` or
  `OPENCOACH_BACKEND_BIND` names an address.

## Not doing (here)
- More than one user, user management, and per-user Garmin data: ADR 0019.
- Sign-up, password reset by e-mail, OAuth or passkeys. Passkeys may come later on top of the same sessions. A
  forgotten admin password is reset on the server (documented command).
- 2FA. Possible later; the throttle and a long password are the baseline.
- Exposing the backend port publicly.

## Verification
- Backend:
  - Unit tests: throttle, token hashing, expiry and sliding.
  - Integration tests: every existing `/api/**` endpoint returns `401` with auth on and is unchanged with auth off;
    login, logout and logout-all; the cookie attributes.
  - The token and password never appear in responses or logs (the same style as the key-leak tests).
- Frontend: the proxy passes `Set-Cookie` through, the redirect to `/login` works, and the login page shows its states.
- Mobile: the login flow, the token stored in the Keychain, and a `401` returning to login (JVM state tests).
- Stack: the server compose with auth on, a login through the frontend proxy, and the API called with a bearer token.

## Amendment 2026-12-05 (ADR 0033 §2.1)
- A user created by the admin (`UserAdminService.create`) sees the onboarding flow at first login, right after the
  password page. Users created by `AuthBootstrap` (the placeholder owner with logins off, the environment admin on an
  empty table) and every user existing at V46 who chose a password or has data are marked completed and never see it.
  Invites stay admin-created with an initial password; no invite link.
