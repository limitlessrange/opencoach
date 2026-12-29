# ADR 0039 phase 3, T3: screenshot triage (D15)

- Author: ui-ux-designer, 2026-12-10. Read-only triage: no server, build or screenshot run; existing PNGs only.
- Rule (rulings D15 + owner answer Q3, 2026-12-10): keep a shot only if it clearly comes from the synthetic stub or
  fixture stack (`:13001`, `tools/fixtures`, `frontend/scripts/mock-backend.mjs`, JVM snapshots on `commonTest`
  fixtures, static HTML mocks with invented data); delete any shot of the live stack and any shot whose source is unclear.
- Scope: `git ls-files | grep -iE '\.(png|jpe?g|gif|webp)$'` minus `backend/app/src/main/resources/library/photos/**`
  and `.claude/skills/**` = **853** files: 852 design/redesign shots + the iOS app icon. `frontend/app/icon.svg` is
  our own art (keep, not a PNG).
- Real-person signals looked for: names other than the personas, numbers called "the owner's", calendar entries,
  real Garmin device names, personal photos of people or food, real usernames, e-mail addresses, real host names.
  **None found in any sample.** Every sampled shot carries a synthetic marker (see "Marker" column).

## 1. Per folder

Marker legend: **stub** = activity names "Stub basketball/yoga/walk/strength"; **story** = the invented v2 story
(Sunday 22 Nov, readiness 66, HRV 46, basketball Saturday 19:30); **fix** = values that byte-match a fixture file;
**mock** = a "Mock: ..." caption or "synthetische data" line printed in the image; **demo** = user `demo` or server
`http://fixtures`.

