# Redesign phase 2: research (comparable apps and standards)

Status: research input for the redesign. Written 2026-11-29. Every claim links to its source. **[inferred]**
marks my own reading, not a statement from the source. Sources include vendor blogs, help centres, press and
individual user reviews. User reviews are anecdotal and are labelled as such.

Apps studied (six): **Oura** and **WHOOP** (recovery and AI coach), **Garmin Connect** (the data source; a
dashboard), **Runna** (coach and plan), **MacroFactor** (food log with an adaptive target), and **MyFitnessPal**
(food log; a 2026 redesign that went wrong, included as a cautionary example).

---

## 1. Per-app findings

### 1.1 Oura (recovery, "Today" first)

- **Navigation.** The October 2025 redesign cut five tabs (Home, Readiness, Sleep, Activity, Resilience) to three:
  **Today, Vitals, My Health**
  ([Oura blog](https://ouraring.com/blog/new-oura-app-experience/), [9to5Google](https://9to5google.com/2025/10/20/oura-app-redesign/)).
  Oura's stated reason was to reduce information overload and connect daily habits to long-term outcomes
  ([Oura blog](https://ouraring.com/blog/new-oura-app-experience/)).
- **IA by time horizon.** Today = the day. Vitals = core metrics with baseline ranges and contributor detail, with
  swiping between metrics. My Health = slower-moving metrics (Cardiovascular Age, Stress Resilience), trend graphs
  and shareable weekly, quarterly and yearly reports
  ([Oura blog](https://ouraring.com/blog/new-oura-app-experience/)).
- **Today screen.** Designed "like a news app's front page": quick links to the Sleep, Readiness and Activity
  scores at the top, a daily highlight that changes with the time of day, a **Timeline** of the day where you add
  tags and activities, and "Discoveries" that relate tagged habits to health changes
  ([Oura blog](https://ouraring.com/blog/new-oura-app-experience/)). 9to5Google calls the single daily insight the
  "One Big Thing" ([9to5Google](https://9to5google.com/2025/10/20/oura-app-redesign/)).
- **AI coach placement.** Oura Advisor (the LLM) is reached from **My Health**, not from a tab of its own
  ([9to5Google](https://9to5google.com/2025/10/20/oura-app-redesign/)).
- **Interaction.** Parts of the UI change colour with biometrics as a quick visual cue
  ([9to5Google](https://9to5google.com/2025/10/20/oura-app-redesign/)).
- **Reception.** 9to5Google says the app "was already one of the easiest health tracking apps to use". That is
  press framing, not a hands-on test ([9to5Google](https://9to5google.com/2025/10/20/oura-app-redesign/)).

### 1.2 WHOOP (recovery, coach in the tab bar)

- **Navigation.** A bottom navigation bar. **Coaching** can be reached straight from the bar, and everything else
  sits behind the far-right icon ([WHOOP: navigation bar](https://www.whoop.com/us/en/thelocker/app-update-navigation-bar),
  from search snippet; the page returns 403 to automated fetches). A new **Health** tab gathers Healthspan, Health
  Monitor, Hormonal Insights and Stress Monitor, depending on the membership tier
  ([WHOOP community](https://www.community.whoop.com/t/what-s-new-with-how-the-app-looks/822),
  [WHOOP 2025 roundup](https://www.whoop.com/us/en/thelocker/everything-whoop-launched-in-2025/)).
- **Home.** Moved from swipeable multi-tab pages to one denser, scrollable home page
  ([the5krunner](https://the5krunner.com/2025/10/15/whoop-homescreen-gets-a-revamp/)). Sleep, Recovery and Strain
  dials show scores at a glance and open detail on tap. **Weekly Plans** for training, rest and recovery are
  featured prominently ([WHOOP community](https://www.community.whoop.com/t/what-s-new-with-how-the-app-looks/822)).
- **Logging.** In October 2025 the "+" **Action** button became "more prominent and placed centrally" after a
  reviewer complained it was easily overlooked. Coach moved to the right-hand corner of the bar so it stays visible
  while you review previous days ([the5krunner](https://the5krunner.com/2025/10/15/whoop-homescreen-gets-a-revamp/)).
  The reviewer's reasoning was that Coach matters but is used less than the Action button, so logging should get
  the prominent spot (same source).
- **Coach and check-in.** A morning **Daily Outlook** sits in the Home daily summary
  ([WHOOP: new AI guidance](https://www.whoop.com/us/en/thelocker/new-ai-guidance-from-whoop/)) and pairs with a
  "Day in Review" at night (same source). Coach began as a text box on the main screen that opens a chat with
  suggested questions ([the5krunner 2023](https://the5krunner.com/2023/09/27/whoop-coach-openai-chargpt/)). The
  **Journal** of daily behaviours feeds insights and the coach
  ([WHOOP: Coach launch](https://www.whoop.com/us/en/thelocker/introducing-whoop-coach-powered-by-openai/)).
- **Criticism.** Users reported hallucinations, for example the coach claiming it had logged caffeine the user
  never had ([Gear Patrol](https://www.gearpatrol.com/fitness/whoop-ai-reddit-user-feedback-pros-cons/); anecdotal,
  Reddit-based).

### 1.3 Garmin Connect (dashboard; GarminCoach's data source)

- **Navigation.** The classic iOS bar had five items: My Day, Challenges, Calendar, News Feed, More. The bar is
  user-editable from More ("Edit") on iOS and via "Edit Tabs" on Android
  ([Garmin forum](https://forums.garmin.com/apps-software/mobile-apps-web/f/garmin-connect-mobile-ios/132742/customise-menu-items),
  [Garmin blog](https://www.garmin.com/en-US/blog/general/connect-features-you-should-know-about/)). Settings live
  under More > Settings ([DC Rainmaker](https://dcrainmaker.com/2024/01/garmin-connect-through.html)).
- **Home (2024 redesign, still current).** The redesign changed only the Home tab
  ([Notebookcheck](https://www.notebookcheck.net/Garmin-Connect-app-home-screen-refresh-now-available-for-all-users.830682.0.html)).
  From top to bottom: **Today's Activity** (completed and scheduled workouts, including TrainingPeaks and Garmin
  Coach), **In Focus** (up to five swipeable panels chosen from focus areas), a card you cannot configure, **At a
  Glance** (up to eight small metric cards), then Training Plans, Challenges and Events
  ([DC Rainmaker](https://dcrainmaker.com/2024/01/garmin-connect-through.html)). An "Edit Home" control sits at the
  bottom ([Android Authority](https://androidauthority.com/garmin-connect-redesign-3364392)).
- **Reception.** DC Rainmaker called it "a good start" for organisation, but disliked the card you cannot
  configure and the removal of the training-load number. Commenters complained about extra swiping and fewer
  visible metrics ([DC Rainmaker](https://dcrainmaker.com/2024/01/garmin-connect-through.html)).

### 1.4 Runna (coach and plan)

- **Navigation.** Today, Plan, Progress/Activities, Calendar and Profile are the main areas
  ([Runna: key features](https://support.runna.com/en/articles/10473504-guide-to-key-runna-features)). The guide does
  not label which of these are bottom tabs.
- **Today.** Called the "one-stop shop" for the day: the workout (run, strength or rest), tips, weekly mileage and
  "Instant Workout", plus a **plan adjustment tray** for catching up after missed sessions
  ([Runna: key features](https://support.runna.com/en/articles/10473504-guide-to-key-runna-features)). A third-party
  app map describes the cold-launch Today screen as a week strip, today's workout, a week overview and a record
  button ([Revyl Atlas](https://revyl-landing.pages.dev/atlas/runna/); third-party).
- **Adjusting the plan.** Temporary changes happen in the Calendar by **drag and drop**: within the same week or ±1
  week, one workout at a time, only onto a day with no planned run, with a warning if the move affects training.
  Permanent changes (days available, runs per week, long-run day) live under Plan > Manage Plan > Running Schedule.
  "+ Add" on a day adds an extra workout
  ([Runna: calendar](https://intercom.help/runna/en/articles/10137793-how-to-use-and-manage-your-training-calendar)).
  Manage Plan also covers holidays, B-races and "not feeling 100%"
  ([Runna: key features](https://support.runna.com/en/articles/10473504-guide-to-key-runna-features)).
- **Reception.** TechRadar: well-designed but basic ([TechRadar](https://www.techradar.com/health-fitness/fitness-apps/runna-review)).
  Some Trustpilot reviewers say missed workouts don't re-adjust, which contradicts the help centre
  ([Trustpilot](https://www.trustpilot.com/review/runna.com?page=2); anecdotal).
- **[inferred]** Drag-only moves fail WCAG 2.5.7 unless a non-drag alternative exists; the help article describes
  none ([Runna: calendar](https://intercom.help/runna/en/articles/10137793-how-to-use-and-manage-your-training-calendar)).

### 1.5 MacroFactor (food log with an adaptive target)

- **Navigation.** Primary pages are Dashboard, Food Log and Strategy, with More at the bottom right
  ([MacroFactor: log food](https://help.macrofactorapp.com/en/articles/215-how-to-log-food-in-macrofactor),
  [search snippets of help centre](https://help.macrofactorapp.com/en/articles/219-how-to-configure-your-food-logger)).
  **[inferred]** from help-centre wording; no official page lists the tab bar.
- **Logging entry points (seven):** widgets, long-press on the app icon, a configurable **Shortcuts toolbar**
  ("scanning barcodes or searching for foods with exactly one tap from any of MacroFactor's primary pages"), a big
  "+" on primary pages, a "+" per hour on the timeline, and create-and-add
  ([MacroFactor: log food](https://help.macrofactorapp.com/en/articles/215-how-to-log-food-in-macrofactor),
  [MacroFactor: dashboard revamp](https://macrofactor.com/dashboard-revamp/)). The toolbar fades on scroll and can
  be turned off ([MacroFactor: dashboard revamp](https://macrofactor.com/dashboard-revamp/)).
- **Logging methods.** Scan (barcode and label), Search (favourites, hourly go-tos and "Latest" shown before you
  type; results grouped as History, Custom, Common, Branded), Quick Add (kcal and macros, not saved), Library,
  **Describe** (typed or spoken), and **AI photo**
  ([MacroFactor: log food](https://help.macrofactorapp.com/en/articles/215-how-to-log-food-in-macrofactor),
  [MacroFactor: AI logging](https://macrofactor.com/ai-food-logging/)).
- **The Plate.** Every method stages items on a "Plate" (multi-add). You review and edit there, then "Log Foods"
  commits them all. AI results stream onto the Plate as editable items, can be split into ingredients, and
  "everyone reviews their AI results before logging". The AI UI deliberately avoids a chat format and shows only
  results ([MacroFactor: AI logging](https://macrofactor.com/ai-food-logging/),
  [MacroFactor: log food](https://help.macrofactorapp.com/en/articles/215-how-to-log-food-in-macrofactor)).
- **Dashboard.** It opens on progress against today's targets. A consumed vs remaining toggle is remembered.
  Expenditure and weight-trend widgets, an Energy Balance view, and charts over 3, 7, 14, 30 and 90 days with
  tap-and-hold tooltips ([MacroFactor: dashboard revamp](https://macrofactor.com/dashboard-revamp/)).
- **Adaptive target and check-in.** The Strategy page holds goal, program and coaching. A **weekly check-in**
  panel counts down to the next check-in, can be done up to two days early or moved to another weekday, reviews
  expenditure, weight and goal to set next week's targets, and can be dismissed with a later reminder
  ([MacroFactor: dashboard revamp](https://macrofactor.com/dashboard-revamp/)). Coaching styles are Coached,
  Collaborative and Manual ([Amy Food Journal review](https://amyfoodjournal.com/blog/macrofactor-review)).
- **Tone.** "Adherence neutral": no shaming, streaks reward the habit rather than perfection, and Energy Balance
  shows progress even below target ([MacroFactor: dashboard revamp](https://macrofactor.com/dashboard-revamp/)). A
  reviewer confirms there is no "red-number shame" ([Amy Food Journal review](https://amyfoodjournal.com/blog/macrofactor-review)).
- **Criticism.** Fast logging, but some reviewers find it hard to navigate and the dense dashboard overwhelming
  ([JustUseApp reviews](https://justuseapp.com/en/app/1553503471/macrofactor-macro-tracker/reviews) (anecdotal),
  [ScreensDesign](https://screensdesign.com/showcase/macrofactor-macro-tracker)).

### 1.6 MyFitnessPal (food log; a cautionary example)

- **What changed.** Version 26.16.0 (April 2026) replaced the classic **Diary** tab with a **Today** screen, with
  no way to roll back ([MWM](https://mwm.ai/articles/myfitnesspal-v26-16-0-replaces-diary-with-new-ui-sparking-rating-drop-in-april-2026),
  [MFP support](https://support.myfitnesspal.com/hc/en-us/articles/39985611667341), from search snippet).
- **Logging.** "Log" next to each meal section opens recents and frequents or search. A blue "+" in the bottom bar
  opens food, water, weight and exercise logging. Plans moved to the bottom bar
  ([MFP support](https://support.myfitnesspal.com/hc/en-us/articles/39985611667341), from search snippet).
- **Criticism (anecdotal).** More taps for basic tasks, the diary hidden behind "View All", per-meal macros harder
  to find, "a list of gigantic, space-consuming cards", and more work to log a full day
  ([PiunikaWeb](https://piunikaweb.com/2026/04/24/myfitnesspal-new-update-complaints/)). One source reports a
  sharp drop in the rating; I could not verify it
  ([MWM](https://mwm.ai/articles/myfitnesspal-v26-16-0-replaces-diary-with-new-ui-sparking-rating-drop-in-april-2026)).
- **[inferred] Lesson.** Turning a dense, editable list (the diary) into a feed of large cards costs speed for
  frequent loggers. Keep the meal list dense and one tap away.

---

## 2. Cross-app patterns

| Aspect | Oura | WHOOP | Garmin Connect | Runna | MacroFactor | MyFitnessPal | Most common pattern |
|---|---|---|---|---|---|---|---|
| **Tabs** | 3: Today, Vitals, My Health | Bottom bar: Home, Health, Community, Coach, More (exact set varies by version) | 5, user-editable: My Day/Home, Challenges, Calendar, Feed, More | Today, Plan, Progress, Calendar, Profile | Dashboard, Food Log, Strategy, More | Today, Plans, central "+", others | 3 to 5 tabs. "Today" first. A "More" or profile tab holds settings |
| **Home** | News-style front page: scores, one daily highlight, timeline | One scrollable page: dials, Weekly Plan, Daily Outlook | Sectioned cards, customisable | Today's workout, week strip, adjust tray | Targets progress plus widgets | Meal sections with Log buttons | Scores or progress at the top, then **one** recommendation, then the day's items |
| **Logging** | Tags and activities on the Today timeline | Central "+" Action button | Mostly automatic from the watch | "+ Add" on a day, Instant Workout | "+" on every primary page, configurable shortcuts toolbar, Plate | Per-meal "Log" plus central "+" | **A global "+" reachable from every primary tab**, opening a sheet of methods |
| **Plan** | — | Weekly Plans card on Home | Training Plans section on Home, Calendar tab | Calendar tab: drag to move; Manage Plan for permanent rules | Strategy tab (nutrition plan) | Plans tab | Today shows today's item. A separate week/calendar view for adjusting. Permanent rules kept apart from one-off moves |
| **Insights / trends** | Vitals (short term), My Health (long term) | Health tab | Detail pages behind cards | Progress | Dashboard charts (3 to 90 days) | Progress | Split by time horizon: today vs trends. Trends are one tap from the score that summarises them |
| **AI coach** | Advisor inside My Health | Coach in the tab bar, Daily Outlook on Home | — | — | AI only inside the logger (no chat) | AI coach added | Coach output shown **inline on Today** (outlook or highlight). Chat is secondary |
| **Check-in** | Tags on the timeline | Journal plus Daily Outlook/Day in Review | — | "Not feeling 100%" in Manage Plan | Weekly check-in panel (movable, dismissible, reminds later) | — | Short, optional, contextual. Missing one is never punished |

---

## 3. Standards summary (concrete rules)

### 3.1 Apple HIG (the target platform; the app must feel native on iOS)

**Tab bars** ([HIG: Tab bars](https://developer.apple.com/design/human-interface-guidelines/tab-bars))
- Use the tab bar for navigation, never for actions. "If you need to provide controls that act on elements in the
  current view, use a toolbar instead."
- Keep the bar visible across sections; only a modal may cover it.
- Never disable or hide a tab button. "If a section is empty, explain why its content is unavailable."
- Keep labels to single words where possible. Prefer filled SF Symbols.
- Avoid overflow: past the available width the trailing tab becomes "More", which hides content.
- Reserve badges for critical information.
- Each section keeps its own navigation state.
- iOS 26: the tab bar floats on Liquid Glass and can minimise on scroll. A bottom accessory (like Music's
  MiniPlayer) can move inline with the minimised bar. A dedicated search tab can sit at the trailing end.
- iPadOS: the tab bar sits near the top and can convert to a sidebar (`sidebarAdaptable`). If the tabs are
  customisable, keep the default list to five or fewer.

**Sidebars and split views** ([HIG: Sidebars](https://developer.apple.com/design/human-interface-guidelines/sidebars))
- "Consider using a tab bar first."
- Show no more than two levels of hierarchy in a sidebar; deeper data belongs in a split view with a content list.
- Let people hide the sidebar with the edge swipe, but don't hide it by default.

**Sheets** ([HIG: Sheets](https://developer.apple.com/design/human-interface-guidelines/sheets))
- Use sheets for scoped tasks: Cancel on the leading edge, Done on the trailing edge, and never a Done button
  without Cancel or Back.
- Show one sheet at a time; close the first before opening a second.
- Support the medium detent for progressive disclosure, and include a grabber on resizable sheets (it works with
  VoiceOver).
- Support swipe-to-dismiss. If there are unsaved changes, confirm with an action sheet.
- On iPad prefer the page or form sheet styles. Use full-screen modals for long or complex flows such as the
  camera.

**Segmented controls** ([HIG: Segmented controls](https://developer.apple.com/design/human-interface-guidelines/segmented-controls))
- Use them for closely related subviews (for example D/W/M/Y in Health), not for separate sections; those take a
  tab bar.
- At most about five segments on iPhone, equal widths, text or icons but not mixed, noun labels.

**Settings** ([HIG: Settings](https://developer.apple.com/design/human-interface-guidelines/settings))
- Choose good defaults and minimise the number of settings.
- Put task-specific options in the screen they affect, not in a settings area.
- Don't ask for setup information you can detect.
- Don't duplicate system settings such as accessibility or appearance.

**Entering data** ([HIG: Entering data](https://developer.apple.com/design/human-interface-guidelines/entering-data))
- Get data from the system where possible ("calendar information").
- Prefill reasonable defaults, and prefer pickers to typing.
- Support paste.
- Validate dynamically, and use number formatters for numeric fields.
- Use secure fields for secrets, and never prefill a password.

**Accessibility, type, materials**
- Targets: default 44×44 pt, minimum 28×28 pt. Spacing of about 12 pt around bezelled elements and about 24 pt
  around unbezelled ones ([HIG: Accessibility](https://developer.apple.com/design/human-interface-guidelines/accessibility)).
- Text: default body 17 pt, minimum 11 pt. Support enlarging text to at least 200%
  ([HIG: Accessibility](https://developer.apple.com/design/human-interface-guidelines/accessibility)).
  Keep truncation to a minimum at large sizes and switch to stacked layouts. Keep the hierarchy stable
  ([HIG: Typography](https://developer.apple.com/design/human-interface-guidelines/typography)).
- Contrast: 4.5:1 for text up to 17 pt, 3:1 for 18 pt or bold text. Check light and dark modes. Respect Increase
  Contrast, Reduce Motion (swap movement for fades) and alternatives to gestures (swipe actions also need a
  button). Don't convey meaning with colour alone
  ([HIG: Accessibility](https://developer.apple.com/design/human-interface-guidelines/accessibility)).
- Liquid Glass is only for the navigation and controls layer, never for the content layer, and used sparingly.
  Content uses standard materials ([HIG: Materials](https://developer.apple.com/design/human-interface-guidelines/materials)).
- Loading: show something as soon as possible, using placeholders. Let people do other things while content
  loads ([HIG: Loading](https://developer.apple.com/design/human-interface-guidelines/loading)).

### 3.2 Material 3 / Android adaptive guidance (the Compose vocabulary the code uses)

- **Window size classes (width):** compact < 600 dp, medium 600–840 dp, expanded 840–1200 dp, large 1200–1600 dp,
  extra-large ≥ 1600 dp. Use them for layout decisions, never for `isTablet` logic. Also check height (compact
  < 480 dp) ([Android: window size classes](https://developer.android.com/develop/ui/compose/layouts/adaptive/window-size-classes)).
- **Navigation:** a navigation bar in compact windows and a rail elsewhere. `NavigationSuiteScaffold` switches
  between them at runtime
  ([Android: adaptive navigation](https://developer.android.com/develop/ui/compose/layouts/adaptive/build-adaptive-navigation)).
  Use a navigation bar for 3 to 5 destinations
  ([SAP Fiori M3 nav bar](https://www.sap.com/design-system/fiori-design-android/v26-4/components/m3-standard-components/navigation-bar/usage)).
- **Canonical layouts**
  ([Android: canonical layouts](https://developer.android.com/develop/ui/compose/layouts/adaptive/canonical-layouts)):
  - *List-detail.* Both panes in expanded width; one pane in compact or medium. Narrowing keeps the detail
    visible, and widening shows the selection.
  - *Supporting pane.* The main pane takes about 70% at expanded width and 50/50 at medium; in compact the
    supporting content goes below or into a bottom sheet. The supporting content only makes sense next to the
    main content.
  - *Feed.* An adaptive grid (`GridCells.Adaptive`) that falls back to a single column.
- **Segmented buttons:** single-select, or multi-select with 2 to 5 items. Use chips beyond that
  ([Android: segmented button](https://developer.android.com/develop/ui/compose/components/segmented-button)).
- **Bottom sheets:** `ModalBottomSheet`, removed from composition when hidden
  ([Android: bottom sheets](https://developer.android.com/develop/ui/compose/components/bottom-sheets)).

### 3.3 WCAG 2.2 (new criteria; the full list is at [W3C: What's new in 2.2](https://www.w3.org/WAI/standards-guidelines/wcag/new-in-22/))

| SC | Level | Rule | GarminCoach relevance **[inferred]** |
|---|---|---|---|
| 2.4.11 Focus Not Obscured (Min) | AA | A focused component is not entirely hidden by author content | Floating tab bar, sticky "+" button and keyboard must not cover the focused field (Full Keyboard Access, food search) |
| 2.5.7 Dragging Movements | AA | Every drag function also works with a single pointer without dragging | Moving a workout or meal in the week plan needs a "Move to…" button or menu as well as drag. Sliders need steppers or a typed input |
| 2.5.8 Target Size (Min) | AA | Targets at least 24×24 CSS px, or spaced so a 24 px circle doesn't overlap | Apple's 44 pt default is stricter; adopt 44 pt |
| 3.2.6 Consistent Help | A | Help mechanisms appear in the same relative order | The coach/help entry point stays in the same place on every screen |
| 3.3.7 Redundant Entry | A | Don't ask again for information already given in the process | Prefill portions, weight and recent foods. The check-in shouldn't re-ask what Garmin already reported |
| 3.3.8 Accessible Authentication (Min) | AA | No cognitive test (such as remembering a password) without an alternative | Allow paste and password managers in the login and API-key fields; no copy-blocking |

The W3C page notes that 2.4.12, 2.4.13 and 3.3.9 are AAA.

### 3.4 Empty, loading and error states

- **Empty:** communicate system status (never "no data" while still loading), explain what will appear, and give
  a direct path to the action ([NN/g](https://www.nngroup.com/articles/empty-state-interface-design/)).
- **Loading:** show placeholders or a skeleton immediately. Use a determinate indicator when the duration is
  known and an indeterminate one otherwise ([HIG: Loading](https://developer.apple.com/design/human-interface-guidelines/loading)).
- **Error:** say what went wrong and how to fix it, and offer Retry. A blocked state (missing permission or key)
  is not a network error ([Toptal](https://www.toptal.com/designers/ux/empty-state-ux-design),
  [Cursa](https://cursa.app/en/page/state-handling-for-loading-empty-and-error-screens); design blogs). Per the
  HIG, never hide a tab because its content is missing; explain why instead
  ([HIG: Tab bars](https://developer.apple.com/design/human-interface-guidelines/tab-bars)).

### 3.5 Compose Multiplatform inside an iOS app

- **What the framework gives.** Compose for iOS has been stable since 1.8.0. JetBrains claims native scroll
  physics, native text selection, iOS-like navigation gestures and respect for system font size and contrast
  ([JetBrains 1.8.0 announcement](https://blog.jetbrains.com/kotlin/2025/05/compose-multiplatform-1-8-0-released-compose-multiplatform-for-ios-is-stable-and-production-ready/),
  vendor claim via search snippet).
- **Accessibility.** The accessibility tree loads on demand, which supports VoiceOver and Voice Control. Focused
  text fields are marked editable. VoiceOver scroll announcements and container traversal are supported, and
  Full Keyboard Access and AssistiveTouch work
  ([What's new 1.8](https://kotlinlang.org/docs/multiplatform/whats-new-compose-180.html)).
- **High contrast is manual.** M3 `ColorScheme` has no high-contrast palette, so you define one and observe
  `UIAccessibilityDarkerSystemColorsEnabled`
  ([Compose iOS accessibility](https://kotlinlang.org/docs/multiplatform/compose-ios-accessibility.html)).
- **Native text input** (UIKit `UITextInput`: caret, selection, system menus) is **experimental and opt-in** in
  1.11 ([What's new 1.11](https://kotlinlang.org/docs/multiplatform/whats-new-compose-111.html)).
- **Modals.** A Compose view presented as a modal `UIViewController` can be dismissed by swiping down
  ([What's new 1.8](https://kotlinlang.org/docs/multiplatform/whats-new-compose-180.html)).
- **Unconfirmed.** How Dynamic Type maps to `fontScale` is not officially documented. Community threads suggest
  `LocalDensity.fontScale` is populated on iOS ([Kotlin Slack](https://slack-chats.kotlinlang.org/t/16081202/hey-everyone-anyone-knows-how-to-disable-dynamic-scaling-fro?t=v2)).
  Verify on a device.
- **Missing pieces.** There is no full Cupertino theme. iOS-style pull-to-refresh and some native elements need
  custom work ([LinkedIn: CMP iOS in production](https://ua.linkedin.com/in/yurii-korol-08526160); one
  developer's opinion).
- **[inferred] Consequence.** M3 components render as Material, not iOS. To feel native, the chrome that people
  recognise as "iOS" (tab bar or sidebar, nav bar with large title, sheets with detents, the camera) is better
  drawn by the SwiftUI shell. Compose draws the content. GarminCoach already splits it this way: the SwiftUI shell
  draws its own bar (`mobile/ui/.../App.kt`, ADR 0012). Compose content should then follow HIG metrics (17 pt
  body, 44 pt targets, Cancel/Done placement) rather than M3 defaults where the two differ.

---

## 4. Implications for GarminCoach

1. **Keep a short tab bar of 4 to 5 tabs, ordered by time horizon** (Today → Week/Plan → Trends → …), like Oura's
   Today/Vitals/My Health split. Settings stays out of the bar, as in Garmin and MacroFactor (More or profile).
   **[inferred]** The current five (Vandaag · Week · Verloop · Trainingen · Dagboek) mixes horizons (Verloop) with
   object types (Trainingen, Dagboek). Phase 3 should test whether "Food" or "Coach" deserves a tab more than
   "Trainingen", now that the purpose is coach-first.
2. **Make Today a "front page"** in this order: readiness/sleep scores → **one** coach recommendation (Oura's
   "One Big Thing", WHOOP's Daily Outlook) → today's planned workout and meals with one-tap actions → calorie
   progress → check-in prompt. No dashboard of equal-weight cards (Garmin's criticism, MyFitnessPal's backlash).
3. **Add a global "+" (log) reachable from every primary tab**, as WHOOP, MacroFactor and MyFitnessPal do. It
   opens a medium-detent sheet: planned meal (one tap), search, barcode, describe, quick add, weight, check-in.
   It goes in a toolbar or as a tab-bar accessory, **not as a tab** (HIG: tabs navigate, they don't act).
4. **Adopt MacroFactor's "Plate" pattern for food.** Every method (search, barcode, describe-LLM, planned meal)
   stages editable items. The user reviews them and commits with one "Log" action. LLM estimates are shown as
   editable results, not as a chat, and must be reviewed before logging.
5. **Keep the food diary dense.** A compact per-meal list with totals and swipe or overflow actions, not big
   cards (MyFitnessPal's 2026 lesson). Show recents and favourites before the user types (MacroFactor search).
6. **Coach output belongs inline; chat is secondary.** Put proposals ("move run to Thu 18:00?", "swap dinner")
   on Today and Week as accept/decline cards, and open the chat from them. Keep the chat entry in one consistent
   place (WCAG 3.2.6). Because coach claims can be wrong (WHOOP hallucination reports), show what each proposal
   is based on and never apply one without the user accepting it.
7. **Separate "move this once" from "change the rules"** (Runna): one-off moves in the week view, permanent
   preferences (training days, time slots, calendars, meal rules) in a plan-settings page. Any drag to move must
   have a non-drag alternative such as "Move to…" or a day picker (WCAG 2.5.7).
8. **Make the adaptive calorie target a weekly check-in ritual** (MacroFactor): a visible countdown, it can be
   done early or moved, it is dismissible with a later reminder, and it explains what changed and why. The tone is
   adherence-neutral: no red "over" numbers and no streak shaming.
9. **Keep the daily check-in short and optional.** A few taps in a sheet, prefilled from what Garmin already
   reports (WCAG 3.3.7). Never re-ask known data. Missing a day must not degrade the UI.
10. **On iPad, use the tab-bar-to-sidebar pattern plus canonical layouts.** List-detail for Trends/Workouts and the
    food diary; a supporting pane for Week + coach and Today + food detail (about 70/30 at expanded, 50/50 at
    medium, a bottom sheet in compact). Choose layouts by width class, not device type. Keep sidebar hierarchy to
    two levels or fewer.
11. **Use iOS-native chrome, with Compose for content.** Sheets with Cancel/Done, a grabber and detents; one sheet
    at a time; swipe to dismiss with a confirmation if there are edits. Liquid Glass only on the bar or controls
    layer, never on cards. Barcode and camera stay native full-screen (as `BarcodeScanner.swift` does today).
12. **Targets and type:** 44×44 pt hit targets (above WCAG's 24 px), 17 pt body. Test the largest Dynamic Type
    sizes and reflow rows to stacked layouts. Verify on a device that iOS text size reaches Compose's `fontScale`.
    Provide a high-contrast palette, Reduce Motion fades, and status shown with icon or text as well as colour.
13. **Settings: few, grouped and in context.** Keys (Garmin, LLM), Mealie and Calendars go in a settings list.
    Task options (consumed vs remaining, chart range) sit on the screen they affect. Key fields allow paste and
    password managers (WCAG 3.3.8) and use secure entry. Never hide a tab when a key is missing: show a blocked
    state with a "Connect…" action.
14. **Design states for every screen.** A skeleton on first load. Empty = why it's empty plus the action ("No plan
    yet. Ask the coach to draft this week"). Error = cause plus Retry. A blocked state (no key, no calendar
    permission) is different from a network error. Never show "no data" while loading.
15. **Use a segmented control for horizons** (D/W/M/3M) inside Trends, with five or fewer segments and noun
    labels. Charts get tap-and-hold values (MacroFactor) and must not encode meaning in colour alone.
