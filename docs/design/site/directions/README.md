# opencoach.nl: three directions (mock, round 1)

Three static mock pages for the public site, to pick one from. Open them in a browser (`file://` is fine) and switch
the system between light and dark. Each is one self-contained HTML file with inline CSS, no JS, and Archivo from Google
Fonts (the final `site/` self-hosts the font). Screenshots at 390 and 1440 px in both schemes are in `shots/`.

All three are the existing brand, made quieter. They use Archivo (the app's face and the wordmark's), the V5-3 "Floodlight & Cobalt"
values from `docs/design/v5/v5-3-tokens.json`, and the brand mark from `docs/design/brand/`. Volt appears only on the one
Primary ("TestFlight-bèta"), on the mark in dark, and as the link colour in dark. In light the Primary is "Ink & volt"
(V5-3 §2.5): an ink pill with a volt label, and links are olive `#3D5C00`. Volt never sits on a light ground. All three
have the same sections and the same copy rules: "Werkt met Garmin Connect" is the only Garmin wording, there is no
sign-up and no hosting, and there are no medical claims, no testimonials and no numbers about users.

| | A "Stadionlicht" | B "Papier" | C "Dag en nacht" |
|---|---|---|---|
| **Idea** | The page is the night, and the phone screens and the one volt button are the lights. Centred and monumental: each section is one sentence and one phone rising out of a thin floor line. | Printed matter: white paper, ink type, left-aligned on a grid. The only colour is the app's own "Goed om te gaan" day colour, as the panel the hero phone sits in. | The app's own voice (the Today verdict: a bold sentence, then a regular one). One Today screen with four direct labels does the work of four feature cards. One black band holds the self-host part. |
| **Type** | Archivo condensed (width 62 %, weight 800), up to 96 px, tight leading | Archivo expanded (width 112 %, weight 520), up to 88 px, tight tracking | Archivo as in the app: sentence 1 at weight 760 / width 86 %, sentence 2 at 440 / width 100 % |
| **Colour** | Slate night `#0B0E14`, ink `#F2F5FA`, volt Primary | White `#FFFFFF`, ink `#0B0E14`, pale volt Goed panel `#E4FAAD` with olive day word `#355202` | Slate paper `#F2F5F8`, black band `#0B0E14` with a large volt mark |
| **Product images** | 4 phones, one per section, top part only (Today, Coach, Eten, Week) | Today in the hero panel, then Coach, Eten and Week as a row of three (a swipe strip at 390) | Today with four labels, then Coach and Week as an offset pair |
| **Dark** (the default for A) | Dark is the design: volt pill with ink label, volt mark and links | Ink paper `#0B0E14`, the Goed panel turns deep olive `#1D2E08` with a volt day word (V5-3 dark Goed hero) | The page becomes slate night `#131822`. The band stays the darkest surface (`#0B0E14`), so it still reads as the floodlit band |
| **Light** | Cool paper `#F2F5F8`, Ink & volt Primary, ink mark | The design: white paper, Ink & volt Primary, ink mark | Slate paper with the black band, Ink & volt Primary |

## Notes for the build

- **Placeholders.** The phone screens are existing V5-2 parity shots from synthetic stub data
  (`docs/design/v5/shots/v52-parity/`), referenced by relative path. They predate V5-3: the light shots still show the
  old volt Primary on white, and the light `food-393-*` shots have a Next dev-overlay badge at the bottom, which the
  frame crops off. The build regenerates current shots from the stub. The phone shows the top 798 of 852 pt under a
  drawn status bar (9:41, Dynamic Island, battery).
- **Links still to fill in:** the TestFlight invite (`#testflight` for now), `/privacy/` (from `PRIVACY.md`), and
  `/en/`. The docs link points to `deploy/README.md` on GitHub, support to GitHub issues, and the licence to `LICENSE`.
- **Accessibility in the mock:** skip link, one `h1`, then `h2`/`h3` in order. Every standalone link and button is at least 44 px
  tall. Visible focus uses `accent-text` (volt on the black band). Every phone image has alt text, and the status bar is
  `aria-hidden`. The only motion is a 0.97 press scale and colour fades, both off under `prefers-reduced-motion`.
- **Contrast** (WCAG 2.x; the pairs this page adds to the V5-3 checker set):

  | Pair | Ratio |
  |---|---|
  | `#F2F5FA` / `#B8C1D1` / `#929CAE` on `#0B0E14` | 17.68 / 10.66 / 6.98 |
  | the same on `#131822` (C dark page) | 16.27 / 9.81 / 6.42 |
  | `#0B0E14` / `#444C5C` / `#5A6374` on `#F2F5F8` | 17.65 / 7.88 / 5.53 |
  | the same on `#FFFFFF` | 19.32 / 8.63 / 6.05 |
  | links `#3D5C00` on `#F2F5F8` / `#FFFFFF` | 7.03 / 7.69 |
  | links and mark `#CBFF33` on `#0B0E14` / `#131822` | 16.46 / 15.14 |
  | Primary label `#CBFF33` on `#0B0E14`, and `#0B0E14` on `#CBFF33` | 16.46 |
  | light Primary hover `#CBFF33` on `#2A303C` | 11.28 |
  | B Goed panel, light: `#0B0E14` / `#355202` on `#E4FAAD` | 17.09 / 7.87 |
  | B Goed panel, dark: `#F2F5FA` / `#CBFF33` on `#1D2E08` | 13.28 / 12.37 |
  | code `#B8C1D1` on `#1C2230`; `#444C5C` on `#E6EBF1` | 8.77 / 7.20 |
  | secondary button edge `#6E7A90` on `#0B0E14` / `#131822`; `#74808F` on `#F2F5F8` / `#FFFFFF` (need 3) | 4.46 / 4.10; 3.67 / 4.02 |
