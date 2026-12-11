# Inspiration: what the most used fitness dashboards do (research, 2026-11-22)

- Status: **research input, not binding.** `docs/design/system.md` and `agent-os/standards/frontend/design-anti-patterns.md`
  win wherever this file disagrees. Patterns are described in our own words; no proprietary names, marks, colours or
  assets are to be copied into GarminCoach.
- Method: web research (vendor blogs/manuals, App Store listings, tech reviews, community forums). Reddit itself was
  not reachable via search; forum and App Store sentiment is used instead and is anecdotal. "Feeling" lines are from
  general product knowledge, not from a cited source; verify against current screenshots before quoting them.
- Our constraints, for the gap analysis: Garmin Personal API data only (pull, read-only), no LLM, nothing leaves the
  machine, phone first, page budgets (system.md §5). The Personal API has sleep (incl. sleep score feedback), HRV
  summaries, resting HR, Body Battery + its events, stress, steps, intensity minutes, SpO2, respiration, VO2max,
  fitness age, weight, skin temperature, menstrual cycle and activities (+ FIT). It does **not** give Garmin's own
  Training Readiness or acute load; anything load-like we compute ourselves from activities.

## 1. Per app

### WHOOP
- **Today:** three dials at the top (Sleep, Recovery, Strain), each opening its own deep-dive; under them key stats vs
  baseline, today's activities, a weekly plan and the journal prompt. Later update: user can reorder/highlight the
  dials, bottom-label navigation. ([WHOOP home screen](https://www.whoop.com/thelocker/the-all-new-whoop-home-screen),
  [WHOOP 2025 roundup](https://www.whoop.com/us/en/thelocker/everything-whoop-launched-in-2025/))
- **Signature ideas:** (1) one morning verdict (Recovery %) paired with a target for the day (Strain); (2) the Journal:
  yes/no behaviours each morning, with a monthly report that compares yes-days vs no-days on HRV/RHR/recovery and
  buckets each behaviour as significant/positive/negligible; it needs >= 5 yes and >= 5 no in 90 days and says
  plainly that it is correlation, possibly confounded
  ([Monthly Performance Assessment](https://whoop.com/eu/en/thelocker/monthly-performance-assessment-now-features-enhanced-recovery-analysis),
  [The WHOOP Journal](https://whoop.com/thelocker/the-whoop-journal)); (3) Strain-vs-Recovery weekly chart.
- **Feeling:** dark-first, near-black canvas, saturated traffic-light verdict colour on the recovery number, bold
  sans, big numerals, dense. Sporty, "performance lab".
- **Praise / complaints:** more data on one screen, clear overall read; but daunting for new users and deeper screens
  "not always intuitive"; buttons moved between versions; some App Store users called the new home a step back.
  ([the5krunner 2023](https://the5krunner.com/2023/03/28/new-whoop-home-screen-looks-pretty-but-is-it-as-intuitive/),
  [the5krunner 2025](https://the5krunner.com/2025/10/15/whoop-homescreen-gets-a-revamp/),
  [Wareable WHOOP 5 review](https://www.wareable.com/wearable-tech/whoop-5-review))

### Oura
- **Today:** score shortcuts (Readiness, Sleep, Activity) at the top, then one "daily highlight" that changes with the
  time of day, then a **timeline** of the day where you add tags/activities, then "Discoveries" (tag-to-metric
  correlations). Vitals tab: each metric with its personal baseline range; down-arrow = top contributors, side-arrow
  = full view, swipe between metrics. Five tabs merged into three. ([Oura blog](https://ouraring.com/blog/new-oura-app-experience/))
- **Signature ideas:** (1) score + **contributors** (each contributor a short bar with a word: "Optimal / Good / Pay
  attention"); (2) tags on a timeline; (3) "one big thing" first, adaptive to time of day
  ([Oura new app design](https://ouraring.com/blog/new-app-design/)).
- **Feeling:** calm, dark navy/black by default with soft gradients, thin elegant serif-ish/ light sans numerals,
  lots of air, slow fades. Reads like a wellness magazine more than a sports app.
- **Praise / complaints:** scores in circles with drop-downs "very clear and really useful"
  ([Digital Trends via search](https://digitaltrends.com/?p=3738486)); complaints that redesigns hide data and that
  the adaptive order means readiness is not always first ([TechRadar](https://www.techradar.com/health-fitness/oura-ring-users-are-getting-a-revamped-ai-powered-app-and-samsung-galaxy-ring-users-are-going-to-be-seriously-jealous),
  [App Store feedback analysis](https://kimola.com/reports/unlock-insights-oura-app-feedback-analysis-report-app-store-us-154501),
  [9to5Google](https://9to5google.com/2025/10/20/oura-app-redesign/)).

### Garmin Connect
- **Today:** "My Day" card stack (Body Battery, sleep, HRV status, stress, steps, last activity), user-reorderable;
  the morning report on the watch; Training Readiness with six named factors (sleep score, recovery time, HRV status,
  acute load, 3-night sleep history, 3-day stress history) and five bands
  ([Garmin manual: Training Readiness](https://www8.garmin.com/manuals/webhelp/GUID-31D23DBB-57C2-4DF7-A0C9-8D1A00AB4BE7/EN-US/GUID-C21BE0C8-A08E-4DA1-B6C6-2E0E2DDDB372.html)).
- **Signature ideas:** (1) Body Battery as a fuel gauge with charge/drain events; (2) readiness factors each with a
  word and a direction; (3) the most complete raw data of any app.
- **Feeling:** dark default, many rounded tiles of equal weight, coloured gauge arcs, dense, utilitarian.
- **Praise / complaints (v5 redesign, 2024):** strongest backlash of all apps: "all the data used to be in one place,
  now you have to click through tiles", no way back to the old layout, lost at-a-glance targets/weekly totals, lost
  colour that signalled goal progress; some found it fine on web but poor on phone
  ([Garmin forum](https://forums.garmin.com/apps-software/mobile-apps-web/f/garmin-connect-web/369739/bring-back-old-version-of-garmin-connect-home-page),
  [gadgetsandwearables](https://gadgetsandwearables.com/2024/04/24/garmin-connect-new-look/),
  [Advnture](https://www.advnture.com/news/garmin-connect-feedback),
  [DC Rainmaker](https://dcrainmaker.com/2024/01/garmin-connect-through.html)).

### Apple Fitness / Health
- **Today:** Fitness Summary = three concentric activity rings, then trends (arrows for eight metrics: up/down vs
  your 365-day baseline), workouts, awards ([MacStories](https://www.macstories.net/stories/the-new-fitness-app-in-ios-14/)).
  The 2026 Health redesign adds an Insights tab with a running summary across heart, sleep, readiness and vitals that
  updates through the day, a 0-10 readiness score and a Longevity tab for long-term trends
  ([Apple newsroom, Sep 2026](https://apple.com/newsroom/2026/09/apple-advances-health-and-fitness-capabilities-using-apple-intelligence/),
  [MacRumors iOS 27 guide](https://macrumors.com/guide/ios-27-health-app/)).
- **Signature ideas:** (1) rings = goal completion you can read in one glance and that close; (2) **Trends**: one
  arrow per metric comparing the last 90 days to the last 365, with a plain sentence ("Your walking pace is trending
  down"); (3) highlights written as sentences with a small chart.
- **Feeling:** black canvas in Fitness, white cards in Health, SF type, big bold numerals, saturated ring colours,
  generous spacing, springy motion.
- **Praise / complaints:** rings are the most copied pattern in the category; Health is criticised as a data
  archive that is hard to navigate; sleep score errors for shift workers (anecdotal).

### Strava
- **Today:** a social feed; your own data lives on the activity page and the "You" tab (weekly snapshot bar,
  Fitness & Freshness for subscribers).
- **Signature ideas:** (1) **Relative Effort** per activity, normalised across sports, plus a weekly total shown
  against a range from your last three weeks (a rough acute:chronic proxy)
  ([the5krunner](https://the5krunner.com/2021/07/20/strava-relative-effort-everthing-you-need-to-know/),
  [road.cc](https://www.road.cc/content/feature/how-use-strava-make-you-fitter-286073)); (2) Fitness / Fatigue / Form
  chart ([Strava support](https://support.strava.com/hc/en-us/articles/216918477-Fitness-Freshness)); (3) the route
  map as the hero of an activity, with segments and "best efforts".
- **Feeling:** white, one loud brand accent, map-first, compact stats row (distance · time · elevation), friendly
  microcopy.
- **Praise / complaints:** activity page loved; Fitness & Freshness numbers distrusted and hard to interpret
  ([TrainerRoad forum](https://www.trainerroad.com/forum/t/strava-fitness-score/21199)).

### Polar Flow
- **Today:** Nightly Recharge status (sleep charge + ANS charge vs your 28-day usual), a daily tip, cardio load status.
- **Signature ideas:** (1) recovery split into two named parts (how you slept / how your nervous system settled),
  each on a scale centred on "your usual" (ANS charge -10..+10)
  ([Polar manual](https://support.polar.com/e_manuals/vantage-v2/polar-vantage-v2-user-manual-english/nightly-recharge.htm));
  (2) cardio load status = 7-day strain vs 28-day tolerance, in words ("productive", "overreaching")
  ([Polar blog](https://www.polar.com/blog/nightly-recharge-vs-recovery-pro/)); (3) the daily tip is rule-based, not
  AI, built from those inputs.
- **Feeling:** light, clinical, Scandinavian; red brand accent, thin type; often described as dated (not sourced here).

### Gentler Streak
- **Today:** a "Go Gentler" suggestion for today (rest, light, or go) and the **Activity Path**: a green band showing
  the range of effort that is sustainable for you (TSB-like), with your trend line inside or outside it; 1/10/30-day
  views and an explicit "What's Activity Path?" button added after users did not understand it
  ([App Store](https://apps.apple.com/us/app/gentler-streak-workout-tracker/id1576857102),
  [TechRadar](https://www.techradar.com/computing/websites-apps/this-fitness-app-shows-apple-a-better-way-to-track-my-workouts)).
- **Signature ideas:** (1) the band, not the number: "stay inside this"; (2) rest counts as part of the streak; (3)
  tone: "guided but didn't push", "if a 15-minute walk is what your body can do, that's great"
  ([Apple Behind the Design](https://developer.apple.com/news/?id=3m0ht22s)). Apple Design Award 2024.
- **Feeling:** warm, rounded, colourful, illustrated, a soft mascot, light mode first. The most humane voice in the
  category.

### Athlytic and Bevel (WHOOP-style apps on Apple Watch data)
- **Today:** Recovery (HRV + RHR vs baseline) and a **target exertion range** for today; the exertion screen lets you
  adjust a planned workout and see projected load move against the target
  ([Athlytic App Store](https://apps.apple.com/us/app/athlytic-ai-fitness-coach/id1543571755)). Bevel: strain,
  recovery, sleep, plus food/journal in one, praised as "incredible" design
  ([Bevel App Store](https://apps.apple.com/us/app/bevel-all-in-one-health-app/id6456176249)).
- **Complaints:** a target without a concrete suggestion ("aim for 50-81% strain" but which workout?)
  ([Yahoo/Bevel](https://tech.yahoo.com/wearables/articles/bevel-sort-makes-apple-watch-230000160.html)); numbers that
  disagree between watch and phone; "confusing at times".

### Visible (pacing for chronic illness)
- **Today:** a morning **Stability** score out of 5 (HRV + RHR vs a 90-day normal range) that sets a daily budget of
  "PacePoints"; explicitly "not a wellness score"; needs 4 check-ins before the first score; fixed a common complaint
  ("why low when my HRV is higher than normal?") by treating deviation in both directions with care
  ([Visible help](https://help.makevisible.com/en/articles/10125371-morning-stability-score),
  [v1.2 post](https://www.makevisible.com/blog/introducing-the-morning-stability-score-v1-2)).
- **Signature ideas:** budget framing (spend today's points), symptom check-in next to biometrics, honest "warming
  up" state before there is enough data. Relevant to our body map + follow-ups.

## 2. Cross-app patterns

What the best ones share:
1. **One morning verdict, then why.** A single score or sentence first, then 3-6 named contributors, each with a word
   and a direction relative to *your* baseline (Oura contributors, Garmin factors, Polar's two charges).
2. **Personal baseline as a band, not a target number.** "Your usual range" drawn as a band; today as a point
   (Oura Vitals, Gentler path, Visible, Polar 28-day usual).
3. **A target for today, not only a grade.** WHOOP/Athlytic strain range, Gentler "Go Gentler", Visible budget.
   Complaint when the target is abstract: users want a concrete suggestion.
4. **Tags/journal -> with/without comparison**, with minimum N and a stated caveat (WHOOP, Oura Discoveries). We already
   have this; WHOOP's thresholds (5 yes / 5 no in 90 days) and impact buckets are the industry reference.
5. **Trends in words.** Apple Trends: an arrow and a sentence per metric, comparing a long and a short window.
6. **A week view.** Weekly load vs your last weeks (Strava), weekly plan (WHOOP), monthly report (WHOOP, Gentler).
7. **Rest is a success state** (Gentler, Visible). Streaks that break on rest days are the most resented gamification.
8. **Explain on demand.** Gentler's "What's Activity Path?" button exists because people did not get it otherwise.

Anti-patterns seen in reviews:
- Redesigns that move data behind more taps, with no way back (Garmin v5, Oura 2024): the loudest complaints in the
  category. Our "nothing deleted, one tap deeper" rule is the right answer; keep the deeper tap obvious.
- Equal-weight tile grids (Garmin) and dense dashboards that overwhelm new users (WHOOP).
- Adaptive ordering that hides the main score some mornings (Oura).
- Scores that disagree across surfaces or look precise without being so (Athlytic, Strava Fitness).
- Traffic-light verdict colour on everything; "AI coach" chat framing; streak guilt.

## 3. Gap analysis vs GarminCoach (prioritised)

Legend: effort S/M/L; **style** = frontend only; **data** = needs backend/new query (no new Garmin endpoint unless said).

| # | Idea | Pattern from | Effort | Kind |
|---|---|---|---|---|
| 1 | **Contributors under the call, against your band.** On Day details (and one line under the call): sleep, HRV, RHR, Body Battery, load, each as a dot on a short horizontal "your usual" band (7/28-day range) with one word ("in range", "below usual"). Replaces arithmetic as the first explanation. | Oura, Garmin factors, Polar | M | mostly style (we have 7d/28d values); band bounds may need a query |
| 2 | **Today's target, concrete.** Turn the call into a target: "Easy: up to 45 min Z2" / "Go: intervals are fine", using the last 30 days of *your* own workouts as the menu ("like your Tue 12 Nov run"). Rule-based. | Athlytic/WHOOP target, Gentler, Bevel complaint | M | data (pick a reference workout) |
| 3 | **Load path.** A 6-week chart of our own daily load (HR-based from activities) with a shaded "sustainable for you" band (chronic ± margin) and the acute line inside/outside it; one sentence ("This week is above your usual band"). On Workouts or Day. | Gentler Activity Path, Strava weekly range, Polar cardio load status | M-L | data (load series exists? else compute from activities) |
| 4 | **Week in words.** A short weekly summary on Today on Mondays (or a `/week` view): load vs last 3 weeks, nights below usual, what you logged, best/worst morning, follow-ups resolved. Text + one tally. | WHOOP weekly/monthly, Gentler monthly, Strava snapshot | M | data (aggregate query) |
| 5 | **Trends in words.** On Day details: 4-6 rows "Resting HR: trending down (last 30 days vs last 6 months)" with an arrow glyph and the two numbers. | Apple Trends | S-M | data (long-window averages) |
| 6 | **Effect buckets + thresholds on What works.** Label each WITH/WITHOUT card with a size word (clear / small / none) and show the N rule ("needs 5 with and 5 without in 90 days"), plus one caveat line. Align our thresholds with the reference. | WHOOP MPA | S | style (+ maybe a threshold constant) |
| 7 | **Day timeline.** On Day details: one horizontal 24 h strip with sleep block, Body Battery line, stress shading, workouts and journal/moments as markers. Tagging a moment from the strip. | Oura timeline, Garmin Body Battery events | M-L | data (intraday series exist for BB/stress) |
| 8 | **Rest is a success.** On Today, when the call is "rest" and you rested, say so the next morning ("You rested yesterday; HRV back in range"). Never a streak that breaks on rest. | Gentler, Visible | S | data (small rule) |
| 9 | **"What is this?" disclosures** next to the readiness score and the load path, 3 sentences each. | Gentler | S | style |
| 10 | **Warming-up state.** For the first N days or after a gap: "Your usual range needs 4 more nights" instead of a score. One line, same footprint. | Visible, Polar (3 nights) | S | style + existing data counts |
| 11 | **Workout tile: one effort number** per workout comparable across sports (our own HR-based load), and on the workout page "how it landed: next morning in/out of band". | Strava Relative Effort | S-M | data (if not computed yet) |
| 12 | **Vitals band rows** for SpO2, respiration, skin temp (Personal API has them): only shown when outside usual, else one line "All other vitals in your usual range". | Oura Vitals | M | data (new Garmin endpoints -> spec/fixtures) |
| 13 | **Sleep score feedback in words.** Use Garmin's `sleepScoreFeedback`/insight enums mapped to our own short sentences on the "last night" group. | Garmin, Oura | S | data (field mapping) |
| 14 | **Pain budget framing** for the body map: "2 spots worse after runs this month" as a weekly budget line next to the load path. | Visible budget | M | data |

Deliberately not recommended: activity rings/goal closing (no goals in our product, streak pressure), social feed,
AI chat/coach copy, user-reorderable home (Garmin/WHOOP complaints; our one-first-read rule), adaptive ordering.

Suggested order: 6, 9, 10 (S, style) -> 1 (biggest clarity win) -> 2 + 3 (the target and the path belong together)
-> 4, 5 -> 7, 11, 13 -> 12, 14.

## 4. Two style directions (for the ui-ux-designer to mock up)

Both keep our rules: one first read, one accent for links, verdict colour only for verdicts, no rings with glow, no
uniform card grid, no uppercase labels, ordered ramps for series, motion <= 120 ms.

### A. "Field almanac" (evolve the current paper-and-ink)
- **Mood:** a well-kept training notebook / almanac. Warm paper (current `--c-bg`), deep ink, one ink-blue accent.
  Add one muted botanical green-grey only for the "your usual" band fill (low contrast area, the edges carry 3:1).
- **Type:** keep Newsreader for the call and big numerals, Plex Sans for text; introduce old-style figures in prose
  and tabular lining figures in stat columns; the call sits like a headline with a dateline ("Sun 22 Nov · morning").
- **Cards:** no boxes for reading content; hairline-ruled sections, flat tiles only for links (as now). Marginalia:
  small notes in the right margin on wide screens (the "why" next to the number).
- **Data viz:** band-and-dot rows (idea 1) drawn as engraved hairlines; the load path as a filled band with an ink
  line, labels in HTML; tallies as squares. Think printed sports almanac/tide tables, not app charts.
- **Dark:** "lamp-lit" warm charcoal (current dark tokens), not black.

### B. "Night instrument" (dark-first, for the 6 a.m. glance)
- **Mood:** a precise instrument read in a dark bedroom: deep blue-black ink background (not slate), bone-white text,
  a single cool cyan-blue for links/focus; verdict colours desaturated, used only on the call's band and the
  readiness value. Light mode is the inverse "daylight dial", same structure.
- **Type:** a humanist grotesk with a strong numeral set for values (large, light weight, tabular), small text in
  the same family; the call still in a serif for voice so it does not read as generic dashboard.
- **Cards:** no cards; a vertical "instrument strip" per section: label left, value right, band under it, separated
  by hairlines. Sections are bands of slightly different darkness rather than boxes.
- **Data viz:** thin-stroke, scale-first: every chart shows its "usual" band and a today marker; the 24 h timeline
  (idea 7) is the signature visual; Body Battery drawn as a fill level, not a gauge arc. No gradients or glow.
- **Risk:** closest to the WHOOP/Garmin look and to our own "slate + accent" anti-pattern; it only works if the
  palette is computed for contrast and kept to one hue family.

Recommendation: A for the default (it is our identity and passes the anti-pattern list), with B's ideas that are
style-neutral (band-under-value rows, 24 h timeline, fill-level Body Battery) folded in.
