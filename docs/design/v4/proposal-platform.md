# v4 proposal: platform (Apple HIG 2026 / iPadOS 26, web parity, accessibility)

- Author: platform designer, Level 12, 2026-11-23. Input: `plan.md`, `../v3/system.md`, ADR 0012, `../v3/app-shots/`,
  `../v3/web-shots/`, the user's iPad Today (structure only), and the code (`mobile/ui/.../components/Navigation.kt`,
  `theme/Accessibility.ios.kt`, `iosApp/GarminCoach/GarminCoachApp.swift`, `frontend/` CSS).
- Scope: chrome, navigation, motion, haptics, input, accessibility. Colour roles, type and charts belong to the other
  three proposals; I only state the platform constraints they must respect.

## 1. What "premium" means on iOS/iPadOS 26 (references)

1. **The navigation layer floats; content runs underneath.** Liquid Glass is for controls and navigation (tab bar,
   sidebar, toolbars), never for content. Tab bars float, shrink on scroll and come back on scroll up; iPad sidebars
   float as an inset panel over the canvas ([Apple newsroom, June 2025][nr]; [WWDC25 323][w323]).
2. **Scroll edge effect instead of hard cuts.** Content fades or blurs softly under the status bar and behind bars;
   nothing is cut off sharply and no text sits half-hidden behind a bar at rest ([WWDC25 323][w323]).
3. **Navigation that obeys the hand:** edge-swipe back on every pushed page, instant tab switch (no animation), sheets
   for tasks, pushes for drilling in.
4. **iPad is a window, not a device:** iPadOS 26 windows resize freely and carry window controls in the top-left;
   layout follows the window width, a hardware keyboard gets shortcuts (hold ⌘ shows them; the menu bar lists them),
   and the pointer gets hover feedback.
5. **Restraint:** haptics confirm an outcome, not a tap; motion explains a change in place; everything honours
   Dynamic Type up to AX5, Reduce Motion, Reduce Transparency, Bold Text, Increase Contrast.
6. **Compose Multiplatform cannot render Liquid Glass.** It draws with Skia; the material comes only from native
   `TabView` / `NavigationStack` / toolbars. JetBrains' own guidance is a SwiftUI shell around Compose screens
   ([KMP docs: Liquid Glass][kmplg]). UIKit views embedded in Compose sit behind Compose, so we cannot put real glass
   over Compose content from inside Compose ([kotlinlang Slack][slack]).

## 2. The current app against that bar (what I saw)

