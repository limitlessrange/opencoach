# ADR 0035: Lichaam, Gevoel, Hoofd in Energie (replaces the daily fatigue check)

Status: **Accepted** (owner, 2026-12-07: go to build; Q1 ask again, Q2 as proposed). Proposed by the
architect, 2026-12-07. The items were approved by the owner on 2026-12-07:
the v2 table of `agent-os/specs/2026-12-07-three-batteries/shape.md` (1 fixed + 6 rotating statements per part, the
Dutch wording final). The open questions at the end carry a default; none blocks a batch. Build plan: `plan.md` in the
same folder. Words: §7 (the only source; parity tests parse it).

## Context
Some people who use Energie work with three "batteries" (body, feeling, mind) from an existing method. The owner asked
to bring that into Energie with better questions than that method's own app (shape.md "Wish"). That method is a registered
trademark and its questionnaires are proprietary: **we use our own statements only, and no screen, word, key, log line
or document shown to a user names that method or says "Drie Batterijen"** (§7, EB11).

What exists and what this ADR builds on (read in the code, 2026-12-07):
- **The check:** `fatigue_check` (one row per user and date, `level` 1-5 NOT NULL, `over_limit` nullable;
  `backend/app/src/main/resources/db/migration/V51__energy_log.sql:41-49`), written by `FatigueCheckService`
  (`backend/core/src/main/kotlin/dev/opencoach/core/energy/EnergyLogServices.kt:141-180`; the today-or-yesterday rule
  is `editableDate`, `:170-175`), REST `PUT/DELETE /api/energy/check/{date}`
  (`backend/app/src/main/kotlin/dev/opencoach/app/web/EnergyLogController.kt:80-90`), shown in the day response's
  `check` (`backend/app/.../web/EnergyResponse.kt:209`).
- **Insights:** `EnergyMetric` (`backend/core/.../energy/EnergyPatterns.kt:17-23`) with `FATIGUE_NEXT` and
  `FATIGUE_SAME` fed by the fatigue series (`:105-111`); logging days = a moment or a check (`:116-117`); the headline is
  the best metric per item in enum order (`:182-186`); only CLEAR cards are shown (`:207`, ADR 0034 D15). Margins come
  from `EffectSeries.observationOf` (28-day SD when valid and > 0, else the fixed margin;
  `backend/core/.../insights/InsightsService.kt:331-337`).
- **Clients drop an unknown metric:** web `frontend/lib/api.ts:2657` (`ENERGY_METRICS`) and `:2708` (a card with an
  unknown metric is dropped); app `mobile/shared/.../api/EnergyDayDto.kt:211` (`UNKNOWN` via `LenientEnumSerializer`) and
  `mobile/shared/.../text/EnergyShown.kt:26` (filtered out). So new metric values are additive for old clients.
- **Consent:** `EnergyConsent.CURRENT_VERSION = "energie-1"` (`backend/core/.../energy/EnergyModels.kt:7`). The web posts
  its own built-in version (`frontend/components/energy/EnergySheet.tsx:20`). The **app posts the version the server
  returned** (`mobile/shared/.../state/EnergyStore.kt:189-190`), so an old app would accept a new text while showing the
  old one (fixed in BT5, §4.1).
- **Wipe and tables:** the wipe's statements (`backend/app/.../persistence/JdbcEnergyRepositories.kt:88-116`);
  `ENERGY_TABLES` (`backend/app/src/test/.../support/DataTables.kt:63`); the wipe test seeds the check through
  `PUT /api/energy/check` (`backend/app/src/test/.../web/CrossUserIsolationTest.kt:1109`), and the isolation cases list
  that endpoint (`:550-551`, `:939-942`).
- **Never-list:** `PushWordsTest.energyNeverWords` parses ADR 0034 §12 rows and adds the medication and over-limit words
  (`backend/core/src/test/.../notify/PushWordsTest.kt:196-206`). The DEBUG log test is in `EnergyLogEndToEndTest.kt:441-468`.
- **Words tool:** `tools/words.mjs` reads every `| key | NL | EN |` row from the heading `### <n>.` to the next heading of
  the same or a higher level, exactly three cells per row (cells split on " | "), and refuses a raw U+00A0/U+00AD
  (`tools/words.mjs:27-48`). It fills one generated block per web file and two (NL, EN) per Kotlin file, so these words get
  their own dictionary files (§9).

The next free migration is **V53** (last: `V52__energy_low_push.sql`).

## Decision

### 1. The three parts, the statements, the daily mix, the score
1. **Parts** (enum `Battery`, this order): `BODY` Lichaam, `FEELING` Gevoel, `MIND` Hoofd. In code and the contract the
   word "battery" is internal; the UI never says "batterij" (§7, EB11). Garmin's Body Battery stays its own line and is
   never called "Lichaam" (§3).
2. **Statements** (enum `BatteryItem`, 21 values). A key is **stable forever**: it is what is stored. Rewording a statement
   changes only its words row (a dated amendment of §7), never the key; a statement that is retired keeps its key in the
   enum (flag `retired`) and in the database CHECK, so old answers keep their meaning and old scores never change. The
   words are in §7.2 (today) and §7.3 (yesterday).

| key | part | role |
|---|---|---|
| `BODY_STRENGTH` | BODY | fixed (anchor) |
| `BODY_WOKE_RESTED` | BODY | group A |
| `BODY_WALK` | BODY | group A |
| `BODY_AFTER_BREAK` | BODY | group B |
| `BODY_PAIN` | BODY | group B |
| `BODY_MOVE` | BODY | group C |
| `BODY_LIGHT` | BODY | group C |
| `FEELING_CALM` | FEELING | fixed (anchor) |
| `FEELING_CONTACT` | FEELING | group A |
| `FEELING_TOMORROW` | FEELING | group A |
| `FEELING_COPE` | FEELING | group B |
| `FEELING_NEEDS` | FEELING | group B |
| `FEELING_JOY` | FEELING | group C |
| `FEELING_PATIENT` | FEELING | group C |
| `MIND_CLEAR` | MIND | fixed (anchor) |
| `MIND_STIMULI` | MIND | group A |
| `MIND_PLAN` | MIND | group A |
| `MIND_FOCUS` | MIND | group B |
| `MIND_CONVERSATION` | MIND | group B |
| `MIND_SWITCH` | MIND | group C |
| `MIND_READ_TV` | MIND | group C |

   The pairs mix kinds on purpose (a morning statement with a walking one, a pain one with a recovery one), so no day
   asks two near-identical questions.
