# site/: opencoach.nl

The public website. Plain static HTML and one CSS file: no framework, no build step, no JavaScript, and no external
requests (no web fonts from a CDN, no analytics). Design: direction C "Dag en nacht"
(`docs/design/site/directions/c.html` and its README); build screenshots in `docs/design/site/build-shots/`.

## Structure

| Path | What |
|---|---|
| `index.html` | Home, Dutch (`/`) |
| `en/index.html` | Home, English (`/en/`) |
| `privacy/index.html` | Privacy, Dutch (`/privacy/`) |
| `en/privacy/index.html` | Privacy, English (`/en/privacy/`) |
| `404.html` | One short bilingual page with links to both home pages; served for any missing path, so all its URLs are root-relative |
| `assets/site.css` | ALL styling. The server sends CSP `style-src 'self'`: never an inline style block or a `style` attribute |
| `assets/fonts/archivo.woff2` | Variable Archivo (wght 100–900, wdth 62–125), copy of `docs/design/onboarding/archivo-modular.woff2`; licence `assets/fonts/OFL.txt` |
| `assets/icon.svg` | Favicon, copy of `frontend/app/icon.svg` |
| `assets/shots/` | Product images: `<screen>-<lang>-<light\|dark>.webp`, screens `today`, `coach`, `week`, 786 × 1544 px (393 × 772 pt at 2×) |
| `assets/share-{nl,en}.png` | Link preview (Open Graph), 1200 × 630, made from `docs/design/site/share.html` |
| `assets/apple-touch-icon.png` | The app icon at 180 px, from `mobile/iosApp/.../AppIcon.appiconset` |
| `check.sh` | The gate CI runs: static rules (with a self-test) + image smoke test |
| `Dockerfile`, `nginx.conf`, `compose.yml` | The image and how the home server runs it ("Deploy") |
| `robots.txt` | Allow all |

All links and asset URLs are root-relative (`/assets/site.css`, `/en/`): the site is served from the domain root.
The font is the one exception: `site.css` loads it as `fonts/archivo.woff2`, relative to the stylesheet, which is the
same URL as the `<link rel="preload">` in each head.

## Texts

- Every page exists in Dutch and English. Change both in the same commit. The English is natural English with the same
  meaning and length, not a word-for-word copy.
- Each head has a title, a description, a canonical URL, `hreflang` alternates, theme colours and Open Graph tags.
  Keep them in step with the page text.
- Wording rules: "Werkt met Garmin Connect" / "Works with Garmin Connect" is the only Garmin wording on the home pages;
  no sign-up, hosting, prices, testimonials, user numbers or medical claims. The footer keeps "OpenCoach geeft
  inzicht en suggesties, geen medisch advies." / "OpenCoach gives insight and suggestions, not medical advice."
- Tone (owner, 2026-12-15: it must not read like an AI site): whole sentences that say what the app does. No slogans, no
  pairs of clipped sentences ("Jouw server. Jouw data."), no "Geen X, geen Y", no "Jij kiest." as a closer, no full stop
  after a heading; "je" unless "jij" carries stress. Check Dutch text with LanguageTool, locally:
  `docker run -d --rm --name oc-lt --memory 1500m -e Java_Xmx=1g -p 127.0.0.1:18010:8010 erikvl87/languagetool`, then post
  the text to `/v2/check` with `language=nl-NL`; it flags spelling and grammar, not tone. Stop it afterwards.
- Never claim more than `PRIVACY.md`: the app talks only to the chosen server, but that server may pass coach questions
  and food photos to an online model. So no "we never see your data" and no "everything stays on your server".
- **`PRIVACY.md` is the source of the privacy pages: change `PRIVACY.md` and both privacy pages in the same commit.**
  Each page holds that language's half verbatim. The title is "Privacy", the "Nederlands"/"English" headings are left
  out (each page has one language), the `###` headings become `h2`, and the English page states the file's "Laatst bijgewerkt" date as
  "Last updated".
- The public TestFlight link stands twice on each home page: the hero button and the note under "Your server". If it
  changes or closes in App Store Connect, change all four (`grep -rn testflight.apple.com site`).

## Product images

The shots come from the synthetic stub fixtures only (ADR 0006), never from a live server or personal data:

1. `cd mobile && ./gradlew :mobile-ui:snapshots --tests '*SiteShots*'` (a heavy job: see CLAUDE.md "Machine resources").
   PNGs land in `mobile/ui/build/snapshots/site/<screen>-<lang>/{light,dark}.png`.
2. Convert each to WebP at the same size, for example
   `cwebp -q 82 -m 6 <png> -o site/assets/shots/<screen>-<lang>-<light|dark>.webp`.
3. The Today labels on the home pages point at places on the Today shot. If its layout changes, re-measure the four
   `--y` values in `site.css` (`.labels .y-answer` … `.y-coach`, separate values under `:lang(en)`): each is the
   y of the target in the shot (pt) plus the 59 pt status bar, divided by 852.
4. Look at the last 10 px and at the tab bar's edges: no sliced text or card. The height in the test is chosen for that.

