# Backlog

Moved to GitHub issues on 2026-12-20 (owner): the issues of this repo are the one list of open work. How to read, file,
close and drop them: `agent-os/standards/process/delegation.md` "Open work". `docs/next-levels.md` stays the record of what
was built and why.

- Every open row of this file became one issue, filed in the order of this list, with `BL-n` at the start of its title, its
  tier as a label (`P0` to `P6`) and its area as labels. Find an old one: `gh issue list --state all --search "BL-216 in:title"`.
- The last state of the list is in git: `git show 48e16010:docs/backlog.md`.
- The work order is the owner's project board "OpenCoach backlog" (since 2026-12-21; field `Priority`), P0 at the top.
- Do not add rows here: file an issue.

## Dropped (before the move)

| ID | Why |
|---|---|
| BL-215, part | One connection per read request: measured 2026-12-17 at 2 to 5 ms a request, too little for a change to the separation of users (ADR 0019). A repeated read costs about 0.3 ms. The time was in two sample reads, and those are fixed (`next-levels.md`) |
| — | "Install on both household iPhones" (NL33, NL65, NL82, NL100, NL220): replaced by TestFlight (BL-002) |
| — | `tools/fixture-server.mjs` and `tools/words.mjs` (NL648, NL649): both exist |
| — | Native app cannot receive pushes (NL543): now BL-012/BL-013 |
| — | B8 own products per 100 g (NL563): built in backlog batch 4 |
| — | Mobile full build heap (NL406) and backend CI compiler OOM (NL617): handled by the verification rules |
| — | `logs/*.orig` in another session's scratchpad (NL669): not in this repo |
