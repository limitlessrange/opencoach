# ADR 0048: Rulings of the P1 batch

Status: accepted (lead, 2026-12-21). One place for the small rulings that the bug issues #39 to #99 needed. Each rule names
its issue and the ADR line it amends; the ADR it amends stays in force for the rest.

## 1. Backend

- **R1 (#49) A database error never carries a stored value.** The PostgreSQL driver puts the server's "Detail:" (the failing
  row or key) in the exception message, and every `log.error(…, e)` prints it. All data sources set the driver property
  `logServerErrorDetail=false`. That covers every log line at once; the exception handler and the jobs keep logging as they do.
- **R2 (#48)** `ManualWorkout`, `ManualWorkoutDraft` and `ManualWeighIn` answer `toString()` with `<Class>(redacted)`.
- **R3 (#50) Every request body has a limit.** Amends ADR 0029 §5 ("the limit of the other routes is not changed"): the photo
  routes keep 2.5 MB and their `400 PHOTO_INVALID`; every other `/api` request with a body (POST, PUT, PATCH, DELETE) takes at
  most 1 000 000 bytes. More, declared or chunked: `413` problem, code `BODY_TOO_LARGE`, detail "The request body is too large",
  the connection closed, the body not buffered beyond the limit. It runs after the login filter, as today. Clients show their
  generic failure.
- **R4 (#51, #39)** The words and values that may be in no model request live in one list in core's test fixtures; the
  end-to-end tests and `HubToolsTest` read it. A log-absence check looks at the message only (`test-levels.md`).
- **R5 (#65) A name lookup counts in the deadline.** Amends ADR 0021 R25.8. The lookup of every hop, and the one of
  `isRefusedHost`, ends at the call's deadline: `UNREACHABLE` (for `isRefusedHost`: not refused, as an unknown name). An
  interrupt during the lookup is `INTERRUPTED`.
- **R6 (#63) The daily limits hold for calls at the same moment.** A turn takes its place before the model is called: stored
  messages of today + the person's turns under way ≥ the limit → `COACH_DAILY_LIMIT`. The place is given back when the turn
  ends, in any way. One server process, so the count is in memory. The same for the food estimates' and the feedback's daily
  limit where they count first and store later.
- **R7 (#64)** The profile card is checked again against the profile as it is when the person taps (`CoachActionService`);
  the turn's own check only tells the model early. A tap that would make an impossible profile saves nothing.
- **R8 (#66) The rules' own fallback may lower a session that already breaks another rule.** Amends ADR 0021 R26.1 and R27 for
  the rules' fallback only (source `FALLBACK` and a trigger other than `USER`: a person's own move is stored as FALLBACK too and
  stays strict): the changed item may keep THE SAME violation it already had before the change, compared as (guardrail id,
  message) like the rest of the week in R27; anything else on that item refuses, as before. Never kept is G1 (more than today's
  call allows): on such a day the lowering comes first, so a card that only shifts the time is EXPIRED once the call dropped. On accept the same rule is judged
  against the week, call, spots, calendar and clock of that moment, so a card that no longer repairs what it was made for is EXPIRED:
  the call dropped to REST meanwhile, the free slot is taken. A change other than a pure rest on an item that has started is
  refused; this last rule holds for every source, a model's card and a person's own move too (R26.2; started = start ≤ now). Everything else of R26/R27 stays; a model's change stays strict.
- **R9 (#58)** A FIT file whose workout steps all lack an exercise category, with no strength sets (a run with intervals), stores
  no strength session. Rows stored before this rule are not deleted; reads leave a session out that has no set and no step with a
  category.
- **R10 (#57)** `CARDIO` is no exercise to progress in: exercises whose category is `CARDIO` are in no strength overview, no advice
  and no exercise list.
- **R11 (#67)** The pause between two Garmin calls is at most `minRequestInterval`, whatever the clock does.
- **R12 (#68)** "Earlier of the same type" orders by (start, id): of two activities of one type with the same start, the one with the
  lower id is earlier than the other.
- **R13 (#69)** A detail or file that was fetched but cannot be saved counts as an attempt with the existing failure state, and the
  others go on. A failure of the database itself (the attempt cannot be recorded either) still ends the stream. A failed save is
  never silent: after the last activity the stream ends as failed (the run is PARTIAL, `last_error` the class names of the cause
  chain, never a message). Judged per kind, details and files apart: when no save of that kind succeeded in the run and two or more
  activities failed it, the fault is the storage's and not an activity's: no attempt is counted for that kind, so all of them come
  back once it is repaired. After a failed save one cheap read tells whether the database still answers; if not, the stream ends there.
- **R14 (#70)** Two servers that start on an empty users table: the one that loses the insert goes on with the user the other made.
  The same for the placeholder owner of a server without logins (`createPlaceholderOwnerIfEmpty`), under the same lock.
  A server with logins that finds a placeholder there claims it, as it does at any start.
- **R15 (#71)** Two first STRETCHING marks at the same moment: both parts are kept, and exactly one of the two is "created now".
  Mark and undo of a stretching exercise take the person's journal lock before anything else, so they wait and never deadlock.
- **R16 (#95) The weight grip says why.** `weightGrip` gains `reason`, the F24.10 value of `NoTrend` when `state` is `SPARSE`: `FEW` (too few
  weigh-ins) or `SHORT` (enough weigh-ins over too short a period); null in every other state. An older server sends none, and a
  client may meet a word it does not know: then today's sentence. Words in §3.

## 2. Web and app

- **R20 (#52)** ADR 0033 E36 holds for the app too: a REST call of the Garmin kind has one "Liever niet" line, `restAvoid`, without
  PATTERN rows; under a CHECKIN call they stay.
- **R21 (#53)** The example row in the onboarding preview shows only while today has no plan row; with one, that row is drawn.
  The preview reads the week once itself when nothing has read it yet; a failed read shows the example.
- **R22 (#54) Vandaag says it when nothing was ever fetched.** Amends ADR 0033 §4: with mode CONNECTED, `lastSyncedAt` null and the
  first sync not active, Vandaag draws the strip. A failed last run: `strip.failed`, as now. Otherwise (never ran, or the server's
  sync is off): line `strip.waiting`, no sub line, no ticks, button `strip.retry`. A refusal of that button shows the existing
  sync-disabled words. After a run that succeeded nothing changes. While the strip is on the page it holds the one fetch button:
  the verdict's "Nu ophalen" is not drawn.
- **R23 (#55)** The key "+ in je voordeel" is drawn only when at least one row has a mark.
- **R24 (#56)** The Kracht door on Trainingen counts what the Kracht page's lede counts: advice that is not a HOLD. Only holds:
  `doorNone`. The Vandaag door is not changed: it names its first advice, a hold too ("blijf op 30 kg"), so it counts them all.
- **R25 (#61)** A read of the batteries day that was dropped because a write was under way is done again once, after the last write
  ended, also when that write succeeded.
- **R26 (#62)** Amends ADR 0033 E58: a write's answer that is older than the last applied one still ends its own row: the done line
  shows for the switch of the newest TAP. The view stays the newest answer's.
- **R27 (#72, #86) A page left open over midnight.** When the browser's local day differs from the day of the page's last read, the
  page reads again: when it becomes visible or gets the focus, and shortly after local midnight while it stays visible. A page on
  a chosen date keeps that date; only its "today" is read again. No loop when the server's zone differs: at most one read per
  visible/focus event, and one at midnight. While the page is visible the day is also compared once a minute (no request), for a
  computer that slept. The coach's note is read with it, once for the new day (2026-12-27, #333). Typed text is never thrown away: while the morning check-in on Dagen is being edited the page waits with
  its new day until the edit is saved or closed, however long that takes, and then reads it anew (the server saves a check-in on
  its own today); Eten waits in the same way while an entry editor, a meal being saved, a quick add or a typed draft is open. The open sheets (body,
  weight, workout, feel) keep theirs too. *(2026-12-24, #280)* When something is **saved**, changed, skipped or deleted on Eten (the day page or
  the add page), or the server answers that it changed meanwhile, while the old day is still there after midnight, in such a form or because the read of the new day
  failed, the page goes on as the page of the day it was saved on (`?date=`, no loading state, no scroll, the result line and focus stay), so what was saved stays in view; the stepper leads to the new day. A form that was closed without saving goes to the new
  day, as before.
- **R28 (#85)** The spot page takes `provisional` from the last status served for that day (any page read it); none known: it reads the
  status once, and a failed read means not provisional.
- **R29 (#98) The refresh says what happened.** After `POST /api/sync` the client reads `GET /api/sync/status` every 3 s until its own
  run is over (`running` false and a `lastRun` that ended and is not the one that had ended before the tap), at most 60 s, and then
  re-reads the page once. `SUCCEEDED` or `PARTIAL`: "Net bijgewerkt". `FAILED`: "Ophalen lukte niet" as D16 draws it. Not over after
  60 s: back to the time it knows, no claim. A failed status read is tried again at the next beat. "Nu ophalen" in the verdict
  follows the same outcome. The app has no "Net bijgewerkt"; it keeps its own beat (2 s, at most 2 minutes) but must know a run that
  ended `FAILED` as a failed fetch, by the same "own run" rule. `409 ALREADY_RUNNING` is no failure in either client: the person's
  own run is followed like a started one; when the first read after it says `running` false and the same `lastRun` as before the
  tap, someone else's run holds the server, and the control goes back to the time it knows at once, no claim.
- **R30 (#99)** A failed refresh is remembered for the visit (in memory, not stored): the refresh control of every page shows it until
  the next start or a newer sync time. Signing out forgets it.
- **R31 (#97)** A server that does not answer is told in words for anyone: §3. No "backend", no "draait hij".
- **R32 (#96)** A planned session of today that is not done, skipped or moved, and whose start + minutes has passed on the clock, ends
  in `status.inline.PASSED`. It stays a link to the same page and keeps its order. The clock is the device's own, read when the
  page is drawn, when it becomes visible again, and once a minute while it is visible.
- **R33 (#76)** Amends ADR 0014 S9a for this one case (the line with movers is a link to the first mover's page, as the movers
  line always is). After a session the because-line names the served movers when `WEEK_CAREFUL` is one of them; without it the session
  sentence stays. Vandaag already names the session in Presteren.

### After the guardrail retro (2026-12-22)

- **R34 (#291) Plain `http` for a language model stays inside your own network.** Amends ADR 0021 R15.3 and R16.3. When a
  model address is given (`PUT /api/coach/connection`, the check and the model list before it), `http` is accepted only for a
  local host: `localhost`, `host.docker.internal`, a name without a dot (an address written as one number, `134744072` or
  `0x08080808`, is no name: it is judged as the address it stands for, and refused when it stands for none) or ending in `.local`, `.lan`, `.internal` or
  `.home.arpa`, an address of the machine or a private network (loopback, 10/8, 172.16/12, 192.168/16, fc00::/7, and 100.64/10,
  which VPNs such as Tailscale use), or another name of which EVERY address it resolves to is one of those. Anything else, a name
  that does not resolve included, is `400 INVALID_URL`, as an address of another form is; there is no new code. Link-local stays
  refused. An address that was saved before this rule, and the one from the server's environment, keep working: refusing them
  would stop a coach without a word. The rule for "this model runs at home" of the coach's costs (`ModelPrices.isLocal`, C5) is the
  same list of forms, read from one place, without a lookup.
- **R35 (#292) The distance to the goal weight comes from the server.** Amends ADR 0021 §9 and §10, ADR 0024 §4.5 (3) and the
  weight page. `GET /api/weight` (and the `PUT` that answers its body) gains two keys right after `garminGoalKg`:
  - `toGoalKg`: the distance between the two numbers a person sees: `latestKg` and `goalKg` of this answer, each rounded to one
    decimal (HALF_UP) as the screens do. One decimal, never negative; `null` without one of the two. So the sum on the screen
    always adds up: 84,2 and 80,0 is 4,2, also when the stored values are 84.24 and 79.96.
  - `goalReached`, judged on the same two rounded numbers: `true` when they are equal, or when the profile's direction is LOSE and
    the weight is below the goal, or GAIN and above it; else `false`; `null` exactly when `toGoalKg` is. So "0,0 kg to go" does
    not exist.

  The web and the app show these and compute neither. The Gewicht readout of Vandaag, its spoken label, the weight page and the
  weight row all say "reached" by this one value; before, the page counted on from the far side of the goal ("nog 2,0 kg" for
  a person who wants to lose and is already 2 kg below it). An older server sends neither key: then there is no goal sentence.
  Not part of it: the note under the goal weight in the settings (`profile.goalReached`) judges what the person is typing, and
  counts from the seven-day average as the day target does (D77).

### After the owner's priority rule (2026-12-24)

- **R36 (#276) Nothing fetched yet is not the watch's fault.** Amends R22 and ADR 0014 for one state: a status whose
  `lastSyncedAt` is null and whose night is not in (PENDING, and MISSING later in the day). No sentence of Vandaag and its pages
  then says that the sleep is still on the watch, comes once the watch sends it or was not sent; the words are `today.first` with
  `today.waitDeck` in the hero, no reason line and no hint about Garmin Connect, and `night.first.*` with the word
  `night.first.word` on Herstel and Slaap, in the learning rows too (§3). The hero keeps its own headline when there is advice
  already: a call from the check-in, or a call of the server once the night is no longer PENDING (ADR 0033 E61); in the evening it
  then does not say that the day was kept light, because no training is known. The headline of the
  first sync says `today.waitDeck` instead of `today.firstDeck` as long as nothing was fetched. The progress strip and its button
  are not changed; the line that the coach is still reading along is not drawn after a failed run. The rule for the words reads the
  status only, so it holds on the web and in the app, also before the sync status has answered and while the first sync runs. A
  status that was ever fetched keeps today's words.
- **R37 (#277) Once its time has passed, a session gets no advice for beforehand.** Amends ADR 0014 S29 and ADR 0021 R26.2 and
  R29.4. (a) The sign of a row on Vandaag ("Zwaarder dan je advies", "Liever niet: …") is not drawn and not spoken once start +
  minutes has passed (R32's clock and its midnight rule), for a PLANNED and for a MOVED item. The headline is not changed (S30).
  (b) `GET /api/week` leaves out an open proposal that can no longer be accepted because of the clock: any change other than
  rest from the start of its item on (R26.2 refuses it), and a rest from the end on; so also every proposal of an earlier day.
  Nothing is written on that read: the next evaluation or an accept still sets EXPIRED.
- **R38 (#278) A detail or file that was given up on is tried again, slowly.** Amends ADR 0001 (FAILED was final) and R13. A Garmin
  outage of three hours used up the three attempts, and that activity never got its heart rate, route or sets. FAILED now means
  "not in the normal queue": a full run (never the activity poll) also takes up to 5 activities with a FAILED detail or file whose
  last attempt is at least one day ago, or seven days ago from the tenth attempt on, the longest waiting first, within the run's
  own limit and after the pending ones. A retry that fails to store always counts its attempt and is no sign of a storage fault
  (R13): uncounted it would be due in every run. It never stops: one call a week is little, and a server update that can read the file then
  repairs it by itself. A row from before this rule has no time of its last attempt and is due at once. A success makes it DONE
  and its route and sets are read as for a new file. UNAVAILABLE (Garmin says 404 or 403) stays final. No button and no new setting.
- **R39 (#295) The shared controls of the app show the same ring when they have the keyboard focus.** Not in this ruling: a row of
  Material's dropdown menu, which tints itself, and a heading that only takes the focus for the reader. The ring of #217 (2 dp wide; in a
  filled part 2 dp clear of its edge and in the colour of its label) is drawn by one modifier, `gcFocusRing`, also on Material's
  buttons, chips and segments and on the switches: round the drawn button, never round the larger touch target. A chosen segment
  keeps its own accent edge, so "chosen" and "in focus" differ. The tab bar gives each tab the room of its word once a word does
  not fit a fifth of the bar (large text), so the ring crosses no letter; at the normal sizes the tabs stay as wide as each other.
- **R40 (#303, #296, #215) Gewicht says one thing, in whole words.** Amends D46 and D49 of `docs/design/v4/week-coach.md` §12. The
  big dot of the small weight chart is the latest weigh-in, the number that the readout and the goal sentence use (R35), no longer
  the seven-day average: a person who had just passed the goal saw the dot on the wrong side of the goal line. On a day whose
  weigh-in lies far from the average the dot stands apart from the end of the line, and that is right: it shows that today is one
  reading and the line is the trend, so the line ends without a mark and no connector is drawn between them. The goal's label
  moves to the left end of its row under the chart: the dot is always at the right end, and a label under it reads as its value.
  The other charts of the page keep the mark on the average, because there the average is the printed number. App and web. In the app, at a large normal text size, a list row's value makes room for the longest word of
  its name, and stands under it when there is no room at all; a day never parts from its month.

- **R41 (#307) A day Garmin refuses does not hold up the days behind it.** Amends ADR 0001 §4 and A2.2, for the two streams that ask one
  request per day (food log, daily heart rate). *Refused* is any answer that fails the stream today (5xx, 403, 404, no answer, an
  unreadable body); a 429, a 401 and an interrupt stop the run as before.
  (a) *One day.* When Garmin answers for at least one other day of the stream in the same run, the fault lies with the day: the walk
  steps over it, and `sync_state.refused_days` remembers the date, the attempts and the time of the last one. That list is the only
  exception to "coverage is what was stored". As long as a day has had fewer than three attempts it is due in every run, and the
  stream ends failed ("Deels gelukt"). After the third the day no longer fails the stream; it is asked again as in R38 (a day later, from the
  tenth attempt a week later). A run asks at most 5 remembered days again, those with fewer than three attempts first. The days a run
  re-reads anyway are asked besides, and once given up on that costs no attempt. An answer takes a day off the list, and so does falling out
  of the window of the first sync or of the history the person keeps. The evidence for the food function (ADR 0033 §3.2) stays "not known" while 7 or
  more days of its window are refused.
  (b) *No day answers.* Then it says nothing about a day: no attempt is counted, nothing is stepped over and the stream fails. The walk
  stops after 5 refused days that were not known yet. When none answered so far, it could also be a long row of refused days, so the run asks
  today and the far end of the plan too: if one answers, (a) holds for the row. That answer is stored but does not move the coverage, because the days
  between were not asked. So an outage costs at most 7 requests more than the re-read days, and a row of any length is got past as long as today or the far end answers; when only days in between would answer, it counts as an outage.
  (c) *Food log refused for good.* When (b) has lasted a full day (`sync_state.refused_since`) and the person had no Garmin food in the 30
  days before it began (A2.1, "quiet"), the stream no longer fails the run, and it is asked once per local day and by "Sync nu". The reason stays
  on the stream, since for someone whose first sync never got an answer "no food" is likely, not known. Someone who did have Garmin
  food keeps "Deels gelukt" for as long as it lasts, because there something is missing.
  One log line per refused day names the stream and how many days back it lies, not the date.
- **R42 (#303) A body measurement of 0 is no measurement.** Amends ADR 0036 §2 and §8 and ADR 0037 C1. Garmin can send 0 for fat, muscle
  and water on a weigh-in that did not measure them. Stored as a value, it made the charts of "Vet en spieren" start at zero and say
  that all of a person's fat and muscle was gained since. The adapter reads 0 or less as "not reported", per value, and `V69` does the same for what is stored;
  the weigh-in itself stays. A day without fat or without muscle is no composition day, as before. So the dashed stretch of these charts can hold a
  weigh-in, and its legend says "niet gemeten" / "not measured" instead of "niet gewogen" / "not weighed" (`composition.chart.legendGap`).

## 3. Words

New rows in the tables the dictionaries are made from: `strip.waiting`, `today.waitDeck`, `night.first.word`,
`night.first.recovery` and `night.first.sleep` (R36) (ADR 0033 §12), `status.inline.PASSED` (ADR 0021 §10),
`target.grip.SPARSE.SHORT` (ADR 0022 §10; `target.grip.SPARSE` stays for `FEW` and for no reason). Changed rows of ADR 0021 §10:
`error.INVALID_URL.model` (R34) and `weight.atGoal` (R35: it now also stands for a weight beyond the goal). Texts of the clients' own:

| text | NL | EN |
|---|---|---|
| unreachable (every "de backend is niet bereikbaar / kan de backend niet bereiken") | Kan de server niet bereiken. | Can't reach the server. |
| its second sentence (was "Controleer of hij draait …", "Draait hij wel?") | Probeer het zo nog eens. | Try again in a moment. |
| saveUnreachable | Kan de server niet bereiken. Je antwoorden staan er nog; probeer het zo nog eens. | Can't reach the server. Your answers are still here; try again in a moment. |
