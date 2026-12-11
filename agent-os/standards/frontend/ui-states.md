# UI States and Formatting

- Every data view handles: loading, empty, error, backend unreachable (502 from the proxy).
- `null` from the API renders as an em dash (`DASH` in `lib/format.ts`), never `0`.
- Formatting only through `lib/format.ts` helpers (`formatHoursMinutes`, `formatDuration`, `formatNumber`, ...),
  each unit-tested.
- Plain CSS, light + dark via `prefers-color-scheme`; no UI library. A component's class prefix is unique across
  `frontend/**/*.css`: global CSS stays loaded after client navigation (retro 017: `st-` restyled settings).

## Reads, writes and polls (web and app; ADR 0033 E58, E61-E64, retro 025)
- One request counter per resource: a response applies only if newer than the last applied one; a read sent before a
  write never applies after it. A write's 200 body is the new state (no follow-up read); a failed write changes nothing
  and sends one read.
- A failed background read keeps the last view (error page only when nothing was ever shown) and never closes an open
  flow.
- One poll per resource, owned by its store, running only while a screen that shows it is visible; start() while running
  is a no-op; failed reads back off (10 s, 30 s, stop).
- A live region announces a state change once; never a number that moves with each poll.
- Hidden is not unmounted: a CSS-hidden iframe or component still fetches; mount it only where it shows.
- Tests: deferred responses answering out of order, and a GET in flight during a PUT.

Design: follow `docs/design/direction.md` and avoid `agent-os/standards/frontend/design-anti-patterns.md`; check layouts with
`tools/screenshot.mjs` (360/1440, light/dark).
