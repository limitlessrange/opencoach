# Research v3: "How am I doing today?" at a glance, and why people open the app (2026-11-23)

Input for Level 11 (`agent-os/specs/2026-11-23-0930-how-am-i-doing/plan.md`). This builds on, and does not repeat,
`docs/design/v2/research-*.md` (baseline bands, contributor receipts, sentence headlines, minimum N, chart grammar).
The new question is: **what makes the state of today instantly clear, and what makes the app attractive to open**,
for a beginner and an advanced athlete alike.

Method: official help pages, maker blogs, App Store listings and reviews (Nov 2026). Several maker pages (whoop.com,
TechRadar, 91mobiles) blocked fetching; claims from search snippets only are marked **(snippet)**. Visual feel without a
source is marked **(uncited)**.

---

## 1. App by app (current versions)

Each entry covers: the first thing you see, the **one state**, how it says what to do, then performing / healing /
sleep / stress, the emotional pull, and beginner vs advanced.

### WHOOP (Home redesign 2025, Weekly Plan, Healthspan)
- **First read:** three dials at the top: **Sleep, Recovery, Strain**, each opening its own page
  ([WHOOP community: what's new](https://www.community.whoop.com/t/what-s-new-with-how-the-app-looks/822),
  [WHOOP: all-new home screen](https://www.whoop.com/us/en/thelocker/the-all-new-whoop-home-screen/) (snippet)).
- **One state:** Recovery % plus a colour band. Green 67-100 "primed for a high-Strain day", yellow 34-66 "moderate
  Strain", red 0-33 "prioritize rest or active recovery". It is fixed for the day and changes only if sleep is edited
  ([WHOOP Recovery 101](https://whoop.com/thelocker/how-does-whoop-recovery-work-101)).
- **What to do:** the advice changes with the time of day. In the morning you get a **target Strain** based on
  Recovery; later you get **sleep advice** based on the day's exertion (WHOOP help, (snippet)).
- **Performing:** Strain (0-21) for the day, and a **Weekly Plan** with Strain, Sleep and (Feb 2026) Strength
  Activity Time goals, plus weekly recaps ([Everything WHOOP launched in 2025](https://www.whoop.com/us/en/thelocker/everything-whoop-launched-in-2025/) (snippet)).
  Slow metrics: WHOOP Age / Pace of Aging, updated **weekly** (same source).
- **Honest nuance:** WHOOP itself says "a steady stream of green Recovery often signals a training stimulus too low to
  drive change" (Recovery 101). Green is not automatically good.
- **Emotional pull:** the colour verdict is the hook, plus lock-screen widgets for the three dials. Users can
  temporarily hide Sleep/Recovery (WHOOP help (snippet)), which admits that a red score can feel bad.
- **Beginner vs advanced:** dial plus colour for everyone. HRV, RHR and respiratory-rate contributors sit one tap down.

### Oura (Today / Vitals / My Health; Oct 2025 redesign)
- **First read:** "**One Big Thing**", a single daily focus at the top of Today with the most relevant scores next to it
  ([9to5Google, Oct 2025](https://9to5google.com/2025/10/20/oura-app-redesign/)).
- **One state:** Readiness 0-100 with a word: Optimal 85+, Good 70-84, Fair 60-69, **Pay attention** <60
  ([Oura: Readiness contributors](https://support.ouraring.com/hc/en-us/articles/360057791533)).
  "Parts of the app change colour depending on biometrics", an ambient state cue (9to5Google).
- **Stress:** Daytime Stress, Resilience, and (new) **Cumulative Stress** from about a month of data, **updated
  weekly**, on one Stress Management page ([TechCrunch](https://techcrunch.com/2025/10/20/oura-launches-redesigned-app-and-cumulative-stress-feature/),
  [T3](https://www.t3.com/active/fitness-trackers/oura-app-redesign-cumulative-stress)).
- **Beginner:** Oura says openly that it "can take up to two weeks" to learn your averages, and contributors use
  14-day weighted "balance" windows (Oura support, above). The wait is part of the product.
- **Emotional pull (uncited):** calm, soft, like a magazine. The tone is "pay attention", not "bad".

### Garmin Connect (Morning Report, Training Readiness, Training Status, Essentials 2026)
- **First read:** on the watch, the **Morning Report** appears at your usual wake time as an ordered, user-editable
  sequence (weather, sleep, overnight HRV, ...) ([Garmin manual](https://www8.garmin.com/manuals/webhelp/GUID-9183E86B-2399-4CFC-AB50-EAFC6D6ED326/EN-GB/GUID-4D26FDDC-63BD-4910-95B8-98937FEC2545.html)).
  In the app, Connect 5.27 (July 2026) added an **Essentials** row of four large cards: Sleep Score, Body Battery,
  Training Readiness, HRV Status ([Gadgets & Wearables](https://gadgetsandwearables.com/2026/07/21/garmin-connect-essentials-explained/)).
- **One state:** Training Readiness 1-100 in five levels, each with a **short action message**: Prime "best possible",
  High "ready for challenges", Moderate "good to go", Low "time to slow down", Poor "let your body recover". Six named
  factors: sleep score, recovery time, HRV status, acute load, 3-night sleep history, 3-day stress history
  ([Garmin manual: Training Readiness](https://www8.garmin.com/manuals/webhelp/GUID-31D23DBB-57C2-4DF7-A0C9-8D1A00AB4BE7/EN-US/GUID-C21BE0C8-A08E-4DA1-B6C6-2E0E2DDDB372.html)).
- **Performing:** **Training Status** is the clearest "am I getting fitter" word in the industry: Productive ("keep it
  up"), Maintaining, Unproductive ("not always caused by excessive load ... review nutrition, stress, sleep"), Strained
  ("take it easy"), Overreaching. It combines the VO2max trend with acute load and load focus
  ([Garmin blog: Training Status](https://www.garmin.com/en-US/blog/fitness/garmin-training-status-and-how-to-use-it/)).
- **Healing / stress:** Body Battery as a fuel gauge with charge/drain events, and recovery time in hours (v2 research).
- **Weakness:** many overlapping scores (readiness, status, Body Battery, sleep score, HRV status) and no single
  sentence that combines them. The Connect+ "Active Intelligence" text was criticised as obvious (v2).

### Apple Fitness / Health (Activity rings, Vitals, Training Load, Sleep Score)
- **First read:** the three Activity rings. They are still the most recognisable "today" glyph, but they measure
  **doing**, not **being ready**.
- **Performing:** **Training Load** = effort (1-10, confirmable/editable after a workout) x duration. The 7-day load is
  compared with the 28-day trend and given a word (e.g. "Below", "Steady"). It needs 28 days first
  ([Apple Watch guide](https://support.apple.com/guide/watch/apde4c07a6cf), [DC Rainmaker](https://dcrainmaker.com/2024/07/apples-training-load-vitals-watchos11.html)).
  Strength workouts ask for a manual effort rating, which matters for basketball and yoga, where HR underestimates load.
- **Healing:** Vitals shows a typical range and only flags when two or more metrics are out (v2).

### Google Health (formerly Fitbit; Gemini coach)
- **First read:** a customisable row of "focus metrics" (steps, weekly cardio load, readiness, sleep, vitals). Readiness
  is 1-100, Low..High, and 30-64 = "typical recovery ... can handle a workout". It needs about a month of sleep wear for
  a full baseline ([Google Health help](https://support.google.com/googlehealth/answer/14237011)).
- **Weakness:** reviewers say the Today text is harder to read than the graphs, tiles could not be moved at first,
  and there are "walls of words" (v2; [Android Authority](https://www.androidauthority.com/p-3670318/) (snippet)).
- **Good idea:** a **weekly** cardio load target, so a missed day can be made up later. Guilt-free by design.

### Polar (Nightly Recharge)
- **One state:** a six-step word scale, very poor - poor - **compromised** - OK - good - very good, built from **two
  visible parts**: ANS charge (-10..+10, 0 = your usual) and sleep charge
  ([Polar manual](https://support.polar.com/e_manuals/grit-x/polar-grit-x-user-manual-english/content/nightly-recharge.htm)).
  Useful: "0 = usual" makes the baseline the centre of the scale, so it is not a grade.

### COROS (EvoLab)
- **Performing:** Base Fitness (42-day load) vs Load Impact (7-day load) gives the **Intensity Trend** in zones:
  Excessive >=150%, Optimized 100-149%, Maintaining 80-99%, Performance 50-79% (race-ready), Decreasing <50%. The watch
  suggests a **7-day load range** ([COROS support](https://support.coros.com/hc/en-us/articles/4410520934676-EvoLab),
  [COROS: Training Status](https://coros.com/stories/coros-metrics/c/introducing-training-status)).
  Advanced users get the ratio; beginners get the zone word.

### TrainingPeaks (Performance Management Chart) and Strava (Fitness & Freshness)
- **Advanced reference:** Fitness (CTL) - Fatigue (ATL) = **Form** (TSB). Negative = not yet adapted, near zero =
  adapted, positive = fresh ([TrainingPeaks help: Form](https://help.trainingpeaks.com/hc/en-us/articles/204071764-Form-TSB)).
  Coaches disagree on the target zones (-10..-30 vs "slightly negative up to +25")
  ([PMC article](https://www.trainingpeaks.com/learn/articles/what-is-the-performance-management-chart/),
  [Coach's guide](https://www.trainingpeaks.com/coach-blog/a-coachs-guide-to-atl-ctl-tsb/)). Fixed zones would be false
  precision.
- **Strava** warns that Fitness "will continue to increase the more you train", so cross-check effort. It is on the
  website only, and forum users call it a gimmick when a PR day does not register
  ([Strava help](https://support.strava.com/en-us/articles/15402032-fitness-freshness),
  [TrainerRoad forum](https://www.trainerroad.com/forum/t/strava-fitness-freshness-helpful-or-a-gimmick/45959)).

### Athlytic and Bevel (WHOOP-style on Apple Watch)
- **Athlytic:** Recovery (sleeping HRV + RHR, stable through the day) gives a **Target Exertion range** for the day.
  Widgets for Recovery, Exertion and Energy ([App Store](https://apps.apple.com/us/app/athlytic-ai-fitness-coach/id1543571755)).
- **Bevel:** Sleep, Strain, Recovery and an "Energy Bank" on one home. Strain is adjusted for sleep and recovery.
  Criticism: a target strain without saying **what** to do, and "vague guidance"
  ([App Store](https://apps.apple.com/us/app/bevel-all-in-one-health-app/id6456176249),
  [Yahoo/Lifehacker](https://tech.yahoo.com/wearables/articles/bevel-sort-makes-apple-watch-230000160.html),
  [autonomous.ai review](https://www.autonomous.ai/ourblog/bevel-app-review)).

### Gentler Streak (Apple Design Award 2024)
- **One state:** the **Activity Path**, a band of what is right for you, with your recent load as a line inside,
  above or below it. Underneath is a "wellbeing line". It "suggests what fits today: a walk, a workout, or a
  well-earned rest". "**Rest days keep your streak alive.**" "No scores to chase, no rings to close." When you are sick
  or injured, "switch your status and the app shifts its focus from activity to wellbeing"
  ([App Store](https://apps.apple.com/us/app/gentler-streak-workout-tracker/id1576857102)).
- **Emotional pull:** illustration and gentle copy. It is the clearest proof that you can motivate without guilt.

### Runna (plans)
- **Healing:** "**Not Feeling 100%**" adapts the plan when you are unwell, have an ache or are short on time, then
  brings you back to the plan step by step ([Tom's Guide](https://www.tomsguide.com/wellness/fitness/im-deep-into-marathon-training-fighting-the-flu-and-runnas-new-not-feeling-100-percent-tool-couldnt-be-more-timely) (snippet)).
- **Performing:** **Pace Insights** status cards ("Pace on Point", "Let's Review Your Pace"); nothing changes until you
  accept it ([Runna support](https://support.runna.com/en/articles/14656203-what-are-pace-insights-and-how-do-they-work)).
  A consolidated Home tab came with the winter redesign ([Wareable](https://www.wareable.com/running/inside-runna-app-plan-changes-new-features-academic-review-loughborough-stanford-steph-kessell)).

---

## 2. What the market converges on (new relative to v2)

1. **State and action are one line.** Garmin ("time to slow down"), WHOOP (target strain), Polar, Gentler ("a walk, a
   workout, or a well-earned rest"). A score without a verb is what people complain about (Bevel).
2. **Three domains, side by side.** WHOOP's three dials, Garmin Essentials (4), Bevel (3+1), Google focus metrics. Users
   want "body today", "training trend" and "sleep" as separate answers, not one blended number.
3. **Performing = short vs long load, in a word.** Apple (7/28), COROS (7/42), Garmin Training Status, TrainingPeaks
   Form. Everyone hides the formula behind a word, and the advanced view shows the two lines.
4. **Slow things update weekly.** Oura Cumulative Stress, WHOOP Age, Google weekly cardio load, WHOOP Weekly Plan.
5. **Learning periods are explicit.** Oura 2 weeks, Google about 1 month, Apple 7 nights / 28 days.
6. **Guilt is being designed out.** Gentler (rest keeps the streak), Google (weekly target), WHOOP (hide red scores),
   Runna (Not Feeling 100%).
7. **Time of day changes the advice.** WHOOP (morning: strain, evening: sleep), Garmin (Morning Report at wake time).

---

## 3. Patterns for GarminCoach, ranked by fit

Fit = it answers "how am I doing today" + it supports our USP (what works for **you**, honest associations, body log,
journal) + no LLM, local, NL first. "Data" lists what we already have (H) or would need to build (N).

| # | Pattern | Who | Why it works | Risk | Data |
|---|---|---|---|---|---|
| 1 | **Verdict + verb + because.** One line at the top: state word, what to do, and the 1-2 strongest reasons, e.g. "Goed hersteld - een zware training kan. Slaap en HRV boven je normaal." | Garmin TR messages, WHOOP, Oura One Big Thing, Polar | One read answers both "how am I" and "what now". Our readiness receipt (v2) becomes the drill-down, not the headline | Advice that sounds like a prescription. Keep "kan / liever rustig", never "moet" | H: readiness + factors, check-in |
| 2 | **Three domain answers under the verdict: Presteren - Herstel - Slaap & stress.** Each gets a word, one number and a 7-day mini band | WHOOP 3 dials, Garmin Essentials, Bevel | This is literally the user's ask (performing, healing, sleep/stress). Three is scannable on a phone, and gives three columns on 1440+ | Three new "scores" = score soup. Use words + existing metrics, no new composite numbers | H: sleep, HRV, RHR, Body Battery, stress; N: performing word (#3) |
| 3 | **"Presteren" = 7-day vs 28-day load in words** ("Je bouwt op" / "Je houdt vast" / "Je zakt terug" / "Veel meer dan normaal"), plus VO2max/fitness-age arrows as slow context. Advanced view: the two load lines and the ratio | Apple Training Load, COROS Intensity Trend, Garmin Training Status, TP Form | The thing beginners cannot get from us today. Ratio words need no jargon (CTL/ATL hidden) | Strava trap: "more = better". Pair with a "too much" band and readiness. Basketball load is underestimated by HR, so allow a session effort in the check-in | H: activity training load, VO2max, fitness age; N: daily load series + 7/28 aggregate (backend, ADR) |
| 4 | **Today's room: a load range for today** derived from readiness and your normal, shown as a band that fills as sessions sync ("ruimte vandaag: licht tot normaal") | WHOOP target strain, Athlytic target exertion, COROS 7-day range | Turns a score into a plan for the evening's basketball, and gives a reason to reopen after training | Bevel criticism: a range without "what". Name session types the user actually does (yoga, basketbal, wandelen) | H: readiness, load per activity; N: rule mapping readiness to a range (deterministic, documented) |
| 5 | **Healing as a story, not a score.** Sore spots from the body log as "dag 3, minder pijn dan gisteren", and a "Ik voel me niet 100%" status that moves Today from training to recovery language | Runna Not Feeling 100%, Gentler sick status | We already log the body, and nobody else connects it to readiness. Shows **healing**, which the user explicitly asked for | Medical tone. Only "jij gaf aan ..." language, no diagnosis | H: body log, check-ins; N: per-spot trend, status flag |
| 6 | **"Wat werkt voor jou" surfaced on Today only when relevant** ("Gisteren yoga 's avonds - bij jou meestal een hogere HRV, 9 keer gezien") | WHOOP Behavior Insights, Oura Discoveries | Our USP on the first screen, and a personal reason to open the app that no AI paragraph can fake | Spurious links. Keep v2 minimum N + "een verband, geen bewijs"; at most one per day | H: what-works effects, journal |
| 7 | **Time-aware Today.** Morning: verdict + room. After a session: what it did to the day. Evening: "rustig aan, slaap ..." from Body Battery and stress | WHOOP, Garmin Morning Report | Same screen, new answer, which gives a real reason to come back during the day. Stress belongs to the afternoon/evening read | Moving layout confuses. Keep positions fixed and only change the sentence and the highlighted domain | H: Body Battery events, stress, activities, sync time |
| 8 | **Learning state shown as progress** ("We leren je normaal nog: 9 van 14 nachten"). Each domain unlocks visibly | Oura 2 wk, Google 1 mo, Apple 7/28 | Beginners see why something is empty; it builds anticipation instead of looking broken | Long waits feel like a paywall. Show raw values meanwhile | H: day counts per metric |
| 9 | **Week view as balance, not streak.** A 7-day strip: load vs room per day, nights, rest days counted as **good** | Gentler Streak, Google weekly target, WHOOP Weekly Plan | Guilt-free return habit; fits a basketball + yoga rhythm (rest and yoga are part of the plan) | A streak by another name. No counts to "keep alive", no notifications | H: activities, readiness, sleep |
| 10 | **Progressive depth: word -> number -> receipt -> chart.** Same component at every level; advanced users get "always show numbers" | Oura contributors, Garmin Essentials -> pages, TrainingPeaks | One app for beginner and expert without two modes | Hiding numbers annoys experts (Garmin dropped load numbers: v2). Numbers are always one tap away, never removed | H: all |
| 11 | **Slow metrics live in a weekly "Langzaam" line** (VO2max, fitness age, monthly stress trend), updated on a fixed day | Oura Cumulative Stress, WHOOP Age | Keeps the daily screen calm, and gives a weekly moment worth opening | Over-reading weekly noise. Show the change only beyond a threshold | H: VO2max, fitness age, stress history |
| 12 | **Baseline-centred scales** (0 = your usual, like Polar ANS charge) for each domain word | Polar, Apple Vitals | Removes grades. "Boven/onder je normaal" is honest | Users may want an absolute sense. Show the absolute value next to it | H |
| 13 | **Ambient state tint** (Oura changes colour with biometrics): a subtle tint on the Today hero only | Oura 2025 | Emotional, recognisable at a glance and from across the room | Conflicts with v2 "colour = which metric, never good/bad", plus CVD/contrast. If used at all: neutral warm/cool tint plus the word, never red/green | H |
| 14 | **Post-session recap in a sentence** ("Basketbal 74 min - zwaarder dan je normaal, je ruimte voor vandaag is op") | Strava AI, Apple Workout Buddy (v2) | Closes the loop of #4; a reason to open after training | Long text. One templated sentence, no LLM | H: activity load, training effect, zones |
| 15 | **Morning Report sequence** (swipe through 4-5 cards) as an optional "ochtendverslag" | Garmin watch | A pleasant ritual | Duplicates Today; low value on web/ultrawide. Only if Today stays the source | H |

**Strongest recommendation:** build #1 + #2 + #3 + #5 as the Today hero (verdict line, three domain answers, the
healing story underneath), with #4 and #6 as the two conditional cards. Everything else is the drill-down.

---

## 4. Beginner vs advanced: what the leaders do

- **Beginner first read** = word + colour/position + verb (all apps). Nobody shows HRV in ms on the first screen except
  Garmin Essentials, and there it is "HRV Status: Balanced", a word.
- **Advanced** = the same tile opened: contributors, baseline windows (14 d Oura, 28 d Apple, 42 d COROS), the
  two-line load chart (TP, COROS ratio %), and editable effort (Apple). Customisable order (Garmin Morning Report,
  Google Today, WHOOP hide) is the expert's request, but it is also a recurring complaint when the defaults are bad (v2).
- **No one does both well on one screen except through layering** (#10). Explicit "beginner mode" switches were not
  found in any current leader.

## 5. Emotional pull without dark patterns

- **What attracts** (from the sources): a verdict that feels **about me** (One Big Thing, Recovery colour); a reason to
  return later the same day (target strain filling, evening sleep advice); kind copy ("well-earned rest"); visible
  progress while the app learns; lock-screen/glance widgets.
- **What repels:** scores you cannot change (users hide red Recovery), "walls of words" (Google), vague targets
  (Bevel), lost overview after redesigns (Garmin), rings/streaks that punish rest (Gentler's whole pitch).
- **For us:** warmth comes from **personal facts** ("bij jou", "9 keer gezien", "dag 3"), not from AI text,
  confetti or gamification. Motion: only the room band (#4) filling, and that respects `prefers-reduced-motion`.

## 6. Avoid (new relative to v2)

- **Score soup:** Garmin has 5+ overlapping scores. Do not add new composite numbers for the three domains; use words
  on top of existing metrics.
- **Fixed "optimal" form zones** (TP coaches disagree) and **"green = good"** (WHOOP: constant green = too little
  stimulus).
- **A target without a what** (Bevel), and **advice as an order**.
- **Hiding numbers from experts** to simplify for beginners.

## 7. Open / unverified

- WHOOP 2025 home layout details and copy: the maker pages blocked fetching (snippets only).
- Oura's colour-shifting UI: described in press, not seen in screenshots for this research.
- Runna "Not Feeling 100%" exact options: snippet only.
- Checked: `docs/garmin/personal-api-schemas.txt` has only the per-activity `activityTrainingLoad`, and no Training
  Status or acute load. Pattern #3 must therefore be derived (daily sum, 7/28-day windows) in the backend, which needs
  an ADR.
