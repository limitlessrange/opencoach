# ADR 0052: One public repo

Status: accepted (owner, 2026-12-28). The switch itself (§6) waits for a separate yes of the owner; until then the two repos work as before.
Amends, from the switch on: ADR 0039 §4.3 and its phase 3 rulings P2, P3 and P5 (two repos, snapshots, the own runner), ADR 0044 §3 (a release
from the private repo), ADR 0017 D2 (the runner), ADR 0046 §1.6 (Dependabot in the private repo only) and ADR 0032 (§4 below).

## Context
The project has two repos: a private one where the work happens, and `limitlessrange/opencoach`, which gets one commit per release or sync. The
owner, 2026-12-28: an open source project where something appears only now and then is odd, and keeping two repos is needless work.

What was read that day:
- The tree passes `tools/public-check.sh`, and that same tree is what is published. A list of names does not see everything, so what
  is new was also read (R11).
- The history was never made for the public (ADR 0039 §4.3) and stays private.
- The CI of the public repo works by itself on GitHub's runners, publishes the images and scans them at night.
- GitHub cannot transfer an issue from a private to a public repo.
- An issue made by the feedback form holds the sender's username and, with a screenshot, a link with the address of the server (ADR 0032 §5).

## 1. The decision
- **R1** `limitlessrange/opencoach` becomes the one working repo: code, branches, issues, CI, images and releases. A push to `main` there is public at
  once. There are no snapshots and no syncs any more.
- **R2** The history starts where the public repo stands: one last sync commit, then normal commits. Old private commits are never pushed there, on no
  branch and under no tag.
- **R3** The old repo stays private, for reference. It becomes read-only (archived) when feedback no longer goes to it (§4). It is not deleted.
- **R4** Rules of work stay: a push to `main` only after `tools/verify.sh`, never with force, branches named `<type>/<slug>`. A contributor's pull request
  is merged here, no longer applied as a patch.
- **R5** Half-finished work, retros and mistakes are public. The exception is a **vulnerability**: it gets no public issue, branch or commit before the
  fix is ready. It is worked out in a draft security advisory of the public repo, and goes to `main` together with the release that fixes it.

## 2. What may never be public, and the check before every push
Until now one check of the last tree was enough. Now each commit counts, also one that a later commit repairs.
- **R6** `tools/public-check.sh --push <remote> <sha> <ref>` checks what the push would add, for **every** branch and tag:
  1. author, committer and tagger use a GitHub noreply address, and so does every address in a message;
  2. no private name or path in a message, a branch or tag name, a file name or an added line of any commit;
  3. no secret in any commit, message or name (gitleaks; a remark in the line itself excuses nothing);
  4. no private path, no Garmin spec and no file over 5 MB in any commit.

  What is public already it asks the remote itself, so a contributor's commits (from their pull request, with their own address) are not
  held against the push. The names of authors are not checked: the owner's stands on the public commits already.
- **R7** The pre-push hook (`tools/install-hooks.sh`) runs it when the remote is the public repo. A refusal is repaired in the local commits before the
  push; what was pushed once counts as public for ever.
- **R8** The deny-list holds the private names itself, so it leaves the tree: `~/.config/opencoach/public-denylist.txt`. Without the list the check
  before a push refuses instead of skipping. CI cannot hold the list: its `secrets` job stays the second look for secrets only.
- **R14** The text of an issue, a comment or a pull request gets the same look before it is posted: `tools/public-check.sh --text <file>`. The private fork of a security
  advisory (`limitlessrange/opencoach-ghsa-…`) counts as public for the hook: what is in it reaches `main`.

## 3. Private files and issues
- **R9** Notes about the owner's server and a copy of the deny-list move to the owner's homelab repo. The runner of our own is switched off: a public repo
  must never have a self-hosted runner (ADR 0039 phase 3, P5). Its files stay in the old repo. `.github/dependabot.yml` becomes public.
- **R10** Personal settings of the tools (`.tephra`, the guardrail-retro skill) stay out of the tree. They stand once on the machine, outside the repo,
  and are linked into a checkout.
- **R11** Open issues are made again in the public repo, read for private details first; notes are folded into the text. What somebody does in the app
  (how often, whether a plan was accepted) does not go along. Closed issues stay behind.
  The same holds for every **file**: of a count on a real server the repo gets the conclusion, never the numbers of people, days or answers. The groups are so
  small that a number points at a person. Where a wish came from is told without the person and without anybody's health.
- **R12** The public repo counts its own numbers, from 1. A number up to the last one of the old repo, in a file from before the switch, means the **old** repo. A moved issue
  names its old number in words, without `#`.
- **R13** The app's build number counts commits, and the new repo starts with a handful, while Apple only takes a higher number than the last one (about 3000). So it
  becomes 10000 + the count (`mobile/iosApp/scripts/build-number.sh`).

## 4. Feedback becomes a public issue (amends ADR 0032)
The owner, 2026-12-28: feedback belongs in OpenCoach. This replaces the earlier choice (2026-12-04) that the issue names the sender.
- **F1** The issue holds the text, the client with its version, the page, the server version and a **reference**. No username, no time or zone of the
  sender and no address of the server; about a screenshot only "yes" or "no".
