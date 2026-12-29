# Energy balance (energy pacing) — Shaping Notes

## Scope
The owner's wish (2026-12-06, TOP PRIORITY, above `docs/next-levels.md`): an "Energie" function that shows how a
person's energy runs through the day (Garmin Body Battery) and, over weeks, which activities and habits go with a
better or worse next day (Whoop-style). Target user: people with limited energy (e.g. after an illness or injury):
possibly less concentration or dexterity, tired or overstimulated quickly. The owner's wish (paraphrased) is in
`wish.md` next to this file. Rules and contract: ADR 0034 (to be written).

User stories (wish): 1 current energy and today's course at a glance; 2 a push below a threshold the user sets;
3 one-tap logging of what they did (visit, groceries, therapy, nap, screen time + own categories); 4 a daily 1-5 fatigue
check; 5 after a few weeks, which activities go with a better/worse next day (association, never cause); 6 share a
week overview with an occupational therapist or family.

## Feasibility (lead, from the spec and the code only; no real Garmin call, no key read)
- Route: the Garmin Connect **Personal API** GarminCoach already uses (self-service key, pull only, read-only). No
  partner approval, no licence. The business Connect Developer Program is closed to new applications
  (`agent-os/product/garmin-api-research.md`).
- **Body Battery now:** `UserDailySummaryV2DTO.bodyBatteryMostRecentValue` (+ highest/lowest/charged/drained/at wake),
  `docs/garmin/personal-api-schemas.txt:1159-1166`. Today's daily summary is re-fetched by the snapshot tick
  (`garmincoach.sync.snapshot-check-interval: 5m`, `snapshot-max-age: 55m`, `application.yml:74-76`): about hourly now.
- **Body Battery curve:** `GET /wellness-service/wellness/bodyBattery/reports/daily` (`personal-api-schemas.txt:124`)
  -> `bodyBatteryValuesArray`, stored in `body_battery_sample` (V4). Observed: **6 samples a day** (125/125 stored days,
  ADR 0005 Context, ADR 0004 §5). The client sends only `startDate`/`endDate`
  (`GarminPersonalApiClient.kt:67-68`); the spec's `chunks` param ("Number of time intervals each day is divided into;
  the response includes the lowest and highest Body Battery readings from each interval",
  `garmin-personal-api.json:1417`) was never sent. UNTESTED whether it gives a finer curve. Fallback: record our own
  timestamped `bodyBatteryMostRecentValue` (history only from the day collection starts).
- **Body Battery events** (sleep/activity/recovery with impact): stored, `body_battery_event` (V8).
- **Stress:** daily only (avg, max, time per level); no intraday series in the Personal API.
- **Sleep, resting HR:** synced (daily). **HRV:** nightly avg, weekly avg, Garmin baseline band, status
  (`HrvSummaryDTO`), nightly readings (`HrvChartDTO`).
- **Freshness:** never live. Watch -> Garmin Connect phone app -> our pull. A low-energy push realistically lags
  15-60 min. Rate limits unpublished (`garmin-api-research.md:26`): a 15-min pull must stay within the light-call
  pattern of ADR 0001 A1 (pacing, back-off, shared pause on 429).
- **Already built and reusable:** one-tap journal (ADR 0010), "Wat werkt voor jou" next-day effects (ADR 0008/0010),
  morning check-in with `energy` 1-5 (V6), Web Push incl. iPhone home-screen web app (ADR 0031), switchable functions
  and the first-login flow (ADR 0033), personal baselines (ADR 0004).

## Decisions (AskUserQuestion, owner, 2026-12-06)
1. **Place:** a **normal function for everyone** ("Energie"), switchable like Eten/Week (ADR 0033), not a separate
   app or a mode for one person.
2. **Calm for people who use Energie:** **Energie can be chosen as the start screen**; they can switch Eten, Week and
   Kracht off so they see few tabs; a new setting **"Grote letters en veel contrast"** that works for everyone.
3. **Storage:** on the **owner's server**, as now (own server, not a cloud, behind login, encrypted connection), with
   explicit consent up front and the person can wipe it themselves.
4. **Device:** the first Energie users use an **iPhone, the web app on the home screen** (PWA; Web Push on iOS 16.4+;
   no 7-day re-signing).
5. **Garmin:** each Energie user has their own Garmin account and a watch that measures Body Battery, and their own
   Personal API key (the admin may help enter it). Each is a separate invite-only user on the instance (ADR 0018/0019;
   own key, never shared, non-commercial).
6. **Consent and medication:** one screen when switching Energie on: "geen medisch hulpmiddel", what is stored and
   where, and an explicit "Ik ga akkoord". Then a yes/no question: "Gebruik je een bètablokker of een ander middel dat
   je hartslag verandert?" Yes -> HRV and resting HR shown greyed with an explanation that they are less reliable. No
   medication names.
7. **Low-energy push:** **in the first version** (not "later" as the wish listed it): a threshold the person sets, at most
   once a day, not at night, honest that the value is from a while ago.
8. **Family view, week report, share link:** **decide later.** Not in the first batches.

## Lead rulings for the architect (may be refined in the ADR, not reversed)
- L1 Opt-in: Energie is off by default for every user (health consent is explicit). The ADR 0033 Functies screen and the
  first-login flow offer it.
- L2 Curve first: batch 1 sends `chunks` and records what comes back (sample count per day in the existing shape log,
  never values), plus the own-sample fallback, so the owner's instance answers the question after one deploy. A spec
  deviation only for an observed difference (`agent-os/standards/garmin/spec-deviations.md`).
- L3 Compare only with the person's own normal (existing baselines); never population norms.
- L4 Association, never cause, in every word the analysis shows; the analysis (story 5) reuses the ADR 0008/0010
  effect engine and comes after the MVP.
- L5 Accessibility is a requirement, not polish: one big number, one simple chart with the logged moments on it, big
  tap targets, few elements, plain Dutch; design review by `ui-ux-designer` is required.
