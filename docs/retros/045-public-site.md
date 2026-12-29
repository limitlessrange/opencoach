# Retro 045: the public site opencoach.nl (2026-12-15)

(First committed as 044 in 8f339afd; the demo server's retro took that number and BL-188 to BL-191.)

## Facts
- Owner: a calm, Apple-like site for `opencoach.nl`; directions first, then build. Answers: Dutch + English, the home
  server, top-level `site/`, support through GitHub issues. Picked direction C "Dag en nacht" of three. One
  correction after the retro: the texts read like an AI site; rewritten plainly and checked with LanguageTool.
- Built: `site/` (two home pages, two privacy pages, a 404 page, one stylesheet, no JavaScript, nginx image, `check.sh`),
  `.github/workflows/site.yml`, `SiteShotsSnapshotTest` (product images from the fixtures), ADR 0044 amendment.
  No backend, frontend or app code changed.
- Reviews: code review (opus) 2 must, 8 should, 5 nits, all applied. Design review APPROVE WITH FIXES: 1 must, 9 should,
  10 nits; all applied but S4 (which hero button is primary; settled by the owner's public TestFlight link, which the
  primary button now opens) and N5. Re-review of the lead's fixes
  (sonnet): 2 must and 5 should on the gate, the test and docs. Applied: strict static rules with a self-test, headers on
  301 and directory answers, the snapshot test refuses a live server, an unused colour removed. Not applied: an
  on-screen assertion per shot (the README requires looking at every shot before it is published) and a shorter image
  cache (a week is intended).
- Usage up to the retro: $eq 32, all opus (lead 55 %, designer 38 %, reviewer 6 %).
- `public-check` passed on 8f339afd and the `site` workflow was green on its first run. Not verified: Safari on a real
  iPhone (BL-194).

## Previous experiments
- 043 X1 sleep-proof long runs: no run over 5 min, so not exercised for builds; one agent was killed by sleep. Kept, agents
  count too.
- 043 X2 ruled tests: not exercised (no rulings). Carried.
- 043 X3 backlog holds open work: 2 items without a row or closing event (S4, the keyboard walk on the other pages), now
  settled; landed rows left 0; picked rows already done 0. New failure: 2 IDs also used by the demo branch. Kept, with
  colliding IDs (target 0).
- 042 E1, E2, E3: not exercised. Carried.

## Findings and decisions
1. Two branches numbered new backlog rows from the same "Next free ID" (BL-188, BL-189). ACCEPTED P1 (`docs/backlog.md`:
   the branch that merges second renumbers). This branch moved three times and holds BL-193
   and BL-194: renumber once, right before the merge.
2. Two of the three must-fixes before the last review were already in the builder's Open issues: one was filed as a BL row,
   one half fixed. ACCEPTED P2 (`delegation.md`: the reviewer judges them before any becomes a BL row).
3. The first designer "died on a network error": the Mac slept on battery with the lid closed. ACCEPTED P3
   (`verification.md` "Sleep": an agent that dies on `ENOTFOUND` may have slept).
4. The lead sent the `ps` check and `site/check.sh` in one message, so the container ran beside another session's Gradle
   job. P4 (CLAUDE.md "Machine resources": "in one call or one message") is OPEN: the owner decides on CLAUDE.md edits
   that an agent proposes.
5. No change: `--strict-overlap` reported two tight headline lines at 1100 px whose letters do not touch (one case; the
   line height now matches the other headlines). The wording rules for public text live in `site/README.md` "Texts".

## Experiments
- X4 builder-flagged defects are settled before review: review must-fixes whose subject was already in the builder's Open
  issues. Baseline 2 of 3; target 0.
