# ADR 0027: The daily coach note on Vandaag

Status: accepted (lead, 2026-11-30)
Builds on: ADR 0021 (coach, model port, R37–R40), ADR 0024 §4.2 step 2, ADR 0025 (coach as hub, A10.7 time of day),
ADR 0023 §9 (sport in the calendar).
Amended by: ADR 0051 H21 (step 2, #333): with "Hulp bij plannen" on, the Sunday week message takes the place of that evening's note.

## Context
The user (2026-11-30) asked for a more prominent coach as the heart of the application, and chose both steps in this
order: step 1 (the Coach tab, ADR 0024 §4.2) is done; step 2 is a short note from the coach at the top
of Vandaag, so opening the app shows the coach's view of the day first. The same day the user asked that the coach knows
the time of day and reflects on the day in the evening (ADR 0025 A10.7).

## Decision

### 1. What the note is
A short note (at most 3 sentences, at most 320 characters) written by the person's own language model from the coach
context (the same `CoachContext` the chat gets: today's call, sleep/readiness, load, today's plan, busy spans with
sport, food so far against the target, recent check-in, open spots, focuses that are due, fixed meals). It is written
for the part of the day (`PartOfDay`, ADR 0025 A10.7):
- MORNING: what today asks for (the call in plain words, the planned session or the calendar sport, one thing to watch).
- AFTERNOON: how the day is going so far (food against target, a session still to come), one nudge.
- EVENING: a short look back on today (done or skipped, food, the calendar sport), and one thing for tomorrow.
- NIGHT (00:00–04:59): no new note; the EVENING note of the previous date is not shown either (the card is hidden).
It never claims that something was changed, saved or prepared (no cards, no tools), never invents numbers (only what
the context holds), never gives medical advice beyond ADR 0026's "see a professional" rule, and uses the profile
language.

### 2. When it is written (cost and latency)
- At most one note per (user, date, part of day): three per day at most. Stored in `coach_daily_note`.
- `GET /api/coach/note` returns the stored note for the current (date, part of day) when it exists. When it does not
  and the coach is enabled and its model AVAILABLE, the server starts writing it on the coach executor (never in the
  request thread) and answers `{"status": "WRITING"}`; the client re-reads once after 6 s and otherwise on its normal
  refresh (Loader, 30 s staleness). Two concurrent GETs start one generation (advisory lock per user, its own namespace
  27e9).
- A failed or refused generation (model error, empty, over 320 characters after trim, a claim of a change per the
  existing first-person claim check `ChatPrompts.claimsChange`) stores a FAILED marker for that (date, part of day):
  no retry storm; the next part of the day tries again. The card is hidden.
- Model call: new `ModelPurpose.DAILY_NOTE`, short thinking (joins `SHORT_THINKING`), no tools, the main model with the
  backup per `ResilientLanguageModel` (R39), budget 20 s. Not a chat message, not counted toward the daily chat limit.
- Coach disabled, no consent, model not AVAILABLE, or NIGHT → `{"status": "NONE"}` without a model call.

### 3. REST contract
`GET /api/coach/note` (auth as the other coach endpoints; RLS):
- `200 {"status": "READY", "date": "2026-11-30", "partOfDay": "EVENING", "text": "...", "writtenAt": "...Z"}`, and
  `"feelAsk": {"activityId": 7101}` while the note asks how that workout went and nobody has answered (N8)
- `200 {"status": "WRITING", "date": ..., "partOfDay": ...}`
- `200 {"status": "NONE"}` (coach off, unavailable, NIGHT, or this part of the day FAILED)
No query parameters (the server's clock and sync zone decide the date and the part of the day).

### 4. Schema
`V31__coach_daily_note.sql` (V30 is ADR 0023 §9): `coach_daily_note (user_id bigint NOT NULL REFERENCES app_user (id)
ON DELETE CASCADE, note_date date NOT NULL, part_of_day text NOT NULL CHECK (part_of_day IN ('MORNING', 'AFTERNOON',
'EVENING')), status text NOT NULL CHECK (status IN ('READY', 'FAILED')), text text NULL, written_at timestamptz NOT
NULL, PRIMARY KEY (user_id, note_date, part_of_day), CHECK ((status = 'READY') = (text IS NOT NULL)))`; RLS policy and
grants like the other coach tables; in `ALL_DATA_TABLES` and `CrossUserIsolationTest`. Rows older than 14 days are
deleted when a new note is written (retention).

### 5. The chat knows the note
The chat system prompt (`ChatPrompts.system`) gets the latest READY note of today, when there is one: "This is the note
you showed on Vandaag at {time}: …" so a reply from the person ("hoezo rustig aan?") makes sense in the Coach tab.

### 6. App (Vandaag)
- A card at the TOP of Vandaag, above the readiness verdict, only while the status is READY: eyebrow `note.title`, the
  text (body style, full width, no truncation), a quiet text button `note.reply` that switches to the Coach tab and
  focuses the composer (the same door as the Vandaag coach line). No spinner while WRITING (the card appears when it is
  ready; Vandaag never jumps while the person reads: nothing changes while scrolled down, and what a load brought
  meanwhile shows once the page is back at the top: N9).
- Accessibility: the card is one element reading "{note.title}: {text}", with the `note.reply` action.
- `TodayFoldTest` is updated: with a 3-line note, the readiness verdict and the prompt slot's Primary still sit above
  the tab bar on iPhone 17; on iPhone SE the verdict may move below the fold (accepted: the note is the coach's view of
  the same day).
- Refresh: a new refresh token `note`; a check-in saved, a food entry, a workout done or an action card accepted do NOT
  rewrite the note (cost); the next part of the day does. Amended by N3 (a chat message after the note) and N4 (a Garmin
  activity of the note's date, or its feel, stored after the note): those make it stale; a workout's plan status tap
  still does not.
- **N7 (owner 2026-12-08, decision O2 "verdict first, always"; lead ruling on the V5-2 review).** This replaces "at the
  TOP of Vandaag, above the readiness verdict" and the fold bullet above:
  - **Position.**
    - On a phone (app and web), the note card sits **below the Even checken card**.
    - On a wide layout (two columns, `docs/design/v5/system.md` §14), it is the **first item of the right column**.
  - **Why.** The verdict is the product's first read. In the V5-2 mock, a 3-line note above the check-in pushed the
    Primary to 769 pt against a 667 pt budget on the iPhone 17.
  - **What stays.**
    - The card content, accessibility, the no-jump insertion rule and the refresh rules are unchanged.
    - `TodayFoldTest` no longer counts the note above the fold. The verdict and the check-in Primary stay above it with
      a note present.
    - The iPhone SE exception for the verdict no longer applies.
  - **Web.** It follows the same position.

### 7. Web
Follows with the rest of the web IA work (ADR 0024 §5); the endpoint is shared.

### 8. Words (lead, 2026-11-30; app copies verbatim + parity test)

| Key | NL | EN |
|---|---|---|
| note.title | Van je coach | From your coach |
| note.reply | Reageer | Reply |

### 9. Stub
The stub model (`FakeLanguageModel`) answers `DAILY_NOTE` with a fixed synthetic note per part of day, so the stub
stack and the app's UI tests show the card.

## Consequences
- Opening the app shows the coach first, three model calls per day at most per user.
- A note can be a few hours old within its part of the day (accepted; the chat is always current).
- The web shows no note until it follows the app's IA.

## Rulings
- **N3 (lead, 2026-12-01; the user reported telling the coach about other plans for today, which the note did not take into account):**
  the note follows the conversation. (a) The note's model input gets today's conversation: the messages of today
  (user and coach, oldest first, newest kept when trimming, at most 12 messages and 3000 characters), framed as "what
  the person told you today; it overrides the plan and the calendar where they differ". (b) A READY note is stale when
  the person sent a chat message after its `written_at` (same date). A GET for a stale note rewrites it (same rules as
  a first write: executor, in-flight set, advisory lock, validation, 20 s) and answers WRITING meanwhile, so the card
  never shows advice the person already contradicted. The rewrite replaces the row for that (date, part of day);
  a failed rewrite stores FAILED (card hidden; the next chat message makes it stale again and allows one more try).
  (c) Cost bound: at most one rewrite per 10 minutes per (user, date, part of day): within 10 minutes of `written_at`
  a stale note is still served as READY. No schema change (`written_at` carries it). The section 2 "at most one note
  per part of the day" becomes "one row per part of the day, rewritten after the person talks to the coach".
- **N1 (backend hand-back, 2026-11-30):** "one generation per user" is an in-process in-flight set keyed by (user, date,
  part of day) so a second GET starts nothing, a re-check of the stored row when the queued task runs, and at write time
  `pg_advisory_xact_lock(27e9 + userId)` with insert-if-absent (a DB lock is never held across the model call). The
  coach being off or its model unavailable answers NONE even when a READY note is stored. Any exception while building
  the context or calling the model stores FAILED (no retry within that part of the day). "At most 3 sentences" is a
  prompt rule only; length and the claim check are validated. Only a reply that ended normally (`ModelStop.END`) is
  kept: a truncated reply (LENGTH) is FAILED (review, 2026-11-30).
- **N2 (app hand-back, 2026-11-30):** on iPhone SE the note, date and verdict stair stay above the tab bar while the
  plan, readouts and prompt slot move below the fold (measured: note 118–272 pt, tab bar at 584 pt). Accepted: the note
  is the coach's view of the same day and the Coach tab is always one tap away. iPhone 17 keeps everything above the
  fold. A failed re-read while a card is shown removes it (at the top only); the card changes only while scrolled to 0.
- **N4 (architect, 2026-12-04; backlog B25, owner's report that the coach did not take a morning run into
  account, or at least said nothing about it; amends N3 and §6):** the note follows the workouts that arrive during
  the day. Observed: the MORNING note at 10:14 read "Vandaag staat er geen training op de planning…" although the owner
  had run that morning. Cause, read in the code: the note was written before the run reached the server (the activity
  poll runs every 20 minutes, ADR 0001 A1, after Garmin's own upload delay) and N3 makes a note stale only after a chat
  message, so the morning note stayed as it was. The context did hold today's activities (`PlannerContexts.context`
  reads up to the start of tomorrow, `PlannerContexts.kt:95-105`), but only by ISO date, and the instruction never asked
  the model to mention a workout already done.
  (a) **Staleness.** A stored note (READY or FAILED) is also stale when an activity **of its date** reached the server
  after its `written_at`, or the person stored or changed the **feel** (ADR 0031 §6) of such an activity after it. "Of
  its date" = the local start date, `start_time_local`, else `start_time` in the sync zone (the history's own rule,
  `PlannerContexts.kt:97`). "Reached the server" = the new column `activity.first_synced_at`, written on INSERT only.
  Rejected: the activity's start time (the owner's run started about 07:00, before the 10:14 note: only the arrival
  shows that it is news to the note); `summary_synced_at` (every 20-minute poll refreshes it for rows it already knows,
  so the note would go stale every interval); a hook in the poll that marks the note stale (a sync → planner
  dependency, a stale flag on `coach_daily_note`, and it misses the full sync and the feel). The feel's time is
  `activity_feel.updated_at` (V36).
  (b) **Cost bound unchanged.** N3 (c)'s one rewrite per 10 minutes per (user, date, part of day) covers all causes
  together. Order of the check in `DailyNoteService.stale` (`DailyNoteService.kt:93-98`): the interval (no query), then
  the chat message (N3), then the activity change (one query); the first hit decides. The rest of N3 (b) holds: the
  rewrite runs on the executor, the GET answers WRITING meanwhile, the `seen` guard, FAILED over the old note, and a
  failed rewrite is tried once more only after a new cause (message, arrival or feel) and 10 minutes.
  (c) **Schema** `V44__activity_first_synced_at.sql`: `ALTER TABLE activity ADD COLUMN first_synced_at timestamptz;`.
  No backfill (as V9: an existing row's first arrival is unknowable, and a re-sync must never invent one); NULL never
  makes a note stale. `JdbcActivityRepository.upsertSummaries` (`JdbcActivityRepository.kt:33-85`) writes it in the
  INSERT with the same `syncedAt` and leaves it out of DO UPDATE. No index (one user's rows of one day; the query
  filters on `user_id` first). RLS and grants unchanged (a column of an existing table).
  (d) **Port.** `WorkoutQueries.latestChangeOn(userId, date: LocalDate, from: Instant, toExclusive: Instant): Instant?`
  = the latest of `a.first_synced_at` and `f.updated_at` over the user's activities of local `date` (`[from,
  toExclusive)` is that date in the sync zone, used for rows without `start_time_local`); null when there is none. One
  statement: `SELECT max(GREATEST(a.first_synced_at, f.updated_at)) FROM activity a LEFT JOIN activity_feel f ON
  f.user_id = a.user_id AND f.activity_id = a.activity_id WHERE a.user_id = :userId AND (a.start_time_local::date =
  :date OR (a.start_time_local IS NULL AND a.start_time >= :from AND a.start_time < :to))` (`GREATEST` skips NULLs).
  `DailyNoteService` gets `workouts: WorkoutQueries` in its constructor after `messages`
  (`CoachConfiguration.kt:198-211`).
  (e) **Context.** Each `history.last14Days` entry gains `"relative": "today" | "yesterday"` for those two dates
  (`DayWords.relative`, as the calendar days have it since ADR 0025 A21.1), so the model does not have to compare ISO
  dates. The context is shared: the chat, the draft and adjust see it too (ADR 0021 §2 records it). Data minimisation
  unchanged: no new fact leaves the server (`relative` is derived from the date already sent; no start time, distance or
  activity name is added), and `first_synced_at` never leaves it.
  (f) **Prompt.** New `DailyNotePrompts.TODAY_DONE_RULE` (to the model, English, verbatim): "An activity in
  history.last14Days with \"relative\": \"today\" is a workout the person already did today: mention it (its kind in
  plain words and its minutes, and how it went when it has a feel), and never say that today has no training or that
  nothing is planned as if it had not happened. A planned session still to come today stays planned." It is appended
  right after `DONE_RULE` (`DailyNoteService.kt:207`) for every part of the day. The MORNING line
  (`DailyNoteService.kt:199`) becomes: "It is morning: say what today asks for (today's call in plain words, a workout
  already done today, the planned session or the sport in their calendar, and one thing to watch)." AFTERNOON and
  EVENING stay (they already speak of "what the data shows as done"). `FEEL_RULE` stays as it is.
  (g) No REST change, no client change (the clients read the note on every Vandaag load; a rewrite shows as WRITING then
  READY, as under N3), no word.
  (g2) **Review rulings (lead, 2026-12-04).** A removed feel leaves no time to compare, so removing it does not make the
  note stale; accepted (rare; the next chat message or the next part of the day corrects it; no tombstone schema).
  `"relative"` is only ever "today" or "yesterday": an activity whose local date is later than the note's date (a zone
  east of the sync zone) gets no `relative`. Tests added: the poll refreshing a known run at 10:39 does not move
  `first_synced_at` and makes no second rewrite; a FAILED retry that fails again is not retried until a new cause.
  (h) **Tests (behaviour names).** core `DailyNoteServiceTest`: `a run of today stored after the note makes it stale
  and the next GET rewrites it once`; `a run stored after the note is still served as READY within 10 minutes of the
  note`; `a run stored before the note, or a run of yesterday stored after it, leaves the note as it is`; `a feel saved
  after the note for an activity of its date makes it stale`; `an activity without a first arrival time never makes a
  note stale`; `a chat message and a run after the same note give one rewrite, not two`; `a FAILED note is tried once
  more when a run of its date arrives, after 10 minutes`; `the note's instruction asks to mention a workout done today
  with its feel, in every part of the day, and the morning line names it`. core context: `history entries of today and
  yesterday carry their relative day and older ones none`. app: `first_synced_at is set when an activity is first
  stored and kept on a re-sync` (`JdbcActivityRepositoryTest`); `latestChangeOn returns the latest arrival or feel
  change of the date's activities, only the asking user's, and null without any` and `an activity without a local
  start time counts by its start time in the sync zone` (`JdbcWorkoutQueriesTest`); `the activity table gains a
  nullable first_synced_at without a backfill` (a migration test like `StrengthPinMigrationTest`); end to end
  (`CoachNoteFollowsTheRunEndToEndTest`, Testcontainers + WireMock as Garmin, the scheduler's tick as in
  `ActivityPollEndToEndTest`): `a note written in the morning is rewritten once after the activity poll stores a run of
  today, and the new note's context holds the run`.
- **N5 (architect, 2026-12-05; ADR 0033 §3.3, §4):** the note's context follows the functions and the Garmin mode (the
  keys of an off function are absent, `functionsOff` and the no-Garmin prompt rule apply). While the user's first sync
  is running (ADR 0033 E18: a new user's key saved less than 24 h ago and its SLEEP or HRV backfill not complete; never
  for an existing user or an environment key), `GET /api/coach/note` answers `NONE` without a model call (no note written
  from a day or two of data and kept for the whole part of the day); the clients show ADR 0033 `today.coachReading` in
  the note slot when the coach is on.
