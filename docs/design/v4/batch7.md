# Backlog batch 7 brief: feedback that arrives as a GitHub issue

- Status: **binding brief** (architect, 2026-12-04). Backlog plan §1 **B26**, §4 batch 7, user step **U9**. Owner's
  request 2026-12-04: "Kunnen we ook iets bouwen dat mensen feedback kunnen geven en als issue op github binnen
  komen?" Owner decisions (binding): the issue names the sender's username; an optional screenshot, with the
  health-data warning next to the picker.
- Rulings (the source; this file only lists who does what and where): **ADR 0032** (§1 doors and the page, §2 what is
  sent, §3 the screenshot on the server, §4 GitHub, §5 the issue, §6 REST, §7 storage/limit/retention, §8 words, §9
  screens, §10 deploy); **ADR 0019 U20** (the one admin read); design **D88**.
- **Schema:** `V45__feedback.sql` (ADR 0032 §7). Batch 6 holds V44. Next free: V46.
- **REST:** new `GET /api/feedback`, `POST /api/feedback` (204), `GET /api/admin/feedback/{userId}/{id}/screenshot`
  (ADMIN, `image/jpeg`). New codes: 429 `FEEDBACK_DAILY_LIMIT`, 502 `FEEDBACK_FAILED`, 503 `FEEDBACK_UNAVAILABLE`, 404
  `FEEDBACK_SCREENSHOT_NOT_FOUND`; reused `INVALID_PARAMETER`, `PHOTO_INVALID`, `ADMIN_REQUIRED`. Additive: an old
  client simply has no entry; a new client against an old server gets 404 on `GET /api/feedback` and hides the entry
  (treat any non-200 as unavailable).
- **Words:** ADR 0032 §8.1 (20 rows, parsed by two new parity tests) and §8.2 (4 web-only rows, asserted by the
  viewer page test). New parity tests are red on a client branch until its words commit.
- **Never:** the real GitHub API in a test or script (WireMock only); the token in a client, a response, a log, an
  exception, the DB or a `toString`; health data in the issue unless the person typed it; a weaker ADR 0002 §6 filter
  or CORS headers.

## Order and parallelism

Three builders in parallel, each in its own worktree; the clients build against the fixture server (the contract is
fixed above). **Backend and both clients may ship separately** (the entry hides on any non-200), but the screenshot
link needs the web page, so the web ships no later than the backend. Merge order at integration: backend, web, app;
then one full verification on the merged tree. Deploy files are the architect's at integration (below).

## Backend (`backend/`, backend-implementer)

Read first: `agent-os/standards/` (global/secrets, backend/rest-api, database/migrations, testing/test-levels), ADR
0019 (RLS, no `user_id` default, U20), ADR 0021 §6.1 (outbound), ADR 0029 §5 + P2 (photo checks, body filter).