3. **The daily mix (rotation rule, version 1).** For a calendar date `d`: `group = Math.floorMod(d.toEpochDay(), 3)`,
   `0` → A, `1` → B, `2` → C, the same group for all three parts. The date's nine statements, in this order, are: per part
   (BODY, FEELING, MIND) the anchor, then the group's two in the table's order. Examples: 2026-12-06 is A, 2026-12-07 is B,
   2026-12-08 is C. Consequences: the same date always gives the same nine (re-opening shows the same items); every three
   consecutive dates cover all six of each pool exactly once; a weekly activity (7 ≡ 1 mod 3) meets each group equally
   over three weeks, so the mix is independent of what he does.
   - `d` is the date being answered (today or yesterday, §2.4), never "now": yesterday's card shows yesterday's nine.
     "Today" is the sync-zone date from the injected Clock (`garmincoach.sync.zone`), as `FatigueCheckService.editableDate`.
   - Pure core function `BatteryRotation.itemsFor(date): List<BatteryItem>` (no Clock, no zone). The server is the only
     place that computes it; clients receive the nine keys (§5.3).
   - A later change of the pools or the rule is a dated amendment with an **effective date**: `itemsFor` keeps rule 1 for
     dates before it, so the stored answers of every old date still match their date's list.
4. **Answer scale** (same for all statements; every statement is worded so "klopt" = fuller): 0 Klopt niet · 1 Klopt een
   beetje · 2 Klopt half · 3 Klopt grotendeels · 4 Klopt helemaal.
5. **Score per part** (core `BatteryScore.of(answers)`, pure): the mean of that part's answered statements of the date ×
   25, rounded half up (`Rounding.round`, `backend/core/.../dashboard/Rounding.kt:8-10`), 0-100. At least **2 of the 3**
   answered, else `null` for that part that day. Example: 3 and 2 answered, one skipped → 2.5 × 25 = 62.5 → **63**.
   Scores are computed on read from the stored answers; they are never stored. A score is a self-rating, not a
   measurement (§3.3 says so on screen).
6. **The over-limit question stays** ("Ging je vandaag over je grens?" Ja / Nee, optional; ADR 0034 §5.2, Q5). It is the
   tenth question of the flow (§2) and is stored per day next to the answers (§5.1).

### 2. The check flow (one statement per screen)
1. **One statement per screen, ten screens** (nine statements, then the over-limit question). Chosen over one part per
   screen (three screens with three statements each): three statements × five answers at large text is about 1200 pt high
   on a 390 pt iPhone, so the person would scroll between 15 look-alike buttons; with limited energy one decision per
   screen, no scrolling and a clear "where am I" weigh more than the extra screens. Each screen:
   - the progress line `battery.step.progress` "Vraag 4 van 10" and, as the heading, the part's name ("Gevoel"; none on
     the tenth screen);
   - the statement (body text, at least 20 px/pt, 24 with large text) and the hint line `battery.step.hint`;
   - five answer buttons stacked full width in scale order (0 at the top), the words only, no colour meaning, at least
     56 high (the designer may go higher), 8 apart; the stored answer is shown selected by shape (a check mark and a
     heavier border), not by colour alone;
   - "Vorige" (top left; not on screen 1), "Sluiten" (`energy.close`, top right), and under the answers "Sla over"
     (`battery.step.skip`) when the screen has no stored answer, or "Volgende" (`battery.step.next`) when it has one.
2. **One tap saves and moves on.** Tapping an answer sends `PUT /api/energy/batteries/{date}` with only that statement
   (§5.3); on 200 the next screen shows (instantly, no animation: ADR 0034 §11.2). One request in flight at a time; the
   buttons are disabled while it runs. On a failure the screen stays, the tapped answer is not shown as stored, and
   `energy.saveFailed` "Niet opgeslagen." shows with `energy.retry`; the person taps again. Tapping the already stored
   answer moves on without a request. Keyboard (web): arrow keys move focus inside the radio group, Enter or Space chooses
   (= saves); an arrow never saves (the `radio.ts` pattern of the current `CheckCard`). On every screen change focus goes to
   the progress line, and a screen reader reads progress, part and statement in that order.
3. **Nothing is lost.** Every answer is stored on its own tap. "Sluiten" closes at any point. "Sla over" stores nothing
   and moves on; a skipped statement stays unanswered (a later resume asks it again, and it can be skipped again).
   "Vorige" shows the earlier screen with its stored answer selected; a new tap replaces it (the last answer wins).
4. **Edit window:** today and yesterday only, as ADR 0034 §5.2 ("editable until the end of the next day"). A save for an
   older date is `400 BATTERY_INVALID` `field: date`; when that happens because midnight passed with the flow open, the
   client closes the flow, reloads the day and shows `battery.error.date`.
5. **The card** (block 4 of the day view, the place of the old check card; ADR 0034 §6.4 stays at ≤ 6 blocks):
   - *Not started* (no answer, no over-limit answer): `battery.title`, `battery.card.intro` (`…introYesterday` on the
     yesterday view) and the primary button `battery.card.start` "Beginnen".
   - *Partial* (something stored, `complete` false, §5.3): `battery.card.progress` "4 van 10 ingevuld",
     `battery.card.kept` and `battery.card.resume` "Verder", which opens the flow at the first screen without a stored
     answer (screen order).
   - *Complete* (every part has a score): the three rows of §3.1, the over-limit line when answered
     (`energy.check.answer.overYes/overNo`) and `battery.card.change` "Aanpassen", which opens the flow at screen 1 with
     the stored answers selected. The over-limit answer is not needed for "complete".
   - After the tenth screen (answered or skipped) the flow closes; focus goes to the card's heading.
6. **When:** any time, once a day (ADR 0034 §5.3 kept): the card sits low on the screen until it is complete and moves up
   under the number (block 1) from 16:00 local until it is complete. No push for it (rejected below).
7. **Yesterday** (the "‹ Gisteren" view): the same card and flow for yesterday's nine, with the past-tense statements of
   §7.3, `battery.step.hintYesterday` and `energy.check.overLimitYesterday` on the tenth screen.
8. **The word "Gevoel".** It is now a part's name. The 1-5 answer of an old day is shown as `battery.old.answer` "Moeheid:
   Erg moe" (the scale words stay `energy.check.1-5`), never "Gevoel: …"; `energy.check.answer`,
   `energy.check.answerYesterday` and `energy.side` are no longer drawn (§10).

### 3. Day view
1. **The complete card shows three rows**, one per part in the order Lichaam, Gevoel, Hoofd: the part's name, a
   horizontal bar on a 0-100 track and the number as text ("67"); a part without a score shows no bar and
   `battery.score.none` "Te weinig antwoorden". Bars and numbers use the ink colours only (no red/green, no Garmin
   palette); the screen reader reads `battery.score.alt` "Lichaam: 67 van 100" / `battery.score.noneAlt`. Contrast and
   size rules of ADR 0034 §11.2 apply (text 7:1, the bar 3:1 against its track and the background).
