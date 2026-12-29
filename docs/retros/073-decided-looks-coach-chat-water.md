# Retro 073: seven looks the owner decided, the coach chat, the water sentence

Scope: 2026-12-24, web and app. What was built: `docs/next-levels.md`. No ruling changed.

## Facts
- 3 issues built and closed: #320 (seven decisions), #209, #183. Two filed: #321 (web, older faults at very large text), #322 (app, arrows that do not grow).
- 52 $eq, about 17 per issue (retro 072: about 6). The lead built everything itself and used 71 %; reviews 25 %; this analysis 4 %. Most of it is #320: 47 files and
  every page at three widths. The lead's first 367k of context went almost entirely on reading before the first edit.
- Round 1: one must in the code review (the last run was older than the last edit), one in the design review. After it no must; two more rounds on the coach chat's scrolling.

## Findings and decisions
1. **Findings the photo tool printed were not read.** An error page (EXPECT, exit 1) and a cut word ("Sportmassage") stood on the lead's screen between rows of zeros and a "·" that is cut on
   purpose; the error page went to the designer as a good picture. **Accepted P1** (`tools/screenshot.mjs`): OVERLAP and WORDS only with a finding, no line for a sign without a letter or
   digit, and one closing `PICTURES <n>, with a finding <m>` line, so silence is no pass. Tried: names "Sportmassage" with the old size put back and nothing without it, names a missing
   state with exit 1, no "·" in 5 pictures of Vandaag; on `/week` at 320 px it named a real cut word (added to #321).
2. **Pictures were made and not opened**: 17 of 118 before the design review; three of its six findings stood in unopened ones. **Accepted P2** (`delegation.md`): the brief names them, the
   review opens those first.
3. **Seven scrolling states in three reviews**: finger, one older message, tall reply; then glide and a full page that slides; then the very first tall reply and a message sent while the check-in
   opens. One fix brought the old fault back in a new state; the re-review found it. **Accepted P3** (`ui-states.md`): the state table also for a component that follows a list's end.
4. **The app's agent file was not read by the lead that built in the app.** It already names two faults of this round (old snapshots taken for new, a mutation newer than the last run). The rule
   to follow it stood in `delegation.md`, read before the first summary. **Accepted P4**: it now stands in `CLAUDE.md`, which survives a summary; the copy is gone.
5. Rejected: a rule for the sweep (48 page states at the old and the new sign size, 192 pictures). It found one new cut word that had already been printed. It stays a technique for a change of
   one size everywhere: set the token back in the page and compare.
6. What worked: a revert check per rule (24 in all, every one red as expected); the reviewer's re-check of each fix; `out=` named three real older faults in its first use.

## Experiments
- AX1 (text outside its own box that a review finds and no `out=` names, target 0): 0, and no false line on about 150 pictures. CLOSED, `out=` stays.
- AX2 (design findings in round 2 or later on a state or width without a picture, target 0): 0, with about 230 pictures of the web and 30 of the app. CLOSED; the leak is now "made, not opened": AY2.
- **AY1** (P1): findings the tool printed before a review brief that the brief neither fixes nor names. Baseline 2, target 0. Count false WORDS lines too: baseline 16 of 28, target at most 1 in 10.
- **AY2** (P2): design findings in a picture the lead had made, neither opened nor named as unopened. Baseline 3, target 0. Count opened against made (baseline 17 of 118).
- **AY3** (P3): new states a review finds after round 1 in a component with such a table. Baseline 4, target at most 1. No such component: "not exercised".

## The full check
Green at the first try on 4f70e9389 (web 1 min, app 16 min, iOS targets included). After it only this text, the standards, `CLAUDE.md` and `tools/screenshot.mjs` changed.

## Not verified
- Nothing was seen on a real phone, the coach chat's drag, glide and keyboard above all: closes at the owner's next app build. A tall greeting in an empty chat follows the same rule as a tall first
  reply and has no test of its own.
- The bigger signs were not tried with Safari's own text size; the pictures are Chrome's.
- Waiting for the owner: one taste question (the three choices of "Hoe zwaar was het?" in the app at large text), in the report of this session.
