# ADR 0032: Feedback from the app arrives as a GitHub issue

Status: accepted (architect, 2026-12-04; backlog B26, batch 7). ADR 0052 §4 changes what the issue holds: no username and no link. Not built
yet; until it is, this text is what the code does.

## Context
The owner (2026-12-04) asked for a way for people to give feedback that arrives as a GitHub issue. Users are
invite-only (ADRs 0018, 0019); the code lives in the owner's private repo. Owner
decisions (asked and answered, binding): **the issue names the sender's GarminCoach username**, and **an optional
screenshot may be attached** (chosen despite the warning that a screenshot can carry health data; the UI says so next
to the picker). GitHub's issue API takes no files, so where the screenshot goes is ruled here (§3).

## Decision

### 1. The doors
- **Instellingen › Feedback geven**, on both clients (settings parity: the form is in the app, never a browser
  redirect). Its own group "Feedback" with one navigating row, directly above **Over** (web `AboutGroup`, app `About`).
  The group is hidden when `GET /api/feedback` says `available: false`, while it loads and when it fails (quiet: no
  error line on the root for it).
- **App: a long press on ⚙** (the tab roots' Instellingen button) offers "Feedback geven", opening the settings sheet on
  the feedback page. It mirrors the `+` button's long press (ADR 0024 R2 "Nice": a long press offers what also exists
  at the destination); it is offered only when the feedback store says `available`.
- **Web: no new header button.** The web's page chrome is the two round buttons `+` · ⚙ (ADR 0028 §7) and the sidebar;
  a third global action is not added for a rare action. Instellingen is one tap from every tab root.
- **The page goes along.** Each client remembers, in memory only, the page the person was on before Instellingen:
  - web: `AppShell` records the last pathname outside `/settings`, `/login`, `/password` in a module-level variable
    (`lib/lastPage.ts`); the form sends its **first path segment** (`/`, `/week`, `/workouts`, `/food`), never ids,
    dates or exercise keys. A reload of the form page has none: `page` is `null`.
  - app: the SwiftUI shell records the route the settings sheet was opened over (the tab root behind ⚙, the route behind
    `onSettings`) in a shared in-memory holder (`FeedbackPage`); the form sends the **route key without its argument**
    (`today`, `week`, `workout`, `strength-exercise`), and for Vandaag's domain pages `today/<domain>` (`today/herstel`).

### 2. What is sent, and what never
- Typed by the person: `text`, 1..2000 characters after trimming (UTF-16 code units, `String.length` on all three
  sides; `\r\n` becomes `\n`; control characters other than `\n` and `\t` are removed).
- Optional: one `screenshot` the person picks from the photo library (§3).
- Added by the client: `page` (§1, or `null`) and `appVersion`: the app `CFBundleShortVersionString (CFBundleVersion)`,
  e.g. `0.1.0 (1)`, handed to Kotlin by the shell at start; the web `NEXT_PUBLIC_BUILD_SHA` (first 7 characters, set
  at image build, §10) else the `package.json` version.
- Added by the server: the **username** (owner decision), the client type of the session (`APP`/`WEB`, ADR 0018; `web`
  when logins are off), the time in the user's zone, the server version (`AppVersion.current`, plus
  `GARMINCOACH_BUILD_SHA` when the image carries one).
- **Never:** any health or training value, the user id in the text, an e-mail address, an IP address, the device name,
  a session or token, the coach's or the model's data. Nothing is attached automatically beyond the list above.
- The form says what goes along (`feedback.sends`) and where it goes (`feedback.intro`).

### 3. The screenshot stays on the server; the issue links to it
- **Picked, never captured:** the person takes a screenshot with the phone's buttons (or any image) and picks it from
  the library; the app offers no camera and never grabs its own screen (that would attach health data automatically).
  Both clients reuse the ADR 0029 pipeline: app `PhotoPicker` with `PhotoSource.LIBRARY` only (HEIC converted, ≤ 1280
  px on the long edge, JPEG ~0.8); web `readPhoto` (`lib/photo.ts`) with `accept="image/*"` and **no** `capture`.
  Same request shape and checks as ADR 0029 §5 (`Photos.check`: JPEG/PNG, ≤ 1.5 MB decoded, ≤ 2048 px).