2. **Separate from Garmin.** The parts are never drawn on the chart, never merged with Body Battery, never part of the
   number in block 1, and they do not feed the morning outlook (ADR 0034 §10.1: its signals stay Garmin's). Block 5
   ("Cijfers van vandaag": energy at waking, lowest today, …) is unchanged.
3. **Explanation** behind `energy.explain` "Wat is dit?" on the card: `battery.explain.1-3` (self-rating, 100 is full,
   not a measurement, separate from Garmin; one fixed and two changing statements per part).
4. **Old days.** A date with a `fatigue_check` row and no battery answers shows the old answer as one line
   `battery.old.answer` "Moeheid: Erg moe", the over-limit line when answered, and `battery.old.note`; no battery card is
   offered for that date (on the deploy day, a morning check stays the day's answer). A date with both shows both (the
   batteries first). The old line has no "Aanpassen": old rows are read-only (§5.4).
5. **Past dates** (the API accepts today − 27 … today; the clients show today and yesterday): a past date with answers
   shows the complete or partial rows without a button.

### 4. Consent, wipe, privacy
1. **Consent `energie-2`.** The Gevoel and Hoofd statements are about mood and thinking, which `energie-1`'s "hoe moe je
   je voelt" does not cover. Honest consent (ADR 0034 Q4's principle) asks again: `EnergyConsent.CURRENT_VERSION =
   "energie-2"`; the consent text replaces `energy.consent.what` with `battery.consent.what` (§7.6); every other consent row
   is unchanged. ADR 0034 §2.1 then applies as written: until the person agrees, `GET /api/energy/day` answers
   `CONSENT_MISSING`, writes are `409 ENERGY_CONSENT_REQUIRED`, T6 and the 15-minute pull stop; nothing is deleted. The
   clients already show `energy.consentMissing` and the sheet again. Q1 asks the owner to confirm. **The app must post its
   own built-in version** (BT5 changes `EnergyStore.agree()`, `EnergyStore.kt:189-190`, to a constant `"energie-2"`, as
   the web does); until BT5 is installed the owner agrees on the web.
2. **Wipe** (ADR 0034 §2.3) also deletes the person's `energy_battery_answer` and `energy_battery_day` rows (children
   first). The confirm screen uses `battery.wipe.what` instead of `energy.wipe.what`.
3. **Privacy** (ADR 0034 §2.4 unchanged in kind): answers, scores and the item keys of a person never leave the server:
   not to the coach or a model, not in feedback, not in a push, not in a log line or exception message. The request and
   domain classes (`BatteryInput`, `BatteryDay`) redact in `toString`. The never-list (`PushWordsTest.energyNeverWords`,
   ADR 0031 §5) gains the five answer words and the three part names in NL and EN, parsed from §7.1. Before adding them,
   the builder checks each against the current push renderings: a part name that an existing push already uses on purpose
   is left out and reported to the lead (verify; if none, add all sixteen: 8 rows × NL and EN). The DEBUG log test
   gains a battery save.

### 5. Schema and REST contract
1. **`V53__energy_batteries.sql`** (BT2). V45-style header; both tables: `user_id bigint NOT NULL REFERENCES app_user
   (id) ON DELETE CASCADE` first in the key, the `user_isolation` RLS policy, the row-only grant, no `user_id` default.
   ```sql
   CREATE TABLE energy_battery_day (
       user_id       bigint      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
       calendar_date date        NOT NULL,
       over_limit    boolean,
       created_at    timestamptz NOT NULL,
       updated_at    timestamptz NOT NULL,
       PRIMARY KEY (user_id, calendar_date)
   );
   CREATE TABLE energy_battery_answer (
       user_id       bigint      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
       calendar_date date        NOT NULL,
       item          text        NOT NULL CONSTRAINT energy_battery_answer_item_check CHECK (item IN (…the 21 keys of §1.2…)),
       answer        smallint    NOT NULL CONSTRAINT energy_battery_answer_answer_check CHECK (answer BETWEEN 0 AND 4),
       answered_at   timestamptz NOT NULL,
       PRIMARY KEY (user_id, calendar_date, item),
       FOREIGN KEY (user_id, calendar_date) REFERENCES energy_battery_day (user_id, calendar_date) ON DELETE CASCADE
   );
   ```
   - **Keys enforced by a named CHECK**, like V51's categories, not a catalogue table: the list is code (the enum), and a
     global catalogue would be a table without `user_id` (a `NON_DATA_TABLES` exception and an RLS gap) for 21 constant
     rows. A new statement = a new migration that drops and re-adds `energy_battery_answer_item_check` with a **superset**;
     a key is never removed (retired answers stay valid).
   - Which part a key belongs to is the enum's, not a column (one source).
   - A day row exists only while it holds an answer or an over-limit answer: the service deletes it in the same
     transaction when the last answer is cleared and `over_limit` is null. So "a day with a check" = a day row (§6.2).
   - Writes are `INSERT … ON CONFLICT (user_id, calendar_date[, item]) DO UPDATE` (idempotent); `answered_at` and
     `updated_at` from the Clock on every write.
   - `fatigue_check` is untouched (no migration changes it; its rows stay).
2. **REST** (ADR 0034 §9 rules: logged-in users, the ADR 0002 §6 filter, no CORS, ProblemDetail with `field`, unknown body
   fields ignored, check order auth → shape 400 → consent 409 → field 400; dates are sync-zone dates, instants UTC).
3. **`PUT /api/energy/batteries/{date}`** (date today or yesterday):
   ```json
   { "answers": { "BODY_PAIN": 2, "BODY_STRENGTH": null }, "overLimit": true }
   ```
   Both keys optional; an absent key keeps what is stored; `answers.<KEY>: null` clears that statement; `"overLimit":
   null` clears the over-limit answer; `{}` changes nothing. All or nothing: one invalid entry stores nothing. → **200**
   the `batteries` object of that date (the shape below, `editable: true`).
   Errors in order: `401`; `400 INVALID_PARAMETER` (body not a JSON object, or `answers` not an object); `409
   ENERGY_CONSENT_REQUIRED`; `400 BATTERY_INVALID` with `field`, first failing of `date` (unparsable, or not today or
   yesterday), `item` (a key that is not one of that date's nine, §1.3, incl. an unknown key), `answer` (not an integer
   0-4 and not null), `overLimit` (not a boolean and not null). No DELETE endpoint: clearing is `null`, the wipe deletes all.
   *The day response* `GET /api/energy/day` gains `batteries` (example 2026-12-07, group B, two answered statements of
   Lichaam, one of Gevoel):
   ```json
   "batteries": {
     "editable": true,
     "items": [
       { "key": "BODY_STRENGTH", "battery": "BODY", "anchor": true, "answer": 3 },
       { "key": "BODY_AFTER_BREAK", "battery": "BODY", "anchor": false, "answer": 2 },
       { "key": "BODY_PAIN", "battery": "BODY", "anchor": false, "answer": null },
       { "key": "FEELING_CALM", "battery": "FEELING", "anchor": true, "answer": 1 },
       { "key": "FEELING_COPE", "battery": "FEELING", "anchor": false, "answer": null },
       { "key": "FEELING_NEEDS", "battery": "FEELING", "anchor": false, "answer": null },
       { "key": "MIND_CLEAR", "battery": "MIND", "anchor": true, "answer": null },
       { "key": "MIND_FOCUS", "battery": "MIND", "anchor": false, "answer": null },
       { "key": "MIND_CONVERSATION", "battery": "MIND", "anchor": false, "answer": null } ],
     "scores": { "BODY": 63, "FEELING": null, "MIND": null },
     "overLimit": null, "answered": 3, "total": 10, "complete": false,
     "updatedAt": "2026-12-07T15:10:00Z" }
   ```
   - `items`: always the date's nine in screen order (§1.3); clients never compute the rotation (one rule, in core,
     testable; a future rule version reaches every client without a release).
   - `scores`: all three keys, each nullable (§1.5). `answered` = stored answers + 1 when `overLimit` is not null (0-10);
     `total` = 10. `complete` = all three scores non-null. `updatedAt` = the day row's, null without one.
   - `batteries` is **present** for today and yesterday unless the date has a `fatigue_check` row and no battery answer
     (§3.4: then `null`); for older dates it is present when the date has a day row, else `null`. `editable` = the date
     is today or yesterday. `CONSENT_MISSING` sends no `batteries` (only date, state, consentVersion, as before).
     `NO_GARMIN` sends it (the check works without Garmin).
   - `check` (the old answer) stays as it is: the date's `fatigue_check` row or null.
4. **The old check endpoints:** `PUT` and `DELETE /api/energy/check/{date}` answer **`410 CHECK_RETIRED`** (ProblemDetail,
   no `field`) right after auth, for every body and date, with or without consent; nothing is read or written. An old
   client shows its own failure line (`energy.check.failed`). Only the native app before BT5 still calls it; the web
   ships with the backend (plan: BT2-BT4 deploy together).
5. **`GET /api/energy/patterns`:** `headline.metric` gains six values (§6.1). Additive: both clients drop a card with an
   unknown metric (Context).
6. **`GET /api/energy/consent`** answers `"version": "energie-2"`; `GET /api/functions` `energy.consent` is `OUTDATED` for a
   person who agreed to `energie-1` (ADR 0034 §9, unchanged code path).
7. **Compatibility:** additive for readers (`batteries`, new metrics). The one break is deliberate: the old check write is
   410. A new client against an old server: no `batteries` in the day response → the card is not shown (no fallback to the
   old check; the web never runs against an old server, the app tolerates it).

### 6. Insights (ADR 0034 §10.2)
1. **Metrics** (enum `EnergyMetric`, new order; the order is the tie-break of `EffectStats.bestMetric`):
   `BODY_NEXT`, `FEELING_NEXT`, `MIND_NEXT`, `BB_WAKE_NEXT`, `OVER_LIMIT_NEXT`, `FATIGUE_NEXT`, `LOWEST_SAME`,
   `BODY_SAME`, `FEELING_SAME`, `MIND_SAME`, `FATIGUE_SAME`.
   - The six battery metrics: series = the part's score of the date (days with a null score are absent);
     `betterWhenUp = true` (higher = fuller); **fixed margin 25** (one answer step on every statement; the counterpart of
     the old margin 1 on the 1-5 scale, so CLEAR at 0.5 still means half a step); the 28-day SD wins when valid and > 0,
     as for every metric. `_NEXT` reads D + 1, `_SAME` reads D (eligibility unchanged, `EnergyPatterns.kt:128-129`).
   - **The full score, not the anchor alone.** Three statements are a more reliable rating than one five-step answer, and
     the mix depends on the date only (§1.3), never on what he did, so different statements add day-to-day noise, not a
     link. That noise widens the 28-day SD and so shrinks effect sizes: the error is on the careful side. The anchor alone
     was considered and rejected (below).
   - **`FATIGUE_NEXT` and `FATIGUE_SAME` retire in place:** they keep reading `fatigue_check`, which gets no new rows, so
     they fade out of the 56-day window within 57 days of the switch and then never show again. Cards built on old checks
     stay correct until then and keep their 0034 words. The values stay in the enum and the contract (old clients).
   - `OVER_LIMIT_NEXT`: the over-limit series is `energy_battery_day.over_limit` where the day row exists, else
     `fatigue_check.over_limit`. *Lead ruling (BT3, 2026-12-07):* a day row whose `over_limit` is null gives no value
     for that date; it never falls back to the old check (the newer answer wins, even when it is "not answered").
     The new metric order may resolve an exact tie between `OVER_LIMIT_NEXT` and `FATIGUE_NEXT` differently: accepted.
     Port additions `EnergyQueries.batteryDaysBetween` and `EnergySettingsRepository.lockWrites`: accepted.
   - Unchanged: `MIN_DAYS` 5 in both groups, CLEAR at a rounded |effectSd| ≥ 0.5, only CLEAR cards, one card per item with
     its best metric, ranking, progress (D15).
2. **Logging days** `L` = dates with a moment, a `fatigue_check` row or an `energy_battery_day` row (a day row exists only
   with an answer, §5.1). `since` = the first of these ever (`JdbcEnergyQueries.kt:100` gains the battery table).
3. **More metrics, more chances.** One card per item still, but eleven metrics give a chance result more ways to reach
   CLEAR than five. Accepted: the thresholds stay, the page keeps `energy.patterns.note` ("samenhangen … geen oorzaken")
   always visible, and the sentences name what he filled in ("vulde je bij Lichaam meestal lager in"), never a cause.
   The §7.7 rows join the EB7 cause-words test.
4. **What the data needs:** a battery card needs 5 WITH and 5 WITHOUT days with that part's score; with the check most
   days, a weekly activity still reaches that in about 5-6 weeks (ADR 0034 §10.2).

### 7. Words (NL / EN; clients copy verbatim; parity tests parse these tables, fail when missing)
Reused 0034 rows (not repeated here): `energy.close`, `energy.saveFailed`, `energy.retry`, `energy.explain`,
`energy.check.overLimit`, `energy.check.overLimitYesterday`, `energy.check.yes`, `energy.check.no`,
`energy.check.answer.overYes`, `energy.check.answer.overNo`, `energy.check.1`-`5` (the `{feeling}` of
`battery.old.answer`), `energy.unit.of100`. `{n}`, `{total}` integers; `{part}` = a `battery.name.*` word;
`{feeling}` = an `energy.check.<level>` word; `{item}` as ADR 0034 §12.12. No row may contain "batterij", "battery",
"Mindboxing" or that method's part names (EB11). The designer (BT1) may add rows as a dated amendment before the clients
start; no row here changes without one.

#### 7.1 Parts and the answer scale
| key | NL | EN |
|---|---|---|
| battery.name.BODY | Lichaam | Body |
| battery.name.FEELING | Gevoel | Feeling |
| battery.name.MIND | Hoofd | Mind |
| battery.answer.0 | Klopt niet | Not true |
| battery.answer.1 | Klopt een beetje | A little true |
| battery.answer.2 | Klopt half | Half true |
| battery.answer.3 | Klopt grotendeels | Mostly true |
| battery.answer.4 | Klopt helemaal | Completely true |

#### 7.2 Statements (today; owner-approved NL, 2026-12-07)
| key | NL | EN |
|---|---|---|
| battery.item.BODY_STRENGTH | Mijn lichaam had vandaag genoeg kracht voor wat ik deed. | My body had enough strength today for what I did. |
| battery.item.BODY_WOKE_RESTED | Ik werd vanochtend uitgerust wakker. | I woke up rested this morning. |
| battery.item.BODY_WALK | Een stukje lopen of traplopen ging vandaag goed. | A short walk or taking the stairs went well today. |
| battery.item.BODY_AFTER_BREAK | Na een pauze voelde mijn lichaam weer uitgerust. | After a break my body felt rested again. |
| battery.item.BODY_PAIN | Ik had vandaag weinig last van pijn of spanning in mijn lijf. | I had little pain or tension in my body today. |
| battery.item.BODY_MOVE | Ik kon bewegen zonder snel moe te worden. | I could move without getting tired quickly. |
| battery.item.BODY_LIGHT | Mijn lichaam voelde vandaag licht, niet zwaar. | My body felt light today, not heavy. |
| battery.item.FEELING_CALM | Ik voelde me vandaag rustig vanbinnen. | I felt calm inside today. |
| battery.item.FEELING_CONTACT | Contact met anderen gaf me vandaag energie. | Contact with other people gave me energy today. |
| battery.item.FEELING_TOMORROW | Ik keek vandaag met een goed gevoel naar morgen. | Today I looked ahead to tomorrow with a good feeling. |
| battery.item.FEELING_COPE | Ik kon goed omgaan met wat er vandaag gebeurde. | I could deal well with what happened today. |
| battery.item.FEELING_NEEDS | Ik kon vandaag zeggen wat ik nodig had. | I could say what I needed today. |
| battery.item.FEELING_JOY | Ik had vandaag ergens plezier in. | I enjoyed something today. |
| battery.item.FEELING_PATIENT | Ik bleef vandaag geduldig, ook als iets tegenzat. | I stayed patient today, even when something went wrong. |
| battery.item.MIND_CLEAR | Mijn hoofd voelde vandaag helder. | My head felt clear today. |
| battery.item.MIND_STIMULI | Geluid, licht en drukte waren vandaag goed te doen. | Sound, light and busy places were manageable today. |
| battery.item.MIND_PLAN | Ik kon dingen onthouden en plannen. | I could remember and plan things. |
| battery.item.MIND_FOCUS | Ik kon me goed bij één ding houden. | I could keep my attention on one thing. |
| battery.item.MIND_CONVERSATION | Een gesprek volgen ging vandaag goed. | Following a conversation went well today. |
| battery.item.MIND_SWITCH | Ik kon schakelen tussen dingen zonder dat het te veel werd. | I could switch between things without it getting too much. |
| battery.item.MIND_READ_TV | Lezen of tv kijken ging zonder dat mijn hoofd vol raakte. | Reading or watching TV went fine without my head filling up. |

#### 7.3 Statements (yesterday; the same statements with the day words changed, Q2)
| key | NL | EN |
|---|---|---|
| battery.item.BODY_STRENGTH.yesterday | Mijn lichaam had gisteren genoeg kracht voor wat ik deed. | My body had enough strength yesterday for what I did. |
| battery.item.BODY_WOKE_RESTED.yesterday | Ik werd gisterochtend uitgerust wakker. | I woke up rested yesterday morning. |
| battery.item.BODY_WALK.yesterday | Een stukje lopen of traplopen ging gisteren goed. | A short walk or taking the stairs went well yesterday. |
| battery.item.BODY_AFTER_BREAK.yesterday | Na een pauze voelde mijn lichaam weer uitgerust. | After a break my body felt rested again. |
| battery.item.BODY_PAIN.yesterday | Ik had gisteren weinig last van pijn of spanning in mijn lijf. | I had little pain or tension in my body yesterday. |
| battery.item.BODY_MOVE.yesterday | Ik kon bewegen zonder snel moe te worden. | I could move without getting tired quickly. |
| battery.item.BODY_LIGHT.yesterday | Mijn lichaam voelde gisteren licht, niet zwaar. | My body felt light yesterday, not heavy. |
| battery.item.FEELING_CALM.yesterday | Ik voelde me gisteren rustig vanbinnen. | I felt calm inside yesterday. |
| battery.item.FEELING_CONTACT.yesterday | Contact met anderen gaf me gisteren energie. | Contact with other people gave me energy yesterday. |
| battery.item.FEELING_TOMORROW.yesterday | Ik keek gisteren met een goed gevoel naar vandaag. | Yesterday I looked ahead to today with a good feeling. |
| battery.item.FEELING_COPE.yesterday | Ik kon goed omgaan met wat er gisteren gebeurde. | I could deal well with what happened yesterday. |
| battery.item.FEELING_NEEDS.yesterday | Ik kon gisteren zeggen wat ik nodig had. | I could say what I needed yesterday. |
| battery.item.FEELING_JOY.yesterday | Ik had gisteren ergens plezier in. | I enjoyed something yesterday. |
| battery.item.FEELING_PATIENT.yesterday | Ik bleef gisteren geduldig, ook als iets tegenzat. | I stayed patient yesterday, even when something went wrong. |
| battery.item.MIND_CLEAR.yesterday | Mijn hoofd voelde gisteren helder. | My head felt clear yesterday. |
| battery.item.MIND_STIMULI.yesterday | Geluid, licht en drukte waren gisteren goed te doen. | Sound, light and busy places were manageable yesterday. |
| battery.item.MIND_PLAN.yesterday | Ik kon dingen onthouden en plannen. | I could remember and plan things. |
| battery.item.MIND_FOCUS.yesterday | Ik kon me goed bij één ding houden. | I could keep my attention on one thing. |
| battery.item.MIND_CONVERSATION.yesterday | Een gesprek volgen ging gisteren goed. | Following a conversation went well yesterday. |
| battery.item.MIND_SWITCH.yesterday | Ik kon schakelen tussen dingen zonder dat het te veel werd. | I could switch between things without it getting too much. |
| battery.item.MIND_READ_TV.yesterday | Lezen of tv kijken ging zonder dat mijn hoofd vol raakte. | Reading or watching TV went fine without my head filling up. |

#### 7.4 The card and the steps
| key | NL | EN |
|---|---|---|
| battery.title | Lichaam, gevoel en hoofd | Body, feeling and mind |
| battery.card.intro | Negen korte zinnen en één vraag. Kies bij elke zin hoe goed hij klopt. | Nine short sentences and one question. For each sentence, choose how well it fits. |
| battery.card.introYesterday | Negen korte zinnen over gisteren en één vraag. | Nine short sentences about yesterday and one question. |
| battery.card.start | Beginnen | Start |
| battery.card.progress | {n} van {total} ingevuld | {n} of {total} answered |
| battery.card.kept | Wat je al invulde, is bewaard. | What you already answered is saved. |
| battery.card.resume | Verder | Continue |
| battery.card.change | Aanpassen | Change |
| battery.step.progress | Vraag {n} van {total} | Question {n} of {total} |
| battery.step.hint | Kies hoe goed deze zin klopt voor vandaag. | Choose how well this sentence fits today. |
| battery.step.hintYesterday | Kies hoe goed deze zin klopt voor gisteren. | Choose how well this sentence fits yesterday. |
| battery.step.back | Vorige | Back |
| battery.step.next | Volgende | Next |
| battery.step.skip | Sla over | Skip |
| battery.error.date | Deze dag kun je niet meer aanpassen. | You can no longer change this day. |

#### 7.5 Day view, explanation, old days
| key | NL | EN |
|---|---|---|
| battery.score.alt | {part}: {n} van 100 | {part}: {n} of 100 |
| battery.score.none | Te weinig antwoorden | Too few answers |
| battery.score.noneAlt | {part}: te weinig antwoorden | {part}: too few answers |
| battery.explain.1 | Hier vul je zelf in hoe vol je lichaam, je gevoel en je hoofd zijn. 100 is vol, 0 is leeg. | Here you fill in yourself how full your body, your feeling and your mind are. 100 is full, 0 is empty. |
| battery.explain.2 | Het is hoe jij het voelt, geen meting. Je energie van Garmin staat er los van. | It is how you feel it, not a measurement. Your energy from Garmin is separate. |
| battery.explain.3 | Elke dag krijg je per deel één vaste zin en twee zinnen die wisselen. | Every day you get one fixed sentence and two changing ones for each part. |
| battery.old.answer | Moeheid: {feeling} | Tiredness: {feeling} |
| battery.old.note | Toen vroeg de app hoe moe je was. | Back then the app asked how tired you were. |

#### 7.6 Consent `energie-2`, wipe, without Garmin
| key | NL | EN |
|---|---|---|
| battery.consent.what | We bewaren wat je vastlegt en je antwoorden over lichaam, gevoel en hoofd. We bewaren ook je eerdere antwoorden over moeheid en je antwoord over medicijnen. En je energie uit Garmin. | We store what you log and your answers about body, feeling and mind. We also store your earlier answers about tiredness and your answer about medication. And your energy from Garmin. |
| battery.wipe.what | Dit wist wat je vastlegde en je eigen activiteiten. Ook je antwoorden over lichaam, gevoel, hoofd en moeheid. En je antwoord over medicijnen en je toestemming. Energie gaat uit. | This deletes what you logged and your own activities. Also your answers about body, feeling, mind and tiredness. And your answer about medication and your consent. Energy turns off. |
| battery.noGarmin | Zonder Garmin zie je hier geen energie. Vastleggen en de vragen over lichaam, gevoel en hoofd werken wel. | Without a Garmin you see no energy here. Logging and the questions about body, feeling and mind do work. |

#### 7.7 Insights (no word of cause, EB7)
| key | NL | EN |
|---|---|---|
| energy.patterns.BODY_NEXT.WORSE | De dag na {item} vulde je bij Lichaam meestal lager in. | The day after {item} you usually gave Body a lower score. |
| energy.patterns.BODY_NEXT.BETTER | De dag na {item} vulde je bij Lichaam meestal hoger in. | The day after {item} you usually gave Body a higher score. |
| energy.patterns.FEELING_NEXT.WORSE | De dag na {item} vulde je bij Gevoel meestal lager in. | The day after {item} you usually gave Feeling a lower score. |
| energy.patterns.FEELING_NEXT.BETTER | De dag na {item} vulde je bij Gevoel meestal hoger in. | The day after {item} you usually gave Feeling a higher score. |
| energy.patterns.MIND_NEXT.WORSE | De dag na {item} vulde je bij Hoofd meestal lager in. | The day after {item} you usually gave Mind a lower score. |
| energy.patterns.MIND_NEXT.BETTER | De dag na {item} vulde je bij Hoofd meestal hoger in. | The day after {item} you usually gave Mind a higher score. |
| energy.patterns.BODY_SAME.WORSE | Op dagen met {item} vulde je bij Lichaam meestal lager in. | On days with {item} you usually gave Body a lower score. |
| energy.patterns.BODY_SAME.BETTER | Op dagen met {item} vulde je bij Lichaam meestal hoger in. | On days with {item} you usually gave Body a higher score. |
| energy.patterns.FEELING_SAME.WORSE | Op dagen met {item} vulde je bij Gevoel meestal lager in. | On days with {item} you usually gave Feeling a lower score. |
| energy.patterns.FEELING_SAME.BETTER | Op dagen met {item} vulde je bij Gevoel meestal hoger in. | On days with {item} you usually gave Feeling a higher score. |
| energy.patterns.MIND_SAME.WORSE | Op dagen met {item} vulde je bij Hoofd meestal lager in. | On days with {item} you usually gave Mind a lower score. |
| energy.patterns.MIND_SAME.BETTER | Op dagen met {item} vulde je bij Hoofd meestal hoger in. | On days with {item} you usually gave Mind a higher score. |
| battery.patterns.empty | Nog geen samenhang te zien. Leg vast wat je doet en vul lichaam, gevoel en hoofd in. | No links to see yet. Log what you do and fill in body, feeling and mind. |

The `energy.patterns.<METRIC>.<VALENCE>` rows of §7.7 live in the batteries dictionary; a client resolves a pattern
sentence key in the energy words first, then in the batteries words (one lookup function per client, §9).

#### 7.8 Amendment (designer, BT1, 2026-12-07): the step screen
Shown at the top right of the next step screen after a tap was saved (design `docs/design/energy/batteries.md` §2.3); it
goes with that screen's next tap or failure.

| key | NL | EN |
|---|---|---|
| battery.step.saved | Opgeslagen. | Saved. |

#### 7.9 Lead rulings on the BT1 design (2026-12-07; source `docs/design/energy/batteries.md`)
- B1: "Beginnen" and "Verder" are heavy outline buttons (`en-secondary en-heavy`), not ink fill: ADR 0034 §11.2 keeps one
  primary per screen ("Wat deed je?"). §2.5's "primary" means "the card's main action", not the fill.
- B2: "Wat is dit?" on the card is the same inline disclosure as under the number (not a sheet); its summary has
  `aria-describedby` = the card heading.
- B3: the consent sheet shows `energy.consent.changed` whenever the consent is OUTDATED.
- B4: while the step dialog is open the web sets `inert` on everything behind it (no extra `aria-hidden`); the app hides
  the page behind from accessibility (retro 026 P8).
- B5: tapping the already stored answer moves on without a request and still shows "Opgeslagen.".
- B6: during a request "Vorige" and "Sla over"/"Volgende" are `aria-disabled`; "Sluiten" stays active and does not cancel
  the request.
- B7 (BT4a review): every consent POST sends the client's built-in version, never the server's. On
  `CONSENT_VERSION_MISMATCH` (the server's text is newer than this client) the web reloads the page once (a
  `sessionStorage` guard) to get the new text; a second mismatch shows `energy.consent.changed` with the failure line.
  The app (BT5) shows `energy.consent.changed` only (*amended 2026-12-07, BT5 review:* the app has no update-prompt
  mechanism to point to).
- B10 (BT5 review): when a battery write's body is dropped as out of date, the client reads the day once after its
  writes settle, so an answer stored by an earlier, slower write never shows as open (both clients).
- B8 (BT4a review): a date error whose re-read has `batteries` null still renders the card heading with
  `battery.error.date` (design §3.6); an open flow closes when the day's date changes (§2.4).
- B11 (owner, 2026-12-07: the text was sized for a much older reader than the people who use Energie): Energie's text uses the app's normal sizes while "Grote
  letters" is off: text 17 (line 24), small 15 (21), head 20, on the web (`--en-text`, `--en-small`, `--en-head` in
  `globals.css` `:root`) and in the app (`energyText`, `energySmall`, `energyHead` base sizes in `Type.kt`; on the iPad
the text follows the iPad body, 18 / 26: "normal" is each device's normal, design review B11-S2). "Grote
  letters" keeps today's large sizes (web 24 / 20 / 26; app at least AX1). Tap targets (56) and the layout reserves (in
  lines) stay. This also replaces the 20 / 17 / 22 defaults of ADR 0034's design (`docs/design/energy`).
  In the app the head is never smaller than its text at large sizes, so there it may take two lines (#82, 2026-12-22).
- B9: a "never agreed" consent fixture `docs/adr/0035-fixtures/energy-consent-none.json` joins §9.
- The production CSS is `docs/design/energy/batteries/batteries.css`; BT4 copies it unchanged to
  `frontend/components/energy/batteries.css`.

### 8. Safety invariants (`agent-os/standards/testing/test-levels.md` "Safety invariants")
- **EB9 The daily mix and the score.** *Predicate:* for every date (incl. negative epoch days and the 1970/2100 edges),
  `BatteryRotation.itemsFor(d)` returns nine distinct keys, three per part in part order, the anchor first, no retired key;
  `itemsFor(d) == itemsFor(d)`; for every `d` the rotating keys of `d, d+1, d+2` are each part's six exactly once;
  `BatteryScore.of` gives null iff fewer than 2 of a part's three are answered, else `round_half_up(mean × 25)` in 0..100.
  *Function:* `BatteryRotation.itemsFor`, `BatteryScore.of`. *Oracle:* the §1.2 table and §1.3-1.5 rules written in the
  test (not the enum's order). *Non-vacuity:* each group occurs; null and non-null scores both occur; a half-up case (62.5)
  occurs. *Write side:* a property test over random PUT bodies shows a stored key is always one of its date's nine.
- **EB10 The old check is read-only.** Every `PUT`/`DELETE /api/energy/check/{date}` (any body, any date, with and without
  consent) is 410 and changes no row of `fatigue_check`; the day response keeps showing a stored old row.
- **EB11 No foreign names.** A words test fails when a §7 NL or EN cell (placeholders included) contains
  (case-insensitive) "batterij", "battery", "mindboxing", "denkkracht", "gevoelskracht" or "lichaamskracht". Function:
  the §7 tables. Non-vacuity: the test parses at least 89 rows (*amended 2026-12-07, lead, BT2:* §7 has 89 rows
  before the 7.8 amendment; "96" was a miscount).
- *Lead rulings on BT2 open points (2026-12-07):* `batteries` is null on a date with no day row that is not editable, or
  with an old `fatigue_check` row (the old answer shows; only the deploy day can have both). `"answers": null` is the
  shape `400 INVALID_PARAMETER`. The now unused `FatigueCheckService`/`CheckResponse` code is removed in BT3.
- **Extended:** EB3 (wipe deletes exactly the Energie rows) and EB6 (isolation): `ENERGY_TABLES` gains
  `energy_battery_day` and `energy_battery_answer`; `CrossUserIsolationTest` gains a `Foreign` and a `Mutation` case for
  `PUT /api/energy/batteries/{date}`, and the two check cases become 410. EB5 (consent gate) covers the new PUT. EB7:
  logging days per §6.2; the liveness world gains "8 visit days with a Lichaam score of 25 the next day and 23 other days
  with 75 → a CLEAR WORSE `BODY_NEXT` card"; its words test reads §7.7 too.

### 9. Fixtures, dictionaries, batches
- **Contract fixtures** in `docs/adr/0035-fixtures/`, written only by STRICT shape tests (`GARMINCOACH_WRITE_FIXTURES=1`),
  clock 2026-12-07T15:00:00Z, zone Europe/Amsterdam (16:00 local, group B):
  `battery-day-new.json` (today, nothing answered), `battery-day-partial.json` (the example of §5.3),
  `battery-day-complete.json` (all three scored, one statement skipped, over-limit yes), `battery-day-old-check.json`
  (yesterday with a `fatigue_check` row: `batteries` null, `check` set), `battery-day-past.json` (2026-12-03, answers,
  `editable` false), `battery-day-no-garmin.json`, `battery-put-200.json` (a PUT's 200 body), `battery-put-invalid.json`
  (400 `BATTERY_INVALID` `field: item`), `check-retired-410.json`, `energy-consent-outdated.json` (`acceptedVersion`
  `energie-1`), `energy-consent-current.json` (after agreeing to `energie-2`; also the `POST` 200 body, same shape),
  `battery-patterns-ok.json` (a `BODY_NEXT` card, a `MIND_SAME` card and a retiring `FATIGUE_NEXT` card).
  The 0034 day fixtures are regenerated (they gain `batteries` and `consentVersion: "energie-2"`).
- **Dictionaries:** web `frontend/lib/i18n/{nl,en}/batteries.ts` (`node tools/words.mjs docs/adr/0035-three-batteries.md
  --section 7 --web frontend/lib/i18n --web-file batteries`), app `mobile/shared/.../i18n/BatteriesDict.kt` (`--app`);
  parity tests `frontend/tests/batteriesWordsParity.test.ts` and `mobile/shared/src/jvmTest/.../BatteriesWordsParityTest.kt`
  parse "### 7. Words" to "### 8. " and fail (never skip) when the file or rows are missing.
- **Batches** (`plan.md`): BT1 design, BT2 backend (schema, writes, day, consent, wipe, 410), BT3 backend insights, BT4
  web, BT5 app. **BT2, BT3 and BT4 reach main and the server together** (the 410 and `energie-2` must never be live
  without the web that handles them).

### 10. Amendments to ADR 0034 (the lead appends them there as dated amendments on acceptance)
- **§2.1:** current consent version `energie-2`; its "what" text is ADR 0035 `battery.consent.what` (§4.1). The app posts
  its own built-in version.
- **§2.3:** the wipe also deletes `energy_battery_answer` and `energy_battery_day`; the confirm text is `battery.wipe.what`.
- **§2.4 / D12:** the never-list gains the answer words and the part names of ADR 0035 §7.1 (§4.3).
- **§5:** replaced by ADR 0035 §1-§3. `fatigue_check` is read-only: no new rows; the old rows stay, are shown on their
  dates (`battery.old.answer`) and are deleted only by the wipe or the account cascade.
- **§6.4:** block 4 is the "Lichaam, gevoel en hoofd" card (ADR 0035 §2.5, §3).
- **§8:** EB3, EB5, EB6, EB7 extended as ADR 0035 §8; EB9-EB11 added there.
- **§9:** `PUT/DELETE /api/energy/check/{date}` → `410 CHECK_RETIRED`; `PUT /api/energy/batteries/{date}`; the day
  response gains `batteries`; `headline.metric` gains six values.
- **§10.2:** metrics and logging days as ADR 0035 §6.
- **§12:** these rows are no longer drawn by new clients and stay in the table for the app before BT5 (never deleted):
  `energy.check.ask`, `energy.check.askYesterday`, `energy.check.answer`, `energy.check.answerYesterday`,
  `energy.check.change`, `energy.check.failed`, `energy.side`, `energy.consent.what`, `energy.wipe.what`,
  `energy.noGarmin`, `energy.patterns.empty`. `energy.check.1`-`5` stay in use (old days).
- **§13:** "days with a log or a check" counts battery days.
- **Other ADRs:** ADR 0019 U22 two more user tables; ADR 0031 §5 never-list as §4.3.

## Consequences
- A person answers nine statements and one question a day instead of one; each tap is saved, so a tired evening can stop
  halfway and continue later or tomorrow (yesterday stays open).
- One time after the deploy, every Energie user sees the terms again; until they agree, the Energie screen, T6 and the
  15-minute pull pause (nothing is lost). The owner tells the Energie users before the deploy.
- The owner's native app cannot save the old check from the deploy until BT5 is installed (410, "Niet opgeslagen").
- Cards on old fatigue checks disappear by themselves within 57 days; battery cards need about 5-6 weeks of answers.
- More metrics mean more ways for chance to produce a CLEAR card (§6.3); the cards stay worded as "samenhang".
- One migration (V53), two user tables, one write endpoint, one retired endpoint, no Garmin call, no coach change.

## Rejected
- **One part per screen (three statements on one screen):** needs scrolling at large text on an iPhone (§2.1).
- **All nine on one screen / a form with a submit button:** too much at once; one lost submit loses everything.
- **Clients compute the rotation:** two more copies of a rule that can change; the server sends the nine keys.
- **Insights on the anchor alone:** a single five-step answer is coarser and noisier than three; the mix cannot create a
  link because it depends on the date only (§6.1). Kept as a fallback idea if the owner later sees odd cards.
- **Storing the score:** a stored score would freeze today's rule; scores are derived from the stored answers.
- **A catalogue table for the statements:** a global table without `user_id` for constant data; a named CHECK does the job.
- **Writing new answers into `fatigue_check`:** its `level` is NOT NULL 1-5 and means something else; the old rows stay
  as they are.
- **Accepting old check writes after the switch:** they would keep producing a second kind of day; old clients get a clear
  410 instead.
- **Keeping consent `energie-1`:** it says "hoe moe je je voelt"; mood and thinking answers are more than that (Q1).
- **A push for the check, the short version (anchors only), a moment naming which part it charges or drains, importing
  old scores from the earlier app:** later, not now (owner).
- **Plotting the parts on the Body Battery chart:** mixes a self-rating with a measurement.

## Open questions for the owner
Each has a default; none blocks a batch.
- **Q1 Opnieuw akkoord vragen.** De vragen over gevoel en hoofd gaan verder dan "hoe moe ben je". Daarom vraagt de app
  iedereen met Energie één keer opnieuw om akkoord. Tot iemand akkoord geeft, staan diens Energie-scherm en de melding
  bij lage energie even stil (er gaat niets verloren). Standaard: ja, opnieuw vragen. Raakt BT2 (één constante).
- **Q2 Gisteren invullen.** Vergat iemand het 's avonds, dan kan die de volgende dag nog "gisteren" invullen. De zinnen
  zeggen dan "gisteren" in plaats van "vandaag" (§7.3, bijvoorbeeld "Ik werd gisterochtend uitgerust wakker."). Wil je die
  zinnen even nalezen met een tester? Standaard: zoals ze in §7.3 staan.