| Folder | Images | Source evidence (notes file:line) | Sample looked at | Marker | Verdict | Reason |
|---|---|---|---|---|---|---|
| `docs/design/v2/final/shots` (+ `cvd/`) | 32 + 3 | `docs/design/v2/system.md:7-8` "Mockups (invented data only)"; `v2/README.md:31` | `today-393-light`, `journal-1180-dark`, `settings-393-light`, `cvd/workout-deuteranopia-393-light` | story; mock ("2.0 (mock)") | KEEP | Static HTML mock, invented data. The server field shows a generic private LAN address, no owner host. |
| `docs/design/v2/mock-clarity/shots` | 16 | `v2/concept-clarity.md:9` "All numbers are invented" | `today-393-light` | story | KEEP | HTML mock. |
| `docs/design/v2/mock-instrument/shots` | 16 | `v2/concept-instrument.md:8`; `v2/critique.md:5` | `whatworks-393-dark` | story | KEEP | HTML mock. |
| `docs/design/v2/mock-vital/shots` | 16 | `v2/concept-vital.md:8`; `v2/critique.md:5` | `day-1180-light` | story | KEEP | HTML mock. |
| `docs/design/v2/web-shots` | 19 | `docs/retros/014-level-10-web-design-v2.md:7` "19 screenshots against the stub"; `docs/next-levels.md:654` | `settings-390-light`, `workouts-1440-dark`, `journal-390-light` | stub | KEEP | Stub stack (count matches 19). Settings shows "Bron: Omgevingsvariabele", no key value. |
| `docs/design/v3/mock-a/shots` | 15 | `v3/concept-a.md:3` "SYNTHETIC data, v2 story" | `presteren-393-light` | story | KEEP | HTML mock. |
| `docs/design/v3/mock-b/shots` | 19 | `v3/concept-b.md:4` "Data is synthetic" | `athlete-393-light` | story | KEEP | HTML mock. |
| `docs/design/v3/mock-c/shots` | 16 | `v3/concept-c.md:4` "All numbers are synthetic" | `tabs-1180-light` | story | KEEP | HTML mock. |
| `docs/design/v3/final/shots` | 35 | `v3/system.md:8` (built by `final/build.py`) | `today-1440-dark` | story | KEEP | HTML mock. |
| `docs/design/v3/web-shots` | 48 | No notes file names the source. Commit 3a1966ef "Design v3 web shots: Today in every state"; scenario names in the file names (`afterSession`, `eveningBusy`, `feelHigher`, `threeSpots`, `nightPending`) are the SCENARIOS of `frontend/scripts/mock-backend.mjs:2-3` ("SYNTHETIC payloads only") from `frontend/tests/fixtures/status.ts:390,416,448`; fitness-age values match `status.ts:242` | `today-morning-390-light`, `body-gastrocnemius-right-390-light`, `cijfers-1440-dark` | story, fix | KEEP (flag A) | Source proven by content, not by a note. |
| `docs/design/v3/app-shots` | 65 | `docs/design/v5/audit-2026-12-08.md:4` "JVM snapshots `docs/design/v3/app-shots`, re-recorded 2026-12-08" (JVM snapshots render `commonTest` fixtures) | `today-iphone-light`, `slaap-iphone-light`, `heal-ipad-long-dark` | story, stub ("stub strength"), fix (84,2 kg) | KEEP | Fixture snapshots. |
| `docs/design/v4/final/shots` | 18 | `v4/system.md:11`; `v4/decisions.md:10` | `settings-393-light` | story; server `127.0.0.1` | KEEP | HTML mock. |
| `docs/design/v4/mock-dataviz/shots` | 4 | `v4/proposal-dataviz.md:4` "synthetic" | `answers-393-light` | mock ("Mock data-viz v4 · synthetische data") | KEEP | HTML mock. |
| `docs/design/v4/mock-visual/shots` | 4 | `v4/proposal-visual.md:6` | `today-1180-light` | story | KEEP | HTML mock. |
| `docs/design/v4/app-shots` (top level) | 22 | `docs/redesign/04-before-after.md:10` "JVM + `sim/` simulator shots" | `settings-393-light` | demo (`http://fixtures`) | KEEP | JVM fixture snapshots. |
| `docs/design/v4/app-shots/sim` | 16 | `v4/shell-spike.md:4-6` "a local fixture server serving `mobile/shared/src/commonTest/fixtures` (synthetic stub captures) ... no real data"; `:38` | `iphone-today-light` | story | KEEP | Fixture server. |
| `docs/design/v4/app-shots/spike` | 6 | `v4/shell-spike.md:4-6`, `:15` | `spike-1-today` | story | KEEP | Fixture server. |
| `docs/design/v4/web-shots` | 28 | `v4/decisions.md:203` calls them "the shipped Today/Verloop/Presteren" without naming the stack; file names (`today-t4-healing`, `today-night-pending`) are ADR 0014 stub scenarios T2/T4 (`docs/adr/0014-how-am-i-doing-status.md:376`) served by `mock-backend.mjs` | `today-morning-1440-light`, `settings-390-light`, `verloop-1440-dark` | story, fix | KEEP (flag A) | Content is the synthetic story; settings shows key source "Sleutelbestand", no key. |
| `docs/design/v4/coach-shots/web` | 29 | `docs/next-levels.md:606-607` "shots `docs/design/v4/coach-shots/`; stub: `tools/stub/coach-seed.sql`" | `root-1440-light`, `body-lower-back-360-light` | stub ("stub basketball") | KEEP | Stub + coach seed. Exercise thumbnails are the bundled library photos (already public-domain, kept by D15). |
| `docs/design/v4/coach-shots/app` | 18 | same, `next-levels.md:606` | `coach-spot-rest-ipad-light` | stub ("stub strength") | KEEP | Stub-derived fixtures. |
| `docs/design/v4/strength-shots/web` | 30 | `docs/next-levels.md:622` names the folder; the real-data check on the same line is a separate DB-copy count, not these shots | `kracht-1440-light`, `trainingen-360-light` | fix ("Kracht Blok 1 - Dag B", bench press 18 → 20 kg = `tools/fixtures/_base/GET_strength.json`); all rows 18:00 / 120 bpm | KEEP (flag A) | Fixture values; no note says "fixture" in words. |
| `docs/design/v4/strength-shots/app` | 15 | same | `strength-iphone-light` | fix | KEEP (flag A) | as above |
| `docs/design/v5/shots` (top level) | 15 | `v5/system.md:29` "shots/a-*.png"; `v5/directions.md:17`; built from `v5/*.html` by `v5/build.py` | `b-dagen-393-dark` | story | KEEP | HTML mock. |
| `docs/design/v5/shots/v52-f1/{1-system,2-forced,3-large-flare-light}` | 12 + 22 + 6 | No notes file. Commit b483c045 "shots in docs/design/v5/shots/v52-f1" | `1-system/root-1440-light`, `1-system/settings-weergave-393-light`, `2-forced/today-PULSE-393-dark` | stub (bench press 18 → 20 kg = `backend/garmin-stub/.../StrengthSessions.kt:35`; "wandelen 0:20" = stub WALK) | KEEP (flag A) | Stub stack (date = the shoot day, which the stub computes from its clock). |
| `docs/design/v5/shots/v52-f2/{day-note,goal-note,stub-closed,stub-open,stub-settled}` | 4 + 4 + 8 + 4 + 1 | No notes file; three subfolders are named `stub-*`. Commit 6f986344 | `stub-open/root-393-light` | stub, fix (84,2 kg / "gewogen 28 nov") | KEEP (flag A) | as above |
| `docs/design/v5/shots/v52-f3/{domain,legend,recheck}` | 4 + 12 + 41 | No notes file. Commit 939ac063 | `legend/day-1440-light`, `recheck/presteren-1440-light` | stub ("Stub walk"), fix (fitness age 31/34 = `status.ts:242`) | KEEP (flag A) | as above |
| `docs/design/v5/shots/v52-parity` | 34 | No notes file. Commit 88a2e9c0 | `coach-chat-393-light`, `week-draft-393-light` | fix (`tools/fixtures` week draft and coach chat; "4 agenda's · Mealie") | KEEP (flag A) | Fixture scenarios; no real calendar entries (generic meals and trainings). |
| `docs/design/photo-web-shots` | 4 | No notes file in the folder. The state is fixture scenario `coach-photo` (`tools/fixtures/README.md:131`: "a USER message with `photo: true`") | `coach-photo-390-light`, `coach-photo-1280-light`, `food-add-photo-1280-light` | fix; the "photo" is a drawn placeholder circle, not a real photo | KEEP (flag A) | Fixture scenario. |
| `docs/design/energy/shots` | 74 | `energy/proposal.md:7-10` "Mocks (static, synthetic person ...)"; index `:582` | `day-med-390-light`, `ins-patterns-1440-light`, `consent-med-390-light` | mock ("Mock: ..." caption in every shot) | KEEP | HTML mock. Medication wording is the generic product question, no diagnosis of a person (fits owner answer Q2). |
| `docs/design/energy/batteries/shots` | 37 | `energy/batteries.md:10-16`, index `:415` (mock pages `step/board/cards/day/consent.html`) | `day-1000-1440-light` | mock | KEEP | HTML mock. |
| `docs/design/energy/batteries/review` | 35 | `energy/batteries/review.md:5-7` "`tools/fixture-server.mjs --port 18599` (scenarios `battery-*`, `energy-day`)" | `insights-1440-light`, `day-energy-day-1700-1440-light` | fix | KEEP | Fixture server. |
| `docs/design/energy/batteries/app-review` (+ `rereview/`) | 17 + 19 | `energy/batteries/app-review.md:6,17,221,224` JVM snapshots `mobile/ui/build/snapshots/energy-day/battery-*` | `battery-past-iphone-light` | fix | KEEP | JVM fixture snapshots. |
| `docs/redesign/shots-after-c2` | 9 | `docs/redesign/04-before-after.md:155` (copies of the C2 simulator shots and JVM snapshots); `:13` JVM snapshots; the simulator stack is not named | `02-vandaag-sim`, `05-gewicht-sim`, `07-settings-root-sim`, `09-ipad-vandaag-sim` | demo (user `demo`), fix (`tools/fixtures/vandaag/GET_food.json`, `_base/GET_weight.json`: "Havermout met appel", 84,2 kg, Tuesday 1 December = fixture today) | KEEP (flag A) | Fixture server; no note says so in words. |
| `mobile/iosApp/GarminCoach/Assets.xcassets/AppIcon.appiconset/AppIcon-1024.png` | 1 | brief: own art | not opened | n/a | KEEP | App icon, our own art. |

