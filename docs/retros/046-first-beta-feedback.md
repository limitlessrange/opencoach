# Retro 046: first beta feedback (ADR 0021 R49, ADR 0043 C19), 2026-12-15

Scope: the first TestFlight tester's feedback on the Perplexity coach: too expensive, "Sleutel aanmaken" opens nothing,
3.5 Flash-Lite cannot be picked. Owner: fix it in one go. Built by the lead alone (22065d96, merge 2aa6d2fe); one review
(sonnet, no must-fix). Number 045 is taken by the website branch.

## Facts
- Verification: backend 5346 tests, web 4254, mobile 4732 on the tree merged with main, 0 failures; ShellLogic 48; the
  link tapped in the simulator from the settings sheet and from onboarding step 3; the model list opened with a key.
- Reruns: backend once (a `localhost` literal in a new test, SourceHygieneTest), mobile once (main had moved).
- Usage: main opus $eq 14 at the time of the pack, reviewer sonnet 1.

## Findings and decisions
1. The Perplexity link was dead from 2026-12-12 until the tester found it: Kotlin sent `navigate("safari", …)`, the Swift
   shell had its own one-host list and dropped the rest without a word; the UI test asserted only what a fake shell
   received, and the simulator walk starts at a Swift diff, which R48 did not have. ACCEPTED P1: `SafariLinksLintTest`
   compares the Kotlin links with `ExternalPages.hosts` and runs with the `*LintTest` gate. ACCEPTED P2: verification.md,
   the walk also starts when Kotlin sends the shell a new route or argument.
2. A full mobile run (18 min) on a tree 27 commits behind main. ACCEPTED P3: delegation.md, the fetch also comes right
   before each full verification run.
3. BL and retro numbers collide across branches (this branch renumbered two rows; BL-192 is two items on two open
   branches). ACCEPTED P4: the hand-kept counter in `docs/backlog.md` is gone, two commands compute the number.
4. ADR 0021 R48.1 and R48.6.2 still held the old text beside R49. Rewritten in place (existing rule).
5. Known rules missed, no new text: the review brief named no test log; one python edit script was denied by the
   auto-mode check.

## Experiments
- Y1 (state table) and Y3 (rule behaviour, not steps): not exercised, no such store and no builder; carried over.
- Y2 (load at start): not recorded; replaced by Z2.
- Z1: links or routes found dead in the app by a person. Baseline 1, target 0.
- Z2: full runs print their own load: `(set -x; uptime; <cmd>) > <log> 2>&1`. Target: every full-run log has the line.
- Z3: full runs repeated because main had moved before they started (baseline 1) and numbers renumbered at a merge
  (baseline 2). Target 0.

## Not verified
- A real Perplexity key: the two default models, `reasoning_effort`, `prompt_cache_key`, cached tokens (BL-071).
- What the prompt cache saves in practice (BL-071, BL-072).
- The link on a physical iPhone: closes with the next TestFlight build.
