# ADR 0026: Coach consults and the workout builder

- Status: accepted (2026-11-30). User: "Workoutbuilder. Deze stond ooit gepland. Werken je workouts voor je? Zijn er
  zaken die je nog kunt aanpassen, variëren etc." — "Met name dynamisch op basis van mijn vragen/hulp/frustraties" —
  example: stiff shoulders and hips noticed in yoga → the coach and the person conclude together that mobility work, or
  strength work that seeks end range, belongs in the week, with examples of how each goes and what it gains — and
  "Neem dit voorbeeld niet letterlijk als einddoel. Met name het voorbeeld van de vraagstelling en wat daaruit kan
  volgen is belangrijk." The person follows workouts on the watch (Forerunner 970); delivery to the watch is phase 2
  (a personal Connect IQ app downloading FIT workouts; research 2026-11-30, see §7).
- Builds on ADR 0025 (the coach as the hub: reads everything, changes through cards you tap), ADR 0016 (curated
  exercise library with photos, NL instructions, muscles, Garmin exercise ids), ADR 0015 (strength sets from FIT),
  ADR 0021 (week plan, fixed sessions, guardrails, chat), ADR 0019 (per-user data, RLS).

## Context
The coach can talk, read and prepare food and profile cards, but it cannot turn "I'm stuck / it hurts / I'm stiff /
I'm bored" into a different training. Workouts exist only as planned slots (kind, minutes, intensity) and as Garmin
workouts the app cannot edit. What is missing is (a) a way of coaching a question to a conclusion and (b) a workout
the coach can compose, vary and put in the week.

## Decision

### 1. The consult: from a question to a change (prompt pattern + a stored focus)
- The system prompt gains a **consult pattern** the coach follows whenever the person raises a goal, complaint,
  observation or frustration about training or the body:
  1. **Explore**: ask one or two focused questions at a time (where, when, how often, since when, what was tried,
     pain or only stiffness, what matters most) and look at the data with the read tools (activities, strength sets,
     body spots, check-ins, journal, readiness).
  2. **Conclude together**: say in plain words what you think is going on and why (cite the data), and check it with
     the person ("klopt dat?").
  3. **Offer 2–3 options**, each with what it gains, what it costs (time, fatigue, risk) and what it replaces.
  4. **Let the person choose**; then prepare the cards that make the choice real (§2–§4).
  5. **Record a focus** (card, §3) so the coach comes back to it.
  Pain that is sharp, worsening, or with swelling, numbness or night pain → the coach advises seeing a professional
  and prepares nothing that loads the area (ADR 0016's careful rules apply).
- Never more than one consult per turn; the coach does not jump to step 4 without the person's answer.

### 2. Workouts (the builder)
- A **workout** is the person's own template, stored by the server (V28 `workout_template`, user-first key, RLS,
  grants per ADR 0021 R14): `{ id, name (1..80), kind: STRENGTH|MOBILITY|PLYOMETRIC|RUN|MIXED, minutes (5..180),
  focusId|null, steps: [step] (1..30), createdAt, updatedAt }`.
- A **step**: `{ exerciseId|null, name (1..80), garmin: "CATEGORY.NAME"|null, sets (1..10), reps|null (1..100),
  holdSeconds|null (5..600), durationSeconds|null (10..3600), perSide (bool), weightKg|null (0..400), restSeconds
  (0..600), how|null (≤ 400, the coach's own instructions when the step is not from the library), why (1..200, what
  it gains, in the person's language) }`; exactly one of reps / holdSeconds / durationSeconds. A library step takes
  `name`, photos, instructions and `garmin` from the library (ADR 0016); a step without `exerciseId` is the coach's own
  (shown with `how` and without photos, marked `workout.ownStep`).
- **Validation** (one core function, used for coach cards and for edits): the limits above; a step on a body part
  with an open spot in REST mode, or an exercise whose `avoidParts` holds an open spot, is refused (ADR 0016).
- **Library growth**: the curated set grows with a `PLYOMETRIC` role and strength moves that work through range (e.g.
  deep goblet squat, split squat, Cossack-style lateral squat where upstream has it, Jefferson-style loaded flexion only
  with `gentle: false`), target ≤ 220 items, same import tool, same rules and photo budget (ADR 0016 §1). Moves the
  upstream lacks stay coach steps (`how`).