- **Stored on the server, never sent to GitHub.** The backend decodes it in memory and **re-encodes it as JPEG
  (quality 0.85, no metadata: EXIF/GPS dropped)**, stores it in the sender's `feedback` row (§7) and puts a link in the
  issue: `{publicUrl}/settings/feedback/screenshot/{userId}/{id}`. That web page (admin only) shows it.
- **Deleted after 30 days** (§7), and with the user (cascade).
- **Why not in GitHub.** GitHub's issue API accepts no files; the image would have to be committed with the contents API
  (needs `contents: write` on the repo, so a leaked token could push to `main`, which CI publishes and Dockwatch deploys
  to the server; and an image with health data in git history can only be removed by rewriting history), or put in a
  gist (a secret gist is readable by anyone with its URL; needs an account-wide gist permission). The user-attachment
  upload GitHub's web UI uses is not a public API. Server storage keeps the token at `issues: write` only, keeps the
  image off a third party, and makes deletion real.
- **Reading of ADR 0019 §6** ("an admin cannot see another user's data"): a screenshot the person chose to send to the
  admins, after the warning, is a message like the text, not data browsing. The admin route reads **only** a `feedback`
  row, by sender id and its random id from the issue link; there is no list endpoint and no other table is reachable.
  Recorded as ADR 0019 U20.

### 4. GitHub: the token, the call, failures
- **Configuration** (`FeedbackProperties`, `garmincoach.feedback.*`):
  - `github-token` from env `GARMINCOACH_FEEDBACK_GITHUB_TOKEN`: a fine-grained personal access token with access to
    **one** repository and **Issues: Read and write** only (Metadata: read is implied). A secret like the DB password
    (`agent-os/standards/global/secrets.md`): never in a client, a response, a log line, an exception message, the
    database or `toString` (the properties class redacts it). Env only; no `_FILE` variant for now.
  - `github-repo` from `GARMINCOACH_FEEDBACK_GITHUB_REPO`, `owner/name` matching `^[A-Za-z0-9-]+/[A-Za-z0-9._-]+$`;
    no default in the app (`deploy/compose.yml` defaults it to `<owner>/<repo>`).
  - `public-url` from `GARMINCOACH_FEEDBACK_PUBLIC_URL` (compose: `https://${PUBLIC_HOST}`): the base of the screenshot
    link. Unset: screenshots are off (`screenshots: false`), text feedback still works.
  - `api-url` (default `https://api.github.com`; tests point it at WireMock; `http` only for a loopback host),
    `daily-limit` (5), `timeout` (10 s), `label` (`feedback`), `retention-cron` (`0 40 3 * * *`, sync zone).
  - **Available** = token not blank and repo valid. One INFO line at start: `Feedback to GitHub: on (<repo>)` or
    `Feedback to GitHub: off (GARMINCOACH_FEEDBACK_GITHUB_TOKEN is not set)`; an invalid repo is `off` with the reason.
- **The call:** `POST {api-url}/repos/{repo}/issues` through `OutboundHttp.send` (ADR 0021 §6.1: one deadline, no
  redirects, link-local refused), timeout 10 s, reply body limit 1 MB. Headers: `Authorization: Bearer <token>`,
  `Accept: application/vnd.github+json`, `X-GitHub-Api-Version: 2022-11-28`, `User-Agent:`
  `AppVersion.userAgent(version, null)` (`GarminCoach/<version> (self-hosted)`), `Content-Type: application/json`.
  Body `{title, body, labels: ["feedback"]}` (§5). `201` → read `number`. One attempt, no retry (a POST that timed out
  may have created the issue; a retry could duplicate it).
- **Failures:** any other status, a timeout, a network error or a `201` without a numeric `number` is `FAILED` → 502
  `FEEDBACK_FAILED`, nothing kept (§7). Log: one WARN `Feedback to GitHub failed: status <n>` / `: unreachable`; for
  401/403/404 it adds `check GARMINCOACH_FEEDBACK_GITHUB_TOKEN (expired, or no Issues access to <repo>)`. Never the
  token, the text, the username or the user id. A sent issue logs INFO `Feedback sent as issue #<n>` (no user).
- Adapter in `app` (`app/feedback/GitHubIssueClient`) behind a core port `IssueTracker`; GitHub JSON never crosses into
  `core`.

