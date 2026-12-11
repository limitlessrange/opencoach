# Research v2: WHOOP, Oura, peers, and explainable charts (2026-11-22)

- Status: **research input for the v2 (native + web) design, not binding.** Complements `docs/design/inspiration.md`
  (Level 6 research); this file focuses on 2025-2026 changes and on how to make charts readable for lay people.
- Method: web search + vendor pages, App Store listings, tech press, HCI papers. Several vendor pages (whoop.com) block
  direct fetching, so some WHOOP details come from search snippets of WHOOP's own pages: marked *(snippet)*.
  "Feeling" lines are product knowledge, not cited; check against current screenshots before quoting.
- All patterns are described in our own words. Copy no names, marks, colours, icons or exact visuals of any brand.

## 1. What changed at the big platforms (2025-2026)

### WHOOP
- **Home + Health tab (2025):** Home was reworked to surface top insights; a new **Health** tab groups Healthspan,
  Health Monitor, hormonal insights and Stress Monitor (tier-dependent). "Dynamic targets" adapt to recent data
  *(snippet)* ([WHOOP 2025 roundup](https://www.whoop.com/us/en/thelocker/everything-whoop-launched-in-2025/)).
- **Home revamp (Oct 2025):** moved from swipeable tabs to one **denser, scrollable** home; the primary action button
  became central and the coach button permanently visible in the bottom bar
  ([the5krunner, Oct 2025](https://the5krunner.com/2025/10/15/whoop-homescreen-gets-a-revamp/)).
- **Healthspan:** "WHOOP Age" from nine contributors (sleep duration/consistency, steps, HR zones, strength, VO2max,
  RHR, lean mass...) that **add or subtract years**; "Pace of Aging" on a -1x..3x scale; both update **weekly**;
  unlocks after 21 recoveries in 31 days ([WHOOP Healthspan](https://www.whoop.com/thelocker/Healthspan-Data-Meets-Longevity),
  [podcast 323](https://www.whoop.com/us/en/thelocker/podcast-323-the-9-metrics-that-make-up-your-healthspan-with-emily-capodilupo/)).
  Pattern worth noting: a slow metric is explained as **"contributors push it up/down by X"**, and has a slow cadence.
- **Stress Monitor:** real-time 0-3 stress score that can lead into a breathing session
  ([App Store listing](https://apps.apple.com/app/id933944389)).
- **Behavior Trends + Behavior Insights (spring 2026):** calendar view of how often a behaviour was logged, and
  insights of how a behaviour relates to Recovery; shown only after **>= 5 "yes" and >= 5 "no" logs in 90 days**;
  correlational, not causal *(snippet; date differs by region: 25 Mar vs 30 Apr 2026)*
  ([WHOOP 2026 what's new](https://www.whoop.com/us/en/thelocker/2026-whats-new/),
  [behaviour insights](https://www.whoop.com/ca/en/thelocker/a-new-way-to-see-insights-on-which-behaviors-affect-your-recovery/)).
- **Recovery explained:** built on HRV, RHR, respiratory rate and sleep, always **relative to your own baseline**
  ([WHOOP recovery + HRV](https://whoop.com/thelocker/whoop-recovery-taking-hrv-to-the-next-level),
  [respiratory rate](https://whoop.com/thelocker/adding-respiratory-rate-to-recovery)).
- **Complaints:** a June 2026 update reportedly drew complaints about intrusive notifications and a confusing interface
  (rating 3.83 -> 3.13; single third-party source, **unverified**)
  ([mwm.ai](https://mwm.ai/articles/whoop-v5-58-0-update-triggers-user-backlash-over-intrusive-notifications-june-2026));
  forum thread "App Disappointment" ([WHOOP community](https://www.community.whoop.com/t/app-disappointment/16568)).
  Earlier: new users find it daunting, deeper screens not always intuitive ([Wareable](https://www.wareable.com/wearable-tech/whoop-5-review)).
- **Feeling (uncited):** near-black canvas, big bold numerals, one saturated verdict colour per score, dense, "lab".

### Oura
- **2024 structure:** five tabs -> three (**Today / Vitals / My Health**). Today = "front page of a news app" with
  score shortcuts and **one daily highlight that changes with time of day**; Vitals = each metric with **your
  personal baseline range**, down-arrow for top contributors, side-arrow for full detail, swipe between metrics;
  My Health = slow metrics (Cardiovascular Age, Resilience) + weekly/quarterly/yearly reports
  ([Oura, 3 Oct 2024](https://ouraring.com/blog/new-oura-app-experience/)).
- **Oct 2025 redesign:** "One Big Thing" at the top of Today; **parts of the app change colour with your biometrics**
  as an at-a-glance status, numbers still one tap away; new **Cumulative Stress** (31 days vs previous month,
  weekly, Low/Moderate/High, five named contributors) ([9to5Google](https://9to5google.com/2025/10/20/oura-app-redesign/),
  [TechCrunch](https://techcrunch.com/2025/10/20/oura-launches-redesigned-app-and-cumulative-stress-feature),
  [Wareable](https://www.wareable.com/wearable-tech/oura-cumulative-stress-cycle-insights-advisor-update-rollout-app-redesign)).
- **Readiness contributors:** each contributor gets a word band; HRV balance = last 14 days vs 3-month average,
  recency-weighted. Bands differ between Oura pages (Optimal >= 85 / Good 70-84 / Pay attention; newer page adds
  "Fair") and contributor count is 7 or 9 depending on page: **uncertain**
  ([support](https://support.ouraring.com/hc/en-us/articles/360057791533), [blog](https://ouraring.com/blog/readiness-score/)).
- **Tags + Discoveries:** tags on a day timeline; Discoveries = how tagged habits correlate with metrics (2024 post).
- **Praise / complaints:** circles with drop-downs "very clear"; adaptive ordering means readiness is not always
  first; redesigns hide data (see `inspiration.md` §1 Oura). I found **no** 2025-2026 press on backlash to the Oct
  2025 redesign.
- **Feeling (uncited):** calm, dark, soft gradients, light numerals, lots of air; wellness magazine, not sport.

### Apple (Fitness, Health, Vitals)
- **Vitals:** builds a **typical range** per overnight metric after 7 nights; alerts only when **>= 2 metrics** are
  outside the range and then **suggests explanations** (alcohol, illness, elevation, medication); iPhone shows per
  period "days High / Typical / Low" and outlier counts ([Apple Support](https://support.apple.com/120142),
  [Watch guide](https://support.apple.com/guide/watch/vitals-apd15aa7ed96/26/watchos)).
- **Sleep Score (watchOS 26):** three **visible point budgets**: duration 50, bedtime consistency 30, interruptions 20;
  each compared to your own average; 26.2 renamed the range labels; exact formula undisclosed
  ([AppleInsider](https://appleinsider.com/articles/25/09/12/how-sleep-score-works-on-apple-watch-with-watchos-26),
  [MacRumors 26.2](https://www.macrumors.com/2025/11/04/watchos-26-2-updates-sleep-score-ranges/),
  [Macworld critique](https://www.macworld.com/article/2947066/i-dont-trust-my-apple-watchs-sleep-score-and-neither-should-you.html)).
- **watchOS 26:** Liquid Glass material on navigation/controls; Workout Buddy recaps a workout in words afterwards
  ([Apple Newsroom, Jun 2025](https://www.apple.com/newsroom/2025/06/watchos-26-delivers-more-personalized-ways-to-stay-active-and-connected/)).
- **HIG "Charting data":** prefer common chart types; keep charts simple and **reveal detail progressively**; add
  **descriptive titles, subtitles, annotations, a headline summary** (Weather's "Chance of light rain in the next
  hour"); keep style/colour/marks **identical between the small and expanded version** of a chart; teach any novel
  chart (Activity rings animate one by one); accessibility labels + audio graphs
  ([HIG charting data](https://developer.apple.com/design/human-interface-guidelines/charting-data),
  [audio graphs](https://developer.apple.com/documentation/accessibility/representing-chart-data-as-an-audio-graph)).

### Strava, Athlytic, Bevel, Gentler Streak
- **Strava 2025:** Athlete Intelligence out of beta (written summary per activity; "80%+ find it helpful" is Strava's
  own survey); progress chart got a **compare mode** (recent period vs earlier period); iPhone + Watch redesign
  ([Wareable](https://www.wareable.com/news/strava-athlete-intelligence-full-launch-flyover-sharing-progress-comparison),
  [TechRadar](https://techradar.com/health-fitness/strava-has-quietly-added-four-2025-upgrades-you-might-have-missed),
  [the5krunner](https://the5krunner.com/2025/07/16/strava-app-redesign/)).
- **Athlytic:** Recovery vs Exertion with a **target exertion range derived from today's recovery**; praise for
  looks, complaint that only one chart supports press-and-slide scrubbing; recovery swings on odd HRV inputs
  ([App Store](https://apps.apple.com/us/app/athlytic-ai-fitness-coach/id1543571755)).
- **Bevel:** strain / recovery / sleep on one home dashboard; design praised ("incredible on iPhone and Watch");
  complaints: vague guidance, weak workout section; one user keeps another app because its **HR zones are easier to
  read** ([App Store](https://apps.apple.com/us/app/bevel-all-in-one-health-app/id6456176249),
  [justuseapp reviews](https://justuseapp.com/en/app/6456176249/bevel-ai-health-coach/reviews),
  [Lifehacker/Yahoo](https://tech.yahoo.com/wearables/articles/bevel-sort-makes-apple-watch-230000160.html)).
- **Gentler Streak (Apple Design Award 2024, Social Impact):** "It guided but it didn't push. And it wasn't based on
  numbers; it was more explanatory." / "Statistics are just numbers. Without knowing how to interpret them, they are
  meaningless." Rest is a valid outcome; monthly summary favours progress over comparison
  ([Apple Developer, Jul 2024](https://developer.apple.com/news/?id=3m0ht22s)). 2025 redesign: 4 -> 3 tabs, Activity
  Path (workload band) at the core ([BGR, Mar 2025](https://bgr.com/tech/gentler-streak-gets-a-major-redesign-focused-on-your-wellbeing/)).

## 2. Signature patterns across apps (convergence = safe bet)
1. **Three tabs**, daily -> metrics -> long-term (Oura, Gentler Streak, WHOOP Home/Health split).
2. **One verdict first**, then 2-3 reasons ("One Big Thing", Recovery %, readiness word).
3. **Score = sum of named contributors**, each with a word band and direction vs *your* baseline (Oura, WHOOP
   Healthspan "+/- years", Apple's 50/30/20 point budgets).
4. **Personal typical range** as the reference everywhere (Oura Vitals, Apple Vitals, WHOOP baselines).
5. **Behaviour -> next-morning effect** with an honest minimum sample and a correlation disclaimer (WHOOP 5+5 in 90
   days, Oura Discoveries).
6. **Slow metrics live elsewhere and update weekly** (Cardiovascular Age, WHOOP Age, Cumulative Stress).
7. **Words after a workout** (Strava Athlete Intelligence, Workout Buddy recap) and **compare with an earlier period**.
8. **Status colour as ambient cue**, numbers one tap away (Oura 2025).

## 3. Explainable charts for lay people (evidence)
- **Text + chart beats chart alone.** Readers prefer charts with text; the title is read first; annotations shape
  the takeaway; annotated charts with takeaway titles are rated clearer and more professional
  ([Stokes et al., "Striking a Balance", IEEE VIS 2022](https://arxiv.org/pdf/2208.01780),
  [annotation survey 2024](https://arxiv.org/pdf/2410.05579)).
- **Caption and chart must agree.** If the caption points at a feature the chart does not make prominent, readers
  ignore the caption and take the most prominent feature instead ([Kim et al., CHI 2021](https://arxiv.org/pdf/2101.08235)).
  So: make the thing the caption mentions visually prominent (highlight that bar/point), mute the rest.
- **Takeaway headline:** title states the main point and why it matters ([Flourish](https://flourish.studio/blog/text-in-data-visualization/));
  secondary text small, grey; on phones hide or move minor annotations below the chart
  ([Datawrapper](https://www.datawrapper.de/blog/text-in-data-visualizations)).
- **Health semantics + personal baselines** should be built into the chart (normal/concerning range adapted to the
  person), plus **time as a first-class axis** (calendar views), **compact glanceable forms**, and accessible palettes
  ([Lee, Bae, Li, Choe, arXiv Apr 2026](https://arxiv.org/html/2604.24448v1)). Lay people struggle to choose and read
  visual mappings themselves, so give fixed, well-chosen views, not a chart builder
  ([Choe et al., PervasiveHealth 2017](https://terpconnect.umd.edu/~choe/download/PervasiveHealth-2017-Choe-VisualizedSelf.pdf)).
- **Common chart types + consistency:** lines/bars over novel forms; same encoding in small and big version
  (HIG, above). A plain linear layout matched or beat fancier layouts for multivariate personal health data
  ([Cardiff thesis 2020](https://orca.cardiff.ac.uk/136219/1/2020alrehielymphd.pdf)).
- **Colour-blind safety:** do not separate by red vs green alone; vary lightness; blue/orange is a dependable pair;
  always add a redundant cue (label, icon, arrow, dash); check greyscale
  ([EU data viz guide](https://data.europa.eu/apps/data-visualisation-guide/accessible-colours),
  [Tableau](https://www.tableau.com/blog/examining-data-viz-rules-dont-use-red-green-together),
  [Datawrapper](https://www.datawrapper.de/blog/colorblindness-part2)).
- **Accessibility:** every chart gets an accessibility label with the takeaway and values; audio graph / data table
  alternative (HIG). Small multiples and reference lines: well-established practice; I found no 2025-2026 study
  specific to wearables, so treat as craft knowledge, not tested evidence.

## 4. Do / don't for GarminCoach charts
**Do**
- Put a **one-sentence takeaway above every chart** in plain NL/EN ("HRV ligt 3 nachten onder je normale band").
- Draw the **28-day personal band** as a quiet filled range behind the line; label it once in words ("jouw normaal").
- **Annotate the point that matters** (today, a workout, a journal item) directly on the chart; mute the rest.
- Show readiness as **contributors with a word + direction vs band** (5 rows), like a receipt that adds up.
- Use **small multiples** with shared x-axis (sleep / HRV / RHR / Body Battery stacked) instead of dual axes.
- Effect cards: **two dots or bars (with vs without) + N + size word**; hide until a minimum N, say why.
- Workout detail: HR line with zone bands, then a **"next 2 mornings"** mini chart against your band.
- Encode status with **position + word + icon**, colour third; blue/orange-family diverging, lightness-separated.
- Same chart style in a card and full screen; tap/scrub for exact values; data-table fallback for screen readers.
- Slow metrics (VO2max, fitness age, weight) on a weekly cadence and their own place.

**Don't**
- Rings/gauges for things that are not "progress to a goal"; dual-axis charts; 3D; area-stacks for lay users.
- Red vs green as the only signal; traffic-light everywhere.
- A score without its contributors, or a correlation without N and "dit is samenhang, geen bewijs".
- Adaptive ordering that moves the verdict around (Oura complaint); notifications nobody asked for (WHOOP 2026).
- Hiding data behind redesigns: every number stays one tap away.

## 5. What GarminCoach should take / avoid
**Take**
- 3-tab rhythm: **Vandaag / Lichaam & cijfers / Wat werkt** (+ settings), daily -> metrics -> long-term.
- Today = one verdict + max 3 reasons (we already have this; keep it fixed at the top).
- Vitals-style **"days High / Typical / Low"** summary per metric for a week or month.
- Apple-style **visible point budgets** or Oura-style contributor bands so the readiness score is self-explaining.
- WHOOP's **5+5 minimum** idea for effect cards, with a calendar "how often logged" view in the journal.
- Strava's **compare with earlier period** for workouts; a written recap of each workout (template text, no LLM).
- Gentler Streak's tone: guide, don't push; rest is a good outcome.

**Avoid (incl. the user's hard rule)**
- No warm cream/beige paper background with serif headings, no terracotta/orange accent, no purple-blue gradients,
  no emoji card soup, no default component-library look.
- No copying of WHOOP's black + neon verdict colours, Oura's soft-gradient look, Apple's ring motif or any brand
  colour/marks. Take the **patterns** (contributors, baseline band, one verdict), not the skin.
- No AI-coach chat (we have no LLM and nothing leaves the machine); no Healthspan-style "age" claims we cannot back
  with the Personal API data.

## 6. Open uncertainties
- WHOOP Behavior Insights launch date (Mar vs Apr 2026) and exact on-screen form: not verified (fetch blocked).
- Oura readiness band cut-offs and contributor count differ between Oura's own pages.
- WHOOP June 2026 rating drop: one third-party source only.
- Visual "feeling" lines are not sourced; verify with current screenshots before using as a reference.
