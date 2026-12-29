# Retro 069: notifications in the iPhone app (#36, #37; ADR 0050)

Scope: the push relay, the server's side, the app with its extension, the privacy text, the relay on push.opencoach.nl and TestFlight build 0.1.0 (2566),
2026-12-23 09:46 to 2026-12-24 09:55. What was built: `docs/next-levels.md`.

## Facts
- The first notification on a real phone arrived at the first try, decrypted. Closed on the owner's word without the rest of the phone checklist.
- About 137 $eq: lead 33% (4 summaries, 365k at most), app builder 28%, backend builder 18%, reviewers 15%, designer 5%.
- The independent read of the ADR changed five rulings before any code; eight later commits touched the ADR during the build.
- One red full check (a timing fault in an existing web test) and one red image build (the CI's newer JDK refuses `//...` itself).

## Findings and decisions
1. **The Swift tests had run, and nobody could find that.** `verify.sh` kept logs and receipts for every area but Swift; the lead and a reviewer both looked
   in vain a day later, and the tests ran again. **Accepted P1:** Swift is an area of `tools/verify.sh`, with its own cases. The
   review of that change found a Swift test that reads the server's `PushWords.kt`: a change there now asks for the Swift tests too.
2. **Eight commits went to main without a review that names them** (among them the relay's last fix, the secret-scan exceptions and the signing check). The rule was clear, the gap
   was invisible (also retros 048, 055, 066, 067). They were read afterwards: no must-fix; the scan's exceptions now count in test folders only. **Accepted P3:** `verify.sh` lists
   commits no review names, as a note.
3. **A heavy job started in one batch with its own machine check,** which said "busy" (also retro 067; 068: on a check of two minutes old). **Accepted P2, with the
   owner's yes:** `tools/verify.sh --run <command>` checks and starts in one go, and the machine rule in `CLAUDE.md` asks for it.
4. **The signing check refused the right build.** It wanted no `get-task-allow`; Xcode's distribution signature has it with the value false. The rule came from a review without a
   source, and the builder had flagged it. It failed on the safe side and was fixed in minutes. No new rule; a test of the script is #310.
5. **The upload step named a program that is not on this Mac.** **Accepted P4** (`mobile/README.md`): the way build 2566 went.
6. **A monitoring check for the home server sat in the relay's commit without the owner's yes.** The lead took it out before the push and asked. No rule needed.
7. `reviewer.md` now says where the lead's logs and receipts are (the other half of P1, also with the owner's yes).

## Experiments
Retro 068 came to main first the same morning; its decisions stand, this adds the numbers of an older piece of work.
- AQ2 (tests red in the full check that a targeted run could show): 0 here. KEPT, as 068 says.
- AR2 (the app part to a builder, now: backend and both clients in one issue): here with builders the lead had 33% (target met) and 4 summaries (missed). KEPT.
- AS1 ("not shown to run" musts): 1 false, target 0. The false half was not solved for Swift; P1 is for that. KEPT for both halves.
- AU1 (P2): heavy jobs started on a missing, old or "busy" check. Baseline 1 each in 067, 068 and here, target 0.
- AU2 (P3): code commits on main before a review read them. Baseline 8, target 0 for product code and checks.

## Not verified
- On a phone: a normal notification (#108), a locked screen, the general line after a restart, two of one type, taps, VoiceOver, airplane mode. The owner opens an issue when something is wrong.
- Still open: the keyboard ring on a real iPad, #303, the speed check in `tools/release.sh`, the shorter hint on an iPhone (#126).
