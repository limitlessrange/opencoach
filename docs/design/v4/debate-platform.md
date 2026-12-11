# v4 debate: platform designer on visual, interaction, data-viz

- Read the three proposals + `mock-*/shots`. `walkthrough.md` did not exist when I finished (folders empty); evidence =
  v3 shots, the user's iPad shot, code (`mobile/ui/.../App.kt`, `Navigation.kt`). AGREE / OBJECT / COUNTER; position §6.

## 1. (a) Control placement and grouping on Today

**AGREE: check-in always open, tap = saved (interaction §3.1).** iOS commits single choices on tap (Settings pickers,
Health's State of Mind). Three taps instead of five is the biggest everyday gain in all four proposals. Haptic: a
**selection tick** per chip (my P4); the "Opslaan → success" haptic goes with the Opslaan button.

**OBJECT: the 5 s "Ongedaan maken".** It is redundant (the chips stay visible and selected: undo = tap another chip);
a control that vanishes after 5 s is a timing trap for VoiceOver/Switch Control (WCAG 2.2.1); and it is one more thing
changing under the finger (interaction's own rule 2). **COUNTER:** no timed undo; selected chip = ink fill + ✓, re-tap
another to change. **Collapse to Meegenomen on the next visit**, not after the last tap (a block shrinking under the
thumb sends the next tap into Bij jou gezien). Failure: chip reverts, inline "Niet opgeslagen · Opnieuw", error haptic.
Live region "Meegenomen …" (agree).

**AGREE: one freshness readout = the sync control** ("Bijgewerkt 07:12 ↻" + pull-to-refresh + ⌘R; Mail's "Updated just
now"). The sidebar's "Gesynchroniseerd om" goes (visual's 1180 mock still has both: follow interaction).

**Settings: AGREE** top-trailing on iPhone roots. **COUNTER on form:** under P1 it is a toolbar button (system glass)
opening a `.large` **sheet**, not today's `Overlay.SETTINGS` swap that loses the tab and shows a text "‹ Vandaag". iPad:
sidebar foot as a `Tab` with `.tabPlacement(.sidebarOnly)`, so it never becomes a sixth iPhone tab.

**COUNTER: sheet button order** (interaction rule 5 "phone: commit full width on top, cancel text below" is a web/Android
form idiom). iOS: **Annuleren top-leading, Opslaan top-trailing (bold) in the sheet's bar**: body sheet, Dagboek editor,
Settings key form. **AGREE** with the destructive rules (problem-role text, last, gap, Annuleren first): HIG pattern.

**AGREE: domain switcher**; form = native segmented `Picker` in the nav bar's principal slot under P1 (glass for free),
our own ink-on-`surface2` segmented under P1b (no `UISegmentedControl` look-alike). No swipe between domains (agree).
**AGREE: spots as their own rows** (no nested targets); also fixes the VoiceOver reading I flagged (G8).

## 2. (b) Colour: stone neutrals, ink-only interaction, iOS tint, glass

**AGREE: ink is the only interaction colour.** The iOS convention is "one tint", not "blue"; a monochrome tint is a
common premium choice and keeps colour = data. Required under P1: `AccentColor` asset = `ink` (light, dark, both IC) and
`.tint(ink)` on the `TabView`, else the selected tab and native controls draw **system blue**, which reads as "sleep".

**AGREE: stone sits well under Liquid Glass.** Glass is near-colourless and samples what scrolls beneath; chroma
≤ 0.012 shows as a faint warm neutral, never a cast. Dark `#0F0E0C` is glass's best case. Increase Contrast makes glass
more opaque with a border; Reduce Transparency makes it frosted-opaque; the system owns legibility, we only verify ink
≥ 4.5:1 on that fallback platter in the simulator (no published number). Seam to accept: keyboard, alerts and system
sheets stay cool system grey on the warm canvas; **never** tint system UI to stone.
**OBJECT (small): visual's 9 pt fold slack** was measured against a mock bar at 766 pt. **COUNTER:** measure the at-rest
bar top on the 393 × 852 simulator (P1 and P1b) before freezing `verdict` 34; else visual's own fallback 33.
**AGREE:** phone panel radius 20 (concentric with the floating bar), elevation only on floating chrome, no glass in content.

## 3. (c) iPad Today layout vs sidebar and resizable windows

Options: visual's **ledger** (no box, subgrid, spots stay in Herstel); interaction's **equal columns + spots in row 3
with the check-in**; data-viz's **day rail beside the spot, only with `usual` and ≥ 2 days**.
**COUNTER: combine: interaction's structure, drawn as visual's ledger, with data-viz's rail rule.** Platform reasons:
- **Resizable windows.** On iPadOS 26 content width changes constantly (sidebar shown/hidden, Stage Manager, portrait
  834 − sidebar ≈ 600). A Herstel column that grows with the spot count re-aligns with the data; equal columns with a
  fixed budget (word · line · mini · one extra) keep their height at every width = v3 principle 4.
- **Row 3 degrades cleanly**: < 900 pt it is one column (question under its spot), like the phone. A subgrid ledger
  with uneven columns has no good narrow form.
- **VoiceOver**: row 3 reads spot → its question → its chips as one traversal group, instead of the question two
  regions after the spot.
- Herstel keeps "2 plekken ◐ ○ ↓"; the lone "ma" circle goes (D4). **AGREE: drop the sidebar brand row** (visual §5.5).

## 4. (d) My SwiftUI shell, honestly

**Cost, from our code:**
1. **State lives in the composition.** `App.kt` builds `AppStores` with `remember(serverUrl)` on the composition scope;
   tab/overlay/verloopDay are `rememberSaveable` in one tree. A shell = one `ComposeUIViewController` per tab root and
   per pushed page, so `AppStores` must move to an app-level object outside composition. Worth doing anyway: today a
   tab switch already discards scroll and detail state. This is the bulk of the work.
2. **Routes over the Obj-C boundary**: sealed classes export badly; use one flat `Route(key, arg)` + `onNavigate` /
   `onBack`; Swift mirrors one path per tab. No SKIE or similar (ADR 0012 keeps third-party tooling out).
3. **Compose scroll is not a `UIScrollView`**: `tabBarMinimizeBehavior` and the bars' scroll edge effect will most likely
   **not** react to Compose scrolling (glass still renders over our pixels). I overstated "minimise for free": withdrawn
   unless the spike proves it.
4. **One Skia surface per pushed controller**: risk of a blank/late first frame during the push. Mitigate with `bg` as
   the controller background and pre-composition.
5. **Build/tests**: Kotlin keeps `allWarningsAsErrors` and the jvm snapshots (screens unchanged); Swift gets
   `SWIFT_TREAT_WARNINGS_AS_ERRORS = YES`. The shell has no Gradle test: simulator shots + a short XCUITest smoke (tab
   switch, push, swipe back, sheet). A second language in a one-person repo is a real cost. Plus the ADR 0012 §1 amendment.

**Payoff that survives:** real glass tab bar + collapsible sidebar aware of window controls, interactive swipe-back,
native nav bar (back label, segmented switcher), Settings as a real sheet, large-content viewer at AX sizes, iPadOS
menu bar + ⌘ shortcuts. No pre-26 path (deployment target 26.0).
**Gate: a 1-day spike, go/no-go**: (1) push/pop without a blank frame, (2) interactive swipe-back over a chart screen,
(3) Today's state survives tab switches, (4) `./gradlew build` + snapshots unchanged green, (5) VoiceOver order correct
across shell and Compose. Any fail → **P1b**.
**P1b revised (concede to visual's mock):** a floating capsule is not uncanny in itself; fake translucency is. P1b keeps
the opaque stone capsule with a 0.5 pt `hair` border and a softer shadow (not my flat bar). Phone web stays flat.

## 5. (e) Cairn-stacking refresh and the verdict reveal

**CONCEDE, with a constraint.** A refresh indicator shows the app's activity, not the body, so v3's "never encodes
state" holds, and it is the one brand moment where the user is already looking. **COUNTER on form: the stones follow
the finger.** During the pull, stone 1 appears at 33 % of the threshold, 2 at 66 %, 3 at the threshold with the light
haptic (direct manipulation, like the system's threshold tick). While syncing the cairn **stays still** with a small
`ink3` "Ophalen…". **No looping, pulsing or restacking cairn**: that is the loading mascot we banned. The ↻ button uses
the 8-spoke spinner (a 17 pt cairn is unreadable). Reduce Motion: no spring. Never on launch or in the tab icon.
**Verdict reveal: AGREE if** only on the first open of a new verdict day, ≤ 320 ms, in the accessibility tree from
frame 0, off under Reduce Motion and in screenshot runs. **OBJECT: stair fill** (80 ms per step). The stair is the
state glyph; filling it step by step reads as a battery/progress bar charging, the "signal bar" reading v3 fought. It
appears filled. **Press scale 0.97: AGREE** on capsules/chips only; rows use the `surface2` press.

## 6. Revised position

1. **Native SwiftUI shell behind a 1-day spike** with five go/no-go checks; no claim of minimise-on-scroll. Moving
   `AppStores` out of the composition comes first and pays off in either outcome.
2. **P1b if it fails:** visual's opaque stone capsule (hair border, soft shadow), 220 pt inset sidebar, hand-rolled
   swipe-back, no fake glass anywhere; phone web bar flat.
3. **Check-in: tap = saved + selection haptic, no timed undo**; re-tap changes; collapse to Meegenomen on the next
   visit; failure = revert + inline retry + error haptic.
4. **One freshness control** "Bijgewerkt 07:12 ↻" + pull-to-refresh + ⌘R; nothing in the sidebar foot. Settings =
   toolbar button → sheet (iPhone), sidebar-only tab (iPad).
5. **iOS sheet order** Annuleren top-leading / Opslaan top-trailing; destructive per interaction; domain switcher =
   native segmented in the nav bar (P1) or our own (P1b).
6. **Colour:** ink as the app tint (`AccentColor` in 4 variants); stone neutrals as proposed, fine under glass in
   light/dark/IC; measure the real tab bar top before freezing the 34 pt verdict.
7. **iPad Today:** equal columns + spots and their questions in row 3, drawn as the ledger, rail only with `usual` and
   ≥ 2 days; fixed heights at every window width, one column below 900.
8. **Motion:** cairn stones follow the pull, static while syncing, never looping; verdict reveal once a day ≤ 320 ms,
   accessible from frame 0; no stair fill; all off under Reduce Motion and in screenshot runs.
