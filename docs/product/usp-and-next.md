# USP and what to build next

_Product strategy note, 2026-11-20. Answers the user's question: the app felt like a prettier Garmin Connect page without
a real "wow" yet, so what is our unique selling point?_

Inputs: `agent-os/product/{mission,roadmap,garmin-api-research}.md`, ADR 0004/0005/0007, `docs/next-levels.md`,
and a short market scan (sources at the end).

## 1. Diagnosis: why it feels like "prettier Garmin Connect"

- **It shows the same nouns as Garmin.** The home screen is a tile per Garmin metric: sleep, HRV, Body Battery, resting
  HR, stress, steps. Our versions are cleaner and add personal baselines, but a user scanning the page sees the
  metrics Garmin already shows them. Personal-SD margins (ADR 0004 P1) are good engineering, but they are invisible
  as a *feature*.
- **It answers "what happened?", not "so what?".** Every tile describes today against a baseline. None says what
  caused the value or what to do about it. That is the most common complaint about wearables in general: "50 gauges
  but no steering wheel" (a community analysis of about 7k posts on r/Garmin, r/Whoop and r/Strava). It is also the
  main complaint on Garmin's own forums: "leaves it up to the user to make sense of it".
- **The readiness score is a re-derivation of Garmin's missing one.** It's transparent, which is good. But users
  already have Training Readiness on the watch, so a second score from fewer inputs can't be the wow.
- **The input that makes this app different isn't built yet.** The vision rests on things Garmin *can't* do: how you
  actually feel, stiffness and pain, and how yoga versus basketball affects *you*. All of that sits in Phase 2 or
  Level 3+. What has shipped so far is the part Garmin already does.
- **Nothing gets smarter over time.** The data history (~200 days) is the app's biggest asset, but the UI uses it only
  as a 7/28-day baseline. The app never says "I've noticed something about you."

## 2. USP

> **GarminCoach learns what works for *your* body. It links how you trained and how you *say* you feel to how you
> actually recovered, and tells you in one sentence.**

Three pillars, each something Garmin Connect (multi-user, population-tuned, sensor-only) cannot or does not do:

1. **Cause → effect, personal.** For every session type and habit, it measures the effect on *your* next morning
   (HRV, resting HR, sleep, Body Battery), sized against *your* normal day-to-day variation. Garmin shows the morning;
   it never says what the yoga did. Whoop's "Behavior Insights" and Oura's "Discoveries" prove people love this, and
   neither is available on Garmin data.
