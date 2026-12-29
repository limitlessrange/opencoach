# UI States and Formatting

- Every data view handles: loading, empty, error, backend unreachable (502 from the proxy).
- A form error shows on a control visible in the current mode. A mode or preset that hides a row maps that row's
  error codes to a visible row or a form line; one test per such code asserts the message is visible (retro 038:
  COACH_UNREACHABLE/INVALID_URL went to the hidden Address row on web and app).
- `null` from the API renders as an em dash (`DASH` in `lib/format.ts`), never `0`.
- Formatting only through `lib/format.ts` helpers (`formatHoursMinutes`, `formatDuration`, `formatNumber`, ...),
  each unit-tested.
- Plain CSS, light + dark via `prefers-color-scheme`; no UI library. A component's class prefix is unique across `frontend/**/*.css`: global CSS stays loaded after client navigation (retro 017: `st-` restyled settings).

## Reads, writes and polls (web and app; ADR 0033 E58, E61-E64, retro 025)
- One request counter per resource: a response applies only if newer than the last applied one; a read sent before a
  write never applies after it. A write's 200 body is the new state (no follow-up read); a failed write changes nothing
  and sends one read. (One exception, ADR 0034 §20.14: a write whose body cannot say what became of something else on the page sends one
  quiet read when the last write has ended.)
- A failed background read keeps the last view (error page only when nothing was ever shown) and never closes an open
  flow.
- One poll per resource, owned by its store, running only while a screen that shows it is visible; start() while running
  is a no-op; failed reads back off (10 s, 30 s, stop).
- A live region announces a state change once; never a number that moves with each poll.
- Hidden is not unmounted: a CSS-hidden iframe or component still fetches; mount it only where it shows.
  iOS app: the shell's word, `.claude/agents/mobile-implementer.md` "Rules".
- What starts a visit (retro 078: five musts rested on a guess). App: choosing the tab = a visit; the pop of a pushed page = none, the page
  under it stays composed; back to the front = a re-read of what is older than 30 s (`AppForeground`), no visit. Web: opening the page = a visit;
  the tab visible again = a re-read. The table says per event what it reads, what may appear or go, and what a new local day does; "a read has
  landed" is an explicit step, never a count of reads.
- Tests: deferred responses answering out of order, and a GET in flight during a PUT.
- A component that saves (card, editor, sheet) has its table in the design doc or ADR BEFORE the first brief, or before the
  lead's own first edit; an issue that adds a rule to an existing component writes only the rows it touches (retros 068, 070), read by a fresh `reviewer` (sonnet) at its commit: per cell the rule line that gives it, every rule line that contradicts a cell
  (also the start of a visit with saves held), and per row whose line height it keeps at AX5 when its lines change
  (retro 060). The table: action ×
  state (idle, running, waiting, failed, superseded, stored and read again) → guard, fields, lines. A cell says what the
  person sees, per screen and per answer after which the server sends something else; "as served" or "as now" is not a
  cell (retro 054: "Weg" closes the spot, so its page drops the question and the web says nothing was reported).
  Actions: the first edit, the other button, a double tap, undoing a slip, the layout crossing a breakpoint, answers landing in another order, a timer, leaving and coming back, another panel, tab, page or device, the sheet
  opening or closing, the day pager, a new day, log-out or a session not yet known, a re-read that lands or fails. Above
  it five rules: who owns the unsent and stored answers and what ends them (day and account, never the card); which
  answer wins; every other place that writes the same fact (grep the PUT in both clients), and that it leaves the fact out unless the person moved it (retro 080); which line may say "saved" or
  "done"; what scrolls the page or moves the focus: only the person's own tap or its answer, and only when the page is on show with nothing open over it at the moment
  the answer lands (not when it is drawn), else dropped, never kept (what a tap opens: `docs/design/v5/system.md` "A tap that opens the disclosure") (retros 044, 050, 051, 086).
- The same table for a component that keeps a choice (week, open rows) or follows a list's end while reads land; for a
  list: who moves it (nobody, finger, glide, keyboard) × where it stands (end, further up, empty) × what lands (own
  message, short or tall reply, older page, a page that slides, two at once) (retro 073: seven states in three reviews). It also names every other reader
  of that store (grep its `reload`) and what can replace the component (error page, other section). An outside cell is
  tested by the event itself (the pull, the other page's failed read, an answer across the week's edge), nothing tapped
  first, and by coming back from it: once with the request still open, once on the failure; a call on the store does not count
  (retros 053, 056: 7 of 7 musts stood in the table). "Cannot happen here" cites the host that ships: for the app `iosApp/`
  and `ScreenViewController.kt`, never `App.kt` (the snapshot chrome; retro 056: the tab row was ruled on it, wrongly).
- A test that something fits (fold, one row, width) also asserts what gave way for it: what is still on screen on the
  fullest day. An order of giving way is ruled on measured heights (retro 051: the five words fitted, the advice was gone).

Design: follow `docs/design/v5/v5-3-floodlight-cobalt.md`, then `v5/system.md`, then `v4/system.md`; avoid
`agent-os/standards/frontend/design-anti-patterns.md`; usability principles and severity: the `ux-principles` skill. Check layouts
with `tools/screenshot.mjs` (360/1440, light/dark).