### 3. Coach actions (ADR 0025 mechanism; cards the person taps)
| Kind | Tool | Executes |
|---|---|---|
| `FOCUS` | `set_focus(topic, conclusion, reviewInDays?)` | stores a focus `{id, topic (≤200, the person's words), conclusion (≤500), status ACTIVE, reviewOn (today + 14 days default, 3..60), createdAt}` (V28 `coach_focus`) |
| `WORKOUT_NEW` | `propose_workout(name, kind, minutes, steps[], focusId?)` | stores the workout |
| `WORKOUT_CHANGE` | `change_workout(workoutId, steps[]?, name?, minutes?)` | replaces the given fields (the card lists what changes: added, removed, dose changed) |
| `WORKOUT_SCHEDULE` | `schedule_workout(workoutId, weekdays[], start?, intensity?)` | adds or replaces profile fixed sessions (ADR 0021 §5) that point to the workout (`workoutId` on the fixed session), so the planner places it every week |
| `FOCUS_CLOSE` | `close_focus(focusId, outcome)` | status CLOSED with a one-line outcome |
- New read tools: `search_exercises(query?, role?, muscles[]?, equipment[]?, gentle?)` (max 20, the library fields the
  coach needs: id, name, role, muscles, equipment, gentle, garmin, a one-line summary), `get_workouts()` (the person's
  workouts and where they are scheduled), `get_focus()` (active focuses and those due for review).
- The context lists active focuses; a focus whose `reviewOn` has come is marked due, and the coach opens with it on the
  person's next message ("Twee weken geleden spraken we af … hoe gaat het?"), then closes, keeps or changes it (cards).
- Card texts are server-rendered (ADR 0025 §6), words in §6 below.

### 4. In the week, on Vandaag and while training
- A fixed session with a `workoutId` plans a workout of the workout's kind and minutes; the planned workout carries
  `workoutId` (week JSON `workouts[].workoutId|null`). Existing fixed sessions without it are unchanged.
- **Workout page** (both clients): name, minutes, the focus it serves, and the steps in order — photo(s) and
  instructions for library steps, `how` for own steps, the dose ("3 × 10", "3 × 30 s per kant", "20 kg"), rest and the
  `why` — plus "Gedaan" for that day's planned workout (existing PATCH status DONE) and a link to the coach ("Vraag de
  coach om dit aan te passen", prefilled message).