- **N6 (architect, 2026-12-06; backlog batch 9 U-5, usage analysis §3, §5.14): the note asks how a recent workout went,
  once.** The note is read daily, but a feel is rarely given; the feel block
  sits on the workout detail only. The note is where the person already is; the answer goes through the chat and a FEEL
  card (ADR 0025 A24). One question, one workout, once; **at most one feel question per local day** (lead, 2026-12-06,
  after the B-coach review `reviewer-a890f221d72c213c5`: the note may be read more than once a day, so a second question
  the same day is noise). Rules 1, 4 and 5 were rewritten in place after that review.
  1. **Which workout (one core function `FeelAsk.pick`, pure).** Inputs: the candidates, the asked ids of the user's
     other notes, whether the note's date has already asked (rule 4), and the asked id of the row being replaced (null
     for a first write). Candidates: the person's Garmin activities (`activity`; never a manual workout) whose local date
     (`start_time_local`, else `start_time` in the sync zone, as N4 (a)) is the note's date or the day before, with no
     stored feel (`ActivityFeelRepository.feels`, already read for the context by R42.1, `PlannerContexts.kt:119`).
     (a) **A rewrite** (N3, N4) of a row that asked about activity A: asks about A again when A is still a candidate (no
     feel yet; the same question in the same place), else asks nothing. It never picks another workout.
     (b) **A first write when the note's date has already asked** (any row of that date, other than this (date, part of
     day), carries an asked id, rule 4): asks nothing.
     (c) **Otherwise:** the newest candidate by start time that no other note of the user has asked about (rule 4); none
     → no ask. NIGHT has no note, so no ask.
  2. **Context, note only.** The DAILY_NOTE context gains `"askFeel": {"type": "running", "relative": "today" |
     "yesterday", "minutes": 42}` (the same facts, under the same keys, as the history entry of that activity, which
     writes the type key as `"type"`, `CoachContext.kt:111`; no id, name, distance or time is added). Not `"typeKey"`:
     `DataMinimisationEndToEndTest` forbids that string in every model request (`:325-331`), and the builder's
     `CoachContext.kt:191` (b9-int) writes it, which fails as soon as a seeded note asks (ruling 2026-12-06, with ADR
     0025 A24.1's name rule). The chat, draft and adjust contexts do not get it.
  3. **Prompt** (`DailyNotePrompts`, English, verbatim, appended after `FEEL_RULE`, `DailyNoteService.kt:229`):
     `FEEL_ASK_RULE` = "When the context has askFeel, end the note with one short question, in the profile language, how
     that workout went, naming its kind in plain words and its day as relative says (for example \"Hoe ging het
     hardlopen gisteren?\"). Ask about no other workout. Without askFeel, never ask how a workout went." (Designer
     sign-off M5: the context carries no time of day, so the example names none.) The 320
     character limit and the claim check (§2) are unchanged; a note that breaks them is FAILED as today (and records
     nothing, rule 4).
  4. **Once per workout: the record.** Schema `V48__coach_note_feel_ask.sql`: `ALTER TABLE coach_daily_note ADD COLUMN
     feel_ask_activity_id bigint;` (nullable, no default, no backfill, no FK: the activity key is `(user_id,
     activity_id)` and both rows go with the user; RLS and grants unchanged, a column of an existing table). A READY note
     written with an `askFeel` stores that activity's id in the column (`writeIfAbsent` and `replace`, `DailyNotes.kt:24`,
     `:33`, gain it through `DailyNote.feelAskActivityId: Long? = null`). **The column is never lost by a rewrite:**
     `replace` overwrites the row, so every rewrite carries the replaced row's asked id forward: a READY rewrite stores
     the id it asked about by rule 1 (a), or, when it asked nothing because A got a feel, still stores A; a FAILED
     rewrite stores the replaced row's id too (the person saw that question). A FAILED first write stores none (nothing
     was shown). So, schema-free (V48 unchanged): "asked before" = the id is in the column of any stored note of the user
     other than the (date, part of day) being written; "the date has asked" = some other row of that `note_date` has a
     non-null column (one indexed query on `coach_daily_note (user_id, note_date, …)`, the same one that reads the asked
     ids). Retention (14 days, §4) is longer than the 2-day window. If the next free number on main is not 48 when this
     is built, the builder takes the next free one and says so.
  5. **Not when already given.** A feel stored (workout screen, T1 push action, or a FEEL card) removes the candidate.
     A stored note is also **stale** when its asked activity got a feel after it: `DailyNoteService.stale`
     (`DailyNoteService.kt:104-111`) checks, after N4's activity change and only when `stored.feelAskActivityId` is set,
     that activity's feel time, `ActivityFeelRepository.find(userId, id)?.updatedAt > stored.writtenAt` (one read; this
     covers yesterday's workout, which N4 (a)'s `latestChangeOn` of the note's own date does not). The rewrite (after
     N3's 10-minute interval, one rewrite per interval for all causes together) then asks nothing by rule 1 (a) and keeps
     the id by rule 4. A removed feel does not make the note stale (as N4 (g2)).
  6. **The chat knows the question.** The chat system prompt's note line (§5, `CoachChatService.kt:611`) gains, when
     that note's `feel_ask_activity_id` is set and the activity still has no feel: " It asked how activity {id} went
     ({kind}, {relative})." (English, to the model), so a reply ("ging goed", "zwaar") becomes a `set_feel` card for the
     right id without a read (ADR 0025 A24). The id is the activity id the chat's tools already use.
  7. **Cost.** No extra model call (the question is part of the note's own call). Reads: the asked ids (one indexed
     query on `coach_daily_note`), the feels already read for the context. No push, no client change, no word: the
     question is the model's text, shown by the existing note card; "Reageer" (§6) already leads to the chat.
  8. **Tests (behaviour names; each fails on today's code).** core `FeelAskTest`: `the newest workout of today or
     yesterday without a feel is picked`; `a workout with a feel, a manual workout or one from two days ago is never
     picked`; `a workout asked by another note is not picked again`; `a rewrite asks about the replaced row's workout
     again while it has no feel and never about another one`; `a rewrite whose asked workout got a feel asks nothing`;
     `a first write on a date that already asked asks nothing, even about a new workout`. core `DailyNoteServiceTest`:
     `a morning note after a run without a feel carries askFeel in its context and records the run`; `the afternoon note
     of that day asks nothing, also when yesterday's ride has no feel`; `a FAILED first write records no ask`; `a FAILED
     rewrite carries the replaced row's asked id`; `a READY rewrite after a feel keeps the asked id`; `a feel saved for
     yesterday's asked run after the note makes it stale and the rewrite does not ask`; `a feel saved after the note for
     today's run leads to a rewrite whose context has no askFeel`; `the note prompt holds FEEL_ASK_RULE`. core chat:
     `the note line names the asked activity while it has no feel, and not after`. app: `V48 adds a nullable
     feel_ask_activity_id without a backfill` (migration test); `JdbcDailyNoteRepository` `stores and reads the asked
     activity, lists the asked ids of other notes and whether another row of the date asked, only the user's`; `replace
     stores the carried asked id`. End to end (Testcontainers, FakeLanguageModel, the owner's shape: coach on, two
     workouts without a feel inside the window, a ride yesterday and a run today): `the morning note asks about today's
     run; after "ging goed" in the chat the FEEL card stores GOOD and the rewrite does not ask; the afternoon note does
     not ask about yesterday's ride`; and `a feel stored for yesterday's ride through the feel REST after a morning note
     that asked about it makes the next GET rewrite the note without the question`.
  9. **Review nits accepted (B-coach review, 2026-12-06):** see ADR 0025 A24.2 (check order on tap), A24.7 (the limit and
     opening tests) and A24.8; the N6.6 note-line literal stays as built (it describes the latest READY note, which
     Vandaag shows).
- **N8 (owner, 2026-12-24; #118): the question in the note is answered with one tap, under the note.** Of the workouts since
  N6 went live about 1 in 18 got an answer, while the notes asked about four in ten. This replaces "no client change" in N6.7.
  1. **Contract.** A READY note carries `feelAsk: {activityId}` when three things hold: the row has a `feel_ask_activity_id`,
     that activity has no stored feel, and the note's text ends with a question mark. The last one because the column also
     survives a rewrite that asked nothing (N6.4) and because a model can leave the question out: buttons without a question
     would ask nothing. Accepted limit: a model that was told to ask about the workout but closes with another question gets
     the buttons under that question; the prompt asks for one question only. Else the field is absent. An older client ignores it; a client without it draws no buttons.
  2. **Card (app and web).** Directly under the text, above "Reageer": the two answers of the feel block, `feel.GOOD` and
     `feel.HARD`, two equal secondary buttons (stacked at an accessibility size). One tap sends `PUT
     /api/workouts/{activityId}/feel` with the label only (ADR 0031 A3.4: a stored note stays). Then `feel.saved` takes the
     buttons' place, at least as high as they were, so the page does not jump, with the "Wijzig" of the check-in for a slip: it
     brings the two buttons back (nothing is sent until the next tap). For 400 ms after each swap the new control takes no
     tap, so a double tap does one thing. The line goes when the note is next read at the top of
     the page. A failed save shows `action.notSaved` and the buttons stay; a 404 or 409 takes the buttons away. No new word.
  3. **One answer everywhere.** In the app an answer given on the workout page also ends the buttons under the note, and the
     other way round, without a new read. Deleting the answer, and changing it after the note was read again, stays on the
     workout page.
  4. **Speech.** The note stays one element with "Reageer" as its action; the buttons are elements of their own, after it.
  5. **Unchanged:** which workout, once per workout, at most one question a day, and the chat answer (N6). The stand-in
     model of the stub stack ends its note with the question when the context has `askFeel`.
- **N9 (lead, 2026-12-27; #345): an answer that lands while the page is scrolled is kept, not thrown away.** The newest one is
  applied when the page is back at the top (a new note, another one, or none), without another read, in web and app; nothing
  moves before that. This replaces "it appears on the next load" in §6. An older answer never replaces a newer one, and an answer
  the web read on an earlier local day is not applied: the new day's own read decides. `WRITING` and a failed read are no answers:
  they neither drop the kept one nor, when they came while scrolled, take away the note that stands.
