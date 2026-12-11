# Product Roadmap

See `garmin-api-research.md` for which Garmin data is available, and `docs/product/usp-and-next.md` for the USP and
the research behind this order (re-planned 2026-11-20). Every level should lead with a "so what" sentence, not
just prettier Garmin metrics.

## Done

1. **Garmin connection and sync** (Level 1): Personal API key via the UI, history import, scheduled sync, FIT heart
   rate series, local PostgreSQL.
2. **Daily stats dashboard** (Level 2, ADR 0004/0005): GarminCoach readiness with factor contributions, sleep, HRV,
   resting HR, Body Battery, today-so-far totals. Verdicts use personal 28-day variation. Hourly progress snapshots
   are collecting.
3. **Workout response view** (Level 3, ADR 0007): per session, how the body responded over the next 48 hours
   (morning after and two mornings after), heart rate and zones, intensity, and a comparison with the last sessions
   of the same type.

## Done: Level 4: "What works for you" + morning check-in (ADR 0008)

1. **What works for you**: ranked personal effect cards from your own history and the per-session response
   (ADR 0007). An example: *"Yoga evenings → HRV clearly higher the next morning (14 sessions)."* Effects are sized
   against your normal variation, with sample sizes and "not enough data yet" where that applies. They are
   associations, not medical claims.
2. **Morning check-in (shipped early, small)**: 3 taps (energy, soreness, stiff or sore body areas), so data starts
   collecting for the levels below. The first view is "you vs. Garmin": your rating next to readiness.

## Done: Level 5: the "experience" home (ADR 0009, 2026-11-20)

User feedback with other Garmin users: all the information is there, but where is the dashboard, and what does it all
mean? Level 5 pulled "Later" 1 and 3 forward. Spec: `agent-os/specs/2026-11-20-1440-experience-home/`.

1. **Body map**: 70 parts with left/right in 10 zoom regions (front/back); tap → stiff/sore/pain and mild/moderate/bad.
2. **Follow-up next day**: better / same / worse / gone until gone, with an optional workout tag.
3. **Pain patterns**: which workout types go with a part getting worse or better the next day (auto + tagged, minimum
   5, contrasted with other days), "in your data", never a diagnosis.
4. **Last-workout card** with the route drawn locally from the FIT file, and a **one-line call** with 2–3 reasons
   that never contradicts a strain sign.
5. The Level 2–4 dashboard is **Day details** (`/day`).

## Done: Level 6: UI/UX overhaul (2026-11-21)

"The information is super, but … now it's unusable. Even on a big screen." A UI/UX team redesigns the whole app
phone-first: today's call, compact body map and last workout on the first phone screen; follow-ups in one card;
patterns without data collapsed. No new features. Spec: `agent-os/specs/2026-11-21-1243-ui-ux-overhaul/`.

## Done: Level 7: Journal (2026-11-22, ADR 0010)

Log massage, sauna, alcohol, stressful days etc. (today/yesterday, optional body parts for massage/physio) and see
their effect on next-morning recovery and sore spots, in the "What works" style with N. Auto-discovery: Garmin's
own Body Battery RECOVERY/STRESS events become one-tap questions ("Very relaxed 15:10–16:00 — massage? nap?").
No LLM; nothing leaves the machine. Shipped: 13 items, WITH/WITHOUT effect cards on What works (next morning +
same-day stress and Body Battery recharge), journal items in the pain patterns, one-tap moments in the check-in.

## Next after slice 2: UI/UX redesign for the coach (user, 2026-11-29)
"When the main things are in, the UI/UX team should be started again. The goal of this app has drastically changed.
So the way the user uses the app has changed." Starts when slice 1 (week + coach), slice 2 (food log + target) and the
in-app settings (R32) are on main. Like Level 12 (v4): several `ui-ux-designer` proposals + a debate, then one binding
direction for web AND app. Scope: the product goal is now "a coach that plans my week, food and weight" instead of
"explain my Garmin data", so information architecture (tabs, what Vandaag leads with: today's plan, food left, the
coach's next step), daily flows (morning check-in → plan → log food → evening), and where the old dashboard/insight
screens still earn a place. Starts with a shaping round with the user (how a day with GarminCoach looks now) and an
update of `mission.md`.

## In progress: Week planner + coach (ADR 0021, 2026-11-29)

Slice 1: week plan (workouts in free ICS-calendar slots, meals written into Mealie), Sunday draft, mid-week adjust
proposals, coach chat with intake, weight trend from Garmin. A language model plans, the existing signals guard.
Slice 2: food log + daily target (MyFitnessPal replacement). Slice 3: more providers, ICS export, push.

## Later

1. **Stiffness and pain: "what loosens you up"** (core shipped in Level 5; left: mobility suggestions): per body area, which activities go with less stiffness or pain
   afterwards (needs 4–6 weeks of check-ins), with mobility suggestions in the app. The Personal API is read-only,
   so nothing is pushed to the watch.
2. **Fitter or careful, with evidence** (DONE 2026-11-24, ADR 0020): one weekly verdict sentence (*getting fitter*,
   *stable*, *watch yourself*) with its evidence: VO2max, the resting HR and HRV trends (4 weeks vs 4 weeks), fitness age
   (context until 12 weeks of snapshots), acute vs chronic load (strength included) and recovered mornings. WATCH needs
   a body sign (W15). It caps today's call at NORMAL and holds strength increases while WATCH.
3. **Today's call** (shipped in Level 5; the weekly verdict of item 2 feeds it since ADR 0020): the dashboard opens with one sentence built from fixed templates from items 1 and 2. No outside
   LLM.
4. **Time-of-day comparison** (ADR 0005 phase 2): parked. Snapshots keep collecting; build it only when it supports a
   "so what".
5. **Sharing with others**: self-hosted, so each person runs their own copy with their own Personal API key. A
   hosted multi-user version would need Garmin's business program.

## Deprioritised (2026-11-20)

- ~~**Outside-LLM "AI coach"**~~: reversed on 2026-11-29 by the user, who wants GarminCoach to be a real coach:
  ADR 0021 (week planner + coach). Opt-in per user, a computed summary only, provider exchangeable; today's call and the
  weekly verdict stay template-based.
- **A separate fitness-trend charts page**: folded into "Fitter or careful".
- **More polish on Level 2's tiles**: steps and stress move below the fold.