2. **Your verdict next to the sensor's.** A 10-second morning check-in (energy, soreness, stiffness spots) sits next to
   the sensor numbers. The gap between them is itself the insight ("Garmin says 81, you said 2/5: third time after
   back-to-back basketball"). Garmin's metrics are sensor-only, and the mission says this from day one.
3. **Your history, used honestly.** One person, all their history, kept locally. It shows sample sizes, says "not
   enough data yet" instead of guessing, and frames findings as associations, not medical advice. A population app
   can't afford that candour, but a self-hosted one can.

## 3. "Wow" concepts, ranked

Data notes: activity `type_key`, `training_load`, the HR series, and daily HRV, resting HR, sleep and Body Battery are
all stored, with ~200 days of history. ADR 0007 already defines "morning 1/2 after a session" and overlap detection.
Effects are always shown in units of the personal SD (ADR 0004 P1), with N, and never with fewer than about 5
sessions + 5 comparison days (the same rule Whoop uses).

### #1 "What works for you": personal effect cards (size M)

**On screen.** A strip of 3–5 cards, ranked by effect size, refreshed weekly:
- "**Yoga** evenings → next-morning HRV **+6 ms (+0.9 SD)** vs. your non-yoga days. 14 sessions."
- "**Basketball** → resting HR **+4 bpm** the next morning, back to normal after **2 nights**. 22 sessions."
- "**Two basketball days in a row** → sleep score −8. The second night is worse than the first."
- "Nothing clear yet for **strength**. 3 sessions, need 5."

Tapping a card opens the sessions behind it (the ADR 0007 workout pages).

**Why it's a wow.** It's the first screen that says something *about you* that you didn't know and Garmin will never
tell you. It answers the mission's question "how does my body respond to yoga vs. basketball?" directly, and works on
day one from existing history, with no new habits needed.

**Data.** Available now: activity type, the per-session morning response (ADR 0007 logic, aggregated), and dashboard
metrics. Needs ≥5 sessions per type, which the real history already has for frequent types. No check-in needed. No
schema change likely (computed on read, cached at most). Core = pure aggregation over ADR 0007's per-session response.

### #2 Morning check-in + "you vs. Garmin" (size S to build, needs 2–3 weeks of entries)

**On screen.** On first open each morning: three taps (energy 1–5, soreness 1–5, tap any stiff or painful zones on a
simple body outline). Then the headline compares it to the sensors:
- "You feel **better than Garmin thinks** (you 4/5, readiness 58). Trust yourself today?"
- After 3 weeks: "Your HRV predicts how you feel **well**. Resting HR barely does." (agreement per metric)

**Why it's a wow.** It's the "how do I really feel" check from the original vision. It takes 10 seconds a day, and it
becomes the input for #1 (habits, soreness) and #3. Every week it isn't built is a week of lost data, so start the
clock early.

**Data.** New table + endpoint (a local write, not a Garmin write; this is fine under the API rules). Agreement
insights need about 20 entries.

### #3 Stiffness and pain tracker: "what loosens you up" (size M, needs 4–6 weeks of #2)

**On screen.** A body-zone heat strip over the last 8 weeks, plus effect lines in the style of #1:
- "**Lower back** stiffness was 1.4 points lower in weeks with ≥2 yoga sessions."
- "**Knees** flare the day after basketball. 7 of 9 times."

Then a plain suggestion (not a prescription): "Stiff lower back + high load this week → a mobility session fits today."

**Why it's a wow.** No wearable has this. It closes the loop the user originally asked for: log pain → see what helps
→ adjust training. Suggestions stay in the app (read-only API) and are worded as options, never as medical advice.

**Data.** Body-zone entries from #2 + activity types. Needs weeks of entries before the effect lines appear. Until
then it's a plain log with a trend.

### #4 "Fitter or careful?" with receipts (size M; reshapes Level 4)

**On screen.** One weekly verdict sentence at the top, with its evidence in small print:
- "**Getting fitter.** VO2max +1 in 8 weeks, resting HR −2, load up 15 % at a steady ratio (1.1)."
- "**Watch yourself.** Load ratio 1.6 after 3 basketball days. HRV below your range 2 mornings running. Last time
  this happened, you felt sore for 3 days."

**Why it's a wow.** It answers the second mission question in one line, and the last clause ties it to the person's
own history (from #2/#3) rather than a generic ACWR rule.

**Data.** Available now (VO2max, fitness age, training load, HRV/resting HR baselines). The "last time" clause needs
#2.

### #5 "Today's call": the dashboard opens with one sentence (size S, once #1/#4 exist)

**On screen.** A headline above the tiles, generated by deterministic templates (no LLM, so no data leaves the
machine):
"Recovered. The last 6 times you were this rested, basketball cost you only 1 night. Good day to play."
The tiles stay but move below the headline.

**Why it's a wow.** It changes the first impression from "a dashboard" to "a coach that knows me". It's cheap once #1
and #4 compute their findings.

## 4. Recommended next level

**Build #1, "What works for you", and ship the #2 check-in alongside it as a small side task to start collecting
data.** Pitch: Level 3 (ADR 0007) already computes, for every single session, how the next morning and the one after
responded. "What works for you" sums that over months of real history into a few ranked, plain sentences about the
user's own body: what yoga does, what basketball costs, how long recovery really takes. It needs no new Garmin data,
no new habit and no waiting, so it can show something genuinely new on the first load. That first "huh, I didn't know
that" is the wow the dashboard lacks. The check-in costs about one small task. Shipping it now means that in 3–4 weeks
#1 can also rank *habits and soreness*, and #2/#3 have the data they need. Contract-first as usual: an ADR for the
effect definition (comparison group, SD units, minimum N, confounders such as overlapping sessions), then backend and
frontend in parallel, using the stub with seeded effects so the design can be done without personal data.

## 5. What to drop or deprioritise

- **ADR 0005 phase 2 (time-of-day comparison): park it.** "Steps so far vs. you at this hour" is a refinement in
  prettier-Garmin territory. Keep collecting snapshots (they cost almost nothing) and revisit after #1–#3.
- **Level 4 as a separate trend-charts page: fold it into #4.** Build the verdict sentence with evidence first.
  Charts are an optional drill-down, not the deliverable.
- **Phase 2 "AI coach" via an outside LLM: replace it with deterministic templates (#5).** Same feel, no Garmin
  data-sharing risk (`garmin-api-research.md`, open questions), and testable.
- **Dashboard polish deferred from Level 2** (direct labels under stacked bars, the midnight tab edge case): keep it
  deferred. It doesn't move the wow.
- **Demote low-signal tiles** (steps, stress breakdown) below the fold once the headline (#5) and effect cards (#1)
  exist.
- **Keep the Level 3 per-workout page, but treat it as the drill-down for #1**, not the headline feature.

## Guardrails (apply to every concept)

- Single user, read-only Garmin API, local data only. Check-in writes go to our own DB.
- Wording: "associated with", "in your data", with N shown. No diagnoses, no "you should see a doctor", no injury
  prediction claims. Pain features log and suggest options. They don't assess.
- Below the minimum N, the app says "not enough data yet (3 of 5)". It never shows a guessed effect.

## Sources

- [WHOOP: Behavior Insights (journal → recovery impact; ≥5 yes/5 no in 90 days)](https://whoop.com/thelocker/a-new-way-to-see-insights-on-which-behaviors-affect-your-recovery)
- [Wareable: WHOOP Insights makes the Journal make sense](https://www.wareable.com/fitness-trackers/whoop-launches-new-insights-featur)
- [WHOOP: self-experimentation guide](https://www.whoop.com/us/en/thelocker/a-guide-to-self-experimentation-optimizing-your-habits-for-performance/)
- [Oura: custom and smart tags / Discoveries](https://ouraring.com/blog/custom-smart-tags/)
- [Athlytic review (Apple Watch recovery)](https://ibikerun.substack.com/p/athlytic-app-review-iosapple-watch); [Bevel vs Athlytic](https://lifestack.ai/blog/bevel-vs-athlytic); [TechRadar on Bevel](https://techradar.com/computing/websites-apps/this-app-turns-my-apple-watch-into-a-whoop-band)
- [intervals.icu: Fitness/Fatigue/Form chart](https://www.intervals.icu/features/fitness-chart/); [forum: form vs. how I feel](https://forum.intervals.icu/t/form-vs-fatigue-and-how-i-feel/86486); [subjective wellbeing journal](https://forum.intervals.icu/t/subjective-wellbeing-journal/15364)
- [Runalyze: marathon shape](https://runalyze.com/glossary/marathon-shape); [TrainingPeaks: Performance Management Chart](https://www.trainingpeaks.com/learn/articles/what-is-the-performance-management-chart/)
- Garmin Connect shortfalls: [Garmin forum, "needs to evolve"](https://forums.garmin.com/apps-software/mobile-apps-web/f/garmin-connect-mobile-ios/440707/garmin-connect-needs-to-evolve-into-a-truly-connected-ecosystem); [post-workout feedback request](https://forums.garmin.com/sports-fitness/running-multisport/f/forerunner-265-series/403878/suggestion-feedback-and-stats-post-workout); [community analysis of Reddit wearable complaints (unverified method)](https://verum-research.pages.dev/wearable-data); [Running with Rock on Garmin AI/Connect+](https://runningwithrock.com/garmin-ai-possibilities/)