| # | Gap | Evidence |
|---|---|---|
| G1 | **Tab bar is a Compose imitation of the iOS 26 floating bar**: opaque `surface` capsule + 24 dp shadow, no glass, no minimise on scroll, no large-content HUD at AX sizes. It reads "almost iOS", the uncanny zone. | `Navigation.kt` TabBar; `today-iphone-light.png` |
| G2 | **Text is cut off behind the bar at rest**: "Past / Liever niet" sits half under the capsule on the Today fold; on Presteren a card edge pokes out under it. Top edge: content stops hard at the status bar (`safeDrawing` padding on the whole content box), no edge effect. | `today-iphone-light.png`, `presteren-iphone-light.png` |
| G3 | **No edge-swipe back.** Navigation is hand-rolled (no `BackHandler`, no gesture); "‹ Vandaag" is a text link. On iOS this is the single most "not native" thing a user feels. | grep `mobile/ui`; `presteren-iphone-light.png` |
| G4 | **iPad sidebar looks like a web admin panel**: full-height opaque `surface` slab, 1 px hair, 260 pt for five items (≈ 26 % of the user's window), big empty white area under Dagboek, selected = grey pill. Not collapsible, no window-control clearance. | user iPad shot; `today-ipad-long-dark.png` |
| G5 | **No haptics anywhere.** No pull-to-refresh: refreshing needs "Nu ophalen" (pending state only) or a relaunch. | grep `Haptic`, `PullToRefresh`: none |
| G6 | **No transitions**: page push/pop and tab switch are hard cuts; only the strip uses `animateContentSize`. Loading uses a **shimmer** skeleton (`Panels.kt`), the generic look. | code |
| G7 | **No keyboard shortcuts, no pointer hover** on iPad. | code |
| G8 | **A11y partial**: Dynamic Type per iOS style is done well (`UIFontMetrics` per style, `fontScale = 1`), Reduce Motion + Darker Colors observed. Missing: **Reduce Transparency, Bold Text** observers; no AX3/AX5 shots in v3; VoiceOver order across the iPad 3 columns is not defined. | `Accessibility.ios.kt`; `app-shots/` |
| G9 | **Web 390 copies the iOS capsule bar** inside Safari, whose iOS 26 URL bar is itself a floating capsule at the bottom: two stacked capsules. No `theme-color`, no `apple-touch-icon`/manifest (Home Screen use), no View Transitions. Shots carry the Next dev "N" badge over Instellingen/Vandaag. | `web-shots/today-morning-390-light.png`, `-1440-dark.png` |
| G10 | **iPad wide canvas**: three columns of very unequal height (Herstel with 2 spots ≈ 2× Presteren/Slaap), leaving two empty column bottoms; verdict + because run to the full 1240 cap. (Layout itself is the interaction/visual remit; flagged for the debate.) | user iPad shot |

## 3. Proposals, ranked by beauty-impact per effort

Impact/effort on a 1–3 scale. P1 is the big bet; P2–P6 hold in both outcomes of P1.

### P1. Native SwiftUI navigation shell, Compose screens (impact 3, effort 3) — recommended

- `iosApp` becomes a **navigation shell**: `TabView` with `.tabViewStyle(.sidebarAdaptable)` (iPhone: floating glass
  tab bar with `.tabBarMinimizeBehavior(.onScrollDown)`; iPad: the system's floating glass sidebar, collapsible,
  window-control aware) and one `NavigationStack` per tab. Every screen stays a Compose `ComposeUIViewController`
  (JetBrains' pattern: [kmplg], sample `kotlinconf-app` branch `lg-nav`). Deployment target is already **iOS 26.0**
  (`project.yml`), so there is **no pre-26 fallback path** to maintain, the main cost in JetBrains' write-up.
- Gains for free: real Liquid Glass, minimise on scroll, scroll edge effect under bars, **edge-swipe back**, inline
  nav titles with the native back button ("‹ Vandaag"), large-content viewer on the tab bar at AX sizes, the iPadOS
  menu bar and ⌘ shortcuts via SwiftUI `.commands` / `.keyboardShortcut`, Stage Manager/window resizing behaviour.
- Rules: tab roots hide the nav bar (Today keeps v3's top line, no large title); pushed pages (domain pages, spot,
  Alle cijfers, day/workout detail) get an **inline** title; Instellingen = toolbar button on roots, opens a **sheet**
  (`.large`), not a push. Tab icons: the **cairn as a custom SF Symbol template** (outline / `.fill` variant, so v3 §6
  filled-when-selected holds), the other four as SF Symbols matched in weight (`chart.xyaxis.line`, `figure.run`,
  `point.3.connected.trianglepath.dotted`, `book.closed`); exact symbols to settle with the visual designer.
- Costs: route state mirrored Swift ↔ Kotlin (Compose sends `onNavigate(route)`, Swift pushes); a
  `LocalUseNativeNavigation` flag so Compose screens drop their own back links; the jvm snapshot tests lose chrome
  (simulator shots cover it). **Needs an ADR 0012 amendment** (§1 "thin Xcode shell" → "SwiftUI navigation shell") —
  architect's call.
- If P1 is rejected, **P1b (impact 2, effort 2)**: keep the Compose shell but stop imitating — a flat, full-width
  bottom bar with a top hairline and no shadow (honest, not fake glass); iPad sidebar as in P3; a hand-rolled
  edge-swipe back (left 20 pt edge, follows the finger, 30 % parallax of the page below, reduce-motion = cut).

### P2. Edge-to-edge content with soft scroll edges (impact 3, effort 1)

- Content draws under the status bar and to the bottom; padding moves from the container into the scroll content
  (`contentPadding` = safe insets + 8 top / tab-bar clearance + 16 bottom), so the **last item always scrolls clear
  of the bar** and nothing sits half-hidden at rest (fixes the Past/Liever niet cut on the 393 fold: re-check the v3
  fold rule with the new bottom clearance).
- Top: a 24 pt `bg → transparent` gradient under the status bar (Compose, cheap, no blur). Bottom with P1b: same
  gradient above the bar. With P1 the system bar does its own edge effect; Compose still owns the top gradient.

### P3. iPad: a sidebar that floats and a canvas that breathes (impact 3, effort 1 with P1, 2 with P1b)

- P1 gives the system sidebar. P1b: an **inset panel** (8 pt from window edges, radius 22, `surface` on `bg`, no hair
  line, no shadow), width **220 pt**, collapsible (toolbar button + ⌘⌃S), brand row starts **≥ 52 pt** from the top
  so iPadOS window controls never overlap the cairn; selected item = `surface2` pill + **bold label + filled icon**
  (not grey alone); the sync line moves to the Today top line where it already lives ("bijgewerkt 10:27"), so the
  sidebar bottom holds only Instellingen.
- Test matrix for resizable windows (snapshot + simulator): **375, 507, 694, 700, 834, 1024, 1180, 1366 pt**. The
  700/900 breakpoints are window-based already (`App.kt` `maxWidth`), keep it so; never branch on device type.
- For the debate (G10): columns with unequal content need either a shared baseline for the three words + minis and
  free-flowing extras below, or the healing detail moving out of the Herstel column on wide. I lean to the first.

### P4. Haptics with a strict map (impact 2, effort 1)

Compose's `LocalHapticFeedback` maps to iOS feedback generators since CMP 1.8 ([CMP 1.8.0 notes][cmp18]); if a type we
need is missing, a 20-line `expect/actual` over `UISelectionFeedbackGenerator` / `UINotificationFeedbackGenerator`.

| Moment | Haptic |
|---|---|
| Energy word / Beter·Zelfde·Slechter·Weg chosen | selection tick |
| "Opslaan" accepted (strip → Meegenomen) | notification success |
| Save or sync failed | notification error |
| Pull-to-refresh passes its threshold | light impact |
| Chart scrubbing (if any), per day crossed | selection tick |
| Tab switch, row tap, page push, scroll | **none** (Apple apps don't; it gets noisy fast) |

### P5. Pull-to-refresh on Today, Verloop, Trainingen (impact 2, effort 1)

- Pull = `POST /api/sync` then re-read (exactly what "Nu ophalen" does). Behaviour change → interaction designer to
  confirm. Compose scroll is not a `UIScrollView`, so SwiftUI `.refreshable` does not apply: Compose state
  (`PullToRefreshState`) with **our own indicator**: a 20 pt ink 8-spoke activity indicator (the iOS idiom) under the
  top line; Reduce Motion = static "Ophalen…". **Not** the Material spinner, and **not the cairn** (v3 §6: the mark
  never animates). iOS rubber-band overscroll is CMP's default on iOS; keep it.

### P6. Motion that explains, loading that doesn't flash (impact 2, effort 1)

- Tab switch: instant. Push/pop: native (P1) or P1b's slide. Strip expand: v3's 200 ms. Values that change after a
  refresh: 150 ms crossfade of the word/number only; layout never jumps (v3 principle 4).
- Loading: **drop the shimmer**; static skeleton blocks in `band` at the exact final positions, shown only if loading
  takes > 250 ms, content fades in over 150 ms. Reduce Motion: no fades, cut.

### P7. iPad keyboard and pointer (impact 1, effort 1 with P1)

- Shortcuts (menu bar + ⌘-hold HUD): ⌘1–⌘5 tabs, ⌘R ophalen, ⌘, Instellingen, ⌘[ terug, Esc closes the strip/sheet.
  In Compose too: `onPreviewKeyEvent` for Esc and arrow keys in the energy/answer chips.
- Pointer: hover highlight (`surface2`, 120 ms) on answer rows, sidebar items, doors; verify Compose's iOS pointer
  hover events on a device first; if they don't arrive, skip rather than fake a UIKit lift effect.

### P8. Accessibility completion (impact 2, effort 1; required, not optional)

- Observe **Reduce Transparency** (any translucent chrome → opaque) and **Bold Text** (`UIAccessibilityIsBoldTextEnabled`:
  Archivo 400→600, 650→750) next to the existing observers.
- **VoiceOver order** on iPad: verdict (the one spoken sentence) → each answer column as a traversal group
  (`isTraversalGroup`, column order Presteren · Herstel · Slaap) → strip → Bij jou gezien → door. Settings button last
  on roots (with P1 it is a toolbar item, reached by the system's own order).
- Shots added to the build checklist: Today + Presteren at **AX3 and AX5** (iPhone), dark + Increase Contrast, Reduce
  Motion clip of the strip. Any chrome over content must keep text ≥ 4.5:1 on any content behind it: the system glass
  adapts itself; anything we draw must be opaque for that reason.

### P9. Web parity without copying iOS (impact 2, effort 1)

- **Phone web (390): a flat full-width bottom bar** (top hairline, `env(safe-area-inset-bottom)`, no shadow, no
  capsule): it sits under Safari's own floating URL bar instead of stacking a second capsule on it.
- Desktop (1440): the sidebar matches P3's language (inset or flat, same widths and selected state as the app);
  hover/focus-visible exist already (32 `:hover`, 11 `:focus-visible`), keep the ring 2 px ink with 2 px offset.
- `<meta name="theme-color">` per scheme (`bg` light/dark), `apple-touch-icon` + manifest with the cairn icon
  (`display: standalone`, so safe areas matter), View Transitions for same-document route changes under
  `prefers-reduced-motion: no-preference` only.
- Screenshot hygiene: run shots with Next `devIndicators: false` (the "N" badge covers Instellingen/Vandaag in v3 shots).

## 4. What NOT to do

1. **No fake Liquid Glass in Compose** (Haze-style backdrop blur, specular rims, refraction shaders). On Skia it looks
   close-but-wrong next to the real system glass of the status bar, costs GPU on every scroll frame, and its contrast
   cannot be verified for arbitrary content behind it. Real glass (P1) or honestly opaque (P1b), nothing in between.
2. **No glass or translucency on content** (answer panel, cards, verdict). Apple reserves the material for the
   navigation layer; on content it is decoration and fails the grayscale card.
3. **No visible Material in an iOS app**: no ripple (`gcClickable` already drops it; keep it so), no M3 pull spinner, no M3 bottom-sheet drag
   handle, no M3 switch. Either the real UIKit control (in a sheet/toolbar from the shell) or our own clearly
   GarminCoach-styled control. A Compose look-alike of `UISwitch`/`UISegmentedControl` with the wrong spring is worse
   than either.
4. **No hand-rolled collapsing large title.** v3 retired large titles on Today; elsewhere use the native inline title
   (P1) or none.
5. **No animated, tinted or "breathing" cairn** (loading, refresh, success). v3 §6 holds.
6. **No haptic on every tap**, no parallax, no spring-bouncy cards, no motion on tab switch.
7. **No centred content on iPad/ultrawide** with symmetric gutters; v3's left-aligned 1240 cap stays. No device
   checks (`isPad`): the window width decides.
8. **No iOS chrome on the web**: no capsule bar, no SF Pro, no `backdrop-filter` glass, no fake status bar. The web
   shares tokens, words and layout, not Apple's controls.

## 5. Open questions for the debate

- Interaction: does pull-to-refresh replace or join "Nu ophalen"? Does Instellingen become a sheet on iPhone?
- Visual: SF Symbols for four tab icons next to a custom cairn symbol, or all five custom (then exported as SF Symbol
  templates so weights and the selected fill still work natively)? I prefer SF Symbols + custom cairn.
- Architect: ADR 0012 §1 amendment for the SwiftUI navigation shell (P1), or P1b.

[nr]: https://www.apple.com/newsroom/2025/06/apple-introduces-a-delightful-and-elegant-new-software-design/
[w323]: https://developer.apple.com/videos/play/wwdc2025/323/
[kmplg]: https://kotlinlang.org/docs/multiplatform/ios-liquid-glass.html
[slack]: https://slack-chats.kotlinlang.org/t/28963444/ios-native-tab-bar-with-liquid-glass-effect-on-a-compose-mul?t=v2
[cmp18]: https://newreleases.io/project/github/JetBrains/compose-multiplatform/release/v1.8.0
