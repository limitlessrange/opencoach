# Frontend API Layer

- Browser calls only same-origin `/api/*`; `app/api/[...path]/route.ts` proxies to `process.env.BACKEND_URL` at
  request time (not `rewrites()`: those are frozen at build time). The proxy passes back every response header a client
  reads (`content-type`, `set-cookie`, `retry-after`); an ADR that adds one names it, and `tests/proxy.test.ts` asserts
  it, because client tests stub `fetch` above the proxy (retro 019: Retry-After was dropped).
- `lib/api.ts` holds the fetch helpers and TypeScript types that mirror the ADR's REST contract exactly; change them
  together with the backend controller. Every field the ADR marks nullable is `| null` (never narrowed), every enum
  value is in its union, and a value the client does not know decodes to its own case (`unrecognised`), never to a
  server value such as `UNKNOWN`: their words differ (retro 057: a brief said "becomes UNKNOWN"; both clients split it). A key added to an existing response is optional, `key?: T | null` with "Absent on an older
  server = <default>" in its comment, and the code treats `undefined` like `null` (`== null`) with one test where the
  key is missing: web and backend deploy separately (retro 033: `garminGoalKg` required -> "NaN kg" on an old backend).
  The app's DTO gives it a default (`= null`). The contract fixtures have one payload per null or enum branch the ADR names (e.g.
  `typical: null`, `NOT_YET`, `zones: null`) and a test renders each. The brief's Acceptance lists these branches
  (retro 007: `typical` typed non-null, the fixture hid it, the detail page crashed).
- The UI renders what the backend derived (status, strength, headline metric, ranking) and never re-derives a backend
  rule; a sentence that needs a value the contract lacks is a contract question for the lead (retro 008:
  `lib/insights.ts` recomputed CLEAR and chose its own recovery metric).
- No data-fetching libraries (SWR/React Query) unless an ADR says so; plain `fetch` + state.
- Next.js 16 differs from older docs: check `frontend/AGENTS.md` / `node_modules/next/dist/docs/`.