- **F2** The reference is the first 8 characters of the row's random `id`. It says nothing about the person or the server.
- **F3** Name and screenshot stay on the server for 30 days, as the row does already (ADR 0032 §7). No new storage and no migration. The text is still
  not stored.
- **F4** An admin looks a reference up: `GET /api/admin/feedback/{reference}` → `200 [{reference, username, sentAt, screenshot: boolean, userId, id}]`.
  First the guards of the screenshot route, in its order (404 `AUTH_DISABLED`, 401, 403 `ADMIN_REQUIRED`), then `reference`: `^[0-9a-f]{8}$`, else 400
  `INVALID_PARAMETER`. Unknown or purged = `[]`; two rows with the same start are both given. `no-store`. It goes over all users as the retention job
  does (`SyncUsers`, disabled ones too), each under its own `UserScope`, and reads only rows whose `id` starts with this reference: there is still no
  list of all feedback. The issue's number is not in the answer: for 30 days after the switch it could be a number of the old repo. The page is
  web only, `/settings/feedback/<reference>`; the screenshot route stays as it is.
- **F5** One behaviour for every server, also when its admin set a private repo: the server cannot know it for sure, and this side is the safe one.
- **F6** The form says it before the person types (§5). A client that showed those words sends `publicNotice: true`. Without it the server answers 503
  `FEEDBACK_UNAVAILABLE`: an older app or an open tab of the old web, whose words promise something else, can never make a public issue.
  The check comes right after "available", so before the row: it costs none of the day's five. The old form keeps the text and says "Feedback geven
  staat op deze server niet aan"; that is not quite true, and accepted until the app is updated.
- **F7** The order: first the app build and the web with the new words (an older server ignores the field), then the server, then the setting
  `OPENCOACH_FEEDBACK_GITHUB_REPO` with a new token for Issues of that one repo. Until the last step feedback goes where it goes now.
- **F8** `PRIVACY.md` and the site's privacy pages change in the same build. A public issue can be read and copied by others before it is removed, and
  the privacy text says so.

**What stays a risk:** a person can type something about their health. The words warn; nothing reads the text to hold it back. The admin can delete
the issue, not the copies.

## 5. Words (NL / EN; replace the same keys of ADR 0032 §8.1)
| key | NL | EN |
|---|---|---|
| feedback.intro | Wat valt je op, wat werkt niet, wat kan beter? Je bericht komt openbaar op GitHub te staan: iedereen kan het lezen. Zet er niets persoonlijks in, zoals je naam of iets over je gezondheid. | What stands out, what doesn't work, what could be better? Your message is posted publicly on GitHub: anyone can read it. Leave out anything personal, such as your name or something about your health. |
| feedback.sends | Ook openbaar: de pagina waar je was en de versie van de app en de server. Je naam komt er niet bij. De beheerder van je server kan 30 dagen zien dat het bericht van jou is. | Also public: the page you were on and the version of the app and the server. Your name is not added. For 30 days, the admin of your server can see that the message is yours. |

`feedback.screenshot.warning` stays: a screenshot does not go to GitHub, and that is still true.

New, web only, the admin's page of F4:

| web key | NL | EN |
|---|---|---|
| feedback.lookup.title | Van wie is deze feedback? | Who sent this feedback? |
| feedback.lookup.from | Gestuurd door {name} | Sent by {name} |
| feedback.lookup.gone | Van dit kenmerk is niets meer bewaard. Na 30 dagen worden de naam en de screenshot gewist. | Nothing is kept for this reference any more. The name and the screenshot are deleted after 30 days. |

## 6. The switch, in this order
1. Work of other sessions is on `main` of the old repo, or is carried over as a patch.
2. A last sync commit from the old `main` to the public one, with the changes of this ADR in it.
3. A new clone of the public repo becomes the working folder; hooks, deny-list and personal settings are put in place; the session memory goes along.
4. The workflows lose their private half, `tools/release.sh` becomes a release within one repo, and the texts that speak of two repos change
   (`CLAUDE.md`, `delegation.md`, `verification.md`, `CONTRIBUTING.md`, `site/README.md`). This never goes to the old `main`: it would stop the old repo's builds.
5. The open issues are made in the public repo.
6. The owner's server, the demo, the relay and the site follow `ghcr.io/limitlessrange`; then the runner stops, and the old repo publishes nothing more.
7. Feedback, as in F7. Then the old repo is archived.

Going back is possible until the runner stops, the last part of step 6: until then the old repo still builds and publishes everything.

## Rejected
- **Make the old repo public:** its history holds what may not be published, and after rewriting some 3,000 commits nobody can be sure that
  nothing was missed.
- **Sync every night by a script:** public sooner, but still two repos, two sets of images and snapshots nobody can work on.
- **A separate private repo for feedback:** one more place to look after; the owner chose the public list.
- **A setting for "this repo is private, send the name along":** a wrong setting would publish names. The lookup gives an admin the same.

## Verification
- `tools/public-check-test.sh`: each rule of R6 with a commit that breaks it, also when the next commit repairs it, and one push through the real hook.
- Feedback, when it is built: `FeedbackServiceTest` and `FeedbackEndToEndTest` (the issue's body holds no username, host or user id; without
  `publicNotice` no row and no call to GitHub), a test of the lookup as admin, as a user, and with two users whose rows start the same, and the
  parity tests of the words.
- After the switch: a night run that publishes, and the owner's server healthy on the public image.