1. **Migration** `V45__feedback.sql` per §7: comment header in the V43 style (what, why, ADR 0019 shape, "the text is
   not stored"), the table, index `feedback_user_created (user_id, created_at)`, `user_isolation` policy and the grant
   copied from V43. `app/src/test/.../support/DataTables.kt` gains `feedback`.
2. **Core** (`core/.../feedback/`, no Spring): `FeedbackService` (send: normalise and validate the text, page and
   version; the limit; title and body per §5 with the fence/code-span helper; the §7 order; one `Clock` read),
   `FeedbackModels` (`FeedbackRequest`, `FeedbackContext(username, client, zone, serverVersion)`, `FeedbackError`
   `INVALID_PARAMETER | FEEDBACK_DAILY_LIMIT | FEEDBACK_FAILED | FEEDBACK_UNAVAILABLE`), ports `IssueTracker`
   (`create(title, body, labels): IssueResult` = `Created(number) | Failed(status: Int?)`) and `FeedbackRepository`
   (`lockAndCountSince`, `insert`, `setIssueNumber`, `delete`, `screenshot(userId, id)`, `deleteOlderThan`). The
   screenshot reaches core as checked, re-encoded bytes (a value class); `javax.imageio` stays in `app`.
3. **App:** `app/feedback/GitHubIssueClient` (`IssueTracker` over `OutboundHttp(timeout 10 s, 1 MB)`, `send("POST",
   …)`, headers per §4; parses `number` only); `config/FeedbackProperties` (`garmincoach.feedback.*`, `toString`
   redacts the token, repo pattern, `api-url` http only for loopback) and `config/FeedbackConfiguration` (the wiring,
   the start INFO line; pattern: `FoodConfiguration.kt:42-52`); `persistence/JdbcFeedbackRepository` (plain SQL,
   `user_id` in every statement, `pg_advisory_xact_lock(hashtext('feedback'), :userId::int)` or an equivalent two-key
   lock); `web/Photos.kt` gains `reencodeJpeg(image): ByteArray` (in-memory decode as `check` does, JPEG 0.85, alpha on
   white, no metadata); `web/FeedbackController` (`GET`/`POST /api/feedback`, username and client from the session
   (`SessionRequests`), auth-off → the owner's name and `web`); `web/AdminFeedbackController` (the screenshot route,
   `requireAdmin` as `AdminUsersController.kt:125`, the read in `UserScope.run(userId)`, the §6 headers);
   `ApiExceptionHandler` maps the four new codes; `PhotoBodyLimitFilter.kt:79` `PHOTO_ROUTES` + `/api/feedback`;
   `scheduling/FeedbackRetention` (`@Scheduled(cron = retention-cron, zone = sync zone)`, every `app_user` id incl.
   disabled, each in `UserScope.run`, ids only in logs).
4. **Build SHA:** `AppVersion` gains `buildSha` from env `GARMINCOACH_BUILD_SHA` (null when unset); the issue's Server
   line is `<version>[ <sha7>]`. Dockerfile runtime stage: `ARG BUILD_SHA` → `ENV GARMINCOACH_BUILD_SHA=$BUILD_SHA`.
5. **Tests (each named test exists and ran):**
   - core `FeedbackServiceTest` (in-memory fakes): `creates one issue with the typed text, username, client, version,
     page, local time and server version and nothing else`; `a blank text, a text over 2000 characters, a bad page or
     a bad version is INVALID_PARAMETER and calls nothing`; `the sixth feedback of a local day is refused and the next
     local day is allowed` (zone edge at midnight); `a failed issue deletes its row and does not count`;
     `the title is the first non-blank line cut at 72 characters with an ellipsis`; `the text sits in a fence longer
     than its longest backtick run, so an at-mention, a link and html stay literal`; `the username sits in a code span
     that survives a backtick`; `a crlf text becomes lf and control characters are removed`; `unavailable without a
     token or with an invalid repo, and nothing is called`; `screenshot rows carry the link with user id and row id
     and the 30-day line; without a public url a screenshot is INVALID_PARAMETER`.
   - app `GitHubIssueClientTest` (WireMock): `posts to /repos/owner/name/issues with the bearer token, the api version,
     the user agent, json and the feedback label`; `201 returns the issue number`; `401, 403, 404, 410, 422, 500, a
     201 without a number, a timeout and a reset are Failed` (each); `a 301 is not followed`; `the token never appears
     in a log line, an exception message or a ProblemDetail` (captured logs, incl. a token with U+200B).
   - app `FeedbackEndToEndTest` (Testcontainers + WireMock): `204 creates one issue and one row with its number and no
     text`; `a screenshot is stored as jpeg without exif` (fixture JPEG with an Exif/GPS APP1 block → stored bytes
     start with FFD8 and contain no `Exif\0\0`); `github 503 answers 502 FEEDBACK_FAILED and leaves no row`; `the sixth
     answers 429 and makes no call`; `without a token GET says unavailable, POST answers 503 and WireMock saw no
     request`; `a body over 2.5 MB answers 400 PHOTO_INVALID`; `no session is 401, a missing Origin is 403, a form body
     is 415` (filter unchanged); `a screenshot without a public url is 400`.
   - app `FeedbackAdminScreenshotTest`: `an admin gets the image with no-store and nosniff`; `a non-admin gets 403
     ADMIN_REQUIRED, also for their own row`; `an unknown user, an unknown id, a row without a screenshot and a purged
     row are 404 FEEDBACK_SCREENSHOT_NOT_FOUND`; `after the read the request scope is the admin's again`; `logins off
     answer 404 AUTH_DISABLED`.
   - app `FeedbackRetentionTest`: `rows older than 30 days are deleted for every user, disabled ones too; younger rows
     stay`.
   - app `FeedbackPropertiesTest`: `toString hides the token`; `an invalid repo is off with the reason`; `http api-url
     is refused unless loopback`; the start line `on`/`off` text.
   - `CrossUserIsolationTest`: seed B with 5 feedback rows and a screenshot; as A `GET /api/feedback`, `POST
     /api/feedback` succeed (B's count is not A's) and A's admin-less screenshot read of B's row is 403; the schema/RLS
     test covers `feedback`.

**Acceptance (backend).** `cd backend && ./gradlew build test --rerun --console=plain` green, counts from
`*/build/test-results/{test,scenarioTest}/*.xml`; every named test exists and ran; no outbound call to GitHub from any
test (WireMock only); no new log line with a token, text, username or user id (ids only in the retention log);
`allWarningsAsErrors` untouched.

## Web (`frontend/`, frontend-implementer)

1. **Words:** `lib/i18n/{nl,en}/feedback.ts` = `{ words: {…20 §8.1 rows}, viewWords: {…4 §8.2 rows} }`, added to
   `lib/i18n/{nl,en}/index.ts`. `tests/feedbackWordsParity.test.ts` parses ADR 0032 between `#### 8.1` and `#### 8.2`
   (fails, never skips, when the file or the table is missing; the photo test's parser), expects 20 rows and equality
   both ways for NL and EN.
2. **API:** `lib/api.ts` `FeedbackInfo {available, screenshots, dailyLimit}`, `getFeedback()` (any non-200 →
   `{available:false, screenshots:false, dailyLimit:5}`), `sendFeedback({text, page, appVersion, screenshot?})`
   returning `void` or the problem code; `getFeedbackScreenshot(userId, id)` → `Blob` or the status.
3. **The page memory:** `lib/lastPage.ts` (`rememberPage(pathname)`, `lastPage(): string | null` = first segment, `/`
   for Vandaag; ignores `/settings*`, `/login*`, `/password*`; module memory only). `components/ui/AppShell.tsx` calls
   `rememberPage` on each pathname change. Unit tests.
4. **Version:** `lib/version.ts` `appVersion()` = `process.env.NEXT_PUBLIC_BUILD_SHA?.slice(0, 7)` else the
   `package.json` version. Dockerfile: `ARG BUILD_SHA` and `ENV NEXT_PUBLIC_BUILD_SHA=$BUILD_SHA` before `npm run
   build`.
5. **Instellingen:** `components/settings/SettingsGroups.tsx` `FeedbackGroup` (a `Section` titled `feedback.group`
   with one `Row` `feedback.title` → `/settings/feedback`, nothing drawn unless `available`); `app/settings/page.tsx`
   renders it between `AdminGroup` and `AboutGroup`.
6. **The form:** `app/settings/feedback/page.tsx` (`PageHeader` `feedback.title`, back to Instellingen) +
   `components/settings/FeedbackForm.tsx` per ADR 0032 §9: textarea with `maxLength={2000}` and a visible label, the
   counter (`aria-live="polite"` only from 1900), the screenshot via `PhotoAttach`/`readPhoto` (`accept="image/*"`,
   no `capture`; the warning always under the button when `screenshots`), the `feedback.sends` footnote, Versturen;
   the sent state (focus to the line); the error line (`role="alert"`) for 429 (with `dailyLimit`), 502 and other
   failures, 503, 400 `PHOTO_INVALID` (removes the screenshot). Text and screenshot in component state only (no
   `localStorage`/`sessionStorage`).
7. **The admin page:** `app/settings/feedback/screenshot/[user]/[id]/page.tsx` + a small client component: fetch the
   blob, `URL.createObjectURL` (revoked on unmount), `<img alt={feedback.view.alt}>` at most the content width; 404 →
   `view.gone`, 403 → `view.adminOnly`, 401 → the existing login redirect.
8. **Tests:** `tests/settings/FeedbackForm.test.tsx`: `Versturen is disabled for an empty or blank text`; `the counter
   shows n/2000 and stops at 2000`; `the request carries text, page from lastPage, appVersion and the screenshot and
   no other field`; `204 shows the sent line and Nog iets sturen clears the form`; `429 shows the limit with 5 and
   keeps the text and the screenshot`; `502 and a network error show FEEDBACK_FAILED and keep both`; `503 shows
   FEEDBACK_UNAVAILABLE`; `400 PHOTO_INVALID removes the screenshot`; `the warning is shown next to the picker before
   and after a pick`; `no picker and no warning when screenshots is false`; `nothing is written to web storage`
   (spy); `200 % at 320 px without horizontal scroll`. `tests/settings/FeedbackGroup.test.tsx`: `the row shows only
   when available` (loading, false, failure → nothing). `tests/settings/FeedbackScreenshotView.test.tsx`: the image
   with its alt, the 404 and 403 lines verbatim from §8.2, the object URL revoked.

**Fixtures (`tools/fixtures/`, the web builder owns them; update `tools/fixtures/README.md`).** `_base/GET_feedback.json`
`{available: true, screenshots: true, dailyLimit: 5}`; `_base/POST_feedback.json` `{"$status": 204}`; scenarios
`feedback-limit` (POST 429 `FEEDBACK_DAILY_LIMIT`), `feedback-failed` (POST 502 `FEEDBACK_FAILED`), `feedback-off`
(GET `available: false, screenshots: false`); `_base/GET_admin_feedback_N_…_screenshot` is not needed (the viewer is
tested with a mocked fetch).

**Acceptance (web).** `cd frontend && npm run lint && npm run typecheck && npm test && npm run build` green.

## App (`mobile/`, mobile-implementer)

1. **Words:** `shared/.../i18n/FeedbackDict.kt` (`val Lang.feedback`, NL and EN maps, the `PhotoDict` shape) with the
   20 §8.1 rows. `shared/src/jvmTest/.../FeedbackWordsParityTest.kt`: system property `gc.adr32`
   (`shared/build.gradle.kts`, next to `gc.adr29` `:76`, same comment style), finds the first `| key | NL | EN |` line,
   reads until the first non-table line, expects 20 rows (first `feedback.group`, last
   `feedback.error.PHOTO_INVALID`), equality both ways.
2. **API and store:** `api/GarminCoachApi.kt` `feedback()` and `sendFeedback(...)` (DTOs `FeedbackInfo`,
   `FeedbackBody(text, page, appVersion, screenshot: PhotoAttachment?)`); `state/FeedbackStore.kt`: `info` loader (any
   failure → unavailable), the form state (text, screenshot, sending, sent, error code), `send()`, `again()`, cleared
   on logout (`AppStores`, `Stores.kt:387`); never written to `AppSettings`/storage. `state/FeedbackPage.kt`: the
   in-memory last route (`set(key)`, `value`). `AppInfo.version` set by the shell (`"test"` in JVM tests).
3. **Settings:** `ui/.../settings/SettingsScreen.kt:172` a `FeedbackGroup` before `About(w)` (only when available);
   `SettingsPages.kt:38` page `feedback` → `FeedbackPage` composable per ADR 0032 §9 (the app's `GcTextField`
   multiline, counter, `GcButton` secondary for the screenshot via `PhotoPicker.pick(PhotoSource.LIBRARY)`, the warning
   always under it, the footnote, primary Versturen; sent and error states; live regions; wraps at AX5).
4. **iOS shell** (`iosApp/GarminCoach/GarminCoachApp.swift`): before each `present(.settings(...))` from a page
   (`settingsButton` `:1001-1003`, `onSettings` `:1036`, the `ComposeScreen` call in `screen(_:)`) set
   `FeedbackPage` to the route key (`today/<domain>` for a domain page); `settingsButton` gets a `.contextMenu` with
   one `Button(words["feedbackTitle"])` → `present(.settings("feedback"))`, built only when the store says available
   (a Kotlin bridge `FeedbackAvailable()` read when the menu is built); `settingsRoutes` (`:495`) knows `feedback`;
   set `AppInfo.version` at start from `CFBundleShortVersionString` and `CFBundleVersion` (`"0.1.0 (1)"`).
5. **Tests:** commonTest `FeedbackStoreTest` (the web's list for the store: body fields, the codes, keep on error,
   clear on 204/again/logout, unreadable pick → `PHOTO_INVALID`, unavailable on any failure); `FeedbackStorageTest`
   (no `AppSettings` write during a full send with a screenshot); ui jvmTest `FeedbackScreenTest` (disabled
   Versturen, counter, warning next to the picker, sent focus, error live region); `FeedbackSnapshotTest` (empty,
   filled with screenshot, sending, sent, 429; default and AX5, light and dark); the settings root snapshot with the
   Feedback group.

**Acceptance (app).** `cd mobile && ./gradlew build --rerun-tasks --console=plain -Dorg.gradle.jvmargs=-Xmx6g` green
(iOS targets included; not while another iOS build runs). Simulator check with the device tools against
`fixture-server` (`_base`, then `feedback-limit`): ⚙ long press → Feedback geven, type, pick a screenshot from the
library, Versturen → "Bedankt, je feedback is binnen."; reported in the hand-back.

## Design review (ui-ux-designer, required)

Screenshots from the fixture scenarios (web 390 px and 200 %; app default and AX5, light and dark): Instellingen with
the Feedback group; the empty form; filled with a screenshot (thumbnail, remove, the warning in place); sending; sent;
the 429 and 502 lines; the app's ⚙ long-press menu; the web admin screenshot page (image, gone, admin-only). Check the
warning reads as information next to the picker, not as an alarm or a blocker, and the anti-pattern list
(`agent-os/standards/frontend/design-anti-patterns.md`). Placement within the rulings is the designer's; a word change
goes back to the architect.

## Deploy and architect at integration

1. `deploy/compose.yml`, backend `environment`, after the one-voice line:
   ```yaml
      # ADR 0032 (backlog B26): feedback as a GitHub issue. Empty token (the default) = feedback off, the entry hidden.
      # See README "Feedback as a GitHub issue".
      GARMINCOACH_FEEDBACK_GITHUB_TOKEN: ${GARMINCOACH_FEEDBACK_GITHUB_TOKEN:-}
      GARMINCOACH_FEEDBACK_GITHUB_REPO: ${GARMINCOACH_FEEDBACK_GITHUB_REPO:-<owner>/<repo>}
      GARMINCOACH_FEEDBACK_PUBLIC_URL: https://${PUBLIC_HOST}
   ```
   `deploy/server.env.example`: `# Optional (ADR 0032). Feedback from the app as an issue in your GitHub repo: a
   fine-grained token, Issues read and write on that one repo only. See README.` + `#
   GARMINCOACH_FEEDBACK_GITHUB_TOKEN=`.
2. `.github/workflows/{frontend,backend}.yml`: `build-args` gain `BUILD_SHA=${{ github.sha }}`.
3. `deploy/README.md`, new section after "One-voice check" (the U9 text):

   > **Feedback as a GitHub issue (once).** In the app and on the web, *Instellingen › Feedback geven* sends feedback as
   > an issue with the label `feedback` to your repo, with the sender's username, the page and the app version. A
   > screenshot stays on the server (deleted after 30 days); the issue links to it and only an admin can open it.
   > Until you do this, the entry is hidden.
   >
   > *On GitHub:*
   > 1. Avatar › *Settings* › *Developer settings* › *Personal access tokens* › *Fine-grained tokens* › *Generate new
   >    token*.
   > 2. *Token name* `garmincoach-feedback`; *Resource owner* `<owner>`; *Expiration* a custom date one year out
   >    (put a reminder in your calendar).
   > 3. *Repository access*: *Only select repositories* › `<owner>/<repo>`.
   > 4. *Permissions* › *Repository permissions* › *Issues*: *Read and write*. Leave everything else at *No access*
   >    (*Metadata: Read-only* is added by GitHub). Do **not** give *Contents*.
   > 5. *Generate token* and copy it (it starts with `github_pat_`; GitHub shows it once).
   > 6. In the repo: *Issues* › *Labels* › *New label* › `feedback` › *Create label*.
   >
   > *On the Mac* (repo root), after the change is on `main` and published: `scp deploy/compose.yml
   > <server>:~/garmincoach/compose.yml`
   >
   > *On the server* (`cd ~/garmincoach`):
   > ```bash
   > grep GARMINCOACH_FEEDBACK backend.env      # must print nothing
   > read -rs GH && printf '\nGARMINCOACH_FEEDBACK_GITHUB_TOKEN=%s\n' "$GH" >> backend.env && unset GH
   > # paste the token, press Enter (nothing is shown, nothing lands in the shell history)
   > docker compose --env-file backend.env pull && docker compose --env-file backend.env up -d
   > docker logs garmincoach-server-backend-1 2>&1 | grep "Feedback to GitHub"
   > ```
   > The last line prints `Feedback to GitHub: on (<owner>/<repo>)`. Then in the app: *Instellingen ›
   > Feedback geven*, type "Test", add a screenshot, *Versturen*: an issue "Feedback: Test" with the label `feedback`
   > appears; its *open in GarminCoach* link shows the screenshot after login. Close the issue.
   >
   > - **Token expired or revoked:** sending answers "Versturen lukte niet…" and the log says `Feedback to GitHub
   >   failed: status 401 … check GARMINCOACH_FEEDBACK_GITHUB_TOKEN`. Make a new token (steps 1-5), replace the line
   >   in `backend.env`, `up -d`.
   > - **Turn it off:** remove the line, `up -d`.

4. `docs/user-tests/2026-12-02-backlog-plan.md` §5 status; `docs/next-levels.md`; README (feature list: one line);
   the retro.

## Acceptance (B26)

- With the token set, Instellingen shows "Feedback" › "Feedback geven" on both clients (and the app's ⚙ long press);
  without it, neither.
- A typed text sent from Herstel in the app creates one issue "Feedback: <first line>" labelled `feedback` whose body
  holds the text verbatim (an `@name` stays literal), `From` the username, `Client app 0.1.0 (1)`, `Page
  today/herstel`, the local time, the server version, and `Screenshot: none`; the form shows "Bedankt, je feedback is
  binnen."
- With a screenshot the issue holds a link that, opened by an admin, shows the image (no EXIF); a non-admin gets "Alleen
  een beheerder kan deze screenshot zien."; after 30 days it is gone.
- The sixth feedback of a day answers "Je hebt vandaag al 5 keer feedback gestuurd. Morgen kan het weer."; with GitHub
  down "Versturen lukte niet. Je tekst staat er nog; probeer het straks opnieuw." and the text and screenshot are still
  in the form.
- No health value, e-mail, IP or token appears in the issue, the logs or a response.
