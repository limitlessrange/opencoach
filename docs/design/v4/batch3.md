# Backlog batch 3 brief: the coach reads the feel, the due spot, the activity poll, the one-voice count

- Status: **binding brief** (architect, 2026-12-03). Backlog plan §4 batch 3: N5, N6, N7, B12. N12 + N10 (simulator
  runs of `TodayRedesignUITests` and the weigh-day screens) need no ruling and go with the app check below.
- Rulings (the source; this file only lists who does what):
  - **N5** the coach reads the feel: ADR 0021 **R42**, ADR 0025 **A22**, ADR 0031 **A10**.
  - **N6** the due spot under the feel block: `docs/design/v4/notifications.md` **§3.1**, decision **D82**, ADR 0031
    **A11**.
  - **N7** the activity poll: ADR 0001 **§8 A1**, ADR 0031 **A9** (+ its Consequences line).
  - **B12** one voice on Vandaag, measured first: ADR 0021 **R43**.
- **REST:** no change. **Schema:** one migration, `V39__one_voice_check.sql` (B12); batch 4 starts at V40.
- **Words:** one changed row, ADR 0021 §10 `optin.sends` (R42.5). No new key anywhere; N6 reuses Vandaag's spot-row
  words. Until both clients copy the row, `PlanWordsParityTest` (app) and `weekWordsParity.test.tsx` (web) fail on this
  branch: each client's words commit turns its test green.

| Key | NL | EN |
|---|---|---|
| optin.sends (old) | je herstel, hoe je je voelde, je trainingen, je gewicht, … | your recovery, how you felt, your training, your weight, … |
| optin.sends (new) | je herstel, hoe je je voelde, je trainingen en hoe ze gingen (goed of zwaar, zonder je notities), je gewicht, … | your recovery, how you felt, your training and how it went (well or tough, not your notes), your weight, … |

