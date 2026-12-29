# Login: big mark and entry animation (owner 2026-12-10)

Owner 2026-12-10, on the plain login: it was dull and could use a proper logo and some animation. The owner approved
this mock-up. It applies to web and app together. Numbers are pt/dp in the app and
CSS px on the web.

## Layout (the auth brand block, replacing the small mark-plus-name row)

- **Mark:** 76 x 76, `accentText` (web `--accent-text`), the master paths of `opencoach-mark.svg`. Decorative.
- **Name:** "OpenCoach", 14 below the mark, Archivo 720, width 90%, 30/36, letter-spacing -0.01em, `ink`. It is the
  element screen readers read: one element "OpenCoach".
- **Title:** "Inloggen" follows 28 below the name, with the current title, intro, fields and Primary unchanged.
- **Ghost mark:** the whole mark at 330 x 330, anchored to the top right of the SCREEN (not the 480 column), offset
  right -120 and top -70, so it is cut off by the edges.
  - Colour: `surface2` in light, `surface` in dark; IC follows the same tokens.
  - It sits behind everything, is hidden from screen readers, does not take taps, and never scrolls in front of text.
- **Text size:** the mark, the name and the ghost do not scale with Dynamic Type or the app's "Grote letters": it is a
  logo lockup. The rest scales as it does today.
- **Screens:** the login form and the "Verbinden met …" checking screen share the block.
  - On the checking screen the old cairn loading mark (`GcLoadingMark`) goes away. The standard `Spinner` in `ink2`
    sits beside the "Verbinden met …" line in its place.
  - Web: `LoginForm` and `PasswordForm` share it.
  - App: the first-login password screen (`FirstLoginScreen`, also inside the iOS native `MustChangeView` with its
    "Uitloggen | title | Opslaan" bar) shows the block and the ghost above the intro sentence. Owner 2026-12-10: "Fix
    the leftovers". Below the native bar the block keeps its sizes. The ghost hangs from the content's top-right corner,
    cut off by the bar's lower edge.
  - The web sidebar keeps its 18 px row.

## Entry animation (once)

Times are from the moment the block first appears.

| Part | Start | Length | Motion | Easing |
|---|---|---|---|---|
| Ring | 0 ms | 700 ms | Sweeps on clockwise, starting just past the slit (−50°, upper right) and going all the way round (a mask over the ring path) | cubic-bezier(.55, 0, .25, 1) |
| Arrow tip | 560 ms | 420 ms | From opacity 0, scale 0.5 and moved −40% x / +40% y of its own box (toward the ring's centre) to its place, with a small overshoot | cubic-bezier(.2, 1.6, .4, 1) |
| Ghost | 650 ms | 900 ms | From opacity 0 and offset (+40, −20) to its place | cubic-bezier(.2, .8, .2, 1) |
| Name | 620 ms | 420 ms | Rises 10 and fades in | ease-out |
| Title, intro, each label and field, the Primary | 720 ms, then each one 30–40 ms after the previous, last at about 990 ms | 420 ms each | Rises 10 and fades in | ease-out |

- **When it plays:**
  - Once per app launch, the first time an auth screen shows the block.
  - Web: once per browser tab session (a `sessionStorage` flag). /login followed by /password plays it on /login only.
    A new tab or a closed and reopened browser plays it again.
    - The decision is made before the first paint, so there is never a frame of the start state followed by a snap.
    - Without JavaScript, or when storage is blocked, the page shows the final state: the intro is an extra.
  - Going from checking to the login form does not replay the mark: it is already there. The form's stagger does play
    when the form first appears.
  - Errors, busy, retry and keyboard changes never replay it.
- **Reduce Motion** (app `Gc.motion` reduced / iOS setting; web `prefers-reduced-motion: reduce`): everything is in its
  final state at once, with no fade.
- **Never:**
  - rotate or spin the mark (it reads as a refresh icon; README);
  - loop anything;
  - add glow, gradient or shadow;
  - animate while the user types.
- **Snapshots and screenshots** show the final state.
- **Ending:** the intro ends when its last part ends, the ghost at 1550 ms. Before that, nothing is final.

## How the app shows it on a device (review round, 2026-12-10)

- **Two screens on iOS:** the iOS shell shows "checking" and "login" as two separate `ComposeScreen`s, one after the
  other (`GarminCoachApp.swift` `Root`; `ScreenViewController.kt` routes "checking" and "login"). `App()` does the
  same with an if/else.
  - A fast server answers the session check in 50 to 500 ms, so the login screen usually appears mid-intro.
  - The login block must CONTINUE from the time already elapsed since the intro started. It must not jump to the end
    or start again.
  - The intro's start time lives above both screens, and both read it.
- **Safe area:** the ghost hangs from the SCREEN's corner, not from the safe area. The root `ComposeScreen` pads for
  the safe area, so the ghost's offset adds the top and end insets back.
- **Web title:** the title stays at the phone lede size (1.75rem) at every width, so the name (30 px) is never smaller
  than the title, as in the app (title 28).

Mock-up: the 2026-12-10 lead session (inline HTML, light and dark, 320 x 640).
