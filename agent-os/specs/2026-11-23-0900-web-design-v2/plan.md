# Level 10: the web app adopts design v2 "Instrument"

## Context
Level 9 shipped the iPhone/iPad app in design v2 (`docs/design/v2/system.md`). The web app (`frontend/`) still uses
design v1 "Morning edition" (Newsreader serif, cream). The user wants one product: the web app gets the same look,
navigation and explainable charts. No backend or REST contract change (`/api/history`, ADR 0013, already exists).

## Scope
1. **Tokens and type:** v2 colour tokens (light, dark, increased contrast) and Archivo (next/font, self-hosted);
   remove Newsreader/Plex and the v1 palette. Metric hue + shape per metric (MetricMark).
2. **Navigation:** tabs Vandaag · Dagen · Trainingen · Wat werkt · Dagboek (Dagboek|Lichaam inside); Settings as a
   corner button. Phone (< 700 px): floating bottom tab bar; ≥ 700 px: sidebar. Existing routes stay working
   (`/`, `/day`, `/workouts`, `/insights`, `/journal`, `/body`, `/settings`, `/check-in`).
3. **Components per system.md §7:** CallPanel word scale, ReadoutPanel 2×2 with mini band charts, ReadinessReceipt
   (written sum, slot bar), BandRow, ExplainedChart with range control 7 d · 4 w · 3 m · 1 j (`/api/history`),
   WatZieJe, EffectCard + EffectStrip, HowToRead, JournalRow, MomentCard, FrequencyStrip, SeverityMark on the body
   map, TrendSquares. Screen order per §3.
4. **Copy:** NL first, EN kept in sync (`frontend/lib/i18n`); glossary `docs/design/glossary-nl.md`.
5. **States and accessibility** per §10 and §12 (reduced motion, prefers-contrast, 200% zoom, 44 px targets).
6. `docs/design/system.md` (v1) marked superseded by v2 for the web too; anti-patterns kept.

## Out of scope
Backend changes, new features beyond what the app already shows, the deferred items of retro 013.

## Verification
- `npm run lint && npm run typecheck && npm test && npm run build` green at the merge SHA.
- Stub stack screenshots (`tools/screenshot.mjs`) of every route at 360, 390, 1440, light + dark; designer review
  against v2 and the app shots in `docs/design/v2/final/shots/`.
- Real data: production frontend rebuilt and restarted on :3000 (LAN), routes return 200.