(The full row is in ADR 0021 §10; only the part after "je trainingen" / "your training" up to "je gewicht" / "your
weight" changes.)

## Order and parallelism

The three builders are independent: no client needs the backend changes (N5 is server-side plus one word row; N6 reads
the existing `/api/status`; N7 and B12 have no client part). Run backend, app and web in parallel, each in its own
worktree. Backend inside its brief: N5, then N7, then B12 (each its own commit).

## Backend (`backend/`, backend-implementer)

**N5 (ADR 0021 R42, ADR 0025 A22).**
1. `core/.../port/Notifications.kt:78` `ActivityFeelRepository`: add `feels(userId, activityIds: Collection<Long>):
   Map<Long, Feel>`; implement in `app/.../persistence/JdbcNotificationRepositories.kt:207` (one `IN (:ids)` query,
   empty ids = no query); fake in `core/src/test/.../notify/NotificationFakes.kt`.
2. `core/.../planner/CoachContext.kt:36` `HistoryActivity` + `feel: Feel? = null`; `toMap` (`:82`) writes `"feel"` only
   when set.
3. `core/.../planner/PlannerContexts.kt:28` optional `feels: ActivityFeelRepository? = null`; `context` (`:94-96`)
   reads the feels of the 14-day activities once and fills `HistoryActivity.feel`. Wire in
   `app/.../config/CoachConfiguration.kt:279`.
4. `core/.../planner/CoachReads.kt:152-165` `activities` rows + `"feel"` (same rule); `ServiceCoachReads` gets the
   repository (`CoachConfiguration.kt:224`). Tool description `ChatTools.kt:769` per R42.2.
5. `core/.../planner/PlannerPrompts.kt`: `FEEL_RULE` (text in R42.4) next to `SPORT_BUSY`; append it in the chat
   system prompt (`CoachChatService.kt:607`), the draft prompt (`PlannerPrompts.kt:66`), `adjustSystem` (`:126`) and
   `DailyNotePrompts` (`DailyNoteService.kt:210`).
6. The note is never read for the model: `feels` returns the label only.
7. Tests: the R42.7 list, incl. the `DataMinimisationEndToEndTest` case.

**N7 (ADR 0001 A1, ADR 0031 A9).**
1. `core/.../sync/SyncSettings.kt` + `app/.../config/GarminCoachProperties.kt:33` `SyncProperties.activityPoll`
   (`enabled`, `interval`, `from`, `until`, `maxEnrichments`; validation per A1.8); `application.yml` under
   `garmincoach.sync` with the defaults written out.
2. `core/.../sync/SyncService.kt`: `pollActivities(userId)` (lock `tryLock`, `[today − 1, today]` through the activity
   syncer's paging, enrich ≤ `maxEnrichments`, no `sync_run`/`sync_state`) and `pollActivitiesIfDue(userId)` (A1.3);
   an outcome type with `HELD`, `FAILED(rateLimited)`, `DONE(inserted)`. Rename `refreshPausedUntil` (`:147`) to the
   shared `lightCallsPausedUntil` and set it on a 429 in a poll, a refresh, or a run that ends `RATE_LIMITED`. Record
   each user's last completed full run for the due rule.
3. `core/.../port/Repositories.kt:72` `upsertSummaries` returns the inserted ids (or a count of inserts); its JDBC
   adapter uses `RETURNING activity_id, (xmax = 0)`. Existing callers ignore it.
4. `app/.../scheduling/SyncScheduler.kt:214` `snapshotRun`: after each user's snapshot check, the poll; a rate limit in
   either ends the tick; after a poll with inserted ids, `coach.afterSync(userId)` then `notifications.afterSync(userId)`
   (as `runFor`, `:160-167`). Do not configure a scheduler pool size.
5. Tests: the A1.10 list (core with fakes; app scheduler tests; one WireMock end-to-end T1 test).

**B12 (ADR 0021 R43).**
1. `V39__one_voice_check.sql` (R43.3). `WeekPlanRepository.markOneVoice` (`core/.../port/PlannerPorts.kt:43`) and its
   JDBC adapter (`app/.../persistence/JdbcWeekPlanRepository.kt`); `Proposal` need not expose the column.
2. Core `OneVoice.judge` (R43.1) and the call in `AdjustService.run` after the expiry pass (`AdjustService.kt:65-69`),
   only when `oneVoiceCheck` is on; the INFO line of R43.4 when a disagreement is newly set.
3. `app/.../config/CoachProperties.kt` `oneVoiceCheck: Boolean = false`; `application.yml`
   `garmincoach.coach.one-voice-check: ${GARMINCOACH_ONE_VOICE_CHECK:false}`; pass it into `AdjustService`.
4. Tests: the R43.9 list.

**Acceptance (backend).** `cd backend && ./gradlew build test --rerun --console=plain` green, counts from
`*/build/test-results/{test,scenarioTest}/*.xml`; every named test above exists and ran; no Garmin call from tests
(WireMock only); no key, token, date or note in any new log line (poll and refresh lines may carry the internal user
id like every scheduler line; the one-voice lines only the kind and the trigger: ADR 0001 A1.11.4);
`allWarningsAsErrors` untouched.

## App (`mobile/`, mobile-implementer)

1. **N5 words.** `shared/.../i18n/PlanDict.kt:155` (NL) and `:452` (EN) `optin.sends` = the ADR 0021 §10 row.
   `PlanWordsParityTest` green.
2. **N6 (notifications.md §3.1).**
   - `shared/.../text/NotifyText.kt`: `dueSpots(status, workoutDate): List<Spot>` (rules 1 and 2: not answered today,
     `since` before `status.date`, workout date today or yesterday) with commonTest unit tests.
   - Lift `SpotRows` out of `ui/.../screens/today/TodayScreen.kt:741` into a shared composable with a `newSpot: (() ->
     Unit)?` (null = no "Er doet iets pijn" row); Vandaag passes its handler (unchanged look, snapshots unchanged).
   - `ui/.../screens/workouts/FeelBlock.kt:70`: under the block in `Ask` and `Saved` (not while editing), the rows for
     `dueSpots(todayStatus, workoutDate)`, read from the Today store (`shared/.../state/Stores.kt:63`; load when absent).
   - `ui/.../App.kt:214` `openKey`: door `spot:<part>` that pushes `SpotPage` (as Vandaag's `TodaySub.Spot`,
     `TodayScreen.kt:244`) over the current tab; Back returns to the workout detail. A row tap opens that door.
   - Tests: the §3.1 rule 8 list (ui jvmTest), plus an AX5 snapshot of a workout with a due spot; re-render and review
     the Vandaag snapshots (they must not change).
3. **N12 + N10 (from batch 1).** Run `TodayRedesignUITests` on a simulator and fix what fails; check the weigh-day
   screens (Week "Wegen · 's ochtends", "✓ gewogen") on a simulator. Use the device tools; record the result in the
   hand-back.
4. **Acceptance (app).** `cd mobile && ./gradlew build --rerun-tasks --console=plain -Dorg.gradle.jvmargs=-Xmx6g`
   green (iOS targets included); the simulator runs of item 3 done and reported.

## Web (`frontend/`, frontend-implementer)

1. **N5 words.** `lib/i18n/nl/week.ts:141` and `lib/i18n/en/week.ts:141` `optin.sends` = the ADR 0021 §10 row.
   `tests/weekWordsParity.test.tsx` green.
2. **N6 (notifications.md §3.1).**
   - `components/status/Answers.tsx:102` `SpotRows` gets `withNew?: boolean` (default true); Vandaag unchanged.
   - `components/workouts/FeelBlock.tsx` / `WorkoutDetailView.tsx:108`: under the block in A and B (not in C), for a
     workout of today or yesterday, `getStatus()` (`lib/api.ts:1433`) on mount and on window focus, then
     `<SpotRows spots={due} withNew={false} />`; a failed read renders nothing. The due filter is a pure helper in
     `lib/` with unit tests (rules 1 and 2).
   - Tests: the §3.1 rule 8 list (Vitest), and 200 % at 320 CSS px without horizontal scroll.
3. **Acceptance (web).** `cd frontend && npm run lint && npm run typecheck && npm test && npm run build` green.

## Design review

N6 is a visual change in both clients: `ui-ux-designer` reviews the screenshots (app snapshot with a due spot under A
and under B, AX5; web 390 and 200 %) before the leads merge.

## Architect at integration

- `deploy/compose.yml`, backend `environment`: `GARMINCOACH_ONE_VOICE_CHECK: ${GARMINCOACH_ONE_VOICE_CHECK:-false}`.
- `deploy/README.md`, a section after "Day to day" (verbatim):

  > **One-voice check (temporary, backlog B12).** Counts the days on which Vandaag's verdict and an open coach card
  > disagree; it logs and stores only codes and counts. Turn on: add `GARMINCOACH_ONE_VOICE_CHECK=true` to
  > `backend.env`, then `docker compose --env-file backend.env up -d`. After 14 days, read the count:
  > `docker compose --env-file backend.env exec -T postgres psql -U garmincoach -d garmincoach -c "SELECT p.one_voice,
  > p.trigger_id, count(DISTINCT (p.user_id, w.plan_date)) AS days FROM coach_proposal p JOIN planned_workout w ON
  > w.user_id = p.user_id AND w.id = p.workout_id WHERE p.one_voice IS NOT NULL GROUP BY 1, 2 ORDER BY 1, 2"`. Send the
  > output to the lead, then set the line back to `false` and run `up -d` again.

- `docs/user-tests/2026-12-02-backlog-plan.md` §5 status; `docs/next-levels.md` (the faster poll and the coach reading
  the feel leave "later"); the retro.

## Owner (user-side)

**U8 (B12):** the one-voice check for 14 days of real use, as the README section above; then report the output. The
lead decides per R43.7: any disagreeing day → the "Waarom" line becomes a new item (design first); none → B12 closes.

## Acceptance per item

- **N5:** a chat request, a daily-note request and a draft request in `DataMinimisationEndToEndTest` contain the feel
  label of a workout with a stored feel and never its note text; the opt-in shows the new `optin.sends` in both
  clients.
- **N6:** a workout of today with a stored feel and a due knee shows "Knie · dag N · …" under the block in both clients;
  the tap opens the knee's spot page and Back returns; no "Er doet iets pijn" there; Vandaag unchanged.
- **N7:** in the end-to-end test a workout that appears in the activity search gets its T1 push on the next due tick,
  with no new `sync_run` row; outside 06:00-23:00 no poll call is made.
- **B12:** with `GARMINCOACH_ONE_VOICE_CHECK` unset nothing is judged, stored or logged; with it on, a GO day with an
  open "make it easier" card for today's session stores `EASIER_THAN_CALL` once and logs one line with only the kind
  and the trigger.