- Reached from Vandaag's plan row, the Week day and Settings › Coach › Workouts.
- **Settings › Coach**: "Workouts" (list; open = workout page; rename, remove; change a step's dose; remove a step;
  reorder) and "Focus" (active and closed focuses; close one). Adding steps goes through the coach (it knows the library
  and the person's spots); this is the documented limit of v1. Every setting stays editable in the app (R32).

### 5. REST (both clients copy it)
- `GET /api/workouts/templates` → `{ "workouts": [workout…] }`; `GET /api/workouts/templates/{id}` → workout (steps
  enriched with `photos` count and `instructions` for library steps in the request language) | 404.
- `PATCH /api/workouts/templates/{id}` `{name?, minutes?, steps?}` (whole steps array when given; validated §2) → 200 |
  400 `INVALID_WORKOUT` (+`field`) | 404. `DELETE` → 204 (fixed sessions pointing to it lose their `workoutId`).
- `GET /api/coach/focus` → `{ "focus": [focus…] }`; `POST /api/coach/focus/{id}/close {outcome?}` → 200 focus.
- Exercise photos: the existing ADR 0016 photo endpoint.
- Week JSON: `workouts[].workoutId|null`; profile fixed sessions: `workoutId|null` (absent in a PUT keeps it).

### 6. Words
Server card words (ADR 0025 §6 style; server copies + parity test):
| Key | NL | EN |
|---|---|---|
| action.FOCUS.title | Focus vastleggen · {topic} | Set a focus · {topic} |
| action.FOCUS.line | Terugkijken op {date} | Look back on {date} |
| action.FOCUS.confirm | Vastleggen | Set |
| action.FOCUS.done | Vastgelegd. De coach komt erop terug. | Set. The coach will come back to it. |
| action.WORKOUT_NEW.title | Nieuwe workout · {name}, {minutes} min | New workout · {name}, {minutes} min |
| action.WORKOUT_NEW.confirm | Bewaren | Save |
| action.WORKOUT_NEW.done | Bewaard bij je workouts. | Saved to your workouts. |
| action.WORKOUT_CHANGE.title | Workout aanpassen · {name} | Change workout · {name} |
| action.WORKOUT_CHANGE.confirm | Aanpassen | Change |
| action.WORKOUT_CHANGE.done | Aangepast. | Changed. |
| action.WORKOUT_SCHEDULE.title | Inplannen · {name}, {days} | Schedule · {name}, {days} |
| action.WORKOUT_SCHEDULE.confirm | Inplannen | Schedule |
| action.WORKOUT_SCHEDULE.done | Staat nu in je week. | Now in your week. |
| action.FOCUS_CLOSE.title | Focus afsluiten · {topic} | Close focus · {topic} |
| action.FOCUS_CLOSE.confirm | Afsluiten | Close |
| action.FOCUS_CLOSE.done | Afgesloten. | Closed. |
| action.step.line | {name} · {dose} | {name} · {dose} |
| action.step.added | + {name} · {dose} | + {name} · {dose} |
| action.step.removed | − {name} | − {name} |
| action.WORKOUT_CHANGE.name | Nieuwe naam: {name} | New name: {name} |
| action.WORKOUT_CHANGE.minutes | Duur: {minutes} min | Length: {minutes} min |
| action.WORKOUT_SCHEDULE.line | {weekday} {start} · {name} · {minutes} min | {weekday} {start} · {name} · {minutes} min |
| action.step.rest | {name} · {seconds} s rust | {name} · {seconds} s rest |
| action.WORKOUT_CHANGE.order | Nieuwe volgorde | New order |
Client words (both clients; verbatim + parity test):
| Key | NL | EN |
|---|---|---|
| workout.title | Workout | Workout |
| workout.list | Workouts | Workouts |
| workout.empty | Nog geen eigen workouts. Vertel de coach wat je wilt verbeteren; samen stellen jullie er een samen. | No workouts of your own yet. Tell the coach what you want to improve; together you'll put one together. |
| workout.focus | Voor: {topic} | For: {topic} |
| workout.why | Waarom | Why |
| workout.how | Zo doe je het | How to do it |
| workout.ownStep | Uitleg van de coach | The coach's description |
| workout.rest | {seconds} s rust | {seconds} s rest |
| workout.perSide | per kant | per side |
| workout.done | Gedaan | Done |
| workout.askCoach | Vraag de coach om dit aan te passen | Ask the coach to change this |
| workout.askCoachText | Kun je mijn workout "{name}" aanpassen? | Could you change my workout "{name}"? |
| workout.rename | Naam wijzigen | Rename |
| workout.remove | Workout verwijderen | Remove workout |
| workout.removeNote | Hij verdwijnt ook uit je vaste trainingen. | It also leaves your fixed sessions. |
| workout.reorder | Volgorde wijzigen | Reorder |
| workout.removeStep | Oefening verwijderen | Remove exercise |
| workout.edit | Bewerken | Edit |
| workout.sets | Sets | Sets |
| workout.reps | Herhalingen | Reps |
| workout.seconds | Seconden | Seconds |
| workout.notFound | Deze workout bestaat niet (meer). | This workout doesn't exist (any more). |
| workout.loadsSpot | Belast je {part}. Vraag de coach om een alternatief. | Loads your {part}. Ask the coach for an alternative. |
| focus.title | Focus | Focus |
| focus.active | Waar je nu aan werkt | What you're working on |
| focus.closed | Afgerond | Done |
| focus.review | Terugkijken op {date} | Look back on {date} |
| focus.close | Afsluiten | Close |
| focus.empty | Nog geen focus. Die ontstaat in een gesprek met de coach. | No focus yet. It comes out of a talk with the coach. |
Dose format (both sides): reps `{sets} × {reps}`, hold `{sets} × {holdSeconds} s`, duration `{minutes} min` or
`{seconds} s`; `per kant` / `per side` appended when `perSide`; weight ` · {weightKg} kg` when set.

### 7. Phase 2 (own ADR): on the watch
The person follows workouts on a Forerunner 970. Garmin's Personal API cannot create workouts and Garmin Connect
cannot import workout files; a personal Connect IQ app can download a FIT workout (`makeWebRequest` FIT response →
`PersistedContent.getAppWorkouts()` → Garmin's workout player; FR970 is listed for these APIs) and installs without a
cable as a beta app via the developer dashboard. The step model above maps 1:1 to FIT `workout_step` (reps / time
durations, repeat for sets, `exercise_category`/`exercise_name` from `garmin`, `exercise_title` messages for names).
Phase 2 adds: a FIT encoder (Garmin FIT Java SDK, in `garmin-client`), a watch token (write-only, scoped to workout
downloads), `GET /api/watch/...` endpoints, and the Connect IQ app (`watch/`), plus the person's one-time Garmin
developer account and beta upload.

## Rulings (implementation, lead)
- **B1 JSON additions:** a workout carries `focus: {id, topic}|null` and `schedule: [{weekday, start}]` (the fixed
  sessions that point to it); `GET …/templates[/{id}]?lang=nl|en` picks the instruction language (default: the
  profile's). Errors: 400 `INVALID_WORKOUT` with `field` (e.g. `steps[0].sets`, `steps[0].exerciseId` for an open
  spot), 404 `WORKOUT_NOT_FOUND` / `FOCUS_NOT_FOUND`; closing a closed focus returns it unchanged (200).
- **B2 refresh tokens** (ADR 0025 §5 vocabulary grows): `focus` (re-read focuses) and `workouts` (re-read the workout
  list/page); WORKOUT_CHANGE and WORKOUT_SCHEDULE also send `profile` and `week`.
- **B3 card lines:** a dose-changed step renders `action.step.line` with the new dose; name and length changes render
  the new `action.WORKOUT_CHANGE.name/.minutes` rows; schedule lines `action.WORKOUT_SCHEDULE.line` (weekday lower-case
  short name as F15.8).
- **B4 same-turn focus:** a `propose_workout` prepared in the same turn as `set_focus` is linked to that focus when
  both are tapped (the FOCUS first); tapped before it, the workout is saved without a focus. A workout prepared in a
  turn has no id until tapped, so change/schedule happen in a later turn (the prompt says so). One FOCUS card per turn.
- **B5 scheduling:** only workouts of 10–120 minutes can be scheduled (the fixed-session rule); default start 18:00
  when it fits the person's hours, else their earliest start. PLYOMETRIC plans as kind STRENGTH, MIXED as OTHER. Fixed
  sessions keep the workout's name, length and kind in step on edits; deleting a workout only clears the link (also
  on planned workouts). A profile PUT without `workoutId` keeps the link of the stored session with the same weekday
  and start; `null` removes it; another person's id → 400 `INVALID_PROFILE`.
- **B6 validation scope:** library steps and own steps with a Garmin key are checked against open spots; free-text
  steps cannot be judged (the prompt covers them). Existing steps are not re-judged on edits, so a person can always
  remove or reorder after a spot opens. `search_exercises` leaves out what validation would refuse.
- **B7 library:** 155 exercises (12 PLYOMETRIC with knee/ankle/achilles or wrist/hand `avoidParts`, 9 range-seeking
  STRENGTH `gentle: false`, 2 MOBILITY, 1 STRETCH added; nothing existing changed; 9.4 MB photos). A Cossack squat is
  not upstream and stays a coach step.

- **B8 safety (review, must-fix):** the validation follows ADR 0016's spot rules in full, not a subset: a REST spot
  refuses steps whose primary ∪ secondary muscles overlap the spot's `partMuscles`; a GENTLE spot, and any spot that
  holds weight, accepts only `gentle` steps among those that overlap it; `avoidParts` always refuses. `search_exercises`
  follows. Existing steps are exempt only on the person's own PATCH and only while unchanged (identity
  `exerciseId ?: garmin + name`); a coach WORKOUT_CHANGE re-judges every step whose dose goes up (more sets, reps,
  hold, duration or weight). The prompt says plainly that steps without `exerciseId` are NOT checked: never write one
  that loads a body part with an open spot, and no jumps, hops or bounds with a knee, ankle or achilles spot.
