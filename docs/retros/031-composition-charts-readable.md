# Retro 031: composition charts that explain themselves (ADR 0038), web and app, 2026-12-08

## Facts
- Deliverable: the owner, on the phone, asked why the charts had no line, found the dots unclear and asked for graphs
  that explain themselves better. The lead showed an HTML mock (line, change, start level, dates, legend); the owner
  approved it. ADR 0038 fitted it to v5 (adopted on main overnight by
  another session): one `weight` hue, no gradient, a time-weighted running average instead of a 7-day mean (ADR 0037
  C8: a 7-day mean misses sparse weighers), dashed segments over gaps > 14 days, the change in the header, dates and
  legend once, the change spoken.
- Commits 25244299..0cb82090 on `t3/composition-charts-readable` (from main 5ea1e87b).
- Flow: the lead computed the §5 reference numbers with its own script before any brief; design sign-off on the ADR
  (F1-F7); W0 words; W2 web and W3 app in parallel in one worktree (0 conflicts); W2 review (no must; Eten chart via a
  shared class, 0.05 unpinned) and lead fix ea5d82f7; W3 review (no must; rounding edges, dashes proven by constants,
  short-date NBSP on web only); build design review (no must; one dot grammar, 8-week key and app 8-week line); lead
  web fixes 7212c171 (2 observed reverts); app fix round cc0c516e (8 observed reverts); fix-commit review before main.
- Verification on the final tree, serial: web lint, typecheck, 216 files and 3824 tests, `next build` green; mobile
  `./gradlew build --rerun-tasks --max-workers=1`: green in 13m20s (shared jvm 1672, ui jvm 656, iOS sim
  1626). Backend unchanged against main.
- Usage: no usage-report table in the pack (second time; experiment B3).
- Analysis: `agentic-specialist`; hand-back in `.claude/handbacks/`.

## Retro 030 experiments
- A1 (hand-back gate): keep, graduated. Placeholder hand-backs 1 -> 0; no real report blocked.
- A2 (reference numbers): keep, tightened by P4. Every §5 number matched first run in both clients; the remaining
  findings moved to rounding edges and formatting (3: the 0.05 boundary twice, the short-date NBSP).
- A3 (fixtures and evidence): keep, graduated. Fixture or profile mismatches 0, intent-only revert rows 0, committed
  revert.log 0 (was 2).

## What went well
- Reference numbers before the briefs: no fix round was about geometry.
- The design sign-off at ADR stage caught real problems before code (dashed grey already meant "doel"; round caps
  closing the dashes; the header repeating the readout value).
- Revert checks exposed a vacuous pixel assertion (anti-aliasing passed a round-cap mutation); it was strengthened.
- Resource discipline: at most 2 agents, the `ps` gate held while other sessions built, serial full verification.

## What went wrong (root cause)
1. The ADR 0036 fixtures also carry composition points; nobody said so, so their spoken strings changed and both
   builders lost a round; the web pinned them from code output (missing standard: consumer grep for a newly drawn field).
2. Restyling the shared `.wk-avg`/`.wk-nowmark` recoloured the Eten chart, unnamed in the ADR (missing standard: same).
3. F7 was ruled for the web only; the app's 8-week line stayed ink until the build review (existing class rule not
   applied to an ADR sign-off finding).
4. Drawn style proven by stand-ins (CSS-text regex, style constants); fixed with pixel tests on the app, accepted on the
   web with the design gate (technology: jsdom has no layout).
5. The 0.05 rounding boundary and the visible date format were unpinned or unruled (missing standard).
6. The retro pack had no usage table again (process).

## Proposals: accepted / rejected
- P1 accepted (delegation.md Rules: the consumer grep also covers a restyled shared class/token/helper and a field newly
  drawn or spoken that existing fixtures carry; the ADR lists screens and fixtures; builders pin from the ADR).
- P2 accepted (delegation.md class rule: design-review findings include the ADR sign-off).
- P3 accepted (delegation.md Words: per placeholder each client's formatter with an NL and an EN sample, `<NBSP>`
  written out).
- P4 accepted (delegation.md reference numbers: per rounding rule the half-way input from both signs).
- Rejected by the specialist: a pixel-test rule (the revert rule caught it); a ban on CSS-regex tests (jsdom; design
  gate); anything on `ps` gate waits (working as intended).

## Experiments (next deliverable)
- B1 consumer grep (P1, P2): builder self-assessments citing unnamed fixtures/consumers plus findings on an unnamed
  shared consumer or a one-client sign-off item, 4 -> 0.
- B2 formats and edges (P3, P4): findings "boundary unpinned" or "clients format a derived string differently", 3 -> 0.
- B3 usage table: run `tools/usage-report.py` once for retro 032; if nothing cites it, drop the clause from
  retrospective.md step 1.

## Not verified (closing event)
- The owner's reading of "Nog niet te zien hoe vet en spieren veranderen" next to "+1,1 kg sinds 14 sep" (ask on the
  phones). Dark app snapshots of the charts are not rendered (next-levels).
- Still open at this commit: CI on the branch and on main through `publish`; install and launch on both paired iPhones.