The phone is a real iPhone's 393 × 852 pt: the frame, the status bar (59 pt: 9:41, Dynamic Island, battery) and the home
indicator (21 pt) are drawn in CSS around the 772 pt shot. Every `<picture>` has a `prefers-color-scheme: dark` source,
so dark mode shows the dark shot; only the hero is not lazy. Below 640 px the Week phone is hidden, so the chat is
readable.

**Share image.** `node tools/screenshot.mjs "file://$PWD/docs/design/site/share.html?en" --widths 1200 --schemes dark
--out <dir> --name share-en`, then `sips -c 630 1200 <png> --out site/assets/share-en.png`; without `?en` for `share-nl`.

## Checking a change

`bash site/check.sh` is what CI runs (`.github/workflows/site.yml`); it cleans up after itself. For screenshots, with
the real nginx and CSP (one small container; stop it afterwards):

```bash
docker build -t opencoach-site:local site && docker run -d --rm --name oc-site -p 18090:8080 opencoach-site:local
node tools/screenshot.mjs http://localhost:18090/ --widths 360,390,1440 --schemes light,dark --out <dir>   # also /en/, /privacy/, /en/privacy/, /nope
docker stop oc-site && docker image rm opencoach-site:local
```

Exit code 1 means horizontal overflow. Lazy images below the fold only load in a shot when an `--eval` sets
`loading = 'eager'` on them first and awaits `decode()`. Over `file://` the root-relative asset URLs do not resolve.

## Deploy (owner's home server; ADR 0044 §8, amendment 2026-12-15)

- **Image.** `site/Dockerfile`: nginx's own image, run without root, on port 8080 with `site/nginx.conf` (CSP that allows only
  our own CSS, font and images; nosniff, referrer and permissions policy; gzip; a week of caching on `/assets/`, except
  the stylesheet, which is revalidated; no visitor log, only an error log for real faults; `/404.html` for missing paths; relative redirects so `/en` →
  `/en/` stays on the public host; `no-transform`, so a CDN leaves the pages alone). CI publishes
  `ghcr.io/<repo owner>/opencoach-site:latest` and `:<sha>` on every push to main that touches `site/`, and weekly for
  updates of Alpine's packages (nginx itself comes with Dependabot's new digest; a vulnerable one is not published). The private repo publishes under its own owner, and the owner's server runs that image;
  `ghcr.io/limitlessrange` follows when the public repo is synced.
- **First publish, once.** A new ghcr.io package can start private: set `opencoach-site` to public, like the others.
- **Wait for the demo.** "Probeer de demo" opens `demo.opencoach.nl`, so that server goes live first.
- **Server, once.** `site/compose.yml` in its own folder on the home server, `OPENCOACH_IMAGE_PREFIX` set to the private
  repo's registry owner, then `docker compose up -d` (port 30240, read-only filesystem, no capabilities). The owner's
  server keeps its own copy with the image pinned by digest; its nightly updater follows `:latest`. `SITE_TAG=<sha>`
  rolls back.
- **Public access, once.** A Cloudflare tunnel, like the demo: `opencoach.nl` and `www.opencoach.nl` → port 30240. The
  home router has no open ports. TLS and the redirect to https are Cloudflare's ("Always Use HTTPS").
- **DNS, once (Cloudflare; mijn.host is only the registrar and the mail host).** Proxied records for `@` and `www` that
  point at the tunnel, instead of the web host's A and AAAA records. Never an A record to the home address: it is kept
  out of public DNS on purpose. Leave MX, SPF and DMARC alone.
- **Cloudflare settings.** Web Analytics off for this host. Scripts that Cloudflare adds are blocked by the CSP and by
  `no-transform`, but the site promises no analytics, so it should not try either.
- **Visitors' IP addresses.** The image keeps no visitor log, but Cloudflare sees every visitor's address;
  `PRIVACY.md` says so ("De website en de demo"). A proxy with its own log in between would make that text wrong.
- **Check after going live.** `curl -sI https://opencoach.nl/ | grep -i content-security` shows the policy;
  `curl -s https://opencoach.nl/privacy/ | grep -c cdn-cgi` prints 0 and the e-mail address is readable; `/en/`, `/privacy/` and `/en/privacy/` answer 200; App Store Connect's support URL is `https://opencoach.nl/`, the
  privacy URL `https://opencoach.nl/privacy/` (English: `/en/privacy/`).

## Contrast

All colours are the V5-3 tokens; the pairs and ratios are in `docs/design/site/directions/README.md`. The site build
adds no new colour, only new roles for listed pairs (WCAG 2.x):

| Pair | Ratio |
|---|---|
| status bar ink on the shot ground: `#0B0E14` on `#F2F5F8` / `#F2F5FA` on `#0B0E14` | 17.65 / 17.68 |
| skip link: `#F2F5F8` on `#0B0E14` (light) / `#131822` on `#F2F5FA` (dark) | 17.65 / 16.27 |
| label leader lines (UI, need 3): `#5A6374` on `#F2F5F8` / `#929CAE` on `#131822` | 5.53 / 6.42 |
| the model note in the black band: `#B8C1D1` on `#0B0E14` | 10.66 |
| privacy links: `#3D5C00` on `#F2F5F8` / `#CBFF33` on `#131822` | 7.03 / 15.14 |