- **B9 profile links:** a PUT naming the person's own workout id that no longer exists drops the link (no 400; only
  another person's id is 400); for a linked session the server takes minutes, kind and title from the workout (a
  stale form never writes old values back). Clients send `workoutId: null` for a new session.
- **B10 changes:** WORKOUT_CHANGE compares whole steps and their order: rest changes render `action.step.rest`, an
  order change `action.WORKOUT_CHANGE.order`; repeated exercises are compared by position, not collapsed.
- **B11 dose:** a duration step with more than one set reads `{sets} × {minutes} min` / `{sets} × {seconds} s`;
  numbers use the language's format on both sides (NL `12,5 kg`).
- **B12 library:** `Groiners` is PLYOMETRIC with avoidParts knee/ankle/achilles(+ wrist/hand); `Fast_Skipping` gains
  `knee`.
- **B13 open spots on saved workouts:** GET workout marks each step that loads an open spot (`loadsSpot:
  "<part word>"|null`, same rules as B8); the page shows `workout.loadsSpot` under it. The planner still places the
  session (the person decides).

## Consequences
- Training questions get a conversation that ends in a concrete, tapped change, and a promise to look back.
- The person's workouts live in GarminCoach, visible with photos and the reason for each exercise; the watch follows in
  phase 2.
- More model output is stored (step `how`, `why`, focus texts): cleaned like other model text, length-capped, and only
  saved after the person's tap.
