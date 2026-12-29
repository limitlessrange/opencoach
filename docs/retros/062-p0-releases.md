# Retro 062: the P0 work of 2026-12-21, releases and release 0.1.0

Scope: ADR 0044 §3 and §7. #30 (`:edge` from main), #31 (releases: `vX.Y.Z` gives `:X.Y.Z`, `:X.Y`, `:latest`;
`tools/release.sh`, `tools/upgrade-check.sh`, `CHANGELOG.md`), #32 (the build number is the commit count, set in the built
Info.plist), #35 (self-host docs: three ways to reach a server), #38 (closed: the version check covers it), plus the backlog
board (`tools/issue-board.sh`). On main 95346bd7 to 54931d5c; release 0.1.0 from 3dfba5c6. Retro in a new session.

## Facts
- One lead session (begun 2026-12-18) did it all between 08:06 and 14:20. The lead wrote the tooling, CI and docs itself
  (its own paths); one mobile-implementer for #32; six reviewer passes (sonnet), every fix commit re-checked.
- Reviews: `:edge` 0 must / 3 should; #32 0 / 2 + 1; #35 0 / 3; #31 1 must (the script said "published" after a green run
  whose `publish` job could be skipped) and 13 should, all fixed (half of one rejected: "a PATCH never does" is in ADR 0044
  §3), re-check 0 must. Before the review the lead found that `echo "X=$(cmd)"` into `$GITHUB_OUTPUT` swallows the exit code.
- #32: the builder's one clean build showed the right order; the lead's incremental rebuild ran the phase before
  ProcessInfoPlistFile and the number fell back to 5. Fix: the phase declares the built plist as an input file.
- Verification: `verify.sh --wait` green on every commit to main. `upgrade-check.sh` ran for real twice, green, with no
  migration in between. A dry run of `release.sh` and a reviewer's scratch-repo run were refused by auto mode; the first real
  run was the release itself, which worked first time (images signed, attestation checked). Same day, in the old session, the
  lead archived app 0.1.0 as Release with build number 2141 (the commit count) and uploaded it to TestFlight.
- `:edge` existed the same morning through a manual run on main; the owner's server and the demo follow it since homelab
  3b55f30, done by the lead on the owner's word.
- Usage since 07:30Z: $eq 58; lead (opus) 95 %, up to 365k context, one summary; reviewers 4 %, mobile builder 1 %.

## Findings and decisions
1. Owner turns went to steps the lead could do. The `:edge` switch on the owner's server took three owner messages ("Ja",
   "Doe maar", "Zet jij maar op de server"), then five minutes. The lead had offered an either/or ("via de homelab-sessie of
   zelf") and called the TestFlight upload "kan alleen jij"; the owner asked the lead to do that too, and it could. Root cause:
   the standard said both were the owner's. **Accepted P1 and P2** (`delegation.md`): after a release the lead asks "Shall I
   archive and upload app X.Y.Z to TestFlight?"; server config and the homelab stacks change on the owner's yes to one
   "Shall I …?", done by the lead by the route in `own-server.md`, commands to the owner only when a tool refuses.
2. #31 was parked on the next night until the owner asked "Kun je niet zelf releasen zodat we door kunnen?". The standard
   allowed a manual run only when the owner asks. **Accepted P3**: also when the next item needs the images.
3. The session ran on: no new-session prompt after 95346bd7 reached main, and after #32 an offer to go on ("Zal ik #38 sluiten
   … en daarna aan #35 beginnen?"); one summary at 08:50. Fourth time (055, 056, 058, 062); the rule is text in a file the lead
   does not re-read mid-session. **P6 (a UserPromptSubmit hook that prints the session's context size once past 200k) not
   applied**: it changes `.claude/settings.json` hooks, which is the owner's to decide. Offered to the owner in the report.
4. The #32 ordering miss: one build's log order is no evidence for a phase without declared inputs. **Accepted P4**
   (`mobile-implementer.md`): a changed build phase declares its files, and the hand-back shows a second, incremental build.
5. No reviewer spawn named `model:`; reviewer.md's own model is sonnet and every diff was under the opus threshold.
   **Accepted P5**: the "always passed explicitly" clause is deleted.
6. `release.sh` cannot be rehearsed: it accepts only the real public origin, so the refusals were right. No settings change
   (it would weaken git-history protection). The untested resume, undo and failed-lookup paths are #275 (P4).
7. `verify.sh --wait 2>&1 | tail -6` lost the exit status once; the pre-push hook still asks for the receipts. No rule.

## Experiments
- AJ1 (heavy runs on a busy machine): 0 in 061 and 062. CLOSED; the rule stays.
- AL1 (cells added after the first brief): not exercised in 061 or 062. RETIRED.
- AL2 (fixture asks / lines without a picture): met in 061, not exercised here. CLOSED.
- AL3 (renumbered rows): 0; sessions no longer number rows (GitHub issues). CLOSED.
- AM1 (heredoc, `cat >`, `tee` writes that ran): 0 in the lead and seven subagent transcripts, one builder only. Kept one
  more deliverable with at least two builders.
- AM2 (runs killed by sleep / `--wait` refused after `--machine` "free"): 0 and 0. CLOSED.
- AM3 (review musts that are ruling gaps + re-rulings): not exercised (no rulings). Kept.
- AN1 (session hygiene, with or without P6): reports after a push to main without a new-session prompt, offers to go on,
  summaries. Baseline 1, 1, 1. Target 0, 0, 0.
- AN2 (after P1-P3): owner messages spent getting the lead to do a step it could do (server, upload, manual CI run).
  Baseline 5. Target at most 1.
- AN3 (only when more than 150 lines of tools/CI code come up): such code through a sonnet builder briefed by the lead.
  Measure the lead's $eq share and the review musts. Baseline 95 %, 1 must and 13 should.

## Not verified
- #32: CLOSED by the event. App 0.1.0 (2141) was archived as Release and uploaded to TestFlight (1cb5392f), so the number
  and the signature held on a Release archive.
- `upgrade-check.sh` with a migration in between: closes at the first release that adds a Flyway migration.
- `release.sh` resume, undo and failed-lookup paths: #275.
- The nightly `:edge` scan and the "a vulnerable release is red" step: the night of 2026-12-22.
- #35 Tailscale and a real Let's Encrypt certificate: not run (need a real name).
- `docker compose --profile app up` smoke test: not run.
- Retro 061's open items: no closing event reached.