### 5. The issue
- **Title:** `Feedback: ` + the first non-blank line of the text, cut at 72 characters with `…`.
- **Body** (English, fixed; the developer reads it). The text sits in a fenced block whose fence is
  `max(3, longest backtick run in the text + 1)` backticks, so nothing in it renders: no `@mention` notifies anyone, no
  link, image or HTML. The username goes in a code span built the same way.

  ````
  ```text
  <the text as typed>
  ```

  | | |
  |---|---|
  | From | `<username>` |
  | Client | app 0.1.0 (1) / web 3f2a9c1 |
  | Page | `today/herstel` (or —) |
  | Sent | 2026-12-04 14:03 Europe/Amsterdam |
  | Server | 0.1.0 3f2a9c1 |
  | Screenshot | [open in GarminCoach](https://<host>/settings/feedback/screenshot/7/<id>) (admin login; deleted after 30 days) (or none) |

  <sub>Sent with the GarminCoach feedback form. Nothing else is attached automatically.</sub>
  ````
- Label `feedback` (U9 creates it once in the repo).

### 6. REST (logged-in users; ADR 0018 auth, ADR 0002 §6 filter unchanged, no CORS)
- `GET /api/feedback` → `200 {available: boolean, screenshots: boolean, dailyLimit: 5}`. `screenshots` is false when
  `available` is false or `public-url` is unset.
- `POST /api/feedback {text: string, page: string|null, appVersion: string|null, screenshot?: {mimeType:
  "image/jpeg"|"image/png", data: base64}}` → `204` (no body). `page` matches `^[a-z0-9/_-]{1,40}$`, `appVersion`
  `^[A-Za-z0-9._+() -]{1,40}$`; unknown fields are ignored. Body limit 2.5 MB: `/api/feedback` joins
  `RequestBodyLimitFilter.PHOTO_ROUTES` (its answer stays 400 `PHOTO_INVALID`).

| Status | Code | When |
|---|---|---|
| 400 | `INVALID_PARAMETER` | text blank or > 2000, a bad `page` or `appVersion`, a screenshot while `screenshots` is false |
| 400 | `PHOTO_INVALID` | the screenshot fails ADR 0029's checks, or the body is over 2.5 MB |
| 401 / 403 | (existing) | not logged in; `PASSWORD_CHANGE_REQUIRED`; Host/Origin/JSON filter |
| 429 | `FEEDBACK_DAILY_LIMIT` | the user's 6th feedback in their local day |
| 502 | `FEEDBACK_FAILED` | GitHub refused or was unreachable (§4); nothing kept |
| 503 | `FEEDBACK_UNAVAILABLE` | no token or repo on this server |

  Check order: auth, available (503), shape and fields (400), screenshot (400), limit (429), GitHub (502).
- `GET /api/admin/feedback/{userId}/{id}/screenshot` (ADMIN) → `200 image/jpeg` with `Cache-Control: private,
  no-store`, `X-Content-Type-Options: nosniff`, `Content-Disposition: inline`. Errors: 404 `AUTH_DISABLED` (logins
  off), 401, 403 `ADMIN_REQUIRED` (also for a non-admin's own row), 404 `FEEDBACK_SCREENSHOT_NOT_FOUND` (no such user,
  row or screenshot, or purged). The read runs in the sender's user scope (`UserScope.run(userId)`) with `WHERE user_id
  = :userId AND id = :id`; afterwards the request's scope is the admin's again.

### 7. Storage, limit, retention (`V45__feedback.sql`)
- Table `feedback (user_id bigint NOT NULL REFERENCES app_user(id) ON DELETE CASCADE, id uuid NOT NULL, created_at
  timestamptz NOT NULL, issue_number integer, screenshot bytea, PRIMARY KEY (user_id, id))`, index `(user_id,
  created_at)`, `user_isolation` RLS and the grant as V43, **no `user_id` default** (ADR 0019 U19). The **text is not
  stored** (it lives in the issue); the row exists for the daily limit and the screenshot.
- **Order in `FeedbackService.send`:** (1) one transaction: `pg_advisory_xact_lock` on (feedback, user id); count the
  user's rows with `created_at` ≥ the start of their local day (user zone, injected `Clock`); `≥ daily-limit` → 429;
  insert the row (`id` random UUID, `issue_number` NULL, the re-encoded screenshot or NULL); commit. (2) Create the
  issue (no transaction open). (3) `201` → set `issue_number`; any failure → delete the row, 502. A crash between (1)
  and (3) leaves a row without an issue number: it counts for that day and is purged with the rest (accepted).
- **GitHub down: fail with a word, no store-and-retry.** The client keeps the text and the screenshot in memory, so
  "Opnieuw" is one tap later; a server-side queue would add a retry job, a pending state and a second copy of the text
  for a rare case.
- **Retention:** a daily job (`retention-cron`) deletes rows older than 30 days for every `app_user` (disabled users
  too), each user under its own `UserScope`; ids only in logs.
- In-memory only on the clients: the text and the screenshot are never written to device or browser storage (as ADR
  0029 P3), cleared after a 204 and on logout.

### 8. Words (NL / EN; clients copy verbatim)

#### 8.1 Both clients (parsed: web `tests/feedbackWordsParity.test.ts`, app `FeedbackWordsParityTest`)
| key | NL | EN |
|---|---|---|
| feedback.group | Feedback | Feedback |
| feedback.title | Feedback geven | Send feedback |
| feedback.intro | Wat valt je op, wat werkt niet, wat kan beter? Je feedback komt als issue op GitHub bij de maker van OpenCoach. | What stands out, what doesn't work, what could be better? Your feedback arrives as an issue on GitHub for the maker of OpenCoach. |
| feedback.text | Je feedback | Your feedback |
| feedback.counter | {n}/{max} | {n}/{max} |
| feedback.counterSpoken | {n} van {max} tekens | {n} of {max} characters |
| feedback.sends | Meegestuurd: je gebruikersnaam, de pagina waar je was en de versie van de app. Verder alleen wat je hier typt of toevoegt. | Sent along: your username, the page you were on and the app version. Nothing else but what you type or add here. |
| feedback.screenshot.add | Screenshot toevoegen | Add a screenshot |
| feedback.screenshot.remove | Screenshot weghalen | Remove screenshot |
| feedback.screenshot.preparing | Screenshot voorbereiden… | Preparing screenshot… |
| feedback.screenshot.alt | Je screenshot | Your screenshot |
| feedback.screenshot.warning | Een screenshot kan gezondheidsgegevens laten zien. Hij gaat niet naar GitHub: alleen de beheerder van OpenCoach kan hem bekijken, en na 30 dagen wordt hij gewist. | A screenshot can show health data. It does not go to GitHub: only the OpenCoach admin can view it, and it is deleted after 30 days. |
| feedback.send | Versturen | Send |
| feedback.sending | Versturen… | Sending… |
| feedback.sent | Bedankt, je feedback is binnen. | Thanks, your feedback is in. |
| feedback.again | Nog iets sturen | Send something else |
| feedback.error.FEEDBACK_DAILY_LIMIT | Je hebt vandaag al {limit} keer feedback gestuurd. Morgen kan het weer. | You've sent feedback {limit} times today. You can send more tomorrow. |
| feedback.error.FEEDBACK_FAILED | Versturen lukte niet. Je tekst staat er nog; probeer het straks opnieuw. | Sending didn't work. Your text is still here; try again later. |
| feedback.error.FEEDBACK_UNAVAILABLE | Feedback geven staat op deze server niet aan. | Feedback is not turned on for this server. |
| feedback.error.PHOTO_INVALID | Deze afbeelding kan ik niet lezen. Kies een andere. | I can't read this image. Choose another one. |

- Web: `dictionaries[lang].feedback.words` holds exactly these 20 keys; app: `Lang.feedback` (a `FeedbackDict` map,
  like `PhotoDict`) exactly these 20. `{limit}` comes from `GET /api/feedback` `dailyLimit`; `{max}` is 2000.
  `FEEDBACK_FAILED` also covers a network error and any unexpected status; an unreadable pick in the app
  (`PhotoResult.Unreadable`) shows `feedback.error.PHOTO_INVALID`. The app's ⚙ long-press item and the row use
  `feedback.title`.

#### 8.2 Web only: the admin's screenshot page (asserted verbatim by its page test, not by the parity tests)
| web key | NL | EN |
|---|---|---|
| feedback.view.title | Screenshot bij feedback | Feedback screenshot |
| feedback.view.alt | Screenshot bij een feedback-issue | Screenshot attached to a feedback issue |
| feedback.view.gone | Deze screenshot is er niet meer. Screenshots worden na 30 dagen gewist. | This screenshot is gone. Screenshots are deleted after 30 days. |
| feedback.view.adminOnly | Alleen een beheerder kan deze screenshot zien. | Only an admin can view this screenshot. |

Web: `dictionaries[lang].feedback.viewWords`.

### 9. Screens (design D88)

**Instellingen (root), both clients:** `… · Taal · [Beheer] · Feedback · Over`; the Feedback group is one row
"Feedback geven ›" (no value). App: a `GcListSection(header = feedback.group)` with one `GcListItem`; web: a
`Section` with one `Row` (`href="/settings/feedback"`), the Meldingen group's grammar.

**Feedback geven (page; web `/settings/feedback`, app settings page `feedback` / native `settings-feedback`):**
```
‹ Instellingen        Feedback geven
Wat valt je op, wat werkt niet, wat kan beter? Je feedback komt
als issue op GitHub bij de maker van OpenCoach.              (ink2)

Je feedback                                                    (label)
┌──────────────────────────────────────────────┐
│ (multiline, grows, min 5 lines, max 2000)     │
└──────────────────────────────────────────────┘
                                            128/2000   (ink3, right)
[ Screenshot toevoegen ]                         (secondary button)
Een screenshot kan gezondheidsgegevens laten zien. Hij gaat niet
naar GitHub: alleen de beheerder … na 30 dagen wordt hij gewist.  (ink2, always shown under the picker)
Meegestuurd: je gebruikersnaam, de pagina waar je was en de
versie van de app. Verder alleen wat je hier typt of toevoegt.    (ink3, footnote)

[ Versturen ]                                    (primary, full width)
```
- The counter is visible always; its spoken form is `feedback.counterSpoken`, announced politely only when the text
  passes 1900 and at 2000; input stops at 2000 (`maxLength`), never truncates a paste silently: a paste that would go
  over is cut at 2000 and the counter shows 2000/2000.
- **Screenshot picked:** a thumbnail (max 96 pt/px tall, `feedback.screenshot.alt`) with the text button
  `feedback.screenshot.remove` in place of the add button; the warning stays under it. While preparing:
  `feedback.screenshot.preparing` (the button disabled). When `screenshots` is false: no button, no warning.
- **Versturen** is disabled while the trimmed text is empty or a send runs; while sending its label is
  `feedback.sending` and the field and picker are read-only.
- **Sent:** the form is replaced by one line `feedback.sent` (heading-weight, focus moves to it, announced) and a
  secondary button `feedback.again` that clears and shows an empty form. App: Back/Klaar still leave the sheet.
- **Errors:** one line under Versturen in the error style (`role="alert"` / live region assertive), the form keeps
  the text and the screenshot: 429 `feedback.error.FEEDBACK_DAILY_LIMIT` (with `{limit}`), 502 and any other failure
  `FEEDBACK_FAILED`, 503 `FEEDBACK_UNAVAILABLE` (also hides the group on the next root read), 400 `PHOTO_INVALID`
  (the screenshot is removed). Typing again clears the line.
- AX5 / 200 % at 320 CSS px: everything wraps, no fixed heights, no horizontal scroll; targets ≥ 44.

**App ⚙ long press:** the context menu holds one item, "Feedback geven" (only when available), opening the settings
sheet on the feedback page (`present(.settings("feedback"))`); Back returns to the settings root.

**Web admin page `/settings/feedback/screenshot/[user]/[id]`:** `PageHeader` `feedback.view.title` (back to
Instellingen); the page fetches the image as a blob (same-origin, so the `SameSite=Strict` session cookie goes along
even when the person arrived from a link on github.com) and shows it at most the content width, `alt`
`feedback.view.alt`; 404 → `feedback.view.gone`; 403 → `feedback.view.adminOnly`; 401 → the existing login redirect and
back. No app counterpart (the admin opens the link from GitHub in a browser).

### 10. Deploy
- `deploy/compose.yml`, backend environment:
  `GARMINCOACH_FEEDBACK_GITHUB_TOKEN: ${GARMINCOACH_FEEDBACK_GITHUB_TOKEN:-}`,
  `GARMINCOACH_FEEDBACK_GITHUB_REPO: ${GARMINCOACH_FEEDBACK_GITHUB_REPO:-<owner>/<repo>}`,
  `GARMINCOACH_FEEDBACK_PUBLIC_URL: https://${PUBLIC_HOST}`. `deploy/server.env.example` gains the commented token
  line. Root `docker-compose.yml` passes nothing (feedback off locally and in the stub stack).
- Build SHA: `frontend.yml` and `backend.yml` pass `BUILD_SHA=${{ github.sha }}` as a build arg; the frontend
  Dockerfile sets `NEXT_PUBLIC_BUILD_SHA` before `npm run build`; the backend runtime image sets
  `GARMINCOACH_BUILD_SHA`. Unset locally (`dev`).
- `deploy/README.md` section "Feedback as a GitHub issue (once)" with the owner's steps (backlog plan U9; text in
  `docs/design/v4/batch7.md` "Deploy"). The deploy must not break before the step is done: without a token the
  feature is off and the entry hidden.

