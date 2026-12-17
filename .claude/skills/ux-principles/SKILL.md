---
name: ux-principles
description: Usability principles for OpenCoach, from Nielsen Norman Group and Laws of UX. Use to evaluate a screen or flow (heuristic evaluation, walkthrough, severity), to argue a design choice with a principle instead of taste, or before designing a form, error, empty state, confirmation, chart or navigation.
---

# UX principles for OpenCoach

How a screen looks is settled in `docs/design/`. This skill is about whether it works for the person using it: do they
see what matters, know what to do, and get back out when it goes wrong?

- `reference/heuristics.md`: Nielsen's ten heuristics, each with what to look for in OpenCoach.
- `reference/laws.md`: the thirty Laws of UX, what each decides here, and how each is misused.
- `reference/patterns.md`: response times, errors, empty states, confirmations, forms, touch, disclosure, charts.

Read `heuristics.md` for every evaluation; the other two when the screen has that element.

**Sources.** Own words, written 2026-12-16 from nngroup.com (copyright NN/g; the heuristics credit Jakob Nielsen) and
lawsofux.com (Jon Yablonski, CC BY-NC-ND 4.0: no copies, no adaptations). This repo is public, so never paste their
text, images or posters into it: link to the page. Adding a principle means reading its page first, not recalling it.

## What outranks what

1. The owner's decisions, the ADRs (privacy, honesty about data, no medical advice), WCAG 2.2 AA.
2. The binding design system: `docs/design/v5/v5-3-floodlight-cobalt.md`, then `v5/system.md`, then `v4/system.md`.
3. `agent-os/standards/frontend/design-anti-patterns.md`.
4. This skill.

Ranking decides what gets built, not what may be said. A finding against a decision is welcome: mark it BY DECISION,
quote the line, and say what it costs the person. The owner decides.

A heuristic is a rule of thumb. Breaking one is a problem only if it costs somebody something in a real task. "Violates
H6" without that cost is not a finding.

## The tasks to judge against

Judge a screen by the task it serves, not as a picture. Top tasks, most frequent first:

| # | Task | Done well means |
|---|---|---|
| T1 | Morning glance: can I train hard today, and why? | Answer in the first read, without scrolling |
| T2 | Check in: how do I feel, how are my sore spots? | About ten seconds, nothing pre-answered |
| T3 | Log what I ate (describe, photo, scan, again) | Few taps, the guess is visible as a guess, easy to correct |
| T4 | See or change this week's plan | What is next is obvious; moving a session is safe |
| T5 | Ask the coach something | The answer leads to an action I can accept or refuse |
| T6 | Look back: what did that session do to me? | One sentence first, evidence under it |
| T7 | Am I getting fitter, lighter, stronger? | Direction and certainty, not just a line |
| T8 | Log energy through the day, with little energy to spare | Large targets, large text, undo on everything |
| T9 | First start: sign in, connect or skip Garmin | A first useful screen soon, also without a watch |
| T10 | Change a setting | Found by its own words, effect visible |

Two people to keep in mind: an athlete who glances while half awake or just after training, and someone with limited
energy who reads at large text (`docs/design/energy/proposal.md` §1). Dutch first, English equal.

## Evaluating: three methods

**Heuristic evaluation** (default). One flow, one client, one person per round: narrow scope finds more. First pass:
do the task, judge nothing. Second pass: go element by element against the ten heuristics.

**Cognitive walkthrough** (new or unusual flows, first use). At every step ask: will they want to do this now? will
they see that it is possible? will they understand that this control does it? will they see afterwards that it worked?
One "no" fails the step.

**State sweep** (before a screen is called finished). Loading, empty, partial, stale, error, offline, longest text,
large text, no Garmin, another day than today. Most real defects here sit in states, not in the happy path.

**Why more than one evaluator.** In six NN/g case studies one evaluator found about 35% of the problems; different people
find different ones, so three to five work alone and compare afterwards
(https://www.nngroup.com/articles/how-to-conduct-a-heuristic-evaluation/theory-heuristic-evaluations/). Those were
people. Runs of one model resemble each other more, so give each evaluator another lens and never show it the others'
findings. Agreement between agents is weak evidence; a screenshot is strong evidence.

**What this cannot do.** An evaluation predicts problems; it does not show that people have them. Never write "users
find" or "users want" from an agent's run. NN/g on AI-generated users: good for hypotheses, not for decisions
(https://www.nngroup.com/articles/synthetic-users/). For a costly or disputed change, propose a test with real people:
five is enough for a first round (https://www.nngroup.com/articles/why-you-only-need-to-test-with-5-users/).

## A finding

```
F<n>  <what goes wrong, in one plain sentence>
Where:     client · route/screen · state · PNG path (or file:line)
Task:      T<n>, the step
Principle: H<n> or a law, with the reason it applies here
Cost:      what the person loses: time, a wrong entry, trust, the answer they came for
Status:    CONFIRMED | BY DECISION (<doc:line>) | FIXTURE-ONLY | UNVERIFIED (<what would settle it>)
Severity:  0-4
Direction: the smallest change that removes the cost; not a full design
```

One problem per finding. A finding names what is on the screen, so that someone else can see it too. Severity 0 and 1 take
one line: what, where, principle.

**Check before you report.** In the persona test of 2026-12-01 about a third of the claims did not hold: the demo data
caused them, or the app already did it (`docs/user-tests/2026-12-02-persona-test-decisions.md` §1). So:
- Odd names, contradicting numbers or texts, missing content: open the fixture of that state first (`tools/fixtures/<scenario>/`,
  then `_base/`), and grep earlier rulings: `docs/user-tests/`, `docs/next-levels.md`. FIXTURE-ONLY findings go in one line
  at the end, without a severity.
- "There is no way to …": grep the client and the route before writing it.
- A wording finding needs the rendered screen. Dictionary entries hold placeholders.
- A contrast or size claim needs a measurement, not an impression: the CSS or Compose value, or `--measure` output.
- Counting: a tap is one tap; a scroll is one screen height (844 px at 390 wide); typing counts as one step per field.
- An intended choice (ADR, design doc) is BY DECISION, not CONFIRMED.

**Severity** (NN/g scale: frequency, impact and persistence together;
https://www.nngroup.com/articles/how-to-rate-the-severity-of-usability-problems/)

| | Meaning | Here |
|---|---|---|
| 4 | Catastrophe: fix before release | Data lost or wrong, a health claim the data does not support, a task that cannot be finished |
| 3 | Major: fix first | A top task slowed or misread every time |
| 2 | Minor | Overcome once and then known, or rare |
| 1 | Cosmetic | When someone is there anyway |
| 0 | Not a problem | Say so; it closes the discussion |

Evaluators give a first severity alone. One person's ratings are unreliable, so the final one is set after merging,
with every rating next to it. A spread of two or more is discussed, not averaged away.

## Using it while designing

Before drawing: name the task, the one first read, and the two or three principles that matter most here. After
drawing: say which principle each important choice follows and what it gives up. Principles pull against each other
(H7 shortcuts against H8 less on screen); name the trade instead of quoting only the side you like.
