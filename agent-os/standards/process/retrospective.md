# Retrospective

After every deliverable: a level, a spec from `/shape-spec`, or a plan's batches merged to main (one retro per at most
3 batches; each batch's status line says "retro NNN" or "retro due after batch N"). The deliverable is not done until
the retro is applied. Main starts a fresh session per deliverable (retro 023: 6 batches without a retro, main at 965k).
Only the owner can start one: once main is pushed, the lead's report ends with the next item as a one-line prompt for a new
session, and does not offer to go on in this one (retros 055, 056, 058 each ran on to the summary point, about 367k).

1. **Retro pack** (lead): scope + ADRs; `git log --oneline` + diffstat; each brief and hand-back (summarised);
   reviewer findings and their resolution, per fix commit its re-check hand-back path or "none"; rework loops and why; verification history incl. false greens and every
   "Not verified" item, this deliverable's and the previous retro's open ones, with the event that will close it; every
   agent's `Self-assessment`; user corrections; a usage table from
   `python3 -I tools/usage-report.py ~/.claude/projects/<slug>/<session-id> --since <deliverable start>` (main session id; in T3 Code the last
   segment of the scratchpad path) ($eq per role/model, idle cache re-writes, summaries per teammate); a `delegate_task` child has a session file of its own: run it per child.
2. **Analysis**: run `agentic-specialist` with the pack. It returns: went well; went wrong (evidence + root cause:
   brief / context / model / tooling / missing standard / technology); exact proposed edits; ≤ 3 measurable experiments.
3. **Decide and apply** (lead): accept or reject each proposal with a reason; apply; consistency check (every file in
   `index.yml` exists and vice versa; CLAUDE.md, standards and agent files don't contradict each other).
4. **Record**: `docs/retros/NNN-<deliverable>.md` (facts, findings, accepted/rejected + reasons, experiments). Commit it
   together with the harness changes, and file an issue (`delegation.md` "Open work") for every deferred should-fix, OUT ruling
   and "Not verified" item without a dated closing event (the retro names the numbers; BL-069, BL-072, BL-002 already
   carry retros 040-042's open items: point to them, stop copying them forward).
5. **Follow-up**: the next retro starts by evaluating EVERY previous experiment (each by its number; one not exercised says so) (keep or revert) and every "Not
   verified" item whose closing event this deliverable reached.

Prefer deleting or tightening rules over adding text. Settings changes never weaken secret or git-history protection.