### 11. Review rulings (lead, 2026-12-04, security review of batch 7)

1. *§5 amended.* Every value in the issue table that a sender controls is a code span, the Client cell included
   (`web 1a2b3c4`), so no value renders as a link. In the title, an `@` or `#` directly before a letter or digit gets a
   zero-width space after it, so the title mentions and references nothing; the title stays "Feedback: " + the first
   line, cut at 72 code points with "…" (a surrogate pair is never split).
2. *§6 amended.* An unreadable JSON body answers 400 `INVALID_FORMAT` before the 503 (Spring reads the body first).
   The Next proxy forwards `cache-control`, `x-content-type-options` and `content-disposition`, so the admin screenshot's
   `private, no-store` and `nosniff` reach the browser on the deployed path.
3. *§4/§7.* The transaction uses the existing core port `TransactionRunner`; no second port. The daily limit is proven
   under concurrency (two sends at limit − 1 at once: one 204, one 429, five rows). The repo name rejects a name of dots
   only; `public-url` must be an absolute https URL (else screenshots are off with a reason at start). The re-encode
   takes only a checked image.
4. *§1 web.* The remembered page is kept only when it matches `^/[a-z0-9_-]{0,39}$` (else no page is sent), so a
   mistyped URL never blocks a send. The admin screenshot page checks the ids (digits, UUID) before it fetches.
