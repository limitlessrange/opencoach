# PO decisions: push notifications v1 (2026-12-02)

Product owner. Input: the owner's request and seven round-2 persona reports. Checked against `main` 8baeafb2.
`CORE` = `backend/core/src/main/kotlin/dev/garmincoach/core/`, `SCHED` = `backend/app/src/main/kotlin/dev/garmincoach/app/scheduling/`.
Fixed: Web Push (VAPID) first, no native APNs, no weight entry (ADR 0021, B2 closed).

**"Right after the workout" today.** Activities arrive only with a full sync round, at 07:30 and every even hour
(`application.yml:69-70`, `SCHED/SyncScheduler.kt:183-187`). The 5-minute tick refreshes only today's daily summary
(`CORE/sync/SyncService.kt:112-119`). So a workout lands 0-2 h after Garmin has it (about 1 h on average), or at once
with "Sync now". The push says "binnengekomen" (arrived), never "net klaar" (just finished).

## 1. What the personas want

A Ahmed, E Emma, F Fatima, L Lars, M Marieke, P Pieter, S Sanne.

| Idea | Want | Reject | Conflict |
|---|---|---|---|
| After a workout: "how did it go" + stat | all 7 | none | Numbers on the lock screen: P, L, E yes; A, F, M, S no |
| Weigh-in reminder | A, F, L, M, S weekly; P after a gap; E only if switched on | none | F: even "gewicht" is too much; S has no Garmin scale |
| Body-spot check | A, E, F, M, P | L | P wants the body part named; A, F, M forbid it |
| Garmin connection problem | A, E, L | none | none |
| Weekly look-back | E, M, P, S | none | S wants weight lost, P wants load |
| Food not logged | S (#1), E, F, A (opt-in) | P, M | strongest split |
| Protein check | L | A, F, S | numbers are L's point |
| Daily note / readiness | M, F, E | L, P, S | model cost |
| Plan changed / tomorrow does not fit | F, P, A | none | needs consistent verdict |
| Fuel tip / strength next weight / meal-prep tap | E, P / L / L | none | needs other features |
| Weight milestone | S | A, E, F, M | weight words |

Every persona says no to: streaks, "you haven't trained", motivation lines, weight or kcal in a push, more than 2-3
pushes a day, and anything during sleep or work.

## 2. v1 set (5 types)

All templates are fixed text with placeholders (no model call), with no exclamation marks and no comparison words. Every
tap target does the full job, because iOS web push shows no actions. "Details" is the setting in section 4 (default off).

**Lock-screen rule.** Web Push has no separate private text, so the payload itself must be safe for others to see.
Whatever the setting, a payload never holds: weight, kcal, food, macros, a body part, sleep, HRV, readiness, verdict
words, journal text, or key or sync errors. With details on, it may hold training numbers only (T1, T5).

### T1. Training binnengekomen (owner example 1) · default ON
- **Trigger:** a sync run stores an activity that has no ledger row, whose end (`start_time` + `duration_seconds`,
  `V1__initial_schema.sql:123-139`) is after the user's first active subscription and at most 12 h before delivery.
  A backfill never notifies.
- **Timing:** sent at the end of the run, at the earliest end + 10 min. Held during quiet hours. Dropped if it cannot
  go out within 12 h of the end (a 19:00 walk synced at 22:00 goes out at 07:00; an afternoon ride held overnight
  does not).
- **Frequency:** 1 per activity, max 2 per day. Several activities in one run make one push: NL "{n} trainingen
  binnengekomen", EN "{n} workouts synced".
- **Text, details off:** NL "Training binnengekomen" / "Hoe ging het?" · EN "Workout synced" / "How did it go?". An
  older workout gets "Training van gisteren binnengekomen" / "Yesterday's workout synced".
- **Text, details on:** NL "{sport} binnengekomen: {km} km, {duur}" / "{highlight} Hoe ging het?" · EN "{sport}
  synced: {km} km, {duration}" / "{highlight} How did it go?".
- **Highlight** (first match; never pace, heart rate or calories): longest {sport} this year (at least 5 earlier ones),
  longest this month (at least 3 earlier), "Je {n}e training deze maand." for n = 5, 10, 15, 20, 25 or 30.
- **Tap:** `/workouts/{activityId}?feel=1` opens the workout with "Ging goed" / "Zwaar" at the top and an optional
  note (≤ 200 characters). The buttons stay for 7 days. A body-spot check that is due sits below them (M's knee).
- **Actions** (Chrome, Edge, Firefox, Android): "Ging goed" / "Zwaar". They save the feel without opening the app.
- **Reflection:** yes, as one tap with an optional note. No reflection prompt, no model.

### T2. Weegmoment (owner example 2) · default ON for LOSE/GAIN with a weigh-in in the last 90 days, else OFF
- **Rule:** no Garmin weigh-in for N days, AND today is the weigh day (default Sunday, or "any day"), AND no
  weigh-in push since the last weigh-in. N is 7 for LOSE/GAIN (`CORE/planner/WeightDirection.kt`,
  `CoachProfile.kt:42`). For HOLD or not chosen the type is off; if the user switches it on, N is 14.
- **Frequency:** one reminder per gap, then silence until a new weigh-in arrives. Never daily, never twice in a row.
  A HOLD user who switched it off never gets one.
- **Weighing too often:** no push ever reacts to a weigh-in, and a daily weigher never meets the rule.
- **Weighing without a Garmin scale:** a weigh-in set by hand in Garmin Connect also arrives
  (`docs/next-levels.md:68-71`), so S can act on it.
- **Adaptive target:** a weekly weigh-in never feeds it today. `E_a` needs 3 weigh-ins in a 7-day window at both ends
  of the 28 days (`CORE/food/ExpenditureEstimator.kt:79-83`, `CORE/weight/WeightTrend.kt:27,83-86`), and otherwise
  falls back to Garmin (`:66-70`). Until ruling R3 the text promises nothing about the coach learning.
- **Timing:** quiet-hours end + 30 min.
- **Text:** NL "Weegmoment" / "Als het uitkomt: op je weegschaal of in Garmin Connect. Eén keer is genoeg." · EN
  "Weigh-in" / "If it suits you: on your scale or in Garmin Connect. Once is enough."
- **Tap:** `/gewicht`. No actions.

### T3. Even checken (body spot) · default ON (only for a spot the user opened)
- **Trigger:** `followUpDue` holds (`CORE/body/BodyEpisodes.kt:42-76`) and the last push for that spot was 3 or more days ago.
- **Timing:** quiet-hours end + 2 h. If T2 is due the same morning, T3 goes first and T2 waits a day.
- **Text:** NL "Even checken" / "Eén tik is genoeg." · EN "Quick check-in" / "One tap is enough." Never the body part.
- **Tap and actions:** `/body/{part}`, the existing follow-up (`BodyController.kt:40`). No actions, because the button
  words would give the topic away.

### T4. Garmin-koppeling · default ON, highest priority
- **Trigger:** the user's key is marked INVALID (ADR 0019, `SCHED/SyncScheduler.kt:54`), or the user has had no
  successful full run in 24 h while rounds ran. Once per incident; it resets after a successful run.
- **Text:** NL "Garmin-koppeling" / "Er komt geen nieuwe data binnen. Tik om te kijken." · EN "Garmin connection" /
  "No new data is coming in. Tap to check."
- **Tap:** `/settings` (the Garmin card, `frontend/components/GarminConnectionCard.tsx`).

### T5. Je week · default OFF
- **Trigger:** Sunday 19:00 in the sync zone, only if the Mon-Sun week has an activity. A week without training sends
  nothing. Held during quiet hours, dropped after Monday.
- **Text, details off:** NL "Je week" / "Je weekoverzicht staat klaar." · EN "Your week" / "Your week is ready."
- **Text, details on:** NL "Je week: {n} trainingen" / "{duur} in totaal, {km} km. Vorige week: {nPrev}." · EN "Your
  week: {n} workouts" / "{duration} in total, {km} km. Last week: {nPrev}." No weight, no load, no percentages, no
  arrows.
- **Tap:** `/verloop`.

## 3. Global rules

- **Quiet hours:** default 21:30-07:00, editable. Pushes are held until they end (the drop rules above still apply).
  Quiet hours cannot follow Garmin sleep, because sleep data arrives after waking. Instead there are "Stil tot
  morgenochtend" (one tap, for A's and F's shifts) and "Pauze 7 dagen".
- **Daily cap:** default 2 (1, 2 or 3), per user and per local date; a push to two devices counts once. Priority:
  T4 > T1 > T3 > T2 > T5. Over the cap, T1 is dropped and the others move to the next slot.
- **No stacking:** one push per user per run, at least 60 min between pushes, and a Web Push `tag` per type so a newer
  push replaces an older one.
- **Toggles:** each type on or off, stored per user on the server, so both clients edit the same settings.
- **Devices:** each browser or web app is one subscription, with a label ("iPhone · beginscherm"), on/off and remove.
  Every enabled device gets every push; a push read on one device cannot be cleared on the others (settings says so).
  A 404 or 410 from the push service deletes the subscription.
- **Language:** stored with the settings. Each client writes its UI language on every save and every subscribe. The
  web language is only a cookie (`frontend/components/settings/LanguageCard.tsx:8`); the app does this already for the
  profile (`CoachStore.kt:43`).
- **Stale or late sync:** the 12 h rule in T1. Each push is recorded in a ledger `(user, type, subject)`, because
  `summary_synced_at` changes with every overlap re-sync, so the same activity never notifies twice.
- **Privacy note:** the payload is encrypted end to end (RFC 8291). Apple, Google or Mozilla see only that a push came
  and when. Settings says this once (M).

## 4. Settings screen: Instellingen › Meldingen (app first, web the same, ADR 0028)

1. **This device.**
   - Web: a "Meldingen aanzetten" button; the permission is asked only from this tap.
   - iPhone Safari outside the home screen: "Zet GarminCoach eerst op je beginscherm (Deel › Zet op beginscherm) en
     open het daar."
   - Permission blocked: how to allow it again.
   - Native app: "Deze app kan nog geen meldingen ontvangen. Zet ze aan in de web-app op je beginscherm." This line is
     the only hint in the native app: no banner, no pop-up.
2. **Apparaten:** the list (on/off, Verwijderen) and "Testmelding sturen" (web).
3. **Soorten:** T1-T5, each with one plain line. Weegmoment: Elke week / Elke 2 weken / Uit, and the weigh day.
4. **Stille uren** (from/to), "Stil tot morgenochtend", "Pauze 7 dagen".
5. **Hoeveel per dag:** 1 / 2 / 3.
6. **Details in meldingen:** off / "Trainingscijfers tonen", with the never-list below it.
7. The privacy line and one big "Alles uit" button. Usable at the largest text size.

Every setting can be changed in the native app too (settings parity). Subscribing is the only exception, because it
needs the browser.

## 5. Later / rejected

- **Native APNs:** later, when the paid Apple Developer Program is bought.
- **Food not logged:** v1.1 candidate, opt-in, once a day, stops after 3 ignored (S/E/F want it, P/M reject it).
- **Protein check:** later, with the food nudge; it needs numbers that the lock-screen rule forbids.
- **Daily note / readiness push:** rejected. The note costs a model call each time it is written lazily (ADR 0027 §2),
  and L, P and S reject the push.
- **Plan changed / tomorrow:** later; it needs verdict/check-in consistency (backlog B12) and card actions.
- **Fuel tip:** later; it needs the carb target (ADR 0022 F22) and planned durations.
- **Strength PR / next weight:** later, as a T1 highlight (`CORE/sync/StrengthBackfill.kt`).
- **Weight milestone:** rejected; weight never goes in a push.
- **Meal-prep tap:** later, with fixed meals (F15) and actions.
- **Sleep-based quiet hours:** rejected; sleep data arrives after waking.
- **Streaks, "not trained", motivation:** rejected for good.
- **Faster activity poll:** later; it needs a check of the rate budget (ADR 0001).
- **The coach reads the feel; a push for coach replies:** later.

## 6. Acceptance criteria

1. A first sync (180-day backfill) and overlap re-syncs send no push and never a second T1 for the same activity.
2. A workout that ended 13 h before the earliest allowed delivery sends nothing. One that ended 11 h before is sent,
   with the "gisteren" title when its date is not today.
3. Two new activities in one run send one push.
4. With details off, no payload has a digit (except the merged {n}) or a forbidden word (gewicht/weight, kcal, all
   body-part names, slaap/sleep, HRV, verdict words), in either language. With details on, only km and durations are
   added.
5. T2: a LOSE user whose last weigh-in was 8 days ago gets one push on the weigh day, and none the next week while no
   new weigh-in arrives. A HOLD user is off by default. A daily weigher never gets one.
6. T3 fires only while `followUpDue` holds, at most once per 3 days per spot, with no body part and no actions.
7. T4 fires once per incident, and again only after a recovery.
8. Quiet hours, the cap with its priority order, the 60-minute gap, "Pauze 7 dagen" and "Alles uit" are all honoured.
9. NL and EN templates match (parity test). The language follows the stored setting.
10. The "Ging goed"/"Zwaar" action stores the feel. The same buttons work on `/workouts/{id}?feel=1` (iOS). The service
    worker's POST passes the unchanged `/api` Host/Origin/JSON filter (ADR 0002 §6); no CORS.
11. The permission prompt appears only after a tap. On iPhone Safari outside the home screen the install hint shows
    instead.
12. Every setting round-trips from both the native app and the web.
13. Tests use a fake push sender. The VAPID private key comes only from env or a file and is never logged or returned.

## 7. Rulings needed (architect)

- **R1:** a notifications ADR: the subscriptions, the settings, the ledger, the VAPID config, the service worker, the
  payload rules, and the scheduler (the end of a run plus a morning tick).
- **R2:** a per-activity "feel" (GOOD/HARD + a note of at most 200 characters): its schema and its route.
- **R3:** weekly weigh-ins and `E_a`. Either keep the last `E_a` when one end of the window has no 7-day average, or
  let `avg7` accept fewer than 3 readings.