**Flag A** = kept on content evidence (fixture or stub values that byte-match a file in the repo), while no notes file
says "stub" or "fixture" in words. D15's literal default ("public only if its folder's notes say stub/fixture")
would delete these; the owner's Q3 wording ("clearly come from the stub or fixture stack") keeps them, because the
content makes the source clear. The lead rules (see §4).

## 2. DELETE paths

None. No sampled shot shows the live stack or a real-person signal, and no folder has an unclear source once its
content is checked against the fixtures and the stub.

## 3. Markdown files linking to deleted images

None (nothing is deleted). If the lead applies the strict reading to flag A (§4), these files link to those folders
and need their links fixed: `docs/design/v4/proposal-dataviz.md`, `docs/design/v4/proposal-platform.md`,
`docs/design/v4/proposal-interaction.md`, `docs/design/v4/decisions.md` (v3/web-shots, v4/web-shots);
`docs/next-levels.md` (v4/strength-shots); `docs/redesign/04-before-after.md` (shots-after-c2);
`docs/adr/0039-phase3-rulings.md` (photo-web-shots, shots-after-c2). The v52 folders have no inbound links.

## 4. For the lead: strict alternative (flag A as DELETE)

`docs/design/v3/web-shots/` (48), `docs/design/v4/web-shots/` (28), `docs/design/v4/strength-shots/` (45),
`docs/design/v5/shots/v52-*/` (152), `docs/design/photo-web-shots/` (4), `docs/redesign/shots-after-c2/` (9) =
**286** files. Recommendation: KEEP them. The evidence is stronger than a note (the values match fixture files byte for
byte, and stub names show on screen), and the folders hold the only before/after and V5-2 parity record.

## 5. Not covered by this triage

- Git history: the public repo gets a squashed archive commit (rulings §4), so shots deleted earlier (for example the
  owner's real iPad Today screenshot that `docs/design/v3/audit.md:4` and `v4/proposal-*.md` describe) do not ship.
  That screenshot is not tracked on this branch (checked with `git ls-files`).
- Samples, not every file: 3+ images per evidence group, one per HTML-mock folder whose notes state invented data.
  Files with the highest risk were opened first: settings screens (user name, server, key source), coach chat, week
  plan (calendar), photo shots, energy medication states.

## Totals

| | Files |
|---|---|
| In scope | 853 |
| KEEP | 853 (of which 286 under flag A) |
| DELETE | 0 |
