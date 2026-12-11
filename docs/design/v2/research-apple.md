# Research: Apple design direction for an iPhone + iPad health app (2025-2026)

Researcher: UX research (design team v2), 2026-11-22. Scope: what Apple's current platform (iOS/iPadOS 26, iOS 27 as
announced at WWDC26) expects from a health/fitness app, and what that means for GarminCoach's Compose Multiplatform
client (ADR 0012). Every claim has a source; **[uncertain]** marks claims from secondary sources or that I could not
confirm in Apple's own text. We describe patterns only: no Apple assets, icons, ring graphics or screenshots are copied.

## 1. The platform in one paragraph

Liquid Glass (June 2025) is a translucent material that "reflects and refracts its surroundings" and was rolled out
across iOS/iPadOS/macOS/watchOS/tvOS 26 ([Apple Newsroom](https://www.apple.com/ma/newsroom/2025/06/apple-introduces-a-delightful-and-elegant-new-software-design/)).
Its core rule: glass is a **separate functional layer for controls and navigation that floats above content**;
content itself is not glass ([HIG Materials](https://developer.apple.com/design/human-interface-guidelines/materials.md)).
The launch drew heavy readability criticism ([MacRumors, Sep 2025](https://www.macrumors.com/2025/09/17/ios-26-liquid-glass-critiques/);
[Apple Dev Forums](https://developer.apple.com/forums/thread/811219)); Apple added a Clear/Tinted choice in iOS 26.1
([MacRumors how-to](https://www.macrumors.com/how-to/ios-26-1-reduce-liquid-glass-effects/)) and in iOS 27 a
transparency slider "from ultra clear to fully tinted", better diffusion behind glass, darker edges, and a uniform
toolbar band for legibility when content scrolls under floating bars ([MacRumors, Jun 2026](https://www.macrumors.com/2026/06/10/how-liquid-glass-is-changing-in-ios-27/)).
Direction of travel: **less see-through, more legible**. A health app that bets on transparency is betting against
where Apple is going.

## 2. Findings by topic

### Layout, hierarchy, shape
- WWDC25 "Get to know the new design system" frames the redesign as hierarchy, harmony, consistency; community notes
  report bolder, left-aligned typography, concentric corner radii (inner radius = outer radius minus padding), and
  heavy use of capsules ([WWDC25 session 356](https://developer.apple.com/videos/play/wwdc2025/356/);
  [WWDC Notes](https://wwdcnotes.com/documentation/wwdc25-356-get-to-know-the-new-design-system/)). **[uncertain:
  wording from secondary summaries, not Apple's transcript.]**
- "Hierarchy expressed through layout and grouping, not decoration" ([yaacoub.github.io summary](https://yaacoub.github.io/articles/swift-tip/apple-s-new-design-language-wwdc25)). **[secondary]**
- Backgrounds: iOS has two dynamic background sets, *system* and *grouped*, each with primary/secondary/tertiary
  levels to express nesting ([HIG Color](https://developer.apple.com/design/human-interface-guidelines/color.md)). The
  grouped set (light grey canvas, white groups; black canvas, dark-grey groups) is the look of Health and Settings.

### Navigation (iPhone tab bar, iPad sidebar)
- Tab bar = navigation, never actions; always visible; single-word labels; filled symbols; no overflow "More" tab;
  never hide or disable a tab, explain empty sections instead ([HIG Tab bars](https://developer.apple.com/design/human-interface-guidelines/tab-bars.md), updated Dec 2025 and Jun 2026).
- iPhone: the bar floats on glass at the bottom and can **minimize on scroll**; an optional bottom accessory sits above
  it (Music MiniPlayer); a dedicated search tab may sit at the trailing end (same source).
- iPad: the tab bar sits near the **top**, optionally convertible to a **sidebar** (`sidebarAdaptable`); aim for a
  default of **five or fewer** tabs so compact and regular sizes stay continuous (same source).
- iPadOS 26 windowing: every app gets freely resizable windows; Apple says "start with a tab bar" when unsure, treat a
  narrow window as a width change, and keep layout changes **non-destructive** on resize
  ([WWDC25 session 208](https://developer.apple.com/videos/play/wwdc2025/208/); [What's new in iPadOS 26](https://developer.apple.com/ipados/whats-new/)).

### Typography and Dynamic Type
- iOS default body 17 pt, minimum 11 pt; avoid Ultralight/Thin/Light; keep few typefaces; use text styles so Dynamic
  Type and Bold Text work; custom fonts must implement the same scaling
  ([HIG Typography](https://developer.apple.com/design/human-interface-guidelines/typography.md)).
- At accessibility sizes: stack instead of inline, fewer columns, minimal truncation, keep primary content at the top,
  and prioritize what grows (tab titles need not) (same source).
- Families: SF (Pro, Compact, Mono, Rounded) and the serif New York (same source). SF fonts/Symbols are licensed for
  Apple-platform apps; Apple won't interpret the licence for specific uses
  ([Dev Forums 703014](https://developer.apple.com/forums/thread/703014); [Dev Forums 757407](https://developer.apple.com/forums/thread/757407)). **[uncertain for a non-UIKit renderer]**

### Colour, dark mode, contrast
- Never use one colour for two meanings; supply light, dark **and increased-contrast** variants of every custom colour
  (Increase Contrast makes differences "far more apparent"); don't convey information by colour alone
  ([HIG Color](https://developer.apple.com/design/human-interface-guidelines/color.md)).
- On glass: apply colour **sparingly**, only to a primary action or status; tint the background of the single
  prominent button, not many controls; with colourful content, keep bars monochrome (same source).
- Apple's 2025 system palette is saturated (e.g. green 52,199,89; blue 0,136,255) with darker accessible variants
  (green 0,137,50) for Increase Contrast (same source, specifications table).

### Charts (the most relevant part for "explainable graphs")
- Headline first: "Summarize the main message of your chart"; Weather's one-line rain summary above the chart is
  Apple's canonical example ([HIG Charts](https://developer.apple.com/design/human-interface-guidelines/charts.md);
  [HIG Charting data](https://developer.apple.com/design/human-interface-guidelines/charting-data.md)).
- Keep charts simple and reveal detail gradually; prefer bar/line/point; teach any novel chart (Activity introduced its
  rings by animating each one) ([Charting data](https://developer.apple.com/design/human-interface-guidelines/charting-data.md)).
- Axes: zero baseline for bars; **not** for heart rate (a zero floor hides the resting vs active difference); familiar
  tick steps (0, 5, 10); few, light grid lines when the chart is scrubbable; Y axis may sit on the trailing side to keep
  a clean leading edge ([HIG Charts](https://developer.apple.com/design/human-interface-guidelines/charts.md)).
- Interaction: scrub across the whole plot area (big hit target); never require interaction to see the key fact
  (same source).
- Consistency: the Health **Trends** mini-chart and its expanded version share type, colour, marks and annotations;
  same dataset = same chart style everywhere ([Charting data](https://developer.apple.com/design/human-interface-guidelines/charting-data.md)).
- Accessibility: a label per meaningful mark or group, Audio Graphs summaries, no subjective words ("rapidly") in
  labels, spell out units ("60 minutes", "June 6") ([HIG Charts](https://developer.apple.com/design/human-interface-guidelines/charts.md)).
- Distinguish series by **shape as well as colour** (Health's blood pressure uses circle vs diamond) (same source).

### Health/Fitness feature patterns (2024-2026)
- **Vitals**: a personal "typical range" per overnight metric after 7 nights; alert only when **two or more** metrics
  are out of range, with possible factors; history shows days High/Typical/Low
  ([Apple Support 120142](https://support.apple.com/120142); [Watch guide](https://support.apple.com/guide/watch/apd15aa7ed96)).
- **Training Load**: last 7 days vs previous 28 days, two lines (28-day muted, 7-day coloured), needs 28 days of
  baseline ([Apple Watch guide](https://support.apple.com/guide/watch/apde4c07a6cf); [DC Rainmaker](https://dcrainmaker.com/2024/07/apples-training-load-vitals-watchos11.html)).
  Per-workout effort shown as bands Easy/Moderate/Hard/All Out ([Dev Forums 765438](https://developer.apple.com/forums/thread/765438)). **[1-10 vs CR-10 scale unconfirmed]**
- **Sleep Score** (iOS/watchOS 26): duration, bedtime, interruptions ([AppleInsider](https://appleinsider.com/articles/25/09/12/how-sleep-score-works-on-apple-watch-with-watchos-26)).
  In 26.2 Apple **renamed the bands** to Very Low / Low / OK / High / Very High (dropping "Excellent") "to better match
  how people might be feeling" ([MacRumors, Nov 2025](https://www.macrumors.com/2025/11/04/watchos-26-2-updates-sleep-score-ranges/)).
  Lesson: neutral, felt-sense words beat grades. Criticism: no explanation of *why* a sub-score is low
  ([Macworld](https://www.macworld.com/article/2947066/i-dont-trust-my-apple-watchs-sleep-score-and-neither-should-you.html)).

### Widgets and Live Activities
- Widgets render as full colour, **accented** (tinted / clear glass; system splits views into accent and primary groups)
  or **vibrant** (Lock Screen, greyscale); design for all; deep-link to the exact screen; refresh is budgeted, so show
  stale data with its time rather than a placeholder ([HIG Widgets](https://developer.apple.com/design/human-interface-guidelines/widgets.md)).
- Widgets and Live Activities are WidgetKit/SwiftUI only (same source); a Compose app needs a small Swift extension.
  Live Activities suit ongoing events; GarminCoach has none (pull-only sync), so they are out of scope.

### Accessibility in general
- Reduce Transparency and Increase Contrast now reshape glass ([MacRumors iOS 27](https://www.macrumors.com/2026/06/10/how-liquid-glass-is-changing-in-ios-27/));
  users still report low contrast with both on ([Dev Forums 811219](https://developer.apple.com/forums/thread/811219)).

## 3. Visual feeling (Apple health apps, 2026)
Neutral grey/black canvas, grouped rounded panels, one saturated colour per *metric* (not per screen), big bold
numbers in SF with small grey units, left-aligned headlines that read as a sentence, sparse light grid lines, chrome on
glass at the edges only. Calm and clinical rather than branded; personality comes from data colour and motion.

## 4. What users praise and complain about
- Praise: glass improves affordance of controls ([MacStories iOS 26 review](https://www.macstories.net/stories/ios-and-ipados-26-the-macstories-review/3));
  Tinted/slider choice welcomed ([9to5Mac](https://9to5mac.com/2025/10/21/ios-26-1s-new-liquid-glass-setting-is-a-win-for-apple-and-users-alike/)).
- Complaints: readability over busy content ([MacRumors](https://www.macrumors.com/2025/09/17/ios-26-liquid-glass-critiques/));
  "ill-conceived" overhaul ([Six Colors](https://sixcolors.com/post/2025/09/ios-26-review-through-a-glass-liquidly/));
  watchOS 26 Workout app: smaller targets, wrong workout started ([MacRumors, Nov 2025](https://www.macrumors.com/2025/11/20/apple-watch-users-workout-app-complaints/));
  scores without reasons (Macworld above). **[forum posts are anecdotal]**

## 5. Compose Multiplatform: what translates and what does not
| Apple element | In CMP (draws its own pixels via Skia) |
|---|---|
| Liquid Glass tab bar / nav bar | **Not drawn by Compose.** JetBrains' documented route: a native SwiftUI `TabView` + `NavigationStack` shell, Compose renders each screen ([Kotlin docs: Liquid Glass](https://kotlinlang.org/docs/multiplatform/ios-liquid-glass.html)). Costs: two nav paths, state mirroring. Compose look-alike libraries are approximations (same source). Architect decision vs ADR 0012's "thin shell". |
| Grouped backgrounds, panels, radii, capsules | Fully reproducible as tokens. |
| Chart guidance (headline, axes, scrubbing, shape+colour) | Fully reproducible; Swift Charts and Audio Graphs are **not** available, so we draw charts and write semantics ourselves. |
| VoiceOver, Full Keyboard Access | Supported via Compose semantics mapped to iOS accessibility ([Kotlin docs: iOS accessibility](https://kotlinlang.org/docs/multiplatform/compose-ios-accessibility.html)). |
| Increase Contrast | Manual: own high-contrast palettes, switch on `UIAccessibilityDarkerSystemColorsEnabled` (same source). |
| Dynamic Type | **[uncertain]** Not documented by JetBrains; community reports Compose scaling differs from iOS's non-linear scale ([Kotlin Slack](https://slack-chats.kotlinlang.org/t/16150007/hi-i-m-trying-out-different-ways-to-use-compose-multiplatfor)). Must be spiked and tested at AX sizes. |
| Reduce Motion / Reduce Transparency | **[uncertain]** not documented; read via platform API and pass into theme. |
| SF Pro / SF Symbols | **[uncertain]** licensing for a non-UIKit renderer; safer: an open-licence sans + own icon set. |
| Widgets | Needs a Swift WidgetKit extension; later level. |

## 6. What GarminCoach should TAKE
1. **Sentence headline above every chart** (our "trends in words" fits exactly): what happened, then the chart, then detail on tap.
2. **Personal band, not grades**: readiness contributors drawn against the 28-day band, like Vitals' typical range;
   use neutral band words (Lower than usual / Usual / Higher than usual), as Sleep Score's 26.2 renaming did.
3. **Explain the why**: every score lists its contributors (the main complaint about Apple's Sleep Score).
4. **One colour per metric, reused everywhere** (HRV always the same hue in Today, Day details, widgets); series also
   differ by shape or dash; supply light, dark and increased-contrast values per token.
5. **Charts**: HR axis not from zero; bars from zero; light trailing Y axis; whole-plot scrubbing; nothing hidden
   behind interaction; mini-chart and full chart share style.
6. **Navigation**: four or five tabs with one-word labels (e.g. Today, Workouts, Insights, Journal, Body); Settings via
   a top-trailing button, not a tab; iPad: top tab bar convertible to sidebar plus a two-column detail layout that
   survives window resizing non-destructively.
7. **Neutral grouped canvas** (cool grey / true black) with opaque panels: Apple-native and clearly away from the
   cream/serif web look.
8. **Bold, left-aligned, large numerals** with tabular figures and small units; regular-to-bold weights only, body >= 17 pt.
9. **Big targets** (the watchOS 26 Workout backlash): >= 44 pt, the check-in and journal toggles especially.
10. **Teach novel visuals once** (body map, effect cards) with a short first-run animation or explainer.

## 7. What GarminCoach should AVOID
- Faking Liquid Glass inside the content layer, or translucent panels over charts (against HIG; the readability backlash).
- Rings or three-ring progress motifs (signature Apple Activity visual) and any SF Symbol or Apple icon copied as an asset.
- Grade words like "Excellent/Poor" and red/green as the only signal.
- Accent colour on many controls; colour that means two things (e.g. the accent also used for "high stress").
- Hiding or disabling tabs when data is missing: show an explained empty state.
- Dense, interaction-only charts; abbreviations in accessible labels ("6/6", "60m").
- Assuming Dynamic Type, Reduce Motion or high contrast "just work" in Compose: verify in the simulator at AX5.
