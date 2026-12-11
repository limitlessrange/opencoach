# OpenCoach brand mark

The owner picked Variation 4, "Sharp Wedge / Forward Cut Terminal", from a Gemini mockup (2026-12-08). These files
redraw it as plain geometry on a 100 grid. Nothing is traced from the raster.

| File | What |
|---|---|
| `opencoach-mark.svg` | Master mark, 100 x 100, volt fill |
| `opencoach-wordmark.svg` | Mark + "OpenCoach", live text in Archivo 720 / width 90% (not outlined), ink by default, volt + light ink under `prefers-color-scheme: dark` |
| `opencoach-icon-light.svg` | Light app icon rendition (for reference; no platform ships it yet) |
| `frontend/app/icon.svg` | The shipped dark app icon and favicon; `apple-icon.tsx` and iOS `AppIcon-1024.png` are rendered from the same drawing |

## Geometry

- Ring: centre (50, 50), outer radius 50, inner radius 26. The stroke is 24 = 24% of the diameter.
- Opening: two parallel 45-degree slits, each 8.5 wide (between the lines x+y=66 and 78.02, and x+y=120.48 and 132.5).
  They open the ring at the upper right.
- Terminal: the piece between the slits is squared out to the grid corner: a right-angle tip at (100, 0) pointing up and
  to the right, a barb at (57, 21), a short stem at x = 76. The tip never leaves the 100 x 100 square.
- App icon: 1024 square, full bleed, no rounded corners (iOS and the PWA launchers mask it). The mark is 624 wide at
  (200, 200), so the padding is 19.5% on every side.

## Colour

| Ground | Mark | Notes |
|---|---|---|
| Dark `#0B0E14` (V5-3 dark `bg`) | Volt `#CBFF33` | The app icon. Volt on that dark is about 17:1 |
| Light `#F2F5F8` (V5-3 light `bg`) | `#0B0E14` | Never volt on light (about 1.1:1, it disappears) |
| In the UI | `var(--accent-text)` | The theme's readable accent (V5-2: Volt, Flare, Pulse): volt in dark, dark olive `#3D5C00` in light Volt (V5-3), and the high-contrast values in IC. Not `--accent`: since V5-2 that is volt in light too. The text "OpenCoach" stays `--ink` |

One flat colour per rendition. No gradient, glow, shadow, outline stroke or texture.

## Clear space and size

- Clear space: at least 25% of the mark's width (a quarter-ring stroke) on every side. Inside the app icon the padding
  is 19.5%; that is the icon's grid and it already includes this.
- Minimum size: 16 px for the mark alone (favicon; at that size the slits are about 1 px and the mark reads as a C with
  a tip). 18 px beside text (the sidebar). Below 16 px use the text "OpenCoach".
- Wordmark: the mark is 1.4 x the cap height of the text, with a gap of 0.28 x the mark between them. Text in Archivo
  weight 720, width 90% (the sidebar `.ui-brand`).

## Don'ts

- Do not let the arrow stick out of the ring's square or give it a stem that leaves the circle. A circle with an arrow
  leaving it at the upper right reads as the male symbol (♂). That was the first round's rejection.
- Do not curve the terminal along the ring or add a second arrowhead. That turns it into a refresh or reload icon. The
  tip points away from the ring's path, never along it.
- Do not put the mark in a box or square with an arrow coming out of it. That reads as share or "open in new window".
- Do not close the slits, add an inner ring or change the stroke. A thin inner ring went blurry at small sizes in round 1.
- Do not put volt on a light ground. Do not use a gradient, glow, shadow, outline or texture, and do not rotate or
  mirror the mark.
- The mark is decorative next to the name: `aria-hidden`, with the text "OpenCoach" beside it as the name.
