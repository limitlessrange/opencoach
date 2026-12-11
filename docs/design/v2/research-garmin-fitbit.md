# Research: Garmin Connect, Fitbit / Google Health, Samsung Health (2025-2026)

- Status: **research input for the v2 (native + web) design, not binding.** Written 2026-11-22.
- Method: web search + reading press (9to5Google, Android Central, TechRadar, the5krunner, DC Rainmaker, Gadgets &
  Wearables, Notebookcheck), vendor manuals/support pages and Garmin forum threads. Reddit is quoted only second-hand
  via press. Screenshots were not inspected directly; any "visual feeling" line not backed by a URL is marked
  **(uncertain)** and comes from general product knowledge.
- Patterns are described in our own words. Do not copy brand names of metrics, marks, colours, icons or layouts 1:1.
- Reminder of our data limits (see `docs/design/inspiration.md`): the Personal API gives sleep, HRV, resting HR,
  Body Battery, stress, steps, activities; it does **not** give Garmin's own Training Readiness or acute load.

## 1. Garmin Connect

### What changed recently
- **The big home redesign is still the v5.0 one (announced CES, 8 Jan 2024; general release spring 2024)**, not a
  2025-2026 one. Home = sections: Today's Activity, *In Focus* (up to 5 swipeable topic panels), an unlabeled middle
  slot, *At a Glance* (up to 8 small metric cards, rest on a "see all" page), Events/Plans/Challenges.
  Detail pages behind the cards were left essentially unchanged.
  ([DC Rainmaker walk-through](https://www.dcrainmaker.com/2024/01/garmin-connect-mobile-revamp-walk-through.html),
  [Garmin blog](https://www.garmin.com/en-US/blog/fitness/new-garmin-connect-mobile/),
  [Notebookcheck: refresh for all users](https://www.notebookcheck.net/Garmin-Connect-app-home-screen-refresh-now-available-for-all-users.830682.0.html))
- **2025: Connect+ subscription** (~$6.99/month) with "Active Intelligence" AI insights and a performance dashboard.
  Free features stay free, per Garmin.
  ([TechRadar: six features behind the paywall](https://www.techradar.com/health-fitness/garmin-connect-plus),
  [Garmin: performance dashboard](https://www.garmin.com/en-US/blog/?p=35190))
- **Feb 2026 (Q1 feature update):** expanded Morning Report and "enhanced" Training Readiness on recent watches.
  What exactly changed is **not detailed** in the sources found.
  ([the5krunner Q1 2026](https://the5krunner.com/2026/02/24/garmin-q1-2026-feature-update/),
  [Garmin Feb 2026 PDF](https://www8.garmin.com/wearables/PDF/WearablesSoftwareUpdate/2026/February2026.pdf))
- **July 2026, Connect 5.27: "Essentials" row** on top of Home: four big cards for the core recovery numbers (sleep
  score, Body Battery, readiness, HRV status; selectable), each with value or word rating, a small graph and an icon;
  tap = the existing detail page. Opt-in in settings, rolled out unevenly. Launched alongside **CIRQA**, Garmin's
  screenless band (July 2026), so the app is the only screen for that device.
  ([Gadgets & Wearables: Essentials explained](https://gadgetsandwearables.com/2026/07/21/garmin-connect-essentials-explained/),
  [Notebookcheck 5.27](https://www.notebookcheck.net/Garmin-Connect-Latest-update-brings-improvements-not-just-for-CIRQA-users.1350752.0.html),
  [Garmin CIRQA press release](https://www.garmin.com/en-NZ/blog/meet-cirqa-smart-band-the-screen-free-health-and-fitness-tracker-from-garmin/),
  [Android Central on CIRQA](https://www.androidcentral.com/wearables/garmin/garmins-turn-the-cirqa-is-a-screenless-band-and-you-get-all-day-help-without-a-subscription))
  - Takeaway: after two years of "too many equal cards", Garmin itself moved to **a small fixed set of hero numbers
    first**. That is a strong signal for our Today screen.

### Signature patterns
- **Morning Report** (on the watch): appears at usual wake time; scrollable sequence (weather, sleep, overnight HRV
  status, readiness, training items...), user can reorder/choose items and write own daily messages.
  ([Garmin manual: Morning Report](https://www8.garmin.com/manuals/webhelp/GUID-8C2C402F-55AC-431F-9CF2-1442B89CE149/EN-US/GUID-4D26FDDC-63BD-4910-95B8-98937FEC2545.html),
  [Customizing](https://www8.garmin.com/manuals/webhelp/GUID-0F89E6A5-EC1C-4382-964E-27DC4B5FC932/EN-US/GUID-C6BB2D1C-393B-4777-A657-31A754D5B193.html))
- **Readiness = score + named factors + word band.** Factors: last night's sleep score, recovery time, HRV status,
  acute load, 3-night sleep history, 3-day stress history. Bands Prime/High/Moderate/Low/Poor, each with a plain
  phrase ("let your body recover").
  ([Garmin manual: Training Readiness](https://www8.garmin.com/manuals/webhelp/GUID-4A2FC8FE-7025-4AEC-946E-097B31131B45/EN-US/GUID-C21BE0C8-A08E-4DA1-B6C6-2E0E2DDDB372.html))
- **HRV status = 7-day average vs your personal baseline range**; chart shows nightly value, 7-day average line and
  a shaded baseline band; needs ~3 weeks of nights before a baseline exists.
  ([Garmin blog: HRV status](https://www.garmin.com/en-SG/blog/?p=1191))
- **Body Battery** as a 0-100 fuel gauge across the day with charge/drain events (see earlier research in
  `inspiration.md`).
- **Training load focus**: recent load split into low aerobic / high aerobic / anaerobic vs a target band, with
  labels like "anaerobic shortage". Labels differ between manual versions ("anaerobic focus" reads as both warning and
  praise), a clear explainability risk.
  ([Garmin manual: Training Load Focus](https://www8.garmin.com/manuals/webhelp/fenix66s6xpro/EN-US/GUID-C3205D96-DAB6-4C93-A225-5B8D7B5A5621.html))

### Visual feeling
- Tile/card based, stats as cards ([DC Rainmaker](https://www.dcrainmaker.com/2024/01/garmin-connect-mobile-revamp-walk-through.html)).
- **(uncertain)** Dark-first, near-black canvas, colour-coded gauge arcs and status colours per metric, many tiles
  of equal weight, utilitarian sans. Dense, "instrument" feel rather than "lifestyle".
- Users on iOS now call it dated and ask for transparency/Liquid Glass, larger-screen layouts, while keeping Garmin's
  identity; others reply that the last redesign "only got worse".
  ([Garmin forum: refresh the UI](https://forums.garmin.com/apps-software/mobile-apps-web/f/garmin-connect-mobile-ios/447191/refresh-the-garmin-connect-ui-for-a-more-modern-experience))

### Praise and complaints
- Praise: unmatched depth of data; the home revamp was aimed at the long-standing "cluttered and confusing" complaint
  and quick links into deep pages help ([DC Rainmaker](https://www.dcrainmaker.com/2024/01/garmin-connect-mobile-revamp-walk-through.html)).
- **Lost overview:** "I could see all relevant stats by just opening the app, now I have to scroll or swipe";
  "what UX designer thinks swiping left and right to see data is a good interface?"
  ([Garmin forum: updated home page](https://forums.garmin.com/apps-software/mobile-apps-web/f/garmin-connect-mobile-ios/369396/garmin-connect-mobile-updated-home-page),
  [forum: new home screen is useless](https://forums.garmin.com/apps-software/mobile-apps-web/f/garmin-connect-web/369400/new-home-screen-is-useless),
  [Advnture: feedback roundup](https://www.advnture.com/news/garmin-connect-feedback))
- **Customisation limits:** max 8 glance cards on Home, rest hidden; cards could be removed but reportedly not moved;
  requests to restore the old layout as an option.
  ([forum: 8 stats cards](https://forums.garmin.com/apps-software/mobile-apps-web/f/garmin-connect-mobile-andriod/369366/suggestions-for-adjustments-to-the-new-garmin-connect-mobile-interface-at-a-glance-8-stats-cards),
  [forum: why so many limitations](https://forums.garmin.com/apps-software/mobile-apps-web/f/garmin-connect-mobile-andriod/370178/why-so-many-limitations-in-new-garmin-connect-remove-them-garmin))
- **Numbers replaced by words:** the Training Status panel dropped the actual load number for generic terms
  ([DC Rainmaker](https://www.dcrainmaker.com/2024/01/garmin-connect-mobile-revamp-walk-through.html)).
- **AI insights that state the obvious:** Active Intelligence "subtracts the steps completed from the step goal" and
  tells you to walk more; strong backlash against the paywall itself.
  ([TechRadar: AI feature is bad](https://techradar.com/health-fitness/smartwatches/garmins-new-subscription-ai-feature-is-hilariously-bad-so-far),
  [TechRadar: user revolt](https://www.techradar.com/health-fitness/smartwatches/furious-garmin-users-revolt-over-new-subscription-service-we-need-to-take-a-firm-stand),
  [Android Authority](https://androidauthority.com/everyone-hates-garmins-new-paid-connect-subscription-3544565))
- Stability: 5.27 Android users reported widget loading errors
  ([Garmin forum](https://forums.garmin.com/apps-software/mobile-apps-web/f/garmin-connect-mobile-andriod/440453/gcm-android-v5-27---many-loading-errors)).

## 2. Fitbit -> Google Health

### Timeline
- **Aug 2025:** Google announces a full Fitbit app redesign built around a Gemini personal health coach; four tabs
  **Today / Fitness / Sleep / Health**; floating "Ask Coach" on every page; preview from Oct 2025 (US, Premium).
  ([Google blog](https://blog.google/products-and-platforms/devices/fitbit/fitbit-ai-personal-health-coach-preview/),
  [9to5Google](https://9to5google.com/2025/08/20/fitbit-app-coach-redesign/),
  [Engadget](https://www.engadget.com/ai/a-closer-look-at-googles-ai-health-coach-and-the-redesigned-fitbit-app-160041881.html))
- **Nov 2025:** described as Google's most complete **Material 3 Expressive** app; Mar 2026 (v4.64) dropped the
  floating toolbar, added a mic button for the coach.
  ([9to5Google M3E](https://9to5google.com/2025/11/09/fitbit-material-3-expressive/),
  [9to5Google toolbar](https://9to5google.com/2026/03/12/fitbit-material-3-expressive-toolbar/))
- **19 May 2026:** the Fitbit app **became "Google Health"** for everyone, forced migration, no way back; heavy
  backlash; Google published a fix roadmap a week later.
  ([9to5Google roadmap](https://9to5google.com/2026/05/27/google-health-roadmap-fitbit-backlash/),
  [the5krunner design critique](https://the5krunner.com/2026/05/28/google-health-design-fitbit-problem/),
  [TechRadar](https://techradar.com/health-fitness/fitness-apps/google-health-is-getting-heat-for-being-unbelievably-bad-after-replacing-the-fitbit-app-but-google-says-fixes-are-coming),
  [PiunikaWeb](https://piunikaweb.com/2026/05/25/google-health-app-fitbit-backlash-missing-features-ui-changes/))

### Signature patterns
- **Today = a row of "focus metrics" (bars + one ring) on a coloured top layer, then a feed** (upcoming workouts,
  recent activity, progress reports) sliding over it as a sheet. All four tabs share that structure.
  ([Engadget](https://www.engadget.com/ai/a-closer-look-at-googles-ai-health-coach-and-the-redesigned-fitbit-app-160041881.html),
  [9to5Google M3E](https://9to5google.com/2025/11/09/fitbit-material-3-expressive/))
- **One colour per domain**, kept consistent: sleep = purple, activity/fitness = teal, UI accent = default blue (no
  dynamic colour). ([9to5Google M3E](https://9to5google.com/2025/11/09/fitbit-material-3-expressive/))
- **Weekly cardio load target** (ring) instead of a daily goal, so a busy or sick day can be made up later; came
  after Reddit threads like "Cardio load baffles me". Calculation itself unchanged.
  ([Yahoo/Engadget: fixing cardio load](https://tech.yahoo.com/wearables/articles/fitbit-finally-fixing-cardio-load-200000470.html),
  [Android Central impressions](https://www.androidcentral.com/apps-software/google-health-app-impressions))
- **Readiness**: 1-100, Low..High, from HRV, resting HR and recent sleep vs a personal baseline (4 days of wear first).
  ([Google Health support](https://support.google.com/googlehealth/answer/14236710?hl=en))
- **Time-range chips D / W / M / 3M / Y** on stat pages; charts animate in left-to-right; a coach shortcut on every
  metric. ([9to5Google M3E](https://9to5google.com/2025/11/09/fitbit-material-3-expressive/))
- Coach keeps editable "Coach Notes" (goals, injuries) the user can review and delete
  ([Engadget](https://www.engadget.com/ai/a-closer-look-at-googles-ai-health-coach-and-the-redesigned-fitbit-app-160041881.html)).

### Visual feeling
- Colourful, animated, "easy to see"; clearly more modern than the old app
  ([Android Central](https://www.androidcentral.com/apps-software/google-health-app-impressions)). Rounded M3E shapes,
  big pills, ring + bars. Light and dark mode. Sleep views judged clean (9/10), other charts blurry/unpolished; ring
  label overflow and a big circle unbalanced against rounded rectangles
  ([the5krunner](https://the5krunner.com/2026/05/28/google-health-design-fitbit-problem/)).

### Praise and complaints
- Praise: more data at a glance; four tabs clearer than three; weekly target more forgiving; coach pushed back on
  overtraining ([9to5Google impressions](https://9to5google.com/2025/08/24/fitbit-app-redesign-impressions/),
  [Android Central](https://www.androidcentral.com/apps-software/google-health-app-impressions)).
- **"Walls of words":** AI paragraphs take ~a quarter of the screen; "eyes glaze over"; asks to cut summaries to one
  or two sentences and put the rest behind "more".
  ([9to5Google impressions](https://9to5google.com/2025/08/24/fitbit-app-redesign-impressions/),
  [the5krunner](https://the5krunner.com/2026/05/28/google-health-design-fitbit-problem/))
- **Core numbers moved several taps deep; tiles not reorderable; data moved and felt lost; runs mislabelled as
  workouts (maps/pace gone); stale tiles disagreeing with detail views.** Google promised: concise coach messages
  "with more charts, maps and glanceable stats", rearrangeable Today/Health dashboards, hourly step charts, a fix for
  tile/detail inconsistency. ([9to5Google roadmap](https://9to5google.com/2026/05/27/google-health-roadmap-fitbit-backlash/))

## 3. Samsung Health (brief)
- June 2026 redesign: streamlined around Activity, Mindfulness, Nutrition, Sleep, Vitals; daily tips; an AI "Energy
  Score"; morning vitals check vs your resting baselines that **only notifies on a significant deviation**; daily
  cardio load with suggested targets and rest. Visual details not reported.
  ([SamMobile](https://www.sammobile.com/news/major-samsung-health-update-revamped-ui-new-ai-features))
- 2025: Bedtime Guidance from 3 days of sleep/circadian data, with an explicit "not for diagnosis" note
  ([Samsung newsroom](https://news.samsung.com/global/new-features-on-one-ui-8-watch-help-users-build-healthier-habits)).

## 4. Cross-cutting lessons (2024-2026)
1. **Hero numbers first, everything else one tap away.** Garmin (Essentials, 2026) and Google (focus metrics) both
   converged on a fixed small set of big numbers at the top after equal-card grids drew complaints.
2. **Text must be short and earned.** Both "AI insight" launches were criticised for obvious or long text. A sentence
   that names a cause and a comparison beats a paragraph.
3. **Explain against *your* baseline.** Every platform anchors HRV/RHR/readiness to a personal range; show the band.
4. **Words + numbers, never words instead of numbers** (DC Rainmaker on Training Status).
5. **Weekly framing forgives** (cardio load target); daily goals feel punitive.
6. **Don't move users' data around.** Forced migration and "where is my X" drove the 2026 Google Health backlash.
7. **Alert by exception** (Samsung): stay quiet when everything is normal.
8. **Consistent colour per domain** helps scanning; but status colour (good/bad) and domain colour must not collide.

## 5. What GarminCoach should take
- **Today hero:** one call sentence + max 3 reasons (already ours) sitting above **3-4 fixed hero tiles** (sleep,
  HRV vs band, resting HR vs band, Body Battery), each: number, word, 7-day spark, tap -> detail. No swipe carousels.
- **Readiness explainer:** score + 5 contributors, each a short horizontal bar placed **inside your 28-day band**,
  with a word and arrow. Labels in plain NL/EN, never ambiguous ("focus" style labels avoided).
- **Baseline band charts** as the house chart: line for nightly value, bold 7-day average, soft band for normal range,
  today's dot emphasised, a one-line caption ("Lager dan normaal voor jou, 3e nacht op rij").
- **Weekly framing** for load/activity (week strip, "3 of ~4 sessions"), not daily red/green goals.
- **Time-range chips** (7D / 4W / 3M / 1Y) on detail charts; charts draw in once, no looping motion.
- **Domain colour system** (sleep, recovery, strain/workouts, body) separate from a small status scale.
- **Quiet by default:** surface a deviation only when it is outside the band; otherwise "normaal".
- **Effect cards** ("What works for you") stay short: effect, N, size word, link to the evidence chart.
- **User control:** reorder/hide hero tiles; never hide numbers behind words.
- **Phone + tablet layouts** (users ask Garmin for larger-screen use): iPad = two-column, hero + detail side by side.

## 6. What GarminCoach should avoid
- Equal-weight card grids, swipe-only carousels and hidden "see all" pages (Garmin v5 complaints).
- Paragraph insights, chat bubbles, floating "ask" buttons, sparkle icons (Google Health "walls of words"; also
  reads as generic AI UI, which the user forbids).
- Insights that restate the obvious ("you took fewer steps than your goal").
- Words replacing numbers; ambiguous labels.
- Ring + rectangle mixes that don't align, labels overflowing rings, blurry/low-res charts.
- Copying proprietary metric names as ours (we cannot compute Garmin's Training Readiness; label our own score as
  ours and show where each input comes from).
- Copying Material 3 Expressive wholesale or any brand palette (Fitbit teal/purple, Garmin's status colours); we use
  patterns, not their visuals. Also no cream/serif look, terracotta accent or purple-blue gradients (user rule).

## 7. Open / uncertain
- Exact 2026 changes to Garmin's Morning Report and Training Readiness: not documented in sources found.
- Garmin Connect colour/typography details: not verified against current screenshots.
- Google Health post-roadmap state (after June 2026) and Samsung Health's visual style: not verified.
- TechRadar's one-year Connect+ poll (>1,000 users) exists but its results could not be read
  ([TechRadar](https://www.techradar.com/health-fitness/ill-switch-to-another-brand-i-polled-over-1-000-garmin-users-to-see-what-they-thought-of-garmins-connect-premium-tier-one-year-after-its-launch)).