5. *§7 + §9, app review.* Leaving the form, in any way (Weggooien, Annuleren on a clean form, Klaar or back after a
   204), clears the text, the screenshot, the sent state and the error: the draft lives only while the form is open (an
   error keeps it for a retry on the open page). A screenshot is attached only while the info allows screenshots; when
   it stops allowing them the attached one is dropped. The app sends its version only when it matches §6's pattern,
   else no version. The ⚙ long-press item follows the live info (observed, not read once). The field and the store
   cap at the same 2000 UTF-16 units, so the field never shows text that is not sent.

### 12. A screenshot in the app offers feedback (lead, 2026-12-07; owner: "The feedback should be recognized in the app when a screenshot is taken in the app", and chose "already attached" over "pick it yourself")
Amends §3 "Picked, never captured" and the rejected "automatic screen capture": the app may keep its own picture of
the screen, but **only at the moment the person takes a screenshot with the phone's buttons, and it is attached only
after the person taps "Feedback geven"**. Nothing leaves the phone before Versturen. The form shows the thumbnail and
the health-data warning as in §9, and the person can still remove it.

1. **Trigger (app only; the web cannot see a screenshot).** iOS `UIApplication.userDidTakeScreenshotNotification`
   counts only while all of these hold:
   - someone is logged in and past onboarding;
   - the feedback store says `available && screenshots`;
   - the feedback form is not the screen on top;
   - the screen shows no secret: *Tweede stap* with its key and recovery codes (`settings-second-step`, #47; ADR 0049 §3.6) never offers its
     screenshot. A page that shows a secret joins that list (`ScreenshotRules.counts`).

   Otherwise it is ignored: no capture, no bar.
2. **Capture.** On the notification the shell draws the key window
   (`UIGraphicsImageRenderer` + `drawHierarchy(in:afterScreenUpdates: false)`), before the bar appears, so the bar is
   never in the picture. It goes through the ADR 0029 pipeline (≤ 1280 px on the long edge, JPEG ~0.8) to a
   `PhotoAttachment`.
   - Memory only, in the Kotlin feedback store (`FeedbackStore.offerCapture`): never written to disk, Photos or settings (§7).
   - The page goes with it: the route key of the screen in the picture, by the §1 rules (the sheet's top route when a
     sheet is open).
3. **The bar.** A small bar at the bottom, above the tab bar and above an open sheet. It holds:
   - the line `feedback.capture.prompt`;
   - a secondary button `feedback.capture.notNow`;
   - a primary button `feedback.title`.

   It is announced politely to VoiceOver.

   It goes after 8 seconds, or not at all while VoiceOver runs; it also goes on "Niet nu", when the app goes to the
   background, and on logout. When it goes, the capture is dropped. A new screenshot while the bar shows replaces the
   capture. Targets ≥ 44 pt; AX5 wraps, with no fixed height.
4. **"Feedback geven"** opens the feedback form (the settings sheet's `feedback` page, as the ⚙ long press does) with
   that page as `page` and the capture attached as the form's screenshot. Back and Klaar return to where the person was;
   leaving the form clears it as §11.5 says.

   If the info stops allowing screenshots before the tap, the capture is dropped and the bar goes (§11.5).
5. **Words (app only; asserted by their own test, not by the §8.1 parity tests).**

   | key | NL | EN |
   |---|---|---|
   | feedback.capture.prompt | Feedback geven met deze screenshot? | Send feedback with this screenshot? |
   | feedback.capture.notNow | Niet nu | Not now |
6. **Not in this ruling:** a setting to turn the bar off (add it when the owner asks), and the web.
7. **Build rulings (lead, 2026-12-07).**
   - With a sheet open, the form is pushed on that sheet's stack, and Back returns to the sheet's page.
   - With no sheet open, it opens as the ⚙ long press does (§9). Back goes to the Instellingen root, and closing the
     sheet returns to the page.
   - While the entry editor (`foodEdit`) or the opt-in sheet is up, or while a sheet is closing, a screenshot is
     ignored. Those sheets have no stack to push the form on.
   - The bar is SwiftUI in its own pass-through window above the app window, so it also sits above sheets.
   - `FormRegistry` became a stack, so the form under the pushed feedback form keeps a working Opslaan after Back.
8. **Review rulings (lead, 2026-12-07).**
   - "Feedback geven" checks the screen again. If the screen is now one §12.1 or §12.7 ignores, or the feedback form is
     already open, the capture is dropped, the bar goes and nothing opens.
   - The offer is dropped when the feedback form opens by any other route (Instellingen, the ⚙ long press), and when a
     confirmation dialog appears. The bar never covers a dialog.
   - When an encode finishes after the app has left the foreground, or after the screen became one that is ignored,
     no offer is made.
   - Closing a sheet that holds the feedback form, by swipe or otherwise, counts as leaving the form (§11.5): the draft
     is cleared, the sent state too. A dirty feedback form blocks the swipe on every sheet, as other dirty forms do.
   - The bar's buttons are ≥ 44 pt tap targets. Its announcement waits for VoiceOver's current speech.
   - Only the bar's own frame takes touches.

## Consequences
- Invited users can report problems from inside the app; the owner gets them as labelled issues with the page and
  version, and the sender's username.
- One new outbound integration with a write token (issues only, one repo). One new table with a 30-day image store and
  an admin-only read route; text stays out of the database.
- A GitHub outage loses nothing the person typed (the form keeps it), but nothing is queued.

## Rejected
- Screenshot via the contents API, a gist or GitHub's upload endpoint (§3).
- Store-and-retry (§7).
- A third global header button on the web; an automatic screen capture in the app (§12 allows a capture only at the
  person's own screenshot, attached only after their tap).
- A per-user GitHub identity or showing the issue link to the sender (the repo is private; they could not open it).

## Verification
Backend: core `FeedbackServiceTest` (fakes); app WireMock `GitHubIssueClientTest`, Testcontainers
`FeedbackEndToEndTest`, `FeedbackAdminScreenshotTest`, `FeedbackRetentionTest`, `FeedbackPropertiesTest`,
`CrossUserIsolationTest` + `DataTables`; never the real GitHub API. Clients: the parity tests, the form and store
tests, snapshots, the web page test. Owner: U9 (token, label, a real test issue).
