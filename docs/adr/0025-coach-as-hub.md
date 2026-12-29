# ADR 0025: The coach as the hub (reads everything, changes through cards you tap)

- Status: accepted (2026-11-30). The user asked that the coach can read and operate the whole app, making it the real
  centre, and, asked how the coach may change things, chose **prepare, then I tap** (every change is prepared as a card
  in the chat and only happens after the person's tap). Trigger: the user expected the coach to create a food-log entry
  (the coach wrote the breakfast into the profile notes instead).
- Builds on ADR 0021 (chat §5, tools, proposals §4.2, R37–R40), ADR 0022 (food log, S1 `NutritionValidator`, "model
  estimates are never saved without the person's confirm"), ADR 0019 (per-user data, RLS), ADR 0024 §4.2 (Coach tab).

## Context
The chat has six tools (week, day, free slots, recipes, weight trend, `propose_change`) plus `update_profile`, which
writes directly. Everything else the app knows (food log, check-in, body spots, journal, Garmin activities, readiness)
is invisible to the coach, and it cannot act on any of it. The person wants one place to talk to that knows and does
everything, but nothing may change without their tap.

## Decision

### 1. Reads: the coach may read all of the person's own data
New read tools (core, JSON out, numbers and short text only; same data rules as the context of ADR 0021 §2 and 0022 §5;
never keys, tokens, URLs of integrations, other users, auth or admin data):
| Tool | Returns |
|---|---|
| `get_food_day(date?)` | the day's entries (id, slot, name, amount, unit, kcal, protein; carbs and fat since ADR 0041 V17), totals, target, planned meals |
| `get_checkin(date?)` | the day's check-in answers (energy, spots) and whether it is open |
| `get_status()` | today's readiness: verdict domain, night status, the main movers (as Vandaag shows them) |
| `get_activities(from, to)` | Garmin activities in the range (max 31 days): id, date, kind, minutes, distance, load, feel (A22) |
| `get_journal(from, to)` | journal days in the range (max 31): items and moments as the Dagboek shows them |
| `get_body()` | open body spots: part, mode, day count, trend |
Existing tools stay. Each read tool is bounded (max range, max rows) so one call cannot flood the prompt.

### 2. Changes: only as action cards, executed after the person's tap
- **Never direct.** A write tool does not change data: it creates a **coach action** (one row) attached to the coach
  reply of that turn and tells the model "prepared, waits for the person's tap". The prompt says: you cannot change
  anything yourself; say that you prepared it; never claim it is done.
- **Executed by the app's own services**, with the same validation as the app's screens (food entries through S1,
  check-in through its service, …). A tap runs it once (row lock; idempotent).
- `update_profile` (ADR 0021 §5) stops writing directly: all profile fields a turn changes become ONE `PROFILE` card
  (incl. `intakeDone`). `propose_change` keeps its existing plan proposal (ADR 0021 §4.2, already a tap-to-accept card).
- Phase 1 kinds (this ADR's first delivery):
  | Kind | Tool | Executes |
  |---|---|---|
  | `FOOD_LOG` | `log_food(date?, slot, items[{name, amount, unit, kcal, proteinG, carbsG, fatG}])` | one food entry per item, source `ESTIMATE` (ADR 0022 §7 POST semantics); items that fail S1 are dropped when the card is made (`dropped` on the card), none valid → tool error |
  | `PROFILE` | `update_profile(field, value)` (unchanged signature) | the profile patch of those fields (ADR 0021 R29.1 targeted patch, never `enabled`) |
- Later kinds (phase 2, same mechanism, each one row in the table above when built): `CHECKIN` (answers), `BODY_SPOT`,
  `JOURNAL`, `WORKOUT_STATUS` (done/skipped), `FOOD_EDIT`, `FOOD_DELETE`, `WEEK_DRAFT` (ask for a new draft).
- Never an action: secrets (Garmin key, model key, Mealie token, calendar links), account, password, users, coach
  on/off, Garmin writes (read-only API), bulk deletes.

### 3. Navigation links
A tool `show_link(route)` attaches a button to the reply. Routes (a neutral vocabulary both clients map): `today`,
`food`, `food:<yyyy-mm-dd>`, `week`, `weight`, `days`, `workouts`, `workout:<activityId>`, `journal`, `strength`,
`settings:coach`. Unknown routes or ids the person does not own → tool error. Max 3 links per reply. The label is
server-rendered (§6). No confirm: a link changes nothing.

### 4. Data (new Flyway `V26__coach_actions.sql`; grants per ADR 0021 R14; RLS + `ALL_DATA_TABLES` per ADR 0019)
- `coach_action (id bigserial PK, user_id, message_id → coach_message(id) ON DELETE CASCADE, kind text, payload jsonb,
  status text OPEN|DONE|DISMISSED|FAILED, created_at, decided_at NULL, error_code text NULL)`.
- `coach_message.links jsonb NULL` (the routes of §3).
- Written in the same transaction as the turn (ADR 0021 R29.1, R37.4 lock order: the conversation lock first). A turn
  that fails stores no action. R37's opening creates none (actions from the opening turn are dropped like proposals).

### 5. REST (both clients copy it)
- Every coach message (GET list, POST reply, R37 open reply) gains `"actions": [card…]` and `"links": [{"route", "label"}]`
  (empty arrays when none). Card: `{ "id", "kind", "status", "title", "lines": ["…"], "confirmLabel", "dismissLabel", "doneText",
  "refresh": ["food", "profile", …] }` (`dismissLabel` = `action.dismiss`; `doneText` = the DONE, DISMISSED or FAILED
  text for the current status, null while OPEN), texts rendered by the server in the profile's language at read time (§6).
- `POST /api/coach/actions/{id}/accept` → 200 `{ "action": card }` (status DONE) | 404 `ACTION_NOT_FOUND` (missing or
  another user's) | 409 `ACTION_CLOSED` (not OPEN) | 422 `ACTION_INVALID` (the service rejects it now; the card becomes
  FAILED with `error_code`, `doneText` explains).
- `POST /api/coach/actions/{id}/dismiss` → 200 `{ "action": card }` (DISMISSED) | 404 | 409.
- `refresh` names what the client re-reads after DONE: `food` (food day + Vandaag Eten readout), `profile` (coach
  profile + target), later `checkin`, `journal`, `week`, `body`.

### 6. Words (server-rendered card and link texts; NL + EN; the server copies them verbatim + a parity test that parses this table)
| Key | NL | EN |
|---|---|---|
| action.FOOD_LOG.title | Eten loggen · {slot}, {day} | Log food · {slot}, {day} |
| action.FOOD_LOG.line | {name} · {amount} {unit} · {kcal} kcal | {name} · {amount} {unit} · {kcal} kcal |
| action.FOOD_LOG.linePortion | {portion} {name} · {kcal} kcal | {portion} {name} · {kcal} kcal |
| action.FOOD_LOG.total | Samen {kcal} kcal, {protein} g eiwit | Total {kcal} kcal, {protein} g protein |
| action.FOOD_LOG.dropped.one | 1 onderdeel kon de coach niet goed schatten en staat er niet bij. | The coach couldn't estimate 1 item well; it is left out. |
| action.FOOD_LOG.dropped.other | {n} onderdelen kon de coach niet goed schatten; ze staan er niet bij. | The coach couldn't estimate {n} items well; they are left out. |
| action.FOOD_LOG.confirm | Toevoegen | Add |
| action.FOOD_LOG.done | Toegevoegd bij {slot}. | Added to {slot}. |
| portion.count | {count} {portion} | {count} {portion} |
| portion.grams | {grams} g per {portion} | {grams} g per {portion} |
| portion.plakje.one | plakje | slice |
| portion.plakje.other | plakjes | slices |
| portion.stuk.one | stuk | piece |
| portion.stuk.other | stuks | pieces |
| portion.boterham.one | boterham | slice of bread |
| portion.boterham.other | boterhammen | slices of bread |
| portion.eetlepel.one | eetlepel | tablespoon |
| portion.eetlepel.other | eetlepels | tablespoons |
| portion.theelepel.one | theelepel | teaspoon |
| portion.theelepel.other | theelepels | teaspoons |
| portion.kopje.one | kopje | cup |
| portion.kopje.other | kopjes | cups |
| portion.glas.one | glas | glass |
| portion.glas.other | glazen | glasses |
| portion.schaaltje.one | schaaltje | small bowl |
| portion.schaaltje.other | schaaltjes | small bowls |
| portion.bord.one | bord | plate |
| portion.bord.other | borden | plates |
| portion.portie.one | portie | serving |
| portion.portie.other | porties | servings |
| action.FIXED_MEAL.title | Vaste maaltijd instellen · {slot}, {days} | Set a fixed meal · {slot}, {days} |
| action.FIXED_MEAL.fill | Vult ook de vitamines en mineralen in bij wat je {day} al van deze maaltijd hebt gelogd. Calorieën en hoeveelheden blijven gelijk. | Also fills in the vitamins and minerals of what you already logged of this meal {day}. Calories and amounts stay the same. |
| action.FIXED_MEAL.confirm | Instellen | Set |
| action.FIXED_MEAL.done | {Slot} staat nu als vaste maaltijd in je plan. | {Slot} is now a fixed meal in your plan. |
| action.CHECKIN.title | Check-in van vandaag | Today's check-in |
| action.CHECKIN.energy | Energie: {value} | Energy: {value} |
| action.CHECKIN.spot | {part}: {value} | {part}: {value} |
| action.CHECKIN.confirm | Opslaan | Save |
| action.CHECKIN.done | Je check-in staat erin. Je advies van vandaag is bijgewerkt. | Your check-in is saved. Today's advice is updated. |
| action.CHECKIN.doneNothing | Dit stond er al in; er is niets veranderd. | This was already in; nothing changed. |
| action.BODY_SPOT.title | Lichaam vastleggen · {part} | Log your body · {part} |
| action.BODY_SPOT.line | {kind}, {severity} | {kind}, {severity} |
| action.BODY_SPOT.confirm | Vastleggen | Log |
| action.BODY_SPOT.done | Vastgelegd. De coach houdt het in de gaten. | Logged. The coach keeps an eye on it. |
| action.PROFILE.title | Je profiel bijwerken | Update your profile |
| action.PROFILE.line | {field}: {value} | {field}: {value} |
| action.PROFILE.confirm | Opslaan | Save |
| action.PROFILE.done | Opgeslagen in je profiel. | Saved to your profile. |
| action.dismiss | Niet nu | Not now |
| action.dismissed | Niet gedaan. | Not done. |
| action.dismissed.notSaved | Niet opgeslagen. | Not saved. |
| action.failed | Dit lukte niet meer; er is niets veranderd. | This no longer worked; nothing changed. |
| action.day.today | vandaag | today |
| action.day.yesterday | gisteren | yesterday |
| action.WORKOUT_NEW.lineSchedule | {day} {time} | {day} {time} |
| link.today | Naar Vandaag | Go to Today |
| link.food | Open Eten | Open Food |
| link.week | Bekijk je week | See your week |
| link.weight | Bekijk je gewicht | See your weight |
| link.days | Open Verloop | Open Over time |
| link.workouts | Bekijk je trainingen | See your workouts |
| link.workout | Open deze training | Open this workout |
| link.journal | Open je dagboek | Open your journal |
| link.strength | Open Kracht | Open Strength |
| link.settingsCoach | Coach-instellingen | Coach settings |
A dismissed `FEEL` or `WORKOUT_STATUS` card says `action.dismissed.notSaved`, every other kind `action.dismissed` (lead, 2026-12-26, issue 247:
"Ging goed" with "Niet gedaan." under it read as if the workout was not done).
`{slot}` uses the existing meal words (`meal.*` of ADR 0021 §10) lower-cased mid-sentence; `{day}` is
`action.day.today`/`yesterday` or the date as the clients show it (d MMMM); in `action.WORKOUT_NEW.lineSchedule` (A15, the
last line of a scheduled WORKOUT_NEW card) `{day}` is `action.day.today` or the lower-case weekday name ("donderdag"),
`{time}` is HH:mm; `{field}` uses the profile field labels the
Settings › Coach form shows (ADR 0021 §10 `profile.*` keys); numbers in the client's number format (NL decimal comma).

### 7. Clients (web + app; app in the shared store + the Coach tab)
- Under a coach message: its link buttons (quiet, like the chat's "Opnieuw"), then each action card: title, lines, a
  Primary `confirmLabel` and a Secondary `action.dismiss`; DONE/DISMISSED/FAILED show `doneText` (a ✓ line for DONE)
  and no buttons. Busy state on tap; errors: the generic save error line of the client with the same retry.
- After DONE the client re-reads what `refresh` names (the app: the shared stores; the Vandaag Eten readout updates).
- Links navigate with the client's own route map (app: `food:<date>` → the Eten tab on that day, `workout:<id>` → push
  in the Coach tab's stack, `settings:coach` → the Settings sheet at Coach; web: the matching pages).

### 8. Phases
1. This ADR's mechanism + `FOOD_LOG` + `PROFILE` + the read tools of §1 + links (§3) + both clients.
2. The later kinds of §2, one by one.
3. ADR 0024 §4.2 step 2: the daily coach note at the top of Vandaag (it can carry the same cards and links).

## Consequences
- The coach can answer about everything and do the common things in one tap; nothing changes without the person.
- Intake answers now need one tap per turn (a PROFILE card) instead of being saved silently; the Settings form stays.
- More context goes to the model per turn (on demand through tools, bounded). Data leaves the server only to the
  person's own model connection (ADR 0021 §0); with a work key that is that organisation's model project.
- Server-rendered texts make each new action kind a server change only (no client words per kind).

## Rulings (phase 1 implementation, lead)
- **A1 keys:** `coach_action` has the user-first key `(user_id, id)` (identity id) and a composite FK
  `(user_id, message_id) → coach_message` (ADR 0019 pattern), not a plain `bigserial` PK. `kind` has no CHECK (phase 2
  kinds need no migration); `status` has one.
- **A2 422 body:** `ACTION_INVALID` is the usual ProblemDetail (`code`) plus an `action` property holding the FAILED
  card; clients may use it or re-read the conversation (the FAILED card is listed there too).
- **A3 texts the table lacked (server words, NL/EN):** `intakeDone` label "Kennismaking klaar" / "Intake done" with
  ja/nee, yes/no; the unit `serving` reads portie/porties, serving/servings; the FOOD_LOG total line is left out when no
  item knows its protein (never "0 g eiwit").
- **A4 reads:** `get_status` returns the call level, night, lead domain and state, readiness score/band and the reason
  codes (not Vandaag's sentences); `get_journal` returns entries and acted-on moments (open moments only exist for today
  and yesterday). Max 5 cards per turn; links deduplicated, max 3.
- **A5 opening:** R37's opening drops cards, links and proposals the model prepares, and in the opening the write
  tools and `show_link` answer the model with an error ("nothing can be prepared in the first message; ask first"), so
  the greeting never mentions a card that is not there (review).
- **A6 review fixes:** at most 5 cards per turn counting the PROFILE card; `log_food` accepts a date from today − 31
  days to today (else a tool error) and the card shows the year when it is not the current one; a FOOD_LOG tap writes
  all items or none (the execution runs in a savepoint that is rolled back before the card turns FAILED); card values
  are cleaned like other model text before they are stored; a stored card the server cannot read (an unknown kind
  after a rollback) is skipped with a log line, never a 500; placeholders are filled in one pass (a food name with
  `{kcal}` stays literal); numbers in cards use the clients' grouping (NL `1.850`, EN `1,850`); the dropped line has a
  one/other form.
- **A8 claim guard (observed 2026-11-30):** with `gemini-3.5-flash-lite` the coach wrote "Ik heb je notitie in je
  profiel bijgewerkt" in a turn that prepared no card. When a turn's final text claims a change (NL/EN verbs:
  bijgewerkt, opgeslagen, toegevoegd, genoteerd, aangepast, ingesteld, klaargezet, gelogd; updated, saved, added, noted,
  changed, set up, prepared, logged) and the turn prepared no card, the server sends the model ONE more round with a
  fixed instruction: "You said you changed or prepared something, but no card was prepared. Call the tool now, or
  answer again without claiming a change." The second answer is stored (whatever it is); no third round. Counts toward
  R29.5's deadline and the tool-round limit.
  Review ruling: only a FIRST-PERSON claim counts, within one sentence: NL `ik heb … <verb>`, `heb ik … <verb>`, `ik
  <verb-present>` is not enough; EN `I('ve| have) … <verb>`, `I <verb-past>`. Sentences about the person or the data
  ("Je hebt vandaag al 1.430 kcal gelogd", "je gewicht is aangepast door Garmin", "added sugar", "has your schedule
  changed?") never trigger it (negative tests). The guard never fires on the last allowed tool round. When the
  corrective round fails (model error, busy, deadline), the FIRST answer is stored instead of failing the turn.
- **A9 fixed meals (ADR 0022 F15):** kind `FIXED_MEAL`, tool `set_fixed_meal(slot, name, weekdays?, items[...])`
  (weekdays default every day; items S1-validated like `log_food`); executes as a profile change that adds the meal or
  replaces the one in the same slot with overlapping weekdays. The read tool `get_profile` is not needed: the context
  already lists the fixed meals (F15.3). Its words are the `action.FIXED_MEAL.*` rows of §6; its lines reuse `action.FOOD_LOG.line` and `action.FOOD_LOG.total`; `{days}` as F15.8 (server copy of
`fixedMeal.everyDay` and the short weekday names).
- **A7 shipping order:** the server with phase 1 ships together with the app's card UI (an app without cards would let
  the intake prepare PROFILE cards nobody can tap).
- **A10 check-in through the coach (phase 2 kind `CHECKIN`; ADR 0024 §4.3):**
  1. `POST /api/coach/messages/open {language?, intent: "CHECKIN"}` (R37's endpoint gains an optional `intent`; absent =
     the R37 intake opening): when today's check-in still has open questions (as `get_checkin` reports them), the coach
     writes ONE message asking them in plain words (energy and each open spot follow-up, as one friendly question
     block) — stored like the R37 opening but allowed in a non-empty conversation; not a USER message, not counted
     toward the daily limit; returns `reply: null` when nothing is open (the client then shows the conversation as is).
     The same R37.4 lock and quiet-failure rules apply.
  2. Tool `fill_checkin(energy?, spots?: [{part, answer}])` prepares a CHECKIN card: `energy` one of the check-in's
     energy values, `answer` one of the follow-up values for that open spot; values that are not open today → tool
     error. The model maps the person's words to these values and asks again when unsure ("moe of leeg?").
  3. Tap: saves through the existing check-in and body follow-up services (same validation, same advice update);
     `refresh: ["checkin", "today"]`; a question answered meanwhile in the app → that line is skipped, the rest saved.
  5. **Body (user 2026-11-30: the coach should clearly record where in the body something bothers the person, and ask
     how earlier spots are doing):** phase 2 kind `BODY_SPOT`, tool `log_spot(part, side?, kind, severity, note?)` — `part`
     a body-map base id (ADR 0009/0016), `side` left/right where the part has sides, `kind`/`severity` the body log's own
     values; the coach first asks until the place is exact (which side, front/back, which joint or muscle) and maps the
     person's words to the body map; unknown or ambiguous → it asks, never guesses. Tap: the existing body log write
     (`PUT /api/body/today/{part}` semantics, same validation), `refresh: ["body", "today"]`. The CHECKIN opening asks
     about every open spot (follow-up) AND about spots closed in the last 14 days ("nog steeds goed?"); a "back again"
     answer prepares a BODY_SPOT card. Card words: the `action.BODY_SPOT.*` rows of §6 (`{part}` with side, `{kind}`,
     `{severity}` from the body log's own words, server copies + parity).
  6. **Review rulings (lead, 2026-11-30):** (a) the answer words the server renders are fixed here (copied verbatim
     from the clients' dictionaries; server, web and app parity-test against THIS table, never against another
     module's source files):

| Key | NL | EN |
|---|---|---|
| checkin.energy.1 | Leeg | Empty |
| checkin.energy.2 | Moe | Tired |
| checkin.energy.3 | Oké | OK |
| checkin.energy.4 | Fris | Fresh |
| checkin.energy.5 | Vol | Full |
| checkin.answer.BETTER | Beter | Better |
| checkin.answer.SAME | Zelfde | Same |
| checkin.answer.WORSE | Slechter | Worse |
| checkin.answer.GONE | Weg | Gone |
| body.kind.STIFF | stijf | stiff |
| body.kind.SORE | spierpijn | sore |
| body.kind.PAIN | pijn | pain |
| body.severity.MILD | licht | mild |
| body.severity.MODERATE | matig | moderate |
| body.severity.BAD | ernstig | bad |
     (b) a card line starts with a capital ("Pijn, matig"); (c) `log_spot` has no `note` (the body log has no place
     for it; the words stay in the conversation) and the `action.BODY_SPOT.note` row is dropped; (d) no second
     CHECKIN opening while the last coach message is today's check-in opening and no person message followed it
     (`reply: null`); (e) `writeOpening(…, onlyIfEmpty)` port change accepted; spots closed 1–14 days ago are asked
     along but never open the conversation on their own; `fill_checkin` does not overwrite an energy already answered.
  4. Card words: the `action.CHECKIN.*` rows of §6 — `{value}` uses the
     check-in's own answer words (energy levels, follow-up answers) and `{part}` the body-map part word, in the
     profile's language (server copies of the client words, with a parity test against their ADR tables).
  7. **Time of day (user 2026-11-30, an evening check-in opened with "Goedemorgen": "it's evening when I'm asking it.
     So it should know it … Maybe reflect already on the day"):** the system prompt of every coach turn (chat, R37
     opening, CHECKIN opening) carries the local time in `garmincoach.sync.zone` and its part of the day: MORNING
     05:00–11:59, AFTERNOON 12:00–17:59, EVENING 18:00–23:59, NIGHT 00:00–04:59 (`PartOfDay`, from the injected
     `Clock`). The coach greets and phrases for that part ("Goedemorgen" only in the MORNING); in the EVENING it may
     look back on the day, and questions about tomorrow are answered as usual. The CHECKIN opening asks energy "this
     morning" (MORNING), "so far today" (AFTERNOON), "now, at the end of the day" (EVENING) or "right now" (NIGHT); in
     the EVENING only it first looks back on today in one or two sentences from the context and the read tools only
     (training done or still planned, food logged against the target, today's call) and asks how the day went, then the
     open questions. NIGHT does not look back: after midnight the date has rolled over and "today" is the new, empty
     day. Nothing else changes: the same questions, still one message, still no cards in the opening.
- **A11 the remaining phase 2 kinds (lead, 2026-11-30; the user asked that the coach can read and operate the whole
  app):** same mechanism as §2 (one row per card, executed only on the person's tap by the app's own services
  with their own validation; at most 5 cards per turn; nothing in an opening). Each card re-checks at tap time: a target
  that is gone or changed meanwhile → FAILED with `action.failed` (or `doneNothing` where noted).
  | Kind | Tool | Executes | `refresh` |
  |---|---|---|---|
  | `JOURNAL` | `log_journal(day: "today"\|"yesterday", item, time?: "HH:mm", parts?: [body-map id])` — `item` one of the 13 `JournalItem` ids; `parts` only for items with body parts (else tool error) | `JournalService.put` (the Dagboek's PUT); an item already logged that day with the same time and parts → `doneNothing` | `journal`, `today` |
  | `WORKOUT_STATUS` | `set_workout_status(workoutId, status: "DONE"\|"SKIPPED")` — the workout must be in the person's ACCEPTED plan and dated today or earlier (else tool error) | `WeekPlannerService.setWorkoutStatus` (the Week's PATCH); already that status → `doneNothing` | `week`, `today` |
  | `FOOD_EDIT` | `edit_food(entryId, amount?, unit?, kcal?, proteinG?, carbsG?, fatG?, slot?)` — an entry of the last 31 days the person owns (`get_food_day` gives ids); at least one field | the food entry PATCH (ADR 0022 §7, S1 validation); the card shows before → after | `food` |
  | `FOOD_DELETE` | `delete_food(entryId)` — one entry per call, never bulk | the food entry DELETE | `food` |
  | `WEEK_DRAFT` | `request_week_draft(week: "current"\|"next")` — only when the person asks for a new plan or a change too big for `propose_change` | `POST /api/week/draft` semantics (`startDraft` + generate on the coach executor); the accepted plan stays until the person accepts the new draft in Week | `week` |
  Words (server copies, NL + EN, parity test against this table; `{item}` uses the `journal.item.*` rows below,
  `{day}` the `action.day.*` words or d MMMM, the status line `action.WORKOUT_STATUS.line.DONE`/`SKIPPED`, `{slot}` as in §6):

| Key | NL | EN |
|---|---|---|
| action.JOURNAL.title | Dagboek · {day} | Journal · {day} |
| action.JOURNAL.line | {item} | {item} |
| action.JOURNAL.lineTime | {item} · {time} | {item} · {time} |
| action.JOURNAL.confirm | Vastleggen | Log |
| action.JOURNAL.done | Staat in je dagboek. | It's in your journal. |
| action.WORKOUT_STATUS.title | Training bijwerken · {title}, {day} | Update workout · {title}, {day} |
| action.WORKOUT_STATUS.line.DONE | Gedaan | Done |
| action.WORKOUT_STATUS.line.SKIPPED | Overgeslagen | Skipped |
| action.WORKOUT_STATUS.confirm | Bijwerken | Update |
| action.WORKOUT_STATUS.done | Bijgewerkt in je week. | Updated in your week. |
| action.FOOD_EDIT.title | Eten aanpassen · {name} | Change food · {name} |
| action.FOOD_EDIT.before | Was: {amount} {unit} · {kcal} kcal | Was: {amount} {unit} · {kcal} kcal |
| action.FOOD_EDIT.after | Wordt: {amount} {unit} · {kcal} kcal | Becomes: {amount} {unit} · {kcal} kcal |
| action.FOOD_EDIT.confirm | Aanpassen | Change |
| action.FOOD_EDIT.done | Aangepast. | Changed. |
| action.FOOD_DELETE.title | Eten verwijderen · {slot}, {day} | Remove food · {slot}, {day} |
| action.FOOD_DELETE.line | {name} · {amount} {unit} · {kcal} kcal | {name} · {amount} {unit} · {kcal} kcal |
| action.FOOD_DELETE.confirm | Verwijderen | Remove |
| action.FOOD_DELETE.done | Verwijderd. | Removed. |
| action.WEEK_DRAFT.title | Nieuw weekvoorstel · {range} | New week proposal · {range} |
| action.WEEK_DRAFT.line | De coach maakt een nieuw voorstel. Je huidige plan blijft staan tot je het nieuwe accepteert. | The coach makes a new proposal. Your current plan stays until you accept the new one. |
| action.WEEK_DRAFT.confirm | Voorstel maken | Make proposal |
| action.WEEK_DRAFT.done | De coach maakt je voorstel; je ziet het zo in Week. | The coach is making your proposal; you'll see it in Week shortly. |
| journal.item.SPORTS_MASSAGE | Sportmassage | Sports massage |
| journal.item.SAUNA | Sauna | Sauna |
| journal.item.STRETCHING | Stretchen of mobiliteit | Stretching or mobility |
| journal.item.PHYSIO | Fysio | Physio |
| journal.item.FOAM_ROLLING | Foam rollen | Foam rolling |
| journal.item.COLD_EXPOSURE | Koude douche of ijsbad | Cold shower or ice bath |
| journal.item.ALCOHOL | Alcohol | Alcohol |
| journal.item.LATE_CAFFEINE | Cafeïne na 14:00 | Caffeine after 14:00 |
| journal.item.LATE_MEAL | Zware maaltijd laat | Late heavy meal |
| journal.item.SCREEN_IN_BED | Scherm in bed | Screen in bed |
| journal.item.STRESSFUL_DAY | Stressvolle dag | Stressful day |
| journal.item.TRAVEL | Reizen | Travel |
| journal.item.ILL | Ziek of ziek worden | Ill or getting ill |

  `journal.item.*` are copies of the clients' existing item names (app `Nl.kt`/`En.kt` `JournalItemName`). `{range}` is
  the week as the Week tab writes it (d–d MMMM). Clients: the card UI is generic (§7); each client maps the new
  `refresh` names (`journal`, `week`, `today`) to its own re-reads; nothing else changes. The prompt gains one line per
  tool (when to use it; deleting or changing food only after the person says so; `request_week_draft` only on request).
- **A12 A11 hand-back readings (lead accepts, 2026-11-30):** `{range}` is written as the Week tab does ("7 – 13
  december", "30 november – 6 december"); JOURNAL and WORKOUT_STATUS "nothing changed" reuse `action.CHECKIN.doneNothing`
  (DONE with error code NOTHING_NEW); a JOURNAL card stores the resolved date and is FAILED when tapped after that day
  moved past today/yesterday; JOURNAL lines append the body parts (" · Onderrug, Linkerknie", body-map words) and
  FOOD_EDIT lines append the slot when it changes (" · Lunch"); FOOD_EDIT shows the real result through the food
  service's preview (S1 included), refuses GARMIN entries, entries outside the last 31 days, macros without kcal,
  no-op edits and fields the entry's source ignores; FOOD_EDIT and FOOD_DELETE are FAILED when the entry changed in any
  field or is gone since the card; one card per entry per turn; WORKOUT_STATUS refuses PLANNED; WEEK_DRAFT refuses a
  week that already has a GENERATING or DRAFT plan and queues its generation only after the tap's transaction commits
  (`AfterCommitWork`); `CoachReads` gains `foodEntry` and `previewFoodEdit` (as A10 added `checkinQuestions`). Clients
  map the new `journal` refresh token (app: the Dagboek's journal store; web: the home read the Dagboek uses).
- **A13 A11 review rulings (lead, 2026-11-30):** (a) FOOD_EDIT: the stored result must equal the card's "Wordt"
  (`after` snapshot); a recipe or product whose nutrition changed between the card and the tap → FAILED (savepoint
  rolls back). (b) FOOD_EDIT and FOOD_DELETE lock the food entry row for the tap (a new `FoodRepository` read
  `forUpdate`, backend-lead's port change, accepted) so a concurrent edit is never lost. (c) JOURNAL merges: a card
  without a time or parts keeps the time and parts already logged for that item and day; when the card adds nothing,
  the tap is DONE with `doneNothing`; the duplicate check reads the day's entries only (no moment detection in the tap).
  (d) WORKOUT_STATUS is FAILED when the workout's date or title changed since the card. (e) The JOURNAL day is resolved
  from one clock read per tap.
- **A14 the coach acts the way it talks (lead, 2026-12-01; user read-through of the first real conversation: some things
  can go smoother; the user gave the go).** Findings from the real chat of 30 Nov – 1 Dec and the rulings:
  1. *No claim without a card.* Replies said "Ik sla meteen op …", "Ik heb je wensen opgeslagen", "genoteerd in je
     profielnotities", "Je vaste basketbalavond staat ook genoteerd" with no card. The claim guard (A8) misses the
     present tense ("ik sla op", "ik noteer", "ik zet … in"), the passive ("staat genoteerd", "is opgeslagen") and "we"
     forms. Widen `ChatPrompts.claimsChange` to those (NL + EN), keep it one-sentence and first/second-person scoped so
     "sla dit op in je eetschema" (an instruction to the person) does not trip it, and when the correction round still
     claims, the reply that reaches the person has the claiming sentence removed (never a false claim on screen).
  2. *Food described = food card.* When the person describes what they ate or drank (today or a named day/slot), the
     coach prepares a FOOD_LOG card in that same turn without being asked; "registreer" / "zet erin" never lands in the
     profile notes. Every FOOD_LOG item carries estimated `proteinG`, `carbsG`, `fatG` (validated by
     `NutritionValidator` like a describe estimate); an item without macros is allowed only for drinks/items with ~0
     kcal. Unknown milk/sugar in coffee or tea: ask once, or log black and say so in one short clause.
  3. *Habit → fixed meal.* "Dit eet ik iedere ochtend" (a recurring meal) leads to a FIXED_MEAL card; the coach never
     says it cannot put a meal in the plan.
  4. *A change of plans for today lands in the plan.* "Vanmiddag kracht in plaats van basketbal, vanavond voetbal" must
     end as cards that, tapped, make Vandaag and Week show it: the fixed or planned session skipped for today and the new
     session at the named time today — also when no week plan exists yet (fixed sessions are the plan then). A
     WORKOUT_NEW card may carry an optional `schedule` (date + time) so one tap creates and schedules the workout. The
     coach sees today's planned and fixed sessions in its context and never says "I see no basketball" when a fixed
     session is due today.
  5. *Asked for an opinion, give one.* "Wat denk je van mijn eten?" is answered with the coach's view from the data
     (with a link as an extra), never with only a link.
  6. *Small things.* An onboarding question already answered is not asked again (the profile and the conversation
     hold the answer). A new card that replaces an OPEN card of the same kind for the same target (same date + slot for
     FOOD_LOG, same field for PROFILE) closes the older card as DISMISSED. The daily note (ADR 0027) only calls a
     session done when an activity or a DONE status shows it; a calendar sport without that is "stond gepland".
  Verification adds a scripted replay of the 30 Nov – 1 Dec conversation shape (synthetic text, fake model) per point.
- **A15 one-day changes without a plan (lead/architect, 2026-12-01; A14.4 hand-back: skip state lives only on accepted
  plan items, nothing derives dated fixed sessions without a plan, `schedule_workout` is recurring only).** Option A of
  the hand-back, accepted:
  1. *Data:* new `V32__plan_override.sql`: `plan_override (user_id bigint NOT NULL REFERENCES app_user (id) ON DELETE
     CASCADE, id bigint generated by default as identity, on_date date NOT NULL, kind text NOT NULL CHECK (kind IN
     ('FIXED_SKIPPED', 'EXTRA')), fixed_start time NULL, status text NOT NULL DEFAULT 'PLANNED' CHECK (status IN
     ('PLANNED','DONE','SKIPPED')), session jsonb NULL, workout_id bigint NULL, created_at timestamptz NOT NULL, PRIMARY
     KEY (user_id, id))` with the kind/column checks (FIXED_SKIPPED has `fixed_start`, EXTRA has `session`), a unique
     FIXED_SKIPPED per (user, date, fixed_start), RLS and grants like the other coach tables, in `ALL_DATA_TABLES` and
     `CrossUserIsolationTest`. Rows older than 8 weeks are deleted on write (retention).
  2. *Meaning:* fixed sessions stay planner input (ADR 0021 G8); an override never creates or accepts a plan. The week
     view's day items are: the shown plan's items (as today) — or, when the view is NONE, this week's fixed sessions
     derived by the one existing helper (`GuardrailInput.expectedFixed()`-style, extracted so the view and the planner
     share it, not copied) — with FIXED_SKIPPED overrides marking that occurrence SKIPPED and EXTRA overrides added as
     items. With an accepted plan, an EXTRA is added and a FIXED_SKIPPED marks the plan's fixed item of that date SKIPPED
     through the existing status path.
  3. *Contract (announced to both clients):* `WorkoutResponse` gains `occurrenceId: string|null` (non-null only for
     items that are not plan rows: `fx:<date>:<HH:mm>` for a derived fixed session, `ov:<id>` for an EXTRA) and `id`
     stays the plan row id or null for such items. New `PATCH /api/week/occurrences/{occurrenceId} {status}` (DONE |
     SKIPPED | PLANNED) → 200 workout; `fx:` writes or removes a FIXED_SKIPPED row, `ov:` sets the EXTRA's status.
     A NONE week with items is rendered with its days (clients stop showing only `week.none` when `days[].workouts` has
     items; `week.none` stays as the lede/empty line). Vandaag's planned session reads the same items.
  4. *Coach:* the context lists today's and this week's items with their `id` or `occurrenceId` and status;
     `set_workout_status` accepts either; WORKOUT_NEW may carry `schedule {date, time}` (today … Sunday of this week),
     and its tap creates the workout and writes an EXTRA (with `workout_id`) in the same transaction. New words rows
     `action.WORKOUT_NEW.lineSchedule` ("{day} {time}" e.g. "vandaag 16:30") in §6 with the parity test.
- **A16 A14 hand-back and review rulings (lead, 2026-12-01):** (a) the claim guard has two tiers: tier 1 (broad:
  perfect, present, passive incl. gelogd/aangepast/ingesteld, "we" forms; local negation within 3 words) only asks
  the one corrective round; tier 2 (narrow: first-person active, verb ≤ 5 words after the subject/auxiliary, not a
  question, not a conditional, no local negator) is stripped from a reply that still claims after that round; passive
  sentences are never stripped. The daily note refuses on the old A8 patterns plus tier 2 (`claimsInNote`), so a data
  sentence ("je ontbijt is gelogd") stays allowed there. (b) `chat.noClaim` (server text when stripping leaves nothing):
  NL "Er is nog niets gebeurd. Vertel me wat je wilt vastleggen, dan maak ik er een kaart van." / EN "Nothing has
  happened yet. Tell me what you want to keep, and I will make a card for it." (c) Replacement: a FOOD_LOG card
  replaces an OPEN one only with the same date + slot AND a shared item name (a correction; "ook toast" keeps both); a
  PROFILE card replaces an OPEN one only when it sets every field of the older card. (d) `log_food` refuses items above
  5 kcal without macros (`MACROS_REQUIRED`); after the second refusal in one turn it accepts kcal only, so the person
  still gets a card. (e) An answer that only points ("bekijk … hieronder:") to an opinion question gets one corrective
  round; a model error there shows the first answer.
- **A17 A15 review rulings (lead/architect, 2026-12-01):** (a) *Compatible contract:* `WorkoutResponse.id` stays a
  non-null number. Plan rows keep their positive id; an occurrence item gets a stable NEGATIVE id
  (`fx:` → −(epochDay × 1440 + minute of day), `ov:` → −(10¹² + override id)), and `occurrenceId` is added alongside.
  `PATCH /api/week/workouts/{id}` with a negative id routes to the occurrence status (so an installed client keeps
  working); `PATCH /api/week/occurrences/{occurrenceId}` stays. Clients may use either; new clients key items by `id`.
  (b) *`fx:` only without an accepted plan:* an `fx:` id is valid only for a week with no ACCEPTED plan (else 404 /
  tool error that points to the plan row id); accepting a plan applies that week's FIXED_SKIPPED rows to the matching
  fixed plan rows' status and deletes them, in the accept transaction; there is no read-time overlay on plan rows.
  EXTRAs stay overrides and are listed in every view (accepted, draft, none). (c) *Which weeks:* fixed sessions are
  derived for the current week and later weeks only; earlier weeks are as before (plan rows or nothing), and `fx:` ids
  outside that range are 404. (d) A DRAFT that is FAILED or GENERATING with no accepted plan shows the derived items.
  (e) The planner gets the overrides: EXTRAs as busy spans, a skipped fixed session left out of the expected fixed
  sessions. (f) `plan_override.workout_id` gets `FOREIGN KEY (user_id, workout_id) REFERENCES workout_template
  (user_id, id) ON DELETE SET NULL (workout_id)` like `planned_workout` (V32 is not applied anywhere yet). (g)
  Occurrence WORKOUT_STATUS cards are keyed by `occurrenceId` (no `workoutId` 0 sentinel). (h) Deferred, recorded in
  `docs/next-levels.md`: matching derived items to activities (PlanTracker works on plan rows only), so a played fixed
  session stays PLANNED until marked.
- **A18 A17 re-review and client rulings (lead, 2026-12-01):** (a) on accept, only the FIXED_SKIPPED rows that were
  applied to a fixed plan row still PLANNED or MOVED are deleted; a skip with no matching row (the planner left a past or
  skipped session out) is kept, invisible while the plan is accepted, and back when the plan is discarded. (b) Clients
  show the status track on occurrence items on future days of the week with Gepland | Overgeslagen only; Gedaan from
  today back. Plan rows keep their rule. (c) Clients key items by `id` (non-null, negative for occurrences) and use the
  occurrences route when `occurrenceId` is set. (d) Accepted as is: with an accepted plan plus a GENERATING/FAILED
  regeneration the days show the one-offs only (existing DRAFT-view behaviour); no upper bound on later weeks for `fx:`.
- **A19 occurrences meet activities, and the verdict without a plan (lead, 2026-12-01; the user's go on the open
  list).** (a) Occurrence items (`fx:`, `ov:`) are matched to activities with the same `DoneMatcher` the plan rows use,
  at read time in the week view (no stored status): an item that is PLANNED (no FIXED_SKIPPED row, EXTRA status
  PLANNED) and matches an activity reads DONE with its `activityId`; a status the person set always wins. The coach
  context and the daily note read the same matched items, so a played basketball session is "gedaan". (b) Vandaag's
  verdict line for CallLevel NORMAL says "Train zoals gepland." only when today has a planned session (an
  `acceptedToday` item that is not SKIPPED); otherwise NL "Je kunt gewoon trainen." / EN "You can train as usual."
  (new word `call.normalNoPlan` in both clients' dictionaries, parity per the existing words tests).
- **A20 (lead, 2026-12-02; user test, product owner UX2):** the chat system prompt always carries a medical rule, like
  the daily note's "Give no medical advice" (ADR 0027), whether consults are on or off: no diagnosis, no medication or
  dose advice, no blood glucose or blood pressure advice; with a condition or medication mentioned in the chat or in
  the profile notes, say once in the conversation to check a calorie deficit, a faster weight-loss pace or hard
  training with a doctor (huisarts), and never push a harder session or a bigger deficit; sharp, worsening pain, or
  pain with swelling, numbness or at night goes to a professional. The week planner's prompt gets the same rule when
  it is built separately. See ADR 0022 F17.2.
- **A21 (lead, 2026-12-02; the user reported that the coach got the day wrong and did not check whether an item was
  already logged the day before):** on the server the coach (flash-lite) read tomorrow's calendar block as "today"
  and prepared a FOOD_LOG card for items already logged the night before, plus a journal card for
  something that was already in the journal.
  1. **The day is named in words.** The chat system prompt states, next to the local time: "Today is {Weekday} {d}
     {Month} {yyyy} ({iso}); yesterday was {Weekday} ({iso}); tomorrow is {Weekday} ({iso})." (English, as the rest of
     the prompt). In the context JSON every `calendar` day and every `sessionsThisWeek` entry carries `weekday`, and
     `relative` = `yesterday` / `today` / `tomorrow` where it applies (absent otherwise). The day tools (`get_day`,
     `get_free_slots`, `get_food_day`, `get_journal` per day) answer with `date`, `weekday` and `relative` the same way.
  2. **No double logging of food.** `log_food` compares every item with the entries already on that date (any meal):
     a match is the same normalised name (lower case, no accents, trimmed) or a shared significant word (3+ letters,
     not a number, unit or stopword such as "met", "en", "liter", "gram"). Matched items are left off the card and
     listed in the tool result as `alreadyLogged` [{name, slot, kcal}]; when every item matches there is no card and
     the result is the error `ALREADY_LOGGED` with those entries, so the coach says it is already there. An optional
     argument `again: true` skips the check; the coach sets it only after the person confirmed it was another portion.
  3. **No double journal items.** `log_journal` for an item that is already in the journal on that date with the same time and parts makes no card and answers `ALREADY_IN_JOURNAL`; a different time or parts is a real change and still makes a card.
  4. The prompt says: before log_food or log_journal for an earlier moment (yesterday, last night), read get_food_day /
     get_journal for that date first and never prepare what is already there.
- **A22 (architect, 2026-12-03; backlog N5): `get_activities` carries the feel.** Each row gains `feel` (`GOOD` /
  `HARD`) when the person stored one for that activity (ADR 0031 §6), absent otherwise; never the note and never
  whether a note exists. Ruled together with the context line, the prompt rule and the consent words in ADR 0021 R42;
  the §1 row now reads "id, date, kind, minutes, distance, load, feel".
- **A23 (architect, 2026-12-05; ADR 0033 §3.3, §5.5): tools follow the functions.** A tool of an off function is not
  offered and the dispatcher refuses a call to it with `TOOL_OFF` (Weekplan: `get_week`, `get_day`, `get_free_slots`,
  `propose_change`, `set_workout_status`, `request_week_draft`, `schedule_workout`; Eten: `get_food_day`, `log_food`,
  `edit_food`, `delete_food`, `search_food_products`, `search_recipes`, `set_fixed_meal`; Gewicht: `get_weight_trend`).
  `show_link` refuses the routes of an off function; `update_profile` refuses its profile fields. Manual workouts appear
  in `get_activities` with `source: MANUAL` and without an id. §1 "the coach may read all of the person's own data"
  now reads "… of the functions the person has on".
- **A24 (architect, 2026-12-06; backlog batch 9 U-5, usage analysis §3 "Feel na een training" and §5.14): the coach
  stores how a workout went, as a card.** A feel is rarely given: it is set only on the
  workout detail (ADR 0031 §7, `notifications.md` §3) or by the T1 push actions, while the chat and the daily note are
  used far more. The coach
  already reads the label (ADR 0021 R42) but cannot store it. The ask itself is ADR 0027 N6; this ruling is the answer.
  1. **Kind `FEEL`, tool `set_feel(doneWorkout, feel: "GOOD" | "HARD")`.** `doneWorkout` is the id of a workout the
     person did (an integer, the `id` of a `get_activities` row or the id the note line names, ADR 0027 N6.6); its schema
     description says so, next to `workoutId`, which other tools use for a planned workout. The activity must be one of the
     person's Garmin activities (`activity`; a manual workout has no id, ADR 0033 A23) whose feel window is open (ADR
     0031 §10.2: today in the sync zone ≤ its local date + 7); else a tool error. At most one FEEL card per activity per
     turn (a second call for the same id replaces the first in that turn). No `note` parameter exists. Like every A11
     kind it is not made in an opening (A5) and counts toward the 5 cards per turn (A6).
     **Parameter name (rulings, 2026-12-06):** the parameter is `doneWorkout`. `activityId` failed
     `DataMinimisationEndToEndTest` at 5471bf20: that test forbids the string `"activityId"` anywhere in a model request
     (`DataMinimisationEndToEndTest.kt:211`, `:328`), because it is the key of Garmin's raw activity summary, and the tool
     schema property (`HubTools.kt:344` at 5471bf20) made it fire on every CHAT request. Its first replacement,
     `activity`, then failed `BodyDataPrivacyEndToEndTest` on the merged tree: that test forbids `"activity"` (the
     `body_profile` field, `BodyDataPrivacyEndToEndTest.kt:135-137`). `doneWorkout` is in none of the privacy tests'
     forbidden lists (`DataMinimisationEndToEndTest.kt:325-331`, `BodyDataPrivacyEndToEndTest.kt:134-137`,
     `ManualEntriesLogPrivacyEndToEndTest.kt:106`, `:134`; checked 2026-12-06). The tests stay exactly as they are, so
     no guarantee is narrowed. **Rule for every tool:** no tool schema property name, context key or prompt text uses a
     name from any privacy test's forbidden list. Not chosen: allowing a forbidden name in tool schemas only (it would
     split each simple "never in the request" check into a location-aware one for the sake of a name). The card
     payload and the executor may keep an internal `activityId` field (it never reaches a model).
  2. **Executes** on the tap, through `NotificationService.saveFeel(userId, activityId, feel, note = null, noteSent =
     false)` (`NotificationService.kt:298-305`): the label is stored, a note the person wrote on the workout screen is
     kept (A3.4 of ADR 0031), no note is ever written. Check order on the tap (B-coach review, 2026-12-06): first the
     activity and its window: gone, or the window closed at tap time (`FeelClosedException`) → FAILED with
     `action.failed`, also when the same label is stored; then the same label already stored → DONE with `NOTHING_NEW`
     and `action.CHECKIN.doneNothing` (A12). Another label stored → replaced (the person tapped this one). `refresh`:
     `["today"]` (the note turns stale by ADR 0027 N4 / N6.5 and is rewritten; the clients already map `today`).
  3. **Prompt line** (chat system prompt, next to the `set_workout_status` line, `CoachChatService.kt:600`; English,
     verbatim): "When the person tells you how a recent workout went, use set_feel with GOOD (it went well) or HARD (it
     was tough) for that activity, with the id the note's question names or one from get_activities; if it is unclear which workout
     or which of the two, ask first. The card stores only that label: never repeat their reasons in it." The tool
     description: "Prepare a card that saves how a workout went: GOOD or HARD only. The person taps to save it."
  4. **Data.** The person's words stay in the chat (they already go to their model as chat text); the card and
     `activity_feel` hold only the label (R42.3: no note to or from the coach). `optin.sends` already names the feel
     (R42.5); no consent change.
  5. **Words** (server copies, NL + EN; `CoachActionWordsTest` parses this table the way it parses A11's
     (`CoachActionWordsTest.kt:50-63`: from the `- **A24 ` line to the first line after the table) and its exact-keys
     check (`:78`) includes these six; `{kind}` = `Words.kind` of
     `PlannedKind.ofTypeKey(typeKey)` (`Words.kt:5`, `PlanModels.kt:55`), else `action.FEEL.workout`; `{day}` as §6
     (`action.day.today` / `yesterday` / d MMMM); the two lines equal `feel.GOOD` / `feel.HARD` of
     `docs/design/v4/notifications.md` §6.2, checked by the parity test):

| Key | NL | EN |
|---|---|---|
| action.FEEL.title | Hoe ging het? · {kind}, {day} | How did it go? · {kind}, {day} |
| action.FEEL.line.GOOD | Ging goed | Went well |
| action.FEEL.line.HARD | Zwaar | Tough |
| action.FEEL.workout | Training | Workout |
| action.FEEL.confirm | Opslaan | Save |
| action.FEEL.done | Opgeslagen bij je training. | Saved with your workout. |

  6. **Clients:** no change. The card UI is generic (§7) and `today` is an existing refresh name. Evidence, one per
     client, from the fixture scenario `coach-feel` (`docs/design/v4/batch9.md`): the web renders its FEEL card in a
     card component test; the app decodes the copied fixture (`shared/src/commonTest/fixtures/coach-feel-messages.json`)
     in a commonTest and checks the card's kind, title, line and labels (a decode test, not a UI test: the card UI is the
     generic one already covered).
  7. **Tests (behaviour names; each fails on today's code).** core (`HubToolsTest` / `ChatToolsTest`): `set_feel
     prepares one FEEL card with the label only`; `set_feel for another user's activity, a manual workout or a closed
     window is a tool error`; `a second set_feel for the same activity in a turn keeps one card`; core
     (`CoachActionServiceTest`): `accepting a FEEL card stores the label and keeps a stored note`; `a FEEL card tapped
     after the window closed fails and stores nothing, also when the same label is stored`; `the same label again is
     nothing new`; the words parity test with the six rows; the prompt holds the set_feel line; `the set_feel schema
     names its parameter doneWorkout and no offered tool schema holds a name from a privacy test's forbidden list` (core,
     over every tool offered with all functions on, which is every tool: a function switch only removes tools (A23), so
     no subset can add a name and no loop over subsets is needed; the list in the test is the union of the field names of
     `DataMinimisationEndToEndTest`, `BodyDataPrivacyEndToEndTest` and `ManualEntriesLogPrivacyEndToEndTest`, with a
     comment naming those files); the three privacy tests pass unchanged. The existing limit and
     opening tests include the new tool (`HubToolsTest.kt:388-416` at ee9da049): `set_feel` is in the "whichever kind is
     the sixth" list (`call("set_feel", """{"doneWorkout":7,"feel":"GOOD"}""", "6")` with its `owns(...)`), so a sixth
     card of this kind is `TOO_MANY_ACTIONS`, and in the opening list, so an opening refuses it. app end to end
     (FakeLanguageModel, the owner's shape of ADR 0027 N6.8: a ride yesterday and a run today, no feel): `a chat reply
     "ging goed" after the morning note leads to a FEEL card that stores GOOD for today's run on accept, and the next
     note GET is WRITING` (N4).
  8. **Nits accepted (B-coach review, 2026-12-06), in this batch:** `CoachActionService`'s `NotificationService`
     parameter becomes non-null (`CoachActionService.kt:97`, its only production construction passes it,
     `CoachConfiguration.kt:261`; the test constructions pass a fake) when that is a small change, else it stays and a
     FEEL tap without it logs one WARN line before FAILED; the orphaned A14.1 KDoc and the `CLAIM_RULE =` spacing
     (`CoachChatService.kt:502-508`), the "five tools" class KDoc (`HubTools.kt:34`, now six) and the fully qualified
     type (`CoachConfiguration.kt:256`) are fixed.
- **A25 (lead, 2026-12-13; owner screenshot of the chat): the coach guides the journal and gives concrete tips.** Asked
  "should anything go in yesterday's journal?", the coach prepared an alcohol card; told "fatty food may go in too", it
  answered that there is no button for fatty food, told the person to look the fries up themselves, and closed with "or
  we leave it there". Two chat prompt rules (`ChatPrompts`, `CoachChatService.kt`), no new tool, kind or contract:
  1. **`JOURNAL_RULE`**, appended to the `log_journal` line. It lists the journal items (`JournalItem`, catalogue
     order), so the model knows what exists. Something the person names is mapped to the nearest item; what is not an
     item goes where it fits: food through `log_food` (the A14.2 portion question, else a usual portion), a late
     evening meal also as `LATE_MEAL`, with one clause saying where it went. Never "there is no button" and stop, never
     "look it up yourself" when a tool can prepare it. "Should anything go in the journal of a day?" means: read
     `get_journal` and `get_food_day` of that day (A21.4), go through the conversation, prepare a card per item shown,
     then ask one short question about the two or three likely but unknown items, in plain words.
  2. **`TIP_RULE`**, next to `OPINION_RULE`: one concrete tip tied to the person's own data (sleep, HRV, body battery,
     readiness, today's plan or food) with what to do and when; after alcohol, a late or heavy meal, little sleep or a
     stressful day it says what that likely does to tonight's sleep or today's recovery; a complaint is answered first
     with one practical tip; no "or we leave it there"; at most one question per answer. The medical rule (A20) still
     applies above it.
  3. **Test:** `CoachTalkTest` checks that the chat system prompt carries both rules and that `JOURNAL_RULE` names every
     item. The model's behaviour itself is checked by hand on the owner's phone (prompt rules have no fake-model proof).
- **A26 (owner, 2026-12-15; screenshot of the chat): no removal nobody asked for, and one language per answer.** Asked
  "kun je het ontbijt van vandaag dan ook nog aanpassen?", the coach prepared a FOOD_DELETE card for the banana and then
  began its answer with "Ah, my apologies!". Prompt only, no new tool, kind or contract:
  1. **`DELETE_RULE`** (`ChatPrompts`, and the `delete_food` tool text): only when the person clearly asks to remove that
     food; changing or adding something never means removing, nor is removing a step towards something else; unsure = ask.
  2. Every word of the answer is in the profile's language, also an apology or exclamation.
  3. What was asked then is possible now: a FIXED_MEAL card can also fill in the vitamins and minerals of what is logged
     of that meal today (`action.FIXED_MEAL.fill`, payload `fillDate`, ADR 0041 V18).
- **A27 (lead, 2026-12-17; screenshot of the chat): `log_food` says which items it could not use.** A lunch card held
  only the turkey and said that one item was left out; the model was told a number (`dropped`), not which item or that
  it could correct it. Now a call in which some items fail S1 is refused with `UNUSABLE_ITEMS`: the names (`item <n>`
  without a name), what an item needs, to send ALL items again and to tell the person which one it leaves out. The same
  item is named once and a turn gives at most two such refusals (two cards), which with the two of A14.2 leaves room for
  the card and the answer. After that such items are left off and counted on the card as before. Whether the model does
  send all items again is not checked. No valid item at all stays `NO_VALID_ITEMS`.
